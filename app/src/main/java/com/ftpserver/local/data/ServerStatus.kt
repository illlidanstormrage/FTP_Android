package com.ftpserver.local.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NetworkAddress(val name: String, val address: String)

data class ShareState(
    val id: String,
    val port: Int = ShareProfile.DEFAULT_PORT,
    val rootPath: String = "",
    val maxConnections: Int = ShareProfile.DEFAULT_CONNECTIONS,
    val running: Boolean = false,
    val starting: Boolean = false,
    val sessions: Int = 0,
    val uploaded: Long = 0,
    val downloaded: Long = 0,
    val uploadRate: Long = 0,
    val downloadRate: Long = 0,
    val startedAt: Long = 0,
    val error: String? = null,
)

data class ServerState(
    val running: Boolean = false,
    val starting: Boolean = false,
    val port: Int = ShareProfile.DEFAULT_PORT,
    val rootPath: String = "",
    val addresses: List<NetworkAddress> = emptyList(),
    val sessions: Int = 0,
    val uploaded: Long = 0,
    val downloaded: Long = 0,
    val startedAt: Long = 0,
    val uploadRate: Long = 0,
    val downloadRate: Long = 0,
    val error: String? = null,
)

object ServerStatus {

    private val _states = MutableStateFlow<Map<String, ShareState>>(emptyMap())
    val states: StateFlow<Map<String, ShareState>> = _states.asStateFlow()

    private val _addresses = MutableStateFlow<List<NetworkAddress>>(emptyList())

    private val _state = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = _state.asStateFlow()

    private var startPending = false
    private var globalError: String? = null

    fun sync(profiles: List<ShareProfile>) {
        _states.update { current ->
            val next = LinkedHashMap<String, ShareState>(profiles.size)
            profiles.forEach { profile ->
                val previous = current[profile.id]
                next[profile.id] = if (previous != null && previous.running) {
                    previous
                } else {
                    val base = previous ?: ShareState(id = profile.id)
                    base.copy(
                        port = profile.port,
                        rootPath = profile.rootPath,
                        maxConnections = profile.maxConnections,
                    )
                }
            }
            next
        }
        recompute()
    }

    fun of(profile: ShareProfile): ShareState =
        _states.value[profile.id] ?: ShareState(
            id = profile.id,
            port = profile.port,
            rootPath = profile.rootPath,
            maxConnections = profile.maxConnections,
        )

    fun stateOf(id: String): ShareState? = _states.value[id]

    fun beginStart() {
        startPending = true
        globalError = null
        recompute()
    }

    fun markStarting(id: String) {
        startPending = true
        mutate(id) { it.copy(starting = true, running = false, error = null) }
    }

    fun started(id: String) {
        startPending = false
        mutate(id) {
            it.copy(
                running = true,
                starting = false,
                sessions = 0,
                uploaded = 0,
                downloaded = 0,
                uploadRate = 0,
                downloadRate = 0,
                startedAt = System.currentTimeMillis(),
                error = null,
            )
        }
    }

    fun stopped(id: String) {
        startPending = false
        mutate(id) {
            it.copy(
                running = false,
                starting = false,
                sessions = 0,
                uploadRate = 0,
                downloadRate = 0,
                startedAt = 0,
                error = null,
            )
        }
    }

    fun failed(id: String, message: String) {
        startPending = false
        mutate(id) { it.copy(running = false, starting = false, sessions = 0, error = message) }
    }

    fun failGlobal(message: String) {
        startPending = false
        globalError = message
        recompute()
    }

    fun update(id: String, transform: (ShareState) -> ShareState) = mutate(id, transform)

    fun updateAddresses(addresses: List<NetworkAddress>) {
        _addresses.value = addresses
        recompute()
    }

    fun clearError() {
        startPending = false
        globalError = null
        _states.update { current -> current.mapValues { (_, value) -> value.copy(error = null) } }
        recompute()
    }

    fun clearError(id: String) = mutate(id) { it.copy(error = null) }

    fun reset() {
        startPending = false
        globalError = null
        _addresses.value = emptyList()
        _states.value = emptyMap()
        recompute()
    }

    private fun mutate(id: String, transform: (ShareState) -> ShareState) {
        _states.update { current ->
            val previous = current[id] ?: ShareState(id = id)
            current + (id to transform(previous))
        }
        recompute()
    }

    private fun recompute() {
        val all = _states.value.values.toList()
        val running = all.filter { it.running }
        val primary = running.firstOrNull() ?: all.firstOrNull()
        _state.value = ServerState(
            running = running.isNotEmpty(),
            starting = startPending || all.any { it.starting },
            port = primary?.port ?: ShareProfile.DEFAULT_PORT,
            rootPath = primary?.rootPath.orEmpty(),
            addresses = if (running.isEmpty()) emptyList() else _addresses.value,
            sessions = all.sumOf { it.sessions },
            uploaded = all.sumOf { it.uploaded },
            downloaded = all.sumOf { it.downloaded },
            startedAt = running.map { it.startedAt }.filter { it > 0L }.minOrNull() ?: 0L,
            uploadRate = all.sumOf { it.uploadRate },
            downloadRate = all.sumOf { it.downloadRate },
            error = all.firstNotNullOfOrNull { it.error } ?: globalError,
        )
    }
}

object ServerLog {

    private const val LIMIT = 300
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun add(message: String) {
        val line = "${timeFormat.format(Date())}  $message"
        _lines.update { current -> (current + line).takeLast(LIMIT) }
    }

    fun add(tag: String, message: String) {
        add(if (tag.isBlank()) message else "[$tag] $message")
    }

    fun addPort(port: Int, message: String) = add(port.toString(), message)

    fun clear() {
        _lines.value = emptyList()
    }
}
