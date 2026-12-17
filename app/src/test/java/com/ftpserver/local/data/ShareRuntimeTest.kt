package com.ftpserver.local.data

import com.ftpserver.core.FtpPermissions
import com.ftpserver.core.FtpServerManager
import com.ftpserver.core.StartResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.BufferedWriter
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files

class ShareRuntimeTest {

    private lateinit var manager: FtpServerManager
    private lateinit var rootA: java.io.File
    private lateinit var rootB: java.io.File

    private val writable = ShareProfile(
        id = "writable",
        name = "完整控制",
        port = freePort(),
        username = "alpha",
        password = "pw-alpha",
        rootPath = "",
        permissions = FtpPermissions.FullAccess,
        maxConnections = 4,
    )

    private val readonly = ShareProfile(
        id = "readonly",
        name = "只读投递",
        port = freePort(),
        username = "beta",
        password = "pw-beta",
        rootPath = "",
        permissions = FtpPermissions.ReadOnlyAccess,
        maxConnections = 4,
    )

    @Before
    fun setUp() {
        manager = FtpServerManager()
        rootA = Files.createTempDirectory("ftp-a").toFile()
        rootB = Files.createTempDirectory("ftp-b").toFile()
        java.io.File(rootB, "only-b.txt").writeText("b")
        java.io.File(rootA, "only-a.txt").writeText("a")
    }

    @After
    fun tearDown() {
        manager.stopAll()
        rootA.deleteRecursively()
        rootB.deleteRecursively()
    }

    private fun start(profile: ShareProfile, root: java.io.File): StartResult =
        manager.start(profile.id, ShareConfig.toFtpConfig(profile, root))

    private fun startBoth() {
        assertTrue(start(writable, rootA) is StartResult.Success)
        assertTrue(start(readonly, rootB) is StartResult.Success)
        assertEquals(2, manager.runningCount())
    }

    @Test
    fun eachPortOnlyAcceptsItsOwnCredentials() {
        startBoth()

        Client(writable.port).use { client ->
            client.login("alpha", "pw-alpha")
            assertTrue(client.send("PWD").startsWith("257"))
        }
        Client(readonly.port).use { client ->
            client.login("beta", "pw-beta")
            assertTrue(client.send("PWD").startsWith("257"))
        }
        Client(writable.port).use { client ->
            client.read()
            assertTrue(client.send("USER beta").startsWith("331"))
            assertTrue(client.send("PASS pw-beta").startsWith("530"))
        }
    }

    @Test
    fun directoriesStayIsolatedPerPort() {
        startBoth()

        Client(writable.port).use { client ->
            client.login("alpha", "pw-alpha")
            assertTrue(client.send("SIZE only-a.txt").startsWith("213"))
            assertTrue(client.send("SIZE only-b.txt").startsWith("550"))
        }
        Client(readonly.port).use { client ->
            client.login("beta", "pw-beta")
            assertTrue(client.send("SIZE only-b.txt").startsWith("213"))
            assertTrue(client.send("SIZE /only-a.txt").startsWith("550"))
        }
    }

    @Test
    fun permissionsFollowEachProfile() {
        startBoth()

        Client(readonly.port).use { client ->
            client.login("beta", "pw-beta")
            assertTrue(client.send("STOR new.txt").startsWith("550"))
            assertTrue(client.send("DELE only-b.txt").startsWith("550"))
            assertTrue(client.send("MKD dir").startsWith("550"))
        }
        Client(writable.port).use { client ->
            client.login("alpha", "pw-alpha")
            assertTrue(client.send("STOR new.txt").startsWith("425"))
            assertTrue(client.send("DELE only-a.txt").startsWith("250"))
        }
    }

    @Test
    fun stoppingOnePortKeepsTheOtherServing() {
        startBoth()

        manager.stop(writable.id)
        assertEquals(1, manager.runningCount())

        Client(readonly.port).use { client ->
            client.login("beta", "pw-beta")
            assertTrue(client.send("PWD").startsWith("257"))
            assertTrue(client.send("SIZE only-b.txt").startsWith("213"))
        }
    }

    @Test
    fun stoppedPortRefusesReconnect() {
        startBoth()
        manager.stop(readonly.id)

        val failed = runCatching { Client(readonly.port).use { it.read() } }.isFailure
        assertTrue(failed)
    }

    private class Client(port: Int) : AutoCloseable {

        private val socket = Socket("127.0.0.1", port).apply { soTimeout = 3000 }
        private val reader: BufferedReader = socket.getInputStream().bufferedReader()
        private val writer: BufferedWriter = socket.getOutputStream().bufferedWriter()

        fun read(): String = reader.readLine().orEmpty()

        fun send(line: String): String {
            writer.write(line + "\r\n")
            writer.flush()
            return read()
        }

        fun login(user: String, password: String) {
            assertTrue(read().startsWith("220"))
            assertTrue(send("USER $user").startsWith("331"))
            assertTrue(send("PASS $password").startsWith("230"))
        }

        override fun close() {
            runCatching { send("QUIT") }
            runCatching { socket.close() }
        }
    }

    companion object {
        private fun freePort(): Int = ServerSocket(0).use { it.localPort }
    }
}
