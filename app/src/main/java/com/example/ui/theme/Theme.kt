package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.model.AppSettings
import com.example.data.model.AppThemePreset

/**
 * Complete visual tokens for each of the 4 official EASY PRINT themes so every screen,
 * toolbar, navigation bar, card, dialog, button, input, icon, and splash screen
 * updates coherently with zero stale colors.
 */
data class EasyPrintVisualStyle(
    val preset: AppThemePreset = AppThemePreset.LIGHT,
    val isDark: Boolean = false,
    val cardCorner: Dp = 18.dp,
    val buttonCorner: Dp = 14.dp,
    val cardElevation: Dp = 2.dp,
    val cardBorderWidth: Dp = 1.dp,
    val hasTopGradientGlow: Boolean = false,
    val topGradientColor: Color = Color.Transparent,
    val splashGradient: List<Color> = listOf(LightThemeBackground, LightThemePrimaryContainer),
    val splashTitleColor: Color = LightThemeTextPrimary,
    val splashSubtitleColor: Color = LightThemeTextMuted,
    val splashPillContainer: Color = LightThemePrimaryContainer,
    val splashPillText: Color = LightThemeOnPrimaryContainer
)

val LocalEasyPrintStyle = staticCompositionLocalOf { EasyPrintVisualStyle() }

/**
 * Pure, unit-testable builder returning the complete Material 3 ColorScheme for each of the 4 themes.
 */
fun colorSchemeForTheme(preset: AppThemePreset): ColorScheme = when (preset) {
    AppThemePreset.FULL_WHITE -> lightColorScheme(
        primary = FullWhitePrimary,
        onPrimary = FullWhiteOnPrimary,
        primaryContainer = FullWhiteContainer,
        onPrimaryContainer = FullWhitePrimary,
        secondary = FullWhiteSecondary,
        onSecondary = FullWhiteOnSecondary,
        secondaryContainer = FullWhiteSurfaceVariant,
        onSecondaryContainer = FullWhiteTextPrimary,
        tertiary = FullWhiteSecondary,
        onTertiary = Color.White,
        tertiaryContainer = FullWhiteContainer,
        onTertiaryContainer = FullWhiteSecondary,
        background = FullWhiteBackground,
        onBackground = FullWhiteTextPrimary,
        surface = FullWhiteSurface,
        onSurface = FullWhiteTextPrimary,
        surfaceVariant = FullWhiteSurfaceVariant,
        onSurfaceVariant = FullWhiteTextMuted,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = FullWhiteBackground,
        surfaceContainerLow = FullWhiteBackground,
        surfaceContainer = FullWhiteBackground,
        surfaceContainerHigh = FullWhiteSurfaceVariant,
        surfaceContainerHighest = Color(0xFFECEFF4),
        inverseSurface = FullWhitePrimary,
        inverseOnSurface = Color.White,
        outline = FullWhiteOutline,
        outlineVariant = FullWhiteOutlineVariant,
        error = StatusRed,
        onError = Color.White,
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFF991B1B)
    )

    AppThemePreset.LIGHT -> lightColorScheme(
        primary = LightThemePrimary,
        onPrimary = LightThemeOnPrimary,
        primaryContainer = LightThemePrimaryContainer,
        onPrimaryContainer = LightThemeOnPrimaryContainer,
        secondary = LightThemeSecondary,
        onSecondary = LightThemeOnSecondary,
        secondaryContainer = LightThemeSecondaryContainer,
        onSecondaryContainer = LightThemeOnPrimaryContainer,
        tertiary = Color(0xFF4F46E5),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE0E7FF),
        onTertiaryContainer = Color(0xFF312E81),
        background = LightThemeBackground,
        onBackground = LightThemeTextPrimary,
        surface = LightThemeSurface,
        onSurface = LightThemeTextPrimary,
        surfaceVariant = LightThemeSurfaceVariant,
        onSurfaceVariant = LightThemeTextMuted,
        surfaceTint = LightThemePrimary,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF8FAFE),
        surfaceContainer = LightThemeSurface,
        surfaceContainerHigh = Color(0xFFEEF4FC),
        surfaceContainerHighest = LightThemeSurfaceVariant,
        inverseSurface = Color(0xFF1E293B),
        inverseOnSurface = Color(0xFFF8FAFC),
        outline = LightThemeOutline,
        outlineVariant = LightThemeOutlineVariant,
        error = StatusRed,
        onError = Color.White,
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFF991B1B)
    )

    AppThemePreset.DARK -> darkColorScheme(
        primary = DarkThemePrimary,
        onPrimary = DarkThemeOnPrimary,
        primaryContainer = DarkThemePrimaryContainer,
        onPrimaryContainer = DarkThemeOnPrimaryContainer,
        secondary = DarkThemeSecondary,
        onSecondary = DarkThemeOnSecondary,
        secondaryContainer = DarkThemeSecondaryContainer,
        onSecondaryContainer = Color(0xFFE0F2FE),
        tertiary = Color(0xFFA78BFA),
        onTertiary = Color(0xFF1E103C),
        tertiaryContainer = Color(0xFF2E1E59),
        onTertiaryContainer = Color(0xFFEDE9FE),
        background = DarkThemeBackground,
        onBackground = DarkThemeTextPrimary,
        surface = DarkThemeSurface,
        onSurface = DarkThemeTextPrimary,
        surfaceVariant = DarkThemeSurfaceVariant,
        onSurfaceVariant = DarkThemeTextMuted,
        surfaceTint = DarkThemePrimary,
        surfaceContainerLowest = Color(0xFF080D18),
        surfaceContainerLow = Color(0xFF0F1727),
        surfaceContainer = DarkThemeSurface,
        surfaceContainerHigh = DarkThemeSurfaceHigh,
        surfaceContainerHighest = Color(0xFF23314D),
        inverseSurface = Color(0xFFE2E8F0),
        inverseOnSurface = Color(0xFF0F172A),
        outline = DarkThemeOutline,
        outlineVariant = DarkThemeOutlineVariant,
        error = Color(0xFFF87171),
        onError = Color(0xFF450A0A),
        errorContainer = Color(0xFF7F1D1D),
        onErrorContainer = Color(0xFFFEE2E2)
    )

    AppThemePreset.CLASSIC_SUNRISE -> lightColorScheme(
        primary = SunrisePrimary,
        onPrimary = SunriseOnPrimary,
        primaryContainer = SunrisePrimaryContainer,
        onPrimaryContainer = SunriseOnPrimaryContainer,
        secondary = SunriseSecondary,
        onSecondary = SunriseOnSecondary,
        secondaryContainer = SunriseSecondaryContainer,
        onSecondaryContainer = Color(0xFF78350F),
        tertiary = Color(0xFFC2410C),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFEDD5),
        onTertiaryContainer = Color(0xFF7C2D12),
        background = SunriseBackground,
        onBackground = SunriseTextPrimary,
        surface = SunriseSurface,
        onSurface = SunriseTextPrimary,
        surfaceVariant = SunriseSurfaceVariant,
        onSurfaceVariant = SunriseTextMuted,
        surfaceTint = SunrisePrimary,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFFFAF4),
        surfaceContainer = SunriseSurface,
        surfaceContainerHigh = Color(0xFFFFF1E2),
        surfaceContainerHighest = SunriseSurfaceVariant,
        inverseSurface = SunriseTextPrimary,
        inverseOnSurface = SunriseBackground,
        outline = SunriseOutline,
        outlineVariant = SunriseOutlineVariant,
        error = Color(0xFFDC2626),
        onError = Color.White,
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFF991B1B)
    )
}

/**
 * Pure, unit-testable builder returning the visual geometry, borders, and atmospheric tokens
 * for each of the 4 official themes.
 */
fun visualStyleForTheme(preset: AppThemePreset): EasyPrintVisualStyle = when (preset) {
    AppThemePreset.FULL_WHITE -> EasyPrintVisualStyle(
        preset = preset,
        isDark = false,
        cardCorner = 16.dp,
        buttonCorner = 12.dp,
        cardElevation = 0.dp,
        cardBorderWidth = 1.dp,
        hasTopGradientGlow = false,
        topGradientColor = Color.Transparent,
        splashGradient = listOf(FullWhiteBackground, FullWhiteBackground),
        splashTitleColor = FullWhiteTextPrimary,
        splashSubtitleColor = FullWhiteTextMuted,
        splashPillContainer = FullWhiteSurfaceVariant,
        splashPillText = FullWhiteTextPrimary
    )

    AppThemePreset.LIGHT -> EasyPrintVisualStyle(
        preset = preset,
        isDark = false,
        cardCorner = 20.dp,
        buttonCorner = 14.dp,
        cardElevation = 3.dp,
        cardBorderWidth = 0.5.dp,
        hasTopGradientGlow = true,
        topGradientColor = LightThemePrimaryContainer.copy(alpha = 0.45f),
        splashGradient = listOf(Color(0xFFEFF5FF), Color(0xFFDBEAFE), Color(0xFFF8FBFF)),
        splashTitleColor = LightThemeOnPrimaryContainer,
        splashSubtitleColor = LightThemeTextMuted,
        splashPillContainer = LightThemePrimary.copy(alpha = 0.12f),
        splashPillText = LightThemePrimary
    )

    AppThemePreset.DARK -> EasyPrintVisualStyle(
        preset = preset,
        isDark = true,
        cardCorner = 18.dp,
        buttonCorner = 14.dp,
        cardElevation = 2.dp,
        cardBorderWidth = 1.dp,
        hasTopGradientGlow = true,
        topGradientColor = DarkThemePrimaryContainer.copy(alpha = 0.35f),
        splashGradient = listOf(Color(0xFF070C17), Color(0xFF0E182C), Color(0xFF13223C)),
        splashTitleColor = DarkThemeTextPrimary,
        splashSubtitleColor = DarkThemeTextMuted,
        splashPillContainer = DarkThemePrimaryContainer,
        splashPillText = DarkThemeOnPrimaryContainer
    )

    AppThemePreset.CLASSIC_SUNRISE -> EasyPrintVisualStyle(
        preset = preset,
        isDark = false,
        cardCorner = 18.dp,
        buttonCorner = 16.dp,
        cardElevation = 2.dp,
        cardBorderWidth = 1.dp,
        hasTopGradientGlow = true,
        topGradientColor = SunriseGlowTop.copy(alpha = 0.55f),
        splashGradient = listOf(Color(0xFFFFE0B2), Color(0xFFFFCC99), Color(0xFFFFF8F0)),
        splashTitleColor = SunriseTextPrimary,
        splashSubtitleColor = SunriseTextMuted,
        splashPillContainer = SunrisePrimary.copy(alpha = 0.14f),
        splashPillText = SunrisePrimary
    )
}

@Composable
fun EasyPrintTheme(
    settings: AppSettings = AppSettings(),
    content: @Composable () -> Unit
) {
    val preset = settings.themePreset
    val colorScheme = colorSchemeForTheme(preset)
    val visualStyle = visualStyleForTheme(preset)

    // Immediately sync Android system status bar & navigation bar icon contrast on theme switch
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !visualStyle.isDark
                controller.isAppearanceLightNavigationBars = !visualStyle.isDark
            }
        }
    }

    val shapes = Shapes(
        small = RoundedCornerShape(visualStyle.buttonCorner.coerceAtMost(12.dp)),
        medium = RoundedCornerShape(visualStyle.cardCorner),
        large = RoundedCornerShape((visualStyle.cardCorner.value + 4f).dp)
    )

    CompositionLocalProvider(LocalEasyPrintStyle provides visualStyle) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = EasyPrintTypography,
            shapes = shapes,
            content = content
        )
    }
}
