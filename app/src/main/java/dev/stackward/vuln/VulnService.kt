package dev.stackward.vuln

import dev.stackward.onboarding.ServerProfile
import dev.stackward.vuln.feed.FeedSync
import dev.stackward.vuln.feed.SourceSync
import dev.stackward.vuln.feed.SyncReport
import dev.stackward.vuln.inventory.Inventory
import dev.stackward.vuln.inventory.InventoryRunResult
import dev.stackward.vuln.inventory.InventoryRunning
import dev.stackward.vuln.scan.Finding
import dev.stackward.vuln.scan.FindingsJson
import dev.stackward.vuln.scan.ScanNotice
import dev.stackward.vuln.scan.ScanResult
import dev.stackward.vuln.scan.ScanStatus
import dev.stackward.vuln.scan.VulnScanner
import dev.stackward.vuln.severity.SeverityBand
import dev.stackward.vuln.store.VulnStore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Looks up provisioned hosts without depending on Android storage. */
interface HostDirectory {
    fun loadAll(): List<ServerProfile>
    fun exists(profileId: String): Boolean = loadAll().any { it.id == profileId }
}

/** Feed download steps used by [VulnService]; production wraps [FeedSync]. */
interface FeedSyncGateway {
    fun syncDebian(wantedEcosystems: Set<String>): SyncReport
    fun syncKev(): SyncReport
    fun syncNvdScores(cveIds: Set<String>): SyncReport
    fun lastSyncedAt(): Long? = null
}

/** Offline scan used by [VulnService]; production wraps [VulnScanner]. */
interface ScanGateway {
    fun scan(inventory: Inventory, inventorySavedAt: Long): ScanResult
    fun matchedCveIds(inventory: Inventory): Set<String>
}

class FeedSyncAdapter(private val sync: FeedSync) : FeedSyncGateway {
    override fun syncDebian(wantedEcosystems: Set<String>): SyncReport = sync.syncDebian(wantedEcosystems)
    override fun syncKev(): SyncReport = sync.syncKev()
    override fun syncNvdScores(cveIds: Set<String>): SyncReport = sync.syncNvdScores(cveIds)
    override fun lastSyncedAt(): Long? = sync.lastSyncedAt()
}

class ScanAdapter(private val scanner: VulnScanner) : ScanGateway {
    override fun scan(inventory: Inventory, inventorySavedAt: Long): ScanResult =
        scanner.scan(inventory, inventorySavedAt)

    override fun matchedCveIds(inventory: Inventory): Set<String> = scanner.matchedCveIds(inventory)
}

enum class FeedUpdateStep { DEBIAN, KEV, NVD, SCAN }

data class FeedUpdateReport(
    val finishedAt: Long,
    val debian: SourceSync?,
    val kev: SourceSync?,
    val nvd: SourceSync?,
    val scanError: String? = null,
    val needsInventory: Boolean = false,
) {
    /** At least one download or the rescan failed, so older or partial data is still in use. */
    val hasFailure: Boolean
        get() = scanError != null || listOf(debian, kev, nvd).any { it?.success == false }
}

sealed class FeedUpdateState {
    data class Idle(val lastReport: FeedUpdateReport?) : FeedUpdateState()
    data class Running(val step: FeedUpdateStep) : FeedUpdateState()
}

sealed class InventoryUpdateResult {
    data object Success : InventoryUpdateResult()
    data class Failure(val message: String) : InventoryUpdateResult()
    data object Locked : InventoryUpdateResult()
}

/** Host-detail finding filters (D12). */
enum class FindingFilter {
    ALL,
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW,
    UNSCORED,
    FIX_AVAILABLE,
    KNOWN_EXPLOITED,
}

enum class DashboardCveKind {
    NO_INVENTORY,
    NEVER_SCANNED,
    UNSUPPORTED,
    NO_FEED,
    NO_PACKAGES,
    SCANNED,
}

data class DashboardCveSummary(
    val kind: DashboardCveKind,
    val countsByBand: Map<SeverityBand, Int>,
    val kevCount: Int,
    val worstBand: SeverityBand?,
    val hasProblem: Boolean,
    val unsupportedReason: String? = null,
    /** The feed is half-imported, or feed or inventory are old: counts may be too low. */
    val dataIncomplete: Boolean = false,
    val dataOutdated: Boolean = false,
)

/**
 * Pure helpers for the vulnerabilities UI. Kept off Compose so JVM tests can call them.
 */
object VulnDisplay {

    fun findingKey(finding: Finding): String =
        "${finding.cveId}\u0000${finding.sourcePackage}\u0000${finding.installedVersion}"

    fun filterFindings(findings: List<Finding>, filter: FindingFilter): List<Finding> = when (filter) {
        FindingFilter.ALL -> findings
        FindingFilter.CRITICAL -> findings.filter { it.severity.band == SeverityBand.CRITICAL }
        FindingFilter.HIGH -> findings.filter { it.severity.band == SeverityBand.HIGH }
        FindingFilter.MEDIUM -> findings.filter { it.severity.band == SeverityBand.MEDIUM }
        FindingFilter.LOW -> findings.filter { it.severity.band == SeverityBand.LOW }
        FindingFilter.UNSCORED -> findings.filter { it.severity.band == SeverityBand.UNSCORED }
        FindingFilter.FIX_AVAILABLE -> findings.filter { it.fixedVersion != null }
        FindingFilter.KNOWN_EXPLOITED -> findings.filter { it.kev }
    }

    data class FindingGroups(val fixable: List<Finding>, val noFix: List<Finding>)

    /** Splits on a known fixed version; each group keeps the scanner's order. */
    fun groupByFix(findings: List<Finding>): FindingGroups {
        val (fixable, noFix) = findings.partition { it.fixedVersion != null }
        return FindingGroups(fixable, noFix)
    }

    fun dashboardSummary(hasInventory: Boolean, result: ScanResult?): DashboardCveSummary {
        if (!hasInventory) {
            return DashboardCveSummary(
                kind = DashboardCveKind.NO_INVENTORY,
                countsByBand = ScanResult.emptyCounts(),
                kevCount = 0,
                worstBand = null,
                hasProblem = false,
            )
        }
        if (result == null) {
            return DashboardCveSummary(
                kind = DashboardCveKind.NEVER_SCANNED,
                countsByBand = ScanResult.emptyCounts(),
                kevCount = 0,
                worstBand = null,
                hasProblem = false,
            )
        }
        val kind = when (result.status) {
            ScanStatus.UNSUPPORTED_DISTRO -> DashboardCveKind.UNSUPPORTED
            ScanStatus.NO_FEED -> DashboardCveKind.NO_FEED
            ScanStatus.NO_PACKAGES -> DashboardCveKind.NO_PACKAGES
            ScanStatus.SCANNED -> DashboardCveKind.SCANNED
        }
        return DashboardCveSummary(
            kind = kind,
            countsByBand = result.countsByBand,
            kevCount = result.kevCount,
            worstBand = result.worstBand,
            hasProblem = result.hasProblem,
            unsupportedReason = result.reason,
            dataIncomplete = ScanNotice.FEED_INCOMPLETE in result.notices,
            dataOutdated = ScanNotice.FEED_STALE in result.notices ||
                ScanNotice.INVENTORY_STALE in result.notices,
        )
    }

    /** Non-zero bands in display order, for the dashboard count line. */
    fun nonZeroBands(counts: Map<SeverityBand, Int>): List<Pair<SeverityBand, Int>> =
        SeverityBand.entries.mapNotNull { band ->
            val count = counts[band] ?: 0
            if (count > 0) band to count else null
        }
}

/**
 * Wires inventory collection and CVE scanning into the app (PRD.md §5.5, gap V6).
 * Feed updates run in [scope] so leaving a screen does not cancel them. Nothing here
 * runs in the background or on a schedule.
 */
class VulnService(
    private val inventoryRunner: InventoryRunning,
    private val vulnStore: VulnStore,
    private val feedSync: FeedSyncGateway,
    private val scanner: ScanGateway,
    private val hosts: HostDirectory,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher),
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private val _feedUpdateState = MutableStateFlow<FeedUpdateState>(FeedUpdateState.Idle(null))
    val feedUpdateState: StateFlow<FeedUpdateState> = _feedUpdateState.asStateFlow()

    private val updateGuard = AtomicBoolean(false)
    private val epoch = AtomicInteger(0)
    @Volatile private var runningJob: Job? = null

    /** Makes "is this run still current?" and the write that depends on it one step. */
    private val stateLock = Any()

    /**
     * A blocking download does not stop when its job is cancelled. A later update waits here
     * until the old one has returned, so two runs never write the feed store at once.
     */
    private val feedMutex = Mutex()

    /**
     * Stops a running feed update and drops in-memory update state. Callers that wipe
     * host data should invoke this first so a late save cannot restore wiped records.
     * Existence is still re-checked immediately before every save.
     */
    fun cancelAndClear() {
        synchronized(stateLock) {
            epoch.incrementAndGet()
            runningJob?.cancel()
            runningJob = null
            updateGuard.set(false)
            _feedUpdateState.value = FeedUpdateState.Idle(null)
        }
    }

    /** Deletes a removed host's inventory and findings. Call after its profile is deleted. */
    fun forgetHost(profileId: String) {
        synchronized(stateLock) { vulnStore.clear(profileId) }
    }

    /** Publishes [state] unless [cancelAndClear] ended the run that started at [started]. */
    private fun publish(started: Int, state: FeedUpdateState) {
        synchronized(stateLock) {
            if (epoch.get() == started) _feedUpdateState.value = state
        }
    }

    /** When vulnerability data was last downloaded, also after an app restart. */
    suspend fun lastFeedSyncAt(): Long? = withContext(ioDispatcher) { feedSync.lastSyncedAt() }

    fun hasInventory(profileId: String): Boolean = vulnStore.loadInventory(profileId) != null

    fun loadResult(profileId: String): ScanResult? {
        val blob = vulnStore.loadFindings(profileId) ?: return null
        return try {
            VulnScanner.withCurrentAge(FindingsJson.fromJson(blob.payload), clock())
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Collects a fresh inventory over SSH, stores it, then rescans that host offline.
     * Does not download feeds.
     */
    suspend fun updateInventory(profile: ServerProfile): InventoryUpdateResult =
        withContext(ioDispatcher) {
            val started = epoch.get()
            when (val outcome = inventoryRunner.run(profile)) {
                is InventoryRunResult.Locked -> InventoryUpdateResult.Locked
                is InventoryRunResult.Failure -> InventoryUpdateResult.Failure(outcome.message)
                is InventoryRunResult.Success -> try {
                    val saved = saveIfCurrent(started, profile.id) {
                        vulnStore.saveInventory(profile.id, outcome.inventory)
                    }
                    if (saved) {
                        rescanHost(profile.id, started)
                        InventoryUpdateResult.Success
                    } else {
                        InventoryUpdateResult.Failure("Host is no longer provisioned")
                    }
                } catch (error: Exception) {
                    // Keystore, disk or feed database failure: report it instead of crashing the screen.
                    InventoryUpdateResult.Failure(error.message ?: "Could not store or scan the inventory")
                }
            }
        }

    /**
     * Downloads vulnerability feeds and rescans every host. A second call while one
     * update is running is ignored. The work runs in [scope], not in the caller's job.
     */
    suspend fun updateFeeds() {
        if (!updateGuard.compareAndSet(false, true)) return
        val started = epoch.get()
        val job = scope.launch {
            try {
                publish(started, FeedUpdateState.Running(FeedUpdateStep.DEBIAN))
                feedMutex.withLock { runFeedUpdate(started) }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                publish(
                    started,
                    FeedUpdateState.Idle(
                        FeedUpdateReport(
                            finishedAt = clock(),
                            debian = null,
                            kev = null,
                            nvd = null,
                            scanError = error.message ?: "Feed update failed",
                        ),
                    ),
                )
            } finally {
                synchronized(stateLock) {
                    if (epoch.get() == started) {
                        updateGuard.set(false)
                        runningJob = null
                    }
                }
            }
        }
        runningJob = job
        job.join()
    }

    private fun runFeedUpdate(started: Int) {
        val inventories = loadAllInventories()
        val wanted = VulnScanner.wantedEcosystems(inventories.map { it.inventory })
        if (wanted.isEmpty()) {
            publish(
                started,
                FeedUpdateState.Idle(
                    FeedUpdateReport(
                        finishedAt = clock(),
                        debian = null,
                        kev = null,
                        nvd = null,
                        needsInventory = true,
                    ),
                ),
            )
            return
        }

        val debian = feedSync.syncDebian(wanted).source(FeedSync.SOURCE_DEBIAN)

        if (epoch.get() != started) return
        publish(started, FeedUpdateState.Running(FeedUpdateStep.KEV))
        val kev = feedSync.syncKev().source(FeedSync.SOURCE_KEV)

        if (epoch.get() != started) return
        publish(started, FeedUpdateState.Running(FeedUpdateStep.NVD))
        val cveIds = LinkedHashSet<String>()
        for (stored in loadAllInventories()) {
            cveIds.addAll(scanner.matchedCveIds(stored.inventory))
        }
        val nvd = feedSync.syncNvdScores(cveIds).source(FeedSync.SOURCE_NVD)

        if (epoch.get() != started) return
        publish(started, FeedUpdateState.Running(FeedUpdateStep.SCAN))
        var scanError: String? = null
        try {
            for (profile in hosts.loadAll()) {
                if (epoch.get() != started) return
                rescanHost(profile.id, started)
            }
        } catch (error: Exception) {
            scanError = error.message ?: "Scan failed"
        }

        publish(
            started,
            FeedUpdateState.Idle(
                FeedUpdateReport(
                    finishedAt = clock(),
                    debian = debian,
                    kev = kev,
                    nvd = nvd,
                    scanError = scanError,
                ),
            ),
        )
    }

    private fun loadAllInventories(): List<dev.stackward.vuln.store.StoredInventory> {
        val out = ArrayList<dev.stackward.vuln.store.StoredInventory>()
        for (profile in hosts.loadAll()) {
            val stored = vulnStore.loadInventory(profile.id) ?: continue
            out.add(stored)
        }
        return out
    }

    private fun rescanHost(profileId: String, started: Int) {
        if (!stillWritable(started, profileId)) return
        val stored = vulnStore.loadInventory(profileId) ?: return
        val result = scanner.scan(stored.inventory, stored.savedAt)
        val json = FindingsJson.toJson(result)
        saveIfCurrent(started, profileId) { vulnStore.saveFindings(profileId, json) }
    }

    /** Runs [save] only if no wipe has started and the host still exists; returns whether it ran. */
    private fun saveIfCurrent(started: Int, profileId: String, save: () -> Unit): Boolean =
        synchronized(stateLock) {
            if (!stillWritable(started, profileId)) return false
            save()
            true
        }

    private fun stillWritable(started: Int, profileId: String): Boolean =
        epoch.get() == started && hosts.exists(profileId)
}
