package io.github.idea90.cordial.ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Gallery data

/** A picture or video in the phone's gallery. */
data class GalleryItem(
    val uri: Uri,
    val video: Boolean,
    val mime: String,
    val size: Long,
    val durationMs: Long,
    val album: String?,
)

/** A small preview of a gallery item, made and cached by Android's media store, so the grid scrolls fast. */
data class GalleryThumb(val uri: Uri)

class GalleryThumbFetcher(private val data: GalleryThumb, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bmp = options.context.contentResolver.loadThumbnail(data.uri, android.util.Size(384, 384), null)
        return DrawableResult(BitmapDrawable(options.context.resources, bmp), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<GalleryThumb> {
        override fun create(data: GalleryThumb, options: Options, imageLoader: ImageLoader): Fetcher = GalleryThumbFetcher(data, options)
    }
}

class GalleryThumbKeyer : Keyer<GalleryThumb> {
    override fun key(data: GalleryThumb, options: Options): String = "thumb:" + data.uri
}

private enum class Access { FULL, PARTIAL, NONE }

private fun granted(context: Context, p: String) =
    androidx.core.content.ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

private fun galleryAccess(context: Context): Access = when {
    Build.VERSION.SDK_INT >= 33 ->
        if (granted(context, Manifest.permission.READ_MEDIA_IMAGES) || granted(context, Manifest.permission.READ_MEDIA_VIDEO)) Access.FULL
        else if (Build.VERSION.SDK_INT >= 34 && granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)) Access.PARTIAL
        else Access.NONE
    else -> if (granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)) Access.FULL else Access.NONE
}

private fun galleryPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** The newest pictures (and videos, unless [imagesOnly]) on the phone, newest first. */
private fun loadGallery(context: Context, imagesOnly: Boolean, limit: Int = 5_000): List<GalleryItem> {
    val dated = ArrayList<Pair<Long, GalleryItem>>()
    fun query(base: Uri, video: Boolean) = runCatching {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
        )
        context.contentResolver.query(base, projection, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cur ->
            var n = 0
            while (cur.moveToNext() && n++ < limit) {
                dated.add(
                    cur.getLong(5) to GalleryItem(
                        uri = ContentUris.withAppendedId(base, cur.getLong(0)),
                        video = video,
                        mime = cur.getString(1) ?: if (video) "video/*" else "image/*",
                        size = cur.getLong(2),
                        durationMs = if (video && !cur.isNull(3)) cur.getLong(3) else 0L,
                        album = cur.getString(4),
                    )
                )
            }
        }
    }
    query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, video = false)
    if (!imagesOnly) query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, video = true)
    return dated.sortedByDescending { it.first }.take(limit).map { it.second }
}

private fun duration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

// ---------------------------------------------------------------- The picker

private const val ALL = "\u0000all"
private const val VIDEOS = "\u0000videos"

/**
 * Librecord's own photo picker, in place of Android's: the phone's pictures and videos in a grid,
 * newest first, with albums along the top. Tap to pick (numbered in the order picked), hold to look
 * closer. With [max] = 1 a tap picks right away.
 *
 * [onCamera] and [onFiles] add tiles at the start of the grid for taking a photo and for any other
 * kind of file; [onFiles] is also offered when the gallery can't be read.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MediaPickerSheet(
    onDismiss: () -> Unit,
    onPicked: (List<GalleryItem>) -> Unit,
    max: Int = 10,
    imagesOnly: Boolean = false,
    sizeLimit: Long = Long.MAX_VALUE,
    title: String = "Photos & videos",
    onCamera: (() -> Unit)? = null,
    onFiles: (() -> Unit)? = null,
    onPoll: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(galleryAccess(context)) }
    var asked by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<GalleryItem>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var album by remember { mutableStateOf(ALL) }
    val picked = remember { mutableStateListOf<GalleryItem>() }
    var note by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<GalleryItem?>(null) }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        access = galleryAccess(context)
        reload++
    }
    // Access can change in Settings while the sheet is open.
    LifecycleResumeEffect(Unit) {
        val now = galleryAccess(context)
        if (now != access) { access = now; reload++ }
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) { if (access == Access.NONE) ask.launch(galleryPermissions()) }
    LaunchedEffect(access, reload) {
        if (access == Access.NONE) { items = emptyList(); return@LaunchedEffect }
        val list = withContext(Dispatchers.IO) { loadGallery(context, imagesOnly) }
        items = list
        // Drop picks that are no longer visible (access narrowed, or the file was deleted).
        val uris = list.mapTo(HashSet()) { it.uri }
        picked.removeAll { it.uri !in uris }
    }

    val all = items
    val albums = remember(all) {
        all.orEmpty().groupingBy { it.album ?: "Other" }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    val shown = remember(all, album) {
        when (album) {
            ALL -> all.orEmpty()
            VIDEOS -> all.orEmpty().filter { it.video }
            else -> all.orEmpty().filter { (it.album ?: "Other") == album }
        }
    }

    fun toggle(item: GalleryItem) {
        note = null
        val i = picked.indexOfFirst { it.uri == item.uri }
        when {
            i >= 0 -> picked.removeAt(i)
            item.size > sizeLimit -> note = "That one is over ${sizeLimit / (1024 * 1024)} MB, Discord's limit."
            max == 1 -> onPicked(listOf(item))
            picked.size >= max -> note = "You can add up to $max at once."
            else -> picked.add(item)
        }
    }

    val height = (LocalConfiguration.current.screenHeightDp * 0.86f).dp
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().height(height)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (picked.isEmpty()) title else "${picked.size} picked",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (picked.isNotEmpty()) TextButton(onClick = { picked.clear(); note = null }) { Text("Clear") }
            }

            if (access != Access.NONE && all != null && all.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { FilterChip(selected = album == ALL, onClick = { album = ALL }, label = { Text("Recent") }, shape = RoundedCornerShape(12.dp)) }
                    if (!imagesOnly && all.any { it.video }) item {
                        FilterChip(selected = album == VIDEOS, onClick = { album = VIDEOS }, label = { Text("Videos") }, shape = RoundedCornerShape(12.dp))
                    }
                    items(albums, key = { it }) { a ->
                        FilterChip(selected = album == a, onClick = { album = a }, label = { Text(a, maxLines = 1) }, shape = RoundedCornerShape(12.dp))
                    }
                }
            }

            if (access == Access.PARTIAL) {
                Surface(
                    color = scheme.secondaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
                ) {
                    Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Librecord can see only the photos you chose.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { ask.launch(galleryPermissions()) }) { Text("Change") }
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    access == Access.NONE -> NoAccess(
                        asked = asked,
                        onAllow = { ask.launch(galleryPermissions()) },
                        onSettings = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        onFiles = onFiles,
                        onPoll = onPoll,
                    )
                    all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    else -> {
                        val grid = rememberLazyGridState()
                        LaunchedEffect(album) { grid.scrollToItem(0) }
                        LazyVerticalGrid(
                            state = grid,
                            columns = GridCells.Adaptive(108.dp),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (album == ALL && onCamera != null) item(key = "camera") {
                                ActionTile(Icons2.Camera, "Camera", scheme.primaryContainer, scheme.onPrimaryContainer) { onCamera() }
                            }
                            if (album == ALL && onFiles != null) item(key = "files") {
                                ActionTile(Icons2.Folder, "Files", scheme.tertiaryContainer, scheme.onTertiaryContainer) { onFiles() }
                            }
                            if (album == ALL && onPoll != null) item(key = "poll") {
                                ActionTile(Icons2.Poll, "Poll", scheme.secondaryContainer, scheme.onSecondaryContainer) { onPoll() }
                            }
                            items(shown, key = { it.uri.toString() }) { item ->
                                val order = picked.indexOfFirst { it.uri == item.uri }
                                GalleryCell(
                                    item = item,
                                    order = if (order >= 0) order + 1 else 0,
                                    showMark = max > 1,
                                    tooBig = item.size > sizeLimit,
                                    onClick = { toggle(item) },
                                    onLongClick = { preview = item },
                                )
                            }
                            if (shown.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                Text(
                                    if (access == Access.PARTIAL) "Nothing here yet. Tap Change to choose photos." else "No photos here.",
                                    color = scheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(32.dp),
                                )
                            }
                        }
                    }
                }

                // The bar that adds what's picked, floating over the bottom of the grid.
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                    AnimatedVisibility(note != null) {
                        Surface(color = scheme.inverseSurface, contentColor = scheme.inverseOnSurface, shape = RoundedCornerShape(16.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                            Text(note.orEmpty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                        }
                    }
                    AnimatedVisibility(picked.isNotEmpty() && max > 1) {
                        FloatingSurface(
                            Modifier.fillMaxWidth().height(64.dp),
                            shape = RoundedCornerShape(32.dp),
                            color = scheme.primary,
                            contentColor = scheme.onPrimary,
                            onClick = { onPicked(picked.toList()) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val total = picked.sumOf { it.size }
                            Text(
                                "Add ${picked.size}  ·  ${Format.size(total)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }

    preview?.let { p ->
        val order = picked.indexOfFirst { it.uri == p.uri }
        PreviewDialog(
            item = p,
            picked = order >= 0,
            single = max == 1,
            onToggle = { toggle(p); if (max == 1 || p.size > sizeLimit) preview = null },
            onClose = { preview = null },
        )
    }
}

@Composable
private fun ActionTile(icon: ImageVector, label: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Column(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(bg).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryCell(
    item: GalleryItem,
    order: Int,
    showMark: Boolean,
    tooBig: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val selected = order > 0
    // Picked tiles shrink into a rounder shape, the Material 3 Expressive way.
    val inset by animateDpAsState(if (selected) 10.dp else 0.dp, label = "inset")
    val corner by animateDpAsState(if (selected) 22.dp else 6.dp, label = "corner")
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.aspectRatio(1f)
            .background(if (selected) scheme.primaryContainer else Color.Transparent, RoundedCornerShape(corner + 2.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        AsyncImage(
            model = GalleryThumb(item.uri),
            contentDescription = if (item.video) "Video" else "Photo",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().padding(inset).clip(RoundedCornerShape(corner)).background(scheme.surfaceContainerHighest),
        )
        if (tooBig) {
            Box(Modifier.fillMaxSize().padding(inset).clip(RoundedCornerShape(corner)).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Text("Over 10 MB", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (item.video) {
            Row(
                Modifier.align(Alignment.BottomStart).padding(inset + 6.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text(duration(item.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        } else if (item.mime == "image/gif") {
            Text(
                "GIF",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomStart).padding(inset + 6.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (showMark) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp), contentAlignment = Alignment.Center) {
                if (selected) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(scheme.primary), contentAlignment = Alignment.Center) {
                        Text("$order", color = scheme.onPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(Color.Black.copy(alpha = 0.2f)).border(2.dp, Color.White, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun NoAccess(asked: Boolean, onAllow: () -> Unit, onSettings: () -> Unit, onFiles: (() -> Unit)?, onPoll: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(88.dp).clip(Shapes2.Cookie).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons2.Camera, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("See your photos here", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Let Librecord show your photos and videos so you can pick them right here. They stay on your phone until you send one.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        // After a "Don't allow", Android may not ask again, so Settings is the way back.
        Button(onClick = if (asked) onSettings else onAllow) { Text(if (asked) "Open settings" else "Allow access") }
        if (asked) TextButton(onClick = onAllow) { Text("Ask again") }
        if (onFiles != null) {
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = onFiles) { Text("Browse files instead") }
        }
        if (onPoll != null) TextButton(onClick = onPoll) { Text("Create a poll") }
    }
}

@Composable
private fun PreviewDialog(item: GalleryItem, picked: Boolean, single: Boolean, onToggle: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(
                // Videos show a still frame; the full picture otherwise.
                model = if (item.video) GalleryThumb(item.uri) else item.uri,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().clickable(onClick = onClose),
            )
            if (item.video) {
                Box(Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).padding(top = 40.dp, start = 8.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    buildString {
                        append(Format.size(item.size))
                        if (item.video) append("  ·  ").append(duration(item.durationMs))
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Button(onClick = onToggle) { Text(if (single) "Use this" else if (picked) "Unpick" else "Pick") }
            }
        }
    }
}
