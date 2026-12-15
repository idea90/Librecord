package io.github.idea90.cordial.net

import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.Parse
import io.github.idea90.cordial.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, val body: String) : IOException("Discord answered $code") {
    /** Discord's own words for the error, when it gave any. */
    val discordMessage: String?
        get() = runCatching { JSONObject(body).optString("message").ifBlank { null } }.getOrNull()
}

/** A file picked to send with a message. */
class Upload(val name: String, val mime: String, val bytes: ByteArray)

/** Discord's REST API, signed in with the user's token. */
class Rest(private val token: String, private val userAgent: String) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val json = "application/json".toMediaType()

    private fun request(path: String) = Request.Builder()
        .url(BASE + path)
        .header("Authorization", token)
        .header("User-Agent", userAgent)

    private suspend fun call(build: () -> Request): String = withContext(Dispatchers.IO) {
        var tries = 0
        while (true) {
            http.newCall(build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (r.code == 429 && tries < 3) {
                    tries++
                    val wait = runCatching { JSONObject(body).optDouble("retry_after", 1.0) }.getOrDefault(1.0)
                    delay((wait * 1000).toLong().coerceIn(250L, 15_000L))
                } else if (!r.isSuccessful) {
                    throw HttpException(r.code, body)
                } else {
                    return@withContext body
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        ""
    }

    private fun jsonBody(o: JSONObject): RequestBody = o.toString().toRequestBody(json)

    suspend fun me(): User = Parse.user(JSONObject(call { request("/users/@me").get().build() }))

    suspend fun messages(channelId: String, before: String? = null, limit: Int = 50): List<Message> {
        val q = "?limit=$limit" + (before?.let { "&before=$it" } ?: "")
        val body = call { request("/channels/$channelId/messages$q").get().build() }
        return Parse.messages(JSONArray(body))
    }

    suspend fun channel(channelId: String): JSONObject =
        JSONObject(call { request("/channels/$channelId").get().build() })

    suspend fun send(
        channelId: String,
        content: String,
        nonce: String,
        replyTo: String?,
        uploads: List<Upload>,
    ): Message {
        val payload = JSONObject()
            .put("content", content)
            .put("nonce", nonce)
            .put("tts", false)
        if (replyTo != null) {
            payload.put("message_reference", JSONObject().put("message_id", replyTo).put("fail_if_not_exists", false))
            payload.put("allowed_mentions", JSONObject().put("parse", JSONArray(listOf("users", "roles", "everyone"))).put("replied_user", true))
        }
        val body: RequestBody = if (uploads.isEmpty()) {
            jsonBody(payload)
        } else {
            val attachments = JSONArray()
            uploads.forEachIndexed { i, u -> attachments.put(JSONObject().put("id", i).put("filename", u.name)) }
            payload.put("attachments", attachments)
            val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("payload_json", payload.toString())
            uploads.forEachIndexed { i, u ->
                mb.addFormDataPart("files[$i]", u.name, u.bytes.toRequestBody(u.mime.toMediaType()))
            }
            mb.build()
        }
        val res = call { request("/channels/$channelId/messages").post(body).build() }
        return Parse.message(JSONObject(res))
    }

    suspend fun edit(channelId: String, messageId: String, content: String): Message {
        val res = call {
            request("/channels/$channelId/messages/$messageId")
                .patch(jsonBody(JSONObject().put("content", content))).build()
        }
        return Parse.message(JSONObject(res))
    }

    suspend fun delete(channelId: String, messageId: String) {
        call { request("/channels/$channelId/messages/$messageId").delete().build() }
    }

    private fun emojiPath(key: String) = URLEncoder.encode(key, "UTF-8").replace("+", "%20")

    suspend fun addReaction(channelId: String, messageId: String, emojiKey: String) {
        call {
            request("/channels/$channelId/messages/$messageId/reactions/${emojiPath(emojiKey)}/@me")
                .put(ByteArray(0).toRequestBody(null)).build()
        }
    }

    suspend fun removeReaction(channelId: String, messageId: String, emojiKey: String) {
        call {
            request("/channels/$channelId/messages/$messageId/reactions/${emojiPath(emojiKey)}/@me")
                .delete().build()
        }
    }

    suspend fun typing(channelId: String) {
        call { request("/channels/$channelId/typing").post(ByteArray(0).toRequestBody(null)).build() }
    }

    /** Marks a channel as read up to [messageId], like opening it in Discord does. */
    suspend fun ack(channelId: String, messageId: String) {
        call {
            request("/channels/$channelId/messages/$messageId/ack")
                .post(jsonBody(JSONObject().put("token", JSONObject.NULL))).build()
        }
    }

    /** Ends this sign-in on Discord's side, so the token stops working. */
    suspend fun logout() {
        call {
            request("/auth/logout")
                .post(jsonBody(JSONObject().put("provider", JSONObject.NULL).put("voip_provider", JSONObject.NULL)))
                .build()
        }
    }

    companion object {
        const val BASE = "https://discord.com/api/v10"
    }
}
