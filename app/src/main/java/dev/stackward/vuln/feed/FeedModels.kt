package dev.stackward.vuln.feed

import java.time.Instant

/**
 * One affected package range from a Debian OSV `DEBIAN-CVE-*` entry.
 * [fixed] is null when the release has no fix yet. [sourceId] is the OSV id.
 */
data class AffectedRecord(
    val cveId: String,
    val ecosystem: String,
    val packageName: String,
    val introduced: String?,
    val fixed: String?,
    val urgency: String?,
    val sourceId: String,
    val modified: String,
)

/** Where a CVSS base score was taken from inside an NVD record. */
enum class ScoreOrigin {
    NVD_PRIMARY,
    CNA_SECONDARY,
}

/** One kept CVSS base score. At most one record per [origin] is stored for a CVE. */
data class ScoreRecord(
    val cveId: String,
    val cvssVersion: String,
    val baseScore: Double,
    val vector: String,
    val origin: ScoreOrigin,
)

/** Preference used when several CVSS versions exist for the same origin: 3.1, 3.0, 4.0, 2.0. */
fun cvssVersionRank(version: String): Int = when (version) {
    "3.1" -> 4
    "3.0" -> 3
    "4.0" -> 2
    "2.0" -> 1
    else -> 0
}

data class KevEntry(
    val cveId: String,
    val dateAdded: String,
    val ransomware: Boolean,
)

data class KevCatalog(
    val catalogVersion: String,
    val dateReleased: String,
    val entries: List<KevEntry>,
)

/**
 * Ids newer than the previous Debian sync.
 * [requiresFullReload] is set when there is no cursor, or when more than 5 000 ids changed.
 * [ids] is empty when a full reload is required.
 */
data class ChangeSet(
    val ids: List<String>,
    val newestTimestamp: Instant?,
    val requiresFullReload: Boolean,
)

/** A feed exceeded a size or entry cap. Zip and download limits use this so a bomb cannot expand. */
class FeedLimitException(message: String) : java.io.IOException(message)

/** Outcome of one feed source. A failure here does not by itself fail the other sources. */
data class SourceSync(
    val source: String,
    val success: Boolean,
    val recordCount: Int,
    val bytes: Long,
    val error: String? = null,
)

data class SyncReport(
    val sources: List<SourceSync>,
) {
    fun source(name: String): SourceSync? = sources.find { it.source == name }
}

data class ImportStats(
    val entriesSeen: Int,
    val records: Int,
    val bytes: Long,
)
