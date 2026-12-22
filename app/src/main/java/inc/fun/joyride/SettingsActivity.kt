package inc.`fun`.joyride

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

class SettingsActivity : Activity() {

    private lateinit var permissionStatus: TextView
    private lateinit var page: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 14, 29)
        window.navigationBarColor = Color.rgb(7, 14, 29)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(7, 14, 29), Color.rgb(14, 30, 51), Color.rgb(8, 17, 32))
            )
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = TextView(this).apply {
            text = "تنظیمات"
            textSize = 27f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        header.addView(heading, LinearLayout.LayoutParams(0, dp(58), 1f))
        val back = actionButton("بازگشت") { finish() }
        header.addView(back)
        root.addView(header)

        val scroll = ScrollView(this).apply { clipToPadding = false }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        scroll.addView(page)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        addSection("تنظیمات هوش مصنوعی", "انتخاب مدل و بررسی عملکرد واقعی موتور هوش مصنوعی") {
            addAction(
                "🧠",
                "انتخاب و آزمایش هوش مصنوعی",
                "انتخاب فایل Gemma و اجرای یک درخواست آزمایشی واقعی"
            ) {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_OPEN_GEMMA_TEST, true)
                })
            }
            addAction(
                "ⓘ",
                "راهنمای مدل",
                "برای آزمایش، فایل پشتیبانی‌شده Gemma باید از قبل روی گوشی موجود باشد."
            ) {
                android.app.AlertDialog.Builder(this)
                    .setTitle("آزمایش هوش مصنوعی")
                    .setMessage("با انتخاب فایل مدل، برنامه آن را بارگذاری می‌کند و یک پیام فارسی آزمایشی می‌فرستد. موفقیت فقط پس از دریافت پاسخ واقعی مدل اعلام می‌شود.")
                    .setPositiveButton("متوجه شدم", null)
                    .show()
            }
        }

        addSection("تنظیمات داخلی برنامه", "مدیریت تنظیمات خود Joyride و اعلان‌ها") {
            addToggle("پاسخ صوتی دستیار", "خواندن پاسخ‌ها با صدای فارسی", "voice_responses_enabled", true)
            addAction("🔔", "تنظیمات اعلان‌ها", "مدیریت اعلان‌های برنامه در تنظیمات اندروید") {
                openNotificationSettings()
            }
            addAction("⚙", "اطلاعات و تنظیمات برنامه", "مجوزها، فضای ذخیره‌سازی و سایر گزینه‌های اندروید") {
                openAppSettings()
            }
        }

        addSection("تنظیمات دسترسی‌ها", "وضعیت مجوزهای موردنیاز برای اجرای فرمان‌های صوتی") {
            permissionStatus = TextView(this).apply {
                textSize = 13f
                setTextColor(Color.rgb(205, 220, 239))
                setPadding(dp(12), dp(8), dp(12), dp(12))
            }
            activeCard?.addView(permissionStatus)
            addAction("🎙", "دسترسی میکروفون", "فعال‌سازی مجوز شنیدن فرمان‌های صوتی") {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, "مجوز میکروفون فعال است.", Toast.LENGTH_SHORT).show()
                } else {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
                }
            }
            addAction("●", "مجوز نمایش گوی شناور", "اجازه نمایش گوی دستیار روی برنامه‌های دیگر") {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
                    !Settings.canDrawOverlays(this)) {
                    startActivity(Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    ))
                } else {
                    runCatching { startService(Intent(this, FloatingBubbleService::class.java)) }
                    Toast.makeText(this, "مجوز گوی فعال است.", Toast.LENGTH_SHORT).show()
                }
            }
            addAction("♿", "دسترسی‌پذیری اندروید", "فعال‌سازی کنترل صفحه، خواندن متن و کلیک روی عنصر مشخص‌شده") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            addAction("🔐", "سایر مجوزها", "بررسی و مدیریت مجوزهای تماس، مخاطبین و فایل‌ها") {
                openAppSettings()
            }
        }

        setContentView(root)
        refreshPermissionStatus()
    }

    override fun onResume() {
        super.onResume()
        if (::permissionStatus.isInitialized) refreshPermissionStatus()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MICROPHONE) refreshPermissionStatus()
    }

    private fun refreshPermissionStatus() {
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val accessibilityEnabled = runCatching {
            val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            enabled?.contains(componentName.flattenToString(), ignoreCase = true) == true
        }.getOrDefault(false)
        val overlayEnabled = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M ||
            Settings.canDrawOverlays(this)
        permissionStatus.text = "وضعیت فعلی\nمیکروفون: ${if (mic) "فعال" else "نیازمند فعال‌سازی"}   •   گوی شناور: ${if (overlayEnabled) "مجاز" else "نیازمند مجوز"}   •   دسترسی‌پذیری: ${if (accessibilityEnabled) "فعال" else "غیرفعال"}"
    }

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        runCatching { startActivity(intent) }.onFailure { openAppSettings() }
    }

    private fun addSection(title: String, subtitle: String, build: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(15), dp(15), dp(12))
            background = glassCard()
        }
        val titleView = TextView(this).apply {
            text = title
            textSize = 18f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val subView = TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(Color.rgb(169, 190, 215))
            setPadding(0, dp(4), 0, dp(8))
        }
        card.addView(titleView)
        card.addView(subView)
        page.addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) })
        activeCard = card
        build()
        activeCard = null
    }

    private var activeCard: LinearLayout? = null

    private fun addToggle(title: String, detail: String, key: String, defaultValue: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = roundedSurface()
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        texts.addView(TextView(this).apply {
            text = detail
            textSize = 11f
            setTextColor(Color.rgb(174, 192, 215))
            setPadding(0, dp(3), 0, 0)
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val prefs = getSharedPreferences("joyride_settings", MODE_PRIVATE)
        val toggle = android.widget.Switch(this).apply {
            isChecked = prefs.getBoolean(key, defaultValue)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(key, checked).apply()
            }
        }
        row.addView(toggle)
        activeCard?.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
    }

    private fun addAction(icon: String, title: String, detail: String, action: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(11), dp(10), dp(11))
            background = roundedSurface()
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        val iconView = TextView(this).apply {
            text = icon
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(140, 197, 255))
        }
        row.addView(iconView, LinearLayout.LayoutParams(dp(42), dp(46)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        texts.addView(TextView(this).apply {
            text = detail
            textSize = 11f
            setTextColor(Color.rgb(174, 192, 215))
            setPadding(0, dp(3), 0, 0)
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = "‹"
            textSize = 25f
            setTextColor(Color.rgb(130, 184, 245))
        })
        activeCard?.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
    }

    private fun actionButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            background = roundedSurface()
            setOnClickListener { action() }
        }

    private fun glassCard() = GradientDrawable().apply {
        setColor(Color.argb(38, 215, 232, 255))
        cornerRadius = dp(22).toFloat()
        setStroke(dp(1), Color.argb(65, 185, 215, 255))
    }

    private fun roundedSurface() = GradientDrawable().apply {
        setColor(Color.argb(30, 220, 238, 255))
        cornerRadius = dp(15).toFloat()
        setStroke(dp(1), Color.argb(38, 195, 220, 250))
    }

    private fun dp(value: Int): Int = (resources.displayMetrics.density * value).toInt()

    companion object {
        const val EXTRA_OPEN_GEMMA_TEST = "inc.fun.joyride.OPEN_GEMMA_TEST"
        private const val REQUEST_MICROPHONE = 7102
    }
}
