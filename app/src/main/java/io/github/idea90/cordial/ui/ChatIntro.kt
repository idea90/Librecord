package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.data.User

/** The top of a conversation once there's nothing older: who it's with, or what the channel is for. */
@Composable
fun ChatIntro(c: DiscordClient, channel: Channel?, title: String) {
    val dmWith = channel?.takeIf { it.type == ChannelType.DM }?.recipients?.firstOrNull()
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 16.dp)) {
        when {
            dmWith != null -> DmIntro(c, dmWith)
            channel?.type == ChannelType.GROUP_DM -> GroupIntro(c, channel, title)
            else -> ChannelIntro(channel, title)
        }
    }
}

@Composable
private fun DmIntro(c: DiscordClient, user: User) {
    val nav = LocalNav.current
    val scheme = MaterialTheme.colorScheme
    var mutual by remember(user.id) { mutableStateOf<List<Guild>?>(null) }
    LaunchedEffect(user.id) {
        mutual = runCatching {
            val o = c.api { it.profile(user.id, null) }
            val ids = (0 until (o.optJSONArray("mutual_guilds")?.length() ?: 0)).map { o.getJSONArray("mutual_guilds").getJSONObject(it).optString("id") }
            ids.mapNotNull { c.guild(it) }
        }.getOrNull()
    }
    val rel = c.relationships.firstOrNull { it.id == user.id }
    var confirm by remember { mutableStateOf<String?>(null) }

    Box(Modifier.clickable { nav.openProfile(user.id, null) }) {
        AvatarWithStatus(user, c.presence[user.id] ?: "offline", 88.dp)
    }
    Text(
        user.displayName,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 14.dp),
    )
    Text(user.username, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
    c.customStatus[user.id]?.takeIf { it.isNotBlank() }?.let {
        Text(
            it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
        )
    }
    Text(
        "This is the start of your messages with ${user.displayName}.",
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(top = 12.dp),
    )

    mutual?.takeIf { it.isNotEmpty() }?.let { gs ->
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                gs.take(3).forEachIndexed { i, g ->
                    IconOrInitials(
                        Cdn.guildIcon(g, 64, still = true), g.name, 26.dp, RoundedCornerShape(8.dp),
                        Modifier.offset(x = (i * 16).dp).clip(RoundedCornerShape(8.dp)).background(scheme.surface).padding(2.dp),
                    )
                }
            }
            Text(
                if (gs.size == 1) "1 server in common · ${gs[0].name}" else "${gs.size} servers in common",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = (8 + 16 * (minOf(gs.size, 3) - 1)).dp),
            )
        }
    }

    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (rel?.type) {
            1 -> IntroButton("Remove friend", Icons2.Person) { confirm = "remove" }
            2 -> IntroButton("Unblock", Icons2.Shield) { c.relationship(user.id, "remove") }
            3 -> IntroButton("Accept request", Icons2.PersonAdd, primary = true) { c.relationship(user.id, "accept") }
            4 -> IntroButton("Cancel request", Icons2.PersonAdd) { c.relationship(user.id, "remove") }
            else -> if (!user.bot) IntroButton("Add friend", Icons2.PersonAdd, primary = true) { c.relationship(user.id, "add") }
        }
        if (rel?.type != 2) IntroButton("Block", Icons2.Shield) { confirm = "block" }
    }

    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "block") "Block ${user.displayName}?" else "Remove ${user.displayName}?") },
            text = {
                Text(
                    if (what == "block") "You won't see their messages, and they won't be able to message you."
                    else "They'll be taken off your friends list."
                )
            },
            confirmButton = {
                TextButton(onClick = { c.relationship(user.id, what); confirm = null }) {
                    Text(if (what == "block") "Block" else "Remove", color = Dnd)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun GroupIntro(c: DiscordClient, channel: Channel, title: String) {
    val scheme = MaterialTheme.colorScheme
    Box {
        channel.recipients.take(4).forEachIndexed { i, u ->
            Avatar(u, 52.dp, Modifier.offset(x = (i * 34).dp).clip(CircleShape).background(scheme.surface).padding(3.dp))
        }
    }
    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
    val names = (listOfNotNull(c.me) + channel.recipients).map { if (it.id == c.me?.id) "you" else it.displayName }
    Text(
        "This is the start of the group with ${names.joinToString(", ")}.",
        style = MaterialTheme.typography.bodyLarge,
        color = scheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun ChannelIntro(channel: Channel?, title: String) {
    val scheme = MaterialTheme.colorScheme
    val thread = channel?.isThread == true
    Box(
        Modifier.size(64.dp).clip(CircleShape).background(scheme.primary.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) { Icon(if (thread) Icons2.Thread else Icons2.Hash, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(32.dp)) }
    Text(
        if (thread) title else "Welcome to #$title",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 14.dp),
    )
    Text(
        channel?.topic?.takeIf { it.isNotBlank() }
            ?: if (thread) "This is the start of the thread." else "This is the start of the #$title channel.",
        style = MaterialTheme.typography.bodyLarge,
        color = scheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun IntroButton(label: String, icon: ImageVector, primary: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = if (primary) ButtonDefaults.buttonColors()
        else ButtonDefaults.buttonColors(containerColor = scheme.surfaceContainerHigh, contentColor = scheme.onSurface),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
}
