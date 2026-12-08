package dev.stackward.check

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServiceIssueFilterTest {

    @Test
    fun serviceUnitName_parsesCheckShMessage() {
        val issue = CheckIssue("service", "critical", "Unit motd-news.service failed")
        assertEquals("motd-news.service", issue.serviceUnitName())
    }

    @Test
    fun serviceUnitName_nonServiceReturnsNull() {
        assertNull(CheckIssue("disk", "high", "x").serviceUnitName())
    }

    @Test
    fun issuesIgnoringServices_filtersOnlyNamedUnits() {
        val result = CheckResult(
            timestamp = "t",
            hostname = "h",
            issues = listOf(
                CheckIssue("service", "critical", "Unit motd-news.service failed"),
                CheckIssue("service", "critical", "Unit nginx.service failed"),
                CheckIssue("disk", "high", "/ at 90%"),
            ),
        )
        val visible = result.issuesIgnoringServices(setOf("motd-news.service"))
        assertEquals(2, visible.size)
        assertEquals(setOf("disk", "service"), visible.map { it.type }.toSet())
        assertEquals(IssueSeverity.CRITICAL, visible.maxSeverityOrNull())
    }
}