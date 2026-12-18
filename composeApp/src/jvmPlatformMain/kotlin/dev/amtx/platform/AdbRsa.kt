package dev.amtx.platform

import java.math.BigInteger
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey

/** ADB AUTH uses a precomputed SHA-1 challenge, wrapped in PKCS#1 v1.5 DigestInfo. */
object AdbRsa {
    private val sha1DigestInfo = byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14)

    fun signToken(privateKey: PrivateKey, token: ByteArray): ByteArray {
        require(token.size == 20) { "ADB challenge must contain 20 bytes" }
        return Signature.getInstance("NONEwithRSA").run {
            initSign(privateKey)
            update(sha1DigestInfo)
            update(token)
            sign()
        }.also { require(it.size == 256) { "ADB requires a 2048-bit RSA host key" } }
    }

    fun encodePublicKey(publicKey: RSAPublicKey): ByteArray {
        require(publicKey.modulus.bitLength() == 2048 && publicKey.publicExponent == BigInteger.valueOf(65537)) { "ADB requires a 2048-bit RSA key with exponent 65537" }
        val modulus = publicKey.modulus
        val radix32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = modulus.mod(radix32).modInverse(radix32).negate().mod(radix32)
        val rr = BigInteger.ONE.shiftLeft(4096).mod(modulus)
        val result = ByteArray(524)
        putWord(result, 0, 64)
        putWord(result, 4, n0inv.toLong())
        putLittleEndian(result, 8, modulus)
        putLittleEndian(result, 264, rr)
        putWord(result, 520, 65537)
        return result
    }

    private fun putLittleEndian(output: ByteArray, offset: Int, value: BigInteger) {
        val bytes = value.toByteArray()
        repeat(256) { index ->
            output[offset + index] = bytes.getOrElse(bytes.size - 1 - index) { 0 }
        }
    }

    private fun putWord(output: ByteArray, offset: Int, value: Long) {
        repeat(4) { index -> output[offset + index] = ((value ushr (index * 8)) and 0xff).toByte() }
    }
}
