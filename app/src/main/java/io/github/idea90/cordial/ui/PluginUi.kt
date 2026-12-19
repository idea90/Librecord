@file:OptIn(ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.plugins.El
import io.github.idea90.cordial.plugins.Scripts

/** The icons a plugin button can name. Anything else shows the plugin piece. */
internal fun pluginIcon(name: String?): ImageVector = when (name?.lowercase()) {
    "check", "read", "inbox" -> Icons2.Inbox
    "star" -> Icons2.Star
    "bell" -> Icons2.Bell
    "mute" -> Icons2.BellOff
    "bookmark", "save" -> Icons2.Bookmark
    "edit", "note" -> Icons2.Edit
    "link" -> Icons2.Link
    "copy" -> Icons2.Copy
    "chat" -> Icons2.Chat
    "people" -> Icons2.People
    "person" -> Icons2.Person
    "pin" -> Icons2.Pin
    "alarm", "timer" -> Icons2.Alarm
    "translate" -> Icons2.Translate
    "mail" -> Icons2.Mail
    "lock" -> Icons2.Lock
    "eye" -> Icons2.Eye
    "palette" -> Icons2.Palette
    "download" -> Icons2.Download
    "emoji" -> Icons2.Emoji
    "megaphone" -> Icons2.Megaphone
    else -> Icons2.Extension
}

/**
 * Home-screen plugin buttons for a header row: one or two show as icons beside the header's own
 * buttons, more fold into one plugin menu. Shows nothing when no plugin added any.
 */
@Composable
internal fun PluginHeaderButtons(c: DiscordClient) {
    val list = Scripts.buttons.filter { it.slot == io.github.idea90.cordial.plugins.Slots.HOME }
    if (list.isEmpty()) return
    if (list.size <= 2) {
        for (b in list) {
            androidx.compose.material3.IconButton(onClick = { Scripts.click(b, null, null, null) }) {
                Icon(pluginIcon(b.icon), contentDescription = b.label)
            }
        }
        return
    }
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        androidx.compose.material3.IconButton(onClick = { open = true }) { Icon(Icons2.Extension, contentDescription = "Plugin buttons") }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (b in list) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(b.label) },
                    leadingIcon = { Icon(pluginIcon(b.icon), contentDescription = null) },
                    onClick = { open = false; Scripts.click(b, null, null, null) },
                )
            }
        }
    }
}

/** A page a plugin describes, drawn by Librecord from its fixed set of parts. */
@Composable
fun PluginPageScreen(c: DiscordClient, key: String) {
    val nav = LocalNav.current
    LaunchedEffect(key) { Scripts.renderPage(key) }
    val page = Scripts.pages[key]
    val pluginId = key.substringBefore('/')
    val pageId = key.substringAfter('/', "")
    val plugin = c.prefs.plugins.all.firstOrNull { it.id == pluginId }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        // Always says it's a plugin's page, so a plugin can't dress up as Librecord's own screens.
        BackBar(page?.title ?: plugin?.name ?: "Plugin", subtitle = "Plugin page: " + (plugin?.name ?: pluginId), onBack = { nav.back() })
        when {
            plugin == null || !c.prefs.plugins.isOn(pluginId) -> CenterNote("This plugin is off.")
            page == null -> CenterNote("", loading = true)
            page.error != null -> CenterNote(page.error)
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(page.body) { el -> PluginElement(el, pluginId, pageId, page.version) }
                item {
                    Text(
                        "This page is made by a plugin. Librecord never asks for your password or sign-in token on a plugin's page.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginElement(el: El, pluginId: String, pageId: String, version: Long) {
    fun act(n: Int, v: Any?, redraw: Boolean = true) { if (n > 0) Scripts.pageAction(pluginId, pageId, n, v, redraw) }
    when (el) {
        is El.Text -> Text(
            el.text,
            style = when (el.style) {
                "title" -> MaterialTheme.typography.titleLarge
                "heading" -> MaterialTheme.typography.titleMedium
                "small", "muted" -> MaterialTheme.typography.bodySmall
                else -> MaterialTheme.typography.bodyLarge
            },
            fontWeight = if (el.style == "title" || el.style == "heading") FontWeight.SemiBold else null,
            color = if (el.style == "muted") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
        is El.Button -> when (el.style) {
            "primary" -> Button(onClick = { act(el.action, null) }) { Text(el.label) }
            "text" -> TextButton(onClick = { act(el.action, null) }) { Text(el.label) }
            else -> FilledTonalButton(onClick = { act(el.action, null) }) { Text(el.label) }
        }
        is El.Switch -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(el.label, modifier = Modifier.weight(1f))
            Switch(checked = el.checked, onCheckedChange = { act(el.action, it) })
        }
        is El.Input -> {
            var text by rememberSaveable(pluginId, pageId, el.key, el.value, version) { mutableStateOf(el.value) }
            val label: (@Composable () -> Unit)? = if (el.label.isNotEmpty()) { { Text(el.label) } } else null
            OutlinedTextField(
                value = text,
                onValueChange = { v -> if (v.length <= 4000) { text = v; act(el.action, v, redraw = false) } },
                label = label,
                singleLine = !el.multiline,
                minLines = if (el.multiline) 3 else 1,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        is El.Group -> when (el.kind) {
            "row" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (ch in el.children) PluginElement(ch, pluginId, pageId, version)
            }
            "card" -> Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (ch in el.children) PluginElement(ch, pluginId, pageId, version)
                }
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (ch in el.children) PluginElement(ch, pluginId, pageId, version)
            }
        }
        El.Divider -> HorizontalDivider()
        El.Spacer -> Spacer(Modifier.height(12.dp))
    }
}
