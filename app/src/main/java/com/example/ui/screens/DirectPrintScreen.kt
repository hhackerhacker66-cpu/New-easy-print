package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppSettings
import com.example.data.model.ColorMode
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PaperSize
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintOrientation
import com.example.data.model.PrinterStatus
import com.example.engine.A4PaperLayoutEngine
import com.example.engine.PdfProcessingEngine
import com.example.engine.PhotoEditorEngine
import com.example.printing.PrintDocumentFormatter
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class DirectPrintStage {
    CHOOSE_SOURCE,
    EDIT_PHOTO,
    A4_PAPER_PREVIEW
}

private enum class PaperDragTarget {
    NONE, MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
}

@Composable
fun DirectPrintScreen(
    viewModel: EasyPrintViewModel,
    mode: String,
    printers: List<DiscoveredPrinter>,
    activePrinter: DiscoveredPrinter?,
    settings: AppSettings,
    onOpenPrinters: () -> Unit,
    onNavigateLivePrint: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableStateOf(DirectPrintStage.CHOOSE_SOURCE) }
    var selectedFile by remember { mutableStateOf<File?>(null) }
    var isPdfDocument by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }

    // Photo editing state (Step 2 + Step 3)
    var rawPhotoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var processedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cropRect by remember { mutableStateOf(PhotoEditorEngine.NormalizedCropRect()) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var isGrayscale by remember { mutableStateOf(false) }
    var editResizePercent by remember { mutableFloatStateOf(100f) }
    var isCropActiveInEdit by remember { mutableStateOf(false) }
    var showPreviewCropDialog by remember { mutableStateOf(false) }

    // PDF preview & page selection state
    var pdfTotalPages by remember { mutableIntStateOf(1) }
    var pdfPreviewPageIdx by remember { mutableIntStateOf(0) }
    var pdfPageSelectionMode by remember { mutableStateOf("ALL") } // ALL, CURRENT, CUSTOM
    var pdfCustomRangeText by remember { mutableStateOf("") }

    // White A4 Paper Preview state (exact millimeters on 210 x 297 mm A4)
    var placementMm by remember { mutableStateOf(A4PaperLayoutEngine.A4PlacementMm()) }
    var isPositionLocked by remember { mutableStateOf(false) }
    var lockAspectRatio by remember { mutableStateOf(true) }
    var showDimensionsPanel by remember { mutableStateOf(false) }

    // Printer & Copies state
    var copies by remember(settings) { mutableIntStateOf(settings.defaultCopies) }
    var showPrinterDialog by remember { mutableStateOf(false) }
    var chosenPrinter by remember(activePrinter, printers) {
        mutableStateOf(activePrinter ?: printers.firstOrNull())
    }

    // Handle back navigation smoothly inside the 3-stage Direct Print workflow
    BackHandler(enabled = stage != DirectPrintStage.CHOOSE_SOURCE) {
        stage = when (stage) {
            DirectPrintStage.A4_PAPER_PREVIEW -> if (isPdfDocument) DirectPrintStage.CHOOSE_SOURCE else DirectPrintStage.EDIT_PHOTO
            DirectPrintStage.EDIT_PHOTO -> DirectPrintStage.CHOOSE_SOURCE
            DirectPrintStage.CHOOSE_SOURCE -> DirectPrintStage.CHOOSE_SOURCE
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            rawPhotoBitmap?.takeIf { !it.isRecycled }?.recycle()
            processedPreviewBitmap?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    fun refreshProcessedPhotoBitmap(recenterPlacement: Boolean = false) {
        val file = selectedFile ?: return
        if (isPdfDocument) return
        scope.launch {
            val old = processedPreviewBitmap
            val rendered = A4PaperLayoutEngine.renderProcessedPhotoBitmap(
                sourceFile = file,
                crop = cropRect,
                rotationDegrees = rotationDegrees,
                grayscale = isGrayscale,
                maxDimension = 1400
            )
            processedPreviewBitmap = rendered
            if (old != null && old !== rendered && !old.isRecycled) old.recycle()
            if (recenterPlacement && rendered != null) {
                placementMm = A4PaperLayoutEngine.centeredFitOnA4(
                    contentWidth = rendered.width,
                    contentHeight = rendered.height,
                    marginMm = 14f,
                    scaleFactor = (editResizePercent / 100f).coerceIn(0.3f, 1.0f)
                )
            }
        }
    }

    fun renderPdfPageForPreview(file: File, pageIdx: Int, recenterPlacement: Boolean = false) {
        scope.launch {
            isBusy = true
            val old = processedPreviewBitmap
            val bmp = PdfProcessingEngine.renderPageBitmap(file, pageIdx, 1200)
            val finalBmp = if (bmp != null && rotationDegrees % 360 != 0) {
                withContext(Dispatchers.IO) {
                    val m = android.graphics.Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                    val rot = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    if (rot !== bmp) bmp.recycle()
                    rot
                }
            } else bmp
            processedPreviewBitmap = finalBmp
            if (old != null && old !== finalBmp && !old.isRecycled) old.recycle()
            if (recenterPlacement && finalBmp != null) {
                placementMm = A4PaperLayoutEngine.centeredFitOnA4(
                    contentWidth = finalBmp.width,
                    contentHeight = finalBmp.height,
                    marginMm = 8f,
                    scaleFactor = 1f
                )
            }
            isBusy = false
        }
    }

    fun loadSelectedFile(file: File) {
        selectedFile = file
        val pdf = file.extension.equals("pdf", ignoreCase = true)
        isPdfDocument = pdf
        cropRect = PhotoEditorEngine.NormalizedCropRect()
        rotationDegrees = 0
        isGrayscale = false
        editResizePercent = 100f
        isPositionLocked = false
        lockAspectRatio = true
        isCropActiveInEdit = false

        if (pdf) {
            scope.launch {
                isBusy = true
                pdfTotalPages = PdfProcessingEngine.getPageCount(file).coerceAtLeast(1)
                pdfPreviewPageIdx = 0
                pdfPageSelectionMode = "ALL"
                pdfCustomRangeText = "1-$pdfTotalPages"
                stage = DirectPrintStage.A4_PAPER_PREVIEW
                renderPdfPageForPreview(file, 0, recenterPlacement = true)
            }
        } else {
            scope.launch {
                isBusy = true
                val oldRaw = rawPhotoBitmap
                val decoded = withContext(Dispatchers.IO) {
                    PhotoEditorEngine.decodeSampledBitmap(file, maxSide = 1400)
                }
                rawPhotoBitmap = decoded
                if (oldRaw != null && oldRaw !== decoded && !oldRaw.isRecycled) oldRaw.recycle()
                if (decoded != null) {
                    placementMm = A4PaperLayoutEngine.centeredFitOnA4(
                        contentWidth = decoded.width,
                        contentHeight = decoded.height,
                        marginMm = 14f,
                        scaleFactor = 1f
                    )
                }
                stage = DirectPrintStage.EDIT_PHOTO
                refreshProcessedPhotoBitmap(recenterPlacement = true)
                isBusy = false
            }
        }
    }

    // Consume any pre-queued file (e.g., from File Manager, Scanner, ID/Aadhaar, or Share Intent)
    LaunchedEffect(Unit) {
        viewModel.consumePendingDirectPrintFile()?.let { pending ->
            loadSelectedFile(pending)
        }
    }

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            viewModel.repository.importUriToWorkspace(uri, "Documents", "direct_pdf").onSuccess { file ->
                loadSelectedFile(file)
                viewModel.refreshFiles()
            }.onFailure {
                viewModel.showMessage("Could not open PDF: ${it.message}")
            }
            isBusy = false
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            viewModel.repository.importUriToWorkspace(uri, "Images", "direct_photo").onSuccess { file ->
                loadSelectedFile(file)
                viewModel.refreshFiles()
            }.onFailure {
                viewModel.showMessage("Could not open photo: ${it.message}")
            }
            isBusy = false
        }
    }

    fun executePrintNow() {
        val file = selectedFile ?: return
        val printer = chosenPrinter
        if (printer == null) {
            showPrinterDialog = true
            viewModel.showMessage("Select or connect a Wi-Fi or USB OTG printer to print")
            return
        }
        scope.launch {
            isBusy = true
            val outPdf = File(context.cacheDir, "a4_direct_print_${System.currentTimeMillis()}.pdf")
            val renderResult = if (isPdfDocument) {
                val pagesToPrint = when (pdfPageSelectionMode) {
                    "CURRENT" -> listOf(pdfPreviewPageIdx)
                    "CUSTOM" -> PrintDocumentFormatter.parsePageRange(pdfCustomRangeText, pdfTotalPages)
                    else -> (0 until pdfTotalPages).toList()
                }
                A4PaperLayoutEngine.renderPdfPagesOnA4Pdf(
                    sourcePdf = file,
                    selectedPageIndices = pagesToPrint,
                    rotationDegrees = rotationDegrees,
                    grayscale = isGrayscale,
                    placementMm = placementMm,
                    outputFile = outPdf
                )
            } else {
                A4PaperLayoutEngine.renderPhotoOnA4Pdf(
                    sourceFile = file,
                    crop = cropRect,
                    rotationDegrees = rotationDegrees,
                    grayscale = isGrayscale,
                    placementMm = placementMm,
                    outputFile = outPdf
                )
            }
            isBusy = false

            renderResult.fold(
                onSuccess = { printableA4Pdf ->
                    val opts = PrintJobOptions(
                        copies = copies,
                        paperSize = PaperSize.A4,
                        quality = settings.defaultQuality,
                        colorMode = if (isGrayscale) ColorMode.GRAYSCALE else ColorMode.COLOR,
                        orientation = PrintOrientation.PORTRAIT
                    )
                    viewModel.startDirectPrint(
                        printer = printer,
                        file = printableA4Pdf,
                        documentName = file.name,
                        mimeType = "application/pdf",
                        options = opts,
                        onNavigateLivePrint = onNavigateLivePrint
                    )
                },
                onFailure = { err ->
                    viewModel.showMessage("Failed to prepare A4 print output: ${err.message}")
                }
            )
        }
    }

    when (stage) {
        // =====================================================================
        // STEP 1: SELECT PDF OR SELECT PHOTO (ONLY TWO CLEAN OPTIONS)
        // =====================================================================
        DirectPrintStage.CHOOSE_SOURCE -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
                    .testTag("direct_print_screen"),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Connected Printer Status Pill
                PrinterQuickHeaderCard(
                    printer = chosenPrinter,
                    printersCount = printers.size,
                    onClick = { showPrinterDialog = true }
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "What would you like to print?",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Choose a PDF document or a photo from your gallery to preview on white A4 paper and print directly.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Option 1: Select PDF
                LargeSourceSelectionCard(
                    title = "Select PDF",
                    subtitle = "Open PDF file picker • Preview on white A4 paper, select pages & print",
                    icon = Icons.Rounded.PictureAsPdf,
                    accentColor = DirectPrintBlueAccent,
                    onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                    testTagName = "select_pdf_button"
                )

                // Option 2: Select Photo
                LargeSourceSelectionCard(
                    title = "Select Photo",
                    subtitle = "Open Android gallery • Crop, resize, Black & White, position on A4 & print",
                    icon = Icons.Rounded.PhotoLibrary,
                    accentColor = DirectPrintBlueAccent,
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    testTagName = "select_image_button"
                )

                if (isBusy) {
                    Spacer(modifier = Modifier.height(8.dp))
                    CircularProgressIndicator()
                }
            }
        }

        // =====================================================================
        // STEP 2: PHOTO EDITING (CROP, RESIZE, BLACK & WHITE, ORIGINAL, ROTATE -> NEXT)
        // =====================================================================
        DirectPrintStage.EDIT_PHOTO -> {
            val grayFilter = remember(isGrayscale) {
                if (isGrayscale) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("direct_print_edit_photo_stage")
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header + Change Photo
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Edit Photo", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                selectedFile?.name ?: "Selected Photo",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Change")
                        }
                    }

                    // Live Photo Canvas (Interactive 4-corner Crop OR Preview)
                    EasyPrintCard(contentPadding = PaddingValues(12.dp)) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (isCropActiveInEdit && rawPhotoBitmap != null) {
                                Text(
                                    "Drag blue corners to crop • Tap Done Crop when finished",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DirectPrintBlueAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                                InteractiveCropSurface(
                                    bitmap = rawPhotoBitmap!!,
                                    crop = cropRect,
                                    onCropChange = { cropRect = it }
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        "Full" to null,
                                        "1:1" to 1f,
                                        "4:3" to 4f / 3f,
                                        "A4" to (210f / 297f),
                                        "Passport" to (35f / 45f),
                                        "ID" to (85.6f / 54f)
                                    ).forEach { (lbl, ratio) ->
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                val bmp = rawPhotoBitmap ?: return@FilterChip
                                                cropRect = if (ratio == null) PhotoEditorEngine.NormalizedCropRect()
                                                else PhotoEditorEngine.aspectRatioCrop(bmp.width, bmp.height, ratio)
                                            },
                                            label = { Text(lbl) }
                                        )
                                    }
                                }
                                EasyPrintPrimaryButton(
                                    text = "Done Crop",
                                    icon = Icons.Rounded.Crop,
                                    onClick = {
                                        isCropActiveInEdit = false
                                        refreshProcessedPhotoBitmap(recenterPlacement = true)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(0.9f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val bmp = processedPreviewBitmap ?: rawPhotoBitmap
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Edited photo preview",
                                            contentScale = ContentScale.Fit,
                                            colorFilter = grayFilter,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(8.dp)
                                        )
                                    } else {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                        }
                    }

                    // Quick Edit Controls: Crop, Rotate, Black & White, Original, Resize
                    EasyPrintCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { isCropActiveInEdit = !isCropActiveInEdit },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("edit_crop_button")
                                ) {
                                    Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isCropActiveInEdit) "Cropping" else "Crop")
                                }
                                OutlinedButton(
                                    onClick = {
                                        rotationDegrees = (rotationDegrees + 90) % 360
                                        refreshProcessedPhotoBitmap(recenterPlacement = true)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("edit_rotate_button")
                                ) {
                                    Icon(Icons.Rounded.Rotate90DegreesCw, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Rotate ${rotationDegrees}°")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = isGrayscale,
                                    onClick = {
                                        isGrayscale = true
                                        refreshProcessedPhotoBitmap(recenterPlacement = false)
                                    },
                                    label = { Text("Black & White") },
                                    leadingIcon = { Icon(Icons.Rounded.Contrast, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("edit_grayscale_chip")
                                )
                                FilterChip(
                                    selected = !isGrayscale,
                                    onClick = {
                                        isGrayscale = false
                                        refreshProcessedPhotoBitmap(recenterPlacement = false)
                                    },
                                    label = { Text("Original") },
                                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("edit_original_chip")
                                )
                            }

                            // Resize Slider (controls initial size on A4 paper)
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Resize on A4 Paper", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        "${editResizePercent.roundToInt()}% (${placementMm.widthMm.roundToInt()} × ${placementMm.heightMm.roundToInt()} mm)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = DirectPrintBlueAccent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Slider(
                                    value = editResizePercent,
                                    onValueChange = { pct ->
                                        editResizePercent = pct
                                        val bmp = processedPreviewBitmap ?: rawPhotoBitmap
                                        if (bmp != null) {
                                            placementMm = A4PaperLayoutEngine.centeredFitOnA4(
                                                contentWidth = bmp.width,
                                                contentHeight = bmp.height,
                                                marginMm = 14f,
                                                scaleFactor = (pct / 100f).coerceIn(0.25f, 1.0f)
                                            )
                                        }
                                    },
                                    valueRange = 25f..100f
                                )
                            }
                        }
                    }
                }

                // Bottom NEXT Bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp
                ) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Button(
                                onClick = {
                                    isCropActiveInEdit = false
                                    refreshProcessedPhotoBitmap(recenterPlacement = true)
                                    stage = DirectPrintStage.A4_PAPER_PREVIEW
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DirectPrintBlueAccent,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(vertical = 15.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("photo_edit_next_button")
                            ) {
                                Text("Next — White A4 Paper Preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }

        // =====================================================================
        // STEP 3: WHITE A4 PAPER PRINT PREVIEW EDITOR + BOTTOM 6 CONTROLS
        // =====================================================================
        DirectPrintStage.A4_PAPER_PREVIEW -> {
            val contentAspect = remember(processedPreviewBitmap) {
                val b = processedPreviewBitmap
                if (b != null && b.height > 0) b.width.toFloat() / b.height.toFloat() else (210f / 297f)
            }
            val grayFilter = remember(isGrayscale) {
                if (isGrayscale) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("a4_paper_preview_screen")
            ) {
                // Compact Top Bar: Printer Selector, Copies, Lock Position, Aspect Lock, W×H mm
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Printer Pill
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showPrinterDialog = true }
                                    .testTag("a4_printer_selector_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (chosenPrinter?.connectionType == ConnectionType.USB_OTG) Icons.Rounded.Usb else Icons.Rounded.Wifi,
                                        contentDescription = "Printer",
                                        tint = if (chosenPrinter != null) StatusGreen else StatusAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = chosenPrinter?.name ?: "Connect Printer",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            // Compact Copies Stepper
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { if (copies > 1) copies-- },
                                        modifier = Modifier.size(34.dp)
                                    ) { Icon(Icons.Rounded.Remove, contentDescription = "Decrease copies", modifier = Modifier.size(16.dp)) }
                                    Text(
                                        text = "$copies",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                    IconButton(
                                        onClick = { if (copies < 99) copies++ },
                                        modifier = Modifier.size(34.dp)
                                    ) { Icon(Icons.Rounded.Add, contentDescription = "Increase copies", modifier = Modifier.size(16.dp)) }
                                }
                            }
                        }

                        // Compact Tools Row: Lock Position, Aspect Ratio Lock, W×H (mm) Fine Adjust, PDF Page Picker
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = isPositionLocked,
                                onClick = { isPositionLocked = !isPositionLocked },
                                label = { Text(if (isPositionLocked) "Locked" else "Unlock") },
                                leadingIcon = {
                                    Icon(
                                        if (isPositionLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                modifier = Modifier.testTag("a4_lock_position_chip")
                            )
                            FilterChip(
                                selected = lockAspectRatio,
                                onClick = { lockAspectRatio = !lockAspectRatio },
                                label = { Text(if (lockAspectRatio) "Ratio Lock" else "Free W×H") },
                                leadingIcon = { Icon(Icons.Rounded.AspectRatio, contentDescription = null, modifier = Modifier.size(15.dp)) }
                            )
                            FilterChip(
                                selected = showDimensionsPanel,
                                onClick = { showDimensionsPanel = !showDimensionsPanel },
                                label = { Text("Size (mm)") },
                                leadingIcon = { Icon(Icons.Rounded.Straighten, contentDescription = null, modifier = Modifier.size(15.dp)) }
                            )
                            if (isPdfDocument && pdfTotalPages > 1) {
                                FilterChip(
                                    selected = pdfPageSelectionMode == "ALL",
                                    onClick = { pdfPageSelectionMode = "ALL" },
                                    label = { Text("All ($pdfTotalPages)") }
                                )
                                FilterChip(
                                    selected = pdfPageSelectionMode == "CURRENT",
                                    onClick = { pdfPageSelectionMode = "CURRENT" },
                                    label = { Text("Pg ${pdfPreviewPageIdx + 1}") }
                                )
                                FilterChip(
                                    selected = pdfPageSelectionMode == "CUSTOM",
                                    onClick = { pdfPageSelectionMode = "CUSTOM" },
                                    label = { Text("Range") }
                                )
                            }
                        }

                        // Optional Custom PDF Page Range input
                        if (isPdfDocument && pdfTotalPages > 1 && pdfPageSelectionMode == "CUSTOM") {
                            OutlinedTextField(
                                value = pdfCustomRangeText,
                                onValueChange = { pdfCustomRangeText = it },
                                label = { Text("Pages to print (e.g. 1-3, 5 of $pdfTotalPages)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Optional Fine Width / Height (mm) Sliders
                        if (showDimensionsPanel) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Width: ${placementMm.widthMm.roundToInt()} mm",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DirectPrintBlueAccent
                                    )
                                    Slider(
                                        value = placementMm.widthMm,
                                        enabled = !isPositionLocked,
                                        onValueChange = { newW ->
                                            placementMm = placementMm.withWidthMm(newW, lockAspectRatio, contentAspect)
                                        },
                                        valueRange = A4PaperLayoutEngine.MIN_ITEM_MM..A4PaperLayoutEngine.A4_WIDTH_MM
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Height: ${placementMm.heightMm.roundToInt()} mm",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DirectPrintBlueAccent
                                    )
                                    Slider(
                                        value = placementMm.heightMm,
                                        enabled = !isPositionLocked,
                                        onValueChange = { newH ->
                                            placementMm = placementMm.withHeightMm(newH, lockAspectRatio, contentAspect)
                                        },
                                        valueRange = A4PaperLayoutEngine.MIN_ITEM_MM..A4PaperLayoutEngine.A4_HEIGHT_MM
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // =============================================================
                // CENTERPIECE: CLEAN WHITE A4 PAPER CANVAS (210 × 297 mm)
                // =============================================================
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    // Live Millimeter Measurement Readout Pill
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = "A4 (210 × 297 mm)  •  ${placementMm.widthMm.roundToInt()} × ${placementMm.heightMm.roundToInt()} mm  •  X:${placementMm.xMm.roundToInt()} Y:${placementMm.yMm.roundToInt()} mm",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                                .testTag("a4_mm_measurements_label")
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Pure White A4 Paper Sheet (Exact 210:297 ratio) with draggable photo + 4 blue corner handles
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        val a4Ratio = A4PaperLayoutEngine.A4_WIDTH_MM / A4PaperLayoutEngine.A4_HEIGHT_MM
                        val availW = maxWidth
                        val availH = maxHeight
                        val (paperW, paperH) = if (availW / availH > a4Ratio) {
                            (availH * a4Ratio) to availH
                        } else {
                            availW to (availW / a4Ratio)
                        }

                        val density = LocalDensity.current
                        val paperWPx = with(density) { paperW.toPx() }.coerceAtLeast(1f)
                        val paperHPx = with(density) { paperH.toPx() }.coerceAtLeast(1f)

                        val latestPlacement by rememberUpdatedState(placementMm)
                        val latestLocked by rememberUpdatedState(isPositionLocked)
                        val latestAspectLock by rememberUpdatedState(lockAspectRatio)
                        val latestAspect by rememberUpdatedState(contentAspect)
                        var dragTarget by remember { mutableStateOf(PaperDragTarget.NONE) }

                        Box(
                            modifier = Modifier
                                .size(width = paperW, height = paperH)
                                .shadow(elevation = 8.dp, shape = RoundedCornerShape(4.dp))
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White) // Strictly PURE WHITE A4 PAPER background
                                .border(1.dp, Color(0xFFD0D7E2), RoundedCornerShape(4.dp))
                                .testTag("white_a4_paper_canvas")
                                .pointerInput(paperWPx, paperHPx) {
                                    detectDragGestures(
                                        onDragStart = { startOffset ->
                                            if (latestLocked) {
                                                dragTarget = PaperDragTarget.NONE
                                                return@detectDragGestures
                                            }
                                            val p = latestPlacement
                                            val leftPx = (p.xMm / A4PaperLayoutEngine.A4_WIDTH_MM) * paperWPx
                                            val topPx = (p.yMm / A4PaperLayoutEngine.A4_HEIGHT_MM) * paperHPx
                                            val rightPx = ((p.xMm + p.widthMm) / A4PaperLayoutEngine.A4_WIDTH_MM) * paperWPx
                                            val bottomPx = ((p.yMm + p.heightMm) / A4PaperLayoutEngine.A4_HEIGHT_MM) * paperHPx
                                            val hitPx = 46f

                                            dragTarget = when {
                                                hypot(startOffset.x - leftPx, startOffset.y - topPx) <= hitPx -> PaperDragTarget.TOP_LEFT
                                                hypot(startOffset.x - rightPx, startOffset.y - topPx) <= hitPx -> PaperDragTarget.TOP_RIGHT
                                                hypot(startOffset.x - leftPx, startOffset.y - bottomPx) <= hitPx -> PaperDragTarget.BOTTOM_LEFT
                                                hypot(startOffset.x - rightPx, startOffset.y - bottomPx) <= hitPx -> PaperDragTarget.BOTTOM_RIGHT
                                                startOffset.x in leftPx..rightPx && startOffset.y in topPx..bottomPx -> PaperDragTarget.MOVE
                                                else -> PaperDragTarget.NONE
                                            }
                                        },
                                        onDragEnd = { dragTarget = PaperDragTarget.NONE },
                                        onDragCancel = { dragTarget = PaperDragTarget.NONE },
                                        onDrag = { change, dragAmount ->
                                            if (latestLocked || dragTarget == PaperDragTarget.NONE) return@detectDragGestures
                                            change.consume()
                                            val dxMm = (dragAmount.x / paperWPx) * A4PaperLayoutEngine.A4_WIDTH_MM
                                            val dyMm = (dragAmount.y / paperHPx) * A4PaperLayoutEngine.A4_HEIGHT_MM
                                            val cur = latestPlacement
                                            placementMm = when (dragTarget) {
                                                PaperDragTarget.MOVE -> cur.dragBy(dxMm, dyMm)
                                                PaperDragTarget.TOP_LEFT -> cur.resizeFromCorner(
                                                    A4PaperLayoutEngine.ResizeCorner.TOP_LEFT, dxMm, dyMm, latestAspectLock, latestAspect
                                                )
                                                PaperDragTarget.TOP_RIGHT -> cur.resizeFromCorner(
                                                    A4PaperLayoutEngine.ResizeCorner.TOP_RIGHT, dxMm, dyMm, latestAspectLock, latestAspect
                                                )
                                                PaperDragTarget.BOTTOM_LEFT -> cur.resizeFromCorner(
                                                    A4PaperLayoutEngine.ResizeCorner.BOTTOM_LEFT, dxMm, dyMm, latestAspectLock, latestAspect
                                                )
                                                PaperDragTarget.BOTTOM_RIGHT -> cur.resizeFromCorner(
                                                    A4PaperLayoutEngine.ResizeCorner.BOTTOM_RIGHT, dxMm, dyMm, latestAspectLock, latestAspect
                                                )
                                                PaperDragTarget.NONE -> cur
                                            }
                                        }
                                    )
                                }
                        ) {
                            val itemLeftPx = (placementMm.xMm / A4PaperLayoutEngine.A4_WIDTH_MM) * paperWPx
                            val itemTopPx = (placementMm.yMm / A4PaperLayoutEngine.A4_HEIGHT_MM) * paperHPx
                            val itemW = paperW * (placementMm.widthMm / A4PaperLayoutEngine.A4_WIDTH_MM)
                            val itemH = paperH * (placementMm.heightMm / A4PaperLayoutEngine.A4_HEIGHT_MM)

                            // Subtle A4 center guide lines
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val guideColor = Color(0xFFE5EAF2)
                                drawLine(guideColor, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 1f)
                                drawLine(guideColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1f)
                            }

                            // Placed Photo or PDF Page inside White A4 Paper
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(itemLeftPx.roundToInt(), itemTopPx.roundToInt()) }
                                    .size(width = itemW, height = itemH)
                                    .border(
                                        width = 2.dp,
                                        color = if (isPositionLocked) Color(0xFF64748B) else DirectPrintBlueAccent
                                    )
                            ) {
                                val bmp = processedPreviewBitmap
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Placed page preview on white A4 paper",
                                        contentScale = ContentScale.FillBounds,
                                        colorFilter = grayFilter,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else if (isBusy) {
                                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                                }

                                // Live dimension pill inside selection top-left
                                Surface(
                                    color = (if (isPositionLocked) Color(0xFF475569) else DirectPrintBlueAccent).copy(alpha = 0.88f),
                                    shape = RoundedCornerShape(bottomEnd = 6.dp),
                                    modifier = Modifier.align(Alignment.TopStart)
                                ) {
                                    Text(
                                        text = if (isPositionLocked) "LOCKED • ${placementMm.widthMm.roundToInt()}×${placementMm.heightMm.roundToInt()}mm"
                                        else "${placementMm.widthMm.roundToInt()}×${placementMm.heightMm.roundToInt()} mm",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            // Four Interactive Blue Corner Resize Handles (matching screenshot style)
                            if (!isPositionLocked) {
                                val itemRightPx = ((placementMm.xMm + placementMm.widthMm) / A4PaperLayoutEngine.A4_WIDTH_MM) * paperWPx
                                val itemBottomPx = ((placementMm.yMm + placementMm.heightMm) / A4PaperLayoutEngine.A4_HEIGHT_MM) * paperHPx
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val corners = listOf(
                                        Offset(itemLeftPx, itemTopPx),
                                        Offset(itemRightPx, itemTopPx),
                                        Offset(itemLeftPx, itemBottomPx),
                                        Offset(itemRightPx, itemBottomPx)
                                    )
                                    corners.forEach { corner ->
                                        drawCircle(color = DirectPrintBlueAccent, radius = 15f, center = corner)
                                        drawCircle(color = Color.White, radius = 8f, center = corner)
                                    }
                                }
                            }
                        }
                    }

                    // PDF Multi-Page Prev / Next Bar right beneath the white A4 paper
                    if (isPdfDocument && pdfTotalPages > 1) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconButton(
                                enabled = pdfPreviewPageIdx > 0,
                                onClick = {
                                    val nextIdx = pdfPreviewPageIdx - 1
                                    pdfPreviewPageIdx = nextIdx
                                    selectedFile?.let { renderPdfPageForPreview(it, nextIdx, recenterPlacement = false) }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = "Previous PDF page")
                            }
                            Text(
                                text = "Page ${pdfPreviewPageIdx + 1} of $pdfTotalPages",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            IconButton(
                                enabled = pdfPreviewPageIdx < pdfTotalPages - 1,
                                onClick = {
                                    val nextIdx = pdfPreviewPageIdx + 1
                                    pdfPreviewPageIdx = nextIdx
                                    selectedFile?.let { renderPdfPageForPreview(it, nextIdx, recenterPlacement = false) }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = "Next PDF page")
                            }
                        }
                    }
                }

                // =============================================================
                // BOTTOM EDITING CONTROLS: GRAYSCALE, ORIGINAL, RESET, ROTATE, CROP, PRINT NOW
                // =============================================================
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            BottomEditorActionButton(
                                label = "GRAYSCALE",
                                icon = Icons.Rounded.Contrast,
                                active = isGrayscale,
                                onClick = {
                                    isGrayscale = true
                                    if (!isPdfDocument) refreshProcessedPhotoBitmap(recenterPlacement = false)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("a4_btn_grayscale")
                            )
                            BottomEditorActionButton(
                                label = "ORIGINAL",
                                icon = Icons.Rounded.Image,
                                active = !isGrayscale,
                                onClick = {
                                    isGrayscale = false
                                    if (!isPdfDocument) refreshProcessedPhotoBitmap(recenterPlacement = false)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("a4_btn_original")
                            )
                            BottomEditorActionButton(
                                label = "RESET",
                                icon = Icons.Rounded.Refresh,
                                active = false,
                                onClick = {
                                    cropRect = PhotoEditorEngine.NormalizedCropRect()
                                    rotationDegrees = 0
                                    isGrayscale = false
                                    isPositionLocked = false
                                    lockAspectRatio = true
                                    editResizePercent = 100f
                                    if (isPdfDocument) {
                                        selectedFile?.let { renderPdfPageForPreview(it, pdfPreviewPageIdx, recenterPlacement = true) }
                                    } else {
                                        refreshProcessedPhotoBitmap(recenterPlacement = true)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("a4_btn_reset")
                            )
                            BottomEditorActionButton(
                                label = "ROTATE",
                                icon = Icons.Rounded.Rotate90DegreesCw,
                                active = rotationDegrees != 0,
                                onClick = {
                                    rotationDegrees = (rotationDegrees + 90) % 360
                                    if (isPdfDocument) {
                                        selectedFile?.let { renderPdfPageForPreview(it, pdfPreviewPageIdx, recenterPlacement = true) }
                                    } else {
                                        refreshProcessedPhotoBitmap(recenterPlacement = true)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("a4_btn_rotate")
                            )
                            BottomEditorActionButton(
                                label = "CROP",
                                icon = Icons.Rounded.Crop,
                                active = cropRect != PhotoEditorEngine.NormalizedCropRect(),
                                onClick = {
                                    if (isPdfDocument) {
                                        // For PDF, toggle W×H sizing/position controls cleanly
                                        showDimensionsPanel = !showDimensionsPanel
                                        viewModel.showMessage("Drag blue corners or use Size (mm) to crop/fit PDF page on A4")
                                    } else if (rawPhotoBitmap != null) {
                                        showPreviewCropDialog = true
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("a4_btn_crop")
                            )
                        }

                        // Large Prominent PRINT NOW Button
                        Button(
                            onClick = { executePrintNow() },
                            enabled = !isBusy && selectedFile != null,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DirectPrintBlueAccent,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(vertical = 15.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("start_direct_print_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("PREPARING A4 PRINT...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(22.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "PRINT NOW",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Inline Crop Dialog launched from A4 Preview CROP button
    if (showPreviewCropDialog && rawPhotoBitmap != null) {
        DirectPrintCropDialog(
            sourceBitmap = rawPhotoBitmap!!,
            initialCrop = cropRect,
            onDismiss = { showPreviewCropDialog = false },
            onApplyCrop = { newCrop ->
                cropRect = newCrop
                showPreviewCropDialog = false
                refreshProcessedPhotoBitmap(recenterPlacement = true)
            }
        )
    }

    // Inline Wi-Fi & USB OTG Printer Selector / Connect / Disconnect Dialog
    if (showPrinterDialog) {
        DirectPrintPrinterDialog(
            printers = printers,
            selectedPrinter = chosenPrinter,
            onSelectAndConnect = { printer ->
                chosenPrinter = printer
                viewModel.connectPrinter(printer)
            },
            onDisconnect = { printer ->
                viewModel.disconnectPrinter(printer)
                if (chosenPrinter?.id == printer.id) {
                    chosenPrinter = null
                }
            },
            onRefresh = { viewModel.refreshPrinters() },
            onOpenFullPrinterManager = onOpenPrinters,
            onDismiss = { showPrinterDialog = false }
        )
    }
}

@Composable
private fun PrinterQuickHeaderCard(
    printer: DiscoveredPrinter?,
    printersCount: Int,
    onClick: () -> Unit
) {
    val isOnline = printer != null &&
        printer.status != PrinterStatus.OFFLINE &&
        printer.status != PrinterStatus.DISCONNECTED
    EasyPrintCard(
        onClick = onClick,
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
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (printer?.connectionType == ConnectionType.USB_OTG) Icons.Rounded.Usb else Icons.Rounded.Print,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = printer?.name ?: "No Printer Connected",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = printer?.let { "${it.connectionType.label} • ${it.ipAddress.ifBlank { it.protocol.label }}" }
                            ?: "Tap to connect Wi-Fi or USB OTG printer ($printersCount found)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            StatusPillBadge(
                text = if (isOnline) "Ready" else "Connect",
                dotColor = if (isOnline) StatusGreen else StatusAmber
            )
        }
    }
}

@Composable
private fun LargeSourceSelectionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    testTagName: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag(testTagName),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.4f)),
        shadowElevation = 3.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(accentColor.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = accentColor
            )
        }
    }
}

@Composable
private fun BottomEditorActionButton(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (active) DirectPrintBlueAccent.copy(alpha = 0.14f) else Color.Transparent
    val content = if (active) DirectPrintBlueAccent else MaterialTheme.colorScheme.onSurface
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = content,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
