package io.github.idea90.cordial.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** Short call sounds, made from sine waves so there are no files to ship. */
object CallSounds {
    /** [notes] play one after another, [noteMs] each; a note with two pitches plays both at once. */
    enum class Sound(internal val noteMs: Int, internal val fade: Boolean, internal vararg val notes: DoubleArray) {
        JOIN(110, true, doubleArrayOf(523.25), doubleArrayOf(783.99)),
        LEAVE(110, true, doubleArrayOf(783.99), doubleArrayOf(523.25)),
        UNMUTE(80, true, doubleArrayOf(659.25), doubleArrayOf(880.0)),
        MUTE(80, true, doubleArrayOf(659.25), doubleArrayOf(440.0)),
        RINGBACK(1000, false, doubleArrayOf(440.0, 480.0)),
    }

    private const val RATE = 48000
    private val player = Executors.newSingleThreadExecutor { r -> Thread(r, "call-sounds").apply { isDaemon = true } }

    /** Plays [s] where the call's sound goes. Returns at once. */
    fun play(s: Sound) {
        player.execute { runCatching { playNow(s) } }
    }

    private fun playNow(s: Sound) {
        val pcm = make(s)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        try {
            t.write(pcm, 0, pcm.size)
            t.play()
            Thread.sleep(pcm.size * 1000L / RATE + 120)
        } finally {
            t.release()
        }
    }

    internal fun make(s: Sound): ShortArray {
        val per = RATE * s.noteMs / 1000
        val edge = RATE * 5 / 1000 // 5 ms ramps, so notes don't click
        return ShortArray(per * s.notes.size) { i ->
            val note = s.notes[i / per]
            val n = i % per
            val ramp = min(1.0, min(n, per - 1 - n) / edge.toDouble())
            val decay = if (s.fade) exp(-3.0 * n / per) else 0.5
            val wave = note.sumOf { sin(2 * PI * it * n / RATE) } / note.size
            (wave * ramp * decay * 0.3 * Short.MAX_VALUE).toInt().toShort()
        }
    }
}
