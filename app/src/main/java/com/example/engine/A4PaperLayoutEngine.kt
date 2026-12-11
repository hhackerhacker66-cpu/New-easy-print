package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Pure A4 millimeter layout math + high-resolution White A4 PDF print renderer.
 * Ensures the exact crop, rotation, grayscale/original mode, millimeter width/height,
 * and X/Y placement shown on the White A4 Paper Preview are faithfully printed.
 */
object A4PaperLayoutEngine {

    const val A4_WIDTH_MM = 210f
    const val A4_HEIGHT_MM = 297f
    const val A4_WIDTH_PT = 595   // 210mm * 72 / 25.4
    const val A4_HEIGHT_PT = 842  // 297mm * 72 / 25.4
    const val MIN_ITEM_MM = 20f

    enum class ResizeCorner {
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
    }

    data class A4PlacementMm(
        val xMm: Float = 15f,
        val yMm: Float = 20f,
        val widthMm: Float = 180f,
        val heightMm: Float = 257f
    ) {
        fun clamped(): A4PlacementMm {
            val w = widthMm.coerceIn(MIN_ITEM_MM, A4_WIDTH_MM)
            val h = heightMm.coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM)
            val x = xMm.coerceIn(0f, (A4_WIDTH_MM - w).coerceAtLeast(0f))
            val y = yMm.coerceIn(0f, (A4_HEIGHT_MM - h).coerceAtLeast(0f))
            return A4PlacementMm(x, y, w, h)
        }

        fun dragBy(dxMm: Float, dyMm: Float): A4PlacementMm {
            return copy(xMm = xMm + dxMm, yMm = yMm + dyMm).clamped()
        }

        fun resizeFromCorner(
            corner: ResizeCorner,
            dxMm: Float,
            dyMm: Float,
            lockAspectRatio: Boolean,
            aspectRatio: Float
        ): A4PlacementMm {
            val safeAspect = aspectRatio.coerceIn(0.15f, 6.5f)
            val rightEdge = xMm + widthMm
            val bottomEdge = yMm + heightMm

            var newLeft = xMm
            var newTop = yMm
            var newRight = rightEdge
            var newBottom = bottomEdge

            when (corner) {
                ResizeCorner.TOP_LEFT -> {
                    newLeft = (xMm + dxMm).coerceIn(0f, rightEdge - MIN_ITEM_MM)
                    newTop = (yMm + dyMm).coerceIn(0f, bottomEdge - MIN_ITEM_MM)
                }
                ResizeCorner.TOP_RIGHT -> {
                    newRight = (rightEdge + dxMm).coerceIn(xMm + MIN_ITEM_MM, A4_WIDTH_MM)
                    newTop = (yMm + dyMm).coerceIn(0f, bottomEdge - MIN_ITEM_MM)
                }
                ResizeCorner.BOTTOM_LEFT -> {
                    newLeft = (xMm + dxMm).coerceIn(0f, rightEdge - MIN_ITEM_MM)
                    newBottom = (bottomEdge + dyMm).coerceIn(yMm + MIN_ITEM_MM, A4_HEIGHT_MM)
                }
                ResizeCorner.BOTTOM_RIGHT -> {
                    newRight = (rightEdge + dxMm).coerceIn(xMm + MIN_ITEM_MM, A4_WIDTH_MM)
                    newBottom = (bottomEdge + dyMm).coerceIn(yMm + MIN_ITEM_MM, A4_HEIGHT_MM)
                }
            }

            var w = (newRight - newLeft).coerceIn(MIN_ITEM_MM, A4_WIDTH_MM)
            var h = (newBottom - newTop).coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM)

            if (lockAspectRatio) {
                // Fit within the dragged corner box while pinning the opposite anchor corner
                if (w / h > safeAspect) {
                    w = (h * safeAspect).coerceIn(MIN_ITEM_MM, A4_WIDTH_MM)
                } else {
                    h = (w / safeAspect).coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM)
                }
                // Re-derive edges pinned to the opposite corner
                when (corner) {
                    ResizeCorner.TOP_LEFT -> {
                        newLeft = (rightEdge - w).coerceAtLeast(0f)
                        newTop = (bottomEdge - h).coerceAtLeast(0f)
                    }
                    ResizeCorner.TOP_RIGHT -> {
                        newLeft = xMm
                        newTop = (bottomEdge - h).coerceAtLeast(0f)
                    }
                    ResizeCorner.BOTTOM_LEFT -> {
                        newLeft = (rightEdge - w).coerceAtLeast(0f)
                        newTop = yMm
                    }
                    ResizeCorner.BOTTOM_RIGHT -> {
                        newLeft = xMm
                        newTop = yMm
                    }
                }
                // Re-clamp width/height if pinned corner hit paper edge
                if (newLeft + w > A4_WIDTH_MM) {
                    w = (A4_WIDTH_MM - newLeft).coerceAtLeast(MIN_ITEM_MM)
                    h = (w / safeAspect).coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM - newTop)
                }
                if (newTop + h > A4_HEIGHT_MM) {
                    h = (A4_HEIGHT_MM - newTop).coerceAtLeast(MIN_ITEM_MM)
                    w = (h * safeAspect).coerceIn(MIN_ITEM_MM, A4_WIDTH_MM - newLeft)
                }
            }

            return A4PlacementMm(newLeft, newTop, w, h).clamped()
        }

        fun withWidthMm(newWidthMm: Float, lockAspectRatio: Boolean, aspectRatio: Float): A4PlacementMm {
            val safeAspect = aspectRatio.coerceIn(0.15f, 6.5f)
            var w = newWidthMm.coerceIn(MIN_ITEM_MM, A4_WIDTH_MM)
            var h = if (lockAspectRatio) (w / safeAspect).coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM) else heightMm
            if (lockAspectRatio && h >= A4_HEIGHT_MM) {
                w = (h * safeAspect).coerceIn(MIN_ITEM_MM, A4_WIDTH_MM)
            }
            val cx = xMm + widthMm / 2f
            val cy = yMm + heightMm / 2f
            return A4PlacementMm(cx - w / 2f, cy - h / 2f, w, h).clamped()
        }

        fun withHeightMm(newHeightMm: Float, lockAspectRatio: Boolean, aspectRatio: Float): A4PlacementMm {
            val safeAspect = aspectRatio.coerceIn(0.15f, 6.5f)
            var h = newHeightMm.coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM)
            var w = if (lockAspectRatio) (h * safeAspect).coerceIn(MIN_ITEM_MM, A4_WIDTH_MM) else widthMm
            if (lockAspectRatio && w >= A4_WIDTH_MM) {
                h = (w / safeAspect).coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM)
            }
            val cx = xMm + widthMm / 2f
            val cy = yMm + heightMm / 2f
            return A4PlacementMm(cx - w / 2f, cy - h / 2f, w, h).clamped()
        }

        /**
         * Converts millimeter placement to exact PostScript/PDF points (72 pt/in) on a 595x842pt A4 sheet.
         */
        fun toPdfBoundsPoints(): FloatArray {
            val left = (xMm / A4_WIDTH_MM) * A4_WIDTH_PT
            val top = (yMm / A4_HEIGHT_MM) * A4_HEIGHT_PT
            val right = ((xMm + widthMm) / A4_WIDTH_MM) * A4_WIDTH_PT
            val bottom = ((yMm + heightMm) / A4_HEIGHT_MM) * A4_HEIGHT_PT
            return floatArrayOf(left, top, right, bottom)
        }
    }

    /**
     * Computes a centered A4 placement fitting the given image/page aspect ratio cleanly inside margins.
     */
    fun centeredFitOnA4(
        contentWidth: Int,
        contentHeight: Int,
        marginMm: Float = 15f,
        scaleFactor: Float = 1f
    ): A4PlacementMm {
        val safeW = contentWidth.coerceAtLeast(1).toFloat()
        val safeH = contentHeight.coerceAtLeast(1).toFloat()
        val aspect = safeW / safeH

        val maxW = (A4_WIDTH_MM - marginMm * 2f).coerceIn(MIN_ITEM_MM, A4_WIDTH_MM)
        val maxH = (A4_HEIGHT_MM - marginMm * 2f).coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM)

        var w: Float
        var h: Float
        if (maxW / maxH > aspect) {
            h = maxH
            w = h * aspect
        } else {
            w = maxW
            h = w / aspect
        }

        val scale = scaleFactor.coerceIn(0.25f, 1.0f)
        w = (w * scale).coerceIn(MIN_ITEM_MM, A4_WIDTH_MM)
        h = (h * scale).coerceIn(MIN_ITEM_MM, A4_HEIGHT_MM)

        val x = (A4_WIDTH_MM - w) / 2f
        val y = (A4_HEIGHT_MM - h) / 2f
        return A4PlacementMm(x, y, w, h).clamped()
    }

    /**
     * Renders a bitmap with manual crop, rotation, optional resize scale, and optional grayscale applied.
     */
    suspend fun renderProcessedPhotoBitmap(
        sourceFile: File,
        crop: PhotoEditorEngine.NormalizedCropRect,
        rotationDegrees: Int,
        grayscale: Boolean,
        maxDimension: Int = 2200
    ): Bitmap? = withContext(Dispatchers.IO) {
        val raw = PhotoEditorEngine.decodeSampledBitmap(sourceFile, maxSide = maxDimension) ?: return@withContext null
        try {
            val c = crop.clamped()
            val cropLeft = (raw.width * c.left).roundToInt().coerceIn(0, raw.width - 1)
            val cropTop = (raw.height * c.top).roundToInt().coerceIn(0, raw.height - 1)
            val cropW = (raw.width * (c.right - c.left)).roundToInt().coerceIn(1, raw.width - cropLeft)
            val cropH = (raw.height * (c.bottom - c.top)).roundToInt().coerceIn(1, raw.height - cropTop)

            val cropped = Bitmap.createBitmap(raw, cropLeft, cropTop, cropW, cropH)
            if (cropped !== raw) raw.recycle()

            val rot = ((rotationDegrees % 360) + 360) % 360
            val rotated = if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                val r = Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, m, true)
                if (r !== cropped) cropped.recycle()
                r
            } else {
                cropped
            }

            if (!grayscale) {
                return@withContext rotated
            }

            val grayOut = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(grayOut)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            }
            canvas.drawBitmap(rotated, 0f, 0f, paint)
            rotated.recycle()
            grayOut
        } catch (_: Exception) {
            if (!raw.isRecycled) raw.recycle()
            null
        }
    }

    /**
     * Generates the final print-ready White A4 PDF with the edited photo placed at exact millimeter coordinates.
     */
    suspend fun renderPhotoOnA4Pdf(
        sourceFile: File,
        crop: PhotoEditorEngine.NormalizedCropRect,
        rotationDegrees: Int,
        grayscale: Boolean,
        placementMm: A4PlacementMm,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val processed = renderProcessedPhotoBitmap(
                sourceFile = sourceFile,
                crop = crop,
                rotationDegrees = rotationDegrees,
                grayscale = grayscale,
                maxDimension = 2400
            ) ?: error("Unable to load selected photo for A4 printing")

            val pdf = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, 1).create()
                val page = pdf.startPage(pageInfo)
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                val bounds = placementMm.clamped().toPdfBoundsPoints()
                val destRect = RectF(bounds[0], bounds[1], bounds[2], bounds[3])
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(processed, Rect(0, 0, processed.width, processed.height), destRect, paint)
                pdf.finishPage(page)

                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { fos -> pdf.writeTo(fos) }
                outputFile
            } finally {
                pdf.close()
                if (!processed.isRecycled) processed.recycle()
            }
        }
    }

    /**
     * Generates a print-ready White A4 PDF from selected source PDF pages positioned and sized
     * according to the user's exact millimeter placement, rotation, and grayscale selection.
     */
    suspend fun renderPdfPagesOnA4Pdf(
        sourcePdf: File,
        selectedPageIndices: List<Int>,
        rotationDegrees: Int,
        grayscale: Boolean,
        placementMm: A4PlacementMm,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val pdf = PdfDocument()
            val pfd = ParcelFileDescriptor.open(sourcePdf, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            try {
                val pagesToRender = selectedPageIndices
                    .filter { it in 0 until renderer.pageCount }
                    .ifEmpty { (0 until renderer.pageCount).toList() }

                val bounds = placementMm.clamped().toPdfBoundsPoints()
                val destRect = RectF(bounds[0], bounds[1], bounds[2], bounds[3])
                val rot = ((rotationDegrees % 360) + 360) % 360

                pagesToRender.forEachIndexed { outIdx, srcIdx ->
                    val srcPage = renderer.openPage(srcIdx)
                    val renderScale = (1654f / maxOf(srcPage.width, srcPage.height).coerceAtLeast(1)).coerceIn(1f, 3f)
                    val bmpW = (srcPage.width * renderScale).roundToInt().coerceAtLeast(1)
                    val bmpH = (srcPage.height * renderScale).roundToInt().coerceAtLeast(1)
                    val rawBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    rawBmp.eraseColor(Color.WHITE)
                    srcPage.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    srcPage.close()

                    val pageBmp = if (rot != 0) {
                        val m = Matrix().apply { postRotate(rot.toFloat()) }
                        val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true)
                        if (rotated !== rawBmp) rawBmp.recycle()
                        rotated
                    } else {
                        rawBmp
                    }

                    val outInfo = PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, outIdx + 1).create()
                    val outPage = pdf.startPage(outInfo)
                    val canvas = outPage.canvas
                    canvas.drawColor(Color.WHITE)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        if (grayscale) {
                            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                        }
                    }
                    canvas.drawBitmap(pageBmp, Rect(0, 0, pageBmp.width, pageBmp.height), destRect, paint)
                    pdf.finishPage(outPage)
                    if (!pageBmp.isRecycled) pageBmp.recycle()
                }

                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { fos -> pdf.writeTo(fos) }
                outputFile
            } finally {
                renderer.close()
                pfd.close()
                pdf.close()
            }
        }
    }
}
