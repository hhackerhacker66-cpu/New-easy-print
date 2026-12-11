package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 100% Offline Native Document & Image Scanner Processing Engine:
 * - Automatic document edge & quad corner detection (gradient/luminance edge scanning)
 * - Perspective correction (Matrix.setPolyToPoly projective warp)
 * - Brightness, Contrast, Rotation, Magic Document Clean, Grayscale & B&W filters
 */
object ImageProcessingEngine {

    enum class ScanFilter(val label: String) {
        ORIGINAL("Original"),
        MAGIC_DOC("Document Clean"),
        GRAYSCALE("Grayscale"),
        BLACK_WHITE("High-Contrast B&W")
    }

    /**
     * Normalized 4-corner quad in [0..1] coordinates: TopLeft, TopRight, BottomRight, BottomLeft.
     */
    data class DocumentQuad(
        val topLeft: PointF = PointF(0.06f, 0.06f),
        val topRight: PointF = PointF(0.94f, 0.06f),
        val bottomRight: PointF = PointF(0.94f, 0.94f),
        val bottomLeft: PointF = PointF(0.06f, 0.94f)
    )

    /**
     * Detects likely paper/document edges from luminance gradient changes against darker surroundings.
     * Falls back cleanly to a 6% inset quad if the frame is uniform.
     */
    fun detectDocumentQuad(bitmap: Bitmap): DocumentQuad {
        val sampleW = 160
        val sampleH = (bitmap.height * sampleW / bitmap.width.coerceAtLeast(1)).coerceIn(80, 280)
        val scaled = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)
        val pixels = IntArray(sampleW * sampleH)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (scaled != bitmap) scaled.recycle()

        val luma = IntArray(sampleW * sampleH) { idx ->
            val p = pixels[idx]
            (((p shr 16) and 0xFF) * 30 + ((p shr 8) and 0xFF) * 59 + (p and 0xFF) * 11) / 100
        }

        // Find strongest horizontal & vertical gradient bands inward from the 4 borders
        val rowEnergy = FloatArray(sampleH)
        val colEnergy = FloatArray(sampleW)
        for (y in 2 until sampleH - 2) {
            var rSum = 0f
            for (x in 2 until sampleW - 2) {
                val gx = abs(luma[y * sampleW + x + 1] - luma[y * sampleW + x - 1])
                val gy = abs(luma[(y + 1) * sampleW + x] - luma[(y - 1) * sampleW + x])
                rSum += gy
                colEnergy[x] += gx
            }
            rowEnergy[y] = rSum / sampleW
        }
        for (x in 0 until sampleW) colEnergy[x] /= sampleH

        val topLimit = (sampleH * 0.35f).toInt()
        val bottomStart = (sampleH * 0.65f).toInt()
        val leftLimit = (sampleW * 0.35f).toInt()
        val rightStart = (sampleW * 0.65f).toInt()

        var bestTop = (sampleH * 0.06f).toInt()
        var maxTopE = 14f
        for (y in 4..topLimit) {
            if (rowEnergy[y] > maxTopE) {
                maxTopE = rowEnergy[y]
                bestTop = y
            }
        }

        var bestBottom = (sampleH * 0.94f).toInt()
        var maxBotE = 14f
        for (y in (sampleH - 5) downTo bottomStart) {
            if (rowEnergy[y] > maxBotE) {
                maxBotE = rowEnergy[y]
                bestBottom = y
            }
        }

        var bestLeft = (sampleW * 0.06f).toInt()
        var maxLeftE = 14f
        for (x in 4..leftLimit) {
            if (colEnergy[x] > maxLeftE) {
                maxLeftE = colEnergy[x]
                bestLeft = x
            }
        }

        var bestRight = (sampleW * 0.94f).toInt()
        var maxRightE = 14f
        for (x in (sampleW - 5) downTo rightStart) {
            if (colEnergy[x] > maxRightE) {
                maxRightE = colEnergy[x]
                bestRight = x
            }
        }

        val l = (bestLeft.toFloat() / sampleW).coerceIn(0.02f, 0.32f)
        val r = (bestRight.toFloat() / sampleW).coerceIn(0.68f, 0.98f)
        val t = (bestTop.toFloat() / sampleH).coerceIn(0.02f, 0.32f)
        val b = (bestBottom.toFloat() / sampleH).coerceIn(0.68f, 0.98f)

        return DocumentQuad(
            topLeft = PointF(l, t),
            topRight = PointF(r, t),
            bottomRight = PointF(r, b),
            bottomLeft = PointF(l, b)
        )
    }

    /**
     * Performs real 4-point projective perspective correction using Matrix.setPolyToPoly.
     */
    fun applyPerspectiveCrop(source: Bitmap, quad: DocumentQuad): Bitmap {
        val w = source.width.toFloat()
        val h = source.height.toFloat()

        val src = floatArrayOf(
            quad.topLeft.x * w, quad.topLeft.y * h,
            quad.topRight.x * w, quad.topRight.y * h,
            quad.bottomRight.x * w, quad.bottomRight.y * h,
            quad.bottomLeft.x * w, quad.bottomLeft.y * h
        )

        val topWidth = hypot(src[2] - src[0], src[3] - src[1])
        val bottomWidth = hypot(src[4] - src[6], src[5] - src[7])
        val leftHeight = hypot(src[6] - src[0], src[7] - src[1])
        val rightHeight = hypot(src[4] - src[2], src[5] - src[3])

        val outW = max(topWidth, bottomWidth).roundToInt().coerceIn(200, 2400)
        val outH = max(leftHeight, rightHeight).roundToInt().coerceIn(200, 3200)

        val dst = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        val mapped = matrix.setPolyToPoly(src, 0, dst, 0, 4)
        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (mapped) {
            canvas.drawBitmap(source, matrix, paint)
        } else {
            canvas.drawBitmap(source, null, android.graphics.RectF(0f, 0f, outW.toFloat(), outH.toFloat()), paint)
        }
        return output
    }

    fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        val norm = ((degrees % 360) + 360) % 360
        if (norm == 0) return source.copy(Bitmap.Config.ARGB_8888, false)
        val m = Matrix().apply { postRotate(norm.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
    }

    /**
     * Applies brightness (-100..100), contrast (0.5..2.0), and scan filter mode.
     */
    fun enhanceBitmap(
        source: Bitmap,
        brightness: Float = 0f,
        contrast: Float = 1f,
        filter: ScanFilter = ScanFilter.ORIGINAL
    ): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val effectiveContrast = when (filter) {
            ScanFilter.MAGIC_DOC -> (contrast * 1.28f).coerceIn(0.5f, 2.5f)
            ScanFilter.BLACK_WHITE -> (contrast * 1.85f).coerceIn(0.8f, 3.0f)
            else -> contrast.coerceIn(0.5f, 2.2f)
        }
        val effectiveBrightness = when (filter) {
            ScanFilter.MAGIC_DOC -> brightness + 16f
            ScanFilter.BLACK_WHITE -> brightness + 12f
            else -> brightness
        }

        val cm = ColorMatrix()
        if (filter == ScanFilter.GRAYSCALE || filter == ScanFilter.BLACK_WHITE) {
            cm.setSaturation(0f)
        } else if (filter == ScanFilter.MAGIC_DOC) {
            cm.setSaturation(1.15f)
        }

        val t = (-0.5f * effectiveContrast + 0.5f) * 255f + effectiveBrightness
        val adjustMatrix = ColorMatrix(
            floatArrayOf(
                effectiveContrast, 0f, 0f, 0f, t,
                0f, effectiveContrast, 0f, 0f, t,
                0f, 0f, effectiveContrast, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(adjustMatrix)
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }
}
