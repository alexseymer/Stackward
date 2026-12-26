package dev.stackward.ui.dashboard

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackward.R
import dev.stackward.check.HostHealthMapper
import dev.stackward.ui.theme.DcConfirmDialog
import dev.stackward.ui.theme.DcDesign
import dev.stackward.ui.theme.DcOutlinedButton
import dev.stackward.ui.theme.DcPalette
import dev.stackward.ui.theme.DcSectionLabel
import dev.stackward.ui.theme.DcTonalButton
import dev.stackward.ui.theme.LocalDcPalette
import dev.stackward.ui.theme.StackwardMonospaceTextStyle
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
        val dc = LocalDcPalette.current
        Column(modifier = Modifier.fillMaxWidth().padding(top = 24.dp)) {
            Text(
                stringResource(R.string.vuln_section_title),
                fontSize = DcDesign.DetailIssuesTitleSize,
                fontWeight = DcDesign.DetailIssuesTitleWeight,
                lineHeight = 23.4.sp,
                color = dc.onSurface,
            )
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DcTonalButton(onClick = onUpdateInventory, enabled = !isUpdatingInventory) {
                    Text(
                        stringResource(R.string.vuln_update_inventory),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                DcOutlinedButton(
                    onClick = onUpdateFeeds,
                    enabled = feedUpdate !is FeedUpdateState.Running,
                ) {
                    Text(
                        stringResource(R.string.vuln_update_feeds),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (isUpdatingInventory) {
                Text(
                    stringResource(R.string.vuln_updating_inventory),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = dc.onSurfaceMuted,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            inventoryError?.let { error ->
                Text(
                    error,
                    color = dc.errorText,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            FeedUpdateStatus(feedUpdate)
        }
    }

    if (hasInventory == null) return
    if (!hasInventory) {
        item(key = "vuln-no-inventory") {
            val dc = LocalDcPalette.current
            Text(
                stringResource(R.string.vuln_no_inventory),
                color = dc.onSurface,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        return
    }

    if (scan == null) {
        item(key = "vuln-never-scanned") {
            val dc = LocalDcPalette.current
            Text(
                stringResource(R.string.vuln_never_scanned),
                color = dc.onSurface,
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
            val dc = LocalDcPalette.current
            Text(
                stringResource(R.string.vuln_no_feed),
                color = dc.onSurface,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        ScanStatus.UNSUPPORTED_DISTRO -> item(key = "vuln-unsupported") {
            val dc = LocalDcPalette.current
            Text(
                stringResource(R.string.vuln_unsupported, scan.reason.orEmpty()),
                color = dc.onSurface,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        ScanStatus.NO_PACKAGES -> item(key = "vuln-no-packages") {
            val dc = LocalDcPalette.current
            Text(
                stringResource(R.string.vuln_no_packages),
                color = dc.onSurface,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        ScanStatus.SCANNED -> {
            if (scan.findings.isEmpty()) {
                item(key = "vuln-none-known") {
                    val dc = LocalDcPalette.current
                    Text(
                        stringResource(R.string.vuln_none_known),
                        color = dc.onSurface,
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
                        val dc = LocalDcPalette.current
                        Text(
                            stringResource(R.string.vuln_filter_empty),
                            color = dc.onSurface,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                } else {
                    val groups = VulnDisplay.groupByFix(visible)
                    if (groups.fixable.isNotEmpty()) {
                        item(key = "vuln-group-fix") {
                            DcSectionLabel(
                                text = stringResource(R.string.vuln_group_fix, groups.fixable.size),
                                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                            )
                        }
                        items(groups.fixable, key = { VulnDisplay.findingKey(it) }) { finding ->
                            FindingCard(finding)
                        }
                    }
                    if (groups.noFix.isNotEmpty()) {
                        item(key = "vuln-group-nofix") {
                            DcSectionLabel(
                                text = stringResource(R.string.vuln_group_no_fix, groups.noFix.size),
                                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                            )
                        }
                        items(groups.noFix, key = { VulnDisplay.findingKey(it) }) { finding ->
                            FindingCard(finding)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedUpdateStatus(feedUpdate: FeedUpdateState) {
    val dc = LocalDcPalette.current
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
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = dc.onSurfaceMuted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        is FeedUpdateState.Idle -> {
            val report = feedUpdate.lastReport ?: return
            if (report.needsInventory) {
                Text(
                    stringResource(R.string.vuln_needs_inventory),
                    color = dc.errorText,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (report.hasFailure) {
                Text(
                    stringResource(R.string.vuln_update_failed),
                    color = dc.errorText,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ScanHeader(scan: ScanResult) {
    val context = LocalContext.current
    val dc = LocalDcPalette.current
    val inventoryAge = UiText.age(context, HostHealthMapper.age(scan.inventoryTakenAt, System.currentTimeMillis()))
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text(
            stringResource(R.string.vuln_inventory_age, inventoryAge),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = dc.onSurfaceMuted,
        )
        val feed = scan.feedAsOf
        Text(
            if (feed != null) {
                stringResource(R.string.vuln_feed_date, feedDateText(feed))
            } else {
                stringResource(R.string.vuln_feed_unknown)
            },
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = dc.onSurfaceMuted,
        )
        if (scan.status == ScanStatus.SCANNED) {
            Text(
                UiText.bandCounts(context, scan.countsByBand),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = dc.onSurface,
            )
            Text(
                stringResource(R.string.vuln_kev_count, scan.kevCount),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = dc.onSurface,
            )
        }
        if (scan.notCoveredPackages.isNotEmpty()) {
            Text(
                LocalResources.current.getQuantityString(
                    R.plurals.vuln_not_covered_packages,
                    scan.notCoveredPackages.size,
                    scan.notCoveredPackages.size,
                ),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = dc.onSurfaceLabel,
            )
        }
        scan.notices.forEach { notice ->
            Text(
                noticeText(notice),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = dc.onSurfaceLabel,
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
private fun FindingCard(finding: Finding) {
    val band = finding.severity.band
    val dc = LocalDcPalette.current
    val (badgeBg, badgeFg) = bandBadgeColors(band, dc)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val advice = finding.advice

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
        shape = MaterialTheme.shapes.medium,
        color = dc.rowBackground,
        border = BorderStroke(1.dp, dc.divider),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(color = badgeBg, shape = MaterialTheme.shapes.extraSmall) {
                    Text(
                        text = bandLabel(band),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = badgeFg,
                    )
                }
                Text(
                    text = finding.cveId,
                    style = StackwardMonospaceTextStyle.copy(fontSize = 13.sp),
                    color = dc.onSurfaceMuted,
                )
            }
            Text(
                finding.severity.displayText(),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = dc.onSurfaceMuted,
            )
            Text(
                stringResource(R.string.vuln_source_package, finding.sourcePackage),
                fontSize = 15.sp,
                lineHeight = 22.sp,
                color = dc.onSurface,
            )
            Text(
                stringResource(R.string.vuln_installed_version, finding.installedVersion),
                fontSize = 15.sp,
                lineHeight = 22.sp,
                color = dc.onSurface,
            )
            Text(
                finding.fixedVersion?.let { stringResource(R.string.vuln_fixed_version, it) }
                    ?: stringResource(R.string.vuln_no_fix),
                fontSize = 15.sp,
                lineHeight = 22.sp,
                color = dc.onSurface,
            )
            if (finding.kev) {
                Text(
                    stringResource(R.string.vuln_known_exploited),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = dc.errorText,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.detail_advice_label).uppercase(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.6.sp,
                    color = dc.onSurfaceMuted,
                )
                Surface(
                    color = dc.codeBlockBg,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = advice,
                        modifier = Modifier.padding(12.dp),
                        style = StackwardMonospaceTextStyle.copy(
                            fontSize = 12.5.sp,
                            lineHeight = 19.4.sp,
                        ),
                        color = dc.onSurface,
                    )
                }
                val adviceCopied = stringResource(R.string.detail_advice_copied)
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(advice))
                        Toast.makeText(
                            context,
                            adviceCopied,
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    modifier = Modifier.align(Alignment.Start),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = dc.primary)
                    Text(
                        stringResource(R.string.action_copy),
                        color = dc.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun bandBadgeColors(band: SeverityBand, dc: DcPalette): Pair<Color, Color> {
    val dark = isSystemInDarkTheme()
    return when (band) {
        SeverityBand.CRITICAL -> if (dark) {
            Color(0xFF5C1A16) to Color(0xFFFFB4AB)
        } else {
            Color(0xFFFCE8E6) to Color(0xFF8C1D18)
        }
        SeverityBand.HIGH -> if (dark) {
            Color(0xFF5C2E00) to Color(0xFFFFB77A)
        } else {
            Color(0xFFFFE9D6) to Color(0xFF8A3B00)
        }
        SeverityBand.MEDIUM -> if (dark) {
            Color(0xFF4A3B00) to Color(0xFFFFE08A)
        } else {
            Color(0xFFFFF3CD) to Color(0xFF5F4600)
        }
        SeverityBand.LOW -> if (dark) {
            Color(0xFF1B3A1E) to Color(0xFFA5D6A7)
        } else {
            Color(0xFFE8F5E9) to Color(0xFF1B5E20)
        }
        SeverityBand.UNSCORED -> dc.codeBlockBg to dc.onSurfaceMuted
    }
}

@Composable
fun MeteredDownloadDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DcConfirmDialog(
        title = stringResource(R.string.vuln_metered_title),
        body = stringResource(R.string.vuln_metered_body),
        confirmLabel = stringResource(R.string.vuln_metered_confirm),
        cancelLabel = stringResource(R.string.action_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

private fun feedDateText(raw: String): String =
    runCatching { formatFeedTime(java.time.Instant.parse(raw).toEpochMilli()) }.getOrDefault(raw)

fun formatFeedTime(timestamp: Long): String =
    DateFormat.getDateTimeInstance().format(Date(timestamp))
