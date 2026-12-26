package dev.stackward.vuln.severity

import java.util.Locale

/** CVSS qualitative bands. 0.0 is CVSS "None" and is shown as unscored. */
enum class SeverityBand {
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW,
    UNSCORED,
    ;

    companion object {
        fun fromScore(score: Double): SeverityBand = when {
            score >= 9.0 -> CRITICAL
            score >= 7.0 -> HIGH
            score >= 4.0 -> MEDIUM
            score >= 0.1 -> LOW
            else -> UNSCORED
        }
    }
}

/** Which rule produced the score that is shown for a finding. */
enum class SeveritySource {
    DISTRO,
    NVD,
    CNA,
    DISTRO_LABEL,
    NONE,
}

/**
 * The one score a finding shows.
 * [score] and [cvssVersion] are set for a numeric CVSS value.
 * [label] is the distro urgency text when [source] is [SeveritySource.DISTRO_LABEL].
 */
data class Severity(
    val band: SeverityBand,
    val score: Double?,
    val cvssVersion: String?,
    val source: SeveritySource,
    val label: String?,
) {
    fun displayText(): String {
        val numeric = score
        val version = cvssVersion
        if (numeric != null && version != null) {
            val who = when (source) {
                SeveritySource.NVD -> "NVD"
                SeveritySource.CNA -> "CNA"
                SeveritySource.DISTRO -> "distro"
                SeveritySource.DISTRO_LABEL, SeveritySource.NONE -> return "unscored"
            }
            return "CVSS $version ${formatScore(numeric)} · $who"
        }
        if (source == SeveritySource.DISTRO_LABEL) {
            val text = label.orEmpty().lowercase(Locale.US)
            return "Debian: $text (label)"
        }
        return "unscored"
    }

    private fun formatScore(value: Double): String = String.format(Locale.US, "%.1f", value)
}

/** A distro-published CVSS base score. NVD scores use [dev.stackward.vuln.feed.ScoreRecord]. */
data class DistroCvss(
    val cvssVersion: String,
    val baseScore: Double,
    val vector: String,
)
