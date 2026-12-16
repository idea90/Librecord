package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.BotModal
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.CommandEntry
import io.github.idea90.cordial.data.CommandOption
import io.github.idea90.cordial.data.Component
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.SelectOption
import io.github.idea90.cordial.data.entries

// ---- Menus on bot messages ----

/** Picks options in a bot's menu and sends them. */
@Composable
fun BotSelectDialog(c: DiscordClient, m: Message, x: Component, onClose: () -> Unit) {
    val multi = x.maxValues > 1
    val picked = remember { mutableStateMapOf<String, Boolean>().apply { x.options.filter { it.default }.forEach { put(it.value, true) } } }
    val count = picked.count { it.value }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(x.placeholder ?: "Choose") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                for (o in x.options) {
                    val on = picked[o.value] == true
                    OptionRow(o, on, multi) {
                        if (multi) {
                            if (on) picked.remove(o.value) else if (count < x.maxValues) picked[o.value] = true
                        } else {
                            onClose()
                            c.useComponent(m, x, listOf(o.value))
                        }
                    }
                }
                if (multi) Text(
                    "Pick " + if (x.minValues == x.maxValues) "${x.minValues}" else "${x.minValues} to ${x.maxValues}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            if (multi) TextButton(
                enabled = count >= x.minValues,
                onClick = { onClose(); c.useComponent(m, x, picked.filter { it.value }.keys.toList()) },
            ) { Text("Send") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun OptionRow(o: SelectOption, on: Boolean, multi: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (multi) Checkbox(checked = on, onCheckedChange = null) else RadioButton(selected = on, onClick = null)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text((o.emoji?.takeIf { o.emojiId == null }?.let { "$it " } ?: "") + o.label)
            o.description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---- Forms bots open ----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotModalSheet(c: DiscordClient, md: BotModal) {
    val values = remember(md.id) {
        mutableStateMapOf<String, List<String>>().apply {
            for (f in md.fields) put(f.customId, if (f.type == 4) listOfNotNull(f.value) else f.options.filter { it.default }.map { it.value })
        }
    }
    fun ok(): Boolean = md.fields.all { f ->
        val v = values[f.customId].orEmpty()
        if (f.type == 4) {
            val t = v.firstOrNull().orEmpty()
            (!f.required || t.isNotBlank()) && (t.isEmpty() || t.length >= f.minLength) && t.length <= f.maxLength
        } else (!f.required && v.isEmpty()) || v.size in f.minValues..f.maxValues
    }
    ModalBottomSheet(
        onDismissRequest = { c.modal = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(md.title, style = MaterialTheme.typography.titleLarge)
            for (n in md.notes) Text(n, style = MaterialTheme.typography.bodyMedium)
            if (md.fields.isEmpty()) Text(
                "This form has nothing Librecord can fill in.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (f in md.fields) {
                if (f.type == 4) {
                    val v = values[f.customId]?.firstOrNull().orEmpty()
                    OutlinedTextField(
                        value = v,
                        onValueChange = { values[f.customId] = listOf(it.take(f.maxLength)) },
                        label = { Text(f.label + if (f.required) " *" else "") },
                        placeholder = { f.placeholder?.let { Text(it) } },
                        supportingText = {
                            Text(listOfNotNull(f.description, if (f.maxLength < 4000) "${v.length}/${f.maxLength}" else null).joinToString(" · "))
                        },
                        singleLine = f.style != 2,
                        minLines = if (f.style == 2) 3 else 1,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(f.label + if (f.required) " *" else "", style = MaterialTheme.typography.labelLarge)
                    f.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    val chosen = values[f.customId].orEmpty()
                    for (o in f.options) {
                        val on = o.value in chosen
                        OptionRow(o, on, f.maxValues > 1) {
                            values[f.customId] = when {
                                f.maxValues <= 1 -> listOf(o.value)
                                on -> chosen - o.value
                                chosen.size < f.maxValues -> chosen + o.value
                                else -> chosen
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { c.modal = null }) { Text("Cancel") }
                Button(onClick = { c.submitModal(md, values.toMap()) }, enabled = ok(), modifier = Modifier.padding(start = 8.dp)) { Text("Submit") }
            }
        }
    }
}

// ---- Slash commands ----

/** The commands matching what's typed after "/", shown over the message box. */
@Composable
fun CommandBar(c: DiscordClient, channel: Channel?, text: String, onPick: (CommandEntry) -> Unit) {
    val typing = channel != null && text.startsWith("/") && text.none { it == '\n' } && text.count { it == ' ' } <= 2
    if (!typing || channel == null) return
    var all by remember(channel.guildId ?: channel.id) { mutableStateOf<List<CommandEntry>?>(null) }
    var failed by remember(channel.guildId ?: channel.id) { mutableStateOf(false) }
    LaunchedEffect(channel.guildId ?: channel.id) {
        try {
            all = c.slashCommands(channel).flatMap { it.entries() }
        } catch (e: Exception) {
            failed = true
        }
    }
    val q = text.removePrefix("/").trim().lowercase()
    val shown = all.orEmpty().filter { e -> q.isEmpty() || e.path.joinToString(" ").lowercase().startsWith(q) || e.command.name.contains(q.substringBefore(' ')) }
        .sortedBy { it.path.joinToString(" ") }.take(40)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        when {
            failed -> Note("Couldn't load commands.")
            all == null -> Note("Loading commands…")
            shown.isEmpty() -> Note(if (all!!.isEmpty()) "No apps with commands here." else "No command matches.")
            else -> LazyColumn(Modifier.heightIn(max = 260.dp)) {
                items(shown, key = { it.command.id + it.path.joinToString(" ") }) { e ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(e) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                            e.command.appName?.let {
                                Text(
                                    it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                        if (e.description.isNotBlank()) Text(
                            e.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
}

/** Fills in a command's options and runs it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CommandSheet(c: DiscordClient, channel: Channel, e: CommandEntry, onClose: () -> Unit) {
    val values = remember(e) { mutableStateMapOf<String, String>() }
    val files = e.options.any { it.type == 11 && it.required }
    val ok = !files && e.options.all { !it.required || !values[it.name].isNullOrBlank() } && e.options.all { o ->
        val v = values[o.name].orEmpty().trim()
        v.isEmpty() || when (o.type) {
            4 -> v.toLongOrNull() != null
            10 -> v.toDoubleOrNull() != null
            else -> true
        }
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(e.label, style = MaterialTheme.typography.titleLarge)
            Text(
                listOfNotNull(e.command.appName, e.description.ifBlank { null }).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (files) Text(
                "This command needs a file, which Librecord can't attach to commands yet.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
            val order = e.options.sortedBy { if (it.required) 0 else 1 }
            if (order.isNotEmpty()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            for (o in order) OptionField(c, channel, o, values[o.name].orEmpty()) { values[o.name] = it }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClose) { Text("Cancel") }
                Button(
                    enabled = ok,
                    onClick = { onClose(); c.runCommand(channel, e.command, e.path, e.options, values.toMap()) },
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text("Run") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionField(c: DiscordClient, channel: Channel, o: CommandOption, value: String, onValue: (String) -> Unit) {
    val title = o.name + if (o.required) " *" else ""
    when {
        o.choices.isNotEmpty() || o.type == 5 -> {
            val choices = if (o.type == 5) listOf("Yes" to "true", "No" to "false") else o.choices
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge)
                if (o.description.isNotBlank()) Text(o.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((name, v) in choices) FilterChip(
                        selected = value == v,
                        onClick = { onValue(if (value == v) "" else v) },
                        label = { Text(name) },
                    )
                }
            }
        }
        o.type == 6 || o.type == 9 -> IdPicker(
            title, o.description, value, onValue,
            knownPeople(c, channel),
        )
        o.type == 7 -> IdPicker(
            title, o.description, value, onValue,
            channel.guildId?.let { gid -> c.guild(gid)?.let { g -> c.visibleChannels(g).map { "#" + it.name to it.id } } }.orEmpty(),
        )
        o.type == 8 -> IdPicker(
            title, o.description, value, onValue,
            channel.guildId?.let { c.guild(it)?.roles?.filter { r -> r.id != it }?.map { r -> "@" + r.name to r.id } }.orEmpty(),
        )
        o.type == 11 -> Text("$title: files can't be attached yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> OutlinedTextField(
            value = value,
            onValueChange = onValue,
            label = { Text(title) },
            supportingText = { if (o.description.isNotBlank()) Text(o.description) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (o.type == 4 || o.type == 10) KeyboardType.Number else KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Picks a user, channel or role by name, sending its id. */
@Composable
private fun IdPicker(title: String, description: String, value: String, onValue: (String) -> Unit, all: List<Pair<String, String>>) {
    var query by remember { mutableStateOf("") }
    val chosen = all.firstOrNull { it.second == value } ?: value.takeIf { it.isNotEmpty() }?.let { "id $it" to it }
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (chosen != null) {
            FilterChip(selected = true, onClick = { onValue("") }, label = { Text(chosen.first + "  ✕") })
            return@Column
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val q = query.trim()
        if (q.isNotEmpty()) {
            val hits = all.filter { it.first.contains(q, ignoreCase = true) }.take(6)
            for ((name, id) in hits) Text(
                name,
                modifier = Modifier.fillMaxWidth().clickable { onValue(id); query = "" }
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 10.dp),
            )
            // An id pasted straight in works too.
            if (hits.isEmpty() && q.all { it.isDigit() } && q.length >= 15) TextButton(onClick = { onValue(q); query = "" }) { Text("Use id $q") }
        }
    }
}

/** People you can pick: the chat's members, recent authors and the loaded member list. */
private fun knownPeople(c: DiscordClient, channel: Channel): List<Pair<String, String>> {
    val gid = channel.guildId
    val seen = LinkedHashMap<String, String>()
    channel.recipients.forEach { seen[it.id] = c.nameIn(gid, it) }
    c.messagesOf(channel.id).asReversed().forEach { m -> if (m.author.id !in seen) seen[m.author.id] = c.nameIn(gid, m.author) }
    gid?.let { g ->
        c.memberLists[g]?.rows?.forEach { r ->
            if (r is io.github.idea90.cordial.data.MemberRow.Person && r.user.id !in seen) seen[r.user.id] = c.nameIn(gid, r.user)
        }
    }
    c.me?.let { if (it.id !in seen) seen[it.id] = c.nameIn(gid, it) }
    return seen.map { (id, name) -> "@$name" to id }
}
