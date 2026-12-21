package io.github.idea90.cordial.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** A folder of servers in the server list. Kept in Librecord only, not on your Discord account. */
data class Folder(val id: String, val name: String, val guildIds: List<String>, val color: Int? = null)

/** Librecord's own settings, saved on the phone and kept as Compose state. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("cordial_prefs", Context.MODE_PRIVATE)
    private val app = context.applicationContext

    /** True when Data saver applies right now. */
    fun savingData(): Boolean = when (dataSaver) {
        "always" -> true
        "mobile" -> runCatching {
            app.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
        }.getOrDefault(false)
        else -> false
    }

    /** Plugins: themes, looks, shortcuts and tweaks from small JSON files. */
    val plugins = PluginStore(app)

    /** Show what's playing on the phone as "Listening to …" on your profile. */
    var shareListening by mutableStateOf(sp.getBoolean("share_listening", true))
        private set
    @JvmName("changeShareListening") fun setShareListening(v: Boolean) { shareListening = v; sp.edit().putBoolean("share_listening", v).apply() }
    /** Show the game open on this phone, like Roblox, as "Playing …" on your profile. */
    var shareGames by mutableStateOf(sp.getBoolean("share_games", true))
        private set
    @JvmName("changeShareGames") fun setShareGames(v: Boolean) { shareGames = v; sp.edit().putBoolean("share_games", v).apply() }
    /** Turn Discord's Do Not Disturb on and off with the phone's. */
    var syncDnd by mutableStateOf(sp.getBoolean("sync_dnd", true))
        private set
    @JvmName("changeSyncDnd") fun setSyncDnd(v: Boolean) { syncDnd = v; sp.edit().putBoolean("sync_dnd", v).apply() }
    /** Your status before the phone's Do Not Disturb changed it, to go back to after; empty when it didn't. */
    var dndRestore: String
        get() = sp.getString("dnd_restore", "") ?: ""
        set(v) { sp.edit().putString("dnd_restore", v).apply() }
    /** Your own Discord application's id, which Discord needs before it shows album art. Empty for none. */
    var activityAppId by mutableStateOf(sp.getString("activity_app_id", "") ?: "")
        private set
    @JvmName("changeActivityAppId") fun setActivityAppId(v: String) { activityAppId = v; sp.edit().putString("activity_app_id", v).apply() }
    /** Find covers in Apple's iTunes catalog when the music app doesn't give a link. Sends the song's name to Apple. */
    var artLookup by mutableStateOf(sp.getBoolean("art_lookup", true))
        private set
    @JvmName("changeArtLookup") fun setArtLookup(v: Boolean) { artLookup = v; sp.edit().putBoolean("art_lookup", v).apply() }
    var notifications by mutableStateOf(sp.getBoolean("notifications", true))
        private set
    var notifySound by mutableStateOf(sp.getBoolean("notify_sound", true))
        private set
    /**
     * "blue" for colors grown from the accent, "you" for Material You colors from the wallpaper,
     * or the id of a full theme (Librecord's own, or "plugin-id/theme-id" from a plugin).
     */
    var theme by mutableStateOf(sp.getString("theme", "blue") ?: "blue")
        private set
    /** Use the font and shapes that come with a full theme. */
    var themeStyle by mutableStateOf(sp.getBoolean("theme_style", true))
        private set
    @JvmName("changeThemeStyle") fun setThemeStyle(v: Boolean) { themeStyle = v; sp.edit().putBoolean("theme_style", v).apply() }
    var amoled by mutableStateOf(sp.getBoolean("amoled", false))
        private set
    var textScale by mutableFloatStateOf(sp.getFloat("text_scale", 1f))
        private set
    /** How big the whole app is drawn: "compact", "default" or "comfortable". */
    var uiSize by mutableStateOf(sp.getString("ui_size", "default") ?: "default")
        private set
    @JvmName("changeUiSize") fun setUiSize(v: String) { uiSize = v; sp.edit().putString("ui_size", v).apply() }
    /** The home screen: "discord" (server rail and channels, with Chats and Servers tabs) or "hub". */
    var homeLayout by mutableStateOf(sp.getString("home_layout", "discord") ?: "discord")
        private set
    @JvmName("changeHomeLayout") fun setHomeLayout(v: String) { homeLayout = v; sp.edit().putString("home_layout", v).apply() }
    /** cozy, compact or bubbles. */
    var messageStyle by mutableStateOf(sp.getString("message_style", null) ?: if (sp.getBoolean("compact", false)) "compact" else "cozy")
        private set
    /** Compact layout, from your setting or a turned-on plugin. */
    val compact: Boolean get() = (plugins.look.messageStyle ?: messageStyle) == "compact"
    /** dark, light or system. */
    var themeMode by mutableStateOf(sp.getString("theme_mode", "dark") ?: "dark")
        private set
    /** The accent color as 0xRRGGBB, used when theme is "blue". */
    var accent by mutableIntStateOf(sp.getInt("accent", 0x3B82F6))
        private set
    /** How strongly the accent tints backgrounds, 0 to 1. */
    var tint by mutableFloatStateOf(sp.getFloat("tint", 0.35f))
        private set
    /** Match the open server's accent color to its icon. */
    var serverPalette by mutableStateOf(sp.getBoolean("server_palette", true))
        private set
    @JvmName("changeServerPalette") fun setServerPalette(v: Boolean) { serverPalette = v; sp.edit().putBoolean("server_palette", v).apply() }
    /** Roundness of cards, buttons and bubbles, 0 (square) to 2 (very round). */
    var roundness by mutableFloatStateOf(sp.getFloat("roundness", 1f))
        private set
    /** default, serif, mono or condensed. */
    var font by mutableStateOf(sp.getString("font", "default") ?: "default")
        private set
    /** circle, rounded or square. */
    var avatarShape by mutableStateOf(sp.getString("avatar_shape", "circle") ?: "circle")
        private set
    var avatarSize by mutableIntStateOf(sp.getInt("avatar_size", 40))
        private set
    /** morph, circle, rounded or square. */
    var serverShape by mutableStateOf(sp.getString("server_shape", "morph") ?: "morph")
        private set
    /** Space between messages from different people, 0.5 to 2. */
    var spacing by mutableFloatStateOf(sp.getFloat("spacing", 1f))
        private set
    var roleColors by mutableStateOf(sp.getBoolean("role_colors", true))
        private set
    /** DMs pinned to the top of Chats, in order. */
    var pinnedChats by mutableStateOf(readList("pinned_chats"))
        private set
    /** Servers pinned as cards on the home screen, in order. */
    var pinnedServers by mutableStateOf(readList("pinned_servers"))
        private set
    /** Servers you opened lately, newest first. */
    var recentServers by mutableStateOf(readList("recent_servers"))
        private set
    /** Pins or unpins a server card. Returns true when it is now pinned. */
    fun togglePinnedServer(id: String): Boolean {
        val on = id !in pinnedServers
        pinnedServers = if (on) pinnedServers + id else pinnedServers - id
        sp.edit().putString("pinned_servers", JSONArray(pinnedServers).toString()).apply()
        return on
    }
    fun touchServer(id: String) {
        if (recentServers.firstOrNull() == id) return
        recentServers = (listOf(id) + recentServers.filter { it != id }).take(12)
        sp.edit().putString("recent_servers", JSONArray(recentServers).toString()).apply()
    }
    /** Unsent text for each channel, kept when you leave it. */
    val drafts = androidx.compose.runtime.mutableStateMapOf<String, String>().apply { putAll(readMap("drafts")) }
    /** Words that notify you anywhere they're said, unless the channel is muted. */
    var keywords by mutableStateOf(readList("keywords"))
        private set
    /** No sound between these times, in minutes after midnight. */
    var quietHours by mutableStateOf(sp.getBoolean("quiet_hours", false))
        private set
    var quietFrom by mutableStateOf(sp.getInt("quiet_from", 22 * 60))
        private set
    var quietTo by mutableStateOf(sp.getInt("quiet_to", 7 * 60))
        private set
    /** Messages you saved in Librecord, newest first. Kept on the phone only. */
    val saved = androidx.compose.runtime.mutableStateListOf<Message>().apply { addAll(readMessages("saved")) }
    /** Reminders waiting to go off, soonest first. */
    val reminders = androidx.compose.runtime.mutableStateListOf<Reminder>().apply { addAll(readReminders()) }
    /** Messages waiting to be sent later, soonest first. Kept on the phone; the app sends them when it's time. */
    val scheduled = androidx.compose.runtime.mutableStateListOf<ScheduledMessage>().apply { addAll(readScheduled()) }
    /** A picture behind your messages (a content address), or empty for none. */
    var wallpaper by mutableStateOf(sp.getString("wallpaper", "") ?: "")
        private set
    /** How much the wallpaper is darkened or lightened behind messages, 0 to 1. */
    var wallpaperDim by mutableFloatStateOf(sp.getFloat("wallpaper_dim", 0.55f))
        private set
    /** off, mobile or always: smaller pictures and no auto-playing GIFs. */
    var dataSaver by mutableStateOf(sp.getString("data_saver", "off") ?: "off")
        private set
    /** Pictures stay blurred until you tap them. */
    var hideMedia by mutableStateOf(sp.getBoolean("hide_media", false))
        private set
    /** App lock: a salted hash of your PIN, or empty when the lock is off. */
    var lockHash by mutableStateOf(sp.getString("lock_hash", "") ?: "")
        private set
    var lockBiometric by mutableStateOf(sp.getBoolean("lock_biometric", false))
        private set
    /** Seconds Librecord can be in the background before it locks again. */
    var lockDelay by mutableIntStateOf(sp.getInt("lock_delay", 60))
        private set
    val hasLock: Boolean get() = lockHash.isNotEmpty()
    /** system, 12 or 24. */
    var clock by mutableStateOf(sp.getString("clock", "system") ?: "system")
        private set
    var swipeGestures by mutableStateOf(sp.getBoolean("swipe_gestures", true))
        private set
    var quickReactions by mutableStateOf(readList("quick_reactions").ifEmpty { listOf("👍", "❤️", "😂", "😮", "😢", "🎉") })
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
    /** When the custom status clears itself (epoch millis), or 0 for never. */
    var customStatusEnd by mutableStateOf(sp.getLong("custom_status_end", 0L))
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
    @JvmName("changeCompact") fun setCompact(v: Boolean) = setMessageStyle(if (v) "compact" else "cozy")
    @JvmName("changeMessageStyle") fun setMessageStyle(v: String) { messageStyle = v; sp.edit().putString("message_style", v).apply() }
    @JvmName("changeThemeMode") fun setThemeMode(v: String) { themeMode = v; sp.edit().putString("theme_mode", v).apply() }
    @JvmName("changeAccent") fun setAccent(v: Int) { accent = v; sp.edit().putInt("accent", v).apply() }
    @JvmName("changeTint") fun setTint(v: Float) { tint = v; sp.edit().putFloat("tint", v).apply() }
    @JvmName("changeRoundness") fun setRoundness(v: Float) { roundness = v; sp.edit().putFloat("roundness", v).apply() }
    @JvmName("changeFont") fun setFont(v: String) { font = v; sp.edit().putString("font", v).apply() }
    @JvmName("changeAvatarShape") fun setAvatarShape(v: String) { avatarShape = v; sp.edit().putString("avatar_shape", v).apply() }
    @JvmName("changeAvatarSize") fun setAvatarSize(v: Int) { avatarSize = v; sp.edit().putInt("avatar_size", v).apply() }
    @JvmName("changeServerShape") fun setServerShape(v: String) { serverShape = v; sp.edit().putString("server_shape", v).apply() }
    @JvmName("changeSpacing") fun setSpacing(v: Float) { spacing = v; sp.edit().putFloat("spacing", v).apply() }
    @JvmName("changeKeywords") fun setKeywords(list: List<String>) {
        keywords = list
        sp.edit().putString("keywords", JSONArray(list).toString()).apply()
    }
    @JvmName("changeQuietHours") fun setQuietHours(on: Boolean, from: Int = quietFrom, to: Int = quietTo) {
        quietHours = on; quietFrom = from; quietTo = to
        sp.edit().putBoolean("quiet_hours", on).putInt("quiet_from", from).putInt("quiet_to", to).apply()
    }
    fun inQuietHours(): Boolean {
        if (!quietHours || quietFrom == quietTo) return false
        val now = java.util.Calendar.getInstance()
        val m = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        return if (quietFrom < quietTo) m in quietFrom until quietTo else m >= quietFrom || m < quietTo
    }
    fun isSaved(id: String): Boolean = saved.any { it.id == id }
    fun toggleSaved(m: Message, guildId: String?) {
        val at = saved.indexOfFirst { it.id == m.id }
        if (at >= 0) saved.removeAt(at) else saved.add(0, MessageCodec.fromJson(MessageCodec.toJson(m, guildId)))
        val a = JSONArray()
        for (x in saved) a.put(MessageCodec.toJson(x, x.guildId))
        sp.edit().putString("saved", a.toString()).apply()
    }
    fun addReminder(r: Reminder) {
        reminders.add(r)
        reminders.sortBy { it.at }
        writeReminders()
    }
    fun removeReminder(id: String): Reminder? {
        val at = reminders.indexOfFirst { it.id == id }
        if (at < 0) return null
        val r = reminders.removeAt(at)
        writeReminders()
        return r
    }
    private fun writeReminders() {
        val a = JSONArray()
        for (r in reminders) a.put(JSONObject().put("id", r.id).put("at", r.at).put("message", MessageCodec.toJson(r.message, r.message.guildId)))
        sp.edit().putString("reminders", a.toString()).commit()
    }
    private fun readReminders(): List<Reminder> = runCatching {
        val a = JSONArray(sp.getString("reminders", "[]"))
        (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                Reminder(o.getString("id"), o.getLong("at"), MessageCodec.fromJson(o.getJSONObject("message")))
            }.getOrNull()
        }.sortedBy { it.at }
    }.getOrDefault(emptyList())
    fun addScheduled(s: ScheduledMessage) {
        scheduled.add(s)
        scheduled.sortBy { it.at }
        writeScheduled()
    }
    fun removeScheduled(id: String): ScheduledMessage? {
        val at = scheduled.indexOfFirst { it.id == id }
        if (at < 0) return null
        val s = scheduled.removeAt(at)
        writeScheduled()
        return s
    }
    private fun writeScheduled() {
        val a = JSONArray()
        for (s in scheduled) a.put(s.toJson())
        sp.edit().putString("scheduled", a.toString()).commit()
    }
    private fun readScheduled(): List<ScheduledMessage> = runCatching {
        val a = JSONArray(sp.getString("scheduled", "[]"))
        (0 until a.length()).mapNotNull { i -> runCatching { ScheduledMessage.fromJson(a.getJSONObject(i)) }.getOrNull() }.sortedBy { it.at }
    }.getOrDefault(emptyList())
    private fun readMessages(key: String): List<Message> = runCatching {
        val a = JSONArray(sp.getString(key, "[]"))
        (0 until a.length()).mapNotNull { i -> runCatching { MessageCodec.fromJson(a.getJSONObject(i)) }.getOrNull() }
    }.getOrDefault(emptyList())
    @JvmName("changeWallpaper") fun setWallpaper(v: String) { wallpaper = v; sp.edit().putString("wallpaper", v).apply() }
    @JvmName("changeWallpaperDim") fun setWallpaperDim(v: Float) { wallpaperDim = v; sp.edit().putFloat("wallpaper_dim", v).apply() }
    @JvmName("changeDataSaver") fun setDataSaver(v: String) { dataSaver = v; sp.edit().putString("data_saver", v).apply() }
    @JvmName("changeHideMedia") fun setHideMedia(v: Boolean) { hideMedia = v; sp.edit().putBoolean("hide_media", v).apply() }
    @JvmName("changeLockBiometric") fun setLockBiometric(v: Boolean) { lockBiometric = v; sp.edit().putBoolean("lock_biometric", v).apply() }
    @JvmName("changeLockDelay") fun setLockDelay(v: Int) { lockDelay = v; sp.edit().putInt("lock_delay", v).apply() }
    /** Sets the PIN, or turns the lock off with null. */
    fun setPin(pin: String?) {
        if (pin == null) {
            lockHash = ""; lockBiometric = false
            sp.edit().remove("lock_hash").remove("lock_salt").putBoolean("lock_biometric", false).apply()
            return
        }
        val salt = java.util.UUID.randomUUID().toString()
        lockHash = hashPin(pin, salt)
        sp.edit().putString("lock_hash", lockHash).putString("lock_salt", salt).apply()
    }
    fun checkPin(pin: String): Boolean {
        val salt = sp.getString("lock_salt", "") ?: ""
        return hasLock && java.security.MessageDigest.isEqual(hashPin(pin, salt).toByteArray(), lockHash.toByteArray())
    }
    private fun hashPin(pin: String, salt: String): String {
        val f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = javax.crypto.spec.PBEKeySpec(pin.toCharArray(), salt.toByteArray(), 20_000, 256)
        return android.util.Base64.encodeToString(f.generateSecret(spec).encoded, android.util.Base64.NO_WRAP)
    }
    @JvmName("changePinnedChats") fun setPinnedChats(ids: List<String>) {
        pinnedChats = ids
        sp.edit().putString("pinned_chats", JSONArray(ids).toString()).apply()
    }
    fun setDraft(channelId: String, text: String) {
        if (text.isBlank()) {
            if (drafts.remove(channelId) == null) return
        } else {
            if (drafts[channelId] == text) return
            drafts[channelId] = text
        }
        val o = JSONObject()
        drafts.forEach { (k, v) -> o.put(k, v) }
        sp.edit().putString("drafts", o.toString()).apply()
    }
    @JvmName("changeRoleColors") fun setRoleColors(v: Boolean) { roleColors = v; sp.edit().putBoolean("role_colors", v).apply() }
    @JvmName("changeClock") fun setClock(v: String) { clock = v; sp.edit().putString("clock", v).apply() }
    @JvmName("changeSwipeGestures") fun setSwipeGestures(v: Boolean) { swipeGestures = v; sp.edit().putBoolean("swipe_gestures", v).apply() }
    @JvmName("changeQuickReactions") fun setQuickReactions(v: List<String>) {
        quickReactions = v
        sp.edit().putString("quick_reactions", JSONArray(v).toString()).apply()
    }

    /** Puts every look setting back to how Librecord ships. */
    fun resetLook() {
        sp.edit().apply {
            for (k in listOf(
                "theme", "theme_mode", "accent", "tint", "roundness", "font", "avatar_shape", "avatar_size",
                "server_shape", "spacing", "role_colors", "clock", "message_style", "compact", "amoled", "text_scale", "ui_size",
                "theme_style", "server_palette",
            )) remove(k)
        }.apply()
        theme = "blue"; themeMode = "dark"; accent = 0x3B82F6; tint = 0.35f; roundness = 1f; font = "default"
        avatarShape = "circle"; avatarSize = 40; serverShape = "morph"; spacing = 1f; roleColors = true
        clock = "system"; messageStyle = "cozy"; amoled = false; textScale = 1f; uiSize = "default"; themeStyle = true
        serverPalette = true
    }
    @JvmName("changeSendTyping") fun setSendTyping(v: Boolean) { sendTyping = v; sp.edit().putBoolean("send_typing", v).apply() }
    @JvmName("changeShowEmbeds") fun setShowEmbeds(v: Boolean) { showEmbeds = v; sp.edit().putBoolean("show_embeds", v).apply() }
    @JvmName("changeAutoplayGifs") fun setAutoplayGifs(v: Boolean) { autoplayGifs = v; sp.edit().putBoolean("autoplay_gifs", v).apply() }
    @JvmName("changeHideNsfw") fun setHideNsfw(v: Boolean) { hideNsfw = v; sp.edit().putBoolean("hide_nsfw", v).apply() }
    @JvmName("changeStatus") fun setStatus(v: String) { status = v; sp.edit().putString("status", v).apply() }
    @JvmName("changeCustomStatus") fun setCustomStatus(v: String) { customStatus = v; sp.edit().putString("custom_status", v).apply() }
    @JvmName("changeCustomStatusEnd") fun setCustomStatusEnd(v: Long) { customStatusEnd = v; sp.edit().putLong("custom_status_end", v).apply() }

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

    private fun readMap(key: String): Map<String, String> = runCatching {
        val o = JSONObject(sp.getString(key, "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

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
