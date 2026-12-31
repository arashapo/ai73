package com.example.chatui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Open-source Sign in with ChatGPT client.
 *
 * Uses the documented dynamic-agent OAuth flow and ChatGPT-plan Responses API.
 * Credentials are encrypted with an Android Keystore AES-GCM key and never logged.
 */
class ChatGPTPlanClient(
    context: Context,
    private val onStatus: (String) -> Unit,
    private val onReply: (String) -> Unit,
    private val onBusy: (Boolean) -> Unit,
    private val onConnected: (Boolean) -> Unit
) {
    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor()
    private val store = SecureCredentialStore(appContext)
    private val lock = Any()
    private val historyLock = Any()
    private val conversationHistory = mutableListOf<JSONObject>()
    @Volatile private var activeConnection: HttpURLConnection? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun emitStatus(value: String) { mainHandler.post { onStatus(value) } }
    private fun emitReply(value: String) { mainHandler.post { onReply(value) } }
    private fun emitBusy(value: Boolean) { mainHandler.post { onBusy(value) } }
    private fun emitConnected(value: Boolean) { mainHandler.post { onConnected(value) } }

    fun isConnected(): Boolean = store.load() != null

    fun signIn(activity: Activity) {
        if (store.load() != null) {
            emitStatus("حساب ChatGPT متصل است.")
            emitConnected(true)
            return
        }
        emitBusy(true)
        emitStatus("در حال آماده‌سازی ورود امن ChatGPT…")
        executor.execute {
            try {
                val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
                server.soTimeout = 180_000
                val redirectUri = "http://127.0.0.1:${server.localPort}/auth/callback"
                val state = randomUrlToken(32)
                val nonce = randomUrlToken(32)
                val verifier = randomUrlToken(48)
                val challenge = Base64.encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(StandardCharsets.US_ASCII)),
                    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
                )
                val hostId = getOrCreateHostId()
                val authorize = Uri.parse(AUTHORIZE_URL).buildUpon()
                    .appendQueryParameter("client_id", DYNAMIC_CLIENT_ID)
                    .appendQueryParameter("agent_name_hint", APP_AGENT_NAME)
                    .appendQueryParameter("ext_agent_host_id", hostId)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("redirect_uri", redirectUri)
                    .appendQueryParameter("scope", SCOPES)
                    .appendQueryParameter("resource", RESOURCE)
                    .appendQueryParameter("state", state)
                    .appendQueryParameter("nonce", nonce)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .appendQueryParameter("code_challenge", challenge)
                    .build()

                activity.runOnUiThread {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, authorize))
                    } catch (e: Exception) {
                        emitBusy(false)
                        emitStatus("مرورگر برای ورود ChatGPT باز نشد: ${e.message.orEmpty()}")
                    }
                }

                val callback = server.use { readCallback(it) }
                if (callback["state"] != state) throw IllegalStateException("اعتبارسنجی state ناموفق بود.")
                val oauthError = callback["error"]
                if (!oauthError.isNullOrBlank()) throw IllegalStateException("ورود لغو یا رد شد: $oauthError")
                val code = callback["code"] ?: throw IllegalStateException("کد مجوز از OpenAI دریافت نشد.")
                val issuedClientId = callback["client_id"]
                    ?: throw IllegalStateException("ثبت برنامه کامل نشد؛ شناسه client_id دریافت نشد.")

                val tokenJson = exchangeAuthorizationCode(code, verifier, redirectUri, issuedClientId)
                val grantedScopes = tokenJson.optString("scope").split(' ').filter { it.isNotBlank() }
                if ("chatgpt.tokens.use.direct" !in grantedScopes) {
                    throw IllegalStateException("اجازه استفاده از سهمیه ChatGPT تأیید نشد. ورود را دوباره انجام دهید و مجوز استفاده از طرح ChatGPT را بپذیرید.")
                }
                val idToken = tokenJson.optString("id_token")
                if (idToken.isBlank()) throw IllegalStateException("توکن هویت OpenAI دریافت نشد.")
                val identity = validateIdToken(idToken, issuedClientId, nonce)
                val accessToken = tokenJson.optString("access_token")
                val refreshToken = tokenJson.optString("refresh_token")
                if (accessToken.isBlank() || refreshToken.isBlank()) {
                    throw IllegalStateException("توکن‌های لازم برای اتصال دریافت نشدند.")
                }
                val record = JSONObject().apply {
                    put("client_id", issuedClientId)
                    put("ext_agent_host_id", hostId)
                    put("subject", identity.optString("sub"))
                    put("email", identity.optString("email"))
                    put("id_token", idToken)
                    put("access_token", accessToken)
                    put("refresh_token", refreshToken)
                    put("scope", grantedScopes.joinToString(" "))
                    put("expires_at", System.currentTimeMillis() + tokenJson.optLong("expires_in", 3600L) * 1000L)
                }
                store.save(record)
                emitConnected(true)
                emitStatus("حساب ChatGPT متصل شد: ${identity.optString("email", "حساب تأییدشده")}")
                emitReply("اتصال رسمی ChatGPT برقرار شد. اکنون می‌توانید پیام ارسال کنید.")
            } catch (e: Exception) {
                emitStatus("اتصال ChatGPT ناموفق بود.")
                emitReply(e.message ?: "خطای ناشناخته در ورود ChatGPT.")
            } finally {
                emitBusy(false)
            }
        }
    }

    fun sendPrompt(prompt: String) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        val saved = store.load()
        if (saved == null) {
            emitStatus("ابتدا از گزینه ChatGPT وارد حساب خود شوید.")
            emitReply("برای اتصال، روی عنوان ChatGPT بالای صفحه بزنید و ورود را کامل کنید.")
            return
        }
        emitBusy(true)
        emitStatus("در حال ارسال درخواست به ChatGPT…")
        executor.execute {
            try {
                val accessToken = getValidAccessToken()
                val model = chooseModel(accessToken)
                val requestHistory = synchronized(historyLock) {
                    conversationHistory.add(JSONObject().put("role", "user").put("content", clean))
                    while (conversationHistory.size > 40) conversationHistory.removeAt(0)
                    JSONArray(conversationHistory.map { JSONObject(it.toString()) })
                }
                val answer = requestResponse(accessToken, model, requestHistory)
                synchronized(historyLock) {
                    conversationHistory.add(JSONObject().put("role", "assistant").put("content", answer))
                    while (conversationHistory.size > 40) conversationHistory.removeAt(0)
                }
                emitReply(answer)
                emitStatus("ChatGPT آماده است · $model")
            } catch (e: Exception) {
                emitStatus("درخواست ChatGPT ناموفق بود.")
                emitReply(e.message ?: "ارتباط با ChatGPT برقرار نشد.")
            } finally {
                emitBusy(false)
            }
        }
    }

    fun cancel() {
        activeConnection?.disconnect()
        emitBusy(false)
        emitStatus("درخواست ChatGPT متوقف شد.")
    }

    fun disconnect() {
        executor.execute {
            try {
                val record = store.load()
                if (record != null) {
                    val config = getJson("$OPENID_CONFIG_URL")
                    val revokeEndpoint = config.optString("revocation_endpoint")
                    val refresh = record.optString("refresh_token")
                    if (revokeEndpoint.isNotBlank() && refresh.isNotBlank()) {
                        postForm(revokeEndpoint, mapOf(
                            "token" to refresh,
                            "token_type_hint" to "refresh_token",
                            "client_id" to record.optString("client_id")
                        ))
                    }
                }
            } catch (_: Exception) {
                // Local sign-out still proceeds; the user can revoke the app in ChatGPT settings.
            } finally {
                store.clear()
                synchronized(historyLock) { conversationHistory.clear() }
                emitConnected(false)
                emitStatus("از حساب ChatGPT خارج شدید.")
            }
        }
    }

    private fun getValidAccessToken(): String = synchronized(lock) {
        val record = store.load() ?: throw IllegalStateException("حساب ChatGPT متصل نیست.")
        if (record.optLong("expires_at") > System.currentTimeMillis() + 60_000L) {
            return@synchronized record.getString("access_token")
        }
        val refreshed = postForm(TOKEN_URL, mapOf(
            "grant_type" to "refresh_token",
            "client_id" to record.getString("client_id"),
            "refresh_token" to record.getString("refresh_token"),
            "resource" to RESOURCE
        ))
        val access = refreshed.optString("access_token")
        if (access.isBlank()) throw IllegalStateException("تمدید نشست ChatGPT ناموفق بود؛ دوباره وارد شوید.")
        record.put("access_token", access)
        if (refreshed.has("refresh_token")) record.put("refresh_token", refreshed.getString("refresh_token"))
        record.put("expires_at", System.currentTimeMillis() + refreshed.optLong("expires_in", 3600L) * 1000L)
        if (refreshed.has("scope")) record.put("scope", refreshed.getString("scope"))
        store.save(record)
        access
    }

    private fun chooseModel(accessToken: String): String {
        val json = requestJson(
            "https://api.openai.com/v1/models",
            "GET",
            mapOf("Authorization" to "Bearer $accessToken"),
            null
        )
        val models = json.optJSONArray("models") ?: JSONArray()
        for (i in 0 until models.length()) {
            val item = models.optJSONObject(i) ?: continue
            if (item.optString("visibility") == "list") {
                val slug = item.optString("slug")
                if (slug.isNotBlank()) return slug
            }
        }
        throw IllegalStateException("مدل قابل استفاده‌ای برای این حساب در فهرست OpenAI پیدا نشد.")
    }

    private fun requestResponse(accessToken: String, model: String, input: JSONArray): String {
        val payload = JSONObject().apply {
            put("model", model)
            put("instructions", "You are the assistant inside ChatUI-A73. Reply in the user's language. Do not claim to control the device unless a connected device tool actually performs the action.")
            put("input", input)
            put("store", false)
            put("stream", true)
        }
        val connection = URL(RESPONSES_URL).openConnection() as HttpURLConnection
        activeConnection = connection
        connection.requestMethod = "POST"
        connection.connectTimeout = 20_000
        connection.readTimeout = 120_000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer $accessToken")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(payload.toString().toByteArray(StandardCharsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val reader = BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8))
        val output = StringBuilder()
        var completed = false
        var failure: String? = null
        reader.useLines { lines ->
            lines.forEach { line ->
                if (!line.startsWith("data:")) return@forEach
                val data = line.substringAfter("data:").trim()
                if (data.isEmpty() || data == "[DONE]") return@forEach
                val event = try { JSONObject(data) } catch (_: Exception) { return@forEach }
                when (event.optString("type")) {
                    "response.output_text.delta" -> output.append(event.optString("delta"))
                    "response.completed" -> completed = true
                    "response.failed", "response.incomplete", "error" -> {
                        val response = event.optJSONObject("response")
                        val error = response?.optJSONObject("error") ?: event.optJSONObject("error")
                        failure = error?.optString("message")
                            ?: error?.optString("code")
                            ?: "پاسخ ChatGPT کامل نشد."
                    }
                }
            }
        }
        activeConnection = null
        connection.disconnect()
        if (status !in 200..299) throw IllegalStateException("خطای API ($status): ${failure ?: "درخواست رد شد"}")
        if (failure != null) throw IllegalStateException(failure!!)
        if (!completed) throw IllegalStateException("جریان پاسخ پیش از رویداد تکمیل قطع شد.")
        return output.toString().ifBlank { "ChatGPT پاسخ متنی برنگرداند." }
    }

    private fun exchangeAuthorizationCode(
        code: String,
        verifier: String,
        redirectUri: String,
        clientId: String
    ): JSONObject = postForm(TOKEN_URL, mapOf(
        "grant_type" to "authorization_code",
        "client_id" to clientId,
        "code" to code,
        "code_verifier" to verifier,
        "redirect_uri" to redirectUri,
        "resource" to RESOURCE
    ))

    private fun validateIdToken(token: String, clientId: String, expectedNonce: String): JSONObject {
        val parts = token.split('.')
        if (parts.size != 3) throw IllegalStateException("ساختار ID token معتبر نیست.")
        val header = JSONObject(String(decodeUrl(parts[0]), StandardCharsets.UTF_8))
        val claims = JSONObject(String(decodeUrl(parts[1]), StandardCharsets.UTF_8))
        if (header.optString("alg") != "RS256") throw IllegalStateException("الگوریتم امضای ID token پشتیبانی نمی‌شود.")
        val config = getJson(OPENID_CONFIG_URL)
        val jwks = getJson(config.getString("jwks_uri")).optJSONArray("keys") ?: JSONArray()
        val keyId = header.optString("kid")
        var publicKey: RSAPublicKey? = null
        for (i in 0 until jwks.length()) {
            val jwk = jwks.optJSONObject(i) ?: continue
            if (jwk.optString("kid") != keyId || jwk.optString("kty") != "RSA") continue
            val modulus = java.math.BigInteger(1, decodeUrl(jwk.getString("n")))
            val exponent = java.math.BigInteger(1, decodeUrl(jwk.getString("e")))
            publicKey = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent)) as RSAPublicKey
            break
        }
        val key = publicKey ?: throw IllegalStateException("کلید امضای OpenAI پیدا نشد.")
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(key)
        verifier.update("${parts[0]}.${parts[1]}".toByteArray(StandardCharsets.US_ASCII))
        if (!verifier.verify(decodeUrl(parts[2]))) throw IllegalStateException("امضای ID token معتبر نیست.")
        if (claims.optString("iss") != "https://auth.openai.com") throw IllegalStateException("صادرکننده ID token معتبر نیست.")
        val audience = claims.opt("aud")
        val audienceMatches = when (audience) {
            is String -> audience == clientId
            is JSONArray -> (0 until audience.length()).any { audience.optString(it) == clientId }
            else -> false
        }
        if (!audienceMatches) throw IllegalStateException("مخاطب ID token با برنامه مطابقت ندارد.")
        if (claims.optLong("exp", 0L) <= System.currentTimeMillis() / 1000L) {
            throw IllegalStateException("ID token منقضی شده است.")
        }
        if (claims.optString("nonce") != expectedNonce) throw IllegalStateException("nonce در ID token مطابقت ندارد.")
        if (claims.optString("sub").isBlank()) throw IllegalStateException("شناسه حساب در ID token وجود ندارد.")
        return claims
    }

    private fun readCallback(server: ServerSocket): Map<String, String> {
        server.accept().use { socket ->
            socket.soTimeout = 30_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val requestLine = reader.readLine().orEmpty()
            while (reader.readLine()?.isNotEmpty() == true) { /* consume headers */ }
            val target = requestLine.split(' ').getOrNull(1).orEmpty()
            val query = target.substringAfter('?', "")
            val values = query.split('&').mapNotNull { pair ->
                val parts = pair.split('=', limit = 2)
                if (parts.isEmpty()) null else decodeForm(parts[0]) to decodeForm(parts.getOrElse(1) { "" })
            }.toMap()
            val body = "Authentication received. You can return to ChatUI-A73."
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            val header = "HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().apply {
                write(header.toByteArray(StandardCharsets.US_ASCII))
                write(bytes)
                flush()
            }
            if (!target.startsWith("/auth/callback?")) throw IllegalStateException("مسیر بازگشت OAuth معتبر نیست.")
            return values
        }
    }

    private fun postForm(url: String, fields: Map<String, String>): JSONObject {
        val body = fields.entries.joinToString("&") {
            "${encodeForm(it.key)}=${encodeForm(it.value)}"
        }
        return requestJson(
            url, "POST",
            mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            body.toByteArray(StandardCharsets.UTF_8)
        )
    }

    private fun getJson(url: String): JSONObject = requestJson(url, "GET", emptyMap(), null)

    private fun requestJson(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: ByteArray?
    ): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body) }
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (status !in 200..299) {
            val message = try { JSONObject(text).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
            throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "درخواست OpenAI با کد $status ناموفق بود.")
        }
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private fun getOrCreateHostId(): String {
        val prefs = appContext.getSharedPreferences("chatgpt_plan", Context.MODE_PRIVATE)
        val existing = prefs.getString("host_id", null)
        if (existing != null) return existing
        val created = "urn:uuid:${UUID.randomUUID()}"
        prefs.edit().putString("host_id", created).apply()
        return created
    }

    private fun randomUrlToken(bytes: Int): String {
        val data = ByteArray(bytes)
        SecureRandom().nextBytes(data)
        return Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun decodeUrl(value: String): ByteArray =
        Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun encodeForm(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun decodeForm(value: String): String =
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())

    fun close() {
        executor.shutdownNow()
    }

    companion object {
        private const val APP_AGENT_NAME = "ChatUI-A73"
        private const val DYNAMIC_CLIENT_ID = "dynamic_agent_client"
        private const val RESOURCE = "https://api.openai.com/v1"
        private const val SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
        private const val AUTHORIZE_URL = "https://auth.openai.com/api/accounts/authorize"
        private const val TOKEN_URL = "https://auth.openai.com/api/accounts/oauth/token"
        private const val OPENID_CONFIG_URL = "https://auth.openai.com/.well-known/openid-configuration"
        private const val RESPONSES_URL = "https://api.openai.com/v1/responses"
    }
}

private class SecureCredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("chatgpt_plan_secure", Context.MODE_PRIVATE)
    private val alias = "chatui_chatgpt_plan_aes"

    @Synchronized
    fun save(record: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(record.toString().toByteArray(StandardCharsets.UTF_8))
        val combined = cipher.iv + encrypted
        prefs.edit().putString("credential", Base64.encodeToString(combined, Base64.NO_WRAP)).commit()
    }

    @Synchronized
    fun load(): JSONObject? {
        val encoded = prefs.getString("credential", null) ?: return null
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val iv = combined.copyOfRange(0, 12)
            val encrypted = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            JSONObject(String(cipher.doFinal(encrypted), StandardCharsets.UTF_8))
        } catch (_: Exception) {
            clear()
            null
        }
    }

    @Synchronized
    fun clear() {
        prefs.edit().remove("credential").commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
