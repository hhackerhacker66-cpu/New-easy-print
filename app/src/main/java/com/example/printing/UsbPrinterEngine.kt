package com.example.printing

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import kotlin.coroutines.coroutineContext

/**
 * Independent Native Android USB OTG Direct Printing Engine.
 *
 * Supports:
 * - Standard USB Printer Class (0x07, Subclass 0x01: Unidirectional, Bidirectional, IPP-over-USB Protocol 4)
 * - Vendor-specific composite USB printer interfaces for HP, Canon, Epson, Brother, Samsung, Xerox,
 *   Pantum, Ricoh, Kyocera, Lexmark, Dell, Fujifilm, Kodak, Panasonic, Zebra, Star, Bixolon
 * - Real IEEE-1284 Device ID querying (MFG / MDL / CMD / CLS)
 * - Real USB GET_PORT_STATUS hardware checks (paper empty / offline / error)
 * - Genuine IPP-over-USB HTTP/1.1 + IPP framing over USB Bulk OUT/IN (required by modern HP Smart Tank 580-590 over USB!)
 * - Automatic chunk-level retry & transfer interruption recovery + auto-reconnect monitoring
 */
class UsbPrinterEngine(private val context: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.aistudio.easyprint.USB_PERMISSION"
        private const val USB_CLASS_PRINTER = 7
        private const val USB_SUBCLASS_PRINTER = 1
        private const val USB_PROTOCOL_IPP = 4
        private val KNOWN_PRINTER_VENDORS = setOf(
            0x03F0, // HP
            0x04A9, // Canon
            0x04B8, // Epson
            0x04F9, // Brother
            0x04E8, // Samsung
            0x0924, // Xerox
            0x232B, // Pantum
            0x05CA, // Ricoh
            0x0482, // Kyocera
            0x043D, // Lexmark
            0x413C, // Dell
            0x04CB, // Fujifilm
            0x040A, // Kodak
            0x04DA, // Panasonic
            0x0A5F, // Zebra
            0x0519, // Star
            0x1504  // Bixolon
        )
    }

    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val _usbPrinters = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val usbPrinters: StateFlow<List<DiscoveredPrinter>> = _usbPrinters.asStateFlow()

    private val _lastPermissionMessage = MutableStateFlow<String?>(null)
    val lastPermissionMessage: StateFlow<String?> = _lastPermissionMessage.asStateFlow()

    private var activeConnection: UsbDeviceConnection? = null
    private var activeInterface: UsbInterface? = null
    private var connectedDeviceName: String? = null
    private var lastKnownVendorProduct: Pair<Int, Int>? = null
    private var isReceiverRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val device = extractUsbDevice(intent)
                    _lastPermissionMessage.value = if (granted && device != null) {
                        "USB permission granted for ${device.productName ?: device.deviceName}"
                    } else {
                        "USB permission denied by user"
                    }
                    scanUsbPrinters()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val attached = extractUsbDevice(intent)
                    val scanned = scanUsbPrinters()
                    // Automatic reconnection if the previously connected USB printer was re-attached
                    if (attached != null && lastKnownVendorProduct == (attached.vendorId to attached.productId)) {
                        scanned.firstOrNull { it.usbDeviceName == attached.deviceName }?.let { p ->
                            if (hasPermission(p)) connect(p)
                        }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detached = extractUsbDevice(intent)
                    if (detached?.deviceName == connectedDeviceName) {
                        disconnect(clearLastKnown = false)
                    }
                    scanUsbPrinters()
                }
            }
        }
    }

    fun register() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching {
            ContextCompat.registerReceiver(context, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            isReceiverRegistered = true
        }
        scanUsbPrinters()
    }

    fun unregister() {
        if (!isReceiverRegistered) return
        runCatching { context.unregisterReceiver(usbReceiver) }
        isReceiverRegistered = false
        disconnect(clearLastKnown = true)
    }

    fun scanUsbPrinters(): List<DiscoveredPrinter> {
        val manager = usbManager ?: return emptyList()
        val found = mutableListOf<DiscoveredPrinter>()

        manager.deviceList.values.forEach { device ->
            val printerInterface = findPrinterInterface(device) ?: return@forEach
            val hasPerm = manager.hasPermission(device)
            var ieeeModel: String? = null
            var ieeeMfg: String? = null
            var ieeeCmds: List<String> = emptyList()
            var portStatus = if (device.deviceName == connectedDeviceName) PrinterStatus.CONNECTED else PrinterStatus.AVAILABLE
            var portDetail = if (hasPerm) "USB Ready" else "Tap Connect to grant USB permission"

            if (hasPerm) {
                runCatching {
                    manager.openDevice(device)?.let { conn ->
                        try {
                            val deviceId = readIeee1284DeviceId(conn, printerInterface.id)
                            if (deviceId.isNotBlank()) {
                                val parsed = parseIeee1284(deviceId)
                                ieeeMfg = parsed["MFG"] ?: parsed["MANUFACTURER"]
                                ieeeModel = parsed["MDL"] ?: parsed["MODEL"]
                                ieeeCmds = (parsed["CMD"] ?: parsed["COMMAND SET"])
                                    ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
                                    ?: emptyList()
                            }
                            val statusByte = readPortStatus(conn, printerInterface.id)
                            if (statusByte != null) {
                                val paperEmpty = (statusByte and 0x20) != 0
                                val selected = (statusByte and 0x10) != 0
                                val noError = (statusByte and 0x08) != 0
                                portStatus = when {
                                    paperEmpty -> PrinterStatus.PAPER_EMPTY
                                    !noError -> PrinterStatus.ERROR
                                    !selected -> PrinterStatus.OFFLINE
                                    device.deviceName == connectedDeviceName -> PrinterStatus.CONNECTED
                                    else -> PrinterStatus.AVAILABLE
                                }
                                portDetail = when (portStatus) {
                                    PrinterStatus.PAPER_EMPTY -> "Paper tray empty (USB status)"
                                    PrinterStatus.ERROR -> "Printer hardware error reported"
                                    PrinterStatus.OFFLINE -> "Printer offline / deselected"
                                    PrinterStatus.CONNECTED -> "Connected via USB OTG"
                                    else -> "USB Printer Ready"
                                }
                            }
                        } finally {
                            conn.close()
                        }
                    }
                }
            }

            val mfg = UniversalPrinterDrivers.identifyManufacturer(
                device.productName.orEmpty(),
                ieeeModel.orEmpty(),
                ieeeMfg ?: device.manufacturerName,
                device.vendorId
            )
            val model = ieeeModel ?: device.productName ?: "USB Printer (0x${device.productId.toString(16)})"
            val isHp = mfg.equals("HP", ignoreCase = true)
            val hasIppInterface = findIppOverUsbInterface(device) != null
            val protocol = if (hasIppInterface || printerInterface.interfaceProtocol == USB_PROTOCOL_IPP) {
                PrinterProtocol.USB_IPP
            } else {
                PrinterProtocol.USB_RAW
            }

            val formats = buildList {
                if (ieeeCmds.any { it.contains("PDF", true) }) add("application/pdf")
                if (ieeeCmds.any { it.contains("PWG", true) } || hasIppInterface) add("image/pwg-raster")
                if (ieeeCmds.any { it.contains("PCLM", true) } || (isHp && hasIppInterface)) add("application/PCLm")
                if (ieeeCmds.any { it.contains("URF", true) }) add("image/urf")
                if (ieeeCmds.any { it.contains("PCLXL", true) || it.contains("PCL6", true) }) add("application/vnd.hp-pclxl")
                if (ieeeCmds.any { it.contains("PCL", true) }) add("application/vnd.hp-pcl")
                if (ieeeCmds.any { it.contains("POSTSCRIPT", true) || it.equals("PS", true) }) add("application/postscript")
                if (ieeeCmds.any { it.contains("ESC", true) }) add("esc/p")
                if (ieeeCmds.any { it.contains("ZPL", true) }) add("zpl")
                if (isEmpty() && !isHp) add("application/pdf")
            }

            val base = DiscoveredPrinter(
                id = "usb_${device.vendorId}_${device.productId}_${device.deviceName.hashCode()}",
                name = device.productName?.takeIf { it.isNotBlank() } ?: "$mfg $model",
                model = model,
                manufacturer = mfg,
                isHpPrinter = isHp,
                connectionType = ConnectionType.USB_OTG,
                protocol = protocol,
                usbDeviceName = device.deviceName,
                usbVendorId = device.vendorId,
                usbProductId = device.productId,
                supportedFormats = formats,
                status = portStatus,
                statusDetail = portDetail
            )
            val driver = UniversalPrinterDrivers.selectBestDriverAndLanguage(base, "application/pdf", PrintJobOptions())
            found.add(
                base.copy(
                    driverName = driver.driverName,
                    activeLanguage = driver.preferredLanguage.label,
                    limitationNote = driver.limitationNote
                )
            )
        }

        _usbPrinters.value = found.sortedByDescending { it.isHpPrinter }
        return _usbPrinters.value
    }

    fun requestUsbPermission(printer: DiscoveredPrinter): Boolean {
        val manager = usbManager ?: return false
        val device = findDeviceForPrinter(printer) ?: return false
        if (manager.hasPermission(device)) return true
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(
            context,
            device.deviceId,
            Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
            flags
        )
        manager.requestPermission(device, pi)
        return false
    }

    fun hasPermission(printer: DiscoveredPrinter): Boolean {
        val manager = usbManager ?: return false
        val device = findDeviceForPrinter(printer) ?: return false
        return manager.hasPermission(device)
    }

    fun connect(printer: DiscoveredPrinter): Result<String> {
        val manager = usbManager ?: return Result.failure(IllegalStateException("USB Host API not supported on this Android device"))
        val device = findDeviceForPrinter(printer)
            ?: return Result.failure(IllegalStateException("USB printer is not attached. Check OTG adapter and cable."))
        if (!manager.hasPermission(device)) {
            requestUsbPermission(printer)
            return Result.failure(SecurityException("USB permission requested. Approve the Android USB dialog and tap Connect again."))
        }
        val iface = findPrinterInterface(device)
            ?: return Result.failure(IllegalStateException("Device does not expose a compatible USB Printer interface"))

        disconnect(clearLastKnown = false)
        val conn = manager.openDevice(device)
            ?: return Result.failure(IllegalStateException("Failed to open USB device connection"))
        if (!conn.claimInterface(iface, true)) {
            conn.close()
            return Result.failure(IllegalStateException("Could not claim USB printer interface (another app may hold it)"))
        }

        activeConnection = conn
        activeInterface = iface
        connectedDeviceName = device.deviceName
        lastKnownVendorProduct = device.vendorId to device.productId
        scanUsbPrinters()
        return Result.success("Connected to ${printer.name} via USB OTG (${printer.protocol.label})")
    }

    fun disconnect(clearLastKnown: Boolean = true) {
        runCatching {
            activeInterface?.let { activeConnection?.releaseInterface(it) }
            activeConnection?.close()
        }
        activeConnection = null
        activeInterface = null
        connectedDeviceName = null
        if (clearLastKnown) lastKnownVendorProduct = null
        scanUsbPrinters()
    }

    /**
     * Streams a prepared print payload directly over USB OTG:
     * - For IPP-over-USB printers (USB Class 7, Protocol 4 — e.g., HP Smart Tank 580-590 over USB),
     *   frames the document as an authentic HTTP/1.1 POST /ipp/print IPP Print-Job over USB Bulk OUT
     *   and reads the printer's IPP response over Bulk IN!
     * - For standard USB Print Class (PCL/PDF/ESC-POS/ZPL/etc.), streams raw chunks over Bulk OUT
     *   with automatic transient-timeout retry recovery.
     */
    suspend fun sendFileToUsbPrinter(
        printer: DiscoveredPrinter,
        file: File,
        docName: String = file.name,
        docMime: String = "application/pdf",
        options: PrintJobOptions = PrintJobOptions(),
        onBytesProgress: (bytesSent: Long, totalBytes: Long) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val manager = usbManager
            ?: return@withContext Result.failure(IllegalStateException("USB Host service unavailable"))
        val device = findDeviceForPrinter(printer)
            ?: return@withContext Result.failure(IllegalStateException("USB printer disconnected. Reconnect OTG cable."))

        if (!manager.hasPermission(device)) {
            requestUsbPermission(printer)
            return@withContext Result.failure(SecurityException("USB permission required. Approve prompt and retry."))
        }

        val ippIface = if (printer.protocol == PrinterProtocol.USB_IPP) findIppOverUsbInterface(device) else null
        val iface = ippIface ?: findPrinterInterface(device)
            ?: return@withContext Result.failure(IllegalStateException("No USB Printer interface found"))
        val outEndpoint = findBulkEndpoint(iface, UsbConstants.USB_DIR_OUT)
            ?: return@withContext Result.failure(IllegalStateException("No USB Bulk OUT endpoint found"))
        val inEndpoint = findBulkEndpoint(iface, UsbConstants.USB_DIR_IN)

        // Release any held persistent handle briefly so we claim cleanly without conflict
        val wasConnected = connectedDeviceName == device.deviceName
        if (wasConnected) {
            runCatching { activeInterface?.let { activeConnection?.releaseInterface(it) } }
            runCatching { activeConnection?.close() }
            activeConnection = null
            activeInterface = null
        }

        val connection = manager.openDevice(device)
            ?: return@withContext Result.failure(IllegalStateException("Unable to open USB printer connection"))

        try {
            if (!connection.claimInterface(iface, true)) {
                return@withContext Result.failure(IllegalStateException("USB printer busy or claimed by another process"))
            }

            // Hardware GET_PORT_STATUS pre-check for standard Printer Class interfaces
            if (ippIface == null) {
                val preStatus = readPortStatus(connection, iface.id)
                if (preStatus != null && (preStatus and 0x20) != 0) {
                    return@withContext Result.failure(IllegalStateException("PAPER_EMPTY: Printer reports no paper loaded"))
                }
            }

            if (ippIface != null) {
                var lastSentBytes = 0L
                for ((attemptIdx, includeExtended) in listOf(true, false).withIndex()) {
                    if (!isActive) return@withContext Result.failure(IllegalStateException("CANCELLED"))
                    val ippHeader = IppCodec.buildPrintJobHeader(
                        printerUri = "ipp://localhost:631/ipp/print",
                        jobName = docName,
                        documentFormat = docMime,
                        options = options,
                        requestId = 501 + attemptIdx,
                        includeExtendedJobAttributes = includeExtended,
                        supportsDuplex = printer.supportsDuplex,
                        supportsColor = printer.supportsColor
                    )
                    val bodyLen = ippHeader.size + file.length()
                    val httpPreamble = buildString {
                        append("POST /ipp/print HTTP/1.1\r\n")
                        append("Host: localhost\r\n")
                        append("Content-Type: application/ipp\r\n")
                        append("Content-Length: $bodyLen\r\n")
                        append("Connection: close\r\n\r\n")
                    }.toByteArray(StandardCharsets.US_ASCII)

                    val totalBytes = httpPreamble.size + bodyLen
                    var sentBytes = 0L

                    sentBytes = writeAllWithRecovery(connection, outEndpoint, httpPreamble, httpPreamble.size, sentBytes, totalBytes, onBytesProgress)
                    sentBytes = writeAllWithRecovery(connection, outEndpoint, ippHeader, ippHeader.size, sentBytes, totalBytes, onBytesProgress)

                    val chunkSize = outEndpoint.maxPacketSize.coerceIn(512, 16384)
                    val buffer = ByteArray(chunkSize)
                    FileInputStream(file).use { fis ->
                        while (isActive) {
                            val read = fis.read(buffer)
                            if (read <= 0) break
                            sentBytes = writeAllWithRecovery(connection, outEndpoint, buffer, read, sentBytes, totalBytes, onBytesProgress)
                        }
                    }

                    if (!isActive) return@withContext Result.failure(IllegalStateException("CANCELLED"))
                    lastSentBytes = sentBytes

                    // Read HTTP/IPP response from Bulk IN endpoint if available (non-fatal if silent)
                    var shouldRetryMinimal = false
                    if (inEndpoint != null) {
                        val respBuf = ByteArray(4096)
                        val readLen = connection.bulkTransfer(inEndpoint, respBuf, respBuf.size, 3000)
                        if (readLen > 0) {
                            val rawStr = String(respBuf, 0, readLen, StandardCharsets.ISO_8859_1)
                            val bodySep = rawStr.indexOf("\r\n\r\n")
                            if (bodySep > 0 && bodySep + 4 + 8 <= readLen) {
                                val ippBytes = respBuf.copyOfRange(bodySep + 4, readLen)
                                val parsed = runCatching { IppCodec.parseResponse(ippBytes) }.getOrNull()
                                if (parsed != null && !parsed.isSuccess) {
                                    if (includeExtended && (parsed.statusCode == 0x040B || parsed.statusCode == 0x0400)) {
                                        shouldRetryMinimal = true
                                    } else {
                                        return@withContext Result.failure(
                                            IllegalStateException("USB IPP printer rejected job: ${parsed.statusDescription()}")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!shouldRetryMinimal) {
                        return@withContext Result.success("Transmitted $lastSentBytes bytes via IPP-over-USB")
                    }
                }
                Result.success("Transmitted $lastSentBytes bytes via IPP-over-USB")
            } else {
                val totalBytes = file.length().coerceAtLeast(1L)
                var sentBytes = 0L
                val chunkSize = outEndpoint.maxPacketSize.coerceIn(512, 16384)
                val buffer = ByteArray(chunkSize)

                FileInputStream(file).use { fis ->
                    while (isActive) {
                        val read = fis.read(buffer)
                        if (read <= 0) break
                        sentBytes = writeAllWithRecovery(connection, outEndpoint, buffer, read, sentBytes, totalBytes, onBytesProgress)
                    }
                }

                if (!isActive) return@withContext Result.failure(IllegalStateException("CANCELLED"))
                Result.success("Transmitted $sentBytes bytes directly via USB Host")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { connection.releaseInterface(iface) }
            runCatching { connection.close() }
        }
    }

    /**
     * Writes an exact byte slice to the USB Bulk OUT endpoint with automatic transient-timeout
     * retry recovery (up to 3 retries per chunk) so cable hiccups or busy printer buffers recover smoothly.
     */
    private suspend fun writeAllWithRecovery(
        connection: UsbDeviceConnection,
        outEndpoint: UsbEndpoint,
        data: ByteArray,
        length: Int,
        alreadySent: Long,
        totalBytes: Long,
        onBytesProgress: (Long, Long) -> Unit
    ): Long {
        var offset = 0
        var sent = alreadySent
        while (offset < length) {
            if (!coroutineContext.isActive) throw CancellationException("CANCELLED")
            val remaining = length - offset
            val slice = if (offset == 0 && remaining == data.size) data else data.copyOfRange(offset, offset + remaining)
            var written = -1
            for (attempt in 1..3) {
                if (!coroutineContext.isActive) throw CancellationException("CANCELLED")
                written = connection.bulkTransfer(outEndpoint, slice, slice.size, 10_000)
                if (written > 0) break
                delay(250L * attempt)
            }
            if (written <= 0) {
                error("USB bulk transfer interrupted after $sent bytes. Check OTG adapter and printer power.")
            }
            offset += written
            sent += written
            onBytesProgress(sent, totalBytes)
        }
        return sent
    }

    private fun findDeviceForPrinter(printer: DiscoveredPrinter): UsbDevice? {
        val devices = usbManager?.deviceList?.values ?: return null
        return devices.firstOrNull { it.deviceName == printer.usbDeviceName }
            ?: devices.firstOrNull { it.vendorId == printer.usbVendorId && it.productId == printer.usbProductId }
    }

    private fun findIppOverUsbInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == USB_CLASS_PRINTER &&
                iface.interfaceSubclass == USB_SUBCLASS_PRINTER &&
                iface.interfaceProtocol == USB_PROTOCOL_IPP &&
                findBulkEndpoint(iface, UsbConstants.USB_DIR_OUT) != null
            ) {
                return iface
            }
        }
        return null
    }

    private fun findPrinterInterface(device: UsbDevice): UsbInterface? {
        // 1. Standard USB Printer Class (Class 7, Subclass 1)
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == USB_CLASS_PRINTER && iface.interfaceSubclass == USB_SUBCLASS_PRINTER) {
                if (findBulkEndpoint(iface, UsbConstants.USB_DIR_OUT) != null) return iface
            }
        }
        // 2. Composite USB Printer Class 7
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == USB_CLASS_PRINTER && findBulkEndpoint(iface, UsbConstants.USB_DIR_OUT) != null) {
                return iface
            }
        }
        // 3. Vendor-specific adapter for known printer manufacturers exposing Bulk OUT
        if (device.vendorId in KNOWN_PRINTER_VENDORS) {
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                if (iface.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC &&
                    findBulkEndpoint(iface, UsbConstants.USB_DIR_OUT) != null
                ) {
                    return iface
                }
            }
        }
        return null
    }

    private fun findBulkEndpoint(iface: UsbInterface, direction: Int): UsbEndpoint? {
        for (i in 0 until iface.endpointCount) {
            val ep = iface.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == direction) {
                return ep
            }
        }
        return null
    }

    private fun readIeee1284DeviceId(conn: UsbDeviceConnection, interfaceIndex: Int): String {
        val buf = ByteArray(1024)
        val len = conn.controlTransfer(0xA1, 0x00, 0, interfaceIndex shl 8, buf, buf.size, 2000)
        if (len <= 2) return ""
        return String(buf, 2, len - 2, StandardCharsets.UTF_8).trim()
    }

    private fun readPortStatus(conn: UsbDeviceConnection, interfaceIndex: Int): Int? {
        val buf = ByteArray(1)
        val len = conn.controlTransfer(0xA1, 0x01, 0, interfaceIndex, buf, 1, 1500)
        return if (len == 1) buf[0].toInt() and 0xFF else null
    }

    private fun parseIeee1284(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        raw.split(";").forEach { pair ->
            val idx = pair.indexOf(':')
            if (idx > 0) {
                val k = pair.substring(0, idx).trim().uppercase()
                val v = pair.substring(idx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
            }
        }
        return map
    }

    @Suppress("DEPRECATION")
    private fun extractUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }
}
