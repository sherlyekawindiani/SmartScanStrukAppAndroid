package com.example.smartscanstruk.ui.main

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Utilitas pemformatan nominal Rupiah dan persentase untuk tampilan Indonesia yang konsisten.
 */
internal object CurrencyFormatter {

    private val indonesianSymbols = DecimalFormatSymbols(Locale.forLanguageTag("id-ID")).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }

    private val integerFormatter = DecimalFormat("#,##0", indonesianSymbols)

    fun formatRupiah(amount: Double): String {
        val rounded = amount.roundToLong()
        val prefix = if (rounded < 0) "-Rp " else "Rp "
        return prefix + integerFormatter.format(abs(rounded))
    }

    fun formatCompactAmount(amount: Double): String {
        val absValue = abs(amount)
        return when {
            absValue >= 1_000_000.0 -> {
                val millions = absValue / 1_000_000.0
                val formatted = if (millions % 1.0 < 0.05) {
                    millions.roundToLong().toString()
                } else {
                    String.format(Locale.forLanguageTag("id-ID"), "%.1f", millions)
                }
                "${formatted}jt"
            }
            absValue >= 1_000.0 -> "${(absValue / 1_000.0).roundToLong()}rb"
            else -> absValue.roundToLong().toString()
        }
    }

    fun formatPercentage(value: Double): String {
        val absValue = abs(value)
        val rounded = absValue.roundToLong()
        return if (abs(absValue - rounded) < 0.05) {
            "$rounded%"
        } else {
            String.format(Locale.forLanguageTag("id-ID"), "%.1f%%", absValue)
        }
    }
}
