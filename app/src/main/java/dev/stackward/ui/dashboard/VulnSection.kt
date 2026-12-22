package dev.stackward.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import dev.stackward.R
import dev.stackward.check.HostHealthMapper
import dev.stackward.vuln.FeedUpdateState
import dev.stackward.vuln.FeedUpdateStep
import dev.stackward.vuln.FindingFilter
import dev.stackward.vuln.VulnDisplay
import dev.stackward.vuln.scan.Finding
import dev.stackward.vuln.scan.ScanNotice
import dev.stackward.vuln.scan.ScanResult
import dev.stackward.vuln.scan.ScanStatus
import dev.stackward.vuln.severity.SeverityBand
import java.text.DateFormat
import java.util.Date

internal val BandCritical = Color(0xFFC62828)
internal val BandHigh = Color(0xFFEF6C00)
internal val BandMedium = Color(0xFFF9A825)
internal val BandLow = Color(0xFF2E7D32)
internal val BandUnscored = Color(0xFF9E9E9E)

internal fun bandColor(band: SeverityBand): Color = when (band) {
    SeverityBand.CRITICAL -> BandCritical
    SeverityBand.HIGH -> BandHigh
    SeverityBand.MEDIUM -> BandMedium
    SeverityBand.LOW -> BandLow
    SeverityBand.UNSCORED -> BandUnscored
}

@Composable
internal fun bandLabel(band: SeverityBand): String = stringResource(
    when (band) {
        SeverityBand.CRITICAL -> R.string.vuln_band_critical
        SeverityBand.HIGH -> R.string.vuln_band_high
        SeverityBand.MEDIUM -> R.string.vuln_band_medium
        SeverityBand.LOW -> R.string.vuln_band_low
        SeverityBand.UNSCORED -> R.string.vuln_band_unscored
    },
)

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.vulnSection(
    hasInventory: Boolean?,
    scan: ScanResult?,
    filter: FindingFilter,
    isUpdatingInventory: Boolean,
    inventoryError: String?,
    feedUpdate: FeedUpdateState,
    onUpdateInventory: () -> Unit,
    onUpdateFeeds: () -> Unit,
    onFilter: (FindingFilter) -> Unit,
) {
    item(key = "vuln-header") {
        Column(modifier = Modifier.fillMaxWidth().padding(top = 24.dp)) {
            Text(
                stringResource(R.string.vuln_section_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onUpdateInventory, enabled = !isUpdatingInventory) {
                    Text(stringResource(R.string.vuln_update_inventory))
                }
                OutlinedButton(
                    onClick = onUpdateFeeds,
                    enabled = feedUpdate !is FeedUpdateState.Running,
                ) {
                    Text(stringResource(R.string.vuln_update_feeds))
                }
            }
            if (isUpdatingInventory) {
                Text(
                    stringResource(R.string.vuln_updating_inventory),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            inventoryError?.let { error ->
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            FeedUpdateStatus(feedUpdate)
        }
    }

    if (hasInventory == null) return
    if (!hasInventory) {
        item(key = "vuln-no-inventory") {
            Text(
                stringResource(R.string.vuln_no_inventory),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        return
    }

    if (scan == null) {
        item(key = "vuln-never-scanned") {
            Text(
                stringResource(R.string.vuln_never_scanned),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        return
    }

    item(key = "vuln-meta") {
        ScanHeader(scan)
    }

    when (scan.status) {
        ScanStatus.NO_FEED -> item(key = "vuln-no-feed") {
            Text(stringResource(R.string.vuln_no_feed), modifier = Modifier.padding(top = 8.dp))
        }
        ScanStatus.UNSUPPORTED_DISTRO -> item(key = "vuln-unsupported") {
            Text(
                stringResource(R.string.vuln_unsupported, scan.reason.orEmpty()),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        ScanStatus.NO_PACKAGES -> item(key = "vuln-no-packages") {
            Text(stringResource(R.string.vuln_no_packages), modifier = Modifier.padding(top = 8.dp))
        }
        ScanStatus.SCANNED -> {
            if (scan.findings.isEmpty()) {
                item(key = "vuln-none-known") {
                    Text(
                        stringResource(R.string.vuln_none_known),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            } else {
                item(key = "vuln-filters") {
                    FindingFilters(filter = filter, onFilter = onFilter)
                }
                val visible = VulnDisplay.filterFindings(scan.findings, filter)
                if (visible.isEmpty()) {
                    item(key = "vuln-filter-empty") {
                        Text(
                            stringResource(R.string.vuln_filter_empty),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                } else {
                    items(visible, key = { VulnDisplay.findingKey(it) }) { finding ->
                        FindingRow(finding)
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedUpdateStatus(feedUpdate: FeedUpdateState) {
    when (feedUpdate) {
        is FeedUpdateState.Running -> {
            val step = when (feedUpdate.step) {
                FeedUpdateStep.DEBIAN -> R.string.vuln_feed_step_debian
                FeedUpdateStep.KEV -> R.string.vuln_feed_step_kev
                FeedUpdateStep.NVD -> R.string.vuln_feed_step_nvd
                FeedUpdateStep.SCAN -> R.string.vuln_feed_step_scan
            }
            Text(
                stringResource(step),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        is FeedUpdateState.Idle -> {
            val report = feedUpdate.lastReport ?: return
            if (report.needsInventory) {
                Text(
                    stringResource(R.string.vuln_needs_inventory),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (report.hasFailure) {
                Text(
                    stringResource(R.string.vuln_update_failed),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ScanHeader(scan: ScanResult) {
    val context = LocalContext.current
    val inventoryAge = UiText.age(context, HostHealthMapper.age(scan.inventoryTakenAt, System.currentTimeMillis()))
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text(
            stringResource(R.string.vuln_inventory_age, inventoryAge),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val feed = scan.feedAsOf
        Text(
            if (feed != null) {
                stringResource(R.string.vuln_feed_date, feedDateText(feed))
            } else {
                stringResource(R.string.vuln_feed_unknown)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (scan.status == ScanStatus.SCANNED) {
            Text(
                UiText.bandCounts(context, scan.countsByBand),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(R.string.vuln_kev_count, scan.kevCount),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (scan.notCoveredPackages.isNotEmpty()) {
            Text(
                LocalResources.current.getQuantityString(
                    R.plurals.vuln_not_covered_packages,
                    scan.notCoveredPackages.size,
                    scan.notCoveredPackages.size,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        scan.notices.forEach { notice ->
            Text(
                noticeText(notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
}

@Composable
private fun noticeText(notice: ScanNotice): String = stringResource(
    when (notice) {
        ScanNotice.FEED_INCOMPLETE -> R.string.vuln_notice_feed_incomplete
        ScanNotice.FEED_STALE -> R.string.vuln_notice_feed_stale
        ScanNotice.INVENTORY_STALE -> R.string.vuln_notice_inventory_stale
        ScanNotice.REBOOT_PENDING -> R.string.vuln_notice_reboot_pending
        ScanNotice.KERNEL_NOT_COVERED -> R.string.vuln_notice_kernel_not_covered
        ScanNotice.THIRD_PARTY_NOT_COVERED -> R.string.vuln_notice_third_party
    },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindingFilters(
    filter: FindingFilter,
    onFilter: (FindingFilter) -> Unit,
) {
    FlowRow(
        modifier = Modifier.padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = filter == FindingFilter.ALL,
            onClick = { onFilter(FindingFilter.ALL) },
            label = { Text(stringResource(R.string.vuln_filter_all)) },
        )
        SeverityBand.entries.forEach { band ->
            val bandFilter = when (band) {
                SeverityBand.CRITICAL -> FindingFilter.CRITICAL
                SeverityBand.HIGH -> FindingFilter.HIGH
                SeverityBand.MEDIUM -> FindingFilter.MEDIUM
                SeverityBand.LOW -> FindingFilter.LOW
                SeverityBand.UNSCORED -> FindingFilter.UNSCORED
            }
            FilterChip(
                selected = filter == bandFilter,
                onClick = { onFilter(bandFilter) },
                label = { Text(bandLabel(band)) },
            )
        }
        FilterChip(
            selected = filter == FindingFilter.FIX_AVAILABLE,
            onClick = { onFilter(FindingFilter.FIX_AVAILABLE) },
            label = { Text(stringResource(R.string.vuln_filter_fix)) },
        )
        FilterChip(
            selected = filter == FindingFilter.KNOWN_EXPLOITED,
            onClick = { onFilter(FindingFilter.KNOWN_EXPLOITED) },
            label = { Text(stringResource(R.string.vuln_filter_kev)) },
        )
    }
}

@Composable
private fun FindingRow(finding: Finding) {
    val band = finding.severity.band
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(12.dp)
                .background(color = bandColor(band), shape = CircleShape),
        )
        Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                finding.cveId,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                bandLabel(band) + " · " + finding.severity.displayText(),
                style = MaterialTheme.typography.labelMedium,
            )
            Text(
                stringResource(R.string.vuln_source_package, finding.sourcePackage),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(R.string.vuln_installed_version, finding.installedVersion),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                finding.fixedVersion?.let { stringResource(R.string.vuln_fixed_version, it) }
                    ?: stringResource(R.string.vuln_no_fix),
                style = MaterialTheme.typography.bodySmall,
            )
            if (finding.kev) {
                Text(
                    stringResource(R.string.vuln_known_exploited),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            SelectionContainer {
                Text(
                    finding.advice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
fun MeteredDownloadDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vuln_metered_title)) },
        text = { Text(stringResource(R.string.vuln_metered_body)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.vuln_metered_confirm))
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

private fun feedDateText(raw: String): String =
    runCatching { formatFeedTime(java.time.Instant.parse(raw).toEpochMilli()) }.getOrDefault(raw)

fun formatFeedTime(timestamp: Long): String =
    DateFormat.getDateTimeInstance().format(Date(timestamp))
