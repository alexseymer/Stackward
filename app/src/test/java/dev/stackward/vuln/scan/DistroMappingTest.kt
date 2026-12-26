package dev.stackward.vuln.scan

import dev.stackward.vuln.VersionScheme
import dev.stackward.vuln.inventory.OsInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DistroMappingTest {

    @Test
    fun debianVersionIds_mapToOsvEcosystems() {
        for (n in 10..14) {
            val mapping = DistroMapping.ecosystemFor(os("debian", n.toString(), ""))
            assertEquals(
                DistroMapping.Mapping.Supported("Debian:$n", VersionScheme.DPKG),
                mapping,
            )
        }
    }

    @Test
    fun debianCodenameFallback_whenVersionIdBlank() {
        val mapping = DistroMapping.ecosystemFor(os("debian", "", "bookworm"))
        assertEquals(
            DistroMapping.Mapping.Supported("Debian:12", VersionScheme.DPKG),
            mapping,
        )
        assertEquals(
            DistroMapping.Mapping.Supported("Debian:10", VersionScheme.DPKG),
            DistroMapping.ecosystemFor(os("debian", "", "buster")),
        )
        assertEquals(
            DistroMapping.Mapping.Supported("Debian:14", VersionScheme.DPKG),
            DistroMapping.ecosystemFor(os("debian", "", "forky")),
        )
    }

    @Test
    fun debianSidAndUnknown_areUnsupported() {
        val sid = DistroMapping.ecosystemFor(os("debian", "", "sid")) as DistroMapping.Mapping.Unsupported
        assertEquals("Debian unstable/unknown release is not covered", sid.reason)
        val unknown = DistroMapping.ecosystemFor(os("debian", "9", "stretch")) as DistroMapping.Mapping.Unsupported
        assertEquals("Debian unstable/unknown release is not covered", unknown.reason)
    }

    @Test
    fun proxmoxReportsDebian_andIsHandledLikeDebian() {
        val mapping = DistroMapping.ecosystemFor(os("debian", "12", "bookworm"))
        assertEquals(
            DistroMapping.Mapping.Supported("Debian:12", VersionScheme.DPKG),
            mapping,
        )
    }

    @Test
    fun ubuntu_isPlanned() {
        val mapping = DistroMapping.ecosystemFor(os("ubuntu", "24.04", "noble", "debian"))
            as DistroMapping.Mapping.Unsupported
        assertEquals("Ubuntu support is planned", mapping.reason)
    }

    @Test
    fun raspbian_isDebianDerivative() {
        val mapping = DistroMapping.ecosystemFor(os("raspbian", "12", "bookworm", "debian"))
            as DistroMapping.Mapping.Unsupported
        assertEquals("Derivative of Debian, not covered", mapping.reason)
    }

    @Test
    fun archAndOthers_areNotCovered() {
        val arch = DistroMapping.ecosystemFor(os("arch", "", "")) as DistroMapping.Mapping.Unsupported
        assertEquals("arch is not covered", arch.reason)
        val fedora = DistroMapping.ecosystemFor(os("fedora", "41", "")) as DistroMapping.Mapping.Unsupported
        assertEquals("fedora is not covered", fedora.reason)
        val alpine = DistroMapping.ecosystemFor(os("alpine", "3.20", "")) as DistroMapping.Mapping.Unsupported
        assertEquals("alpine is not covered", alpine.reason)
    }

    @Test
    fun idLikeDebian_withoutDebianId_isDerivative() {
        val mapping = DistroMapping.ecosystemFor(os("devuan", "5", "daedalus", "debian"))
        assertTrue(mapping is DistroMapping.Mapping.Unsupported)
        assertEquals(
            "Derivative of Debian, not covered",
            (mapping as DistroMapping.Mapping.Unsupported).reason,
        )
    }

    private fun os(id: String, versionId: String, codename: String, idLike: String = "") =
        OsInfo(id, versionId, codename, idLike)
}
