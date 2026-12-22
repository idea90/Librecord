@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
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
 * The home screen, laid out like Discord's own app: servers down the left, the open server's
 * channels (or your direct messages) in a panel on the right, and your profile along the bottom.
 */
@Composable
fun BrowseScreen(c: DiscordClient) {
    val nav = LocalNav.current
    var guildMenu by remember { mutableStateOf<String?>(null) }
    var channelMenu by remember { mutableStateOf<Channel?>(null) }
    var accountSheet by remember { mutableStateOf(false) }
    var joinDialog by remember { mutableStateOf(false) }
    LaunchedEffect(nav.place) { if (nav.place != "@me") nav.lastGuild = nav.place }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        val compact = LocalCompactLandscape.current
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (c.state != Gateway.State.CONNECTED) ConnectionBar(c.state)
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (c.ready) ServerRail(c, nav, onGuildMenu = { guildMenu = it }, onJoin = { joinDialog = true })
                else Spacer(Modifier.width(if (compact) 60.dp else 72.dp))
                Surface(
                    Modifier.weight(1f).fillMaxHeight().padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(topStart = 24.dp),
                ) {
                    AnimatedContent(if (c.ready) nav.place else null, transitionSpec = { riseAndFade() }, label = "pane") { place ->
                        val g = place?.let { c.guild(it) }
                        when {
                            place == null -> CenterNote("Loading your servers…", loading = true)
                            place == "@me" -> ChatsPane(c, nav, onMenu = { channelMenu = it })
                            g == null -> CenterNote("Pick a server on the left.")
                            else -> ChannelList(c, g, nav, top = 0.dp, bottom = 16.dp, onGuildMenu = { guildMenu = g.id }, onMenu = { channelMenu = it })
                        }
                    }
                }
            }
            ProfileBar(c, nav, onAccount = { nav.push("me") })
        }
    }
    guildMenu?.let { id -> GuildMenuSheet(c, id) { guildMenu = null } }
    channelMenu?.let { ch -> ChannelMenuSheet(c, ch) { channelMenu = null } }
    if (accountSheet) AccountSheet(c) { accountSheet = false }
    var createDialog by remember { mutableStateOf(false) }
    if (joinDialog) JoinServerDialog(onClose = { joinDialog = false }, onCreate = { joinDialog = false; createDialog = true }) { code -> joinDialog = false; nav.invite = code }
    if (createDialog) CreateServerDialog(c, onClose = { createDialog = false }) { id -> nav.place = id }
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

/** You along the bottom: avatar, name and status (tap for your account), and the notifications bell. */
@Composable
private fun ProfileBar(c: DiscordClient, nav: Nav, onAccount: () -> Unit) {
    val me = c.me
    val mentions = c.sortedDms().sumOf { c.mentions(it) } + c.guilds.sumOf { c.guildMentions(it) }
    val status = c.prefs.status
    val compact = LocalCompactLandscape.current
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.navigationBarsPadding().fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = if (compact) 2.dp else 6.dp, bottom = if (compact) 2.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Your account", onClick = onAccount)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (me != null) AvatarWithStatus(me, status, if (compact) 32.dp else 40.dp)
                else Icon(Icons2.Person, contentDescription = null, modifier = Modifier.size(if (compact) 32.dp else 40.dp))
                Column(Modifier.weight(1f, fill = false).padding(start = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            me?.displayName ?: "You",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            Icons.Filled.KeyboardArrowDown, contentDescription = null,
                            modifier = Modifier.padding(start = 2.dp).size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        c.prefs.customStatus.takeIf { it.isNotBlank() }
                            ?: me?.let { u -> c.activities[u.id]?.firstOrNull()?.let { activitySummary(it) } }
                            ?: statusLabel(status),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = { nav.push("mentions") }) {
                BadgedBox(badge = { if (mentions > 0) Badge { Text(if (mentions > 99) "99+" else mentions.toString()) } }) {
                    Icon(Icons2.Bell, contentDescription = "Notifications")
                }
            }
        }
    }
}

/** A rounded search field. With [onQuery] null it is a button that opens [onClick]. */
@Composable
private fun PanelSearch(
    modifier: Modifier,
    placeholder: String,
    query: String = "",
    onQuery: ((String) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier.height(if (LocalCompactLandscape.current) 36.dp else 40.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (onQuery != null) BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty() && onQuery != null) {
            IconButton(onClick = { onQuery("") }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
            }
        }
    }
}

// ---------- Chats ----------

@Composable
private fun ChatsPane(c: DiscordClient, nav: Nav, onMenu: (Channel) -> Unit) {
    val compact = LocalCompactLandscape.current
    var query by rememberSaveable { mutableStateOf("") }
    var newChat by remember { mutableStateOf(false) }
    if (newChat) PickFriendsSheet(c) { newChat = false }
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
    Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
            item(key = "head") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = if (compact) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Messages", style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { markEverythingRead(c) }) {
                        Icon(Icons.Filled.Check, contentDescription = "Mark all as read")
                    }
                    PluginHeaderButtons(c)
                    IconButton(onClick = { nav.push("friends") }) {
                        BadgedBox(badge = { if (incoming > 0) Badge { Text(incoming.toString()) } }) {
                            Icon(Icons2.People, contentDescription = "Friends")
                        }
                    }
                }
            }
            item(key = "search") {
                PanelSearch(Modifier.padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 4.dp).fillMaxWidth(), "Search", query, { query = it })
            }
            item(key = "chips") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 4.dp),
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
                val requests = c.messageRequests().size
                if (requests > 0) FilterChip(
                    selected = false,
                    onClick = { nav.push("requests") },
                    label = { Text("Requests · $requests") },
                    leadingIcon = { Icon(Icons2.Mail, contentDescription = null, modifier = Modifier.size(18.dp)) },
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
                    Box(Modifier.animateItem()) {
                    DmRow(c, ch, onClick = { nav.openChannel(ch.id) }, onLongClick = { onMenu(ch) })
                    }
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
        FloatingSurface(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp).height(56.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            onClick = { newChat = true },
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
            .padding(horizontal = 20.dp, vertical = 9.dp)
            .alpha(if (muted) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ch.type == ChannelType.DM && single != null) {
            AvatarWithStatus(single, c.presence[single.id]?.takeIf { it != "offline" }, 48.dp)
        } else {
            IconOrInitials(Cdn.groupIcon(ch), ch.title, 48.dp, LocalLook.current.avatarShape)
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
                if (pinned) Icon(Icons2.Pin, contentDescription = "Pinned", modifier = Modifier.padding(start = 6.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                if (muted) Icon(Icons2.BellOff, contentDescription = "Muted", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** Servers in a column down the left side. Long-press and drag to reorder; long-press alone for options. */
@Composable
private fun ServerRail(c: DiscordClient, nav: Nav, onGuildMenu: (String) -> Unit, onJoin: () -> Unit) {
    val listState = rememberLazyListState()
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val dragList = remember { mutableStateListOf<RailEntry>() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragMoved by remember { mutableFloatStateOf(0f) }
    val entries: List<RailEntry> = if (dragKey != null) dragList else c.railEntries()
    val onPlace: (String) -> Unit = { nav.place = it }

    val railWidth = if (LocalCompactLandscape.current) 60.dp else 72.dp
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.width(railWidth).fillMaxHeight(),
        state = listState,
        contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "dms") {
            val selected = nav.place == "@me"
            ServerTile(
                name = "Direct messages",
                selected = selected,
                unread = c.dmsUnread(),
                mentions = 0,
                muted = false,
                onClick = { nav.place = "@me" },
            ) { shape ->
                Box(
                    Modifier.size(48.dp).clip(shape)
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons2.Chat, contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        // Chats that mention you sit under the messages button, like Discord.
        val pinging = c.sortedDms().filter { c.mentions(it) > 0 && !c.isChannelMuted(it) }.take(5)
        items(pinging, key = { "dm:" + it.id }) { ch ->
            ServerTile(ch.title, selected = false, unread = false, mentions = c.mentions(ch), muted = false, onClick = { nav.openChannel(ch.id) }) { shape ->
                val single = ch.recipients.singleOrNull()
                if (ch.type == ChannelType.DM && single != null) Box(Modifier.size(48.dp).clip(CircleShape)) { Avatar(single, 48.dp) }
                else IconOrInitials(Cdn.groupIcon(ch), ch.title, 48.dp, shape)
            }
        }
        item(key = "divider") {
            Box(Modifier.padding(vertical = 2.dp).width(32.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(MaterialTheme.colorScheme.outlineVariant))
        }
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
        item(key = "add") {
            ServerTile("Add a server", selected = false, unread = false, mentions = 0, muted = false, onClick = onJoin) { shape ->
                Box(Modifier.size(48.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
    voice: Boolean = false,
    icon: @Composable (androidx.compose.ui.graphics.Shape) -> Unit,
) {
    val corners = LocalLook.current.serverCorners
    val corner by animateDpAsState(if (selected) corners.second else corners.first, label = "corner")
    val shape = RoundedCornerShape(corner)
    // The pill on the left edge: tall for the open server, a stub for unread ones.
    val pill by animateDpAsState(
        when {
            selected -> 36.dp
            unread && !muted -> 8.dp
            else -> 0.dp
        },
        label = "pill",
    )
    Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
        if (pill > 0.dp) Box(
            Modifier.align(Alignment.CenterStart).width(4.dp).height(pill)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(MaterialTheme.colorScheme.onSurface)
        )
        Box(
            Modifier.clip(shape).clickable(onClickLabel = name, onClick = onClick)
                .alpha(if (muted && !selected) 0.5f else 1f),
        ) { Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { icon(shape) } }
        val ring = MaterialTheme.colorScheme.surface
        if (mentions > 0) {
            Box(
                Modifier.align(Alignment.BottomEnd).offset(x = (-4).dp, y = 4.dp).clip(RoundedCornerShape(50)).background(ring).padding(3.dp)
            ) { CountBadge(mentions) }
        } else if (voice) {
            Box(
                Modifier.align(Alignment.BottomEnd).offset(x = (-6).dp, y = 4.dp).size(22.dp).clip(CircleShape).background(ring).padding(3.dp)
                    .clip(CircleShape).background(Online),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons2.Volume, contentDescription = "Voice chat going on", modifier = Modifier.size(11.dp), tint = Color.White) }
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
        voice = c.voiceStates.keys.any { it.startsWith(g.id + ":") },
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

/** The open server's name, counts, a search field and an invite button, under its banner if it has one. */
@Composable
private fun ServerHeader(c: DiscordClient, g: Guild, nav: Nav, top: androidx.compose.ui.unit.Dp, onGuildMenu: () -> Unit) {
    val banner = Cdn.guildBanner(g)
    val compact = LocalCompactLandscape.current
    val online = c.onlineCount(g.id)
    val sub = listOfNotNull(
        g.memberCount.takeIf { it > 0 }?.let { "%,d Members".format(it) },
        online?.takeIf { it > 0 }?.let { "%,d Online".format(it) },
        g.boosts.takeIf { it > 0 }?.let { if (it == 1) "1 Boost" else "$it Boosts" },
    ).joinToString(" • ")
    Column(Modifier.fillMaxWidth()) {
        if (banner != null && !compact) {
            AsyncImage(
                model = banner, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(96.dp + top).clickable { nav.serverInfo = g.id },
            )
        } else if (top > 0.dp) Spacer(Modifier.height(top))
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Server options", onClick = onGuildMenu)
                .padding(start = 16.dp, end = 12.dp, top = if (compact) 6.dp else 12.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                g.name, style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (sub.isNotEmpty()) Text(
            sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = if (compact) 4.dp else 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PanelSearch(Modifier.weight(1f), "Search", onClick = { nav.push("search/${g.id}") })
            PluginHeaderButtons(c)
            IconButton(onClick = { nav.serverInfo = g.id }) { Icon(Icons2.PersonAdd, contentDescription = "Invite people") }
        }
    }
}

internal fun isVoiceLike(c: Channel) = c.type == ChannelType.VOICE || c.type == ChannelType.STAGE

/** Channels in Discord's order: loose ones first, then each category with its channels. */
internal fun ordered(channels: List<Channel>): List<Pair<Channel?, List<Channel>>> {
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

internal val shownTypes = setOf(
    ChannelType.TEXT, ChannelType.ANNOUNCEMENT, ChannelType.VOICE, ChannelType.STAGE, ChannelType.FORUM, 16,
)


@Composable
internal fun ChannelList(c: DiscordClient, g: Guild, nav: Nav, top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp, onGuildMenu: () -> Unit, onMenu: (Channel) -> Unit) {
    val collapsed = remember(g.id) { mutableStateMapOf<String, Boolean>() }
    val hideNsfw = c.prefs.hideNsfw
    val picking = c.settingsFor(g.id)?.optInOnly == true
    val groups = ordered(
        c.visibleChannels(g).filter {
            (it.type == ChannelType.CATEGORY || (it.type in shownTypes && c.shownInBrowse(it))) && !(hideNsfw && it.nsfw)
        }
    ).filter { (cat, kids) -> cat == null || kids.isNotEmpty() || !picking }
    val current = nav.lastChannel[g.id]
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
        item(key = "header") { ServerHeader(c, g, nav, top, onGuildMenu) }
        if (c.rulesPending[g.id] == true) item(key = "rules") { RulesBanner(c, g.id) }
        item(key = "events") { EventsRow(c, g.id) }
        item(key = "gap") { Spacer(Modifier.height(6.dp)) }
        for ((cat, kids) in groups) {
            if (cat != null) {
                item(key = "cat-${cat.id}") {
                    val closed = collapsed[cat.id] == true
                    Row(
                        Modifier.fillMaxWidth().clickable { collapsed[cat.id] = !closed }
                            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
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
                            modifier = Modifier.weight(1f, fill = false),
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
                    val threads = c.threadsOf(ch).filter { c.isUnread(it) || c.mentions(it) > 0 || it.ownerId == c.me?.id || c.joinedThreads[it.id] == true }.take(5)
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
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).height(40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 10.dp)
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
        if (muted) Icon(Icons2.BellOff, contentDescription = "Muted", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!canSend && !isVoiceLike(ch) && !ch.isForum) {
            Icon(Icons.Filled.Lock, contentDescription = "Read only", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
        Icon(Icons2.Thread, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
