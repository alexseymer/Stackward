package dev.stackward.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackward.ui.theme.DcConfirmDialog
import dev.stackward.ui.theme.DcDesign
import dev.stackward.ui.theme.LocalDcPalette
import dev.stackward.R
import dev.stackward.ui.components.FigmaIssueCard
import dev.stackward.ui.security.BiometricGate
import dev.stackward.ui.theme.StackwardScreenScaffold
import dev.stackward.util.findFragmentActivity
import dev.stackward.check.coverageGapList
import dev.stackward.check.issuesIgnoringServices
import dev.stackward.check.serviceUnitName
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostDetailScreen(
    viewModel: HostDetailViewModel,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val gate = remember(context) { BiometricGate(context.findFragmentActivity()) }
    val dc = LocalDcPalette.current
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showDeleteConfirm) {
        val hostLabel = uiState.profile?.let { profile ->
            HostLabels.sshCli(profile, uiState.result?.hostname)
        }.orEmpty()
        DcConfirmDialog(
            title = stringResource(R.string.detail_delete_title),
            body = stringResource(R.string.detail_delete_body, hostLabel),
            confirmLabel = stringResource(R.string.detail_delete_confirm),
            cancelLabel = stringResource(R.string.action_cancel),
            destructiveConfirm = true,
            onConfirm = {
                showDeleteConfirm = false
                viewModel.deleteHost(onDeleted)
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    if (uiState.showMeteredConfirm) {
        MeteredDownloadDialog(
            onConfirm = viewModel::confirmMeteredDownload,
            onDismiss = viewModel::dismissMeteredConfirm,
        )
    }

    StackwardScreenScaffold(
        title = {
            Text(
                uiState.profile?.let { HostLabels.sshCli(it, uiState.result?.hostname) }
                    ?: stringResource(R.string.host_default_title),
                fontSize = DcDesign.TitleBarFontSize,
                fontWeight = DcDesign.TitleBarFontWeight,
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
        },
        actions = {
            if (uiState.isChecking) {
                CircularProgressIndicator(modifier = Modifier.padding(end = 16.dp))
            } else {
                IconButton(onClick = { viewModel.checkNow(gate) }) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.cd_check_now))
                }
                if (uiState.profile != null) {
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.cd_delete_host),
                            tint = dc.errorText,
                        )
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            // The health part is short, so it is one item; the CVE list below can be very long.
            item(key = "health") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    uiState.profile?.let { profile ->
                        HostLabels.connectionEndpoint(profile, uiState.result?.hostname)?.let { endpoint ->
                            Text(
                                endpoint,
                                fontSize = 14.sp,
                                lineHeight = 21.sp,
                                color = dc.onSurfaceMuted,
                            )
                        }
                    }
                    uiState.lastCheckedAt?.let {
                        Text(
                            stringResource(R.string.detail_last_checked, DateFormat.getDateTimeInstance().format(Date(it))),
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            color = dc.onSurfaceMuted,
                        )
                    }
                    uiState.result?.let { HostSystemInfoCard(result = it) }
                    uiState.error?.let { error ->
                        Text(
                            stringResource(R.string.detail_check_failed, error),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        OutlinedButton(onClick = { viewModel.checkNow(gate) }, enabled = !uiState.isChecking) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }

                    val result = uiState.result
                    if (result == null) {
                        Text(
                            stringResource(R.string.detail_no_results),
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    } else {
                        val visibleIssues = result.issuesIgnoringServices(uiState.ignoredServiceUnits)
                        HostBriefingSection(
                            result = result,
                            visibleIssues = visibleIssues,
                            ignoredServiceUnits = uiState.ignoredServiceUnits,
                            resultStamp = result.timestamp,
                        )
                        Text(
                            stringResource(R.string.detail_issues_title, visibleIssues.size),
                            fontSize = DcDesign.DetailIssuesTitleSize,
                            fontWeight = DcDesign.DetailIssuesTitleWeight,
                            lineHeight = 23.4.sp,
                            color = dc.onSurface,
                        )
                        if (visibleIssues.isEmpty()) {
                            Text(stringResource(if (result.coverageGapList().isEmpty()) R.string.detail_none_clean else R.string.detail_none_partial))
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                visibleIssues.forEach { issue ->
                                    val unit = issue.serviceUnitName()
                                    FigmaIssueCard(
                                        issue = issue,
                                        onIgnoreService = unit?.let { u -> { viewModel.ignoreFailedService(u) } },
                                    )
                                }
                            }
                        }
                        if (uiState.ignoredServiceUnits.isNotEmpty()) {
                            Text(
                                stringResource(R.string.detail_ignored_services_title, uiState.ignoredServiceUnits.size),
                                style = MaterialTheme.typography.titleSmall,
                                color = dc.onSurfaceLabel,
                                modifier = Modifier.padding(top = 20.dp),
                            )
                            Text(
                                stringResource(R.string.detail_ignored_services_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = dc.onSurfaceMuted,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                uiState.ignoredServiceUnits.sorted().forEach { unit ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(unit, style = MaterialTheme.typography.bodyMedium, color = dc.onSurfaceMuted)
                                        TextButton(onClick = { viewModel.unignoreFailedService(unit) }) {
                                            Text(stringResource(R.string.action_unignore_service), color = dc.primary)
                                        }
                                    }
                                }
                            }
                        }

                        val gaps = result.coverageGapList()
                        if (gaps.isNotEmpty()) {
                            Text(
                                stringResource(R.string.detail_blind_spots),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                            )
                            gaps.forEach { gap ->
                                Text("• " + UiText.gap(LocalContext.current, gap), color = MaterialTheme.colorScheme.tertiary)
                            }
                            Text(
                                stringResource(R.string.detail_blind_spots_explainer),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }

            vulnSection(
                hasInventory = uiState.hasInventory,
                scan = uiState.scan,
                filter = uiState.findingFilter,
                isUpdatingInventory = uiState.isUpdatingInventory,
                inventoryError = uiState.inventoryError,
                feedUpdate = uiState.feedUpdate,
                onUpdateInventory = { viewModel.updateInventory(gate) },
                onUpdateFeeds = viewModel::requestFeedUpdate,
                onFilter = viewModel::setFindingFilter,
            )
        }
    }
}
