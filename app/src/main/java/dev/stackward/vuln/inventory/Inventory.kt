package dev.stackward.vuln.inventory

import dev.stackward.vuln.VersionScheme

/**
 * One host's package inventory, as printed by `~/.stackward/inventory.sh` (PRD.md §5.5).
 * [versionScheme] is derived from [packageManager]; managers the scanner does not cover yield null.
 */
data class Inventory(
    val version: Int,
    val timestamp: String,
    val hostname: String,
    val os: OsInfo,
    val kernel: KernelInfo,
    val packageManager: PackageManager,
    val packages: List<InstalledPackage>,
    val coverage: Map<String, String>,
) {
    val versionScheme: VersionScheme?
        get() = when (packageManager) {
            PackageManager.DPKG -> VersionScheme.DPKG
            PackageManager.RPM -> VersionScheme.RPM
            PackageManager.APK -> VersionScheme.APK
            PackageManager.NONE, PackageManager.UNKNOWN -> null
        }
}

data class OsInfo(
    val id: String,
    val versionId: String,
    val codename: String,
    val idLike: String,
)

data class KernelInfo(
    val release: String,
    val packageVersion: String,
)

enum class PackageManager {
    DPKG,
    RPM,
    APK,
    NONE,
    UNKNOWN,
    ;

    internal fun toWire(): String = when (this) {
        DPKG -> "dpkg"
        RPM -> "rpm"
        APK -> "apk"
        NONE -> "none"
        UNKNOWN -> "unknown"
    }

    companion object {
        internal fun fromWire(raw: String): PackageManager = when (raw.lowercase()) {
            "dpkg" -> DPKG
            "rpm" -> RPM
            "apk" -> APK
            "none" -> NONE
            else -> UNKNOWN
        }
    }
}

data class InstalledPackage(
    val name: String,
    val version: String,
    val source: String,
    val sourceVersion: String,
    val arch: String,
)
