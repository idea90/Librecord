package io.github.idea90.cordial.notify

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat

/** A song (or anything else) playing in a media app right now. */
data class Track(
    val title: String,
    val artist: String?,
    val album: String?,
    /** The app's name, like "Spotify" or "YouTube Music". */
    val app: String,
    val pkg: String,
    /** 0 when the app doesn't say. */
    val durationMs: Long,
    /** Where playback was at [at] (epoch millis). */
    val positionMs: Long,
    val at: Long,
    /** A web link to the cover, when the app gives one. */
    val artUrl: String? = null,
) {
    /** Same song from the same app, wherever it is in the song. */
    val songKey: String get() = "$pkg|$title|$artist"

    /** When the track would have started, given where it is now. */
    val startedAt: Long get() = at - positionMs
}

/**
 * What's playing on the phone, read from media apps' sessions. Android only shares those with apps
 * that have notification access, so [NowPlayingListener] needs that turned on once.
 */
object NowPlaying {
    /** The track playing now, or null when nothing is. Set on the main thread. */
    var track by mutableStateOf<Track?>(null)
        private set

    /** The cover picture the music app shows, for the song with this key. */
    @Volatile var picture: Pair<String, android.graphics.Bitmap>? = null

    /** Called after [track] changes; the client uses it to update your Discord status. */
    var onChange: (() -> Unit)? = null

    internal fun update(t: Track?) {
        if (t == track) return
        track = t
        onChange?.invoke()
    }

    fun hasAccess(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    /** Opens Android's notification access page, straight to Librecord where Android allows it. */
    fun openAccessSettings(context: Context) {
        val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, NowPlayingListener::class.java).flattenToString())
        } else null
        val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        for (i in listOfNotNull(detail, list)) {
            if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }
}

/** Watches media sessions while notification access is on, and keeps [NowPlaying] up to date. */
class NowPlayingListener : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private var sessions: MediaSessionManager? = null
    private val watched = HashMap<MediaController, MediaController.Callback>()

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> watch(list.orEmpty()) }

    override fun onListenerConnected() {
        val msm = getSystemService(MediaSessionManager::class.java) ?: return
        sessions = msm
        val me = ComponentName(this, NowPlayingListener::class.java)
        runCatching {
            msm.addOnActiveSessionsChangedListener(sessionsChanged, me, main)
            watch(msm.getActiveSessions(me))
        }
    }

    override fun onListenerDisconnected() {
        runCatching { sessions?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        unwatchAll()
        NowPlaying.update(null)
    }

    override fun onDestroy() {
        unwatchAll()
        super.onDestroy()
    }

    private fun unwatchAll() {
        for ((c, cb) in watched) runCatching { c.unregisterCallback(cb) }
        watched.clear()
    }

    private fun watch(list: List<MediaController>) {
        unwatchAll()
        for (c in list) {
            if (c.packageName == packageName) continue // Our own video player.
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
                override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
                override fun onSessionDestroyed() = publish()
            }
            runCatching { c.registerCallback(cb, main) }
            watched[c] = cb
        }
        publish()
    }

    /** The first session that's playing with a title wins; nothing playing clears it. */
    private fun publish() {
        val playing = watched.keys.firstOrNull { c ->
            c.playbackState?.state == PlaybackState.STATE_PLAYING &&
                !c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
        }
        val t = playing?.let { trackOf(it) }
        if (t != null && NowPlaying.picture?.first != t.songKey) {
            val m = playing.metadata
            val bmp = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                .firstNotNullOfOrNull { k -> runCatching { m?.getBitmap(k) }.getOrNull() }
            if (bmp != null) NowPlaying.picture = t.songKey to bmp
        }
        NowPlaying.update(t)
    }

    private fun trackOf(c: MediaController): Track? {
        val m = c.metadata ?: return null
        val title = m.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()?.ifBlank { null } ?: return null
        val artist = (m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST))?.trim()?.ifBlank { null }
        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrDefault(c.packageName)
        val st = c.playbackState
        // The position Android reports is from when the state last changed; move it on to now.
        val now = System.currentTimeMillis()
        val pos = if (st != null && st.lastPositionUpdateTime > 0) {
            val elapsed = android.os.SystemClock.elapsedRealtime() - st.lastPositionUpdateTime
            (st.position + (elapsed * st.playbackSpeed).toLong()).coerceAtLeast(0)
        } else st?.position ?: 0L
        return Track(
            title = title.take(128),
            artist = artist?.take(128),
            album = m.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim()?.ifBlank { null }?.take(128),
            app = app.take(128),
            pkg = c.packageName,
            durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
            positionMs = pos,
            at = now,
            artUrl = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
                .firstNotNullOfOrNull { k -> m.getString(k)?.takeIf { it.startsWith("https://") || it.startsWith("http://") } },
        )
    }
}
