package dev.amtx.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Concrete multi-slot plans: every failure boundary has an independently specified I/O transcript. */
class FastbootSlotPlanStressTest {
    private val inventory = listOf(
        ToolkitPartition("boot_a", 64L * 1024 * 1024), ToolkitPartition("boot_b", 64L * 1024 * 1024),
        ToolkitPartition("vendor_boot", 128L * 1024 * 1024, hasSlot = true), ToolkitPartition("super", 8L * 1024 * 1024 * 1024),
    )

    @Test
    fun eachSlotExpansionValidatesEverySourceBeforeWritingAndStopsAtEveryFailureIndex() = runBlocking {
        for (choice in SlotChoice.entries) {
            val expectedTargets = when (choice) {
                SlotChoice.EXACT -> listOf("boot_a", "vendor_boot", "super")
                SlotChoice.A -> listOf("boot_a", "vendor_boot_a", "super")
                SlotChoice.B -> listOf("boot_b", "vendor_boot_b", "super")
                SlotChoice.BOTH -> listOf("boot_a", "boot_b", "vendor_boot_a", "vendor_boot_b", "super")
            }
            val images = listOf("boot_a", "vendor_boot", "super").flatMap { partition ->
                ToolkitSlots.targets(partition, choice, inventory).map { FastbootFlashImage(it, "$partition.img", partition) }
            }
            assertEquals(expectedTargets, images.map { it.partition })
            assertEquals(1, images.count { it.partition == "super" })
            val plan = FastbootFlashPlan("reviewed-device", images)
            for (failureIndex in -1 until images.size) {
                val connector = TranscriptConnector(writeFailure = failureIndex)
                val result = FastbootPlanExecutor(connector).execute(plan)
                val expectedWrites = if (failureIndex < 0) images else images.take(failureIndex + 1)
                assertEquals(images.map { "validate:${it.imagePath}" } + expectedWrites.map { "write:reviewed-device:${it.partition}:${it.imagePath}" }, connector.calls)
                assertEquals(if (failureIndex < 0) FlashPlanResult.Completed(images.size) else FlashPlanResult.Failed(failureIndex, images[failureIndex].partition, "write failed"), result)
            }
            for (failureIndex in images.indices) {
                val connector = TranscriptConnector(validationFailure = failureIndex)
                val result = FastbootPlanExecutor(connector).execute(plan)
                assertEquals(images.take(failureIndex + 1).map { "validate:${it.imagePath}" }, connector.calls)
                assertEquals(FlashPlanResult.Failed(0, images[failureIndex].partition, "validation failed"), result)
            }
        }
    }

    @Test
    fun cancellationAtEveryValidationAndWriteBoundaryNeverContinuesThePlan() = runBlocking {
        val images = (0 until 12).map { FastbootFlashImage("part_$it", "$it.img", "$it.img") }
        val plan = FastbootFlashPlan("reviewed-device", images)
        for (index in images.indices) {
            val validation = TranscriptConnector(validationFailure = index, cancel = true)
            assertFailsWith<CancellationException> { FastbootPlanExecutor(validation).execute(plan) }
            assertEquals(images.take(index + 1).map { "validate:${it.imagePath}" }, validation.calls)
            val writing = TranscriptConnector(writeFailure = index, cancel = true)
            assertFailsWith<CancellationException> { FastbootPlanExecutor(writing).execute(plan) }
            assertEquals(images.map { "validate:${it.imagePath}" } + images.take(index + 1).map { "write:reviewed-device:${it.partition}:${it.imagePath}" }, writing.calls)
        }
    }

    @Test
    fun slotExpandedDuplicatePlanIsRejectedBeforeAnyExecution() {
        val targets = listOf("boot_a", "boot_b").flatMap { ToolkitSlots.targets(it, SlotChoice.BOTH, inventory) }
        assertEquals(listOf("boot_a", "boot_b", "boot_a", "boot_b"), targets)
        assertFailsWith<IllegalArgumentException> {
            FastbootFlashPlan("reviewed-device", targets.map { FastbootFlashImage(it, "boot.img", "boot.img") })
        }
    }

    private class TranscriptConnector(
        val validationFailure: Int = -1, val writeFailure: Int = -1, val cancel: Boolean = false,
    ) : PlatformToolsConnector {
        val calls = mutableListOf<String>()
        private var validations = 0
        private var writes = 0
        override val supportsFastbootFlash = true
        override suspend fun listAdbDevices() = emptyList<DeviceInfo>()
        override suspend fun listFastbootDevices() = emptyList<DeviceInfo>()
        override suspend fun validateFastbootImage(imagePath: String) {
            calls += "validate:$imagePath"
            if (validations++ == validationFailure) fail("validation failed")
        }
        override suspend fun flashFastbootPartition(deviceId: String, partition: String, imagePath: String): String {
            calls += "write:$deviceId:$partition:$imagePath"
            if (writes++ == writeFailure) fail("write failed")
            return "done"
        }
        private fun fail(message: String): Nothing = if (cancel) throw CancellationException(message) else error(message)
    }
}
