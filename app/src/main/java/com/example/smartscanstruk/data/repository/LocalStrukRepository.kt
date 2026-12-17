package com.example.smartscanstruk.data.repository

import androidx.room.withTransaction
import com.example.smartscanstruk.data.local.AppDatabase
import com.example.smartscanstruk.data.local.dao.BarangDao
import com.example.smartscanstruk.data.local.dao.StrukDao
import com.example.smartscanstruk.data.local.mapper.toDomain
import com.example.smartscanstruk.data.local.mapper.toEntity
import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.model.StrukDraft
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Abstraksi eksekutor transaksi agar repository dapat memakai `Room.withTransaction` di runtime
 * sekaligus mudah diuji di JVM unit test tanpa dependensi Android Context.
 */
interface TransactionRunner {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
}

/**
 * Implementasi [StrukRepository] berbasis penyimpanan lokal SQLite Room untuk target UTS (100% offline).
 */
class LocalStrukRepository(
    private val strukDao: StrukDao,
    private val barangDao: BarangDao,
    private val transactionRunner: TransactionRunner,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : StrukRepository {

    constructor(database: AppDatabase) : this(
        strukDao = database.strukDao(),
        barangDao = database.barangDao(),
        transactionRunner = object : TransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T =
                database.withTransaction { block() }
        }
    )

    override fun observeAllStruk(): Flow<List<StrukDetail>> =
        strukDao.observeAllStrukWithBarang().map { list ->
            list.map { it.toDomain() }
        }

    override fun observeStrukById(strukId: Long): Flow<StrukDetail?> =
        strukDao.observeStrukWithBarangById(strukId).map { it?.toDomain() }

    override fun observeStrukByDateRange(startMillis: Long, endMillis: Long): Flow<List<StrukDetail>> =
        strukDao.observeStrukByDateRange(startMillis, endMillis).map { list ->
            list.map { it.toDomain() }
        }

    override suspend fun getStrukById(strukId: Long): StrukDetail? =
        strukDao.getStrukWithBarangById(strukId)?.toDomain()

    override suspend fun simpanStruk(draft: StrukDraft): Long {
        require(draft.kode.isNotBlank()) { "Kode struk tidak boleh kosong" }

        val now = clock()
        return transactionRunner.runInTransaction {
            val strukEntity = draft.toEntity(timestamp = now)
            val insertedStrukId = strukDao.insertStruk(strukEntity)

            if (draft.items.isNotEmpty()) {
                val barangEntities = draft.items.map { itemDraft ->
                    itemDraft.toEntity(
                        strukId = insertedStrukId,
                        strukKode = strukEntity.kode,
                        timestamp = now
                    )
                }
                barangDao.insertBarangList(barangEntities)
            }

            insertedStrukId
        }
    }

    override suspend fun hapusStruk(strukId: Long): StrukDetail? {
        return transactionRunner.runInTransaction {
            val snapshot = strukDao.getStrukWithBarangById(strukId)?.toDomain()
                ?: return@runInTransaction null

            val deletedRows = strukDao.deleteStrukById(strukId)
            if (deletedRows > 0) snapshot else null
        }
    }

    override suspend fun kembalikanStruk(snapshot: StrukDetail): Long {
        return transactionRunner.runInTransaction {
            val restoredStrukId = strukDao.restoreStruk(snapshot.struk.toEntity())

            if (snapshot.items.isNotEmpty()) {
                val restoredItems = snapshot.items.map { item ->
                    item.toEntity(overrideStrukId = restoredStrukId)
                }
                barangDao.restoreBarangList(restoredItems)
            }

            restoredStrukId
        }
    }

    override suspend fun updateTerbatas(
        strukId: Long,
        tanggal: Long,
        keterangan: String,
        updatedAt: Long?
    ): Boolean {
        val cleanKeterangan = keterangan.trim().take(StrukDraft.MAX_KETERANGAN_LENGTH)
        val effectiveUpdatedAt = updatedAt ?: clock()
        val updatedRows = strukDao.updateTerbatas(
            strukId = strukId,
            tanggal = tanggal,
            keterangan = cleanKeterangan,
            updatedAt = effectiveUpdatedAt
        )
        return updatedRows > 0
    }
}
