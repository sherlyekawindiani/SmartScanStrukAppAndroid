package com.example.smartscanstruk.ui.scan

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.load
import com.example.smartscanstruk.R
import com.example.smartscanstruk.databinding.ActivityScanBinding
import com.example.smartscanstruk.ocr.OcrScanStep
import com.example.smartscanstruk.ui.validasi.ValidasiActivity
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.launch

/**
 * Layar 3: 'Membaca struk'.
 * Menampilkan pratinjau foto struk dengan bingkai pemindaian, overlay sorotan baris teks,
 * indikator progres bertahap 0% - 100%, serta opsi 'Coba Lagi' atau 'Isi Manual' jika gagal.
 */
class ScanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScanBinding
    private var imageUri: Uri? = null
    private var hasNavigatedToValidasi = false
    private var lastLoggedStep: OcrScanStep? = null
    private var lastLoggedError: String? = null

    private val viewModel: ScanViewModel by viewModels {
        ScanViewModel.factory(application)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        imageUri = IntentCompat.getParcelableExtra(intent, EXTRA_IMAGE_URI, Uri::class.java)
            ?: intent.data

        applyWindowInsets()
        setupPreview()
        setupActions()
        observeViewModel()

        val reducedMotion = binding.scanOverlayView.isReducedMotionEnabled()
        Log.d(TAG, "startScan: imageUri=$imageUri, reducedMotion=$reducedMotion")
        viewModel.startInitialScanIfNeeded(
            imageUri = imageUri,
            reducedMotion = reducedMotion
        )
    }

    private fun applyWindowInsets() {
        val initialHeaderTop = binding.layoutScanHeader.paddingTop
        val initialRootBottom = binding.scanRoot.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.scanRoot) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.layoutScanHeader.updatePadding(top = initialHeaderTop + systemBars.top)
            binding.scanRoot.updatePadding(bottom = initialRootBottom + systemBars.bottom)
            insets
        }
    }

    private fun setupPreview() {
        val uri = imageUri
        if (uri != null) {
            binding.ivReceiptPreview.load(uri) {
                crossfade(!binding.scanOverlayView.isReducedMotionEnabled())
            }
        }
    }

    private fun setupActions() {
        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.btnCobaLagi.setOnClickListener {
            Log.d(TAG, "retryScan: mengulang pemindaian OCR uri=$imageUri")
            lastLoggedStep = null
            lastLoggedError = null
            viewModel.retryScan(
                imageUri = imageUri,
                reducedMotion = binding.scanOverlayView.isReducedMotionEnabled()
            )
        }

        binding.btnIsiManual.setOnClickListener {
            if (!hasNavigatedToValidasi) {
                hasNavigatedToValidasi = true
                Log.d(TAG, "fallbackManual: beralih ke ValidasiActivity manual")
                startActivity(ValidasiActivity.createManualIntent(this))
                finish()
            }
        }
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        renderUiState(state)
                    }
                }
                launch {
                    viewModel.navigationEvents.collect { event ->
                        when (event) {
                            is ScanNavigationEvent.OpenValidasiWithDraft -> {
                                if (!hasNavigatedToValidasi) {
                                    hasNavigatedToValidasi = true
                                    Log.i(
                                        TAG,
                                        "ocrSuccess: kode=${event.draft.kode}, total=${event.draft.totalHarga}, items=${event.draft.items.size}, perluDicek=${event.draft.adaBagianPerluDicek}"
                                    )
                                    startActivity(
                                        ValidasiActivity.createOcrResultIntent(
                                            context = this@ScanActivity,
                                            draft = event.draft,
                                            imageUri = event.imageUri
                                        )
                                    )
                                    finish()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun renderUiState(state: ScanUiState) {
        val reducedMotion = binding.scanOverlayView.isReducedMotionEnabled()

        binding.layoutProgressState.isVisible = !state.isError
        binding.layoutErrorState.isVisible = state.isError

        binding.scanOverlayView.setHighlights(
            imageWidth = state.imageWidth,
            imageHeight = state.imageHeight,
            boxes = state.highlightBoxes
        )
        binding.scanOverlayView.setScanningState(
            scanning = state.isScanning,
            hasError = state.isError
        )

        updatePreviewBadge(state)

        if (state.isError) {
            if (state.errorMessage != lastLoggedError) {
                lastLoggedError = state.errorMessage
                Log.e(TAG, "ocrFailed: message=${state.errorMessage}")
            }
            binding.tvErrorMessage.text = state.errorMessage
            return
        }

        if (state.currentStep != null && state.currentStep != lastLoggedStep) {
            lastLoggedStep = state.currentStep
            Log.i(
                TAG,
                "ocrProgress: step=${state.currentStep}, progress=${state.progress}%, highlights=${state.highlightBoxes.size}"
            )
        }

        binding.progressOcr.setProgressCompat(state.progress, !reducedMotion)
        binding.tvProgressPercent.text = getString(R.string.scan_percent_format, state.progress)
        binding.tvStepLabel.text = resolveStepLabel(state.currentStep)

        if (state.isCompleted) {
            binding.ivProgressIcon.setImageResource(R.drawable.ic_check_circle_24)
            binding.ivProgressIcon.imageTintList = ColorStateList.valueOf(
                MaterialColors.getColor(
                    binding.ivProgressIcon,
                    R.attr.colorSuccess,
                    ContextCompat.getColor(this, R.color.color_success)
                )
            )
        } else {
            binding.ivProgressIcon.setImageResource(R.drawable.ic_scan_24)
            binding.ivProgressIcon.imageTintList = ColorStateList.valueOf(
                MaterialColors.getColor(
                    binding.ivProgressIcon,
                    androidx.appcompat.R.attr.colorPrimary,
                    ContextCompat.getColor(this, R.color.color_primary)
                )
            )
        }

        updateStageIndicators(state.progress)
    }

    private fun updatePreviewBadge(state: ScanUiState) {
        val (labelRes, bgAttr, fgAttr, fallbackBg, fallbackFg) = when {
            state.isError -> BadgeColors(
                R.string.scan_badge_failed,
                com.google.android.material.R.attr.colorErrorContainer,
                com.google.android.material.R.attr.colorOnErrorContainer,
                R.color.color_error_container,
                R.color.color_on_error_container
            )
            state.highlightBoxes.isNotEmpty() -> BadgeColors(
                R.string.scan_badge_detected,
                R.attr.colorAccentGoldContainer,
                R.attr.colorOnAccentGold,
                R.color.color_accent_gold_container,
                R.color.color_on_accent_gold
            )
            else -> BadgeColors(
                R.string.scan_badge_scanning,
                com.google.android.material.R.attr.colorPrimaryContainer,
                com.google.android.material.R.attr.colorOnPrimaryContainer,
                R.color.color_primary_container,
                R.color.color_on_primary_container
            )
        }

        binding.tvPreviewBadge.setText(labelRes)
        binding.tvPreviewBadge.backgroundTintList = ColorStateList.valueOf(
            MaterialColors.getColor(
                binding.tvPreviewBadge,
                bgAttr,
                ContextCompat.getColor(this, fallbackBg)
            )
        )
        binding.tvPreviewBadge.setTextColor(
            MaterialColors.getColor(
                binding.tvPreviewBadge,
                fgAttr,
                ContextCompat.getColor(this, fallbackFg)
            )
        )
    }

    private fun resolveStepLabel(step: OcrScanStep?): String = when (step) {
        null -> getString(R.string.scan_step_prepare)
        OcrScanStep.MEMBACA_GAMBAR -> getString(R.string.scan_step_read_image)
        OcrScanStep.MENGENALI_TEKS -> getString(R.string.scan_step_recognize_text)
        OcrScanStep.DETEKSI_HEADER_TOTAL -> getString(R.string.scan_step_detect_header)
        OcrScanStep.DETEKSI_BARANG_SARAN -> getString(R.string.scan_step_detect_items)
        OcrScanStep.SELESAI -> getString(R.string.scan_step_done)
    }

    private fun updateStageIndicators(progress: Int) {
        applyStageStyle(binding.tvStageImage, progress >= OcrScanStep.MEMBACA_GAMBAR.progress)
        applyStageStyle(binding.tvStageText, progress >= OcrScanStep.MENGENALI_TEKS.progress)
        applyStageStyle(binding.tvStageHeader, progress >= OcrScanStep.DETEKSI_HEADER_TOTAL.progress)
        applyStageStyle(binding.tvStageItems, progress >= OcrScanStep.DETEKSI_BARANG_SARAN.progress)
    }

    private fun applyStageStyle(view: TextView, isReached: Boolean) {
        val activeColor = MaterialColors.getColor(
            view,
            androidx.appcompat.R.attr.colorPrimary,
            ContextCompat.getColor(this, R.color.color_primary)
        )
        val inactiveColor = MaterialColors.getColor(
            view,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            ContextCompat.getColor(this, R.color.color_on_surface_variant)
        )
        view.setTextColor(if (isReached) activeColor else inactiveColor)
        view.setTypeface(null, if (isReached) Typeface.BOLD else Typeface.NORMAL)
    }

    private data class BadgeColors(
        val labelRes: Int,
        val bgAttr: Int,
        val fgAttr: Int,
        val fallbackBg: Int,
        val fallbackFg: Int
    )

    companion object {
        private const val TAG = "SmartScan_Scan"
        const val EXTRA_IMAGE_URI = "extra_image_uri"

        fun createIntent(context: Context, imageUri: Uri): Intent =
            Intent(context, ScanActivity::class.java).apply {
                data = imageUri
                putExtra(EXTRA_IMAGE_URI, imageUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
    }
}
