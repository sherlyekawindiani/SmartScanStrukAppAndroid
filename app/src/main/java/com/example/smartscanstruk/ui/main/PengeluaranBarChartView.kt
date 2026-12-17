package com.example.smartscanstruk.ui.main

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import com.google.android.material.color.MaterialColors
import kotlin.math.max

/**
 * Komponen grafik batang ringan untuk menampilkan tren pengeluaran harian atau bulanan.
 */
class PengeluaranBarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var points: List<ChartPoint> = emptyList()

    private val density = resources.displayMetrics.density

    private val colorPrimary = MaterialColors.getColor(
        this,
        androidx.appcompat.R.attr.colorPrimary
    )
    private val colorBarInactive = MaterialColors.getColor(
        this,
        com.google.android.material.R.attr.colorPrimaryContainer
    )
    private val colorLabelMuted = MaterialColors.getColor(
        this,
        com.google.android.material.R.attr.colorOnSurfaceVariant
    )
    private val colorBaseline = MaterialColors.getColor(
        this,
        com.google.android.material.R.attr.colorOutlineVariant
    )

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorBaseline
        strokeWidth = 1f * density
        style = Paint.Style.STROKE
    }

    private val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorLabelMuted
        textSize = spToPx(11f)
        textAlign = Paint.Align.CENTER
    }

    private val valueLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorPrimary
        textSize = spToPx(10f)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)

    private val barRect = RectF()
    private val barPath = Path()
    private val cornerRadius = 6f * density
    private val minBarHeight = 4f * density

    fun setData(chartPoints: List<ChartPoint>) {
        points = chartPoints
        contentDescription = if (chartPoints.isEmpty()) {
            "Grafik tren pengeluaran kosong"
        } else {
            val summary = chartPoints.joinToString(", ") {
                "${it.label}: ${CurrencyFormatter.formatRupiah(it.amount)}"
            }
            "Grafik tren pengeluaran: $summary"
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = (120f * density).toInt() + paddingTop + paddingBottom
        val measuredWidth = resolveSize(suggestedMinimumWidth, widthMeasureSpec)
        val measuredHeight = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(measuredWidth, measuredHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.isEmpty()) return

        val contentLeft = paddingLeft.toFloat()
        val contentRight = (width - paddingRight).toFloat()
        val contentTop = paddingTop.toFloat() + 18f * density
        val labelAreaHeight = 22f * density
        val baselineY = (height - paddingBottom).toFloat() - labelAreaHeight
        val availableWidth = contentRight - contentLeft
        val availableBarHeight = max(0f, baselineY - contentTop)

        if (availableWidth <= 0f || availableBarHeight <= 0f) return

        // Garis dasar tipis di bawah batang grafik
        canvas.drawLine(contentLeft, baselineY, contentRight, baselineY, baselinePaint)

        val maxAmount = points.maxOfOrNull { max(0.0, it.amount) } ?: 0.0
        val slotWidth = availableWidth / points.size
        val barWidth = (slotWidth * 0.48f).coerceAtMost(28f * density).coerceAtLeast(10f * density)
        val radii = floatArrayOf(
            cornerRadius, cornerRadius,
            cornerRadius, cornerRadius,
            0f, 0f,
            0f, 0f
        )

        points.forEachIndexed { index, point ->
            val centerX = contentLeft + slotWidth * index + slotWidth / 2f
            val safeAmount = max(0.0, point.amount)
            val ratio = if (maxAmount > 0.0) (safeAmount / maxAmount).toFloat() else 0f
            val rawHeight = availableBarHeight * ratio
            val barHeight = if (safeAmount > 0.0) {
                max(minBarHeight, rawHeight)
            } else {
                minBarHeight
            }

            val left = centerX - barWidth / 2f
            val right = centerX + barWidth / 2f
            val top = baselineY - barHeight

            barPaint.color = if (point.isHighlighted) colorPrimary else colorBarInactive
            barRect.set(left, top, right, baselineY)
            barPath.reset()
            barPath.addRoundRect(barRect, radii, Path.Direction.CW)
            canvas.drawPath(barPath, barPaint)

            // Label nominal singkat di atas batang aktif jika bernilai > 0
            if (point.isHighlighted && safeAmount > 0.0) {
                val compactValue = CurrencyFormatter.formatCompactAmount(safeAmount)
                canvas.drawText(compactValue, centerX, top - 6f * density, valueLabelPaint)
            }

            // Label sumbu X (tanggal / bulan)
            axisLabelPaint.color = if (point.isHighlighted) colorPrimary else colorLabelMuted
            axisLabelPaint.typeface = if (point.isHighlighted) {
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            } else {
                Typeface.DEFAULT
            }
            val labelY = baselineY + 16f * density
            canvas.drawText(point.label, centerX, labelY, axisLabelPaint)
        }
    }
}
