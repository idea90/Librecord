package io.github.idea90.cordial.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.Permissions
import kotlinx.coroutines.launch

/** Discord caps thread and post names at 100 characters. */
private const val NAME_MAX = 100

/** Whether you can start a thread off a message in [channel]. */
fun canThreadFrom(c: DiscordClient, channel: Channel?): Boolean =
    channel != null && !channel.isDm && !channel.isThread &&
        (channel.type == ChannelType.TEXT || channel.type == ChannelType.ANNOUNCEMENT) &&
        c.can(channel, Permissions.CREATE_PUBLIC_THREADS)

/** A first guess at a thread's name from the message it starts on. */
private fun nameFrom(m: Message?): String {
    val text = m?.content?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    return text.take(NAME_MAX)
}

/**
 * Names a new thread, from [message] when given, or on its own in [parent].
 * Opens it once Discord has made it.
 */
@Composable
fun CreateThreadDialog(c: DiscordClient, parent: Channel, message: Message?, onClose: () -> Unit) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val canPrivate = message == null && parent.type == ChannelType.TEXT && c.can(parent, Permissions.CREATE_PRIVATE_THREADS)
    val canPublic = c.can(parent, Permissions.CREATE_PUBLIC_THREADS)
    var name by remember { mutableStateOf(nameFrom(message)) }
    var private by remember { mutableStateOf(!canPublic && canPrivate) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(if (message != null) "Start a thread" else "New thread") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(NAME_MAX); error = null },
                    label = { Text("Thread name") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (canPrivate) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Private thread")
                            Text(
                                "Only people you add or @mention can see it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = private, onCheckedChange = { if (canPublic) private = it }, enabled = !busy)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && name.isNotBlank(),
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val t = c.createThread(parent.id, name.trim(), message?.id, private)
                            onClose()
                            nav.openChannel(t.id)
                        } catch (e: Exception) {
                            error = c.errorText(e, "Couldn't start the thread")
                            busy = false
                        }
                    }
                },
            ) { if (busy) CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp) else Text("Create") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } },
    )
}

/** Writes a new forum post: a title, its tags and the first message. */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NewPostSheet(c: DiscordClient, forum: Channel, onClose: () -> Unit) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val tags = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onClose() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("New post in ${forum.name}", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(NAME_MAX); error = null },
                label = { Text("Title") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            if (forum.availableTags.isNotEmpty()) {
                Text(
                    "Tags (up to 5)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in forum.availableTags) {
                        val on = t.id in tags
                        FilterChip(
                            selected = on,
                            enabled = !busy && (on || tags.size < 5),
                            onClick = { if (on) tags.remove(t.id) else tags.add(t.id) },
                            label = { Text((t.emojiName?.let { "$it " } ?: "") + t.name) },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = body,
                onValueChange = { body = it.take(4000); error = null },
                label = { Text("Message") },
                enabled = !busy,
                minLines = 4,
                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") }
                Button(
                    enabled = !busy && title.isNotBlank() && body.isNotBlank(),
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val t = c.createThread(forum.id, title.trim(), tags = tags.toList(), firstMessage = body.trim())
                                onClose()
                                nav.openChannel(t.id)
                            } catch (e: Exception) {
                                error = c.errorText(e, "Couldn't post that")
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text(if (busy) "Posting…" else "Post") }
            }
        }
    }
}
