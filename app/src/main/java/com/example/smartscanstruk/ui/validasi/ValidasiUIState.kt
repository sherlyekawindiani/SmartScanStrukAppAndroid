package com.example.smartscanstruk.ui.validasi

import com.example.smartscanstruk.data.model.BarangDraft
import java.util.UUID

/**
 * Representasi status layar 'Periksa hasil AI' (ValidasiActivity).
 */
data class ValidasiUIState(
    val kode: String = "",
    val tanggalMillis: Long = System.currentTimeMillis(),
    val keterangan: String = "",
    val totalHargaInput: String = "",
    val fotoUriString: String? = null,
    val isManual: Boolean = false,
    val items: List<BarangDraft> = emptyList(),
    val perluDicekTotal: Boolean = false,
    val alasanCekTotal: String? = null,
    val isCheckedConfirmed: Boolean = false,
    val isSaving: Boolean = false,
    val savedStrukId: Long? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val validation: ValidasiFormResult = ValidasiFormResult()
) {
    val canSave: Boolean
        get() = isCheckedConfirmed && validation.isFormValid && !isSaving

    val verifiedFieldCount: Int
        get() {
            var count = 0
            if (tanggalMillis > 0L && validation.tanggalError == null) count++
            if (keterangan.isNotBlank() && validation.keteranganError == null) count++
            val parsedTotal = ValidasiFormValidator.parseRupiah(totalHargaInput)
            if (parsedTotal != null && parsedTotal > 0.0 && validation.totalHargaError == null) count++
            if (items.any { it.nama.isNotBlank() && it.quantity > 0 }) count++
            return count
        }

    val totalFieldCount: Int = 4

    val warningCount: Int
        get() {
            val itemWarnings = items.count { it.perluDicek }
            val totalWarning = if (perluDicekTotal) 1 else 0
            return itemWarnings + totalWarning
        }
}

/**
 * Hasil evaluasi aturan validasi form struk dan rincian barang.
 */
data class ValidasiFormResult(
    val keteranganError: String? = null,
    val totalHargaError: String? = null,
    val tanggalError: String? = null,
    val itemsError: String? = null,
    val subtotalBarang: Double = 0.0,
    val totalHargaTerbaca: Double = 0.0,
    val selisihTotal: Double = 0.0,
    val isSubtotalMatch: Boolean = true
) {
    val isFormValid: Boolean
        get() = keteranganError == null &&
                totalHargaError == null &&
                tanggalError == null &&
                itemsError == null
}

fun newEmptyBarangDraft(nama: String = "", quantity: Int = 1, harga: Double = 0.0): BarangDraft {
    val safeQty = quantity.coerceAtLeast(1)
    val safeHarga = harga.coerceAtLeast(0.0)
    return BarangDraft(
        tempId = UUID.randomUUID().toString(),
        nama = nama,
        quantity = safeQty,
        harga = safeHarga,
        totalHarga = safeQty * safeHarga,
        perluDicek = false,
        alasanCek = null
    )
}