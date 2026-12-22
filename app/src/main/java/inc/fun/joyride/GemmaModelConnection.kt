package inc.`fun`.joyride

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * Owns a real LiteRT-LM engine and conversation for the selected on-device model.
 * A successful result means initialization AND a real inference request completed.
 */
internal class GemmaModelConnection(
    private val modelFile: File,
    private val cacheDirectory: File
) {
    private var activeEngine: Engine? = null
    private var activeConversation: AutoCloseable? = null

    suspend fun connectAndTest(): String = withContext(Dispatchers.IO) {
        require(modelFile.isFile) { "فایل مدل پیدا نشد." }
        require(modelFile.length() > 0L) { "فایل مدل خالی است." }
        require(isSupportedFileName(modelFile.name)) { "نام فایل مدل پشتیبانی نمی‌شود." }

        val candidateEngine = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                cacheDir = cacheDirectory.absolutePath
            )
        )
        var candidateConversation: AutoCloseable? = null
        try {
            candidateEngine.initialize()
            val conversation = candidateEngine.createConversation()
            candidateConversation = conversation

            val response = StringBuilder()
            withTimeout(90_000L) {
                conversation.sendMessageAsync(
                    "این فقط آزمایش اتصال مدل است. لطفاً فقط یک کلمه فارسی پاسخ بده: آماده"
                ).collect { message ->
                    response.append(message.toString())
                }
            }

            val answer = response.toString().trim()
            check(answer.isNotEmpty()) { "مدل بارگذاری شد، اما پاسخ آزمایشی خالی بود." }

            activeEngine?.close()
            activeConversation?.close()
            activeEngine = candidateEngine
            activeConversation = candidateConversation
            answer
        } catch (error: Exception) {
            runCatching { candidateConversation?.close() }
            runCatching { candidateEngine.close() }
            throw error
        }
    }

    fun close() {
        runCatching { activeConversation?.close() }
        runCatching { activeEngine?.close() }
        activeConversation = null
        activeEngine = null
    }

    companion object {
        const val EXPECTED_FILE_NAME = "gemma3-270m-it-q8.litertlm"

        fun isSupportedFileName(name: String?): Boolean =
            name?.trim()?.equals(EXPECTED_FILE_NAME, ignoreCase = true) == true
    }
}
