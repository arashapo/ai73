package inc.`fun`.joyride

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.telephony.SmsManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private var overlayPermissionRequested = false
    private var floatingBubbleStarted = false

    override fun onResume() {
        super.onResume()
        ensureFloatingBubble()
    }

    private fun ensureFloatingBubble() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            if (!overlayPermissionRequested) {
                overlayPermissionRequested = true
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                runCatching { startActivity(intent) }.onFailure {
                    Toast.makeText(this, "برای نمایش گوی، مجوز نمایش روی برنامه‌های دیگر را فعال کن.", Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        if (!floatingBubbleStarted) {
            runCatching {
                startService(Intent(this, FloatingBubbleService::class.java))
                floatingBubbleStarted = true
            }.onFailure {
                Toast.makeText(this, "شروع گوی شناور ممکن نشد.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private lateinit var root: FrameLayout
    private lateinit var searchInput: EditText
    private lateinit var searchButton: Button
    private lateinit var musicButton: Button
    private lateinit var voiceButton: Button
    private lateinit var resultLabel: TextView
    private lateinit var webView: WebView
    private lateinit var resultsContainer: LinearLayout
    private lateinit var loadingText: TextView
    private lateinit var cursorView: View

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var pendingTorchState: Boolean? = null
    private var pendingFileCommand: String? = null
    private var recentMusicMatches: List<LocalMusicTrack> = emptyList()
    private var recentUserCommands: List<String> = emptyList()
    private var cursorSize = 0
    private var pendingCallName: String? = null
    private var pendingContactChoices: List<Pair<String, String>> = emptyList()
    private var awaitingContactChoice = false
    private var pendingNumberConfirmation: String? = null
    private var pendingSmsConfirmation: SmsDraft? = null
    private var pendingSmsRecipient: String? = null
    private var smsConfirmationRetries = 0
    private var voiceFollowUpRetries = 0
    private var executingPlannedCommands = false
    private lateinit var gemmaStatusLabel: TextView
    private lateinit var gemmaSelectButton: Button
    private var gemmaConnection: GemmaModelConnection? = null
    private var gemmaConnectJob: Job? = null
    private val modelPickerRequestCode = 2087
    private val mainHandler = Handler(Looper.getMainLooper())
    private var textToSpeech: TextToSpeech? = null

    // AudioManager for system volume control.
    private lateinit var audioManager: AudioManager

    // Messenger typing panel
    private lateinit var messengerInput: EditText
    private lateinit var messengerSendButton: Button
    private var messengerPanelVisible = false

    // Samsung Galaxy A73 model check.
    private val isSupportedDevice: Boolean
        get() {
            val model = Build.MODEL
            return model.contains("A73", ignoreCase = true) ||
                   model.contains("SM-A73", ignoreCase = true)
        }

    private val viewModel: SearchViewModel by viewModels {
        SearchViewModelFactory()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Reject unsupported devices (only Samsung A73 family).
        if (!isSupportedDevice) {
            setContentView(TextView(this).apply {
                text = getString(R.string.device_not_supported)
                gravity = Gravity.CENTER
                textSize = 18f
                setPadding(32, 32, 32, 32)
            })
            return
        }

        cursorSize = dp(28)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        restoreRecentMusicSession()
        restoreRecentCommandHistory()
        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) textToSpeech?.language = java.util.Locale("fa", "IR")
        }

        root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(7, 14, 29), Color.rgb(13, 27, 48), Color.rgb(8, 17, 32))
            )
        }
        val contentColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
        }
        val pageScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(contentColumn, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(pageScroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val appTitle = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 24f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(24))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        searchInput = EditText(this).apply {
            hint = getString(R.string.search_hint)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            maxLines = 1
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    performSearch(searchInput.text.toString())
                    true
                } else false
            }
            layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            (layoutParams as ViewGroup.MarginLayoutParams).topMargin = dp(4)
        }

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            weightSum = 3f
            (layoutParams as ViewGroup.MarginLayoutParams).topMargin = dp(8)
        }

        searchButton = Button(this).apply {
            text = getString(R.string.search_button)
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(8), dp(12), dp(8), dp(12))
            setOnClickListener { performSearch(searchInput.text.toString()) }
        }

        musicButton = Button(this).apply {
            text = getString(R.string.music_button)
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(8), dp(12), dp(8), dp(12))
            setOnClickListener {
                val q = if (searchInput.text.isNotEmpty()) searchInput.text.toString()
                else "آهنگ جدید"
                performMusicSearch(q)
            }
        }

        voiceButton = Button(this).apply {
            text = getString(R.string.voice_button)
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(8), dp(12), dp(8), dp(12))
            setOnClickListener { toggleVoiceInput() }
        }

        buttonRow.addView(searchButton)
        buttonRow.addView(musicButton)
        buttonRow.addView(voiceButton)

        resultLabel = TextView(this).apply {
            text = getString(R.string.results_label)
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(8))
            gravity = Gravity.START
            layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            (layoutParams as ViewGroup.MarginLayoutParams).topMargin = dp(16)
        }

        loadingText = TextView(this).apply {
            text = getString(R.string.searching)
            visibility = View.GONE
            gravity = Gravity.CENTER
            textSize = 16f
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        resultsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            webViewClient = JoyWebViewClient()
            visibility = View.GONE
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnTouchListener { _, event ->
                moveCursor(event.rawX, event.rawY)
                false // let the touch pass through to the web page
            }
        }

        // In-app floating mouse cursor for the internal WebView browser.
        cursorView = View(this).apply {
            background = GradientDrawable().apply {
                setShape(GradientDrawable.OVAL)
                setColor(Color.argb(210, 66, 133, 244))
            }
            layoutParams = ViewGroup.LayoutParams(cursorSize, cursorSize)
            visibility = View.GONE
        }

        gemmaStatusLabel = TextView(this).apply {
            text = "وضعیت Gemma 3: هنوز فایلی انتخاب نشده است"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        gemmaSelectButton = Button(this).apply {
            text = "انتخاب و آزمایش مدل Gemma 3"
            setOnClickListener { openGemmaModelPicker() }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(18))
        }
        appTitle.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        appTitle.setPadding(0, dp(8), dp(8), dp(8))
        appTitle.textSize = 25f
        headerRow.addView(appTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val settingsButton = Button(this).apply {
            text = "⚙ تنظیمات"
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = glassSurface()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        headerRow.addView(settingsButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)
        ))
        contentColumn.addView(headerRow)
        listOf(gemmaStatusLabel, gemmaSelectButton, searchInput, buttonRow, resultLabel,
            loadingText, resultsContainer).forEach { view ->
            if (view === gemmaStatusLabel || view === gemmaSelectButton || view === searchInput ||
                view === buttonRow || view === resultLabel || view === resultsContainer) {
                view.background = glassSurface()
            }
            val params = view.layoutParams
            if (params is ViewGroup.MarginLayoutParams) {
                params.topMargin = maxOf(params.topMargin, dp(8))
                view.layoutParams = params
            }
            contentColumn.addView(view)
        }
        root.addView(webView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        root.addView(cursorView)

        // Messenger typing panel (hidden by default).
        messengerInput = EditText(this).apply {
            hint = getString(R.string.messenger_hint)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            maxLines = 3
            visibility = View.GONE
        }

        messengerSendButton = Button(this).apply {
            text = getString(R.string.messenger_send)
            textSize = 16f
            layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(8), dp(12), dp(8), dp(12))
            visibility = View.GONE
            setOnClickListener {
                val text = messengerInput.text.toString().trim()
                if (text.isEmpty()) {
                    Toast.makeText(this@MainActivity, "لطفاً متنی وارد کنید.", Toast.LENGTH_SHORT).show()
                } else {
                    openMessengerWithText(text)
                }
            }
        }

        contentColumn.addView(messengerInput)
        contentColumn.addView(messengerSendButton)

        setContentView(root)
        restoreGemmaModelOnStartup()
        if (intent.getBooleanExtra(SettingsActivity.EXTRA_OPEN_GEMMA_TEST, false)) {
            mainHandler.post { openGemmaModelPicker() }
        }

        // Start the offline wake-word foreground service after microphone permission.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1001)
        } else {
            startWakeWordService()
        }
        intent.getStringExtra(WakeWordService.EXTRA_COMMAND)?.let { command ->
            pauseWakeWordService()
            mainHandler.post {
                searchInput.setText(command)
                handlePersianCommand(command)
                scheduleWakeResumeIfIdle()
            }
        }
    }

    private fun moveCursor(rawX: Float, rawY: Float) {
        // Convert raw screen coordinates to coordinates inside root.
        val location = IntArray(2)
        root.getLocationOnScreen(location)
        val cx = rawX - location[0] - cursorSize / 2f
        val cy = rawY - location[1] - cursorSize / 2f
        cursorView.x = cx.coerceIn(0f, (root.width - cursorSize).coerceAtLeast(0).toFloat())
        cursorView.y = cy.coerceIn(0f, (root.height - cursorSize).coerceAtLeast(0).toFloat())
        if (cursorView.visibility != View.VISIBLE) {
            cursorView.visibility = View.VISIBLE
        }
    }

    /**
     * Answers factual questions from the Persian Wikipedia API when possible,
     * and always offers a direct Google search for broader/current questions.
     */
    private fun performQuestionAnswer(question: String) {
        val query = question.trim().removeSuffix("؟").removeSuffix("?")
        if (query.isBlank()) {
            sayAndShow("سؤالت رو بگو تا دنبالش بگردم.")
            return
        }
        showLoading(true)
        resultsContainer.removeAllViews()
        webView.visibility = View.GONE
        resultsContainer.visibility = View.VISIBLE
        resultLabel.visibility = View.VISIBLE
        resultLabel.text = "دارم جواب سؤال رو پیدا می‌کنم…"

        CoroutineScope(Dispatchers.IO + Job()).launch {
            val answer = try {
                fetchPersianWikiAnswer(query)
            } catch (_: Exception) {
                null
            }
            withContext(Dispatchers.Main) {
                showLoading(false)
                if (!answer.isNullOrBlank()) {
                    resultLabel.text = "پاسخ اولیه از ویکی‌پدیای فارسی"
                    sayAndShow(answer)
                    resultsContainer.addView(TextView(this@MainActivity).apply {
                        text = answer
                        textSize = 16f
                        setTextColor(android.graphics.Color.WHITE)
                        setPadding(dp(8), dp(10), dp(8), dp(10))
                    })
                } else {
                    resultLabel.text = "پاسخ مستقیم پیدا نشد؛ نتایج جستجو را بررسی کن."
                    sayAndShow("برای این سؤال پاسخ مستقیم پیدا نکردم. نتایج گوگل رو باز می‌کنم.")
                }
                val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.toString())
                val googleUrl = "https://www.google.com/search?q=$encoded"
                resultsContainer.addView(Button(this@MainActivity).apply {
                    text = "جستجوی همین سؤال در گوگل"
                    setOnClickListener { openUrl(googleUrl) }
                })
                // Keep a conventional result list available as a fallback.
                if (answer.isNullOrBlank()) performSearch(query)
            }
        }
    }

    private fun fetchPersianWikiAnswer(question: String): String? {
        val encoded = URLEncoder.encode(question, StandardCharsets.UTF_8.toString())
        val url = java.net.URL(
            "https://fa.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&format=json&utf8=1&srlimit=1"
        )
        val connection = url.openConnection() as java.net.HttpURLConnection
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "JoyrideAI/0.2 (Android Persian assistant)")
        connection.connectTimeout = 10000
        connection.readTimeout = 12000
        return try {
            val body = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val items = org.json.JSONObject(body).getJSONObject("query").getJSONArray("search")
            if (items.length() == 0) return null
            val snippet = items.getJSONObject(0).optString("snippet")
                .replace(Regex("<.*?>"), " ")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&amp;", "&")
                .replace(Regex("\\s+"), " ")
                .trim()
            snippet.takeIf { it.length >= 35 }
        } finally {
            connection.disconnect()
        }
    }

    private fun performSearch(query: String) {
        if (query.isBlank()) {
            Toast.makeText(this, "لطفاً عبارت جستجو را وارد کنید.", Toast.LENGTH_SHORT).show()
            return
        }
        showLoading(true)
        resultsContainer.removeAllViews()
        webView.visibility = View.GONE
        resultLabel.visibility = View.VISIBLE

        CoroutineScope(Dispatchers.IO + Job()).launch {
            try {
                val results = withContext(Dispatchers.Default) {
                    // Lightweight search via DuckDuckGo HTML (no API key).
                    val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.toString())
                    val url = "https://duckduckgo.com/html/?q=$encoded"
                    fetchSearchResults(url, query)
                }
                withContext(Dispatchers.Main) {
                    showLoading(false)
                    if (results.isEmpty()) {
                        resultLabel.text = getString(R.string.no_results)
                    } else {
                        resultLabel.text = "${getString(R.string.results_label)} (${results.size})"
                        for (item in results) {
                            resultsContainer.addView(createResultItem(item))
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showLoading(false)
                    resultLabel.text = "خطا در جستجو: ${e.message}"
                }
            }
        }
    }

    private fun performMusicSearch(query: String) {
        val musicQuery = "$query دانلود آهنگ"
        showLoading(true)
        resultsContainer.removeAllViews()
        webView.visibility = View.GONE
        resultLabel.text = getString(R.string.searching_music)

        CoroutineScope(Dispatchers.IO + Job()).launch {
            try {
                val results = withContext(Dispatchers.Default) {
                    val encoded = URLEncoder.encode(musicQuery, StandardCharsets.UTF_8.toString())
                    val url = "https://duckduckgo.com/html/?q=$encoded"
                    fetchSearchResults(url, musicQuery)
                }
                withContext(Dispatchers.Main) {
                    showLoading(false)
                    if (results.isEmpty()) {
                        resultLabel.text = getString(R.string.no_results)
                    } else {
                        resultLabel.text = "نتایج آهنگ (${results.size})"
                        for (item in results) {
                            resultsContainer.addView(createResultItem(item))
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showLoading(false)
                    resultLabel.text = "خطا در جستجوی آهنگ: ${e.message}"
                }
            }
        }
    }

    private fun fetchSearchResults(url: String, query: String): List<SearchResult> {
        val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        connection.requestMethod = "GET"
        connection.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 13; SM-A736) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
        )
        connection.connectTimeout = 15000
        connection.readTimeout = 15000

        val input = connection.inputStream
        val buffer = java.io.BufferedReader(java.io.InputStreamReader(input, StandardCharsets.UTF_8))
        val html = StringBuilder()
        var line: String?
        while (buffer.readLine().also { line = it } != null) {
            html.append(line).append('\n')
        }
        input.close()
        connection.disconnect()

        return parseResults(html.toString())
    }

    private fun parseResults(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        // Very lightweight regex-based parser for DuckDuckGo HTML result links.
        val pattern = Pattern.compile(
            "<a rel=\"nofollow\" class=\"result__a\" href=\"([^\"]+)\">(.*?)</a>",
            Pattern.DOTALL
        )
        val matcher = pattern.matcher(html)
        while (matcher.find() && results.size < 8) {
            var rawHref = matcher.group(1)
            var title = matcher.group(2).replace(Regex("<.*?>"), "").trim()
            if (rawHref.startsWith("//")) rawHref = "https:$rawHref"
            if (!rawHref.startsWith("http")) continue
            if (title.isBlank()) title = rawHref
            results.add(SearchResult(title, rawHref))
        }
        return results
    }

    private fun createResultItem(item: SearchResult): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val title = TextView(this).apply {
            text = item.title
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        }

        val openButton = Button(this).apply {
            text = getString(R.string.open_browser)
            textSize = 14f
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                openUrl(item.url)
            }
        }

        val copyButton = Button(this).apply {
            text = getString(R.string.copy_link)
            textSize = 14f
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("link", item.url))
                Toast.makeText(this@MainActivity, "لینک کپی شد.", Toast.LENGTH_SHORT).show()
            }
        }

        row.addView(title)
        row.addView(openButton)
        row.addView(copyButton)
        return row
    }

    private fun openUrl(url: String) {
        // Open inside the app's own WebView (in-app browser with mouse cursor).
        webView.visibility = View.VISIBLE
        resultLabel.visibility = View.GONE
        resultsContainer.visibility = View.GONE
        cursorView.visibility = View.VISIBLE
        webView.loadUrl(url)
    }

    private fun showLoading(show: Boolean) {
        loadingText.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ---------- Voice input & Persian command handling ----------

    private fun startWakeWordService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
            } catch (_: Exception) {
                Toast.makeText(this, "شروع دستیار همیشه‌فعال ممکن نشد.", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(SettingsActivity.EXTRA_OPEN_GEMMA_TEST, false)) {
            mainHandler.post { openGemmaModelPicker() }
        }
        intent.getStringExtra(WakeWordService.EXTRA_COMMAND)?.let { command ->
            pauseWakeWordService()
            searchInput.setText(command)
            handlePersianCommand(command)
            scheduleWakeResumeIfIdle()
        }
    }

    private fun pauseWakeWordService() {
        try {
            startService(Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_PAUSE))
        } catch (_: Exception) {}
    }

    private fun scheduleWakeResumeIfIdle() {
        mainHandler.postDelayed({
            val waitingForReply = pendingSmsConfirmation != null ||
                pendingNumberConfirmation != null || pendingSmsRecipient != null || awaitingContactChoice
            if (!waitingForReply && !isFinishing && !isDestroyed) {
                try {
                    startService(Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_RESUME))
                } catch (_: Exception) {}
            }
        }, 5000)
    }

    private fun toggleVoiceInput() {
        if (isListening) {
            stopListening()
        } else {
            startListening()
        }
    }

    private fun startListening() {
        if (isFinishing || isDestroyed || isListening) return
        pauseWakeWordService()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                1001
            )
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            sayAndShow("سرویس تشخیص گفتار در اندروید در دسترس نیست. سرویس گفتار فارسی گوشی را فعال کن.")
            return
        }
        // Prefer Android's on-device Persian recognizer whenever available.
        // The fallback still asks the provider to work offline when possible.
        speechRecognizer = try {
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            } else {
                SpeechRecognizer.createSpeechRecognizer(this)
            }
        } catch (_: Exception) {
            isListening = false
            sayAndShow("راه‌اندازی تشخیص گفتار ممکن نشد. تنظیمات سرویس گفتار گوشی را بررسی کن.")
            return
        }
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { isListening = true }
            override fun onBeginningOfSpeech() {
                isListening = true
                voiceButton.text = getString(R.string.voice_listening)
                runOnUiThread { resultLabel.text = getString(R.string.voice_listening) }
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                isListening = false
                voiceButton.text = getString(R.string.voice_button)
                runOnUiThread {
                    if (!awaitingContactChoice) resultLabel.text = getString(R.string.voice_not_understood)
                    if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        Toast.makeText(this@MainActivity, "خطای شنوایی: $error", Toast.LENGTH_SHORT).show()
                    }
                }
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
                speechRecognizer = null
                if (awaitingContactChoice && voiceFollowUpRetries < 3) {
                    voiceFollowUpRetries++
                    mainHandler.postDelayed({ startListening() }, 650)
                } else if ((pendingSmsConfirmation != null || pendingNumberConfirmation != null) &&
                    smsConfirmationRetries < 3) {
                    smsConfirmationRetries++
                    mainHandler.postDelayed({ startListening() }, 900)
                }
            }
            override fun onResults(results: Bundle?) {
                isListening = false
                voiceButton.text = getString(R.string.voice_button)
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (matches != null && matches.isNotEmpty()) {
                    // Speech providers often return several Persian hypotheses.
                    // Prefer a lower-ranked candidate only when it clearly matches
                    // a known command or an active confirmation step.
                    val spoken = matches.firstOrNull { isLikelyCommandCandidate(normalizePersian(it)) }
                        ?: matches[0]
                    runOnUiThread {
                        resultLabel.text = getString(R.string.voice_understood, spoken)
                        searchInput.setText(spoken)
                        handlePersianCommand(spoken)
                        scheduleWakeResumeIfIdle()
                    }
                }
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
        speechRecognizer?.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_listening))
        }
        speechRecognizer?.startListening(intent)
    }

    private fun stopListening() {
        speechRecognizer?.stopListening()
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        isListening = false
        voiceButton.text = getString(R.string.voice_button)
    }

    // ---------- Volume control ----------
    private fun increaseVolume(): Boolean {
        val stream = AudioManager.STREAM_MUSIC
        val current = audioManager.getStreamVolume(stream)
        val max = audioManager.getStreamMaxVolume(stream)
        if (current >= max) {
            sayAndShow("صدای پخش گوشی از قبل روی حداکثر است.")
            return true
        }
        val expected = current + 1
        audioManager.setStreamVolume(stream, expected, AudioManager.FLAG_SHOW_UI)
        val actual = audioManager.getStreamVolume(stream)
        val verified = actual == expected
        sayAndShow(if (verified) "صدای پخش گوشی بیشتر شد و مقدار جدید تأیید شد." else "درخواست افزایش صدا ثبت شد، اما مقدار جدید تأیید نشد.")
        return verified
    }

    private fun decreaseVolume(): Boolean {
        val stream = AudioManager.STREAM_MUSIC
        val current = audioManager.getStreamVolume(stream)
        if (current <= 0) {
            sayAndShow("صدای پخش گوشی از قبل روی حداقل است.")
            return true
        }
        val expected = current - 1
        audioManager.setStreamVolume(stream, expected, AudioManager.FLAG_SHOW_UI)
        val actual = audioManager.getStreamVolume(stream)
        val verified = actual == expected
        sayAndShow(if (verified) "صدای پخش گوشی کمتر شد و مقدار جدید تأیید شد." else "درخواست کاهش صدا ثبت شد، اما مقدار جدید تأیید نشد.")
        return verified
    }

    private fun muteVolume(): Boolean {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
        val actual = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val verified = actual == 0
        sayAndShow(if (verified) "صدای پخش گوشی قطع شد و مقدار صفر تأیید شد." else "درخواست قطع صدا ثبت شد، اما مقدار صفر تأیید نشد.")
        return verified
    }

    private fun isLikelyCommandCandidate(candidate: String): Boolean {
        if (candidate.isBlank()) return false
        if (pendingSmsConfirmation != null || pendingNumberConfirmation != null) {
            val confirmations = listOf(
                "بله", "آره", "اره", "باشه", "اوکی", "اوکیه", "درسته",
                "نه", "نخیر", "لغو", "بیخیال", "بی خیال", "نمیخوام", "نمی خوام"
            )
            return confirmations.any { candidate == it || candidate.startsWith("$it ") }
        }
        if (awaitingContactChoice || pendingSmsRecipient != null) return true
        // App-launch intent takes priority over SMS-send intent for phrases such as
        // «برنامه اس ام اس رو باز کن» and «پیامک‌ها رو بیار بالا».
        if (isOpenAppCommand(candidate)) return true
        if (isScreenCopyCommand(candidate) || isSpeakerCommand(candidate)) return true
        if (listOf("نور صفحه", "روشنایی صفحه", "نور نمایشگر", "روشنایی نمایشگر", "نور گوشی")
                .any { candidate.contains(it) } &&
            listOf("زیاد کن", "کم کن", "بیشتر کن", "روشن کن", "خاموش کن", "بالا ببر", "پایین بیار")
                .any { candidate.contains(it) }) return true
        if (isSmsCommand(candidate) || isCallCommand(candidate)) return true
        if (isLocalFileCommandCandidate(candidate)) return true
        if (isRecentMusicSelectionCommand(candidate)) return true
        if (isRecentContextQuestion(candidate)) return true
        val number = extractPhoneNumber(candidate)
        if (number != null && isDirectCallPhrase(candidate)) return true
        return classifyIntent(candidate) != IntentType.UNKNOWN
    }

    private fun handlePersianCommand(text: String) {
        val normalized = normalizePersian(text)
        rememberUserCommand(text)
        if (handleRecentContextQuestion(normalized)) return
        if (pendingSmsConfirmation != null) {
            handleSmsConfirmation(normalized)
            return
        }
        if (pendingNumberConfirmation != null) {
            handleDirectNumberConfirmation(normalized)
            return
        }
        if (pendingSmsRecipient != null && !isSmsCommand(normalized)) {
            val recipient = pendingSmsRecipient ?: return
            if (normalized in listOf("لغو", "بیخیال", "بی خیال", "نه")) {
                pendingSmsRecipient = null
                sayAndShow("ساخت پیامک لغو شد.")
            } else {
                pendingSmsRecipient = null
                resolveSmsContactOrNumber(recipient, text.trim())
            }
            return
        }
        if (awaitingContactChoice) {
            handleContactChoice(normalized)
            return
        }

        // Stage 5: execute a validated sequence of low-risk settings steps in order.
        // Cross-app, call and SMS sequences are deliberately not auto-chained because
        // they require Android foreground transitions or explicit user confirmation.
        if (!executingPlannedCommands) {
            val plan = PersianCommandPlanner.create(text)
            if (plan != null) {
                val needsBrightness = plan.steps.any {
                    it.intent == PersianIntentRecognizer.Intent.BRIGHTNESS_UP ||
                    it.intent == PersianIntentRecognizer.Intent.BRIGHTNESS_DOWN
                }
                if (needsBrightness && !Settings.System.canWrite(this)) {
                    sayAndShow("برای اجرای مرحله روشنایی، اول اجازه تنظیم نور صفحه رو فعال کن.")
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                    return
                }
                executingPlannedCommands = true
                try {
                    for (step in plan.steps) {
                        when (step.intent) {
                            PersianIntentRecognizer.Intent.VOLUME_UP -> {
                                if (!increaseVolume()) {
                                    sayAndShow("مرحله ${step.index} تأیید نشد؛ ادامه برنامه متوقف شد.")
                                    return
                                }
                            }
                            PersianIntentRecognizer.Intent.VOLUME_DOWN -> {
                                if (!decreaseVolume()) {
                                    sayAndShow("مرحله ${step.index} تأیید نشد؛ ادامه برنامه متوقف شد.")
                                    return
                                }
                            }
                            PersianIntentRecognizer.Intent.VOLUME_MUTE -> {
                                if (!muteVolume()) {
                                    sayAndShow("مرحله ${step.index} تأیید نشد؛ ادامه برنامه متوقف شد.")
                                    return
                                }
                            }
                            PersianIntentRecognizer.Intent.BRIGHTNESS_UP,
                            PersianIntentRecognizer.Intent.BRIGHTNESS_DOWN -> {
                                val before = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 120)
                                val expected = if (step.intent == PersianIntentRecognizer.Intent.BRIGHTNESS_UP) {
                                    (before + 35).coerceAtMost(255)
                                } else {
                                    (before - 35).coerceAtLeast(10)
                                }
                                val handled = handleSystemControlCommand(normalizePersian(step.text))
                                val actual = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
                                if (!handled || actual != expected) {
                                    sayAndShow("مرحله ${step.index} تأیید نشد؛ ادامه برنامه متوقف شد.")
                                    return
                                }
                            }
                            PersianIntentRecognizer.Intent.OPEN_APP -> {
                                if (!handleOpenAppCommand(normalizePersian(step.text))) {
                                    sayAndShow("مرحله ${step.index} اجرا نشد؛ ادامه برنامه متوقف شد.")
                                }
                                // Opening another app changes foreground context; it must be last.
                                return
                            }
                            PersianIntentRecognizer.Intent.CALL -> {
                                val number = extractPhoneNumber(normalizePersian(step.text))
                                if (number != null) {
                                    pendingNumberConfirmation = number
                                    val spokenBack = number.toCharArray().joinToString(" ")
                                    sayAndShow("مرحله ${step.index}: با شماره $spokenBack تماس بگیرم؟ بگو بله یا نه.")
                                    mainHandler.postDelayed({ startListening() }, 3000)
                                } else {
                                    val entities = PersianIntentRecognizer.extractEntities(normalizePersian(step.text))
                                    val contact = entities.contactName ?: stripCallKeywords(normalizePersian(step.text))
                                    if (contact.isBlank()) {
                                        sayAndShow("برای مرحله تماس، نام مخاطب مشخص نیست؛ ادامه متوقف شد.")
                                    } else {
                                        requestContactCall(contact)
                                    }
                                }
                                // Contact/number call handlers always ask for confirmation.
                                return
                            }
                            PersianIntentRecognizer.Intent.SEND_SMS -> {
                                // Existing SMS flow resolves recipient, previews the draft and asks confirmation.
                                prepareSmsCommand(step.text)
                                return
                            }
                            else -> {
                                sayAndShow("مرحله ${step.index} پشتیبانی نمی‌شود؛ ادامه برنامه متوقف شد.")
                                return
                            }
                        }
                    }
                    sayAndShow("هر ${plan.steps.size} مرحله به ترتیب اجرا شد و نتیجه تنظیمات بررسی شد.")
                } finally {
                    executingPlannedCommands = false
                }
                return
            }
        }

        // Stage 4: evaluate negation, unsupported conditions and contradictory
        // directions before any phone action is allowed to run.
        when (PersianCommandGuard.evaluate(normalized)) {
            PersianCommandGuard.Decision.NEGATED -> {
                sayAndShow("متوجه شدم؛ این کار رو انجام نمی‌دم.")
                return
            }
            PersianCommandGuard.Decision.CONDITIONAL -> {
                sayAndShow("این فرمان شرطی است. اول مشخص کن چه شرطی باید برقرار بشه و بعد چه کاری انجام بدم.")
                return
            }
            PersianCommandGuard.Decision.AMBIGUOUS -> {
                sayAndShow("درخواستت دوپهلو یا دارای دستورهای متناقضه. دقیقاً بگو کدوم کار رو انجام بدم.")
                return
            }
            PersianCommandGuard.Decision.ALLOW -> Unit
        }

        // Freefall-inspired screen actions use Android Accessibility rather than
        // guessed screen coordinates. Sensitive call/SMS actions stay on their
        // existing confirmation flows.
        if (handleFreefallScreenCommand(normalized)) return

        // Resolve explicit app-opening requests before SMS sending. Mentioning
        // «اس ام اس» or «پیامک» as an app name must never start the send-message flow.
        if (handleOpenAppCommand(normalized)) return

        if (isSmsCommand(normalized)) {
            // Keep the original recognition text so the message body is never
            // rewritten by command normalization.
            prepareSmsCommand(text)
            return
        }

        if (handleSpeakerCommand(normalized)) return
        if (handleScreenCopyCommand(normalized)) return

        val spokenNumber = extractPhoneNumber(normalized)
        if (spokenNumber != null && isDirectCallPhrase(normalized)) {
            pendingNumberConfirmation = spokenNumber
            smsConfirmationRetries = 0
            val spokenBack = spokenNumber.toCharArray().joinToString(" ")
            sayAndShow("الان با این شماره تماس می‌گیرم: $spokenBack. تأیید می‌کنی؟ بگو بله یا نه.")
            mainHandler.postDelayed({ startListening() }, 3500)
            return
        }

        if (handleRecentMusicFollowUp(normalized)) return

        // Local media and document requests run before general question/search routing.
        if (handleLocalFileCommand(normalized)) return

        // Device settings and hardware controls are handled before general question/search routing.
        if (handleSystemControlCommand(normalized)) return;

        // 1. Route genuine information questions to search, but keep polite device-action requests executable.
        if (PersianUtteranceClassifier.isInformationalQuestion(normalized)) {
            performQuestionAnswer(normalized)
            return
        }

        // 2. Check for ambiguous input before executing anything.
        if (isQuestionOrAmbiguous(normalized)) {
            resultLabel.text = "متوجه نشدم دقیقاً چه کار می‌خواهید انجام دهید. لطفاً بگویید:\n«صدا را زیاد کن»، «صدا را خاموش کن»، «تایپ در مسنجر»، یا «تنظیمات را باز کن»."
            return
        }

        // 2. Detect intent and target.
        val intent = classifyIntent(normalized)

        when (intent) {
            IntentType.SEND_SMS -> prepareSmsCommand(normalized)
            IntentType.CALL_CONTACT -> {
                val entities = PersianIntentRecognizer.extractEntities(normalized)
                val contactName = entities.contactName ?: stripCallKeywords(normalized)
                if (contactName.isBlank()) {
                    resultLabel.text = "نام مخاطب را مشخص کنید."
                } else {
                    requestContactCall(contactName)
                }
            }
            IntentType.MUSIC_SEARCH -> {
                val entities = PersianIntentRecognizer.extractEntities(normalized)
                val q = entities.searchQuery ?: stripMusicKeywords(normalized)
                performMusicSearch(if (q.isNotEmpty()) q else "آهنگ جدید")
            }
            IntentType.WEB_SEARCH -> {
                val entities = PersianIntentRecognizer.extractEntities(normalized)
                val q = entities.searchQuery ?: stripSearchKeywords(normalized)
                performSearch(if (q.isNotEmpty()) q else normalized)
            }
            IntentType.OPEN_APP_OR_SETTINGS -> {
                val target = stripOpenKeywords(normalized)
                openAppOrSettings(target)
            }
            IntentType.MESSENGER_TYPING -> {
                messengerPanelVisible = true
                messengerInput.visibility = View.VISIBLE
                messengerSendButton.visibility = View.VISIBLE
                resultLabel.text = getString(R.string.messenger_opening)
            }
            IntentType.VOLUME_UP -> increaseVolume()
            IntentType.VOLUME_DOWN -> decreaseVolume()
            IntentType.VOLUME_MUTE -> muteVolume()
            IntentType.UNKNOWN -> {
                // Never turn an unrecognized spoken command into an unintended
                // network search. Ask the user to clarify instead.
                sayAndShow("این جمله رو متوجه نشدم. لطفاً بگو چه کاری انجام بدم؛ مثلاً تماس، پیامک، بازکردن برنامه، جستجو یا کنترل صدا.")
            }
        }
    }

    private fun isLocalFileCommandCandidate(text: String): Boolean {
        val value = normalizePersian(text)
        val musicTarget = listOf("آهنگ", "موزیک", "موسیقی", "music").any { value.contains(it) }
        val musicAction = listOf("پخش", "اجرا", "بذار", "بزار", "راه بنداز", "play").any { value.contains(it) }
        val musicAnalysis = listOf("چند تا", "چندتا", "چند آهنگ", "تعداد", "لیست", "پیدا کن", "پیداش کن").any { value.contains(it) }
        val pdfTarget = value.contains("pdf") || value.contains("پی دی اف") || value.contains("پی‌دی‌اف")
        val fileAction = listOf("کجاست", "کجاس", "پیدا کن", "پیداش کن", "بگرد", "مسیر").any { value.contains(it) }
        return (musicTarget && (musicAction || musicAnalysis)) || (pdfTarget && fileAction)
    }

    private fun isRecentContextQuestion(text: String): Boolean {
        val value = normalizePersian(text)
        return listOf("چند دقیقه پیش چی خواستم", "چند دقیقه قبل چی خواستم", "قبلش چی گفتم", "چی خواسته بودم", "چی گفته بودم",
            "درخواست قبلیم چی بود", "آخرین چیزی که گفتم", "یادت هست چی گفتم",
            "یادت میاد چی خواستم", "من چی خواستم").any { value.contains(it) }
    }

    private fun rememberUserCommand(text: String) {
        val clean = text.trim()
        if (clean.isBlank() || isRecentContextQuestion(clean)) return
        recentUserCommands = (recentUserCommands + clean).takeLast(10)
        val array = org.json.JSONArray()
        recentUserCommands.forEach { array.put(it) }
        getSharedPreferences("joyride_recent_context", Context.MODE_PRIVATE).edit()
            .putString("recent_user_commands", array.toString()).apply()
    }

    private fun restoreRecentCommandHistory() {
        try {
            val prefs = getSharedPreferences("joyride_recent_context", Context.MODE_PRIVATE)
            val array = org.json.JSONArray(prefs.getString("recent_user_commands", "[]"))
            recentUserCommands = (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() } }.takeLast(10)
        } catch (_: Exception) { recentUserCommands = emptyList() }
    }

    private fun handleRecentContextQuestion(text: String): Boolean {
        if (!isRecentContextQuestion(text)) return false
        if (recentUserCommands.isEmpty()) {
            sayAndShow("از فرمان‌های قبلی چیزی در حافظه موقت این نشست ندارم.")
            return true
        }
        val summary = recentUserCommands.takeLast(5).mapIndexed { i, command -> "${i + 1}. $command" }
        val spoken = "آخرین درخواست‌هات این‌ها بود: " + recentUserCommands.takeLast(3).joinToString("؛ ")
        sayAndShow(spoken)
        resultLabel.text = "آخرین فرمان‌های شما:\\n" + summary.joinToString("\\n")
        return true
    }

    private fun isRecentMusicSelectionCommand(text: String): Boolean {
        if (recentMusicMatches.isEmpty()) return false
        val value = normalizePersian(text)
        val hasOrdinal = Regex("(اولی|اول|دومی|دوم|سومی|سوم|چهارمی|چهارم|پنجمی|پنجم|ششمی|ششم|هفتمی|هفتم|هشتمی|هشتم|نهمی|نهم|دهمی|دهم|\\\\d+|[۰-۹]+)").containsMatchIn(value)
        val refersToMusic = listOf("پخش", "اجرا", "بذار", "بزار", "همون", "همونو", "همان", "قبلی", "آهنگ", "موزیک", "شماره").any { value.contains(it) }
        return (refersToMusic && hasOrdinal) || listOf("همون رو پخش کن", "همونو اجرا کن", "همان را پخش کن", "آهنگ قبلی").any { value.contains(it) }
    }

    private fun handleRecentMusicFollowUp(text: String): Boolean {
        if (!isRecentMusicSelectionCommand(text)) return false
        val value = normalizePersian(text)
        val words = listOf("اولی", "دومی", "سومی", "چهارمی", "پنجمی", "ششمی", "هفتمی", "هشتمی", "نهمی", "دهمی")
        var index = -1
        words.forEachIndexed { i, word -> if (value.contains(word)) index = i }
        if (index < 0) {
            val digit = Regex("[0-9۰-۹]+").find(value)?.value
            if (digit != null) index = normalizeSpokenDigits(digit).toIntOrNull()?.minus(1) ?: -1
            else if (value.contains("اول")) index = 0
            else if (value.contains("دوم")) index = 1
            else if (value.contains("سوم")) index = 2
        }
        if (index < 0 && listOf("همون", "همونو", "همان", "قبلی").any { value.contains(it) }) index = 0
        if (index !in recentMusicMatches.indices) {
            sayAndShow("از فهرست قبلی ${recentMusicMatches.size} آهنگ دارم. شماره آهنگ رو بگو؛ مثلاً دومی.")
            return true
        }
        playRecentMusicTrack(index)
        return true
    }

    private fun playRecentMusicTrack(index: Int) {
        val track = recentMusicMatches.getOrNull(index) ?: return
        try {
            val uri = android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, track.id)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "audio/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "پخش آهنگ"))
            sayAndShow("آهنگ شماره ${index + 1}: ${track.title}، ${track.artist}. پخش‌کننده رو باز کردم.")
        } catch (_: Exception) {
            sayAndShow("باز کردن آهنگ انتخاب‌شده ممکن نشد.")
        }
    }

    private fun persistRecentMusicSession() {
        val array = org.json.JSONArray()
        recentMusicMatches.forEach { track ->
            array.put(org.json.JSONObject().put("id", track.id).put("title", track.title).put("artist", track.artist))
        }
        getSharedPreferences("joyride_recent_context", Context.MODE_PRIVATE).edit()
            .putString("recent_music_matches", array.toString()).apply()
    }

    private fun restoreRecentMusicSession() {
        try {
            val array = org.json.JSONArray(getSharedPreferences("joyride_recent_context", Context.MODE_PRIVATE)
                .getString("recent_music_matches", "[]"))
            recentMusicMatches = (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                LocalMusicTrack(item.optLong("id"), item.optString("title"), item.optString("artist"))
            }
        } catch (_: Exception) { recentMusicMatches = emptyList() }
    }

    private fun handleLocalFileCommand(text: String): Boolean {
        if (!isLocalFileCommandCandidate(text)) return false
        val value = normalizePersian(text)
        val isMusic = listOf("آهنگ", "موزیک", "موسیقی", "music").any { value.contains(it) }
        val isPdf = value.contains("pdf") || value.contains("پی دی اف") || value.contains("پی‌دی‌اف")
        val query = if (isMusic) {
            value.replace(Regex("(آهنگ|موزیک|موسیقی|music|پخش|اجرا|کن|کنه|شود|بشه|بذار|بزار|برام|برای من|لطفا|لطفاً|رو|را|یه|یک|های|ها|چند|تا|تعداد|لیست|پیدا کن|پیداش کن|از|دارم|دارن|داره|دارد|وجود|هست|هستن|موجود|توی|تو|گوشیم|گوشی)", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\s+"), " ").trim()
        } else {
            value.replace(Regex("(فایل|پی دی اف|پی‌دی‌اف|pdf|کجاست|کجاس|پیدا کن|پیداش کن|بگرد|مسیر|رو|را|لطفا|لطفاً|برام|برای من|در سیستم گوشی من|در سیستم گوشیم|در گوشی من|در گوشیم|توی گوشی|داخل گوشی|گوشی من|گوشیم|گوشی|در)", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\s+"), " ").trim()
        }
        if (query.isBlank()) {
            sayAndShow(if (isMusic) "اسم خواننده یا آهنگ رو هم بگو؛ مثلاً آهنگ‌های معین رو پیدا کن." else "اسم فایل PDF رو بگو تا پیداش کنم.")
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !android.os.Environment.isExternalStorageManager()) {
            pendingFileCommand = text
            sayAndShow("برای جستجوی فایل‌های گوشی، اجازه دسترسی به فایل‌ها لازمه. صفحه اجازه رو باز می‌کنم؛ بعد از فعال‌کردنش همین فرمان رو دوباره بگو.")
            try { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (_: Exception) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                catch (_: Exception) { sayAndShow("باز کردن صفحه اجازه فایل‌ها ممکن نشد.") }
            }
            return true
        }
        if (isMusic) {
            val play = listOf("پخش", "اجرا", "بذار", "بزار", "راه بنداز", "play").any { value.contains(it) }
            searchLocalMusicLibrary(query, play)
        } else if (isPdf) searchLocalPdf(query)
        return true
    }

    private fun searchLocalMusicLibrary(requestedArtistOrTitle: String, autoPlay: Boolean) {
        sayAndShow("دارم آهنگ‌های ${requestedArtistOrTitle} رو بررسی می‌کنم.")
        CoroutineScope(Dispatchers.IO + Job()).launch {
            val found = try {
                val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DISPLAY_NAME)
                val like = "%${requestedArtistOrTitle}%"
                val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND (" +
                    "${MediaStore.Audio.Media.ARTIST} LIKE ? OR ${MediaStore.Audio.Media.TITLE} LIKE ? OR " +
                    "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?)"
                val tracks = mutableListOf<LocalMusicTrack>()
                contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection,
                    arrayOf(like, like, like), "${MediaStore.Audio.Media.ARTIST} COLLATE NOCASE ASC, ${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    while (cursor.moveToNext() && tracks.size < 100) {
                        tracks.add(LocalMusicTrack(cursor.getLong(idCol), cursor.getString(titleCol).orEmpty(), cursor.getString(artistCol).orEmpty()))
                    }
                }
                tracks
            } catch (_: Exception) { emptyList() }
            withContext(Dispatchers.Main) {
                recentMusicMatches = found
                persistRecentMusicSession()
                if (found.isEmpty()) {
                    sayAndShow("هیچ آهنگی برای «${requestedArtistOrTitle}» پیدا نکردم.")
                    return@withContext
                }
                val count = found.size
                val countText = when (count) { 1 -> "یک"; 2 -> "دو"; 3 -> "سه"; 4 -> "چهار"; 5 -> "پنج"; else -> count.toString() }
                resultLabel.text = "تعداد آهنگ‌های «${requestedArtistOrTitle}»: $count"
                resultsContainer.removeAllViews()
                resultsContainer.visibility = View.VISIBLE
                found.take(10).forEachIndexed { i, track ->
                    resultsContainer.addView(TextView(this@MainActivity).apply {
                        text = "${i + 1}. ${track.title} — ${track.artist}"
                        textSize = 15f
                        setTextColor(Color.WHITE)
                        setPadding(dp(8), dp(6), dp(8), dp(6))
                    })
                }
                if (autoPlay) {
                    sayAndShow("$countText آهنگ پیدا کردم. اولین آهنگ رو پخش می‌کنم؛ برای انتخاب مورد دیگه شماره‌ش رو بگو.")
                    playRecentMusicTrack(0)
                } else sayAndShow("$countText آهنگ از «${requestedArtistOrTitle}» پیدا کردم. بگو مثلاً دومی رو پخش کن.")
            }
        }
    }

    private fun searchLocalPdf(requestedName: String) {
        sayAndShow("دارم فایل‌های PDF گوشی رو جستجو می‌کنم.")
        CoroutineScope(Dispatchers.IO + Job()).launch {
            val found = try {
                val root = android.os.Environment.getExternalStorageDirectory()
                val wanted = normalizePersian(requestedName).lowercase()
                root.walkTopDown()
                    .onEnter { directory ->
                        val path = directory.absolutePath
                        !path.contains("/Android/data") && !path.contains("/Android/obb") &&
                            !path.contains("/.thumbnails")
                    }
                    .filter { file ->
                        file.isFile && file.extension.equals("pdf", ignoreCase = true) &&
                            normalizePersian(file.nameWithoutExtension).lowercase().contains(wanted)
                    }
                    .take(6).map { it.absolutePath }.toList()
            } catch (_: Exception) { emptyList() }
            withContext(Dispatchers.Main) {
                if (found.isEmpty()) {
                    sayAndShow("فایل PDF با نام «$requestedName» پیدا نشد؛ شاید نام یا پوشه‌اش متفاوت باشه.")
                } else {
                    val message = if (found.size == 1) "فایل پیدا شد. مسیرش: ${found.first()}"
                        else "چند فایل مشابه پیدا کردم:\\n" + found.mapIndexed { index, path -> "${index + 1}. $path" }.joinToString("\n")
                    resultLabel.text = message
                    if (isVoiceResponseEnabled()) {
                        textToSpeech?.speak(
                            if (found.size == 1) "فایل پیدا شد. در پوشه ${java.io.File(found.first()).parent}"
                            else "چند فایل مشابه پیدا کردم. مسیرها روی صفحه نمایش داده شدند.",
                            TextToSpeech.QUEUE_FLUSH, null, "joyride_pdf_found")
                    }
                    resultsContainer.removeAllViews()
                    resultsContainer.visibility = View.VISIBLE
                    found.forEach { path ->
                        resultsContainer.addView(TextView(this@MainActivity).apply {
                            text = path
                            textSize = 14f
                            setTextColor(Color.WHITE)
                            setPadding(dp(8), dp(8), dp(8), dp(8))
                        })
                    }
                }
            }
        }
    }

    /**
     * Executes controls that Android permits directly. Protected system toggles
     * continue to use their official settings panels.
     */
    private fun handleSystemControlCommand(text: String): Boolean {
        val isBrightness = listOf("نور صفحه", "روشنایی صفحه", "نور نمایشگر", "روشنایی نمایشگر", "نور گوشی", "روشنایی گوشی")
            .any { text.contains(it) }
        val brightnessUp = listOf("زیاد کن", "بیشتر کن", "بالا ببر", "روشن تر", "روشن‌تر", "زیادتر")
            .any { text.contains(it) }
        val brightnessDown = listOf("کم کن", "کمتر کن", "پایین بیار", "تاریک تر", "تیره تر", "تاریک‌تر")
            .any { text.contains(it) }
        val turnOn = listOf("روشن کن", "فعال کن", "روشنش کن", "فعال‌اش کن", "وصل کن", "روشنش").any { text.contains(it) }
        val turnOff = listOf("خاموش کن", "غیرفعال کن", "قطع کن", "خاموشش کن", "غیر فعال کن").any { text.contains(it) }

        if (isBrightness && (brightnessUp || brightnessDown || turnOn || turnOff)) {
            if (!Settings.System.canWrite(this)) {
                sayAndShow("برای تغییر مستقیم نور صفحه، یک‌بار اجازه تنظیم روشنایی را فعال کن.")
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                return true
            }
            return try {
                val current = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 120)
                val value = when {
                    brightnessUp -> (current + 35).coerceAtMost(255)
                    brightnessDown -> (current - 35).coerceAtLeast(10)
                    turnOn -> 230
                    else -> 20
                }
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                val writeAccepted = Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
                val actual = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
                if (!writeAccepted || actual != value) {
                    sayAndShow("درخواست تغییر نور ثبت شد، اما مقدار جدید از تنظیمات تأیید نشد.")
                    return true
                }
                sayAndShow(when {
                    brightnessUp -> "نور صفحه بیشتر شد."
                    brightnessDown -> "نور صفحه کمتر شد."
                    turnOn -> "روشنایی صفحه زیاد شد."
                    else -> "روشنایی صفحه کم شد."
                })
                true
            } catch (_: Exception) {
                sayAndShow("تغییر روشنایی صفحه ممکن نشد.")
                true
            }
        }

        if (!turnOn && !turnOff) return false
        val isWifi = listOf("وای فای", "وایفای", "wifi", "وایرلس").any { text.contains(it) }
        val isBluetooth = listOf("بلوتوث", "بلوتوت", "bluetooth").any { text.contains(it) }
        val isMobileData = listOf("داده همراه", "اینترنت سیم کارت", "اینترنت سیم‌کارت", "دیتای موبایل", "mobile data").any { text.contains(it) }
        val isAirplane = listOf("حالت پرواز", "پرواز", "airplane").any { text.contains(it) }
        val isTorch = listOf("چراغ قوه", "چراغ‌قوه", "فلش", "flashlight", "torch").any { text.contains(it) }
        val isDnd = listOf("مزاحم نشو", "عدم مزاحمت", "do not disturb").any { text.contains(it) }

        return try {
            when {
                isTorch -> {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                        pendingTorchState = turnOn
                        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 1005)
                        sayAndShow("برای کنترل چراغ قوه، اجازه دوربین لازم است.")
                    } else {
                        setFlashlight(turnOn)
                    }
                }
                isWifi -> {
                    sayAndShow("پنل اینترنت اندروید باز می‌شود؛ تغییر وای‌فای را از همان‌جا انجام بده.")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
                    else startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                }
                isBluetooth -> {
                    sayAndShow("تنظیمات بلوتوث باز می‌شود؛ وضعیت را از پنل سیستم تغییر بده.")
                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
                isMobileData -> {
                    sayAndShow("پنل اینترنت باز می‌شود؛ تغییر داده همراه از تنظیمات سیستم انجام می‌شود.")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
                    else startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                }
                isAirplane -> {
                    sayAndShow("تنظیمات شبکه باز می‌شود؛ حالت پرواز را از پنل سیستم تغییر بده.")
                    startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                }
                isDnd -> {
                    sayAndShow("تنظیمات مزاحم نشو باز می‌شود. برای تغییر وضعیت، دسترسی مربوط را در سیستم فعال کن.")
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
                else -> return false
            }
            true
        } catch (_: Exception) {
            sayAndShow("باز کردن کنترل این قابلیت ممکن نشد.")
            true
        }
    }

    private fun isSpeakerCommand(text: String): Boolean {
        val target = listOf("اسپیکر", "بلندگو", "بلندگوی مکالمه", "speaker", "speakerphone")
            .any { text.contains(it) }
        val action = listOf("روشن", "فعال", "وصل", "خاموش", "غیرفعال", "قطع")
            .any { text.contains(it) }
        return target && action
    }

    private fun handleSpeakerCommand(text: String): Boolean {
        if (!isSpeakerCommand(text)) return false
        val enable = listOf("روشن", "فعال", "وصل").any { text.contains(it) }
        val disable = listOf("خاموش", "غیرفعال", "قطع").any { text.contains(it) }
        if (enable == disable) {
            sayAndShow("بگو اسپیکر مکالمه رو روشن کنم یا خاموش.")
            return true
        }
        val inCall = audioManager.mode == AudioManager.MODE_IN_CALL ||
            audioManager.mode == AudioManager.MODE_IN_COMMUNICATION
        if (!inCall) {
            sayAndShow("برای تغییر بلندگوی مکالمه، اول تماس باید برقرار باشه.")
            return true
        }
        return try {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = enable
            val verified = audioManager.isSpeakerphoneOn == enable
            sayAndShow(if (verified) {
                if (enable) "بلندگوی مکالمه روشن شد و وضعیت تأیید شد." else "بلندگوی مکالمه خاموش شد و وضعیت تأیید شد."
            } else "درخواست تغییر بلندگو ثبت شد، اما وضعیت جدید تأیید نشد.")
            true
        } catch (_: Exception) {
            sayAndShow("تغییر بلندگوی مکالمه ممکن نشد.")
            true
        }
    }

    /**
     * Executes the safe subset of Freefall's screen command grammar on Android.
     * Requires the user-enabled Accessibility service; never guesses coordinates.
     */
    private fun handleFreefallScreenCommand(text: String): Boolean {
        val command = FreefallCommandGrammar.parse(text) ?: return false
        when (FreefallCommandGrammar.safety(text, command)) {
            FreefallCommandGrammar.Safety.BLOCK_NEGATED -> {
                sayAndShow("این فرمان منفی است؛ اجرا نمی‌کنم.")
                return true
            }
            FreefallCommandGrammar.Safety.BLOCK_CONDITIONAL -> {
                sayAndShow("برای اجرای فرمان شرطی، اول شرط را دقیق مشخص کن.")
                return true
            }
            FreefallCommandGrammar.Safety.ASK_CLARIFICATION -> {
                sayAndShow("فرمان واضح نیست؛ لطفاً دقیق‌تر بگو.")
                return true
            }
            FreefallCommandGrammar.Safety.REQUIRE_CONFIRMATION -> {
                sayAndShow("این فرمان ممکنه اقدام حساسی انجام بده؛ اجرای خودکارش از طریق کنترل صفحه مجاز نیست.")
                return true
            }
            FreefallCommandGrammar.Safety.ALLOW -> Unit
        }

        if (command.operation == FreefallCommandGrammar.Operation.OPEN_APP ||
            command.operation == FreefallCommandGrammar.Operation.COPY_SCREEN) return false

        if (!ScreenTextAccessibilityService.isEnabled()) {
            sayAndShow("برای کنترل عناصر برنامه‌های دیگر، دسترسی دسترس‌پذیری را فعال کن.")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return true
        }

        val succeeded = when (command.operation) {
            FreefallCommandGrammar.Operation.CLICK_TEXT ->
                ScreenTextAccessibilityService.clickText(command.target.orEmpty())
            FreefallCommandGrammar.Operation.TYPE_TEXT -> {
                val payload = command.payload.orEmpty()
                val target = command.target
                if (target.isNullOrBlank()) ScreenTextAccessibilityService.typeText(payload)
                else ScreenTextAccessibilityService.typeTextInField(target, payload)
            }
            FreefallCommandGrammar.Operation.SCROLL_DOWN -> ScreenTextAccessibilityService.scroll(true)
            FreefallCommandGrammar.Operation.SCROLL_UP -> ScreenTextAccessibilityService.scroll(false)
            FreefallCommandGrammar.Operation.READ_SCREEN -> {
                val visibleText = ScreenTextAccessibilityService.readActiveScreenText()
                if (visibleText.isNullOrBlank()) false else {
                    resultLabel.text = visibleText
                    if (isVoiceResponseEnabled()) {
                        textToSpeech?.speak(
                            visibleText.take(1500),
                            TextToSpeech.QUEUE_FLUSH,
                            null,
                            "freefall_screen_read"
                        )
                    }
                    true
                }
            }
            FreefallCommandGrammar.Operation.BACK -> ScreenTextAccessibilityService.goBack()
            FreefallCommandGrammar.Operation.HOME -> ScreenTextAccessibilityService.goHome()
            FreefallCommandGrammar.Operation.WAIT -> {
                val seconds = command.payload?.toLongOrNull() ?: return true
                mainHandler.postDelayed({ sayAndShow("زمان انتظار تمام شد.") }, seconds * 1000L)
                return true
            }
            FreefallCommandGrammar.Operation.OPEN_APP,
            FreefallCommandGrammar.Operation.COPY_SCREEN -> return false
        }
        sayAndShow(
            if (succeeded) "انجام شد و فرمان به اندروید ارسال شد."
            else "نتوانستم این عمل را روی صفحه انجام بدهم؛ ممکن است برنامه اجازهٔ دسترسی ندهد."
        )
        return true
    }

    private fun isScreenCopyCommand(text: String): Boolean {
        val copyAction = listOf("کپی کن", "کپی بگیر", "کپی‌برداری کن", "بردار کپی کن")
            .any { text.contains(it) }
        val target = listOf("صفحه", "متن", "پیام", "نوشته", "این رو", "اینو", "مطالب")
            .any { text.contains(it) }
        return copyAction && target
    }

    private fun handleScreenCopyCommand(text: String): Boolean {
        if (!isScreenCopyCommand(text)) return false
        if (!ScreenTextAccessibilityService.isEnabled()) {
            sayAndShow("برای کپی متن از برنامه‌های دیگر، دسترسی کپی متن صفحه را یک‌بار در تنظیمات دسترس‌پذیری فعال کن.")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return true
        }
        val copied = ScreenTextAccessibilityService.copyFromActiveScreen()
        sayAndShow(if (copied) "متن قابل‌خواندن صفحه کپی شد." else "متن قابل‌کپی در این صفحه پیدا نکردم؛ ممکنه صفحه اجازه خواندن متن نده.")
        return true
    }

    private fun setFlashlight(enabled: Boolean) {
        try {
            val cameraManager = getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId == null) sayAndShow("چراغ قوه در این گوشی در دسترس نیست.")
            else {
                cameraManager.setTorchMode(cameraId, enabled)
                sayAndShow(if (enabled) "چراغ قوه روشن شد." else "چراغ قوه خاموش شد.")
            }
        } catch (_: Exception) {
            sayAndShow("کنترل چراغ قوه ممکن نشد.")
        }
    }

    private fun prepareSmsCommand(text: String) {
        // Normalize only the command/recipient. The SMS body must remain exactly
        // what the user dictated; command aliases must never rewrite message text.
        val raw = text.trim()
        val markerRegex = Regex(
            "(?<![\\p{L}\\p{N}])(بگو|که|متن پیامک|متن اس ام اس|متن پیام|متن|بنویس)(?![\\p{L}\\p{N}])"
        )
        val marker = markerRegex.find(raw)
        if (marker == null) {
            val recipientOnly = stripSmsKeywords(normalizePersian(raw))
            if (recipientOnly.isNotBlank()) {
                pendingSmsRecipient = recipientOnly
                sayAndShow("متن پیامک برای $recipientOnly رو بگو.")
                mainHandler.postDelayed({ startListening() }, 2600)
            } else {
                sayAndShow("متن پیام و نام گیرنده رو با هم بگو؛ مثلاً: به علی پیامک بده، بگو سلام.")
            }
            return
        }

        val recipientText = normalizePersian(raw.substring(0, marker.range.first))
        val body = raw.substring(marker.range.last + 1).trim().trimStart('،', ':', '-', ' ')
        if (body.isBlank()) {
            sayAndShow("متن پیام خالیه. لطفاً متن پیامک رو بگو.")
            return
        }
        val recipientEntities = PersianIntentRecognizer.extractEntities("$recipientText پیامک بفرست")
        val recipient = recipientEntities.contactName ?: stripSmsKeywords(recipientText)
        if (recipient.isBlank()) {
            sayAndShow("پیامک رو برای چه کسی بفرستم؟ نام مخاطب یا شماره رو بگو.")
            return
        }
        resolveSmsContactOrNumber(recipient, body)
    }

    private fun resolveSmsContactOrNumber(recipient: String, body: String) {
        val number = extractPhoneNumber(recipient)
        if (number != null) {
            requestSmsPermissionAndConfirm(SmsDraft(recipient, number, body))
            return
        }
        resolveSmsContact(recipient, body)
    }

    private fun stripSmsKeywords(value: String): String {
        val phrases = smsCommandPhrases + listOf(
            "لطفاً", "لطفا", "خواهشا", "خواهش می کنم", "میشه", "می تونی", "میتونی",
            "همین", "الان", "دیگه", "برام", "برای من", "به", "برای", "با",
            "یه", "یک", "رو", "را", "بفرست", "بده", "ارسال", "کن",
            "پیام بده", "پیام بفرست", "پیامک بزن", "اس ام اس بزن", "پیام بزن"
        )
        return removeWholePhrases(value, phrases)
    }

    private fun resolveSmsContact(name: String, body: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            pendingSmsContactName = name
            pendingSmsBody = body
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_CONTACTS), 1004)
            return
        }
        val matches = linkedMapOf<Long, Pair<String, String>>()
        val wanted = contactSearchKeys(name)
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numberCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val display = cursor.getString(nameCol) ?: continue
                val phone = cursor.getString(numberCol)?.trim().orEmpty()
                if (phone.isBlank()) continue
                val keys = contactSearchKeys(display)
                val matched = keys.any { key -> wanted.any { w ->
                    key == w || (w.length >= 2 && key.length >= 2 && (key.contains(w) || w.contains(key)))
                } }
                if (matched) matches.putIfAbsent(cursor.getLong(idCol), display to phone)
            }
        }
        when (matches.size) {
            0 -> sayAndShow("مخاطبی با نام $name پیدا نکردم. شماره رو مستقیم بگو.")
            1 -> {
                val found = matches.values.first()
                requestSmsPermissionAndConfirm(SmsDraft(found.first, found.second, body))
            }
            else -> sayAndShow("چند مخاطب با نام $name پیدا کردم. لطفاً شماره کامل گیرنده رو بگو تا اشتباهی پیام ارسال نشه.")
        }
    }

    private var pendingSmsContactName: String? = null
    private var pendingSmsBody: String? = null

    private fun requestSmsPermissionAndConfirm(draft: SmsDraft) {
        pendingSmsConfirmation = draft
        smsConfirmationRetries = 0
        val spokenNumber = draft.number.toCharArray().joinToString(" ")
        sayAndShow("می‌خواهم این پیام را برای ${draft.recipientLabel} به شماره $spokenNumber بفرستم: ${draft.body}. تأیید می‌کنی؟ بگو بله یا نه.")
        mainHandler.postDelayed({ startListening() }, 5000)
    }

    private fun handleSmsConfirmation(answer: String) {
        val no = listOf("نه", "نخیر", "لغو", "لغوش کن", "بیخیال", "بی خیال", "بیخیال شو",
            "صبر کن", "فعلا نه", "فعلاً نه", "نمیخوام", "نمی خوام")
        val yes = listOf("بله", "آره", "اره", "باشه", "باشه بفرست", "اوکی", "اوکیه",
            "درسته", "درست گفتی", "تأیید", "تایید", "تأیید می کنم", "تایید میکنم",
            "حتما", "حتماً", "ارسال کن", "ارسالش کن", "بفرست", "بفرستش", "بزن")
        when {
            no.any { answer == it || answer.startsWith("$it ") } -> {
                pendingSmsConfirmation = null
                smsConfirmationRetries = 0
                sayAndShow("ارسال پیامک لغو شد.")
            }
            yes.any { answer == it || answer.startsWith("$it ") } -> {
                val draft = pendingSmsConfirmation ?: return
                pendingSmsConfirmation = null
                smsConfirmationRetries = 0
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                    pendingSmsConfirmation = draft
                    ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.SEND_SMS), 1003)
                } else sendSmsNow(draft)
            }
            else -> {
                sayAndShow("متوجه نشدم. برای ارسال بگو بله؛ برای لغو بگو نه.")
                mainHandler.postDelayed({ startListening() }, 2200)
            }
        }
    }

    private fun sendSmsNow(draft: SmsDraft) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            pendingSmsConfirmation = draft
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.SEND_SMS), 1003)
            return
        }
        try {
            val smsManager = if (Build.VERSION.SDK_INT >= 31) getSystemService(SmsManager::class.java) else SmsManager.getDefault()
            val parts = smsManager.divideMessage(draft.body)
            if (parts.size > 1) smsManager.sendMultipartTextMessage(draft.number, null, parts, null, null)
            else smsManager.sendTextMessage(draft.number, null, draft.body, null, null)
            sayAndShow("درخواست ارسال پیامک به ${draft.recipientLabel} به سیستم اندروید تحویل شد؛ تحویل نهایی پیامک هنوز تأیید نشده است.")
        } catch (e: Exception) {
            sayAndShow("ارسال پیامک انجام نشد: ${e.message ?: "خطای نامشخص"}")
        }
    }

    // ---------- Persian intent classification ----------

    private enum class IntentType {
        CALL_CONTACT,
        SEND_SMS,
        MUSIC_SEARCH,
        WEB_SEARCH,
        OPEN_APP_OR_SETTINGS,
        MESSENGER_TYPING,
        VOLUME_UP,
        VOLUME_DOWN,
        VOLUME_MUTE,
        UNKNOWN
    }

    private val callCommandPhrases = listOf(
        "زنگ بزن",
        "زنگ بزن به",
        "یه زنگ بزن",
        "یک زنگ بزن",
        "یه زنگ به",
        "یک زنگ به",
        "بهش زنگ بزن",
        "بهش یه زنگ بزن",
        "بهش تلفن کن",
        "بهش تماس بگیر",
        "تماس بگیر",
        "تماس بگیر با",
        "یه تماس بگیر",
        "یک تماس بگیر",
        "یه تماس با",
        "یک تماس با",
        "باهاش تماس بگیر",
        "باهاش زنگ بزن",
        "با او تماس بگیر",
        "باهاش حرف بزن",
        "باهاش صحبت کن",
        "تلفن کن",
        "تلفن بزن",
        "یه تلفن بزن",
        "یک تلفن بزن",
        "بهش تلفن بزن",
        "بهش زنگ بزن لطفا",
        "لطفا زنگ بزن",
        "لطفاً زنگ بزن",
        "لطفا تماس بگیر",
        "لطفاً تماس بگیر",
        "لطفا تلفن کن",
        "لطفاً تلفن کن",
        "میشه زنگ بزنی",
        "میشه تماس بگیری",
        "میشه بهش زنگ بزنی",
        "میشه بهش تماس بگیری",
        "میتونی زنگ بزنی",
        "می تونی زنگ بزنی",
        "میتونی تماس بگیری",
        "می تونی تماس بگیری",
        "یه زنگ بهش بزن",
        "یک زنگ بهش بزن",
        "یه تماس بهش بگیر",
        "یک تماس بهش بگیر",
        "بهش زنگ بزن ببین",
        "زنگش بزن",
        "بهش زنگش بزن",
        "زنگ بزن بهش",
        "تماس بگیر باهاش",
        "تماس برقرار کن",
        "برام تماس بگیر",
        "برام زنگ بزن",
        "برام تلفن کن",
        "برای من زنگ بزن",
        "برای من تماس بگیر",
        "یه زنگ بزن بهش",
        "یک زنگ بزن بهش",
        "باهاش تماس برقرار کن",
        "باهاش تماس بگیر لطفا",
        "باهاش زنگ بزن لطفا",
        "شماره گیری کن",
        "شماره‌گیری کن",
        "شماره رو بگیر",
        "شماره را بگیر",
        "این شماره رو بگیر",
        "این شماره را بگیر",
        "به این شماره زنگ بزن",
        "با این شماره تماس بگیر",
        "با این شماره زنگ بزن",
        "به این شماره تماس بگیر",
        "زنگ بزن به این شماره",
        "تماس بگیر با این شماره",
        "این شماره رو شماره گیری کن",
        "این شماره را شماره گیری کن",
        "شماره رو بگیر برام",
        "شماره را بگیر برام",
        "یه تماس برقرار کن",
        "یک تماس برقرار کن",
        "تماس برقرار کن با",
        "برقرار کن تماس",
        "زنگ بزن لطفا",
        "زنگ بزن دیگه",
        "یه زنگ بزن دیگه",
        "تماس بگیر دیگه",
        "یه تماس بزن",
        "یک تماس بزن",
        "بهش زنگ بزن الان",
        "الان زنگ بزن",
        "الان تماس بگیر",
        "همین الان زنگ بزن",
        "همین الان تماس بگیر",
        "بهش زنگ بزن برام",
        "بهش تماس بگیر برام",
        "بهش تلفن بزن برام",
        "برو بهش زنگ بزن",
        "برو زنگ بزن",
        "برو تماس بگیر",
        "یه زنگ بهش بزن لطفا",
        "باهاش زنگ بزن الان"
    )

    private fun isCallCommand(text: String): Boolean = callCommandPhrases.any { text.contains(it) }
    private val smsCommandPhrases = listOf(
        "اس ام اس بده",
        "اس‌ام‌اس بده",
        "اس ام اس بفرست",
        "اس‌ام‌اس بفرست",
        "پیامک بده",
        "پیامک بفرست",
        "پیامک ارسال کن",
        "اس ام اس ارسال کن",
        "یه اس ام اس بده",
        "یک اس ام اس بده",
        "یه اس ام اس بفرست",
        "یک اس ام اس بفرست",
        "یه پیامک بده",
        "یک پیامک بده",
        "یه پیامک بفرست",
        "یک پیامک بفرست",
        "بهش پیامک بده",
        "بهش پیامک بفرست",
        "بهش اس ام اس بده",
        "بهش اس ام اس بفرست",
        "براش پیامک بفرست",
        "براش پیامک بده",
        "براش اس ام اس بفرست",
        "براش اس ام اس بده",
        "به این شماره پیامک بده",
        "به این شماره پیامک بفرست",
        "به این شماره اس ام اس بده",
        "به این شماره اس ام اس بفرست",
        "به شماره پیامک بده",
        "به شماره پیامک بفرست",
        "به شماره اس ام اس بده",
        "به شماره اس ام اس بفرست",
        "برای علی پیامک بفرست",
        "برای علی پیامک بده",
        "یه پیام براش بفرست",
        "یک پیام براش بفرست",
        "یه پیام بهش بده",
        "یک پیام بهش بده",
        "بهش پیام بده",
        "بهش پیام بفرست",
        "پیام بده به",
        "پیام بفرست به",
        "یه پیام بفرست به",
        "یک پیام بفرست به",
        "یه پیام بده به",
        "یک پیام بده به",
        "براش یه پیام بفرست",
        "براش یک پیام بفرست",
        "براش یه پیام بده",
        "براش یک پیام بده",
        "بهش یه اس ام اس بزن",
        "بهش یک اس ام اس بزن",
        "یه اس ام اس براش بزن",
        "یک اس ام اس براش بزن",
        "یه پیامک براش بزن",
        "یک پیامک براش بزن",
        "پیامک کن به",
        "اس ام اس کن به",
        "بهش پیامک کن",
        "بهش اس ام اس کن",
        "میشه پیامک بفرستی",
        "میشه اس ام اس بفرستی",
        "میشه بهش پیام بدی",
        "میشه براش پیام بفرستی",
        "میتونی پیامک بدی",
        "می تونی پیامک بدی",
        "میتونی اس ام اس بدی",
        "می تونی اس ام اس بدی",
        "لطفا پیامک بفرست",
        "لطفاً پیامک بفرست",
        "لطفا اس ام اس بفرست",
        "لطفاً اس ام اس بفرست",
        "لطفا بهش پیام بده",
        "لطفاً بهش پیام بده",
        "برام پیامک بفرست",
        "برای من پیامک بفرست",
        "برام اس ام اس بفرست",
        "برای من اس ام اس بفرست",
        "برام پیام بده",
        "برای من پیام بده",
        "الان پیامک بفرست",
        "همین الان پیامک بفرست",
        "الان اس ام اس بده",
        "همین الان اس ام اس بده",
        "الان بهش پیام بده",
        "همین الان بهش پیام بده",
        "یه متن براش بفرست",
        "یک متن براش بفرست",
        "متن پیامک رو بفرست",
        "متن اس ام اس رو بفرست",
        "پیام متنی ارسال کن",
        "پیام متنی بفرست",
        "بهش پیامک بزن",
        "بهش اس ام اس بزن",
        "پیامک رو بفرست",
        "اس ام اس رو بفرست",
        "پیام رو براش بفرست",
        "پیام را براش بفرست",
        "یه پیامک ارسال کن",
        "یک پیامک ارسال کن"
    )

    private fun isSmsCommand(text: String): Boolean =
        smsCommandPhrases.any { text.contains(it) } ||
            listOf("پیام بده", "پیام بفرست", "یه پیام بده", "یک پیام بده",
                "پیامک بزن", "اس ام اس بزن", "پیام بزن").any { text.contains(it) }

    private fun normalizePersian(text: String): String {
        // First normalize natural spoken Persian, then apply the app's curated
        // device vocabulary so every feature receives the same canonical text.
        return PhoneVocabulary.normalizeCommand(PersianCommandEngine.normalize(text))
    }

    private fun isQuestionOrAmbiguous(text: String): Boolean {
        // Do not mistake action requests such as «چه آهنگی پخش کن» for questions.
        val actionMarkers = listOf(
            "باز کن", "تماس بگیر", "زنگ بزن", "پیامک", "پیام بده",
            "بفرست", "پخش کن", "زیاد کن", "کم کن", "خاموش کن",
            "روشن کن", "جستجو کن", "سرچ کن", "اجرا کن", "ببر بالا",
            "بی صدا کن"
        )
        val containsAction = actionMarkers.any { text.contains(it) }
        if ((text.endsWith("؟") || text.endsWith("?")) && !containsAction) return true

        val questionStarts = listOf(
            "آیا ", "چرا ", "چگونه ", "چطور ", "چطوری ",
            "کجا ", "کی ", "چی ", "چه کسی ", "چه چیزی "
        )
        if (!containsAction && questionStarts.any { text.startsWith(it) }) return true
        if (text.length < 3) return true

        // Contradictory volume directions need clarification.
        val hasUp = text.contains("زیاد") || text.contains("بالا")
        val hasDown = text.contains("کم") || text.contains("پایین")
        return hasUp && hasDown
    }

    // Hundreds of natural Persian variants map to one semantic action:
    // launch the messaging app's main screen (never compose/send an SMS).
    private val messagingOpenCommandPhrases: List<String> by lazy {
        val targets = listOf(
            "برنامه اس ام اس", "برنامه اس‌ام‌اس", "برنامه sms", "اپلیکیشن اس ام اس",
            "اپلیکیشن sms", "اپ اس ام اس", "اپ sms", "برنامه پیامک", "اپ پیامک",
            "اپلیکیشن پیامک", "برنامه پیام ها", "برنامه پیام‌ها", "برنامه پیامها",
            "برنامه پیام رسان", "برنامه پیام‌رسان", "برنامه messages", "اس ام اس",
            "اس‌ام‌اس", "sms", "پیامک", "پیام ها", "پیام‌ها", "پیامها",
            "پیام رسان", "پیام‌رسان", "messaging", "messages"
        )
        val actions = listOf(
            "باز کن", "بازش کن", "اجرا کن", "اجراش کن", "راه بنداز",
            "راه‌اندازی کن", "بیار بالا", "بیارش بالا", "بالا بیار",
            "بیاور بالا", "بیار جلو", "باز کن برام", "بازش کن برام",
            "اجرا کن برام", "فعال کن", "ببر بالا", "بیارش جلو"
        )
        val variants = mutableSetOf<String>()
        for (target in targets) {
            for (action in actions) {
                variants += "$target رو $action"
                variants += "$target را $action"
                variants += "لطفا $target رو $action"
                variants += "لطفاً $target را $action"
            }
        }
        val entryPhrases = listOf("برو توی", "برو تو", "برو داخل", "وارد شو به", "برو به")
        for (target in targets) {
            for (entry in entryPhrases) {
                variants += "$entry $target"
                variants += "لطفا $entry $target"
            }
        }
        variants.toList()
    }

    private fun isOpenAppCommand(text: String): Boolean {
        val value = normalizePersian(text)
        if (listOf(
                "باز نکن", "بازش نکن", "اجرا نکن", "اجراش نکن",
                "نرو تو", "وارد نشو", "نمیخوام باز کنی", "نمی خواهم باز کنی"
            ).any { value.contains(it) }) return false
        if (messagingOpenCommandPhrases.any { value.contains(it) }) return true

        val hasOpenVerb = listOf(
            "باز کن", "بازش کن", "بازش", "اجرا کن", "اجراش کن",
            "راه بنداز", "راه‌اندازی کن", "بیار بالا", "بیارش بالا",
            "بیار جلو", "بیاور بالا", "بالا بیار", "ببر بالا",
            "فعال کن", "برو تو", "برو توی", "برو داخل", "وارد شو",
            "وارد برنامه", "برو به"
        ).any { value.contains(it) }
        if (!hasOpenVerb) return false

        // Any explicit app name is a valid target; do not limit this to SMS aliases.
        val target = stripOpenKeywords(value)
        return target.isNotBlank()
    }

    private fun handleOpenAppCommand(text: String): Boolean {
        if (!isOpenAppCommand(text)) return false
        val value = normalizePersian(text)
        val smsTarget = listOf(
            "اس ام اس", "اس‌ام‌اس", "sms", "messaging", "messages",
            "پیامک", "پیام ها", "پیام‌ها", "پیامها", "پیام رسان",
            "پیامرسان", "برنامه پیام", "پیام"
        ).any { value.contains(it) }
        if (smsTarget) {
            return openMessagingApp()
        }
        val appEntity = PersianIntentRecognizer.extractEntities(value).appName
        val target = appEntity ?: stripOpenKeywords(value)
        if (target.isBlank()) {
            sayAndShow("اسم برنامه‌ای که می‌خوای باز کنم رو بگو.")
            return true
        }
        return openAppOrSettings(target)
    }

    private fun openMessagingApp(): Boolean {
        try {
            val messagingIntent = Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_MESSAGING")
            messagingIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(messagingIntent)
                sayAndShow("درخواست باز کردن برنامه پیامک به اندروید ارسال شد.")
                return true
            } catch (_: android.content.ActivityNotFoundException) {
                // Fall through to known messaging packages.
            }
            val knownPackages = listOf("com.samsung.android.messaging", "com.google.android.apps.messaging")
            for (packageName in knownPackages) {
                val launch = packageManager.getLaunchIntentForPackage(packageName)
                if (launch != null) {
                    startActivity(launch)
                    sayAndShow("درخواست باز کردن برنامه پیامک به اندروید ارسال شد.")
                    return true
                }
            }
            sayAndShow("برنامه پیامک پیش‌فرض روی گوشی پیدا نشد.")
            return false
        } catch (_: Exception) {
            sayAndShow("نتونستم برنامه پیامک رو باز کنم.")
            return false
        }
    }

    private fun classifyIntent(text: String): IntentType {
        // Preserve the established high-confidence contact/SMS detectors first.
        if (isSmsCommand(text)) return IntentType.SEND_SMS
        if (isCallCommand(text)) return IntentType.CALL_CONTACT

        // Stage 1: shared Persian intent recognition. This recognizer combines
        // action + target instead of relying on a single keyword. Specialized
        // handlers (app launch, speaker, brightness, SMS confirmation) still
        // run earlier in handlePersianCommand and retain their safety checks.
        when (PersianIntentRecognizer.recognize(text).intent) {
            PersianIntentRecognizer.Intent.CALL -> return IntentType.CALL_CONTACT
            PersianIntentRecognizer.Intent.SEND_SMS -> return IntentType.SEND_SMS
            PersianIntentRecognizer.Intent.MUSIC -> return IntentType.MUSIC_SEARCH
            PersianIntentRecognizer.Intent.WEB_SEARCH -> return IntentType.WEB_SEARCH
            PersianIntentRecognizer.Intent.OPEN_APP -> return IntentType.OPEN_APP_OR_SETTINGS
            PersianIntentRecognizer.Intent.MESSENGER -> return IntentType.MESSENGER_TYPING
            PersianIntentRecognizer.Intent.VOLUME_UP -> return IntentType.VOLUME_UP
            PersianIntentRecognizer.Intent.VOLUME_DOWN -> return IntentType.VOLUME_DOWN
            PersianIntentRecognizer.Intent.VOLUME_MUTE -> return IntentType.VOLUME_MUTE
            else -> Unit
        }

        // Legacy fallbacks remain during migration so existing supported
        // commands are not lost while the semantic stages are added in order.
        // Volume control.
        if (listOf("صدا را زیاد کن", "صدا زیاد کن", "صدا را بالا کن", "بالا کن صدای",
            "بلندتر کن صدای", "بلندتر صدای", "ولوم گوشی رو زیاد کن", "ولوم رو زیاد کن",
            "صدای گوشی رو زیاد کن", "صدای گوشی را زیاد کن", "صداشو زیاد کن").any { text.contains(it) }) {
            return IntentType.VOLUME_UP
        }
        if (listOf("صدا را کم کن", "صدا کم کن", "صدا را پایین کن", "پایین کن صدای",
            "کمتر کن صدای", "کمتر صدای", "ولوم گوشی رو کم کن", "ولوم رو کم کن",
            "صدای گوشی رو کم کن", "صدای گوشی را کم کن", "صداشو کم کن").any { text.contains(it) }) {
            return IntentType.VOLUME_DOWN
        }
        if (listOf("بی صدا کن", "صدا را خاموش", "صوت خاموش", "موت کن صدای",
            "خاموش کن صدای", "ولوم رو قطع کن", "صدای گوشی رو قطع کن").any { text.contains(it) }) {
            return IntentType.VOLUME_MUTE
        }

        // Music search.
        if (text.contains("آهنگ") || text.contains("موزیک") || text.contains("موسیقی")) {
            return IntentType.MUSIC_SEARCH
        }

        // Messenger typing.
        if (text.contains("تایپ در مسنجر") || text.contains("مسنجر")) {
            return IntentType.MESSENGER_TYPING
        }

        // Open app / settings.
        if (text.contains("باز کن") || text.contains("بازش کن") || text.contains("شروع کن") || text.contains("اجرا کن")) {
            return IntentType.OPEN_APP_OR_SETTINGS
        }

        // Generic web search keywords.
        if (text.contains("جستجو") || text.contains("سرچ") || text.contains("بگرد") ||
            text.contains("serach") || text.contains("search") ||
            text.contains("پیدا کن") || text.contains("پیدا کردن") || text.contains("جستو جو")) {
            return IntentType.WEB_SEARCH
        }

        return IntentType.UNKNOWN
    }

    private fun removeWholePhrases(input: String, phrases: List<String>): String {
        var result = input
        for (phrase in phrases.distinct().sortedByDescending { it.length }) {
            val pattern = Regex(
                "(?<![\\p{L}\\p{N}])" + Regex.escape(phrase) + "(?![\\p{L}\\p{N}])"
            )
            result = pattern.replace(result, " ")
        }
        return result.replace(Regex("\\s+"), " ").trim()
    }

    private fun stripCallKeywords(text: String): String {
        val phrases = callCommandPhrases + listOf(
            "لطفاً", "لطفا", "خواهشا", "خواهش می کنم", "میشه", "می تونی", "میتونی",
            "همین", "الان", "دیگه", "برام", "برای من", "به", "با", "یه", "یک",
            "رو", "را", "بزن", "بگیری", "بزنی", "بگیر", "کن"
        )
        return removeWholePhrases(text, phrases)
    }

    private fun stripMusicKeywords(text: String): String {
        return removeWholePhrases(text, listOf(
            "آهنگ", "موزیک", "موسیقی", "پخش کن", "پیدا کن", "بذار", "بگذار",
            "برام", "برای من", "لطفا", "لطفاً", "یه", "یک"
        )).trim()
    }

    private fun stripSearchKeywords(text: String): String {
        return removeWholePhrases(text, listOf(
            "جستجو کن", "جستجو", "سرچ کن", "سرچ", "search", "serach",
            "پیدا کن", "پیدا کردن", "پیداش کن", "بگرد", "تو اینترنت",
            "توی اینترنت", "توی گوگل", "تو گوگل", "در گوگل",
            "برام", "برای من", "لطفا", "لطفاً"
        )).trim()
    }

    private fun stripOpenKeywords(text: String): String {
        val phrases = listOf(
            "لطفاً", "لطفا", "خواهشا", "خواهش می کنم", "میشه", "می شه",
            "می تونی", "میتونی", "برام", "برای من", "همین الان", "الان",
            "برنامه", "اپلیکیشن", "اپ", "رو", "را", "رو هم", "رو برام",
            "بازش کن", "باز کن", "بازش", "اجراش کن", "اجرا کن", "اجرا",
            "راه بنداز", "راه‌اندازی کن", "راه اندازی کن", "بیار بالا",
            "بیارش بالا", "بیار جلو", "بیاور بالا", "بالا بیار", "ببر بالا",
            "فعال کن", "برو توی", "برو تو", "برو داخل", "وارد شو به",
            "وارد شو", "وارد برنامه", "برو به", "بازش", "کن"
        )
        return removeWholePhrases(text, phrases)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun openAppOrSettings(name: String): Boolean {
        val target = normalizePersian(name)
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (target.isBlank()) {
            sayAndShow("اسم برنامه رو واضح‌تر بگو.")
            return false
        }

        // Common Persian/English names are mapped to the labels users see on Android.
        val aliases = mapOf(
            "دوربین" to listOf("camera"), "گالری" to listOf("gallery", "photos", "تصاویر"),
            "عکس" to listOf("photos", "gallery"), "تلفن" to listOf("phone", "dialer"),
            "تماس" to listOf("phone", "dialer"), "مخاطبین" to listOf("contacts"),
            "دفترچه تلفن" to listOf("contacts"), "مرورگر" to listOf("browser", "chrome"),
            "اینترنت" to listOf("browser", "chrome", "internet"), "کروم" to listOf("chrome"),
            "ماشین حساب" to listOf("calculator"), "حسابگر" to listOf("calculator"),
            "ساعت" to listOf("clock"), "تقویم" to listOf("calendar"),
            "فایل ها" to listOf("files", "my files", "file manager"),
            "مدیریت فایل" to listOf("files", "my files", "file manager"),
            "دانلودها" to listOf("downloads"), "ضبط صدا" to listOf("voice recorder", "recorder"),
            "رکوردر" to listOf("recorder"), "تنظیمات" to listOf("settings"),
            "پلی استور" to listOf("play store"), "فروشگاه" to listOf("play store", "galaxy store"),
            "یوتیوب" to listOf("youtube"), "واتساپ" to listOf("whatsapp"),
            "تلگرام" to listOf("telegram"), "اینستاگرام" to listOf("instagram"),
            "فیس بوک" to listOf("facebook"), "فیسبوک" to listOf("facebook"),
            "نقشه" to listOf("maps"), "گوگل مپ" to listOf("maps"),
            "جیمیل" to listOf("gmail"), "ایمیل" to listOf("gmail", "email"),
            "موسیقی" to listOf("music"), "پخش موسیقی" to listOf("music"),
            "فایل" to listOf("files", "my files", "file manager")
        )
        val searchTerms = (listOf(target) + aliases[target].orEmpty()).map { normalizePersian(it) }.distinct()

        try {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val candidates = packageManager.queryIntentActivities(launcherIntent, 0)
                .mapNotNull { info ->
                    val activity = info.activityInfo ?: return@mapNotNull null
                    val label = normalizePersian(activity.loadLabel(packageManager).toString())
                    Triple(activity.packageName, label, activity.name)
                }
                .distinctBy { it.first }

            fun score(label: String): Int {
                val words = target.split(" ").filter { it.length > 1 }
                var best = 0
                for (term in searchTerms) {
                    if (term.isBlank()) continue
                    if (label == term) best = maxOf(best, 100)
                    else if (label.contains(term) || term.contains(label)) best = maxOf(best, 85)
                    else {
                        val matched = words.count { label.contains(it) }
                        if (words.isNotEmpty()) best = maxOf(best, (matched * 70) / words.size)
                    }
                }
                return best
            }

            val ranked = candidates.map { Triple(it.first, it.second, score(it.second)) }
                .filter { it.third >= 70 }
                .sortedByDescending { it.third }
            val best = ranked.firstOrNull()
            if (best != null && (ranked.size == 1 || best.third > ranked[1].third)) {
                val launch = packageManager.getLaunchIntentForPackage(best.first)
                if (launch != null) {
                    startActivity(launch)
                    sayAndShow("درخواست باز کردن برنامه ${best.second} به اندروید ارسال شد.")
                    return true
                }
            } else if (ranked.isNotEmpty()) {
                sayAndShow("چند برنامه با این اسم پیدا کردم. اسم دقیق‌تر برنامه رو بگو.")
                return false
            }

            // Settings pages are opened through supported Android intents.
            when (target.replace(" ", "")) {
                "تنظیمات", "setting", "settings", "ستینگ", "ستینگز" -> startActivity(Intent(Settings.ACTION_SETTINGS))
                "وایفای", "wifi", "wireless", "وايرلس" -> startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                "بلوتوث", "bluetooth", "بلوتوت" -> startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                "صدا", "صوت", "volume", "sound" -> startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
                "نمایشگر", "صفحه", "صفحنمایش", "display" -> startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
                "باتری", "battery" -> startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                "برنامهها", "اپها", "apps" -> startActivity(Intent(Settings.ACTION_APPLICATION_SETTINGS))
                "شبکه", "اینترنت", "network", "mobiledata", "دادههمراه" -> startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                "سیمکارت", "sim" -> startActivity(Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS))
                else -> {
                    sayAndShow("برنامه‌ای با نام «$name» بین برنامه‌های قابل اجرا پیدا نکردم. اسمش رو دقیق‌تر بگو.")
                    return false
                }
            }
            sayAndShow("درخواست باز کردن بخش تنظیمات به اندروید ارسال شد.")
            return true
        } catch (_: Exception) {
            sayAndShow("نتونستم برنامه «$name» رو باز کنم.")
            return false
        }
    }

    // ---------- Messenger typing ----------
    private fun openMessengerWithText(text: String) {
        messengerPanelVisible = false
        messengerInput.visibility = View.GONE
        messengerSendButton.visibility = View.GONE

        // Copy text to clipboard so the user can paste in Messenger.
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("messenger_text", text))

        // Try to open Facebook Messenger.
        val packageManager = packageManager
        val messengerPackages = listOf(
            "com.facebook.orca",       // Messenger
            "com.facebook.lite",       // Facebook Lite
            "com.facebook.katana"      // Facebook app
        )
        var opened = false
        for (pkg in messengerPackages) {
            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                startActivity(launchIntent)
                opened = true
                break
            }
        }

        if (opened) {
            Toast.makeText(this@MainActivity, getString(R.string.messenger_copied), Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this@MainActivity, getString(R.string.messenger_not_found), Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startWakeWordService()
        } else if (requestCode == 1005) {
            val desiredState = pendingTorchState
            pendingTorchState = null
            if (desiredState != null && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                setFlashlight(desiredState)
            } else if (desiredState != null) {
                sayAndShow("بدون اجازه دوربین، امکان کنترل چراغ قوه وجود ندارد.")
            }
        } else if (requestCode == 1003) {
            val draft = pendingSmsConfirmation
            if (draft != null && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pendingSmsConfirmation = null
                sendSmsNow(draft)
            } else if (draft != null) {
                pendingSmsConfirmation = null
                sayAndShow("بدون اجازه ارسال پیامک، نمی‌توانم پیام را بفرستم.")
            }
        } else if (requestCode == 1004) {
            val name = pendingSmsContactName
            val body = pendingSmsBody
            pendingSmsContactName = null
            pendingSmsBody = null
            if (name != null && body != null && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                resolveSmsContact(name, body)
            } else if (name != null) sayAndShow("برای پیدا کردن مخاطب، اجازه دسترسی به مخاطبین لازم است.")
        } else if (requestCode == 1002) {
            val name = pendingCallName
            pendingCallName = null
            if (name != null && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                findAndCallContact(name)
            } else if (name != null) {
                resultLabel.text = "برای پیدا کردن مخاطب، اجازه دسترسی به مخاطبین لازم است."
            }
        }
    }

    private fun requestContactCall(name: String) {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CONTACTS)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CALL_PHONE)
        }
        if (needed.isNotEmpty()) {
            pendingCallName = name
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 1002)
        } else {
            findAndCallContact(name)
        }
    }

    private fun findAndCallContact(requestedName: String) {
        val matchesByContact = linkedMapOf<Long, Pair<String, String>>()
        val wantedKeys = contactSearchKeys(requestedName)
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC"
        )?.use { cursor ->
            val contactIdIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numberIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val displayName = cursor.getString(nameIndex) ?: continue
                val number = cursor.getString(numberIndex)?.trim().orEmpty()
                if (number.isBlank()) continue
                val displayKeys = contactSearchKeys(displayName)
                val matched = displayKeys.any { displayKey -> wantedKeys.any { wantedKey ->
                    displayKey == wantedKey || (wantedKey.length >= 2 && displayKey.length >= 2 &&
                        (displayKey.contains(wantedKey) || wantedKey.contains(displayKey)))
                } }
                if (matched) {
                    val contactId = cursor.getLong(contactIdIndex)
                    // A contact can have multiple numbers; count the person only once.
                    if (!matchesByContact.containsKey(contactId)) {
                        matchesByContact[contactId] = displayName to number
                    }
                }
            }
        }
        val matches = matchesByContact.values.toList()
        if (matches.isEmpty()) {
            sayAndShow("مخاطبی با نام «$requestedName» پیدا نکردم.")
            return
        }
        if (matches.size == 1) {
            awaitingContactChoice = false
            pendingContactChoices = emptyList()
            val selected = matches.first()
            pendingNumberConfirmation = selected.second
            val spokenBack = selected.second.toCharArray().joinToString(" ")
            sayAndShow("مخاطب ${selected.first} با شماره $spokenBack پیدا شد. تماس بگیرم؟ بگو بله یا نه.")
            mainHandler.postDelayed({ startListening() }, 3500)
            return
        }
        pendingContactChoices = matches
        awaitingContactChoice = true
        voiceFollowUpRetries = 0
        val countText = when (matches.size) { 2 -> "دو تا"; 3 -> "سه تا"; 4 -> "چهار تا"; else -> "${matches.size} تا" }
        sayAndShow("من $countText $requestedName پیدا کردم. بگو اولی یا دومی.")
        mainHandler.postDelayed({ startListening() }, 2300)
    }

    private fun normalizeSpokenDigits(value: String): String {
        val out = StringBuilder()
        value.forEach { ch ->
            when (ch) {
                in '۰'..'۹' -> out.append(('0'.code + (ch.code - '۰'.code)).toChar())
                in '٠'..'٩' -> out.append(('0'.code + (ch.code - '٠'.code)).toChar())
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    private fun extractPhoneNumber(text: String): String? {
        val digits = normalizeSpokenDigits(text).filter { it in '0'..'9' }
        // Keep every digit exactly as spoken; never truncate a phone number.
        return digits.takeIf { it.length in 10..15 && (it.startsWith("09") || it.startsWith("00") || it.startsWith("49") || it.startsWith("98")) }
    }

    private fun isDirectCallPhrase(text: String): Boolean {
        return isCallCommand(text)
    }

    private fun handleDirectNumberConfirmation(answer: String) {
        val yes = listOf("بله", "آره", "اره", "باشه", "اوکی", "اوکیه", "درسته",
            "درست گفتی", "تأیید", "تایید", "تأیید می کنم", "تایید میکنم",
            "حتما", "حتماً", "زنگ بزن", "تماس بگیر", "بزن", "انجام بده")
        val no = listOf("نه", "نخیر", "لغو", "لغوش کن", "بیخیال", "بی خیال",
            "بیخیال شو", "صبر کن", "فعلا نه", "فعلاً نه", "نمیخوام", "نمی خوام")
        when {
            no.any { answer == it || answer.startsWith("$it ") || answer.contains(it) } -> {
                pendingNumberConfirmation = null
                sayAndShow("تماس لغو شد.")
            }
            yes.any { answer == it || answer.startsWith("$it ") || answer.contains(it) } -> {
                val number = pendingNumberConfirmation ?: return
                pendingNumberConfirmation = null
                sayAndShow("تأیید شد. در حال تماس با شماره.")
                placeCall(number)
            }
            else -> {
                sayAndShow("متوجه نشدم. برای تماس بگو بله یا آره؛ برای لغو بگو نه.")
                mainHandler.postDelayed({ startListening() }, 2200)
            }
        }
    }

    private fun contactSearchKeys(value: String): Set<String> {
        val normalized = normalizePersian(value).replace(Regex("[^\\p{L}\\p{N}]"), "")
        val latin = buildString {
            normalized.forEach { ch ->
                append(when (ch) {
                    'ا', 'آ' -> "a"; 'ب' -> "b"; 'پ' -> "p"; 'ت', 'ط' -> "t"
                    'ث', 'س', 'ص' -> "s"; 'ج' -> "j"; 'چ' -> "ch"; 'ح', 'ه' -> "h"
                    'خ' -> "kh"; 'د' -> "d"; 'ذ', 'ز', 'ظ', 'ض' -> "z"; 'ر' -> "r"
                    'ژ' -> "zh"; 'ش' -> "sh"; 'غ' -> "gh"; 'ف' -> "f"; 'ق' -> "gh"
                    'ک' -> "k"; 'گ' -> "g"; 'ل' -> "l"; 'م' -> "m"; 'ن' -> "n"
                    'و' -> "v"; 'ی' -> "i"; 'ع' -> "a"; else -> ch.toString()
                })
            }
        }
        return setOf(normalized, latin).filter { it.isNotBlank() }.toSet()
    }

    private fun handleContactChoice(answer: String) {
        val ordinalIndex = when (answer) {
            "اول", "اولی", "یک", "یکی", "نفر اول", "شماره یک", "1" -> 0
            "دوم", "دومی", "دو", "نفر دوم", "شماره دو", "2" -> 1
            else -> -1
        }
        val answerKeys = contactSearchKeys(answer)
        val nameMatches = pendingContactChoices.indices.filter { index ->
            contactSearchKeys(pendingContactChoices[index].first).any { it in answerKeys }
        }
        val index = if (ordinalIndex >= 0) ordinalIndex else nameMatches.singleOrNull() ?: -1
        if (index !in pendingContactChoices.indices) {
            sayAndShow("متوجه نشدم؛ بگو اولی یا دومی.")
            voiceFollowUpRetries = 0
            mainHandler.postDelayed({ startListening() }, 1800)
            return
        }
        val selected = pendingContactChoices[index]
        pendingContactChoices = emptyList()
        awaitingContactChoice = false
        voiceFollowUpRetries = 0
        pendingNumberConfirmation = selected.second
        val spokenBack = selected.second.toCharArray().joinToString(" ")
        sayAndShow("مخاطب ${selected.first} انتخاب شد؛ با شماره $spokenBack تماس بگیرم؟ بگو بله یا نه.")
        mainHandler.postDelayed({ startListening() }, 3500)
    }

    private fun sayAndShow(message: String) {
        resultLabel.text = message
        val queueMode = if (executingPlannedCommands) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
        if (isVoiceResponseEnabled()) {
            textToSpeech?.speak(message, queueMode, null, "joyride_voice_prompt")
        }
    }

    private fun isVoiceResponseEnabled(): Boolean =
        getSharedPreferences("joyride_settings", Context.MODE_PRIVATE)
            .getBoolean("voice_responses_enabled", true)

    private fun placeCall(number: String) {
        val callUri = Uri.fromParts("tel", number, null)
        val canCall = ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val intent = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, callUri)
        try {
            startActivity(intent)
            resultLabel.text = if (canCall) "درخواست شروع تماس به اندروید ارسال شد؛ وصل‌شدن تماس هنوز تأیید نشده است." else "صفحه شماره‌گیری باز شد؛ برای شروع تماس لمس کنید."
        } catch (_: Exception) {
            resultLabel.text = "باز کردن صفحه تماس ممکن نشد."
        }
    }

    private fun openGemmaModelPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, modelPickerRequestCode)
        } catch (_: Exception) {
            gemmaStatusLabel.text = "انتخاب‌گر فایل در دسترس نیست."
        }
    }

    @Deprecated("Deprecated in Android API; retained for compatibility with this Activity.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != modelPickerRequestCode || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importAndTestGemmaModel(uri)
    }

    private fun restoreGemmaModelOnStartup() {
        val modelFile = java.io.File(filesDir, "models/${GemmaModelConnection.EXPECTED_FILE_NAME}")
        if (modelFile.isFile && modelFile.length() > 0L) {
            gemmaStatusLabel.text = "فایل Gemma 3 پیدا شد؛ در حال آزمایش اتصال واقعی…"
            connectGemmaModel(modelFile)
        } else {
            gemmaStatusLabel.text = "وضعیت Gemma 3: مدل انتخاب نشده است."
        }
    }

    private fun importAndTestGemmaModel(uri: Uri) {
        val displayName = contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

        if (!GemmaModelConnection.isSupportedFileName(displayName)) {
            gemmaStatusLabel.text =
                "فایل نامعتبر است. فایل ${GemmaModelConnection.EXPECTED_FILE_NAME} را انتخاب کن."
            return
        }

        gemmaConnectJob?.cancel()
        gemmaConnection?.close()
        gemmaConnection = null
        gemmaSelectButton.isEnabled = false
        gemmaStatusLabel.text = "در حال بررسی و کپی فایل مدل…"

        gemmaConnectJob = CoroutineScope(Dispatchers.IO + Job()).launch {
            val target = java.io.File(filesDir, "models/${GemmaModelConnection.EXPECTED_FILE_NAME}")
            try {
                target.parentFile?.mkdirs()
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "خواندن فایل انتخاب‌شده ممکن نشد." }
                    java.io.FileOutputStream(target).use { output ->
                        input.copyTo(output, bufferSize = 1024 * 1024)
                        output.fd.sync()
                    }
                }
                require(target.isFile && target.length() > 0L) {
                    "فایل مدل خالی است یا کامل کپی نشده است."
                }
                withContext(Dispatchers.Main) {
                    gemmaStatusLabel.text = "فایل دریافت شد؛ در حال بارگذاری Gemma 3 و اجرای تست…"
                    gemmaConnectJob = null
                    connectGemmaModel(target)
                }
            } catch (error: Exception) {
                target.delete()
                withContext(Dispatchers.Main) {
                    gemmaSelectButton.isEnabled = true
                    gemmaStatusLabel.text =
                        "خطا در دریافت فایل مدل: ${error.message ?: error.javaClass.simpleName}"
                }
            }
        }
    }

    private fun connectGemmaModel(modelFile: java.io.File) {
        gemmaConnectJob?.cancel()
        gemmaConnectJob = CoroutineScope(Dispatchers.IO + Job()).launch {
            val connection = GemmaModelConnection(modelFile, cacheDir)
            try {
                val answer = connection.connectAndTest()
                withContext(Dispatchers.Main) {
                    gemmaConnection?.close()
                    gemmaConnection = connection
                    gemmaSelectButton.isEnabled = true
                    gemmaStatusLabel.text =
                        "Gemma 3 متصل و آماده است ✓  |  پاسخ تست: ${answer.take(70)}"
                    Toast.makeText(
                        this@MainActivity,
                        "اتصال واقعی به Gemma 3 موفق بود.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (error: Exception) {
                connection.close()
                withContext(Dispatchers.Main) {
                    gemmaSelectButton.isEnabled = true
                    gemmaStatusLabel.text =
                        "فایل موجود است، اما اتصال Gemma 3 ناموفق بود: ${error.message ?: error.javaClass.simpleName}"
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        gemmaConnectJob?.cancel()
        gemmaConnection?.close()
        gemmaConnection = null
        stopListening()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun glassSurface(): GradientDrawable = GradientDrawable().apply {
        setColor(Color.argb(34, 220, 235, 255))
        cornerRadius = dp(20).toFloat()
        setStroke(dp(1), Color.argb(55, 190, 220, 255))
    }

    private fun dp(px: Int): Int = (resources.displayMetrics.density * px).roundToInt()

    // ---------- Inner classes ----------

    private inner class JoyWebViewClient : android.webkit.WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
            val url = request?.url?.toString() ?: ""
            openUrl(url)
            return true
        }
    }

    data class LocalMusicTrack(val id: Long, val title: String, val artist: String)
    data class SearchResult(val title: String, val url: String)
    data class SmsDraft(val recipientLabel: String, val number: String, val body: String)
}

// ---------- ViewModel (placeholder for future state) ----------

class SearchViewModel : ViewModel() {
}

class SearchViewModelFactory : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return SearchViewModel() as T
    }
}
