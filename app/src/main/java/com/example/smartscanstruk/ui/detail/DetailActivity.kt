package com.example.smartscanstruk.ui.detail

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.example.smartscanstruk.R
import com.example.smartscanstruk.SmartScanApplication
import com.example.smartscanstruk.data.local.AppDatabase
import com.example.smartscanstruk.data.model.Barang
import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.repository.LocalStrukRepository
import com.example.smartscanstruk.data.repository.StrukRepository
import com.example.smartscanstruk.databinding.ActivityDetailBinding
import com.example.smartscanstruk.ui.edit.EditActivity
import com.example.smartscanstruk.ui.main.CurrencyFormatter
import com.example.smartscanstruk.ui.main.MainActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Layar 5: 'Detail struk'.
 * Menampilkan kartu ringkasan atas, pratinjau foto lampiran dengan zoom layar penuh,
 * rincian daftar barang, serta aksi Bagikan, Ubah (terbatas), dan Hapus dengan konfirmasi.
 */
class DetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetailBinding
    private lateinit var barangAdapter: DetailBarangAdapter

    private val viewModel: DetailViewModel by viewModels {
        DetailViewModel.factory(resolveRepository())
    }

    private val dateFormatter = SimpleDateFormat("dd MMM yyyy", Locale.forLanguageTag("id-ID"))
    private val dateTimeFormatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"))

    private var currentDetail: StrukDetail? = null
    private var fallbackKode: String = ""
    private var lastLoggedDetailKey: String? = null

    // Launcher untuk membuka EditActivity dan memuat ulang data ketika menerima RESULT_OK
    private val editStrukLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            Log.i(TAG, "editResultOk: memuat ulang detail strukId=${currentDetail?.struk?.id}")
            viewModel.reload()
            Toast.makeText(this, R.string.detail_update_success, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val strukId = intent.getLongExtra(EXTRA_STRUK_ID, -1L)
        fallbackKode = intent.getStringExtra(EXTRA_KODE).orEmpty()
        val fromSave = intent.getBooleanExtra(EXTRA_FROM_SAVE, false)
        Log.d(TAG, "onCreate: strukId=$strukId, fallbackKode=$fallbackKode, fromSave=$fromSave")

        applyWindowInsets()
        setupToolbarAndRecycler()
        setupActions()
        renderInitialState(strukId, fallbackKode, fromSave)
        observeViewModel()

        viewModel.loadInitial(strukId = strukId, kode = fallbackKode)
    }

    private fun applyWindowInsets() {
        val initialAppBarTop = binding.appBarDetail.paddingTop
        val initialBottomBarBottom = binding.cardDetailBottomBar.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootDetail) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarDetail.updatePadding(top = initialAppBarTop + systemBars.top)
            binding.cardDetailBottomBar.updatePadding(bottom = initialBottomBarBottom + systemBars.bottom)

            binding.cardDetailBottomBar.post {
                val barHeight = binding.cardDetailBottomBar.height
                if (barHeight > 0) {
                    binding.scrollDetail.updatePadding(bottom = barHeight + 24)
                }
            }
            insets
        }
    }

    private fun setupToolbarAndRecycler() {
        binding.toolbarDetail.setNavigationOnClickListener {
            finish()
        }

        barangAdapter = DetailBarangAdapter()
        binding.rvDetailBarang.apply {
            layoutManager = LinearLayoutManager(this@DetailActivity)
            adapter = barangAdapter
            isNestedScrollingEnabled = false
        }
    }

    private fun setupActions() {
        val openPhotoPreview = View.OnClickListener {
            showPhotoPreviewDialog(currentDetail?.struk?.fotoUri)
        }
        binding.cardDetailFoto.setOnClickListener(openPhotoPreview)
        binding.ivDetailFoto.setOnClickListener(openPhotoPreview)
        binding.btnDetailLihatFoto.setOnClickListener(openPhotoPreview)

        binding.btnBagikanStruk.setOnClickListener {
            currentDetail?.let { detail ->
                Log.d(TAG, "shareStruk: strukId=${detail.struk.id}, kode=${detail.struk.kode}")
                shareStrukSummary(detail)
            }
        }

        binding.btnUbahStruk.setOnClickListener {
            val struk = currentDetail?.struk ?: return@setOnClickListener
            Log.d(TAG, "openEdit: strukId=${struk.id}, kode=${struk.kode}")
            val editIntent = EditActivity.createIntent(
                context = this,
                strukId = struk.id,
                kode = struk.kode
            )
            editStrukLauncher.launch(editIntent)
        }

        binding.btnHapusStruk.setOnClickListener {
            currentDetail?.let(::showDeleteConfirmationDialog)
        }
    }

    private fun renderInitialState(strukId: Long, kodeFromIntent: String, fromSave: Boolean) {
        binding.cardStatusDetail.isVisible = fromSave
        if (fromSave) {
            binding.tvDetailStatusTitle.setText(R.string.detail_status_saved_title)
            binding.tvDetailStatusSubtitle.setText(R.string.detail_status_saved_subtitle)
        }

        binding.tvDetailIdBadge.text = if (strukId > 0L) {
            getString(R.string.detail_id_badge_format, strukId)
        } else {
            getString(R.string.detail_id_badge_unknown)
        }
        binding.tvDetailKode.text = kodeFromIntent.ifBlank { "-" }
        binding.tvDetailTanggal.text = "-"
        binding.tvDetailKeterangan.text = "-"
        binding.tvDetailCreatedAt.text = "-"
        binding.tvDetailUpdatedAt.text = "-"
        binding.tvDetailTotal.text = CurrencyFormatter.formatRupiah(0.0)
        binding.tvDetailJumlahItem.text = getString(R.string.label_jumlah_barang, 0)
        updateActionButtonsEnabled(enabled = false)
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
                    viewModel.events.collect { event ->
                        handleUiEvent(event)
                    }
                }
            }
        }
    }

    private fun renderUiState(state: DetailUiState) {
        binding.progressDetail.isVisible = state.isLoading || state.isDeleting
        binding.cardDetailNotFound.isVisible = !state.isLoading && state.isNotFound

        val detail = state.detail
        currentDetail = detail

        if (detail != null) {
            renderStrukDetail(detail)
            updateActionButtonsEnabled(enabled = !state.isDeleting)
        } else {
            updateActionButtonsEnabled(enabled = false)
            if (!state.isLoading && state.isNotFound) {
                barangAdapter.submitList(emptyList())
                binding.tvDetailEmptyBarang.isVisible = true
                binding.tvDetailSubtotalBarang.isVisible = false
                binding.cardDetailFoto.isVisible = false
            }
        }
    }

    private fun renderStrukDetail(detail: StrukDetail) {
        val struk = detail.struk
        val detailKey = "${struk.id}:${struk.updatedAt}:${detail.items.size}"
        if (detailKey != lastLoggedDetailKey) {
            lastLoggedDetailKey = detailKey
            Log.i(
                TAG,
                "detailLoaded: strukId=${struk.id}, kode=${struk.kode}, total=${struk.totalHarga}, items=${detail.items.size}, updatedAt=${struk.updatedAt}"
            )
        }
        binding.tvDetailIdBadge.text = getString(R.string.detail_id_badge_format, struk.id)
        binding.tvDetailKeterangan.text = struk.keterangan.ifBlank { "-" }
        binding.tvDetailTotal.text = CurrencyFormatter.formatRupiah(struk.totalHarga)
        binding.tvDetailKode.text = struk.kode.ifBlank { fallbackKode.ifBlank { "-" } }
        binding.tvDetailTanggal.text = formatDate(struk.tanggal)
        binding.tvDetailCreatedAt.text = formatDateTime(struk.createdAt)
        binding.tvDetailUpdatedAt.text = formatDateTime(struk.updatedAt)

        renderPhotoPreview(struk.fotoUri)
        renderItems(detail.items)
    }

    private fun renderPhotoPreview(fotoUriString: String?) {
        if (fotoUriString.isNullOrBlank()) {
            binding.cardDetailFoto.isVisible = false
            return
        }

        binding.cardDetailFoto.isVisible = true
        runCatching {
            binding.ivDetailFoto.load(Uri.parse(fotoUriString)) {
                crossfade(true)
                placeholder(R.drawable.ic_receipt_24)
                error(R.drawable.ic_receipt_24)
            }
        }
    }

    private fun renderItems(items: List<Barang>) {
        binding.tvDetailJumlahItem.text = getString(R.string.label_jumlah_barang, items.size)
        barangAdapter.submitList(items)

        if (items.isEmpty()) {
            binding.tvDetailEmptyBarang.isVisible = true
            binding.tvDetailSubtotalBarang.isVisible = false
            return
        }

        binding.tvDetailEmptyBarang.isVisible = false
        val subtotal = items.sumOf(DetailBarangAdapter::hitungSubtotalItem)
        binding.tvDetailSubtotalBarang.isVisible = true
        binding.tvDetailSubtotalBarang.text = getString(
            R.string.detail_subtotal_barang_format,
            items.size,
            CurrencyFormatter.formatRupiah(subtotal)
        )
    }

    private fun updateActionButtonsEnabled(enabled: Boolean) {
        binding.btnBagikanStruk.isEnabled = enabled
        binding.btnUbahStruk.isEnabled = enabled
        binding.btnHapusStruk.isEnabled = enabled
    }

    /**
     * Membuka dialog pratinjau foto struk layar penuh menggunakan Coil saat kartu foto diklik.
     */
    private fun showPhotoPreviewDialog(uriString: String?) {
        if (uriString.isNullOrBlank()) {
            Toast.makeText(this, R.string.detail_foto_unavailable, Toast.LENGTH_SHORT).show()
            return
        }

        runCatching {
            val uri = Uri.parse(uriString)
            val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val container = ConstraintLayout(this).apply {
                setBackgroundColor(0xFF000000.toInt())
            }
            val imageView = ImageView(this).apply {
                id = View.generateViewId()
                contentDescription = getString(R.string.detail_label_foto)
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                load(uri) {
                    crossfade(true)
                    error(R.drawable.ic_receipt_24)
                }
            }
            val closeButton = MaterialButton(this).apply {
                id = View.generateViewId()
                text = getString(R.string.detail_btn_tutup_foto)
                setOnClickListener { dialog.dismiss() }
            }

            val imgParams = ConstraintLayout.LayoutParams(0, 0).apply {
                topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                bottomToTop = closeButton.id
                startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                setMargins(16, 24, 16, 12)
            }
            val btnParams = ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.WRAP_CONTENT,
                ConstraintLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                setMargins(16, 8, 16, 24)
            }

            container.addView(imageView, imgParams)
            container.addView(closeButton, btnParams)
            dialog.setContentView(container)
            dialog.show()
        }.onFailure {
            Toast.makeText(this, R.string.detail_foto_load_error, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Membagikan ringkasan transaksi dan daftar barang via Implicit Intent [Intent.ACTION_SEND].
     */
    private fun shareStrukSummary(detail: StrukDetail) {
        val struk = detail.struk
        val titleLabel = struk.keterangan.ifBlank { struk.kode.ifBlank { getString(R.string.title_detail_activity) } }
        val shareText = buildShareSummaryText(detail)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Struk Belanja: $titleLabel")
            putExtra(Intent.EXTRA_TEXT, shareText)
        }

        try {
            startActivity(Intent.createChooser(shareIntent, getString(R.string.detail_share_chooser_title)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.detail_share_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildShareSummaryText(detail: StrukDetail): String = buildString {
        val struk = detail.struk
        appendLine("Ringkasan Struk - SmartScan")
        appendLine("Keterangan: ${struk.keterangan.ifBlank { "-" }}")
        appendLine("Kode struk: ${struk.kode.ifBlank { "-" }}")
        appendLine("Tanggal: ${formatDate(struk.tanggal)}")
        appendLine("Total: ${CurrencyFormatter.formatRupiah(struk.totalHarga)}")
        if (detail.items.isNotEmpty()) {
            appendLine()
            appendLine("Daftar Barang (${detail.items.size}):")
            detail.items.forEachIndexed { index, item ->
                val itemSubtotal = DetailBarangAdapter.hitungSubtotalItem(item)
                appendLine(
                    "${index + 1}. ${item.nama} (${item.quantity} x ${CurrencyFormatter.formatRupiah(item.harga)}) = ${CurrencyFormatter.formatRupiah(itemSubtotal)}"
                )
            }
        }
    }.trim()

    /**
     * Layar 7: Menampilkan AlertDialog konfirmasi penghapusan struk beserta barang dan lampiran fotonya.
     */
    private fun showDeleteConfirmationDialog(detail: StrukDetail) {
        val label = detail.struk.keterangan.ifBlank { detail.struk.kode.ifBlank { "ini" } }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_hapus_title)
            .setMessage(getString(R.string.dialog_hapus_message, label))
            .setNegativeButton(R.string.dialog_hapus_cancel, null)
            .setPositiveButton(R.string.dialog_hapus_confirm) { _, _ ->
                Log.i(TAG, "confirmDelete: menghapus strukId=${detail.struk.id}, kode=${detail.struk.kode}")
                viewModel.hapusStruk()
            }
            .show()
    }

    private fun handleUiEvent(event: DetailUiEvent) {
        when (event) {
            is DetailUiEvent.DeletedSuccessfully -> {
                Log.i(TAG, "deleteSuccess: struk terhapus, kembali ke MainActivity")
                cleanupAppOwnedPhotoFile(event.deletedFotoUri)
                navigateBackToMain()
            }
            is DetailUiEvent.ShowError -> {
                Log.e(TAG, "detailError: ${event.message}")
                Toast.makeText(this, event.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Menghapus file foto sementara milik aplikasi (jika berada di cache/files internal) setelah struk dihapus.
     */
    private fun cleanupAppOwnedPhotoFile(fotoUriString: String?) {
        if (fotoUriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(fotoUriString)
            if (uri.scheme == "file") {
                val targetFile = uri.path?.let(::File) ?: return@runCatching
                val isAppOwned = targetFile.canonicalPath.startsWith(cacheDir.canonicalPath) ||
                    targetFile.canonicalPath.startsWith(filesDir.canonicalPath)
                if (isAppOwned && targetFile.exists()) {
                    targetFile.delete()
                }
            } else if (uri.authority == "${packageName}.fileprovider") {
                contentResolver.delete(uri, null, null)
            }
        }
    }

    private fun navigateBackToMain() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }

    private fun formatDate(millis: Long): String =
        if (millis > 0L) dateFormatter.format(Date(millis)) else "-"

    private fun formatDateTime(millis: Long): String =
        if (millis > 0L) dateTimeFormatter.format(Date(millis)) else "-"

    private fun resolveRepository(): StrukRepository {
        val app = applicationContext
        if (app is SmartScanApplication) {
            return app.getRepository()
        }
        return LocalStrukRepository(AppDatabase.getInstance(app))
    }

    companion object {
        private const val TAG = "SmartScan_Detail"
        const val EXTRA_STRUK_ID = "extra_struk_id"
        const val EXTRA_KODE = "extra_kode"
        const val EXTRA_FROM_SAVE = "extra_from_save"

        @JvmOverloads
        fun createIntent(
            context: Context,
            strukId: Long,
            kode: String,
            fromSave: Boolean = false
        ): Intent = Intent(context, DetailActivity::class.java).apply {
            putExtra(EXTRA_STRUK_ID, strukId)
            putExtra(EXTRA_KODE, kode)
            putExtra(EXTRA_FROM_SAVE, fromSave)
        }
    }
}
