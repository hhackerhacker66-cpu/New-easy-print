package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Portrait
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Scanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.LivePrintState
import com.example.data.model.PrintPhase
import com.example.data.model.PrinterStatus
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.FeatureActionCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.HpBrandBlue
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed

@Composable
fun HomeDashboardScreen(
    activePrinter: DiscoveredPrinter?,
    nearbyCount: Int,
    activeQueueCount: Int,
    pendingAutoPrintCount: Int,
    livePrintState: LivePrintState,
    autoPrintEnabled: Boolean,
    onNavigateDirectPrint: (mode: String) -> Unit,
    onNavigatePassportStudio: () -> Unit,
    onNavigateAutoPrint: () -> Unit,
    onNavigatePdfTools: (initialTab: Int) -> Unit,
    onNavigatePhotoStudio: (initialMode: String) -> Unit,
    onNavigateIdCard: (aadhaarMode: Boolean) -> Unit,
    onNavigateScanner: (initialTab: Int) -> Unit,
    onNavigatePrinters: (filter: String) -> Unit,
    onNavigateQueueHistory: () -> Unit,
    onNavigateLivePrint: () -> Unit,
    onNavigateFiles: () -> Unit,
    onNavigateThemes: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_dashboard_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active / Latest Print Job Banner (Real-Time Monitor shortcut)
        if (livePrintState.phase != PrintPhase.IDLE) {
            item {
                EasyPrintCard(
                    onClick = onNavigateLivePrint,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Print,
                                    contentDescription = "Active print job",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                val phaseBanner = when (livePrintState.phase) {
                                    PrintPhase.PREPARING, PrintPhase.CONNECTING, PrintPhase.TRANSMITTING -> "SENDING TO PRINTER"
                                    PrintPhase.SENT_TO_PRINTER -> "SENT TO PRINTER"
                                    PrintPhase.PRINTING_ON_DEVICE -> "PRINTING IN PROGRESS"
                                    PrintPhase.COMPLETED -> "PRINTING COMPLETED"
                                    PrintPhase.FAILED -> "PRINT FAILED — TAP TO RETRY"
                                    PrintPhase.CANCELLED -> "PRINT CANCELLED"
                                    PrintPhase.IDLE -> "PRINT MONITOR"
                                }
                                Text(
                                    phaseBanner,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (livePrintState.phase == PrintPhase.FAILED) StatusRed else MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    livePrintState.documentName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        StatusPillBadge(
                            text = when (livePrintState.phase) {
                                PrintPhase.SENT_TO_PRINTER -> "Sent"
                                PrintPhase.COMPLETED -> "Done"
                                PrintPhase.FAILED -> "Failed"
                                PrintPhase.CANCELLED -> "Cancelled"
                                else -> livePrintState.progressPercent?.let { "$it%" } ?: "Live"
                            },
                            dotColor = when (livePrintState.phase) {
                                PrintPhase.FAILED -> StatusRed
                                PrintPhase.CANCELLED -> StatusAmber
                                else -> StatusGreen
                            }
                        )
                    }
                }
            }
        }

        // Active Printer Connection Card
        item {
            EasyPrintCard(
                modifier = Modifier.testTag("active_printer_banner"),
                onClick = { onNavigatePrinters("ALL") },
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isOnline = activePrinter != null &&
                        activePrinter.status != PrinterStatus.OFFLINE &&
                        activePrinter.status != PrinterStatus.DISCONNECTED
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (activePrinter?.isHpPrinter == true) HpBrandBlue.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.primaryContainer
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (activePrinter?.connectionType?.name == "USB_OTG") Icons.Rounded.Usb else Icons.Rounded.Print,
                            contentDescription = "Active printer",
                            tint = if (activePrinter?.isHpPrinter == true) HpBrandBlue else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activePrinter?.name ?: "No Printer Connected",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = activePrinter?.let {
                                val endpoint = it.ipAddress.ifBlank { it.connectionType.label }
                                "${it.protocol.label} • $endpoint"
                            } ?: "Tap to discover nearby HP, Wi-Fi IPP, or USB printers",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPillBadge(
                        text = when {
                            activePrinter == null -> "$nearbyCount Found"
                            activePrinter.status == PrinterStatus.PAPER_EMPTY -> "No Paper"
                            isOnline -> "Ready"
                            else -> "Offline"
                        },
                        dotColor = when {
                            activePrinter == null -> StatusAmber
                            activePrinter.status == PrinterStatus.PAPER_EMPTY -> StatusRed
                            isOnline -> StatusGreen
                            else -> StatusRed
                        }
                    )
                }
            }
        }

        // ONE MAIN PRINTING BUTTON: DIRECT PRINT (Select PDF or Select Photo -> White A4 Paper Preview -> Print Now)
        item {
            Button(
                onClick = { onNavigateDirectPrint("DIRECT") },
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DirectPrintBlueAccent,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("card_direct_print")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Print,
                    contentDescription = "Direct Print",
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DIRECT PRINT",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        text = "Select PDF or Photo • White A4 Paper Preview • Wi-Fi & USB OTG",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            }
        }

        // Quick Utility Strip (No duplicate printing modes)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickChipPill(
                    label = "Find Printers",
                    icon = Icons.Rounded.Router,
                    onClick = { onNavigatePrinters("ALL") }
                )
                QuickChipPill(
                    label = "Current Jobs",
                    icon = Icons.Rounded.Print,
                    onClick = onNavigateLivePrint
                )
                QuickChipPill(
                    label = if (activeQueueCount > 0) "History ($activeQueueCount)" else "Print History",
                    icon = Icons.Rounded.Queue,
                    onClick = onNavigateQueueHistory
                )
                QuickChipPill(
                    label = "File Manager",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = onNavigateFiles
                )
                QuickChipPill(
                    label = "Themes",
                    icon = Icons.Rounded.Palette,
                    onClick = onNavigateThemes
                )
            }
        }

        // Section: Passport Photo Studio (Separate Main Screen Option)
        item { DashboardSectionLabel("PASSPORT PHOTO STUDIO") }

        item {
            FeatureActionCard(
                title = "Passport Photo Studio",
                subtitle = "A4/A5/A3/Letter/Custom sheets, crop, edit, background, auto/manual arrange, PDF & Direct Print",
                icon = Icons.Rounded.Portrait,
                badgeText = "STUDIO",
                badgeColor = MaterialTheme.colorScheme.primaryContainer,
                badgeTextColor = MaterialTheme.colorScheme.primary,
                onClick = onNavigatePassportStudio,
                testTagName = "card_passport_photo_studio"
            )
        }

        // Section: Shop Counter Auto Print (Preserved Feature)
        item { DashboardSectionLabel("SHOP COUNTER") }

        item {
            FeatureActionCard(
                title = "Auto Print",
                subtitle = "Customers scan your shop QR code to upload & print (Pay at Counter Only)",
                icon = Icons.Rounded.QrCodeScanner,
                badgeText = if (pendingAutoPrintCount > 0) "$pendingAutoPrintCount NEW" else "QR COUNTER",
                badgeColor = if (pendingAutoPrintCount > 0) StatusGreen.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer,
                badgeTextColor = if (pendingAutoPrintCount > 0) StatusGreen else MaterialTheme.colorScheme.primary,
                onClick = onNavigateAutoPrint,
                testTagName = "card_auto_print_qr"
            )
        }

        // Section: ID & Aadhaar Printing
        item { DashboardSectionLabel("CARDS & IDENTITY") }

        item {
            FeatureActionCard(
                title = "ID Card Printing",
                subtitle = "Front & back upload, crop, ISO CR80 resize & multi-card A4 layout",
                icon = Icons.Rounded.Badge,
                onClick = { onNavigateIdCard(false) },
                testTagName = "card_id_print"
            )
        }

        item {
            FeatureActionCard(
                title = "Aadhaar Printing",
                subtitle = "Import e-Aadhaar PDF or images, smart card crop & A4 print locally",
                icon = Icons.Rounded.VerifiedUser,
                badgeText = "OFFLINE",
                badgeColor = StatusGreen.copy(alpha = 0.15f),
                badgeTextColor = StatusGreen,
                onClick = { onNavigateIdCard(true) },
                testTagName = "card_aadhaar_print"
            )
        }

        // Section: PDF Studio
        item { DashboardSectionLabel("PDF MANAGEMENT") }

        item {
            FeatureActionCard(
                title = "PDF Tools",
                subtitle = "View, merge, split, compress, rotate, delete, rearrange & extract",
                icon = Icons.Rounded.PictureAsPdf,
                onClick = { onNavigatePdfTools(0) },
                testTagName = "card_pdf_tools"
            )
        }

        item {
            FeatureActionCard(
                title = "Image to PDF",
                subtitle = "Select multiple photos, reorder, crop, rotate & create A4 PDF",
                icon = Icons.Rounded.Image,
                onClick = { onNavigatePdfTools(5) },
                testTagName = "card_image_to_pdf"
            )
        }

        item {
            FeatureActionCard(
                title = "PDF to Image",
                subtitle = "Convert PDF pages or ranges to crisp JPG & PNG saved to Gallery",
                icon = Icons.Rounded.AutoAwesome,
                onClick = { onNavigatePdfTools(4) },
                testTagName = "card_pdf_to_image"
            )
        }

        // Section: 3-Mode Scanner & HP Scanner
        item { DashboardSectionLabel("DOCUMENT & HP SCANNER") }

        item {
            FeatureActionCard(
                title = "Document Scanner",
                subtitle = "Camera edge detect, perspective warp, multi-page scan to PDF",
                icon = Icons.Rounded.DocumentScanner,
                onClick = { onNavigateScanner(0) },
                testTagName = "card_doc_scanner"
            )
        }

        item {
            FeatureActionCard(
                title = "Image Scanner",
                subtitle = "Capture or import, manual crop, rotate, brightness & contrast",
                icon = Icons.Rounded.CameraAlt,
                onClick = { onNavigateScanner(1) },
                testTagName = "card_img_scanner"
            )
        }

        item {
            FeatureActionCard(
                title = "PDF Scanner & Scan-to-Print",
                subtitle = "Instant photocopy mode & direct HP All-in-One eSCL scanner",
                icon = Icons.Rounded.Scanner,
                badgeText = "HP eSCL",
                badgeColor = HpBrandBlue.copy(alpha = 0.14f),
                badgeTextColor = HpBrandBlue,
                onClick = { onNavigateScanner(2) },
                testTagName = "card_scan_print"
            )
        }

        // Section: Printers, Jobs & Settings
        item { DashboardSectionLabel("PRINTERS, JOBS & SETTINGS") }

        item {
            FeatureActionCard(
                title = "Find & Connect Printers",
                subtitle = "Discover nearby HP, Wi-Fi IPP & USB OTG printers, test & manage connections",
                icon = Icons.Rounded.Router,
                badgeText = "$nearbyCount",
                onClick = { onNavigatePrinters("ALL") },
                testTagName = "card_printer_manager"
            )
        }

        item {
            FeatureActionCard(
                title = "Current Print Jobs",
                subtitle = "Live monitor: Sending / Sent / Printing / Completed / Failed with Cancel & Retry",
                icon = Icons.Rounded.Print,
                badgeText = if (livePrintState.phase != PrintPhase.IDLE) "LIVE" else null,
                onClick = onNavigateLivePrint,
                testTagName = "card_current_print_jobs"
            )
        }

        item {
            FeatureActionCard(
                title = "Print Queue & History",
                subtitle = "View submitted timestamps, status, retry failed jobs & reprint past documents",
                icon = Icons.Rounded.History,
                onClick = onNavigateQueueHistory,
                testTagName = "card_queue_history"
            )
        }

        item {
            FeatureActionCard(
                title = "Printer Settings & App Settings",
                subtitle = "Default printer, paper size, orientation, notifications, storage & privacy",
                icon = Icons.Rounded.Tune,
                onClick = onNavigateSettings,
                testTagName = "card_settings"
            )
        }

        item {
            FeatureActionCard(
                title = "File Manager",
                subtitle = "Browse local folders, create folders, rename, organize & share",
                icon = Icons.Rounded.FolderOpen,
                onClick = onNavigateFiles,
                testTagName = "card_file_manager"
            )
        }

        item {
            FeatureActionCard(
                title = "App Themes",
                subtitle = "Switch instantly: Full White, Light, Dark & Classic Sunrise themes",
                icon = Icons.Rounded.Palette,
                badgeText = "4 THEMES",
                onClick = onNavigateThemes,
                testTagName = "card_themes"
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun DashboardSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun QuickChipPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 1.dp,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
