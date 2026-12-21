@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.alpha
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.MemberRow
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.Parse
import io.github.idea90.cordial.data.Permissions
import io.github.idea90.cordial.data.Relationship
import kotlinx.coroutines.launch

/** Where a message was sent, shown above it in lists like search and mentions. */
@Composable
private fun WhereLine(c: DiscordClient, m: Message) {
    val ch = c.channel(m.channelId)
    val g = c.guild(m.guildId ?: ch?.guildId)
    val where = when {
        ch == null -> "Unknown channel"
        ch.isDm -> ch.title
        g != null -> "${g.name} · #${ch.name}"
        else -> "#${ch.name}"
    }
    Text(
        where,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
    )
}

/** A message in a list; tapping it opens it in its channel. */
@Composable
private fun ResultItem(c: DiscordClient, m: Message, showWhere: Boolean = true) {
    val nav = LocalNav.current
    if (showWhere) WhereLine(c, m)
    MessageItem(
        c, m, grouped = false,
        onLongPress = { nav.openMessage(m.channelId, m.id) },
        onOpenImage = { nav.openMessage(m.channelId, m.id) },
        onReact = {},
        onClick = { nav.openMessage(m.channelId, m.id) },
    )
    HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun EndLoader(loading: Boolean, more: Boolean, onMore: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            more -> TextButton(onClick = onMore) { Text("Load more") }
        }
    }
}

// ---- Mentions inbox ----

@Composable
fun MentionsScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val items = remember { mutableStateListOf<Message>() }
    var loading by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val load = {
        if (!loading && more) {
            loading = true
            scope.launch {
                try {
                    val page = c.api { it.mentions(items.lastOrNull()?.id) }
                    c.rememberAll(page)
                    items.addAll(page.filter { p -> items.none { it.id == p.id } })
                    more = page.size >= 25
                    error = null
                } catch (e: Exception) {
                    error = c.errorText(e, "Couldn't load mentions")
                }
                loading = false
            }
        }
    }
    LaunchedEffect(Unit) { load() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Notifications", "Messages that mention you", onBack = { nav.back() })
        when {
            items.isEmpty() && loading -> CenterNote("", loading = true)
            items.isEmpty() && error != null -> CenterNote(error!!)
            items.isEmpty() -> CenterNote("Nothing yet. When someone @mentions you, it shows up here.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(items, key = { it.id }) { m -> ResultItem(c, m) }
                item { EndLoader(loading, more) { load() } }
            }
        }
    }
}

// ---- Search ----

@Composable
fun SearchScreen(c: DiscordClient, arg: String) {
    val nav = LocalNav.current
    val dm = arg.startsWith("@me")
    val channelId = if (dm) arg.substringAfter(':', "").ifBlank { null } else null
    val guildId = if (dm) null else arg
    val placeName = if (dm) channelId?.let { c.channel(it)?.title } ?: "Direct messages" else c.guild(guildId)?.name ?: "Server"
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    val results = remember { mutableStateListOf<Message>() }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun run(offset: Int) {
        if (submitted.isBlank() || loading) return
        if (dm && channelId == null) { note = "Open a conversation first, then search it from the top bar."; return }
        loading = true
        if (offset == 0) results.clear()
        scope.launch {
            try {
                val r = c.api { it.search(guildId, channelId, submitted, offset) }
                if (r == null) note = "Discord is still getting this search ready. Try again in a few seconds."
                else {
                    c.rememberAll(r.first)
                    results.addAll(r.first.filter { p -> results.none { it.id == p.id } })
                    total = r.second
                    note = if (r.second == 0) "Nothing found for \"$submitted\"." else null
                }
            } catch (e: Exception) {
                note = c.errorText(e, "Search failed")
            }
            loading = false
        }
    }
    LaunchedEffect(submitted) { if (submitted.isNotBlank()) run(0) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Search", placeName, onBack = { nav.back() })
        TextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            placeholder = { Text("Search messages") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submitted = query.trim(); if (submitted == query.trim()) run(0) }),
            shape = RoundedCornerShape(24.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        )
        Text(
            "Tip: from:name, in:channel and has:image work too.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        when {
            results.isEmpty() && loading -> CenterNote("", loading = true)
            results.isEmpty() -> CenterNote(note ?: "Type something and press search.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Text(
                        "$total results",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                items(results, key = { it.id }) { m -> ResultItem(c, m) }
                item { EndLoader(loading, results.size < total) { run(results.size) } }
            }
        }
    }
}

// ---- Pinned messages ----

@Composable
fun PinsScreen(c: DiscordClient, channelId: String) {
    val nav = LocalNav.current
    var pins by remember { mutableStateOf<List<Message>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(channelId) {
        try {
            val list = c.api { it.pins(channelId) }
            c.rememberAll(list)
            pins = list
        } catch (e: Exception) {
            error = c.errorText(e, "Couldn't load pins")
        }
    }
    val ch = c.channel(channelId)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Pinned messages", ch?.let { if (it.isDm) it.title else "#" + it.name }, onBack = { nav.back() })
        val list = pins
        when {
            error != null -> CenterNote(error!!)
            list == null -> CenterNote("", loading = true)
            list.isEmpty() -> CenterNote("Nothing is pinned here yet.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(list, key = { it.id }) { m -> ResultItem(c, m, showWhere = false) }
            }
        }
    }
}

// ---- Members ----

@Composable
fun MembersScreen(c: DiscordClient, channelId: String) {
    val nav = LocalNav.current
    val ch = c.channel(channelId)
    val gid = ch?.guildId
    val g = c.guild(gid)
    val listState = rememberLazyListState()
    LaunchedEffect(channelId) {
        if (gid != null && ch != null) c.subscribeMembers(gid, c.permissionChannel(ch).id)
    }
    val state = gid?.let { c.memberLists[it] }
    val nearEnd by remember { derivedStateOf { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= listState.layoutInfo.totalItemsCount - 10 } }
    LaunchedEffect(nearEnd, state?.rows?.size) {
        val s = state ?: return@LaunchedEffect
        if (nearEnd && gid != null && ch != null && s.rows.size < s.total + 20 && s.rows.isNotEmpty()) {
            c.subscribeMembers(gid, c.permissionChannel(ch).id, s.rows.size + 100)
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar(
            "Members",
            if (state != null) "${state.online} online · ${state.total} members" else g?.name,
            onBack = { nav.back() },
        )
        if (gid == null || g == null) { CenterNote("Member lists are for server channels."); return@Column }
        val rows = state?.rows
        if (rows == null) { CenterNote("", loading = true); return@Column }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            // Keyed by position: list updates can briefly hold the same person twice, and duplicate keys crash.
            items(rows.size, key = { i -> rows[i].let { r -> if (r is MemberRow.Person) "p${r.user.id}:$i" else "h" + (r as MemberRow.Header).id + i } }) { i ->
                when (val r = rows[i]) {
                    is MemberRow.Header -> {
                        val name = when (r.id) {
                            "online" -> "Online"
                            "offline" -> "Offline"
                            else -> c.roleName(r.id) ?: "Members"
                        }
                        Text(
                            "${name.uppercase()} — ${r.count}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                        )
                    }
                    is MemberRow.Person -> {
                        val color = c.roleColor(gid, r.user.id)
                        Row(
                            Modifier.fillMaxWidth().clickable { nav.openProfile(r.user.id, gid) }.padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarWithStatus(r.user, r.status, 36.dp)
                            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                Text(
                                    r.nick ?: r.user.displayName,
                                    fontWeight = FontWeight.Medium,
                                    color = if (color != 0) Color(0xFF000000 or color.toLong()) else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.then(if (r.status == "offline") Modifier.padding(0.dp) else Modifier),
                                )
                                c.customStatus[r.user.id]?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (r.user.bot) Text("BOT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

// ---- Threads and forums ----

private class ThreadPage(val threads: List<Channel>, val more: Boolean)

private suspend fun loadThreads(
    c: DiscordClient, channelId: String, guildId: String?, offset: Int, archived: Boolean,
    sortBy: String = "last_message_time", tags: List<String> = emptyList(),
): ThreadPage {
    val o = c.api { it.forumPosts(channelId, offset, archived, sortBy, tags) }
    val threads = Parse.run { o.optJSONArray("threads").mapObjects { channel(it, guildId) } }
    // The threads you're in come back as thread members.
    val me = c.me?.id
    o.optJSONArray("members")?.let { a ->
        c.markJoined((0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("user_id") == me }.map { it.optString("id") })
    }
    // Remember who started each post, so names show.
    val firsts = o.optJSONArray("first_messages")
    if (firsts != null) c.rememberAll(Parse.messages(firsts))
    return ThreadPage(threads, o.optBoolean("has_more"))
}

@Composable
private fun ThreadRowItem(c: DiscordClient, t: Channel, tags: Map<String, String>) {
    val nav = LocalNav.current
    val owner = t.ownerId?.let { c.user(it) }
    Surface(
        onClick = { nav.openChannel(t.id) },
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            if (t.appliedTags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                    for (id in t.appliedTags.take(3)) tags[id]?.let { name ->
                        Text(
                            name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (c.isUnread(t)) Dot(Modifier.padding(start = 8.dp))
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (owner != null) {
                    Avatar(owner, 18.dp)
                    Text(
                        c.nameIn(t.guildId, owner),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                Text(
                    (if (owner != null) " · " else "") + "${t.messageCount} messages" + (if (t.archived) " · archived" else ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ForumScreen(c: DiscordClient, channelId: String) {
    val nav = LocalNav.current
    val forum = c.channel(channelId)
    val tagNames = forum?.availableTags.orEmpty().associate { it.id to ((it.emojiName?.let { e -> "$e " } ?: "") + it.name) }
    val posts = remember { mutableStateListOf<Channel>() }
    var more by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var archived by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var newest by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun load(reset: Boolean) {
        // A reset (switching Active and Older) wins over a page still loading.
        if (loading && !reset) return
        loading = true
        if (reset) { posts.clear(); more = true; generation++ }
        val gen = generation
        scope.launch {
            try {
                val page = loadThreads(
                    c, channelId, forum?.guildId, posts.size, archived,
                    sortBy = if (newest) "creation_time" else "last_message_time",
                    tags = listOfNotNull(tag),
                )
                if (gen != generation) return@launch
                posts.addAll(page.threads.filter { p -> posts.none { it.id == p.id } })
                more = page.more
                error = null
            } catch (e: Exception) {
                if (gen == generation) error = c.errorText(e, "Couldn't load posts")
            }
            if (gen == generation) loading = false
        }
    }

    var posting by remember { mutableStateOf(false) }
    LaunchedEffect(channelId, archived, newest, tag) { load(true) }
    if (posting && forum != null) NewPostSheet(c, forum) { posting = false }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar(forum?.name ?: "Forum", forum?.topic?.replace('\n', ' '), onBack = { nav.back() }) {
            // Media channels need a picture on every post, which this sheet can't add yet.
            if (forum != null && forum.type == ChannelType.FORUM && c.can(forum, Permissions.SEND_MESSAGES)) {
                TextButton(onClick = { posting = true }) { Text("New post") }
            }
        }
        FlowRow(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(selected = !archived, onClick = { archived = false }, label = { Text("Active") })
            FilterChip(selected = archived, onClick = { archived = true }, label = { Text("Older") })
            FilterChip(selected = newest, onClick = { newest = !newest }, label = { Text(if (newest) "Newest first" else "Recent activity") })
            for ((id, name) in tagNames) {
                FilterChip(selected = tag == id, onClick = { tag = if (tag == id) null else id }, label = { Text(name) })
            }
        }
        val shown = posts.filter { tag == null || tag in it.appliedTags }
        when {
            shown.isEmpty() && loading -> CenterNote("", loading = true)
            shown.isEmpty() && error != null -> CenterNote(error!!)
            shown.isEmpty() -> CenterNote("No posts here yet.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(shown, key = { it.id }) { t -> ThreadRowItem(c, t, tagNames) }
                item { EndLoader(loading, more) { load(false) } }
            }
        }
    }
}

@Composable
fun ThreadsScreen(c: DiscordClient, channelId: String) {
    val nav = LocalNav.current
    val parent = c.channel(channelId)
    val active = parent?.let { c.threadsOf(it) }.orEmpty().filter { !it.archived }
    val older = remember { mutableStateListOf<Channel>() }
    var more by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun loadOlder() {
        if (loading) return
        loading = true
        scope.launch {
            try {
                val page = loadThreads(c, channelId, parent?.guildId, older.size, true)
                older.addAll(page.threads.filter { p -> older.none { it.id == p.id } })
                more = page.more
            } catch (e: Exception) {
                more = false
            }
            loading = false
        }
    }
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(channelId) { loadOlder() }
    if (creating && parent != null) CreateThreadDialog(c, parent, null) { creating = false }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Threads", parent?.let { "#" + it.name }, onBack = { nav.back() }) {
            if (parent != null && !parent.isThread &&
                (c.can(parent, Permissions.CREATE_PUBLIC_THREADS) || c.can(parent, Permissions.CREATE_PRIVATE_THREADS))
            ) {
                TextButton(onClick = { creating = true }) { Text("New thread") }
            }
        }
        if (active.isEmpty() && older.isEmpty() && !loading) { CenterNote("No threads in this channel."); return@Column }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (active.isNotEmpty()) {
                item { SectionLabel("Active") }
                items(active, key = { "a" + it.id }) { t -> ThreadRowItem(c, t, emptyMap()) }
            }
            if (older.isNotEmpty()) {
                item { SectionLabel("Archived") }
                items(older, key = { "o" + it.id }) { t -> ThreadRowItem(c, t, emptyMap()) }
            }
            item { EndLoader(loading, more) { loadOlder() } }
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp),
    )
}

// ---- Friends ----

@Composable
fun FriendsScreen(c: DiscordClient) {
    val nav = LocalNav.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    val friends = c.friends()
    val pending = c.relationships.filter { it.type == 3 || it.type == 4 }.sortedBy { it.type }
    val blocked = c.relationships.filter { it.type == 2 }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Friends", onBack = { nav.back() }) {
            TextButton(onClick = { adding = true }) { Text("Add friend") }
        }
        PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface) {
            val online = friends.count { (c.presence[it.id] ?: "offline") != "offline" }
            listOf("Online ($online)", "All", "Pending" + if (pending.any { it.type == 3 }) " (${pending.count { it.type == 3 }})" else "", "Blocked")
                .forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1) }) }
        }
        val list: List<Relationship> = when (tab) {
            0 -> friends.filter { (c.presence[it.id] ?: "offline") != "offline" }
            // Online friends first, like the member list, so the ones you can reach now are on top.
            1 -> friends.sortedBy { if ((c.presence[it.id] ?: "offline") == "offline") 1 else 0 }
            2 -> pending
            else -> blocked
        }
        if (list.isEmpty()) {
            CenterNote(
                when (tab) {
                    0 -> "None of your friends are online right now."
                    1 -> "No friends yet. Add someone by their username."
                    2 -> "No friend requests."
                    else -> "You haven't blocked anyone."
                }
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(list, key = { it.id }) { r -> FriendRow(c, r) }
        }
    }
    if (adding) AddFriendDialog(c) { adding = false }
}

@Composable
private fun FriendRow(c: DiscordClient, r: Relationship) {
    val nav = LocalNav.current
    val status = c.presence[r.id] ?: "offline"
    Row(
        Modifier.fillMaxWidth().clickable { nav.openProfile(r.id, null) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarWithStatus(r.user, status, 40.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                r.nickname ?: r.user.displayName, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                when (r.type) {
                    3 -> "Wants to be your friend"
                    4 -> "Request sent"
                    2 -> "@" + r.user.username
                    else -> c.customStatus[r.id] ?: statusLabel(status)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        val tonal = IconButtonDefaults.iconButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        when (r.type) {
            1 -> IconButton(onClick = { c.openDm(r.id) { id -> nav.openChannel(id) } }, colors = tonal) {
                Icon(Icons2.Chat, contentDescription = "Message")
            }
            3 -> {
                IconButton(onClick = { c.relationship(r.id, "accept") }, colors = tonal) { Icon(Icons.Filled.Check, contentDescription = "Accept") }
                IconButton(onClick = { c.relationship(r.id, "remove") }, colors = tonal) { Icon(Icons.Filled.Close, contentDescription = "Decline") }
            }
            4 -> IconButton(onClick = { c.relationship(r.id, "remove") }, colors = tonal) { Icon(Icons.Filled.Close, contentDescription = "Cancel request") }
            2 -> TextButton(onClick = { c.relationship(r.id, "remove") }) { Text("Unblock") }
        }
    }
}

@Composable
private fun AddFriendDialog(c: DiscordClient, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add a friend") },
        text = {
            Column {
                Text("Type their Discord username.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = name, onValueChange = { name = it.trim().removePrefix("@") }, singleLine = true,
                    label = { Text("Username") }, modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = name.length >= 2 && !busy, onClick = {
                busy = true
                c.addFriend(name) { ok -> busy = false; if (ok) { c.notice = "Friend request sent to $name."; onClose() } }
            }) { Text(if (busy) "Sending…" else "Send request") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

// ---- Settings ----

@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val p = c.prefs
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val compact = LocalCompactLandscape.current
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = if (compact) 2.dp else 4.dp)) {
            IconButton(onClick = { nav.back() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Text(
                    "Settings",
                    style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 24.dp, top = if (compact) 4.dp else 8.dp, bottom = if (compact) 8.dp else 16.dp),
                )
            }
            item {
                val me = c.me
                Surface(
                    onClick = { nav.push("me") },
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (me != null) AvatarWithStatus(me, p.status, 60.dp)
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(
                                me?.displayName ?: "You",
                                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                me?.let { "@" + it.username } ?: "",
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "View and edit your profile",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }

            item {
                SettingsGroup("Account") {
                    NiceRow(Icons2.Person, "Account", "Username, email, password and two-factor.", SetTone.Primary) { nav.push("account") }
                    NiceRow(Icons2.Shield, "Privacy & safety", "Who can DM you or add you, and content filters.", SetTone.Primary) { nav.push("privacy") }
                    NiceRow(Icons2.Phone, "Devices", "Everywhere you're signed in.", SetTone.Primary) { nav.push("devices") }
                    NiceRow(Icons2.Link, "Connections", "Spotify, Steam, GitHub and more on your profile.", SetTone.Primary) { nav.push("connections") }
                }
            }

            item {
                SettingsGroup("Calls") {
                    NiceRow(Icons2.Mic, "Voice & calls", "Mic test, sensitivity, push to talk and sounds.", SetTone.Secondary) { nav.push("voice") }
                }
            }

            item {
                SettingsGroup("Activity") {
                    var back by remember { mutableIntStateOf(0) }
                    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { back++ }
                    val access = remember(back) { io.github.idea90.cordial.notify.NowPlaying.hasAccess(context) }
                    val np = io.github.idea90.cordial.notify.NowPlaying.track
                    NiceSwitch(
                        Icons2.Volume, "Share what you're listening to",
                        when {
                            !p.shareListening -> "Show songs playing on this phone as \"Listening to\" on your profile."
                            !access -> "Needs notification access, once. Tap to allow it."
                            np != null -> "Now: ${np.title}" + (np.artist?.let { " by $it" } ?: "") + " (${np.app})"
                            else -> "On. Works with any music app; nothing is playing right now."
                        },
                        p.shareListening && access, if (p.shareListening && !access) SetTone.Error else SetTone.Secondary,
                    ) { on ->
                        p.setShareListening(on)
                        if (on && !access) io.github.idea90.cordial.notify.NowPlaying.openAccessSettings(context)
                        c.nowPlayingChanged()
                    }
                    val usage = remember(back) { io.github.idea90.cordial.notify.GameWatch.hasAccess(context) }
                    val game = io.github.idea90.cordial.notify.GameWatch.game
                    NiceSwitch(
                        Icons2.Extension, "Share the game you're playing",
                        when {
                            !p.shareGames -> "Show games open on this phone, like Roblox, as \"Playing\" on your profile."
                            !usage -> "Needs usage access, once. Tap to allow it."
                            game != null -> "Now: ${game.name}"
                            else -> "On. Shows Roblox and other games while they're open."
                        },
                        p.shareGames && usage, if (p.shareGames && !usage) SetTone.Error else SetTone.Secondary,
                    ) { on ->
                        p.setShareGames(on)
                        if (on && !usage) io.github.idea90.cordial.notify.GameWatch.openAccessSettings(context)
                        c.nowPlayingChanged()
                    }
                    val phoneDnd = io.github.idea90.cordial.notify.NowPlaying.dnd
                    NiceSwitch(
                        Icons2.Moon, "Match phone's Do Not Disturb",
                        when {
                            !p.syncDnd -> "Set Discord to Do Not Disturb while your phone is, and back after."
                            !access -> "Needs notification access, once. Tap to allow it."
                            phoneDnd == true -> "On. Your phone is in Do Not Disturb now."
                            else -> "On. Your status goes back to what it was when Do Not Disturb ends."
                        },
                        p.syncDnd && access, if (p.syncDnd && !access) SetTone.Error else SetTone.Secondary,
                    ) { on ->
                        p.setSyncDnd(on)
                        if (on && !access) io.github.idea90.cordial.notify.NowPlaying.openAccessSettings(context)
                    }
                    if (p.shareListening) {
                        var appIdDialog by remember { mutableStateOf(false) }
                        NiceRow(
                            Icons2.Palette, "Album art",
                            if (p.activityAppId.isBlank()) "Off. Discord needs your own app ID to show covers. Tap to add one."
                            else "On, with app ${p.activityAppId}.",
                            SetTone.Secondary,
                        ) { appIdDialog = true }
                        if (p.activityAppId.isNotBlank()) NiceSwitch(
                            Icons2.Eye, "Find covers online",
                            "When the music app doesn't give a picture, look the song up in iTunes and Deezer, or upload the music app's own picture to a temporary image host (litterbox.catbox.moe, deleted after 3 days). Sends the song's name or cover to them.",
                            p.artLookup, SetTone.Secondary,
                        ) { p.setArtLookup(it); c.nowPlayingChanged() }
                        if (appIdDialog) TextFieldDialog(
                            "Discord app ID", "Application ID", p.activityAppId, max = 20,
                            note = "Open discord.com/developers/applications, tap New Application, give it any name, " +
                                "then copy the Application ID from General Information. Leave empty to turn covers off.",
                            onClose = { appIdDialog = false },
                        ) { v ->
                            val id = v.filter(Char::isDigit)
                            if (v.isNotBlank() && id.length < 15) c.notice = "That doesn't look like an app ID. It's a long number."
                            else { p.setActivityAppId(id); c.nowPlayingChanged() }
                        }
                    }
                }
            }

            item {
                SettingsGroup("Notifications") {
                    NiceSwitch(Icons2.Bell, "Notifications", "A quiet connection stays open, so messages arrive without Google services.", p.notifications, SetTone.Secondary) {
                        p.setNotifications(it)
                    }
                    NiceSwitch(Icons2.Volume, "Sound", "Play a sound for new messages.", p.notifySound, SetTone.Secondary, enabled = p.notifications) { p.setNotifySound(it) }
                    var editing by remember { mutableStateOf(false) }
                    NiceRow(
                        Icons2.At, "Alert words",
                        if (p.keywords.isEmpty()) "Get notified when someone says a word you pick." else p.keywords.joinToString(", "),
                        SetTone.Secondary,
                    ) { editing = true }
                    if (editing) KeywordsDialog(p.keywords, onSave = { p.setKeywords(it); editing = false }, onClose = { editing = false })
                    NiceSwitch(
                        Icons2.Alarm, "Quiet hours",
                        "No sound from ${minutesLabel(p, p.quietFrom)} to ${minutesLabel(p, p.quietTo)}.",
                        p.quietHours, SetTone.Secondary, enabled = p.notifications,
                    ) { p.setQuietHours(it) }
                    if (p.quietHours && p.notifications) {
                        NiceRow(Icons2.Alarm, "Quiet from", null, SetTone.Secondary, value = minutesLabel(p, p.quietFrom)) {
                            pickTime(context, p, p.quietFrom) { p.setQuietHours(true, from = it) }
                        }
                        NiceRow(Icons2.Alarm, "Quiet until", null, SetTone.Secondary, value = minutesLabel(p, p.quietTo)) {
                            pickTime(context, p, p.quietTo) { p.setQuietHours(true, to = it) }
                        }
                    }
                    // Read again each time you come back from Android's settings, so the line stays true.
                    var resumes by remember { mutableIntStateOf(0) }
                    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { resumes++ }
                    val pm = context.getSystemService(PowerManager::class.java)
                    val free = remember(resumes) { pm?.isIgnoringBatteryOptimizations(context.packageName) == true }
                    NiceRow(
                        Icons2.Battery, "Battery",
                        if (free) "Librecord can run in the background. Good." else "Android may stop Librecord in the background. Tap to allow it.",
                        if (free) SetTone.Secondary else SetTone.Error,
                    ) {
                        runCatching {
                            context.startActivity(
                                if (free) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))
                            )
                        }
                    }
                }
            }

            item {
                SettingsGroup("Look and feel") {
                    NiceRow(Icons2.Palette, "Appearance", "Theme, accent colour, font, layout and shapes.", SetTone.Tertiary) { nav.push("appearance") }
                    run {
                        val on = p.plugins.active.size
                        NiceRow(
                            Icons2.Extension, "Plugins",
                            if (on == 0) "Add themes, looks and text shortcuts without changing the app." else "$on on. Themes, looks and text shortcuts.",
                            SetTone.Tertiary,
                        ) { nav.push("plugins") }
                    }
                    NiceSwitch(Icons2.Link, "Link previews", "Embeds, YouTube videos and link cards.", p.showEmbeds, SetTone.Tertiary) { p.setShowEmbeds(it) }
                    NiceSwitch(Icons2.Gif, "Play GIFs", "GIFs, animated emoji and stickers play on their own.", p.autoplayGifs, SetTone.Tertiary) {
                        p.setAutoplayGifs(it)
                        // Pictures already loaded keep moving (or not) until they're loaded again.
                        coil.Coil.imageLoader(context).memoryCache?.clear()
                    }
                    NiceChoice(
                        Icons2.Download, "Data saver", "Smaller pictures and no auto-playing GIFs.", SetTone.Tertiary,
                        listOf("off" to "Off", "mobile" to "On mobile data", "always" to "Always"), p.dataSaver,
                    ) { p.setDataSaver(it) }
                }
            }

            item {
                SettingsGroup("Chat") {
                    NiceSwitch(Icons2.Edit, "Show that I'm typing", "Others see \"typing…\" while you write.", p.sendTyping, SetTone.Primary) { p.setSendTyping(it) }
                    NiceSwitch(Icons2.EyeOff, "Hide media", "Pictures and GIFs stay blurred until you tap them.", p.hideMedia, SetTone.Primary) { p.setHideMedia(it) }
                    NiceSwitch(Icons2.Shield, "Hide 18+ channels", "Leaves age-restricted channels out of the list.", p.hideNsfw, SetTone.Primary) { p.setHideNsfw(it) }
                }
            }

            item {
                SettingsGroup("Security") {
                    var setting by remember { mutableStateOf(false) }
                    NiceRow(
                        Icons2.Lock,
                        if (p.hasLock) "Change PIN" else "App lock",
                        if (p.hasLock) "Librecord asks for your PIN when you open it." else "Ask for a PIN when you open Librecord.",
                        SetTone.Secondary,
                    ) { setting = true }
                    if (setting) SetPinDialog(onSave = { p.setPin(it); setting = false; c.notice = "App lock is on." }, onClose = { setting = false })
                    if (p.hasLock) {
                        val bioOk = remember { canUseBiometric(context) }
                        NiceSwitch(
                            Icons2.Key, "Unlock with fingerprint",
                            if (bioOk) "Use your fingerprint or face instead of the PIN." else "Set up a fingerprint in Android's settings first.",
                            p.lockBiometric, SetTone.Secondary, enabled = bioOk,
                        ) { p.setLockBiometric(it) }
                        NiceChoice(
                            Icons2.Alarm, "Lock again", "After Librecord has been in the background.", SetTone.Secondary,
                            listOf(0 to "Right away", 60 to "After 1 minute", 300 to "After 5 minutes", 1800 to "After 30 minutes"), p.lockDelay,
                        ) { p.setLockDelay(it) }
                        NiceRow(Icons2.Lock, "Turn off app lock", null, SetTone.Error) { p.setPin(null) }
                    }
                }
            }

            item {
                Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Librecord", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Version ${appVersion(context)} · not made by Discord",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun appVersion(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""

internal fun use24(context: android.content.Context, p: io.github.idea90.cordial.data.Prefs): Boolean = when (p.clock) {
    "12" -> false
    "24" -> true
    else -> android.text.format.DateFormat.is24HourFormat(context)
}

@Composable
private fun minutesLabel(p: io.github.idea90.cordial.data.Prefs, m: Int): String {
    val t = java.time.LocalTime.of(m / 60, m % 60)
    val fmt = if (use24(LocalContext.current, p)) "HH:mm" else "h:mm a"
    return t.format(java.time.format.DateTimeFormatter.ofPattern(fmt))
}

private fun pickTime(context: android.content.Context, p: io.github.idea90.cordial.data.Prefs, m: Int, onPick: (Int) -> Unit) {
    android.app.TimePickerDialog(context, { _, h, min -> onPick(h * 60 + min) }, m / 60, m % 60, use24(context, p)).show()
}

@Composable
private fun KeywordsDialog(start: List<String>, onSave: (List<String>) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(start.joinToString(", ")) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Alert words") },
        text = {
            Column {
                Text(
                    "Separate words with commas. Whole words only, upper or lower case.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(text, { text = it }, placeholder = { Text("release, giveaway") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() })
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
internal fun SwitchRow(title: String, sub: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = sub?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled) { onChange(!checked) },
    )
}

@Composable
internal fun SettingRow(title: String, sub: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = sub?.let { { Text(it) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
