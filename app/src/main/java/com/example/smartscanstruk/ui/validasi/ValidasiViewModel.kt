package com.example.smartscanstruk.ui.validasi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.StrukDraft
import com.example.smartscanstruk.data.repository.StrukRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel untuk layar 'Periksa hasil AI' (ValidasiActivity).
 * Mengelola state form, validasi otomatis, edit/tambah/hapus item barang, dan penyimpanan ke StrukRepository.
 */
class ValidasiViewModel(
    private val repository: StrukRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(ValidasiUIState())
    val uiState: StateFlow<ValidasiUIState> = _uiState.asStateFlow()

    fun initFromDraft(draft: StrukDraft, imageUriString: String?, isManual: Boolean) {
        val initialItems = if (draft.items.isNotEmpty()) {
            draft.items.map { item ->
                val computedTotal = if (item.totalHarga > 0.0) {
                    item.totalHarga
                } else {
                    item.quantity.coerceAtLeast(1) * item.harga.coerceAtLeast(0.0)
                }
                item.copy(totalHarga = computedTotal)
            }
        } else if (isManual) {
            listOf(newEmptyBarangDraft())
        } else {
            emptyList()
        }

        val initialTotalStr = when {
            draft.totalHarga > 0.0 -> ValidasiFormValidator.formatInputRupiah(draft.totalHarga)
            initialItems.isNotEmpty() -> ValidasiFormValidator.formatInputRupiah(
                ValidasiFormValidator.hitungSubtotalBarang(initialItems)
            )
            else -> ""
        }

        val resolvedPhoto = imageUriString ?: draft.fotoUri

        updateAndValidate { current ->
            current.copy(
                kode = draft.kode,
                tanggalMillis = if (draft.tanggal > 0L) draft.tanggal else System.currentTimeMillis(),
                keterangan = draft.keterangan,
                totalHargaInput = initialTotalStr,
                fotoUriString = resolvedPhoto,
                isManual = isManual,
                items = initialItems,
                perluDicekTotal = draft.perluDicekTotal,
                alasanCekTotal = draft.alasanCekTotal,
                isCheckedConfirmed = false,
                isSaving = false,
                savedStrukId = null,
                errorMessage = null,
                infoMessage = null
            )
        }
    }

    fun onKodeChanged(newKode: String) {
        updateAndValidate { it.copy(kode = newKode, errorMessage = null) }
    }

    fun onTanggalSelected(newTanggalMillis: Long) {
        updateAndValidate {
            it.copy(
                tanggalMillis = newTanggalMillis,
                errorMessage = null
            )
        }
    }

    fun onKeteranganChanged(newKeterangan: String) {
        updateAndValidate {
            it.copy(
                keterangan = newKeterangan,
                errorMessage = null
            )
        }
    }

    fun onQuickChipSelected(presetText: String) {
        val clipped = presetText.take(ValidasiFormValidator.MAX_KETERANGAN_LENGTH)
        updateAndValidate {
            it.copy(
                keterangan = clipped,
                errorMessage = null
            )
        }
    }

    fun onTotalHargaChanged(newTotalInput: String) {
        updateAndValidate {
            it.copy(
                totalHargaInput = newTotalInput,
                perluDicekTotal = false,
                alasanCekTotal = null,
                errorMessage = null
            )
        }
    }

    fun onApplySubtotalToTotal() {
        val subtotal = _uiState.value.validation.subtotalBarang
        val formatted = ValidasiFormValidator.formatInputRupiah(subtotal)
        updateAndValidate {
            it.copy(
                totalHargaInput = formatted,
                perluDicekTotal = false,
                alasanCekTotal = null,
                infoMessage = "Total harga disamakan dengan rincian barang",
                errorMessage = null
            )
        }
    }

    fun onAddItem() {
        updateAndValidate { current ->
            current.copy(
                items = current.items + newEmptyBarangDraft(),
                errorMessage = null
            )
        }
    }

    fun onRemoveItem(tempId: String) {
        updateAndValidate { current ->
            current.copy(
                items = current.items.filterNot { it.tempId == tempId },
                errorMessage = null
            )
        }
    }

    fun onUpdateItem(
        tempId: String,
        nama: String? = null,
        quantity: Int? = null,
        harga: Double? = null,
        clearWarning: Boolean = true
    ) {
        updateAndValidate { current ->
            val updatedItems = current.items.map { item ->
                if (item.tempId != tempId) {
                    item
                } else {
                    val nextNama = nama ?: item.nama
                    val nextQty = (quantity ?: item.quantity).coerceAtLeast(0)
                    val nextHarga = (harga ?: item.harga).coerceAtLeast(0.0)
                    val nextTotal = nextQty * nextHarga
                    val nextPerluDicek = if (clearWarning) false else item.perluDicek
                    val nextAlasan = if (clearWarning) null else item.alasanCek

                    item.copy(
                        nama = nextNama,
                        quantity = nextQty,
                        harga = nextHarga,
                        totalHarga = nextTotal,
                        perluDicek = nextPerluDicek,
                        alasanCek = nextAlasan
                    )
                }
            }
            current.copy(items = updatedItems, errorMessage = null)
        }
    }

    fun onCheckedConfirmedChanged(checked: Boolean) {
        _uiState.update { it.copy(isCheckedConfirmed = checked, errorMessage = null) }
    }

    fun consumeMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    /** Menandai bahwa event navigasi setelah simpan sudah ditangani oleh Activity. */
    fun consumeSavedNavigation() {
        _uiState.update { it.copy(savedStrukId = null) }
    }

    fun simpanStruk() {
        val state = _uiState.value
        if (state.isSaving) return

        val revalidated = ValidasiFormValidator.validate(
            keterangan = state.keterangan,
            totalHargaInput = state.totalHargaInput,
            tanggalMillis = state.tanggalMillis,
            items = state.items
        )
        _uiState.update { it.copy(validation = revalidated) }

        if (!state.isCheckedConfirmed) {
            _uiState.update {
                it.copy(errorMessage = "Centang konfirmasi pemeriksaan data terlebih dahulu")
            }
            return
        }

        if (!revalidated.isFormValid) {
            _uiState.update {
                it.copy(errorMessage = "Periksa kembali isian form yang belum valid")
            }
            return
        }

        val repo = repository
        if (repo == null) {
            _uiState.update {
                it.copy(errorMessage = "Repository belum tersedia untuk menyimpan struk")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val finalTotal = ValidasiFormValidator.parseRupiah(state.totalHargaInput) ?: 0.0
                // Kode struk bersifat opsional di form; buat kode otomatis jika kosong agar lolos kontrak repository
                val effectiveKode = state.kode.trim().ifBlank {
                    generateFallbackKode(state.tanggalMillis)
                }
                val normalizedItems: List<BarangDraft> = state.items.map { item ->
                    val qty = item.quantity.coerceAtLeast(1)
                    val harga = item.harga.coerceAtLeast(0.0)
                    item.copy(
                        nama = item.nama.trim(),
                        quantity = qty,
                        harga = harga,
                        totalHarga = qty * harga,
                        perluDicek = false,
                        alasanCek = null
                    )
                }
                val draftToSave = StrukDraft(
                    kode = effectiveKode,
                    tanggal = state.tanggalMillis,
                    totalHarga = finalTotal,
                    keterangan = state.keterangan.trim(),
                    fotoUri = state.fotoUriString,
                    items = normalizedItems,
                    perluDicekTotal = false,
                    alasanCekTotal = null
                )

                val savedId: Long = repo.simpanStruk(draftToSave)
                _uiState.update {
                    it.copy(
                        kode = effectiveKode,
                        isSaving = false,
                        savedStrukId = savedId,
                        infoMessage = "Struk berhasil disimpan"
                    )
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = e.message ?: "Gagal menyimpan data struk"
                    )
                }
            }
        }
    }

    private fun generateFallbackKode(tanggalMillis: Long): String {
        val dateStamp = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
            .format(java.util.Date(tanggalMillis.takeIf { it > 0L } ?: System.currentTimeMillis()))
        val timeSuffix = (System.currentTimeMillis() % 100_000L).toString().padStart(5, '0')
        return "STR-$dateStamp-$timeSuffix"
    }

    private inline fun updateAndValidate(transform: (ValidasiUIState) -> ValidasiUIState) {
        _uiState.update { current ->
            val next = transform(current)
            val result = ValidasiFormValidator.validate(
                keterangan = next.keterangan,
                totalHargaInput = next.totalHargaInput,
                tanggalMillis = next.tanggalMillis,
                items = next.items
            )
            next.copy(validation = result)
        }
    }

    companion object {
        fun provideFactory(repository: StrukRepository?): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ValidasiViewModel(repository) as T
                }
            }
    }
}