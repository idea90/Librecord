package io.github.idea90.cordial.voice

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Your voice settings, saved on the phone. */
class VoiceSettings(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("voice_settings", Context.MODE_PRIVATE)

    /** Talk only while holding the button, instead of whenever you speak. */
    var pushToTalk by mutableStateOf(sp.getBoolean("ptt", false))
        private set
    @JvmName("changePushToTalk") fun setPushToTalk(v: Boolean) { pushToTalk = v; sp.edit().putBoolean("ptt", v).apply() }

    /** Short sounds for joining, leaving, muting and unmuting. */
    var sounds by mutableStateOf(sp.getBoolean("sounds", true))
        private set
    @JvmName("changeSounds") fun setSounds(v: Boolean) { sounds = v; sp.edit().putBoolean("sounds", v).apply() }

    /** Hear soundboard sounds people play in the call. */
    var soundboard by mutableStateOf(sp.getBoolean("soundboard", true))
        private set
    @JvmName("changeSoundboard") fun setSoundboard(v: Boolean) { soundboard = v; sp.edit().putBoolean("soundboard", v).apply() }

    /** How loud (dBFS) you must be before your voice is sent. Lower picks up quieter speech. */
    var threshold by mutableFloatStateOf(sp.getFloat("threshold", DEFAULT_THRESHOLD))
        private set
    @JvmName("changeThreshold") fun setThreshold(v: Float) { threshold = v; sp.edit().putFloat("threshold", v).apply() }

    companion object {
        const val DEFAULT_THRESHOLD = -40f
        /** The quietest level the meter and slider show. */
        const val FLOOR = -70f
    }
}
