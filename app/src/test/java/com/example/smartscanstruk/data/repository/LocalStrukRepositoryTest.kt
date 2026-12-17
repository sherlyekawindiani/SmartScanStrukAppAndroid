package com.example.smartscanstruk.data.repository

import com.example.smartscanstruk.data.local.dao.BarangDao
import com.example.smartscanstruk.data.local.dao.StrukDao
import com.example.smartscanstruk.data.local.entity.BarangEntity
import com.example.smartscanstruk.data.local.entity.StrukEntity
import com.example.smartscanstruk.data.local.entity.StrukWithBarang
import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.StrukDraft
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalStrukRepositoryTest {

    private lateinit var fakeDb: FakeDatabaseStore
    private lateinit var repository: LocalStrukRepository
    private var currentTimeMillis = 1_700_000_000_000L

    @Before
    fun setUp() {
        fakeDb = FakeDatabaseStore()
        repository = LocalStrukRepository(
            strukDao = fakeDb,
            barangDao = fakeDb,
            transactionRunner = object : TransactionRunner {
                override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
            },
            clock = { currentTimeMillis }
        )
    }

    @Test
    fun simpanStruk_savesStrukAndBarangInTransaction_andCapsKeteranganAt60Chars() = runTest {
        val longNote = "A".repeat(75)
        val draft = StrukDraft(
            kode = "STR-001",
            tanggal = 1_699_000_000_000L,
            totalHarga = 45_000.0,
            keterangan = "  $longNote  ",
            fotoUri = "content://media/receipt_1.jpg",
            items = listOf(
                BarangDraft(
                    nama = "Susu UHT 1L",
                    quantity = 2,
                    harga = 18_000.0,
                    totalHarga = 36_000.0,
                    perluDicek = false
                ),
                BarangDraft(
                    nama = "Roti Tawar",
                    quantity = 1,
                    harga = 9_000.0,
                    totalHarga = 9_000.0,
                    perluDicek = true,
                    alasanCek = "Angka OCR buram"
                )
            )
        )

        assertTrue(draft.adaBagianPerluDicek)

        val savedId = repository.simpanStruk(draft)
        val detail = repository.getStrukById(savedId)

        assertNotNull(detail)
        requireNotNull(detail)
        assertEquals("STR-001", detail.struk.kode)
        assertEquals(60, detail.struk.keterangan.length)
        assertEquals(currentTimeMillis, detail.struk.createdAt)
        assertEquals(currentTimeMillis, detail.struk.updatedAt)
        assertEquals(2, detail.items.size)
        assertTrue(detail.items.all { it.strukId == savedId && it.strukKode == "STR-001" })
    }

    @Test
    fun hapusStruk_andKembalikanStruk_supportsUndoFlow() = runTest {
        val savedId = repository.simpanStruk(
            StrukDraft(
                kode = "STR-UNDO",
                tanggal = 1_699_500_000_000L,
                totalHarga = 25_000.0,
                keterangan = "Belanja harian",
                items = listOf(
                    BarangDraft(nama = "Kopi", quantity = 1, harga = 25_000.0, totalHarga = 25_000.0)
                )
            )
        )

        val snapshot = repository.hapusStruk(savedId)
        assertNotNull(snapshot)
        assertNull(repository.getStrukById(savedId))
        assertTrue(repository.observeAllStruk().first().isEmpty())

        val restoredId = repository.kembalikanStruk(snapshot!!)
        assertEquals(savedId, restoredId)

        val restored = repository.getStrukById(restoredId)
        assertNotNull(restored)
        assertEquals("STR-UNDO", restored!!.struk.kode)
        assertEquals(1, restored.items.size)
        assertEquals("Kopi", restored.items.first().nama)
    }

    @Test
    fun updateTerbatas_updatesOnlyTanggalKeteranganAndUpdatedAt() = runTest {
        val savedId = repository.simpanStruk(
            StrukDraft(
                kode = "STR-EDIT",
                tanggal = 1_699_000_000_000L,
                totalHarga = 50_000.0,
                keterangan = "Catatan awal",
                fotoUri = "content://receipt.jpg",
                items = listOf(
                    BarangDraft(nama = "Beras 5kg", quantity = 1, harga = 50_000.0, totalHarga = 50_000.0)
                )
            )
        )

        val newTanggal = 1_700_123_456_000L
        val newUpdatedAt = 1_700_999_999_000L
        val updated = repository.updateTerbatas(
            strukId = savedId,
            tanggal = newTanggal,
            keterangan = "Catatan baru yang sangat panjang melebihi enam puluh karakter untuk pengujian",
            updatedAt = newUpdatedAt
        )

        assertTrue(updated)
        val after = repository.getStrukById(savedId)!!
        assertEquals(newTanggal, after.struk.tanggal)
        assertEquals(60, after.struk.keterangan.length)
        assertEquals(newUpdatedAt, after.struk.updatedAt)
        // Field lain tidak boleh berubah
        assertEquals("STR-EDIT", after.struk.kode)
        assertEquals(50_000.0, after.struk.totalHarga, 0.001)
        assertEquals("content://receipt.jpg", after.struk.fotoUri)
        assertEquals(currentTimeMillis, after.struk.createdAt)
        assertEquals(1, after.items.size)
    }

    @Test
    fun updateTerbatas_returnsFalseWhenStrukNotFound() = runTest {
        val result = repository.updateTerbatas(
            strukId = 999L,
            tanggal = 1_700_000_000_000L,
            keterangan = "Tidak ada"
        )
        assertFalse(result)
    }

    /**
     * Implementasi in-memory palsu untuk StrukDao & BarangDao guna pengujian JVM unit test.
     */
    private class FakeDatabaseStore : StrukDao, BarangDao {
        private var nextStrukId = 1L
        private var nextBarangId = 1L
        private val strukMap = linkedMapOf<Long, StrukEntity>()
        private val barangMap = linkedMapOf<Long, BarangEntity>()
        private val state = MutableStateFlow<List<StrukWithBarang>>(emptyList())

        private fun publish() {
            state.value = strukMap.values
                .sortedWith(compareByDescending<StrukEntity> { it.tanggal }.thenByDescending { it.createdAt })
                .map { struk ->
                    StrukWithBarang(
                        struk = struk,
                        items = barangMap.values.filter { it.strukId == struk.id }.sortedBy { it.id }
                    )
                }
        }

        override fun observeAllStrukWithBarang(): Flow<List<StrukWithBarang>> = state

        override fun observeStrukWithBarangById(strukId: Long): Flow<StrukWithBarang?> =
            state.map { list -> list.find { it.struk.id == strukId } }

        override suspend fun getStrukWithBarangById(strukId: Long): StrukWithBarang? =
            state.value.find { it.struk.id == strukId }

        override fun observeStrukByDateRange(startMillis: Long, endMillis: Long): Flow<List<StrukWithBarang>> =
            state.map { list -> list.filter { it.struk.tanggal in startMillis..endMillis } }

        override suspend fun insertStruk(struk: StrukEntity): Long {
            val id = if (struk.id == 0L) nextStrukId++ else struk.id
            strukMap[id] = struk.copy(id = id)
            publish()
            return id
        }

        override suspend fun restoreStruk(struk: StrukEntity): Long {
            val id = if (struk.id == 0L) nextStrukId++ else struk.id
            strukMap[id] = struk.copy(id = id)
            publish()
            return id
        }

        override suspend fun deleteStrukById(strukId: Long): Int {
            val removed = strukMap.remove(strukId) ?: return 0
            // Simulasi ON DELETE CASCADE
            barangMap.entries.removeIf { it.value.strukId == removed.id }
            publish()
            return 1
        }

        override suspend fun updateTerbatas(
            strukId: Long,
            tanggal: Long,
            keterangan: String,
            updatedAt: Long
        ): Int {
            val existing = strukMap[strukId] ?: return 0
            strukMap[strukId] = existing.copy(
                tanggal = tanggal,
                keterangan = keterangan,
                updatedAt = updatedAt
            )
            publish()
            return 1
        }

        override fun observeBarangByStrukId(strukId: Long): Flow<List<BarangEntity>> =
            state.map { list -> list.find { it.struk.id == strukId }?.items ?: emptyList() }

        override suspend fun getBarangByStrukId(strukId: Long): List<BarangEntity> =
            barangMap.values.filter { it.strukId == strukId }.sortedBy { it.id }

        override suspend fun insertBarangList(items: List<BarangEntity>): List<Long> =
            items.map { item ->
                val id = if (item.id == 0L) nextBarangId++ else item.id
                barangMap[id] = item.copy(id = id)
                id
            }.also { publish() }

        override suspend fun restoreBarangList(items: List<BarangEntity>): List<Long> =
            insertBarangList(items)
    }
}
