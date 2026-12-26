package dev.stackward.vuln.feed

import java.io.BufferedInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Streams an OSV `all.zip`. Only `DEBIAN-CVE-*.json` members are parsed.
 * Caps are on bytes actually read, not on the size claimed in the zip header.
 */
class OsvZipImporter(
    private val maxEntryBytes: Long = MAX_ENTRY_UNCOMPRESSED,
    private val maxTotalBytes: Long = MAX_TOTAL_UNCOMPRESSED,
    private val maxEntries: Int = MAX_ENTRIES,
    private val batchSize: Int = DEFAULT_BATCH,
) {

    fun import(
        input: InputStream,
        wantedEcosystems: Set<String>,
        sink: (List<AffectedRecord>) -> Unit,
    ): ImportStats {
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entries = 0
            var total = 0L
            var records = 0
            val batch = ArrayList<AffectedRecord>(batchSize.coerceAtLeast(1))
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                if (entries > maxEntries) {
                    throw FeedLimitException("zip entry count exceeded $maxEntries")
                }
                if (!entry.isDirectory) {
                    val parseThis = wantedEcosystems.isNotEmpty() && isDebianCveJson(entry.name)
                    if (parseThis) {
                        val body = readLimited(zip, maxEntryBytes, total, maxTotalBytes)
                        total += body.size
                        val parsed = OsvDebianParser.parse(
                            body.toString(Charsets.UTF_8),
                            wantedEcosystems,
                        )
                        records += parsed.size
                        for (record in parsed) {
                            batch.add(record)
                            if (batch.size >= batchSize) {
                                sink(ArrayList(batch))
                                batch.clear()
                            }
                        }
                    } else {
                        total += drainLimited(zip, maxEntryBytes, total, maxTotalBytes)
                    }
                }
                zip.closeEntry()
            }
            if (batch.isNotEmpty()) sink(ArrayList(batch))
            return ImportStats(entriesSeen = entries, records = records, bytes = total)
        }
    }

    private fun isDebianCveJson(entryName: String): Boolean {
        val slash = maxOf(entryName.lastIndexOf('/'), entryName.lastIndexOf('\\'))
        val base = if (slash >= 0) entryName.substring(slash + 1) else entryName
        return base.startsWith(DEBIAN_CVE_PREFIX) && base.endsWith(".json")
    }

    companion object {
        const val MAX_ENTRY_UNCOMPRESSED = 1_000_000L
        const val MAX_TOTAL_UNCOMPRESSED = 1_500_000_000L
        const val MAX_ENTRIES = 500_000
        const val DEFAULT_BATCH = 200
        private const val DEBIAN_CVE_PREFIX = "DEBIAN-CVE-"
    }
}
