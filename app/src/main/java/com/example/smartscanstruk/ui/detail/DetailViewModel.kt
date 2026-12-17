package com.example.smartscanstruk.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.repository.StrukRepository
import kotlinx.coroutines.Job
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
 * State tampilan untuk Layar 5 ('Detail struk').
 */
data class DetailUiState(
    val isLoading: Boolean = true,
    val isDeleting: Boolean = false,
    val isNotFound: Boolean = false,
    val detail: StrukDetail? = null
)

/**
 * Event sekali jalan dari [DetailViewModel] ke [DetailActivity].
 */
sealed interface DetailUiEvent {
    data class DeletedSuccessfully(val deletedFotoUri: String?) : DetailUiEvent
    data class ShowError(val message: String) : DetailUiEvent
}

/**
 * ViewModel untuk memuat detail struk, memuat ulang setelah penyuntingan, dan menangani penghapusan.
 */
class DetailViewModel(
    private val repository: StrukRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private val _events = Channel<DetailUiEvent>(Channel.BUFFERED)
    val events: Flow<DetailUiEvent> = _events.receiveAsFlow()

    private var activeStrukId: Long = -1L
    private var activeKode: String = ""
    private var observeJob: Job? = null
    private var isDeletionCompleted = false

    fun loadInitial(strukId: Long, kode: String) {
        if (activeStrukId == strukId && activeKode == kode && observeJob != null) {
            return
        }
        activeStrukId = strukId
        activeKode = kode.trim()
        loadAndObserve()
    }

    /**
     * Memuat ulang data struk secara eksplisit (misalnya setelah EditActivity mengembalikan RESULT_OK).
     */
    fun reload() {
        val currentId = _uiState.value.detail?.struk?.id ?: activeStrukId
        if (currentId > 0L) {
            activeStrukId = currentId
            viewModelScope.launch {
                runCatching {
                    repository.getStrukById(currentId)
                }.onSuccess { freshDetail ->
                    if (isDeletionCompleted) return@onSuccess
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            isNotFound = freshDetail == null,
                            detail = freshDetail
                        )
                    }
                }
            }
        } else {
            loadAndObserve()
        }
    }

    fun hapusStruk() {
        val targetId = _uiState.value.detail?.struk?.id ?: activeStrukId
        if (targetId <= 0L || _uiState.value.isDeleting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isDeleting = true) }
            runCatching {
                repository.hapusStruk(targetId)
            }.onSuccess { deletedSnapshot ->
                if (deletedSnapshot != null) {
                    isDeletionCompleted = true
                    observeJob?.cancel()
                    _events.send(DetailUiEvent.DeletedSuccessfully(deletedSnapshot.struk.fotoUri))
                } else {
                    _uiState.update { it.copy(isDeleting = false) }
                    _events.send(DetailUiEvent.ShowError("Data struk tidak ditemukan"))
                }
            }.onFailure {
                _uiState.update { it.copy(isDeleting = false) }
                _events.send(DetailUiEvent.ShowError("Gagal menghapus struk"))
            }
        }
    }

    private fun loadAndObserve() {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, isNotFound = false) }

            val resolvedId = resolveStrukId()
            if (resolvedId <= 0L) {
                _uiState.update {
                    it.copy(isLoading = false, isNotFound = true, detail = null)
                }
                return@launch
            }

            activeStrukId = resolvedId
            repository.observeStrukById(resolvedId).collect { detail ->
                if (isDeletionCompleted) return@collect
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isNotFound = detail == null,
                        detail = detail
                    )
                }
            }
        }
    }

    private suspend fun resolveStrukId(): Long {
        if (activeStrukId > 0L) return activeStrukId
        if (activeKode.isBlank()) return -1L

        val matched = runCatching {
            repository.observeAllStruk().first().firstOrNull {
                it.struk.kode.equals(activeKode, ignoreCase = true)
            }
        }.getOrNull()
        return matched?.struk?.id ?: -1L
    }

    companion object {
        fun factory(repository: StrukRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(DetailViewModel::class.java)) {
                        return DetailViewModel(repository) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}
