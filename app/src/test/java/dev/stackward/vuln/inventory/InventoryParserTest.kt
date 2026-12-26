package dev.stackward.vuln.inventory

import dev.stackward.vuln.VersionScheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryParserTest {

    /**
     * Trimmed from a real `bash scripts/inventory.sh` run on 2026-12-21
     * (1118 dpkg packages; first five kept). kernel.package_version was empty.
     */
    private val dpkgDocument = """
        {
          "version": 1,
          "timestamp": "2026-12-21T22:45:51Z",
          "hostname": "host-01.example",
          "os": {"id": "debian", "version_id": "13", "codename": "trixie", "id_like": ""},
          "kernel": {"release": "7.0.14-34-pve", "package_version": ""},
          "package_manager": "dpkg",
          "packages": [
            {"name": "adduser", "version": "3.152", "source": "adduser", "source_version": "3.152", "arch": "all"},
            {"name": "adwaita-icon-theme", "version": "48.1-1", "source": "adwaita-icon-theme", "source_version": "48.1-1", "arch": "all"},
            {"name": "alsa-topology-conf", "version": "1.2.5.1-3", "source": "alsa-topology-conf", "source_version": "1.2.5.1-3", "arch": "all"},
            {"name": "alsa-ucm-conf", "version": "1.2.14-1", "source": "alsa-ucm-conf", "source_version": "1.2.14-1", "arch": "all"},
            {"name": "ant", "version": "1.10.15-1", "source": "ant", "source_version": "1.10.15-1", "arch": "all"}
          ],
          "coverage": {"packages": "ok", "os_release": "ok"}
        }
    """.trimIndent()

    @Test
    fun parse_readsRealisticDpkgDocument() {
        val inventory = InventoryParser.parse(dpkgDocument)

        assertEquals(1, inventory.version)
        assertEquals("2026-12-21T22:45:51Z", inventory.timestamp)
        assertEquals("host-01.example", inventory.hostname)
        assertEquals(OsInfo("debian", "13", "trixie", ""), inventory.os)
        assertEquals(KernelInfo("7.0.14-34-pve", ""), inventory.kernel)
        assertEquals(PackageManager.DPKG, inventory.packageManager)
        assertEquals(VersionScheme.DPKG, inventory.versionScheme)
        assertEquals(5, inventory.packages.size)
        assertEquals(
            InstalledPackage("adduser", "3.152", "adduser", "3.152", "all"),
            inventory.packages[0],
        )
        assertEquals(
            InstalledPackage("ant", "1.10.15-1", "ant", "1.10.15-1", "all"),
            inventory.packages[4],
        )
        assertEquals(mapOf("packages" to "ok", "os_release" to "ok"), inventory.coverage)
    }

    @Test
    fun parse_readsRpmPackageWithEpoch() {
        val json = """
            {
              "version": 1,
              "package_manager": "rpm",
              "packages": [
                {
                  "name": "openssl-libs",
                  "version": "1:3.0.1-1.el9",
                  "source": "openssl",
                  "source_version": "1:3.0.1-1.el9",
                  "arch": "x86_64"
                }
              ]
            }
        """.trimIndent()

        val inventory = InventoryParser.parse(json)

        assertEquals(PackageManager.RPM, inventory.packageManager)
        assertEquals(VersionScheme.RPM, inventory.versionScheme)
        assertEquals("1:3.0.1-1.el9", inventory.packages.single().version)
        assertEquals("openssl", inventory.packages.single().source)
        assertEquals("1:3.0.1-1.el9", inventory.packages.single().sourceVersion)
    }

    @Test
    fun parse_emptyPackageListIsValid() {
        val inventory = InventoryParser.parse("""{"version":1,"package_manager":"apk","packages":[]}""")

        assertTrue(inventory.packages.isEmpty())
        assertEquals(PackageManager.APK, inventory.packageManager)
        assertEquals(VersionScheme.APK, inventory.versionScheme)
    }

    @Test
    fun parse_missingOptionalFieldsBecomeEmpty() {
        val inventory = InventoryParser.parse("""{"packages":[{}]}""")

        assertEquals(0, inventory.version)
        assertEquals("", inventory.timestamp)
        assertEquals("", inventory.hostname)
        assertEquals(OsInfo("", "", "", ""), inventory.os)
        assertEquals(KernelInfo("", ""), inventory.kernel)
        assertEquals(PackageManager.UNKNOWN, inventory.packageManager)
        assertNull(inventory.versionScheme)
        assertTrue(inventory.coverage.isEmpty())
        assertEquals(InstalledPackage("", "", "", "", ""), inventory.packages.single())
    }

    @Test
    fun parse_blankSourceFallsBackToNameAndVersion() {
        val json = """
            {
              "package_manager": "dpkg",
              "packages": [
                {
                  "name": "libssl3",
                  "version": "3.0.15-1~deb12u1",
                  "source": "",
                  "source_version": "   ",
                  "arch": "amd64"
                }
              ]
            }
        """.trimIndent()

        val pkg = InventoryParser.parse(json).packages.single()

        assertEquals("libssl3", pkg.source)
        assertEquals("3.0.15-1~deb12u1", pkg.sourceVersion)
        assertEquals("amd64", pkg.arch)
    }

    @Test
    fun parse_keepsExplicitSource() {
        val json = """
            {"packages":[{"name":"libssl3","version":"3.0.15-1~deb12u1","source":"openssl","source_version":"3.0.15-1~deb12u1","arch":"amd64"}]}
        """.trimIndent()

        val pkg = InventoryParser.parse(json).packages.single()

        assertEquals("openssl", pkg.source)
        assertEquals("3.0.15-1~deb12u1", pkg.sourceVersion)
    }

    @Test
    fun parse_mapsPackageManagerToVersionScheme() {
        assertEquals(VersionScheme.DPKG, parseManager("dpkg").versionScheme)
        assertEquals(VersionScheme.DPKG, parseManager("DPKG").versionScheme)
        assertEquals(VersionScheme.RPM, parseManager("rpm").versionScheme)
        assertEquals(VersionScheme.APK, parseManager("apk").versionScheme)
        assertEquals(PackageManager.NONE, parseManager("none").packageManager)
        assertNull(parseManager("none").versionScheme)
        assertEquals(PackageManager.UNKNOWN, parseManager("pacman").packageManager)
        assertNull(parseManager("pacman").versionScheme)
        assertNull(parseManager("").versionScheme)
    }

    @Test
    fun parse_rejectsMalformedJson() {
        val empty = assertThrowsMessage { InventoryParser.parse("") }
        assertTrue(empty.contains("empty"))

        val broken = assertThrowsMessage { InventoryParser.parse("{") }
        assertTrue(broken.contains("malformed"))

        val notObject = assertThrowsMessage { InventoryParser.parse("[]") }
        assertTrue(notObject.contains("malformed"))

        val text = assertThrowsMessage { InventoryParser.parse("not json") }
        assertTrue(text.contains("malformed"))
    }

    @Test
    fun parse_rejectsMissingOrNonArrayPackages() {
        val missing = assertThrowsMessage { InventoryParser.parse("""{"hostname":"h"}""") }
        assertTrue(missing.contains("packages"))

        val nulled = assertThrowsMessage { InventoryParser.parse("""{"packages":null}""") }
        assertTrue(nulled.contains("packages"))

        val objectField = assertThrowsMessage { InventoryParser.parse("""{"packages":{"name":"x"}}""") }
        assertTrue(objectField.contains("packages"))

        val entry = assertThrowsMessage { InventoryParser.parse("""{"packages":["libssl3"]}""") }
        assertTrue(entry.contains("not an object"))
    }

    @Test
    fun toJson_roundTripsRealisticDocument() {
        val original = InventoryParser.parse(dpkgDocument)
        val encoded = InventoryParser.toJson(original)
        val json = JSONObject(encoded)

        assertEquals(1, json.getInt("version"))
        assertEquals("dpkg", json.getString("package_manager"))
        assertEquals("13", json.getJSONObject("os").getString("version_id"))
        assertEquals("", json.getJSONObject("kernel").getString("package_version"))
        val first = json.getJSONArray("packages").getJSONObject(0)
        assertEquals("adduser", first.getString("name"))
        assertEquals("3.152", first.getString("source_version"))
        assertEquals(original, InventoryParser.parse(encoded))
        assertEquals(VersionScheme.DPKG, InventoryParser.parse(encoded).versionScheme)
    }

    @Test
    fun toJson_roundTripsSourceFallback() {
        val json = """{"package_manager":"rpm","packages":[{"name":"bash","version":"2:5.1-1"}]}"""
        val original = InventoryParser.parse(json)

        assertEquals("bash", original.packages.single().source)
        assertEquals("2:5.1-1", original.packages.single().sourceVersion)
        assertEquals(original, InventoryParser.parse(InventoryParser.toJson(original)))
    }

    private fun parseManager(wire: String): Inventory =
        InventoryParser.parse("""{"package_manager":"$wire","packages":[]}""")

    private fun assertThrowsMessage(block: () -> Unit): String {
        try {
            block()
        } catch (error: InventoryParseException) {
            return error.message ?: ""
        }
        throw AssertionError("expected InventoryParseException")
    }
}
