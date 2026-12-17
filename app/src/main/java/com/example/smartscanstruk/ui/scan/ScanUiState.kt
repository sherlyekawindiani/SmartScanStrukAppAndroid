package com.example.smartscanstruk.ui.scan

import android.net.Uri
import com.example.smartscanstruk.data.model.StrukDraft
import com.example.smartscanstruk.ocr.OcrHighlightBox
import com.example.smartscanstruk.ocr.OcrScanStep

/**
 * Representasi state UI untuk Layar 3 ('Membaca struk').
 */
data class ScanUiState(
    val progress: Int = 0,
    val currentStep: OcrScanStep? = null,
    val isScanning: Boolean = false,
    val isCompleted: Boolean = false,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val highlightBoxes: List<OcrHighlightBox> = emptyList(),
    val errorMessage: String? = null
) {
    val isError: Boolean get() = errorMessage != null
}

/**
 * Event navigasi satu kali dari [ScanViewModel] ke [ScanActivity].
 */
sealed interface ScanNavigationEvent {
    data class OpenValidasiWithDraft(
        val draft: StrukDraft,
        val imageUri: Uri
    ) : ScanNavigationEvent
}
