package io.github.idea90.cordial.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Discord's live connection. It sends every event to [onEvent] (on OkHttp's thread),
 * keeps itself alive with heartbeats and reconnects (resuming where it can) when it drops.
 */
class Gateway(
    private val token: String,
    private val userAgent: String,
    private val scope: CoroutineScope,
    private val onEvent: (type: String, data: JSONObject) -> Unit,
    private val onState: (State) -> Unit,
    private val onAuthFailed: () -> Unit,
    /** Your status to send when connecting. */
    private val presence: () -> JSONObject = {
        JSONObject().put("status", "online").put("since", 0).put("activities", org.json.JSONArray()).put("afk", false)
    },
) {
    enum class State { CONNECTING, CONNECTED, OFFLINE }

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .build()

    /** Ask Discord to zstd-compress everything it sends, when the native library is there. */
    private val compress: Boolean by lazy { runCatching { Zstd.available }.getOrDefault(false) }

    /** Compressed bytes received, and what they came to; for seeing how much data is saved. */
    @Volatile var bytesIn = 0L
        private set
    @Volatile var bytesOut = 0L
        private set

    private var socket: WebSocket? = null
    private var heartbeat: Job? = null
    private var reconnectJob: Job? = null
    @Volatile private var seq: Long? = null
    @Volatile var sessionId: String? = null
        private set
    @Volatile private var resumeUrl: String? = null
    @Volatile private var acked = true
    @Volatile private var stopped = false
    private var failures = 0
    /** Each socket gets a number so events from an old socket are ignored. */
    @Volatile private var generation = 0

    fun connect() {
        stopped = false
        open()
    }

    fun close() {
        stopped = true
        heartbeat?.cancel()
        reconnectJob?.cancel()
        socket?.close(1000, "bye")
        socket = null
        onState(State.OFFLINE)
    }

    /** Reconnects now, for example when the app comes back to the screen. */
    fun reconnectIfOffline() {
        if (!stopped && socket == null) {
            reconnectJob?.cancel()
            open()
        }
    }

    private fun open() {
        val gen = ++generation
        onState(State.CONNECTING)
        val base = resumeUrl ?: "wss://gateway.discord.gg"
        val req = Request.Builder()
            .url("${base.trimEnd('/')}/?v=10&encoding=json" + if (compress) "&compress=zstd-stream" else "")
            .header("User-Agent", userAgent)
            .build()
        socket = http.newWebSocket(req, Listener(gen, compress))
    }

    private fun send(o: JSONObject) {
        socket?.send(o.toString())
    }

    /** Sends an op to Discord, for example a status change (3) or a member list request (14). */
    fun sendOp(op: Int, d: JSONObject) {
        send(JSONObject().put("op", op).put("d", d))
    }

    val isConnected: Boolean get() = socket != null

    private fun identify() {
        val d = JSONObject()
            .put("token", token)
            // 4 = read states as an object, 16 = one copy of each user, members listed beside servers.
            .put("capabilities", 4 or 16)
            .put(
                "properties",
                JSONObject().put("os", "Android").put("browser", "Librecord").put("device", "Librecord")
            )
            .put("compress", false)
            .put("presence", presence())
        send(JSONObject().put("op", 2).put("d", d))
    }

    private fun resume() {
        val d = JSONObject().put("token", token).put("session_id", sessionId).put("seq", seq ?: JSONObject.NULL)
        send(JSONObject().put("op", 6).put("d", d))
    }

    private fun startHeartbeat(interval: Long, gen: Int) {
        heartbeat?.cancel()
        acked = true
        heartbeat = scope.launch {
            delay((interval * Random.nextDouble()).toLong())
            while (isActive && gen == generation) {
                if (!acked) {
                    // No answer to the last beat: the connection is dead even if it looks open.
                    dropAndRetry(gen, resumable = true)
                    return@launch
                }
                acked = false
                send(JSONObject().put("op", 1).put("d", seq ?: JSONObject.NULL))
                delay(interval)
            }
        }
    }

    private fun dropAndRetry(gen: Int, resumable: Boolean) {
        if (gen != generation) return
        // Take a new number before cancelling: cancel() makes OkHttp call onFailure on the old
        // socket, which would otherwise run this again and count every drop twice.
        val next = ++generation
        heartbeat?.cancel()
        socket?.cancel()
        socket = null
        if (!resumable) {
            sessionId = null
            seq = null
            resumeUrl = null
        }
        if (stopped) return
        onState(State.CONNECTING)
        val wait = (1000L shl failures.coerceAtMost(5)).coerceAtMost(30_000L)
        failures++
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(wait)
            if (!stopped && next == generation) open()
        }
    }

    private inner class Listener(private val gen: Int, compressed: Boolean) : WebSocketListener() {
        /** This socket's zstd context; one per connection, as Discord requires. 0 when uncompressed. */
        private var zstd = if (compressed) runCatching { Zstd.create() }.getOrDefault(0L) else 0L

        // Synchronized with decompressing: OkHttp may report a failure from another thread.
        @Synchronized private fun freeZstd() {
            if (zstd != 0L) { runCatching { Zstd.free(zstd) }; zstd = 0L }
        }

        /** Compressed gateway messages arrive as binary frames. */
        @Synchronized override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
            if (gen != generation) { freeZstd(); return }
            val h = zstd
            if (h == 0L) return
            val raw = bytes.toByteArray()
            val json = try {
                Zstd.decompress(h, raw)
            } catch (e: Exception) {
                // The stream is broken and can't recover: start a fresh connection.
                android.util.Log.w("Gateway", "zstd failed: ${e.message}")
                webSocket.close(4000, "decompress failed")
                return
            }
            bytesIn += raw.size
            bytesOut += json.size
            onMessage(webSocket, String(json, Charsets.UTF_8))
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (gen != generation) return
            val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
            if (msg.has("s") && !msg.isNull("s")) seq = msg.optLong("s")
            when (msg.optInt("op", -1)) {
                10 -> {
                    val interval = msg.optJSONObject("d")?.optLong("heartbeat_interval") ?: 41_250L
                    startHeartbeat(interval, gen)
                    if (sessionId != null) resume() else identify()
                }
                11 -> acked = true
                1 -> send(JSONObject().put("op", 1).put("d", seq ?: JSONObject.NULL))
                7 -> dropAndRetry(gen, resumable = true)
                9 -> {
                    val resumable = msg.optBoolean("d", false)
                    if (!resumable) {
                        sessionId = null
                        seq = null
                        resumeUrl = null
                    }
                    scope.launch {
                        delay(1000L + Random.nextLong(3000L))
                        if (gen == generation && !stopped) {
                            if (sessionId != null) resume() else identify()
                        }
                    }
                }
                0 -> {
                    val type = msg.optString("t")
                    // A few events (SESSIONS_REPLACE) carry a list; those arrive as {"items": [...]}.
                    val d = msg.optJSONObject("d") ?: msg.optJSONArray("d")?.let { JSONObject().put("items", it) } ?: JSONObject()
                    if (type == "READY") {
                        sessionId = d.optString("session_id").ifBlank { null }
                        resumeUrl = d.optString("resume_gateway_url").ifBlank { null }
                    }
                    if (type == "READY" && bytesIn > 0) {
                        android.util.Log.i("Gateway", "zstd: ${bytesIn / 1024} KB received for ${bytesOut / 1024} KB of data (${100 - bytesIn * 100 / bytesOut.coerceAtLeast(1)}% saved)")
                    }
                    if (type == "READY" || type == "RESUMED") {
                        failures = 0
                        onState(State.CONNECTED)
                    }
                    runCatching { onEvent(type, d) }
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = closed(code)

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = closed(-1)

        private fun closed(code: Int) {
            freeZstd()
            if (gen != generation || stopped) return
            when (code) {
                4004 -> {
                    // The token no longer works (signed out elsewhere or changed password).
                    stopped = true
                    heartbeat?.cancel()
                    socket = null
                    onState(State.OFFLINE)
                    onAuthFailed()
                }
                4010, 4011, 4012, 4013, 4014 -> {
                    stopped = true
                    heartbeat?.cancel()
                    socket = null
                    onState(State.OFFLINE)
                }
                4007, 4009 -> dropAndRetry(gen, resumable = false)
                else -> dropAndRetry(gen, resumable = true)
            }
        }
    }
}
