@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.ChannelType
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Folder
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.data.RailEntry
import io.github.idea90.cordial.net.Gateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ---------------------------------------------------------------- Shapes

/**
 * A circle with soft waves around its edge, like Material's cookie and clover shapes.
 *
 * Built from a few smooth curves, six per wave. It used to be 160 straight lines whose last
 * point repeated the first, and Android's drawing thread could spend 18 seconds of CPU turning
 * that outline into triangles for a clip or a shadow, freezing the app.
 */
class WavyShape(private val lobes: Int, private val amp: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = minOf(cx, cy) / (1f + amp)
        val n = lobes * 6
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) {
            val t = i.toFloat() / n * 2f * PI.toFloat()
            val rr = r * (1f + amp * cos(lobes * t))
            xs[i] = cx + rr * cos(t - PI.toFloat() / 2f)
            ys[i] = cy + rr * sin(t - PI.toFloat() / 2f)
        }
        // Catmull-Rom through the points, written as cubic curves.
        val path = Path()
        path.moveTo(xs[0], ys[0])
        for (i in 0 until n) {
            val p0 = (i - 1 + n) % n
            val p2 = (i + 1) % n
            val p3 = (i + 2) % n
            path.cubicTo(
                xs[i] + (xs[p2] - xs[p0]) / 6f, ys[i] + (ys[p2] - ys[p0]) / 6f,
                xs[p2] - (xs[p3] - xs[i]) / 6f, ys[p2] - (ys[p3] - ys[i]) / 6f,
                xs[p2], ys[p2],
            )
        }
        path.close()
        return Outline.Generic(path)
    }
}

object Shapes2 {
    val Cookie: Shape = WavyShape(9, 0.06f)
    val Clover: Shape = WavyShape(4, 0.11f)
    val Sunny: Shape = WavyShape(12, 0.035f)
    val Squircle: Shape = RoundedCornerShape(32)
    private val all = listOf(Cookie, Clover, Squircle, Sunny, CircleShape)
    /** The same shape for the same id every time. */
    fun forId(id: String): Shape = all[(id.hashCode() and 0x7fffffff) % all.size]
}

// ---------------------------------------------------------------- Server colours

/** Colours for one server, taken from the main colour of its icon. */
data class Tone(val card: Color, val container: Color, val on: Color) {
    val onMuted: Color get() = on.copy(alpha = 0.74f)
}

private val hues = mutableStateMapOf<String, Float>()

fun toneFor(hue: Float, dark: Boolean): Tone = if (dark) Tone(
    card = Color.hsl(hue, 0.55f, 0.37f),
    container = Color.hsl(hue, 0.55f, 0.26f),
    on = Color.hsl(hue, 0.9f, 0.95f),
) else Tone(
    card = Color.hsl(hue, 0.75f, 0.86f),
    container = Color.hsl(hue, 0.65f, 0.92f),
    on = Color.hsl(hue, 0.6f, 0.15f),
)

private fun fallbackHue(id: String): Float = ((id.hashCode() and 0x7fffffff) % 360).toFloat()

@Composable
fun rememberTone(c: DiscordClient, guildId: String?): Tone {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val context = LocalContext.current
    val g = c.guild(guildId)
    val url = g?.let { Cdn.guildIcon(it, 64, still = true) }
    if (g != null && url != null && hues[g.id] == null) {
        LaunchedEffect(g.id, url) {
            val hue = withContext(Dispatchers.IO) {
                runCatching {
                    val req = ImageRequest.Builder(context).data(url).size(48).allowHardware(false).build()
                    val d = (context.imageLoader.execute(req) as? SuccessResult)?.drawable ?: return@runCatching null
                    (d as? BitmapDrawable)?.bitmap?.let { dominantHue(it) }
                }.getOrNull()
            }
            hues[g.id] = hue ?: fallbackHue(g.id)
        }
    }
    val base = toneFor(guildId?.let { hues[it] ?: if (url == null) fallbackHue(it) else null } ?: 218f, dark)
    val card by animateColorAsState(base.card, label = "card")
    val container by animateColorAsState(base.container, label = "container")
    return Tone(card, container, base.on)
}

private fun dominantHue(b: Bitmap): Float? {
    val w = b.width
    val h = b.height
    val px = IntArray(w * h)
    b.getPixels(px, 0, w, 0, 0, w, h)
    val weight = FloatArray(24)
    val sum = FloatArray(24)
    val hsv = FloatArray(3)
    for (p in px) {
        if (android.graphics.Color.alpha(p) < 128) continue
        android.graphics.Color.colorToHSV(p, hsv)
        if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue
        val wt = hsv[1] * hsv[2]
        val i = (hsv[0] / 15f).toInt().coerceIn(0, 23)
        weight[i] += wt
        sum[i] += hsv[0] * wt
    }
    val best = weight.indices.maxByOrNull { weight[it] } ?: return null
    if (weight[best] < px.size * 0.03f) return null
    return sum[best] / weight[best]
}

// ---------------------------------------------------------------- Helpers

/** The servers shown as cards: pinned ones first, then the ones you opened lately. */
fun cardServers(c: DiscordClient, max: Int = 5): List<Guild> {
    val out = LinkedHashMap<String, Guild>()
    for (id in c.prefs.pinnedServers) { if (out.size >= max) break; c.guild(id)?.let { out[id] = it } }
    for (id in c.prefs.recentServers) { if (out.size >= max) break; c.guild(id)?.let { out.putIfAbsent(id, it) } }
    if (out.size < max) {
        val rest = c.railEntries().flatMap { e -> when (e) { is RailEntry.Single -> listOf(e.guild); is RailEntry.Group -> e.guilds } }
        // Score each server once: sorting with a selector would redo the unread check (a permission
        // check of every channel) on every comparison, which froze the app with many servers.
        val scored = rest.filter { it.id !in out }.map { g -> g to c.guildMentions(g) * 2 }
            .let { list -> if (list.size > 40) list else list.map { (g, s) -> g to s + if (c.guildUnread(g)) 1 else 0 } }
        for (g in scored.sortedByDescending { it.second }.map { it.first }) {
            if (out.size >= max) break
            out.putIfAbsent(g.id, g)
        }
    }
    return out.values.toList()
}

private val textTypes = setOf(ChannelType.TEXT, ChannelType.ANNOUNCEMENT, ChannelType.FORUM)

/** The three channels worth showing on a card: mentions, then unread, then the last one you read. */
private fun topChannels(c: DiscordClient, g: Guild, last: String?): List<Channel> =
    c.visibleChannels(g).filter { it.type in textTypes && !(c.prefs.hideNsfw && it.nsfw) }
        .sortedWith(
            compareByDescending<Channel> { c.mentions(it) }
                .thenByDescending { c.isUnread(it) && !c.isChannelMuted(it) }
                .thenByDescending { it.id == last }
                .thenBy { it.position },
        ).take(3)

fun pinToggle(c: DiscordClient, g: Guild) {
    val on = c.prefs.togglePinnedServer(g.id)
    c.notice = when {
        !on -> "Unpinned ${g.name}."
        c.prefs.pinnedServers.size > 5 -> "Pinned ${g.name}. Only the first 5 pinned servers show as cards."
        else -> "Pinned ${g.name} as a card."
    }
}

private fun greeting(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }
}

@Composable
private fun RoundIconButton(onClick: () -> Unit, container: Color, content: Color, desc: String?, size: Dp = 48.dp, icon: @Composable () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(container).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides content) { icon() }
    }
}

// ---------------------------------------------------------------- Home

/** The home screen, in the sign-in pages' style: a blue header with shapes, your servers, friends and messages. */
@Composable
fun HubHome(c: DiscordClient) {
    val nav = LocalNav.current
    var accountSheet by remember { mutableStateOf(false) }
    var channelMenu by remember { mutableStateOf<Channel?>(null) }
    var newChat by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        Box(Modifier.fillMaxSize()) {
            if (!c.ready) {
                CenterNote("Loading your servers…", loading = true)
            } else {
                val dms by remember(c) { derivedStateOf { c.sortedDms() } }
                val pinned = c.prefs.pinnedChats
                val ordered = dms.filter { it.id in pinned }.sortedBy { pinned.indexOf(it.id) } + dms.filter { it.id !in pinned }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 112.dp + with(androidx.compose.ui.platform.LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }),
                ) {
                    item(key = "header") { HubHeader(c, nav, onAccount = { accountSheet = true }) }
                    item(key = "cardsTitle") { HubSection("Your servers", action = "All") { nav.push("servers") } }
                    item(key = "cards") { ServerCards(c, nav) }
                    item(key = "friends") { FriendsCard(c, nav) }
                    item(key = "msgTitle") {
                        val unread = dms.count { c.isUnread(it) && !c.isChannelMuted(it) }
                        HubSection("Messages", note = if (unread > 0) "$unread unread" else null)
                    }
                    if (ordered.isEmpty()) item(key = "noDms") {
                        Text("No messages yet.", color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
                    }
                    itemsIndexed(ordered, key = { _, ch -> "dm" + ch.id }) { i, ch ->
                        val first = i == 0
                        val last = i == ordered.lastIndex
                        val shape = RoundedCornerShape(
                            topStart = if (first) 28.dp else 8.dp, topEnd = if (first) 28.dp else 8.dp,
                            bottomStart = if (last) 28.dp else 8.dp, bottomEnd = if (last) 28.dp else 8.dp,
                        )
                        Box(
                            Modifier.padding(horizontal = 16.dp).padding(bottom = 3.dp)
                                .clip(shape).background(scheme.surfaceContainer),
                        ) {
                            DmRow(c, ch, onClick = { nav.openChannel(ch.id) }, onLongClick = { channelMenu = ch })
                        }
                    }
                }
            }
            // The floating dock: search and a new message button.
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FloatingSurface(
                    Modifier.weight(1f).height(60.dp),
                    shape = CircleShape,
                    onClick = { nav.push("jump") },
                ) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = scheme.primary)
                        Text(
                            "Search or jump to…",
                            color = scheme.onSurfaceVariant,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier.size(60.dp)
                        .shadow(8.dp, CircleShape, clip = false)
                        .clip(Shapes2.Cookie)
                        .background(scheme.primary)
                        .clickable { newChat = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons2.Edit, contentDescription = "New message", tint = scheme.onPrimary) }
            }
        }
    }
    channelMenu?.let { ch -> ChannelMenuSheet(c, ch) { channelMenu = null } }
    if (accountSheet) AccountSheet(c) { accountSheet = false }
    if (newChat) PickFriendsSheet(c) { newChat = false }
}

/** The deep blue header: logo, inbox and you, a big greeting and four shortcuts. */
@Composable
private fun HubHeader(c: DiscordClient, nav: Nav, onAccount: () -> Unit) {
    val me = c.me
    val mentions by remember(c) { derivedStateOf { c.dms.sumOf { c.mentions(it) } + c.guilds.sumOf { c.guildMentions(it) } } }
    val unreadChats by remember(c) { derivedStateOf { c.dms.count { c.isUnread(it) && !c.isChannelMuted(it) } } }
    val online = c.friends().count { c.presence[it.user.id].let { s -> s != null && s != "offline" && s != "invisible" } }
    val requests = c.relationships.count { it.type == 3 }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp)).background(Hdr)) {
        Blob(Shapes2.Cookie, 230.dp, Color(0xFF1D3A70), 0.9f, Modifier.align(Alignment.TopEnd).offset(x = 80.dp, y = (-50).dp))
        Blob(Shapes2.Clover, 160.dp, Color(0xFF22457F), 0.7f, Modifier.align(Alignment.BottomStart).offset(x = (-60).dp, y = 50.dp))
        Blob(Shapes2.Sunny, 64.dp, Color(0xFF2A4F93), 0.9f, Modifier.align(Alignment.CenterEnd).offset(x = (-22).dp, y = (-6).dp))
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(bottom = 24.dp)) {
            if (c.state != Gateway.State.CONNECTED) ConnectionBar(c.state)
            Column(Modifier.padding(start = 24.dp, end = 20.dp, top = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    DuetLogo(44.dp)
                    Text(
                        "Librecord", color = HOn, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp,
                        modifier = Modifier.padding(start = 10.dp).weight(1f),
                    )
                    Box {
                        RoundIconButton({ nav.push("mentions") }, HOn.copy(alpha = 0.12f), HOn, "Inbox") {
                            Icon(Icons2.Bell, contentDescription = "Inbox")
                        }
                        CountBadge(mentions, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(HOn.copy(alpha = 0.12f)).clickable(onClick = onAccount),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (me != null) Avatar(me, 42.dp) else Icon(Icons2.Person, contentDescription = "You", tint = HOn)
                    }
                }
                Text(greeting() + ",", color = HMu, fontSize = 16.sp, modifier = Modifier.padding(top = 30.dp))
                Text(
                    me?.displayName ?: "there",
                    color = HOn, fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        mentions > 0 && unreadChats > 0 -> "${plural(mentions, "mention")} and ${plural(unreadChats, "unread chat")} are waiting."
                        mentions > 0 -> "${plural(mentions, "mention")} waiting for you."
                        unreadChats > 0 -> "${plural(unreadChats, "unread chat")} waiting for you."
                        requests > 0 -> "${plural(requests, "friend request")} waiting for you."
                        else -> "You're all caught up."
                    },
                    color = HMu, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HubTile("Mentions", mentions.takeIf { it > 0 }?.toString(), Shapes2.Sunny, Color(0xFF6A2A40), Icons2.At, Modifier.weight(1f)) { nav.push("mentions") }
                HubTile("Friends", if (requests > 0) "+$requests" else online.toString(), Shapes2.Clover, Color(0xFF1F5A53), Icons2.People, Modifier.weight(1f)) { nav.push("friends") }
                HubTile("Servers", c.guilds.size.toString(), Shapes2.Cookie, Color(0xFF2A4F93), Icons2.Grid, Modifier.weight(1f)) { nav.push("servers") }
                HubTile("Saved", c.prefs.saved.size.takeIf { it > 0 }?.toString(), Shapes2.Squircle, Color(0xFF6B4F1D), Icons2.Bookmark, Modifier.weight(1f)) { nav.push("saved") }
            }
        }
    }
}

private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

/** A shortcut in the header: a coloured shape, a count and a name. */
@Composable
private fun HubTile(label: String, count: String?, shape: Shape, color: Color, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(HOn.copy(alpha = 0.08f)).clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            ShapeBadge(shape, color, icon, 44.dp, 20.dp)
            if (count != null) Text(
                count,
                color = Hdr, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-4).dp)
                    .defaultMinSize(minWidth = 20.dp).clip(CircleShape).background(HOn).padding(horizontal = 5.dp, vertical = 1.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        Text(label, color = HOn, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
    }
}

/** A section title in the sign-in pages' bold style, with an optional note or button. */
@Composable
private fun HubSection(title: String, note: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 26.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
        if (note != null) Text(note, color = scheme.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
        if (action != null && onAction != null) {
            Text(
                action,
                color = scheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(scheme.surfaceContainerHigh).clickable(onClick = onAction)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/** Your top servers as a row of big cards, ending with a card for every server. */
@Composable
private fun ServerCards(c: DiscordClient, nav: Nav) {
    val servers by remember(c) { derivedStateOf { cardServers(c) } }
    val count = servers.size + 1
    val pager = rememberPagerState(pageCount = { count })
    Column(Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pager,
            pageSize = PageSize.Fixed(292.dp),
            pageSpacing = 12.dp,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.fillMaxWidth().height(236.dp),
        ) { page ->
            if (page < servers.size) ServerCard(c, nav, servers[page]) else AllServersCard(c, nav)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
            repeat(count) { i ->
                val on = i == pager.currentPage
                Box(
                    Modifier.padding(horizontal = 3.dp).height(6.dp).width(if (on) 20.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
    }
}

@Composable
private fun ServerCard(c: DiscordClient, nav: Nav, g: Guild) {
    val tone = rememberTone(c, g.id)
    val mentions = c.guildMentions(g)
    val online = c.onlineCount(g.id)
    val sub = listOfNotNull(
        online?.takeIf { it > 0 }?.let { "%,d online".format(it) } ?: g.memberCount.takeIf { it > 0 }?.let { "%,d members".format(it) },
        mentions.takeIf { it > 0 }?.let { if (it == 1) "1 mention" else "$it mentions" },
    ).joinToString(" · ")
    val pinned = g.id in c.prefs.pinnedServers
    val shape = Shapes2.forId(g.id)
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(36.dp)).background(tone.card)
            .combinedClickable(onClick = { nav.push("server/${g.id}") }, onLongClick = { pinToggle(c, g) }),
    ) {
        // The same soft shapes as the sign-in header, in the server's own colour.
        Blob(shape, 170.dp, tone.container, 0.55f, Modifier.align(Alignment.TopEnd).offset(x = 60.dp, y = (-56).dp))
        Blob(Shapes2.Sunny, 56.dp, tone.on, 0.06f, Modifier.align(Alignment.BottomEnd).offset(x = (-14).dp, y = (-12).dp))
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconOrInitials(Cdn.guildIcon(g), g.name, 52.dp, shape)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(g.name, color = tone.on, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sub.isNotEmpty()) Text(sub, color = tone.onMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                if (pinned) Icon(Icons2.Pin, contentDescription = "Pinned", tint = tone.onMuted, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(12.dp))
            val chans = topChannels(c, g, nav.lastChannel[g.id])
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (ch in chans) {
                    val m = c.mentions(ch)
                    val unread = c.isUnread(ch) && !c.isChannelMuted(ch)
                    Row(
                        Modifier.fillMaxWidth().clip(CircleShape).background(tone.on.copy(alpha = 0.09f))
                            .clickable { nav.openChannel(ch.id) }.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("#", color = tone.onMuted, fontWeight = FontWeight.Bold)
                        Text(
                            ch.name, color = if (unread || m > 0) tone.on else tone.onMuted,
                            fontWeight = if (unread || m > 0) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 6.dp),
                        )
                        when {
                            m > 0 -> CountBadge(m)
                            unread -> Box(Modifier.size(8.dp).clip(CircleShape).background(tone.on))
                        }
                    }
                }
            }
            val voice = g.channels.filter { it.type == ChannelType.VOICE || it.type == ChannelType.STAGE }
                .map { it to c.voiceIn(it.id).size }.filter { it.second > 0 }.maxByOrNull { it.second }
            if (voice != null) {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons2.Mic, contentDescription = null, tint = tone.onMuted, modifier = Modifier.size(16.dp))
                    Text(
                        "${voice.first.name} · ${voice.second} talking",
                        color = tone.onMuted, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AllServersCard(c: DiscordClient, nav: Nav) {
    val withNew by remember(c) { derivedStateOf { c.guilds.count { c.guildMentions(it) > 0 || c.guildUnread(it) } } }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(36.dp)).background(Hdr).clickable { nav.push("servers") }) {
        Blob(Shapes2.Cookie, 170.dp, Color(0xFF1D3A70), 0.9f, Modifier.align(Alignment.TopEnd).offset(x = 60.dp, y = (-56).dp))
        Blob(Shapes2.Clover, 110.dp, Color(0xFF22457F), 0.7f, Modifier.align(Alignment.BottomStart).offset(x = (-40).dp, y = 40.dp))
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(Shapes2.Squircle, Color(0xFF2A4F93), Icons2.Grid, 52.dp, 24.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("All servers", color = HOn, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "${c.guilds.size} servers" + if (withNew > 0) " · $withNew with news" else "",
                        color = HMu, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            val icons = c.guilds.take(8)
            for (row in icons.chunked(4)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (g in row) IconOrInitials(Cdn.guildIcon(g, 64), g.name, 40.dp, Shapes2.forId(g.id))
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Search, folders and every server →", color = HOn, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** Friends who are online, in a rounded card like the sign-in pages' tiles. */
@Composable
private fun FriendsCard(c: DiscordClient, nav: Nav) {
    val scheme = MaterialTheme.colorScheme
    val online = c.friends().filter { c.presence[it.user.id].let { s -> s != null && s != "offline" && s != "invisible" } }
    val requests = c.relationships.count { it.type == 3 }
    Column(Modifier.fillMaxWidth()) {
    HubSection(
        "Friends",
        note = listOfNotNull(
            "${online.size} online",
            requests.takeIf { it > 0 }?.let { if (it == 1) "1 request" else "$it requests" },
        ).joinToString(" · "),
        action = "See all",
    ) { nav.push("friends") }
    Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(scheme.surfaceContainer)) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "all") {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(60.dp).clickable { nav.push("friends") }) {
                    Box(Modifier.size(54.dp).clip(Shapes2.Clover).background(Color(0xFF1F5A53)), contentAlignment = Alignment.Center) {
                        Icon(Icons2.People, contentDescription = null, tint = HOn)
                    }
                    Text(if (requests > 0) "Requests" else "All", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (online.isEmpty()) item(key = "none") {
                Text(
                    "No friends online right now.",
                    color = scheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp),
                )
            }
            items(online, key = { it.user.id }) { r ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(60.dp).combinedClickable(
                        onClick = { c.openDm(r.user.id) { nav.openChannel(it) } },
                        onLongClick = { nav.openProfile(r.user.id, null) },
                    ),
                ) {
                    Box {
                        IconOrInitials(Cdn.avatar(r.user, 128), r.user.displayName, 54.dp, Shapes2.forId(r.user.id))
                        Box(
                            Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape)
                                .background(scheme.surfaceContainer).padding(3.dp).clip(CircleShape)
                                .background(statusColor(c.presence[r.user.id])),
                        )
                    }
                    Text(
                        r.nickname ?: r.user.displayName, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
    }
}

// ---------------------------------------------------------------- One server

/** A server's channels, opened from its card or from All servers. */
@Composable
fun ServerScreen(c: DiscordClient, guildId: String) {
    val nav = LocalNav.current
    val g = c.guild(guildId)
    var guildMenu by remember { mutableStateOf(false) }
    var channelMenu by remember { mutableStateOf<Channel?>(null) }
    LaunchedEffect(guildId) { nav.place = guildId; nav.lastGuild = guildId; c.prefs.touchServer(guildId) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        if (g == null) {
            Column(Modifier.statusBarsPadding()) {
                BackBar("Server", onBack = { nav.back() })
                CenterNote("You're not in this server any more.")
            }
            return@Surface
        }
        Box(Modifier.fillMaxSize()) {
            val top = with(androidx.compose.ui.platform.LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() } + 56.dp
            ChannelList(
                c, g, nav, top = top,
                bottom = 24.dp + with(androidx.compose.ui.platform.LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() },
                onGuildMenu = { guildMenu = true }, onMenu = { channelMenu = it },
            )
            Row(Modifier.statusBarsPadding().padding(8.dp)) {
                IconButton(
                    onClick = { nav.back() },
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.28f), contentColor = Color.White),
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            }
        }
    }
    if (guildMenu) GuildMenuSheet(c, guildId) { guildMenu = false }
    channelMenu?.let { ch -> ChannelMenuSheet(c, ch) { channelMenu = null } }
}

// ---------------------------------------------------------------- All servers

/** Every server: search, filters, pinned cards, folders and the rest from A to Z. */
@Composable
fun AllServersScreen(c: DiscordClient) {
    val nav = LocalNav.current
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    var guildMenu by remember { mutableStateOf<String?>(null) }
    var joinDialog by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    if (joinDialog) JoinServerDialog(onClose = { joinDialog = false }) { code -> joinDialog = false; nav.invite = code }

    val entries = c.railEntries()
    val all = c.guilds
    val q = query.trim().lowercase()
    val match: (Guild) -> Boolean = { q.isEmpty() || it.name.lowercase().contains(q) }
    val hasNew: (Guild) -> Boolean = { c.guildUnread(it) || c.guildMentions(it) > 0 }
    val pinnedIds = c.prefs.pinnedServers
    val pinned = pinnedIds.mapNotNull { c.guild(it) }.filter(match)
    val folders = entries.filterIsInstance<RailEntry.Group>()
    val inFolder = folders.flatMap { f -> f.guilds.map { it.id } }.toSet()
    val rest = all.filter { it.id !in pinnedIds && match(it) && (filter != "unread" || hasNew(it)) }
        .let { list -> if (q.isEmpty() && filter == "all") list.filter { it.id !in inFolder } else list }
        .sortedBy { it.name.lowercase() }

    Surface(Modifier.fillMaxSize(), color = scheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Text("All servers", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 4.dp).weight(1f))
                androidx.compose.material3.FilledTonalButton(onClick = { joinDialog = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Join", modifier = Modifier.padding(start = 6.dp))
                }
            }
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp))
                    .background(scheme.surfaceContainerHigh).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = scheme.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(start = 12.dp)) {
                    if (query.isEmpty()) Text("Search ${all.size} servers", color = scheme.onSurfaceVariant)
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = TextStyle(color = scheme.onSurface, fontSize = 16.sp),
                        cursorBrush = SolidColor(scheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val chips = listOf(
                    "all" to "All ${all.size}",
                    "unread" to "Unread ${all.count(hasNew)}",
                    "pinned" to "Pinned ${pinnedIds.count { c.guild(it) != null }}",
                    "folders" to "Folders ${folders.size}",
                )
                for ((key, label) in chips) {
                    FilterChip(selected = filter == key, onClick = { filter = if (filter == key && key != "all") "all" else key }, label = { Text(label) }, shape = RoundedCornerShape(16.dp))
                }
            }
            LazyVerticalGrid(
                GridCells.Fixed(4),
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp + with(androidx.compose.ui.platform.LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val showPinned = filter == "all" || filter == "pinned" || (filter == "unread" && pinned.any(hasNew))
                val pinnedShown = if (filter == "unread") pinned.filter(hasNew) else pinned
                if (showPinned && filter != "folders") {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "hp") { SectionHead("Pinned as cards", "Long press to pin") }
                    if (pinnedShown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "np") {
                        Text("Long press any server to pin it as a card on your home screen.", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                    }
                    items(pinnedShown, key = { "p" + it.id }) { g -> ServerTile(c, g, pinned = true, onClick = { nav.push("server/${g.id}") }, onLong = { pinToggle(c, g) }) }
                }
                val showFolders = (filter == "all" && q.isEmpty()) || filter == "folders"
                if (showFolders && folders.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "hf") { SectionHead("Folders", null) }
                    for (f in folders) {
                        val fs = f.guilds.filter(match)
                        if (fs.isEmpty()) continue
                        item(key = "f" + f.folder.id) {
                            FolderTile(f.folder, fs, open[f.folder.id] == true, c) { open[f.folder.id] = open[f.folder.id] != true }
                        }
                        if (open[f.folder.id] == true) {
                            items(fs, key = { "f" + f.folder.id + it.id }) { g ->
                                ServerTile(c, g, pinned = g.id in pinnedIds, onClick = { nav.push("server/${g.id}") }, onLong = { pinToggle(c, g) })
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "fe" + f.folder.id) { Spacer(Modifier.height(4.dp)) }
                        }
                    }
                }
                if (filter != "pinned" && filter != "folders") {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "he") { SectionHead(if (q.isEmpty() && filter == "all") "Everything else" else "Servers", null) }
                    if (rest.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "ne") {
                        Text("No servers match.", color = scheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                    }
                    items(rest, key = { "e" + it.id }) { g -> ServerTile(c, g, pinned = false, onClick = { nav.push("server/${g.id}") }, onLong = { pinToggle(c, g) }) }
                }
            }
        }
    }
    guildMenu?.let { id -> GuildMenuSheet(c, id) { guildMenu = null } }
}

@Composable
private fun SectionHead(title: String, note: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (note != null) Text(note, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ServerTile(c: DiscordClient, g: Guild, pinned: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val mentions = c.guildMentions(g)
    val unread = c.guildUnread(g)
    val muted = c.isGuildMuted(g.id)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(vertical = 8.dp).alpha(if (muted) 0.55f else 1f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            val tone = rememberTone(c, g.id)
            Box(Modifier.size(60.dp).clip(Shapes2.forId(g.id)).background(tone.card), contentAlignment = Alignment.Center) {
                IconOrInitials(Cdn.guildIcon(g, 128), g.name, 60.dp, Shapes2.forId(g.id))
            }
            when {
                mentions > 0 -> CountBadge(mentions, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp))
                unread && !muted -> Box(
                    Modifier.align(Alignment.TopEnd).size(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface)
                        .padding(3.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                )
            }
            if (pinned) Box(
                Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons2.Pin, contentDescription = "Pinned", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp)) }
        }
        Text(
            g.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
private fun FolderTile(f: Folder, guilds: List<Guild>, opened: Boolean, c: DiscordClient, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tint = f.color?.let { Color(0xFF000000 or (it.toLong() and 0xFFFFFF)).copy(alpha = 0.35f) } ?: scheme.secondaryContainer
    val news = guilds.sumOf { c.guildMentions(it) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Box(
                Modifier.size(60.dp).clip(RoundedCornerShape(20.dp)).background(if (opened) scheme.primaryContainer else tint).padding(7.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (row in guilds.take(4).chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (g in row) IconOrInitials(Cdn.guildIcon(g, 64), g.name, 21.dp, RoundedCornerShape(7.dp))
                    }
                }
            }
            CountBadge(news, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp))
        }
        Text(
            f.name.takeIf { it.isNotBlank() } ?: "Folder", style = MaterialTheme.typography.labelMedium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

// ---------------------------------------------------------------- Jump

/** Search or jump: type to find a chat, server or channel. */
@Composable
fun JumpScreen(c: DiscordClient) {
    val nav = LocalNav.current
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val scheme = MaterialTheme.colorScheme
    val q = query.trim().lowercase()
    val dms = c.sortedDms().filter { q.isEmpty() || it.title.lowercase().contains(q) }.take(if (q.isEmpty()) 6 else 8)
    val servers = if (q.isEmpty()) emptyList() else c.guilds.filter { it.name.lowercase().contains(q) }.take(6)
    val channels = if (q.isEmpty()) emptyList() else c.guilds.flatMap { g ->
        c.visibleChannels(g).filter { it.type in textTypes && it.name.lowercase().contains(q) }.map { it to g }
    }.sortedByDescending { (ch, _) -> if (ch.name.lowercase() == q) 2 else if (ch.name.lowercase().startsWith(q)) 1 else 0 }.take(12)

    Surface(Modifier.fillMaxSize(), color = scheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(
                Modifier.padding(12.dp).fillMaxWidth().height(60.dp).clip(RoundedCornerShape(30.dp))
                    .background(scheme.surfaceContainerHigh).padding(start = 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search or jump to…", color = scheme.onSurfaceVariant)
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = TextStyle(color = scheme.onSurface, fontSize = 17.sp),
                        cursorBrush = SolidColor(scheme.primary),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (dms.isNotEmpty()) {
                    item { JumpHead(if (q.isEmpty()) "Recent chats" else "Chats") }
                    items(dms, key = { "d" + it.id }) { ch ->
                        JumpRow(onClick = { nav.back(); nav.openChannel(ch.id) }) {
                            val single = ch.recipients.singleOrNull()
                            if (ch.type == ChannelType.DM && single != null) AvatarWithStatus(single, c.presence[single.id]?.takeIf { it != "offline" }, 40.dp)
                            else IconOrInitials(Cdn.groupIcon(ch), ch.title, 40.dp, LocalLook.current.avatarShape)
                            Text(ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp))
                        }
                    }
                }
                if (servers.isNotEmpty()) {
                    item { JumpHead("Servers") }
                    items(servers, key = { "s" + it.id }) { g ->
                        JumpRow(onClick = { nav.back(); nav.push("server/${g.id}") }) {
                            IconOrInitials(Cdn.guildIcon(g), g.name, 40.dp, Shapes2.forId(g.id))
                            Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp))
                        }
                    }
                }
                if (channels.isNotEmpty()) {
                    item { JumpHead("Channels") }
                    items(channels, key = { "c" + it.first.id }) { (ch, g) ->
                        JumpRow(onClick = { nav.back(); nav.openChannel(ch.id) }) {
                            Box(Modifier.size(40.dp).clip(Shapes2.Clover).background(scheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                Text("#", fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.padding(start = 14.dp)) {
                                Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(g.name, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (q.isNotEmpty()) {
                    item {
                        JumpRow(onClick = { nav.back(); nav.push("search/@me") }) {
                            Box(Modifier.size(40.dp).clip(CircleShape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Search, contentDescription = null, tint = scheme.onPrimaryContainer)
                            }
                            Text("Search your messages", modifier = Modifier.padding(start = 14.dp))
                        }
                    }
                    if (dms.isEmpty() && servers.isEmpty() && channels.isEmpty()) item {
                        Text("Nothing called \"$query\".", color = scheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun JumpHead(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 24.dp, top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun JumpRow(onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

// ---------------------------------------------------------------- Chat header

/** The open server's colours, for your own bubbles and the send button. */
val LocalChatTone = androidx.compose.runtime.staticCompositionLocalOf<Tone?> { null }

/** A big header in the server's colour, with the channel's name and tabs. */
@Composable
fun ChannelHeader(c: DiscordClient, ch: Channel, title: String, onBack: () -> Unit, onMenu: () -> Unit, modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    val tone = rememberTone(c, ch.guildId)
    val g = c.guild(ch.guildId)
    val typing = WindowInsets.isImeVisible
    val sub = when {
        ch.isThread -> ch.parentId?.let { c.channel(it)?.name }?.let { "Thread in #$it" }
        else -> listOfNotNull(g?.name, ch.guildId?.let { c.onlineCount(it) }?.takeIf { it > 0 }?.let { "%,d online".format(it) }).joinToString(" · ")
    }
    // One compact row (back, channel, actions) and a row of small tabs, so the chat keeps the room.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides tone.on) {
        Column(
            modifier.clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                .background(tone.container)
                .statusBarsPadding()
                .padding(bottom = if (typing) 4.dp else 10.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable(enabled = g != null) { nav.serverInfo = g?.id }
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(36.dp).clip(Shapes2.Clover).background(tone.card), contentAlignment = Alignment.Center) {
                        if (ch.isThread) Icon(Icons2.Thread, contentDescription = null, modifier = Modifier.size(18.dp))
                        else Text("#", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp)
                        if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.labelMedium, color = tone.onMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = { nav.push("search/" + (ch.guildId ?: "@me")) }) { Icon(Icons.Filled.Search, contentDescription = "Search") }
                IconButton(onClick = { nav.push("members/${ch.id}") }) { Icon(Icons2.People, contentDescription = "Members") }
                IconButton(onClick = onMenu) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
            }
            // While typing, the keyboard takes the room, so the tabs step aside.
            if (!typing) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HeaderTab("Chat", true, tone) {}
                    if (!ch.isThread) {
                        val threads = c.threadsOf(ch).count { !it.archived }
                        HeaderTab(if (threads > 0) "Threads $threads" else "Threads", false, tone) { nav.push("threads/${ch.id}") }
                    }
                    HeaderTab("Pinned", false, tone) { nav.push("pins/${ch.id}") }
                    HeaderTab("Media", false, tone) { nav.push("media/${ch.id}") }
                }
            }
            if (c.state != Gateway.State.CONNECTED) {
                Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp).clip(RoundedCornerShape(12.dp))) { ConnectionBar(c.state) }
            }
        }
    }
}

@Composable
private fun HeaderTab(label: String, selected: Boolean, tone: Tone, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) tone.card else tone.on.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = tone.on)
    }
}
