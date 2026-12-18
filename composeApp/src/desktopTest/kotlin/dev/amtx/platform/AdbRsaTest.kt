package dev.amtx.platform

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import javax.crypto.Cipher
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class AdbRsaTest {
    @Test
    fun signsExistingDigestWithoutHashingItAgain() {
        val prefix = byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14)
        repeat(32) { sample ->
            val token = ByteArray(20) { (it * 7 + sample).toByte() }
            val signed = AdbRsa.signToken(key.private, token)
            val recovered = Cipher.getInstance("RSA/ECB/PKCS1Padding").run {
                init(Cipher.DECRYPT_MODE, key.public)
                doFinal(signed)
            }
            assertContentEquals(prefix + token, recovered)
            val doubleHashVerifier = Signature.getInstance("SHA1withRSA").run {
                initVerify(key.public)
                update(token)
                verify(signed)
            }
            assertFalse(doubleHashVerifier)
        }
    }

    @Test
    fun publicKeyWireFormatHasCorrectLittleEndianRsaAndMontgomeryFields() {
        val pub = key.public as RSAPublicKey
        val bytes = AdbRsa.encodePublicKey(pub)
        assertEquals(524, bytes.size)
        assertEquals(BigInteger.valueOf(64), number(bytes, 0, 4))
        assertEquals(pub.modulus, number(bytes, 8, 256))
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(pub.modulus), number(bytes, 264, 256))
        assertEquals(pub.publicExponent, number(bytes, 520, 4))
        val radix = BigInteger.ONE.shiftLeft(32)
        assertEquals(radix.subtract(BigInteger.ONE), pub.modulus.multiply(number(bytes, 4, 4)).mod(radix))
    }

    @Test
    fun rejectsMalformedChallengeSizes() {
        for (size in listOf(0, 1, 19, 21, 256)) assertFailsWith<IllegalArgumentException> { AdbRsa.signToken(key.private, ByteArray(size)) }
    }

    private fun number(bytes: ByteArray, offset: Int, size: Int) = BigInteger(1, bytes.copyOfRange(offset, offset + size).reversedArray())

    private companion object {
        val key by lazy { KeyPairGenerator.getInstance("RSA").run { initialize(2048); generateKeyPair() } }
    }
}
