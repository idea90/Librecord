package io.github.idea90.cordial.voice

/**
 * libopus, from the native `librecord_dave` library (Rust `opus` crate; libopus built in).
 * Callers check [Dave.available] first, which loads the library.
 */
object Opus {
    @JvmStatic external fun decoderNew(): Long
    @JvmStatic external fun decoderFree(handle: Long)
    /** Decodes [frame], or conceals a lost one when null, into [out]. Samples per channel, or -1. */
    @JvmStatic external fun decode(handle: Long, frame: ByteArray?, out: ShortArray): Int
    @JvmStatic external fun encoderNew(bitrate: Int): Long
    @JvmStatic external fun encoderFree(handle: Long)
    /** Encodes one 20 ms frame of interleaved stereo [pcm] into [out]; returns its length. */
    @JvmStatic external fun encode(handle: Long, pcm: ShortArray, out: ByteArray): Int
}

/**
 * Turns Discord's Opus voice frames (48 kHz, stereo, 20 ms) into PCM with libopus. Each call
 * gives back that frame's audio straight away, so playback never has to wait for a decoder.
 *
 * Not thread-safe: use one decoder per speaker, and only ever from one thread.
 */
class OpusDecoder : AutoCloseable {
    private var handle = runCatching { Opus.decoderNew() }.getOrDefault(0L)
    /** Room for the longest frame Opus allows (120 ms). */
    private val buf = ShortArray(5760 * CHANNELS)

    /** Decodes one frame into interleaved stereo PCM, or null if it couldn't be. */
    fun decode(frame: ByteArray): ShortArray? = run(frame)

    /** Makes up a plausible frame for one that was lost, so there's no gap. */
    fun conceal(): ShortArray? = run(null)

    private fun run(frame: ByteArray?): ShortArray? {
        if (handle == 0L) return null
        val n = runCatching { Opus.decode(handle, frame, buf) }.getOrDefault(-1)
        return if (n <= 0) null else buf.copyOf(n * CHANNELS)
    }

    override fun close() {
        if (handle != 0L) {
            runCatching { Opus.decoderFree(handle) }
            handle = 0L
        }
    }

    companion object {
        const val SAMPLE_RATE = 48000
        const val CHANNELS = 2
        /** Samples per channel in one 20 ms frame. */
        const val FRAME_SAMPLES = 960
        /** Shorts in one decoded frame (both channels). */
        const val FRAME_SHORTS = FRAME_SAMPLES * CHANNELS
    }
}
