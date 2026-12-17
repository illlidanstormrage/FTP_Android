package com.ftpserver.core

import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FtpSessionPermissionTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("session-perm").toFile()
        File(root, "movie.txt").writeText("hello")
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun readOnlyRejectsEveryWriteCommand() {
        withServer(FtpPermissions.ReadOnlyAccess) { port ->
            login(port).use { client ->
                assertTrue(client.send("STOR new.txt").startsWith("550"))
                assertTrue(client.send("APPE new.txt").startsWith("550"))
                assertTrue(client.send("DELE movie.txt").startsWith("550"))
                assertTrue(client.send("MKD dir").startsWith("550"))
                assertTrue(client.send("RMD dir").startsWith("550"))
                assertTrue(client.send("RNFR movie.txt").startsWith("550"))
                assertTrue(client.send("MDTM movie.txt 20200101000000").startsWith("550"))
                assertTrue(File(root, "movie.txt").exists())
            }
        }
    }

    @Test
    fun readOnlyStillAllowsReading() {
        withServer(FtpPermissions.ReadOnlyAccess) { port ->
            login(port).use { client ->
                assertTrue(client.send("SIZE movie.txt").startsWith("213"))
                assertTrue(client.send("RETR movie.txt").startsWith("425"))
                assertTrue(client.send("PWD").startsWith("257"))
            }
        }
    }

    @Test
    fun uploadWithoutOverwriteRejectsExistingFile() {
        withServer(FtpPermissions.UploadAccess) { port ->
            login(port).use { client ->
                assertTrue(client.send("STOR movie.txt").startsWith("553"))
                assertTrue(client.send("STOR fresh.txt").startsWith("425"))
                assertTrue(client.send("APPE movie.txt").startsWith("425"))
            }
        }
    }

    @Test
    fun downloadCanBeDisabledWhileListingWorks() {
        withServer(FtpPermissions.FullAccess.copy(download = false)) { port ->
            login(port).use { client ->
                assertTrue(client.send("RETR movie.txt").startsWith("550"))
                assertTrue(client.send("SIZE movie.txt").startsWith("550"))
                assertTrue(client.send("LIST").startsWith("425"))
            }
        }
    }

    @Test
    fun listCanBeDisabledWhileLoginWorks() {
        withServer(FtpPermissions.FullAccess.copy(list = false)) { port ->
            login(port).use { client ->
                assertTrue(client.send("LIST").startsWith("550"))
                assertTrue(client.send("NLST").startsWith("550"))
                assertTrue(client.send("MLSD").startsWith("550"))
                assertTrue(client.send("PWD").startsWith("257"))
            }
        }
    }

    @Test
    fun deleteWorksWhileUploadIsDenied() {
        withServer(FtpPermissions.FullAccess.copy(upload = false, overwrite = false, createDir = false)) { port ->
            login(port).use { client ->
                assertTrue(client.send("STOR new.txt").startsWith("550"))
                assertTrue(client.send("MKD dir").startsWith("550"))
                assertTrue(client.send("DELE movie.txt").startsWith("250"))
            }
        }
        assertFalse(File(root, "movie.txt").exists())
    }

    private fun withServer(permissions: FtpPermissions, block: (Int) -> Unit) {
        val port = freePort()
        val server = FtpServer(
            FtpConfig(
                rootDir = root,
                port = port,
                username = "ftp",
                password = "ftp",
                permissions = permissions,
            ),
        )
        server.start()
        try {
            block(port)
        } finally {
            server.stop()
        }
    }

    private fun login(port: Int): Client {
        val socket = Socket("127.0.0.1", port).apply { soTimeout = 5000 }
        val client = Client(socket)
        assertTrue(client.readLine().startsWith("220"))
        assertTrue(client.send("USER ftp").startsWith("331"))
        assertTrue(client.send("PASS ftp").startsWith("230"))
        return client
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private class Client(private val socket: Socket) : AutoCloseable {

        private val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
        private val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)

        fun readLine(): String = reader.readLine() ?: ""

        fun send(line: String): String {
            writer.write("$line\r\n")
            writer.flush()
            return readLine()
        }

        override fun close() {
            socket.close()
        }
    }
}
