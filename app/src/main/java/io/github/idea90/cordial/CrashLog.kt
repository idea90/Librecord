package io.github.idea90.cordial

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Saves the last crash so the app can show it on the next launch. */
object CrashLog {
    private fun file(context: Context) = File(context.filesDir, "last-crash.txt")

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { write(app, "Crash on thread ${thread.name}", e) }
            previous?.uncaughtException(thread, e)
        }
    }

    /**
     * Watches for the app freezing: if the main thread doesn't answer for 5 seconds, saves what it
     * was doing, so the next launch can show it (Android's "isn't responding" leaves no trace).
     */
    fun watchMainThread(context: Context) {
        val app = context.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread({
            val answered = java.util.concurrent.atomic.AtomicBoolean(true)
            var waitingSince = 0L
            var saved = false
            while (true) {
                if (answered.get()) {
                    answered.set(false)
                    saved = false
                    // uptimeMillis stops while the phone sleeps. The wall clock doesn't, so after the
                    // screen went off and the phone napped, a wall-clock check called it a freeze.
                    waitingSince = android.os.SystemClock.uptimeMillis()
                    main.post { answered.set(true) }
                } else if (!saved && android.os.SystemClock.uptimeMillis() - waitingSince > 5_000) {
                    saved = true
                    runCatching {
                        val t = android.os.Looper.getMainLooper().thread
                        val stack = t.stackTrace
                        // Stuck inside HardwareRenderer means the main thread was waiting for Android's
                        // drawing thread (and the GPU), not running the app's own code.
                        val drawing = stack.any { it.className == "android.graphics.HardwareRenderer" || it.className == "android.view.ThreadedRenderer" }
                        val e = IllegalStateException(
                            if (drawing) "The app froze while drawing: the main thread waited over 5 seconds for the drawing thread"
                            else "The app froze: the main thread was stuck for over 5 seconds"
                        )
                        e.stackTrace = stack
                        write(app, if (drawing) "Froze while drawing" else "Froze on the main thread", e)
                    }
                }
                Thread.sleep(1_000)
            }
        }, "freeze-watch").apply { isDaemon = true }.start()
    }

    /** Records a problem that was caught, so it still shows up. */
    fun note(context: Context, where: String, e: Throwable) {
        runCatching { write(context.applicationContext, "Caught in $where", e) }
    }

    private fun write(context: Context, title: String, e: Throwable) {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val text = buildString {
            appendLine(title)
            appendLine("Librecord ${info.versionName} on Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            append(sw.toString().take(20_000))
        }
        file(context).writeText(text)
    }

    fun read(context: Context): String? = file(context).takeIf { it.exists() }?.readText()

    fun clear(context: Context) { file(context).delete() }
}
