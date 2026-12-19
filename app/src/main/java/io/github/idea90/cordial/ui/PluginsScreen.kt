@file:OptIn(ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.LookOverride
import io.github.idea90.cordial.data.Plugin
import io.github.idea90.cordial.data.PluginException
import io.github.idea90.cordial.data.PluginFormat
import io.github.idea90.cordial.data.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plugins: turn them on and off, add your own from a file or pasted text, and share them. */
@Composable
fun PluginsScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val store = c.prefs.plugins
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<Plugin?>(null) }
    var help by remember { mutableStateOf(false) }
    var confirmOn by remember { mutableStateOf<Plugin?>(null) }
    fun toggle(p: Plugin, on: Boolean) {
        if (on && p.hasScript && (p.permissions.isNotEmpty() || p.network.isNotEmpty())) confirmOn = p else store.setOn(p.id, on)
    }
    val scheme = MaterialTheme.colorScheme
    val dark = isDark(c.prefs)

    // A plugin is checked first, then shown to you, and only added when you say so.
    var review by remember { mutableStateOf<Pair<Plugin, String>?>(null) }
    fun installText(text: String): Boolean = try {
        review = PluginFormat.parse(text) to text
        true
    } catch (e: PluginException) {
        error = e.message
        false
    } catch (e: Exception) {
        error = "This isn't a Librecord plugin."
        false
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readNBytesCompat(PluginFormat.MAX_BYTES + 1)
                        if (bytes.size > PluginFormat.MAX_BYTES) null else String(bytes, Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            if (text == null) error = "That file couldn't be read, or it's bigger than 256 KB." else installText(text)
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Plugins", onBack = { nav.back() }) {
            Box {
                TextButton(onClick = { menu = true }) { Text("Add") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("From a file") }, onClick = {
                        menu = false
                        // Any file: phones label .js and .json files differently, and Librecord checks the file itself.
                        pick.launch(arrayOf("*/*"))
                    })
                    DropdownMenuItem(text = { Text("Paste the text") }, onClick = { menu = false; pasting = true })
                }
            }
        }
        val yours = store.all.filter { !it.builtIn }
        val builtIn = store.all.filter { it.builtIn }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Change Librecord without changing the app", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Plugins add themes, looks, text shortcuts, and with a script, their own buttons, pages and tools. " +
                                "Scripts run in a locked box: they only get what you allow, and never your sign-in token.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { help = true }) { Text("Make your own") }
                            TextButton(onClick = { shareText(context, "My Librecord look", myLookPlugin(c, scheme, dark)) }) { Text("Share my look") }
                        }
                    }
                }
            }
            io.github.idea90.cordial.plugins.Scripts.engineProblem.value?.let { problem ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Text(
                            "Script plugins can't run on this phone ($problem). Settings-only plugins still work.",
                            color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
            item {
                SettingsGroup("Yours") {
                    if (yours.isEmpty()) {
                        Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
                            Text(
                                "No plugins of your own yet. Tap Add to open a plugin file, or paste one someone sent you.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    for (p in yours) PluginRow(p, store.isOn(p.id), onToggle = { toggle(p, it) }) { open = p }
                }
            }
            item {
                SettingsGroup("Comes with Librecord") {
                    for (p in builtIn) PluginRow(p, store.isOn(p.id), onToggle = { toggle(p, it) }) { open = p }
                }
            }
            item {
                Text(
                    "When two plugins change the same thing, the one lower in the list wins. A plugin's look wins over your own Appearance settings while it's on.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
                )
            }
        }
    }

    if (pasting) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasting = false },
            title = { Text("Paste a plugin") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= PluginFormat.MAX_BYTES) text = it },
                    placeholder = { Text("{ \"librecord\": 1, … }") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp),
                )
            },
            confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { installText(text) }) { Text("Next") } },
            dismissButton = { TextButton(onClick = { pasting = false }) { Text("Cancel") } },
        )
    }
    error?.let { msg ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("Couldn't add the plugin") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
        )
    }
    review?.let { (p, text) ->
        val replacing = store.all.any { it.id == p.id && !it.builtIn }
        AlertDialog(
            onDismissRequest = { review = null },
            title = { Text("Are you sure you want to add this?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val by = listOfNotNull(p.author.ifEmpty { null }?.let { "by $it" }, p.version.ifEmpty { null }?.let { "version $it" })
                    if (by.isNotEmpty()) Text(by.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (p.description.isNotEmpty()) Text(p.description)
                    if (io.github.idea90.cordial.data.PluginFormat.looksLikeToken(text)) {
                        WarningBox(
                            "This file has something in it that looks like a Discord sign-in token. Someone may be trying to trick you. " +
                                "Don't add it unless you made it yourself, and never share your own token."
                        )
                    }
                    PluginPowers(p)
                    if (p.replacements.isNotEmpty()) {
                        for ((from, to) in p.replacements.sortedBy { it.first }) {
                            Text("$from → $to", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (replacing) Text("It replaces the plugin with the same id that you already have.", style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (p.hasScript) "Only add plugins from people you trust. Whatever it can do, it can never see your Discord sign-in token, your files or other apps."
                        else "This plugin is only settings: it can't run code, go online, or see your messages or your Discord sign-in.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        store.install(text)
                        c.notice = "Added ${p.name}. It's on."
                        pasting = false
                    } catch (e: PluginException) {
                        error = e.message
                    } catch (e: Exception) {
                        error = "That plugin couldn't be saved."
                    }
                    review = null
                }) { Text(if (p.hasScript) "Add anyway" else "Add") }
            },
            dismissButton = { TextButton(onClick = { review = null }) { Text("Cancel") } },
        )
    }
    confirmOn?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmOn = null },
            title = { Text("Turn on ${p.name}?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { PluginPowers(p) } },
            confirmButton = { TextButton(onClick = { store.setOn(p.id, true); confirmOn = null }) { Text("Turn on") } },
            dismissButton = { TextButton(onClick = { confirmOn = null }) { Text("Cancel") } },
        )
    }
    open?.let { p -> PluginDetails(c, p) { open = null } }
    if (help) FormatHelp(c) { help = false }
}

/** What a plugin can do, in plain words: always the token line, then each permission. */
@Composable
private fun PluginPowers(p: Plugin) {
    Text("What it can do", fontWeight = FontWeight.SemiBold)
    Text(p.summary(), style = MaterialTheme.typography.bodyMedium)
    if (p.hasScript) {
        val lines = buildList {
            add("Add buttons and pages to Librecord, and keep its own notes on this phone")
            for (perm in p.permissions.sorted()) io.github.idea90.cordial.data.PluginPermission.described[perm]?.let { add(it) }
            if (p.network.isNotEmpty()) add("Reach these websites: " + p.network.joinToString(", "))
        }
        for (l in lines) Text("• $l", style = MaterialTheme.typography.bodyMedium)
        if (io.github.idea90.cordial.data.PluginPermission.READ_MESSAGES in p.permissions && p.network.isNotEmpty()) {
            WarningBox("It can read your messages and also reach the internet, so it could send what it reads to those websites.")
        }
        if (io.github.idea90.cordial.data.PluginPermission.SEND_MESSAGES in p.permissions) {
            WarningBox("It can send messages that look like they came from you.")
        }
    }
    Text("• Never: see your sign-in token, your files, other apps, or Discord's servers directly", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
}

@Composable
private fun WarningBox(text: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
        Text(text, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
    }
}

@Composable
private fun PluginRow(p: Plugin, on: Boolean, onToggle: (Boolean) -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val swatches = p.themes.take(3)
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(
                swatches.firstOrNull()?.let { Color(it.primary) } ?: MaterialTheme.colorScheme.tertiaryContainer
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons2.Extension, contentDescription = null, modifier = Modifier.size(20.dp),
                tint = swatches.firstOrNull()?.let { if (Color(it.primary).luminanceOf() > 0.5f) Color.Black else Color.White }
                    ?: MaterialTheme.colorScheme.onTertiaryContainer)
        }
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Text(p.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.summary(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Switch(checked = on, onCheckedChange = onToggle)
    }
}

@Composable
private fun PluginDetails(c: DiscordClient, p: Plugin, onClose: () -> Unit) {
    val context = LocalContext.current
    val store = c.prefs.plugins
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Column {
                Text(p.name)
                val by = listOfNotNull(p.author.ifEmpty { null }?.let { "by $it" }, p.version.ifEmpty { null }?.let { "version $it" })
                if (by.isNotEmpty()) Text(by.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (p.description.isNotEmpty()) Text(p.description)
                if (p.themes.isNotEmpty()) {
                    Text("Themes", fontWeight = FontWeight.SemiBold)
                    for (t in p.themes) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ThemeDots(t)
                            Text(t.name, modifier = Modifier.weight(1f).padding(start = 10.dp))
                            TextButton(onClick = {
                                if (!store.isOn(p.id)) store.setOn(p.id, true)
                                c.prefs.setTheme(t.id)
                                c.notice = "Using ${t.name}."
                            }) { Text(if (c.prefs.theme == t.id) "In use" else "Use") }
                        }
                    }
                }
                if (!p.look.isEmpty) {
                    Text("Look", fontWeight = FontWeight.SemiBold)
                    Text("Changes " + p.look.describe().joinToString(", ") + ".", style = MaterialTheme.typography.bodyMedium)
                }
                if (p.reactions.isNotEmpty()) {
                    Text("Quick reactions", fontWeight = FontWeight.SemiBold)
                    Text(p.reactions.joinToString("  "), style = MaterialTheme.typography.titleMedium)
                }
                if (p.replacements.isNotEmpty()) {
                    Text("Text shortcuts", fontWeight = FontWeight.SemiBold)
                    for ((from, to) in p.replacements.sortedBy { it.first }) {
                        Row {
                            Text(from, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(110.dp))
                            Text(to, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!p.tweaks.isEmpty) {
                    Text("Tweaks", fontWeight = FontWeight.SemiBold)
                    Text(p.tweaks.describe().joinToString(", ").replaceFirstChar { it.uppercase() } + ".", style = MaterialTheme.typography.bodyMedium)
                }
                if (p.hasScript) {
                    PluginPowers(p)
                    val log = io.github.idea90.cordial.plugins.Scripts.logs[p.id].orEmpty()
                    if (log.isNotEmpty()) {
                        Text("Log", fontWeight = FontWeight.SemiBold)
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.medium) {
                            Text(log.takeLast(15).joinToString("\n"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = {
            Row {
                TextButton(onClick = { shareText(context, p.name, PluginFormat.toJson(p)) }) { Text("Share") }
                if (!p.builtIn) TextButton(onClick = { confirmDelete = true }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        },
    )
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${p.name}?") },
            text = { Text("It's removed from this phone. You can add it again from its file.") },
            confirmButton = {
                TextButton(onClick = { store.delete(p.id); confirmDelete = false; onClose() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** How to write a plugin, with a starting point to copy. */
@Composable
private fun FormatHelp(c: DiscordClient, onClose: () -> Unit) {
    val context = LocalContext.current
    val sample = remember { SAMPLE_PLUGIN.trimIndent() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Make your own plugin") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "A plugin is a JSON file. Copy this, change what you like, save it as a .json file and add it here. " +
                        "Every part except librecord, id and name is optional.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.medium) {
                    Text(sample, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
                Text(
                    "Fonts: default, rounded, condensed, serif, mono. Shapes: circle, rounded, square (server icons also morph). " +
                        "Layouts: cozy, compact, bubbles. Roundness is 0 to 2. Colors are #RRGGBB.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("With a script", fontWeight = FontWeight.SemiBold)
                Text(
                    "Save a .js file that starts with the settings in a comment, then JavaScript. The script talks to Librecord through lc:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.medium) {
                    Text(SAMPLE_SCRIPT.trimIndent(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
                Text(
                    "Always allowed: lc.addButton (slots home, chat, message), lc.addPage and lc.openPage (text, button, switch, input, row, card, divider), " +
                        "lc.toast, lc.log, lc.storage, lc.setTimeout, lc.openChannel, lc.me.\n" +
                        "messages.read: lc.guilds, lc.channels, lc.dms, lc.unread, lc.messages, lc.on('message').\n" +
                        "read_state: lc.markRead, lc.markChannelsRead, lc.markAllRead.\nmessages.send: lc.send (5 a minute).\n" +
                        "composer: lc.on('send') to change what you send.\nnetwork: lc.fetch, only to the websites you list.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = {
            TextButton(onClick = {
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Librecord plugin", sample))
                c.notice = "Copied."
            }) { Text("Copy") }
        },
    )
}

private const val SAMPLE_PLUGIN = """
{
  "librecord": 1,
  "id": "my-plugin",
  "name": "My plugin",
  "author": "you",
  "version": "1.0",
  "description": "What it does.",
  "themes": [
    { "id": "night", "name": "Night", "dark": true,
      "background": "#101418", "card": "#1A2028",
      "text": "#E8ECF2", "subtext": "#8C96A5",
      "primary": "#FF8A3D", "secondary": "#3DD6FF",
      "font": "rounded", "roundness": 1.2 }
  ],
  "look": { "messageStyle": "bubbles", "avatarShape": "rounded" },
  "reactions": ["🔥", "💯", "😂", "👀"],
  "replacements": { ":wave:": "👋 hey!" },
  "tweaks": { "hideTyping": false, "plainNames": false }
}
"""

private const val SAMPLE_SCRIPT = """
/* @librecord {
  "librecord": 1,
  "id": "hello",
  "name": "Hello",
  "permissions": ["read_state"]
} */
lc.addButton({
  id: 'hi', slot: 'home', label: 'Hello',
  onClick: function () {
    var n = lc.markAllRead();
    lc.toast('Read ' + n + ' chats');
  }
});
"""

/** The full themes as tiles to pick from, starting with colors from your accent. */
@Composable
internal fun ThemeGallery(c: DiscordClient) {
    val p = c.prefs
    val picked = pickedTheme(p)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val accent = p.accent.toAccentColor()
        val accentDark = when (p.themeMode) {
            "light" -> false
            "system" -> androidx.compose.foundation.isSystemInDarkTheme()
            else -> true
        }
        val s = accentScheme(accent, accentDark, p.tint)
        ThemeTile(
            name = "Accent",
            bg = s.surface, card = s.surfaceContainerHigh, primary = s.primary, secondary = s.secondary,
            selected = picked == null && p.theme != "you",
        ) { p.setTheme("blue") }
        for (t in availableThemes(p)) {
            val sc = remember(t) { themeScheme(t) }
            ThemeTile(
                name = t.name,
                bg = sc.surface, card = sc.surfaceContainerHigh, primary = sc.primary, secondary = sc.secondary,
                selected = picked?.id == t.id,
                fromPlugin = t.pluginId != null,
            ) { p.setTheme(t.id) }
        }
    }
}

@Composable
private fun ThemeTile(
    name: String, bg: Color, card: Color, primary: Color, secondary: Color, selected: Boolean,
    fromPlugin: Boolean = false, onClick: () -> Unit,
) {
    Column(Modifier.width(92.dp).clickable(onClickLabel = name, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(14.dp)).background(bg)
                .then(
                    if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                    else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                )
                .padding(8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(primary))
                    Spacer(Modifier.width(5.dp))
                    Box(Modifier.width(36.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(card))
                }
                Box(Modifier.width(54.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(card))
                Box(Modifier.width(40.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(primary.copy(alpha = 0.85f)))
            }
            Box(Modifier.align(Alignment.BottomEnd).size(10.dp).clip(CircleShape).background(secondary))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (fromPlugin) "$name ✦" else name,
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun ThemeDots(t: ThemeSpec) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (v in listOfNotNull(t.background, t.card, t.primary, t.secondary)) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Color(v)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        }
    }
}

/** A line at the top of Appearance when turned-on plugins change part of the look. */
@Composable
internal fun PluginsNote(c: DiscordClient) {
    val nav = LocalNav.current
    val store = c.prefs.plugins
    val changes = store.look.describe() + store.tweaks.describe() + listOfNotNull(store.reactions?.let { "quick reactions" })
    if (changes.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Plugins are changing the " + changes.joinToString(", ") + ".",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { nav.push("plugins") }) { Text("Plugins") }
        }
    }
}

private fun shareText(context: android.content.Context, subject: String, text: String) {
    runCatching {
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text),
                "Share plugin",
            )
        )
    }
}

/** Builds a plugin from your colors and Appearance settings. [scheme] is the colors on screen now. */
internal fun myLookPlugin(c: DiscordClient, scheme: androidx.compose.material3.ColorScheme, dark: Boolean): String {
    val p = c.prefs
    val picked = pickedTheme(p)
    val theme = picked?.copy(id = "my-look/look", name = "My look", pluginId = null) ?: run {
        val s = scheme
        ThemeSpec(
            id = "my-look/look", name = "My look", dark = dark,
            background = s.surface.toArgb(), card = s.surfaceContainerHigh.toArgb(),
            text = s.onSurface.toArgb(), subtext = s.onSurfaceVariant.toArgb(),
            primary = s.primary.toArgb(), secondary = s.secondary.toArgb(), tertiary = s.tertiary.toArgb(),
            outline = s.outline.toArgb(),
        )
    }
    val plugin = Plugin(
        id = "my-look",
        name = (c.me?.displayName?.let { "$it's look" } ?: "My look").take(60),
        author = c.me?.displayName ?: "",
        version = "1.0",
        description = "Colors, font, shapes and layout shared from Librecord.",
        themes = listOf(theme),
        look = LookOverride(
            font = p.font, roundness = p.roundness, avatarShape = p.avatarShape, avatarSize = p.avatarSize,
            serverShape = p.serverShape, messageStyle = p.messageStyle, spacing = p.spacing,
        ),
        reactions = p.quickReactions,
    )
    return PluginFormat.toJson(plugin)
}

private fun Color.luminanceOf(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

/** Reads up to [max] bytes (InputStream.readNBytes needs a newer Android). */
private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < max) {
        val n = read(buf, 0, minOf(buf.size, max - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
