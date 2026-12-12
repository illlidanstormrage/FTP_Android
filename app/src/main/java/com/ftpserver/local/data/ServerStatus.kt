package com.ftpserver.local.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NetworkAddress(val name: String, val address: String)

data class ServerState(
    val running: Boolean = false,
    val starting: Boolean = false,
    val port: Int = 2121,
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

    private val _state = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = _state.asStateFlow()

    fun update(transform: (ServerState) -> ServerState) {
        _state.update(transform)
    }

    fun started(port: Int, rootPath: String, addresses: List<NetworkAddress>) {
        _state.update {
            it.copy(
                running = true,
                starting = false,
                port = port,
                rootPath = rootPath,
                addresses = addresses,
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

    fun stopped() {
        _state.update {
            it.copy(
                running = false,
                starting = false,
                sessions = 0,
                addresses = emptyList(),
                uploadRate = 0,
                downloadRate = 0,
            )
        }
    }

    fun failed(message: String) {
        _state.update { it.copy(running = false, starting = false, error = message) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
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

    fun clear() {
        _lines.value = emptyList()
    }
}
