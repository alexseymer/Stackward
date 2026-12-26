package dev.stackward.vuln.feed

import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Reads OSV `modified_id.csv`, which is sorted newest first: `timestamp,ID`.
 * Stops at the first timestamp that is not strictly after [lastSync].
 */
object ModifiedIndex {

    const val FULL_RELOAD_LIMIT = 5_000

    fun changedSince(csvLines: Sequence<String>, lastSync: Instant?): ChangeSet {
        var newest: Instant? = null
        if (lastSync == null) {
            for (line in csvLines) {
                val parsed = parseLine(line) ?: continue
                newest = parsed.timestamp
                break
            }
            return ChangeSet(ids = emptyList(), newestTimestamp = newest, requiresFullReload = true)
        }
        val ids = ArrayList<String>()
        for (line in csvLines) {
            val parsed = parseLine(line) ?: continue
            if (newest == null) newest = parsed.timestamp
            if (!parsed.timestamp.isAfter(lastSync)) break
            if (!parsed.id.startsWith(DEBIAN_CVE_PREFIX)) continue
            ids.add(parsed.id)
            if (ids.size > FULL_RELOAD_LIMIT) {
                return ChangeSet(ids = emptyList(), newestTimestamp = newest, requiresFullReload = true)
            }
        }
        return ChangeSet(ids = ids, newestTimestamp = newest, requiresFullReload = false)
    }

    private fun parseLine(line: String): Row? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        val comma = trimmed.indexOf(',')
        if (comma <= 0 || comma == trimmed.lastIndex) return null
        val timestamp = try {
            Instant.parse(trimmed.substring(0, comma).trim())
        } catch (_: DateTimeParseException) {
            return null
        }
        val id = trimmed.substring(comma + 1).trim()
        if (id.isEmpty()) return null
        return Row(timestamp, id)
    }

    private data class Row(val timestamp: Instant, val id: String)

    private const val DEBIAN_CVE_PREFIX = "DEBIAN-CVE-"
}
