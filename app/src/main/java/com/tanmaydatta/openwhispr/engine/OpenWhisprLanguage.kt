package com.tanmaydatta.openwhispr.engine

import androidx.annotation.StringRes
import com.tanmaydatta.openwhispr.R

enum class OpenWhisprLanguage(
    val code: String,
    val shortBadge: String,
    @StringRes val labelRes: Int,
) {
    ENGLISH("en", "EN", R.string.lang_english),
    SPANISH("es", "ES", R.string.lang_spanish),
    FRENCH("fr", "FR", R.string.lang_french),
    GERMAN("de", "DE", R.string.lang_german),
    ITALIAN("it", "IT", R.string.lang_italian),
    PORTUGUESE("pt", "PT", R.string.lang_portuguese),
    DUTCH("nl", "NL", R.string.lang_dutch),
    POLISH("pl", "PL", R.string.lang_polish),
    RUSSIAN("ru", "RU", R.string.lang_russian),
    UKRAINIAN("uk", "UK", R.string.lang_ukrainian);

    companion object {
        fun fromCode(code: String?): OpenWhisprLanguage {
            if (code.isNullOrBlank()) return ENGLISH
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
        }
    }
}
