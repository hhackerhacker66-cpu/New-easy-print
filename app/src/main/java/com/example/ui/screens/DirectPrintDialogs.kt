package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrinterStatus
import com.example.engine.PhotoEditorEngine
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import kotlin.math.hypot

private enum class CropDragHandle {
    NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE
}

val DirectPrintBlueAccent = Color(0xFF2563EB)

/**
 * Interactive 4-corner manual cropper used both in the Photo Edit stage and from the A4 Preview CROP button.
 */
@Composable
fun InteractiveCropSurface(
    bitmap: Bitmap,
    crop: PhotoEditorEngine.NormalizedCropRect,
    onCropChange: (PhotoEditorEngine.NormalizedCropRect) -> Unit,
    modifier: Modifier = Modifier
) {
    var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
    var activeHandle by remember { mutableStateOf(CropDragHandle.NONE) }
    val latestCrop by remember(crop) { mutableStateOf(crop) }

    val imgAspect = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 1.85f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(imgAspect)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onSizeChanged { boxSize = it }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val w = boxSize.width.coerceAtLeast(1).toFloat()
                        val h = boxSize.height.coerceAtLeast(1).toFloat()
                        val nx = offset.x / w
                        val ny = offset.y / h
                        val c = latestCrop
                        val hit = 0.14f
                        activeHandle = when {
                            hypot(nx - c.left, ny - c.top) < hit -> CropDragHandle.TOP_LEFT
                            hypot(nx - c.right, ny - c.top) < hit -> CropDragHandle.TOP_RIGHT
                            hypot(nx - c.left, ny - c.bottom) < hit -> CropDragHandle.BOTTOM_LEFT
                            hypot(nx - c.right, ny - c.bottom) < hit -> CropDragHandle.BOTTOM_RIGHT
                            nx in c.left..c.right && ny in c.top..c.bottom -> CropDragHandle.MOVE
                            else -> CropDragHandle.NONE
                        }
                    },
                    onDragEnd = { activeHandle = CropDragHandle.NONE },
                    onDragCancel = { activeHandle = CropDragHandle.NONE },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val w = boxSize.width.coerceAtLeast(1).toFloat()
                        val h = boxSize.height.coerceAtLeast(1).toFloat()
                        val dx = dragAmount.x / w
                        val dy = dragAmount.y / h
                        val c = latestCrop
                        val updated = when (activeHandle) {
                            CropDragHandle.TOP_LEFT -> c.copy(left = c.left + dx, top = c.top + dy).clamped()
                            CropDragHandle.TOP_RIGHT -> c.copy(right = c.right + dx, top = c.top + dy).clamped()
                            CropDragHandle.BOTTOM_LEFT -> c.copy(left = c.left + dx, bottom = c.bottom + dy).clamped()
                            CropDragHandle.BOTTOM_RIGHT -> c.copy(right = c.right + dx, bottom = c.bottom + dy).clamped()
                            CropDragHandle.MOVE -> {
                                val cw = c.right - c.left
                                val ch = c.bottom - c.top
                                val nl = (c.left + dx).coerceIn(0f, 1f - cw)
                                val nt = (c.top + dy).coerceIn(0f, 1f - ch)
                                PhotoEditorEngine.NormalizedCropRect(nl, nt, nl + cw, nt + ch)
                            }
                            CropDragHandle.NONE -> c
                        }
                        onCropChange(updated)
                    }
                )
            }
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Photo to crop",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val l = crop.left * size.width
            val t = crop.top * size.height
            val r = crop.right * size.width
            val b = crop.bottom * size.height

            val mask = Color.Black.copy(alpha = 0.52f)
            drawRect(mask, Offset(0f, 0f), Size(size.width, t))
            drawRect(mask, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(mask, Offset(0f, t), Size(l, b - t))
            drawRect(mask, Offset(r, t), Size(size.width - r, b - t))

            // Crisp blue selection frame
            drawRect(
                color = DirectPrintBlueAccent,
                topLeft = Offset(l, t),
                size = Size(r - l, b - t),
                style = Stroke(width = 4f)
            )
            // Subtle rule-of-thirds grid
            val tw = (r - l) / 3f
            val th = (b - t) / 3f
            for (i in 1..2) {
                drawLine(Color.White.copy(alpha = 0.55f), Offset(l + tw * i, t), Offset(l + tw * i, b), 1.4f)
                drawLine(Color.White.copy(alpha = 0.55f), Offset(l, t + th * i), Offset(r, t + th * i), 1.4f)
            }
            // Four blue resize handles
            listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { pt ->
                drawCircle(DirectPrintBlueAccent, radius = 18f, center = pt)
                drawCircle(Color.White, radius = 10f, center = pt)
            }
        }
    }
}

@Composable
fun DirectPrintCropDialog(
    sourceBitmap: Bitmap,
    initialCrop: PhotoEditorEngine.NormalizedCropRect,
    onDismiss: () -> Unit,
    onApplyCrop: (PhotoEditorEngine.NormalizedCropRect) -> Unit
) {
    var workingCrop by remember(initialCrop) { mutableStateOf(initialCrop) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Crop Photo", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Drag the blue corners or move the frame to crop your photo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                InteractiveCropSurface(
                    bitmap = sourceBitmap,
                    crop = workingCrop,
                    onCropChange = { workingCrop = it },
                    modifier = Modifier.heightIn(max = 320.dp)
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
                        "ID Card" to (85.6f / 54f)
                    ).forEach { (label, ratio) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                workingCrop = if (ratio == null) {
                                    PhotoEditorEngine.NormalizedCropRect()
                                } else {
                                    PhotoEditorEngine.aspectRatioCrop(sourceBitmap.width, sourceBitmap.height, ratio)
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            EasyPrintPrimaryButton(
                text = "Apply Crop",
                icon = Icons.Rounded.Crop,
                onClick = { onApplyCrop(workingCrop.clamped()) }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun DirectPrintPrinterDialog(
    printers: List<DiscoveredPrinter>,
    selectedPrinter: DiscoveredPrinter?,
    onSelectAndConnect: (DiscoveredPrinter) -> Unit,
    onDisconnect: (DiscoveredPrinter) -> Unit,
    onRefresh: () -> Unit,
    onOpenFullPrinterManager: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Select Printer (Wi-Fi / USB)", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh printers")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (printers.isEmpty()) {
                    StatusPillBadge(
                        text = "No Wi-Fi or USB OTG printers detected yet",
                        dotColor = StatusAmber
                    )
                    Text(
                        "Connect a USB OTG printer cable or connect to the same Wi-Fi network, then tap Refresh or Add by IP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(printers, key = { it.id }) { printer ->
                            val isChosen = selectedPrinter?.id == printer.id
                            val isConnected = printer.status == PrinterStatus.CONNECTED || printer.status == PrinterStatus.AVAILABLE
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isChosen) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(
                                    if (isChosen) 1.5.dp else 1.dp,
                                    if (isChosen) DirectPrintBlueAccent else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onSelectAndConnect(printer)
                                        onDismiss()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = when (printer.connectionType) {
                                            ConnectionType.USB_OTG -> Icons.Rounded.Usb
                                            ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> Icons.Rounded.Print
                                            else -> Icons.Rounded.Wifi
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = printer.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${printer.connectionType.label} • ${printer.ipAddress.ifBlank { printer.bluetoothAddress.ifBlank { printer.protocol.label } }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isConnected) {
                                        IconButton(onClick = { onDisconnect(printer) }) {
                                            Icon(
                                                Icons.Rounded.LinkOff,
                                                contentDescription = "Disconnect printer",
                                                tint = StatusRed,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (isChosen) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = "Selected printer",
                                            tint = StatusGreen,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenFullPrinterManager()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Router, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Find Printers / Add Manual IP")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
