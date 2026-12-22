package dev.stackward.check

/**
 * Rule-based triage text from a [CheckResult] — no model, no network. Built only when the user
 * asks for a summary (on-demand in the UI).
 */
object CheckBriefing {

    enum class Verdict {
        /** No visible issues and full coverage. */
        ALL_CLEAR,
        /** No visible issues but some sources were not checked. */
        INCOMPLETE_COVERAGE,
        /** One or more visible issues. */
        NEEDS_ATTENTION,
    }

    data class Priority(
        val severity: IssueSeverity,
        val message: String,
        val advice: String?,
    )

    data class Model(
        val verdict: Verdict,
        val issueCount: Int,
        val blindSpotCount: Int,
        val ignoredUnitCount: Int,
        val priorities: List<Priority>,
        val systemHints: List<SystemHint>,
    )

    enum class SystemHint {
        REBOOT_REQUIRED,
        SECURITY_UPDATES_PENDING,
    }

    fun build(
        result: CheckResult,
        visibleIssues: List<CheckIssue>,
        ignoredServiceUnits: Set<String> = emptySet(),
    ): Model {
        val gaps = result.coverageGapList()
        val sorted = visibleIssues.sortedWith(
            compareByDescending<CheckIssue> { IssueSeverity.fromString(it.severity).ordinal }
                .thenBy { it.type }
                .thenBy { it.message },
        )
        val verdict = when {
            visibleIssues.isEmpty() && gaps.isEmpty() -> Verdict.ALL_CLEAR
            visibleIssues.isEmpty() -> Verdict.INCOMPLETE_COVERAGE
            else -> Verdict.NEEDS_ATTENTION
        }
        val systemHints = buildList {
            if (result.system.rebootRequired) add(SystemHint.REBOOT_REQUIRED)
            val sec = result.system.updatesSecurity
            if (sec != null && sec > 0) add(SystemHint.SECURITY_UPDATES_PENDING)
        }
        return Model(
            verdict = verdict,
            issueCount = visibleIssues.size,
            blindSpotCount = gaps.size,
            ignoredUnitCount = ignoredServiceUnits.size,
            priorities = sorted.take(3).map { issue ->
                Priority(
                    severity = IssueSeverity.fromString(issue.severity),
                    message = issue.message,
                    advice = issue.advice?.trim()?.takeIf { it.isNotEmpty() },
                )
            },
            systemHints = systemHints,
        )
    }
}