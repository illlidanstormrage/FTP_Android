package com.ftpserver.local.data

import com.ftpserver.core.FtpPermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShareConfigTest {

    private val profile = ShareProfile(
        id = "share-1",
        name = "照片备份",
        port = 2333,
        username = "backup",
        password = "s3cret",
        anonymous = true,
        rootPath = "/sdcard/DCIM",
        permissions = FtpPermissions.ReadOnlyAccess,
        maxConnections = 4,
    )

    @Test
    fun mapsEveryFieldToCoreConfig() {
        val root = File("/sdcard/DCIM")
        val config = ShareConfig.toFtpConfig(profile, root)

        assertEquals(root, config.rootDir)
        assertEquals(2333, config.port)
        assertEquals("backup", config.username)
        assertEquals("s3cret", config.password)
        assertTrue(config.allowAnonymous)
        assertEquals(4, config.maxConnections)
        assertEquals(FtpPermissions.ReadOnlyAccess, config.permissions)
        assertTrue(config.permissions.readOnly)
    }

    @Test
    fun uploadOnlyProfileStaysWritable() {
        val permissions = FtpPermissions(
            upload = true,
            overwrite = false,
            deleteFile = false,
            createDir = false,
            deleteDir = false,
            rename = false,
            setTime = false,
        )
        val config = ShareConfig.toFtpConfig(profile.copy(permissions = permissions), File("/tmp"))
        assertFalse(config.permissions.readOnly)
        assertTrue(config.permissions.upload)
        assertFalse(config.permissions.deleteFile)
    }

    @Test
    fun blankPasswordNeverBecomesEmptyCredential() {
        val config = ShareConfig.toFtpConfig(profile.copy(password = ""), File("/tmp"))
        assertTrue(config.password.isNotEmpty())
    }
}
