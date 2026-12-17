package com.example.smartscanstruk.data.model

import java.util.UUID

/**
 * Model sementara untuk satu item barang hasil OCR atau input manual sebelum disimpan ke Room.
 * Menyimpan penanda validasi ([perluDicek], [alasanCek]) agar UI dapat menyorot field yang meragukan.
 */
data class BarangDraft(
    val tempId: String = UUID.randomUUID().toString(),
    val nama: String,
    val quantity: Int = 1,
    val harga: Double = 0.0,
    val totalHarga: Double = quantity * harga,
    val perluDicek: Boolean = false,
    val alasanCek: String? = null
)
