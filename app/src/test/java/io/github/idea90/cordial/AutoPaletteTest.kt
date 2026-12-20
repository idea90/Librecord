package io.github.idea90.cordial

import io.github.idea90.cordial.ui.AutoPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPaletteTest {
    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun ignoresTransparentPixelsAndReturnsNullWhenEmpty() {
        val pixels = IntArray(16) { argb(0, 255, 0, 0) }
        assertNull(AutoPalette.dominantColor(pixels))
    }

    @Test
    fun prefersVibrantDominantColorOverDarkBackground() {
        val pixels = IntArray(100) { i ->
            when {
                i < 70 -> argb(255, 18, 20, 24)     // dark background
                i < 95 -> argb(255, 40, 200, 110)   // dominant vibrant green
                else -> argb(255, 240, 60, 60)      // small red accent
            }
        }
        val color = AutoPalette.dominantColor(pixels)
        assertEquals(0x28C86E, color)
    }

    @Test
    fun picksMajorityHueBetweenTwoVibrantColors() {
        val pixels = IntArray(30) { i ->
            if (i < 20) argb(255, 255, 100, 40) else argb(255, 50, 120, 255)
        }
        val color = AutoPalette.dominantColor(pixels)
        assertNotNull(color)
        val r = (color!! ushr 16) and 0xFF
        val b = color and 0xFF
        assertTrue("expected orange-dominant color, got #${color.toString(16)}", r > b)
    }

    @Test
    fun fallsBackToGrayscaleAverageWhenNoSaturatedPixels() {
        val pixels = IntArray(10) { argb(255, 120, 120, 120) }
        assertEquals(0x787878, AutoPalette.dominantColor(pixels))
    }
}
