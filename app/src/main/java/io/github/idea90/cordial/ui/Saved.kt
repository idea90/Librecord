package io.github.idea90.cordial.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.Prefs
import io.github.idea90.cordial.notify.Reminders
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar

/** "at 3:20 PM", "tomorrow at 9:00 AM" or "on Dec 20 at 9:00 AM". */
fun remindLabel(context: Context, p: Prefs, at: Long): String {
    val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    val clock = t.format(DateTimeFormatter.ofPattern(if (use24(context, p)) "HH:mm" else "h:mm a"))
    val today = LocalDate.now()
    return when (t.toLocalDate()) {
        today -> "today at $clock"
        today.plusDays(1) -> "tomorrow at $clock"
        else -> "on " + t.format(DateTimeFormatter.ofPattern("MMM d")) + " at $clock"
    }
}

/** Choices for when to be reminded about a message. */
@Composable
fun RemindSheet(onClose: () -> Unit, title: String = "Remind me", onPick: (Long) -> Unit) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val tomorrow9 = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
    }.timeInMillis
    AppSheet(onClose) {
        SheetLabel(title)
        SheetItem("In 20 minutes", Icons2.Alarm) { onPick(now + 20 * 60_000L) }
        SheetItem("In 1 hour", Icons2.Alarm) { onPick(now + 60 * 60_000L) }
        SheetItem("In 3 hours", Icons2.Alarm) { onPick(now + 3 * 60 * 60_000L) }
        SheetItem("Tomorrow morning", Icons2.Alarm) { onPick(tomorrow9) }
        SheetItem("Pick a day and time", Icons2.Alarm) {
            val cal = Calendar.getInstance()
            android.app.DatePickerDialog(context, { _, y, mo, d ->
                android.app.TimePickerDialog(context, { _, h, mi ->
                    val pick = Calendar.getInstance().apply { set(y, mo, d, h, mi, 0) }.timeInMillis
                    onPick(pick.coerceAtLeast(System.currentTimeMillis() + 60_000L))
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(context)).show()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                datePicker.minDate = System.currentTimeMillis() - 1000
            }.show()
        }
    }
}

/** Messages you saved and reminders still to come. */
@Composable
fun SavedScreen(c: DiscordClient) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val p = c.prefs
    var removing by remember { mutableStateOf<Message?>(null) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        BackBar("Saved", "Kept on this phone only", onBack = { nav.back() })
        if (p.saved.isEmpty() && p.reminders.isEmpty() && p.scheduled.isEmpty()) {
            CenterNote("Nothing saved yet. Long-press a message and pick Save message or Remind me. Hold the send button to schedule a message.")
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (p.scheduled.isNotEmpty()) {
                item(key = "sch-label") { Label("Scheduled messages") }
                items(p.scheduled.toList(), key = { "q" + it.id }) { s ->
                    val ch = c.channel(s.channelId)
                    val place = when {
                        ch == null -> "a chat"
                        ch.isDm -> ch.title
                        else -> "#" + ch.name + (c.guild(ch.guildId)?.let { " in " + it.name } ?: "")
                    }
                    Column(
                        Modifier.fillMaxWidth().clickable { nav.openChannel(s.channelId) }
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                remindLabel(context, p, s.at).replaceFirstChar { it.uppercase() } + " · " + place +
                                    (if (s.tries > 0) " · retrying" else ""),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { io.github.idea90.cordial.notify.ScheduledSend.cancel(context, p, s.id) }) { Text("Cancel") }
                        }
                        Text(s.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (p.reminders.isNotEmpty()) {
                item(key = "rem-label") { Label("Reminders") }
                items(p.reminders.toList(), key = { "r" + it.id }) { r ->
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            remindLabel(context, p, r.at).replaceFirstChar { it.uppercase() } + " · " + where(c, r.message),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { Reminders.cancel(context, p, r.id) }) { Text("Cancel") }
                    }
                    Entry(c, r.message, onLong = {})
                }
            }
            if (p.saved.isNotEmpty()) {
                item(key = "saved-label") { Label("Saved messages") }
                items(p.saved.toList(), key = { "s" + it.id }) { m ->
                    Text(
                        where(c, m),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    )
                    Entry(c, m, onLong = { removing = m })
                }
            }
        }
    }
    removing?.let { m ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove from saved?") },
            text = { Text("It stays on Discord. Only Librecord's saved copy goes.") },
            confirmButton = { TextButton(onClick = { p.toggleSaved(m, m.guildId); removing = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun Entry(c: DiscordClient, m: Message, onLong: () -> Unit) {
    val nav = LocalNav.current
    MessageItem(
        c, m, grouped = false,
        onLongPress = onLong,
        onOpenImage = { nav.openMessage(m.channelId, m.id) },
        onReact = {},
        onClick = { nav.openMessage(m.channelId, m.id) },
    )
    HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

private fun where(c: DiscordClient, m: Message): String {
    val ch = c.channel(m.channelId)
    val g = c.guild(m.guildId ?: ch?.guildId)
    return when {
        ch == null -> "A channel you can't see now"
        ch.isDm -> ch.title
        g != null -> "${g.name} · #${ch.name}"
        else -> "#${ch.name}"
    }
}
