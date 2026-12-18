package dev.amtx.domain

/** Bounded ADB transport frame codec shared by future desktop and Android USB transports. */
data class AdbMessage(
    val command: Int,
    val arg0: Long = 0,
    val arg1: Long = 0,
    val payload: ByteArray = byteArrayOf(),
) {
    fun encode(skipChecksum: Boolean = false, maxPayloadBytes: Int = MAX_PRECONNECT_PAYLOAD): ByteArray {
        validateWord(arg0, "arg0")
        validateWord(arg1, "arg1")
        require(payload.size <= maxPayloadBytes && payload.size <= MAX_SUPPORTED_PAYLOAD) { "ADB payload exceeds the negotiated limit" }
        val out = ByteArray(HEADER_SIZE + payload.size)
        writeWord(out, 0, command.toLong() and WORD_MASK)
        writeWord(out, 4, arg0)
        writeWord(out, 8, arg1)
        writeWord(out, 12, payload.size.toLong())
        writeWord(out, 16, if (skipChecksum) 0 else checksum(payload))
        writeWord(out, 20, (command.inv().toLong()) and WORD_MASK)
        payload.copyInto(out, HEADER_SIZE)
        return out
    }

    companion object {
        const val HEADER_SIZE = 24
        const val MAX_PRECONNECT_PAYLOAD = 4 * 1024
        const val MAX_SUPPORTED_PAYLOAD = 1024 * 1024

        const val A_SYNC = 0x434e5953
        const val A_CNXN = 0x4e584e43
        const val A_AUTH = 0x48545541
        const val A_OPEN = 0x4e45504f
        const val A_OKAY = 0x59414b4f
        const val A_CLSE = 0x45534c43
        const val A_WRTE = 0x45545257
        const val A_STLS = 0x534c5453

        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_RSA_PUBLIC_KEY = 3

        /** Validate the header before a transport allocates or reads its declared payload. */
        fun payloadSize(header: ByteArray, maxPayloadBytes: Int = MAX_PRECONNECT_PAYLOAD): Int {
            require(header.size == HEADER_SIZE) { "ADB header must be exactly 24 bytes" }
            val command = readWord(header, 0).toInt()
            require(readWord(header, 20) == (command.inv().toLong() and WORD_MASK)) { "ADB command magic is invalid" }
            val length = readWord(header, 12)
            require(length <= maxPayloadBytes.toLong() && length <= MAX_SUPPORTED_PAYLOAD.toLong()) { "ADB payload exceeds the negotiated limit" }
            return length.toInt()
        }

        fun decode(frame: ByteArray, maxPayloadBytes: Int = MAX_PRECONNECT_PAYLOAD, skipChecksum: Boolean = false): AdbMessage {
            require(frame.size >= HEADER_SIZE) { "ADB frame is shorter than its header" }
            val command = readWord(frame, 0).toInt()
            val arg0 = readWord(frame, 4)
            val arg1 = readWord(frame, 8)
            val length = readWord(frame, 12)
            val check = readWord(frame, 16)
            val magic = readWord(frame, 20)
            require(magic == ((command.inv().toLong()) and WORD_MASK)) { "ADB command magic is invalid" }
            require(length <= maxPayloadBytes.toLong() && length <= MAX_SUPPORTED_PAYLOAD.toLong()) { "ADB payload exceeds the negotiated limit" }
            require(frame.size == HEADER_SIZE + length.toInt()) { "ADB frame length does not match its header" }
            val payload = frame.copyOfRange(HEADER_SIZE, frame.size)
            if (!skipChecksum) require(check == checksum(payload)) { "ADB payload checksum is invalid" }
            return AdbMessage(command, arg0, arg1, payload)
        }

        private const val WORD_MASK = 0xffff_ffffL

        private fun validateWord(value: Long, name: String) {
            require(value in 0..WORD_MASK) { "$name is outside the unsigned 32-bit range" }
        }

        private fun checksum(bytes: ByteArray): Long = bytes.fold(0L) { sum, byte -> (sum + (byte.toInt() and 0xff)) and WORD_MASK }

        private fun readWord(bytes: ByteArray, offset: Int): Long =
            (bytes[offset].toLong() and 0xff) or
                ((bytes[offset + 1].toLong() and 0xff) shl 8) or
                ((bytes[offset + 2].toLong() and 0xff) shl 16) or
                ((bytes[offset + 3].toLong() and 0xff) shl 24)

        private fun writeWord(bytes: ByteArray, offset: Int, value: Long) {
            for (index in 0 until 4) bytes[offset + index] = ((value ushr (index * 8)) and 0xff).toByte()
        }
    }
}
