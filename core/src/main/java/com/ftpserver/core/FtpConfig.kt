package com.ftpserver.core

import java.io.File
import java.net.InetAddress

data class FtpConfig(
    val rootDir: File,
    val port: Int = 2121,
    val username: String = "ftp",
    val password: String = "ftp",
    val allowAnonymous: Boolean = false,
    val permissions: FtpPermissions = FtpPermissions.FullAccess,
    val maxConnections: Int = 8,
    val bindAddress: InetAddress? = null,
    val idleTimeoutMs: Int = 300_000,
) {

    constructor(
        rootDir: File,
        port: Int = 2121,
        username: String = "ftp",
        password: String = "ftp",
        allowAnonymous: Boolean = false,
        readOnly: Boolean,
        maxConnections: Int = 8,
        bindAddress: InetAddress? = null,
        idleTimeoutMs: Int = 300_000,
    ) : this(
        rootDir = rootDir,
        port = port,
        username = username,
        password = password,
        allowAnonymous = allowAnonymous,
        permissions = FtpPermissions.fromLegacyReadOnly(readOnly),
        maxConnections = maxConnections,
        bindAddress = bindAddress,
        idleTimeoutMs = idleTimeoutMs,
    )
}

enum class FtpLogLevel { INFO, WARN, ERROR }

interface FtpServerListener {
    fun onLog(level: FtpLogLevel, message: String) {}
    fun onSessionCountChanged(count: Int) {}
}

data class FtpStats(
    val running: Boolean,
    val port: Int,
    val activeSessions: Int,
    val totalUploaded: Long,
    val totalDownloaded: Long,
    val startedAtMillis: Long,
)
