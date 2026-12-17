package com.ftpserver.local.data

import com.ftpserver.core.FtpConfig
import java.io.File

object ShareConfig {

    fun rootOf(profile: ShareProfile): File =
        File(profile.rootPath.ifBlank { ShareStore.defaultRoot() })

    fun toFtpConfig(profile: ShareProfile, root: File): FtpConfig = FtpConfig(
        rootDir = root,
        port = profile.port,
        username = profile.username,
        password = profile.password.ifBlank { ShareProfile.randomPassword() },
        allowAnonymous = profile.anonymous,
        permissions = profile.permissions,
        maxConnections = profile.maxConnections,
    )
}
