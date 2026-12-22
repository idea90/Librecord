package io.github.idea90.cordial.voice

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/**
 * Joining and leaving voice. Asks Discord's main connection to join (op 4), waits for both
 * answers it sends back (our voice session id, then the voice server and its token), and opens a
 * [VoiceConnection] to that server.
 */
class VoiceManager(
    context: Context,
    private val sendGatewayOp: (op: Int, d: JSONObject) -> Unit,
    private val myId: () -> String?,
    private val userAgent: String,
    /** A channel's name for the "In voice" notification. */
    private val channelName: (String) -> String? = { null },
    /** Shows a message to the user. */
    private val say: (String) -> Unit = {},
) {
    enum class Phase { JOINING, CONNECTING, CONNECTED, FAILED }

    /** Where you are in voice, for the UI. Null when not in voice. */
    data class Status(
        val guildId: String?,
        val channelId: String,
        val phase: Phase,
        val error: String? = null,
        val mode: String? = null,
        val daveVersion: Int = 0,
        /** True once audio is end-to-end encrypted with everyone in the call. */
        val encrypted: Boolean = false,
        /** People in the encrypted group, you included. */
        val groupSize: Int = 0,
        /** The call's privacy code, the same for everyone in it. */
        val privacyCode: String? = null,
        /** Other people connected to the call. */
        val others: Int = 0,
    )

    var status by mutableStateOf<Status?>(null)
        private set

    private val appContext: Context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var sessionId: String? = null
    private var server: Pair<String, String>? = null // endpoint, token
    private var conn: VoiceConnection? = null
    /** You join muted: the mic opens only when you choose to talk. */
    private var selfMute = true
    private var selfDeaf = false

    // ---- For the call screen ----

    /** Whether the full call screen is showing (else the small voice bar). */
    var screenOpen by mutableStateOf(false)

    /** User ids of the other people talking right now. */
    var speaking by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Whether your own mic is picking up talk right now. */
    var selfTalking by mutableStateOf(false)
        private set

    val settings = VoiceSettings(appContext)

    /** Sharing your screen in this call. */
    val share: ScreenShare = ScreenShare(
        appContext, sendGatewayOp, myId, userAgent, sessionId = { sessionId }, say = say, changed = { updateService() },
    )

    /** Silences the soundboard; set by its owner. */
    var onQuiet: () -> Unit = {}

    /** Push to talk: whether you're holding the button. */
    @Volatile var holdingTalk = false

    /** When you got into this call ([SystemClock.elapsedRealtime]), for the timer. */
    var connectedAt by mutableStateOf<Long?>(null)
        private set

    private fun sound(s: CallSounds.Sound) { if (settings.sounds) CallSounds.play(s) }

    /** Someone else came into ([joined]) or left the call you're in. */
    fun othersChanged(joined: Boolean) {
        if (status?.phase == Phase.CONNECTED && !deafened) sound(if (joined) CallSounds.Sound.JOIN else CallSounds.Sound.LEAVE)
    }

    private val volumePrefs = appContext.getSharedPreferences("voice_volumes", Context.MODE_PRIVATE)

    /** How loud you've set someone, 0f (silent) to 2f (double); 1f unless changed. */
    fun volumeOf(userId: String): Float = volumePrefs.getFloat(userId, 1f)

    /** Sets how loud someone is for you only. Remembered for later calls. */
    fun setVolume(userId: String, volume: Float) {
        volumePrefs.edit().putFloat(userId, volume).apply()
        userId.toLongOrNull()?.let { conn?.audio?.setVolume(it, volume) }
    }

    /** On the main thread, about every 100 ms: who's loud enough to count as talking. */
    private fun onLevels(levels: Map<Long, Float>) {
        val now = levels.filterValues { it > TALK_LEVEL }.keys.mapTo(HashSet()) { it.toString() }
        if (now != speaking) speaking = now
    }

    /**
     * Joins a voice channel ([guildId] null for a DM or group call). Leaves any other first. You
     * join muted unless [openMic], which needs the microphone permission.
     */
    fun join(guildId: String?, channelId: String, openMic: Boolean = false) {
        if (status?.channelId == channelId && status?.phase != Phase.FAILED) return
        share.stop()
        onQuiet()
        closeConnection()
        sessionId = null
        server = null
        selfMute = !openMic
        muted = selfMute
        selfDeaf = false
        deafened = false
        connectedAt = null
        status = Status(guildId, channelId, Phase.JOINING)
        // Call mode before any playback starts, so sound and echo cancellation are set up right.
        routeAudio(true)
        VoiceService.update(appContext, where(status!!), micOn = false)
        sendGatewayOp(4, stateOp(guildId, channelId))
        // Discord answers within a second or two; give up if it doesn't.
        val target = channelId
        main.postDelayed({
            if (status?.channelId == target && status?.phase == Phase.JOINING) {
                status = status?.copy(phase = Phase.FAILED, error = "Discord didn't answer. You may not be allowed to join.")
                sendGatewayOp(4, stateOp(guildId, null))
            }
        }, 15_000)
    }

    /** Whether you've turned off everyone's sound (others see you deafened). */
    var deafened by mutableStateOf(false)
        private set

    /** Whether your microphone is off. You join muted; unmuting needs the microphone permission. */
    var muted by mutableStateOf(true)
        private set

    /** Deafening also mutes you, like Discord; undeafening puts your mic back how it was. */
    fun toggleDeafen(on: Boolean) {
        selfDeaf = on
        deafened = on
        conn?.audio?.deafened = on
        if (on) onQuiet()
        sound(if (on) CallSounds.Sound.MUTE else CallSounds.Sound.UNMUTE)
        applyMic()
        sendState()
    }

    /** Turns your microphone on or off. Check the RECORD_AUDIO permission before unmuting. */
    fun toggleMute(on: Boolean) {
        selfMute = on
        muted = on
        // A fresh try: forget an earlier "couldn't open the microphone".
        status?.let { if (it.phase == Phase.CONNECTED && it.error != null) status = it.copy(error = null) }
        if (!on && selfDeaf) { selfDeaf = false; deafened = false; conn?.audio?.deafened = false }
        sound(if (on) CallSounds.Sound.MUTE else CallSounds.Sound.UNMUTE)
        applyMic()
        sendState()
    }

    private fun sendState() {
        val s = status ?: return
        if (s.phase != Phase.FAILED) sendGatewayOp(4, stateOp(s.guildId, s.channelId))
    }

    fun leave() {
        val s = status ?: return
        ended()
        status = null
        sendGatewayOp(4, stateOp(s.guildId, null))
    }

    // ---- Your microphone ----

    /** The connection your voice goes to, once it's fully connected. */
    @Volatile private var live: VoiceConnection? = null
    private var mic: MicSession? = null
    /** Ends mic sessions one after another, off the main thread (it sends over the network). */
    private val micEnder = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "voice-mic-end").apply { isDaemon = true } }

    /**
     * One stretch of the mic being open: its own recorder, encoder and "talking" state, so a frame
     * captured just as you mute can never send anything or leak an encoder.
     */
    private inner class MicSession(private val to: VoiceConnection) {
        private var active = true
        private var encoder = 0L
        private var talking = false
        /** What the call screen was last told. */
        private var shown = false
        private val out = ByteArray(1500)
        val input: AudioIn = AudioIn(::frame)

        /** Each 20 ms of mic audio, on the capture thread: encode and send while you're talking. */
        private fun frame(pcm: ShortArray, loud: Boolean) = synchronized(this) {
            if (!active) return@synchronized
            input.threshold = settings.threshold
            val speaking = if (settings.pushToTalk) holdingTalk else loud
            if (speaking != shown) {
                shown = speaking
                main.post { if (mic === this) selfTalking = speaking }
            }
            if (speaking) {
                if (encoder == 0L) encoder = runCatching { Opus.encoderNew(BITRATE) }.getOrDefault(0L)
                if (encoder == 0L) return@synchronized
                val n = runCatching { Opus.encode(encoder, pcm, out) }.getOrDefault(-1)
                if (n > 0) {
                    to.sendOpus(out.copyOf(n))
                    talking = true
                }
            } else if (talking) {
                to.stopTalking()
                talking = false
            }
        }

        /** Closes the mic now; the last "stopped talking" goes out and the encoder is freed after. */
        fun end() {
            input.close()
            micEnder.execute {
                synchronized(this) {
                    active = false
                    if (talking) runCatching { to.stopTalking() }
                    talking = false
                    if (encoder != 0L) { runCatching { Opus.encoderFree(encoder) }; encoder = 0L }
                }
            }
        }
    }

    /** Opens the mic while you're connected, unmuted and not deafened; closes it otherwise. */
    private fun applyMic() {
        val c = live
        val want = !selfMute && !selfDeaf && c != null
        if (want && mic == null) {
            val m = MicSession(c!!)
            if (m.input.start()) {
                mic = m
            } else {
                m.end()
                // No permission, or the mic is busy: stay muted and say so.
                selfMute = true
                muted = true
                status = status?.copy(error = "Couldn't open the microphone.")
                sendState()
            }
        } else if (!want && mic != null) {
            mic?.end()
            selfTalking = false
            mic = null
        }
        updateService()
    }

    // ---- Where the sound goes ----

    enum class Output(val label: String) { SPEAKER("Speaker"), EARPIECE("Phone"), HEADSET("Headset") }

    /** Where sound can go right now, and where it goes. */
    var outputs by mutableStateOf<List<Output>>(emptyList())
        private set
    var output by mutableStateOf(Output.SPEAKER)
        private set

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var routed = false
    /** What you picked in this call; null follows the headset, else the loudspeaker. */
    private var chosen: Output? = null

    /** Turns the screen off while the phone is at your ear, so your cheek can't press anything. */
    private val nearEar: PowerManager.WakeLock? = context.getSystemService(PowerManager::class.java)?.let { pm ->
        if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
            pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "librecord:call").apply { setReferenceCounted(false) }
        else null
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            // A headset you just connected takes over, like in any phone app.
            if (Output.HEADSET !in outputs && added.any { it.isSink && it.type in HEADSETS }) chosen = null
            refreshRoute()
        }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refreshRoute()
        private fun refreshRoute() {
            applyRoute()
            // Bluetooth is listed for calls a moment after it connects.
            main.postDelayed({ applyRoute() }, 800)
        }
    }

    /** Sends the call's sound somewhere else, until the call ends or a headset is connected. */
    fun chooseOutput(o: Output) {
        chosen = o
        applyRoute()
    }

    /**
     * Puts the phone in call mode, so the mic's echo cancellation works and the volume keys set the
     * call volume. Sound goes to a headset when one is connected, else to the loudspeaker.
     */
    private fun routeAudio(on: Boolean) {
        val am = audioManager ?: return
        if (on == routed) return
        routed = on
        runCatching {
            if (on) {
                chosen = null
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                applyRoute()
                am.registerAudioDeviceCallback(devices, main)
            } else {
                am.unregisterAudioDeviceCallback(devices)
                if (nearEar?.isHeld == true) nearEar.release()
                if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
                else @Suppress("DEPRECATION") { am.isSpeakerphoneOn = false; am.stopBluetoothSco() }
                am.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    private fun kindOf(d: AudioDeviceInfo): Output? = when (d.type) {
        in HEADSETS -> Output.HEADSET
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Output.SPEAKER
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> Output.EARPIECE
        else -> null
    }

    private fun applyRoute() {
        val am = audioManager ?: return
        if (!routed) return
        runCatching {
            val all = if (Build.VERSION.SDK_INT >= 31) am.availableCommunicationDevices else am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            val have = all.mapNotNull { kindOf(it) }.toSet()
            outputs = Output.entries.filter { it in have }
            val to = chosen?.takeIf { it in have } ?: Output.HEADSET.takeIf { it in have } ?: Output.SPEAKER
            val device = all.firstOrNull { kindOf(it) == to }
            if (Build.VERSION.SDK_INT >= 31) {
                if (device != null && am.communicationDevice?.id != device.id) am.setCommunicationDevice(device)
            } else {
                @Suppress("DEPRECATION")
                if (to == Output.HEADSET && device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) am.startBluetoothSco() else am.stopBluetoothSco()
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = to == Output.SPEAKER
            }
            output = to
            if (to == Output.EARPIECE) nearEar?.acquire(6 * 60 * 60 * 1000L)
            else if (nearEar?.isHeld == true) nearEar.release()
        }
    }

    private fun stateOp(guildId: String?, channelId: String?) = JSONObject()
        .put("guild_id", guildId ?: JSONObject.NULL)
        .put("channel_id", channelId ?: JSONObject.NULL)
        .put("self_mute", selfMute)
        .put("self_deaf", selfDeaf)
        .put("self_video", false)

    /** From the main connection; call on the main thread. */
    fun onVoiceStateUpdate(d: JSONObject) {
        if (d.optString("user_id") != myId()) return
        val s = status ?: return
        val ch = d.optString("channel_id").takeIf { d.has("channel_id") && !d.isNull("channel_id") }
        when {
            // Disconnected by someone else, or from another device.
            ch == null -> if (s.phase != Phase.JOINING) { ended(); status = null }
            // Moved to another channel: the server sends a new voice server too.
            ch != s.channelId -> {
                share.stop()
                onQuiet()
                closeConnection()
                server = null
                status = s.copy(channelId = ch, phase = Phase.JOINING, error = null)
            }
        }
        sessionId = d.optString("session_id").ifBlank { null } ?: sessionId
        tryConnect()
    }

    /** From the main connection; call on the main thread. */
    fun onVoiceServerUpdate(d: JSONObject) {
        val s = status ?: return
        val endpoint = d.optString("endpoint").takeIf { !d.isNull("endpoint") && it.isNotBlank() }
        // A null endpoint means the server is being moved; a new update follows.
        if (endpoint == null) { closeConnection(); server = null; status = s.copy(phase = Phase.JOINING); return }
        closeConnection()
        server = endpoint to d.optString("token")
        tryConnect()
    }

    private fun tryConnect() {
        val s = status ?: return
        val sid = sessionId ?: return
        val (endpoint, token) = server ?: return
        val me = myId() ?: return
        if (conn != null) return
        status = s.copy(phase = Phase.CONNECTING, error = null)
        var self: VoiceConnection? = null
        val c = VoiceConnection(
            endpoint = endpoint,
            serverId = s.guildId ?: s.channelId,
            channelId = s.channelId,
            userId = me,
            sessionId = sid,
            token = token,
            userAgent = userAgent,
            // Ignore a connection that was already replaced.
            onState = { st -> main.post { if (self != null && conn === self) onConnState(st) } },
            onDave = { _, _, _ -> main.post { if (conn === self) refreshE2ee() } },
        )
        // Fresh playback per connection; it is closed with it.
        c.audio = AudioOut(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION).also { a ->
            a.deafened = selfDeaf
            for ((id, v) in volumePrefs.all) if (v is Float) id.toLongOrNull()?.let { a.setVolume(it, v) }
            a.onLevels = { l -> main.post { if (self != null && conn === self) onLevels(l) } }
            a.start()
        }
        self = c
        conn = c
        c.connect()
    }

    private fun onConnState(st: VoiceConnection.State) {
        val s = status ?: return
        when (st) {
            is VoiceConnection.State.Connecting -> status = s.copy(phase = Phase.CONNECTING)
            is VoiceConnection.State.Connected -> {
                status = s.copy(phase = Phase.CONNECTED, mode = st.mode, daveVersion = st.daveVersion, error = null)
                live = conn
                if (connectedAt == null) {
                    connectedAt = SystemClock.elapsedRealtime()
                    sound(CallSounds.Sound.JOIN)
                }
                routeAudio(true)
                applyMic()
            }
            is VoiceConnection.State.Closed -> {
                share.stop()
                closeConnection()
                status = s.copy(phase = Phase.FAILED, error = st.reason)
            }
        }
    }

    /** Reads the encryption state after each DAVE message. */
    private fun refreshE2ee() {
        val s = status ?: return
        val e = conn?.e2ee ?: return
        status = s.copy(encrypted = e.active, groupSize = e.memberCount, privacyCode = e.privacyCode, others = conn?.connected?.size ?: 0)
    }

    /** Closes the voice server connection (when leaving, failing, or moving servers). Call mode stays. */
    private fun closeConnection() {
        mic?.end()
        selfTalking = false
        speaking = emptySet()
        mic = null
        live = null
        conn?.let { c -> c.close(); runCatching { c.audio?.close() } }
        conn = null
    }

    /** Fully out of voice: back to normal audio and no notification. */
    private fun ended() {
        share.stop(ending = true)
        onQuiet()
        closeConnection()
        holdingTalk = false
        connectedAt = null
        routeAudio(false)
        VoiceService.update(appContext, null, micOn = false)
        screenOpen = false
    }

    private fun updateService() = VoiceService.update(appContext, status?.let { where(it) }, micOn = mic != null)

    private fun where(s: Status): String = channelName(s.channelId) ?: "Voice"

    private companion object {
        /** Discord's default voice bitrate. */
        const val BITRATE = 64_000
        /** Loudness (0..1) above which someone shows as talking: about -40 dB. */
        const val TALK_LEVEL = 0.01f
        val HEADSETS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }
}
