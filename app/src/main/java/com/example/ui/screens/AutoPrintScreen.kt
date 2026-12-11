package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.autoprint.AutoPrintDocumentProcessor
import com.example.autoprint.AutoPrintLocalServer
import com.example.autoprint.QrCodeGenerator
import com.example.data.local.AutoPrintOrderEntity
import com.example.data.model.AppSettings
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.LivePrintState
import com.example.data.model.PrintPhase
import com.example.data.model.PrinterStatus
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun AutoPrintScreen(
    viewModel: EasyPrintViewModel,
    settings: AppSettings,
    serverState: AutoPrintLocalServer.ServerState,
    orders: List<AutoPrintOrderEntity>,
    printers: List<DiscoveredPrinter>,
    livePrintState: LivePrintState,
    onOpenUsbPrinters: () -> Unit,
    onNavigateLivePrint: () -> Unit
) {
    var editingShopName by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=QR & Shop, 1=Incoming Orders, 2=Order History
    var previewOrder by remember { mutableStateOf<AutoPrintOrderEntity?>(null) }

    val savedShopName = settings.autoPrintShopName.trim()
    val mustEnterShopName = savedShopName.isBlank() || editingShopName

    // Start local HTTP server automatically once owner has saved a non-blank shop name
    LaunchedEffect(savedShopName) {
        if (savedShopName.isNotBlank() && !serverState.isRunning) {
            viewModel.startAutoPrintServer(regenerateToken = false)
        }
    }

    if (mustEnterShopName) {
        EnterShopNameScreen(
            initialValue = if (editingShopName) savedShopName else "",
            isEditing = editingShopName && savedShopName.isNotBlank(),
            onCancelEdit = { editingShopName = false },
            onSaveAndContinue = { enteredName ->
                viewModel.saveAutoPrintShopName(enteredName) {
                    editingShopName = false
                }
            }
        )
        return
    }

    val incomingOrders = remember(orders) {
        orders.filter { it.status in listOf("PENDING_PAYMENT", "QUEUED_USB", "PRINTING") }
    }
    val historyOrders = remember(orders) {
        orders.filter { it.status in listOf("COMPLETED", "FAILED", "REJECTED") }
    }

    val todayStartMs = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val todayCollected = remember(orders, todayStartMs) {
        orders.filter { it.paymentConfirmed && it.createdAtMs >= todayStartMs && it.status != "REJECTED" }
            .sumOf { it.totalPrice }
    }

    val usbPrinter = remember(printers) {
        printers.firstOrNull { it.connectionType == ConnectionType.USB_OTG && it.status == PrinterStatus.CONNECTED }
            ?: printers.firstOrNull { it.connectionType == ConnectionType.USB_OTG }
    }

    val qrBitmap by produceState<Bitmap?>(initialValue = null, serverState.qrUrl) {
        value = if (serverState.qrUrl.isNotBlank()) {
            withContext(Dispatchers.Default) {
                runCatching { QrCodeGenerator.generateBitmap(serverState.qrUrl, sizePx = 680) }.getOrNull()
            }
        } else null
    }

    val isActivelyPrinting = livePrintState.phase in listOf(
        PrintPhase.PREPARING,
        PrintPhase.CONNECTING,
        PrintPhase.TRANSMITTING,
        PrintPhase.PRINTING_ON_DEVICE
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("auto_print_dashboard"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Tab Switcher: QR & Shop | Incoming Orders | Order History
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    leadingIcon = { Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("QR & Shop") }
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    leadingIcon = { Icon(Icons.Rounded.Inbox, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("Orders (${incomingOrders.size})") }
                )
                FilterChip(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("History (${historyOrders.size})") }
                )
            }
        }

        // Live USB Printer Status & Active Print Progress Card
        item {
            EasyPrintCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Rounded.Usb,
                                contentDescription = "USB printer status",
                                tint = if (usbPrinter != null) StatusGreen else StatusAmber,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = usbPrinter?.name ?: "No USB OTG Printer Attached",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = usbPrinter?.statusDetail ?: "Attach USB printer via OTG to print confirmed orders",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenUsbPrinters,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("USB Setup", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    if (isActivelyPrinting) {
                        HorizontalDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onNavigateLivePrint),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Printing: ${livePrintState.documentName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                livePrintState.progressPercent?.let { "$it%" } ?: "Active",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (livePrintState.progressPercent != null) {
                            LinearProgressIndicator(
                                progress = { (livePrintState.progressPercent ?: 0) / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(99.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(99.dp))
                            )
                        }
                    }
                }
            }
        }

        when (activeTab) {
            // TAB 0: Shop Name + Generated Local Server QR Code + Pricing Settings
            0 -> {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(18.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                StatusPillBadge(
                                    text = if (serverState.isRunning) "LOCAL SERVER LIVE" else "SERVER STOPPED",
                                    dotColor = if (serverState.isRunning) StatusGreen else StatusRed
                                )
                                TextButton(onClick = { editingShopName = true }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Edit Shop Name")
                                }
                            }

                            // Owner's exact entered shop name prominently displayed on QR screen
                            Text(
                                text = savedShopName,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.testTag("qr_shop_name_title")
                            )
                            Text(
                                text = "Customers scan this QR code on their phone browser to upload PDFs/photos and order prints — PAY AT COUNTER ONLY",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )

                            // Scannable QR Bitmap Frame (white quiet zone only when QR bitmap is shown for optical readability)
                            Box(
                                modifier = Modifier
                                    .size(240.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (qrBitmap != null && serverState.isRunning) Color.White else MaterialTheme.colorScheme.surfaceVariant)
                                    .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                                    .padding(10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                val bmp = qrBitmap
                                if (bmp != null && serverState.isRunning) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Auto Print QR code for $savedShopName",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .testTag("auto_print_qr_image")
                                    )
                                } else {
                                    Text(
                                        text = "Start local server to generate QR code",
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (serverState.qrUrl.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = serverState.qrUrl,
                                        style = MaterialTheme.typography.labelSmall,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }

                            serverState.errorMessage?.let { warn ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = StatusAmber.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = warn,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusAmber,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                EasyPrintPrimaryButton(
                                    text = if (serverState.isRunning) "Stop Server" else "Start Server",
                                    icon = if (serverState.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    onClick = {
                                        if (serverState.isRunning) viewModel.stopAutoPrintServer()
                                        else viewModel.startAutoPrintServer(regenerateToken = false)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = {
                                        viewModel.refreshAutoPrintServerIp()
                                        viewModel.startAutoPrintServer(regenerateToken = true)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("New QR")
                                }
                            }
                        }
                    }
                }

                // Counter Pricing Rates Card
                item {
                    CounterRatesCard(
                        settings = settings,
                        todayCollected = todayCollected,
                        onUpdateRates = { bw, color, passport, idCard ->
                            viewModel.updateSettings {
                                it.copy(
                                    pricePerPageBw = bw,
                                    pricePerPageColor = color,
                                    pricePassportSheet = passport,
                                    priceIdCardSheet = idCard
                                )
                            }
                            viewModel.showMessage("Updated counter print pricing")
                        }
                    )
                }
            }

            // TAB 1: Incoming Customer Orders Dashboard
            1 -> {
                if (incomingOrders.isEmpty()) {
                    item {
                        EasyPrintCard(contentPadding = PaddingValues(26.dp)) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Inbox,
                                    contentDescription = "No incoming orders",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text("Waiting for Customer Orders", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "When customers scan $savedShopName's QR code on their mobile phone and upload a PDF or photo, their order appears here immediately.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(incomingOrders, key = { it.id }) { order ->
                        AutoPrintOrderCard(
                            order = order,
                            isIncoming = true,
                            onPreview = { previewOrder = order },
                            onConfirmAndPrintUsb = {
                                viewModel.confirmCounterPaymentAndPrintUsb(order, onNavigateLivePrint)
                            },
                            onReject = { viewModel.rejectAutoPrintOrder(order) },
                            onDelete = { viewModel.deleteAutoPrintOrder(order) }
                        )
                    }
                }
            }

            // TAB 2: Completed & Past Order History
            2 -> {
                item {
                    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Today's Counter Collection", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "₹${"%.2f".format(todayCollected)}",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = StatusGreen,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            if (historyOrders.isNotEmpty()) {
                                TextButton(onClick = { viewModel.clearAutoPrintHistory() }) {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Clear History")
                                }
                            }
                        }
                    }
                }

                if (historyOrders.isEmpty()) {
                    item {
                        EasyPrintCard(contentPadding = PaddingValues(24.dp)) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                                Text("No Completed Orders Yet", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Confirmed counter payments and completed USB print jobs will be saved here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(historyOrders, key = { it.id }) { order ->
                        AutoPrintOrderCard(
                            order = order,
                            isIncoming = false,
                            onPreview = { previewOrder = order },
                            onConfirmAndPrintUsb = {
                                viewModel.confirmCounterPaymentAndPrintUsb(order, onNavigateLivePrint)
                            },
                            onReject = {},
                            onDelete = { viewModel.deleteAutoPrintOrder(order) }
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    // Full Document Preview Dialog
    previewOrder?.let { order ->
        OrderPreviewDialog(
            order = order,
            onDismiss = { previewOrder = null },
            onConfirmAndPrintUsb = {
                previewOrder = null
                viewModel.confirmCounterPaymentAndPrintUsb(order, onNavigateLivePrint)
            }
        )
    }
}

/**
 * Mandatory first screen when opening AUTO PRINT with no shop name configured.
 * Strictly has NO default or hardcoded shop name — owner enters their own shop name and taps SAVE AND CONTINUE.
 */
@Composable
private fun EnterShopNameScreen(
    initialValue: String,
    isEditing: Boolean,
    onCancelEdit: () -> Unit,
    onSaveAndContinue: (String) -> Unit
) {
    var shopNameInput by remember(initialValue) { mutableStateOf(initialValue) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
            .testTag("enter_shop_name_screen"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        EasyPrintCard(contentPadding = PaddingValues(22.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Storefront,
                        contentDescription = "Enter Shop Name",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Text(
                    text = "ENTER SHOP NAME",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Enter your shop or counter name. This exact name will be displayed on your Auto Print QR screen and on the customer's browser upload page.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                OutlinedTextField(
                    value = shopNameInput,
                    onValueChange = { if (it.length <= 60) shopNameInput = it },
                    label = { Text("Shop Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shop_name_input")
                )

                EasyPrintPrimaryButton(
                    text = "SAVE AND CONTINUE",
                    icon = Icons.Rounded.CheckCircle,
                    enabled = shopNameInput.trim().isNotEmpty(),
                    onClick = { onSaveAndContinue(shopNameInput.trim()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auto_print_save_shop_button")
                )

                if (isEditing) {
                    TextButton(onClick = onCancelEdit) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoPrintOrderCard(
    order: AutoPrintOrderEntity,
    isIncoming: Boolean,
    onPreview: () -> Unit,
    onConfirmAndPrintUsb: () -> Unit,
    onReject: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd MMM • HH:mm", Locale.getDefault()) }
    val thumb by produceState<Bitmap?>(initialValue = null, order.id, order.filePath, order.rotationDegrees, order.colorMode) {
        value = AutoPrintDocumentProcessor.renderOrderPreviewBitmap(order, maxWidth = 220)
    }

    val statusColor = when (order.status) {
        "COMPLETED" -> StatusGreen
        "PRINTING", "QUEUED_USB" -> MaterialTheme.colorScheme.primary
        "FAILED", "REJECTED" -> StatusRed
        else -> StatusAmber
    }
    val printTypeLabel = when (order.printType) {
        "PASSPORT_PHOTO" -> "Passport 35×45mm Grid"
        "ID_CARD" -> "ID Card (CR80)"
        else -> "A4 Document"
    }
    val colorLabel = if (order.colorMode == "COLOR") "Colour" else "B&W"

    EasyPrintCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = order.orderCode,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "• ${order.customerName}",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "₹${"%.2f".format(order.totalPrice)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = StatusGreen
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 64.dp, height = 82.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = onPreview),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = thumb
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Preview of ${order.originalFileName}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Rounded.Visibility, contentDescription = "Preview", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = order.originalFileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$printTypeLabel • $colorLabel • ${order.pageCount} pg × ${order.copies} copy(ies)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Rot ${order.rotationDegrees}° • Scale ${order.scalePercent}% • ${dateFmt.format(Date(order.createdAtMs))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    StatusPillBadge(
                        text = if (order.paymentConfirmed) "${order.status} • PAID" else "PAY AT COUNTER ONLY",
                        dotColor = statusColor
                    )
                }
            }

            if (order.statusDetail.isNotBlank()) {
                Text(
                    text = order.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isIncoming) {
                    EasyPrintPrimaryButton(
                        text = if (order.paymentConfirmed) "Print via USB" else "Confirm Counter Pay & Print",
                        icon = Icons.Rounded.Print,
                        onClick = onConfirmAndPrintUsb,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("confirm_pay_print_${order.orderCode}")
                    )
                    IconButton(onClick = onPreview) {
                        Icon(Icons.Rounded.Visibility, contentDescription = "Preview document")
                    }
                    IconButton(onClick = onReject) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel order", tint = StatusRed)
                    }
                } else {
                    OutlinedButton(
                        onClick = onConfirmAndPrintUsb,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reprint (USB)")
                    }
                    IconButton(onClick = onPreview) {
                        Icon(Icons.Rounded.Visibility, contentDescription = "Preview document")
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete order", tint = StatusRed)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderPreviewDialog(
    order: AutoPrintOrderEntity,
    onDismiss: () -> Unit,
    onConfirmAndPrintUsb: () -> Unit
) {
    val fullBmp by produceState<Bitmap?>(initialValue = null, order.id) {
        value = AutoPrintDocumentProcessor.renderOrderPreviewBitmap(order, maxWidth = 900)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${order.orderCode} • ${order.originalFileName}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = fullBmp
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Full document preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text("Loading preview...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    text = "Customer: ${order.customerName} | ${order.printType} | ${order.colorMode} | ${order.pageCount} pg × ${order.copies} copies | Total ₹${"%.2f".format(order.totalPrice)} (PAY AT COUNTER ONLY)",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            EasyPrintPrimaryButton(
                text = if (order.paymentConfirmed) "Print (USB)" else "Confirm Pay & Print",
                icon = Icons.Rounded.Print,
                onClick = onConfirmAndPrintUsb
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun CounterRatesCard(
    settings: AppSettings,
    todayCollected: Double,
    onUpdateRates: (Double, Double, Double, Double) -> Unit
) {
    var bwText by remember(settings.pricePerPageBw) { mutableStateOf(settings.pricePerPageBw.toInt().toString()) }
    var colorText by remember(settings.pricePerPageColor) { mutableStateOf(settings.pricePerPageColor.toInt().toString()) }
    var passportText by remember(settings.pricePassportSheet) { mutableStateOf(settings.pricePassportSheet.toInt().toString()) }
    var idText by remember(settings.priceIdCardSheet) { mutableStateOf(settings.priceIdCardSheet.toInt().toString()) }

    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Counter Pricing (Pay at Counter Only)", style = MaterialTheme.typography.titleSmall)
                StatusPillBadge(text = "Today: ₹${"%.0f".format(todayCollected)}", dotColor = StatusGreen)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = bwText,
                    onValueChange = { bwText = it.filter { c -> c.isDigit() } },
                    label = { Text("A4 B&W (₹)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = colorText,
                    onValueChange = { colorText = it.filter { c -> c.isDigit() } },
                    label = { Text("A4 Color (₹)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = passportText,
                    onValueChange = { passportText = it.filter { c -> c.isDigit() } },
                    label = { Text("Passport (₹)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = idText,
                    onValueChange = { idText = it.filter { c -> c.isDigit() } },
                    label = { Text("ID Card (₹)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedButton(
                onClick = {
                    onUpdateRates(
                        (bwText.toDoubleOrNull() ?: settings.pricePerPageBw).coerceIn(1.0, 1000.0),
                        (colorText.toDoubleOrNull() ?: settings.pricePerPageColor).coerceIn(1.0, 1000.0),
                        (passportText.toDoubleOrNull() ?: settings.pricePassportSheet).coerceIn(1.0, 1000.0),
                        (idText.toDoubleOrNull() ?: settings.priceIdCardSheet).coerceIn(1.0, 1000.0)
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Counter Pricing")
            }
        }
    }
}
