package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Scanner
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.FeatureActionCard
import com.example.ui.theme.HpBrandBlue
import com.example.ui.theme.StatusGreen

@Composable
fun ToolsHubScreen(
    onOpenPdfTools: (Int) -> Unit,
    onOpenPhotoStudio: (String) -> Unit,
    onOpenIdCard: (Boolean) -> Unit,
    onOpenScanner: (Int) -> Unit,
    onOpenFiles: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenThemes: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("tools_hub_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            FeatureActionCard(
                title = "Photo Editor & Multi-Photo Studio",
                subtitle = "Upload multiple photos, rotate, resize, brightness, contrast, text & annotations",
                icon = Icons.Rounded.PhotoLibrary,
                badgeText = "EDIT",
                onClick = { onOpenPhotoStudio("EDIT") }
            )
        }
        item {
            FeatureActionCard(
                title = "Interactive Image Cropper",
                subtitle = "Manual draggable crop corners, A4 / Passport / ID presets, save or print",
                icon = Icons.Rounded.Crop,
                badgeText = "CROP",
                onClick = { onOpenPhotoStudio("CROP") }
            )
        }
        item {
            FeatureActionCard(
                title = "PDF Tools (Merge, Split, Compress, Edit)",
                subtitle = "View, rotate, delete, rearrange, extract, merge, split & compress PDFs",
                icon = Icons.Rounded.PictureAsPdf,
                onClick = { onOpenPdfTools(0) }
            )
        }
        item {
            FeatureActionCard(
                title = "Image to PDF Converter",
                subtitle = "Combine multiple photos with crop, rotate, A4 & margins",
                icon = Icons.Rounded.Image,
                onClick = { onOpenPdfTools(5) }
            )
        }
        item {
            FeatureActionCard(
                title = "PDF to Image Converter",
                subtitle = "Export PDF pages to JPG or PNG and save to Gallery",
                icon = Icons.Rounded.AutoAwesome,
                onClick = { onOpenPdfTools(4) }
            )
        }
        item {
            FeatureActionCard(
                title = "ID Card Printing Studio",
                subtitle = "Front & back upload, ISO CR80 resize & multi-card A4 layout",
                icon = Icons.Rounded.Badge,
                onClick = { onOpenIdCard(false) }
            )
        }
        item {
            FeatureActionCard(
                title = "Aadhaar Printing (100% Private)",
                subtitle = "Import e-Aadhaar PDF or images with smart local card crop",
                icon = Icons.Rounded.VerifiedUser,
                badgeText = "LOCAL",
                badgeColor = StatusGreen.copy(alpha = 0.15f),
                badgeTextColor = StatusGreen,
                onClick = { onOpenIdCard(true) }
            )
        }
        item {
            FeatureActionCard(
                title = "Document Scanner (Mode 1)",
                subtitle = "Edge detection, perspective correction & multi-page PDF",
                icon = Icons.Rounded.DocumentScanner,
                onClick = { onOpenScanner(0) }
            )
        }
        item {
            FeatureActionCard(
                title = "Image Scanner (Mode 2)",
                subtitle = "Capture, crop, rotate, adjust brightness/contrast & save JPG/PNG",
                icon = Icons.Rounded.CameraAlt,
                onClick = { onOpenScanner(1) }
            )
        }
        item {
            FeatureActionCard(
                title = "Scan & Print + HP eSCL Scanner",
                subtitle = "Instant photocopy mode & direct HP All-in-One Wi-Fi scanning",
                icon = Icons.Rounded.Scanner,
                badgeText = "HP eSCL",
                badgeColor = HpBrandBlue.copy(alpha = 0.14f),
                badgeTextColor = HpBrandBlue,
                onClick = { onOpenScanner(3) }
            )
        }
        item {
            FeatureActionCard(
                title = "File Manager",
                subtitle = "Create folders, import, rename, delete, share & print locally",
                icon = Icons.Rounded.FolderOpen,
                onClick = onOpenFiles
            )
        }
        item {
            FeatureActionCard(
                title = "Print Queue & History",
                subtitle = "Active queue, cancel, retry failed jobs & reprint history",
                icon = Icons.Rounded.History,
                onClick = onOpenQueue
            )
        }
        item {
            FeatureActionCard(
                title = "App Themes",
                subtitle = "Full White, Light, Dark & Classic Sunrise themes with instant preview",
                icon = Icons.Rounded.Palette,
                badgeText = "4 THEMES",
                onClick = onOpenThemes
            )
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
