@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.idea90.cordial.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.data.Parse
import io.github.idea90.cordial.data.Permissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// AutoMod rules and webhooks, both under Server settings.

/** Rules loaded by the list, so the editor opens on the same copy. */
private object AutoModCache {
    val rules = HashMap<String, JSONObject>()
}

private val triggerNames = mapOf(
    1 to "Custom words",
    3 to "Suspected spam",
    4 to "Commonly flagged words",
    5 to "Mention spam",
    6 to "Member profile names",
)

private val triggerAbout = mapOf(
    1 to "Block messages with words or patterns you list.",
    3 to "Block messages Discord thinks are spam.",
    4 to "Block profanity, sexual content or slurs from Discord's own lists.",
    5 to "Block messages that ping too many people.",
)

private fun strings(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optString(it).ifBlank { null } }

private fun lines(text: String): List<String> = text.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }

/** Route "automod/{guildId}": the server's AutoMod rules, each with an on/off switch. */
@Composable
fun AutoModScreen(c: DiscordClient, guildId: String) {
    val nav = LocalNav.current
    val g = c.guild(guildId)
    val scope = rememberCoroutineScope()
    val rules = remember { mutableStateListOf<JSONObject>() }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    // Reload each time the screen shows, so edits made in the rule editor appear.
    LaunchedEffect(guildId, nav.top) {
        if (nav.top != "automod/$guildId") return@LaunchedEffect
        try {
            val a = c.api { it.automodRules(guildId) }
            val list = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            AutoModCache.rules.clear()
            list.forEach { AutoModCache.rules[it.optString("id")] = it }
            rules.clear(); rules.addAll(list)
        } catch (e: Exception) {
            failed = true
            c.notice = c.errorText(e, "Couldn't load AutoMod")
        }
        loaded = true
    }
    SettingsPage("AutoMod") {
        item {
            Text(
                "AutoMod checks messages before anyone sees them, and can block them, alert your mods or time people out.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
        }
        if (!loaded) item { Text("Loading…", modifier = Modifier.padding(24.dp)) }
        else if (failed) item { Text("Couldn't load the rules.", modifier = Modifier.padding(24.dp)) }
        else item {
            SettingsGroup("Rules") {
                if (rules.isEmpty()) GroupNote("No rules yet.")
                for ((i, r) in rules.withIndex()) {
                    val type = r.optInt("trigger_type")
                    NiceSwitch(
                        Icons2.Shield, r.optString("name"), triggerNames[type] ?: "Rule", r.optBoolean("enabled"), SetTone.Primary,
                    ) { on ->
                        val id = r.optString("id")
                        scope.launch {
                            try {
                                val updated = c.api { it.editAutomodRule(guildId, id, JSONObject().put("enabled", on)) }
                                AutoModCache.rules[id] = updated
                                if (i < rules.size && rules[i].optString("id") == id) rules[i] = updated
                            } catch (e: Exception) {
                                c.notice = c.errorText(e, "Couldn't change the rule")
                            }
                        }
                    }
                    NiceRow(Icons2.Edit, "Edit " + r.optString("name"), null, SetTone.Secondary) { nav.push("amrule/$guildId/${r.optString("id")}") }
                }
                NiceRow(Icons.Filled.Add, "Create rule", null, SetTone.Tertiary) { picking = true }
            }
        }
    }
    if (picking) {
        val have = rules.map { it.optInt("trigger_type") }.toSet()
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("What should it catch?") },
            text = {
                Column {
                    for (t in listOf(1, 4, 3, 5)) {
                        // Servers get one of each kind except custom words.
                        val taken = t != 1 && t in have
                        SheetItem(
                            triggerNames.getValue(t), Icons2.Shield,
                            sub = if (taken) "This server already has one." else triggerAbout[t],
                        ) { if (!taken) { picking = false; nav.push("amrule/$guildId/new$t") } }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        )
    }
}

private val amTimeouts = listOf(60 to "60 seconds", 300 to "5 minutes", 600 to "10 minutes", 3600 to "1 hour", 86_400 to "1 day", 604_800 to "1 week")

/** Route "amrule/{guildId}/{ruleId}" or "amrule/{guildId}/new{type}": one rule's triggers, actions and exceptions. */
@Composable
fun AutoModRuleScreen(c: DiscordClient, arg: String) {
    val nav = LocalNav.current
    val gid = arg.substringBefore('/')
    val rid = arg.substringAfter('/', "")
    val g = c.guild(gid)
    val isNew = rid.startsWith("new")
    val old = if (isNew) null else AutoModCache.rules[rid]
    if (g == null || (!isNew && old == null)) { CenterNote("This rule isn't loaded. Go back and open it again."); return }
    val type = if (isNew) rid.removePrefix("new").toIntOrNull() ?: 1 else old!!.optInt("trigger_type")
    val meta = old?.optJSONObject("trigger_metadata") ?: JSONObject()
    val oldActions = (0 until (old?.optJSONArray("actions")?.length() ?: 0)).mapNotNull { old!!.optJSONArray("actions")!!.optJSONObject(it) }
    fun action(t: Int) = oldActions.firstOrNull { it.optInt("type") == t }

    var name by remember(arg) { mutableStateOf(old?.optString("name") ?: triggerNames[type] ?: "New rule") }
    var enabled by remember(arg) { mutableStateOf(old?.optBoolean("enabled") ?: true) }
    var keywords by remember(arg) { mutableStateOf(strings(meta.optJSONArray("keyword_filter")).joinToString("\n")) }
    var regex by remember(arg) { mutableStateOf(strings(meta.optJSONArray("regex_patterns")).joinToString("\n")) }
    var allow by remember(arg) { mutableStateOf(strings(meta.optJSONArray("allow_list")).joinToString("\n")) }
    var presets by remember(arg) {
        mutableStateOf((0 until (meta.optJSONArray("presets")?.length() ?: 0)).map { meta.optJSONArray("presets")!!.optInt(it) }.toSet().ifEmpty { if (isNew) setOf(1, 3) else emptySet() })
    }
    var mentionLimit by remember(arg) { mutableStateOf(meta.optInt("mention_total_limit", 5).toString()) }
    var raid by remember(arg) { mutableStateOf(meta.optBoolean("mention_raid_protection_enabled")) }
    var block by remember(arg) { mutableStateOf(if (isNew) true else action(1) != null) }
    var blockMessage by remember(arg) { mutableStateOf(action(1)?.optJSONObject("metadata")?.optString("custom_message").orEmpty()) }
    var alertChannel by remember(arg) { mutableStateOf(action(2)?.optJSONObject("metadata")?.optString("channel_id")?.ifBlank { null }) }
    var timeout by remember(arg) { mutableStateOf(action(3)?.optJSONObject("metadata")?.optInt("duration_seconds")?.takeIf { it > 0 }) }
    var exemptRoles by remember(arg) { mutableStateOf(strings(old?.optJSONArray("exempt_roles")).toSet()) }
    var exemptChannels by remember(arg) { mutableStateOf(strings(old?.optJSONArray("exempt_channels")).toSet()) }
    var dialog by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val textChannels = orderedChannels(g).filter { it.type == ChannelType.TEXT || it.type == ChannelType.ANNOUNCEMENT }
    val timeoutAllowed = type == 1 || type == 5

    fun save() {
        val acts = JSONArray()
        if (block) acts.put(JSONObject().put("type", 1).put("metadata", JSONObject().apply { if (blockMessage.isNotBlank()) put("custom_message", blockMessage.trim().take(150)) }))
        alertChannel?.let { acts.put(JSONObject().put("type", 2).put("metadata", JSONObject().put("channel_id", it))) }
        if (timeoutAllowed) timeout?.let { acts.put(JSONObject().put("type", 3).put("metadata", JSONObject().put("duration_seconds", it))) }
        if (acts.length() == 0) { c.notice = "Pick at least one thing for it to do."; return }
        val m = JSONObject()
        when (type) {
            1 -> {
                m.put("keyword_filter", JSONArray(lines(keywords).take(1000)))
                // Patterns may hold commas, so only new lines split them.
                m.put("regex_patterns", JSONArray(regex.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(10)))
                m.put("allow_list", JSONArray(lines(allow).take(100)))
                if (lines(keywords).isEmpty() && regex.isBlank()) { c.notice = "Add some words or patterns to block."; return }
            }
            4 -> {
                if (presets.isEmpty()) { c.notice = "Pick at least one list."; return }
                m.put("presets", JSONArray(presets.sorted())).put("allow_list", JSONArray(lines(allow).take(1000)))
            }
            5 -> m.put("mention_total_limit", mentionLimit.toIntOrNull()?.coerceIn(1, 50) ?: 5).put("mention_raid_protection_enabled", raid)
        }
        val body = JSONObject()
            .put("name", name.trim().ifBlank { triggerNames[type] ?: "Rule" }.take(100))
            .put("event_type", 1)
            .put("actions", acts)
            .put("enabled", enabled)
            .put("exempt_roles", JSONArray(exemptRoles.toList()))
            .put("exempt_channels", JSONArray(exemptChannels.toList()))
        if (type != 3) body.put("trigger_metadata", m)
        if (isNew) body.put("trigger_type", type)
        busy = true
        scope.launch {
            try {
                val saved = c.api { if (isNew) it.createAutomodRule(gid, body) else it.editAutomodRule(gid, rid, body) }
                AutoModCache.rules[saved.optString("id")] = saved
                c.notice = "Rule saved."
                nav.back()
            } catch (e: Exception) {
                c.notice = c.errorText(e, "Couldn't save the rule")
            }
            busy = false
        }
    }

    SettingsPage(if (isNew) "New rule" else "Edit rule", actions = {
        TextButton(enabled = !busy, onClick = { save() }) { Text("Save", fontWeight = FontWeight.Bold) }
    }) {
        item {
            SettingsGroup(triggerNames[type] ?: "Rule") {
                SettingsField("Rule name", name, true) { name = it.take(100) }
                NiceSwitch(Icons2.Shield, "On", "Turn it off to keep it without using it.", enabled, SetTone.Primary) { enabled = it }
            }
        }
        item {
            SettingsGroup("What it catches") {
                when (type) {
                    1 -> {
                        GroupNote("One per line. Use * as a wildcard: cat* matches cats and catalog, *cat* matches anywhere.")
                        SettingsField("Words to block", keywords, true, singleLine = false) { keywords = it }
                        SettingsField("Regex patterns (one per line, up to 10)", regex, true, singleLine = false) { regex = it }
                        SettingsField("Allowed words", allow, true, singleLine = false) { allow = it }
                    }
                    4 -> {
                        for ((p, label) in listOf(1 to "Profanity", 2 to "Sexual content", 3 to "Slurs")) {
                            NiceSwitch(Icons2.Shield, label, null, p in presets, SetTone.Primary) { on -> presets = if (on) presets + p else presets - p }
                        }
                        SettingsField("Allowed words", allow, true, singleLine = false) { allow = it }
                    }
                    5 -> {
                        SettingsField("Most mentions in one message (1 to 50)", mentionLimit, true) { mentionLimit = it.filter(Char::isDigit).take(2) }
                        NiceSwitch(Icons2.People, "Raid protection", "Spot sudden waves of mention spam.", raid, SetTone.Secondary) { raid = it }
                    }
                    else -> GroupNote(triggerAbout[type] ?: "Discord decides what this catches.")
                }
            }
        }
        item {
            SettingsGroup("What it does") {
                NiceSwitch(Icons2.Lock, "Block the message", "It isn't sent, and they see why.", block, SetTone.Primary) { block = it }
                if (block) SettingsField("Message they see (optional)", blockMessage, true) { blockMessage = it.take(150) }
                NiceRow(
                    Icons2.Bell, "Alert a channel",
                    alertChannel?.let { id -> textChannels.firstOrNull { it.id == id }?.let { "#" + it.name } } ?: "Off",
                    SetTone.Secondary,
                ) { dialog = 1 }
                if (timeoutAllowed) NiceRow(
                    Icons2.Alarm, "Time them out", timeout?.let { t -> amTimeouts.firstOrNull { it.first == t }?.second ?: "${t}s" } ?: "Off",
                    SetTone.Secondary,
                ) { dialog = 2 }
            }
        }
        item {
            SettingsGroup("Exceptions") {
                NiceRow(Icons2.Shield, "Roles it skips", if (exemptRoles.isEmpty()) "None" else "${exemptRoles.size} roles", SetTone.Tertiary) { dialog = 3 }
                NiceRow(Icons2.Hash, "Channels it skips", if (exemptChannels.isEmpty()) "None" else "${exemptChannels.size} channels", SetTone.Tertiary) { dialog = 4 }
            }
        }
        if (!isNew) item {
            SettingsGroup("Delete") {
                NiceRow(Icons.Filled.Delete, "Delete rule", null, SetTone.Error) { dialog = 5 }
            }
        }
    }
    when (dialog) {
        1 -> PickOneDialog("Alert a channel", listOf<Pair<String?, String>>(null to "Off") + textChannels.map { it.id to "#" + it.name }, alertChannel, onClose = { dialog = 0 }) { alertChannel = it }
        2 -> PickOneDialog("Time them out", listOf<Pair<Int?, String>>(null to "Off") + amTimeouts.map { it.first to it.second }, timeout, onClose = { dialog = 0 }) { timeout = it }
        3 -> PickManyDialog(
            "Roles it skips", g.roles.filter { it.id != g.id }.sortedByDescending { it.position }.map { it.id to it.name }, exemptRoles,
            onClose = { dialog = 0 },
        ) { exemptRoles = it }
        4 -> PickManyDialog(
            "Channels it skips", orderedChannels(g).filter { it.type != ChannelType.VOICE && it.type != ChannelType.STAGE }
                .map { it.id to if (it.type == ChannelType.CATEGORY) it.name.uppercase() else "#" + it.name },
            exemptChannels, onClose = { dialog = 0 },
        ) { exemptChannels = it }
        5 -> AlertDialog(
            onDismissRequest = { dialog = 0 },
            title = { Text("Delete $name?") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = 0
                    scope.launch {
                        try {
                            c.api { it.deleteAutomodRule(gid, rid) }
                            AutoModCache.rules.remove(rid)
                            c.notice = "Rule deleted."
                            nav.back()
                        } catch (e: Exception) {
                            c.notice = c.errorText(e, "Couldn't delete the rule")
                        }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = 0 }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun <T> PickOneDialog(title: String, options: List<Pair<T, String>>, current: T, onClose: () -> Unit, onPick: (T) -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                for ((v, label) in options) RadioRow(label, v == current) { onPick(v); onClose() }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun PickManyDialog(title: String, options: List<Pair<String, String>>, current: Set<String>, onClose: () -> Unit, onDone: (Set<String>) -> Unit) {
    var picked by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                if (options.isEmpty()) Text("Nothing to pick.")
                for ((id, label) in options) {
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = if (id in picked) picked - id else picked + id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = id in picked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(picked); onClose() }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

// ---------- Webhooks ----------

private class Hook(
    val id: String, val name: String, val channelId: String?, val avatar: String?, val token: String?,
    val by: String?, val type: Int,
) {
    val url: String? get() = token?.let { "https://discord.com/api/webhooks/$id/$it" }
    val avatarUrl: String? get() = avatar?.let { "https://cdn.discordapp.com/avatars/$id/$it.png?size=64" }
}

private fun hook(o: JSONObject) = Hook(
    id = o.optString("id"),
    name = o.optString("name").ifBlank { "Webhook" },
    channelId = o.optString("channel_id").takeIf { it.isNotBlank() && it != "null" },
    avatar = o.optString("avatar").takeIf { it.isNotBlank() && it != "null" },
    token = o.optString("token").takeIf { it.isNotBlank() && it != "null" },
    by = o.optJSONObject("user")?.let { Parse.user(it).displayName },
    type = o.optInt("type", 1),
)

/** Route "webhooks/{guildId}": every webhook in the server, to copy, rename, move or delete. */
@Composable
fun WebhooksScreen(c: DiscordClient, guildId: String) {
    val nav = LocalNav.current
    val g = c.guild(guildId)
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val hooks = remember { mutableStateListOf<Hook>() }
    var loaded by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Hook?>(null) }
    var dialog by remember { mutableStateOf(0) }
    LaunchedEffect(guildId) {
        try {
            val a = c.api { it.guildWebhooks(guildId) }
            hooks.clear()
            hooks.addAll((0 until a.length()).mapNotNull { a.optJSONObject(it) }.map(::hook))
        } catch (e: Exception) {
            c.notice = c.errorText(e, "Couldn't load the webhooks")
        }
        loaded = true
    }
    if (g == null) { CenterNote("This server isn't loaded."); return }
    val channels = orderedChannels(g).filter { it.type == ChannelType.TEXT || it.type == ChannelType.ANNOUNCEMENT || it.isForum }
    fun replace(o: JSONObject) {
        val h = hook(o)
        val i = hooks.indexOfFirst { it.id == h.id }
        if (i >= 0) hooks[i] = h else hooks.add(0, h)
    }
    fun run(what: String, block: suspend () -> Unit) {
        scope.launch { try { block() } catch (e: Exception) { c.notice = c.errorText(e, what) } }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            BackBar("Webhooks", subtitle = g.name, onBack = { nav.back() }, actions = {
                androidx.compose.material3.IconButton(onClick = { dialog = 1 }) {
                    androidx.compose.material3.Icon(Icons.Filled.Add, contentDescription = "Create webhook")
                }
            })
            when {
                !loaded -> CenterNote("", loading = true)
                hooks.isEmpty() -> CenterNote("No webhooks yet. Tap + to make one, then paste its link into an app or bot that posts to Discord.")
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
                    items(hooks.toList(), key = { it.id }) { h ->
                        Row(
                            Modifier.fillMaxWidth().clickable { open = h }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconOrInitials(h.avatarUrl, h.name, 40.dp, CircleShape)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(h.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val where = h.channelId?.let { id -> g.channels.firstOrNull { it.id == id }?.let { "#" + it.name } } ?: "No channel"
                                Text(
                                    where + (h.by?.let { " · made by $it" } ?: "") + if (h.type == 2) " · follows a channel" else "",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    open?.let { h ->
        AppSheet({ open = null }) {
            Text(h.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            h.url?.let { url ->
                SheetItem("Copy webhook URL", Icons2.Link, sub = "Anyone with it can post here. Keep it secret.") {
                    clipboard.setText(AnnotatedString(url)); c.notice = "Webhook URL copied."; open = null
                }
            }
            SheetItem("Rename", Icons2.Edit) { dialog = 2 }
            SheetItem("Move to another channel", Icons2.Hash) { dialog = 3 }
            SheetItem("Change picture", Icons2.Camera) { dialog = 4 }
            SheetItem("Delete", color = MaterialTheme.colorScheme.error) { dialog = 5 }
        }
    }
    val h = open
    when (dialog) {
        1 -> {
            var name by remember { mutableStateOf("Captain Hook") }
            var ch by remember { mutableStateOf(channels.firstOrNull()?.id) }
            AlertDialog(
                onDismissRequest = { dialog = 0 },
                title = { Text("Create webhook") },
                text = {
                    Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(value = name, onValueChange = { name = it.take(80) }, singleLine = true, label = { Text("Name") })
                        Text("Posts in", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        for (x in channels) RadioRow("#" + x.name, ch == x.id) { ch = x.id }
                    }
                },
                confirmButton = {
                    TextButton(enabled = name.isNotBlank() && ch != null, onClick = {
                        dialog = 0
                        run("Couldn't make the webhook") {
                            val o = c.api { it.createWebhook(ch!!, name.trim()) }
                            replace(o)
                            hook(o).url?.let { clipboard.setText(AnnotatedString(it)); c.notice = "Webhook made. Its URL is copied." }
                        }
                    }) { Text("Create") }
                },
                dismissButton = { TextButton(onClick = { dialog = 0 }) { Text("Cancel") } },
            )
        }
        2 -> if (h != null) TextFieldDialog("Rename webhook", "Name", h.name, max = 80, onClose = { dialog = 0 }) { n ->
            open = null
            run("Couldn't rename it") { replace(c.api { it.editWebhook(h.id, JSONObject().put("name", n.trim().ifBlank { h.name })) }) }
        }
        3 -> if (h != null) PickOneDialog("Move to", channels.map { it.id to "#" + it.name }, h.channelId ?: "", onClose = { dialog = 0 }) { id ->
            open = null
            run("Couldn't move it") { replace(c.api { it.editWebhook(h.id, JSONObject().put("channel_id", id)) }) }
        }
        4 -> if (h != null) MediaPickerSheet(
            onDismiss = { dialog = 0 },
            onPicked = pick@{ picked ->
                dialog = 0
                open = null
                val item = picked.firstOrNull() ?: return@pick
                run("Couldn't change the picture") {
                    val data = withContext(Dispatchers.IO) { imageDataUri(context, item.uri, item.mime, 256, 256) } ?: throw java.io.IOException()
                    replace(c.api { it.editWebhook(h.id, JSONObject().put("avatar", data)) })
                }
            },
            max = 1, imagesOnly = true, title = "Webhook picture",
        )
        5 -> if (h != null) AlertDialog(
            onDismissRequest = { dialog = 0 },
            title = { Text("Delete ${h.name}?") },
            text = { Text("Apps using its URL can't post anymore.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = 0; open = null
                    run("Couldn't delete it") { c.api { it.deleteWebhook(h.id) }; hooks.removeAll { it.id == h.id }; c.notice = "Webhook deleted." }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = 0 }) { Text("Cancel") } },
        )
    }
}

internal fun canAutoMod(c: DiscordClient, g: Guild) = c.canGuild(g, Permissions.MANAGE_GUILD)
internal fun canWebhooks(c: DiscordClient, g: Guild) = c.canGuild(g, Permissions.MANAGE_WEBHOOKS)
