package io.github.idea90.cordial.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** What Discord said to a sign-in step. */
sealed class LoginResult {
    data class Success(val token: String) : LoginResult()

    /** The account has two-factor sign-in; a code is needed with this ticket. */
    data class Mfa(val ticket: String, val totp: Boolean, val sms: Boolean, val backup: Boolean) : LoginResult()

    /** Discord wants a captcha solved before it goes on. */
    data class Captcha(val siteKey: String, val rqdata: String?, val rqtoken: String?) : LoginResult()

    data class Failed(val message: String) : LoginResult()
}

/** Signs in with email or phone and password through Discord's own sign-in API. */
class Auth(private val userAgent: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val json = "application/json".toMediaType()
    private var fingerprint: String? = null

    private suspend fun post(
        path: String,
        body: JSONObject,
        captchaKey: String? = null,
        rqtoken: String? = null,
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val b = Request.Builder()
            .url(BASE + path)
            .header("User-Agent", userAgent)
            .post(body.toString().toRequestBody(json))
        fingerprint?.let { b.header("X-Fingerprint", it) }
        captchaKey?.let { b.header("X-Captcha-Key", it) }
        rqtoken?.let { b.header("X-Captcha-Rqtoken", it) }
        http.newCall(b.build()).execute().use { r -> r.code to r.body?.string().orEmpty() }
    }

    /** Discord's web sign-in fetches this id first; sending it back makes captchas less likely. */
    private suspend fun loadFingerprint() {
        if (fingerprint != null) return
        fingerprint = runCatching {
            withContext(Dispatchers.IO) {
                val req = Request.Builder().url("$BASE/experiments").header("User-Agent", userAgent).get().build()
                http.newCall(req).execute().use { r ->
                    JSONObject(r.body?.string().orEmpty()).optString("fingerprint").ifBlank { null }
                }
            }
        }.getOrNull()
    }

    suspend fun login(login: String, password: String, captchaKey: String? = null, rqtoken: String? = null): LoginResult =
        guard {
            loadFingerprint()
            val body = JSONObject()
                .put("login", login)
                .put("password", password)
                .put("undelete", false)
                .put("login_source", JSONObject.NULL)
                .put("gift_code_sku_id", JSONObject.NULL)
            val (code, text) = post("/auth/login", body, captchaKey, rqtoken)
            read(code, text)
        }

    /** [kind] is "totp" (authenticator app), "sms" or "backup". */
    suspend fun mfa(kind: String, code: String, ticket: String): LoginResult = guard {
        val body = JSONObject()
            .put("code", code)
            .put("ticket", ticket)
            .put("login_source", JSONObject.NULL)
            .put("gift_code_sku_id", JSONObject.NULL)
        val (status, text) = post("/auth/mfa/$kind", body)
        read(status, text)
    }

    /** Asks Discord to text a code. Returns the masked phone number it went to, if Discord says. */
    suspend fun sendSms(ticket: String): Result<String?> = runCatching {
        val (status, text) = post("/auth/mfa/sms/send", JSONObject().put("ticket", ticket))
        val o = runCatching { JSONObject(text) }.getOrNull()
        if (status !in 200..299) throw IllegalStateException(o?.let { errorMessage(it) } ?: "Couldn't send a text ($status).")
        o?.optString("phone")?.ifBlank { null }
    }

    /** Asks Discord to email a password reset link. Success (with an empty token) means it was sent. */
    suspend fun forgot(login: String, captchaKey: String? = null, rqtoken: String? = null): LoginResult = guard {
        loadFingerprint()
        val (status, text) = post("/auth/forgot", JSONObject().put("login", login), captchaKey, rqtoken)
        if (status in 200..299) LoginResult.Success("") else read(status, text)
    }

    private suspend fun guard(block: suspend () -> LoginResult): LoginResult = try {
        block()
    } catch (e: java.io.IOException) {
        LoginResult.Failed("Couldn't reach Discord. Check your connection.")
    } catch (e: Exception) {
        LoginResult.Failed("Something went wrong: ${e.message ?: e.javaClass.simpleName}")
    }

    companion object {
        const val BASE = "https://discord.com/api/v9"

        fun read(status: Int, text: String): LoginResult {
            val o = runCatching { JSONObject(text) }.getOrNull()
                ?: return LoginResult.Failed(if (status == 429) "Too many tries. Wait a minute and try again." else "Discord answered $status.")
            val token = o.optString("token")
            if (token.isNotBlank() && !o.optBoolean("mfa")) {
                return LoginResult.Success(token)
            }
            if (o.optBoolean("mfa")) {
                val ticket = o.optString("ticket")
                if (ticket.isNotBlank()) {
                    return LoginResult.Mfa(
                        ticket = ticket,
                        totp = o.optBoolean("totp", true),
                        sms = o.optBoolean("sms"),
                        backup = o.optBoolean("backup", true),
                    )
                }
            }
            if (o.has("captcha_key")) {
                val siteKey = o.optString("captcha_sitekey")
                val service = o.optString("captcha_service", "hcaptcha")
                if (siteKey.isNotBlank() && service == "hcaptcha") {
                    return LoginResult.Captcha(
                        siteKey = siteKey,
                        rqdata = o.optString("captcha_rqdata").ifBlank { null },
                        rqtoken = o.optString("captcha_rqtoken").ifBlank { null },
                    )
                }
                val keys = o.optJSONArray("captcha_key")
                return LoginResult.Failed(
                    if (keys != null && keys.optString(0) == "invalid-response") "The captcha didn't go through. Try again."
                    else "Discord asked for a captcha this app can't show."
                )
            }
            if (status == 429) return LoginResult.Failed("Too many tries. Wait a minute and try again.")
            return LoginResult.Failed(errorMessage(o) ?: "Discord answered $status.")
        }

        /** Finds the first readable error, e.g. "Login or password is invalid." */
        fun errorMessage(o: JSONObject): String? {
            o.optJSONObject("errors")?.let { firstError(it) }?.let { return it }
            return o.optString("message").ifBlank { null }
        }

        private fun firstError(o: JSONObject): String? {
            o.optJSONArray("_errors")?.let { a ->
                for (i in 0 until a.length()) {
                    val msg = a.optJSONObject(i)?.optString("message")
                    if (!msg.isNullOrBlank()) return msg
                }
            }
            val keys = o.keys()
            while (keys.hasNext()) {
                when (val v = o.opt(keys.next())) {
                    is JSONObject -> firstError(v)?.let { return it }
                    is JSONArray -> for (i in 0 until v.length()) {
                        v.optJSONObject(i)?.let { firstError(it) }?.let { return it }
                    }
                }
            }
            return null
        }
    }
}
