@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateListOf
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
    // Ranked once per opening, so the grid doesn't reshuffle under your finger.
    val mostUsed = remember { EmojiUsage.top(context, 32) }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().height(520.dp)) {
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
                0 -> EmojiGrid(c, guildId, query, mostUsed) { e ->
                    // Emoji put in a message are counted when it's sent.
                    if (reactOnly) EmojiUsage.record(context, e.text)
                    onEmoji(e)
                }
                1 -> GifGrid(c, query, onGif)
                else -> StickerGrid(c, guildId, query, onSticker)
            }
        }
    }
}

@Composable
private fun EmojiGrid(c: DiscordClient, guildId: String?, query: String, mostUsed: List<String>, onPick: (PickedEmoji) -> Unit) {
    val customs = c.guild(guildId)?.emojis.orEmpty().map { EmojiIndex.custom(it) }
    val q = query.trim().lowercase().removePrefix(":")
    val sections: List<Pair<String, List<PickedEmoji>>> = if (q.isNotEmpty()) {
        val hits = (customs + EmojiIndex.all.flatMap { it.second }).filter { q in it.name.lowercase() }
        listOf("Results" to hits.take(200))
    } else {
        val known = (customs + EmojiIndex.all.flatMap { it.second }).associateBy { it.text }
        // Server emoji from other servers need Nitro, so only ones usable here show.
        val top = mostUsed.mapNotNull { known[it] }.take(24)
        buildList {
            if (top.isNotEmpty()) add("Most used" to top)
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

/** Used when Discord's topic list can't be loaded. */
private val FallbackGifTopics = listOf(
    "lol", "happy", "sad", "love", "angry", "wow", "yes", "no", "thank you", "dance", "hug", "confused", "facepalm", "excited", "tired",
)

/**
 * GIFs: your saved ones (sorted into your own topics), Trending, and Discord's topics, or a search.
 * Tap the star on any GIF to save it; hold a GIF to choose its topics.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GifGrid(c: DiscordClient, query: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    remember { SavedGifs.load(context) }
    var mode by remember { mutableStateOf(if (SavedGifs.gifs.isNotEmpty()) "saved" else "trending") }
    var topic by remember { mutableStateOf<String?>(null) }
    var categories by remember { mutableStateOf<List<String>>(emptyList()) }
    var editGif by remember { mutableStateOf<Gif?>(null) }
    var topicMenu by remember { mutableStateOf<String?>(null) }
    var newTopic by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        categories = runCatching {
            val a = c.api { it.gifCategories() }.optJSONArray("categories")
            (0 until (a?.length() ?: 0)).mapNotNull { i -> a?.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() } }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: FallbackGifTopics
    }
    // A topic that was renamed or deleted stops filtering.
    val activeTopic = topic?.takeIf { it in SavedGifs.topics }

    val searching = query.isNotBlank()
    Column(Modifier.fillMaxWidth()) {
        if (!searching) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "saved") {
                    GifChip("Saved" + if (SavedGifs.gifs.isNotEmpty()) " ${SavedGifs.gifs.size}" else "", mode == "saved", Icons2.Star) { mode = "saved" }
                }
                item(key = "trending") { GifChip("Trending", mode == "trending") { mode = "trending" } }
                items(categories, key = { "cat:$it" }) { name ->
                    GifChip(name.replaceFirstChar { it.uppercase() }, mode == "cat:$name") { mode = "cat:$name" }
                }
            }
            if (mode == "saved") {
                LazyRow(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item(key = "all") { GifChip("All", activeTopic == null, small = true) { topic = null } }
                    items(SavedGifs.topics.toList(), key = { "t:$it" }) { t ->
                        val n = SavedGifs.gifs.count { t in it.topics }
                        GifChip("$t $n", activeTopic == t, small = true, onLongClick = { topicMenu = t }) { topic = t }
                    }
                    item(key = "new") { GifChip("New topic", false, Icons.Filled.Add, small = true) { newTopic = true } }
                }
            }
        }
        val term = when {
            searching -> query
            mode == "trending" -> ""
            mode.startsWith("cat:") -> mode.removePrefix("cat:")
            else -> null
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (term == null) {
                val list = SavedGifs.gifs.filter { activeTopic == null || activeTopic in it.topics }.map { Gif(it.url, it.preview, it.ratio) }
                when {
                    SavedGifs.gifs.isEmpty() -> CenterNote("Tap the star on any GIF to save it here.")
                    list.isEmpty() -> CenterNote("No GIFs in $activeTopic yet. Hold a GIF to put it in a topic.")
                    else -> GifList(list, onPick) { editGif = it }
                }
            } else {
                RemoteGifs(c, term, onPick) { editGif = it }
            }
        }
    }

    editGif?.let { g -> GifTopicsDialog(g, preselect = activeTopic) { editGif = null } }
    topicMenu?.let { t -> TopicMenuDialog(t) { topicMenu = null } }
    if (newTopic) {
        NameDialog("New topic", "", "Create", onClose = { newTopic = false }) { name ->
            SavedGifs.addTopic(name)?.let { topic = it }
            newTopic = false
        }
    }
}

@Composable
private fun RemoteGifs(c: DiscordClient, term: String, onPick: (String) -> Unit, onHold: (Gif) -> Unit) {
    var gifs by remember { mutableStateOf<List<Gif>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(term) {
        delay(350)
        failed = false
        try {
            val a = c.api { it.gifs(term) }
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
        else -> GifList(list, onPick, onHold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GifList(list: List<Gif>, onPick: (String) -> Unit, onHold: (Gif) -> Unit) {
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        contentPadding = PaddingValues(8.dp),
        verticalItemSpacing = 6.dp,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(list, key = { it.url }) { g ->
            val saved = SavedGifs.gifs.any { it.url == g.url }
            Box {
                AsyncImage(
                    model = g.preview, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(g.ratio.coerceIn(0.5f, 2.5f)).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .combinedClickable(onClick = { onPick(g.url) }, onLongClick = { onHold(g) }),
                )
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(34.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { SavedGifs.toggle(g.url, g.preview, g.ratio) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (saved) Icons2.Star else Icons2.StarBorder,
                        contentDescription = if (saved) "Unsave" else "Save",
                        tint = if (saved) Color(0xFFFFC94A) else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GifChip(
    label: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    small: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.height(if (small) 32.dp else 36.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
            maxLines = 1,
        )
    }
}

/** Saves a GIF and picks its topics, or unsaves it. */
@Composable
private fun GifTopicsDialog(g: Gif, preselect: String?, onClose: () -> Unit) {
    val saved = SavedGifs.get(g.url)
    val chosen = remember { mutableStateListOf<String>().apply { if (saved != null) addAll(saved.topics) else if (preselect != null) add(preselect) } }
    var newName by remember { mutableStateOf("") }
    fun addNew() {
        SavedGifs.addTopic(newName)?.let { if (it !in chosen) chosen.add(it) }
        newName = ""
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (saved != null) "GIF topics" else "Save GIF") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AsyncImage(
                    model = g.preview, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.height(8.dp))
                if (SavedGifs.topics.isEmpty()) {
                    Text(
                        "Make topics to sort your GIFs, like Reactions or Memes.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (t in SavedGifs.topics) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { if (t in chosen) chosen.remove(t) else chosen.add(t) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = t in chosen, onCheckedChange = { if (it) chosen.add(t) else chosen.remove(t) })
                        Text(t)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it.take(32) },
                        singleLine = true, label = { Text("New topic") },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { addNew() }, enabled = newName.isNotBlank()) { Text("Add") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (newName.isNotBlank()) addNew()
                SavedGifs.setTopics(g.url, g.preview, g.ratio, chosen.toList())
                onClose()
            }) { Text("Save") }
        },
        dismissButton = {
            if (saved != null) {
                TextButton(onClick = { SavedGifs.remove(g.url); onClose() }) { Text("Unsave", color = MaterialTheme.colorScheme.error) }
            } else TextButton(onClick = onClose) { Text("Cancel") }
        },
    )
}

/** Rename or delete one of your GIF topics. */
@Composable
private fun TopicMenuDialog(topic: String, onClose: () -> Unit) {
    var name by remember { mutableStateOf(topic) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Topic") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it.take(32) }, singleLine = true, label = { Text("Name") })
                Spacer(Modifier.height(8.dp))
                Text(
                    "Deleting a topic keeps its GIFs in Saved.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { SavedGifs.renameTopic(topic, name); onClose() }, enabled = name.isNotBlank()) { Text("Rename") } },
        dismissButton = {
            TextButton(onClick = { SavedGifs.deleteTopic(topic); onClose() }) { Text("Delete topic", color = MaterialTheme.colorScheme.error) }
        },
    )
}

@Composable
private fun NameDialog(title: String, initial: String, action: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it.take(32) }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onDone(name) }, enabled = name.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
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
            (customs + EmojiIndex.all.flatMap { it.second }).filter { it.name.lowercase().startsWith(q) }
                .sortedByDescending { EmojiUsage.rankIfLoaded(it.text) }.take(8).map { Suggestion.Emo(it) }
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
