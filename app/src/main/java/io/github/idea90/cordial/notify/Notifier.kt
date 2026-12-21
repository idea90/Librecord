package io.github.idea90.cordial.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import coil.imageLoader
import coil.request.ImageRequest
import coil.transform.CircleCropTransformation
import io.github.idea90.cordial.R
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.Message
import io.github.idea90.cordial.data.User
import io.github.idea90.cordial.ui.CallActivity
import io.github.idea90.cordial.ui.MainActivity
import io.github.idea90.cordial.ui.previewText
import kotlinx.coroutines.launch

/** Shows a notification per channel, with the last few messages, a reply box and Mark as read. */
class Notifier(private val context: Context, private val client: DiscordClient) {
    private val nm = NotificationManagerCompat.from(context)
    private val lines = HashMap<String, ArrayList<Line>>()
    private val icons = HashMap<String, IconCompat?>()

    private class Line(val text: String, val time: Long, val user: User?)

    init {
        ensureChannels(context)
    }

    fun show(m: Message, ch: Channel) {
        val list = lines.getOrPut(ch.id) { ArrayList() }
        list.add(Line(previewText(m, client), System.currentTimeMillis(), m.author))
        while (list.size > 7) list.removeAt(0)
        val key = m.author.id
        if (icons.containsKey(key)) {
            post(ch, alert = true)
        } else {
            client.scope.launch {
                icons[key] = loadIcon(Cdn.avatar(m.author, 128))
                post(ch, alert = true)
            }
        }
    }

    /**
     * Adds your own reply under the others, without sound, or says it wasn't sent. The notification
     * must be posted again either way, or Android keeps a spinner on the reply box.
     */
    fun addOwnReply(channelId: String, text: String, sent: Boolean) {
        val ch = client.channel(channelId)
        if (ch == null) {
            postPlain(channelId, if (sent) "Reply sent" else "Reply not sent", text)
            return
        }
        // After Android ends the app, the earlier lines are gone; start a new list.
        val list = lines.getOrPut(channelId) { ArrayList() }
        list.add(Line(if (sent) text else "Not sent: $text", System.currentTimeMillis(), null))
        post(ch, alert = false)
    }

    /** A simple notification in place of the channel's, for when the channel isn't loaded. */
    private fun postPlain(channelId: String, title: String, text: String) {
        val open = PendingIntent.getActivity(
            context, channelId.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(EXTRA_CHANNEL, channelId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CH_QUIET)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFF3B82F6.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            nm.notify(channelId, ID_MESSAGE, n)
        } catch (_: SecurityException) {
        }
    }

    /** Clears a channel's notification. [always] also clears one shown before Android ended the app. */
    fun cancel(channelId: String, always: Boolean = false) {
        if (lines.remove(channelId) != null || always) nm.cancel(channelId, ID_MESSAGE)
    }

    fun cancelAll() {
        lines.keys.toList().forEach { nm.cancel(it, ID_MESSAGE) }
        lines.clear()
    }

    private suspend fun loadIcon(url: String): IconCompat? = runCatching {
        val req = ImageRequest.Builder(context).data(url).size(128).allowHardware(false)
            .transformations(CircleCropTransformation()).build()
        val d = context.imageLoader.execute(req).drawable as? BitmapDrawable ?: return null
        IconCompat.createWithBitmap(d.bitmap.copy(Bitmap.Config.ARGB_8888, false))
    }.getOrNull()

    private fun person(u: User?): Person {
        val me = client.me
        val user = u ?: me
        return Person.Builder()
            .setKey(user?.id ?: "me")
            .setName(if (u == null) "You" else user?.let { client.nameIn(null, it) } ?: "Someone")
            .setIcon(user?.id?.let { icons[it] })
            .build()
    }

    private fun post(ch: Channel, alert: Boolean) {
        if (!nm.areNotificationsEnabled()) return
        val list = lines[ch.id] ?: return
        val title = when {
            ch.isDm -> ch.title
            else -> "#${ch.name}" + (client.guild(ch.guildId)?.name?.let { " · $it" } ?: "")
        }
        val style = NotificationCompat.MessagingStyle(person(null))
        if (!ch.isDm || ch.type == io.github.idea90.cordial.data.ChannelType.GROUP_DM) {
            style.conversationTitle = title
            style.isGroupConversation = true
        }
        for (l in list) style.addMessage(l.text, l.time, if (l.user == null) null else person(l.user))

        val open = PendingIntent.getActivity(
            context, ch.id.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(EXTRA_CHANNEL, ch.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(context, if (client.prefs.notifySound && !client.prefs.inQuietHours()) CH_MESSAGES else CH_QUIET)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFF3B82F6.toInt())
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!alert)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setShortcutId(ch.id)
            .setDeleteIntent(action(ch.id, ACTION_DISMISS, 3))

        if (client.canSend(ch)) {
            val input = RemoteInput.Builder(KEY_REPLY).setLabel("Message").build()
            val reply = PendingIntent.getBroadcast(
                context, ch.id.hashCode() + 1,
                Intent(context, ActionReceiver::class.java).setAction(ACTION_REPLY).putExtra(EXTRA_CHANNEL, ch.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            b.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notify, "Reply", reply)
                    .addRemoteInput(input)
                    .setAllowGeneratedReplies(true)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .build()
            )
        }
        b.addAction(
            NotificationCompat.Action.Builder(R.drawable.ic_notify, "Mark as read", action(ch.id, ACTION_READ, 2))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build()
        )
        try {
            nm.notify(ch.id, ID_MESSAGE, b.build())
        } catch (_: SecurityException) {
            // Notifications aren't allowed; settings shows how to turn them on.
        }
    }

    private fun action(channelId: String, act: String, offset: Int): PendingIntent = PendingIntent.getBroadcast(
        context, channelId.hashCode() + offset,
        Intent(context, ActionReceiver::class.java).setAction(act).putExtra(EXTRA_CHANNEL, channelId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Rings for an incoming call until [cancelCall], or until it times out. */
    fun showCall(ch: Channel) {
        val p = client.prefs
        // The bar inside the app still shows it.
        if (!p.notifications || p.status == "dnd" || !nm.areNotificationsEnabled()) return
        callChannel = ch.id
        postCall(ch)
        val u = ch.recipients.firstOrNull() ?: return
        if (!icons.containsKey(u.id)) client.scope.launch {
            icons[u.id] = loadIcon(Cdn.avatar(u, 128))
            if (callChannel == ch.id) postCall(ch)
        }
    }

    fun cancelCall() {
        callChannel?.let { nm.cancel(it, ID_CALL) }
        callChannel = null
    }

    private var callChannel: String? = null

    private fun postCall(ch: Channel) {
        val loud = client.prefs.notifySound && !client.prefs.inQuietHours()
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val base = Intent(context, CallActivity::class.java).putExtra(EXTRA_CHANNEL, ch.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(context, ch.id.hashCode() + 4, base, flags)
        val answer = PendingIntent.getActivity(context, ch.id.hashCode() + 5, Intent(base).setAction(CallActivity.ACTION_ANSWER), flags)
        val caller = Person.Builder().setName(ch.title).setImportant(true)
            .setIcon(ch.recipients.firstOrNull()?.id?.let { icons[it] }).build()
        val n = NotificationCompat.Builder(context, if (loud) CH_CALLS else CH_QUIET)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFF3B82F6.toInt())
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(caller, action(ch.id, ACTION_DECLINE, 6), answer))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(60_000)
            .build()
        // Keep ringing until it's answered or cancelled, not just once.
        if (loud) n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
        try {
            nm.notify(ch.id, ID_CALL, n)
        } catch (_: SecurityException) {
        }
    }

    /** Forgets lines for a notification the user swiped away. */
    fun dismissed(channelId: String) { lines.remove(channelId) }

    companion object {
        /** Creates the notification channels. Safe to call many times. */
        fun ensureChannels(context: Context) {
            val sys = context.getSystemService(NotificationManager::class.java) ?: return
            sys.createNotificationChannel(
                NotificationChannel(CH_CALLS, "Calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Rings when someone calls you"
                    setSound(
                        android.provider.Settings.System.DEFAULT_RINGTONE_URI,
                        android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    )
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 1000, 1000)
                }
            )
            sys.createNotificationChannel(
                NotificationChannel(CH_MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Direct messages, mentions and channels you follow"
                }
            )
            sys.createNotificationChannel(
                NotificationChannel(CH_QUIET, "Messages (silent)", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Used when sound is turned off in Librecord's settings"
                    setSound(null, null)
                    enableVibration(false)
                }
            )
            sys.createNotificationChannel(
                NotificationChannel(CH_SERVICE, "Connection", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Keeps Librecord connected so messages arrive"
                    setShowBadge(false)
                }
            )
        }

        const val CH_MESSAGES = "messages"
        const val CH_QUIET = "messages_quiet"
        const val CH_SERVICE = "service"
        const val CH_CALLS = "calls"
        const val ID_MESSAGE = 1
        const val ID_CALL = 4
        const val EXTRA_CHANNEL = "channel_id"
        const val KEY_REPLY = "reply"
        const val ACTION_REPLY = "io.github.idea90.cordial.REPLY"
        const val ACTION_READ = "io.github.idea90.cordial.READ"
        const val ACTION_DISMISS = "io.github.idea90.cordial.DISMISS"
        const val ACTION_DECLINE = "io.github.idea90.cordial.DECLINE"
    }
}
