package io.github.idea90.cordial.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

private val quickReactions = listOf("👍", "❤️", "😂", "😮", "😢", "🎉")

/** One row in the message list, newest first because the list grows upward. */
private sealed class Row2 {
    abstract val key: String
    data class Msg(val m: Message, val grouped: Boolean) : Row2() { override val key get() = "m" + m.id }
    data class Day(val ts: String, val id: String) : Row2() { override val key get() = "d$id" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(c: DiscordClient, channelId: String, onBack: () -> Unit) {
    val channel = c.channel(channelId)
    val messages = c.messagesOf(channelId)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    var text by rememberSaveable(channelId) { mutableStateOf("") }
    var replyTo by remember(channelId) { mutableStateOf<Message?>(null) }
    var editing by remember(channelId) { mutableStateOf<Message?>(null) }
    val uploads = remember(channelId) { mutableStateListOf<Upload>() }
    var actionsFor by remember { mutableStateOf<Message?>(null) }
    var confirmDelete by remember { mutableStateOf<Message?>(null) }
    var viewImage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(channelId) {
        c.openChannelId = channelId
        c.loadMessages(channelId)
        onDispose { if (c.openChannelId == channelId) c.openChannelId = null }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris: List<Uri> ->
        scope.launch {
            for (uri in uris) {
                val up = withContext(Dispatchers.IO) { readUpload(context, uri) }
                when {
                    up == null -> c.notice = "Couldn't read that file."
                    up.bytes.size > MAX_UPLOAD -> c.notice = "${up.name} is over 10 MB, Discord's limit."
                    else -> uploads.add(up)
                }
            }
        }
    }

    // Rows for the list, newest first, with a date line above each day's first message.
    val rows = run {
        val out = ArrayList<Row2>(messages.size + 8)
        for (i in messages.indices.reversed()) {
            val m = messages[i]
            val prev = messages.getOrNull(i - 1)
            out.add(Row2.Msg(m, groupsWith(prev, m)))
            if (prev == null || !Format.sameDay(prev.timestamp, m.timestamp)) out.add(Row2.Day(m.timestamp, m.id))
        }
        out
    }

    // Load older messages when the top comes into view.
    LaunchedEffect(channelId) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 6
        }.distinctUntilChanged().collect { nearTop ->
            if (nearTop) c.loadOlder(channelId)
        }
    }

    // Follow new messages when already at the bottom.
    val newest = messages.lastOrNull()?.id
    LaunchedEffect(newest) {
        if (listState.firstVisibleItemIndex <= 2) listState.animateScrollToItem(0)
    }

    val title = when {
        channel == null -> "Channel"
        channel.isDm -> channel.title
        else -> channel.name
    }
    val prefix = if (channel != null && !channel.isDm) "# " else "@ "

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                if (channel?.type == ChannelType.GROUP_DM) title else prefix + title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val topic = channel?.topic
                            if (!topic.isNullOrBlank()) {
                                Text(
                                    topic.replace('\n', ' '),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (c.state != Gateway.State.CONNECTED) ConnectionBar(c.state)
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            is Row2.Msg -> MessageItem(
                                c, row.m, row.grouped,
                                onLongPress = { actionsFor = row.m },
                                onOpenImage = { viewImage = it },
                                onReact = { r -> if (!row.m.pending) c.toggleReaction(row.m, r.apiKey) },
                            )
                            is Row2.Day -> DayDivider(row.ts)
                        }
                    }
                    item(key = "top") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            when {
                                c.loading[channelId] == true -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                c.hasMore[channelId] == false -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "This is the start of ${if (channel?.isDm == true) "your conversation" else "#$title"}.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            TypingLine(c, channelId)

            if (channel != null && !c.canSend(channel)) {
                Text(
                    "You can't send messages in this channel.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
                        .navigationBarsPadding().padding(16.dp),
                )
            } else {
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
                    onCancel = {
                        if (editing != null) text = ""
                        replyTo = null
                        editing = null
                    },
                    onAttach = { picker.launch("*/*") },
                    onRemoveUpload = { uploads.remove(it) },
                    onSend = {
                        val e = editing
                        val body = text.trim()
                        if (e != null) {
                            if (body.isNotEmpty() && body != e.content) c.edit(e, body)
                            editing = null
                        } else if (body.isNotEmpty() || uploads.isNotEmpty()) {
                            c.send(channelId, body, replyTo, uploads.toList())
                            uploads.clear()
                            replyTo = null
                            scope.launch { listState.animateScrollToItem(0) }
                        }
                        text = ""
                    },
                )
            }
        }
    }

    actionsFor?.let { m ->
        val mine = m.author.id == c.me?.id
        ModalBottomSheet(
            onDismissRequest = { actionsFor = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            if (!m.pending && !m.failed) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    for (e in quickReactions) {
                        Box(
                            Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                                .clickable {
                                    actionsFor = null
                                    c.toggleReaction(m, e)
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 22.sp) }
                    }
                }
            }
            val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
            if (m.failed) {
                ListItem(
                    headlineContent = { Text("Remove unsent message") },
                    colors = itemColors,
                    modifier = Modifier.clickable { actionsFor = null; c.discardFailed(m) },
                )
            } else if (!m.pending) {
                ListItem(
                    headlineContent = { Text("Reply") },
                    colors = itemColors,
                    modifier = Modifier.clickable {
                        actionsFor = null; editing = null; replyTo = m
                    },
                )
                if (mine && m.isNormal()) {
                    ListItem(
                        headlineContent = { Text("Edit") },
                        colors = itemColors,
                        modifier = Modifier.clickable {
                            actionsFor = null; replyTo = null; editing = m; text = m.content
                        },
                    )
                }
            }
            if (m.content.isNotEmpty()) {
                ListItem(
                    headlineContent = { Text("Copy text") },
                    colors = itemColors,
                    modifier = Modifier.clickable {
                        actionsFor = null
                        clipboard.setText(AnnotatedString(m.content))
                    },
                )
            }
            if (mine && !m.pending && !m.failed) {
                ListItem(
                    headlineContent = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                    colors = itemColors,
                    modifier = Modifier.clickable { actionsFor = null; confirmDelete = m },
                )
            }
            Box(Modifier.navigationBarsPadding().padding(bottom = 8.dp))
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

    viewImage?.let { url -> ImageViewer(url) { viewImage = null } }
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
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
    )
}

@Composable
private fun Composer(
    text: String,
    onText: (String) -> Unit,
    placeholder: String,
    replyTo: Message?,
    editing: Message?,
    uploads: List<Upload>,
    onCancel: () -> Unit,
    onAttach: () -> Unit,
    onRemoveUpload: (Upload) -> Unit,
    onSend: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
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
                                Column {
                                    Text(u.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                    Text(Format.size(u.bytes.size.toLong()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { onRemoveUpload(u) }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (editing == null) {
                    IconButton(
                        onClick = onAttach,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) { Icon(Icons.Filled.Add, contentDescription = "Attach files") }
                }
                TextField(
                    value = text,
                    onValueChange = onText,
                    placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    maxLines = 6,
                    shape = RoundedCornerShape(22.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                )
                val canSend = text.isNotBlank() || uploads.isNotEmpty()
                IconButton(
                    onClick = onSend,
                    enabled = canSend,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = if (editing != null) "Save" else "Send")
                }
            }
        }
    }
}

@Composable
private fun ImageViewer(url: String, onClose: () -> Unit) {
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
