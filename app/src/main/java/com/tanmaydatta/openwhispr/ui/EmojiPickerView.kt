package com.tanmaydatta.openwhispr.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.tanmaydatta.openwhispr.data.EmojiData

/**
 * Lightweight zero-bloat offline Emoji picker view themed for Cream and Darkmatter OLED.
 */
class EmojiPickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onEmojiSelected(emoji: String)
        fun onBackspace()
        fun onCloseEmoji()
        fun onHaptic(view: View)
    }

    var listener: Listener? = null

    private var palette: KeyboardThemePalette = KeyboardThemePalette.Darkmatter
    private var selectedCategoryIndex: Int = 0

    private val tabRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val grid = GridLayout(context).apply {
        columnCount = 8
    }
    private val scrollView = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    init {
        orientation = VERTICAL
        val side = dp(6)
        setPadding(side, dp(4), side, dp(8))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(tabRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))
        renderCategoryTabs()
        renderEmojis()
    }

    fun setPalette(themePalette: KeyboardThemePalette) {
        palette = themePalette
        setBackgroundColor(palette.keyboardBackground)
        renderCategoryTabs()
        renderEmojis()
    }

    private fun renderCategoryTabs() {
        tabRow.removeAllViews()

        val abcBtn = TextView(context).apply {
            text = "ABC"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(palette.keyLabel)
            background = pillBg(palette.specialKeyBackground, 10f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                listener?.onHaptic(it)
                listener?.onCloseEmoji()
            }
        }
        tabRow.addView(abcBtn, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply {
            marginEnd = dp(4)
        })

        EmojiData.categories.forEachIndexed { idx, cat ->
            val isSelected = (idx == selectedCategoryIndex)
            val tab = TextView(context).apply {
                text = cat.icon
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                background = if (isSelected) pillBg(palette.accentSoft, 10f) else null
                setOnClickListener {
                    listener?.onHaptic(it)
                    selectedCategoryIndex = idx
                    renderCategoryTabs()
                    renderEmojis()
                }
            }
            tabRow.addView(tab, LayoutParams(0, dp(36), 1f))
        }

        val bsBtn = TextView(context).apply {
            text = "⌫"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(palette.keyLabel)
            background = pillBg(palette.specialKeyBackground, 10f)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener {
                listener?.onHaptic(it)
                listener?.onBackspace()
            }
        }
        tabRow.addView(bsBtn, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply {
            marginStart = dp(4)
        })
    }

    private fun renderEmojis() {
        grid.removeAllViews()
        val emojis = EmojiData.categories[selectedCategoryIndex.coerceIn(0, EmojiData.categories.lastIndex)].emojis
        emojis.forEach { emoji ->
            val cell = TextView(context).apply {
                text = emoji
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
                setPadding(0, dp(7), 0, dp(7))
                setOnClickListener {
                    listener?.onHaptic(it)
                    listener?.onEmojiSelected(emoji)
                }
            }
            val params = GridLayout.LayoutParams().apply {
                width = 0
                height = LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            }
            grid.addView(cell, params)
        }
        scrollView.scrollTo(0, 0)
    }

    private fun pillBg(color: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setColor(color)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
