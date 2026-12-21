package io.github.idea90.cordial.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.net.HttpException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Links waiting to be opened, such as an invite tapped in another app. */
object LinkInbox {
    var pending by mutableStateOf<String?>(null)
}

private val inviteRegex = Regex(
    """(?:https?://)?(?:www\.)?(?:discord\.gg|(?:(?:ptb|canary)\.)?discord(?:app)?\.com/invite)/([A-Za-z0-9-]{2,32})""",
    RegexOption.IGNORE_CASE,
)

/** The invite code in a link such as discord.gg/abc or discord.com/invite/abc, if it is one. */
fun inviteCode(url: String): String? {
    val u = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
    val host = u.host?.lowercase()?.removePrefix("www.") ?: return null
    val seg = u.pathSegments.orEmpty()
    val code = when {
        host == "discord.gg" -> seg.firstOrNull()
        (host.endsWith("discord.com") || host.endsWith("discordapp.com")) && seg.firstOrNull() == "invite" -> seg.getOrNull(1)
        else -> null
    }
    return code?.takeIf { it.matches(Regex("[A-Za-z0-9-]{2,32}")) }
}

/** Invite codes in a message's text, each once. */
fun inviteCodes(text: String): List<String> =
    if ("discord" !in text) emptyList() else inviteRegex.findAll(text).map { it.groupValues[1] }.distinct().take(3).toList()

/** What an invite leads to, fetched once per code. */
private object InviteCache {
    val previews = mutableStateMapOf<String, Preview?>()
    val asked = HashSet<String>()
}

private data class Preview(
    val code: String,
    val guildId: String?,
    val name: String,
    val icon: String?,
    val description: String?,
    val online: Int,
    val members: Int,
    val channel: String?,
    val inviter: String?,
    val isGroup: Boolean,
)

private fun parsePreview(code: String, o: JSONObject): Preview {
    val g = o.optJSONObject("guild")
    val ch = o.optJSONObject("channel")
    val gid = g?.optString("id")?.takeIf { it.isNotBlank() }
    val iconHash = g?.optString("icon")?.takeIf { it.isNotBlank() && it != "null" }
    val icon = if (gid != null && iconHash != null) {
        "https://cdn.discordapp.com/icons/$gid/$iconHash.png?size=128"
    } else ch?.optString("icon")?.takeIf { it.isNotBlank() && it != "null" }?.let {
        "https://cdn.discordapp.com/channel-icons/${ch.optString("id")}/$it.png?size=128"
    }
    val inviter = o.optJSONObject("inviter")?.let { it.optString("global_name").takeIf { n -> n.isNotBlank() && n != "null" } ?: it.optString("username") }
    return Preview(
        code = code,
        guildId = gid,
        name = g?.optString("name") ?: ch?.optString("name")?.takeIf { it.isNotBlank() && it != "null" } ?: "A group chat",
        icon = icon,
        description = g?.optString("description")?.takeIf { it.isNotBlank() && it != "null" },
        online = o.optInt("approximate_presence_count"),
        members = o.optInt("approximate_member_count"),
        channel = ch?.optString("name")?.takeIf { gid != null && it.isNotBlank() && it != "null" },
        inviter = inviter,
        isGroup = gid == null,
    )
}

private suspend fun loadPreview(c: DiscordClient, code: String) {
    if (!InviteCache.asked.add(code)) return
    InviteCache.previews[code] = runCatching { parsePreview(code, c.api { it.invite(code) }) }.getOrNull()
}

private fun counts(p: Preview): String = listOfNotNull(
    p.online.takeIf { it > 0 }?.let { "%,d online".format(it) },
    p.members.takeIf { it > 0 }?.let { "%,d members".format(it) },
).joinToString(" · ")

/** An invite in a message, shown as a small card with a Join button, like Discord does. */
@Composable
fun InviteCard(c: DiscordClient, code: String) {
    val nav = LocalNav.current
    LaunchedEffect(code) { loadPreview(c, code) }
    val p = InviteCache.previews[code]
    val loaded = code in InviteCache.previews
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.padding(top = 6.dp).widthIn(max = 420.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                if (p?.isGroup == true) "You've been invited to a group chat" else "You've been invited to a server",
                style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    !loaded -> {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
                        Text("Loading invite…", color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
                    }
                    p == null -> {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainerHighest))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text("Invalid invite", fontWeight = FontWeight.SemiBold)
                            Text("It may have expired.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                    else -> {
                        IconOrInitials(p.icon, p.name, 48.dp, RoundedCornerShape(14.dp))
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = counts(p)
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
                        }
                        val joined = p.guildId != null && c.guild(p.guildId) != null
                        FilledTonalButton(onClick = { if (joined) openGuild(nav, p.guildId!!) else nav.invite = code }) {
                            Text(if (joined) "Open" else "Join")
                        }
                    }
                }
            }
        }
    }
}

private fun openGuild(nav: Nav, guildId: String) {
    nav.place = guildId
    nav.lastGuild = guildId
    nav.push("server/$guildId")
}

/** What a failed join means, in plain words. */
private fun joinError(e: Throwable): String {
    val h = e as? HttpException
    val code = runCatching { JSONObject(h?.body ?: "").optInt("code") }.getOrDefault(0)
    return when {
        code == 30001 -> "You're in 100 servers, Discord's limit. Leave one to join another."
        code == 40007 -> "You're banned from this server."
        code == 10006 || h?.code == 404 -> "This invite is invalid or has expired."
        h?.discordMessage != null -> h.discordMessage!!
        else -> "Couldn't join. Check your connection and try again."
    }
}

private data class CaptchaAsk(val siteKey: String, val rqdata: String?, val rqtoken: String?)

private fun captchaIn(e: Throwable): CaptchaAsk? {
    val h = e as? HttpException ?: return null
    val o = runCatching { JSONObject(h.body) }.getOrNull() ?: return null
    val key = o.optString("captcha_sitekey").takeIf { it.isNotBlank() } ?: return null
    if (o.optString("captcha_service", "hcaptcha") != "hcaptcha") return null
    return CaptchaAsk(key, o.optString("captcha_rqdata").ifBlank { null }, o.optString("captcha_rqtoken").ifBlank { null })
}

/** Shows where an invite leads and joins it. */
@Composable
fun InviteSheet(c: DiscordClient, code: String, onClose: () -> Unit) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(code) {
        // A fresh look, so counts are current and a just-expired invite says so.
        InviteCache.asked.remove(code)
        loadPreview(c, code)
    }
    val p = InviteCache.previews[code]
    val loaded = code in InviteCache.previews
    var joining by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var captcha by remember { mutableStateOf<CaptchaAsk?>(null) }
    val scheme = MaterialTheme.colorScheme

    fun join(key: String? = null, rqtoken: String? = null) {
        joining = true
        error = null
        scope.launch {
            try {
                val res = c.api { it.joinInvite(code, key, rqtoken) }
                val gid = res.optJSONObject("guild")?.optString("id")?.takeIf { it.isNotBlank() } ?: p?.guildId
                val channelId = res.optJSONObject("channel")?.optString("id")
                // The server arrives over the live connection a moment later.
                if (gid != null) {
                    var waited = 0
                    while (c.guild(gid) == null && waited < 10_000) { delay(250); waited += 250 }
                    onClose()
                    if (c.guild(gid) != null) openGuild(nav, gid) else c.notice = "Joined. The server will show up in a moment."
                    if (res.optBoolean("show_verification_form")) {
                        c.notice = "This server asks you to accept its rules before you can talk. Librecord can't show them yet."
                    }
                } else {
                    onClose()
                    if (channelId != null) nav.openChannel(channelId)
                }
            } catch (e: Exception) {
                val ask = captchaIn(e)
                if (ask != null && key == null) captcha = ask
                else error = joinError(e)
            } finally {
                joining = false
            }
        }
    }

    AppSheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                !loaded -> Box(Modifier.height(180.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                p == null -> {
                    Spacer(Modifier.height(16.dp))
                    Text("Invalid invite", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("This invite may have expired, or you may not have permission to join.", textAlign = TextAlign.Center, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = onClose) { Text("Close") }
                }
                else -> {
                    if (p.inviter != null) Text("${p.inviter} invited you to join", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    IconOrInitials(p.icon, p.name, 80.dp, Shapes2.Cookie)
                    Spacer(Modifier.height(12.dp))
                    Text(p.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    val sub = counts(p)
                    if (sub.isNotEmpty()) {
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (p.online > 0) Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF23A55A)))
                            Text(sub, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                    p.description?.let {
                        Text(it, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp), maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    p.channel?.let { Text("Opens in #$it", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp)) }
                    error?.let { Text(it, color = scheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)) }
                    Spacer(Modifier.height(20.dp))
                    val joined = p.guildId != null && c.guild(p.guildId) != null
                    Button(
                        onClick = { if (joined) { onClose(); openGuild(nav, p.guildId!!) } else join() },
                        enabled = !joining,
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(28.dp),
                    ) {
                        if (joining) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = scheme.onPrimary)
                        else Text(if (joined) "Open server" else if (p.isGroup) "Join group" else "Join server", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = onClose, modifier = Modifier.padding(top = 4.dp)) { Text("Not now") }
                }
            }
        }
    }

    captcha?.let { ask ->
        CaptchaDialog(
            siteKey = ask.siteKey,
            rqdata = ask.rqdata,
            userAgent = c.userAgent,
            onSolved = { key -> captcha = null; join(key, ask.rqtoken) },
            onCancel = { captcha = null; error = "Joining needs the captcha solved." },
        )
    }
}

/** Asks for an invite link or code, then shows where it leads. */
@Composable
fun JoinServerDialog(onClose: () -> Unit, onCreate: (() -> Unit)? = null, onCode: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val code = inviteCode(text) ?: text.trim().takeIf { it.matches(Regex("[A-Za-z0-9-]{2,32}")) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Join a server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Paste an invite link or code.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    placeholder = { Text("discord.gg/hTKzmak") },
                )
                if (onCreate != null) TextButton(onClick = onCreate) { Text("Or create your own server") }
            }
        },
        confirmButton = { TextButton(onClick = { code?.let(onCode) }, enabled = code != null) { Text("Next") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** Confirms leaving a server, then leaves it. */
@Composable
fun LeaveServerDialog(c: DiscordClient, guildId: String, onClose: () -> Unit, onLeft: () -> Unit) {
    val g = c.guild(guildId) ?: return
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val owner = g.ownerId != null && g.ownerId == c.me?.id
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (owner) "You own this server" else "Leave ${g.name}?") },
        text = {
            Text(
                if (owner) "Owners can't leave. Give the server to someone else or delete it on Discord first."
                else "You won't be able to rejoin unless you're invited again."
            )
        },
        confirmButton = {
            if (!owner) TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        c.api { it.leaveGuild(guildId) }
                        c.notice = "You left ${g.name}."
                        onLeft()
                    } catch (e: Exception) {
                        c.notice = (e as? HttpException)?.discordMessage ?: "Couldn't leave the server."
                    } finally {
                        busy = false
                        onClose()
                    }
                }
            }) { Text("Leave server", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(if (owner) "OK" else "Cancel") } },
    )
}
