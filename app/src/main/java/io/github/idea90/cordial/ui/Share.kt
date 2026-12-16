package io.github.idea90.cordial.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.data.Cdn

/** Text and files another app shared into Librecord, waiting for you to pick a chat. */
object ShareInbox {
    var text by mutableStateOf<String?>(null)
    var uris by mutableStateOf<List<Uri>>(emptyList())
    /** The chat you picked; that chat takes the share when it opens. */
    var target by mutableStateOf<String?>(null)

    val waiting: Boolean get() = target == null && (!text.isNullOrBlank() || uris.isNotEmpty())

    fun clear() {
        text = null
        uris = emptyList()
        target = null
    }

    /** Reads a share from another app. False when the intent isn't one. */
    @Suppress("DEPRECATION")
    fun take(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return false
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()
        val files = if (action == Intent.ACTION_SEND_MULTIPLE) {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        } else {
            listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        }
        val body = when {
            shared.isNullOrEmpty() -> null
            !subject.isNullOrEmpty() && !shared.contains(subject) -> "$subject\n$shared"
            else -> shared
        }
        if (body == null && files.isEmpty()) return false
        text = body
        uris = files.take(10)
        target = null
        return true
    }
}

@Composable
fun SharePicker(c: DiscordClient, onPick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    val (dms, channels) = chatTargets(c, q)
    val files = ShareInbox.uris.size
    val what = buildString {
        if (files > 0) append(if (files == 1) "1 file" else "$files files")
        val t = ShareInbox.text
        if (!t.isNullOrBlank()) {
            if (isNotEmpty()) append(" and ")
            append("\"" + t.replace('\n', ' ').take(60) + if (t.length > 60) "…\"" else "\"")
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).imePadding()) {
        BackBar("Share to", subtitle = what, onBack = { ShareInbox.clear() })
        OutlinedTextField(
            query,
            { query = it },
            singleLine = true,
            placeholder = { Text("Search chats and channels") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Text(
            "It goes into the chat's message box. Nothing is sent until you press Send.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (dms.isEmpty() && channels.isEmpty()) {
                item {
                    Text(
                        if (q.isEmpty()) "No chats yet. Search for a server channel." else "Nothing matches.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            if (dms.isNotEmpty()) item(key = "dm-label") { PickLabel("Chats") }
            items(dms, key = { "dm" + it.id }) { ch ->
                PickRow(onClick = { onPick(ch.id) }) {
                    val single = ch.recipients.singleOrNull()
                    if (ch.type == ChannelType.DM && single != null) Avatar(single, 40.dp)
                    else IconOrInitials(Cdn.groupIcon(ch), ch.title, 40.dp, LocalLook.current.avatarShape)
                    Text(ch.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (channels.isNotEmpty()) item(key = "ch-label") { PickLabel("Channels") }
            items(channels, key = { "ch" + it.second.id }) { (g, ch) ->
                PickRow(onClick = { onPick(ch.id) }) {
                    IconOrInitials(Cdn.guildIcon(g), g.name, 40.dp, RoundedCornerShape(12.dp))
                    Column {
                        Text("# " + ch.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(g.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Chats and (when searching) server channels you can send to, for picking where something goes. */
internal fun chatTargets(c: DiscordClient, q: String): Pair<List<Channel>, List<Pair<Guild, Channel>>> {
    val dms = c.sortedDms().filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) }.take(if (q.isEmpty()) 40 else 60)
    val channels: List<Pair<Guild, Channel>> = if (q.isEmpty()) emptyList() else c.guilds.flatMap { g ->
        c.visibleChannels(g)
            .filter { (it.type == ChannelType.TEXT || it.type == ChannelType.ANNOUNCEMENT) && it.name.contains(q, ignoreCase = true) && c.canSend(it) }
            .map { g to it }
    }.sortedBy { (_, ch) -> if (ch.name.startsWith(q, ignoreCase = true)) 0 else 1 }.take(40)
    return dms to channels
}

@Composable
internal fun PickLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
internal fun PickRow(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) { content() }
}
