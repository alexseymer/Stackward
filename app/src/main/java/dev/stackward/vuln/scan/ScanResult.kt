package dev.stackward.vuln.scan

import dev.stackward.vuln.severity.SeverityBand

/** Why a scan produced (or did not produce) findings. Never report "0 CVEs" for a non-[SCANNED] status. */
enum class ScanStatus {
    SCANNED,
    UNSUPPORTED_DISTRO,
    NO_FEED,
    NO_PACKAGES,
}

/** Honesty flags shown with a scan (PRD.md §5.5 Display / D12). */
enum class ScanNotice {
    FEED_INCOMPLETE,
    FEED_STALE,
    INVENTORY_STALE,
    REBOOT_PENDING,

    /** The running kernel is not a Debian kernel (Proxmox, container), so it was not checked. */
    KERNEL_NOT_COVERED,
    THIRD_PARTY_NOT_COVERED,
}

/**
 * Outcome of one offline scan of a host inventory against the local feed.
 * [countsByBand] always contains every [SeverityBand], with 0 when a band is empty.
 */
data class ScanResult(
    val status: ScanStatus,
    val reason: String?,
    val ecosystem: String?,
    val findings: List<Finding>,
    val countsByBand: Map<SeverityBand, Int>,
    val kevCount: Int,
    val notCoveredPackages: List<String>,
    val notices: Set<ScanNotice>,
    val inventoryTakenAt: Long,
    val feedAsOf: String?,
    val scannedAt: Long,
) {
    /**
     * A critical or KEV-listed finding counts as "has a problem" only when a fix is available (D12):
     * otherwise a host stays red with nothing to do. Findings without a fix are still listed and counted.
     */
    val hasProblem: Boolean
        get() = findings.any {
            it.fixedVersion != null && (it.severity.band == SeverityBand.CRITICAL || it.kev)
        }

    /** Worst band among findings, or null when there are none. */
    val worstBand: SeverityBand?
        get() = findings.minByOrNull { bandRank(it.severity.band) }?.severity?.band

    companion object {
        fun emptyCounts(): Map<SeverityBand, Int> =
            SeverityBand.entries.associateWith { 0 }

        fun countsOf(findings: List<Finding>): Map<SeverityBand, Int> {
            val counts = emptyCounts().toMutableMap()
            for (finding in findings) {
                val band = finding.severity.band
                counts[band] = (counts[band] ?: 0) + 1
            }
            return counts
        }

        internal fun bandRank(band: SeverityBand): Int = when (band) {
            SeverityBand.CRITICAL -> 0
            SeverityBand.HIGH -> 1
            SeverityBand.MEDIUM -> 2
            SeverityBand.LOW -> 3
            SeverityBand.UNSCORED -> 4
        }
    }
}
