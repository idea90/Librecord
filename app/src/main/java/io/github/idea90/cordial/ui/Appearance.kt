@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import kotlinx.coroutines.launch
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.DiscordClient

/** Everything about how Librecord looks, with a live preview at the top. */
@Composable
fun AppearanceScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val p = c.prefs
    var confirmReset by remember { mutableStateOf(false) }
    val dark = isDark(p)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Appearance", onBack = { nav.back() }) {
            TextButton(onClick = { confirmReset = true }) { Text("Reset") }
        }
        Preview(c)
        val picked = pickedTheme(p)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item { PluginsNote(c) }
            item { SettingsGroup("Theme") {
            run {
                Block("Themes") {
                    Text(
                        "Whole color themes, some with their own font and shapes. Plugins can add more.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    ThemeGallery(c)
                    TextButton(onClick = { nav.push("plugins") }) { Text("Get more themes with Plugins") }
                }
            }
            if (picked != null) run {
                val hasStyle = picked.font != null || picked.roundness != null || picked.avatarShape != null || picked.serverShape != null
                Block("Mode") {
                    Text(
                        if (picked.dark) "${picked.name} is a dark theme." else "${picked.name} is a light theme.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hasStyle) GroupSwitch(
                    "Use the theme's font and shapes",
                    "Off keeps your own font, roundness and shapes with these colors.",
                    p.themeStyle,
                ) { p.setThemeStyle(it) }
            } else run {
                Choice(
                    "Mode", p.themeMode,
                    listOf("dark" to "Dark", "light" to "Light", "system" to "Follow phone"),
                ) { p.setThemeMode(it) }
            }
            run {
                Block("Accent color") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        for ((name, rgb) in AccentPresets) {
                            Swatch(rgb.toAccentColor(), name, selected = picked == null && p.theme != "you" && p.accent == rgb) {
                                p.setTheme("blue"); p.setAccent(rgb)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = p.theme == "you",
                            enabled = android.os.Build.VERSION.SDK_INT >= 31,
                            onClick = { p.setTheme(if (p.theme == "you") "blue" else "you") },
                            label = { Text("Material You (wallpaper)") },
                        )
                    }
                }
            }
            if (picked == null && p.theme != "you") run {
                val hsv = remember(p.accent) {
                    FloatArray(3).also { android.graphics.Color.colorToHSV(p.accent or 0xFF000000.toInt(), it) }
                }
                Block("Custom color") {
                    Text("Hue", style = MaterialTheme.typography.labelMedium)
                    Slider(value = hsv[0], valueRange = 0f..360f, onValueChange = {
                        p.setAccent(android.graphics.Color.HSVToColor(floatArrayOf(it, hsv[1].coerceAtLeast(0.35f), hsv[2].coerceAtLeast(0.55f))) and 0xFFFFFF)
                    })
                    Text("Saturation", style = MaterialTheme.typography.labelMedium)
                    Slider(value = hsv[1], valueRange = 0f..1f, onValueChange = {
                        p.setAccent(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], it, hsv[2])) and 0xFFFFFF)
                    })
                    Text("Brightness", style = MaterialTheme.typography.labelMedium)
                    Slider(value = hsv[2], valueRange = 0.3f..1f, onValueChange = {
                        p.setAccent(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], it)) and 0xFFFFFF)
                    })
                }
            }
            if (picked == null && p.theme != "you") run {
                Block("Background tint: ${(p.tint * 100).toInt()}%") {
                    Text(
                        "How much the accent color shows in backgrounds and cards.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(value = p.tint, onValueChange = { p.setTint((it * 20).toInt() / 20f) }, valueRange = 0f..1f, steps = 19)
                }
            }
            if (dark) run { GroupSwitch("AMOLED black", "Pure black backgrounds for OLED screens.", p.amoled) { p.setAmoled(it) } }
            run { GroupSwitch("Server icon colors", "Match each server's accent color to its icon.", p.serverPalette) { p.setServerPalette(it) } }

            } }
            item { SettingsGroup("Home") {
            run {
                Choice(
                    "Home screen", p.homeLayout,
                    listOf("discord" to "Classic", "hub" to "Hub"),
                ) { p.setHomeLayout(it) }
            }

            } }
            item { SettingsGroup("Size") {
            run {
                Choice(
                    "App size", p.uiSize,
                    listOf("compact" to "Compact", "default" to "Default", "comfortable" to "Comfortable"),
                ) { p.setUiSize(it) }
            }

            } }
            item { SettingsGroup("Text") {
            run {
                Choice(
                    "Font", p.font,
                    listOf("default" to "Default", "rounded" to "Medium", "condensed" to "Condensed", "serif" to "Serif", "mono" to "Mono"),
                ) { p.setFont(it) }
            }
            run {
                Block("Text size: ${(p.textScale * 100).toInt()}%") {
                    Slider(value = p.textScale, onValueChange = { p.setTextScale((it * 20).toInt() / 20f) }, valueRange = 0.8f..1.4f, steps = 11)
                }
            }
            run {
                Choice("Clock", p.clock, listOf("system" to "Like the phone", "12" to "12-hour", "24" to "24-hour")) { p.setClock(it) }
            }

            } }
            item { SettingsGroup("Messages") {
            run {
                Choice(
                    "Layout", p.messageStyle,
                    listOf("cozy" to "Cozy", "compact" to "Compact", "bubbles" to "Bubbles"),
                ) { p.setMessageStyle(it) }
            }
            run {
                Block("Space between messages: ${(p.spacing * 100).toInt()}%") {
                    Slider(value = p.spacing, onValueChange = { p.setSpacing((it * 10).toInt() / 10f) }, valueRange = 0.3f..2f, steps = 16)
                }
            }
            run { GroupSwitch("Role colors on names", "Show names in the color of each person's top role.", p.roleColors) { p.setRoleColors(it) } }
            run {
                GroupSwitch("Swipe gestures", "Swipe a message left to reply, right to go back.", p.swipeGestures) { p.setSwipeGestures(it) }
            }
            run { QuickReactions(c) }
            run {
                val context = androidx.compose.ui.platform.LocalContext.current
                val pick = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        p.setWallpaper(uri.toString())
                    }
                }
                var gallery by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                GroupRow(
                    "Chat wallpaper",
                    if (p.wallpaper.isEmpty()) "Pick a picture to show behind your messages." else "Tap to pick another picture.",
                ) { gallery = true }
                if (gallery) {
                    MediaPickerSheet(
                        onDismiss = { gallery = false },
                        onPicked = { picked ->
                            gallery = false
                            val uri = picked.firstOrNull()?.uri
                            if (uri != null) scope.launch {
                                // Keep a copy, so the wallpaper stays even if the photo is deleted or gallery access ends.
                                val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { saveWallpaper(context, uri) }
                                if (saved != null) p.setWallpaper(saved)
                            }
                        },
                        max = 1,
                        imagesOnly = true,
                        title = "Pick a wallpaper",
                        onFiles = { gallery = false; pick.launch(arrayOf("image/*")) },
                    )
                }
            }
            if (p.wallpaper.isNotEmpty()) {
                run {
                    Block("Wallpaper wash: ${(p.wallpaperDim * 100).toInt()}%") {
                        Slider(value = p.wallpaperDim, onValueChange = { p.setWallpaperDim((it * 20).toInt() / 20f) }, valueRange = 0f..0.9f, steps = 17)
                    }
                }
                run {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    GroupRow("Remove wallpaper", null) {
                        p.setWallpaper("")
                        runCatching { java.io.File(context.filesDir, "wallpaper").deleteRecursively() }
                    }
                }
            }

            } }
            item { SettingsGroup("Shapes") {
            run {
                Choice("Avatars", p.avatarShape, listOf("circle" to "Circle", "rounded" to "Rounded", "square" to "Square")) {
                    p.setAvatarShape(it)
                }
            }
            run {
                Block("Avatar size: ${p.avatarSize} dp") {
                    Slider(
                        value = p.avatarSize.toFloat(), onValueChange = { p.setAvatarSize(it.toInt()) },
                        valueRange = 28f..52f, steps = 5,
                    )
                }
            }
            run {
                Choice(
                    "Server icons", p.serverShape,
                    listOf("morph" to "Change on tap", "circle" to "Circle", "rounded" to "Rounded", "square" to "Square"),
                ) { p.setServerShape(it) }
            }
            run {
                Block("Roundness: ${(p.roundness * 100).toInt()}%") {
                    Text(
                        "Corners of cards, sheets, buttons and bubbles.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(value = p.roundness, onValueChange = { p.setRoundness((it * 10).toInt() / 10f) }, valueRange = 0f..2f, steps = 19)
                }
            }

            } }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset the look?") },
            text = { Text("Colors, text, shapes and message layout go back to how Librecord starts. Quick reactions stay.") },
            confirmButton = { TextButton(onClick = { p.resetLook(); confirmReset = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

/** A small mock chat that shows the current settings. */
@Composable
private fun Preview(c: DiscordClient) {
    val look = LocalLook.current
    val scheme = MaterialTheme.colorScheme
    val bubbles = look.bubbles
    val compact = c.prefs.compact
    Surface(
        color = scheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(10.dp)) {
            // A short server rail.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(end = 10.dp)) {
                val (normal, selected) = look.serverCorners
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(selected * 32f / 48f)).background(scheme.primary))
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(normal * 32f / 48f)).background(scheme.surfaceContainerHighest))
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(normal * 32f / 48f)).background(scheme.secondaryContainer))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((6 * look.spacing).dp)) {
                PreviewLine(
                    name = "Mika", nameColor = if (look.roleColors) Color(0xFF2ECC71) else scheme.onSurface,
                    text = "Did you see the new build? It has a ", link = "settings page", mine = false,
                    bubbles = bubbles, compact = compact,
                )
                PreviewLine(
                    name = c.me?.displayName ?: "You", nameColor = scheme.onSurface,
                    text = "Yes, I made everything blue", link = null, mine = true,
                    bubbles = bubbles, compact = compact,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (e in look.quickReactions.take(4)) {
                        Surface(shape = MaterialTheme.shapes.small, color = scheme.surfaceContainerHigh) {
                            Text(e, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewLine(
    name: String, nameColor: Color, text: String, link: String?, mine: Boolean, bubbles: Boolean, compact: Boolean,
) {
    val look = LocalLook.current
    val scheme = MaterialTheme.colorScheme
    val clock = Format.clock(java.time.OffsetDateTime.now().toString())
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (bubbles && mine) Arrangement.End else Arrangement.Start,
    ) {
        val showAvatar = !compact && !(bubbles && mine)
        if (showAvatar) {
            Box(
                Modifier.size(look.avatarSize * 0.8f).clip(look.avatarShape)
                    .background(if (mine) scheme.primary else scheme.tertiary)
            )
            Spacer(Modifier.width(8.dp))
        }
        val r = look.radius
        Column(
            Modifier.widthIn(max = 260.dp).then(
                if (bubbles) Modifier.clip(RoundedCornerShape((16 * r).dp))
                    .background(if (mine) scheme.primaryContainer else scheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                else Modifier
            )
        ) {
            if (!(bubbles && mine)) Row(verticalAlignment = Alignment.CenterVertically) {
                if (compact) Text("$clock ", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                Text(name, fontWeight = FontWeight.SemiBold, color = nameColor, style = MaterialTheme.typography.bodyMedium)
                if (!compact && !bubbles) Text("  Today at $clock", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
            Row {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (link != null) Text(link, style = MaterialTheme.typography.bodyMedium, color = look.link)
            }
            if (bubbles) Text(clock, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun QuickReactions(c: DiscordClient) {
    val p = c.prefs
    var text by remember(p.quickReactions) { mutableStateOf(p.quickReactions.joinToString(" ")) }
    fun save() {
        val list = text.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8)
        if (list.isNotEmpty()) p.setQuickReactions(list)
    }
    Block("Quick reactions") {
        Text(
            "The emoji at the top of a message's menu. Put a space between each one, up to 8.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            trailingIcon = { TextButton(onClick = { save() }) { Text("Save") } },
        )
    }
}

@Composable
private fun Block(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(title, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun Choice(title: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    Block(title) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, label) in options) {
                FilterChip(selected = value == key, onClick = { onPick(key) }, label = { Text(label) })
            }
        }
    }
}

@Composable
private fun Swatch(color: Color, name: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(color)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
            .clickable(onClickLabel = name, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Filled.Check, contentDescription = name, tint = if (color.luminance() > 0.5f) Color.Black else Color.White)
    }
}

/** Copies a picture into the app's own files as the chat wallpaper, and gives back its address. */
private fun saveWallpaper(context: android.content.Context, uri: android.net.Uri): String? = runCatching {
    val dir = java.io.File(context.filesDir, "wallpaper").apply { mkdirs() }
    val f = java.io.File(dir, "wallpaper-${System.currentTimeMillis()}")
    context.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } } ?: return null
    dir.listFiles()?.forEach { if (it != f) it.delete() }
    android.net.Uri.fromFile(f).toString()
}.getOrNull()

@Composable
private fun GroupSwitch(title: String, sub: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) { SwitchRow(title, sub, checked, enabled, onChange) }
}

@Composable
private fun GroupRow(title: String, sub: String?, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) { SettingRow(title, sub, onClick) }
}
