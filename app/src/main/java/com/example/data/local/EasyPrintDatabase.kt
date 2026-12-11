package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SavedPrinterEntity::class,
        PrintJobEntity::class,
        CustomThemeEntity::class,
        AutoPrintOrderEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class EasyPrintDatabase : RoomDatabase() {
    abstract fun savedPrinterDao(): SavedPrinterDao
    abstract fun printJobDao(): PrintJobDao
    abstract fun customThemeDao(): CustomThemeDao
    abstract fun autoPrintOrderDao(): AutoPrintOrderDao

    companion object {
        @Volatile
        private var instance: EasyPrintDatabase? = null

        fun getInstance(context: Context): EasyPrintDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    EasyPrintDatabase::class.java,
                    "easy_print_local.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
