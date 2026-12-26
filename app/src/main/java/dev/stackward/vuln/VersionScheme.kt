package dev.stackward.vuln

/** Distro version ordering used by the offline CVE scanner (PRD.md §5.5). */
enum class VersionScheme {
    DPKG,
    RPM,
    APK,
    ;

    fun compare(a: String, b: String): Int = when (this) {
        DPKG -> DpkgVersion.compare(a, b)
        RPM -> RpmVersion.compare(a, b)
        APK -> ApkVersion.compare(a, b)
    }
}
