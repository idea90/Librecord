package io.github.idea90.cordial.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import io.github.idea90.cordial.data.Parse.mapObjects
import io.github.idea90.cordial.data.Parse.str
import io.github.idea90.cordial.net.Gateway
import io.github.idea90.cordial.net.HttpException
import io.github.idea90.cordial.net.Rest
import io.github.idea90.cordial.net.Upload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

data class Typer(val userId: String, val name: String, val until: Long)

/** One row of a server's member list: a group header or a person. */
sealed class MemberRow {
    data class Header(val id: String, val count: Int) : MemberRow()
    data class Person(val user: User, val nick: String?, val roles: List<String>, val status: String) : MemberRow()
}

data class MemberListState(val rows: List<MemberRow>, val online: Int, val total: Int)

/** One thing on the server rail: a server, or a folder of servers. */
sealed class RailEntry {
    abstract val key: String
    data class Single(val guild: Guild) : RailEntry() { override val key get() = guild.id }
    data class Group(val folder: Folder, val guilds: List<Guild>) : RailEntry() { override val key get() = "f" + folder.id }
}

/**
 * Everything the app knows about the signed-in account, kept as Compose state so the
 * screens update by themselves. All changes happen on the main thread.
 */
class DiscordClient(context: Context, val userAgent: String) {
    private val tokens = TokenStore(context.applicationContext)
    val prefs = Prefs(context.applicationContext)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var token by mutableStateOf(tokens.token)
        private set
    var me by mutableStateOf<User?>(null)
        private set
    var meEmail by mutableStateOf<String?>(null)
        private set
    var state by mutableStateOf(Gateway.State.OFFLINE)
        private set
    /** True once the first READY arrived, so lists are filled in. */
    var ready by mutableStateOf(false)
        private set
    /** A short message for the user, shown once and then cleared by the UI. */
    var notice by mutableStateOf<String?>(null)
    /** Tells running plugins about each new message. Plugins never get the client or the token itself. */
    var onPluginMessage: ((Message) -> Unit)? = null

    /** True when [text] holds the sign-in token of any account on this phone. Used to block plugins from leaking one. */
    fun containsSecret(text: String): Boolean {
        val secrets = (listOfNotNull(token) + accounts.map { it.token }).filter { it.length >= 20 }
        return secrets.any { text.contains(it) }
    }
    /** True while the sign-in screen is open to add another account. */
    var addingAccount by mutableStateOf(false)

    val accounts = mutableStateListOf<SavedAccount>().apply { addAll(tokens.accounts) }

    val guilds = mutableStateListOf<Guild>()
    val dms = mutableStateListOf<Channel>()
    val readState = mutableStateMapOf<String, String>()
    val lastMessage = mutableStateMapOf<String, String>()
    val mentionCounts = mutableStateMapOf<String, Int>()
    val typing = mutableStateMapOf<String, List<Typer>>()
    val hasMore = mutableStateMapOf<String, Boolean>()
    /** True when the list holds older messages after a jump, and newer ones are not loaded. */
    val hasNewer = mutableStateMapOf<String, Boolean>()
    val loading = mutableStateMapOf<String, Boolean>()
    /** A message to scroll to and light up, per channel. */
    val highlight = mutableStateMapOf<String, String>()
    val guildSettings = mutableStateMapOf<String, GuildSettings>()
    val relationships = mutableStateListOf<Relationship>()
    val presence = mutableStateMapOf<String, String>()
    val customStatus = mutableStateMapOf<String, String>()
    /** Nicknames and roles, keyed "guildId:userId". */
    val members = mutableStateMapOf<String, MemberInfo>()
    val memberLists = mutableStateMapOf<String, MemberListState>()
    /** Who is in which voice channel, keyed "guildId:userId". */
    val voiceStates = mutableStateMapOf<String, VoiceState>()
    /** Threads and channels opened from links or forums that the lists don't hold. */
    val extraChannels = mutableStateMapOf<String, Channel>()

    private val messageLists = HashMap<String, SnapshotStateList<Message>>()
    private val users = HashMap<String, User>()
    /** Goes up when people arrive from a member lookup, so names drawn as unknown are drawn again. */
    var usersRevision by mutableStateOf(0)
        private set
    private val askedMembers = HashSet<String>()
    private val pendingMembers = HashMap<String, MutableSet<String>>()
    private var memberFlush: Job? = null

    /** Asks Discord who a mentioned person is, when they aren't known yet. Requests are batched. */
    fun resolveUser(guildId: String?, userId: String) {
        if (guildId == null || users.containsKey(userId) || !userId.all { it.isDigit() }) return
        if (!askedMembers.add("$guildId:$userId")) return
        pendingMembers.getOrPut(guildId) { HashSet() }.add(userId)
        if (memberFlush?.isActive == true) return
        memberFlush = scope.launch {
            delay(400)
            val batch = pendingMembers.toMap().mapValues { it.value.toList() }
            pendingMembers.clear()
            for ((gid, ids) in batch) for (chunk in ids.chunked(100)) {
                gateway?.sendOp(
                    8, JSONObject().put("guild_id", gid).put("user_ids", JSONArray(chunk)).put("presences", false),
                )
            }
        }
    }
    private val memberItems = HashMap<String, ArrayList<MemberRow?>>()
    private val memberSub = HashMap<String, String>()

    /** Set by the app to show notifications and clear them. */
    var onNotify: ((Message, Channel) -> Unit)? = null
    var onRead: ((String) -> Unit)? = null

    /** The channel on screen right now, set by the chat screen. */
    var openChannelId: String? = null
        set(value) {
            // Marked unread stays unread until you leave the chat and come back.
            if (value != field) manualUnread.clear()
            field = value
        }
    private val manualUnread = HashSet<String>()
    var visible = false
        set(value) {
            field = value
            if (value) {
                gateway?.reconnectIfOffline()
                openChannelId?.let { markRead(it) }
            }
        }

    private var rest: Rest? = null
    private var gateway: Gateway? = null
    /** When "typing" was last sent, per channel. */
    private val lastTypingSent = HashMap<String, Long>()
    /** One waiting ack per channel, so moving to another channel doesn't cancel this one's. */
    private val ackJobs = HashMap<String, Job>()
    /** Unknown channels being looked up (or that failed lately), with the messages waiting on them. */
    private val channelLookups = HashMap<String, ArrayList<Message>>()

    private val appContext: Context = context.applicationContext

    /** Voice channels and calls you join from this phone. */
    val voice = io.github.idea90.cordial.voice.VoiceManager(
        appContext, { op, d -> gateway?.sendOp(op, d) }, { me?.id }, userAgent,
        channelName = { id -> channel(id)?.let { if (it.isDm) it.title else it.name } },
        say = { notice = it },
    )

    val soundboard = io.github.idea90.cordial.voice.Soundboard(appContext, scope, voice) { gid -> api { it.soundboardSounds(gid) } }
        .also { b -> voice.onQuiet = { b.stop() } }

    /** Set by the app to ring for an incoming call, and to stop (null). */
    var onIncomingCall: ((Channel?) -> Unit)? = null

    /** Calls in DMs and groups. */
    val calls: io.github.idea90.cordial.voice.CallManager = io.github.idea90.cordial.voice.CallManager(
        scope, voice, { me?.id },
        peopleIn = { ch -> voiceIn(ch).map { it.userId } },
        ring = { ch -> chatAction("ring them") { it.ring(ch) } },
        stopRinging = { ch, users -> scope.launch { runCatching { rest?.stopRinging(ch, users) } } },
        onIncoming = { id -> incomingChanged(id) },
    )

    private fun incomingChanged(id: String?) {
        if (id == null) { onIncomingCall?.invoke(null); return }
        // From someone new, the DM may not be known yet.
        fetchChannel(id) { ch -> if (ch != null && calls.incoming == id) onIncomingCall?.invoke(ch) }
    }

    /** Asks whether a call is going on in a DM or group; the answer comes as CALL_CREATE. */
    fun checkCall(channelId: String) {
        if (channel(channelId)?.isDm == true) gateway?.sendOp(13, JSONObject().put("channel_id", channelId))
    }

    /** Keys in [voiceStates] of people in DM and group calls: one channel's, or all. */
    private fun dmVoiceKeys(channelId: String?): List<String> =
        voiceStates.entries.filter { it.key.startsWith(":") && (channelId == null || it.value.channelId == channelId) }.map { it.key }

    init {
        if (token != null) start()
        io.github.idea90.cordial.notify.NowPlaying.onChange = { nowPlayingChanged() }
        io.github.idea90.cordial.notify.NowPlaying.onDndChange = { phoneDndChanged(it) }
        watchGames()
    }

    /**
     * Matches your Discord status to the phone's Do Not Disturb: on sets Do Not Disturb, off puts back
     * what you had, unless you changed it yourself meanwhile. Invisible is left alone.
     */
    private fun phoneDndChanged(on: Boolean) {
        if (token == null) return
        if (on) {
            if (!prefs.syncDnd || prefs.status == "dnd" || prefs.status == "invisible") return
            prefs.dndRestore = prefs.status
            setStatus("dnd", prefs.customStatus)
        } else {
            val back = prefs.dndRestore
            prefs.dndRestore = ""
            if (back.isNotBlank() && prefs.status == "dnd") setStatus(back, prefs.customStatus)
        }
    }

    /** Checks every 20 seconds which game is open, while sharing games is on and allowed. */
    private fun watchGames() {
        scope.launch {
            while (true) {
                if (prefs.shareGames && token != null) {
                    // Cheap (only new usage events), and it sets Compose state, so it runs here on main.
                    val changed = runCatching { io.github.idea90.cordial.notify.GameWatch.check(appContext) }.getOrDefault(false)
                    if (changed) nowPlayingChanged()
                }
                delay(20_000)
            }
        }
    }

    /** "Playing Roblox", with how long it's been open. */
    private fun playingActivity(): JSONObject? {
        if (!prefs.shareGames || prefs.status == "invisible") return null
        val g = io.github.idea90.cordial.notify.GameWatch.game ?: return null
        val a = JSONObject().put("type", 0).put("name", g.name).put("timestamps", JSONObject().put("start", g.since))
        // The game's own icon, under your Discord app.
        val appId = prefs.activityAppId
        val icon = iconKeys[g.pkg]?.first
        if (appId.isNotBlank() && icon != null) {
            a.put("application_id", appId).put("assets", JSONObject().put("large_image", icon).put("large_text", g.name))
        }
        return a
    }

    // ---- Sign in, accounts and sign out ----

    fun signIn(newToken: String) {
        addingAccount = false
        gateway?.close()
        tokens.token = newToken
        token = newToken
        start()
    }

    fun switchAccount(acc: SavedAccount) {
        if (acc.token == token) return
        signIn(acc.token)
    }

    /** Signs out of the account in use. Switches to another saved account if there is one. */
    fun signOut() {
        val r = rest
        val current = token
        gateway?.close()
        gateway = null
        rest = null
        accounts.removeAll { it.token == current }
        tokens.accounts = accounts.toList()
        clear()
        if (r != null) scope.launch { runCatching { r.logout() } }
        val next = accounts.firstOrNull()
        if (next != null) {
            tokens.token = next.token
            token = next.token
            start()
        } else {
            tokens.token = null
            token = null
        }
    }

    /** Forgets another saved account and ends its sign-in. */
    fun removeAccount(acc: SavedAccount) {
        if (acc.token == token) { signOut(); return }
        accounts.removeAll { it.id == acc.id }
        tokens.accounts = accounts.toList()
        scope.launch { runCatching { Rest(acc.token, userAgent).logout() } }
    }

    private fun clear() {
        voice.leave()
        calls.reset()
        me = null
        meEmail = null
        ready = false
        guilds.clear(); dms.clear(); readState.clear(); lastMessage.clear(); mentionCounts.clear()
        typing.clear(); hasMore.clear(); hasNewer.clear(); loading.clear(); highlight.clear()
        guildSettings.clear(); relationships.clear(); presence.clear(); customStatus.clear()
        members.clear(); memberLists.clear(); voiceStates.clear(); extraChannels.clear()
        messageLists.clear(); users.clear(); memberItems.clear(); memberSub.clear()
        // Lookups asked under the last account would otherwise never be asked again under this one.
        askedMembers.clear(); pendingMembers.clear(); channelLookups.clear()
        lastTypingSent.clear()
        openChannelId = null
    }

    private fun start() {
        val t = token ?: return
        clear()
        rest = Rest(t, userAgent)
        gateway?.close()
        gateway = Gateway(
            token = t,
            userAgent = userAgent,
            scope = scope,
            onEvent = { type, d -> handle(type, d) },
            onState = { s -> scope.launch { state = s } },
            onAuthFailed = {
                scope.launch {
                    notice = "Discord signed you out. Please sign in again."
                    signOut()
                }
            },
            presence = { presenceJson() },
        ).also { it.connect() }
    }

    /**
     * Calls [block] once Discord's READY has arrived (with true), or after [timeoutMs] (with false).
     * For notification buttons: after Android ends the app, a tap starts it fresh with nothing loaded.
     */
    fun whenReady(timeoutMs: Long = 8_000, block: (Boolean) -> Unit) {
        if (ready) return block(true)
        scope.launch {
            val start = System.currentTimeMillis()
            while (!ready && token != null && System.currentTimeMillis() - start < timeoutMs) delay(100)
            block(ready)
        }
    }

    /** Runs a Discord API call for a screen. Throws when signed out. */
    suspend fun <T> api(block: suspend (Rest) -> T): T {
        val r = rest ?: throw IOException("Not signed in")
        return block(r)
    }

    // ---- Lookups for the screens ----

    /** A message already loaded in [channelId], without creating a list for it. */
    fun cachedMessage(channelId: String, id: String): Message? = messageLists[channelId]?.firstOrNull { it.id == id }

    fun messagesOf(channelId: String): SnapshotStateList<Message> =
        messageLists.getOrPut(channelId) { mutableStateListOf() }

    fun guild(id: String?): Guild? = guilds.firstOrNull { it.id == id }

    fun channel(id: String): Channel? =
        dms.firstOrNull { it.id == id }
            ?: guilds.firstNotNullOfOrNull { g -> g.channels.firstOrNull { it.id == id } ?: g.threads.firstOrNull { it.id == id } }
            ?: extraChannels[id]

    fun user(id: String): User? = users[id]

    fun roleName(id: String): String? =
        guilds.firstNotNullOfOrNull { g -> g.roles.firstOrNull { it.id == id }?.name }

    fun member(guildId: String?, userId: String): MemberInfo? = guildId?.let { members["$it:$userId"] }

    /** The name to show for someone: their server nickname, else their display name. */
    fun nameIn(guildId: String?, u: User): String = member(guildId, u.id)?.nick ?: u.displayName

    /** The color of someone's highest colored role, or 0 for none. */
    fun roleColor(guildId: String?, userId: String): Int {
        val g = guild(guildId) ?: return 0
        val roles = member(guildId, userId)?.roles ?: return 0
        return g.roles.filter { it.id in roles && it.color != 0 }.maxByOrNull { it.position }?.color ?: 0
    }

    /** The channel a thread belongs to, or the channel itself. */
    fun permissionChannel(c: Channel): Channel = if (c.isThread) c.parentId?.let { channel(it) } ?: c else c

    fun visibleChannels(g: Guild): List<Channel> {
        val myId = me?.id ?: return g.channels
        val base = Permissions.base(g, myId)
        return g.channels.filter { it.type == ChannelType.CATEGORY || Permissions.canView(g, it, myId, base) }
    }

    fun threadsOf(parent: Channel): List<Channel> {
        val g = guild(parent.guildId) ?: return emptyList()
        return g.threads.filter { it.parentId == parent.id && !it.archived }.sortedByDescending { it.lastMessageId?.toLongOrNull() ?: 0L }
    }

    fun canSend(channel: Channel): Boolean {
        if (channel.isDm) return true
        val g = guild(channel.guildId) ?: return true
        val myId = me?.id ?: return true
        if (channel.isThread) {
            val parent = permissionChannel(channel)
            return !channel.archived && Permissions.has(g, parent, myId, Permissions.SEND_MESSAGES_IN_THREADS)
        }
        return Permissions.canSend(g, channel, myId)
    }

    fun can(channel: Channel, bit: Long): Boolean {
        if (channel.isDm) return true
        val g = guild(channel.guildId) ?: return false
        val myId = me?.id ?: return false
        return Permissions.has(g, permissionChannel(channel), myId, bit)
    }

    fun settingsFor(guildId: String?): GuildSettings? = guildSettings[guildId ?: "@me"]

    fun isGuildMuted(guildId: String?): Boolean = guildId != null && settingsFor(guildId)?.mutedNow == true

    fun isChannelMuted(c: Channel): Boolean {
        val s = settingsFor(c.guildId) ?: return false
        if (s.channels[c.id]?.mutedNow == true) return true
        return c.parentId?.let { s.channels[it]?.mutedNow } == true
    }

    private var keywordCache: Pair<List<String>, Regex?> = emptyList<String>() to null

    /** True when the text has one of your alert words, as a whole word. */
    fun hasKeyword(text: String): Boolean {
        val words = prefs.keywords
        if (words.isEmpty() || text.isEmpty()) return false
        if (keywordCache.first != words) {
            val alt = words.filter { it.isNotBlank() }.joinToString("|") { Regex.escape(it.trim()) }
            keywordCache = words to alt.takeIf { it.isNotEmpty() }?.let { Regex("(?<![\\p{L}\\p{N}_])($it)(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE) }
        }
        return keywordCache.second?.containsMatchIn(text) == true
    }

    /** 0 all messages, 1 only mentions, 2 nothing. */
    fun notifyLevel(c: Channel): Int {
        val s = settingsFor(c.guildId)
        if (c.isDm) return if (s?.channels?.get(c.id)?.mutedNow == true) 2 else 0
        if (s?.mutedNow == true || isChannelMuted(c)) return 2
        val own = s?.channels?.get(c.id)?.level?.takeIf { it in 0..2 }
            ?: c.parentId?.let { s?.channels?.get(it)?.level }?.takeIf { it in 0..2 }
        if (own != null) return own
        s?.level?.takeIf { it in 0..2 }?.let { return it }
        return guild(c.guildId)?.defaultNotifications?.coerceIn(0, 1) ?: 1
    }

    fun isUnread(c: Channel): Boolean {
        val last = lastMessage[c.id] ?: c.lastMessageId ?: return false
        val read = readState[c.id] ?: return false
        return idCompare(last, read) > 0
    }

    fun mentions(c: Channel): Int = mentionCounts[c.id] ?: 0

    fun guildUnread(g: Guild): Boolean {
        if (isGuildMuted(g.id)) return false
        val myId = me?.id
        var base: Long? = null
        // Cheap checks first; work out permissions only for channels that have something new.
        return g.channels.any { ch ->
            ch.isChattable && ch.type != ChannelType.VOICE && isUnread(ch) && !isChannelMuted(ch) &&
                (myId == null || Permissions.canView(g, ch, myId, base ?: Permissions.base(g, myId).also { base = it }))
        }
    }

    fun guildMentions(g: Guild): Int =
        g.channels.sumOf { mentionCounts[it.id] ?: 0 } + g.threads.sumOf { mentionCounts[it.id] ?: 0 }

    fun dmsUnread(): Boolean = dms.any { isUnread(it) && !isChannelMuted(it) }

    /** DMs with unread messages, for the server rail. */
    fun unreadDms(): List<Channel> = sortedDms().filter { (mentionCounts[it.id] ?: 0) > 0 }

    /** DMs with the newest conversation first. */
    fun sortedDms(): List<Channel> =
        dms.filter { !it.messageRequest && !it.spam }
            .sortedWith { a, b -> idCompare(lastMessage[b.id] ?: b.lastMessageId ?: b.id, lastMessage[a.id] ?: a.lastMessageId ?: a.id) }

    /** DMs from people you don't know, waiting for you to accept them; spam ones last. */
    fun messageRequests(): List<Channel> =
        dms.filter { it.messageRequest || it.spam }
            .sortedWith(compareBy<Channel> { it.spam }.thenComparator { a, b -> idCompare(b.lastMessageId ?: b.id, a.lastMessageId ?: a.id) })

    /** Someone's activities: playing, listening, watching. */
    val activities = mutableStateMapOf<String, List<Activity>>()

    /** Threads you've joined (followed). */
    val joinedThreads = mutableStateMapOf<String, Boolean>()

    /** Servers whose rules you still have to accept before you can talk. */
    val rulesPending = mutableStateMapOf<String, Boolean>()

    fun markJoined(ids: Collection<String>) { ids.forEach { joinedThreads[it] = true } }

    fun joinThread(t: Channel, join: Boolean) = chatAction(if (join) "Couldn't join the thread" else "Couldn't leave the thread", done = {
        if (join) joinedThreads[t.id] = true else joinedThreads.remove(t.id)
        notice = if (join) "Joined. You'll see this thread in the channel list." else "Left the thread."
    }) { r -> if (join) r.joinThread(t.id) else r.leaveThread(t.id) }

    fun acceptRequest(ch: Channel, done: () -> Unit = {}) = chatAction("Couldn't accept", done = {
        notice = "Accepted. ${ch.title} can message you now."
        done()
    }) { r -> putChannel(Parse.channel(r.acceptRequest(ch.id), null, users)) }

    fun rejectRequest(ch: Channel, done: () -> Unit = {}) = chatAction("Couldn't ignore it", done = {
        dms.removeAll { it.id == ch.id }
        done()
    }) { r -> r.rejectRequest(ch.id) }

    /** A group's picture: an image data URI, or "" to remove it. */
    fun setGroupIcon(ch: Channel, icon: String) = chatAction("Couldn't change the group picture", done = { notice = "Group picture changed." }) { r ->
        putChannel(Parse.channel(r.editChannel(ch.id, JSONObject().put("icon", icon.ifEmpty { JSONObject.NULL })), null, users))
    }

    /** Browse channels: show only picked channels in a server, or all of them. */
    fun setOptInMode(guildId: String, onlyPicked: Boolean) {
        val old = guildSettings[guildId]?.flags ?: 0
        val flags = (old and ((1 shl 13) or (1 shl 14)).inv()) or (if (onlyPicked) 1 shl 14 else 1 shl 13)
        applySettingsLocally(guildId) { it.copy(flags = flags) }
        pushSettings(guildId, JSONObject().put("flags", flags))
    }

    fun setOptIn(ch: Channel, on: Boolean) {
        val gid = ch.guildId ?: return
        val old = guildSettings[gid]?.channels?.get(ch.id) ?: ChannelSettings()
        val flags = if (on) old.flags or (1 shl 12) else old.flags and (1 shl 12).inv()
        applySettingsLocally(gid) { s -> s.copy(channels = s.channels + (ch.id to old.copy(flags = flags))) }
        pushSettings(gid, JSONObject().put("channel_overrides", JSONObject().put(ch.id, JSONObject().put("flags", flags))))
    }

    /** Whether a channel shows in a server where you picked which ones to see. */
    fun shownInBrowse(ch: Channel): Boolean {
        val s = guildSettings[ch.guildId ?: return true] ?: return true
        if (!s.optInOnly) return true
        // Picking channels with nothing picked would hide the whole server; show it all instead.
        if (s.channels.values.none { it.optedIn }) return true
        fun picked(id: String?) = id != null && s.channels[id]?.optedIn == true
        return picked(ch.id) || picked(ch.parentId) || mentions(ch) > 0
    }

    fun friends(): List<Relationship> = relationships.filter { it.type == 1 }.sortedBy { it.user.displayName.lowercase() }

    /** Online members of a server, once its member list has loaded. */
    fun onlineCount(guildId: String): Int? = memberLists[guildId]?.online

    fun voiceIn(channelId: String): List<VoiceState> = voiceStates.values.filter { it.channelId == channelId }

    /** Servers and folders in the order you set, or Discord's order. */
    fun railEntries(): List<RailEntry> {
        val byId = guilds.associateBy { it.id }
        val order = prefs.serverOrder
        val ordered = ArrayList<Guild>()
        // Servers you joined since the order was saved go on top, like in Discord.
        guilds.filter { it.id !in order }.let { ordered.addAll(it.reversed()) }
        order.mapNotNullTo(ordered) { byId[it] }
        val folderOf = HashMap<String, Folder>()
        for (f in prefs.folders) for (id in f.guildIds) folderOf[id] = f
        val out = ArrayList<RailEntry>()
        val done = HashSet<String>()
        for (g in ordered) {
            val f = folderOf[g.id]
            if (f == null) { out.add(RailEntry.Single(g)); continue }
            if (!done.add(f.id)) continue
            val inside = f.guildIds.mapNotNull { byId[it] }
            if (inside.isNotEmpty()) out.add(RailEntry.Group(f, inside))
        }
        return out
    }

    /** Saves a new order of rail entries, for example after dragging one. */
    fun saveRail(entries: List<RailEntry>) {
        val ids = ArrayList<String>()
        for (e in entries) when (e) {
            is RailEntry.Single -> ids.add(e.guild.id)
            is RailEntry.Group -> e.folder.guildIds.forEach { ids.add(it) }
        }
        prefs.setServerOrder(ids)
        prefs.setFolders(prefs.folders, fromDiscord = false)
    }

    fun addToFolder(guildId: String, folderId: String?, newName: String?) {
        val rest = prefs.folders.map { it.copy(guildIds = it.guildIds - guildId) }.filter { it.guildIds.isNotEmpty() }
        val updated = if (folderId == null) {
            rest + Folder(id = System.currentTimeMillis().toString(), name = newName?.ifBlank { null } ?: "Folder", guildIds = listOf(guildId))
        } else {
            rest.map { if (it.id == folderId) it.copy(guildIds = it.guildIds + guildId) else it }
        }
        prefs.setFolders(updated, fromDiscord = false)
        saveRail(railEntries())
    }

    fun removeFromFolder(guildId: String) {
        prefs.setFolders(prefs.folders.map { it.copy(guildIds = it.guildIds - guildId) }.filter { it.guildIds.isNotEmpty() }, fromDiscord = false)
    }

    fun renameFolder(folderId: String, name: String) {
        prefs.setFolders(prefs.folders.map { if (it.id == folderId) it.copy(name = name) else it }, fromDiscord = false)
    }

    // ---- Messages ----

    fun loadMessages(channelId: String) {
        val r = rest ?: return
        if (loading[channelId] == true) return
        val list = messagesOf(channelId)
        if (list.any { !it.pending }) {
            if (hasNewer[channelId] != true) refreshLatest(channelId)
            return
        }
        loading[channelId] = true
        scope.launch {
            try {
                val got = r.messages(channelId)
                got.forEach { remember(it) }
                val pending = list.filter { it.pending || it.failed }
                list.clear()
                list.addAll(got.reversed())
                list.addAll(pending)
                hasMore[channelId] = got.size >= 50
                hasNewer.remove(channelId)
                got.firstOrNull()?.let { bumpLast(channelId, it.id) }
                markRead(channelId)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't load messages")
            } finally {
                loading[channelId] = false
            }
        }
    }

    private fun refreshLatest(channelId: String) {
        val r = rest ?: return
        scope.launch {
            runCatching { r.messages(channelId) }.onSuccess { got ->
                val list = messagesOf(channelId)
                val known = list.map { it.id }.toHashSet()
                val newest = list.lastOrNull { !it.pending }?.id
                val fresh = got.reversed().filter { it.id !in known && idCompare(it.id, newest) > 0 }
                if (fresh.size >= 50) {
                    list.clear(); list.addAll(got.reversed()); hasMore[channelId] = true
                } else {
                    val insertAt = list.indexOfFirst { it.pending }.let { if (it < 0) list.size else it }
                    list.addAll(insertAt, fresh)
                }
                hasNewer.remove(channelId)
                got.forEach { remember(it) }
                got.firstOrNull()?.let { bumpLast(channelId, it.id) }
                markRead(channelId)
            }
        }
    }

    fun loadOlder(channelId: String) {
        val r = rest ?: return
        if (loading[channelId] == true || hasMore[channelId] == false) return
        val list = messagesOf(channelId)
        val oldest = list.firstOrNull { !it.pending }?.id ?: return
        loading[channelId] = true
        scope.launch {
            try {
                val got = r.messages(channelId, before = oldest)
                got.forEach { remember(it) }
                // The list may have been replaced (a jump or refresh) while this page loaded.
                if (list.firstOrNull { !it.pending }?.id == oldest) {
                    val known = list.map { it.id }.toHashSet()
                    list.addAll(0, got.reversed().filter { it.id !in known })
                }

                hasMore[channelId] = got.size >= 50
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't load older messages")
            } finally {
                loading[channelId] = false
            }
        }
    }

    /** After a jump into the past: loads the next newer page. */
    fun loadNewer(channelId: String) {
        val r = rest ?: return
        if (loading[channelId] == true || hasNewer[channelId] != true) return
        val list = messagesOf(channelId)
        val newest = list.lastOrNull { !it.pending && !it.failed }?.id ?: return
        loading[channelId] = true
        scope.launch {
            try {
                val got = r.messagesAfter(channelId, newest).sortedWith { a, b -> idCompare(a.id, b.id) }
                got.forEach { remember(it) }
                val known = list.map { it.id }.toHashSet()
                val insertAt = list.indexOfFirst { it.pending || it.failed }.let { if (it < 0) list.size else it }
                list.addAll(insertAt, got.filter { it.id !in known })
                if (got.size < 50) {
                    hasNewer.remove(channelId)
                    markRead(channelId)
                }
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't load newer messages")
            } finally {
                loading[channelId] = false
            }
        }
    }

    /** Opens a channel at one message, loading the messages around it. */
    fun jumpTo(channelId: String, messageId: String) {
        val list = messagesOf(channelId)
        if (list.any { it.id == messageId }) {
            highlight[channelId] = messageId
            return
        }
        val r = rest ?: return
        loading[channelId] = true
        scope.launch {
            try {
                val got = r.messagesAround(channelId, messageId).sortedWith { a, b -> idCompare(a.id, b.id) }
                got.forEach { remember(it) }
                list.clear()
                list.addAll(got)
                hasMore[channelId] = true
                val latest = lastMessage[channelId]
                hasNewer[channelId] = latest != null && got.none { it.id == latest } && idCompare(latest, got.lastOrNull()?.id) > 0
                highlight[channelId] = messageId
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't find that message")
            } finally {
                loading[channelId] = false
            }
        }
    }

    /** Leaves an old part of the chat and goes back to the newest messages. */
    fun jumpToPresent(channelId: String) {
        messagesOf(channelId).removeAll { !it.pending && !it.failed }
        hasNewer.remove(channelId)
        loadMessages(channelId)
    }

    /** Looks up a channel the lists don't hold, such as a thread from a link. */
    fun fetchChannel(channelId: String, then: (Channel?) -> Unit = {}) {
        channel(channelId)?.let { then(it); return }
        val r = rest ?: return then(null)
        scope.launch {
            val c = runCatching { Parse.channel(r.channel(channelId), null, users) }.getOrNull()
            if (c != null) extraChannels[c.id] = c
            then(c)
        }
    }

    /** Starts a thread or forum post and keeps it, so it can be opened straight away. */
    suspend fun createThread(
        parentId: String,
        name: String,
        messageId: String? = null,
        private: Boolean = false,
        tags: List<String> = emptyList(),
        firstMessage: String? = null,
    ): Channel {
        val r = rest ?: throw IOException("Not signed in")
        val gid = channel(parentId)?.guildId
        val t = Parse.channel(r.createThread(parentId, name, messageId, private, tags, firstMessage), gid, users)
        if (t.guildId != null) putThread(t) else extraChannels[t.id] = t
        return t
    }

    // ---- Bots: buttons, menus, forms and slash commands ----

    /** Buttons, menus and commands waiting for the bot, by nonce, with the key of what was used. */
    val pendingInteractions = mutableStateMapOf<String, String>()

    /** A form a bot asked you to fill in, shown over the chat. */
    var modal by mutableStateOf<BotModal?>(null)

    fun interactionBusy(key: String): Boolean = pendingInteractions.containsValue(key)

    private fun interaction(type: Int, appId: String, channelId: String, guildId: String?): Pair<String, JSONObject> {
        val nonce = newNonce()
        val o = JSONObject().put("type", type).put("nonce", nonce).put("application_id", appId)
            .put("channel_id", channelId).put("session_id", gateway?.sessionId ?: JSONObject.NULL)
        guildId?.let { o.put("guild_id", it) }
        return nonce to o
    }

    private fun sendInteraction(nonce: String, key: String, body: JSONObject) {
        val r = rest ?: return
        pendingInteractions[nonce] = key
        scope.launch {
            try {
                r.interact(body)
            } catch (e: Exception) {
                pendingInteractions.remove(nonce)
                notice = errorText(e, "Couldn't reach the bot")
                return@launch
            }
            // Bots get 3 seconds to answer; Discord says so with INTERACTION_SUCCESS or _FAILURE.
            delay(10_000)
            if (pendingInteractions.remove(nonce) != null) notice = "The bot didn't answer."
        }
    }

    /** Presses a bot's button, or picks [values] in its menu. */
    fun useComponent(m: Message, x: Component, values: List<String>? = null) {
        val app = m.applicationId ?: run { notice = "That button doesn't belong to a bot."; return }
        val id = x.customId ?: return
        val (nonce, o) = interaction(3, app, m.channelId, channel(m.channelId)?.guildId ?: m.guildId)
        o.put("message_flags", m.flags).put("message_id", m.id)
        val data = JSONObject().put("component_type", x.type).put("custom_id", id)
        if (values != null) data.put("type", x.type).put("values", JSONArray(values))
        o.put("data", data)
        sendInteraction(nonce, m.id + ":" + id, o)
    }

    /** Sends a bot's form back; [values] by each field's id, one entry for text. */
    fun submitModal(md: BotModal, values: Map<String, List<String>>) {
        val (nonce, o) = interaction(5, md.applicationId, md.channelId, md.guildId)
        val rows = JSONArray()
        for (f in md.fields) {
            val inner = JSONObject().put("type", f.type).put("custom_id", f.customId)
            val v = values[f.customId].orEmpty()
            if (f.type == 4) inner.put("value", v.firstOrNull().orEmpty()) else inner.put("values", JSONArray(v))
            rows.put(
                if (f.inLabel) JSONObject().put("type", 18).put("component", inner)
                else JSONObject().put("type", 1).put("components", JSONArray().put(inner))
            )
        }
        o.put("data", JSONObject().put("id", md.id).put("custom_id", md.customId).put("components", rows))
        modal = null
        sendInteraction(nonce, "modal:" + md.id, o)
    }

    private val commandCache = HashMap<String, Pair<Long, List<SlashCommand>>>()

    /** The slash commands you can use in [channel], kept for five minutes. */
    suspend fun slashCommands(channel: Channel): List<SlashCommand> {
        val key = channel.guildId ?: channel.id
        commandCache[key]?.let { (at, list) -> if (System.currentTimeMillis() - at < 300_000) return list }
        val r = rest ?: return emptyList()
        val list = Parse.commands(r.commandIndex(channel.guildId, channel.id))
        commandCache[key] = System.currentTimeMillis() to list
        return list
    }

    /** Runs a slash command; [values] by option name, as typed. */
    fun runCommand(channel: Channel, cmd: SlashCommand, path: List<String>, options: List<CommandOption>, values: Map<String, String>) {
        val (nonce, o) = interaction(2, cmd.appId, channel.id, channel.guildId)
        var opts = JSONArray()
        for (op in options) {
            val raw = values[op.name]?.trim().orEmpty()
            if (raw.isEmpty()) continue
            val v: Any = when (op.type) {
                4 -> raw.toLongOrNull() ?: raw
                10 -> raw.toDoubleOrNull() ?: raw
                5 -> raw == "true"
                else -> raw
            }
            opts.put(JSONObject().put("type", op.type).put("name", op.name).put("value", v))
        }
        // Subcommands wrap their options: group > subcommand > options.
        if (path.size >= 2) opts = JSONArray().put(JSONObject().put("type", 1).put("name", path.last()).put("options", opts))
        if (path.size == 3) opts = JSONArray().put(JSONObject().put("type", 2).put("name", path[1]).put("options", opts))
        o.put("data", JSONObject().put("version", cmd.version).put("id", cmd.id).put("name", cmd.name).put("type", 1)
            .put("options", opts).put("application_command", cmd.raw).put("attachments", JSONArray()))
        sendInteraction(nonce, "cmd:" + channel.id, o)
    }

    /** Forwards [message] to [targetId], then sends [comment] after it when there is one. */
    fun forward(message: Message, targetId: String, comment: String, onResult: (Boolean) -> Unit) {
        val r = rest ?: return onResult(false)
        val from = channel(message.channelId)
        scope.launch {
            try {
                r.forward(targetId, newNonce(), message.channelId, message.id, from?.guildId)
                if (comment.isNotBlank()) r.send(targetId, comment.trim(), (newNonce().toLong() + 1).toString(), null, emptyList())
                onResult(true)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't forward that")
                onResult(false)
            }
        }
    }

    /** How far each upload has got (0 to 1), by the message's nonce. */
    val uploadProgress = mutableStateMapOf<String, Float>()

    // ---- Translation ----

    /** A message's translation: [text] null while it's on its way. */
    data class Translation(val text: String?, val from: String?, val failed: Boolean = false)

    val translations = mutableStateMapOf<String, Translation>()

    /** Translates a message into the phone's language, or shows the original again. */
    fun translate(m: Message) {
        val have = translations[m.id]
        if (have != null && !have.failed) { translations.remove(m.id); return }
        translations[m.id] = Translation(null, null)
        scope.launch {
            try {
                val to = io.github.idea90.cordial.net.Translate.target()
                val (text, from) = io.github.idea90.cordial.net.Translate.translate(m.content, to)
                if (from != null && from.substringBefore('-') == to.substringBefore('-')) {
                    translations.remove(m.id)
                    notice = "That's already in ${io.github.idea90.cordial.net.Translate.name(to)}."
                } else {
                    translations[m.id] = Translation(text, from)
                }
            } catch (e: Exception) {
                translations[m.id] = Translation(null, null, failed = true)
            }
        }
    }

    /** Sends a poll: a question, 2 to 10 answers, open for [hours]. */
    fun sendPoll(channelId: String, question: String, answers: List<String>, hours: Int, multiple: Boolean) {
        val r = rest ?: return
        val nonce = newNonce()
        val poll = JSONObject()
            .put("question", JSONObject().put("text", question))
            .put("answers", JSONArray(answers.map { JSONObject().put("poll_media", JSONObject().put("text", it)) }))
            .put("duration", hours)
            .put("allow_multiselect", multiple)
            .put("layout_type", 1)
        scope.launch {
            try {
                val sent = r.send(channelId, "", nonce, null, emptyList(), poll = poll)
                upsert(sent)
                readState[channelId] = sent.id
                bumpLast(channelId, sent.id)
            } catch (e: Exception) {
                notice = errorText(e, "Poll not sent")
            }
        }
    }

    /** Sends a message. [onResult] hears whether Discord took it, on every path. */
    fun send(
        channelId: String,
        text: String,
        replyTo: Message?,
        uploads: List<Upload>,
        stickerIds: List<String> = emptyList(),
        onResult: ((Boolean) -> Unit)? = null,
        silent: Boolean = false,
    ) {
        val r = rest
        val author = me
        if (r == null || author == null) {
            onResult?.invoke(false)
            return
        }
        val nonce = newNonce()
        val list = messagesOf(channelId)
        if (hasNewer[channelId] == true) jumpToPresent(channelId)
        val temp = Message(
            id = nonce,
            channelId = channelId,
            author = author,
            content = text,
            timestamp = java.time.OffsetDateTime.now().toString(),
            referenced = replyTo,
            referencedId = replyTo?.id,
            nonce = nonce,
            pending = true,
            flags = if (silent) SILENT else 0,
            attachments = uploads.mapIndexed { i, u ->
                Attachment("$nonce-$i", u.name, "", null, u.bytes.size.toLong(), u.mime, null, null)
            },
        )
        list.add(temp)
        scope.launch {
            try {
                val sent = r.send(
                    channelId, text, nonce, replyTo?.id, uploads, stickerIds,
                    flags = if (silent) SILENT else 0,
                    onProgress = if (uploads.isEmpty()) null else { p -> scope.launch { uploadProgress[nonce] = p } },
                )
                uploadProgress.remove(nonce)
                upsert(sent)
                readState[channelId] = sent.id
                bumpLast(channelId, sent.id)
                onResult?.invoke(true)
            } catch (e: Exception) {
                uploadProgress.remove(nonce)
                val i = list.indexOfFirst { it.nonce == nonce && it.pending }
                if (i >= 0) list[i] = list[i].copy(pending = false, failed = true)
                notice = errorText(e, "Message not sent")
                onResult?.invoke(false)
            }
        }
    }

    fun sendVoice(channelId: String, ogg: ByteArray, seconds: Double, waveform: String) {
        val r = rest ?: return
        val author = me ?: return
        val nonce = newNonce()
        val list = messagesOf(channelId)
        list.add(
            Message(
                id = nonce, channelId = channelId, author = author, content = "", nonce = nonce, pending = true,
                timestamp = java.time.OffsetDateTime.now().toString(), flags = 8192,
                attachments = listOf(Attachment("$nonce-0", "voice-message.ogg", "", null, ogg.size.toLong(), "audio/ogg", null, null, seconds, waveform)),
            )
        )
        scope.launch {
            try {
                val sent = r.sendVoice(channelId, ogg, seconds, waveform, nonce)
                upsert(sent)
                readState[channelId] = sent.id
                bumpLast(channelId, sent.id)
            } catch (e: Exception) {
                val i = list.indexOfFirst { it.nonce == nonce && it.pending }
                if (i >= 0) list[i] = list[i].copy(pending = false, failed = true)
                notice = errorText(e, "Voice message not sent")
            }
        }
    }

    fun discardFailed(message: Message) {
        messagesOf(message.channelId).removeAll { it.id == message.id && it.failed }
    }

    fun edit(message: Message, text: String) {
        val r = rest ?: return
        scope.launch {
            try {
                upsert(r.edit(message.channelId, message.id, text))
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't edit the message")
            }
        }
    }

    fun delete(message: Message) {
        val r = rest ?: return
        scope.launch {
            try {
                r.delete(message.channelId, message.id)
                messagesOf(message.channelId).removeAll { it.id == message.id }
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't delete the message")
            }
        }
    }

    fun pin(message: Message, on: Boolean) {
        val r = rest ?: return
        scope.launch {
            try {
                r.pin(message.channelId, message.id, on)
                val list = messagesOf(message.channelId)
                val i = list.indexOfFirst { it.id == message.id }
                if (i >= 0) list[i] = list[i].copy(pinned = on)
                notice = if (on) "Message pinned." else "Message unpinned."
            } catch (e: Exception) {
                notice = errorText(e, if (on) "Couldn't pin the message" else "Couldn't unpin the message")
            }
        }
    }

    /** Adds or takes back your reaction; [burst] for a super reaction (Discord wants Nitro or a free one for those). */
    fun toggleReaction(message: Message, emojiKey: String, burst: Boolean = false) {
        val r = rest ?: return
        val existing = message.reactions.firstOrNull { it.apiKey == emojiKey }
        val mine = if (burst) existing?.meBurst == true else existing?.me == true
        scope.launch {
            try {
                if (mine) r.removeReaction(message.channelId, message.id, emojiKey, burst)
                else r.addReaction(message.channelId, message.id, emojiKey, burst)
            } catch (e: Exception) {
                notice = if (burst && e is HttpException && e.code in setOf(400, 403)) {
                    "Couldn't super react: ${e.discordMessage ?: "Discord wants Nitro for that"}."
                } else errorText(e, "Couldn't change the reaction")
            }
        }
    }

    private fun updatePoll(channelId: String, messageId: String, change: (Poll) -> Poll) {
        val list = messageLists[channelId] ?: return
        val i = list.indexOfFirst { it.id == messageId }
        if (i < 0) return
        val p = list[i].poll ?: return
        list[i] = list[i].copy(poll = change(p))
    }

    /** Votes in a poll; an empty [answerIds] takes your vote back. */
    fun votePoll(message: Message, answerIds: List<Int>, onDone: (Boolean) -> Unit = {}) {
        val r = rest ?: return onDone(false)
        scope.launch {
            try {
                r.votePoll(message.channelId, message.id, answerIds)
                updatePoll(message.channelId, message.id) { p ->
                    p.copy(answers = p.answers.map { a ->
                        val now = a.id in answerIds
                        if (now == a.meVoted) a else a.copy(meVoted = now, count = (a.count + if (now) 1 else -1).coerceAtLeast(0))
                    })
                }
                onDone(true)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't send your vote")
                onDone(false)
            }
        }
    }

    /** Lets others see you typing. Sent at most every 8 seconds, and never when turned off. */
    fun startedTyping(channelId: String) {
        if (!prefs.sendTyping) return
        val r = rest ?: return
        val now = System.currentTimeMillis()
        if (now - (lastTypingSent[channelId] ?: 0L) < 8000) return
        lastTypingSent[channelId] = now
        scope.launch { runCatching { r.typing(channelId) } }
    }

    /** Marks [m] and everything after it unread, like Discord's "Mark Unread". */
    fun markUnread(m: Message) {
        val r = rest ?: return
        val list = messagesOf(m.channelId)
        val i = list.indexOfFirst { it.id == m.id }
        val before = list.getOrNull(i - 1)?.takeIf { i > 0 }?.id ?: ((m.id.toLongOrNull() ?: return) - 1).toString()
        val ch = channel(m.channelId)
        val myId = me?.id
        val after = if (i >= 0) list.subList(i, list.size).toList() else listOf(m)
        val count = after.count { x -> x.author.id != myId && !x.pending && (ch?.isDm == true || isMentioned(x, ch)) }
        manualUnread.add(m.channelId)
        ackJobs[m.channelId]?.cancel()
        readState[m.channelId] = before
        if (count > 0) mentionCounts[m.channelId] = count else mentionCounts.remove(m.channelId)
        scope.launch {
            try {
                r.ackManual(m.channelId, before, count)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't mark it unread")
            }
        }
    }

    fun markRead(channelId: String) {
        if (channelId in manualUnread) return
        if (!visible || openChannelId != channelId || hasNewer[channelId] == true) return
        mentionCounts.remove(channelId)
        onRead?.invoke(channelId)
        val last = lastMessage[channelId] ?: messagesOf(channelId).lastOrNull { !it.pending && !it.failed }?.id ?: return
        if (idCompare(last, readState[channelId]) <= 0) return
        readState[channelId] = last
        val r = rest ?: return
        ackJobs[channelId]?.cancel()
        ackJobs[channelId] = scope.launch {
            delay(800)
            runCatching { r.ack(channelId, last) }
        }
    }

    /** Marks channels as read without opening them, for example a whole server. */
    fun markAllRead(channels: List<Channel>) {
        val pairs = channels.mapNotNull { c ->
            val last = lastMessage[c.id] ?: c.lastMessageId ?: return@mapNotNull null
            if (idCompare(last, readState[c.id]) <= 0 && (mentionCounts[c.id] ?: 0) == 0) null else c.id to last
        }
        if (pairs.isEmpty()) return
        pairs.forEach { (c, m) -> readState[c] = m; mentionCounts.remove(c); onRead?.invoke(c) }
        val r = rest ?: return
        scope.launch {
            try {
                pairs.chunked(100).forEach { r.ackBulk(it) }
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't mark as read")
            }
        }
    }

    fun markGuildRead(g: Guild) = markAllRead(g.channels + g.threads)

    /** Marks every server, thread and DM read. Returns how many chats had something new. */
    fun markEverythingRead(): Int {
        val channels = (guilds.flatMap { it.channels + it.threads } + dms).distinctBy { it.id }
        val count = channels.count { isUnread(it) || mentions(it) > 0 }
        markAllRead(channels)
        return count
    }

    // ---- Notifications settings ----

    private fun applySettingsLocally(guildId: String?, change: (GuildSettings) -> GuildSettings) {
        val key = guildId ?: "@me"
        guildSettings[key] = change(guildSettings[key] ?: GuildSettings(guildId))
    }

    private fun pushSettings(guildId: String?, body: JSONObject) {
        val r = rest ?: return
        scope.launch {
            try {
                val o = r.guildSettings(guildId, body)
                guildSettings[guildId ?: "@me"] = Parse.guildSettings(o)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't change notification settings")
            }
        }
    }

    /** [seconds] is how long the mute lasts; -1 until you turn it back on. */
    private fun muteConfig(muted: Boolean, seconds: Int): Any = if (!muted) JSONObject.NULL else JSONObject()
        .put("selected_time_window", seconds)
        .put("end_time", if (seconds > 0) java.time.Instant.now().plusSeconds(seconds.toLong()).toString() else JSONObject.NULL)

    private fun muteEndFor(muted: Boolean, seconds: Int): Long? =
        if (muted && seconds > 0) System.currentTimeMillis() + seconds * 1000L else null

    fun muteGuild(guildId: String, muted: Boolean, seconds: Int = -1) {
        applySettingsLocally(guildId) { it.copy(muted = muted, muteEnd = muteEndFor(muted, seconds)) }
        pushSettings(guildId, JSONObject().put("muted", muted).put("mute_config", muteConfig(muted, seconds)))
    }

    fun setSuppress(guildId: String, everyone: Boolean? = null, roles: Boolean? = null) {
        applySettingsLocally(guildId) { it.copy(suppressEveryone = everyone ?: it.suppressEveryone, suppressRoles = roles ?: it.suppressRoles) }
        val body = JSONObject()
        everyone?.let { body.put("suppress_everyone", it) }
        roles?.let { body.put("suppress_roles", it) }
        pushSettings(guildId, body)
    }

    fun setGuildLevel(guildId: String, level: Int) {
        applySettingsLocally(guildId) { it.copy(level = level) }
        pushSettings(guildId, JSONObject().put("message_notifications", level))
    }

    fun muteChannel(c: Channel, muted: Boolean, seconds: Int = -1) {
        applySettingsLocally(c.guildId) { s ->
            val old = s.channels[c.id] ?: ChannelSettings()
            s.copy(channels = s.channels + (c.id to old.copy(muted = muted, muteEnd = muteEndFor(muted, seconds))))
        }
        val o = JSONObject().put("muted", muted).put("mute_config", muteConfig(muted, seconds))
        pushSettings(c.guildId, JSONObject().put("channel_overrides", JSONObject().put(c.id, o)))
    }

    fun setChannelLevel(c: Channel, level: Int) {
        applySettingsLocally(c.guildId) { s ->
            val old = s.channels[c.id] ?: ChannelSettings()
            s.copy(channels = s.channels + (c.id to old.copy(level = level)))
        }
        pushSettings(c.guildId, JSONObject().put("channel_overrides", JSONObject().put(c.id, JSONObject().put("message_notifications", level))))
    }

    // ---- People ----

    /** Activities across all your signed-in sessions; Discord's "all" session already merges them. */
    private fun sessionActivities(sessions: JSONArray?): List<Activity>? {
        sessions ?: return null
        val list = (0 until sessions.length()).mapNotNull { sessions.optJSONObject(it) }
        val all = list.firstOrNull { it.optString("session_id") == "all" }
        // This phone's own session comes first: a session left behind by a restart can keep an old
        // song in Discord's merged view for a while, and it would otherwise win.
        val mine = gateway?.sessionId?.let { id -> list.firstOrNull { it.optString("session_id") == id } }
        val acts = (mine?.let { Parse.activities(it) }.orEmpty()) +
            (if (all != null) Parse.activities(all) else list.flatMap { Parse.activities(it) })
        return acts.distinctBy { it.type to it.name }
    }

    private fun setMyActivities(acts: List<Activity>?) {
        val id = me?.id ?: return
        acts ?: return
        if (acts.isEmpty()) activities.remove(id) else activities[id] = acts
    }

    private fun presenceJson(): JSONObject {
        val activities = JSONArray()
        val custom = prefs.customStatus
        if (custom.isNotBlank()) {
            activities.put(JSONObject().put("type", 4).put("name", "Custom Status").put("state", custom))
        }
        playingActivity()?.let { activities.put(it) }
        listeningActivity()?.let { activities.put(it) }
        return JSONObject().put("status", prefs.status).put("since", 0).put("activities", activities).put("afk", false)
    }

    /** "Listening to Spotify: song by artist", from what's playing on the phone. */
    private fun listeningActivity(): JSONObject? {
        if (!prefs.shareListening || prefs.status == "invisible") return null
        val t = io.github.idea90.cordial.notify.NowPlaying.track ?: return null
        // Video apps show as "Watching YouTube", music as "Listening to Prism".
        val a = JSONObject().put("type", if (t.video) 3 else 2).put("name", t.app).put("details", t.title)
        t.artist?.let { a.put("state", it) }
        val assets = JSONObject()
        t.album?.let { assets.put("large_text", it) }
        // Pictures show only under your own Discord app, once Discord has fetched them.
        val appId = prefs.activityAppId
        val art = artKeys[t.songKey]?.ifEmpty { null }
        val icon = iconKeys[t.pkg]?.first
        if (appId.isNotBlank() && (art != null || icon != null)) {
            a.put("application_id", appId)
            if (art != null) {
                assets.put("large_image", art)
                // The music app's icon as a small badge on the cover.
                if (icon != null) assets.put("small_image", icon).put("small_text", t.app)
            } else {
                assets.put("large_image", icon)
            }
        }
        if (assets.length() > 0) a.put("assets", assets)
        if (t.durationMs > 0) {
            a.put("timestamps", JSONObject().put("start", t.startedAt).put("end", t.startedAt + t.durationMs))
        } else {
            a.put("timestamps", JSONObject().put("start", t.startedAt))
        }
        return a
    }

    /** Discord image keys for covers, per song; "" when there's none, so it isn't looked up again. */
    private val artKeys = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 200
    }

    /** How many times each song's cover was tried without luck; gives up after 3. */
    private val artTries = HashMap<String, Int>()

    /**
     * Works out [t]'s cover: the app's own link, else iTunes, else Deezer, else the picture the
     * music app shows (uploaded to a temporary image host), then has Discord host it.
     */
    private suspend fun findArt(t: io.github.idea90.cordial.notify.Track) {
        val appId = prefs.activityAppId
        if (appId.isBlank() || artKeys.containsKey(t.songKey)) return
        val r = rest ?: return
        val tries = artTries[t.songKey] ?: 0
        if (tries >= 3) return
        val sources = mutableListOf<suspend () -> String?>({ t.artUrl })
        // Music catalogs would guess wrong for videos; their own thumbnail is the right picture.
        if (prefs.artLookup) sources += if (t.video) listOf({ uploadPicture(t) }) else listOf({ itunesArt(t) }, { deezerArt(t) }, { uploadPicture(t) })
        var key: String? = null
        for (src in sources) {
            val url = src() ?: continue
            key = runCatching { r.externalAsset(appId, url) }.getOrNull()
            if (key != null) break
        }
        if (key != null) { artKeys[t.songKey] = key; artTries.remove(t.songKey) }
        else artTries[t.songKey] = tries + 1
    }

    /** Uploads the music app's own cover picture for [t] to a 3-day image host; returns its link. */
    private suspend fun uploadPicture(t: io.github.idea90.cordial.notify.Track): String? {
        val (k, bmp) = io.github.idea90.cordial.notify.NowPlaying.picture ?: return null
        if (k != t.songKey) return null
        return uploadImage(bmp, png = false)
    }

    /** Discord image keys for app icons, per package, with when they were made. */
    private val iconKeys = HashMap<String, Pair<String, Long>>()
    private val iconTries = HashMap<String, Int>()

    /**
     * The installed app [pkg]'s own icon as a Discord image key, made once and refreshed every
     * 2 days (the image host keeps uploads for 3). Null without an app ID or covers turned off.
     */
    private suspend fun appIconKey(pkg: String): String? {
        val appId = prefs.activityAppId
        if (appId.isBlank() || !prefs.artLookup) return null
        iconKeys[pkg]?.let { (k, at) -> if (System.currentTimeMillis() - at < 48 * 3600_000L) return k }
        val tries = iconTries[pkg] ?: 0
        if (tries >= 3) return iconKeys[pkg]?.first
        val r = rest ?: return null
        val bmp = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val d = appContext.packageManager.getApplicationIcon(pkg)
                android.graphics.Bitmap.createBitmap(256, 256, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                    d.setBounds(0, 0, 256, 256)
                    d.draw(android.graphics.Canvas(b))
                }
            }.getOrNull()
        } ?: return null
        val key = uploadImage(bmp, png = true)?.let { url -> runCatching { r.externalAsset(appId, url) }.getOrNull() }
        if (key != null) { iconKeys[pkg] = key to System.currentTimeMillis(); iconTries.remove(pkg) }
        else iconTries[pkg] = tries + 1
        return key ?: iconKeys[pkg]?.first
    }

    /** Puts [bmp] (at most 512 pixels across) on a temporary image host for 3 days; returns its link. */
    private suspend fun uploadImage(bmp: android.graphics.Bitmap, png: Boolean): String? {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val side = 512
                val scaled = if (bmp.width > side || bmp.height > side) {
                    val f = side.toFloat() / maxOf(bmp.width, bmp.height)
                    android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
                } else bmp
                val format = if (png) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG
                val bytes = java.io.ByteArrayOutputStream().also { scaled.compress(format, 90, it) }.toByteArray()
                val name = if (png) "icon.png" else "cover.jpg"
                val body = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
                    .addFormDataPart("reqtype", "fileupload")
                    .addFormDataPart("time", "72h")
                    .addFormDataPart("fileToUpload", name, bytes.toRequestBody((if (png) "image/png" else "image/jpeg").toMediaType()))
                    .build()
                val req = okhttp3.Request.Builder().url("https://litterbox.catbox.moe/resources/internals/api.php").post(body).build()
                okhttp3.OkHttpClient().newCall(req).execute().use { res ->
                    res.body?.string()?.trim()?.takeIf { res.isSuccessful && it.startsWith("https://") }
                }
            }.getOrNull()
        }
    }

    /** Fetches a small JSON answer from a public music catalog, or null. */
    private suspend fun catalogJson(url: String): JSONObject? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        runCatching {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            try {
                if (conn.responseCode != 200) null
                else JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    /** The cover from Apple's iTunes catalog for the song, 512 pixels across, or null. */
    private suspend fun itunesArt(t: io.github.idea90.cordial.notify.Track): String? {
        val term = java.net.URLEncoder.encode(listOfNotNull(t.artist, t.title).joinToString(" ").take(200), "UTF-8")
        return catalogJson("https://itunes.apple.com/search?media=music&entity=song&limit=1&term=$term")
            ?.optJSONArray("results")?.optJSONObject(0)?.optString("artworkUrl100")?.ifBlank { null }
            ?.replace("100x100bb", "512x512bb")
    }

    /** The cover from Deezer's catalog, 500 pixels across, or null. Tried when iTunes finds nothing. */
    private suspend fun deezerArt(t: io.github.idea90.cordial.notify.Track): String? {
        val q = java.net.URLEncoder.encode(
            (t.artist?.let { "artist:\"${it.replace("\"", "")}\" " } ?: "") + "track:\"${t.title.replace("\"", "")}\"", "UTF-8",
        )
        val album = catalogJson("https://api.deezer.com/search?limit=1&q=$q")?.optJSONArray("data")?.optJSONObject(0)?.optJSONObject("album")
        return album?.optString("cover_big")?.ifBlank { null }?.takeIf { it.startsWith("https://") }
    }

    private var listeningJob: kotlinx.coroutines.Job? = null
    private var listeningSentAt = 0L
    private var listeningSent: String? = null

    /**
     * Sends your status again when the song changes, is paused or is skipped through. Waits a moment
     * for players to settle, and sends at most every 15 seconds, so Discord's limits aren't hit.
     */
    /** Something changed since the update in progress started looking; it goes round once more. */
    private var listeningDirty = false

    fun nowPlayingChanged() {
        listeningDirty = true
        // An update already in progress picks up the change. Restarting it instead would cancel
        // slow cover uploads, and players that report often would keep it from ever sending.
        if (listeningJob?.isActive == true) return
        listeningJob = scope.launch {
            while (listeningDirty) {
                listeningDirty = false
                delay(1500)
                val wait = listeningSentAt + 15_000 - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                val t = io.github.idea90.cordial.notify.NowPlaying.track?.takeIf { prefs.shareListening }
                if (t != null) { findArt(t); appIconKey(t.pkg) }
                val g = io.github.idea90.cordial.notify.GameWatch.game?.takeIf { prefs.shareGames }
                if (g != null) appIconKey(g.pkg)
                // The song may have moved on while its cover was found; send what's playing now.
                val now = io.github.idea90.cordial.notify.NowPlaying.track?.takeIf { prefs.shareListening }
                if (now?.songKey != t?.songKey) { listeningDirty = true; continue }
                // Skipping around within a song moves its start; ignore drifts under 10 seconds.
                val song = t?.let { "${it.songKey}|${it.startedAt / 10_000}|${artKeys[it.songKey]}|${iconKeys[it.pkg]?.first}|${prefs.activityAppId}" }
                val game = g?.let { "${it.pkg}|${it.since}|${iconKeys[it.pkg]?.first}" }
                val key = if (song == null && game == null) null else "$song#$game"
                if (key == listeningSent) continue
                listeningSent = key
                listeningSentAt = System.currentTimeMillis()
                gateway?.sendOp(3, presenceJson())
            }
        }
    }

    private var statusClearJob: kotlinx.coroutines.Job? = null

    /** Clears the custom status here once its time is up; Discord clears its own copy. */
    private fun scheduleStatusClear() {
        statusClearJob?.cancel()
        val end = prefs.customStatusEnd
        if (end <= 0 || prefs.customStatus.isBlank()) return
        statusClearJob = scope.launch {
            kotlinx.coroutines.delay((end - System.currentTimeMillis()).coerceAtLeast(0))
            if (prefs.customStatusEnd == end) setStatus(prefs.status, "")
        }
    }

    /** [clearAt] is when the custom status should go away (epoch millis), or 0 to keep it. */
    fun setStatus(status: String, custom: String, clearAt: Long = if (custom.trim() == prefs.customStatus) prefs.customStatusEnd else 0L) {
        prefs.setStatus(status)
        prefs.setCustomStatus(custom.trim())
        prefs.setCustomStatusEnd(if (custom.isBlank()) 0L else clearAt)
        scheduleStatusClear()
        me?.id?.let { presence[it] = status; if (custom.isBlank()) customStatus.remove(it) else customStatus[it] = custom.trim() }
        gateway?.sendOp(3, presenceJson())
        val r = rest ?: return
        scope.launch {
            runCatching {
                r.settings(
                    JSONObject().put("status", status)
                        .put("custom_status", if (custom.isBlank()) JSONObject.NULL else JSONObject().put("text", custom.trim()).apply {
                            if (clearAt > 0) put("expires_at", java.time.Instant.ofEpochMilli(clearAt).toString())
                        })
                )
            }
        }
    }

    /** Opens the DM with someone, then calls [then] with its channel id. */
    fun openDm(userId: String, then: (String) -> Unit) {
        dms.firstOrNull { it.type == ChannelType.DM && it.recipients.singleOrNull()?.id == userId }?.let { then(it.id); return }
        val r = rest ?: return
        scope.launch {
            try {
                val c = Parse.channel(r.openDm(userId), null, users)
                putChannel(c)
                then(c.id)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't open the conversation")
            }
        }
    }

    /** Opens a DM with one person, or starts a group chat with several. */
    fun openGroup(userIds: List<String>, then: (String) -> Unit) {
        if (userIds.size == 1) return openDm(userIds[0], then)
        val r = rest ?: return
        scope.launch {
            try {
                val c = Parse.channel(r.openGroup(userIds), null, users)
                putChannel(c)
                then(c.id)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't start the group")
            }
        }
    }

    /** Runs a change to a chat, saying [what] failed if it does. */
    fun chatAction(what: String, done: () -> Unit = {}, failed: () -> Unit = {}, block: suspend (Rest) -> Unit) {
        val r = rest ?: return failed()
        scope.launch {
            try {
                block(r)
                done()
            } catch (e: Exception) {
                notice = errorText(e, what)
                failed()
            }
        }
    }

    fun renameGroup(ch: Channel, name: String) = chatAction("Couldn't rename the group") { r ->
        putChannel(Parse.channel(r.renameChannel(ch.id, name.trim()), null, users))
    }

    fun addToGroup(ch: Channel, userId: String) = chatAction("Couldn't add them") { it.addRecipient(ch.id, userId) }

    fun removeFromGroup(ch: Channel, userId: String) = chatAction("Couldn't remove them") { it.removeRecipient(ch.id, userId) }

    fun leaveGroup(ch: Channel, done: () -> Unit) = chatAction("Couldn't leave the group", done = {
        dms.removeAll { it.id == ch.id }
        done()
    }) { it.closeChannel(ch.id) }

    /** Sends a message that was waiting for its time. Throws when it couldn't. */
    suspend fun sendScheduled(s: ScheduledMessage) {
        val r = rest ?: throw IOException("Not signed in")
        r.send(s.channelId, s.text, newNonce(), s.replyToId, emptyList(), flags = if (s.silent) SILENT else 0)
    }

    // ---- Moderation and server management ----

    /** True when you have [bit] server-wide in [g] (owners and admins have everything). */
    fun canGuild(g: Guild, bit: Long): Boolean {
        val myId = me?.id ?: return false
        return Permissions.base(g, myId) and bit != 0L
    }

    /** True when you have any of the permissions that open Server settings. */
    fun canManageServer(g: Guild): Boolean = canGuild(
        g, Permissions.MANAGE_GUILD or Permissions.MANAGE_ROLES or Permissions.MANAGE_CHANNELS or Permissions.BAN_MEMBERS or Permissions.VIEW_AUDIT_LOG or Permissions.MANAGE_WEBHOOKS,
    )

    /** Where your highest role sits; owners sit above everything. */
    fun myTopRole(g: Guild): Int {
        if (g.ownerId == me?.id) return Int.MAX_VALUE
        val mine = g.myRoles ?: return 0
        return g.roles.filter { it.id in mine }.maxOfOrNull { it.position } ?: 0
    }

    /** True when you rank above [userId] here, so you can kick, ban, time them out or change their roles. */
    fun outranks(g: Guild, userId: String, roles: List<String>?): Boolean {
        val myId = me?.id ?: return false
        if (userId == myId || userId == g.ownerId) return false
        if (g.ownerId == myId) return true
        val theirs = roles ?: member(g.id, userId)?.roles.orEmpty()
        val top = g.roles.filter { it.id in theirs }.maxOfOrNull { it.position } ?: 0
        return myTopRole(g) > top
    }

    fun kick(guildId: String, userId: String, reason: String?, done: () -> Unit = {}) =
        chatAction("Couldn't kick them", done = { notice = "Kicked."; done() }) { it.kick(guildId, userId, reason) }

    fun ban(guildId: String, userId: String, deleteSeconds: Int, reason: String?, done: () -> Unit = {}) =
        chatAction("Couldn't ban them", done = { notice = "Banned."; done() }) { it.ban(guildId, userId, deleteSeconds, reason) }

    fun unban(guildId: String, userId: String, done: () -> Unit = {}) =
        chatAction("Couldn't unban them", done = { notice = "Unbanned."; done() }) { it.unban(guildId, userId) }

    /** Times someone out for [seconds], or lifts it when [seconds] is 0. */
    fun timeout(guildId: String, userId: String, seconds: Long, reason: String?, done: () -> Unit = {}) =
        chatAction(if (seconds > 0) "Couldn't time them out" else "Couldn't remove the timeout", done = {
            notice = if (seconds > 0) "Timed out." else "Timeout removed."
            done()
        }) { r ->
            val until: Any = if (seconds > 0) java.time.Instant.now().plusSeconds(seconds).toString() else JSONObject.NULL
            r.editMember(guildId, userId, JSONObject().put("communication_disabled_until", until), reason)
        }

    fun setMemberRoles(guildId: String, userId: String, roles: List<String>, done: () -> Unit = {}) =
        chatAction("Couldn't change their roles", done = { notice = "Roles saved."; done() }) { r ->
            Parse.member(r.editMember(guildId, userId, JSONObject().put("roles", JSONArray(roles))))?.let { members["$guildId:$userId"] = it }
        }

    fun setMemberNick(guildId: String, userId: String, nick: String) =
        chatAction("Couldn't change their nickname", done = { notice = "Nickname changed." }) { r ->
            Parse.member(r.editMember(guildId, userId, JSONObject().put("nick", nick.trim().ifBlank { JSONObject.NULL })))
                ?.let { members["$guildId:$userId"] = it }
        }

    fun editGuild(guildId: String, body: JSONObject, done: () -> Unit = {}) =
        chatAction("Couldn't save the server", done = { notice = "Server saved."; done() }) { r ->
            val o = r.editGuild(guildId, body)
            updateGuild(guildId) { g ->
                g.copy(
                    name = o.optString("name", g.name), icon = o.str("icon"), banner = o.str("banner"),
                    description = o.str("description"), defaultNotifications = o.optInt("default_message_notifications", g.defaultNotifications),
                )
            }
        }

    fun createRole(guildId: String, name: String, done: (Role) -> Unit = {}) {
        var made: Role? = null
        chatAction("Couldn't make the role", done = { made?.let(done) }) { r ->
            val role = Parse.role(r.createRole(guildId, JSONObject().put("name", name.trim().ifBlank { "new role" })))
            updateGuild(guildId) { g -> g.copy(roles = g.roles.filter { it.id != role.id } + role) }
            made = role
        }
    }

    fun editRole(guildId: String, roleId: String, body: JSONObject, done: () -> Unit = {}) =
        chatAction("Couldn't save the role", done = { notice = "Role saved."; done() }) { r ->
            val role = Parse.role(r.editRole(guildId, roleId, body))
            updateGuild(guildId) { g -> g.copy(roles = g.roles.filter { it.id != role.id } + role) }
        }

    fun deleteRole(guildId: String, roleId: String, done: () -> Unit = {}) =
        chatAction("Couldn't delete the role", done = { notice = "Role deleted."; done() }) { r ->
            r.deleteRole(guildId, roleId)
            updateGuild(guildId) { g -> g.copy(roles = g.roles.filter { it.id != roleId }) }
        }

    fun createChannel(guildId: String, name: String, type: Int, parentId: String?, done: (Channel) -> Unit = {}) {
        var made: Channel? = null
        chatAction("Couldn't make the channel", done = { made?.let(done) }) { r ->
            val body = JSONObject().put("name", name.trim()).put("type", type)
            if (parentId != null && type != ChannelType.CATEGORY) body.put("parent_id", parentId)
            val ch = Parse.channel(r.createChannel(guildId, body), guildId, users)
            putChannel(ch)
            made = ch
        }
    }

    fun editChannelSettings(ch: Channel, body: JSONObject, done: () -> Unit = {}) =
        chatAction("Couldn't save the channel", done = { notice = "Channel saved."; done() }) { r ->
            putChannel(Parse.channel(r.editChannel(ch.id, body), ch.guildId, users))
        }

    fun deleteChannel(ch: Channel, done: () -> Unit = {}) =
        chatAction("Couldn't delete the channel", done = { notice = "Channel deleted."; done() }) { r ->
            r.deleteChannel(ch.id)
            val gid = ch.guildId ?: return@chatAction
            updateGuild(gid) { g -> g.copy(channels = g.channels.filter { it.id != ch.id }) }
        }

    /** Saves a role's override in a channel; both 0 removes it. */
    fun setOverwrite(ch: Channel, targetId: String, type: Int, allow: Long, deny: Long, done: () -> Unit = {}) =
        chatAction("Couldn't save the permissions", done = { notice = "Permissions saved."; done() }) { r ->
            if (allow == 0L && deny == 0L && targetId != ch.guildId) r.deleteOverwrite(ch.id, targetId)
            else r.putOverwrite(ch.id, targetId, type, allow, deny)
            val rest = ch.overwrites.filter { it.id != targetId }
            val list = if (allow == 0L && deny == 0L && targetId != ch.guildId) rest else rest + Overwrite(targetId, type, allow, deny)
            putChannel((channel(ch.id) ?: ch).copy(overwrites = list))
        }

    /** Moves a role one place up ([up]) or down among the roles you can change. */
    fun moveRole(guildId: String, roleId: String, up: Boolean) {
        val g = guild(guildId) ?: return
        val list = g.roles.filter { it.id != g.id }.sortedWith(compareBy({ it.position }, { it.id })).toMutableList()
        val i = list.indexOfFirst { it.id == roleId }
        val j = if (up) i + 1 else i - 1
        if (i < 0 || j !in list.indices) return
        if (list[j].position >= myTopRole(g) || list[i].position >= myTopRole(g)) { notice = "You can only move roles below your highest role."; return }
        java.util.Collections.swap(list, i, j)
        val order = list.mapIndexed { k, r -> r.id to k + 1 }
        val pos = order.toMap()
        updateGuild(guildId) { gg -> gg.copy(roles = gg.roles.map { r -> pos[r.id]?.let { r.copy(position = it) } ?: r }) }
        chatAction("Couldn't move the role") { it.reorderRoles(guildId, order) }
    }

    /** Moves a channel one place up or down among the channels next to it (same category, same kind). */
    fun moveChannel(ch: Channel, up: Boolean) {
        val gid = ch.guildId ?: return
        val g = guild(gid) ?: return
        fun voiceish(c: Channel) = c.type == ChannelType.VOICE || c.type == ChannelType.STAGE
        val siblings = g.channels.filter {
            if (ch.type == ChannelType.CATEGORY) it.type == ChannelType.CATEGORY
            else it.type != ChannelType.CATEGORY && it.parentId == ch.parentId && voiceish(it) == voiceish(ch)
        }.sortedWith(compareBy({ it.position }, { it.id })).toMutableList()
        val i = siblings.indexOfFirst { it.id == ch.id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in siblings.indices) return
        java.util.Collections.swap(siblings, i, j)
        val base = siblings.minOf { it.position }.coerceAtLeast(0)
        val order = siblings.mapIndexed { k, c -> c.id to base + k }
        val pos = order.toMap()
        updateGuild(gid) { gg -> gg.copy(channels = gg.channels.map { c -> pos[c.id]?.let { c.copy(position = it) } ?: c }) }
        chatAction("Couldn't move the channel") { it.reorderChannels(gid, order) }
    }

    fun createGuild(name: String, done: (String) -> Unit = {}) {
        var id: String? = null
        chatAction("Couldn't make the server", done = { id?.let(done) }) { r ->
            id = r.createGuild(name.trim(), null).optString("id").ifBlank { null }
        }
    }

    fun setNickname(guildId: String, nick: String) = chatAction("Couldn't change your nickname", done = { notice = "Nickname changed." }) {
        it.setNickname(guildId, nick.trim())
    }

    /**
     * Saves your profile. [avatar] and [banner] are image data URIs, "" to remove, or null to keep.
     */
    fun saveProfile(
        displayName: String, bio: String, pronouns: String, avatar: String? = null, banner: String? = null,
        failed: () -> Unit, done: () -> Unit,
    ) = chatAction("Couldn't save your profile", done = {
        notice = "Profile saved."
        done()
    }, failed = failed) { r ->
        val body = JSONObject()
        if (displayName.trim() != (me?.globalName ?: "")) body.put("global_name", displayName.trim().ifBlank { JSONObject.NULL })
        avatar?.let { body.put("avatar", it.ifEmpty { JSONObject.NULL }) }
        banner?.let { body.put("banner", it.ifEmpty { JSONObject.NULL }) }
        if (body.length() > 0) {
            me = Parse.user(r.editMe(body)).also { users[it.id] = it }
            saveAccount()
        }
        r.setProfile(bio.trim(), pronouns.trim())
    }

    // ---- Account: confirming it's you, username, email, password ----

    /** Discord asked to confirm it's you before [retry]: a 2FA code, a backup code or your password. */
    class MfaAsk(val ticket: String, val methods: List<String>, val retry: () -> Unit, val cancel: () -> Unit)

    var mfaAsk by mutableStateOf<MfaAsk?>(null)

    /**
     * Like [chatAction], for changes Discord guards with 2FA or a password: when it asks, [mfaAsk] is set,
     * and the change is tried again once [finishMfa] succeeds. [failed] gets Discord's reason.
     */
    fun sudoAction(what: String, done: () -> Unit = {}, failed: (String) -> Unit = {}, block: suspend (Rest) -> Unit) {
        val r = rest ?: return failed("Not signed in")
        scope.launch {
            try {
                block(r)
                done()
            } catch (e: Exception) {
                val ask = (e as? HttpException)?.mfa
                if (ask != null && ask.second.any { it in MFA_KINDS }) {
                    mfaAsk = MfaAsk(ask.first, ask.second.filter { it in MFA_KINDS }, retry = { sudoAction(what, done, failed, block) }, cancel = { failed("") })
                } else {
                    failed(errorText(e, what))
                }
            }
        }
    }

    fun finishMfa(ask: MfaAsk, type: String, code: String, onError: (String) -> Unit) {
        val r = rest ?: return
        scope.launch {
            try {
                r.mfaFinish(ask.ticket, type, code.trim().replace(" ", ""))
                mfaAsk = null
                ask.retry()
            } catch (e: Exception) {
                onError(errorText(e, if (type == "password") "Wrong password" else "That code didn't work"))
            }
        }
    }

    fun cancelMfa() {
        mfaAsk?.cancel?.invoke()
        mfaAsk = null
    }

    /** After a username or email change: keep the new user. */
    fun meChanged(o: JSONObject) {
        me = Parse.user(o).also { users[it.id] = it }
        o.optString("email").ifBlank { null }?.let { meEmail = it }
        saveAccount()
        // A password change ends every old sign-in, this one too; the answer carries the new one.
        o.optString("token").ifBlank { null }?.let { t -> if (t != token) signIn(t) }
    }

    fun addFriend(username: String, done: (Boolean) -> Unit) {
        val r = rest ?: return
        scope.launch {
            try {
                r.addFriend(username.trim().removePrefix("@"))
                notice = "Friend request sent."
                done(true)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't send the friend request")
                done(false)
            }
        }
    }

    /** Accept a request (or send one to someone you know), block (type 2), or remove. */
    fun relationship(userId: String, action: String) {
        val r = rest ?: return
        scope.launch {
            try {
                when (action) {
                    "accept", "add" -> r.putRelationship(userId)
                    "block" -> r.putRelationship(userId, 2)
                    else -> r.removeRelationship(userId)
                }
            } catch (e: Exception) {
                notice = errorText(e, "That didn't work")
            }
        }
    }

    /** Asks Discord for a server's member list as seen from [channelId], up to [upTo] people. */
    fun subscribeMembers(guildId: String, channelId: String, upTo: Int = 99) {
        val g = gateway ?: return
        if (memberSub[guildId] != channelId) {
            memberSub[guildId] = channelId
            memberItems.remove(guildId)
            memberLists.remove(guildId)
        }
        val ranges = JSONArray().put(JSONArray().put(0).put(99))
        if (upTo > 99) {
            val start = (upTo / 100) * 100
            ranges.put(JSONArray().put(start - 100).put(start - 1))
            ranges.put(JSONArray().put(start).put(start + 99))
        }
        g.sendOp(
            14,
            JSONObject().put("guild_id", guildId).put("typing", true).put("threads", true).put("activities", true)
                .put("channels", JSONObject().put(channelId, ranges))
        )
    }

    // ---- Small helpers ----

    private fun bumpLast(channelId: String, id: String) {
        if (idCompare(id, lastMessage[channelId]) > 0) lastMessage[channelId] = id
    }

    private fun remember(m: Message) {
        users[m.author.id] = m.author
        m.mentions.forEach { users[it.id] = it }
        m.referenced?.let { users[it.author.id] = it.author }
        val gid = m.guildId ?: channel(m.channelId)?.guildId
        if (gid != null && m.member != null) members["$gid:${m.author.id}"] = m.member
    }

    fun rememberAll(list: List<Message>) = list.forEach { remember(it) }

    private fun upsert(m: Message) {
        remember(m)
        val list = messageLists[m.channelId] ?: return
        val i = list.indexOfFirst { it.id == m.id || (m.nonce != null && it.nonce == m.nonce && (it.pending || it.failed)) }
        if (i >= 0) {
            val old = list[i]
            list[i] = m.copy(referenced = m.referenced ?: old.referenced, member = m.member ?: old.member)
        } else if (hasNewer[m.channelId] != true && (list.isNotEmpty() || hasMore.containsKey(m.channelId))) {
            val insertAt = list.indexOfFirst { it.pending || it.failed }.let { if (it < 0) list.size else it }
            list.add(insertAt, m)
        }
    }

    private val MFA_KINDS = setOf("totp", "backup", "password", "sms")
    private val SILENT = 1 shl 12

    fun errorText(e: Exception, what: String): String = when (e) {
        is HttpException -> when (e.code) {
            403 -> "$what: you don't have permission."
            401 -> "$what: your sign-in stopped working."
            else -> "$what: ${e.discordMessage ?: "error ${e.code}"}"
        }
        else -> "$what. Check your connection."
    }

    /** True when [m] pings you: by name, a reply ping, @everyone or one of your roles (unless the server mutes those). */
    fun isMentioned(m: Message, c: Channel?): Boolean {
        val myId = me?.id ?: return false
        if (m.mentions.any { it.id == myId }) return true
        val gid = c?.guildId ?: m.guildId ?: return false
        val s = settingsFor(gid)
        if (m.mentionEveryone && s?.suppressEveryone != true) return true
        if (s?.suppressRoles == true) return false
        val mine = guild(gid)?.myRoles ?: return false
        return m.mentionRoles.any { it in mine }
    }

    // ---- Live events (called on the network thread) ----

    private fun handle(type: String, d: JSONObject) {
        when (type) {
            "INTERACTION_SUCCESS" -> d.str("nonce")?.let { n -> scope.launch { pendingInteractions.remove(n) } }
            "INTERACTION_FAILURE" -> d.str("nonce")?.let { n ->
                scope.launch { if (pendingInteractions.remove(n) != null) notice = "The bot didn't answer." }
            }
            "INTERACTION_MODAL_CREATE" -> {
                val md = Parse.modal(d, channel(d.optString("channel_id"))?.guildId)
                scope.launch {
                    d.str("nonce")?.let { pendingInteractions.remove(it) }
                    modal = md
                }
            }
            "READY" -> {
                val parsed = parseReady(d)
                val mine = sessionActivities(d.optJSONArray("sessions"))
                scope.launch {
                    applyReady(parsed)
                    setMyActivities(mine)
                }
            }
            // Your own presence: what you play or listen to on any device, Spotify included.
            "SESSIONS_REPLACE" -> {
                val mine = sessionActivities(d.optJSONArray("items"))
                scope.launch { setMyActivities(mine) }
            }
            "READY_SUPPLEMENTAL" -> {
                val pres = HashMap<String, Pair<String, String?>>()
                val mp = d.optJSONObject("merged_presences")
                val acts = HashMap<String, List<Activity>>()
                mp?.optJSONArray("friends").mapObjects { p -> readPresence(p)?.let { pres[it.first] = it.second; acts[it.first] = Parse.activities(p) } }
                val gp = mp?.optJSONArray("guilds")
                if (gp != null) for (i in 0 until gp.length()) gp.optJSONArray(i).mapObjects { p -> readPresence(p)?.let { pres[it.first] = it.second; acts[it.first] = Parse.activities(p) } }
                scope.launch { acts.forEach { (id, a) -> if (a.isEmpty()) activities.remove(id) else activities[id] = a } }
                val voice = ArrayList<Pair<String, VoiceState>>()
                d.optJSONArray("guilds").mapObjects { g ->
                    val gid = g.optString("id")
                    g.optJSONArray("voice_states").mapObjects { v -> readVoice(v)?.let { voice.add("$gid:${it.userId}" to it) } }
                }
                scope.launch {
                    pres.forEach { (id, p) -> presence[id] = p.first; p.second?.let { customStatus[id] = it } ?: customStatus.remove(id) }
                    voice.forEach { (k, v) -> voiceStates[k] = v }
                }
            }
            "GUILD_CREATE" -> {
                val memberArray = d.optJSONArray("members")
                val g = Parse.guild(d, null)
                val voice = d.optJSONArray("voice_states").mapObjects { readVoice(it) }
                scope.launch {
                    // Find your roles here on the main thread: READY sets `me` there, and a server that
                    // arrives just after READY used to see no `me` yet, get no roles, and count as admin.
                    val myId = me?.id
                    val mine = if (myId == null) null else memberArray.mapObjects { m ->
                        if (m.optJSONObject("user")?.optString("id") == myId || m.optString("user_id") == myId) m else null
                    }.firstOrNull()
                    val roles = mine?.let { rolesOf(it) }
                    if (mine?.optBoolean("pending") == true) rulesPending[g.id] = true
                    putGuild(if (roles != null) g.copy(myRoles = roles) else g)
                    voice.forEach { voiceStates["${g.id}:${it.userId}"] = it }
                }
            }
            "GUILD_UPDATE" -> {
                val id = d.optString("id")
                scope.launch {
                    val i = guilds.indexOfFirst { it.id == id }
                    if (i >= 0) {
                        val old = guilds[i]
                        val roles = d.optJSONArray("roles").mapObjects { Parse.role(it) }
                        guilds[i] = old.copy(
                            name = d.optString("name", old.name),
                            icon = d.str("icon"),
                            ownerId = d.str("owner_id") ?: old.ownerId,
                            roles = roles.ifEmpty { old.roles },
                            description = d.str("description") ?: old.description,
                            banner = d.str("banner"),
                        )
                    }
                }
            }
            "GUILD_DELETE" -> {
                val id = d.optString("id")
                if (!d.optBoolean("unavailable")) scope.launch { guilds.removeAll { it.id == id } }
            }
            "GUILD_EMOJIS_UPDATE" -> {
                val gid = d.optString("guild_id")
                val emojis = d.optJSONArray("emojis").mapObjects { Parse.emoji(it, gid) }
                scope.launch { updateGuild(gid) { it.copy(emojis = emojis) } }
            }
            "GUILD_STICKERS_UPDATE" -> {
                val gid = d.optString("guild_id")
                val stickers = d.optJSONArray("stickers").mapObjects { Parse.sticker(it, gid) }
                scope.launch { updateGuild(gid) { it.copy(stickers = stickers) } }
            }
            "GUILD_MEMBERS_CHUNK" -> {
                val gid = d.optString("guild_id")
                val found = d.optJSONArray("members").mapObjects { o ->
                    o.optJSONObject("user")?.let { Parse.user(it) }?.let { u -> Triple(u, Parse.member(o), u.id) }
                }
                scope.launch {
                    for ((u, info, uid) in found) {
                        users[uid] = u
                        if (info != null) members["$gid:$uid"] = info
                    }
                    if (found.isNotEmpty()) usersRevision++
                }
            }
            "GUILD_MEMBER_UPDATE" -> {
                val gid = d.optString("guild_id")
                val uid = d.optJSONObject("user")?.optString("id") ?: return
                val info = Parse.member(d)
                val pending = d.optBoolean("pending")
                scope.launch {
                    if (info != null) members["$gid:$uid"] = info
                    if (uid == me?.id) {
                        updateGuild(gid) { it.copy(myRoles = info?.roles ?: it.myRoles) }
                        if (pending) rulesPending[gid] = true else rulesPending.remove(gid)
                    }
                }
            }
            "GUILD_MEMBER_LIST_UPDATE" -> {
                val gid = d.optString("guild_id")
                val parsed = parseMemberOps(d)
                scope.launch { applyMemberOps(gid, d.optInt("online_count"), d.optInt("member_count"), parsed) }
            }
            "GUILD_ROLE_CREATE", "GUILD_ROLE_UPDATE" -> {
                val gid = d.optString("guild_id")
                val role = d.optJSONObject("role")?.let { Parse.role(it) } ?: return
                scope.launch { updateGuild(gid) { g -> g.copy(roles = g.roles.filter { it.id != role.id } + role) } }
            }
            "GUILD_ROLE_DELETE" -> {
                val gid = d.optString("guild_id")
                val rid = d.optString("role_id")
                scope.launch { updateGuild(gid) { g -> g.copy(roles = g.roles.filter { it.id != rid }) } }
            }
            // Parsed on the main thread: it reads `users`, which only the main thread may touch.
            "CHANNEL_CREATE", "CHANNEL_UPDATE" -> scope.launch { putChannel(Parse.channel(d, null, users)) }
            "CHANNEL_RECIPIENT_ADD", "CHANNEL_RECIPIENT_REMOVE" -> {
                val cid = d.optString("channel_id")
                val u = d.optJSONObject("user")?.let { Parse.user(it) } ?: return
                val add = type == "CHANNEL_RECIPIENT_ADD"
                scope.launch {
                    users[u.id] = u
                    if (!add && u.id == me?.id) { dms.removeAll { it.id == cid }; return@launch }
                    val i = dms.indexOfFirst { it.id == cid }
                    if (i < 0) return@launch
                    val old = dms[i]
                    dms[i] = old.copy(recipients = if (add) old.recipients.filter { it.id != u.id } + u else old.recipients.filter { it.id != u.id })
                }
            }
            "CHANNEL_DELETE" -> {
                val id = d.optString("id")
                val gid = d.str("guild_id")
                scope.launch {
                    if (gid == null) dms.removeAll { it.id == id }
                    else updateGuild(gid) { g -> g.copy(channels = g.channels.filter { it.id != id }) }
                }
            }
            "THREAD_CREATE", "THREAD_UPDATE" -> {
                val joined = d.has("member")
                scope.launch {
                    putThread(Parse.channel(d, null, users))
                    if (joined) joinedThreads[d.optString("id")] = true
                }
            }
            "THREAD_MEMBER_UPDATE" -> {
                val id = d.optString("id")
                if (d.optString("user_id") == me?.id) scope.launch { joinedThreads[id] = true }
            }
            "THREAD_MEMBERS_UPDATE" -> {
                val id = d.optString("id")
                val myId = me?.id ?: return
                val added = d.optJSONArray("added_members").mapObjects { if (it.optString("user_id") == myId) true else null }.isNotEmpty()
                val removed = Parse.strings(d.optJSONArray("removed_member_ids")).contains(myId)
                scope.launch { if (added) joinedThreads[id] = true else if (removed) joinedThreads.remove(id) }
            }
            "THREAD_DELETE" -> {
                val id = d.optString("id")
                val gid = d.optString("guild_id")
                scope.launch { updateGuild(gid) { g -> g.copy(threads = g.threads.filter { it.id != id }) } }
            }
            "THREAD_LIST_SYNC" -> {
                val gid = d.optString("guild_id")
                val threads = d.optJSONArray("threads").mapObjects { Parse.channel(it, gid) }
                val mine = d.optJSONArray("members").mapObjects { m -> if (m.optString("user_id") == me?.id) m.optString("id") else null }
                scope.launch {
                    mine.forEach { joinedThreads[it] = true }
                    updateGuild(gid) { g ->
                        val ids = threads.map { it.id }.toHashSet()
                        g.copy(threads = g.threads.filter { it.id !in ids } + threads)
                    }
                    threads.forEach { t -> t.lastMessageId?.let { bumpLast(t.id, it) } }
                }
            }
            "MESSAGE_CREATE" -> {
                val m = Parse.message(d)
                scope.launch { onMessageCreate(m) }
            }
            "MESSAGE_UPDATE" -> {
                val id = d.optString("id")
                val cid = d.optString("channel_id")
                val full = if (d.has("author")) Parse.message(d) else null
                val embeds = if (d.has("embeds")) d.optJSONArray("embeds").mapObjects { Parse.embed(it) } else null
                val comps = if (d.has("components")) d.optJSONArray("components").mapObjects { Parse.component(it) } else null
                scope.launch {
                    val list = messageLists[cid] ?: return@launch
                    val i = list.indexOfFirst { it.id == id }
                    if (i < 0) return@launch
                    val old = list[i]
                    list[i] = full?.copy(
                        referenced = full.referenced ?: old.referenced,
                        reactions = if (d.has("reactions")) full.reactions else old.reactions,
                        member = full.member ?: old.member,
                        referenceDeleted = full.referenceDeleted || (full.referenced == null && old.referenceDeleted),
                        components = comps ?: old.components,
                        interactionName = full.interactionName ?: old.interactionName,
                        interactionUser = full.interactionUser ?: old.interactionUser,
                    ) ?: old.copy(embeds = embeds ?: old.embeds, components = comps ?: old.components)

                }
            }
            "MESSAGE_DELETE" -> {
                val id = d.optString("id")
                val cid = d.optString("channel_id")
                scope.launch { messageLists[cid]?.removeAll { it.id == id } }
            }
            "MESSAGE_DELETE_BULK" -> {
                val cid = d.optString("channel_id")
                val ids = d.optJSONArray("ids")?.let { a -> (0 until a.length()).map { a.optString(it) }.toHashSet() } ?: return
                scope.launch { messageLists[cid]?.removeAll { it.id in ids } }
            }
            "MESSAGE_REACTION_ADD", "MESSAGE_REACTION_REMOVE" -> {
                val cid = d.optString("channel_id")
                val mid = d.optString("message_id")
                val uid = d.optString("user_id")
                val e = d.optJSONObject("emoji") ?: return
                val name = e.optString("name")
                val eid = e.str("id")
                val animated = e.optBoolean("animated")
                val add = type == "MESSAGE_REACTION_ADD"
                val burst = d.optBoolean("burst") || d.optInt("type") == 1
                val colors = Parse.burstColors(d.optJSONArray("burst_colors"))
                scope.launch { changeReaction(cid, mid, uid, name, eid, animated, add, burst, colors) }
            }
            "MESSAGE_POLL_VOTE_ADD", "MESSAGE_POLL_VOTE_REMOVE" -> {
                val cid = d.optString("channel_id")
                val mid = d.optString("message_id")
                val uid = d.optString("user_id")
                val answer = d.optInt("answer_id", -1)
                val add = type == "MESSAGE_POLL_VOTE_ADD"
                scope.launch {
                    updatePoll(cid, mid) { p ->
                        p.copy(answers = p.answers.map { a ->
                            when {
                                a.id != answer -> a
                                // Your own votes are set when Discord answers, so a late echo is a no-op.
                                uid == me?.id -> if (a.meVoted == add) a else a.copy(meVoted = add, count = (a.count + if (add) 1 else -1).coerceAtLeast(0))
                                else -> a.copy(count = (a.count + if (add) 1 else -1).coerceAtLeast(0))
                            }
                        })
                    }
                }
            }
            "MESSAGE_REACTION_REMOVE_ALL" -> {
                val cid = d.optString("channel_id")
                val mid = d.optString("message_id")
                scope.launch {
                    val list = messageLists[cid] ?: return@launch
                    val i = list.indexOfFirst { it.id == mid }
                    if (i >= 0) list[i] = list[i].copy(reactions = emptyList())
                }
            }
            "MESSAGE_ACK" -> {
                val cid = d.optString("channel_id")
                val mid = d.optString("message_id")
                val count = d.optInt("mention_count", 0)
                scope.launch {
                    if (idCompare(mid, readState[cid]) >= 0) {
                        readState[cid] = mid
                        if (count == 0) { mentionCounts.remove(cid); onRead?.invoke(cid) } else mentionCounts[cid] = count
                    }
                }
            }
            "CHANNEL_PINS_UPDATE" -> Unit
            "TYPING_START" -> {
                val cid = d.optString("channel_id")
                val uid = d.optString("user_id")
                val member = d.optJSONObject("member")
                val nick = member?.str("nick")
                val u = member?.optJSONObject("user")?.let { Parse.user(it) }
                scope.launch {
                    if (uid == me?.id) return@launch
                    u?.let { users[it.id] = it }
                    val name = nick ?: users[uid]?.displayName ?: "Someone"
                    val until = System.currentTimeMillis() + 10_000
                    typing[cid] = (typing[cid].orEmpty().filter { it.userId != uid && it.until > System.currentTimeMillis() }) +
                        Typer(uid, name, until)
                    delay(10_500)
                    typing[cid] = typing[cid].orEmpty().filter { it.until > System.currentTimeMillis() }
                }
            }
            "USER_UPDATE" -> {
                val u = Parse.user(d)
                scope.launch { if (u.id == me?.id) me = u; users[u.id] = u }
            }
            "PRESENCE_UPDATE" -> {
                val p = readPresence(d) ?: return
                d.optJSONObject("user")?.takeIf { it.has("username") }?.let { val u = Parse.user(it); scope.launch { users[u.id] = u } }
                val acts = Parse.activities(d)
                scope.launch {
                    // Server presences say nothing new about friends seen elsewhere; only replace when there's a list.
                    if (d.has("activities")) { if (acts.isEmpty()) activities.remove(p.first) else activities[p.first] = acts }
                    presence[p.first] = p.second.first
                    p.second.second?.let { customStatus[p.first] = it } ?: customStatus.remove(p.first)
                }
            }
            "RELATIONSHIP_ADD", "RELATIONSHIP_UPDATE" -> {
                scope.launch {
                    val r = Parse.relationship(d, users) ?: return@launch
                    users[r.user.id] = r.user
                    val i = relationships.indexOfFirst { it.id == r.id }
                    if (i >= 0) relationships[i] = r.copy(user = r.user) else relationships.add(r)
                }
            }
            "RELATIONSHIP_REMOVE" -> {
                val id = d.optString("id")
                scope.launch { relationships.removeAll { it.id == id } }
            }
            "USER_GUILD_SETTINGS_UPDATE" -> {
                val s = Parse.guildSettings(d)
                scope.launch { guildSettings[s.guildId ?: "@me"] = s }
            }
            "CALL_CREATE", "CALL_UPDATE" -> {
                val ch = d.optString("channel_id")
                val ids = d.optJSONArray("ringing")
                val rung = (0 until (ids?.length() ?: 0)).map { ids!!.optString(it) }.toSet()
                // Only CALL_CREATE lists who's in it.
                val people = if (d.has("voice_states")) d.optJSONArray("voice_states").mapObjects { v -> readVoice(v.put("channel_id", ch)) } else null
                scope.launch {
                    if (people != null) {
                        dmVoiceKeys(ch).forEach { voiceStates.remove(it) }
                        people.forEach { voiceStates[":${it.userId}"] = it }
                    }
                    calls.onCall(ch, rung)
                }
            }
            "STREAM_CREATE" -> scope.launch { voice.share.onStreamCreate(d) }
            "STREAM_UPDATE" -> scope.launch { voice.share.onStreamUpdate(d) }
            "STREAM_SERVER_UPDATE" -> scope.launch { voice.share.onStreamServerUpdate(d) }
            "STREAM_DELETE" -> scope.launch { voice.share.onStreamDelete(d) }
            "VOICE_CHANNEL_EFFECT_SEND" -> scope.launch { soundboard.onEffect(d) }
            "CALL_DELETE" -> {
                val ch = d.optString("channel_id")
                scope.launch {
                    dmVoiceKeys(ch).forEach { voiceStates.remove(it) }
                    calls.onCallEnded(ch)
                }
            }
            "VOICE_STATE_UPDATE" -> {
                val gid = d.str("guild_id").orEmpty()
                val uid = d.optString("user_id")
                val v = readVoice(d)
                d.optJSONObject("member")?.optJSONObject("user")?.let { val u = Parse.user(it); scope.launch { users[u.id] = u } }
                scope.launch {
                    val here = voice.status?.channelId
                    val before = voiceStates["$gid:$uid"]?.channelId
                    if (v == null) voiceStates.remove("$gid:$uid") else voiceStates["$gid:$uid"] = v
                    if (here != null && uid != me?.id && (before == here) != (v?.channelId == here)) voice.othersChanged(joined = v?.channelId == here)
                }
                scope.launch { voice.onVoiceStateUpdate(d) }
            }
            "VOICE_SERVER_UPDATE" -> {
                scope.launch { voice.onVoiceServerUpdate(d) }
            }
        }
    }

    private fun readVoice(v: JSONObject): VoiceState? {
        val cid = v.str("channel_id") ?: return null
        return VoiceState(v.optString("user_id"), cid, v.optBoolean("self_mute"), v.optBoolean("self_deaf"))
    }

    /** userId to (status, custom status text). */
    private fun readPresence(p: JSONObject): Pair<String, Pair<String, String?>>? {
        val id = p.str("user_id") ?: p.optJSONObject("user")?.str("id") ?: return null
        val custom = p.optJSONArray("activities").mapObjects { a ->
            if (a.optInt("type") == 4) listOfNotNull(a.optJSONObject("emoji")?.str("name")?.takeIf { a.optJSONObject("emoji")?.str("id") == null }, a.str("state")).joinToString(" ").ifBlank { null } else null
        }.firstOrNull()
        return id to (p.optString("status", "offline") to custom)
    }

    private fun rolesOf(member: JSONObject): List<String> = Parse.strings(member.optJSONArray("roles"))

    private fun updateGuild(gid: String, change: (Guild) -> Guild) {
        val i = guilds.indexOfFirst { it.id == gid }
        if (i >= 0) guilds[i] = change(guilds[i])
    }

    // Member list ops arrive on the network thread; they are parsed there and applied on main.
    private sealed class MemberOp {
        data class Sync(val start: Int, val items: List<MemberRow?>) : MemberOp()
        data class Insert(val index: Int, val item: MemberRow?) : MemberOp()
        data class Update(val index: Int, val item: MemberRow?) : MemberOp()
        data class Delete(val index: Int) : MemberOp()
        data class Invalidate(val start: Int, val end: Int) : MemberOp()
    }

    private class MemberOps(val ops: List<MemberOp>, val groups: List<Pair<String, Int>>, val infos: List<Triple<String, MemberInfo, User>>)

    private fun memberRow(item: JSONObject?, infos: MutableList<Triple<String, MemberInfo, User>>): MemberRow? {
        if (item == null) return null
        item.optJSONObject("group")?.let { return MemberRow.Header(it.optString("id"), it.optInt("count")) }
        val m = item.optJSONObject("member") ?: return null
        val u = m.optJSONObject("user")?.let { Parse.user(it) } ?: return null
        val info = Parse.member(m) ?: MemberInfo(null, emptyList())
        infos.add(Triple(u.id, info, u))
        val status = m.optJSONObject("presence")?.optString("status", "offline") ?: "offline"
        return MemberRow.Person(u, info.nick, info.roles, status)
    }

    private fun parseMemberOps(d: JSONObject): MemberOps {
        val infos = ArrayList<Triple<String, MemberInfo, User>>()
        val ops = d.optJSONArray("ops").mapObjects { o ->
            when (o.optString("op")) {
                "SYNC" -> {
                    val range = o.optJSONArray("range")
                    val items = o.optJSONArray("items")
                    val list = if (items == null) emptyList() else (0 until items.length()).map { memberRow(items.optJSONObject(it), infos) }
                    MemberOp.Sync(range?.optInt(0) ?: 0, list)
                }
                "INSERT" -> MemberOp.Insert(o.optInt("index"), memberRow(o.optJSONObject("item"), infos))
                "UPDATE" -> MemberOp.Update(o.optInt("index"), memberRow(o.optJSONObject("item"), infos))
                "DELETE" -> MemberOp.Delete(o.optInt("index"))
                "INVALIDATE" -> o.optJSONArray("range")?.let { MemberOp.Invalidate(it.optInt(0), it.optInt(1)) }
                else -> null
            }
        }
        val groups = d.optJSONArray("groups").mapObjects { it.optString("id") to it.optInt("count") }
        return MemberOps(ops, groups, infos)
    }

    private fun applyMemberOps(gid: String, online: Int, total: Int, p: MemberOps) {
        val list = memberItems.getOrPut(gid) { ArrayList() }
        for ((uid, info, u) in p.infos) {
            members["$gid:$uid"] = info
            users[uid] = u
        }
        fun ensure(size: Int) { while (list.size < size) list.add(null) }
        for (op in p.ops) when (op) {
            is MemberOp.Sync -> { ensure(op.start + op.items.size); op.items.forEachIndexed { i, it -> list[op.start + i] = it } }
            is MemberOp.Insert -> { ensure(op.index); list.add(op.index, op.item) }
            is MemberOp.Update -> { ensure(op.index + 1); list[op.index] = op.item }
            is MemberOp.Delete -> if (op.index < list.size) list.removeAt(op.index)
            is MemberOp.Invalidate -> for (i in op.start..op.end) if (i < list.size) list[i] = null
        }
        for (row in list) if (row is MemberRow.Person) presence[row.user.id] = row.status
        val size = p.groups.sumOf { it.second + 1 }
        if (size > 0) { ensure(size); while (list.size > size) list.removeAt(list.size - 1) }
        memberLists[gid] = MemberListState(list.filterNotNull(), online, total)
    }

    private class Ready(
        val me: User,
        val email: String?,
        val users: List<User>,
        val guilds: List<Guild>,
        val dms: List<Channel>,
        val readState: Map<String, String>,
        val mentions: Map<String, Int>,
        val settings: List<GuildSettings>,
        val relationships: List<Relationship>,
        val voice: List<Pair<String, VoiceState>>,
        val folders: List<Proto.RawFolder>?,
        val joinedThreads: Set<String> = emptySet(),
        val rulesPending: Set<String> = emptySet(),
    )

    private fun parseReady(d: JSONObject): Ready {
        val meJson = d.optJSONObject("user") ?: JSONObject()
        val me = Parse.user(meJson)
        val userList = d.optJSONArray("users").mapObjects { Parse.user(it) }
        val userMap = HashMap<String, User>().apply { userList.forEach { put(it.id, it) }; put(me.id, me) }
        val merged = d.optJSONArray("merged_members")
        val guildArray = d.optJSONArray("guilds") ?: JSONArray()
        val guilds = ArrayList<Guild>()
        val joinedIds = HashSet<String>()
        val pendingIds = HashSet<String>()
        val voice = ArrayList<Pair<String, VoiceState>>()
        for (i in 0 until guildArray.length()) {
            val g = guildArray.optJSONObject(i) ?: continue
            if (g.optBoolean("unavailable") && !g.has("channels")) continue
            val mine = merged?.optJSONArray(i).mapObjects { m ->
                if (m.optString("user_id") == me.id || m.optJSONObject("user")?.optString("id") == me.id) m else null
            }.firstOrNull() ?: g.optJSONArray("members").mapObjects { m ->
                if (m.optJSONObject("user")?.optString("id") == me.id || m.optString("user_id") == me.id) m else null
            }.firstOrNull()
            val guild = Parse.guild(g, mine?.let { rolesOf(it) })
            guilds.add(guild)
            if (mine?.optBoolean("pending") == true) pendingIds.add(guild.id)
            g.optJSONArray("threads").mapObjects { t -> if (t.has("member")) joinedIds.add(t.optString("id")); null }
            g.optJSONArray("voice_states").mapObjects { v -> readVoice(v)?.let { voice.add("${guild.id}:${it.userId}" to it) } }
        }
        val dms = d.optJSONArray("private_channels").mapObjects { Parse.channel(it, null, userMap) }
        val reads = HashMap<String, String>()
        val mentions = HashMap<String, Int>()
        val entries: JSONArray? = when (val rs = d.opt("read_state")) {
            is JSONArray -> rs
            is JSONObject -> rs.optJSONArray("entries")
            else -> null
        }
        entries.mapObjects { e ->
            if (e.optInt("read_state_type", 0) != 0) return@mapObjects null
            val id = e.optString("id")
            val last = e.str("last_message_id")
            if (id.isNotBlank() && last != null) reads[id] = last
            val mc = e.optInt("mention_count")
            if (mc > 0) mentions[id] = mc
            null
        }
        val settingsArray: JSONArray? = when (val us = d.opt("user_guild_settings")) {
            is JSONArray -> us
            is JSONObject -> us.optJSONArray("entries")
            else -> null
        }
        val settings = settingsArray.mapObjects { Parse.guildSettings(it) }
        val relationships = d.optJSONArray("relationships").mapObjects { Parse.relationship(it, userMap) }
        // Server folders: newer accounts send them as protobuf, older ones as JSON.
        val folders = d.str("user_settings_proto")?.let { b64 ->
            runCatching { Proto.guildFolders(Base64.decode(b64, Base64.DEFAULT)) }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: d.optJSONObject("user_settings")?.optJSONArray("guild_folders")?.let { a ->
            a.mapObjects { f ->
                Proto.RawFolder(
                    id = if (f.isNull("id")) null else f.optString("id").toLongOrNull(),
                    name = f.str("name"),
                    color = if (f.isNull("color")) null else f.optLong("color"),
                    guildIds = Parse.strings(f.optJSONArray("guild_ids")),
                )
            }
        }
        return Ready(me, meJson.str("email"), userList, guilds, dms, reads, mentions, settings, relationships, voice, folders, joinedIds, pendingIds)
    }

    private fun applyReady(r: Ready) {
        me = r.me
        meEmail = r.email
        users[r.me.id] = r.me
        r.users.forEach { users[it.id] = it }
        r.dms.forEach { c -> c.recipients.forEach { users[it.id] = it } }
        guilds.clear(); guilds.addAll(r.guilds)
        dms.clear(); dms.addAll(r.dms)
        readState.clear(); readState.putAll(r.readState)
        mentionCounts.clear(); mentionCounts.putAll(r.mentions)
        guildSettings.clear(); r.settings.forEach { guildSettings[it.guildId ?: "@me"] = it }
        relationships.clear(); relationships.addAll(r.relationships)
        r.voice.forEach { (k, v) -> voiceStates[k] = v }
        // Calls from before this connection: ask again below for the ones that matter.
        calls.reset()
        dmVoiceKeys(null).forEach { voiceStates.remove(it) }
        joinedThreads.clear(); r.joinedThreads.forEach { joinedThreads[it] = true }
        rulesPending.clear(); r.rulesPending.forEach { rulesPending[it] = true }
        presence[r.me.id] = prefs.status
        if (prefs.customStatusEnd in 1..System.currentTimeMillis()) { prefs.setCustomStatus(""); prefs.setCustomStatusEnd(0L) }
        if (prefs.customStatus.isNotBlank()) customStatus[r.me.id] = prefs.customStatus
        scheduleStatusClear()
        for (g in r.guilds) {
            for (c in g.channels) c.lastMessageId?.let { bumpLast(c.id, it) }
            for (t in g.threads) t.lastMessageId?.let { bumpLast(t.id, it) }
        }
        for (c in r.dms) c.lastMessageId?.let { bumpLast(c.id, it) }
        // Keep following Discord's folders until you change them in Librecord.
        val raw = r.folders
        if (raw != null && (prefs.foldersFromDiscord || prefs.serverOrder.isEmpty())) {
            prefs.setServerOrder(raw.flatMap { it.guildIds })
            prefs.setFolders(
                raw.filter { it.id != null && (it.guildIds.size > 1 || !it.name.isNullOrBlank()) }.map {
                    Folder(it.id.toString(), it.name ?: "", it.guildIds, it.color?.toInt())
                },
                fromDiscord = true,
            )
        }
        saveAccount()
        ready = true
        io.github.idea90.cordial.CrashLog.mark("signed in, ${guilds.size} servers, ${dms.size} DMs")
        openChannelId?.let { if (messageLists[it]?.isNotEmpty() == true && hasNewer[it] != true) refreshLatest(it) }
        listOfNotNull(openChannelId, voice.status?.channelId).distinct().forEach { checkCall(it) }
    }

    private fun saveAccount() {
        val u = me ?: return
        val t = token ?: return
        val acc = SavedAccount(u.id, u.displayName, Cdn.avatar(u, 64), t)
        val i = accounts.indexOfFirst { it.id == u.id }
        if (i >= 0) accounts[i] = acc else accounts.add(acc)
        tokens.accounts = accounts.toList()
    }

    private fun putGuild(g: Guild) {
        val i = guilds.indexOfFirst { it.id == g.id }
        if (i >= 0) {
            val old = guilds[i]
            guilds[i] = g.copy(myRoles = g.myRoles ?: old.myRoles, threads = g.threads.ifEmpty { old.threads })
        } else {
            guilds.add(g)
        }
        for (c in g.channels) c.lastMessageId?.let { bumpLast(c.id, it) }
        for (t in g.threads) t.lastMessageId?.let { bumpLast(t.id, it) }
    }

    private fun putChannel(c: Channel) {
        if (c.isThread) { putThread(c); return }
        if (c.isDm) {
            val i = dms.indexOfFirst { it.id == c.id }
            if (i >= 0) dms[i] = c else dms.add(c)
            return
        }
        val gid = c.guildId ?: return
        updateGuild(gid) { g -> g.copy(channels = g.channels.filter { it.id != c.id } + c) }
    }

    private fun putThread(c: Channel) {
        val gid = c.guildId ?: return
        updateGuild(gid) { g -> g.copy(threads = g.threads.filter { it.id != c.id } + c) }
        if (extraChannels.containsKey(c.id)) extraChannels[c.id] = c
        c.lastMessageId?.let { bumpLast(c.id, it) }
    }

    private fun onMessageCreate(m: Message) {
        remember(m)
        bumpLast(m.channelId, m.id)
        val mine = m.author.id == me?.id
        if (mine) {
            readState[m.channelId] = m.id
            mentionCounts.remove(m.channelId)
        }
        typing[m.channelId]?.let { list -> typing[m.channelId] = list.filter { it.userId != m.author.id } }
        upsert(m)
        runCatching { onPluginMessage?.invoke(m) }
        val ch = channel(m.channelId)
        val onScreen = visible && m.channelId == openChannelId
        if (onScreen) markRead(m.channelId)
        if (!mine && ch != null) {
            val mentioned = ch.isDm || isMentioned(m, ch)
            if (mentioned && !onScreen && !relationships.any { it.type == 2 && it.id == m.author.id }) {
                mentionCounts[m.channelId] = (mentionCounts[m.channelId] ?: 0) + 1
            }
            val level = notifyLevel(ch)
            val notify = !onScreen && prefs.notifications && when (level) {
                0 -> true
                1 -> mentioned || hasKeyword(m.content)
                else -> false
            }
            if (notify && !relationships.any { it.type == 2 && it.id == m.author.id }) onNotify?.invoke(m, ch)
        }
        // A DM we don't know yet: look it up so it shows in the list.
        // Asked once per channel: a lookup that fails, or a channel whose server isn't loaded, used to
        // be asked for again on every message, which could run into Discord's rate limit.
        if (ch == null) {
            // One lookup per channel at a time: messages that come in meanwhile wait for it. A failed
            // lookup isn't tried again for a minute. Before, every message started its own lookup,
            // which could run into Discord's rate limit.
            channelLookups[m.channelId]?.let { it.add(m); return }
            val r = rest ?: return
            val waiting = arrayListOf(m)
            channelLookups[m.channelId] = waiting
            scope.launch {
                runCatching { r.channel(m.channelId) }.onSuccess { o ->
                    val c = Parse.channel(o, null, users)
                    putChannel(c)
                    // A channel whose server isn't loaded isn't kept by putChannel; keep it here.
                    if (channel(c.id) == null) extraChannels[c.id] = c
                    channelLookups.remove(m.channelId)
                    if (c.isDm) for (w in waiting) {
                        if (w.author.id == me?.id) continue
                        mentionCounts[c.id] = (mentionCounts[c.id] ?: 0) + 1
                        if (prefs.notifications && notifyLevel(c) == 0) onNotify?.invoke(w, c)
                    }
                }.onFailure {
                    waiting.clear()
                    delay(60_000)
                    channelLookups.remove(m.channelId)
                }
            }
        }
    }

    private fun changeReaction(
        cid: String, mid: String, uid: String, name: String, eid: String?, animated: Boolean, add: Boolean,
        burst: Boolean = false, colors: List<Int> = emptyList(),
    ) {
        val list = messageLists[cid] ?: return
        val i = list.indexOfFirst { it.id == mid }
        if (i < 0) return
        val msg = list[i]
        val mine = uid == me?.id
        val key = if (eid != null) "$name:$eid" else name
        val existing = msg.reactions.firstOrNull { it.apiKey == key }
        val b = if (burst) 1 else 0
        val updated = if (add) {
            if (existing == null) msg.reactions + Reaction(
                name, eid, animated, 1, mine && !burst, burstCount = b, meBurst = mine && burst, burstColors = colors,
            )
            else msg.reactions.map {
                if (it.apiKey != key) it
                else it.copy(
                    count = it.count + 1, burstCount = it.burstCount + b,
                    me = it.me || (mine && !burst), meBurst = it.meBurst || (mine && burst),
                    burstColors = it.burstColors.ifEmpty { colors },
                )
            }
        } else {
            msg.reactions.mapNotNull {
                if (it.apiKey != key) it
                else if (it.count <= 1) null
                else it.copy(
                    count = it.count - 1, burstCount = (it.burstCount - b).coerceAtLeast(0),
                    me = if (mine && !burst) false else it.me, meBurst = if (mine && burst) false else it.meBurst,
                )
            }
        }
        list[i] = msg.copy(reactions = updated)
    }
}
