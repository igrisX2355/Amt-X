package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ToolkitModelsTest {
    @Test fun successfulAdbInspectionReplacesStaleDiscoveryStateAndPreservesPeerModes() {
        for (state in listOf("permission required", "permission granted", "unauthorized", "offline", "offline: timed out", "device", "recovery", "sideload", "rescue")) {
            val discovered = DeviceInfo("usb-adb", mode = DeviceMode.ADB, transport = "ADB USB", connected = false, state = state)
            val snapshot = ToolkitProtocol.adbInspectionSnapshot(discovered, "[ro.product.model]: [Test device]", "boot_a\nboot_b\n")
            assertEquals(if (state in setOf("device", "recovery", "sideload", "rescue")) state else "device", snapshot.device.state)
            assertEquals(true, snapshot.device.connected)
            assertEquals(discovered.id, snapshot.device.id)
            assertFalse(discovered.connected)
            assertEquals(state, discovered.state)
            assertEquals("Test device", snapshot.information["ro.product.model"])
            assertEquals(listOf("boot_a", "boot_b"), snapshot.partitions.map { it.name })
        }
    }

    @Test fun successfulFastbootInspectionReplacesStaleUsbPermissionState() {
        val pending = DeviceInfo("/dev/bus/usb/001/002", mode = DeviceMode.FASTBOOT, transport = "USB Host", connected = false, state = "permission required")
        val snapshot = ToolkitProtocol.fastbootInspectionSnapshot(pending, mapOf("partition-size:boot_a" to "0x1000", "partition-size:boot_b" to "0x1000"), true)
        assertEquals("ready", snapshot.device.state)
        assertEquals(true, snapshot.device.connected)
        assertEquals(pending.id, snapshot.device.id)
        assertEquals("permission required", pending.state)
        assertEquals(listOf("boot_a", "boot_b"), snapshot.partitions.map { it.name })
        assertEquals(listOf("boot_a", "boot_b"), ToolkitSlots.targets(snapshot.partitions.first().name, SlotChoice.BOTH, snapshot.partitions))
    }

    @Test fun rejectedInspectionIsDistinctFromSuccessfulEmptyInventory() {
        val device = DeviceInfo("usb", mode = DeviceMode.FASTBOOT, transport = "USB Host")
        val rejected = assertFailsWith<IllegalStateException> { ToolkitProtocol.fastbootInspectionSnapshot(device, emptyMap(), false) }
        assertEquals("Fastboot responded but did not expose device information or partition variables", rejected.message)
        val empty = ToolkitProtocol.fastbootInspectionSnapshot(device, emptyMap(), true)
        assertEquals(emptyList(), empty.partitions)
        // Some peers provide valid INFO variables before a final FAIL for getvar:all.
        val partial = ToolkitProtocol.fastbootInspectionSnapshot(device, mapOf("partition-size:boot_a" to "0x1000"), false)
        assertEquals(listOf("boot_a"), partial.partitions.map { it.name })
    }

    @Test fun expandsObservedSlotsAndWritesSharedPartitionsOnce() {
        val parts = listOf(ToolkitPartition("boot_a"), ToolkitPartition("boot_b"), ToolkitPartition("super"))
        assertEquals(listOf("boot_a", "boot_b"), ToolkitSlots.targets("boot_b", SlotChoice.BOTH, parts))
        assertEquals(listOf("boot_a"), ToolkitSlots.targets("boot_b", SlotChoice.A, parts))
        assertEquals(listOf("super"), ToolkitSlots.targets("super", SlotChoice.BOTH, parts))
    }

    @Test fun usesBootloaderSlotDeclarationWithoutInventingSharedSlots() {
        val parts = listOf(ToolkitPartition("boot", 4096, true), ToolkitPartition("metadata", 1024))
        assertEquals(listOf("boot_a", "boot_b"), ToolkitSlots.targets("boot", SlotChoice.BOTH, parts))
        assertEquals(listOf("metadata"), ToolkitSlots.targets("metadata", SlotChoice.B, parts))
        assertFailsWith<IllegalArgumentException> { ToolkitSlots.targets("unknown", SlotChoice.BOTH, parts) }
    }

    @Test fun stripsExactlyOneSlotSuffix() {
        val parts = listOf(ToolkitPartition("custom_b_a"), ToolkitPartition("custom_b_b"))
        assertEquals(listOf("custom_b_a", "custom_b_b"), ToolkitSlots.targets("custom_b_a", SlotChoice.BOTH, parts))
        assertEquals(listOf("manual"), ToolkitSlots.targets("manual", SlotChoice.EXACT, emptyList()))
        for (name in listOf("..", ".", "../boot", "boot;erase", "boot\u0000")) {
            assertFailsWith<IllegalArgumentException> { ToolkitSlots.targets(name, SlotChoice.EXACT, parts) }
        }
    }

    @Test fun parsesCliAndWireVariablesWithEmbeddedColons() {
        val vars = ToolkitProtocol.parseFastbootVariables("""
            (bootloader) partition-size:boot_a: 0x1000
            INFOpartition-size:boot_b:0x1000
            (fastboot) has-slot:boot: yes
            (bootloader) product: device
            Finished. Total time: 0.010s
        """.trimIndent())
        assertEquals("0x1000", vars["partition-size:boot_a"])
        assertEquals("0x1000", vars["partition-size:boot_b"])
        assertEquals("yes", vars["has-slot:boot"])
        assertEquals(4, vars.size)
    }

    @Test fun rejectsCommandsWithFramingCharactersOrExcessiveSize() {
        ToolkitProtocol.validateCommand("getvar:all")
        for (command in listOf("", "  ", "reboot\nerase:boot", "getvar:all\r", "x\u0000", "x".repeat(4097))) {
            assertFailsWith<IllegalArgumentException> { ToolkitProtocol.validateCommand(command) }
        }
        assertFailsWith<IllegalArgumentException> { ToolkitProtocol.parseFastbootVariables("x".repeat(512 * 1024 + 1)) }
    }
}
