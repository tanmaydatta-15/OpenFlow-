package com.tanmaydatta.openwhispr.engine

import android.content.Context
import android.content.SharedPreferences

class OpenWhisprPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var selectedLanguage: OpenWhisprLanguage
        get() = OpenWhisprLanguage.fromCode(prefs.getString(KEY_LANGUAGE, OpenWhisprLanguage.ENGLISH.code))
        set(value) { prefs.edit().putString(KEY_LANGUAGE, value.code).apply() }

    var dictationMode: DictationMode
        get() = DictationMode.fromPrefValue(prefs.getString(KEY_MODE, DictationMode.TAP_TO_SPEAK.prefValue))
        set(value) { prefs.edit().putString(KEY_MODE, value.prefValue).apply() }

    var smartCleanupEnabled: Boolean
        get() = prefs.getBoolean(KEY_SMART_CLEANUP, true)
        set(value) { prefs.edit().putBoolean(KEY_SMART_CLEANUP, value).apply() }

    var previewBeforeCommit: Boolean
        get() = prefs.getBoolean(KEY_PREVIEW_BEFORE_COMMIT, false)
        set(value) { prefs.edit().putBoolean(KEY_PREVIEW_BEFORE_COMMIT, value).apply() }

    var pauseAutoStopSeconds: Float
        get() = prefs.getFloat(KEY_PAUSE_AUTO_STOP, DEFAULT_PAUSE_AUTO_STOP_SEC).coerceIn(0.5f, 3.0f)
        set(value) { prefs.edit().putFloat(KEY_PAUSE_AUTO_STOP, value.coerceIn(0.5f, 3.0f)).apply() }

    var waveStyle: WaveStyle
        get() = WaveStyle.fromPrefValue(prefs.getString(KEY_WAVE_STYLE, WaveStyle.SQUIGGLES.prefValue))
        set(value) { prefs.edit().putString(KEY_WAVE_STYLE, value.prefValue).apply() }

    var keyboardTheme: KeyboardTheme
        get() = KeyboardTheme.fromPrefValue(prefs.getString(KEY_THEME, KeyboardTheme.DARKMATTER.prefValue))
        set(value) { prefs.edit().putString(KEY_THEME, value.prefValue).apply() }

    var matchSystemDarkMode: Boolean
        get() = prefs.getBoolean(KEY_MATCH_DARK_MODE, true)
        set(value) { prefs.edit().putBoolean(KEY_MATCH_DARK_MODE, value).apply() }

    var keyboardSizePercent: Int
        get() = prefs.getInt(KEY_KEYBOARD_SIZE, 100).coerceIn(85, 120)
        set(value) { prefs.edit().putInt(KEY_KEYBOARD_SIZE, value.coerceIn(85, 120)).apply() }

    var numberRowEnabled: Boolean
        get() = prefs.getBoolean(KEY_NUMBER_ROW, false)
        set(value) { prefs.edit().putBoolean(KEY_NUMBER_ROW, value).apply() }

    var autoCapitalizeEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CAP, true)
        set(value) { prefs.edit().putBoolean(KEY_AUTO_CAP, value).apply() }

    var doubleSpacePeriodEnabled: Boolean
        get() = prefs.getBoolean(KEY_DOUBLE_SPACE_PERIOD, true)
        set(value) { prefs.edit().putBoolean(KEY_DOUBLE_SPACE_PERIOD, value).apply() }

    var swipeDeleteWordsEnabled: Boolean
        get() = prefs.getBoolean(KEY_SWIPE_DELETE_WORDS, true)
        set(value) { prefs.edit().putBoolean(KEY_SWIPE_DELETE_WORDS, value).apply() }

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(value) { prefs.edit().putBoolean(KEY_HAPTICS, value).apply() }

    var soundsEnabled: Boolean
        get() = prefs.getBoolean(KEY_SOUNDS, false)
        set(value) { prefs.edit().putBoolean(KEY_SOUNDS, value).apply() }

    var soundSoftnessPercent: Int
        get() = prefs.getInt(KEY_SOUND_SOFTNESS, 65).coerceIn(0, 100)
        set(value) { prefs.edit().putInt(KEY_SOUND_SOFTNESS, value.coerceIn(0, 100)).apply() }

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        set(value) { prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, value).apply() }

    var personalDictionary: List<String>
        get() {
            val raw = prefs.getString(KEY_PERSONAL_DICT, "").orEmpty()
            if (raw.isBlank()) return emptyList()
            return raw.split(DICT_DELIMITER).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        }
        set(value) {
            val encoded = value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(DICT_DELIMITER)
            prefs.edit().putString(KEY_PERSONAL_DICT, encoded).apply()
        }

    fun addDictionaryTerm(term: String): List<String> {
        val clean = term.trim()
        if (clean.isEmpty()) return personalDictionary
        val updated = personalDictionary.filterNot { it.equals(clean, ignoreCase = true) } + clean
        personalDictionary = updated
        return updated
    }

    fun removeDictionaryTerm(term: String): List<String> {
        val updated = personalDictionary.filterNot { it.equals(term, ignoreCase = true) }
        personalDictionary = updated
        return updated
    }

    companion object {
        private const val PREFS_NAME = "openflow_prefs"
        private const val KEY_LANGUAGE = "language_code"
        private const val KEY_MODE = "dictation_mode"
        private const val KEY_SMART_CLEANUP = "smart_cleanup"
        private const val KEY_PREVIEW_BEFORE_COMMIT = "preview_before_commit"
        private const val KEY_PAUSE_AUTO_STOP = "pause_auto_stop_sec"
        private const val KEY_WAVE_STYLE = "wave_style"
        private const val KEY_THEME = "keyboard_theme"
        private const val KEY_MATCH_DARK_MODE = "match_system_dark_mode"
        private const val KEY_KEYBOARD_SIZE = "keyboard_size_percent"
        private const val KEY_NUMBER_ROW = "number_row_enabled"
        private const val KEY_AUTO_CAP = "auto_capitalize_enabled"
        private const val KEY_DOUBLE_SPACE_PERIOD = "double_space_period_enabled"
        private const val KEY_SWIPE_DELETE_WORDS = "swipe_delete_words_enabled"
        private const val KEY_HAPTICS = "haptics_enabled"
        private const val KEY_SOUNDS = "sounds_enabled"
        private const val KEY_SOUND_SOFTNESS = "sound_softness_percent"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_PERSONAL_DICT = "personal_dictionary"
        private const val DICT_DELIMITER = "\u001F"
        const val DEFAULT_PAUSE_AUTO_STOP_SEC = 1.5f
    }
}
