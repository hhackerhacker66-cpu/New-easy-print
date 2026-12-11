package com.example

import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrinterProtocol
import com.example.printing.IppCodec
import com.example.printing.NetworkProtocolEngine
import com.example.printing.PrinterLanguageEncoders
import com.example.printing.WifiNetworkBinder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Real loopback TCP socket integration tests for Easy Print's native wire protocols:
 * - IPP 2.0 Get-Printer-Attributes, Create-Job (with 0x040B attribute fallback), Send-Document,
 *   and orphaned job Cancel-Job cleanup on 0x040A format rejection or mid-transfer cancel
 * - Raw TCP AppSocket (Port 9100 style) multi-copy streaming
 * - RFC 1179 LPR / LPD handshake and payload verification
 * - PWG Raster / Apple URF PackBits lossless round-trip verification
 */
class DirectPrintProtocolLoopbackTest {

    // ---------- Minimal real HTTP/1.1 IPP Responder over loopback TCP ----------

    private data class CapturedIppRequest(
        val operationId: Int,
        val requestId: Int,
        val rawIppBytes: ByteArray,
        val documentPayload: ByteArray
    )

    private fun startLoopbackIppServer(
        handler: (CapturedIppRequest) -> ByteArray
    ): Pair<ServerSocket, Thread> {
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true, name = "loopback-ipp") {
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                thread(isDaemon = true) {
                    client.use { sock ->
                        sock.soTimeout = 5000
                        val inp = BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()
                        try {
                            val headerBytes = readUntilHeaderEnd(inp) ?: return@use
                            val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)
                            val contentLength = Regex("(?i)Content-Length:\\s*(\\d+)")
                                .find(headerText)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                            val body = readExactBytes(inp, contentLength)
                            val captured = parseIncomingIppRequest(body)
                            val ippResp = handler(captured)
                            val httpResp = buildString {
                                append("HTTP/1.1 200 OK\r\n")
                                append("Content-Type: application/ipp\r\n")
                                append("Content-Length: ${ippResp.size}\r\n")
                                append("Connection: close\r\n\r\n")
                            }.toByteArray(StandardCharsets.ISO_8859_1)
                            out.write(httpResp)
                            out.write(ippResp)
                            out.flush()
                        } catch (_: Exception) {
                            // Expected when client intentionally aborts mid-transfer during cancel test
                        }
                    }
                }
            }
        }
        return server to worker
    }

    private fun readUntilHeaderEnd(inp: InputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = inp.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toByteArray()
            baos.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return baos.toByteArray()
                b == '\r'.code -> 1
                else -> 0
            }
        }
    }

    private fun readExactBytes(inp: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = inp.read(buf, read, count - read)
            if (n <= 0) throw IOException("EOF after $read/$count bytes")
            read += n
        }
        return buf
    }

    private fun parseIncomingIppRequest(body: ByteArray): CapturedIppRequest {
        val opId = ((body[2].toInt() and 0xFF) shl 8) or (body[3].toInt() and 0xFF)
        val reqId = ((body[4].toInt() and 0xFF) shl 24) or
            ((body[5].toInt() and 0xFF) shl 16) or
            ((body[6].toInt() and 0xFF) shl 8) or
            (body[7].toInt() and 0xFF)
        // Walk IPP attribute tags starting at offset 8 until TAG_END_OF_ATTRIBUTES (0x03)
        var pos = 8
        while (pos < body.size) {
            val tag = body[pos++].toInt() and 0xFF
            if (tag == IppCodec.TAG_END_OF_ATTRIBUTES) break
            if (tag in 0x00..0x0F) continue
            val nameLen = ((body[pos].toInt() and 0xFF) shl 8) or (body[pos + 1].toInt() and 0xFF)
            pos += 2 + nameLen
            val valLen = ((body[pos].toInt() and 0xFF) shl 8) or (body[pos + 1].toInt() and 0xFF)
            pos += 2 + valLen
        }
        val payload = if (pos < body.size) body.copyOfRange(pos, body.size) else ByteArray(0)
        return CapturedIppRequest(opId, reqId, body, payload)
    }

    private fun buildIppResponse(
        statusCode: Int,
        requestId: Int,
        intAttrs: Map<String, Int> = emptyMap(),
        stringMultiAttrs: Map<String, Pair<Int, List<String>>> = emptyMap()
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(2)
        out.writeByte(0)
        out.writeShort(statusCode)
        out.writeInt(requestId)
        out.writeByte(IppCodec.TAG_OPERATION_ATTRIBUTES)
        writeStrAttr(out, IppCodec.TAG_CHARSET, "attributes-charset", "utf-8")
        writeStrAttr(out, IppCodec.TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        if (intAttrs.isNotEmpty() || stringMultiAttrs.isNotEmpty()) {
            out.writeByte(IppCodec.TAG_JOB_ATTRIBUTES)
            intAttrs.forEach { (k, v) ->
                out.writeByte(IppCodec.TAG_INTEGER)
                val kb = k.toByteArray(StandardCharsets.UTF_8)
                out.writeShort(kb.size)
                out.write(kb)
                out.writeShort(4)
                out.writeInt(v)
            }
            stringMultiAttrs.forEach { (k, pair) ->
                val (tag, values) = pair
                values.forEachIndexed { idx, value ->
                    writeStrAttr(out, tag, if (idx == 0) k else "", value)
                }
            }
        }
        out.writeByte(IppCodec.TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    private fun writeStrAttr(out: DataOutputStream, tag: Int, name: String, value: String) {
        val nb = name.toByteArray(StandardCharsets.UTF_8)
        val vb = value.toByteArray(StandardCharsets.UTF_8)
        out.writeByte(tag)
        out.writeShort(nb.size)
        out.write(nb)
        out.writeShort(vb.size)
        out.write(vb)
    }

    // ---------- 1. HP Smart Tank 580-590 IPP Flow (Attributes + 0x040B fallback + Send-Document) ----------

    @Test
    fun ippHpSmartTankFlow_handlesAttributesAnd040BFallbackAndStreamsExactBytes() = runBlocking {
        val opsSeen = CopyOnWriteArrayList<Int>()
        val createJobAttempts = AtomicInteger(0)
        val receivedDoc = AtomicReference<ByteArray>(ByteArray(0))

        val (server, _) = startLoopbackIppServer { req ->
            opsSeen.add(req.operationId)
            when (req.operationId) {
                IppCodec.OP_GET_PRINTER_ATTRIBUTES -> buildIppResponse(
                    statusCode = 0x0000,
                    requestId = req.requestId,
                    intAttrs = mapOf("printer-state" to IppCodec.PRINTER_STATE_IDLE),
                    stringMultiAttrs = mapOf(
                        "printer-make-and-model" to (IppCodec.TAG_TEXT_WITHOUT_LANGUAGE to listOf("HP Smart Tank 580-590 series")),
                        "document-format-supported" to (IppCodec.TAG_MIME_MEDIA_TYPE to listOf("image/pwg-raster", "image/urf", "application/PCLm", "image/jpeg"))
                    )
                )
                IppCodec.OP_CREATE_JOB -> {
                    val attempt = createJobAttempts.incrementAndGet()
                    if (attempt == 1) {
                        // Simulate strict HP firmware rejecting an extended job-template attribute
                        buildIppResponse(statusCode = 0x040B, requestId = req.requestId)
                    } else {
                        buildIppResponse(
                            statusCode = 0x0000,
                            requestId = req.requestId,
                            intAttrs = mapOf("job-id" to 77)
                        )
                    }
                }
                IppCodec.OP_SEND_DOCUMENT -> {
                    receivedDoc.set(req.documentPayload)
                    buildIppResponse(
                        statusCode = 0x0000,
                        requestId = req.requestId,
                        intAttrs = mapOf("job-id" to 77)
                    )
                }
                else -> buildIppResponse(0x0000, req.requestId)
            }
        }

        val tempPayload = File.createTempFile("hp_pwg_test_", ".pwg")
        val payloadBytes = ("RaS2" + "A".repeat(40_000)).toByteArray(StandardCharsets.ISO_8859_1)
        tempPayload.writeBytes(payloadBytes)

        try {
            val engine = NetworkProtocolEngine(WifiNetworkBinder(null))
            val attrs = engine.queryIppAttributes("127.0.0.1", server.localPort, "/ipp/print", useTls = false)
            assertNotNull(attrs)
            assertEquals("HP Smart Tank 580-590 series", attrs?.getString("printer-make-and-model"))
            assertTrue(attrs?.getStrings("document-format-supported")?.contains("image/pwg-raster") == true)

            val printer = DiscoveredPrinter(
                id = "hp-loopback",
                name = "HP Smart Tank 580-590 series",
                model = "HP Smart Tank 580-590 series",
                manufacturer = "HP",
                isHpPrinter = true,
                connectionType = ConnectionType.WIFI_DIRECT,
                protocol = PrinterProtocol.IPP_EVERYWHERE,
                ipAddress = "127.0.0.1",
                port = server.localPort,
                resourcePath = "/ipp/print"
            )

            val progressPoints = mutableListOf<Long>()
            val result = engine.submitIppDocument(
                printer = printer,
                payloadFile = tempPayload,
                docName = "Test_A4.pdf",
                docMime = "image/pwg-raster",
                options = PrintJobOptions(),
                timeoutSec = 8,
                preferCreateJob = true
            ) { sent, _ -> progressPoints.add(sent) }

            assertTrue("Expected IPP Create-Job + Send-Document success", result.success)
            assertEquals(77, result.remoteJobId)
            assertEquals(2, createJobAttempts.get())
            assertArrayEquals(payloadBytes, receivedDoc.get())
            assertTrue("Expected monotonic real byte progress", progressPoints.size >= 2)
            assertTrue(progressPoints.zipWithNext().all { (a, b) -> b >= a })
            assertEquals(
                listOf(
                    IppCodec.OP_GET_PRINTER_ATTRIBUTES,
                    IppCodec.OP_CREATE_JOB,
                    IppCodec.OP_CREATE_JOB,
                    IppCodec.OP_SEND_DOCUMENT
                ),
                opsSeen
            )
        } finally {
            tempPayload.delete()
            server.close()
        }
    }

    // ---------- 2. Orphaned Create-Job Cancel-Job Cleanup on 0x040A Format Rejection ----------

    @Test
    fun ippSendDocumentFormatRejected040A_automaticallyCancelsOrphanedJob() = runBlocking {
        val opsSeen = CopyOnWriteArrayList<Int>()
        val (server, _) = startLoopbackIppServer { req ->
            opsSeen.add(req.operationId)
            when (req.operationId) {
                IppCodec.OP_CREATE_JOB -> buildIppResponse(0x0000, req.requestId, intAttrs = mapOf("job-id" to 88))
                IppCodec.OP_SEND_DOCUMENT -> buildIppResponse(0x040A, req.requestId)
                IppCodec.OP_CANCEL_JOB -> buildIppResponse(0x0000, req.requestId)
                else -> buildIppResponse(0x0000, req.requestId)
            }
        }

        val tempPayload = File.createTempFile("pdf_reject_", ".pdf")
        tempPayload.writeBytes("%PDF-1.4\n%%EOF".toByteArray())

        try {
            val engine = NetworkProtocolEngine(WifiNetworkBinder(null))
            val printer = DiscoveredPrinter(
                id = "hp-reject",
                name = "HP Smart Tank 580",
                model = "HP Smart Tank 580-590 series",
                manufacturer = "HP",
                isHpPrinter = true,
                connectionType = ConnectionType.WIFI_DIRECT,
                protocol = PrinterProtocol.IPP_EVERYWHERE,
                ipAddress = "127.0.0.1",
                port = server.localPort,
                resourcePath = "/ipp/print"
            )

            val result = engine.submitIppDocument(
                printer = printer,
                payloadFile = tempPayload,
                docName = "Invoice.pdf",
                docMime = "application/pdf",
                options = PrintJobOptions(),
                timeoutSec = 8,
                preferCreateJob = true
            ) { _, _ -> }

            assertFalse(result.success)
            assertTrue("Expected 0x040A format-not-supported flag", result.isFormatNotSupported)
            assertEquals(
                listOf(IppCodec.OP_CREATE_JOB, IppCodec.OP_SEND_DOCUMENT, IppCodec.OP_CANCEL_JOB),
                opsSeen
            )
        } finally {
            tempPayload.delete()
            server.close()
        }
    }

    // ---------- 3. Mid-Transfer Cancellation Aborts Immediately & Cleans Remote Job ----------

    @Test
    fun ippMidTransferCancel_abortsStreamingAndCancelsRemoteJob() = runBlocking {
        val cancelReceived = AtomicBoolean(false)
        val (server, _) = startLoopbackIppServer { req ->
            when (req.operationId) {
                IppCodec.OP_CREATE_JOB -> buildIppResponse(0x0000, req.requestId, intAttrs = mapOf("job-id" to 91))
                IppCodec.OP_CANCEL_JOB -> {
                    cancelReceived.set(true)
                    buildIppResponse(0x0000, req.requestId)
                }
                else -> buildIppResponse(0x0000, req.requestId)
            }
        }

        val tempPayload = File.createTempFile("large_cancel_", ".bin")
        tempPayload.writeBytes(ByteArray(128 * 1024) { (it and 0x7F).toByte() })

        try {
            val engine = NetworkProtocolEngine(WifiNetworkBinder(null))
            val printer = DiscoveredPrinter(
                id = "cancel-printer",
                name = "HP Smart Tank 580",
                model = "HP Smart Tank 580-590 series",
                manufacturer = "HP",
                isHpPrinter = true,
                connectionType = ConnectionType.WIFI_DIRECT,
                protocol = PrinterProtocol.IPP_EVERYWHERE,
                ipAddress = "127.0.0.1",
                port = server.localPort,
                resourcePath = "/ipp/print"
            )

            val cancelFlag = AtomicBoolean(false)
            var thrown: Throwable? = null
            try {
                engine.submitIppDocument(
                    printer = printer,
                    payloadFile = tempPayload,
                    docName = "LargeJob.pwg",
                    docMime = "image/pwg-raster",
                    options = PrintJobOptions(),
                    timeoutSec = 8,
                    preferCreateJob = true,
                    isCancelled = { cancelFlag.get() }
                ) { sent, _ ->
                    if (sent > 0L) cancelFlag.set(true)
                }
            } catch (t: Throwable) {
                thrown = t
            }

            assertNotNull("Mid-transfer cancellation must throw, never report fake success", thrown)
            assertTrue(
                "Expected CANCELLED_BY_USER, got ${thrown?.message}",
                thrown?.message?.contains("CANCELLED_BY_USER") == true
            )
            assertTrue("Expected automatic Cancel-Job cleanup after mid-transfer abort", cancelReceived.get())
        } finally {
            tempPayload.delete()
            server.close()
        }
    }

    // ---------- 4. Raw Socket (Port 9100) Multi-Copy Loopback Verification ----------

    @Test
    fun rawSocket9100_deliversExactMultiCopyBytesWithProgress() = runBlocking {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val received = ByteArrayOutputStream()
        val readerThread = thread(isDaemon = true) {
            server.accept().use { sock ->
                sock.getInputStream().copyTo(received)
            }
        }

        val payload = ByteArray(20_000) { (it * 31 and 0xFF).toByte() }
        val tempFile = File.createTempFile("raw9100_", ".pcl")
        tempFile.writeBytes(payload)

        try {
            val engine = NetworkProtocolEngine(WifiNetworkBinder(null))
            var lastSent = 0L
            var lastTotal = 0L
            engine.sendRawSocketJob(
                host = "127.0.0.1",
                port = server.localPort,
                payloadFile = tempFile,
                copies = 2,
                timeoutSec = 5
            ) { sent, total, _ ->
                lastSent = sent
                lastTotal = total
            }
            readerThread.join(3000)
            assertEquals(payload.size * 2L, lastTotal)
            assertEquals(lastTotal, lastSent)
            assertArrayEquals(payload + payload, received.toByteArray())
        } finally {
            tempFile.delete()
            server.close()
        }
    }

    // ---------- 5. RFC 1179 LPR / LPD Handshake Loopback Verification ----------

    @Test
    fun lprRfc1179_completesHandshakeAndDeliversExactPayload() = runBlocking {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val receivedData = AtomicReference<ByteArray>(ByteArray(0))
        val receivedQueue = AtomicReference<String>("")

        val lpdThread = thread(isDaemon = true) {
            server.accept().use { sock ->
                val inp = BufferedInputStream(sock.getInputStream())
                val out = sock.getOutputStream()

                fun readLineAscii(): String {
                    val baos = ByteArrayOutputStream()
                    while (true) {
                        val b = inp.read()
                        if (b == -1 || b == '\n'.code) break
                        baos.write(b)
                    }
                    return String(baos.toByteArray(), StandardCharsets.US_ASCII)
                }

                // 0x02 queue\n
                assertEquals(0x02, inp.read())
                receivedQueue.set(readLineAscii())
                out.write(0); out.flush()

                // 0x02 cfLen cfName\n + cf + 0x00
                assertEquals(0x02, inp.read())
                val cfLen = readLineAscii().substringBefore(' ').toInt()
                out.write(0); out.flush()
                readExactBytes(inp, cfLen)
                assertEquals(0, inp.read())
                out.write(0); out.flush()

                // 0x03 dfLen dfName\n + df + 0x00
                assertEquals(0x03, inp.read())
                val dfLen = readLineAscii().substringBefore(' ').toInt()
                out.write(0); out.flush()
                val df = readExactBytes(inp, dfLen)
                assertEquals(0, inp.read())
                receivedData.set(df)
                out.write(0); out.flush()
            }
        }

        val payload = ByteArray(18_500) { ((it + 7) and 0xFF).toByte() }
        val tempFile = File.createTempFile("lpr_test_", ".bin")
        tempFile.writeBytes(payload)

        try {
            val engine = NetworkProtocolEngine(WifiNetworkBinder(null))
            var completed = false
            engine.sendLprJob(
                host = "127.0.0.1",
                port = server.localPort,
                queueName = "RAW",
                payloadFile = tempFile,
                docName = "Report.pdf",
                copies = 1,
                timeoutSec = 5
            ) { sent, total, _ ->
                if (sent == total) completed = true
            }
            lpdThread.join(3000)
            assertTrue(completed)
            assertEquals("RAW", receivedQueue.get())
            assertArrayEquals(payload, receivedData.get())
        } finally {
            tempFile.delete()
            server.close()
        }
    }

    // ---------- 6. PWG Raster / Apple URF PackBits Lossless Round-Trip ----------

    @Test
    fun packBitsScanlineEncoder_losslesslyRoundTripsRgbAndGrayscaleRows() {
        fun decodePackBitsLine(encoded: ByteArray, pixelBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            var i = 0
            while (i < encoded.size) {
                val ctrl = encoded[i++].toInt() and 0xFF
                if (ctrl <= 127) {
                    val repeat = ctrl + 1
                    repeat(repeat) { out.write(encoded, i, pixelBytes) }
                    i += pixelBytes
                } else {
                    val literal = 257 - ctrl
                    out.write(encoded, i, literal * pixelBytes)
                    i += literal * pixelBytes
                }
            }
            return out.toByteArray()
        }

        // Case A: Full A4 300 DPI RGB row (2480 pixels) with white margins + gradient + solid blocks
        val a4Rgb = ByteArray(2480 * 3) { 0xFF.toByte() }
        for (x in 200 until 600) {
            a4Rgb[x * 3] = (x and 0xFF).toByte()
            a4Rgb[x * 3 + 1] = ((x * 3) and 0xFF).toByte()
            a4Rgb[x * 3 + 2] = ((x * 7) and 0xFF).toByte()
        }
        for (x in 900 until 1200) {
            a4Rgb[x * 3] = 0x15
            a4Rgb[x * 3 + 1] = 0x5E
            a4Rgb[x * 3 + 2] = 0xEF.toByte()
        }
        val encodedRgb = ByteArrayOutputStream().also {
            PrinterLanguageEncoders.writePackBitsLine(it, a4Rgb, 3)
        }.toByteArray()
        assertArrayEquals(a4Rgb, decodePackBitsLine(encodedRgb, 3))
        assertTrue("PackBits should compress white margins substantially", encodedRgb.size < a4Rgb.size / 2)

        // Case B: Grayscale edge cases (single pixel, 2 identical, 2 different, long 300-px run + alternating tail)
        val graySamples = listOf(
            byteArrayOf(0x42),
            byteArrayOf(0x11, 0x11),
            byteArrayOf(0x11, 0x22),
            ByteArray(300) { 0xFF.toByte() } + ByteArray(140) { (it * 5 and 0xFF).toByte() } + byteArrayOf(0x00, 0x00, 0x77)
        )
        graySamples.forEach { row ->
            val enc = ByteArrayOutputStream().also {
                PrinterLanguageEncoders.writePackBitsLine(it, row, 1)
            }.toByteArray()
            assertArrayEquals(row, decodePackBitsLine(enc, 1))
        }
    }
}
