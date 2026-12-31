package com.example.chatui

import android.app.Activity
import android.app.IntentService
import android.content.Intent

/** Receives the completed command output returned by Termux RUN_COMMAND. */
object TermuxResultHandler {
    @Volatile var listener: ((String, String, Int) -> Unit)? = null

    fun deliver(stdout: String, stderr: String, exitCode: Int) {
        listener?.invoke(stdout, stderr, exitCode)
    }
}

class TermuxResultService : IntentService("ChatUITermuxResult") {
    override fun onHandleIntent(intent: Intent?) {
        if (intent == null) {
            TermuxResultHandler.deliver("", "Termux هیچ نتیجه‌ای به ChatUI نفرستاد (Intent خالی بود).", -1)
            return
        }

        // Termux defines EXTRA_PLUGIN_RESULT_BUNDLE as "result".
        val result = intent.getBundleExtra("result")
        if (result == null) {
            val keys = intent.extras?.keySet()?.joinToString() ?: "بدون extra"
            TermuxResultHandler.deliver(
                "",
                "پاسخ Termux دریافت شد، اما بستهٔ نتیجه وجود ندارد. کلیدهای دریافتی: $keys",
                -1
            )
            return
        }

        val stdout = result.getString("stdout").orEmpty()
        var stderr = result.getString("stderr").orEmpty()
        val exitCode = result.getInt("exitCode", -1)
        val termuxError = result.getInt("err", Activity.RESULT_OK)
        val errorMessage = result.getString("errmsg").orEmpty()

        if (termuxError != Activity.RESULT_OK && errorMessage.isNotBlank()) {
            stderr = listOf(stderr, "خطای داخلی Termux: $errorMessage")
                .filter { it.isNotBlank() }
                .joinToString("\n")
        }

        TermuxResultHandler.deliver(stdout, stderr, exitCode)
    }
}
