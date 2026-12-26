package dev.stackward.check

/**
 * check.sh reports pending apt security updates as a `system` issue whose message is
 * exactly `"<N> security update(s) pending"`. Other `system` issues (notably
 * "Reboot required") are real problems and must stay visible.
 */
private val SECURITY_UPDATE_NOTICE = Regex("""^\d+ security update\(s\) pending$""")

fun CheckIssue.isSecurityUpdateNotice(): Boolean =
    type == "system" && SECURITY_UPDATE_NOTICE.matches(message)

fun List<CheckIssue>.withoutSecurityUpdateNotice(): List<CheckIssue> =
    filterNot { it.isSecurityUpdateNotice() }

fun List<CheckIssue>.hasSecurityUpdateNotice(): Boolean =
    any { it.isSecurityUpdateNotice() }
