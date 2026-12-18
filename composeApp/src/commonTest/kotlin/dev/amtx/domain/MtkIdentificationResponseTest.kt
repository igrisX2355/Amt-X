package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MtkIdentificationResponseTest {
    private val valid = "AMTXMTK\t1\nmode\tBROM\nhw_code\t1234\nhw_subcode\t0001\nhw_version\t0002\nsw_version\t0003\nsoc\tUnknown\n"

    @Test fun decodesHardwareIdentity() {
        assertEquals("Connection mode: BROM\nSoC: Unknown\nHardware code: 0x1234\nHardware subcode: 0x0001\nHardware version: 0x0002\nSoftware version: 0x0003", MtkIdentificationResponse.parse(valid))
    }

    @Test fun rejectsMalformedOrAmbiguousIdentity() {
        listOf(
            valid + "mode\tBROM\n", valid + "\n", valid.dropLast(1),
            valid.replace("AMTXMTK\t1", "AMTXMTK\t2"), valid.replace("1234", "ffff"),
            valid.replace("BROM", "Invalid"), valid.replace("soc\tUnknown\n", ""),
            valid.replace("Unknown", "x".repeat(16384)), valid.replace("Unknown", "bad\u0000value"),
        ).forEach { assertFailsWith<IllegalArgumentException> { MtkIdentificationResponse.parse(it) } }
    }
}
