package io.github.idea90.cordial.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.VoiceState
import io.github.idea90.cordial.voice.VoiceManager
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal val TalkGreen = Color(0xFF23A55A)

private fun placeName(c: DiscordClient, s: VoiceManager.Status): String =
    c.channel(s.channelId)?.let { if (it.isDm) it.title else it.name } ?: "Voice"

private fun hasMic(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Runs [then] once Librecord may use the microphone, asking the first time. */
@Composable
internal fun rememberWithMic(c: DiscordClient, why: String, then: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val now by rememberUpdatedState(then)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) now() else c.notice = "Librecord needs the microphone to let you $why."
    }
    return { if (hasMic(context)) now() else ask.launch(Manifest.permission.RECORD_AUDIO) }
}

/** Mutes or unmutes you, asking for the microphone the first time. */
@Composable
private fun rememberMicToggle(c: DiscordClient): () -> Unit {
    val unmute = rememberWithMic(c, "talk") { c.voice.toggleMute(false) }
    // Deafened means muted too, whatever the mic setting.
    return { if (!c.voice.muted && !c.voice.deafened) c.voice.toggleMute(true) else unmute() }
}

/** Starts or answers a DM or group call with your mic on; without the permission you join muted. */
@Composable
internal fun rememberCallStarter(c: DiscordClient): (String) -> Unit {
    val context = LocalContext.current
    var waiting by rememberSaveable { mutableStateOf<String?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        waiting?.let { c.calls.start(it, openMic = granted) }
        waiting = null
    }
    return { id ->
        if (hasMic(context)) c.calls.start(id, openMic = true)
        else { waiting = id; ask.launch(Manifest.permission.RECORD_AUDIO) }
    }
}

/** A call coming in while you're using the app. */
@Composable
fun IncomingCallBar(c: DiscordClient, channelId: String, modifier: Modifier = Modifier) {
    val ch = c.channel(channelId)
    val start = rememberCallStarter(c)
    Surface(
        modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 84.dp).widthIn(max = 520.dp),
        shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 6.dp, shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ch?.recipients?.firstOrNull()?.let { Avatar(it, 44.dp) }
            Column(Modifier.weight(1f)) {
                Text(ch?.title ?: "Someone", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Incoming call", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SmallRound(Icons2.CallEnd, "Decline", MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError) { c.calls.decline(channelId) }
            SmallRound(Icons2.Call, "Answer", TalkGreen, Color.White) { start(channelId); c.voice.screenOpen = true }
        }
    }
}

@Composable
private fun SmallRound(icon: ImageVector, label: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = bg, modifier = Modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label, tint = fg) }
    }
}

/** The full-screen incoming call, also shown over the phone's lock screen. */
@Composable
fun IncomingCallScreen(c: DiscordClient, channelId: String, onAnswer: () -> Unit) {
    val ch = c.channel(channelId)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                ch?.recipients?.firstOrNull()?.let { RingingPulse(TalkGreen) { Avatar(it, 128.dp) } }
                Text(
                    ch?.title ?: "Someone", Modifier.padding(top = 24.dp), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text("Incoming Librecord call", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 32.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                RoundControl(Icons2.CallEnd, "Decline", MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError) { c.calls.decline(channelId) }
                RoundControl(Icons2.Call, "Answer", TalkGreen, Color.White, onClick = onAnswer)
            }
        }
    }
}

/** A small floating bar while you're in voice. Tap it for the full call screen. */
@Composable
fun VoiceBar(c: DiscordClient, modifier: Modifier = Modifier) {
    val s = rememberLast(c.voice.status) ?: return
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
                    SwapIcon(if (off) Icons2.MicOff else Icons2.Mic, if (off) "Unmute" else "Mute", LocalContentColor.current, 24.dp)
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
fun CallScreen(
    c: DiscordClient, onMinimize: () -> Unit = { c.voice.screenOpen = false },
    /** Open the call's chat, or someone's profile; null over the lock screen, where those stay hidden. */
    onChat: ((String) -> Unit)? = null, onProfile: ((userId: String, guildId: String?) -> Unit)? = null,
) {
    val s = rememberLast(c.voice.status) ?: return // still drawn while it slides away
    val me = c.me?.id
    var volumeFor by remember { mutableStateOf<String?>(null) }
    var showCode by remember { mutableStateOf(false) }
    BackHandler { onMinimize() }

    // You first, then everyone else by name.
    val people = c.voiceIn(s.channelId).sortedWith(
        compareBy<VoiceState> { it.userId != me }.thenBy { v -> c.user(v.userId)?.let { c.nameIn(s.guildId, it).lowercase() } ?: "" },
    )
    // People being called who haven't answered yet.
    val ringing = c.calls.ringing[s.channelId].orEmpty().filter { id -> id != me && people.none { it.userId == id } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onMinimize) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimize")
                }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(placeName(c, s), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    s.guildId?.let { c.guild(it) }?.let {
                        Text(it.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                CallTimer(c)
                if (s.encrypted) TextButton(onClick = { showCode = true }) {
                    Icon(Icons2.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Encrypted", Modifier.padding(start = 6.dp))
                }
                if (onChat != null) IconButton(onClick = { onChat(s.channelId) }) { Icon(Icons2.Chat, contentDescription = "Open chat") }
            }
            StatusLine(s, people.size, ringing.isNotEmpty())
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
                        Modifier.animateItem(),
                        c, s.guildId, v, mine,
                        // Your own switches, not Discord's echo of them, so they answer at once.
                        muted = if (mine) c.voice.muted || c.voice.deafened else v.selfMute,
                        deafened = if (mine) c.voice.deafened else v.selfDeaf,
                        talking = if (mine) c.voice.selfTalking else v.userId in c.voice.speaking,
                        onClick = if (!mine) ({ volumeFor = v.userId }) else if (onProfile != null && me != null) ({ onProfile(me, s.guildId) }) else null,
                    )
                }
                items(ringing, key = { "ring:$it" }) { id ->
                    val u = c.user(id)
                    Surface(Modifier.animateItem().fillMaxWidth().heightIn(min = 150.dp).alpha(0.7f), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            RingingPulse(TalkGreen) { if (u != null) Avatar(u, 76.dp) else Box(Modifier.size(76.dp)) }
                            Text(u?.let { c.nameIn(null, it) } ?: "Someone", Modifier.padding(top = 10.dp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Ringing…", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            if (s.phase == VoiceManager.Phase.CONNECTED && c.voice.settings.pushToTalk) TalkButton(c)
            if (s.phase == VoiceManager.Phase.CONNECTED) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                // Not over the lock screen.
                if (onChat != null) ShareControl(c, s)
                SoundsControl(c, s)
                OutputControl(c, true)
            }
            Controls(c, s)
        }
    }

    volumeFor?.let { id -> VolumeSheet(c, s.guildId, id, onProfile?.let { open -> { volumeFor = null; open(id, s.guildId) } }) { volumeFor = null } }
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
private fun StatusLine(s: VoiceManager.Status, people: Int, ringing: Boolean) {
    val busy = s.phase == VoiceManager.Phase.JOINING || s.phase == VoiceManager.Phase.CONNECTING
    val text = when {
        s.phase == VoiceManager.Phase.JOINING -> "Joining…"
        s.phase == VoiceManager.Phase.CONNECTING -> "Connecting…"
        s.error != null -> s.error
        s.phase == VoiceManager.Phase.FAILED -> "Couldn't connect"
        people <= 1 -> if (ringing) "Ringing…" else "You're the only one here"
        s.daveVersion > 0 && !s.encrypted -> "Setting up encryption…"
        else -> null
    }
    val shown = rememberLast(text)
    AnimatedVisibility(text != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), strokeWidth = 2.dp)
        Text(
            shown.orEmpty(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            color = if (s.error != null || s.phase == VoiceManager.Phase.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } }
}

/** One person: a green outline while they talk, and badges when they're muted or deafened. */
@Composable
private fun PersonTile(
    modifier: Modifier, c: DiscordClient, guildId: String?, v: VoiceState, mine: Boolean,
    muted: Boolean, deafened: Boolean, talking: Boolean, onClick: (() -> Unit)?,
) {
    val u = c.user(v.userId)
    val name = u?.let { c.nameIn(guildId, it) } ?: "Someone"
    val ring by animateColorAsState(if (talking && !muted) TalkGreen else Color.Transparent, label = "talking")
    val shape = RoundedCornerShape(20.dp)
    // Whoever talks grows a little.
    val size by animateFloatAsState(if (talking && !muted) 1.07f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "size")
    Surface(
        modifier.fillMaxWidth().heightIn(min = 150.dp).border(3.dp, ring, shape),
        shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            (if (onClick != null) Modifier.clickable(onClickLabel = if (mine) "Profile" else "Volume and profile", onClick = onClick) else Modifier).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.graphicsLayer { scaleX = size; scaleY = size }) {
                if (u != null) Avatar(u, 76.dp) else Box(Modifier.size(76.dp))
                EffectBubble(c, v.userId, Modifier.align(Alignment.TopEnd))
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val dim = MaterialTheme.colorScheme.onSurfaceVariant
                AnimatedVisibility(muted || deafened) { Icon(Icons2.MicOff, contentDescription = "Muted", tint = dim, modifier = Modifier.padding(end = 4.dp).size(16.dp)) }
                AnimatedVisibility(deafened) { Icon(Icons2.HeadsetOff, contentDescription = "Deafened", tint = dim, modifier = Modifier.padding(end = 4.dp).size(16.dp)) }
                Text(if (mine) "$name (you)" else name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Controls(c: DiscordClient, s: VoiceManager.Status) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp),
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
internal fun RoundControl(icon: ImageVector, label: String, bg: Color, fg: Color, enabled: Boolean = true, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "press")
    val fill by animateColorAsState(if (enabled) bg else bg.copy(alpha = 0.4f), label = "fill")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, enabled = enabled, shape = CircleShape, color = fill, interactionSource = touch, modifier = Modifier.size(64.dp).graphicsLayer { scaleX = scale; scaleY = scale }) {
            Box(contentAlignment = Alignment.Center) { SwapIcon(icon, label, fg, 28.dp) }
        }
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How loud one person is, for you only. */
@Composable
private fun VolumeSheet(c: DiscordClient, guildId: String?, userId: String, onProfile: (() -> Unit)?, onClose: () -> Unit) {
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
            if (onProfile != null) TextButton(onClick = onProfile) {
                Icon(Icons2.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("View profile", Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** How long you've been in the call. */
@Composable
private fun CallTimer(c: DiscordClient) {
    val since = c.voice.connectedAt ?: return
    val seconds by produceState(0L, since) {
        while (true) {
            value = (SystemClock.elapsedRealtime() - since) / 1000
            delay(1000)
        }
    }
    Text(DateUtils.formatElapsedTime(seconds), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Push to talk: your voice goes out only while this is held. */
@Composable
private fun TalkButton(c: DiscordClient) {
    val scheme = MaterialTheme.colorScheme
    val ready = !c.voice.muted && !c.voice.deafened
    var held by remember { mutableStateOf(false) }
    val fill by animateColorAsState(if (held) TalkGreen else scheme.surfaceContainerHighest, label = "talk")
    val scale by animateFloatAsState(if (held) 0.96f else 1f, spring(dampingRatio = 0.6f), label = "hold")
    // Leaving the screen lets go of the button.
    DisposableEffect(Unit) { onDispose { c.voice.holdingTalk = false } }
    LaunchedEffect(ready) { if (!ready) { held = false; c.voice.holdingTalk = false } }
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).heightIn(min = 72.dp).graphicsLayer { scaleX = scale; scaleY = scale }.pointerInput(ready) {
            if (ready) detectTapGestures(onPress = {
                held = true; c.voice.holdingTalk = true
                try { tryAwaitRelease() } finally { held = false; c.voice.holdingTalk = false }
            })
        },
        shape = RoundedCornerShape(24.dp), color = fill,
    ) {
        Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) {
            Text(
                if (!ready) "Unmute to use push to talk" else if (held) "Talking…" else "Hold to talk",
                fontWeight = FontWeight.SemiBold, color = if (held) Color.White else if (ready) scheme.onSurface else scheme.onSurfaceVariant,
            )
        }
    }
}

/** Where the sound comes out. With two choices a tap switches; with more it asks. */
@Composable
private fun OutputControl(c: DiscordClient, enabled: Boolean) {
    val v = c.voice
    var pick by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    RoundControl(outputIcon(v.output), v.output.label, scheme.surfaceContainerHighest, scheme.onSurface, enabled && v.outputs.size > 1) {
        if (v.outputs.size == 2) v.outputs.firstOrNull { it != v.output }?.let { v.chooseOutput(it) } else pick = true
    }
    if (pick) AppSheet({ pick = false }) {
        for (o in v.outputs) SheetItem(o.label, outputIcon(o), sub = if (o == v.output) "In use" else null) { v.chooseOutput(o); pick = false }
    }
}

private fun outputIcon(o: VoiceManager.Output) = when (o) {
    VoiceManager.Output.SPEAKER -> Icons2.Volume
    VoiceManager.Output.EARPIECE -> Icons2.Phone
    VoiceManager.Output.HEADSET -> Icons2.Headset
}

/** An icon that pops when it changes, like mute to unmute. */
@Composable
private fun SwapIcon(icon: ImageVector, label: String, tint: Color, size: Dp) {
    AnimatedContent(
        icon to label,
        transitionSpec = { (scaleIn(initialScale = 0.5f) + fadeIn()).togetherWith(scaleOut(targetScale = 0.5f) + fadeOut()) },
        contentKey = { it.first.name }, label = "icon",
    ) { (i, l) -> Icon(i, contentDescription = l, tint = tint, modifier = Modifier.size(size)) }
}
