package dev.stackward.ui.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.stackward.R
import dev.stackward.StackwardApplication
import dev.stackward.ui.security.BiometricGate
import dev.stackward.ui.security.prepareHostUnlock
import dev.stackward.check.CheckRunResult
import dev.stackward.check.HostHealth
import dev.stackward.check.HostHealthMapper
import dev.stackward.check.IssueSeverity
import dev.stackward.check.coverageGaps
import dev.stackward.check.hasSecurityUpdateNotice
import dev.stackward.check.issuesIgnoringServices
import dev.stackward.check.maxSeverityOrNull
import dev.stackward.check.withoutSecurityUpdateNotice
import dev.stackward.di.removeProvisionedHost
import dev.stackward.onboarding.ServerProfile
import dev.stackward.vuln.DashboardCveSummary
import dev.stackward.vuln.FeedUpdateState
import dev.stackward.vuln.InventoryUpdateResult
import dev.stackward.vuln.VulnDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HostSummary(
    val profile: ServerProfile,
    /** `hostname` from the last successful check.sh run, if any. */
    val remoteHostname: String? = null,
    val lastCheckedAt: Long?,
    val issueCount: Int,
    val maxSeverity: IssueSeverity?,
    val blindSpots: Int = 0,
    val lastFailureAt: Long? = null,
    val lastFailureMessage: String? = null,
    val isChecking: Boolean = false,
    val error: String? = null,
    val cve: DashboardCveSummary = VulnDisplay.dashboardSummary(hasInventory = false, result = null),
    /** True when the last check reported pending apt security updates. */
    val securityUpdates: Boolean = false,
) {
    val updatesNeeded: Boolean get() = securityUpdates || cve.hasProblem
    val health: HostHealth
        get() = HostHealthMapper.health(
            lastCheckedAt,
            lastFailureAt,
            issueCount,
            System.currentTimeMillis(),
            updatesNeeded,
        )
}

data class DashboardUiState(
    val hosts: List<HostSummary> = emptyList(),
    val isCheckingAll: Boolean = false,
    val batchResult: BatchResult? = null,
    val isUpdatingInventories: Boolean = false,
    val inventoryBatch: BatchResult? = null,
    /** Shown above the list, e.g. when the unlock was cancelled. */
    val notice: String? = null,
)

/** Outcome of the last "Check all hosts". */
data class BatchResult(val total: Int, val failed: Int)

class DashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StackwardApplication).container

    private fun str(@androidx.annotation.StringRes id: Int): String = getApplication<Application>().getString(id)

    private suspend fun unlock(gate: BiometricGate): Boolean {
        val notice = prepareHostUnlock(
            container = container,
            gate = gate,
            appUnlock = container.appUnlock,
            keyManager = container.keyManager,
            str = ::str,
        )
        _uiState.update { it.copy(notice = notice) }
        return notice == null
    }

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        refresh()
        viewModelScope.launch {
            container.vulnService.feedUpdateState.collect { state ->
                if (state is FeedUpdateState.Idle && state.lastReport != null) {
                    refresh()
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val hosts = withContext(Dispatchers.IO) {
                container.profileRepository.loadAll().map(::summaryFor)
            }
            _uiState.update { it.copy(hosts = hosts) }
        }
    }

    fun deleteHost(profileId: String) {
        val profile = _uiState.value.hosts.find { it.profile.id == profileId }?.profile
            ?: container.profileRepository.loadAll().find { it.id == profileId }
            ?: return
        container.removeProvisionedHost(profile)
        refresh()
    }

    fun checkNow(profileId: String, gate: BiometricGate) {
        viewModelScope.launch {
            if (unlock(gate)) runCheck(profileId, gate)
        }
    }

    /**
     * Checks every host one after another and reports a per-host outcome. Sequential on
     * purpose: each host is its own SSH session (PRD Q1 is still open on whether one
     * biometric confirmation could cover the batch).
     */
    fun checkAll(gate: BiometricGate) {
        if (_uiState.value.isCheckingAll || _uiState.value.isUpdatingInventories) return
        viewModelScope.launch {
            // ONE fingerprint (or password) opens the key for the whole batch (PRD Q1).
            if (!unlock(gate)) return@launch
            if (_uiState.value.isCheckingAll || _uiState.value.isUpdatingInventories) return@launch
            _uiState.update { it.copy(isCheckingAll = true, batchResult = null, inventoryBatch = null) }
            val ids = _uiState.value.hosts.map { it.profile.id }
            val failed = ids.filterNot { runCheck(it, gate) }
            _uiState.update {
                it.copy(
                    isCheckingAll = false,
                    batchResult = BatchResult(total = ids.size, failed = failed.size),
                )
            }
        }
    }

    /**
     * Updates every host's package inventory one after another. One unlock covers the
     * batch; a failed host does not stop the rest. Does not run a health check and does
     * not download vulnerability feeds.
     */
    fun updateAllInventories(gate: BiometricGate) {
        if (_uiState.value.isUpdatingInventories || _uiState.value.isCheckingAll) return
        viewModelScope.launch {
            if (!unlock(gate)) return@launch
            if (_uiState.value.isUpdatingInventories || _uiState.value.isCheckingAll) return@launch
            _uiState.update {
                it.copy(isUpdatingInventories = true, inventoryBatch = null, batchResult = null)
            }
            val ids = _uiState.value.hosts.map { it.profile.id }
            var failed = 0
            var cancelled = false
            for (id in ids) {
                if (cancelled) {
                    if (_uiState.value.hosts.none { it.profile.id == id }) continue
                    failed++
                    continue
                }
                val host = _uiState.value.hosts.find { it.profile.id == id }
                if (host == null) continue
                when (updateInventoryForHost(host.profile, gate)) {
                    InventoryHostOutcome.SUCCESS -> Unit
                    InventoryHostOutcome.FAILED -> failed++
                    InventoryHostOutcome.CANCELLED -> {
                        failed++
                        cancelled = true
                    }
                    InventoryHostOutcome.SKIPPED -> Unit
                }
            }
            _uiState.update {
                it.copy(
                    isUpdatingInventories = false,
                    inventoryBatch = BatchResult(total = ids.size, failed = failed),
                )
            }
        }
    }

    private enum class InventoryHostOutcome { SUCCESS, FAILED, CANCELLED, SKIPPED }

    private suspend fun updateInventoryForHost(
        profile: ServerProfile,
        gate: BiometricGate,
    ): InventoryHostOutcome {
        if (_uiState.value.hosts.none { it.profile.id == profile.id }) {
            return InventoryHostOutcome.SKIPPED
        }
        // Like a check: an error from an earlier attempt does not outlive a new one.
        updateHost(profile.id) { it.copy(error = null) }
        val outcome = if (!unlock(gate)) {
            val message = _uiState.value.notice ?: str(R.string.unlock_cancelled)
            updateHost(profile.id) { it.copy(error = message) }
            InventoryHostOutcome.CANCELLED
        } else {
            when (val result = container.vulnService.updateInventory(profile)) {
                is InventoryUpdateResult.Success -> InventoryHostOutcome.SUCCESS
                is InventoryUpdateResult.Failure -> {
                    updateHost(profile.id) { it.copy(error = result.message) }
                    InventoryHostOutcome.FAILED
                }
                is InventoryUpdateResult.Locked -> {
                    updateHost(profile.id) { it.copy(error = str(R.string.msg_key_locked)) }
                    InventoryHostOutcome.FAILED
                }
            }
        }
        if (_uiState.value.hosts.none { it.profile.id == profile.id }) {
            return InventoryHostOutcome.SKIPPED
        }
        val cve = withContext(Dispatchers.IO) {
            VulnDisplay.dashboardSummary(
                hasInventory = container.vulnService.hasInventory(profile.id),
                result = container.vulnService.loadResult(profile.id),
            )
        }
        updateHost(profile.id) { it.copy(cve = cve) }
        return outcome
    }

    /** Runs one check and updates that host's row. Returns true when the check completed. */
    private suspend fun runCheck(profileId: String, gate: BiometricGate): Boolean {
        val profile = _uiState.value.hosts.find { it.profile.id == profileId }?.profile ?: return false
        updateHost(profileId) { it.copy(isChecking = true, error = null) }
        // If the unlock window ran out mid-batch this asks again; otherwise it is a no-op.
        if (!unlock(gate)) {
            updateHost(profileId) { it.copy(isChecking = false, error = _uiState.value.notice ?: str(R.string.unlock_cancelled)) }
            return false
        }
        return when (val outcome = container.checkScriptRunner.run(profile)) {
            is CheckRunResult.Locked -> {
                updateHost(profileId) { it.copy(isChecking = false, error = str(R.string.unlock_cancelled)) }
                false
            }
            is CheckRunResult.Success -> {
                container.checkResultStore.save(profileId, outcome.result)
                val visible = outcome.result.issuesIgnoringServices(
                    container.ignoredServicesRepository.getIgnored(profileId),
                )
                val counted = visible.withoutSecurityUpdateNotice()
                val reportedHost = outcome.result.hostname?.trim()?.takeIf { it.isNotEmpty() }
                updateHost(profileId) {
                    it.copy(
                        isChecking = false,
                        error = null,
                        remoteHostname = reportedHost,
                        lastCheckedAt = container.checkResultStore.getLastCheckedAt(profileId),
                        issueCount = counted.size,
                        maxSeverity = counted.maxSeverityOrNull(),
                        blindSpots = outcome.result.coverageGaps().size,
                        lastFailureAt = null,
                        lastFailureMessage = null,
                        securityUpdates = visible.hasSecurityUpdateNotice(),
                    )
                }
                true
            }
            is CheckRunResult.Failure -> {
                container.checkResultStore.saveFailure(profileId, outcome.message)
                updateHost(profileId) {
                    it.copy(
                        isChecking = false,
                        error = outcome.message,
                        lastFailureAt = container.checkResultStore.getLastFailureAt(profileId),
                        lastFailureMessage = outcome.message,
                    )
                }
                false
            }
        }
    }

    private fun updateHost(profileId: String, transform: (HostSummary) -> HostSummary) {
        _uiState.update { state ->
            state.copy(
                hosts = state.hosts.map { host ->
                    if (host.profile.id == profileId) transform(host) else host
                },
            )
        }
    }

    private fun summaryFor(profile: ServerProfile): HostSummary {
        val result = container.checkResultStore.load(profile.id)
        val visible = result?.issuesIgnoringServices(container.ignoredServicesRepository.getIgnored(profile.id))
        val counted = visible?.withoutSecurityUpdateNotice()
        return HostSummary(
            profile = profile,
            remoteHostname = result?.hostname?.trim()?.takeIf { it.isNotEmpty() },
            lastCheckedAt = container.checkResultStore.getLastCheckedAt(profile.id),
            issueCount = counted?.size ?: 0,
            maxSeverity = counted?.maxSeverityOrNull(),
            blindSpots = result?.coverageGaps()?.size ?: 0,
            lastFailureAt = container.checkResultStore.getLastFailureAt(profile.id),
            lastFailureMessage = container.checkResultStore.getLastFailureMessage(profile.id),
            cve = VulnDisplay.dashboardSummary(
                hasInventory = container.vulnService.hasInventory(profile.id),
                result = container.vulnService.loadResult(profile.id),
            ),
            securityUpdates = visible?.hasSecurityUpdateNotice() ?: false,
        )
    }
}
