package com.example.smartscanstruk.ui.edit

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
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
import com.example.smartscanstruk.data.repository.LocalStrukRepository
import com.example.smartscanstruk.data.repository.StrukRepository
import com.example.smartscanstruk.databinding.ActivityEditBinding
import com.example.smartscanstruk.ui.detail.DetailBarangAdapter
import com.example.smartscanstruk.ui.main.CurrencyFormatter
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Layar 6: 'Ubah struk'.
 * Hanya mengizinkan perubahan pada field Tanggal (MaterialDatePicker) dan Keterangan (maks 60 karakter + Chip saran cepat).
 * Field Kode struk, Total harga, Foto lampiran, dan Daftar barang dikunci (isEnabled = false / read-only)
 * agar nominal dan bukti tetap sesuai dengan struk asli.
 */
class EditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityEditBinding
    private lateinit var lockedBarangAdapter: DetailBarangAdapter

    private val viewModel: EditViewModel by viewModels {
        EditViewModel.factory(resolveRepository())
    }

    private val dateFormatter = SimpleDateFormat("dd MMM yyyy", Locale.forLanguageTag("id-ID"))
    private var isSyncingInputs = false
    private var hasLoggedLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val strukId = intent.getLongExtra(EXTRA_STRUK_ID, -1L)
        val fallbackKode = intent.getStringExtra(EXTRA_KODE).orEmpty()
        Log.d(TAG, "onCreate: strukId=$strukId, fallbackKode=$fallbackKode")

        applyWindowInsets()
        setupToolbarAndLockedSections()
        setupEditableListeners()
        observeViewModel()

        viewModel.loadInitial(strukId = strukId, fallbackKode = fallbackKode)
    }

    private fun applyWindowInsets() {
        val initialAppBarTop = binding.appBarEdit.paddingTop
        val initialBottomBarBottom = binding.cardEditBottomBar.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootEdit) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            binding.appBarEdit.updatePadding(top = initialAppBarTop + systemBars.top)
            binding.cardEditBottomBar.updatePadding(bottom = initialBottomBarBottom + systemBars.bottom)

            binding.cardEditBottomBar.post {
                val barHeight = binding.cardEditBottomBar.height
                val extraIme = (imeBottom - systemBars.bottom).coerceAtLeast(0)
                if (barHeight > 0) {
                    binding.scrollEdit.updatePadding(bottom = barHeight + extraIme + 24)
                }
            }
            insets
        }
    }

    private fun setupToolbarAndLockedSections() {
        binding.toolbarEdit.setNavigationOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }

        // Pastikan seluruh field yang terkunci tetap non-aktif
        binding.tilEditKode.isEnabled = false
        binding.etEditKode.isEnabled = false
        binding.tilEditTotal.isEnabled = false
        binding.etEditTotal.isEnabled = false
        binding.btnEditFotoLocked.isEnabled = false
        binding.rvEditBarang.isEnabled = false

        lockedBarangAdapter = DetailBarangAdapter()
        binding.rvEditBarang.apply {
            layoutManager = LinearLayoutManager(this@EditActivity)
            adapter = lockedBarangAdapter
            isNestedScrollingEnabled = false
        }
    }

    private fun setupEditableListeners() {
        binding.etEditTanggal.setOnClickListener { showDatePicker() }
        binding.tilEditTanggal.setEndIconOnClickListener { showDatePicker() }

        binding.etEditKeterangan.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!isSyncingInputs) {
                    viewModel.onKeteranganChanged(s?.toString().orEmpty())
                }
            }
        })

        binding.chipEditBelanjaMingguan.setOnClickListener {
            viewModel.onQuickChipSelected(getString(R.string.edit_chip_mingguan))
        }
        binding.chipEditBelanjaDapur.setOnClickListener {
            viewModel.onQuickChipSelected(getString(R.string.edit_chip_dapur))
        }
        binding.chipEditKebutuhanRumah.setOnClickListener {
            viewModel.onQuickChipSelected(getString(R.string.edit_chip_rumah))
        }

        binding.btnSimpanPerubahan.setOnClickListener {
            val state = viewModel.uiState.value
            Log.i(
                TAG,
                "simpanPerubahanClicked: strukId=${state.strukId}, tanggal=${state.tanggalMillis}, keteranganLength=${state.keterangan.trim().length}"
            )
            viewModel.simpanPerubahan()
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
                    viewModel.events.collect { event ->
                        handleUiEvent(event)
                    }
                }
            }
        }
    }

    private fun renderUiState(state: EditUiState) {
        binding.progressEdit.isVisible = state.isLoading || state.isSaving

        if (state.isNotFound && !state.isLoading) {
            Log.w(TAG, "loadFailed: data struk tidak ditemukan")
            Toast.makeText(this, R.string.edit_error_not_found, Toast.LENGTH_SHORT).show()
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        if (!state.isLoading && !hasLoggedLoaded) {
            hasLoggedLoaded = true
            Log.i(
                TAG,
                "loadedForEdit: strukId=${state.strukId}, lockedKode=${state.kode}, lockedTotal=${state.totalHarga}, lockedItems=${state.items.size}"
            )
        }

        isSyncingInputs = true
        try {
            // Field aktif: Tanggal & Keterangan
            val formattedDate = if (state.tanggalMillis > 0L) {
                dateFormatter.format(Date(state.tanggalMillis))
            } else {
                ""
            }
            if (binding.etEditTanggal.text?.toString() != formattedDate) {
                binding.etEditTanggal.setText(formattedDate)
            }
            binding.tilEditTanggal.error = state.tanggalError

            if (binding.etEditKeterangan.text?.toString() != state.keterangan) {
                binding.etEditKeterangan.setText(state.keterangan)
                binding.etEditKeterangan.setSelection(state.keterangan.length)
            }
            binding.tilEditKeterangan.error = state.keteranganError
            syncChipSelection(state.keterangan)

            // Field terkunci: Kode struk, Total harga, Foto lampiran, Daftar barang
            binding.etEditKode.setText(state.kode.ifBlank { "-" })
            binding.etEditTotal.setText(CurrencyFormatter.formatRupiah(state.totalHarga))
            renderLockedFoto(state.fotoUri)
            renderLockedBarang(state)
        } finally {
            isSyncingInputs = false
        }

        val canInteract = !state.isLoading && !state.isSaving
        binding.etEditTanggal.isEnabled = canInteract
        binding.tilEditTanggal.isEnabled = canInteract
        binding.etEditKeterangan.isEnabled = canInteract
        binding.tilEditKeterangan.isEnabled = canInteract
        binding.btnSimpanPerubahan.isEnabled = canInteract
        binding.btnSimpanPerubahan.text = getString(
            if (state.isSaving) R.string.edit_btn_menyimpan else R.string.edit_btn_simpan
        )
    }

    private fun syncChipSelection(keterangan: String) {
        val trimmed = keterangan.trim()
        binding.chipEditBelanjaMingguan.isChecked =
            trimmed.equals(getString(R.string.edit_chip_mingguan), ignoreCase = true)
        binding.chipEditBelanjaDapur.isChecked =
            trimmed.equals(getString(R.string.edit_chip_dapur), ignoreCase = true)
        binding.chipEditKebutuhanRumah.isChecked =
            trimmed.equals(getString(R.string.edit_chip_rumah), ignoreCase = true)
    }

    private fun renderLockedFoto(fotoUriString: String?) {
        if (fotoUriString.isNullOrBlank()) {
            binding.tvEditFotoStatus.setText(R.string.edit_foto_locked_empty)
            binding.ivEditFoto.setImageResource(R.drawable.ic_receipt_24)
            return
        }

        binding.tvEditFotoStatus.setText(R.string.edit_foto_locked_available)
        runCatching {
            binding.ivEditFoto.load(Uri.parse(fotoUriString)) {
                crossfade(true)
                placeholder(R.drawable.ic_receipt_24)
                error(R.drawable.ic_receipt_24)
            }
        }
    }

    private fun renderLockedBarang(state: EditUiState) {
        val items = state.items
        binding.tvEditJumlahItem.text = getString(R.string.label_jumlah_barang, items.size)
        lockedBarangAdapter.submitList(items)
        binding.tvEditEmptyBarang.isVisible = !state.isLoading && items.isEmpty()
    }

    /**
     * Membuka MaterialDatePicker untuk memilih tanggal transaksi (maksimal hari ini).
     */
    private fun showDatePicker() {
        val nowMillis = System.currentTimeMillis()
        val currentSelection = viewModel.uiState.value.tanggalMillis
            .takeIf { it in 1L..nowMillis }
            ?: nowMillis

        val constraints = CalendarConstraints.Builder()
            .setValidator(DateValidatorPointBackward.now())
            .build()

        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(getString(R.string.edit_date_picker_title))
            .setSelection(currentSelection)
            .setCalendarConstraints(constraints)
            .build()

        picker.addOnPositiveButtonClickListener { selectedUtcMillis ->
            // Normalisasi UTC MaterialDatePicker ke pukul 12:00 waktu lokal
            val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = selectedUtcMillis
            }
            val localCal = Calendar.getInstance().apply {
                set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
                set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
                set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
                set(Calendar.HOUR_OF_DAY, 12)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val normalizedMillis = minOf(localCal.timeInMillis, System.currentTimeMillis())
            viewModel.onTanggalSelected(normalizedMillis)
        }

        picker.show(supportFragmentManager, TAG_DATE_PICKER)
    }

    private fun handleUiEvent(event: EditUiEvent) {
        when (event) {
            is EditUiEvent.SaveSuccess -> {
                Log.i(TAG, "updateTerbatasSuccess: strukId=${event.strukId} -> RESULT_OK")
                val resultIntent = Intent().apply {
                    putExtra(EXTRA_STRUK_ID, event.strukId)
                }
                setResult(RESULT_OK, resultIntent)
                finish()
            }
            is EditUiEvent.ShowError -> {
                Log.e(TAG, "updateTerbatasError: ${event.message}")
                Toast.makeText(this, event.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun resolveRepository(): StrukRepository {
        val app = applicationContext
        if (app is SmartScanApplication) {
            return app.getRepository()
        }
        return LocalStrukRepository(AppDatabase.getInstance(app))
    }

    companion object {
        private const val TAG = "SmartScan_Edit"
        const val EXTRA_STRUK_ID = "extra_struk_id"
        const val EXTRA_KODE = "extra_kode"
        private const val TAG_DATE_PICKER = "EDIT_STRUK_DATE_PICKER"

        fun createIntent(
            context: Context,
            strukId: Long,
            kode: String
        ): Intent = Intent(context, EditActivity::class.java).apply {
            putExtra(EXTRA_STRUK_ID, strukId)
            putExtra(EXTRA_KODE, kode)
        }
    }
}
