package dev.amtx.domain

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FastbootFlashPlanTest {
    @Test
    fun validatesPartitionNamesAcrossSafeAndHostileMatrix() {
        for (index in 0 until 256) {
            val name = "part_$index-a.img"
            FastbootFlashPlan.validatePartition(name)
            assertFailsWith<IllegalArgumentException> { FastbootFlashPlan.validatePartition("../$name") }
            assertFailsWith<IllegalArgumentException> { FastbootFlashPlan.validatePartition("$name/") }
        }
        for (invalid in listOf("", ".", "..", "../boot", "boot/", "boot\\system", "boot name", "boot;erase", "boot\u0000", "x".repeat(59))) {
            assertFailsWith<IllegalArgumentException> { FastbootFlashPlan.validatePartition(invalid) }
        }
    }

    @Test
    fun rejectsEmptyOversizedAndDuplicateTargetPlans() {
        assertFailsWith<IllegalArgumentException> { FastbootFlashPlan("device", emptyList()) }
        val repeated = listOf(FastbootFlashImage("boot", "a.img", "a.img"), FastbootFlashImage("boot", "b.img", "b.img"))
        assertFailsWith<IllegalArgumentException> { FastbootFlashPlan("device", repeated) }
        assertFailsWith<IllegalArgumentException> {
            FastbootFlashPlan("device", (0..4096).map { FastbootFlashImage("p$it", "$it.img", "$it.img") })
        }
        assertFailsWith<IllegalArgumentException> { FastbootFlashPlan("device\u0000bad", listOf(FastbootFlashImage("boot", "x.img", "x.img"))) }
    }

    @Test
    fun validatesEveryImageBeforeFirstWriteAndStopsAtFirstFlashFailure() = runBlocking {
        val calls = mutableListOf<String>()
        val connector = FakeConnector(
            validate = { calls += "validate:$it" },
            flash = { _, partition, _ -> calls += "flash:$partition"; if (partition == "vendor") error("USB disconnected") },
        )
        val plan = FastbootFlashPlan("serial", listOf(
            FastbootFlashImage("boot", "boot.img", "boot.img"),
            FastbootFlashImage("vendor", "vendor.img", "vendor.img"),
            FastbootFlashImage("vbmeta", "vbmeta.img", "vbmeta.img"),
        ))
        val result = FastbootPlanExecutor(connector).execute(plan)
        assertEquals(FlashPlanResult.Failed(1, "vendor", "USB disconnected"), result)
        assertEquals(listOf("validate:boot.img", "validate:vendor.img", "validate:vbmeta.img", "flash:boot", "flash:vendor"), calls)
    }

    @Test
    fun aPreflightFailurePreventsAllWrites() = runBlocking {
        var writes = 0
        val connector = FakeConnector(validate = { if (it == "missing.img") error("missing") }, flash = { _, _, _ -> writes += 1 })
        val plan = FastbootFlashPlan("serial", listOf(FastbootFlashImage("boot", "ok.img", "ok.img"), FastbootFlashImage("vendor", "missing.img", "missing.img")))
        assertEquals(FlashPlanResult.Failed(0, "vendor", "missing"), FastbootPlanExecutor(connector).execute(plan))
        assertEquals(0, writes)
    }

    @Test
    fun reportsOrderedValidationAndWriteEventsOnSuccess() = runBlocking {
        val events = mutableListOf<FlashPlanEvent>()
        val plan = FastbootFlashPlan("serial", (0 until 100).map { FastbootFlashImage("p$it", "$it.img", "$it.img") })
        val result = FastbootPlanExecutor(FakeConnector()).execute(plan, events::add)
        assertEquals(FlashPlanResult.Completed(100), result)
        assertEquals(100, events.filterIsInstance<FlashPlanEvent.Validating>().size)
        assertEquals(100, events.filterIsInstance<FlashPlanEvent.Writing>().size)
        assertTrue(events.take(100).all { it is FlashPlanEvent.Validating })
        assertTrue(events.drop(100).all { it is FlashPlanEvent.Writing })
    }

    private class FakeConnector(
        private val validate: (String) -> Unit = {},
        private val flash: (String, String, String) -> Unit = { _, _, _ -> },
    ) : PlatformToolsConnector {
        override val supportsFastbootFlash = true
        override suspend fun listAdbDevices() = emptyList<DeviceInfo>()
        override suspend fun listFastbootDevices() = emptyList<DeviceInfo>()
        override suspend fun validateFastbootImage(imagePath: String) = validate(imagePath)
        override suspend fun flashFastbootPartition(deviceId: String, partition: String, imagePath: String): String {
            flash(deviceId, partition, imagePath)
            return "OKAY"
        }
    }
}
