package io.github.idea90.cordial.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message

/** Whether a message can be passed on with Forward. */
fun canForward(m: Message): Boolean = !m.pending && !m.failed && m.isNormal()

/** Picks chats to forward [message] to. Each Send goes at once, so you can send to several. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardSheet(c: DiscordClient, message: Message, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }
    // 1 while sending, 2 once sent.
    val state = remember { mutableStateMapOf<String, Int>() }
    val (dms, channels) = chatTargets(c, query.trim())
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Text("Forward", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        c.nameIn(c.channel(message.channelId)?.guildId, message.author),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val preview = message.content.ifBlank {
                        when {
                            message.attachments.isNotEmpty() -> message.attachments.size.let { if (it == 1) "1 file" else "$it files" }
                            message.embeds.isNotEmpty() -> "Embed"
                            else -> "Message"
                        }
                    }
                    Text(preview, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
            OutlinedTextField(
                comment,
                { comment = it.take(2000) },
                placeholder = { Text("Add a message (optional)") },
                maxLines = 3,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            OutlinedTextField(
                query,
                { query = it },
                singleLine = true,
                placeholder = { Text("Search chats and channels") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(
                Modifier.fillMaxWidth().height(380.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (dms.isEmpty() && channels.isEmpty()) item {
                    Text(
                        if (query.isBlank()) "Search for a server channel." else "Nothing matches.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
                if (dms.isNotEmpty()) item(key = "dm-label") { PickLabel("Chats") }
                items(dms, key = { "dm" + it.id }) { ch ->
                    PickRow(onClick = {}) {
                        val single = ch.recipients.singleOrNull()
                        if (ch.type == ChannelType.DM && single != null) Avatar(single, 40.dp)
                        else IconOrInitials(Cdn.groupIcon(ch), ch.title, 40.dp, LocalLook.current.avatarShape)
                        Text(
                            ch.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        ForwardButton(c, message, comment, state, ch.id)
                    }
                }
                if (channels.isNotEmpty()) item(key = "ch-label") { PickLabel("Channels") }
                items(channels, key = { "ch" + it.second.id }) { (g, ch) ->
                    PickRow(onClick = {}) {
                        IconOrInitials(Cdn.guildIcon(g), g.name, 40.dp, RoundedCornerShape(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("# " + ch.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(g.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        ForwardButton(c, message, comment, state, ch.id)
                    }
                }
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun ForwardButton(c: DiscordClient, message: Message, comment: String, state: MutableMap<String, Int>, id: String) {
    when (state[id]) {
        1 -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        2 -> OutlinedButton(onClick = {}, enabled = false) { Text("Sent") }
        else -> FilledTonalButton(onClick = {
            state[id] = 1
            c.forward(message, id, comment) { ok -> if (ok) state[id] = 2 else state.remove(id) }
        }) { Text("Send") }
    }
}
