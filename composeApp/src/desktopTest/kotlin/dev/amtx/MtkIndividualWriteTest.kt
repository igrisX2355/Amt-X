package dev.amtx

import dev.amtx.domain.*
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** No USB: checks the actual executor called by the individual-image confirmation. */
class MtkIndividualWriteTest {
    private val inventory = listOf(MtkPartition("boot_a", 4096, 1024), MtkPartition("boot_b", 8192, 512))

    @Test
    fun secondSlotTooSmallRejectsEntirePlanBeforeFirstWrite(): Unit = runBlocking {
        val connector = Connector(imageSize = 768)
        assertFailsWith<IllegalArgumentException> { execute(connector) }
        assertEquals(listOf("validate:1024", "validate:512"), connector.calls)
    }

    @Test
    fun validatesBothImagesBeforeSequentialWritesAndPreservesProgress(): Unit = runBlocking {
        val connector = Connector(imageSize = 512)
        val progress = mutableListOf<Pair<Long, Long>>()
        val result = flashMtkImageToTargets(connector, "da", "auth", listOf("boot_a", "boot_b"), inventory, "image", { done, total -> progress += done to total })
        assertEquals(listOf("validate:1024", "validate:512", "write:boot_a", "write:boot_b"), connector.calls)
        assertEquals("written:boot_a\nwritten:boot_b", result)
        assertEquals(listOf(512L to 512L, 512L to 512L), progress)
    }

    @Test
    fun failedFirstWriteStopsTheSecondAndDoesNotRetry(): Unit = runBlocking {
        val connector = Connector(imageSize = 512, failingWrite = "boot_a")
        assertFailsWith<IllegalStateException> { execute(connector) }
        assertEquals(listOf("validate:1024", "validate:512", "write:boot_a"), connector.calls)
    }

    @Test
    fun missingAmbiguousAndDuplicateTargetsRejectBeforeAnyIo(): Unit = runBlocking {
        for ((targets, parts) in listOf(
            listOf("boot_a", "missing") to inventory,
            listOf("boot_a", "boot_a") to inventory,
            emptyList<String>() to inventory,
            listOf("boot_a") to (inventory + inventory.first()),
        )) {
            val connector = Connector(512)
            val failure = runCatching {
                flashMtkImageToTargets(connector, "da", null, targets, parts, "image") { _, _ -> }
            }.exceptionOrNull()
            kotlin.test.assertTrue(failure is IllegalStateException || failure is IllegalArgumentException)
            assertEquals(emptyList(), connector.calls)
        }
    }

    @Test
    fun exactTargetDoesNotValidateOrWriteItsOtherSlot(): Unit = runBlocking {
        val connector = Connector(imageSize = 768)
        flashMtkImageToTargets(connector, "da", null, listOf("boot_a"), inventory, "image") { _, _ -> }
        assertEquals(listOf("validate:1024", "write:boot_a"), connector.calls)
    }

    private suspend fun execute(connector: Connector) = flashMtkImageToTargets(connector, "da", null, listOf("boot_a", "boot_b"), inventory, "image") { _, _ -> }

    private class Connector(val imageSize: Long, val failingWrite: String? = null) : PlatformToolsConnector {
        val calls = mutableListOf<String>()
        override suspend fun listAdbDevices() = emptyList<DeviceInfo>()
        override suspend fun listFastbootDevices() = emptyList<DeviceInfo>()
        override suspend fun validateMediaTekImage(imagePath: String, maximumBytes: Long) {
            calls += "validate:$maximumBytes"
            require(imageSize <= maximumBytes) { "Image exceeds target capacity" }
        }
        override suspend fun flashMediaTekPartition(daPath: String, authPath: String?, partition: String, imagePath: String, onProgress: (Long, Long) -> Unit): String {
            calls += "write:$partition"
            check(partition != failingWrite) { "USB write failed" }
            onProgress(imageSize, imageSize)
            return "written:$partition"
        }
    }
}
