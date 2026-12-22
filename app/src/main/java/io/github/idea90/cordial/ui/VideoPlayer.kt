package io.github.idea90.cordial.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlin.math.abs

/*
 * Librecord's own video player. ExoPlayer only decodes and streams; the picture is drawn onto a plain
 * TextureView, and every control on top of it is ours.
 */

private const val SKIP_MS = 10_000L
private val Speeds = listOf(0.5f, 1f, 1.25f, 1.5f, 2f)

/** What the player is doing, kept in Compose state so the controls follow along. */
@Stable
private class VideoState(val player: ExoPlayer) {
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var ended by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var buffered by mutableLongStateOf(0L)
    var muted by mutableStateOf(false)
    var speed by mutableFloatStateOf(1f)
    /** Width over height of the picture itself, once the first frame says. */
    var ratio by mutableStateOf<Float?>(null)

    val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; sync() }
        override fun onPlaybackStateChanged(state: Int) {
            buffering = state == Player.STATE_BUFFERING
            ended = state == Player.STATE_ENDED
            if (state == Player.STATE_READY) failed = false
            sync()
        }
        override fun onPlayerError(error: PlaybackException) { failed = true; buffering = false }
        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height
        }
        override fun onVolumeChanged(volume: Float) { muted = volume == 0f }
    }

    fun sync() {
        position = player.currentPosition.coerceAtLeast(0)
        buffered = player.bufferedPosition.coerceAtLeast(0)
        player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { duration = it }
    }

    fun toggle() {
        when {
            failed -> { failed = false; player.prepare(); player.play() }
            ended -> { player.seekTo(0); player.play() }
            player.isPlaying -> player.pause()
            else -> player.play()
        }
    }

    fun skip(by: Long) {
        val end = if (duration > 0) duration else Long.MAX_VALUE
        player.seekTo((player.currentPosition + by).coerceIn(0, end))
        sync()
    }

    fun seekTo(fraction: Float) {
        if (duration <= 0) return
        player.seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
        sync()
    }

    fun toggleMute() { player.volume = if (muted) 1f else 0f }

    fun nextSpeed() {
        speed = Speeds[(Speeds.indexOf(speed) + 1) % Speeds.size]
        player.setPlaybackSpeed(speed)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun rememberVideoState(url: String, loop: Boolean): VideoState {
    val context = LocalContext.current
    val state = remember(url) {
        val player = ExoPlayer.Builder(context)
            // Taking audio focus means starting one video pauses whichever was playing before.
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                !loop,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(url))
                if (loop) { repeatMode = Player.REPEAT_MODE_ALL; volume = 0f }
                playWhenReady = true
                prepare()
            }
        VideoState(player).also { it.muted = loop }
    }
    DisposableEffect(state) {
        state.player.addListener(state.listener)
        onDispose { state.player.removeListener(state.listener); state.player.release() }
    }
    // The bar moves smoothly while playing; buffering and seeking update it too.
    LaunchedEffect(state, state.playing, state.buffering) {
        state.sync()
        while (state.playing || state.buffering) { delay(250); state.sync() }
    }
    // Leaving the app pauses; nothing plays in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (!loop) state.player.pause() }
    // GIFs keep moving under a dialog or in split screen, but must stop once the app is out of sight:
    // the live connection keeps the app running, so they would decode all night with the screen off.
    LifecycleStartEffect(state) {
        if (loop) state.player.play()
        onStopOrDispose { state.player.pause() }
    }
    return state
}

/** Where the picture is drawn. Whichever surface is on screen last takes the picture. */
@Composable
private fun VideoSurface(state: VideoState, modifier: Modifier = Modifier) {
    var view by remember { mutableStateOf<TextureView?>(null) }
    DisposableEffect(state) { onDispose { view?.let { state.player.clearVideoTextureView(it) } } }
    AndroidView(
        factory = { ctx -> TextureView(ctx).also { view = it; state.player.setVideoTextureView(it) } },
        update = { it.keepScreenOn = state.playing },
        modifier = modifier,
    )
}

/** A video in the chat. Nothing loads until it's tapped, unless [autoLoop] (silent GIFs, which have no controls). */
@Composable
fun VideoPlayer(url: String, poster: String?, ratio: Float, autoLoop: Boolean = false, modifier: Modifier = Modifier) {
    var started by remember(url) { mutableStateOf(autoLoop) }
    if (!started) {
        Box(
            modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(ratio.coerceIn(0.5f, 2.5f))
                .clip(RoundedCornerShape(14.dp)).background(Color.Black).clickable { started = true },
            contentAlignment = Alignment.Center,
        ) {
            if (poster != null) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color(0x33000000)))
            BigButton(Icons.Filled.PlayArrow, "Play", 60.dp) { started = true }
        }
        return
    }
    val state = rememberVideoState(url, autoLoop)
    var fullscreen by remember { mutableStateOf(false) }
    val shown = (state.ratio ?: ratio).coerceIn(0.5f, 2.5f)
    Box(
        modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(shown).clip(RoundedCornerShape(14.dp)).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (fullscreen) {
            if (poster != null) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Text("Playing full screen", color = Color.White, style = MaterialTheme.typography.labelMedium)
        } else {
            VideoSurface(state, Modifier.fillMaxSize())
            if (!autoLoop) Controls(state, compact = true, onFullscreen = { fullscreen = true })
        }
    }
    if (fullscreen) FullscreenVideo(state) { fullscreen = false }
}

@Composable
private fun FullscreenVideo(state: VideoState, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val activity = LocalContext.current.findActivity()
        val landscape = (state.ratio ?: 1f) > 1.1f
        // Full screen means no status or navigation bars, and wide videos turn sideways.
        DisposableEffect(landscape) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val bars = window?.let { WindowCompat.getInsetsController(it, view) }
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
            val before = activity?.requestedOrientation
            if (landscape) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            onDispose { if (before != null) activity.requestedOrientation = before }
        }
        var drag by remember { mutableFloatStateOf(0f) }
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = (1f - abs(drag) / 900f).coerceIn(0.3f, 1f)))
                // Swipe the video up or down to close it.
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (abs(drag) > 220f) onClose() else drag = 0f },
                        onDragCancel = { drag = 0f },
                    ) { change, dy -> change.consume(); drag += dy }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.graphicsLayer { translationY = drag }.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                VideoSurface(state, Modifier.aspectRatio(state.ratio ?: (16f / 9f), matchHeightConstraintsFirst = landscape))
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Controls(state, compact = false, onFullscreen = onClose, onClose = onClose)
            }
        }
    }
}

/** Tap to show or hide, double-tap a side to skip, and the buttons and bar on top. */
@Composable
private fun BoxScope.Controls(state: VideoState, compact: Boolean, onFullscreen: () -> Unit, onClose: (() -> Unit)? = null) {
    var visible by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    // -1 for a skip back, 1 for ahead, with a counter so repeated double-taps show again.
    var skipFlash by remember { mutableStateOf(0 to 0) }

    // Controls fade away on their own while it plays.
    LaunchedEffect(visible, state.playing, poke, scrubbing) {
        if (visible && state.playing && !scrubbing) { delay(2800); visible = false }
    }
    LaunchedEffect(skipFlash) { if (skipFlash.first != 0) { delay(650); skipFlash = 0 to skipFlash.second } }

    Box(
        Modifier.matchParentSize().pointerInput(state) {
            detectTapGestures(
                onTap = { visible = !visible; poke++ },
                onDoubleTap = { at ->
                    val dir = if (at.x < size.width / 2f) -1 else 1
                    state.skip(dir * SKIP_MS)
                    skipFlash = dir to skipFlash.second + 1
                },
            )
        },
    )

    // The double-tap skip shows on its side even when the controls are hidden.
    if (skipFlash.first != 0) {
        Box(
            Modifier.align(if (skipFlash.first < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .fillMaxHeight().fillMaxWidth(0.35f)
                .background(Brush.horizontalGradient(
                    if (skipFlash.first < 0) listOf(Color(0x55FFFFFF), Color.Transparent) else listOf(Color.Transparent, Color(0x55FFFFFF))
                )),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (skipFlash.first < 0) Icons2.Replay else Icons2.SkipAhead, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                Text("10 s", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (state.buffering && !state.failed) {
        CircularProgressIndicator(Modifier.align(Alignment.Center).size(if (compact) 36.dp else 48.dp), color = Color.White, strokeWidth = 3.dp)
    }

    AnimatedVisibility(
        visible = visible || !state.playing || state.failed,
        enter = fadeIn(), exit = fadeOut(),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(Modifier.fillMaxSize()) {
            // Darker at the top and bottom, where the text sits.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x88000000), Color(0x22000000), Color(0x22000000), Color(0xAA000000)))))

            if (onClose != null) {
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallButton(Icons.Filled.Close, "Close", onClick = onClose)
                    Box(Modifier.weight(1f))
                    Text(
                        (if (state.speed % 1f == 0f) state.speed.toInt().toString() else state.speed.toString()) + "×",
                        color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x55000000))
                            .clickable { state.nextSpeed(); poke++ }.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }

            if (state.failed) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    BigButton(Icons2.Replay, "Try again", if (compact) 52.dp else 68.dp) { state.toggle() }
                    Text("Couldn't play this video", color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                }
            } else if (!state.buffering) {
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 18.dp else 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!compact) SmallButton(Icons2.Replay, "Back 10 seconds") { state.skip(-SKIP_MS); poke++ }
                    BigButton(
                        when { state.ended -> Icons2.Replay; state.playing -> Icons2.Pause; else -> Icons.Filled.PlayArrow },
                        when { state.ended -> "Play again"; state.playing -> "Pause"; else -> "Play" },
                        if (compact) 52.dp else 68.dp,
                    ) { state.toggle(); poke++ }
                    if (!compact) SmallButton(Icons2.SkipAhead, "Ahead 10 seconds") { state.skip(SKIP_MS); poke++ }
                }
            }

            var scrubAt by remember { mutableFloatStateOf(0f) }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = if (compact) 10.dp else 16.dp, vertical = if (compact) 4.dp else 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val shownPos = if (scrubbing) (scrubAt * state.duration).toLong() else state.position
                    Text(
                        Format.duration((shownPos / 1000).toInt()) + " / " + Format.duration((state.duration / 1000).toInt()),
                        color = Color.White, fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    SmallButton(if (state.muted) Icons2.VolumeOff else Icons2.Volume, if (state.muted) "Unmute" else "Mute", compact) { state.toggleMute(); poke++ }
                    SmallButton(if (onClose != null) Icons2.FullscreenExit else Icons2.Fullscreen, if (onClose != null) "Exit full screen" else "Full screen", compact, onClick = onFullscreen)
                }
                SeekBar(
                    fraction = if (state.duration > 0) state.position.toFloat() / state.duration else 0f,
                    buffered = if (state.duration > 0) state.buffered.toFloat() / state.duration else 0f,
                    onScrub = { scrubbing = true; scrubAt = it },
                    onSeek = { scrubbing = false; state.seekTo(it); poke++ },
                    scrubbing = scrubbing, scrubAt = scrubAt,
                )
            }
        }
    }
}

/** The time bar: what's played, what's loaded, and a handle that grows while you drag it. */
@Composable
private fun SeekBar(fraction: Float, buffered: Float, scrubbing: Boolean, scrubAt: Float, onScrub: (Float) -> Unit, onSeek: (Float) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(
        Modifier.fillMaxWidth().height(24.dp)
            .pointerInput(Unit) {
                detectTapGestures { onSeek(it.x / size.width) }
            }
            .pointerInput(Unit) {
                var at = 0f
                detectHorizontalDragGestures(
                    onDragStart = { at = it.x / size.width; onScrub(at.coerceIn(0f, 1f)) },
                    onDragEnd = { onSeek(at.coerceIn(0f, 1f)) },
                    onDragCancel = { onSeek(at.coerceIn(0f, 1f)) },
                ) { change, dx -> change.consume(); at += dx / size.width; onScrub(at.coerceIn(0f, 1f)) }
            },
    ) {
        val shown = (if (scrubbing) scrubAt else fraction).coerceIn(0f, 1f)
        val h = (if (scrubbing) 6.dp else 4.dp).toPx()
        val y = (size.height - h) / 2
        val r = CornerRadius(h / 2)
        drawRoundRect(Color(0x44FFFFFF), Offset(0f, y), Size(size.width, h), r)
        drawRoundRect(Color(0x77FFFFFF), Offset(0f, y), Size(size.width * buffered.coerceIn(0f, 1f), h), r)
        drawRoundRect(accent, Offset(0f, y), Size(size.width * shown, h), r)
        drawCircle(accent, radius = (if (scrubbing) 9.dp else 6.dp).toPx(), center = Offset(size.width * shown, size.height / 2))
    }
}

@Composable
private fun BigButton(icon: ImageVector, label: String, size: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(size * 0.55f)) }
}

@Composable
private fun SmallButton(icon: ImageVector, label: String, compact: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(if (compact) 32.dp else 44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(if (compact) 20.dp else 26.dp)) }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}
