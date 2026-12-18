package dev.amtx.platform

import java.util.ArrayDeque
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Exercises the real JNI callback port without claiming Android USB hardware validation. */
class AndroidMtkTransportTest {
    @Test
    fun daOperationsRejectInvalidRequestsBeforeUsbCommands() {
        val transport = ScriptedMtkTransport()
        val listener = MtkProgressListener { _, _ -> }
        val operations = listOf<() -> Unit>(
            { NativeEngine.bindings.listMtkPartitionsUsb(transport, 0, byteArrayOf(), null) },
            { NativeEngine.bindings.listMtkPartitionsUsb(transport, 0, byteArrayOf(1), byteArrayOf()) },
            { NativeEngine.bindings.flashMtkPartitionUsb(transport, 0, byteArrayOf(1), null, "../boot", "missing.img", listener) },
            { NativeEngine.bindings.readMtkPartitionUsb(transport, 0, byteArrayOf(1), null, "boot", "unused.img", 0, listener) },
            { NativeEngine.bindings.readMtkPartitionUsb(transport, 0, byteArrayOf(1), null, "boot", "unused.img", -1, listener) },
            { NativeEngine.bindings.eraseMtkPartitionUsb(transport, 0, byteArrayOf(1), null, "boot\u0000", listener) },
            { NativeEngine.bindings.eraseMtkPartitionUsb(transport, 2, byteArrayOf(1), null, "boot", listener) },
            { NativeEngine.bindings.flashMtkPartitionUsb(transport, 0, byteArrayOf(1), null, "boot", "bad\u0000path", listener) },
        )
        operations.forEach { operation -> assertFailsWith<IllegalStateException> { operation() } }
        assertTrue(transport.commands.isEmpty())
        assertEquals(1, NativeEngine.bindings.apiVersion())
        assertTrue(NativeEngine.bindings.probeMtkUsb(ScriptedMtkTransport(), 0).isNotEmpty())
    }

    @Test
    fun invalidDaFailsBeforeHandshakeAndNextCallRemainsUsable() {
        val transport = ScriptedMtkTransport()
        assertFailsWith<IllegalStateException> {
            NativeEngine.bindings.listMtkPartitionsUsb(transport, 0, byteArrayOf(1), null)
        }
        assertTrue(transport.commands.isEmpty())
        assertTrue(NativeEngine.bindings.probeMtkUsb(ScriptedMtkTransport(), 0).isNotEmpty())
    }

    @Test
    fun identificationHandlesFragmentedAndCoalescedUsbReplies() {
        for (fragmentSize in listOf(1, 3, 16384)) {
            val transport = ScriptedMtkTransport(fragmentSize)
            val response = NativeEngine.bindings.probeMtkUsb(transport, 0).decodeToString()
            assertEquals("AMTXMTK\t1\nmode\tBROM\nhw_code\t1234\nhw_subcode\t0001\nhw_version\t0002\nsw_version\t0003\nsoc\tUnknown\n", response)
            assertEquals(listOf(0xa0, 0x0a, 0x50, 0x05, 0xd8, 0xfd, 0xfc, 0xe7, 0xe1), transport.commands)
            assertTrue(transport.pending.isEmpty())
        }
    }

    @Test
    fun readsRespectEndpointPacketBoundariesWithoutOversizedWaiting() {
        for (packetSize in listOf(8, 64, 512, 1024)) {
            for (fragmentSize in listOf(1, 3, 16384)) {
                val transport = ScriptedMtkTransport(fragmentSize, packetSize = packetSize, strictPacketReads = true)
                assertTrue(NativeEngine.bindings.probeMtkUsb(transport, 0).isNotEmpty())
                assertTrue(transport.pending.isEmpty())
            }
        }
    }

    @Test
    fun impossibleTransferLengthsFailWithoutPoisoningJniThread() {
        assertFailsWith<IllegalStateException> {
            NativeEngine.bindings.probeMtkUsb(ScriptedMtkTransport(16384, invalidReadLength = true), 0)
        }
        assertEquals(1, NativeEngine.bindings.apiVersion())
        assertTrue(NativeEngine.bindings.probeMtkUsb(ScriptedMtkTransport(), 0).isNotEmpty())
    }

    @Test
    fun callbackExceptionsAreContainedAndNextSessionWorks() {
        assertFailsWith<IllegalStateException> {
            NativeEngine.bindings.probeMtkUsb(ScriptedMtkTransport(throwOnWrite = true), 0)
        }
        assertTrue(NativeEngine.bindings.probeMtkUsb(ScriptedMtkTransport(), 0).isNotEmpty())
    }

    @Test
    fun invalidModeAndDaModeNeverIssueUsbCommands() {
        val transport = ScriptedMtkTransport()
        for (mode in listOf(-1, 2, 3)) {
            assertFailsWith<IllegalStateException> { NativeEngine.bindings.probeMtkUsb(transport, mode) }
        }
        assertTrue(transport.commands.isEmpty())
    }

    @Test
    fun missingCallbackMethodsFailBeforeUsbAndLeaveThreadUsable() {
        assertFailsWith<NoSuchMethodError> { NativeEngine.bindings.probeMtkUsb(Any(), 0) }
        assertTrue(NativeEngine.bindings.probeMtkUsb(ScriptedMtkTransport(), 0).isNotEmpty())
    }
}

/** Public methods intentionally match the AndroidMtkUsbTransport JNI contract. */
class ScriptedMtkTransport(
    private val fragmentSize: Int = 16384,
    private val invalidReadLength: Boolean = false,
    private val throwOnWrite: Boolean = false,
    private val packetSize: Int = 64,
    private val strictPacketReads: Boolean = false,
) {
    val pending = ArrayDeque<Byte>()
    val commands = mutableListOf<Int>()

    fun getReadPacketSize(): Int = packetSize

    fun writeBulk(buffer: ByteArray, timeoutMs: Int): Int {
        check(timeoutMs in 1..10000)
        if (throwOnWrite) error("Simulated USB disconnect")
        check(buffer.size == 1)
        val command = buffer[0].toInt() and 0xff
        commands += command
        val reply = when (command) {
            0xa0, 0x0a, 0x50, 0x05 -> byteArrayOf((command xor 0xff).toByte())
            0xd8 -> byteArrayOf(0xd8.toByte(), 0, 0, 0, 0, 0, 0)
            0xfd -> byteArrayOf(0xfd.toByte(), 0x12, 0x34, 0, 0)
            0xfc -> byteArrayOf(0xfc.toByte(), 0, 1, 0, 2, 0, 3, 0, 0)
            0xe7 -> byteArrayOf(0xe7.toByte(), 0, 0, 0, 32) + ByteArray(34)
            0xe1 -> byteArrayOf(0xe1.toByte(), 0, 0, 0, 16) + ByteArray(18)
            else -> error("Unexpected command $command")
        }
        reply.forEach(pending::addLast)
        return buffer.size
    }

    fun readBulk(buffer: ByteArray, timeoutMs: Int): Int {
        check(timeoutMs in 1..10000)
        if (pending.isEmpty()) return -1
        if (strictPacketReads) {
            check(buffer.size % packetSize == 0)
            // A packet-aligned response need not include a short packet/ZLP.
            // Waiting beyond this transaction can stall the peer awaiting our ACK.
            val responseRequestLimit = ((pending.size + packetSize - 1) / packetSize) * packetSize
            check(buffer.size <= responseRequestLimit) { "Oversized USB request waits beyond the current response" }
        }
        if (invalidReadLength) { pending.clear(); return buffer.size + 1 }
        val count = minOf(fragmentSize, buffer.size, pending.size)
        repeat(count) { buffer[it] = pending.removeFirst() }
        return count
    }

    @Suppress("UNUSED_PARAMETER")
    fun control(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray, timeoutMs: Int): Int =
        error("Identification must not issue control requests through the native port")
}
