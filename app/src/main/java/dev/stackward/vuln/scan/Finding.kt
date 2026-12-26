package dev.stackward.vuln.scan

import dev.stackward.vuln.severity.Severity

/**
 * One applicable CVE on one source package at one installed version (PRD.md §5.5, D12).
 * [advice] is text for a human; nothing in the app executes it.
 */
data class Finding(
    val cveId: String,
    val sourcePackage: String,
    val binaryPackages: List<String>,
    val installedVersion: String,
    val fixedVersion: String?,
    val severity: Severity,
    val kev: Boolean,
    val kevDateAdded: String?,
    val ransomware: Boolean,
    val urgency: String?,
    val advice: String,
    val isKernel: Boolean,
) {
    companion object {
        fun adviceFor(sourcePackage: String, fixedVersion: String?): String =
            if (fixedVersion != null) {
                "Upgrade $sourcePackage to $fixedVersion or later"
            } else {
                "No fixed version in Debian yet"
            }
    }
}
