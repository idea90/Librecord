package io.github.idea90.cordial.plugins

import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import org.mozilla.javascript.WrapFactory

/*
 * The sandbox plugin scripts run in: Mozilla Rhino, a JavaScript engine written in Java.
 *
 * What keeps a script inside:
 * - Only JavaScript's own objects exist (Object, Array, JSON, Math, String…). There is no `java`,
 *   `Packages`, `JavaAdapter` or `getClass`, and the class shutter refuses every Java class, so a script
 *   can't reach Android, files, the network, other apps or Librecord's own code.
 * - Librecord never hands a script a Java object. Everything it gets is plain JavaScript data (text,
 *   numbers, lists, objects) or a function from the `lc` API, which checks the plugin's permissions.
 * - Each call has a time limit and a stack limit, so a stuck or greedy script is stopped, not the app.
 * - The `lc` API has no way to read the sign-in token: it isn't passed to plugin code at all.
 */

/** Thrown inside a script to stop it. Scripts can't catch it, because it isn't a JavaScript error. */
class PluginStopped(message: String) : Error(message)

object Sandbox {
    /** Rhino's own setting for "no compiling to Java classes", which Android needs and which allows limits. */
    private const val INTERPRETED = -1

    private class Limits {
        var deadline = Long.MAX_VALUE
    }

    private val factory = object : ContextFactory() {
        override fun makeContext(): Context {
            val cx = super.makeContext()
            @Suppress("DEPRECATION")
            cx.setOptimizationLevel(INTERPRETED)
            cx.setLanguageVersion(Context.VERSION_ES6)
            cx.setInstructionObserverThreshold(5_000)
            cx.setMaximumInterpreterStackDepth(300)
            cx.setClassShutter(ClassShutter { false })
            cx.setWrapFactory(WrapFactory().apply { setJavaPrimitiveWrap(false) })
            cx.putThreadLocal(Limits::class.java, Limits())
            return cx
        }

        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            val l = cx.getThreadLocal(Limits::class.java) as? Limits ?: return
            if (System.nanoTime() > l.deadline) throw PluginStopped("took too long")
            // Rhino can't cap memory itself, so stop a script before it starves the app.
            val rt = Runtime.getRuntime()
            if (rt.totalMemory() - rt.freeMemory() > rt.maxMemory() * 0.8) {
                System.gc()
                if (rt.totalMemory() - rt.freeMemory() > rt.maxMemory() * 0.8) throw PluginStopped("used too much memory")
            }
        }

        override fun hasFeature(cx: Context, featureIndex: Int): Boolean = when (featureIndex) {
            // Never let a script see or catch Java errors, or reach Java members.
            Context.FEATURE_ENHANCED_JAVA_ACCESS -> false
            // No E4X (XML literals): less engine for a script to poke at.
            Context.FEATURE_E4X -> false
            else -> super.hasFeature(cx, featureIndex)
        }
    }

    /** Runs [block] with a Rhino context on this thread, stopping any script inside it after [ms]. */
    fun <T> run(ms: Long, block: (Context) -> T): T {
        val cx = factory.enterContext()
        try {
            val l = cx.getThreadLocal(Limits::class.java) as Limits
            val before = l.deadline
            l.deadline = minOf(before, System.nanoTime() + ms * 1_000_000)
            try {
                return block(cx)
            } finally {
                l.deadline = before
            }
        } finally {
            Context.exit()
        }
    }

    /** A fresh global scope over JavaScript's standard objects, which are sealed so a script can't change them. */
    fun newScope(cx: Context): Scriptable {
        val standard = cx.initSafeStandardObjects(null, true)
        val scope = cx.newObject(standard)
        scope.prototype = standard
        scope.parentScope = null
        return scope
    }

    /** A JavaScript function backed by Kotlin. Its arguments arrive as plain Kotlin values. */
    class Fn(
        scope: Scriptable,
        private val name: String,
        private val body: (args: List<Any?>, raw: Array<out Any?>) -> Any?,
    ) : BaseFunction(scope, ScriptableObject.getFunctionPrototype(scope)) {
        override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable?, args: Array<out Any?>): Any? {
            val budget = IntArray(1)
            return toJs(cx, scope, body(args.take(8).map { fromJs(it, 0, budget) }, args))
        }

        override fun construct(cx: Context, scope: Scriptable, args: Array<out Any?>): Scriptable =
            throw PluginStopped("$name can't be used with new")

        override fun getFunctionName(): String = name
        override fun getArity(): Int = 1
        override fun getLength(): Int = 1
    }

    /** Kotlin values to plain JavaScript values. Anything else becomes nothing, never a Java object. */
    fun toJs(cx: Context, scope: Scriptable, v: Any?): Any? = when (v) {
        null, Unit -> null
        is String -> v
        is CharSequence -> v.toString()
        is Boolean -> v
        is Int -> v.toDouble()
        is Long -> v.toDouble()
        is Float -> v.toDouble()
        is Double -> v
        is Function -> v // only ever a script's own function handed back to it
        is Map<*, *> -> {
            val o = cx.newObject(scope)
            for ((k, x) in v) ScriptableObject.putProperty(o, k.toString(), toJs(cx, scope, x))
            o
        }
        is List<*> -> cx.newArray(scope, v.map { toJs(cx, scope, it) }.toTypedArray())
        is Scriptable -> v
        else -> null
    }

    /**
     * JavaScript values to Kotlin: text, numbers, true/false, lists, maps, and functions kept as they are.
     * [budget] counts values across one whole conversion, so a script can't make Librecord copy endlessly.
     */
    fun fromJs(v: Any?, depth: Int = 0, budget: IntArray = IntArray(1)): Any? {
        if (depth > 16 || ++budget[0] > 50_000) return null
        return when (v) {
            null, is Undefined -> null
            is CharSequence -> v.toString().let { if (it.length > 100_000) it.take(100_000) else it }
            is Number -> v.toDouble()
            is Boolean -> v
            is Function -> v
            is NativeArray -> {
                val n = minOf(v.length, 10_000L).toInt()
                val out = ArrayList<Any?>(minOf(n, 1_000))
                for (i in 0 until n) { if (budget[0] > 50_000) break; out.add(fromJs(v.get(i, v), depth + 1, budget)) }
                out
            }
            is NativeObject -> {
                val out = LinkedHashMap<String, Any?>()
                for (k in v.ids.filterIsInstance<String>().take(1_000)) { if (budget[0] > 50_000) break; out[k] = fromJs(v.get(k, v), depth + 1, budget) }
                out
            }
            else -> null
        }
    }

    /**
     * Checks on this phone that the engine works and the sandbox holds: no Java, loops stopped, API reachable.
     * Returns null when all is well, or what went wrong.
     */
    fun selfTest(): String? = runCatching {
        run(2_000) { cx ->
            val scope = newScope(cx)
            var called = ""
            ScriptableObject.putProperty(scope, "probe", Fn(scope, "probe") { a, _ -> called = a.firstOrNull() as? String ?: ""; "ok" })
            val r = cx.evaluateString(scope, "probe('hi') + ':' + (typeof java) + ':' + (typeof Packages) + ':' + JSON.stringify({a:[1,2]})", "selftest", 1, null)
            val text = Context.toString(r)
            if (text != "ok:undefined:undefined:{\"a\":[1,2]}" || called != "hi") return@run "unexpected result $text"
            val stopped = runCatching { run(100) { cx2 -> cx2.evaluateString(scope, "while(true){}", "loop", 1, null) } }
                .exceptionOrNull() is PluginStopped
            if (!stopped) return@run "an endless loop wasn't stopped"
            val caught = runCatching {
                run(100) { cx2 -> cx2.evaluateString(scope, "try { while(true){} } catch (e) { 'escaped' }", "loop2", 1, null) }
            }.exceptionOrNull() is PluginStopped
            if (!caught) return@run "a script caught its own stop"
            null
        }
    }.getOrElse { "engine error: ${it.javaClass.simpleName}: ${it.message}" }
}
