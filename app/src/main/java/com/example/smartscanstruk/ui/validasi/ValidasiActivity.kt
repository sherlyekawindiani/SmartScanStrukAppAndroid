package com.example.smartscanstruk.ui.validasi

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.example.smartscanstruk.R
import com.example.smartscanstruk.SmartScanApplication
import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.StrukDraft
import com.example.smartscanstruk.data.repository.StrukRepository
import com.example.smartscanstruk.ui.detail.DetailActivity
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class ValidasiActivity : AppCompatActivity() {

    private lateinit var viewModel: ValidasiViewModel
    private lateinit var adapter: BarangEditAdapter

    private var appBarValidasi: AppBarLayout? = null
    private var cardAksiSimpan: MaterialCardView? = null
    private var cardRekonsiliasiTotal: MaterialCardView? = null
    private var toolbar: MaterialToolbar? = null
    private var scrollValidasi: NestedScrollView? = null
    private var tvRingkasanField: TextView? = null
    private var tvPeringatanRingkasan: TextView? = null
    private var cardFotoStruk: MaterialCardView? = null
    private var ivPreviewStruk: ImageView? = null
    private var tvStatusFoto: TextView? = null
    private var btnLihatFoto: MaterialButton? = null

    private var tilTanggal: TextInputLayout? = null
    private var etTanggal: EditText? = null
    private var tilKode: TextInputLayout? = null
    private var etKode: EditText? = null
    private var tilKeterangan: TextInputLayout? = null
    private var etKeterangan: EditText? = null

    private var chipBelanjaMingguan: Chip? = null
    private var chipBelanjaDapur: Chip? = null
    private var chipKebutuhanRumah: Chip? = null

    private var btnTambahBarang: MaterialButton? = null
    private var tvErrorBarang: TextView? = null
    private var rvDaftarBarang: RecyclerView? = null

    private var tilTotalHarga: TextInputLayout? = null
    private var etTotalHarga: EditText? = null
    private var tvSubtotalRincian: TextView? = null
    private var tvStatusSelisihTotal: TextView? = null
    private var btnSamakanTotal: MaterialButton? = null

    private var cbKonfirmasiData: CheckBox? = null
    private var btnSimpanStruk: Button? = null

    private var isSyncingInputs = false
    private var hasNavigatedToDetail = false
    private var currentPhotoUriString: String? = null
    private var lastImeExtraPadding = 0

    private val dateFormatter = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
    private val rupiahFormatter = NumberFormat.getCurrencyInstance(Locale("id", "ID")).apply {
        maximumFractionDigits = 0
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_validasi)

        bindViews()
        setupBottomPanelInset()
        setupKeyboardInsets()
        setupToolbar()
        setupRecyclerView()
        setupViewModel()
        setupListeners()
        observeState()

        if (savedInstanceState == null) {
            val initialDraft = extractDraft(intent)
            val imageUriStr = extractImageUri(intent)?.toString() ?: initialDraft.fotoUri
            val isManual = intent.getBooleanExtra(EXTRA_IS_MANUAL, initialDraft.items.isEmpty())
            Log.d(
                TAG,
                "initForm: isManual=$isManual, kode=${initialDraft.kode}, items=${initialDraft.items.size}, total=${initialDraft.totalHarga}, perluDicek=${initialDraft.adaBagianPerluDicek}"
            )
            viewModel.initFromDraft(
                draft = initialDraft,
                imageUriString = imageUriStr,
                isManual = isManual
            )
        }
    }

    private fun bindViews() {
        appBarValidasi = findViewById(R.id.app_bar_validasi)
        cardAksiSimpan = findViewById(R.id.card_aksi_simpan)
        cardRekonsiliasiTotal = findViewById(R.id.card_rekonsiliasi_total)
        toolbar = findViewById(R.id.toolbar_validasi)
        scrollValidasi = findViewById(R.id.scroll_validasi)
        tvRingkasanField = findViewById(R.id.tv_ringkasan_field)
        tvPeringatanRingkasan = findViewById(R.id.tv_peringatan_ringkasan)
        cardFotoStruk = findViewById(R.id.card_foto_struk)
        ivPreviewStruk = findViewById(R.id.iv_preview_struk)
        tvStatusFoto = findViewById(R.id.tv_status_foto)
        btnLihatFoto = findViewById(R.id.btn_lihat_foto)

        tilTanggal = findViewById(R.id.til_tanggal_struk)
        etTanggal = findViewById(R.id.et_tanggal_struk)
        tilKode = findViewById(R.id.til_kode_struk)
        etKode = findViewById(R.id.et_kode_struk)
        tilKeterangan = findViewById(R.id.til_keterangan_struk)
        etKeterangan = findViewById(R.id.et_keterangan_struk)

        chipBelanjaMingguan = findViewById(R.id.chip_belanja_mingguan)
        chipBelanjaDapur = findViewById(R.id.chip_belanja_dapur)
        chipKebutuhanRumah = findViewById(R.id.chip_kebutuhan_rumah)

        btnTambahBarang = findViewById(R.id.btn_tambah_barang)
        tvErrorBarang = findViewById(R.id.tv_error_barang)
        rvDaftarBarang = findViewById(R.id.rv_daftar_barang)

        tilTotalHarga = findViewById(R.id.til_total_harga)
        etTotalHarga = findViewById(R.id.et_total_harga)
        tvSubtotalRincian = findViewById(R.id.tv_subtotal_rincian)
        tvStatusSelisihTotal = findViewById(R.id.tv_status_selisih_total)
        btnSamakanTotal = findViewById(R.id.btn_samakan_total)

        cbKonfirmasiData = findViewById(R.id.cb_konfirmasi_data)
        btnSimpanStruk = findViewById(R.id.btn_simpan_struk)
    }

    private fun setupBottomPanelInset() {
        val scrollView = scrollValidasi ?: return
        val bottomBarParent = cardAksiSimpan
            ?: (cbKonfirmasiData?.parent as? View)?.parent as? View
            ?: (cbKonfirmasiData?.parent as? View)
            ?: return

        bottomBarParent.post {
            val panelHeight = bottomBarParent.height
            if (panelHeight > 0) {
                val baseBottom = maxOf(scrollView.paddingBottom, panelHeight + 36)
                scrollView.updatePadding(bottom = baseBottom + lastImeExtraPadding)
            }
        }
    }

    private fun setupKeyboardInsets() {
        val rootView = findViewById<View>(R.id.root_validasi) ?: return
        val appBar = appBarValidasi
        val bottomBar = cardAksiSimpan
        val scrollView = scrollValidasi
        val initialAppBarTop = appBar?.paddingTop ?: 0
        val initialBottomBarBottom = bottomBar?.paddingBottom ?: 0

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val imeHeight = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            appBar?.updatePadding(top = initialAppBarTop + systemBars.top)
            bottomBar?.updatePadding(bottom = initialBottomBarBottom + systemBars.bottom)

            lastImeExtraPadding = if (imeHeight > 0) {
                (imeHeight - systemBars.bottom).coerceAtLeast(0) + 48
            } else {
                0
            }
            val panelHeight = bottomBar?.height?.takeIf { it > 0 }?.plus(36) ?: 0
            scrollView?.let { sv ->
                val baseBottom = maxOf(sv.paddingBottom - 0, panelHeight, 116)
                sv.updatePadding(bottom = maxOf(panelHeight, baseBottom.coerceAtMost(panelHeight.coerceAtLeast(sv.paddingBottom))) + lastImeExtraPadding)
            }
            insets
        }
    }

    private fun setupToolbar() {
        toolbar?.setNavigationOnClickListener {
            finish()
        }
    }

    private fun setupRecyclerView() {
        adapter = BarangEditAdapter(
            onItemChanged = { tempId, nama, qty, harga ->
                if (!isSyncingInputs) {
                    viewModel.onUpdateItem(
                        tempId = tempId,
                        nama = nama,
                        quantity = qty,
                        harga = harga
                    )
                }
            },
            onDeleteClick = { tempId ->
                viewModel.onRemoveItem(tempId)
            }
        )
        rvDaftarBarang?.layoutManager = LinearLayoutManager(this)
        rvDaftarBarang?.adapter = adapter
    }

    private fun setupViewModel() {
        val repository = resolveRepository()
        val factory = ValidasiViewModel.provideFactory(repository)
        viewModel = ViewModelProvider(this, factory)[ValidasiViewModel::class.java]
    }

    private fun resolveRepository(): StrukRepository? {
        val app = applicationContext
        if (app is SmartScanApplication) {
            return app.getRepository()
        }
        for (methodName in listOf("getRepository", "provideRepository", "getStrukRepository")) {
            try {
                val method = app.javaClass.methods.firstOrNull {
                    it.name == methodName && it.parameterCount == 0
                }
                val instance = method?.invoke(app)
                if (instance is StrukRepository) {
                    return instance
                }
            } catch (_: Exception) {
                // Abaikan jika belum tersedia di Application
            }
        }
        return null
    }

    private fun setupListeners() {
        etTanggal?.setOnClickListener { showDatePicker() }
        tilTanggal?.setEndIconOnClickListener { showDatePicker() }

        etKode?.addTextChangedListener(simpleWatcher { text ->
            if (!isSyncingInputs) viewModel.onKodeChanged(text)
        })

        etKeterangan?.addTextChangedListener(simpleWatcher { text ->
            if (!isSyncingInputs) viewModel.onKeteranganChanged(text)
        })

        chipBelanjaMingguan?.setOnClickListener {
            viewModel.onQuickChipSelected("Belanja mingguan")
        }
        chipBelanjaDapur?.setOnClickListener {
            viewModel.onQuickChipSelected("Belanja dapur")
        }
        chipKebutuhanRumah?.setOnClickListener {
            viewModel.onQuickChipSelected("Kebutuhan rumah")
        }

        btnTambahBarang?.setOnClickListener {
            viewModel.onAddItem()
        }

        etTotalHarga?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                scrollToTotalHarga()
            }
        }
        etTotalHarga?.setOnClickListener {
            scrollToTotalHarga()
        }

        etTotalHarga?.addTextChangedListener(simpleWatcher { text ->
            if (!isSyncingInputs) viewModel.onTotalHargaChanged(text)
        })

        btnSamakanTotal?.setOnClickListener {
            viewModel.onApplySubtotalToTotal()
        }

        btnLihatFoto?.setOnClickListener {
            showPhotoPreviewDialog(currentPhotoUriString)
        }
        ivPreviewStruk?.setOnClickListener {
            showPhotoPreviewDialog(currentPhotoUriString)
        }

        cbKonfirmasiData?.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingInputs) {
                Log.d(TAG, "confirmationChanged: isChecked=$isChecked")
                viewModel.onCheckedConfirmedChanged(isChecked)
            }
        }

        btnSimpanStruk?.setOnClickListener {
            val state = viewModel.uiState.value
            Log.i(
                TAG,
                "simpanStrukClicked: isFormValid=${state.validation.isFormValid}, isMatch=${state.validation.isSubtotalMatch}, subtotal=${state.validation.subtotalBarang}, total=${state.validation.totalHargaTerbaca}"
            )
            viewModel.simpanStruk()
        }
    }

    private fun scrollToTotalHarga() {
        etTotalHarga?.postDelayed({
            val scrollView = scrollValidasi ?: return@postDelayed
            val target = tilTotalHarga ?: return@postDelayed
            val rect = Rect(0, 0, target.width, target.height + 160)
            scrollView.requestChildRectangleOnScreen(target, rect, false)
        }, 220)
    }

    private fun showDatePicker() {
        val nowMillis = System.currentTimeMillis()
        val currentMillis = viewModel.uiState.value.tanggalMillis
            .takeIf { it in 1L..nowMillis }
            ?: nowMillis

        val constraints = CalendarConstraints.Builder()
            .setValidator(DateValidatorPointBackward.now())
            .build()

        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText("Pilih tanggal transaksi")
            .setSelection(currentMillis)
            .setCalendarConstraints(constraints)
            .build()

        picker.addOnPositiveButtonClickListener { selectedUtcMillis ->
            // Konversi tanggal UTC dari MaterialDatePicker ke zona waktu lokal agar "Hari Ini" tidak terbaca masa depan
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
        picker.show(supportFragmentManager, "VALIDASI_DATE_PICKER")
    }

    private fun showPhotoPreviewDialog(uriString: String?) {
        if (uriString.isNullOrBlank()) {
            Toast.makeText(this, "Tidak ada foto struk terlampir", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val uri = Uri.parse(uriString)
            val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val container = androidx.constraintlayout.widget.ConstraintLayout(this).apply {
                setBackgroundColor(0xFF000000.toInt())
            }
            val imageView = ImageView(this).apply {
                id = View.generateViewId()
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                load(uri) {
                    error(R.drawable.ic_receipt_24)
                }
            }
            val closeButton = Button(this).apply {
                id = View.generateViewId()
                text = "Tutup"
                setOnClickListener { dialog.dismiss() }
            }

            val imgParams = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, 0).apply {
                topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                bottomToTop = closeButton.id
                startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                setMargins(16, 24, 16, 12)
            }
            val btnParams = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(
                androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.WRAP_CONTENT,
                androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                setMargins(16, 8, 16, 24)
            }

            container.addView(imageView, imgParams)
            container.addView(closeButton, btnParams)
            dialog.setContentView(container)
            dialog.show()
        } catch (_: Exception) {
            Toast.makeText(this, "Foto struk tidak dapat ditampilkan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    renderState(state)
                }
            }
        }
    }

    private fun renderState(state: ValidasiUIState) {
        isSyncingInputs = true
        try {
            tvRingkasanField?.text =
                "${state.verifiedFieldCount}/${state.totalFieldCount} field utama terisi"

            if (state.warningCount > 0) {
                tvPeringatanRingkasan?.visibility = View.VISIBLE
                tvPeringatanRingkasan?.text =
                    "Ada ${state.warningCount} bagian yang disarankan untuk diperiksa ulang"
            } else {
                tvPeringatanRingkasan?.visibility = View.GONE
                tvPeringatanRingkasan?.text = null
            }

            currentPhotoUriString = state.fotoUriString
            if (!state.fotoUriString.isNullOrBlank()) {
                cardFotoStruk?.visibility = View.VISIBLE
                btnLihatFoto?.isEnabled = true
                tvStatusFoto?.text = "Ketuk Lihat untuk memperbesar gambar"
                try {
                    ivPreviewStruk?.load(Uri.parse(state.fotoUriString)) {
                        crossfade(true)
                        error(R.drawable.ic_receipt_24)
                    }
                } catch (_: Exception) {
                    tvStatusFoto?.text = "Pratinjau tidak tersedia"
                }
            } else if (state.isManual) {
                cardFotoStruk?.visibility = View.VISIBLE
                btnLihatFoto?.isEnabled = false
                tvStatusFoto?.text = "Input manual (tanpa foto struk)"
                ivPreviewStruk?.setImageDrawable(null)
            } else {
                cardFotoStruk?.visibility = View.GONE
            }

            val formattedDate = dateFormatter.format(Date(state.tanggalMillis))
            if (etTanggal?.text?.toString() != formattedDate) {
                etTanggal?.setText(formattedDate)
            }
            tilTanggal?.error = state.validation.tanggalError

            if (etKode?.text?.toString() != state.kode) {
                etKode?.setText(state.kode)
                (etKode as? com.google.android.material.textfield.TextInputEditText)?.setSelection(state.kode.length)
            }

            if (etKeterangan?.text?.toString() != state.keterangan) {
                etKeterangan?.setText(state.keterangan)
                (etKeterangan as? com.google.android.material.textfield.TextInputEditText)?.setSelection(state.keterangan.length)
            }
            tilKeterangan?.error = state.validation.keteranganError

            adapter.submitList(state.items)
            if (state.validation.itemsError != null) {
                tvErrorBarang?.visibility = View.VISIBLE
                tvErrorBarang?.text = state.validation.itemsError
            } else {
                tvErrorBarang?.visibility = View.GONE
                tvErrorBarang?.text = null
            }

            if (etTotalHarga?.text?.toString() != state.totalHargaInput) {
                etTotalHarga?.setText(state.totalHargaInput)
                (etTotalHarga as? com.google.android.material.textfield.TextInputEditText)?.setSelection(state.totalHargaInput.length)
            }
            tilTotalHarga?.error = state.validation.totalHargaError

            val subtotalText = rupiahFormatter.format(state.validation.subtotalBarang)
            tvSubtotalRincian?.text = "Subtotal item: $subtotalText"

            if (state.perluDicekTotal && !state.alasanCekTotal.isNullOrBlank()) {
                tvStatusSelisihTotal?.visibility = View.VISIBLE
                tvStatusSelisihTotal?.text = state.alasanCekTotal
                styleTotalStatusCard(isWarning = true, isMatch = false)
                btnSamakanTotal?.visibility = View.VISIBLE
            } else if (!state.validation.isSubtotalMatch && state.validation.subtotalBarang > 0.0) {
                val selisihText = rupiahFormatter.format(state.validation.selisihTotal)
                tvStatusSelisihTotal?.visibility = View.VISIBLE
                tvStatusSelisihTotal?.text = "Ada selisih $selisihText dibanding subtotal item"
                styleTotalStatusCard(isWarning = true, isMatch = false)
                btnSamakanTotal?.visibility = View.VISIBLE
            } else if (state.validation.subtotalBarang > 0.0 && state.validation.totalHargaTerbaca > 0.0) {
                tvStatusSelisihTotal?.visibility = View.VISIBLE
                tvStatusSelisihTotal?.text = "Total harga sesuai dengan rincian item"
                styleTotalStatusCard(isWarning = false, isMatch = true)
                btnSamakanTotal?.visibility = View.GONE
            } else {
                tvStatusSelisihTotal?.visibility = View.GONE
                styleTotalStatusCard(isWarning = false, isMatch = false)
                btnSamakanTotal?.visibility = View.GONE
            }

            if (cbKonfirmasiData?.isChecked != state.isCheckedConfirmed) {
                cbKonfirmasiData?.isChecked = state.isCheckedConfirmed
            }

            btnSimpanStruk?.isEnabled = state.isCheckedConfirmed && !state.isSaving
            btnSimpanStruk?.text = if (state.isSaving) "Menyimpan..." else "Simpan struk"
        } finally {
            isSyncingInputs = false
        }

        state.errorMessage?.let { msg ->
            Log.w(TAG, "validationOrSaveError: $msg")
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessages()
        }

        state.infoMessage?.let { msg ->
            Log.d(TAG, "infoMessage: $msg")
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessages()
        }

        val savedId = state.savedStrukId
        if (savedId != null && !hasNavigatedToDetail) {
            hasNavigatedToDetail = true
            val savedKode = state.kode.trim()
            Log.i(TAG, "simpanStrukSuccess: savedId=$savedId, kode=$savedKode -> DetailActivity")
            viewModel.consumeSavedNavigation()
            navigateToDetail(savedId, savedKode)
        }
    }

    private fun styleTotalStatusCard(isWarning: Boolean, isMatch: Boolean) {
        val statusView = tvStatusSelisihTotal
        val cardView = cardRekonsiliasiTotal
        when {
            isWarning -> {
                statusView?.setTextColor(
                    MaterialColors.getColor(
                        statusView,
                        R.attr.colorWarningText,
                        ContextCompat.getColor(this, R.color.color_warning_text)
                    )
                )
                cardView?.strokeColor = MaterialColors.getColor(
                    cardView,
                    R.attr.colorWarningBorder,
                    ContextCompat.getColor(this, R.color.color_warning_border)
                )
            }
            isMatch -> {
                statusView?.setTextColor(
                    MaterialColors.getColor(
                        statusView,
                        R.attr.colorSuccess,
                        ContextCompat.getColor(this, R.color.color_success)
                    )
                )
                cardView?.strokeColor = MaterialColors.getColor(
                    cardView,
                    R.attr.colorSuccess,
                    ContextCompat.getColor(this, R.color.color_success)
                )
            }
            else -> {
                statusView?.setTextColor(
                    MaterialColors.getColor(
                        statusView,
                        com.google.android.material.R.attr.colorOnSurfaceVariant,
                        ContextCompat.getColor(this, R.color.color_on_surface_variant)
                    )
                )
                cardView?.strokeColor = MaterialColors.getColor(
                    cardView,
                    com.google.android.material.R.attr.colorOutlineVariant,
                    ContextCompat.getColor(this, R.color.color_outline_variant)
                )
            }
        }
    }

    private fun navigateToDetail(strukId: Long, kode: String) {
        val intent = DetailActivity.createIntent(
            context = this,
            strukId = strukId,
            kode = kode,
            fromSave = true
        )
        startActivity(intent)
        finish()
    }

    private fun simpleWatcher(onAfterTextChanged: (String) -> Unit): TextWatcher =
        object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                onAfterTextChanged(s?.toString().orEmpty())
            }
        }

    companion object {
        private const val TAG = "SmartScan_Validasi"
        const val EXTRA_IS_MANUAL = "extra_is_manual"
        const val EXTRA_KODE = "extra_kode"
        const val EXTRA_TANGGAL = "extra_tanggal"
        const val EXTRA_TOTAL_HARGA = "extra_total_harga"
        const val EXTRA_KETERANGAN = "extra_keterangan"
        const val EXTRA_IMAGE_URI = "extra_image_uri"
        const val EXTRA_ITEMS_JSON = "extra_items_json"
        const val EXTRA_PERLU_DICEK_TOTAL = "extra_perlu_dicek_total"
        const val EXTRA_ALASAN_CEK_TOTAL = "extra_alasan_cek_total"
        const val EXTRA_STRUK_ID = "extra_struk_id"

        fun createEmptyDraft(nowMillis: Long = System.currentTimeMillis()): StrukDraft =
            StrukDraft(
                kode = "",
                tanggal = nowMillis,
                totalHarga = 0.0,
                keterangan = "",
                fotoUri = null,
                items = emptyList()
            )

        fun createManualIntent(
            context: Context,
            emptyDraft: StrukDraft = createEmptyDraft()
        ): Intent = Intent(context, ValidasiActivity::class.java).apply {
            putExtra(EXTRA_IS_MANUAL, true)
            putExtra(EXTRA_KODE, emptyDraft.kode)
            putExtra(EXTRA_TANGGAL, emptyDraft.tanggal)
            putExtra(EXTRA_TOTAL_HARGA, emptyDraft.totalHarga)
            putExtra(EXTRA_KETERANGAN, emptyDraft.keterangan)
        }

        fun createOcrResultIntent(
            context: Context,
            draft: StrukDraft,
            imageUri: Uri
        ): Intent = Intent(context, ValidasiActivity::class.java).apply {
            data = imageUri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(EXTRA_IS_MANUAL, false)
            putExtra(EXTRA_IMAGE_URI, imageUri)
            putExtra(EXTRA_KODE, draft.kode)
            putExtra(EXTRA_TANGGAL, draft.tanggal)
            putExtra(EXTRA_TOTAL_HARGA, draft.totalHarga)
            putExtra(EXTRA_KETERANGAN, draft.keterangan)
            putExtra(EXTRA_PERLU_DICEK_TOTAL, draft.perluDicekTotal)
            putExtra(EXTRA_ALASAN_CEK_TOTAL, draft.alasanCekTotal)
            putExtra(EXTRA_ITEMS_JSON, serializeItems(draft.items))
        }

        fun extractImageUri(intent: Intent): Uri? =
            IntentCompat.getParcelableExtra(intent, EXTRA_IMAGE_URI, Uri::class.java)
                ?: intent.data

        fun extractDraft(intent: Intent): StrukDraft {
            val imageUri = extractImageUri(intent)
            return StrukDraft(
                kode = intent.getStringExtra(EXTRA_KODE).orEmpty(),
                tanggal = intent.getLongExtra(EXTRA_TANGGAL, System.currentTimeMillis()),
                totalHarga = intent.getDoubleExtra(EXTRA_TOTAL_HARGA, 0.0),
                keterangan = intent.getStringExtra(EXTRA_KETERANGAN).orEmpty(),
                fotoUri = imageUri?.toString(),
                items = deserializeItems(intent.getStringExtra(EXTRA_ITEMS_JSON)),
                perluDicekTotal = intent.getBooleanExtra(EXTRA_PERLU_DICEK_TOTAL, false),
                alasanCekTotal = intent.getStringExtra(EXTRA_ALASAN_CEK_TOTAL)
            )
        }

        private fun serializeItems(items: List<BarangDraft>): String {
            val array = JSONArray()
            items.forEach { item ->
                array.put(
                    JSONObject().apply {
                        put("tempId", item.tempId)
                        put("nama", item.nama)
                        put("quantity", item.quantity)
                        put("harga", item.harga)
                        put("totalHarga", item.totalHarga)
                        put("perluDicek", item.perluDicek)
                        if (item.alasanCek != null) {
                            put("alasanCek", item.alasanCek)
                        }
                    }
                )
            }
            return array.toString()
        }

        private fun deserializeItems(json: String?): List<BarangDraft> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(json)
                buildList(array.length()) {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val alasan = obj.optString("alasanCek", "").takeIf { it.isNotBlank() }
                        add(
                            BarangDraft(
                                tempId = obj.optString("tempId").ifBlank { UUID.randomUUID().toString() },
                                nama = obj.optString("nama", ""),
                                quantity = obj.optInt("quantity", 1),
                                harga = obj.optDouble("harga", 0.0),
                                totalHarga = obj.optDouble("totalHarga", 0.0),
                                perluDicek = obj.optBoolean("perluDicek", false),
                                alasanCek = alasan
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}