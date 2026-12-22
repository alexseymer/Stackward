package dev.stackward.check

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckBriefingTest {

    private val base = CheckResult(
        timestamp = "t",
        hostname = "h",
        issues = emptyList(),
    )

    @Test
    fun build_allClearWhenNoIssuesAndFullCoverage() {
        val model = CheckBriefing.build(
            base.copy(coverage = CheckCoverage("ok", "absent", "ok", "absent")),
            visibleIssues = emptyList(),
        )
        assertEquals(CheckBriefing.Verdict.ALL_CLEAR, model.verdict)
        assertTrue(model.priorities.isEmpty())
    }

    @Test
    fun build_incompleteWhenGapsButNoIssues() {
        val model = CheckBriefing.build(
            base.copy(coverage = CheckCoverage("denied", "absent", "ok", "absent")),
            visibleIssues = emptyList(),
        )
        assertEquals(CheckBriefing.Verdict.INCOMPLETE_COVERAGE, model.verdict)
        assertEquals(1, model.blindSpotCount)
    }

    @Test
    fun build_prioritizesCriticalFirst() {
        val issues = listOf(
            CheckIssue("disk", "high", "disk full"),
            CheckIssue("service", "critical", "unit down"),
            CheckIssue("logs", "medium", "many errors"),
        )
        val model = CheckBriefing.build(base, issues)
        assertEquals(CheckBriefing.Verdict.NEEDS_ATTENTION, model.verdict)
        assertEquals(3, model.priorities.size)
        assertEquals("unit down", model.priorities[0].message)
        assertEquals(IssueSeverity.CRITICAL, model.priorities[0].severity)
    }

    @Test
    fun build_capsTopThreeAndCountsIgnored() {
        val issues = (1..5).map { n ->
            CheckIssue("x", "low", "msg$n")
        }
        val model = CheckBriefing.build(
            base,
            issues,
            ignoredServiceUnits = setOf("a.service", "b.service"),
        )
        assertEquals(3, model.priorities.size)
        assertEquals(2, model.ignoredUnitCount)
    }

    @Test
    fun build_systemHintsFromFacts() {
        val model = CheckBriefing.build(
            base.copy(
                system = CheckSystemInfo(
                    rebootRequired = true,
                    updatesSecurity = 2,
                    updatesTotal = 5,
                ),
            ),
            emptyList(),
        )
        assertTrue(CheckBriefing.SystemHint.REBOOT_REQUIRED in model.systemHints)
        assertTrue(CheckBriefing.SystemHint.SECURITY_UPDATES_PENDING in model.systemHints)
    }
}