package com.example.printing

import com.example.data.model.PrintJobOptions
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin RFC 8010 / RFC 8011 Binary IPP (1.1 / 2.0) Encoder & Decoder.
 * Enables direct communication with IPP & IPP Everywhere printers (including HP All-in-One & Smart Tank)
 * with zero third-party printing apps or external print services.
 */
object IppCodec {

    // Operation IDs (RFC 8011)
    const val OP_PRINT_JOB = 0x0002
    const val OP_VALIDATE_JOB = 0x0004
    const val OP_CREATE_JOB = 0x0005
    const val OP_SEND_DOCUMENT = 0x0006
    const val OP_CANCEL_JOB = 0x0008
    const val OP_GET_JOB_ATTRIBUTES = 0x0009
    const val OP_GET_PRINTER_ATTRIBUTES = 0x000B

    // Delimiter Tags
    const val TAG_OPERATION_ATTRIBUTES = 0x01
    const val TAG_JOB_ATTRIBUTES = 0x02
    const val TAG_END_OF_ATTRIBUTES = 0x03
    const val TAG_PRINTER_ATTRIBUTES = 0x04
    const val TAG_UNSUPPORTED_ATTRIBUTES = 0x05

    // Value Tags
    const val TAG_INTEGER = 0x21
    const val TAG_BOOLEAN = 0x22
    const val TAG_ENUM = 0x23
    const val TAG_TEXT_WITHOUT_LANGUAGE = 0x41
    const val TAG_NAME_WITHOUT_LANGUAGE = 0x42
    const val TAG_KEYWORD = 0x44
    const val TAG_URI = 0x45
    const val TAG_CHARSET = 0x47
    const val TAG_NATURAL_LANGUAGE = 0x48
    const val TAG_MIME_MEDIA_TYPE = 0x49
    const val TAG_RANGE_OF_INTEGER = 0x33

    // Job State Enums (RFC 8011 section 5.3.7)
    const val JOB_STATE_PENDING = 3
    const val JOB_STATE_PENDING_HELD = 4
    const val JOB_STATE_PROCESSING = 5
    const val JOB_STATE_PROCESSING_STOPPED = 6
    const val JOB_STATE_CANCELED = 7
    const val JOB_STATE_ABORTED = 8
    const val JOB_STATE_COMPLETED = 9

    // Printer State Enums (RFC 8011 section 5.4.11)
    const val PRINTER_STATE_IDLE = 3
    const val PRINTER_STATE_PROCESSING = 4
    const val PRINTER_STATE_STOPPED = 5

    data class IppResponse(
        val versionMajor: Int,
        val versionMinor: Int,
        val statusCode: Int,
        val requestId: Int,
        val attributes: Map<String, List<Any>>
    ) {
        val isSuccess: Boolean get() = statusCode in 0x0000..0x00FF

        fun getString(name: String): String? =
            attributes[name]?.firstOrNull()?.toString()

        fun getStrings(name: String): List<String> =
            attributes[name]?.map { it.toString() } ?: emptyList()

        fun getInt(name: String): Int? =
            (attributes[name]?.firstOrNull() as? Number)?.toInt()

        fun getBoolean(name: String): Boolean? =
            attributes[name]?.firstOrNull() as? Boolean

        fun statusDescription(): String = when (statusCode) {
            0x0000 -> "successful-ok"
            0x0001 -> "successful-ok-ignored-or-substituted-attributes"
            0x0400 -> "client-error-bad-request"
            0x0401 -> "client-error-forbidden"
            0x0402 -> "client-error-not-authenticated"
            0x0403 -> "client-error-not-authorized"
            0x0404 -> "client-error-not-possible"
            0x0406 -> "client-error-not-found"
            0x040A -> "client-error-document-format-not-supported"
            0x0500 -> "server-error-internal-error"
            0x0503 -> "server-error-service-unavailable"
            0x0507 -> "server-error-busy"
            else -> "ipp-status-0x${statusCode.toString(16).uppercase()}"
        }
    }

    fun buildGetPrinterAttributes(
        printerUri: String,
        requestId: Int = 1,
        majorVersion: Int = 2,
        minorVersion: Int = 0
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, majorVersion, minorVersion, OP_GET_PRINTER_ATTRIBUTES, requestId)
        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "EasyPrint")

        val requested = listOf(
            "printer-name",
            "printer-make-and-model",
            "printer-state",
            "printer-state-reasons",
            "printer-state-message",
            "document-format-supported",
            "document-format-default",
            "color-supported",
            "sides-supported",
            "media-supported",
            "media-default",
            "copies-supported",
            "printer-is-accepting-jobs",
            "ipp-versions-supported",
            "operations-supported",
            "urf-supported",
            "pwg-raster-document-resolution-supported",
            "pclm-source-resolution-supported",
            "printer-resolution-supported"
        )
        requested.forEachIndexed { idx, attr ->
            writeStringAttr(out, TAG_KEYWORD, if (idx == 0) "requested-attributes" else "", attr)
        }
        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    fun buildPrintJobHeader(
        printerUri: String,
        jobName: String,
        documentFormat: String,
        options: PrintJobOptions,
        requestId: Int = 2,
        majorVersion: Int = 2,
        minorVersion: Int = 0,
        includeExtendedJobAttributes: Boolean = true,
        supportsDuplex: Boolean = true,
        supportsColor: Boolean = true
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, majorVersion, minorVersion, OP_PRINT_JOB, requestId)

        // Operation attributes group
        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "EasyPrint")
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "job-name", jobName.take(120))
        writeStringAttr(out, TAG_MIME_MEDIA_TYPE, "document-format", documentFormat)

        // Job template attributes group (filtered cleanly to prevent 0x040B unsupported-attribute rejections on HP Smart Tank / older IPP 1.1)
        if (includeExtendedJobAttributes) {
            out.writeByte(TAG_JOB_ATTRIBUTES)
            if (options.copies > 1) {
                writeIntAttr(out, TAG_INTEGER, "copies", options.copies.coerceIn(1, 99))
            }
            writeStringAttr(out, TAG_KEYWORD, "media", options.paperSize.ippMediaKeyword)
            if (supportsColor) {
                writeStringAttr(out, TAG_KEYWORD, "print-color-mode", options.colorMode.ippKeyword)
            }
            writeIntAttr(out, TAG_ENUM, "print-quality", options.quality.ippValue)
            if (supportsDuplex || options.duplexMode.ippKeyword == "one-sided") {
                writeStringAttr(out, TAG_KEYWORD, "sides", options.duplexMode.ippKeyword)
            }
            writeIntAttr(out, TAG_ENUM, "orientation-requested", options.orientation.ippEnum)
        } else if (options.copies > 1) {
            out.writeByte(TAG_JOB_ATTRIBUTES)
            writeIntAttr(out, TAG_INTEGER, "copies", options.copies.coerceIn(1, 99))
        }

        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    fun buildCreateJob(
        printerUri: String,
        jobName: String,
        options: PrintJobOptions,
        requestId: Int = 3,
        majorVersion: Int = 2,
        minorVersion: Int = 0,
        includeExtendedJobAttributes: Boolean = true,
        supportsDuplex: Boolean = false,
        supportsColor: Boolean = true
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, majorVersion, minorVersion, OP_CREATE_JOB, requestId)

        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "EasyPrint")
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "job-name", jobName.take(120))

        if (includeExtendedJobAttributes) {
            out.writeByte(TAG_JOB_ATTRIBUTES)
            if (options.copies > 1) {
                writeIntAttr(out, TAG_INTEGER, "copies", options.copies.coerceIn(1, 99))
            }
            writeStringAttr(out, TAG_KEYWORD, "media", options.paperSize.ippMediaKeyword)
            if (supportsColor) {
                writeStringAttr(out, TAG_KEYWORD, "print-color-mode", options.colorMode.ippKeyword)
            }
            writeIntAttr(out, TAG_ENUM, "print-quality", options.quality.ippValue)
            if (supportsDuplex || options.duplexMode.ippKeyword == "one-sided") {
                writeStringAttr(out, TAG_KEYWORD, "sides", options.duplexMode.ippKeyword)
            }
            writeIntAttr(out, TAG_ENUM, "orientation-requested", options.orientation.ippEnum)
        } else if (options.copies > 1) {
            out.writeByte(TAG_JOB_ATTRIBUTES)
            writeIntAttr(out, TAG_INTEGER, "copies", options.copies.coerceIn(1, 99))
        }

        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    fun buildSendDocumentHeader(
        printerUri: String,
        jobId: Int,
        documentFormat: String,
        lastDocument: Boolean = true,
        requestId: Int = 4,
        majorVersion: Int = 2,
        minorVersion: Int = 0
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, majorVersion, minorVersion, OP_SEND_DOCUMENT, requestId)

        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeIntAttr(out, TAG_INTEGER, "job-id", jobId)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "EasyPrint")
        writeStringAttr(out, TAG_MIME_MEDIA_TYPE, "document-format", documentFormat)
        writeBooleanAttr(out, "last-document", lastDocument)

        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    fun buildGetJobAttributes(
        printerUri: String,
        jobId: Int,
        requestId: Int = 5,
        majorVersion: Int = 2,
        minorVersion: Int = 0
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, majorVersion, minorVersion, OP_GET_JOB_ATTRIBUTES, requestId)

        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeIntAttr(out, TAG_INTEGER, "job-id", jobId)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "EasyPrint")

        val requested = listOf(
            "job-id",
            "job-state",
            "job-state-reasons",
            "job-impressions-completed",
            "job-media-sheets-completed",
            "job-impressions"
        )
        requested.forEachIndexed { idx, attr ->
            writeStringAttr(out, TAG_KEYWORD, if (idx == 0) "requested-attributes" else "", attr)
        }

        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    fun buildCancelJob(
        printerUri: String,
        jobId: Int,
        requestId: Int = 6,
        majorVersion: Int = 2,
        minorVersion: Int = 0
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        writeHeader(out, majorVersion, minorVersion, OP_CANCEL_JOB, requestId)

        out.writeByte(TAG_OPERATION_ATTRIBUTES)
        writeStringAttr(out, TAG_CHARSET, "attributes-charset", "utf-8")
        writeStringAttr(out, TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        writeStringAttr(out, TAG_URI, "printer-uri", printerUri)
        writeIntAttr(out, TAG_INTEGER, "job-id", jobId)
        writeStringAttr(out, TAG_NAME_WITHOUT_LANGUAGE, "requesting-user-name", "EasyPrint")

        out.writeByte(TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    fun parseResponse(bytes: ByteArray): IppResponse {
        require(bytes.size >= 8) { "Invalid IPP response: too short (${bytes.size} bytes)" }
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val versionMajor = input.readUnsignedByte()
        val versionMinor = input.readUnsignedByte()
        val statusCode = input.readUnsignedShort()
        val requestId = input.readInt()

        val attributes = LinkedHashMap<String, MutableList<Any>>()
        var currentAttrName = ""

        while (input.available() > 0) {
            val tag = input.readUnsignedByte()
            if (tag == TAG_END_OF_ATTRIBUTES) break
            // Group delimiter tags are 0x00..0x0F
            if (tag in 0x00..0x0F) {
                currentAttrName = ""
                continue
            }

            if (input.available() < 2) break
            val nameLen = input.readUnsignedShort()
            if (nameLen > 0) {
                val nameBytes = ByteArray(nameLen)
                input.readFully(nameBytes)
                currentAttrName = String(nameBytes, StandardCharsets.UTF_8)
            }

            if (input.available() < 2) break
            val valueLen = input.readUnsignedShort()
            if (valueLen > input.available()) break
            val valueBytes = ByteArray(valueLen)
            if (valueLen > 0) input.readFully(valueBytes)

            val parsedValue: Any = when (tag) {
                TAG_INTEGER, TAG_ENUM -> {
                    if (valueBytes.size == 4) {
                        ((valueBytes[0].toInt() and 0xFF) shl 24) or
                            ((valueBytes[1].toInt() and 0xFF) shl 16) or
                            ((valueBytes[2].toInt() and 0xFF) shl 8) or
                            (valueBytes[3].toInt() and 0xFF)
                    } else 0
                }
                TAG_BOOLEAN -> valueBytes.isNotEmpty() && valueBytes[0].toInt() != 0
                TAG_RANGE_OF_INTEGER -> {
                    if (valueBytes.size == 8) {
                        val lower = ((valueBytes[0].toInt() and 0xFF) shl 24) or
                            ((valueBytes[1].toInt() and 0xFF) shl 16) or
                            ((valueBytes[2].toInt() and 0xFF) shl 8) or
                            (valueBytes[3].toInt() and 0xFF)
                        val upper = ((valueBytes[4].toInt() and 0xFF) shl 24) or
                            ((valueBytes[5].toInt() and 0xFF) shl 16) or
                            ((valueBytes[6].toInt() and 0xFF) shl 8) or
                            (valueBytes[7].toInt() and 0xFF)
                        "$lower..$upper"
                    } else ""
                }
                else -> String(valueBytes, StandardCharsets.UTF_8)
            }

            if (currentAttrName.isNotEmpty()) {
                attributes.getOrPut(currentAttrName) { mutableListOf() }.add(parsedValue)
            }
        }

        return IppResponse(
            versionMajor = versionMajor,
            versionMinor = versionMinor,
            statusCode = statusCode,
            requestId = requestId,
            attributes = attributes
        )
    }

    private fun writeHeader(
        out: DataOutputStream,
        major: Int,
        minor: Int,
        operationId: Int,
        requestId: Int
    ) {
        out.writeByte(major)
        out.writeByte(minor)
        out.writeShort(operationId)
        out.writeInt(requestId)
    }

    private fun writeStringAttr(out: DataOutputStream, tag: Int, name: String, value: String) {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        val valBytes = value.toByteArray(StandardCharsets.UTF_8)
        out.writeByte(tag)
        out.writeShort(nameBytes.size)
        if (nameBytes.isNotEmpty()) out.write(nameBytes)
        out.writeShort(valBytes.size)
        if (valBytes.isNotEmpty()) out.write(valBytes)
    }

    private fun writeIntAttr(out: DataOutputStream, tag: Int, name: String, value: Int) {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        out.writeByte(tag)
        out.writeShort(nameBytes.size)
        if (nameBytes.isNotEmpty()) out.write(nameBytes)
        out.writeShort(4)
        out.writeInt(value)
    }

    private fun writeBooleanAttr(out: DataOutputStream, name: String, value: Boolean) {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        out.writeByte(TAG_BOOLEAN)
        out.writeShort(nameBytes.size)
        if (nameBytes.isNotEmpty()) out.write(nameBytes)
        out.writeShort(1)
        out.writeByte(if (value) 1 else 0)
    }
}
