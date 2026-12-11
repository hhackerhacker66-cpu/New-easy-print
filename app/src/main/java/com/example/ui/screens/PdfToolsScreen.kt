package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.PaperSize
import com.example.engine.PdfProcessingEngine
import com.example.printing.PrintDocumentFormatter
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class EditablePdfPage(
    val sourceIndex: Int,
    val rotation: Int = 0,
    val selectedForExtract: Boolean = false,
    val thumbnail: Bitmap? = null
)

private data class EditableImageItem(
    val file: File,
    val rotation: Int = 0,
    val cropInset: Float = 0f,
    val preview: Bitmap? = null
)

@Composable
fun PdfToolsScreen(
    viewModel: EasyPrintViewModel,
    initialTab: Int = 0,
    onPrintFile: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 5)) }
    var isBusy by remember { mutableStateOf(false) }
    var lastOutputFile by remember { mutableStateOf<File?>(null) }
    var lastStatusSummary by remember { mutableStateOf<String?>(null) }

    // Tab 0: View / Rotate / Delete / Rearrange / Extract / Rename
    var activePdf by remember { mutableStateOf<File?>(null) }
    var activePdfTotalPages by remember { mutableIntStateOf(0) }
    var renameOutputName by remember { mutableStateOf("Edited_Document") }
    val editablePages = remember { mutableStateListOf<EditablePdfPage>() }
    var previewListIndex by remember { mutableStateOf<Int?>(null) }

    // Tab 1: Merge PDFs
    val mergeList = remember { mutableStateListOf<File>() }
    var mergeOutputName by remember { mutableStateOf("Merged_EasyPrint") }

    // Tab 2: Split PDF
    var splitPdf by remember { mutableStateOf<File?>(null) }
    var splitPageCount by remember { mutableIntStateOf(0) }
    var splitRangesText by remember { mutableStateOf("1-1") }

    // Tab 3: Compress PDF
    var compressPdf by remember { mutableStateOf<File?>(null) }
    var compressLevel by remember { mutableIntStateOf(2) }

    // Tab 4: PDF to Image
    var p2iPdf by remember { mutableStateOf<File?>(null) }
    var p2iPageCount by remember { mutableIntStateOf(0) }
    var p2iRange by remember { mutableStateOf("") }
    var p2iIsPng by remember { mutableStateOf(false) }
    var p2iQuality by remember { mutableFloatStateOf(90f) }
    var p2iSaveGallery by remember { mutableStateOf(true) }
    var p2iOutputs by remember { mutableStateOf<List<File>>(emptyList()) }

    // Tab 5: Image to PDF
    val imageItems = remember { mutableStateListOf<EditableImageItem>() }
    var i2pPaperSize by remember { mutableStateOf(PaperSize.A4) }
    var i2pMarginPt by remember { mutableIntStateOf(18) }
    var i2pQuality by remember { mutableFloatStateOf(88f) }
    var i2pOutputName by remember { mutableStateOf("Photos_EasyPrint") }

    DisposableEffect(Unit) {
        onDispose {
            editablePages.forEach { it.thumbnail?.takeIf { b -> !b.isRecycled }?.recycle() }
            imageItems.forEach { it.preview?.takeIf { b -> !b.isRecycled }?.recycle() }
        }
    }

    val singlePdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            viewModel.repository.importUriToWorkspace(uri, "PDFs", "pdf_input").onSuccess { file ->
                val count = PdfProcessingEngine.getPageCount(file)
                when (activeTab) {
                    0 -> {
                        editablePages.forEach { it.thumbnail?.takeIf { b -> !b.isRecycled }?.recycle() }
                        editablePages.clear()
                        activePdf = file
                        activePdfTotalPages = count
                        renameOutputName = file.nameWithoutExtension
                        for (i in 0 until count.coerceAtMost(60)) {
                            val thumb = PdfProcessingEngine.renderPageBitmap(file, i, 280)
                            editablePages.add(EditablePdfPage(i, 0, false, thumb))
                        }
                    }
                    1 -> mergeList.add(file)
                    2 -> {
                        splitPdf = file
                        splitPageCount = count
                        splitRangesText = if (count >= 2) "1-${count / 2}; ${count / 2 + 1}-$count" else "1-1"
                    }
                    3 -> compressPdf = file
                    4 -> {
                        p2iPdf = file
                        p2iPageCount = count
                        p2iRange = if (count > 0) "1-$count" else ""
                    }
                }
            }.onFailure { viewModel.showMessage("Could not open PDF: ${it.message}") }
            isBusy = false
        }
    }

    val multiPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            uris.forEach { uri ->
                viewModel.repository.importUriToWorkspace(uri, "PDFs", "merge_in").onSuccess { file ->
                    mergeList.add(file)
                }
            }
            isBusy = false
        }
    }

    val multiImagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            uris.forEach { uri ->
                viewModel.repository.importUriToWorkspace(uri, "Images", "i2p_img").onSuccess { file ->
                    val bmp = withContext(Dispatchers.IO) {
                        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                        BitmapFactory.decodeFile(file.absolutePath, opts)
                    }
                    imageItems.add(EditableImageItem(file = file, preview = bmp))
                }
            }
            isBusy = false
        }
    }

    val tabs = listOf("View & Edit", "Merge", "Split", "Compress", "PDF → Image", "Image → PDF")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("pdf_tools_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Mode Selector Strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        label = { Text(label) }
                    )
                }
            }
        }

        if (isBusy) {
            item {
                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text("Processing offline on device...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // Result Banner when an output PDF is created
        lastOutputFile?.let { outFile ->
            item {
                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatusPillBadge(text = "Saved Locally (100% Offline)", dotColor = StatusGreen)
                        Text(outFile.name, style = MaterialTheme.typography.titleSmall)
                        lastStatusSummary?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EasyPrintPrimaryButton(
                                text = "Direct Print",
                                icon = Icons.Rounded.Print,
                                onClick = { onPrintFile(outFile) },
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { viewModel.shareFile(outFile) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Share")
                            }
                        }
                    }
                }
            }
        }

        when (activeTab) {
            // TAB 0: View, Rotate, Delete, Rearrange, Extract, Rename, Save
            0 -> {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("PDF Viewer & Page Organizer", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Open any PDF offline to preview pages, rotate 90°, delete, reorder, extract specific pages, rename, share, or direct print.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            EasyPrintPrimaryButton(
                                text = if (activePdf == null) "Open PDF Document" else "Open Another PDF",
                                icon = Icons.Rounded.PictureAsPdf,
                                onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (activePdf != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${activePdf?.name} • Total pages: ${editablePages.size} (orig $activePdfTotalPages)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        enabled = editablePages.isNotEmpty(),
                                        onClick = { previewListIndex = 0 },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("pdf_preview_button")
                                    ) {
                                        Icon(Icons.Rounded.Preview, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Preview")
                                    }
                                    EasyPrintPrimaryButton(
                                        text = "Print PDF",
                                        icon = Icons.Rounded.Print,
                                        enabled = activePdf != null && !isBusy,
                                        onClick = { activePdf?.let(onPrintFile) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("pdf_direct_print_button")
                                    )
                                }
                                OutlinedTextField(
                                    value = renameOutputName,
                                    onValueChange = { renameOutputName = it },
                                    label = { Text("Output PDF Name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    EasyPrintPrimaryButton(
                                        text = "Save Edited",
                                        icon = Icons.Rounded.Save,
                                        enabled = editablePages.isNotEmpty() && !isBusy,
                                        onClick = {
                                            val src = activePdf ?: return@EasyPrintPrimaryButton
                                            scope.launch {
                                                isBusy = true
                                                val ops = editablePages.map {
                                                    PdfProcessingEngine.PageOperation(it.sourceIndex, it.rotation)
                                                }
                                                val out = File(
                                                    File(viewModel.repository.workspaceRoot, "PDFs"),
                                                    "${renameOutputName.ifBlank { "Edited" }}_${System.currentTimeMillis() % 10000}.pdf"
                                                )
                                                PdfProcessingEngine.transformPdfPages(src, ops, out).fold(
                                                    onSuccess = {
                                                        lastOutputFile = it
                                                        lastStatusSummary = "${ops.size} page(s) • ${viewModel.formatBytes(it.length())}"
                                                        viewModel.refreshFiles()
                                                        viewModel.showMessage("Saved ${it.name}")
                                                    },
                                                    onFailure = { viewModel.showMessage("Save failed: ${it.message}") }
                                                )
                                                isBusy = false
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        enabled = editablePages.any { it.selectedForExtract } && !isBusy,
                                        onClick = {
                                            val src = activePdf ?: return@OutlinedButton
                                            scope.launch {
                                                isBusy = true
                                                val ops = editablePages.filter { it.selectedForExtract }.map {
                                                    PdfProcessingEngine.PageOperation(it.sourceIndex, it.rotation)
                                                }
                                                val out = File(
                                                    File(viewModel.repository.workspaceRoot, "PDFs"),
                                                    "${renameOutputName.ifBlank { "Extracted" }}_extract.pdf"
                                                )
                                                PdfProcessingEngine.transformPdfPages(src, ops, out).fold(
                                                    onSuccess = {
                                                        lastOutputFile = it
                                                        lastStatusSummary = "Extracted ${ops.size} selected page(s)"
                                                        viewModel.refreshFiles()
                                                        viewModel.showMessage("Extracted ${ops.size} pages")
                                                    },
                                                    onFailure = { viewModel.showMessage("Extract failed: ${it.message}") }
                                                )
                                                isBusy = false
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Extract Checked")
                                    }
                                }
                            }
                        }
                    }
                }

                itemsIndexed(editablePages, key = { idx, item -> "${item.sourceIndex}_$idx" }) { idx, pageItem ->
                    EasyPrintCard(contentPadding = PaddingValues(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = pageItem.selectedForExtract,
                                onCheckedChange = { checked ->
                                    editablePages[idx] = pageItem.copy(selectedForExtract = checked)
                                }
                            )
                            pageItem.thumbnail?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Preview Page ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 52.dp, height = 70.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { previewListIndex = idx }
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { previewListIndex = idx }
                            ) {
                                Text("Page ${idx + 1}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Orig #${pageItem.sourceIndex + 1} • Rot ${pageItem.rotation}° • Tap to preview",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                editablePages[idx] = pageItem.copy(rotation = (pageItem.rotation + 90) % 360)
                            }) {
                                Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate 90 degrees")
                            }
                            IconButton(
                                enabled = idx > 0,
                                onClick = {
                                    val moved = editablePages.removeAt(idx)
                                    editablePages.add(idx - 1, moved)
                                }
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move page up")
                            }
                            IconButton(
                                enabled = idx < editablePages.lastIndex,
                                onClick = {
                                    val moved = editablePages.removeAt(idx)
                                    editablePages.add(idx + 1, moved)
                                }
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move page down")
                            }
                            IconButton(onClick = {
                                if (editablePages.size > 1) editablePages.removeAt(idx)
                                else viewModel.showMessage("PDF must contain at least 1 page")
                            }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete page")
                            }
                        }
                    }
                }
            }

            // TAB 1: Merge PDFs
            1 -> {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Merge Multiple PDFs", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = mergeOutputName,
                                onValueChange = { mergeOutputName = it },
                                label = { Text("Merged Output Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { multiPdfPicker.launch(arrayOf("application/pdf")) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add PDFs (${mergeList.size})")
                                }
                                EasyPrintPrimaryButton(
                                    text = "Merge Now",
                                    icon = Icons.Rounded.MergeType,
                                    enabled = mergeList.size >= 2 && !isBusy,
                                    onClick = {
                                        scope.launch {
                                            isBusy = true
                                            val out = File(
                                                File(viewModel.repository.workspaceRoot, "PDFs"),
                                                "${mergeOutputName.ifBlank { "Merged" }}_${System.currentTimeMillis() % 10000}.pdf"
                                            )
                                            PdfProcessingEngine.mergePdfs(mergeList.toList(), out).fold(
                                                onSuccess = {
                                                    lastOutputFile = it
                                                    lastStatusSummary = "Merged ${mergeList.size} PDFs • ${viewModel.formatBytes(it.length())}"
                                                    viewModel.refreshFiles()
                                                    viewModel.showMessage("Merged PDF saved!")
                                                },
                                                onFailure = { viewModel.showMessage("Merge error: ${it.message}") }
                                            )
                                            isBusy = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                itemsIndexed(mergeList) { idx, f ->
                    EasyPrintCard(contentPadding = PaddingValues(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(f.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { mergeList.removeAt(idx) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove PDF")
                            }
                        }
                    }
                }
            }

            // TAB 2: Split PDF
            2 -> {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Split PDF by Page Ranges", style = MaterialTheme.typography.titleMedium)
                            OutlinedButton(
                                onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(splitPdf?.let { "${it.name} ($splitPageCount pages)" } ?: "Select PDF to Split")
                            }
                            OutlinedTextField(
                                value = splitRangesText,
                                onValueChange = { splitRangesText = it },
                                label = { Text("Ranges separated by ; (e.g. 1-2; 3-5)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            EasyPrintPrimaryButton(
                                text = "Split PDF Offline",
                                icon = Icons.Rounded.ContentCut,
                                enabled = splitPdf != null && !isBusy,
                                onClick = {
                                    val src = splitPdf ?: return@EasyPrintPrimaryButton
                                    scope.launch {
                                        isBusy = true
                                        val groups = splitRangesText.split(";").mapNotNull { part ->
                                            val pages = PrintDocumentFormatter.parsePageRange(part.trim(), splitPageCount)
                                            pages.takeIf { it.isNotEmpty() }
                                        }
                                        val outDir = File(viewModel.repository.workspaceRoot, "PDFs")
                                        PdfProcessingEngine.splitPdf(src, groups, outDir, src.nameWithoutExtension).fold(
                                            onSuccess = { files ->
                                                lastOutputFile = files.firstOrNull()
                                                lastStatusSummary = "Created ${files.size} split PDF files in EasyPrint/PDFs"
                                                viewModel.refreshFiles()
                                                viewModel.showMessage("Split into ${files.size} PDF files")
                                            },
                                            onFailure = { viewModel.showMessage("Split failed: ${it.message}") }
                                        )
                                        isBusy = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // TAB 3: Compress PDF
            3 -> {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Compress PDF Offline", style = MaterialTheme.typography.titleMedium)
                            OutlinedButton(
                                onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(compressPdf?.let { "${it.name} (${viewModel.formatBytes(it.length())})" } ?: "Select PDF to Compress")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1 to "Light", 2 to "Balanced", 3 to "Maximum").forEach { (lvl, lbl) ->
                                    FilterChip(
                                        selected = compressLevel == lvl,
                                        onClick = { compressLevel = lvl },
                                        label = { Text(lbl) }
                                    )
                                }
                            }
                            EasyPrintPrimaryButton(
                                text = "Compress Now",
                                icon = Icons.Rounded.Compress,
                                enabled = compressPdf != null && !isBusy,
                                onClick = {
                                    val src = compressPdf ?: return@EasyPrintPrimaryButton
                                    scope.launch {
                                        isBusy = true
                                        val out = File(
                                            File(viewModel.repository.workspaceRoot, "PDFs"),
                                            "${src.nameWithoutExtension}_compressed.pdf"
                                        )
                                        PdfProcessingEngine.compressPdf(src, out, compressLevel).fold(
                                            onSuccess = { res ->
                                                lastOutputFile = res.outputFile
                                                lastStatusSummary = "${viewModel.formatBytes(res.originalBytes)} → ${viewModel.formatBytes(res.compressedBytes)}"
                                                viewModel.refreshFiles()
                                                viewModel.showMessage("Compressed PDF saved!")
                                            },
                                            onFailure = { viewModel.showMessage("Compression failed: ${it.message}") }
                                        )
                                        isBusy = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // TAB 4: PDF to Image (JPG / PNG + Gallery + Share)
            4 -> {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Convert PDF to JPG / PNG", style = MaterialTheme.typography.titleMedium)
                            OutlinedButton(
                                onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(p2iPdf?.let { "${it.name} ($p2iPageCount pages)" } ?: "Select PDF")
                            }
                            OutlinedTextField(
                                value = p2iRange,
                                onValueChange = { p2iRange = it },
                                label = { Text("Pages (e.g. 1-3, 5 or blank = all)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = !p2iIsPng, onClick = { p2iIsPng = false }, label = { Text("JPG") })
                                FilterChip(selected = p2iIsPng, onClick = { p2iIsPng = true }, label = { Text("PNG (Lossless)") })
                            }
                            Text("Image Quality: ${p2iQuality.toInt()}%", style = MaterialTheme.typography.labelMedium)
                            Slider(value = p2iQuality, onValueChange = { p2iQuality = it }, valueRange = 40f..100f)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Also Save to Device Gallery", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = p2iSaveGallery, onCheckedChange = { p2iSaveGallery = it })
                            }
                            EasyPrintPrimaryButton(
                                text = "Convert Pages to Images",
                                icon = Icons.Rounded.Image,
                                enabled = p2iPdf != null && !isBusy,
                                onClick = {
                                    val src = p2iPdf ?: return@EasyPrintPrimaryButton
                                    scope.launch {
                                        isBusy = true
                                        val pages = PrintDocumentFormatter.parsePageRange(p2iRange, p2iPageCount)
                                        val outDir = File(viewModel.repository.workspaceRoot, "Images")
                                        PdfProcessingEngine.pdfToImages(
                                            context = context,
                                            inputFile = src,
                                            pageIndices = pages,
                                            isPng = p2iIsPng,
                                            quality = p2iQuality.toInt(),
                                            saveToGallery = p2iSaveGallery,
                                            outputDir = outDir
                                        ).fold(
                                            onSuccess = { files ->
                                                p2iOutputs = files
                                                viewModel.refreshFiles()
                                                viewModel.showMessage("Exported ${files.size} image(s)!")
                                            },
                                            onFailure = { viewModel.showMessage("Export failed: ${it.message}") }
                                        )
                                        isBusy = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                itemsIndexed(p2iOutputs) { _, imgFile ->
                    EasyPrintCard(contentPadding = PaddingValues(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(imgFile.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { viewModel.shareFile(imgFile) }) {
                                Icon(Icons.Rounded.Share, contentDescription = "Share image")
                            }
                            IconButton(onClick = { onPrintFile(imgFile) }) {
                                Icon(Icons.Rounded.Print, contentDescription = "Print image")
                            }
                        }
                    }
                }
            }

            // TAB 5: Image to PDF
            5 -> {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Create PDF from Images", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = i2pOutputName,
                                onValueChange = { i2pOutputName = it },
                                label = { Text("Output PDF File Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("Page Size", style = MaterialTheme.typography.labelMedium)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PaperSize.entries.forEach { size ->
                                    FilterChip(
                                        selected = i2pPaperSize == size,
                                        onClick = { i2pPaperSize = size },
                                        label = { Text(size.name.replace("_", " ")) }
                                    )
                                }
                            }
                            Text("Page Margins", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0 to "None", 12 to "Narrow", 24 to "Normal", 42 to "Wide").forEach { (pt, lbl) ->
                                    FilterChip(
                                        selected = i2pMarginPt == pt,
                                        onClick = { i2pMarginPt = pt },
                                        label = { Text(lbl) }
                                    )
                                }
                            }
                            Text("Image Quality: ${i2pQuality.toInt()}%", style = MaterialTheme.typography.labelMedium)
                            Slider(value = i2pQuality, onValueChange = { i2pQuality = it }, valueRange = 40f..100f)

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        multiImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Photos (${imageItems.size})")
                                }
                                EasyPrintPrimaryButton(
                                    text = "Create PDF",
                                    icon = Icons.Rounded.PictureAsPdf,
                                    enabled = imageItems.isNotEmpty() && !isBusy,
                                    onClick = {
                                        scope.launch {
                                            isBusy = true
                                            val out = File(
                                                File(viewModel.repository.workspaceRoot, "PDFs"),
                                                "${i2pOutputName.ifBlank { "Images" }}_${System.currentTimeMillis() % 10000}.pdf"
                                            )
                                            val items = imageItems.map {
                                                PdfProcessingEngine.ImageToPdfItem(
                                                    file = it.file,
                                                    rotationDegrees = it.rotation,
                                                    cropLeft = it.cropInset,
                                                    cropTop = it.cropInset,
                                                    cropRight = 1f - it.cropInset,
                                                    cropBottom = 1f - it.cropInset
                                                )
                                            }
                                            PdfProcessingEngine.imagesToPdf(
                                                items = items,
                                                paperSize = i2pPaperSize,
                                                marginPoints = i2pMarginPt,
                                                jpegQuality = i2pQuality.toInt(),
                                                outputFile = out
                                            ).fold(
                                                onSuccess = {
                                                    lastOutputFile = it
                                                    lastStatusSummary = "${items.size} image(s) → ${i2pPaperSize.name} PDF (${viewModel.formatBytes(it.length())})"
                                                    viewModel.refreshFiles()
                                                    viewModel.showMessage("Created ${it.name}")
                                                },
                                                onFailure = { viewModel.showMessage("PDF creation failed: ${it.message}") }
                                            )
                                            isBusy = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                itemsIndexed(imageItems) { idx, item ->
                    EasyPrintCard(contentPadding = PaddingValues(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            item.preview?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = item.file.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Image ${idx + 1}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Rot ${item.rotation}° • Crop ${(item.cropInset * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                imageItems[idx] = item.copy(rotation = (item.rotation + 90) % 360)
                            }) {
                                Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate image")
                            }
                            IconButton(
                                enabled = idx > 0,
                                onClick = {
                                    val moved = imageItems.removeAt(idx)
                                    imageItems.add(idx - 1, moved)
                                }
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                            }
                            IconButton(onClick = { imageItems.removeAt(idx) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove image")
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    // Full-size Interactive PDF Preview Dialog with Direct Print
    val openIdx = previewListIndex
    val srcPdf = activePdf
    if (openIdx != null && srcPdf != null && openIdx in editablePages.indices) {
        PdfFullPreviewDialog(
            pdfFile = srcPdf,
            pages = editablePages,
            currentIdx = openIdx,
            onChangeIndex = { previewListIndex = it },
            onRotateCurrent = {
                val item = editablePages[openIdx]
                editablePages[openIdx] = item.copy(rotation = (item.rotation + 90) % 360)
            },
            onDismiss = { previewListIndex = null },
            onPrintDirectly = {
                previewListIndex = null
                onPrintFile(srcPdf)
            }
        )
    }
}

@Composable
private fun PdfFullPreviewDialog(
    pdfFile: File,
    pages: List<EditablePdfPage>,
    currentIdx: Int,
    onChangeIndex: (Int) -> Unit,
    onRotateCurrent: () -> Unit,
    onDismiss: () -> Unit,
    onPrintDirectly: () -> Unit
) {
    val currentPage = pages[currentIdx]
    var fullBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var zoom by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(pdfFile, currentPage.sourceIndex) {
        loading = true
        val old = fullBitmap
        val rendered = PdfProcessingEngine.renderPageBitmap(pdfFile, currentPage.sourceIndex, 1080)
        fullBitmap = rendered
        if (old != null && old != rendered && !old.isRecycled) old.recycle()
        loading = false
    }

    DisposableEffect(Unit) {
        onDispose { fullBitmap?.takeIf { !it.isRecycled }?.recycle() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("PDF Preview", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Page ${currentIdx + 1} of ${pages.size} • Rotation ${currentPage.rotation}°",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 260.dp, max = 380.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (loading) {
                        CircularProgressIndicator()
                    } else {
                        fullBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Full page ${currentIdx + 1}",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        rotationZ = currentPage.rotation.toFloat()
                                    }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        enabled = currentIdx > 0,
                        onClick = { onChangeIndex(currentIdx - 1) }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = "Previous page")
                    }
                    IconButton(onClick = onRotateCurrent) {
                        Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate page")
                    }
                    IconButton(
                        enabled = currentIdx < pages.lastIndex,
                        onClick = { onChangeIndex(currentIdx + 1) }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = "Next page")
                    }
                }
                Text("Zoom: ${String.format("%.1f", zoom)}x", style = MaterialTheme.typography.labelSmall)
                Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..2.5f)
            }
        },
        confirmButton = {
            EasyPrintPrimaryButton(
                text = "Print Directly",
                icon = Icons.Rounded.Print,
                onClick = onPrintDirectly,
                modifier = Modifier.testTag("print_from_pdf_preview_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
