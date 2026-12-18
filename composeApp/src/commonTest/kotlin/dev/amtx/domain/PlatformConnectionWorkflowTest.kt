package dev.amtx.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlatformConnectionWorkflowTest {
    private fun adb(state: String, id: String = "serial") =
        DeviceInfo(id, mode = DeviceMode.ADB, transport = "ADB", state = state)

    @Test
    fun waitsForAuthorizationAndShellAvailabilityWithoutInspectingPrematurely(): Unit = runBlocking {
        for (state in listOf("unauthorized", "offline", "no permissions", "sideload", "offline: detached")) {
            var cycle = 0
            val tools = FakeConnector { listOf(adb(if (cycle == 0) state else "device")) }
            val statuses = mutableListOf<String>()
            val busy = mutableListOf<Boolean>()
            val result = awaitPlatformConnection(tools, { "" }, {}, { statuses += it }, { busy += it }, { cycle++ })
            assertEquals("device", result.device.state)
            assertEquals(listOf(adb("device")), tools.inspected)
            assertEquals(1, cycle)
            assertEquals(listOf(true, false), busy)
            assertTrue(statuses.size >= 3)
        }
    }

    @Test
    fun requestsAndroidPermissionBeforeInspectingAndDoesNotFakeDeniedSuccess(): Unit = runBlocking {
        val tools = FakeConnector { listOf(adb("permission required")) }
        tools.permission = true
        awaitPlatformConnection(tools, { "" }, {}, {}, {}, { error("No polling expected") })
        assertEquals(listOf("permission:serial", "inspect:serial"), tools.events)
        tools.events.clear()
        tools.inspected.clear()
        tools.permission = false
        assertFailsWith<IllegalStateException> {
            awaitPlatformConnection(tools, { "" }, {}, {}, {}, { error("No polling expected") })
        }
        assertEquals(listOf("permission:serial"), tools.events)
        assertTrue(tools.inspected.isEmpty())
    }

    @Test
    fun authorizationRaceResumesDiscoveryAndFailureClearsInspecting(): Unit = runBlocking {
        val tools = FakeConnector { listOf(adb("device")) }
        var attempts = 0
        var pauses = 0
        tools.inspection = { device ->
            if (++attempts == 1) throw AdbAuthorizationRequired()
            ToolkitSnapshot(device, emptyMap(), emptyList())
        }
        val busy = mutableListOf<Boolean>()
        awaitPlatformConnection(tools, { "" }, {}, {}, { busy += it }, { pauses++ })
        assertEquals(2, attempts)
        assertEquals(1, pauses)
        assertEquals(listOf(true, false, true, false), busy)
        tools.inspection = { error("shell failed") }
        busy.clear()
        val failure = assertFailsWith<IllegalStateException> {
            awaitPlatformConnection(tools, { "" }, {}, {}, { busy += it }, { error("Must not retry inspection failure") })
        }
        assertEquals("shell failed", failure.message)
        assertEquals(listOf(true, false), busy)
    }

    @Test
    fun cancellationDuringDiscoveryOrInspectionPropagatesWithoutRetry(): Unit = runBlocking {
        val cancellation = CancellationException("Stopped")
        val discovery = FakeConnector { throw cancellation }
        assertEquals(cancellation.message, assertFailsWith<CancellationException> {
            awaitPlatformConnection(discovery, { "" }, {}, {}, {}, { error("No retry") })
        }.message)
        assertEquals(0, discovery.fastbootCalls)
        val inspection = FakeConnector { listOf(adb("device")) }
        inspection.inspection = { throw cancellation }
        val busy = mutableListOf<Boolean>()
        assertEquals(cancellation.message, assertFailsWith<CancellationException> {
            awaitPlatformConnection(inspection, { "" }, {}, {}, { busy += it }, { error("No retry") })
        }.message)
        assertEquals(listOf(true, false), busy)
    }

    @Test
    fun requiresSelectionAndAllowsChangingStaleSelectionToSoleReplacement(): Unit = runBlocking {
        val tools = FakeConnector { listOf(adb("device", "A"), adb("device", "B")) }
        var preferred = ""
        var pauses = 0
        val selected = awaitPlatformConnection(tools, { preferred }, {}, {}, {}, { pauses++; preferred = "B" })
        assertEquals("B", selected.device.id)
        assertEquals(1, pauses)
        assertEquals(listOf("B"), tools.inspected.map { it.id })
        val replacement = FakeConnector { listOf(adb("device", "C")) }
        preferred = "A"
        val replaced = awaitPlatformConnection(replacement, { preferred }, {}, {}, {}, { preferred = "C" })
        assertEquals("C", replaced.device.id)
    }

    @Test
    fun fastbootInspectionRemainsAvailableWhenAdbDiscoveryFails(): Unit = runBlocking {
        val tools = FakeConnector { error("ADB daemon unavailable") }
        val fastboot = DeviceInfo("fb", mode = DeviceMode.FASTBOOT, transport = "USB", state = "ready")
        tools.fastboot = listOf(fastboot)
        assertEquals(fastboot, awaitPlatformConnection(tools, { "" }, {}, {}, {}, { error("No polling expected") }).device)
        assertFalse(tools.events.any { it.startsWith("permission:") })
    }

    private class FakeConnector(private val adb: () -> List<DeviceInfo>) : PlatformToolsConnector {
        var fastboot = emptyList<DeviceInfo>()
        var fastbootCalls = 0
        var permission = false
        val inspected = mutableListOf<DeviceInfo>()
        val events = mutableListOf<String>()
        var inspection: (DeviceInfo) -> ToolkitSnapshot = { ToolkitSnapshot(it, emptyMap(), emptyList()) }
        override suspend fun listAdbDevices() = adb()
        override suspend fun listFastbootDevices(): List<DeviceInfo> { fastbootCalls++; return fastboot }
        override suspend fun requestUsbPermission(deviceId: String): Boolean {
            events += "permission:$deviceId"
            return permission
        }
        override suspend fun inspectDevice(device: DeviceInfo): ToolkitSnapshot {
            events += "inspect:${device.id}"
            inspected += device
            return inspection(device)
        }
    }
}
