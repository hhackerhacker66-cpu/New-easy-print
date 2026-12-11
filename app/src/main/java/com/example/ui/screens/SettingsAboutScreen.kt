package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Scanner
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.model.AppSettings
import com.example.data.model.ColorMode
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PaperSize
import com.example.data.model.PrintOrientation
import com.example.data.model.PrintQuality
import com.example.printing.PrintNotificationHelper
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintBrandLogo
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.FeatureActionCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen

@Composable
fun SettingsAboutScreen(
    viewModel: EasyPrintViewModel,
    settings: AppSettings,
    activePrinter: DiscoveredPrinter?,
    storageUsage: Pair<Long, Long>,
    onOpenPrinters: () -> Unit,
    onOpenThemes: () -> Unit
) {
    val context = LocalContext.current
    var hasNotifPerm by remember { mutableStateOf(PrintNotificationHelper.hasNotificationPermission(context)) }
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
        viewModel.showMessage(
            if (granted) "Print status notifications enabled"
            else "Notification permission denied — enable in Android Settings if desired"
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Quick Links: Default Printer & Theme Settings
        item {
            FeatureActionCard(
                title = "Default Printer",
                subtitle = activePrinter?.let { "${it.name} (${it.connectionType.label})" }
                    ?: "No default printer configured — tap to select",
                icon = Icons.Rounded.Print,
                onClick = onOpenPrinters
            )
        }

        // App Theme Section — 4 Complete Preview Cards Directly in Settings
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text("App Theme", style = MaterialTheme.typography.titleMedium)
                        }
                        StatusPillBadge(
                            text = settings.themePreset.shortTitle,
                            dotColor = StatusGreen
                        )
                    }
                    Text(
                        "Tap any theme to switch the entire app instantly. Your selection is saved permanently.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FourThemeSelectorGrid(
                        selectedTheme = settings.themePreset,
                        onSelectTheme = { preset -> viewModel.selectTheme(preset) }
                    )
                }
            }
        }

        // Default Print Preferences
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Default Print Settings", style = MaterialTheme.typography.titleMedium)

                    Text("Paper Size", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PaperSize.entries.forEach { size ->
                            FilterChip(
                                selected = settings.defaultPaperSize == size,
                                onClick = { viewModel.updateSettings { it.copy(defaultPaperSize = size) } },
                                label = { Text(size.name.replace("_", " ")) }
                            )
                        }
                    }

                    Text("Print Quality", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PrintQuality.entries.forEach { q ->
                            FilterChip(
                                selected = settings.defaultQuality == q,
                                onClick = { viewModel.updateSettings { it.copy(defaultQuality = q) } },
                                label = { Text(q.label) }
                            )
                        }
                    }

                    Text("Color Mode", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ColorMode.entries.forEach { c ->
                            FilterChip(
                                selected = settings.defaultColorMode == c,
                                onClick = { viewModel.updateSettings { it.copy(defaultColorMode = c) } },
                                label = { Text(c.label) }
                            )
                        }
                    }

                    Text("Default Orientation", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrintOrientation.entries.forEach { orient ->
                            FilterChip(
                                selected = settings.defaultOrientation == orient,
                                onClick = { viewModel.updateSettings { it.copy(defaultOrientation = orient) } },
                                label = { Text(orient.label) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Default Copies", style = MaterialTheme.typography.bodyLarge)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                if (settings.defaultCopies > 1) {
                                    viewModel.updateSettings { it.copy(defaultCopies = it.defaultCopies - 1) }
                                }
                            }) { Icon(Icons.Rounded.Remove, contentDescription = "Decrease default copies") }
                            Text("${settings.defaultCopies}", style = MaterialTheme.typography.titleMedium)
                            IconButton(onClick = {
                                if (settings.defaultCopies < 99) {
                                    viewModel.updateSettings { it.copy(defaultCopies = it.defaultCopies + 1) }
                                }
                            }) { Icon(Icons.Rounded.Add, contentDescription = "Increase default copies") }
                        }
                    }

                    SettingsToggleRow(
                        title = "PDF Auto-Print Mode",
                        subtitle = "Automatically send shared/selected PDFs to default printer",
                        checked = settings.autoPrintEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings { it.copy(autoPrintEnabled = enabled) }
                        }
                    )
                }
            }
        }

        // Notification Settings Card
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Notification Settings", style = MaterialTheme.typography.titleMedium)
                    }
                    SettingsToggleRow(
                        title = "Print Job Completion & Error Alerts",
                        subtitle = "Notify when jobs are sent, physically confirmed completed, or encounter errors",
                        checked = settings.notificationsEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings { it.copy(notificationsEnabled = enabled) }
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
                        StatusPillBadge(text = "Android notification permission not granted", dotColor = StatusAmber)
                        OutlinedButton(onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Grant Notification Permission")
                        }
                    }
                }
            }
        }

        // Wi-Fi, USB & Scanner Settings
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Router, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Wi-Fi, USB & Scanner Settings", style = MaterialTheme.typography.titleMedium)
                    }

                    SettingsToggleRow(
                        title = "Auto-Discover Nearby Wi-Fi Printers",
                        subtitle = "Run mDNS/Bonjour IPP discovery on app launch",
                        checked = settings.autoDiscoverOnLaunch,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(autoDiscoverOnLaunch = v) } }
                    )

                    SettingsToggleRow(
                        title = "USB OTG Auto-Detection",
                        subtitle = "Detect USB Printer Class & HP Smart Tank devices automatically",
                        checked = settings.usbAutoDetect,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(usbAutoDetect = v) } }
                    )

                    Text("Wi-Fi IPP Timeout: ${settings.wifiIppTimeoutSeconds}s", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(10, 15, 30, 45).forEach { sec ->
                            FilterChip(
                                selected = settings.wifiIppTimeoutSeconds == sec,
                                onClick = { viewModel.updateSettings { it.copy(wifiIppTimeoutSeconds = sec) } },
                                label = { Text("${sec}s") }
                            )
                        }
                    }

                    HorizontalDivider()

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Scanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Scanner Defaults", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(150, 300).forEach { dpi ->
                            FilterChip(
                                selected = settings.scannerDefaultDpi == dpi,
                                onClick = { viewModel.updateSettings { it.copy(scannerDefaultDpi = dpi) } },
                                label = { Text("$dpi DPI") }
                            )
                        }
                        listOf("PDF", "JPG", "PNG").forEach { fmt ->
                            FilterChip(
                                selected = settings.scannerDefaultFormat == fmt,
                                onClick = { viewModel.updateSettings { it.copy(scannerDefaultFormat = fmt) } },
                                label = { Text(fmt) }
                            )
                        }
                    }
                    SettingsToggleRow(
                        title = "Auto Edge Detection on Scan",
                        subtitle = "Automatically detect paper borders after capture",
                        checked = settings.scannerAutoCrop,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(scannerAutoCrop = v) } }
                    )
                }
            }
        }

        // Storage Management
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Storage Management", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Saved Documents Workspace: ${viewModel.formatBytes(storageUsage.first)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Temporary Render Cache: ${viewModel.formatBytes(storageUsage.second)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { viewModel.clearCache() }) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Clear Temporary Cache")
                    }
                }
            }
        }

        // Privacy Guarantee
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = StatusGreen)
                        Text("Privacy & Offline Architecture", style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPillBadge(text = "NO LOGIN • NO FIREBASE • NO CLOUD", dotColor = StatusGreen)
                    Text(
                        "EASY PRINT runs 100% locally on your Android device. No user accounts, no cloud database, no analytics, and no internet connection required. Aadhaar cards, ID cards, scans, PDFs, and printer lists never leave your device or local LAN.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // About EASY PRINT — Made By Mandeep
        item {
            EasyPrintCard(contentPadding = PaddingValues(18.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EasyPrintBrandLogo(size = 64.dp, paperProgress = 0.65f)
                    Text("EASY PRINT", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "Made By Mandeep",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • ${BuildConfig.APPLICATION_ID}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    Text(
                        "Native Built-In Protocols:\n• RFC 8010/8011 IPP 1.1 & IPP 2.0 / IPP Everywhere\n• PWG Raster (PWG 5102.4) & JetDirect Raw Socket 9100\n• mDNS / Bonjour Discovery & HP Wi-Fi Direct\n• Android USB Host API (USB Print Class 0x07 & IEEE-1284)\n• eSCL / AirScan Network Scanner & CameraX 3-Mode Scanner",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
