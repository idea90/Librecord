package io.github.idea90.cordial

import io.github.idea90.cordial.data.Channel
import io.github.idea90.cordial.data.Guild
import io.github.idea90.cordial.data.Overwrite
import io.github.idea90.cordial.data.Permissions
import io.github.idea90.cordial.data.Role
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionsTest {
    private val view = Permissions.VIEW_CHANNEL
    private val everyone = Role("g", "@everyone", view or Permissions.SEND_MESSAGES, 0, 0)
    private val mod = Role("mod", "Mod", 0, 1, 0)
    private val admin = Role("adm", "Admin", Permissions.ADMINISTRATOR, 2, 0)

    private fun guild(myRoles: List<String>?, owner: String = "owner") =
        Guild("g", "Server", null, owner, listOf(everyone, mod, admin), emptyList(), myRoles)

    private fun channel(vararg o: Overwrite) = Channel("c", "g", 0, "chat", overwrites = o.toList())

    @Test fun openChannel() {
        assertTrue(Permissions.canView(guild(emptyList()), channel(), "me"))
    }

    @Test fun hiddenFromEveryone() {
        val c = channel(Overwrite("g", 0, 0, view))
        assertFalse(Permissions.canView(guild(emptyList()), c, "me"))
    }

    @Test fun roleCanSeeHidden() {
        val c = channel(Overwrite("g", 0, 0, view), Overwrite("mod", 0, view, 0))
        assertTrue(Permissions.canView(guild(listOf("mod")), c, "me"))
        assertFalse(Permissions.canView(guild(emptyList()), c, "me"))
    }

    @Test fun memberDenyWins() {
        val c = channel(Overwrite("mod", 0, view, 0), Overwrite("me", 1, 0, view))
        assertFalse(Permissions.canView(guild(listOf("mod")), c, "me"))
    }

    @Test fun adminAndOwnerSeeAll() {
        val c = channel(Overwrite("g", 0, 0, view))
        assertTrue(Permissions.canView(guild(listOf("adm")), c, "me"))
        assertTrue(Permissions.canView(guild(emptyList(), owner = "me"), c, "me"))
    }

    @Test fun unknownRolesShowAll() {
        val c = channel(Overwrite("g", 0, 0, view))
        assertTrue(Permissions.canView(guild(null), c, "me"))
    }
}
