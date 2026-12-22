package dev.stackward.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackward.R
import dev.stackward.ui.dashboard.MeteredDownloadDialog
import dev.stackward.ui.dashboard.formatFeedTime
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
import dev.stackward.vuln.FeedUpdateState
import dev.stackward.vuln.FeedUpdateStep
import dev.stackward.vuln.feed.SourceSync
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

    if (uiState.showMeteredConfirm) {
        MeteredDownloadDialog(
            onConfirm = viewModel::confirmMeteredDownload,
            onDismiss = viewModel::dismissMeteredConfirm,
        )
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
                viewModel.launchPanicWithBiometric(biometricGate, onPanicRevoked) {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                    panicExportLauncher.launch("stackward-audit-$stamp.json")
                }
            },
            onDismiss = viewModel::dismissPanicConfirm,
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

            VulnerabilityDataCard(
                feedUpdate = uiState.feedUpdate,
                lastSyncedAt = uiState.lastFeedSyncAt,
                onUpdate = viewModel::requestFeedUpdate,
            )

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
private fun VulnerabilityDataCard(
    feedUpdate: FeedUpdateState,
    lastSyncedAt: Long?,
    onUpdate: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.settings_vuln_title), style = MaterialTheme.typography.titleSmall)
            when (feedUpdate) {
                is FeedUpdateState.Running -> {
                    val step = when (feedUpdate.step) {
                        FeedUpdateStep.DEBIAN -> R.string.vuln_feed_step_debian
                        FeedUpdateStep.KEV -> R.string.vuln_feed_step_kev
                        FeedUpdateStep.NVD -> R.string.vuln_feed_step_nvd
                        FeedUpdateStep.SCAN -> R.string.vuln_feed_step_scan
                    }
                    Text(stringResource(step), style = MaterialTheme.typography.bodySmall)
                }
                is FeedUpdateState.Idle -> {
                    val report = feedUpdate.lastReport
                    // The stored sync time, not the report time: a failed update is not an update.
                    Text(
                        if (lastSyncedAt == null) {
                            stringResource(R.string.settings_vuln_never)
                        } else {
                            stringResource(R.string.settings_vuln_last, formatFeedTime(lastSyncedAt))
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (report != null) {
                        if (report.needsInventory) {
                            Text(
                                stringResource(R.string.vuln_needs_inventory),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        SourceLine(stringResource(R.string.settings_vuln_source_debian), report.debian)
                        SourceLine(stringResource(R.string.settings_vuln_source_kev), report.kev)
                        SourceLine(stringResource(R.string.settings_vuln_source_nvd), report.nvd)
                        report.scanError?.let { error ->
                            Text(
                                stringResource(R.string.settings_vuln_scan_error, error),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            Button(
                onClick = onUpdate,
                enabled = feedUpdate !is FeedUpdateState.Running,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.vuln_update_feeds))
            }
        }
    }
}

@Composable
private fun SourceLine(label: String, source: SourceSync?) {
    if (source == null) return
    val text = if (source.success) {
        LocalContext.current.resources.getQuantityString(
            R.plurals.settings_vuln_source_ok,
            source.recordCount,
            label,
            source.recordCount,
        )
    } else {
        stringResource(R.string.settings_vuln_source_fail, label, source.error ?: "")
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (source.success) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
    )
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
