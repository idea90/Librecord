package io.github.idea90.cordial.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.idea90.cordial.CordialApp
import io.github.idea90.cordial.R
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.Prefs
import io.github.idea90.cordial.data.Reminder
import io.github.idea90.cordial.ui.MainActivity

/** "Remind me" on a message: an alarm that shows a notification at the time you picked. */
object Reminders {
    const val CH_REMIND = "reminders"
    const val EXTRA_ID = "reminder_id"
    const val EXTRA_MESSAGE = "message_id"
    private const val ACTION = "io.github.idea90.cordial.REMIND"

    fun add(context: Context, prefs: Prefs, m: Message, guildId: String?, at: Long) {
        val r = Reminder("r" + System.currentTimeMillis(), at, m.copy(guildId = guildId ?: m.guildId))
        prefs.addReminder(r)
        schedule(context, r)
    }

    fun cancel(context: Context, prefs: Prefs, id: String) {
        prefs.removeReminder(id)
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context, id))
    }

    /** Sets every alarm again, after a restart or an update. */
    fun scheduleAll(context: Context, prefs: Prefs) {
        for (r in prefs.reminders.toList()) schedule(context, r)
        ScheduledSend.scheduleAll(context, prefs)
    }

    private fun schedule(context: Context, r: Reminder) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at.coerceAtLeast(System.currentTimeMillis() + 1000), pending(context, r.id))
    }

    private fun pending(context: Context, id: String): PendingIntent = PendingIntent.getBroadcast(
        context, id.hashCode(),
        Intent(context, ReminderReceiver::class.java).setAction(ACTION).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CH_REMIND, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Messages you asked Librecord to remind you about"
            }
        )
    }

    fun show(context: Context, r: Reminder) {
        ensureChannel(context)
        val m = r.message
        val open = PendingIntent.getActivity(
            context, r.id.hashCode(),
            Intent(context, MainActivity::class.java)
                .putExtra(Notifier.EXTRA_CHANNEL, m.channelId)
                .putExtra(EXTRA_MESSAGE, m.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = m.content.ifBlank { if (m.attachments.isNotEmpty()) "Sent a file" else "A message" }
        val n = NotificationCompat.Builder(context, CH_REMIND)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFF3B82F6.toInt())
            .setContentTitle("Reminder: ${m.author.displayName}")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(r.id, 7, n)
        } catch (_: SecurityException) {
            // Notifications aren't allowed.
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(Reminders.EXTRA_ID) ?: return
        val prefs = (context.applicationContext as CordialApp).client.prefs
        val r = prefs.removeReminder(id) ?: return
        Reminders.show(context, r)
    }
}
