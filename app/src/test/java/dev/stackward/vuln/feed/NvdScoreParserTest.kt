package dev.stackward.vuln.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class NvdScoreParserTest {

    @Test
    fun sample_keepsOneRecordPerOrigin() {
        val records = parse(vulnBytes("nvd_sample.json"), wanted = null)

        val byId = records.groupBy { it.cveId }
        assertEquals(setOf("CVE-2024-21732", "CVE-2024-0056", "CVE-2024-4622"), byId.keys)
        assertEquals(4, records.size)

        val both = byId.getValue("CVE-2024-21732").associateBy { it.origin }
        assertEquals("3.1", both.getValue(ScoreOrigin.NVD_PRIMARY).cvssVersion)
        assertEquals(6.1, both.getValue(ScoreOrigin.NVD_PRIMARY).baseScore, 0.0001)
        assertEquals(
            "CVSS:3.1/AV:N/AC:L/PR:N/UI:R/S:C/C:L/I:L/A:N",
            both.getValue(ScoreOrigin.NVD_PRIMARY).vector,
        )
        assertEquals("3.1", both.getValue(ScoreOrigin.CNA_SECONDARY).cvssVersion)
        assertEquals(6.1, both.getValue(ScoreOrigin.CNA_SECONDARY).baseScore, 0.0001)

        val secondaryOnly = byId.getValue("CVE-2024-0056")
        assertEquals(1, secondaryOnly.size)
        assertEquals(ScoreOrigin.CNA_SECONDARY, secondaryOnly.single().origin)
        assertEquals(8.7, secondaryOnly.single().baseScore, 0.0001)
        assertEquals(
            "CVSS:3.1/AV:N/AC:H/PR:N/UI:N/S:C/C:H/I:H/A:N",
            secondaryOnly.single().vector,
        )

        val v4 = byId.getValue("CVE-2024-4622").single()
        assertEquals(ScoreOrigin.CNA_SECONDARY, v4.origin)
        assertEquals("4.0", v4.cvssVersion)
        assertEquals(8.3, v4.baseScore, 0.0001)
        assertTrue(v4.vector.startsWith("CVSS:4.0/AV:N/AC:L/AT:P/"))
        assertNull(byId["CVE-2024-0069"])
    }

    @Test
    fun wantedSet_dropsOtherCves() {
        val records = parse(vulnBytes("nvd_sample.json"), setOf("CVE-2024-0056"))
        assertEquals(1, records.size)
        assertEquals("CVE-2024-0056", records.single().cveId)
        assertEquals(ScoreOrigin.CNA_SECONDARY, records.single().origin)
    }

    @Test
    fun versionPreference_is31Then30Then40Then20() {
        val json = """
            {
              "format": "NVD_CVE",
              "vulnerabilities": [
                {
                  "cve": {
                    "metrics": {
                      "cvssMetricV2": [
                        {"type": "Primary", "cvssData": {"version": "2.0", "vectorString": "AV:N", "baseScore": 10.0}}
                      ],
                      "cvssMetricV40": [
                        {"type": "Primary", "cvssData": {"version": "4.0", "vectorString": "CVSS:4.0/AV:N", "baseScore": 9.1}},
                        {"type": "Secondary", "cvssData": {"version": "4.0", "vectorString": "CVSS:4.0/AV:L", "baseScore": 2.0}}
                      ],
                      "cvssMetricV30": [
                        {"type": "Primary", "cvssData": {"version": "3.0", "vectorString": "CVSS:3.0/AV:N", "baseScore": 5.0}}
                      ],
                      "ssvcV203": [{"source": "x", "ssvcData": {"id": "ignore", "options": [{"exploitation": "none"}]}}],
                      "cvssMetricV31": [
                        {"type": "Secondary", "cvssData": {"version": "3.1", "vectorString": "CVSS:3.1/AV:N", "baseScore": 4.4}}
                      ]
                    },
                    "id": "CVE-2020-0001"
                  }
                },
                {
                  "cve": {
                    "id": "CVE-2020-0002",
                    "metrics": {
                      "cvssMetricV2": [
                        {"type": "Primary", "cvssData": {"version": "2.0", "vectorString": "AV:L", "baseScore": 7.2}}
                      ],
                      "cvssMetricV40": [
                        {"type": "Primary", "cvssData": {"version": "4.0", "vectorString": "CVSS:4.0/AV:A", "baseScore": 8.0}}
                      ]
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val records = parse(json.toByteArray(), wanted = null).groupBy { it.cveId }
        val first = records.getValue("CVE-2020-0001").associateBy { it.origin }
        assertEquals("3.0", first.getValue(ScoreOrigin.NVD_PRIMARY).cvssVersion)
        assertEquals(5.0, first.getValue(ScoreOrigin.NVD_PRIMARY).baseScore, 0.0001)
        assertEquals("3.1", first.getValue(ScoreOrigin.CNA_SECONDARY).cvssVersion)
        assertEquals(4.4, first.getValue(ScoreOrigin.CNA_SECONDARY).baseScore, 0.0001)

        val second = records.getValue("CVE-2020-0002").single()
        assertEquals(ScoreOrigin.NVD_PRIMARY, second.origin)
        assertEquals("4.0", second.cvssVersion)
        assertEquals(8.0, second.baseScore, 0.0001)
    }

    private fun parse(bytes: ByteArray, wanted: Set<String>?): List<ScoreRecord> {
        val out = ArrayList<ScoreRecord>()
        NvdScoreParser.parse(ByteArrayInputStream(bytes), { out.add(it) }, wanted)
        return out
    }
}

class NvdYearsTest {

    @Test
    fun parsesCveYears_andIgnoresMalformedIds() {
        val years = NvdYears.forCves(
            listOf(
                "CVE-2024-21732",
                "CVE-2024-0056",
                "CVE-1999-0001",
                "CVE-24-1",
                "CVE-2024-",
                "not-a-cve",
                "cve-2020-1",
                "CVE-2026-144450",
            ),
        )
        assertEquals(setOf(2024, 1999, 2026), years)
    }
}
