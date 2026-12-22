package io.github.idea90.cordial.voice

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Sharing your screen in a call (Discord's "Go Live").
 *
 * Android first asks you, then [VoiceService] has to say it's capturing the screen before the
 * capture may start. Discord makes a "stream" with its own voice server, and the picture (H.264,
 * from the phone's video chip) and the phone's sound go there over a second [VoiceConnection].
 *
 * Main thread only, except the encoder and sound threads inside [Capture].
 */
class ScreenShare(
    context: Context,
    private val sendGatewayOp: (op: Int, d: JSONObject) -> Unit,
    private val myId: () -> String?,
    private val userAgent: String,
    /** Opens the stream's connection with this voice session. */
    private val sessionId: () -> String?,
    /** Shows a message to the user. */
    private val say: (String) -> Unit,
    /** The "In voice" notification has to follow whether the screen is shared. */
    private val changed: () -> Unit,
) {
    enum class Phase { OFF, STARTING, LIVE }

    var phase by mutableStateOf(Phase.OFF)
        private set

    /** How many people are watching. */
    var viewers by mutableStateOf(0)
        private set

    val active: Boolean get() = phase != Phase.OFF

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var place: Pair<String?, String>? = null // guild, channel
    private var withSound = false
    private var consent: Intent? = null
    private var projection: MediaProjection? = null
    private var key: String? = null
    private var serverId: String? = null
    private var server: Pair<String, String>? = null // endpoint, token
    private var conn: VoiceConnection? = null
    @Volatile private var capture: Capture? = null
    /** Counts tries, so one's timeout can't end the next. */
    private var attempt = 0

    /** Call with Android's answer once you've agreed to share. [sound] includes what other apps play. */
    fun start(guildId: String?, channelId: String, agreed: Intent, sound: Boolean) {
        if (active) return
        place = guildId to channelId
        withSound = sound
        consent = agreed
        phase = Phase.STARTING
        changed() // The service now restarts as a screen-capturing one, then calls [serviceReady].
        val mine = ++attempt
        main.postDelayed({ if (phase == Phase.STARTING && attempt == mine) fail("Discord didn't start the screen share.") }, 20_000)
    }

    /** From [VoiceService], once it runs as a screen-capturing service. */
    fun serviceReady() {
        val agreed = consent ?: return
        val (guild, channel) = place ?: return
        consent = null
        val p = runCatching {
            app.getSystemService(MediaProjectionManager::class.java).getMediaProjection(android.app.Activity.RESULT_OK, agreed)
        }.onFailure { Log.w(TAG, "projection failed", it) }.getOrNull() ?: return fail("Android didn't allow sharing the screen.")
        // Android's own "Stop sharing", or the screen locking.
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { if (projection === p) stop() }
        }, main)
        projection = p
        val kind = if (guild != null) "guild:$guild" else "call"
        key = "$kind:$channel:${myId()}"
        sendGatewayOp(
            18, JSONObject().put("type", if (guild != null) "guild" else "call").put("guild_id", guild ?: JSONObject.NULL)
                .put("channel_id", channel).put("preferred_region", JSONObject.NULL),
        )
        sendGatewayOp(22, JSONObject().put("stream_key", key).put("paused", false))
    }

    fun onStreamCreate(d: JSONObject) {
        if (key == null || d.optString("stream_key") != key) return
        serverId = d.optString("rtc_server_id").ifBlank { null }
        onStreamUpdate(d)
        connect()
    }

    fun onStreamUpdate(d: JSONObject) {
        if (key == null || d.optString("stream_key") != key) return
        val ids = d.optJSONArray("viewer_ids") ?: return
        viewers = (0 until ids.length()).count { ids.optString(it) != myId() }
    }

    fun onStreamServerUpdate(d: JSONObject) {
        if (key == null || d.optString("stream_key") != key) return
        // Null while Discord moves the stream; another update follows.
        val endpoint = d.optString("endpoint").takeIf { !d.isNull("endpoint") && it.isNotBlank() }
        disconnect()
        server = endpoint?.let { it to d.optString("token") }
        connect()
    }

    fun onStreamDelete(d: JSONObject) {
        if (key == null || d.optString("stream_key") != key) return
        when (d.optString("reason")) {
            "unauthorized" -> fail("You're not allowed to share your screen here.")
            "safety_guild_rate_limited" -> fail("Discord is limiting screen shares in this server right now.")
            else -> stop()
        }
    }

    private fun connect() {
        if (conn != null) return
        val id = serverId ?: return
        val (endpoint, token) = server ?: return
        val session = sessionId() ?: return
        val me = myId() ?: return
        // A stream's encryption group is named one below its server id.
        val group = id.toLongOrNull()?.minus(1)?.toString() ?: return fail("Discord sent a stream Librecord doesn't understand.")
        var self: VoiceConnection? = null
        val c = VoiceConnection(
            endpoint = endpoint, serverId = id, channelId = group, userId = me, sessionId = session, token = token, userAgent = userAgent,
            onState = { st -> main.post { if (self != null && conn === self) onState(st) } },
            // Keys changed, so someone new may be watching: they need a complete picture first.
            onDave = { op, _, _ -> if (op == 22 || op == 29 || op == 30) capture?.requestKeyframe() },
            screen = true,
            onKeyframe = { capture?.requestKeyframe() },
        )
        self = c
        conn = c
        c.connect()
    }

    private fun onState(st: VoiceConnection.State) {
        when (st) {
            is VoiceConnection.State.Connecting -> Unit
            is VoiceConnection.State.Connected -> {
                val p = projection ?: return
                val c = conn ?: return
                val cap = capture ?: try {
                    Capture(p).also { capture = it }
                } catch (e: Exception) {
                    Log.w(TAG, "capture failed", e)
                    return fail("This phone couldn't start recording the screen.")
                }
                cap.to = c
                c.announceVideo(cap.width, cap.height, FPS, BITRATE)
                cap.requestKeyframe()
                phase = Phase.LIVE
            }
            is VoiceConnection.State.Closed -> fail("The screen share stopped: ${st.reason}")
        }
    }

    private fun disconnect() {
        capture?.to = null
        conn?.close()
        conn = null
    }

    private fun fail(why: String) {
        if (!active) return
        Log.w(TAG, "screen share: $why")
        stop()
        say(why)
    }

    /** Stops sharing. [ending] when the whole call ends, which takes the notification away itself. */
    fun stop(ending: Boolean = false) {
        if (!active) return
        phase = Phase.OFF
        viewers = 0
        key?.let { sendGatewayOp(19, JSONObject().put("stream_key", it)) }
        key = null
        disconnect()
        capture?.close()
        capture = null
        val p = projection
        projection = null
        runCatching { p?.stop() }
        consent = null
        serverId = null
        server = null
        place = null
        // Restarting the service just before it's stopped would crash the app.
        if (!ending) changed()
    }

    /** Records the screen, and the phone's sound when asked, and sends both to [to]. */
    private inner class Capture(p: MediaProjection) {
        val width: Int
        val height: Int
        @Volatile var to: VoiceConnection? = null
        @Volatile private var running = true
        @Volatile private var lastKey = 0L
        private val thread = HandlerThread("screen-share").apply { start() }
        private val handler = Handler(thread.looper)
        private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        private var surface: Surface? = null
        private var display: VirtualDisplay? = null
        /** The stream's settings (SPS and PPS), which go in front of every complete picture. */
        private var config = ByteArray(0)

        init {
            val m = app.resources.displayMetrics
            val b = app.getSystemService(android.view.WindowManager::class.java)
            val (w, h) = if (android.os.Build.VERSION.SDK_INT >= 30) b.maximumWindowMetrics.bounds.let { it.width() to it.height() } else m.widthPixels to m.heightPixels
            val scale = min(1f, SHORT_SIDE / min(w, h))
            // Encoders want multiples of 16.
            fun fit(px: Int) = max(16, (px * scale / 16).roundToInt() * 16)
            width = fit(w)
            height = fit(h)
            try {
                codec.setCallback(callback, handler)
                try {
                    codec.configure(format(baseline = true), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                } catch (e: Exception) {
                    codec.reset()
                    codec.setCallback(callback, handler)
                    codec.configure(format(baseline = false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                }
                surface = codec.createInputSurface()
                codec.start()
                display = p.createVirtualDisplay(
                    "Librecord screen share", width, height, m.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, handler,
                )
                if (withSound) startSound(p)
            } catch (e: Exception) {
                close()
                throw e
            }
        }

        private fun format(baseline: Boolean) = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, FPS.toFloat())
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 4)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            // A still screen draws nothing new; repeat it so viewers don't get stuck waiting.
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 200_000)
            if (baseline) {
                // What every Discord app can play.
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline)
                setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel4)
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            }
        }

        private val callback: MediaCodec.Callback get() = object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(c: MediaCodec, index: Int) = Unit
            override fun onOutputFormatChanged(c: MediaCodec, f: MediaFormat) = Unit
            override fun onError(c: MediaCodec, e: MediaCodec.CodecException) {
                Log.w(TAG, "encoder failed", e)
                main.post { if (running) fail("Recording the screen stopped working.") }
            }

            override fun onOutputBufferAvailable(c: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                if (!running) return
                try {
                    val data = ByteArray(info.size)
                    c.getOutputBuffer(index)?.apply { position(info.offset); limit(info.offset + info.size); get(data) }
                    c.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) { config = data; return }
                    if (data.isEmpty()) return
                    val isKey = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                    to?.sendVideo(if (isKey) config + data else data, isKey, info.presentationTimeUs)
                } catch (e: IllegalStateException) {
                    if (running) Log.w(TAG, "encoder output", e)
                }
            }
        }

        /** Makes the next frame a complete picture; at most twice a second, since those are big. */
        fun requestKeyframe() {
            val now = SystemClock.elapsedRealtime()
            if (!running || now - lastKey < 500) return
            lastKey = now
            handler.post {
                if (running) runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
            }
        }

        /** What other apps play. Calls, this one included, are never recorded; nor are apps that forbid it. */
        @SuppressLint("MissingPermission") // Only asked for once the microphone permission is given; else it fails and there's no sound.
        private fun startSound(p: MediaProjection) {
            val rec = runCatching {
                AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
                    )
                    .setBufferSizeInBytes(OpusDecoder.FRAME_SHORTS * 2 * 8)
                    .setAudioPlaybackCaptureConfig(
                        AudioPlaybackCaptureConfiguration.Builder(p).addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
                    )
                    .build().also { it.startRecording() }
            }.onFailure { Log.w(TAG, "no phone sound", it) }.getOrNull()
            if (rec == null) { main.post { say("Sharing without the phone's sound.") }; return }
            Thread({
                val encoder = runCatching { Opus.encoderNew(128_000) }.getOrDefault(0L)
                try {
                    val pcm = ShortArray(OpusDecoder.FRAME_SHORTS)
                    val out = ByteArray(1500)
                    var quiet = 0
                    while (running && encoder != 0L) {
                        var got = 0
                        while (got < pcm.size && running) {
                            val n = rec.read(pcm, got, pcm.size - got)
                            if (n < 0) return@Thread
                            got += n
                        }
                        if (got < pcm.size) break
                        // Nothing playing: stop sending after half a second of silence.
                        quiet = if (pcm.all { it.toInt() == 0 }) quiet + 1 else 0
                        val c = to ?: continue
                        if (quiet == 25) c.stopTalking()
                        if (quiet >= 25) continue
                        val n = Opus.encode(encoder, pcm, out)
                        if (n > 0) c.sendOpus(out.copyOf(n))
                    }
                } finally {
                    if (encoder != 0L) Opus.encoderFree(encoder)
                    runCatching { rec.stop() }
                    rec.release()
                }
            }, "screen-share-sound").apply { isDaemon = true; start() }
        }

        fun close() {
            running = false
            to = null
            handler.post {
                runCatching { display?.release() }
                runCatching { codec.stop() }
                runCatching { codec.release() }
                runCatching { surface?.release() }
                thread.quitSafely()
            }
        }
    }

    private companion object {
        const val TAG = "Screen"
        /** 720p, 30 frames a second: what everyone can share without Nitro. */
        const val SHORT_SIDE = 720f
        const val FPS = 30
        const val BITRATE = 2_500_000
    }
}
