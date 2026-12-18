package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A successful native transfer must still identify the exact operation and target. */
class MtkOperationResponseTest {
    private fun response(tag: String = "AMTXREAD", name: String = "boot_a", bytes: String = "33554432") =
        "$tag\t1\npartition\t$name\nbytes\t$bytes\n"

    @Test fun readsWritesAndEraseAcceptExactReportedCounts() {
        for (tag in listOf("AMTXREAD", "AMTXWRITE", "AMTXERASE")) {
            for (count in listOf(1L, 512L, 33554432L, Long.MAX_VALUE)) {
                assertEquals(count, MtkOperationResponse.parse(response(tag, bytes = count.toString()), tag, "boot_a"))
            }
        }
    }

    @Test fun mismatchedOperationPartitionSlotOrVersionCannotReportSuccess() {
        for (invalid in listOf(
            response("AMTXWRITE"), response(name = "boot_b"), response(name = "BOOT_A"),
            response(name = "boot"), response().replace("\t1\n", "\t2\n"),
            response().dropLast(1), response() + "extra\n", response() + "\n",
            response().replace("\n", "\r\n"), response().replace("partition\t", "target\t"),
        )) assertFailsWith<IllegalArgumentException>(invalid) {
            MtkOperationResponse.parse(invalid, "AMTXREAD", "boot_a")
        }
    }

    @Test fun invalidCountsAndOversizedRepliesCannotReportSuccess() {
        for (count in listOf("0", "-1", "+1", "01", "1.0", " 512", "512 ", "9223372036854775808", "9".repeat(20), "", "NaN")) {
            assertFailsWith<IllegalArgumentException>(count) {
                MtkOperationResponse.parse(response(bytes = count), "AMTXREAD", "boot_a")
            }
        }
        assertFailsWith<IllegalArgumentException> {
            MtkOperationResponse.parse(response(name = "x".repeat(513)), "AMTXREAD", "x".repeat(513))
        }
        assertFailsWith<IllegalArgumentException> {
            MtkOperationResponse.parse(response("UNKNOWN"), "UNKNOWN", "boot_a")
        }
    }

    @Test fun everySingleCharacterDeletionInAValidReplyIsRejectedOrChangesOnlyTheCount() {
        val original = response()
        for (index in original.indices) {
            val damaged = original.removeRange(index, index + 1)
            val numericStart = original.indexOf("33554432")
            if (index in numericStart until numericStart + 8) {
                val expected = "33554432".removeRange(index - numericStart, index - numericStart + 1).toLong()
                assertEquals(expected, MtkOperationResponse.parse(damaged, "AMTXREAD", "boot_a"))
            } else assertFailsWith<IllegalArgumentException>("Deleted offset $index") {
                MtkOperationResponse.parse(damaged, "AMTXREAD", "boot_a")
            }
        }
    }
}
