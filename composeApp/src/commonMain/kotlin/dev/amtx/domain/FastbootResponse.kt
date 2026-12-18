package dev.amtx.domain

/** One host-driven Fastboot reply packet as defined by the AOSP USB protocol. */
sealed interface FastbootResponse {
    data class Okay(val message: String) : FastbootResponse
    data class Data(val size: Long) : FastbootResponse
    data class Fail(val message: String) : FastbootResponse
    data class Info(val message: String) : FastbootResponse
    data class Text(val message: String) : FastbootResponse
}

object FastbootResponseParser {
    const val MAX_PACKET_BYTES = 256

    fun parse(packet: ByteArray, length: Int = packet.size): FastbootResponse {
        require(length in 4..MAX_PACKET_BYTES && length <= packet.size) { "Invalid Fastboot response length" }
        val tag = packet.copyOfRange(0, 4).decodeToString()
        val payload = packet.copyOfRange(4, length).decodeToString().trimEnd('\u0000')
        return when (tag) {
            "OKAY" -> FastbootResponse.Okay(payload)
            "FAIL" -> FastbootResponse.Fail(payload.ifBlank { "Bootloader rejected the request" })
            "INFO" -> FastbootResponse.Info(payload)
            "TEXT" -> FastbootResponse.Text(payload)
            "DATA" -> {
                require(length == 12) { "Fastboot DATA response must contain eight hexadecimal size digits" }
                val sizeText = packet.copyOfRange(4, 12).decodeToString()
                require(sizeText.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) { "Fastboot DATA size is not hexadecimal" }
                FastbootResponse.Data(sizeText.toLong(16))
            }
            else -> throw IllegalArgumentException("Unknown Fastboot response tag: $tag")
        }
    }
}
