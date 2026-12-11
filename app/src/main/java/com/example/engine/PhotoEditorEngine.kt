package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.data.model.PaperSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Pure Kotlin + Android Canvas Photo Editing, Manual Cropping, Resizing,
 * Brightness/Contrast, Text Overlay, Freehand Annotation, and Multi-Photo PDF Engine.
 */
object PhotoEditorEngine {

    data class NormalizedCropRect(
        val left: Float = 0f,
        val top: Float = 0f,
        val right: Float = 1f,
        val bottom: Float = 1f
    ) {
        fun clamped(): NormalizedCropRect {
            val l = left.coerceIn(0f, 0.90f)
            val t = top.coerceIn(0f, 0.90f)
            val r = right.coerceIn(l + 0.08f, 1f)
            val b = bottom.coerceIn(t + 0.08f, 1f)
            return NormalizedCropRect(l, t, r, b)
        }
    }

    data class TextAnnotation(
        val id: Long = System.nanoTime(),
        val text: String,
        val normX: Float = 0.5f,
        val normY: Float = 0.5f,
        val colorArgb: Int = Color.parseColor("#DC2626"),
        val sizeFraction: Float = 0.055f // relative to image width
    )

    data class DrawPoint(val normX: Float, val normY: Float)

    data class FreehandStroke(
        val points: List<DrawPoint>,
        val colorArgb: Int = Color.parseColor("#155EEF"),
        val strokeFraction: Float = 0.008f
    )

    data class PhotoEditState(
        val file: File,
        val crop: NormalizedCropRect = NormalizedCropRect(),
        val rotationDegrees: Int = 0,
        val resizePercent: Int = 100, // 40..150%
        val brightness: Float = 0f, // -100..100
        val contrast: Float = 1f, // 0.5..2.0
        val filter: ImageProcessingEngine.ScanFilter = ImageProcessingEngine.ScanFilter.ORIGINAL,
        val textAnnotations: List<TextAnnotation> = emptyList(),
        val strokes: List<FreehandStroke> = emptyList()
    )

    /**
     * Computes exact cropped & resized output dimensions (pure math — unit-testable on JVM).
     */
    fun computeOutputDimensions(
        srcWidth: Int,
        srcHeight: Int,
        crop: NormalizedCropRect,
        rotationDegrees: Int,
        resizePercent: Int,
        maxDimension: Int = 2600
    ): Pair<Int, Int> {
        val c = crop.clamped()
        val cropW = (srcWidth * (c.right - c.left)).roundToInt().coerceAtLeast(16)
        val cropH = (srcHeight * (c.bottom - c.top)).roundToInt().coerceAtLeast(16)
        val rot = ((rotationDegrees % 360) + 360) % 360
        val (rotW, rotH) = if (rot == 90 || rot == 270) cropH to cropW else cropW to cropH
        val scale = resizePercent.coerceIn(30, 200) / 100f
        var outW = (rotW * scale).roundToInt().coerceAtLeast(32)
        var outH = (rotH * scale).roundToInt().coerceAtLeast(32)
        val largest = maxOf(outW, outH)
        if (largest > maxDimension) {
            val down = maxDimension.toFloat() / largest.toFloat()
            outW = (outW * down).roundToInt().coerceAtLeast(32)
            outH = (outH * down).roundToInt().coerceAtLeast(32)
        }
        return outW to outH
    }

    /**
     * Computes a centered aspect-ratio crop rectangle inside [0..1] normalized image coordinates.
     */
    fun aspectRatioCrop(imageWidth: Int, imageHeight: Int, targetAspect: Float): NormalizedCropRect {
        val imgAspect = imageWidth.toFloat() / imageHeight.coerceAtLeast(1)
        return if (imgAspect > targetAspect) {
            val fracW = (targetAspect / imgAspect).coerceIn(0.15f, 1f)
            val marginX = (1f - fracW) / 2f
            NormalizedCropRect(marginX, 0.04f, 1f - marginX, 0.96f).clamped()
        } else {
            val fracH = (imgAspect / targetAspect).coerceIn(0.15f, 1f)
            val marginY = (1f - fracH) / 2f
            NormalizedCropRect(0.04f, marginY, 0.96f, 1f - marginY).clamped()
        }
    }

    fun decodeSampledBitmap(file: File, maxSide: Int = 1400): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    /**
     * Renders the final edited bitmap with manual crop, rotation, resize, brightness, contrast,
     * filter, freehand annotations, and text overlays baked in.
     */
    suspend fun renderEditedBitmap(
        state: PhotoEditState,
        maxDimension: Int = 2200
    ): Bitmap? = withContext(Dispatchers.IO) {
        val source = decodeSampledBitmap(state.file, maxDimension) ?: return@withContext null
        try {
            // 1. Apply manual crop
            val c = state.crop.clamped()
            val left = (source.width * c.left).roundToInt().coerceIn(0, source.width - 1)
            val top = (source.height * c.top).roundToInt().coerceIn(0, source.height - 1)
            val cropW = (source.width * (c.right - c.left)).roundToInt().coerceIn(1, source.width - left)
            val cropH = (source.height * (c.bottom - c.top)).roundToInt().coerceIn(1, source.height - top)
            val cropped = Bitmap.createBitmap(source, left, top, cropW, cropH)

            // 2. Apply rotation
            val rot = ((state.rotationDegrees % 360) + 360) % 360
            val rotated = if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, m, true).also {
                    if (cropped != source) cropped.recycle()
                }
            } else cropped

            // 3. Apply resize
            val (targetW, targetH) = computeOutputDimensions(
                srcWidth = source.width,
                srcHeight = source.height,
                crop = c,
                rotationDegrees = rot,
                resizePercent = state.resizePercent,
                maxDimension = maxDimension
            )
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)

            // 4. Draw with Brightness, Contrast & Filter ColorMatrix
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.colorFilter = buildColorFilter(state.brightness, state.contrast, state.filter)
            canvas.drawBitmap(
                rotated,
                Rect(0, 0, rotated.width, rotated.height),
                RectF(0f, 0f, targetW.toFloat(), targetH.toFloat()),
                paint
            )
            if (rotated != source) rotated.recycle()

            // 5. Bake Freehand Pen Annotations
            for (stroke in state.strokes) {
                if (stroke.points.size < 2) continue
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stroke.colorArgb
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = (targetW * stroke.strokeFraction).coerceAtLeast(3f)
                }
                val path = Path()
                stroke.points.forEachIndexed { idx, pt ->
                    val px = pt.normX * targetW
                    val py = pt.normY * targetH
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                canvas.drawPath(path, strokePaint)
            }

            // 6. Bake Text Annotations (with crisp backing halo for readability)
            for (note in state.textAnnotations) {
                if (note.text.isBlank()) continue
                val fontSize = (targetW * note.sizeFraction).coerceIn(20f, 180f)
                val x = note.normX * targetW
                val y = note.normY * targetH
                val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (note.colorArgb == Color.WHITE) Color.argb(180, 15, 23, 42) else Color.argb(200, 255, 255, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = fontSize * 0.14f
                    textSize = fontSize
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = note.colorArgb
                    style = Paint.Style.FILL
                    textSize = fontSize
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                canvas.drawText(note.text, x, y, haloPaint)
                canvas.drawText(note.text, x, y, fillPaint)
            }

            out
        } finally {
            source.recycle()
        }
    }

    suspend fun saveEditedPhoto(
        state: PhotoEditState,
        outputFile: File,
        jpegQuality: Int = 94
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val rendered = renderEditedBitmap(state, maxDimension = 2400)
                ?: error("Could not decode photo ${state.file.name}")
            try {
                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { fos ->
                    rendered.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(50, 100), fos)
                }
                outputFile
            } finally {
                rendered.recycle()
            }
        }
    }

    /**
     * Converts multiple edited photos (each with its own crop, rotation, resize, color, text & ink)
     * into a single clean multi-page PDF ready for direct printing or saving.
     */
    suspend fun convertEditedPhotosToPdf(
        states: List<PhotoEditState>,
        paperSize: PaperSize,
        marginPoints: Int = 18,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(states.isNotEmpty()) { "Add at least one photo to create a PDF" }
            val doc = PdfDocument()
            val pageW = paperSize.widthPoints
            val pageH = paperSize.heightPoints
            val margin = marginPoints.coerceIn(0, 72).toFloat()

            states.forEachIndexed { idx, state ->
                val bmp = renderEditedBitmap(state, maxDimension = 2000)
                    ?: error("Unable to render photo #${idx + 1}")
                try {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create())
                    page.canvas.drawColor(Color.WHITE)
                    val availW = (pageW - margin * 2).coerceAtLeast(32f)
                    val availH = (pageH - margin * 2).coerceAtLeast(32f)
                    val scale = minOf(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    val left = (pageW - drawW) / 2f
                    val top = (pageH - drawH) / 2f
                    page.canvas.drawBitmap(
                        bmp,
                        Rect(0, 0, bmp.width, bmp.height),
                        RectF(left, top, left + drawW, top + drawH),
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    )
                    doc.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { doc.writeTo(it) }
            doc.close()
            outputFile
        }
    }

    private fun buildColorFilter(
        brightness: Float,
        contrast: Float,
        filter: ImageProcessingEngine.ScanFilter
    ): ColorMatrixColorFilter {
        val effContrast = when (filter) {
            ImageProcessingEngine.ScanFilter.MAGIC_DOC -> (contrast * 1.25f).coerceIn(0.5f, 2.5f)
            ImageProcessingEngine.ScanFilter.BLACK_WHITE -> (contrast * 1.80f).coerceIn(0.8f, 3.0f)
            else -> contrast.coerceIn(0.5f, 2.2f)
        }
        val effBright = when (filter) {
            ImageProcessingEngine.ScanFilter.MAGIC_DOC -> brightness + 14f
            ImageProcessingEngine.ScanFilter.BLACK_WHITE -> brightness + 10f
            else -> brightness
        }
        val cm = ColorMatrix()
        if (filter == ImageProcessingEngine.ScanFilter.GRAYSCALE || filter == ImageProcessingEngine.ScanFilter.BLACK_WHITE) {
            cm.setSaturation(0f)
        } else if (filter == ImageProcessingEngine.ScanFilter.MAGIC_DOC) {
            cm.setSaturation(1.12f)
        }
        val t = (-0.5f * effContrast + 0.5f) * 255f + effBright
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    effContrast, 0f, 0f, 0f, t,
                    0f, effContrast, 0f, 0f, t,
                    0f, 0f, effContrast, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        return ColorMatrixColorFilter(cm)
    }
}
