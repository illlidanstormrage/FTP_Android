package com.ftpserver.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Locale

internal class FtpSession(
    private val control: Socket,
    private val server: FtpServer,
) : Runnable {

    private val config: FtpConfig get() = server.config
    private val vfs: Vfs get() = server.vfs
    private val peer: String = "${control.inetAddress?.hostAddress ?: "?"}:${control.port}"

    private val out: OutputStream = control.getOutputStream()
    private val reader: FtpLineReader = FtpLineReader(BufferedInputStream(control.getInputStream(), 4096))

    private var cwd = "/"
    private var loginName: String? = null
    private var authenticated = false
    private var restOffset = 0L
    private var renameFrom: File? = null
    private var passive: ServerSocket? = null
    private var activeTarget: InetSocketAddress? = null

    @Volatile
    private var closed = false

    override fun run() {
        try {
            control.soTimeout = config.idleTimeoutMs
            control.tcpNoDelay = true
            control.keepAlive = true
            reply(220, "FTP Server ready")
            while (!closed) {
                val line = try {
                    reader.readLine()
                } catch (e: SocketTimeoutException) {
                    reply(421, "Idle timeout, closing control connection")
                    break
                }
                if (line == null) break
                if (line.isBlank()) continue
                handle(line)
            }
        } catch (e: IOException) {
            server.log(FtpLogLevel.INFO, "$peer disconnected")
        } catch (e: Exception) {
            server.log(FtpLogLevel.ERROR, "$peer session error: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            cleanup()
        }
    }

    internal fun shutdown() {
        closed = true
        closePassive()
        runCatching { control.close() }
    }

    private fun cleanup() {
        closed = true
        closePassive()
        runCatching { control.close() }
        server.unregister(this)
    }

    private fun handle(line: String) {
        val separator = line.indexOf(' ')
        val name = (if (separator < 0) line else line.substring(0, separator)).trim().uppercase(Locale.US)
        val arg = if (separator < 0) "" else line.substring(separator + 1)
        if (name.isEmpty()) return

        if (name == "PASS") {
            server.log(FtpLogLevel.INFO, "$peer > PASS ***")
        } else {
            server.log(FtpLogLevel.INFO, "$peer > $name${if (arg.isBlank()) "" else " $arg"}")
        }

        when (name) {
            "USER" -> doUser(arg)
            "PASS" -> doPass(arg)
            "ACCT" -> reply(202, "Account not required")
            "SYST" -> reply(215, "UNIX Type: L8")
            "FEAT" -> doFeat()
            "OPTS" -> doOpts(arg)
            "HELP" -> doHelp()
            "QUIT" -> {
                reply(221, "Goodbye")
                closed = true
            }
            "NOOP" -> reply(200, "OK")
            "ABOR" -> reply(226, "Abort successful")
            "PWD", "XPWD" -> doPwd()
            "CWD", "XCWD" -> doCwd(arg)
            "CDUP", "XCUP" -> doCwd("..")
            "TYPE" -> doType(arg)
            "MODE" -> if (arg.trim().uppercase(Locale.US).startsWith("S")) reply(200, "Mode set to S") else reply(504, "Unsupported mode")
            "STRU" -> if (arg.trim().uppercase(Locale.US).startsWith("F")) reply(200, "Structure set to F") else reply(504, "Unsupported structure")
            "PASV" -> doPasv()
            "EPSV" -> doEpsv()
            "PORT" -> doPort(arg)
            "EPRT" -> doEprt(arg)
            "LIST" -> doList(arg, namesOnly = false)
            "NLST" -> doList(arg, namesOnly = true)
            "MLSD" -> doMlsd(arg)
            "MLST" -> doMlst(arg)
            "RETR" -> doRetr(arg)
            "STOR" -> doStore(arg, append = false)
            "APPE" -> doStore(arg, append = true)
            "REST" -> doRest(arg)
            "SIZE" -> doSize(arg)
            "MDTM" -> doMdtm(arg)
            "DELE" -> doDele(arg)
            "MKD", "XMKD" -> doMkd(arg)
            "RMD", "XRMD" -> doRmd(arg)
            "RNFR" -> doRnfr(arg)
            "RNTO" -> doRnto(arg)
            "ALLO" -> reply(202, "No storage allocation necessary")
            "STAT" -> doStat(arg)
            "CLNT" -> reply(200, "Client noted")
            "AUTH" -> reply(534, "TLS is not supported by this server")
            "PBSZ" -> reply(503, "Send AUTH TLS first")
            "PROT" -> reply(503, "Send AUTH TLS first")
            "SITE" -> reply(500, "SITE commands are not supported")
            else -> reply(500, "Command not understood")
        }
    }

    private fun doUser(arg: String) {
        if (arg.isBlank()) {
            reply(501, "Username required")
            return
        }
        loginName = arg
        authenticated = false
        cwd = "/"
        reply(331, "Password required for $arg")
    }

    private fun doPass(arg: String) {
        val user = loginName
        if (user == null) {
            reply(503, "Login with USER first")
            return
        }
        val anonymous = config.allowAnonymous &&
            (user.equals("anonymous", true) || (user.equals("ftp", true) && !user.equals(config.username, true)))
        val matched = user == config.username && arg == config.password
        if (matched || anonymous) {
            authenticated = true
            cwd = "/"
            reply(230, "Login successful")
            server.log(FtpLogLevel.INFO, "$peer logged in as $user")
        } else {
            reply(530, "Login incorrect")
            server.log(FtpLogLevel.WARN, "$peer login failed for $user")
        }
    }

    private fun doFeat() {
        sendLine("211-Features:")
        sendLine(" UTF8")
        sendLine(" EPSV")
        sendLine(" PASV")
        sendLine(" REST STREAM")
        sendLine(" SIZE")
        sendLine(" MDTM")
        sendLine(" MLSD")
        sendLine(" MLST type*;size*;modify*;perm*;")
        sendLine(" TVFS")
        sendLine("211 End")
    }

    private fun doOpts(arg: String) {
        val option = arg.trim().uppercase(Locale.US)
        when {
            option.startsWith("UTF8") -> reply(200, "UTF8 set to on")
            option.startsWith("MLST") -> reply(200, "MLST options accepted")
            else -> reply(501, "Unsupported option")
        }
    }

    private fun doHelp() {
        sendLine("214-The following commands are recognized:")
        sendLine(" USER PASS ACCT SYST FEAT OPTS NOOP QUIT PWD CWD CDUP TYPE MODE STRU")
        sendLine(" PASV EPSV PORT EPRT LIST NLST MLSD MLST RETR STOR APPE REST SIZE MDTM")
        sendLine(" DELE MKD RMD RNFR RNTO ABOR STAT HELP")
        sendLine("214 End")
    }

    private fun doPwd() {
        if (!requireAuth()) return
        reply(257, "${quote(cwd)} is the current directory")
    }

    private fun doCwd(arg: String) {
        if (!requireAuth()) return
        val target = vfs.normalize(cwd, unquote(arg).ifBlank { "." })
        if (target == null) {
            reply(550, "Invalid path")
            return
        }
        val file = vfs.resolve(target)
        if (file == null) {
            reply(550, "Access denied")
            return
        }
        if (!file.isDirectory) {
            reply(550, "No such directory")
            return
        }
        cwd = target
        reply(250, "Directory changed to ${quote(cwd)}")
    }

    private fun doType(arg: String) {
        if (!requireAuth()) return
        val value = arg.trim().uppercase(Locale.US)
        when {
            value.startsWith("A") -> reply(200, "Type set to A")
            value.startsWith("I") || value.startsWith("L 8") -> reply(200, "Type set to I")
            else -> reply(504, "Unsupported type")
        }
    }

    private fun doPasv() {
        if (!requireAuth()) return
        closePassive()
        val local = control.localAddress
        if (local !is Inet4Address) {
            reply(522, "Use EPSV for this connection")
            return
        }
        val listener = try {
            ServerSocket(0, 1, local)
        } catch (e: IOException) {
            reply(425, "Cannot open passive listener")
            return
        }
        listener.soTimeout = PASSIVE_ACCEPT_TIMEOUT
        passive = listener
        val port = listener.localPort
        val host = local.address.joinToString(",") { (it.toInt() and 0xff).toString() }
        reply(227, "Entering Passive Mode ($host,${port / 256},${port % 256})")
    }

    private fun doEpsv() {
        if (!requireAuth()) return
        closePassive()
        val local = control.localAddress ?: control.inetAddress
        val listener = try {
            ServerSocket(0, 1, local)
        } catch (e: IOException) {
            reply(425, "Cannot open passive listener")
            return
        }
        listener.soTimeout = PASSIVE_ACCEPT_TIMEOUT
        passive = listener
        reply(229, "Entering Extended Passive Mode (|||${listener.localPort}|)")
    }

    private fun doPort(arg: String) {
        if (!requireAuth()) return
        val parts = arg.split(',').mapNotNull { it.trim().toIntOrNull() }
        if (parts.size != 6 || parts.any { it < 0 || it > 255 }) {
            reply(501, "Invalid PORT syntax")
            return
        }
        val host = "${parts[0]}.${parts[1]}.${parts[2]}.${parts[3]}"
        val port = parts[4] * 256 + parts[5]
        if (port <= 0) {
            reply(501, "Invalid PORT port")
            return
        }
        val address = try {
            InetAddress.getByName(host)
        } catch (e: Exception) {
            reply(501, "Invalid PORT address")
            return
        }
        if (address != control.inetAddress) {
            reply(501, "PORT address must match the control connection")
            return
        }
        closePassive()
        activeTarget = InetSocketAddress(address, port)
        reply(200, "PORT command successful")
    }

    private fun doEprt(arg: String) {
        if (!requireAuth()) return
        val parts = arg.trim().split('|').filter { it.isNotEmpty() }
        if (parts.size < 3) {
            reply(501, "Invalid EPRT syntax")
            return
        }
        val port = parts[2].toIntOrNull()
        if (port == null || port <= 0 || port > 65535) {
            reply(501, "Invalid EPRT port")
            return
        }
        val address = try {
            InetAddress.getByName(parts[1])
        } catch (e: Exception) {
            reply(501, "Invalid EPRT address")
            return
        }
        if (address != control.inetAddress) {
            reply(501, "EPRT address must match the control connection")
            return
        }
        closePassive()
        activeTarget = InetSocketAddress(address, port)
        reply(200, "EPRT command successful")
    }

    private fun doList(arg: String, namesOnly: Boolean) {
        if (!requireAuth()) return
        if (!config.permissions.list) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, listPath(arg)) ?: return reply(550, "Invalid path")
        val target = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!target.exists()) return reply(550, "No such file or directory")

        val items = if (target.isDirectory) {
            (target.listFiles() ?: emptyArray())
                .filter { it.exists() }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.US) }))
        } else {
            listOf(target)
        }

        if (!hasDataChannel()) return reply(425, "Use PORT or PASV first")
        reply(150, "Opening ASCII mode data connection for directory list")
        val data = openDataChannel() ?: return reply(425, "Cannot open data connection")

        var written = 0L
        try {
            data.use { socket ->
                val writer = BufferedOutputStream(socket.getOutputStream(), 16384)
                for (item in items) {
                    val line = if (namesOnly) item.name else ListFormatter.unixLine(item, item.name, config.permissions)
                    val bytes = (line + "\r\n").toByteArray(Charsets.UTF_8)
                    writer.write(bytes)
                    written += bytes.size
                }
                writer.flush()
            }
            server.addDownloaded(written)
            reply(226, "Transfer complete")
        } catch (e: IOException) {
            server.addDownloaded(written)
            reply(426, "Connection closed; transfer aborted")
        }
    }

    private fun doMlsd(arg: String) {
        if (!requireAuth()) return
        if (!config.permissions.list) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, listPath(arg)) ?: return reply(550, "Invalid path")
        val target = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!target.isDirectory) return reply(550, "Not a directory")

        val items = (target.listFiles() ?: emptyArray())
            .filter { it.exists() }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.US) }))

        if (!hasDataChannel()) return reply(425, "Use PORT or PASV first")
        reply(150, "Opening ASCII mode data connection for MLSD")
        val data = openDataChannel() ?: return reply(425, "Cannot open data connection")

        var written = 0L
        try {
            data.use { socket ->
                val writer = BufferedOutputStream(socket.getOutputStream(), 16384)
                val header = listOf(
                    ListFormatter.mlsdLine(target, ".", "cdir", config.permissions),
                    ListFormatter.mlsdLine(target.parentFile ?: target, "..", "pdir", config.permissions),
                )
                for (line in header + items.map { ListFormatter.mlsdLine(it, it.name, if (it.isDirectory) "dir" else "file", config.permissions) }) {
                    val bytes = (line + "\r\n").toByteArray(Charsets.UTF_8)
                    writer.write(bytes)
                    written += bytes.size
                }
                writer.flush()
            }
            server.addDownloaded(written)
            reply(226, "Transfer complete")
        } catch (e: IOException) {
            server.addDownloaded(written)
            reply(426, "Connection closed; transfer aborted")
        }
    }

    private fun doMlst(arg: String) {
        if (!requireAuth()) return
        if (!config.permissions.list) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, unquote(arg).ifBlank { "." }) ?: return reply(550, "Invalid path")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!file.exists()) return reply(550, "No such file or directory")

        val type = if (file.isDirectory) "dir" else "file"
        sendLine("250-Listing $virtual")
        sendLine(" ${ListFormatter.mlsdLine(file, virtual, type, config.permissions)}")
        sendLine("250 End")
    }

    private fun doRetr(arg: String) {
        if (!requireAuth()) return
        if (!config.permissions.download) return reply(550, "Permission denied")
        if (arg.isBlank()) return reply(501, "File name required")
        val virtual = vfs.normalize(cwd, unquote(arg)) ?: return reply(550, "Invalid path")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!file.isFile) return reply(550, "Not a regular file")
        if (!file.canRead()) return reply(550, "Permission denied")
        if (!hasDataChannel()) return reply(425, "Use PORT or PASV first")

        val offset = restOffset
        restOffset = 0
        val size = file.length()

        reply(150, "Opening BINARY mode data connection for ${file.name} ($size bytes)")
        val data = openDataChannel() ?: return reply(425, "Cannot open data connection")

        var sent = 0L
        try {
            data.use { socket ->
                val output = BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE)
                RandomAccessFile(file, "r").use { input ->
                    val start = offset.coerceIn(0, size)
                    input.seek(start)
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        sent += read
                    }
                }
                output.flush()
            }
            server.addDownloaded(sent)
            reply(226, "Transfer complete")
        } catch (e: IOException) {
            server.addDownloaded(sent)
            reply(426, "Connection closed; transfer aborted")
        }
    }

    private fun doStore(arg: String, append: Boolean) {
        if (!requireAuth()) return
        if (arg.isBlank()) return reply(501, "File name required")
        val offset = if (append) -1L else restOffset
        restOffset = 0
        if (!config.permissions.upload) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, unquote(arg)) ?: return reply(550, "Invalid path")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (file.isDirectory) return reply(550, "Is a directory")
        if (offset == 0L && file.exists() && !config.permissions.canOverwrite) {
            return reply(553, "File exists; overwrite not permitted")
        }
        val parent = file.parentFile
        if (parent == null || !parent.isDirectory) return reply(550, "No such directory")
        if (!hasDataChannel()) return reply(425, "Use PORT or PASV first")

        reply(150, "Ok to send data")
        val data = openDataChannel() ?: return reply(425, "Cannot open data connection")

        var received = 0L
        try {
            RandomAccessFile(file, "rw").use { target ->
                if (offset < 0) {
                    target.seek(target.length())
                } else {
                    target.seek(offset)
                    if (offset == 0L) target.setLength(0)
                }
                data.use { socket ->
                    val input = BufferedInputStream(socket.getInputStream(), BUFFER_SIZE)
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        target.write(buffer, 0, read)
                        received += read
                    }
                }
            }
            server.addUploaded(received)
            reply(226, "Transfer complete")
        } catch (e: IOException) {
            server.addUploaded(received)
            reply(426, "Connection closed; transfer aborted")
        }
    }

    private fun doRest(arg: String) {
        if (!requireAuth()) return
        val value = arg.trim().toLongOrNull()
        if (value == null || value < 0) return reply(501, "Invalid restart position")
        restOffset = value
        reply(350, "Restarting at $value, send STOR or RETR")
    }

    private fun doSize(arg: String) {
        if (!requireAuth()) return
        if (!config.permissions.download) return reply(550, "Permission denied")
        if (arg.isBlank()) return reply(501, "File name required")
        val virtual = vfs.normalize(cwd, unquote(arg)) ?: return reply(550, "Invalid path")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!file.isFile) return reply(550, "Not a regular file")
        reply(213, file.length().toString())
    }

    private fun doMdtm(arg: String) {
        if (!requireAuth()) return
        if (arg.isBlank()) return reply(501, "File name required")
        val tokens = arg.split(' ').filter { it.isNotBlank() }
        val virtual = vfs.normalize(cwd, unquote(tokens[0])) ?: return reply(550, "Invalid path")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!file.exists()) return reply(550, "No such file or directory")

        if (tokens.size > 1) {
            if (!config.permissions.setTime) return reply(550, "Permission denied")
            val millis = parseTimestamp(tokens[1]) ?: return reply(501, "Invalid timestamp")
            if (!file.setLastModified(millis)) return reply(550, "Cannot set modification time")
            return reply(213, ListFormatter.formatModify(file.lastModified()))
        }
        reply(213, ListFormatter.formatModify(file.lastModified()))
    }

    private fun doDele(arg: String) {
        if (!requireAuth()) return
        if (arg.isBlank()) return reply(501, "File name required")
        if (!config.permissions.deleteFile) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, unquote(arg)) ?: return reply(550, "Invalid path")
        if (virtual == "/") return reply(550, "Cannot delete the root directory")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!file.isFile) return reply(550, "Not a regular file")
        if (file.delete()) reply(250, "File deleted") else reply(550, "Cannot delete file")
    }

    private fun doMkd(arg: String) {
        if (!requireAuth()) return
        if (arg.isBlank()) return reply(501, "Directory name required")
        if (!config.permissions.createDir) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, unquote(arg)) ?: return reply(550, "Invalid path")
        if (virtual == "/") return reply(550, "Directory already exists")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (file.exists()) return reply(550, "File exists")
        if (file.mkdirs()) reply(257, "${quote(virtual)} created") else reply(550, "Cannot create directory")
    }

    private fun doRmd(arg: String) {
        if (!requireAuth()) return
        if (arg.isBlank()) return reply(501, "Directory name required")
        if (!config.permissions.deleteDir) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, unquote(arg)) ?: return reply(550, "Invalid path")
        if (virtual == "/") return reply(550, "Cannot remove the root directory")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!file.isDirectory) return reply(550, "Not a directory")
        if (file.delete()) reply(250, "Directory removed") else reply(550, "Cannot remove directory")
    }

    private fun doRnfr(arg: String) {
        if (!requireAuth()) return
        if (arg.isBlank()) return reply(501, "File name required")
        if (!config.permissions.rename) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, unquote(arg)) ?: return reply(550, "Invalid path")
        val file = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!file.exists()) return reply(550, "No such file or directory")
        renameFrom = file
        reply(350, "Ready for RNTO")
    }

    private fun doRnto(arg: String) {
        if (!requireAuth()) return
        val source = renameFrom
        if (source == null) return reply(503, "Send RNFR first")
        renameFrom = null
        if (arg.isBlank()) return reply(501, "File name required")
        if (!config.permissions.rename) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, unquote(arg)) ?: return reply(550, "Invalid path")
        val target = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (target.exists()) return reply(550, "Target already exists")
        if (source.renameTo(target)) reply(250, "Rename successful") else reply(550, "Rename failed")
    }

    private fun doStat(arg: String) {
        if (arg.isBlank()) {
            sendLine("211-FTP server status:")
            sendLine(" Connected from $peer")
            sendLine(" Logged in as ${loginName ?: "not logged in"}")
            sendLine(" Sessions ${server.stats().activeSessions}/${config.maxConnections}")
            sendLine("211 End")
            return
        }
        if (!requireAuth()) return
        if (!config.permissions.list) return reply(550, "Permission denied")
        val virtual = vfs.normalize(cwd, listPath(arg)) ?: return reply(550, "Invalid path")
        val target = vfs.resolve(virtual) ?: return reply(550, "Access denied")
        if (!target.exists()) return reply(550, "No such file or directory")
        val items = if (target.isDirectory) {
            (target.listFiles() ?: emptyArray()).sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.US) }))
        } else {
            listOf(target)
        }
        sendLine("213-Status of ${quote(virtual)}")
        for (item in items) sendLine(" ${ListFormatter.unixLine(item, item.name, config.permissions)}")
        sendLine("213 End")
    }

    private fun requireAuth(): Boolean {
        if (authenticated) return true
        reply(530, "Please login with USER and PASS")
        return false
    }

    private fun hasDataChannel(): Boolean = passive != null || activeTarget != null

    private fun openDataChannel(): Socket? {
        val listener = passive
        val target = activeTarget
        passive = null
        activeTarget = null
        if (listener != null) {
            return try {
                listener.soTimeout = PASSIVE_ACCEPT_TIMEOUT
                listener.accept().apply {
                    soTimeout = DATA_IDLE_TIMEOUT
                    tcpNoDelay = true
                    keepAlive = true
                }
            } catch (e: Exception) {
                null
            } finally {
                runCatching { listener.close() }
            }
        }
        if (target != null) {
            return try {
                Socket().apply {
                    connect(target, ACTIVE_CONNECT_TIMEOUT)
                    soTimeout = DATA_IDLE_TIMEOUT
                    tcpNoDelay = true
                    keepAlive = true
                }
            } catch (e: Exception) {
                null
            }
        }
        return null
    }

    private fun closePassive() {
        runCatching { passive?.close() }
        passive = null
    }

    private fun listPath(arg: String): String {
        val tokens = arg.trim().split(' ').filter { it.isNotEmpty() && !it.startsWith("-") }
        return if (tokens.isEmpty()) "." else tokens.joinToString(" ")
    }

    private fun unquote(value: String): String {
        val trimmed = value.trim()
        return if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed.substring(1, trimmed.length - 1).replace("\"\"", "\"")
        } else {
            trimmed
        }
    }

    private fun quote(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

    private fun parseTimestamp(value: String): Long? {
        val digits = value.takeWhile { it.isDigit() || it == '.' }
        if (digits.length < 14) return null
        return try {
            val parser = java.text.SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            parser.parse(digits.substring(0, 14))?.time
        } catch (e: Exception) {
            null
        }
    }

    private fun reply(code: Int, text: String) {
        sendLine("$code $text")
    }

    private fun sendLine(line: String): Boolean {
        if (closed) return false
        return try {
            synchronized(out) {
                out.write((line + "\r\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
            true
        } catch (e: IOException) {
            false
        }
    }

    private companion object {
        const val BUFFER_SIZE = 65536
        const val PASSIVE_ACCEPT_TIMEOUT = 60000
        const val ACTIVE_CONNECT_TIMEOUT = 10000
        const val DATA_IDLE_TIMEOUT = 60000
    }
}
