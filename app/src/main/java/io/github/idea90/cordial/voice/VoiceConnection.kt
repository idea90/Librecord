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
import org.json.JSONArray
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
    /** What the encryption group is tied to: the voice channel (or DM) id, or a screen share's own id. */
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
    /** True for a screen share's connection, which sends video. */
    private val screen: Boolean = false,
    /** Someone watching needs a complete picture. Runs on any thread. */
    private val onKeyframe: () -> Unit = {},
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
        // Set even if starting failed: its decrypt then drops frames instead of playing ciphertext.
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

    /** Audio SSRC to user id, learnt from Speaking (op 5) and Client Connect (op 12). */
    private val speakers = java.util.concurrent.ConcurrentHashMap<Int, Long>()

    /** Plays what everyone says; set before connecting. Null plays nothing. */
    @Volatile var audio: AudioOut? = null

    /** Guards starting the receive thread against [close] running at the same time. */
    private val life = Any()
    private var receiver: Thread? = null

    /** Packets received, decrypted and played, for the logs and for checking it works. */
    @Volatile var received = 0L
        private set

    /**
     * Reads voice packets from UDP on its own thread: removes the transport encryption, then the
     * end-to-end layer, and hands each speaker's Opus frame to [audio].
     */
    private fun startReceiving(): Unit = synchronized(life) {
        if (closed || receiver != null || !Dave.available) return
        val s = udp ?: return
        val key = secretKey ?: return
        val m = Transport.modeOf(mode.orEmpty()) ?: return
        val h = runCatching { Transport.open(m, key) }.getOrElse { Log.w(TAG, "transport open failed: ${it.message}"); return }
        receiver = Thread({
            try {
                receiveLoop(s, h)
            } finally {
                // Only this thread uses the cipher, so it frees it once it's done: never while in use.
                runCatching { Transport.free(h) }
            }
        }, "voice-receive").apply { isDaemon = true; start() }
        // Keeps the router's UDP mapping open and tells Discord we're still here.
        scope.launch {
            var n = 0
            while (isActive && !closed) {
                delay(5_000)
                val ka = ByteBuffer.allocate(8).putInt(n++).putInt(0).array()
                runCatching { udpTarget?.let { s.send(DatagramPacket(ka, ka.size, it)) } }
            }
        }
    }

    private fun receiveLoop(s: DatagramSocket, h: Long) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        runCatching { s.soTimeout = 0 }
        val buf = ByteArray(2048)
        val p = DatagramPacket(buf, buf.size)
        var unknown = 0
        while (!closed) {
            try {
                p.setData(buf, 0, buf.size)
                s.receive(p)
            } catch (e: Exception) {
                if (closed || s.isClosed) break else continue
            }
            val n = p.length
            // RTCP reports: only a screen share acts on them.
            if (n >= 8 && (buf[1].toInt() and 0xFF) in 200..207) {
                if (screen) runCatching { Transport.decryptRtcp(h, buf, n)?.let { onReport(it) } }
                continue
            }
            // RTP version 2 only.
            if (n < 13 || (buf[0].toInt() and 0xC0) != 0x80) continue
            val ssrc = ((buf[8].toInt() and 0xFF) shl 24) or ((buf[9].toInt() and 0xFF) shl 16) or
                ((buf[10].toInt() and 0xFF) shl 8) or (buf[11].toInt() and 0xFF)
            val user = speakers[ssrc]
            if (user == null) {
                if (unknown++ % 200 == 0) Log.d(TAG, "audio from unknown ssrc $ssrc")
                continue
            }
            val payload = try { Transport.decryptRtp(h, buf, n) } catch (e: Exception) { null } ?: continue
            val e = e2ee
            val opus = when {
                e != null -> e.decrypt(user, payload)
                daveVersion == 0 -> payload
                else -> null // End-to-end encrypted, but we have no session: never play ciphertext.
            } ?: continue
            received++
            if (received == 1L || received % 1000 == 0L) Log.d(TAG, "voice packets played: $received")
            val seq = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
            runCatching { audio?.push(user, seq, opus) }
        }
    }

    // ---- Sending your voice ----

    /** Guards the send cipher: the capture thread uses it, [close] frees it. */
    private val sendLock = Any()
    private var sendCipher = 0L
    private var outSeq = kotlin.random.Random.nextInt(0x10000)
    private var outTimestamp = kotlin.random.Random.nextInt()
    private var outNonce = 0
    /** Whether Discord has been told we're talking (op 5). */
    private var speakingSent = false
    private val sendBuf = DatagramPacket(ByteArray(0), 0)

    /**
     * Sends one 20 ms Opus frame of your voice. Call from one thread (the mic's). The first frame
     * after a pause tells Discord you're talking; [stopTalking] ends it.
     */
    fun sendOpus(opus: ByteArray) {
        if (closed) return
        synchronized(sendLock) { packet(opus) }
    }

    /**
     * Ends a stretch of talking: five frames of Opus silence (so listeners' decoders don't smear
     * the last word into the next one), then tells Discord you've stopped.
     */
    fun stopTalking() {
        if (closed) return
        synchronized(sendLock) {
            if (!speakingSent) return
            repeat(5) { packet(DaveSession.SILENCE) }
            send(5, JSONObject().put("speaking", 0).put("delay", 0).put("ssrc", ssrc.toLong() and 0xFFFFFFFFL))
            speakingSent = false
        }
    }

    /** Builds, encrypts and sends one RTP packet. Holds [sendLock]. */
    private fun packet(opus: ByteArray) {
        if (closed) return // Checked under the lock, so the cipher is never reopened after close.
        val s = udp ?: return
        val target = udpTarget ?: return
        if (sendCipher == 0L) {
            val key = secretKey ?: return
            val m = Transport.modeOf(mode.orEmpty()) ?: return
            sendCipher = runCatching { Transport.open(m, key) }.getOrDefault(0L)
            if (sendCipher == 0L) return
        }
        // End-to-end first. Null means "not allowed yet" (just joined the group): drop it.
        val e = e2ee
        val payload = when {
            e != null -> e.encrypt(opus)
            daveVersion == 0 -> opus
            else -> null
        } ?: return
        val header = ByteBuffer.allocate(12).put(0x80.toByte()).put(0x78.toByte())
            .putShort(outSeq.toShort()).putInt(outTimestamp).putInt(ssrc).array()
        val bytes = runCatching { Transport.encryptRtp(sendCipher, header, payload, outNonce) }.getOrNull() ?: return
        if (!speakingSent) {
            // Discord drops audio from an SSRC that hasn't announced itself with op 5. Only sent
            // once there's really a packet going out, so you never show as talking in silence.
            send(5, JSONObject().put("speaking", if (screen) SOUNDSHARE else 1).put("delay", 0).put("ssrc", ssrc.toLong() and 0xFFFFFFFFL))
            speakingSent = true
        }
        outNonce++
        outSeq = (outSeq + 1) and 0xFFFF
        outTimestamp += OpusDecoder.FRAME_SAMPLES
        runCatching {
            sendBuf.setData(bytes)
            sendBuf.socketAddress = target
            s.send(sendBuf)
        }
    }

    // ---- Sending your screen ----

    private var videoSsrc = 0
    private var rtxSsrc = 0
    private var videoSeq = kotlin.random.Random.nextInt(0x10000)
    private var rtxSeq = kotlin.random.Random.nextInt(0x10000)
    private var videoPackets = 0
    private var videoBytes = 0
    private var lastReport = 0L
    /** Set while frames are being dropped: the next one sent has to be a complete picture. */
    private var needKey = true

    private class Sent(val seq: Int, val timestamp: Int, val last: Boolean, val payload: ByteArray)
    /** The last packets sent, so lost ones can be sent again. */
    private val sent = arrayOfNulls<Sent>(1024)

    /** Tells Discord what the screen video is like. Needed before any of it is sent. */
    fun announceVideo(width: Int, height: Int, fps: Int, bitrate: Int) {
        val u = { i: Int -> i.toLong() and 0xFFFFFFFFL }
        send(
            12, JSONObject().put("audio_ssrc", u(ssrc)).put("video_ssrc", u(videoSsrc)).put("rtx_ssrc", u(rtxSsrc)).put(
                "streams", JSONArray().put(
                    JSONObject().put("type", "video").put("rid", "100").put("ssrc", u(videoSsrc)).put("rtx_ssrc", u(rtxSsrc))
                        .put("active", true).put("quality", 100).put("max_bitrate", bitrate).put("max_framerate", fps)
                        .put("max_resolution", JSONObject().put("type", "fixed").put("width", width).put("height", height)),
                ),
            ),
        )
        // Discord wants to hear about the audio side too, even with no sound going out.
        send(5, JSONObject().put("speaking", SOUNDSHARE).put("delay", 0).put("ssrc", u(ssrc)))
    }

    /** Sends one encoded H.264 frame. Call from one thread; it spreads big frames out a little. */
    fun sendVideo(frame: ByteArray, key: Boolean, timeUs: Long) {
        if (closed || videoSsrc == 0) return
        val e = e2ee
        // Nobody to encrypt for yet (no one is watching): dropped, never sent plain.
        val out = when {
            e != null -> e.encryptVideo(frame)
            daveVersion == 0 -> frame
            else -> null
        }
        if (out == null) { needKey = true; return }
        if (needKey && !key) { onKeyframe(); return }
        needKey = false
        val ts = rtpTime(timeUs)
        val parts = H264Rtp.payloads(out)
        parts.forEachIndexed { i, p ->
            val s = Sent(videoSeq, ts, i == parts.lastIndex, p)
            synchronized(sent) { sent[s.seq % sent.size] = s }
            videoSeq = (videoSeq + 1) and 0xFFFF
            videoPacket(s, videoSsrc, s.seq, H264_PT, p)
            videoPackets++
            videoBytes += p.size
            // A burst of a hundred packets gets partly thrown away on the way.
            if (i % 8 == 7) java.util.concurrent.locks.LockSupport.parkNanos(1_000_000)
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastReport > 1000) { lastReport = now; senderReport() }
    }

    /** Microseconds to video's 90 kHz clock. */
    private fun rtpTime(us: Long): Int = (us * 9 / 100).toInt()

    private fun videoPacket(s: Sent, from: Int, seq: Int, type: Int, payload: ByteArray) {
        val header = ByteBuffer.allocate(16).put(0x90.toByte()).put((type or (if (s.last) 0x80 else 0)).toByte())
            .putShort(seq.toShort()).putInt(s.timestamp).putInt(from)
            // One extension word follows, encrypted with the payload.
            .putShort(0xBEDE.toShort()).putShort(1).array()
        // Playout delay 0 to 0: show it as soon as it arrives.
        val body = ByteArray(4 + payload.size)
        body[0] = 0x62
        payload.copyInto(body, 4)
        sealAndSend(header, body)
    }

    /** Encrypts and sends one packet. Audio, video and reports share one key, so they share its counter too. */
    private fun sealAndSend(header: ByteArray, body: ByteArray): Boolean = synchronized(sendLock) {
        if (closed) return false // Checked under the lock, so the cipher is never reopened after close.
        val s = udp ?: return false
        val target = udpTarget ?: return false
        if (sendCipher == 0L) {
            val key = secretKey ?: return false
            val m = Transport.modeOf(mode.orEmpty()) ?: return false
            sendCipher = runCatching { Transport.open(m, key) }.getOrDefault(0L)
            if (sendCipher == 0L) return false
        }
        val bytes = runCatching { Transport.encryptRtp(sendCipher, header, body, outNonce) }.getOrNull() ?: return false
        outNonce++
        runCatching { s.send(DatagramPacket(bytes, bytes.size, target)) }.isSuccess
    }

    /** Matches the video clock to real time, for viewers to keep picture and sound together. */
    private fun senderReport() {
        val ms = System.currentTimeMillis()
        val head = ByteBuffer.allocate(8).put(0x80.toByte()).put(200.toByte()).putShort(6).putInt(videoSsrc).array()
        val body = ByteBuffer.allocate(20).putInt((ms / 1000 + 2_208_988_800L).toInt()).putInt((ms % 1000 * 4_294_967_296L / 1000).toInt())
            .putInt(rtpTime(System.nanoTime() / 1000)).putInt(videoPackets).putInt(videoBytes).array()
        sealAndSend(head, body)
    }

    /** Viewers' feedback: packets they missed, and requests for a complete picture. */
    private fun onReport(p: ByteArray) {
        val b = ByteBuffer.wrap(p)
        var at = 0
        while (at + 4 <= p.size) {
            val fmt = p[at].toInt() and 0x1F
            val type = p[at + 1].toInt() and 0xFF
            val end = at + 4 + (b.getShort(at + 2).toInt() and 0xFFFF) * 4
            if (end > p.size) return
            if (type == 206 && (fmt == 1 || fmt == 4)) onKeyframe()
            if (type == 205 && fmt == 1) {
                var i = at + 12
                while (i + 4 <= end) {
                    val first = b.getShort(i).toInt() and 0xFFFF
                    val more = b.getShort(i + 2).toInt() and 0xFFFF
                    resend(first)
                    for (n in 0 until 16) if (more and (1 shl n) != 0) resend((first + n + 1) and 0xFFFF)
                    i += 4
                }
            }
            at = end
        }
    }

    /** Sends a lost packet again, on the repair stream. */
    private fun resend(seq: Int) {
        val s = synchronized(sent) { sent[seq % sent.size] }?.takeIf { it.seq == seq } ?: return
        val body = ByteArray(2 + s.payload.size)
        body[0] = (seq shr 8).toByte()
        body[1] = seq.toByte()
        s.payload.copyInto(body, 2)
        videoPacket(s, rtxSsrc, rtxSeq, RTX_PT, body)
        rtxSeq = (rtxSeq + 1) and 0xFFFF
    }

    /** Doesn't block: the receive thread notices and finishes on its own. */
    fun close() {
        synchronized(life) {
            if (closed) return
            closed = true
        }
        synchronized(sendLock) {
            if (sendCipher != 0L) { runCatching { Transport.free(sendCipher) }; sendCipher = 0L }
        }
        runCatching { e2ee?.close() }
        heartbeat?.cancel()
        socket?.close(1000, "bye")
        socket = null
        runCatching { udp?.close() } // Unblocks the receive thread, which then frees the cipher.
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
            .put("token", token).put("max_dave_protocol_version", if (Dave.available) Dave.MAX_PROTOCOL else 0)
            .apply {
                if (screen) put("video", true).put("streams", JSONArray().put(JSONObject().put("type", "screen").put("rid", "100").put("quality", 100)))
            },
    )

    private fun codecs() = JSONArray()
        .put(JSONObject().put("name", "opus").put("type", "audio").put("priority", 1000).put("payload_type", 120))
        .put(
            JSONObject().put("name", "H264").put("type", "video").put("priority", 1000).put("payload_type", H264_PT)
                .put("rtx_payload_type", RTX_PT).put("encode", true).put("decode", true),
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
        // Unsigned 32-bit: read as a long, kept as the same 32 bits.
        ssrc = d.optLong("ssrc").toInt()
        if (screen) d.optJSONArray("streams")?.optJSONObject(0)?.let {
            videoSsrc = it.optLong("ssrc").toInt()
            rtxSsrc = if (it.has("rtx_ssrc")) it.optLong("rtx_ssrc").toInt() else videoSsrc + 1
        }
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
                send(1, JSONObject().put("protocol", "udp").put("data", JSONObject().put("address", myIp).put("port", myPort).put("mode", pick)).apply { if (screen) put("codecs", codecs()) })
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
                    startReceiving()
                    onState(State.Connected(ssrc, mode.orEmpty(), daveVersion))
                }
                5 -> d?.let {
                    val uid = it.optString("user_id")
                    val ssrc = it.optInt("ssrc")
                    if (uid.isNotBlank() && ssrc != 0) uid.toLongOrNull()?.let { u -> speakers[ssrc] = u }
                    onSpeaking(uid, ssrc, it.optInt("speaking"))
                }
                11 -> d?.optJSONArray("user_ids")?.let { a -> for (i in 0 until a.length()) connected.add(a.optString(i)); onDave(0, null, null) }
                13 -> d?.optString("user_id")?.let { connected.remove(it); onDave(0, null, null) }
                // Someone's audio SSRC as soon as they connect, before they first speak.
                12 -> d?.let {
                    val u = it.optString("user_id").toLongOrNull()
                    val a = it.optInt("audio_ssrc")
                    if (u != null && a != 0) speakers[a] = u
                }
                // Which quality is wanted: someone started watching, or changed their view.
                15 -> if (screen) onKeyframe()
                6, 9, 18, 20 -> Unit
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
        /** RTP payload types we offer for H.264 and its repair stream. */
        private const val H264_PT = 103
        private const val RTX_PT = 104
        /** Speaking flag for a screen share's sound. */
        private const val SOUNDSHARE = 2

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
