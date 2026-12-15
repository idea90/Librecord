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

/** A one-line version of a message for notifications and lists. */
fun previewText(m: io.github.idea90.cordial.data.Message): String {
    val text = m.content.replace(Regex("<a?:(\\w+):\\d+>"), ":$1:").trim()
    if (text.isNotEmpty()) return text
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
        return t.replace(Regex("<a?:(\\w+):\\d+>"), ":$1:").lines().firstOrNull { it.isNotBlank() }?.trim() ?: "Message"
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
