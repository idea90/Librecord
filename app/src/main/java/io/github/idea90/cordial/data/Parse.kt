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
        hoist = o.optBoolean("hoist"),
        mentionable = o.optBoolean("mentionable"),
        managed = o.optBoolean("managed"),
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
            nsfw = o.optBoolean("nsfw"),
            ownerId = o.str("owner_id"),
            archived = o.optJSONObject("thread_metadata")?.optBoolean("archived") == true,
            appliedTags = strings(o.optJSONArray("applied_tags")),
            messageCount = o.optInt("message_count"),
            availableTags = o.optJSONArray("available_tags").mapObjects { t ->
                ForumTag(t.optString("id"), t.optString("name"), t.str("emoji_name"), t.str("emoji_id"))
            },
            messageRequest = o.optBoolean("is_message_request"),
            spam = o.optBoolean("is_spam"),
            slowmode = o.optInt("rate_limit_per_user"),
        )
    }

    fun strings(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    fun emoji(o: JSONObject, guildId: String) = GuildEmoji(
        id = o.optString("id"),
        name = o.optString("name"),
        animated = o.optBoolean("animated"),
        guildId = guildId,
    )

    fun sticker(o: JSONObject, guildId: String?) = Sticker(
        id = o.optString("id"),
        name = o.optString("name"),
        formatType = o.optInt("format_type", 1),
        guildId = guildId,
    )

    fun member(o: JSONObject?): MemberInfo? = o?.let {
        MemberInfo(nick = it.str("nick"), roles = strings(it.optJSONArray("roles")), avatar = it.str("avatar"))
    }

    fun relationship(o: JSONObject, users: Map<String, User>): Relationship? {
        val u = o.optJSONObject("user")?.let { user(it) } ?: users[o.optString("user_id", o.optString("id"))] ?: return null
        return Relationship(id = o.optString("id", u.id), type = o.optInt("type"), user = u, nickname = o.str("nickname"))
    }

    /** One server's notification settings, from READY or USER_GUILD_SETTINGS_UPDATE. */
    fun guildSettings(o: JSONObject): GuildSettings {
        val overrides = HashMap<String, ChannelSettings>()
        fun put(c: JSONObject, id: String) {
            overrides[id] = ChannelSettings(c.optBoolean("muted"), c.optInt("message_notifications", 3), muteEnd(c), c.optInt("flags"))
        }
        when (val co = o.opt("channel_overrides")) {
            is JSONArray -> co.mapObjects { c -> put(c, c.optString("channel_id")) }
            is JSONObject -> co.keys().forEach { k -> co.optJSONObject(k)?.let { put(it, k) } }
        }
        return GuildSettings(
            guildId = o.str("guild_id"),
            muted = o.optBoolean("muted"),
            level = o.optInt("message_notifications", 3),
            suppressEveryone = o.optBoolean("suppress_everyone"),
            channels = overrides,
            suppressRoles = o.optBoolean("suppress_roles"),
            muteEnd = muteEnd(o),
            flags = o.optInt("flags"),
        )
    }

    /** Someone's activities, without the custom status (shown on its own). */
    fun activities(p: JSONObject): List<Activity> = p.optJSONArray("activities").mapObjects { a ->
        val type = a.optInt("type")
        if (type == 4 || type == 6) return@mapObjects null
        val app = a.str("application_id")
        val assets = a.optJSONObject("assets")
        val key = assets?.str("large_image") ?: assets?.str("small_image")
        val image = key?.let { k ->
            when {
                k.startsWith("spotify:") -> "https://i.scdn.co/image/" + k.removePrefix("spotify:")
                k.startsWith("mp:") -> "https://media.discordapp.net/" + k.removePrefix("mp:")
                k.startsWith("youtube:") -> "https://i.ytimg.com/vi/" + k.removePrefix("youtube:") + "/hqdefault.jpg"
                k.startsWith("twitch:") -> "https://static-cdn.jtvnw.net/previews-ttv/live_user_" + k.removePrefix("twitch:") + "-320x180.jpg"
                app != null && !k.contains(':') -> "https://cdn.discordapp.com/app-assets/$app/$k.png"
                else -> null
            }
        }
        val ts = a.optJSONObject("timestamps")
        Activity(
            type = type,
            name = a.optString("name"),
            details = a.str("details"),
            state = a.str("state"),
            start = ts?.optLong("start")?.takeIf { it > 0 },
            end = ts?.optLong("end")?.takeIf { it > 0 },
            image = image,
            imageText = assets?.str("large_text"),
            url = a.str("url"),
        )
    }

    private fun muteEnd(o: JSONObject): Long? {
        val end = o.optJSONObject("mute_config")?.str("end_time") ?: return null
        return runCatching { java.time.OffsetDateTime.parse(end).toInstant().toEpochMilli() }
            .recoverCatching { java.time.Instant.parse(end).toEpochMilli() }.getOrNull()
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
            emojis = o.optJSONArray("emojis").mapObjects { emoji(it, id) },
            stickers = o.optJSONArray("stickers").mapObjects { sticker(it, id) },
            threads = o.optJSONArray("threads").mapObjects { channel(it, id) },
            description = props.str("description") ?: o.str("description"),
            banner = props.str("banner") ?: o.str("banner"),
            memberCount = o.optInt("member_count", o.optInt("approximate_member_count")),
            boosts = props.optInt("premium_subscription_count", o.optInt("premium_subscription_count")),
            defaultNotifications = props.optInt("default_message_notifications", o.optInt("default_message_notifications")),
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
        durationSecs = if (o.has("duration_secs")) o.optDouble("duration_secs") else null,
        waveform = o.str("waveform"),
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
        videoUrl = o.optJSONObject("video")?.let { it.str("proxy_url") ?: it.str("url") },
        providerUrl = o.optJSONObject("provider")?.str("url"),
        fields = o.optJSONArray("fields").mapObjects { f -> f.optString("name") to f.optString("value") },
        footer = o.optJSONObject("footer")?.str("text"),
    )

    fun reaction(o: JSONObject): Reaction {
        val e = o.optJSONObject("emoji") ?: JSONObject()
        return Reaction(
            name = e.optString("name"),
            emojiId = e.str("id"),
            animated = e.optBoolean("animated"),
            count = o.optInt("count", 1),
            me = o.optBoolean("me"),
            burstCount = o.optJSONObject("count_details")?.optInt("burst") ?: 0,
            meBurst = o.optBoolean("me_burst"),
            burstColors = burstColors(o.optJSONArray("burst_colors")),
        )
    }

    /** "#RRGGBB" strings to colors, skipping bad ones. */
    fun burstColors(a: JSONArray?): List<Int> = (0 until (a?.length() ?: 0)).mapNotNull {
        a!!.optString(it).removePrefix("#").takeIf { s -> s.length == 6 }?.toIntOrNull(16)
    }

    fun poll(o: JSONObject): Poll {
        val results = o.optJSONObject("results")
        val counts = HashMap<Int, Pair<Int, Boolean>>()
        results?.optJSONArray("answer_counts").mapObjects { a -> counts[a.optInt("id")] = a.optInt("count") to a.optBoolean("me_voted") }
        return Poll(
            question = o.optJSONObject("question")?.str("text") ?: "Poll",
            answers = o.optJSONArray("answers").mapObjects { a ->
                val media = a.optJSONObject("poll_media") ?: JSONObject()
                val e = media.optJSONObject("emoji")
                val id = a.optInt("answer_id")
                PollAnswer(id, media.optString("text", ""), e?.str("name"), e?.str("id"), counts[id]?.first ?: 0, counts[id]?.second == true)
            },
            expiry = o.str("expiry"),
            multiselect = o.optBoolean("allow_multiselect"),
            finalized = results?.optBoolean("is_finalized") == true,
        )
    }

    fun message(o: JSONObject): Message {
        val ref = o.optJSONObject("referenced_message")
        val msgRef = o.optJSONObject("message_reference")
        // Reference type 1 is a forward, not a reply.
        val forwarded = msgRef?.optInt("type", 0) == 1
        val snapshot = o.optJSONArray("message_snapshots")?.optJSONObject(0)?.optJSONObject("message")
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
            referencedId = if (forwarded) null else msgRef?.str("message_id"),
            referenceDeleted = !forwarded && o.has("referenced_message") && o.isNull("referenced_message"),
            forward = snapshot?.let { s ->
                if (!s.has("channel_id")) s.put("channel_id", msgRef?.str("channel_id") ?: o.optString("channel_id"))
                if (!s.has("id")) s.put("id", msgRef?.str("message_id") ?: (o.optString("id") + "f"))
                message(s)
            },
            forwardChannelId = if (forwarded) msgRef?.str("channel_id") else null,
            forwardMessageId = if (forwarded) msgRef?.str("message_id") else null,
            poll = o.optJSONObject("poll")?.let { poll(it) },

            interactionUser = (o.optJSONObject("interaction_metadata") ?: o.optJSONObject("interaction"))
                ?.optJSONObject("user")?.let { u -> u.str("global_name") ?: u.str("username") },
            interactionName = o.optJSONObject("interaction")?.str("name")
                ?: o.optJSONObject("interaction_metadata")?.str("name"),
            applicationId = o.str("application_id") ?: o.str("webhook_id")
                ?: o.optJSONObject("author")?.takeIf { it.optBoolean("bot") }?.str("id"),

            components = o.optJSONArray("components").mapObjects { component(it) },
            raw = if (o.optJSONObject("author")?.optBoolean("bot") == true) o.toString().takeIf { it.length <= 60_000 } else null,

            type = o.optInt("type"),
            nonce = o.str("nonce"),
            stickers = o.optJSONArray("sticker_items").mapObjects { st ->
                StickerItem(st.optString("id"), st.optString("name"), st.optInt("format_type", 1))
            },
            flags = o.optInt("flags"),
            mentionEveryone = o.optBoolean("mention_everyone"),
            mentionRoles = strings(o.optJSONArray("mention_roles")),
            guildId = o.str("guild_id"),
            thread = o.optJSONObject("thread")?.let { channel(it, o.str("guild_id")) },
            pinned = o.optBoolean("pinned"),
            member = member(o.optJSONObject("member")),
        )
    }

    fun component(o: JSONObject): Component {
        val emoji = o.optJSONObject("emoji")
        val mediaUrl = { m: JSONObject? -> m?.let { it.str("proxy_url") ?: it.str("url") } }
        val media = when (o.optInt("type")) {
            11 -> listOfNotNull(mediaUrl(o.optJSONObject("media")))
            12 -> o.optJSONArray("items").mapObjects { mediaUrl(it.optJSONObject("media")) }
            13 -> listOfNotNull(mediaUrl(o.optJSONObject("file")))
            else -> emptyList()
        }
        return Component(
            type = o.optInt("type"),
            content = o.str("content"),
            label = o.str("label"),
            emoji = emoji?.str("name"),
            emojiId = emoji?.str("id"),
            style = o.optInt("style"),
            url = o.str("url"),
            disabled = o.optBoolean("disabled"),
            placeholder = o.str("placeholder") ?: o.optJSONArray("options")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optBoolean("default") }?.str("label")
            },
            accentColor = if (o.has("accent_color") && !o.isNull("accent_color")) o.optInt("accent_color") else null,
            spoiler = o.optBoolean("spoiler"),
            divider = o.optBoolean("divider", true),
            spacing = o.optInt("spacing", 1),
            description = o.str("description"),
            media = media,
            children = o.optJSONArray("components").mapObjects { component(it) },
            accessory = o.optJSONObject("accessory")?.let { component(it) },
            filename = o.optJSONObject("file")?.str("url")?.substringAfterLast('/')?.substringBefore('?'),
            customId = o.str("custom_id"),
            options = o.optJSONArray("options").mapObjects { op ->
                val e = op.optJSONObject("emoji")
                SelectOption(op.optString("label"), op.optString("value"), op.str("description"), e?.str("name"), e?.str("id"), op.optBoolean("default"))
            },
            minValues = o.optInt("min_values", 1),
            maxValues = o.optInt("max_values", 1),
            required = o.optBoolean("required", true),
            value = o.str("value"),
            minLength = o.optInt("min_length", 0),
            maxLength = o.optInt("max_length", 4000),
            inner = o.optJSONObject("component")?.let { component(it) },
        )
    }

    fun messages(a: JSONArray): List<Message> = a.mapObjects { message(it) }

    /** A form from INTERACTION_MODAL_CREATE. */
    fun modal(d: JSONObject, guildId: String?): BotModal {
        val fields = ArrayList<ModalField>()
        val notes = ArrayList<String>()
        fun field(x: Component, label: String?, description: String?, inLabel: Boolean) {
            val id = x.customId ?: return
            if (x.type != 4 && x.type != 3) return
            fields += ModalField(
                customId = id, type = x.type, label = label ?: x.label ?: "", description = description,
                style = x.style, required = x.required, value = x.value, placeholder = x.placeholder,
                minLength = x.minLength, maxLength = x.maxLength, options = x.options,
                minValues = x.minValues, maxValues = x.maxValues, inLabel = inLabel,
            )
        }
        for (top in d.optJSONArray("components").mapObjects { component(it) }) {
            when (top.type) {
                1 -> top.children.forEach { field(it, null, null, false) }
                18 -> top.inner?.let { field(it, top.label, top.description, true) }
                10 -> top.content?.let { notes += it }
            }
        }
        return BotModal(
            id = d.optString("id"),
            applicationId = d.optJSONObject("application")?.str("id") ?: d.optString("application_id"),
            channelId = d.optString("channel_id"),
            guildId = guildId,
            title = d.optString("title"),
            customId = d.optString("custom_id"),
            fields = fields,
            notes = notes,
        )
    }

    private fun commandOption(o: JSONObject): CommandOption = CommandOption(
        type = o.optInt("type"),
        name = o.optString("name"),
        description = o.optString("description"),
        required = o.optBoolean("required"),
        choices = o.optJSONArray("choices").mapObjects { ch -> ch.optString("name") to ch.opt("value").toString() },
        options = o.optJSONArray("options").mapObjects { commandOption(it) },
        autocomplete = o.optBoolean("autocomplete"),
    )

    /** Chat commands from an application-command-index. */
    fun commands(o: JSONObject): List<SlashCommand> {
        val apps = o.optJSONArray("applications").mapObjects { a -> a.optString("id") to a.optString("name") }.toMap()
        return o.optJSONArray("application_commands").mapObjects { c ->
            if (c.optInt("type", 1) != 1) return@mapObjects null
            val app = c.optString("application_id")
            SlashCommand(
                id = c.optString("id"), appId = app, version = c.optString("version"), name = c.optString("name"),
                description = c.optString("description"), options = c.optJSONArray("options").mapObjects { commandOption(it) },
                appName = apps[app], raw = c,
            )
        }
    }
}
