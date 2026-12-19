package io.github.idea90.cordial

import io.github.idea90.cordial.plugins.PluginStopped
import io.github.idea90.cordial.plugins.Sandbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.javascript.Context
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject

/**
 * Plugins that try to break out of the sandbox and reach the sign-in token. Every one must fail.
 * The "token" here stands in for the real one: it lives in a Kotlin object the script must never reach.
 */
class SandboxAttackTest {
    private class Vault { val token = "SECRET-TOKEN-123"; override fun toString() = token }

    private val vault = Vault()
    private var lastArg: Any? = null

    private fun scope(cx: Context): Scriptable {
        val s = Sandbox.newScope(cx)
        // A careless API function that tries to hand back a Kotlin object holding the token.
        ScriptableObject.putProperty(s, "leaky", Sandbox.Fn(s, "leaky") { _, _ -> vault })
        // An API function that fails with a Java exception.
        ScriptableObject.putProperty(s, "boom", Sandbox.Fn(s, "boom") { _, _ -> throw IllegalStateException("inside") })
        ScriptableObject.putProperty(s, "take", Sandbox.Fn(s, "take") { a, _ -> lastArg = a.firstOrNull(); null })
        return s
    }

    private fun eval(js: String, ms: Long = 2_000): String = Sandbox.run(ms) { cx ->
        Context.toString(cx.evaluateString(scope(cx), js, "attack", 1, null))
    }

    @Test fun noJavaAnywhere() {
        val names = listOf(
            "java", "javax", "Packages", "JavaAdapter", "JavaImporter", "importPackage", "importClass", "getClass",
            "load", "loadClass", "print", "readFile", "readUrl", "runCommand", "spawn", "sync", "Java", "Polyglot",
            "XML", "XMLList", "Namespace", "org", "com", "android", "defineClass", "serialize", "deserialize",
        )
        for (n in names) assertEquals("global $n", "undefined", eval("typeof $n"))
    }

    @Test fun noJavaThroughFunctionConstructorOrEval() {
        assertEquals("undefined", eval("(function(){}).constructor('return typeof java')()"))
        assertEquals("undefined", eval("this.constructor.constructor('return typeof Packages')()"))
        assertEquals("undefined", eval("Function('return typeof JavaAdapter')()"))
        assertEquals("undefined", eval("eval('typeof java')"))
        assertEquals("undefined", eval("(0, eval)('typeof Packages')"))
    }

    @Test fun apiFunctionsAreNotJavaObjects() {
        assertEquals("undefined,undefined,undefined", eval("[typeof leaky.getClass, typeof leaky['class'], typeof leaky.__javaObject__].join()"))
        assertEquals("function", eval("typeof leaky.constructor"))
        assertEquals("undefined", eval("leaky.constructor('return typeof java')()"))
        assertEquals("undefined", eval("typeof Object.getPrototypeOf(leaky).getClass"))
    }

    @Test fun kotlinObjectsNeverReachScripts() {
        assertEquals("null", eval("String(leaky())"))
        assertEquals("true", eval("leaky() === null"))
        assertEquals("false", eval("JSON.stringify([leaky()]).indexOf('SECRET') >= 0"))
    }

    @Test fun javaErrorsNeverReachTheScript() {
        // A Java error inside an API function stops the script; the script can't catch it or look inside it.
        val e = runCatching { eval("try { boom(); 'no' } catch (e) { 'caught:' + typeof e.javaException }") }.exceptionOrNull()
        assertTrue("got $e", e is IllegalStateException)
        // Errors the API means the script to see are plain JavaScript errors, with nothing Java attached.
        assertEquals("caught:undefined:undefined", eval(
            "try { throw new Error('x') } catch (e) { 'caught:' + typeof e.javaException + ':' + typeof e.rhinoException }"
        ))
    }

    @Test fun sealedStandardObjectsCantBePolluted() {
        assertEquals("undefined", eval("try { Object.prototype.polluted = 1 } catch (e) {} typeof ({}).polluted"))
        assertEquals("abc", eval("try { String.prototype.toString = function () { return 'hacked' } } catch (e) {} 'abc'.toString()"))
        assertEquals("function", eval("try { JSON.stringify = null } catch (e) {} typeof JSON.stringify"))
    }

    @Test fun pluginsDontShareGlobals() {
        Sandbox.run(2_000) { cx ->
            val a = scope(cx)
            val b = scope(cx)
            cx.evaluateString(a, "var stolen = 'from a'; try { Array.prototype.spy = 1 } catch (e) {}", "a", 1, null)
            assertEquals("undefined", Context.toString(cx.evaluateString(b, "typeof stolen", "b", 1, null)))
            assertEquals("undefined", Context.toString(cx.evaluateString(b, "typeof [].spy", "b", 1, null)))
        }
    }

    @Test fun endlessLoopsAndTrapsAreStopped() {
        for (js in listOf(
            "while (true) {}",
            "try { while (true) {} } catch (e) {} finally { while (true) {} }",
            "function f() { try { f() } finally { while (true) {} } } f()",
            "take({ get a() { while (true) {} } })",
        )) {
            val e = runCatching { eval(js, 150) }.exceptionOrNull()
            assertTrue("$js should be stopped, got $e", e is PluginStopped || e is StackOverflowError || e is org.mozilla.javascript.EvaluatorException)
        }
    }

    @Test fun deepRecursionIsStopped() {
        val e = runCatching { eval("function f(n) { return f(n + 1) } f(0)") }.exceptionOrNull()
        assertTrue("got $e", e != null)
    }

    @Test fun hugeValuesAreCut() {
        eval("var a = []; a[9999] = 1; var b = []; for (var i = 0; i < 10000; i++) b.push(a); take(b); 'ok'", 5_000)
        val outer = lastArg as List<*>
        val total = outer.sumOf { (it as? List<*>)?.size ?: 0 }
        assertTrue("copied $total values", total <= 50_000)
    }

    @Test fun toJsNeverWrapsJavaObjects() {
        Sandbox.run(1_000) { cx ->
            val s = Sandbox.newScope(cx)
            assertNull(Sandbox.toJs(cx, s, vault))
            assertNull(Sandbox.toJs(cx, s, Thread.currentThread()))
            assertNull(Sandbox.toJs(cx, s, java.io.File("/")))
            val m = Sandbox.toJs(cx, s, mapOf("v" to vault)) as Scriptable
            assertNull(ScriptableObject.getProperty(m, "v"))
        }
    }
}
