package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedPrinterDao {
    @Query("SELECT * FROM saved_printers ORDER BY isDefault DESC, savedAtMs DESC")
    fun observeAll(): Flow<List<SavedPrinterEntity>>

    @Query("SELECT * FROM saved_printers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SavedPrinterEntity?

    @Query("SELECT * FROM saved_printers WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefaultPrinter(): SavedPrinterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(printer: SavedPrinterEntity)

    @Query("UPDATE saved_printers SET isDefault = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setDefaultPrinter(id: String)

    @Query("DELETE FROM saved_printers WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface PrintJobDao {
    @Query("SELECT * FROM print_jobs ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<PrintJobEntity>>

    @Query("SELECT * FROM print_jobs WHERE status IN ('PENDING', 'PRINTING') ORDER BY createdAtMs DESC")
    fun observeActiveQueue(): Flow<List<PrintJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(job: PrintJobEntity): Long

    @Query(
        "UPDATE print_jobs SET status = :status, completedPages = :completedPages, " +
            "statusDetail = :detail, completedAtMs = :completedAtMs WHERE id = :id"
    )
    suspend fun updateStatus(
        id: Long,
        status: String,
        completedPages: Int,
        detail: String,
        completedAtMs: Long
    )

    @Query("DELETE FROM print_jobs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM print_jobs WHERE status NOT IN ('PENDING', 'PRINTING')")
    suspend fun clearHistory()
}

@Dao
interface CustomThemeDao {
    @Query("SELECT * FROM custom_themes ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<CustomThemeEntity>>

    @Query("SELECT * FROM custom_themes WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CustomThemeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(theme: CustomThemeEntity): Long

    @Query("DELETE FROM custom_themes WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface AutoPrintOrderDao {
    @Query("SELECT * FROM auto_print_orders ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<AutoPrintOrderEntity>>

    @Query("SELECT * FROM auto_print_orders WHERE orderCode = :code LIMIT 1")
    suspend fun getByOrderCode(code: String): AutoPrintOrderEntity?

    @Query("SELECT * FROM auto_print_orders WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): AutoPrintOrderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(order: AutoPrintOrderEntity): Long

    @Query(
        "UPDATE auto_print_orders SET paymentConfirmed = :paymentConfirmed, status = :status, " +
            "statusDetail = :detail, printerName = :printerName, processedPdfPath = :processedPdfPath, " +
            "completedAtMs = :completedAtMs WHERE id = :id"
    )
    suspend fun updateOrderState(
        id: Long,
        paymentConfirmed: Boolean,
        status: String,
        detail: String,
        printerName: String,
        processedPdfPath: String,
        completedAtMs: Long
    )

    @Query("DELETE FROM auto_print_orders WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM auto_print_orders WHERE status IN ('COMPLETED', 'FAILED', 'REJECTED')")
    suspend fun clearCompletedHistory()
}

