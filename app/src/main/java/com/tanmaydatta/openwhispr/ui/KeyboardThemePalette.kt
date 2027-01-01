package com.tanmaydatta.openwhispr.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import com.tanmaydatta.openwhispr.engine.KeyboardTheme
import com.tanmaydatta.openwhispr.engine.OpenWhisprPrefs

data class KeyboardThemePalette(
    val isDark: Boolean,
    val keyboardBackground: Int,
    val barBackground: Int,
    val barBorder: Int,
    val keyBackground: Int,
    val keyPressed: Int,
    val specialKeyBackground: Int,
    val specialKeyPressed: Int,
    val keyShadow: Int,
    val keyLabel: Int,
    val secondaryLabel: Int,
    val accent: Int,
    val accentSoft: Int,
    val onAccent: Int,
    val recording: Int,
    val screenBackground: Int,
    val cardBackground: Int,
    val hairline: Int,
    val popupBackground: Int,
) {
    companion object {
        val Cream = KeyboardThemePalette(
            isDark = false,
            keyboardBackground = Color.parseColor("#ECE8E1"),
            barBackground = Color.parseColor("#FAF8F4"),
            barBorder = Color.parseColor("#DDD6CA"),
            keyBackground = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#E8E2D8"),
            specialKeyBackground = Color.parseColor("#DBD5CA"),
            specialKeyPressed = Color.parseColor("#CCC4B7"),
            keyShadow = Color.parseColor("#22000000"),
            keyLabel = Color.parseColor("#1C1917"),
            secondaryLabel = Color.parseColor("#6E6A63"),
            accent = Color.parseColor("#EA580C"),
            accentSoft = Color.parseColor("#FFEDE5"),
            onAccent = Color.parseColor("#FFFFFF"),
            recording = Color.parseColor("#E11D48"),
            screenBackground = Color.parseColor("#F2F2F7"),
            cardBackground = Color.parseColor("#FFFFFF"),
            hairline = Color.parseColor("#E5E5EA"),
            popupBackground = Color.parseColor("#FFFFFF"),
        )

        val Darkmatter = KeyboardThemePalette(
            isDark = true,
            keyboardBackground = Color.parseColor("#000000"),
            barBackground = Color.parseColor("#141416"),
            barBorder = Color.parseColor("#2C2C2E"),
            keyBackground = Color.parseColor("#1C1C1E"),
            keyPressed = Color.parseColor("#303034"),
            specialKeyBackground = Color.parseColor("#111113"),
            specialKeyPressed = Color.parseColor("#27272A"),
            keyShadow = Color.parseColor("#55000000"),
            keyLabel = Color.parseColor("#F5F5F7"),
            secondaryLabel = Color.parseColor("#98989F"),
            accent = Color.parseColor("#FB923C"),
            accentSoft = Color.parseColor("#3A2212"),
            onAccent = Color.parseColor("#141416"),
            recording = Color.parseColor("#FB7185"),
            screenBackground = Color.parseColor("#000000"),
            cardBackground = Color.parseColor("#1C1C1E"),
            hairline = Color.parseColor("#2C2C2E"),
            popupBackground = Color.parseColor("#2C2C2E"),
        )

        fun resolve(context: Context, prefs: OpenWhisprPrefs): KeyboardThemePalette {
            return if (prefs.matchSystemDarkMode) {
                val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                if (nightMask == Configuration.UI_MODE_NIGHT_YES) Darkmatter else Cream
            } else {
                when (prefs.keyboardTheme) {
                    KeyboardTheme.CREAM -> Cream
                    KeyboardTheme.DARKMATTER -> Darkmatter
                }
            }
        }
    }
}
