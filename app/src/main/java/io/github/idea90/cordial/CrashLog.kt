package io.github.idea90.cordial

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Saves the last crash or freeze so the app can show it on the next launch. */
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

    // ---- A short trail of what the app was doing, for freeze reports ----

    private class Step(val at: Long, val what: String)
    private val trail = ArrayDeque<Step>()

    /** Notes what the app is doing, such as "chat opened". Never put names or message text here. */
    fun mark(what: String) {
        synchronized(trail) {
            trail.addLast(Step(SystemClock.uptimeMillis(), what))
            while (trail.size > 15) trail.removeFirst()
        }
    }

    private fun trailText(now: Long): String = synchronized(trail) {
        if (trail.isEmpty()) "  (nothing noted)"
        else trail.joinToString("\n") { "  ${"%.1f".format((now - it.at) / 1000.0)} s before: ${it.what}" }
    }

    // ---- How many pictures were loading, for freeze reports ----

    private val imagesLoading = java.util.concurrent.atomic.AtomicInteger()
    private val imagesDone = java.util.concurrent.atomic.AtomicInteger()
    private val imagesFailed = java.util.concurrent.atomic.AtomicInteger()

    val imageListener = object : coil.EventListener {
        override fun onStart(request: coil.request.ImageRequest) { imagesLoading.incrementAndGet() }
        override fun onSuccess(request: coil.request.ImageRequest, result: coil.request.SuccessResult) {
            imagesLoading.decrementAndGet(); imagesDone.incrementAndGet()
        }
        override fun onError(request: coil.request.ImageRequest, result: coil.request.ErrorResult) {
            imagesLoading.decrementAndGet(); imagesFailed.incrementAndGet()
        }
        override fun onCancel(request: coil.request.ImageRequest) { imagesLoading.decrementAndGet() }
    }

    private fun imagesText() =
        "Pictures: ${imagesLoading.get().coerceAtLeast(0)} loading, ${imagesDone.get()} shown and ${imagesFailed.get()} failed since the app started."

    // ---- Frame timings, from Android, for frames that took over a second ----

    private class SlowFrame(val at: Long, val text: String)
    private val slowFrames = ArrayDeque<SlowFrame>()
    private val frameThread by lazy { HandlerThread("frame-watch").apply { start() } }

    /**
     * Records how long each part of a slow frame took. When the main thread waits on drawing, this
     * shows whether the time went to syncing (uploading images), issuing commands, or the GPU.
     */
    fun watchFrames(activity: Activity) {
        val app = activity.applicationContext
        runCatching {
            activity.window.addOnFrameMetricsAvailableListener(
                Window.OnFrameMetricsAvailableListener { _, m, dropped ->
                    val total = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000
                    if (total < 1_000) return@OnFrameMetricsAvailableListener
                    fun ms(id: Int) = m.getMetric(id) / 1_000_000
                    val gpu = if (Build.VERSION.SDK_INT >= 31) "${ms(FrameMetrics.GPU_DURATION)} ms" else "unknown"
                    val text = "A frame took $total ms. Waiting to start ${ms(FrameMetrics.UNKNOWN_DELAY_DURATION)} ms, " +
                        "input ${ms(FrameMetrics.INPUT_HANDLING_DURATION)} ms, animation ${ms(FrameMetrics.ANIMATION_DURATION)} ms, " +
                        "layout ${ms(FrameMetrics.LAYOUT_MEASURE_DURATION)} ms, draw ${ms(FrameMetrics.DRAW_DURATION)} ms, " +
                        "sync ${ms(FrameMetrics.SYNC_DURATION)} ms, commands ${ms(FrameMetrics.COMMAND_ISSUE_DURATION)} ms, " +
                        "swap ${ms(FrameMetrics.SWAP_BUFFERS_DURATION)} ms, GPU $gpu. Frames dropped before it: $dropped."
                    synchronized(slowFrames) {
                        slowFrames.addLast(SlowFrame(SystemClock.uptimeMillis(), text))
                        while (slowFrames.size > 4) slowFrames.removeFirst()
                    }
                    // A freeze reported in the last two minutes gets this added: the frame that froze
                    // only reports its timings once it's done.
                    appendIfRecent(app, "\n$text")
                },
                Handler(frameThread.looper),
            )
        }
    }

    // ---- What Android's own threads are doing, for freeze reports ----

    // Android's drawing thread is native, so Java can't show its stack. The kernel can still say
    // whether it's working or waiting, and what it's waiting in: a call to the system compositor
    // (binder), the GPU driver, or a lock held by another thread in the app.

    private class Task(val tid: String, val name: String, val state: String, val cpuTicks: Long)

    private fun tasks(): List<Task> = File("/proc/self/task").listFiles().orEmpty().mapNotNull { dir ->
        runCatching {
            val stat = File(dir, "stat").readText()
            val close = stat.lastIndexOf(')')
            val name = stat.substring(stat.indexOf('(') + 1, close)
            val rest = stat.substring(close + 2).split(' ')
            // Fields after the name: state is field 3, user and system CPU time are fields 14 and 15.
            Task(dir.name, name, rest[0], rest[11].toLong() + rest[12].toLong())
        }.getOrNull()
    }

    // System call numbers on 64-bit ARM phones.
    private val armCalls = mapOf(
        29 to "ioctl", 63 to "read", 64 to "write", 73 to "ppoll", 22 to "epoll_pwait",
        98 to "futex (waiting on another thread in the app)", 101 to "nanosleep", 115 to "clock_nanosleep",
        124 to "sched_yield", 215 to "munmap", 222 to "mmap", 233 to "madvise",
    )

    private fun syscallText(tid: String): String = runCatching {
        val parts = File("/proc/self/task/$tid/syscall").readText().trim().split(' ')
        val nr = parts[0].toIntOrNull() ?: return@runCatching parts[0]
        if (nr < 0) return@runCatching "not in a system call"
        val arm = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
        val name = (if (arm) armCalls[nr] else null) ?: "system call $nr"
        if (arm && nr in setOf(29, 63, 64) && parts.size > 1) {
            val fd = parts[1].removePrefix("0x").toLong(16)
            val target = runCatching { android.system.Os.readlink("/proc/self/fd/$fd") }.getOrNull()
            "$name on ${target ?: "file $fd"}"
        } else name
    }.getOrElse { "unknown (${it.javaClass.simpleName})" }

    private fun wchan(tid: String): String =
        runCatching { File("/proc/self/task/$tid/wchan").readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() && it != "0" } ?: "hidden"

    /** Takes two looks a second apart at the drawing threads, and at any thread busy on the CPU. */
    private fun threadsText(): String = runCatching {
        val before = tasks().associateBy { it.tid }
        Thread.sleep(1_000)
        val after = tasks()
        val pid = android.os.Process.myPid().toString()
        fun drawing(n: String) = n == "RenderThread" || n.startsWith("hwui", true) || n.startsWith("AnimatedImage") ||
            n.contains("GPU", true) || n.contains("mali", true) || n.contains("vulkan", true)
        val shown = after.filter { t ->
            val used = t.cpuTicks - (before[t.tid]?.cpuTicks ?: t.cpuTicks)
            t.tid == pid || drawing(t.name) || used >= 20 || t.state == "D"
        }
        if (shown.isEmpty()) return@runCatching "  (couldn't read them)"
        shown.joinToString("\n") { t ->
            val usedMs = (t.cpuTicks - (before[t.tid]?.cpuTicks ?: t.cpuTicks)) * 10
            val state = when (t.state) {
                "R" -> "running"; "S" -> "waiting"; "D" -> "stuck in the kernel"; else -> t.state
            }
            val label = if (t.tid == pid) "main" else t.name
            "  $label: $state, used $usedMs ms of CPU in 1 s, in ${syscallText(t.tid)}, kernel: ${wchan(t.tid)}"
        }
    }.getOrElse { "  (couldn't read them: ${it.javaClass.simpleName})" }

    // ---- Freezes ----

    /**
     * Watches for the app freezing: if the main thread doesn't answer for 5 seconds, saves what it
     * was doing, so the next launch can show it (Android's "isn't responding" leaves no trace).
     * Then notes a second look if it's still stuck at 15 seconds, and how long it took to recover.
     */
    fun watchMainThread(context: Context) {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread({
            val answered = java.util.concurrent.atomic.AtomicBoolean(true)
            var waitingSince = 0L
            var saved = false
            var lookedAgain = false
            while (true) {
                // uptimeMillis stops while the phone sleeps. The wall clock doesn't, so after the
                // screen went off and the phone napped, a wall-clock check called it a freeze.
                val now = SystemClock.uptimeMillis()
                if (answered.get()) {
                    if (saved) {
                        appendIfRecent(app, "\nThe main thread answered again after about ${"%.1f".format((now - waitingSince) / 1000.0)} s.")
                    }
                    answered.set(false)
                    saved = false
                    lookedAgain = false
                    waitingSince = now
                    main.post { answered.set(true) }
                } else if (!saved && now - waitingSince > 5_000) {
                    saved = true
                    runCatching { reportFreeze(app, now) }
                } else if (saved && !lookedAgain && now - waitingSince > 15_000) {
                    lookedAgain = true
                    runCatching {
                        val stack = Looper.getMainLooper().thread.stackTrace
                        appendIfRecent(app, "\nStill stuck after 15 s. The main thread was at:\n" + stack.take(12).joinToString("\n") { "\tat $it" })
                        appendIfRecent(app, "Drawing threads after 15 s:\n" + threadsText())
                    }
                }
                Thread.sleep(1_000)
            }
        }, "freeze-watch").apply { isDaemon = true }.start()
    }

    private fun reportFreeze(app: Context, now: Long) {
        val stack = Looper.getMainLooper().thread.stackTrace
        // Stuck inside HardwareRenderer means the main thread was waiting for Android's drawing
        // thread (and the GPU), not running the app's own code.
        val drawing = stack.any { it.className == "android.graphics.HardwareRenderer" || it.className == "android.view.ThreadedRenderer" }
        val e = IllegalStateException(
            if (drawing) "The app froze while drawing: the main thread waited over 5 seconds for the drawing thread"
            else "The app froze: the main thread was stuck for over 5 seconds"
        )
        e.stackTrace = stack
        val extra = buildString {
            appendLine("What the app was doing:")
            appendLine(trailText(now))
            appendLine(imagesText())
            synchronized(slowFrames) {
                for (f in slowFrames) appendLine("Slow frame, ${"%.0f".format((now - f.at) / 1000.0)} s before: ${f.text}")
            }
            appendLine()
            appendLine("Drawing threads:")
            appendLine(threadsText())
        }
        // A second freeze soon after the first would hide the first one, so keep it underneath.
        val earlier = runCatching {
            val f = file(app)
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < 120_000) f.readText().take(4_000) else null
        }.getOrNull()
        write(app, if (drawing) "Froze while drawing" else "Froze on the main thread", e, extra)
        if (earlier != null) appendIfRecent(app, "\n---- An earlier freeze, shortly before this one ----\n$earlier")
    }

    /** Records a problem that was caught, so it still shows up. */
    fun note(context: Context, where: String, e: Throwable) {
        runCatching { write(context.applicationContext, "Caught in $where", e) }
    }

    /** Adds a line to the report, if one was written in the last two minutes. */
    private fun appendIfRecent(context: Context, text: String) {
        runCatching {
            val f = file(context)
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < 120_000) f.appendText(text + "\n")
        }
    }

    private fun write(context: Context, title: String, e: Throwable, extra: String? = null) {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val text = buildString {
            appendLine(title)
            appendLine("Librecord ${info.versionName} on Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            if (extra != null) { append(extra); appendLine() }
            append(sw.toString().take(20_000))
        }
        file(context).writeText(text)
    }

    fun read(context: Context): String? = file(context).takeIf { it.exists() }?.readText()

    fun clear(context: Context) { file(context).delete() }
}
