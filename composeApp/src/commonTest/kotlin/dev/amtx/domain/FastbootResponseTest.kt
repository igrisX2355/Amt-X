package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FastbootResponseTest {
    @Test
    fun parsesAllResponseKinds() {
        assertEquals(FastbootResponse.Okay("done"), parse("OKAYdone"))
        assertEquals(FastbootResponse.Fail("denied"), parse("FAILdenied"))
        assertEquals(FastbootResponse.Info("writing"), parse("INFOwriting"))
        assertEquals(FastbootResponse.Text("notice"), parse("TEXTnotice"))
        assertEquals(FastbootResponse.Data(0x1000), parse("DATA00001000"))
    }

    @Test
    fun parsesGeneratedDataSizesAtBoundaries() {
        val values = listOf(0L, 1L, 0x10L, 0xFFFFL, 0x7FFFFFFFL, 0xFFFFFFFFL)
        values.forEach { size ->
            val encoded = "DATA" + size.toString(16).padStart(8, '0')
            assertEquals(FastbootResponse.Data(size), parse(encoded))
        }
    }

    @Test
    fun parses4096GeneratedFastbootDataSizes() {
        (0L..4095L).forEach { size ->
            val encoded = "DATA" + size.toString(16).padStart(8, '0')
            assertEquals(FastbootResponse.Data(size), parse(encoded))
        }
    }

    @Test
    fun rejectsMalformedPacketsAndDataLengths() {
        listOf("", "OK", "NOPEbad", "DATA123", "DATA00000G00", "DATA00000000x")
            .forEach { assertFailsWith<IllegalArgumentException> { parse(it) } }
        assertEquals(FastbootResponse.Okay("x".repeat(252)), FastbootResponseParser.parse(("OKAY" + "x".repeat(252)).encodeToByteArray()))
        assertFailsWith<IllegalArgumentException> { FastbootResponseParser.parse(ByteArray(257)) }
    }

    private fun parse(text: String): FastbootResponse = FastbootResponseParser.parse(text.encodeToByteArray())
}
