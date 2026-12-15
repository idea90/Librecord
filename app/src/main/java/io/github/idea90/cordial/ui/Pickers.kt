@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.EmojiData
import io.github.idea90.cordial.data.GuildEmoji
import io.github.idea90.cordial.data.Sticker
import io.github.idea90.cordial.data.User
import kotlinx.coroutines.delay

/** One emoji the picker can give back. */
data class PickedEmoji(
    /** What goes in a message: the emoji itself, or <:name:id>. */
    val text: String,
    /** What a reaction uses: the emoji itself, or name:id. */
    val reactionKey: String,
    val name: String,
    val imageUrl: String? = null,
)

object EmojiIndex {
    val all: List<Pair<String, List<PickedEmoji>>> by lazy {
        EmojiData.categories.map { (cat, lines) ->
            cat to lines.lineSequence().filter { it.isNotBlank() }.map { line ->
                val e = line.substringBefore(' ')
                PickedEmoji(e, e, line.substringAfter(' '))
            }.toList()
        }
    }
    val byName: Map<String, PickedEmoji> by lazy { all.flatMap { it.second }.associateBy { it.name } }

    fun custom(e: GuildEmoji) = PickedEmoji(e.code, "${e.name}:${e.id}", e.name, Cdn.emoji(e.id, e.animated, 64))
}

private class Recents(context: Context) {
    private val sp = context.getSharedPreferences("picker", Context.MODE_PRIVATE)
    fun load(): List<String> = sp.getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() }
    fun add(text: String) {
        val list = (listOf(text) + load().filter { it != text }).take(32)
        sp.edit().putString("recent", list.joinToString("\n")).apply()
    }
}

/**
 * The emoji, GIF and sticker picker. In [reactOnly] mode only emoji show.
 * Custom emoji are the current server's, since others need Nitro.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerSheet(
    c: DiscordClient,
    guildId: String?,
    reactOnly: Boolean,
    onEmoji: (PickedEmoji) -> Unit,
    onGif: (String) -> Unit = {},
    onSticker: (Sticker) -> Unit = {},
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val recents = remember { Recents(context) }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().height(460.dp)) {
            if (!reactOnly) {
                PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                    listOf("Emoji", "GIFs", "Stickers").forEachIndexed { i, t ->
                        Tab(selected = tab == i, onClick = { tab = i; query = "" }, text = { Text(t) })
                    }
                }
            }
            TextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text(if (tab == 1) "Search Tenor" else "Search") },
                shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
            when (tab) {
                0 -> EmojiGrid(c, guildId, query, recents.load()) { e ->
                    recents.add(e.text)
                    onEmoji(e)
                }
                1 -> GifGrid(c, query, onGif)
                else -> StickerGrid(c, guildId, query, onSticker)
            }
        }
    }
}

@Composable
private fun EmojiGrid(c: DiscordClient, guildId: String?, query: String, recent: List<String>, onPick: (PickedEmoji) -> Unit) {
    val customs = c.guild(guildId)?.emojis.orEmpty().map { EmojiIndex.custom(it) }
    val q = query.trim().lowercase().removePrefix(":")
    val sections: List<Pair<String, List<PickedEmoji>>> = if (q.isNotEmpty()) {
        val hits = (customs + EmojiIndex.all.flatMap { it.second }).filter { q in it.name.lowercase() }
        listOf("Results" to hits.take(200))
    } else {
        val known = (customs + EmojiIndex.all.flatMap { it.second }).associateBy { it.text }
        val rec = recent.mapNotNull { known[it] }
        buildList {
            if (rec.isNotEmpty()) add("Recent" to rec)
            if (customs.isNotEmpty()) add((c.guild(guildId)?.name ?: "This server") to customs)
            addAll(EmojiIndex.all)
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(44.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        for ((si, section) in sections.withIndex()) {
            val (title, list) = section
            item(span = { GridItemSpan(maxLineSpan) }, key = "h$si") {
                Text(
                    title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
                )
            }
            items(list.distinctBy { it.text }, key = { "$si:" + it.text }) { e ->
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable { onPick(e) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (e.imageUrl != null) AsyncImage(model = e.imageUrl, contentDescription = e.name, modifier = Modifier.size(30.dp))
                    else Text(e.text, fontSize = 26.sp)
                }
            }
        }
        if (sections.all { it.second.isEmpty() }) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("No emoji match.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
        }
    }
}

private data class Gif(val url: String, val preview: String, val ratio: Float)

@Composable
private fun GifGrid(c: DiscordClient, query: String, onPick: (String) -> Unit) {
    var gifs by remember { mutableStateOf<List<Gif>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        delay(350)
        failed = false
        try {
            val a = c.api { it.gifs(query) }
            gifs = (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val w = o.optInt("width", 1).coerceAtLeast(1)
                val h = o.optInt("height", 1).coerceAtLeast(1)
                val preview = o.optString("gif_src").ifBlank { o.optString("preview") }
                Gif(o.optString("url"), preview, w.toFloat() / h)
            }.filter { it.url.isNotBlank() && it.preview.isNotBlank() }.distinctBy { it.url }
        } catch (e: Exception) {
            failed = true
        }
    }
    val list = gifs
    when {
        failed -> CenterNote("Couldn't load GIFs.")
        list == null -> CenterNote("Loading GIFs…", loading = true)
        list.isEmpty() -> CenterNote("No GIFs found.")
        else -> LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(2),
            contentPadding = PaddingValues(8.dp),
            verticalItemSpacing = 6.dp,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        ) {
            items(list, key = { it.url }) { g ->
                AsyncImage(
                    model = g.preview, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(g.ratio.coerceIn(0.5f, 2.5f)).clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onPick(g.url) },
                )
            }
        }
    }
}

@Composable
private fun StickerGrid(c: DiscordClient, guildId: String?, query: String, onPick: (Sticker) -> Unit) {
    val q = query.trim().lowercase()
    val stickers = c.guild(guildId)?.stickers.orEmpty().filter { it.drawable && (q.isEmpty() || q in it.name.lowercase()) }
    if (stickers.isEmpty()) {
        CenterNote(if (guildId == null) "Stickers come from servers. Open a server channel to use them." else "This server has no stickers you can send here.")
        return
    }
    LazyVerticalGrid(columns = GridCells.Adaptive(96.dp), contentPadding = PaddingValues(8.dp)) {
        items(stickers, key = { it.id }) { s ->
            Column(
                Modifier.padding(4.dp).clip(RoundedCornerShape(10.dp)).clickable { onPick(s) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AsyncImage(
                    model = "https://media.discordapp.net/stickers/${s.id}.${if (s.formatType == 4) "gif" else "png"}?size=160",
                    contentDescription = s.name, modifier = Modifier.size(80.dp),
                )
                Text(s.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A suggestion shown above the composer while typing @, # or :. */
sealed class Suggestion {
    abstract val label: String
    data class Person(val user: User, val name: String) : Suggestion() { override val label get() = name }
    data class Chan(val channel: Channel) : Suggestion() { override val label get() = channel.name }
    data class Emo(val emoji: PickedEmoji) : Suggestion() { override val label get() = emoji.name }
}

/** The word being typed at the end of [text] if it starts with @, # or :. */
fun activeToken(text: String): Pair<Char, String>? {
    val start = text.lastIndexOfAny(charArrayOf(' ', '\n')) + 1
    val word = text.substring(start)
    if (word.length < 1) return null
    val c = word[0]
    if (c != '@' && c != '#' && c != ':') return null
    val rest = word.substring(1)
    if (c == ':' && rest.length < 2) return null
    return c to rest
}

fun suggestionsFor(c: DiscordClient, channel: Channel?, text: String): List<Suggestion> {
    val (kind, q0) = activeToken(text) ?: return emptyList()
    val q = q0.lowercase()
    val gid = channel?.guildId
    return when (kind) {
        '@' -> {
            val seen = LinkedHashMap<String, Suggestion.Person>()
            val people = buildList {
                channel?.recipients?.let { addAll(it) }
                c.messagesOf(channel?.id ?: "").asReversed().forEach { add(it.author) }
                gid?.let { g -> c.memberLists[g]?.rows?.forEach { r -> if (r is io.github.idea90.cordial.data.MemberRow.Person) add(r.user) } }
            }
            for (u in people) {
                if (u.id in seen) continue
                val name = c.nameIn(gid, u)
                if (q.isEmpty() || name.lowercase().startsWith(q) || u.username.lowercase().startsWith(q)) seen[u.id] = Suggestion.Person(u, name)
                if (seen.size >= 8) break
            }
            seen.values.toList()
        }
        '#' -> {
            val g = c.guild(gid) ?: return emptyList()
            c.visibleChannels(g).filter { it.isChattable && !it.isDm && it.name.lowercase().contains(q) }.take(8).map { Suggestion.Chan(it) }
        }
        else -> {
            val customs = c.guild(gid)?.emojis.orEmpty().map { EmojiIndex.custom(it) }
            (customs + EmojiIndex.all.flatMap { it.second }).filter { it.name.lowercase().startsWith(q) }.take(8).map { Suggestion.Emo(it) }
        }
    }
}

/** Puts the picked suggestion in place of the word being typed. */
fun applySuggestion(text: String, s: Suggestion): String {
    val start = text.lastIndexOfAny(charArrayOf(' ', '\n')) + 1
    val insert = when (s) {
        is Suggestion.Person -> "@${s.user.username}"
        is Suggestion.Chan -> "<#${s.channel.id}>"
        is Suggestion.Emo -> s.emoji.text
    }
    return text.substring(0, start) + insert + " "
}

/** Turns @username of people we know into real mentions before sending. */
fun resolveMentions(c: DiscordClient, channel: Channel?, text: String): String {
    if ('@' !in text) return text
    val gid = channel?.guildId
    val known = HashMap<String, String>()
    channel?.recipients?.forEach { known[it.username.lowercase()] = it.id }
    c.messagesOf(channel?.id ?: "").forEach { known[it.author.username.lowercase()] = it.author.id }
    gid?.let { g -> c.memberLists[g]?.rows?.forEach { r -> if (r is io.github.idea90.cordial.data.MemberRow.Person) known[r.user.username.lowercase()] = r.user.id } }
    return Regex("""(?<![\w<])@([a-z0-9_.]{2,32})""", RegexOption.IGNORE_CASE).replace(text) { m ->
        val name = m.groupValues[1].lowercase()
        if (name == "everyone" || name == "here") m.value else known[name]?.let { "<@$it>" } ?: m.value
    }
}

@Composable
fun SuggestionBar(c: DiscordClient, items: List<Suggestion>, onPick: (Suggestion) -> Unit) {
    if (items.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        LazyColumn(Modifier.fillMaxWidth().height((items.size.coerceAtMost(4) * 48).dp)) {
            items(items) { s ->
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clickable { onPick(s) }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (s) {
                        is Suggestion.Person -> {
                            Avatar(s.user, 28.dp)
                            Text(s.name, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
                            Text(" @${s.user.username}", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        is Suggestion.Chan -> {
                            Icon(Icons2.Hash, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(s.channel.name, modifier = Modifier.padding(start = 12.dp))
                        }
                        is Suggestion.Emo -> {
                            Box(Modifier.size(28.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                                if (s.emoji.imageUrl != null) AsyncImage(model = s.emoji.imageUrl, contentDescription = null, modifier = Modifier.size(24.dp))
                                else Text(s.emoji.text, fontSize = 20.sp)
                            }
                            Text(":${s.emoji.name}:", modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        }
    }
}
