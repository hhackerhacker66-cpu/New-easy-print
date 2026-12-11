package com.example.autoprint

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.data.local.AutoPrintOrderEntity
import com.example.data.model.AppSettings
import com.example.engine.IdCardAadhaarEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Processes incoming Auto Print customer orders into exact print-ready PDFs:
 * - A4 Printing (PDF or Photo with crop, rotate, resize, B&W or Color)
 * - Passport-Size Photo Printing (Standard 35x45mm 8-photo grid on A4)
 * - ID Card Printing (Standard ISO CR80 85.6x54mm Front + optional Back on A4)
 * Also computes authoritative counter pricing and generates owner dashboard preview bitmaps.
 */
object AutoPrintDocumentProcessor {

    fun calculateTotalPrice(
        printType: String,
        colorMode: String,
        pageCount: Int,
        copies: Int,
        settings: AppSettings
    ): Double {
        val safePages = pageCount.coerceIn(1, 500)
        val safeCopies = copies.coerceIn(1, 50)
        val raw = when (printType.uppercase()) {
            "PASSPORT_PHOTO" -> settings.pricePassportSheet * safeCopies
            "ID_CARD" -> settings.priceIdCardSheet * safeCopies
            else -> {
                val perPage = if (colorMode.equals("COLOR", ignoreCase = true)) {
                    settings.pricePerPageColor
                } else {
                    settings.pricePerPageBw
                }
                perPage * safePages * safeCopies
            }
        }
        return (raw * 100.0).roundToInt() / 100.0
    }

    fun inspectPdfPageCount(file: File): Int {
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount.coerceAtLeast(1) }
            }
        }.getOrDefault(1)
    }

    suspend fun renderPdfFirstPageBitmap(file: File, targetWidth: Int = 540): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (renderer.pageCount <= 0) return@withContext null
                        renderer.openPage(0).use { page ->
                            val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
                            val w = targetWidth.coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }
            }.getOrNull()
        }

    suspend fun renderOrderPreviewBitmap(order: AutoPrintOrderEntity, maxWidth: Int = 520): Bitmap? =
        withContext(Dispatchers.IO) {
            val file = File(order.filePath)
            if (!file.exists()) return@withContext null
            val baseBmp = if (order.mimeType.equals("application/pdf", ignoreCase = true) ||
                file.extension.equals("pdf", ignoreCase = true)
            ) {
                renderPdfFirstPageBitmap(file, maxWidth)
            } else {
                decodeSampledBitmap(file, maxWidth)
            } ?: return@withContext null

            val transformed = applyCropAndRotate(
                source = baseBmp,
                cropLeft = order.cropLeft,
                cropTop = order.cropTop,
                cropRight = order.cropRight,
                cropBottom = order.cropBottom,
                rotationDegrees = order.rotationDegrees
            )
            if (transformed != baseBmp) baseBmp.recycle()

            if (order.colorMode.equals("BW", ignoreCase = true)) {
                toGrayscale(transformed).also { transformed.recycle() }
            } else transformed
        }

    /**
     * Generates the final print-ready A4 PDF applying all customer edits (crop, rotate, resize,
     * B&W / Color, A4 / Passport Photo 35x45mm grid / ID Card CR80 layout) ready for USB printing.
     */
    suspend fun buildPrintReadyPdf(
        order: AutoPrintOrderEntity,
        outputDir: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val srcFile = File(order.filePath)
            require(srcFile.exists()) { "Customer uploaded file not found" }
            outputDir.mkdirs()

            val outPdf = File(outputDir, "print_${order.orderCode}_${System.currentTimeMillis() % 10000}.pdf")
            val isGrayscale = order.colorMode.equals("BW", ignoreCase = true)
            val isPdf = order.mimeType.equals("application/pdf", ignoreCase = true) ||
                srcFile.extension.equals("pdf", ignoreCase = true)
            val scaleFactor = (order.scalePercent.coerceIn(50, 100)) / 100f

            when (order.printType.uppercase()) {
                "PASSPORT_PHOTO" -> {
                    val rawBmp = if (isPdf) renderPdfFirstPageBitmap(srcFile, 1200)
                    else BitmapFactory.decodeFile(srcFile.absolutePath)
                    requireNotNull(rawBmp) { "Unable to decode photo for passport printing" }
                    val edited = applyCropAndRotate(
                        rawBmp, order.cropLeft, order.cropTop, order.cropRight, order.cropBottom, order.rotationDegrees
                    )
                    if (edited != rawBmp) rawBmp.recycle()
                    val finalBmp = if (isGrayscale) toGrayscale(edited).also { edited.recycle() } else edited
                    createPassportPhotoGridPdf(finalBmp, outPdf, scaleFactor)
                    finalBmp.recycle()
                }

                "ID_CARD" -> {
                    val rawFront = if (isPdf) renderPdfFirstPageBitmap(srcFile, 1200)
                    else BitmapFactory.decodeFile(srcFile.absolutePath)
                    requireNotNull(rawFront) { "Unable to decode ID card front image" }
                    val frontEdited = applyCropAndRotate(
                        rawFront, order.cropLeft, order.cropTop, order.cropRight, order.cropBottom, order.rotationDegrees
                    )
                    if (frontEdited != rawFront) rawFront.recycle()
                    val frontFinal = if (isGrayscale) toGrayscale(frontEdited).also { frontEdited.recycle() } else frontEdited

                    val backFile = order.backFilePath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                    val backFinal = backFile?.let { bf ->
                        BitmapFactory.decodeFile(bf.absolutePath)?.let { rawBack ->
                            if (isGrayscale) toGrayscale(rawBack).also { rawBack.recycle() } else rawBack
                        }
                    }

                    val config = IdCardAadhaarEngine.CardLayoutConfig(
                        cardWidthMm = 85.6f * scaleFactor,
                        cardHeightMm = 54.0f * scaleFactor,
                        arrangement = if (backFinal != null) IdCardAadhaarEngine.CardArrangement.SIDE_BY_SIDE
                        else IdCardAadhaarEngine.CardArrangement.FRONT_ONLY,
                        copiesPerSheet = 1,
                        showCutGuides = true,
                        showCardBorder = true
                    )
                    IdCardAadhaarEngine.saveA4CardSheetPdf(frontFinal, backFinal, config, outPdf).getOrThrow()
                    frontFinal.recycle()
                    backFinal?.recycle()
                }

                else -> {
                    // A4 Printing (multi-page PDF or single Photo)
                    val doc = PdfDocument()
                    val pageW = 595 // A4 width in points (72 dpi)
                    val pageH = 842 // A4 height in points

                    if (isPdf) {
                        ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                            PdfRenderer(pfd).use { renderer ->
                                for (i in 0 until renderer.pageCount) {
                                    renderer.openPage(i).use { srcPage ->
                                        val bmp = Bitmap.createBitmap(
                                            (srcPage.width * 2).coerceIn(400, 1800),
                                            (srcPage.height * 2).coerceIn(400, 2500),
                                            Bitmap.Config.ARGB_8888
                                        )
                                        bmp.eraseColor(Color.WHITE)
                                        srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                        val edited = applyCropAndRotate(
                                            bmp, order.cropLeft, order.cropTop, order.cropRight, order.cropBottom, order.rotationDegrees
                                        )
                                        if (edited != bmp) bmp.recycle()
                                        val outPage = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, i + 1).create())
                                        drawScaledCentered(outPage.canvas, edited, pageW, pageH, scaleFactor, isGrayscale)
                                        doc.finishPage(outPage)
                                        edited.recycle()
                                    }
                                }
                            }
                        }
                    } else {
                        val rawBmp = BitmapFactory.decodeFile(srcFile.absolutePath)
                            ?: error("Unable to decode image file")
                        val edited = applyCropAndRotate(
                            rawBmp, order.cropLeft, order.cropTop, order.cropRight, order.cropBottom, order.rotationDegrees
                        )
                        if (edited != rawBmp) rawBmp.recycle()
                        val outPage = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
                        drawScaledCentered(outPage.canvas, edited, pageW, pageH, scaleFactor, isGrayscale)
                        doc.finishPage(outPage)
                        edited.recycle()
                    }
                    FileOutputStream(outPdf).use { doc.writeTo(it) }
                    doc.close()
                }
            }
            outPdf
        }
    }

    /**
     * Generates standard 35 × 45 mm Passport-Size Photo Grid (8 photos: 4 cols × 2 rows) on A4.
     */
    private fun createPassportPhotoGridPdf(photo: Bitmap, outputFile: File, scaleFactor: Float) {
        val doc = PdfDocument()
        val pageW = 595 // 210 mm
        val pageH = 842 // 297 mm
        val ptPerMm = 72f / 25.4f

        val photoW = 35f * ptPerMm * scaleFactor
        val photoH = 45f * ptPerMm * scaleFactor
        val gap = 6f * ptPerMm
        val cols = 4
        val rows = 2
        val totalW = cols * photoW + (cols - 1) * gap
        val startX = ((pageW - totalW) / 2f).coerceAtLeast(14f)
        val startY = 24f * ptPerMm

        val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
        val canvas = page.canvas
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 0.6f
            pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
        }
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Center-crop photo cleanly to 35:45 aspect ratio
        val targetAspect = 35f / 45f
        val srcRect = centerCropRect(photo.width, photo.height, targetAspect)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val x = startX + c * (photoW + gap)
                val y = startY + r * (photoH + gap)
                val dst = RectF(x, y, x + photoW, y + photoH)
                canvas.drawBitmap(photo, srcRect, dst, imgPaint)
                canvas.drawRect(dst, borderPaint)
                canvas.drawRect(x - 3f, y - 3f, x + photoW + 3f, y + photoH + 3f, cutPaint)
            }
        }
        doc.finishPage(page)
        FileOutputStream(outputFile).use { doc.writeTo(it) }
        doc.close()
    }

    private fun centerCropRect(srcW: Int, srcH: Int, targetAspect: Float): Rect {
        val srcAspect = srcW.toFloat() / srcH.coerceAtLeast(1)
        return if (srcAspect > targetAspect) {
            val newW = (srcH * targetAspect).toInt().coerceAtLeast(1)
            val left = (srcW - newW) / 2
            Rect(left, 0, left + newW, srcH)
        } else {
            val newH = (srcW / targetAspect).toInt().coerceAtLeast(1)
            val top = (srcH - newH) / 2
            Rect(0, top, srcW, top + newH)
        }
    }

    private fun applyCropAndRotate(
        source: Bitmap,
        cropLeft: Float,
        cropTop: Float,
        cropRight: Float,
        cropBottom: Float,
        rotationDegrees: Int
    ): Bitmap {
        val l = (source.width * cropLeft.coerceIn(0f, 0.85f)).toInt()
        val t = (source.height * cropTop.coerceIn(0f, 0.85f)).toInt()
        val r = (source.width * cropRight.coerceIn(0.15f, 1f)).toInt().coerceAtLeast(l + 4)
        val b = (source.height * cropBottom.coerceIn(0.15f, 1f)).toInt().coerceAtLeast(t + 4)

        val cropped = if (l > 0 || t > 0 || r < source.width || b < source.height) {
            Bitmap.createBitmap(source, l, t, (r - l).coerceAtMost(source.width - l), (b - t).coerceAtMost(source.height - t))
        } else source

        val rot = ((rotationDegrees % 360) + 360) % 360
        return if (rot != 0) {
            val m = Matrix().apply { postRotate(rot.toFloat()) }
            Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, m, true).also {
                if (cropped != source) cropped.recycle()
            }
        } else cropped
    }

    private fun drawScaledCentered(
        canvas: Canvas,
        bitmap: Bitmap,
        pageW: Int,
        pageH: Int,
        scaleFactor: Float,
        grayscale: Boolean
    ) {
        canvas.drawColor(Color.WHITE)
        val margin = 16f
        val availW = (pageW - margin * 2) * scaleFactor
        val availH = (pageH - margin * 2) * scaleFactor
        val scale = minOf(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
        val drawW = bitmap.width * scale
        val drawH = bitmap.height * scale
        val left = (pageW - drawW) / 2f
        val top = (pageH - drawH) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (grayscale) {
            paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), paint)
    }

    private fun toGrayscale(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun decodeSampledBitmap(file: File, maxWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxWidth * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }
}
