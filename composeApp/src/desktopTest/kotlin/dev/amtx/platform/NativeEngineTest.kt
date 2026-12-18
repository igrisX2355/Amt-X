package dev.amtx.platform

import dev.amtx.domain.LocalEngine
import dev.amtx.domain.ScatterParser
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NativeEngineTest {
    @Test
    fun requiredLibraryLoadsAndNegotiatesApiVersion() {
        assertEquals(1, NativeEngine.bindings.apiVersion())
        assertTrue(LocalEngine.version().contains("Rust"))
    }
    @Test
    fun jniReturnsRealRustResultAndPropagatesInvalidUtf8() {
        assertEquals("AMTXSCATTER\t1\n", NativeEngine.bindings.parseScatter(byteArrayOf()).decodeToString())
        assertFailsWith<IllegalArgumentException> { NativeEngine.bindings.parseScatter(byteArrayOf(0xc0.toByte(), 0xaf.toByte())) }
        // JNI must leave the thread usable after propagating a Rust-side validation error.
        assertEquals(1, NativeEngine.bindings.apiVersion())
    }
    @Test
    fun jniRejectsOversizedBytesAndAcceptsNextCall() {
        assertFailsWith<IllegalArgumentException> { NativeEngine.bindings.parseScatter(ByteArray(4 * 1024 * 1024 + 1)) }
        assertTrue(ScatterParser.parse(record("boot", "boot.img")).isNotEmpty())
    }
    @Test
    fun mtkWriteJniEntryPointRejectsUnsafePartitionBeforeOpeningDevice() {
        assertFailsWith<IllegalStateException> {
            NativeEngine.bindings.flashMtkPartition(byteArrayOf(1), null, "../boot", "missing.img", MtkProgressListener { _, _ -> })
        }
        assertEquals(1, NativeEngine.bindings.apiVersion())
    }
    @Test
    fun mtkReadAndEraseJniRejectUnsafePartitionAndLeaveThreadUsable() {
        val listener = MtkProgressListener { _, _ -> }
        assertFailsWith<IllegalStateException> {
            NativeEngine.bindings.readMtkPartition(byteArrayOf(1), null, "../boot", "unused.img", listener)
        }
        assertFailsWith<IllegalStateException> {
            NativeEngine.bindings.eraseMtkPartition(byteArrayOf(1), null, "../boot", listener)
        }
        assertEquals(1, NativeEngine.bindings.apiVersion())
    }
    @Test
    fun boundsUtf8BytesRatherThanOnlyKotlinCharacters() {
        assertFailsWith<IllegalArgumentException> { ScatterParser.parse("é".repeat(2 * 1024 * 1024 + 1)) }
        assertFailsWith<java.nio.charset.CharacterCodingException> { ScatterParser.parse("\ud800") }
    }
    @Test
    fun acceptsBomQuotesAndCommentsAndExcludesDisabledImages() {
        val text = "\ufeff" + record("'boot_a'", "\"boot.img\" # exact name") + record("vendor", "vendor.img").replace("true", "false") + record("userdata", "none")
        assertEquals(listOf(ScatterParser.Entry("boot_a", "boot.img")), ScatterParser.parse(text))
    }
    @Test
    fun fieldsWithoutRecordBoundaryCannotBecomeAFlashPlan() {
        assertTrue(ScatterParser.parse("partition_name: boot\nfile_name: boot.img\nis_download: true").isEmpty())
        assertTrue(ScatterParser.parse(record("boot", "boot.img") + "file_name: ../boot.img\n").isEmpty())
    }
    @Test
    fun parallelJniSessionsDoNotLeakParserState() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = (0..127).map { i -> pool.submit<Boolean> {
                ScatterParser.parse(record("part_$i", "image_$i.img")) == listOf(ScatterParser.Entry("part_$i", "image_$i.img"))
            } }
            futures.forEach { assertTrue(it.get(20, TimeUnit.SECONDS)) }
        } finally { pool.shutdownNow() }
    }
    private fun record(partition: String, file: String) = "- partition_index: SYS0\n  partition_name: $partition\n  file_name: $file\n  is_download: true\n"
}

