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
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, val body: String) : IOException("Discord answered $code") {
    /** Discord's own words for the error, when it gave any. */
    val discordMessage: String?
        get() = runCatching {
            val o = JSONObject(body)
            // "Invalid Form Body" says little; the first field error says what was wrong.
            o.optJSONObject("errors")?.let { firstFieldError(it) } ?: o.optString("message").ifBlank { null }
        }.getOrNull()

    /** Discord wants you to confirm it's you first: the ticket and the ways it takes ("totp", "password"...). */
    val mfa: Pair<String, List<String>>?
        get() = runCatching {
            val m = JSONObject(body).optJSONObject("mfa") ?: return@runCatching null
            val ticket = m.optString("ticket").ifBlank { return@runCatching null }
            val methods = m.optJSONArray("methods")
            ticket to (0 until (methods?.length() ?: 0)).mapNotNull { methods!!.optJSONObject(it)?.optString("type")?.ifBlank { null } }
        }.getOrNull()

    private fun firstFieldError(o: JSONObject): String? {
        o.optJSONArray("_errors")?.optJSONObject(0)?.optString("message")?.ifBlank { null }?.let { return it }
        for (k in o.keys()) o.optJSONObject(k)?.let { inner -> firstFieldError(inner)?.let { return it } }
        return null
    }
}

/** Tells how much of a request body has gone out, from 0 to 1, about every percent. */
private class ProgressBody(private val inner: RequestBody, private val onProgress: (Float) -> Unit) : RequestBody() {
    override fun contentType() = inner.contentType()
    override fun contentLength() = inner.contentLength()
    override fun writeTo(sink: okio.BufferedSink) {
        val total = contentLength().toFloat()
        var sent = 0L
        var last = -1
        val counting = object : okio.ForwardingSink(sink) {
            override fun write(source: okio.Buffer, byteCount: Long) {
                super.write(source, byteCount)
                sent += byteCount
                if (total > 0) {
                    val pct = (sent * 100 / total).toInt()
                    if (pct != last) { last = pct; onProgress((sent / total).coerceAtMost(1f)) }
                }
            }
        }
        val buffered = counting.buffer()
        inner.writeTo(buffered)
        buffered.flush()
    }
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

    /** Proof of a 2FA code or password from [mfaFinish]; sent with requests while it lasts. */
    @Volatile var mfaToken: String? = null

    private fun request(path: String) = Request.Builder()
        .url(BASE + path)
        .header("Authorization", token)
        .header("User-Agent", userAgent)
        .also { b -> mfaToken?.let { b.header("X-Discord-MFA-Authorization", it) } }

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
        stickerIds: List<String> = emptyList(),
        flags: Int = 0,
        onProgress: ((Float) -> Unit)? = null,
        poll: JSONObject? = null,
    ): Message {
        val payload = JSONObject()
            .put("content", content)
            .put("nonce", nonce)
            .put("tts", false)
        if (flags != 0) payload.put("flags", flags)
        poll?.let { payload.put("poll", it) }
        if (stickerIds.isNotEmpty()) payload.put("sticker_ids", JSONArray(stickerIds))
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
            mb.build().let { if (onProgress != null) ProgressBody(it, onProgress) else it }
        }
        val res = call { request("/channels/$channelId/messages").post(body).build() }
        return Parse.message(JSONObject(res))
    }

    /** Forwards a message (with its files and embeds) into another chat. */
    suspend fun forward(targetId: String, nonce: String, channelId: String, messageId: String, guildId: String?): Message {
        val ref = JSONObject().put("type", 1).put("message_id", messageId).put("channel_id", channelId)
        guildId?.let { ref.put("guild_id", it) }
        val payload = JSONObject().put("nonce", nonce).put("tts", false).put("message_reference", ref)
        return Parse.message(JSONObject(call { request("/channels/$targetId/messages").post(jsonBody(payload)).build() }))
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

    suspend fun addReaction(channelId: String, messageId: String, emojiKey: String, burst: Boolean = false) {
        val q = if (burst) "?location=Message&type=1" else ""
        call {
            request("/channels/$channelId/messages/$messageId/reactions/${emojiPath(emojiKey)}/@me$q")
                .put(ByteArray(0).toRequestBody(null)).build()
        }
    }

    /** Up to 100 people who reacted with this emoji. */
    suspend fun reactors(channelId: String, messageId: String, emojiKey: String): JSONArray = JSONArray(call {
        request("/channels/$channelId/messages/$messageId/reactions/${emojiPath(emojiKey)}?limit=100").get().build()
    })

    suspend fun removeReaction(channelId: String, messageId: String, emojiKey: String, burst: Boolean = false) {
        val path = if (burst) "${emojiPath(emojiKey)}/1/@me?location=Message&burst=true" else "${emojiPath(emojiKey)}/@me"
        call {
            request("/channels/$channelId/messages/$messageId/reactions/$path")
                .delete().build()
        }
    }

    suspend fun typing(channelId: String) {
        call { request("/channels/$channelId/typing").post(ByteArray(0).toRequestBody(null)).build() }
    }

    /** Soundboard sounds: Discord's own, or a server's. */
    suspend fun soundboardSounds(guildId: String?): JSONArray =
        if (guildId == null) JSONArray(call { request("/soundboard-default-sounds").get().build() })
        else JSONObject(call { request("/guilds/$guildId/soundboard-sounds").get().build() }).optJSONArray("items") ?: JSONArray()

    suspend fun playSound(channelId: String, soundId: String, guildId: String?) {
        val body = JSONObject().put("sound_id", soundId).put("source_guild_id", guildId ?: JSONObject.NULL)
        call { request("/channels/$channelId/send-soundboard-sound").post(jsonBody(body)).build() }
    }

    /** Rings everyone in a DM or group. A call must already be going on there. */
    suspend fun ring(channelId: String) {
        call { request("/channels/$channelId/call/ring").post(jsonBody(JSONObject().put("recipients", JSONObject.NULL))).build() }
    }

    suspend fun stopRinging(channelId: String, users: List<String>) {
        call { request("/channels/$channelId/call/stop-ringing").post(jsonBody(JSONObject().put("recipients", JSONArray(users)))).build() }
    }

    /** Marks a channel as read up to [messageId], like opening it in Discord does. */
    suspend fun ack(channelId: String, messageId: String) {
        call {
            request("/channels/$channelId/messages/$messageId/ack")
                .post(jsonBody(JSONObject().put("token", JSONObject.NULL))).build()
        }
    }

    /** Moves your read marker back to [messageId] on purpose, keeping [mentions] as the badge. */
    suspend fun ackManual(channelId: String, messageId: String, mentions: Int) {
        call {
            request("/channels/$channelId/messages/$messageId/ack")
                .post(jsonBody(JSONObject().put("manual", true).put("mention_count", mentions))).build()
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

    private val empty: RequestBody get() = ByteArray(0).toRequestBody(null)

    suspend fun messagesAround(channelId: String, messageId: String): List<Message> =
        Parse.messages(JSONArray(call { request("/channels/$channelId/messages?limit=50&around=$messageId").get().build() }))

    suspend fun messagesAfter(channelId: String, after: String): List<Message> =
        Parse.messages(JSONArray(call { request("/channels/$channelId/messages?limit=50&after=$after").get().build() }))

    /** Messages that mention you, newest first. */
    suspend fun mentions(before: String? = null): List<Message> {
        val q = "?limit=25&roles=true&everyone=true" + (before?.let { "&before=$it" } ?: "")
        return Parse.messages(JSONArray(call { request("/users/@me/mentions$q").get().build() }))
    }

    /**
     * Searches messages in a server or a DM. Returns null while Discord is still indexing,
     * then the hits and the total.
     */
    suspend fun search(guildId: String?, channelId: String?, query: String, offset: Int, has: List<String> = emptyList()): Pair<List<Message>, Int>? {
        val q = "?offset=$offset" + (if (query.isNotBlank()) "&content=" + URLEncoder.encode(query, "UTF-8") else "") +
            has.joinToString("") { "&has=$it" } +
            (if (guildId != null && channelId != null) "&channel_id=$channelId" else "")
        val path = if (guildId != null) "/guilds/$guildId/messages/search$q" else "/channels/$channelId/messages/search$q"
        val o = JSONObject(call { request(path).get().build() })
        if (!o.has("messages")) return null
        val groups = o.optJSONArray("messages") ?: JSONArray()
        val out = ArrayList<Message>()
        for (i in 0 until groups.length()) {
            val g = groups.optJSONArray(i) ?: continue
            var hit: JSONObject? = null
            for (j in 0 until g.length()) {
                val m = g.optJSONObject(j) ?: continue
                if (m.optBoolean("hit") || hit == null) hit = m
                if (m.optBoolean("hit")) break
            }
            hit?.let { out.add(Parse.message(it)) }
        }
        return out to o.optInt("total_results")
    }

    suspend fun pins(channelId: String): List<Message> = try {
        Parse.messages(JSONArray(call { request("/channels/$channelId/pins").get().build() }))
    } catch (e: HttpException) {
        if (e.code != 404 && e.code != 410) throw e
        val o = JSONObject(call { request("/channels/$channelId/messages/pins?limit=50").get().build() })
        val items = o.optJSONArray("items") ?: JSONArray()
        (0 until items.length()).mapNotNull { items.optJSONObject(it)?.optJSONObject("message")?.let { m -> Parse.message(m) } }
    }

    suspend fun pin(channelId: String, messageId: String, on: Boolean) {
        call {
            val b = request("/channels/$channelId/pins/$messageId")
            (if (on) b.put(empty) else b.delete()).build()
        }
    }

    suspend fun profile(userId: String, guildId: String?, mutual: Boolean = true): JSONObject {
        val q = "?with_mutual_guilds=$mutual&with_mutual_friends_count=false" + (guildId?.let { "&guild_id=$it" } ?: "")
        return try {
            JSONObject(call { request("/users/$userId/profile$q").get().build() })
        } catch (e: HttpException) {
            // Your own profile has no mutual servers; ask again plainly if Discord turns it down.
            if (!mutual || e.code != 400) throw e
            JSONObject(call { request("/users/$userId/profile?with_mutual_guilds=false").get().build() })
        }
    }

    /** Opens (or finds) the DM with a user. */
    suspend fun openDm(userId: String): JSONObject = JSONObject(call {
        request("/users/@me/channels").post(jsonBody(JSONObject().put("recipients", JSONArray(listOf(userId))))).build()
    })

    suspend fun addFriend(username: String) {
        call {
            request("/users/@me/relationships")
                .post(jsonBody(JSONObject().put("username", username).put("discriminator", JSONObject.NULL))).build()
        }
    }

    /** Accepts a request or sends one to a known user. */
    suspend fun putRelationship(userId: String, type: Int? = null) {
        val body = JSONObject().apply { if (type != null) put("type", type) }
        call { request("/users/@me/relationships/$userId").put(jsonBody(body)).build() }
    }

    suspend fun removeRelationship(userId: String) {
        call { request("/users/@me/relationships/$userId").delete().build() }
    }

    /** Changes notification settings; [guildId] null means direct messages. */
    suspend fun guildSettings(guildId: String?, body: JSONObject): JSONObject {
        val id = guildId ?: "%40me"
        return JSONObject(call { request("/users/@me/guilds/$id/settings").patch(jsonBody(body)).build() })
    }

    suspend fun ackBulk(pairs: List<Pair<String, String>>) {
        val a = JSONArray()
        pairs.forEach { (c, m) -> a.put(JSONObject().put("channel_id", c).put("message_id", m).put("read_state_type", 0)) }
        call { request("/read-states/ack-bulk").post(jsonBody(JSONObject().put("read_states", a))).build() }
    }

    suspend fun settings(body: JSONObject) {
        call { request("/users/@me/settings").patch(jsonBody(body)).build() }
    }

    suspend fun guildInfo(guildId: String): JSONObject =
        JSONObject(call { request("/guilds/$guildId?with_counts=true").get().build() })

    suspend fun createInvite(channelId: String): String {
        val body = JSONObject().put("max_age", 604800).put("max_uses", 0).put("temporary", false)
        val o = JSONObject(call { request("/channels/$channelId/invites").post(jsonBody(body)).build() })
        return "https://discord.gg/" + o.optString("code")
    }

    /** GIFs from Discord's own GIF search (Tenor). Empty query gives trending ones. */
    suspend fun gifs(query: String): JSONArray {
        val path = if (query.isBlank()) "/gifs/trending-gifs?media_format=mp4&provider=tenor&locale=en-US"
        else "/gifs/search?q=" + URLEncoder.encode(query, "UTF-8") + "&media_format=mp4&provider=tenor&locale=en-US"
        return JSONArray(call { request(path).get().build() })
    }

    /** What an invite leads to: the server (or group), its counts and who sent it. */
    suspend fun invite(code: String): JSONObject = JSONObject(call {
        request("/invites/" + URLEncoder.encode(code, "UTF-8") + "?with_counts=true&with_expiration=true").get().build()
    })

    /** Joins the server or group an invite leads to. Discord may ask for a captcha first. */
    suspend fun joinInvite(code: String, captchaKey: String? = null, rqtoken: String? = null): JSONObject = JSONObject(call {
        request("/invites/" + URLEncoder.encode(code, "UTF-8")).post(jsonBody(JSONObject())).apply {
            captchaKey?.let { header("X-Captcha-Key", it) }
            rqtoken?.let { header("X-Captcha-Rqtoken", it) }
        }.build()
    })

    /**
     * Starts a thread. With [messageId] it hangs off that message; in a forum, [firstMessage]
     * is the post's opening message and [tags] its forum tags.
     */
    suspend fun createThread(
        channelId: String,
        name: String,
        messageId: String? = null,
        private: Boolean = false,
        tags: List<String> = emptyList(),
        firstMessage: String? = null,
    ): JSONObject {
        val body = JSONObject().put("name", name).put("auto_archive_duration", 1440)
        val path = if (messageId != null) {
            "/channels/$channelId/messages/$messageId/threads"
        } else {
            if (firstMessage != null) {
                body.put("message", JSONObject().put("content", firstMessage))
                if (tags.isNotEmpty()) body.put("applied_tags", JSONArray(tags))
            } else {
                body.put("type", if (private) 12 else 11)
                if (private) body.put("invitable", true)
            }
            "/channels/$channelId/threads"
        }
        return JSONObject(call { request(path).post(jsonBody(body)).build() })
    }

    /** Sets your vote in a poll to exactly [answerIds]; none takes it back. */
    suspend fun votePoll(channelId: String, messageId: String, answerIds: List<Int>) {
        val body = JSONObject().put("answer_ids", JSONArray(answerIds.map { it.toString() }))
        call { request("/channels/$channelId/polls/$messageId/answers/@me").put(jsonBody(body)).build() }
    }

    /** Tells a bot that a button, menu, form or slash command was used. Discord answers with nothing. */
    suspend fun interact(body: JSONObject) {
        // Sent as a form with payload_json, the way Discord's own apps send it.
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("payload_json", body.toString()).build()
        call { request("/interactions").post(form).build() }
    }

    /** The slash commands you can use in a server (or, with no server, in [channelId]). */
    suspend fun commandIndex(guildId: String?, channelId: String): JSONObject = JSONObject(call {
        request(if (guildId != null) "/guilds/$guildId/application-command-index" else "/channels/$channelId/application-command-index").get().build()
    })

    /** Starts a group chat with [userIds] (a DM when there's one). */
    suspend fun openGroup(userIds: List<String>): JSONObject = JSONObject(call {
        request("/users/@me/channels").post(jsonBody(JSONObject().put("recipients", JSONArray(userIds)))).build()
    })

    suspend fun renameChannel(channelId: String, name: String): JSONObject = JSONObject(call {
        request("/channels/$channelId").patch(jsonBody(JSONObject().put("name", name.ifBlank { JSONObject.NULL }))).build()
    })

    suspend fun addRecipient(channelId: String, userId: String) {
        call { request("/channels/$channelId/recipients/$userId").put(jsonBody(JSONObject())).build() }
    }

    suspend fun removeRecipient(channelId: String, userId: String) {
        call { request("/channels/$channelId/recipients/$userId").delete().build() }
    }

    /** Leaves a group chat, or closes a DM. */
    suspend fun closeChannel(channelId: String) {
        call { request("/channels/$channelId?silent=false").delete().build() }
    }

    suspend fun setNickname(guildId: String, nick: String) {
        call { request("/guilds/$guildId/members/@me").patch(jsonBody(JSONObject().put("nick", nick.ifBlank { JSONObject.NULL }))).build() }
    }

    suspend fun setDisplayName(name: String): JSONObject = JSONObject(call {
        request("/users/@me").patch(jsonBody(JSONObject().put("global_name", name.ifBlank { JSONObject.NULL }))).build()
    })

    suspend fun setProfile(bio: String, pronouns: String) {
        call { request("/users/@me/profile").patch(jsonBody(JSONObject().put("bio", bio).put("pronouns", pronouns))).build() }
    }

    // ---- Your account ----

    /** Your own user with the private parts: email, phone, 2FA, Nitro and banner. */
    suspend fun meFull(): JSONObject = JSONObject(call { request("/users/@me").get().build() })

    /** Changes your user: global_name, avatar, banner, username, email, password... Answers with the new user. */
    suspend fun editMe(body: JSONObject): JSONObject = JSONObject(call { request("/users/@me").patch(jsonBody(body)).build() })

    /** Confirms a 2FA code (or password) for a ticket, and keeps the proof for the next requests. */
    suspend fun mfaFinish(ticket: String, type: String, data: String) {
        val o = JSONObject(call {
            request("/mfa/finish").post(jsonBody(JSONObject().put("ticket", ticket).put("mfa_type", type).put("data", data))).build()
        })
        mfaToken = o.optString("token").ifBlank { null }
    }

    /** Texts a 2FA code to your phone for a ticket. */
    suspend fun mfaSms(ticket: String) {
        call { request("/auth/mfa/sms/send").post(jsonBody(JSONObject().put("ticket", ticket))).build() }
    }

    suspend fun usernameTaken(name: String): Boolean = JSONObject(call {
        request("/users/@me/pomelo-attempt").post(jsonBody(JSONObject().put("username", name))).build()
    }).optBoolean("taken", false)

    /** Emails a code to your current address, before it can be changed. */
    suspend fun sendEmailCode() {
        call { request("/users/@me/email").put(jsonBody(JSONObject())).build() }
    }

    /** Swaps the emailed code for the token that lets the email change. */
    suspend fun verifyEmailCode(code: String): String = JSONObject(call {
        request("/users/@me/email/verify-code").post(jsonBody(JSONObject().put("code", code))).build()
    }).getString("token")

    suspend fun sessions(): JSONArray =
        JSONObject(call { request("/auth/sessions").get().build() }).optJSONArray("user_sessions") ?: JSONArray()

    suspend fun logoutSessions(hashes: List<String>) {
        call { request("/auth/sessions/logout").post(jsonBody(JSONObject().put("session_id_hashes", JSONArray(hashes)))).build() }
    }

    suspend fun connections(): JSONArray = JSONArray(call { request("/users/@me/connections").get().build() })

    suspend fun editConnection(type: String, id: String, body: JSONObject) {
        call { request("/users/@me/connections/$type/${URLEncoder.encode(id, "UTF-8")}").patch(jsonBody(body)).build() }
    }

    suspend fun removeConnection(type: String, id: String) {
        call { request("/users/@me/connections/$type/${URLEncoder.encode(id, "UTF-8")}").delete().build() }
    }

    /** Where to sign in to the other service to connect it. */
    suspend fun connectUrl(type: String): String =
        JSONObject(call { request("/connections/$type/authorize").get().build() }).getString("url")

    suspend fun connectCallback(type: String, body: JSONObject) {
        call { request("/connections/$type/callback").post(jsonBody(body)).build() }
    }

    /** Your settings as Discord stores them now: protobuf (PreloadedUserSettings). */
    suspend fun settingsProto(): ByteArray? = JSONObject(call { request("/users/@me/settings-proto/1").get().build() })
        .optString("settings").ifBlank { null }?.let { java.util.Base64.getDecoder().decode(it) }

    /** Changes the settings present in [partial]; the rest stay as they are. */
    suspend fun patchSettingsProto(partial: ByteArray) {
        call {
            request("/users/@me/settings-proto/1")
                .patch(jsonBody(JSONObject().put("settings", java.util.Base64.getEncoder().encodeToString(partial)))).build()
        }
    }

    // ---- Threads, notes, message requests, events, rules ----

    suspend fun joinThread(id: String) {
        call { request("/channels/$id/thread-members/@me").put(jsonBody(JSONObject())).build() }
    }

    suspend fun leaveThread(id: String) {
        call { request("/channels/$id/thread-members/@me").delete().build() }
    }

    /** Your private note on someone; null when there's none. */
    suspend fun note(userId: String): String? = try {
        JSONObject(call { request("/users/@me/notes/$userId").get().build() }).optString("note").ifBlank { null }
    } catch (e: HttpException) {
        if (e.code == 404) null else throw e
    }

    suspend fun setNote(userId: String, note: String) {
        call { request("/users/@me/notes/$userId").put(jsonBody(JSONObject().put("note", note))).build() }
    }

    suspend fun acceptRequest(channelId: String): JSONObject = JSONObject(call {
        request("/channels/$channelId/recipients/@me").put(jsonBody(JSONObject().put("consent_status", 2))).build()
    })

    suspend fun rejectRequest(channelId: String) {
        call { request("/channels/$channelId/recipients/@me").delete().build() }
    }

    suspend fun editChannel(channelId: String, body: JSONObject): JSONObject =
        JSONObject(call { request("/channels/$channelId").patch(jsonBody(body)).build() })

    // ---- Moderation and server management ----

    /** A request that notes [reason] in the server's audit log. */
    private fun modRequest(path: String, reason: String?) = request(path).also { b ->
        reason?.trim()?.takeIf { it.isNotEmpty() }?.let { b.header("X-Audit-Log-Reason", URLEncoder.encode(it.take(512), "UTF-8")) }
    }

    suspend fun kick(guildId: String, userId: String, reason: String?) {
        call { modRequest("/guilds/$guildId/members/$userId", reason).delete().build() }
    }

    suspend fun ban(guildId: String, userId: String, deleteSeconds: Int, reason: String?) {
        val body = JSONObject().put("delete_message_seconds", deleteSeconds)
        call { modRequest("/guilds/$guildId/bans/$userId", reason).put(jsonBody(body)).build() }
    }

    suspend fun unban(guildId: String, userId: String) {
        call { request("/guilds/$guildId/bans/$userId").delete().build() }
    }

    suspend fun bans(guildId: String): JSONArray =
        JSONArray(call { request("/guilds/$guildId/bans?limit=1000").get().build() })

    suspend fun editMember(guildId: String, userId: String, body: JSONObject, reason: String? = null): JSONObject =
        JSONObject(call { modRequest("/guilds/$guildId/members/$userId", reason).patch(jsonBody(body)).build() })

    suspend fun guildMember(guildId: String, userId: String): JSONObject =
        JSONObject(call { request("/guilds/$guildId/members/$userId").get().build() })

    suspend fun editGuild(guildId: String, body: JSONObject): JSONObject =
        JSONObject(call { request("/guilds/$guildId").patch(jsonBody(body)).build() })

    suspend fun createRole(guildId: String, body: JSONObject): JSONObject =
        JSONObject(call { request("/guilds/$guildId/roles").post(jsonBody(body)).build() })

    suspend fun editRole(guildId: String, roleId: String, body: JSONObject): JSONObject =
        JSONObject(call { request("/guilds/$guildId/roles/$roleId").patch(jsonBody(body)).build() })

    suspend fun deleteRole(guildId: String, roleId: String) {
        call { request("/guilds/$guildId/roles/$roleId").delete().build() }
    }

    suspend fun createChannel(guildId: String, body: JSONObject): JSONObject =
        JSONObject(call { request("/guilds/$guildId/channels").post(jsonBody(body)).build() })

    suspend fun deleteChannel(channelId: String) {
        call { request("/channels/$channelId").delete().build() }
    }

    /** Sets a channel override for a role (type 0) or member (type 1). */
    suspend fun putOverwrite(channelId: String, targetId: String, type: Int, allow: Long, deny: Long) {
        val body = JSONObject().put("type", type).put("allow", allow.toString()).put("deny", deny.toString())
        call { request("/channels/$channelId/permissions/$targetId").put(jsonBody(body)).build() }
    }

    suspend fun deleteOverwrite(channelId: String, targetId: String) {
        call { request("/channels/$channelId/permissions/$targetId").delete().build() }
    }

    /** New positions for roles, as [{ id, position }]. */
    suspend fun reorderRoles(guildId: String, order: List<Pair<String, Int>>) {
        val a = JSONArray().also { arr -> order.forEach { (id, p) -> arr.put(JSONObject().put("id", id).put("position", p)) } }
        call { request("/guilds/$guildId/roles").patch(a.toString().toRequestBody(json)).build() }
    }

    /** New positions for channels, as [{ id, position }]. */
    suspend fun reorderChannels(guildId: String, order: List<Pair<String, Int>>) {
        val a = JSONArray().also { arr -> order.forEach { (id, p) -> arr.put(JSONObject().put("id", id).put("position", p)) } }
        call { request("/guilds/$guildId/channels").patch(a.toString().toRequestBody(json)).build() }
    }

    suspend fun auditLog(guildId: String, before: String?): JSONObject =
        JSONObject(call { request("/guilds/$guildId/audit-logs?limit=50" + (before?.let { "&before=$it" } ?: "")).get().build() })

    /**
     * Has Discord fetch and host an image for an activity under your app [appId], giving back the
     * "mp:…" key to put in the activity's assets.
     */
    suspend fun externalAsset(appId: String, url: String): String? {
        val a = JSONArray(call {
            request("/applications/$appId/external-assets").post(jsonBody(JSONObject().put("urls", JSONArray().put(url)))).build()
        })
        return a.optJSONObject(0)?.optString("external_asset_path")?.ifBlank { null }?.let { "mp:$it" }
    }

    // AutoMod rules

    suspend fun automodRules(guildId: String): JSONArray =
        JSONArray(call { request("/guilds/$guildId/auto-moderation/rules").get().build() })

    suspend fun createAutomodRule(guildId: String, body: JSONObject): JSONObject =
        JSONObject(call { request("/guilds/$guildId/auto-moderation/rules").post(jsonBody(body)).build() })

    suspend fun editAutomodRule(guildId: String, ruleId: String, body: JSONObject): JSONObject =
        JSONObject(call { request("/guilds/$guildId/auto-moderation/rules/$ruleId").patch(jsonBody(body)).build() })

    suspend fun deleteAutomodRule(guildId: String, ruleId: String) {
        call { request("/guilds/$guildId/auto-moderation/rules/$ruleId").delete().build() }
    }

    // Webhooks

    suspend fun guildWebhooks(guildId: String): JSONArray =
        JSONArray(call { request("/guilds/$guildId/webhooks").get().build() })

    suspend fun createWebhook(channelId: String, name: String): JSONObject =
        JSONObject(call { request("/channels/$channelId/webhooks").post(jsonBody(JSONObject().put("name", name))).build() })

    suspend fun editWebhook(webhookId: String, body: JSONObject): JSONObject =
        JSONObject(call { request("/webhooks/$webhookId").patch(jsonBody(body)).build() })

    suspend fun deleteWebhook(webhookId: String) {
        call { request("/webhooks/$webhookId").delete().build() }
    }

    suspend fun createGuild(name: String, icon: String?): JSONObject {
        val body = JSONObject().put("name", name)
        icon?.let { body.put("icon", it) }
        return JSONObject(call { request("/guilds").post(jsonBody(body)).build() })
    }

    suspend fun events(guildId: String): JSONArray =
        JSONArray(call { request("/guilds/$guildId/scheduled-events?with_user_count=true").get().build() })

    /** The events in a server you said you're interested in. */
    suspend fun myEvents(guildId: String): JSONArray =
        JSONArray(call { request("/users/@me/scheduled-events?guild_ids=$guildId").get().build() })

    suspend fun eventInterest(guildId: String, eventId: String, on: Boolean) {
        call {
            val b = request("/guilds/$guildId/scheduled-events/$eventId/users/@me")
            (if (on) b.put(jsonBody(JSONObject())) else b.delete()).build()
        }
    }

    suspend fun memberVerification(guildId: String): JSONObject =
        JSONObject(call { request("/guilds/$guildId/member-verification").get().build() })

    /** Sends your answers to a server's rules; the reply says whether you're in or waiting for a moderator. */
    suspend fun submitVerification(guildId: String, body: JSONObject): JSONObject {
        val text = call { request("/guilds/$guildId/requests/@me").put(jsonBody(body)).build() }
        return runCatching { JSONObject(text) }.getOrDefault(JSONObject())
    }

    suspend fun leaveGuild(guildId: String) {
        call { request("/users/@me/guilds/$guildId").delete(jsonBody(JSONObject().put("lurking", false))).build() }
    }

    /** Discord's GIF topics (Tenor's categories), as {categories: [{name, src}], gifs: [...]}. */
    suspend fun gifCategories(): JSONObject =
        JSONObject(call { request("/gifs/trending?provider=tenor&locale=en-US&media_format=mp4").get().build() })

    /** Posts in a forum channel, newest activity first. */
    suspend fun forumPosts(
        channelId: String, offset: Int, archived: Boolean,
        sortBy: String = "last_message_time", tags: List<String> = emptyList(),
    ): JSONObject {
        val q = "?archived=$archived&sort_by=$sortBy&sort_order=desc&limit=25&tag_setting=match_some&offset=$offset" +
            tags.joinToString("") { "&tag=$it" }
        return JSONObject(call { request("/channels/$channelId/threads/search$q").get().build() })
    }

    suspend fun sticker(id: String): JSONObject = JSONObject(call { request("/stickers/$id").get().build() })

    /** Sends a voice message: uploads the recording, then posts it with its waveform. */
    suspend fun sendVoice(channelId: String, ogg: ByteArray, seconds: Double, waveform: String, nonce: String): Message {
        val req = JSONObject().put(
            "files",
            JSONArray().put(JSONObject().put("filename", "voice-message.ogg").put("file_size", ogg.size).put("id", "0"))
        )
        val up = JSONObject(call { request("/channels/$channelId/attachments").post(jsonBody(req)).build() })
            .optJSONArray("attachments")?.optJSONObject(0) ?: throw IOException("No upload address")
        val url = up.optString("upload_url")
        withContext(Dispatchers.IO) {
            http.newCall(
                Request.Builder().url(url).put(ogg.toRequestBody("audio/ogg".toMediaType())).build()
            ).execute().use { r -> if (!r.isSuccessful) throw HttpException(r.code, r.body?.string().orEmpty()) }
        }
        val payload = JSONObject()
            .put("content", "")
            .put("nonce", nonce)
            .put("flags", 8192)
            .put(
                "attachments",
                JSONArray().put(
                    JSONObject().put("id", "0").put("filename", "voice-message.ogg")
                        .put("uploaded_filename", up.optString("upload_filename"))
                        .put("duration_secs", seconds).put("waveform", waveform)
                )
            )
        return Parse.message(JSONObject(call { request("/channels/$channelId/messages").post(jsonBody(payload)).build() }))
    }

    companion object {
        const val BASE = "https://discord.com/api/v10"
    }
}
