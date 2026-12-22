package dev.stackward.vuln.store

import dev.stackward.vuln.inventory.InstalledPackage
import dev.stackward.vuln.inventory.Inventory
import dev.stackward.vuln.inventory.KernelInfo
import dev.stackward.vuln.inventory.OsInfo
import dev.stackward.vuln.inventory.PackageManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class VulnStoreTest {

    private lateinit var dir: File
    private lateinit var cipher: JcaBlobCipher

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("vuln-store-test").toFile()
        cipher = JcaBlobCipher()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun saveLoad_roundTripsInventoryAndFindings() {
        val store = VulnStore(dir, cipher)
        val inventory = sample("pve-01")
        val findings = """{"cve":"CVE-2024-0001","note":"quote \"here\""}"""

        store.saveInventory("host-a", inventory)
        store.saveFindings("host-a", findings)

        val loaded = store.loadInventory("host-a")
        assertEquals(inventory, loaded!!.inventory)
        assertEquals(findings, store.loadFindings("host-a")!!.payload)
        assertEquals(2, dir.listFiles()!!.size)
    }

    @Test
    fun save_usesInjectedClockForSavedAt() {
        var now = 1_700_000_000_123L
        val store = VulnStore(dir, cipher) { now }

        store.saveInventory("host-a", sample("pve-01"))
        assertEquals(now, store.loadInventory("host-a")!!.savedAt)

        now = 99L
        store.saveFindings("host-a", "[]")
        assertEquals(99L, store.loadFindings("host-a")!!.savedAt)
        assertEquals(1_700_000_000_123L, store.loadInventory("host-a")!!.savedAt)
    }

    @Test
    fun hostsAreIsolated() {
        val store = VulnStore(dir, cipher)
        store.saveInventory("host-a", sample("a"))
        store.saveInventory("host-b", sample("b"))
        store.saveFindings("host-a", """{"host":"a"}""")
        store.saveFindings("host-b", """{"host":"b"}""")

        assertEquals("a", store.loadInventory("host-a")!!.inventory.hostname)
        assertEquals("b", store.loadInventory("host-b")!!.inventory.hostname)
        assertEquals("""{"host":"a"}""", store.loadFindings("host-a")!!.payload)
        assertEquals("""{"host":"b"}""", store.loadFindings("host-b")!!.payload)

        store.clear("host-a")
        assertNull(store.loadInventory("host-a"))
        assertNull(store.loadFindings("host-a"))
        assertEquals("b", store.loadInventory("host-b")!!.inventory.hostname)
        assertEquals("""{"host":"b"}""", store.loadFindings("host-b")!!.payload)
    }

    @Test
    fun fileNameIsSha256HexNotTheRawProfileId() {
        val store = VulnStore(dir, cipher)
        val profileId = "../../etc/x"
        store.saveInventory(profileId, sample("pve-01"))
        store.saveFindings(profileId, "{}")

        val names = dir.list()!!.sorted()
        val hex = sha256Hex(profileId)
        assertEquals(64, hex.length)
        assertTrue(hex.all { it in '0'..'9' || it in 'a'..'f' })
        assertFalse(hex.contains(profileId))
        assertEquals(listOf("$hex.findings", "$hex.inventory"), names)
        names.forEach { name ->
            assertFalse(name.contains("/"))
            assertFalse(name.contains(".."))
            assertFalse(name.contains(profileId))
            val file = File(dir, name)
            assertEquals(dir.canonicalPath, file.canonicalFile.parentFile?.canonicalPath)
        }
        assertNull(store.loadInventory("other-host"))
    }

    @Test
    fun blobCopiedToAnotherHostIsRejectedAndDeleted() {
        val store = VulnStore(dir, cipher)
        store.saveInventory("host-a", sample("a"))
        store.saveInventory("host-b", sample("b"))
        val from = File(dir, "${sha256Hex("host-a")}.inventory")
        val to = File(dir, "${sha256Hex("host-b")}.inventory")
        to.writeBytes(from.readBytes())

        assertNull(store.loadInventory("host-b"))
        assertFalse(to.exists())
        assertEquals("a", store.loadInventory("host-a")!!.inventory.hostname)
    }

    @Test
    fun blobCopiedToAnotherKindIsRejectedAndDeleted() {
        val store = VulnStore(dir, cipher)
        val profileId = "host-a"
        store.saveInventory(profileId, sample("a"))
        store.saveFindings(profileId, """{"ok":true}""")
        val findings = File(dir, "${sha256Hex(profileId)}.findings")
        findings.writeBytes(File(dir, "${sha256Hex(profileId)}.inventory").readBytes())

        assertNull(store.loadFindings(profileId))
        assertFalse(findings.exists())
        assertEquals("a", store.loadInventory(profileId)!!.inventory.hostname)
    }

    @Test
    fun corruptBytesReturnNullAndDeleteTheFile() {
        val store = VulnStore(dir, cipher)
        store.saveInventory("host-a", sample("a"))
        val file = File(dir, "${sha256Hex("host-a")}.inventory")
        file.writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7))

        assertNull(store.loadInventory("host-a"))
        assertFalse(file.exists())
        assertNull(store.loadFindings("missing"))
    }

    @Test
    fun clearRemovesOneHostAndClearAllDestroysTheKey() {
        val store = VulnStore(dir, cipher)
        store.saveInventory("host-a", sample("a"))
        store.saveFindings("host-a", "{}")
        store.saveInventory("host-b", sample("b"))
        assertEquals(0, cipher.destroyCalls)

        store.clear("host-a")
        assertNull(store.loadInventory("host-a"))
        assertNull(store.loadFindings("host-a"))
        assertEquals("b", store.loadInventory("host-b")!!.inventory.hostname)
        assertEquals(0, cipher.destroyCalls)

        store.clearAll()
        assertTrue(dir.listFiles().isNullOrEmpty())
        assertEquals(1, cipher.destroyCalls)
        assertNull(store.loadInventory("host-b"))
        assertNull(store.loadFindings("host-a"))
    }

    private fun sample(hostname: String) = Inventory(
        version = 1,
        timestamp = "2026-12-21T22:45:51Z",
        hostname = hostname,
        os = OsInfo("debian", "13", "trixie", ""),
        kernel = KernelInfo("7.0.14-34-pve", ""),
        packageManager = PackageManager.DPKG,
        packages = listOf(InstalledPackage("adduser", "3.152", "adduser", "3.152", "all")),
        coverage = mapOf("packages" to "ok", "os_release" to "ok"),
    )

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * JVM stand-in for [KeystoreBlobCipher]: one AES-256-GCM key, same version|IV|ciphertext layout.
     * Android Keystore itself is not available in unit tests.
     */
    private class JcaBlobCipher : BlobCipher {
        private var key: SecretKey? = SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES")
        var destroyCalls: Int = 0
            private set

        override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray {
            val secret = key ?: error("key destroyed")
            val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad)
            val ciphertext = cipher.doFinal(plain)
            return byteArrayOf(FORMAT_VERSION.toByte()) + iv + ciphertext
        }

        override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray {
            val secret = key ?: error("key destroyed")
            if (blob.size < 1 + IV_BYTES + TAG_BYTES || (blob[0].toInt() and 0xFF) != FORMAT_VERSION) {
                throw IllegalArgumentException("vuln blob is not a version $FORMAT_VERSION AES-GCM payload")
            }
            val iv = blob.copyOfRange(1, 1 + IV_BYTES)
            val ciphertext = blob.copyOfRange(1 + IV_BYTES, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad)
            return cipher.doFinal(ciphertext)
        }

        override fun destroyKey() {
            destroyCalls += 1
            key = null
        }

        companion object {
            private const val TRANSFORMATION = "AES/GCM/NoPadding"
            private const val FORMAT_VERSION = 1
            private const val IV_BYTES = 12
            private const val TAG_BYTES = 16
            private const val TAG_BITS = 128
        }
    }
}
