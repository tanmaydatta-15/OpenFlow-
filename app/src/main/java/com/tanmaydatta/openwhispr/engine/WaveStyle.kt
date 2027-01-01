package com.tanmaydatta.openwhispr.engine

enum class WaveStyle(val prefValue: String, val label: String) {
    SQUIGGLES("squiggles", "Squiggles"),
    CURSIVE("cursive", "Cursive"),
    SCRIPT("script", "Script"),
    RIBBON("ribbon", "Ribbon");

    companion object {
        fun fromPrefValue(value: String?): WaveStyle {
            return entries.firstOrNull { it.prefValue == value } ?: SQUIGGLES
        }
    }
}
