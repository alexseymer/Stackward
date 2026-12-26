package dev.stackward.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackward.R
import dev.stackward.ui.security.BiometricGate
import dev.stackward.util.findFragmentActivity
import dev.stackward.ui.theme.DcDesign
import dev.stackward.ui.theme.LocalDcPalette
import dev.stackward.ui.theme.StackwardPrimaryFab
import dev.stackward.ui.theme.DcConfirmDialog
import dev.stackward.ui.theme.StackwardScreenScaffold
import dev.stackward.ui.theme.hostHealthColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenHost: (String) -> Unit,
    onAddHost: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val gate = remember(context) { BiometricGate(context.findFragmentActivity()) }
    val dc = LocalDcPalette.current
    var pendingDelete by remember { mutableStateOf<HostSummary?>(null) }

    pendingDelete?.let { target ->
        val label = HostLabels.sshCli(target.profile, target.remoteHostname)
        DcConfirmDialog(
            title = stringResource(R.string.detail_delete_title),
            body = stringResource(R.string.detail_delete_body, label),
            confirmLabel = stringResource(R.string.detail_delete_confirm),
            cancelLabel = stringResource(R.string.action_cancel),
            destructiveConfirm = true,
            onConfirm = {
                viewModel.deleteHost(target.profile.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }

    StackwardScreenScaffold(
        title = {
            Text(
                stringResource(R.string.app_name),
                fontSize = DcDesign.TitleBarFontSize,
                fontWeight = DcDesign.TitleBarFontWeight,
            )
        },
        actions = {
            if (uiState.isCheckingAll) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            } else if (uiState.hosts.isNotEmpty() && !uiState.isUpdatingInventories) {
                IconButton(onClick = { viewModel.checkAll(gate) }) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.cd_check_all))
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.cd_settings))
            }
        },
        floatingActionButton = {
            StackwardPrimaryFab(onClick = onAddHost) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_add_host))
            }
        },
    ) { padding ->
        if (uiState.hosts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.dashboard_empty),
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    color = dc.onSurfaceMuted,
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                item {
                    if (uiState.isUpdatingInventories) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp))
                            Text(
                                stringResource(R.string.inventory_batch_running),
                                color = dc.primary,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    } else {
                        TextButton(
                            onClick = { viewModel.updateAllInventories(gate) },
                            enabled = !uiState.isCheckingAll,
                        ) {
                            Text(
                                stringResource(R.string.action_update_all_inventories),
                                color = dc.primary,
                            )
                        }
                    }
                }
                uiState.notice?.let { notice ->
                    item {
                        Text(
                            notice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                }
                uiState.batchResult?.let { batch ->
                    item {
                        Text(
                            UiText.batchMessage(LocalContext.current, batch.total, batch.failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                }
                uiState.inventoryBatch?.let { batch ->
                    item {
                        Text(
                            UiText.inventoryBatchMessage(LocalContext.current, batch.total, batch.failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                }
                item { HorizontalDivider(color = dc.divider) }
                items(uiState.hosts, key = { it.profile.id }) { host ->
                    SwipeableHostRow(
                        host = host,
                        onClick = { onOpenHost(host.profile.id) },
                        onCheckNow = { viewModel.checkNow(host.profile.id, gate) },
                        onDeleteRequest = { pendingDelete = host },
                    )
                    HorizontalDivider(color = dc.divider)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableHostRow(
    host: HostSummary,
    onClick: () -> Unit,
    onCheckNow: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    val dc = LocalDcPalette.current
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onDeleteRequest()
                false
            } else {
                false
            }
        },
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            if (dismissState.targetValue == SwipeToDismissBoxValue.EndToStart || dismissState.progress > 0.05f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(dc.errorText)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.cd_delete_host),
                        tint = androidx.compose.ui.graphics.Color.White,
                    )
                }
            }
        },
        content = {
            HostListRow(
                host = host,
                onClick = onClick,
                onCheckNow = onCheckNow,
                onLongPress = onDeleteRequest,
            )
        },
    )
}

/** Flat list row per `11-dash-list.dc.html`. */
@Composable
private fun HostListRow(
    host: HostSummary,
    onClick: () -> Unit,
    onCheckNow: () -> Unit,
    onLongPress: () -> Unit,
) {
    val healthName = UiText.healthName(LocalContext.current, host.health)
    val dc = LocalDcPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = DcDesign.RowMinHeight)
            .background(dc.rowBackground)
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (host.isChecking) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp))
        } else {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .background(color = hostHealthColor(host.health, host.maxSeverity), shape = CircleShape)
                    .semantics { contentDescription = healthName },
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = HostLabels.sshCli(host.profile, host.remoteHostname),
                fontSize = DcDesign.HostTitleSize,
                fontWeight = DcDesign.HostTitleWeight,
                color = dc.onSurface,
                modifier = Modifier.fillMaxWidth(),
            )
            HostLabels.connectionEndpoint(host.profile, host.remoteHostname)?.let { endpoint ->
                Text(
                    text = endpoint,
                    fontSize = DcDesign.StatusLineSize,
                    lineHeight = 18.2.sp,
                    color = dc.onSurfaceMuted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                )
            }
            Text(
                text = UiText.statusLabel(LocalContext.current, host),
                fontSize = DcDesign.StatusLineSize,
                lineHeight = 18.2.sp,
                color = dc.onSurfaceMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
            host.error?.let { error ->
                Text(
                    text = error,
                    fontSize = DcDesign.StatusLineSize,
                    color = dc.errorText,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            CveSummaryLine(host)
        }
        if (host.isChecking) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
        } else {
            IconButton(onClick = onCheckNow) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.cd_check_now))
            }
        }
    }
}

@Composable
private fun CveSummaryLine(host: HostSummary) {
    val summary = host.cve
    val dc = LocalDcPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 2.dp),
    ) {
        val badge = summary.worstBand
        if (badge != null) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color = bandColor(badge), shape = CircleShape),
            )
        }
        Text(
            text = UiText.dashboardCveLine(LocalContext.current, summary),
            fontSize = DcDesign.StatusLineSize,
            lineHeight = 18.2.sp,
            color = if (summary.hasProblem) dc.errorText else dc.onSurfaceMuted,
            modifier = Modifier.padding(start = if (badge != null) 8.dp else 0.dp),
        )
    }
}
