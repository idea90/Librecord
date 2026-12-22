package io.github.idea90.cordial.voice

/** Splits H.264 frames into RTP payloads (RFC 6184, packetization-mode 1). */
object H264Rtp {
    /** Biggest payload per packet, leaving room for headers and encryption in a normal internet packet. */
    const val MTU = 1150

    /** Start and end of each NAL unit in an Annex B [frame], start codes left out. */
    fun units(frame: ByteArray): List<IntRange> {
        val starts = ArrayList<Int>()
        var i = 0
        while (i + 3 < frame.size) {
            if (frame[i].toInt() == 0 && frame[i + 1].toInt() == 0 && frame[i + 2].toInt() == 1) {
                starts.add(i + 3)
                i += 3
            } else i++
        }
        return starts.mapIndexed { n, s ->
            val next = starts.getOrNull(n + 1)
            val end = when {
                next == null -> frame.size
                // The next start code is 4 bytes long when another zero comes before it.
                next - 4 >= s && frame[next - 4].toInt() == 0 -> next - 4
                else -> next - 3
            }
            s until end
        }.filter { !it.isEmpty() }
    }

    /** The payloads to send for [frame], in order. The last one gets the RTP marker bit. */
    fun payloads(frame: ByteArray, mtu: Int = MTU): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        for (u in units(frame)) {
            val size = u.last - u.first + 1
            if (size <= mtu) { out.add(frame.copyOfRange(u.first, u.last + 1)); continue }
            // Too big for one packet: FU-A pieces, each with a 2-byte header in place of the NAL's own.
            val head = frame[u.first].toInt() and 0xFF
            var at = u.first + 1
            while (at <= u.last) {
                val n = minOf(mtu - 2, u.last + 1 - at)
                val p = ByteArray(n + 2)
                p[0] = ((head and 0xE0) or 28).toByte()
                p[1] = ((head and 0x1F) or (if (at == u.first + 1) 0x80 else 0) or (if (at + n > u.last) 0x40 else 0)).toByte()
                frame.copyInto(p, 2, at, at + n)
                out.add(p)
                at += n
            }
        }
        return out
    }
}
