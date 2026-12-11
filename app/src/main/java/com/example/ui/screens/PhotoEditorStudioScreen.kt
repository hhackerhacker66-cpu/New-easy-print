package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.model.PaperSize
import com.example.engine.ImageProcessingEngine
import com.example.engine.PdfProcessingEngine
import com.example.engine.PhotoEditorEngine
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot

private enum class StudioToolMode(val label: String) {
    EDIT("EDIT"),
    CROP("CROP"),
    ANNOTATE("ANNOTATE")
}

private enum class CropHandle {
    NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE
}

@Composable
fun PhotoEditorStudioScreen(
    viewModel: EasyPrintViewModel,
    initialMode: String = "EDIT",
    onPrintFile: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var toolMode by remember(initialMode) {
        mutableStateOf(
            when (initialMode.uppercase()) {
                "CROP" -> StudioToolMode.CROP
                "ANNOTATE" -> StudioToolMode.ANNOTATE
                else -> StudioToolMode.EDIT
            }
        )
    }

    val photos = remember { mutableStateListOf<PhotoEditorEngine.PhotoEditState>() }
    val thumbnails = remember { mutableStateListOf<Bitmap?>() }
    var selectedIdx by remember { mutableIntStateOf(0) }

    var activeSourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var renderedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showOriginalCompare by remember { mutableStateOf(false) }
    var showFinalPreviewDialog by remember { mutableStateOf(false) }
    var finalPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    // Zoom & Reposition (Pan) state in EDIT mode
    var viewZoom by remember { mutableFloatStateOf(1f) }
    var viewPanX by remember { mutableFloatStateOf(0f) }
    var viewPanY by remember { mutableFloatStateOf(0f) }

    // Annotation controls
    var showAddTextDialog by remember { mutableStateOf(false) }
    var freehandDrawActive by remember { mutableStateOf(false) }
    var selectedInkColor by remember { mutableIntStateOf(AndroidColor.parseColor("#DC2626")) }
    var activeStrokePoints by remember { mutableStateOf<List<PhotoEditorEngine.DrawPoint>>(emptyList()) }
    var pdfPaperSize by remember { mutableStateOf(PaperSize.A4) }

    val activePhoto = photos.getOrNull(selectedIdx)

    // Clean up bitmaps on dispose to prevent memory leaks
    DisposableEffect(Unit) {
        onDispose {
            activeSourceBitmap?.recycle()
            renderedPreviewBitmap?.recycle()
            finalPreviewBitmap?.recycle()
            thumbnails.forEach { it?.recycle() }
        }
    }

    // Load active photo source bitmap whenever selection changes
    LaunchedEffect(activePhoto?.file?.absolutePath) {
        viewZoom = 1f
        viewPanX = 0f
        viewPanY = 0f
        val file = activePhoto?.file
        val old = activeSourceBitmap
        activeSourceBitmap = if (file != null) {
            withContext(Dispatchers.IO) { PhotoEditorEngine.decodeSampledBitmap(file, 1100) }
        } else null
        old?.recycle()
    }

    // Re-render live edited preview when color/rotation/annotations change
    LaunchedEffect(
        activePhoto?.file?.absolutePath,
        activePhoto?.rotationDegrees,
        activePhoto?.brightness,
        activePhoto?.contrast,
        activePhoto?.filter,
        activePhoto?.crop,
        activePhoto?.textAnnotations,
        activePhoto?.strokes,
        toolMode
    ) {
        val current = activePhoto ?: run {
            renderedPreviewBitmap = null
            return@LaunchedEffect
        }
        // In CROP mode we display the uncropped image with interactive crop handles overlaid;
        // in EDIT / ANNOTATE mode we show the live cropped + color-adjusted + annotated preview!
        val previewState = if (toolMode == StudioToolMode.CROP) {
            current.copy(
                crop = PhotoEditorEngine.NormalizedCropRect(),
                textAnnotations = emptyList(),
                strokes = emptyList()
            )
        } else current

        val old = renderedPreviewBitmap
        renderedPreviewBitmap = PhotoEditorEngine.renderEditedBitmap(previewState, maxDimension = 960)
        old?.recycle()
    }

    fun updateActivePhoto(transform: (PhotoEditorEngine.PhotoEditState) -> PhotoEditorEngine.PhotoEditState) {
        if (selectedIdx in photos.indices) {
            photos[selectedIdx] = transform(photos[selectedIdx])
        }
    }

    fun importPhotoUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            isBusy = true
            uris.forEach { uri ->
                viewModel.repository.importUriToWorkspace(uri, "Images", "photo_edit").onSuccess { file ->
                    val thumb = withContext(Dispatchers.IO) {
                        PhotoEditorEngine.decodeSampledBitmap(file, 200)
                    }
                    photos.add(PhotoEditorEngine.PhotoEditState(file = file))
                    thumbnails.add(thumb)
                }.onFailure {
                    viewModel.showMessage("Could not import photo: ${it.message}")
                }
            }
            if (photos.isNotEmpty() && selectedIdx !in photos.indices) {
                selectedIdx = 0
            } else if (photos.isNotEmpty()) {
                selectedIdx = photos.lastIndex
            }
            viewModel.refreshFiles()
            isBusy = false
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris -> importPhotoUris(uris) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> importPhotoUris(uris) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("photo_editor_studio_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Upload Bar (Gallery & File Manager, supports multiple photos)
        item {
            EasyPrintCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Photo Upload, Edit & Crop Studio", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${photos.size} photo(s) loaded • Crop, rotate, resize, brightness, contrast, annotations & PDF",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EasyPrintPrimaryButton(
                            text = if (photos.isEmpty()) "Upload Photos" else "Add Photos",
                            icon = Icons.Rounded.AddPhotoAlternate,
                            onClick = {
                                galleryPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("photo_studio_upload_gallery")
                        )
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("image/*")) },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("photo_studio_upload_files")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("File Manager")
                        }
                    }

                    // Multi-photo thumbnail strip
                    if (photos.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            photos.forEachIndexed { idx, _ ->
                                val isSel = idx == selectedIdx
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            width = if (isSel) 2.5.dp else 1.dp,
                                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable { selectedIdx = idx }
                                ) {
                                    thumbnails.getOrNull(idx)?.let { bmp ->
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Photo ${idx + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(2.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                            .clickable {
                                                thumbnails.getOrNull(idx)?.recycle()
                                                thumbnails.removeAt(idx)
                                                photos.removeAt(idx)
                                                selectedIdx = selectedIdx.coerceIn(0, (photos.size - 1).coerceAtLeast(0))
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Remove photo",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (activePhoto == null) {
            item {
                EasyPrintCard(contentPadding = PaddingValues(28.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "Upload photo",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Text("Select One or More Photos", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Upload photos from your gallery or file manager to crop manually, rotate, resize, zoom, adjust brightness & contrast, add text/ink annotations, convert to PDF, or print directly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            // Mode Toolbar: Explicit EDIT | CROP | ANNOTATE buttons
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = toolMode == StudioToolMode.EDIT,
                        onClick = {
                            toolMode = StudioToolMode.EDIT
                            freehandDrawActive = false
                        },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text("EDIT") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_mode_edit_button")
                    )
                    FilterChip(
                        selected = toolMode == StudioToolMode.CROP,
                        onClick = {
                            toolMode = StudioToolMode.CROP
                            freehandDrawActive = false
                            viewZoom = 1f; viewPanX = 0f; viewPanY = 0f
                        },
                        leadingIcon = { Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text("CROP") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_mode_crop_button")
                    )
                    FilterChip(
                        selected = toolMode == StudioToolMode.ANNOTATE,
                        onClick = {
                            toolMode = StudioToolMode.ANNOTATE
                            viewZoom = 1f; viewPanX = 0f; viewPanY = 0f
                        },
                        leadingIcon = { Icon(Icons.Rounded.Draw, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text("ANNOTATE") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_mode_annotate_button")
                    )
                }
            }

            // Interactive Canvas Preview (Manual Crop Handles / Zoom & Pan / Freehand Draw)
            item {
                val displayBmp = if (showOriginalCompare) activeSourceBitmap else (renderedPreviewBitmap ?: activeSourceBitmap)
                val outDims = activeSourceBitmap?.let { src ->
                    PhotoEditorEngine.computeOutputDimensions(
                        src.width, src.height,
                        activePhoto.crop, activePhoto.rotationDegrees, activePhoto.resizePercent
                    )
                }

                EasyPrintCard(contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPillBadge(
                                text = when {
                                    showOriginalCompare -> "ORIGINAL PHOTO"
                                    toolMode == StudioToolMode.CROP -> "DRAG CORNERS TO CROP"
                                    toolMode == StudioToolMode.ANNOTATE && freehandDrawActive -> "DRAWING MODE ACTIVE"
                                    else -> outDims?.let { "${it.first} × ${it.second} px" } ?: "LIVE PREVIEW"
                                },
                                dotColor = if (toolMode == StudioToolMode.CROP) MaterialTheme.colorScheme.primary else StatusGreen
                            )
                            Row {
                                IconButton(onClick = { showOriginalCompare = !showOriginalCompare }) {
                                    Icon(
                                        Icons.Rounded.Compare,
                                        contentDescription = "Compare with original",
                                        tint = if (showOriginalCompare) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            isBusy = true
                                            val old = finalPreviewBitmap
                                            finalPreviewBitmap = PhotoEditorEngine.renderEditedBitmap(activePhoto, 1400)
                                            old?.recycle()
                                            showFinalPreviewDialog = true
                                            isBusy = false
                                        }
                                    }
                                ) {
                                    Icon(Icons.Rounded.Visibility, contentDescription = "Full screen preview")
                                }
                            }
                        }

                        var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
                        var draggingHandle by remember { mutableStateOf(CropHandle.NONE) }

                        val cropHandlePrimary = MaterialTheme.colorScheme.primary
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.82f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .onSizeChanged { boxSize = it }
                                .then(
                                    when {
                                        toolMode == StudioToolMode.CROP -> Modifier.pointerInput(selectedIdx) {
                                            detectDragGestures(
                                                onDragStart = { offset ->
                                                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                                                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                                                    val nx = offset.x / w
                                                    val ny = offset.y / h
                                                    val c = photos.getOrNull(selectedIdx)?.crop ?: return@detectDragGestures
                                                    val thresh = 0.13f
                                                    draggingHandle = when {
                                                        hypot(nx - c.left, ny - c.top) < thresh -> CropHandle.TOP_LEFT
                                                        hypot(nx - c.right, ny - c.top) < thresh -> CropHandle.TOP_RIGHT
                                                        hypot(nx - c.left, ny - c.bottom) < thresh -> CropHandle.BOTTOM_LEFT
                                                        hypot(nx - c.right, ny - c.bottom) < thresh -> CropHandle.BOTTOM_RIGHT
                                                        nx in c.left..c.right && ny in c.top..c.bottom -> CropHandle.MOVE
                                                        else -> CropHandle.NONE
                                                    }
                                                },
                                                onDragEnd = { draggingHandle = CropHandle.NONE },
                                                onDragCancel = { draggingHandle = CropHandle.NONE },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                                                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                                                    val dx = dragAmount.x / w
                                                    val dy = dragAmount.y / h
                                                    updateActivePhoto { st ->
                                                        val c = st.crop
                                                        val next = when (draggingHandle) {
                                                            CropHandle.TOP_LEFT -> c.copy(left = c.left + dx, top = c.top + dy).clamped()
                                                            CropHandle.TOP_RIGHT -> c.copy(right = c.right + dx, top = c.top + dy).clamped()
                                                            CropHandle.BOTTOM_LEFT -> c.copy(left = c.left + dx, bottom = c.bottom + dy).clamped()
                                                            CropHandle.BOTTOM_RIGHT -> c.copy(right = c.right + dx, bottom = c.bottom + dy).clamped()
                                                            CropHandle.MOVE -> {
                                                                val cw = c.right - c.left
                                                                val ch = c.bottom - c.top
                                                                val nl = (c.left + dx).coerceIn(0f, 1f - cw)
                                                                val nt = (c.top + dy).coerceIn(0f, 1f - ch)
                                                                PhotoEditorEngine.NormalizedCropRect(nl, nt, nl + cw, nt + ch)
                                                            }
                                                            CropHandle.NONE -> c
                                                        }
                                                        st.copy(crop = next)
                                                    }
                                                }
                                            )
                                        }

                                        toolMode == StudioToolMode.ANNOTATE && freehandDrawActive -> Modifier.pointerInput(selectedIdx, selectedInkColor) {
                                            detectDragGestures(
                                                onDragStart = { offset ->
                                                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                                                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                                                    activeStrokePoints = listOf(
                                                        PhotoEditorEngine.DrawPoint((offset.x / w).coerceIn(0f, 1f), (offset.y / h).coerceIn(0f, 1f))
                                                    )
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                                                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                                                    val pt = PhotoEditorEngine.DrawPoint(
                                                        (change.position.x / w).coerceIn(0f, 1f),
                                                        (change.position.y / h).coerceIn(0f, 1f)
                                                    )
                                                    activeStrokePoints = activeStrokePoints + pt
                                                },
                                                onDragEnd = {
                                                    if (activeStrokePoints.size >= 2) {
                                                        val finished = PhotoEditorEngine.FreehandStroke(
                                                            points = activeStrokePoints,
                                                            colorArgb = selectedInkColor
                                                        )
                                                        updateActivePhoto { it.copy(strokes = it.strokes + finished) }
                                                    }
                                                    activeStrokePoints = emptyList()
                                                },
                                                onDragCancel = { activeStrokePoints = emptyList() }
                                            )
                                        }

                                        else -> Modifier.pointerInput(selectedIdx) {
                                            detectTransformGestures { _, pan, zoom, _ ->
                                                val nextZoom = (viewZoom * zoom).coerceIn(1f, 3.5f)
                                                viewZoom = nextZoom
                                                if (nextZoom > 1.02f) {
                                                    viewPanX = (viewPanX + pan.x).coerceIn(-350f, 350f)
                                                    viewPanY = (viewPanY + pan.y).coerceIn(-350f, 350f)
                                                } else {
                                                    viewPanX = 0f
                                                    viewPanY = 0f
                                                }
                                            }
                                        }
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (displayBmp != null) {
                                Image(
                                    bitmap = displayBmp.asImageBitmap(),
                                    contentDescription = "Edited photo preview",
                                    contentScale = if (toolMode == StudioToolMode.CROP) ContentScale.FillBounds else ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer(
                                            scaleX = if (toolMode == StudioToolMode.EDIT) viewZoom else 1f,
                                            scaleY = if (toolMode == StudioToolMode.EDIT) viewZoom else 1f,
                                            translationX = if (toolMode == StudioToolMode.EDIT) viewPanX else 0f,
                                            translationY = if (toolMode == StudioToolMode.EDIT) viewPanY else 0f
                                        )
                                )
                            }

                            // Interactive Crop Frame Overlay
                            if (toolMode == StudioToolMode.CROP) {
                                val c = activePhoto.crop
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val l = c.left * size.width
                                    val t = c.top * size.height
                                    val r = c.right * size.width
                                    val b = c.bottom * size.height
                                    val mask = Color.Black.copy(alpha = 0.55f)
                                    // Outside shaded masks
                                    drawRect(mask, Offset(0f, 0f), Size(size.width, t))
                                    drawRect(mask, Offset(0f, b), Size(size.width, size.height - b))
                                    drawRect(mask, Offset(0f, t), Size(l, b - t))
                                    drawRect(mask, Offset(r, t), Size(size.width - r, b - t))

                                    // Crop border + rule-of-thirds grid
                                    drawRect(
                                        color = Color.White,
                                        topLeft = Offset(l, t),
                                        size = Size(r - l, b - t),
                                        style = Stroke(width = 3f)
                                    )
                                    val thirdW = (r - l) / 3f
                                    val thirdH = (b - t) / 3f
                                    for (i in 1..2) {
                                        drawLine(Color.White.copy(alpha = 0.45f), Offset(l + thirdW * i, t), Offset(l + thirdW * i, b), 1.2f)
                                        drawLine(Color.White.copy(alpha = 0.45f), Offset(l, t + thirdH * i), Offset(r, t + thirdH * i), 1.2f)
                                    }
                                    // Draggable corner circles
                                    listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { corner ->
                                        drawCircle(cropHandlePrimary, radius = 15f, center = corner)
                                        drawCircle(Color.White, radius = 9f, center = corner)
                                    }
                                }
                            }

                            // Live Freehand Stroke preview while dragging
                            if (activeStrokePoints.size >= 2) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val path = Path()
                                    activeStrokePoints.forEachIndexed { idx, pt ->
                                        val px = pt.normX * size.width
                                        val py = pt.normY * size.height
                                        if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                                    }
                                    drawPath(
                                        path = path,
                                        color = Color(selectedInkColor),
                                        style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Tool Controls Card for EDIT / CROP / ANNOTATE
            item {
                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (toolMode) {
                            StudioToolMode.EDIT -> {
                                Text("Rotate, Resize, Zoom & Color", style = MaterialTheme.typography.titleSmall)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { updateActivePhoto { it.copy(rotationDegrees = (it.rotationDegrees + 270) % 360) } },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.RotateLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("-90°")
                                    }
                                    OutlinedButton(
                                        onClick = { updateActivePhoto { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) } },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("+90°")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            viewZoom = 1f; viewPanX = 0f; viewPanY = 0f
                                            updateActivePhoto {
                                                it.copy(
                                                    rotationDegrees = 0,
                                                    resizePercent = 100,
                                                    brightness = 0f,
                                                    contrast = 1f,
                                                    filter = ImageProcessingEngine.ScanFilter.ORIGINAL
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = "Reset edits", modifier = Modifier.size(18.dp))
                                    }
                                }

                                // Filter Chips
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ImageProcessingEngine.ScanFilter.entries.forEach { f ->
                                        FilterChip(
                                            selected = activePhoto.filter == f,
                                            onClick = { updateActivePhoto { it.copy(filter = f) } },
                                            label = { Text(f.label) }
                                        )
                                    }
                                }

                                Text("Brightness: ${activePhoto.brightness.toInt()}", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.brightness,
                                    onValueChange = { v -> updateActivePhoto { it.copy(brightness = v) } },
                                    valueRange = -100f..100f
                                )

                                Text("Contrast: ${"%.2f".format(activePhoto.contrast)}×", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.contrast,
                                    onValueChange = { v -> updateActivePhoto { it.copy(contrast = v) } },
                                    valueRange = 0.5f..2.0f
                                )

                                Text("Resize Output: ${activePhoto.resizePercent}%", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.resizePercent.toFloat(),
                                    onValueChange = { v -> updateActivePhoto { it.copy(resizePercent = v.toInt()) } },
                                    valueRange = 40f..150f
                                )

                                Text("Preview Zoom & Pan: ${"%.1f".format(viewZoom)}× (pinch or drag preview)", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = viewZoom,
                                    onValueChange = { z ->
                                        viewZoom = z
                                        if (z <= 1.02f) { viewPanX = 0f; viewPanY = 0f }
                                    },
                                    valueRange = 1f..3.5f
                                )
                            }

                            StudioToolMode.CROP -> {
                                Text("Manual Adjustable Crop & Aspect Presets", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Drag any of the 4 blue corner handles on the photo above, or drag inside the rectangle to reposition your crop area.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val srcW = activeSourceBitmap?.width ?: 1000
                                val srcH = activeSourceBitmap?.height ?: 1000
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        "Full" to PhotoEditorEngine.NormalizedCropRect(0f, 0f, 1f, 1f),
                                        "1:1 Square" to PhotoEditorEngine.aspectRatioCrop(srcW, srcH, 1f),
                                        "4:3 Photo" to PhotoEditorEngine.aspectRatioCrop(srcW, srcH, 4f / 3f),
                                        "A4 Portrait" to PhotoEditorEngine.aspectRatioCrop(srcW, srcH, 210f / 297f),
                                        "Passport 35×45" to PhotoEditorEngine.aspectRatioCrop(srcW, srcH, 35f / 45f),
                                        "ID CR80" to PhotoEditorEngine.aspectRatioCrop(srcW, srcH, 85.6f / 54f)
                                    ).forEach { (label, rect) ->
                                        FilterChip(
                                            selected = false,
                                            onClick = { updateActivePhoto { it.copy(crop = rect) } },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                                EasyPrintPrimaryButton(
                                    text = "Apply Crop & Preview",
                                    icon = Icons.Rounded.Crop,
                                    onClick = {
                                        toolMode = StudioToolMode.EDIT
                                        viewModel.showMessage("Crop applied to photo")
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("apply_crop_button")
                                )
                            }

                            StudioToolMode.ANNOTATE -> {
                                Text("Text & Freehand Annotations", style = MaterialTheme.typography.titleSmall)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EasyPrintPrimaryButton(
                                        text = "Add Text",
                                        icon = Icons.Rounded.TextFields,
                                        onClick = { showAddTextDialog = true },
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = { freehandDrawActive = !freehandDrawActive },
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (freehandDrawActive) "Drawing ON" else "Draw Pen")
                                    }
                                }

                                // Ink & Text Color Swatches
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Color:", style = MaterialTheme.typography.labelMedium)
                                    listOf(
                                        AndroidColor.parseColor("#DC2626"),
                                        AndroidColor.parseColor("#155EEF"),
                                        AndroidColor.parseColor("#0F172A"),
                                        AndroidColor.parseColor("#059669"),
                                        AndroidColor.WHITE
                                    ).forEach { argb ->
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(Color(argb))
                                                .border(
                                                    width = if (selectedInkColor == argb) 3.dp else 1.dp,
                                                    color = if (selectedInkColor == argb) MaterialTheme.colorScheme.primary else Color.Gray,
                                                    shape = CircleShape
                                                )
                                                .clickable { selectedInkColor = argb }
                                        )
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    IconButton(
                                        enabled = activePhoto.strokes.isNotEmpty() || activePhoto.textAnnotations.isNotEmpty(),
                                        onClick = {
                                            updateActivePhoto { st ->
                                                when {
                                                    st.strokes.isNotEmpty() -> st.copy(strokes = st.strokes.dropLast(1))
                                                    st.textAnnotations.isNotEmpty() -> st.copy(textAnnotations = st.textAnnotations.dropLast(1))
                                                    else -> st
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Undo, contentDescription = "Undo annotation")
                                    }
                                }

                                if (activePhoto.textAnnotations.isNotEmpty()) {
                                    activePhoto.textAnnotations.forEach { note ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("Text: \"${note.text}\"", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                            TextButton(
                                                onClick = {
                                                    updateActivePhoto { st ->
                                                        st.copy(textAnnotations = st.textAnnotations.filterNot { it.id == note.id })
                                                    }
                                                }
                                            ) { Text("Remove") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Save, Multi-Photo to PDF & Direct Print Actions Card
            item {
                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Save, Convert to PDF & Direct Print", style = MaterialTheme.typography.titleSmall)

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PaperSize.entries.forEach { ps ->
                                FilterChip(
                                    selected = pdfPaperSize == ps,
                                    onClick = { pdfPaperSize = ps },
                                    label = { Text(ps.name.replace("_", " ")) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                enabled = !isBusy,
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        val outFile = File(
                                            File(viewModel.repository.workspaceRoot, "Images"),
                                            "Edited_Photo_${System.currentTimeMillis() % 100000}.jpg"
                                        )
                                        PhotoEditorEngine.saveEditedPhoto(activePhoto, outFile).fold(
                                            onSuccess = { saved ->
                                                PhotoEditorEngine.decodeSampledBitmap(saved, 2200)?.let { bmp ->
                                                    PdfProcessingEngine.saveBitmapToGallery(context, bmp, saved.name, false, 94)
                                                    bmp.recycle()
                                                }
                                                viewModel.refreshFiles()
                                                viewModel.showMessage("Saved ${saved.name} to EasyPrint & Gallery")
                                            },
                                            onFailure = { viewModel.showMessage("Save failed: ${it.message}") }
                                        )
                                        isBusy = false
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_edited_photo_button")
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Photo")
                            }

                            OutlinedButton(
                                enabled = !isBusy,
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        val outPdf = File(
                                            File(viewModel.repository.workspaceRoot, "PDFs"),
                                            "Photos_${photos.size}pg_${System.currentTimeMillis() % 10000}.pdf"
                                        )
                                        PhotoEditorEngine.convertEditedPhotosToPdf(
                                            states = photos.toList(),
                                            paperSize = pdfPaperSize,
                                            outputFile = outPdf
                                        ).fold(
                                            onSuccess = { pdf ->
                                                viewModel.refreshFiles()
                                                viewModel.showMessage("Created ${pdf.name} (${photos.size} page PDF)")
                                                onPrintFile(pdf)
                                            },
                                            onFailure = { viewModel.showMessage("PDF creation failed: ${it.message}") }
                                        )
                                        isBusy = false
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("photos_to_pdf_button")
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("To PDF (${photos.size})")
                            }
                        }

                        EasyPrintPrimaryButton(
                            text = if (photos.size > 1) "Print All ${photos.size} Edited Photos" else "Print Edited Photo Directly",
                            icon = Icons.Rounded.Print,
                            enabled = !isBusy,
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    if (photos.size > 1) {
                                        val outPdf = File(
                                            File(viewModel.repository.workspaceRoot, "PDFs"),
                                            "PrintPhotos_${System.currentTimeMillis() % 10000}.pdf"
                                        )
                                        PhotoEditorEngine.convertEditedPhotosToPdf(
                                            states = photos.toList(),
                                            paperSize = pdfPaperSize,
                                            outputFile = outPdf
                                        ).fold(
                                            onSuccess = { onPrintFile(it) },
                                            onFailure = { viewModel.showMessage("Print prepare failed: ${it.message}") }
                                        )
                                    } else {
                                        val outFile = File(
                                            File(viewModel.repository.workspaceRoot, "Images"),
                                            "PrintReady_${System.currentTimeMillis() % 10000}.jpg"
                                        )
                                        PhotoEditorEngine.saveEditedPhoto(activePhoto, outFile).fold(
                                            onSuccess = { onPrintFile(it) },
                                            onFailure = { viewModel.showMessage("Print prepare failed: ${it.message}") }
                                        )
                                    }
                                    isBusy = false
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("print_edited_photo_button")
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    // Add Text Annotation Dialog
    if (showAddTextDialog) {
        var noteText by remember { mutableStateOf("") }
        var posY by remember { mutableFloatStateOf(0.82f) }
        var fontSizeFrac by remember { mutableFloatStateOf(0.06f) }
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            title = { Text("Add Text Annotation") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { if (it.length <= 60) noteText = it },
                        label = { Text("Annotation Text") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Vertical Position: ${(posY * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    Slider(value = posY, onValueChange = { posY = it }, valueRange = 0.1f..0.92f)
                    Text("Text Size", style = MaterialTheme.typography.labelSmall)
                    Slider(value = fontSizeFrac, onValueChange = { fontSizeFrac = it }, valueRange = 0.035f..0.11f)
                }
            },
            confirmButton = {
                EasyPrintPrimaryButton(
                    text = "Add to Photo",
                    enabled = noteText.trim().isNotEmpty(),
                    onClick = {
                        updateActivePhoto { st ->
                            st.copy(
                                textAnnotations = st.textAnnotations + PhotoEditorEngine.TextAnnotation(
                                    text = noteText.trim(),
                                    normX = 0.5f,
                                    normY = posY,
                                    colorArgb = selectedInkColor,
                                    sizeFraction = fontSizeFrac
                                )
                            )
                        }
                        showAddTextDialog = false
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showAddTextDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Full Preview Before Saving / Printing Dialog
    if (showFinalPreviewDialog) {
        AlertDialog(
            onDismissRequest = { showFinalPreviewDialog = false },
            title = { Text("Edited Photo Preview") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    finalPreviewBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Final edited photo preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: CircularProgressIndicator()
                }
            },
            confirmButton = {
                TextButton(onClick = { showFinalPreviewDialog = false }) { Text("Done") }
            }
        )
    }
}
