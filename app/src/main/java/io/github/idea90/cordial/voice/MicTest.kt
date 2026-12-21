package io.github.idea90.cordial.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Records you, then plays it back the way others would hear it: the same microphone clean-up,
 * sensitivity and Opus encoding as a call. Nothing leaves the phone. Use from the main thread.
 */
class MicTest(private val settings: VoiceSettings) : AutoCloseable {
    enum class Phase { IDLE, RECORDING, PLAYING }

    var phase by mutableStateOf(Phase.IDLE)
        private set

    /** Whether the last recording had any sound loud enough to send; null before the first. */
    var heard by mutableStateOf<Boolean?>(null)
        private set

    /** Loudness right now, 0..1, for the meter. */
    val level: Float get() = rec?.input?.level ?: 0f

    private val main = Handler(Looper.getMainLooper())
    private var rec: Recording? = null
    @Volatile private var playing: Thread? = null

    private inner class Recording {
        private var active = true
        private var encoder = Opus.encoderNew(64_000)
        private val buf = ByteArray(1500)
        /** Opus frames in order; null where nothing would have been sent. */
        private val frames = ArrayList<ByteArray?>()
        val input: AudioIn = AudioIn(::frame)

        private fun frame(pcm: ShortArray, speaking: Boolean) = synchronized(this) {
            if (!active) return@synchronized
            input.threshold = settings.threshold
            val n = if (speaking || settings.pushToTalk) Opus.encode(encoder, pcm, buf) else 0
            frames.add(if (n > 0) buf.copyOf(n) else null)
            if (frames.size == MAX_FRAMES) main.post { if (rec === this) stopRecording() }
        }

        fun finish(): List<ByteArray?> {
            input.close()
            synchronized(this) {
                active = false
                if (encoder != 0L) Opus.encoderFree(encoder)
                encoder = 0L
                return frames
            }
        }
    }

    /** Starts recording. False when the microphone can't be opened. */
    fun start(): Boolean {
        if (phase != Phase.IDLE) return true
        if (!Dave.available) return false
        val r = Recording()
        r.input.threshold = settings.threshold
        if (!r.input.start()) { r.finish(); return false }
        rec = r
        phase = Phase.RECORDING
        return true
    }

    /** Stops recording and plays it back. */
    fun stopRecording() {
        val frames = rec?.finish() ?: return
        rec = null
        heard = frames.any { it != null }
        if (heard != true) { phase = Phase.IDLE; return }
        phase = Phase.PLAYING
        val t = Thread({
            runCatching { play(frames) }
            val me = Thread.currentThread()
            main.post { if (playing === me) { playing = null; phase = Phase.IDLE } }
        }, "mic-test-play")
        t.isDaemon = true
        playing = t
        t.start()
    }

    private fun play(frames: List<ByteArray?>) {
        val me = Thread.currentThread()
        val format = AudioFormat.Builder().setSampleRate(OpusDecoder.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        val min = AudioTrack.getMinBufferSize(OpusDecoder.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(format).setBufferSizeInBytes(maxOf(min, OpusDecoder.FRAME_SHORTS * 4)).build()
        try {
            OpusDecoder().use { dec ->
                val silence = ShortArray(OpusDecoder.FRAME_SHORTS)
                track.play()
                for (f in frames) {
                    if (playing !== me) return
                    val pcm = f?.let { dec.decode(it) } ?: silence
                    track.write(pcm, 0, pcm.size)
                }
                // Let what's still buffered play out.
                repeat(10) { track.write(silence, 0, silence.size) }
            }
        } finally {
            track.release()
        }
    }

    /** Stops whatever it's doing. */
    override fun close() {
        rec?.finish()
        rec = null
        playing = null
        phase = Phase.IDLE
    }

    private companion object {
        /** 10 seconds of 20 ms frames. */
        const val MAX_FRAMES = 500
    }
}
