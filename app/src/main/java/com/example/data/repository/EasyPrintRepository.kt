package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.AutoPrintOrderEntity
import com.example.data.local.CustomThemeEntity
import com.example.data.local.EasyPrintDatabase
import com.example.data.local.PrintJobEntity
import com.example.data.local.SavedPrinterEntity
import com.example.data.local.SettingsDataStore
import com.example.data.model.AppSettings
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.LocalFileItem
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class EasyPrintRepository(private val context: Context) {

    private val database = EasyPrintDatabase.getInstance(context)
    private val printerDao = database.savedPrinterDao()
    private val jobDao = database.printJobDao()
    private val themeDao = database.customThemeDao()
    private val autoPrintOrderDao = database.autoPrintOrderDao()
    val settingsStore = SettingsDataStore(context)

    val workspaceRoot: File by lazy {
        File(context.filesDir, "EasyPrint").apply {
            if (!exists()) mkdirs()
            listOf("Documents", "Scans", "PDFs", "Images", "ID_Cards", "Aadhaar", "AutoPrintOrders").forEach { sub ->
                File(this, sub).mkdirs()
            }
        }
    }

    val autoPrintOrdersDir: File by lazy {
        File(workspaceRoot, "AutoPrintOrders").apply { if (!exists()) mkdirs() }
    }

    val savedPrinters: Flow<List<DiscoveredPrinter>> = printerDao.observeAll().map { entities ->
        entities.map { it.toDomain() }
    }

    val printJobs: Flow<List<PrintJobEntity>> = jobDao.observeAll()
    val customThemes: Flow<List<CustomThemeEntity>> = themeDao.observeAll()
    val autoPrintOrders: Flow<List<AutoPrintOrderEntity>> = autoPrintOrderDao.observeAll()
    val settings: Flow<AppSettings> = settingsStore.settingsFlow

    suspend fun savePrinter(printer: DiscoveredPrinter) {
        printerDao.upsert(printer.toEntity())
    }

    suspend fun setDefaultPrinter(printerId: String) {
        printerDao.setDefaultPrinter(printerId)
        settingsStore.updateSettings { it.copy(defaultPrinterId = printerId) }
    }

    suspend fun removeSavedPrinter(printerId: String) {
        printerDao.deleteById(printerId)
    }

    suspend fun recordPrintJob(job: PrintJobEntity): Long = jobDao.insert(job)

    suspend fun updatePrintJob(
        id: Long,
        status: String,
        completedPages: Int,
        detail: String,
        completedAtMs: Long = if (status in listOf("COMPLETED", "FAILED", "CANCELLED")) System.currentTimeMillis() else 0L
    ) {
        jobDao.updateStatus(id, status, completedPages, detail, completedAtMs)
    }

    suspend fun deletePrintJob(id: Long) = jobDao.deleteById(id)

    suspend fun clearPrintHistory() = jobDao.clearHistory()

    suspend fun saveCustomTheme(theme: CustomThemeEntity): Long = themeDao.insert(theme)

    suspend fun deleteCustomTheme(id: Long) = themeDao.deleteById(id)

    suspend fun insertAutoPrintOrder(order: AutoPrintOrderEntity): Long = autoPrintOrderDao.insert(order)

    suspend fun getAutoPrintOrderByCode(code: String): AutoPrintOrderEntity? = autoPrintOrderDao.getByOrderCode(code)

    suspend fun getAutoPrintOrderById(id: Long): AutoPrintOrderEntity? = autoPrintOrderDao.getById(id)

    suspend fun updateAutoPrintOrderState(
        id: Long,
        paymentConfirmed: Boolean,
        status: String,
        detail: String,
        printerName: String = "",
        processedPdfPath: String = "",
        completedAtMs: Long = if (status in listOf("COMPLETED", "FAILED", "REJECTED")) System.currentTimeMillis() else 0L
    ) {
        autoPrintOrderDao.updateOrderState(id, paymentConfirmed, status, detail, printerName, processedPdfPath, completedAtMs)
    }

    suspend fun deleteAutoPrintOrder(id: Long) = autoPrintOrderDao.deleteById(id)

    suspend fun clearCompletedAutoPrintOrders() = autoPrintOrderDao.clearCompletedHistory()

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsStore.updateSettings(transform)
    }

    suspend fun listFilesIn(directory: File = workspaceRoot): List<LocalFileItem> =
        withContext(Dispatchers.IO) {
            if (!directory.exists()) directory.mkdirs()
            directory.listFiles()
                ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenByDescending { it.lastModified() })
                ?.map { file ->
                    LocalFileItem(
                        name = file.name,
                        path = file.absolutePath,
                        isDirectory = file.isDirectory,
                        sizeBytes = if (file.isDirectory) 0L else file.length(),
                        lastModifiedMs = file.lastModified(),
                        mimeType = guessMimeType(file.name),
                        childCount = if (file.isDirectory) file.listFiles()?.size ?: 0 else 0
                    )
                } ?: emptyList()
        }

    suspend fun createFolder(parent: File, name: String): Result<File> = withContext(Dispatchers.IO) {
        val cleanName = name.trim().replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
        if (cleanName.isBlank()) return@withContext Result.failure(IllegalArgumentException("Folder name cannot be empty"))
        val dir = File(parent, cleanName)
        if (dir.exists()) return@withContext Result.failure(IllegalStateException("Folder already exists"))
        if (dir.mkdirs()) Result.success(dir) else Result.failure(IllegalStateException("Unable to create folder"))
    }

    suspend fun renameFile(file: File, newName: String): Result<File> = withContext(Dispatchers.IO) {
        val cleanName = newName.trim().replace(Regex("[/\\\\]"), "_")
        if (cleanName.isBlank()) return@withContext Result.failure(IllegalArgumentException("Name cannot be empty"))
        val target = File(file.parentFile ?: workspaceRoot, cleanName)
        if (target.exists()) return@withContext Result.failure(IllegalStateException("A file with that name already exists"))
        if (file.renameTo(target)) Result.success(target) else Result.failure(IllegalStateException("Rename failed"))
    }

    suspend fun deleteFile(file: File): Boolean = withContext(Dispatchers.IO) {
        if (file.isDirectory) file.deleteRecursively() else file.delete()
    }

    suspend fun importUriToWorkspace(
        uri: Uri,
        subFolder: String = "Documents",
        fallbackPrefix: String = "document"
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val targetDir = File(workspaceRoot, subFolder).apply { mkdirs() }
            val resolvedName = resolveDisplayName(uri) ?: "${fallbackPrefix}_${System.currentTimeMillis()}"
            val safeName = resolvedName.replace(Regex("[/\\\\:*?\"<>|]"), "_")
            var outFile = File(targetDir, safeName)
            if (outFile.exists()) {
                val base = outFile.nameWithoutExtension
                val ext = outFile.extension.let { if (it.isNotEmpty()) ".$it" else "" }
                outFile = File(targetDir, "${base}_${System.currentTimeMillis() % 10000}$ext")
            }
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: error("Cannot open selected document")
            outFile
        }
    }

    fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return File(uri.path ?: return null).name
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    suspend fun computeStorageUsageBytes(): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val workspaceBytes = folderSize(workspaceRoot)
        val cacheBytes = folderSize(context.cacheDir)
        workspaceBytes to cacheBytes
    }

    suspend fun clearAppCache(): Long = withContext(Dispatchers.IO) {
        val before = folderSize(context.cacheDir)
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        before
    }

    private fun folderSize(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { folderSize(it) } ?: 0L
    }

    fun guessMimeType(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "application/octet-stream"
        }
    }

    private fun SavedPrinterEntity.toDomain(): DiscoveredPrinter {
        val restoredBtAddress = if (usbDeviceName.startsWith("bt:")) usbDeviceName.removePrefix("bt:") else ""
        val restoredUsbName = if (usbDeviceName.startsWith("bt:")) "" else usbDeviceName
        return DiscoveredPrinter(
            id = id,
            name = name,
            model = model,
            manufacturer = manufacturer,
            isHpPrinter = isHpPrinter,
            connectionType = runCatching { ConnectionType.valueOf(connectionType) }.getOrDefault(ConnectionType.WIFI_IPP),
            protocol = runCatching { PrinterProtocol.valueOf(protocol) }.getOrDefault(PrinterProtocol.IPP_EVERYWHERE),
            ipAddress = ipAddress,
            port = port,
            resourcePath = resourcePath,
            usbDeviceName = restoredUsbName,
            usbVendorId = usbVendorId,
            usbProductId = usbProductId,
            bluetoothAddress = restoredBtAddress,
            supportedFormats = supportedFormatsCsv.split(",").filter { it.isNotBlank() },
            supportsColor = supportsColor,
            supportsDuplex = supportsDuplex,
            status = PrinterStatus.DISCONNECTED,
            statusDetail = "Saved printer",
            isSaved = true,
            isDefault = isDefault
        )
    }

    private fun DiscoveredPrinter.toEntity(): SavedPrinterEntity = SavedPrinterEntity(
        id = id,
        name = name,
        model = model,
        manufacturer = manufacturer,
        isHpPrinter = isHpPrinter,
        connectionType = connectionType.name,
        protocol = protocol.name,
        ipAddress = ipAddress,
        port = port,
        resourcePath = resourcePath,
        usbDeviceName = if (bluetoothAddress.isNotBlank()) "bt:$bluetoothAddress" else usbDeviceName,
        usbVendorId = usbVendorId,
        usbProductId = usbProductId,
        supportedFormatsCsv = supportedFormats.joinToString(","),
        supportsColor = supportsColor,
        supportsDuplex = supportsDuplex,
        isDefault = isDefault
    )
}
