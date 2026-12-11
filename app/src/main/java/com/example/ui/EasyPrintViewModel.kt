package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.autoprint.AutoPrintDocumentProcessor
import com.example.autoprint.AutoPrintLocalServer
import com.example.data.local.AutoPrintOrderEntity
import com.example.data.local.PrintJobEntity
import com.example.data.model.AppSettings
import com.example.data.model.AppThemePreset
import com.example.data.model.ColorMode
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.DiscoveredScanner
import com.example.data.model.LivePrintState
import com.example.data.model.LocalFileItem
import com.example.data.model.PaperSize
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintPhase
import com.example.data.model.PrinterStatus
import com.example.data.repository.EasyPrintRepository
import com.example.printing.DirectPrintEngine
import com.example.printing.EsclScannerEngine
import com.example.printing.NetworkPrinterDiscovery
import com.example.printing.PrintDocumentFormatter
import com.example.printing.UsbPrinterEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class EasyPrintViewModel(application: Application) : AndroidViewModel(application) {

    val repository = EasyPrintRepository(application)
    val wifiBinder = com.example.printing.WifiNetworkBinder(application)
    val protocolEngine = com.example.printing.NetworkProtocolEngine(wifiBinder)
    val wifiDirectEngine = com.example.printing.WifiDirectEngine(application, wifiBinder)
    val networkDiscovery = NetworkPrinterDiscovery(application, viewModelScope, wifiBinder, protocolEngine, wifiDirectEngine)
    val usbEngine = UsbPrinterEngine(application)
    val bluetoothEngine = com.example.printing.BluetoothPrinterEngine(application)
    val diagnosticsEngine = com.example.printing.PrinterDiagnosticsEngine(wifiBinder, protocolEngine, usbEngine, bluetoothEngine)
    val esclScannerEngine = EsclScannerEngine(application)
    val printEngine = DirectPrintEngine(
        context = application,
        repository = repository,
        usbEngine = usbEngine,
        scope = viewModelScope,
        wifiBinder = wifiBinder,
        protocolEngine = protocolEngine,
        bluetoothEngine = bluetoothEngine,
        notificationsEnabledProvider = { settings.value.notificationsEnabled }
    )

    private val _connectedPrinterId = MutableStateFlow<String?>(null)
    val connectedPrinterId: StateFlow<String?> = _connectedPrinterId.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _pendingDirectPrintFile = MutableStateFlow<File?>(null)
    val pendingDirectPrintFile: StateFlow<File?> = _pendingDirectPrintFile.asStateFlow()

    private val _currentFolder = MutableStateFlow(repository.workspaceRoot)
    val currentFolder: StateFlow<File> = _currentFolder.asStateFlow()

    private val _folderFiles = MutableStateFlow<List<LocalFileItem>>(emptyList())
    val folderFiles: StateFlow<List<LocalFileItem>> = _folderFiles.asStateFlow()

    private val _storageUsage = MutableStateFlow(0L to 0L)
    val storageUsage: StateFlow<Pair<Long, Long>> = _storageUsage.asStateFlow()

    val settings: StateFlow<AppSettings> = repository.settings.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppSettings(themePreset = repository.settingsStore.getCachedThemeSync())
    )

    val printJobs: StateFlow<List<PrintJobEntity>> = repository.printJobs.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val autoPrintOrders: StateFlow<List<AutoPrintOrderEntity>> = repository.autoPrintOrders.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private val _activeAutoPrintOrderId = MutableStateFlow<Long?>(null)

    val autoPrintServer = AutoPrintLocalServer(
        context = application,
        repository = repository,
        settingsProvider = { settings.value },
        scope = viewModelScope,
        onOrderReceived = { order ->
            showMessage("New Auto Print order ${order.orderCode} (${order.originalFileName}) — Pay at Counter ₹${order.totalPrice.toInt()}")
        }
    )

    val autoPrintServerState: StateFlow<AutoPrintLocalServer.ServerState> = autoPrintServer.state

    val livePrintState: StateFlow<LivePrintState> = printEngine.livePrintState
    val wifiDirectState: StateFlow<com.example.printing.WifiDirectEngine.WifiDirectState> = wifiDirectEngine.state
    val isDiscoveringPrinters: StateFlow<Boolean> = combine(
        networkDiscovery.isScanning,
        bluetoothEngine.isScanning
    ) { netScan, btScan -> netScan || btScan }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val discoveredScanners: StateFlow<List<DiscoveredScanner>> = networkDiscovery.discoveredScanners

    /**
     * Unified real printer list combining live Wi-Fi / Wi-Fi Direct / WSD printers,
     * live USB OTG printers, live Bluetooth Classic/BLE printers, and locally saved printers.
     */
    private val liveDiscoveredPrinters = combine(
        networkDiscovery.discoveredPrinters,
        usbEngine.usbPrinters,
        bluetoothEngine.bluetoothPrinters
    ) { wifiList, usbList, btList ->
        Triple(wifiList, usbList, btList)
    }

    val allPrinters: StateFlow<List<DiscoveredPrinter>> = combine(
        liveDiscoveredPrinters,
        repository.savedPrinters,
        _connectedPrinterId,
        settings
    ) { (wifiList, usbList, btList), savedList, connectedId, appSettings ->
        val merged = LinkedHashMap<String, DiscoveredPrinter>()

        savedList.forEach { saved ->
            merged[saved.id] = saved.copy(
                isSaved = true,
                isDefault = saved.isDefault || saved.id == appSettings.defaultPrinterId,
                status = if (saved.id == connectedId) PrinterStatus.CONNECTED else PrinterStatus.DISCONNECTED
            )
        }

        (wifiList + usbList + btList).forEach { live ->
            val existing = merged[live.id]
            merged[live.id] = live.copy(
                isSaved = existing?.isSaved ?: false,
                isDefault = existing?.isDefault ?: (live.id == appSettings.defaultPrinterId),
                status = if (live.id == connectedId) PrinterStatus.CONNECTED else live.status
            )
        }

        merged.values.sortedWith(
            compareByDescending<DiscoveredPrinter> { it.status == PrinterStatus.CONNECTED }
                .thenByDescending { it.isDefault }
                .thenByDescending { it.isHpPrinter }
                .thenByDescending { it.status == PrinterStatus.AVAILABLE }
                .thenBy { it.name.lowercase() }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activePrinter: StateFlow<DiscoveredPrinter?> = combine(allPrinters, _connectedPrinterId) { list, connId ->
        list.firstOrNull { it.id == connId }
            ?: list.firstOrNull { it.isDefault && it.status != PrinterStatus.OFFLINE }
            ?: list.firstOrNull { it.status == PrinterStatus.AVAILABLE }
            ?: list.firstOrNull { it.isDefault }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        usbEngine.register()
        bluetoothEngine.register()
        refreshFiles()
        refreshStorageUsage()
        viewModelScope.launch {
            val s = repository.settings.first()
            if (s.autoDiscoverOnLaunch) {
                refreshPrinters()
            }
        }
        // Sync live USB print engine progress/completion back to the active Auto Print order in Room
        viewModelScope.launch {
            livePrintState.collect { printState ->
                val orderId = _activeAutoPrintOrderId.value ?: return@collect
                val existing = repository.getAutoPrintOrderById(orderId) ?: return@collect
                when (printState.phase) {
                    PrintPhase.PREPARING, PrintPhase.CONNECTING, PrintPhase.TRANSMITTING, PrintPhase.PRINTING_ON_DEVICE -> {
                        val pctSuffix = printState.progressPercent?.let { " ($it%)" } ?: ""
                        repository.updateAutoPrintOrderState(
                            id = orderId,
                            paymentConfirmed = true,
                            status = "PRINTING",
                            detail = "${printState.statusMessage}$pctSuffix",
                            printerName = printState.printer?.name ?: existing.printerName,
                            processedPdfPath = existing.processedPdfPath
                        )
                    }
                    PrintPhase.SENT_TO_PRINTER,
                    PrintPhase.COMPLETED -> {
                        repository.updateAutoPrintOrderState(
                            id = orderId,
                            paymentConfirmed = true,
                            status = "COMPLETED",
                            detail = printState.statusMessage.ifBlank {
                                if (printState.phase == PrintPhase.COMPLETED) "Physical printing completed"
                                else "100% transmitted to USB printer"
                            },
                            printerName = printState.printer?.name ?: existing.printerName,
                            processedPdfPath = existing.processedPdfPath,
                            completedAtMs = System.currentTimeMillis()
                        )
                        _activeAutoPrintOrderId.value = null
                    }
                    PrintPhase.FAILED -> {
                        repository.updateAutoPrintOrderState(
                            id = orderId,
                            paymentConfirmed = true,
                            status = "FAILED",
                            detail = printState.errorReason ?: printState.statusMessage,
                            printerName = printState.printer?.name ?: existing.printerName,
                            processedPdfPath = existing.processedPdfPath,
                            completedAtMs = System.currentTimeMillis()
                        )
                        _activeAutoPrintOrderId.value = null
                    }
                    PrintPhase.CANCELLED -> {
                        repository.updateAutoPrintOrderState(
                            id = orderId,
                            paymentConfirmed = true,
                            status = "FAILED",
                            detail = "USB print cancelled by owner",
                            printerName = printState.printer?.name ?: existing.printerName,
                            processedPdfPath = existing.processedPdfPath,
                            completedAtMs = System.currentTimeMillis()
                        )
                        _activeAutoPrintOrderId.value = null
                    }
                    PrintPhase.IDLE -> {}
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        autoPrintServer.stop()
        networkDiscovery.stopDiscovery()
        bluetoothEngine.unregister()
        usbEngine.unregister()
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun consumeMessage() {
        _snackbarMessage.value = null
    }

    fun refreshPrinters() {
        usbEngine.scanUsbPrinters()
        networkDiscovery.startDiscovery()
        bluetoothEngine.refreshPairedPrinters()
        if (bluetoothEngine.hasScanPermission() && bluetoothEngine.isBluetoothEnabled()) {
            bluetoothEngine.startDiscovery()
        }
    }

    fun startBluetoothDiscovery() {
        if (!bluetoothEngine.isBluetoothEnabled()) {
            showMessage("Turn ON Bluetooth in Android Settings to scan Bluetooth printers.")
            return
        }
        if (!bluetoothEngine.hasScanPermission()) {
            showMessage("Grant 'Nearby devices' Bluetooth permission to scan Bluetooth printers.")
            return
        }
        bluetoothEngine.refreshPairedPrinters()
        bluetoothEngine.startDiscovery()
        showMessage("Scanning paired & nearby Bluetooth (SPP & BLE) printers...")
    }

    fun stopDiscovery() {
        networkDiscovery.stopDiscovery()
        bluetoothEngine.stopDiscovery()
    }

    fun diagnosePrinter(
        printer: DiscoveredPrinter,
        onResult: (com.example.printing.PrinterDiagnosticsEngine.DiagnosticReport) -> Unit
    ) {
        viewModelScope.launch {
            val report = diagnosticsEngine.diagnosePrinter(printer)
            onResult(report)
        }
    }

    fun probeManualIp(ip: String, port: Int? = null, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val res = networkDiscovery.probeManualIp(ip, port)
            res.fold(
                onSuccess = { printer ->
                    repository.savePrinter(printer.copy(isSaved = true))
                    _connectedPrinterId.value = printer.id
                    showMessage("Connected to ${printer.name} (${printer.ipAddress})")
                    onDone(true)
                },
                onFailure = { err ->
                    showMessage(err.message ?: "No printer found at $ip")
                    onDone(false)
                }
            )
        }
    }

    fun connectPrinter(printer: DiscoveredPrinter) {
        viewModelScope.launch {
            when (printer.connectionType) {
                ConnectionType.USB_OTG -> {
                    val res = usbEngine.connect(printer)
                    res.fold(
                        onSuccess = { msg ->
                            _connectedPrinterId.value = printer.id
                            repository.savePrinter(printer.copy(isSaved = true))
                            showMessage(msg)
                        },
                        onFailure = { err ->
                            showMessage(err.message ?: "Unable to connect USB printer")
                        }
                    )
                }

                ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> {
                    val res = bluetoothEngine.connect(printer)
                    res.fold(
                        onSuccess = { msg ->
                            _connectedPrinterId.value = printer.id
                            repository.savePrinter(printer.copy(isSaved = true))
                            showMessage(msg)
                        },
                        onFailure = { err ->
                            showMessage(err.message ?: "Unable to connect Bluetooth printer")
                        }
                    )
                }

                else -> {
                    // Verify real reachability over Wi-Fi-bound IPP/IPPS, Raw 9100, LPR 515, or WSD
                    val probeResult = if (printer.ipAddress.isNotBlank()) {
                        networkDiscovery.probeManualIp(printer.ipAddress, printer.port)
                    } else {
                        Result.failure(IllegalStateException("Missing printer IP address"))
                    }
                    probeResult.fold(
                        onSuccess = { verified ->
                            _connectedPrinterId.value = verified.id
                            repository.savePrinter(verified.copy(isSaved = true, isDefault = printer.isDefault))
                            showMessage("Connected directly to ${verified.name} (${verified.protocol.label})")
                        },
                        onFailure = { err ->
                            showMessage(err.message ?: "Printer unreachable on local Wi-Fi")
                        }
                    )
                }
            }
        }
    }

    fun disconnectPrinter(printer: DiscoveredPrinter) {
        when (printer.connectionType) {
            ConnectionType.USB_OTG -> usbEngine.disconnect()
            ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> bluetoothEngine.disconnect()
            else -> {}
        }
        if (_connectedPrinterId.value == printer.id) {
            _connectedPrinterId.value = null
        }
        showMessage("Disconnected from ${printer.name}")
    }

    fun setDefaultPrinter(printer: DiscoveredPrinter) {
        viewModelScope.launch {
            repository.savePrinter(printer.copy(isSaved = true, isDefault = true))
            repository.setDefaultPrinter(printer.id)
            showMessage("${printer.name} set as default printer")
        }
    }

    fun removeSavedPrinter(printer: DiscoveredPrinter) {
        viewModelScope.launch {
            if (_connectedPrinterId.value == printer.id) _connectedPrinterId.value = null
            repository.removeSavedPrinter(printer.id)
            showMessage("Removed ${printer.name}")
        }
    }

    fun printTestPage(printer: DiscoveredPrinter, onNavigateLivePrint: () -> Unit) {
        viewModelScope.launch {
            val testFile = withContext(Dispatchers.IO) {
                PrintDocumentFormatter.generatePrinterTestPage(getApplication(), printer)
            }
            printEngine.startPrintJob(
                printer = printer,
                file = testFile,
                documentName = "EasyPrint_Test_Page.pdf",
                mimeType = "application/pdf",
                options = PrintJobOptions(),
                timeoutSeconds = settings.value.wifiIppTimeoutSeconds
            )
            onNavigateLivePrint()
        }
    }

    fun startDirectPrint(
        printer: DiscoveredPrinter,
        file: File,
        documentName: String = file.name,
        mimeType: String = repository.guessMimeType(file.name),
        options: PrintJobOptions,
        onNavigateLivePrint: () -> Unit
    ) {
        val started = printEngine.startPrintJob(
            printer = printer,
            file = file,
            documentName = documentName,
            mimeType = mimeType,
            options = options,
            timeoutSeconds = settings.value.wifiIppTimeoutSeconds
        )
        if (started) {
            onNavigateLivePrint()
        } else {
            showMessage("Print job is already in progress — duplicate submission prevented.")
            onNavigateLivePrint()
        }
    }

    fun queueFileForDirectPrint(file: File) {
        _pendingDirectPrintFile.value = file
    }

    fun consumePendingDirectPrintFile(): File? {
        val f = _pendingDirectPrintFile.value
        _pendingDirectPrintFile.value = null
        return f
    }

    fun handleIncomingShareUri(uri: Uri, onAutoPrintStarted: () -> Unit, onReadyForDirectPrint: () -> Unit) {
        viewModelScope.launch {
            val imported = repository.importUriToWorkspace(uri, "Documents", "shared_doc")
            imported.onSuccess { file ->
                val currentSettings = settings.value
                val defaultPrinter = activePrinter.value
                if (currentSettings.autoPrintEnabled && defaultPrinter != null) {
                    val opts = PrintJobOptions(
                        copies = currentSettings.defaultCopies,
                        paperSize = currentSettings.defaultPaperSize,
                        quality = currentSettings.defaultQuality,
                        colorMode = currentSettings.defaultColorMode
                    )
                    startDirectPrint(defaultPrinter, file, file.name, repository.guessMimeType(file.name), opts, onAutoPrintStarted)
                } else {
                    _pendingDirectPrintFile.value = file
                    onReadyForDirectPrint()
                }
                refreshFiles()
            }.onFailure {
                showMessage("Unable to open shared file: ${it.message}")
            }
        }
    }

    fun reprintHistoryJob(job: PrintJobEntity, onNavigateLivePrint: () -> Unit) {
        val file = File(job.filePath)
        if (!file.exists()) {
            showMessage("Original file no longer exists on device.")
            return
        }
        val targetPrinter = allPrinters.value.firstOrNull { it.id == job.printerId } ?: activePrinter.value
        if (targetPrinter == null) {
            showMessage("Connect or select a printer first to reprint.")
            return
        }
        val opts = PrintJobOptions(
            copies = job.copies.coerceIn(1, 99),
            paperSize = settings.value.defaultPaperSize,
            quality = settings.value.defaultQuality,
            colorMode = settings.value.defaultColorMode,
            orientation = settings.value.defaultOrientation
        )
        startDirectPrint(targetPrinter, file, job.documentName, job.mimeType, opts, onNavigateLivePrint)
    }

    fun deleteHistoryJob(id: Long) {
        viewModelScope.launch { repository.deletePrintJob(id) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearPrintHistory()
            showMessage("Print history cleared")
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { repository.updateSettings(transform) }
    }

    fun selectTheme(preset: AppThemePreset) {
        if (settings.value.themePreset == preset) return
        viewModelScope.launch {
            repository.updateSettings { it.copy(themePreset = preset) }
            showMessage("${preset.displayName} applied")
        }
    }

    fun openFolder(folder: File) {
        _currentFolder.value = folder
        refreshFiles()
    }

    fun navigateUpFolder(): Boolean {
        val current = _currentFolder.value
        val root = repository.workspaceRoot
        if (current.absolutePath == root.absolutePath) return false
        val parent = current.parentFile ?: root
        _currentFolder.value = if (parent.absolutePath.startsWith(root.absolutePath)) parent else root
        refreshFiles()
        return true
    }

    fun refreshFiles() {
        viewModelScope.launch {
            _folderFiles.value = repository.listFilesIn(_currentFolder.value)
            refreshStorageUsage()
        }
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            repository.createFolder(_currentFolder.value, name).fold(
                onSuccess = {
                    showMessage("Created folder '${it.name}'")
                    refreshFiles()
                },
                onFailure = { showMessage(it.message ?: "Could not create folder") }
            )
        }
    }

    fun renameFile(file: File, newName: String) {
        viewModelScope.launch {
            repository.renameFile(file, newName).fold(
                onSuccess = {
                    showMessage("Renamed to '${it.name}'")
                    refreshFiles()
                },
                onFailure = { showMessage(it.message ?: "Rename failed") }
            )
        }
    }

    fun deleteFile(file: File) {
        viewModelScope.launch {
            if (repository.deleteFile(file)) {
                showMessage("Deleted '${file.name}'")
                refreshFiles()
            } else {
                showMessage("Could not delete '${file.name}'")
            }
        }
    }

    fun importFileToCurrentFolder(uri: Uri) {
        viewModelScope.launch {
            val relPath = _currentFolder.value.relativeTo(repository.workspaceRoot).path.ifBlank { "Documents" }
            repository.importUriToWorkspace(uri, relPath, "import").fold(
                onSuccess = {
                    showMessage("Saved '${it.name}' to EasyPrint/$relPath")
                    refreshFiles()
                },
                onFailure = { showMessage("Import failed: ${it.message}") }
            )
        }
    }

    fun shareFile(file: File) {
        runCatching {
            val app = getApplication<Application>()
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = repository.guessMimeType(file.name)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(Intent.createChooser(intent, "Share ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            showMessage("Share error: ${it.message}")
        }
    }

    fun refreshStorageUsage() {
        viewModelScope.launch {
            _storageUsage.value = repository.computeStorageUsageBytes()
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val freed = repository.clearAppCache()
            refreshStorageUsage()
            showMessage("Cleared ${formatBytes(freed)} temporary cache")
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format("%.2f MB", mb)
    }

    // ==================== AUTO PRINT FEATURE METHODS ====================

    fun saveAutoPrintShopName(rawName: String, onSaved: () -> Unit = {}) {
        val clean = rawName.trim().replace(Regex("[\\r\\n\\u0000]"), "")
        if (clean.isBlank()) {
            showMessage("Please enter your shop name to continue.")
            return
        }
        viewModelScope.launch {
            repository.updateSettings { it.copy(autoPrintShopName = clean) }
            repository.settings.first { it.autoPrintShopName.trim() == clean }
            autoPrintServer.start(regenerateToken = true, shopNameOverride = clean)
            showMessage("Shop '$clean' saved — Auto Print QR is ready!")
            onSaved()
        }
    }

    fun startAutoPrintServer(regenerateToken: Boolean = false) {
        autoPrintServer.start(regenerateToken)
    }

    fun stopAutoPrintServer() {
        autoPrintServer.stop()
        showMessage("Auto Print local server stopped")
    }

    fun refreshAutoPrintServerIp() {
        autoPrintServer.refreshNetworkIp()
    }

    fun confirmCounterPaymentAndPrintUsb(
        order: AutoPrintOrderEntity,
        onNavigateLivePrint: () -> Unit
    ) {
        viewModelScope.launch {
            // Refresh USB printers first to detect attached OTG printer
            val usbList = usbEngine.scanUsbPrinters()
            val usbPrinter = allPrinters.value.firstOrNull {
                it.connectionType == ConnectionType.USB_OTG && it.status == PrinterStatus.CONNECTED
            } ?: usbList.firstOrNull()
                ?: allPrinters.value.firstOrNull { it.connectionType == ConnectionType.USB_OTG }

            if (usbPrinter == null) {
                repository.updateAutoPrintOrderState(
                    id = order.id,
                    paymentConfirmed = true,
                    status = "QUEUED_USB",
                    detail = "Counter payment confirmed — attach USB OTG printer and tap Print USB"
                )
                showMessage("Payment confirmed! Attach your USB OTG printer in Printers to send ${order.orderCode}.")
                return@launch
            }

            if (!usbEngine.hasPermission(usbPrinter)) {
                usbEngine.requestUsbPermission(usbPrinter)
                repository.updateAutoPrintOrderState(
                    id = order.id,
                    paymentConfirmed = true,
                    status = "QUEUED_USB",
                    detail = "Approve Android USB Host permission dialog, then tap Print USB"
                )
                showMessage("Approve the Android USB permission dialog for ${usbPrinter.name}, then tap Print USB.")
                return@launch
            }

            repository.updateAutoPrintOrderState(
                id = order.id,
                paymentConfirmed = true,
                status = "QUEUED_USB",
                detail = "Preparing ${order.printType} document for ${usbPrinter.name}...",
                printerName = usbPrinter.name
            )

            val processedResult = AutoPrintDocumentProcessor.buildPrintReadyPdf(
                order = order,
                outputDir = repository.autoPrintOrdersDir
            )
            processedResult.fold(
                onSuccess = { pdfFile ->
                    repository.updateAutoPrintOrderState(
                        id = order.id,
                        paymentConfirmed = true,
                        status = "PRINTING",
                        detail = "Sending to USB printer ${usbPrinter.name}...",
                        printerName = usbPrinter.name,
                        processedPdfPath = pdfFile.absolutePath
                    )
                    _activeAutoPrintOrderId.value = order.id
                    val opts = PrintJobOptions(
                        copies = order.copies.coerceIn(1, 50),
                        paperSize = PaperSize.A4,
                        quality = settings.value.defaultQuality,
                        colorMode = if (order.colorMode.equals("COLOR", ignoreCase = true)) ColorMode.COLOR else ColorMode.GRAYSCALE
                    )
                    printEngine.startPrintJob(
                        printer = usbPrinter,
                        file = pdfFile,
                        documentName = "${order.orderCode}_${order.originalFileName}",
                        mimeType = "application/pdf",
                        options = opts,
                        timeoutSeconds = settings.value.wifiIppTimeoutSeconds
                    )
                    onNavigateLivePrint()
                },
                onFailure = { err ->
                    repository.updateAutoPrintOrderState(
                        id = order.id,
                        paymentConfirmed = true,
                        status = "FAILED",
                        detail = "Document preparation failed: ${err.message}",
                        printerName = usbPrinter.name,
                        completedAtMs = System.currentTimeMillis()
                    )
                    showMessage("Failed to prepare document: ${err.message}")
                }
            )
        }
    }

    fun rejectAutoPrintOrder(order: AutoPrintOrderEntity) {
        viewModelScope.launch {
            repository.updateAutoPrintOrderState(
                id = order.id,
                paymentConfirmed = order.paymentConfirmed,
                status = "REJECTED",
                detail = "Cancelled at counter by owner",
                printerName = order.printerName,
                processedPdfPath = order.processedPdfPath,
                completedAtMs = System.currentTimeMillis()
            )
            showMessage("Order ${order.orderCode} cancelled")
        }
    }

    fun deleteAutoPrintOrder(order: AutoPrintOrderEntity) {
        viewModelScope.launch {
            repository.deleteAutoPrintOrder(order.id)
        }
    }

    fun clearAutoPrintHistory() {
        viewModelScope.launch {
            repository.clearCompletedAutoPrintOrders()
            showMessage("Cleared completed Auto Print order history")
        }
    }
}
