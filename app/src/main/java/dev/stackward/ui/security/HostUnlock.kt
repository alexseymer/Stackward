package dev.stackward.ui.security

import androidx.biometric.BiometricManager
import dev.stackward.crypto.AgentKeyManager
import dev.stackward.di.AppContainer
import dev.stackward.R
import dev.stackward.security.AppUnlock

/** Prepares the SSH key before a check or provisioning (biometric or key password). */
suspend fun prepareHostUnlock(
    container: AppContainer,
    gate: BiometricGate,
    appUnlock: AppUnlock,
    keyManager: AgentKeyManager,
    str: (Int) -> String,
): String? {
    val alias = container.securitySettings.getActiveKeyAlias()
    if (keyManager.isPasswordKey(alias)) {
        return if (
            appUnlock.ensureUnlocked(gate, str(R.string.unlock_title), str(R.string.unlock_subtitle))
        ) {
            null
        } else {
            str(R.string.unlock_cancelled_password)
        }
    }
    val bioStatus = gate.strongBiometricStatus()
    if (bioStatus != BiometricManager.BIOMETRIC_SUCCESS) {
        return str(BiometricDiagnostics.unavailableMessageRes(bioStatus))
    }
  return if (appUnlock.ensureUnlocked(gate, str(R.string.unlock_title), str(R.string.unlock_subtitle))) {
        if (keyManager.isUnlocked(alias)) null else str(R.string.msg_key_locked)
    } else {
        str(R.string.unlock_cancelled)
    }
}

fun humanizeCheckFailure(message: String?, str: (Int) -> String): String {
    if (message.isNullOrBlank()) return str(R.string.msg_check_failed_generic)
    if (message.contains("SSH key is locked", ignoreCase = true)) {
        return str(R.string.msg_key_locked)
    }
    return message
}