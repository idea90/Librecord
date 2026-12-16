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
