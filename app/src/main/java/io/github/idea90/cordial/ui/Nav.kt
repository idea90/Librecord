package io.github.idea90.cordial.ui

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.UriHandler
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient

/**
 * Where you are in the app. The stack holds routes such as "chat/123", "mentions" or
 * "settings"; an empty stack is the server and channel lists.
 */
class Nav(private val c: DiscordClient, val stack: SnapshotStateList<String>, private val external: UriHandler) {
    /** The server shown in the lists, or "@me" for direct messages. */
    var place by mutableStateOf("@me")
    /** The server last shown, so the Servers tab opens where you left it. */
    var lastGuild by mutableStateOf<String?>(null)
    /** The channel last opened in each server, highlighted in its list. */
    val lastChannel = mutableStateMapOf<String, String>()
    /** A profile sheet: user id and the server it was opened from. */
    var profile by mutableStateOf<Pair<String, String?>?>(null)
    /** A server info sheet. */
    var serverInfo by mutableStateOf<String?>(null)
    /** An invite being looked at, by its code. */
    var invite by mutableStateOf<String?>(null)

    val top: String? get() = stack.lastOrNull()

    /** Two panes are showing: a new chat takes the place of the open one. */
    var replaceChats = false

    fun push(route: String) {
        if (top == route) return
        if (replaceChats && route.startsWith("chat/") && top?.startsWith("chat/") == true) stack[stack.size - 1] = route
        else stack.add(route)
    }

    fun back(): Boolean {
        if (stack.isEmpty()) return false
        stack.removeAt(stack.size - 1)
        return true
    }

    fun home() = stack.clear()

    /** Opens a channel the right way for its kind. */
    fun openChannel(id: String) {
        val ch = c.channel(id)
        if (ch == null) {
            c.fetchChannel(id) { found -> if (found != null) openChannel(found.id) else c.notice = "You can't open that channel." }
            return
        }
        ch.guildId?.let { place = it; c.prefs.touchServer(it) }
        ch.guildId?.let { gid -> if (!ch.isForum && ch.type != ChannelType.VOICE && ch.type != ChannelType.STAGE) lastChannel[gid] = ch.parentId?.takeIf { ch.isThread } ?: ch.id }
        when {
            ch.isForum -> push("forum/$id")
            ch.type == ChannelType.VOICE || ch.type == ChannelType.STAGE ->
                c.notice = "Voice calls aren't in Librecord yet. You can see who's in the channel from the list."
            ch.type == ChannelType.CATEGORY -> Unit
            else -> push("chat/$id")
        }
    }

    /** Opens a channel at one message and lights it up. */
    fun openMessage(channelId: String, messageId: String) {
        val go = {
            c.jumpTo(channelId, messageId)
            if (top != "chat/$channelId") {
                c.channel(channelId)?.guildId?.let { place = it }
                push("chat/$channelId")
            }
        }
        if (c.channel(channelId) == null) c.fetchChannel(channelId) { if (it != null) go() else c.notice = "You can't open that message." }
        else go()
    }

    fun openProfile(userId: String, guildId: String?) { profile = userId to guildId }

    /** Discord message and channel links open inside the app; everything else opens in the browser. */
    fun openUrl(url: String, fromOutside: Boolean = false) {
        inviteCode(url)?.let { invite = it; return }
        val u = runCatching { Uri.parse(url) }.getOrNull()
        val host = u?.host?.lowercase().orEmpty()
        val discord = host == "discord.com" || host.endsWith(".discord.com") || host == "discordapp.com" || host.endsWith(".discordapp.com")
        val seg = u?.pathSegments.orEmpty()
        if (discord && seg.size >= 3 && seg[0] == "channels") {
            val guild = seg[1]
            val channel = seg[2]
            val message = seg.getOrNull(3)
            if (guild != "@me") place = guild
            if (message != null) openMessage(channel, message) else openChannel(channel)
            return
        }
        // A link handed to us by another app would only come straight back here.
        if (fromOutside) { c.notice = "Librecord can't open that link."; return }
        runCatching { external.openUri(url) }.onFailure { c.notice = "No app can open that link." }
    }

    /** The UriHandler given to the screens, so tapped links go through [openUrl]. */
    val uriHandler = object : UriHandler {
        override fun openUri(uri: String) = openUrl(uri)
    }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("No navigation") }

/** A link to a message that Discord understands. */
fun messageLink(guildId: String?, channelId: String, messageId: String) =
    "https://discord.com/channels/${guildId ?: "@me"}/$channelId/$messageId"
