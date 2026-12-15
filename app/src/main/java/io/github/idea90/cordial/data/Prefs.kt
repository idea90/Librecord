package io.github.idea90.cordial.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** A folder of servers in the server list. Kept in Cordial only, not on your Discord account. */
data class Folder(val id: String, val name: String, val guildIds: List<String>, val color: Int? = null)

/** Cordial's own settings, saved on the phone and kept as Compose state. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("cordial_prefs", Context.MODE_PRIVATE)

    var notifications by mutableStateOf(sp.getBoolean("notifications", true))
        private set
    var notifySound by mutableStateOf(sp.getBoolean("notify_sound", true))
        private set
    /** "blue" for Cordial's blue, "you" for Material You colors from the wallpaper. */
    var theme by mutableStateOf(sp.getString("theme", "blue") ?: "blue")
        private set
    var amoled by mutableStateOf(sp.getBoolean("amoled", false))
        private set
    var textScale by mutableFloatStateOf(sp.getFloat("text_scale", 1f))
        private set
    var compact by mutableStateOf(sp.getBoolean("compact", false))
        private set
    var sendTyping by mutableStateOf(sp.getBoolean("send_typing", true))
        private set
    var showEmbeds by mutableStateOf(sp.getBoolean("show_embeds", true))
        private set
    var autoplayGifs by mutableStateOf(sp.getBoolean("autoplay_gifs", true))
        private set
    var hideNsfw by mutableStateOf(sp.getBoolean("hide_nsfw", true))
        private set
    /** online, idle, dnd or invisible. */
    var status by mutableStateOf(sp.getString("status", "online") ?: "online")
        private set
    var customStatus by mutableStateOf(sp.getString("custom_status", "") ?: "")
        private set
    /** Server ids in the order you put them, empty to use Discord's order. */
    var serverOrder by mutableStateOf(readList("server_order"))
        private set
    var folders by mutableStateOf(readFolders())
        private set
    var foldersFromDiscord by mutableStateOf(sp.getBoolean("folders_from_discord", true))
        private set

    @JvmName("changeNotifications") fun setNotifications(v: Boolean) { notifications = v; sp.edit().putBoolean("notifications", v).apply() }
    @JvmName("changeNotifySound") fun setNotifySound(v: Boolean) { notifySound = v; sp.edit().putBoolean("notify_sound", v).apply() }
    @JvmName("changeTheme") fun setTheme(v: String) { theme = v; sp.edit().putString("theme", v).apply() }
    @JvmName("changeAmoled") fun setAmoled(v: Boolean) { amoled = v; sp.edit().putBoolean("amoled", v).apply() }
    @JvmName("changeTextScale") fun setTextScale(v: Float) { textScale = v; sp.edit().putFloat("text_scale", v).apply() }
    @JvmName("changeCompact") fun setCompact(v: Boolean) { compact = v; sp.edit().putBoolean("compact", v).apply() }
    @JvmName("changeSendTyping") fun setSendTyping(v: Boolean) { sendTyping = v; sp.edit().putBoolean("send_typing", v).apply() }
    @JvmName("changeShowEmbeds") fun setShowEmbeds(v: Boolean) { showEmbeds = v; sp.edit().putBoolean("show_embeds", v).apply() }
    @JvmName("changeAutoplayGifs") fun setAutoplayGifs(v: Boolean) { autoplayGifs = v; sp.edit().putBoolean("autoplay_gifs", v).apply() }
    @JvmName("changeHideNsfw") fun setHideNsfw(v: Boolean) { hideNsfw = v; sp.edit().putBoolean("hide_nsfw", v).apply() }
    @JvmName("changeStatus") fun setStatus(v: String) { status = v; sp.edit().putString("status", v).apply() }
    @JvmName("changeCustomStatus") fun setCustomStatus(v: String) { customStatus = v; sp.edit().putString("custom_status", v).apply() }

    @JvmName("changeServerOrder") fun setServerOrder(ids: List<String>) {
        serverOrder = ids
        sp.edit().putString("server_order", JSONArray(ids).toString()).apply()
    }

    @JvmName("changeFolders") fun setFolders(list: List<Folder>, fromDiscord: Boolean = false) {
        folders = list
        foldersFromDiscord = fromDiscord
        val a = JSONArray()
        for (f in list) {
            a.put(
                JSONObject().put("id", f.id).put("name", f.name).put("guilds", JSONArray(f.guildIds))
                    .put("color", f.color ?: JSONObject.NULL)
            )
        }
        sp.edit().putString("folders", a.toString()).putBoolean("folders_from_discord", fromDiscord).apply()
    }

    private fun readList(key: String): List<String> = runCatching {
        val a = JSONArray(sp.getString(key, "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun readFolders(): List<Folder> = runCatching {
        val a = JSONArray(sp.getString("folders", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val g = o.getJSONArray("guilds")
            Folder(
                id = o.getString("id"),
                name = o.optString("name"),
                guildIds = (0 until g.length()).map { g.getString(it) },
                color = if (o.isNull("color")) null else o.optInt("color"),
            )
        }
    }.getOrDefault(emptyList())
}
