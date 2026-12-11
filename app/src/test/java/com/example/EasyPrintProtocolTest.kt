package com.example

import com.example.data.model.ColorMode
import com.example.data.model.PaperSize
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintQuality
import com.example.printing.IppCodec
import com.example.printing.PrintDocumentFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

class EasyPrintProtocolTest {

    @Test
    fun `encode and parse IPP Get-Printer-Attributes and Print-Job`() {
        val uri = "ipp://192.168.1.50:631/ipp/print"
        val getAttrs = IppCodec.buildGetPrinterAttributes(uri, requestId = 42)
        // Verify version 2.0, operation 0x000B, requestId 42
        assertEquals(2, getAttrs[0].toInt())
        assertEquals(0, getAttrs[1].toInt())
        assertEquals(0x00, getAttrs[2].toInt())
        assertEquals(0x0B, getAttrs[3].toInt())
        assertEquals(IppCodec.TAG_END_OF_ATTRIBUTES, getAttrs.last().toInt())

        val printJob = IppCodec.buildPrintJobHeader(
            printerUri = uri,
            jobName = "Invoice.pdf",
            documentFormat = "application/pdf",
            options = PrintJobOptions(
                copies = 3,
                paperSize = PaperSize.A4,
                quality = PrintQuality.HIGH,
                colorMode = ColorMode.COLOR
            ),
            requestId = 77
        )
        assertEquals(IppCodec.OP_PRINT_JOB, ((printJob[2].toInt() and 0xFF) shl 8) or (printJob[3].toInt() and 0xFF))
        assertEquals(IppCodec.TAG_END_OF_ATTRIBUTES, printJob.last().toInt())
    }

    @Test
    fun `parse IPP response attributes including job-id, job-state, and paper-empty reason`() {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(2)
        out.writeByte(0)
        out.writeShort(0x0000) // successful-ok
        out.writeInt(99)
        out.writeByte(IppCodec.TAG_JOB_ATTRIBUTES)

        fun writeStr(tag: Int, name: String, value: String) {
            val nb = name.toByteArray(StandardCharsets.UTF_8)
            val vb = value.toByteArray(StandardCharsets.UTF_8)
            out.writeByte(tag)
            out.writeShort(nb.size); out.write(nb)
            out.writeShort(vb.size); out.write(vb)
        }
        fun writeInt(tag: Int, name: String, value: Int) {
            val nb = name.toByteArray(StandardCharsets.UTF_8)
            out.writeByte(tag)
            out.writeShort(nb.size); out.write(nb)
            out.writeShort(4); out.writeInt(value)
        }

        writeInt(IppCodec.TAG_INTEGER, "job-id", 15)
        writeInt(IppCodec.TAG_ENUM, "job-state", IppCodec.JOB_STATE_PROCESSING)
        writeInt(IppCodec.TAG_INTEGER, "job-impressions-completed", 4)
        writeStr(IppCodec.TAG_TEXT_WITHOUT_LANGUAGE, "printer-make-and-model", "HP Smart Tank 580")
        writeStr(IppCodec.TAG_KEYWORD, "printer-state-reasons", "media-empty")
        out.writeByte(IppCodec.TAG_END_OF_ATTRIBUTES)

        val parsed = IppCodec.parseResponse(baos.toByteArray())
        assertTrue(parsed.isSuccess)
        assertEquals(15, parsed.getInt("job-id"))
        assertEquals(IppCodec.JOB_STATE_PROCESSING, parsed.getInt("job-state"))
        assertEquals(4, parsed.getInt("job-impressions-completed"))
        assertEquals("HP Smart Tank 580", parsed.getString("printer-make-and-model"))
        assertEquals(listOf("media-empty"), parsed.getStrings("printer-state-reasons"))
    }

    @Test
    fun `PWG Raster header adheres to 1796-byte PWG 5102_4 specification`() {
        val header = PrintDocumentFormatter.buildPwgPageHeader(
            widthPx = 1240,
            heightPx = 1754,
            dpi = 150,
            bitsPerColor = 8,
            bitsPerPixel = 24,
            bytesPerLine = 1240 * 3,
            colorSpace = 19,
            numColors = 3
        )
        assertEquals(1796, header.size)
        val magic = String(header, 0, 9, StandardCharsets.UTF_8)
        assertEquals("PwgRaster", magic)
    }

    @Test
    fun `page range parser handles ranges, singles, and bounds safely`() {
        assertEquals(listOf(0, 1, 2, 4), PrintDocumentFormatter.parsePageRange("1-3, 5", 10))
        assertEquals(listOf(0, 1, 2), PrintDocumentFormatter.parsePageRange("", 3))
    }
}
