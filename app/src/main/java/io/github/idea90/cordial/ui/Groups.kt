package io.github.idea90.cordial.ui

import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.User

/** Discord's limit on people in a group chat, you included. */
private const val GROUP_MAX = 10

/**
 * Picks friends: one opens a DM, several start a group. With [group] it adds people to that
 * group instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickFriendsSheet(c: DiscordClient, group: Channel? = null, onClose: () -> Unit) {
    val nav = LocalNav.current
    var query by remember { mutableStateOf("") }
    val picked = remember { mutableStateListOf<String>() }
    val already = group?.recipients?.map { it.id }.orEmpty().toSet()
    val room = GROUP_MAX - 1 - already.size
    val q = query.trim()
    val friends = c.friends().map { it.user }.filter { it.id !in already }
        .filter { q.isEmpty() || it.displayName.contains(q, true) || it.username.contains(q, true) }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Text(
                if (group != null) "Add people" else "New chat",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Text(
                if (group != null) "You can add ${room.coerceAtLeast(0)} more."
                else "Pick one friend for a DM, or up to ${GROUP_MAX - 1} for a group.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            OutlinedTextField(
                query,
                { query = it },
                singleLine = true,
                placeholder = { Text("Search friends") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().height(360.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                if (friends.isEmpty()) item {
                    Text(
                        if (q.isEmpty()) "No friends to add." else "Nothing matches.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
                items(friends, key = { it.id }) { u ->
                    val on = u.id in picked
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { if (on) picked.remove(u.id) else if (picked.size < room) picked.add(u.id) }
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Avatar(u, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(u.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("@" + u.username, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Checkbox(checked = on, onCheckedChange = null)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (group == null) TextButton(onClick = { onClose(); nav.push("friends") }) { Text("Friends list") }
                Row(Modifier.weight(1f)) {}
                Button(
                    enabled = picked.isNotEmpty(),
                    onClick = {
                        val ids = picked.toList()
                        onClose()
                        if (group != null) ids.forEach { c.addToGroup(group, it) }
                        else c.openGroup(ids) { id -> nav.openChannel(id) }
                    },
                ) {
                    Text(
                        when {
                            group != null -> "Add"
                            picked.size > 1 -> "Start group"
                            else -> "Message"
                        }
                    )
                }
            }
        }
    }
}

/** The people in a group chat; the owner can remove them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupMembersSheet(c: DiscordClient, group: Channel, onClose: () -> Unit) {
    val nav = LocalNav.current
    val live = c.dms.firstOrNull { it.id == group.id } ?: group
    val owner = live.ownerId
    val mine = owner != null && owner == c.me?.id
    var removing by remember { mutableStateOf<User?>(null) }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Text(
            "Members (${live.recipients.size + 1})",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
            val people = listOfNotNull(c.me) + live.recipients
            items(people, key = { it.id }) { u ->
                Row(
                    Modifier.fillMaxWidth().clickable { onClose(); nav.profile = u.id to null }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Avatar(u, 40.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            u.displayName + if (u.id == c.me?.id) " (you)" else "",
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (u.id == owner) Text("Group owner", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (mine && u.id != c.me?.id) TextButton(onClick = { removing = u }) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    removing?.let { u ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${u.displayName}?") },
            text = { Text("They'll leave the group and stop getting its messages.") },
            confirmButton = {
                TextButton(onClick = { removing = null; c.removeFromGroup(live, u.id) }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

/** A one-line text dialog, for renaming a group or changing a nickname. */
@Composable
fun TextFieldDialog(
    title: String,
    label: String,
    initial: String,
    note: String? = null,
    max: Int = 100,
    confirm: String = "Save",
    onClose: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(max) },
                    label = { Text(label) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = { TextButton(onClick = { onClose(); onSave(value) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** Your avatar, banner, display name, pronouns and About me. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun EditProfileSheet(c: DiscordClient, onClose: () -> Unit) {
    val me = c.me ?: return
    var name by remember { mutableStateOf(me.globalName.orEmpty()) }
    var pronouns by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // New pictures as data URIs ("" removes), with what to show until they're saved.
    var avatar by remember { mutableStateOf<String?>(null) }
    var banner by remember { mutableStateOf<String?>(null) }
    var avatarShown by remember { mutableStateOf<Any?>(null) }
    var bannerShown by remember { mutableStateOf<Any?>(null) }
    var bannerHash by remember { mutableStateOf<String?>(null) }
    var accent by remember { mutableStateOf<Int?>(null) }
    var nitro by remember { mutableStateOf(true) }
    var picking by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(me.id) {
        runCatching { c.api { it.profile(me.id, null, mutual = false) } }.getOrNull()?.optJSONObject("user_profile")?.let { p ->
            pronouns = p.optString("pronouns")
            bio = p.optString("bio")
        }
        runCatching { c.api { it.meFull() } }.getOrNull()?.let { u ->
            bannerHash = u.optString("banner").takeIf { it.isNotBlank() && it != "null" }
            accent = if (u.isNull("accent_color")) null else u.optInt("accent_color")
            nitro = u.optInt("premium_type", 0) > 0
        }
        loaded = true
    }
    picking?.let { which ->
        MediaPickerSheet(
            onDismiss = { picking = null },
            onPicked = pick@{ picked ->
                picking = null
                val item = picked.firstOrNull() ?: return@pick
                reading = true
                scope.launch {
                    val data = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        if (which == "avatar") imageDataUri(context, item.uri, item.mime, 512, 512)
                        else imageDataUri(context, item.uri, item.mime, 1200, 480)
                    }
                    reading = false
                    if (data == null) c.notice = "Couldn't read that picture."
                    else if (which == "avatar") { avatar = data; avatarShown = item.uri }
                    else { banner = data; bannerShown = item.uri }
                }
            },
            max = 1,
            imagesOnly = true,
            title = if (which == "avatar") "Pick an avatar" else "Pick a banner",
        )
    }
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onClose() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Edit profile", style = MaterialTheme.typography.titleLarge)
            // Banner with the avatar over its bottom edge, like a profile.
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(156.dp)) {
                val bannerModel: Any? = when {
                    banner == "" -> null
                    bannerShown != null -> bannerShown
                    else -> bannerHash?.let { "https://cdn.discordapp.com/banners/${me.id}/$it.${if (it.startsWith("a_")) "gif" else "png"}?size=600" }
                }
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(20.dp))
                        .background(accent?.let { androidx.compose.ui.graphics.Color(0xFF000000 or it.toLong()) } ?: MaterialTheme.colorScheme.primaryContainer)
                        .clickable(enabled = !saving) { picking = "banner" },
                ) {
                    if (bannerModel != null) coil.compose.AsyncImage(
                        model = bannerModel, contentDescription = "Banner",
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                }
                val avatarModel: Any = when {
                    avatar == "" -> io.github.idea90.cordial.data.Cdn.avatar(me.copy(avatar = null), 256)
                    avatarShown != null -> avatarShown!!
                    else -> io.github.idea90.cordial.data.Cdn.avatar(me, 256)
                }
                androidx.compose.foundation.layout.Box(
                    Modifier.align(Alignment.BottomStart).padding(start = 16.dp).size(88.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(5.dp).clip(CircleShape)
                        .clickable(enabled = !saving) { picking = "avatar" },
                ) {
                    coil.compose.AsyncImage(
                        model = avatarModel, contentDescription = "Avatar",
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                }
                if (reading) androidx.compose.material3.CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp))
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedButton(onClick = { picking = "avatar" }, enabled = !saving) { Text("Change avatar") }
                if (me.avatar != null && avatar != "") TextButton(onClick = { avatar = ""; avatarShown = null }, enabled = !saving) { Text("Remove avatar") }
                androidx.compose.material3.OutlinedButton(onClick = { picking = "banner" }, enabled = !saving) { Text("Change banner") }
                if ((bannerHash != null || bannerShown != null) && banner != "") TextButton(onClick = { banner = ""; bannerShown = null }, enabled = !saving) { Text("Remove banner") }
            }
            if (!nitro && banner != null && banner != "") Text(
                "Discord only takes profile banners (and animated avatars) from Nitro members.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(32) },
                label = { Text("Display name") }, placeholder = { Text(me.username) },
                singleLine = true, enabled = !saving, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = pronouns, onValueChange = { pronouns = it.take(40) },
                label = { Text("Pronouns") }, singleLine = true, enabled = loaded && !saving, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = bio, onValueChange = { bio = it.take(190) },
                label = { Text("About me") }, minLines = 3, enabled = loaded && !saving,
                supportingText = { Text("${bio.length}/190") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClose, enabled = !saving) { Text("Cancel") }
                Button(
                    enabled = loaded && !saving,
                    onClick = {
                        saving = true
                        c.saveProfile(name, bio, pronouns, avatar, banner, failed = { saving = false }) { onClose() }
                    },
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text(if (saving) "Saving…" else "Save") }
            }
        }
    }
}
