package com.example.smartscanstruk.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Entitas tabel `struk` pada SQLite Room.
 * Kolom `keterangan` dibatasi maksimal 60 karakter pada lapisan validasi model/repository.
 */
@Entity(
    tableName = "struk",
    indices = [
        Index(value = ["kode"]),
        Index(value = ["tanggal"])
    ]
)
data class StrukEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val kode: String,
    val tanggal: Long,
    val totalHarga: Double,
    val keterangan: String,
    val fotoUri: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)
