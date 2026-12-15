package io.github.idea90.cordial.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.net.Gateway

@Composable
fun BrowseScreen(
    c: DiscordClient,
    place: String,
    onPlace: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            if (c.state != Gateway.State.CONNECTED) {
                ConnectionBar(c.state)
            }
            Row(Modifier.fillMaxSize()) {
                ServerRail(c, place, onPlace)
                Surface(
                    Modifier.fillMaxHeight().weight(1f),
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 16.dp),
                ) {
                    if (!c.ready) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Loading your servers…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (place == "@me") {
                        DmList(c, onOpenChannel)
                    } else {
                        val g = c.guild(place)
                        if (g == null) DmList(c, onOpenChannel) else ChannelList(c, g, onOpenChannel)
                    }
                }
            }
        }
    }
}

@Composable
fun ConnectionBar(state: Gateway.State) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Text(
            if (state == Gateway.State.CONNECTING) "Connecting…" else "Offline",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (state == Gateway.State.CONNECTING) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
    }
}

@Composable
private fun ServerRail(c: DiscordClient, place: String, onPlace: (String) -> Unit) {
    var accountMenu by remember { mutableStateOf(false) }
    val me = c.me
    Column(Modifier.width(72.dp).fillMaxHeight()) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                RailItem(selected = place == "@me", unread = c.dmsUnread(), onClick = { onPlace("@me") }) { shape ->
                    Box(
                        Modifier.size(48.dp).clip(shape).background(
                            if (place == "@me") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.MailOutline,
                            contentDescription = "Direct messages",
                            tint = if (place == "@me") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            item {
                HorizontalDivider(Modifier.width(32.dp), color = MaterialTheme.colorScheme.outline)
            }
            items(c.guilds, key = { it.id }) { g ->
                RailItem(selected = place == g.id, unread = c.guildUnread(g), onClick = { onPlace(g.id) }) { shape ->
                    IconOrInitials(Cdn.guildIcon(g), g.name, 48.dp, shape)
                }
            }
        }
        if (me != null) {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Avatar(me, 40.dp, Modifier.clickable { accountMenu = true })
            }
        }
    }
    if (accountMenu && me != null) {
        AlertDialog(
            onDismissRequest = { accountMenu = false },
            icon = { Avatar(me, 56.dp) },
            title = { Text(me.displayName) },
            text = { Text("@${me.username}", color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    accountMenu = false
                    c.signOut()
                    clearWebSession()
                }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { accountMenu = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun RailItem(
    selected: Boolean,
    unread: Boolean,
    onClick: () -> Unit,
    content: @Composable (androidx.compose.ui.graphics.Shape) -> Unit,
) {
    val corner by animateDpAsState(if (selected) 16.dp else 24.dp, label = "corner")
    val pill by animateDpAsState(if (selected) 36.dp else if (unread) 8.dp else 0.dp, label = "pill")
    Box(Modifier.fillMaxWidth().height(48.dp)) {
        Box(
            Modifier.align(Alignment.CenterStart).width(4.dp).height(pill)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                .background(MaterialTheme.colorScheme.onSurface)
        )
        Box(Modifier.align(Alignment.Center).clickable(onClick = onClick)) {
            content(RoundedCornerShape(corner))
        }
    }
}

@Composable
private fun PaneHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun DmList(c: DiscordClient, onOpenChannel: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = c.sortedDms()
    val shown = if (query.isBlank()) all else all.filter { it.title.contains(query.trim(), ignoreCase = true) }
    Column(Modifier.fillMaxSize()) {
        PaneHeader("Direct messages")
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("Find a conversation") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            Text(
                if (query.isBlank()) "No direct messages yet." else "No conversation matches.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(shown, key = { it.id }) { ch ->
                DmRow(c, ch) { onOpenChannel(ch.id) }
            }
        }
    }
}

@Composable
private fun DmRow(c: DiscordClient, ch: Channel, onClick: () -> Unit) {
    val unread = c.isUnread(ch)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val single = ch.recipients.singleOrNull()
        if (ch.type == ChannelType.DM && single != null) {
            Avatar(single, 40.dp)
        } else {
            IconOrInitials(Cdn.groupIcon(ch), ch.title, 40.dp, CircleShape)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                ch.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ch.type == ChannelType.GROUP_DM) {
                Text(
                    "${ch.recipients.size + 1} members",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (unread) Dot()
    }
}

private fun isVoiceLike(c: Channel) = c.type == ChannelType.VOICE || c.type == ChannelType.STAGE

/** Channels in Discord's order: loose ones first, then each category with its channels. */
private fun ordered(channels: List<Channel>): List<Pair<Channel?, List<Channel>>> {
    val byPos = compareBy<Channel>({ isVoiceLike(it) }, { it.position }, { it.id.toLongOrNull() ?: 0L })
    val loose = channels.filter { it.type != ChannelType.CATEGORY && it.parentId == null }.sortedWith(byPos)
    val cats = channels.filter { it.type == ChannelType.CATEGORY }.sortedWith(compareBy({ it.position }, { it.id.toLongOrNull() ?: 0L }))
    val out = ArrayList<Pair<Channel?, List<Channel>>>()
    if (loose.isNotEmpty()) out.add(null to loose)
    for (cat in cats) {
        val kids = channels.filter { it.parentId == cat.id && it.type != ChannelType.CATEGORY }.sortedWith(byPos)
        if (kids.isNotEmpty()) out.add(cat to kids)
    }
    return out
}

private val shownTypes = setOf(
    ChannelType.TEXT, ChannelType.ANNOUNCEMENT, ChannelType.VOICE, ChannelType.STAGE, ChannelType.FORUM,
)

@Composable
private fun ChannelList(c: DiscordClient, g: Guild, onOpenChannel: (String) -> Unit) {
    val collapsed = remember(g.id) { mutableStateMapOf<String, Boolean>() }
    val groups = ordered(c.visibleChannels(g).filter { it.type == ChannelType.CATEGORY || it.type in shownTypes })
    Column(Modifier.fillMaxSize()) {
        PaneHeader(g.name)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            for ((cat, kids) in groups) {
                if (cat != null) {
                    item(key = "cat-${cat.id}") {
                        val closed = collapsed[cat.id] == true
                        Row(
                            Modifier.fillMaxWidth().clickable { collapsed[cat.id] = !closed }
                                .padding(start = 8.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (closed) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                cat.name.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }
                }
                val closed = cat != null && collapsed[cat.id] == true
                val visibleKids = if (closed) kids.filter { c.isUnread(it) } else kids
                items(visibleKids, key = { it.id }) { ch ->
                    ChannelRow(c, ch) {
                        if (ch.isChattable) {
                            onOpenChannel(ch.id)
                        } else {
                            c.notice = "Forum channels aren't supported yet."
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(c: DiscordClient, ch: Channel, onClick: () -> Unit) {
    val unread = c.isUnread(ch) && !isVoiceLike(ch)
    val canSend = c.canSend(ch)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            if (isVoiceLike(ch)) {
                Icon(Icons.Filled.Call, contentDescription = "Voice", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    if (ch.type == ChannelType.ANNOUNCEMENT) "!" else if (ch.type == ChannelType.FORUM) "≡" else "#",
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            ch.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
            color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        if (!canSend && !isVoiceLike(ch)) {
            Icon(Icons.Filled.Lock, contentDescription = "Read only", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (unread) Dot(Modifier.padding(start = 6.dp))
    }
}
