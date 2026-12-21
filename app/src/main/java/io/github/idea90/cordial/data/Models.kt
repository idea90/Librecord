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
    /** Shown apart in the member list. */
    val hoist: Boolean = false,
    val mentionable: Boolean = false,
    /** Run by a bot or integration; can't be given out by hand. */
    val managed: Boolean = false,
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
    val nsfw: Boolean = false,
    /** Threads: who started it, whether it's archived, and the forum tags on it. */
    val ownerId: String? = null,
    val archived: Boolean = false,
    val appliedTags: List<String> = emptyList(),
    val messageCount: Int = 0,
    /** Forums: the tags people can put on posts. */
    val availableTags: List<ForumTag> = emptyList(),
    /** A DM from someone you don't know, waiting for you to accept it; [spam] when Discord thinks it's spam. */
    val messageRequest: Boolean = false,
    val spam: Boolean = false,
    /** Slowmode: seconds between messages, 0 when off. */
    val slowmode: Int = 0,
) {
    val isDm: Boolean get() = type == ChannelType.DM || type == ChannelType.GROUP_DM

    val isThread: Boolean
        get() = type == ChannelType.PUBLIC_THREAD || type == ChannelType.PRIVATE_THREAD ||
            type == ChannelType.ANNOUNCEMENT_THREAD

    val isForum: Boolean get() = type == ChannelType.FORUM || type == 16

    /** Channels you can open and chat in. */
    val isChattable: Boolean
        get() = type == ChannelType.TEXT || type == ChannelType.ANNOUNCEMENT ||
            type == ChannelType.VOICE || type == ChannelType.STAGE || isDm || isThread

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
    val emojis: List<GuildEmoji> = emptyList(),
    val stickers: List<Sticker> = emptyList(),
    /** Active threads you can see. */
    val threads: List<Channel> = emptyList(),
    val description: String? = null,
    val banner: String? = null,
    val memberCount: Int = 0,
    val boosts: Int = 0,
    val defaultNotifications: Int = 0,
)

data class ForumTag(val id: String, val name: String, val emojiName: String?, val emojiId: String?)

data class GuildEmoji(val id: String, val name: String, val animated: Boolean, val guildId: String) {
    /** How the emoji is written in a message. */
    val code: String get() = if (animated) "<a:$name:$id>" else "<:$name:$id>"
}

data class Sticker(val id: String, val name: String, val formatType: Int, val guildId: String?) {
    /** 3 is Lottie, which this app can't draw. */
    val drawable: Boolean get() = formatType != 3
}

/** A sticker as it appears on a message. */
data class StickerItem(val id: String, val name: String, val formatType: Int)

data class Relationship(
    val id: String,
    /** 1 friend, 2 blocked, 3 incoming request, 4 outgoing request */
    val type: Int,
    val user: User,
    val nickname: String? = null,
)

/** Someone's nickname and roles in one server. */
data class MemberInfo(val nick: String?, val roles: List<String>, val avatar: String? = null)

/** Notification settings for a server (guildId null = direct messages). */
data class GuildSettings(
    val guildId: String?,
    val muted: Boolean = false,
    /** 0 all messages, 1 only mentions, 2 nothing, 3 server default */
    val level: Int = 3,
    val suppressEveryone: Boolean = false,
    val channels: Map<String, ChannelSettings> = emptyMap(),
    val suppressRoles: Boolean = false,
    /** When a timed mute ends, in epoch milliseconds; null for "until I turn it back on". */
    val muteEnd: Long? = null,
    /** 1 shl 14: only the channels you picked show (Browse channels); 1 shl 13: all channels show. */
    val flags: Int = 0,
) {
    val optInOnly: Boolean get() = flags and (1 shl 14) != 0

    val mutedNow: Boolean get() = muted && (muteEnd == null || muteEnd > System.currentTimeMillis())
}

data class ChannelSettings(val muted: Boolean = false, val level: Int = 3, val muteEnd: Long? = null, val flags: Int = 0) {
    /** Picked in Browse channels. */
    val optedIn: Boolean get() = flags and (1 shl 12) != 0

    val mutedNow: Boolean get() = muted && (muteEnd == null || muteEnd > System.currentTimeMillis())
}

data class VoiceState(val userId: String, val channelId: String, val selfMute: Boolean, val selfDeaf: Boolean)

data class Attachment(
    val id: String,
    val filename: String,
    val url: String,
    val proxyUrl: String?,
    val size: Long,
    val contentType: String?,
    val width: Int?,
    val height: Int?,
    val durationSecs: Double? = null,
    val waveform: String? = null,
) {
    val isVideo: Boolean get() = contentType?.startsWith("video/") == true
    val isAudio: Boolean get() = contentType?.startsWith("audio/") == true || durationSecs != null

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
    val videoUrl: String? = null,
    val providerUrl: String? = null,
    val fields: List<Pair<String, String>> = emptyList(),
    val footer: String? = null,
) {
    /** A YouTube video id when the embed is a YouTube video. */
    val youtubeId: String?
        get() {
            val u = url ?: return null
            Regex("""(?:youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|embed/)|youtu\.be/)([A-Za-z0-9_-]{6,})""").find(u)?.let { return it.groupValues[1] }
            return null
        }
}

data class Reaction(
    val name: String,
    val emojiId: String?,
    val animated: Boolean,
    /** Everyone who reacted with it, super reactions included. */
    val count: Int,
    val me: Boolean,
    /** Super reactions: how many, whether one is yours, and the colors they glow in (0xRRGGBB). */
    val burstCount: Int = 0,
    val meBurst: Boolean = false,
    val burstColors: List<Int> = emptyList(),
) {
    /** Plain reactions only. */
    val normalCount: Int get() = (count - burstCount).coerceAtLeast(0)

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
    /** True only when Discord said the replied-to message is gone (it sends null rather than leaving it out). */
    val referenceDeleted: Boolean = false,
    /** For a bot's reply to a slash command: who ran it and the command's name. */
    val interactionUser: String? = null,
    val interactionName: String? = null,
    /** The app behind a bot's message, which its buttons and menus talk to. */
    val applicationId: String? = null,
    /** The message as Discord sent it, kept for bot messages so it can be copied when it doesn't show right. */
    val raw: String? = null,

    /** A forwarded message: the copy Discord keeps of the original, and where it came from. */
    val forward: Message? = null,
    val forwardChannelId: String? = null,
    val forwardMessageId: String? = null,
    val poll: Poll? = null,

    /** Message components: Components V2 layouts, buttons and menus. */
    val components: List<Component> = emptyList(),
    val type: Int = 0,
    val nonce: String? = null,
    val stickers: List<StickerItem> = emptyList(),
    val flags: Int = 0,
    val mentionEveryone: Boolean = false,
    val mentionRoles: List<String> = emptyList(),
    val guildId: String? = null,
    /** The thread started from this message, if any. */
    val thread: Channel? = null,
    val pinned: Boolean = false,
    /** The author's nickname and roles in the server, when Discord sent them. */
    val member: MemberInfo? = null,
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


/** A message component. Unknown types keep their children so nothing nested is lost. */
data class Component(
    val type: Int,
    val content: String? = null,
    val label: String? = null,
    val emoji: String? = null,
    val emojiId: String? = null,
    val style: Int = 0,
    val url: String? = null,
    val disabled: Boolean = false,
    val placeholder: String? = null,
    val accentColor: Int? = null,
    val spoiler: Boolean = false,
    val divider: Boolean = true,
    val spacing: Int = 1,
    val description: String? = null,
    val media: List<String> = emptyList(),
    val children: List<Component> = emptyList(),
    val accessory: Component? = null,
    val filename: String? = null,
    /** What the bot calls this button or menu when it's used. */
    val customId: String? = null,
    val options: List<SelectOption> = emptyList(),
    val minValues: Int = 1,
    val maxValues: Int = 1,
    /** Text inputs in a bot's form: 1 one line, 2 a paragraph. */
    val required: Boolean = true,
    val value: String? = null,
    val minLength: Int = 0,
    val maxLength: Int = 4000,
    /** A Label component's input, in newer forms. */
    val inner: Component? = null,
)

/** A form a bot opened. Only text fields and string menus are filled in here. */
data class BotModal(
    val id: String,
    val applicationId: String,
    val channelId: String,
    val guildId: String?,
    val title: String,
    val customId: String,
    val fields: List<ModalField>,
    /** Parts of the form shown as text, such as a Text Display. */
    val notes: List<String> = emptyList(),
)

data class ModalField(
    val customId: String,
    /** 4 text input, 3 string menu. */
    val type: Int,
    val label: String,
    val description: String?,
    /** For text: 1 one line, 2 a paragraph. */
    val style: Int,
    val required: Boolean,
    val value: String?,
    val placeholder: String?,
    val minLength: Int,
    val maxLength: Int,
    val options: List<SelectOption> = emptyList(),
    val minValues: Int = 1,
    val maxValues: Int = 1,
    /** Newer forms wrap each field in a Label; the answer has to match. */
    val inLabel: Boolean,
)

data class SlashCommand(
    val id: String,
    val appId: String,
    val version: String,
    val name: String,
    val description: String,
    val options: List<CommandOption>,
    val appName: String?,
    /** The command as Discord sent it; it goes back with every use. */
    val raw: org.json.JSONObject,
)

data class CommandOption(
    /** 1 subcommand, 2 group, 3 text, 4 whole number, 5 yes/no, 6 user, 7 channel, 8 role, 9 user or role, 10 number, 11 file. */
    val type: Int,
    val name: String,
    val description: String,
    val required: Boolean,
    /** Name shown, value sent. */
    val choices: List<Pair<String, String>>,
    val options: List<CommandOption>,
    val autocomplete: Boolean,
)

/** One runnable thing in the slash list: a command, or one of its subcommands. */
data class CommandEntry(val command: SlashCommand, val path: List<String>, val description: String, val options: List<CommandOption>) {
    val label: String get() = "/" + path.joinToString(" ")
}

fun SlashCommand.entries(): List<CommandEntry> {
    val subs = options.filter { it.type == 1 || it.type == 2 }
    if (subs.isEmpty()) return listOf(CommandEntry(this, listOf(name), description, options))
    return subs.flatMap { s ->
        if (s.type == 1) listOf(CommandEntry(this, listOf(name, s.name), s.description, s.options))
        else s.options.filter { it.type == 1 }.map { CommandEntry(this, listOf(name, s.name, it.name), it.description, it.options) }
    }
}

data class SelectOption(
    val label: String,
    val value: String,
    val description: String? = null,
    val emoji: String? = null,
    val emojiId: String? = null,
    val default: Boolean = false,
)

data class PollAnswer(val id: Int, val text: String, val emoji: String?, val emojiId: String?, val count: Int, val meVoted: Boolean)

data class Poll(
    val question: String,
    val answers: List<PollAnswer>,
    val expiry: String?,
    val multiselect: Boolean,
    /** True once Discord has counted every vote. */
    val finalized: Boolean,
)

/** What someone is doing: playing, listening, watching... from their presence. */
data class Activity(
    /** 0 playing, 1 streaming, 2 listening, 3 watching, 5 competing. */
    val type: Int,
    val name: String,
    val details: String?,
    val state: String?,
    val start: Long?,
    val end: Long?,
    val image: String?,
    val imageText: String?,
    val url: String?,
)
