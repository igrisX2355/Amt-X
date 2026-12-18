package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScatterMatcherTest {
    @Test
    fun matchesNamesAcrossWindowsAndUnixPaths() {
        val result = ScatterMatcher.match(
            listOf(ScatterMatcher.Entry("boot", "boot.img"), ScatterMatcher.Entry("vendor", "vendor.img")),
            listOf("C:\\rom\\boot.img", "/rom/vendor.img")
        )
        assertEquals("C:\\rom\\boot.img", result[0].path)
        assertEquals("/rom/vendor.img", result[1].path)
    }

    @Test
    fun leavesMissingAndAmbiguousNamesUnmatched() {
        val result = ScatterMatcher.match(
            listOf(ScatterMatcher.Entry("boot", "boot.img"), ScatterMatcher.Entry("system", "system.img")),
            listOf("a/boot.img", "b/boot.img")
        )
        assertNull(result[0].path)
        assertNull(result[1].path)
    }

    @Test
    fun mapsLargeDirectoryWithoutCrossMatching() {
        val entries = (0 until 256).map { ScatterMatcher.Entry("part_" + it, "image_" + it + ".img") }
        val files = entries.reversed().mapIndexed { index, entry -> "firmware/" + index + "/" + entry.fileName }
        val result = ScatterMatcher.match(entries, files)
        assertEquals(256, result.size)
        entries.forEachIndexed { index, entry ->
            assertEquals("firmware/" + (255 - index) + "/" + entry.fileName, result[index].path)
        }
    }

    @Test
    fun handlesCaseSensitiveAndEmptyInputs() {
        assertEquals(emptyList(), ScatterMatcher.match(emptyList(), emptyList()))
        val result = ScatterMatcher.match(listOf(ScatterMatcher.Entry("boot", "BOOT.img")), listOf("boot.img"))
        assertNull(result.single().path)
    }

    @Test
    fun catalogMatchingReportsMissingAndDuplicateImages() {
        val entries = listOf(
            ScatterParser.Entry("boot", "boot.img"),
            ScatterParser.Entry("vendor", "vendor.img"),
            ScatterParser.Entry("system", "system.img"),
        )
        val images = listOf(
            FirmwareImage("boot.img", "content://one"),
            FirmwareImage("vendor.img", "content://a"),
            FirmwareImage("vendor.img", "content://b"),
        )
        val matches = ScatterMatcher.matchCatalog(entries, images)
        assertEquals(ScatterMatcher.Status.MATCHED, matches[0].status)
        assertEquals("content://one", matches[0].path)
        assertEquals(ScatterMatcher.Status.AMBIGUOUS, matches[1].status)
        assertNull(matches[1].path)
        assertEquals(ScatterMatcher.Status.MISSING, matches[2].status)
        assertNull(matches[2].path)
    }

}
