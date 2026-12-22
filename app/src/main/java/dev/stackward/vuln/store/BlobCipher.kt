package dev.stackward.vuln.store

/**
 * Encrypts one byte string under an additional authenticated data (AAD) value.
 * A blob decrypted with different AAD must fail. [destroyKey] drops the key material.
 */
interface BlobCipher {
    fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray
    fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray
    fun destroyKey()
}
