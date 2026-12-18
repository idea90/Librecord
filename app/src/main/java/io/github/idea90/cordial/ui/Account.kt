@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Privacy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

// ---------- My account ----------

/** Username, email, password and 2FA, with the ways into privacy, devices and connections. */
@Composable
fun AccountScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val me = c.me
    var full by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(me?.username, c.meEmail) { full = runCatching { c.api { it.meFull() } }.getOrNull() }
    var dialog by remember { mutableStateOf<String?>(null) }
    var editProfile by remember { mutableStateOf(false) }
    var showEmail by remember { mutableStateOf(false) }
    val email = full?.optString("email")?.ifBlank { null } ?: c.meEmail
    val verified = full?.optBoolean("verified", true) ?: true
    val phone = full?.optString("phone")?.takeIf { it.isNotBlank() && it != "null" }
    val mfa = full?.optBoolean("mfa_enabled", false) == true

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Account", onBack = { nav.back() })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (me != null) item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AvatarWithStatus(me, c.prefs.status, 64.dp)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(me.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("@" + me.username, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { SectionLabel("Profile") }
            item { SettingRow("Edit profile", "Avatar, banner, display name, pronouns and about me.") { editProfile = true } }
            item { SectionLabel("Sign-in") }
            item { SettingRow("Username", me?.let { "@" + it.username }) { dialog = "username" } }
            item {
                ListItem(
                    headlineContent = { Text("Email") },
                    supportingContent = {
                        Text(
                            (if (email == null) "None" else if (showEmail) email else maskEmail(email)) +
                                if (email != null && !verified) " · not verified" else "",
                        )
                    },
                    trailingContent = {
                        if (email != null) TextButton(onClick = { showEmail = !showEmail }) { Text(if (showEmail) "Hide" else "Show") }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickableRow { dialog = "email" },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Phone") },
                    supportingContent = { Text(phone?.let { if (showEmail) it else "•••• " + it.takeLast(4) } ?: "None") },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            item { SettingRow("Password", "Change the password you sign in with.") { dialog = "password" } }
            item {
                ListItem(
                    headlineContent = { Text("Two-factor authentication") },
                    supportingContent = {
                        Text(if (mfa) "On. Librecord asks for a code before changes that need it." else "Off. You can turn it on in Discord's own app or website.")
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            item { SectionLabel("Privacy and devices") }
            item { SettingRow("Privacy & safety", "Who can DM you or add you, the spam filter and sensitive media.") { nav.push("privacy") } }
            item { SettingRow("Devices", "Everywhere you're signed in, and signing them out.") { nav.push("devices") } }
            item { SettingRow("Connections", "Spotify, Steam, GitHub and other accounts on your profile.") { nav.push("connections") } }
        }
    }
    when (dialog) {
        "username" -> me?.let { ChangeUsernameDialog(c, it.username) { dialog = null } }
        "email" -> ChangeEmailDialog(c, email, verified && email != null) { dialog = null }
        "password" -> ChangePasswordDialog(c) { dialog = null }
    }
    if (editProfile) EditProfileSheet(c) { editProfile = false }
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(onClick = onClick)

private fun maskEmail(email: String): String {
    val at = email.indexOf('@')
    if (at <= 0) return "••••••"
    return email.take(minOf(2, at)) + "••••" + email.substring(at)
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, enabled: Boolean = true) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, enabled = enabled,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Icon(if (shown) Icons2.EyeOff else Icons2.Eye, contentDescription = if (shown) "Hide password" else "Show password")
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ErrorText(error: String?) {
    if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ChangeUsernameDialog(c: DiscordClient, current: String, onClose: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    var password by remember { mutableStateOf("") }
    var taken by remember { mutableStateOf<Boolean?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val clean = name.trim().lowercase()
    val valid = clean.length in 2..32 && clean.matches(Regex("[a-z0-9_.]+")) && !clean.contains("..")
    LaunchedEffect(clean) {
        taken = null
        if (valid && clean != current) {
            delay(500)
            taken = runCatching { c.api { it.usernameTaken(clean) } }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Change username") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(32); error = null },
                    label = { Text("Username") }, prefix = { Text("@") }, singleLine = true, enabled = !busy,
                    isError = (name.isNotEmpty() && !valid) || taken == true,
                    supportingText = {
                        Text(
                            when {
                                !valid -> "2 to 32 lowercase letters, numbers, _ and ."
                                clean == current -> "This is your username now."
                                taken == true -> "Someone already has this one."
                                taken == false -> "Available."
                                else -> "Checking…"
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                PasswordField(password, { password = it; error = null }, "Current password", enabled = !busy)
                ErrorText(error)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && valid && clean != current && taken != true && password.isNotEmpty(),
                onClick = {
                    busy = true
                    c.sudoAction(
                        "Couldn't change your username",
                        done = { c.notice = "Your username is now @$clean."; onClose() },
                        failed = { busy = false; error = it.ifBlank { null } },
                    ) { r -> c.meChanged(r.editMe(JSONObject().put("username", clean).put("password", password))) }
                },
            ) { Text(if (busy) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } },
    )
}

/** Verified email: a code goes to the old address first. Unverified: straight to the new one. */
@Composable
private fun ChangeEmailDialog(c: DiscordClient, current: String?, needsCode: Boolean, onClose: () -> Unit) {
    var stage by remember { mutableStateOf(if (needsCode) "send" else "new") }
    var code by remember { mutableStateOf("") }
    var emailToken by remember { mutableStateOf<String?>(null) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val emailOk = email.trim().matches(Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Change email") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (stage) {
                    "send" -> Text("First, Discord emails a code to ${current?.let { maskEmail(it) } ?: "your current address"} to check it's you.")
                    "code" -> {
                        Text("Enter the code sent to ${current?.let { maskEmail(it) } ?: "your email"}.")
                        OutlinedTextField(
                            value = code, onValueChange = { code = it.take(12); error = null }, label = { Text("Code") },
                            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    else -> {
                        OutlinedTextField(
                            value = email, onValueChange = { email = it; error = null }, label = { Text("New email") },
                            singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        PasswordField(password, { password = it; error = null }, "Current password", enabled = !busy)
                        Text(
                            "Discord then sends a link to the new address to confirm it.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                ErrorText(error)
            }
        },
        confirmButton = {
            val fail: (String) -> Unit = { busy = false; error = it.ifBlank { null } }
            when (stage) {
                "send" -> TextButton(enabled = !busy, onClick = {
                    busy = true
                    c.sudoAction("Couldn't send the code", done = { busy = false; stage = "code" }, failed = fail) { r -> r.sendEmailCode() }
                }) { Text(if (busy) "Sending…" else "Send code") }
                "code" -> TextButton(enabled = !busy && code.isNotBlank(), onClick = {
                    busy = true
                    c.sudoAction("Couldn't check the code", done = { busy = false; stage = "new" }, failed = fail) { r ->
                        emailToken = r.verifyEmailCode(code.trim())
                    }
                }) { Text(if (busy) "Checking…" else "Next") }
                else -> TextButton(enabled = !busy && emailOk && password.isNotEmpty(), onClick = {
                    busy = true
                    val to = email.trim()
                    c.sudoAction(
                        "Couldn't change your email",
                        done = { c.notice = "Check $to for a link to confirm it."; onClose() },
                        failed = fail,
                    ) { r ->
                        val body = JSONObject().put("email", to).put("password", password)
                        emailToken?.let { body.put("email_token", it) }
                        c.meChanged(r.editMe(body))
                    }
                }) { Text(if (busy) "Saving…" else "Save") }
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } },
    )
}

@Composable
private fun ChangePasswordDialog(c: DiscordClient, onClose: () -> Unit) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val ok = old.isNotEmpty() && new.length in 8..72 && new == again
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Change password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField(old, { old = it; error = null }, "Current password", enabled = !busy)
                PasswordField(new, { new = it.take(72); error = null }, "New password", enabled = !busy)
                PasswordField(again, { again = it.take(72); error = null }, "New password again", enabled = !busy)
                Text(
                    when {
                        new.isNotEmpty() && new.length < 8 -> "At least 8 characters."
                        again.isNotEmpty() && again != new -> "The new passwords don't match."
                        else -> "Your other devices get signed out."
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ErrorText(error)
            }
        },
        confirmButton = {
            TextButton(enabled = ok && !busy, onClick = {
                busy = true
                c.sudoAction(
                    "Couldn't change your password",
                    done = { c.notice = "Password changed."; onClose() },
                    failed = { busy = false; error = it.ifBlank { null } },
                ) { r -> c.meChanged(r.editMe(JSONObject().put("password", old).put("new_password", new))) }
            }) { Text(if (busy) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } },
    )
}

/** Discord wants a 2FA code (or your password) before a change goes through. */
@Composable
fun MfaDialog(c: DiscordClient, ask: DiscordClient.MfaAsk) {
    val scope = rememberCoroutineScope()
    val order = listOf("totp", "sms", "backup", "password")
    val kinds = order.filter { it in ask.methods }
    var kind by remember(ask) { mutableStateOf(kinds.firstOrNull() ?: "password") }
    var code by remember(ask) { mutableStateOf("") }
    var error by remember(ask) { mutableStateOf<String?>(null) }
    var busy by remember(ask) { mutableStateOf(false) }
    var smsSent by remember(ask) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) c.cancelMfa() },
        title = { Text("Confirm it's you") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (kind) {
                        "totp" -> "Enter the 6-digit code from your authenticator app."
                        "sms" -> if (smsSent) "Enter the code texted to your phone." else "Discord can text a code to your phone."
                        "backup" -> "Enter one of your 8-character backup codes."
                        else -> "Enter your Discord password."
                    },
                )
                if (kinds.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in kinds) FilterChip(
                        selected = kind == k,
                        onClick = { kind = k; code = ""; error = null },
                        label = { Text(when (k) { "totp" -> "Authenticator"; "sms" -> "Text message"; "backup" -> "Backup code"; else -> "Password" }) },
                    )
                }
                if (kind == "sms" && !smsSent) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try { c.api { it.mfaSms(ask.ticket) }; smsSent = true } catch (e: Exception) { error = c.errorText(e, "Couldn't send a text") }
                            busy = false
                        }
                    }) { Text("Text me a code") }
                } else if (kind == "password") {
                    PasswordField(code, { code = it; error = null }, "Password", enabled = !busy)
                } else {
                    OutlinedTextField(
                        value = code, onValueChange = { code = it.take(12); error = null }, label = { Text("Code") }, singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = if (kind == "backup") KeyboardType.Ascii else KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                ErrorText(error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && code.isNotBlank(), onClick = {
                busy = true
                c.finishMfa(ask, kind, code) { busy = false; error = it }
            }) { Text(if (busy) "Checking…" else "Confirm") }
        },
        dismissButton = { TextButton(onClick = { c.cancelMfa() }, enabled = !busy) { Text("Cancel") } },
    )
}

// ---------- Profile pictures ----------

/**
 * Reads a picture, crops it to [w]:[h] from the middle and shrinks it to at most [w] wide, as a data URI
 * for Discord. GIFs are sent as they are, so they stay animated (Discord takes those only with Nitro).
 */
internal fun imageDataUri(context: Context, uri: Uri, mime: String, w: Int, h: Int): String? = imageData(context, uri, mime, w, h)

private fun imageData(context: Context, uri: Uri, mime: String, w: Int, h: Int): String? {
    return runCatching {
    val cr = context.contentResolver
    if (mime == "image/gif") {
        val bytes = cr.openInputStream(uri)?.use { it.readBytes() }
        if (bytes != null && bytes.size <= 10 * 1024 * 1024) {
            return "data:image/gif;base64," + java.util.Base64.getEncoder().encodeToString(bytes)
        }
    }
    val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val s = info.size
        val scale = maxOf(w.toFloat() / s.width, h.toFloat() / s.height)
        if (scale < 1f) d.setTargetSize((s.width * scale).roundToInt().coerceAtLeast(1), (s.height * scale).roundToInt().coerceAtLeast(1))
    }
    val ratio = w.toFloat() / h
    val cw: Int
    val ch: Int
    if (src.width.toFloat() / src.height > ratio) {
        ch = src.height; cw = (ch * ratio).roundToInt().coerceIn(1, src.width)
    } else {
        cw = src.width; ch = (cw / ratio).roundToInt().coerceIn(1, src.height)
    }
    var out = Bitmap.createBitmap(src, (src.width - cw) / 2, (src.height - ch) / 2, cw, ch)
    if (out.width > w) out = Bitmap.createScaledBitmap(out, w, h, true)
    val png = mime == "image/png" && w == h // Keeps a see-through avatar see-through.
    val bytes = ByteArrayOutputStream().also { out.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    "data:image/${if (png) "png" else "jpeg"};base64," + java.util.Base64.getEncoder().encodeToString(bytes)
    }.getOrNull()
}

// ---------- Privacy & safety ----------

@Composable
fun PrivacyScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val lock = remember { Mutex() }
    var p by remember { mutableStateOf<Privacy?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var askApply by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        try { p = Privacy.read(c.api { it.settingsProto() } ?: ByteArray(0)) } catch (e: Exception) { error = c.errorText(e, "Couldn't load your settings") }
    }
    fun save(want: Privacy) {
        val before = p
        p = want
        scope.launch {
            lock.withLock {
                try {
                    // Discord replaces whole sections, so change the newest copy.
                    val latest = c.api { it.settingsProto() } ?: ByteArray(0)
                    Privacy.patch(latest, want)?.let { patch -> c.api { it.patchSettingsProto(patch) } }
                } catch (e: Exception) {
                    p = before
                    c.notice = c.errorText(e, "Couldn't save that")
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Privacy & safety", onBack = { nav.back() })
        val cur = p
        if (cur == null) {
            if (error != null) CenterNote(error!!) else CenterNote("Loading…", loading = true)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { SectionLabel("Direct messages") }
            item {
                val blocked = cur.restrictedGuilds.count { id -> c.guilds.any { it.id == id } }
                SwitchRow(
                    "Allow DMs from server members",
                    "For servers you join from now on." + if (blocked > 0) " $blocked of your servers can't DM you now." else "",
                    !cur.newServersRestricted,
                ) { askApply = it }
            }
            item {
                Pick(
                    "Filter spam in DMs", cur.spamFilter.toString(),
                    listOf("3" to "From everyone", "2" to "From non-friends", "1" to "Off"),
                ) { save(cur.copy(spamFilter = it.toInt())) }
            }
            item { SectionLabel("Sensitive media") }
            item {
                Text(
                    "What Discord does with pictures it thinks are explicit.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            val media = listOf("1" to "Show", "2" to "Blur", "3" to "Block")
            item { Pick("DMs from friends", cur.mediaFriends.toString(), media) { save(cur.copy(mediaFriends = it.toInt())) } }
            item { Pick("DMs from others", cur.mediaOthers.toString(), media) { save(cur.copy(mediaOthers = it.toInt())) } }
            item { Pick("Server channels", cur.mediaServers.toString(), media) { save(cur.copy(mediaServers = it.toInt())) } }
            item { SectionLabel("Who can send you friend requests") }
            val everyone = cur.friendSources and Privacy.EVERYONE != 0
            item {
                SwitchRow("Everyone", null, everyone) { on ->
                    save(cur.copy(friendSources = if (on) Privacy.ALL else Privacy.MUTUAL_FRIENDS or Privacy.MUTUAL_GUILDS))
                }
            }
            item {
                SwitchRow("Friends of friends", null, everyone || cur.friendSources and Privacy.MUTUAL_FRIENDS != 0, enabled = !everyone) { on ->
                    save(cur.copy(friendSources = if (on) cur.friendSources or Privacy.MUTUAL_FRIENDS else cur.friendSources and Privacy.MUTUAL_FRIENDS.inv()))
                }
            }
            item {
                SwitchRow("Server members", null, everyone || cur.friendSources and Privacy.MUTUAL_GUILDS != 0, enabled = !everyone) { on ->
                    save(cur.copy(friendSources = if (on) cur.friendSources or Privacy.MUTUAL_GUILDS else cur.friendSources and Privacy.MUTUAL_GUILDS.inv()))
                }
            }
        }
    }
    askApply?.let { allow ->
        val cur = p ?: return@let
        AlertDialog(
            onDismissRequest = { askApply = null },
            title = { Text(if (allow) "Allow DMs from server members?" else "Turn off DMs from server members?") },
            text = { Text("Change this for the ${c.guilds.size} servers you're in now as well, or only for servers you join later?") },
            confirmButton = {
                TextButton(onClick = {
                    askApply = null
                    save(cur.copy(newServersRestricted = !allow, restrictedGuilds = if (allow) emptySet() else c.guilds.mapTo(LinkedHashSet()) { it.id }))
                }) { Text("All servers") }
            },
            dismissButton = {
                TextButton(onClick = { askApply = null; save(cur.copy(newServersRestricted = !allow)) }) { Text("Only new ones") }
            },
        )
    }
}

/** A setting with a few choices, as chips. */
@Composable
private fun Pick(title: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            for ((key, label) in options) FilterChip(selected = value == key, onClick = { if (value != key) onPick(key) }, label = { Text(label) })
        }
    }
}

// ---------- Devices ----------

@Composable
fun DevicesScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var list by remember { mutableStateOf<List<JSONObject>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(reload) {
        try {
            val a = c.api { it.sessions() }
            list = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.sortedByDescending { it.optString("approx_last_used_time") }
        } catch (e: Exception) {
            error = c.errorText(e, "Couldn't load your devices")
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Devices", onBack = { nav.back() })
        val all = list
        if (all == null) {
            if (error != null) CenterNote(error!!) else CenterNote("Loading…", loading = true)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text(
                    "Everywhere your account is signed in. Signing one out ends it there. Discord doesn't say which one is this phone.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (all.isEmpty()) item { Text("Nothing here.", modifier = Modifier.padding(16.dp)) }
            items(all, key = { it.optString("id_hash") }) { s ->
                val info = s.optJSONObject("client_info")
                fun field(k: String) = info?.optString(k)?.takeIf { it.isNotBlank() && it != "null" }
                ListItem(
                    headlineContent = { Text(listOfNotNull(field("platform"), field("os")).joinToString(" · ").ifEmpty { "Unknown device" }) },
                    supportingContent = {
                        Text(listOfNotNull(field("location"), lastUsed(context, s.optString("approx_last_used_time"))).joinToString(" · "))
                    },
                    trailingContent = { TextButton(onClick = { confirm = s }) { Text("Sign out") } },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
    confirm?.let { s ->
        var busy by remember(s) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) confirm = null },
            title = { Text("Sign this device out?") },
            text = { Text("If it's this phone, Librecord gets signed out too.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    c.sudoAction(
                        "Couldn't sign it out",
                        done = { confirm = null; c.notice = "Signed out."; reload++ },
                        failed = { busy = false; if (it.isNotBlank()) c.notice = it },
                    ) { r -> r.logoutSessions(listOf(s.optString("id_hash"))) }
                }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }, enabled = !busy) { Text("Cancel") } },
        )
    }
}

private fun lastUsed(context: Context, iso: String): String? = runCatching {
    val ms = java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()
    "used " + android.text.format.DateUtils.getRelativeTimeSpanString(ms, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS)
}.getOrNull()

// ---------- Connections ----------

private val connectionNames = linkedMapOf(
    "spotify" to "Spotify", "steam" to "Steam", "xbox" to "Xbox", "playstation" to "PlayStation Network",
    "github" to "GitHub", "twitch" to "Twitch", "youtube" to "YouTube", "reddit" to "Reddit", "twitter" to "X (Twitter)",
    "tiktok" to "TikTok", "bluesky" to "Bluesky", "battlenet" to "Battle.net", "epicgames" to "Epic Games",
    "riotgames" to "Riot Games", "leagueoflegends" to "League of Legends", "roblox" to "Roblox", "crunchyroll" to "Crunchyroll",
    "soundcloud" to "SoundCloud", "amazon-music" to "Amazon Music", "bungie" to "Bungie.net", "ebay" to "eBay",
    "paypal" to "PayPal", "facebook" to "Facebook",
)

internal fun connectionName(type: String) = connectionNames[type] ?: type.replaceFirstChar { it.uppercase() }

/** Services whose activity can show as your status. */
private val activityTypes = setOf("spotify", "xbox", "playstation", "twitch", "youtube", "crunchyroll", "steam", "battlenet", "riotgames", "leagueoflegends", "epicgames")

@Composable
fun ConnectionsScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<JSONObject>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf<Pair<String, String>?>(null) }
    var remove by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(reload) {
        try {
            val a = c.api { it.connections() }
            list = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("type") != "contacts" }
        } catch (e: Exception) {
            error = c.errorText(e, "Couldn't load your connections")
        }
    }
    fun edit(conn: JSONObject, key: String, value: Any) {
        val type = conn.optString("type")
        val id = conn.optString("id")
        list = list?.map { if (it.optString("type") == type && it.optString("id") == id) JSONObject(it.toString()).put(key, value) else it }
        c.chatAction("Couldn't change ${connectionName(type)}", failed = { reload++ }) { r -> r.editConnection(type, id, JSONObject().put(key, value)) }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Connections", onBack = { nav.back() }) {
            IconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, contentDescription = "Add a connection") }
        }
        val all = list
        if (all == null) {
            if (error != null) CenterNote(error!!) else CenterNote("Loading…", loading = true)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (all.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No accounts connected yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { adding = true }, modifier = Modifier.padding(top = 12.dp)) { Text("Add one") }
                }
            }
            items(all, key = { it.optString("type") + ":" + it.optString("id") }) { conn ->
                val type = conn.optString("type")
                Column {
                    ListItem(
                        headlineContent = { Text(connectionName(type), fontWeight = FontWeight.SemiBold) },
                        supportingContent = {
                            Text(
                                conn.optString("name") +
                                    (if (!conn.optBoolean("verified", true)) " · not verified" else "") +
                                    (if (conn.optBoolean("revoked")) " · needs connecting again" else ""),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            IconButton(onClick = { remove = conn }) { Icon(Icons.Filled.Close, contentDescription = "Remove ${connectionName(type)}") }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                    SwitchRow("Show on profile", null, conn.optInt("visibility") == 1) { edit(conn, "visibility", if (it) 1 else 0) }
                    if (type in activityTypes) {
                        SwitchRow("Show as your status", "What you're playing or listening to.", conn.optBoolean("show_activity")) { edit(conn, "show_activity", it) }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
    if (adding) {
        ModalBottomSheet(onDismissRequest = { adding = false }, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            Text("Add a connection", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(connectionNames.entries.toList(), key = { it.key }) { (type, name) ->
                    ListItem(
                        headlineContent = { Text(name) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickableRow {
                            adding = false
                            scope.launch {
                                try { connecting = type to c.api { it.connectUrl(type) } }
                                catch (e: Exception) { c.notice = c.errorText(e, "Couldn't start connecting $name") }
                            }
                        },
                    )
                }
            }
        }
    }
    connecting?.let { (type, url) ->
        ConnectDialog(
            title = "Connect ${connectionName(type)}",
            url = url,
            onClose = { connecting = null },
        ) { query ->
            connecting = null
            if (query["code"] == null && query.keys.none { it.startsWith("openid.") }) {
                c.notice = "${connectionName(type)} wasn't connected."
                return@ConnectDialog
            }
            val body = JSONObject().put("insecure", false).put("friend_sync", false)
            query["state"]?.let { body.put("state", it) }
            query["code"]?.let { body.put("code", it) }
            val openid = query.filterKeys { it.startsWith("openid.") }
            if (openid.isNotEmpty()) body.put("openid_params", JSONObject(openid))
            c.chatAction("Couldn't connect ${connectionName(type)}", done = { c.notice = "${connectionName(type)} connected."; reload++ }) { r ->
                r.connectCallback(type, body)
            }
        }
    }
    remove?.let { conn ->
        val type = conn.optString("type")
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Remove ${connectionName(type)}?") },
            text = { Text("${conn.optString("name")} stops showing on your profile. Servers you joined through it may remove you.") },
            confirmButton = {
                TextButton(onClick = {
                    remove = null
                    list = list?.filterNot { it.optString("type") == type && it.optString("id") == conn.optString("id") }
                    c.chatAction("Couldn't remove ${connectionName(type)}", failed = { reload++ }) { r -> r.removeConnection(type, conn.optString("id")) }
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } },
        )
    }
}

/**
 * Signs in to another service in a web page, and hands back the query of the address it sends you
 * back to on Discord, which holds what Discord needs to finish connecting.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ConnectDialog(title: String, url: String, onClose: () -> Unit, onDone: (Map<String, String>) -> Unit) {
    var loading by remember { mutableStateOf(true) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Cancel") }
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (loading) CircularProgressIndicator(Modifier.padding(end = 12.dp).size(20.dp), strokeWidth = 2.dp)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            var handled = false
                            fun back(uri: Uri): Boolean {
                                val host = uri.host ?: return false
                                val discord = host == "discord.com" || host.endsWith(".discord.com") || host == "discordapp.com"
                                if (!discord || uri.path?.startsWith("/connections/") != true) return false
                                if (!handled) {
                                    handled = true
                                    onDone(uri.queryParameterNames.associateWith { uri.getQueryParameter(it).orEmpty() })
                                }
                                return true
                            }
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                // Some sign-in pages (Google's) refuse pages inside apps; look like the browser.
                                settings.userAgentString = settings.userAgentString.replace("; wv", "")
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = back(request.url)
                                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                        loading = true
                                        if (back(Uri.parse(url))) view.stopLoading()
                                    }
                                    override fun onPageFinished(view: WebView, url: String) { loading = false }
                                }
                                loadUrl(url)
                            }
                        },
                        onRelease = { it.stopLoading(); it.destroy() },
                    )
                }
            }
        }
    }
}
