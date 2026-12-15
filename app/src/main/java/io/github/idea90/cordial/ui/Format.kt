package io.github.idea90.cordial.ui

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

object Format {
    private val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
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

    fun sameDay(a: String, b: String): Boolean = parse(a)?.toLocalDate() == parse(b)?.toLocalDate()

    fun minutesApart(a: String, b: String): Long {
        val x = parse(a) ?: return Long.MAX_VALUE
        val y = parse(b) ?: return Long.MAX_VALUE
        return kotlin.math.abs(java.time.Duration.between(x, y).toMinutes())
    }

    fun size(bytes: Long): String = when {
        bytes >= 1_000_000 -> String.format("%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000 -> String.format("%.0f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }
}
