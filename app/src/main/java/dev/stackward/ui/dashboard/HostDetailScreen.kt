package dev.stackward.ui.dashboard

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stackward.R
import dev.stackward.check.CheckIssue
import dev.stackward.ui.security.BiometricGate
import dev.stackward.util.findFragmentActivity
import dev.stackward.check.coverageGapList
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostDetailScreen(
    viewModel: HostDetailViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val gate = remember(context) { BiometricGate(context.findFragmentActivity()) }

    if (uiState.showMeteredConfirm) {
        MeteredDownloadDialog(
            onConfirm = viewModel::confirmMeteredDownload,
            onDismiss = viewModel::dismissMeteredConfirm,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(uiState.profile?.host ?: stringResource(R.string.host_default_title)) },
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
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            uiState.lastCheckedAt?.let {
                item(key = "last-checked") {
                    Text(
                        stringResource(R.string.detail_last_checked, DateFormat.getDateTimeInstance().format(Date(it))),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            uiState.error?.let { error ->
                item(key = "check-error") {
                    Column {
                        Text(
                            stringResource(R.string.detail_check_failed, error),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        OutlinedButton(onClick = { viewModel.checkNow(gate) }, enabled = !uiState.isChecking) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }

            val result = uiState.result
            if (result == null) {
                item(key = "no-results") {
                    Text(
                        stringResource(R.string.detail_no_results),
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            } else {
                item(key = "issues-title") {
                    Text(
                        stringResource(R.string.detail_issues_title, result.issues.size),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                }
                if (result.issues.isEmpty()) {
                    item(key = "issues-none") {
                        Text(stringResource(if (result.coverageGapList().isEmpty()) R.string.detail_none_clean else R.string.detail_none_partial))
                    }
                } else {
                    itemsIndexed(result.issues, key = { index, issue -> "issue-$index-${issue.type}" }) { _, issue ->
                        IssueRow(issue)
                    }
                }

                val gaps = result.coverageGapList()
                if (gaps.isNotEmpty()) {
                    item(key = "blind-title") {
                        Text(
                            stringResource(R.string.detail_blind_spots),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                        )
                    }
                    items(gaps, key = { gap -> gap.source + gap.denied }) { gap ->
                        Text("• " + UiText.gap(LocalContext.current, gap), color = MaterialTheme.colorScheme.tertiary)
                    }
                    item(key = "blind-explainer") {
                        Text(
                            stringResource(R.string.detail_blind_spots_explainer),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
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

@Composable
private fun RowCard(content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(modifier = Modifier.padding(12.dp), content = content)
    }
}

@Composable
private fun IssueRow(issue: CheckIssue) {
    RowCard {
        Text(
            "[${issue.severity.uppercase()}] ${issue.type}",
            style = MaterialTheme.typography.labelMedium,
        )
        Text(issue.message, style = MaterialTheme.typography.bodyMedium)
        issue.advice?.let { advice ->
            SelectionContainer {
                Text(
                    advice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
