@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.Permissions
import kotlinx.coroutines.delay
import java.io.File
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.widthIn
import io.github.idea90.cordial.data.idCompare
import androidx.compose.ui.draw.paint
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.net.Gateway
import io.github.idea90.cordial.net.Upload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_UPLOAD = 10L * 1024 * 1024
private const val MAX_FILES = 10


/** NSFW channels you said yes to in this run of the app. */
private val nsfwOk = HashSet<String>()

/** One row in the message list, newest first because the list grows upward. */
private sealed class Row2 {
    abstract val key: String
    data class Msg(val m: Message, val grouped: Boolean) : Row2() { override val key get() = "m" + m.id }
    data class Day(val ts: String, val id: String) : Row2() { override val key get() = "d$id" }
    data class NewLine(val id: String) : Row2() { override val key get() = "new$id" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(c: DiscordClient, channelId: String, onBack: () -> Unit) {
    val channel = c.channel(channelId)
    if (channel != null && channel.nsfw && channelId !in nsfwOk) {
        var ok by remember { mutableStateOf(false) }
        if (!ok) {
            Column(Modifier.fillMaxSize()) {
                BackBar("#" + channel.name, onBack = onBack)
                Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("This channel is marked 18+", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "It may have content that's not suitable for everyone.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onBack) { Text("Go back") }
                        Button(onClick = { nsfwOk.add(channelId); ok = true }) { Text("Continue") }
                    }
                }
            }
            return
        }
    }
    ChatContent(c, channelId, channel, onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatContent(c: DiscordClient, channelId: String, channel: Channel?, onBack: () -> Unit) {
    val nav = LocalNav.current
    val compact = LocalCompactLandscape.current
    val messages = c.messagesOf(channelId)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    // Each chat starts fresh at its newest message, not where the last chat was scrolled to.
    val listState = remember(channelId) { androidx.compose.foundation.lazy.LazyListState() }
    // True while the list should stay on the newest message: from opening the chat until you
    // scroll up, and again once you scroll back down.
    var stick by remember(channelId) { mutableStateOf(c.highlight[channelId] == null) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            if (it is androidx.compose.foundation.interaction.DragInteraction.Start) stick = false
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.firstVisibleItemIndex }.collect { (moving, i) ->
            if (!moving && i == 0) stick = true
        }
    }

    var text by rememberSaveable(channelId) { mutableStateOf(c.prefs.drafts[channelId].orEmpty()) }
    var replyTo by remember(channelId) { mutableStateOf<Message?>(null) }
    var editing by remember(channelId) { mutableStateOf<Message?>(null) }
    val uploads = remember(channelId) { mutableStateListOf<Upload>() }
    var actionsFor by remember { mutableStateOf<Message?>(null) }
    var confirmDelete by remember { mutableStateOf<Message?>(null) }
    var remindFor by remember { mutableStateOf<Message?>(null) }
    var scheduling by remember { mutableStateOf(false) }
    var threadFrom by remember { mutableStateOf<Message?>(null) }
    var forwardFor by remember { mutableStateOf<Message?>(null) }
    var command by remember { mutableStateOf<io.github.idea90.cordial.data.CommandEntry?>(null) }
    var viewImage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(viewImage != null) {
        if (viewImage != null) io.github.idea90.cordial.CrashLog.mark("image viewer opened")
    }
    var picker by remember { mutableStateOf(false) }
    var reactPicker by remember { mutableStateOf<Message?>(null) }
    var superPicker by remember { mutableStateOf<Message?>(null) }
    var channelMenu by remember { mutableStateOf(false) }
    var confirmCall by remember(channelId) { mutableStateOf(false) }
    val startCall = rememberCallStarter(c)
    // A call may already be going on here.
    LaunchedEffect(channelId, c.ready) { if (c.ready) c.checkCall(channelId) }
    var flashId by remember { mutableStateOf<String?>(null) }
    val recorder = remember { VoiceRecorder(context.applicationContext) }
    var recording by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf(0f) }
    var recSeconds by remember { mutableIntStateOf(0) }

    // Keep unsent text as a draft for this channel.
    val latestText by rememberUpdatedState(text)
    val latestEditing by rememberUpdatedState(editing)
    LaunchedEffect(channelId, text) {
        delay(400)
        if (editing == null) c.prefs.setDraft(channelId, text)
    }
    DisposableEffect(channelId) {
        onDispose { if (latestEditing == null) c.prefs.setDraft(channelId, latestText) }
    }
    // Text and files another app shared, once you picked this chat for them.
    LaunchedEffect(channelId, ShareInbox.target) {
        if (ShareInbox.target != channelId) return@LaunchedEffect
        val shared = ShareInbox.text
        val uris = ShareInbox.uris
        ShareInbox.clear()
        if (!shared.isNullOrBlank()) text = if (text.isBlank()) shared else text.trimEnd() + "\n" + shared
        for (uri in uris) {
            val up = withContext(Dispatchers.IO) { readUpload(context, uri) }
            when {
                up == null -> c.notice = "Couldn't read a shared file."
                up.bytes.size > MAX_UPLOAD -> c.notice = "${up.name} is over 10 MB, Discord's limit."
                else -> uploads.add(up)
            }
        }
    }
    // Where you stopped reading when you opened the channel, for the "New" line.
    val unreadFrom = remember(channelId) { c.channel(channelId)?.let { if (c.isUnread(it)) c.readState[channelId] else null } }

    DisposableEffect(channelId) {
        c.openChannelId = channelId
        // Opening a chat goes to its newest messages, even if you left it reading old ones,
        // unless it was opened at one message (a reply, link, search or pin).
        if (c.highlight[channelId] == null && c.hasNewer[channelId] == true) c.jumpToPresent(channelId)
        else c.loadMessages(channelId)
        // Only the kind of chat goes in the freeze trail, never its name.
        val kind = c.channel(channelId)?.let { ch ->
            when {
                ch.isDm -> if (ch.type == ChannelType.GROUP_DM) "group chat" else "direct message"
                ch.isThread -> "thread"
                else -> "server channel"
            }
        } ?: "chat"
        io.github.idea90.cordial.CrashLog.mark("$kind opened, ${c.messagesOf(channelId).size} messages already loaded")
        onDispose {
            io.github.idea90.cordial.CrashLog.mark("$kind closed")
            if (c.openChannelId == channelId) c.openChannelId = null
            recorder.cancel()
        }
    }

    val addFiles: (List<Uri>) -> Unit = { uris ->
        scope.launch {
            for (uri in uris.take((MAX_FILES - uploads.size).coerceAtLeast(0))) {
                val up = withContext(Dispatchers.IO) { readUpload(context, uri) }
                when {
                    up == null -> c.notice = "Couldn't read that file."
                    up.bytes.size > MAX_UPLOAD -> c.notice = "${up.name} is over 10 MB, Discord's limit."
                    else -> uploads.add(up)
                }
            }
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris: List<Uri> -> addFiles(uris) }
    var gallery by remember { mutableStateOf(false) }
    var polling by remember { mutableStateOf(false) }
    var slowUntil by remember(channelId) { mutableStateOf(0L) }

    var photoUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = photoUri
        if (ok && uri != null) scope.launch {
            val up = withContext(Dispatchers.IO) { readUpload(context, uri) }
            if (up != null) uploads.add(Upload("photo-${System.currentTimeMillis() / 1000}.jpg", "image/jpeg", up.bytes))
        }
    }
    val openCamera = {
        runCatching {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val f = File(dir, "photo-${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
            photoUri = uri
            camera.launch(uri)
        }.onFailure { c.notice = "Couldn't open the camera." }
    }

    val startRecording = {
        if (recorder.start()) { recording = true } else c.notice = "Couldn't start recording."
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else c.notice = "Librecord needs the microphone to record voice messages."
    }
    LaunchedEffect(recording) {
        while (recording) {
            level = recorder.sample()
            recSeconds = recorder.seconds.toInt()
            if (recorder.seconds >= 600) break
            delay(100)
        }
    }

    // Rows for the list, newest first, with a date line above each day's first message.
    val rows = run {
        val out = ArrayList<Row2>(messages.size + 8)
        val seen = HashSet<String>()
        for (i in messages.indices.reversed()) {
            val m = messages[i]
            // A message can briefly be in the list twice (a send racing the gateway); show it once.
            if (!seen.add(m.id)) continue

            val prev = messages.getOrNull(i - 1)
            val firstNew = unreadFrom != null && prev != null && idCompare(m.id, unreadFrom) > 0 && idCompare(prev.id, unreadFrom) <= 0
            out.add(Row2.Msg(m, groupsWith(prev, m) && !firstNew))
            if (firstNew) out.add(Row2.NewLine(m.id))
            if (prev == null || !Format.sameDay(prev.timestamp, m.timestamp)) out.add(Row2.Day(m.timestamp, m.id))
        }
        out
    }

    // Messages that come in while you're here rise into place, once each. Your own did when you sent it.
    val atOpen = remember(channelId) { mutableStateOf<String?>(null) }
    val risen = remember(channelId) { HashSet<String>() }
    LaunchedEffect(channelId, messages.isEmpty()) { if (atOpen.value == null) atOpen.value = messages.lastOrNull()?.id }
    fun rises(m: Message): Boolean {
        val from = atOpen.value ?: return false
        if (m.author.id == c.me?.id && !m.pending) return false
        return (m.pending || idCompare(m.id, from) > 0) && risen.add(m.id)
    }

    // Load older messages near the top, newer ones near the bottom when viewing the past.
    LaunchedEffect(channelId) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 6
        }.distinctUntilChanged().collect { nearTop ->
            if (nearTop) c.loadOlder(channelId)
        }
    }
    LaunchedEffect(channelId) {
        snapshotFlow { listState.firstVisibleItemIndex <= 3 }.distinctUntilChanged().collect { nearBottom ->
            if (nearBottom && c.hasNewer[channelId] == true) c.loadNewer(channelId)
        }
    }

    // Jump to a message someone opened (reply, link, search, pin), then flash it.
    val target = c.highlight[channelId]
    LaunchedEffect(target, rows.size) {
        val id = target ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it is Row2.Msg && it.m.id == id }
        if (index >= 0) {
            stick = false
            listState.scrollToItem(index, -200)
            flashId = id
            c.highlight.remove(channelId)
            delay(2000)
            if (flashId == id) flashId = null
        }
    }

    // Follow new messages when already at the bottom.
    val newest = messages.lastOrNull()?.id
    // Messages fetched on opening land below the cached ones; without this the list would stay on
    // the old message it showed first.
    LaunchedEffect(newest, rows.size) {
        if (c.hasNewer[channelId] == true || c.highlight[channelId] != null) return@LaunchedEffect
        val i = listState.firstVisibleItemIndex
        if (stick && i > 2) listState.scrollToItem(0)
        else if (stick || i <= 2) listState.animateScrollToItem(0)
    }

    val title = when {
        channel == null -> "Channel"
        channel.isDm -> channel.title
        else -> channel.name
    }
    val prefix = if (channel != null && !channel.isDm && !channel.isThread) "# " else if (channel?.isThread == true) "" else "@ "
    val isGuildText = channel != null && !channel.isDm

    val density = LocalDensity.current
    var topSpace by remember { mutableStateOf(0.dp) }
    var bottomSpace by remember { mutableStateOf(0.dp) }

    val chatTone = if (channel != null && !channel.isDm) rememberTone(c, channel.guildId) else null
    androidx.compose.runtime.CompositionLocalProvider(LocalChatTone provides chatTone) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxSize().imePadding()) {
            // Messages run the full height and slide under the floating bars.
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize().then(wallpaperModifier(c)),
                contentPadding = PaddingValues(top = topSpace + 4.dp, bottom = bottomSpace + 8.dp),
            ) {
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            is Row2.Msg -> Box(Modifier.riseIn(remember(row.key) { rises(row.m) })) { MessageItem(
                                c, row.m, row.grouped,
                                onLongPress = { actionsFor = row.m },
                                onOpenImage = { viewImage = it },
                                onReact = { r -> if (!row.m.pending) c.toggleReaction(row.m, r.apiKey) },
                                highlighted = flashId == row.m.id,
                                onSwipeReply = if (row.m.pending || row.m.failed || (channel != null && !c.canSend(channel))) null else {
                                    { editing = null; replyTo = row.m }
                                },
                                onSwipeBack = onBack,
                            ) }
                            is Row2.Day -> DayDivider(row.ts)
                            is Row2.NewLine -> NewDivider()
                        }
                    }
                    item(key = "top") {
                        when {
                            c.loading[channelId] == true -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                            c.hasMore[channelId] == false -> ChatIntro(c, channel, title)
                        }
                    }
                }

            // Keeps the clock and battery readable over messages.
            val surface = MaterialTheme.colorScheme.surface
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .height(with(density) { WindowInsets.statusBars.getTop(density).toDp() } + 10.dp)
                    .background(Brush.verticalGradient(listOf(surface, surface.copy(alpha = 0.85f), surface.copy(alpha = 0f)))),
            )
            // Server channels: a big header in the server's colour.
            if (channel != null && !channel.isDm) {
                ChannelHeader(
                    c, channel, title, onBack,
                    onMenu = { channelMenu = true },
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .onSizeChanged { topSpace = with(density) { it.height.toDp() } },
                )
            } else
            // Floating top bar.
            Column(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .onSizeChanged { topSpace = with(density) { it.height.toDp() } }
                    .statusBarsPadding(),
            ) {
                FloatingSurface(
                    Modifier.padding(start = 8.dp, end = 8.dp, top = if (compact) 4.dp else 6.dp).fillMaxWidth().height(if (compact) 48.dp else 62.dp),
                    shape = RoundedCornerShape(if (compact) 24.dp else 31.dp),
                ) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        val dmWith = channel?.takeIf { it.type == ChannelType.DM }?.recipients?.firstOrNull()
                        if (dmWith != null) {
                            AvatarWithStatus(
                                dmWith, c.presence[dmWith.id] ?: "offline", if (compact) 30.dp else 36.dp,
                                Modifier.padding(end = if (compact) 8.dp else 10.dp).clickable { nav.openProfile(dmWith.id, null) },
                            )
                        }
                        Box(Modifier.weight(1f).padding(start = 2.dp)) {
                            Column(Modifier.clickable(enabled = channel?.type == ChannelType.DM) {
                                channel?.recipients?.firstOrNull()?.let { nav.openProfile(it.id, null) }
                            }) {
                                Text(
                                    if (channel?.type == ChannelType.GROUP_DM || dmWith != null) title else prefix + title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val sub = when {
                                    channel?.type == ChannelType.DM -> channel.recipients.firstOrNull()?.let { statusLabel(c.presence[it.id]) + (c.customStatus[it.id]?.let { s -> " · $s" } ?: "") }
                                    channel?.isThread == true -> channel.parentId?.let { c.channel(it)?.name }?.let { "Thread in #$it" }
                                    else -> channel?.topic?.takeIf { it.isNotBlank() } ?: c.guild(channel?.guildId)?.name
                                }
                                if (!sub.isNullOrBlank()) {
                                    Text(
                                        sub.replace('\n', ' '),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (channel?.type == io.github.idea90.cordial.data.ChannelType.VOICE) {
                            // Join opens the call screen; already in this call, it just reopens it.
                            IconButton(onClick = {
                                c.voice.join(channel.guildId, channel.id)
                                c.voice.screenOpen = true
                            }) { Icon(Icons2.Volume, contentDescription = "Join voice", tint = MaterialTheme.colorScheme.primary) }
                        }
                        if (channel?.isDm == true) {
                            val going = c.voiceIn(channel.id).isNotEmpty()
                            IconButton(onClick = {
                                // Joining a call that's going on rings nobody; starting one does, so ask first.
                                if (going) { startCall(channel.id); c.voice.screenOpen = true } else confirmCall = true
                            }) {
                                Icon(Icons2.Call, contentDescription = if (going) "Join call" else "Call", tint = if (going) TalkGreen else androidx.compose.material3.LocalContentColor.current)
                            }
                        }
                        IconButton(onClick = { nav.push("search/" + (channel?.guildId ?: "@me:$channelId")) }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = { nav.push("pins/$channelId") }) { Icon(Icons2.Pin, contentDescription = "Pinned messages") }
                        if (isGuildText) {
                            IconButton(onClick = { nav.push("members/$channelId") }) { Icon(Icons2.People, contentDescription = "Members") }
                        }
                        if (channel != null) {
                            IconButton(onClick = { channelMenu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                        }
                    }
                }
                if (c.state != Gateway.State.CONNECTED) {
                    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp).clip(RoundedCornerShape(12.dp))) { ConnectionBar(c.state) }
                }
            }

            // Jump up to the first unread message when it's above the screen.
            val newIndex = rows.indexOfFirst { it is Row2.NewLine }
            val lastVisible by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 } }
            if (newIndex >= 0 && lastVisible < newIndex) {
                FloatingSurface(
                    Modifier.align(Alignment.TopCenter).padding(top = topSpace + 8.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = { scope.launch { listState.animateScrollToItem(newIndex) } },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("New messages above", style = MaterialTheme.typography.labelMedium)
                        Text("  Jump", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (c.hasNewer[channelId] == true) {
                FloatingSurface(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = bottomSpace + 12.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = { c.jumpToPresent(channelId); scope.launch { listState.scrollToItem(0) } },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("You're viewing older messages", style = MaterialTheme.typography.labelMedium)
                        Text("  Jump to present", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            } else if (listState.firstVisibleItemIndex > 12) {
                FloatingSurface(
                    Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottomSpace + 12.dp).size(44.dp),
                    shape = CircleShape,
                    onClick = { scope.launch { listState.animateScrollToItem(0) } },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Go to newest") }
            }

            // Floating bottom: who's typing, then the composer.
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .onSizeChanged { bottomSpace = with(density) { it.height.toDp() } },
            ) {
            if (!LocalLook.current.hideTyping) TypingLine(c, channelId)
            if (channel != null && channel.slowmode > 0 && !c.can(channel, Permissions.MANAGE_MESSAGES)) {
                SlowmodeLine(channel.slowmode, slowUntil)
            }

            if (channel != null && channel.isThread && !channel.archived && c.joinedThreads[channel.id] != true && channel.ownerId != c.me?.id && c.canSend(channel)) {
                ThreadJoinBar(c, channel)
            }
            if (channel != null && (channel.messageRequest || channel.spam)) {
                MessageRequestBar(c, channel, onIgnored = onBack)
            } else if (channel != null && !c.canSend(channel)) {
                Text(
                    if (channel.archived) "This thread is archived." else "You can't send messages in this channel.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
                        .navigationBarsPadding().padding(16.dp),
                )
            } else if (recording) {
                RecordingBar(
                    seconds = recSeconds,
                    level = level,
                    onCancel = { recorder.cancel(); recording = false },
                    onSend = {
                        recording = false
                        val r = recorder.finish()
                        if (r == null) c.notice = "That recording was too short." else c.sendVoice(channelId, r.first, r.second, r.third)
                    },
                )
            } else {
                if (editing == null) CommandBar(c, channel, text) { e -> command = e; text = "" }
                val suggestions = remember(text, channelId) { suggestionsFor(c, channel, text) }
                SuggestionBar(c, suggestions) { text = applySuggestion(text, it) }
                Composer(
                    text = text,
                    onText = {
                        text = it
                        if (it.isNotEmpty() && editing == null) c.startedTyping(channelId)
                    },
                    placeholder = "Message $prefix$title".replace("@ ", "@"),
                    replyTo = replyTo,
                    editing = editing,
                    uploads = uploads,
                    canAttach = channel == null || channel.isDm || c.can(channel, Permissions.ATTACH_FILES),
                    onCancel = {
                        if (editing != null) text = ""
                        replyTo = null
                        editing = null
                    },
                    onAttach = {
                        if (uploads.size >= MAX_FILES) c.notice = "You can add up to $MAX_FILES files to one message."
                        else gallery = true
                    },
                    onCamera = { openCamera() },
                    onEmoji = { picker = true },
                    onMic = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
                        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onRemoveUpload = { uploads.remove(it) },
                    onToggleSpoiler = { u ->
                        val i = uploads.indexOf(u)
                        if (i >= 0) {
                            val name = if (u.name.startsWith("SPOILER_")) u.name.removePrefix("SPOILER_") else "SPOILER_" + u.name
                            uploads[i] = Upload(name, u.mime, u.bytes)
                        }
                    },
                    onSend = { silentSend ->
                        val e = editing
                        var raw = text.trim()
                        // "@silent" at the start sends without notifying anyone, as in Discord.
                        var silent = silentSend
                        if (e == null) SILENT_PREFIX.find(raw)?.let { raw = raw.substring(it.range.last + 1).trim(); silent = true }
                        // Text shortcuts from turned-on plugins, like :shrug:.
                        raw = io.github.idea90.cordial.data.PluginFormat.applyReplacements(raw, c.prefs.plugins.replacements)
                        // Script plugins with the composer permission can change it too.
                        if (e == null) raw = io.github.idea90.cordial.plugins.Scripts.transformOutgoing(raw, channelId)
                        val body = resolveMentions(c, channel, raw)
                        if (e != null) {
                            if (body.isNotEmpty() && body != e.content) c.edit(e, body)
                            editing = null
                        } else if (body.isNotEmpty() || uploads.isNotEmpty()) {
                            EmojiUsage.recordMessage(context, body)
                            c.send(channelId, body, replyTo, uploads.toList(), silent = silent)
                            channel?.slowmode?.takeIf { it > 0 }?.let { slowUntil = System.currentTimeMillis() + it * 1000L }
                            if (silent) c.notice = "Sent silently: no one was notified."
                            uploads.clear()
                            replyTo = null
                            scope.launch { listState.animateScrollToItem(0) }
                        }
                        text = ""
                    },
                    onSchedule = { if (editing == null) scheduling = true },
                )
            }
            }
        }
    }
    }

    if (gallery) {
        MediaPickerSheet(
            onDismiss = { gallery = false },
            onPicked = { picked -> gallery = false; addFiles(picked.map { it.uri }) },
            max = (MAX_FILES - uploads.size).coerceAtLeast(1),
            sizeLimit = MAX_UPLOAD,
            onCamera = { gallery = false; openCamera() },
            onFiles = { gallery = false; filePicker.launch("*/*") },
            onPoll = { gallery = false; polling = true },
        )
    }
    if (polling) {
        CreatePollSheet(onClose = { polling = false }) { q, answers, hours, multiple -> c.sendPoll(channelId, q, answers, hours, multiple) }
    }
    if (picker) {
        PickerSheet(
            c, channel?.guildId, reactOnly = false,
            onEmoji = { e -> text = if (text.isEmpty() || text.endsWith(" ")) text + e.text else text + " " + e.text },
            onGif = { url ->
                picker = false
                c.send(channelId, url, replyTo, emptyList()); replyTo = null
                scope.launch { listState.animateScrollToItem(0) }
            },
            onSticker = { s ->
                picker = false
                c.send(channelId, "", replyTo, emptyList(), listOf(s.id)); replyTo = null
                scope.launch { listState.animateScrollToItem(0) }
            },
            onClose = { picker = false },
        )
    }
    reactPicker?.let { m ->
        PickerSheet(c, channel?.guildId, reactOnly = true, onEmoji = { e -> reactPicker = null; c.toggleReaction(m, e.reactionKey) }, onClose = { reactPicker = null })
    }
    superPicker?.let { m ->
        PickerSheet(c, channel?.guildId, reactOnly = true, onEmoji = { e -> superPicker = null; c.toggleReaction(m, e.reactionKey, burst = true) }, onClose = { superPicker = null })
    }
    if (channelMenu && channel != null) ChannelMenuSheet(c, channel) { channelMenu = false }
    if (confirmCall && channel != null) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmCall = false },
        title = { Text("Call ${channel.title}?") },
        text = { Text(if (channel.recipients.size > 1) "Everyone in the group will be rung." else "Their devices will ring. Your mic will be on.") },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { confirmCall = false; startCall(channel.id); c.voice.screenOpen = true }) { Text("Call") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmCall = false }) { Text("Cancel") } },
    )

    actionsFor?.let { m ->
        val mine = m.author.id == c.me?.id
        val canManage = channel != null && (channel.isDm || c.can(channel, Permissions.MANAGE_MESSAGES))
        ModalBottomSheet(
            onDismissRequest = { actionsFor = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            if (!m.pending && !m.failed) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    for (e in LocalLook.current.quickReactions) {
                        Box(
                            Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                                .clickable {
                                    actionsFor = null
                                    EmojiUsage.record(context, e)
                                    c.toggleReaction(m, e)
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 20.sp) }
                    }
                    Box(
                        Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                            .clickable { actionsFor = null; reactPicker = m },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons2.Emoji, contentDescription = "More reactions") }
                }
            }
            val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
            @Composable
            fun item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, color: Color = Color.Unspecified, onClick: () -> Unit) {
                ListItem(
                    headlineContent = { Text(label, color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color) },
                    leadingContent = icon?.let { { Icon(it, contentDescription = null, tint = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color) } },
                    colors = itemColors,
                    modifier = Modifier.clickable { actionsFor = null; onClick() },
                )
            }
            if (m.failed) {
                item("Remove unsent message", Icons.Filled.Close) { c.discardFailed(m) }
            } else if (!m.pending) {
                if (channel == null || c.canSend(channel)) item("Reply", Icons2.Reply) { editing = null; replyTo = m }
                if (mine && m.isNormal()) item("Edit", Icons2.Edit) { replyTo = null; editing = m; text = m.content }
                item("Super react", Icons2.Star) { superPicker = m }
                if (canForward(m)) item("Forward", Icons2.Forward) { forwardFor = m }
                item("Mark unread", Icons2.Inbox) {
                    c.markUnread(m)
                    c.notice = "Marked unread from here."
                }
                m.thread?.let { t -> item("Open thread", Icons2.Thread) { nav.openChannel(t.id) } }
                if (m.thread == null && m.isNormal() && canThreadFrom(c, channel)) item("Create thread", Icons2.Thread) { threadFrom = m }
                if (canManage && m.isNormal()) item(if (m.pinned) "Unpin" else "Pin", Icons2.Pin) { c.pin(m, !m.pinned) }
                item("Copy link", Icons2.Link) {
                    clipboard.setText(AnnotatedString(messageLink(channel?.guildId, channelId, m.id)))
                    c.notice = "Link copied."
                }
                val isSaved = c.prefs.isSaved(m.id)
                item(if (isSaved) "Remove from saved" else "Save message", Icons2.Bookmark) {
                    c.prefs.toggleSaved(m, channel?.guildId)
                    c.notice = if (isSaved) "Removed from saved." else "Saved. Find it under Saved in Chats."
                }
                item("Remind me", Icons2.Alarm) { remindFor = m }
                for (b in io.github.idea90.cordial.plugins.Scripts.buttons.filter { it.slot == io.github.idea90.cordial.plugins.Slots.MESSAGE }) {
                    item(b.label, pluginIcon(b.icon)) { io.github.idea90.cordial.plugins.Scripts.click(b, channelId, m, channel?.guildId) }
                }
                // Tenor and Giphy GIFs come as embeds; their link works to send again later.
                m.embeds.firstOrNull { it.type == "gifv" && !it.url.isNullOrBlank() }?.let { e ->
                    SavedGifs.load(context)
                    val url = e.url!!
                    val starred = SavedGifs.isSaved(url)
                    item(if (starred) "Unsave GIF" else "Save GIF", if (starred) Icons2.Star else Icons2.StarBorder) {
                        SavedGifs.toggle(url, e.thumbnailUrl ?: e.videoUrl ?: url, 1f)
                        c.notice = if (starred) "GIF removed from saved." else "GIF saved. Find it under GIFs › Saved."
                    }
                }
            }
            if (m.content.isNotEmpty()) {
                item("Copy text", Icons2.Copy) { clipboard.setText(AnnotatedString(m.content)) }
                if (!m.pending && !m.failed) {
                    val shown = c.translations[m.id]?.let { !it.failed } == true
                    item(if (shown) "Show original" else "Translate", Icons2.Translate) { c.translate(m) }
                }
            }
            m.raw?.let { raw ->
                item("Copy message data", Icons2.Copy) {
                    clipboard.setText(AnnotatedString(raw))
                    c.notice = "Message data copied."
                }
            }

            for (a in m.attachments.take(4)) {
                item("Save ${a.filename}", Icons2.Download) {
                    c.notice = if (saveFile(context, a.url, a.filename, a.isImage)) "Saving ${a.filename}." else "Couldn't save that file."
                }
            }
            if ((mine || canManage) && !m.pending && !m.failed) {
                item("Delete", null, MaterialTheme.colorScheme.error) { confirmDelete = m }
            }
            Box(Modifier.navigationBarsPadding().padding(bottom = 8.dp))
        }
    }

    forwardFor?.let { m -> ForwardSheet(c, m) { forwardFor = null } }
    command?.let { e -> if (channel != null) CommandSheet(c, channel, e) { command = null } }

    threadFrom?.let { m ->
        if (channel != null) CreateThreadDialog(c, channel, m) { threadFrom = null }
    }

    remindFor?.let { m ->
        RemindSheet(onClose = { remindFor = null }) { at ->
            remindFor = null
            io.github.idea90.cordial.notify.Reminders.add(context, c.prefs, m, channel?.guildId, at)
            c.notice = "Reminder set for " + remindLabel(context, c.prefs, at) + "."
        }
    }

    if (scheduling) {
        RemindSheet(onClose = { scheduling = false }, title = "Send later") { at ->
            scheduling = false
            var raw = text.trim()
            var silent = false
            SILENT_PREFIX.find(raw)?.let { raw = raw.substring(it.range.last + 1).trim(); silent = true }
            raw = io.github.idea90.cordial.data.PluginFormat.applyReplacements(raw, c.prefs.plugins.replacements)
            val body = resolveMentions(c, channel, raw)
            when {
                uploads.isNotEmpty() -> c.notice = "Messages with files can't be scheduled yet. Remove the files first."
                body.isEmpty() -> Unit
                else -> {
                    io.github.idea90.cordial.notify.ScheduledSend.add(
                        context, c.prefs,
                        io.github.idea90.cordial.data.ScheduledMessage(
                            "s" + System.currentTimeMillis(), at, channelId, body.take(2000), silent, replyTo?.id,
                        ),
                    )
                    c.notice = "Scheduled for " + remindLabel(context, c.prefs, at) + ". See Saved to change it."
                    text = ""
                    replyTo = null
                }
            }
        }
    }

    confirmDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this message?") },
            text = { Text("It's removed for everyone and can't be brought back.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; c.delete(m) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }

    viewImage?.let { url -> ImageViewer(url, onSave = {
        val name = Uri.parse(url).lastPathSegment ?: "image.png"
        c.notice = if (saveFile(context, url, name, true)) "Saving $name to Pictures/Librecord." else "Couldn't save that image."
    }) { viewImage = null } }
}

@Composable
private fun RecordingBar(seconds: Int, level: Float, onCancel: () -> Unit, onSend: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = "Cancel recording") }
            Box(
                Modifier.size((10 + 14 * level).dp).clip(CircleShape).background(MaterialTheme.colorScheme.error)
            )
            Text(
                "Recording  " + Format.duration(seconds),
                modifier = Modifier.weight(1f).padding(start = 12.dp),
                fontWeight = FontWeight.Medium,
            )
            IconButton(
                onClick = onSend,
                colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
            ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice message") }
        }
    }
}

@Composable
private fun Composer(
    text: String,
    onText: (String) -> Unit,
    placeholder: String,
    replyTo: Message?,
    editing: Message?,
    uploads: List<Upload>,
    canAttach: Boolean,
    onCancel: () -> Unit,
    onAttach: () -> Unit,
    onCamera: () -> Unit,
    onEmoji: () -> Unit,
    onMic: () -> Unit,
    onRemoveUpload: (Upload) -> Unit,
    onToggleSpoiler: (Upload) -> Unit,
    onSend: (silent: Boolean) -> Unit,
    onSchedule: () -> Unit = {},
) {
    var tfv by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val value = if (tfv.text == text) tfv else TextFieldValue(text, TextRange(text.length))
    val set: (TextFieldValue) -> Unit = { tfv = it; onText(it.text) }
    val compact = LocalCompactLandscape.current
    val context = LocalContext.current
    val latestValue by rememberUpdatedState(value)
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            if (text.isNotEmpty()) {
                FormatBar(
                    onWrap = { mark ->
                        val t = value.text
                        val s = minOf(value.selection.start, value.selection.end).coerceIn(0, t.length)
                        val e = maxOf(value.selection.start, value.selection.end).coerceIn(0, t.length)
                        val out = t.substring(0, s) + mark + t.substring(s, e) + mark + t.substring(e)
                        set(TextFieldValue(out, if (s == e) TextRange(s + mark.length) else TextRange(s + mark.length, e + mark.length)))
                    },
                    onQuote = {
                        val t = value.text
                        val s = minOf(value.selection.start, value.selection.end).coerceIn(0, t.length)
                        val lineStart = if (s == 0) 0 else t.lastIndexOf('\n', s - 1) + 1
                        set(TextFieldValue(t.substring(0, lineStart) + "> " + t.substring(lineStart), TextRange(s + 2)))
                    },
                    onTime = {
                        val cal = java.util.Calendar.getInstance()
                        android.app.DatePickerDialog(context, { _, y, mo, d ->
                            android.app.TimePickerDialog(context, { _, h, mi ->
                                val secs = java.util.Calendar.getInstance().apply { set(y, mo, d, h, mi, 0) }.timeInMillis / 1000
                                val tag = "<t:$secs:f>"
                                val t = latestValue.text
                                val at = latestValue.selection.end.coerceIn(0, t.length)
                                set(TextFieldValue(t.substring(0, at) + tag + t.substring(at), TextRange(at + tag.length)))
                            }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE),
                                android.text.format.DateFormat.is24HourFormat(context)).show()
                        }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).show()
                    },
                )
            }
            if (replyTo != null || editing != null || uploads.isNotEmpty()) {
            FloatingSurface(
                Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                elevation = 4.dp,
            ) {
            Column {
            if (replyTo != null || editing != null) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (editing != null) "Editing your message" else "Replying to ${replyTo?.author?.displayName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = "Cancel", modifier = Modifier.size(18.dp)) }
                }
            }
            if (uploads.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(uploads) { u ->
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp)) {
                            Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                val spoiler = u.name.startsWith("SPOILER_")
                                Column(Modifier.widthIn(max = 160.dp)) {
                                    Text(u.name.removePrefix("SPOILER_"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        (if (spoiler) "Spoiler · " else "") + Format.size(u.bytes.size.toLong()),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (spoiler) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onToggleSpoiler(u) }) {
                                    Icon(
                                        if (spoiler) Icons2.EyeOff else Icons2.Eye,
                                        contentDescription = if (spoiler) "Don't mark as spoiler" else "Mark as spoiler",
                                        modifier = Modifier.size(16.dp),
                                        tint = if (spoiler) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onRemoveUpload(u) }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
            }
            }
            }
            if (editing == null && SILENT_PREFIX.containsMatchIn(text.trimStart())) {
                Row(Modifier.padding(start = 24.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons2.BellOff, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        "Silent message: no one gets a notification",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = if (compact) 3.dp else 6.dp, bottom = if (compact) 5.dp else 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val empty = text.isBlank() && uploads.isEmpty()
                val round = MaterialTheme.colorScheme.surfaceContainerHigh
                if (editing == null && canAttach) {
                    FloatingSurface(
                        Modifier.size(if (compact) 44.dp else 48.dp),
                        shape = RoundedCornerShape(if (compact) 16.dp else 18.dp),
                        elevation = 6.dp,
                        onClick = onAttach,
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Add, contentDescription = "Attach files") }
                }
                FloatingSurface(
                    Modifier.weight(1f).heightIn(min = if (compact) 44.dp else 48.dp),
                    shape = RoundedCornerShape(if (compact) 22.dp else 24.dp),
                    elevation = 6.dp,
                ) {
                TextField(
                    value = value,
                    onValueChange = set,
                    placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    maxLines = 6,
                    shape = RoundedCornerShape(if (compact) 22.dp else 24.dp),
                    trailingIcon = {
                        Row {
                            if (empty && editing == null && canAttach) {
                                IconButton(onClick = onCamera, modifier = if (compact) Modifier.size(40.dp) else Modifier) { Icon(Icons2.Camera, contentDescription = "Take a photo") }
                            }
                            IconButton(onClick = onEmoji, modifier = if (compact) Modifier.size(40.dp) else Modifier) { Icon(Icons2.Emoji, contentDescription = "Emoji, GIFs and stickers") }
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 44.dp else 48.dp),
                )
                }
                val sendShape = Shapes2.Cookie
                val tone = LocalChatTone.current
                val sendBg = tone?.card ?: MaterialTheme.colorScheme.primary
                val sendFg = tone?.on ?: MaterialTheme.colorScheme.onPrimary
                if (empty && editing == null && canAttach) {
                    IconButton(
                        onClick = onMic,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = sendBg,
                            contentColor = sendFg,
                        ),
                        modifier = Modifier.size(if (compact) 46.dp else 50.dp).clip(sendShape),
                    ) { Icon(Icons2.Mic, contentDescription = "Record a voice message") }
                } else {
                    // Tap to send; hold to send without notifying anyone.
                    var silentMenu by remember { mutableStateOf(false) }
                    Box {
                        Box(
                            Modifier.size(if (compact) 46.dp else 50.dp).clip(sendShape).background(if (empty) round else sendBg)
                                .combinedClickable(
                                    enabled = !empty,
                                    onClickLabel = if (editing != null) "Save" else "Send",
                                    onLongClickLabel = if (editing == null) "Send silently" else null,
                                    onClick = { onSend(false) },
                                    onLongClick = if (editing == null) ({ silentMenu = true }) else null,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = if (editing != null) "Save" else "Send",
                                tint = if (empty) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else sendFg,
                            )
                        }
                        androidx.compose.material3.DropdownMenu(expanded = silentMenu, onDismissRequest = { silentMenu = false }) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Send silently") },
                                leadingIcon = { Icon(Icons2.BellOff, contentDescription = null) },
                                onClick = { silentMenu = false; onSend(true) },
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Schedule message") },
                                leadingIcon = { Icon(Icons2.Alarm, contentDescription = null) },
                                onClick = { silentMenu = false; onSchedule() },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The line above the first message you haven't read. */
/** The chat wallpaper, with a wash of the theme's colour so messages stay readable. */
@Composable
private fun wallpaperModifier(c: DiscordClient): Modifier {
    val uri = c.prefs.wallpaper
    if (uri.isEmpty()) return Modifier
    val context = LocalContext.current
    val painter = coil.compose.rememberAsyncImagePainter(
        remember(uri) { coil.request.ImageRequest.Builder(context).data(Uri.parse(uri)).size(1440).build() }
    )
    val wash = MaterialTheme.colorScheme.surface.copy(alpha = c.prefs.wallpaperDim)
    return Modifier
        .paint(painter, sizeToIntrinsics = false, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        .drawBehind { drawRect(wash) }
}

@Composable
private fun NewDivider() {
    val red = MaterialTheme.colorScheme.error
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(red))
        Text("New", color = red, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Buttons that wrap the selected text in Markdown. */
@Composable
private fun FormatBar(onWrap: (String) -> Unit, onQuote: () -> Unit, onTime: () -> Unit) {
    FloatingSurface(
        Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp),
        shape = RoundedCornerShape(18.dp),
        elevation = 4.dp,
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val btn: @Composable (String, String, androidx.compose.ui.text.TextStyle) -> Unit = { label, desc, style ->
                Box(
                    Modifier.height(36.dp).widthIn(min = 40.dp).clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = desc) {
                            when (label) {
                                "❝" -> onQuote()
                                "Time" -> onTime()
                                else -> onWrap(markFor(label))
                            }
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, style = style) }
            }
            val base = MaterialTheme.typography.labelLarge
            btn("B", "Bold", base.copy(fontWeight = FontWeight.Bold))
            btn("I", "Italic", base.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
            btn("U", "Underline", base.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))
            btn("S", "Strikethrough", base.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough))
            btn("</>", "Code", base.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
            btn("Spoiler", "Spoiler", base)
            btn("❝", "Quote", base)
            btn("Time", "Insert a time everyone sees in their own time zone", base)
        }
    }
}

private fun markFor(label: String) = when (label) {
    "B" -> "**"
    "I" -> "*"
    "U" -> "__"
    "S" -> "~~"
    "</>" -> "`"
    else -> "||"
}

@Composable
private fun TypingLine(c: DiscordClient, channelId: String) {
    val names = c.typing[channelId].orEmpty().map { it.name }
    if (names.isEmpty()) return
    val text = when (names.size) {
        1 -> "${names[0]} is typing…"
        2 -> "${names[0]} and ${names[1]} are typing…"
        else -> "Several people are typing…"
    }
    FloatingSurface(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        shape = RoundedCornerShape(14.dp),
        elevation = 2.dp,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun ImageViewer(url: String, onSave: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }
                .clickable { if (scale == 1f) onClose() },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offset.x; translationY = offset.y
                },
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0x66000000), contentColor = Color.White),
            ) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            IconButton(
                onClick = onSave,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0x66000000), contentColor = Color.White),
            ) { Icon(Icons2.Download, contentDescription = "Save image") }
        }
    }
}

private fun readUpload(context: android.content.Context, uri: Uri): Upload? = runCatching {
    val resolver = context.contentResolver
    var name = "file"
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
        if (cur.moveToFirst()) name = cur.getString(0) ?: name
    }
    val mime = resolver.getType(uri) ?: "application/octet-stream"
    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    Upload(name, mime, bytes)
}.getOrNull()

private val SILENT_PREFIX = Regex("^@silent(\\s+|$)", RegexOption.IGNORE_CASE)
