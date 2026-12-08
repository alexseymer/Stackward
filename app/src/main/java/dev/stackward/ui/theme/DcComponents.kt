package dev.stackward.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val CardShape = RoundedCornerShape(16.dp)
private val CodeShape = RoundedCornerShape(8.dp)
private val PillShape = RoundedCornerShape(24.dp)
private val DialogShape = RoundedCornerShape(28.dp)

@Composable
fun DcCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dc = LocalDcPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(dc.rowBackground)
            .border(1.dp, dc.divider, CardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun DcDangerCard(
    modifier: Modifier = Modifier,
    strongBorder: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) StackwardColor.ErrorSurfaceDark else StackwardColor.ErrorContainer
    val border = when {
        dark -> StackwardColor.ErrorBorderDark
        strongBorder -> StackwardColor.Error
        else -> Color(0xFFF2B8B5)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(bg)
            .border(1.dp, border, CardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun DcSuccessCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF152417) else Color(0xFFF3F8F3)
    val border = if (dark) Color(0xFF2D4D31) else Color(0xFFC9DFCB)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(bg)
            .border(1.dp, border, CardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun DcSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    val dc = LocalDcPalette.current
    Text(
        text = text.uppercase(),
        modifier = modifier,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.6.sp,
        color = dc.onSurfaceMuted,
    )
}

@Composable
fun DcLabeledValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val dc = LocalDcPalette.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = dc.onSurfaceMuted,
        )
        Text(
            text = value,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            color = dc.onSurface,
        )
    }
}

@Composable
fun DcCodeBlock(
    text: String,
    modifier: Modifier = Modifier,
) {
    val dc = LocalDcPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(CodeShape)
            .background(dc.codeBlockBg)
            .padding(12.dp),
    ) {
        SelectionContainer {
            Text(
                text = text,
                style = StackwardMonospaceTextStyle,
                color = dc.onSurface,
            )
        }
    }
}

@Composable
fun DcPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dc = LocalDcPalette.current
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = PillShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = dc.primary,
            contentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        content()
    }
}

@Composable
fun DcTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val container = if (dark) StackwardColor.DarkPrimaryContainer else StackwardColor.PrimaryContainer
    val contentColor = if (dark) StackwardColor.DarkOnPrimaryContainer else StackwardColor.OnPrimaryContainer
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = PillShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = contentColor,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        content()
    }
}

@Composable
fun DcOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dc = LocalDcPalette.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = PillShape,
        border = BorderStroke(1.dp, dc.inputBorder),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = dc.primary),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        content()
    }
}

@Composable
fun DcDangerOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dc = LocalDcPalette.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = PillShape,
        border = BorderStroke(1.dp, dc.errorText),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = dc.rowBackground,
            contentColor = dc.errorText,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        content()
    }
}

@Composable
fun DcDangerButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dc = LocalDcPalette.current
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = PillShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = dc.errorText,
            contentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        content()
    }
}

@Composable
fun DcConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructiveConfirm: Boolean = false,
) {
    val dc = LocalDcPalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = DialogShape,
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
                Text(
                    text = body,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = dc.onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.height(48.dp),
                        shape = PillShape,
                    ) {
                        Text(cancelLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = dc.primary)
                    }
                    TextButton(
                        onClick = onConfirm,
                        modifier = Modifier.height(48.dp),
                        shape = PillShape,
                    ) {
                        Text(
                            confirmLabel,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (destructiveConfirm) dc.errorText else dc.primary,
                        )
                    }
                }
            }
        }
    }
}
