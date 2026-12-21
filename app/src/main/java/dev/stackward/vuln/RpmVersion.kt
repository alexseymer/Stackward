package dev.stackward.vuln

/**
 * RPM EVR comparison: `[epoch:]version[-release]`.
 *
 * Segment ordering is rpmvercmp from rpmio/rpmvercmp.c, including `~` (before
 * everything) and `^` (after end of string, before any other remaining segment).
 * Missing epoch is 0. If either side has no release, only epoch and version
 * are compared. Invalid input never throws; it falls back to [String.compareTo].
 */
object RpmVersion {

    fun compare(a: String, b: String): Int {
        return try {
            val pa = parseEvr(a) ?: return a.compareTo(b).sign()
            val pb = parseEvr(b) ?: return a.compareTo(b).sign()
            val epochCmp = rpmvercmp(pa.epoch, pb.epoch)
            if (epochCmp != 0) return epochCmp
            val versionCmp = rpmvercmp(pa.version, pb.version)
            if (versionCmp != 0) return versionCmp
            if (pa.release != null && pb.release != null) {
                return rpmvercmp(pa.release, pb.release)
            }
            0
        } catch (_: Exception) {
            a.compareTo(b).sign()
        }
    }

    private data class Evr(val epoch: String, val version: String, val release: String?)

    private fun parseEvr(raw: String): Evr? {
        if (raw.isEmpty()) return null
        val colon = raw.indexOf(':')
        val epoch: String
        val rest: String
        if (colon >= 0) {
            epoch = raw.substring(0, colon)
            if (epoch.isEmpty() || epoch.any { it !in '0'..'9' }) return null
            rest = raw.substring(colon + 1)
        } else {
            epoch = "0"
            rest = raw
        }
        if (rest.isEmpty()) return null

        // rpm parseEVR splits version/release at the last '-'.
        val hyphen = rest.lastIndexOf('-')
        return if (hyphen >= 0) {
            val version = rest.substring(0, hyphen)
            val release = rest.substring(hyphen + 1)
            if (version.isEmpty() || release.isEmpty()) null
            else Evr(epoch, version, release)
        } else {
            Evr(epoch, rest, null)
        }
    }

    private fun isAsciiAlnum(c: Char): Boolean =
        c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z'

    private fun isAsciiDigit(c: Char): Boolean = c in '0'..'9'

    private fun isAsciiAlpha(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

    /**
     * rpmvercmp: skip non-alnum except `~` and `^`; numeric segments beat alpha
     * segments; leading zeros on numbers are ignored; long digit runs compared
     * by length then lexicographic order.
     */
    internal fun rpmvercmp(a: String, b: String): Int {
        if (a == b) return 0
        var i = 0
        var j = 0
        while (i < a.length || j < b.length) {
            while (i < a.length && !isAsciiAlnum(a[i]) && a[i] != '~' && a[i] != '^') i++
            while (j < b.length && !isAsciiAlnum(b[j]) && b[j] != '~' && b[j] != '^') j++

            val ca = if (i < a.length) a[i] else null
            val cb = if (j < b.length) b[j] else null

            if (ca == '~' || cb == '~') {
                if (ca != '~') return 1
                if (cb != '~') return -1
                i++
                j++
                continue
            }

            if (ca == '^' || cb == '^') {
                if (ca == null) return -1
                if (cb == null) return 1
                if (ca != '^') return 1
                if (cb != '^') return -1
                i++
                j++
                continue
            }

            if (ca == null || cb == null) break

            val aStart = i
            val bStart = j
            val isnum: Boolean
            if (isAsciiDigit(ca)) {
                while (i < a.length && isAsciiDigit(a[i])) i++
                while (j < b.length && isAsciiDigit(b[j])) j++
                isnum = true
            } else {
                while (i < a.length && isAsciiAlpha(a[i])) i++
                while (j < b.length && isAsciiAlpha(b[j])) j++
                isnum = false
            }

            if (aStart == i) return -1
            if (bStart == j) return if (isnum) 1 else -1

            var aSegStart = aStart
            var bSegStart = bStart
            if (isnum) {
                while (aSegStart < i && a[aSegStart] == '0') aSegStart++
                while (bSegStart < j && b[bSegStart] == '0') bSegStart++
                val aLen = i - aSegStart
                val bLen = j - bSegStart
                if (aLen != bLen) return (aLen - bLen).sign()
            }

            val aSeg = a.substring(aSegStart, i)
            val bSeg = b.substring(bSegStart, j)
            val rc = aSeg.compareTo(bSeg)
            if (rc != 0) return rc.sign()
        }

        val aLeft = i < a.length
        val bLeft = j < b.length
        if (!aLeft && !bLeft) return 0
        return if (!aLeft) -1 else 1
    }
}
