package dev.stackward.vuln.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FeedSyncTest {

    private val clock = Clock.fixed(Instant.parse("2026-12-21T20:00:00Z"), ZoneOffset.UTC)
    private val wanted = setOf("Debian:12")

    @Test
    fun fullReload_downloadsZip_andReplacesDebianRows() {
        val store = InMemoryFeedStore()
        store.upsertAffected(
            listOf(
                AffectedRecord(
                    cveId = "CVE-1999-1",
                    ecosystem = "Debian:12",
                    packageName = "oldpkg",
                    introduced = "0",
                    fixed = "1",
                    urgency = null,
                    sourceId = "DEBIAN-CVE-1999-1",
                    modified = "1999-01-01T00:00:00Z",
                ),
            ),
        )
        store.upsertScores(
            listOf(ScoreRecord("CVE-1999-1", "3.1", 1.0, "V", ScoreOrigin.NVD_PRIMARY)),
        )
        val fetcher = MapFetcher(
            mapOf(
                FeedEndpoints.DEBIAN_MODIFIED_CSV to indexCsv().toByteArray(),
                FeedEndpoints.DEBIAN_ALL_ZIP to debianZip(),
            ),
        )
        val report = FeedSync(fetcher, store, clock).syncDebian(wanted)
        val debian = report.source(FeedSync.SOURCE_DEBIAN)

        assertNotNull(debian)
        assertTrue(debian!!.error.orEmpty(), debian.success)
        assertTrue(fetcher.opened.contains(FeedEndpoints.DEBIAN_ALL_ZIP))
        assertFalse(fetcher.opened.contains(FeedEndpoints.debianEntry("DEBIAN-CVE-2026-144450")))
        assertFalse(fetcher.opened.contains(FeedEndpoints.debianEntry("DEBIAN-CVE-2026-95114")))
        assertTrue(store.affectedFor("Debian:12", listOf("oldpkg")).isEmpty())
        assertEquals(1.0, store.scoresFor(setOf("CVE-1999-1")).getValue("CVE-1999-1").single().baseScore, 0.0001)

        val galpy = store.affectedFor("Debian:12", listOf("galpy")).single()
        assertEquals("CVE-2026-144450", galpy.cveId)
        assertNull(galpy.fixed)
        val websockets = store.affectedFor("Debian:12", listOf("libwebsockets")).single()
        assertEquals("4.1.6-3+deb12u1", websockets.fixed)
        assertTrue(store.affectedFor("Debian:12", listOf("sudo")).isEmpty())
        assertEquals(
            Instant.parse("2026-12-21T18:00:08.31187378Z"),
            Instant.parse(store.getMeta(FeedSync.META_DEBIAN_LAST_SYNC)),
        )
        assertTrue(debian.bytes > 0L)
        assertEquals("true", store.getMeta(FeedSync.META_DEBIAN_COMPLETE))
        assertEquals(clock.instant().toEpochMilli(), FeedSync(fetcher, store, clock).lastSyncedAt())
    }

    @Test
    fun incremental_fetchesOnlyChangedDebianIds() {
        val store = InMemoryFeedStore()
        store.setMeta(FeedSync.META_DEBIAN_LAST_SYNC, "2026-12-21T17:15:03.126316962Z")
        store.setMeta(FeedSync.META_DEBIAN_COMPLETE, "true")
        store.setMeta(FeedSync.META_DEBIAN_ECOSYSTEMS, wanted.joinToString(","))
        store.upsertAffected(
            listOf(
                AffectedRecord(
                    cveId = "CVE-2026-144450",
                    ecosystem = "Debian:12",
                    packageName = "galpy",
                    introduced = "0",
                    fixed = "9.9.9",
                    urgency = "low",
                    sourceId = "DEBIAN-CVE-2026-144450",
                    modified = "old",
                ),
                AffectedRecord(
                    cveId = "CVE-2026-95114",
                    ecosystem = "Debian:12",
                    packageName = "libwebsockets",
                    introduced = "0",
                    fixed = "kept",
                    urgency = null,
                    sourceId = "DEBIAN-CVE-2026-95114",
                    modified = "old",
                ),
            ),
        )
        val fetcher = MapFetcher(
            mapOf(
                FeedEndpoints.DEBIAN_MODIFIED_CSV to indexCsv().toByteArray(),
                FeedEndpoints.debianEntry("DEBIAN-CVE-2026-144450") to vulnBytes("DEBIAN-CVE-2026-144450.json"),
            ),
        )
        val report = FeedSync(fetcher, store, clock).syncDebian(wanted)
        val debian = report.source(FeedSync.SOURCE_DEBIAN)

        assertTrue(debian!!.error.orEmpty(), debian.success)
        assertFalse(fetcher.opened.contains(FeedEndpoints.DEBIAN_ALL_ZIP))
        assertTrue(fetcher.opened.contains(FeedEndpoints.debianEntry("DEBIAN-CVE-2026-144450")))
        assertFalse(fetcher.opened.contains(FeedEndpoints.debianEntry("DEBIAN-CVE-2026-95114")))
        assertNull(store.affectedFor("Debian:12", listOf("galpy")).single().fixed)
        assertEquals("kept", store.affectedFor("Debian:12", listOf("libwebsockets")).single().fixed)
        assertEquals(
            Instant.parse("2026-12-21T18:00:08.31187378Z"),
            Instant.parse(store.getMeta(FeedSync.META_DEBIAN_LAST_SYNC)),
        )
    }

    @Test
    fun oneFailingSource_doesNotStopTheOthers() {
        val store = InMemoryFeedStore()
        val nvd = gzip(vulnBytes("nvd_sample.json"))
        val modified = gzip("""{"vulnerabilities":[]}""".toByteArray())
        val fetcher = MapFetcher(
            mapOf(
                FeedEndpoints.DEBIAN_MODIFIED_CSV to indexCsv().toByteArray(),
                FeedEndpoints.DEBIAN_ALL_ZIP to debianZip(),
                FeedEndpoints.KEV to vulnBytes("kev_sample.json"),
                FeedEndpoints.nvdYear(2024) to nvd,
                FeedEndpoints.NVD_MODIFIED to modified,
            ),
        )
        fetcher.failUrl = FeedEndpoints.KEV
        val report = FeedSync(fetcher, store, clock).sync(
            wanted,
            setOf("CVE-2024-21732", "CVE-2024-0056", "CVE-2024-0069"),
        )

        val debian = report.source(FeedSync.SOURCE_DEBIAN)!!
        val kev = report.source(FeedSync.SOURCE_KEV)!!
        val nvdResult = report.source(FeedSync.SOURCE_NVD)!!
        assertTrue(debian.error.orEmpty(), debian.success)
        assertFalse(kev.success)
        assertTrue(kev.error.orEmpty().contains("kev down"))
        assertTrue(nvdResult.error.orEmpty(), nvdResult.success)
        assertEquals("galpy", store.affectedFor("Debian:12", listOf("galpy")).single().packageName)
        assertTrue(store.kevFor(setOf("CVE-2026-152070")).isEmpty())
        val scores = store.scoresFor(setOf("CVE-2024-21732", "CVE-2024-0056", "CVE-2024-0069"))
        assertEquals(2, scores.getValue("CVE-2024-21732").size)
        assertEquals(1, scores.getValue("CVE-2024-0056").size)
        assertFalse(scores.containsKey("CVE-2024-0069"))
        assertNotNull(store.getMeta("nvd.year.2024"))
        assertNotNull(store.getMeta(FeedSync.META_NVD_MODIFIED))
        assertTrue(fetcher.opened.contains(FeedEndpoints.NVD_MODIFIED))
    }

    @Test
    fun nvd_skipsYearsAlreadyFetched_butStillReadsModified() {
        val store = InMemoryFeedStore()
        store.setMeta("nvd.year.2024", "2026-01-01T00:00:00Z")
        store.setMeta(FeedSync.META_NVD_MODIFIED, "2026-12-18T00:00:00Z")
        val modified = gzip(
            """
            {"vulnerabilities":[{"cve":{"id":"CVE-2024-0056","metrics":{"cvssMetricV31":[
              {"type":"Secondary","cvssData":{"version":"3.1","vectorString":"CVSS:3.1/AV:N","baseScore":8.7}}
            ]}}}]}
            """.trimIndent().toByteArray(),
        )
        val fetcher = MapFetcher(mapOf(FeedEndpoints.NVD_MODIFIED to modified))
        val report = FeedSync(fetcher, store, clock).syncNvdScores(setOf("CVE-2024-0056"))

        assertTrue(report.source(FeedSync.SOURCE_NVD)!!.success)
        assertEquals(listOf(FeedEndpoints.NVD_MODIFIED), fetcher.opened)
        val score = store.scoresFor(setOf("CVE-2024-0056")).getValue("CVE-2024-0056").single()
        assertEquals(ScoreOrigin.CNA_SECONDARY, score.origin)
        assertEquals(8.7, score.baseScore, 0.0001)
    }

    @Test
    fun nvd_refetchesHeldYears_whenModifiedWindowWasMissed() {
        val store = InMemoryFeedStore()
        store.setMeta("nvd.year.2024", "2026-01-01T00:00:00Z")
        store.setMeta(FeedSync.META_NVD_MODIFIED, "2026-12-01T00:00:00Z")
        val year = gzip(
            """{"vulnerabilities":[{"cve":{"id":"CVE-2024-0001","metrics":{"cvssMetricV31":[
              {"type":"Primary","cvssData":{"version":"3.1","vectorString":"CVSS:3.1/AV:N","baseScore":9.1}}]}}}]}""".toByteArray(),
        )
        val modified = gzip("""{"vulnerabilities":[]}""".toByteArray())
        val fetcher = MapFetcher(mapOf(FeedEndpoints.nvdYear(2024) to year, FeedEndpoints.NVD_MODIFIED to modified))
        val report = FeedSync(fetcher, store, clock).syncNvdScores(setOf("CVE-2024-0001"))

        assertTrue(report.source(FeedSync.SOURCE_NVD)!!.success)
        assertEquals(listOf(FeedEndpoints.nvdYear(2024), FeedEndpoints.NVD_MODIFIED), fetcher.opened)
    }

    @Test
    fun nvd_keepsAllScoresOfFetchedYear_forCvesMatchedLater() {
        val store = InMemoryFeedStore()
        val year = gzip(
            """{"vulnerabilities":[
              {"cve":{"id":"CVE-2024-0001","metrics":{"cvssMetricV31":[{"type":"Primary","cvssData":{"version":"3.1","vectorString":"CVSS:3.1/AV:N","baseScore":9.1}}]}}},
              {"cve":{"id":"CVE-2024-0002","metrics":{"cvssMetricV31":[{"type":"Primary","cvssData":{"version":"3.1","vectorString":"CVSS:3.1/AV:L","baseScore":5.5}}]}}}
            ]}""".toByteArray(),
        )
        val modified = gzip("""{"vulnerabilities":[]}""".toByteArray())
        val fetcher = MapFetcher(mapOf(FeedEndpoints.nvdYear(2024) to year, FeedEndpoints.NVD_MODIFIED to modified))
        FeedSync(fetcher, store, clock).syncNvdScores(setOf("CVE-2024-0001"))

        // CVE-2024-0002 was not matched at sync time but must still be scored later.
        assertEquals(5.5, store.scoresFor(setOf("CVE-2024-0002")).getValue("CVE-2024-0002").single().baseScore, 0.0001)
    }

    @Test
    fun nvd_gzipExpandingBeyondTheCap_failsAndIsFetchedAgainNextTime() {
        val store = InMemoryFeedStore()
        val bomb = gzip(("""{"padding":"""" + "a".repeat(200_000) + """","vulnerabilities":[]}""").toByteArray())
        val fetcher = MapFetcher(mapOf(FeedEndpoints.nvdYear(2024) to bomb))
        val report = FeedSync(fetcher, store, clock, nvdMaxUncompressedBytes = 100_000L)
            .syncNvdScores(setOf("CVE-2024-0001"))

        assertTrue(bomb.size < 100_000)
        assertFalse(report.source(FeedSync.SOURCE_NVD)!!.success)
        assertNull(store.getMeta("nvd.year.2024"))
    }

    private fun syncedStore(complete: String, ecosystems: String) = InMemoryFeedStore().apply {
        setMeta(FeedSync.META_DEBIAN_LAST_SYNC, "2026-12-21T18:00:08.31187378Z")
        setMeta(FeedSync.META_DEBIAN_COMPLETE, complete)
        setMeta(FeedSync.META_DEBIAN_ECOSYSTEMS, ecosystems)
    }

    private fun debianFetcher() = MapFetcher(
        mapOf(
            FeedEndpoints.DEBIAN_MODIFIED_CSV to indexCsv().toByteArray(),
            FeedEndpoints.DEBIAN_ALL_ZIP to debianZip(),
        ),
    )

    @Test
    fun newRelease_forcesFullReload() {
        val store = syncedStore(complete = "true", ecosystems = "Debian:12")
        val fetcher = debianFetcher()
        FeedSync(fetcher, store, clock).syncDebian(setOf("Debian:12", "Debian:13"))

        assertTrue(fetcher.opened.contains(FeedEndpoints.DEBIAN_ALL_ZIP))
        assertEquals(setOf("Debian:12", "Debian:13"), FeedSync.heldEcosystems(store))
        assertTrue(store.affectedFor("Debian:13", listOf("galpy")).isNotEmpty())
    }

    @Test
    fun brokenOffImport_forcesFullReload() {
        val fetcher = debianFetcher()
        FeedSync(fetcher, syncedStore(complete = "false", ecosystems = "Debian:12"), clock)
            .syncDebian(setOf("Debian:12"))
        assertTrue(fetcher.opened.contains(FeedEndpoints.DEBIAN_ALL_ZIP))
    }

    @Test
    fun noSupportedHost_downloadsNothing() {
        val fetcher = debianFetcher()
        val report = FeedSync(fetcher, InMemoryFeedStore(), clock).syncDebian(emptySet())
        assertTrue(report.source(FeedSync.SOURCE_DEBIAN)!!.success)
        assertTrue(fetcher.opened.isEmpty())
    }

    private fun indexCsv(): String = """
        2026-12-21T18:00:08.31187378Z,DEBIAN-CVE-2026-144450
        2026-12-21T17:15:03.126316962Z,DSA-6727-1
        2026-12-21T17:01:38.812023957Z,DEBIAN-CVE-2026-95114
    """.trimIndent()

    private fun debianZip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for (name in listOf("DEBIAN-CVE-2026-144450.json", "DSA-6727-1.json", "DEBIAN-CVE-2026-95114.json")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(vulnBytes(name))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private class MapFetcher(private val bodies: Map<String, ByteArray>) : Fetcher {
        val opened = ArrayList<String>()
        var failUrl: String? = null

        override fun open(url: String, maxBytes: Long): InputStream {
            opened.add(url)
            if (url == failUrl) throw IOException("kev down")
            val body = bodies[url] ?: throw IOException("no fixture for $url")
            if (body.size.toLong() > maxBytes) throw FeedLimitException("download exceeded $maxBytes")
            return ByteArrayInputStream(body)
        }
    }
}
