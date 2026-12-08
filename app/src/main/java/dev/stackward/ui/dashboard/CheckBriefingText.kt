package dev.stackward.ui.dashboard

import android.content.Context
import dev.stackward.R
import dev.stackward.check.CheckBriefing
import dev.stackward.check.IssueSeverity

object CheckBriefingText {

    data class Display(
        val headline: String,
        val paragraphs: List<String>,
        val priorities: List<PriorityLine>,
        val footnote: String,
    )

    data class PriorityLine(
        val label: String,
        val message: String,
        val advice: String?,
    )

    fun format(context: Context, model: CheckBriefing.Model): Display {
        val res = context.resources
        val headline = when (model.verdict) {
            CheckBriefing.Verdict.ALL_CLEAR ->
                res.getString(R.string.briefing_headline_clean)
            CheckBriefing.Verdict.INCOMPLETE_COVERAGE ->
                res.getString(R.string.briefing_headline_partial, model.blindSpotCount)
            CheckBriefing.Verdict.NEEDS_ATTENTION ->
                res.getQuantityString(
                    R.plurals.briefing_headline_issues,
                    model.issueCount,
                    model.issueCount,
                )
        }
        val paragraphs = buildList {
            when (model.verdict) {
                CheckBriefing.Verdict.ALL_CLEAR ->
                    add(res.getString(R.string.briefing_body_clean))
                CheckBriefing.Verdict.INCOMPLETE_COVERAGE ->
                    add(res.getString(R.string.briefing_body_partial))
                CheckBriefing.Verdict.NEEDS_ATTENTION ->
                    add(res.getString(R.string.briefing_body_issues))
            }
            if (model.ignoredUnitCount > 0) {
                add(
                    res.getQuantityString(
                        R.plurals.briefing_ignored_units,
                        model.ignoredUnitCount,
                        model.ignoredUnitCount,
                    ),
                )
            }
            model.systemHints.forEach { hint ->
                add(
                    when (hint) {
                        CheckBriefing.SystemHint.REBOOT_REQUIRED ->
                            res.getString(R.string.briefing_hint_reboot)
                        CheckBriefing.SystemHint.SECURITY_UPDATES_PENDING ->
                            res.getString(R.string.briefing_hint_security_updates)
                    },
                )
            }
            if (model.verdict == CheckBriefing.Verdict.NEEDS_ATTENTION && model.issueCount > model.priorities.size) {
                add(
                    res.getQuantityString(
                        R.plurals.briefing_more_issues,
                        model.issueCount - model.priorities.size,
                        model.issueCount - model.priorities.size,
                    ),
                )
            }
        }
        val priorities = model.priorities.mapIndexed { index, p ->
            PriorityLine(
                label = severityLabel(context, p.severity, index + 1),
                message = p.message,
                advice = p.advice,
            )
        }
        return Display(
            headline = headline,
            paragraphs = paragraphs,
            priorities = priorities,
            footnote = res.getString(R.string.briefing_footnote_rule_based),
        )
    }

    private fun severityLabel(context: Context, severity: IssueSeverity, rank: Int): String {
        val name = when (severity) {
            IssueSeverity.CRITICAL -> context.getString(R.string.severity_critical)
            IssueSeverity.HIGH -> context.getString(R.string.severity_high)
            IssueSeverity.MEDIUM -> context.getString(R.string.severity_medium)
            IssueSeverity.LOW -> context.getString(R.string.severity_low)
        }
        return context.getString(R.string.briefing_priority_label, rank, name)
    }
}