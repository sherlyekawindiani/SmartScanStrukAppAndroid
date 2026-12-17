package com.example.smartscanstruk.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.smartscanstruk.data.model.Barang
import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.model.StrukDraft
import com.example.smartscanstruk.data.repository.StrukRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State tampilan untuk Layar 6 ('Ubah struk').
 * Memisahkan field yang dapat diubah (`tanggalMillis`, `keterangan`) dan field terkunci (`kode`, `totalHarga`, `fotoUri`, `items`).
 */
data class EditUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isNotFound: Boolean = false,
    val strukId: Long = -1L,
    val kode: String = "",
    val totalHarga: Double = 0.0,
    val fotoUri: String? = null,
    val items: List<Barang> = emptyList(),
    val tanggalMillis: Long = 0L,
    val keterangan: String = "",
    val tanggalError: String? = null,
    val keteranganError: String? = null
)

/**
 * Event sekali jalan dari [EditViewModel] ke [EditActivity].
 */
sealed interface EditUiEvent {
    data class SaveSuccess(val strukId: Long) : EditUiEvent
    data class ShowError(val message: String) : EditUiEvent
}

/**
 * ViewModel untuk penyuntingan terbatas struk (hanya tanggal, keterangan, dan updatedAt).
 */
class EditViewModel(
    private val repository: StrukRepository,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditUiState())
    val uiState: StateFlow<EditUiState> = _uiState.asStateFlow()

    private val _events = Channel<EditUiEvent>(Channel.BUFFERED)
    val events: Flow<EditUiEvent> = _events.receiveAsFlow()

    private var hasInitialized = false

    fun loadInitial(strukId: Long, fallbackKode: String) {
        if (hasInitialized) return
        hasInitialized = true

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, isNotFound = false) }
            val detail = resolveStrukDetail(strukId, fallbackKode.trim())
            if (detail == null) {
                _uiState.update {
                    it.copy(isLoading = false, isNotFound = true)
                }
                return@launch
            }

            val struk = detail.struk
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isNotFound = false,
                    strukId = struk.id,
                    kode = struk.kode,
                    totalHarga = struk.totalHarga,
                    fotoUri = struk.fotoUri,
                    items = detail.items,
                    tanggalMillis = struk.tanggal,
                    keterangan = struk.keterangan.take(StrukDraft.MAX_KETERANGAN_LENGTH)
                )
            }
        }
    }

    fun onTanggalSelected(millis: Long) {
        val now = clock()
        val error = if (millis <= 0L || millis > now) {
            "Tanggal transaksi tidak valid atau melebihi hari ini"
        } else {
            null
        }
        _uiState.update {
            it.copy(
                tanggalMillis = millis,
                tanggalError = error
            )
        }
    }

    fun onKeteranganChanged(rawText: String) {
        val truncated = rawText.take(StrukDraft.MAX_KETERANGAN_LENGTH)
        _uiState.update {
            it.copy(
                keterangan = truncated,
                keteranganError = if (truncated.trim().isNotEmpty()) null else it.keteranganError
            )
        }
    }

    fun onQuickChipSelected(suggestion: String) {
        val truncated = suggestion.trim().take(StrukDraft.MAX_KETERANGAN_LENGTH)
        _uiState.update {
            it.copy(
                keterangan = truncated,
                keteranganError = null
            )
        }
    }

    fun simpanPerubahan() {
        val current = _uiState.value
        if (current.isLoading || current.isSaving || current.isNotFound || current.strukId <= 0L) {
            return
        }

        val now = clock()
        val trimmedKeterangan = current.keterangan.trim()
        val keteranganError = when {
            trimmedKeterangan.isEmpty() -> "Keterangan wajib diisi"
            trimmedKeterangan.length > StrukDraft.MAX_KETERANGAN_LENGTH ->
                "Keterangan maksimal ${StrukDraft.MAX_KETERANGAN_LENGTH} karakter"
            else -> null
        }

        val tanggalError = if (current.tanggalMillis <= 0L || current.tanggalMillis > now) {
            "Tanggal transaksi tidak valid atau melebihi hari ini"
        } else {
            null
        }

        if (keteranganError != null || tanggalError != null) {
            _uiState.update {
                it.copy(
                    keteranganError = keteranganError,
                    tanggalError = tanggalError
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                repository.updateTerbatas(
                    strukId = current.strukId,
                    tanggal = current.tanggalMillis,
                    keterangan = trimmedKeterangan,
                    updatedAt = now
                )
            }.onSuccess { updated ->
                if (updated) {
                    _events.send(EditUiEvent.SaveSuccess(current.strukId))
                } else {
                    _uiState.update { it.copy(isSaving = false) }
                    _events.send(EditUiEvent.ShowError("Data struk tidak ditemukan"))
                }
            }.onFailure {
                _uiState.update { it.copy(isSaving = false) }
                _events.send(EditUiEvent.ShowError("Gagal menyimpan perubahan struk"))
            }
        }
    }

    private suspend fun resolveStrukDetail(strukId: Long, fallbackKode: String): StrukDetail? {
        if (strukId > 0L) {
            repository.getStrukById(strukId)?.let { return it }
        }
        if (fallbackKode.isBlank()) return null

        return runCatching {
            repository.observeAllStruk().first().firstOrNull {
                it.struk.kode.equals(fallbackKode, ignoreCase = true)
            }
        }.getOrNull()
    }

    companion object {
        fun factory(repository: StrukRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(EditViewModel::class.java)) {
                        return EditViewModel(repository) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}
