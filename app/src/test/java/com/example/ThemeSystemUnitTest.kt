package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.example.data.model.AppThemePreset
import com.example.ui.theme.colorSchemeForTheme
import com.example.ui.theme.visualStyleForTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class ThemeSystemUnitTest {

    private fun wcagContrastRatio(a: Color, b: Color): Float {
        val l1 = max(a.luminance(), b.luminance())
        val l2 = min(a.luminance(), b.luminance())
        return (l1 + 0.05f) / (l2 + 0.05f)
    }

    @Test
    fun exactlyFourCompleteThemesExist() {
        assertEquals(
            listOf(
                AppThemePreset.FULL_WHITE,
                AppThemePreset.LIGHT,
                AppThemePreset.DARK,
                AppThemePreset.CLASSIC_SUNRISE
            ),
            AppThemePreset.entries
        )
        assertEquals(4, AppThemePreset.entries.size)
    }

    @Test
    fun allFourThemesHaveDistinctPalettesAndHighReadabilityContrast() {
        val backgrounds = AppThemePreset.entries.map { colorSchemeForTheme(it).background }.toSet()
        val primaries = AppThemePreset.entries.map { colorSchemeForTheme(it).primary }.toSet()
        assertEquals("Each theme must have a distinct background", 4, backgrounds.size)
        assertEquals("Each theme must have a distinct primary accent", 4, primaries.size)

        AppThemePreset.entries.forEach { preset ->
            val cs = colorSchemeForTheme(preset)
            val bgContrast = wcagContrastRatio(cs.background, cs.onBackground)
            val surfaceContrast = wcagContrastRatio(cs.surface, cs.onSurface)
            val mutedContrast = wcagContrastRatio(cs.surface, cs.onSurfaceVariant)
            val primaryBtnContrast = wcagContrastRatio(cs.primary, cs.onPrimary)

            assertTrue("${preset.name} background text contrast ($bgContrast) must be >= 7.0", bgContrast >= 7.0f)
            assertTrue("${preset.name} surface text contrast ($surfaceContrast) must be >= 7.0", surfaceContrast >= 7.0f)
            assertTrue("${preset.name} muted text contrast ($mutedContrast) must be >= 4.5", mutedContrast >= 4.5f)
            assertTrue("${preset.name} button text contrast ($primaryBtnContrast) must be >= 4.5", primaryBtnContrast >= 4.5f)
        }
    }

    @Test
    fun fullWhiteThemeUsesPureWhiteBackgroundAndSurface() {
        val cs = colorSchemeForTheme(AppThemePreset.FULL_WHITE)
        val style = visualStyleForTheme(AppThemePreset.FULL_WHITE)
        assertEquals(Color.White, cs.background)
        assertEquals(Color.White, cs.surface)
        assertFalse(style.isDark)
        assertFalse(style.hasTopGradientGlow)
    }

    @Test
    fun darkThemeUsesDeepDarkSurfacesAndDarkPolarity() {
        val cs = colorSchemeForTheme(AppThemePreset.DARK)
        val style = visualStyleForTheme(AppThemePreset.DARK)
        assertTrue(style.isDark)
        assertTrue(cs.background.luminance() < 0.05f)
        assertTrue(cs.surface.luminance() < 0.08f)
        assertTrue(cs.onBackground.luminance() > 0.7f)
    }

    @Test
    fun classicSunriseThemeUsesWarmSunrisePaletteAndGlow() {
        val cs = colorSchemeForTheme(AppThemePreset.CLASSIC_SUNRISE)
        val style = visualStyleForTheme(AppThemePreset.CLASSIC_SUNRISE)
        assertFalse(style.isDark)
        assertTrue(style.hasTopGradientGlow)
        // Warm sunrise primary has dominant red channel over blue
        assertTrue(cs.primary.red > cs.primary.blue)
        // Warm ivory background has warm red >= blue
        assertTrue(cs.background.red >= cs.background.blue)
        assertNotEquals(Color.White, cs.background)
    }

    @Test
    fun persistedThemeResolutionAndLegacyMigrationWorkSafely() {
        assertEquals(AppThemePreset.FULL_WHITE, AppThemePreset.fromStoredName("FULL_WHITE"))
        assertEquals(AppThemePreset.LIGHT, AppThemePreset.fromStoredName("LIGHT"))
        assertEquals(AppThemePreset.DARK, AppThemePreset.fromStoredName("DARK"))
        assertEquals(AppThemePreset.CLASSIC_SUNRISE, AppThemePreset.fromStoredName("CLASSIC_SUNRISE"))

        // Legacy theme migration
        assertEquals(AppThemePreset.DARK, AppThemePreset.fromStoredName("CLASSIC_PROFESSIONAL", "DARK"))
        assertEquals(AppThemePreset.FULL_WHITE, AppThemePreset.fromStoredName("CLEAN_MINIMAL"))
        assertEquals(AppThemePreset.LIGHT, AppThemePreset.fromStoredName("CUSTOM"))
        assertEquals(AppThemePreset.LIGHT, AppThemePreset.fromStoredName(null))
    }
}
