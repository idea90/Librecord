package io.github.idea90.cordial.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Saves a chat's history to a text file you pick. */
object Exporter {
    /** A channel waiting for you to pick where its file goes. */
    var pending by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
        private set

    private const val MAX = 20_000

    fun fileName(c: DiscordClient, channelId: String): String {
        val ch = c.channel(channelId)
        val name = (if (ch?.isDm == true) ch.title else ch?.name ?: "chat").replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "chat" }
        return "$name.txt"
    }

    fun start(context: Context, c: DiscordClient, channelId: String, uri: Uri) {
        if (running) return
        running = true
        c.notice = "Exporting the chat. This can take a minute."
        c.scope.launch {
            try {
                val all = ArrayList<Message>()
                var before: String? = null
                while (all.size < MAX) {
                    val page = c.api { it.messages(channelId, before, 100) }
                    if (page.isEmpty()) break
                    all.addAll(page)
                    before = page.minWithOrNull { a, b -> io.github.idea90.cordial.data.idCompare(a.id, b.id) }?.id
                    if (page.size < 100) break
                }
                all.sortWith { a, b -> io.github.idea90.cordial.data.idCompare(a.id, b.id) }
                val ch = c.channel(channelId)
                val gid = ch?.guildId
                val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                val zone = ZoneId.systemDefault()
                val text = buildString {
                    append(if (ch?.isDm == true) ch.title else "#" + (ch?.name ?: "chat"))
                    c.guild(gid)?.let { append(" · ").append(it.name) }
                    append("\nExported from Librecord, ").append(all.size).append(" messages\n\n")
                    for (m in all) {
                        val time = runCatching { OffsetDateTime.parse(m.timestamp).atZoneSameInstant(zone).format(fmt) }.getOrDefault(m.timestamp)
                        append('[').append(time).append("] ").append(c.nameIn(gid, m.author)).append(": ")
                        append(m.content)
                        for (a in m.attachments) append("\n    ").append(a.filename).append(' ').append(a.url)
                        append('\n')
                    }
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("no file")
                }
                c.notice = "Exported ${all.size} messages."
            } catch (e: Exception) {
                c.notice = "Couldn't export the chat."
            } finally {
                running = false
            }
        }
    }
}
