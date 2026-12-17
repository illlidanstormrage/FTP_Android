package com.ftpserver.local.data

import com.ftpserver.core.FtpPermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareCodecTest {

    @Test
    fun roundTripKeepsEveryField() {
        val profile = ShareProfile(
            id = "abc",
            name = "照片备份",
            enabled = false,
            port = 2222,
            username = "alice",
            password = "s3cret",
            anonymous = true,
            rootPath = "/sdcard/DCIM",
            permissions = FtpPermissions.ReadOnlyAccess.copy(download = false),
            maxConnections = 3,
        )

        val decoded = ShareCodec.decode(ShareCodec.encode(listOf(profile)))

        assertEquals(listOf(profile), decoded)
    }

    @Test
    fun emptyListSurvivesRoundTrip() {
        assertEquals(emptyList<ShareProfile>(), ShareCodec.decode(ShareCodec.encode(emptyList())))
    }

    @Test
    fun unknownVersionIsRejected() {
        assertNull(ShareCodec.decode("""{"version":1,"profiles":[]}"""))
        assertNull(ShareCodec.decode("""{"profiles":[]}"""))
    }

    @Test
    fun malformedJsonIsRejected() {
        assertNull(ShareCodec.decode("not json at all"))
        assertNull(ShareCodec.decode(null))
        assertNull(ShareCodec.decode(""))
    }

    @Test
    fun missingFieldsFallBackToDefaults() {
        val decoded = ShareCodec.decode("""{"version":2,"profiles":[{"id":"x"}]}""")

        assertEquals(1, decoded?.size)
        val profile = decoded!!.single()
        assertEquals(ShareProfile.DEFAULT_PORT, profile.port)
        assertEquals("ftp", profile.username)
        assertEquals(ShareProfile.DEFAULT_CONNECTIONS, profile.maxConnections)
        assertTrue(profile.enabled)
        assertEquals(FtpPermissions.FullAccess, profile.permissions)
    }

    @Test
    fun entriesWithoutIdAreSkipped() {
        val decoded = ShareCodec.decode(
            """{"version":2,"profiles":[{"port":2121},{"id":"keep","port":2122}]}""",
        )

        assertEquals(listOf("keep"), decoded?.map { it.id })
    }

    @Test
    fun trailingCorruptEntryDoesNotDropTheRest() {
        val raw = """{"version":2,"profiles":[{"id":"a","port":2121},{"port":2122}]}"""

        val decoded = ShareCodec.decode(raw)

        assertEquals(listOf("a"), decoded?.map { it.id })
    }
}
