package com.example.smartscanstruk.ocr

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ReceiptParserTest {

    private val parser = ReceiptTextParser()

    /** Memverifikasi parsing contoh teks struk normal menjadi StrukDraft beserta rincian barangnya. */
    @Test
    fun parsePlainText_contohStrukNormal_menghasilkanStrukDraftLengkap() = runTest {
        val sampleReceipt = """
            MINIMARKET BERKAH
            Jl. Diponegoro No. 45
            Tgl: 16/12/2026 10:15
            No. Struk: TRX-20261216-99
            ---------------------------
            Beras Premium 5kg 1 x 72.000 72.000
            Telur Ayam 2 x 15.000 30.000
            ---------------------------
            TOTAL 102.000
            TUNAI 110.000
            KEMBALI 8.000
        """.trimIndent()

        val draft = parser.parsePlainText(
            rawText = sampleReceipt,
            fotoUri = "content://media/external/images/101"
        )

        assertEquals("TRX-20261216-99", draft.kode)
        assertEquals(102_000.0, draft.totalHarga, 0.01)
        assertEquals("content://media/external/images/101", draft.fotoUri)
        assertFalse(draft.perluDicekTotal)
        assertFalse(draft.adaBagianPerluDicek)

        val cal = Calendar.getInstance().apply { timeInMillis = draft.tanggal }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(16, cal.get(Calendar.DAY_OF_MONTH))

        assertEquals(2, draft.items.size)
        assertEquals("Beras Premium 5kg", draft.items[0].nama)
        assertEquals(1, draft.items[0].quantity)
        assertEquals(72_000.0, draft.items[0].totalHarga, 0.01)

        assertEquals("Telur Ayam", draft.items[1].nama)
        assertEquals(2, draft.items[1].quantity)
        assertEquals(15_000.0, draft.items[1].harga, 0.01)
        assertEquals(30_000.0, draft.items[1].totalHarga, 0.01)
    }

    /** Memverifikasi field yang meragukan (singkatan, angka buram, selisih total) ditandai perluDicek. */
    @Test
    fun parsePlainText_fieldRaguDanSelisihTotal_ditandaiPerluDicek() = runTest {
        val doubtfulReceipt = """
            WARUNG SEJAHTERA
            16-12-2026
            Bon: BON-771
            Mnyk grg 2L 1 x 35.000 35.000
            Gula Pasir 18.OOO
            TOTAL 60.000
        """.trimIndent()

        val draft = parser.parsePlainText(doubtfulReceipt)

        assertEquals("BON-771", draft.kode)
        assertEquals(2, draft.items.size)

        // Nama barang disingkat ("Mnyk grg") -> perluDicek = true
        assertTrue(draft.items[0].perluDicek)
        assertNotNull(draft.items[0].alasanCek)

        // Angka OCR mengandung 'O' ("18.OOO") -> tetap terbaca namun ditandai perluDicek
        assertEquals(18_000.0, draft.items[1].totalHarga, 0.01)
        assertTrue(draft.items[1].perluDicek)
        assertNotNull(draft.items[1].alasanCek)

        // Jumlah item (35.000 + 18.000 = 53.000) != Total (60.000) -> perluDicekTotal = true
        assertTrue(draft.perluDicekTotal)
        assertNotNull(draft.alasanCekTotal)
        assertTrue(draft.adaBagianPerluDicek)
    }

    /** Memverifikasi teks kosong/whitespace diproses aman tanpa crash dan menggunakan fallback aman. */
    @Test
    fun parsePlainText_teksKosong_ditanganiTanpaCrash() = runTest {
        val fallbackMillis = 1_700_000_000_000L

        val emptyDraft = parser.parsePlainText(
            rawText = "",
            fotoUri = null,
            fallbackTimestampMillis = fallbackMillis
        )
        val blankDraft = parser.parsePlainText(
            rawText = "   \n  \t  \n ",
            fotoUri = null,
            fallbackTimestampMillis = fallbackMillis
        )

        listOf(emptyDraft, blankDraft).forEach { draft ->
            assertEquals("", draft.kode)
            assertEquals(fallbackMillis, draft.tanggal)
            assertEquals(0.0, draft.totalHarga, 0.01)
            assertTrue(draft.items.isEmpty())
        }
    }

    /** Memverifikasi teks buram/rusak penuh karakter acak tidak menimbulkan exception saat di-parse. */
    @Test
    fun parsePlainText_teksBuramRusak_tidakCrashDanKembalikanDraftAman() = runTest {
        val fallbackMillis = 1_700_000_000_000L
        val blurryOcrText = """
            ### @@@ ??? !!!
            --- === ***
            xYz 00/99/abcd ??
            %%% ^^^ &&&
        """.trimIndent()

        val draft = parser.parsePlainText(
            rawText = blurryOcrText,
            fotoUri = "content://struk/buram.jpg",
            fallbackTimestampMillis = fallbackMillis
        )

        assertNotNull(draft)
        assertEquals("content://struk/buram.jpg", draft.fotoUri)
        assertEquals(fallbackMillis, draft.tanggal)
        assertTrue(draft.totalHarga >= 0.0)
    }
}
