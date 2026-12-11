package com.example.data.model

enum class ConnectionType(val label: String) {
    WIFI_IPP("Wi-Fi IPP"),
    WIFI_DIRECT("Wi-Fi Direct"),
    RAW_SOCKET("Wi-Fi Raw 9100"),
    WIFI_LPR("Wi-Fi LPR/LPD"),
    WIFI_WSD("Wi-Fi WSD"),
    USB_OTG("USB OTG"),
    BLUETOOTH_SPP("Bluetooth Classic"),
    BLUETOOTH_BLE("Bluetooth BLE")
}

enum class PrinterProtocol(val label: String) {
    IPP_EVERYWHERE("IPP Everywhere"),
    IPP_1_1("IPP 1.1"),
    IPPS("IPPS (TLS)"),
    RAW_9100("JetDirect / 9100"),
    LPR_515("LPR / LPD (515)"),
    WSD("WSD Print"),
    USB_IPP("IPP-over-USB"),
    USB_RAW("USB Print Class"),
    BT_SPP("Bluetooth SPP"),
    BT_BLE("Bluetooth BLE")
}

enum class PrinterLanguage(val label: String, val mimeType: String) {
    PDF("PDF", "application/pdf"),
    PCLM("HP PCLm", "application/PCLm"),
    PWG_RASTER("PWG Raster", "image/pwg-raster"),
    APPLE_URF("Apple Raster (URF)", "image/urf"),
    JPEG("JPEG", "image/jpeg"),
    PNG("PNG", "image/png"),
    PCL_3("HP PCL 3", "application/vnd.hp-pcl"),
    PCL_5("HP PCL 5", "application/vnd.hp-pcl"),
    PCL_6("HP PCL 6 / XL", "application/vnd.hp-pclxl"),
    POSTSCRIPT("PostScript", "application/postscript"),
    ESC_P("Epson ESC/P", "application/octet-stream"),
    ESC_POS("ESC/POS Thermal", "application/octet-stream"),
    ZPL("Zebra ZPL II", "application/octet-stream"),
    EPL("EPL2 Label", "application/octet-stream"),
    CPCL("CPCL Mobile", "application/octet-stream"),
    TSPL("TSPL Label", "application/octet-stream"),
    OCTET_STREAM("Auto / Raw", "application/octet-stream")
}

enum class PrinterStatus(val label: String) {
    AVAILABLE("Available"),
    CONNECTED("Connected"),
    BUSY("Printing / Busy"),
    OFFLINE("Offline"),
    DISCONNECTED("Disconnected"),
    PAPER_EMPTY("Paper Empty"),
    ERROR("Attention Needed")
}

enum class PaperSize(
    val label: String,
    val widthMm: Float,
    val heightMm: Float,
    val ippMediaKeyword: String
) {
    A4("A4 (210 × 297 mm)", 210f, 297f, "iso_a4_210x297mm"),
    LETTER("Letter (8.5 × 11 in)", 215.9f, 279.4f, "na_letter_8.5x11in"),
    LEGAL("Legal (8.5 × 14 in)", 215.9f, 355.6f, "na_legal_8.5x14in"),
    A5("A5 (148 × 210 mm)", 148f, 210f, "iso_a5_148x210mm"),
    PHOTO_4X6("4×6 Photo (102 × 152 mm)", 101.6f, 152.4f, "na_index-4x6_4x6in"),
    PHOTO_5X7("5×7 Photo (127 × 178 mm)", 127f, 177.8f, "na_5x7_5x7in");

    val widthPoints: Int get() = (widthMm * 72f / 25.4f).toInt()
    val heightPoints: Int get() = (heightMm * 72f / 25.4f).toInt()
}

enum class PrintQuality(val label: String, val ippValue: Int, val dpi: Int) {
    DRAFT("Draft (Fast)", 3, 150),
    NORMAL("Normal", 4, 300),
    HIGH("High (Best)", 5, 300)
}

enum class ColorMode(val label: String, val ippKeyword: String) {
    COLOR("Color", "color"),
    GRAYSCALE("Black & White", "monochrome")
}

enum class DuplexMode(val label: String, val ippKeyword: String) {
    SINGLE_SIDED("Single-Sided", "one-sided"),
    TWO_SIDED_LONG("Double-Sided (Long)", "two-sided-long-edge"),
    TWO_SIDED_SHORT("Double-Sided (Short)", "two-sided-short-edge")
}

enum class PrintOrientation(val label: String, val ippEnum: Int) {
    PORTRAIT("Portrait", 3),
    LANDSCAPE("Landscape", 4)
}

enum class PaperMediaType(val label: String, val ippKeyword: String) {
    PLAIN("Plain Paper", "stationery"),
    PHOTO_GLOSSY("Photo Glossy", "photographic-glossy"),
    MATTE("Matte Paper", "photographic-matte"),
    HEAVYWEIGHT("Heavyweight", "stationery-heavyweight")
}

data class DiscoveredPrinter(
    val id: String,
    val name: String,
    val model: String,
    val manufacturer: String,
    val isHpPrinter: Boolean,
    val connectionType: ConnectionType,
    val protocol: PrinterProtocol,
    val ipAddress: String = "",
    val port: Int = 631,
    val resourcePath: String = "/ipp/print",
    val usbDeviceName: String = "",
    val usbVendorId: Int = 0,
    val usbProductId: Int = 0,
    val bluetoothAddress: String = "",
    val supportedFormats: List<String> = emptyList(),
    val supportedMediaSizes: List<String> = emptyList(),
    val driverName: String = "",
    val activeLanguage: String = "",
    val limitationNote: String = "",
    val supportsColor: Boolean = true,
    val supportsDuplex: Boolean = false,
    val status: PrinterStatus = PrinterStatus.AVAILABLE,
    val statusDetail: String = "Ready",
    val isSaved: Boolean = false,
    val isDefault: Boolean = false,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class PrintJobOptions(
    val copies: Int = 1,
    val paperSize: PaperSize = PaperSize.A4,
    val quality: PrintQuality = PrintQuality.NORMAL,
    val colorMode: ColorMode = ColorMode.COLOR,
    val duplexMode: DuplexMode = DuplexMode.SINGLE_SIDED,
    val orientation: PrintOrientation = PrintOrientation.PORTRAIT,
    val mediaType: PaperMediaType = PaperMediaType.PLAIN,
    val pageRangeText: String = "", // empty = all pages
    val fitToPage: Boolean = true
)

enum class PrintPhase(val label: String) {
    IDLE("Ready"),
    PREPARING("Preparing document"),
    CONNECTING("Connecting to printer"),
    TRANSMITTING("Sending to printer"),
    SENT_TO_PRINTER("Sent to printer"),
    PRINTING_ON_DEVICE("Printing on printer"),
    COMPLETED("Printing completed"),
    CANCELLED("Cancelled"),
    FAILED("Printing failed")
}

data class LivePrintState(
    val jobId: Long = 0L,
    val ippJobId: Int? = null,
    val printer: DiscoveredPrinter? = null,
    val documentName: String = "",
    val filePath: String = "",
    val mimeType: String = "application/pdf",
    val phase: PrintPhase = PrintPhase.IDLE,
    val progressPercent: Int? = null, // null when printer does not report physical percentage
    val isTelemetryPhysical: Boolean = false, // true = real printer page telemetry, false = byte transfer progress
    val isPhysicalCompletionConfirmed: Boolean = false, // true ONLY when IPP confirms job-state=completed
    val completedPages: Int = 0,
    val totalPages: Int = 1,
    val copies: Int = 1,
    val totalImpressions: Int = 1,
    val bytesSent: Long = 0L,
    val totalBytes: Long = 0L,
    val estimatedSecondsRemaining: Int? = null,
    val statusMessage: String = "",
    val connectionStatusLabel: String = "",
    val activeDriverName: String = "",
    val activeLanguageLabel: String = "",
    val activeProtocolLabel: String = "",
    val errorReason: String? = null,
    val diagnosticSummary: String? = null,
    val diagnosticFixes: List<String> = emptyList(),
    val isPaperUnavailable: Boolean = false,
    val isPrinterOffline: Boolean = false,
    val startedAtMs: Long = 0L,
    val completedAtMs: Long = 0L,
    val options: PrintJobOptions = PrintJobOptions()
)

data class DiscoveredScanner(
    val id: String,
    val name: String,
    val model: String,
    val host: String,
    val port: Int,
    val rootPath: String = "/eSCL",
    val isSecure: Boolean = false,
    val isHpScanner: Boolean = false,
    val supportedFormats: List<String> = listOf("image/jpeg", "application/pdf"),
    val maxDpi: Int = 300,
    val isConnected: Boolean = false
)

enum class ScannerMode(val title: String, val subtitle: String) {
    DOCUMENT("Document Scanner", "Auto edge detect, perspective warp & multi-page PDF"),
    IMAGE("Image Scanner", "Capture, crop, rotate, enhance & save JPG/PNG"),
    SCAN_AND_PRINT("Scan & Print", "Instant photocopy: capture, preview & direct print")
}

enum class AppThemePreset(
    val displayName: String,
    val shortTitle: String,
    val description: String,
    val isDark: Boolean
) {
    FULL_WHITE(
        displayName = "Full White Theme",
        shortTitle = "Full White",
        description = "Pure white backgrounds, crisp borders & clean high-contrast layouts",
        isDark = false
    ),
    LIGHT(
        displayName = "Light Theme",
        shortTitle = "Light",
        description = "Soft airy light backgrounds with modern blue accents & elevated cards",
        isDark = false
    ),
    DARK(
        displayName = "Dark Theme",
        shortTitle = "Dark",
        description = "Full deep dark surfaces with comfortable readable text & sky accents",
        isDark = true
    ),
    CLASSIC_SUNRISE(
        displayName = "Classic Sunrise Theme",
        shortTitle = "Classic Sunrise",
        description = "Elegant classic ivory styling with warm golden-coral sunrise tones",
        isDark = false
    );

    companion object {
        /**
         * Safely resolves persisted theme names and gracefully migrates any legacy theme keys.
         */
        fun fromStoredName(rawName: String?, legacyAppearanceMode: String? = null): AppThemePreset {
            if (!rawName.isNullOrBlank()) {
                entries.firstOrNull { it.name.equals(rawName, ignoreCase = true) }?.let { return it }
            }
            if (legacyAppearanceMode.equals("DARK", ignoreCase = true)) {
                return DARK
            }
            return when (rawName?.uppercase()) {
                "CLEAN_MINIMAL" -> FULL_WHITE
                "MODERN_PREMIUM" -> DARK
                "CLASSIC_PROFESSIONAL", "CUSTOM" -> LIGHT
                else -> LIGHT
            }
        }
    }
}

data class AppSettings(
    val defaultPrinterId: String = "",
    val defaultPaperSize: PaperSize = PaperSize.A4,
    val defaultQuality: PrintQuality = PrintQuality.NORMAL,
    val defaultColorMode: ColorMode = ColorMode.COLOR,
    val defaultCopies: Int = 1,
    val defaultOrientation: PrintOrientation = PrintOrientation.PORTRAIT,
    val notificationsEnabled: Boolean = true,
    val autoPrintEnabled: Boolean = false,
    val autoDiscoverOnLaunch: Boolean = true,
    val wifiIppTimeoutSeconds: Int = 15,
    val usbAutoDetect: Boolean = true,
    val scannerDefaultDpi: Int = 300,
    val scannerAutoCrop: Boolean = true,
    val scannerDefaultFormat: String = "PDF",
    val themePreset: AppThemePreset = AppThemePreset.LIGHT,
    val autoPrintShopName: String = "", // Strictly owner-entered, never hardcoded
    val pricePerPageBw: Double = 2.0,
    val pricePerPageColor: Double = 10.0,
    val pricePassportSheet: Double = 30.0,
    val priceIdCardSheet: Double = 20.0
)

data class LocalFileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
    val childCount: Int = 0
)
