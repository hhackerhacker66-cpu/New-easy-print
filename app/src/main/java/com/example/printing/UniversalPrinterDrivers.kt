package com.example.printing

import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrinterLanguage
import com.example.data.model.PrinterProtocol

/**
 * Universal Driver Manager & Printer Language Detection Engine.
 *
 * Covers: HP (including dedicated Smart Tank 580-590 series compatibility module),
 * Canon, Epson, Brother, Samsung, Xerox, Pantum, Ricoh, Kyocera, Lexmark,
 * Dell, Fujifilm, Kodak, Panasonic, Zebra, Star, Bixolon, and standard IPP/Mopria/AirPrint printers.
 */
object UniversalPrinterDrivers {

    data class DriverSelection(
        val manufacturer: String,
        val driverName: String,
        val preferredLanguage: PrinterLanguage,
        val fallbackLanguages: List<PrinterLanguage>,
        val preferredDpi: Int,
        val preferCreateJobSendDoc: Boolean,
        val thermalPaperWidthPx: Int = 384, // 58mm=384px, 80mm=576px at 203 DPI
        val limitationNote: String = ""
    )

    fun identifyManufacturer(name: String, model: String, rawMfg: String? = null, usbVendorId: Int = 0): String {
        when (usbVendorId) {
            0x03F0 -> return "HP"
            0x04A9 -> return "Canon"
            0x04B8 -> return "Epson"
            0x04F9 -> return "Brother"
            0x04E8 -> return "Samsung"
            0x0924 -> return "Xerox"
            0x232B -> return "Pantum"
            0x05CA -> return "Ricoh"
            0x0482 -> return "Kyocera"
            0x043D -> return "Lexmark"
            0x413C -> return "Dell"
            0x04CB -> return "Fujifilm"
            0x040A -> return "Kodak"
            0x04DA -> return "Panasonic"
            0x0A5F -> return "Zebra"
            0x0519 -> return "Star"
            0x1504 -> return "Bixolon"
        }

        val combined = "${rawMfg.orEmpty()} $name $model".lowercase()
        return when {
            combined.contains("hp ") || combined.startsWith("hp") || combined.contains("hewlett") ||
                combined.contains("smart tank") || combined.contains("ink tank") ||
                combined.contains("deskjet") || combined.contains("laserjet") ||
                combined.contains("officejet") || combined.contains("envy") || combined.contains("neverstop") -> "HP"
            combined.contains("canon") || combined.contains("pixma") || combined.contains("imageclass") || combined.contains("maxify") -> "Canon"
            combined.contains("epson") || combined.contains("ecotank") || combined.contains("workforce") || combined.contains("tm-t") -> "Epson"
            combined.contains("brother") || combined.contains("mfc-") || combined.contains("dcp-") || combined.contains("hl-") -> "Brother"
            combined.contains("samsung") || combined.contains("xpress") || combined.contains("proxpress") -> "Samsung"
            combined.contains("xerox") || combined.contains("workcentre") || combined.contains("phaser") || combined.contains("versalink") -> "Xerox"
            combined.contains("pantum") -> "Pantum"
            combined.contains("ricoh") || combined.contains("aficio") || combined.contains("savinn") -> "Ricoh"
            combined.contains("kyocera") || combined.contains("ecosys") || combined.contains("taskalfa") -> "Kyocera"
            combined.contains("lexmark") -> "Lexmark"
            combined.contains("dell") -> "Dell"
            combined.contains("fujifilm") || combined.contains("fuji xerox") || combined.contains("apeos") -> "Fujifilm"
            combined.contains("kodak") -> "Kodak"
            combined.contains("panasonic") -> "Panasonic"
            combined.contains("zebra") || combined.contains("zd") || combined.contains("zq") || combined.contains("gk420") -> "Zebra"
            combined.contains("star ") || combined.contains("tsp") -> "Star"
            combined.contains("bixolon") || combined.contains("spp-r") -> "Bixolon"
            combined.contains("tsc") || combined.contains("xprinter") || combined.contains("rongta") ||
                combined.contains("pos-") || combined.contains("mpt-") || combined.contains("bt-58") ||
                combined.contains("thermal") || combined.contains("receipt") -> "Thermal/Label"
            else -> rawMfg?.takeIf { it.isNotBlank() } ?: "Universal IPP"
        }
    }

    /**
     * Checks whether a printer belongs to the HP Smart Tank 580-590 (or Ink Tank / DeskJet raster-first) series.
     */
    fun isHpSmartTankOrRasterSeries(printer: DiscoveredPrinter): Boolean {
        val text = "${printer.name} ${printer.model}".lowercase()
        return text.contains("smart tank") ||
            text.contains("ink tank") ||
            text.contains("deskjet") ||
            text.contains("envy") ||
            (printer.isHpPrinter && text.contains("580")) ||
            (printer.isHpPrinter && text.contains("590")) ||
            (printer.isHpPrinter && text.contains("585")) ||
            (printer.isHpPrinter && text.contains("581"))
    }

    /**
     * Identifies legacy host-based/GDI-only printers that strictly require proprietary vendor firmware/drivers.
     */
    fun detectProprietaryLimitation(printer: DiscoveredPrinter): String {
        val text = "${printer.name} ${printer.model} ${printer.supportedFormats.joinToString(" ")}".lowercase()
        return when {
            text.contains("lbp2900") || text.contains("lbp3000") || text.contains("capt") ->
                "Canon CAPT host-based firmware requires a proprietary Windows/Linux CAPT driver and does not accept standard IPP/PDF/PCL."
            text.contains("laserjet 1018") || text.contains("laserjet 1020") || text.contains("laserjet 1005") ->
                "Legacy HP Zenographics/host-based firmware requires a proprietary firmware upload over USB on boot."
            text.contains("spl") && printer.supportedFormats.none { it.contains("pdf", true) || it.contains("pwg", true) || it.contains("pcl", true) } ->
                "This printer advertises proprietary SPL-only mode without PDF/PCL/PWG Raster support."
            else -> ""
        }
    }

    /**
     * Selects the optimal modular driver, primary printer language, fallback languages, and DPI
     * based on manufacturer, model, connection type, and verified advertised formats.
     */
    fun selectBestDriverAndLanguage(
        printer: DiscoveredPrinter,
        sourceMime: String,
        options: PrintJobOptions
    ): DriverSelection {
        val mfg = identifyManufacturer(printer.name, printer.model, printer.manufacturer, printer.usbVendorId)
        val advertised = printer.supportedFormats.map { it.lowercase().trim() }
        val text = "${printer.name} ${printer.model}".lowercase()
        val limitation = detectProprietaryLimitation(printer)

        // 1. Bluetooth Classic SPP / BLE thermal & label printers
        if (printer.connectionType == ConnectionType.BLUETOOTH_SPP || printer.connectionType == ConnectionType.BLUETOOTH_BLE) {
            val is80mm = text.contains("80") || text.contains("3inch") || text.contains("3\"") || text.contains("rpp300")
            val widthPx = if (is80mm) 576 else 384
            return when {
                text.contains("zebra") || text.contains("zpl") || text.contains("zd") || text.contains("zq") ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "Zebra ZPL II Direct Bluetooth Driver",
                        preferredLanguage = PrinterLanguage.ZPL,
                        fallbackLanguages = listOf(PrinterLanguage.CPCL, PrinterLanguage.EPL, PrinterLanguage.ESC_POS),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
                text.contains("cpcl") || text.contains("bixolon") ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "CPCL Mobile Bluetooth Printer Driver",
                        preferredLanguage = PrinterLanguage.CPCL,
                        fallbackLanguages = listOf(PrinterLanguage.ESC_POS, PrinterLanguage.ZPL),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
                text.contains("tsc") || text.contains("tspl") || text.contains("label") || text.contains("gp-") ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "TSPL Label Bluetooth Printer Driver",
                        preferredLanguage = PrinterLanguage.TSPL,
                        fallbackLanguages = listOf(PrinterLanguage.ZPL, PrinterLanguage.ESC_POS),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
                else ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "ESC/POS Universal Bluetooth Thermal Driver",
                        preferredLanguage = PrinterLanguage.ESC_POS,
                        fallbackLanguages = listOf(PrinterLanguage.CPCL, PrinterLanguage.ZPL, PrinterLanguage.TSPL),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
            }
        }

        // 2. HP Smart Tank 580-590 & HP Ink Tank / DeskJet Compatibility Module
        if (isHpSmartTankOrRasterSeries(printer)) {
            val supportsPdf = advertised.any { it.contains("application/pdf") }
            val supportsPwg = advertised.any { it.contains("pwg-raster") }
            val supportsUrf = advertised.any { it.contains("image/urf") }
            val supportsPclm = advertised.any { it.contains("pclm") }
            val supportsJpeg = advertised.any { it.contains("image/jpeg") }

            val ordered = buildList {
                // HP Smart Tank 580-590 natively excels with PWG Raster (300 DPI), Apple URF, PCLm, and JPEG.
                // Never send raw PDF unless the printer explicitly advertised application/pdf!
                if (supportsPwg) add(PrinterLanguage.PWG_RASTER)
                if (supportsUrf) add(PrinterLanguage.APPLE_URF)
                if (supportsPclm) add(PrinterLanguage.PCLM)
                if (supportsPdf) add(PrinterLanguage.PDF)
                if (supportsJpeg && sourceMime.startsWith("image/")) add(PrinterLanguage.JPEG)
                if (isEmpty()) {
                    // When capabilities couldn't be queried (e.g., USB raw or partial mDNS):
                    // PWG Raster 300 DPI + PCLm + URF are universally accepted by Smart Tank 580-590!
                    if (printer.protocol == PrinterProtocol.RAW_9100 || printer.protocol == PrinterProtocol.USB_RAW) {
                        add(PrinterLanguage.PCL_3)
                        add(PrinterLanguage.PCLM)
                        add(PrinterLanguage.PWG_RASTER)
                        add(PrinterLanguage.PDF)
                    } else {
                        add(PrinterLanguage.PWG_RASTER)
                        add(PrinterLanguage.APPLE_URF)
                        add(PrinterLanguage.PCLM)
                        add(PrinterLanguage.JPEG)
                        add(PrinterLanguage.PDF)
                    }
                } else {
                    // Ensure solid fallbacks if primary is rejected
                    listOf(
                        PrinterLanguage.PWG_RASTER,
                        PrinterLanguage.APPLE_URF,
                        PrinterLanguage.PCLM,
                        PrinterLanguage.JPEG,
                        PrinterLanguage.PDF
                    ).forEach { if (it !in this) add(it) }
                }
            }

            return DriverSelection(
                manufacturer = "HP",
                driverName = "HP Smart Tank / IPP Raster Compatibility Driver",
                preferredLanguage = ordered.first(),
                fallbackLanguages = ordered.drop(1),
                preferredDpi = 300,
                preferCreateJobSendDoc = printer.protocol != PrinterProtocol.IPP_1_1,
                limitationNote = limitation
            )
        }

        // 3. Dedicated Label / Thermal USB or Network Printers
        if (mfg == "Zebra" || mfg == "Star" || mfg == "Bixolon" || mfg == "Thermal/Label" ||
            advertised.any { it.contains("zpl") || it.contains("epl") || it.contains("tspl") || it.contains("escpos") }
        ) {
            val primary = when {
                advertised.any { it.contains("zpl") } || mfg == "Zebra" -> PrinterLanguage.ZPL
                advertised.any { it.contains("epl") } -> PrinterLanguage.EPL
                advertised.any { it.contains("tspl") } -> PrinterLanguage.TSPL
                advertised.any { it.contains("cpcl") } -> PrinterLanguage.CPCL
                else -> PrinterLanguage.ESC_POS
            }
            return DriverSelection(
                manufacturer = mfg,
                driverName = "$mfg Thermal / Label Driver",
                preferredLanguage = primary,
                fallbackLanguages = listOf(PrinterLanguage.ESC_POS, PrinterLanguage.ZPL, PrinterLanguage.TSPL).filterNot { it == primary },
                preferredDpi = 203,
                preferCreateJobSendDoc = false,
                thermalPaperWidthPx = 576
            )
        }

        // 4. Capability-Driven Language Detection from IPP / mDNS / IEEE-1284 advertised formats
        val detectedFromPrinter = buildList {
            if (advertised.any { it.contains("application/pdf") || it == "pdf" }) add(PrinterLanguage.PDF)
            if (advertised.any { it.contains("pwg-raster") || it.contains("pwg") }) add(PrinterLanguage.PWG_RASTER)
            if (advertised.any { it.contains("image/urf") || it == "urf" }) add(PrinterLanguage.APPLE_URF)
            if (advertised.any { it.contains("pclm") }) add(PrinterLanguage.PCLM)
            if (advertised.any { it.contains("postscript") || it == "ps" }) add(PrinterLanguage.POSTSCRIPT)
            if (advertised.any { it.contains("pclxl") || it.contains("pcl6") || it.contains("pcl 6") }) add(PrinterLanguage.PCL_6)
            if (advertised.any { it.contains("pcl5") || it.contains("pcl 5") || it.contains("vnd.hp-pcl") }) add(PrinterLanguage.PCL_5)
            if (advertised.any { it.contains("pcl3") || it.contains("pcl 3") }) add(PrinterLanguage.PCL_3)
            if (advertised.any { it.contains("esc/p") || it.contains("escp") }) add(PrinterLanguage.ESC_P)
            if (advertised.any { it.contains("image/jpeg") || it.contains("jpeg") }) add(PrinterLanguage.JPEG)
            if (advertised.any { it.contains("image/png") || it.contains("png") }) add(PrinterLanguage.PNG)
        }

        // 5. Manufacturer-Aware Driver Defaults when format list is partial or Raw/LPR/USB
        val isRawLike = printer.protocol in listOf(
            PrinterProtocol.RAW_9100,
            PrinterProtocol.LPR_515,
            PrinterProtocol.USB_RAW
        )

        val defaultOrder: List<PrinterLanguage> = when (mfg) {
            "HP" -> if (isRawLike) {
                listOf(PrinterLanguage.PDF, PrinterLanguage.PCL_6, PrinterLanguage.PCL_5, PrinterLanguage.PCL_3, PrinterLanguage.POSTSCRIPT)
            } else {
                listOf(PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.PCLM, PrinterLanguage.JPEG)
            }
            "Epson" -> if (isRawLike) {
                listOf(PrinterLanguage.ESC_P, PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER)
            } else {
                listOf(PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.PDF, PrinterLanguage.JPEG)
            }
            "Canon" -> if (isRawLike) {
                listOf(PrinterLanguage.PDF, PrinterLanguage.PCL_5, PrinterLanguage.POSTSCRIPT)
            } else {
                listOf(PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.JPEG)
            }
            "Brother", "Samsung", "Xerox", "Pantum", "Ricoh", "Kyocera", "Lexmark", "Dell", "Fujifilm", "Panasonic" ->
                if (isRawLike) {
                    listOf(PrinterLanguage.PDF, PrinterLanguage.PCL_6, PrinterLanguage.PCL_5, PrinterLanguage.POSTSCRIPT)
                } else {
                    listOf(PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.POSTSCRIPT, PrinterLanguage.PCL_6)
                }
            "Kodak" -> listOf(PrinterLanguage.JPEG, PrinterLanguage.PWG_RASTER, PrinterLanguage.PDF)
            else -> listOf(PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.PCLM, PrinterLanguage.JPEG)
        }

        val combined = (detectedFromPrinter + defaultOrder).distinct()
        val dpi = when (options.quality.dpi) {
            150 -> if (combined.first() in listOf(PrinterLanguage.APPLE_URF, PrinterLanguage.PCLM)) 300 else 150
            else -> 300
        }

        val driverLabel = when (mfg) {
            "HP" -> "HP Universal IPP / PCL Driver"
            "Canon" -> "Canon PIXMA / imageCLASS Universal Driver"
            "Epson" -> "Epson EcoTank / ESC-P & IPP Driver"
            "Brother" -> "Brother Universal IPP / PCL6 Driver"
            "Samsung" -> "Samsung Universal PCL / IPP Driver"
            "Xerox" -> "Xerox PostScript / IPP Everywhere Driver"
            "Pantum" -> "Pantum IPP / PCL6 Driver"
            "Ricoh" -> "Ricoh PCL / PostScript / IPP Driver"
            "Kyocera" -> "Kyocera ECOSYS IPP / PCL / LPR Driver"
            "Lexmark" -> "Lexmark Universal IPP / PCL6 Driver"
            "Dell" -> "Dell Universal PCL / PostScript Driver"
            "Fujifilm" -> "Fujifilm Apeos IPP / PostScript Driver"
            "Kodak" -> "Kodak Photo JPEG / PWG Raster Driver"
            "Panasonic" -> "Panasonic Universal IPP / PCL Driver"
            else -> "Universal IPP Everywhere / Mopria Driver"
        }

        return DriverSelection(
            manufacturer = mfg,
            driverName = driverLabel,
            preferredLanguage = combined.first(),
            fallbackLanguages = combined.drop(1),
            preferredDpi = dpi,
            preferCreateJobSendDoc = printer.protocol == PrinterProtocol.IPP_EVERYWHERE || printer.protocol == PrinterProtocol.IPPS,
            limitationNote = limitation
        )
    }
}
