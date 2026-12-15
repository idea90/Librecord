package io.github.idea90.cordial.data

import org.json.JSONArray
import org.json.JSONObject

/** Turns Discord's JSON into the app's data classes. Missing fields fall back quietly. */
object Parse {

    fun JSONObject.str(key: String): String? =
        if (has(key) && !isNull(key)) optString(key) else null

    private fun JSONObject.int(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null

    private fun JSONObject.long(key: String): Long =
        if (has(key) && !isNull(key)) (optString(key).toLongOrNull() ?: optLong(key)) else 0L

    inline fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T?): List<T> {
        if (this == null) return emptyList()
        val out = ArrayList<T>(length())
        for (i in 0 until length()) {
            val o = optJSONObject(i) ?: continue
            f(o)?.let { out.add(it) }
        }
        return out
    }

    fun user(o: JSONObject): User = User(
        id = o.optString("id"),
        username = o.optString("username"),
        globalName = o.str("global_name"),
        avatar = o.str("avatar"),
        discriminator = o.str("discriminator") ?: "0",
        bot = o.optBoolean("bot"),
    )

    fun role(o: JSONObject) = Role(
        id = o.optString("id"),
        name = o.optString("name"),
        permissions = o.long("permissions"),
        position = o.optInt("position"),
        color = o.optInt("color"),
    )

    fun overwrite(o: JSONObject) = Overwrite(
        id = o.optString("id"),
        type = when (val t = o.opt("type")) {
            is Number -> t.toInt()
            "member" -> 1
            else -> 0
        },
        allow = o.long("allow"),
        deny = o.long("deny"),
    )

    /** [users] resolves recipient_ids when Discord sends ids instead of full users. */
    fun channel(o: JSONObject, guildId: String?, users: Map<String, User> = emptyMap()): Channel {
        val recipients = o.optJSONArray("recipients").mapObjects { user(it) }.ifEmpty {
            val ids = o.optJSONArray("recipient_ids")
            if (ids == null) emptyList()
            else (0 until ids.length()).mapNotNull { users[ids.optString(it)] }
        }
        return Channel(
            id = o.optString("id"),
            guildId = o.str("guild_id") ?: guildId,
            type = o.optInt("type"),
            name = o.optString("name", ""),
            position = o.optInt("position"),
            parentId = o.str("parent_id"),
            lastMessageId = o.str("last_message_id"),
            topic = o.str("topic"),
            recipients = recipients,
            overwrites = o.optJSONArray("permission_overwrites").mapObjects { overwrite(it) },
            icon = o.str("icon"),
        )
    }

    /** A server from READY or GUILD_CREATE. Newer gateways put some fields under "properties". */
    fun guild(o: JSONObject, myRoles: List<String>?): Guild {
        val props = o.optJSONObject("properties") ?: o
        val id = o.optString("id")
        return Guild(
            id = id,
            name = props.optString("name", o.optString("name")),
            icon = props.str("icon") ?: o.str("icon"),
            ownerId = props.str("owner_id") ?: o.str("owner_id"),
            roles = o.optJSONArray("roles").mapObjects { role(it) },
            channels = o.optJSONArray("channels").mapObjects { channel(it, id) },
            myRoles = myRoles,
        )
    }

    fun attachment(o: JSONObject) = Attachment(
        id = o.optString("id"),
        filename = o.optString("filename"),
        url = o.optString("url"),
        proxyUrl = o.str("proxy_url"),
        size = o.optLong("size"),
        contentType = o.str("content_type"),
        width = o.int("width"),
        height = o.int("height"),
    )

    fun embed(o: JSONObject) = Embed(
        title = o.str("title"),
        description = o.str("description"),
        url = o.str("url"),
        color = o.int("color"),
        authorName = o.optJSONObject("author")?.str("name"),
        providerName = o.optJSONObject("provider")?.str("name"),
        imageUrl = o.optJSONObject("image")?.let { it.str("proxy_url") ?: it.str("url") },
        thumbnailUrl = o.optJSONObject("thumbnail")?.let { it.str("proxy_url") ?: it.str("url") },
        type = o.str("type"),
    )

    fun reaction(o: JSONObject): Reaction {
        val e = o.optJSONObject("emoji") ?: JSONObject()
        return Reaction(
            name = e.optString("name"),
            emojiId = e.str("id"),
            animated = e.optBoolean("animated"),
            count = o.optInt("count", 1),
            me = o.optBoolean("me"),
        )
    }

    fun message(o: JSONObject): Message {
        val ref = o.optJSONObject("referenced_message")
        return Message(
            id = o.optString("id"),
            channelId = o.optString("channel_id"),
            author = o.optJSONObject("author")?.let { user(it) } ?: User("0", "Unknown", null, null),
            content = o.optString("content", ""),
            timestamp = o.optString("timestamp"),
            editedTimestamp = o.str("edited_timestamp"),
            attachments = o.optJSONArray("attachments").mapObjects { attachment(it) },
            embeds = o.optJSONArray("embeds").mapObjects { embed(it) },
            reactions = o.optJSONArray("reactions").mapObjects { reaction(it) },
            mentions = o.optJSONArray("mentions").mapObjects { user(it) },
            referenced = ref?.let { message(it) },
            referencedId = o.optJSONObject("message_reference")?.str("message_id"),
            type = o.optInt("type"),
            nonce = o.str("nonce"),
        )
    }

    fun messages(a: JSONArray): List<Message> = a.mapObjects { message(it) }
}
