package com.example.smartscanstruk.ui.main

import com.example.smartscanstruk.data.model.StrukDetail

/**
 * Mode ringkasan pengeluaran pada layar utama 'Struk Saya'.
 */
enum class SummaryMode {
    HARIAN,
    BULANAN
}

/**
 * Arah perubahan pengeluaran dibandingkan periode sebelumnya.
 */
enum class ComparisonTrend {
    NAIK,
    TURUN,
    SAMA,
    TIDAK_ADA_DATA
}

/**
 * Titik data tunggal untuk grafik batang tren pengeluaran.
 */
data class ChartPoint(
    val label: String,
    val amount: Double,
    val isHighlighted: Boolean = false
)

/**
 * Informasi perbandingan persentase pengeluaran terhadap periode sebelumnya.
 */
data class PeriodComparison(
    val percentageChange: Double?,
    val trend: ComparisonTrend,
    val comparisonTargetLabel: String
)

/**
 * Model item daftar riwayat struk berkelompok untuk RecyclerView ListAdapter.
 */
sealed interface StrukListItem {
    val stableId: String

    data class Header(
        override val stableId: String,
        val title: String
    ) : StrukListItem

    data class StrukItem(
        val strukId: Long,
        val kode: String,
        val keterangan: String,
        val totalHarga: Double,
        val jumlahBarang: Int,
        val tanggal: Long
    ) : StrukListItem {
        override val stableId: String = "struk_$strukId"
    }
}

/**
 * State reaktif lengkap untuk layar utama 'Struk Saya'.
 */
data class MainUiState(
    val summaryMode: SummaryMode = SummaryMode.BULANAN,
    val totalPengeluaran: Double = 0.0,
    val periodeLabel: String = "",
    val comparison: PeriodComparison = PeriodComparison(
        percentageChange = null,
        trend = ComparisonTrend.TIDAK_ADA_DATA,
        comparisonTargetLabel = "bulan lalu"
    ),
    val chartPoints: List<ChartPoint> = emptyList(),
    val groupedItems: List<StrukListItem> = emptyList(),
    val isRefreshing: Boolean = false,
    val pendingUndoStruk: StrukDetail? = null
) {
    val isEmpty: Boolean
        get() = groupedItems.isEmpty()
}

/**
 * Event sekali jalan dari MainViewModel ke MainActivity (misalnya Snackbar Undo).
 */
sealed interface MainUiEvent {
    data class ShowUndoSnackbar(
        val strukId: Long,
        val keterangan: String
    ) : MainUiEvent

    data class ShowErrorMessage(
        val message: String
    ) : MainUiEvent
}
