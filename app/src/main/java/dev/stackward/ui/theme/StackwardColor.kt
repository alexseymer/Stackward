package dev.stackward.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Color tokens from Figma export `Stackward – UI-Flow.html` (frames decoded 2026-12-01).
 * Warm light surfaces, blue primary, M3-aligned neutrals.
 */
object StackwardColor {
    val Canvas = Color(0xFFFAFAFC)
    val Surface = Color(0xFFFAFAFC)
    val SurfaceMuted = Color(0xFFEEF0F4)
    val SurfaceVariant = Color(0xFFE1E2E8)
    val Outline = Color(0xFFD5DAE3)
    val OutlineStrong = Color(0xFFE3E4E8)

    val OnSurface = Color(0xFF1B1B1F)
    val OnSurfaceSecondary = Color(0xFF5B5E66)
    val OnSurfaceTertiary = Color(0xFF74777F)
    val OnSurfaceMuted = Color(0xFF44474F)

    val Primary = Color(0xFF2457A6)
    val OnPrimary = Color(0xFFFFFFFF)
    val PrimaryContainer = Color(0xFFDCE6F7)
    val OnPrimaryContainer = Color(0xFF173A72)

    val Error = Color(0xFFB3261F)
    val OnError = Color(0xFFFFFFFF)
    val ErrorContainer = Color(0xFFFCE8E6)
    val OnErrorContainer = Color(0xFF3D0B08)
    val ErrorSurfaceDark = Color(0xFF2A1215)
    val ErrorBorderDark = Color(0xFF5C2B2E)
    val ErrorOnDark = Color(0xFFFF8A80)

    /** Host health / severity (unchanged semantics, aligned with Figma frames). */
    val StatusClean = Color(0xFF2E7D32)
    val StatusMedium = Color(0xFFF9A825)
    val StatusHigh = Color(0xFFEF6C00)
    val StatusCritical = Color(0xFFC62828)
    val StatusUnknown = Color(0xFF9E9E9E)

    val DarkBackground = Color(0xFF1B1B1F)
    val DarkSurface = Color(0xFF2A2B30)
    val DarkSurfaceVariant = Color(0xFF44474F)
    val DarkPrimary = Color(0xFF4A7DE6)
    val DarkPrimaryContainer = Color(0xFF173A72)
    val DarkOnPrimaryContainer = Color(0xFFDCE6F7)
}

val StackwardLightColorScheme = lightColorScheme(
    primary = StackwardColor.Primary,
    onPrimary = StackwardColor.OnPrimary,
    primaryContainer = StackwardColor.PrimaryContainer,
    onPrimaryContainer = StackwardColor.OnPrimaryContainer,
    secondary = StackwardColor.OnSurfaceTertiary,
    onSecondary = StackwardColor.OnPrimary,
    background = StackwardColor.Canvas,
    onBackground = StackwardColor.OnSurface,
    surface = StackwardColor.Surface,
    onSurface = StackwardColor.OnSurface,
    surfaceVariant = StackwardColor.SurfaceVariant,
    onSurfaceVariant = StackwardColor.OnSurfaceSecondary,
    outline = StackwardColor.Outline,
    outlineVariant = StackwardColor.OutlineStrong,
    error = StackwardColor.Error,
    onError = StackwardColor.OnError,
    errorContainer = StackwardColor.ErrorContainer,
    onErrorContainer = StackwardColor.OnErrorContainer,
    tertiary = StackwardColor.OnSurfaceMuted,
)

val StackwardDarkColorScheme = darkColorScheme(
    primary = DcDesign.Dark.primary,
    onPrimary = Color(0xFF0D1B33),
    primaryContainer = StackwardColor.DarkPrimaryContainer,
    onPrimaryContainer = StackwardColor.DarkOnPrimaryContainer,
    background = DcDesign.Dark.canvas,
    onBackground = DcDesign.Dark.onSurface,
    surface = DcDesign.Dark.canvas,
    onSurface = DcDesign.Dark.onSurface,
    surfaceVariant = DcDesign.Dark.rowBackground,
    onSurfaceVariant = DcDesign.Dark.onSurfaceMuted,
    outline = DcDesign.Dark.divider,
    outlineVariant = DcDesign.Dark.inputBorder,
    error = StackwardColor.ErrorOnDark,
    onError = Color(0xFF601410),
    errorContainer = StackwardColor.ErrorSurfaceDark,
    onErrorContainer = StackwardColor.ErrorOnDark,
)