package dev.stackward.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackward.R
import dev.stackward.check.CheckBriefing
import dev.stackward.check.CheckIssue
import dev.stackward.check.CheckResult
import dev.stackward.ui.theme.DcCard
import dev.stackward.ui.theme.DcDesign
import dev.stackward.ui.theme.DcLabeledValue
import dev.stackward.ui.theme.LocalDcPalette

@Composable
fun HostBriefingSection(
    result: CheckResult,
    visibleIssues: List<CheckIssue>,
    ignoredServiceUnits: Set<String>,
    resultStamp: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dc = LocalDcPalette.current
    var expanded by rememberSaveable(resultStamp) { mutableStateOf(false) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!expanded) {
            OutlinedButton(onClick = { expanded = true }) {
                Text(stringResource(R.string.briefing_action_show))
            }
        } else {
            val model = CheckBriefing.build(result, visibleIssues, ignoredServiceUnits)
            val display = CheckBriefingText.format(context, model)
            DcCard {
                Text(
                    stringResource(R.string.briefing_title),
                    fontSize = DcDesign.DetailIssuesTitleSize,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 23.4.sp,
                    color = dc.onSurface,
                )
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            display.headline,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 22.sp,
                            color = dc.onSurface,
                        )
                        display.paragraphs.forEach { paragraph ->
                            Text(
                                paragraph,
                                fontSize = 15.sp,
                                lineHeight = 21.sp,
                                color = dc.onSurfaceMuted,
                            )
                        }
                        if (display.priorities.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                display.priorities.forEach { line ->
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        DcLabeledValue(label = line.label, value = line.message)
                                        line.advice?.let { advice ->
                                            Text(
                                                advice,
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp,
                                                color = dc.onSurfaceMuted,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            display.footnote,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = dc.onSurfaceLabel,
                        )
                    }
                }
                TextButton(onClick = { expanded = false }) {
                    Text(stringResource(R.string.briefing_action_hide))
                }
            }
        }
    }
}