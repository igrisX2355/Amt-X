package dev.amtx.domain

interface AdbByteTransport {
    fun readExactly(size: Int): ByteArray
    /** Each call preserves a USB transfer boundary, including any required trailing ZLP. */
    fun writeTransfer(bytes: ByteArray)
}

class AdbFramedTransport(private val bytes: AdbByteTransport) : AdbMessageTransport {
    override fun read(): AdbMessage {
        val header = bytes.readExactly(AdbMessage.HEADER_SIZE)
        val size = AdbMessage.payloadSize(header)
        val payload = if (size > 0) bytes.readExactly(size) else byteArrayOf()
        require(payload.size == size) { "ADB transport returned a truncated payload" }
        return AdbMessage.decode(header + payload)
    }

    override fun write(message: AdbMessage, maxPayloadBytes: Int) {
        val encoded = message.encode(maxPayloadBytes = maxPayloadBytes)
        bytes.writeTransfer(encoded.copyOfRange(0, AdbMessage.HEADER_SIZE))
        if (message.payload.isNotEmpty()) bytes.writeTransfer(encoded.copyOfRange(AdbMessage.HEADER_SIZE, encoded.size))
    }
}
