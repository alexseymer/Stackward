package dev.stackward.crypto

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.PublicKey
import java.security.interfaces.ECPublicKey
import java.util.Base64 as JavaBase64

/**
 * Encodes Ed25519 and ECDSA P-256 public keys in OpenSSH `authorized_keys` format.
 */
object OpenSshPublicKeyEncoder {

    private const val ED25519_KEY_TYPE = "ssh-ed25519"
    private const val ECDSA_P256_KEY_TYPE = "ecdsa-sha2-nistp256"
    private const val ECDSA_P256_CURVE = "nistp256"
    private const val COMMENT = "stackward-agent"

    fun encode(publicKey: PublicKey, comment: String = COMMENT): String = when (publicKey) {
        is ECPublicKey -> encodeEcdsaP256(publicKey, comment)
        else -> encodeEd25519(publicKey, comment)
    }

    private fun encodeEd25519(publicKey: PublicKey, comment: String): String {
        val rawKey = extractEd25519Bytes(publicKey)
        val payload = ByteArrayOutputStream().apply {
            writeString(ED25519_KEY_TYPE.toByteArray(Charsets.UTF_8))
            writeString(rawKey)
        }.toByteArray()

        val encoded = JavaBase64.getEncoder().encodeToString(payload)
        return "$ED25519_KEY_TYPE $encoded $comment"
    }

    private fun encodeEcdsaP256(publicKey: ECPublicKey, comment: String): String {
        val point = encodeUncompressedPoint(publicKey)
        val payload = ByteArrayOutputStream().apply {
            writeString(ECDSA_P256_KEY_TYPE.toByteArray(Charsets.UTF_8))
            writeString(ECDSA_P256_CURVE.toByteArray(Charsets.UTF_8))
            writeString(point)
        }.toByteArray()

        val encoded = JavaBase64.getEncoder().encodeToString(payload)
        return "$ECDSA_P256_KEY_TYPE $encoded $comment"
    }

    private fun encodeUncompressedPoint(publicKey: ECPublicKey): ByteArray {
        val w = publicKey.w
        val x = toFixedUnsigned(w.affineX, 32)
        val y = toFixedUnsigned(w.affineY, 32)
        return ByteArray(1 + 32 + 32).apply {
            this[0] = 0x04
            System.arraycopy(x, 0, this, 1, 32)
            System.arraycopy(y, 0, this, 33, 32)
        }
    }

    private fun toFixedUnsigned(value: BigInteger, size: Int): ByteArray {
        val raw = value.toByteArray()
        return when {
            raw.size == size -> raw
            raw.size > size -> {
                require(raw.sliceArray(0 until raw.size - size).all { it == 0.toByte() }) {
                    "EC coordinate exceeds $size bytes"
                }
                raw.copyOfRange(raw.size - size, raw.size)
            }
            else -> ByteArray(size).apply {
                System.arraycopy(raw, 0, this, size - raw.size, raw.size)
            }
        }
    }

    /** Unique portion of the public key line used to revoke a specific authorized_keys entry. */
    fun keyMarker(publicKeyLine: String): String {
        val parts = publicKeyLine.trim().split(Regex("\\s+"))
        require(parts.size >= 2) { "Invalid OpenSSH public key line" }
        return parts[1]
    }

    /**
     * Ed25519 public keys in X.509 SPKI encoding end with 32 raw bytes.
     */
    fun extractEd25519Bytes(publicKey: PublicKey): ByteArray {
        val encoded = publicKey.encoded
        require(encoded.size >= 32) {
            "Unexpected Ed25519 public key encoding (${encoded.size} bytes)"
        }
        return encoded.copyOfRange(encoded.size - 32, encoded.size)
    }

    private fun ByteArrayOutputStream.writeString(data: ByteArray) {
        val length = data.size
        write((length ushr 24) and 0xFF)
        write((length ushr 16) and 0xFF)
        write((length ushr 8) and 0xFF)
        write(length and 0xFF)
        write(data)
    }
}
