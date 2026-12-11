package com.example

import com.example.data.model.ColorMode
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.DuplexMode
import com.example.data.model.PaperSize
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrinterLanguage
import com.example.data.model.PrinterProtocol
import com.example.printing.IppCodec
import com.example.printing.PrinterDiagnosticsEngine
import com.example.printing.PrinterLanguageEncoders
import com.example.printing.UniversalPrinterDrivers
import com.example.printing.WifiNetworkBinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class UniversalPrintingEngineUnitTest {

    @Test
    fun manufacturerIdentification_coversMajorPrinterBrandsAndUsbVendorIds() {
        assertEquals("HP", UniversalPrinterDrivers.identifyManufacturer("HP Smart Tank 580-590 series", "Smart Tank 585"))
        assertEquals("HP", UniversalPrinterDrivers.identifyManufacturer("USB Printer", "Unknown", usbVendorId = 0x03F0))
        assertEquals("Canon", UniversalPrinterDrivers.identifyManufacturer("Canon PIXMA G3010", "G3010"))
        assertEquals("Canon", UniversalPrinterDrivers.identifyManufacturer("USB", "Unknown", usbVendorId = 0x04A9))
        assertEquals("Epson", UniversalPrinterDrivers.identifyManufacturer("EPSON L3250 EcoTank", "L3250"))
        assertEquals("Brother", UniversalPrinterDrivers.identifyManufacturer("Brother DCP-T520W", "DCP-T520W"))
        assertEquals("Samsung", UniversalPrinterDrivers.identifyManufacturer("Samsung Xpress M2020", "M2020"))
        assertEquals("Xerox", UniversalPrinterDrivers.identifyManufacturer("Xerox VersaLink B405", "B405"))
        assertEquals("Pantum", UniversalPrinterDrivers.identifyManufacturer("Pantum P2500W", "P2500W"))
        assertEquals("Ricoh", UniversalPrinterDrivers.identifyManufacturer("Ricoh Aficio SP 210", "SP210"))
        assertEquals("Kyocera", UniversalPrinterDrivers.identifyManufacturer("Kyocera ECOSYS P2235dn", "P2235dn"))
        assertEquals("Lexmark", UniversalPrinterDrivers.identifyManufacturer("Lexmark B2236dw", "B2236dw"))
        assertEquals("Dell", UniversalPrinterDrivers.identifyManufacturer("Dell E310dw", "E310dw"))
        assertEquals("Fujifilm", UniversalPrinterDrivers.identifyManufacturer("Fujifilm ApeosPrint", "C325dw"))
        assertEquals("Kodak", UniversalPrinterDrivers.identifyManufacturer("Kodak Photo Printer", "PD460"))
        assertEquals("Panasonic", UniversalPrinterDrivers.identifyManufacturer("Panasonic KX-MB1500", "KX-MB1500"))
        assertEquals("Zebra", UniversalPrinterDrivers.identifyManufacturer("Zebra ZD421", "ZD421"))
        assertEquals("Star", UniversalPrinterDrivers.identifyManufacturer("Star TSP143III", "TSP143"))
        assertEquals("Bixolon", UniversalPrinterDrivers.identifyManufacturer("Bixolon SPP-R310", "SPP-R310"))
    }

    @Test
    fun hpSmartTank580_selectsPwgRaster300DpiInsteadOfUnsupportedPdf() {
        val hpSmartTank = DiscoveredPrinter(
            id = "ip_192.168.223.1",
            name = "HP Smart Tank 580-590 series",
            model = "HP Smart Tank 580-590 series",
            manufacturer = "HP",
            isHpPrinter = true,
            connectionType = ConnectionType.WIFI_DIRECT,
            protocol = PrinterProtocol.IPP_EVERYWHERE,
            ipAddress = "192.168.223.1",
            port = 631,
            resourcePath = "/ipp/print",
            supportedFormats = listOf("image/pwg-raster", "image/urf", "application/PCLm", "image/jpeg")
        )

        assertTrue(UniversalPrinterDrivers.isHpSmartTankOrRasterSeries(hpSmartTank))

        val driver = UniversalPrinterDrivers.selectBestDriverAndLanguage(
            printer = hpSmartTank,
            sourceMime = "application/pdf",
            options = PrintJobOptions(paperSize = PaperSize.A4, colorMode = ColorMode.COLOR)
        )

        assertEquals("HP", driver.manufacturer)
        assertEquals(PrinterLanguage.PWG_RASTER, driver.preferredLanguage)
        assertEquals(300, driver.preferredDpi)
        assertTrue(driver.preferCreateJobSendDoc)
        assertTrue(PrinterLanguage.APPLE_URF in driver.fallbackLanguages)
        assertTrue(PrinterLanguage.PCLM in driver.fallbackLanguages)
        assertEquals("", driver.limitationNote)
    }

    @Test
    fun bluetoothPrinters_selectEscPosZplCpclTsplAndWidthCorrectly() {
        val receipt58 = DiscoveredPrinter(
            id = "bt_1",
            name = "MPT-II 58mm Receipt",
            model = "Bluetooth Thermal",
            manufacturer = "Thermal/Label",
            isHpPrinter = false,
            connectionType = ConnectionType.BLUETOOTH_SPP,
            protocol = PrinterProtocol.BT_SPP,
            bluetoothAddress = "AA:BB:CC:DD:EE:01"
        )
        val sel58 = UniversalPrinterDrivers.selectBestDriverAndLanguage(receipt58, "application/pdf", PrintJobOptions())
        assertEquals(PrinterLanguage.ESC_POS, sel58.preferredLanguage)
        assertEquals(384, sel58.thermalPaperWidthPx)

        val zebra80 = DiscoveredPrinter(
            id = "bt_2",
            name = "Zebra ZQ320 80mm",
            model = "ZQ320",
            manufacturer = "Zebra",
            isHpPrinter = false,
            connectionType = ConnectionType.BLUETOOTH_BLE,
            protocol = PrinterProtocol.BT_BLE,
            bluetoothAddress = "AA:BB:CC:DD:EE:02"
        )
        val selZebra = UniversalPrinterDrivers.selectBestDriverAndLanguage(zebra80, "application/pdf", PrintJobOptions())
        assertEquals(PrinterLanguage.ZPL, selZebra.preferredLanguage)
        assertEquals(576, selZebra.thermalPaperWidthPx)

        val bixolon = DiscoveredPrinter(
            id = "bt_3",
            name = "Bixolon SPP-R310",
            model = "SPP-R310",
            manufacturer = "Bixolon",
            isHpPrinter = false,
            connectionType = ConnectionType.BLUETOOTH_SPP,
            protocol = PrinterProtocol.BT_SPP,
            bluetoothAddress = "AA:BB:CC:DD:EE:03"
        )
        assertEquals(
            PrinterLanguage.CPCL,
            UniversalPrinterDrivers.selectBestDriverAndLanguage(bixolon, "application/pdf", PrintJobOptions()).preferredLanguage
        )

        val tscLabel = DiscoveredPrinter(
            id = "bt_4",
            name = "TSC Alpha-3R Label",
            model = "TSC",
            manufacturer = "Thermal/Label",
            isHpPrinter = false,
            connectionType = ConnectionType.BLUETOOTH_SPP,
            protocol = PrinterProtocol.BT_SPP,
            bluetoothAddress = "AA:BB:CC:DD:EE:04"
        )
        assertEquals(
            PrinterLanguage.TSPL,
            UniversalPrinterDrivers.selectBestDriverAndLanguage(tscLabel, "application/pdf", PrintJobOptions()).preferredLanguage
        )
    }

    @Test
    fun proprietaryHostBasedPrinters_reportHonestLimitationNote() {
        val canonCapt = DiscoveredPrinter(
            id = "usb_capt",
            name = "Canon LBP2900",
            model = "Canon CAPT LBP2900",
            manufacturer = "Canon",
            isHpPrinter = false,
            connectionType = ConnectionType.USB_OTG,
            protocol = PrinterProtocol.USB_RAW
        )
        val captNote = UniversalPrinterDrivers.detectProprietaryLimitation(canonCapt)
        assertTrue(captNote.contains("CAPT", ignoreCase = true))

        val hp1020 = DiscoveredPrinter(
            id = "usb_1020",
            name = "HP LaserJet 1020",
            model = "LaserJet 1020",
            manufacturer = "HP",
            isHpPrinter = true,
            connectionType = ConnectionType.USB_OTG,
            protocol = PrinterProtocol.USB_RAW
        )
        val hpNote = UniversalPrinterDrivers.detectProprietaryLimitation(hp1020)
        assertTrue(hpNote.contains("host-based", ignoreCase = true))
    }

    @Test
    fun pwgPageHeader_matchesPwg5102_4BinarySpecFor300DpiA4() {
        val width = 2480
        val height = 3508
        val header = PrinterLanguageEncoders.buildPwgPageHeader(
            widthPx = width,
            heightPx = height,
            dpi = 300,
            bitsPerColor = 8,
            bitsPerPixel = 24,
            bytesPerLine = width * 3,
            colorSpace = 19,
            numColors = 3,
            pageWidthPt = PaperSize.A4.widthPoints,
            pageHeightPt = PaperSize.A4.heightPoints,
            duplex = true,
            tumble = false,
            totalPageCount = 2
        )

        assertEquals(1796, header.size)
        val magic = String(header, 0, 9, StandardCharsets.US_ASCII)
        assertEquals("PwgRaster", magic)

        val bb = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        assertEquals(1, bb.getInt(272)) // Duplex
        assertEquals(300, bb.getInt(276)) // X DPI
        assertEquals(300, bb.getInt(280)) // Y DPI
        assertEquals(PaperSize.A4.widthPoints, bb.getInt(352))
        assertEquals(PaperSize.A4.heightPoints, bb.getInt(356))
        assertEquals(width, bb.getInt(372))
        assertEquals(height, bb.getInt(376))
        assertEquals(8, bb.getInt(384)) // bitsPerColor
        assertEquals(24, bb.getInt(388)) // bitsPerPixel
        assertEquals(width * 3, bb.getInt(392)) // bytesPerLine
        assertEquals(19, bb.getInt(400)) // SRGB
        assertEquals(3, bb.getInt(420)) // numColors
        assertEquals(2, bb.getInt(460)) // PwgTotalPageCount (cupsInteger[0])
        assertEquals(1, bb.getInt(464)) // CrossFeedTransform
        assertEquals(1, bb.getInt(468)) // FeedTransform
    }

    @Test
    fun ippCodec_supportsSafeMinimalHeaderAndCreateJobAttributes() {
        val opts = PrintJobOptions(
            copies = 2,
            paperSize = PaperSize.A4,
            colorMode = ColorMode.COLOR,
            duplexMode = DuplexMode.TWO_SIDED_LONG
        )

        val extended = IppCodec.buildPrintJobHeader(
            printerUri = "ipp://192.168.223.1:631/ipp/print",
            jobName = "Test",
            documentFormat = "image/pwg-raster",
            options = opts,
            includeExtendedJobAttributes = true,
            supportsDuplex = true,
            supportsColor = true
        )
        val minimal = IppCodec.buildPrintJobHeader(
            printerUri = "ipp://192.168.223.1:631/ipp/print",
            jobName = "Test",
            documentFormat = "image/pwg-raster",
            options = opts,
            includeExtendedJobAttributes = false
        )

        assertTrue(extended.size > minimal.size)
        val extendedAscii = String(extended, StandardCharsets.ISO_8859_1)
        val minimalAscii = String(minimal, StandardCharsets.ISO_8859_1)
        assertTrue(extendedAscii.contains("sides"))
        assertTrue(extendedAscii.contains("copies"))
        assertFalse(minimalAscii.contains("sides"))
        assertTrue(minimalAscii.contains("image/pwg-raster"))

        val createJob = IppCodec.buildCreateJob(
            printerUri = "ipp://192.168.223.1:631/ipp/print",
            jobName = "SmartTankJob",
            options = opts,
            includeExtendedJobAttributes = true,
            supportsDuplex = false,
            supportsColor = true
        )
        val createAscii = String(createJob, StandardCharsets.ISO_8859_1)
        assertTrue(createAscii.contains("SmartTankJob"))
        assertFalse(createAscii.contains("sides")) // omitted when supportsDuplex = false
    }

    @Test
    fun wifiNetworkBinder_helpersHandlePrivateAndWifiDirectAddresses() {
        assertEquals("192.168.223", WifiNetworkBinder.extractSlash24("192.168.223.1"))
        assertEquals("192.168.49", WifiNetworkBinder.extractSlash24("192.168.49.1"))
        assertTrue(WifiNetworkBinder.isPrivateOrLinkLocalIp("192.168.223.1"))
        assertTrue(WifiNetworkBinder.isPrivateOrLinkLocalIp("10.0.0.15"))
        assertTrue(WifiNetworkBinder.isPrivateOrLinkLocalIp("172.16.4.2"))
        assertTrue(WifiNetworkBinder.isPrivateOrLinkLocalIp("169.254.10.20"))
        assertFalse(WifiNetworkBinder.isPrivateOrLinkLocalIp("8.8.8.8"))
        assertTrue(WifiNetworkBinder.isPrivateOrLinkLocalHost("HP580.local"))
        assertFalse(WifiNetworkBinder.isPrivateOrLinkLocalHost("example.com"))

        // Little-endian int for 192.168.223.1 -> (1 shl 24) or (223 shl 16) or (168 shl 8) or 192
        val rawInt = (1 shl 24) or (223 shl 16) or (168 shl 8) or 192
        assertEquals("192.168.223.1", WifiNetworkBinder.intToIpv4(rawInt))
    }

    @Test
    fun diagnosticsClassifier_mapsRealHardwareAndWifiDirectErrors() {
        val smartTank = DiscoveredPrinter(
            id = "hp580",
            name = "HP Smart Tank 580-590",
            model = "HP Smart Tank 580-590",
            manufacturer = "HP",
            isHpPrinter = true,
            connectionType = ConnectionType.WIFI_DIRECT,
            protocol = PrinterProtocol.IPP_EVERYWHERE,
            ipAddress = "192.168.223.1"
        )

        val (wdSummary, wdFixes) = PrinterDiagnosticsEngine.classifyPrintError(
            "No IPP (631) or Raw Socket (9100) printer responded at 192.168.223.1",
            smartTank
        )
        assertTrue(wdSummary.contains("192.168.223.1"))
        assertTrue(wdFixes.any { it.contains("DIRECT-", ignoreCase = true) })

        val (paperSummary, paperFixes) = PrinterDiagnosticsEngine.classifyPrintError("Printer error: media-empty", smartTank)
        assertTrue(paperSummary.contains("paper", ignoreCase = true))
        assertTrue(paperFixes.isNotEmpty())

        val (fmtSummary, fmtFixes) = PrinterDiagnosticsEngine.classifyPrintError("IPP error 0x040A document-format-not-supported", smartTank)
        assertTrue(fmtSummary.contains("language", ignoreCase = true))
        assertTrue(fmtFixes.isNotEmpty())

        val (usbSummary, _) = PrinterDiagnosticsEngine.classifyPrintError("USB permission required for HP Smart Tank", null)
        assertTrue(usbSummary.contains("USB", ignoreCase = true))

        val (btSummary, _) = PrinterDiagnosticsEngine.classifyPrintError("Bluetooth RFCOMM socket closed", null)
        assertTrue(btSummary.contains("Bluetooth", ignoreCase = true))

        assertNotNull(PrinterDiagnosticsEngine.classifyPrintError("Printer busy 0x0507", smartTank).first)
    }
}
