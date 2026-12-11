package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.model.ColorMode
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintOrientation
import com.example.data.model.PrintQuality
import com.example.passport.PassportImageProcessor
import com.example.passport.PassportLayoutEngine
import com.example.passport.PassportPaperPreset
import com.example.passport.PassportPhotoPreset
import com.example.passport.PassportProjectStorage
import com.example.passport.PassportStudioState
import com.example.passport.PassportTool
import com.example.passport.PassportUndoRedoStack
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintPrimaryButton
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

@Composable
fun PassportPhotoStudioScreen(
    viewModel: EasyPrintViewModel,
    printers: List<DiscoveredPrinter>,
    activePrinter: DiscoveredPrinter?,
    onOpenPrinters: () -> Unit,
    onNavigateLivePrint: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val projectStorage = remember { PassportProjectStorage(viewModel.repository.workspaceRoot) }

    val initialStudioState = remember {
        val base = PassportStudioState(quantity = 8)
        base.copy(slots = PassportLayoutEngine.autoArrangeSlots(base))
    }
    val history = remember { PassportUndoRedoStack(initialStudioState) }
    var state by remember { mutableStateOf(history.current) }
    var historyVersion by remember { mutableIntStateOf(0) }

    var activeTool by remember { mutableStateOf<PassportTool?>(PassportTool.PAPER_SIZE) }
    var isLivePreviewMode by remember { mutableStateOf(false) }
    var previewZoom by remember { mutableFloatStateOf(1f) }
    var showAddPhotoDialog by remember { mutableStateOf(false) }
    var showProjectsDialog by remember { mutableStateOf(false) }
    var showPrintDialog by remember { mutableStateOf(false) }
    var chosenPrinter by remember(activePrinter) { mutableStateOf(activePrinter ?: printers.firstOrNull()) }

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var processedPassportBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isProcessingImage by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var savedProjects by remember { mutableStateOf<List<PassportProjectStorage.SavedPassportProjectMeta>>(emptyList()) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    fun commitState(next: PassportStudioState) {
        state = history.commit(next)
        historyVersion++
    }

    fun updateLiveWithoutStackSpam(next: PassportStudioState) {
        state = history.replaceWithoutHistory(next)
    }

    // Load saved local projects list
    LaunchedEffect(showProjectsDialog) {
        if (showProjectsDialog) {
            savedProjects = projectStorage.listProjects()
        }
    }

    // Decode source image when sourceImagePath changes
    LaunchedEffect(state.sourceImagePath) {
        val path = state.sourceImagePath
        if (path.isNullOrBlank()) {
            sourceBitmap = null
            processedPassportBitmap = null
        } else {
            isProcessingImage = true
            val decoded = PassportImageProcessor.decodeOrientedBitmap(File(path), maxDimension = 1600)
            sourceBitmap = decoded
            isProcessingImage = false
        }
    }

    // Re-render processed passport photo instantly whenever any edit/crop/rotate/bg/resize parameter changes
    LaunchedEffect(
        sourceBitmap,
        state.crop,
        state.edit,
        state.rotationDegrees,
        state.fineTiltDegrees,
        state.backgroundMode,
        state.backgroundTolerance,
        state.backgroundSoftness,
        state.photoWidthMm,
        state.photoHeightMm
    ) {
        val src = sourceBitmap ?: return@LaunchedEffect
        isProcessingImage = true
        val rendered = PassportImageProcessor.renderProcessedPassportPhoto(src, state, targetMaxPx = 560)
        processedPassportBitmap = rendered
        isProcessingImage = false
    }

    fun applyImportedPhotoFile(file: File) {
        scope.launch {
            val bmp = PassportImageProcessor.decodeOrientedBitmap(file, maxDimension = 1600)
            if (bmp == null) {
                viewModel.showMessage("Could not decode the selected photo.")
                return@launch
            }
            sourceBitmap = bmp
            val autoCrop = PassportLayoutEngine.centeredAspectCrop(
                srcWidth = bmp.width,
                srcHeight = bmp.height,
                targetWidthMm = state.photoWidthMm,
                targetHeightMm = state.photoHeightMm
            )
            val baseNext = state.copy(
                sourceImagePath = file.absolutePath,
                crop = autoCrop,
                rotationDegrees = 0,
                fineTiltDegrees = 0f,
                quantity = state.quantity.coerceAtLeast(PassportStudioState.MIN_PASSPORT_QUANTITY),
                isManualArrange = false
            )
            val arranged = PassportLayoutEngine.autoArrangeSlots(baseNext)
            commitState(
                baseNext.copy(
                    slots = arranged,
                    selectedSlotId = arranged.firstOrNull()?.id,
                    currentPageIndex = 0
                )
            )
            activeTool = PassportTool.PHOTO_SIZE
            viewModel.showMessage("Photo added — ${arranged.size} passport copies arranged on ${baseNext.paperPreset.name}")
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = viewModel.repository.importUriToWorkspace(uri, "Images", "passport_src")
                imported.onSuccess { file ->
                    applyImportedPhotoFile(file)
                }.onFailure { err ->
                    viewModel.showMessage("Failed to load photo: ${err.message}")
                }
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        if (success && file != null && file.exists() && file.length() > 0L) {
            applyImportedPhotoFile(file)
        }
    }

    fun launchCameraCapture() {
        val dir = File(viewModel.repository.workspaceRoot, "Images").apply { mkdirs() }
        val photoFile = File(dir, "passport_cam_${System.currentTimeMillis()}.jpg")
        pendingCameraFile = photoFile
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
        cameraLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            viewModel.showMessage("Camera permission is needed to take a passport photo.")
        }
    }

    fun triggerCamera() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun exportPdfSheet(andPrintWith: Pair<DiscoveredPrinter, Int>? = null) {
        val srcPath = state.sourceImagePath
        if (srcPath.isNullOrBlank()) {
            viewModel.showMessage("Add a passport photo first.")
            return
        }
        scope.launch {
            isExporting = true
            val pdfDir = File(viewModel.repository.workspaceRoot, "PDFs").apply { mkdirs() }
            val safePrefix = state.projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifBlank { "Passport" }
            val outFile = File(pdfDir, "${safePrefix}_${state.paperPreset.name}_${System.currentTimeMillis() % 100000}.pdf")
            val res = PassportImageProcessor.exportSheetPdf(File(srcPath), state, outFile)
            isExporting = false
            res.fold(
                onSuccess = { pdfFile ->
                    viewModel.refreshFiles()
                    if (andPrintWith != null) {
                        val (printer, sheetCopies) = andPrintWith
                        val opts = PrintJobOptions(
                            copies = sheetCopies.coerceIn(1, 20),
                            paperSize = state.paperPreset.mappedPrintPaperSize,
                            quality = PrintQuality.HIGH,
                            colorMode = if (state.edit.grayscale) ColorMode.GRAYSCALE else ColorMode.COLOR,
                            orientation = if (state.landscapePaper) PrintOrientation.LANDSCAPE else PrintOrientation.PORTRAIT
                        )
                        viewModel.startDirectPrint(
                            printer = printer,
                            file = pdfFile,
                            documentName = pdfFile.name,
                            mimeType = "application/pdf",
                            options = opts,
                            onNavigateLivePrint = onNavigateLivePrint
                        )
                    } else {
                        viewModel.showMessage("Saved PDF: EasyPrint/PDFs/${pdfFile.name}")
                    }
                },
                onFailure = { err ->
                    viewModel.showMessage("PDF export failed: ${err.message}")
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("passport_photo_studio_screen")
    ) {
        // 1. PERSISTENT TOP TOOLBAR WITH ALL 18 CONTROLS
        val canUndo = remember(historyVersion) { history.canUndo }
        val canRedo = remember(historyVersion) { history.canRedo }
        PassportTopToolbar(
            activeTool = if (isLivePreviewMode) null else activeTool,
            isLivePreviewMode = isLivePreviewMode,
            hasPhoto = state.sourceImagePath != null,
            canUndo = canUndo,
            canRedo = canRedo,
            onToolSelected = { tool ->
                when (tool) {
                    PassportTool.ADD_PHOTO -> showAddPhotoDialog = true
                    PassportTool.AUTO_ARRANGE -> {
                        isLivePreviewMode = false
                        val arranged = PassportLayoutEngine.autoArrangeSlots(state.copy(isManualArrange = false))
                        commitState(
                            state.copy(
                                isManualArrange = false,
                                slots = arranged,
                                selectedSlotId = arranged.firstOrNull()?.id,
                                currentPageIndex = 0
                            )
                        )
                        viewModel.showMessage("Auto-arranged ${arranged.size} copies on ${state.paperPreset.name}")
                    }
                    PassportTool.DUPLICATE -> {
                        val dup = PassportLayoutEngine.duplicateSelectedSlot(state)
                        commitState(dup)
                        viewModel.showMessage("Duplicated copy (${dup.slots.size} photos on sheet)")
                    }
                    PassportTool.DELETE -> {
                        if (state.slots.size <= 1) {
                            viewModel.showMessage("At least 1 photo copy must remain on the sheet.")
                        } else {
                            val del = PassportLayoutEngine.deleteSelectedSlot(state)
                            commitState(del)
                            viewModel.showMessage("Removed selected copy (${del.slots.size} remaining)")
                        }
                    }
                    PassportTool.PASSWORD_PIN -> showProjectsDialog = true
                    PassportTool.UNDO -> {
                        history.undo()?.let {
                            state = it
                            historyVersion++
                        }
                    }
                    PassportTool.REDO -> {
                        history.redo()?.let {
                            state = it
                            historyVersion++
                        }
                    }
                    PassportTool.LIVE_PREVIEW -> {
                        isLivePreviewMode = !isLivePreviewMode
                        if (isLivePreviewMode) activeTool = null
                        previewZoom = 1f
                    }
                    PassportTool.SAVE_PDF -> exportPdfSheet(andPrintWith = null)
                    PassportTool.DIRECT_PRINT -> {
                        if (state.sourceImagePath == null) {
                            viewModel.showMessage("Add a photo first before printing.")
                        } else {
                            chosenPrinter = chosenPrinter ?: activePrinter ?: printers.firstOrNull()
                            showPrintDialog = true
                        }
                    }
                    else -> {
                        isLivePreviewMode = false
                        activeTool = if (activeTool == tool) null else tool
                    }
                }
            }
        )

        // 2. INLINE CONTEXTUAL TOOL PANEL (IMMEDIATELY UNDER TOP TOOLBAR)
        if (!isLivePreviewMode && activeTool != null) {
            PassportActiveToolPanel(
                tool = activeTool!!,
                state = state,
                onSelectPaperPreset = { preset ->
                    val next = state.copy(paperPreset = preset, isManualArrange = false)
                    commitState(next.copy(slots = PassportLayoutEngine.autoArrangeSlots(next), currentPageIndex = 0))
                },
                onUpdateCustomPaper = { w, h ->
                    val next = state.copy(
                        paperPreset = PassportPaperPreset.CUSTOM,
                        customPaperWidthMm = w.coerceIn(50f, 500f),
                        customPaperHeightMm = h.coerceIn(50f, 500f),
                        isManualArrange = false
                    )
                    commitState(next.copy(slots = PassportLayoutEngine.autoArrangeSlots(next), currentPageIndex = 0))
                },
                onToggleLandscapePaper = { landscape ->
                    val next = state.copy(landscapePaper = landscape, isManualArrange = false)
                    commitState(next.copy(slots = PassportLayoutEngine.autoArrangeSlots(next), currentPageIndex = 0))
                },
                onSelectPhotoPreset = { preset ->
                    val next = state.copy(
                        photoPreset = preset,
                        photoWidthMm = if (preset == PassportPhotoPreset.CUSTOM) state.photoWidthMm else preset.widthMm,
                        photoHeightMm = if (preset == PassportPhotoPreset.CUSTOM) state.photoHeightMm else preset.heightMm,
                        isManualArrange = false
                    )
                    commitState(next.copy(slots = PassportLayoutEngine.autoArrangeSlots(next), currentPageIndex = 0))
                },
                onUpdateQuantity = { qty ->
                    commitState(PassportLayoutEngine.withQuantity(state, qty))
                },
                onUpdateCrop = { l, t, r, b, guide ->
                    commitState(state.copy(crop = state.crop.copy(left = l, top = t, right = r, bottom = b, showFaceGuide = guide).normalized()))
                },
                onResetCrop = {
                    val bmp = sourceBitmap
                    val reset = if (bmp != null) {
                        PassportLayoutEngine.centeredAspectCrop(bmp.width, bmp.height, state.photoWidthMm, state.photoHeightMm)
                    } else {
                        state.crop.copy(left = 0f, top = 0f, right = 1f, bottom = 1f)
                    }
                    commitState(state.copy(crop = reset))
                },
                onUpdateEdit = { b, c, s, enh, bw ->
                    commitState(state.copy(edit = state.edit.copy(brightness = b, contrast = c, saturation = s, autoEnhance = enh, grayscale = bw)))
                },
                onRotate90 = { delta ->
                    val nextAngle = ((state.rotationDegrees + delta) % 360 + 360) % 360
                    commitState(state.copy(rotationDegrees = nextAngle))
                },
                onFineTilt = { angle ->
                    commitState(state.copy(fineTiltDegrees = angle))
                },
                onResize = { w, h, changedW ->
                    commitState(PassportLayoutEngine.withResizedPhoto(state, w, h, changedW))
                },
                onToggleAspectLock = { locked ->
                    commitState(state.copy(lockAspectRatio = locked))
                },
                onUpdateBackground = { mode, tol, soft ->
                    commitState(state.copy(backgroundMode = mode, backgroundTolerance = tol, backgroundSoftness = soft))
                },
                onManualNudge = { dx, dy, moveAll ->
                    commitState(PassportLayoutEngine.nudgeSlot(state, dx, dy, moveAll))
                },
                onAutoArrange = {
                    val arranged = PassportLayoutEngine.autoArrangeSlots(state.copy(isManualArrange = false))
                    commitState(state.copy(isManualArrange = false, slots = arranged, selectedSlotId = arranged.firstOrNull()?.id))
                },
                onUpdateSpacing = { mx, my, gx, gy, border, marks ->
                    val base = state.copy(
                        marginHorizontalMm = mx,
                        marginVerticalMm = my,
                        gapHorizontalMm = gx,
                        gapVerticalMm = gy,
                        edit = state.edit.copy(showCutBorder = border, showCutMarks = marks),
                        isManualArrange = false
                    )
                    commitState(base.copy(slots = PassportLayoutEngine.autoArrangeSlots(base)))
                },
                onClosePanel = { activeTool = null }
            )
        }

        // 3. LIVE PAPER SHEET PREVIEW AREA
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Sheet Telemetry Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.paperPreset.name} (${state.activePaperWidthMm.roundToInt()}×${state.activePaperHeightMm.roundToInt()} mm) • ${state.slots.size} copies (${state.photoWidthMm}×${state.photoHeightMm} mm)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.totalPages > 1) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    if (state.currentPageIndex > 0) {
                                        updateLiveWithoutStackSpam(state.copy(currentPageIndex = state.currentPageIndex - 1))
                                    }
                                },
                                enabled = state.currentPageIndex > 0,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous page")
                            }
                            Text(
                                "Page ${state.currentPageIndex + 1}/${state.totalPages}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = {
                                    if (state.currentPageIndex < state.totalPages - 1) {
                                        updateLiveWithoutStackSpam(state.copy(currentPageIndex = state.currentPageIndex + 1))
                                    }
                                },
                                enabled = state.currentPageIndex < state.totalPages - 1,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.ChevronRight, contentDescription = "Next page")
                            }
                        }
                    }
                }

                // Live Preview Zoom Bar when in dedicated Live Preview Mode
                if (isLivePreviewMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Preview zoom", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Slider(
                            value = previewZoom,
                            onValueChange = { previewZoom = it },
                            valueRange = 1f..2.2f,
                            modifier = Modifier.weight(1f)
                        )
                        Text("${(previewZoom * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }

                // Interactive White Paper Sheet (or Empty Prompt if no photo added yet)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.sourceImagePath == null) {
                        EmptyPassportPaperGuide(
                            paperLabel = "${state.paperPreset.name} (${state.activePaperWidthMm.roundToInt()}×${state.activePaperHeightMm.roundToInt()} mm)",
                            photoSizeLabel = "${state.photoWidthMm}×${state.photoHeightMm} mm • ${state.quantity} copies",
                            onAddPhoto = { showAddPhotoDialog = true }
                        )
                    } else if (activeTool == PassportTool.CROP && processedPassportBitmap != null) {
                        // Show side-by-side / split live face-framing guide AND live paper sheet preview
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PassportFaceCropGuideCard(
                                bitmap = processedPassportBitmap!!,
                                showFaceGuide = state.crop.showFaceGuide,
                                aspectRatio = (state.photoWidthMm / state.photoHeightMm).coerceIn(0.4f, 2f),
                                modifier = Modifier.weight(0.42f)
                            )
                            PassportLivePaperCanvas(
                                state = state,
                                photoBitmap = processedPassportBitmap,
                                zoom = 1f,
                                onSelectSlot = { slotId ->
                                    updateLiveWithoutStackSpam(state.copy(selectedSlotId = slotId))
                                },
                                onDragSlot = { slotId, dxMm, dyMm ->
                                    val moved = PassportLayoutEngine.nudgeSlot(
                                        state.copy(selectedSlotId = slotId),
                                        dxMm = dxMm,
                                        dyMm = dyMm,
                                        moveAllOnPage = false
                                    )
                                    updateLiveWithoutStackSpam(moved)
                                },
                                onDragEnd = {
                                    commitState(state)
                                },
                                modifier = Modifier.weight(0.58f)
                            )
                        }
                    } else {
                        PassportLivePaperCanvas(
                            state = state,
                            photoBitmap = processedPassportBitmap,
                            zoom = if (isLivePreviewMode) previewZoom else 1f,
                            onSelectSlot = { slotId ->
                                updateLiveWithoutStackSpam(state.copy(selectedSlotId = slotId))
                            },
                            onDragSlot = { slotId, dxMm, dyMm ->
                                val moved = PassportLayoutEngine.nudgeSlot(
                                    state.copy(selectedSlotId = slotId),
                                    dxMm = dxMm,
                                    dyMm = dyMm,
                                    moveAllOnPage = false
                                )
                                updateLiveWithoutStackSpam(moved)
                            },
                            onDragEnd = {
                                commitState(state)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (isProcessingImage || isExporting) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            shadowElevation = 4.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                                Text(
                                    if (isExporting) "Generating 300 DPI PDF..." else "Updating preview...",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                // Quick Bottom Action Strip for instant Save PDF & Direct Print at end of workflow
                if (state.sourceImagePath != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { exportPdfSheet(andPrintWith = null) },
                            enabled = !isExporting,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 13.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("passport_bottom_save_pdf")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save PDF")
                        }
                        EasyPrintPrimaryButton(
                            text = "Direct Print",
                            icon = Icons.Rounded.Print,
                            enabled = !isExporting,
                            onClick = {
                                chosenPrinter = chosenPrinter ?: activePrinter ?: printers.firstOrNull()
                                showPrintDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("passport_bottom_direct_print")
                        )
                    }
                }
            }
        }
    }

    // DIALOGS
    if (showAddPhotoDialog) {
        PassportAddPhotoDialog(
            onPickGallery = {
                showAddPhotoDialog = false
                galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onCaptureCamera = {
                showAddPhotoDialog = false
                triggerCamera()
            },
            onDismiss = { showAddPhotoDialog = false }
        )
    }

    if (showProjectsDialog) {
        PassportProjectsPinDialog(
            currentName = state.projectName,
            projects = savedProjects,
            onSaveProject = { name, pin ->
                scope.launch {
                    val res = projectStorage.saveProject(state.copy(projectName = name), name, pin)
                    res.fold(
                        onSuccess = { meta ->
                            state = state.copy(projectName = meta.name, projectHasPin = meta.isPinProtected)
                            savedProjects = projectStorage.listProjects()
                            viewModel.showMessage(
                                if (meta.isPinProtected) "Saved PIN-protected project '${meta.name}'"
                                else "Saved project '${meta.name}'"
                            )
                        },
                        onFailure = { err ->
                            viewModel.showMessage("Could not save project: ${err.message}")
                        }
                    )
                }
            },
            onOpenProject = { meta, enteredPin ->
                scope.launch {
                    val res = projectStorage.loadProject(meta.filePath, enteredPin)
                    res.fold(
                        onSuccess = { loaded ->
                            state = history.clearHistory(loaded)
                            historyVersion++
                            showProjectsDialog = false
                            viewModel.showMessage("Loaded '${loaded.projectName}'")
                        },
                        onFailure = { err ->
                            viewModel.showMessage(err.message ?: "Unable to unlock project")
                        }
                    )
                }
            },
            onDeleteProject = { meta ->
                scope.launch {
                    projectStorage.deleteProject(meta.filePath)
                    savedProjects = projectStorage.listProjects()
                    viewModel.showMessage("Deleted '${meta.name}'")
                }
            },
            onDismiss = { showProjectsDialog = false }
        )
    }

    if (showPrintDialog) {
        PassportDirectPrintDialog(
            printers = printers,
            selectedPrinter = chosenPrinter,
            paperSummary = "${state.paperPreset.name} (${state.activePaperWidthMm.roundToInt()}×${state.activePaperHeightMm.roundToInt()} mm)",
            photoSummary = "${state.slots.size} copies of ${state.photoWidthMm}×${state.photoHeightMm} mm",
            onSelectPrinter = { chosenPrinter = it },
            onOpenPrinters = {
                showPrintDialog = false
                onOpenPrinters()
            },
            onConfirmPrint = { printer, copies ->
                showPrintDialog = false
                exportPdfSheet(andPrintWith = printer to copies)
            },
            onDismiss = { showPrintDialog = false }
        )
    }
}

@Composable
private fun EmptyPassportPaperGuide(
    paperLabel: String,
    photoSizeLabel: String,
    onAddPhoto: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 4.dp,
        modifier = Modifier
            .aspectRatio(210f / 297f)
            .padding(8.dp)
            .testTag("passport_empty_paper_canvas")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.AddAPhoto,
                contentDescription = "Add passport photo",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Passport Photo Sheet Ready",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1A1C1E),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$paperLabel\n$photoSizeLabel",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF5F6368),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            EasyPrintPrimaryButton(
                text = "Add Photo",
                icon = Icons.Rounded.AddAPhoto,
                onClick = onAddPhoto,
                modifier = Modifier.testTag("passport_empty_add_photo_btn")
            )
        }
    }
}

@Composable
private fun PassportFaceCropGuideCard(
    bitmap: Bitmap,
    showFaceGuide: Boolean,
    aspectRatio: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "Face Framing",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .clip(RoundedCornerShape(8.dp))
                .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Cropped passport face preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (showFaceGuide) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
                    // Oval head guide centered in upper 62% of frame
                    drawOval(
                        color = Color(0xCC00C853),
                        topLeft = Offset(size.width * 0.22f, size.height * 0.12f),
                        size = Size(size.width * 0.56f, size.height * 0.56f),
                        style = Stroke(width = 2.dp.toPx(), pathEffect = dash)
                    )
                    // Eye-level alignment guide (~42% from top)
                    val eyeY = size.height * 0.42f
                    drawLine(
                        color = Color(0xCC2962FF),
                        start = Offset(size.width * 0.12f, eyeY),
                        end = Offset(size.width * 0.88f, eyeY),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = dash
                    )
                }
            }
        }
    }
}

/**
 * Interactive white-paper canvas rendering the exact paper sheet and every arranged passport copy.
 * Supports tap selection & direct drag repositioning in millimeters.
 */
@Composable
private fun PassportLivePaperCanvas(
    state: PassportStudioState,
    photoBitmap: Bitmap?,
    zoom: Float,
    onSelectSlot: (Int) -> Unit,
    onDragSlot: (slotId: Int, dxMm: Float, dyMm: Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val paperW = state.activePaperWidthMm.coerceAtLeast(50f)
    val paperH = state.activePaperHeightMm.coerceAtLeast(50f)
    val aspect = (paperW / paperH).coerceIn(0.35f, 3.0f)
    val pageSlots = remember(state.slots, state.currentPageIndex) {
        state.slots.filter { it.pageIndex == state.currentPageIndex }
    }
    val density = LocalDensity.current
    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                }
                .aspectRatio(aspect)
                .shadow(6.dp, RoundedCornerShape(4.dp))
                .background(Color.White, RoundedCornerShape(4.dp))
                .border(1.dp, Color(0xFFD0D5DD), RoundedCornerShape(4.dp))
                .testTag("passport_live_paper_sheet")
        ) {
            val canvasWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val canvasHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
            val pxPerMmX = canvasWidthPx / paperW
            val pxPerMmY = canvasHeightPx / paperH

            // Background cut marks layer
            if (state.edit.showCutMarks) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val markLen = 6f
                    val markGap = 2f
                    val markColor = Color(0xAA888888)
                    pageSlots.forEach { slot ->
                        val l = slot.xMm * pxPerMmX
                        val t = slot.yMm * pxPerMmY
                        val r = (slot.xMm + slot.widthMm) * pxPerMmX
                        val b = (slot.yMm + slot.heightMm) * pxPerMmY
                        drawLine(markColor, Offset(l - markGap - markLen, t), Offset(l - markGap, t), 1f)
                        drawLine(markColor, Offset(l, t - markGap - markLen), Offset(l, t - markGap), 1f)
                        drawLine(markColor, Offset(r + markGap, t), Offset(r + markGap + markLen, t), 1f)
                        drawLine(markColor, Offset(r, t - markGap - markLen), Offset(r, t - markGap), 1f)
                        drawLine(markColor, Offset(l - markGap - markLen, b), Offset(l - markGap, b), 1f)
                        drawLine(markColor, Offset(l, b + markGap), Offset(l, b + markGap + markLen), 1f)
                        drawLine(markColor, Offset(r + markGap, b), Offset(r + markGap + markLen, b), 1f)
                        drawLine(markColor, Offset(r, b + markGap), Offset(r, b + markGap + markLen), 1f)
                    }
                }
            }

            // Render every passport copy at its exact mm coordinates
            pageSlots.forEach { slot ->
                val isSelected = slot.id == state.selectedSlotId
                val xPx = (slot.xMm * pxPerMmX).roundToInt()
                val yPx = (slot.yMm * pxPerMmY).roundToInt()
                val wDp = with(density) { (slot.widthMm * pxPerMmX).toDp() }
                val hDp = with(density) { (slot.heightMm * pxPerMmY).toDp() }

                Box(
                    modifier = Modifier
                        .offset { IntOffset(xPx, yPx) }
                        .size(width = wDp, height = hDp)
                        .border(
                            width = if (isSelected) 2.dp else if (state.edit.showCutBorder) 0.75.dp else 0.dp,
                            color = if (isSelected) primaryColor else if (state.edit.showCutBorder) Color(0x99555555) else Color.Transparent
                        )
                        .pointerInput(slot.id, pxPerMmX, pxPerMmY) {
                            detectTapGestures { onSelectSlot(slot.id) }
                        }
                        .pointerInput(slot.id, pxPerMmX, pxPerMmY) {
                            detectDragGestures(
                                onDragStart = { onSelectSlot(slot.id) },
                                onDragEnd = { onDragEnd() },
                                onDragCancel = { onDragEnd() }
                            ) { change, dragAmount ->
                                change.consume()
                                onDragSlot(slot.id, dragAmount.x / pxPerMmX, dragAmount.y / pxPerMmY)
                            }
                        }
                ) {
                    if (photoBitmap != null) {
                        Image(
                            bitmap = photoBitmap.asImageBitmap(),
                            contentDescription = "Passport photo copy ${slot.id}",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
