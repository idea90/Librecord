@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Parse
import io.github.idea90.cordial.data.Permissions
import io.github.idea90.cordial.data.User
import kotlinx.coroutines.launch
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(onClose: () -> Unit, skipPartial: Boolean = true, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartial),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            content()
        }
    }
}

@Composable
fun SheetItem(text: String, icon: ImageVector? = null, color: Color = Color.Unspecified, sub: String? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(text, color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color) },
        supportingContent = sub?.let { { Text(it) } },
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
fun SheetLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
fun RadioRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text, modifier = Modifier.padding(start = 4.dp))
    }
}

private val levelNames = listOf("All messages", "Only @mentions", "Nothing")

@Composable
fun GuildMenuSheet(c: DiscordClient, guildId: String, onClose: () -> Unit) {
    val g = c.guild(guildId) ?: run {
        // Gone (left the server, signed out): close after this frame, not during it.
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val nav = LocalNav.current
    val settings = c.settingsFor(guildId)
    val folder = c.prefs.folders.firstOrNull { guildId in it.guildIds }
    var folderDialog by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var leaveDialog by remember { mutableStateOf(false) }
    var muteDialog by remember { mutableStateOf(false) }
    var nickDialog by remember { mutableStateOf(false) }
    if (nickDialog) {
        val myId = c.me?.id
        TextFieldDialog(
            "Nickname in ${g.name}", "Nickname", myId?.let { c.member(guildId, it)?.nick }.orEmpty(),
            note = "Leave it empty to use your display name.", max = 32,
            onClose = { nickDialog = false },
        ) { c.setNickname(guildId, it) }
    }
    if (muteDialog) MuteChoiceDialog("Mute ${g.name}", onClose = { muteDialog = false }) { c.muteGuild(guildId, true, it) }
    AppSheet(onClose) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconOrInitials(Cdn.guildIcon(g), g.name, 44.dp, RoundedCornerShape(14.dp))
            Text(g.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
        }
        SheetItem("Mark as read") { c.markGuildRead(g); onClose() }
        SheetItem("Server info and invite") { nav.serverInfo = guildId; onClose() }
        if (c.me?.id == g.ownerId || c.visibleChannels(g).firstOrNull()?.let { c.can(it, Permissions.CHANGE_NICKNAME) } != false) {
            SheetItem("Change nickname", Icons2.Edit) { nickDialog = true }
        }
        SheetItem("Search messages", Icons.Filled.Search) { nav.place = guildId; nav.push("search/$guildId"); onClose() }
        SheetItem("Browse channels", Icons2.Hash, sub = if (settings?.optInOnly == true) "Showing the channels you picked" else null) {
            nav.push("browse/$guildId"); onClose()
        }
        val firstText = c.visibleChannels(g).filter { it.type == ChannelType.TEXT }.minByOrNull { it.position }
        if (firstText != null) SheetItem("Members", Icons2.People) { nav.push("members/${firstText.id}"); onClose() }
        val muted = settings?.mutedNow == true
        SheetItem(if (muted) "Unmute server" else "Mute server", Icons2.BellOff, sub = if (muted) mutedUntil(settings?.muteEnd) else null) {
            if (muted) c.muteGuild(guildId, false) else muteDialog = true
        }
        SheetLabel("Notifications")
        val level = settings?.level?.takeIf { it in 0..2 } ?: g.defaultNotifications.coerceIn(0, 1)
        levelNames.forEachIndexed { i, name -> RadioRow(name, level == i) { c.setGuildLevel(guildId, i) } }
        SwitchRow("Suppress @everyone and @here", "They won't count as mentions or notify you.", settings?.suppressEveryone == true) {
            c.setSuppress(guildId, everyone = it)
        }
        SwitchRow("Suppress all role @mentions", "Mentions of your roles won't notify you.", settings?.suppressRoles == true) {
            c.setSuppress(guildId, roles = it)
        }
        SheetLabel("Folders (kept in Librecord only)")
        SheetItem(if (folder == null) "Add to a folder" else "Move to another folder", Icons2.Folder) { folderDialog = true }
        if (folder != null) {
            SheetItem("Rename folder \"${folder.name.ifBlank { "Folder" }}\"") { renameDialog = true }
            SheetItem("Take out of folder") { c.removeFromFolder(guildId); onClose() }
        }
        SheetItem("Leave server", color = MaterialTheme.colorScheme.error) { leaveDialog = true }
    }
    if (leaveDialog) {
        LeaveServerDialog(c, guildId, onClose = { leaveDialog = false }) {
            onClose()
            if (nav.place == guildId) nav.place = "@me"
            if (nav.lastGuild == guildId) nav.lastGuild = null
            nav.stack.removeAll { it == "server/$guildId" }
        }
    }
    if (folderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { folderDialog = false },
            title = { Text("Add to a folder") },
            text = {
                Column {
                    for (f in c.prefs.folders.filter { it.id != folder?.id }) {
                        SheetItem(f.name.ifBlank { "Folder" }, Icons2.Folder, sub = "${f.guildIds.size} servers") {
                            c.addToFolder(guildId, f.id, null); folderDialog = false; onClose()
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("New folder name") })
                }
            },
            confirmButton = {
                TextButton(onClick = { c.addToFolder(guildId, null, name); folderDialog = false; onClose() }) { Text("Make new folder") }
            },
            dismissButton = { TextButton(onClick = { folderDialog = false }) { Text("Cancel") } },
        )
    }
    if (renameDialog && folder != null) {
        var name by remember { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { renameDialog = false },
            title = { Text("Rename folder") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { c.renameFolder(folder.id, name.trim()); renameDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renameDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ChannelMenuSheet(c: DiscordClient, ch: Channel, onClose: () -> Unit) {
    val nav = LocalNav.current
    val clipboard = LocalClipboardManager.current
    val voice = ch.type == ChannelType.VOICE || ch.type == ChannelType.STAGE
    // Group chat tools replace this sheet while they're open.
    var groupTool by remember { mutableStateOf(0) }
    when (groupTool) {
        1 -> { GroupMembersSheet(c, ch, onClose); return }
        2 -> { PickFriendsSheet(c, ch, onClose); return }
        3 -> { TextFieldDialog("Rename group", "Group name", ch.name, note = "Leave it empty to show everyone's names.", onClose = onClose) { c.renameGroup(ch, it) }; return }
        5 -> { GroupIconPicker(c, ch, onClose); return }
        4 -> {
            AlertDialog(
                onDismissRequest = onClose,
                title = { Text("Leave ${ch.title}?") },
                text = { Text("You won't get its messages unless someone adds you back.") },
                confirmButton = {
                    TextButton(onClick = {
                        onClose()
                        c.leaveGroup(ch) { nav.stack.removeAll { it == "chat/${ch.id}" } }
                    }) { Text("Leave", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
            )
            return
        }
    }
    AppSheet(onClose) {
        Text(
            if (ch.isDm) ch.title else "#" + ch.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (!voice) SheetItem("Mark as read") { c.markAllRead(listOf(ch) + if (ch.isDm) emptyList() else c.threadsOf(ch)); onClose() }
        if (ch.messageRequest || ch.spam) {
            SheetItem("Accept message request", Icons2.Mail) { c.acceptRequest(ch); onClose() }
            SheetItem("Ignore message request", color = MaterialTheme.colorScheme.error) { c.rejectRequest(ch); onClose() }
        }
        if (ch.isThread) {
            val joined = c.joinedThreads[ch.id] == true
            SheetItem(
                if (joined) "Leave thread" else "Join thread", Icons2.Thread,
                sub = if (joined) "It stops showing in the channel list." else "Follow it and see it in the channel list.",
            ) { c.joinThread(ch, !joined); onClose() }
        }
        if (ch.isDm) {
            val pins = c.prefs.pinnedChats
            val pinned = ch.id in pins
            SheetItem(if (pinned) "Unpin from the top" else "Pin to the top", Icons2.Pin) {
                c.prefs.setPinnedChats(if (pinned) pins - ch.id else pins + ch.id)
                onClose()
            }
        }
        if (ch.type == ChannelType.GROUP_DM) {
            SheetItem("Members", Icons2.People) { groupTool = 1 }
            SheetItem("Add people", Icons2.Person) { groupTool = 2 }
            SheetItem("Rename group", Icons2.Edit) { groupTool = 3 }
            SheetItem(if (ch.icon == null) "Add a group picture" else "Change group picture", Icons2.Camera) { groupTool = 5 }
            if (ch.icon != null) SheetItem("Remove group picture") { c.setGroupIcon(ch, ""); onClose() }
            SheetItem("Leave group", color = MaterialTheme.colorScheme.error) { groupTool = 4 }
        }
        val own = c.settingsFor(ch.guildId)?.channels?.get(ch.id)
        val muted = own?.mutedNow == true
        var muteDialog by remember { mutableStateOf(false) }
        if (muteDialog) MuteChoiceDialog(if (ch.isDm) "Mute ${ch.title}" else "Mute #${ch.name}", onClose = { muteDialog = false }) { c.muteChannel(ch, true, it) }
        SheetItem(if (muted) "Unmute" else "Mute", Icons2.BellOff, sub = if (muted) mutedUntil(own?.muteEnd) else null) {
            if (muted) c.muteChannel(ch, false) else muteDialog = true
        }
        if (!ch.isDm && !voice) {
            SheetLabel("Notifications")
            RadioRow("Use the server's setting", own?.level == null || own.level == 3) { c.setChannelLevel(ch, 3) }
            levelNames.forEachIndexed { i, name -> RadioRow(name, own?.level == i) { c.setChannelLevel(ch, i) } }
        }
        if (!voice && !ch.isForum) {
            SheetItem("Pinned messages", Icons2.Pin) { nav.push("pins/${ch.id}"); onClose() }
        }
        if (!ch.isDm && !voice && !ch.isThread && !ch.isForum) {
            SheetItem("Threads", Icons2.Thread) { nav.push("threads/${ch.id}"); onClose() }
        }
        if (!ch.isDm) SheetItem("Members", Icons2.People) { nav.push("members/${ch.id}"); onClose() }
        if (!voice && !ch.isForum) {
            SheetItem("Media and files", Icons2.Grid) { nav.push("media/${ch.id}"); onClose() }
            SheetItem("Export chat to a file", Icons2.Download) { Exporter.pending = ch.id; onClose() }
        }
        SheetItem("Copy link", Icons2.Link) {
            clipboard.setText(AnnotatedString("https://discord.com/channels/${ch.guildId ?: "@me"}/${ch.id}"))
            c.notice = "Link copied."
            onClose()
        }
    }
}

private val muteChoices = listOf(
    "For 15 minutes" to 900,
    "For 1 hour" to 3600,
    "For 3 hours" to 10800,
    "For 8 hours" to 28800,
    "For 24 hours" to 86400,
    "Until I turn it back on" to -1,
)

/** Asks how long to mute for; [onPick] gets seconds, or -1 for no end. */
@Composable
fun MuteChoiceDialog(title: String, onClose: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column {
                for ((label, seconds) in muteChoices) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { onClose(); onPick(seconds) }.padding(horizontal = 8.dp, vertical = 14.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** "Muted until 5:30 PM", or with the date when it's not today. */
fun mutedUntil(end: Long?): String? {
    end ?: return null
    val at = java.time.Instant.ofEpochMilli(end).atZone(java.time.ZoneId.systemDefault())
    val today = at.toLocalDate() == java.time.LocalDate.now()
    val fmt = if (today) java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
    else java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)
    return "Muted until " + at.format(fmt)
}

@Composable
fun AccountSheet(c: DiscordClient, onClose: () -> Unit) {
    val nav = LocalNav.current
    val me = c.me ?: run {
        // Gone (left the server, signed out): close after this frame, not during it.
        LaunchedEffect(Unit) { onClose() }
        return
    }
    var custom by remember { mutableStateOf(c.prefs.customStatus) }
    var clearAfter by remember { mutableStateOf(0) }
    var confirmOut by remember { mutableStateOf(false) }
    var editProfile by remember { mutableStateOf(false) }
    if (editProfile) { EditProfileSheet(c) { editProfile = false; onClose() }; return }
    AppSheet(onClose) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AvatarWithStatus(me, c.prefs.status, 52.dp)
            Column(Modifier.padding(start = 12.dp)) {
                Text(me.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("@${me.username}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SheetLabel("Status")
        for (s in listOf("online", "idle", "dnd", "invisible")) {
            Row(
                Modifier.fillMaxWidth().clickable { c.setStatus(s, custom) }.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = c.prefs.status == s, onClick = { c.setStatus(s, custom) })
                Box(Modifier.size(10.dp).clip(CircleShape).background(statusColor(s)))
                Text(statusLabel(s), modifier = Modifier.padding(start = 8.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = custom, onValueChange = { custom = it.take(128) }, singleLine = true,
                label = { Text("Custom status") }, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                val now = java.time.ZonedDateTime.now()
                val end = when (clearAfter) {
                    0 -> 0L
                    -1 -> now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
                    else -> System.currentTimeMillis() + clearAfter * 60_000L
                }
                c.setStatus(c.prefs.status, custom, end)
            }) { Text("Set") }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Clear after", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for ((label, minutes) in listOf("Never" to 0, "30 min" to 30, "1 hour" to 60, "4 hours" to 240, "Today" to -1)) {
                FilterChip(selected = clearAfter == minutes, onClick = { clearAfter = minutes }, label = { Text(label) })
            }
        }
        val end = c.prefs.customStatusEnd
        if (end > 0 && c.prefs.customStatus.isNotBlank()) {
            Text(
                "Your status clears at " + java.time.Instant.ofEpochMilli(end).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        SheetLabel("Accounts")
        for (acc in c.accounts) {
            val current = acc.id == me.id
            ListItem(
                headlineContent = { Text(acc.name) },
                supportingContent = { Text(if (current) "In use" else "Tap to switch") },
                leadingContent = {
                    IconOrInitials(acc.avatar, acc.name, 36.dp, LocalLook.current.avatarShape)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = !current) { c.switchAccount(acc); onClose() },
            )
        }
        SheetItem("Add an account", Icons.Filled.Add) { c.addingAccount = true; onClose() }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        SheetItem("Edit profile", Icons2.Edit) { editProfile = true }
        SheetItem("Account", Icons2.Person) { nav.push("account"); onClose() }
        SheetItem("Settings", Icons.Filled.Settings) { nav.push("settings"); onClose() }
        SheetItem("Sign out of ${me.displayName}", color = MaterialTheme.colorScheme.error) { confirmOut = true }
    }
    if (confirmOut) {
        AlertDialog(
            onDismissRequest = { confirmOut = false },
            title = { Text("Sign out of ${me.displayName}?") },
            text = { Text(if (c.accounts.size > 1) "Librecord switches to your other account." else "You'll need your password to sign in again.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmOut = false; onClose()
                    c.signOut()
                    if (c.token == null) clearWebSession()
                }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmOut = false }) { Text("Cancel") } },
        )
    }
}

private class ProfileData(
    val user: User,
    val banner: String?,
    val accent: Int?,
    val bio: String?,
    val pronouns: String?,
    val mutual: List<Pair<String, String?>>,
    val nick: String?,
    val roles: List<String>,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileSheet(c: DiscordClient, userId: String, guildId: String?, onClose: () -> Unit) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var data by remember(userId) { mutableStateOf<ProfileData?>(null) }
    var extras by remember(userId) { mutableStateOf<ProfileExtras?>(null) }
    var failed by remember(userId) { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    LaunchedEffect(userId, guildId) {
        try {
            val o = c.api { it.profile(userId, guildId) }
            extras = runCatching { profileExtras(o, userId) }.getOrNull()
            val u = o.optJSONObject("user") ?: JSONObject()
            val up = o.optJSONObject("user_profile")
            val gmp = o.optJSONObject("guild_member_profile")
            val gm = o.optJSONObject("guild_member")
            val user = if (u.has("id")) Parse.user(u) else c.user(userId) ?: Parse.user(u)
            val bannerHash = up?.optString("banner")?.takeIf { it.isNotBlank() && it != "null" }
                ?: u.optString("banner").takeIf { it.isNotBlank() && it != "null" }
            val mutual = Parse.run { o.optJSONArray("mutual_guilds").mapObjects { m -> m.optString("id") to m.str("nick") } }
            data = ProfileData(
                user = user,
                banner = bannerHash?.let { "https://cdn.discordapp.com/banners/${user.id}/$it.${if (it.startsWith("a_")) "gif" else "png"}?size=600" },
                accent = if (up?.has("accent_color") == true && !up.isNull("accent_color")) up.optInt("accent_color") else if (!u.isNull("accent_color") && u.has("accent_color")) u.optInt("accent_color") else null,
                bio = gmp?.optString("bio")?.takeIf { it.isNotBlank() } ?: up?.optString("bio")?.takeIf { it.isNotBlank() } ?: u.optString("bio").takeIf { it.isNotBlank() },
                pronouns = gmp?.optString("pronouns")?.takeIf { it.isNotBlank() } ?: up?.optString("pronouns")?.takeIf { it.isNotBlank() },
                mutual = mutual,
                nick = gm?.optString("nick")?.takeIf { it.isNotBlank() && it != "null" },
                roles = Parse.strings(gm?.optJSONArray("roles")),
            )
        } catch (e: Exception) {
            failed = true
        }
    }
    val known = c.user(userId)
    AppSheet(onClose) {
        val d = data
        val user = d?.user ?: known
        Box(Modifier.fillMaxWidth().height(150.dp)) {
            val accent = d?.accent?.let { Color(0xFF000000 or (it.toLong() and 0xFFFFFF)) } ?: MaterialTheme.colorScheme.primaryContainer
            Box(Modifier.fillMaxWidth().height(110.dp).background(accent)) {
                if (d?.banner != null) AsyncImage(model = d.banner, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(110.dp))
            }
            if (user != null) {
                Box(Modifier.padding(start = 16.dp).offset(y = 66.dp).size(84.dp).clip(LocalLook.current.avatarShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(5.dp)) {
                    AvatarWithStatus(user, c.presence[userId] ?: "offline", 74.dp)
                }
            }
        }
        if (user == null) {
            Text(if (failed) "Couldn't load this profile." else "Loading…", modifier = Modifier.padding(16.dp))
            return@AppSheet
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(d?.nick ?: c.member(guildId, userId)?.nick ?: user.displayName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "@${user.username}" + (d?.pronouns?.let { " · $it" } ?: ""),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            c.customStatus[userId]?.let { Text(it, modifier = Modifier.padding(top = 6.dp)) }
            extras?.badges?.takeIf { it.isNotEmpty() }?.let { Spacer(Modifier.height(8.dp)); BadgeRow(it) }
            Spacer(Modifier.height(12.dp))
            val rel = c.relationships.firstOrNull { it.id == userId }
            val isMe = userId == c.me?.id
            if (!isMe) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { c.openDm(userId) { id -> onClose(); nav.openChannel(id) } }) { Text("Message") }
                    when (rel?.type) {
                        1 -> OutlinedButton(onClick = { confirmRemove = true }) { Text("Remove friend") }
                        3 -> FilledTonalButton(onClick = { c.relationship(userId, "accept") }) { Text("Accept request") }
                        4 -> OutlinedButton(onClick = { c.relationship(userId, "remove") }) { Text("Cancel request") }
                        2 -> OutlinedButton(onClick = { c.relationship(userId, "remove") }) { Text("Unblock") }
                        else -> if (!user.bot) FilledTonalButton(onClick = { c.relationship(userId, "add") }) { Text("Add friend") }
                    }
                }
            }
            ProfileActivities(c, userId)
            d?.bio?.let { bio ->
                SheetLabelInline("About me")
                MarkdownText(c, bio)
            }
            val roleIds = d?.roles?.ifEmpty { null } ?: c.member(guildId, userId)?.roles.orEmpty()
            val g = c.guild(guildId)
            val roles = g?.roles?.filter { it.id in roleIds }?.sortedByDescending { it.position }.orEmpty()
            if (roles.isNotEmpty()) {
                SheetLabelInline("Roles")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in roles) {
                        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(if (r.color != 0) Color(0xFF000000 or r.color.toLong()) else OfflineGray))
                                Text(r.name, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
            extras?.connections?.takeIf { it.isNotEmpty() }?.let { list ->
                SheetLabelInline("Connections")
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column { ConnectionRows(list) }
                }
            }
            memberSince(userId)?.let {
                SheetLabelInline("Member since")
                Text(it)
            }
            val mutual = d?.mutual.orEmpty().mapNotNull { (id, _) -> c.guild(id) }
            if (mutual.isNotEmpty()) {
                SheetLabelInline("Servers you share (${mutual.size})")
                for (mg in mutual.take(12)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { nav.place = mg.id; nav.home(); onClose() }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconOrInitials(Cdn.guildIcon(mg), mg.name, 28.dp, RoundedCornerShape(8.dp))
                        Text(mg.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
            if (!isMe) NoteField(c, userId)
            if (!isMe && rel?.type != 2) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { confirmBlock = true }) { Text("Block", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (confirmBlock) {
        AlertDialog(
            onDismissRequest = { confirmBlock = false },
            title = { Text("Block this person?") },
            text = { Text("They won't be able to message you, and they're removed from your friends. You can unblock them later.") },
            confirmButton = { TextButton(onClick = { confirmBlock = false; c.relationship(userId, "block") }) { Text("Block", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmBlock = false }) { Text("Cancel") } },
        )
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove this friend?") },
            confirmButton = { TextButton(onClick = { confirmRemove = false; c.relationship(userId, "remove") }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun SheetLabelInline(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

@Composable
fun ServerInfoSheet(c: DiscordClient, guildId: String, onClose: () -> Unit) {
    val g = c.guild(guildId) ?: run {
        // Gone (left the server, signed out): close after this frame, not during it.
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var counts by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var invite by remember { mutableStateOf<String?>(null) }
    var making by remember { mutableStateOf(false) }
    LaunchedEffect(guildId) {
        runCatching { c.api { it.guildInfo(guildId) } }.onSuccess { o ->
            counts = o.optInt("approximate_member_count") to o.optInt("approximate_presence_count")
        }
    }
    val myId = c.me?.id
    val inviteChannel = c.visibleChannels(g).filter { it.type == ChannelType.TEXT || it.type == ChannelType.ANNOUNCEMENT }
        .sortedBy { it.position }
        .firstOrNull { myId != null && Permissions.has(g, it, myId, Permissions.CREATE_INSTANT_INVITE) }
    AppSheet(onClose) {
        Box(Modifier.fillMaxWidth().height(120.dp).background(MaterialTheme.colorScheme.primaryContainer)) {
            g.banner?.let {
                AsyncImage(
                    model = "https://cdn.discordapp.com/banners/${g.id}/$it.png?size=600",
                    contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(120.dp),
                )
            }
        }
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconOrInitials(Cdn.guildIcon(g), g.name, 56.dp, RoundedCornerShape(16.dp))
            Column(Modifier.padding(start = 12.dp)) {
                Text(g.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                val ct = counts
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (ct != null) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Online))
                        Text(" ${ct.second} online   ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(Modifier.size(8.dp).clip(CircleShape).background(OfflineGray))
                        Text(" ${ct.first} members", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            g.description?.let { Text(it, modifier = Modifier.padding(bottom = 8.dp)) }
            Text(
                "Created ${snowflakeDate(g.id)}" + (if (g.boosts > 0) " · ${g.boosts} boosts" else "") +
                    " · ${g.emojis.size} emoji · ${g.stickers.size} stickers",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            val link = invite
            if (link != null) {
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(link, modifier = Modifier.fillMaxWidth().padding(12.dp), fontWeight = FontWeight.Medium)
                }
                Text("This link works for 7 days.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = { clipboard.setText(AnnotatedString(link)); c.notice = "Invite link copied." }) { Text("Copy") }
                    OutlinedButton(onClick = {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), "Share invite"))
                    }) { Text("Share") }
                }
            } else if (inviteChannel != null) {
                Button(enabled = !making, onClick = {
                    making = true
                    scope.launch {
                        try { invite = c.api { it.createInvite(inviteChannel.id) } } catch (e: Exception) { c.notice = c.errorText(e, "Couldn't make an invite") }
                        making = false
                    }
                }) { Text(if (making) "Making link…" else "Make an invite link") }
            } else {
                Text("You don't have permission to invite people to this server.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

fun snowflakeDate(id: String): String {
    val ms = ((id.toLongOrNull() ?: 0L) shr 22) + 1420070400000L
    return java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
}
