@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Parse
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** The extra parts of a profile: banner, bio, badges and the accounts shown on it. */
internal class ProfileExtras(
    val banner: String?,
    val accent: Int?,
    val bio: String?,
    val pronouns: String?,
    /** Icon URL to description. */
    val badges: List<Pair<String, String>>,
    /** type, name, account id, verified. */
    val connections: List<Connection>,
)

internal class Connection(val type: String, val name: String, val id: String, val verified: Boolean)

internal fun profileExtras(o: JSONObject, userId: String): ProfileExtras {
    val u = o.optJSONObject("user") ?: JSONObject()
    val up = o.optJSONObject("user_profile")
    fun text(j: JSONObject?, k: String) = j?.optString(k)?.takeIf { j.has(k) && !j.isNull(k) && it.isNotBlank() }
    val bannerHash = text(up, "banner") ?: text(u, "banner")
    val badges = Parse.run {
        o.optJSONArray("badges").mapObjects { b ->
            val icon = b.str("icon") ?: return@mapObjects null
            "https://cdn.discordapp.com/badge-icons/$icon.png" to b.optString("description")
        }
    }
    val connections = Parse.run {
        o.optJSONArray("connected_accounts").mapObjects { a ->
            Connection(a.optString("type"), a.optString("name"), a.optString("id"), a.optBoolean("verified"))
        }
    }
    return ProfileExtras(
        banner = bannerHash?.let { "https://cdn.discordapp.com/banners/$userId/$it.${if (it.startsWith("a_")) "gif" else "png"}?size=600" },
        accent = when {
            up != null && up.has("accent_color") && !up.isNull("accent_color") -> up.optInt("accent_color")
            u.has("accent_color") && !u.isNull("accent_color") -> u.optInt("accent_color")
            else -> null
        },
        bio = text(up, "bio") ?: text(u, "bio"),
        pronouns = text(up, "pronouns"),
        badges = badges,
        connections = connections,
    )
}

/** Where a connected account lives on the web, when there's a page for it. */
internal fun connectionUrl(c: Connection): String? = when (c.type) {
    "github" -> "https://github.com/${c.name}"
    "reddit" -> "https://www.reddit.com/user/${c.name}"
    "twitter" -> "https://x.com/${c.name}"
    "twitch" -> "https://www.twitch.tv/${c.name}"
    "youtube" -> "https://www.youtube.com/channel/${c.id}"
    "steam" -> "https://steamcommunity.com/profiles/${c.id}"
    "spotify" -> "https://open.spotify.com/user/${c.id}"
    "tiktok" -> "https://www.tiktok.com/@${c.name}"
    "bluesky" -> "https://bsky.app/profile/${c.name}"
    "soundcloud" -> "https://soundcloud.com/${c.name}"
    "roblox" -> "https://www.roblox.com/users/${c.id}/profile"
    "ebay" -> "https://www.ebay.com/usr/${c.name}"
    "facebook" -> "https://www.facebook.com/${c.id}"
    else -> null
}

/** Discord's own sign-up date, from the time inside an id. */
internal fun memberSince(id: String): String? {
    val ms = id.toLongOrNull()?.let { (it shr 22) + 1420070400000L } ?: return null
    return java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
}

@Composable
internal fun BadgeRow(badges: List<Pair<String, String>>) {
    if (badges.isEmpty()) return
    var shown by remember { mutableStateOf<String?>(null) }
    Column {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((icon, about) in badges) {
                    AsyncImage(
                        icon, contentDescription = about,
                        modifier = Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).clickable { shown = if (shown == about) null else about },
                    )
                }
            }
        }
        shown?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
    }
}

@Composable
internal fun ConnectionRows(list: List<Connection>) {
    val uri = LocalUriHandler.current
    list.forEachIndexed { i, conn ->
        if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant)
        val url = connectionUrl(conn)
        Row(
            Modifier.fillMaxWidth().clickable(enabled = url != null) { url?.let { runCatching { uri.openUri(it) } } }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    connectionName(conn.type).take(1),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(conn.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (conn.verified) Text(" ✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                Text(connectionName(conn.type), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (url != null) Icon(Icons2.OpenInNew, contentDescription = "Open", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ProfileCard(title: String? = null, action: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            if (title != null) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    action?.invoke()
                }
            }
            content()
        }
    }
}

/** Your own profile, full screen: what people see, with the ways to change it. */
@Composable
fun MyProfileScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val me = c.me ?: run { CenterNote("Signing in…", loading = true); return }
    var extras by remember { mutableStateOf<ProfileExtras?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(me.id, me.avatar, reload) {
        try {
            extras = profileExtras(c.api { it.profile(me.id, null) }, me.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The page still works from what the app already knows.
        }
    }
    if (editing) EditProfileSheet(c) { editing = false; reload++ }
    if (account) AccountSheet(c) { account = false }
    val scheme = MaterialTheme.colorScheme
    val x = extras
    val status = c.prefs.status
    Box(Modifier.fillMaxSize().background(scheme.surface)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Banner, with the avatar hanging off its bottom edge.
            Box(Modifier.fillMaxWidth()) {
                val accent = x?.accent?.let { Color(0xFF000000 or (it.toLong() and 0xFFFFFF)) }
                Box(
                    Modifier.fillMaxWidth().height(190.dp).background(
                        if (accent != null) Brush.verticalGradient(listOf(accent, accent))
                        else Brush.verticalGradient(listOf(scheme.primaryContainer, scheme.tertiaryContainer))
                    ),
                ) {
                    x?.banner?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp)) {
                        RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back") { nav.back() }
                        Spacer(Modifier.weight(1f))
                        RoundIcon(Icons.Filled.Settings, "Settings") { nav.push("settings") }
                    }
                }
                Row(Modifier.padding(start = 16.dp, top = 140.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(104.dp).clip(CircleShape).background(scheme.surface).padding(6.dp)) {
                        AvatarWithStatus(me, status, 92.dp)
                    }
                    // Status bubble, like a thought next to the avatar.
                    Surface(
                        onClick = { account = true },
                        shape = RoundedCornerShape(18.dp),
                        color = scheme.surfaceContainerHigh,
                        modifier = Modifier.padding(start = 10.dp, top = 30.dp, end = 16.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            val custom = c.prefs.customStatus
                            if (custom.isBlank()) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                                Text("Set a status", color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                            } else {
                                Text(custom, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable { account = true }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(me.displayName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Switch account or status", tint = scheme.onSurfaceVariant)
                }
                Text(
                    me.username + (x?.pronouns?.let { " • $it" } ?: ""),
                    color = scheme.onSurfaceVariant,
                )
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(statusColor(status)))
                    Text(statusLabel(status), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                }
                x?.badges?.takeIf { it.isNotEmpty() }?.let {
                    Spacer(Modifier.height(10.dp))
                    BadgeRow(it)
                }
                Spacer(Modifier.height(14.dp))
                Button(onClick = { editing = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Icon(Icons2.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Edit Profile", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            PrimaryTabRow(selectedTabIndex = tab, containerColor = scheme.surface, modifier = Modifier.padding(horizontal = 16.dp)) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("About") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Friends · ${c.friends().size}") })
            }
            Spacer(Modifier.height(8.dp))
            if (tab == 0) {
                if (!c.activities[me.id].isNullOrEmpty()) {
                    ProfileCard {
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) { ProfileActivities(c, me.id) }
                    }
                }
                ProfileCard("About me", action = { IconButton(onClick = { editing = true }) { Icon(Icons2.Edit, contentDescription = "Edit bio", modifier = Modifier.size(18.dp)) } }) {
                    Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                        val bio = x?.bio
                        if (bio != null) MarkdownText(c, bio)
                        else Text("Tell people a little about yourself.", color = scheme.onSurfaceVariant)
                    }
                }
                ProfileCard("Member since") {
                    Text(
                        memberSince(me.id) ?: "",
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 2.dp),
                    )
                }
                ProfileCard("Connections", action = {
                    IconButton(onClick = { nav.push("connections") }) { Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Manage connections") }
                }) {
                    val list = x?.connections.orEmpty()
                    if (list.isEmpty()) {
                        Text(
                            "Show your GitHub, Spotify and more on your profile.",
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.clickable { nav.push("connections") }.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        )
                    } else {
                        ConnectionRows(list)
                    }
                }
            } else {
                val friends = c.friends()
                ProfileCard {
                    if (friends.isEmpty()) {
                        Text("No friends yet.", color = scheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                    val online = friends.sortedBy { if ((c.presence[it.id] ?: "offline") == "offline") 1 else 0 }
                    for (f in online) {
                        Row(
                            Modifier.fillMaxWidth().clickable { nav.profile = f.id to null }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarWithStatus(f.user, c.presence[f.id]?.takeIf { it != "offline" }, 40.dp)
                            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                Text(f.nickname ?: f.user.displayName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    c.activities[f.id]?.firstOrNull()?.let { activitySummary(it) } ?: c.customStatus[f.id] ?: statusLabel(c.presence[f.id]),
                                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(110.dp))
        }
        // Shortcuts, floating over the bottom.
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = scheme.surfaceContainerHighest,
            shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
        ) {
            Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                Shortcut(Icons2.Bookmark, "Saved") { nav.push("saved") }
                Shortcut(Icons2.Person, "Account") { nav.push("account") }
                Shortcut(Icons2.Eye, "Look") { nav.push("appearance") }
                Shortcut(Icons.Filled.Settings, "Settings") { nav.push("settings") }
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = Color.White) }
}

@Composable
private fun Shortcut(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
    }
}
