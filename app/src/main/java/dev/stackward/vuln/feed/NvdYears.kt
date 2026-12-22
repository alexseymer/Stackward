package dev.stackward.vuln.feed

/** CVE-ID years used to choose NVD yearly files. Malformed ids are ignored. */
object NvdYears {

    private val cveYear = Regex("^CVE-(\\d{4})-\\d+$")

    fun forCves(cveIds: Collection<String>): Set<Int> {
        val years = LinkedHashSet<Int>()
        for (id in cveIds) {
            val match = cveYear.matchEntire(id) ?: continue
            years.add(match.groupValues[1].toInt())
        }
        return years
    }
}
