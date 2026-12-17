package com.example.smartscanstruk.ui.main

import com.example.smartscanstruk.data.model.Barang
import com.example.smartscanstruk.data.model.Struk
import com.example.smartscanstruk.data.model.StrukDetail
import com.example.smartscanstruk.data.model.StrukDraft
import com.example.smartscanstruk.data.repository.StrukRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val wibZone: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")
    private lateinit var fakeRepo: FakeStrukRepository
    private lateinit var viewModel: MainViewModel

    // 16 Desember 2026 pukul 12:00 WIB
    private val fixedNowMillis: Long = Calendar.getInstance(wibZone).apply {
        set(2026, Calendar.DECEMBER, 16, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRepo = FakeStrukRepository()
        viewModel = MainViewModel(
            repository = fakeRepo,
            clock = { fixedNowMillis },
            timeZone = wibZone
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun uiState_computesMonthlyAndDailySummaryAndGrouping() = runTest(testDispatcher) {
        val collectJob = launch { viewModel.uiState.collect {} }

        val todayMillis = fixedNowMillis
        val yesterdayMillis = daysAgo(1)
        val earlierSameMonthMillis = daysAgo(4)
        val lastMonthMillis = monthsAgo(1)

        fakeRepo.seed(
            detail(id = 1L, kode = "STR-01", tanggal = todayMillis, total = 60_000.0, keterangan = "Minimarket", itemCount = 4),
            detail(id = 2L, kode = "STR-02", tanggal = yesterdayMillis, total = 50_000.0, keterangan = "Warung Kopi", itemCount = 2),
            detail(id = 3L, kode = "STR-03", tanggal = earlierSameMonthMillis, total = 40_000.0, keterangan = "Apotek", itemCount = 1),
            detail(id = 4L, kode = "STR-04", tanggal = lastMonthMillis, total = 100_000.0, keterangan = "Bulan Lalu", itemCount = 3)
        )
        advanceUntilIdle()

        // Mode default: BULANAN (Desember 2026 = 60k + 50k + 40k = 150k vs November 2026 = 100k => +50%)
        val monthlyState = viewModel.uiState.value
        assertEquals(SummaryMode.BULANAN, monthlyState.summaryMode)
        assertEquals("Pengeluaran Desember 2026", monthlyState.periodeLabel)
        assertEquals(150_000.0, monthlyState.totalPengeluaran, 0.01)
        assertEquals(ComparisonTrend.NAIK, monthlyState.comparison.trend)
        assertEquals(50.0, monthlyState.comparison.percentageChange ?: 0.0, 0.01)
        assertEquals(6, monthlyState.chartPoints.size)
        assertEquals("Des", monthlyState.chartPoints.last().label)
        assertTrue(monthlyState.chartPoints.last().isHighlighted)
        assertEquals(150_000.0, monthlyState.chartPoints.last().amount, 0.01)

        // Cek pengelompokan HARI INI, KEMARIN, 12 DESEMBER 2026, dan bulan lalu
        val headers = monthlyState.groupedItems.filterIsInstance<StrukListItem.Header>().map { it.title }
        assertEquals(listOf("HARI INI", "KEMARIN", "12 DESEMBER 2026", "16 NOVEMBER 2026"), headers)

        // Ganti ke mode HARIAN (Hari ini = 60k vs Kemarin = 50k => +20%)
        viewModel.setSummaryMode(SummaryMode.HARIAN)
        advanceUntilIdle()

        val dailyState = viewModel.uiState.value
        assertEquals(SummaryMode.HARIAN, dailyState.summaryMode)
        assertEquals("Pengeluaran Hari Ini (16 Des 2026)", dailyState.periodeLabel)
        assertEquals(60_000.0, dailyState.totalPengeluaran, 0.01)
        assertEquals(ComparisonTrend.NAIK, dailyState.comparison.trend)
        assertEquals(20.0, dailyState.comparison.percentageChange ?: 0.0, 0.01)
        assertEquals(7, dailyState.chartPoints.size)
        assertEquals("16", dailyState.chartPoints.last().label)
        assertEquals(60_000.0, dailyState.chartPoints.last().amount, 0.01)

        collectJob.cancel()
    }

    @Test
    fun hapusStruk_andUrungkanHapus_emitsUndoEventAndRestoresStruk() = runTest(testDispatcher) {
        val collectJob = launch { viewModel.uiState.collect {} }

        fakeRepo.seed(
            detail(id = 10L, kode = "STR-10", tanggal = fixedNowMillis, total = 75_000.0, keterangan = "Belanja Harian", itemCount = 3)
        )
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.groupedItems.size) // 1 header + 1 item

        viewModel.hapusStruk(10L)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isEmpty)
        val event = viewModel.events.first()
        assertTrue(event is MainUiEvent.ShowUndoSnackbar)
        assertEquals(10L, (event as MainUiEvent.ShowUndoSnackbar).strukId)

        viewModel.urungkanHapus()
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.groupedItems.size)
        val restoredItem = viewModel.uiState.value.groupedItems.filterIsInstance<StrukListItem.StrukItem>().first()
        assertEquals("STR-10", restoredItem.kode)
        assertEquals(3, restoredItem.jumlahBarang)

        collectJob.cancel()
    }

    private fun daysAgo(days: Int): Long = Calendar.getInstance(wibZone).apply {
        timeInMillis = fixedNowMillis
        add(Calendar.DAY_OF_YEAR, -days)
    }.timeInMillis

    private fun monthsAgo(months: Int): Long = Calendar.getInstance(wibZone).apply {
        timeInMillis = fixedNowMillis
        add(Calendar.MONTH, -months)
    }.timeInMillis

    private fun detail(
        id: Long,
        kode: String,
        tanggal: Long,
        total: Double,
        keterangan: String,
        itemCount: Int
    ): StrukDetail {
        val struk = Struk(
            id = id,
            kode = kode,
            tanggal = tanggal,
            totalHarga = total,
            keterangan = keterangan,
            fotoUri = null,
            createdAt = tanggal,
            updatedAt = tanggal
        )
        val items = (1..itemCount).map { idx ->
            Barang(
                id = id * 100 + idx,
                strukId = id,
                strukKode = kode,
                nama = "Barang $idx",
                quantity = 1,
                harga = total / itemCount,
                totalHarga = total / itemCount,
                createdAt = tanggal
            )
        }
        return StrukDetail(struk = struk, items = items)
    }

    private class FakeStrukRepository : StrukRepository {
        private val store = MutableStateFlow<List<StrukDetail>>(emptyList())

        fun seed(vararg items: StrukDetail) {
            store.value = items.toList()
        }

        override fun observeAllStruk(): Flow<List<StrukDetail>> = store

        override fun observeStrukById(strukId: Long): Flow<StrukDetail?> =
            store.map { list -> list.find { it.struk.id == strukId } }

        override fun observeStrukByDateRange(startMillis: Long, endMillis: Long): Flow<List<StrukDetail>> =
            store.map { list -> list.filter { it.struk.tanggal in startMillis..endMillis } }

        override suspend fun getStrukById(strukId: Long): StrukDetail? =
            store.value.find { it.struk.id == strukId }

        override suspend fun simpanStruk(draft: StrukDraft): Long = 0L

        override suspend fun hapusStruk(strukId: Long): StrukDetail? {
            val target = store.value.find { it.struk.id == strukId } ?: return null
            store.value = store.value.filterNot { it.struk.id == strukId }
            return target
        }

        override suspend fun kembalikanStruk(snapshot: StrukDetail): Long {
            store.value = store.value + snapshot
            return snapshot.struk.id
        }

        override suspend fun updateTerbatas(
            strukId: Long,
            tanggal: Long,
            keterangan: String,
            updatedAt: Long?
        ): Boolean = false
    }
}
