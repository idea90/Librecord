package io.github.idea90.cordial.data

import org.json.JSONArray
import org.json.JSONObject

/** A reminder about a message, shown as a notification at [at] (milliseconds). */
data class Reminder(val id: String, val at: Long, val message: Message)

/** A message to send at [at]. Text only: files would be too big to keep waiting on the phone. */
data class ScheduledMessage(
    val id: String,
    val at: Long,
    val channelId: String,
    val text: String,
    val silent: Boolean = false,
    val replyToId: String? = null,
    /** Failed sends so far; it's given up on after a few. */
    val tries: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("at", at).put("channel", channelId).put("text", text)
        .put("silent", silent).put("reply", replyToId ?: JSONObject.NULL).put("tries", tries)

    companion object {
        fun fromJson(o: JSONObject) = ScheduledMessage(
            id = o.getString("id"), at = o.getLong("at"), channelId = o.getString("channel"), text = o.getString("text"),
            silent = o.optBoolean("silent"), replyToId = o.optString("reply").takeIf { it.isNotBlank() && it != "null" },
            tries = o.optInt("tries"),
        )
    }
}

/** Turns a message into JSON and back, for saved messages and reminders kept on the phone. */
object MessageCodec {
    fun toJson(m: Message, guildId: String?): JSONObject {
        val a = JSONArray()
        for (x in m.attachments.take(10)) {
            a.put(
                JSONObject().put("id", x.id).put("filename", x.filename).put("url", x.url)
                    .put("proxy_url", x.proxyUrl ?: JSONObject.NULL).put("size", x.size)
                    .put("content_type", x.contentType ?: JSONObject.NULL)
                    .put("width", x.width ?: JSONObject.NULL).put("height", x.height ?: JSONObject.NULL)
            )
        }
        return JSONObject()
            .put("id", m.id)
            .put("channel_id", m.channelId)
            .put("guild_id", guildId ?: m.guildId ?: JSONObject.NULL)
            .put("content", m.content.take(4000))
            .put("timestamp", m.timestamp)
            .put(
                "author",
                JSONObject().put("id", m.author.id).put("username", m.author.username)
                    .put("global_name", m.author.globalName ?: JSONObject.NULL)
                    .put("avatar", m.author.avatar ?: JSONObject.NULL)
                    .put("bot", m.author.bot)
            )
            .put("attachments", a)
    }

    fun fromJson(o: JSONObject): Message {
        val u = o.getJSONObject("author")
        val a = o.optJSONArray("attachments") ?: JSONArray()
        return Message(
            id = o.getString("id"),
            channelId = o.getString("channel_id"),
            author = User(
                id = u.getString("id"),
                username = u.optString("username"),
                globalName = u.optStringOrNull("global_name"),
                avatar = u.optStringOrNull("avatar"),
                bot = u.optBoolean("bot"),
            ),
            content = o.optString("content"),
            timestamp = o.optString("timestamp"),
            attachments = (0 until a.length()).map { i ->
                val x = a.getJSONObject(i)
                Attachment(
                    id = x.optString("id"),
                    filename = x.optString("filename"),
                    url = x.optString("url"),
                    proxyUrl = x.optStringOrNull("proxy_url"),
                    size = x.optLong("size"),
                    contentType = x.optStringOrNull("content_type"),
                    width = if (x.isNull("width")) null else x.optInt("width"),
                    height = if (x.isNull("height")) null else x.optInt("height"),
                )
            },
            guildId = o.optStringOrNull("guild_id"),
        )
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
}
