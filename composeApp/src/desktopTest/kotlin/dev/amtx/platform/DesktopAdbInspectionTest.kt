package dev.amtx.platform

import dev.amtx.domain.DeviceInfo
import dev.amtx.domain.DeviceMode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DesktopAdbInspectionTest {
    @Test
    fun successfulShellInspectionRefreshesStaleDiscoveryAuthorization(): Unit = runBlocking {
        val calls = mutableListOf<List<String>>()
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, args, _ ->
                calls += args
                if (args.last() == "getprop") HostCommandResult(0, "[ro.product.model]: [Example]\n")
                else HostCommandResult(1, "Permission denied")
            },
            executableLocator = { it },
        )
        val snapshot = tools.inspectDevice(DeviceInfo("serial", mode = DeviceMode.ADB, transport = "ADB", connected = false, state = "unauthorized"))
        assertTrue(snapshot.device.connected)
        assertEquals("device", snapshot.device.state)
        assertEquals("Example", snapshot.information["ro.product.model"])
        assertTrue(snapshot.partitions.isEmpty())
        assertTrue(snapshot.notes.any { it.contains("Permission denied") })
        assertEquals(2, calls.size)
        assertEquals(calls[0].take(4), calls[1].take(4))
        assertTrue(calls.all { it.drop(4).take(3) == listOf("-s", "serial", "shell") })
    }

    @Test
    fun failedPropertyInspectionCannotProduceReadySnapshot(): Unit = runBlocking {
        var calls = 0
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, _, _ -> calls++; HostCommandResult(1, "device unauthorized") },
            executableLocator = { it },
        )
        val failure = assertFailsWith<IllegalStateException> {
            tools.inspectDevice(DeviceInfo("serial", mode = DeviceMode.ADB, transport = "ADB", connected = false, state = "unauthorized"))
        }
        assertEquals("device unauthorized", failure.message)
        assertEquals(1, calls)
    }
}
