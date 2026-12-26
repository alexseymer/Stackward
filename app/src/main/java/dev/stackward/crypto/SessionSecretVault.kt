package dev.stackward.crypto

import androidx.annotation.VisibleForTesting
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * In-memory store for one-time bootstrap credentials (SSH password, pasted PEM).
 *
 * Values are AES-256-GCM encrypted (random 12-byte IV per entry, 128-bit tag) with an
 * ephemeral session key and are never written to disk. A modified entry fails the tag
 * check and reads as absent. [clear] wipes all slots — call after key install or on failure.
 */
class SessionSecretVault {

    enum class Slot {
        SSH_PASSWORD,
        PRIVATE_KEY_PEM,
        PRIVATE_KEY_PASSPHRASE,
    }

    private val sessionKey: ByteArray = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
    private val secrets = ConcurrentHashMap<Slot, ByteArray>()

    fun put(slot: Slot, value: String) {
        if (value.isEmpty()) {
            clear(slot)
            return
        }
        secrets[slot] = encrypt(value.toByteArray(Charsets.UTF_8))
    }

    fun get(slot: Slot): String? {
        val sealed = secrets[slot] ?: return null
        return runCatching {
            String(decrypt(sealed), Charsets.UTF_8)
        }.getOrNull()
    }

    fun has(slot: Slot): Boolean = get(slot)?.isNotBlank() == true

    fun clear(slot: Slot) {
        secrets.remove(slot)?.let(::zeroize)
    }

    fun clear() {
        secrets.keys.toList().forEach(::clear)
    }

    private fun encrypt(plaintext: ByteArray): ByteArray {
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec(), GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return iv + ciphertext
    }

    private fun decrypt(sealed: ByteArray): ByteArray {
        require(sealed.size >= IV_BYTES + TAG_BITS / 8) { "Invalid sealed payload" }
        val iv = sealed.copyOfRange(0, IV_BYTES)
        val ciphertext = sealed.copyOfRange(IV_BYTES, sealed.size)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, keySpec(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    /** The stored ciphertext itself (not a copy), so a test can tamper with it. */
    @VisibleForTesting
    internal fun sealedEntry(slot: Slot): ByteArray? = secrets[slot]

    private fun keySpec(): SecretKeySpec =
        SecretKeySpec(sessionKey.copyOf(), "AES")

    private fun zeroize(data: ByteArray) {
        data.fill(0)
    }

    companion object {
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val KEY_BYTES = 32
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
    }
}
