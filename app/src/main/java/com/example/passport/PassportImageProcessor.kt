package com.example.passport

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
import android.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Offline native Passport Photo image pipeline & 300 DPI PDF sheet generator.
 *
 * Performs genuine pixel processing:
 * - Safe EXIF-oriented decode (downsampled for preview, full resolution for PDF/print)
 * - 90° rotation + fine straighten tilt
 * - Aspect-accurate face framing crop
 * - Border-seeded flood-fill background replacement with soft edge feathering
 * - Brightness, contrast, saturation, auto-enhance & B&W ColorMatrix pipeline
 * - Exact physical mm PDF sheet export (A4, A5, A3, Letter, Custom) with optional cut borders & crop marks
 */
object PassportImageProcessor {

    private const val MM_TO_PT = 72f / 25.4f
    private const val PDF_RENDER_DPI = 300f
    private const val MM_TO_PX_300DPI = PDF_RENDER_DPI / 25.4f

    suspend fun decodeOrientedBitmap(file: File, maxDimension: Int = 1800): Bitmap? =
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            var sampleSize = 1
            while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDimension) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@withContext null
            val exifRotation = readExifRotation(file)
            if (exifRotation == 0) return@withContext raw

            val m = Matrix().apply { postRotate(exifRotation.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            if (rotated !== raw) raw.recycle()
            rotated
        }

    private fun readExifRotation(file: File): Int = runCatching {
        when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    /**
     * Renders the processed single passport photo bitmap reflecting current Rotation, Crop,
     * Background Replacement, and Edit adjustments.
     */
    suspend fun renderProcessedPassportPhoto(
        sourceBitmap: Bitmap,
        state: PassportStudioState,
        targetMaxPx: Int = 600
    ): Bitmap = withContext(Dispatchers.Default) {
        // 1. Apply 90° + fine tilt rotation
        val totalAngle = (state.rotationDegrees.toFloat() + state.fineTiltDegrees) % 360f
        val rotated = if (abs(totalAngle) > 0.05f) {
            val m = Matrix().apply { postRotate(totalAngle) }
            Bitmap.createBitmap(sourceBitmap, 0, 0, sourceBitmap.width, sourceBitmap.height, m, true)
        } else {
            sourceBitmap
        }

        // 2. Crop according to normalized crop rectangle
        val normCrop = state.crop.normalized()
        val cropX = (normCrop.left * rotated.width).roundToInt().coerceIn(0, max(0, rotated.width - 2))
        val cropY = (normCrop.top * rotated.height).roundToInt().coerceIn(0, max(0, rotated.height - 2))
        val cropW = ((normCrop.right - normCrop.left) * rotated.width).roundToInt().coerceIn(2, rotated.width - cropX)
        val cropH = ((normCrop.bottom - normCrop.top) * rotated.height).roundToInt().coerceIn(2, rotated.height - cropY)

        // Compute target pixel size matching exact passport photo aspect ratio
        val photoAspect = (state.photoWidthMm / state.photoHeightMm).coerceIn(0.25f, 4f)
        val outW: Int
        val outH: Int
        if (photoAspect >= 1f) {
            outW = targetMaxPx
            outH = max(32, (targetMaxPx / photoAspect).roundToInt())
        } else {
            outH = targetMaxPx
            outW = max(32, (targetMaxPx * photoAspect).roundToInt())
        }

        // Center-crop inside the selected crop region to fit target aspect ratio cleanly without distortion
        val croppedCanvasBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val cCanvas = Canvas(croppedCanvasBmp)
        cCanvas.drawColor(Color.WHITE)
        val srcRect = computeAspectFitSrcRect(cropX, cropY, cropW, cropH, photoAspect)
        val dstRect = Rect(0, 0, outW, outH)
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        cCanvas.drawBitmap(rotated, srcRect, dstRect, bitmapPaint)
        if (rotated !== sourceBitmap) rotated.recycle()

        // 3. Background replacement (if not ORIGINAL)
        val bgColor = state.backgroundMode.colorArgb
        val afterBg = if (bgColor != null) {
            replacePortraitBackground(
                src = croppedCanvasBmp,
                replacementColor = bgColor,
                tolerance = state.backgroundTolerance,
                softness = state.backgroundSoftness
            ).also {
                if (it !== croppedCanvasBmp) croppedCanvasBmp.recycle()
            }
        } else {
            croppedCanvasBmp
        }

        // 4. Brightness, contrast, saturation, auto-enhance, grayscale
        val finalBmp = applyColorAdjustments(afterBg, state.edit)
        if (finalBmp !== afterBg) afterBg.recycle()
        finalBmp
    }

    private fun computeAspectFitSrcRect(
        cropX: Int,
        cropY: Int,
        cropW: Int,
        cropH: Int,
        targetAspect: Float
    ): Rect {
        val currentAspect = cropW.toFloat() / cropH.toFloat()
        return if (currentAspect > targetAspect) {
            val fitW = (cropH * targetAspect).roundToInt().coerceIn(1, cropW)
            val dx = (cropW - fitW) / 2
            Rect(cropX + dx, cropY, cropX + dx + fitW, cropY + cropH)
        } else {
            val fitH = (cropW / targetAspect).roundToInt().coerceIn(1, cropH)
            val dy = (cropH - fitH) / 2
            Rect(cropX, cropY + dy, cropX + cropW, cropY + dy + fitH)
        }
    }

    /**
     * Border-seeded BFS background segmentation + feathered edge blending.
     * Samples the top/left/right border pixels (typical studio/wall backdrop around head & shoulders),
     * flood-fills connected backdrop pixels within color tolerance, and applies smooth alpha feathering
     * around hair/shoulder boundaries while preserving interior face/clothing pixels.
     */
    private fun replacePortraitBackground(
        src: Bitmap,
        replacementColor: Int,
        tolerance: Float,
        softness: Float
    ): Bitmap {
        val w = src.width
        val h = src.height
        val total = w * h
        val pixels = IntArray(total)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // Sample average background RGB along top row and upper left/right margins (first 55% height)
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var sampleCount = 0
        val sampleMaxY = (h * 0.55f).roundToInt().coerceIn(1, h)
        for (x in 0 until w step max(1, w / 40)) {
            val p = pixels[x]
            sumR += Color.red(p); sumG += Color.green(p); sumB += Color.blue(p); sampleCount++
        }
        for (y in 0 until sampleMaxY step max(1, h / 40)) {
            val pL = pixels[y * w]
            val pR = pixels[y * w + (w - 1)]
            sumR += Color.red(pL) + Color.red(pR)
            sumG += Color.green(pL) + Color.green(pR)
            sumB += Color.blue(pL) + Color.blue(pR)
            sampleCount += 2
        }
        val refR = if (sampleCount > 0) (sumR / sampleCount).toInt() else 240
        val refG = if (sampleCount > 0) (sumG / sampleCount).toInt() else 240
        val refB = if (sampleCount > 0) (sumB / sampleCount).toInt() else 240

        val tolDist = tolerance.coerceIn(10f, 95f) * 2.1f
        val featherRange = max(6f, softness.coerceIn(0f, 40f) * 2.2f)
        val hardThreshold = tolDist
        val softThreshold = tolDist + featherRange

        // Alpha mask: 0 = pure background (replaced), 255 = pure foreground (kept)
        val visited = BooleanArray(total)
        val bgStrength = FloatArray(total) // 1.0 = full background, 0.0 = foreground
        val queue = IntArray(total)
        var head = 0
        var tail = 0

        fun colorDist(c: Int, r0: Int, g0: Int, b0: Int): Float {
            val dr = Color.red(c) - r0
            val dg = Color.green(c) - g0
            val db = Color.blue(c) - b0
            return sqrt((dr * dr + dg * dg + db * db).toFloat())
        }

        fun trySeed(idx: Int) {
            if (visited[idx]) return
            val d = colorDist(pixels[idx], refR, refG, refB)
            if (d <= softThreshold) {
                visited[idx] = true
                bgStrength[idx] = if (d <= hardThreshold) 1f else (1f - (d - hardThreshold) / featherRange).coerceIn(0f, 1f)
                queue[tail++] = idx
            }
        }

        // Seed top edge & upper side edges (avoid bottom center where shirt/shoulders sit)
        for (x in 0 until w) trySeed(x)
        val sideSeedMaxY = (h * 0.78f).roundToInt().coerceIn(1, h)
        for (y in 0 until sideSeedMaxY) {
            trySeed(y * w)
            trySeed(y * w + (w - 1))
        }

        val dx = intArrayOf(-1, 1, 0, 0)
        val dy = intArrayOf(0, 0, -1, 1)

        while (head < tail) {
            val idx = queue[head++]
            val cx = idx % w
            val cy = idx / w
            val curPixel = pixels[idx]
            val curR = Color.red(curPixel)
            val curG = Color.green(curPixel)
            val curB = Color.blue(curPixel)

            for (dir in 0..3) {
                val nx = cx + dx[dir]
                val ny = cy + dy[dir]
                if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue
                val nIdx = ny * w + nx
                if (visited[nIdx]) continue

                val np = pixels[nIdx]
                val distToRef = colorDist(np, refR, refG, refB)
                val distToNeighbor = colorDist(np, curR, curG, curB)
                // Accept pixel if close to global backdrop OR smoothly transitioning gradient
                val effectiveDist = min(distToRef, (distToRef * 0.65f + distToNeighbor * 0.55f))
                if (effectiveDist <= softThreshold) {
                    visited[nIdx] = true
                    bgStrength[nIdx] = if (effectiveDist <= hardThreshold) {
                        1f
                    } else {
                        (1f - (effectiveDist - hardThreshold) / featherRange).coerceIn(0f, 1f)
                    }
                    // Continue expanding only from confident backdrop pixels so foreground isn't leaked into
                    if (effectiveDist <= hardThreshold + featherRange * 0.45f) {
                        queue[tail++] = nIdx
                    }
                }
            }
        }

        val repR = Color.red(replacementColor)
        val repG = Color.green(replacementColor)
        val repB = Color.blue(replacementColor)

        val outPixels = IntArray(total)
        for (i in 0 until total) {
            val bg = bgStrength[i]
            if (bg <= 0.001f) {
                outPixels[i] = pixels[i]
            } else if (bg >= 0.999f) {
                outPixels[i] = replacementColor
            } else {
                val p = pixels[i]
                val inv = 1f - bg
                val r = (Color.red(p) * inv + repR * bg).roundToInt().coerceIn(0, 255)
                val g = (Color.green(p) * inv + repG * bg).roundToInt().coerceIn(0, 255)
                val b = (Color.blue(p) * inv + repB * bg).roundToInt().coerceIn(0, 255)
                outPixels[i] = Color.argb(255, r, g, b)
            }
        }

        return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyColorAdjustments(src: Bitmap, edit: PassportEditSpec): Bitmap {
        val brightness = edit.brightness + if (edit.autoEnhance) 10f else 0f
        val contrast = (edit.contrast * if (edit.autoEnhance) 1.12f else 1f).coerceIn(0.4f, 2.2f)
        val saturation = if (edit.grayscale) 0f else (edit.saturation * if (edit.autoEnhance) 1.08f else 1f).coerceIn(0f, 2f)

        if (abs(brightness) < 0.5f && abs(contrast - 1f) < 0.01f && abs(saturation - 1f) < 0.01f) {
            return src
        }

        val cm = ColorMatrix()
        cm.setSaturation(saturation)

        val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
        val bcMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(bcMatrix)

        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /**
     * Generates a crisp, print-ready multi-page PDF matching the EXACT paper dimensions
     * (A4, A5, A3, Letter, or Custom) and exact passport photo coordinates in mm.
     */
    suspend fun exportSheetPdf(
        sourceFile: File,
        state: PassportStudioState,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBmp = decodeOrientedBitmap(sourceFile, maxDimension = 2600)
                ?: error("Could not decode selected photo.")
            val highResTargetPx = max(
                (state.photoWidthMm * MM_TO_PX_300DPI).roundToInt(),
                (state.photoHeightMm * MM_TO_PX_300DPI).roundToInt()
            ).coerceIn(450, 1200)

            val processedPhoto = renderProcessedPassportPhoto(rawBmp, state, targetMaxPx = highResTargetPx)
            if (processedPhoto !== rawBmp) rawBmp.recycle()

            val activeSlots = state.slots.ifEmpty { PassportLayoutEngine.autoArrangeSlots(state) }
            val pageCount = max(1, (activeSlots.maxOfOrNull { it.pageIndex } ?: 0) + 1)
            val pageWpt = (state.activePaperWidthMm * MM_TO_PT).roundToInt().coerceAtLeast(144)
            val pageHpt = (state.activePaperHeightMm * MM_TO_PT).roundToInt().coerceAtLeast(144)

            val pdf = PdfDocument()
            try {
                val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = Color.argb(145, 70, 70, 70)
                    strokeWidth = 0.6f
                }
                val cropMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = Color.argb(170, 120, 120, 120)
                    strokeWidth = 0.5f
                }

                for (pageIdx in 0 until pageCount) {
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWpt, pageHpt, pageIdx + 1).create()
                    val page = pdf.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    val pageSlots = activeSlots.filter { it.pageIndex == pageIdx }
                    for (slot in pageSlots) {
                        val left = slot.xMm * MM_TO_PT
                        val top = slot.yMm * MM_TO_PT
                        val right = (slot.xMm + slot.widthMm) * MM_TO_PT
                        val bottom = (slot.yMm + slot.heightMm) * MM_TO_PT
                        val rect = RectF(left, top, right, bottom)
                        canvas.drawBitmap(processedPhoto, null, rect, photoPaint)

                        if (state.edit.showCutBorder) {
                            canvas.drawRect(rect, borderPaint)
                        }
                        if (state.edit.showCutMarks) {
                            drawCropMarks(canvas, rect, cropMarkPaint)
                        }
                    }
                    pdf.finishPage(page)
                }

                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { fos ->
                    pdf.writeTo(fos)
                }
            } finally {
                pdf.close()
                processedPhoto.recycle()
            }
            outputFile
        }
    }

    private fun drawCropMarks(canvas: Canvas, rect: RectF, paint: Paint) {
        val len = 6f
        val gap = 2f
        // Top-left
        canvas.drawLine(rect.left - gap - len, rect.top, rect.left - gap, rect.top, paint)
        canvas.drawLine(rect.left, rect.top - gap - len, rect.left, rect.top - gap, paint)
        // Top-right
        canvas.drawLine(rect.right + gap, rect.top, rect.right + gap + len, rect.top, paint)
        canvas.drawLine(rect.right, rect.top - gap - len, rect.right, rect.top - gap, paint)
        // Bottom-left
        canvas.drawLine(rect.left - gap - len, rect.bottom, rect.left - gap, rect.bottom, paint)
        canvas.drawLine(rect.left, rect.bottom + gap, rect.left, rect.bottom + gap + len, paint)
        // Bottom-right
        canvas.drawLine(rect.right + gap, rect.bottom, rect.right + gap + len, rect.bottom, paint)
        canvas.drawLine(rect.right, rect.bottom + gap, rect.right, rect.bottom + gap + len, paint)
    }
}
