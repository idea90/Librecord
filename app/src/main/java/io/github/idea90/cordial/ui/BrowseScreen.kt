@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.data.RailEntry
import io.github.idea90.cordial.net.Gateway
import kotlin.math.abs

@Composable
fun BrowseScreen(c: DiscordClient) {
    val nav = LocalNav.current
    var guildMenu by remember { mutableStateOf<String?>(null) }
    var channelMenu by remember { mutableStateOf<Channel?>(null) }
    var accountSheet by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            if (c.state != Gateway.State.CONNECTED) ConnectionBar(c.state)
            Row(Modifier.fillMaxSize()) {
                ServerRail(c, nav, onGuildMenu = { guildMenu = it }, onAccount = { accountSheet = true })
                Surface(
                    Modifier.fillMaxHeight().weight(1f),
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 16.dp),
                ) {
                    val g = c.guild(nav.place)
                    when {
                        !c.ready -> CenterNote("Loading your servers…", loading = true)
                        g == null -> DmList(c, nav, onMenu = { channelMenu = it })
                        else -> ChannelList(c, g, nav, onGuildMenu = { guildMenu = g.id }, onMenu = { channelMenu = it })
                    }
                }
            }
        }
    }
    guildMenu?.let { id -> GuildMenuSheet(c, id) { guildMenu = null } }
    channelMenu?.let { ch -> ChannelMenuSheet(c, ch) { channelMenu = null } }
    if (accountSheet) AccountSheet(c) { accountSheet = false }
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

private fun railKey(e: RailEntry) = "e:" + e.key

@Composable
private fun ServerRail(c: DiscordClient, nav: Nav, onGuildMenu: (String) -> Unit, onAccount: () -> Unit) {
    val me = c.me
    val listState = rememberLazyListState()
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    // While a server is being dragged, the rail shows this copy of the list.
    val dragList = remember { mutableStateListOf<RailEntry>() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragMoved by remember { mutableFloatStateOf(0f) }
    val entries: List<RailEntry> = if (dragKey != null) dragList else c.railEntries()
    val onPlace: (String) -> Unit = { nav.place = it }

    Column(Modifier.width(72.dp).fillMaxHeight()) {
        LazyColumn(
            Modifier.weight(1f),
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "dm") {
                val sel = nav.place == "@me"
                RailItem(selected = sel, unread = c.dmsUnread(), mentions = 0, onClick = { onPlace("@me") }) { shape ->
                    Box(
                        Modifier.size(48.dp).clip(shape)
                            .background(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.MailOutline, contentDescription = "Direct messages",
                            tint = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            item(key = "mentions") {
                RailItem(selected = false, unread = false, mentions = 0, onClick = { nav.push("mentions") }) { shape ->
                    Box(
                        Modifier.size(48.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons2.At, contentDescription = "Mentions", tint = MaterialTheme.colorScheme.onSurface) }
                }
            }
            items(c.unreadDms(), key = { "udm" + it.id }) { ch ->
                RailItem(selected = false, unread = true, mentions = c.mentions(ch), onClick = { nav.openChannel(ch.id) }) { shape ->
                    val single = ch.recipients.singleOrNull()
                    if (ch.type == ChannelType.DM && single != null) {
                        Box(Modifier.size(48.dp).clip(shape)) { Avatar(single, 48.dp) }
                    } else {
                        IconOrInitials(Cdn.groupIcon(ch), ch.title, 48.dp, shape)
                    }
                }
            }
            item(key = "div") { HorizontalDivider(Modifier.width(32.dp), color = MaterialTheme.colorScheme.outline) }
            items(entries, key = { railKey(it) }) { e ->
                val dragging = dragKey == e.key
                val dragMod = Modifier
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (dragging) dragOffset else 0f
                        scaleX = if (dragging) 1.08f else 1f
                        scaleY = if (dragging) 1.08f else 1f
                    }
                    .pointerInput(e.key) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                dragList.clear(); dragList.addAll(c.railEntries())
                                dragKey = e.key; dragOffset = 0f; dragMoved = 0f
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                dragMoved += abs(amount.y)
                                val info = listState.layoutInfo.visibleItemsInfo
                                val cur = info.firstOrNull { it.key == railKey(e) } ?: return@detectDragGesturesAfterLongPress
                                val center = cur.offset + dragOffset + cur.size / 2f
                                val target = info.firstOrNull {
                                    val k = it.key as? String ?: return@firstOrNull false
                                    k.startsWith("e:") && k != cur.key && center >= it.offset && center <= it.offset + it.size
                                }
                                if (target != null) {
                                    val from = dragList.indexOfFirst { railKey(it) == cur.key }
                                    val to = dragList.indexOfFirst { railKey(it) == target.key }
                                    if (from >= 0 && to >= 0) {
                                        dragList.add(to, dragList.removeAt(from))
                                        dragOffset += (cur.offset - target.offset)
                                    }
                                }
                            },
                            onDragEnd = {
                                if (dragMoved > 12f) c.saveRail(dragList.toList())
                                else if (e is RailEntry.Single) onGuildMenu(e.guild.id)
                                dragKey = null; dragOffset = 0f
                            },
                            onDragCancel = { dragKey = null; dragOffset = 0f },
                        )
                    }
                Box(dragMod) {
                    when (e) {
                        is RailEntry.Single -> GuildIcon(c, e.guild, nav.place == e.guild.id, onPlace)
                        is RailEntry.Group -> FolderItem(
                            c, e, nav.place, expanded[e.folder.id] == true,
                            onToggle = { expanded[e.folder.id] = expanded[e.folder.id] != true },
                            onPlace = onPlace,
                            onGuildMenu = onGuildMenu,
                        )
                    }
                }
            }
        }
        if (me != null) {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                AvatarWithStatus(me, c.presence[me.id] ?: c.prefs.status, 40.dp, Modifier.clickable(onClick = onAccount))
            }
        }
    }
}

@Composable
private fun GuildIcon(c: DiscordClient, g: Guild, selected: Boolean, onPlace: (String) -> Unit) {
    RailItem(
        selected = selected,
        unread = c.guildUnread(g),
        mentions = c.guildMentions(g),
        muted = c.isGuildMuted(g.id),
        onClick = { onPlace(g.id) },
    ) { shape -> IconOrInitials(Cdn.guildIcon(g), g.name, 48.dp, shape) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderItem(
    c: DiscordClient,
    e: RailEntry.Group,
    place: String,
    open: Boolean,
    onToggle: () -> Unit,
    onPlace: (String) -> Unit,
    onGuildMenu: (String) -> Unit,
) {
    val tint = e.folder.color?.let { Color(0xFF000000 or (it.toLong() and 0xFFFFFF)) } ?: MaterialTheme.colorScheme.primary
    val anyUnread = e.guilds.any { c.guildUnread(it) }
    val mentions = e.guilds.sumOf { c.guildMentions(it) }
    Column(
        Modifier.width(56.dp).clip(RoundedCornerShape(16.dp))
            .background(if (open) tint.copy(alpha = 0.18f) else Color.Transparent),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RailItem(selected = false, unread = anyUnread && !open, mentions = if (open) 0 else mentions, onClick = onToggle) { shape ->
            Box(
                Modifier.size(48.dp).clip(shape).background(tint.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center,
            ) {
                if (open) {
                    Icon(Icons2.Folder, contentDescription = e.folder.name.ifBlank { "Folder" }, tint = tint)
                } else {
                    // A small grid of the first four server icons.
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        e.guilds.take(4).chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                row.forEach { g -> IconOrInitials(Cdn.guildIcon(g, 32), g.name, 18.dp, RoundedCornerShape(6.dp)) }
                            }
                        }
                    }
                }
            }
        }
        if (open) {
            Spacer(Modifier.height(6.dp))
            for (g in e.guilds) {
                Box(Modifier.combinedClickable(onClick = { onPlace(g.id) }, onLongClick = { onGuildMenu(g.id) })) {
                    GuildIcon(c, g, place == g.id, onPlace)
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun RailItem(
    selected: Boolean,
    unread: Boolean,
    mentions: Int,
    muted: Boolean = false,
    onClick: () -> Unit,
    content: @Composable (androidx.compose.ui.graphics.Shape) -> Unit,
) {
    val corners = LocalLook.current.serverCorners
    val corner by animateDpAsState(if (selected) corners.second else corners.first, label = "corner")
    val pill by animateDpAsState(if (selected) 36.dp else if (unread && !muted) 8.dp else 0.dp, label = "pill")
    Box(Modifier.width(72.dp).height(48.dp)) {
        Box(
            Modifier.align(Alignment.CenterStart).width(4.dp).height(pill)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                .background(MaterialTheme.colorScheme.onSurface)
        )
        Box(Modifier.align(Alignment.Center).alpha(if (muted && !selected) 0.5f else 1f).clickable(onClick = onClick)) {
            content(RoundedCornerShape(corner))
        }
        CountBadge(mentions, Modifier.align(Alignment.BottomEnd).offset(x = (-8).dp))
    }
}

@Composable
private fun PaneHeader(title: String, onClick: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        actions()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DmList(c: DiscordClient, nav: Nav, onMenu: (Channel) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = c.sortedDms()
    val shown = if (query.isBlank()) all else all.filter { it.title.contains(query.trim(), ignoreCase = true) }
    val incoming = c.relationships.count { it.type == 3 }
    Column(Modifier.fillMaxSize()) {
        PaneHeader("Direct messages") {
            IconButton(onClick = { nav.push("search/@me") }) { Icon(Icons.Filled.Search, contentDescription = "Search messages") }
        }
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
        Spacer(Modifier.height(4.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (query.isBlank()) {
                item(key = "friends") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
                            .clickable { nav.push("friends") }.padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                            Icon(Icons2.People, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Text("Friends", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 12.dp))
                        CountBadge(incoming)
                    }
                }
            }
            if (shown.isEmpty()) {
                item {
                    Text(
                        if (query.isBlank()) "No direct messages yet." else "No conversation matches.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(shown, key = { it.id }) { ch ->
                DmRow(c, ch, onClick = { nav.openChannel(ch.id) }, onLongClick = { onMenu(ch) })
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DmRow(c: DiscordClient, ch: Channel, onClick: () -> Unit, onLongClick: () -> Unit) {
    val muted = c.isChannelMuted(ch)
    val unread = c.isUnread(ch) && !muted
    val mentions = c.mentions(ch)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 8.dp, vertical = 8.dp)
            .alpha(if (muted) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val single = ch.recipients.singleOrNull()
        if (ch.type == ChannelType.DM && single != null) {
            AvatarWithStatus(single, c.presence[single.id] ?: "offline", 40.dp)
        } else {
            IconOrInitials(Cdn.groupIcon(ch), ch.title, 40.dp, LocalLook.current.avatarShape)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                ch.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val sub = when {
                ch.type == ChannelType.GROUP_DM -> "${ch.recipients.size + 1} members"
                single != null -> c.customStatus[single.id]
                else -> null
            }
            if (sub != null) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (muted) Icon(Icons2.BellOff, contentDescription = "Muted", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (mentions > 0) CountBadge(mentions, Modifier.padding(start = 6.dp)) else if (unread) Dot(Modifier.padding(start = 6.dp))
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
    ChannelType.TEXT, ChannelType.ANNOUNCEMENT, ChannelType.VOICE, ChannelType.STAGE, ChannelType.FORUM, 16,
)

@Composable
private fun ChannelList(c: DiscordClient, g: Guild, nav: Nav, onGuildMenu: () -> Unit, onMenu: (Channel) -> Unit) {
    val collapsed = remember(g.id) { mutableStateMapOf<String, Boolean>() }
    val hideNsfw = c.prefs.hideNsfw
    val groups = ordered(
        c.visibleChannels(g).filter { (it.type == ChannelType.CATEGORY || it.type in shownTypes) && !(hideNsfw && it.nsfw) }
    )
    Column(Modifier.fillMaxSize()) {
        PaneHeader(g.name, onClick = onGuildMenu) {
            IconButton(onClick = { nav.push("search/${g.id}") }) { Icon(Icons.Filled.Search, contentDescription = "Search this server") }
            IconButton(onClick = onGuildMenu) { Icon(Icons.Filled.MoreVert, contentDescription = "Server options") }
        }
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
                val visibleKids = if (closed) kids.filter { c.isUnread(it) && !c.isChannelMuted(it) || c.mentions(it) > 0 } else kids
                for (ch in visibleKids) {
                    item(key = ch.id) {
                        ChannelRow(c, ch, onClick = { nav.openChannel(ch.id) }, onLongClick = { onMenu(ch) })
                    }
                    if (!closed && isVoiceLike(ch)) {
                        val voice = c.voiceIn(ch.id)
                        items(voice, key = { "v${ch.id}:${it.userId}" }) { v -> VoiceMemberRow(c, g.id, v) }
                    }
                    if (!closed && !isVoiceLike(ch) && !ch.isForum) {
                        val threads = c.threadsOf(ch).filter { c.isUnread(it) || c.mentions(it) > 0 || it.ownerId == c.me?.id }.take(5)
                        items(threads, key = { "t" + it.id }) { t ->
                            ThreadRow(c, t, onClick = { nav.openChannel(t.id) }, onLongClick = { onMenu(t) })
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(c: DiscordClient, ch: Channel, onClick: () -> Unit, onLongClick: () -> Unit) {
    val muted = c.isChannelMuted(ch)
    val unread = c.isUnread(ch) && !isVoiceLike(ch) && !muted
    val mentions = c.mentions(ch)
    val canSend = c.canSend(ch)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 8.dp, vertical = 7.dp)
            .alpha(if (muted) 0.5f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            when {
                isVoiceLike(ch) -> Icon(Icons2.Volume, contentDescription = "Voice", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                ch.isForum -> Icon(Icons2.Thread, contentDescription = "Forum", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Text(if (ch.type == ChannelType.ANNOUNCEMENT) "!" else "#", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            ch.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (unread || mentions > 0) FontWeight.SemiBold else FontWeight.Normal,
            color = if (unread || mentions > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        if (muted) Icon(Icons2.BellOff, contentDescription = "Muted", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!canSend && !isVoiceLike(ch) && !ch.isForum) {
            Icon(Icons.Filled.Lock, contentDescription = "Read only", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (mentions > 0) CountBadge(mentions, Modifier.padding(start = 6.dp)) else if (unread) Dot(Modifier.padding(start = 6.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadRow(c: DiscordClient, t: Channel, onClick: () -> Unit, onLongClick: () -> Unit) {
    val unread = c.isUnread(t) && !c.isChannelMuted(t)
    Row(
        Modifier.fillMaxWidth().padding(start = 36.dp, end = 8.dp).clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons2.Thread, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            t.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
            color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = 6.dp),
        )
        CountBadge(c.mentions(t))
    }
}

@Composable
private fun VoiceMemberRow(c: DiscordClient, guildId: String, v: io.github.idea90.cordial.data.VoiceState) {
    val u = c.user(v.userId)
    Row(
        Modifier.fillMaxWidth().padding(start = 44.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (u != null) Avatar(u, 20.dp) else Box(Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        Text(
            u?.let { c.nameIn(guildId, it) } ?: "Someone",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        if (v.selfMute || v.selfDeaf) {
            Text(if (v.selfDeaf) "deafened" else "muted", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
