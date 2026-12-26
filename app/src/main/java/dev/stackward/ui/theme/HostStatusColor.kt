package dev.stackward.ui.theme

import androidx.compose.ui.graphics.Color
import dev.stackward.check.HostHealth
import dev.stackward.check.IssueSeverity

fun hostHealthColor(health: HostHealth, maxSeverity: IssueSeverity?): Color = when (health) {
    HostHealth.NEVER_CHECKED -> StackwardColor.StatusUnknown
    HostHealth.UNREACHABLE -> StackwardColor.StatusCritical
    HostHealth.STALE -> StackwardColor.StatusMedium
    HostHealth.CLEAN -> StackwardColor.StatusClean
    HostHealth.UPDATES_NEEDED -> StackwardColor.Primary
    HostHealth.ISSUES -> when (maxSeverity) {
        IssueSeverity.CRITICAL -> StackwardColor.StatusCritical
        IssueSeverity.HIGH -> StackwardColor.StatusHigh
        IssueSeverity.MEDIUM -> StackwardColor.StatusMedium
        else -> StackwardColor.StatusClean
    }
}