package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Scanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.DiscoveredScanner
import com.example.data.model.PaperSize
import com.example.engine.ImageProcessingEngine
import com.example.engine.PdfProcessingEngine
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.HpBrandBlue
import com.example.ui.theme.StatusGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot

@Composable
fun ScannerScreen(
    viewModel: EasyPrintViewModel,
    initialTab: Int = 0, // 0=Document, 1=Image, 2=Scan&Print, 3=HP Network Scanner
    scanners: List<DiscoveredScanner>,
    onPrintFile: (File) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPerm = granted
    }

    var showCamera by remember { mutableStateOf(false) }
    var flashOn by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }

    // Current working scan bitmap & edits
    var rawBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var croppedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember { mutableStateOf(ImageProcessingEngine.DocumentQuad()) }
    var isEditingCrop by remember { mutableStateOf(false) }

    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var filter by remember { mutableStateOf(ImageProcessingEngine.ScanFilter.MAGIC_DOC) }

    // Multi-page document list (Mode 1)
    val scannedPageFiles = remember { mutableStateListOf<File>() }
    // Mode 2 save format
    var imageSaveAsPng by remember { mutableStateOf(false) }
    // Mode 3 Scan & Print options
    var scanCopies by remember { mutableIntStateOf(1) }
    var scanPaperSize by remember { mutableStateOf(PaperSize.A4) }

    // Mode 4: HP eSCL Network Scanner
    var manualScannerIp by remember { mutableStateOf("") }
    var selectedScanner by remember(scanners) { mutableStateOf(scanners.firstOrNull()) }
    var esclDpi by remember { mutableIntStateOf(300) }
    var esclColor by remember { mutableStateOf("RGB24") }
    var esclFormat by remember { mutableStateOf("application/pdf") }
    var esclSource by remember { mutableStateOf("Platen") }
    var isScanningNetwork by remember { mutableStateOf(false) }
    var networkScanResults by remember { mutableStateOf<List<File>>(emptyList()) }

    fun loadCapturedBitmap(bmp: Bitmap) {
        rawBitmap = bmp
        quad = ImageProcessingEngine.detectDocumentQuad(bmp)
        croppedBitmap = bmp
        isEditingCrop = true
        showCamera = false
    }

    LaunchedEffect(croppedBitmap, brightness, contrast, filter) {
        val base = croppedBitmap ?: return@LaunchedEffect
        previewBitmap = withContext(Dispatchers.Default) {
            ImageProcessingEngine.enhanceBitmap(base, brightness, contrast, filter)
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            viewModel.repository.importUriToWorkspace(uri, "Scans", "scan_import").onSuccess { file ->
                val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath) }
                if (bmp != null) loadCapturedBitmap(bmp)
            }
        }
    }

    val modeTabs = listOf("Document Scan", "Image Scan", "Scan & Print", "HP eSCL Scanner")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("scanner_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 3-Mode + HP Network Scanner Tab Strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                modeTabs.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        label = { Text(label) }
                    )
                }
            }
        }

        // TAB 3: HP All-in-One eSCL Direct Network Scanner
        if (activeTab == 3) {
            item {
                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Scanner, contentDescription = null, tint = HpBrandBlue, modifier = Modifier.size(28.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("HP All-in-One Direct Scanner (eSCL)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Communicates directly with HP Smart Tank / AirScan Wi-Fi scanners — falls back to Camera Scanner anytime.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = manualScannerIp,
                                onValueChange = { manualScannerIp = it },
                                label = { Text("Scanner IP (e.g. 192.168.1.50)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        if (manualScannerIp.isNotBlank()) {
                                            val found = viewModel.networkDiscovery.probeEsclScanner(manualScannerIp.trim())
                                            if (found != null) {
                                                selectedScanner = found
                                                viewModel.showMessage("Found scanner: ${found.name}")
                                            } else {
                                                viewModel.showMessage("No eSCL scanner responded at $manualScannerIp")
                                            }
                                        } else {
                                            viewModel.refreshPrinters()
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null)
                            }
                        }

                        if (scanners.isEmpty()) {
                            Text(
                                "No network eSCL scanners discovered yet. Ensure your HP All-in-One is on the same Wi-Fi, enter its IP above, or use the Camera Document Scanner tab as fallback.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                scanners.forEach { sc ->
                                    FilterChip(
                                        selected = selectedScanner?.id == sc.id,
                                        onClick = { selectedScanner = sc },
                                        label = { Text("${sc.name} (${sc.host})") }
                                    )
                                }
                            }
                        }

                        // Scan settings
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = esclDpi == 150, onClick = { esclDpi = 150 }, label = { Text("150 DPI") })
                            FilterChip(selected = esclDpi == 300, onClick = { esclDpi = 300 }, label = { Text("300 DPI") })
                            FilterChip(selected = esclColor == "RGB24", onClick = { esclColor = "RGB24" }, label = { Text("Color") })
                            FilterChip(selected = esclColor == "Grayscale8", onClick = { esclColor = "Grayscale8" }, label = { Text("Gray") })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = esclSource == "Platen", onClick = { esclSource = "Platen" }, label = { Text("Flatbed") })
                            FilterChip(selected = esclSource == "Feeder", onClick = { esclSource = "Feeder" }, label = { Text("Multi-Page ADF") })
                            FilterChip(selected = esclFormat == "application/pdf", onClick = { esclFormat = "application/pdf" }, label = { Text("PDF") })
                            FilterChip(selected = esclFormat == "image/jpeg", onClick = { esclFormat = "image/jpeg" }, label = { Text("JPG") })
                        }

                        EasyPrintPrimaryButton(
                            text = if (isScanningNetwork) "Scanning from HP Device..." else "Scan Now via eSCL",
                            icon = Icons.Rounded.Scanner,
                            enabled = selectedScanner != null && !isScanningNetwork,
                            onClick = {
                                val sc = selectedScanner ?: return@EasyPrintPrimaryButton
                                scope.launch {
                                    isScanningNetwork = true
                                    val outDir = File(viewModel.repository.workspaceRoot, "Scans")
                                    viewModel.esclScannerEngine.scanPages(
                                        scanner = sc,
                                        dpi = esclDpi,
                                        colorMode = esclColor,
                                        format = esclFormat,
                                        inputSource = esclSource,
                                        outputDir = outDir
                                    ).fold(
                                        onSuccess = { files ->
                                            networkScanResults = files
                                            viewModel.refreshFiles()
                                            viewModel.showMessage("Scanned ${files.size} page(s) directly from ${sc.name}")
                                        },
                                        onFailure = { viewModel.showMessage("Scan failed: ${it.message}") }
                                    )
                                    isScanningNetwork = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (isScanningNetwork) {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                        }

                        networkScanResults.forEach { f ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(f.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                IconButton(onClick = { onPrintFile(f) }) {
                                    Icon(Icons.Rounded.Print, contentDescription = "Print scanned document")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // MODES 1, 2, 3: Native CameraX + Gallery Scanner + Perspective Crop + Enhancement
            item {
                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = when (activeTab) {
                                0 -> "Mode 1: Document Scanner (Multi-Page PDF)"
                                1 -> "Mode 2: Image Scanner (JPG / PNG)"
                                else -> "Mode 3: Scan & Print (Instant Photocopy)"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            EasyPrintPrimaryButton(
                                text = if (showCamera) "Hide Camera" else "Open Camera",
                                icon = Icons.Rounded.CameraAlt,
                                onClick = {
                                    if (!hasCameraPerm) {
                                        permLauncher.launch(Manifest.permission.CAMERA)
                                    } else {
                                        showCamera = !showCamera
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("open_camera_button")
                            )
                            OutlinedButton(
                                onClick = {
                                    galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scanner_gallery_button")
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Import Photo")
                            }
                        }

                        // Real Live CameraX Preview + Flashlight + Shutter
                        if (showCamera && hasCameraPerm) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(3f / 4f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.Black)
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        val previewView = PreviewView(ctx)
                                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                        cameraProviderFuture.addListener({
                                            val provider = cameraProviderFuture.get()
                                            val preview = Preview.Builder().build().also {
                                                it.surfaceProvider = previewView.surfaceProvider
                                            }
                                            runCatching {
                                                provider.unbindAll()
                                                cameraRef = provider.bindToLifecycle(
                                                    lifecycleOwner,
                                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                                    preview,
                                                    imageCapture
                                                )
                                            }
                                        }, ContextCompat.getMainExecutor(ctx))
                                        previewView
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )

                                // Flashlight Toggle
                                IconButton(
                                    onClick = {
                                        flashOn = !flashOn
                                        cameraRef?.cameraControl?.enableTorch(flashOn)
                                    },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(12.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.55f))
                                ) {
                                    Icon(
                                        imageVector = if (flashOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                        contentDescription = "Toggle flashlight",
                                        tint = Color.White
                                    )
                                }

                                // Capture Shutter
                                Surface(
                                    onClick = {
                                        val outFile = File(context.cacheDir, "cam_scan_${System.currentTimeMillis()}.jpg")
                                        val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()
                                        imageCapture.takePicture(
                                            outputOptions,
                                            ContextCompat.getMainExecutor(context),
                                            object : ImageCapture.OnImageSavedCallback {
                                                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                                    scope.launch {
                                                        val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(outFile.absolutePath) }
                                                        if (bmp != null) loadCapturedBitmap(bmp)
                                                    }
                                                }
                                                override fun onError(exception: ImageCaptureException) {
                                                    viewModel.showMessage("Camera capture failed: ${exception.message}")
                                                }
                                            }
                                        )
                                    },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 18.dp)
                                        .size(66.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.CameraAlt, contentDescription = "Capture scan", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Interactive Edge-Detection & Draggable 4-Corner Perspective Crop Editor
            if (rawBitmap != null) {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (isEditingCrop) "Drag 4 Corners to Crop" else "Enhanced Scan Preview",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Row {
                                    IconButton(onClick = { isEditingCrop = !isEditingCrop }) {
                                        Icon(Icons.Rounded.Crop, contentDescription = "Toggle manual crop")
                                    }
                                    IconButton(onClick = {
                                        croppedBitmap = croppedBitmap?.let { ImageProcessingEngine.rotateBitmap(it, 90) }
                                    }) {
                                        Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate 90 degrees")
                                    }
                                }
                            }

                            if (isEditingCrop) {
                                InteractiveQuadCropBox(
                                    bitmap = rawBitmap!!,
                                    quad = quad,
                                    onQuadChange = { quad = it }
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { quad = ImageProcessingEngine.detectDocumentQuad(rawBitmap!!) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Auto Edge")
                                    }
                                    EasyPrintPrimaryButton(
                                        text = "Apply Warp",
                                        icon = Icons.Rounded.Crop,
                                        onClick = {
                                            scope.launch {
                                                croppedBitmap = withContext(Dispatchers.Default) {
                                                    ImageProcessingEngine.applyPerspectiveCrop(rawBitmap!!, quad)
                                                }
                                                isEditingCrop = false
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            } else {
                                previewBitmap?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Scanned document preview",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(340.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                }
                            }

                            // Filter, Brightness & Contrast Controls
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ImageProcessingEngine.ScanFilter.entries.forEach { f ->
                                    FilterChip(
                                        selected = filter == f,
                                        onClick = { filter = f },
                                        label = { Text(f.label) }
                                    )
                                }
                            }
                            Text("Brightness: ${brightness.toInt()}", style = MaterialTheme.typography.labelMedium)
                            Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -80f..80f)
                            Text("Contrast: ${"%.2f".format(contrast)}x", style = MaterialTheme.typography.labelMedium)
                            Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.6f..2.0f)

                            // Mode-Specific Output Actions
                            when (activeTab) {
                                0 -> { // Document Scanner (Multi-page PDF)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                val bmp = previewBitmap ?: return@OutlinedButton
                                                scope.launch {
                                                    val f = File(context.cacheDir, "scan_p_${System.currentTimeMillis()}.jpg")
                                                    withContext(Dispatchers.IO) {
                                                        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                                                    }
                                                    scannedPageFiles.add(f)
                                                    viewModel.showMessage("Added Page ${scannedPageFiles.size}. Capture another or Save PDF!")
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = null)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Add Page (${scannedPageFiles.size})")
                                        }
                                        EasyPrintPrimaryButton(
                                            text = "Save PDF",
                                            icon = Icons.Rounded.PictureAsPdf,
                                            onClick = {
                                                scope.launch {
                                                    val pagesToExport = scannedPageFiles.toMutableList()
                                                    if (pagesToExport.isEmpty() && previewBitmap != null) {
                                                        val tmp = File(context.cacheDir, "single_scan_${System.currentTimeMillis()}.jpg")
                                                        withContext(Dispatchers.IO) {
                                                            FileOutputStream(tmp).use { previewBitmap!!.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                                                        }
                                                        pagesToExport.add(tmp)
                                                    }
                                                    val outPdf = File(
                                                        File(viewModel.repository.workspaceRoot, "Scans"),
                                                        "ScanDoc_${System.currentTimeMillis() % 100000}.pdf"
                                                    )
                                                    PdfProcessingEngine.imagesToPdf(
                                                        items = pagesToExport.map { PdfProcessingEngine.ImageToPdfItem(it) },
                                                        paperSize = PaperSize.A4,
                                                        marginPoints = 12,
                                                        jpegQuality = 90,
                                                        outputFile = outPdf
                                                    ).fold(
                                                        onSuccess = {
                                                            scannedPageFiles.clear()
                                                            viewModel.refreshFiles()
                                                            viewModel.showMessage("Saved ${it.name} (${pagesToExport.size} pages)")
                                                        },
                                                        onFailure = { viewModel.showMessage("Save failed: ${it.message}") }
                                                    )
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                1 -> { // Image Scanner (JPG or PNG)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(selected = !imageSaveAsPng, onClick = { imageSaveAsPng = false }, label = { Text("Save as JPG") })
                                        FilterChip(selected = imageSaveAsPng, onClick = { imageSaveAsPng = true }, label = { Text("Save as PNG") })
                                    }
                                    EasyPrintPrimaryButton(
                                        text = "Save Image to Gallery & Workspace",
                                        icon = Icons.Rounded.Save,
                                        onClick = {
                                            val bmp = previewBitmap ?: return@EasyPrintPrimaryButton
                                            scope.launch {
                                                val ext = if (imageSaveAsPng) "png" else "jpg"
                                                val name = "EasyPrint_Scan_${System.currentTimeMillis() % 100000}.$ext"
                                                val outFile = File(File(viewModel.repository.workspaceRoot, "Images"), name)
                                                withContext(Dispatchers.IO) {
                                                    FileOutputStream(outFile).use { fos ->
                                                        bmp.compress(
                                                            if (imageSaveAsPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                                                            94,
                                                            fos
                                                        )
                                                    }
                                                    PdfProcessingEngine.saveBitmapToGallery(context, bmp, name, imageSaveAsPng, 94)
                                                }
                                                viewModel.refreshFiles()
                                                viewModel.showMessage("Saved $name to Gallery & EasyPrint/Images")
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                else -> { // Mode 3: Scan & Print
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Copies: $scanCopies", style = MaterialTheme.typography.titleSmall)
                                        Row {
                                            IconButton(onClick = { if (scanCopies > 1) scanCopies-- }) {
                                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease copies")
                                            }
                                            IconButton(onClick = { if (scanCopies < 50) scanCopies++ }) {
                                                Icon(Icons.Rounded.Add, contentDescription = "Increase copies")
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        PaperSize.entries.forEach { size ->
                                            FilterChip(
                                                selected = scanPaperSize == size,
                                                onClick = { scanPaperSize = size },
                                                label = { Text(size.name.replace("_", " ")) }
                                            )
                                        }
                                    }
                                    EasyPrintPrimaryButton(
                                        text = "Scan & Direct Print Now",
                                        icon = Icons.Rounded.Print,
                                        onClick = {
                                            val bmp = previewBitmap ?: return@EasyPrintPrimaryButton
                                            scope.launch {
                                                val tmpImg = File(context.cacheDir, "photocopy_${System.currentTimeMillis()}.jpg")
                                                withContext(Dispatchers.IO) {
                                                    FileOutputStream(tmpImg).use { bmp.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                                                }
                                                val outPdf = File(File(viewModel.repository.workspaceRoot, "Scans"), "Photocopy_${System.currentTimeMillis() % 10000}.pdf")
                                                PdfProcessingEngine.imagesToPdf(
                                                    items = listOf(PdfProcessingEngine.ImageToPdfItem(tmpImg)),
                                                    paperSize = scanPaperSize,
                                                    marginPoints = 10,
                                                    jpegQuality = 92,
                                                    outputFile = outPdf
                                                ).onSuccess {
                                                    viewModel.refreshFiles()
                                                    onPrintFile(it)
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun InteractiveQuadCropBox(
    bitmap: Bitmap,
    quad: ImageProcessingEngine.DocumentQuad,
    onQuadChange: (ImageProcessingEngine.DocumentQuad) -> Unit
) {
    val aspect = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)).coerceIn(0.55f, 1.8f)
    var activeCorner by remember { mutableIntStateOf(-1) }
    val primary = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Document to crop",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(quad) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val corners = listOf(quad.topLeft, quad.topRight, quad.bottomRight, quad.bottomLeft)
                            activeCorner = corners.indices.minByOrNull { idx ->
                                hypot(corners[idx].x * w - offset.x, corners[idx].y * h - offset.y)
                            } ?: -1
                        },
                        onDragEnd = { activeCorner = -1 },
                        onDrag = { change, _ ->
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = (change.position.x / w).coerceIn(0.02f, 0.98f)
                            val ny = (change.position.y / h).coerceIn(0.02f, 0.98f)
                            val updated = when (activeCorner) {
                                0 -> quad.copy(topLeft = PointF(nx, ny))
                                1 -> quad.copy(topRight = PointF(nx, ny))
                                2 -> quad.copy(bottomRight = PointF(nx, ny))
                                3 -> quad.copy(bottomLeft = PointF(nx, ny))
                                else -> quad
                            }
                            onQuadChange(updated)
                        }
                    )
                }
        ) {
            val tl = Offset(quad.topLeft.x * size.width, quad.topLeft.y * size.height)
            val tr = Offset(quad.topRight.x * size.width, quad.topRight.y * size.height)
            val br = Offset(quad.bottomRight.x * size.width, quad.bottomRight.y * size.height)
            val bl = Offset(quad.bottomLeft.x * size.width, quad.bottomLeft.y * size.height)

            val path = Path().apply {
                moveTo(tl.x, tl.y)
                lineTo(tr.x, tr.y)
                lineTo(br.x, br.y)
                lineTo(bl.x, bl.y)
                close()
            }
            drawPath(path, color = primary.copy(alpha = 0.22f))
            drawPath(path, color = primary, style = Stroke(width = 4f))

            listOf(tl, tr, br, bl).forEach { pt ->
                drawCircle(color = Color.White, radius = 18f, center = pt)
                drawCircle(color = primary, radius = 12f, center = pt)
            }
        }
    }
}
