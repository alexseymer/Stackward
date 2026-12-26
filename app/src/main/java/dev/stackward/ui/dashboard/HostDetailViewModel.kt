package dev.stackward.ui.dashboard

import android.app.Application
import android.net.ConnectivityManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.stackward.R
import dev.stackward.StackwardApplication
import dev.stackward.di.removeProvisionedHost
import dev.stackward.ui.security.BiometricGate
import dev.stackward.ui.security.humanizeCheckFailure
import dev.stackward.ui.security.prepareHostUnlock
import dev.stackward.check.CheckResult
import dev.stackward.check.CheckRunResult
import dev.stackward.onboarding.ServerProfile
import dev.stackward.vuln.FeedUpdateState
import dev.stackward.vuln.FindingFilter
import dev.stackward.vuln.InventoryUpdateResult
import dev.stackward.vuln.scan.ScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HostDetailUiState(
    val profile: ServerProfile? = null,
    val result: CheckResult? = null,
    val ignoredServiceUnits: Set<String> = emptySet(),
    val lastCheckedAt: Long? = null,
    val isChecking: Boolean = false,
    val error: String? = null,
    val scan: ScanResult? = null,
    /** Null until the encrypted store has been read, so the screen does not claim "no inventory" early. */
    val hasInventory: Boolean? = null,
    val isUpdatingInventory: Boolean = false,
    val inventoryError: String? = null,
    val feedUpdate: FeedUpdateState = FeedUpdateState.Idle(null),
    val findingFilter: FindingFilter = FindingFilter.ALL,
    val showMeteredConfirm: Boolean = false,
)

/** Runs and shows a read-only check for one host. Nothing here changes the host (PRD D5). */
class HostDetailViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StackwardApplication).container

    private val _uiState = MutableStateFlow(HostDetailUiState())
    val uiState: StateFlow<HostDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            container.vulnService.feedUpdateState.collect { state ->
                _uiState.update { it.copy(feedUpdate = state) }
                if (state is FeedUpdateState.Idle) {
                    reloadScan()
                }
            }
        }
    }

    fun load(profileId: String) {
        val profile = container.profileRepository.loadAll().find { it.id == profileId }
        _uiState.update {
            it.copy(
                profile = profile,
                result = profile?.let { p -> container.checkResultStore.load(p.id) },
                ignoredServiceUnits = profile?.let { p -> container.ignoredServicesRepository.getIgnored(p.id) }
                    ?: emptySet(),
                lastCheckedAt = profile?.let { p -> container.checkResultStore.getLastCheckedAt(p.id) },
                error = profile?.let(::unresolvedFailure),
            )
        }
        viewModelScope.launch { reloadScan() }
    }

    fun setFindingFilter(filter: FindingFilter) {
        _uiState.update { it.copy(findingFilter = filter) }
    }

    fun ignoreFailedService(unit: String) {
        val profileId = _uiState.value.profile?.id ?: return
        container.ignoredServicesRepository.ignore(profileId, unit)
        _uiState.update {
            it.copy(ignoredServiceUnits = container.ignoredServicesRepository.getIgnored(profileId))
        }
    }

    fun unignoreFailedService(unit: String) {
        val profileId = _uiState.value.profile?.id ?: return
        container.ignoredServicesRepository.unignore(profileId, unit)
        _uiState.update {
            it.copy(ignoredServiceUnits = container.ignoredServicesRepository.getIgnored(profileId))
        }
    }

    /** Removes a configured host and its local cached state from this phone. */
    fun deleteHost(onDeleted: () -> Unit) {
        val profile = _uiState.value.profile ?: return
        container.removeProvisionedHost(profile)
        onDeleted()
    }

    /** The last failure message, unless a later successful check superseded it. */
    private fun unresolvedFailure(profile: ServerProfile): String? {
        val store = container.checkResultStore
        val failedAt = store.getLastFailureAt(profile.id) ?: return null
        val checkedAt = store.getLastCheckedAt(profile.id)
        return if (checkedAt == null || failedAt >= checkedAt) store.getLastFailureMessage(profile.id) else null
    }

    fun checkNow(gate: BiometricGate) {
        val profile = _uiState.value.profile ?: return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val unlockError = prepareHostUnlock(
                container = container,
                gate = gate,
                appUnlock = container.appUnlock,
                keyManager = container.keyManager,
                str = app::getString,
            )
            if (unlockError != null) {
                _uiState.update { it.copy(error = unlockError) }
                return@launch
            }
            _uiState.update { it.copy(isChecking = true, error = null) }
            when (val outcome = container.checkScriptRunner.run(profile)) {
                is CheckRunResult.Success -> {
                    container.checkResultStore.save(profile.id, outcome.result)
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            result = outcome.result,
                            lastCheckedAt = container.checkResultStore.getLastCheckedAt(profile.id),
                        )
                    }
                }
                is CheckRunResult.Locked -> {
                    _uiState.update { it.copy(isChecking = false, error = app.getString(R.string.msg_key_locked)) }
                }
                is CheckRunResult.Failure -> {
                    val message = humanizeCheckFailure(outcome.message, app::getString)
                    container.checkResultStore.saveFailure(profile.id, message)
                    _uiState.update { it.copy(isChecking = false, error = message) }
                }
            }
        }
    }

    fun updateInventory(gate: BiometricGate) {
        val profile = _uiState.value.profile ?: return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val unlockError = prepareHostUnlock(
                container = container,
                gate = gate,
                appUnlock = container.appUnlock,
                keyManager = container.keyManager,
                str = app::getString,
            )
            if (unlockError != null) {
                _uiState.update { it.copy(inventoryError = unlockError) }
                return@launch
            }
            _uiState.update { it.copy(isUpdatingInventory = true, inventoryError = null) }
            when (val outcome = container.vulnService.updateInventory(profile)) {
                is InventoryUpdateResult.Success -> {
                    _uiState.update { it.copy(isUpdatingInventory = false) }
                    reloadScan()
                }
                is InventoryUpdateResult.Locked -> {
                    _uiState.update {
                        it.copy(isUpdatingInventory = false, inventoryError = app.getString(R.string.msg_key_locked))
                    }
                }
                is InventoryUpdateResult.Failure -> {
                    _uiState.update { it.copy(isUpdatingInventory = false, inventoryError = outcome.message) }
                }
            }
        }
    }

    fun requestFeedUpdate() {
        if (isActiveNetworkMetered()) {
            _uiState.update { it.copy(showMeteredConfirm = true) }
            return
        }
        startFeedUpdate()
    }

    fun confirmMeteredDownload() {
        _uiState.update { it.copy(showMeteredConfirm = false) }
        startFeedUpdate()
    }

    fun dismissMeteredConfirm() {
        _uiState.update { it.copy(showMeteredConfirm = false) }
    }

    private fun startFeedUpdate() {
        viewModelScope.launch {
            try {
                container.vulnService.updateFeeds()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                // The service reports source failures in its StateFlow.
            }
            reloadScan()
        }
    }

    private suspend fun reloadScan() {
        val profileId = _uiState.value.profile?.id ?: return
        val loaded = withContext(Dispatchers.IO) {
            container.vulnService.hasInventory(profileId) to container.vulnService.loadResult(profileId)
        }
        _uiState.update { it.copy(hasInventory = loaded.first, scan = loaded.second) }
    }

    private fun isActiveNetworkMetered(): Boolean {
        val manager = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        return manager?.isActiveNetworkMetered ?: true
    }
}
