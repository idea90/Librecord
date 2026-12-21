package io.github.idea90.cordial.notify

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.launch
import io.github.idea90.cordial.CordialApp
import io.github.idea90.cordial.CrashLog
import io.github.idea90.cordial.R
import io.github.idea90.cordial.ui.MainActivity

/**
 * Keeps the app running in the background so the live connection to Discord stays open
 * and messages can notify you. There are no Google services on the phone, so this replaces push.
 */
class LiveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The channel has to exist before startForeground, or Android kills the app.
        Notifier.ensureChannels(this)
        val app = application as CordialApp
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, Notifier.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Librecord is connected")
            .setContentText("Keeps messages coming in. You can hide this in the notification settings.")
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, 2, n, type)
        } catch (e: Exception) {
            CrashLog.note(this, "LiveService.startForeground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        app.client // make sure the connection is up
        return START_STICKY
    }

    companion object {
        /** Starts or stops the service to match the settings. */
        fun update(context: Context) {
            val app = context.applicationContext as CordialApp
            val c = app.client
            val want = c.token != null && c.prefs.notifications
            val intent = Intent(context, LiveService::class.java)
            try {
                if (want) context.startForegroundService(intent) else context.stopService(intent)
            } catch (_: Exception) {
                // Android doesn't allow starting it right now (app in the background); the next open will.
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            LiveService.update(context)
            runCatching { Reminders.scheduleAll(context, (context.applicationContext as CordialApp).client.prefs) }
        }
    }
}

/** Reply and Mark as read from a notification. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as CordialApp
        val c = app.client
        val channelId = intent.getStringExtra(Notifier.EXTRA_CHANNEL) ?: return
        when (intent.action) {
            Notifier.ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_REPLY)?.toString()?.trim()
                if (text.isNullOrEmpty()) return
                // If Android had ended the app, this tap started it fresh: wait for Discord to be
                // connected, then show the reply only once Discord has taken it.
                val finish = keepAlive(c)
                c.whenReady { _ ->
                    c.send(channelId, text, null, emptyList(), onResult = { ok ->
                        try {
                            app.notifier.addOwnReply(channelId, text, ok)
                        } finally {
                            finish()
                        }
                    })
                }
            }
            Notifier.ACTION_READ -> {
                val finish = keepAlive(c)
                c.whenReady { _ ->
                    try {
                        val ch = c.channel(channelId)
                        if (ch != null) c.markAllRead(listOf(ch))
                        app.notifier.cancel(channelId, always = true)
                    } finally {
                        finish()
                    }
                }
            }
            Notifier.ACTION_DISMISS -> app.notifier.dismissed(channelId)
            Notifier.ACTION_DECLINE -> c.calls.decline(channelId)
        }
    }

    /**
     * Keeps this receiver alive while the work above runs, and returns the call that ends it.
     * Ends on its own after 25 seconds, before Android would stop a slow receiver.
     */
    private fun keepAlive(c: io.github.idea90.cordial.data.DiscordClient): () -> Unit {
        val pending = goAsync()
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val finish: () -> Unit = { if (done.compareAndSet(false, true)) pending.finish() }
        c.scope.launch {
            kotlinx.coroutines.delay(25_000)
            finish()
        }
        return finish
    }
}
