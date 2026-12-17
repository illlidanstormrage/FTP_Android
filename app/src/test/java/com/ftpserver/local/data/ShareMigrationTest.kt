package com.ftpserver.local.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareMigrationTest {

    private val legacyRoot = "/sdcard"

    @Test
    fun readOnlyLegacyBecomesReadOnlyProfile() {
        val profile = ShareMigration.fromLegacy(
            LegacySettings(port = 2121, username = "ftp", password = "secret", readOnly = true),
            legacyRoot,
        )

        assertTrue(profile.permissions.readOnly)
        assertTrue(profile.permissions.download)
        assertTrue(profile.permissions.list)
        assertFalse(profile.permissions.upload)
        assertTrue(profile.enabled)
        assertTrue(profile.id.isNotBlank())
    }

    @Test
    fun writableLegacyBecomesFullAccessProfile() {
        val profile = ShareMigration.fromLegacy(
            LegacySettings(port = 2121, username = "ftp", password = "secret", readOnly = false),
            legacyRoot,
        )

        assertFalse(profile.permissions.readOnly)
        assertTrue(profile.permissions.canOverwrite)
    }

    @Test
    fun credentialsAndPortArePreserved() {
        val profile = ShareMigration.fromLegacy(
            LegacySettings(
                port = 2323,
                username = "alice",
                password = "hunter2",
                anonymous = true,
                readOnly = false,
                rootPath = "/sdcard/Movies",
            ),
            legacyRoot,
        )

        assertEquals(2323, profile.port)
        assertEquals("alice", profile.username)
        assertEquals("hunter2", profile.password)
        assertTrue(profile.anonymous)
        assertEquals("/sdcard/Movies", profile.rootPath)
    }

    @Test
    fun blankPasswordGetsGenerated() {
        val profile = ShareMigration.fromLegacy(LegacySettings(password = ""), legacyRoot)

        assertNotEquals("", profile.password)
        assertEquals(6, profile.password.length)
    }

    @Test
    fun blankRootFallsBackToDefault() {
        val profile = ShareMigration.fromLegacy(LegacySettings(rootPath = ""), legacyRoot)

        assertEquals(legacyRoot, profile.rootPath)
    }

    @Test
    fun outOfRangePortFallsBackToDefault() {
        assertEquals(
            ShareProfile.DEFAULT_PORT,
            ShareMigration.fromLegacy(LegacySettings(port = 21), legacyRoot).port,
        )
        assertEquals(
            ShareProfile.DEFAULT_PORT,
            ShareMigration.fromLegacy(LegacySettings(port = 70000), legacyRoot).port,
        )
    }

    @Test
    fun blankUsernameFallsBackToFtp() {
        val profile = ShareMigration.fromLegacy(LegacySettings(username = "  "), legacyRoot)

        assertEquals("ftp", profile.username)
    }
}
