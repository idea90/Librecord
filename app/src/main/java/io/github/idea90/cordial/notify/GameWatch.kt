package io.github.idea90.cordial.notify

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A game open on screen, and since when. */
data class Game(val name: String, val pkg: String, val since: Long)

/**
 * Spots which game is open, for "Playing …" on your profile. Android only says which app is on
 * screen to apps with usage access, which you turn on once. Only games are shared: Roblox, and
 * any app that marks itself as a game.
 */
object GameWatch {
    var game by mutableStateOf<Game?>(null)
        private set

    /** Games that don't mark themselves as games. */
    private val knownGames = setOf("com.roblox.client")

    /** The app on screen, and when it came up, as far as the last check saw. */
    private var foreground: Pair<String, Long>? = null
    private var checkedTo = 0L

    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    fun openAccessSettings(context: Context) {
        val tries = listOf(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + context.packageName)),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
        )
        for (i in tries) if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }

    /** Looks again at what's on screen. Returns true when the game changed. Cheap: reads only new events. */
    fun check(context: Context): Boolean {
        val now = System.currentTimeMillis()
        val screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive != false
        val found = if (!screenOn || !hasAccess(context)) null else {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            if (usm != null) {
                val from = if (checkedTo == 0L) now - 60 * 60_000L else checkedTo - 2_000
                val events = usm.queryEvents(from, now)
                val e = UsageEvents.Event()
                while (events.hasNextEvent()) {
                    events.getNextEvent(e)
                    when (e.eventType) {
                        UsageEvents.Event.ACTIVITY_RESUMED ->
                            if (foreground?.first != e.packageName) foreground = e.packageName to e.timeStamp
                        UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED ->
                            if (foreground?.first == e.packageName && e.timeStamp >= foreground!!.second) foreground = null
                    }
                }
                checkedTo = now
            }
            foreground?.let { (pkg, since) -> gameOf(context, pkg, since) }
        }
        // The same game keeps its start time, so the timer doesn't reset.
        val next = if (found != null && found.pkg == game?.pkg) game else found
        if (next == game) return false
        game = next
        return true
    }

    private fun gameOf(context: Context, pkg: String, since: Long): Game? {
        if (pkg == context.packageName) return null
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        if (pkg !in knownGames && info.category != ApplicationInfo.CATEGORY_GAME) return null
        return Game(pm.getApplicationLabel(info).toString().take(128), pkg, since)
    }
}
