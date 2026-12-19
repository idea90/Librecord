package io.github.idea90.cordial

import io.github.idea90.cordial.data.BuiltInPlugins
import io.github.idea90.cordial.data.BuiltInThemes
import io.github.idea90.cordial.data.PluginException
import io.github.idea90.cordial.data.PluginFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PluginsTest {
    @Test fun builtInsAllParse() {
        assertEquals(6, BuiltInPlugins.all.size)
        assertTrue(BuiltInPlugins.all.all { it.builtIn })
        assertEquals(BuiltInThemes.all.size, BuiltInThemes.all.map { it.id }.toSet().size)
    }

    @Test fun shrugKeepsItsArm() {
        val shortcuts = BuiltInPlugins.all.first { it.id == "librecord.text-shortcuts" }.replacements
        // Discord markdown needs the backslash and underscores escaped to show ¯\_(ツ)_/¯.
        assertEquals("¯\\\\\\_(ツ)\\_/¯", PluginFormat.applyReplacements(":shrug:", shortcuts))
    }

    @Test fun replacementsSkipCode() {
        val r = listOf(":wave:" to "👋")
        assertEquals("hi 👋 `:wave:` and ```\n:wave:\n``` 👋", PluginFormat.applyReplacements("hi :wave: `:wave:` and ```\n:wave:\n``` :wave:", r))
        assertEquals("unclosed ` 👋", PluginFormat.applyReplacements("unclosed ` :wave:", r))
    }

    @Test fun longestShortcutWins() {
        val p = PluginFormat.parse("""{"librecord":1,"id":"x","name":"X","replacements":{":a:":"1",":ab:":"2"}}""")
        assertEquals("2 1", PluginFormat.applyReplacements(":ab: :a:", p.replacements))
    }

    @Test fun themeColorsAndDefaults() {
        val p = PluginFormat.parse(
            """{"librecord":1,"id":"Pack","name":"Pack","themes":[{"name":"Sun Set","background":"#fff","primary":"FF8800"}]}"""
        )
        assertEquals("pack", p.id)
        val t = p.themes.single()
        assertEquals("pack/sun-set", t.id)
        assertEquals(0xFFFFFFFF.toInt(), t.background)
        assertEquals(0xFFFF8800.toInt(), t.primary)
        assertFalse(t.dark)
        assertNull(t.card)
    }

    @Test fun lookIsCheckedAndClamped() {
        val p = PluginFormat.parse(
            """{"librecord":1,"id":"l","name":"L","look":{"font":"comic","roundness":9,"messageStyle":"BUBBLES","avatarSize":10}}"""
        )
        assertNull(p.look.font)
        assertEquals(2f, p.look.roundness)
        assertEquals("bubbles", p.look.messageStyle)
        assertEquals(28, p.look.avatarSize)
    }

    @Test fun roundTrip() {
        for (p in BuiltInPlugins.all) {
            val again = PluginFormat.parse(PluginFormat.toJson(p), builtIn = true)
            assertEquals(p, again)
        }
    }

    @Test fun badPluginsSayWhy() {
        for (bad in listOf("not json", "{}", """{"librecord":1,"id":"bad id!","name":"x"}""", """{"librecord":99,"id":"a","name":"b"}""",
            """{"librecord":1,"id":"a","name":"b","themes":[{"name":"t","background":"blue","primary":"#000"}]}""")) {
            try {
                PluginFormat.parse(bad)
                fail("should not parse: $bad")
            } catch (e: PluginException) {
                assertTrue(e.message!!.isNotEmpty())
            }
        }
    }
}
