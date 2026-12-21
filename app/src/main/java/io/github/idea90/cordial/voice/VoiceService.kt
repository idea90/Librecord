package io.github.idea90.cordial.voice

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.idea90.cordial.CordialApp
import io.github.idea90.cordial.CrashLog
import io.github.idea90.cordial.R
import io.github.idea90.cordial.notify.Notifier
import io.github.idea90.cordial.ui.MainActivity

/**
 * The "In voice" notification. While you're in a call it keeps Librecord running and, when
 * you're unmuted, lets it keep using the microphone with the app in the background (Android 14
 * and later silence the mic for background apps without this). Its Leave button hangs up.
 */
class VoiceService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_LEAVE) {
            (application as CordialApp).client.voice.leave()
            stopSelf()
            return START_NOT_STICKY
        }
        val where = intent?.getStringExtra(EXTRA_WHERE) ?: "Voice"
        val mic = intent?.getBooleanExtra(EXTRA_MIC, false) == true &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        Notifier.ensureChannels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val leave = PendingIntent.getService(
            this, 1, Intent(this, VoiceService::class.java).setAction(ACTION_LEAVE), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, Notifier.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("In voice: $where")
            .setContentText(if (mic) "Your microphone is on." else "You're muted.")
            .setContentIntent(open)
            .addAction(0, "Leave", leave)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 30) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        } else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
        } catch (e: Exception) {
            CrashLog.note(this, "VoiceService.startForeground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val NOTIFICATION_ID = 3
        private const val ACTION_LEAVE = "io.github.idea90.cordial.voice.LEAVE"
        private const val EXTRA_WHERE = "where"
        private const val EXTRA_MIC = "mic"

        /** Shows the notification while in voice ([where] non-null), and hides it otherwise. */
        fun update(context: Context, where: String?, micOn: Boolean) {
            val intent = Intent(context, VoiceService::class.java)
            try {
                if (where != null) {
                    context.startForegroundService(intent.putExtra(EXTRA_WHERE, where).putExtra(EXTRA_MIC, micOn))
                } else {
                    context.stopService(intent)
                }
            } catch (e: Exception) {
                // Not allowed right now (the app is in the background); the next change tries again.
                CrashLog.note(context, "VoiceService.update", e)
            }
        }
    }
}
