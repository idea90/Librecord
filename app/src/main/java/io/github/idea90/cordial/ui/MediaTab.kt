package io.github.idea90.cordial.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.Attachment
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Every picture, video and file sent in a channel, newest first. */
@Composable
fun MediaScreen(c: DiscordClient, channelId: String) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val ch = c.channel(channelId)
    var files by rememberSaveable { mutableStateOf(false) }
    val items = remember(files) { mutableStateListOf<Pair<Message, Attachment>>() }
    var offset by remember(files) { mutableIntStateOf(0) }
    var total by remember(files) { mutableIntStateOf(-1) }
    var loading by remember { mutableStateOf(false) }
    var note by remember(files) { mutableStateOf<String?>(null) }
    var viewImage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun load() {
        if (loading || (total >= 0 && offset >= total)) return
        loading = true
        scope.launch {
            try {
                var r = c.api { it.search(ch?.guildId, channelId, "", offset, if (files) listOf("file") else listOf("image", "video")) }
                var tries = 0
                while (r == null && tries < 3) {
                    note = "Discord is getting this ready…"
                    delay(3000)
                    tries++
                    r = c.api { it.search(ch?.guildId, channelId, "", offset, if (files) listOf("file") else listOf("image", "video")) }
                }
                if (r == null) note = "Discord is still getting this ready. Try again in a minute."
                else {
                    total = r.second
                    offset += r.first.size.coerceAtLeast(1)
                    for (m in r.first) for (a in m.attachments) {
                        val media = a.isImage || a.isVideo
                        if (media != files && items.none { it.second.id == a.id }) items.add(m to a)
                    }
                    note = if (total == 0) (if (files) "No files here yet." else "No pictures or videos here yet.") else null
                }
            } catch (e: Exception) {
                note = c.errorText(e, "Couldn't load media")
            }
            loading = false
        }
    }
    LaunchedEffect(files) { load() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Media and files", ch?.let { if (it.isDm) it.title else "#" + it.name }, onBack = { nav.back() })
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            val colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            FilterChip(selected = !files, onClick = { files = false }, label = { Text("Media") }, colors = colors)
            FilterChip(selected = files, onClick = { files = true }, label = { Text("Files") }, colors = colors, modifier = Modifier.padding(start = 8.dp))
        }
        LazyVerticalGrid(
            columns = if (files) GridCells.Fixed(1) else GridCells.Adaptive(110.dp),
            contentPadding = PaddingValues(4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(items, key = { it.second.id }) { (m, a) ->
                if (!files) {
                    Box(
                        Modifier.padding(2.dp).aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { if (a.isImage) viewImage = a.url else nav.openMessage(m.channelId, m.id) },
                    ) {
                        val thumb = (a.proxyUrl ?: a.url).let { u ->
                            val sep = if ("?" in u) "&" else "?"
                            if (a.isVideo) "$u${sep}format=jpeg&width=300&height=300" else "$u${sep}width=300&height=300"
                        }
                        AsyncImage(model = thumb, contentDescription = a.filename, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        if (a.isVideo) Text(
                            "Video",
                            style = MaterialTheme.typography.labelSmall,
                            color = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().clickable { nav.openMessage(m.channelId, m.id) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons2.Download, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(a.filename, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                c.nameIn(ch?.guildId, m.author) + " · " + Format.size(a.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = {
                            c.notice = if (saveFile(context, a.url, a.filename, false)) "Saving ${a.filename}." else "Couldn't save that file."
                        }) { Text("Save") }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    when {
                        loading -> androidx.compose.material3.CircularProgressIndicator(Modifier.padding(8.dp))
                        note != null -> Text(note!!, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        total > offset -> TextButton(onClick = { load() }) { Text("Load more") }
                    }
                }
            }
        }
    }
    viewImage?.let { url ->
        ImageViewer(url, onSave = {
            val name = Uri.parse(url).lastPathSegment ?: "image.png"
            c.notice = if (saveFile(context, url, name, true)) "Saving $name to Pictures/Librecord." else "Couldn't save that image."
        }) { viewImage = null }
    }
}
