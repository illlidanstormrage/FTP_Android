package com.ftpserver.core

import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FtpServerManagerTest {

    private lateinit var root: File
    private lateinit var secondRoot: File
    private lateinit var manager: FtpServerManager

    @Before
    fun setUp() {
        root = Files.createTempDirectory("mgr-a").toFile()
        secondRoot = Files.createTempDirectory("mgr-b").toFile()
        manager = FtpServerManager()
    }

    @After
    fun tearDown() {
        manager.stopAll()
        root.deleteRecursively()
        secondRoot.deleteRecursively()
    }

    @Test
    fun startAllRunsEveryProfile() {
        val results = manager.startAll(
            listOf(
                ServerProfile("a", config(root, freePort())),
                ServerProfile("b", config(secondRoot, freePort())),
            ),
        )
        assertTrue(results.all { it is StartResult.Success })
        assertEquals(2, manager.runningCount())
        assertEquals(setOf("a", "b"), manager.ports().keys)
        assertEquals(2, manager.snapshot().size)
        assertTrue(manager.aggregate().running)
    }

    @Test
    fun stopLeavesOtherProfilesUntouched() {
        val portA = freePort()
        val portB = freePort()
        manager.start("a", config(root, portA))
        manager.start("b", config(secondRoot, portB))

        manager.stop("a")

        assertFalse(manager.isRunning("a"))
        assertTrue(manager.isRunning("b"))
        assertEquals(1, manager.runningCount())
        assertEquals(mapOf("b" to portB), manager.ports())
        assertTrue(manager.aggregate().running)
    }

    @Test
    fun duplicatePortFailsOnlyTheSecondProfile() {
        val port = freePort()
        val first = manager.start("a", config(root, port))
        val second = manager.start("b", config(secondRoot, port))

        assertTrue(first is StartResult.Success)
        assertTrue(second is StartResult.Failure)
        assertEquals(1, manager.runningCount())
        assertNotNull(manager.lastError("b"))
        assertTrue(manager.aggregate().running)
    }

    @Test
    fun oneFailureDoesNotStopOtherProfiles() {
        val sharedPort = freePort()
        val healthyPort = freePort()
        val results = manager.startAll(
            listOf(
                ServerProfile("a", config(root, sharedPort)),
                ServerProfile("b", config(secondRoot, sharedPort)),
                ServerProfile("c", config(root, healthyPort)),
            ),
        )

        val failures = results.filterIsInstance<StartResult.Failure>()
        assertEquals(1, failures.size)
        assertEquals("b", failures.single().id)
        assertEquals(2, manager.runningCount())
        assertTrue(manager.isRunning("a"))
        assertTrue(manager.isRunning("c"))
        assertNotNull(manager.lastError("b"))
    }

    @Test
    fun restartAppliesNewConfigToSingleProfile() {
        val portA = freePort()
        val portB = freePort()
        manager.start("a", config(root, portA))
        manager.start("b", config(secondRoot, portB))

        val result = manager.restart("a", config(secondRoot, freePort()))

        assertTrue(result is StartResult.Success)
        assertTrue(manager.isRunning("a"))
        assertTrue(manager.isRunning("b"))
        assertEquals(2, manager.runningCount())
    }

    @Test
    fun stopAllClearsEveryProfile() {
        manager.start("a", config(root, freePort()))
        manager.start("b", config(secondRoot, freePort()))
        manager.stopAll()
        assertEquals(0, manager.runningCount())
        assertTrue(manager.snapshot().isEmpty())
        assertFalse(manager.aggregate().running)
    }

    private fun config(dir: File, port: Int): FtpConfig = FtpConfig(
        rootDir = dir,
        port = port,
        username = "ftp",
        password = "ftp",
    )

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }
}
