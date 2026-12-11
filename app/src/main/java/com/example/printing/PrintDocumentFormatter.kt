package com.example.printing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.roundToInt
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.data.model.ColorMode
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PaperSize
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintOrientation
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Formats documents into native printer-ready payloads:
 * - Native PDF (application/pdf) for IPP Everywhere / HP Smart Tank / AirPrint printers
 * - Native JPEG (image/jpeg) for photo-capable IPP printers
 * - Genuine PWG Raster (image/pwg-raster, PWG 5102.4 "RaS2" + 1796-byte header + PackBits)
 * - Native Printer Test Page PDF Generator
 */
object PrintDocumentFormatter {

    data class PreparedPayload(
        val file: File,
        val mimeType: String,
        val pageCount: Int,
        val isTemporary: Boolean,
        val language: com.example.data.model.PrinterLanguage = com.example.data.model.PrinterLanguage.PDF,
        val driverName: String = "Universal IPP Driver"
    )

    fun countDocumentPages(file: File, mimeType: String): Int {
        if (mimeType == "application/pdf" || file.extension.equals("pdf", ignoreCase = true)) {
            return runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer -> renderer.pageCount.coerceAtLeast(1) }
                }
            }.getOrDefault(1)
        }
        return 1
    }

    fun preparePayloadForPrinter(
        context: Context,
        sourceFile: File,
        sourceMime: String,
        printer: DiscoveredPrinter,
        options: PrintJobOptions,
        overrideLanguage: com.example.data.model.PrinterLanguage? = null
    ): PreparedPayload {
        val selection = UniversalPrinterDrivers.selectBestDriverAndLanguage(printer, sourceMime, options)
        val targetLanguage = overrideLanguage ?: selection.preferredLanguage
        return preparePayloadForLanguage(
            context = context,
            sourceFile = sourceFile,
            sourceMime = sourceMime,
            language = targetLanguage,
            driverName = selection.driverName,
            dpi = selection.preferredDpi,
            thermalWidthPx = selection.thermalPaperWidthPx,
            options = options
        )
    }

    fun preparePayloadForLanguage(
        context: Context,
        sourceFile: File,
        sourceMime: String,
        language: com.example.data.model.PrinterLanguage,
        driverName: String,
        dpi: Int = 300,
        thermalWidthPx: Int = 384,
        options: PrintJobOptions
    ): PreparedPayload {
        val isPdf = sourceMime.equals("application/pdf", ignoreCase = true) ||
            sourceFile.extension.equals("pdf", ignoreCase = true)
        val totalSourcePages = countDocumentPages(sourceFile, sourceMime)
        val selectedPages = parsePageRange(options.pageRangeText, totalSourcePages)
        val grayscale = options.colorMode == ColorMode.GRAYSCALE
        val landscape = options.orientation == PrintOrientation.LANDSCAPE

        return when (language) {
            com.example.data.model.PrinterLanguage.PDF,
            com.example.data.model.PrinterLanguage.OCTET_STREAM -> {
                if (isPdf &&
                    selectedPages.size == totalSourcePages &&
                    options.colorMode == ColorMode.COLOR &&
                    options.orientation == PrintOrientation.PORTRAIT
                ) {
                    PreparedPayload(sourceFile, language.mimeType, totalSourcePages, false, language, driverName)
                } else {
                    val renderedPdf = if (isPdf) {
                        renderSelectedPdfPages(context, sourceFile, selectedPages, options)
                    } else {
                        wrapImageIntoPdf(context, sourceFile, options)
                    }
                    PreparedPayload(renderedPdf, language.mimeType, selectedPages.size.coerceAtLeast(1), true, language, driverName)
                }
            }

            com.example.data.model.PrinterLanguage.JPEG -> {
                val out = if (isPdf) {
                    val bmps = renderPageBitmapsForDocument(sourceFile, true, listOf(selectedPages.firstOrNull() ?: 0), options.paperSize, dpi, landscape)
                    val jpg = File(context.cacheDir, "job_${System.currentTimeMillis()}.jpg")
                    FileOutputStream(jpg).use { fos ->
                        bmps.firstOrNull()?.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                    }
                    bmps.forEach { it.recycle() }
                    jpg
                } else {
                    ensureJpegFile(context, sourceFile, grayscale)
                }
                PreparedPayload(out, "image/jpeg", 1, out != sourceFile, language, driverName)
            }

            com.example.data.model.PrinterLanguage.PNG -> {
                val bmps = renderPageBitmapsForDocument(sourceFile, isPdf, listOf(selectedPages.firstOrNull() ?: 0), options.paperSize, dpi, landscape)
                val png = File(context.cacheDir, "job_${System.currentTimeMillis()}.png")
                FileOutputStream(png).use { fos ->
                    bmps.firstOrNull()?.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                bmps.forEach { it.recycle() }
                PreparedPayload(png, "image/png", 1, true, language, driverName)
            }

            else -> {
                val renderDpi = when (language) {
                    com.example.data.model.PrinterLanguage.ESC_POS,
                    com.example.data.model.PrinterLanguage.ZPL,
                    com.example.data.model.PrinterLanguage.EPL,
                    com.example.data.model.PrinterLanguage.CPCL,
                    com.example.data.model.PrinterLanguage.TSPL -> 203
                    com.example.data.model.PrinterLanguage.POSTSCRIPT -> 150
                    else -> dpi
                }
                val bitmaps = renderPageBitmapsForDocument(sourceFile, isPdf, selectedPages, options.paperSize, renderDpi, landscape)
                if (bitmaps.isEmpty()) error("Document rendering produced 0 pages")
                val bytes = try {
                    when (language) {
                        com.example.data.model.PrinterLanguage.PWG_RASTER ->
                            PrinterLanguageEncoders.encodePwgRaster(bitmaps, renderDpi, grayscale, options.paperSize, options.duplexMode)
                        com.example.data.model.PrinterLanguage.APPLE_URF ->
                            PrinterLanguageEncoders.encodeAppleUrf(bitmaps, renderDpi, grayscale, options.duplexMode)
                        com.example.data.model.PrinterLanguage.PCLM ->
                            PrinterLanguageEncoders.encodePclm(bitmaps, renderDpi, options.paperSize)
                        com.example.data.model.PrinterLanguage.PCL_3 ->
                            PrinterLanguageEncoders.encodePclRaster(bitmaps, renderDpi, options.paperSize, pclLevel5 = false)
                        com.example.data.model.PrinterLanguage.PCL_5 ->
                            PrinterLanguageEncoders.encodePclRaster(bitmaps, renderDpi, options.paperSize, pclLevel5 = true)
                        com.example.data.model.PrinterLanguage.PCL_6 ->
                            PrinterLanguageEncoders.encodePcl6Job(bitmaps, renderDpi, options.paperSize, options)
                        com.example.data.model.PrinterLanguage.POSTSCRIPT ->
                            PrinterLanguageEncoders.encodePostScript(bitmaps, grayscale, options.paperSize)
                        com.example.data.model.PrinterLanguage.ESC_P ->
                            PrinterLanguageEncoders.encodeEscP(bitmaps)
                        com.example.data.model.PrinterLanguage.ESC_POS ->
                            PrinterLanguageEncoders.encodeEscPos(bitmaps, thermalWidthPx)
                        com.example.data.model.PrinterLanguage.ZPL ->
                            PrinterLanguageEncoders.encodeZpl(bitmaps, thermalWidthPx)
                        com.example.data.model.PrinterLanguage.EPL ->
                            PrinterLanguageEncoders.encodeEpl(bitmaps, thermalWidthPx)
                        com.example.data.model.PrinterLanguage.CPCL ->
                            PrinterLanguageEncoders.encodeCpcl(bitmaps, thermalWidthPx)
                        com.example.data.model.PrinterLanguage.TSPL ->
                            PrinterLanguageEncoders.encodeTspl(bitmaps, thermalWidthPx)
                        else -> PrinterLanguageEncoders.encodePwgRaster(bitmaps, renderDpi, grayscale, options.paperSize, options.duplexMode)
                    }
                } finally {
                    bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                }
                val ext = language.name.lowercase()
                val outFile = File(context.cacheDir, "print_${ext}_${System.currentTimeMillis()}.bin")
                FileOutputStream(outFile).use { it.write(bytes) }
                PreparedPayload(outFile, language.mimeType, selectedPages.size.coerceAtLeast(1), true, language, driverName)
            }
        }
    }

    private fun renderPageBitmapsForDocument(
        sourceFile: File,
        isPdf: Boolean,
        selectedPages: List<Int>,
        paperSize: PaperSize,
        dpi: Int,
        landscape: Boolean
    ): List<Bitmap> {
        if (isPdf) {
            return renderPdfBitmaps(sourceFile, selectedPages, paperSize, dpi, landscape)
        }
        val raw = BitmapFactory.decodeFile(sourceFile.absolutePath) ?: return emptyList()
        val wMm = if (landscape) paperSize.heightMm else paperSize.widthMm
        val hMm = if (landscape) paperSize.widthMm else paperSize.heightMm
        val targetW = (wMm * dpi / 25.4f).roundToInt().coerceIn(300, 2550)
        val targetH = (hMm * dpi / 25.4f).roundToInt().coerceIn(400, 3600)
        val pageBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(pageBmp)
        drawBitmapCentered(canvas, raw, targetW, targetH, grayscale = false)
        raw.recycle()
        return listOf(pageBmp)
    }

    /**
     * Backward-compatible delegate to PrinterLanguageEncoders.encodePwgRaster.
     */
    fun encodeBitmapsToPwgRaster(
        bitmaps: List<Bitmap>,
        dpi: Int = 300,
        grayscale: Boolean = false
    ): ByteArray = PrinterLanguageEncoders.encodePwgRaster(bitmaps, dpi, grayscale)

    fun buildPwgPageHeader(
        widthPx: Int,
        heightPx: Int,
        dpi: Int,
        bitsPerColor: Int,
        bitsPerPixel: Int,
        bytesPerLine: Int,
        colorSpace: Int,
        numColors: Int
    ): ByteArray = PrinterLanguageEncoders.buildPwgPageHeader(
        widthPx, heightPx, dpi, bitsPerColor, bitsPerPixel, bytesPerLine, colorSpace, numColors
    )

    fun generatePrinterTestPage(context: Context, printer: DiscoveredPrinter): File {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 at 72 DPI
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas

        val bgPaint = Paint().apply { color = Color.WHITE }
        canvas.drawRect(0f, 0f, 595f, 842f, bgPaint)

        // Header banner
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#155EEF") }
        canvas.drawRoundRect(RectF(40f, 40f, 555f, 130f), 14f, 14f, headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("EASY PRINT — PRINTER TEST PAGE", 60f, 82f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D9E6FF")
            textSize = 12f
        }
        canvas.drawText("Native Direct Printing Engine • Made By Mandeep • 100% Offline", 60f, 108f, subPaint)

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 13f
        }
        val boldPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val rows = listOf(
            "Printer Name" to printer.name,
            "Model" to printer.model.ifBlank { "Standard Compatible Printer" },
            "Connection" to printer.connectionType.label,
            "Protocol" to printer.protocol.label,
            "Endpoint" to if (printer.ipAddress.isNotBlank()) "${printer.ipAddress}:${printer.port}${printer.resourcePath}" else printer.usbDeviceName.ifBlank { "USB Host" },
            "Timestamp" to timestamp
        )

        var y = 175f
        rows.forEach { (label, value) ->
            canvas.drawText("$label:", 48f, y, boldPaint)
            canvas.drawText(value, 180f, y, bodyPaint)
            y += 26f
        }

        // CMYK + RGB Color calibration bars
        y += 20f
        canvas.drawText("Color & Alignment Calibration Bars", 48f, y, boldPaint)
        y += 16f
        val barColors = listOf(
            Color.CYAN, Color.MAGENTA, Color.YELLOW, Color.BLACK,
            Color.parseColor("#155EEF"), Color.parseColor("#10B981"), Color.parseColor("#EF4444")
        )
        val barWidth = (555f - 48f) / barColors.size
        barColors.forEachIndexed { idx, color ->
            val p = Paint().apply { this.color = color }
            canvas.drawRect(48f + idx * barWidth, y, 48f + (idx + 1) * barWidth - 6f, y + 48f, p)
        }

        // Alignment hairline grid
        y += 80f
        val gridPaint = Paint().apply {
            color = Color.parseColor("#9CA3AF")
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        canvas.drawRect(48f, y, 547f, y + 140f, gridPaint)
        for (gx in 1..9) {
            val x = 48f + gx * (499f / 10f)
            canvas.drawLine(x, y, x, y + 140f, gridPaint)
        }
        for (gy in 1..3) {
            val lineY = y + gy * 35f
            canvas.drawLine(48f, lineY, 547f, lineY, gridPaint)
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6B7280")
            textSize = 11f
        }
        canvas.drawText("If you can read this page clearly, Easy Print direct printing is working properly.", 48f, 790f, footerPaint)

        doc.finishPage(page)
        val outFile = File(context.cacheDir, "EasyPrint_TestPage_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun parsePageRange(rangeText: String, totalPages: Int): List<Int> {
        if (totalPages <= 0) return emptyList()
        if (rangeText.isBlank()) return (0 until totalPages).toList()
        val result = linkedSetOf<Int>()
        rangeText.split(",").forEach { token ->
            val clean = token.trim()
            if (clean.contains("-")) {
                val parts = clean.split("-")
                val start = parts.getOrNull(0)?.trim()?.toIntOrNull()
                val end = parts.getOrNull(1)?.trim()?.toIntOrNull()
                if (start != null && end != null) {
                    val s = start.coerceIn(1, totalPages)
                    val e = end.coerceIn(1, totalPages)
                    val range = if (s <= e) s..e else e..s
                    range.forEach { result.add(it - 1) }
                }
            } else {
                clean.toIntOrNull()?.let { pageNum ->
                    if (pageNum in 1..totalPages) result.add(pageNum - 1)
                }
            }
        }
        return if (result.isEmpty()) (0 until totalPages).toList() else result.toList()
    }

    fun pageDimensionsPoints(paperSize: PaperSize, orientation: PrintOrientation): Pair<Int, Int> {
        return if (orientation == PrintOrientation.LANDSCAPE) {
            paperSize.heightPoints to paperSize.widthPoints
        } else {
            paperSize.widthPoints to paperSize.heightPoints
        }
    }

    private fun renderSelectedPdfPages(
        context: Context,
        sourcePdf: File,
        pageIndices: List<Int>,
        options: PrintJobOptions
    ): File {
        val outFile = File(context.cacheDir, "print_subset_${System.currentTimeMillis()}.pdf")
        val doc = PdfDocument()
        val (pageW, pageH) = pageDimensionsPoints(options.paperSize, options.orientation)

        ParcelFileDescriptor.open(sourcePdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                pageIndices.forEachIndexed { idx, pageIndex ->
                    if (pageIndex in 0 until renderer.pageCount) {
                        renderer.openPage(pageIndex).use { pdfPage ->
                            val scale = 2.0f
                            val bmp = Bitmap.createBitmap(
                                (pdfPage.width * scale).toInt().coerceIn(200, 2200),
                                (pdfPage.height * scale).toInt().coerceIn(200, 3000),
                                Bitmap.Config.ARGB_8888
                            )
                            bmp.eraseColor(Color.WHITE)
                            pdfPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val outPage = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create())
                            drawBitmapCentered(outPage.canvas, bmp, pageW, pageH, options.colorMode == ColorMode.GRAYSCALE)
                            doc.finishPage(outPage)
                            bmp.recycle()
                        }
                    }
                }
            }
        }
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    private fun wrapImageIntoPdf(context: Context, imageFile: File, options: PrintJobOptions): File {
        val bmp = BitmapFactory.decodeFile(imageFile.absolutePath)
            ?: error("Unable to decode image ${imageFile.name}")
        val doc = PdfDocument()
        val (pageW, pageH) = pageDimensionsPoints(options.paperSize, options.orientation)
        val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
        drawBitmapCentered(page.canvas, bmp, pageW, pageH, options.colorMode == ColorMode.GRAYSCALE)
        doc.finishPage(page)
        bmp.recycle()
        val outFile = File(context.cacheDir, "img_print_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    private fun drawBitmapCentered(
        canvas: Canvas,
        bitmap: Bitmap,
        pageW: Int,
        pageH: Int,
        grayscale: Boolean
    ) {
        canvas.drawColor(Color.WHITE)
        val margin = 18f
        val availW = pageW - margin * 2
        val availH = pageH - margin * 2
        val scale = minOf(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
        val drawW = bitmap.width * scale
        val drawH = bitmap.height * scale
        val left = (pageW - drawW) / 2f
        val top = (pageH - drawH) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (grayscale) {
            val cm = android.graphics.ColorMatrix().apply { setSaturation(0f) }
            paint.colorFilter = android.graphics.ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), paint)
    }

    private fun renderPdfBitmaps(
        sourcePdf: File,
        pageIndices: List<Int>,
        paperSize: PaperSize,
        dpi: Int,
        landscape: Boolean = false
    ): List<Bitmap> {
        val wMm = if (landscape) paperSize.heightMm else paperSize.widthMm
        val hMm = if (landscape) paperSize.widthMm else paperSize.heightMm
        val targetW = (wMm * dpi / 25.4f).roundToInt().coerceIn(300, 2550)
        val targetH = (hMm * dpi / 25.4f).roundToInt().coerceIn(400, 3600)
        val bitmaps = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(sourcePdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (index in pageIndices) {
                    if (index in 0 until renderer.pageCount) {
                        renderer.openPage(index).use { page ->
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            val pageW = page.width.coerceAtLeast(1).toFloat()
                            val pageH = page.height.coerceAtLeast(1).toFloat()
                            val scale = minOf(targetW / pageW, targetH / pageH)
                            val dx = (targetW - pageW * scale) / 2f
                            val dy = (targetH - pageH * scale) / 2f
                            val matrix = Matrix().apply {
                                setScale(scale, scale)
                                postTranslate(dx, dy)
                            }
                            page.render(bmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            bitmaps.add(bmp)
                        }
                    }
                }
            }
        }
        return bitmaps
    }

    private fun ensureJpegFile(context: Context, source: File, grayscale: Boolean = false): File {
        if (!grayscale && source.extension.lowercase() in listOf("jpg", "jpeg")) return source
        val bmp = BitmapFactory.decodeFile(source.absolutePath) ?: return source
        val target = if (grayscale) {
            val g = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(g)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = android.graphics.ColorMatrixColorFilter(
                    android.graphics.ColorMatrix().apply { setSaturation(0f) }
                )
            }
            canvas.drawBitmap(bmp, 0f, 0f, paint)
            bmp.recycle()
            g
        } else {
            bmp
        }
        val out = File(context.cacheDir, "photo_${System.currentTimeMillis()}.jpg")
        FileOutputStream(out).use { target.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        target.recycle()
        return out
    }
}
