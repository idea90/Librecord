package io.github.idea90.cordial.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Calls in DMs and groups: ringing people, and being rung. The audio itself is [VoiceManager]'s. Main thread only. */
class CallManager(
    private val scope: CoroutineScope,
    private val voice: VoiceManager,
    private val myId: () -> String?,
    /** User ids of everyone in a channel's call. */
    private val peopleIn: (String) -> List<String>,
    /** Asks Discord to ring everyone in the channel. */
    private val ring: (channelId: String) -> Unit,
    /** Asks Discord to stop ringing these people. */
    private val stopRinging: (channelId: String, users: List<String>) -> Unit,
    /** The channel ringing you now, or null when it stopped. */
    private val onIncoming: (String?) -> Unit,
) {
    /** Who is being rung, per channel with a call going on. */
    val ringing = mutableStateMapOf<String, Set<String>>()

    /** The channel that's calling you, until you answer, decline or it stops. */
    var incoming by mutableStateOf<String?>(null)
        private set

    /** Calls you declined or let ring out, so an update about them doesn't ring again. */
    private val dismissed = HashSet<String>()
    /** A call you're starting: ring once Discord has made it. */
    private var pendingRing: String? = null
    private var incomingTimeout: Job? = null
    private var ringback: Job? = null

    /** Calls everyone in a DM or group, or joins the call already going on there. */
    fun start(channelId: String, openMic: Boolean) {
        if (voice.status?.channelId == channelId && voice.status?.phase != VoiceManager.Phase.FAILED) return
        pendingRing = if (peopleIn(channelId).isEmpty()) channelId else null
        if (incoming == channelId) show(null)
        voice.join(null, channelId, openMic)
    }

    fun decline(channelId: String) {
        dismissed.add(channelId)
        if (incoming == channelId) show(null)
        myId()?.let { stopRinging(channelId, listOf(it)) }
    }

    /** A call was created or changed. */
    fun onCall(channelId: String, rung: Set<String>) {
        ringing[channelId] = rung
        val here = voice.status?.channelId == channelId
        if (pendingRing == channelId) {
            pendingRing = null
            if (here) { ring(channelId); waitForAnswer(channelId) }
        }
        if (myId() in rung && !here) {
            if (channelId !in dismissed && incoming == null) show(channelId)
        } else {
            dismissed.remove(channelId)
            if (incoming == channelId) show(null)
        }
    }

    fun onCallEnded(channelId: String) {
        ringing.remove(channelId)
        dismissed.remove(channelId)
        if (incoming == channelId) show(null)
    }

    /** Signed out, or a fresh connection: what we knew may be out of date. */
    fun reset() {
        ringing.clear()
        dismissed.clear()
        pendingRing = null
        if (incoming != null) show(null)
    }

    private fun show(channelId: String?) {
        incoming = channelId
        onIncoming(channelId)
        incomingTimeout?.cancel()
        if (channelId != null) incomingTimeout = scope.launch {
            delay(RING_MS)
            if (incoming == channelId) { dismissed.add(channelId); show(null) }
        }
    }

    /** Plays the ringing tone until someone answers, everyone declines, you leave, or it rings out. */
    private fun waitForAnswer(channelId: String) {
        ringback?.cancel()
        ringback = scope.launch {
            val end = System.currentTimeMillis() + RING_MS
            var rang = false
            while (System.currentTimeMillis() < end) {
                delay(if (rang) 3000 else 1000)
                if (voice.status?.channelId != channelId || peopleIn(channelId).any { it != myId() }) return@launch
                val waiting = ringing[channelId].orEmpty() - setOfNotNull(myId())
                if (waiting.isNotEmpty()) {
                    rang = true
                    if (!voice.deafened) CallSounds.play(CallSounds.Sound.RINGBACK)
                } else if (rang) return@launch
            }
            val waiting = ringing[channelId].orEmpty() - setOfNotNull(myId())
            if (waiting.isNotEmpty()) stopRinging(channelId, waiting.toList())
        }
    }

    private companion object {
        /** How long a call rings before it counts as missed. */
        const val RING_MS = 45_000L
    }
}
