@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.idea90.cordial.ui

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Base64
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.io.File

/** A video that plays inside the chat. Nothing loads until it's tapped, unless [autoLoop] (for GIFs). */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(url: String, poster: String?, ratio: Float, autoLoop: Boolean = false, modifier: Modifier = Modifier) {
    var started by remember(url) { mutableStateOf(autoLoop) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(ratio.coerceIn(0.5f, 2.5f))
            .clip(shape).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (!started) {
            if (poster != null) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(Color(0x99000000)).clickable { started = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(32.dp)) }
        } else {
            val context = LocalContext.current
            val player = remember(url) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(url))
                    if (autoLoop) { repeatMode = Player.REPEAT_MODE_ALL; volume = 0f }
                    playWhenReady = true
                    prepare()
                }
            }
            DisposableEffect(player) { onDispose { player.release() } }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = !autoLoop
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Decodes Discord's base64 waveform (one byte per sample, 0..255). */
fun decodeWaveform(b64: String?): List<Float> {
    if (b64.isNullOrBlank()) return emptyList()
    return runCatching { Base64.decode(b64, Base64.DEFAULT).map { (it.toInt() and 0xFF) / 255f } }.getOrDefault(emptyList())
}

/** An audio file or a voice message, with a play button, a waveform or bar, and the time. */
@Composable
fun AudioPlayer(url: String, name: String, duration: Double?, waveform: String?) {
    val context = LocalContext.current
    var player by remember(url) { mutableStateOf<ExoPlayer?>(null) }
    var playing by remember(url) { mutableStateOf(false) }
    var progress by remember(url) { mutableFloatStateOf(0f) }
    var length by remember(url) { mutableFloatStateOf(((duration ?: 0.0) * 1000).toFloat()) }
    val samples = remember(waveform) { decodeWaveform(waveform) }
    DisposableEffect(url) { onDispose { player?.release(); player = null } }
    LaunchedEffect(playing) {
        while (playing) {
            val p = player ?: break
            if (p.duration > 0) length = p.duration.toFloat()
            progress = if (length > 0) p.currentPosition / length else 0f
            if (p.playbackState == Player.STATE_ENDED) { playing = false; progress = 0f; p.pause(); p.seekTo(0) }
            delay(100)
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.padding(top = 6.dp).widthIn(max = 320.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable {
                    val p = player ?: ExoPlayer.Builder(context).build().apply {
                        setMediaItem(MediaItem.fromUri(url)); prepare()
                    }.also { player = it }
                    if (playing) { p.pause(); playing = false } else { p.play(); playing = true }
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (playing) Icons2.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                if (waveform == null) {
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                }
                val active = MaterialTheme.colorScheme.primary
                val idle = MaterialTheme.colorScheme.outline
                Canvas(Modifier.fillMaxWidth().height(if (samples.isEmpty()) 6.dp else 28.dp).padding(top = if (samples.isEmpty()) 2.dp else 0.dp)) {
                    if (samples.isEmpty()) {
                        drawRoundRect(idle, size = size, cornerRadius = CornerRadius(3.dp.toPx()))
                        drawRoundRect(active, size = Size(size.width * progress, size.height), cornerRadius = CornerRadius(3.dp.toPx()))
                    } else {
                        val bars = 40
                        val w = size.width / bars
                        for (i in 0 until bars) {
                            val s = samples[(i * samples.size / bars).coerceAtMost(samples.size - 1)]
                            val h = (s * size.height).coerceAtLeast(3.dp.toPx())
                            drawRoundRect(
                                if (i.toFloat() / bars <= progress) active else idle,
                                topLeft = Offset(i * w + w * 0.2f, (size.height - h) / 2),
                                size = Size(w * 0.6f, h),
                                cornerRadius = CornerRadius(w * 0.3f),
                            )
                        }
                    }
                }
            }
            Text(
                Format.duration(((if (playing || progress > 0) progress * length else length) / 1000).toInt()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    }
}

/** A YouTube video that plays inside the chat, from YouTube's privacy-enhanced player. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubePlayer(videoId: String, thumbnail: String?, title: String?, onOpen: () -> Unit) {
    var started by remember(videoId) { mutableStateOf(false) }
    Column(Modifier.padding(top = 6.dp).widthIn(max = 360.dp).fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (!started) {
                AsyncImage(
                    model = thumbnail ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.size(width = 64.dp, height = 44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFE62117)).clickable { started = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(30.dp)) }
            } else {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.domStorageEnabled = true
                            webChromeClient = WebChromeClient()
                            val html = """<!DOCTYPE html><html><body style="margin:0;background:#000">
                                <iframe width="100%" height="100%" style="position:absolute;inset:0;border:0"
                                src="https://www.youtube-nocookie.com/embed/$videoId?autoplay=1&playsinline=1"
                                allow="autoplay; encrypted-media; picture-in-picture" allowfullscreen></iframe></body></html>"""
                            loadDataWithBaseURL("https://cordial.app", html, "text/html", "utf-8", null)
                        }
                    },
                    onRelease = { it.destroy() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            "Open in YouTube",
            style = MaterialTheme.typography.labelMedium,
            color = LocalLook.current.link,
            modifier = Modifier.padding(top = 4.dp).clickable(onClick = onOpen),
        )
    }
}

/** Saves a file from Discord into Downloads/Librecord (or Pictures/Librecord for images). */
fun saveFile(context: Context, url: String, filename: String, image: Boolean): Boolean = runCatching {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val safe = filename.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file" }
    val dir = if (image) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
    val req = DownloadManager.Request(Uri.parse(url))
        .setTitle(safe)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(dir, "Librecord/$safe")
    dm.enqueue(req)
    true
}.getOrDefault(false)

/** Records a voice message as Ogg Opus and keeps a rough waveform. */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L
    val levels = ArrayList<Int>()

    fun start(): Boolean = runCatching {
        val f = File(context.cacheDir, "voice-${System.currentTimeMillis()}.ogg")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(48000)
        r.setAudioEncodingBitRate(64000)
        r.setOutputFile(f.absolutePath)
        r.prepare()
        r.start()
        recorder = r; file = f; startedAt = System.currentTimeMillis(); levels.clear()
        true
    }.getOrElse { recorder?.release(); recorder = null; false }

    /** Call about every 100 ms while recording. Returns 0..1. */
    fun sample(): Float {
        val amp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        levels.add(amp)
        return (amp / 20000f).coerceIn(0f, 1f)
    }

    val seconds: Double get() = if (startedAt == 0L) 0.0 else (System.currentTimeMillis() - startedAt) / 1000.0

    /** Stops and returns the bytes, length and waveform, or null if too short or failed. */
    fun finish(): Triple<ByteArray, Double, String>? {
        val secs = seconds
        val ok = runCatching { recorder?.stop() }.isSuccess
        recorder?.release(); recorder = null
        val f = file ?: return null
        file = null
        if (!ok || secs < 0.6) { f.delete(); return null }
        val bytes = f.readBytes(); f.delete()
        return Triple(bytes, secs, waveformOf(levels))
    }

    fun cancel() {
        runCatching { recorder?.stop() }
        recorder?.release(); recorder = null
        file?.delete(); file = null
    }

    private fun waveformOf(levels: List<Int>): String {
        val n = levels.size.coerceIn(1, 256)
        val max = (levels.maxOrNull() ?: 1).coerceAtLeast(1)
        val out = ByteArray(n) { i ->
            val from = i * levels.size / n
            val to = ((i + 1) * levels.size / n).coerceAtLeast(from + 1).coerceAtMost(levels.size)
            val v = if (levels.isEmpty()) 0 else levels.subList(from, to).max()
            (v * 255 / max).toByte()
        }
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }
}
