package dev.stackward.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.stackward.R
import dev.stackward.ui.security.BiometricGate
import dev.stackward.ui.theme.DcCard
import dev.stackward.ui.theme.DcConfirmDialog
import dev.stackward.ui.theme.DcDangerButton
import dev.stackward.ui.theme.DcDangerCard
import dev.stackward.ui.theme.DcDangerOutlinedButton
import dev.stackward.ui.theme.DcDesign
import dev.stackward.ui.theme.DcLabeledValue
import dev.stackward.ui.theme.DcOutlinedButton
import dev.stackward.ui.theme.LocalDcPalette
import dev.stackward.ui.theme.StackwardColor
import dev.stackward.ui.theme.StackwardScreenScaffold
import dev.stackward.util.findFragmentActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onPanicRevoked: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val dc = LocalDcPalette.current
    val biometricGate = remember(context) {
        BiometricGate(context.findFragmentActivity())
    }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportAuditLog(uri)
        }
    }
    val panicExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val content = viewModel.consumePendingAuditExport()
        if (uri != null && content != null) {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(content.toByteArray())
            }
        }
    }

    if (uiState.showRotateConfirm) {
        DcConfirmDialog(
            title = stringResource(R.string.settings_rotate_title),
            body = stringResource(R.string.settings_rotate_body),
            confirmLabel = stringResource(R.string.settings_rotate_confirm),
            cancelLabel = stringResource(R.string.action_cancel),
            onConfirm = {
                viewModel.dismissRotateConfirm()
                viewModel.launchRotateWithBiometric(biometricGate)
            },
            onDismiss = viewModel::dismissRotateConfirm,
        )
    }

    if (uiState.showPanicConfirm) {
        DcConfirmDialog(
            title = stringResource(R.string.settings_panic_title),
            body = stringResource(R.string.settings_panic_body),
            confirmLabel = stringResource(R.string.settings_panic_confirm),
            cancelLabel = stringResource(R.string.action_cancel),
            destructiveConfirm = true,
            onConfirm = {
                viewModel.dismissPanicConfirm()
                viewModel.launchPanicWithBiometric(biometricGate)
            },
            onDismiss = viewModel::dismissPanicConfirm,
        )
    }

    uiState.panicResult?.let { remaining ->
        val failure = uiState.error
        val body = when {
            failure != null -> failure
            remaining.isEmpty() -> stringResource(R.string.panic_result_all_removed)
            else -> stringResource(R.string.panic_result_remaining, remaining.joinToString("\n"))
        }
        PanicResultDialog(
            title = stringResource(R.string.panic_result_title),
            body = body,
            okLabel = stringResource(R.string.panic_result_ok),
            onOk = {
                viewModel.dismissPanicResult()
                onPanicRevoked()
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                panicExportLauncher.launch("stackward-audit-$stamp.json")
            },
        )
    }

    StackwardScreenScaffold(
        title = {
            Text(
                stringResource(R.string.settings_title),
                fontSize = DcDesign.TitleBarFontSize,
                fontWeight = DcDesign.TitleBarFontWeight,
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (uiState.isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            KeyProtectionCard(uiState = uiState)

            ConnectionCard(uiState = uiState)

            AuditCard(
                entryCount = uiState.auditEntryCount,
                onExport = {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                    exportLauncher.launch("stackward-audit-$stamp.json")
                },
            )

            SecurityActionsCard(
                onRotate = viewModel::requestRotateKey,
                onPanic = viewModel::requestPanicRevoke,
                enabled = !uiState.isBusy && uiState.profileHost != null,
            )

            uiState.statusMessage?.let { message ->
                Text(message, fontSize = 14.sp, color = dc.primary)
            }
            uiState.error?.let { error ->
                Text(error, fontSize = 14.sp, color = dc.errorText)
            }
        }
    }
}

@Composable
private fun PanicResultDialog(
    title: String,
    body: String,
    okLabel: String,
    onOk: () -> Unit,
) {
    val dc = LocalDcPalette.current
    Dialog(
        onDismissRequest = onOk,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = RoundedCornerShape(28.dp),
            color = dc.dialogSurface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = title,
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Medium,
                    color = dc.onSurface,
                )
                SelectionContainer {
                    Text(
                        text = body,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        color = dc.onSurface,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(
                        onClick = onOk,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text(okLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = dc.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyProtectionCard(uiState: SettingsUiState) {
    val dc = LocalDcPalette.current
    DcCard {
        Text(
            stringResource(R.string.settings_key_title),
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = dc.onSurface,
        )
        Text(
            text = if (uiState.sshKeyUsesFingerprint) {
                stringResource(R.string.settings_key_fingerprint)
            } else {
                stringResource(R.string.settings_key_password)
            },
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = dc.onSurface,
        )
        if (!uiState.sshKeyUsesFingerprint && uiState.deviceSupportsFingerprintKey) {
            Text(
                stringResource(R.string.settings_key_password_fingerprint_available),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = dc.onSurfaceMuted,
            )
        }
        if (!uiState.sshKeyUsesFingerprint) {
            Text(
                stringResource(R.string.settings_key_password_hint),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = dc.onSurfaceMuted,
            )
        }
    }
}

@Composable
private fun ConnectionCard(uiState: SettingsUiState) {
    val dc = LocalDcPalette.current
    DcCard {
        Text(
            stringResource(R.string.settings_connection_title),
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = dc.onSurface,
        )
        if (uiState.profileHost == null) {
            Text(
                stringResource(R.string.settings_no_server),
                fontSize = 15.sp,
                color = dc.onSurfaceMuted,
            )
            return@DcCard
        }
        DcLabeledValue(
            label = stringResource(R.string.onb_host),
            value = "${uiState.profileHost}:${uiState.profilePort}",
        )
        uiState.jumpHost?.let { jump ->
            DcLabeledValue(
                label = stringResource(R.string.onb_jump_host),
                value = jump,
            )
        }
        uiState.lastSuccessLabel?.let {
            Text(
                stringResource(R.string.settings_last_success, it),
                fontSize = 14.sp,
                color = dc.onSurface,
            )
        }
        uiState.lastFailureLabel?.let {
            Text(
                stringResource(R.string.settings_last_failure, it),
                fontSize = 14.sp,
                color = dc.onSurface,
            )
        }
        uiState.lastError?.let {
            Text(
                stringResource(R.string.settings_last_error, it),
                fontSize = 14.sp,
                color = dc.errorText,
            )
        }
        Text(
            stringResource(R.string.settings_retry_note),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = dc.onSurfaceMuted,
        )
    }
}

@Composable
private fun AuditCard(
    entryCount: Int,
    onExport: () -> Unit,
) {
    val dc = LocalDcPalette.current
    DcCard {
        Text(
            stringResource(R.string.settings_audit_title),
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = dc.onSurface,
        )
        Text(
            LocalContext.current.resources.getQuantityString(R.plurals.settings_audit_entries, entryCount, entryCount),
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = dc.onSurface,
        )
        DcOutlinedButton(onClick = onExport) {
            Text(stringResource(R.string.settings_audit_export), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SecurityActionsCard(
    onRotate: () -> Unit,
    onPanic: () -> Unit,
    enabled: Boolean,
) {
    val dc = LocalDcPalette.current
    val dark = isSystemInDarkTheme()
    val bodyColor = if (dark) StackwardColor.ErrorOnDark else StackwardColor.OnErrorContainer
    DcDangerCard {
        Text(
            stringResource(R.string.settings_credentials_title),
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = dc.onSurface,
        )
        Text(
            stringResource(R.string.settings_rotate_body),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = bodyColor,
        )
        DcDangerOutlinedButton(onClick = onRotate, enabled = enabled) {
            Text(stringResource(R.string.settings_rotate_button), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        DcDangerButton(onClick = onPanic, enabled = enabled) {
            Text(stringResource(R.string.settings_panic_button), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}
