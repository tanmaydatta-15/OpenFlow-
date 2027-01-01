package com.tanmaydatta.openwhispr.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.tanmaydatta.openwhispr.data.ClipboardEntry

/**
 * Privacy-first local clipboard drawer inside the IME.
 * One-tap paste, pin/unpin, delete item, and clear unpinned entries.
 */
class ClipboardDrawerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onPasteClip(text: String)
        fun onTogglePin(id: Long)
        fun onDeleteClip(id: Long)
        fun onClearUnpinned()
        fun onCloseClipboard()
        fun onHaptic(view: View)
    }

    var listener: Listener? = null

    private var palette: KeyboardThemePalette = KeyboardThemePalette.Darkmatter
    private var entries: List<ClipboardEntry> = emptyList()

    private val headerTitle = TextView(context).apply {
        text = "Clipboard · On-Device"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val btnClear = TextView(context).apply {
        text = "Clear"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener {
            listener?.onHaptic(it)
            listener?.onClearUnpinned()
        }
    }
    private val btnBack = TextView(context).apply {
        text = "Back"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener {
            listener?.onHaptic(it)
            listener?.onCloseClipboard()
        }
    }
    private val headerRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(4), dp(10), dp(6))
        addView(headerTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(btnClear, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply { marginEnd = dp(6) })
        addView(btnBack, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)))
    }

    private val listContainer = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(10), dp(2), dp(10), dp(10))
    }
    private val scrollView = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        addView(listContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    init {
        orientation = VERTICAL
        addView(headerRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun render(themePalette: KeyboardThemePalette, items: List<ClipboardEntry>) {
        palette = themePalette
        entries = items
        setBackgroundColor(palette.keyboardBackground)

        headerTitle.setTextColor(palette.secondaryLabel)
        btnClear.setTextColor(palette.secondaryLabel)
        btnClear.background = roundedRect(palette.specialKeyBackground, 10f)
        btnBack.setTextColor(palette.onAccent)
        btnBack.background = roundedRect(palette.accent, 10f)

        listContainer.removeAllViews()
        if (entries.isEmpty()) {
            val empty = TextView(context).apply {
                text = "Copied text will appear here locally.\nNothing leaves your device."
                gravity = Gravity.CENTER
                setTextColor(palette.secondaryLabel)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPadding(dp(16), dp(36), dp(16), dp(36))
            }
            listContainer.addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            return
        }

        entries.forEach { item ->
            val card = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedRect(palette.cardBackground, 12f, palette.hairline)
                setPadding(dp(12), dp(9), dp(8), dp(9))
                setOnClickListener {
                    listener?.onHaptic(it)
                    listener?.onPasteClip(item.text)
                }
            }

            val tvText = TextView(context).apply {
                text = item.text
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(palette.keyLabel)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            }
            card.addView(tvText, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })

            val pinBtn = TextView(context).apply {
                text = if (item.pinned) "📌" else "○"
                gravity = Gravity.CENTER
                setTextColor(if (item.pinned) palette.accent else palette.secondaryLabel)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setOnClickListener {
                    listener?.onHaptic(it)
                    listener?.onTogglePin(item.id)
                }
            }
            card.addView(pinBtn, LayoutParams(dp(34), dp(34)))

            val delBtn = TextView(context).apply {
                text = "✕"
                gravity = Gravity.CENTER
                setTextColor(palette.secondaryLabel)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setOnClickListener {
                    listener?.onHaptic(it)
                    listener?.onDeleteClip(item.id)
                }
            }
            card.addView(delBtn, LayoutParams(dp(34), dp(34)))

            listContainer.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            })
        }
    }

    private fun roundedRect(color: Int, radiusDp: Float, strokeColor: Int? = null): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setColor(color)
            if (strokeColor != null) {
                setStroke(1, strokeColor)
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
