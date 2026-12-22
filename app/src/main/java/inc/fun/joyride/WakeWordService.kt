package inc.`fun`.joyride

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import java.util.Locale

/**
 * Offline wake-word listener. It deliberately uses Android's on-device recognizer only;
 * it never falls back to the network recognizer.
 *
 * Availability of the fa-IR acoustic model depends on the speech provider installed
 * on the device. If the provider does not have that offline model, the notification
 * reports the limitation instead of silently using an online service.
 */
class WakeWordService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var waitingForCommand = false
    private var destroyed = false
    private var restarting = false
    private var paused = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("در حال آماده‌سازی تشخیص آفلاین…"))
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.language = Locale("fa", "IR")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                paused = true
                restarting = false
                handler.removeCallbacksAndMessages(null)
                destroyRecognizer()
                updateNotification("فرمان در حال پردازش است؛ شنود موقتاً متوقف شد.")
            }
            ACTION_RESUME -> {
                paused = false
                waitingForCommand = false
                restarting = false
                handler.removeCallbacksAndMessages(null)
                beginWakeListening()
            }
            else -> {
                if (ContextCompatCompat.hasRecordAudio(this)) {
                    paused = false
                    beginWakeListening()
                } else {
                    updateNotification("برای فعال‌شدن شنود، اجازه میکروفون لازم است.")
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun beginWakeListening() {
        if (destroyed || paused || waitingForCommand || restarting) return
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            updateNotification("تشخیص‌گر آفلاین روی این گوشی در دسترس نیست؛ اتصال اینترنت استفاده نمی‌شود.")
            scheduleRestart(8000)
            return
        }
        startRecognition(isWakePhase = true)
    }

    private fun startRecognition(isWakePhase: Boolean) {
        if (destroyed) return
        destroyRecognizer()
        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    updateNotification(if (isWakePhase) "منتظر کلمهٔ «دستیار»؛ کاملاً آفلاین" else "منتظر فرمان شما؛ کاملاً آفلاین")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    destroyRecognizer()
                    if (waitingForCommand) {
                        waitingForCommand = false
                        scheduleRestart(900)
                    } else {
                        // Language/model errors are surfaced in the persistent notification.
                        if (error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) {
                            updateNotification("مدل گفتار آفلاین فارسی fa-IR نصب/پشتیبانی نیست.")
                            scheduleRestart(15000)
                        } else {
                            scheduleRestart(700)
                        }
                    }
                }
                override fun onResults(results: Bundle?) {
                    val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    destroyRecognizer()
                    if (isWakePhase) {
                        val normalized = normalize(phrase)
                        if (normalized.contains("دستیار") || normalized.contains("دست یار")) {
                            waitingForCommand = true
                            speakReadyAndListen()
                        } else {
                            scheduleRestart(350)
                        }
                    } else {
                        waitingForCommand = false
                        if (phrase.isNotBlank()) dispatchCommand(phrase)
                        else scheduleRestart(700)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) {
            destroyRecognizer()
            updateNotification("راه‌اندازی تشخیص آفلاین ناموفق بود.")
            scheduleRestart(5000)
        }
    }

    private fun speakReadyAndListen() {
        updateNotification("کلمهٔ بیدارباش شناسایی شد.")
        val engine = tts
        if (engine == null || !ttsReady) {
            startRecognition(isWakePhase = false)
            return
        }
        val utterance = "wake_ready_${System.currentTimeMillis()}"
        engine.speak("بله؟", TextToSpeech.QUEUE_FLUSH, null, utterance)
        handler.postDelayed({
            if (!destroyed && waitingForCommand) startRecognition(isWakePhase = false)
        }, 1100)
    }

    private fun dispatchCommand(command: String) {
        updateNotification("فرمان دریافت شد؛ در حال اجرا…")
        val launch = Intent(this, MainActivity::class.java).apply {
            action = ACTION_WAKE_COMMAND
            putExtra(EXTRA_COMMAND, command)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            startActivity(launch)
        } catch (_: Exception) {
            updateNotification("برای اجرای فرمان، بازکردن برنامه لازم است.")
        }
        scheduleRestart(14000)
    }

    private fun scheduleRestart(delay: Long) {
        if (destroyed || paused || restarting) return
        restarting = true
        handler.postDelayed({
            restarting = false
            if (!destroyed && !waitingForCommand) beginWakeListening()
        }, delay)
    }

    private fun normalize(value: String): String =
        value.replace('ي', 'ی').replace('ك', 'ک').replace(Regex("\\s+"), " ").trim()

    private fun destroyRecognizer() {
        try { recognizer?.cancel() } catch (_: Exception) {}
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "دستیار صوتی آفلاین", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("دستیار همیشه‌فعال")
            .setContentText(message)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_WAKE_COMMAND = "inc.fun.joyride.ACTION_WAKE_COMMAND"
        const val ACTION_PAUSE = "inc.fun.joyride.ACTION_PAUSE_WAKE"
        const val ACTION_RESUME = "inc.fun.joyride.ACTION_RESUME_WAKE"
        const val EXTRA_COMMAND = "inc.fun.joyride.EXTRA_COMMAND"
        private const val CHANNEL_ID = "joyride_offline_wake"
        private const val NOTIFICATION_ID = 7301
    }
}

/** Permission check isolated to avoid relying on an Activity context. */
private object ContextCompatCompat {
    fun hasRecordAudio(service: Service): Boolean =
        service.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
}
