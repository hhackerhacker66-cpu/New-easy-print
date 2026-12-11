package com.example

import com.example.data.model.ColorMode
import com.example.data.model.DuplexMode
import com.example.data.model.LivePrintState
import com.example.data.model.PaperMediaType
import com.example.data.model.PaperSize
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintOrientation
import com.example.data.model.PrintPhase
import com.example.data.model.PrintQuality
import com.example.engine.PhotoEditorEngine
import com.example.printing.DirectPrintEngine
import com.example.printing.IppCodec
import com.example.printing.PrintDocumentFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class PrintingUpgradeUnitTest {

    @Test
    fun duplicateSubmissionGuard_blocksActiveTransmissionAndRecentDuplicate() {
        val fp = "printer1|/doc.pdf|2|A4"

        // Always block while actively preparing/connecting/transmitting
        assertTrue(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.TRANSMITTING,
                lastFingerprint = null,
                newFingerprint = fp,
                elapsedMs = 10_000L,
                forceRetry = false
            )
        )

        // Block identical submission within 2500ms window
        assertTrue(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.SENT_TO_PRINTER,
                lastFingerprint = fp,
                newFingerprint = fp,
                elapsedMs = 800L,
                forceRetry = false
            )
        )

        // Allow identical submission after debounce window expires
        assertFalse(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.SENT_TO_PRINTER,
                lastFingerprint = fp,
                newFingerprint = fp,
                elapsedMs = 3000L,
                forceRetry = false
            )
        )

        // Allow explicit user retry even immediately
        assertFalse(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.FAILED,
                lastFingerprint = fp,
                newFingerprint = fp,
                elapsedMs = 100L,
                forceRetry = true
            )
        )

        // Allow distinct document immediately when idle/sent
        assertFalse(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.SENT_TO_PRINTER,
                lastFingerprint = fp,
                newFingerprint = "printer1|/other.pdf|1|A4",
                elapsedMs = 200L,
                forceRetry = false
            )
        )
    }

    @Test
    fun truthfulPrintPhase_distinguishesSentFromPhysicallyCompleted() {
        assertNotEquals(PrintPhase.SENT_TO_PRINTER, PrintPhase.COMPLETED)
        val defaultState = LivePrintState()
        assertFalse(defaultState.isPhysicalCompletionConfirmed)
        assertFalse(defaultState.isTelemetryPhysical)
        assertEquals(PrintPhase.IDLE, defaultState.phase)
    }

    @Test
    fun orientationSwapsPageDimensionsCorrectly() {
        val (portW, portH) = PrintDocumentFormatter.pageDimensionsPoints(PaperSize.A4, PrintOrientation.PORTRAIT)
        val (landW, landH) = PrintDocumentFormatter.pageDimensionsPoints(PaperSize.A4, PrintOrientation.LANDSCAPE)

        assertTrue(portH > portW)
        assertEquals(portH, landW)
        assertEquals(portW, landH)
    }

    @Test
    fun ippPrintJobHeader_encodesOrientationCopiesColorDuplexAndMedia() {
        val options = PrintJobOptions(
            copies = 3,
            paperSize = PaperSize.PHOTO_5X7,
            quality = PrintQuality.HIGH,
            colorMode = ColorMode.GRAYSCALE,
            duplexMode = DuplexMode.TWO_SIDED_LONG,
            orientation = PrintOrientation.LANDSCAPE,
            mediaType = PaperMediaType.PHOTO_GLOSSY
        )
        val header = IppCodec.buildPrintJobHeader(
            printerUri = "ipp://192.168.1.50:631/ipp/print",
            jobName = "Invoice.pdf",
            documentFormat = "application/pdf",
            options = options,
            requestId = 42
        )
        val text = String(header, StandardCharsets.ISO_8859_1)
        assertTrue(text.contains("orientation-requested"))
        assertTrue(text.contains("print-color-mode"))
        assertTrue(text.contains("monochrome"))
        assertTrue(text.contains("two-sided-long-edge"))
        assertTrue(text.contains("na_5x7_5x7in"))
        assertTrue(text.contains("copies"))
    }

    @Test
    fun photoEditor_cropClampingAndDimensionMath() {
        // Out-of-bounds crop clamps cleanly with minimum width/height >= 0.08
        val clamped = PhotoEditorEngine.NormalizedCropRect(-0.5f, 0.95f, 0.02f, 1.5f).clamped()
        assertTrue(clamped.left >= 0f)
        assertTrue(clamped.right - clamped.left >= 0.079f)
        assertTrue(clamped.bottom - clamped.top >= 0.079f)
        assertTrue(clamped.right <= 1f)
        assertTrue(clamped.bottom <= 1f)

        // 90-degree rotation swaps dimensions & resize scales accurately
        val (w, h) = PhotoEditorEngine.computeOutputDimensions(
            srcWidth = 2000,
            srcHeight = 1000,
            crop = PhotoEditorEngine.NormalizedCropRect(0f, 0f, 1f, 1f),
            rotationDegrees = 90,
            resizePercent = 50,
            maxDimension = 2600
        )
        assertEquals(500, w)
        assertEquals(1000, h)

        // Aspect ratio crop produces centered crop inside bounds
        val squareCrop = PhotoEditorEngine.aspectRatioCrop(2000, 1000, 1f)
        assertTrue(squareCrop.left > 0.2f && squareCrop.right < 0.8f)
    }

    @Test
    fun pageRangeParser_handlesComplexAndEdgeRanges() {
        assertEquals(listOf(0, 1, 2, 4), PrintDocumentFormatter.parsePageRange("1-3, 5", 10))
        assertEquals(listOf(0, 1, 2), PrintDocumentFormatter.parsePageRange("", 3))
        assertEquals(listOf(2, 3), PrintDocumentFormatter.parsePageRange("3-99", 4))
    }
}
