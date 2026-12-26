package dev.stackward.vuln

import dev.stackward.onboarding.HostType
import dev.stackward.onboarding.ServerProfile
import dev.stackward.vuln.feed.FeedSync
import dev.stackward.vuln.feed.SourceSync
import dev.stackward.vuln.feed.SyncReport
import dev.stackward.vuln.inventory.Inventory
import dev.stackward.vuln.inventory.InventoryRunResult
import dev.stackward.vuln.inventory.InventoryRunning
import dev.stackward.vuln.inventory.InstalledPackage
import dev.stackward.vuln.inventory.KernelInfo
import dev.stackward.vuln.inventory.OsInfo
import dev.stackward.vuln.inventory.PackageManager
import dev.stackward.vuln.scan.ScanResult
import dev.stackward.vuln.scan.ScanStatus
import dev.stackward.vuln.store.BlobCipher
import dev.stackward.vuln.store.VulnStore
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VulnServiceTest {

    private lateinit var dir: File
    private lateinit var store: VulnStore
    private val profile = ServerProfile(id = "host-a", host = "h", hostType = HostType.PLAIN_LINUX, hostKeyFingerprint = "fp")

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("vuln-service-test").toFile()
        store = VulnStore(dir, PlainCipher())
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun updateFeeds_runsDebianThenKevThenNvdThenScan() = runBlocking {
        store.saveInventory(profile.id, debianInventory())
        val feeds = RecordingFeeds()
        val scanner = RecordingScanner()
        val service = service(feeds, scanner, MemoryHosts(profile))

        service.updateFeeds()

        assertEquals(listOf("debian", "kev", "nvd"), feeds.order)
        assertEquals(1, scanner.scanCalls.get())
        assertNotNull(store.loadFindings(profile.id))
        val idle = service.feedUpdateState.value as FeedUpdateState.Idle
        assertNotNull(idle.lastReport)
        assertTrue(idle.lastReport!!.debian!!.success)
    }

    @Test
    fun updateFeeds_oneSourceFailing_continuesTheRest() = runBlocking {
        store.saveInventory(profile.id, debianInventory())
        val feeds = RecordingFeeds(failKev = true)
        val scanner = RecordingScanner()
        val service = service(feeds, scanner, MemoryHosts(profile))

        service.updateFeeds()

        assertEquals(listOf("debian", "kev", "nvd"), feeds.order)
        assertEquals(1, scanner.scanCalls.get())
        val report = (service.feedUpdateState.value as FeedUpdateState.Idle).lastReport!!
        assertTrue(report.debian!!.success)
        assertFalse(report.kev!!.success)
        assertTrue(report.nvd!!.success)
    }

    @Test
    fun updateFeeds_withoutSupportedInventory_downloadsNothing() = runBlocking {
        val feeds = RecordingFeeds()
        val service = service(feeds, RecordingScanner(), MemoryHosts(profile))

        service.updateFeeds()

        assertTrue(feeds.order.isEmpty())
        val report = (service.feedUpdateState.value as FeedUpdateState.Idle).lastReport!!
        assertTrue(report.needsInventory)
    }

    @Test
    fun updateFeeds_secondConcurrentCallIsIgnored() = runBlocking {
        store.saveInventory(profile.id, debianInventory())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val feeds = RecordingFeeds(onDebian = {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
        })
        val service = service(feeds, RecordingScanner(), MemoryHosts(profile))

        val first = async(Dispatchers.IO) { service.updateFeeds() }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        service.updateFeeds()
        release.countDown()
        first.await()

        assertEquals(1, feeds.debianCalls.get())
    }

    @Test
    fun updateFeeds_profileDeletedMidUpdate_savesNothing() = runBlocking {
        store.saveInventory(profile.id, debianInventory())
        val hosts = MemoryHosts(profile)
        val feeds = RecordingFeeds(onDebian = { hosts.profiles.clear() })
        val service = service(feeds, RecordingScanner(), hosts)

        service.updateFeeds()

        assertNull(store.loadFindings(profile.id))
    }

    @Test
    fun updateInventory_savesThenRescans() = runBlocking {
        val scanner = RecordingScanner()
        val feeds = RecordingFeeds()
        val runner = FakeInventoryRunner(InventoryRunResult.Success(debianInventory()))
        val service = service(feeds, scanner, MemoryHosts(profile), runner)

        val outcome = service.updateInventory(profile)

        assertTrue(outcome is InventoryUpdateResult.Success)
        assertNotNull(store.loadInventory(profile.id))
        assertEquals(1, scanner.scanCalls.get())
        assertNotNull(service.loadResult(profile.id))
        assertEquals(0, feeds.debianCalls.get())
    }

    @Test
    fun updateFeeds_afterCancel_waitsForTheOldRunAndThenCompletes() = runBlocking {
        store.saveInventory(profile.id, debianInventory())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val calls = AtomicInteger(0)
        val feeds = RecordingFeeds(onDebian = {
            maxActive.accumulateAndGet(active.incrementAndGet(), ::maxOf)
            if (calls.incrementAndGet() == 1) {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            active.decrementAndGet()
        })
        val service = service(feeds, RecordingScanner(), MemoryHosts(profile))

        val first = async(Dispatchers.IO) { service.updateFeeds() }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        service.cancelAndClear()
        assertEquals(FeedUpdateState.Idle(null), service.feedUpdateState.value)

        val second = async(Dispatchers.IO) { service.updateFeeds() }
        withTimeout(5_000) { service.feedUpdateState.first { it is FeedUpdateState.Running } }
        assertEquals(1, feeds.debianCalls.get())
        release.countDown()
        first.await()
        second.await()

        assertEquals(2, feeds.debianCalls.get())
        assertEquals(1, maxActive.get())
        assertNotNull((service.feedUpdateState.value as FeedUpdateState.Idle).lastReport)
    }

    @Test
    fun updateInventory_storeFailureIsReportedNotThrown() = runBlocking {
        store = VulnStore(dir, BrokenCipher())
        val runner = FakeInventoryRunner(InventoryRunResult.Success(debianInventory()))
        val service = service(RecordingFeeds(), RecordingScanner(), MemoryHosts(profile), runner)

        val outcome = service.updateInventory(profile)

        assertEquals(InventoryUpdateResult.Failure("keystore down"), outcome)
    }

    @Test
    fun forgetHost_deletesOnlyThatHostsRecords() = runBlocking {
        store.saveInventory(profile.id, debianInventory())
        store.saveFindings(profile.id, "{}")
        store.saveInventory("host-b", debianInventory())

        service(RecordingFeeds(), RecordingScanner(), MemoryHosts(profile)).forgetHost(profile.id)

        assertNull(store.loadInventory(profile.id))
        assertNull(store.loadFindings(profile.id))
        assertNotNull(store.loadInventory("host-b"))
    }

    @Test
    fun loadResult_corruptJsonIsNull() {
        store.saveFindings(profile.id, "{not findings}")
        val service = service(RecordingFeeds(), RecordingScanner(), MemoryHosts(profile))
        assertNull(service.loadResult(profile.id))
    }

    private fun service(
        feeds: FeedSyncGateway,
        scanner: ScanGateway,
        hosts: HostDirectory,
        runner: InventoryRunning = FakeInventoryRunner(InventoryRunResult.Failure("unused")),
    ) = VulnService(
        inventoryRunner = runner,
        vulnStore = store,
        feedSync = feeds,
        scanner = scanner,
        hosts = hosts,
        ioDispatcher = Dispatchers.Unconfined,
        scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Unconfined),
        clock = { 42L },
    )

    private fun debianInventory() = Inventory(
        version = 1,
        timestamp = "2026-12-21T22:45:51Z",
        hostname = "pve-01",
        os = OsInfo("debian", "13", "trixie", ""),
        kernel = KernelInfo("6.1.0", "6.1.0"),
        packageManager = PackageManager.DPKG,
        packages = listOf(InstalledPackage("adduser", "3.152", "adduser", "3.152", "all")),
        coverage = mapOf("packages" to "ok"),
    )

    private class MemoryHosts(vararg initial: ServerProfile) : HostDirectory {
        val profiles = initial.toMutableList()
        override fun loadAll(): List<ServerProfile> = profiles.toList()
    }

    private class FakeInventoryRunner(private val result: InventoryRunResult) : InventoryRunning {
        override suspend fun run(profile: ServerProfile): InventoryRunResult = result
        override suspend fun install(profile: ServerProfile): String? = null
    }

    private class RecordingFeeds(
        private val failKev: Boolean = false,
        private val onDebian: () -> Unit = {},
    ) : FeedSyncGateway {
        val order = mutableListOf<String>()
        val debianCalls = AtomicInteger(0)

        override fun syncDebian(wantedEcosystems: Set<String>): SyncReport {
            debianCalls.incrementAndGet()
            order += "debian"
            onDebian()
            return SyncReport(listOf(SourceSync(FeedSync.SOURCE_DEBIAN, success = true, recordCount = 1, bytes = 1)))
        }

        override fun syncKev(): SyncReport {
            order += "kev"
            return if (failKev) {
                SyncReport(listOf(SourceSync(FeedSync.SOURCE_KEV, success = false, recordCount = 0, bytes = 0, error = "kev down")))
            } else {
                SyncReport(listOf(SourceSync(FeedSync.SOURCE_KEV, success = true, recordCount = 1, bytes = 1)))
            }
        }

        override fun syncNvdScores(cveIds: Set<String>): SyncReport {
            order += "nvd"
            return SyncReport(listOf(SourceSync(FeedSync.SOURCE_NVD, success = true, recordCount = 1, bytes = 1)))
        }
    }

    private class RecordingScanner : ScanGateway {
        val scanCalls = AtomicInteger(0)

        override fun scan(inventory: Inventory, inventorySavedAt: Long): ScanResult {
            scanCalls.incrementAndGet()
            return ScanResult(
                status = ScanStatus.SCANNED,
                reason = null,
                ecosystem = "Debian:13",
                findings = emptyList(),
                countsByBand = ScanResult.emptyCounts(),
                kevCount = 0,
                notCoveredPackages = emptyList(),
                notices = emptySet(),
                inventoryTakenAt = inventorySavedAt,
                feedAsOf = "2026-12-21T00:00:00Z",
                scannedAt = 2L,
            )
        }

        override fun matchedCveIds(inventory: Inventory): Set<String> = setOf("CVE-2024-0001")
    }

    private class BrokenCipher : BlobCipher {
        override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray = error("keystore down")
        override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray = error("keystore down")
        override fun destroyKey() = Unit
    }

    private class PlainCipher : BlobCipher {
        override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray = plain
        override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray = blob
        override fun destroyKey() = Unit
    }
}
