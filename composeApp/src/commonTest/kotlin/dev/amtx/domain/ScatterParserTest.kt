package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ScatterParserTest {
    @Test
    fun readsDownloadEntriesAndSkipsDisabledOrIncompletePartitions() {
        val parsed = ScatterParser.parse("""
            - partition_index: SYS0
              partition_name: boot_a
              file_name: "boot.img"
              is_download: true
            - partition_index: SYS1
              partition_name: userdata
              file_name: NONE
              is_download: true
            - partition_index: SYS2
              partition_name: nvram
              file_name: nvram.img
              is_download: false
            - partition_index: SYS3
              partition_name: recovery
              file_name: recovery.img
              is_download: true
        """.trimIndent())
        assertEquals(listOf(ScatterParser.Entry("boot_a", "boot.img"), ScatterParser.Entry("recovery", "recovery.img")), parsed)
    }

    @Test
    fun rejectsUnsafeNamesAndMalformedPartitionIdentifiers() {
        val candidates = listOf("../boot.img", "..\\boot.img", "/boot.img", "C:boot.img", "two words.img", "boot.img;cmd", "..", ".")
        candidates.forEachIndexed { index, file ->
            val input = "- partition_index: $index\n partition_name: boot$index\n file_name: $file\n is_download: true"
            assertTrue(ScatterParser.parse(input).isEmpty(), "accepted unsafe filename $file")
        }
        val badPartition = "- partition_index: 1\n partition_name: ../boot\n file_name: boot.img\n is_download: true"
        assertTrue(ScatterParser.parse(badPartition).isEmpty())
    }

    @Test
    fun matchesGeneratedScatterRowsWithoutReorderingOrLosingFields() {
        val rows = (0 until 256).joinToString("\n") { index ->
            "- partition_index: $index\n  partition_name: part_$index\n  file_name: image_$index.bin\n  is_download: true"
        }
        val parsed = ScatterParser.parse(rows)
        assertEquals(256, parsed.size)
        parsed.forEachIndexed { index, entry ->
            assertEquals("part_$index", entry.partition)
            assertEquals("image_$index.bin", entry.fileName)
        }
    }

    @Test
    fun boundsInputSizeAndPartitionCount() {
        assertFailsWith<IllegalArgumentException> { ScatterParser.parse("x".repeat(4 * 1024 * 1024 + 1)) }
        val input = (0..4096).joinToString("\n") { index ->
            "- partition_index: $index\n partition_name: p$index\n file_name: f$index.img\n is_download: true"
        }
        assertFailsWith<IllegalArgumentException> { ScatterParser.parse(input) }
    }
}
