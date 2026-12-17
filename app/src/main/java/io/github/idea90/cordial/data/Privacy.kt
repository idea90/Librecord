package io.github.idea90.cordial.data

import java.io.ByteArrayOutputStream

/**
 * The privacy and safety settings Librecord shows, read from and written to Discord's settings protobuf
 * (PreloadedUserSettings). Discord replaces a whole top-level section on every change, so a change is made
 * to the latest copy of that section with everything else in it kept as it was.
 */
data class Privacy(
    /** Turn off DMs from members of servers you join from now on. */
    val newServersRestricted: Boolean,
    /** Servers whose members can't DM you. */
    val restrictedGuilds: Set<String>,
    /** Who can send friend requests: [MUTUAL_FRIENDS], [MUTUAL_GUILDS], [EVERYONE]. */
    val friendSources: Int,
    /** 1 off, 2 from non-friends, 3 everyone. */
    val spamFilter: Int,
    /** Sensitive media in servers, from friends, from others: 1 show, 2 blur, 3 block. */
    val mediaServers: Int,
    val mediaFriends: Int,
    val mediaOthers: Int,
) {
    companion object {
        const val MUTUAL_FRIENDS = 1 shl 1
        const val MUTUAL_GUILDS = 1 shl 2
        const val EVERYONE = 1 shl 3
        const val ALL = MUTUAL_FRIENDS or MUTUAL_GUILDS or EVERYONE

        private const val TEXT = 6
        private const val PRIVACY = 8

        fun read(settings: ByteArray): Privacy {
            val p = ProtoEdit.sub(settings, PRIVACY) ?: ByteArray(0)
            val t = ProtoEdit.sub(settings, TEXT) ?: ByteArray(0)
            val media = ProtoEdit.sub(t, 29) ?: ByteArray(0)
            return Privacy(
                newServersRestricted = ProtoEdit.varint(p, 4) == 1L,
                restrictedGuilds = ProtoEdit.fixed64s(p, 3).mapTo(LinkedHashSet()) { java.lang.Long.toUnsignedString(it) },
                friendSources = ProtoEdit.sub(p, 11)?.let { (ProtoEdit.varint(it, 1) ?: 0L).toInt() } ?: ALL,
                spamFilter = (ProtoEdit.varint(t, 27) ?: 0L).toInt().takeIf { it in 1..3 } ?: 2,
                mediaServers = (ProtoEdit.varint(media, 1) ?: 0L).toInt().takeIf { it in 1..3 } ?: 1,
                mediaFriends = (ProtoEdit.varint(media, 2) ?: 0L).toInt().takeIf { it in 1..3 } ?: 1,
                mediaOthers = (ProtoEdit.varint(media, 3) ?: 0L).toInt().takeIf { it in 1..3 } ?: 3,
            )
        }

        /**
         * The changed sections of [want] against what [settings] holds, ready to send; null when nothing changed.
         */
        fun patch(settings: ByteArray, want: Privacy): ByteArray? {
            val have = read(settings)
            val out = ByteArrayOutputStream()
            if (have.newServersRestricted != want.newServersRestricted || have.restrictedGuilds != want.restrictedGuilds ||
                have.friendSources != want.friendSources
            ) {
                var p = ProtoEdit.sub(settings, PRIVACY) ?: ByteArray(0)
                p = ProtoEdit.put(p, 4, if (want.newServersRestricted) ProtoEdit.varintField(4, 1) else null)
                p = ProtoEdit.put(p, 3, want.restrictedGuilds.takeIf { it.isNotEmpty() }?.let { ids ->
                    val packed = ByteArrayOutputStream()
                    for (id in ids) ProtoEdit.writeFixed64(packed, java.lang.Long.parseUnsignedLong(id))
                    ProtoEdit.lenField(3, packed.toByteArray())
                })
                // Unset means everyone; a wrapper holding 0 means nobody.
                p = ProtoEdit.put(
                    p, 11,
                    if (want.friendSources == ALL) null
                    else ProtoEdit.lenField(11, if (want.friendSources == 0) ByteArray(0) else ProtoEdit.varintField(1, want.friendSources.toLong())),
                )
                out.write(ProtoEdit.lenField(PRIVACY, p))
            }
            if (have.spamFilter != want.spamFilter || have.mediaServers != want.mediaServers ||
                have.mediaFriends != want.mediaFriends || have.mediaOthers != want.mediaOthers
            ) {
                var t = ProtoEdit.sub(settings, TEXT) ?: ByteArray(0)
                t = ProtoEdit.put(t, 27, ProtoEdit.varintField(27, want.spamFilter.toLong()))
                var media = ProtoEdit.sub(t, 29) ?: ByteArray(0)
                media = ProtoEdit.put(media, 1, ProtoEdit.varintField(1, want.mediaServers.toLong()))
                media = ProtoEdit.put(media, 2, ProtoEdit.varintField(2, want.mediaFriends.toLong()))
                media = ProtoEdit.put(media, 3, ProtoEdit.varintField(3, want.mediaOthers.toLong()))
                t = ProtoEdit.put(t, 29, ProtoEdit.lenField(29, media))
                out.write(ProtoEdit.lenField(TEXT, t))
            }
            return out.toByteArray().takeIf { it.isNotEmpty() }
        }
    }
}

/** Small protobuf editing: find, replace and add fields in an encoded message without knowing all of it. */
object ProtoEdit {
    private class Entry(val field: Int, val wire: Int, val start: Int, val valueStart: Int, val end: Int)

    private fun entries(b: ByteArray): List<Entry> {
        val out = ArrayList<Entry>()
        var pos = 0
        fun varintAt(): Long {
            var shift = 0
            var v = 0L
            while (pos < b.size) {
                val x = b[pos++].toInt() and 0xff
                v = v or ((x and 0x7f).toLong() shl shift)
                if (x and 0x80 == 0) break
                shift += 7
            }
            return v
        }
        while (pos < b.size) {
            val start = pos
            val key = varintAt()
            val field = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            val valueStart = pos
            when (wire) {
                0 -> varintAt()
                1 -> pos += 8
                2 -> { val len = varintAt().toInt(); pos += len }
                5 -> pos += 4
                else -> return out // Groups or garbage: stop rather than misread.
            }
            if (pos > b.size) return out
            out.add(Entry(field, wire, start, valueStart, pos))
        }
        return out
    }

    private fun readVarint(b: ByteArray, from: Int): Pair<Long, Int> {
        var pos = from
        var shift = 0
        var v = 0L
        while (pos < b.size) {
            val x = b[pos++].toInt() and 0xff
            v = v or ((x and 0x7f).toLong() shl shift)
            if (x and 0x80 == 0) break
            shift += 7
        }
        return v to pos
    }

    /** The payload of the last length-delimited [field], as protobuf merges repeated messages. */
    fun sub(b: ByteArray, field: Int): ByteArray? {
        val e = entries(b).lastOrNull { it.field == field && it.wire == 2 } ?: return null
        val (len, from) = readVarint(b, e.valueStart)
        return b.copyOfRange(from, from + len.toInt())
    }

    fun varint(b: ByteArray, field: Int): Long? {
        val e = entries(b).lastOrNull { it.field == field && it.wire == 0 } ?: return null
        return readVarint(b, e.valueStart).first
    }

    /** A repeated fixed64, packed or not. */
    fun fixed64s(b: ByteArray, field: Int): List<Long> {
        val out = ArrayList<Long>()
        for (e in entries(b)) {
            if (e.field != field) continue
            if (e.wire == 1) out.add(fixed64At(b, e.valueStart))
            else if (e.wire == 2) {
                val (len, from) = readVarint(b, e.valueStart)
                var p = from
                while (p + 8 <= from + len) { out.add(fixed64At(b, p)); p += 8 }
            }
        }
        return out
    }

    private fun fixed64At(b: ByteArray, at: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = v or ((b[at + i].toLong() and 0xff) shl (8 * i))
        return v
    }

    /** [b] with every [field] taken out and [entry] (a whole encoded field, or nothing) added at the end. */
    fun put(b: ByteArray, field: Int, entry: ByteArray?): ByteArray {
        val out = ByteArrayOutputStream()
        for (e in entries(b)) if (e.field != field) out.write(b, e.start, e.end - e.start)
        entry?.let { out.write(it) }
        return out.toByteArray()
    }

    fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            if (v and 0x7fL.inv() == 0L) { out.write(v.toInt()); return }
            out.write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
    }

    fun writeFixed64(out: ByteArrayOutputStream, value: Long) {
        for (i in 0 until 8) out.write(((value ushr (8 * i)) and 0xff).toInt())
    }

    fun varintField(field: Int, value: Long): ByteArray = ByteArrayOutputStream().also {
        writeVarint(it, (field.toLong() shl 3) or 0L)
        writeVarint(it, value)
    }.toByteArray()

    fun lenField(field: Int, payload: ByteArray): ByteArray = ByteArrayOutputStream().also {
        writeVarint(it, (field.toLong() shl 3) or 2L)
        writeVarint(it, payload.size.toLong())
        it.write(payload)
    }.toByteArray()
}
