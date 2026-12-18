package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AdbFramedTransportTest {
    @Test
    fun writesHeaderAndPayloadAsSeparateTransfers() {
        val bytes = RecordingBytes()
        val message = AdbMessage(AdbMessage.A_AUTH, 2, payload = ByteArray(256) { it.toByte() })
        AdbFramedTransport(bytes).write(message, 4096)
        assertEquals(listOf(24, 256), bytes.writes.map { it.size })
        assertContentEquals(message.encode(), bytes.writes.reduce { a, b -> a + b })
    }

    @Test
    fun emitsOnlyTheHeaderForEmptyPayload() {
        val bytes = RecordingBytes()
        AdbFramedTransport(bytes).write(AdbMessage(AdbMessage.A_OKAY, 1, 2), 4096)
        assertEquals(listOf(24), bytes.writes.map { it.size })
    }

    @Test
    fun rejectsHostileHeaderBeforeRequestingPayload() {
        val header = AdbMessage(AdbMessage.A_AUTH).encode().copyOf()
        repeat(4) { header[12 + it] = 0xff.toByte() }
        val bytes = RecordingBytes(listOf(header))
        assertFailsWith<IllegalArgumentException> { AdbFramedTransport(bytes).read() }
        assertEquals(listOf(24), bytes.reads)
    }

    @Test
    fun readsPayloadAndChecksItsChecksum() {
        val message = AdbMessage(AdbMessage.A_AUTH, 1, payload = ByteArray(20) { it.toByte() })
        val encoded = message.encode()
        val good = RecordingBytes(listOf(encoded.copyOfRange(0, 24), encoded.copyOfRange(24, encoded.size)))
        assertContentEquals(message.payload, AdbFramedTransport(good).read().payload)
        val corrupt = RecordingBytes(listOf(encoded.copyOfRange(0, 24), ByteArray(20)))
        assertFailsWith<IllegalArgumentException> { AdbFramedTransport(corrupt).read() }
    }

    private class RecordingBytes(private val incoming: List<ByteArray> = emptyList()) : AdbByteTransport {
        val reads = mutableListOf<Int>()
        val writes = mutableListOf<ByteArray>()
        private var index = 0
        override fun readExactly(size: Int): ByteArray { reads += size; return incoming[index++] }
        override fun writeTransfer(bytes: ByteArray) { writes += bytes.copyOf() }
    }
}
