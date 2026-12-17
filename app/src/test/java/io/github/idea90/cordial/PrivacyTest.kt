package io.github.idea90.cordial

import io.github.idea90.cordial.data.Privacy
import io.github.idea90.cordial.data.ProtoEdit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivacyTest {
    // Settings with folders (14), an unknown privacy field (7) and an unknown text field (12) to keep.
    private val folders = ProtoEdit.lenField(14, ProtoEdit.lenField(1, byteArrayOf(1, 2, 3)))
    private val privacy = ProtoEdit.lenField(8, ProtoEdit.varintField(7, 1))
    private val text = ProtoEdit.lenField(6, ProtoEdit.lenField(12, ProtoEdit.varintField(1, 1)))
    private val settings = folders + privacy + text

    @Test fun defaults() {
        val p = Privacy.read(settings)
        assertEquals(false, p.newServersRestricted)
        assertEquals(Privacy.ALL, p.friendSources)
        assertEquals(2, p.spamFilter)
        assertEquals(3, p.mediaOthers)
        assertEquals(1, p.mediaFriends)
    }

    @Test fun nothingChanged() {
        assertNull(Privacy.patch(settings, Privacy.read(settings)))
    }

    @Test fun roundTrip() {
        val want = Privacy.read(settings).copy(
            newServersRestricted = true,
            restrictedGuilds = setOf("1234567890123456789", "18446744073709551615"),
            friendSources = 0,
            spamFilter = 3,
            mediaOthers = 2,
        )
        val patch = Privacy.patch(settings, want)!!
        // Only the two changed sections are sent, not the folders.
        assertNull(ProtoEdit.sub(patch, 14))
        // Unknown fields inside a changed section stay.
        assertEquals(1L, ProtoEdit.varint(ProtoEdit.sub(patch, 8)!!, 7))
        assertArrayEquals(ProtoEdit.varintField(1, 1), ProtoEdit.sub(ProtoEdit.sub(patch, 6)!!, 12))
        // Discord replaces whole sections, so reading the patch gives what was asked.
        assertEquals(want, Privacy.read(folders + patch))
    }

    @Test fun backToEveryone() {
        val none = Privacy.patch(settings, Privacy.read(settings).copy(friendSources = 0))!!
        val all = Privacy.patch(none, Privacy.read(none).copy(friendSources = Privacy.ALL))!!
        assertEquals(Privacy.ALL, Privacy.read(all).friendSources)
        assertNull(ProtoEdit.sub(ProtoEdit.sub(all, 8)!!, 11))
    }
}
