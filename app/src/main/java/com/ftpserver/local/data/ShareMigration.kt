package com.ftpserver.local.data

import com.ftpserver.core.FtpPermissions
import java.util.UUID

data class LegacySettings(
    val port: Int = ShareProfile.DEFAULT_PORT,
    val username: String = "ftp",
    val password: String = "",
    val anonymous: Boolean = false,
    val readOnly: Boolean = false,
    val rootPath: String = "",
)

object ShareMigration {

    fun fromLegacy(legacy: LegacySettings, fallbackRoot: String): ShareProfile = ShareProfile(
        id = UUID.randomUUID().toString(),
        name = "共享 1",
        enabled = true,
        port = legacy.port.takeIf { it in ShareProfile.MIN_PORT..ShareProfile.MAX_PORT }
            ?: ShareProfile.DEFAULT_PORT,
        username = legacy.username.ifBlank { "ftp" },
        password = legacy.password.ifBlank { ShareProfile.randomPassword() },
        anonymous = legacy.anonymous,
        rootPath = legacy.rootPath.ifBlank { fallbackRoot },
        permissions = FtpPermissions.fromLegacyReadOnly(legacy.readOnly),
        maxConnections = ShareProfile.DEFAULT_CONNECTIONS,
    )
}
