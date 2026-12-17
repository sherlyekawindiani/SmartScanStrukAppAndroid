package com.example.smartscanstruk.ui.scan

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.smartscanstruk.R
import com.example.smartscanstruk.ocr.OcrProcessResult
import com.example.smartscanstruk.ocr.OcrScanStep
import com.example.smartscanstruk.ocr.ReceiptOcrProcessor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel Layar 3 ('Membaca struk') yang mengorkestrasi pemrosesan OCR lokal
 * serta memancarkan progres bertahap 0% - 100%, sorotan baris teks, dan event navigasi.
 */
class ScanViewModel(
    private val application: Application,
    private val ocrProcessor: ReceiptOcrProcessor = ReceiptOcrProcessor()
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScanUiState())
    val uiState: StateFlow<ScanUiState> = _uiState.asStateFlow()

    private val _navigationEvents = MutableSharedFlow<ScanNavigationEvent>(extraBufferCapacity = 1)
    val navigationEvents: SharedFlow<ScanNavigationEvent> = _navigationEvents.asSharedFlow()

    private var scanJob: Job? = null
    private var hasStartedInitialScan = false

    fun startInitialScanIfNeeded(imageUri: Uri?, reducedMotion: Boolean) {
        if (hasStartedInitialScan) return
        hasStartedInitialScan = true
        runScan(imageUri, reducedMotion)
    }

    fun retryScan(imageUri: Uri?, reducedMotion: Boolean) {
        runScan(imageUri, reducedMotion)
    }

    private fun runScan(imageUri: Uri?, reducedMotion: Boolean) {
        scanJob?.cancel()

        if (imageUri == null) {
            _uiState.value = ScanUiState(
                progress = 0,
                isScanning = false,
                errorMessage = application.getString(R.string.scan_error_missing_uri)
            )
            return
        }

        _uiState.value = ScanUiState(
            progress = 0,
            currentStep = null,
            isScanning = true,
            isCompleted = false,
            highlightBoxes = emptyList(),
            errorMessage = null
        )

        scanJob = viewModelScope.launch {
            val result = ocrProcessor.process(
                context = application,
                imageUri = imageUri,
                onStepChanged = { step ->
                    _uiState.update { state ->
                        state.copy(
                            progress = step.progress,
                            currentStep = step,
                            isScanning = step != OcrScanStep.SELESAI
                        )
                    }
                },
                onHighlightsDetected = { imgW, imgH, boxes ->
                    _uiState.update { state ->
                        state.copy(
                            imageWidth = imgW,
                            imageHeight = imgH,
                            highlightBoxes = boxes
                        )
                    }
                }
            )

            when (result) {
                is OcrProcessResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            progress = OcrScanStep.SELESAI.progress,
                            currentStep = OcrScanStep.SELESAI,
                            isScanning = false,
                            isCompleted = true,
                            imageWidth = result.imageWidth,
                            imageHeight = result.imageHeight,
                            highlightBoxes = result.highlightBoxes,
                            errorMessage = null
                        )
                    }
                    // Beri jeda singkat agar pengguna sempat melihat 100% dan sorotan teks sebelum pindah layar
                    if (!reducedMotion) {
                        delay(350L)
                    }
                    _navigationEvents.emit(
                        ScanNavigationEvent.OpenValidasiWithDraft(
                            draft = result.draft,
                            imageUri = imageUri
                        )
                    )
                }

                is OcrProcessResult.Failure -> {
                    _uiState.update { state ->
                        state.copy(
                            isScanning = false,
                            isCompleted = false,
                            errorMessage = result.userMessage
                        )
                    }
                }
            }
        }
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ScanViewModel(application = application) as T
                }
            }
    }
}
