package dev.stackward.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackward.R
import dev.stackward.check.CheckResult
import dev.stackward.ui.theme.DcCard
import dev.stackward.ui.theme.DcDesign
import dev.stackward.ui.theme.DcLabeledValue
import dev.stackward.ui.theme.LocalDcPalette

@Composable
fun HostSystemInfoCard(
    result: CheckResult,
    modifier: Modifier = Modifier,
) {
    if (!SystemInfoText.hasDisplayableFacts(result)) return
    val context = LocalContext.current
    val dc = LocalDcPalette.current
    val system = result.system

    DcCard(modifier = modifier) {
        Text(
            stringResource(R.string.detail_system_title),
            fontSize = DcDesign.DetailIssuesTitleSize,
            fontWeight = FontWeight.Medium,
            lineHeight = 23.4.sp,
            color = dc.onSurface,
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (system.os.isNotBlank()) {
                DcLabeledValue(
                    label = stringResource(R.string.detail_system_os),
                    value = system.os,
                )
            }
            if (system.kernel.isNotBlank()) {
                DcLabeledValue(
                    label = stringResource(R.string.detail_system_kernel),
                    value = system.kernel,
                )
            }
            system.uptimeSeconds?.let { seconds ->
                DcLabeledValue(
                    label = stringResource(R.string.detail_system_uptime),
                    value = SystemInfoText.uptime(context, seconds),
                )
            }
            DcLabeledValue(
                label = stringResource(R.string.detail_system_updates),
                value = SystemInfoText.updatesLine(context, system, result.coverage.updates),
            )
            DcLabeledValue(
                label = stringResource(R.string.detail_system_reboot),
                value = SystemInfoText.rebootLine(context, system.rebootRequired),
            )
            DcLabeledValue(
                label = stringResource(R.string.detail_system_check_script),
                value = SystemInfoText.checkScriptLine(context, result),
            )
        }
    }
}