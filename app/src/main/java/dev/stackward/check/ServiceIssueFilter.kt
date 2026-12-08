package dev.stackward.check

/** Parses the systemd unit name from a `check.sh` service issue (`Unit foo.service failed`). */
fun CheckIssue.serviceUnitName(): String? {
    if (type != "service") return null
    val prefix = "Unit "
    val suffix = " failed"
    if (!message.startsWith(prefix) || !message.endsWith(suffix)) return null
    return message.removePrefix(prefix).removeSuffix(suffix).takeIf { it.isNotEmpty() }
}

/** Issues visible to the operator after applying the per-host ignored-units list (app-only). */
fun CheckResult.issuesIgnoringServices(ignoredUnits: Set<String>): List<CheckIssue> =
    issues.filter { issue ->
        val unit = issue.serviceUnitName()
        unit == null || unit !in ignoredUnits
    }

fun List<CheckIssue>.maxSeverityOrNull(): IssueSeverity? =
    map { IssueSeverity.fromString(it.severity) }.maxOrNull()