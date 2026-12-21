package io.github.idea90.cordial.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Mixes the voices of everyone in the call and plays them.
 *
 * Threading: the network thread calls [push] with each speaker's Opus frame and its RTP sequence
 * number; that only files the bytes away. One playback thread, started by [start], decodes,
 * mixes and writes to the AudioTrack every 20 ms (the blocking write keeps the pace). It owns the
 * AudioTrack and the decoders and frees them when it stops, so [close] returns at once.
 *
 * Each speaker has a jitter buffer ordered by sequence number:
 * - Playback starts once [TARGET] frames (60 ms) are waiting, which rides out network jitter.
 * - A missing frame is filled in by Opus's loss concealment instead of a gap of silence.
 * - Packets that turn up after their slot has played are thrown away.
 * - If more than [MAX_QUEUE] frames pile up (the network caught up in a burst), the oldest are
 *   skipped so the delay drops back instead of staying high.
 * - When a speaker stops, a few frames are concealed, then they go quiet until they talk again.
 */
class AudioOut(private val usage: Int = AudioAttributes.USAGE_MEDIA) : AutoCloseable {
    /** When true, everything is decoded and consumed as usual, but only silence is played. */
    @Volatile var deafened: Boolean = false

    /**
     * Called about every 100 ms with each recently active speaker's loudness (0..1, RMS), keyed by
     * user id. It runs on the playback thread: hop to the main thread before touching the UI.
     */
    @Volatile var onLevels: ((Map<Long, Float>) -> Unit)? = null

    private class Packet(val seq: Int, val frame: ByteArray)

    private class Source {
        // Guarded by `queue`:
        /** Waiting frames, oldest sequence first. */
        val queue = ArrayList<Packet>()
        var lastPushMs = SystemClock.elapsedRealtime()
        /** Set when the playback thread has removed this source; pushes must start a new one. */
        var removed = false
        // Playback thread only (and `queue` lock for `next`, read by push to drop late packets):
        var playing = false
        /** The sequence number to play next, while playing. */
        var next = 0
        var concealed = 0
        var decoder: OpusDecoder? = null
        var sumSquares = 0.0
        var sampleCount = 0
    }

    private val sources = ConcurrentHashMap<Long, Source>()
    private val volumes = ConcurrentHashMap<Long, Float>()
    @Volatile private var running = false
    @Volatile private var closed = false
    private var thread: Thread? = null

    /** Sets how loud one speaker is, 0f (mute) to 2f (double). Default 1f. */
    fun setVolume(source: Long, volume: Float) {
        volumes[source] = volume.coerceIn(0f, 2f)
    }

    /**
     * Files one Opus frame from a speaker, with its RTP sequence number (0..65535). Safe to call
     * from the network thread: it never waits on audio, never throws, and does nothing after [close].
     */
    fun push(source: Long, seq: Int, frame: ByteArray) {
        try {
            while (!closed) {
                val s = sources.getOrPut(source) { Source() }
                synchronized(s.queue) {
                    if (s.removed) return@synchronized // being dropped as idle; try again
                    s.lastPushMs = SystemClock.elapsedRealtime()
                    // Its slot already played: too late to use.
                    if (s.playing && seqDiff(seq, s.next) < 0) return
                    insert(s.queue, Packet(seq and 0xFFFF, frame))
                    return
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Inserts in sequence order (usually at the end), ignoring duplicates. */
    private fun insert(q: ArrayList<Packet>, p: Packet) {
        var i = q.size
        while (i > 0 && seqDiff(q[i - 1].seq, p.seq) > 0) i--
        if (i > 0 && q[i - 1].seq == p.seq) return
        q.add(i, p)
    }

    /** Starts the playback thread (which opens the speaker). Does nothing if already started. */
    @Synchronized
    fun start() {
        if (running || closed) return
        running = true
        thread = Thread({ loop() }, "voice-audio-out").apply {
            isDaemon = true
            start()
        }
    }

    /** Stops playback. Returns at once; the playback thread frees the speaker and decoders. */
    override fun close() {
        if (closed) return
        closed = true
        running = false
        if (thread == null) freeSources() // never started: nothing else will clean up
    }

    private fun freeSources() {
        for (s in sources.values) {
            try { s.decoder?.close() } catch (_: Exception) {}
            s.decoder = null
        }
        sources.clear()
    }

    private fun buildTrack(): AudioTrack {
        val format = AudioFormat.Builder()
            .setSampleRate(OpusDecoder.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val min = AudioTrack.getMinBufferSize(
            OpusDecoder.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        )
        // Two frames of headroom: enough to never starve, small enough to keep the delay low.
        val bytes40ms = OpusDecoder.FRAME_SHORTS * 2 * 2
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(max(min, bytes40ms))
            .build()
    }

    private fun loop() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: Exception) {
        }
        var track: AudioTrack? = null
        try {
            val t = buildTrack()
            track = t
            val mix = IntArray(OpusDecoder.FRAME_SHORTS)
            val out = ShortArray(OpusDecoder.FRAME_SHORTS)
            val levels = HashMap<Long, Float>()
            var tick = 0
            // One silent frame first so the first play() doesn't underrun.
            t.write(out, 0, out.size)
            t.play()
            while (running) {
                mix.fill(0)
                val now = SystemClock.elapsedRealtime()
                for ((id, s) in sources) {
                    val pcm = nextPcm(id, s, now) ?: continue
                    val vol = volumes[id] ?: 1f
                    val n = minOf(pcm.size, mix.size)
                    var sq = 0.0
                    for (i in 0 until n) {
                        val v = pcm[i].toInt()
                        sq += v.toDouble() * v
                        mix[i] += if (vol == 1f) v else (v * vol).toInt()
                    }
                    s.sumSquares += sq
                    s.sampleCount += n
                }
                if (deafened) {
                    out.fill(0)
                } else {
                    for (i in out.indices) {
                        out[i] = mix[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    }
                }
                // Blocking write: this is also the 20 ms clock of the loop.
                if (t.write(out, 0, out.size) < 0) break

                if (++tick >= LEVEL_TICKS) {
                    tick = 0
                    report(levels)
                }
            }
        } catch (e: Exception) {
            // Audio is gone (track released, device error): just stop.
            Log.w(TAG, "Audio output stopped", e)
        } finally {
            running = false
            closed = true
            track?.let {
                try { it.pause(); it.flush() } catch (_: Exception) {}
                try { it.release() } catch (_: Exception) {}
            }
            freeSources()
        }
    }

    /**
     * The PCM to play this tick for [s], or null for silence. Decodes the next frame in order,
     * conceals a missing one, and handles buffering, catching up and dropping quiet speakers.
     */
    private fun nextPcm(id: Long, s: Source, now: Long): ShortArray? {
        var frame: ByteArray? = null
        var conceal = false
        var idle = false
        synchronized(s.queue) {
            val q = s.queue
            if (!s.playing) {
                if (q.size >= TARGET) {
                    s.playing = true
                    s.next = q[0].seq
                    s.concealed = 0
                } else if (q.isEmpty() && now - s.lastPushMs > IDLE_MS) {
                    s.removed = true
                    sources.remove(id, s)
                    idle = true
                }
            }
            if (s.playing) {
                // Fell behind (a burst arrived): skip ahead to keep the delay low.
                if (q.size > MAX_QUEUE) {
                    while (q.size > TARGET) q.removeAt(0)
                    s.next = q[0].seq
                }
                // Throw away anything older than what's due.
                while (q.isNotEmpty() && seqDiff(q[0].seq, s.next) < 0) q.removeAt(0)
                when {
                    q.isNotEmpty() && q[0].seq == s.next -> {
                        frame = q.removeAt(0).frame
                        s.concealed = 0
                    }
                    s.concealed < MAX_CONCEAL -> {
                        // Missing (lost, or late): fill in a guess rather than a gap.
                        conceal = true
                        s.concealed++
                    }
                    else -> {
                        // They stopped talking: go quiet and wait to buffer up again.
                        // Anything still queued is newer; it starts the next stretch of talk.
                        s.playing = false
                    }
                }
                if (frame != null || conceal) s.next = (s.next + 1) and 0xFFFF
            }
        }
        if (idle) {
            try { s.decoder?.close() } catch (_: Exception) {}
            s.decoder = null
            return null
        }
        if (frame == null && !conceal) return null
        val dec = s.decoder ?: OpusDecoder().also { s.decoder = it }
        return try { if (conceal) dec.conceal() else dec.decode(frame!!) } catch (_: Exception) { null }
    }

    private fun report(levels: HashMap<Long, Float>) {
        levels.clear()
        for ((id, s) in sources) {
            if (s.sampleCount > 0) {
                levels[id] = (sqrt(s.sumSquares / s.sampleCount) / 32768.0).toFloat().coerceIn(0f, 1f)
            }
            s.sumSquares = 0.0
            s.sampleCount = 0
        }
        val cb = onLevels ?: return
        try { cb(HashMap(levels)) } catch (_: Exception) {}
    }

    private companion object {
        const val TAG = "Voice"
        /** Frames buffered before a speaker starts playing: 60 ms. */
        const val TARGET = 3
        /** More than this waiting (160 ms) and we skip ahead. */
        const val MAX_QUEUE = 8
        /** Missing frames filled in before treating the speaker as stopped. */
        const val MAX_CONCEAL = 3
        const val IDLE_MS = 2000L
        /** Report speaking levels every 5 frames (100 ms). */
        const val LEVEL_TICKS = 5

        /** a − b for 16-bit sequence numbers that wrap around. */
        fun seqDiff(a: Int, b: Int): Int {
            val d = (a - b) and 0xFFFF
            return if (d >= 0x8000) d - 0x10000 else d
        }
    }
}
