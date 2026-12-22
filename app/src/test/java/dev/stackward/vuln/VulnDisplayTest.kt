package dev.stackward.vuln

import dev.stackward.vuln.scan.Finding
import dev.stackward.vuln.scan.ScanNotice
import dev.stackward.vuln.scan.ScanResult
import dev.stackward.vuln.scan.ScanStatus
import dev.stackward.vuln.scan.VulnScanner
import dev.stackward.vuln.severity.Severity
import dev.stackward.vuln.severity.SeverityBand
import dev.stackward.vuln.severity.SeveritySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VulnDisplayTest {

    @Test
    fun filter_allKeepsScannerOrder() {
        val findings = listOf(finding("CVE-1", SeverityBand.HIGH), finding("CVE-2", SeverityBand.CRITICAL, kev = true))
        assertEquals(findings, VulnDisplay.filterFindings(findings, FindingFilter.ALL))
    }

    @Test
    fun filter_bandFixAndKev() {
        val findings = listOf(
            finding("CVE-C", SeverityBand.CRITICAL, fixed = "1.1"),
            finding("CVE-H", SeverityBand.HIGH, kev = true, fixed = null),
            finding("CVE-M", SeverityBand.MEDIUM, fixed = null),
        )
        assertEquals(listOf("CVE-C"), VulnDisplay.filterFindings(findings, FindingFilter.CRITICAL).map { it.cveId })
        assertEquals(listOf("CVE-C"), VulnDisplay.filterFindings(findings, FindingFilter.FIX_AVAILABLE).map { it.cveId })
        assertEquals(listOf("CVE-H"), VulnDisplay.filterFindings(findings, FindingFilter.KNOWN_EXPLOITED).map { it.cveId })
    }

    @Test
    fun findingKey_isStableAndUniquePerMatch() {
        val a = finding("CVE-1", SeverityBand.LOW, source = "openssl", installed = "1.0")
        val b = finding("CVE-1", SeverityBand.LOW, source = "openssl", installed = "1.1")
        assertEquals(VulnDisplay.findingKey(a), VulnDisplay.findingKey(a.copy()))
        assertTrue(VulnDisplay.findingKey(a) != VulnDisplay.findingKey(b))
    }

    @Test
    fun dashboard_noInventoryNeverScannedUnsupportedNoFeed() {
        assertEquals(DashboardCveKind.NO_INVENTORY, VulnDisplay.dashboardSummary(false, null).kind)
        assertEquals(DashboardCveKind.NEVER_SCANNED, VulnDisplay.dashboardSummary(true, null).kind)
        assertEquals(
            DashboardCveKind.UNSUPPORTED,
            VulnDisplay.dashboardSummary(true, result(ScanStatus.UNSUPPORTED_DISTRO, reason = "Ubuntu")).kind,
        )
        assertEquals(
            DashboardCveKind.NO_FEED,
            VulnDisplay.dashboardSummary(true, result(ScanStatus.NO_FEED)).kind,
        )
        assertEquals(
            DashboardCveKind.NO_PACKAGES,
            VulnDisplay.dashboardSummary(true, result(ScanStatus.NO_PACKAGES)).kind,
        )
    }

    @Test
    fun dashboard_scannedUsesHasProblemOnlyFromScanResult() {
        val critical = finding("CVE-C", SeverityBand.CRITICAL)
        val scan = result(ScanStatus.SCANNED, findings = listOf(critical))
        val summary = VulnDisplay.dashboardSummary(true, scan)
        assertEquals(DashboardCveKind.SCANNED, summary.kind)
        assertTrue(summary.hasProblem)
        assertEquals(scan.hasProblem, summary.hasProblem)
        assertEquals(SeverityBand.CRITICAL, summary.worstBand)

        val medium = result(ScanStatus.SCANNED, findings = listOf(finding("CVE-M", SeverityBand.MEDIUM)))
        assertFalse(VulnDisplay.dashboardSummary(true, medium).hasProblem)
    }

    @Test
    fun hasProblem_needsAnAvailableFix() {
        fun problem(vararg findings: Finding) = result(ScanStatus.SCANNED, findings = findings.toList()).hasProblem
        val criticalNoFix = finding("CVE-C", SeverityBand.CRITICAL, fixed = null)
        val kevNoFix = finding("CVE-K", SeverityBand.MEDIUM, kev = true, fixed = null)
        val highWithFix = finding("CVE-H", SeverityBand.HIGH, fixed = "2.0")

        // The fix must belong to the critical or exploited CVE itself, not to another finding.
        assertFalse(problem(criticalNoFix, kevNoFix, highWithFix))
        assertTrue(problem(criticalNoFix.copy(fixedVersion = "2.0")))
        assertTrue(problem(kevNoFix.copy(fixedVersion = "2.0")))

        val summary = VulnDisplay.dashboardSummary(true, result(ScanStatus.SCANNED, findings = listOf(criticalNoFix)))
        assertEquals(1, summary.countsByBand[SeverityBand.CRITICAL])
        assertEquals(SeverityBand.CRITICAL, summary.worstBand)
    }

    @Test
    fun storedResult_becomesOutdatedAfterTheScan() {
        val day = 24L * 60L * 60L * 1000L
        val scannedAt = java.time.Instant.parse("2026-12-01T00:00:00Z").toEpochMilli()
        val fresh = result(ScanStatus.SCANNED)
            .copy(inventoryTakenAt = scannedAt, feedAsOf = "2026-12-01T00:00:00Z", notices = emptySet())

        assertFalse(VulnDisplay.dashboardSummary(true, VulnScanner.withCurrentAge(fresh, scannedAt + 2 * day)).dataOutdated)
        val afterFour = VulnScanner.withCurrentAge(fresh, scannedAt + 4 * day)
        assertEquals(setOf(ScanNotice.FEED_STALE), afterFour.notices)
        assertTrue(VulnDisplay.dashboardSummary(true, afterFour).dataOutdated)
        assertEquals(
            setOf(ScanNotice.FEED_STALE, ScanNotice.INVENTORY_STALE),
            VulnScanner.withCurrentAge(fresh, scannedAt + 8 * day).notices,
        )
    }

    @Test
    fun dashboard_incompleteFeedIsFlagged() {
        val scan = result(ScanStatus.SCANNED).copy(notices = setOf(ScanNotice.FEED_INCOMPLETE))
        assertTrue(VulnDisplay.dashboardSummary(true, scan).dataIncomplete)
    }

    @Test
    fun groupByFix_keepsOrderWithinGroupsAndLosesNothing() {
        val findings = listOf(
            finding("CVE-C", SeverityBand.CRITICAL, fixed = "1.1"),
            finding("CVE-H", SeverityBand.HIGH, kev = true, fixed = null),
            finding("CVE-M", SeverityBand.MEDIUM, fixed = "2.0"),
            finding("CVE-L", SeverityBand.LOW, fixed = null),
            finding("CVE-U", SeverityBand.UNSCORED, fixed = "3.0"),
        )
        val groups = VulnDisplay.groupByFix(findings)
        assertEquals(listOf("CVE-C", "CVE-M", "CVE-U"), groups.fixable.map { it.cveId })
        assertEquals(listOf("CVE-H", "CVE-L"), groups.noFix.map { it.cveId })
        assertEquals(findings.size, groups.fixable.size + groups.noFix.size)
        assertEquals(findings.toSet(), (groups.fixable + groups.noFix).toSet())
    }

    @Test
    fun groupByFix_emptyInput() {
        val groups = VulnDisplay.groupByFix(emptyList())
        assertTrue(groups.fixable.isEmpty())
        assertTrue(groups.noFix.isEmpty())
    }

    @Test
    fun groupByFix_allFixable() {
        val findings = listOf(
            finding("CVE-1", SeverityBand.HIGH, fixed = "1.0"),
            finding("CVE-2", SeverityBand.LOW, fixed = "2.0"),
        )
        val groups = VulnDisplay.groupByFix(findings)
        assertEquals(findings, groups.fixable)
        assertTrue(groups.noFix.isEmpty())
    }

    @Test
    fun groupByFix_noneFixable() {
        val findings = listOf(
            finding("CVE-1", SeverityBand.CRITICAL, fixed = null),
            finding("CVE-2", SeverityBand.MEDIUM, kev = true, fixed = null),
        )
        val groups = VulnDisplay.groupByFix(findings)
        assertTrue(groups.fixable.isEmpty())
        assertEquals(findings, groups.noFix)
    }

    @Test
    fun nonZeroBands_omitsEmptyBands() {
        val counts = ScanResult.emptyCounts().toMutableMap()
        counts[SeverityBand.CRITICAL] = 13
        counts[SeverityBand.HIGH] = 83
        counts[SeverityBand.MEDIUM] = 0
        val bands = VulnDisplay.nonZeroBands(counts)
        assertEquals(listOf(SeverityBand.CRITICAL to 13, SeverityBand.HIGH to 83), bands)
    }

    private fun finding(
        id: String,
        band: SeverityBand,
        kev: Boolean = false,
        fixed: String? = "2.0",
        source: String = "pkg",
        installed: String = "1.0",
    ) = Finding(
        cveId = id,
        sourcePackage = source,
        binaryPackages = listOf(source),
        installedVersion = installed,
        fixedVersion = fixed,
        severity = Severity(band, 9.0, "3.1", SeveritySource.NVD, null),
        kev = kev,
        kevDateAdded = null,
        ransomware = false,
        urgency = null,
        advice = "Upgrade $source",
        isKernel = false,
    )

    private fun result(
        status: ScanStatus,
        findings: List<Finding> = emptyList(),
        reason: String? = null,
    ) = ScanResult(
        status = status,
        reason = reason,
        ecosystem = "Debian:13",
        findings = findings,
        countsByBand = ScanResult.countsOf(findings),
        kevCount = findings.count { it.kev },
        notCoveredPackages = emptyList(),
        notices = emptySet(),
        inventoryTakenAt = 1L,
        feedAsOf = "2026-12-21T00:00:00Z",
        scannedAt = 2L,
    )
}
