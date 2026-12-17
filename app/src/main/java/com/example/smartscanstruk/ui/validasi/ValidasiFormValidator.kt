package com.example.smartscanstruk.ui.validasi

import com.example.smartscanstruk.data.model.BarangDraft
import kotlin.math.abs

/**
 * Validator aturan bisnis untuk form validasi struk sebelum disimpan ke repository.
 */
object ValidasiFormValidator {

    const val MAX_KETERANGAN_LENGTH = 60
    private const val TOLERANCE_RUPIAH = 0.5

    fun hitungSubtotalBarang(items: List<BarangDraft>): Double {
        return items.sumOf { item ->
            val qty = item.quantity.coerceAtLeast(0)
            val harga = item.harga.coerceAtLeast(0.0)
            qty * harga
        }
    }

    fun parseRupiah(rawInput: String): Double? {
        val cleaned = rawInput
            .replace("Rp", "", ignoreCase = true)
            .replace(".", "")
            .replace(",", ".")
            .replace("\\s".toRegex(), "")
            .trim()
        if (cleaned.isEmpty()) return null
        return cleaned.toDoubleOrNull()
    }

    fun formatInputRupiah(amount: Double): String {
        if (amount <= 0.0) return ""
        return amount.toLong().toString()
    }

    fun validate(
        keterangan: String,
        totalHargaInput: String,
        tanggalMillis: Long,
        items: List<BarangDraft>,
        nowMillis: Long = System.currentTimeMillis()
    ): ValidasiFormResult {
        val trimmedKeterangan = keterangan.trim()
        val keteranganError = when {
            trimmedKeterangan.isEmpty() -> "Keterangan wajib diisi"
            trimmedKeterangan.length > MAX_KETERANGAN_LENGTH ->
                "Keterangan maksimal $MAX_KETERANGAN_LENGTH karakter (${trimmedKeterangan.length}/$MAX_KETERANGAN_LENGTH)"
            else -> null
        }

        val parsedTotal = parseRupiah(totalHargaInput)
        val totalHargaError = when {
            parsedTotal == null -> "Total harga wajib diisi"
            parsedTotal <= 0.0 -> "Total harga harus lebih dari 0"
            else -> null
        }

        val tanggalError = when {
            tanggalMillis <= 0L -> "Tanggal transaksi tidak valid"
            tanggalMillis > nowMillis -> "Tanggal transaksi tidak boleh di masa depan"
            else -> null
        }

        val hasInvalidItem = items.any { barang ->
            barang.nama.isBlank() || barang.quantity <= 0 || barang.harga < 0.0
        }
        val itemsError = when {
            items.isEmpty() -> "Tambahkan minimal 1 barang"
            hasInvalidItem -> "Lengkapi nama barang dan pastikan jumlah > 0"
            else -> null
        }

        val subtotal = hitungSubtotalBarang(items)
        val totalAcuan = parsedTotal ?: 0.0
        val selisih = totalAcuan - subtotal
        val isMatch = abs(selisih) <= TOLERANCE_RUPIAH

        return ValidasiFormResult(
            keteranganError = keteranganError,
            totalHargaError = totalHargaError,
            tanggalError = tanggalError,
            itemsError = itemsError,
            subtotalBarang = subtotal,
            totalHargaTerbaca = totalAcuan,
            selisihTotal = selisih,
            isSubtotalMatch = isMatch
        )
    }
}