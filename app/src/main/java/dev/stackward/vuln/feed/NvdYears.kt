package dev.stackward.vuln.feed

/**
 * CVE-ID years used to choose NVD yearly files. Malformed ids are ignored.
 * NVD has no files before 2002: its 2002 file also holds the CVE-1999 to CVE-2001 ids.
 */
object NvdYears {

    const val FIRST_FILE_YEAR = 2002
    const val LAST_FILE_YEAR = 2100

    private val cveYear = Regex("^CVE-(\\d{4})-\\d+$")

    fun forCves(cveIds: Collection<String>): Set<Int> {
        val years = LinkedHashSet<Int>()
        for (id in cveIds) {
            val match = cveYear.matchEntire(id) ?: continue
            years.add(match.groupValues[1].toInt().coerceAtLeast(FIRST_FILE_YEAR))
        }
        return years
    }
}
