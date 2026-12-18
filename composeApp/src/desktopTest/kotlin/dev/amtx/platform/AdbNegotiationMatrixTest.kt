package dev.amtx.platform

import dev.amtx.domain.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@RunWith(Parameterized::class)
class AdbNegotiationMatrixTest(private val remoteLimit: Int, private val mode: String, private val authenticate: Boolean, private val bootloader: Boolean) {
    @Test
    fun negotiatesAuthenticatesAndRespectsServicePayloadLimit() {
        val token = AdbMessage(AdbMessage.A_AUTH, 1, payload = ByteArray(20))
        val messages = mutableListOf<AdbMessage>()
        if (authenticate) messages += token
        messages += AdbMessage(AdbMessage.A_CNXN, 0x01000000, remoteLimit.toLong(), (mode + "::ro.product.model=Matrix;").encodeToByteArray())
        messages += AdbMessage(AdbMessage.A_OKAY, 9, 1)
        val writes = mutableListOf<AdbMessage>()
        val transport = object : AdbMessageTransport {
            override fun read() = if (messages.isEmpty()) throw AdbReadException("device disconnected") else messages.removeAt(0)
            override fun write(message: AdbMessage, maxPayloadBytes: Int) {
                assertTrue(message.payload.size <= maxPayloadBytes)
                writes += message
            }
        }
        val auth = object : AdbAuthenticator {
            override fun sign(token: ByteArray) = ByteArray(256)
            override fun publicKeyPayload() = byteArrayOf(1, 0)
        }
        val session = AdbSession(transport, auth)
        assertEquals(minOf(remoteLimit, 4096), session.connect().maxPayload)
        val serviceSize = (if (bootloader) "reboot:bootloader" else "reboot:").length + 1
        if (remoteLimit < serviceSize) {
            assertFailsWith<IllegalArgumentException> { session.reboot(bootloader) }
            assertTrue(writes.none { it.command == AdbMessage.A_OPEN })
        } else {
            assertTrue(session.reboot(bootloader).contains("accepted"))
            assertEquals(serviceSize, writes.last().payload.size)
        }
        assertEquals(if (authenticate) 1 else 0, writes.count { it.command == AdbMessage.A_AUTH })
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "limit={0} mode={1} auth={2} bootloader={3}")
        fun cases(): List<Array<Any>> = buildList {
            for (limit in listOf(1, 8, 16, 17, 18, 23, 24, 63, 64, 127, 255, 256, 4095, 4096, 65536, 1048576))
                for (mode in listOf("device", "recovery"))
                    for (authenticate in listOf(false, true))
                        for (bootloader in listOf(false, true)) add(arrayOf(limit, mode, authenticate, bootloader))
        }
    }
}
