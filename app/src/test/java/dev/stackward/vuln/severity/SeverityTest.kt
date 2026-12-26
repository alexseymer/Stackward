package dev.stackward.vuln.severity

import dev.stackward.vuln.feed.ScoreOrigin
import dev.stackward.vuln.feed.ScoreRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeverityTest {

    @Test
    fun bands_followCvssBoundaries() {
        val cases = listOf(
            0.0 to SeverityBand.UNSCORED,
            0.1 to SeverityBand.LOW,
            3.9 to SeverityBand.LOW,
            4.0 to SeverityBand.MEDIUM,
            6.9 to SeverityBand.MEDIUM,
            7.0 to SeverityBand.HIGH,
            8.9 to SeverityBand.HIGH,
            9.0 to SeverityBand.CRITICAL,
            10.0 to SeverityBand.CRITICAL,
        )
        for ((score, band) in cases) {
            assertEquals(score.toString(), band, SeverityBand.fromScore(score))
        }
    }

    @Test
    fun distroCvss_winsOverNvdAndLabel() {
        val severity = SeverityResolver.resolve(
            distroScore = DistroCvss("3.1", 9.8, "CVSS:3.1/AV:N"),
            nvdScores = listOf(score("CVE-1", 5.0, ScoreOrigin.NVD_PRIMARY, "3.1")),
            distroLabel = "low",
        )
        assertEquals(SeverityBand.CRITICAL, severity.band)
        assertEquals(SeveritySource.DISTRO, severity.source)
        assertEquals(9.8, severity.score!!, 0.0001)
        assertEquals("3.1", severity.cvssVersion)
        assertEquals("CVSS 3.1 9.8 · distro", severity.displayText())
    }

    @Test
    fun nvdPrimary_winsOverSecondary_evenWhenSecondaryIsHigher() {
        val severity = SeverityResolver.resolve(
            distroScore = null,
            nvdScores = listOf(
                score("CVE-1", 9.8, ScoreOrigin.CNA_SECONDARY, "3.1"),
                score("CVE-1", 4.0, ScoreOrigin.NVD_PRIMARY, "3.1"),
            ),
            distroLabel = "critical",
        )
        assertEquals(SeverityBand.MEDIUM, severity.band)
        assertEquals(SeveritySource.NVD, severity.source)
        assertEquals(4.0, severity.score!!, 0.0001)
        assertEquals("CVSS 3.1 4.0 · NVD", severity.displayText())
    }

    @Test
    fun cnaSecondary_usedWhenPrimaryIsMissing() {
        val severity = SeverityResolver.resolve(
            distroScore = null,
            nvdScores = listOf(score("CVE-1", 8.7, ScoreOrigin.CNA_SECONDARY, "3.1")),
            distroLabel = "low",
        )
        assertEquals(SeverityBand.HIGH, severity.band)
        assertEquals(SeveritySource.CNA, severity.source)
        assertEquals("CVSS 3.1 8.7 · CNA", severity.displayText())
    }

    @Test
    fun withinNvd_prefers31Over2EvenIfV2ScoresHigher() {
        val severity = SeverityResolver.resolve(
            distroScore = null,
            nvdScores = listOf(
                score("CVE-1", 10.0, ScoreOrigin.NVD_PRIMARY, "2.0"),
                score("CVE-1", 4.0, ScoreOrigin.NVD_PRIMARY, "3.1"),
                score("CVE-1", 9.0, ScoreOrigin.NVD_PRIMARY, "4.0"),
            ),
            distroLabel = null,
        )
        assertEquals("3.1", severity.cvssVersion)
        assertEquals(4.0, severity.score!!, 0.0001)
        assertEquals(SeverityBand.MEDIUM, severity.band)
        assertEquals("CVSS 3.1 4.0 · NVD", severity.displayText())
    }

    @Test
    fun labels_mapCaseInsensitively() {
        assertLabel("critical", SeverityBand.CRITICAL, "Debian: critical (label)")
        assertLabel("HIGH", SeverityBand.HIGH, "Debian: high (label)")
        assertLabel(" medium ", SeverityBand.MEDIUM, "Debian: medium (label)")
        assertLabel("low", SeverityBand.LOW, "Debian: low (label)")
        assertLabel("unimportant", SeverityBand.LOW, "Debian: unimportant (label)")
        assertLabel("Negligible", SeverityBand.LOW, "Debian: negligible (label)")
    }

    @Test
    fun unknownLabels_areUnscored() {
        for (label in listOf("not yet assigned", "Not Yet Assigned", "", "unknown", "UNKNOWN", null)) {
            val severity = SeverityResolver.resolve(null, emptyList(), label)
            assertEquals(label, SeverityBand.UNSCORED, severity.band)
            assertEquals(SeveritySource.NONE, severity.source)
            assertNull(severity.score)
            assertNull(severity.label)
            assertEquals("unscored", severity.displayText())
        }
    }

    @Test
    fun zeroScore_isUnscoredButKeepsTheNumericSource() {
        val severity = SeverityResolver.resolve(
            distroScore = null,
            nvdScores = listOf(score("CVE-1", 0.0, ScoreOrigin.NVD_PRIMARY, "3.1")),
            distroLabel = "high",
        )
        assertEquals(SeverityBand.UNSCORED, severity.band)
        assertEquals(SeveritySource.NVD, severity.source)
        assertEquals("CVSS 3.1 0.0 · NVD", severity.displayText())
    }

    private fun assertLabel(label: String, band: SeverityBand, text: String) {
        val severity = SeverityResolver.resolve(null, emptyList(), label)
        assertEquals(label, band, severity.band)
        assertEquals(SeveritySource.DISTRO_LABEL, severity.source)
        assertNull(severity.score)
        assertEquals(text, severity.displayText())
    }

    private fun score(id: String, value: Double, origin: ScoreOrigin, version: String) = ScoreRecord(
        cveId = id,
        cvssVersion = version,
        baseScore = value,
        vector = "V",
        origin = origin,
    )
}
