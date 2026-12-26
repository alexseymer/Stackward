package dev.stackward.ui.dashboard

import android.content.Context
import dev.stackward.R
import dev.stackward.check.Age
import dev.stackward.check.AgeUnit
import dev.stackward.check.CoverageGap
import dev.stackward.check.HostHealth
import dev.stackward.check.HostHealthMapper
import dev.stackward.vuln.DashboardCveKind
import dev.stackward.vuln.DashboardCveSummary
import dev.stackward.vuln.VulnDisplay
import dev.stackward.vuln.severity.SeverityBand

/** Localized text for dashboard/host-detail state. Strings live in the res values folders (strings.xml, en and de). */
object UiText {

    fun age(context: Context, age: Age): String = when (age.unit) {
        AgeUnit.NOW -> context.getString(R.string.age_just_now)
        AgeUnit.MINUTES -> context.resources.getQuantityString(R.plurals.age_minutes, age.value, age.value)
        AgeUnit.HOURS -> context.resources.getQuantityString(R.plurals.age_hours, age.value, age.value)
        AgeUnit.DAYS -> context.resources.getQuantityString(R.plurals.age_days, age.value, age.value)
    }

    fun healthName(context: Context, health: HostHealth): String = context.getString(
        when (health) {
            HostHealth.NEVER_CHECKED -> R.string.health_never_checked
            HostHealth.UNREACHABLE -> R.string.health_unreachable
            HostHealth.STALE -> R.string.health_stale
            HostHealth.CLEAN -> R.string.health_clean
            HostHealth.ISSUES -> R.string.health_issues
            HostHealth.UPDATES_NEEDED -> R.string.health_updates_needed
        },
    )

    fun gap(context: Context, gap: CoverageGap): String = context.getString(
        if (gap.denied) R.string.gap_denied else R.string.gap_unknown,
        gap.source,
    )

    fun statusLabel(context: Context, host: HostSummary, now: Long = System.currentTimeMillis()): String {
        val res = context.resources
        fun ageOf(ts: Long) = age(context, HostHealthMapper.age(ts, now))
        val checked = host.lastCheckedAt?.let(::ageOf)
        val issues = res.getQuantityString(R.plurals.issue_count, host.issueCount, host.issueCount)
        val blind = if (host.blindSpots > 0) {
            " · " + res.getQuantityString(R.plurals.blind_spot_count, host.blindSpots, host.blindSpots)
        } else {
            ""
        }
        return when (host.health) {
            HostHealth.NEVER_CHECKED -> context.getString(R.string.status_never_checked)
            HostHealth.UNREACHABLE -> {
                val failedAgo = host.lastFailureAt?.let(::ageOf) ?: context.getString(R.string.age_just_now)
                val last = checked?.let { context.getString(R.string.status_last_good, it) } ?: ""
                context.getString(R.string.status_unreachable, failedAgo) + last
            }
            HostHealth.STALE -> {
                val extra = if (host.issueCount > 0) " · $issues" else ""
                withUpdatesSuffix(
                    context,
                    host,
                    context.getString(R.string.status_stale, checked ?: "") + extra + blind,
                )
            }
            HostHealth.CLEAN ->
                if (host.blindSpots > 0) {
                    context.getString(R.string.status_clean_blind, blind, checked ?: "")
                } else {
                    context.getString(R.string.status_clean, checked ?: "")
                }
            HostHealth.ISSUES -> withUpdatesSuffix(
                context,
                host,
                context.getString(R.string.status_issues, issues, blind, checked ?: ""),
            )
            HostHealth.UPDATES_NEEDED ->
                context.getString(R.string.status_updates_needed, blind, checked ?: "")
        }
    }

    private fun withUpdatesSuffix(context: Context, host: HostSummary, text: String): String =
        if (host.updatesNeeded) {
            text + " · " + context.getString(R.string.status_updates_suffix)
        } else {
            text
        }

    fun batchMessage(context: Context, total: Int, failed: Int): String =
        if (failed == 0) {
            context.resources.getQuantityString(R.plurals.batch_all_ok, total, total)
        } else {
            context.resources.getQuantityString(R.plurals.batch_some_failed, total, total, failed)
        }

    fun inventoryBatchMessage(context: Context, total: Int, failed: Int): String =
        if (failed == 0) {
            context.resources.getQuantityString(R.plurals.inventory_batch_ok, total, total)
        } else {
            context.resources.getQuantityString(R.plurals.inventory_batch_failed, total, total, failed)
        }

    fun bandCounts(context: Context, counts: Map<SeverityBand, Int>): String {
        val parts = VulnDisplay.nonZeroBands(counts).map { (band, count) ->
            val plural = when (band) {
                SeverityBand.CRITICAL -> R.plurals.vuln_count_critical
                SeverityBand.HIGH -> R.plurals.vuln_count_high
                SeverityBand.MEDIUM -> R.plurals.vuln_count_medium
                SeverityBand.LOW -> R.plurals.vuln_count_low
                SeverityBand.UNSCORED -> R.plurals.vuln_count_unscored
            }
            context.resources.getQuantityString(plural, count, count)
        }
        return parts.joinToString(" · ")
    }

    fun dashboardCveLine(context: Context, summary: DashboardCveSummary): String {
        val base = when (summary.kind) {
            DashboardCveKind.NO_INVENTORY -> context.getString(R.string.vuln_dashboard_no_inventory)
            DashboardCveKind.NEVER_SCANNED -> context.getString(R.string.vuln_dashboard_never_scanned)
            DashboardCveKind.UNSUPPORTED -> context.getString(R.string.vuln_dashboard_unsupported)
            DashboardCveKind.NO_FEED -> context.getString(R.string.vuln_dashboard_no_feed)
            DashboardCveKind.NO_PACKAGES -> context.getString(R.string.vuln_dashboard_no_packages)
            DashboardCveKind.SCANNED -> {
                val counts = bandCounts(context, summary.countsByBand)
                if (counts.isEmpty()) context.getString(R.string.vuln_dashboard_none) else counts
            }
        }
        return buildList {
            add(base)
            if (summary.kevCount > 0) add(context.getString(R.string.vuln_dashboard_kev))
            if (summary.dataIncomplete) add(context.getString(R.string.vuln_dashboard_incomplete))
            if (summary.dataOutdated) add(context.getString(R.string.vuln_dashboard_outdated))
        }.joinToString(" · ")
    }
}
