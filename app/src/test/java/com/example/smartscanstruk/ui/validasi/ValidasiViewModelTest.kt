package com.example.smartscanstruk.ui.validasi

import com.example.smartscanstruk.data.model.Barang
import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.Struk
import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.model.StrukDraft
import com.example.smartscanstruk.data.repository.StrukRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ValidasiViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun validator_enforcesKeteranganTotalTanggalAndSubtotalRules() {
        val now = 1_700_000_000_000L
        val items = listOf(
            BarangDraft(nama = "Telur", quantity = 2, harga = 15_000.0, totalHarga = 30_000.0),
            BarangDraft(nama = "Beras", quantity = 1, harga = 65_000.0, totalHarga = 65_000.0)
        )

        // Keterangan kosong, total 0, tanggal masa depan
        val invalid = ValidasiFormValidator.validate(
            keterangan = "   ",
            totalHargaInput = "0",
            tanggalMillis = now + 86_400_000L,
            items = items,
            nowMillis = now
        )
        assertFalse(invalid.isFormValid)
        assertNotNull(invalid.keteranganError)
        assertNotNull(invalid.totalHargaError)
        assertNotNull(invalid.tanggalError)
        assertNull(invalid.itemsError)
        assertEquals(95_000.0, invalid.subtotalBarang, 0.01)

        // Keterangan > 60 karakter
        val tooLong = ValidasiFormValidator.validate(
            keterangan = "A".repeat(61),
            totalHargaInput = "95000",
            tanggalMillis = now - 1000L,
            items = items,
            nowMillis = now
        )
        assertFalse(tooLong.isFormValid)
        assertNotNull(tooLong.keteranganError)

        // Valid dan cocok dengan subtotal
        val valid = ValidasiFormValidator.validate(
            keterangan = "Belanja dapur",
            totalHargaInput = "95000",
            tanggalMillis = now - 1000L,
            items = items,
            nowMillis = now
        )
        assertTrue(valid.isFormValid)
        assertTrue(valid.isSubtotalMatch)
        assertEquals(0.0, valid.selisihTotal, 0.01)
    }

    @Test
    fun simpanStruk_withBlankKode_generatesFallbackKodeAndSavesToRepository() = runTest(testDispatcher) {
        val fakeRepo = FakeStrukRepository()
        val viewModel = ValidasiViewModel(fakeRepo)
        val now = System.currentTimeMillis() - 60_000L

        viewModel.initFromDraft(
            draft = StrukDraft(
                kode = "",
                tanggal = now,
                totalHarga = 36_000.0,
                keterangan = "",
                items = listOf(
                    BarangDraft(
                        tempId = "item-1",
                        nama = "Susu UHT",
                        quantity = 2,
                        harga = 18_000.0,
                        totalHarga = 36_000.0,
                        perluDicek = true,
                        alasanCek = "Periksa harga"
                    )
                )
            ),
            imageUriString = "content://struk/1.jpg",
            isManual = false
        )

        assertEquals(1, viewModel.uiState.value.warningCount)
        viewModel.onQuickChipSelected("Belanja dapur")
        assertEquals("Belanja dapur", viewModel.uiState.value.keterangan)

        // Belum dicentang -> tidak dapat simpan
        assertFalse(viewModel.uiState.value.canSave)
        viewModel.simpanStruk()
        assertNotNull(viewModel.uiState.value.errorMessage)

        // Edit item menghapus warning perluDicek
        viewModel.onUpdateItem(tempId = "item-1", harga = 18_000.0)
        assertEquals(0, viewModel.uiState.value.warningCount)

        // Centang konfirmasi & simpan
        viewModel.onCheckedConfirmedChanged(true)
        assertTrue(viewModel.uiState.value.canSave)
        viewModel.simpanStruk()
        advanceUntilIdle()

        val stateAfterSave = viewModel.uiState.value
        assertEquals(1L, stateAfterSave.savedStrukId)
        assertTrue(stateAfterSave.kode.startsWith("STR-"))

        val savedDetail = fakeRepo.getStrukById(1L)
        assertNotNull(savedDetail)
        assertEquals(stateAfterSave.kode, savedDetail!!.struk.kode)
        assertEquals("Belanja dapur", savedDetail.struk.keterangan)
        assertEquals(36_000.0, savedDetail.struk.totalHarga, 0.01)
        assertEquals(1, savedDetail.items.size)

        viewModel.consumeSavedNavigation()
        assertNull(viewModel.uiState.value.savedStrukId)
    }

    private class FakeStrukRepository : StrukRepository {
        private var nextId = 1L
        private val items = MutableStateFlow<List<StrukDetail>>(emptyList())

        override fun observeAllStruk(): Flow<List<StrukDetail>> = items

        override fun observeStrukById(strukId: Long): Flow<StrukDetail?> =
            items.map { list -> list.firstOrNull { it.struk.id == strukId } }

        override fun observeStrukByDateRange(startMillis: Long, endMillis: Long): Flow<List<StrukDetail>> =
            items.map { list -> list.filter { it.struk.tanggal in startMillis..endMillis } }

        override suspend fun getStrukById(strukId: Long): StrukDetail? =
            items.value.firstOrNull { it.struk.id == strukId }

        override suspend fun simpanStruk(draft: StrukDraft): Long {
            require(draft.kode.isNotBlank()) { "Kode struk tidak boleh kosong" }
            val id = nextId++
            val now = System.currentTimeMillis()
            val detail = StrukDetail(
                struk = Struk(
                    id = id,
                    kode = draft.kode,
                    tanggal = draft.tanggal,
                    totalHarga = draft.totalHarga,
                    keterangan = draft.sanitizedKeterangan(),
                    fotoUri = draft.fotoUri,
                    createdAt = now,
                    updatedAt = now
                ),
                items = draft.items.mapIndexed { idx, item ->
                    Barang(
                        id = idx + 1L,
                        strukId = id,
                        strukKode = draft.kode,
                        nama = item.nama,
                        quantity = item.quantity,
                        harga = item.harga,
                        totalHarga = item.totalHarga,
                        createdAt = now
                    )
                }
            )
            items.value = listOf(detail) + items.value
            return id
        }

        override suspend fun hapusStruk(strukId: Long): StrukDetail? = null

        override suspend fun kembalikanStruk(snapshot: StrukDetail): Long = snapshot.struk.id

        override suspend fun updateTerbatas(
            strukId: Long,
            tanggal: Long,
            keterangan: String,
            updatedAt: Long?
        ): Boolean = false
    }
}
