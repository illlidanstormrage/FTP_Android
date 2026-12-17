package com.ftpserver.local.data

import com.ftpserver.core.FtpPermissions
import java.util.UUID
import kotlin.random.Random

data class ShareProfile(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val port: Int = DEFAULT_PORT,
    val username: String = "ftp",
    val password: String = "",
    val anonymous: Boolean = false,
    val rootPath: String = "",
    val permissions: FtpPermissions = FtpPermissions.FullAccess,
    val maxConnections: Int = DEFAULT_CONNECTIONS,
) {

    val label: String
        get() = name.ifBlank { "端口 $port" }

    fun issue(existing: List<ShareProfile>): ShareIssue? {
        if (name.isBlank()) return ShareIssue.NameBlank
        if (port !in MIN_PORT..MAX_PORT) return ShareIssue.PortRange
        if (existing.any { it.id != id && it.port == port }) return ShareIssue.PortConflict
        if (username.isBlank()) return ShareIssue.UsernameBlank
        if (!anonymous && password.isEmpty()) return ShareIssue.PasswordBlank
        if (rootPath.isBlank()) return ShareIssue.RootBlank
        if (maxConnections !in MIN_CONNECTIONS..MAX_CONNECTIONS) return ShareIssue.ConnectionsRange
        return null
    }

    companion object {

        const val DEFAULT_PORT = 2121
        const val DEFAULT_CONNECTIONS = 8
        const val MIN_PORT = 1024
        const val MAX_PORT = 65535
        const val MIN_CONNECTIONS = 1
        const val MAX_CONNECTIONS = 32

        fun create(existing: List<ShareProfile>, rootPath: String): ShareProfile = ShareProfile(
            id = UUID.randomUUID().toString(),
            name = "共享 ${existing.size + 1}",
            port = freePort(existing),
            password = randomPassword(),
            rootPath = rootPath,
        )

        fun freePort(existing: List<ShareProfile>): Int {
            var candidate = DEFAULT_PORT
            while (existing.any { it.port == candidate } && candidate < MAX_PORT) candidate += 1
            return candidate
        }

        fun randomPassword(): String {
            val alphabet = "abcdefghijkmnpqrstuvwxyz23456789"
            return (1..6).map { alphabet[Random.nextInt(alphabet.length)] }.joinToString("")
        }
    }
}

enum class ShareIssue(val message: String) {
    NameBlank("名称不能为空"),
    PortRange("端口需在 1024 - 65535 之间"),
    PortConflict("该端口已被其他共享占用"),
    UsernameBlank("用户名不能为空"),
    PasswordBlank("密码不能为空（关闭匿名时必须设置）"),
    RootBlank("请选择根目录"),
    ConnectionsRange("最大连接数需在 1 - 32 之间"),
    LimitReached("最多只能添加 ${ShareStore.MAX_PROFILES} 个共享"),
    NotFound("共享不存在"),
}
