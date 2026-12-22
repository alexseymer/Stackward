package dev.stackward.vuln.store

import dev.stackward.vuln.inventory.Inventory
import dev.stackward.vuln.inventory.InventoryParser
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/** An inventory document and the time it was written, in epoch milliseconds. */
data class StoredInventory(
    val inventory: Inventory,
    val savedAt: Long,
)

/** An opaque findings document and the time it was written, in epoch milliseconds. */
data class StoredBlob(
    val payload: String,
    val savedAt: Long,
)

/**
 * Encrypted per-host inventory and CVE findings (PRD.md §5.5).
 * File names are the lowercase hex SHA-256 of the profile id, so the id itself is never a path.
 * Each blob's AAD binds it to that profile id and to the record kind; a copied file does not decrypt.
 */
class VulnStore(
    private val dir: File,
    private val cipher: BlobCipher,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val gate = Any()

    fun saveInventory(profileId: String, inventory: Inventory) {
        synchronized(gate) {
            writeRecord(profileId, KIND_INVENTORY, InventoryParser.toJson(inventory))
        }
    }

    fun loadInventory(profileId: String): StoredInventory? = synchronized(gate) {
        val record = readRecord(profileId, KIND_INVENTORY) ?: return null
        try {
            StoredInventory(InventoryParser.parse(record.payload), record.savedAt)
        } catch (_: Exception) {
            discardCorrupt(fileFor(profileId, KIND_INVENTORY))
            null
        }
    }

    fun saveFindings(profileId: String, findingsJson: String) {
        synchronized(gate) {
            writeRecord(profileId, KIND_FINDINGS, findingsJson)
        }
    }

    fun loadFindings(profileId: String): StoredBlob? = synchronized(gate) {
        val record = readRecord(profileId, KIND_FINDINGS) ?: return null
        StoredBlob(record.payload, record.savedAt)
    }

    /** Removes this host's inventory and findings. The cipher key stays. */
    fun clear(profileId: String) {
        synchronized(gate) {
            fileFor(profileId, KIND_INVENTORY).delete()
            fileFor(profileId, KIND_FINDINGS).delete()
        }
    }

    /** Deletes every file in [dir], then destroys the cipher key. */
    fun clearAll() {
        synchronized(gate) {
            dir.listFiles()?.forEach { child -> child.deleteRecursively() }
            cipher.destroyKey()
        }
    }

    private fun writeRecord(profileId: String, kind: String, payload: String) {
        val target = fileFor(profileId, kind)
        val plain = encodeWrapper(payload, clock())
        val blob = cipher.encrypt(plain, aad(kind, profileId))
        writeAtomic(target, blob)
    }

    private fun readRecord(profileId: String, kind: String): Wrapper? {
        val file = fileFor(profileId, kind)
        if (!file.isFile) return null
        val blob = try {
            file.readBytes()
        } catch (error: IOException) {
            if (!file.exists()) return null
            throw error
        }
        return try {
            decodeWrapper(cipher.decrypt(blob, aad(kind, profileId)))
        } catch (_: Exception) {
            discardCorrupt(file)
            null
        }
    }

    private fun discardCorrupt(file: File) {
        file.delete()
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
            throw IOException("cannot create vuln store directory")
        }
        val tmp = File(dir, ".tmp-${UUID.randomUUID()}")
        try {
            FileOutputStream(tmp).use { stream ->
                stream.write(bytes)
                stream.getFD().sync()
            }
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun fileFor(profileId: String, kind: String): File {
        require(kind == KIND_INVENTORY || kind == KIND_FINDINGS)
        val hex = sha256Hex(profileId)
        require(HEX_FILE.matches(hex))
        val root = dir.canonicalFile
        val file = File(root, "$hex.$kind")
        if (file.parentFile?.canonicalPath != root.canonicalPath) {
            throw IOException("vuln store path escaped the store directory")
        }
        return file
    }

    private fun aad(kind: String, profileId: String): ByteArray =
        "$AAD_PREFIX|$kind|$profileId".toByteArray(Charsets.UTF_8)

    private fun encodeWrapper(payload: String, savedAt: Long): ByteArray =
        JSONObject()
            .put("savedAt", savedAt)
            .put("payload", payload)
            .toString()
            .toByteArray(Charsets.UTF_8)

    private fun decodeWrapper(plain: ByteArray): Wrapper {
        val obj = JSONObject(String(plain, Charsets.UTF_8))
        if (!obj.has("savedAt") || !obj.has("payload") || obj.isNull("savedAt") || obj.isNull("payload")) {
            throw IllegalArgumentException("vuln store record is missing savedAt or payload")
        }
        return Wrapper(payload = obj.getString("payload"), savedAt = obj.getLong("savedAt"))
    }

    private data class Wrapper(val payload: String, val savedAt: Long)

    companion object {
        private const val KIND_INVENTORY = "inventory"
        private const val KIND_FINDINGS = "findings"
        private const val AAD_PREFIX = "stackward-vuln"
        private val HEX_FILE = Regex("[0-9a-f]{64}")

        private fun sha256Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            val chars = CharArray(digest.size * 2)
            val alphabet = "0123456789abcdef"
            digest.forEachIndexed { index, byte ->
                val bits = byte.toInt() and 0xFF
                chars[index * 2] = alphabet[bits ushr 4]
                chars[index * 2 + 1] = alphabet[bits and 0x0F]
            }
            return String(chars)
        }
    }
}
