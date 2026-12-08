package dev.stackward.ui.security

import androidx.biometric.BiometricManager
import androidx.annotation.StringRes
import dev.stackward.R

object BiometricDiagnostics {

  fun strongStatus(manager: BiometricManager): Int =
    manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)

  @StringRes
  fun unavailableMessageRes(status: Int): Int = when (status) {
    BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> R.string.bio_err_none_enrolled
    BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> R.string.bio_err_hw_unavailable
    BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> R.string.bio_err_no_hardware
    BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> R.string.bio_err_security_update
    BiometricManager.BIOMETRIC_STATUS_UNKNOWN -> R.string.bio_err_unknown
    else -> R.string.bio_err_unavailable
  }
}