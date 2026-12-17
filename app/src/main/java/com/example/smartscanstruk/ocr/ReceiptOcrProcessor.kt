package com.example.smartscanstruk.ocr

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.example.smartscanstruk.data.model.StrukDraft
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/**
 * Pemroses OCR struk belanja 100% on-device menggunakan Google ML Kit Text Recognition.
 * Bertanggung jawab membaca gambar dari [Uri] secara aman (anti-OutOfMemoryError),
 * menjalankan pengenalan teks lokal, lalu mengurainya menjadi [StrukDraft] melalui [ReceiptTextParser].
 */
class ReceiptOcrProcessor(
    private val parser: ReceiptTextParser = ReceiptTextParser(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    /**
     * Memproses foto struk dari [imageUri] secara bertahap dan melaporkan progres langkah melalui [onStepChanged].
     */
    suspend fun process(
        context: Context,
        imageUri: Uri,
        onStepChanged: (OcrScanStep) -> Unit = {},
        onHighlightsDetected: (imageWidth: Int, imageHeight: Int, boxes: List<OcrHighlightBox>) -> Unit = { _, _, _ -> }
    ): OcrProcessResult = withContext(ioDispatcher) {
        val appContext = context.applicationContext

        // Langkah 1: Membaca dan mengompres gambar dari Uri secara aman
        onStepChanged(OcrScanStep.MEMBACA_GAMBAR)
        val bitmap = try {
            decodeSafeUprightBitmap(appContext, imageUri)
        } catch (_: OutOfMemoryError) {
            return@withContext OcrProcessResult.Failure(
                reason = OcrFailureReason.OUT_OF_MEMORY,
                userMessage = "Ukuran foto terlalu besar untuk diproses perangkat. Coba potret ulang atau pilih gambar lain."
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            return@withContext OcrProcessResult.Failure(
                reason = OcrFailureReason.INVALID_URI,
                userMessage = "Foto struk tidak dapat dibuka. Pastikan file gambar masih tersedia."
            )
        }

        if (bitmap == null) {
            return@withContext OcrProcessResult.Failure(
                reason = OcrFailureReason.INVALID_URI,
                userMessage = "Foto struk tidak valid atau gagal dimuat."
            )
        }

        val imageWidth = bitmap.width
        val imageHeight = bitmap.height
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        try {
            // Langkah 2: Menjalankan pengenalan teks lokal (ML Kit on-device)
            onStepChanged(OcrScanStep.MENGENALI_TEKS)
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val recognizedText = recognizer.process(inputImage).awaitResult()

            val ocrLines = extractOcrLines(recognizedText)
            if (recognizedText.text.isBlank() || ocrLines.isEmpty()) {
                return@withContext OcrProcessResult.Failure(
                    reason = OcrFailureReason.UNREADABLE_TEXT,
                    userMessage = "Teks pada foto belum terbaca. Pastikan struk terlihat jelas, datar, dan cukup cahaya."
                )
            }

            // Tampilkan sorotan awal teks yang ditemukan di layar pemindaian
            onStepChanged(OcrScanStep.DETEKSI_HEADER_TOTAL)
            val initialBoxes = ocrLines.map { line ->
                OcrHighlightBox(
                    left = line.left.toFloat(),
                    top = line.top.toFloat(),
                    right = line.right.toFloat(),
                    bottom = line.bottom.toFloat(),
                    category = HighlightCategory.TEXT
                )
            }
            onHighlightsDetected(imageWidth, imageHeight, initialBoxes)

            // Langkah 3 & 4: Mengurai tanggal, kode, total, daftar barang, dan deteksi keraguan
            onStepChanged(OcrScanStep.DETEKSI_BARANG_SARAN)
            val parsed = parser.parse(
                ocrLines = ocrLines,
                fotoUri = imageUri.toString()
            )

            val classifiedBoxes = ocrLines.map { line ->
                val category = parsed.lineCategories[line] ?: HighlightCategory.TEXT
                OcrHighlightBox(
                    left = line.left.toFloat(),
                    top = line.top.toFloat(),
                    right = line.right.toFloat(),
                    bottom = line.bottom.toFloat(),
                    category = category
                )
            }
            onHighlightsDetected(imageWidth, imageHeight, classifiedBoxes)

            // Jika tidak ada barang, tidak ada total, dan tidak ada angka yang berarti, anggap foto gagal terbaca
            val draft = parsed.draft
            val hasMeaningfulReceiptData = draft.items.isNotEmpty() ||
                draft.totalHarga > 0.0 ||
                draft.kode.isNotBlank()
            if (!hasMeaningfulReceiptData) {
                return@withContext OcrProcessResult.Failure(
                    reason = OcrFailureReason.UNREADABLE_TEXT,
                    userMessage = "Struk belum dapat dikenali dengan baik. Anda dapat mencoba memotret ulang atau mengisi manual."
                )
            }

            onStepChanged(OcrScanStep.SELESAI)
            OcrProcessResult.Success(
                draft = draft,
                rawText = recognizedText.text,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                highlightBoxes = classifiedBoxes
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: OutOfMemoryError) {
            OcrProcessResult.Failure(
                reason = OcrFailureReason.OUT_OF_MEMORY,
                userMessage = "Memori perangkat penuh saat memindai struk. Coba ulangi pemindaian."
            )
        } catch (_: Exception) {
            OcrProcessResult.Failure(
                reason = OcrFailureReason.MLKIT_ERROR,
                userMessage = "Terjadi kendala saat membaca teks struk. Silakan coba lagi atau isi secara manual."
            )
        } finally {
            recognizer.close()
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private fun extractOcrLines(recognizedText: Text): List<OcrTextLine> {
        val lines = mutableListOf<OcrTextLine>()
        for (block in recognizedText.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                if (line.text.isBlank()) continue
                lines.add(
                    OcrTextLine(
                        text = line.text,
                        left = box.left,
                        top = box.top,
                        right = box.right,
                        bottom = box.bottom
                    )
                )
            }
        }
        return lines
    }

    /**
     * Mendekode [Uri] menjadi [Bitmap] berorientasi tegak dengan downsampling (`inSampleSize`)
     * agar aman dari [OutOfMemoryError] pada foto kamera beresolusi tinggi.
     */
    @SuppressLint("ExifInterface")
    private fun decodeSafeUprightBitmap(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver

        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        } ?: return null

        val srcWidth = boundsOptions.outWidth
        val srcHeight = boundsOptions.outHeight
        if (srcWidth <= 0 || srcHeight <= 0) return null

        val exifOrientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        var sampleSize = calculateInSampleSize(srcWidth, srcHeight)
        var decoded: Bitmap? = null

        // Coba decode dengan ARGB_8888; jika memori terbatas, turunkan resolusi & gunakan RGB_565
        for (attempt in 0 until 2) {
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = if (attempt == 0) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
            }
            try {
                decoded = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOptions)
                }
                if (decoded != null) break
            } catch (_: OutOfMemoryError) {
                sampleSize *= 2
            }
        }

        val rawBitmap = decoded ?: return null
        return applyExifOrientation(rawBitmap, exifOrientation)
    }

    private fun calculateInSampleSize(width: Int, height: Int): Int {
        var inSampleSize = 1
        val longestSide = max(width, height)
        while ((longestSide / inSampleSize) > MAX_IMAGE_DIMENSION) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }

        return try {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap && !bitmap.isRecycled) {
                bitmap.recycle()
            }
            rotated
        } catch (_: OutOfMemoryError) {
            bitmap
        }
    }

    private suspend fun <T> Task<T>.awaitResult(): T =
        suspendCancellableCoroutine { continuation ->
            addOnSuccessListener { result ->
                if (continuation.isActive) {
                    continuation.resume(result)
                }
            }
            addOnFailureListener { exception ->
                if (continuation.isActive) {
                    continuation.resumeWithException(exception)
                }
            }
            addOnCanceledListener {
                if (continuation.isActive) {
                    continuation.cancel()
                }
            }
        }

    companion object {
        private const val MAX_IMAGE_DIMENSION = 1600
    }
}
