package io.github.idea90.cordial.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Permissions
import io.github.idea90.cordial.voice.BoardSound
import io.github.idea90.cordial.voice.ScreenShare
import io.github.idea90.cordial.voice.VoiceManager

/** Shares your screen, or stops. Explains what others will see before Android asks. */
@Composable
internal fun ShareControl(c: DiscordClient, s: VoiceManager.Status) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val share = c.voice.share
    var ask by remember { mutableStateOf(false) }
    var sound by rememberSaveable { mutableStateOf(true) }
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        // The call may have ended or moved while Android was asking.
        val now = c.voice.status
        if (r.resultCode == Activity.RESULT_OK && data != null && now?.phase == VoiceManager.Phase.CONNECTED) share.start(now.guildId, now.channelId, data, sound)
    }
    fun askAndroid() {
        val m = context.getSystemService(MediaProjectionManager::class.java)
        runCatching { capture.launch(m.createScreenCaptureIntent()) }.onFailure { c.notice = "This phone can't share its screen." }
    }
    // Android counts recording other apps' sound as using the microphone.
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) { sound = false; c.notice = "Sharing without the phone's sound." }
        askAndroid()
    }
    val on = share.active
    val label = when (share.phase) {
        ScreenShare.Phase.OFF -> "Share screen"
        ScreenShare.Phase.STARTING -> "Starting…"
        ScreenShare.Phase.LIVE -> if (share.viewers == 0) "Stop sharing" else "Stop · ${share.viewers} watching"
    }
    RoundControl(Icons2.ScreenShare, label, if (on) TalkGreen else scheme.surfaceContainerHighest, if (on) Color.White else scheme.onSurface) {
        val ch = c.channel(s.channelId)
        if (on) share.stop()
        else if (ch != null && !c.can(ch, Permissions.STREAM)) c.notice = "You're not allowed to share your screen in this channel."
        else ask = true
    }
    if (ask) AppSheet({ ask = false }) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Share your screen", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Everyone who watches sees everything on your screen, including notifications, messages and passwords you type.",
                color = scheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Include the phone's sound", fontWeight = FontWeight.Medium)
                    Text("Music, videos and games. Some apps don't allow it.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                Switch(sound, { sound = it })
            }
            Button(
                onClick = {
                    ask = false
                    val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (sound && !ok) mic.launch(Manifest.permission.RECORD_AUDIO) else askAndroid()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Continue") }
        }
    }
}

/** Opens the soundboard. */
@Composable
internal fun SoundsControl(c: DiscordClient, s: VoiceManager.Status) {
    val scheme = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    RoundControl(Icons2.Sounds, "Soundboard", scheme.surfaceContainerHighest, scheme.onSurface) {
        val ch = c.channel(s.channelId)
        if (ch != null && !c.can(ch, Permissions.USE_SOUNDBOARD)) c.notice = "You're not allowed to use the soundboard in this channel." else open = true
    }
    if (open) AppSheet({ open = false }) {
        val board = c.soundboard
        LaunchedEffect(s.guildId) { board.load(s.guildId) }
        val groups = listOfNotNull(
            s.guildId?.let { g -> board.sounds[g]?.takeIf { it.isNotEmpty() }?.let { (c.guild(g)?.name ?: "This server") to it } },
            board.sounds[""]?.let { "Discord" to it },
        )
        LazyVerticalGrid(
            GridCells.Adaptive(140.dp), Modifier.fillMaxWidth().heightIn(max = 460.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (groups.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (board.failed) "Couldn't load the sounds. Close this and try again." else "Loading sounds…", Modifier.padding(8.dp), color = scheme.onSurfaceVariant)
            }
            for ((title, list) in groups) {
                item(key = "t$title", span = { GridItemSpan(maxLineSpan) }) {
                    Text(title, Modifier.padding(start = 4.dp, top = 8.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = scheme.primary)
                }
                items(list, key = { it.id }) { b ->
                    SoundTile(b) { c.chatAction("play that sound") { it.playSound(s.channelId, b.id, b.guildId) } }
                }
            }
        }
    }
}

@Composable
private fun SoundTile(b: BoardSound, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EmojiMark(b.emoji ?: "🔊", b.emojiId, 20)
            Text(b.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun EmojiMark(emoji: String, id: String?, size: Int) {
    if (id != null) AsyncImage(Cdn.emoji(id, false), contentDescription = emoji, modifier = Modifier.size(size.dp))
    else Text(emoji, fontSize = (size * 0.85f).sp)
}

/** The emoji that pops up on someone when they play a sound or react. */
@Composable
internal fun EffectBubble(c: DiscordClient, userId: String, modifier: Modifier) {
    val now = c.soundboard.effects[userId]
    val shown = rememberLast(now)
    AnimatedVisibility(
        now != null, modifier,
        enter = scaleIn(spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)) + fadeIn(), exit = scaleOut() + fadeOut(),
    ) {
        if (shown != null) EmojiMark(shown.emoji ?: "🔊", shown.emojiId, 32)
    }
}
