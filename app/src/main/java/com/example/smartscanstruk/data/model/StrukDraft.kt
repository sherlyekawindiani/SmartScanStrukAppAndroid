package com.example.smartscanstruk.data.model

/**
 * Model sementara untuk satu struk belanja beserta daftar barangnya sebelum disimpan ke database.
 * Struktur ini terpisah dari Entity Room agar mudah digunakan oleh parser OCR maupun layer REST API nanti.
 */
data class StrukDraft(
    val kode: String,
    val tanggal: Long,
    val totalHarga: Double,
    val keterangan: String = "",
    val fotoUri: String? = null,
    val items: List<BarangDraft> = emptyList(),
    val perluDicekTotal: Boolean = false,
    val alasanCekTotal: String? = null
) {
    /** Mengembalikan true jika total struk atau salah satu item barang perlu diperiksa ulang oleh pengguna. */
    val adaBagianPerluDicek: Boolean
        get() = perluDicekTotal || items.any { it.perluDicek }

    /** Memastikan keterangan selalu bersih dan memenuhi batas maksimal 60 karakter. */
    fun sanitizedKeterangan(): String =
        keterangan.trim().take(MAX_KETERANGAN_LENGTH)

    companion object {
        const val MAX_KETERANGAN_LENGTH = 60
    }
}
