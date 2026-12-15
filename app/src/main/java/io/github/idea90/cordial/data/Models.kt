package io.github.idea90.cordial.data

/** Plain data classes for what the app shows. Built from Discord's JSON in Parse.kt. */

data class User(
    val id: String,
    val username: String,
    val globalName: String?,
    val avatar: String?,
    val discriminator: String = "0",
    val bot: Boolean = false,
) {
    val displayName: String get() = globalName?.takeIf { it.isNotBlank() } ?: username
}

data class Role(
    val id: String,
    val name: String,
    val permissions: Long,
    val position: Int,
    val color: Int,
)

data class Overwrite(
    val id: String,
    /** 0 = role, 1 = member */
    val type: Int,
    val allow: Long,
    val deny: Long,
)

object ChannelType {
    const val TEXT = 0
    const val DM = 1
    const val VOICE = 2
    const val GROUP_DM = 3
    const val CATEGORY = 4
    const val ANNOUNCEMENT = 5
    const val ANNOUNCEMENT_THREAD = 10
    const val PUBLIC_THREAD = 11
    const val PRIVATE_THREAD = 12
    const val STAGE = 13
    const val FORUM = 15
}

data class Channel(
    val id: String,
    val guildId: String?,
    val type: Int,
    val name: String,
    val position: Int = 0,
    val parentId: String? = null,
    val lastMessageId: String? = null,
    val topic: String? = null,
    val recipients: List<User> = emptyList(),
    val overwrites: List<Overwrite> = emptyList(),
    val icon: String? = null,
) {
    val isDm: Boolean get() = type == ChannelType.DM || type == ChannelType.GROUP_DM

    /** Channels you can open and chat in. */
    val isChattable: Boolean
        get() = type == ChannelType.TEXT || type == ChannelType.ANNOUNCEMENT ||
            type == ChannelType.VOICE || type == ChannelType.STAGE || isDm

    /** What to show as the channel's name, also for DMs that have none. */
    val title: String
        get() = when {
            name.isNotBlank() -> name
            recipients.isNotEmpty() -> recipients.joinToString(", ") { it.displayName }
            else -> "Unnamed"
        }
}

data class Guild(
    val id: String,
    val name: String,
    val icon: String?,
    val ownerId: String?,
    val roles: List<Role>,
    val channels: List<Channel>,
    /** Role ids of the signed-in user in this server, null when unknown. */
    val myRoles: List<String>?,
)

data class Attachment(
    val id: String,
    val filename: String,
    val url: String,
    val proxyUrl: String?,
    val size: Long,
    val contentType: String?,
    val width: Int?,
    val height: Int?,
) {
    val isImage: Boolean
        get() = contentType?.startsWith("image/") == true ||
            (width != null && filename.substringAfterLast('.', "").lowercase() in
                setOf("png", "jpg", "jpeg", "gif", "webp"))
}

data class Embed(
    val title: String?,
    val description: String?,
    val url: String?,
    val color: Int?,
    val authorName: String?,
    val providerName: String?,
    val imageUrl: String?,
    val thumbnailUrl: String?,
    val type: String?,
)

data class Reaction(
    val name: String,
    val emojiId: String?,
    val animated: Boolean,
    val count: Int,
    val me: Boolean,
) {
    /** Key Discord uses in reaction URLs: the emoji itself, or name:id for custom ones. */
    val apiKey: String get() = if (emojiId != null) "$name:$emojiId" else name
}

data class Message(
    val id: String,
    val channelId: String,
    val author: User,
    val content: String,
    val timestamp: String,
    val editedTimestamp: String? = null,
    val attachments: List<Attachment> = emptyList(),
    val embeds: List<Embed> = emptyList(),
    val reactions: List<Reaction> = emptyList(),
    val mentions: List<User> = emptyList(),
    val referenced: Message? = null,
    val referencedId: String? = null,
    val type: Int = 0,
    val nonce: String? = null,
    /** True while a message you sent is still on its way. */
    val pending: Boolean = false,
    /** True when sending it failed. */
    val failed: Boolean = false,
)

/** Discord ids are numbers in strings; compare them by value. */
fun idCompare(a: String?, b: String?): Int {
    val x = a?.toLongOrNull() ?: 0L
    val y = b?.toLongOrNull() ?: 0L
    return x.compareTo(y)
}

/** Discord's epoch is the start of 2015. A message id holds its send time. */
fun idToMillis(id: String): Long = ((id.toLongOrNull() ?: 0L) ushr 22) + 1420070400000L

fun newNonce(): String = ((System.currentTimeMillis() - 1420070400000L) shl 22).toString()
