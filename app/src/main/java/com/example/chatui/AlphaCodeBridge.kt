package com.example.chatui

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs AlphaCode's own one-shot "run" command through Termux RUN_COMMAND.
 * There is no HTTP server, WebSocket, API bridge, or browser involved.
 */
class AlphaCodeBridge(
    context: Context,
    private val onState: (String) -> Unit,
    private val onReply: (String, Boolean) -> Unit,
    private val onBusy: (Boolean) -> Unit
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val prefs = appContext.getSharedPreferences("alphacode_chat", Context.MODE_PRIVATE)

    private fun state(message: String) { main.post { onState(message) } }
    private fun reply(message: String) { main.post { onReply(message, false) } }
    private fun busy(value: Boolean) { main.post { onBusy(value) } }

    @Volatile private var running = false
    private var sessionId: String?
        get() = prefs.getString("session_id", null)
        set(value) { prefs.edit().putString("session_id", value).apply() }

    init {
        TermuxResultHandler.listener = { stdout, stderr, exitCode ->
            running = false
            busy(false)
            val output = stdout.trim()
            val error = stderr.trim()
            if (output.isNotEmpty()) {
                try {
                    val report = JSONObject(output)
                    val returnedSession = report.optString("session_id")
                    if (returnedSession.isNotBlank() && returnedSession != "null") {
                        sessionId = returnedSession
                    }
                    val answer = report.optString("text")
                    reply(if (answer.isNotBlank()) answer else output)
                } catch (_: Exception) {
                    reply(output)
                }
            } else if (error.isNotEmpty()) {
                reply(error)
            } else if (exitCode != 0) {
                reply("اجرای AlphaCode با کد خطای $exitCode پایان یافت.")
            } else {
                reply("AlphaCode پاسخی برنگرداند.")
            }
            state(if (exitCode == 0) "آماده" else "اجرای فرمان ناموفق بود.")
        }
    }

    fun connect() {
        val installed = try {
            appContext.packageManager.getPackageInfo("com.termux", 0)
            true
        } catch (_: Exception) { false }

        if (!installed) {
            state("Termux روی گوشی نصب نیست.")
            return
        }
        state("Termux آماده است؛ پیام خود را ارسال کنید.")
    }

    fun sendPrompt(prompt: String) {
        val text = prompt.trim()
        if (text.isEmpty() || running) return

        val termuxBinary = "/data/data/com.termux/files/usr/bin/bash"
        val script = """
            printf '%s\n' "${'$'}${'$'}" > "${'$'}HOME/.chatui-alphacode.pid"
            if [ -n "${'$'}2" ]; then
              exec "${'$'}HOME/alphacode/alphacode" --resume "${'$'}2" run --json "${'$'}1"
            else
              exec "${'$'}HOME/alphacode/alphacode" run --json "${'$'}1"
            fi
        """.trimIndent()

        val args = arrayOf("-lc", script, "chatui", text, sessionId.orEmpty())
        val requestCode = nextRequestId()
        val resultIntent = Intent(appContext, TermuxResultService::class.java)
        val pendingFlags = PendingIntent.FLAG_ONE_SHOT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getService(
            appContext, requestCode, resultIntent, pendingFlags
        )

        val intent = Intent().apply {
            component = ComponentName("com.termux", "com.termux.app.RunCommandService")
            action = "com.termux.RUN_COMMAND"
            putExtra("com.termux.RUN_COMMAND_PATH", termuxBinary)
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args)
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pendingIntent)
        }

        try {
            running = true
            busy(true)
            state("در حال اجرای AlphaCode در Termux…")
            appContext.startService(intent)
        } catch (e: SecurityException) {
            running = false
            busy(false)
            state("مجوز RUN_COMMAND برای ChatUI در تنظیمات اندروید فعال نیست.")
            reply("مجوز اجرای فرمان Termux به ChatUI داده نشده است. از تنظیمات گوشی، مجوز «Run commands in Termux environment» را برای ChatUI فعال کنید.")
        } catch (e: Exception) {
            running = false
            busy(false)
            state("اجرای فرمان در Termux ناموفق بود: ${e.message.orEmpty()}")
            reply("اجرای فرمان در Termux ناموفق بود: ${e.message.orEmpty()}")
        }
    }

    fun cancel() {
        if (!running) return
        val intent = Intent().apply {
            component = ComponentName("com.termux", "com.termux.app.RunCommandService")
            action = "com.termux.RUN_COMMAND"
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra(
                "com.termux.RUN_COMMAND_ARGUMENTS",
                arrayOf("-lc", "p=\"\$HOME/.chatui-alphacode.pid\"; [ -s \"\$p\" ] && kill -INT \"\$(cat \"\$p\")\"")
            )
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        try {
            appContext.startService(intent)
            state("درخواست توقف به AlphaCode ارسال شد…")
        } catch (_: Exception) {
            state("ارسال فرمان توقف به Termux ناموفق بود.")
        }
    }

    fun close() {
        TermuxResultHandler.listener = null
    }

    companion object {
        private val ids = AtomicInteger(1200)
        private fun nextRequestId(): Int = ids.incrementAndGet()
    }
}
