package com.example.smartscanstruk.ocr

import com.example.smartscanstruk.data.model.StrukDraft

/**
 * Representasi baris teks dari ML Kit dalam koordinat piksel gambar agar mudah diuji di JVM.
 */
data class OcrTextLine(
    val text: String,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerY: Float get() = (top + bottom) / 2f
}

/**
 * Kategori sorotan baris teks pada pratinjau foto struk.
 */
enum class HighlightCategory {
    HEADER_KEY,
    ITEM,
    ITEM_WARNING,
    TOTAL,
    TEXT
}

/**
 * Kotak sorotan baris teks dalam koordinat piksel gambar yang sudah tegak (upright).
 */
data class OcrHighlightBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val category: HighlightCategory
)

/**
 * Tahapan progres pembacaan struk dari 0% hingga 100%.
 */
enum class OcrScanStep(val progress: Int) {
    MEMBACA_GAMBAR(20),
    MENGENALI_TEKS(45),
    DETEKSI_HEADER_TOTAL(70),
    DETEKSI_BARANG_SARAN(90),
    SELESAI(100)
}

/**
 * Alasan kegagalan pemrosesan OCR agar UI dapat menampilkan pesan yang ramah.
 */
enum class OcrFailureReason {
    INVALID_URI,
    OUT_OF_MEMORY,
    UNREADABLE_TEXT,
    MLKIT_ERROR
}

/**
 * Hasil akhir pemrosesan OCR pada satu foto struk.
 */
sealed interface OcrProcessResult {
    data class Success(
        val draft: StrukDraft,
        val rawText: String,
        val imageWidth: Int,
        val imageHeight: Int,
        val highlightBoxes: List<OcrHighlightBox>
    ) : OcrProcessResult

    data class Failure(
        val reason: OcrFailureReason,
        val userMessage: String
    ) : OcrProcessResult
}
