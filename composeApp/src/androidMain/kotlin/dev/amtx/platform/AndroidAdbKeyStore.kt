package dev.amtx.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import java.util.Base64
import dev.amtx.domain.AdbAuthenticator

/** The private ADB host key remains app-scoped and non-exportable in AndroidKeyStore. */
internal class AndroidAdbKeyStore : AdbAuthenticator {
    private val keyPair: KeyPair by lazy(::loadOrCreateKeyPair)

    override fun sign(token: ByteArray): ByteArray = AdbRsa.signToken(keyPair.private, token)

    override fun publicKeyPayload(): ByteArray {
        val publicKey = keyPair.public as? RSAPublicKey ?: error("ADB host key is not RSA")
        val line = Base64.getEncoder().encodeToString(AdbRsa.encodePublicKey(publicKey)) + " Amt-X@Android"
        return (line + 0.toChar()).toByteArray(Charsets.UTF_8)
    }

    private fun loadOrCreateKeyPair(): KeyPair {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "dev.amtx.adb.host.v2"
        val existing = store.getEntry(alias, null) as? KeyStore.PrivateKeyEntry
        if (existing != null) return KeyPair(existing.certificate.publicKey, existing.privateKey)
        return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").run {
            initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
                    .setDigests(KeyProperties.DIGEST_NONE)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setUserAuthenticationRequired(false)
                    .build(),
            )
            generateKeyPair()
        }
    }
}
