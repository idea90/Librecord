@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.Activity
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.Parse
import io.github.idea90.cordial.data.Reaction
import io.github.idea90.cordial.data.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// ---------- Polls ----------

private val POLL_LENGTHS = listOf("1 hour" to 1, "4 hours" to 4, "8 hours" to 8, "1 day" to 24, "3 days" to 72, "1 week" to 168, "2 weeks" to 336)

/** Write a poll: a question, up to ten answers, how long it runs and whether people can pick more than one. */
@Composable
fun CreatePollSheet(onClose: () -> Unit, onSend: (question: String, answers: List<String>, hours: Int, multiple: Boolean) -> Unit) {
    var question by remember { mutableStateOf("") }
    val answers = remember { mutableStateListOf("", "") }
    var hours by remember { mutableIntStateOf(24) }
    var multiple by remember { mutableStateOf(false) }
    val filled = answers.map { it.trim() }.filter { it.isNotEmpty() }
    AppSheet(onClose) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("Create a poll", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = question,
                onValueChange = { question = it.take(300) },
                label = { Text("Question") },
                modifier = Modifier.fillMaxWidth(),
            )
            SheetLabelInline("Answers")
            answers.forEachIndexed { i, a ->
                OutlinedTextField(
                    value = a,
                    onValueChange = { answers[i] = it.take(55).replace("\n", " ") },
                    placeholder = { Text("Answer ${i + 1}") },
                    singleLine = true,
                    trailingIcon = if (answers.size > 2) {
                        { IconButton(onClick = { answers.removeAt(i) }) { Icon(Icons.Filled.Close, contentDescription = "Remove answer") } }
                    } else null,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                )
            }
            if (answers.size < 10) TextButton(onClick = { answers.add("") }) { Text("Add an answer") }
            SheetLabelInline("How long it runs")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((label, h) in POLL_LENGTHS) FilterChip(selected = hours == h, onClick = { hours = h }, label = { Text(label) })
            }
        }
        SwitchRow("Let people pick more than one", null, multiple) { multiple = it }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onClose) { Text("Cancel") }
            Spacer(Modifier.size(8.dp))
            Button(
                enabled = question.isNotBlank() && filled.isNotEmpty(),
                onClick = { onSend(question.trim(), filled, hours, multiple); onClose() },
            ) { Text("Post poll") }
        }
    }
}

// ---------- Message requests ----------

/** DMs from people you don't know, with Accept and Ignore. */
@Composable
fun RequestsScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val list = c.messageRequests()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Message requests", onBack = { nav.back() })
        if (list.isEmpty()) {
            CenterNote("No message requests.")
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text(
                    "Messages from people you're not friends with. Open one to read it, then accept it to reply or ignore it to remove it.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            items(list, key = { it.id }) { ch ->
                Column {
                    DmRow(c, ch, onClick = { nav.openChannel(ch.id) }, onLongClick = {})
                    Row(Modifier.padding(start = 82.dp, end = 20.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { c.acceptRequest(ch) }) { Text("Accept") }
                        OutlinedButton(onClick = { c.rejectRequest(ch) }) { Text("Ignore") }
                        if (ch.spam) Text("Might be spam", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

/** Takes the composer's place in a chat that's still a message request. */
@Composable
fun MessageRequestBar(c: DiscordClient, ch: Channel, onIgnored: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            Text(
                if (ch.spam) "Discord thinks this might be spam." else "${ch.title} wants to message you.",
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Accept to reply, or ignore it to remove it from your chats.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { c.acceptRequest(ch) }, modifier = Modifier.weight(1f)) { Text("Accept") }
                OutlinedButton(onClick = { c.rejectRequest(ch, onIgnored) }, modifier = Modifier.weight(1f)) { Text("Ignore") }
            }
        }
    }
}

// ---------- Group picture ----------

@Composable
fun GroupIconPicker(c: DiscordClient, ch: Channel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    MediaPickerSheet(
        onDismiss = onClose,
        onPicked = pick@{ picked ->
            val item = picked.firstOrNull() ?: run { onClose(); return@pick }
            scope.launch {
                val data = withContext(Dispatchers.IO) { imageDataUri(context, item.uri, item.mime, 512, 512) }
                if (data == null) c.notice = "Couldn't read that picture." else c.setGroupIcon(ch, data)
                onClose()
            }
        },
        max = 1,
        imagesOnly = true,
        title = "Group picture",
    )
}

// ---------- Profile: activity and note ----------

private fun activityLabel(a: Activity): String = when (a.type) {
    1 -> "Live on ${a.name}"
    2 -> "Listening to ${a.name}"
    3 -> "Watching"
    5 -> "Competing in"
    else -> "Playing"
}

/** One line for a list: "Listening to Spotify", "Playing Minecraft". */
internal fun activitySummary(a: Activity): String = when (a.type) {
    1 -> "Live on ${a.name}"
    2 -> "Listening to ${a.name}"
    3 -> "Watching ${a.name}"
    5 -> "Competing in ${a.name}"
    else -> "Playing ${a.name}"
}

private fun clockOf(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** What someone is playing, listening to or watching right now. */
@Composable
fun ProfileActivities(c: DiscordClient, userId: String) {
    val list = c.activities[userId].orEmpty()
    if (list.isEmpty()) return
    val uri = LocalUriHandler.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(1000); value = System.currentTimeMillis() }
    }
    for (a in list) {
        SheetLabelInline(activityLabel(a))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val shape = RoundedCornerShape(12.dp)
            if (a.image != null) {
                AsyncImage(
                    model = a.image, contentDescription = a.imageText, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(60.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
            } else {
                Box(Modifier.size(60.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                    Text(initials(a.name), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
            }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                // Songs show the track as details and the artist as state; the app's own name is in the label.
                val title = if (a.type == 2) a.details ?: a.name else a.name
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val second = if (a.type == 2) a.state?.let { "by $it" } else a.details
                second?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                val third = if (a.type == 2) a.imageText?.let { "on $it" } else a.state
                third?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                val start = a.start
                val end = a.end
                val time = when {
                    start != null && end != null && a.type == 2 -> null
                    end != null -> clockOf(end - now) + " left"
                    start != null -> clockOf(now - start) + " elapsed"
                    else -> null
                }
                time?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        val start = a.start
        val end = a.end
        if (a.type == 2 && start != null && end != null && end > start) {
            LinearProgressIndicator(
                progress = { ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                Text(clockOf((now - start).coerceAtMost(end - start)), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text(clockOf(end - start), style = MaterialTheme.typography.labelSmall)
            }
        }
        val url = a.url
        if (a.type == 1 && url != null) {
            FilledTonalButton(onClick = { runCatching { uri.openUri(url) } }, modifier = Modifier.padding(top = 8.dp)) { Text("Watch") }
        }
    }
}

/** A private note about someone; saved a moment after you stop typing, and when the profile closes. */
@Composable
fun NoteField(c: DiscordClient, userId: String) {
    var note by remember(userId) { mutableStateOf<String?>(null) }
    var saved by remember(userId) { mutableStateOf("") }
    LaunchedEffect(userId) {
        try {
            val n = c.api { it.note(userId) }.orEmpty()
            saved = n
            note = n
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Without the current note, editing it could wipe it, so the field stays hidden.
        }
    }
    val current by rememberUpdatedState(note)
    fun save() {
        val n = current ?: return
        if (n == saved) return
        saved = n
        c.chatAction("Couldn't save the note") { r -> r.setNote(userId, n) }
    }
    LaunchedEffect(note) {
        delay(1500)
        save()
    }
    DisposableEffect(userId) { onDispose { save() } }
    val n = note ?: return
    SheetLabelInline("Note")
    OutlinedTextField(
        value = n,
        onValueChange = { note = it.take(256) },
        placeholder = { Text("Only you can see this") },
        modifier = Modifier.fillMaxWidth(),
    )
}

// ---------- Server events ----------

private data class GuildEvent(
    val id: String,
    val name: String,
    val description: String?,
    val start: String,
    val end: String?,
    val status: Int,
    val place: String?,
    val channelId: String?,
    val count: Int,
    val image: String?,
)

private fun parseEvent(o: JSONObject): GuildEvent {
    fun str(k: String) = o.optString(k).takeIf { o.has(k) && !o.isNull(k) && it.isNotBlank() }
    val id = o.optString("id")
    return GuildEvent(
        id = id,
        name = o.optString("name"),
        description = str("description"),
        start = o.optString("scheduled_start_time"),
        end = str("scheduled_end_time"),
        status = o.optInt("status"),
        place = o.optJSONObject("entity_metadata")?.optString("location")?.takeIf { it.isNotBlank() },
        channelId = str("channel_id"),
        count = o.optInt("user_count"),
        image = str("image")?.let { "https://cdn.discordapp.com/guild-events/$id/$it.png?size=600" },
    )
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** "N Events" under a server's header, when it has any coming up. */
@Composable
fun EventsRow(c: DiscordClient, guildId: String) {
    var events by remember(guildId) { mutableStateOf<List<GuildEvent>>(emptyList()) }
    val mine = remember(guildId) { mutableStateMapOf<String, Boolean>() }
    var open by remember(guildId) { mutableStateOf(false) }
    LaunchedEffect(guildId) {
        try {
            events = c.api { it.events(guildId) }.objects().map(::parseEvent)
                .filter { it.status == 1 || it.status == 2 }
                .sortedWith(compareBy<GuildEvent> { it.status != 2 }.thenBy { it.start })
            if (events.isNotEmpty()) {
                c.api { it.myEvents(guildId) }.objects().forEach { mine[it.optString("guild_scheduled_event_id")] = true }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Events are extra; the channel list works without them.
        }
    }
    if (events.isEmpty()) return
    val live = events.count { it.status == 2 }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp)).clickable { open = true }
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons2.Event, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (events.size == 1) "1 Event" else "${events.size} Events",
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        )
        if (live > 0) {
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primary) {
                Text("Live now", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
    }
    if (open) EventsSheet(c, guildId, events, mine) { open = false }
}

@Composable
private fun EventsSheet(c: DiscordClient, guildId: String, events: List<GuildEvent>, mine: MutableMap<String, Boolean>, onClose: () -> Unit) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val extra = remember { mutableStateMapOf<String, Int>() }
    val busy = remember { mutableStateMapOf<String, Boolean>() }
    AppSheet(onClose) {
        Text(
            "Events",
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        for (e in events) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Column {
                    e.image?.let {
                        AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(2.5f))
                    }
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            if (e.status == 2) "Happening now" else Format.stamp(e.start),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (e.status == 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(e.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
                        val channel = e.channelId?.let { c.channel(it) }
                        val where = e.place ?: channel?.name
                        if (where != null) {
                            Text(
                                where,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = if (channel != null) Modifier.clickable { onClose(); nav.openChannel(channel.id) } else Modifier,
                            )
                        }
                        e.description?.let {
                            Spacer(Modifier.height(6.dp))
                            MarkdownText(c, it)
                        }
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val on = mine[e.id] == true
                            val count = e.count + (extra[e.id] ?: 0)
                            Text(
                                if (count == 1) "1 interested" else "$count interested",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            val toggle = {
                                busy[e.id] = true
                                scope.launch {
                                    try {
                                        c.api { it.eventInterest(guildId, e.id, !on) }
                                        mine[e.id] = !on
                                        extra[e.id] = (extra[e.id] ?: 0) + if (on) -1 else 1
                                    } catch (ex: CancellationException) {
                                        throw ex
                                    } catch (ex: Exception) {
                                        c.notice = c.errorText(ex, "Couldn't change that")
                                    }
                                    busy.remove(e.id)
                                }
                                Unit
                            }
                            if (on) FilledTonalButton(onClick = toggle, enabled = busy[e.id] != true) { Text("Interested ✓") }
                            else OutlinedButton(onClick = toggle, enabled = busy[e.id] != true) { Text("Interested") }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ---------- Browse channels ----------

/** Pick which of a server's channels show in your list, or show them all. */
@Composable
fun BrowseChannelsScreen(c: DiscordClient, guildId: String) {
    val nav = LocalNav.current
    val g = c.guild(guildId)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Browse channels", g?.name, onBack = { nav.back() })
        if (g == null) {
            CenterNote("This server isn't loaded.")
            return@Column
        }
        val settings = c.settingsFor(guildId)
        val picking = settings?.optInOnly == true
        fun picked(id: String) = settings?.channels?.get(id)?.optedIn == true
        val groups = ordered(c.visibleChannels(g).filter { it.type == ChannelType.CATEGORY || it.type in shownTypes })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                SwitchRow(
                    "Show all channels",
                    if (picking) "Only the channels you tick show in your list. Channels that mention you always show."
                    else "Turn this off to see only the channels you tick.",
                    !picking,
                ) { c.setOptInMode(guildId, !it) }
            }
            if (picking && settings?.channels?.values?.none { it.optedIn } != false) {
                item {
                    Text(
                        "Tick at least one channel. Until you do, every channel still shows.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            for ((cat, kids) in groups) {
                if (cat != null) {
                    item(key = "cat-${cat.id}") {
                        val on = picked(cat.id)
                        Row(
                            Modifier.fillMaxWidth().clickable { c.setOptIn(cat, !on) }.padding(start = 16.dp, end = 4.dp, top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                cat.name,
                                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Checkbox(checked = on, onCheckedChange = { c.setOptIn(cat, it) })
                        }
                    }
                }
                items(kids, key = { it.id }) { ch ->
                    val byCategory = cat != null && picked(cat.id)
                    val on = picked(ch.id) || byCategory
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !byCategory) { c.setOptIn(ch, !on) }.padding(start = 24.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val fg = MaterialTheme.colorScheme.onSurfaceVariant
                        when {
                            isVoiceLike(ch) -> Icon(Icons2.Volume, contentDescription = null, modifier = Modifier.size(18.dp), tint = fg)
                            ch.isForum -> Icon(Icons2.Thread, contentDescription = null, modifier = Modifier.size(18.dp), tint = fg)
                            ch.type == ChannelType.ANNOUNCEMENT -> Icon(Icons2.Megaphone, contentDescription = null, modifier = Modifier.size(18.dp), tint = fg)
                            else -> Text("#", fontSize = 18.sp, color = fg)
                        }
                        Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        Checkbox(checked = on, enabled = !byCategory, onCheckedChange = { c.setOptIn(ch, it) })
                    }
                }
            }
        }
    }
}

// ---------- Server rules ----------

/** Shown at the top of a server you joined but whose rules you haven't accepted yet. */
@Composable
fun RulesBanner(c: DiscordClient, guildId: String) {
    var open by remember(guildId) { mutableStateOf(false) }
    Surface(
        onClick = { open = true },
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons2.Rules, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text("Finish joining", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("Read and accept the server rules to start talking.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
    if (open) RulesSheet(c, guildId) { open = false }
}

@Composable
private fun RulesSheet(c: DiscordClient, guildId: String, onClose: () -> Unit) {
    var form by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Answers by field: true for the rules, a choice's index, or text.
    val answers = remember { mutableStateMapOf<Int, Any>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(guildId) {
        try {
            form = c.api { it.memberVerification(guildId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = c.errorText(e, "Couldn't load the rules")
        }
    }
    AppSheet(onClose) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(c.guild(guildId)?.name ?: "Server rules", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            val f = form
            if (f == null) {
                Text(error ?: "Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
                return@Column
            }
            f.optString("description").takeIf { it.isNotBlank() && it != "null" }?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
            val fields = f.optJSONArray("form_fields")?.objects().orEmpty()
            fields.forEachIndexed { i, field ->
                val label = field.optString("label")
                when (field.optString("field_type")) {
                    "TERMS" -> {
                        SheetLabelInline(label.ifBlank { "Rules" })
                        val rules = field.optJSONArray("values")
                        for (r in 0 until (rules?.length() ?: 0)) {
                            Row(Modifier.padding(vertical = 4.dp)) {
                                Text("${r + 1}.", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
                                Text(rules!!.optString(r))
                            }
                        }
                        val agreed = answers[i] == true
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { answers[i] = !agreed }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = agreed, onCheckedChange = { answers[i] = it })
                            Text("I have read and agree to the rules")
                        }
                    }
                    "TEXT_INPUT", "PARAGRAPH" -> {
                        SheetLabelInline(label)
                        field.optString("description").takeIf { it.isNotBlank() && it != "null" }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
                        }
                        val single = field.optString("field_type") == "TEXT_INPUT"
                        val hint = field.optString("placeholder").takeIf { it.isNotBlank() && it != "null" }
                        OutlinedTextField(
                            value = answers[i] as? String ?: "",
                            onValueChange = { answers[i] = it.take(if (single) 150 else 1000) },
                            placeholder = if (hint != null) { { Text(hint) } } else null,
                            singleLine = single,
                            minLines = if (single) 1 else 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    "MULTIPLE_CHOICE" -> {
                        SheetLabelInline(label)
                        val choices = field.optJSONArray("choices")
                        for (k in 0 until (choices?.length() ?: 0)) {
                            RadioRow(choices!!.optString(k), answers[i] == k) { answers[i] = k }
                        }
                    }
                    else -> if (label.isNotBlank()) {
                        SheetLabelInline(label)
                        Text("This question can only be answered in the Discord app.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            fun answered(i: Int, field: JSONObject): Boolean = when (field.optString("field_type")) {
                "TERMS" -> answers[i] == true
                "TEXT_INPUT", "PARAGRAPH" -> (answers[i] as? String)?.isNotBlank() == true
                "MULTIPLE_CHOICE" -> answers[i] is Int
                else -> false
            }
            val ready = fields.withIndex().all { (i, field) -> !field.optBoolean("required", true) || answered(i, field) }
            Spacer(Modifier.height(16.dp))
            Button(
                enabled = ready && !busy,
                onClick = {
                    busy = true
                    val out = JSONArray()
                    fields.forEachIndexed { i, field ->
                        val copy = JSONObject(field.toString())
                        answers[i]?.let { copy.put("response", if (it is String) it.trim() else it) }
                        out.put(copy)
                    }
                    val body = JSONObject().put("version", f.opt("version")).put("form_fields", out)
                    scope.launch {
                        try {
                            val res = c.api { it.submitVerification(guildId, body) }
                            c.rulesPending.remove(guildId)
                            val status = res.optString("application_status")
                            c.notice = if (status.isBlank() || status == "APPROVED") "You're in. Welcome!"
                            else "Sent. A moderator will look at it before you can talk."
                            onClose()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            busy = false
                            c.notice = c.errorText(e, "Couldn't send your answers")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "Sending…" else "Submit") }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------- Who reacted ----------

/** Who reacted to a message, one emoji at a time. */
@Composable
fun ReactorsSheet(c: DiscordClient, m: Message, first: Reaction, onClose: () -> Unit) {
    val nav = LocalNav.current
    var picked by remember { mutableStateOf(first) }
    var people by remember { mutableStateOf<List<User>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(picked.apiKey) {
        people = null
        error = null
        try {
            people = c.api { it.reactors(m.channelId, m.id, picked.apiKey) }.objects().map { Parse.user(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = c.errorText(e, "Couldn't load who reacted")
        }
    }
    AppSheet(onClose) {
        Text(
            "Reactions",
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        FlowRow(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (r in m.reactions) {
                FilterChip(
                    selected = r.apiKey == picked.apiKey,
                    onClick = { picked = r },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val id = r.emojiId
                            if (id != null) AsyncImage(io.github.idea90.cordial.data.Cdn.emoji(id, r.animated), contentDescription = r.name, modifier = Modifier.size(18.dp))
                            else Text(r.name, fontSize = 16.sp)
                            Text(r.count.toString(), modifier = Modifier.padding(start = 6.dp))
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val list = people
        when {
            list == null -> Text(error ?: "Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
            list.isEmpty() -> Text("No one anymore.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
            else -> for (u in list) {
                val gid = c.channel(m.channelId)?.guildId
                Row(
                    Modifier.fillMaxWidth().clickable { onClose(); nav.profile = u.id to gid }.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(u, 36.dp)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(c.member(gid, u.id)?.nick ?: u.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("@" + u.username, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ---------- Thread join bar ----------

/** Above the composer in a thread you haven't joined. */
@Composable
fun ThreadJoinBar(c: DiscordClient, t: Channel) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons2.Thread, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Text(
            "You're not in this thread",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(start = 10.dp).weight(1f),
        )
        TextButton(onClick = { c.joinThread(t, true) }) { Text("Join") }
    }
}

// ---------- Slowmode ----------

/** "Slowmode: 10s between messages", counting down after you send. */
@Composable
fun SlowmodeLine(seconds: Int, until: Long) {
    val now by produceState(System.currentTimeMillis(), until) {
        while (System.currentTimeMillis() < until) { value = System.currentTimeMillis(); delay(250) }
        value = System.currentTimeMillis()
    }
    val left = ((until - now + 999) / 1000).toInt()
    val span = when {
        seconds >= 3600 -> "${seconds / 3600}h"
        seconds >= 60 -> "${seconds / 60}m"
        else -> "${seconds}s"
    }
    Text(
        if (left > 0) "Slowmode: you can send again in ${left}s" else "Slowmode: $span between messages",
        style = MaterialTheme.typography.labelSmall,
        color = if (left > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp),
    )
}
