package com.ftpserver.local.data

import com.ftpserver.core.FtpPermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareProfileTest {

    private fun profile(
        id: String = "a",
        port: Int = 2121,
        password: String = "secret",
        anonymous: Boolean = false,
        root: String = "/sdcard",
        maxConnections: Int = 8,
    ) = ShareProfile(
        id = id,
        name = "共享",
        port = port,
        password = password,
        anonymous = anonymous,
        rootPath = root,
        maxConnections = maxConnections,
    )

    @Test
    fun validProfileHasNoIssue() {
        assertNull(profile().issue(emptyList()))
    }

    @Test
    fun duplicatePortIsRejected() {
        val other = profile(id = "b", port = 2222)
        assertEquals(ShareIssue.PortConflict, profile(port = 2222).issue(listOf(other)))
    }

    @Test
    fun sameProfileDoesNotConflictWithItself() {
        val existing = profile(id = "a", port = 2222)
        assertNull(existing.copy(name = "改名").issue(listOf(existing)))
    }

    @Test
    fun portRangeIsEnforced() {
        assertEquals(ShareIssue.PortRange, profile(port = 21).issue(emptyList()))
        assertEquals(ShareIssue.PortRange, profile(port = 70_000).issue(emptyList()))
    }

    @Test
    fun blankPasswordIsRejectedUnlessAnonymous() {
        assertEquals(ShareIssue.PasswordBlank, profile(password = "").issue(emptyList()))
        assertNull(profile(password = "", anonymous = true).issue(emptyList()))
    }

    @Test
    fun blankUsernameAndRootAreRejected() {
        assertEquals(ShareIssue.UsernameBlank, profile().copy(username = " ").issue(emptyList()))
        assertEquals(ShareIssue.RootBlank, profile().copy(rootPath = "").issue(emptyList()))
    }

    @Test
    fun connectionRangeIsEnforced() {
        assertEquals(ShareIssue.ConnectionsRange, profile(maxConnections = 0).issue(emptyList()))
        assertEquals(ShareIssue.ConnectionsRange, profile(maxConnections = 64).issue(emptyList()))
    }

    @Test
    fun createPicksFirstFreePortAndRandomPassword() {
        val first = ShareProfile.create(emptyList(), "/sdcard")
        assertEquals(ShareProfile.DEFAULT_PORT, first.port)
        assertEquals(6, first.password.length)

        val second = ShareProfile.create(listOf(first), "/sdcard")
        assertEquals(ShareProfile.DEFAULT_PORT + 1, second.port)
        assertNotEquals(first.id, second.id)
    }

    @Test
    fun createSkipsOccupiedPorts() {
        val occupied = (0..3).map { profile(id = "p$it", port = 2121 + it) }
        assertEquals(2125, ShareProfile.freePort(occupied))
    }

    @Test
    fun blankNameIsRejected() {
        assertEquals(ShareIssue.NameBlank, profile().copy(name = "").issue(emptyList()))
    }

    @Test
    fun readOnlyPermissionsDoNotBlockSaving() {
        val readOnlyProfile = profile().copy(permissions = FtpPermissions.ReadOnlyAccess)
        assertNull(readOnlyProfile.issue(emptyList()))
    }
}
