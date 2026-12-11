package ai.ocinfinity.mobile

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Byte-level encryption so the storage layer is testable off-device. */
interface SecretCrypto {
    fun seal(plain: ByteArray): ByteArray
    fun open(blob: ByteArray): ByteArray
}

/**
 * AES-256-GCM with a key that lives in the Android Keystore and never leaves
 * it. The stored form is `[iv length][iv][ciphertext+tag]`.
 */
class KeystoreCrypto : SecretCrypto {
    private val alias = "oc_infinite_provider_keys"

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey {
        val store = keyStore()
        (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    override fun open(blob: ByteArray): ByteArray {
        require(blob.isNotEmpty()) { "empty secret" }
        val size = blob[0].toInt()
        require(size in 1..32 && blob.size > size + 1) { "bad secret framing" }
        val iv = blob.copyOfRange(1, 1 + size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return cipher.doFinal(blob, 1 + size, blob.size - 1 - size)
    }
}

/** Base64 envelope around [SecretCrypto]; returns null on a tampered blob. */
class SecretStore(private val crypto: SecretCrypto) {
    private val encoder = Base64.getEncoder()
    private val decoder = Base64.getDecoder()

    fun seal(text: String): String =
        encoder.encodeToString(crypto.seal(text.toByteArray(Charsets.UTF_8)))

    fun open(text: String): String? = try {
        String(crypto.open(decoder.decode(text)), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }
}
