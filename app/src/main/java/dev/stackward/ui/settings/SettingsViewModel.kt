package dev.stackward.ui.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.stackward.R
import dev.stackward.StackwardApplication
import dev.stackward.security.KeyTargets
import dev.stackward.security.KeyUnlocker
import dev.stackward.security.RotationOutcome
import dev.stackward.ui.security.BiometricGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

data class SettingsUiState(
    val sshKeyUsesFingerprint: Boolean = false,
    val deviceSupportsFingerprintKey: Boolean = false,
    val profileHost: String? = null,
    val profilePort: Int? = null,
    val jumpHost: String? = null,
    val lastSuccessLabel: String? = null,
    val lastFailureLabel: String? = null,
    val lastError: String? = null,
    val auditEntryCount: Int = 0,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val error: String? = null,
    val showPanicConfirm: Boolean = false,
    val showRotateConfirm: Boolean = false,
    val pendingAuditExport: String? = null,
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StackwardApplication).container

    private fun str(@androidx.annotation.StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var selectedProfileId: String? = null

    fun refresh(profileId: String? = selectedProfileId) {
        val profiles = container.profileRepository.loadAll()
        val profile = profileId?.let { id -> profiles.firstOrNull { it.id == id } }
            ?: profiles.firstOrNull()
        selectedProfileId = profile?.id
        val dateFormat = DateFormat.getDateTimeInstance()
        val lastSuccess = profile?.let { container.connectionHealth.getLastSuccessAt(it.id) }
        val lastFailure = profile?.let { container.connectionHealth.getLastFailureAt(it.id) }

        val keys = container.keyManager
        val activeAlias = container.securitySettings.getActiveKeyAlias()
        _uiState.update {
            it.copy(
                sshKeyUsesFingerprint = keys.hasKeypair(activeAlias) && keys.usesHardwareKeystore(activeAlias),
                deviceSupportsFingerprintKey = keys.deviceSupportsFingerprintKey(),
                profileHost = profile?.host,
                profilePort = profile?.port,
                jumpHost = profile?.jumpHost,
                lastSuccessLabel = lastSuccess?.let { ts -> dateFormat.format(Date(ts)) },
                lastFailureLabel = lastFailure?.let { ts -> dateFormat.format(Date(ts)) },
                lastError = profile?.let { p -> container.connectionHealth.getLastError(p.id) },
                auditEntryCount = container.auditLogRepository.loadAll().size,
                error = null,
            )
        }
    }

    private fun requireSelectedProfile() =
        selectedProfileId?.let { id ->
            container.profileRepository.loadAll().firstOrNull { it.id == id }
        } ?: container.profileRepository.loadAll().firstOrNull()

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = null, error = null) }
    }

    fun requestRotateKey() {
        _uiState.update { it.copy(showRotateConfirm = true, error = null) }
    }

    fun dismissRotateConfirm() {
        _uiState.update { it.copy(showRotateConfirm = false) }
    }

    fun rotateKey(biometricGate: BiometricGate) {
        val targets = KeyTargets.from(container.profileRepository.loadAll())
        if (targets.isEmpty()) {
            _uiState.update { it.copy(error = str(R.string.msg_no_server)) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, showRotateConfirm = false, error = null) }
            var newKeyPassword: CharArray? = if (container.keyManager.needsPasswordForNewKey()) {
                container.appUnlock.askNewPassword() ?: run {
                    _uiState.update { it.copy(isBusy = false, error = str(R.string.unlock_cancelled)) }
                    return@launch
                }
            } else {
                null
            }
            val unlocker = KeyUnlocker { alias ->
                container.appUnlock.ensureUnlocked(
                    biometricGate,
                    title = str(R.string.bio_rotate_title),
                    subtitle = str(R.string.bio_rotate_subtitle),
                    alias = alias,
                )
            }
            try {
                val outcome = run {
                    while (true) {
                        try {
                            return@run container.keyRotationService.rotate(targets, newKeyPassword, unlocker)
                        } catch (_: dev.stackward.crypto.SoftwareKeyPasswordRequiredException) {
                            newKeyPassword?.fill('\u0000')
                            newKeyPassword = container.appUnlock.askNewPassword() ?: run {
                                _uiState.update { it.copy(isBusy = false, error = str(R.string.unlock_cancelled)) }
                                return@launch
                            }
                        }
                    }
                    @Suppress("UNREACHABLE_CODE")
                    error("unreachable")
                }
                when (outcome) {
                    is RotationOutcome.Rotated -> {
                        val message = if (outcome.oldKeyStillOn.isEmpty()) {
                            str(R.string.msg_rotation_done)
                        } else {
                            str(R.string.msg_rotation_done_leftover, outcome.oldKeyStillOn.joinToString(", "))
                        }
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                statusMessage = message,
                            )
                        }
                    }
                    is RotationOutcome.Aborted -> {
                        var error = if (outcome.cancelled) {
                            str(R.string.msg_rotation_cancelled)
                        } else if (outcome.failedHosts.isNotEmpty()) {
                            str(R.string.msg_rotation_aborted_hosts, outcome.failedHosts.joinToString(", "))
                        } else {
                            outcome.reason ?: str(R.string.msg_rotation_failed)
                        }
                        if (outcome.newKeyStillOn.isNotEmpty()) {
                            error += " " + str(
                                R.string.msg_rotation_new_key_leftover,
                                outcome.newKeyStillOn.joinToString(", "),
                            )
                        }
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                error = error,
                            )
                        }
                    }
                }
                refresh()
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        error = error.message ?: str(R.string.msg_rotation_failed),
                    )
                }
            } finally {
                newKeyPassword?.fill('\u0000')
            }
        }
    }

    fun requestPanicRevoke() {
        _uiState.update { it.copy(showPanicConfirm = true, error = null) }
    }

    fun dismissPanicConfirm() {
        _uiState.update { it.copy(showPanicConfirm = false) }
    }

    fun panicRevoke(onComplete: () -> Unit) {
        val profile = requireSelectedProfile()
        if (profile == null) {
            _uiState.update { it.copy(error = str(R.string.msg_no_server)) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, showPanicConfirm = false, error = null) }
            runCatching {
                container.panicRevokeService.revoke(profile)
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        pendingAuditExport = result.auditExport,
                        statusMessage = result.serverMessage,
                    )
                }
                onComplete()
            }.onFailure { error ->
                container.panicRevokeService.wipeLocalState()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        error = error.message ?: str(R.string.msg_panic_failed),
                    )
                }
                onComplete()
            }
        }
    }

    fun exportAuditLog(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(container.auditLogRepository.exportJson().toByteArray())
                    } ?: error(str(R.string.msg_export_no_destination))
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(isBusy = false, statusMessage = str(R.string.msg_export_done))
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        error = error.message ?: str(R.string.msg_export_failed),
                    )
                }
            }
        }
    }

    fun consumePendingAuditExport(): String? {
        val export = _uiState.value.pendingAuditExport
        _uiState.update { it.copy(pendingAuditExport = null) }
        return export
    }

    fun getAuditExportContent(): String {
        return container.auditLogRepository.exportJson()
    }

    fun launchRotateWithBiometric(biometricGate: BiometricGate) {
        viewModelScope.launch {
            val authed = container.appUnlock.ensureUnlocked(biometricGate,
                title = str(R.string.bio_rotate_title),
                subtitle = str(R.string.bio_rotate_subtitle),
            )
            if (!authed) {
                _uiState.update { it.copy(error = str(R.string.msg_biometric_failed)) }
                return@launch
            }
            rotateKey(biometricGate)
        }
    }

    fun launchPanicWithBiometric(
        biometricGate: dev.stackward.ui.security.BiometricGate,
        onPanicRevoked: () -> Unit,
        onExportPrompt: () -> Unit,
    ) {
        viewModelScope.launch {
            val authed = container.appUnlock.ensureUnlocked(biometricGate,
                title = str(R.string.bio_panic_title),
                subtitle = str(R.string.bio_panic_subtitle),
            )
            if (!authed) {
                _uiState.update { it.copy(error = str(R.string.msg_biometric_failed)) }
                return@launch
            }
            panicRevoke {
                onPanicRevoked()
                onExportPrompt()
            }
        }
    }
}
