package com.example.autoprint

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.example.data.local.AutoPrintOrderEntity
import com.example.data.model.AppSettings
import com.example.data.repository.EasyPrintRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Android-Hosted Local HTTP Server for AUTO PRINT.
 * - Uses actual local Wi-Fi / Hotspot LAN IPv4 address.
 * - Protects all endpoints with a per-session random 128-bit hex token embedded in the QR code.
 * - Strictly validates file sizes (<= 25 MB), file magic bytes, and confines saved files inside AutoPrintOrders/.
 * - Serves the mobile-friendly customer portal showing the exact owner-entered shop name and receives
 *   customer print orders directly into the local Room SQLite database.
 */
class AutoPrintLocalServer(
    private val context: Context,
    private val repository: EasyPrintRepository,
    private val settingsProvider: () -> AppSettings,
    private val scope: CoroutineScope,
    private val onOrderReceived: (AutoPrintOrderEntity) -> Unit
) {

    data class ServerState(
        val isRunning: Boolean = false,
        val ipAddress: String = "",
        val port: Int = 8088,
        val sessionToken: String = "",
        val errorMessage: String? = null
    ) {
        val qrUrl: String
            get() = if (isRunning && ipAddress.isNotBlank() && sessionToken.isNotBlank()) {
                "http://$ipAddress:$port/?t=$sessionToken"
            } else ""
    }

    companion object {
        private const val MAX_UPLOAD_BYTES = 25 * 1024 * 1024 // 25 MB cap
        private const val DEFAULT_PORT = 8088
    }

    private val _state = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    private var lastConfirmedShopName: String = ""

    fun start(regenerateToken: Boolean = false, shopNameOverride: String? = null) {
        val shopName = (shopNameOverride ?: settingsProvider().autoPrintShopName).trim()
            .replace(Regex("[\\r\\n\\u0000]"), "")
        if (shopName.isBlank()) {
            _state.value = ServerState(isRunning = false, errorMessage = "Enter a shop name before starting Auto Print server.")
            return
        }
        lastConfirmedShopName = shopName

        if (_state.value.isRunning && !regenerateToken && serverSocket?.isClosed == false) {
            val freshIp = resolveLocalLanIp()
            if (freshIp.isNotBlank() && freshIp != _state.value.ipAddress) {
                _state.value = _state.value.copy(ipAddress = freshIp)
            }
            return
        }

        stop()

        val token = generateSecureToken()
        val lanIp = resolveLocalLanIp()
        val socket = runCatching { ServerSocket(DEFAULT_PORT) }
            .recoverCatching { ServerSocket(0) }
            .getOrElse { err ->
                _state.value = ServerState(isRunning = false, errorMessage = "Could not start local server: ${err.message}")
                return
            }

        serverSocket = socket
        _state.value = ServerState(
            isRunning = true,
            ipAddress = lanIp,
            port = socket.localPort,
            sessionToken = token,
            errorMessage = if (lanIp == "127.0.0.1") {
                "Connect to Wi-Fi or turn on Mobile Hotspot so customer phones can reach this server."
            } else null
        )

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) { handleClient(client) }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(isRunning = false)
    }

    fun refreshNetworkIp() {
        val current = _state.value
        if (!current.isRunning) return
        val ip = resolveLocalLanIp()
        _state.value = current.copy(
            ipAddress = ip,
            errorMessage = if (ip == "127.0.0.1") {
                "Connect to Wi-Fi or enable Mobile Hotspot so customers can scan and connect."
            } else null
        )
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 20_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeResponse(output, 400, "text/plain", "Bad Request".toByteArray())
                return
            }
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val path = rawTarget.substringBefore("?")
            val queryParams = parseQueryParams(rawTarget.substringAfter("?", ""))

            val headers = LinkedHashMap<String, String>()
            while (headers.size < 64) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            // Enforce per-session QR token check on all routes
            val expectedToken = _state.value.sessionToken
            val providedToken = queryParams["t"] ?: ""
            if (!constantTimeEquals(expectedToken, providedToken)) {
                val body = "Invalid or expired QR session. Please scan the latest QR code at the shop counter."
                writeResponse(output, 403, "text/plain; charset=utf-8", body.toByteArray(StandardCharsets.UTF_8))
                return
            }

            val currentSettings = settingsProvider()
            val liveShopName = currentSettings.autoPrintShopName.trim()
                .ifBlank { lastConfirmedShopName }
                .replace(Regex("[\\r\\n\\u0000]"), "")
            if (liveShopName.isBlank()) {
                writeResponse(output, 503, "text/plain; charset=utf-8", "Shop is not configured yet.".toByteArray())
                return
            }
            lastConfirmedShopName = liveShopName

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    val html = CustomerPortalHtml.buildHtml(liveShopName, expectedToken, currentSettings)
                    writeResponse(output, 200, "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8))
                }

                method == "GET" && path == "/api/order-status" -> {
                    val code = queryParams["code"]?.trim().orEmpty()
                    val order = if (code.isNotBlank()) repository.getAutoPrintOrderByCode(code) else null
                    if (order == null) {
                        writeJson(output, 404, JSONObject().put("error", "Order not found"))
                    } else {
                        val label = when (order.status) {
                            "PENDING_PAYMENT" -> "Waiting for Counter Payment"
                            "QUEUED_USB" -> "Payment Confirmed — Queued for USB Printer"
                            "PRINTING" -> "Printing Now..."
                            "COMPLETED" -> "Printing Completed!"
                            "FAILED" -> "Printer Attention Needed"
                            "REJECTED" -> "Order Cancelled at Counter"
                            else -> order.status
                        }
                        writeJson(
                            output,
                            200,
                            JSONObject()
                                .put("orderCode", order.orderCode)
                                .put("status", order.status)
                                .put("statusLabel", label)
                                .put("statusDetail", order.statusDetail)
                                .put("paymentConfirmed", order.paymentConfirmed)
                        )
                    }
                }

                method == "POST" && path == "/api/inspect-pdf" -> {
                    val contentLengthLong = headers["content-length"]?.toLongOrNull() ?: 0L
                    val contentType = headers["content-type"].orEmpty()
                    if (contentLengthLong <= 0L || contentLengthLong > MAX_UPLOAD_BYTES.toLong()) {
                        writeJson(output, 413, JSONObject().put("error", "File too large (max 25 MB)"))
                        return
                    }
                    val boundary = extractBoundary(contentType)
                    if (boundary == null) {
                        writeJson(output, 400, JSONObject().put("error", "Invalid multipart payload"))
                        return
                    }
                    val bodyBytes = readExactBytes(input, contentLengthLong.toInt())
                    val form = parseMultipart(bodyBytes, boundary)
                    val pdfPart = form.files["file"]
                    if (pdfPart == null || !isValidPdfBytes(pdfPart.data)) {
                        writeJson(output, 400, JSONObject().put("error", "Invalid PDF document"))
                        return
                    }
                    val tmpFile = File(context.cacheDir, "inspect_${UUID.randomUUID()}.pdf")
                    try {
                        FileOutputStream(tmpFile).use { it.write(pdfPart.data) }
                        val pages = AutoPrintDocumentProcessor.inspectPdfPageCount(tmpFile)
                        val previewBmp = AutoPrintDocumentProcessor.renderPdfFirstPageBitmap(tmpFile, 360)
                        val previewB64 = previewBmp?.let { bmp ->
                            val baos = ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 75, baos)
                            bmp.recycle()
                            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                        } ?: ""
                        writeJson(
                            output,
                            200,
                            JSONObject()
                                .put("pageCount", pages)
                                .put("previewBase64", previewB64)
                        )
                    } finally {
                        runCatching { tmpFile.delete() }
                    }
                }

                method == "POST" && path == "/api/orders" -> {
                    val contentLengthLong = headers["content-length"]?.toLongOrNull() ?: 0L
                    val contentType = headers["content-type"].orEmpty()
                    if (contentLengthLong <= 0L || contentLengthLong > MAX_UPLOAD_BYTES.toLong()) {
                        writeJson(output, 413, JSONObject().put("error", "Upload exceeds 25 MB limit"))
                        return
                    }
                    val boundary = extractBoundary(contentType)
                    if (boundary == null) {
                        writeJson(output, 400, JSONObject().put("error", "Expected multipart/form-data"))
                        return
                    }
                    val bodyBytes = readExactBytes(input, contentLengthLong.toInt())
                    val form = parseMultipart(bodyBytes, boundary)
                    val mainFile = form.files["file"]
                    if (mainFile == null || mainFile.data.isEmpty()) {
                        writeJson(output, 400, JSONObject().put("error", "Please select a PDF or photo to print"))
                        return
                    }

                    val detectedMime = detectValidatedMime(mainFile.data, mainFile.fileName)
                    if (detectedMime == null) {
                        writeJson(output, 400, JSONObject().put("error", "Only PDF, JPG, PNG, and WEBP files are accepted"))
                        return
                    }

                    val savedMain = saveConfinedUpload(mainFile.data, detectedMime)
                    val savedBackPath = form.files["backFile"]?.takeIf { it.data.isNotEmpty() }?.let { bf ->
                        val backMime = detectValidatedMime(bf.data, bf.fileName)
                        if (backMime != null && backMime.startsWith("image/")) {
                            saveConfinedUpload(bf.data, backMime).absolutePath
                        } else ""
                    } ?: ""

                    val pageCount = if (detectedMime == "application/pdf") {
                        AutoPrintDocumentProcessor.inspectPdfPageCount(savedMain)
                    } else 1

                    val printType = form.fields["printType"]?.uppercase()?.takeIf {
                        it in listOf("A4", "PASSPORT_PHOTO", "ID_CARD")
                    } ?: "A4"
                    val colorMode = form.fields["colorMode"]?.uppercase()?.takeIf {
                        it in listOf("BW", "COLOR")
                    } ?: "BW"
                    val copies = (form.fields["copies"]?.toIntOrNull() ?: 1).coerceIn(1, 50)
                    val rotation = ((form.fields["rotation"]?.toIntOrNull() ?: 0) % 360 + 360) % 360
                    val scalePercent = (form.fields["scalePercent"]?.toIntOrNull() ?: 100).coerceIn(50, 100)
                    val cropLeft = (form.fields["cropLeft"]?.toFloatOrNull() ?: 0f).coerceIn(0f, 0.4f)
                    val cropRight = (form.fields["cropRight"]?.toFloatOrNull() ?: 1f).coerceIn(0.6f, 1f)
                    val cropTop = (form.fields["cropTop"]?.toFloatOrNull() ?: 0f).coerceIn(0f, 0.4f)
                    val cropBottom = (form.fields["cropBottom"]?.toFloatOrNull() ?: 1f).coerceIn(0.6f, 1f)
                    val customerName = (form.fields["customerName"] ?: "").trim().take(40)
                    val safeOrigName = mainFile.fileName
                        .substringAfterLast('/')
                        .substringAfterLast('\\')
                        .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
                        .take(80)
                        .ifBlank { "customer_upload" }

                    // Authoritative server-side price calculation
                    val totalPrice = AutoPrintDocumentProcessor.calculateTotalPrice(
                        printType = printType,
                        colorMode = colorMode,
                        pageCount = pageCount,
                        copies = copies,
                        settings = currentSettings
                    )
                    val orderCode = "EP-${(1000 + SecureRandom().nextInt(9000))}"

                    val entity = AutoPrintOrderEntity(
                        orderCode = orderCode,
                        shopName = liveShopName,
                        customerName = customerName.ifBlank { "Walk-in Customer" },
                        originalFileName = safeOrigName,
                        filePath = savedMain.absolutePath,
                        backFilePath = savedBackPath,
                        mimeType = detectedMime,
                        printType = printType,
                        colorMode = colorMode,
                        pageCount = pageCount,
                        copies = copies,
                        rotationDegrees = rotation,
                        cropLeft = cropLeft,
                        cropTop = cropTop,
                        cropRight = cropRight,
                        cropBottom = cropBottom,
                        scalePercent = scalePercent,
                        totalPrice = totalPrice,
                        paymentMethod = "PAY_AT_COUNTER_ONLY",
                        paymentConfirmed = false,
                        status = "PENDING_PAYMENT",
                        statusDetail = "Waiting for counter payment (Pay at Counter Only)"
                    )

                    val insertedId = repository.insertAutoPrintOrder(entity)
                    onOrderReceived(entity.copy(id = insertedId))

                    writeJson(
                        output,
                        200,
                        JSONObject()
                            .put("orderCode", orderCode)
                            .put("shopName", liveShopName)
                            .put("pageCount", pageCount)
                            .put("totalPrice", totalPrice)
                            .put("paymentMethod", "PAY_AT_COUNTER_ONLY")
                            .put("status", "PENDING_PAYMENT")
                    )
                }

                else -> {
                    writeResponse(output, 404, "text/plain", "Not Found".toByteArray())
                }
            }
        }
    }

    /**
     * Strictly confines uploaded files inside filesDir/EasyPrint/AutoPrintOrders/ with UUID names.
     */
    private fun saveConfinedUpload(data: ByteArray, mimeType: String): File {
        val ext = when (mimeType) {
            "application/pdf" -> "pdf"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val baseDir = repository.autoPrintOrdersDir.canonicalFile.apply { mkdirs() }
        val outFile = File(baseDir, "order_${UUID.randomUUID()}.$ext").canonicalFile
        require(outFile.path.startsWith(baseDir.path + File.separator)) {
            "Path confinement violation blocked"
        }
        FileOutputStream(outFile).use { it.write(data) }
        return outFile
    }

    fun detectValidatedMime(bytes: ByteArray, fileName: String): String? {
        if (bytes.size < 4) return null
        // PDF magic: %PDF
        if (bytes[0] == 0x25.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x44.toByte() && bytes[3] == 0x46.toByte()) {
            return "application/pdf"
        }
        // JPEG magic: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return "image/jpeg"
        }
        // PNG magic: 89 50 4E 47
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) {
            return "image/png"
        }
        // WEBP magic: RIFF....WEBP
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        return null
    }

    private fun isValidPdfBytes(bytes: ByteArray): Boolean =
        detectValidatedMime(bytes, "doc.pdf") == "application/pdf"

    private data class UploadedPart(val fileName: String, val data: ByteArray)
    private data class MultipartResult(
        val fields: Map<String, String>,
        val files: Map<String, UploadedPart>
    )

    private fun parseMultipart(body: ByteArray, boundary: String): MultipartResult {
        val fields = LinkedHashMap<String, String>()
        val files = LinkedHashMap<String, UploadedPart>()
        val delim = "--$boundary".toByteArray(StandardCharsets.ISO_8859_1)
        val positions = findAllOccurrences(body, delim)

        for (i in 0 until positions.size - 1) {
            var start = positions[i] + delim.size
            if (start + 2 <= body.size && body[start] == '\r'.code.toByte() && body[start + 1] == '\n'.code.toByte()) {
                start += 2
            }
            var end = positions[i + 1]
            if (end >= 2 && body[end - 2] == '\r'.code.toByte() && body[end - 1] == '\n'.code.toByte()) {
                end -= 2
            }
            if (start >= end) continue

            val headerEnd = indexOfSequence(body, byteArrayOf(13, 10, 13, 10), start, end)
            if (headerEnd < 0) continue

            val headerStr = String(body, start, headerEnd - start, StandardCharsets.UTF_8)
            val dataStart = headerEnd + 4
            if (dataStart > end) continue
            val partBytes = body.copyOfRange(dataStart, end)

            val nameMatch = Regex("""name="([^"]+)"""").find(headerStr)
            val fieldName = nameMatch?.groupValues?.getOrNull(1) ?: continue
            val fileNameMatch = Regex("""filename="([^"]*)"""").find(headerStr)

            if (fileNameMatch != null) {
                files[fieldName] = UploadedPart(fileNameMatch.groupValues[1], partBytes)
            } else {
                fields[fieldName] = String(partBytes, StandardCharsets.UTF_8)
            }
        }
        return MultipartResult(fields, files)
    }

    private fun extractBoundary(contentType: String): String? {
        val idx = contentType.indexOf("boundary=", ignoreCase = true)
        if (idx < 0) return null
        return contentType.substring(idx + 9).substringBefore(';').trim().trim('"').takeIf { it.isNotBlank() }
    }

    private fun findAllOccurrences(data: ByteArray, pattern: ByteArray): List<Int> {
        val result = mutableListOf<Int>()
        var pos = 0
        while (pos <= data.size - pattern.size) {
            val found = indexOfSequence(data, pattern, pos, data.size)
            if (found < 0) break
            result.add(found)
            pos = found + pattern.size
        }
        return result
    }

    private fun indexOfSequence(data: ByteArray, seq: ByteArray, from: Int, to: Int): Int {
        val limit = to - seq.size
        outer@ for (i in from..limit) {
            for (j in seq.indices) {
                if (data[i + j] != seq[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("ISO-8859-1")
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.ISO_8859_1)
            }
            baos.write(b)
            prev = b
            if (baos.size() > 16384) return null
        }
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray {
        if (length <= 0 || length > MAX_UPLOAD_BYTES) return ByteArray(0)
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buf, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == length) buf else buf.copyOf(offset)
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        query.split("&").forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
                map[k] = v
            }
        }
        return map
    }

    private fun writeJson(out: java.io.OutputStream, status: Int, json: JSONObject) {
        writeResponse(out, status, "application/json; charset=utf-8", json.toString().toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeResponse(out: java.io.OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            503 -> "Service Unavailable"
            else -> "Error"
        }
        val headers = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Content-Security-Policy: default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; form-action 'self'; frame-ancestors 'none'\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }

    private fun generateSecureToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        return MessageDigest.isEqual(a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8))
    }

    fun resolveLocalLanIp(): String {
        val candidates = mutableListOf<Pair<Int, String>>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase()
                val priority = when {
                    name.startsWith("wlan") -> 1
                    name.startsWith("ap") || name.startsWith("swlan") -> 2
                    name.startsWith("eth") -> 3
                    else -> 4
                }
                for (addr in ni.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (addr.isSiteLocalAddress) {
                            candidates.add(priority to ip)
                        }
                    }
                }
            }
        }
        return candidates.minByOrNull { it.first }?.second ?: "127.0.0.1"
    }
}
