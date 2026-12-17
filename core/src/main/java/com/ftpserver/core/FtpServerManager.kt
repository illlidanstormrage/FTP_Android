package com.ftpserver.core

import java.util.concurrent.ConcurrentHashMap

data class ServerProfile(
    val id: String,
    val config: FtpConfig,
)

sealed interface StartResult {
    val id: String

    data class Success(override val id: String) : StartResult
    data class Failure(override val id: String, val message: String) : StartResult
}

data class ProfileStats(
    val id: String,
    val stats: FtpStats,
)

interface FtpServerManagerListener {
    fun onLog(id: String, level: FtpLogLevel, message: String) {}
    fun onSessionsChanged(id: String, count: Int) {}
    fun onRunningChanged(id: String, running: Boolean, error: String?) {}
}

class FtpServerManager(
    private val listener: FtpServerManagerListener = object : FtpServerManagerListener {},
) {

    private val lock = Any()
    private val servers = LinkedHashMap<String, FtpServer>()
    private val errors = ConcurrentHashMap<String, String>()

    fun start(id: String, config: FtpConfig): StartResult {
        val result = synchronized(lock) { open(id, config) }
        when (result) {
            is StartResult.Success -> listener.onRunningChanged(id, true, null)
            is StartResult.Failure -> listener.onRunningChanged(id, false, result.message)
        }
        return result
    }

    fun startAll(profiles: List<ServerProfile>): List<StartResult> = profiles.map { start(it.id, it.config) }

    fun stop(id: String) {
        val server = synchronized(lock) {
            errors.remove(id)
            servers.remove(id)
        }
        if (server == null) return
        runCatching { server.stop() }
        listener.onRunningChanged(id, false, null)
    }

    fun stopAll() {
        val removed = synchronized(lock) {
            val items = servers.entries.map { it.key to it.value }
            servers.clear()
            errors.clear()
            items
        }
        removed.forEach { (id, server) ->
            runCatching { server.stop() }
            listener.onRunningChanged(id, false, null)
        }
    }

    fun restart(id: String, config: FtpConfig): StartResult {
        stop(id)
        return start(id, config)
    }

    fun isRunning(id: String): Boolean = synchronized(lock) { servers[id]?.isRunning() == true }

    fun runningCount(): Int = synchronized(lock) { servers.values.count { it.isRunning() } }

    fun ports(): Map<String, Int> = synchronized(lock) {
        servers.entries.associate { it.key to it.value.config.port }
    }

    fun stats(id: String): FtpStats? = synchronized(lock) { servers[id]?.stats() }

    fun activeSessions(): Int = synchronized(lock) { servers.values.sumOf { it.stats().activeSessions } }

    fun lastError(id: String): String? = errors[id]

    fun errors(): Map<String, String> = errors.toMap()

    fun snapshot(): List<ProfileStats> = synchronized(lock) {
        servers.map { (id, server) -> ProfileStats(id, server.stats()) }
    }

    fun aggregate(): FtpStats {
        val all = synchronized(lock) { servers.values.map { it.stats() } }
        val startedAt = all.map { it.startedAtMillis }.filter { it > 0L }.minOrNull() ?: 0L
        return FtpStats(
            running = all.any { it.running },
            port = 0,
            activeSessions = all.sumOf { it.activeSessions },
            totalUploaded = all.sumOf { it.totalUploaded },
            totalDownloaded = all.sumOf { it.totalDownloaded },
            startedAtMillis = startedAt,
        )
    }

    private fun open(id: String, config: FtpConfig): StartResult {
        val existing = servers[id]
        if (existing != null) {
            if (existing.isRunning()) return StartResult.Success(id)
            runCatching { existing.stop() }
            servers.remove(id)
        }
        val conflict = servers.entries.firstOrNull {
            it.key != id && it.value.isRunning() && it.value.config.port == config.port
        }
        if (conflict != null) {
            val message = "Port ${config.port} is already used by profile ${conflict.key}"
            errors[id] = message
            return StartResult.Failure(id, message)
        }
        val server = FtpServer(config, adapter(id))
        return try {
            server.start()
            servers[id] = server
            errors.remove(id)
            StartResult.Success(id)
        } catch (e: Exception) {
            runCatching { server.stop() }
            val message = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            errors[id] = message
            StartResult.Failure(id, message)
        }
    }

    private fun adapter(id: String) = object : FtpServerListener {
        override fun onLog(level: FtpLogLevel, message: String) = listener.onLog(id, level, message)

        override fun onSessionCountChanged(count: Int) = listener.onSessionsChanged(id, count)
    }
}
