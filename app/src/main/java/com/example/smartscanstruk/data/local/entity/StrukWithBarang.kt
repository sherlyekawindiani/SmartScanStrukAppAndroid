package com.example.smartscanstruk.data.local.entity

import androidx.room.Embedded
import androidx.room.Relation

/**
 * POJO relasi one-to-many antara [StrukEntity] dan daftar [BarangEntity].
 */
data class StrukWithBarang(
    @Embedded
    val struk: StrukEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "strukId"
    )
    val items: List<BarangEntity>
)
