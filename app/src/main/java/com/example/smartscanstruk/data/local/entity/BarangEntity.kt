package com.example.smartscanstruk.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Entitas tabel `barang` pada SQLite Room.
 * Terhubung ke `struk.id` dengan aturan ON DELETE CASCADE agar seluruh item ikut terhapus saat struk dihapus.
 */
@Entity(
    tableName = "barang",
    foreignKeys = [
        ForeignKey(
            entity = StrukEntity::class,
            parentColumns = ["id"],
            childColumns = ["strukId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["strukId"]),
        Index(value = ["strukKode"])
    ]
)
data class BarangEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val strukId: Long,
    val strukKode: String,
    val nama: String,
    val quantity: Int,
    val harga: Double,
    val totalHarga: Double,
    val createdAt: Long
)
