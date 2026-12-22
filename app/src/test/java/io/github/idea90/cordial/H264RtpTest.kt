package io.github.idea90.cordial

import io.github.idea90.cordial.voice.H264Rtp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class H264RtpTest {
    private val sps = byteArrayOf(0x67, 1, 2, 3)
    private val pps = byteArrayOf(0x68, 4)
    private val idr = ByteArray(5000) { if (it == 0) 0x65 else (it % 250 + 2).toByte() }

    /** What a receiver does: puts FU-A pieces back together. */
    private fun rebuild(payloads: List<ByteArray>): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var part = ByteArray(0)
        for (p in payloads) {
            if (p[0].toInt() and 0x1F != 28) { out.add(p); continue }
            val fu = p[1].toInt()
            if (fu and 0x80 != 0) part = byteArrayOf(((p[0].toInt() and 0xE0) or (fu and 0x1F)).toByte())
            part += p.copyOfRange(2, p.size)
            if (fu and 0x40 != 0) out.add(part)
        }
        return out
    }

    @Test fun splitsAndRebuilds() {
        val long = byteArrayOf(0, 0, 0, 1)
        val short = byteArrayOf(0, 0, 1)
        val payloads = H264Rtp.payloads(long + sps + short + pps + long + idr, mtu = 1000)
        assert(payloads.all { it.size <= 1000 })
        val back = rebuild(payloads)
        assertEquals(3, back.size)
        assertArrayEquals(sps, back[0]); assertArrayEquals(pps, back[1]); assertArrayEquals(idr, back[2])
    }

    @Test fun exactFitAndEmpty() {
        assertEquals(1, H264Rtp.payloads(byteArrayOf(0, 0, 1) + ByteArray(100) { 7 }, mtu = 100).size)
        assertEquals(2, H264Rtp.payloads(byteArrayOf(0, 0, 1) + ByteArray(101) { 7 }, mtu = 100).size)
        assertEquals(0, H264Rtp.payloads(ByteArray(0)).size)
    }
}
