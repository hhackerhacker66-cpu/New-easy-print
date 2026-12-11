package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.example.data.model.PaperSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * 100% Offline Native PDF Engine:
 * Open, View/Render, Merge, Split, Compress, Rotate, Delete, Rearrange, Extract,
 * PDF to Image (JPG/PNG + Gallery export), and Image to PDF (multi-select, crop, rotate, margins, paper size).
 */
object PdfProcessingEngine {

    data class PageOperation(
        val sourcePageIndex: Int,
        val rotationDegrees: Int = 0
    )

    data class ImageToPdfItem(
        val file: File,
        val rotationDegrees: Int = 0,
        val cropLeft: Float = 0f,
        val cropTop: Float = 0f,
        val cropRight: Float = 1f,
        val cropBottom: Float = 1f
    )

    data class CompressionResult(
        val outputFile: File,
        val originalBytes: Long,
        val compressedBytes: Long
    )

    suspend fun getPageCount(pdfFile: File): Int = withContext(Dispatchers.IO) {
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        }.getOrDefault(0)
    }

    suspend fun renderPageBitmap(
        pdfFile: File,
        pageIndex: Int,
        targetWidth: Int = 900
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (pageIndex !in 0 until renderer.pageCount) return@withContext null
                    renderer.openPage(pageIndex).use { page ->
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

    suspend fun mergePdfs(
        inputFiles: List<File>,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputFiles.size >= 2) { "Select at least 2 PDF files to merge" }
            val outDoc = PdfDocument()
            var outPageNumber = 1

            for (input in inputFiles) {
                ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            renderer.openPage(i).use { srcPage ->
                                val w = srcPage.width.coerceAtLeast(1)
                                val h = srcPage.height.coerceAtLeast(1)
                                val scale = 2.0f
                                val bmp = Bitmap.createBitmap(
                                    (w * scale).toInt(),
                                    (h * scale).toInt(),
                                    Bitmap.Config.ARGB_8888
                                )
                                bmp.eraseColor(Color.WHITE)
                                srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                                val newPage = outDoc.startPage(
                                    PdfDocument.PageInfo.Builder(w, h, outPageNumber++).create()
                                )
                                newPage.canvas.drawBitmap(
                                    bmp,
                                    null,
                                    RectF(0f, 0f, w.toFloat(), h.toFloat()),
                                    Paint(Paint.FILTER_BITMAP_FLAG)
                                )
                                outDoc.finishPage(newPage)
                                bmp.recycle()
                            }
                        }
                    }
                }
            }

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { outDoc.writeTo(it) }
            outDoc.close()
            outputFile
        }
    }

    suspend fun splitPdf(
        inputFile: File,
        ranges: List<List<Int>>, // 0-based page index groups
        outputDir: File,
        baseName: String
    ): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            require(ranges.isNotEmpty()) { "Specify at least one page range to split" }
            outputDir.mkdirs()
            val outputs = mutableListOf<File>()
            ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    ranges.forEachIndexed { groupIdx, pageList ->
                        val validPages = pageList.filter { it in 0 until renderer.pageCount }
                        if (validPages.isEmpty()) return@forEachIndexed
                        val outDoc = PdfDocument()
                        validPages.forEachIndexed { idx, pageIndex ->
                            renderer.openPage(pageIndex).use { srcPage ->
                                val w = srcPage.width.coerceAtLeast(1)
                                val h = srcPage.height.coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val outPage = outDoc.startPage(PdfDocument.PageInfo.Builder(w, h, idx + 1).create())
                                outPage.canvas.drawBitmap(
                                    bmp, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG)
                                )
                                outDoc.finishPage(outPage)
                                bmp.recycle()
                            }
                        }
                        val outFile = File(outputDir, "${baseName}_part${groupIdx + 1}.pdf")
                        FileOutputStream(outFile).use { outDoc.writeTo(it) }
                        outDoc.close()
                        outputs.add(outFile)
                    }
                }
            }
            outputs
        }
    }

    /**
     * Applies Rotate, Delete, Rearrange, and Extract page operations in one clean rebuild pass.
     */
    suspend fun transformPdfPages(
        inputFile: File,
        operations: List<PageOperation>,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(operations.isNotEmpty()) { "At least one page must remain in the PDF" }
            val outDoc = PdfDocument()
            ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    operations.forEachIndexed { idx, op ->
                        if (op.sourcePageIndex !in 0 until renderer.pageCount) return@forEachIndexed
                        renderer.openPage(op.sourcePageIndex).use { srcPage ->
                            val rawW = srcPage.width.coerceAtLeast(1)
                            val rawH = srcPage.height.coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(rawW * 2, rawH * 2, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                            val normalizedRot = ((op.rotationDegrees % 360) + 360) % 360
                            val rotated = if (normalizedRot != 0) {
                                val matrix = Matrix().apply { postRotate(normalizedRot.toFloat()) }
                                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true).also {
                                    bmp.recycle()
                                }
                            } else bmp

                            val swap = normalizedRot == 90 || normalizedRot == 270
                            val outW = if (swap) rawH else rawW
                            val outH = if (swap) rawW else rawH
                            val page = outDoc.startPage(PdfDocument.PageInfo.Builder(outW, outH, idx + 1).create())
                            page.canvas.drawBitmap(
                                rotated,
                                null,
                                RectF(0f, 0f, outW.toFloat(), outH.toFloat()),
                                Paint(Paint.FILTER_BITMAP_FLAG)
                            )
                            outDoc.finishPage(page)
                            rotated.recycle()
                        }
                    }
                }
            }
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { outDoc.writeTo(it) }
            outDoc.close()
            outputFile
        }
    }

    /**
     * Compresses a PDF by downscaling & JPEG re-encoding each page cleanly.
     * level: 1 = Light (82% / 1.5x), 2 = Balanced (62% / 1.25x), 3 = Maximum (42% / 1.0x)
     */
    suspend fun compressPdf(
        inputFile: File,
        outputFile: File,
        level: Int = 2
    ): Result<CompressionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val scale = when (level) {
                1 -> 1.5f
                3 -> 0.9f
                else -> 1.15f
            }
            val jpegQuality = when (level) {
                1 -> 80
                3 -> 40
                else -> 60
            }
            val originalBytes = inputFile.length()
            val outDoc = PdfDocument()

            ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { srcPage ->
                            val w = srcPage.width.coerceAtLeast(1)
                            val h = srcPage.height.coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(
                                (w * scale).toInt().coerceAtLeast(100),
                                (h * scale).toInt().coerceAtLeast(100),
                                Bitmap.Config.RGB_565
                            )
                            bmp.eraseColor(Color.WHITE)
                            srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val jpegStream = ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, jpegStream)
                            bmp.recycle()
                            val compressedBytes = jpegStream.toByteArray()
                            val decoded = BitmapFactory.decodeByteArray(compressedBytes, 0, compressedBytes.size)

                            val outPage = outDoc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                            outPage.canvas.drawBitmap(
                                decoded,
                                null,
                                RectF(0f, 0f, w.toFloat(), h.toFloat()),
                                Paint(Paint.FILTER_BITMAP_FLAG)
                            )
                            outDoc.finishPage(outPage)
                            decoded.recycle()
                        }
                    }
                }
            }
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { outDoc.writeTo(it) }
            outDoc.close()
            CompressionResult(outputFile, originalBytes, outputFile.length())
        }
    }

    suspend fun pdfToImages(
        context: Context,
        inputFile: File,
        pageIndices: List<Int>,
        isPng: Boolean,
        quality: Int,
        dpiScale: Float = 2.0f,
        saveToGallery: Boolean,
        outputDir: File
    ): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            outputDir.mkdirs()
            val saved = mutableListOf<File>()
            val ext = if (isPng) "png" else "jpg"
            val baseName = inputFile.nameWithoutExtension.replace(Regex("[^a-zA-Z0-9._-]"), "_")

            ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val targetPages = pageIndices.filter { it in 0 until renderer.pageCount }
                    require(targetPages.isNotEmpty()) { "No valid pages selected" }

                    for (index in targetPages) {
                        renderer.openPage(index).use { page ->
                            val w = (page.width * dpiScale).toInt().coerceIn(300, 2600)
                            val h = (page.height * dpiScale).toInt().coerceIn(300, 3600)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                            val fileName = "${baseName}_page_${index + 1}.$ext"
                            val outFile = File(outputDir, fileName)
                            FileOutputStream(outFile).use { fos ->
                                bmp.compress(
                                    if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                                    quality.coerceIn(30, 100),
                                    fos
                                )
                            }
                            if (saveToGallery) {
                                saveBitmapToGallery(context, bmp, fileName, isPng, quality)
                            }
                            bmp.recycle()
                            saved.add(outFile)
                        }
                    }
                }
            }
            saved
        }
    }

    suspend fun imagesToPdf(
        items: List<ImageToPdfItem>,
        paperSize: PaperSize,
        marginPoints: Int,
        jpegQuality: Int,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(items.isNotEmpty()) { "Select at least one image" }
            val doc = PdfDocument()
            val pageW = paperSize.widthPoints
            val pageH = paperSize.heightPoints
            val margin = marginPoints.coerceIn(0, 72).toFloat()

            items.forEachIndexed { idx, item ->
                val rawBmp = BitmapFactory.decodeFile(item.file.absolutePath)
                    ?: error("Failed to decode ${item.file.name}")

                // Apply crop rect
                val cLeft = (rawBmp.width * item.cropLeft.coerceIn(0f, 0.9f)).toInt()
                val cTop = (rawBmp.height * item.cropTop.coerceIn(0f, 0.9f)).toInt()
                val cRight = (rawBmp.width * item.cropRight.coerceIn(0.1f, 1f)).toInt().coerceAtLeast(cLeft + 1)
                val cBottom = (rawBmp.height * item.cropBottom.coerceIn(0.1f, 1f)).toInt().coerceAtLeast(cTop + 1)
                val cropped = Bitmap.createBitmap(rawBmp, cLeft, cTop, cRight - cLeft, cBottom - cTop)
                if (cropped != rawBmp) rawBmp.recycle()

                // Apply rotation
                val rot = ((item.rotationDegrees % 360) + 360) % 360
                val rotated = if (rot != 0) {
                    val m = Matrix().apply { postRotate(rot.toFloat()) }
                    Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, m, true).also {
                        cropped.recycle()
                    }
                } else cropped

                // Apply JPEG quality optimization if below 95%
                val finalBmp = if (jpegQuality < 95) {
                    val baos = ByteArrayOutputStream()
                    rotated.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 95), baos)
                    rotated.recycle()
                    val bytes = baos.toByteArray()
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } else rotated

                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create())
                page.canvas.drawColor(Color.WHITE)

                val availW = (pageW - margin * 2).coerceAtLeast(32f)
                val availH = (pageH - margin * 2).coerceAtLeast(32f)
                val scale = minOf(availW / finalBmp.width.toFloat(), availH / finalBmp.height.toFloat())
                val drawW = finalBmp.width * scale
                val drawH = finalBmp.height * scale
                val left = (pageW - drawW) / 2f
                val top = (pageH - drawH) / 2f

                page.canvas.drawBitmap(
                    finalBmp,
                    Rect(0, 0, finalBmp.width, finalBmp.height),
                    RectF(left, top, left + drawW, top + drawH),
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )
                doc.finishPage(page)
                finalBmp.recycle()
            }

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { doc.writeTo(it) }
            doc.close()
            outputFile
        }
    }

    fun saveBitmapToGallery(
        context: Context,
        bitmap: Bitmap,
        displayName: String,
        isPng: Boolean,
        quality: Int = 92
    ): Boolean {
        return runCatching {
            val mimeType = if (isPng) "image/png" else "image/jpeg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/EasyPrint")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(
                    if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                    quality.coerceIn(30, 100),
                    out
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        }.getOrDefault(false)
    }
}
