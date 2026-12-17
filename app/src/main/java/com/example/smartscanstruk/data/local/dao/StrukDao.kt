package com.example.smartscanstruk.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.smartscanstruk.data.local.entity.StrukEntity
import com.example.smartscanstruk.data.local.entity.StrukWithBarang
import kotlinx.coroutines.flow.Flow

/**
 * DAO untuk operasi baca, tulis, hapus, dan pembaruan terbatas pada tabel `struk`.
 */
@Dao
interface StrukDao {

    @Transaction
    @Query("SELECT * FROM struk ORDER BY tanggal DESC, createdAt DESC")
    fun observeAllStrukWithBarang(): Flow<List<StrukWithBarang>>

    @Transaction
    @Query("SELECT * FROM struk WHERE id = :strukId")
    fun observeStrukWithBarangById(strukId: Long): Flow<StrukWithBarang?>

    @Transaction
    @Query("SELECT * FROM struk WHERE id = :strukId")
    suspend fun getStrukWithBarangById(strukId: Long): StrukWithBarang?

    @Transaction
    @Query(
        """
        SELECT * FROM struk
        WHERE tanggal BETWEEN :startMillis AND :endMillis
        ORDER BY tanggal DESC, createdAt DESC
        """
    )
    fun observeStrukByDateRange(startMillis: Long, endMillis: Long): Flow<List<StrukWithBarang>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStruk(struk: StrukEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restoreStruk(struk: StrukEntity): Long

    @Query("DELETE FROM struk WHERE id = :strukId")
    suspend fun deleteStrukById(strukId: Long): Int

    /**
     * Pembaruan terbatas sesuai kebijakan bisnis: hanya mengubah tanggal, keterangan, dan updatedAt.
     */
    @Query(
        """
        UPDATE struk
        SET tanggal = :tanggal,
            keterangan = :keterangan,
            updatedAt = :updatedAt
        WHERE id = :strukId
        """
    )
    suspend fun updateTerbatas(
        strukId: Long,
        tanggal: Long,
        keterangan: String,
        updatedAt: Long
    ): Int
}
