package io.github.idea90.cordial.data

import android.content.Context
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

data class Typer(val userId: String, val name: String, val until: Long)

/**
 * Everything the app knows about the signed-in account, kept as Compose state so the
 * screens update by themselves. All changes happen on the main thread.
 */
class DiscordClient(context: Context, val userAgent: String) {
    private val tokens = TokenStore(context.applicationContext)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var token by mutableStateOf(tokens.token)
        private set
    var me by mutableStateOf<User?>(null)
        private set
    var state by mutableStateOf(Gateway.State.OFFLINE)
        private set
    /** True once the first READY arrived, so lists are filled in. */
    var ready by mutableStateOf(false)
        private set
    /** A short message for the user, shown once and then cleared by the UI. */
    var notice by mutableStateOf<String?>(null)

    val guilds = mutableStateListOf<Guild>()
    val dms = mutableStateListOf<Channel>()
    val readState = mutableStateMapOf<String, String>()
    val lastMessage = mutableStateMapOf<String, String>()
    val typing = mutableStateMapOf<String, List<Typer>>()
    val hasMore = mutableStateMapOf<String, Boolean>()
    val loading = mutableStateMapOf<String, Boolean>()

    private val messageLists = HashMap<String, SnapshotStateList<Message>>()
    private val users = HashMap<String, User>()

    /** The channel on screen right now, set by the chat screen. */
    var openChannelId: String? = null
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
    private var lastTypingSent = 0L
    private var ackJob: Job? = null

    init {
        if (token != null) start()
    }

    // ---- Sign in and out ----

    fun signIn(newToken: String) {
        tokens.token = newToken
        token = newToken
        start()
    }

    fun signOut() {
        val r = rest
        gateway?.close()
        gateway = null
        rest = null
        tokens.token = null
        token = null
        clear()
        if (r != null) scope.launch { runCatching { r.logout() } }
    }

    private fun clear() {
        me = null
        ready = false
        guilds.clear(); dms.clear(); readState.clear(); lastMessage.clear()
        typing.clear(); hasMore.clear(); loading.clear()
        messageLists.clear(); users.clear()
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
        ).also { it.connect() }
    }

    // ---- Lookups for the screens ----

    fun messagesOf(channelId: String): SnapshotStateList<Message> =
        messageLists.getOrPut(channelId) { mutableStateListOf() }

    fun guild(id: String?): Guild? = guilds.firstOrNull { it.id == id }

    fun channel(id: String): Channel? =
        dms.firstOrNull { it.id == id } ?: guilds.firstNotNullOfOrNull { g -> g.channels.firstOrNull { it.id == id } }

    fun user(id: String): User? = users[id]

    fun roleName(id: String): String? =
        guilds.firstNotNullOfOrNull { g -> g.roles.firstOrNull { it.id == id }?.name }

    fun visibleChannels(g: Guild): List<Channel> {
        val myId = me?.id ?: return g.channels
        return g.channels.filter { it.type == ChannelType.CATEGORY || Permissions.canView(g, it, myId) }
    }

    fun canSend(channel: Channel): Boolean {
        if (channel.isDm) return true
        val g = guild(channel.guildId) ?: return true
        val myId = me?.id ?: return true
        return Permissions.canSend(g, channel, myId)
    }

    fun isUnread(c: Channel): Boolean {
        val last = lastMessage[c.id] ?: c.lastMessageId ?: return false
        val read = readState[c.id] ?: return false
        return idCompare(last, read) > 0
    }

    fun guildUnread(g: Guild): Boolean =
        visibleChannels(g).any { it.isChattable && it.type != ChannelType.VOICE && isUnread(it) }

    fun dmsUnread(): Boolean = dms.any { isUnread(it) }

    /** DMs with the newest conversation first. */
    fun sortedDms(): List<Channel> =
        dms.sortedWith { a, b -> idCompare(lastMessage[b.id] ?: b.lastMessageId ?: b.id, lastMessage[a.id] ?: a.lastMessageId ?: a.id) }

    // ---- Messages ----

    fun loadMessages(channelId: String) {
        val r = rest ?: return
        if (loading[channelId] == true) return
        val list = messagesOf(channelId)
        if (list.any { !it.pending }) {
            // Already loaded; fetch what came while we were away.
            refreshLatest(channelId)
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
                    // Too much was missed to stitch together: start over from the newest page.
                    list.clear(); list.addAll(got.reversed()); hasMore[channelId] = true
                } else {
                    val insertAt = list.indexOfFirst { it.pending }.let { if (it < 0) list.size else it }
                    list.addAll(insertAt, fresh)
                }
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
                list.addAll(0, got.reversed())
                hasMore[channelId] = got.size >= 50
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't load older messages")
            } finally {
                loading[channelId] = false
            }
        }
    }

    fun send(channelId: String, text: String, replyTo: Message?, uploads: List<Upload>) {
        val r = rest ?: return
        val author = me ?: return
        val nonce = newNonce()
        val list = messagesOf(channelId)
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
            attachments = uploads.mapIndexed { i, u ->
                Attachment("$nonce-$i", u.name, "", null, u.bytes.size.toLong(), u.mime, null, null)
            },
        )
        list.add(temp)
        scope.launch {
            try {
                val sent = r.send(channelId, text, nonce, replyTo?.id, uploads)
                upsert(sent)
                readState[channelId] = sent.id
                bumpLast(channelId, sent.id)
            } catch (e: Exception) {
                val i = list.indexOfFirst { it.nonce == nonce && it.pending }
                if (i >= 0) list[i] = list[i].copy(pending = false, failed = true)
                notice = errorText(e, "Message not sent")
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

    fun toggleReaction(message: Message, emojiKey: String) {
        val r = rest ?: return
        val mine = message.reactions.firstOrNull { it.apiKey == emojiKey }?.me == true
        scope.launch {
            try {
                if (mine) r.removeReaction(message.channelId, message.id, emojiKey)
                else r.addReaction(message.channelId, message.id, emojiKey)
            } catch (e: Exception) {
                notice = errorText(e, "Couldn't change the reaction")
            }
        }
    }

    /** Lets others see you typing. Sent at most every 8 seconds. */
    fun startedTyping(channelId: String) {
        val r = rest ?: return
        val now = System.currentTimeMillis()
        if (now - lastTypingSent < 8000) return
        lastTypingSent = now
        scope.launch { runCatching { r.typing(channelId) } }
    }

    fun markRead(channelId: String) {
        if (!visible || openChannelId != channelId) return
        val last = lastMessage[channelId] ?: messagesOf(channelId).lastOrNull { !it.pending && !it.failed }?.id ?: return
        if (idCompare(last, readState[channelId]) <= 0) return
        readState[channelId] = last
        val r = rest ?: return
        ackJob?.cancel()
        ackJob = scope.launch {
            delay(800)
            runCatching { r.ack(channelId, last) }
        }
    }

    private fun bumpLast(channelId: String, id: String) {
        if (idCompare(id, lastMessage[channelId]) > 0) lastMessage[channelId] = id
    }

    private fun remember(m: Message) {
        users[m.author.id] = m.author
        m.mentions.forEach { users[it.id] = it }
        m.referenced?.let { users[it.author.id] = it.author }
    }

    private fun upsert(m: Message) {
        remember(m)
        val list = messageLists[m.channelId] ?: return
        val i = list.indexOfFirst { it.id == m.id || (m.nonce != null && it.nonce == m.nonce && (it.pending || it.failed)) }
        if (i >= 0) {
            val old = list[i]
            list[i] = m.copy(referenced = m.referenced ?: old.referenced)
        } else if (list.isNotEmpty() || hasMore.containsKey(m.channelId)) {
            val insertAt = list.indexOfFirst { it.pending || it.failed }.let { if (it < 0) list.size else it }
            list.add(insertAt, m)
        }
    }

    private fun errorText(e: Exception, what: String): String = when (e) {
        is HttpException -> when (e.code) {
            403 -> "$what: you don't have permission."
            401 -> "$what: your sign-in stopped working."
            else -> "$what: ${e.discordMessage ?: "error ${e.code}"}"
        }
        else -> "$what. Check your connection."
    }

    // ---- Live events (called on the network thread) ----

    private fun handle(type: String, d: JSONObject) {
        when (type) {
            "READY" -> {
                val parsed = parseReady(d)
                scope.launch { applyReady(parsed) }
            }
            "GUILD_CREATE" -> {
                val myId = me?.id
                val roles = d.optJSONArray("members").mapObjects { m ->
                    if (m.optJSONObject("user")?.optString("id") == myId || m.optString("user_id") == myId) m else null
                }.firstOrNull()?.let { rolesOf(it) }
                val g = Parse.guild(d, roles)
                scope.launch { putGuild(g) }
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
                        )
                    }
                }
            }
            "GUILD_DELETE" -> {
                val id = d.optString("id")
                if (!d.optBoolean("unavailable")) scope.launch { guilds.removeAll { it.id == id } }
            }
            "GUILD_MEMBER_UPDATE" -> {
                val myId = me?.id
                if (d.optJSONObject("user")?.optString("id") == myId) {
                    val gid = d.optString("guild_id")
                    val roles = rolesOf(d)
                    scope.launch {
                        val i = guilds.indexOfFirst { it.id == gid }
                        if (i >= 0) guilds[i] = guilds[i].copy(myRoles = roles)
                    }
                }
            }
            "GUILD_ROLE_CREATE", "GUILD_ROLE_UPDATE" -> {
                val gid = d.optString("guild_id")
                val role = d.optJSONObject("role")?.let { Parse.role(it) } ?: return
                scope.launch {
                    val i = guilds.indexOfFirst { it.id == gid }
                    if (i >= 0) guilds[i] = guilds[i].copy(roles = guilds[i].roles.filter { it.id != role.id } + role)
                }
            }
            "GUILD_ROLE_DELETE" -> {
                val gid = d.optString("guild_id")
                val rid = d.optString("role_id")
                scope.launch {
                    val i = guilds.indexOfFirst { it.id == gid }
                    if (i >= 0) guilds[i] = guilds[i].copy(roles = guilds[i].roles.filter { it.id != rid })
                }
            }
            "CHANNEL_CREATE", "CHANNEL_UPDATE" -> {
                val c = Parse.channel(d, null, users)
                scope.launch { putChannel(c) }
            }
            "CHANNEL_DELETE" -> {
                val id = d.optString("id")
                val gid = d.str("guild_id")
                scope.launch {
                    if (gid == null) dms.removeAll { it.id == id }
                    else {
                        val i = guilds.indexOfFirst { it.id == gid }
                        if (i >= 0) guilds[i] = guilds[i].copy(channels = guilds[i].channels.filter { it.id != id })
                    }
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
                scope.launch {
                    val list = messageLists[cid] ?: return@launch
                    val i = list.indexOfFirst { it.id == id }
                    if (i < 0) return@launch
                    val old = list[i]
                    list[i] = full?.copy(
                        referenced = full.referenced ?: old.referenced,
                        reactions = if (d.has("reactions")) full.reactions else old.reactions,
                    ) ?: old.copy(embeds = embeds ?: old.embeds)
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
                scope.launch { changeReaction(cid, mid, uid, name, eid, animated, add) }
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
                scope.launch { if (idCompare(mid, readState[cid]) > 0) readState[cid] = mid }
            }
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
        }
    }

    private fun rolesOf(member: JSONObject): List<String> {
        val a = member.optJSONArray("roles") ?: return emptyList()
        return (0 until a.length()).map { a.optString(it) }
    }

    private class Ready(
        val me: User,
        val users: List<User>,
        val guilds: List<Guild>,
        val dms: List<Channel>,
        val readState: Map<String, String>,
    )

    private fun parseReady(d: JSONObject): Ready {
        val me = Parse.user(d.optJSONObject("user") ?: JSONObject())
        val userList = d.optJSONArray("users").mapObjects { Parse.user(it) }
        val userMap = HashMap<String, User>().apply { userList.forEach { put(it.id, it) }; put(me.id, me) }
        val merged = d.optJSONArray("merged_members")
        val guildArray = d.optJSONArray("guilds") ?: JSONArray()
        val guilds = ArrayList<Guild>()
        for (i in 0 until guildArray.length()) {
            val g = guildArray.optJSONObject(i) ?: continue
            if (g.optBoolean("unavailable") && !g.has("channels")) continue
            val mine = merged?.optJSONArray(i).mapObjects { m ->
                if (m.optString("user_id") == me.id || m.optJSONObject("user")?.optString("id") == me.id) m else null
            }.firstOrNull() ?: g.optJSONArray("members").mapObjects { m ->
                if (m.optJSONObject("user")?.optString("id") == me.id || m.optString("user_id") == me.id) m else null
            }.firstOrNull()
            guilds.add(Parse.guild(g, mine?.let { rolesOf(it) }))
        }
        val dms = d.optJSONArray("private_channels").mapObjects { Parse.channel(it, null, userMap) }
        val reads = HashMap<String, String>()
        val rs = d.opt("read_state")
        val entries: JSONArray? = when (rs) {
            is JSONArray -> rs
            is JSONObject -> rs.optJSONArray("entries")
            else -> null
        }
        entries.mapObjects { e ->
            // read_state_type 0 (or missing) is a channel; other types are not messages.
            if (e.optInt("read_state_type", 0) != 0) return@mapObjects null
            val id = e.optString("id")
            val last = e.str("last_message_id")
            if (id.isNotBlank() && last != null) reads[id] = last
            null
        }
        return Ready(me, userList, guilds, dms, reads)
    }

    private fun applyReady(r: Ready) {
        me = r.me
        users[r.me.id] = r.me
        r.users.forEach { users[it.id] = it }
        r.dms.forEach { c -> c.recipients.forEach { users[it.id] = it } }
        guilds.clear(); guilds.addAll(r.guilds)
        dms.clear(); dms.addAll(r.dms)
        readState.clear(); readState.putAll(r.readState)
        for (g in r.guilds) for (c in g.channels) c.lastMessageId?.let { bumpLast(c.id, it) }
        for (c in r.dms) c.lastMessageId?.let { bumpLast(c.id, it) }
        ready = true
        // Catch up on the open channel after a fresh connection.
        openChannelId?.let { if (messageLists[it]?.isNotEmpty() == true) refreshLatest(it) }
    }

    private fun putGuild(g: Guild) {
        val i = guilds.indexOfFirst { it.id == g.id }
        if (i >= 0) {
            val old = guilds[i]
            guilds[i] = g.copy(myRoles = g.myRoles ?: old.myRoles)
        } else {
            guilds.add(g)
        }
        for (c in g.channels) c.lastMessageId?.let { bumpLast(c.id, it) }
    }

    private fun putChannel(c: Channel) {
        if (c.isDm) {
            val i = dms.indexOfFirst { it.id == c.id }
            if (i >= 0) dms[i] = c else dms.add(c)
            return
        }
        val gid = c.guildId ?: return
        val i = guilds.indexOfFirst { it.id == gid }
        if (i < 0) return
        val g = guilds[i]
        guilds[i] = g.copy(channels = g.channels.filter { it.id != c.id } + c)
    }

    private fun onMessageCreate(m: Message) {
        remember(m)
        bumpLast(m.channelId, m.id)
        if (m.author.id == me?.id) readState[m.channelId] = m.id
        typing[m.channelId]?.let { list -> typing[m.channelId] = list.filter { it.userId != m.author.id } }
        upsert(m)
        if (m.channelId == openChannelId) markRead(m.channelId)
        // A DM we don't know yet: look it up so it shows in the list.
        if (channel(m.channelId) == null) {
            val r = rest ?: return
            scope.launch {
                runCatching { r.channel(m.channelId) }.onSuccess { o ->
                    putChannel(Parse.channel(o, null, users))
                }
            }
        }
    }

    private fun changeReaction(cid: String, mid: String, uid: String, name: String, eid: String?, animated: Boolean, add: Boolean) {
        val list = messageLists[cid] ?: return
        val i = list.indexOfFirst { it.id == mid }
        if (i < 0) return
        val msg = list[i]
        val mine = uid == me?.id
        val key = if (eid != null) "$name:$eid" else name
        val existing = msg.reactions.firstOrNull { it.apiKey == key }
        val updated = if (add) {
            if (existing == null) msg.reactions + Reaction(name, eid, animated, 1, mine)
            else msg.reactions.map { if (it.apiKey == key) it.copy(count = it.count + 1, me = it.me || mine) else it }
        } else {
            msg.reactions.mapNotNull {
                if (it.apiKey != key) it
                else if (it.count <= 1) null
                else it.copy(count = it.count - 1, me = if (mine) false else it.me)
            }
        }
        list[i] = msg.copy(reactions = updated)
    }
}
