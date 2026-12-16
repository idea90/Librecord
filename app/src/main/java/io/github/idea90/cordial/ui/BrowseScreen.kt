@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.data.RailEntry
import io.github.idea90.cordial.net.Gateway
import kotlin.math.abs

/**
 * The home screen: a search bar on top, chats or servers in the middle and tabs at the bottom.
 * Chats shows direct messages; Servers shows a row of servers over the open server's channels.
 */
@Composable
fun BrowseScreen(c: DiscordClient) {
    val nav = LocalNav.current
    var guildMenu by remember { mutableStateOf<String?>(null) }
    var channelMenu by remember { mutableStateOf<Channel?>(null) }
    var accountSheet by remember { mutableStateOf(false) }
    val onChats = nav.place == "@me"
    LaunchedEffect(nav.place) { if (nav.place != "@me") nav.lastGuild = nav.place }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (c.state != Gateway.State.CONNECTED) ConnectionBar(c.state)
            val glassState = rememberGlassState()
            val glass = if (glassOn(c)) glassState else null
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !c.ready -> CenterNote("Loading your servers…", loading = true)
                    onChats -> ChatsPane(c, nav, glass, onAccount = { accountSheet = true }, onMenu = { channelMenu = it })
                    else -> ServersPane(c, nav, glass, onAccount = { accountSheet = true }, onGuildMenu = { guildMenu = it }, onMenu = { channelMenu = it })
                }
                BottomTabs(c, nav, glass, onChats, onYou = { accountSheet = true }, modifier = Modifier.align(Alignment.BottomCenter))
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

@Composable
private fun BottomTabs(c: DiscordClient, nav: Nav, glass: GlassState?, onChats: Boolean, onYou: () -> Unit, modifier: Modifier = Modifier) {
    val dmMentions = c.sortedDms().sumOf { c.mentions(it) }
    val serverMentions = c.guilds.sumOf { c.guildMentions(it) }
    val pill = RoundedCornerShape(34.dp)
    GlassSurface(
        glass,
        modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth().height(68.dp),
        shape = pill,
        cornerRadius = 34.dp,
    ) {
        Row(Modifier.fillMaxSize().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            TabItem("Chats", onChats, Modifier.weight(1f), onClick = { nav.place = "@me" }) {
                TabBadge(dmMentions, !onChats && c.dmsUnread()) { Icon(Icons2.Chat, contentDescription = null) }
            }
            TabItem("Servers", !onChats, Modifier.weight(1f), onClick = {
                if (onChats) {
                    nav.place = nav.lastGuild?.takeIf { c.guild(it) != null }
                        ?: c.railEntries().firstOrNull()?.let { e ->
                            when (e) {
                                is RailEntry.Single -> e.guild.id
                                is RailEntry.Group -> e.guilds.firstOrNull()?.id
                            }
                        } ?: "@me"
                    if (nav.place == "@me") c.notice = "You're not in any servers yet."
                }
            }) {
                TabBadge(serverMentions, false) { Icon(Icons2.Grid, contentDescription = null) }
            }
            TabItem("Notifications", false, Modifier.weight(1f), onClick = { nav.push("mentions") }) {
                Icon(Icons2.Bell, contentDescription = null)
            }
            TabItem("You", false, Modifier.weight(1f), onClick = onYou) {
                val me = c.me
                if (me != null) Box(Modifier.size(26.dp).clip(CircleShape)) { Avatar(me, 26.dp) }
                else Icon(Icons2.Person, contentDescription = null)
            }
        }
    }
}

/** One tab in the floating bar. The open tab sits on a lighter lens. */
@Composable
private fun TabItem(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val lens = RoundedCornerShape(28.dp)
    Column(
        modifier.fillMaxHeight().clip(lens)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f) else Color.Transparent)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides tint) { icon() }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun TabBadge(count: Int, dot: Boolean, icon: @Composable () -> Unit) {
    BadgedBox(badge = {
        when {
            count > 0 -> Badge { Text(if (count > 99) "99+" else count.toString()) }
            dot -> Badge()
        }
    }) { icon() }
}

/** The pill-shaped bar on top: a search field with your avatar at the end. */
@Composable
private fun SearchPill(
    glass: GlassState?,
    modifier: Modifier,
    placeholder: String,
    query: String?,
    onQuery: ((String) -> Unit)?,
    onClick: (() -> Unit)?,
    onAccount: () -> Unit,
    me: io.github.idea90.cordial.data.User?,
) {
    GlassSurface(
        glass,
        modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp).fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(28.dp),
        cornerRadius = 28.dp,
        onClick = onClick,
    ) {
    Row(
        Modifier.fillMaxSize().padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (query != null && onQuery != null) {
                if (query.isEmpty()) Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            }
        }
        if (!query.isNullOrEmpty() && onQuery != null) {
            IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
        } else if (me != null) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onAccount), contentAlignment = Alignment.Center) {
                Avatar(me, 36.dp)
            }
        }
    }
    }
}

// ---------- Chats ----------

@Composable
private fun ChatsPane(c: DiscordClient, nav: Nav, glass: GlassState?, onAccount: () -> Unit, onMenu: (Channel) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    val pins = c.prefs.pinnedChats
    val all = c.sortedDms().sortedBy { pins.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    val q = query.trim()
    // Quick switcher: matching server channels under your chats.
    val channelHits = if (q.length < 2) emptyList() else c.guilds.flatMap { g ->
        c.visibleChannels(g)
            .filter { (it.type == ChannelType.TEXT || it.type == ChannelType.ANNOUNCEMENT || it.isForum) && it.name.contains(q, ignoreCase = true) }
            .map { g to it }
    }.sortedBy { (_, ch) -> if (ch.name.startsWith(q, ignoreCase = true)) 0 else 1 }.take(30)
    val shown = all
        .filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
        .filter { !unreadOnly || (c.isUnread(it) && !c.isChannelMuted(it)) || c.mentions(it) > 0 }
    val incoming = c.relationships.count { it.type == 3 }
    val bottom = glassTabSpace()
    Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().glassSource(glass), contentPadding = PaddingValues(top = GlassTopSpace, bottom = bottom + 72.dp)) {
            item(key = "chips") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val chipColors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                FilterChip(selected = !unreadOnly, onClick = { unreadOnly = false }, label = { Text("All") }, colors = chipColors)
                FilterChip(selected = unreadOnly, onClick = { unreadOnly = true }, label = { Text("Unread") }, colors = chipColors)
                FilterChip(
                    selected = false,
                    onClick = { nav.push("friends") },
                    label = { Text(if (incoming > 0) "Friends · $incoming" else "Friends") },
                    leadingIcon = { Icon(Icons2.People, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    colors = chipColors,
                )
                FilterChip(
                    selected = false,
                    onClick = { nav.push("saved") },
                    label = { Text("Saved") },
                    leadingIcon = { Icon(Icons2.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    colors = chipColors,
                )
            }
            }
                if (shown.isEmpty() && channelHits.isEmpty()) {
                    item {
                        Text(
                            when {
                                query.isNotBlank() -> "No chat matches."
                                unreadOnly -> "You're all caught up."
                                else -> "No direct messages yet."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                items(shown, key = { it.id }) { ch ->
                    DmRow(c, ch, onClick = { nav.openChannel(ch.id) }, onLongClick = { onMenu(ch) })
                }
                if (channelHits.isNotEmpty()) {
                    item(key = "hits-label") {
                        Text(
                            "Channels",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
                        )
                    }
                    items(channelHits, key = { "hit" + it.second.id }) { (g, ch) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { query = ""; nav.openChannel(ch.id) }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconOrInitials(Cdn.guildIcon(g), g.name, 40.dp, RoundedCornerShape(12.dp))
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text("# " + ch.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(g.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        SearchPill(glass, Modifier.align(Alignment.TopCenter), "Search chats and channels", query, { query = it }, null, onAccount, c.me)
        GlassSurface(
            glass,
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottom + 4.dp).height(56.dp),
            shape = RoundedCornerShape(28.dp),
            cornerRadius = 28.dp,
            tint = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            fallback = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            onClick = { nav.push("friends") },
        ) {
            Row(Modifier.fillMaxHeight().padding(start = 16.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons2.Edit, contentDescription = null)
                Text("New chat", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DmRow(c: DiscordClient, ch: Channel, onClick: () -> Unit, onLongClick: () -> Unit) {
    val muted = c.isChannelMuted(ch)
    val mentions = c.mentions(ch)
    val unread = (c.isUnread(ch) && !muted) || mentions > 0
    val single = ch.recipients.singleOrNull()
    val lastId = c.lastMessage[ch.id] ?: ch.lastMessageId
    val last = c.messagesOf(ch.id).lastOrNull { !it.pending && !it.failed }
    val draft = c.prefs.drafts[ch.id]
    val pinned = ch.id in c.prefs.pinnedChats
    val preview = when {
        draft != null -> "Draft: $draft"
        last != null -> (if (last.author.id == c.me?.id) "You: " else if (ch.type == ChannelType.GROUP_DM) last.author.displayName + ": " else "") + previewText(last, c)
        ch.type == ChannelType.GROUP_DM -> "${ch.recipients.size + 1} members"
        single != null -> c.customStatus[single.id] ?: statusLabel(c.presence[single.id])
        else -> ""
    }.replace('\n', ' ')
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .alpha(if (muted) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ch.type == ChannelType.DM && single != null) {
            AvatarWithStatus(single, c.presence[single.id]?.takeIf { it != "offline" }, 52.dp)
        } else {
            IconOrInitials(Cdn.groupIcon(ch), ch.title, 52.dp, LocalLook.current.avatarShape)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ch.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                )
                if (pinned) Icon(Icons2.Pin, contentDescription = "Pinned", modifier = Modifier.padding(start = 6.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (lastId != null) {
                    Text(
                        Format.idTime(lastId),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    preview,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (muted) Icon(Icons2.BellOff, contentDescription = "Muted", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    mentions > 0 -> UnreadPill(mentions.toString())
                    unread -> Dot(Modifier.padding(start = 8.dp), 10.dp)
                }
            }
        }
    }
}

@Composable
internal fun UnreadPill(text: String) {
    Box(
        Modifier.padding(start = 8.dp).height(22.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = MaterialTheme.colorScheme.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

// ---------- Servers ----------

private fun railKey(e: RailEntry) = "e:" + e.key

@Composable
private fun ServersPane(c: DiscordClient, nav: Nav, glass: GlassState?, onAccount: () -> Unit, onGuildMenu: (String) -> Unit, onMenu: (Channel) -> Unit) {
    val g = c.guild(nav.place)
    val bottom = glassTabSpace()
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().glassSource(glass)) {
            ServerRail(c, nav, onGuildMenu, top = GlassTopSpace, bottom = bottom)
            Surface(
                Modifier.weight(1f).fillMaxHeight().padding(end = 8.dp, top = 8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            ) {
                if (g == null) CenterNote("Pick a server on the left.")
                else ChannelList(c, g, nav, top = GlassTopSpace - 8.dp, bottom = bottom, onGuildMenu = { onGuildMenu(g.id) }, onMenu = onMenu)
            }
        }
        SearchPill(
            glass,
            Modifier.align(Alignment.TopCenter),
            if (g != null) "Search ${g.name}" else "Search Librecord",
            null, null,
            onClick = { nav.push("search/" + (g?.id ?: "@me")) },
            onAccount = onAccount,
            me = c.me,
        )
    }
}

/** Servers in a column down the left side. Long-press and drag to reorder; long-press alone for options. */
@Composable
private fun ServerRail(c: DiscordClient, nav: Nav, onGuildMenu: (String) -> Unit, top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp) {
    val listState = rememberLazyListState()
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val dragList = remember { mutableStateListOf<RailEntry>() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragMoved by remember { mutableFloatStateOf(0f) }
    val entries: List<RailEntry> = if (dragKey != null) dragList else c.railEntries()
    val onPlace: (String) -> Unit = { nav.place = it }

    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.width(72.dp).fillMaxHeight(),
        state = listState,
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = top + 2.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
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
                    is RailEntry.Single -> ServerChip(c, e.guild, nav.place == e.guild.id, onPlace)
                    is RailEntry.Group -> FolderChip(
                        c, e, nav.place, expanded[e.folder.id] == true,
                        onToggle = { expanded[e.folder.id] = expanded[e.folder.id] != true },
                        onPlace = onPlace,
                        onGuildMenu = onGuildMenu,
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerTile(
    name: String,
    selected: Boolean,
    unread: Boolean,
    mentions: Int,
    muted: Boolean,
    onClick: () -> Unit,
    icon: @Composable (androidx.compose.ui.graphics.Shape) -> Unit,
) {
    val corners = LocalLook.current.serverCorners
    val corner by animateDpAsState(if (selected) corners.second else corners.first, label = "corner")
    val shape = RoundedCornerShape(corner)
    Box(
        Modifier.width(64.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = name, onClick = onClick).padding(vertical = 4.dp)
            .alpha(if (muted && !selected) 0.5f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        // A short bar on the left edge marks the open server.
        if (selected) Box(
            Modifier.align(Alignment.CenterStart).width(4.dp).height(28.dp)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(MaterialTheme.colorScheme.primary)
        )
        Box {
            Box(
                Modifier.size(52.dp)
                    .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(corner + 2.dp)) else Modifier)
                    .padding(2.dp),
                contentAlignment = Alignment.Center,
            ) { icon(shape) }
            if (mentions > 0) CountBadge(mentions, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp))
            else if (unread && !muted) Dot(Modifier.align(Alignment.TopEnd).offset(x = 2.dp), 10.dp)
        }
    }
}

@Composable
private fun ServerChip(c: DiscordClient, g: Guild, selected: Boolean, onPlace: (String) -> Unit) {
    ServerTile(
        name = g.name,
        selected = selected,
        unread = c.guildUnread(g),
        mentions = c.guildMentions(g),
        muted = c.isGuildMuted(g.id),
        onClick = { onPlace(g.id) },
    ) { shape -> IconOrInitials(Cdn.guildIcon(g), g.name, 48.dp, shape) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderChip(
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
        Modifier.clip(RoundedCornerShape(20.dp)).background(if (open) tint.copy(alpha = 0.16f) else Color.Transparent),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ServerTile(
            name = e.folder.name.ifBlank { "Folder" },
            selected = false,
            unread = anyUnread && !open,
            mentions = if (open) 0 else mentions,
            muted = false,
            onClick = onToggle,
        ) { shape ->
            Box(Modifier.size(48.dp).clip(shape).background(tint.copy(alpha = 0.28f)), contentAlignment = Alignment.Center) {
                if (open) {
                    Icon(Icons2.Folder, contentDescription = null, tint = tint)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        e.guilds.take(4).chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                row.forEach { g -> IconOrInitials(Cdn.guildIcon(g, 32), g.name, 17.dp, RoundedCornerShape(5.dp)) }
                            }
                        }
                    }
                }
            }
        }
        if (open) {
            for (g in e.guilds) {
                Box(Modifier.combinedClickable(onClick = { onPlace(g.id) }, onLongClick = { onGuildMenu(g.id) })) {
                    ServerChip(c, g, place == g.id, onPlace)
                }
            }
        }
    }
}

/** The open server's banner, or a tinted block when it has none. */
@Composable
private fun ServerHeader(c: DiscordClient, g: Guild, nav: Nav, top: androidx.compose.ui.unit.Dp, onGuildMenu: () -> Unit) {
    val banner = Cdn.guildBanner(g)
    val online = c.onlineCount(g.id)
    val sub = listOfNotNull(
        g.memberCount.takeIf { it > 0 }?.let { "%,d members".format(it) },
        online?.takeIf { it > 0 }?.let { "%,d online".format(it) },
    ).joinToString(" · ")
    Box(
        Modifier.fillMaxWidth().height((if (banner != null) 132.dp else 104.dp) + top)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable { nav.serverInfo = g.id },
    ) {
        if (banner != null) {
            AsyncImage(model = banner, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
        }
        val fg = if (banner != null) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
        Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 104.dp, bottom = 14.dp)) {
            Text(g.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.85f), maxLines = 1)
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val btn = IconButtonDefaults.iconButtonColors(containerColor = fg.copy(alpha = 0.14f), contentColor = fg)
            IconButton(onClick = { nav.push("search/${g.id}") }, colors = btn) { Icon(Icons.Filled.Search, contentDescription = "Search this server") }
            IconButton(onClick = onGuildMenu, colors = btn) { Icon(Icons.Filled.MoreVert, contentDescription = "Server options") }
        }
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
internal fun ChannelList(c: DiscordClient, g: Guild, nav: Nav, top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp, onGuildMenu: () -> Unit, onMenu: (Channel) -> Unit) {
    val collapsed = remember(g.id) { mutableStateMapOf<String, Boolean>() }
    val hideNsfw = c.prefs.hideNsfw
    val groups = ordered(
        c.visibleChannels(g).filter { (it.type == ChannelType.CATEGORY || it.type in shownTypes) && !(hideNsfw && it.nsfw) }
    )
    val current = nav.lastChannel[g.id]
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
        item(key = "header") { ServerHeader(c, g, nav, top, onGuildMenu) }
        item(key = "gap") { Spacer(Modifier.height(6.dp)) }
        for ((cat, kids) in groups) {
            if (cat != null) {
                item(key = "cat-${cat.id}") {
                    val closed = collapsed[cat.id] == true
                    Row(
                        Modifier.fillMaxWidth().clickable { collapsed[cat.id] = !closed }
                            .padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            // Sentence case for ALL-CAPS names; others keep their own casing.
                            if (cat.name == cat.name.uppercase()) cat.name.lowercase().replaceFirstChar { it.uppercase() } else cat.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            if (closed) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (closed) "Show channels" else "Hide channels",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val closed = cat != null && collapsed[cat.id] == true
            val visibleKids = if (closed) kids.filter { c.isUnread(it) && !c.isChannelMuted(it) || c.mentions(it) > 0 } else kids
            for (ch in visibleKids) {
                item(key = ch.id) {
                    ChannelRow(c, ch, selected = ch.id == current, onClick = { nav.openChannel(ch.id) }, onLongClick = { onMenu(ch) })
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(c: DiscordClient, ch: Channel, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val muted = c.isChannelMuted(ch)
    val unread = c.isUnread(ch) && !isVoiceLike(ch) && !muted
    val mentions = c.mentions(ch)
    val canSend = c.canSend(ch)
    val strong = unread || mentions > 0 || selected
    val fg = when {
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        strong -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).height(44.dp).clip(RoundedCornerShape(22.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 14.dp)
            .alpha(if (muted) 0.5f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            when {
                isVoiceLike(ch) -> Icon(Icons2.Volume, contentDescription = "Voice", modifier = Modifier.size(18.dp), tint = fg)
                ch.isForum -> Icon(Icons2.Thread, contentDescription = "Forum", modifier = Modifier.size(18.dp), tint = fg)
                ch.type == ChannelType.ANNOUNCEMENT -> Icon(Icons2.Megaphone, contentDescription = "Announcements", modifier = Modifier.size(18.dp), tint = fg)
                else -> Text("#", fontSize = 18.sp, color = fg)
            }
        }
        Text(
            ch.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        if (isVoiceLike(ch)) {
            val n = c.voiceIn(ch.id).size
            if (n > 0) Text("$n in voice", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (muted) Icon(Icons2.BellOff, contentDescription = "Muted", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!canSend && !isVoiceLike(ch) && !ch.isForum) {
            Icon(Icons.Filled.Lock, contentDescription = "Read only", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (mentions > 0) UnreadPill(if (mentions > 99) "99+" else mentions.toString()) else if (unread) Dot(Modifier.padding(start = 8.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadRow(c: DiscordClient, t: Channel, onClick: () -> Unit, onLongClick: () -> Unit) {
    val unread = c.isUnread(t) && !c.isChannelMuted(t)
    Row(
        Modifier.fillMaxWidth().padding(start = 44.dp, end = 8.dp).clip(RoundedCornerShape(16.dp))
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
