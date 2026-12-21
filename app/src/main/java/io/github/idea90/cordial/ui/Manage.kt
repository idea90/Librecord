@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.data.Parse
import io.github.idea90.cordial.data.Permissions
import io.github.idea90.cordial.data.User
import org.json.JSONObject

// Moderation (kick, ban, timeout, roles) and server settings (overview, channels, roles, bans).

private fun roleColor(v: Int, fallback: Color): Color = if (v == 0) fallback else Color(0xFF000000 or (v.toLong() and 0xFFFFFF))

private fun whenText(ms: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(ms))

// ---------- Moderating one member, from their profile ----------

/**
 * The Moderation card on a profile opened from a server. Shows only what you're allowed to do,
 * and nothing at all for people whose highest role is at or above yours.
 */
@Composable
internal fun ModerationCard(
    c: DiscordClient,
    g: Guild,
    userId: String,
    name: String,
    roles: List<String>?,
    timeoutUntil: Long?,
    color: Color,
    onGone: () -> Unit,
    onTimeout: (Long?) -> Unit,
) {
    val canKick = c.canGuild(g, Permissions.KICK_MEMBERS)
    val canBan = c.canGuild(g, Permissions.BAN_MEMBERS)
    val canTimeout = c.canGuild(g, Permissions.MODERATE_MEMBERS)
    val canRoles = c.canGuild(g, Permissions.MANAGE_ROLES)
    val canNick = c.canGuild(g, Permissions.MANAGE_NICKNAMES)
    if (!(canKick || canBan || canTimeout || canRoles || canNick)) return
    val above = c.outranks(g, userId, roles)
    var dialog by remember { mutableStateOf(0) }
    val error = MaterialTheme.colorScheme.error
    ProfileCard(color, "Moderation") {
        if (!above) {
            Text(
                if (userId == g.ownerId) "They own this server." else "Their highest role is the same as or above yours, so you can't moderate them.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
            )
            return@ProfileCard
        }
        val timedOut = timeoutUntil != null && timeoutUntil > System.currentTimeMillis()
        if (canTimeout) SheetItem(
            if (timedOut) "Remove timeout" else "Timeout", Icons2.Alarm,
            sub = if (timedOut) "Ends ${whenText(timeoutUntil!!)}" else "Stop them talking for a while",
        ) { if (timedOut) c.timeout(g.id, userId, 0, null) { onTimeout(null) } else dialog = 1 }
        if (canRoles) SheetItem("Roles", Icons2.Shield, sub = "Give or take away roles") { dialog = 4 }
        if (canNick) SheetItem("Change nickname", Icons2.Edit) { dialog = 5 }
        if (canKick) SheetItem("Kick $name", color = error) { dialog = 2 }
        if (canBan) SheetItem("Ban $name", color = error) { dialog = 3 }
    }
    when (dialog) {
        1 -> TimeoutDialog(name, onClose = { dialog = 0 }) { secs, reason ->
            c.timeout(g.id, userId, secs, reason) { onTimeout(System.currentTimeMillis() + secs * 1000) }
        }
        2 -> ReasonDialog("Kick $name?", "They're removed from ${g.name}, and can come back with an invite.", "Kick", onClose = { dialog = 0 }) { reason ->
            c.kick(g.id, userId, reason, onGone)
        }
        3 -> BanDialog(name, g.name, onClose = { dialog = 0 }) { secs, reason -> c.ban(g.id, userId, secs, reason, onGone) }
        4 -> MemberRolesDialog(c, g, userId, roles ?: c.member(g.id, userId)?.roles.orEmpty(), onClose = { dialog = 0 })
        5 -> TextFieldDialog(
            "Change nickname", "Nickname", c.member(g.id, userId)?.nick.orEmpty(), max = 32,
            note = "Leave it empty to remove it.", onClose = { dialog = 0 },
        ) { c.setMemberNick(g.id, userId, it) }
    }
}

@Composable
private fun ReasonField(reason: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = reason, onValueChange = { onChange(it.take(512)) },
        label = { Text("Reason (optional)") }, singleLine = false, maxLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ReasonDialog(title: String, text: String, confirm: String, onClose: () -> Unit, onConfirm: (String) -> Unit) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text)
                ReasonField(reason) { reason = it }
            }
        },
        confirmButton = { TextButton(onClick = { onClose(); onConfirm(reason) }) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

private val timeoutChoices = listOf(
    60L to "60 seconds", 300L to "5 minutes", 600L to "10 minutes",
    3600L to "1 hour", 86_400L to "1 day", 604_800L to "1 week",
)

@Composable
private fun TimeoutDialog(name: String, onClose: () -> Unit, onPick: (Long, String) -> Unit) {
    var secs by remember { mutableLongStateOf(600L) }
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Timeout $name") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("They can read but can't send messages, react or join voice until it ends.")
                for ((s, label) in timeoutChoices) RadioRow(label, secs == s) { secs = s }
                ReasonField(reason) { reason = it }
            }
        },
        confirmButton = { TextButton(onClick = { onClose(); onPick(secs, reason) }) { Text("Timeout", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

private val banHistory = listOf(0 to "Don't delete any", 3600 to "Previous hour", 86_400 to "Previous 24 hours", 604_800 to "Previous 7 days")

@Composable
private fun BanDialog(name: String, server: String, onClose: () -> Unit, onBan: (Int, String) -> Unit) {
    var secs by remember { mutableStateOf(0) }
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ban $name?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("They're removed from $server and can't come back until they're unbanned.")
                Text("Delete their messages from", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                for ((s, label) in banHistory) RadioRow(label, secs == s) { secs = s }
                ReasonField(reason) { reason = it }
            }
        },
        confirmButton = { TextButton(onClick = { onClose(); onBan(secs, reason) }) { Text("Ban", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** Ticks for each role. Roles at or above yours, bot roles and @everyone can't be changed, and stay as they were. */
@Composable
private fun MemberRolesDialog(c: DiscordClient, g: Guild, userId: String, current: List<String>, onClose: () -> Unit) {
    var picked by remember { mutableStateOf(current.toSet()) }
    val top = c.myTopRole(g)
    val shown = g.roles.filter { it.id != g.id }.sortedByDescending { it.position }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Roles") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (shown.isEmpty()) Text("This server has no roles yet.")
                for (r in shown) {
                    val can = !r.managed && r.position < top
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = can) { picked = if (r.id in picked) picked - r.id else picked + r.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = r.id in picked, onCheckedChange = null, enabled = can, modifier = Modifier.padding(12.dp))
                        Box(Modifier.size(10.dp).clip(CircleShape).background(roleColor(r.color, OfflineGray)))
                        Text(
                            r.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (can) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onClose(); c.setMemberRoles(g.id, userId, picked.toList()) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

// ---------- Server settings ----------

/** The channels in the order Discord lists them: loose ones first, then each category with its channels. */
internal fun orderedChannels(g: Guild): List<Channel> {
    val (cats, rest) = g.channels.partition { it.type == ChannelType.CATEGORY }
    fun sorted(l: List<Channel>) = l.sortedWith(compareBy({ if (it.type == ChannelType.VOICE || it.type == ChannelType.STAGE) 1 else 0 }, { it.position }, { it.id }))
    val ids = cats.map { it.id }.toSet()
    return sorted(rest.filter { it.parentId == null || it.parentId !in ids }) +
        cats.sortedBy { it.position }.flatMap { cat -> listOf(cat) + sorted(rest.filter { it.parentId == cat.id }) }
}

internal fun channelIcon(ch: Channel) = when (ch.type) {
    ChannelType.CATEGORY -> Icons2.Folder
    ChannelType.VOICE, ChannelType.STAGE -> Icons2.Volume
    ChannelType.ANNOUNCEMENT -> Icons2.Megaphone
    else -> if (ch.isForum) Icons2.Chat else Icons2.Hash
}

@Composable
fun ServerSettingsScreen(c: DiscordClient, guildId: String) {
    val nav = LocalNav.current
    val g = c.guild(guildId)
    if (g == null) { CenterNote("This server isn't loaded."); return }
    val manageGuild = c.canGuild(g, Permissions.MANAGE_GUILD)
    val manageChannels = c.canGuild(g, Permissions.MANAGE_CHANNELS)
    val manageRoles = c.canGuild(g, Permissions.MANAGE_ROLES)
    val bans = c.canGuild(g, Permissions.BAN_MEMBERS)
    var dialog by remember { mutableStateOf(0) }
    var reorder by remember { mutableStateOf(false) }
    // 1 icon, 2 banner: picking a picture for it.
    var picking by remember { mutableStateOf(0) }
    SettingsPage("Server settings", actions = {
        if (manageRoles || manageChannels) TextButton(onClick = { reorder = !reorder }) { Text(if (reorder) "Done" else "Reorder", fontWeight = FontWeight.Bold) }
    }) {
        item {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconOrInitials(io.github.idea90.cordial.data.Cdn.guildIcon(g), g.name, 40.dp, RoundedCornerShape(12.dp))
                Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
            }
        }
        if (manageGuild) item {
            SettingsGroup("Overview") {
                NiceRow(Icons2.Edit, "Name", g.name, SetTone.Primary) { dialog = 1 }
                NiceRow(Icons2.Rules, "Description", g.description?.ifBlank { null } ?: "None", SetTone.Primary) { dialog = 2 }
                NiceRow(Icons2.Camera, "Icon", if (g.icon == null) "None" else "Tap to change", SetTone.Primary) { picking = 1 }
                if (g.icon != null) NiceRow(Icons.Filled.Close, "Remove icon", null, SetTone.Error) { c.editGuild(guildId, JSONObject().put("icon", JSONObject.NULL)) }
                NiceRow(Icons2.Palette, "Banner", if (g.banner == null) "Needs server boost level 2" else "Tap to change", SetTone.Primary) { picking = 2 }
                NiceChoice(
                    Icons2.Bell, "Default notifications", "For people who haven't picked their own.", SetTone.Secondary,
                    listOf(0 to "All messages", 1 to "Only @mentions"), g.defaultNotifications.coerceIn(0, 1),
                ) { c.editGuild(guildId, JSONObject().put("default_message_notifications", it)) }
            }
        }
        if (bans) item {
            SettingsGroup("Moderation") {
                NiceRow(Icons2.Shield, "Bans", "People banned from this server", SetTone.Error) { nav.push("bans/$guildId") }
                if (c.canGuild(g, Permissions.VIEW_AUDIT_LOG)) NiceRow(Icons2.Rules, "Audit log", "Who changed what, and when", SetTone.Secondary) { nav.push("audit/$guildId") }
            }
        }
        if (!bans && c.canGuild(g, Permissions.VIEW_AUDIT_LOG)) item {
            SettingsGroup("Moderation") {
                NiceRow(Icons2.Rules, "Audit log", "Who changed what, and when", SetTone.Secondary) { nav.push("audit/$guildId") }
            }
        }
        if (canAutoMod(c, g) || canWebhooks(c, g)) item {
            SettingsGroup("Safety and apps") {
                if (canAutoMod(c, g)) NiceRow(Icons2.Shield, "AutoMod", "Block words, spam and mention spam", SetTone.Error) { nav.push("automod/$guildId") }
                if (canWebhooks(c, g)) NiceRow(Icons2.Link, "Webhooks", "Links that let apps post in a channel", SetTone.Secondary) { nav.push("webhooks/$guildId") }
            }
        }
        if (manageRoles) item {
            SettingsGroup("Roles") {
                NiceRow(Icons.Filled.Add, "Create role", null, SetTone.Tertiary) { dialog = 4 }
                for (r in g.roles.sortedByDescending { it.position }) {
                    val dot = roleColor(r.color, OfflineGray)
                    NiceRow(
                        Icons2.Shield, if (r.id == g.id) "@everyone" else r.name,
                        when {
                            r.id == g.id -> "Everyone in the server"
                            r.managed -> "Managed by an app"
                            else -> null
                        },
                        SetTone.Secondary,
                        trailing = {
                            if (reorder && r.id != g.id) MoveButtons({ c.moveRole(guildId, r.id, true) }, { c.moveRole(guildId, r.id, false) })
                            else Box(Modifier.size(14.dp).clip(CircleShape).background(dot))
                        },
                        onClick = if (reorder) null else ({ nav.push("role/$guildId/${r.id}") }),
                    )
                }
            }
        }
        if (manageChannels) item {
            SettingsGroup("Channels") {
                NiceRow(Icons.Filled.Add, "Create channel", null, SetTone.Tertiary) { dialog = 3 }
                for (ch in orderedChannels(g)) {
                    val cat = ch.type == ChannelType.CATEGORY
                    NiceRow(
                        channelIcon(ch), if (cat) ch.name.uppercase() else ch.name,
                        if (!cat) g.channels.firstOrNull { it.id == ch.parentId }?.name else "Category",
                        if (cat) SetTone.Secondary else SetTone.Primary,
                        trailing = if (reorder) ({ MoveButtons({ c.moveChannel(ch, true) }, { c.moveChannel(ch, false) }) }) else null,
                        onClick = if (reorder) null else ({ nav.push("editch/${ch.id}") }),
                    )
                }
            }
        }
        if (!c.canManageServer(g)) item {
            Text("You don't have permission to change this server.", modifier = Modifier.padding(24.dp))
        }
    }
    if (picking != 0) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val banner = picking == 2
        MediaPickerSheet(
            onDismiss = { picking = 0 },
            onPicked = pick@{ picked ->
                val item = picked.firstOrNull() ?: run { picking = 0; return@pick }
                picking = 0
                scope.launch {
                    val data = withContext(Dispatchers.IO) {
                        if (banner) imageDataUri(context, item.uri, item.mime, 960, 540) else imageDataUri(context, item.uri, item.mime, 512, 512)
                    }
                    if (data == null) c.notice = "Couldn't read that picture."
                    else c.editGuild(guildId, JSONObject().put(if (banner) "banner" else "icon", data))
                }
            },
            max = 1,
            imagesOnly = true,
            title = if (banner) "Server banner" else "Server icon",
        )
    }
    when (dialog) {
        1 -> TextFieldDialog("Server name", "Name", g.name, max = 100, onClose = { dialog = 0 }) {
            if (it.trim().length >= 2) c.editGuild(guildId, JSONObject().put("name", it.trim())) else c.notice = "A server name needs at least 2 letters."
        }
        2 -> TextFieldDialog("Description", "Description", g.description.orEmpty(), max = 120, onClose = { dialog = 0 }) {
            c.editGuild(guildId, JSONObject().put("description", it.trim().ifBlank { JSONObject.NULL }))
        }
        3 -> CreateChannelDialog(c, g, onClose = { dialog = 0 }) { nav.push("editch/${it.id}") }
        4 -> TextFieldDialog("Create role", "Role name", "new role", max = 100, confirm = "Create", onClose = { dialog = 0 }) { name ->
            c.createRole(guildId, name) { nav.push("role/$guildId/${it.id}") }
        }
    }
}

/** Up and down arrows for reordering. */
@Composable
private fun MoveButtons(onUp: () -> Unit, onDown: () -> Unit) {
    Row {
        androidx.compose.material3.IconButton(onClick = onUp) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up") }
        androidx.compose.material3.IconButton(onClick = onDown) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down") }
    }
}

@Composable
private fun CreateChannelDialog(c: DiscordClient, g: Guild, onClose: () -> Unit, onMade: (Channel) -> Unit) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ChannelType.TEXT) }
    var parent by remember { mutableStateOf<String?>(null) }
    val cats = g.channels.filter { it.type == ChannelType.CATEGORY }.sortedBy { it.position }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Create channel") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(100) }, singleLine = true,
                    label = { Text(if (type == ChannelType.CATEGORY) "Category name" else "Channel name") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Type", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                RadioRow("Text", type == ChannelType.TEXT) { type = ChannelType.TEXT }
                RadioRow("Voice", type == ChannelType.VOICE) { type = ChannelType.VOICE }
                RadioRow("Category", type == ChannelType.CATEGORY) { type = ChannelType.CATEGORY }
                if (type != ChannelType.CATEGORY && cats.isNotEmpty()) {
                    Text("Category", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                    RadioRow("None", parent == null) { parent = null }
                    for (cat in cats) RadioRow(cat.name, parent == cat.id) { parent = cat.id }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onClose(); c.createChannel(g.id, name, type, parent, onMade) }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

private val swatches = listOf(
    0, 0x1ABC9C, 0x2ECC71, 0x3498DB, 0x9B59B6, 0xE91E63, 0xF1C40F, 0xE67E22, 0xE74C3C, 0x95A5A6,
    0x607D8B, 0x11806A, 0x1F8B4C, 0x206694, 0x71368A, 0xAD1457, 0xC27C0E, 0xA84300, 0x992D22,
)

/** A text field in the settings blocks' style. */
@Composable
internal fun SettingsField(label: String, value: String, enabled: Boolean, singleLine: Boolean = true, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 10.dp)) {
        OutlinedTextField(
            value = value, onValueChange = onChange, enabled = enabled, singleLine = singleLine, maxLines = if (singleLine) 1 else 5,
            label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Route "role/{guildId}/{roleId}": a role's name, color, switches and permissions. */
@Composable
fun RoleEditorScreen(c: DiscordClient, arg: String) {
    val nav = LocalNav.current
    val gid = arg.substringBefore('/')
    val rid = arg.substringAfter('/', "")
    val g = c.guild(gid)
    val role = g?.roles?.firstOrNull { it.id == rid }
    if (g == null || role == null) { CenterNote("This role is gone."); return }
    val everyone = rid == gid
    val editable = c.canGuild(g, Permissions.MANAGE_ROLES) && c.myTopRole(g) > role.position
    var name by remember(rid) { mutableStateOf(role.name) }
    var color by remember(rid) { mutableStateOf(role.color) }
    var hex by remember(rid) { mutableStateOf(if (role.color == 0) "" else "%06X".format(role.color)) }
    var hoist by remember(rid) { mutableStateOf(role.hoist) }
    var mentionable by remember(rid) { mutableStateOf(role.mentionable) }
    var perms by remember(rid) { mutableLongStateOf(role.permissions) }
    var confirmDelete by remember { mutableStateOf(false) }
    val changed = name != role.name || color != role.color || hoist != role.hoist || mentionable != role.mentionable || perms != role.permissions
    SettingsPage(if (everyone) "@everyone" else role.name.ifBlank { "Role" }, actions = {
        if (editable && changed) TextButton(onClick = {
            val body = JSONObject().put("permissions", perms.toString())
            if (!everyone) body.put("name", name.trim().ifBlank { role.name }).put("color", color).put("hoist", hoist).put("mentionable", mentionable)
            c.editRole(gid, rid, body)
        }) { Text("Save", fontWeight = FontWeight.Bold) }
    }) {
        if (!editable) item {
            Text(
                "This role is at or above your highest role, so you can only look at it.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        if (!everyone) item {
            SettingsGroup("Look") {
                SettingsField("Role name", name, editable && !role.managed) { name = it.take(100) }
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
                    Text("Color", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (s in swatches) {
                            val picked = s == color
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).background(roleColor(s, MaterialTheme.colorScheme.surfaceContainerHighest))
                                    .border(if (picked) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    .clickable(enabled = editable) { color = s; hex = if (s == 0) "" else "%06X".format(s) },
                                contentAlignment = Alignment.Center,
                            ) { if (s == 0) Icon(Icons.Filled.Close, contentDescription = "No color", modifier = Modifier.size(16.dp)) }
                        }
                    }
                    OutlinedTextField(
                        value = hex, enabled = editable, singleLine = true,
                        onValueChange = { v ->
                            hex = v.removePrefix("#").filter { it.isLetterOrDigit() }.take(6).uppercase()
                            hex.takeIf { it.length == 6 }?.toIntOrNull(16)?.let { color = it }
                        },
                        label = { Text("Hex code") }, prefix = { Text("#") },
                        modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                    )
                }
                NiceSwitch(Icons2.People, "Show separately", "List members with this role on their own in the member list.", hoist, SetTone.Secondary, enabled = editable) { hoist = it }
                NiceSwitch(Icons2.At, "Allow anyone to @mention", "Anyone can ping everyone with this role.", mentionable, SetTone.Secondary, enabled = editable) { mentionable = it }
            }
        }
        item {
            SettingsGroup("Permissions") {
                for (p in Permissions.named) {
                    NiceSwitch(
                        if (p.bit == Permissions.ADMINISTRATOR) Icons2.Key else Icons2.Shield, p.name, p.about,
                        perms and p.bit != 0L, if (p.bit == Permissions.ADMINISTRATOR) SetTone.Error else SetTone.Primary, enabled = editable,
                    ) { on -> perms = if (on) perms or p.bit else perms and p.bit.inv() }
                }
            }
        }
        if (!everyone && editable && !role.managed) item {
            SettingsGroup("Delete") {
                NiceRow(Icons.Filled.Delete, "Delete role", "Everyone loses it. This can't be undone.", SetTone.Error) { confirmDelete = true }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${role.name}?") },
        text = { Text("Everyone with this role loses it. This can't be undone.") },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; c.deleteRole(gid, rid) { nav.back() } }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

private val slowmodes = listOf(
    0 to "Off", 5 to "5 seconds", 10 to "10 seconds", 15 to "15 seconds", 30 to "30 seconds", 60 to "1 minute",
    120 to "2 minutes", 300 to "5 minutes", 600 to "10 minutes", 900 to "15 minutes", 1800 to "30 minutes",
    3600 to "1 hour", 7200 to "2 hours", 21600 to "6 hours",
)

/** Route "editch/{channelId}": a channel's name, topic, slowmode, permissions per role, and delete. */
@Composable
fun ChannelEditorScreen(c: DiscordClient, channelId: String) {
    val nav = LocalNav.current
    val ch = c.channel(channelId)
    val g = c.guild(ch?.guildId)
    if (ch == null || g == null) { CenterNote("This channel is gone."); return }
    val canEdit = c.can(ch, Permissions.MANAGE_CHANNELS)
    val canPerms = c.can(ch, Permissions.MANAGE_ROLES)
    val cat = ch.type == ChannelType.CATEGORY
    val voice = ch.type == ChannelType.VOICE || ch.type == ChannelType.STAGE
    var name by remember(channelId) { mutableStateOf(ch.name) }
    var topic by remember(channelId) { mutableStateOf(ch.topic.orEmpty()) }
    var slow by remember(channelId) { mutableStateOf(ch.slowmode) }
    var nsfw by remember(channelId) { mutableStateOf(ch.nsfw) }
    var editing by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val changed = name != ch.name || topic != ch.topic.orEmpty() || slow != ch.slowmode || nsfw != ch.nsfw
    SettingsPage(if (cat) "Edit category" else "Edit channel", actions = {
        if (canEdit && changed) TextButton(onClick = {
            val body = JSONObject().put("name", name.trim().ifBlank { ch.name })
            if (!cat) body.put("nsfw", nsfw)
            if (!cat && !voice) body.put("topic", topic.trim().ifBlank { JSONObject.NULL }).put("rate_limit_per_user", slow)
            c.editChannelSettings(ch, body)
        }) { Text("Save", fontWeight = FontWeight.Bold) }
    }) {
        item {
            SettingsGroup("Overview") {
                SettingsField(if (cat) "Category name" else "Channel name", name, canEdit) { name = it.take(100) }
                if (!cat && !voice) {
                    SettingsField("Topic", topic, canEdit, singleLine = false) { topic = it.take(1024) }
                    NiceChoice(Icons2.Alarm, "Slowmode", "How long people wait between messages.", SetTone.Secondary, slowmodes, slow) { slow = it }
                }
                if (!cat) NiceSwitch(Icons2.EyeOff, "Age-restricted", "People confirm they're 18 or older to see it.", nsfw, SetTone.Secondary, enabled = canEdit) { nsfw = it }
            }
        }
        if (canPerms) item {
            SettingsGroup("Permissions") {
                GroupNote("Change what a role can do in this ${if (cat) "category" else "channel"} only. Unset permissions follow the role.")
                val everyone = g.roles.firstOrNull { it.id == g.id }
                val withOverride = ch.overwrites.filter { it.type == 0 }.mapNotNull { o -> g.roles.firstOrNull { it.id == o.id } }
                for (r in (listOfNotNull(everyone) + withOverride).distinctBy { it.id }.sortedByDescending { it.position }) {
                    val o = ch.overwrites.firstOrNull { it.id == r.id }
                    val allowed = Permissions.named.count { o != null && o.allow and it.bit != 0L }
                    val denied = Permissions.named.count { o != null && o.deny and it.bit != 0L }
                    NiceRow(
                        Icons2.Shield, if (r.id == g.id) "@everyone" else r.name,
                        if (allowed + denied == 0) "No changes" else "$allowed allowed, $denied denied", SetTone.Primary,
                    ) { editing = r.id }
                }
                NiceRow(Icons.Filled.Add, "Add a role", null, SetTone.Tertiary) { adding = true }
            }
        }
        if (canEdit) item {
            SettingsGroup("Delete") {
                NiceRow(Icons.Filled.Delete, if (cat) "Delete category" else "Delete channel", "This can't be undone.", SetTone.Error) { confirmDelete = true }
            }
        }
    }
    editing?.let { rid -> OverwriteSheet(c, ch, g, rid) { editing = null } }
    if (adding) {
        val have = ch.overwrites.map { it.id }.toSet()
        val roles = g.roles.filter { it.id != g.id && it.id !in have }.sortedByDescending { it.position }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add a role") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (roles.isEmpty()) Text("Every role already has its own permissions here.")
                    for (r in roles) SheetItem(r.name, Icons2.Shield) { adding = false; editing = r.id }
                }
            },
            confirmButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${ch.name}?") },
        text = { Text(if (cat) "Its channels stay, without a category." else "Every message in it is gone for good.") },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                c.deleteChannel(ch) {
                    nav.stack.removeAll { it == "chat/${ch.id}" || it == "forum/${ch.id}" }
                    if (nav.top == "editch/${ch.id}") nav.back()
                }
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

/** Allow, unset or deny for one permission. */
@Composable
private fun TriState(value: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val s = MaterialTheme.colorScheme
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(s.surfaceContainerHighest)) {
        for ((v, look) in listOf(-1 to (Icons.Filled.Close to s.error), 0 to (null to s.outline), 1 to (Icons.Filled.Check to Color(0xFF3BA55D)))) {
            val on = value == v
            Box(
                Modifier.size(36.dp).background(if (on) look.second else Color.Transparent).clickable(enabled = enabled) { onChange(v) },
                contentAlignment = Alignment.Center,
            ) {
                val icon = look.first
                if (icon != null) Icon(icon, contentDescription = if (v > 0) "Allow" else "Deny", tint = if (on) Color.White else s.onSurfaceVariant, modifier = Modifier.size(18.dp))
                else Text("/", color = if (on) s.surface else s.onSurfaceVariant, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun OverwriteSheet(c: DiscordClient, ch: Channel, g: Guild, roleId: String, onClose: () -> Unit) {
    val old = ch.overwrites.firstOrNull { it.id == roleId }
    var allow by remember(roleId) { mutableLongStateOf(old?.allow ?: 0L) }
    var deny by remember(roleId) { mutableLongStateOf(old?.deny ?: 0L) }
    val roleName = if (roleId == g.id) "@everyone" else g.roles.firstOrNull { it.id == roleId }?.name ?: "Role"
    AppSheet(onClose) {
        Column(Modifier.navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(roleName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("in #${ch.name}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (old != null && roleId != g.id) TextButton(onClick = { onClose(); c.setOverwrite(ch, roleId, 0, 0L, 0L) }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = { onClose(); c.setOverwrite(ch, roleId, 0, allow, deny) }) { Text("Save") }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(Permissions.named.filter { it.channel }, key = { it.bit }) { p ->
                    val v = if (allow and p.bit != 0L) 1 else if (deny and p.bit != 0L) -1 else 0
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge)
                            Text(p.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TriState(v, enabled = true) { nv ->
                            allow = if (nv == 1) allow or p.bit else allow and p.bit.inv()
                            deny = if (nv == -1) deny or p.bit else deny and p.bit.inv()
                        }
                    }
                }
            }
        }
    }
}

/** Route "bans/{guildId}": everyone banned, with a search and an Unban for each. */
@Composable
fun BansScreen(c: DiscordClient, guildId: String) {
    val nav = LocalNav.current
    var list by remember { mutableStateOf<List<Pair<User, String?>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var unbanning by remember { mutableStateOf<User?>(null) }
    LaunchedEffect(guildId) {
        try {
            val a = c.api { it.bans(guildId) }
            list = (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val u = o.optJSONObject("user") ?: return@mapNotNull null
                Parse.user(u) to o.optString("reason").takeIf { it.isNotBlank() && it != "null" }
            }
        } catch (e: Exception) {
            failed = true
            c.notice = c.errorText(e, "Couldn't load the bans")
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            BackBar("Bans", subtitle = c.guild(guildId)?.name, onBack = { nav.back() })
            val l = list
            when {
                l == null -> CenterNote(if (failed) "Couldn't load the bans." else "", loading = !failed)
                l.isEmpty() -> CenterNote("Nobody is banned.")
                else -> {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search ${l.size} bans") },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    val q = query.trim()
                    val shown = if (q.isEmpty()) l else l.filter { (u, _) -> u.username.contains(q, true) || u.displayName.contains(q, true) }
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
                        items(shown, key = { it.first.id }) { (u, reason) ->
                            Row(
                                Modifier.fillMaxWidth().clickable { unbanning = u }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(u, 40.dp)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(u.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(
                                        reason ?: u.username, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { unbanning = u }) { Text("Unban") }
                            }
                        }
                    }
                }
            }
        }
    }
    unbanning?.let { u ->
        AlertDialog(
            onDismissRequest = { unbanning = null },
            title = { Text("Unban ${u.displayName}?") },
            text = { Text("They can join again with an invite.") },
            confirmButton = {
                TextButton(onClick = {
                    unbanning = null
                    c.unban(guildId, u.id) { list = list?.filter { it.first.id != u.id } }
                }) { Text("Unban") }
            },
            dismissButton = { TextButton(onClick = { unbanning = null }) { Text("Cancel") } },
        )
    }
}

/** Makes a new server you own, then opens it. */
@Composable
fun CreateServerDialog(c: DiscordClient, onClose: () -> Unit, onMade: (String) -> Unit) {
    val me = c.me
    var name by remember { mutableStateOf(if (me != null) "${me.displayName}'s server" else "") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Create a server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("You'll own it. Add channels and roles in Server settings afterwards.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = name, onValueChange = { name = it.take(100) }, singleLine = true, label = { Text("Server name") })
            }
        },
        confirmButton = { TextButton(enabled = name.trim().length >= 2, onClick = { onClose(); c.createGuild(name, onMade) }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

// ---------- Audit log ----------

private val auditActions = mapOf(
    1 to "updated the server",
    10 to "created channel", 11 to "updated channel", 12 to "deleted channel",
    13 to "added permissions in", 14 to "changed permissions in", 15 to "removed permissions in",
    20 to "kicked", 21 to "pruned members", 22 to "banned", 23 to "unbanned",
    24 to "updated member", 25 to "changed roles of", 26 to "moved in voice", 27 to "disconnected from voice", 28 to "added the bot",
    30 to "created role", 31 to "updated role", 32 to "deleted role",
    40 to "created an invite", 41 to "updated an invite", 42 to "deleted an invite",
    50 to "created a webhook", 51 to "updated a webhook", 52 to "deleted a webhook",
    60 to "added emoji", 61 to "updated emoji", 62 to "deleted emoji",
    72 to "deleted a message by", 73 to "bulk deleted messages", 74 to "pinned a message by", 75 to "unpinned a message by",
    80 to "added an integration", 81 to "updated an integration", 82 to "removed an integration",
    90 to "added a sticker", 91 to "updated a sticker", 92 to "deleted a sticker",
    100 to "created event", 101 to "updated event", 102 to "deleted event",
    110 to "created thread", 111 to "updated thread", 112 to "deleted thread",
    121 to "changed command permissions",
    140 to "created AutoMod rule", 141 to "updated AutoMod rule", 142 to "deleted AutoMod rule",
    143 to "AutoMod blocked a message by", 144 to "AutoMod flagged a message by", 145 to "AutoMod timed out",
)

private class AuditEntry(val id: String, val who: User?, val text: String, val reason: String?, val details: List<String>)

/** "name: old → new" lines for an entry's changes, skipping long or unreadable values. */
private fun auditChanges(o: JSONObject): List<String> {
    val a = o.optJSONArray("changes") ?: return emptyList()
    return (0 until a.length()).mapNotNull { i ->
        val ch = a.optJSONObject(i) ?: return@mapNotNull null
        val key = ch.optString("key").replace('_', ' ')
        fun v(k: String): String? = ch.opt(k)?.takeIf { it != JSONObject.NULL }?.let { x ->
            when (x) {
                is org.json.JSONArray -> (0 until x.length()).mapNotNull { x.optJSONObject(it)?.optString("name") }.joinToString().ifBlank { null }
                is JSONObject -> null
                else -> x.toString().take(80)
            }
        }
        val old = v("old_value")
        val new = v("new_value")
        when {
            key == "\$add" -> new?.let { "added $it" }
            key == "\$remove" -> new?.let { "removed $it" }
            old == null && new == null -> null
            old == null -> "$key: $new"
            new == null -> "$key: $old → none"
            else -> "$key: $old → $new"
        }
    }.take(8)
}

/** Route "audit/{guildId}": the newest changes first, 50 at a time. */
@Composable
fun AuditLogScreen(c: DiscordClient, guildId: String) {
    val nav = LocalNav.current
    val g = c.guild(guildId)
    val entries = remember { androidx.compose.runtime.mutableStateListOf<AuditEntry>() }
    var loading by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun load() {
        if (loading || done) return
        loading = true
        scope.launch {
            try {
                val o = c.api { it.auditLog(guildId, entries.lastOrNull()?.id) }
                val users = HashMap<String, User>()
                o.optJSONArray("users")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { Parse.user(it) }?.let { users[it.id] = it } }
                val a = o.optJSONArray("audit_log_entries")
                val list = (0 until (a?.length() ?: 0)).mapNotNull { i ->
                    val e = a!!.optJSONObject(i) ?: return@mapNotNull null
                    val type = e.optInt("action_type")
                    val target = e.optString("target_id").takeIf { it.isNotBlank() && it != "null" }
                    val changes = e.optJSONArray("changes")
                    val timedOut = type == 24 && changes != null && (0 until changes.length()).any { changes.optJSONObject(it)?.optString("key") == "communication_disabled_until" }
                    val targetName = target?.let { t ->
                        users[t]?.displayName ?: c.user(t)?.displayName
                            ?: g?.channels?.firstOrNull { it.id == t }?.let { "#" + it.name }
                            ?: g?.roles?.firstOrNull { it.id == t }?.name
                            ?: c.channel(t)?.let { "#" + it.name }
                    }
                    val verb = if (timedOut) "changed the timeout of" else auditActions[type] ?: "did action $type to"
                    AuditEntry(
                        id = e.optString("id"),
                        who = users[e.optString("user_id")] ?: c.user(e.optString("user_id")),
                        text = verb + (targetName?.let { " $it" } ?: ""),
                        reason = e.optString("reason").takeIf { it.isNotBlank() && it != "null" },
                        details = auditChanges(e),
                    )
                }
                entries.addAll(list)
                if (list.size < 50) done = true
            } catch (e: Exception) {
                done = true
                c.notice = c.errorText(e, "Couldn't load the audit log")
            }
            loading = false
        }
    }
    LaunchedEffect(guildId) { load() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            BackBar("Audit log", subtitle = g?.name, onBack = { nav.back() })
            if (entries.isEmpty()) CenterNote(if (done) "Nothing in the audit log." else "", loading = !done)
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
                items(entries, key = { it.id }) { e ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        if (e.who != null) Avatar(e.who, 36.dp) else Box(Modifier.size(36.dp).clip(CircleShape).background(OfflineGray))
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(
                                androidx.compose.ui.text.buildAnnotatedString {
                                    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold))
                                    append(e.who?.displayName ?: "Someone")
                                    pop()
                                    append(" ")
                                    append(e.text)
                                },
                            )
                            val ms = (e.id.toLongOrNull() ?: 0L).shr(22) + 1_420_070_400_000L
                            Text(whenText(ms), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            e.reason?.let { Text("Reason: $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp)) }
                            for (d in e.details) Text(d, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!done) item(key = "more") {
                    LaunchedEffect(entries.size) { load() }
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}
