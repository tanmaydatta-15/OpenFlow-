package com.tanmaydatta.openwhispr.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.tanmaydatta.openwhispr.engine.WaveStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * High-FPS Canvas audio waveform renderer supporting 4 selectable Keyboard Beta wave styles:
 * Squiggles, Cursive, Script, and Ribbon — all driven smoothly by live RMS amplitude.
 */
class VoiceWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    enum class Mode {
        IDLE,
        LISTENING,
        TRANSCRIBING,
        PREVIEW,
    }

    private var waveStyle: WaveStyle = WaveStyle.SQUIGGLES
    private var mode: Mode = Mode.IDLE
    private var accentColor: Int = Color.parseColor("#FB923C")
    private var secondaryColor: Int = Color.parseColor("#98989F")
    private var recordingColor: Int = Color.parseColor("#FB7185")

    private var targetAmplitude: Float = 0f
    private var smoothAmplitude: Float = 0f
    private var phaseRad: Float = 0f

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val wavePath = Path()
    private val secondaryPath = Path()

    private val animator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
        duration = 1600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            phaseRad = anim.animatedValue as Float
            val goal = when (mode) {
                Mode.PREVIEW -> 0.52f + 0.22f * sin(phaseRad.toDouble()).toFloat()
                Mode.TRANSCRIBING -> 0.26f
                Mode.LISTENING -> max(0.14f, targetAmplitude)
                Mode.IDLE -> 0.0f
            }
            smoothAmplitude += (goal - smoothAmplitude) * 0.22f
            invalidate()
        }
    }

    fun setWaveStyle(style: WaveStyle) {
        if (waveStyle == style) return
        waveStyle = style
        invalidate()
    }

    fun setPalette(palette: KeyboardThemePalette) {
        accentColor = palette.accent
        secondaryColor = palette.secondaryLabel
        recordingColor = palette.recording
        invalidate()
    }

    fun setMode(newMode: Mode) {
        if (mode == newMode) return
        mode = newMode
        if (mode == Mode.IDLE) {
            targetAmplitude = 0f
            smoothAmplitude = 0f
            if (animator.isRunning) animator.cancel()
            invalidate()
        } else if (isAttachedToWindow && !animator.isRunning) {
            animator.start()
        }
    }

    fun updateAmplitude(rmsNormalized: Float) {
        targetAmplitude = rmsNormalized.coerceIn(0f, 1f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (mode != Mode.IDLE && !animator.isRunning) {
            animator.start()
        }
    }

    override fun onDetachedFromWindow() {
        if (animator.isRunning) {
            animator.cancel()
        }
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val midY = h * 0.5f
        val maxAmp = (h * 0.42f).coerceAtLeast(dp(4f))
        val activeColor = when (mode) {
            Mode.LISTENING -> recordingColor
            Mode.TRANSCRIBING, Mode.PREVIEW -> accentColor
            Mode.IDLE -> secondaryColor
        }

        if (mode == Mode.IDLE) {
            strokePaint.color = withAlpha(secondaryColor, 90)
            strokePaint.strokeWidth = dp(2f)
            canvas.drawLine(dp(8f), midY, w - dp(8f), midY, strokePaint)
            return
        }

        val amp = maxAmp * smoothAmplitude.coerceIn(0.08f, 1.0f)

        when (waveStyle) {
            WaveStyle.SQUIGGLES -> drawSquiggles(canvas, w, midY, amp, activeColor)
            WaveStyle.CURSIVE -> drawCursive(canvas, w, midY, amp, activeColor)
            WaveStyle.SCRIPT -> drawScriptBars(canvas, w, midY, maxAmp, activeColor)
            WaveStyle.RIBBON -> drawRibbon(canvas, w, midY, amp, activeColor)
        }
    }

    private fun drawSquiggles(canvas: Canvas, w: Float, midY: Float, amp: Float, color: Int) {
        val pad = dp(6f)
        val span = (w - pad * 2f).coerceAtLeast(1f)
        val steps = 64

        wavePath.reset()
        secondaryPath.reset()
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = pad + t * span
            val env = sin(t * PI).toFloat()
            val y1 = midY + sin(t * 14.0 + phaseRad * 2.0).toFloat() * amp * env * 0.92f +
                sin(t * 25.0 - phaseRad * 3.0).toFloat() * amp * env * 0.25f
            val y2 = midY + cos(t * 11.0 - phaseRad * 2.0).toFloat() * amp * env * 0.60f
            if (i == 0) {
                wavePath.moveTo(x, y1)
                secondaryPath.moveTo(x, y2)
            } else {
                wavePath.lineTo(x, y1)
                secondaryPath.lineTo(x, y2)
            }
        }
        strokePaint.color = withAlpha(color, 110)
        strokePaint.strokeWidth = dp(2.0f)
        canvas.drawPath(secondaryPath, strokePaint)

        strokePaint.color = color
        strokePaint.strokeWidth = dp(2.6f)
        canvas.drawPath(wavePath, strokePaint)
    }

    private fun drawCursive(canvas: Canvas, w: Float, midY: Float, amp: Float, color: Int) {
        val pad = dp(6f)
        val span = (w - pad * 2f).coerceAtLeast(1f)
        val loops = 7
        val stepW = span / loops

        wavePath.reset()
        var prevX = pad
        var prevY = midY
        wavePath.moveTo(prevX, prevY)

        for (i in 1..loops) {
            val t = i.toFloat() / loops
            val env = sin(t * PI).toFloat().coerceAtLeast(0.18f)
            val direction = if (i % 2 == 0) 1f else -1f
            val wavePulse = 0.65f + 0.35f * sin(phaseRad * 2.0 + i * 0.9).toFloat()
            val endX = pad + i * stepW
            val endY = midY + direction * amp * env * wavePulse * 0.85f
            val cx1 = prevX + stepW * 0.68f
            val cy1 = prevY - direction * amp * 0.45f * env
            val cx2 = endX - stepW * 0.35f
            val cy2 = endY + direction * amp * 0.35f * env
            wavePath.cubicTo(cx1, cy1, cx2, cy2, endX, endY)
            prevX = endX
            prevY = endY
        }

        strokePaint.color = color
        strokePaint.strokeWidth = dp(2.8f)
        canvas.drawPath(wavePath, strokePaint)
    }

    private fun drawScriptBars(canvas: Canvas, w: Float, midY: Float, maxAmp: Float, color: Int) {
        val pad = dp(8f)
        val span = (w - pad * 2f).coerceAtLeast(1f)
        val barCount = 19
        val slot = span / barCount
        val barW = (slot * 0.50f).coerceIn(dp(2.5f), dp(5.5f))
        val corner = barW * 0.5f

        for (i in 0 until barCount) {
            val t = i.toFloat() / (barCount - 1)
            val env = sin(t * PI).toFloat().coerceAtLeast(0.12f)
            val harmonic = (sin(i * 0.72 + phaseRad * 2.2) * 0.5 + 0.5).toFloat()
            val halfH = max(dp(2.5f), maxAmp * env * (0.20f + 0.85f * smoothAmplitude * harmonic))
            val cx = pad + slot * i + slot * 0.5f
            barPaint.color = withAlpha(color, (150 + (env * 105f).toInt()).coerceIn(130, 255))
            canvas.drawRoundRect(
                cx - barW * 0.5f,
                midY - halfH,
                cx + barW * 0.5f,
                midY + halfH,
                corner,
                corner,
                barPaint,
            )
        }
    }

    private fun drawRibbon(canvas: Canvas, w: Float, midY: Float, amp: Float, color: Int) {
        val pad = dp(4f)
        val span = (w - pad * 2f).coerceAtLeast(1f)
        val steps = 48

        // Layered translucent ribbon body
        wavePath.reset()
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = pad + t * span
            val env = sin(t * PI).toFloat()
            val yTop = midY - amp * env * (0.55f + 0.45f * sin(t * 9.0 + phaseRad * 2.0).toFloat())
            if (i == 0) wavePath.moveTo(x, yTop) else wavePath.lineTo(x, yTop)
        }
        for (i in steps downTo 0) {
            val t = i.toFloat() / steps
            val x = pad + t * span
            val env = sin(t * PI).toFloat()
            val yBottom = midY + amp * env * (0.55f + 0.45f * cos(t * 9.0 - phaseRad * 2.0).toFloat())
            wavePath.lineTo(x, yBottom)
        }
        wavePath.close()

        fillPaint.color = withAlpha(color, 72)
        canvas.drawPath(wavePath, fillPaint)

        // Bright center ribbon spine
        secondaryPath.reset()
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = pad + t * span
            val env = sin(t * PI).toFloat()
            val y = midY + sin(t * 10.0 + phaseRad * 2.0).toFloat() * amp * env * 0.55f
            if (i == 0) secondaryPath.moveTo(x, y) else secondaryPath.lineTo(x, y)
        }
        strokePaint.color = color
        strokePaint.strokeWidth = dp(2.4f)
        canvas.drawPath(secondaryPath, strokePaint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
