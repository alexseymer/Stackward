package dev.stackward.vuln.feed

import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.util.zip.GZIPInputStream

/**
 * Downloads Debian OSV, CISA KEV and NVD score feeds into a [FeedStore].
 * Each source captures its own errors; one failure does not stop the others.
 * The Debian cursor is the newest timestamp in `modified_id.csv`, not the wall clock,
 * so a clock that runs ahead of the feed cannot skip a later update.
 */
class FeedSync(
    private val fetcher: Fetcher,
    private val store: FeedStore,
    private val clock: Clock = Clock.systemUTC(),
    private val nvdMaxUncompressedBytes: Long = NVD_MAX_UNCOMPRESSED_BYTES,
) {

    fun sync(wantedEcosystems: Set<String>, cveIds: Set<String>): SyncReport {
        return SyncReport(
            listOf(
                runDebian(wantedEcosystems),
                runKev(),
                runNvd(cveIds),
            ),
        )
    }

    fun syncDebian(wantedEcosystems: Set<String>): SyncReport =
        SyncReport(listOf(runDebian(wantedEcosystems)))

    fun syncKev(): SyncReport = SyncReport(listOf(runKev()))

    fun syncNvdScores(cveIds: Set<String>): SyncReport = SyncReport(listOf(runNvd(cveIds)))

    /** When Debian data was last synced successfully, in epoch milliseconds; survives app restarts. */
    fun lastSyncedAt(): Long? = store.getMeta(META_DEBIAN_SYNCED_AT)?.let { parseInstant(it) }?.toEpochMilli()

    private fun runDebian(wantedEcosystems: Set<String>): SourceSync {
        var bytes = 0L
        var records = 0
        // No supported host: nothing to match against, so do not download anything.
        if (wantedEcosystems.isEmpty()) {
            return SourceSync(SOURCE_DEBIAN, success = true, recordCount = 0, bytes = 0L)
        }
        return try {
            // Rows are only kept for the releases wanted at import time. A release that was not
            // part of the last full import, or an import that broke off, needs a full reload;
            // an incremental update would leave gaps that look like "no CVEs".
            val held = heldEcosystems(store)
            val needsReload = !held.containsAll(wantedEcosystems) ||
                store.getMeta(META_DEBIAN_COMPLETE) != "true"
            val index = downloadText(FeedEndpoints.DEBIAN_MODIFIED_CSV, INDEX_MAX_BYTES)
            bytes += index.bytes
            val lastSync = if (needsReload) null else store.getMeta(META_DEBIAN_LAST_SYNC)?.let { parseInstant(it) }
            val change = ModifiedIndex.changedSince(index.text.lineSequence(), lastSync)
            if (change.requiresFullReload) {
                val imported = importZip(wantedEcosystems)
                bytes += imported.bytes
                records += imported.records
            } else {
                for (id in change.ids) {
                    if (!FeedEndpoints.isSafeDebianId(id)) continue
                    val body = downloadBytes(FeedEndpoints.debianEntry(id), ENTRY_MAX_BYTES)
                    bytes += body.bytes
                    val parsed = OsvDebianParser.parse(body.bytesBody.toString(Charsets.UTF_8), held)
                    store.deleteAffectedBySource(listOf(id))
                    if (parsed.isNotEmpty()) {
                        store.upsertAffected(parsed)
                        records += parsed.size
                    }
                }
            }
            advanceDebianCursor(change.newestTimestamp)
            store.setMeta(META_DEBIAN_SYNCED_AT, clock.instant().toString())
            SourceSync(SOURCE_DEBIAN, success = true, recordCount = records, bytes = bytes)
        } catch (error: Exception) {
            SourceSync(SOURCE_DEBIAN, success = false, recordCount = records, bytes = bytes, error = errorText(error))
        }
    }

    private fun importZip(wantedEcosystems: Set<String>): ImportStats {
        var stats = ImportStats(0, 0, 0L)
        openCounted(FeedEndpoints.DEBIAN_ALL_ZIP, ZIP_MAX_BYTES).use { opened ->
            // Mark the Debian data incomplete until the whole archive is in, so a scan
            // never treats a half-imported feed as complete.
            store.setMeta(META_DEBIAN_COMPLETE, "false")
            store.deleteAffectedBySourcePrefix(DEBIAN_SOURCE_PREFIX)
            stats = OsvZipImporter().import(opened.stream, wantedEcosystems) { batch ->
                store.upsertAffected(batch)
            }
            store.setMeta(META_DEBIAN_ECOSYSTEMS, wantedEcosystems.sorted().joinToString(","))
            store.setMeta(META_DEBIAN_COMPLETE, "true")
            stats = stats.copy(bytes = opened.counter[0])
        }
        return stats
    }

    private fun runKev(): SourceSync {
        var bytes = 0L
        return try {
            openCounted(FeedEndpoints.KEV, KEV_MAX_BYTES).use { opened ->
                val catalog = KevParser.parse(NonClosingInputStream(opened.stream))
                bytes = opened.counter[0]
                store.replaceKev(catalog)
                store.setMeta(META_KEV_VERSION, catalog.catalogVersion)
                store.setMeta(META_KEV_RELEASED, catalog.dateReleased)
                SourceSync(SOURCE_KEV, success = true, recordCount = catalog.entries.size, bytes = bytes)
            }
        } catch (error: Exception) {
            SourceSync(SOURCE_KEV, success = false, recordCount = 0, bytes = bytes, error = errorText(error))
        }
    }

    private fun runNvd(cveIds: Set<String>): SourceSync {
        var bytes = 0L
        var records = 0
        return try {
            // The modified feed only covers the last 8 days. If the previous sync is older
            // than MODIFIED_WINDOW, changes were missed: re-fetch the year files.
            val lastModified = store.getMeta(META_NVD_MODIFIED)?.let { parseInstant(it) }
            val missedWindow = lastModified == null ||
                lastModified.isBefore(clock.instant().minus(MODIFIED_WINDOW))
            if (missedWindow) {
                // Also covers held years that no current match needs; they reload when needed again.
                for (year in NvdYears.FIRST_FILE_YEAR..NvdYears.LAST_FILE_YEAR) {
                    val key = "$META_NVD_YEAR_PREFIX$year"
                    if (store.getMeta(key) != null) store.setMeta(key, YEAR_STALE)
                }
            }
            val years = NvdYears.forCves(cveIds).sorted()
            for (year in years) {
                val key = "$META_NVD_YEAR_PREFIX$year"
                if (store.getMeta(key).let { it != null && it != YEAR_STALE }) continue
                // Keep every score of the year, not just today's matches: a CVE matched later
                // in an already-fetched year must still find its score.
                records += importNvdGzip(FeedEndpoints.nvdYear(year), null) { bytes += it }
                store.setMeta(key, clock.instant().toString())
            }
            records += importNvdGzip(FeedEndpoints.NVD_MODIFIED, null) { bytes += it }
            store.setMeta(META_NVD_MODIFIED, clock.instant().toString())
            SourceSync(SOURCE_NVD, success = true, recordCount = records, bytes = bytes)
        } catch (error: Exception) {
            SourceSync(SOURCE_NVD, success = false, recordCount = records, bytes = bytes, error = errorText(error))
        }
    }

    private fun importNvdGzip(url: String, cveIds: Set<String>?, addBytes: (Long) -> Unit): Int {
        var count = 0
        openCounted(url, NVD_MAX_BYTES).use { opened ->
            // The download cap does not bound what the gzip expands to.
            LimitedInputStream(GZIPInputStream(opened.stream), nvdMaxUncompressedBytes).use { gzip ->
                val batch = ArrayList<ScoreRecord>(SCORE_BATCH)
                NvdScoreParser.parse(NonClosingInputStream(gzip), { record ->
                    batch.add(record)
                    if (batch.size >= SCORE_BATCH) {
                        store.upsertScores(ArrayList(batch))
                        count += batch.size
                        batch.clear()
                    }
                }, cveIds)
                if (batch.isNotEmpty()) {
                    store.upsertScores(ArrayList(batch))
                    count += batch.size
                }
                val scratch = ByteArray(1024)
                while (gzip.read(scratch) >= 0) {
                    // Drain the trailer so the download byte count includes the whole file.
                }
            }
            addBytes(opened.counter[0])
        }
        return count
    }

    private fun advanceDebianCursor(newest: Instant?) {
        if (newest == null) {
            if (store.getMeta(META_DEBIAN_LAST_SYNC) == null) {
                store.setMeta(META_DEBIAN_LAST_SYNC, clock.instant().toString())
            }
            return
        }
        val current = store.getMeta(META_DEBIAN_LAST_SYNC)?.let { parseInstant(it) }
        if (current == null || newest.isAfter(current)) {
            store.setMeta(META_DEBIAN_LAST_SYNC, newest.toString())
        }
    }

    private fun downloadText(url: String, maxBytes: Long): TextBody {
        openCounted(url, maxBytes).use { opened ->
            val bytes = readStream(opened.stream, maxBytes)
            return TextBody(bytes.toString(Charsets.UTF_8), opened.counter[0])
        }
    }

    private fun downloadBytes(url: String, maxBytes: Long): ByteBody {
        openCounted(url, maxBytes).use { opened ->
            val bytes = readStream(opened.stream, maxBytes)
            return ByteBody(bytes, opened.counter[0])
        }
    }

    private fun openCounted(url: String, maxBytes: Long): CountedStream {
        val counter = LongArray(1)
        val raw = fetcher.open(url, maxBytes)
        return CountedStream(CountingInputStream(raw, counter), counter)
    }

    private fun parseInstant(value: String): Instant? =
        try {
            Instant.parse(value)
        } catch (_: Exception) {
            null
        }

    private class NonClosingInputStream(private val delegate: InputStream) : InputStream() {
        override fun read(): Int = delegate.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = delegate.read(b, off, len)
        override fun available(): Int = delegate.available()
        override fun close() = Unit
    }

    private class CountedStream(val stream: InputStream, val counter: LongArray) : AutoCloseable {
        override fun close() {
            stream.close()
        }
    }

    private data class TextBody(val text: String, val bytes: Long)
    private data class ByteBody(val bytesBody: ByteArray, val bytes: Long)

    companion object {
        const val SOURCE_DEBIAN = "debian"
        const val SOURCE_KEV = "kev"
        const val SOURCE_NVD = "nvd"
        const val META_DEBIAN_LAST_SYNC = "debian.lastSync"
        /** Wall-clock time of the last successful Debian sync; the cursor above is feed time. */
        const val META_DEBIAN_SYNCED_AT = "debian.syncedAt"
        const val META_KEV_VERSION = "kev.catalogVersion"
        const val META_KEV_RELEASED = "kev.dateReleased"
        const val META_NVD_YEAR_PREFIX = "nvd.year."
        const val META_NVD_MODIFIED = "nvd.modified"
        /** "true" once a full Debian import finished; "false" while one is in progress or failed. */
        const val META_DEBIAN_COMPLETE = "debian.complete"
        /** Comma-separated releases the last complete import kept, e.g. "Debian:12,Debian:13". */
        const val META_DEBIAN_ECOSYSTEMS = "debian.ecosystems"

        fun heldEcosystems(store: FeedStore): Set<String> =
            store.getMeta(META_DEBIAN_ECOSYSTEMS).orEmpty().split(',').filter { it.isNotBlank() }.toSet()

        private const val YEAR_STALE = "stale"
        private val MODIFIED_WINDOW: java.time.Duration = java.time.Duration.ofDays(7)
        private const val DEBIAN_SOURCE_PREFIX = "DEBIAN-CVE-"
        private const val INDEX_MAX_BYTES = 64L * 1024L * 1024L
        private const val ZIP_MAX_BYTES = 256L * 1024L * 1024L
        private const val ENTRY_MAX_BYTES = 1_000_000L
        private const val KEV_MAX_BYTES = 32L * 1024L * 1024L
        private const val NVD_MAX_BYTES = 80L * 1024L * 1024L
        private const val NVD_MAX_UNCOMPRESSED_BYTES = 2L * 1024L * 1024L * 1024L
        private const val SCORE_BATCH = 200
    }
}
