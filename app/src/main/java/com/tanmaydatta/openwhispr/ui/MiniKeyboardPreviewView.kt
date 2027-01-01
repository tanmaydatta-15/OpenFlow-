package com.tanmaydatta.openwhispr.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Compact pure-View live miniature keyboard preview used in Onboarding and Theme selection
 * so users can compare Cream paper and Darkmatter OLED side by side.
 */
class MiniKeyboardPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var palette: KeyboardThemePalette = KeyboardThemePalette.Cream
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    fun setPalette(target: KeyboardThemePalette) {
        palette = target
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val corner = dp(10f)
        rect.set(0f, 0f, w, h)
        bgPaint.color = palette.keyboardBackground
        canvas.drawRoundRect(rect, corner, corner, bgPaint)

        // Minimal flush top bar with tiny three-bar soundwave icon on the right
        val barH = h * 0.22f
        val barMidY = barH * 0.54f
        wavePaint.color = palette.keyLabel
        wavePaint.strokeWidth = dp(1.8f)
        val iconX = w - dp(12f)
        canvas.drawLine(iconX - dp(4.5f), barMidY - dp(2.2f), iconX - dp(4.5f), barMidY + dp(2.2f), wavePaint)
        canvas.drawLine(iconX, barMidY - dp(4.5f), iconX, barMidY + dp(4.5f), wavePaint)
        canvas.drawLine(iconX + dp(4.5f), barMidY - dp(2.2f), iconX + dp(4.5f), barMidY + dp(2.2f), wavePaint)

        // Quiet left utility dot
        keyPaint.color = palette.secondaryLabel
        keyPaint.alpha = 110
        canvas.drawCircle(dp(12f), barMidY, dp(2.4f), keyPaint)
        keyPaint.alpha = 255

        // Four miniature typewriter rows
        val sidePad = dp(6f)
        val topY = barH + dp(2f)
        val bottomPad = dp(7f)
        val gapX = dp(2.6f)
        val gapY = dp(4f)
        val usableW = w - sidePad * 2f
        val usableH = h - topY - bottomPad
        val rowH = ((usableH - gapY * 3f) / 4f).coerceAtLeast(dp(6f))
        val keyR = dp(3.5f)
        val shadowOff = dp(0.8f)

        drawRow(canvas, sidePad, topY, usableW, rowH, gapX, keyR, shadowOff, listOf(1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f), emptySet())
        val r2Indent = dp(6f)
        drawRow(canvas, sidePad + r2Indent, topY + (rowH + gapY), usableW - r2Indent * 2f, rowH, gapX, keyR, shadowOff, listOf(1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f), emptySet())
        drawRow(canvas, sidePad, topY + 2f * (rowH + gapY), usableW, rowH, gapX, keyR, shadowOff, listOf(1.4f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1.4f), setOf(0, 8))
        drawRow(canvas, sidePad, topY + 3f * (rowH + gapY), usableW, rowH, gapX, keyR, shadowOff, listOf(1.4f, 1f, 4.6f, 1f, 1.5f), setOf(0, 1, 3, 4))
    }

    private fun drawRow(
        canvas: Canvas,
        startX: Float,
        y: Float,
        rowW: Float,
        rowH: Float,
        gapX: Float,
        radius: Float,
        shadowOff: Float,
        weights: List<Float>,
        specials: Set<Int>,
    ) {
        val totalWeight = weights.sum()
        val unitW = (rowW - gapX * (weights.size - 1)) / totalWeight
        var x = startX
        weights.forEachIndexed { idx, weight ->
            val kw = unitW * weight
            rect.set(x, y + shadowOff, x + kw, y + rowH + shadowOff)
            shadowPaint.color = palette.keyShadow
            canvas.drawRoundRect(rect, radius, radius, shadowPaint)

            rect.set(x, y, x + kw, y + rowH)
            keyPaint.color = if (idx in specials) palette.specialKeyBackground else palette.keyBackground
            canvas.drawRoundRect(rect, radius, radius, keyPaint)
            x += kw + gapX
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
