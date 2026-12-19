package io.github.idea90.cordial.plugins

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.Plugin
import io.github.idea90.cordial.data.PluginFormat
import io.github.idea90.cordial.data.PluginPermission
import org.mozilla.javascript.Function
import org.mozilla.javascript.RhinoException
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Where a plugin's button shows. */
object Slots {
    const val HOME = "home"
    const val CHAT = "chat"
    const val MESSAGE = "message"
    val all = setOf(HOME, CHAT, MESSAGE)
}

/** A button a plugin added. */
data class PluginButton(val pluginId: String, val id: String, val slot: String, val label: String, val icon: String?)

/** One part of a plugin's page. Callbacks are kept by the plugin, by [action] number. */
sealed class El {
    data class Text(val text: String, val style: String) : El()
    data class Button(val label: String, val style: String, val action: Int) : El()
    data class Switch(val label: String, val checked: Boolean, val action: Int) : El()
    data class Input(val key: String, val label: String, val value: String, val multiline: Boolean, val action: Int) : El()
    data class Group(val kind: String, val children: List<El>) : El()
    object Divider : El()
    object Spacer : El()
}

data class PluginPage(
    val pluginId: String, val id: String, val title: String, val body: List<El>, val error: String? = null,
    /** Changes each time the page is drawn, so typed text follows what the script now says. */
    val version: Long = System.nanoTime(),
)

/**
 * Runs the turned-on script plugins. Each one gets its own thread and its own sandboxed scope, and
 * reaches Librecord only through the `lc` object made here, which checks its permissions.
 */
object Scripts {
    private const val TAG = "LibrecordPlugins"
    private val main = Handler(Looper.getMainLooper())
    private val hosts = HashMap<String, Host>()
    private var client: DiscordClient? = null

    /** Buttons from running plugins, for the screens to show. */
    val buttons = mutableStateListOf<PluginButton>()
    /** Pages plugins have drawn, by "pluginId/pageId". */
    val pages = mutableStateMapOf<String, PluginPage>()
    /** Problems and log lines, by plugin, newest last. */
    val logs = mutableStateMapOf<String, List<String>>()
    /** Opens a channel; set by the main screen. */
    var openChannel: ((String) -> Unit)? = null
    /** Opens a plugin page; set by the main screen. */
    var openPage: ((String) -> Unit)? = null
    /** Null when the engine works on this phone, or why it doesn't. */
    val engineProblem = mutableStateOf<String?>(null)

    /** Starts plugins that were turned on, and stops ones that were turned off or changed. */
    fun sync(c: DiscordClient) {
        client = c
        c.onPluginMessage = ::dispatchMessage
        val want = c.prefs.plugins.active.filter { it.hasScript }.associateBy { it.id }
        for (id in hosts.keys.toList()) {
            val h = hosts[id]!!
            if (want[id] != h.plugin) { h.stop(); hosts.remove(id) }
        }
        for ((id, p) in want) if (id !in hosts) hosts[id] = Host(c, p).also { it.start() }
    }

    fun click(b: PluginButton, channelId: String?, message: Message?, guildId: String?) {
        hosts[b.pluginId]?.click(b.id, channelId, message, guildId)
    }

    /** Runs a page's callback. Typing doesn't redraw the page, so the cursor stays put. */
    fun pageAction(pluginId: String, pageId: String, action: Int, value: Any?, redraw: Boolean = true) {
        hosts[pluginId]?.pageAction(pageId, action, value, redraw)
    }

    fun renderPage(key: String) {
        val (pid, page) = key.split('/', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        hosts[pid]?.render(page)
    }

    /** Lets plugins with the composer permission change text you're about to send. Waits a moment at most. */
    fun transformOutgoing(text: String, channelId: String): String {
        var t = text
        for (h in hosts.values.toList()) t = h.transform(t, channelId)
        return t
    }

    private fun dispatchMessage(m: Message) {
        for (h in hosts.values.toList()) h.onMessage(m)
    }

    internal fun log(pluginId: String, line: String) {
        Log.i(TAG, "[$pluginId] $line")
        main.post {
            val now = java.time.LocalTime.now().withNano(0)
            logs[pluginId] = ((logs[pluginId] ?: emptyList()) + "$now  $line").takeLast(60)
        }
    }

    internal fun post(block: () -> Unit) = main.post(block)

    /** Checks the engine once per app version, and says so in the system log (the build checks look for it). */
    fun selfTestOnce(context: Context) {
        val sp = context.getSharedPreferences("cordial_plugins", Context.MODE_PRIVATE)
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0L)
        if (sp.getLong("engine_checked", -1L) == version) {
            val stored = sp.getString("engine_problem", null)
            main.post { engineProblem.value = stored }
            return
        }
        val problem = Sandbox.selfTest()
        main.post { engineProblem.value = problem }
        if (problem == null) Log.i(TAG, "engine ok (version $version)") else Log.e(TAG, "engine failed: $problem")
        sp.edit().putLong("engine_checked", version).putString("engine_problem", problem).apply()
    }

    // ------------------------------------------------------------------ One running plugin

    private class Host(val c: DiscordClient, val plugin: Plugin) {
        private val id = plugin.id
        private val thread = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, java.util.concurrent.LinkedBlockingQueue(200)) { r ->
            Thread(r, "plugin-$id").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 }
        }.apply { rejectedExecutionHandler = ThreadPoolExecutor.DiscardPolicy() }
        private val timers = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "plugin-$id-timer").apply { isDaemon = true } }
        @Volatile private var stopped = false
        private var scope: Scriptable? = null
        private val clickHandlers = ConcurrentHashMap<String, Function>()
        private val events = ConcurrentHashMap<String, MutableList<Function>>()
        private val pageRenders = ConcurrentHashMap<String, Pair<String, Function>>()
        private val pageActions = ConcurrentHashMap<String, Map<Int, Function>>()
        private val storage = c.prefs.plugins.dataFor(id)
        val limiter = RateLimiter()
        private var failures = 0

        fun start() {
            Scripts.log(id, "starting")
            exec(3_000) { cx ->
                val s = Sandbox.newScope(cx)
                scope = s
                ScriptableObject.putProperty(s, "lc", Api(this).build(cx, s))
                cx.evaluateString(s, plugin.script!!, "${plugin.id}.js", 1, null)
            }
        }

        fun stop() {
            stopped = true
            thread.shutdownNow()
            timers.shutdownNow()
            main.post {
                buttons.removeAll { it.pluginId == id }
                pages.keys.filter { it.startsWith("$id/") }.forEach { pages.remove(it) }
            }
            Scripts.log(id, "stopped")
        }

        fun has(p: String) = p in plugin.permissions

        /** Runs script work on this plugin's thread, with a time limit, catching its mistakes. */
        fun exec(ms: Long = 1_000, block: (org.mozilla.javascript.Context) -> Unit) {
            if (stopped) return
            thread.execute {
                if (stopped) return@execute
                try {
                    Sandbox.run(ms) { cx -> block(cx) }
                } catch (e: PluginStopped) {
                    fail("stopped: it ${e.message}")
                } catch (e: RhinoException) {
                    fail("error: ${e.details()} (line ${e.lineNumber()})")
                } catch (e: StackOverflowError) {
                    fail("stopped: it went too deep")
                } catch (e: OutOfMemoryError) {
                    fail("stopped: it used too much memory")
                } catch (e: Exception) {
                    fail("error: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }

        private fun fail(what: String) {
            Scripts.log(id, what)
            failures++
            if (failures >= 20) {
                Scripts.log(id, "turned off after too many problems")
                main.post { c.prefs.plugins.setOn(id, false); client?.let { sync(it) } }
            }
        }

        fun call(cx: org.mozilla.javascript.Context, f: Function, vararg args: Any?): Any? {
            val s = scope ?: return null
            return Sandbox.fromJs(f.call(cx, s, s, args.map { Sandbox.toJs(cx, s, it) }.toTypedArray()))
        }

        /** Text typed into a plugin's page goes to the plugin, unless it looks like a token. */
        fun safeInput(v: Any?): Any? {
            val t = v as? String ?: return v
            if (c.containsSecret(t) || PluginFormat.looksLikeToken(t)) {
                post { c.notice = "Librecord kept that from the plugin: never paste your sign-in token into a plugin." }
                return ""
            }
            return t
        }

        fun click(buttonId: String, channelId: String?, message: Message?, guildId: String?) {
            val f = clickHandlers[buttonId] ?: return
            exec { cx ->
                val ctx = mutableMapOf<String, Any?>("channelId" to channelId, "guildId" to guildId)
                if (message != null) ctx["message"] = if (has(PluginPermission.READ_MESSAGES)) messageData(message) else mapOf("id" to message.id)
                call(cx, f, ctx)
            }
        }

        fun onMessage(m: Message) {
            if (!has(PluginPermission.READ_MESSAGES)) return
            val list = events["message"] ?: return
            if (list.isEmpty()) return
            exec(500) { cx -> for (f in list.toList()) call(cx, f, messageData(m)) }
        }

        fun transform(text: String, channelId: String): String {
            if (!has(PluginPermission.COMPOSER)) return text
            // A message holding a token is never shown to plugins.
            if (c.containsSecret(text) || PluginFormat.looksLikeToken(text)) return text
            val list = events["send"]?.toList() ?: return text
            if (list.isEmpty() || stopped) return text
            val future = java.util.concurrent.FutureTask {
                var t = text
                runCatching {
                    Sandbox.run(250) { cx ->
                        for (f in list) {
                            val r = call(cx, f, t, channelId)
                            if (r is String) t = r.take(4000)
                        }
                    }
                }.onFailure { Scripts.log(id, "couldn't change the message: ${it.message}") }
                t
            }
            return try {
                thread.execute(future)
                future.get(300, TimeUnit.MILLISECONDS)
            } catch (e: Exception) {
                text
            }
        }

        fun render(pageId: String) {
            val (title, f) = pageRenders[pageId] ?: return
            exec { cx ->
                val actions = HashMap<Int, Function>()
                val body = runCatching { toElements(call(cx, f), actions, 0, IntArray(1)) }
                pageActions[pageId] = actions
                val page = body.fold(
                    { PluginPage(id, pageId, title, it) },
                    { PluginPage(id, pageId, title, emptyList(), "This page couldn't be drawn: ${it.message}") },
                )
                main.post { pages["$id/$pageId"] = page }
            }
        }

        fun pageAction(pageId: String, action: Int, value: Any?, redraw: Boolean) {
            val f = pageActions[pageId]?.get(action) ?: return
            val v = safeInput(value)
            exec { cx -> call(cx, f, v) }
            if (redraw) render(pageId)
        }

        /** A page's description from the script, turned into elements Librecord draws itself. */
        private fun toElements(v: Any?, actions: HashMap<Int, Function>, depth: Int, count: IntArray): List<El> {
            if (depth > 8) return emptyList()
            val list = when (v) {
                is List<*> -> v
                is Map<*, *> -> listOf(v)
                is String -> listOf(mapOf("type" to "text", "text" to v))
                else -> emptyList()
            }
            val out = ArrayList<El>()
            for (item in list) {
                if (++count[0] > 400) break
                val m = item as? Map<*, *> ?: continue
                fun str(k: String) = (m[k] as? String ?: (m[k] as? Double)?.let { n -> if (n % 1.0 == 0.0) n.toLong().toString() else n.toString() } ?: "").take(2000)
                fun action(k: String): Int = (m[k] as? Function)?.let { f -> val n = actions.size + 1; actions[n] = f; n } ?: 0
                out += when (str("type")) {
                    "text" -> El.Text(str("text"), str("style").ifEmpty { "body" })
                    "button" -> El.Button(str("label").take(60), str("style").ifEmpty { "tonal" }, action("onClick"))
                    "switch" -> El.Switch(str("label").take(100), m["checked"] == true, action("onChange"))
                    "input" -> El.Input(str("key").ifEmpty { "input${count[0]}" }, str("label").take(60), str("value"), m["multiline"] == true, action("onChange"))
                    "row", "column", "card" -> El.Group(str("type"), toElements(m["children"], actions, depth + 1, count))
                    "divider" -> El.Divider
                    "spacer" -> El.Spacer
                    else -> continue
                }
            }
            return out
        }

        fun messageData(m: Message): Map<String, Any?> = mapOf(
            "id" to m.id,
            "channelId" to m.channelId,
            "guildId" to m.guildId,
            "content" to PluginFormat.redactTokens(m.content),
            "timestamp" to m.timestamp,
            "author" to mapOf("id" to m.author.id, "name" to m.author.displayName, "username" to m.author.username, "bot" to m.author.bot),
            "mine" to (m.author.id == c.me?.id),
            // Whether it pings you, worked out by Librecord the same way as its mention badges.
            "pingsMe" to (m.author.id != c.me?.id && c.isMentioned(m, c.channel(m.channelId))),
            "mentionsYou" to (c.me?.id?.let { me -> m.mentions.any { it.id == me } } == true),
            "mentionsEveryone" to m.mentionEveryone,
            "attachments" to m.attachments.size,
        )

        // ------------------------------------------------------------------ The lc API

        private class Api(val h: Host) {
            fun build(cx: org.mozilla.javascript.Context, s: Scriptable): Scriptable {
                val lc = cx.newObject(s)
                fun fn(name: String, body: (List<Any?>) -> Any?) =
                    ScriptableObject.putProperty(lc, name, Sandbox.Fn(s, name) { a, _ -> body(a) })
                fun need(p: String, what: String) {
                    if (!h.has(p)) throw org.mozilla.javascript.EvaluatorException("$what needs the \"$p\" permission in the plugin's settings.")
                }
                val c = h.c
                val id = h.id

                ScriptableObject.putProperty(lc, "version", 1.0)
                ScriptableObject.putProperty(lc, "pluginId", id)
                ScriptableObject.putProperty(lc, "permissions", Sandbox.toJs(cx, s, h.plugin.permissions.toList()))

                fn("log") { a -> Scripts.log(id, a.joinToString(" ") { it.show() }.take(500)); null }
                fn("toast") { a ->
                    // Always says which plugin it's from, so a plugin can't pass itself off as Librecord.
                    val t = h.plugin.name + ": " + a.firstOrNull().show().take(200)
                    if (h.limiter.allow("toast", 10, 60_000)) post { c.notice = t }
                    null
                }
                fn("me") { _ -> c.me?.let { mapOf("id" to it.id, "name" to it.displayName, "username" to it.username) } }

                // Buttons and pages: always allowed, drawn by Librecord.
                fn("addButton") { a ->
                    val o = a.firstOrNull() as? Map<*, *> ?: throw org.mozilla.javascript.EvaluatorException("addButton needs { id, slot, label, onClick }.")
                    val bid = (o["id"] as? String)?.take(40) ?: "b${h.clickHandlers.size + 1}"
                    val slot = (o["slot"] as? String)?.takeIf { it in Slots.all } ?: Slots.HOME
                    val label = (o["label"] as? String)?.take(30)?.ifBlank { null } ?: throw org.mozilla.javascript.EvaluatorException("addButton needs a label.")
                    val f = o["onClick"] as? Function ?: throw org.mozilla.javascript.EvaluatorException("addButton needs an onClick function.")
                    if (h.clickHandlers.size >= 12 && !h.clickHandlers.containsKey(bid)) throw org.mozilla.javascript.EvaluatorException("A plugin can add up to 12 buttons.")
                    h.clickHandlers[bid] = f
                    val b = PluginButton(id, bid, slot, label, o["icon"] as? String)
                    post { buttons.removeAll { it.pluginId == id && it.id == bid }; buttons.add(b) }
                    null
                }
                fn("removeButton") { a ->
                    val bid = a.firstOrNull() as? String
                    h.clickHandlers.remove(bid)
                    post { buttons.removeAll { it.pluginId == id && it.id == bid } }
                    null
                }
                fn("addPage") { a ->
                    val o = a.firstOrNull() as? Map<*, *> ?: throw org.mozilla.javascript.EvaluatorException("addPage needs { id, title, render }.")
                    val pid = (o["id"] as? String)?.take(40) ?: "main"
                    val title = (o["title"] as? String)?.take(40) ?: h.plugin.name
                    val f = o["render"] as? Function ?: throw org.mozilla.javascript.EvaluatorException("addPage needs a render function.")
                    if (h.pageRenders.size >= 5 && !h.pageRenders.containsKey(pid)) throw org.mozilla.javascript.EvaluatorException("A plugin can have up to 5 pages.")
                    h.pageRenders[pid] = title to f
                    null
                }
                fn("openPage") { a ->
                    val pid = a.firstOrNull() as? String ?: "main"
                    if (!h.limiter.allow("open", 5, 60_000)) throw org.mozilla.javascript.EvaluatorException("A plugin can open pages 5 times a minute.")
                    if (h.pageRenders.containsKey(pid)) { h.render(pid); post { openPage?.invoke("$id/$pid") } }
                    null
                }
                fn("refresh") { a ->
                    val pid = a.firstOrNull() as? String
                    if (pid != null) h.render(pid) else h.pageRenders.keys.forEach { h.render(it) }
                    null
                }
                fn("on") { a ->
                    val event = a.getOrNull(0) as? String ?: throw org.mozilla.javascript.EvaluatorException("on needs an event name.")
                    val f = a.getOrNull(1) as? Function ?: throw org.mozilla.javascript.EvaluatorException("on needs a function.")
                    when (event) {
                        "message" -> need(PluginPermission.READ_MESSAGES, "The message event")
                        "send" -> need(PluginPermission.COMPOSER, "The send event")
                        else -> throw org.mozilla.javascript.EvaluatorException("There's no \"$event\" event. Use message or send.")
                    }
                    val list = h.events.getOrPut(event) { java.util.concurrent.CopyOnWriteArrayList() }
                    if (list.size < 5) list += f
                    null
                }
                fn("setTimeout") { a ->
                    val f = a.getOrNull(0) as? Function ?: throw org.mozilla.javascript.EvaluatorException("setTimeout needs a function.")
                    val ms = ((a.getOrNull(1) as? Double) ?: 0.0).toLong().coerceIn(10, 24 * 3600_000L)
                    if (!h.limiter.allow("timer", 30, 60_000)) throw org.mozilla.javascript.EvaluatorException("Too many timers. Wait a little.")
                    runCatching { h.timers.schedule(Runnable { h.exec { cx -> h.call(cx, f) } }, ms, TimeUnit.MILLISECONDS) }
                    null
                }
                fn("openChannel") { a ->
                    if (!h.limiter.allow("open", 5, 60_000)) throw org.mozilla.javascript.EvaluatorException("A plugin can open chats 5 times a minute.")
                    (a.firstOrNull() as? String)?.let { ch -> post { openChannel?.invoke(ch) } }
                    null
                }

                // This plugin's own small storage, kept on the phone.
                val storage = cx.newObject(s)
                ScriptableObject.putProperty(storage, "get", Sandbox.Fn(s, "get") { a, _ -> (a.firstOrNull() as? String)?.let { h.storage.get(it) } })
                ScriptableObject.putProperty(storage, "set", Sandbox.Fn(s, "set") { a, _ ->
                    val k = a.getOrNull(0) as? String
                    val v = a.getOrNull(1)
                    if (v != null && (c.containsSecret(v.show()) || PluginFormat.looksLikeToken(v.show()))) {
                        throw org.mozilla.javascript.EvaluatorException("That can't be saved: it looks like a sign-in token.")
                    }
                    if (k != null && !h.storage.set(k, if (v == null) null else v.show())) {
                        throw org.mozilla.javascript.EvaluatorException("Storage is full (64 KB per plugin).")
                    }
                    null
                })
                ScriptableObject.putProperty(storage, "keys", Sandbox.Fn(s, "keys") { _, _ -> h.storage.keys() })
                ScriptableObject.putProperty(lc, "storage", storage)

                // Reading: needs messages.read.
                fn("guilds") { _ ->
                    need(PluginPermission.READ_MESSAGES, "guilds()")
                    c.guilds.toList().map { g -> mapOf("id" to g.id, "name" to g.name, "unread" to c.guildUnread(g), "mentions" to c.guildMentions(g)) }
                }
                fn("channels") { a ->
                    need(PluginPermission.READ_MESSAGES, "channels()")
                    val g = c.guild(a.firstOrNull() as? String) ?: return@fn emptyList<Any>()
                    val vis = c.visibleChannels(g)
                    val ids = vis.map { it.id }.toSet()
                    (vis + g.threads.filter { it.parentId in ids }).map { ch -> channelData(ch) }
                }
                fn("dms") { _ ->
                    need(PluginPermission.READ_MESSAGES, "dms()")
                    c.sortedDms().take(200).map { ch -> channelData(ch) }
                }
                fn("unread") { _ ->
                    need(PluginPermission.READ_MESSAGES, "unread()")
                    (c.guilds.toList().flatMap { c.visibleChannels(it) } + c.dms.toList())
                        .filter { c.isUnread(it) && !c.isChannelMuted(it) }.take(500).map { channelData(it) }
                }
                fn("messages") { a ->
                    need(PluginPermission.READ_MESSAGES, "messages()")
                    val ch = a.firstOrNull() as? String ?: return@fn emptyList<Any>()
                    c.messagesOf(ch).toList().takeLast(100).map { h.messageData(it) }
                }

                // Read state: needs read_state.
                fn("markRead") { a ->
                    need(PluginPermission.READ_STATE, "markRead()")
                    val ch = c.channel(a.firstOrNull() as? String ?: return@fn false) ?: return@fn false
                    if (!h.limiter.allow("ack", 30, 60_000)) throw org.mozilla.javascript.EvaluatorException("Too many read marks. Wait a minute.")
                    post { c.markAllRead(listOf(ch)) }
                    true
                }
                fn("markChannelsRead") { a ->
                    need(PluginPermission.READ_STATE, "markChannelsRead()")
                    val ids = (a.firstOrNull() as? List<*>)?.filterIsInstance<String>()?.distinct()?.take(1_000) ?: return@fn 0
                    if (!h.limiter.allow("ackAll", 3, 30_000)) throw org.mozilla.javascript.EvaluatorException("Wait a few seconds before marking lots of chats read again.")
                    val chans = ids.mapNotNull { c.channel(it) }
                    // One request per 100 chats, the way Discord's own "mark as read" does it.
                    post { c.markAllRead(chans) }
                    chans.size
                }
                fn("markAllRead") { a ->
                    need(PluginPermission.READ_STATE, "markAllRead()")
                    if (!h.limiter.allow("ackAll", 3, 30_000)) throw org.mozilla.javascript.EvaluatorException("Wait a few seconds before marking everything read again.")
                    val gid = a.firstOrNull() as? String
                    val chans = if (gid != null) c.guild(gid)?.let { it.channels + it.threads } ?: emptyList()
                    else c.guilds.toList().flatMap { it.channels + it.threads } + c.dms.toList()
                    val unread = chans.count { c.isUnread(it) }
                    post { c.markAllRead(chans) }
                    unread
                }

                // Sending: needs messages.send, and is slowed down so a plugin can't spam.
                fn("send") { a ->
                    need(PluginPermission.SEND_MESSAGES, "send()")
                    val ch = a.getOrNull(0) as? String ?: return@fn false
                    val text = (a.getOrNull(1) as? String)?.take(2000)?.ifBlank { null } ?: return@fn false
                    if (c.channel(ch) == null) return@fn false
                    if (c.containsSecret(text) || PluginFormat.looksLikeToken(text)) {
                        throw org.mozilla.javascript.EvaluatorException("That message was blocked: it holds a sign-in token.")
                    }
                    if (!h.limiter.allow("send", 5, 60_000)) throw org.mozilla.javascript.EvaluatorException("A plugin can send 5 messages a minute.")
                    post { c.send(ch, text, null, emptyList()) }
                    true
                }

                // The internet: only the websites the plugin listed, never Discord's, never with your token.
                fn("fetch") { a ->
                    val url = a.getOrNull(0) as? String ?: throw org.mozilla.javascript.EvaluatorException("fetch needs an address.")
                    val opts = a.getOrNull(1) as? Map<*, *> ?: emptyMap<String, Any?>()
                    Net.fetch(h, url, opts)
                }
                return lc
            }

            private fun channelData(ch: io.github.idea90.cordial.data.Channel): Map<String, Any?> = mapOf(
                "id" to ch.id, "guildId" to ch.guildId, "name" to ch.title, "type" to ch.type, "thread" to ch.isThread,
                "unread" to h.c.isUnread(ch), "mentions" to h.c.mentions(ch), "muted" to h.c.isChannelMuted(ch),
            )
        }
    }

    /** Counts calls in a window, so plugins can't hammer Discord or the phone. */
    private class RateLimiter {
        private val times = HashMap<String, ArrayDeque<Long>>()
        @Synchronized fun allow(key: String, max: Int, windowMs: Long): Boolean {
            val now = System.currentTimeMillis()
            val q = times.getOrPut(key) { ArrayDeque() }
            while (q.isNotEmpty() && now - q.first() > windowMs) q.removeFirst()
            if (q.size >= max) return false
            q.addLast(now)
            return true
        }
    }

    /** Web requests for plugins. No cookies, no Discord, no token, small answers only. */
    private object Net {
        private val http by lazy {
            okhttp3.OkHttpClient.Builder()
                .callTimeout(10, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .cookieJar(okhttp3.CookieJar.NO_COOKIES)
                // Only public internet addresses: no reaching the phone itself or your home network.
                .dns(object : okhttp3.Dns {
                    override fun lookup(hostname: String): List<java.net.InetAddress> = publicOnly(hostname)
                })
                .build()
        }

        private fun publicOnly(host: String): List<java.net.InetAddress> {
                    val all = okhttp3.Dns.SYSTEM.lookup(host)
                    val ok = all.filter { a ->
                        !(a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || a.isMulticastAddress ||
                            (a is java.net.Inet6Address && (a.address[0].toInt() and 0xFE) == 0xFC) ||
                            (a.address.size == 4 && (a.address[0].toInt() and 0xFF) == 100 && (a.address[1].toInt() and 0xC0) == 64))
                    }
                    if (ok.isEmpty()) throw java.net.UnknownHostException("$host isn't a public address")
                    return ok
        }
        private val blockedHeaders = setOf("authorization", "cookie", "proxy-authorization", "host", "x-super-properties", "x-discord-locale")

        fun fetch(h: Host, url: String, opts: Map<*, *>): Map<String, Any?> {
            val u = url.toHttpUrlOrNull() ?: throw org.mozilla.javascript.EvaluatorException("\"$url\" isn't a web address.")
            if (u.scheme != "https") throw org.mozilla.javascript.EvaluatorException("Plugins can only use https addresses.")
            if (h.plugin.network.isEmpty()) throw org.mozilla.javascript.EvaluatorException("This plugin didn't ask for internet access, so it has none.")
            if (!PluginFormat.hostAllowed(u.host, h.plugin.network)) {
                throw org.mozilla.javascript.EvaluatorException("${u.host} isn't one of the websites this plugin listed.")
            }
            if (!h.limiter.allow("fetch", 20, 60_000)) throw org.mozilla.javascript.EvaluatorException("A plugin can make 20 web requests a minute.")
            val method = (opts["method"] as? String)?.uppercase()?.takeIf { it in setOf("GET", "POST", "PUT", "DELETE") } ?: "GET"
            val body = (opts["body"] as? String)?.take(64 * 1024)
            if (h.c.containsSecret(url) || (body != null && h.c.containsSecret(body)) ||
                PluginFormat.looksLikeToken(url) || (body != null && PluginFormat.looksLikeToken(body))) {
                throw org.mozilla.javascript.EvaluatorException("That request was blocked: it holds your sign-in token.")
            }
            val rb = okhttp3.Request.Builder().url(u).header("User-Agent", "Librecord-plugin")
            (opts["headers"] as? Map<*, *>)?.entries?.take(20)?.forEach { (k, v) ->
                val name = k.toString()
                val value = v?.toString() ?: return@forEach
                if (name.lowercase() in blockedHeaders || h.c.containsSecret(value) || PluginFormat.looksLikeToken(value)) return@forEach
                runCatching { rb.header(name, value.take(2000)) }
            }
            val media = ((opts["headers"] as? Map<*, *>)?.get("Content-Type") as? String ?: "text/plain; charset=utf-8")
            rb.method(method, if (method == "GET") null else (body ?: "").toByteArray().toRequestBody(media.toMediaTypeOrNull()))
            return try {
                http.newCall(rb.build()).execute().use { r ->
                    val bytes = r.body?.byteStream()?.use { it.readUpTo(256 * 1024) } ?: ByteArray(0)
                    mapOf("status" to r.code, "ok" to r.isSuccessful, "text" to String(bytes, Charsets.UTF_8))
                }
            } catch (e: java.io.IOException) {
                mapOf("status" to 0, "ok" to false, "text" to "", "error" to (e.message ?: "network error"))
            }
        }
    }

    private fun Any?.show(): String = when (this) {
        null -> "null"
        is Double -> if (this % 1.0 == 0.0 && kotlin.math.abs(this) < 1e15) toLong().toString() else toString()
        is Function -> "[function]"
        is Map<*, *> -> entries.joinToString(", ", "{", "}") { "${it.key}: ${it.value.show()}" }
        is List<*> -> joinToString(", ", "[", "]") { it.show() }
        else -> toString()
    }
}


/** Reads up to [max] bytes. */
private fun java.io.InputStream.readUpTo(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < max) {
        val n = read(buf, 0, minOf(buf.size, max - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
