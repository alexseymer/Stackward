package dev.stackward.vuln.scan

import dev.stackward.vuln.feed.AffectedRecord
import dev.stackward.vuln.feed.FeedSync
import dev.stackward.vuln.feed.InMemoryFeedStore
import dev.stackward.vuln.feed.KevCatalog
import dev.stackward.vuln.feed.KevEntry
import dev.stackward.vuln.feed.ScoreOrigin
import dev.stackward.vuln.feed.ScoreRecord
import dev.stackward.vuln.inventory.InstalledPackage
import dev.stackward.vuln.inventory.Inventory
import dev.stackward.vuln.inventory.KernelInfo
import dev.stackward.vuln.inventory.OsInfo
import dev.stackward.vuln.inventory.PackageManager
import dev.stackward.vuln.severity.SeverityBand
import dev.stackward.vuln.severity.SeveritySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class VulnScannerTest {

    private val now = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()
    private val clock = { now }

    @Test
    fun fixedVulnerableNoFixAndIntroducedAfterInstalled() {
        val store = debianStore()
        store.upsertAffected(
            listOf(
                affected("CVE-FIXED", "openssl", introduced = "0", fixed = "3.0.15-1~deb12u2"),
                affected("CVE-VULN", "openssl", introduced = "0", fixed = "3.0.16-1"),
                affected("CVE-NOFIX", "openssl", introduced = "0", fixed = null, urgency = "high"),
                affected("CVE-LATER", "openssl", introduced = "3.1.0-1", fixed = "3.2.0-1"),
            ),
        )
        val result = scanner(store).scan(
            inventory(pkg("libssl3", "3.0.15-1~deb12u1", "openssl", "3.0.15-1~deb12u1")),
            now,
        )
        assertEquals(ScanStatus.SCANNED, result.status)
        val ids = result.findings.map { it.cveId }.toSet()
        assertEquals(setOf("CVE-FIXED", "CVE-VULN", "CVE-NOFIX"), ids)
        val noFix = result.findings.first { it.cveId == "CVE-NOFIX" }
        assertNull(noFix.fixedVersion)
        assertEquals("No fixed version in Debian yet", noFix.advice)
        val fixed = result.findings.first { it.cveId == "CVE-FIXED" }
        assertEquals("3.0.15-1~deb12u2", fixed.fixedVersion)
        assertEquals("Upgrade openssl to 3.0.15-1~deb12u2 or later", fixed.advice)
        assertFalse(ids.contains("CVE-LATER"))
    }

    @Test
    fun installedAtFixedVersion_isNotVulnerable() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-FIXED", "openssl", introduced = "0", fixed = "3.0.15-1~deb12u2")),
        )
        val result = scanner(store).scan(
            inventory(pkg("libssl3", "3.0.15-1~deb12u2", "openssl", "3.0.15-1~deb12u2")),
            now,
        )
        assertEquals(ScanStatus.SCANNED, result.status)
        assertTrue(result.findings.isEmpty())
        assertEquals(ScanResult.emptyCounts(), result.countsByBand)
        assertNull(result.worstBand)
        assertFalse(result.hasProblem)
    }

    @Test
    fun dpkgEpochAndTilde_useVersionScheme() {
        val store = debianStore()
        store.upsertAffected(
            listOf(
                affected("CVE-EPOCH", "foo", introduced = "0", fixed = "1:0.9"),
                affected("CVE-TILDE", "bar", introduced = "0", fixed = "1.0"),
            ),
        )
        val epochFixed = scanner(store).scan(
            inventory(pkg("foo", "1:1.0", "foo", "1:1.0")),
            now,
        )
        assertTrue(epochFixed.findings.none { it.cveId == "CVE-EPOCH" })

        val epochVuln = scanner(store).scan(
            inventory(pkg("foo", "0.9", "foo", "0.9")),
            now,
        )
        assertEquals("CVE-EPOCH", epochVuln.findings.single().cveId)

        val tilde = scanner(store).scan(
            inventory(pkg("bar", "1.0~rc1", "bar", "1.0~rc1")),
            now,
        )
        assertEquals("CVE-TILDE", tilde.findings.single().cveId)
    }

    @Test
    fun severalBinariesOfOneSource_oneFindingListsBoth() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-SSL", "openssl", introduced = "0", fixed = "3.0.16-1")),
        )
        val result = scanner(store).scan(
            inventory(
                pkg("openssl", "3.0.15-1", "openssl", "3.0.15-1"),
                pkg("libssl3", "3.0.15-1", "openssl", "3.0.15-1"),
            ),
            now,
        )
        val finding = result.findings.single()
        assertEquals("openssl", finding.sourcePackage)
        assertEquals(listOf("libssl3", "openssl"), finding.binaryPackages)
    }

    @Test
    fun severalInstalledVersionsOfOneSource_reportedSeparately() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-MULTI", "openssl", introduced = "0", fixed = "3.0.16-1")),
        )
        val result = scanner(store).scan(
            inventory(
                pkg("libssl3", "3.0.14-1", "openssl", "3.0.14-1"),
                pkg("openssl", "3.0.15-1", "openssl", "3.0.15-1"),
            ),
            now,
        )
        assertEquals(2, result.findings.size)
        assertEquals(
            setOf("3.0.14-1", "3.0.15-1"),
            result.findings.map { it.installedVersion }.toSet(),
        )
        assertTrue(result.findings.all { it.cveId == "CVE-MULTI" && it.sourcePackage == "openssl" })
    }

    @Test
    fun dedupe_prefersFixedThenLowestFixed() {
        val store = debianStore()
        store.upsertAffected(
            listOf(
                affected("CVE-DUP", "openssl", introduced = "0", fixed = null, sourceId = "DEBIAN-CVE-DUP-a"),
                affected("CVE-DUP", "openssl", introduced = "0", fixed = "3.0.17-1", sourceId = "DEBIAN-CVE-DUP-b"),
                affected("CVE-DUP", "openssl", introduced = "0", fixed = "3.0.16-1", sourceId = "DEBIAN-CVE-DUP-c"),
            ),
        )
        val result = scanner(store).scan(
            inventory(pkg("libssl3", "3.0.15-1", "openssl", "3.0.15-1")),
            now,
        )
        val finding = result.findings.single()
        assertEquals("CVE-DUP", finding.cveId)
        assertEquals("3.0.16-1", finding.fixedVersion)
    }

    @Test
    fun urgencyLabel_usedWhenNoScores() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-LABEL", "openssl", introduced = "0", fixed = "9", urgency = "high")),
        )
        val finding = scanner(store).scan(
            inventory(pkg("libssl3", "1.0", "openssl", "1.0")),
            now,
        ).findings.single()
        assertEquals(SeverityBand.HIGH, finding.severity.band)
        assertEquals(SeveritySource.DISTRO_LABEL, finding.severity.source)
        assertEquals("high", finding.urgency)
        assertNull(finding.severity.score)
    }

    @Test
    fun nvdPrimary_beatsCna() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-NVD", "openssl", introduced = "0", fixed = "9", urgency = "low")),
        )
        store.upsertScores(
            listOf(
                ScoreRecord("CVE-NVD", "3.1", 9.8, "V", ScoreOrigin.CNA_SECONDARY),
                ScoreRecord("CVE-NVD", "3.1", 4.0, "V", ScoreOrigin.NVD_PRIMARY),
            ),
        )
        val finding = scanner(store).scan(
            inventory(pkg("libssl3", "1.0", "openssl", "1.0")),
            now,
        ).findings.single()
        assertEquals(SeverityBand.MEDIUM, finding.severity.band)
        assertEquals(SeveritySource.NVD, finding.severity.source)
        assertEquals(4.0, finding.severity.score!!, 0.0001)
    }

    @Test
    fun kev_pinnedFirstWithinBand_andHasProblemForKevMedium() {
        val store = debianStore()
        store.upsertAffected(
            listOf(
                affected("CVE-HIGH-A", "aaa", introduced = "0", fixed = "9"),
                affected("CVE-HIGH-B", "bbb", introduced = "0", fixed = "9"),
                affected("CVE-MED-KEV", "ccc", introduced = "0", fixed = "9"),
            ),
        )
        store.upsertScores(
            listOf(
                ScoreRecord("CVE-HIGH-A", "3.1", 8.0, "V", ScoreOrigin.NVD_PRIMARY),
                ScoreRecord("CVE-HIGH-B", "3.1", 7.1, "V", ScoreOrigin.NVD_PRIMARY),
                ScoreRecord("CVE-MED-KEV", "3.1", 5.0, "V", ScoreOrigin.NVD_PRIMARY),
            ),
        )
        store.replaceKev(
            KevCatalog(
                "1",
                "2026-12-21",
                listOf(
                    KevEntry("CVE-HIGH-B", "2024-02-02", false),
                    KevEntry("CVE-MED-KEV", "2024-03-03", true),
                ),
            ),
        )
        val result = scanner(store).scan(
            inventory(
                pkg("aaa", "1.0", "aaa", "1.0"),
                pkg("bbb", "1.0", "bbb", "1.0"),
                pkg("ccc", "1.0", "ccc", "1.0"),
            ),
            now,
        )
        assertEquals(listOf("CVE-HIGH-B", "CVE-HIGH-A", "CVE-MED-KEV"), result.findings.map { it.cveId })
        assertTrue(result.findings[0].kev)
        assertEquals("2024-02-02", result.findings[0].kevDateAdded)
        assertTrue(result.hasProblem)
        assertEquals(2, result.kevCount)
        val kevMedium = result.findings.first { it.cveId == "CVE-MED-KEV" }
        assertEquals(SeverityBand.MEDIUM, kevMedium.severity.band)
        assertTrue(kevMedium.kev)
        assertTrue(kevMedium.ransomware)
        assertTrue(result.hasProblem)
    }

    @Test
    fun sortOrder_bandThenKevThenScoreThenCveThenSource() {
        val store = debianStore()
        store.upsertAffected(
            listOf(
                affected("CVE-U", "zzz", introduced = "0", fixed = "9", urgency = null),
                affected("CVE-L", "lll", introduced = "0", fixed = "9"),
                affected("CVE-M", "mmm", introduced = "0", fixed = "9"),
                affected("CVE-H2", "hhh", introduced = "0", fixed = "9"),
                affected("CVE-H1", "hhh", introduced = "0", fixed = "9"),
                affected("CVE-C", "ccc", introduced = "0", fixed = "9"),
                affected("CVE-H1", "aaa", introduced = "0", fixed = "9"),
            ),
        )
        store.upsertScores(
            listOf(
                ScoreRecord("CVE-C", "3.1", 9.1, "V", ScoreOrigin.NVD_PRIMARY),
                ScoreRecord("CVE-H1", "3.1", 7.5, "V", ScoreOrigin.NVD_PRIMARY),
                ScoreRecord("CVE-H2", "3.1", 7.5, "V", ScoreOrigin.NVD_PRIMARY),
                ScoreRecord("CVE-M", "3.1", 5.0, "V", ScoreOrigin.NVD_PRIMARY),
                ScoreRecord("CVE-L", "3.1", 2.0, "V", ScoreOrigin.NVD_PRIMARY),
            ),
        )
        val result = scanner(store).scan(
            inventory(
                pkg("zzz", "1", "zzz", "1"),
                pkg("lll", "1", "lll", "1"),
                pkg("mmm", "1", "mmm", "1"),
                pkg("hhh", "1", "hhh", "1"),
                pkg("ccc", "1", "ccc", "1"),
                pkg("aaa", "1", "aaa", "1"),
            ),
            now,
        )
        assertEquals(
            listOf(
                "CVE-C" to "ccc",
                "CVE-H1" to "aaa",
                "CVE-H1" to "hhh",
                "CVE-H2" to "hhh",
                "CVE-M" to "mmm",
                "CVE-L" to "lll",
                "CVE-U" to "zzz",
            ),
            result.findings.map { it.cveId to it.sourcePackage },
        )
        assertEquals(SeverityBand.CRITICAL, result.worstBand)
        assertEquals(1, result.countsByBand[SeverityBand.CRITICAL])
        assertEquals(3, result.countsByBand[SeverityBand.HIGH])
        assertEquals(1, result.countsByBand[SeverityBand.MEDIUM])
        assertEquals(1, result.countsByBand[SeverityBand.LOW])
        assertEquals(1, result.countsByBand[SeverityBand.UNSCORED])
        assertEquals(SeverityBand.entries.toSet(), result.countsByBand.keys)
    }

    @Test
    fun countsByBand_alwaysHasAllFiveBands() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-1", "openssl", introduced = "0", fixed = "9", urgency = "low")),
        )
        val result = scanner(store).scan(
            inventory(pkg("libssl3", "1.0", "openssl", "1.0")),
            now,
        )
        assertEquals(SeverityBand.entries.toSet(), result.countsByBand.keys)
        assertEquals(1, result.countsByBand[SeverityBand.LOW])
        assertEquals(0, result.countsByBand[SeverityBand.CRITICAL])
        assertEquals(0, result.countsByBand[SeverityBand.HIGH])
        assertEquals(0, result.countsByBand[SeverityBand.MEDIUM])
        assertEquals(0, result.countsByBand[SeverityBand.UNSCORED])
    }

    @Test
    fun unsupportedDistros_ubuntuRaspbianArchSid() {
        val store = debianStore()
        val scanner = scanner(store)
        val ubuntu = scanner.scan(inventory(os = OsInfo("ubuntu", "24.04", "noble", "debian")), now)
        assertEquals(ScanStatus.UNSUPPORTED_DISTRO, ubuntu.status)
        assertEquals("Ubuntu support is planned", ubuntu.reason)
        assertTrue(ubuntu.findings.isEmpty())

        val raspbian = scanner.scan(inventory(os = OsInfo("raspbian", "12", "bookworm", "debian")), now)
        assertEquals(ScanStatus.UNSUPPORTED_DISTRO, raspbian.status)
        assertEquals("Derivative of Debian, not covered", raspbian.reason)

        val arch = scanner.scan(inventory(os = OsInfo("arch", "", "", "")), now)
        assertEquals(ScanStatus.UNSUPPORTED_DISTRO, arch.status)
        assertEquals("arch is not covered", arch.reason)

        val sid = scanner.scan(inventory(os = OsInfo("debian", "", "sid", "")), now)
        assertEquals(ScanStatus.UNSUPPORTED_DISTRO, sid.status)
        assertEquals("Debian unstable/unknown release is not covered", sid.reason)
    }

    @Test
    fun debianCodenameFallback_bookworm() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-1", "openssl", introduced = "0", fixed = "9")),
        )
        val result = scanner(store).scan(
            inventory(
                pkg("libssl3", "1.0", "openssl", "1.0"),
                os = OsInfo("debian", "", "bookworm", ""),
            ),
            now,
        )
        assertEquals(ScanStatus.SCANNED, result.status)
        assertEquals("Debian:12", result.ecosystem)
        assertEquals(1, result.findings.size)
    }

    @Test
    fun noFeed_whenLastSyncMissing() {
        val store = InMemoryFeedStore()
        store.upsertAffected(
            listOf(affected("CVE-1", "openssl", introduced = "0", fixed = "9")),
        )
        val result = scanner(store).scan(
            inventory(pkg("libssl3", "1.0", "openssl", "1.0")),
            now,
        )
        assertEquals(ScanStatus.NO_FEED, result.status)
        assertTrue(result.findings.isEmpty())
        assertNull(result.feedAsOf)
        assertEquals(ScanResult.emptyCounts(), result.countsByBand)
    }

    @Test
    fun feedIncomplete_stillScans() {
        val store = debianStore()
        store.setMeta(FeedSync.META_DEBIAN_COMPLETE, "false")
        store.upsertAffected(
            listOf(affected("CVE-1", "openssl", introduced = "0", fixed = "9")),
        )
        val result = scanner(store).scan(
            inventory(pkg("libssl3", "1.0", "openssl", "1.0")),
            now,
        )
        assertEquals(ScanStatus.SCANNED, result.status)
        assertTrue(result.notices.contains(ScanNotice.FEED_INCOMPLETE))
        assertEquals(1, result.findings.size)
    }

    @Test
    fun feedStaleAndInventoryStale_boundaries() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-1", "openssl", introduced = "0", fixed = "9")),
        )
        val threeDays = 3L * 24 * 60 * 60 * 1000
        val sevenDays = 7L * 24 * 60 * 60 * 1000

        store.setMeta(FeedSync.META_DEBIAN_LAST_SYNC, Instant.ofEpochMilli(now - threeDays).toString())
        val feedExact = scanner(store).scan(
            inventory(pkg("libssl3", "1.0", "openssl", "1.0")),
            now - sevenDays,
        )
        assertFalse(feedExact.notices.contains(ScanNotice.FEED_STALE))
        assertFalse(feedExact.notices.contains(ScanNotice.INVENTORY_STALE))

        store.setMeta(FeedSync.META_DEBIAN_LAST_SYNC, Instant.ofEpochMilli(now - threeDays - 1).toString())
        val feedOlder = scanner(store).scan(
            inventory(pkg("libssl3", "1.0", "openssl", "1.0")),
            now - sevenDays - 1,
        )
        assertTrue(feedOlder.notices.contains(ScanNotice.FEED_STALE))
        assertTrue(feedOlder.notices.contains(ScanNotice.INVENTORY_STALE))
        assertEquals(ScanStatus.SCANNED, feedOlder.status)
        assertEquals(1, feedOlder.findings.size)
    }

    @Test
    fun noPackages_whenCoverageDenied() {
        val store = debianStore()
        val result = scanner(store).scan(
            inventory(
                pkg("libssl3", "1.0", "openssl", "1.0"),
                coverage = mapOf("packages" to "denied"),
            ),
            now,
        )
        assertEquals(ScanStatus.NO_PACKAGES, result.status)
        assertTrue(result.findings.isEmpty())
    }

    @Test
    fun noPackages_whenPackageListEmpty() {
        val store = debianStore()
        val result = scanner(store).scan(inventory(), now)
        assertEquals(ScanStatus.NO_PACKAGES, result.status)
    }

    @Test
    fun kernel_usesRunningVersion_andRebootPendingWhenInstalledIsNewer() {
        val store = debianStore()
        store.upsertAffected(
            listOf(
                affected("CVE-KERN-RUN", "linux", introduced = "0", fixed = "6.1.0-18"),
                affected("CVE-KERN-NEW", "linux", introduced = "6.1.0-18", fixed = "6.1.0-20"),
            ),
        )
        val runningVulnerable = scanner(store).scan(
            inventory(
                pkg("linux-image-amd64", "6.1.0-18", "linux", "6.1.0-18"),
                kernel = KernelInfo("6.1.0-17-amd64", "6.1.0-17"),
            ),
            now,
        )
        assertEquals(listOf("CVE-KERN-RUN"), runningVulnerable.findings.map { it.cveId })
        assertTrue(runningVulnerable.findings.single().isKernel)
        assertEquals("6.1.0-17", runningVulnerable.findings.single().installedVersion)
        assertTrue(runningVulnerable.notices.contains(ScanNotice.REBOOT_PENDING))

        val runningFixed = scanner(store).scan(
            inventory(
                pkg("linux-image-amd64", "6.1.0-18", "linux", "6.1.0-18"),
                kernel = KernelInfo("6.1.0-18-amd64", "6.1.0-18"),
            ),
            now,
        )
        assertTrue(runningFixed.findings.none { it.cveId == "CVE-KERN-RUN" })
        assertFalse(runningFixed.notices.contains(ScanNotice.REBOOT_PENDING))
    }

    @Test
    fun proxmoxNotCoveredHeuristic() {
        val store = debianStore()
        val result = scanner(store).scan(
            inventory(
                pkg("pve-manager", "8.2.4", "pve-manager", "8.2.4"),
                pkg("proxmox-widget-toolkit", "4.2.3", "proxmox-widget-toolkit", "4.2.3"),
                pkg("ceph-common", "17.2.7-pve1", "ceph", "17.2.7-pve1"),
                pkg("ceph-base", "17.2.6-1", "ceph", "17.2.6-1"),
                pkg("docker-ce", "24.0.7", "docker-ce", "24.0.7"),
                pkg("docker-ce-cli", "24.0.7", "docker-ce-cli", "24.0.7"),
                pkg("containerd.io", "1.6.24", "containerd.io", "1.6.24"),
                pkg("openssl", "3.0.11-1", "openssl", "3.0.11-1"),
            ),
            now,
        )
        assertEquals(
            listOf(
                "ceph-common",
                "containerd.io",
                "docker-ce",
                "docker-ce-cli",
                "proxmox-widget-toolkit",
                "pve-manager",
            ),
            result.notCoveredPackages,
        )
        assertTrue(result.notices.contains(ScanNotice.THIRD_PARTY_NOT_COVERED))
        assertFalse(result.notCoveredPackages.contains("ceph-base"))
        assertFalse(result.notCoveredPackages.contains("openssl"))
    }

    @Test
    fun matchedCveIds_returnsIdsTheScanWouldReport() {
        val store = debianStore()
        store.upsertAffected(
            listOf(
                affected("CVE-A", "openssl", introduced = "0", fixed = "9"),
                affected("CVE-B", "openssl", introduced = "0", fixed = "0.1"),
            ),
        )
        val inventory = inventory(pkg("libssl3", "1.0", "openssl", "1.0"))
        val scanner = scanner(store)
        assertEquals(setOf("CVE-A"), scanner.matchedCveIds(inventory))
        assertEquals(scanner.scan(inventory, now).findings.map { it.cveId }.toSet(), scanner.matchedCveIds(inventory))
    }

    @Test
    fun wantedEcosystems_collectsSupportedOnly() {
        val inventories = listOf(
            inventory(os = OsInfo("debian", "12", "bookworm", "")),
            inventory(os = OsInfo("debian", "13", "trixie", "")),
            inventory(os = OsInfo("debian", "12", "bookworm", "")),
            inventory(os = OsInfo("ubuntu", "24.04", "noble", "debian")),
            inventory(os = OsInfo("debian", "", "bookworm", "")),
        )
        assertEquals(setOf("Debian:12", "Debian:13"), VulnScanner.wantedEcosystems(inventories))
    }

    @Test
    fun jsonRoundTrip_fromScanResult() {
        val store = debianStore()
        store.upsertAffected(
            listOf(affected("CVE-1", "openssl", introduced = "0", fixed = "9", urgency = "medium")),
        )
        val result = scanner(store).scan(
            inventory(pkg("libssl3", "1.0", "openssl", "1.0")),
            now,
        )
        assertEquals(result, FindingsJson.fromJson(FindingsJson.toJson(result)))
    }

    @Test
    fun releaseMissingFromFeed_isNoFeed_notZeroCves() {
        val store = debianStore()
        store.setMeta(FeedSync.META_DEBIAN_ECOSYSTEMS, "Debian:13")
        val host = inventory(pkg("libssl3", "1.0", "openssl", "1.0"))
        assertEquals(ScanStatus.NO_FEED, scanner(store).scan(host, now).status)
        assertTrue(scanner(store).matchedCveIds(host).isEmpty())
    }

    @Test
    fun kernelCves_onlyForARunningDebianKernel() {
        val store = debianStore()
        store.upsertAffected(listOf(affected("CVE-KERN", "linux", introduced = "0", fixed = null)))
        val headers = pkg("linux-libc-dev", "6.1.0-18", "linux", "6.1.0-18")
        val image = pkg("linux-image-amd64", "6.1.0-18", "linux", "6.1.0-18")
        val pve = KernelInfo("6.8.12-4-pve", "")

        val headersOnly = scanner(store).scan(inventory(headers), now)
        assertTrue(headersOnly.findings.isEmpty())
        assertTrue(headersOnly.notices.contains(ScanNotice.KERNEL_NOT_COVERED))
        val proxmox = scanner(store).scan(inventory(headers, image, kernel = pve), now)
        assertTrue(proxmox.findings.isEmpty())
        assertTrue(proxmox.notices.contains(ScanNotice.KERNEL_NOT_COVERED))
        val debian = scanner(store).scan(inventory(headers, image), now)
        assertEquals(listOf("CVE-KERN"), debian.findings.map { it.cveId })
        assertFalse(debian.notices.contains(ScanNotice.KERNEL_NOT_COVERED))
    }

    @Test
    fun affectedQuery_chunksAt500() {
        val store = debianStore()
        val packages = (0 until 501).map { i ->
            pkg("pkg$i", "1.0", "src$i", "1.0")
        }
        store.upsertAffected(
            listOf(
                affected("CVE-FIRST", "src0", introduced = "0", fixed = "9"),
                affected("CVE-LAST", "src500", introduced = "0", fixed = "9"),
            ),
        )
        val result = scanner(store).scan(inventory(*packages.toTypedArray()), now)
        assertEquals(setOf("CVE-FIRST", "CVE-LAST"), result.findings.map { it.cveId }.toSet())
    }

    @Test
    fun performance_3000PackagesBy50000Records() {
        val store = InMemoryFeedStore()
        store.setMeta(FeedSync.META_DEBIAN_LAST_SYNC, Instant.ofEpochMilli(now).toString())
        store.setMeta(FeedSync.META_DEBIAN_COMPLETE, "true")
        store.setMeta(FeedSync.META_DEBIAN_ECOSYSTEMS, "Debian:12")
        val records = ArrayList<AffectedRecord>(50_000)
        for (i in 0 until 50_000) {
            val source = "src${i % 3000}"
            records.add(
                AffectedRecord(
                    cveId = "CVE-2020-${i.toString().padStart(5, '0')}",
                    ecosystem = "Debian:12",
                    packageName = source,
                    introduced = "0",
                    fixed = if (i % 7 == 0) null else "9.0",
                    urgency = "medium",
                    sourceId = "DEBIAN-CVE-2020-$i",
                    modified = "2026-01-01T00:00:00Z",
                ),
            )
        }
        store.upsertAffected(records)
        val packages = (0 until 3000).map { i -> pkg("bin$i", "1.0", "src$i", "1.0") }
        val inventory = inventory(*packages.toTypedArray())
        val scanner = scanner(store)
        val started = System.nanoTime()
        val result = scanner.scan(inventory, now)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
        println("scan 3000 packages x 50000 records: ${elapsedMs} ms, findings=${result.findings.size}")
        assertEquals(ScanStatus.SCANNED, result.status)
        assertTrue("scan took ${elapsedMs} ms", elapsedMs < 5_000.0)
        assertTrue(result.findings.isNotEmpty())
    }

    private fun scanner(store: InMemoryFeedStore) = VulnScanner(store, clock)

    private fun debianStore(): InMemoryFeedStore {
        val store = InMemoryFeedStore()
        store.setMeta(FeedSync.META_DEBIAN_LAST_SYNC, Instant.ofEpochMilli(now).toString())
        store.setMeta(FeedSync.META_DEBIAN_COMPLETE, "true")
        store.setMeta(FeedSync.META_DEBIAN_ECOSYSTEMS, "Debian:12")
        return store
    }

    private fun inventory(
        vararg packages: InstalledPackage,
        os: OsInfo = OsInfo("debian", "12", "bookworm", ""),
        kernel: KernelInfo = KernelInfo("6.1.0-18-amd64", "6.1.0-18"),
        coverage: Map<String, String> = mapOf("packages" to "ok"),
    ) = Inventory(
        version = 1,
        timestamp = "2026-12-22T12:00:00Z",
        hostname = "host-01",
        os = os,
        kernel = kernel,
        packageManager = PackageManager.DPKG,
        packages = packages.toList(),
        coverage = coverage,
    )

    private fun pkg(name: String, version: String, source: String, sourceVersion: String) =
        InstalledPackage(name, version, source, sourceVersion, "amd64")

    private fun affected(
        cveId: String,
        packageName: String,
        introduced: String?,
        fixed: String?,
        urgency: String? = "medium",
        sourceId: String = "DEBIAN-$cveId",
        ecosystem: String = "Debian:12",
    ) = AffectedRecord(
        cveId = cveId,
        ecosystem = ecosystem,
        packageName = packageName,
        introduced = introduced,
        fixed = fixed,
        urgency = urgency,
        sourceId = sourceId,
        modified = "2026-12-01T00:00:00Z",
    )
}
