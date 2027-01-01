package com.tanmaydatta.openwhispr.engine

enum class KeyboardTheme(val prefValue: String) {
    CREAM("cream"),
    DARKMATTER("darkmatter");

    companion object {
        fun fromPrefValue(value: String?): KeyboardTheme {
            return entries.firstOrNull { it.prefValue == value } ?: CREAM
        }
    }
}
