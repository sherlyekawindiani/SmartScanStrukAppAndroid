package com.example.smartscanstruk.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.smartscanstruk.data.local.entity.BarangEntity
import kotlinx.coroutines.flow.Flow

/**
 * DAO untuk operasi data pada tabel `barang`.
 */
@Dao
interface BarangDao {

    @Query("SELECT * FROM barang WHERE strukId = :strukId ORDER BY id ASC")
    fun observeBarangByStrukId(strukId: Long): Flow<List<BarangEntity>>

    @Query("SELECT * FROM barang WHERE strukId = :strukId ORDER BY id ASC")
    suspend fun getBarangByStrukId(strukId: Long): List<BarangEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertBarangList(items: List<BarangEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restoreBarangList(items: List<BarangEntity>): List<Long>
}
