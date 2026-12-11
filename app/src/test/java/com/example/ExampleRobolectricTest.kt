package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppThemePreset
import com.example.engine.IdCardAadhaarEngine
import com.example.ui.theme.colorSchemeForTheme
import com.example.ui.theme.visualStyleForTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `verify Easy Print strings and Made By Mandeep credit`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Easy Print", context.getString(R.string.app_name))
        assertEquals("EASY PRINT", context.getString(R.string.brand_title_caps))
        assertEquals("Made By Mandeep", context.getString(R.string.made_by_mandeep))
    }

    @Test
    fun `four official themes resolve distinct schemes and dark polarity`() {
        assertEquals(4, AppThemePreset.entries.size)
        assertFalse(visualStyleForTheme(AppThemePreset.FULL_WHITE).isDark)
        assertFalse(visualStyleForTheme(AppThemePreset.LIGHT).isDark)
        assertTrue(visualStyleForTheme(AppThemePreset.DARK).isDark)
        assertFalse(visualStyleForTheme(AppThemePreset.CLASSIC_SUNRISE).isDark)
        assertEquals(4, AppThemePreset.entries.map { colorSchemeForTheme(it).background }.toSet().size)
    }

    @Test
    fun `ID card and Aadhaar A4 layout renders cleanly offline`() {
        val cardFront = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val cardBack = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        val sheet = IdCardAadhaarEngine.renderA4CardSheetBitmap(
            frontBitmap = cardFront,
            backBitmap = cardBack,
            config = IdCardAadhaarEngine.CardLayoutConfig(copiesPerSheet = 2),
            dpi = 72
        )
        assertTrue(sheet.width > 500)
        assertTrue(sheet.height > 800)
        cardFront.recycle()
        cardBack.recycle()
        sheet.recycle()
    }
}
