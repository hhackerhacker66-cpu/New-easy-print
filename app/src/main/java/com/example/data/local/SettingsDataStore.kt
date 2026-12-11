package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppSettings
import com.example.data.model.AppThemePreset
import com.example.data.model.ColorMode
import com.example.data.model.PaperSize
import com.example.data.model.PrintOrientation
import com.example.data.model.PrintQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.easyPrintDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "easy_print_settings"
)

class SettingsDataStore(private val context: Context) {

    private val syncThemePrefs by lazy {
        context.getSharedPreferences("easy_print_theme_sync", Context.MODE_PRIVATE)
    }

    private object Keys {
        val DEFAULT_PRINTER_ID = stringPreferencesKey("default_printer_id")
        val DEFAULT_PAPER_SIZE = stringPreferencesKey("default_paper_size")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val DEFAULT_COLOR_MODE = stringPreferencesKey("default_color_mode")
        val DEFAULT_COPIES = intPreferencesKey("default_copies")
        val DEFAULT_ORIENTATION = stringPreferencesKey("default_orientation")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val AUTO_PRINT = booleanPreferencesKey("auto_print")
        val AUTO_DISCOVER = booleanPreferencesKey("auto_discover")
        val WIFI_TIMEOUT = intPreferencesKey("wifi_timeout")
        val USB_AUTO_DETECT = booleanPreferencesKey("usb_auto_detect")
        val SCANNER_DPI = intPreferencesKey("scanner_dpi")
        val SCANNER_AUTO_CROP = booleanPreferencesKey("scanner_auto_crop")
        val SCANNER_FORMAT = stringPreferencesKey("scanner_format")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val LEGACY_APPEARANCE_MODE = stringPreferencesKey("appearance_mode")
        val AUTO_PRINT_SHOP_NAME = stringPreferencesKey("auto_print_shop_name")
        val PRICE_BW = doublePreferencesKey("auto_print_price_bw")
        val PRICE_COLOR = doublePreferencesKey("auto_print_price_color")
        val PRICE_PASSPORT = doublePreferencesKey("auto_print_price_passport")
        val PRICE_ID_CARD = doublePreferencesKey("auto_print_price_id_card")
    }

    /**
     * Reads the persisted theme synchronously on cold start so frame 0 (including SplashScreen)
     * renders in the exact saved theme with zero flash or previous-theme leak.
     */
    fun getCachedThemeSync(): AppThemePreset {
        val stored = syncThemePrefs.getString("theme_preset", null)
        return AppThemePreset.fromStoredName(stored)
    }

    private fun saveCachedThemeSync(preset: AppThemePreset) {
        syncThemePrefs.edit().putString("theme_preset", preset.name).apply()
    }

    private fun parseSettings(prefs: Preferences): AppSettings {
        val resolvedTheme = AppThemePreset.fromStoredName(
            rawName = prefs[Keys.THEME_PRESET],
            legacyAppearanceMode = prefs[Keys.LEGACY_APPEARANCE_MODE]
        )
        return AppSettings(
            defaultPrinterId = prefs[Keys.DEFAULT_PRINTER_ID] ?: "",
            defaultPaperSize = prefs[Keys.DEFAULT_PAPER_SIZE]
                ?.let { runCatching { PaperSize.valueOf(it) }.getOrNull() }
                ?: PaperSize.A4,
            defaultQuality = prefs[Keys.DEFAULT_QUALITY]
                ?.let { runCatching { PrintQuality.valueOf(it) }.getOrNull() }
                ?: PrintQuality.NORMAL,
            defaultColorMode = prefs[Keys.DEFAULT_COLOR_MODE]
                ?.let { runCatching { ColorMode.valueOf(it) }.getOrNull() }
                ?: ColorMode.COLOR,
            defaultCopies = (prefs[Keys.DEFAULT_COPIES] ?: 1).coerceIn(1, 99),
            defaultOrientation = prefs[Keys.DEFAULT_ORIENTATION]
                ?.let { runCatching { PrintOrientation.valueOf(it) }.getOrNull() }
                ?: PrintOrientation.PORTRAIT,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            autoPrintEnabled = prefs[Keys.AUTO_PRINT] ?: false,
            autoDiscoverOnLaunch = prefs[Keys.AUTO_DISCOVER] ?: true,
            wifiIppTimeoutSeconds = (prefs[Keys.WIFI_TIMEOUT] ?: 15).coerceIn(5, 60),
            usbAutoDetect = prefs[Keys.USB_AUTO_DETECT] ?: true,
            scannerDefaultDpi = prefs[Keys.SCANNER_DPI] ?: 300,
            scannerAutoCrop = prefs[Keys.SCANNER_AUTO_CROP] ?: true,
            scannerDefaultFormat = prefs[Keys.SCANNER_FORMAT] ?: "PDF",
            themePreset = resolvedTheme,
            autoPrintShopName = prefs[Keys.AUTO_PRINT_SHOP_NAME] ?: "",
            pricePerPageBw = prefs[Keys.PRICE_BW] ?: 2.0,
            pricePerPageColor = prefs[Keys.PRICE_COLOR] ?: 10.0,
            pricePassportSheet = prefs[Keys.PRICE_PASSPORT] ?: 30.0,
            priceIdCardSheet = prefs[Keys.PRICE_ID_CARD] ?: 20.0
        )
    }

    val settingsFlow: Flow<AppSettings> = context.easyPrintDataStore.data.map { prefs ->
        val settings = parseSettings(prefs)
        saveCachedThemeSync(settings.themePreset)
        settings
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        var newTheme: AppThemePreset? = null
        context.easyPrintDataStore.edit { prefs ->
            val current = parseSettings(prefs)
            val updated = transform(current)
            newTheme = updated.themePreset
            prefs[Keys.DEFAULT_PRINTER_ID] = updated.defaultPrinterId
            prefs[Keys.DEFAULT_PAPER_SIZE] = updated.defaultPaperSize.name
            prefs[Keys.DEFAULT_QUALITY] = updated.defaultQuality.name
            prefs[Keys.DEFAULT_COLOR_MODE] = updated.defaultColorMode.name
            prefs[Keys.DEFAULT_COPIES] = updated.defaultCopies.coerceIn(1, 99)
            prefs[Keys.DEFAULT_ORIENTATION] = updated.defaultOrientation.name
            prefs[Keys.NOTIFICATIONS_ENABLED] = updated.notificationsEnabled
            prefs[Keys.AUTO_PRINT] = updated.autoPrintEnabled
            prefs[Keys.AUTO_DISCOVER] = updated.autoDiscoverOnLaunch
            prefs[Keys.WIFI_TIMEOUT] = updated.wifiIppTimeoutSeconds.coerceIn(5, 60)
            prefs[Keys.USB_AUTO_DETECT] = updated.usbAutoDetect
            prefs[Keys.SCANNER_DPI] = updated.scannerDefaultDpi
            prefs[Keys.SCANNER_AUTO_CROP] = updated.scannerAutoCrop
            prefs[Keys.SCANNER_FORMAT] = updated.scannerDefaultFormat
            prefs[Keys.THEME_PRESET] = updated.themePreset.name
            prefs.remove(Keys.LEGACY_APPEARANCE_MODE)
            prefs[Keys.AUTO_PRINT_SHOP_NAME] = updated.autoPrintShopName.trim()
            prefs[Keys.PRICE_BW] = updated.pricePerPageBw.coerceIn(0.5, 500.0)
            prefs[Keys.PRICE_COLOR] = updated.pricePerPageColor.coerceIn(1.0, 1000.0)
            prefs[Keys.PRICE_PASSPORT] = updated.pricePassportSheet.coerceIn(5.0, 2000.0)
            prefs[Keys.PRICE_ID_CARD] = updated.priceIdCardSheet.coerceIn(5.0, 2000.0)
        }
        newTheme?.let { saveCachedThemeSync(it) }
    }
}
