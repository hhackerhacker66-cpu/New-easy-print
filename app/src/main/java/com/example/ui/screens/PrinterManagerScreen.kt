package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrinterStatus
import com.example.printing.PrinterDiagnosticsEngine
import com.example.printing.WifiDirectEngine
import com.example.printing.WifiNetworkBinder
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.HpBrandBlue
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed

@Composable
fun PrinterManagerScreen(
    printers: List<DiscoveredPrinter>,
    isScanning: Boolean,
    initialFilter: String = "ALL",
    wifiDirectState: WifiDirectEngine.WifiDirectState = WifiDirectEngine.WifiDirectState(),
    onRefresh: () -> Unit,
    onScanBluetooth: () -> Unit = {},
    onDiagnosePrinter: (DiscoveredPrinter, (PrinterDiagnosticsEngine.DiagnosticReport) -> Unit) -> Unit = { _, _ -> },
    onProbeManualIp: (ip: String, port: Int?, onDone: (Boolean) -> Unit) -> Unit,
    onConnect: (DiscoveredPrinter) -> Unit,
    onDisconnect: (DiscoveredPrinter) -> Unit,
    onSetDefault: (DiscoveredPrinter) -> Unit,
    onTestPrint: (DiscoveredPrinter) -> Unit,
    onRemoveSaved: (DiscoveredPrinter) -> Unit
) {
    var selectedFilter by remember(initialFilter) { mutableStateOf(initialFilter) }
    var showManualDialog by remember { mutableStateOf(false) }
    var diagnosingPrinter by remember { mutableStateOf<DiscoveredPrinter?>(null) }
    var diagnosticReport by remember { mutableStateOf<PrinterDiagnosticsEngine.DiagnosticReport?>(null) }
    var isRunningDiagnostics by remember { mutableStateOf(false) }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onScanBluetooth()
    }

    val nearbyWifiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefresh()
    }

    fun triggerBluetoothScan() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            btPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            )
        } else {
            onScanBluetooth()
        }
    }

    fun triggerFullRefresh() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            nearbyWifiPermissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            onRefresh()
        }
    }

    val filtered = remember(printers, selectedFilter) {
        when (selectedFilter) {
            "HP" -> printers.filter { it.isHpPrinter }
            "WIFI" -> printers.filter {
                it.connectionType in setOf(
                    ConnectionType.WIFI_IPP,
                    ConnectionType.RAW_SOCKET,
                    ConnectionType.WIFI_LPR,
                    ConnectionType.WIFI_WSD
                )
            }
            "WIFI_DIRECT" -> printers.filter { it.connectionType == ConnectionType.WIFI_DIRECT }
            "USB" -> printers.filter { it.connectionType == ConnectionType.USB_OTG }
            "BLUETOOTH" -> printers.filter {
                it.connectionType == ConnectionType.BLUETOOTH_SPP ||
                    it.connectionType == ConnectionType.BLUETOOTH_BLE
            }
            "CONNECTED" -> printers.filter { it.status == PrinterStatus.CONNECTED }
            "SAVED" -> printers.filter { it.isSaved }
            else -> printers
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("printer_manager_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header action bar card
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Universal Direct Printer Discovery",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Wi-Fi IPP/IPPS, Wi-Fi Direct, WSD, LPR, Raw 9100, USB OTG & Bluetooth SPP/BLE",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                        }
                    }

                    // Live Wi-Fi / Wi-Fi Direct Transport Banner
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (wifiDirectState.isWifiDirectActive) {
                            StatusGreen.copy(alpha = 0.12f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wifi,
                                contentDescription = "Wi-Fi link status",
                                tint = if (wifiDirectState.isWifiDirectActive) StatusGreen else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = wifiDirectState.summary.ifBlank { "Tap Refresh to scan local Wi-Fi, USB & Bluetooth" },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                if (wifiDirectState.cellularRoutingWarning) {
                                    Text(
                                        text = "Cellular data detected alongside Wi-Fi Direct — Wi-Fi socket binding enabled automatically.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StatusGreen
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EasyPrintPrimaryButton(
                            text = if (isScanning) "Scanning..." else "Refresh",
                            icon = Icons.Rounded.Refresh,
                            onClick = { triggerFullRefresh() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("refresh_printers_button")
                        )
                        OutlinedButton(
                            onClick = { showManualDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_ip_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add by IP")
                        }
                    }

                    OutlinedButton(
                        onClick = { triggerBluetoothScan() },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_bluetooth_printers_button")
                    ) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan Bluetooth Printers (SPP & BLE)")
                    }
                }
            }
        }

        // Category Filter Chips
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "ALL" to "All (${printers.size})",
                    "HP" to "HP",
                    "WIFI_DIRECT" to "Wi-Fi Direct",
                    "WIFI" to "Wi-Fi LAN",
                    "USB" to "USB OTG",
                    "BLUETOOTH" to "Bluetooth",
                    "CONNECTED" to "Connected",
                    "SAVED" to "Saved"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = selectedFilter == key,
                        onClick = { selectedFilter = key },
                        label = { Text(label) }
                    )
                }
            }
        }

        // Honest empty state (NEVER fakes discovered printers)
        if (filtered.isEmpty()) {
            item {
                EasyPrintCard(contentPadding = PaddingValues(24.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = when (selectedFilter) {
                                "USB" -> Icons.Rounded.Usb
                                "BLUETOOTH" -> Icons.Rounded.Bluetooth
                                else -> Icons.Rounded.Router
                            },
                            contentDescription = "No printers found",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = when (selectedFilter) {
                                "USB" -> "No USB OTG Printer Attached"
                                "BLUETOOTH" -> "No Bluetooth Printers Found"
                                "WIFI_DIRECT" -> "No Wi-Fi Direct Printer Detected"
                                else -> "No Nearby Compatible Printers Detected"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = when (selectedFilter) {
                                "USB" -> "Connect any USB Print Class / IPP-over-USB printer (HP, Canon, Epson, Brother, Samsung, thermal/label) via OTG cable and tap Refresh."
                                "BLUETOOTH" -> "Turn ON Bluetooth, power on your Bluetooth thermal/label/mobile printer, and tap 'Scan Bluetooth Printers' above."
                                "WIFI_DIRECT" -> "Connect your phone to the printer's Wi-Fi Direct hotspot (e.g., DIRECT-xx-HP Smart Tank) and tap Refresh. Easy Print automatically binds directly to Wi-Fi."
                                else -> "Connect phone and printer to the same Wi-Fi network, connect via Wi-Fi Direct, attach a USB OTG cable, or scan Bluetooth printers."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        if (selectedFilter == "BLUETOOTH") {
                            OutlinedButton(onClick = { triggerBluetoothScan() }) {
                                Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Scan Bluetooth")
                            }
                        } else {
                            OutlinedButton(onClick = { showManualDialog = true }) {
                                Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Probe Printer IP")
                            }
                        }
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { printer ->
                PrinterDetailCard(
                    printer = printer,
                    onConnect = { onConnect(printer) },
                    onDisconnect = { onDisconnect(printer) },
                    onSetDefault = { onSetDefault(printer) },
                    onTestPrint = { onTestPrint(printer) },
                    onDiagnose = {
                        diagnosingPrinter = printer
                        diagnosticReport = null
                        isRunningDiagnostics = true
                        onDiagnosePrinter(printer) { report ->
                            diagnosticReport = report
                            isRunningDiagnostics = false
                        }
                    },
                    onRemove = { onRemoveSaved(printer) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showManualDialog) {
        val suggestedIp = remember(wifiDirectState) {
            wifiDirectState.detectedGatewayIp
                ?: wifiDirectState.p2pGroupOwnerIp
                ?: wifiDirectState.localIp?.let { WifiNetworkBinder.extractSlash24(it)?.plus(".") }
                ?: ""
        }
        ManualIpConnectDialog(
            initialIp = suggestedIp,
            detectedGateway = wifiDirectState.detectedGatewayIp ?: wifiDirectState.p2pGroupOwnerIp,
            onDismiss = { showManualDialog = false },
            onSubmit = { ip, port, onFinished ->
                onProbeManualIp(ip, port) { success ->
                    onFinished()
                    if (success) showManualDialog = false
                }
            }
        )
    }

    if (diagnosingPrinter != null) {
        PrinterDiagnosticsDialog(
            printer = diagnosingPrinter!!,
            isRunning = isRunningDiagnostics,
            report = diagnosticReport,
            onRerun = {
                val p = diagnosingPrinter ?: return@PrinterDiagnosticsDialog
                isRunningDiagnostics = true
                onDiagnosePrinter(p) { report ->
                    diagnosticReport = report
                    isRunningDiagnostics = false
                }
            },
            onDismiss = {
                diagnosingPrinter = null
                diagnosticReport = null
                isRunningDiagnostics = false
            }
        )
    }
}

@Composable
private fun PrinterDetailCard(
    printer: DiscoveredPrinter,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSetDefault: () -> Unit,
    onTestPrint: () -> Unit,
    onDiagnose: () -> Unit,
    onRemove: () -> Unit
) {
    val isConnected = printer.status == PrinterStatus.CONNECTED
    val statusColor = when (printer.status) {
        PrinterStatus.CONNECTED, PrinterStatus.AVAILABLE -> StatusGreen
        PrinterStatus.BUSY -> StatusAmber
        PrinterStatus.PAPER_EMPTY, PrinterStatus.ERROR, PrinterStatus.OFFLINE -> StatusRed
        PrinterStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val iconVector = when (printer.connectionType) {
        ConnectionType.USB_OTG -> Icons.Rounded.Usb
        ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> Icons.Rounded.Bluetooth
        else -> Icons.Rounded.Print
    }

    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (printer.isHpPrinter) HpBrandBlue.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.primaryContainer
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = iconVector,
                        contentDescription = printer.name,
                        tint = if (printer.isHpPrinter) HpBrandBlue else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = printer.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (printer.manufacturer.isNotBlank() && printer.manufacturer != "Generic") {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (printer.isHpPrinter) HpBrandBlue.copy(alpha = 0.15f)
                                else MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    printer.manufacturer,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (printer.isHpPrinter) HpBrandBlue else MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = printer.model,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onSetDefault) {
                    Icon(
                        imageVector = if (printer.isDefault) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = "Set default printer",
                        tint = if (printer.isDefault) StatusAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Technical telemetry row (IP/BT/USB, Protocol, Connection Type, Driver, Status)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val endpoint = when {
                        printer.bluetoothAddress.isNotBlank() -> printer.bluetoothAddress
                        printer.ipAddress.isNotBlank() -> "${printer.ipAddress}:${printer.port}${printer.resourcePath}"
                        else -> printer.usbDeviceName.ifBlank { "USB Host" }
                    }
                    Text(
                        text = "${printer.connectionType.label} • ${printer.protocol.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = endpoint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (printer.driverName.isNotBlank() || printer.activeLanguage.isNotBlank()) {
                        val driverLine = listOfNotNull(
                            printer.driverName.takeIf { it.isNotBlank() },
                            printer.activeLanguage.takeIf { it.isNotBlank() }
                        ).joinToString(" • ")
                        Text(
                            text = driverLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                StatusPillBadge(text = printer.status.label, dotColor = statusColor)
            }

            if (printer.statusDetail.isNotBlank()) {
                Text(
                    text = printer.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (printer.limitationNote.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusAmber.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = "Driver limitation",
                            tint = StatusAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = printer.limitationNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Action Buttons: Connect/Disconnect, Test Print, Diagnose, Remove
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isConnected) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Disconnect")
                    }
                } else {
                    EasyPrintPrimaryButton(
                        text = if (printer.status == PrinterStatus.DISCONNECTED) "Reconnect" else "Connect",
                        icon = Icons.Rounded.Link,
                        onClick = onConnect,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedButton(
                    onClick = onTestPrint,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Test")
                }
                IconButton(
                    onClick = onDiagnose,
                    modifier = Modifier.testTag("diagnose_printer_button")
                ) {
                    Icon(
                        Icons.Rounded.MedicalServices,
                        contentDescription = "Run printer diagnostics",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                if (printer.isSaved) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove saved printer",
                            tint = StatusRed
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrinterDiagnosticsDialog(
    printer: DiscoveredPrinter,
    isRunning: Boolean,
    report: PrinterDiagnosticsEngine.DiagnosticReport?,
    onRerun: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Diagnostics — ${printer.name}",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isRunning || report == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Text(
                            "Running live network, port, protocol & driver checks...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    Text(
                        text = report.headline,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (report.checks.all { it.passed }) StatusGreen else StatusRed
                    )
                    Text(
                        text = report.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    report.checks.forEach { check ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (check.passed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = if (check.passed) "Passed" else "Failed",
                                tint = if (check.passed) StatusGreen else StatusRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = check.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = check.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (report.recommendedFixes.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            text = "Recommended Actions",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        report.recommendedFixes.forEach { fix ->
                            Text(
                                text = "• $fix",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onRerun, enabled = !isRunning) {
                Text("Re-check")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun ManualIpConnectDialog(
    initialIp: String,
    detectedGateway: String?,
    onDismiss: () -> Unit,
    onSubmit: (ip: String, port: Int?, onFinished: () -> Unit) -> Unit
) {
    var ip by remember(initialIp) { mutableStateOf(initialIp) }
    var portText by remember { mutableStateOf("") }
    var isProbing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect Printer by IP") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Probes IPP (631), IPPS TLS (631/443), Raw Socket (9100), LPR (515), and WSD (3911) directly over your Wi-Fi interface.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text("Printer IP Address") },
                    placeholder = { Text("e.g., printer IP from info page") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { c -> c.isDigit() } },
                    label = { Text("Port (optional — auto-probes all protocols)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!detectedGateway.isNullOrBlank()) {
                    TextButton(
                        onClick = {
                            ip = detectedGateway
                            portText = ""
                        }
                    ) {
                        Text("Use Detected Active Gateway ($detectedGateway)")
                    }
                }
            }
        },
        confirmButton = {
            EasyPrintPrimaryButton(
                text = if (isProbing) "Probing..." else "Connect",
                enabled = !isProbing && ip.isNotBlank(),
                onClick = {
                    isProbing = true
                    onSubmit(ip.trim(), portText.toIntOrNull()) {
                        isProbing = false
                    }
                }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
