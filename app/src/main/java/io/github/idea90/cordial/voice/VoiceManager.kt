package io.github.idea90.cordial.voice

import android.os.Handler
import android.os.Looper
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
    private val sendGatewayOp: (op: Int, d: JSONObject) -> Unit,
    private val myId: () -> String?,
    private val userAgent: String,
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

    private val main = Handler(Looper.getMainLooper())
    private var sessionId: String? = null
    private var server: Pair<String, String>? = null // endpoint, token
    private var conn: VoiceConnection? = null
    /** Muted until the microphone works (stage 5), so nobody waits on silence. */
    private var selfMute = true
    private var selfDeaf = false

    /** Joins a voice channel ([guildId] null for a DM or group call). Leaves any other first. */
    fun join(guildId: String?, channelId: String) {
        if (status?.channelId == channelId && status?.phase != Phase.FAILED) return
        closeConnection()
        sessionId = null
        server = null
        status = Status(guildId, channelId, Phase.JOINING)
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

    fun toggleDeafen(on: Boolean) {
        selfDeaf = on
        deafened = on
        conn?.audio?.deafened = on
        val s = status ?: return
        if (s.phase != Phase.FAILED) sendGatewayOp(4, stateOp(s.guildId, s.channelId))
    }

    fun leave() {
        val s = status ?: return
        closeConnection()
        status = null
        sendGatewayOp(4, stateOp(s.guildId, null))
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
            ch == null -> if (s.phase != Phase.JOINING) { closeConnection(); status = null }
            // Moved to another channel: the server sends a new voice server too.
            ch != s.channelId -> {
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
        c.audio = AudioOut().also { a -> a.deafened = selfDeaf; a.start() }
        self = c
        conn = c
        c.connect()
    }

    private fun onConnState(st: VoiceConnection.State) {
        val s = status ?: return
        status = when (st) {
            is VoiceConnection.State.Connecting -> s.copy(phase = Phase.CONNECTING)
            is VoiceConnection.State.Connected -> s.copy(phase = Phase.CONNECTED, mode = st.mode, daveVersion = st.daveVersion, error = null)
            is VoiceConnection.State.Closed -> {
                conn?.let { c -> c.close(); runCatching { c.audio?.close() } }
                conn = null
                s.copy(phase = Phase.FAILED, error = st.reason)
            }
        }
    }

    /** Reads the encryption state after each DAVE message. */
    private fun refreshE2ee() {
        val s = status ?: return
        val e = conn?.e2ee ?: return
        status = s.copy(encrypted = e.active, groupSize = e.memberCount, privacyCode = e.privacyCode, others = conn?.connected?.size ?: 0)
    }

    private fun closeConnection() {
        conn?.let { c -> c.close(); runCatching { c.audio?.close() } }
        conn = null
    }
}
