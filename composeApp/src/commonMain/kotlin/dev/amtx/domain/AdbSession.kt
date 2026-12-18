package dev.amtx.domain

interface AdbMessageTransport {
    fun read(): AdbMessage
    fun write(message: AdbMessage, maxPayloadBytes: Int)
}

interface AdbAuthenticator {
    fun sign(token: ByteArray): ByteArray
    fun publicKeyPayload(): ByteArray
}

class AdbReadException(message: String) : IllegalStateException(message)
class AdbAuthorizationRequired : IllegalStateException("Unlock the target, approve its USB debugging prompt, then refresh devices")

data class AdbPeer(val state: String, val product: String, val maxPayload: Int)

/** One authenticated legacy-checksum ADB connection. Services are opened explicitly and bounded. */
class AdbSession(private val transport: AdbMessageTransport, private val authenticator: AdbAuthenticator) {
    private var peer: AdbPeer? = null

    /** Legacy shell output only; this service does not provide the command's exit status. */
    fun shell(command: String, checkActive: () -> Unit = {}): String {
        ToolkitProtocol.validateCommand(command)
        checkActive()
        val connected = connect()
        checkActive()
        check(connected.state in setOf("device", "recovery", "rescue")) { "Shell service is unavailable in ${connected.state} mode" }
        val localId = 1L
        var remoteId: Long? = null
        var closed = false
        val chunks = mutableListOf<ByteArray>()
        var outputSize = 0
        val started = kotlin.time.TimeSource.Monotonic.markNow()
        send(AdbMessage(AdbMessage.A_OPEN, localId, 0, ("shell:" + command + '\u0000').encodeToByteArray()))
        try {
            val ack = transport.read()
            require(ack.arg1 == localId) { "ADB shell response belongs to a different stream" }
            check(ack.command != AdbMessage.A_CLSE) { "ADB rejected the shell service" }
            require(ack.command == AdbMessage.A_OKAY && ack.arg0 > 0 && ack.payload.isEmpty()) { "Invalid ADB shell acknowledgement" }
            remoteId = ack.arg0
            repeat(1024) {
                checkActive()
                check(started.elapsedNow().inWholeMilliseconds < 60_000) { "ADB shell exceeded its time limit" }
                val response = transport.read()
                checkActive()
                require(response.arg0 == remoteId && response.arg1 == localId) { "ADB shell response belongs to a different stream" }
                when (response.command) {
                    AdbMessage.A_WRTE -> {
                        require(response.payload.size <= RECEIVE_LIMIT && outputSize + response.payload.size <= 128 * 1024) { "ADB shell output exceeds 128 KiB" }
                        chunks += response.payload.copyOf()
                        outputSize += response.payload.size
                        send(AdbMessage(AdbMessage.A_OKAY, localId, remoteId))
                    }
                    AdbMessage.A_CLSE -> {
                        require(response.payload.isEmpty()) { "Invalid ADB shell close frame" }
                        send(AdbMessage(AdbMessage.A_CLSE, localId, remoteId))
                        closed = true
                        val bytes = ByteArray(outputSize)
                        var offset = 0
                        chunks.forEach { it.copyInto(bytes, offset); offset += it.size }
                        return bytes.decodeToString()
                    }
                    else -> error("Unexpected ADB shell response")
                }
            }
            error("ADB shell exceeded its frame limit")
        } finally {
            if (!closed && remoteId != null) runCatching { send(AdbMessage(AdbMessage.A_CLSE, localId, remoteId)) }
        }
    }

    fun connect(): AdbPeer {
        peer?.let { return it }
        send(AdbMessage(AdbMessage.A_CNXN, VERSION, RECEIVE_LIMIT.toLong(), "host::".encodeToByteArray()))
        var signatureSent = false
        var publicKeySent = false
        repeat(MAX_HANDSHAKE_REPLIES) {
            val response = try {
                transport.read()
            } catch (timeout: AdbReadException) {
                if (publicKeySent) throw AdbAuthorizationRequired()
                throw timeout
            }
            when (response.command) {
                AdbMessage.A_CNXN -> {
                    require(response.arg0 in VERSION..0xffff_ffffL) { "ADB protocol version is unsupported" }
                    require(response.arg1 in 1..0xffff_ffffL) { "ADB peer advertised an invalid payload size" }
                    val negotiated = minOf(response.arg1, RECEIVE_LIMIT.toLong()).toInt()
                    val banner = response.payload.decodeToString().trimEnd('\u0000')
                    require('\u0000' !in banner) { "ADB banner contains embedded NUL characters" }
                    val pieces = banner.split("::", limit = 2)
                    require(pieces.size == 2 && pieces[0] in setOf("device", "recovery", "sideload", "rescue", "bootloader")) { "ADB peer is not a recognized device" }
                    val properties = pieces[1].split(';').mapNotNull { property ->
                        val pair = property.split('=', limit = 2)
                        if (pair.size == 2) pair[0] to pair[1] else null
                    }.toMap()
                    val product = listOf("ro.product.model", "ro.product.name", "ro.product.device")
                        .firstNotNullOfOrNull { properties[it]?.takeIf(String::isNotBlank) } ?: "Android device"
                    return AdbPeer(pieces[0], product, negotiated).also { peer = it }
                }
                AdbMessage.A_AUTH -> {
                    require(response.arg0 == AdbMessage.AUTH_TOKEN.toLong() && response.arg1 == 0L) { "Unsupported ADB authentication request" }
                    require(response.payload.size == 20) { "ADB challenge has an unexpected size" }
                    when {
                        !signatureSent -> {
                            val signature = authenticator.sign(response.payload.copyOf())
                            require(signature.size == 256) { "ADB host signature must be 256 bytes" }
                            send(AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_SIGNATURE.toLong(), 0, signature))
                            signatureSent = true
                        }
                        !publicKeySent -> {
                            val publicKey = authenticator.publicKeyPayload()
                            require(publicKey.size in 2..RECEIVE_LIMIT && publicKey.last() == 0.toByte()) { "ADB public key payload is invalid" }
                            send(AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_RSA_PUBLIC_KEY.toLong(), 0, publicKey))
                            publicKeySent = true
                        }
                        else -> throw AdbAuthorizationRequired()
                    }
                }
                AdbMessage.A_STLS -> error("This USB peer requires TLS, which this ADB connector does not yet support")
                else -> error("Unexpected ADB handshake command")
            }
        }
        error("ADB handshake exceeded its response limit")
    }

    fun reboot(toBootloader: Boolean = false): String {
        val connected = connect()
        check(connected.state in setOf("device", "recovery", "rescue")) { "Reboot service is unavailable in " + connected.state + " mode" }
        val service = (if (toBootloader) "reboot:bootloader" else "reboot:") + '\u0000'
        val stream = 1L
        send(AdbMessage(AdbMessage.A_OPEN, stream, 0, service.encodeToByteArray()))
        val response = transport.read()
        require(response.arg1 == stream) { "ADB response belongs to a different stream" }
        return when (response.command) {
            AdbMessage.A_OKAY -> {
                require(response.arg0 > 0 && response.payload.isEmpty()) { "ADB stream acknowledgement is invalid" }
                awaitRebootService(stream, response.arg0)
            }
            AdbMessage.A_CLSE -> error("ADB rejected the reboot service")
            else -> error("Unexpected ADB response while opening the reboot service")
        }
    }

    private fun awaitRebootService(localId: Long, remoteId: Long): String {
        val output = StringBuilder()
        val accepted = "ADB reboot service accepted the request; device reboot completion is not verified."
        repeat(64) {
            val response = try {
                transport.read()
            } catch (closed: AdbReadException) {
                check(output.isBlank()) { "Reboot service returned: " + output }
                return accepted
            }
            require(response.arg0 == remoteId && response.arg1 == localId) { "ADB response belongs to a different stream" }
            when (response.command) {
                AdbMessage.A_WRTE -> {
                    require(output.length + response.payload.size <= RECEIVE_LIMIT) { "Reboot service returned too much output" }
                    output.append(response.payload.decodeToString())
                    send(AdbMessage(AdbMessage.A_OKAY, localId, remoteId))
                }
                AdbMessage.A_CLSE -> {
                    send(AdbMessage(AdbMessage.A_CLSE, localId, remoteId))
                    check(output.isBlank()) { "Reboot service returned: " + output }
                    return accepted
                }
                else -> error("Unexpected ADB reboot service response")
            }
        }
        error("ADB reboot service exceeded its response limit")
    }

    private fun send(message: AdbMessage) {
        val limit = peer?.maxPayload ?: RECEIVE_LIMIT
        require(message.payload.size <= limit) { "ADB service exceeds the peer's payload limit" }
        transport.write(message, limit)
    }

    private companion object {
        const val VERSION = 0x01000000L
        const val RECEIVE_LIMIT = AdbMessage.MAX_PRECONNECT_PAYLOAD
        const val MAX_HANDSHAKE_REPLIES = 8
    }
}
