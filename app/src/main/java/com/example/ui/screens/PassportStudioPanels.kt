package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FormatShapes
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.passport.PassportBackgroundMode
import com.example.passport.PassportPaperPreset
import com.example.passport.PassportPhotoPreset
import com.example.passport.PassportProjectStorage
import com.example.passport.PassportStudioState
import com.example.passport.PassportTool
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Persistent top toolbar displaying all 18 Passport Photo Studio actions cleanly in a scrollable strip.
 */
@Composable
fun PassportTopToolbar(
    activeTool: PassportTool?,
    isLivePreviewMode: Boolean,
    hasPhoto: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onToolSelected: (PassportTool) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("passport_top_toolbar")
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val items: List<Triple<PassportTool, ImageVector, Boolean>> = listOf(
                    Triple(PassportTool.ADD_PHOTO, Icons.Rounded.AddAPhoto, true),
                    Triple(PassportTool.PAPER_SIZE, Icons.Rounded.Description, true),
                    Triple(PassportTool.PHOTO_SIZE, Icons.Rounded.PhotoSizeSelectLarge, true),
                    Triple(PassportTool.QUANTITY, Icons.Rounded.FormatShapes, true),
                    Triple(PassportTool.CROP, Icons.Rounded.Crop, hasPhoto),
                    Triple(PassportTool.EDIT, Icons.Rounded.Tune, hasPhoto),
                    Triple(PassportTool.ROTATE, Icons.AutoMirrored.Rounded.RotateRight, hasPhoto),
                    Triple(PassportTool.RESIZE, Icons.Rounded.AspectRatio, true),
                    Triple(PassportTool.BACKGROUND, Icons.Rounded.Wallpaper, hasPhoto),
                    Triple(PassportTool.AUTO_ARRANGE, Icons.Rounded.GridView, true),
                    Triple(PassportTool.MANUAL_ARRANGE, Icons.Rounded.OpenWith, hasPhoto),
                    Triple(PassportTool.SPACING, Icons.Rounded.SpaceBar, true),
                    Triple(PassportTool.DUPLICATE, Icons.Rounded.ContentCopy, hasPhoto),
                    Triple(PassportTool.DELETE, Icons.Rounded.DeleteOutline, hasPhoto),
                    Triple(PassportTool.PASSWORD_PIN, Icons.Rounded.Lock, true),
                    Triple(PassportTool.UNDO, Icons.AutoMirrored.Rounded.Undo, canUndo),
                    Triple(PassportTool.REDO, Icons.AutoMirrored.Rounded.Redo, canRedo),
                    Triple(PassportTool.LIVE_PREVIEW, Icons.Rounded.Visibility, true),
                    Triple(PassportTool.SAVE_PDF, Icons.Rounded.PictureAsPdf, hasPhoto),
                    Triple(PassportTool.DIRECT_PRINT, Icons.Rounded.Print, hasPhoto)
                )

                items.forEach { (tool, icon, enabled) ->
                    val isSelected = when (tool) {
                        PassportTool.LIVE_PREVIEW -> isLivePreviewMode
                        else -> activeTool == tool
                    }
                    val isPrimaryAction = tool == PassportTool.DIRECT_PRINT || tool == PassportTool.ADD_PHOTO
                    ToolbarPillButton(
                        label = tool.label,
                        icon = icon,
                        selected = isSelected,
                        highlighted = isPrimaryAction && !isSelected,
                        enabled = enabled,
                        testTagName = "passport_tool_${tool.name.lowercase()}",
                        onClick = { onToolSelected(tool) }
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ToolbarPillButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    highlighted: Boolean,
    enabled: Boolean,
    testTagName: String,
    onClick: () -> Unit
) {
    val container = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        selected -> MaterialTheme.colorScheme.primary
        highlighted -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    }
    val content = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
        selected -> MaterialTheme.colorScheme.onPrimary
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTagName)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = content,
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = content,
                fontWeight = if (selected || highlighted) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/**
 * Contextual inline panel shown directly below the top toolbar for the active editing tool.
 */
@Composable
fun PassportActiveToolPanel(
    tool: PassportTool,
    state: PassportStudioState,
    onSelectPaperPreset: (PassportPaperPreset) -> Unit,
    onUpdateCustomPaper: (Float, Float) -> Unit,
    onToggleLandscapePaper: (Boolean) -> Unit,
    onSelectPhotoPreset: (PassportPhotoPreset) -> Unit,
    onUpdateQuantity: (Int) -> Unit,
    onUpdateCrop: (left: Float, top: Float, right: Float, bottom: Float, showGuide: Boolean) -> Unit,
    onResetCrop: () -> Unit,
    onUpdateEdit: (brightness: Float, contrast: Float, saturation: Float, autoEnhance: Boolean, grayscale: Boolean) -> Unit,
    onRotate90: (Int) -> Unit,
    onFineTilt: (Float) -> Unit,
    onResize: (widthMm: Float, heightMm: Float, changedWidth: Boolean) -> Unit,
    onToggleAspectLock: (Boolean) -> Unit,
    onUpdateBackground: (PassportBackgroundMode, Float, Float) -> Unit,
    onManualNudge: (dxMm: Float, dyMm: Float, moveAll: Boolean) -> Unit,
    onAutoArrange: () -> Unit,
    onUpdateSpacing: (marginH: Float, marginV: Float, gapH: Float, gapV: Float, border: Boolean, cropMarks: Boolean) -> Unit,
    onClosePanel: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("passport_active_panel_${tool.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tool.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(
                    onClick = onClosePanel,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("Hide")
                }
            }

            when (tool) {
                PassportTool.PAPER_SIZE -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PassportPaperPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = state.paperPreset == preset,
                                onClick = { onSelectPaperPreset(preset) },
                                label = { Text(preset.name) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Sheet: ${state.activePaperWidthMm.roundToInt()} × ${state.activePaperHeightMm.roundToInt()} mm",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Landscape", style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.width(6.dp))
                            Switch(
                                checked = state.landscapePaper,
                                onCheckedChange = onToggleLandscapePaper
                            )
                        }
                    }
                    if (state.paperPreset == PassportPaperPreset.CUSTOM) {
                        var wText by remember(state.customPaperWidthMm) { mutableStateOf(state.customPaperWidthMm.roundToInt().toString()) }
                        var hText by remember(state.customPaperHeightMm) { mutableStateOf(state.customPaperHeightMm.roundToInt().toString()) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = wText,
                                onValueChange = {
                                    wText = it.filter { c -> c.isDigit() || c == '.' }
                                    wText.toFloatOrNull()?.let { w -> onUpdateCustomPaper(w, state.customPaperHeightMm) }
                                },
                                label = { Text("Width (mm)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = hText,
                                onValueChange = {
                                    hText = it.filter { c -> c.isDigit() || c == '.' }
                                    hText.toFloatOrNull()?.let { h -> onUpdateCustomPaper(state.customPaperWidthMm, h) }
                                },
                                label = { Text("Height (mm)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                PassportTool.PHOTO_SIZE -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PassportPhotoPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = state.photoPreset == preset,
                                onClick = { onSelectPhotoPreset(preset) },
                                label = { Text(preset.shortLabel) }
                            )
                        }
                    }
                    Text(
                        text = "${state.photoPreset.label} • Active: ${state.photoWidthMm} × ${state.photoHeightMm} mm",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.photoPreset == PassportPhotoPreset.CUSTOM) {
                        var pw by remember(state.photoWidthMm) { mutableStateOf(state.photoWidthMm.toString()) }
                        var ph by remember(state.photoHeightMm) { mutableStateOf(state.photoHeightMm.toString()) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = pw,
                                onValueChange = {
                                    pw = it.filter { c -> c.isDigit() || c == '.' }
                                    pw.toFloatOrNull()?.let { v -> onResize(v, state.photoHeightMm, true) }
                                },
                                label = { Text("Photo W (mm)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = ph,
                                onValueChange = {
                                    ph = it.filter { c -> c.isDigit() || c == '.' }
                                    ph.toFloatOrNull()?.let { v -> onResize(state.photoWidthMm, v, false) }
                                },
                                label = { Text("Photo H (mm)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                PassportTool.QUANTITY -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Copies (Minimum 5): ${state.quantity}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onUpdateQuantity(state.quantity - 1) },
                                enabled = state.quantity > PassportStudioState.MIN_PASSPORT_QUANTITY,
                                modifier = Modifier.testTag("passport_qty_minus")
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease quantity")
                            }
                            Text(
                                text = "${state.quantity}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            IconButton(
                                onClick = { onUpdateQuantity(state.quantity + 1) },
                                enabled = state.quantity < PassportStudioState.MAX_PASSPORT_QUANTITY,
                                modifier = Modifier.testTag("passport_qty_plus")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Increase quantity")
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(5, 6, 8, 10, 12, 16, 20, 24, 30).forEach { count ->
                            FilterChip(
                                selected = state.quantity == count,
                                onClick = { onUpdateQuantity(count) },
                                label = { Text("$count Copies") }
                            )
                        }
                    }
                }

                PassportTool.CROP -> {
                    val crop = state.crop
                    val widthFrac = (crop.right - crop.left).coerceIn(0.25f, 1f)
                    val zoomPercent = ((1f / widthFrac) * 100f).roundToInt()
                    val centerX = (crop.left + crop.right) / 2f
                    val centerY = (crop.top + crop.bottom) / 2f

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Face Zoom: $zoomPercent%", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Face Guide", style = MaterialTheme.typography.bodySmall)
                            Checkbox(
                                checked = crop.showFaceGuide,
                                onCheckedChange = { checked ->
                                    onUpdateCrop(crop.left, crop.top, crop.right, crop.bottom, checked)
                                }
                            )
                            TextButton(onClick = onResetCrop) { Text("Reset") }
                        }
                    }
                    LabeledSlider(
                        label = "Zoom / Frame",
                        value = (1f - widthFrac).coerceIn(0f, 0.72f),
                        range = 0f..0.72f,
                        valueLabel = "$zoomPercent%"
                    ) { zoomIn ->
                        val newW = (1f - zoomIn).coerceIn(0.28f, 1f)
                        val newH = newW.coerceIn(0.28f, 1f)
                        val l = (centerX - newW / 2f).coerceIn(0f, 1f - newW)
                        val t = (centerY - newH / 2f).coerceIn(0f, 1f - newH)
                        onUpdateCrop(l, t, l + newW, t + newH, crop.showFaceGuide)
                    }
                    LabeledSlider(
                        label = "Horizontal Position",
                        value = centerX,
                        range = (widthFrac / 2f)..(1f - widthFrac / 2f).coerceAtLeast(widthFrac / 2f + 0.001f),
                        valueLabel = "${(centerX * 100).roundToInt()}%"
                    ) { cx ->
                        val l = (cx - widthFrac / 2f).coerceIn(0f, 1f - widthFrac)
                        onUpdateCrop(l, crop.top, l + widthFrac, crop.bottom, crop.showFaceGuide)
                    }
                    val heightFrac = (crop.bottom - crop.top).coerceIn(0.25f, 1f)
                    LabeledSlider(
                        label = "Vertical Position (Head)",
                        value = centerY,
                        range = (heightFrac / 2f)..(1f - heightFrac / 2f).coerceAtLeast(heightFrac / 2f + 0.001f),
                        valueLabel = "${(centerY * 100).roundToInt()}%"
                    ) { cy ->
                        val t = (cy - heightFrac / 2f).coerceIn(0f, 1f - heightFrac)
                        onUpdateCrop(crop.left, t, crop.right, t + heightFrac, crop.showFaceGuide)
                    }
                }

                PassportTool.EDIT -> {
                    val edit = state.edit
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = edit.autoEnhance,
                            onClick = {
                                onUpdateEdit(edit.brightness, edit.contrast, edit.saturation, !edit.autoEnhance, edit.grayscale)
                            },
                            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Auto Enhance") }
                        )
                        FilterChip(
                            selected = edit.grayscale,
                            onClick = {
                                onUpdateEdit(edit.brightness, edit.contrast, edit.saturation, edit.autoEnhance, !edit.grayscale)
                            },
                            label = { Text("Black & White") }
                        )
                        TextButton(onClick = { onUpdateEdit(0f, 1f, 1f, false, false) }) {
                            Text("Reset Edit")
                        }
                    }
                    LabeledSlider(
                        label = "Brightness",
                        value = edit.brightness,
                        range = -80f..80f,
                        valueLabel = "${edit.brightness.roundToInt()}"
                    ) { b ->
                        onUpdateEdit(b, edit.contrast, edit.saturation, edit.autoEnhance, edit.grayscale)
                    }
                    LabeledSlider(
                        label = "Contrast",
                        value = edit.contrast,
                        range = 0.5f..1.8f,
                        valueLabel = "${(edit.contrast * 100).roundToInt()}%"
                    ) { c ->
                        onUpdateEdit(edit.brightness, c, edit.saturation, edit.autoEnhance, edit.grayscale)
                    }
                    LabeledSlider(
                        label = "Color Vibrance",
                        value = edit.saturation,
                        range = 0f..1.8f,
                        valueLabel = "${(edit.saturation * 100).roundToInt()}%"
                    ) { s ->
                        onUpdateEdit(edit.brightness, edit.contrast, s, edit.autoEnhance, edit.grayscale)
                    }
                }

                PassportTool.ROTATE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onRotate90(-90) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.RotateLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Rotate -90°")
                        }
                        OutlinedButton(
                            onClick = { onRotate90(90) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Rotate +90°")
                        }
                    }
                    LabeledSlider(
                        label = "Straighten Tilt (${state.rotationDegrees}° + ${"%.1f".format(state.fineTiltDegrees)}°)",
                        value = state.fineTiltDegrees,
                        range = -15f..15f,
                        valueLabel = "${"%.1f".format(state.fineTiltDegrees)}°"
                    ) { angle ->
                        onFineTilt(angle)
                    }
                }

                PassportTool.RESIZE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Photo Size: ${state.photoWidthMm} × ${state.photoHeightMm} mm",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Lock Ratio", style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.width(6.dp))
                            Switch(checked = state.lockAspectRatio, onCheckedChange = onToggleAspectLock)
                        }
                    }
                    LabeledSlider(
                        label = "Width (mm)",
                        value = state.photoWidthMm,
                        range = 15f..100f,
                        valueLabel = "${state.photoWidthMm} mm"
                    ) { w ->
                        onResize(w, state.photoHeightMm, true)
                    }
                    LabeledSlider(
                        label = "Height (mm)",
                        value = state.photoHeightMm,
                        range = 15f..120f,
                        valueLabel = "${state.photoHeightMm} mm"
                    ) { h ->
                        onResize(state.photoWidthMm, h, false)
                    }
                }

                PassportTool.BACKGROUND -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PassportBackgroundMode.entries.forEach { bg ->
                            val isSelected = state.backgroundMode == bg
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onUpdateBackground(bg, state.backgroundTolerance, state.backgroundSoftness)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(bg.colorArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.outlineVariant)
                                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    )
                                    Text(bg.label, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    if (state.backgroundMode != PassportBackgroundMode.ORIGINAL) {
                        LabeledSlider(
                            label = "Backdrop Sensitivity",
                            value = state.backgroundTolerance,
                            range = 12f..90f,
                            valueLabel = "${state.backgroundTolerance.roundToInt()}"
                        ) { tol ->
                            onUpdateBackground(state.backgroundMode, tol, state.backgroundSoftness)
                        }
                        LabeledSlider(
                            label = "Edge Softness",
                            value = state.backgroundSoftness,
                            range = 0f..36f,
                            valueLabel = "${state.backgroundSoftness.roundToInt()}"
                        ) { soft ->
                            onUpdateBackground(state.backgroundMode, state.backgroundTolerance, soft)
                        }
                    }
                }

                PassportTool.MANUAL_ARRANGE -> {
                    var stepMm by remember { mutableFloatStateOf(2f) }
                    var moveAll by remember { mutableStateOf(false) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Tap or drag any photo on the sheet, or nudge:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onAutoArrange) { Text("Auto-Align") }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1f, 2f, 5f).forEach { s ->
                                FilterChip(
                                    selected = stepMm == s,
                                    onClick = { stepMm = s },
                                    label = { Text("${s.toInt()} mm") }
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("All", style = MaterialTheme.typography.bodySmall)
                            Checkbox(checked = moveAll, onCheckedChange = { moveAll = it })
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onManualNudge(-stepMm, 0f, moveAll) },
                            modifier = Modifier.testTag("passport_nudge_left")
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowLeft, contentDescription = "Move Left")
                            Text("Left")
                        }
                        OutlinedButton(
                            onClick = { onManualNudge(0f, -stepMm, moveAll) },
                            modifier = Modifier.testTag("passport_nudge_up")
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move Up")
                            Text("Up")
                        }
                        OutlinedButton(
                            onClick = { onManualNudge(0f, stepMm, moveAll) },
                            modifier = Modifier.testTag("passport_nudge_down")
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move Down")
                            Text("Down")
                        }
                        OutlinedButton(
                            onClick = { onManualNudge(stepMm, 0f, moveAll) },
                            modifier = Modifier.testTag("passport_nudge_right")
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = "Move Right")
                            Text("Right")
                        }
                    }
                }

                PassportTool.SPACING -> {
                    LabeledSlider(
                        label = "Horizontal Gap",
                        value = state.gapHorizontalMm,
                        range = 0f..20f,
                        valueLabel = "${state.gapHorizontalMm.roundToInt()} mm"
                    ) { gx ->
                        onUpdateSpacing(state.marginHorizontalMm, state.marginVerticalMm, gx, state.gapVerticalMm, state.edit.showCutBorder, state.edit.showCutMarks)
                    }
                    LabeledSlider(
                        label = "Vertical Gap",
                        value = state.gapVerticalMm,
                        range = 0f..20f,
                        valueLabel = "${state.gapVerticalMm.roundToInt()} mm"
                    ) { gy ->
                        onUpdateSpacing(state.marginHorizontalMm, state.marginVerticalMm, state.gapHorizontalMm, gy, state.edit.showCutBorder, state.edit.showCutMarks)
                    }
                    LabeledSlider(
                        label = "Left / Right Margin",
                        value = state.marginHorizontalMm,
                        range = 0f..30f,
                        valueLabel = "${state.marginHorizontalMm.roundToInt()} mm"
                    ) { mx ->
                        onUpdateSpacing(mx, state.marginVerticalMm, state.gapHorizontalMm, state.gapVerticalMm, state.edit.showCutBorder, state.edit.showCutMarks)
                    }
                    LabeledSlider(
                        label = "Top / Bottom Margin",
                        value = state.marginVerticalMm,
                        range = 0f..35f,
                        valueLabel = "${state.marginVerticalMm.roundToInt()} mm"
                    ) { my ->
                        onUpdateSpacing(state.marginHorizontalMm, my, state.gapHorizontalMm, state.gapVerticalMm, state.edit.showCutBorder, state.edit.showCutMarks)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FilterChip(
                            selected = state.edit.showCutBorder,
                            onClick = {
                                onUpdateSpacing(state.marginHorizontalMm, state.marginVerticalMm, state.gapHorizontalMm, state.gapVerticalMm, !state.edit.showCutBorder, state.edit.showCutMarks)
                            },
                            label = { Text("Photo Outline") }
                        )
                        FilterChip(
                            selected = state.edit.showCutMarks,
                            onClick = {
                                onUpdateSpacing(state.marginHorizontalMm, state.marginVerticalMm, state.gapHorizontalMm, state.gapVerticalMm, state.edit.showCutBorder, !state.edit.showCutMarks)
                            },
                            label = { Text("Cut Marks") }
                        )
                    }
                }

                else -> {}
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.height(30.dp)
        )
    }
}

@Composable
fun PassportAddPhotoDialog(
    onPickGallery: () -> Unit,
    onCaptureCamera: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Passport Photo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Choose a clear front-facing portrait photo from your gallery or take one with your camera.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                EasyPrintPrimaryButton(
                    text = "Select from Gallery",
                    icon = Icons.Rounded.PhotoLibrary,
                    onClick = onPickGallery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("passport_pick_gallery_button")
                )
                OutlinedButton(
                    onClick = onCaptureCamera,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("passport_capture_camera_button")
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Take Photo with Camera")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun PassportProjectsPinDialog(
    currentName: String,
    projects: List<PassportProjectStorage.SavedPassportProjectMeta>,
    onSaveProject: (name: String, pin: String?) -> Unit,
    onOpenProject: (PassportProjectStorage.SavedPassportProjectMeta, String?) -> Unit,
    onDeleteProject: (PassportProjectStorage.SavedPassportProjectMeta) -> Unit,
    onDismiss: () -> Unit
) {
    var projectName by remember(currentName) { mutableStateOf(currentName) }
    var protectWithPin by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var unlockingProject by remember { mutableStateOf<PassportProjectStorage.SavedPassportProjectMeta?>(null) }
    var unlockPinText by remember { mutableStateOf("") }
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved Projects & Password/PIN") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = projectName,
                    onValueChange = { projectName = it },
                    label = { Text("Project Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            if (protectWithPin) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("Protect with Password/PIN", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = protectWithPin, onCheckedChange = { protectWithPin = it })
                }
                if (protectWithPin) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.take(16) },
                        label = { Text("Enter Password or 4–8 Digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                EasyPrintPrimaryButton(
                    text = "Save Current Project",
                    icon = Icons.Rounded.Save,
                    enabled = projectName.isNotBlank() && (!protectWithPin || pinInput.trim().length >= 4),
                    onClick = {
                        onSaveProject(projectName.trim(), if (protectWithPin) pinInput.trim() else null)
                        pinInput = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()
                Text(
                    "Saved Local Projects (${projects.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                if (projects.isEmpty()) {
                    Text(
                        "No saved passport projects yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(projects, key = { it.id }) { proj ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (proj.isPinProtected) {
                                            unlockingProject = proj
                                            unlockPinText = ""
                                        } else {
                                            onOpenProject(proj, null)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (proj.isPinProtected) Icons.Rounded.Lock else Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = if (proj.isPinProtected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            proj.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${proj.paperLabel} • ${proj.copyCount} copies • ${dateFmt.format(Date(proj.savedAtMs))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onDeleteProject(proj) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete project", tint = StatusRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )

    if (unlockingProject != null) {
        val target = unlockingProject!!
        AlertDialog(
            onDismissRequest = { unlockingProject = null },
            title = { Text("Unlock '${target.name}'") },
            text = {
                OutlinedTextField(
                    value = unlockPinText,
                    onValueChange = { unlockPinText = it },
                    label = { Text("Enter Project Password / PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onOpenProject(target, unlockPinText)
                        unlockingProject = null
                    },
                    enabled = unlockPinText.isNotBlank()
                ) {
                    Text("Unlock")
                }
            },
            dismissButton = {
                TextButton(onClick = { unlockingProject = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun PassportDirectPrintDialog(
    printers: List<DiscoveredPrinter>,
    selectedPrinter: DiscoveredPrinter?,
    paperSummary: String,
    photoSummary: String,
    onSelectPrinter: (DiscoveredPrinter) -> Unit,
    onOpenPrinters: () -> Unit,
    onConfirmPrint: (DiscoveredPrinter, sheetCopies: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var sheetCopies by remember { mutableStateOf(1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Direct Print Passport Sheet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "$paperSummary • $photoSummary",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sheet Copies", style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { if (sheetCopies > 1) sheetCopies-- }) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Fewer sheet copies")
                        }
                        Text("$sheetCopies", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { if (sheetCopies < 20) sheetCopies++ }) {
                            Icon(Icons.Rounded.Add, contentDescription = "More sheet copies")
                        }
                    }
                }
                HorizontalDivider()
                if (printers.isEmpty()) {
                    Text(
                        "No Wi-Fi, USB OTG, or Bluetooth printer connected yet. Open Printer Manager to connect your printer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = onOpenPrinters, modifier = Modifier.fillMaxWidth()) {
                        Text("Find & Connect Printer")
                    }
                } else {
                    Text("Select Printer:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(printers, key = { it.id }) { printer ->
                            val isChosen = selectedPrinter?.id == printer.id
                            val icon = when (printer.connectionType) {
                                ConnectionType.USB_OTG -> Icons.Rounded.Usb
                                ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> Icons.Rounded.Bluetooth
                                else -> Icons.Rounded.Wifi
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isChosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = if (isChosen) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectPrinter(printer) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(icon, contentDescription = null, tint = if (isChosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(printer.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${printer.connectionType.label} • ${printer.protocol.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (isChosen) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(StatusGreen)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            EasyPrintPrimaryButton(
                text = "Print Now",
                icon = Icons.Rounded.Print,
                enabled = selectedPrinter != null,
                onClick = { selectedPrinter?.let { onConfirmPrint(it, sheetCopies) } }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
