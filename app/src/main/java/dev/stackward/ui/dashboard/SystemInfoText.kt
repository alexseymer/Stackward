package dev.stackward.ui.dashboard

import android.content.Context
import dev.stackward.R
import dev.stackward.check.CheckCoverage
import dev.stackward.check.CheckResult
import dev.stackward.check.CheckSystemInfo

object SystemInfoText {

    fun uptime(context: Context, seconds: Long): String {
        val days = seconds / 86_400
        val hours = (seconds % 86_400) / 3_600
        val minutes = (seconds % 3_600) / 60
        return when {
            days > 0 -> context.resources.getQuantityString(
                R.plurals.system_uptime_days,
                days.toInt(),
                days,
                hours,
            )
            hours > 0 -> context.resources.getQuantityString(
                R.plurals.system_uptime_hours,
                hours.toInt(),
                hours,
                minutes,
            )
            else -> context.resources.getQuantityString(
                R.plurals.system_uptime_minutes,
                maxOf(minutes, 1).toInt(),
                maxOf(minutes, 1),
            )
        }
    }

    fun updatesLine(context: Context, system: CheckSystemInfo, updatesCoverage: String): String {
        if (system.updatesTotal != null && system.updatesSecurity != null) {
            return if (system.updatesTotal == 0) {
                context.getString(R.string.detail_system_updates_none)
            } else {
                context.getString(
                    R.string.detail_system_updates_fmt,
                    system.updatesTotal,
                    system.updatesSecurity,
                )
            }
        }
        return when (updatesCoverage) {
            "absent" -> context.getString(R.string.detail_system_updates_absent)
            "denied" -> context.getString(R.string.detail_system_updates_denied)
            else -> context.getString(R.string.detail_system_updates_unknown)
        }
    }

    fun rebootLine(context: Context, rebootRequired: Boolean): String = context.getString(
        if (rebootRequired) R.string.detail_system_reboot_yes else R.string.detail_system_reboot_no,
    )

    fun checkScriptLine(context: Context, result: CheckResult): String {
        val version = result.scriptVersion
        return if (version > 0) {
            context.getString(R.string.detail_system_check_script_fmt, version)
        } else {
            context.getString(R.string.detail_system_check_script_unknown)
        }
    }

    fun hasDisplayableFacts(result: CheckResult): Boolean {
        val s = result.system
        return s.os.isNotBlank() ||
            s.kernel.isNotBlank() ||
            s.uptimeSeconds != null ||
            result.scriptVersion > 0 ||
            s.rebootRequired ||
            s.updatesTotal != null ||
            result.coverage.updates != CheckCoverage.UNKNOWN
    }
}