package com.example.smartscanstruk.data.repository

import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.model.StrukDraft
import kotlinx.coroutines.flow.Flow

/**
 * Kontrak repository untuk pengelolaan data struk dan item barang.
 * Abstraksi ini memudahkan transisi tahap UAS dari penyimpanan lokal Room ke REST API (Ktor/Spring).
 */
interface StrukRepository {

    /** Mengamati seluruh daftar struk beserta item barangnya secara reaktif. */
    fun observeAllStruk(): Flow<List<StrukDetail>>

    /** Mengamati detail satu struk berdasarkan [strukId]. */
    fun observeStrukById(strukId: Long): Flow<StrukDetail?>

    /** Mengamati daftar struk dalam rentang waktu tertentu (epoch millis inklusif). */
    fun observeStrukByDateRange(startMillis: Long, endMillis: Long): Flow<List<StrukDetail>>

    /** Mengambil detail satu struk secara one-shot. */
    suspend fun getStrukById(strukId: Long): StrukDetail?

    /**
     * Menyimpan [draft] struk beserta seluruh daftar barangnya dalam satu transaksi atomik.
     * @return ID struk yang baru tersimpan.
     */
    suspend fun simpanStruk(draft: StrukDraft): Long

    /**
     * Menghapus struk berdasarkan [strukId] (item barang terhapus otomatis melalui ON DELETE CASCADE).
     * @return Snapshot [StrukDetail] sebelum dihapus untuk keperluan Undo, atau null jika tidak ditemukan.
     */
    suspend fun hapusStruk(strukId: Long): StrukDetail?

    /**
     * Mengembalikan struk beserta seluruh item barangnya dari [snapshot] untuk fitur Undo.
     * @return ID struk hasil pemulihan.
     */
    suspend fun kembalikanStruk(snapshot: StrukDetail): Long

    /**
     * Memperbarui hanya field yang diizinkan setelah simpan (`tanggal`, `keterangan`, dan `updatedAt`)
     * tanpa mengubah nominal harga, kode struk, atau daftar item barang.
     * @return true jika data struk ditemukan dan berhasil diperbarui.
     */
    suspend fun updateTerbatas(
        strukId: Long,
        tanggal: Long,
        keterangan: String,
        updatedAt: Long? = null
    ): Boolean
}
