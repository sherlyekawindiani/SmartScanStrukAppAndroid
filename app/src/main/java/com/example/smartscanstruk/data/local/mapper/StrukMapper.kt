package com.example.smartscanstruk.data.local.mapper

import com.example.smartscanstruk.data.local.entity.BarangEntity
import com.example.smartscanstruk.data.local.entity.StrukEntity
import com.example.smartscanstruk.data.local.entity.StrukWithBarang
import com.example.smartscanstruk.data.model.Barang
import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.Struk
import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.model.StrukDraft

/**
 * Utilitas pemetaan antara entitas Room (`data/local`) dan model domain/draft (`data/model`).
 */
internal fun StrukEntity.toDomain(): Struk = Struk(
    id = id,
    kode = kode,
    tanggal = tanggal,
    totalHarga = totalHarga,
    keterangan = keterangan,
    fotoUri = fotoUri,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun Struk.toEntity(): StrukEntity = StrukEntity(
    id = id,
    kode = kode,
    tanggal = tanggal,
    totalHarga = totalHarga,
    keterangan = keterangan.trim().take(StrukDraft.MAX_KETERANGAN_LENGTH),
    fotoUri = fotoUri,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun BarangEntity.toDomain(): Barang = Barang(
    id = id,
    strukId = strukId,
    strukKode = strukKode,
    nama = nama,
    quantity = quantity,
    harga = harga,
    totalHarga = totalHarga,
    createdAt = createdAt
)

internal fun Barang.toEntity(overrideStrukId: Long = strukId): BarangEntity = BarangEntity(
    id = id,
    strukId = overrideStrukId,
    strukKode = strukKode,
    nama = nama,
    quantity = quantity,
    harga = harga,
    totalHarga = totalHarga,
    createdAt = createdAt
)

internal fun StrukWithBarang.toDomain(): StrukDetail = StrukDetail(
    struk = struk.toDomain(),
    items = items.map { it.toDomain() }
)

internal fun StrukDraft.toEntity(timestamp: Long): StrukEntity = StrukEntity(
    kode = kode.trim(),
    tanggal = tanggal,
    totalHarga = totalHarga,
    keterangan = sanitizedKeterangan(),
    fotoUri = fotoUri,
    createdAt = timestamp,
    updatedAt = timestamp
)

internal fun BarangDraft.toEntity(
    strukId: Long,
    strukKode: String,
    timestamp: Long
): BarangEntity = BarangEntity(
    strukId = strukId,
    strukKode = strukKode,
    nama = nama.trim(),
    quantity = quantity,
    harga = harga,
    totalHarga = totalHarga,
    createdAt = timestamp
)
