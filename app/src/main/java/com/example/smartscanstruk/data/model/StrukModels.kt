package com.example.smartscanstruk.data.model

/**
 * Model domain untuk data struk yang telah tersimpan.
 * Terlepas dari anotasi Room/Retrofit sehingga ViewModel dan UI tetap modular untuk migrasi UAS.
 */
data class Struk(
    val id: Long,
    val kode: String,
    val tanggal: Long,
    val totalHarga: Double,
    val keterangan: String,
    val fotoUri: String?,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Model domain untuk satu item barang yang terhubung dengan [Struk].
 */
data class Barang(
    val id: Long,
    val strukId: Long,
    val strukKode: String,
    val nama: String,
    val quantity: Int,
    val harga: Double,
    val totalHarga: Double,
    val createdAt: Long
)

/**
 * Agregat struk beserta daftar barangnya.
 * Digunakan untuk tampilan detail, rekap, serta snapshot fitur Undo saat menghapus struk.
 */
data class StrukDetail(
    val struk: Struk,
    val items: List<Barang>
)
