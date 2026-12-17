package com.ftpserver.core

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class FtpServer(
    val config: FtpConfig,
    val listener: FtpServerListener = object : FtpServerListener {},
) {

    val vfs: Vfs = Vfs(config.rootDir, config.permissions.readOnly)

    private val uploaded = AtomicLong(0)
    private val downloaded = AtomicLong(0)
    private val sessions = ConcurrentHashMap.newKeySet<FtpSession>()
    private val startedAt = AtomicLong(0)

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var executor: ExecutorService? = null

    @Volatile
    private var running = false

    @Throws(IOException::class)
    fun start() {
        if (running) return
        if (!config.rootDir.exists() && !config.rootDir.mkdirs()) {
            throw IOException("Root directory is not available: ${config.rootDir.absolutePath}")
        }
        val socket = ServerSocket()
        socket.reuseAddress = true
        val address = config.bindAddress ?: InetAddress.getByName("0.0.0.0")
        socket.bind(InetSocketAddress(address, config.port))
        serverSocket = socket
        running = true
        startedAt.set(System.currentTimeMillis())
        executor = Executors.newCachedThreadPool { task ->
            Thread(task, "ftp-session").apply { isDaemon = true }
        }
        val acceptor = Thread({ acceptLoop(socket) }, "ftp-accept").apply { isDaemon = true }
        acceptThread = acceptor
        acceptor.start()
        log(FtpLogLevel.INFO, "Listening on ${address.hostAddress}:${config.port} root=${config.rootDir.absolutePath}")
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        sessions.toList().forEach { it.shutdown() }
        sessions.clear()
        listener.onSessionCountChanged(0)
        executor?.shutdownNow()
        executor = null
        acceptThread = null
        log(FtpLogLevel.INFO, "Server stopped")
    }

    fun isRunning(): Boolean = running

    fun stats(): FtpStats = FtpStats(
        running = running,
        port = config.port,
        activeSessions = sessions.size,
        totalUploaded = uploaded.get(),
        totalDownloaded = downloaded.get(),
        startedAtMillis = startedAt.get(),
    )

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (running) log(FtpLogLevel.WARN, "Accept failed: ${e.message}")
                break
            }
            if (!running) {
                runCatching { client.close() }
                break
            }
            if (sessions.size >= config.maxConnections) {
                runCatching {
                    client.getOutputStream().write("421 Too many connections, try again later\r\n".toByteArray())
                    client.getOutputStream().flush()
                }
                runCatching { client.close() }
                log(FtpLogLevel.WARN, "Rejected ${client.inetAddress?.hostAddress}: connection limit reached")
                continue
            }
            val session = FtpSession(client, this)
            sessions.add(session)
            listener.onSessionCountChanged(sessions.size)
            val pool = executor
            if (pool == null) {
                sessions.remove(session)
                runCatching { client.close() }
            } else {
                pool.execute(session)
            }
        }
    }

    internal fun unregister(session: FtpSession) {
        if (sessions.remove(session)) listener.onSessionCountChanged(sessions.size)
    }

    internal fun log(level: FtpLogLevel, message: String) {
        listener.onLog(level, message)
    }

    internal fun addUploaded(bytes: Long) {
        if (bytes > 0) uploaded.addAndGet(bytes)
    }

    internal fun addDownloaded(bytes: Long) {
        if (bytes > 0) downloaded.addAndGet(bytes)
    }
}
