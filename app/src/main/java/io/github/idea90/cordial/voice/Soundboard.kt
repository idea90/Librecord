package io.github.idea90.cordial.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One soundboard sound. [guildId] is null for Discord's own. */
data class BoardSound(val id: String, val name: String, val emoji: String?, val emojiId: String?, val guildId: String?)

/**
 * The soundboard. Playing a sound only tells Discord about it; Discord then tells everyone in the
 * call, you included, and each app plays the file itself. Main thread only.
 */
class Soundboard(
    context: Context,
    private val scope: CoroutineScope,
    private val voice: VoiceManager,
    private val fetch: suspend (guildId: String?) -> JSONArray,
) {
    /** Sounds by server id, with Discord's own under "". */
    val sounds = mutableStateMapOf<String, List<BoardSound>>()
    var failed by mutableStateOf(false)
        private set

    /** An emoji floating over someone in the call: a sound they played or a reaction. */
    data class Effect(val emoji: String?, val emojiId: String?, val n: Int)
    val effects = mutableStateMapOf<String, Effect>()
    private var count = 0

    private val folder = File(context.applicationContext.cacheDir, "soundboard")
    private val http = OkHttpClient()
    private val playing = HashSet<MediaPlayer>()

    fun load(guildId: String?) {
        failed = false
        for (g in listOfNotNull("", guildId)) if (g !in sounds) scope.launch {
            runCatching {
                val a = fetch(g.ifEmpty { null })
                sounds[g] = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optBoolean("available", true) }.map {
                    BoardSound(it.getString("sound_id"), it.optString("name"), it.text("emoji_name"), it.text("emoji_id"), g.ifEmpty { null })
                }
            }.onFailure { failed = true }
        }
    }

    private fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k).ifBlank { null }

    /** VOICE_CHANNEL_EFFECT_SEND: someone in the call played a sound or reacted. */
    fun onEffect(d: JSONObject) {
        val s = voice.status ?: return
        if (d.optString("channel_id") != s.channelId || s.phase != VoiceManager.Phase.CONNECTED) return
        val user = d.optString("user_id")
        val e = d.optJSONObject("emoji")
        val sound = d.text("sound_id")
        val shown = Effect(e?.text("name") ?: if (sound != null) "🔊" else null, e?.text("id"), ++count)
        effects[user] = shown
        scope.launch {
            delay(2500)
            if (effects[user] == shown) effects.remove(user)
        }
        if (sound != null && sound.all { it.isDigit() } && !voice.deafened && voice.settings.soundboard) {
            // Louder or quieter with the person, like their voice.
            val volume = (d.optDouble("sound_volume", 1.0) * voice.volumeOf(user)).toFloat().coerceIn(0f, 1f)
            scope.launch { play(sound, volume) }
        }
    }

    private suspend fun play(id: String, volume: Float) {
        val file = runCatching { withContext(Dispatchers.IO) { download(id) } }
            .onFailure { Log.w("Voice", "soundboard sound: ${it.message}") }.getOrNull() ?: return
        // Left the call while it downloaded, or people are spamming.
        if (voice.status?.phase != VoiceManager.Phase.CONNECTED || playing.size >= 6) return
        val p = MediaPlayer()
        playing.add(p)
        val done = { playing.remove(p); p.release() }
        runCatching {
            p.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            )
            p.setDataSource(file.path)
            p.setVolume(volume, volume)
            p.setOnCompletionListener { done() }
            p.setOnErrorListener { _, _, _ -> file.delete(); done(); true }
            p.setOnPreparedListener { it.start() }
            p.prepareAsync()
        }.onFailure { done() }
    }

    private fun download(id: String): File {
        val f = File(folder, id)
        if (f.length() > 0) return f
        folder.mkdirs()
        http.newCall(Request.Builder().url("https://cdn.discordapp.com/soundboard-sounds/$id").build()).execute().use { r ->
            check(r.isSuccessful) { "answered ${r.code}" }
            val part = File.createTempFile(id, ".part", folder)
            part.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
            check(part.renameTo(f)) { "couldn't save" }
        }
        return f
    }

    /** Silences whatever is playing, when you leave or deafen. */
    fun stop() {
        playing.toList().forEach { runCatching { it.release() } }
        playing.clear()
        effects.clear()
    }
}
