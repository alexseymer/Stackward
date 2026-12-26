package dev.stackward.vuln.severity

import dev.stackward.vuln.feed.ScoreOrigin
import dev.stackward.vuln.feed.ScoreRecord
import dev.stackward.vuln.feed.cvssVersionRank

/**
 * Picks the single severity for a finding, in the order from PRD.md §5.5:
 * distro CVSS, then NVD Primary, then CNA Secondary, then the distro label, then unscored.
 * Inside one NVD origin, CVSS 3.1 beats 3.0, then 4.0, then 2.0.
 */
object SeverityResolver {

    fun resolve(
        distroScore: DistroCvss?,
        nvdScores: List<ScoreRecord>,
        distroLabel: String?,
    ): Severity {
        if (distroScore != null) {
            return fromNumeric(
                score = distroScore.baseScore,
                version = distroScore.cvssVersion,
                source = SeveritySource.DISTRO,
            )
        }
        best(nvdScores, ScoreOrigin.NVD_PRIMARY)?.let { record ->
            return fromNumeric(record.baseScore, record.cvssVersion, SeveritySource.NVD)
        }
        best(nvdScores, ScoreOrigin.CNA_SECONDARY)?.let { record ->
            return fromNumeric(record.baseScore, record.cvssVersion, SeveritySource.CNA)
        }
        return fromLabel(distroLabel)
    }

    private fun best(records: List<ScoreRecord>, origin: ScoreOrigin): ScoreRecord? {
        var chosen: ScoreRecord? = null
        var rank = -1
        for (record in records) {
            if (record.origin != origin) continue
            val next = cvssVersionRank(record.cvssVersion)
            if (chosen == null || next > rank) {
                chosen = record
                rank = next
            }
        }
        return chosen
    }

    private fun fromNumeric(score: Double, version: String, source: SeveritySource): Severity {
        return Severity(
            band = SeverityBand.fromScore(score),
            score = score,
            cvssVersion = version,
            source = source,
            label = null,
        )
    }

    private fun fromLabel(distroLabel: String?): Severity {
        val trimmed = distroLabel?.trim().orEmpty()
        val band = labelBand(trimmed)
        if (band == null || band == SeverityBand.UNSCORED) {
            return Severity(
                band = SeverityBand.UNSCORED,
                score = null,
                cvssVersion = null,
                source = SeveritySource.NONE,
                label = null,
            )
        }
        return Severity(
            band = band,
            score = null,
            cvssVersion = null,
            source = SeveritySource.DISTRO_LABEL,
            label = trimmed,
        )
    }

    private fun labelBand(label: String): SeverityBand? {
        if (label.isEmpty()) return SeverityBand.UNSCORED
        return when (label.lowercase(java.util.Locale.US)) {
            "critical" -> SeverityBand.CRITICAL
            "high" -> SeverityBand.HIGH
            "medium" -> SeverityBand.MEDIUM
            "low", "unimportant", "negligible" -> SeverityBand.LOW
            "not yet assigned", "unknown" -> SeverityBand.UNSCORED
            else -> null
        }
    }
}
