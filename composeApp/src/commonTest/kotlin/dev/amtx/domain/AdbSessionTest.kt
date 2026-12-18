package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AdbSessionTest {
    @Test
    fun shellAcknowledgesFramesClosesAndDecodesSplitUtf8AfterAssembly() {
        val utf8 = "phone €".encodeToByteArray()
        val transport = FakeTransport(listOf(cnxn("device::"), AdbMessage(AdbMessage.A_OKAY, 9, 1),
            AdbMessage(AdbMessage.A_WRTE, 9, 1, utf8.copyOfRange(0, utf8.size - 1)),
            AdbMessage(AdbMessage.A_WRTE, 9, 1, utf8.copyOfRange(utf8.size - 1, utf8.size)),
            AdbMessage(AdbMessage.A_CLSE, 9, 1)))
        assertEquals("phone €", AdbSession(transport, FakeAuthenticator()).shell("getprop ro.product.model"))
        assertEquals("shell:getprop ro.product.model\u0000", transport.writes[1].payload.decodeToString())
        assertEquals(listOf(AdbMessage.A_OKAY, AdbMessage.A_OKAY, AdbMessage.A_CLSE), transport.writes.takeLast(3).map { it.command })
    }

    @Test
    fun shellRejectsTimeoutWrongStreamAndOversizedOutputAndClosesStream() {
        val prefix = listOf(cnxn("device::"), AdbMessage(AdbMessage.A_OKAY, 9, 1))
        for (responses in listOf(
            emptyList(),
            listOf(AdbMessage(AdbMessage.A_WRTE, 10, 1, byteArrayOf(1))),
            List(33) { AdbMessage(AdbMessage.A_WRTE, 9, 1, ByteArray(4096)) },
        )) {
            val transport = FakeTransport(prefix + responses)
            assertFails { AdbSession(transport, FakeAuthenticator()).shell("getprop") }
            assertEquals(AdbMessage.A_CLSE, transport.writes.last().command)
        }
    }

    @Test
    fun shellCancellationClosesOpenedStreamAndRejectedServiceDoesNotSucceed() {
        val transport = FakeTransport(listOf(cnxn("device::"), AdbMessage(AdbMessage.A_OKAY, 9, 1)))
        var checks = 0
        assertFailsWith<kotlinx.coroutines.CancellationException> {
            AdbSession(transport, FakeAuthenticator()).shell("getprop") {
                if (++checks > 2) throw kotlinx.coroutines.CancellationException("cancelled")
            }
        }
        assertEquals(AdbMessage.A_CLSE, transport.writes.last().command)
        val rejected = FakeTransport(listOf(cnxn("device::"), AdbMessage(AdbMessage.A_CLSE, 0, 1)))
        assertFailsWith<IllegalStateException> { AdbSession(rejected, FakeAuthenticator()).shell("getprop") }
        val invalid = FakeTransport(emptyList())
        assertFailsWith<IllegalArgumentException> { AdbSession(invalid, FakeAuthenticator()).shell("bad\u0000command") }
        assertTrue(invalid.writes.isEmpty())
    }
    @Test
    fun connectsToDeviceAndParsesBannerProperties() {
        val transport = FakeTransport(listOf(cnxn("device::ro.product.model=Amt Phone;ro.product.name=amt;")))
        val peer = AdbSession(transport, FakeAuthenticator()).connect()
        assertEquals(AdbPeer("device", "Amt Phone", 4096), peer)
        assertEquals(AdbMessage.A_CNXN, transport.writes.single().command)
        assertEquals("host::", transport.writes.single().payload.decodeToString())
    }

    @Test
    fun authenticatesWithSignatureThenPublicKeyAndWaitsForDeviceApproval() {
        val token = ByteArray(20) { it.toByte() }
        val transport = FakeTransport(listOf(
            AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_TOKEN.toLong(), payload = token),
            AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_TOKEN.toLong(), payload = token),
            cnxn("device::ro.product.model=Test Phone;"),
        ))
        val auth = FakeAuthenticator()
        assertEquals("Test Phone", AdbSession(transport, auth).connect().product)
        assertEquals(listOf(AdbMessage.A_CNXN, AdbMessage.A_AUTH, AdbMessage.A_AUTH), transport.writes.map { it.command })
        assertEquals(AdbMessage.AUTH_SIGNATURE.toLong(), transport.writes[1].arg0)
        assertEquals(AdbMessage.AUTH_RSA_PUBLIC_KEY.toLong(), transport.writes[2].arg0)
        assertEquals(token.toList(), auth.signed.single().toList())
        assertTrue(transport.writes[2].payload.last() == 0.toByte())
    }

    @Test
    fun mapsApprovalTimeoutAndRejectsMalformedAuthenticationMessages() {
        val token = ByteArray(20)
        val transport = FakeTransport(listOf(
            AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_TOKEN.toLong(), payload = token),
            AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_TOKEN.toLong(), payload = token),
            null,
        ))
        assertFailsWith<AdbAuthorizationRequired> { AdbSession(transport, FakeAuthenticator()).connect() }
        assertFailsWith<IllegalArgumentException> {
            AdbSession(FakeTransport(listOf(AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_TOKEN.toLong(), payload = byteArrayOf(1)))), FakeAuthenticator()).connect()
        }
    }

    @Test
    fun opensOnlyTheSelectedRebootServiceAndValidatesStreamReply() {
        for ((bootloader, service) in listOf(false to "reboot:\u0000", true to "reboot:bootloader\u0000")) {
            val transport = FakeTransport(listOf(cnxn("device::ro.product.name=test;"), AdbMessage(AdbMessage.A_OKAY, 9, 1)))
            assertTrue(AdbSession(transport, FakeAuthenticator()).reboot(bootloader).contains("completion is not verified"))
            val open = transport.writes.last()
            assertEquals(AdbMessage.A_OPEN, open.command)
            assertEquals(service, open.payload.decodeToString())
            assertEquals(1L, open.arg0)
        }
        val wrongStream = FakeTransport(listOf(cnxn("device::"), AdbMessage(AdbMessage.A_OKAY, 9, 7)))
        assertFailsWith<IllegalArgumentException> { AdbSession(wrongStream, FakeAuthenticator()).reboot() }
        val rejected = FakeTransport(listOf(cnxn("device::"), AdbMessage(AdbMessage.A_CLSE, 0, 1)))
        assertFailsWith<IllegalStateException> { AdbSession(rejected, FakeAuthenticator()).reboot() }
    }

    @Test
    fun rejectsUnrecognizedPeerBannerAndUnsupportedTlsUpgrade() {
        assertFailsWith<IllegalArgumentException> { AdbSession(FakeTransport(listOf(cnxn("host::"))), FakeAuthenticator()).connect() }
        assertFailsWith<IllegalStateException> { AdbSession(FakeTransport(listOf(AdbMessage(AdbMessage.A_STLS, 0x01000000))), FakeAuthenticator()).connect() }
    }

    private fun cnxn(banner: String) = AdbMessage(AdbMessage.A_CNXN, 0x01000001, 4096, banner.encodeToByteArray())

    @Test
    fun drainsAndAcknowledgesServiceClosureWithoutClaimingPhysicalReboot() {
        val transport = FakeTransport(listOf(cnxn("device::"), AdbMessage(AdbMessage.A_OKAY, 9, 1), AdbMessage(AdbMessage.A_CLSE, 9, 1)))
        assertTrue(AdbSession(transport, FakeAuthenticator()).reboot().contains("completion is not verified"))
        assertEquals(AdbMessage.A_CLSE, transport.writes.last().command)
        assertEquals(9L, transport.writes.last().arg1)
    }

    @Test
    fun serviceErrorOutputIsNotReportedAsSuccessfulReboot() {
        val transport = FakeTransport(listOf(cnxn("device::"), AdbMessage(AdbMessage.A_OKAY, 9, 1), AdbMessage(AdbMessage.A_WRTE, 9, 1, "reboot failed: permission denied".encodeToByteArray()), AdbMessage(AdbMessage.A_CLSE, 9, 1)))
        val failure = assertFailsWith<IllegalStateException> { AdbSession(transport, FakeAuthenticator()).reboot() }
        assertTrue(failure.message.orEmpty().contains("permission denied"))
        assertEquals(listOf(AdbMessage.A_OKAY, AdbMessage.A_CLSE), transport.writes.takeLast(2).map { it.command })
    }

    @Test
    fun rejectsMismatchedStreamAfterOpenWasAcknowledged() {
        val transport = FakeTransport(listOf(cnxn("device::"), AdbMessage(AdbMessage.A_OKAY, 9, 1), AdbMessage(AdbMessage.A_CLSE, 10, 1)))
        assertFailsWith<IllegalArgumentException> { AdbSession(transport, FakeAuthenticator()).reboot() }
    }

    @Test
    fun doesNotResendPublicKeyIndefinitelyWhenAuthorizationIsRejected() {
        val challenge = AdbMessage(AdbMessage.A_AUTH, 1, payload = ByteArray(20))
        val transport = FakeTransport(listOf(challenge, challenge, challenge))
        assertFailsWith<AdbAuthorizationRequired> { AdbSession(transport, FakeAuthenticator()).connect() }
        assertEquals(1, transport.writes.count { it.arg0 == AdbMessage.AUTH_RSA_PUBLIC_KEY.toLong() })
    }

    @Test
    fun rejectsZeroPayloadAndObsoleteVersionNegotiation() {
        assertFailsWith<IllegalArgumentException> {
            AdbSession(FakeTransport(listOf(AdbMessage(AdbMessage.A_CNXN, 0x01000000, 0, "device::".encodeToByteArray()))), FakeAuthenticator()).connect()
        }
        assertFailsWith<IllegalArgumentException> {
            AdbSession(FakeTransport(listOf(AdbMessage(AdbMessage.A_CNXN, 0x00000001, 4096, "device::".encodeToByteArray()))), FakeAuthenticator()).connect()
        }
    }

    private class FakeAuthenticator : AdbAuthenticator {
        val signed = mutableListOf<ByteArray>()
        override fun sign(token: ByteArray): ByteArray { signed += token.copyOf(); return ByteArray(256) }
        override fun publicKeyPayload() = "public-key\u0000".encodeToByteArray()
    }

    private class FakeTransport(private val incoming: List<AdbMessage?>) : AdbMessageTransport {
        val writes = mutableListOf<AdbMessage>()
        private var index = 0
        override fun read(): AdbMessage = incoming.getOrNull(index++) ?: throw AdbReadException("timeout")
        override fun write(message: AdbMessage, maxPayloadBytes: Int) {
            require(message.payload.size <= maxPayloadBytes)
            writes += message
        }
    }
}
