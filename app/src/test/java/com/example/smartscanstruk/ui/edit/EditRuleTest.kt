package com.example.smartscanstruk.ui.edit

import com.example.smartscanstruk.data.local.dao.BarangDao
import com.example.smartscanstruk.data.local.dao.StrukDao
import com.example.smartscanstruk.data.local.entity.BarangEntity
import com.example.smartscanstruk.data.local.entity.StrukEntity
import com.example.smartscanstruk.data.local.entity.StrukWithBarang
import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.StrukDraft
import com.example.smartscanstruk.data.repository.LocalStrukRepository
import com.example.smartscanstruk.data.repository.TransactionRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditRuleTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeStore: InMemoryStrukStore
    private lateinit var repository: LocalStrukRepository
    private var fakeClockMillis = 1_700_000_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeStore = InMemoryStrukStore()
        repository = LocalStrukRepository(
            strukDao = fakeStore,
            barangDao = fakeStore,
            transactionRunner = object : TransactionRunner {
                override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
            },
            clock = { fakeClockMillis }
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Memverifikasi updateTerbatas hanya mengubah tanggal, keterangan, dan updatedAt tanpa menyentuh field terkunci. */
    @Test
    fun updateTerbatas_hanyaMengubahTanggalKeteranganDanUpdatedAt() = runTest(testDispatcher) {
        val initialTanggal = 1_699_500_000_000L
        val savedId = repository.simpanStruk(
            StrukDraft(
                kode = "STR-LOCK-01",
                tanggal = initialTanggal,
                totalHarga = 85_000.0,
                keterangan = "Belanja awal",
                fotoUri = "content://media/receipt_locked.jpg",
                items = listOf(
                    BarangDraft(nama = "Beras 5kg", quantity = 1, harga = 70_000.0, totalHarga = 70_000.0),
                    BarangDraft(nama = "Gula 1kg", quantity = 1, harga = 15_000.0, totalHarga = 15_000.0)
                )
            )
        )

        val before = repository.getStrukById(savedId)!!
        val updatedTanggal = 1_699_900_000_000L
        val updatedAtMillis = 1_700_500_000_000L
        val updatedKeterangan = "Belanja bulanan dapur yang diperbarui"

        val success = repository.updateTerbatas(
            strukId = savedId,
            tanggal = updatedTanggal,
            keterangan = "  $updatedKeterangan  ",
            updatedAt = updatedAtMillis
        )

        assertTrue(success)
        val after = repository.getStrukById(savedId)!!

        // Field yang diperbolehkan berubah
        assertEquals(updatedTanggal, after.struk.tanggal)
        assertEquals(updatedKeterangan, after.struk.keterangan)
        assertEquals(updatedAtMillis, after.struk.updatedAt)

        // Field terkunci harus tetap sama persis seperti sebelum edit
        assertEquals(before.struk.kode, after.struk.kode)
        assertEquals(before.struk.totalHarga, after.struk.totalHarga, 0.001)
        assertEquals(before.struk.fotoUri, after.struk.fotoUri)
        assertEquals(before.struk.createdAt, after.struk.createdAt)
        assertEquals(before.items, after.items)
    }

    /** Memverifikasi EditViewModel menerapkan aturan updateTerbatas dan mengirim event SaveSuccess. */
    @Test
    fun editViewModel_simpanPerubahan_menjagaFieldTerkunciTetapUtuh() = runTest(testDispatcher) {
        val initialCreatedAt = fakeClockMillis
        val savedId = repository.simpanStruk(
            StrukDraft(
                kode = "STR-VM-99",
                tanggal = 1_699_000_000_000L,
                totalHarga = 42_000.0,
                keterangan = "Catatan lama",
                fotoUri = "file:///cache/struk_99.jpg",
                items = listOf(
                    BarangDraft(nama = "Kopi Susu", quantity = 2, harga = 21_000.0, totalHarga = 42_000.0)
                )
            )
        )

        fakeClockMillis = 1_700_800_000_000L
        val viewModel = EditViewModel(repository = repository, clock = { fakeClockMillis })
        val emittedEvents = mutableListOf<EditUiEvent>()
        val eventJob = launch {
            viewModel.events.collect { emittedEvents.add(it) }
        }

        viewModel.loadInitial(strukId = savedId, fallbackKode = "STR-VM-99")
        advanceUntilIdle()

        val newTanggal = 1_699_800_000_000L
        viewModel.onTanggalSelected(newTanggal)
        viewModel.onQuickChipSelected("Kebutuhan rumah")
        viewModel.simpanPerubahan()
        advanceUntilIdle()

        assertEquals(listOf(EditUiEvent.SaveSuccess(savedId)), emittedEvents)

        val after = repository.getStrukById(savedId)
        assertNotNull(after)
        requireNotNull(after)
        assertEquals(newTanggal, after.struk.tanggal)
        assertEquals("Kebutuhan rumah", after.struk.keterangan)
        assertEquals(fakeClockMillis, after.struk.updatedAt)

        // Field terkunci tidak berubah
        assertEquals("STR-VM-99", after.struk.kode)
        assertEquals(42_000.0, after.struk.totalHarga, 0.001)
        assertEquals("file:///cache/struk_99.jpg", after.struk.fotoUri)
        assertEquals(initialCreatedAt, after.struk.createdAt)
        assertEquals(1, after.items.size)
        assertEquals("Kopi Susu", after.items.first().nama)

        eventJob.cancel()
    }

    /** Memverifikasi EditViewModel menolak penyimpanan jika keterangan kosong atau tanggal di masa depan. */
    @Test
    fun editViewModel_menolakKeteranganKosongDanTanggalMasaDepan() = runTest(testDispatcher) {
        val initialTanggal = 1_699_100_000_000L
        val savedId = repository.simpanStruk(
            StrukDraft(
                kode = "STR-VAL-01",
                tanggal = initialTanggal,
                totalHarga = 20_000.0,
                keterangan = "Catatan awal",
                items = listOf(BarangDraft(nama = "Roti", quantity = 1, harga = 20_000.0))
            )
        )

        val viewModel = EditViewModel(repository = repository, clock = { fakeClockMillis })
        viewModel.loadInitial(strukId = savedId, fallbackKode = "STR-VAL-01")
        advanceUntilIdle()

        viewModel.onKeteranganChanged("   ")
        viewModel.onTanggalSelected(fakeClockMillis + 86_400_000L)
        viewModel.simpanPerubahan()
        advanceUntilIdle()

        val uiState = viewModel.uiState.value
        assertNotNull(uiState.keteranganError)
        assertNotNull(uiState.tanggalError)
        assertFalse(uiState.isSaving)

        // Data di repository tidak ikut berubah
        val persisted = repository.getStrukById(savedId)!!
        assertEquals(initialTanggal, persisted.struk.tanggal)
        assertEquals("Catatan awal", persisted.struk.keterangan)
    }

    /** Memverifikasi updateTerbatas mengembalikan false jika ID struk tidak ditemukan. */
    @Test
    fun updateTerbatas_idTidakDitemukan_mengembalikanFalse() = runTest(testDispatcher) {
        val result = repository.updateTerbatas(
            strukId = 9999L,
            tanggal = 1_699_000_000_000L,
            keterangan = "Tidak ada",
            updatedAt = fakeClockMillis
        )

        assertFalse(result)
    }

    private class InMemoryStrukStore : StrukDao, BarangDao {
        private var nextStrukId = 1L
        private var nextBarangId = 1L
        private val strukMap = linkedMapOf<Long, StrukEntity>()
        private val barangMap = linkedMapOf<Long, BarangEntity>()
        private val state = MutableStateFlow<List<StrukWithBarang>>(emptyList())

        private fun publish() {
            state.value = strukMap.values.map { struk ->
                StrukWithBarang(
                    struk = struk,
                    items = barangMap.values.filter { it.strukId == struk.id }.sortedBy { it.id }
                )
            }
        }

        override fun observeAllStrukWithBarang(): Flow<List<StrukWithBarang>> = state

        override fun observeStrukWithBarangById(strukId: Long): Flow<StrukWithBarang?> =
            state.map { list -> list.firstOrNull { it.struk.id == strukId } }

        override suspend fun getStrukWithBarangById(strukId: Long): StrukWithBarang? =
            state.value.firstOrNull { it.struk.id == strukId }

        override fun observeStrukByDateRange(startMillis: Long, endMillis: Long): Flow<List<StrukWithBarang>> =
            state.map { list -> list.filter { it.struk.tanggal in startMillis..endMillis } }

        override suspend fun insertStruk(struk: StrukEntity): Long {
            val id = if (struk.id == 0L) nextStrukId++ else struk.id
            strukMap[id] = struk.copy(id = id)
            publish()
            return id
        }

        override suspend fun restoreStruk(struk: StrukEntity): Long = insertStruk(struk)

        override suspend fun deleteStrukById(strukId: Long): Int {
            val removed = strukMap.remove(strukId) ?: return 0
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
            state.map { list -> list.firstOrNull { it.struk.id == strukId }?.items ?: emptyList() }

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
