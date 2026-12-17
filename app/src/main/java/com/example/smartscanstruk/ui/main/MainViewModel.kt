package com.example.smartscanstruk.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.repository.StrukRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

/**
 * ViewModel untuk layar utama 'Struk Saya'.
 * Mengelola mode ringkasan (HARIAN/BULANAN), total & perbandingan periode, titik grafik tren,
 * daftar riwayat berkelompok, serta penyimpanan sementara snapshot untuk Undo hapus struk.
 */
class MainViewModel(
    private val repository: StrukRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZone: TimeZone = TimeZone.getDefault()
) : ViewModel() {

    private val summaryMode = MutableStateFlow(SummaryMode.BULANAN)
    private val isRefreshing = MutableStateFlow(false)
    private val pendingUndoSnapshot = MutableStateFlow<StrukDetail?>(null)
    private val refreshTick = MutableStateFlow(0L)

    private val _events = Channel<MainUiEvent>(Channel.BUFFERED)
    val events: Flow<MainUiEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<MainUiState> = combine(
        repository.observeAllStruk(),
        summaryMode,
        isRefreshing,
        pendingUndoSnapshot,
        refreshTick
    ) { allStruk, mode, refreshing, pendingUndo, _ ->
        buildUiState(
            allStruk = allStruk,
            mode = mode,
            isRefreshing = refreshing,
            pendingUndo = pendingUndo
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = buildUiState(
            allStruk = emptyList(),
            mode = SummaryMode.BULANAN,
            isRefreshing = false,
            pendingUndo = null
        )
    )

    fun setSummaryMode(mode: SummaryMode) {
        summaryMode.value = mode
    }

    fun refresh() {
        viewModelScope.launch {
            isRefreshing.value = true
            refreshTick.value = clock()
            isRefreshing.value = false
        }
    }

    fun hapusStruk(strukId: Long) {
        viewModelScope.launch {
            runCatching {
                repository.hapusStruk(strukId)
            }.onSuccess { snapshot ->
                if (snapshot != null) {
                    pendingUndoSnapshot.value = snapshot
                    val label = snapshot.struk.keterangan.ifBlank { snapshot.struk.kode }
                    _events.send(MainUiEvent.ShowUndoSnackbar(strukId = strukId, keterangan = label))
                } else {
                    _events.send(MainUiEvent.ShowErrorMessage("Struk tidak ditemukan atau sudah dihapus"))
                }
            }.onFailure {
                _events.send(MainUiEvent.ShowErrorMessage("Gagal menghapus struk"))
            }
        }
    }

    fun urungkanHapus() {
        val snapshot = pendingUndoSnapshot.value ?: return
        viewModelScope.launch {
            pendingUndoSnapshot.value = null
            runCatching {
                repository.kembalikanStruk(snapshot)
            }.onFailure {
                pendingUndoSnapshot.value = snapshot
                _events.send(MainUiEvent.ShowErrorMessage("Gagal mengembalikan struk"))
            }
        }
    }

    private fun buildUiState(
        allStruk: List<StrukDetail>,
        mode: SummaryMode,
        isRefreshing: Boolean,
        pendingUndo: StrukDetail?
    ): MainUiState {
        val nowMillis = clock()
        val nowCal = calendarAt(nowMillis)

        val (currentTotal, previousTotal, periodeLabel, targetLabel, chartPoints) = when (mode) {
            SummaryMode.HARIAN -> computeDailySummary(allStruk, nowCal)
            SummaryMode.BULANAN -> computeMonthlySummary(allStruk, nowCal)
        }

        val comparison = computeComparison(
            currentTotal = currentTotal,
            previousTotal = previousTotal,
            comparisonTargetLabel = targetLabel
        )

        val groupedItems = groupStrukByTime(allStruk, nowCal)

        return MainUiState(
            summaryMode = mode,
            totalPengeluaran = currentTotal,
            periodeLabel = periodeLabel,
            comparison = comparison,
            chartPoints = chartPoints,
            groupedItems = groupedItems,
            isRefreshing = isRefreshing,
            pendingUndoStruk = pendingUndo
        )
    }

    private fun computeDailySummary(
        allStruk: List<StrukDetail>,
        nowCal: Calendar
    ): SummaryComputation {
        val todayStart = startOfDay(nowCal)
        val todayEnd = endOfDay(nowCal)

        val yesterdayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterdayStart = startOfDay(yesterdayCal)
        val yesterdayEnd = endOfDay(yesterdayCal)

        val currentTotal = allStruk
            .filter { it.struk.tanggal in todayStart..todayEnd }
            .sumOf { it.struk.totalHarga }

        val previousTotal = allStruk
            .filter { it.struk.tanggal in yesterdayStart..yesterdayEnd }
            .sumOf { it.struk.totalHarga }

        val dayOfMonth = nowCal.get(Calendar.DAY_OF_MONTH)
        val monthShort = BULAN_PENDEK[nowCal.get(Calendar.MONTH)]
        val year = nowCal.get(Calendar.YEAR)
        val periodeLabel = "Pengeluaran Hari Ini ($dayOfMonth $monthShort $year)"

        // 7 hari terakhir hingga hari ini untuk grafik tren harian
        val chartPoints = (DAILY_CHART_COUNT - 1 downTo 0).map { daysAgo ->
            val dayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
            val start = startOfDay(dayCal)
            val end = endOfDay(dayCal)
            val total = allStruk
                .filter { it.struk.tanggal in start..end }
                .sumOf { it.struk.totalHarga }

            ChartPoint(
                label = dayCal.get(Calendar.DAY_OF_MONTH).toString(),
                amount = total,
                isHighlighted = daysAgo == 0
            )
        }

        return SummaryComputation(
            currentTotal = currentTotal,
            previousTotal = previousTotal,
            periodeLabel = periodeLabel,
            targetLabel = "kemarin",
            chartPoints = chartPoints
        )
    }

    private fun computeMonthlySummary(
        allStruk: List<StrukDetail>,
        nowCal: Calendar
    ): SummaryComputation {
        val currentMonthStart = startOfMonth(nowCal)
        val currentMonthEnd = endOfMonth(nowCal)

        val prevMonthCal = (nowCal.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
        val prevMonthStart = startOfMonth(prevMonthCal)
        val prevMonthEnd = endOfMonth(prevMonthCal)

        val currentTotal = allStruk
            .filter { it.struk.tanggal in currentMonthStart..currentMonthEnd }
            .sumOf { it.struk.totalHarga }

        val previousTotal = allStruk
            .filter { it.struk.tanggal in prevMonthStart..prevMonthEnd }
            .sumOf { it.struk.totalHarga }

        val monthFull = BULAN_PANJANG[nowCal.get(Calendar.MONTH)]
        val year = nowCal.get(Calendar.YEAR)
        val periodeLabel = "Pengeluaran $monthFull $year"

        // 6 bulan terakhir hingga bulan aktif untuk grafik tren bulanan
        val chartPoints = (MONTHLY_CHART_COUNT - 1 downTo 0).map { monthsAgo ->
            val monthCal = (nowCal.clone() as Calendar).apply {
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, -monthsAgo)
            }
            val start = startOfMonth(monthCal)
            val end = endOfMonth(monthCal)
            val total = allStruk
                .filter { it.struk.tanggal in start..end }
                .sumOf { it.struk.totalHarga }

            ChartPoint(
                label = BULAN_PENDEK[monthCal.get(Calendar.MONTH)],
                amount = total,
                isHighlighted = monthsAgo == 0
            )
        }

        return SummaryComputation(
            currentTotal = currentTotal,
            previousTotal = previousTotal,
            periodeLabel = periodeLabel,
            targetLabel = "bulan lalu",
            chartPoints = chartPoints
        )
    }

    private fun computeComparison(
        currentTotal: Double,
        previousTotal: Double,
        comparisonTargetLabel: String
    ): PeriodComparison {
        if (previousTotal <= 0.0) {
            return if (currentTotal > 0.0) {
                PeriodComparison(
                    percentageChange = 100.0,
                    trend = ComparisonTrend.NAIK,
                    comparisonTargetLabel = comparisonTargetLabel
                )
            } else {
                PeriodComparison(
                    percentageChange = null,
                    trend = ComparisonTrend.TIDAK_ADA_DATA,
                    comparisonTargetLabel = comparisonTargetLabel
                )
            }
        }

        val deltaPercent = ((currentTotal - previousTotal) / previousTotal) * 100.0
        val trend = when {
            abs(deltaPercent) < 0.05 -> ComparisonTrend.SAMA
            deltaPercent > 0 -> ComparisonTrend.NAIK
            else -> ComparisonTrend.TURUN
        }

        return PeriodComparison(
            percentageChange = deltaPercent,
            trend = trend,
            comparisonTargetLabel = comparisonTargetLabel
        )
    }

    private fun groupStrukByTime(
        allStruk: List<StrukDetail>,
        nowCal: Calendar
    ): List<StrukListItem> {
        if (allStruk.isEmpty()) return emptyList()

        val sorted = allStruk.sortedWith(
            compareByDescending<StrukDetail> { it.struk.tanggal }
                .thenByDescending { it.struk.createdAt }
        )

        val todayKey = dayKey(nowCal)
        val yesterdayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterdayKey = dayKey(yesterdayCal)

        val result = mutableListOf<StrukListItem>()
        var lastSectionKey: String? = null

        for (detail in sorted) {
            val itemCal = calendarAt(detail.struk.tanggal)
            val key = dayKey(itemCal)
            if (key != lastSectionKey) {
                val title = when (key) {
                    todayKey -> "HARI INI"
                    yesterdayKey -> "KEMARIN"
                    else -> formatSectionDate(itemCal)
                }
                result += StrukListItem.Header(
                    stableId = "header_$key",
                    title = title
                )
                lastSectionKey = key
            }

            result += StrukListItem.StrukItem(
                strukId = detail.struk.id,
                kode = detail.struk.kode,
                keterangan = detail.struk.keterangan.ifBlank { "Belanja Harian" },
                totalHarga = detail.struk.totalHarga,
                jumlahBarang = detail.items.size,
                tanggal = detail.struk.tanggal
            )
        }

        return result
    }

    private fun calendarAt(millis: Long): Calendar =
        Calendar.getInstance(timeZone).apply { timeInMillis = millis }

    private fun dayKey(cal: Calendar): String {
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return "%04d-%02d-%02d".format(year, month, day)
    }

    private fun formatSectionDate(cal: Calendar): String {
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val month = BULAN_PANJANG[cal.get(Calendar.MONTH)].uppercase()
        val year = cal.get(Calendar.YEAR)
        return "$day $month $year"
    }

    private fun startOfDay(cal: Calendar): Long = (cal.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun endOfDay(cal: Calendar): Long = (cal.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis

    private fun startOfMonth(cal: Calendar): Long = (cal.clone() as Calendar).apply {
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun endOfMonth(cal: Calendar): Long = (cal.clone() as Calendar).apply {
        set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis

    private data class SummaryComputation(
        val currentTotal: Double,
        val previousTotal: Double,
        val periodeLabel: String,
        val targetLabel: String,
        val chartPoints: List<ChartPoint>
    )

    companion object {
        private const val DAILY_CHART_COUNT = 7
        private const val MONTHLY_CHART_COUNT = 6

        private val BULAN_PANJANG = arrayOf(
            "Januari", "Februari", "Maret", "April", "Mei", "Juni",
            "Juli", "Agustus", "September", "Oktober", "November", "Desember"
        )

        private val BULAN_PENDEK = arrayOf(
            "Jan", "Feb", "Mar", "Apr", "Mei", "Jun",
            "Jul", "Agu", "Sep", "Okt", "Nov", "Des"
        )

        fun factory(repository: StrukRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                        return MainViewModel(repository) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}
