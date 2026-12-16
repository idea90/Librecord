package io.github.idea90.cordial.net

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.MGF1ParameterSpec
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/** Where a QR code log-in stands. */
sealed class QrState {
    object Connecting : QrState()

    /** Show [url] as a QR code for the Discord app to scan. */
    data class Code(val url: String) : QrState()

    /** Someone scanned it and has to tap "Yes, log me in" on their phone. */
    data class Scanned(val name: String, val avatarUrl: String?) : QrState()

    object LoggingIn : QrState()
    data class Done(val token: String) : QrState()
    data class Failed(val message: String) : QrState()
}

/**
 * Log in by QR code through Discord's remote-auth service: this phone shows a code, the
 * official Discord app on another phone scans it, and after the person says yes there,
 * Discord hands this phone a token encrypted with a key that never leaves it.
 */
class RemoteAuth(private val userAgent: String, private val onState: (QrState) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .build()
    private var socket: WebSocket? = null
    private var keys: KeyPair? = null
    private var gen = 0
    private var restarts = 0
    private var state: QrState = QrState.Connecting
    private var heartbeat: Runnable? = null

    fun start() {
        stopSocket()
        val g = ++gen
        set(QrState.Connecting)
        keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val req = Request.Builder()
            .url("wss://remote-auth-gateway.discord.gg/?v=2")
            .header("Origin", "https://discord.com")
            .header("User-Agent", userAgent)
            .build()
        socket = http.newWebSocket(req, Listener(g))
    }

    /** Starts over after a failure, with a fresh code. */
    fun retry() {
        restarts = 0
        start()
    }

    fun close() {
        gen++
        stopSocket()
    }

    private fun stopSocket() {
        heartbeat?.let { main.removeCallbacks(it) }
        heartbeat = null
        socket?.close(1000, null)
        socket = null
    }

    private fun set(s: QrState) {
        main.post {
            state = s
            onState(s)
        }
    }

    private fun decrypt(b64: String): ByteArray {
        val c = Cipher.getInstance("RSA/ECB/OAEPPadding")
        val spec = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)
        c.init(Cipher.DECRYPT_MODE, keys!!.private, spec)
        return c.doFinal(Base64.getDecoder().decode(b64))
    }

    private fun send(ws: WebSocket, o: JSONObject) {
        ws.send(o.toString())
    }

    private inner class Listener(private val g: Int) : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            if (g != gen) return
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return
            try {
                when (o.optString("op")) {
                    "hello" -> {
                        val every = o.optLong("heartbeat_interval", 41_250L)
                        val beat = object : Runnable {
                            override fun run() {
                                if (g != gen) return
                                send(webSocket, JSONObject().put("op", "heartbeat"))
                                main.postDelayed(this, every)
                            }
                        }
                        main.post {
                            heartbeat?.let { main.removeCallbacks(it) }
                            heartbeat = beat
                            main.postDelayed(beat, every)
                        }
                        val pub = Base64.getEncoder().encodeToString(keys!!.public.encoded)
                        send(webSocket, JSONObject().put("op", "init").put("encoded_public_key", pub))
                    }
                    "nonce_proof" -> {
                        val nonce = decrypt(o.getString("encrypted_nonce"))
                        val hash = MessageDigest.getInstance("SHA-256").digest(nonce)
                        val proof = Base64.getUrlEncoder().withoutPadding().encodeToString(hash)
                        send(webSocket, JSONObject().put("op", "nonce_proof").put("proof", proof))
                    }
                    "pending_remote_init" -> set(QrState.Code("https://discord.com/ra/" + o.getString("fingerprint")))
                    "pending_ticket" -> {
                        // "user id:discriminator:avatar hash:username"
                        val parts = String(decrypt(o.getString("encrypted_user_payload")), Charsets.UTF_8).split(":")
                        val id = parts.getOrNull(0).orEmpty()
                        val avatar = parts.getOrNull(2)?.takeIf { it.isNotBlank() && it != "0" }
                        val name = parts.drop(3).joinToString(":").ifBlank { "Your account" }
                        set(QrState.Scanned(name, avatar?.let { "https://cdn.discordapp.com/avatars/$id/$it.png?size=128" }))
                    }
                    "pending_login" -> {
                        set(QrState.LoggingIn)
                        exchange(g, o.getString("ticket"))
                    }
                    "pending_finish" -> {
                        // Older form of the service sends the token itself.
                        val token = String(decrypt(o.getString("encrypted_token")), Charsets.UTF_8)
                        finish(g, token)
                    }
                    "cancel" -> set(QrState.Failed("The log-in was cancelled on your other phone."))
                }
            } catch (e: Exception) {
                set(QrState.Failed("Something went wrong with the QR code: ${e.message ?: e.javaClass.simpleName}"))
                close()
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            closed()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            closed()
        }

        private fun closed() {
            main.post {
                if (g != gen) return@post
                val s = state
                // An unused code runs out after about 2 minutes: make a fresh one.
                if ((s is QrState.Code || s is QrState.Connecting) && restarts < 8) {
                    restarts++
                    start()
                } else if (s !is QrState.Done && s !is QrState.Failed && s !is QrState.LoggingIn) {
                    state = QrState.Failed("The QR code ran out. Try again.")
                    onState(state)
                }
            }
        }
    }

    /** Swaps the ticket for the encrypted token. */
    private fun exchange(g: Int, ticket: String) {
        val body = JSONObject().put("ticket", ticket).toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url(Auth.BASE + "/users/@me/remote-auth/login")
            .header("User-Agent", userAgent)
            .post(body)
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (g == gen) set(QrState.Failed("Couldn't reach Discord. Check your connection."))
            }

            override fun onResponse(call: Call, response: Response) {
                val text = response.use { it.body?.string().orEmpty() }
                if (g != gen) return
                val o = runCatching { JSONObject(text) }.getOrNull()
                val enc = o?.optString("encrypted_token").orEmpty()
                if (enc.isBlank()) {
                    val msg = when {
                        o?.has("captcha_key") == true -> "Discord asked for a captcha. Log in with your email instead."
                        o != null -> Auth.errorMessage(o) ?: "Discord answered ${response.code}."
                        else -> "Discord answered ${response.code}."
                    }
                    set(QrState.Failed(msg))
                    return
                }
                try {
                    finish(g, String(decrypt(enc), Charsets.UTF_8))
                } catch (e: Exception) {
                    set(QrState.Failed("Couldn't read the log-in from Discord."))
                }
            }
        })
    }

    private fun finish(g: Int, token: String) {
        if (g != gen) return
        set(QrState.Done(token))
        main.post { close() }
    }
}
