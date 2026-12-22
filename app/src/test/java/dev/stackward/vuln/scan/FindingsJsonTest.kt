package dev.stackward.vuln.scan

import dev.stackward.vuln.severity.Severity
import dev.stackward.vuln.severity.SeverityBand
import dev.stackward.vuln.severity.SeveritySource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FindingsJsonTest {

    @Test
    fun roundTrip_isLossless() {
        val original = sampleResult()
        val restored = FindingsJson.fromJson(FindingsJson.toJson(original))
        assertEquals(original, restored)
        assertEquals(original.hasProblem, restored.hasProblem)
        assertEquals(original.worstBand, restored.worstBand)
        assertEquals(1, JSONObject(FindingsJson.toJson(original)).getInt("schema"))
    }

    @Test
    fun unknownNotice_isSkipped_unknownBand_isUnscored() {
        val json = JSONObject(FindingsJson.toJson(sampleResult()))
        json.getJSONArray("notices").put("FUTURE_NOTICE")
        json.getJSONArray("findings").getJSONObject(0).getJSONObject("severity").put("band", "SEVERE")
        json.getJSONObject("countsByBand").put("SEVERE", 2)
        val restored = FindingsJson.fromJson(json.toString())
        assertFalse(restored.notices.any { it.name == "FUTURE_NOTICE" })
        assertEquals(ScanNotice.FEED_STALE, restored.notices.single())
        assertEquals(SeverityBand.UNSCORED, restored.findings[0].severity.band)
        assertEquals(2, restored.countsByBand[SeverityBand.UNSCORED])
        assertEquals(0, restored.countsByBand[SeverityBand.CRITICAL])
        assertEquals(SeverityBand.entries.toSet(), restored.countsByBand.keys)
    }

    @Test
    fun malformedJson_throwsFindingsParseException() {
        try {
            FindingsJson.fromJson("{not json")
            fail("expected FindingsParseException")
        } catch (error: FindingsParseException) {
            assertTrue(error.message!!.contains("malformed") || error.message!!.isNotEmpty())
        }
        try {
            FindingsJson.fromJson("")
            fail("expected FindingsParseException")
        } catch (error: FindingsParseException) {
            assertTrue(error.message!!.contains("empty"))
        }
        try {
            FindingsJson.fromJson("""{"schema":2,"status":"SCANNED","inventoryTakenAt":1,"scannedAt":2}""")
            fail("expected FindingsParseException")
        } catch (error: FindingsParseException) {
            assertTrue(error.message!!.contains("schema"))
        }
    }

    private fun sampleResult(): ScanResult {
        val finding = Finding(
            cveId = "CVE-2024-0001",
            sourcePackage = "openssl",
            binaryPackages = listOf("libssl3", "openssl"),
            installedVersion = "3.0.15-1~deb12u1",
            fixedVersion = "3.0.15-1~deb12u2",
            severity = Severity(
                band = SeverityBand.HIGH,
                score = 7.5,
                cvssVersion = "3.1",
                source = SeveritySource.NVD,
                label = null,
            ),
            kev = true,
            kevDateAdded = "2024-01-02",
            ransomware = false,
            urgency = "high",
            advice = Finding.adviceFor("openssl", "3.0.15-1~deb12u2"),
            isKernel = false,
        )
        return ScanResult(
            status = ScanStatus.SCANNED,
            reason = null,
            ecosystem = "Debian:12",
            findings = listOf(finding),
            countsByBand = ScanResult.countsOf(listOf(finding)),
            kevCount = 1,
            notCoveredPackages = listOf("pve-manager"),
            notices = setOf(ScanNotice.FEED_STALE),
            inventoryTakenAt = 1_700_000_000_000L,
            feedAsOf = "2026-12-21T00:00:00Z",
            scannedAt = 1_700_000_100_000L,
        )
    }
}
