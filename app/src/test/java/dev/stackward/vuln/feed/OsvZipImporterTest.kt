package dev.stackward.vuln.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OsvZipImporterTest {

    @Test
    fun importsDebianCveEntries_andSkipsDsa() {
        val zip = zipOf(
            "DEBIAN-CVE-2026-144450.json" to vulnBytes("DEBIAN-CVE-2026-144450.json"),
            "DSA-6727-1.json" to vulnBytes("DSA-6727-1.json"),
            "nested/DEBIAN-CVE-2026-95114.json" to vulnBytes("DEBIAN-CVE-2026-95114.json"),
        )
        val batches = ArrayList<List<AffectedRecord>>()
        val stats = OsvZipImporter(batchSize = 1).import(
            ByteArrayInputStream(zip),
            setOf("Debian:12"),
        ) { batch -> batches.add(batch) }

        assertEquals(3, stats.entriesSeen)
        assertEquals(2, stats.records)
        assertTrue(stats.bytes > 0L)
        assertEquals(2, batches.size)
        assertTrue(batches.all { it.size == 1 })
        val names = batches.map { it.single().packageName }.toSet()
        assertEquals(setOf("galpy", "libwebsockets"), names)
        assertTrue(batches.none { it.single().sourceId.startsWith("DSA-") })
    }

    @Test
    fun bombEntry_exceedingUncompressedCap_throws() {
        val zip = zipOf(
            "DEBIAN-CVE-2026-144450.json" to vulnBytes("DEBIAN-CVE-2026-144450.json"),
            "DEBIAN-CVE-9999-1.json" to ByteArray(1_000_001),
        )
        val error = assertThrows(FeedLimitException::class.java) {
            OsvZipImporter().import(ByteArrayInputStream(zip), setOf("Debian:12")) { }
        }
        assertTrue(error.message.orEmpty().contains("entry"))
    }

    @Test
    fun totalUncompressedCap_countsBytesRead() {
        val zip = zipOf(
            "notes/a.txt" to ByteArray(40),
            "notes/b.txt" to ByteArray(40),
        )
        assertThrows(FeedLimitException::class.java) {
            OsvZipImporter(maxTotalBytes = 50).import(ByteArrayInputStream(zip), setOf("Debian:12")) { }
        }
    }

    @Test
    fun entryCountCap_aborts() {
        val zip = zipOf(
            "a.txt" to "a".toByteArray(),
            "b.txt" to "b".toByteArray(),
            "c.txt" to "c".toByteArray(),
        )
        assertThrows(FeedLimitException::class.java) {
            OsvZipImporter(maxEntries = 2).import(ByteArrayInputStream(zip), setOf("Debian:12")) { }
        }
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, body) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
