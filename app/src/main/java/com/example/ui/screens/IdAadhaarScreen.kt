package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.IdCardAadhaarEngine
import com.example.engine.ImageProcessingEngine
import com.example.engine.PdfProcessingEngine
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.theme.StatusGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun IdAadhaarScreen(
    viewModel: EasyPrintViewModel,
    initialAadhaarMode: Boolean = false,
    onPrintFile: (File) -> Unit
) {
    val scope = rememberCoroutineScope()
    var isAadhaarMode by remember(initialAadhaarMode) { mutableStateOf(initialAadhaarMode) }

    var frontBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var backBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var a4PreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var savedPdfFile by remember { mutableStateOf<File?>(null) }

    var cardWidthMm by remember { mutableFloatStateOf(85.6f) }
    var cardHeightMm by remember { mutableFloatStateOf(54.0f) }
    var arrangement by remember { mutableStateOf(IdCardAadhaarEngine.CardArrangement.SIDE_BY_SIDE) }
    var copiesPerSheet by remember { mutableIntStateOf(1) }
    var showCutGuides by remember { mutableStateOf(true) }
    var showBorder by remember { mutableStateOf(true) }
    var cropTrimPercent by remember { mutableFloatStateOf(0f) }

    val config = IdCardAadhaarEngine.CardLayoutConfig(
        cardWidthMm = cardWidthMm,
        cardHeightMm = cardHeightMm,
        arrangement = arrangement,
        copiesPerSheet = copiesPerSheet,
        showCutGuides = showCutGuides,
        showCardBorder = showBorder
    )

    fun cropTrim(bmp: Bitmap?, insetFrac: Float): Bitmap? {
        if (bmp == null || insetFrac <= 0.005f) return bmp
        val dx = (bmp.width * insetFrac).toInt().coerceIn(0, bmp.width / 4)
        val dy = (bmp.height * insetFrac).toInt().coerceIn(0, bmp.height / 4)
        return Bitmap.createBitmap(bmp, dx, dy, (bmp.width - dx * 2).coerceAtLeast(10), (bmp.height - dy * 2).coerceAtLeast(10))
    }

    LaunchedEffect(frontBitmap, backBitmap, config, cropTrimPercent) {
        if (frontBitmap != null || backBitmap != null) {
            a4PreviewBitmap = withContext(Dispatchers.Default) {
                val f = cropTrim(frontBitmap, cropTrimPercent)
                val b = cropTrim(backBitmap, cropTrimPercent)
                IdCardAadhaarEngine.renderA4CardSheetBitmap(f, b, config, dpi = 96)
            }
        }
    }

    val pickFront = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            viewModel.repository.importUriToWorkspace(uri, if (isAadhaarMode) "Aadhaar" else "ID_Cards", "front")
                .onSuccess { file ->
                    frontBitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath) }
                }
        }
    }

    val pickBack = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            viewModel.repository.importUriToWorkspace(uri, if (isAadhaarMode) "Aadhaar" else "ID_Cards", "back")
                .onSuccess { file ->
                    backBitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath) }
                }
        }
    }

    val pickAadhaarPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            viewModel.repository.importUriToWorkspace(uri, "Aadhaar", "aadhaar_doc").onSuccess { file ->
                val fullPage = PdfProcessingEngine.renderPageBitmap(file, 0, 1400)
                if (fullPage != null) {
                    val (front, back) = withContext(Dispatchers.Default) {
                        IdCardAadhaarEngine.extractSmartAadhaarFrontBack(fullPage)
                    }
                    frontBitmap = front
                    backBitmap = back
                    viewModel.showMessage("Auto-cropped Aadhaar Front & Back locally on device!")
                } else {
                    viewModel.showMessage("Could not render Aadhaar PDF (if password-protected, export unlocked PDF first).")
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("id_aadhaar_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Mode switcher: ID Card vs Aadhaar
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = !isAadhaarMode,
                    onClick = { isAadhaarMode = false },
                    leadingIcon = { Icon(Icons.Rounded.Badge, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("ID Card Studio") }
                )
                FilterChip(
                    selected = isAadhaarMode,
                    onClick = { isAadhaarMode = true },
                    leadingIcon = { Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("Aadhaar Printing") }
                )
            }
        }

        // Strict Offline Privacy Banner for Aadhaar
        if (isAadhaarMode) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StatusGreen.copy(alpha = 0.13f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = "Local privacy", tint = StatusGreen)
                        Text(
                            text = "100% Local & Private Aadhaar Processing. Zero internet or cloud upload — all cropping and PDF generation happens strictly on your device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Upload Front & Back / Import Aadhaar PDF Card
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (isAadhaarMode) "1. Import Aadhaar PDF or Front/Back Images" else "1. Upload ID Card Front & Back",
                        style = MaterialTheme.typography.titleSmall
                    )

                    if (isAadhaarMode) {
                        EasyPrintPrimaryButton(
                            text = "Import e-Aadhaar PDF (Smart Card Crop)",
                            icon = Icons.Rounded.AutoFixHigh,
                            onClick = { pickAadhaarPdf.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CardUploadTile(
                            label = "Front Side",
                            bitmap = frontBitmap,
                            onPick = {
                                pickFront.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onRotate = {
                                frontBitmap = frontBitmap?.let { ImageProcessingEngine.rotateBitmap(it, 90) }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        CardUploadTile(
                            label = "Back Side",
                            bitmap = backBitmap,
                            onPick = {
                                pickBack.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onRotate = {
                                backBitmap = backBitmap?.let { ImageProcessingEngine.rotateBitmap(it, 90) }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Dimensions, Crop & A4 Arrangement Card
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("2. Dimensions, Crop & A4 Arrangement", style = MaterialTheme.typography.titleSmall)

                    Text("Edge Crop Trim: ${(cropTrimPercent * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = cropTrimPercent,
                        onValueChange = { cropTrimPercent = it },
                        valueRange = 0f..0.20f
                    )

                    Text("Card Width: ${"%.1f".format(cardWidthMm)} mm  •  Height: ${"%.1f".format(cardHeightMm)} mm", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = cardWidthMm in 85f..86f && cardHeightMm in 53.5f..54.5f,
                            onClick = { cardWidthMm = 85.6f; cardHeightMm = 54.0f },
                            label = { Text("ISO CR80 (85.6×54mm)") }
                        )
                        FilterChip(
                            selected = cardWidthMm > 92f,
                            onClick = { cardWidthMm = 95.0f; cardHeightMm = 60.0f },
                            label = { Text("Large (95×60mm)") }
                        )
                    }
                    Slider(value = cardWidthMm, onValueChange = { cardWidthMm = it }, valueRange = 60f..110f)
                    Slider(value = cardHeightMm, onValueChange = { cardHeightMm = it }, valueRange = 40f..75f)

                    Text("Front / Back Arrangement", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IdCardAadhaarEngine.CardArrangement.entries.forEach { arr ->
                            FilterChip(
                                selected = arrangement == arr,
                                onClick = { arrangement = arr },
                                label = { Text(arr.label) }
                            )
                        }
                    }

                    Text("Cards / Pairs per A4 Sheet", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3, 4).forEach { count ->
                            FilterChip(
                                selected = copiesPerSheet == count,
                                onClick = { copiesPerSheet = count },
                                label = { Text("$count on A4") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Trim / Cut Guides", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = showCutGuides, onCheckedChange = { showCutGuides = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Card Outline Border", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = showBorder, onCheckedChange = { showBorder = it })
                    }
                }
            }
        }

        // Live A4 Print Preview Card
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("3. Live A4 Print Preview", style = MaterialTheme.typography.titleSmall)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(210f / 297f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val preview = a4PreviewBitmap
                        if (preview != null) {
                            Image(
                                bitmap = preview.asImageBitmap(),
                                contentDescription = "A4 ID Card print preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                "Upload front & back card images to preview exact A4 placement",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            enabled = frontBitmap != null || backBitmap != null,
                            onClick = {
                                scope.launch {
                                    val sub = if (isAadhaarMode) "Aadhaar" else "ID_Cards"
                                    val prefix = if (isAadhaarMode) "Aadhaar_A4" else "IDCard_A4"
                                    val out = File(File(viewModel.repository.workspaceRoot, sub), "${prefix}_${System.currentTimeMillis() % 10000}.pdf")
                                    IdCardAadhaarEngine.saveA4CardSheetPdf(
                                        cropTrim(frontBitmap, cropTrimPercent),
                                        cropTrim(backBitmap, cropTrimPercent),
                                        config,
                                        out
                                    ).fold(
                                        onSuccess = {
                                            savedPdfFile = it
                                            viewModel.refreshFiles()
                                            viewModel.showMessage("Saved locally to EasyPrint/$sub/${it.name}")
                                        },
                                        onFailure = { viewModel.showMessage("Save failed: ${it.message}") }
                                    )
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save PDF")
                        }
                        EasyPrintPrimaryButton(
                            text = "Direct Print",
                            icon = Icons.Rounded.Print,
                            enabled = frontBitmap != null || backBitmap != null,
                            onClick = {
                                scope.launch {
                                    val sub = if (isAadhaarMode) "Aadhaar" else "ID_Cards"
                                    val out = File(File(viewModel.repository.workspaceRoot, sub), "PrintCard_${System.currentTimeMillis()}.pdf")
                                    IdCardAadhaarEngine.saveA4CardSheetPdf(
                                        cropTrim(frontBitmap, cropTrimPercent),
                                        cropTrim(backBitmap, cropTrimPercent),
                                        config,
                                        out
                                    ).onSuccess {
                                        savedPdfFile = it
                                        onPrintFile(it)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    savedPdfFile?.let { file ->
                        OutlinedButton(
                            onClick = { viewModel.shareFile(file) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share ${file.name}")
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun CardUploadTile(
    label: String,
    bitmap: Bitmap?,
    onPick: () -> Unit,
    onRotate: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.58f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Image, contentDescription = label, tint = MaterialTheme.colorScheme.primary)
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onPick,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (bitmap == null) "Upload" else "Change", style = MaterialTheme.typography.labelSmall)
            }
            if (bitmap != null) {
                IconButton(onClick = onRotate, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate $label", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
