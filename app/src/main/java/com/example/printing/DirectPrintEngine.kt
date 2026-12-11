package com.example.printing

import android.content.Context
import com.example.data.local.PrintJobEntity
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.LivePrintState
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintPhase
import com.example.data.model.PrinterLanguage
import com.example.data.model.PrinterProtocol
import com.example.data.repository.EasyPrintRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Unified Native Direct Printing & Connection Recovery Engine for EASY PRINT.
 *
 * Connects all independent hardware/protocol modules through one unified interface:
 * 1. Wi-Fi & Wi-Fi Direct IPP / IPP Everywhere / IPPS (TLS) via WifiNetworkBinder + NetworkProtocolEngine
 *    - Automatic HP Smart Tank 580-590 capability pre-probe & raster language negotiation (PWG Raster / URF / PCLm / JPEG)
 *    - Automatic recovery on 0x040A (format fallback) & 0x040B (minimal attributes) & HTTP/HTTPS fallback
 *    - Genuine physical completion polling via IPP Get-Job-Attributes + Cancel-Job
 * 2. Wi-Fi Raw AppSocket / JetDirect (Port 9100) via WifiNetworkBinder
 * 3. Wi-Fi LPR / LPD (RFC 1179, Port 515) via NetworkProtocolEngine
 * 4. Wi-Fi WSD (WS-Print SOAP) via NetworkProtocolEngine
 * 5. USB OTG Host Direct Printing (Standard Printer Class + IPP-over-USB) via UsbPrinterEngine
 * 6. Bluetooth Direct Printing (Classic SPP RFCOMM + BLE GATT) via BluetoothPrinterEngine
 *
 * Truthfulness Guarantee:
 * - NEVER fakes printing or fabricates physical completion.
 * - PrintPhase.COMPLETED is entered ONLY when IPP Get-Job-Attributes confirms job-state = completed.
 * - Protocols without paper-exit confirmation enter PrintPhase.SENT_TO_PRINTER upon 100% real transfer.
 */
class DirectPrintEngine(
    private val context: Context,
    private val repository: EasyPrintRepository,
    private val usbEngine: UsbPrinterEngine,
    private val scope: CoroutineScope,
    private val wifiBinder: WifiNetworkBinder = WifiNetworkBinder(context),
    private val protocolEngine: NetworkProtocolEngine = NetworkProtocolEngine(wifiBinder),
    private val bluetoothEngine: BluetoothPrinterEngine = BluetoothPrinterEngine(context),
    private val notificationsEnabledProvider: () -> Boolean = { true }
) {
    companion object {
        private const val DUPLICATE_WINDOW_MS = 2500L

        fun shouldBlockDuplicate(
            currentPhase: PrintPhase,
            lastFingerprint: String?,
            newFingerprint: String,
            elapsedMs: Long,
            forceRetry: Boolean
        ): Boolean {
            if (forceRetry) return false
            if (currentPhase in listOf(PrintPhase.PREPARING, PrintPhase.CONNECTING, PrintPhase.TRANSMITTING)) {
                return true
            }
            return lastFingerprint == newFingerprint && elapsedMs in 0..DUPLICATE_WINDOW_MS
        }
    }

    private data class SubmissionStamp(val fingerprint: String, val timestampMs: Long)

    private val requestIdCounter = AtomicInteger(100)
    private val lastSubmission = AtomicReference<SubmissionStamp?>(null)
    private var activePrintJob: Job? = null

    private val _livePrintState = MutableStateFlow(LivePrintState())
    val livePrintState: StateFlow<LivePrintState> = _livePrintState.asStateFlow()

    fun startPrintJob(
        printer: DiscoveredPrinter,
        file: File,
        documentName: String,
        mimeType: String,
        options: PrintJobOptions,
        timeoutSeconds: Int = 15,
        forceRetry: Boolean = false
    ): Boolean {
        val now = System.currentTimeMillis()
        val fingerprint = "${printer.id}|${file.absolutePath}|${options.copies}|${options.pageRangeText}|${options.colorMode.name}"
        val prev = lastSubmission.get()
        val elapsed = if (prev != null) now - prev.timestampMs else Long.MAX_VALUE

        if (shouldBlockDuplicate(_livePrintState.value.phase, prev?.fingerprint, fingerprint, elapsed, forceRetry)) {
            return false
        }
        lastSubmission.set(SubmissionStamp(fingerprint, now))

        activePrintJob?.cancel()
        val initialPages = PrintDocumentFormatter.countDocumentPages(file, mimeType)
        val initialImpressions = (initialPages * options.copies).coerceAtLeast(1)
        val initialDriver = UniversalPrinterDrivers.selectBestDriverAndLanguage(printer, mimeType, options)

        _livePrintState.value = LivePrintState(
            jobId = 0L,
            printer = printer,
            documentName = documentName,
            filePath = file.absolutePath,
            mimeType = mimeType,
            phase = PrintPhase.PREPARING,
            progressPercent = 0,
            isTelemetryPhysical = false,
            isPhysicalCompletionConfirmed = false,
            completedPages = 0,
            totalPages = initialPages,
            copies = options.copies,
            totalImpressions = initialImpressions,
            statusMessage = "Analyzing capabilities & selecting ${initialDriver.driverName}...",
            connectionStatusLabel = "Initializing ${printer.connectionType.label}",
            activeDriverName = initialDriver.driverName,
            activeLanguageLabel = initialDriver.preferredLanguage.label,
            activeProtocolLabel = printer.protocol.label,
            startedAtMs = now,
            options = options
        )

        activePrintJob = scope.launch(Dispatchers.IO) {
            val dbJobId = repository.recordPrintJob(
                PrintJobEntity(
                    documentName = documentName,
                    filePath = file.absolutePath,
                    mimeType = mimeType,
                    printerId = printer.id,
                    printerName = printer.name,
                    connectionType = printer.connectionType.label,
                    pages = initialPages,
                    completedPages = 0,
                    copies = options.copies,
                    paperSize = options.paperSize.label,
                    colorMode = options.colorMode.label,
                    status = "PENDING",
                    statusDetail = "Preparing with ${initialDriver.preferredLanguage.label}",
                    createdAtMs = now
                )
            )
            _livePrintState.update { it.copy(jobId = dbJobId) }

            val tempFiles = mutableListOf<File>()
            try {
                // Step 1: Resolve live network endpoint & capabilities on Wi-Fi / Wi-Fi Direct before rendering
                // so HP Smart Tank 580-590 (192.168.223.1) gets real Wi-Fi-bound IPP/IPPS protocol & supported formats!
                val resolvedPrinter = if (isNetworkPrinter(printer)) {
                    _livePrintState.update {
                        it.copy(
                            phase = PrintPhase.CONNECTING,
                            connectionStatusLabel = "Binding local Wi-Fi route to ${printer.ipAddress}...",
                            statusMessage = "Verifying live endpoint & supported printer languages on ${printer.ipAddress}..."
                        )
                    }
                    resolveLiveNetworkPrinter(printer)
                } else {
                    printer
                }

                val driver = UniversalPrinterDrivers.selectBestDriverAndLanguage(resolvedPrinter, mimeType, options)
                if (driver.limitationNote.isNotBlank() && resolvedPrinter.supportedFormats.isEmpty()) {
                    error("Driver incompatibility: ${driver.limitationNote}")
                }

                _livePrintState.update {
                    it.copy(
                        printer = resolvedPrinter,
                        activeDriverName = driver.driverName,
                        activeLanguageLabel = driver.preferredLanguage.label,
                        activeProtocolLabel = resolvedPrinter.protocol.label,
                        statusMessage = "Rendering document to ${driver.preferredLanguage.label} (${driver.preferredDpi} DPI)..."
                    )
                }

                val payload = PrintDocumentFormatter.preparePayloadForLanguage(
                    context = context,
                    sourceFile = file,
                    sourceMime = mimeType,
                    language = driver.preferredLanguage,
                    driverName = driver.driverName,
                    dpi = driver.preferredDpi,
                    thermalWidthPx = driver.thermalPaperWidthPx,
                    options = options
                )
                if (payload.isTemporary) tempFiles.add(payload.file)

                val totalPages = payload.pageCount
                val totalImpressions = (totalPages * options.copies).coerceAtLeast(1)
                val totalBytes = payload.file.length().coerceAtLeast(1L)

                _livePrintState.update {
                    it.copy(
                        phase = PrintPhase.CONNECTING,
                        totalPages = totalPages,
                        totalImpressions = totalImpressions,
                        totalBytes = totalBytes,
                        connectionStatusLabel = "Connecting via ${resolvedPrinter.connectionType.label} (${resolvedPrinter.protocol.label})",
                        statusMessage = "Connecting directly to ${resolvedPrinter.name}..."
                    )
                }
                repository.updatePrintJob(dbJobId, "PRINTING", 0, "Connecting via ${resolvedPrinter.protocol.label}")

                when (resolvedPrinter.connectionType) {
                    ConnectionType.USB_OTG -> {
                        executeUsbPrint(dbJobId, resolvedPrinter, payload, documentName, options, now)
                    }
                    ConnectionType.BLUETOOTH_SPP,
                    ConnectionType.BLUETOOTH_BLE -> {
                        executeBluetoothPrint(dbJobId, resolvedPrinter, payload, options.copies, now)
                    }
                    ConnectionType.RAW_SOCKET -> {
                        executeRawSocketPrint(dbJobId, resolvedPrinter, payload.file, options.copies, now, timeoutSeconds)
                    }
                    ConnectionType.WIFI_LPR -> {
                        executeLprPrint(dbJobId, resolvedPrinter, payload.file, documentName, options.copies, now, timeoutSeconds)
                    }
                    ConnectionType.WIFI_WSD -> {
                        executeWsdPrint(dbJobId, resolvedPrinter, payload, documentName, options.copies, now, timeoutSeconds)
                    }
                    ConnectionType.WIFI_IPP,
                    ConnectionType.WIFI_DIRECT -> {
                        when (resolvedPrinter.protocol) {
                            PrinterProtocol.RAW_9100 ->
                                executeRawSocketPrint(dbJobId, resolvedPrinter, payload.file, options.copies, now, timeoutSeconds)
                            PrinterProtocol.LPR_515 ->
                                executeLprPrint(dbJobId, resolvedPrinter, payload.file, documentName, options.copies, now, timeoutSeconds)
                            PrinterProtocol.WSD ->
                                executeWsdPrint(dbJobId, resolvedPrinter, payload, documentName, options.copies, now, timeoutSeconds)
                            else ->
                                executeIppWithFormatRecovery(
                                    dbJobId = dbJobId,
                                    printer = resolvedPrinter,
                                    sourceFile = file,
                                    sourceMime = mimeType,
                                    initialPayload = payload,
                                    driver = driver,
                                    docName = documentName,
                                    options = options,
                                    startedMs = now,
                                    timeoutSeconds = timeoutSeconds,
                                    tempFiles = tempFiles
                                )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                handleCancelled(dbJobId)
                throw ce
            } catch (e: Exception) {
                if (e.message?.contains("CANCELLED_BY_USER") == true || !coroutineContext.isActive) {
                    handleCancelled(dbJobId)
                    return@launch
                }
                val msg = e.message ?: "Unexpected printer communication error"
                val (diagSummary, diagFixes) = PrinterDiagnosticsEngine.classifyPrintError(msg, _livePrintState.value.printer ?: printer)
                val isPaper = msg.contains("PAPER_EMPTY", true) || msg.contains("media-empty", true)
                val isOffline = msg.contains("failed to connect", true) ||
                    msg.contains("unreachable", true) ||
                    msg.contains("timed out", true) ||
                    msg.contains("disconnected", true) ||
                    msg.contains("responded", true)
                val headline = when {
                    isPaper -> "Paper unavailable in printer tray"
                    isOffline -> "Printer offline or unreachable"
                    else -> "Printing failed"
                }
                _livePrintState.update {
                    it.copy(
                        phase = PrintPhase.FAILED,
                        connectionStatusLabel = "Connection Failed",
                        statusMessage = headline,
                        errorReason = msg,
                        diagnosticSummary = diagSummary,
                        diagnosticFixes = diagFixes,
                        isPaperUnavailable = isPaper,
                        isPrinterOffline = isOffline,
                        completedAtMs = System.currentTimeMillis()
                    )
                }
                repository.updatePrintJob(dbJobId, "FAILED", _livePrintState.value.completedPages, msg)
                PrintNotificationHelper.notifyJobStatus(
                    context = context,
                    enabled = notificationsEnabledProvider(),
                    jobId = dbJobId,
                    title = "$headline — ${printer.name}",
                    message = "$documentName: $msg",
                    isError = true
                )
            } finally {
                tempFiles.forEach { runCatching { it.delete() } }
            }
        }
        return true
    }

    /**
     * Live Wi-Fi-bound pre-flight endpoint & capability resolver.
     * Fixes HP Smart Tank 580-590 Wi-Fi Direct (192.168.223.1) by:
     * 1. Routing over WifiNetworkBinder (TRANSPORT_WIFI) instead of Cellular.
     * 2. Discovering whether the printer responds on HTTP IPP (631/80), HTTPS IPPS (631/443), Raw (9100), LPR (515), or WSD (3911).
     * 3. Reading live `document-format-supported` and `printer-state-reasons` (paper empty / cover open / jam).
     */
    private suspend fun resolveLiveNetworkPrinter(printer: DiscoveredPrinter): DiscoveredPrinter {
        val ip = printer.ipAddress.trim()
        if (ip.isBlank()) error("Printer IP address is missing. Re-discover printer in Printer Manager.")

        val candidateEndpoints = buildList {
            val cleanPath = if (printer.resourcePath.startsWith("/")) printer.resourcePath else "/${printer.resourcePath.ifBlank { "ipp/print" }}"
            val initialTls = printer.protocol == PrinterProtocol.IPPS || printer.port == 443
            if (printer.protocol in listOf(PrinterProtocol.IPP_EVERYWHERE, PrinterProtocol.IPP_1_1, PrinterProtocol.IPPS)) {
                add(Triple(printer.port, cleanPath, initialTls))
                add(Triple(printer.port, cleanPath, !initialTls))
            }
            add(Triple(631, "/ipp/print", false))
            add(Triple(631, "/ipp/print", true))
            add(Triple(443, "/ipp/print", true))
            add(Triple(631, "/ipp", false))
            add(Triple(80, "/ipp/print", false))
        }.distinct()

        for ((port, path, useTls) in candidateEndpoints) {
            if (!wifiBinder.isPortReachable(ip, port, timeoutMs = 1800)) continue
            val ipp = protocolEngine.queryIppAttributes(ip, port, path, useTls = useTls, timeoutSec = 5)
            if (ipp != null) {
                val reasons = ipp.getStrings("printer-state-reasons")
                if (reasons.any { it.contains("media-empty", true) }) {
                    error("PAPER_EMPTY: Printer tray reports paper unavailable (${reasons.joinToString()})")
                }
                if (reasons.any { it.contains("door-open", true) || it.contains("cover-open", true) }) {
                    error("Printer cover or door is open. Close it and retry.")
                }
                if (reasons.any { it.contains("media-jam", true) }) {
                    error("Printer reports a paper jam. Clear paper path and retry.")
                }
                val formats = ipp.getStrings("document-format-supported").ifEmpty { printer.supportedFormats }
                val media = ipp.getStrings("media-supported").ifEmpty { printer.supportedMediaSizes }
                val resolvedProtocol = when {
                    useTls -> PrinterProtocol.IPPS
                    formats.any { it.contains("pdf", true) || it.contains("pwg-raster", true) || it.contains("urf", true) || it.contains("pclm", true) } ->
                        PrinterProtocol.IPP_EVERYWHERE
                    else -> PrinterProtocol.IPP_1_1
                }
                return printer.copy(
                    port = port,
                    resourcePath = path,
                    protocol = resolvedProtocol,
                    supportedFormats = formats,
                    supportedMediaSizes = media,
                    supportsColor = ipp.getBoolean("color-supported") ?: printer.supportsColor,
                    supportsDuplex = ipp.getStrings("sides-supported").any { it.contains("two-sided") } || printer.supportsDuplex
                )
            }
        }

        // If IPP did not answer, check Raw 9100, LPR 515, or WSD 3911 over Wi-Fi-bound sockets!
        if (wifiBinder.isPortReachable(ip, 9100, timeoutMs = 2000)) {
            return printer.copy(port = 9100, protocol = PrinterProtocol.RAW_9100)
        }
        if (wifiBinder.isPortReachable(ip, 515, timeoutMs = 1800)) {
            return printer.copy(port = 515, resourcePath = "RAW", protocol = PrinterProtocol.LPR_515)
        }
        if (wifiBinder.isPortReachable(ip, 3911, timeoutMs = 1800)) {
            return printer.copy(port = 3911, protocol = PrinterProtocol.WSD)
        }

        // Honest, root-cause failure with real network telemetry
        val net = wifiBinder.inspectLocalNetwork()
        val extra = when {
            !net.hasWifiNetwork && !net.hasEthernetNetwork ->
                "Phone is not connected to Wi-Fi or Wi-Fi Direct (${net.activeTransportLabel})."
            ip.startsWith("192.168.223.") && net.localIpv4?.startsWith("192.168.223.") != true ->
                "Phone Wi-Fi IP is ${net.localIpv4 ?: "unknown"}, not on HP Wi-Fi Direct (192.168.223.x). Connect to DIRECT-xx Wi-Fi or re-discover printer on router."
            else ->
                "Phone IP: ${net.localIpv4 ?: "unknown"}, Gateway: ${net.gatewayIpv4 ?: "none"}. Verify printer power, IP, and Wi-Fi network."
        }
        error("No IPP (631), IPPS (443), Raw (9100), LPR (515), or WSD (3911) service responded at $ip. $extra")
    }

    /**
     * Submits via IPP / IPPS and automatically recovers if the printer rejects the format (0x040A)
     * by re-rendering into the driver's next compatible language (e.g., PWG Raster -> URF -> PCLm -> JPEG).
     */
    private suspend fun executeIppWithFormatRecovery(
        dbJobId: Long,
        printer: DiscoveredPrinter,
        sourceFile: File,
        sourceMime: String,
        initialPayload: PrintDocumentFormatter.PreparedPayload,
        driver: UniversalPrinterDrivers.DriverSelection,
        docName: String,
        options: PrintJobOptions,
        startedMs: Long,
        timeoutSeconds: Int,
        tempFiles: MutableList<File>
    ) {
        val candidateLanguages = (listOf(initialPayload.language) + driver.fallbackLanguages)
            .filter { it in listOf(PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.PCLM, PrinterLanguage.PDF, PrinterLanguage.JPEG, PrinterLanguage.PNG, PrinterLanguage.OCTET_STREAM) }
            .distinct()

        var lastResult: NetworkProtocolEngine.IppSubmitResult? = null
        var activePayload = initialPayload

        for ((attemptIdx, lang) in candidateLanguages.withIndex()) {
            if (attemptIdx > 0) {
                _livePrintState.update {
                    it.copy(
                        phase = PrintPhase.PREPARING,
                        activeLanguageLabel = lang.label,
                        statusMessage = "Printer rejected ${activePayload.language.label}; converting to ${lang.label}..."
                    )
                }
                activePayload = PrintDocumentFormatter.preparePayloadForLanguage(
                    context = context,
                    sourceFile = sourceFile,
                    sourceMime = sourceMime,
                    language = lang,
                    driverName = driver.driverName,
                    dpi = driver.preferredDpi,
                    thermalWidthPx = driver.thermalPaperWidthPx,
                    options = options
                )
                if (activePayload.isTemporary) tempFiles.add(activePayload.file)
            }

            _livePrintState.update {
                it.copy(
                    phase = PrintPhase.TRANSMITTING,
                    bytesSent = 0L,
                    totalBytes = activePayload.file.length().coerceAtLeast(1L),
                    progressPercent = 0,
                    isTelemetryPhysical = false,
                    connectionStatusLabel = "Connected via ${printer.protocol.label} (${printer.ipAddress}:${printer.port})",
                    activeLanguageLabel = activePayload.language.label,
                    statusMessage = "Sending ${activePayload.language.label} to ${printer.name}..."
                )
            }

            val jobContext = coroutineContext
            val submitResult = protocolEngine.submitIppDocument(
                printer = printer,
                payloadFile = activePayload.file,
                docName = docName,
                docMime = activePayload.mimeType,
                options = options,
                timeoutSec = timeoutSeconds,
                preferCreateJob = driver.preferCreateJobSendDoc,
                isCancelled = { !jobContext.isActive }
            ) { sent, total ->
                val pct = ((sent * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
                val eta = estimateRemainingSeconds(startedMs, sent, total)
                _livePrintState.update { s ->
                    s.copy(
                        bytesSent = sent,
                        totalBytes = total,
                        progressPercent = pct,
                        estimatedSecondsRemaining = eta,
                        statusMessage = "Sending ${activePayload.language.label} to ${printer.name} ($pct% transmitted)..."
                    )
                }
            }

            lastResult = submitResult
            if (submitResult.success) {
                val remoteJobId = submitResult.remoteJobId
                if (remoteJobId != null) {
                    val useTls = printer.protocol == PrinterProtocol.IPPS || printer.port == 443
                    val scheme = if (useTls) "https" else "http"
                    val ippScheme = if (useTls) "ipps" else "ipp"
                    val cleanPath = if (printer.resourcePath.startsWith("/")) printer.resourcePath else "/${printer.resourcePath}"
                    val httpUrl = "$scheme://${printer.ipAddress}:${printer.port}$cleanPath"
                    val ippUri = "$ippScheme://${printer.ipAddress}:${printer.port}$cleanPath"
                    val pollClient = wifiBinder.buildPrinterHttpClient(printer.ipAddress, connectTimeoutSec = 8, readTimeoutSec = 12)

                    _livePrintState.update {
                        it.copy(
                            ippJobId = remoteJobId,
                            phase = PrintPhase.PRINTING_ON_DEVICE,
                            progressPercent = null,
                            isTelemetryPhysical = true,
                            activeProtocolLabel = "${submitResult.usedScheme} (${submitResult.usedMethod})",
                            statusMessage = "Accepted by ${printer.name} (Job #$remoteJobId). Monitoring physical print progress..."
                        )
                    }
                    pollIppJobProgress(pollClient, httpUrl, ippUri, remoteJobId, dbJobId, printer, docName, activePayload.pageCount, options.copies, startedMs)
                } else {
                    markJobSentToPrinter(
                        dbJobId = dbJobId,
                        printer = printer,
                        docName = docName,
                        detail = "100% sent to ${printer.name} (${activePayload.language.label}). Printer accepted job without a trackable IPP Job ID."
                    )
                }
                return
            }

            // Only keep looping if printer explicitly reported 0x040A document-format-not-supported
            if (!submitResult.isFormatNotSupported) break
        }

        val failed = lastResult
        error("Printer rejected job: ${failed?.statusText ?: "unknown IPP error"} (code 0x${(failed?.statusCode ?: 0).toString(16).uppercase()})")
    }

    private suspend fun pollIppJobProgress(
        client: OkHttpClient,
        httpUrl: String,
        ippUri: String,
        remoteJobId: Int,
        dbJobId: Long,
        printer: DiscoveredPrinter,
        docName: String,
        totalPages: Int,
        copies: Int,
        startedMs: Long
    ) {
        val totalExpectedImpressions = (totalPages * copies).coerceAtLeast(1)
        var consecutiveErrors = 0
        val maxPolls = 180

        for (poll in 0 until maxPolls) {
            if (!coroutineContext.isActive) return
            delay(1000)
            if (!coroutineContext.isActive) return

            val reqBytes = IppCodec.buildGetJobAttributes(ippUri, remoteJobId, requestIdCounter.incrementAndGet())
            val req = Request.Builder()
                .url(httpUrl)
                .post(reqBytes.toRequestBody("application/ipp".toMediaType()))
                .header("Accept", "application/ipp")
                .build()

            val response = runCatching {
                client.newCall(req).execute().use { res ->
                    val raw = res.body?.bytes()
                    if (res.isSuccessful && raw != null && raw.size >= 8) IppCodec.parseResponse(raw) else null
                }
            }.getOrNull()

            if (response == null) {
                consecutiveErrors++
                if (consecutiveErrors >= 5) {
                    markJobSentToPrinter(
                        dbJobId = dbJobId,
                        printer = printer,
                        docName = docName,
                        detail = "Document transmitted 100% (Job #$remoteJobId), but live status polling lost connection. Check output tray."
                    )
                    return
                }
                continue
            }
            consecutiveErrors = 0

            val jobState = response.getInt("job-state")
            val impressionsDone = response.getInt("job-impressions-completed")
                ?: response.getInt("job-media-sheets-completed")
                ?: 0
            val reasons = response.getStrings("job-state-reasons")

            if (reasons.any { it.contains("media-empty", true) || it.contains("media-needed", true) }) {
                _livePrintState.update {
                    it.copy(
                        isPaperUnavailable = true,
                        statusMessage = "Printer paused: Paper unavailable. Load paper to resume."
                    )
                }
            }

            when (jobState) {
                IppCodec.JOB_STATE_COMPLETED -> {
                    markJobPhysicallyCompleted(
                        dbJobId = dbJobId,
                        printer = printer,
                        docName = docName,
                        totalImpressions = totalExpectedImpressions,
                        detail = "Physical printing confirmed completed by printer (IPP Job #$remoteJobId)"
                    )
                    return
                }
                IppCodec.JOB_STATE_CANCELED -> {
                    handleCancelled(dbJobId)
                    return
                }
                IppCodec.JOB_STATE_ABORTED -> {
                    error("Printer aborted Job #$remoteJobId (${reasons.joinToString().ifBlank { "device error" }})")
                }
                IppCodec.JOB_STATE_PENDING,
                IppCodec.JOB_STATE_PENDING_HELD,
                IppCodec.JOB_STATE_PROCESSING,
                IppCodec.JOB_STATE_PROCESSING_STOPPED -> {
                    val realPct = if (impressionsDone > 0) {
                        ((impressionsDone * 100) / totalExpectedImpressions).coerceIn(1, 99)
                    } else null
                    val eta = if (impressionsDone > 0) {
                        estimateRemainingSeconds(startedMs, impressionsDone.toLong(), totalExpectedImpressions.toLong())
                    } else null
                    val label = when (jobState) {
                        IppCodec.JOB_STATE_PENDING, IppCodec.JOB_STATE_PENDING_HELD -> "Queued on printer (Job #$remoteJobId)..."
                        IppCodec.JOB_STATE_PROCESSING_STOPPED -> "Paused on printer (${reasons.joinToString()})"
                        else -> if (impressionsDone > 0) {
                            "Printing $impressionsDone/$totalExpectedImpressions pages on printer..."
                        } else {
                            "Printer is warming up and processing Job #$remoteJobId..."
                        }
                    }
                    _livePrintState.update {
                        it.copy(
                            phase = PrintPhase.PRINTING_ON_DEVICE,
                            isTelemetryPhysical = true,
                            progressPercent = realPct,
                            completedPages = impressionsDone.coerceAtMost(totalExpectedImpressions),
                            totalImpressions = totalExpectedImpressions,
                            estimatedSecondsRemaining = eta,
                            statusMessage = label
                        )
                    }
                    repository.updatePrintJob(dbJobId, "PRINTING", impressionsDone.coerceAtMost(totalExpectedImpressions), label)
                }
                else -> {
                    if (response.statusCode == 0x0406) {
                        markJobSentToPrinter(
                            dbJobId = dbJobId,
                            printer = printer,
                            docName = docName,
                            detail = "Job #$remoteJobId finished leaving printer queue (verify output tray)."
                        )
                        return
                    }
                }
            }
        }
        markJobSentToPrinter(
            dbJobId = dbJobId,
            printer = printer,
            docName = docName,
            detail = "Document sent to printer (Job #$remoteJobId), but status polling timed out before final confirmation."
        )
    }

    private suspend fun executeRawSocketPrint(
        dbJobId: Long,
        printer: DiscoveredPrinter,
        payloadFile: File,
        copies: Int,
        startedMs: Long,
        timeoutSeconds: Int
    ) {
        _livePrintState.update {
            it.copy(
                phase = PrintPhase.TRANSMITTING,
                connectionStatusLabel = "Connected via Raw TCP (${printer.ipAddress}:${printer.port})",
                statusMessage = "Sending directly to ${printer.ipAddress}:${printer.port}..."
            )
        }
        protocolEngine.sendRawSocketJob(printer.ipAddress, printer.port, payloadFile, copies, timeoutSeconds) { sent, total, copyIdx ->
            val pct = ((sent * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
            _livePrintState.update {
                it.copy(
                    bytesSent = sent,
                    totalBytes = total,
                    progressPercent = pct,
                    estimatedSecondsRemaining = estimateRemainingSeconds(startedMs, sent, total),
                    statusMessage = "Sending copy ${copyIdx + 1}/$copies via Raw 9100 ($pct% transmitted)..."
                )
            }
        }
        markJobSentToPrinter(
            dbJobId = dbJobId,
            printer = printer,
            docName = _livePrintState.value.documentName,
            detail = "100% transmitted to ${printer.ipAddress}:${printer.port} via Raw Socket 9100. Check printer output tray."
        )
    }

    private suspend fun executeLprPrint(
        dbJobId: Long,
        printer: DiscoveredPrinter,
        payloadFile: File,
        docName: String,
        copies: Int,
        startedMs: Long,
        timeoutSeconds: Int
    ) {
        _livePrintState.update {
            it.copy(
                phase = PrintPhase.TRANSMITTING,
                connectionStatusLabel = "Connected via LPR/LPD (${printer.ipAddress}:${printer.port})",
                statusMessage = "Sending via LPR/LPD to ${printer.ipAddress}..."
            )
        }
        protocolEngine.sendLprJob(
            host = printer.ipAddress,
            port = printer.port,
            queueName = printer.resourcePath.ifBlank { "RAW" },
            payloadFile = payloadFile,
            docName = docName,
            copies = copies,
            timeoutSec = timeoutSeconds
        ) { sent, total, copyIdx ->
            val pct = ((sent * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
            _livePrintState.update {
                it.copy(
                    bytesSent = sent,
                    totalBytes = total,
                    progressPercent = pct,
                    estimatedSecondsRemaining = estimateRemainingSeconds(startedMs, sent, total),
                    statusMessage = "Sending copy ${copyIdx + 1}/$copies via LPR/LPD ($pct% transmitted)..."
                )
            }
        }
        markJobSentToPrinter(
            dbJobId = dbJobId,
            printer = printer,
            docName = docName,
            detail = "100% transmitted to ${printer.ipAddress}:${printer.port} via LPR/LPD (ACK confirmed)."
        )
    }

    private suspend fun executeWsdPrint(
        dbJobId: Long,
        printer: DiscoveredPrinter,
        payload: PrintDocumentFormatter.PreparedPayload,
        docName: String,
        copies: Int,
        startedMs: Long,
        timeoutSeconds: Int
    ) {
        _livePrintState.update {
            it.copy(
                phase = PrintPhase.TRANSMITTING,
                connectionStatusLabel = "Connected via WSD (${printer.ipAddress}:${printer.port})",
                statusMessage = "Sending via WSD to ${printer.name}..."
            )
        }
        protocolEngine.sendWsdJob(
            host = printer.ipAddress,
            port = printer.port,
            resourcePath = printer.resourcePath.ifBlank { "/WSDPrint" },
            payloadFile = payload.file,
            docName = docName,
            docMime = payload.mimeType,
            copies = copies,
            timeoutSec = timeoutSeconds
        ) { sent, total ->
            val pct = ((sent * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
            _livePrintState.update {
                it.copy(
                    bytesSent = sent,
                    totalBytes = total,
                    progressPercent = pct,
                    estimatedSecondsRemaining = estimateRemainingSeconds(startedMs, sent, total),
                    statusMessage = "Sending via WSD ($pct% transmitted)..."
                )
            }
        }
        markJobSentToPrinter(
            dbJobId = dbJobId,
            printer = printer,
            docName = docName,
            detail = "100% transmitted to ${printer.name} via WS-Print (WSD)."
        )
    }

    private suspend fun executeUsbPrint(
        dbJobId: Long,
        printer: DiscoveredPrinter,
        payload: PrintDocumentFormatter.PreparedPayload,
        docName: String,
        options: PrintJobOptions,
        startedMs: Long
    ) {
        val copies = options.copies.coerceAtLeast(1)
        val singleBytes = payload.file.length().coerceAtLeast(1L)
        val combinedTotal = singleBytes * copies
        var cumulativeSent = 0L

        _livePrintState.update {
            it.copy(
                phase = PrintPhase.TRANSMITTING,
                totalBytes = combinedTotal,
                isTelemetryPhysical = false,
                connectionStatusLabel = "Connected via USB OTG (${printer.protocol.label})",
                statusMessage = "Sending ${payload.language.label} over USB OTG to ${printer.name}..."
            )
        }

        val effectiveCopyLoops = if (printer.protocol == PrinterProtocol.USB_IPP) 1 else copies
        repeat(effectiveCopyLoops) { copyIdx ->
            val result = usbEngine.sendFileToUsbPrinter(
                printer = printer,
                file = payload.file,
                docName = docName,
                docMime = payload.mimeType,
                options = options
            ) { sentThisCopy, totalThisCopy ->
                val totalSent = (cumulativeSent + sentThisCopy).coerceAtMost(maxOf(combinedTotal, totalThisCopy))
                val denom = maxOf(combinedTotal, totalThisCopy).coerceAtLeast(1L)
                val pct = ((totalSent * 100L) / denom).toInt().coerceIn(0, 100)
                _livePrintState.update {
                    it.copy(
                        bytesSent = totalSent,
                        totalBytes = denom,
                        progressPercent = pct,
                        estimatedSecondsRemaining = estimateRemainingSeconds(startedMs, totalSent, denom),
                        statusMessage = "Sending copy ${copyIdx + 1}/$effectiveCopyLoops over USB OTG ($pct% sent)..."
                    )
                }
            }
            result.onFailure { err ->
                if (err.message == "CANCELLED") {
                    handleCancelled(dbJobId)
                    return
                } else {
                    throw err
                }
            }
            cumulativeSent += singleBytes
        }

        markJobSentToPrinter(
            dbJobId = dbJobId,
            printer = printer,
            docName = docName,
            detail = "100% sent over USB OTG (${payload.language.label}, $copies copy(ies) to ${printer.name}). Check printer output tray."
        )
    }

    private suspend fun executeBluetoothPrint(
        dbJobId: Long,
        printer: DiscoveredPrinter,
        payload: PrintDocumentFormatter.PreparedPayload,
        copies: Int,
        startedMs: Long
    ) {
        _livePrintState.update {
            it.copy(
                phase = PrintPhase.TRANSMITTING,
                connectionStatusLabel = "Connected via ${printer.connectionType.label} (${printer.bluetoothAddress})",
                statusMessage = "Sending ${payload.language.label} via Bluetooth to ${printer.name}..."
            )
        }
        val res = bluetoothEngine.sendFileToBluetoothPrinter(printer, payload.file, copies) { sent, total, copyIdx ->
            val pct = ((sent * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
            _livePrintState.update {
                it.copy(
                    bytesSent = sent,
                    totalBytes = total,
                    progressPercent = pct,
                    estimatedSecondsRemaining = estimateRemainingSeconds(startedMs, sent, total),
                    statusMessage = "Sending copy ${copyIdx + 1}/$copies via Bluetooth ($pct% transmitted)..."
                )
            }
        }
        res.onFailure { throw it }

        markJobSentToPrinter(
            dbJobId = dbJobId,
            printer = printer,
            docName = _livePrintState.value.documentName,
            detail = "100% transmitted via ${printer.connectionType.label} (${payload.language.label}) to ${printer.name}."
        )
    }

    private fun isNetworkPrinter(printer: DiscoveredPrinter): Boolean =
        printer.connectionType in listOf(
            ConnectionType.WIFI_IPP,
            ConnectionType.WIFI_DIRECT,
            ConnectionType.RAW_SOCKET,
            ConnectionType.WIFI_LPR,
            ConnectionType.WIFI_WSD
        )

    fun cancelActivePrint() {
        val current = _livePrintState.value
        protocolEngine.cancelActiveCalls()
        activePrintJob?.cancel()

        val printer = current.printer
        val ippJobId = current.ippJobId
        if (printer != null && ippJobId != null && printer.ipAddress.isNotBlank()) {
            scope.launch(Dispatchers.IO) {
                val useTls = printer.protocol == PrinterProtocol.IPPS || printer.port == 443
                val scheme = if (useTls) "https" else "http"
                val ippScheme = if (useTls) "ipps" else "ipp"
                val cleanPath = if (printer.resourcePath.startsWith("/")) printer.resourcePath else "/${printer.resourcePath}"
                val httpUrl = "$scheme://${printer.ipAddress}:${printer.port}$cleanPath"
                val ippUri = "$ippScheme://${printer.ipAddress}:${printer.port}$cleanPath"
                val client = wifiBinder.buildPrinterHttpClient(printer.ipAddress, connectTimeoutSec = 6, readTimeoutSec = 8)
                for ((maj, min) in listOf(2 to 0, 1 to 1)) {
                    val ok = runCatching {
                        val payload = IppCodec.buildCancelJob(ippUri, ippJobId, requestIdCounter.incrementAndGet(), maj, min)
                        client.newCall(
                            Request.Builder()
                                .url(httpUrl)
                                .post(payload.toRequestBody("application/ipp".toMediaType()))
                                .header("Accept", "application/ipp")
                                .build()
                        ).execute().use { it.isSuccessful }
                    }.getOrDefault(false)
                    if (ok) break
                }
            }
        }

        if (current.jobId > 0L) {
            scope.launch(Dispatchers.IO) { handleCancelled(current.jobId) }
        }
    }

    fun retryLastPrint(): Boolean {
        val last = _livePrintState.value
        val printer = last.printer ?: return false
        val file = File(last.filePath)
        if (!file.exists()) {
            _livePrintState.update {
                it.copy(errorReason = "Source file is no longer available on device.")
            }
            return false
        }
        return startPrintJob(printer, file, last.documentName, last.mimeType, last.options, forceRetry = true)
    }

    fun resetState() {
        _livePrintState.value = LivePrintState()
    }

    private suspend fun markJobSentToPrinter(
        dbJobId: Long,
        printer: DiscoveredPrinter,
        docName: String,
        detail: String
    ) {
        val now = System.currentTimeMillis()
        _livePrintState.update {
            it.copy(
                phase = PrintPhase.SENT_TO_PRINTER,
                progressPercent = 100,
                isPhysicalCompletionConfirmed = false,
                estimatedSecondsRemaining = 0,
                connectionStatusLabel = "Transmitted (${printer.connectionType.label})",
                statusMessage = detail,
                errorReason = null,
                diagnosticSummary = null,
                diagnosticFixes = emptyList(),
                completedAtMs = now
            )
        }
        repository.updatePrintJob(dbJobId, "SENT", _livePrintState.value.completedPages, detail, now)
        PrintNotificationHelper.notifyJobStatus(
            context = context,
            enabled = notificationsEnabledProvider(),
            jobId = dbJobId,
            title = "Sent to ${printer.name}",
            message = "$docName transmitted 100% to printer.",
            isError = false
        )
    }

    private suspend fun markJobPhysicallyCompleted(
        dbJobId: Long,
        printer: DiscoveredPrinter,
        docName: String,
        totalImpressions: Int,
        detail: String
    ) {
        val now = System.currentTimeMillis()
        _livePrintState.update {
            it.copy(
                phase = PrintPhase.COMPLETED,
                progressPercent = 100,
                isTelemetryPhysical = true,
                isPhysicalCompletionConfirmed = true,
                completedPages = totalImpressions,
                totalImpressions = totalImpressions,
                estimatedSecondsRemaining = 0,
                connectionStatusLabel = "Completed (${printer.connectionType.label})",
                statusMessage = detail,
                errorReason = null,
                diagnosticSummary = null,
                diagnosticFixes = emptyList(),
                completedAtMs = now
            )
        }
        repository.updatePrintJob(dbJobId, "COMPLETED", totalImpressions, detail, now)
        PrintNotificationHelper.notifyJobStatus(
            context = context,
            enabled = notificationsEnabledProvider(),
            jobId = dbJobId,
            title = "Printing Completed — ${printer.name}",
            message = "$docName finished printing ($totalImpressions pages confirmed).",
            isError = false
        )
    }

    private suspend fun handleCancelled(dbJobId: Long) {
        val now = System.currentTimeMillis()
        val doc = _livePrintState.value.documentName
        _livePrintState.update {
            it.copy(
                phase = PrintPhase.CANCELLED,
                connectionStatusLabel = "Cancelled",
                statusMessage = "Print job cancelled by user",
                completedAtMs = now
            )
        }
        repository.updatePrintJob(dbJobId, "CANCELLED", _livePrintState.value.completedPages, "Cancelled by user", now)
        PrintNotificationHelper.notifyJobStatus(
            context = context,
            enabled = notificationsEnabledProvider(),
            jobId = dbJobId,
            title = "Print Job Cancelled",
            message = "$doc was cancelled.",
            isError = false
        )
    }

    private fun estimateRemainingSeconds(startedMs: Long, done: Long, total: Long): Int? {
        if (done <= 0 || total <= done) return null
        val elapsedMs = System.currentTimeMillis() - startedMs
        if (elapsedMs < 800) return null
        val remainingMs = (elapsedMs * (total - done)) / done
        return (remainingMs / 1000L).toInt().coerceIn(1, 3600)
    }
}
