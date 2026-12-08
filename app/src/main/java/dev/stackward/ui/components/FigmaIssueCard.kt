package dev.stackward.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackward.R
import dev.stackward.check.CheckIssue
import dev.stackward.check.IssueSeverity
import dev.stackward.ui.theme.DcPalette
import dev.stackward.ui.theme.LocalDcPalette
import dev.stackward.ui.theme.StackwardMonospaceTextStyle

/** Issue card per `21-detail-issues.dc.html`. */
@Composable
fun FigmaIssueCard(
    issue: CheckIssue,
    modifier: Modifier = Modifier,
    onIgnoreService: (() -> Unit)? = null,
) {
    val severity = IssueSeverity.fromString(issue.severity)
    val dc = LocalDcPalette.current
    val (badgeBg, badgeFg) = severityBadgeColors(severity, dc)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Surface(
        modifier = modifier.fillMaxWidth(),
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
                        text = issue.severity.uppercase(),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = badgeFg,
                    )
                }
                Text(
                    text = issue.type,
                    style = StackwardMonospaceTextStyle.copy(fontSize = 13.sp),
                    color = dc.onSurfaceMuted,
                )
            }
            Text(
                text = issue.message,
                fontSize = 15.sp,
                lineHeight = 22.5.sp,
                color = dc.onSurface,
            )
            issue.advice?.let { advice ->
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
            if (issue.type == "service" && onIgnoreService != null) {
                TextButton(onClick = onIgnoreService, modifier = Modifier.align(Alignment.Start)) {
                    Text(
                        stringResource(R.string.action_ignore_service),
                        color = dc.onSurfaceMuted,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun severityBadgeColors(severity: IssueSeverity, dc: DcPalette): Pair<Color, Color> =
    when (severity) {
        IssueSeverity.CRITICAL -> Color(0xFFFCE8E6) to Color(0xFF8C1D18)
        IssueSeverity.HIGH -> Color(0xFFFFE9D6) to Color(0xFF8A3B00)
        IssueSeverity.MEDIUM -> Color(0xFFFFF3CD) to Color(0xFF5F4600)
        IssueSeverity.LOW -> dc.codeBlockBg to dc.onSurfaceMuted
    }