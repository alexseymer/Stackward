package dev.stackward.vuln.store

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM in the Android Keystore for the per-host vulnerability store (PRD.md §5.5).
 * The key is not bound to user authentication, so a re-scan after a feed update needs no fingerprint.
 *
 * Blob layout: 1 byte format version (1), 12-byte IV, then ciphertext with the GCM tag appended.
 */
class KeystoreBlobCipher(
    private val alias: String = DEFAULT_ALIAS,
) : BlobCipher {

    private val lock = Any()
    private var cachedKey: SecretKey? = null

    override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(aad)
        val iv = cipher.iv
        if (iv.size != IV_BYTES) {
            throw IllegalStateException("Android Keystore GCM IV must be $IV_BYTES bytes, was ${iv.size}")
        }
        val ciphertext = cipher.doFinal(plain)
        val blob = ByteArray(1 + IV_BYTES + ciphertext.size)
        blob[0] = FORMAT_VERSION.toByte()
        System.arraycopy(iv, 0, blob, 1, IV_BYTES)
        System.arraycopy(ciphertext, 0, blob, 1 + IV_BYTES, ciphertext.size)
        return blob
    }

    override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray {
        if (blob.size < 1 + IV_BYTES + TAG_BYTES) {
            throw IllegalArgumentException("vuln blob is too short")
        }
        val version = blob[0].toInt() and 0xFF
        if (version != FORMAT_VERSION) {
            throw IllegalArgumentException("unsupported vuln blob version $version")
        }
        val iv = blob.copyOfRange(1, 1 + IV_BYTES)
        val ciphertext = blob.copyOfRange(1 + IV_BYTES, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    override fun destroyKey() {
        synchronized(lock) {
            cachedKey = null
            val store = openKeyStore()
            if (store.containsAlias(alias)) {
                store.deleteEntry(alias)
            }
        }
    }

    private fun key(): SecretKey {
        cachedKey?.let { return it }
        synchronized(lock) {
            cachedKey?.let { return it }
            val created = loadOrCreate()
            cachedKey = created
            return created
        }
    }

    private fun loadOrCreate(): SecretKey {
        val store = openKeyStore()
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return try {
            generator.generateKey()
        } catch (error: Exception) {
            (openKeyStore().getKey(alias, null) as? SecretKey) ?: throw error
        }
    }

    private fun openKeyStore(): KeyStore =
        KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }

    companion object {
        const val DEFAULT_ALIAS = "stackward_vuln_store_v1"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_VERSION = 1
        private const val IV_BYTES = 12
        private const val TAG_BYTES = 16
        private const val TAG_BITS = 128
    }
}
