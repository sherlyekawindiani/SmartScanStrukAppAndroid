package com.example.smartscanstruk.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.smartscanstruk.data.local.dao.BarangDao
import com.example.smartscanstruk.data.local.dao.StrukDao
import com.example.smartscanstruk.data.local.entity.BarangEntity
import com.example.smartscanstruk.data.local.entity.StrukEntity

/**
 * Database lokal SQLite berbasis Room untuk SmartScan Struk & Rekap Belanja.
 */
@Database(
    entities = [
        StrukEntity::class,
        BarangEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun strukDao(): StrukDao

    abstract fun barangDao(): BarangDao

    companion object {
        const val DATABASE_NAME = "smartscan_struk.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                ).build().also { created ->
                    instance = created
                }
            }
        }
    }
}
