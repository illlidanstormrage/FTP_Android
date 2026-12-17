package com.ftpserver.core

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FtpPermissionsTest {

    @Test
    fun readOnlyPresetDisablesEveryWriteCommand() {
        val permissions = FtpPermissions.ReadOnlyAccess
        assertTrue(permissions.readOnly)
        assertTrue(permissions.list)
        assertTrue(permissions.download)
        assertFalse(permissions.upload)
        assertFalse(permissions.canOverwrite)
        assertFalse(permissions.deleteFile)
        assertFalse(permissions.createDir)
        assertFalse(permissions.deleteDir)
        assertFalse(permissions.rename)
        assertFalse(permissions.setTime)
    }

    @Test
    fun uploadPresetAllowsUploadButNotDelete() {
        val permissions = FtpPermissions.UploadAccess
        assertFalse(permissions.readOnly)
        assertTrue(permissions.upload)
        assertFalse(permissions.canOverwrite)
        assertTrue(permissions.createDir)
        assertFalse(permissions.deleteFile)
        assertFalse(permissions.deleteDir)
        assertFalse(permissions.rename)
    }

    @Test
    fun fullPresetAllowsEverything() {
        val permissions = FtpPermissions.FullAccess
        assertFalse(permissions.readOnly)
        assertTrue(permissions.canOverwrite)
        assertTrue(permissions.canWriteDirectory)
    }

    @Test
    fun readOnlyIgnoresReadSideFlags() {
        assertTrue(FtpPermissions.ReadOnlyAccess.copy(list = false).readOnly)
        assertTrue(FtpPermissions.ReadOnlyAccess.copy(download = false).readOnly)
    }

    @Test
    fun anySingleWriteFlagBreaksReadOnly() {
        assertFalse(FtpPermissions.ReadOnlyAccess.copy(setTime = true).readOnly)
        assertFalse(FtpPermissions.ReadOnlyAccess.copy(rename = true).readOnly)
        assertFalse(FtpPermissions.ReadOnlyAccess.copy(deleteDir = true).readOnly)
        assertFalse(FtpPermissions.ReadOnlyAccess.copy(overwrite = true).readOnly)
    }

    @Test
    fun overwriteRequiresUpload() {
        assertFalse(FtpPermissions.FullAccess.copy(upload = false).canOverwrite)
        assertFalse(FtpPermissions.FullAccess.copy(overwrite = false).canOverwrite)
        assertTrue(FtpPermissions.FullAccess.canOverwrite)
    }

    @Test
    fun legacyFlagMapsToPresets() {
        assertTrue(FtpPermissions.fromLegacyReadOnly(true).readOnly)
        assertFalse(FtpPermissions.fromLegacyReadOnly(false).readOnly)
    }

    @Test
    fun legacyConfigConstructorStillWorks() {
        val readOnlyConfig = FtpConfig(
            rootDir = File("."),
            port = 2121,
            username = "ftp",
            password = "ftp",
            allowAnonymous = false,
            readOnly = true,
            maxConnections = 4,
        )
        assertTrue(readOnlyConfig.permissions.readOnly)
        assertTrue(readOnlyConfig.permissions.download)

        val writableConfig = FtpConfig(rootDir = File("."), port = 2121, readOnly = false)
        assertFalse(writableConfig.permissions.readOnly)
        assertTrue(writableConfig.permissions.canOverwrite)
    }
}
