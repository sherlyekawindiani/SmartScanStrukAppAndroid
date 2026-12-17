package com.example.smartscanstruk.ui.validasi

import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.StrukDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
class KalkulasiDanValidatorTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Memverifikasi perhitungan subtotal barang menjumlahkan quantity * harga dan mengabaikan nilai negatif. */
    @Test
    fun hitungSubtotalBarang_mengalikanQuantityDanHarga_denganBenar() {
        val items = listOf(
            BarangDraft(nama = "Beras 5kg", quantity = 2, harga = 68_000.0),
            BarangDraft(nama = "Minyak Goreng", quantity = 3, harga = 19_500.0),
            BarangDraft(nama = "Item Negatif", quantity = -1, harga = 10_000.0)
        )

        val subtotal = ValidasiFormValidator.hitungSubtotalBarang(items)

        // (2 * 68.000) + (3 * 19.500) + (0 * 10.000) = 136.000 + 58.500 = 194.500
        assertEquals(194_500.0, subtotal, 0.001)
    }

    /** Memverifikasi perubahan qty dan harga di ValidasiViewModel menghitung ulang total item dan subtotal form. */
    @Test
    fun viewModelUpdateItem_menghitungUlangTotalBarangDanSubtotal() = runTest(testDispatcher) {
        val viewModel = ValidasiViewModel(repository = null)
        val now = 1_700_000_000_000L

        viewModel.initFromDraft(
            draft = StrukDraft(
                kode = "STR-CALC-01",
                tanggal = now - 60_000L,
                totalHarga = 50_000.0,
                keterangan = "Belanja dapur",
                items = listOf(
                    BarangDraft(tempId = "b1", nama = "Gula Pasir", quantity = 1, harga = 16_000.0),
                    BarangDraft(tempId = "b2", nama = "Kopi Bubuk", quantity = 2, harga = 12_000.0)
                )
            ),
            imageUriString = null,
            isManual = true
        )

        viewModel.onUpdateItem(tempId = "b1", quantity = 3, harga = 17_000.0)

        val state = viewModel.uiState.value
        val updatedItem = state.items.first { it.tempId == "b1" }
        assertEquals(3, updatedItem.quantity)
        assertEquals(17_000.0, updatedItem.harga, 0.001)
        assertEquals(51_000.0, updatedItem.totalHarga, 0.001)
        // Subtotal = (3 * 17.000) + (2 * 12.000) = 75.000
        assertEquals(75_000.0, state.validation.subtotalBarang, 0.001)
    }

    /** Memverifikasi pencocokan total harga struk terhadap total daftar barang dan fitur samakan subtotal. */
    @Test
    fun kecocokanTotalDenganDaftarBarang_mendeteksiCocokDanSelisih() = runTest(testDispatcher) {
        val now = 1_700_000_000_000L
        val items = listOf(
            BarangDraft(nama = "Susu UHT", quantity = 2, harga = 18_000.0, totalHarga = 36_000.0),
            BarangDraft(nama = "Roti Tawar", quantity = 1, harga = 14_000.0, totalHarga = 14_000.0)
        )

        val matchResult = ValidasiFormValidator.validate(
            keterangan = "Belanja sarapan",
            totalHargaInput = "50000",
            tanggalMillis = now - 1_000L,
            items = items,
            nowMillis = now
        )
        assertTrue(matchResult.isSubtotalMatch)
        assertEquals(0.0, matchResult.selisihTotal, 0.001)

        val mismatchResult = ValidasiFormValidator.validate(
            keterangan = "Belanja sarapan",
            totalHargaInput = "55000",
            tanggalMillis = now - 1_000L,
            items = items,
            nowMillis = now
        )
        assertFalse(mismatchResult.isSubtotalMatch)
        assertEquals(5_000.0, mismatchResult.selisihTotal, 0.001)

        // Pastikan tombol samakan total di ViewModel menyelaraskan totalHargaInput dengan subtotal barang
        val viewModel = ValidasiViewModel(repository = null)
        viewModel.initFromDraft(
            draft = StrukDraft(
                kode = "STR-MATCH",
                tanggal = now - 1_000L,
                totalHarga = 55_000.0,
                keterangan = "Belanja sarapan",
                items = items
            ),
            imageUriString = null,
            isManual = false
        )
        assertFalse(viewModel.uiState.value.validation.isSubtotalMatch)

        viewModel.onApplySubtotalToTotal()
        assertEquals("50000", viewModel.uiState.value.totalHargaInput)
        assertTrue(viewModel.uiState.value.validation.isSubtotalMatch)
    }

    /** Memverifikasi aturan keterangan wajib diisi (tidak kosong/spasi) dan maksimal 60 karakter. */
    @Test
    fun validasiKeterangan_wajibTerisiDanMaksimal60Karakter() {
        val now = 1_700_000_000_000L
        val items = listOf(BarangDraft(nama = "Air Mineral", quantity = 1, harga = 5_000.0))

        val blankResult = ValidasiFormValidator.validate(
            keterangan = "   ",
            totalHargaInput = "5000",
            tanggalMillis = now - 1_000L,
            items = items,
            nowMillis = now
        )
        assertNotNull(blankResult.keteranganError)
        assertFalse(blankResult.isFormValid)

        val exact60Result = ValidasiFormValidator.validate(
            keterangan = "A".repeat(ValidasiFormValidator.MAX_KETERANGAN_LENGTH),
            totalHargaInput = "5000",
            tanggalMillis = now - 1_000L,
            items = items,
            nowMillis = now
        )
        assertNull(exact60Result.keteranganError)
        assertTrue(exact60Result.isFormValid)

        val over60Result = ValidasiFormValidator.validate(
            keterangan = "A".repeat(ValidasiFormValidator.MAX_KETERANGAN_LENGTH + 1),
            totalHargaInput = "5000",
            tanggalMillis = now - 1_000L,
            items = items,
            nowMillis = now
        )
        assertNotNull(over60Result.keteranganError)
        assertFalse(over60Result.isFormValid)
    }

    /** Memverifikasi aturan total harga wajib bernilai lebih dari 0 (> 0). */
    @Test
    fun validasiTotalHarga_harusLebihDariNol() {
        val now = 1_700_000_000_000L
        val items = listOf(BarangDraft(nama = "Sabun", quantity = 1, harga = 10_000.0))

        val emptyTotal = ValidasiFormValidator.validate("Belanja", "", now - 1_000L, items, now)
        assertNotNull(emptyTotal.totalHargaError)

        val zeroTotal = ValidasiFormValidator.validate("Belanja", "0", now - 1_000L, items, now)
        assertNotNull(zeroTotal.totalHargaError)

        val negativeTotal = ValidasiFormValidator.validate("Belanja", "-5000", now - 1_000L, items, now)
        assertNotNull(negativeTotal.totalHargaError)

        val positiveFormatted = ValidasiFormValidator.validate("Belanja", "Rp 10.000", now - 1_000L, items, now)
        assertNull(positiveFormatted.totalHargaError)
        assertTrue(positiveFormatted.isFormValid)
    }

    /** Memverifikasi aturan tanggal transaksi valid dan tidak berada di masa depan. */
    @Test
    fun validasiTanggal_tidakBolehDiMasaDepanAtauNol() {
        val now = 1_700_000_000_000L
        val items = listOf(BarangDraft(nama = "Teh Celup", quantity = 1, harga = 8_000.0))

        val invalidZero = ValidasiFormValidator.validate("Belanja", "8000", 0L, items, now)
        assertNotNull(invalidZero.tanggalError)
        assertFalse(invalidZero.isFormValid)

        val futureDate = ValidasiFormValidator.validate("Belanja", "8000", now + 60_000L, items, now)
        assertNotNull(futureDate.tanggalError)
        assertFalse(futureDate.isFormValid)

        val currentDate = ValidasiFormValidator.validate("Belanja", "8000", now, items, now)
        assertNull(currentDate.tanggalError)
        assertTrue(currentDate.isFormValid)

        val pastDate = ValidasiFormValidator.validate("Belanja", "8000", now - 86_400_000L, items, now)
        assertNull(pastDate.tanggalError)
        assertTrue(pastDate.isFormValid)
    }
}
