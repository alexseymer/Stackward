package dev.stackward.check

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityUpdatesTest {

    @Test
    fun matchesPendingSecurityUpdatesFromCheckSh() {
        val issue = CheckIssue("system", "medium", "3 security update(s) pending")
        assertTrue(issue.isSecurityUpdateNotice())
        assertTrue(listOf(issue).hasSecurityUpdateNotice())
    }

    @Test
    fun rebootRequiredIsNotASecurityUpdateNotice() {
        val issue = CheckIssue("system", "high", "Reboot required")
        assertFalse(issue.isSecurityUpdateNotice())
        assertFalse(listOf(issue).hasSecurityUpdateNotice())
    }

    @Test
    fun sameTextOnAnotherTypeDoesNotMatch() {
        val issue = CheckIssue("package", "medium", "3 security update(s) pending")
        assertFalse(issue.isSecurityUpdateNotice())
    }

    @Test
    fun textWithASuffixDoesNotMatch() {
        val issue = CheckIssue("system", "medium", "3 security update(s) pending now")
        assertFalse(issue.isSecurityUpdateNotice())
    }

    @Test
    fun withoutSecurityUpdateNoticeKeepsOrderAndOtherIssues() {
        val disk = CheckIssue("disk", "high", "/ at 90%")
        val notice = CheckIssue("system", "medium", "3 security update(s) pending")
        val reboot = CheckIssue("system", "high", "Reboot required")
        val service = CheckIssue("service", "critical", "Unit nginx.service failed")
        val kept = listOf(disk, notice, reboot, service).withoutSecurityUpdateNotice()
        assertEquals(listOf(disk, reboot, service), kept)
    }
}
