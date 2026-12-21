package io.github.idea90.cordial.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.voice.VoiceManager

/** A small floating bar while you're in voice: where, how it's going, and a way out. */
@Composable
fun VoiceBar(c: DiscordClient, modifier: Modifier = Modifier) {
    val s = c.voice.status ?: return
    val ch = c.channel(s.channelId)
    val where = ch?.let { if (it.isDm) it.title else it.name } ?: "Voice"
    val (line, color) = when (s.phase) {
        VoiceManager.Phase.JOINING -> "Joining…" to MaterialTheme.colorScheme.onSurfaceVariant
        VoiceManager.Phase.CONNECTING -> "Connecting…" to MaterialTheme.colorScheme.onSurfaceVariant
        VoiceManager.Phase.CONNECTED -> when {
            s.encrypted -> "End-to-end encrypted · ${s.groupSize} in call" +
                (s.privacyCode?.let { " · code ${it.chunked(5).joinToString(" ")}" } ?: "")
            s.daveVersion > 0 && s.others == 0 -> "Connected · encryption starts when someone joins"
            s.daveVersion > 0 -> "Connected · setting up encryption…"
            else -> "Connected"
        } to MaterialTheme.colorScheme.primary
        VoiceManager.Phase.FAILED -> (s.error ?: "Couldn't connect") to MaterialTheme.colorScheme.error
    }
    Surface(
        modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 84.dp).widthIn(max = 520.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (s.phase == VoiceManager.Phase.JOINING || s.phase == VoiceManager.Phase.CONNECTING) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons2.Volume, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(where, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (s.phase == VoiceManager.Phase.CONNECTED) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val askMic = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                ) { granted -> if (granted) c.voice.toggleMute(false) else c.notice = "Librecord needs the microphone to let you talk." }
                TextButton(onClick = {
                    when {
                        !c.voice.muted && !c.voice.deafened -> c.voice.toggleMute(true)
                        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED -> c.voice.toggleMute(false)
                        else -> askMic.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                }) {
                    // Deafened means muted too, whatever the mic setting.
                    Text(if (c.voice.muted || c.voice.deafened) "Unmute" else "Mute")
                }
                TextButton(onClick = { c.voice.toggleDeafen(!c.voice.deafened) }) {
                    Text(if (c.voice.deafened) "Undeafen" else "Deafen")
                }
            }
            TextButton(onClick = { c.voice.leave() }) {
                Text(if (s.phase == VoiceManager.Phase.FAILED) "Close" else "Leave", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
