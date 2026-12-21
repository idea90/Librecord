package io.github.idea90.cordial.voice

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * One connection to a Discord voice server: its WebSocket (voice gateway v8) and its UDP socket.
 *
 * Steps, following discord.com/developers/docs/topics/voice-connections:
 * Hello and Identify, Ready (our SSRC and the UDP address), IP discovery over UDP, Select Protocol,
 * then Session Description (the transport key). After that it stays up with heartbeats.
 *
 * DAVE messages (ops 21–31) go to [onDave] untouched; the encryption handshake is handled elsewhere.
 */
class VoiceConnection(
    private val endpoint: String,
    /** The guild id, or the channel id for DM calls. */
    private val serverId: String,
    /** The voice channel (or DM) id; the encryption group is tied to it. */
    private val channelId: String,
    private val userId: String,
    private val sessionId: String,
    private val token: String,
    private val userAgent: String,
    private val onState: (State) -> Unit,
    /** A DAVE op from the server (number, JSON or binary payload), or op 0 when someone joined or left. */
    private val onDave: (op: Int, json: JSONObject?, binary: ByteArray?) -> Unit = { _, _, _ -> },
    /** Someone's audio SSRC, from Speaking (op 5). */
    private val onSpeaking: (userId: String, ssrc: Int, speaking: Int) -> Unit = { _, _, _ -> },
) {
    sealed interface State {
        data object Connecting : State
        /** Fully set up: UDP chosen and the transport key received. */
        data class Connected(val ssrc: Int, val mode: String, val daveVersion: Int) : State
        data class Closed(val code: Int, val reason: String, val canRetry: Boolean) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var heartbeat: Job? = null
    @Volatile private var seq = -1
    @Volatile private var closed = false

    @Volatile var ssrc = 0
        private set
    @Volatile var udp: DatagramSocket? = null
        private set
    @Volatile var udpTarget: InetSocketAddress? = null
        private set
    @Volatile var mode: String? = null
        private set
    @Volatile var secretKey: ByteArray? = null
        private set
    @Volatile var daveVersion = 0
        private set

    fun connect() {
        onState(State.Connecting)
        val host = endpoint.removePrefix("wss://").trimEnd('/')
        val req = Request.Builder().url("wss://$host/?v=8").header("User-Agent", userAgent).build()
        socket = http.newWebSocket(req, Listener())
    }

    /** Other people connected to this voice server, by user id (ops 11 and 13). */
    val connected: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet())

    /** The call's end-to-end encryption, once the session is described. */
    @Volatile var e2ee: DaveSession? = null
        private set

    /** DAVE messages that came before the session was described; replayed in order. */
    private val early = ArrayList<Triple<Int, JSONObject?, ByteArray?>>()

    /** On the WebSocket thread, like every DAVE message, so they're handled in order. */
    private fun startDave(version: Int) {
        if (!Dave.available || e2ee != null) return
        val s = DaveSession(
            version, userId.toLong(), channelId.toLong(),
            sendJson = { op, d -> send(op, d) },
            sendBinary = { op, p -> sendBinary(op, p) },
        )
        runCatching { s.start() }.onFailure { Log.w(TAG, "DAVE start failed: ${it.message}") }
        e2ee = s
        val queued = early.toList()
        early.clear()
        for ((op, j, b) in queued) dave(op, j, b)
    }

    private fun dave(op: Int, json: JSONObject?, bin: ByteArray?) {
        val s = e2ee ?: run { early.add(Triple(op, json, bin)); return }
        try {
            when (op) {
                21 -> json?.let { s.onPrepareTransition(it.optInt("transition_id"), it.optInt("protocol_version")) }
                22 -> json?.let { s.onExecuteTransition(it.optInt("transition_id")) }
                24 -> json?.let { s.onPrepareEpoch(it.optInt("epoch"), it.optInt("protocol_version")) }
                25 -> bin?.let { s.onExternalSender(it) }
                27 -> bin?.let { s.onProposals(it, connected.toList()) }
                29 -> bin?.let { s.onCommit(it) }
                30 -> bin?.let { s.onWelcome(it, connected.toList()) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "DAVE op $op failed: ${e.message}")
        }
        onDave(op, json, bin)
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { e2ee?.close() }
        heartbeat?.cancel()
        socket?.close(1000, "bye")
        socket = null
        runCatching { udp?.close() }
        udp = null
        scope.cancel()
    }

    fun send(op: Int, d: Any) {
        socket?.send(JSONObject().put("op", op).put("d", d).toString())
    }

    /** Client binary messages are the op byte and the payload (no sequence number). */
    fun sendBinary(op: Int, payload: ByteArray) {
        val b = ByteArray(payload.size + 1)
        b[0] = op.toByte()
        payload.copyInto(b, 1)
        socket?.send(ByteString.of(*b))
    }

    private fun identify() = send(
        0,
        JSONObject().put("server_id", serverId).put("user_id", userId).put("session_id", sessionId)
            .put("token", token).put("max_dave_protocol_version", if (Dave.available) Dave.MAX_PROTOCOL else 0),
    )

    private fun startHeartbeat(intervalMs: Long) {
        heartbeat?.cancel()
        heartbeat = scope.launch {
            while (isActive) {
                delay(intervalMs)
                send(3, JSONObject().put("t", System.currentTimeMillis()).put("seq_ack", seq))
            }
        }
    }

    /** Ready: open UDP, find our public address, then pick the encryption mode. */
    private fun onReady(d: JSONObject) {
        ssrc = d.optInt("ssrc")
        val ip = d.optString("ip")
        val port = d.optInt("port")
        val modes = d.optJSONArray("modes")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        scope.launch {
            try {
                val target = InetSocketAddress(ip, port)
                val s = DatagramSocket().apply { soTimeout = 3000 }
                udp = s
                udpTarget = target
                val (myIp, myPort) = discoverIp(s, target)
                // AES-GCM is preferred when the server offers it; XChaCha20 is always there.
                val pick = listOf("aead_aes256_gcm_rtpsize", "aead_xchacha20_poly1305_rtpsize").firstOrNull { it in modes }
                    ?: return@launch fail(4016, "No encryption mode we support: $modes")
                send(1, JSONObject().put("protocol", "udp").put("data", JSONObject().put("address", myIp).put("port", myPort).put("mode", pick)))
            } catch (e: Exception) {
                fail(-1, "Couldn't reach the voice server over UDP: ${e.message}")
            }
        }
    }

    /** Sends Discord's IP discovery request and reads back our address and port as the server sees them. */
    private fun discoverIp(s: DatagramSocket, target: InetSocketAddress): Pair<String, Int> {
        val req = ByteBuffer.allocate(74).putShort(1).putShort(70).putInt(ssrc).array()
        val buf = ByteArray(74)
        repeat(3) { attempt ->
            s.send(DatagramPacket(req, req.size, target))
            val p = DatagramPacket(buf, buf.size)
            try {
                s.receive(p)
            } catch (e: java.net.SocketTimeoutException) {
                if (attempt == 2) throw e
                return@repeat
            }
            if (p.length >= 74 && buf[1].toInt() == 2) {
                val end = (8 until 72).firstOrNull { buf[it].toInt() == 0 } ?: 72
                val ip = String(buf, 8, end - 8, Charsets.US_ASCII)
                val port = ((buf[72].toInt() and 0xFF) shl 8) or (buf[73].toInt() and 0xFF)
                return ip to port
            }
        }
        error("no IP discovery answer")
    }

    private fun fail(code: Int, reason: String) {
        if (closed) return
        Log.w(TAG, "voice failed $code: $reason")
        onState(State.Closed(code, reason, canRetry = false))
        close()
    }

    private inner class Listener : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            if (closed) return
            val m = runCatching { JSONObject(text) }.getOrNull() ?: return
            if (m.has("seq")) seq = m.optInt("seq")
            val op = m.optInt("op")
            val d = m.optJSONObject("d")
            when (op) {
                8 -> {
                    // Identify first: anything sent before it closes the socket with 4003.
                    identify()
                    startHeartbeat(d?.optLong("heartbeat_interval")?.takeIf { it > 0 } ?: 13_750L)
                }
                2 -> d?.let { onReady(it) }
                4 -> d?.let {
                    mode = it.optString("mode")
                    secretKey = it.optJSONArray("secret_key")?.let { a -> ByteArray(a.length()) { i -> a.optInt(i).toByte() } }
                    daveVersion = it.optInt("dave_protocol_version")
                    startDave(daveVersion)
                    onState(State.Connected(ssrc, mode.orEmpty(), daveVersion))
                }
                5 -> d?.let { onSpeaking(it.optString("user_id"), it.optInt("ssrc"), it.optInt("speaking")) }
                11 -> d?.optJSONArray("user_ids")?.let { a -> for (i in 0 until a.length()) connected.add(a.optString(i)); onDave(0, null, null) }
                13 -> d?.optString("user_id")?.let { connected.remove(it); onDave(0, null, null) }
                6, 9, 15, 18, 20 -> Unit
                in 21..31 -> dave(op, d, null)
                else -> Log.d(TAG, "voice op $op")
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (closed) return
            val b = bytes.toByteArray()
            if (b.size < 3) return
            seq = ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF)
            dave(b[2].toInt() and 0xFF, null, b.copyOfRange(3, b.size))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
            if (!closed) fail(code, describe(code, reason))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (!closed) fail(-1, "Voice connection dropped: ${t.message}")
        }
    }

    companion object {
        private const val TAG = "Voice"

        fun describe(code: Int, reason: String): String = when (code) {
            4004 -> "Voice login was refused."
            4006 -> "The voice session ended."
            4009 -> "The voice session timed out."
            4014 -> "You were disconnected from voice."
            4016 -> "Encryption mode not supported."
            4017 -> "This call needs end-to-end encryption."
            4021 -> "Too many voice requests. Try again later."
            4022 -> "The call ended."
            else -> reason.ifBlank { "Voice disconnected ($code)." }
        }
    }
}
