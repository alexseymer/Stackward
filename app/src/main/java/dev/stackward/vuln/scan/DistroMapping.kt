package dev.stackward.vuln.scan

import dev.stackward.vuln.VersionScheme
import dev.stackward.vuln.inventory.OsInfo
import java.util.Locale

/**
 * Maps a host's os-release identity to a vulnerability-feed ecosystem (PRD.md §5.5).
 * Debian 10–14 (and Proxmox VE, which reports `id=debian`) are covered; every other
 * distro is reported as unsupported rather than scanned against the wrong feed.
 */
object DistroMapping {

    sealed class Mapping {
        data class Supported(val ecosystem: String, val scheme: VersionScheme) : Mapping()
        data class Unsupported(val reason: String) : Mapping()
    }

    fun ecosystemFor(os: OsInfo): Mapping {
        val id = os.id.trim().lowercase(Locale.US)
        if (id == "debian") {
            return debianMapping(os)
        }
        if (id == "ubuntu") {
            return Mapping.Unsupported("Ubuntu support is planned")
        }
        if (os.idLike.lowercase(Locale.US).contains("debian")) {
            return Mapping.Unsupported("Derivative of Debian, not covered")
        }
        val label = os.id.trim().ifEmpty { "unknown" }
        return Mapping.Unsupported("$label is not covered")
    }

    private fun debianMapping(os: OsInfo): Mapping {
        val versionId = os.versionId.trim()
        if (versionId.isNotEmpty()) {
            return if (versionId in DEBIAN_RELEASES) {
                Mapping.Supported("Debian:$versionId", VersionScheme.DPKG)
            } else {
                Mapping.Unsupported(DEBIAN_UNCOVERED)
            }
        }
        val fromCodename = CODENAME_RELEASE[os.codename.trim().lowercase(Locale.US)]
        return if (fromCodename != null) {
            Mapping.Supported("Debian:$fromCodename", VersionScheme.DPKG)
        } else {
            Mapping.Unsupported(DEBIAN_UNCOVERED)
        }
    }

    private const val DEBIAN_UNCOVERED = "Debian unstable/unknown release is not covered"

    private val DEBIAN_RELEASES = setOf("10", "11", "12", "13", "14")

    private val CODENAME_RELEASE = mapOf(
        "buster" to 10,
        "bullseye" to 11,
        "bookworm" to 12,
        "trixie" to 13,
        "forky" to 14,
    )
}
