package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MtkPartitionResponseTest {
    @Test
    fun parsesValidatedPartitionGeometry() {
        val parsed = MtkPartitionResponse.parse("AMTXPART\t1\nboot\t4096\t8192\nuserdata\t12288\t4096\n")
        assertEquals(listOf(MtkPartition("boot", 4096, 8192), MtkPartition("userdata", 12288, 4096)), parsed)
    }

    @Test
    fun rejectsMalformedOrUnsafePartitionRecords() {
        listOf(
            "AMTXPART\t2\nboot\t0\t1\n",
            "AMTXPART\t1\n../boot\t0\t1\n",
            "AMTXPART\t1\nboot\t0\t1\nboot\t2\t1\n",
            "AMTXPART\t1\nboot\t18446744073709551615\t1\n",
            "AMTXPART\t1\nboot\t9223372036854775807\t1\n",
            "AMTXPART\t1\nboot\t0\t0\n",
            "AMTXPART\t1\nboot\t0\t1",
        ).forEach { assertFailsWith<IllegalArgumentException> { MtkPartitionResponse.parse(it) } }
    }
}
