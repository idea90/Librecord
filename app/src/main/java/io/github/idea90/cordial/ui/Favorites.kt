package io.github.idea90.cordial.ui

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.text.BreakIterator

// Both live only on this phone, like Saved messages and Reminders.

/** How often each emoji is used, so the picker can put your favourites first. */
object EmojiUsage {
    private class Use(var count: Int, var last: Long)

    private var loaded = false
    private val uses = HashMap<String, Use>()
    private lateinit var sp: android.content.SharedPreferences

    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        sp = context.applicationContext.getSharedPreferences("picker", Context.MODE_PRIVATE)
        val raw = sp.getString("usage", null)
        if (raw != null) {
            runCatching {
                val o = JSONObject(raw)
                for (k in o.keys()) {
                    val a = o.getJSONArray(k)
                    uses[k] = Use(a.getInt(0), a.getLong(1))
                }
            }
        } else {
            // Start from the old "recent" list, newest first, so nothing is lost.
            val now = System.currentTimeMillis()
            sp.getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() }
                .forEachIndexed { i, e -> uses[e] = Use(1, now - i * 60_000L) }
        }
    }

    private fun save() {
        // Keep the 300 that matter most.
        if (uses.size > 300) {
            val keep = uses.entries.sortedByDescending { score(it.value) }.take(300).map { it.key }.toHashSet()
            uses.keys.retainAll(keep)
        }
        val o = JSONObject()
        for ((k, u) in uses) o.put(k, JSONArray().put(u.count).put(u.last))
        sp.edit().putString("usage", o.toString()).apply()
    }

    /** Recent use counts for more, so a new favourite rises above an old one. */
    private fun score(u: Use): Double {
        val days = (System.currentTimeMillis() - u.last) / 86_400_000.0
        val weight = when {
            days < 1 -> 1.0
            days < 7 -> 0.75
            days < 30 -> 0.5
            else -> 0.25
        }
        return u.count * weight + u.last / 1e15
    }

    /** Notes one use of [text]: the emoji itself, or <:name:id> for a server emoji. */
    fun record(context: Context, text: String) {
        load(context)
        val u = uses.getOrPut(text) { Use(0, 0) }
        u.count++
        u.last = System.currentTimeMillis()
        save()
    }

    private val customRegex = Regex("<a?:\\w+:\\d+>")
    private val known: Set<String> by lazy { EmojiIndex.all.flatMap { it.second }.mapTo(HashSet()) { it.text } }

    /** Notes every emoji in a message being sent. */
    fun recordMessage(context: Context, body: String) {
        if (body.isEmpty()) return
        load(context)
        val found = ArrayList<String>()
        customRegex.findAll(body).forEach { found.add(it.value) }
        val plain = customRegex.replace(body, " ")
        val it = BreakIterator.getCharacterInstance()
        it.setText(plain)
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            val g = plain.substring(start, end)
            if (g.length > 1 || g.codePointAt(0) > 0x2000) {
                if (g in known) found.add(g) else g.replace("️", "").takeIf { it in known }?.let { found.add(it) }
            }
            start = end
            end = it.next()
        }
        if (found.isEmpty()) return
        val now = System.currentTimeMillis()
        for (e in found) {
            val u = uses.getOrPut(e) { Use(0, 0) }
            u.count++
            u.last = now
        }
        save()
    }

    /** Emoji texts, most used first. */
    fun top(context: Context, n: Int): List<String> {
        load(context)
        return uses.entries.sortedByDescending { score(it.value) }.take(n).map { it.key }
    }

    /** Like [rank], without loading: 0 until the picker or a send has loaded the counts. */
    fun rankIfLoaded(text: String): Double = if (!loaded) 0.0 else uses[text]?.let { score(it) } ?: 0.0

    /** A ranking number for sorting suggestions: higher is used more. */
    fun rank(context: Context, text: String): Double {
        load(context)
        return uses[text]?.let { score(it) } ?: 0.0
    }
}

/** A GIF you starred, with the topics you put it in. */
data class SavedGif(val url: String, val preview: String, val ratio: Float, val topics: List<String>, val added: Long)

/** Starred GIFs and your topics for them. */
object SavedGifs {
    val gifs = mutableStateListOf<SavedGif>()
    val topics = mutableStateListOf<String>()
    private var loaded = false
    private lateinit var sp: android.content.SharedPreferences

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        sp = context.applicationContext.getSharedPreferences("gifs", Context.MODE_PRIVATE)
        runCatching {
            val a = JSONArray(sp.getString("saved", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val t = o.optJSONArray("topics")
                gifs.add(
                    SavedGif(
                        o.getString("url"), o.getString("preview"), o.optDouble("ratio", 1.0).toFloat(),
                        (0 until (t?.length() ?: 0)).map { t!!.getString(it) }, o.optLong("added"),
                    )
                )
            }
            val tp = JSONArray(sp.getString("topics", "[]"))
            for (i in 0 until tp.length()) topics.add(tp.getString(i))
        }
    }

    private fun save() {
        val a = JSONArray()
        for (g in gifs) {
            a.put(
                JSONObject().put("url", g.url).put("preview", g.preview).put("ratio", g.ratio.toDouble())
                    .put("topics", JSONArray(g.topics)).put("added", g.added)
            )
        }
        sp.edit().putString("saved", a.toString()).putString("topics", JSONArray(topics.toList()).toString()).apply()
    }

    fun isSaved(url: String) = gifs.any { it.url == url }
    fun get(url: String) = gifs.firstOrNull { it.url == url }

    /** Stars or unstars a GIF. Returns true if it's now saved. */
    fun toggle(url: String, preview: String, ratio: Float): Boolean {
        val i = gifs.indexOfFirst { it.url == url }
        val saved = if (i >= 0) { gifs.removeAt(i); false } else { gifs.add(0, SavedGif(url, preview, ratio, emptyList(), System.currentTimeMillis())); true }
        save()
        return saved
    }

    /** Saves a GIF (if it isn't yet) and puts it in exactly [inTopics]. */
    fun setTopics(url: String, preview: String, ratio: Float, inTopics: List<String>) {
        val i = gifs.indexOfFirst { it.url == url }
        if (i >= 0) gifs[i] = gifs[i].copy(topics = inTopics)
        else gifs.add(0, SavedGif(url, preview, ratio, inTopics, System.currentTimeMillis()))
        save()
    }

    fun remove(url: String) { gifs.removeAll { it.url == url }; save() }

    fun addTopic(name: String): String? {
        val n = name.trim().take(32)
        if (n.isEmpty()) return null
        if (topics.none { it.equals(n, ignoreCase = true) }) { topics.add(n); save() }
        return topics.first { it.equals(n, ignoreCase = true) }
    }

    fun renameTopic(old: String, new: String) {
        val n = new.trim().take(32)
        if (n.isEmpty() || n == old) return
        val i = topics.indexOf(old)
        if (i < 0) return
        if (topics.any { it.equals(n, ignoreCase = true) && it != old }) {
            // Renaming onto an existing topic merges the two.
            topics.removeAt(i)
            val target = topics.first { it.equals(n, ignoreCase = true) }
            for (j in gifs.indices) if (old in gifs[j].topics) gifs[j] = gifs[j].copy(topics = (gifs[j].topics - old + target).distinct())
        } else {
            topics[i] = n
            for (j in gifs.indices) if (old in gifs[j].topics) gifs[j] = gifs[j].copy(topics = gifs[j].topics.map { if (it == old) n else it })
        }
        save()
    }

    /** Deletes a topic. Its GIFs stay saved. */
    fun deleteTopic(name: String) {
        topics.remove(name)
        for (j in gifs.indices) if (name in gifs[j].topics) gifs[j] = gifs[j].copy(topics = gifs[j].topics - name)
        save()
    }
}
