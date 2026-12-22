package dev.stackward.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class DcPalette(
    val canvas: Color,
    val rowBackground: Color,
    val divider: Color,
    val codeBlockBg: Color,
    val onSurface: Color,
    val onSurfaceMuted: Color,
    val onSurfaceLabel: Color,
    val primary: Color,
    val errorText: Color,
    val dialogOverlay: Color,
    val dialogSurface: Color,
    val inputBorder: Color,
)

object DcDesign {
    val Light = DcPalette(
        canvas = Color(0xFFFAFAFC),
        rowBackground = Color(0xFFFFFFFF),
        divider = Color(0xFFE1E2E8),
        codeBlockBg = Color(0xFFEEF0F4),
        onSurface = Color(0xFF1B1B1F),
        onSurfaceMuted = Color(0xFF5B5E66),
        onSurfaceLabel = Color(0xFF44474F),
        primary = Color(0xFF2457A6),
        errorText = Color(0xFFB3261F),
        dialogOverlay = Color(0x80141418),
        dialogSurface = Color(0xFFFFFFFF),
        inputBorder = Color(0xFF74777F),
    )

    /** Dark palette (derived from dc overlay scrim + inverted surfaces; no separate artboards yet). */
    val Dark = DcPalette(
        canvas = Color(0xFF141418),
        rowBackground = Color(0xFF1F1F23),
        divider = Color(0xFF3A3A40),
        codeBlockBg = Color(0xFF2A2B30),
        onSurface = Color(0xFFE8E8ED),
        onSurfaceMuted = Color(0xFFADADB2),
        onSurfaceLabel = Color(0xFF95959A),
        primary = Color(0xFF6B9EEF),
        errorText = Color(0xFFFF8A80),
        dialogOverlay = Color(0xCC000000),
        dialogSurface = Color(0xFF2A2B30),
        inputBorder = Color(0xFF5B5E66),
    )

    val TopBarHeight = 64.dp
    val RowMinHeight = 72.dp
    val FabSize = 56.dp
    val FabCorner = 16.dp

    val TitleBarFontSize = 22.sp
    val TitleBarFontWeight = FontWeight.Normal
    val HostTitleSize = 16.sp
    val HostTitleWeight = FontWeight.Medium
    val StatusLineSize = 13.sp
    val DetailIssuesTitleSize = 18.sp
    val DetailIssuesTitleWeight = FontWeight.Medium
}

val LocalDcPalette = staticCompositionLocalOf { DcDesign.Light }

@Composable
fun ProvideDcPalette(content: @Composable () -> Unit) {
    val palette = if (isSystemInDarkTheme()) DcDesign.Dark else DcDesign.Light
    CompositionLocalProvider(LocalDcPalette provides palette, content = content)
}