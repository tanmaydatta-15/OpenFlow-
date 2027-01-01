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
    val success: Int,
) {
    companion object {
        val Cream = KeyboardThemePalette(
            isDark = false,
            keyboardBackground = Color.parseColor("#F5F2EB"),
            barBackground = Color.parseColor("#F5F2EB"),
            barBorder = Color.parseColor("#E5E0D5"),
            keyBackground = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#ECE8DF"),
            specialKeyBackground = Color.parseColor("#E9E4D9"),
            specialKeyPressed = Color.parseColor("#DDD7C9"),
            keyShadow = Color.parseColor("#E5E0D5"),
            keyLabel = Color.parseColor("#1C1B18"),
            secondaryLabel = Color.parseColor("#6F6B63"),
            accent = Color.parseColor("#1C1B18"),
            accentSoft = Color.parseColor("#E9E4D9"),
            onAccent = Color.parseColor("#FFFFFF"),
            recording = Color.parseColor("#D14343"),
            screenBackground = Color.parseColor("#F5F2EB"),
            cardBackground = Color.parseColor("#FFFFFF"),
            hairline = Color.parseColor("#E5E0D5"),
            popupBackground = Color.parseColor("#FFFFFF"),
            success = Color.parseColor("#2E7D4F"),
        )

        val Darkmatter = KeyboardThemePalette(
            isDark = true,
            keyboardBackground = Color.parseColor("#000000"),
            barBackground = Color.parseColor("#000000"),
            barBorder = Color.parseColor("#1C1C1E"),
            keyBackground = Color.parseColor("#1C1C1E"),
            keyPressed = Color.parseColor("#2C2C2E"),
            specialKeyBackground = Color.parseColor("#141416"),
            specialKeyPressed = Color.parseColor("#232326"),
            keyShadow = Color.parseColor("#0D0D0F"),
            keyLabel = Color.parseColor("#F2F2F7"),
            secondaryLabel = Color.parseColor("#8E8E93"),
            accent = Color.parseColor("#F2F2F7"),
            accentSoft = Color.parseColor("#2C2C2E"),
            onAccent = Color.parseColor("#000000"),
            recording = Color.parseColor("#FB7185"),
            screenBackground = Color.parseColor("#000000"),
            cardBackground = Color.parseColor("#141416"),
            hairline = Color.parseColor("#262629"),
            popupBackground = Color.parseColor("#2C2C2E"),
            success = Color.parseColor("#4ADE80"),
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
