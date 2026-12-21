package io.github.idea90.cordial.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.idea90.cordial.CordialApp
import io.github.idea90.cordial.R
import io.github.idea90.cordial.data.Prefs
import io.github.idea90.cordial.data.ScheduledMessage
import io.github.idea90.cordial.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Messages sent later. Discord has no way for people to schedule messages, so the phone keeps them
 * and an alarm sends each one at its time, even when Librecord is closed.
 */
object ScheduledSend {
    const val EXTRA_ID = "scheduled_id"
    private const val ACTION = "io.github.idea90.cordial.SEND_LATER"
    private const val MAX_TRIES = 3

    fun add(context: Context, prefs: Prefs, s: ScheduledMessage) {
        prefs.addScheduled(s)
        schedule(context, s)
    }

    fun cancel(context: Context, prefs: Prefs, id: String) {
        prefs.removeScheduled(id)
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context, id))
    }

    /** Sets every alarm again, after a restart or an update. Ones whose time has passed go out now. */
    fun scheduleAll(context: Context, prefs: Prefs) {
        for (s in prefs.scheduled.toList()) schedule(context, s)
    }

    private fun schedule(context: Context, s: ScheduledMessage) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val at = s.at.coerceAtLeast(System.currentTimeMillis() + 1000)
        // Exact when Android lets us; otherwise it may go out a few minutes late.
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, s.id))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, s.id))
    }

    private fun pending(context: Context, id: String): PendingIntent = PendingIntent.getBroadcast(
        context, ("send" + id).hashCode(),
        Intent(context, ScheduledReceiver::class.java).setAction(ACTION).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    internal fun retryOrGiveUp(context: Context, prefs: Prefs, s: ScheduledMessage, why: String) {
        if (s.tries + 1 < MAX_TRIES) {
            add(context, prefs, s.copy(at = System.currentTimeMillis() + 2 * 60_000L, tries = s.tries + 1))
        } else {
            failed(context, s, why)
        }
    }

    /** Tells you a scheduled message couldn't be sent, with its text so it isn't lost. */
    private fun failed(context: Context, s: ScheduledMessage, why: String) {
        Reminders.ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, ("failed" + s.id).hashCode(),
            Intent(context, MainActivity::class.java)
                .putExtra(Notifier.EXTRA_CHANNEL, s.channelId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, Reminders.CH_REMIND)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFF3B82F6.toInt())
            .setContentTitle("Scheduled message not sent")
            .setContentText(why)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$why\n\n${s.text}"))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(s.id, 8, n)
        } catch (_: SecurityException) {
            // Notifications aren't allowed.
        }
    }
}

class ScheduledReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(ScheduledSend.EXTRA_ID) ?: return
        val app = context.applicationContext as CordialApp
        val c = app.client
        val prefs = c.prefs
        val s = prefs.removeScheduled(id) ?: return
        val done = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            try {
                withTimeout(25_000) { c.sendScheduled(s) }
            } catch (e: Exception) {
                ScheduledSend.retryOrGiveUp(context, prefs, s, c.errorText(e, "Couldn't send it"))
            } finally {
                done.finish()
            }
        }
    }
}
