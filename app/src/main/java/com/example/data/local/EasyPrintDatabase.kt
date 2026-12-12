package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SavedPrinterEntity::class,
        PrintJobEntity::class,
        CustomThemeEntity::class,
        AutoPrintOrderEntity::class,
        ShopTransactionEntity::class,
        CustomerRecordEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class EasyPrintDatabase : RoomDatabase() {
    abstract fun savedPrinterDao(): SavedPrinterDao
    abstract fun printJobDao(): PrintJobDao
    abstract fun customThemeDao(): CustomThemeDao
    abstract fun autoPrintOrderDao(): AutoPrintOrderDao
    abstract fun shopTransactionDao(): ShopTransactionDao
    abstract fun customerRecordDao(): CustomerRecordDao

    companion object {
        @Volatile
        private var instance: EasyPrintDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `shop_transactions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `type` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `colorMode` TEXT NOT NULL,
                        `paymentMethod` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `customerName` TEXT NOT NULL,
                        `customerPhone` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `pages` INTEGER NOT NULL,
                        `linkedOrderCode` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `phone` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `totalSpent` REAL NOT NULL,
                        `totalOrders` INTEGER NOT NULL,
                        `lastVisitMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): EasyPrintDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    EasyPrintDatabase::class.java,
                    "easy_print_local.db"
                ).addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
