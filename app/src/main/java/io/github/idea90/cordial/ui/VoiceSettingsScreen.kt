package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.voice.MicTest
import io.github.idea90.cordial.voice.VoiceSettings
import kotlinx.coroutines.delay
import kotlin.math.log10
import kotlin.math.roundToInt

/** Settings for calls and voice channels. */
@Composable
fun VoiceSettingsScreen(c: DiscordClient) {
    val s = c.voice.settings
    SettingsPage("Voice & calls") {
        item {
            SettingsGroup("Microphone") {
                NiceSwitch(
                    Icons2.Mic, "Push to talk",
                    if (s.pushToTalk) "Hold the button on the call screen to talk." else "Off. Your voice is sent whenever you speak.",
                    s.pushToTalk, SetTone.Primary,
                ) { s.setPushToTalk(it) }
                MicPanel(c, s)
            }
        }
        item {
            SettingsGroup("Sounds") {
                NiceSwitch(
                    Icons2.Volume, "Call sounds", "When someone joins or leaves, and when you mute or unmute.",
                    s.sounds, SetTone.Secondary,
                ) { s.setSounds(it) }
                NiceSwitch(Icons2.Sounds, "Hear the soundboard", "Sounds people play in the call. Yours too.", s.soundboard, SetTone.Secondary) { s.setSoundboard(it) }
            }
        }
    }
}

/** The level meter, sensitivity and test recording. */
@Composable
private fun MicPanel(c: DiscordClient, s: VoiceSettings) {
    val scheme = MaterialTheme.colorScheme
    val test = remember { MicTest(s) }
    DisposableEffect(test) { onDispose { test.close() } }
    // Never keep listening after you leave the app.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { test.close() }
    val start = rememberWithMic(c, "test it") { if (!test.start()) c.notice = "Couldn't open the microphone." }
    val recording = test.phase == MicTest.Phase.RECORDING
    val inCall = c.voice.status != null
    var db by remember { mutableFloatStateOf(VoiceSettings.FLOOR) }
    LaunchedEffect(recording) {
        while (recording) {
            db = if (test.level > 0f) 20 * log10(test.level) else VoiceSettings.FLOOR
            delay(50)
        }
        db = VoiceSettings.FLOOR
    }
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!s.pushToTalk) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sensitivity", fontWeight = FontWeight.Medium)
                    Text(
                        "Sound louder than ${s.threshold.roundToInt()} dB is sent. Slide left if quiet words get cut off.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
                if (s.threshold != VoiceSettings.DEFAULT_THRESHOLD) TextButton(onClick = { s.setThreshold(VoiceSettings.DEFAULT_THRESHOLD) }) { Text("Reset") }
            }
            Slider(s.threshold, { s.setThreshold(it) }, valueRange = VoiceSettings.FLOOR..0f)
        }
        // The same scale as the slider above, so the two line up.
        Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(scheme.surfaceContainerHighest)) {
            val sent = s.pushToTalk || db > s.threshold
            Box(
                Modifier.fillMaxWidth(((db - VoiceSettings.FLOOR) / -VoiceSettings.FLOOR).coerceIn(0f, 1f)).fillMaxHeight()
                    .background(if (sent) TalkGreen else scheme.outline)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Button(
                onClick = { if (recording) test.stopRecording() else if (test.phase == MicTest.Phase.PLAYING) test.close() else start() },
                enabled = !inCall,
            ) {
                Text(when (test.phase) { MicTest.Phase.IDLE -> "Test mic"; MicTest.Phase.RECORDING -> "Play it back"; MicTest.Phase.PLAYING -> "Stop" })
            }
            Text(
                when {
                    inCall -> "Leave the call to test your mic."
                    recording -> "Say something. It stops after 10 seconds."
                    test.phase == MicTest.Phase.PLAYING -> "This is how you sound."
                    test.heard == false -> "Nothing was loud enough to send. Try a lower sensitivity."
                    else -> "Record yourself and hear how you sound to others. It stays on your phone."
                },
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
        }
    }
}
