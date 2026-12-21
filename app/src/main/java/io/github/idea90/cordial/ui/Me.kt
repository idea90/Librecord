@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.idea90.cordial.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.graphics.lerp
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
import androidx.compose.material3.Surface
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
    /** Profile theme: two colours, when set. */
    val theme: List<Int> = emptyList(),
    /** Avatar decoration picture. */
    val decoration: String? = null,
    /** Server tag shown next to the name, and its badge. */
    val tag: String? = null,
    val tagBadge: String? = null,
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
        theme = up?.optJSONArray("theme_colors")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty(),
        decoration = u.optJSONObject("avatar_decoration_data")?.let { text(it, "asset") }
            ?.let { "https://cdn.discordapp.com/avatar-decoration-presets/$it.png?size=240&passthrough=true" },
        tag = u.optJSONObject("primary_guild")?.takeIf { it.optBoolean("identity_enabled", true) }?.let { text(it, "tag") },
        tagBadge = u.optJSONObject("primary_guild")?.let { g ->
            val gid = text(g, "identity_guild_id")
            val badge = text(g, "badge")
            if (gid != null && badge != null) "https://cdn.discordapp.com/guild-tag-badges/$gid/$badge.png?size=32" else null
        },
    )
}

/** A service's own colour, for its connection tile. */
internal fun connectionColor(type: String): Color = Color(
    when (type) {
        "github" -> 0xFF24292F
        "spotify" -> 0xFF1DB954
        "steam" -> 0xFF1B2838
        "reddit" -> 0xFFFF4500
        "twitch" -> 0xFF9146FF
        "youtube" -> 0xFFFF0033
        "twitter", "tiktok" -> 0xFF111111
        "xbox" -> 0xFF107C10
        "playstation" -> 0xFF003791
        "bluesky" -> 0xFF1185FE
        "battlenet" -> 0xFF148EFF
        "epicgames" -> 0xFF2A2A2A
        "riotgames", "leagueoflegends" -> 0xFFD13639
        "roblox" -> 0xFF393B3D
        "crunchyroll" -> 0xFFF47521
        "soundcloud" -> 0xFFFF5500
        "facebook" -> 0xFF1877F2
        "paypal" -> 0xFF003087
        "ebay" -> 0xFFE53238
        else -> 0xFF5865F2
    }
)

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

internal fun joinYear(id: String): String =
    id.toLongOrNull()?.let { java.time.Instant.ofEpochMilli((it shr 22) + 1420070400000L).atZone(java.time.ZoneId.systemDefault()).year.toString() } ?: ""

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
            ConnectionTile(conn.type)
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
internal fun ProfileCard(color: Color, title: String? = null, action: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(
        color = color,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            if (title != null) {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 8.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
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
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var extras by remember { mutableStateOf<ProfileExtras?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(me.id, me.avatar, reload) {
        try {
            extras = profileExtras(c.api { it.profile(me.id, null, mutual = false) }, me.id)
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
    fun rgb(v: Int) = Color(0xFF000000 or (v.toLong() and 0xFFFFFF))
    // The page takes its colour from your profile theme, else your banner colour, else the app's accent.
    val tint = x?.theme?.firstOrNull()?.let(::rgb) ?: x?.accent?.let(::rgb) ?: scheme.primary
    val tint2 = x?.theme?.getOrNull(1)?.let(::rgb) ?: tint
    val bg = lerp(scheme.surface, tint, if (x?.theme?.isNotEmpty() == true) 0.28f else 0.12f)
    val card = lerp(bg, scheme.onSurface, 0.07f)
    val avatarSize = 96.dp
    val bannerHeight = 176.dp

    Box(Modifier.fillMaxSize().background(bg)) {
        // A soft glow of the second theme colour behind the lower half.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to tint2.copy(alpha = 0.16f))))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth()) {
                // Banner, fading into the page.
                Box(
                    Modifier.fillMaxWidth().height(bannerHeight)
                        .background(Brush.linearGradient(listOf(tint, tint2.copy(alpha = 0.85f), lerp(tint, Color.Black, 0.3f)))),
                ) {
                    x?.banner?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to bg.copy(alpha = 0.9f))))
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        GlassButton(Icons.AutoMirrored.Filled.ArrowBack, "Back") { nav.back() }
                        Spacer(Modifier.weight(1f))
                        GlassButton(Icons.Filled.Settings, "Settings") { nav.push("settings") }
                    }
                }
                // Avatar with a ring the colour of the page, its decoration and your status.
                // The ring follows the avatar's own shape (circle, rounded or square, from Appearance).
                val avatarShape = LocalLook.current.avatarShape
                Box(
                    Modifier.padding(start = 18.dp, top = bannerHeight - avatarSize / 2 - 8.dp).size(avatarSize + 12.dp)
                        .clip(avatarShape).background(bg).clickable { editing = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Avatar(me, avatarSize)
                }
                x?.decoration?.let {
                    AsyncImage(
                        it, contentDescription = null,
                        modifier = Modifier.padding(start = 18.dp + 6.dp - avatarSize * 0.1f, top = bannerHeight - avatarSize / 2 - 2.dp - avatarSize * 0.1f)
                            .size(avatarSize * 1.2f),
                    )
                }
                // Status dot last, so the decoration can't cover it; its border is the page colour.
                Box(
                    Modifier.padding(start = 18.dp + 6.dp + avatarSize - 25.dp, top = bannerHeight + avatarSize / 2 - 27.dp)
                        .size(30.dp).clip(CircleShape).background(bg).padding(5.dp).clip(CircleShape).background(statusColor(status)),
                )
                // A thought bubble for your status.
                Column(Modifier.padding(start = 18.dp + avatarSize + 14.dp, top = bannerHeight - 6.dp, end = 16.dp)) {
                    Surface(onClick = { account = true }, shape = RoundedCornerShape(20.dp), color = card, shadowElevation = 2.dp) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val custom = c.prefs.customStatus
                            val activity = c.activities[me.id]?.firstOrNull()?.let { activitySummary(it) }
                            when {
                                custom.isNotBlank() -> Text(custom, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                activity != null -> Text(activity, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                else -> {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                                    Text("What's on your mind?", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 6.dp))
                                }
                            }
                        }
                    }
                    Row(Modifier.padding(start = 2.dp, top = 3.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(card))
                    }
                }
            }

            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp)).clickable { account = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        me.displayName, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Switch account or status", tint = scheme.onSurfaceVariant)
                }
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        me.username + (x?.pronouns?.let { " • $it" } ?: ""),
                        color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    x?.tag?.let { tag ->
                        Surface(shape = RoundedCornerShape(8.dp), color = card, modifier = Modifier.padding(start = 8.dp)) {
                            Row(Modifier.padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                x?.tagBadge?.let { AsyncImage(it, contentDescription = null, modifier = Modifier.size(14.dp).padding(end = 1.dp)) }
                                Text(tag, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                }
                x?.badges?.takeIf { it.isNotEmpty() }?.let {
                    Spacer(Modifier.height(10.dp))
                    BadgeRow(it)
                }
                // Little numbers, tappable.
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat(c.friends().size.toString(), "Friends", card) { tab = 1 }
                    Stat(c.guilds.size.toString(), "Servers", card) { nav.push("servers") }
                    Stat(joinYear(me.id), "Joined", card) { tab = 0 }
                }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { editing = true },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).height(50.dp),
                    ) {
                        Icon(Icons2.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Edit Profile", fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                    }
                    SquareButton(Icons2.Emoji, "Set your status", card) { account = true }
                    SquareButton(Icons2.Copy, "Copy username", card) {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(me.username))
                        c.notice = "Username copied."
                    }
                }
            }

            // Pill switcher.
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(50)).background(card).padding(4.dp),
            ) {
                for ((i, label) in listOf("About", "Friends").withIndex()) {
                    val on = tab == i
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) scheme.primary else Color.Transparent)
                            .clickable { tab = i }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontWeight = FontWeight.Bold, color = if (on) scheme.onPrimary else scheme.onSurfaceVariant)
                    }
                }
            }

            if (tab == 0) {
                if (!c.activities[me.id].isNullOrEmpty()) {
                    ProfileCard(card) {
                        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp)) { ProfileActivities(c, me.id) }
                    }
                }
                ProfileCard(card, "About me", action = {
                    IconButton(onClick = { editing = true }) { Icon(Icons2.Edit, contentDescription = "Edit about me", modifier = Modifier.size(18.dp)) }
                }) {
                    Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp)) {
                        val bio = x?.bio
                        if (bio != null) MarkdownText(c, bio)
                        else Text("Say something about yourself.", color = scheme.onSurfaceVariant)
                        Spacer(Modifier.height(14.dp))
                        Text("Member since", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                        Text(memberSince(me.id) ?: "", modifier = Modifier.padding(top = 2.dp))
                    }
                }
                ProfileCard(card, "Connections", action = {
                    IconButton(onClick = { nav.push("connections") }) { Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Manage connections") }
                }) {
                    val list = x?.connections.orEmpty()
                    if (list.isEmpty()) {
                        Text(
                            "Show your GitHub, Spotify and more here.",
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().clickable { nav.push("connections") }.padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
                        )
                    } else {
                        ConnectionRows(list)
                    }
                }
            } else {
                val friends = c.friends().sortedBy { if ((c.presence[it.id] ?: "offline") == "offline") 1 else 0 }
                ProfileCard(card) {
                    if (friends.isEmpty()) Text("No friends yet.", color = scheme.onSurfaceVariant, modifier = Modifier.padding(18.dp))
                    for (f in friends) {
                        Row(
                            Modifier.fillMaxWidth().clickable { nav.profile = f.id to null }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarWithStatus(f.user, c.presence[f.id]?.takeIf { it != "offline" }, 42.dp)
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
            Spacer(Modifier.navigationBarsPadding().height(32.dp))
        }
    }
}

@Composable
internal fun GlassButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp)) }
}

@Composable
internal fun SquareButton(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(50.dp).clip(RoundedCornerShape(16.dp)).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun RowScope.Stat(value: String, label: String, color: Color, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(color).clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A connection's logo on its brand colour, or its first letter when there's no logo. */
@Composable
internal fun ConnectionTile(type: String, size: androidx.compose.ui.unit.Dp = 38.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 3)).background(connectionColor(type)),
        contentAlignment = Alignment.Center,
    ) {
        val logo = BrandIcons.forType(type)
        if (logo != null) Icon(logo, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.58f))
        else Text(connectionName(type).take(1), fontWeight = FontWeight.Black, color = Color.White)
    }
}
