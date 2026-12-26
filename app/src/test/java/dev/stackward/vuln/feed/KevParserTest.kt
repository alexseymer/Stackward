package dev.stackward.vuln.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class KevParserTest {

    @Test
    fun parsesSampleCatalog() {
        val catalog = KevParser.parse(ByteArrayInputStream(vulnBytes("kev_sample.json")))

        assertEquals("2026.12.18", catalog.catalogVersion)
        assertEquals("2026-12-18T19:46:51.5617Z", catalog.dateReleased)
        assertEquals(5, catalog.entries.size)
        val first = catalog.entries.first()
        assertEquals("CVE-2026-152070", first.cveId)
        assertEquals("2026-12-18", first.dateAdded)
        assertFalse(first.ransomware)
        assertTrue(catalog.entries.all { !it.ransomware })
        assertEquals(
            listOf(
                "CVE-2026-152070",
                "CVE-2026-152079",
                "CVE-2026-146888",
                "CVE-2026-146879",
                "CVE-2026-146868",
            ),
            catalog.entries.map { it.cveId },
        )
    }

    @Test
    fun knownRansomwareFlag_isCaseInsensitive() {
        val json = """
            {
              "catalogVersion": "2026.1",
              "dateReleased": "2026-01-01T00:00:00Z",
              "count": 2,
              "vulnerabilities": [
                {"cveID": "CVE-2024-1", "dateAdded": "2024-02-03", "knownRansomwareCampaignUse": "Known", "notes": "skip me"},
                {"cveID": "CVE-2024-2", "dateAdded": "2024-02-04", "knownRansomwareCampaignUse": "unknown"}
              ]
            }
        """.trimIndent()
        val catalog = KevParser.parse(ByteArrayInputStream(json.toByteArray()))

        assertEquals("2026.1", catalog.catalogVersion)
        assertTrue(catalog.entries[0].ransomware)
        assertFalse(catalog.entries[1].ransomware)
    }
}
