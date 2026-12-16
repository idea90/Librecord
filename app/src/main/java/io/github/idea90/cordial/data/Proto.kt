package io.github.idea90.cordial.data

/**
 * Reads the server folders out of Discord's settings, which come as protobuf
 * (PreloadedUserSettings, field 14 guild_folders). Only what Librecord needs is read.
 */
object Proto {
    class Reader(private val b: ByteArray, private var pos: Int = 0, private val end: Int = b.size) {
        val done get() = pos >= end

        fun varint(): Long {
            var shift = 0
            var out = 0L
            while (pos < end) {
                val x = b[pos++].toInt() and 0xff
                out = out or ((x and 0x7f).toLong() shl shift)
                if (x and 0x80 == 0) return out
                shift += 7
            }
            return out
        }

        fun fixed64(): Long {
            var out = 0L
            for (i in 0 until 8) out = out or ((b[pos + i].toLong() and 0xff) shl (8 * i))
            pos += 8
            return out
        }

        fun bytes(): Reader {
            val len = varint().toInt()
            val r = Reader(b, pos, pos + len)
            pos += len
            return r
        }

        fun string(): String {
            val len = varint().toInt()
            val s = String(b, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> pos += varint().toInt()
                5 -> pos += 4
                else -> pos = end
            }
        }
    }

    data class RawFolder(val id: Long?, val name: String?, val color: Long?, val guildIds: List<String>)

    /** The folders in order, with single servers as folders without an id. */
    fun guildFolders(settings: ByteArray): List<RawFolder> {
        val r = Reader(settings)
        val out = ArrayList<RawFolder>()
        while (!r.done) {
            val key = r.varint()
            val field = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            if (field == 14 && wire == 2) {
                val gf = r.bytes()
                while (!gf.done) {
                    val k = gf.varint()
                    val f = (k ushr 3).toInt()
                    val w = (k and 7).toInt()
                    if (f == 1 && w == 2) out.add(folder(gf.bytes())) else gf.skip(w)
                }
            } else {
                r.skip(wire)
            }
        }
        return out
    }

    private fun folder(r: Reader): RawFolder {
        val ids = ArrayList<String>()
        var id: Long? = null
        var name: String? = null
        var color: Long? = null
        while (!r.done) {
            val k = r.varint()
            val f = (k ushr 3).toInt()
            val w = (k and 7).toInt()
            when {
                f == 1 && w == 2 -> {
                    val p = r.bytes()
                    while (!p.done) ids.add(java.lang.Long.toUnsignedString(p.fixed64()))
                }
                f == 1 && w == 1 -> ids.add(java.lang.Long.toUnsignedString(r.fixed64()))
                f == 2 && w == 2 -> id = wrapped(r.bytes())?.toLongOrNull()
                f == 3 && w == 2 -> name = wrappedString(r.bytes())
                f == 4 && w == 2 -> color = wrapped(r.bytes())?.toLongOrNull()
                else -> r.skip(w)
            }
        }
        return RawFolder(id, name, color, ids)
    }

    /** Reads google.protobuf.Int64Value / UInt64Value. */
    private fun wrapped(r: Reader): String? {
        var v: Long? = null
        while (!r.done) {
            val k = r.varint()
            if ((k ushr 3).toInt() == 1 && (k and 7).toInt() == 0) v = r.varint() else r.skip((k and 7).toInt())
        }
        return v?.toString()
    }

    private fun wrappedString(r: Reader): String? {
        var v: String? = null
        while (!r.done) {
            val k = r.varint()
            if ((k ushr 3).toInt() == 1 && (k and 7).toInt() == 2) v = r.string() else r.skip((k and 7).toInt())
        }
        return v
    }
}
