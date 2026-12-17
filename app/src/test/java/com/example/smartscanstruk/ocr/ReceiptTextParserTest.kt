package com.example.smartscanstruk.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ReceiptTextParserTest {

    private val parser = ReceiptTextParser()

    @Test
    fun parsePlainText_standardMinimarketReceipt_extractsAllFieldsWithoutFalseWarnings() {
        val receipt = """
            TOKO MAKMUR JAYA
            Jl. Merdeka No. 12 Bandung
            Tgl: 16/12/2026 14:25
            No. Struk: TRX-20261216-01
            ----------------------------
            Indomie Goreng 2 x 3.500 7.000
            Susu UHT Full Cream 1.000ml
            2 x 18.000 36.000
            Roti Tawar Kupas 15.000
            ----------------------------
            SUBTOTAL 58.000
            GRAND TOTAL 58.000
            TUNAI 60.000
            KEMBALI 2.000
            TERIMA KASIH
        """.trimIndent()

        val draft = parser.parsePlainText(receipt, fotoUri = "content://struk/1")

        assertEquals("TRX-20261216-01", draft.kode)
        assertEquals(58_000.0, draft.totalHarga, 0.01)
        assertEquals("content://struk/1", draft.fotoUri)
        assertFalse(draft.perluDicekTotal)

        val cal = Calendar.getInstance().apply { timeInMillis = draft.tanggal }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(16, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(14, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(25, cal.get(Calendar.MINUTE))

        assertEquals(3, draft.items.size)
        assertEquals("Indomie Goreng", draft.items[0].nama)
        assertEquals(2, draft.items[0].quantity)
        assertEquals(3_500.0, draft.items[0].harga, 0.01)
        assertEquals(7_000.0, draft.items[0].totalHarga, 0.01)
        assertFalse(draft.items[0].perluDicek)

        assertEquals("Susu UHT Full Cream 1.000ml", draft.items[1].nama)
        assertEquals(2, draft.items[1].quantity)
        assertEquals(18_000.0, draft.items[1].harga, 0.01)
        assertEquals(36_000.0, draft.items[1].totalHarga, 0.01)
        assertFalse(draft.items[1].perluDicek)

        assertEquals("Roti Tawar Kupas", draft.items[2].nama)
        assertEquals(1, draft.items[2].quantity)
        assertEquals(15_000.0, draft.items[2].totalHarga, 0.01)
        assertFalse(draft.items[2].perluDicek)
    }

    @Test
    fun parsePlainText_abbreviatedItemName_marksPerluDicekWithFriendlyReason() {
        val receipt = """
            MINIMARKET SEHAT
            Tanggal: 05 Des 2026
            Bon: INV-0092
            Mnyk grg 2L 1 x 36.000 36.000
            Total Belanja 36.000
        """.trimIndent()

        val draft = parser.parsePlainText(receipt)

        assertEquals("INV-0092", draft.kode)
        assertEquals(1, draft.items.size)
        val item = draft.items.first()
        assertEquals("Mnyk grg 2L", item.nama)
        assertTrue(item.perluDicek)
        assertNotNull(item.alasanCek)
        assertTrue(item.alasanCek!!.contains("disingkat", ignoreCase = true))
        assertTrue(draft.adaBagianPerluDicek)
    }

    @Test
    fun parsePlainText_unclearOcrPriceAndItemTotalMismatch_marksPerluDicek() {
        val receipt = """
            WARUNG NUSANTARA
            16-12-2026
            Kode: K-7781
            Beras Pandan 2 x 15.000 28.000
            Gula Pasir 18.OOO
            Total 46.000
        """.trimIndent()

        val draft = parser.parsePlainText(receipt)

        assertEquals(2, draft.items.size)

        // Item 1: 2 x 15.000 = 30.000 != 28.000
        assertTrue(draft.items[0].perluDicek)
        assertTrue(draft.items[0].alasanCek!!.contains("berbeda", ignoreCase = true))

        // Item 2: angka '18.OOO' mengandung huruf 'O' hasil OCR buram -> perlu dicek
        assertEquals(18_000.0, draft.items[1].totalHarga, 0.01)
        assertTrue(draft.items[1].perluDicek)
        assertTrue(draft.items[1].alasanCek!!.contains("kurang jelas", ignoreCase = true))
    }

    @Test
    fun parsePlainText_sumMismatchWithReceiptTotal_marksPerluDicekTotal() {
        val receipt = """
            TOKO BUKU CERIA
            2026-12-16
            No. Nota: NB-441
            Buku Tulis 10.000
            Pulpen Gel 5.000
            Total Bayar 20.000
        """.trimIndent()

        val draft = parser.parsePlainText(receipt)

        assertEquals(20_000.0, draft.totalHarga, 0.01)
        assertTrue(draft.perluDicekTotal)
        assertNotNull(draft.alasanCekTotal)
        assertTrue(draft.alasanCekTotal!!.contains("berbeda", ignoreCase = true))
        assertTrue(draft.adaBagianPerluDicek)
    }

    @Test
    fun parse_spatialBoundingBoxes_mergesLeftNameAndRightPriceIntoSingleItem() {
        val lines = listOf(
            OcrTextLine("SWALAYAN HARAPAN", left = 40, top = 20, right = 340, bottom = 50),
            OcrTextLine("No: STR-889", left = 40, top = 65, right = 200, bottom = 90),
            OcrTextLine("Teh Botol Sosro", left = 40, top = 120, right = 220, bottom = 148),
            OcrTextLine("2 x 4.500  9.000", left = 250, top = 122, right = 460, bottom = 149),
            OcrTextLine("TOTAL", left = 40, top = 180, right = 130, bottom = 210),
            OcrTextLine("Rp 9.000", left = 330, top = 182, right = 460, bottom = 211)
        )

        val parsed = parser.parse(lines)

        assertEquals("STR-889", parsed.draft.kode)
        assertEquals(9_000.0, parsed.draft.totalHarga, 0.01)
        assertEquals(1, parsed.draft.items.size)
        assertEquals("Teh Botol Sosro", parsed.draft.items[0].nama)
        assertEquals(2, parsed.draft.items[0].quantity)
        assertEquals(4_500.0, parsed.draft.items[0].harga, 0.01)
        assertEquals(9_000.0, parsed.draft.items[0].totalHarga, 0.01)
        assertEquals(HighlightCategory.TOTAL, parsed.lineCategories[lines[4]])
        assertEquals(HighlightCategory.ITEM, parsed.lineCategories[lines[2]])
    }
}
