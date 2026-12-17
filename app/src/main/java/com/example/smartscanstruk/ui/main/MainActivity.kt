package com.example.smartscanstruk.ui.main

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.smartscanstruk.R
import com.example.smartscanstruk.data.local.AppDatabase
import com.example.smartscanstruk.data.repository.LocalStrukRepository
import com.example.smartscanstruk.databinding.ActivityMainBinding
import com.example.smartscanstruk.ui.detail.DetailActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/**
 * Layar 1: 'Struk Saya'.
 * Menampilkan ringkasan pengeluaran (Harian/Bulanan), grafik batang tren,
 * daftar riwayat struk berkelompok dengan swipe-to-delete + Undo, dan tombol 'Scan struk'.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var historyAdapter: StrukHistoryAdapter

    private val viewModel: MainViewModel by viewModels {
        val repository = LocalStrukRepository(AppDatabase.getInstance(applicationContext))
        MainViewModel.factory(repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()
        setupSummaryToggle()
        setupRecyclerView()
        setupSwipeRefresh()
        setupActions()
        observeViewModel()
        Log.d(TAG, "onCreate: layar Struk Saya siap")
    }

    private fun applyWindowInsets() {
        val initialHeaderTop = binding.layoutHeaderSummary.paddingTop
        val initialCtaBottom = binding.layoutBottomCta.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainContainer) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.layoutHeaderSummary.updatePadding(top = initialHeaderTop + systemBars.top)
            binding.layoutBottomCta.updatePadding(bottom = initialCtaBottom + systemBars.bottom)
            insets
        }
    }

    private fun setupSummaryToggle() {
        binding.toggleSummaryMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val targetMode = when (checkedId) {
                binding.btnModeHarian.id -> SummaryMode.HARIAN
                binding.btnModeBulanan.id -> SummaryMode.BULANAN
                else -> return@addOnButtonCheckedListener
            }
            if (viewModel.uiState.value.summaryMode != targetMode) {
                Log.d(TAG, "setSummaryMode: mode=$targetMode")
                viewModel.setSummaryMode(targetMode)
            }
        }
    }

    private fun setupRecyclerView() {
        historyAdapter = StrukHistoryAdapter { item ->
            Log.d(TAG, "openDetail: strukId=${item.strukId}, kode=${item.kode}")
            startActivity(
                DetailActivity.createIntent(
                    context = this,
                    strukId = item.strukId,
                    kode = item.kode
                )
            )
        }

        binding.rvStrukHistory.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = historyAdapter
            setHasFixedSize(false)
        }

        attachSwipeToDelete()
    }

    private fun attachSwipeToDelete() {
        val errorBgColor = MaterialColors.getColor(
            binding.rvStrukHistory,
            androidx.appcompat.R.attr.colorError
        )
        val onErrorColor = MaterialColors.getColor(
            binding.rvStrukHistory,
            com.google.android.material.R.attr.colorOnError
        )
        val deleteIcon = ContextCompat.getDrawable(this, R.drawable.ic_delete_24)?.mutate()?.apply {
            setTint(onErrorColor)
        }
        val swipePaint = Paint().apply { color = errorBgColor }

        val callback = object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun getSwipeDirs(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                // Header kelompok tanggal tidak boleh di-swipe
                if (viewHolder !is StrukHistoryAdapter.StrukItemViewHolder) return 0
                return super.getSwipeDirs(recyclerView, viewHolder)
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.bindingAdapterPosition
                val item = historyAdapter.getSwipeableItemAt(position)
                if (item != null) {
                    Log.i(TAG, "onSwiped: hapus strukId=${item.strukId}, kode=${item.kode}")
                    viewModel.hapusStruk(item.strukId)
                } else {
                    historyAdapter.notifyItemChanged(position)
                }
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                val itemView = viewHolder.itemView
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
                    val left = if (dX > 0) itemView.left.toFloat() else itemView.right + dX
                    val right = if (dX > 0) itemView.left + dX else itemView.right.toFloat()
                    c.drawRect(left, itemView.top.toFloat(), right, itemView.bottom.toFloat(), swipePaint)

                    deleteIcon?.let { icon ->
                        val iconSize = icon.intrinsicHeight.coerceAtLeast(1)
                        val iconMargin = (itemView.height - iconSize) / 2
                        val iconTop = itemView.top + iconMargin
                        val iconBottom = iconTop + iconSize
                        if (dX > 0) {
                            val iconLeft = itemView.left + iconMargin
                            icon.setBounds(iconLeft, iconTop, iconLeft + iconSize, iconBottom)
                        } else {
                            val iconRight = itemView.right - iconMargin
                            icon.setBounds(iconRight - iconSize, iconTop, iconRight, iconBottom)
                        }
                        icon.draw(c)
                    }
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }
        }

        ItemTouchHelper(callback).attachToRecyclerView(binding.rvStrukHistory)
    }

    private fun setupSwipeRefresh() {
        val primaryColor = MaterialColors.getColor(
            binding.swipeRefreshStruk,
            androidx.appcompat.R.attr.colorPrimary
        )
        binding.swipeRefreshStruk.setColorSchemeColors(primaryColor)
        binding.swipeRefreshStruk.setOnRefreshListener {
            viewModel.refresh()
        }
    }

    private fun setupActions() {
        binding.btnScanStruk.setOnClickListener {
            Log.d(TAG, "onClickScanStruk: membuka InputSourceBottomSheet")
            if (supportFragmentManager.findFragmentByTag(InputSourceBottomSheet.TAG) == null) {
                InputSourceBottomSheet.newInstance()
                    .show(supportFragmentManager, InputSourceBottomSheet.TAG)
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
                    viewModel.events.collect { event ->
                        handleUiEvent(event)
                    }
                }
            }
        }
    }

    private fun renderUiState(state: MainUiState) {
        val targetCheckId = when (state.summaryMode) {
            SummaryMode.HARIAN -> binding.btnModeHarian.id
            SummaryMode.BULANAN -> binding.btnModeBulanan.id
        }
        if (binding.toggleSummaryMode.checkedButtonId != targetCheckId) {
            binding.toggleSummaryMode.check(targetCheckId)
        }
        updateToggleButtonAppearance(state.summaryMode)

        binding.tvPeriodeLabel.text = state.periodeLabel
        binding.tvTotalPengeluaran.text = CurrencyFormatter.formatRupiah(state.totalPengeluaran)
        renderComparisonBadge(state.comparison)
        binding.chartPengeluaran.setData(state.chartPoints)

        historyAdapter.submitList(state.groupedItems)
        binding.layoutEmptyState.isVisible = state.isEmpty
        binding.rvStrukHistory.visibility = if (state.isEmpty) View.INVISIBLE else View.VISIBLE
        binding.swipeRefreshStruk.isRefreshing = state.isRefreshing
    }

    private fun updateToggleButtonAppearance(activeMode: SummaryMode) {
        val activeBg = MaterialColors.getColor(binding.cardSummary, androidx.appcompat.R.attr.colorPrimary)
        val activeText = MaterialColors.getColor(binding.cardSummary, com.google.android.material.R.attr.colorOnPrimary)
        val inactiveBg = MaterialColors.getColor(binding.cardSummary, com.google.android.material.R.attr.colorSurface)
        val inactiveText = MaterialColors.getColor(binding.cardSummary, com.google.android.material.R.attr.colorOnSurfaceVariant)

        styleToggleButton(binding.btnModeHarian, activeMode == SummaryMode.HARIAN, activeBg, activeText, inactiveBg, inactiveText)
        styleToggleButton(binding.btnModeBulanan, activeMode == SummaryMode.BULANAN, activeBg, activeText, inactiveBg, inactiveText)
    }

    private fun styleToggleButton(
        button: MaterialButton,
        isSelected: Boolean,
        activeBg: Int,
        activeText: Int,
        inactiveBg: Int,
        inactiveText: Int
    ) {
        button.backgroundTintList = ColorStateList.valueOf(if (isSelected) activeBg else inactiveBg)
        button.setTextColor(if (isSelected) activeText else inactiveText)
    }

    private fun renderComparisonBadge(comparison: PeriodComparison) {
        val badgeView = binding.tvPerbandinganBadge
        val (text, bgAttr, textAttr) = when (comparison.trend) {
            ComparisonTrend.NAIK -> Triple(
                getString(
                    R.string.comparison_naik,
                    CurrencyFormatter.formatPercentage(comparison.percentageChange ?: 0.0),
                    comparison.comparisonTargetLabel
                ),
                R.attr.colorWarningBackground,
                R.attr.colorWarningText
            )
            ComparisonTrend.TURUN -> Triple(
                getString(
                    R.string.comparison_turun,
                    CurrencyFormatter.formatPercentage(comparison.percentageChange ?: 0.0),
                    comparison.comparisonTargetLabel
                ),
                R.attr.colorSuccessBackground,
                R.attr.colorSuccess
            )
            ComparisonTrend.SAMA -> Triple(
                getString(R.string.comparison_sama, comparison.comparisonTargetLabel),
                com.google.android.material.R.attr.colorSurfaceVariant,
                com.google.android.material.R.attr.colorOnSurfaceVariant
            )
            ComparisonTrend.TIDAK_ADA_DATA -> Triple(
                getString(R.string.comparison_no_data, comparison.comparisonTargetLabel),
                com.google.android.material.R.attr.colorSurfaceVariant,
                com.google.android.material.R.attr.colorOnSurfaceVariant
            )
        }

        badgeView.text = text
        badgeView.backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(badgeView, bgAttr))
        badgeView.setTextColor(MaterialColors.getColor(badgeView, textAttr))
    }

    private fun handleUiEvent(event: MainUiEvent) {
        when (event) {
            is MainUiEvent.ShowUndoSnackbar -> {
                Snackbar.make(
                    binding.mainContainer,
                    getString(R.string.snackbar_struk_dihapus, event.keterangan),
                    Snackbar.LENGTH_LONG
                )
                    .setAnchorView(binding.btnScanStruk)
                    .setAction(R.string.action_urungkan) {
                        Log.i(TAG, "undoDelete: memulihkan strukId=${event.strukId}")
                        viewModel.urungkanHapus()
                    }
                    .show()
            }
            is MainUiEvent.ShowErrorMessage -> {
                Log.w(TAG, "uiEventError: ${event.message}")
                Snackbar.make(binding.mainContainer, event.message, Snackbar.LENGTH_SHORT)
                    .setAnchorView(binding.btnScanStruk)
                    .show()
            }
        }
    }

    companion object {
        private const val TAG = "SmartScan_Main"
    }
}
