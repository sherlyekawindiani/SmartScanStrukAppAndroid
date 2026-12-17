package com.example.smartscanstruk.ocr

import com.example.smartscanstruk.data.model.BarangDraft
import com.example.smartscanstruk.data.model.StrukDraft
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Parser teks struk belanja Indonesia (100% lokal / on-device).
 * Mengubah hasil pengenalan baris teks ML Kit menjadi [StrukDraft] sekaligus mendeteksi
 * field atau item yang meragukan agar pengguna mudah memverifikasinya.
 */
class ReceiptTextParser {

    /**
     * Hasil internal penguraian beserta metadata kategori tiap baris untuk overlay sorotan UI.
     */
    data class ParsedReceipt(
        val draft: StrukDraft,
        val lineCategories: Map<OcrTextLine, HighlightCategory>
    )

    /**
     * Mengurai teks mentah per baris (berguna untuk unit test JVM tanpa objek ML Kit).
     */
    fun parsePlainText(
        rawText: String,
        fotoUri: String? = null,
        fallbackTimestampMillis: Long = System.currentTimeMillis()
    ): StrukDraft {
        val lines = rawText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, text ->
                OcrTextLine(
                    text = text,
                    left = 0,
                    top = index * 30,
                    right = 400,
                    bottom = index * 30 + 24
                )
            }
        return parse(lines, fotoUri, fallbackTimestampMillis).draft
    }

    /**
     * Mengurai daftar [OcrTextLine] menjadi [ParsedReceipt] dengan penggabungan baris visual
     * berdasarkan koordinat Y sehingga nama barang (kiri) dan harga (kanan) menyatu rapi.
     */
    fun parse(
        ocrLines: List<OcrTextLine>,
        fotoUri: String? = null,
        fallbackTimestampMillis: Long = System.currentTimeMillis()
    ): ParsedReceipt {
        val nonBlankLines = ocrLines.filter { it.text.isNotBlank() }
        val visualRows = mergeVisualLines(nonBlankLines)
        val rowStrings = visualRows.map { it.text }

        val dateMatch = extractDate(rowStrings, fallbackTimestampMillis)
        val codeMatch = extractReceiptCode(rowStrings)
        val totalMatch = extractTotalHarga(rowStrings)
        val excludedRowIndices = setOfNotNull(dateMatch.rowIndex, codeMatch?.rowIndex)
        val parsedItems = extractItems(rowStrings, totalMatch?.rowIndex, excludedRowIndices)

        val items = parsedItems.map { it.item }
        val itemsSum = items.sumOf { it.totalHarga }

        // Evaluasi total belanja dan selisih antara jumlah item dengan total pada struk
        val (resolvedTotal, totalDoubt, totalDoubtReason) = evaluateTotalDoubt(
            detectedTotal = totalMatch?.amount,
            totalWasRepaired = totalMatch?.wasRepaired == true,
            items = items,
            itemsSum = itemsSum
        )

        val keterangan = extractStoreHint(rowStrings, parsedItems.firstOrNull()?.startRowIndex)

        val draft = StrukDraft(
            kode = codeMatch?.code.orEmpty(),
            tanggal = dateMatch.timestampMillis,
            totalHarga = resolvedTotal,
            keterangan = keterangan,
            fotoUri = fotoUri,
            items = items,
            perluDicekTotal = totalDoubt,
            alasanCekTotal = totalDoubtReason
        )

        // Petakan kategori sorotan ke masing-masing OcrTextLine asli untuk overlay UI
        val categories = mutableMapOf<OcrTextLine, HighlightCategory>()
        val itemRowMap = mutableMapOf<Int, BarangDraft>()
        parsedItems.forEach { parsed ->
            for (r in parsed.startRowIndex..parsed.endRowIndex) {
                itemRowMap[r] = parsed.item
            }
        }

        visualRows.forEachIndexed { rowIndex, row ->
            val category = when {
                totalMatch?.rowIndex == rowIndex -> HighlightCategory.TOTAL
                dateMatch.rowIndex == rowIndex || codeMatch?.rowIndex == rowIndex -> HighlightCategory.HEADER_KEY
                itemRowMap.containsKey(rowIndex) -> {
                    val item = itemRowMap.getValue(rowIndex)
                    if (item.perluDicek) HighlightCategory.ITEM_WARNING else HighlightCategory.ITEM
                }
                else -> HighlightCategory.TEXT
            }
            row.sourceLines.forEach { line -> categories[line] = category }
        }

        return ParsedReceipt(draft = draft, lineCategories = categories)
    }

    // -------------------------------------------------------------------------
    // 1. Penggabungan Baris Visual (Spatial Line Grouping)
    // -------------------------------------------------------------------------

    private data class VisualRow(
        val text: String,
        val sourceLines: List<OcrTextLine>
    )

    private fun mergeVisualLines(lines: List<OcrTextLine>): List<VisualRow> {
        if (lines.isEmpty()) return emptyList()

        // Jika koordinat bounding box tidak tersedia (semua 0), pertahankan urutan baris apa adanya
        val hasBounds = lines.any { it.bottom > it.top && it.right > it.left }
        if (!hasBounds) {
            return lines.map { VisualRow(it.text.trim().replace(MULTI_SPACE_REGEX, " "), listOf(it)) }
        }

        val sorted = lines.sortedWith(compareBy<OcrTextLine> { it.centerY }.thenBy { it.left })
        val groups = mutableListOf<MutableList<OcrTextLine>>()

        for (line in sorted) {
            val existingGroup = groups.lastOrNull()
            if (existingGroup == null) {
                groups.add(mutableListOf(line))
            } else {
                val anchor = existingGroup.first()
                val avgHeight = existingGroup.map { it.height.coerceAtLeast(12) }.average().toFloat()
                val tolerance = max(10f, min(avgHeight, line.height.coerceAtLeast(12).toFloat()) * 0.55f)
                val sameVisualRow = abs(line.centerY - anchor.centerY) <= tolerance
                if (sameVisualRow) {
                    existingGroup.add(line)
                } else {
                    groups.add(mutableListOf(line))
                }
            }
        }

        return groups.map { group ->
            val ordered = group.sortedBy { it.left }
            val mergedText = ordered.joinToString(" ") { it.text.trim() }
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
            VisualRow(text = mergedText, sourceLines = ordered)
        }.filter { it.text.isNotBlank() }
    }

    // -------------------------------------------------------------------------
    // 2. Deteksi Tanggal Struk
    // -------------------------------------------------------------------------

    private data class DateMatch(val timestampMillis: Long, val rowIndex: Int?)

    private fun extractDate(rows: List<String>, fallbackMillis: Long): DateMatch {
        var bestCandidate: DateMatch? = null

        rows.forEachIndexed { index, rawRow ->
            val row = rawRow.trim()
            val hasDateKeyword = DATE_KEYWORD_REGEX.containsMatchIn(row)
            val parsedMillis = parseDateFromLine(row)
            if (parsedMillis != null) {
                if (hasDateKeyword) {
                    return DateMatch(parsedMillis, index)
                }
                if (bestCandidate == null) {
                    bestCandidate = DateMatch(parsedMillis, index)
                }
            }
        }

        return bestCandidate ?: DateMatch(fallbackMillis, null)
    }

    private fun parseDateFromLine(line: String): Long? {
        val timePair = extractTimeFromLine(line)

        // Format ISO: yyyy-MM-dd atau yyyy/MM/dd
        ISO_DATE_REGEX.find(line)?.let { match ->
            val year = match.groupValues[1].toIntOrNull() ?: return@let
            val month = match.groupValues[2].toIntOrNull() ?: return@let
            val day = match.groupValues[3].toIntOrNull() ?: return@let
            buildValidTimestamp(year, month, day, timePair)?.let { return it }
        }

        // Format umum Indonesia: dd/MM/yyyy, dd-MM-yy, dd.MM.yyyy
        NUMERIC_DATE_REGEX.find(line)?.let { match ->
            val first = match.groupValues[1].toIntOrNull() ?: return@let
            val second = match.groupValues[2].toIntOrNull() ?: return@let
            val rawYear = match.groupValues[3].toIntOrNull() ?: return@let
            val year = if (rawYear < 100) 2000 + rawYear else rawYear
            // Prioritaskan dd/MM/yyyy, namun fallback ke MM/dd/yyyy jika angka tengah > 12
            val (day, month) = if (second > 12 && first in 1..12) {
                second to first
            } else {
                first to second
            }
            buildValidTimestamp(year, month, day, timePair)?.let { return it }
        }

        // Format nama bulan: 16 Des 2026 / 16 Desember 2026
        TEXT_MONTH_DATE_REGEX.find(line)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return@let
            val monthName = match.groupValues[2].lowercase(Locale.ROOT)
            val rawYear = match.groupValues[3].toIntOrNull() ?: return@let
            val year = if (rawYear < 100) 2000 + rawYear else rawYear
            val month = MONTH_NAME_MAP[monthName] ?: return@let
            buildValidTimestamp(year, month, day, timePair)?.let { return it }
        }

        return null
    }

    private fun extractTimeFromLine(line: String): Pair<Int, Int>? {
        val match = TIME_REGEX.find(line) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    private fun buildValidTimestamp(
        year: Int,
        month: Int,
        day: Int,
        timePair: Pair<Int, Int>?
    ): Long? {
        if (year !in 2000..2099 || month !in 1..12 || day !in 1..31) return null
        return runCatching {
            Calendar.getInstance().apply {
                isLenient = false
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, timePair?.first ?: 12)
                set(Calendar.MINUTE, timePair?.second ?: 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }.getOrNull()
    }

    // -------------------------------------------------------------------------
    // 3. Deteksi Kode Struk / Transaksi
    // -------------------------------------------------------------------------

    private data class CodeMatch(val code: String, val rowIndex: Int)

    private fun extractReceiptCode(rows: List<String>): CodeMatch? {
        rows.forEachIndexed { index, rawRow ->
            val row = rawRow.trim()
            if (PHONE_OR_NPWP_REGEX.containsMatchIn(row)) return@forEachIndexed

            LABELED_CODE_REGEX.find(row)?.let { match ->
                val candidate = cleanCodeToken(match.groupValues[1])
                if (isValidReceiptCode(candidate)) {
                    return CodeMatch(candidate, index)
                }
            }
        }

        // Fallback: pola kode berawalan INV/TRX/BON/NOTA atau #12345 atau format 161226/001/045
        rows.forEachIndexed { index, rawRow ->
            val row = rawRow.trim()
            if (PHONE_OR_NPWP_REGEX.containsMatchIn(row)) return@forEachIndexed

            PREFIXED_CODE_REGEX.find(row)?.let { match ->
                val candidate = cleanCodeToken(match.groupValues[1])
                if (isValidReceiptCode(candidate)) {
                    return CodeMatch(candidate, index)
                }
            }

            SLASH_RECEIPT_CODE_REGEX.find(row)?.let { match ->
                val candidate = cleanCodeToken(match.groupValues[1])
                if (isValidReceiptCode(candidate) && parseDateFromLine(candidate) == null) {
                    return CodeMatch(candidate, index)
                }
            }
        }

        return null
    }

    private fun cleanCodeToken(token: String): String =
        token.trim().trimStart('#', ':', '-', '.').trimEnd('.', ',', ';', ':')

    private fun isValidReceiptCode(code: String): Boolean {
        if (code.length !in 3..28) return false
        if (!code.any { it.isDigit() }) return false
        if (TIME_ONLY_REGEX.matches(code)) return false
        if (NUMERIC_DATE_REGEX.matches(code) || ISO_DATE_REGEX.matches(code)) return false
        return true
    }

    // -------------------------------------------------------------------------
    // 4. Deteksi Total Harga
    // -------------------------------------------------------------------------

    private data class TotalMatch(
        val amount: Double,
        val rowIndex: Int,
        val wasRepaired: Boolean,
        val priority: Int
    )

    private fun extractTotalHarga(rows: List<String>): TotalMatch? {
        val candidates = mutableListOf<TotalMatch>()

        rows.forEachIndexed { index, rawRow ->
            val row = rawRow.trim()
            val upper = row.uppercase(Locale.ROOT)
            if (EXCLUDED_TOTAL_LINE_REGEX.containsMatchIn(upper)) return@forEachIndexed

            val priority = when {
                PRIMARY_TOTAL_REGEX.containsMatchIn(upper) -> 3
                SECONDARY_TOTAL_REGEX.containsMatchIn(upper) -> 2
                SUBTOTAL_REGEX.containsMatchIn(upper) -> 1
                else -> 0
            }

            if (priority > 0) {
                // Cari nominal pada baris yang sama, atau baris berikutnya jika angka berada di bawah label
                val amountOnLine = extractLastAmountInLine(row)
                if (amountOnLine != null && amountOnLine.value > 0) {
                    candidates.add(TotalMatch(amountOnLine.value, index, amountOnLine.wasRepaired, priority))
                } else if (index + 1 < rows.size) {
                    val nextRowAmount = extractLastAmountInLine(rows[index + 1])
                    if (nextRowAmount != null && nextRowAmount.value > 0) {
                        candidates.add(TotalMatch(nextRowAmount.value, index + 1, nextRowAmount.wasRepaired, priority))
                    }
                }
            }
        }

        // Pilih prioritas tertinggi; jika sama, pilih kemunculan paling bawah (grand total biasanya di bawah)
        candidates.maxWithOrNull(compareBy<TotalMatch> { it.priority }.thenBy { it.rowIndex })
            ?.let { return it }

        // Fallback terakhir: jika ada TUNAI dan KEMBALI, hitung total = tunai - kembali
        var cashAmount: ParsedAmount? = null
        var cashIndex = -1
        var changeAmount: ParsedAmount? = null
        rows.forEachIndexed { index, row ->
            val upper = row.uppercase(Locale.ROOT)
            if (CASH_KEYWORD_REGEX.containsMatchIn(upper)) {
                extractLastAmountInLine(row)?.let {
                    cashAmount = it
                    cashIndex = index
                }
            } else if (CHANGE_KEYWORD_REGEX.containsMatchIn(upper)) {
                extractLastAmountInLine(row)?.let { changeAmount = it }
            }
        }
        val cash = cashAmount
        if (cash != null && cash.value > 0) {
            val change = changeAmount?.value ?: 0.0
            val net = (cash.value - change).coerceAtLeast(0.0)
            if (net > 0) {
                return TotalMatch(
                    amount = net,
                    rowIndex = cashIndex,
                    wasRepaired = cash.wasRepaired || (changeAmount?.wasRepaired == true),
                    priority = 0
                )
            }
        }

        return null
    }

    // -------------------------------------------------------------------------
    // 5. Deteksi Daftar Barang & Evaluasi Keraguan
    // -------------------------------------------------------------------------

    private data class ParsedItemRow(
        val item: BarangDraft,
        val startRowIndex: Int,
        val endRowIndex: Int
    )

    private fun extractItems(
        rows: List<String>,
        totalRowIndex: Int?,
        excludedRowIndices: Set<Int>
    ): List<ParsedItemRow> {
        val result = mutableListOf<ParsedItemRow>()
        val limitIndex = totalRowIndex?.let { min(rows.size, it) } ?: rows.size
        var i = 0

        while (i < limitIndex) {
            val row = rows[i].trim()
            if (i in excludedRowIndices || shouldSkipNonItemLine(row)) {
                i++
                continue
            }

            // Coba pola 1 baris terlebih dahulu
            val singleLineItem = parseSingleLineItem(row)
            if (singleLineItem != null) {
                result.add(ParsedItemRow(singleLineItem, i, i))
                i++
                continue
            }

            // Coba pola 2 baris: Baris i = Nama barang, Baris i+1 = Qty x Harga Total
            if (i + 1 < limitIndex &&
                (i + 1) !in excludedRowIndices &&
                looksLikeStandaloneItemName(row)
            ) {
                val nextRow = rows[i + 1].trim()
                val detail = parseTwoLineItemDetail(row, nextRow)
                if (detail != null) {
                    result.add(ParsedItemRow(detail, i, i + 1))
                    i += 2
                    continue
                }
            }

            i++
        }

        return result
    }

    private fun shouldSkipNonItemLine(row: String): Boolean {
        if (row.length < 2) return true
        val upper = row.uppercase(Locale.ROOT)
        if (NON_ITEM_KEYWORD_REGEX.containsMatchIn(upper)) return true
        if (PHONE_OR_NPWP_REGEX.containsMatchIn(upper)) return true
        if (SEPARATOR_LINE_REGEX.matches(row)) return true
        if (parseDateFromLine(row) != null && !ITEM_QTY_PRICE_HINT_REGEX.containsMatchIn(row)) return true
        return false
    }

    private fun looksLikeStandaloneItemName(row: String): Boolean {
        if (shouldSkipNonItemLine(row)) return false
        if (!row.any { it.isLetter() }) return false
        // Pastikan bukan baris yang sudah berakhir dengan harga
        return extractTrailingAmounts(row).isEmpty()
    }

    private fun parseSingleLineItem(row: String): BarangDraft? {
        // Pola A: "Nama Barang  2 x 17.500  35.000" atau "Nama Barang  2x3500"
        QTY_X_PRICE_LINE_REGEX.find(row)?.let { match ->
            val rawName = match.groupValues[1].trim()
            val qtyRaw = match.groupValues[2]
            val unitRaw = match.groupValues[3]
            val totalRaw = match.groupValues.getOrNull(4).orEmpty()

            if (!isValidItemName(rawName)) return@let

            val qtyResult = parseQuantityToken(qtyRaw)
            val unitParsed = parseAmountToken(unitRaw)
            val totalParsed = if (totalRaw.isNotBlank()) parseAmountToken(totalRaw) else null

            if (qtyResult != null && unitParsed != null) {
                val qty = qtyResult.value
                val unitPrice = unitParsed.value
                val totalPrice = totalParsed?.value ?: (qty * unitPrice)
                val repaired = qtyResult.wasRepaired || unitParsed.wasRepaired || (totalParsed?.wasRepaired == true)
                return buildValidatedItem(rawName, qty, unitPrice, totalPrice, repaired)
            }
        }

        // Pola B: "2 Indomie Goreng 7.000" atau "2x Indomie Goreng 7.000"
        LEADING_QTY_LINE_REGEX.find(row)?.let { match ->
            val qtyRaw = match.groupValues[1]
            val middleAndPrice = match.groupValues[2].trim()
            val trailingAmounts = extractTrailingAmounts(middleAndPrice)
            if (trailingAmounts.size == 1) {
                val priceToken = trailingAmounts.first()
                val rawName = middleAndPrice.substring(0, priceToken.startIndex).trim()
                val qtyResult = parseQuantityToken(qtyRaw)
                if (qtyResult != null && isValidItemName(rawName) && priceToken.parsed.value > 0) {
                    val qty = qtyResult.value
                    val totalPrice = priceToken.parsed.value
                    val unitPrice = if (qty > 0) totalPrice / qty else totalPrice
                    return buildValidatedItem(
                        rawName = rawName,
                        qty = qty,
                        unitPrice = unitPrice,
                        totalPrice = totalPrice,
                        priceWasRepaired = qtyResult.wasRepaired || priceToken.parsed.wasRepaired
                    )
                }
            }
        }

        // Pola C: Trailing numbers di akhir baris
        val trailingAmounts = extractTrailingAmounts(row)
        if (trailingAmounts.isEmpty()) return null

        // Sub-pola C1: "... QTY  UNIT_PRICE  TOTAL" (3 angka berurutan di kanan)
        if (trailingAmounts.size >= 3) {
            val last3 = trailingAmounts.takeLast(3)
            val qtyCandidate = last3[0]
            val unitCandidate = last3[1]
            val totalCandidate = last3[2]
            val rawName = row.substring(0, qtyCandidate.startIndex)
                .replace(UNIT_SUFFIX_REGEX, "")
                .trim()

            val qtyInt = qtyCandidate.parsed.value.roundToLong().toInt()
            if (isValidItemName(rawName) &&
                qtyInt in 1..999 &&
                !qtyCandidate.hasCurrencyOrSeparator &&
                unitCandidate.parsed.value >= 100.0
            ) {
                val repaired = qtyCandidate.parsed.wasRepaired ||
                    unitCandidate.parsed.wasRepaired ||
                    totalCandidate.parsed.wasRepaired
                return buildValidatedItem(
                    rawName = rawName,
                    qty = qtyInt,
                    unitPrice = unitCandidate.parsed.value,
                    totalPrice = totalCandidate.parsed.value,
                    priceWasRepaired = repaired
                )
            }
        }

        // Sub-pola C2: "... QTY  TOTAL" atau "Nama Barang  HARGA"
        val lastToken = trailingAmounts.last()
        // Abaikan jika token terakhir tampak seperti ukuran barang ("2L", "500ml") yang gagal jadi harga
        if (lastToken.parsed.value <= 0.0) return null

        val nameEndIndex = if (trailingAmounts.size >= 2) {
            val prev = trailingAmounts[trailingAmounts.size - 2]
            val prevQty = prev.parsed.value.roundToLong().toInt()
            if (!prev.hasCurrencyOrSeparator && prevQty in 1..99) {
                val rawName = row.substring(0, prev.startIndex)
                    .replace(UNIT_SUFFIX_REGEX, "")
                    .trim()
                if (isValidItemName(rawName)) {
                    val total = lastToken.parsed.value
                    val unit = total / prevQty
                    return buildValidatedItem(
                        rawName = rawName,
                        qty = prevQty,
                        unitPrice = unit,
                        totalPrice = total,
                        priceWasRepaired = prev.parsed.wasRepaired || lastToken.parsed.wasRepaired
                    )
                }
            }
            lastToken.startIndex
        } else {
            lastToken.startIndex
        }

        val rawName = row.substring(0, nameEndIndex).trim()
        if (!isValidItemName(rawName)) return null

        return buildValidatedItem(
            rawName = rawName,
            qty = 1,
            unitPrice = lastToken.parsed.value,
            totalPrice = lastToken.parsed.value,
            priceWasRepaired = lastToken.parsed.wasRepaired
        )
    }

    private fun parseTwoLineItemDetail(nameRow: String, detailRow: String): BarangDraft? {
        if (!isValidItemName(nameRow)) return null

        // Pola 1: "2 x 17.500  35.000" atau "2 PCS 17.500 35.000" atau "2 x 17.500"
        TWO_LINE_QTY_PRICE_REGEX.find(detailRow)?.let { match ->
            val qtyResult = parseQuantityToken(match.groupValues[1]) ?: return@let
            val unitParsed = parseAmountToken(match.groupValues[2]) ?: return@let
            val totalRaw = match.groupValues.getOrNull(3).orEmpty()
            val totalParsed = if (totalRaw.isNotBlank()) parseAmountToken(totalRaw) else null

            val total = totalParsed?.value ?: (qtyResult.value * unitParsed.value)
            val repaired = qtyResult.wasRepaired || unitParsed.wasRepaired || (totalParsed?.wasRepaired == true)
            return buildValidatedItem(nameRow, qtyResult.value, unitParsed.value, total, repaired)
        }

        // Pola 2: "17.500 x 2  35.000"
        TWO_LINE_PRICE_QTY_REGEX.find(detailRow)?.let { match ->
            val unitParsed = parseAmountToken(match.groupValues[1]) ?: return@let
            val qtyResult = parseQuantityToken(match.groupValues[2]) ?: return@let
            val totalRaw = match.groupValues.getOrNull(3).orEmpty()
            val totalParsed = if (totalRaw.isNotBlank()) parseAmountToken(totalRaw) else null

            val total = totalParsed?.value ?: (qtyResult.value * unitParsed.value)
            val repaired = qtyResult.wasRepaired || unitParsed.wasRepaired || (totalParsed?.wasRepaired == true)
            return buildValidatedItem(nameRow, qtyResult.value, unitParsed.value, total, repaired)
        }

        return null
    }

    private fun isValidItemName(rawName: String): Boolean {
        val cleaned = rawName.trim().trim('-', '*', '.', ':', '|')
        if (cleaned.length < 2) return false
        if (!cleaned.any { it.isLetter() }) return false
        val upper = cleaned.uppercase(Locale.ROOT)
        if (NON_ITEM_KEYWORD_REGEX.containsMatchIn(upper)) return false
        if (ADDRESS_HINT_REGEX.containsMatchIn(upper)) return false
        return true
    }

    /**
     * Membangun [BarangDraft] dan mengevaluasi kondisi yang perlu ditandai `perluDicek = true`
     * beserta alasan singkat yang mudah dipahami pengguna.
     */
    private fun buildValidatedItem(
        rawName: String,
        qty: Int,
        unitPrice: Double,
        totalPrice: Double,
        priceWasRepaired: Boolean
    ): BarangDraft {
        val cleanName = rawName.trim().replace(MULTI_SPACE_REGEX, " ")
        val reasons = mutableListOf<String>()

        // 1. Deteksi nama barang singkatan atau terpotong (contoh: 'Mnyk grg 2L', 'Brs Pndn')
        if (isAbbreviatedOrUnclearName(cleanName)) {
            reasons.add("Nama barang tampak disingkat (\"$cleanName\"), pastikan mudah dikenali")
        }

        // 2. Deteksi kuantitas tidak valid
        if (qty <= 0) {
            reasons.add("Jumlah barang tidak terbaca jelas")
        }

        // 3. Deteksi harga satuan / total yang kurang jelas atau hasil koreksi OCR
        if (unitPrice <= 0.0 || totalPrice <= 0.0) {
            reasons.add("Harga satuan atau total barang belum terbaca jelas")
        } else {
            if (priceWasRepaired) {
                reasons.add("Angka harga kurang jelas pada foto, mohon cek nominalnya")
            }
            if (unitPrice < 100.0 || totalPrice < 100.0) {
                reasons.add("Nominal harga tampak sangat kecil, pastikan angka nol tidak terpotong")
            }
            val expectedTotal = qty * unitPrice
            if (qty > 0 && abs(expectedTotal - totalPrice) > 50.0) {
                reasons.add("Hitungan $qty x ${formatRupiahSimple(unitPrice)} berbeda dengan total item")
            }
        }

        return BarangDraft(
            nama = cleanName,
            quantity = qty.coerceAtLeast(1),
            harga = unitPrice.coerceAtLeast(0.0),
            totalHarga = totalPrice.coerceAtLeast(0.0),
            perluDicek = reasons.isNotEmpty(),
            alasanCek = reasons.takeIf { it.isNotEmpty() }?.joinToString("; ")
        )
    }

    /**
     * Mendeteksi apakah nama barang mengandung singkatan khas struk kasir
     * seperti "Mnyk grg 2L", "Brs Pndn", "Sbn Mnd", atau tanda baca hasil OCR kasar.
     */
    internal fun isAbbreviatedOrUnclearName(name: String): Boolean {
        if (name.length < 3) return true
        if (SUSPICIOUS_NAME_CHAR_REGEX.containsMatchIn(name)) return true

        val words = name.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        for (rawWord in words) {
            val hasTrailingDot = rawWord.endsWith('.') && rawWord.length >= 3
            val cleanWord = rawWord.trim('.', ',', '-', '/', '(', ')')
            if (cleanWord.isEmpty()) continue

            // Abaikan token angka atau satuan ukuran seperti "2L", "500ml", "1kg", "pcs"
            if (QUANTITY_OR_UNIT_WORD_REGEX.matches(cleanWord)) continue
            if (cleanWord.all { it.isDigit() }) continue

            val lower = cleanWord.lowercase(Locale.ROOT)
            if (KNOWN_ABBREVIATION_WORDS.contains(lower)) return true
            if (hasTrailingDot && lower.any { it.isLetter() }) return true

            // Kata >= 3 huruf tanpa huruf vokal sama sekali umumnya singkatan (mnyk, grg, brs, sbn, tpng)
            val lettersOnly = lower.filter { it in 'a'..'z' }
            if (lettersOnly.length >= 3 && lettersOnly.none { it in VOWELS }) {
                return true
            }
        }
        return false
    }

    /**
     * Mengevaluasi konsistensi total belanja dengan akumulasi harga seluruh item.
     */
    private fun evaluateTotalDoubt(
        detectedTotal: Double?,
        totalWasRepaired: Boolean,
        items: List<BarangDraft>,
        itemsSum: Double
    ): Triple<Double, Boolean, String?> {
        if (detectedTotal == null || detectedTotal <= 0.0) {
            return if (itemsSum > 0.0) {
                Triple(
                    itemsSum,
                    true,
                    "Total struk tidak terbaca jelas; sementara dihitung dari jumlah item"
                )
            } else {
                Triple(0.0, true, "Total belanja tidak terbaca jelas, mohon isi manual")
            }
        }

        val reasons = mutableListOf<String>()
        if (totalWasRepaired) {
            reasons.add("Angka total pada struk kurang jelas")
        }
        if (detectedTotal < 100.0) {
            reasons.add("Nominal total tampak sangat kecil, periksa angka nol")
        }

        if (items.isNotEmpty() && abs(itemsSum - detectedTotal) > 100.0) {
            reasons.add(
                "Jumlah item (${formatRupiahSimple(itemsSum)}) berbeda dengan total struk (${formatRupiahSimple(detectedTotal)})"
            )
        } else if (items.isEmpty()) {
            reasons.add("Daftar barang belum terbaca, periksa dan lengkapi item belanja")
        }

        return Triple(
            detectedTotal,
            reasons.isNotEmpty(),
            reasons.takeIf { it.isNotEmpty() }?.joinToString("; ")
        )
    }

    // -------------------------------------------------------------------------
    // 6. Parsing Nominal Rupiah & Kuantitas
    // -------------------------------------------------------------------------

    internal data class ParsedAmount(val value: Double, val wasRepaired: Boolean)
    private data class TrailingAmount(
        val startIndex: Int,
        val endIndex: Int,
        val parsed: ParsedAmount,
        val hasCurrencyOrSeparator: Boolean
    )

    private data class ParsedQuantity(val value: Int, val wasRepaired: Boolean)

    private fun extractLastAmountInLine(line: String): ParsedAmount? =
        extractTrailingAmounts(line).lastOrNull()?.parsed

    private fun extractTrailingAmounts(line: String): List<TrailingAmount> {
        val matches = AMOUNT_CANDIDATE_REGEX.findAll(line).toList()
        val parsedList = mutableListOf<TrailingAmount>()

        for (match in matches) {
            val token = match.value
            val beforeIndex = match.range.first - 1
            if (beforeIndex >= 0) {
                val prevChar = line[beforeIndex]
                // Abaikan angka yang menempel pada huruf/tanda hubung/slash (mis. "INV-0092", "STR-889", "B200")
                if (prevChar.isLetter() || prevChar == '-' || prevChar == '/' || prevChar == '#') {
                    continue
                }
            }
            // Abaikan token yang menempel langsung pada satuan seperti "600ml" atau "2L" atau tanggal
            val afterIndex = match.range.last + 1
            if (afterIndex < line.length && line[afterIndex].isLetter()) continue
            if (afterIndex < line.length && (line[afterIndex] == '/' || line[afterIndex] == '%')) continue

            val parsed = parseAmountToken(token) ?: continue
            val hasCurrencyOrSeparator = token.contains("rp", ignoreCase = true) ||
                token.contains('.') ||
                token.contains(',')
            parsedList.add(
                TrailingAmount(
                    startIndex = match.range.first,
                    endIndex = match.range.last + 1,
                    parsed = parsed,
                    hasCurrencyOrSeparator = hasCurrencyOrSeparator
                )
            )
        }

        // Ambil kelompok angka yang berada di sisi kanan baris (setelah nama item)
        if (parsedList.isEmpty()) return emptyList()
        val rightCluster = mutableListOf(parsedList.last())
        for (idx in parsedList.size - 2 downTo 0) {
            val current = parsedList[idx]
            val next = rightCluster.first()
            val gap = line.substring(current.endIndex, next.startIndex).trim()
            val isNumericClusterGap = gap.isEmpty() ||
                gap.equals("x", ignoreCase = true) ||
                gap == "*" ||
                gap == "@" ||
                UNIT_WORD_ONLY_REGEX.matches(gap)
            if (isNumericClusterGap) {
                rightCluster.add(0, current)
            } else {
                break
            }
        }
        return rightCluster
    }

    internal fun parseAmountToken(rawToken: String): ParsedAmount? {
        var cleaned = rawToken.trim()
            .replace(CURRENCY_PREFIX_REGEX, "")
            .replace(",-", "")
            .replace(".-", "")
            .trim()
        if (cleaned.isEmpty()) return null

        var wasRepaired = false
        val hasInvalidAlpha = cleaned.any { it.isLetter() }
        if (hasInvalidAlpha) {
            val digitsCount = cleaned.count { it.isDigit() }
            val alphaCount = cleaned.count { it.isLetter() }
            val hasPriceContext = rawToken.contains("rp", ignoreCase = true) ||
                cleaned.contains('.') ||
                cleaned.contains(',')
            // Hanya perbaiki karakter mirip angka jika konteksnya jelas angka harga
            if (digitsCount >= 2 || (hasPriceContext && digitsCount >= 1 && alphaCount <= 3)) {
                val repaired = buildString {
                    for (ch in cleaned) {
                        when (ch) {
                            'O', 'o', 'D' -> { append('0'); wasRepaired = true }
                            'l', 'I', '|' -> { append('1'); wasRepaired = true }
                            'S', 's' -> { append('5'); wasRepaired = true }
                            'B' -> { append('8'); wasRepaired = true }
                            else -> append(ch)
                        }
                    }
                }
                cleaned = repaired
            } else {
                return null
            }
        }

        if (cleaned.any { !it.isDigit() && it != '.' && it != ',' }) return null

        // Tangani desimal di akhir seperti ",00" atau ".00"
        val decimalSuffixMatch = DECIMAL_SUFFIX_REGEX.find(cleaned)
        val normalizedIntegerPart = if (decimalSuffixMatch != null && (cleaned.count { it == '.' || it == ',' } >= 1)) {
            val prefix = cleaned.substring(0, decimalSuffixMatch.range.first)
            if (prefix.isNotEmpty()) {
                val digitsOnly = prefix.filter { it.isDigit() }
                val decimalDigits = decimalSuffixMatch.groupValues[1]
                return ParsedAmount("$digitsOnly.$decimalDigits".toDoubleOrNull() ?: return null, wasRepaired)
            }
            cleaned
        } else {
            cleaned
        }

        // Validasi format pemisah ribuan Indonesia (mis. 35.000 atau 1.250.000 atau 35,000)
        val dots = normalizedIntegerPart.count { it == '.' }
        val commas = normalizedIntegerPart.count { it == ',' }
        val numericValue = when {
            dots == 0 && commas == 0 -> normalizedIntegerPart.toDoubleOrNull()
            dots > 0 && commas == 0 -> {
                val parts = normalizedIntegerPart.split('.')
                if (parts.drop(1).all { it.length == 3 }) {
                    parts.joinToString("").toDoubleOrNull()
                } else {
                    normalizedIntegerPart.toDoubleOrNull()
                }
            }
            commas > 0 && dots == 0 -> {
                val parts = normalizedIntegerPart.split(',')
                if (parts.drop(1).all { it.length == 3 }) {
                    parts.joinToString("").toDoubleOrNull()
                } else {
                    normalizedIntegerPart.replace(',', '.').toDoubleOrNull()
                }
            }
            else -> normalizedIntegerPart.filter { it.isDigit() }.toDoubleOrNull()
        } ?: return null

        return ParsedAmount(numericValue, wasRepaired)
    }

    private fun parseQuantityToken(rawToken: String): ParsedQuantity? {
        val trimmed = rawToken.trim()
        var repaired = false
        val normalized = if (trimmed.all { it.isDigit() }) {
            trimmed
        } else {
            buildString {
                for (ch in trimmed) {
                    when (ch) {
                        'O', 'o' -> { append('0'); repaired = true }
                        'l', 'I', '|' -> { append('1'); repaired = true }
                        'S', 's' -> { append('5'); repaired = true }
                        else -> append(ch)
                    }
                }
            }
        }
        val qty = normalized.toIntOrNull() ?: return null
        if (qty !in 1..999) return null
        return ParsedQuantity(qty, repaired)
    }

    private fun extractStoreHint(rows: List<String>, firstItemRowIndex: Int?): String {
        val headerLimit = (firstItemRowIndex ?: 3).coerceAtMost(3)
        for (i in 0 until headerLimit) {
            val candidate = rows.getOrNull(i)?.trim().orEmpty()
            val upper = candidate.uppercase(Locale.ROOT)
            if (candidate.length in 3..45 &&
                candidate.any { it.isLetter() } &&
                !PHONE_OR_NPWP_REGEX.containsMatchIn(upper) &&
                !ADDRESS_HINT_REGEX.containsMatchIn(upper) &&
                parseDateFromLine(candidate) == null &&
                !NON_ITEM_KEYWORD_REGEX.containsMatchIn(upper)
            ) {
                return candidate.take(StrukDraft.MAX_KETERANGAN_LENGTH)
            }
        }
        return ""
    }

    private fun formatRupiahSimple(amount: Double): String {
        val symbols = DecimalFormatSymbols(Locale.forLanguageTag("id-ID")).apply {
            groupingSeparator = '.'
            decimalSeparator = ','
        }
        val formatter = DecimalFormat("#,##0", symbols)
        return "Rp " + formatter.format(amount.roundToLong())
    }

    companion object {
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val VOWELS = setOf('a', 'i', 'u', 'e', 'o')

        // Tanggal & Waktu
        private val DATE_KEYWORD_REGEX = Regex("""\b(TGL|TANGGAL|DATE|WAKTU|TIME)\b""", RegexOption.IGNORE_CASE)
        private val ISO_DATE_REGEX = Regex("""(?<!\d)(20\d{2})[/.\-](\d{1,2})[/.\-](\d{1,2})(?!\d)""")
        private val NUMERIC_DATE_REGEX = Regex("""(?<!\d)(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{2,4})(?!\d)""")
        private val TEXT_MONTH_DATE_REGEX = Regex(
            """(?<!\d)(\d{1,2})\s+(jan(?:uari|uary)?|feb(?:ruari|ruary)?|mar(?:et|ch)?|apr(?:il)?|mei|may|jun(?:i|e)?|jul(?:i|y)?|agu(?:stus)?|ags|aug(?:ust)?|sep(?:t(?:ember)?)?|okt(?:ober)?|oct(?:ober)?|nov(?:ember)?|nop(?:ember)?|des(?:ember)?|dec(?:ember)?)\s+(\d{2,4})(?!\d)""",
            RegexOption.IGNORE_CASE
        )
        private val TIME_REGEX = Regex("""(?<!\d)([01]?\d|2[0-3])[:.]([0-5]\d)(?:[:.][0-5]\d)?(?!\d)""")
        private val TIME_ONLY_REGEX = Regex("""^\d{1,2}[:.]\d{2}([:.]\d{2})?$""")

        private val MONTH_NAME_MAP = mapOf(
            "jan" to 1, "januari" to 1, "january" to 1,
            "feb" to 2, "februari" to 2, "february" to 2,
            "mar" to 3, "maret" to 3, "march" to 3,
            "apr" to 4, "april" to 4,
            "mei" to 5, "may" to 5,
            "jun" to 6, "juni" to 6, "june" to 6,
            "jul" to 7, "juli" to 7, "july" to 7,
            "agu" to 8, "ags" to 8, "agustus" to 8, "aug" to 8, "august" to 8,
            "sep" to 9, "sept" to 9, "september" to 9,
            "okt" to 10, "oktober" to 10, "oct" to 10, "october" to 10,
            "nov" to 11, "nop" to 11, "november" to 11,
            "des" to 12, "desember" to 12, "dec" to 12, "december" to 12
        )

        // Kode Struk
        private val LABELED_CODE_REGEX = Regex(
            """\b(?:NO\.?\s*(?:STRUK|NOTA|BON|TRANSAKSI|TRX|FAKTUR|REF|ORDER|RECEIPT|INV(?:OICE)?)|KODE\s*(?:STRUK|TRANSAKSI)?|TRX\s*(?:ID|NO)?|INV(?:OICE)?|FAKTUR|NOTA|BON|REF(?:ERENSI)?)\s*[:#=\-.]?\s*([A-Z0-9][A-Z0-9\-/_.]{2,26})""",
            RegexOption.IGNORE_CASE
        )
        private val PREFIXED_CODE_REGEX = Regex(
            """(?:^|\s)(#?[A-Z]{2,5}[-/]?[0-9][A-Z0-9\-/]{2,22}|#[0-9][0-9A-Z\-]{2,18})(?=\s|$)""",
            RegexOption.IGNORE_CASE
        )
        private val SLASH_RECEIPT_CODE_REGEX = Regex("""(?:^|\s)(\d{4,8}/\d{2,5}/\d{2,5})(?=\s|$)""")

        // Total & Pembayaran
        private val EXCLUDED_TOTAL_LINE_REGEX = Regex(
            """\b(TOTAL\s*(?:ITEM|QTY|BARANG|DISKON|HEMAT|POTONGAN|POIN|PPN)|JUMLAH\s*(?:ITEM|QTY|BARANG))\b"""
        )
        private val PRIMARY_TOTAL_REGEX = Regex(
            """\b(GRAND\s*TOTAL|TOTAL\s*BELANJA|TOTAL\s*BAYAR|TOTAL\s*HARGA|TOTAL\s*TAGIHAN|JUMLAH\s*BAYAR|TOTAL\s*NETTO)\b"""
        )
        private val SECONDARY_TOTAL_REGEX = Regex("""\b(TOTAL|TAGIHAN|JML\s*BAYAR)\b""")
        private val SUBTOTAL_REGEX = Regex("""\b(SUB\s*-?\s*TOTAL)\b""")
        private val CASH_KEYWORD_REGEX = Regex("""\b(TUNAI|CASH|BAYAR)\b""")
        private val CHANGE_KEYWORD_REGEX = Regex("""\b(KEMBALI(?:AN)?|CHANGE)\b""")

        // Filter Non-Item
        private val NON_ITEM_KEYWORD_REGEX = Regex(
            """\b(SUB\s*-?\s*TOTAL|TOTAL|GRAND\s*TOTAL|TUNAI|CASH|KEMBALI(?:AN)?|CHANGE|DEBIT|KREDIT|CREDIT|QRIS|GOPAY|OVO|DANA|SHOPEEPAY|TRANSFER|PPN|PAJAK|TAX|DISKON|DISC|POTONGAN|HEMAT|VOUCHER|POIN|MEMBER|CARD|KARTU|BAYAR|TAGIHAN|ONGKIR|ADMIN|BIAYA\s*LAYANAN|KASIR|CASHIER|OPERATOR|SHIFT|TANGGAL|TGL|DATE|WAKTU|STRUK|NOTA|BON|KODE|FAKTUR|INVOICE|TERIMA\s*KASIH|THANK\s*YOU|SELAMAT|LAYANAN\s*KONSUMEN|CALL\s*CENTER|BARANG\s*YANG\s*SUDAH|WIFI|PASSWORD|DPP)\b"""
        )
        private val PHONE_OR_NPWP_REGEX = Regex("""\b(NPWP|TELP|TLP|PHONE|FAX|WA|HP|HOTLINE)\b""")
        private val ADDRESS_HINT_REGEX = Regex("""\b(JL\.?|JALAN|RAYA|BLOK|KOTA|KEC\.?|KAB\.?|PROV|NO\.\s*\d{1,4}\s*,)\b""")
        private val SEPARATOR_LINE_REGEX = Regex("""^[\s=\-*_~.:|/\\]+$""")
        private val ITEM_QTY_PRICE_HINT_REGEX = Regex("""\d+\s*[xX*@]\s*\d+""")

        // Pola Item
        private val QTY_X_PRICE_LINE_REGEX = Regex(
            """^(.+?)\s+(\d+|[OlIS]{1,2})\s*[xX*@]\s*((?:Rp\.?\s*)?[0-9OlIS.,]+)(?:\s+((?:Rp\.?\s*)?[0-9OlIS.,]+))?\s*$""",
            RegexOption.IGNORE_CASE
        )
        private val LEADING_QTY_LINE_REGEX = Regex(
            """^(\d{1,2})\s*(?:x|pcs|bks|btl)?\s+(.+)$""",
            RegexOption.IGNORE_CASE
        )
        private val TWO_LINE_QTY_PRICE_REGEX = Regex(
            """^\s*(\d+|[OlIS]{1,2})\s*(?:[xX*@]|pcs|bks|btl|kg|gr|g|ml|ltr|l|pack|box|dus|unit)?\s*[xX*@]?\s*((?:Rp\.?\s*)?[0-9OlIS.,]+)(?:\s+((?:Rp\.?\s*)?[0-9OlIS.,]+))?\s*$""",
            RegexOption.IGNORE_CASE
        )
        private val TWO_LINE_PRICE_QTY_REGEX = Regex(
            """^\s*((?:Rp\.?\s*)?[0-9OlIS.,]+)\s*[xX*@]\s*(\d+|[OlIS]{1,2})(?:\s+((?:Rp\.?\s*)?[0-9OlIS.,]+))?\s*$""",
            RegexOption.IGNORE_CASE
        )

        // Parsing Nominal & Deteksi Singkatan
        private val CURRENCY_PREFIX_REGEX = Regex("""^(?:Rp\.?|IDR)\s*""", RegexOption.IGNORE_CASE)
        private val DECIMAL_SUFFIX_REGEX = Regex("""[.,](\d{2})$""")
        private val AMOUNT_CANDIDATE_REGEX = Regex(
            """(?:(?:Rp\.?|IDR)\s*)?[0-9][0-9OlIS.,]*""",
            RegexOption.IGNORE_CASE
        )
        private val UNIT_SUFFIX_REGEX = Regex("""\b(?:pcs|bks|btl|pack|box|dus|unit)\s*$""", RegexOption.IGNORE_CASE)
        private val UNIT_WORD_ONLY_REGEX = Regex("""^(?:pcs|bks|btl|kg|gr|g|ml|ltr|l|pack|box|dus|unit)$""", RegexOption.IGNORE_CASE)
        private val QUANTITY_OR_UNIT_WORD_REGEX = Regex("""^\d+(?:[.,]\d+)?\s*(?:ml|l|ltr|liter|g|gr|gram|kg|oz|pcs|bks|btl|pack|box|dus|cm|mm|x)?$""", RegexOption.IGNORE_CASE)
        private val SUSPICIOUS_NAME_CHAR_REGEX = Regex("""[~_|?*]""")

        private val KNOWN_ABBREVIATION_WORDS = setOf(
            "mnyk", "grg", "brs", "sbn", "tpg", "tpng", "trg", "gla", "psr",
            "kcp", "bwg", "mrh", "pth", "aym", "dgg", "tlr", "ssu", "krt",
            "pndn", "wng", "btr", "kcl", "bsr", "sdg", "mnd", "cuc", "cuci",
            "btl", "bks", "kmas", "km", "bumbu", "syur", "syr", "grm", "mns",
            "pds", "tmb", "klg", "pkt", "rnc", "sct", "sachet", "pck"
        )
    }
}
