package com.example.printing

import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrinterProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Network Protocol Engine supporting:
 * 1. IPP / IPP Everywhere / AirPrint / Mopria / IPPS (TLS) with:
 *    - Wi-Fi bound OkHttpClient (fixes Android Wi-Fi Direct cellular routing!)
 *    - Automatic IPP 2.0 -> IPP 1.1 negotiation
 *    - Print-Job AND Create-Job + Send-Document (required by HP Smart Tank / AirPrint models)
 *    - Automatic attribute-stripped retry on 0x040B (client-error-attributes-or-values-not-supported)
 * 2. LPR / LPD (RFC 1179, TCP Port 515) with ACK verification
 * 3. Raw AppSocket / HP JetDirect (TCP Port 9100) over Wi-Fi bound socket
 * 4. WSD (WS-Print SOAP CreatePrintJob + SendDocument over HTTP port 3911 / 5357 / 80)
 */
class NetworkProtocolEngine(
    private val wifiBinder: WifiNetworkBinder
) {
    private val requestIdCounter = AtomicInteger(200)
    private val activeCalls = Collections.synchronizedSet(mutableSetOf<Call>())

    fun cancelActiveCalls() {
        val snapshot = synchronized(activeCalls) { activeCalls.toList() }
        snapshot.forEach { call -> runCatching { call.cancel() } }
    }

    private inline fun <T> executeTracked(call: Call, block: (okhttp3.Response) -> T): T {
        activeCalls.add(call)
        try {
            return call.execute().use(block)
        } finally {
            activeCalls.remove(call)
        }
    }

    data class IppSubmitResult(
        val success: Boolean,
        val statusCode: Int,
        val statusText: String,
        val remoteJobId: Int?,
        val usedScheme: String,
        val usedMethod: String,
        val isFormatNotSupported: Boolean = false
    )

    fun nextRequestId(): Int = requestIdCounter.incrementAndGet()

    /**
     * Queries IPP/IPPS Get-Printer-Attributes over a Wi-Fi-bound client.
     * Supports both HTTP (IPP) and HTTPS (IPPS with local self-signed cert).
     */
    suspend fun queryIppAttributes(
        host: String,
        port: Int,
        resourcePath: String,
        useTls: Boolean,
        timeoutSec: Int = 6
    ): IppCodec.IppResponse? = withContext(Dispatchers.IO) {
        val cleanPath = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
        val scheme = if (useTls) "https" else "http"
        val ippScheme = if (useTls) "ipps" else "ipp"
        val httpUrl = "$scheme://$host:$port$cleanPath"
        val ippUri = "$ippScheme://$host:$port$cleanPath"
        val client = wifiBinder.buildPrinterHttpClient(host, connectTimeoutSec = timeoutSec, readTimeoutSec = timeoutSec + 4)

        for ((major, minor) in listOf(2 to 0, 1 to 1)) {
            val payload = IppCodec.buildGetPrinterAttributes(ippUri, nextRequestId(), major, minor)
            val request = Request.Builder()
                .url(httpUrl)
                .post(payload.toRequestBody("application/ipp".toMediaType()))
                .header("Accept", "application/ipp")
                .build()

            val parsed = runCatching {
                client.newCall(request).execute().use { res ->
                    val body = res.body?.bytes()
                    if (res.isSuccessful && body != null && body.size >= 8) {
                        IppCodec.parseResponse(body)
                    } else null
                }
            }.getOrNull()

            if (parsed != null && (parsed.isSuccess || parsed.attributes.isNotEmpty())) {
                return@withContext parsed
            }
        }
        null
    }

    /**
     * Submits a document via IPP / IPPS using Print-Job OR Create-Job + Send-Document,
     * with automatic fallback for HP Smart Tank / AirPrint / Mopria / older IPP 1.1 printers.
     */
    suspend fun submitIppDocument(
        printer: DiscoveredPrinter,
        payloadFile: File,
        docName: String,
        docMime: String,
        options: PrintJobOptions,
        timeoutSec: Int,
        preferCreateJob: Boolean = false,
        isCancelled: () -> Boolean = { false },
        onTransferProgress: (bytesSent: Long, totalBytes: Long) -> Unit
    ): IppSubmitResult = withContext(Dispatchers.IO) {
        val cleanPath = if (printer.resourcePath.startsWith("/")) printer.resourcePath else "/${printer.resourcePath}"
        val useTls = printer.protocol == PrinterProtocol.IPPS || printer.port == 443
        val scheme = if (useTls) "https" else "http"
        val ippScheme = if (useTls) "ipps" else "ipp"
        val httpUrl = "$scheme://${printer.ipAddress}:${printer.port}$cleanPath"
        val ippUri = "$ippScheme://${printer.ipAddress}:${printer.port}$cleanPath"
        val client = wifiBinder.buildPrinterHttpClient(
            targetHost = printer.ipAddress,
            connectTimeoutSec = timeoutSec.coerceIn(6, 25),
            readTimeoutSec = 35,
            writeTimeoutSec = 90
        )

        val majorMinor = if (printer.protocol == PrinterProtocol.IPP_1_1) 1 to 1 else 2 to 0
        val cancelCheck = { !isActive || isCancelled() }

        // Attempt 1: Create-Job + Send-Document (preferred for HP Smart Tank / AirPrint / IPP Everywhere)
        if (preferCreateJob) {
            if (cancelCheck()) throw CancellationException("Cancelled by user")
            val twoStep = attemptCreateJobSendDocument(
                client, httpUrl, ippUri, printer, payloadFile, docName, docMime, options, majorMinor, true, cancelCheck, onTransferProgress
            )
            if (twoStep.success || twoStep.isFormatNotSupported) return@withContext twoStep
            // Retry stripped attributes if printer rejected extended job-template attributes (0x040B / 0x0400)
            if (twoStep.statusCode == 0x040B || twoStep.statusCode == 0x0400) {
                if (cancelCheck()) throw CancellationException("Cancelled by user")
                val minimalTwoStep = attemptCreateJobSendDocument(
                    client, httpUrl, ippUri, printer, payloadFile, docName, docMime, options, majorMinor, false, cancelCheck, onTransferProgress
                )
                if (minimalTwoStep.success || minimalTwoStep.isFormatNotSupported) return@withContext minimalTwoStep
            }
        }

        // Attempt 2: Single-request Print-Job (widely supported across IPP 1.1 & 2.0)
        if (cancelCheck()) throw CancellationException("Cancelled by user")
        val printJob = attemptPrintJob(
            client, httpUrl, ippUri, printer, payloadFile, docName, docMime, options, majorMinor, true, cancelCheck, onTransferProgress
        )
        if (printJob.success || printJob.isFormatNotSupported) return@withContext printJob

        // Attempt 3: Retry Print-Job with minimal attributes and IPP 1.1 if extended attributes/version rejected
        if (printJob.statusCode == 0x040B || printJob.statusCode == 0x0400 || printJob.statusCode == 0x0503 || printJob.statusCode == 0x0505) {
            if (cancelCheck()) throw CancellationException("Cancelled by user")
            val minimalPrint = attemptPrintJob(
                client, httpUrl, ippUri, printer, payloadFile, docName, docMime, options, 1 to 1, false, cancelCheck, onTransferProgress
            )
            if (minimalPrint.success || minimalPrint.isFormatNotSupported) return@withContext minimalPrint
        }

        // Attempt 4: If Print-Job wasn't accepted and Create-Job wasn't tried yet, try Create-Job + Send-Document
        if (!preferCreateJob) {
            if (cancelCheck()) throw CancellationException("Cancelled by user")
            val fallbackTwoStep = attemptCreateJobSendDocument(
                client, httpUrl, ippUri, printer, payloadFile, docName, docMime, options, majorMinor, false, cancelCheck, onTransferProgress
            )
            if (fallbackTwoStep.success || fallbackTwoStep.isFormatNotSupported) return@withContext fallbackTwoStep
        }

        printJob
    }

    private fun attemptPrintJob(
        client: OkHttpClient,
        httpUrl: String,
        ippUri: String,
        printer: DiscoveredPrinter,
        payloadFile: File,
        docName: String,
        docMime: String,
        options: PrintJobOptions,
        version: Pair<Int, Int>,
        extendedAttrs: Boolean,
        isCancelled: () -> Boolean,
        onTransferProgress: (Long, Long) -> Unit
    ): IppSubmitResult {
        val ippHeader = IppCodec.buildPrintJobHeader(
            printerUri = ippUri,
            jobName = docName,
            documentFormat = docMime,
            options = options,
            requestId = nextRequestId(),
            majorVersion = version.first,
            minorVersion = version.second,
            includeExtendedJobAttributes = extendedAttrs,
            supportsDuplex = printer.supportsDuplex,
            supportsColor = printer.supportsColor
        )
        val totalBytes = ippHeader.size + payloadFile.length().coerceAtLeast(1L)
        val body = createStreamingIppBody(ippHeader, payloadFile, totalBytes, isCancelled, onTransferProgress)
        val req = Request.Builder()
            .url(httpUrl)
            .post(body)
            .header("Accept", "application/ipp")
            .build()

        val resp = executeTracked(client.newCall(req)) { res ->
            val raw = res.body?.bytes() ?: error("Empty IPP response (HTTP ${res.code})")
            if (!res.isSuccessful && raw.size < 8) {
                error("Printer returned HTTP ${res.code} while submitting Print-Job")
            }
            IppCodec.parseResponse(raw)
        }
        return IppSubmitResult(
            success = resp.isSuccess,
            statusCode = resp.statusCode,
            statusText = resp.statusDescription(),
            remoteJobId = resp.getInt("job-id"),
            usedScheme = if (httpUrl.startsWith("https")) "IPPS" else "IPP",
            usedMethod = "Print-Job (${version.first}.${version.second})",
            isFormatNotSupported = resp.statusCode == 0x040A
        )
    }

    private fun attemptCreateJobSendDocument(
        client: OkHttpClient,
        httpUrl: String,
        ippUri: String,
        printer: DiscoveredPrinter,
        payloadFile: File,
        docName: String,
        docMime: String,
        options: PrintJobOptions,
        version: Pair<Int, Int>,
        extendedAttrs: Boolean,
        isCancelled: () -> Boolean,
        onTransferProgress: (Long, Long) -> Unit
    ): IppSubmitResult {
        val createBytes = IppCodec.buildCreateJob(
            printerUri = ippUri,
            jobName = docName,
            options = options,
            requestId = nextRequestId(),
            majorVersion = version.first,
            minorVersion = version.second,
            includeExtendedJobAttributes = extendedAttrs,
            supportsDuplex = printer.supportsDuplex,
            supportsColor = printer.supportsColor
        )
        val createReq = Request.Builder()
            .url(httpUrl)
            .post(createBytes.toRequestBody("application/ipp".toMediaType()))
            .header("Accept", "application/ipp")
            .build()

        val createResp = executeTracked(client.newCall(createReq)) { res ->
            val raw = res.body?.bytes() ?: error("Empty Create-Job response (HTTP ${res.code})")
            if (!res.isSuccessful && raw.size < 8) {
                return IppSubmitResult(false, res.code, "HTTP ${res.code}", null, if (httpUrl.startsWith("https")) "IPPS" else "IPP", "Create-Job")
            }
            IppCodec.parseResponse(raw)
        }

        val jobId = createResp.getInt("job-id")
        if (!createResp.isSuccess || jobId == null) {
            return IppSubmitResult(
                success = false,
                statusCode = createResp.statusCode,
                statusText = createResp.statusDescription(),
                remoteJobId = jobId,
                usedScheme = if (httpUrl.startsWith("https")) "IPPS" else "IPP",
                usedMethod = "Create-Job"
            )
        }

        val sendHeader = IppCodec.buildSendDocumentHeader(
            printerUri = ippUri,
            jobId = jobId,
            documentFormat = docMime,
            lastDocument = true,
            requestId = nextRequestId(),
            majorVersion = version.first,
            minorVersion = version.second
        )
        val totalBytes = sendHeader.size + payloadFile.length().coerceAtLeast(1L)
        val body = createStreamingIppBody(sendHeader, payloadFile, totalBytes, isCancelled, onTransferProgress)
        val sendReq = Request.Builder()
            .url(httpUrl)
            .post(body)
            .header("Accept", "application/ipp")
            .build()

        val sendResp = try {
            executeTracked(client.newCall(sendReq)) { res ->
                val raw = res.body?.bytes() ?: error("Empty Send-Document response (HTTP ${res.code})")
                if (!res.isSuccessful && raw.size < 8) {
                    error("Printer returned HTTP ${res.code} on Send-Document")
                }
                IppCodec.parseResponse(raw)
            }
        } catch (e: Exception) {
            // Clean up orphaned pending-held job on printer so next attempt does not hit 0x0507 busy!
            cancelRemoteJobBestEffort(client, httpUrl, ippUri, jobId, version)
            throw e
        }

        if (!sendResp.isSuccess) {
            cancelRemoteJobBestEffort(client, httpUrl, ippUri, jobId, version)
        }

        return IppSubmitResult(
            success = sendResp.isSuccess,
            statusCode = sendResp.statusCode,
            statusText = sendResp.statusDescription(),
            remoteJobId = sendResp.getInt("job-id") ?: jobId,
            usedScheme = if (httpUrl.startsWith("https")) "IPPS" else "IPP",
            usedMethod = "Create-Job + Send-Document",
            isFormatNotSupported = sendResp.statusCode == 0x040A
        )
    }

    private fun cancelRemoteJobBestEffort(
        client: OkHttpClient,
        httpUrl: String,
        ippUri: String,
        jobId: Int,
        version: Pair<Int, Int>
    ) {
        runCatching {
            val cancelBytes = IppCodec.buildCancelJob(
                printerUri = ippUri,
                jobId = jobId,
                requestId = nextRequestId(),
                majorVersion = version.first,
                minorVersion = version.second
            )
            client.newCall(
                Request.Builder()
                    .url(httpUrl)
                    .post(cancelBytes.toRequestBody("application/ipp".toMediaType()))
                    .header("Accept", "application/ipp")
                    .build()
            ).execute().close()
        }
    }

    private fun createStreamingIppBody(
        ippHeader: ByteArray,
        payloadFile: File,
        totalBytes: Long,
        isCancelled: () -> Boolean,
        onTransferProgress: (Long, Long) -> Unit
    ): RequestBody = object : RequestBody() {
        override fun contentType(): MediaType = "application/ipp".toMediaType()
        override fun contentLength(): Long = totalBytes
        override fun writeTo(sink: BufferedSink) {
            if (isCancelled()) throw IOException("CANCELLED_BY_USER")
            sink.write(ippHeader)
            var sent = ippHeader.size.toLong()
            onTransferProgress(sent, totalBytes)
            val buf = ByteArray(16384)
            FileInputStream(payloadFile).use { fis ->
                while (true) {
                    if (isCancelled()) throw IOException("CANCELLED_BY_USER")
                    val read = fis.read(buf)
                    if (read <= 0) break
                    sink.write(buf, 0, read)
                    sink.flush()
                    sent += read
                    onTransferProgress(sent, totalBytes)
                }
            }
        }
    }

    /**
     * Direct Raw TCP Socket (AppSocket / HP JetDirect Port 9100) over Wi-Fi-bound socket.
     */
    suspend fun sendRawSocketJob(
        host: String,
        port: Int,
        payloadFile: File,
        copies: Int,
        timeoutSec: Int,
        onTransferProgress: (bytesSent: Long, totalBytes: Long, copyIndex: Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        val totalBytes = payloadFile.length().coerceAtLeast(1L) * copies.coerceAtLeast(1)
        var sentBytes = 0L

        wifiBinder.createConnectedSocket(host, port, timeoutSec * 1000).use { socket ->
            socket.soTimeout = 30_000
            val out = socket.getOutputStream()
            val buf = ByteArray(16384)
            repeat(copies.coerceAtLeast(1)) { copyIdx ->
                FileInputStream(payloadFile).use { fis ->
                    while (true) {
                        if (!isActive) throw CancellationException("Cancelled by user")
                        val read = fis.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        sentBytes += read
                        onTransferProgress(sentBytes, totalBytes, copyIdx)
                    }
                }
            }
            out.flush()
        }
    }

    /**
     * RFC 1179 LPR / LPD Printing Protocol (TCP Port 515) over Wi-Fi-bound socket.
     * Supports Brother, Ricoh, Kyocera, Xerox, Lexmark, HP Enterprise, Canon, and Ethernet print servers.
     */
    suspend fun sendLprJob(
        host: String,
        port: Int = 515,
        queueName: String = "RAW",
        payloadFile: File,
        docName: String,
        copies: Int = 1,
        timeoutSec: Int = 15,
        onTransferProgress: (bytesSent: Long, totalBytes: Long, copyIndex: Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        val cleanQueue = queueName.trim('/').ifBlank { "RAW" }
        val jobNum = String.format("%03d", (System.currentTimeMillis() % 999).toInt())
        val hostTag = "EasyPrint"
        val dfName = "dfA$jobNum$hostTag"
        val cfName = "cfA$jobNum$hostTag"
        val safeDoc = docName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48)
        val controlContent = buildString {
            append("H$hostTag\n")
            append("PEasyPrint\n")
            append("J$safeDoc\n")
            append("l$dfName\n")
            append("U$dfName\n")
            append("N$safeDoc\n")
        }.toByteArray(StandardCharsets.US_ASCII)

        val singleLen = payloadFile.length().coerceAtLeast(1L)
        val totalBytes = singleLen * copies.coerceAtLeast(1)
        var cumulativeSent = 0L

        repeat(copies.coerceAtLeast(1)) { copyIdx ->
            wifiBinder.createConnectedSocket(host, port, timeoutSec * 1000).use { socket ->
                socket.soTimeout = 30_000
                val out = socket.getOutputStream()
                val inp = socket.getInputStream()

                fun expectAck(step: String) {
                    val ack = inp.read()
                    if (ack != 0) {
                        error("LPR printer rejected '$step' (LPD ACK=$ack). Queue '$cleanQueue' may not be enabled.")
                    }
                }

                // 0x02 Receive printer job
                out.write(byteArrayOf(0x02))
                out.write("$cleanQueue\n".toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                expectAck("Receive Job")

                // 0x02 Receive control file
                out.write(byteArrayOf(0x02))
                out.write("${controlContent.size} $cfName\n".toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                expectAck("Control File Header")
                out.write(controlContent)
                out.write(0)
                out.flush()
                expectAck("Control File Body")

                // 0x03 Receive data file
                out.write(byteArrayOf(0x03))
                out.write("$singleLen $dfName\n".toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                expectAck("Data File Header")

                val buf = ByteArray(16384)
                FileInputStream(payloadFile).use { fis ->
                    while (true) {
                        if (!isActive) throw CancellationException("Cancelled by user")
                        val read = fis.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        cumulativeSent += read
                        onTransferProgress(cumulativeSent, totalBytes, copyIdx)
                    }
                }
                out.write(0)
                out.flush()
                expectAck("Data File Body")
            }
        }
    }

    /**
     * WS-Print (WSD) SOAP CreatePrintJob + SendDocument over Wi-Fi-bound HTTP (Port 3911 / 5357 / 80).
     */
    suspend fun sendWsdJob(
        host: String,
        port: Int,
        resourcePath: String,
        payloadFile: File,
        docName: String,
        docMime: String,
        copies: Int,
        timeoutSec: Int,
        onTransferProgress: (bytesSent: Long, totalBytes: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val cleanPath = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
        val endpointUrl = "http://$host:$port$cleanPath"
        val client = wifiBinder.buildPrinterHttpClient(host, connectTimeoutSec = timeoutSec, readTimeoutSec = 30, writeTimeoutSec = 60)

        val createMsgId = "urn:uuid:${UUID.randomUUID()}"
        val safeDoc = docName.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val createSoap = """
            <?xml version="1.0" encoding="utf-8"?>
            <soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope"
                xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                xmlns:wprt="http://schemas.microsoft.com/windows/2006/08/wdp/print">
              <soap:Header>
                <wsa:To>$endpointUrl</wsa:To>
                <wsa:Action>http://schemas.microsoft.com/windows/2006/08/wdp/print/CreatePrintJobRequest</wsa:Action>
                <wsa:MessageID>$createMsgId</wsa:MessageID>
              </soap:Header>
              <soap:Body>
                <wprt:CreatePrintJobRequest>
                  <wprt:PrintTicket>
                    <wprt:JobDescription>
                      <wprt:JobName>$safeDoc</wprt:JobName>
                      <wprt:JobOriginatingUserName>EasyPrint</wprt:JobOriginatingUserName>
                    </wprt:JobDescription>
                    <wprt:JobProcessing>
                      <wprt:Copies>${copies.coerceIn(1, 99)}</wprt:Copies>
                    </wprt:JobProcessing>
                  </wprt:PrintTicket>
                </wprt:CreatePrintJobRequest>
              </soap:Body>
            </soap:Envelope>
        """.trimIndent()

        val createRespXml = executeTracked(
            client.newCall(
                Request.Builder()
                    .url(endpointUrl)
                    .post(createSoap.toRequestBody("application/soap+xml; charset=utf-8".toMediaType()))
                    .build()
            )
        ) { res ->
            val xml = res.body?.string().orEmpty()
            if (!res.isSuccessful) error("WSD CreatePrintJob failed (HTTP ${res.code})")
            xml
        }

        val jobId = Regex("<[^>]*JobId[^>]*>(\\d+)</[^>]*JobId>").find(createRespXml)?.groupValues?.getOrNull(1)
            ?: error("WSD printer did not return a JobId")

        val boundary = "EasyPrintWsdBoundary${UUID.randomUUID().toString().take(8)}"
        val docCid = "doc@easyprint.local"
        val sendMsgId = "urn:uuid:${UUID.randomUUID()}"
        val sendSoap = """
            <?xml version="1.0" encoding="utf-8"?>
            <soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope"
                xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                xmlns:wprt="http://schemas.microsoft.com/windows/2006/08/wdp/print"
                xmlns:xop="http://www.w3.org/2004/08/xop/include">
              <soap:Header>
                <wsa:To>$endpointUrl</wsa:To>
                <wsa:Action>http://schemas.microsoft.com/windows/2006/08/wdp/print/SendDocumentRequest</wsa:Action>
                <wsa:MessageID>$sendMsgId</wsa:MessageID>
              </soap:Header>
              <soap:Body>
                <wprt:SendDocumentRequest>
                  <wprt:JobId>$jobId</wprt:JobId>
                  <wprt:DocumentDescription>
                    <wprt:DocumentId>1</wprt:DocumentId>
                    <wprt:Format>$docMime</wprt:Format>
                    <wprt:DocumentName>$safeDoc</wprt:DocumentName>
                  </wprt:DocumentDescription>
                  <wprt:LastDocument>true</wprt:LastDocument>
                  <wprt:DocumentData><xop:Include href="cid:$docCid"/></wprt:DocumentData>
                </wprt:SendDocumentRequest>
              </soap:Body>
            </soap:Envelope>
        """.trimIndent()

        val prefixBytes = buildString {
            append("--$boundary\r\n")
            append("Content-Type: application/xop+xml; charset=utf-8; type=\"application/soap+xml\"\r\n")
            append("Content-Transfer-Encoding: 8bit\r\n")
            append("Content-ID: <soap@easyprint.local>\r\n\r\n")
            append(sendSoap)
            append("\r\n--$boundary\r\n")
            append("Content-Type: $docMime\r\n")
            append("Content-Transfer-Encoding: binary\r\n")
            append("Content-ID: <$docCid>\r\n\r\n")
        }.toByteArray(StandardCharsets.UTF_8)
        val suffixBytes = "\r\n--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8)
        val totalBytes = prefixBytes.size + payloadFile.length() + suffixBytes.size

        val mtomBody = object : RequestBody() {
            override fun contentType(): MediaType =
                "multipart/related; type=\"application/xop+xml\"; start=\"<soap@easyprint.local>\"; start-info=\"application/soap+xml\"; boundary=\"$boundary\"".toMediaType()
            override fun contentLength(): Long = totalBytes
            override fun writeTo(sink: BufferedSink) {
                if (!isActive) throw IOException("CANCELLED_BY_USER")
                sink.write(prefixBytes)
                var sent = prefixBytes.size.toLong()
                val buf = ByteArray(16384)
                FileInputStream(payloadFile).use { fis ->
                    while (true) {
                        if (!isActive) throw IOException("CANCELLED_BY_USER")
                        val read = fis.read(buf)
                        if (read <= 0) break
                        sink.write(buf, 0, read)
                        sink.flush()
                        sent += read
                        onTransferProgress(sent, totalBytes)
                    }
                }
                sink.write(suffixBytes)
                sink.flush()
                onTransferProgress(totalBytes, totalBytes)
            }
        }

        executeTracked(
            client.newCall(
                Request.Builder()
                    .url(endpointUrl)
                    .post(mtomBody)
                    .build()
            )
        ) { res ->
            if (!res.isSuccessful) {
                error("WSD SendDocument rejected (HTTP ${res.code})")
            }
        }
    }
}
