package dev.stackward.vuln.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OsvDebianParserTest {

    private val allDebian = setOf("Debian:11", "Debian:12", "Debian:13", "Debian:14")

    @Test
    fun unfixedRelease_keepsEveryWantedEcosystem() {
        val records = OsvDebianParser.parse(vulnText("DEBIAN-CVE-2026-144450.json"), allDebian)

        assertEquals(3, records.size)
        assertTrue(records.all { it.cveId == "CVE-2026-144450" })
        assertTrue(records.all { it.packageName == "galpy" })
        assertTrue(records.all { it.sourceId == "DEBIAN-CVE-2026-144450" })
        assertTrue(records.all { it.introduced == "0" })
        assertTrue(records.all { it.fixed == null })
        assertTrue(records.all { it.urgency == "not yet assigned" })
        assertTrue(records.all { it.modified == "2026-12-21T18:00:08.311873780Z" })
        assertEquals(setOf("Debian:12", "Debian:13", "Debian:14"), records.map { it.ecosystem }.toSet())
    }

    @Test
    fun wantedEcosystem_filtersReleases() {
        val records = OsvDebianParser.parse(
            vulnText("DEBIAN-CVE-2026-144450.json"),
            setOf("Debian:12"),
        )

        assertEquals(1, records.size)
        assertEquals("Debian:12", records.single().ecosystem)
        assertEquals("galpy", records.single().packageName)
    }

    @Test
    fun fixedAndUnfixedReleases() {
        val records = OsvDebianParser.parse(vulnText("DEBIAN-CVE-2026-95114.json"), allDebian)
            .associateBy { it.ecosystem }

        assertEquals(setOf("Debian:12", "Debian:13", "Debian:14"), records.keys)
        assertEquals("libwebsockets", records.getValue("Debian:12").packageName)
        assertEquals("CVE-2026-95114", records.getValue("Debian:12").cveId)
        assertEquals("0", records.getValue("Debian:12").introduced)
        assertEquals("4.1.6-3+deb12u1", records.getValue("Debian:12").fixed)
        assertNull(records.getValue("Debian:13").fixed)
        assertNull(records.getValue("Debian:14").fixed)
        assertEquals("not yet assigned", records.getValue("Debian:13").urgency)
        assertEquals("DEBIAN-CVE-2026-95114", records.getValue("Debian:12").sourceId)
    }

    @Test
    fun dsaEntry_isSkipped() {
        val records = OsvDebianParser.parse(vulnText("DSA-6727-1.json"), allDebian)
        assertTrue(records.isEmpty())
    }

    @Test
    fun aliasesAreIgnored_andFixedZeroOrNonEcosystemRangesAreSkipped() {
        val json = """
            {
              "id": "DEBIAN-CVE-2020-1",
              "modified": "2020-01-02T00:00:00Z",
              "aliases": ["CVE-1999-9999"],
              "upstream": ["DEBIAN-CVE-2020-1", "CVE-2020-1"],
              "affected": [
                {
                  "package": {"name": "bash", "ecosystem": "Debian:12"},
                  "ranges": [
                    {"type": "GIT", "events": [{"introduced": "abc"}]},
                    {"type": "ECOSYSTEM", "events": [{"introduced": "0"}, {"fixed": "0"}]}
                  ],
                  "ecosystem_specific": {"urgency": "high"}
                },
                {
                  "package": {"name": "coreutils", "ecosystem": "Debian:12"},
                  "ranges": [
                    {"type": "ECOSYSTEM", "events": [{"introduced": "1.0"}, {"fixed": "2.0"}]}
                  ],
                  "ecosystem_specific": {"urgency": "medium"}
                },
                {
                  "package": {"name": "apt", "ecosystem": "Debian:11"},
                  "ranges": [
                    {"type": "ECOSYSTEM", "events": [{"introduced": "0"}]}
                  ]
                }
              ]
            }
        """.trimIndent()

        val bookworm = OsvDebianParser.parse(json, setOf("Debian:12"))
        assertEquals(1, bookworm.size)
        assertEquals("coreutils", bookworm.single().packageName)
        assertEquals("CVE-2020-1", bookworm.single().cveId)
        assertEquals("1.0", bookworm.single().introduced)
        assertEquals("2.0", bookworm.single().fixed)
        assertEquals("medium", bookworm.single().urgency)

        val bullseye = OsvDebianParser.parse(json, setOf("Debian:11"))
        assertEquals("apt", bullseye.single().packageName)
        assertNull(bullseye.single().fixed)
        assertNull(bullseye.single().urgency)
    }

    @Test
    fun emptyWantedSet_returnsNothing() {
        val records = OsvDebianParser.parse(vulnText("DEBIAN-CVE-2026-144450.json"), emptySet())
        assertTrue(records.isEmpty())
    }

    @Test
    fun withdrawnEntry_isSkipped() {
        val json = """{"id":"DEBIAN-CVE-2020-1","withdrawn":"2026-01-01T00:00:00Z","upstream":["CVE-2020-1"],
            "affected":[{"package":{"ecosystem":"Debian:12","name":"x"},
            "ranges":[{"type":"ECOSYSTEM","events":[{"introduced":"0"}]}]}]}"""
        assertEquals(emptyList<AffectedRecord>(), OsvDebianParser.parse(json, setOf("Debian:12")))
        assertEquals(1, OsvDebianParser.parse(json.replace("withdrawn", "other"), setOf("Debian:12")).size)
    }
}
