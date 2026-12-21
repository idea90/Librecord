package io.github.idea90.cordial.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.VoiceState
import io.github.idea90.cordial.voice.VoiceManager
import kotlin.math.roundToInt

private val TalkGreen = Color(0xFF23A55A)

private fun placeName(c: DiscordClient, s: VoiceManager.Status): String =
    c.channel(s.channelId)?.let { if (it.isDm) it.title else it.name } ?: "Voice"

/** Mutes or unmutes you, asking for the microphone the first time. */
@Composable
private fun rememberMicToggle(c: DiscordClient): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) c.voice.toggleMute(false) else c.notice = "Librecord needs the microphone to let you talk."
    }
    return {
        when {
            // Deafened means muted too, whatever the mic setting.
            !c.voice.muted && !c.voice.deafened -> c.voice.toggleMute(true)
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ->
                c.voice.toggleMute(false)
            else -> ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

/** A small floating bar while you're in voice. Tap it for the full call screen. */
@Composable
fun VoiceBar(c: DiscordClient, modifier: Modifier = Modifier) {
    val s = c.voice.status ?: return
    val connected = s.phase == VoiceManager.Phase.CONNECTED
    val failed = s.phase == VoiceManager.Phase.FAILED
    val line = when (s.phase) {
        VoiceManager.Phase.JOINING -> "Joining…"
        VoiceManager.Phase.CONNECTING -> "Connecting…"
        VoiceManager.Phase.CONNECTED -> s.error ?: "In voice · tap to open"
        VoiceManager.Phase.FAILED -> s.error ?: "Couldn't connect"
    }
    val color = when {
        s.error != null || failed -> MaterialTheme.colorScheme.error
        connected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = { c.voice.screenOpen = true },
        modifier = modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 84.dp).widthIn(max = 520.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (connected || failed) Icon(Icons2.Volume, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            else CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(placeName(c, s), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (connected) {
                val off = c.voice.muted || c.voice.deafened
                IconButton(onClick = rememberMicToggle(c)) {
                    Icon(if (off) Icons2.MicOff else Icons2.Mic, contentDescription = if (off) "Unmute" else "Mute")
                }
            }
            IconButton(onClick = { c.voice.leave() }) {
                Icon(Icons2.CallEnd, contentDescription = if (failed) "Close" else "Leave", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** The full call screen: everyone in the call, who's talking, and your controls. */
@Composable
fun CallScreen(c: DiscordClient) {
    val s = c.voice.status ?: return
    val me = c.me?.id
    var volumeFor by remember { mutableStateOf<String?>(null) }
    var showCode by remember { mutableStateOf(false) }
    BackHandler { c.voice.screenOpen = false }

    // You first, then everyone else by name.
    val people = c.voiceIn(s.channelId).sortedWith(
        compareBy<VoiceState> { it.userId != me }.thenBy { v -> c.user(v.userId)?.let { c.nameIn(s.guildId, it).lowercase() } ?: "" },
    )
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { c.voice.screenOpen = false }) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimize")
                }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(placeName(c, s), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    s.guildId?.let { c.guild(it) }?.let {
                        Text(it.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (s.encrypted) TextButton(onClick = { showCode = true }) {
                    Icon(Icons2.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Encrypted", Modifier.padding(start = 6.dp))
                }
            }
            StatusLine(s, people.size)
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp),
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(people, key = { it.userId }) { v ->
                    val mine = v.userId == me
                    PersonTile(
                        c, s.guildId, v, mine,
                        // Your own switches, not Discord's echo of them, so they answer at once.
                        muted = if (mine) c.voice.muted || c.voice.deafened else v.selfMute,
                        deafened = if (mine) c.voice.deafened else v.selfDeaf,
                        talking = if (mine) c.voice.selfTalking else v.userId in c.voice.speaking,
                        onClick = if (mine) null else ({ volumeFor = v.userId }),
                    )
                }
            }
            Controls(c, s)
        }
    }

    volumeFor?.let { id -> VolumeSheet(c, s.guildId, id) { volumeFor = null } }
    if (showCode) AppSheet({ showCode = false }) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("End-to-end encrypted", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Only the ${s.groupSize} people in this call can hear it. Everyone should see the same code:", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                s.privacyCode?.chunked(5)?.joinToString("  ") ?: "Not ready yet",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** How the connection is doing, shown only when there's something to say. */
@Composable
private fun StatusLine(s: VoiceManager.Status, people: Int) {
    val busy = s.phase == VoiceManager.Phase.JOINING || s.phase == VoiceManager.Phase.CONNECTING
    val text = when {
        s.phase == VoiceManager.Phase.JOINING -> "Joining…"
        s.phase == VoiceManager.Phase.CONNECTING -> "Connecting…"
        s.error != null -> s.error
        s.phase == VoiceManager.Phase.FAILED -> "Couldn't connect"
        people <= 1 -> "You're the only one here"
        s.daveVersion > 0 && !s.encrypted -> "Setting up encryption…"
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), strokeWidth = 2.dp)
        Text(
            text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            color = if (s.error != null || s.phase == VoiceManager.Phase.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One person: a green outline while they talk, and badges when they're muted or deafened. */
@Composable
private fun PersonTile(
    c: DiscordClient, guildId: String?, v: VoiceState, mine: Boolean,
    muted: Boolean, deafened: Boolean, talking: Boolean, onClick: (() -> Unit)?,
) {
    val u = c.user(v.userId)
    val name = u?.let { c.nameIn(guildId, it) } ?: "Someone"
    val ring by animateColorAsState(if (talking && !muted) TalkGreen else Color.Transparent, label = "talking")
    val shape = RoundedCornerShape(20.dp)
    Surface(
        Modifier.fillMaxWidth().heightIn(min = 150.dp).border(3.dp, ring, shape),
        shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            (if (onClick != null) Modifier.clickable(onClickLabel = "Change volume", onClick = onClick) else Modifier).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            if (u != null) Avatar(u, 76.dp) else Box(Modifier.size(76.dp))
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val dim = MaterialTheme.colorScheme.onSurfaceVariant
                if (muted || deafened) Icon(Icons2.MicOff, contentDescription = "Muted", tint = dim, modifier = Modifier.padding(end = 4.dp).size(16.dp))
                if (deafened) Icon(Icons2.HeadsetOff, contentDescription = "Deafened", tint = dim, modifier = Modifier.padding(end = 4.dp).size(16.dp))
                Text(if (mine) "$name (you)" else name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Controls(c: DiscordClient, s: VoiceManager.Status) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        if (s.phase == VoiceManager.Phase.FAILED) {
            RoundControl(Icons2.Replay, "Try again", scheme.primary, scheme.onPrimary) { c.voice.join(s.guildId, s.channelId) }
            RoundControl(Icons2.CallEnd, "Close", scheme.error, scheme.onError) { c.voice.leave() }
            return@Row
        }
        val connected = s.phase == VoiceManager.Phase.CONNECTED
        val mute = rememberMicToggle(c)
        val off = c.voice.muted || c.voice.deafened
        val deaf = c.voice.deafened
        RoundControl(
            if (off) Icons2.MicOff else Icons2.Mic, if (off) "Unmute" else "Mute",
            if (off) scheme.surfaceContainerHighest else scheme.primary, if (off) scheme.onSurface else scheme.onPrimary, connected, mute,
        )
        RoundControl(
            if (deaf) Icons2.HeadsetOff else Icons2.Headset, if (deaf) "Undeafen" else "Deafen",
            if (deaf) scheme.primary else scheme.surfaceContainerHighest, if (deaf) scheme.onPrimary else scheme.onSurface, connected,
        ) { c.voice.toggleDeafen(!deaf) }
        RoundControl(Icons2.CallEnd, "Leave", scheme.error, scheme.onError) { c.voice.leave() }
    }
}

@Composable
private fun RoundControl(icon: ImageVector, label: String, bg: Color, fg: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, enabled = enabled, shape = CircleShape, color = if (enabled) bg else bg.copy(alpha = 0.4f), modifier = Modifier.size(64.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(28.dp)) }
        }
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How loud one person is, for you only. */
@Composable
private fun VolumeSheet(c: DiscordClient, guildId: String?, userId: String, onClose: () -> Unit) {
    val name = c.user(userId)?.let { c.nameIn(guildId, it) } ?: "Someone"
    var volume by remember(userId) { mutableFloatStateOf(c.voice.volumeOf(userId)) }
    AppSheet(onClose) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Volume for you only: ${(volume * 100).roundToInt()}%", Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(volume, { volume = it; c.voice.setVolume(userId, it) }, valueRange = 0f..2f, modifier = Modifier.weight(1f))
                TextButton(onClick = { volume = 1f; c.voice.setVolume(userId, 1f) }) { Text("Reset") }
            }
        }
    }
}
