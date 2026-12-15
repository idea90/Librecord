package io.github.idea90.cordial.ui

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

object Format {
    private val localTime = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    private val time12 = DateTimeFormatter.ofPattern("h:mm a")
    private val time24 = DateTimeFormatter.ofPattern("HH:mm")

    /** "system", "12" or "24", set from the settings. */
    @Volatile var clockMode: String = "system"
    private val time: DateTimeFormatter
        get() = when (clockMode) { "12" -> time12; "24" -> time24; else -> localTime }
    private val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

    fun parse(ts: String): ZonedDateTime? =
        runCatching { OffsetDateTime.parse(ts).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()

    fun stamp(ts: String): String {
        val t = parse(ts) ?: return ""
        val today = LocalDate.now()
        val d = t.toLocalDate()
        return when (d) {
            today -> "Today at ${t.format(time)}"
            today.minusDays(1) -> "Yesterday at ${t.format(time)}"
            else -> "${t.format(date)} ${t.format(time)}"
        }
    }

    fun clock(ts: String): String = parse(ts)?.format(time) ?: ""

    fun day(ts: String): String {
        val t = parse(ts) ?: return ""
        val today = LocalDate.now()
        return when (t.toLocalDate()) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
        }
    }

    /** A Discord <t:…> timestamp in the reader's own time zone and clock. */
    fun discordTime(seconds: Long, f: Char): String {
        val t = runCatching { java.time.Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()) }.getOrNull() ?: return seconds.toString()
        return when (f) {
            't' -> t.format(time)
            'T' -> t.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM))
            'd' -> t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
            'D' -> t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
            'F' -> t.format(DateTimeFormatter.ofPattern("EEEE")) + ", " + t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) + " " + t.format(time)
            'R' -> relative(seconds)
            else -> t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) + " " + t.format(time)
        }
    }

    private fun relative(seconds: Long): String {
        val diff = seconds - System.currentTimeMillis() / 1000
        val a = kotlin.math.abs(diff)
        val (n, unit) = when {
            a < 60 -> a to "second"
            a < 3600 -> a / 60 to "minute"
            a < 86400 -> a / 3600 to "hour"
            a < 86400 * 30 -> a / 86400 to "day"
            a < 86400 * 365 -> a / (86400 * 30) to "month"
            else -> a / (86400 * 365) to "year"
        }
        val words = "$n $unit" + if (n == 1L) "" else "s"
        return if (diff >= 0) "in $words" else "$words ago"
    }

    /** When a message was sent, from its id: the time today, the weekday this week, else the date. */

    fun idTime(id: String): String {
        val ms = (id.toLongOrNull() ?: return "") ushr 22
        val t = java.time.Instant.ofEpochMilli(ms + 1420070400000L).atZone(ZoneId.systemDefault())
        val today = LocalDate.now()
        val d = t.toLocalDate()
        return when {
            d == today -> t.format(time)
            d.isAfter(today.minusDays(7)) -> t.format(DateTimeFormatter.ofPattern("EEE"))
            d.year == today.year -> t.format(DateTimeFormatter.ofPattern("MMM d"))
            else -> t.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
        }
    }

    fun sameDay(a: String, b: String): Boolean = parse(a)?.toLocalDate() == parse(b)?.toLocalDate()

    fun minutesApart(a: String, b: String): Long {
        val x = parse(a) ?: return Long.MAX_VALUE
        val y = parse(b) ?: return Long.MAX_VALUE
        return kotlin.math.abs(java.time.Duration.between(x, y).toMinutes())
    }

    /** 0:07, 1:23, 1:02:05 */
    fun duration(secs: Int): String {
        val s = secs.coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    fun size(bytes: Long): String = when {
        bytes >= 1_000_000 -> String.format("%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000 -> String.format("%.0f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }
}

/** Discord's mention and timestamp markup turned into readable words, for previews and notifications. */
fun plainMentions(text: String, m: io.github.idea90.cordial.data.Message?, c: io.github.idea90.cordial.data.DiscordClient? = null): String =
    text.replace(Regex("<a?:(\\w+):\\d+>"), ":$1:")
        .replace(Regex("<@!?(\\d+)>")) { r ->
            val id = r.groupValues[1]
            "@" + (m?.mentions?.firstOrNull { it.id == id }?.displayName ?: c?.user(id)?.displayName ?: "someone")
        }
        .replace(Regex("<@&(\\d+)>")) { r -> "@" + (c?.roleName(r.groupValues[1]) ?: "role") }
        .replace(Regex("<#(\\d+)>")) { r -> "#" + (c?.channel(r.groupValues[1])?.name?.ifBlank { null } ?: "channel") }
        .replace(Regex("</([\\w -]+):\\d+>"), "/$1")
        .replace(Regex("<t:(-?\\d+)(?::[tTdDfFR])?>")) { r ->
            r.groupValues[1].toLongOrNull()?.let {
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(it * 1000))
            } ?: r.value
        }

/** A one-line version of a message for notifications and lists. */
/**
 * "GIF", "Image" or "Video" when a message is nothing but a link to media that Discord shows in place,
 * as Discord hides the link text then. Null for anything else, YouTube links included.
 */
fun mediaOnlyLabel(m: io.github.idea90.cordial.data.Message): String? {
    val t = m.content.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    if (!t.startsWith("https://") && !t.startsWith("http://")) return null
    val e = m.embeds.firstOrNull() ?: return null
    if (m.embeds.size > 1 || m.attachments.isNotEmpty()) return null
    val gif = t.substringBefore('?').endsWith(".gif", ignoreCase = true)
    return when (e.type) {
        "gifv" -> "GIF"
        "image" -> if (gif) "GIF" else "Image"
        "video" -> if (e.title == null && e.description == null && e.youtubeId == null) "Video" else null
        else -> null
    }
}

fun previewText(m: io.github.idea90.cordial.data.Message, c: io.github.idea90.cordial.data.DiscordClient? = null): String {
    mediaOnlyLabel(m)?.let { return it }
    val text = plainMentions(m.content, m, c).trim()
    if (text.isNotEmpty()) return text
    m.poll?.let { return "Poll: " + it.question }
    m.forward?.let { return "Forwarded: " + previewText(it, c) }
    if (m.flags and 8192 != 0) return "Voice message"
    if (m.stickers.isNotEmpty()) return "Sticker: ${m.stickers.first().name}"
    val a = m.attachments.firstOrNull()
    if (a != null) return when {
        a.isImage -> "Image"
        a.isVideo -> "Video"
        a.isAudio -> "Audio"
        else -> "File: ${a.filename}"
    }
    if (m.embeds.isNotEmpty()) return m.embeds.first().title ?: m.embeds.first().description ?: "Link"
    componentText(m.components)?.let { t ->
        return plainMentions(t, m, c).lines().firstOrNull { it.isNotBlank() }?.trim()?.removePrefix("### ")?.removePrefix("## ")?.removePrefix("# ") ?: "Message"

    }
    return "Message"
}

/** The first text in a message's components, for previews and notifications. */
fun componentText(list: List<io.github.idea90.cordial.data.Component>): String? {
    for (c in list) {
        if (c.type == 10 && !c.content.isNullOrBlank()) return c.content
        componentText(c.children)?.let { return it }
        c.accessory?.let { a -> componentText(listOf(a))?.let { return it } }
    }
    return null
}
