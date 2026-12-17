package com.example.smartscanstruk.ui.scan

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.example.smartscanstruk.R
import com.example.smartscanstruk.ocr.HighlightCategory
import com.example.smartscanstruk.ocr.OcrHighlightBox
import com.google.android.material.color.MaterialColors
import kotlin.math.min

/**
 * Overlay khusus pada pratinjau foto struk untuk menampilkan:
 * 1. Bingkai pemindaian dengan sudut penanda yang bersih.
 * 2. Sorotan kotak baris teks hasil deteksi ML Kit (dengan warna berbeda untuk item meragukan & total).
 * 3. Garis pindai animasi yang otomatis dimatikan saat pengaturan sistem Reduced Motion aktif.
 */
class ScanOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val primaryColor = MaterialColors.getColor(
        this,
        androidx.appcompat.R.attr.colorPrimary,
        ContextCompat.getColor(context, R.color.color_primary)
    )
    private val goldColor = MaterialColors.getColor(
        this,
        R.attr.colorAccentGold,
        ContextCompat.getColor(context, R.color.color_accent_gold)
    )
    private val warningBorderColor = MaterialColors.getColor(
        this,
        R.attr.colorWarningBorder,
        ContextCompat.getColor(context, R.color.color_warning_border)
    )
    private val errorColor = MaterialColors.getColor(
        this,
        androidx.appcompat.R.attr.colorError,
        ContextCompat.getColor(context, R.color.color_error)
    )

    private val frameInsetPx = 16f * density
    private val frameCornerRadiusPx = 16f * density
    private val bracketLengthPx = 24f * density
    private val boxRadiusPx = 4f * density

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(Color.BLACK, 64)
        style = Paint.Style.FILL
    }

    private val frameBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(Color.WHITE, 120)
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
    }

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = primaryColor
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val scanLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = goldColor
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
    }

    private val scanTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val highlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val highlightStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }

    private val frameRect = RectF()
    private val outerClipPath = Path()
    private val innerClipPath = Path()
    private val mappedBoxRect = RectF()
    private val trailRect = RectF()

    private var highlightBoxes: List<OcrHighlightBox> = emptyList()
    private var sourceImageWidth: Int = 0
    private var sourceImageHeight: Int = 0

    private var isScanning: Boolean = false
    private var isErrorState: Boolean = false
    private var scanFraction: Float = 0f
    private var scanAnimator: ValueAnimator? = null

    fun setHighlights(imageWidth: Int, imageHeight: Int, boxes: List<OcrHighlightBox>) {
        sourceImageWidth = imageWidth
        sourceImageHeight = imageHeight
        highlightBoxes = boxes
        invalidate()
    }

    fun setScanningState(scanning: Boolean, hasError: Boolean = false) {
        isScanning = scanning
        isErrorState = hasError
        bracketPaint.color = when {
            hasError -> errorColor
            !scanning && highlightBoxes.isNotEmpty() -> goldColor
            else -> primaryColor
        }

        if (scanning && !hasError && !isReducedMotionEnabled()) {
            startScanAnimatorIfNeeded()
        } else {
            stopScanAnimator()
        }
        invalidate()
    }

    /**
     * Menghormati pengaturan aksesibilitas sistem (Reduced Motion / Animation Scale = 0).
     */
    fun isReducedMotionEnabled(): Boolean {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            )
        }.getOrDefault(1.0f)
        return scale == 0f
    }

    private fun startScanAnimatorIfNeeded() {
        if (scanAnimator?.isRunning == true) return
        scanAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1700L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                scanFraction = animator.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopScanAnimator() {
        scanAnimator?.cancel()
        scanAnimator = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        frameRect.set(
            frameInsetPx,
            frameInsetPx,
            (w - frameInsetPx).coerceAtLeast(frameInsetPx),
            (h - frameInsetPx).coerceAtLeast(frameInsetPx)
        )
        outerClipPath.reset()
        outerClipPath.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        innerClipPath.reset()
        innerClipPath.addRoundRect(
            frameRect,
            frameCornerRadiusPx,
            frameCornerRadiusPx,
            Path.Direction.CW
        )
        outerClipPath.op(innerClipPath, Path.Op.DIFFERENCE)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        // 1. Gambar sorotan baris teks terlebih dahulu di atas area gambar (fitCenter mapping)
        drawHighlightBoxes(canvas)

        // 2. Redupkan bagian luar bingkai pemindaian
        canvas.drawPath(outerClipPath, scrimPaint)

        // 3. Bingkai tipis & sudut siku pemindaian
        canvas.drawRoundRect(frameRect, frameCornerRadiusPx, frameCornerRadiusPx, frameBorderPaint)
        drawCornerBrackets(canvas)

        // 4. Garis pindai (hanya aktif jika sedang memindai dan Reduced Motion mati)
        if (isScanning && !isErrorState && !isReducedMotionEnabled()) {
            drawScanBeam(canvas)
        }
    }

    private fun drawHighlightBoxes(canvas: Canvas) {
        if (highlightBoxes.isEmpty() || sourceImageWidth <= 0 || sourceImageHeight <= 0) return

        val viewW = width.toFloat()
        val viewH = height.toFloat()
        val imgW = sourceImageWidth.toFloat()
        val imgH = sourceImageHeight.toFloat()

        // Hitung matriks posisi gambar sesuai ImageView scaleType="fitCenter"
        val scale = min(viewW / imgW, viewH / imgH)
        val drawnW = imgW * scale
        val drawnH = imgH * scale
        val offsetX = (viewW - drawnW) / 2f
        val offsetY = (viewH - drawnH) / 2f
        val pad = 2f * density

        for (box in highlightBoxes) {
            mappedBoxRect.set(
                offsetX + box.left * scale - pad,
                offsetY + box.top * scale - pad,
                offsetX + box.right * scale + pad,
                offsetY + box.bottom * scale + pad
            )

            val baseColor = when (box.category) {
                HighlightCategory.TOTAL -> goldColor
                HighlightCategory.HEADER_KEY -> goldColor
                HighlightCategory.ITEM_WARNING -> warningBorderColor
                HighlightCategory.ITEM -> primaryColor
                HighlightCategory.TEXT -> primaryColor
            }
            val fillAlpha = when (box.category) {
                HighlightCategory.TOTAL -> 78
                HighlightCategory.ITEM_WARNING -> 72
                HighlightCategory.HEADER_KEY -> 58
                HighlightCategory.ITEM -> 48
                HighlightCategory.TEXT -> 26
            }
            val strokeAlpha = when (box.category) {
                HighlightCategory.TOTAL, HighlightCategory.ITEM_WARNING -> 215
                HighlightCategory.HEADER_KEY, HighlightCategory.ITEM -> 150
                HighlightCategory.TEXT -> 80
            }

            highlightFillPaint.color = ColorUtils.setAlphaComponent(baseColor, fillAlpha)
            highlightStrokePaint.color = ColorUtils.setAlphaComponent(baseColor, strokeAlpha)

            canvas.drawRoundRect(mappedBoxRect, boxRadiusPx, boxRadiusPx, highlightFillPaint)
            canvas.drawRoundRect(mappedBoxRect, boxRadiusPx, boxRadiusPx, highlightStrokePaint)
        }
    }

    private fun drawCornerBrackets(canvas: Canvas) {
        val left = frameRect.left
        val top = frameRect.top
        val right = frameRect.right
        val bottom = frameRect.bottom
        val len = bracketLengthPx

        // Kiri atas
        canvas.drawLine(left, top + len, left, top, bracketPaint)
        canvas.drawLine(left, top, left + len, top, bracketPaint)

        // Kanan atas
        canvas.drawLine(right - len, top, right, top, bracketPaint)
        canvas.drawLine(right, top, right, top + len, bracketPaint)

        // Kiri bawah
        canvas.drawLine(left, bottom - len, left, bottom, bracketPaint)
        canvas.drawLine(left, bottom, left + len, bottom, bracketPaint)

        // Kanan bawah
        canvas.drawLine(right - len, bottom, right, bottom, bracketPaint)
        canvas.drawLine(right, bottom, right, bottom - len, bracketPaint)
    }

    private fun drawScanBeam(canvas: Canvas) {
        val paddingY = 8f * density
        val minY = frameRect.top + paddingY
        val maxY = (frameRect.bottom - paddingY).coerceAtLeast(minY)
        val lineY = minY + (maxY - minY) * scanFraction

        val trailHeight = 36f * density
        val trailTop = (lineY - trailHeight).coerceAtLeast(frameRect.top)
        trailRect.set(frameRect.left + 4f * density, trailTop, frameRect.right - 4f * density, lineY)

        scanTrailPaint.shader = LinearGradient(
            0f,
            trailTop,
            0f,
            lineY,
            ColorUtils.setAlphaComponent(primaryColor, 0),
            ColorUtils.setAlphaComponent(primaryColor, 95),
            Shader.TileMode.CLAMP
        )

        canvas.withClip(innerClipPath) {
            drawRect(trailRect, scanTrailPaint)
            drawLine(
                frameRect.left + 6f * density,
                lineY,
                frameRect.right - 6f * density,
                lineY,
                scanLinePaint
            )
        }
    }

    override fun onDetachedFromWindow() {
        stopScanAnimator()
        super.onDetachedFromWindow()
    }
}
