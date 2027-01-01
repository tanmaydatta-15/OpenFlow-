package com.tanmaydatta.openwhispr.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import com.tanmaydatta.openwhispr.data.KeyAlternates
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Android View flagship QWERTY keyboard:
 * - Cream paper-light & Darkmatter OLED black rounded keycaps
 * - Subtle top-row corner digit hints (1-0) when number row is hidden
 * - Long-press alternate strip for digits, accented letters, and punctuation (slide to select)
 * - Optional top number row (1-0)
 * - Shift / double-tap Caps Lock + external auto-capitalize support
 * - ?123 and =\< symbol pages + built-in Emoji page trigger
 * - Backspace press-and-hold repeat + swipe-left to delete whole words
 * - Spacebar horizontal cursor-slide + double-space period
 * - Dynamic Enter / Send / Search / Go / Done / Next key
 * - Adjustable size scaling (85% - 120%)
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onTextKey(text: String)
        fun onSpaceKey()
        fun onBackspace()
        fun onDeleteWord()
        fun onEnter()
        fun onCursorMove(deltaSteps: Int)
        fun onOpenEmoji()
        fun onSwitchKeyboard()
        fun onKeyFeedback(view: View, isSpecial: Boolean)
        fun onCursorHaptic(view: View)
    }

    enum class Page { ABC, SYMBOLS_1, SYMBOLS_2 }
    enum class ShiftState { OFF, SHIFT, CAPS_LOCK }

    private data class KeyRect(
        val label: String,
        val code: KeyCode,
        val rect: RectF,
        val isSpecial: Boolean = false,
        val hint: String? = null,
    )

    private enum class KeyCode {
        CHAR, SHIFT, BACKSPACE, PAGE_SYMBOLS_1, PAGE_SYMBOLS_2, PAGE_ABC, SPACE, ENTER, SWITCH_IME, EMOJI
    }

    var listener: Listener? = null

    private var palette: KeyboardThemePalette = KeyboardThemePalette.Darkmatter
    private var showNumberRow: Boolean = false
    private var swipeDeleteWordsEnabled: Boolean = true
    private var sizeScale: Float = 1.0f
    private var page: Page = Page.ABC
    private var shiftState: ShiftState = ShiftState.OFF
    private var enterAction: Int = EditorInfo.IME_ACTION_NONE
    private var spacebarHint: String = "space"

    private val keys = ArrayList<KeyRect>(48)
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var activeKey: KeyRect? = null
    private var lastShiftTapMs: Long = 0L

    // Spacebar cursor slide
    private var isDraggingSpace: Boolean = false
    private var spaceDragOriginX: Float = 0f
    private var spaceDragAccumPx: Float = 0f

    // Backspace swipe-left word delete
    private var isSwipingBackspace: Boolean = false
    private var bsDragOriginX: Float = 0f
    private var bsDragAccumPx: Float = 0f

    // Long-press alternates strip
    private var alternateOptions: List<String> = emptyList()
    private var alternateSelectedIndex: Int = 0
    private val alternateBounds = RectF()
    private var isShowingAlternates: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (activeKey?.code == KeyCode.BACKSPACE && !isSwipingBackspace) {
                listener?.onBackspace()
                listener?.onKeyFeedback(this@KeyboardView, isSpecial = true)
                handler.postDelayed(this, 55L)
            }
        }
    }
    private val longPressRunnable = Runnable {
        val current = activeKey ?: return@Runnable
        if (current.code != KeyCode.CHAR || isDraggingSpace || isSwipingBackspace) return@Runnable
        val options = KeyAlternates.forKey(current.label, shiftState != ShiftState.OFF)
        if (options.isNotEmpty()) {
            alternateOptions = options
            alternateSelectedIndex = 0
            isShowingAlternates = true
            listener?.onCursorHaptic(this@KeyboardView)
            invalidate()
        }
    }

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val popupPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val popupTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val tempRect = RectF()

    fun applyConfig(
        themePalette: KeyboardThemePalette,
        numberRow: Boolean,
        swipeDeleteWords: Boolean,
        sizePercent: Int,
        enterImeAction: Int,
        spaceLabel: String,
    ) {
        val sizeChanged = abs(sizeScale - (sizePercent.coerceIn(85, 120) / 100f)) > 0.005f
        val rowChanged = showNumberRow != numberRow
        palette = themePalette
        showNumberRow = numberRow
        swipeDeleteWordsEnabled = swipeDeleteWords
        sizeScale = sizePercent.coerceIn(85, 120) / 100f
        enterAction = enterImeAction
        spacebarHint = spaceLabel

        if (sizeChanged || rowChanged) {
            requestLayout()
        } else {
            rebuildLayout(width, height)
            invalidate()
        }
    }

    fun setAutoCapitalize(enabled: Boolean) {
        if (page != Page.ABC || shiftState == ShiftState.CAPS_LOCK) return
        val target = if (enabled) ShiftState.SHIFT else ShiftState.OFF
        if (shiftState != target) {
            shiftState = target
            rebuildLayout(width, height)
            invalidate()
        }
    }

    fun isCapitalized(): Boolean = shiftState != ShiftState.OFF

    fun showAbcPage() {
        if (page != Page.ABC) {
            page = Page.ABC
            rebuildLayout(width, height)
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val baseRowDp = 46f * sizeScale
        val rowGapDp = 8f * sizeScale
        val rowCount = if (showNumberRow) 5 else 4
        val padTopDp = 6f
        val padBottomDp = 10f
        val desiredHeight = dp(padTopDp + padBottomDp + rowCount * baseRowDp + (rowCount - 1) * rowGapDp).toInt()
        setMeasuredDimension(w, desiredHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildLayout(w, h)
    }

    private fun rebuildLayout(w: Int, h: Int) {
        keys.clear()
        if (w <= 0 || h <= 0) return

        val sidePad = dp(5f)
        val topPad = dp(6f)
        val bottomPad = dp(10f)
        val keyGapX = dp(5f)
        val keyGapY = dp(8f * sizeScale)
        val rows = buildRowSpecs()
        val usableW = w - sidePad * 2f
        val usableH = h - topPad - bottomPad
        val rowH = ((usableH - keyGapY * (rows.size - 1)) / rows.size).coerceAtLeast(dp(30f))

        for (r in rows.indices) {
            val row = rows[r]
            val y = topPad + r * (rowH + keyGapY)
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val rowIndent = dp(row.indentDp)
            val rowW = usableW - rowIndent * 2f
            val totalGaps = keyGapX * (row.items.size - 1)
            val unitW = (rowW - totalGaps) / totalWeight

            var cursorX = sidePad + rowIndent
            for (item in row.items) {
                val kw = unitW * item.weight
                keys.add(
                    KeyRect(
                        label = item.label,
                        code = item.code,
                        rect = RectF(cursorX, y, cursorX + kw, y + rowH),
                        isSpecial = item.isSpecial,
                        hint = item.hint,
                    ),
                )
                cursorX += kw + keyGapX
            }
        }
    }

    private data class KeySpec(
        val label: String,
        val code: KeyCode,
        val weight: Float = 1f,
        val isSpecial: Boolean = false,
        val hint: String? = null,
    )

    private data class RowSpec(val items: List<KeySpec>, val indentDp: Float = 0f) {
        fun sumOf(selector: (KeySpec) -> Double): Double = items.sumOf(selector)
    }

    private fun buildRowSpecs(): List<RowSpec> {
        val result = ArrayList<RowSpec>(5)
        if (showNumberRow && page == Page.ABC) {
            result.add(
                RowSpec(
                    listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map {
                        KeySpec(it, KeyCode.CHAR)
                    },
                ),
            )
        }

        val enterLabel = when (enterAction) {
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_DONE -> "Done"
            else -> "↵"
        }

        when (page) {
            Page.ABC -> {
                val upper = shiftState != ShiftState.OFF
                val r1 = "qwertyuiop".map { ch ->
                    val label = if (upper) ch.uppercase() else ch.toString()
                    val digitHint = if (!showNumberRow) KeyAlternates.topRowHint(label) else null
                    KeySpec(label, KeyCode.CHAR, hint = digitHint)
                }
                val r2 = "asdfghjkl".map { ch ->
                    KeySpec(if (upper) ch.uppercase() else ch.toString(), KeyCode.CHAR)
                }
                val shiftLabel = when (shiftState) {
                    ShiftState.OFF -> "⇧"
                    ShiftState.SHIFT -> "⬆"
                    ShiftState.CAPS_LOCK -> "⇪"
                }
                val r3 = buildList {
                    add(KeySpec(shiftLabel, KeyCode.SHIFT, weight = 1.48f, isSpecial = true))
                    "zxcvbnm".forEach { ch ->
                        add(KeySpec(if (upper) ch.uppercase() else ch.toString(), KeyCode.CHAR))
                    }
                    add(KeySpec("⌫", KeyCode.BACKSPACE, weight = 1.48f, isSpecial = true))
                }
                val r4 = listOf(
                    KeySpec("?123", KeyCode.PAGE_SYMBOLS_1, weight = 1.25f, isSpecial = true),
                    KeySpec(",", KeyCode.CHAR, weight = 0.78f, isSpecial = true),
                    KeySpec("☺", KeyCode.EMOJI, weight = 0.92f, isSpecial = true),
                    KeySpec(spacebarHint, KeyCode.SPACE, weight = 3.75f),
                    KeySpec(".", KeyCode.CHAR, weight = 0.78f, isSpecial = true),
                    KeySpec("🌐", KeyCode.SWITCH_IME, weight = 0.85f, isSpecial = true),
                    KeySpec(enterLabel, KeyCode.ENTER, weight = 1.67f, isSpecial = true),
                )
                result.add(RowSpec(r1))
                result.add(RowSpec(r2, indentDp = 16f))
                result.add(RowSpec(r3))
                result.add(RowSpec(r4))
            }

            Page.SYMBOLS_1 -> {
                result.add(RowSpec(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map { KeySpec(it, KeyCode.CHAR) }))
                result.add(RowSpec(listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/").map { KeySpec(it, KeyCode.CHAR) }))
                result.add(
                    RowSpec(
                        buildList {
                            add(KeySpec("=\\<", KeyCode.PAGE_SYMBOLS_2, weight = 1.5f, isSpecial = true))
                            listOf("*", "\"", "'", ":", ";", "!", "?").forEach { add(KeySpec(it, KeyCode.CHAR)) }
                            add(KeySpec("⌫", KeyCode.BACKSPACE, weight = 1.5f, isSpecial = true))
                        },
                    ),
                )
                result.add(
                    RowSpec(
                        listOf(
                            KeySpec("ABC", KeyCode.PAGE_ABC, weight = 1.35f, isSpecial = true),
                            KeySpec(",", KeyCode.CHAR, weight = 0.85f, isSpecial = true),
                            KeySpec("☺", KeyCode.EMOJI, weight = 0.95f, isSpecial = true),
                            KeySpec(spacebarHint, KeyCode.SPACE, weight = 4.25f),
                            KeySpec(".", KeyCode.CHAR, weight = 0.85f, isSpecial = true),
                            KeySpec(enterLabel, KeyCode.ENTER, weight = 1.75f, isSpecial = true),
                        ),
                    ),
                )
            }

            Page.SYMBOLS_2 -> {
                result.add(RowSpec(listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "△").map { KeySpec(it, KeyCode.CHAR) }))
                result.add(RowSpec(listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { KeySpec(it, KeyCode.CHAR) }))
                result.add(
                    RowSpec(
                        buildList {
                            add(KeySpec("?123", KeyCode.PAGE_SYMBOLS_1, weight = 1.5f, isSpecial = true))
                            listOf("%", "©", "®", "™", "✓", "[", "]").forEach { add(KeySpec(it, KeyCode.CHAR)) }
                            add(KeySpec("⌫", KeyCode.BACKSPACE, weight = 1.5f, isSpecial = true))
                        },
                    ),
                )
                result.add(
                    RowSpec(
                        listOf(
                            KeySpec("ABC", KeyCode.PAGE_ABC, weight = 1.35f, isSpecial = true),
                            KeySpec("<", KeyCode.CHAR, weight = 0.85f, isSpecial = true),
                            KeySpec("☺", KeyCode.EMOJI, weight = 0.95f, isSpecial = true),
                            KeySpec(spacebarHint, KeyCode.SPACE, weight = 4.25f),
                            KeySpec(">", KeyCode.CHAR, weight = 0.85f, isSpecial = true),
                            KeySpec(enterLabel, KeyCode.ENTER, weight = 1.75f, isSpecial = true),
                        ),
                    ),
                )
            }
        }
        return result
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(palette.keyboardBackground)

        val radius = dp(8f)
        val shadowOffset = dp(1f)
        keyStrokePaint.strokeWidth = dp(1f)

        for (key in keys) {
            val isPressed = (key == activeKey)
            val isEnter = (key.code == KeyCode.ENTER)
            val isShiftActive = (key.code == KeyCode.SHIFT && shiftState != ShiftState.OFF)

            val bgColor = when {
                isShiftActive -> palette.keyBackground
                key.isSpecial -> if (isPressed) palette.specialKeyPressed else palette.specialKeyBackground
                else -> if (isPressed) palette.keyPressed else palette.keyBackground
            }

            // Subtle tactile press bounce inset
            val inset = if (isPressed) dp(1.2f) else 0f
            val left = key.rect.left + inset
            val top = key.rect.top + inset
            val right = key.rect.right - inset
            val bottom = key.rect.bottom - inset

            if (!isPressed) {
                tempRect.set(left, top + shadowOffset, right, bottom + shadowOffset)
                shadowPaint.color = palette.keyShadow
                canvas.drawRoundRect(tempRect, radius, radius, shadowPaint)
            }

            tempRect.set(left, top, right, bottom)
            keyPaint.color = bgColor
            canvas.drawRoundRect(tempRect, radius, radius, keyPaint)

            if (isShiftActive) {
                keyStrokePaint.color = palette.accent
                canvas.drawRoundRect(tempRect, radius, radius, keyStrokePaint)
            }

            // Subtle corner digit hint on top QWERTY row
            if (key.hint != null) {
                hintPaint.color = palette.secondaryLabel
                hintPaint.alpha = 155
                hintPaint.textSize = sp(9.5f)
                canvas.drawText(key.hint, right - dp(4.5f), top + dp(11f), hintPaint)
                hintPaint.alpha = 255
            }

            labelPaint.color = when {
                key.code == KeyCode.SPACE -> palette.secondaryLabel
                isEnter -> palette.keyLabel
                isShiftActive -> palette.keyLabel
                else -> palette.keyLabel
            }

            val textSp = when {
                key.code == KeyCode.SPACE -> 12.5f
                key.label.length >= 3 -> 12.5f
                key.code == KeyCode.SHIFT || key.code == KeyCode.BACKSPACE -> 18.5f
                key.code == KeyCode.EMOJI -> 16.5f
                key.code == KeyCode.SWITCH_IME -> 14.5f
                else -> 21f
            } * (0.94f + (sizeScale - 0.85f) * 0.25f)
            labelPaint.textSize = sp(textSp)
            labelPaint.typeface = if (
                isEnter ||
                key.label.length >= 3 ||
                (key.code == KeyCode.SHIFT && shiftState == ShiftState.CAPS_LOCK)
            ) {
                Typeface.create("sans-serif-medium", Typeface.NORMAL)
            } else {
                Typeface.create("sans-serif", Typeface.NORMAL)
            }

            val baseline = tempRect.centerY() - (labelPaint.descent() + labelPaint.ascent()) * 0.5f
            canvas.drawText(key.label, tempRect.centerX(), baseline, labelPaint)
        }

        // Tactile popup bubble OR long-press alternates strip
        val pressed = activeKey
        if (pressed != null && pressed.code == KeyCode.CHAR && !isDraggingSpace) {
            if (isShowingAlternates && alternateOptions.isNotEmpty()) {
                drawAlternatesPopup(canvas, pressed)
            } else {
                drawSingleKeyPopup(canvas, pressed)
            }
        }
    }

    private fun drawSingleKeyPopup(canvas: Canvas, pressed: KeyRect) {
        val pw = max(pressed.rect.width() * 1.18f, dp(42f))
        val ph = pressed.rect.height() * 1.15f
        val px = (pressed.rect.centerX() - pw * 0.5f).coerceIn(dp(2f), width - pw - dp(2f))
        val py = max(dp(2f), pressed.rect.top - ph - dp(6f))

        tempRect.set(px, py + dp(2f), px + pw, py + ph + dp(2f))
        shadowPaint.color = palette.keyShadow
        canvas.drawRoundRect(tempRect, dp(10f), dp(10f), shadowPaint)

        tempRect.set(px, py, px + pw, py + ph)
        popupPaint.color = palette.popupBackground
        canvas.drawRoundRect(tempRect, dp(10f), dp(10f), popupPaint)

        popupTextPaint.color = palette.keyLabel
        popupTextPaint.textSize = sp(25f)
        val base = tempRect.centerY() - (popupTextPaint.descent() + popupTextPaint.ascent()) * 0.5f
        canvas.drawText(pressed.label, tempRect.centerX(), base, popupTextPaint)
    }

    private fun drawAlternatesPopup(canvas: Canvas, anchor: KeyRect) {
        val cellW = dp(38f)
        val cellH = dp(44f)
        val pad = dp(4f)
        val stripW = alternateOptions.size * cellW + pad * 2f
        val px = (anchor.rect.centerX() - stripW * 0.5f).coerceIn(dp(4f), max(dp(4f), width - stripW - dp(4f)))
        val py = max(dp(2f), anchor.rect.top - cellH - dp(10f))
        alternateBounds.set(px, py, px + stripW, py + cellH)

        tempRect.set(px, py + dp(3f), px + stripW, py + cellH + dp(3f))
        shadowPaint.color = palette.keyShadow
        canvas.drawRoundRect(tempRect, dp(12f), dp(12f), shadowPaint)

        popupPaint.color = palette.popupBackground
        canvas.drawRoundRect(alternateBounds, dp(12f), dp(12f), popupPaint)

        popupTextPaint.textSize = sp(20f)
        for (i in alternateOptions.indices) {
            val cellLeft = px + pad + i * cellW
            val cellRect = RectF(cellLeft, py + pad, cellLeft + cellW, py + cellH - pad)
            if (i == alternateSelectedIndex) {
                keyPaint.color = palette.accent
                canvas.drawRoundRect(cellRect, dp(8f), dp(8f), keyPaint)
                popupTextPaint.color = palette.onAccent
            } else {
                popupTextPaint.color = palette.keyLabel
            }
            val base = cellRect.centerY() - (popupTextPaint.descent() + popupTextPaint.ascent()) * 0.5f
            canvas.drawText(alternateOptions[i], cellRect.centerX(), base, popupTextPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                val key = findKeyAt(event.x, event.y) ?: return true
                activeKey = key
                isDraggingSpace = false
                isSwipingBackspace = false
                isShowingAlternates = false
                alternateOptions = emptyList()
                spaceDragOriginX = event.x
                spaceDragAccumPx = 0f
                bsDragOriginX = event.x
                bsDragAccumPx = 0f

                listener?.onKeyFeedback(this, isSpecial = key.isSpecial)

                if (key.code == KeyCode.BACKSPACE) {
                    listener?.onBackspace()
                    handler.removeCallbacks(backspaceRepeatRunnable)
                    handler.postDelayed(backspaceRepeatRunnable, 380L)
                } else if (key.code == KeyCode.CHAR) {
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, 320L)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return true
                val x = event.getX(idx)
                val y = event.getY(idx)

                if (isShowingAlternates && alternateOptions.isNotEmpty()) {
                    val pad = dp(4f)
                    val cellW = dp(38f)
                    val relIdx = ((x - (alternateBounds.left + pad)) / cellW).toInt()
                        .coerceIn(0, alternateOptions.lastIndex)
                    if (relIdx != alternateSelectedIndex) {
                        alternateSelectedIndex = relIdx
                        listener?.onCursorHaptic(this)
                        invalidate()
                    }
                    return true
                }

                val current = activeKey
                if (current?.code == KeyCode.SPACE) {
                    val deltaTotal = x - spaceDragOriginX
                    val stepPx = dp(12f)
                    if (!isDraggingSpace && abs(deltaTotal) > dp(10f)) {
                        isDraggingSpace = true
                        spaceDragAccumPx = deltaTotal
                    } else if (isDraggingSpace) {
                        spaceDragAccumPx += x - spaceDragOriginX
                        val steps = (spaceDragAccumPx / stepPx).toInt()
                        if (steps != 0) {
                            spaceDragAccumPx -= steps * stepPx
                            listener?.onCursorMove(steps)
                            listener?.onCursorHaptic(this)
                        }
                    }
                    if (isDraggingSpace) {
                        spaceDragOriginX = x
                        return true
                    }
                } else if (current?.code == KeyCode.BACKSPACE && swipeDeleteWordsEnabled) {
                    val delta = bsDragOriginX - x
                    if (!isSwipingBackspace && delta > dp(24f)) {
                        isSwipingBackspace = true
                        handler.removeCallbacks(backspaceRepeatRunnable)
                        bsDragAccumPx = delta
                        bsDragOriginX = x
                        listener?.onDeleteWord()
                        listener?.onCursorHaptic(this)
                    } else if (isSwipingBackspace) {
                        bsDragAccumPx += bsDragOriginX - x
                        bsDragOriginX = x
                        val stepPx = dp(34f)
                        if (bsDragAccumPx >= stepPx) {
                            bsDragAccumPx -= stepPx
                            listener?.onDeleteWord()
                            listener?.onCursorHaptic(this)
                        }
                    }
                    return true
                } else {
                    val hovered = findKeyAt(x, y)
                    if (hovered != null && hovered != activeKey && activeKey?.code != KeyCode.BACKSPACE) {
                        handler.removeCallbacks(longPressRunnable)
                        activeKey = hovered
                        if (hovered.code == KeyCode.CHAR) {
                            handler.postDelayed(longPressRunnable, 320L)
                        }
                        invalidate()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(backspaceRepeatRunnable)
                handler.removeCallbacks(longPressRunnable)

                val released = activeKey
                val wasDraggingSpace = isDraggingSpace
                val wasSwipingBs = isSwipingBackspace
                val chosenAlt = if (isShowingAlternates && alternateOptions.isNotEmpty()) {
                    alternateOptions[alternateSelectedIndex.coerceIn(0, alternateOptions.lastIndex)]
                } else {
                    null
                }

                activeKey = null
                isDraggingSpace = false
                isSwipingBackspace = false
                isShowingAlternates = false
                alternateOptions = emptyList()
                activePointerId = MotionEvent.INVALID_POINTER_ID

                if (chosenAlt != null) {
                    listener?.onTextKey(chosenAlt)
                    if (shiftState == ShiftState.SHIFT) {
                        shiftState = ShiftState.OFF
                        rebuildLayout(width, height)
                    }
                } else if (released != null && !wasDraggingSpace && !wasSwipingBs) {
                    dispatchKey(released)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(backspaceRepeatRunnable)
                handler.removeCallbacks(longPressRunnable)
                activeKey = null
                isDraggingSpace = false
                isSwipingBackspace = false
                isShowingAlternates = false
                alternateOptions = emptyList()
                activePointerId = MotionEvent.INVALID_POINTER_ID
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dispatchKey(key: KeyRect) {
        when (key.code) {
            KeyCode.CHAR -> {
                listener?.onTextKey(key.label)
                if (shiftState == ShiftState.SHIFT) {
                    shiftState = ShiftState.OFF
                    rebuildLayout(width, height)
                }
            }
            KeyCode.SPACE -> listener?.onSpaceKey()
            KeyCode.BACKSPACE -> Unit
            KeyCode.ENTER -> listener?.onEnter()
            KeyCode.EMOJI -> listener?.onOpenEmoji()
            KeyCode.SWITCH_IME -> listener?.onSwitchKeyboard()
            KeyCode.SHIFT -> {
                val now = System.currentTimeMillis()
                shiftState = when {
                    shiftState == ShiftState.CAPS_LOCK -> ShiftState.OFF
                    shiftState == ShiftState.SHIFT && (now - lastShiftTapMs) < 350L -> ShiftState.CAPS_LOCK
                    shiftState == ShiftState.SHIFT -> ShiftState.OFF
                    else -> ShiftState.SHIFT
                }
                lastShiftTapMs = now
                rebuildLayout(width, height)
            }
            KeyCode.PAGE_SYMBOLS_1 -> {
                page = Page.SYMBOLS_1
                rebuildLayout(width, height)
            }
            KeyCode.PAGE_SYMBOLS_2 -> {
                page = Page.SYMBOLS_2
                rebuildLayout(width, height)
            }
            KeyCode.PAGE_ABC -> {
                page = Page.ABC
                rebuildLayout(width, height)
            }
        }
    }

    private fun findKeyAt(x: Float, y: Float): KeyRect? {
        for (key in keys) {
            if (key.rect.contains(x, y)) return key
        }
        var best: KeyRect? = null
        var bestDist = Float.MAX_VALUE
        for (key in keys) {
            if (y >= key.rect.top - dp(4f) && y <= key.rect.bottom + dp(4f)) {
                val dx = max(0f, max(key.rect.left - x, x - key.rect.right))
                if (dx < bestDist && dx < dp(14f)) {
                    bestDist = dx
                    best = key
                }
            }
        }
        return best
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(backspaceRepeatRunnable)
        handler.removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        value,
        resources.displayMetrics,
    )
}
