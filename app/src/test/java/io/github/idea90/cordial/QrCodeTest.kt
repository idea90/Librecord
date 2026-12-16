package io.github.idea90.cordial

import io.github.idea90.cordial.net.QrCode
import org.junit.Assert.assertEquals
import org.junit.Test

class QrCodeTest {
    @Test
    fun picksTheSmallestVersion() {
        val q = QrCode.encode("https://discord.com/ra/" + "a".repeat(43))
        assertEquals(5, q.version)
        assertEquals(37, q.size)
        // Finder pattern corners are dark, the separator next to them is light.
        assertEquals(true, q.get(0, 0))
        assertEquals(false, q.get(7, 0))
        assertEquals(true, q.get(q.size - 1, 0))
        assertEquals(true, q.get(0, q.size - 1))
        // The always-dark module.
        assertEquals(true, q.get(8, q.size - 8))
    }
}
