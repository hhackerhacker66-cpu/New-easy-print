package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 100% Local & Private ID Card and Aadhaar Print Layout Engine.
 * Zero network calls, zero cloud uploads — all rendering occurs strictly on-device.
 */
object IdCardAadhaarEngine {

    enum class CardArrangement(val label: String) {
        SIDE_BY_SIDE("Front & Back Side-by-Side"),
        STACKED_VERTICAL("Front Above Back"),
        FRONT_ONLY("Front Side Only")
    }

    data class CardLayoutConfig(
        val cardWidthMm: Float = 85.6f, // Standard ISO CR80 / PVC Aadhaar card width
        val cardHeightMm: Float = 54.0f, // Standard ISO CR80 / PVC Aadhaar card height
        val arrangement: CardArrangement = CardArrangement.SIDE_BY_SIDE,
        val copiesPerSheet: Int = 1, // 1, 2, 4 pairs per A4 sheet
        val showCutGuides: Boolean = true,
        val showCardBorder: Boolean = true
    )

    /**
     * Crops the standard bottom smart-card front & back regions of an imported UIDAI e-Aadhaar PDF page.
     */
    fun extractSmartAadhaarFrontBack(fullPageBitmap: Bitmap): Pair<Bitmap, Bitmap> {
        val w = fullPageBitmap.width
        val h = fullPageBitmap.height
        // Standard e-Aadhaar cut card sits in roughly the lower 28% of page 1 (from y=68% to y=96%)
        val top = (h * 0.67f).toInt().coerceIn(0, h - 10)
        val bottom = (h * 0.96f).toInt().coerceIn(top + 10, h)
        val midX = (w * 0.50f).toInt().coerceIn(10, w - 10)
        val leftPad = (w * 0.04f).toInt()
        val rightPad = (w * 0.96f).toInt()

        val front = Bitmap.createBitmap(
            fullPageBitmap,
            leftPad,
            top,
            (midX - leftPad - 4).coerceAtLeast(10),
            (bottom - top).coerceAtLeast(10)
        )
        val back = Bitmap.createBitmap(
            fullPageBitmap,
            (midX + 4).coerceAtMost(w - 10),
            top,
            (rightPad - midX - 4).coerceAtLeast(10),
            (bottom - top).coerceAtLeast(10)
        )
        return front to back
    }

    /**
     * Renders an A4 preview bitmap (or print-resolution canvas) showing exact physical millimeter placement.
     */
    fun renderA4CardSheetBitmap(
        frontBitmap: Bitmap?,
        backBitmap: Bitmap?,
        config: CardLayoutConfig,
        dpi: Int = 150
    ): Bitmap {
        val a4W = (210f * dpi / 25.4f).toInt()
        val a4H = (297f * dpi / 25.4f).toInt()
        val sheet = Bitmap.createBitmap(a4W, a4H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        drawA4CardSheet(canvas, a4W.toFloat(), a4H.toFloat(), frontBitmap, backBitmap, config)
        return sheet
    }

    suspend fun saveA4CardSheetPdf(
        frontBitmap: Bitmap?,
        backBitmap: Bitmap?,
        config: CardLayoutConfig,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(frontBitmap != null || backBitmap != null) { "Upload at least front or back card image" }
            val doc = PdfDocument()
            // A4 at 72 points/inch = 595 x 842 pt
            val pageW = 595
            val pageH = 842
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            drawA4CardSheet(page.canvas, pageW.toFloat(), pageH.toFloat(), frontBitmap, backBitmap, config)
            doc.finishPage(page)

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { doc.writeTo(it) }
            doc.close()
            outputFile
        }
    }

    private fun drawA4CardSheet(
        canvas: Canvas,
        pageW: Float,
        pageH: Float,
        frontBitmap: Bitmap?,
        backBitmap: Bitmap?,
        config: CardLayoutConfig
    ) {
        canvas.drawColor(Color.WHITE)

        val pxPerMmX = pageW / 210f
        val pxPerMmY = pageH / 297f
        val cardW = config.cardWidthMm.coerceIn(40f, 180f) * pxPerMmX
        val cardH = config.cardHeightMm.coerceIn(30f, 130f) * pxPerMmY
        val gapX = 8f * pxPerMmX
        val gapY = 10f * pxPerMmY
        val topMargin = 16f * pxPerMmY

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1f, pageW / 595f)
        }
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = maxOf(0.8f, pageW / 700f)
            pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
        }
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        fun drawCard(bmp: Bitmap?, rect: RectF) {
            if (bmp != null) {
                canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), rect, imgPaint)
            } else {
                val placeholder = Paint().apply { color = Color.parseColor("#F1F5F9") }
                canvas.drawRect(rect, placeholder)
            }
            if (config.showCardBorder) {
                canvas.drawRect(rect, borderPaint)
            }
            if (config.showCutGuides) {
                val pad = 3f * pxPerMmX
                canvas.drawRect(
                    rect.left - pad,
                    rect.top - pad,
                    rect.right + pad,
                    rect.bottom + pad,
                    guidePaint
                )
            }
        }

        val copies = config.copiesPerSheet.coerceIn(1, 4)
        when (config.arrangement) {
            CardArrangement.SIDE_BY_SIDE -> {
                val rowWidth = cardW * 2 + gapX
                val startX = ((pageW - rowWidth) / 2f).coerceAtLeast(8f * pxPerMmX)
                for (row in 0 until copies) {
                    val y = topMargin + row * (cardH + gapY)
                    if (y + cardH > pageH - 8f * pxPerMmY) break
                    drawCard(frontBitmap, RectF(startX, y, startX + cardW, y + cardH))
                    drawCard(backBitmap ?: frontBitmap, RectF(startX + cardW + gapX, y, startX + cardW * 2 + gapX, y + cardH))
                }
            }
            CardArrangement.STACKED_VERTICAL -> {
                val cols = if (copies >= 2) 2 else 1
                val rowsOfPairs = if (copies >= 4) 2 else 1
                val totalW = cols * cardW + (cols - 1) * gapX
                val startX = ((pageW - totalW) / 2f).coerceAtLeast(8f * pxPerMmX)
                var placed = 0
                for (r in 0 until rowsOfPairs) {
                    for (c in 0 until cols) {
                        if (placed >= copies) break
                        val x = startX + c * (cardW + gapX)
                        val yFront = topMargin + r * (cardH * 2 + gapY * 2)
                        val yBack = yFront + cardH + gapY * 0.6f
                        if (yBack + cardH > pageH - 8f * pxPerMmY) continue
                        drawCard(frontBitmap, RectF(x, yFront, x + cardW, yFront + cardH))
                        drawCard(backBitmap ?: frontBitmap, RectF(x, yBack, x + cardW, yBack + cardH))
                        placed++
                    }
                }
            }
            CardArrangement.FRONT_ONLY -> {
                val cols = 2
                val totalW = cols * cardW + gapX
                val startX = ((pageW - totalW) / 2f).coerceAtLeast(8f * pxPerMmX)
                val totalCards = (copies * 2).coerceAtMost(8)
                for (i in 0 until totalCards) {
                    val col = i % cols
                    val row = i / cols
                    val x = startX + col * (cardW + gapX)
                    val y = topMargin + row * (cardH + gapY)
                    if (y + cardH > pageH - 8f * pxPerMmY) break
                    drawCard(frontBitmap, RectF(x, y, x + cardW, y + cardH))
                }
            }
        }
    }
}
