package com.ftpserver.local.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ServerStatusTest {

    private fun profile(id: String, port: Int, root: String = "/sdcard/$id"): ShareProfile =
        ShareProfile(id = id, name = id, port = port, password = "pw", rootPath = root, maxConnections = 8)

    private val first = profile("a", 2121)
    private val second = profile("b", 2122)

    @Before
    fun setUp() {
        ServerStatus.reset()
        ServerStatus.sync(listOf(first, second))
    }

    @After
    fun tearDown() {
        ServerStatus.reset()
    }

    @Test
    fun syncCreatesOneEntryPerProfile() {
        val states = ServerStatus.states.value
        assertEquals(2, states.size)
        assertEquals(2121, states.getValue("a").port)
        assertEquals("/sdcard/b", states.getValue("b").rootPath)
        assertFalse(ServerStatus.state.value.running)
        assertEquals(2121, ServerStatus.state.value.port)
    }

    @Test
    fun aggregateSumsRunningProfiles() {
        ServerStatus.started("a")
        ServerStatus.started("b")
        ServerStatus.update("a") { it.copy(sessions = 2, uploaded = 100L, downloaded = 200L) }
        ServerStatus.update("b") { it.copy(sessions = 1, uploaded = 50L, downloaded = 25L) }

        val state = ServerStatus.state.value
        assertTrue(state.running)
        assertEquals(3, state.sessions)
        assertEquals(150L, state.uploaded)
        assertEquals(225L, state.downloaded)
        assertEquals(2121, state.port)
    }

    @Test
    fun stoppingOneProfileKeepsTheOtherRunning() {
        ServerStatus.started("a")
        ServerStatus.started("b")
        ServerStatus.update("a") { it.copy(sessions = 2) }
        ServerStatus.update("b") { it.copy(sessions = 1) }

        ServerStatus.stopped("a")

        val state = ServerStatus.state.value
        assertTrue(state.running)
        assertEquals(1, state.sessions)
        assertEquals(2122, state.port)
        assertFalse(ServerStatus.stateOf("a")!!.running)
        assertTrue(ServerStatus.stateOf("b")!!.running)
    }

    @Test
    fun oneFailureDoesNotHideTheRunningProfile() {
        ServerStatus.started("b")
        ServerStatus.failed("a", "端口 2121 启动失败：Address already in use")

        val state = ServerStatus.state.value
        assertTrue(state.running)
        assertEquals("端口 2121 启动失败：Address already in use", state.error)
        assertEquals(2122, state.port)
    }

    @Test
    fun allFailedLeavesAggregateStopped() {
        ServerStatus.beginStart()
        ServerStatus.failed("a", "boom")
        ServerStatus.failed("b", "boom")

        val state = ServerStatus.state.value
        assertFalse(state.running)
        assertFalse(state.starting)
        assertEquals("boom", state.error)
    }

    @Test
    fun startingFlagCoversWholeStartAttempt() {
        ServerStatus.beginStart()
        assertTrue(ServerStatus.state.value.starting)

        ServerStatus.started("a")
        assertTrue(ServerStatus.state.value.running)
        assertFalse(ServerStatus.state.value.starting)
    }

    @Test
    fun addressesOnlyReportedWhileSomethingRuns() {
        ServerStatus.updateAddresses(listOf(NetworkAddress("wlan0", "192.168.1.5")))
        assertTrue(ServerStatus.state.value.addresses.isEmpty())

        ServerStatus.started("a")
        assertEquals("192.168.1.5", ServerStatus.state.value.addresses.first().address)

        ServerStatus.stopped("a")
        assertTrue(ServerStatus.state.value.addresses.isEmpty())
    }

    @Test
    fun syncKeepsRuntimePortOfRunningProfile() {
        ServerStatus.started("a")
        ServerStatus.sync(listOf(first.copy(port = 3000), second))

        assertEquals(2121, ServerStatus.stateOf("a")!!.port)
        assertEquals(2122, ServerStatus.stateOf("b")!!.port)
    }

    @Test
    fun syncDropsDeletedProfiles() {
        ServerStatus.started("b")
        ServerStatus.sync(listOf(first))

        assertNull(ServerStatus.stateOf("b"))
        assertFalse(ServerStatus.state.value.running)
    }

    @Test
    fun ofFallsBackToProfileValues() {
        val state = ServerStatus.of(profile("c", 2222, "/sdcard/c"))
        assertEquals(2222, state.port)
        assertEquals("/sdcard/c", state.rootPath)
        assertFalse(state.running)
    }

    @Test
    fun clearErrorResetsEveryProfile() {
        ServerStatus.failed("a", "a failed")
        ServerStatus.failed("b", "b failed")
        ServerStatus.clearError()

        assertNull(ServerStatus.state.value.error)
        assertNull(ServerStatus.stateOf("a")!!.error)
    }

    @Test
    fun failGlobalShowsErrorWithoutProfiles() {
        ServerStatus.reset()
        ServerStatus.failGlobal("没有启用的共享")

        assertEquals("没有启用的共享", ServerStatus.state.value.error)
        assertTrue(ServerStatus.states.value.isEmpty())
    }
}
