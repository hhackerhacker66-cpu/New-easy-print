package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_printers")
data class SavedPrinterEntity(
    @PrimaryKey val id: String,
    val name: String,
    val model: String,
    val manufacturer: String,
    val isHpPrinter: Boolean,
    val connectionType: String,
    val protocol: String,
    val ipAddress: String,
    val port: Int,
    val resourcePath: String,
    val usbDeviceName: String,
    val usbVendorId: Int,
    val usbProductId: Int,
    val supportedFormatsCsv: String,
    val supportsColor: Boolean,
    val supportsDuplex: Boolean,
    val isDefault: Boolean,
    val savedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "print_jobs")
data class PrintJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentName: String,
    val filePath: String,
    val mimeType: String,
    val printerId: String,
    val printerName: String,
    val connectionType: String,
    val pages: Int,
    val completedPages: Int,
    val copies: Int,
    val paperSize: String,
    val colorMode: String,
    val status: String, // PENDING, PRINTING, COMPLETED, FAILED, CANCELLED
    val statusDetail: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long = 0L
)

@Entity(tableName = "custom_themes")
data class CustomThemeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isDark: Boolean,
    val primaryArgb: Long,
    val onPrimaryArgb: Long,
    val primaryContainerArgb: Long,
    val secondaryArgb: Long,
    val backgroundArgb: Long,
    val surfaceArgb: Long,
    val surfaceVariantArgb: Long,
    val onBackgroundArgb: Long,
    val onSurfaceArgb: Long,
    val cardCornerDp: Int,
    val buttonCornerDp: Int,
    val cardStyle: String,
    val iconStyle: String,
    val backgroundStyle: String,
    val spacingScale: Float,
    val sourceImagePath: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "auto_print_orders")
data class AutoPrintOrderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderCode: String,
    val shopName: String,
    val customerName: String,
    val originalFileName: String,
    val filePath: String,
    val backFilePath: String = "", // Optional back side for ID Card printing
    val processedPdfPath: String = "",
    val mimeType: String,
    val printType: String, // A4, PASSPORT_PHOTO, ID_CARD
    val colorMode: String, // BW, COLOR
    val pageCount: Int,
    val copies: Int,
    val rotationDegrees: Int = 0,
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val scalePercent: Int = 100,
    val totalPrice: Double,
    val paymentMethod: String = "PAY_AT_COUNTER_ONLY",
    val paymentConfirmed: Boolean = false,
    val status: String, // PENDING_PAYMENT, QUEUED_USB, PRINTING, COMPLETED, FAILED, REJECTED
    val statusDetail: String = "Waiting for counter payment",
    val printerName: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long = 0L
)

