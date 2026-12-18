package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AdbMessageTest {
    @Test
    fun roundTripsGeneratedMessagesAcrossPayloadLengthsAndUnsignedWords() {
        val commands = listOf(AdbMessage.A_SYNC, AdbMessage.A_CNXN, AdbMessage.A_AUTH, AdbMessage.A_OPEN, AdbMessage.A_OKAY, AdbMessage.A_CLSE, AdbMessage.A_WRTE, AdbMessage.A_STLS)
        for (length in 0..256) {
            val payload = ByteArray(length) { ((it * 37 + length * 11) and 0xff).toByte() }
            val command = commands[length % commands.size]
            val message = AdbMessage(command, 0xffff_ffffL - length, length.toLong(), payload)
            val decoded = AdbMessage.decode(message.encode())
            assertEquals(command, decoded.command)
            assertEquals(message.arg0, decoded.arg0)
            assertEquals(message.arg1, decoded.arg1)
            assertContentEquals(payload, decoded.payload)
        }
    }

    @Test
    fun enforcesPreconnectAndNegotiatedPayloadBounds() {
        val largestInitial = AdbMessage(AdbMessage.A_CNXN, payload = ByteArray(AdbMessage.MAX_PRECONNECT_PAYLOAD))
        assertEquals(AdbMessage.MAX_PRECONNECT_PAYLOAD, AdbMessage.decode(largestInitial.encode()).payload.size)
        assertFailsWith<IllegalArgumentException> {
            AdbMessage(AdbMessage.A_CNXN, payload = ByteArray(AdbMessage.MAX_PRECONNECT_PAYLOAD + 1)).encode()
        }
        val negotiated = AdbMessage(AdbMessage.A_WRTE, payload = ByteArray(AdbMessage.MAX_SUPPORTED_PAYLOAD))
        assertEquals(AdbMessage.MAX_SUPPORTED_PAYLOAD, AdbMessage.decode(negotiated.encode(maxPayloadBytes = AdbMessage.MAX_SUPPORTED_PAYLOAD), AdbMessage.MAX_SUPPORTED_PAYLOAD).payload.size)
        assertFailsWith<IllegalArgumentException> { AdbMessage.decode(negotiated.encode(maxPayloadBytes = AdbMessage.MAX_SUPPORTED_PAYLOAD), AdbMessage.MAX_PRECONNECT_PAYLOAD) }
    }

    @Test
    fun rejectsCorruptMagicChecksumLengthAndTruncation() {
        val valid = AdbMessage(AdbMessage.A_OPEN, 5, payload = byteArrayOf(1, 2, 3)).encode()
        for (offset in listOf(16, 20)) {
            val corrupt = valid.copyOf()
            corrupt[offset] = (corrupt[offset].toInt() xor 1).toByte()
            assertFailsWith<IllegalArgumentException> { AdbMessage.decode(corrupt) }
        }
        assertFailsWith<IllegalArgumentException> { AdbMessage.decode(valid.copyOf(valid.size - 1)) }
        assertFailsWith<IllegalArgumentException> { AdbMessage.decode(valid + byteArrayOf(0)) }
        val hostileLength = valid.copyOf()
        repeat(4) { hostileLength[12 + it] = 0xff.toByte() }
        assertFailsWith<IllegalArgumentException> { AdbMessage.payloadSize(hostileLength.copyOf(AdbMessage.HEADER_SIZE)) }
        assertFailsWith<IllegalArgumentException> { AdbMessage.payloadSize(valid.copyOf(AdbMessage.HEADER_SIZE), 2) }
        for (size in 0 until AdbMessage.HEADER_SIZE) {
            assertFailsWith<IllegalArgumentException> { AdbMessage.decode(valid.copyOf(size)) }
        }
    }

    @Test
    fun honorsChecksumSkipAndUnsignedHeaderValidation() {
        val frame = AdbMessage(AdbMessage.A_CNXN, 0, 0xffff_ffffL, byteArrayOf(4, 8, 15, 16, 23, 42)).encode(skipChecksum = true)
        val decoded = AdbMessage.decode(frame, skipChecksum = true)
        assertEquals(0xffff_ffffL, decoded.arg1)
        assertFailsWith<IllegalArgumentException> { AdbMessage.decode(frame) }
        assertFailsWith<IllegalArgumentException> { AdbMessage(AdbMessage.A_CNXN, arg0 = -1).encode() }
        assertFailsWith<IllegalArgumentException> { AdbMessage(AdbMessage.A_CNXN, arg1 = 0x1_0000_0000L).encode() }
    }
}
