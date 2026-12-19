package io.github.idea90.cordial.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/*
 * Plugins: small JSON files that change how Librecord looks and behaves, without changing the app.
 *
 * A plugin is only data. It can bring themes, change the look (font, shapes, layout), set quick
 * reactions, add text shortcuts for what you type, and switch a few tweaks. The format is described
 * in PLUGINS.md in the repository.
 *
 * Safety rules, because a plugin may come from a stranger:
 * - It is parsed as JSON into fixed fields. Nothing in it is ever run, loaded as a class, opened as a
 *   web page or used as an address, and no field can name a file, a URL or a permission.
 * - The plugin code here never touches the sign-in token, the network or your messages; it only gets
 *   the text you are about to send, to swap shortcuts.
 * - Every value is checked and limited: ids, sizes, counts, number ranges and fixed word lists.
 * - Shortcuts must look like :name:, so normal words can't be swapped behind your back, and what
 *   they turn into can't hold links, invites, @everyone, @here or mentions.
 * - Themes must keep text readable, so a theme can't lock you out of the app by hiding its text.
 * - The file lives in Librecord's private storage, and you see what a plugin does before it's added.
 */

/** A full color theme. Colors are 0xAARRGGBB. Only [background] and [primary] are needed; the rest is worked out. */
data class ThemeSpec(
    val id: String,
    val name: String,
    val dark: Boolean,
    val background: Int,
    val primary: Int,
    val card: Int? = null,
    val text: Int? = null,
    val subtext: Int? = null,
    val secondary: Int? = null,
    val tertiary: Int? = null,
    val outline: Int? = null,
    val link: Int? = null,
    val mention: Int? = null,
    /** Optional style that comes with the theme. */
    val font: String? = null,
    val roundness: Float? = null,
    val avatarShape: String? = null,
    val serverShape: String? = null,
    /** Which plugin brought it, or null for Librecord's own themes. */
    val pluginId: String? = null,
)

/** Look settings a plugin changes. Null means "leave as it is". */
data class LookOverride(
    val font: String? = null,
    val roundness: Float? = null,
    val avatarShape: String? = null,
    val avatarSize: Int? = null,
    val serverShape: String? = null,
    val messageStyle: String? = null,
    val spacing: Float? = null,
    val uiSize: String? = null,
) {
    val isEmpty: Boolean
        get() = font == null && roundness == null && avatarShape == null && avatarSize == null &&
            serverShape == null && messageStyle == null && spacing == null && uiSize == null

    /** The settings it changes, in words, for the Plugins screen. */
    fun describe(): List<String> = buildList {
        font?.let { add("font") }
        roundness?.let { add("roundness") }
        avatarShape?.let { add("avatar shape") }
        avatarSize?.let { add("avatar size") }
        serverShape?.let { add("server icons") }
        messageStyle?.let { add("message layout") }
        spacing?.let { add("message spacing") }
        uiSize?.let { add("app size") }
    }

    /** This one's settings, with [other]'s on top where it sets them. */
    fun plus(other: LookOverride) = LookOverride(
        font = other.font ?: font,
        roundness = other.roundness ?: roundness,
        avatarShape = other.avatarShape ?: avatarShape,
        avatarSize = other.avatarSize ?: avatarSize,
        serverShape = other.serverShape ?: serverShape,
        messageStyle = other.messageStyle ?: messageStyle,
        spacing = other.spacing ?: spacing,
        uiSize = other.uiSize ?: uiSize,
    )
}

/** Small switches a plugin can turn on. */
data class Tweaks(
    val hideTyping: Boolean = false,
    val plainNames: Boolean = false,
) {
    val isEmpty: Boolean get() = !hideTyping && !plainNames
    fun plus(o: Tweaks) = Tweaks(hideTyping || o.hideTyping, plainNames || o.plainNames)
    fun describe(): List<String> = buildList {
        if (hideTyping) add("hides who's typing")
        if (plainNames) add("names without role colors")
    }
}

data class Plugin(
    val id: String,
    val name: String,
    val author: String = "",
    val version: String = "",
    val description: String = "",
    val themes: List<ThemeSpec> = emptyList(),
    val look: LookOverride = LookOverride(),
    val reactions: List<String> = emptyList(),
    /** What you type on the left is sent as the right, e.g. ":shrug:" to "¯\_(ツ)_/¯". */
    val replacements: List<Pair<String, String>> = emptyList(),
    val tweaks: Tweaks = Tweaks(),
    /** JavaScript that runs in Librecord's sandbox, or null for a settings-only plugin. */
    val script: String? = null,
    /** What the script may do beyond buttons, pages and its own storage. See [PluginPermission]. */
    val permissions: Set<String> = emptySet(),
    /** Websites the script may reach, by host name. Empty means no internet at all. */
    val network: List<String> = emptyList(),
    /** Shipped with Librecord, so it can't be deleted. */
    val builtIn: Boolean = false,
) {
    val hasScript: Boolean get() = !script.isNullOrBlank()

    /** One line on what it brings, for the list. */
    fun summary(): String = buildList {
        if (themes.isNotEmpty()) add(if (themes.size == 1) "1 theme" else "${themes.size} themes")
        if (!look.isEmpty) add("look: " + look.describe().joinToString(", "))
        if (reactions.isNotEmpty()) add("quick reactions")
        if (replacements.isNotEmpty()) add(if (replacements.size == 1) "1 text shortcut" else "${replacements.size} text shortcuts")
        addAll(tweaks.describe())
        if (hasScript) add("runs a script")
    }.joinToString(" · ").ifEmpty { "Changes nothing yet" }
}

class PluginException(message: String) : Exception(message)

/** What a script plugin can ask for. Everything else (the sign-in token above all) is never reachable. */
object PluginPermission {
    const val READ_MESSAGES = "messages.read"
    const val READ_STATE = "read_state"
    const val SEND_MESSAGES = "messages.send"
    const val COMPOSER = "composer"

    /** Each permission in plain words, for the warning before a plugin is added. */
    val described: Map<String, String> = linkedMapOf(
        READ_MESSAGES to "Read your servers, channels, DMs and the messages Librecord has loaded",
        READ_STATE to "Mark chats as read",
        SEND_MESSAGES to "Send messages as you (at most 5 a minute)",
        COMPOSER to "Change the text you send before it goes",
    )
    val all: Set<String> get() = described.keys
}

/** Reading and writing the plugin format. Pure Kotlin and org.json, so it can be tested off the phone. */
object PluginFormat {
    const val VERSION = 1
    const val MAX_BYTES = 256 * 1024
    private const val MAX_SCRIPT = 200 * 1024
    private val HOST = Regex("(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}")
    /** Discord's own sites: no plugin may reach them directly, whatever it asks for. */
    private val DISCORD_HOST = Regex("(^|\\.)(discord(app)?\\.(com|net|gg|io|me|co|media|new|gift|store|tools|dev)|discordcdn\\.com|dis\\.gd|discord-activities\\.com)$")
    /** Something shaped like a Discord sign-in token. */
    private val TOKEN_SHAPE = Regex("(mfa\\.[A-Za-z0-9_-]{20,})|([A-Za-z0-9_-]{23,28}\\.[A-Za-z0-9_-]{6,7}\\.[A-Za-z0-9_-]{27,})")

    /** True when [text] holds something that looks like a Discord sign-in token. */
    fun looksLikeToken(text: String): Boolean = TOKEN_SHAPE.containsMatchIn(text)

    /** [text] with anything shaped like a token blanked out. */
    fun redactTokens(text: String): String = TOKEN_SHAPE.replace(text, "[hidden]")

    /** True when a plugin may reach [host]: it's on its list (or under it) and isn't Discord's. */
    fun hostAllowed(host: String, allowed: List<String>): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (DISCORD_HOST.containsMatchIn(h)) return false
        return allowed.any { a -> h == a || h.endsWith(".$a") }
    }

    /**
     * A plugin can also be a .js file that starts with its settings in a comment:
     *   /* @librecord { "librecord": 1, "id": "...", "name": "...", "permissions": [...] } */
     * followed by the script.
     */
    private fun splitScriptFile(text: String): Pair<String, String>? {
        val t = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (!t.startsWith("/*")) return null
        val end = t.indexOf("*/")
        if (end < 0) return null
        val head = t.substring(2, end).trim()
        if (!head.startsWith("@librecord")) return null
        return head.removePrefix("@librecord").trim() to t.substring(end + 2)
    }
    private const val MAX_THEMES = 20
    private const val MAX_REPLACEMENTS = 100
    private val ID = Regex("[a-z0-9][a-z0-9._-]{0,63}")
    private val SHORTCUT = Regex(":[A-Za-z0-9_+-]{1,30}:")
    /** What a shortcut can't turn into: links, invites, mass pings, mentions and masked links. */
    private val UNSAFE_OUTPUT = Regex(
        "(?i)(https?:|www\\.|discord(app)?\\.(gg|com|io|me|link)|dsc\\.gg|@everyone|@here|<@|<#|<a?:|\\]\\(|[a-z0-9-]+\\.[a-z]{2,}/)"
    )
    private val FONTS = setOf("default", "rounded", "condensed", "serif", "mono")
    private val AVATARS = setOf("circle", "rounded", "square")
    private val SERVERS = setOf("morph", "circle", "rounded", "square")
    private val STYLES = setOf("cozy", "compact", "bubbles")
    private val SIZES = setOf("compact", "default", "comfortable")

    /** Reads a plugin, or throws [PluginException] with a reason a person can act on. */
    fun parse(text: String, builtIn: Boolean = false): Plugin {
        if (text.length > MAX_BYTES) throw PluginException("This file is too big to be a plugin (the limit is 256 KB).")
        val split = splitScriptFile(text)
        val o = try {
            JSONObject((split?.first ?: text).trim())
        } catch (e: Exception) {
            throw PluginException("This isn't a Librecord plugin: its settings aren't valid JSON.")
        }
        val format = o.optInt("librecord", -1)
        if (format < 0) throw PluginException("This isn't a Librecord plugin: it has no \"librecord\" version number.")
        if (format > VERSION) throw PluginException("This plugin needs a newer Librecord.")
        val id = o.optString("id").trim().lowercase()
        if (!ID.matches(id)) throw PluginException("The plugin's \"id\" must be letters, numbers, dots or dashes.")
        val name = o.optString("name").trim().take(60)
        if (name.isEmpty()) throw PluginException("The plugin needs a \"name\".")

        val themes = o.optJSONArray("themes")?.let { a ->
            if (a.length() > MAX_THEMES) throw PluginException("A plugin can bring up to $MAX_THEMES themes.")
            (0 until a.length()).map { i -> parseTheme(a.optJSONObject(i) ?: throw PluginException("Theme ${i + 1} isn't an object."), id, i) }
        } ?: emptyList()

        val look = o.optJSONObject("look")?.let { l ->
            LookOverride(
                font = l.choice("font", FONTS),
                roundness = l.number("roundness", 0f, 2f),
                avatarShape = l.choice("avatarShape", AVATARS),
                avatarSize = l.number("avatarSize", 28f, 52f)?.toInt(),
                serverShape = l.choice("serverShape", SERVERS),
                messageStyle = l.choice("messageStyle", STYLES),
                spacing = l.number("spacing", 0.3f, 2f),
                uiSize = l.choice("uiSize", SIZES),
            )
        } ?: LookOverride()

        val reactions = o.optJSONArray("reactions")?.let { a ->
            (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() && it.length <= 16 }.distinct().take(8)
        } ?: emptyList()

        val replacements = o.optJSONObject("replacements")?.let { r ->
            if (r.length() > MAX_REPLACEMENTS) throw PluginException("A plugin can have up to $MAX_REPLACEMENTS text shortcuts.")
            r.keys().asSequence().map { k ->
                val from = k.trim()
                val to = r.optString(k)
                if (!SHORTCUT.matches(from)) {
                    throw PluginException("The shortcut \"$from\" must look like :name: (letters, numbers, _ + or -).")
                }
                if (to.isEmpty() || to.length > 200 || to.any { it == '\n' || it == '\r' || (it.isISOControl()) }) {
                    throw PluginException("The shortcut $from must turn into one line of up to 200 characters.")
                }
                if (UNSAFE_OUTPUT.containsMatchIn(to)) {
                    throw PluginException("The shortcut $from turns into a link, an invite or a mention. For your safety, shortcuts can't do that.")
                }
                from to to
            }.sortedWith(compareByDescending<Pair<String, String>> { it.first.length }.thenBy { it.first }).toList()
        } ?: emptyList()

        val tweaks = o.optJSONObject("tweaks")?.let { t ->
            Tweaks(hideTyping = t.optBoolean("hideTyping"), plainNames = t.optBoolean("plainNames"))
        } ?: Tweaks()

        val script = (split?.second ?: o.optString("script").takeIf { o.has("script") })?.takeIf { it.isNotBlank() }
        if (script != null && script.length > MAX_SCRIPT) throw PluginException("The script is too long (the limit is 200 KB).")
        val permissions = o.optJSONArray("permissions")?.let { a ->
            (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }.toSet()
        } ?: emptySet()
        permissions.firstOrNull { it !in PluginPermission.all }?.let {
            throw PluginException("This plugin asks for \"$it\", which Librecord doesn't have. It may need a newer Librecord.")
        }
        val network = o.optJSONArray("network")?.let { a ->
            if (a.length() > 10) throw PluginException("A plugin can reach up to 10 websites.")
            (0 until a.length()).map { a.optString(it).trim().lowercase().removePrefix("https://").trimEnd('/') }.filter { it.isNotEmpty() }.distinct()
        } ?: emptyList()
        for (h in network) {
            if (!HOST.matches(h)) throw PluginException("\"$h\" isn't a website name. List names like api.example.com.")
            if (DISCORD_HOST.containsMatchIn(h)) throw PluginException("Plugins can't reach Discord's own sites directly. Librecord does that for them.")
        }
        if (script == null && (permissions.isNotEmpty() || network.isNotEmpty())) {
            throw PluginException("This plugin asks for permissions but has no script.")
        }

        return Plugin(
            id = id,
            name = name,
            author = o.optString("author").trim().take(60),
            version = o.optString("version").trim().take(20),
            description = o.optString("description").trim().take(400),
            themes = themes,
            look = look,
            reactions = reactions,
            replacements = replacements,
            tweaks = tweaks,
            script = script,
            permissions = permissions,
            network = network,
            builtIn = builtIn,
        )
    }

    private fun parseTheme(t: JSONObject, pluginId: String, index: Int): ThemeSpec {
        val name = t.optString("name").trim().take(40).ifEmpty { "Theme ${index + 1}" }
        val rawId = t.optString("id").trim().lowercase().ifEmpty { name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }
        val local = rawId.takeIf { ID.matches(it) } ?: "theme-${index + 1}"
        fun color(key: String, required: Boolean = false): Int? {
            val v = t.optString(key).trim()
            if (v.isEmpty()) {
                if (required) throw PluginException("Theme \"$name\" needs a \"$key\" color.")
                return null
            }
            return parseColor(v) ?: throw PluginException("Theme \"$name\": \"$v\" isn't a color. Use a form like #1E90FF.")
        }
        // Backgrounds are always opaque, and dark or light follows the background itself.
        val bg = color("background", true)!! or 0xFF000000.toInt()
        val dark = luminance(bg) < 0.4
        val primary = color("primary", true)!! or 0xFF000000.toInt()
        if (contrast(primary, bg) < 1.8) throw PluginException("Theme \"$name\": the primary color is too close to the background to see.")
        // Text that would be hard to read is dropped, and a readable color is used in its place.
        val text = color("text")?.let { it or 0xFF000000.toInt() }?.takeIf { contrast(it, bg) >= 4.5 }
        val subtext = color("subtext")?.let { it or 0xFF000000.toInt() }?.takeIf { contrast(it, bg) >= 3.0 }
        val card = color("card")?.let { it or 0xFF000000.toInt() }
            ?.takeIf { text == null || contrast(text, it) >= 4.0 }
        return ThemeSpec(
            id = "$pluginId/$local",
            name = name,
            dark = dark,
            background = bg,
            primary = primary,
            card = card,
            text = text,
            subtext = subtext,
            secondary = color("secondary"),
            tertiary = color("tertiary"),
            outline = color("outline"),
            link = color("link"),
            mention = color("mention"),
            font = t.choice("font", FONTS),
            roundness = t.number("roundness", 0f, 2f),
            avatarShape = t.choice("avatarShape", AVATARS),
            serverShape = t.choice("serverShape", SERVERS),
            pluginId = pluginId,
        )
    }

    /** "#RGB", "#RRGGBB" or "#AARRGGBB" (the # is optional). Gives an opaque color for the first two. */
    fun parseColor(s: String): Int? {
        val h = s.trim().removePrefix("#")
        if (!h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return when (h.length) {
            3 -> (0xFF000000.toInt()) or h.map { "$it$it" }.joinToString("").toInt(16)
            6 -> (0xFF000000.toInt()) or h.toInt(16)
            8 -> h.toLong(16).toInt()
            else -> null
        }
    }

    fun colorHex(c: Int): String = "#%06X".format(c and 0xFFFFFF)

    /** How far apart two colors are for reading, 1 (same) to 21 (black on white). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** Rough brightness, 0 (black) to 1 (white). */
    fun luminance(c: Int): Double {
        fun ch(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    private fun JSONObject.choice(key: String, allowed: Set<String>): String? =
        optString(key).trim().lowercase().takeIf { it in allowed }

    private fun JSONObject.number(key: String, min: Float, max: Float): Float? =
        if (has(key)) optDouble(key, Double.NaN).takeIf { !it.isNaN() }?.toFloat()?.coerceIn(min, max) else null

    /** Writes a plugin back out as JSON, for sharing. */
    fun toJson(p: Plugin): String {
        val o = JSONObject()
            .put("librecord", VERSION)
            .put("id", p.id)
            .put("name", p.name)
        if (p.author.isNotEmpty()) o.put("author", p.author)
        if (p.version.isNotEmpty()) o.put("version", p.version)
        if (p.description.isNotEmpty()) o.put("description", p.description)
        if (p.themes.isNotEmpty()) {
            val a = JSONArray()
            for (t in p.themes) {
                val j = JSONObject()
                    .put("id", t.id.substringAfter('/'))
                    .put("name", t.name)
                    .put("dark", t.dark)
                    .put("background", colorHex(t.background))
                    .put("primary", colorHex(t.primary))
                t.card?.let { j.put("card", colorHex(it)) }
                t.text?.let { j.put("text", colorHex(it)) }
                t.subtext?.let { j.put("subtext", colorHex(it)) }
                t.secondary?.let { j.put("secondary", colorHex(it)) }
                t.tertiary?.let { j.put("tertiary", colorHex(it)) }
                t.outline?.let { j.put("outline", colorHex(it)) }
                t.link?.let { j.put("link", colorHex(it)) }
                t.mention?.let { j.put("mention", colorHex(it)) }
                t.font?.let { j.put("font", it) }
                t.roundness?.let { j.put("roundness", it.toDouble()) }
                t.avatarShape?.let { j.put("avatarShape", it) }
                t.serverShape?.let { j.put("serverShape", it) }
                a.put(j)
            }
            o.put("themes", a)
        }
        if (!p.look.isEmpty) {
            val l = JSONObject()
            p.look.font?.let { l.put("font", it) }
            p.look.roundness?.let { l.put("roundness", it.toDouble()) }
            p.look.avatarShape?.let { l.put("avatarShape", it) }
            p.look.avatarSize?.let { l.put("avatarSize", it) }
            p.look.serverShape?.let { l.put("serverShape", it) }
            p.look.messageStyle?.let { l.put("messageStyle", it) }
            p.look.spacing?.let { l.put("spacing", it.toDouble()) }
            p.look.uiSize?.let { l.put("uiSize", it) }
            o.put("look", l)
        }
        if (p.reactions.isNotEmpty()) o.put("reactions", JSONArray(p.reactions))
        if (p.replacements.isNotEmpty()) {
            val r = JSONObject()
            for ((k, v) in p.replacements) r.put(k, v)
            o.put("replacements", r)
        }
        if (!p.tweaks.isEmpty) {
            o.put("tweaks", JSONObject().put("hideTyping", p.tweaks.hideTyping).put("plainNames", p.tweaks.plainNames))
        }
        if (p.permissions.isNotEmpty()) o.put("permissions", JSONArray(p.permissions.sorted()))
        if (p.network.isNotEmpty()) o.put("network", JSONArray(p.network))
        if (p.hasScript) o.put("script", p.script)
        return o.toString(2)
    }

    /** Swaps each shortcut in [text] for what it stands for. Code spans and code blocks are left alone. */
    fun applyReplacements(text: String, replacements: List<Pair<String, String>>): String {
        if (replacements.isEmpty() || text.isEmpty()) return text
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            // Skip `code` and ```code blocks``` untouched.
            if (text[i] == '`') {
                val fence = if (text.startsWith("```", i)) "```" else "`"
                val end = text.indexOf(fence, i + fence.length)
                if (end >= 0) {
                    out.append(text, i, end + fence.length)
                    i = end + fence.length
                    continue
                }
            }
            val hit = replacements.firstOrNull { (from, _) -> text.startsWith(from, i) }
            if (hit != null) {
                out.append(hit.second)
                i += hit.first.length
            } else {
                out.append(text[i])
                i++
            }
        }
        return out.toString()
    }
}

/** Key-value text a plugin keeps for itself, up to 64 KB, separate from every other plugin and from Librecord's data. */
class PluginData(context: Context, id: String) {
    private val sp = context.applicationContext.getSharedPreferences("plugin_data_" + id.replace('/', '_'), Context.MODE_PRIVATE)

    fun get(key: String): String? = sp.getString(key.take(100), null)

    fun keys(): List<String> = sp.all.keys.sorted()

    /** Saves a value, or removes it with null. False when it would go over the limit. */
    @Synchronized fun set(key: String, value: String?): Boolean {
        val k = key.take(100)
        if (value == null) { sp.edit().remove(k).apply(); return true }
        val used = sp.all.entries.filter { it.key != k }.sumOf { it.key.length + (it.value?.toString()?.length ?: 0) }
        if (used + k.length + value.length > 64 * 1024) return false
        sp.edit().putString(k, value).apply()
        return true
    }

    fun clear() { sp.edit().clear().apply() }
}

/** The plugins on this phone, which are turned on, and what they add up to. Kept as Compose state. */
class PluginStore(context: Context) {
    private val app = context.applicationContext
    private val sp = app.getSharedPreferences("cordial_plugins", Context.MODE_PRIVATE)
    private val dir = java.io.File(app.filesDir, "plugins")

    var all by mutableStateOf(BuiltInPlugins.all + readInstalled())
        private set
    var enabled by mutableStateOf(readEnabled())
        private set

    /** Turned-on plugins, in list order. Later ones win where two change the same thing. */
    val active: List<Plugin> get() = all.filter { it.id in enabled }

    fun isOn(id: String) = id in enabled

    fun setOn(id: String, on: Boolean) {
        enabled = if (on) enabled + id else enabled - id
        sp.edit().putString("enabled", JSONArray(enabled.toList()).toString()).apply()
    }

    /** Themes from turned-on plugins. */
    val themes: List<ThemeSpec> get() = active.flatMap { it.themes }
    val look: LookOverride get() = active.fold(LookOverride()) { acc, p -> acc.plus(p.look) }
    val tweaks: Tweaks get() = active.fold(Tweaks()) { acc, p -> acc.plus(p.tweaks) }
    /** Quick reactions from the last turned-on plugin that sets them, or null. */
    val reactions: List<String>? get() = active.lastOrNull { it.reactions.isNotEmpty() }?.reactions
    val replacements: List<Pair<String, String>>
        get() = active.flatMap { it.replacements }.distinctBy { it.first }.sortedByDescending { it.first.length }

    /** Reads and installs a plugin, replacing one with the same id. Throws [PluginException]. Returns it. */
    fun install(text: String): Plugin {
        val p = PluginFormat.parse(text)
        if (BuiltInPlugins.all.any { it.id == p.id }) throw PluginException("That id belongs to a plugin that comes with Librecord. Give yours another \"id\".")
        dir.mkdirs()
        java.io.File(dir, "${p.id}.json").writeText(text)
        all = BuiltInPlugins.all + readInstalled()
        setOn(p.id, true)
        return p
    }

    /** A script plugin's own small storage. */
    fun dataFor(id: String) = PluginData(app, id)

    fun delete(id: String) {
        if (BuiltInPlugins.all.any { it.id == id }) return
        java.io.File(dir, "$id.json").delete()
        dataFor(id).clear()
        setOn(id, false)
        all = BuiltInPlugins.all + readInstalled()
    }

    private fun readInstalled(): List<Plugin> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .sortedBy { it.lastModified() }
            .mapNotNull { f -> runCatching { PluginFormat.parse(f.readText()) }.getOrNull() }

    private fun readEnabled(): Set<String> = runCatching {
        val a = JSONArray(sp.getString("enabled", "[]"))
        (0 until a.length()).map { a.getString(it) }.toSet()
    }.getOrDefault(emptySet())
}
