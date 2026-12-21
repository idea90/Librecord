package io.github.idea90.cordial.voice

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.util.Log
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Captures the microphone and hands it over in 20 ms frames.
 *
 * It uses the VOICE_COMMUNICATION source, which lets the phone apply its own echo cancellation
 * and noise suppression, and also switches on the platform effects where they exist. One capture
 * thread, started by [start], reads exactly 960 samples at 48 kHz (20 ms) with a blocking read,
 * which is what keeps the pace. It owns the AudioRecord and the effects and frees them when it
 * stops, so [close] returns at once.
 *
 * [onFrame] runs on the capture thread, once per frame: encode and send quickly, and hop to
 * another thread for anything slow. Each frame is a fresh array (interleaved stereo, left = right,
 * 1920 shorts, which is what the Opus encoder is set up for), so the callback may keep it.
 *
 * Voice activity: `speaking` is true while the frame is louder than [threshold], and stays true
 * for 300 ms after the last loud frame so the ends of words are not cut off.
 */
class AudioIn(
    private val onFrame: (pcm: ShortArray, speaking: Boolean) -> Unit,
) : AutoCloseable {
    /** Loudness (dBFS, RMS) above which a frame counts as speech. */
    @Volatile var threshold: Float = -50f

    /** Loudness of the last frame, 0..1 (RMS), for a level meter. */
    @Volatile var level: Float = 0f

    /**
     * While true the mic stays open (so unmuting is instant) but nothing is reported: no frames
     * reach [onFrame] and the meter reads zero, which saves CPU and network.
     */
    @Volatile var muted: Boolean = false

    @Volatile private var running = false
    private var thread: Thread? = null

    /**
     * Opens the microphone and starts capturing. Returns false if that is not possible, for example
     * without the RECORD_AUDIO permission. Calling it again while running does nothing and returns true.
     */
    @Synchronized
    fun start(): Boolean {
        if (running) return true
        val record = try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val size = max(min, FRAME * 2 * 4)
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                size,
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "microphone: no permission", e)
            return false
        } catch (e: Throwable) {
            Log.w(TAG, "microphone: cannot create AudioRecord", e)
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            Log.w(TAG, "microphone: AudioRecord not initialised")
            runCatching { record.release() }
            return false
        }
        val effects = ArrayList<AudioEffect>()
        val session = record.audioSessionId
        runCatching {
            val e = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(session) else null
            if (e != null) { e.setEnabled(true); effects.add(e) }
        }
        runCatching {
            val e = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(session) else null
            if (e != null) { e.setEnabled(true); effects.add(e) }
        }
        runCatching {
            val e = if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(session) else null
            if (e != null) { e.setEnabled(true); effects.add(e) }
        }
        try {
            record.startRecording()
        } catch (e: Throwable) {
            Log.w(TAG, "microphone: cannot start recording", e)
            effects.forEach { runCatching { it.release() } }
            runCatching { record.release() }
            return false
        }
        running = true
        thread = Thread({ capture(record, effects) }, "voice-capture").apply {
            isDaemon = true
            start()
        }
        return true
    }

    private fun capture(record: AudioRecord, effects: List<AudioEffect>) {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val mono = ShortArray(FRAME)
        var hang = 0
        try {
            while (running) {
                // Read exactly one frame; a short read just continues where it left off.
                var got = 0
                while (got < FRAME && running) {
                    val n = record.read(mono, got, FRAME - got, AudioRecord.READ_BLOCKING)
                    if (n < 0) {
                        Log.w(TAG, "microphone: read failed ($n)")
                        return
                    }
                    got += n
                }
                if (got < FRAME) break

                if (muted) {
                    level = 0f
                    hang = 0
                    continue
                }

                var sum = 0.0
                for (s in mono) sum += s.toDouble() * s
                val rms = sqrt(sum / FRAME) / 32768.0
                level = rms.toFloat().coerceIn(0f, 1f)
                val db = if (rms > 0.0) 20 * log10(rms) else -120.0
                if (db > threshold) hang = HANG_FRAMES else if (hang > 0) hang--
                val speaking = db > threshold || hang > 0

                val stereo = ShortArray(FRAME * 2)
                for (i in 0 until FRAME) {
                    stereo[2 * i] = mono[i]
                    stereo[2 * i + 1] = mono[i]
                }
                onFrame(stereo, speaking)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "microphone: capture stopped", e)
        } finally {
            running = false
            level = 0f
            runCatching { record.stop() }
            effects.forEach { runCatching { it.release() } }
            runCatching { record.release() }
        }
    }

    /** Stops capturing. Returns at once; the capture thread frees the microphone shortly after. Safe to call twice. */
    @Synchronized
    override fun close() {
        running = false
        // The AudioRecord belongs to the capture thread; closing only flips the flag. A blocked
        // read returns within one frame (20 ms) because the recorder keeps delivering samples.
        thread = null
    }

    private companion object {
        const val TAG = "Voice"
        const val RATE = 48000
        /** Samples per channel in 20 ms. */
        const val FRAME = 960
        /** 300 ms of 20 ms frames. */
        const val HANG_FRAMES = 15
    }
}
