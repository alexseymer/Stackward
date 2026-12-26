package dev.stackward.vuln

/**
 * Debian/dpkg version comparison: `[epoch:]upstream[-revision]`.
 *
 * Follows lib/dpkg/version.c (`verrevcmp`) and parseversion splitting:
 * missing epoch is 0, revision is split at the last `-`, missing revision is "".
 * Invalid input never throws; it falls back to [String.compareTo].
 */
object DpkgVersion {

    fun compare(a: String, b: String): Int {
        return try {
            val pa = parse(a) ?: return a.compareTo(b).sign()
            val pb = parse(b) ?: return a.compareTo(b).sign()
            val epochCmp = compareDigitStrings(pa.epoch, pb.epoch)
            if (epochCmp != 0) return epochCmp
            val upstreamCmp = verrevcmp(pa.upstream, pb.upstream)
            if (upstreamCmp != 0) return upstreamCmp
            verrevcmp(pa.revision, pb.revision)
        } catch (_: Exception) {
            a.compareTo(b).sign()
        }
    }

    private data class Parsed(val epoch: String, val upstream: String, val revision: String)

    private fun parse(raw: String): Parsed? {
        val trimmed = raw.trim { it == ' ' || it == '\t' }
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it == ' ' || it == '\t' }) return null

        val colon = trimmed.indexOf(':')
        val epoch: String
        val rest: String
        if (colon >= 0) {
            epoch = trimmed.substring(0, colon)
            if (epoch.isEmpty() || epoch.any { it !in '0'..'9' }) return null
            rest = trimmed.substring(colon + 1)
            if (rest.isEmpty()) return null
        } else {
            epoch = "0"
            rest = trimmed
        }

        val hyphen = rest.lastIndexOf('-')
        val upstream: String
        val revision: String
        if (hyphen >= 0) {
            upstream = rest.substring(0, hyphen)
            revision = rest.substring(hyphen + 1)
            if (revision.isEmpty()) return null
        } else {
            upstream = rest
            revision = ""
        }
        if (upstream.isEmpty()) return null
        if (upstream[0] !in '0'..'9') return null
        if (upstream.any { !isUpstreamChar(it) }) return null
        if (revision.any { !isRevisionChar(it) }) return null
        return Parsed(epoch, upstream, revision)
    }

    private fun isUpstreamChar(c: Char): Boolean =
        c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z' || c == '.' || c == '-' ||
            c == '+' || c == '~' || c == ':'

    private fun isRevisionChar(c: Char): Boolean =
        c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z' || c == '.' || c == '+' || c == '~'

    /**
     * lib/dpkg/version.c order(): digits sort as 0 (handled separately), '~' before
     * everything including end of string, letters before other non-letters.
     */
    private fun order(c: Char?): Int {
        if (c == null) return 0
        if (c in '0'..'9') return 0
        if (c in 'a'..'z' || c in 'A'..'Z') return c.code
        if (c == '~') return -1
        return c.code + 256
    }

    private fun verrevcmp(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length || j < b.length) {
            while ((i < a.length && a[i] !in '0'..'9') || (j < b.length && b[j] !in '0'..'9')) {
                val ac = order(if (i < a.length) a[i] else null)
                val bc = order(if (j < b.length) b[j] else null)
                if (ac != bc) return (ac - bc).sign()
                if (i < a.length) i++
                if (j < b.length) j++
            }
            while (i < a.length && a[i] == '0') i++
            while (j < b.length && b[j] == '0') j++
            var firstDiff = 0
            while (i < a.length && a[i] in '0'..'9' && j < b.length && b[j] in '0'..'9') {
                if (firstDiff == 0) firstDiff = a[i].code - b[j].code
                i++
                j++
            }
            if (i < a.length && a[i] in '0'..'9') return 1
            if (j < b.length && b[j] in '0'..'9') return -1
            if (firstDiff != 0) return firstDiff.sign()
        }
        return 0
    }

    /** Compare non-negative digit strings without converting to a bounded integer. */
    private fun compareDigitStrings(a: String, b: String): Int {
        val as_ = a.trimStart('0').ifEmpty { "0" }
        val bs = b.trimStart('0').ifEmpty { "0" }
        if (as_.length != bs.length) return (as_.length - bs.length).sign()
        return as_.compareTo(bs).sign()
    }
}

internal fun Int.sign(): Int = when {
    this < 0 -> -1
    this > 0 -> 1
    else -> 0
}
