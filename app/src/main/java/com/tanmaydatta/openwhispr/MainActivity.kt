package com.tanmaydatta.openwhispr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.tanmaydatta.openwhispr.databinding.ActivityMainBinding
import com.tanmaydatta.openwhispr.engine.DictationMode
import com.tanmaydatta.openwhispr.engine.ImportResult
import com.tanmaydatta.openwhispr.engine.InstalledModelFile
import com.tanmaydatta.openwhispr.engine.KeyboardTheme
import com.tanmaydatta.openwhispr.engine.ModelStatus
import com.tanmaydatta.openwhispr.engine.ModelStorageManager
import com.tanmaydatta.openwhispr.engine.OpenWhisprLanguage
import com.tanmaydatta.openwhispr.engine.OpenWhisprPrefs
import com.tanmaydatta.openwhispr.engine.TinyAsrEngine
import com.tanmaydatta.openwhispr.engine.WaveStyle
import com.tanmaydatta.openwhispr.feedback.KeyFeedbackManager
import com.tanmaydatta.openwhispr.ui.KeyboardThemePalette
import com.tanmaydatta.openwhispr.ui.VoiceWaveView
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: OpenWhisprPrefs
    private lateinit var feedback: KeyFeedbackManager
    private var micRequestedBefore = false
    private var suppressingListeners = false

    private val requestMicLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        micRequestedBefore = true
        refreshSetupStatus()
    }

    private val importModelLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            when (val result = ModelStorageManager.importModelFromUri(this@MainActivity, uri)) {
                is ImportResult.Success -> {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.model_import_success, result.fileName, result.formattedSize),
                        Toast.LENGTH_SHORT,
                    ).show()
                    verifyOfflineEngine(forceReload = true)
                }
                is ImportResult.Failure -> {
                    Toast.makeText(this@MainActivity, result.reason, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = OpenWhisprPrefs(this)
        feedback = KeyFeedbackManager(lifecycleScope)

        if (savedInstanceState == null && !prefs.onboardingCompleted) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }

        binding.wavePreview.setMode(VoiceWaveView.Mode.PREVIEW)
        applyInsets()
        setupListeners()
        syncControlsFromPrefs()
        applyPalette()
        verifyOfflineEngine()
    }

    override fun onResume() {
        super.onResume()
        syncControlsFromPrefs()
        applyPalette()
        refreshSetupStatus()
    }

    private fun applyInsets() {
        val baseTop = binding.mainContentContainer.paddingTop
        val baseBottom = binding.mainContentContainer.paddingBottom
        val baseStart = binding.mainContentContainer.paddingStart
        val baseEnd = binding.mainContentContainer.paddingEnd
        ViewCompat.setOnApplyWindowInsetsListener(binding.mainScrollView) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            binding.mainContentContainer.updatePadding(
                left = baseStart + sys.left,
                top = baseTop + sys.top,
                right = baseEnd + sys.right,
                bottom = baseBottom + sys.bottom,
            )
            insets
        }
    }

    private fun setupListeners() {
        // Appearance
        binding.btnThemeCream.setOnClickListener {
            prefs.keyboardTheme = KeyboardTheme.CREAM
            prefs.matchSystemDarkMode = false
            syncControlsFromPrefs()
            applyPalette()
        }
        binding.btnThemeDarkmatter.setOnClickListener {
            prefs.keyboardTheme = KeyboardTheme.DARKMATTER
            prefs.matchSystemDarkMode = false
            syncControlsFromPrefs()
            applyPalette()
        }
        binding.switchMatchDarkMode.setOnCheckedChangeListener { _, isChecked ->
            if (suppressingListeners) return@setOnCheckedChangeListener
            prefs.matchSystemDarkMode = isChecked
            applyPalette()
        }
        binding.sliderKeyboardSize.addOnChangeListener { _, value, fromUser ->
            val pct = value.toInt()
            binding.tvSizeValue.text = "$pct%"
            if (fromUser) prefs.keyboardSizePercent = pct
        }

        // Language & Typing
        binding.rowLanguages.setOnClickListener { showLanguagePickerDialog() }
        binding.switchNumberRow.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.numberRowEnabled = isChecked
        }
        binding.switchAutoCap.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.autoCapitalizeEnabled = isChecked
        }
        binding.switchDoubleSpace.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.doubleSpacePeriodEnabled = isChecked
        }
        binding.switchSwipeDelete.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.swipeDeleteWordsEnabled = isChecked
        }
        binding.btnAddDictTerm.setOnClickListener { addDictionaryTermFromInput() }
        binding.etDictTerm.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addDictionaryTermFromInput()
                true
            } else {
                false
            }
        }

        // Dictation (TinyASR)
        binding.btnModeTap.setOnClickListener {
            prefs.dictationMode = DictationMode.TAP_TO_SPEAK
            refreshSegments()
        }
        binding.btnModeHold.setOnClickListener {
            prefs.dictationMode = DictationMode.HOLD_TO_SPEAK
            refreshSegments()
        }
        mapOf(
            binding.btnSetWaveSquiggles to WaveStyle.SQUIGGLES,
            binding.btnSetWaveCursive to WaveStyle.CURSIVE,
            binding.btnSetWaveScript to WaveStyle.SCRIPT,
            binding.btnSetWaveRibbon to WaveStyle.RIBBON,
        ).forEach { (btn, style) ->
            btn.setOnClickListener {
                prefs.waveStyle = style
                binding.wavePreview.setWaveStyle(style)
                refreshSegments()
            }
        }
        binding.sliderPauseAutoStop.addOnChangeListener { _, value, fromUser ->
            binding.tvPauseValue.text = String.format(Locale.US, "%.1fs", value)
            if (fromUser) prefs.pauseAutoStopSeconds = value
        }
        binding.switchSmartCleanup.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.smartCleanupEnabled = isChecked
        }
        binding.switchPreviewBeforeInsert.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.previewBeforeCommit = isChecked
        }
        binding.btnImportModel.setOnClickListener {
            importModelLauncher.launch(arrayOf("*/*"))
        }
        binding.btnMicAccess.setOnClickListener {
            if (hasMicPermission()) return@setOnClickListener
            val showRationale = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            if (micRequestedBefore && !showRationale) {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null),
                    ),
                )
            } else {
                requestMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        // Sounds & Haptics
        binding.switchSounds.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.soundsEnabled = isChecked
            binding.sliderSoundSoftness.isEnabled = isChecked
            if (isChecked && !suppressingListeners) {
                feedback.previewSound(prefs.soundSoftnessPercent)
            }
        }
        binding.sliderSoundSoftness.addOnChangeListener { _, value, fromUser ->
            val pct = value.toInt()
            binding.tvSoftnessValue.text = "$pct%"
            if (fromUser) {
                prefs.soundSoftnessPercent = pct
                if (prefs.soundsEnabled) feedback.previewSound(pct)
            }
        }
        binding.switchHaptics.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.hapticsEnabled = isChecked
        }

        // Setup & Onboarding
        binding.btnEnableKeyboard.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        binding.btnSelectKeyboard.setOnClickListener { showImePicker() }
        binding.rowReplayOnboarding.setOnClickListener {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }

        // Sandbox
        binding.btnSwitchKeyboardSandbox.setOnClickListener {
            binding.etSandbox.requestFocus()
            showImePicker()
        }
        binding.btnClearSandbox.setOnClickListener {
            binding.etSandbox.text?.clear()
        }
    }

    private fun showLanguagePickerDialog() {
        val all = OpenWhisprLanguage.entries
        val names = all.map { getString(it.labelRes) }.toTypedArray()
        val currentIdx = all.indexOf(prefs.selectedLanguage).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.row_languages)
            .setSingleChoiceItems(names, currentIdx) { dialog, which ->
                prefs.selectedLanguage = all[which]
                binding.tvSelectedLanguageValue.text = getString(all[which].labelRes)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addDictionaryTermFromInput() {
        val term = binding.etDictTerm.text?.toString()?.trim().orEmpty()
        if (term.isEmpty()) return
        prefs.addDictionaryTerm(term)
        binding.etDictTerm.text?.clear()
        renderDictionaryChips()
    }

    private fun renderDictionaryChips() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        binding.dictionaryChipGroup.removeAllViews()
        prefs.personalDictionary.forEach { term ->
            val chip = Chip(this).apply {
                text = term
                isCloseIconVisible = true
                chipBackgroundColor = ColorStateList.valueOf(p.specialKeyBackground)
                setTextColor(p.keyLabel)
                closeIconTint = ColorStateList.valueOf(p.secondaryLabel)
                chipStrokeWidth = 0f
                setOnCloseIconClickListener {
                    prefs.removeDictionaryTerm(term)
                    renderDictionaryChips()
                }
            }
            binding.dictionaryChipGroup.addView(chip)
        }
    }

    private fun renderInstalledModels(files: List<InstalledModelFile>) {
        val p = KeyboardThemePalette.resolve(this, prefs)
        binding.installedModelsChipGroup.removeAllViews()
        files.forEach { model ->
            val chip = Chip(this).apply {
                text = "${model.name} (${model.formattedSize})"
                isCloseIconVisible = true
                chipBackgroundColor = ColorStateList.valueOf(p.specialKeyBackground)
                setTextColor(p.keyLabel)
                closeIconTint = ColorStateList.valueOf(p.secondaryLabel)
                chipStrokeWidth = 0f
                setOnCloseIconClickListener {
                    lifecycleScope.launch {
                        ModelStorageManager.deleteModelFile(this@MainActivity, model.name)
                        verifyOfflineEngine(forceReload = true)
                    }
                }
            }
            binding.installedModelsChipGroup.addView(chip)
        }
    }

    private fun syncControlsFromPrefs() {
        suppressingListeners = true
        binding.switchMatchDarkMode.isChecked = prefs.matchSystemDarkMode
        binding.sliderKeyboardSize.value = prefs.keyboardSizePercent.toFloat()
        binding.tvSizeValue.text = "${prefs.keyboardSizePercent}%"

        binding.tvSelectedLanguageValue.text = getString(prefs.selectedLanguage.labelRes)
        binding.switchNumberRow.isChecked = prefs.numberRowEnabled
        binding.switchAutoCap.isChecked = prefs.autoCapitalizeEnabled
        binding.switchDoubleSpace.isChecked = prefs.doubleSpacePeriodEnabled
        binding.switchSwipeDelete.isChecked = prefs.swipeDeleteWordsEnabled

        binding.sliderPauseAutoStop.value = prefs.pauseAutoStopSeconds
        binding.tvPauseValue.text = String.format(Locale.US, "%.1fs", prefs.pauseAutoStopSeconds)
        binding.switchSmartCleanup.isChecked = prefs.smartCleanupEnabled
        binding.switchPreviewBeforeInsert.isChecked = prefs.previewBeforeCommit
        binding.wavePreview.setWaveStyle(prefs.waveStyle)

        binding.switchSounds.isChecked = prefs.soundsEnabled
        binding.sliderSoundSoftness.value = prefs.soundSoftnessPercent.toFloat()
        binding.sliderSoundSoftness.isEnabled = prefs.soundsEnabled
        binding.tvSoftnessValue.text = "${prefs.soundSoftnessPercent}%"
        binding.switchHaptics.isChecked = prefs.hapticsEnabled
        suppressingListeners = false

        renderDictionaryChips()
        refreshSegments()
    }

    private fun applyPalette() {
        val p = KeyboardThemePalette.resolve(this, prefs)

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !p.isDark
            isAppearanceLightNavigationBars = !p.isDark
        }

        binding.mainScrollView.setBackgroundColor(p.screenBackground)

        listOf(
            binding.cardAppearance,
            binding.cardLanguageTyping,
            binding.cardDictation,
            binding.cardFeedback,
            binding.cardSetup,
            binding.cardSandbox,
        ).forEach { card ->
            card.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16f)
                setColor(p.cardBackground)
                setStroke(dp(0.6f).toInt().coerceAtLeast(1), p.hairline)
            }
        }

        listOf(
            binding.divApp1, binding.divApp2,
            binding.divTyp1, binding.divTyp2, binding.divTyp3, binding.divTyp4, binding.divTyp5,
            binding.divDict1, binding.divDict2, binding.divDict3, binding.divDict4, binding.divDict5, binding.divDict6,
            binding.divFb1, binding.divFb2,
            binding.divSetup1, binding.divSetup2,
        ).forEach { it.setBackgroundColor(p.hairline) }

        listOf(
            binding.hdrAppearance, binding.hdrLanguageTyping, binding.hdrDictation,
            binding.hdrFeedback, binding.hdrSetup, binding.hdrSandbox,
        ).forEach { it.setTextColor(p.secondaryLabel) }

        listOf(
            binding.tvAppTitle,
            binding.tvThemeLabel, binding.tvMatchDarkLabel, binding.tvSizeLabel,
            binding.tvLanguagesLabel, binding.tvNumberRowLabel, binding.tvAutoCapLabel,
            binding.tvDoubleSpaceLabel, binding.tvSwipeDeleteLabel, binding.tvDictionaryLabel,
            binding.tvModeLabel, binding.tvWaveLabel, binding.tvPauseLabel,
            binding.tvCleanupLabel, binding.tvPreviewSettingLabel, binding.tvEngineTitle, binding.tvMicTitle,
            binding.tvSoundsLabel, binding.tvSoftnessLabel, binding.tvHapticsLabel,
            binding.tvEnableTitle, binding.tvSelectTitle, binding.tvReplayTitle,
        ).forEach { it.setTextColor(p.keyLabel) }

        listOf(
            binding.tvHeroSubtitle, binding.tvMatchDarkSub, binding.tvSelectedLanguageValue,
            binding.tvCleanupSub, binding.tvPreviewSettingSub, binding.tvEngineSub,
            binding.tvEnableSub, binding.tvReplaySub,
            binding.tvSizeValue, binding.tvPauseValue, binding.tvSoftnessValue,
        ).forEach { it.setTextColor(p.secondaryLabel) }

        listOf(binding.ivHeaderShield, binding.ivLangChevron, binding.ivReplayChevron).forEach {
            it.setColorFilter(p.secondaryLabel)
        }

        // Monochrome minimal action text buttons
        listOf(
            binding.btnAddDictTerm,
            binding.btnImportModel,
            binding.btnMicAccess,
            binding.btnEnableKeyboard,
            binding.btnSelectKeyboard,
            binding.btnSwitchKeyboardSandbox,
            binding.btnClearSandbox,
        ).forEach { it.setTextColor(p.keyLabel) }

        binding.etDictTerm.setTextColor(p.keyLabel)
        binding.etDictTerm.setHintTextColor(p.secondaryLabel)
        binding.etSandbox.setTextColor(p.keyLabel)
        binding.etSandbox.setHintTextColor(p.secondaryLabel)

        styleMonochromeSwitches(
            p,
            binding.switchMatchDarkMode,
            binding.switchNumberRow,
            binding.switchAutoCap,
            binding.switchDoubleSpace,
            binding.switchSwipeDelete,
            binding.switchSmartCleanup,
            binding.switchPreviewBeforeInsert,
            binding.switchSounds,
            binding.switchHaptics,
        )
        styleMonochromeSliders(
            p,
            binding.sliderKeyboardSize,
            binding.sliderPauseAutoStop,
            binding.sliderSoundSoftness,
        )

        binding.wavePreview.setPalette(p)
        refreshSegments()
        renderDictionaryChips()
        refreshSetupStatus()
    }

    private fun styleMonochromeSwitches(p: KeyboardThemePalette, vararg switches: MaterialSwitch) {
        val trackStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(p.accent, p.specialKeyBackground),
        )
        val thumbStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(p.onAccent, p.secondaryLabel),
        )
        val strokeStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(p.accent, p.hairline),
        )
        switches.forEach { sw ->
            sw.trackTintList = trackStates
            sw.thumbTintList = thumbStates
            sw.trackDecorationTintList = strokeStates
        }
    }

    private fun styleMonochromeSliders(p: KeyboardThemePalette, vararg sliders: Slider) {
        val active = ColorStateList.valueOf(p.accent)
        val inactive = ColorStateList.valueOf(p.hairline)
        sliders.forEach { sl ->
            sl.thumbTintList = active
            sl.trackActiveTintList = active
            sl.trackInactiveTintList = inactive
            sl.tickActiveTintList = inactive
            sl.tickInactiveTintList = inactive
        }
    }

    private fun refreshSegments() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        val trackBg = {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10f)
                setColor(p.specialKeyBackground)
            }
        }
        binding.themeSegmentContainer.background = trackBg()
        binding.modeSegmentContainer.background = trackBg()
        binding.waveSegmentContainer.background = trackBg()

        styleSegTab(binding.btnThemeCream, !p.isDark, p)
        styleSegTab(binding.btnThemeDarkmatter, p.isDark, p)

        styleSegTab(binding.btnModeTap, prefs.dictationMode == DictationMode.TAP_TO_SPEAK, p)
        styleSegTab(binding.btnModeHold, prefs.dictationMode == DictationMode.HOLD_TO_SPEAK, p)

        mapOf(
            binding.btnSetWaveSquiggles to WaveStyle.SQUIGGLES,
            binding.btnSetWaveCursive to WaveStyle.CURSIVE,
            binding.btnSetWaveScript to WaveStyle.SCRIPT,
            binding.btnSetWaveRibbon to WaveStyle.RIBBON,
        ).forEach { (tab, style) ->
            styleSegTab(tab, prefs.waveStyle == style, p)
        }
    }

    private fun styleSegTab(view: android.widget.TextView, selected: Boolean, p: KeyboardThemePalette) {
        if (selected) {
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8f)
                setColor(p.cardBackground)
                setStroke(dp(0.5f).toInt().coerceAtLeast(1), p.hairline)
            }
            view.setTextColor(p.keyLabel)
        } else {
            view.background = null
            view.setTextColor(p.secondaryLabel)
        }
    }

    private fun refreshSetupStatus() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        val imeEnabled = isOpenFlowEnabled()
        val micGranted = hasMicPermission()

        binding.tvEnableSub.setText(
            if (imeEnabled) R.string.row_enable_keyboard_enabled else R.string.row_enable_keyboard_needed,
        )
        binding.btnEnableKeyboard.setText(if (imeEnabled) R.string.action_done else R.string.action_enable)
        binding.btnEnableKeyboard.isEnabled = !imeEnabled
        binding.btnSelectKeyboard.isEnabled = imeEnabled

        if (micGranted) {
            binding.tvMicStatusBadge.visibility = View.VISIBLE
            binding.tvMicStatusBadge.setTextColor(p.success)
            binding.btnMicAccess.visibility = View.GONE
        } else {
            binding.tvMicStatusBadge.visibility = View.GONE
            binding.btnMicAccess.visibility = View.VISIBLE
            val permanent = micRequestedBefore &&
                !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            binding.btnMicAccess.setText(if (permanent) R.string.action_settings else R.string.action_grant)
        }
    }

    private fun verifyOfflineEngine(forceReload: Boolean = false) {
        binding.tvEngineSub.setText(R.string.engine_checking)
        lifecycleScope.launch {
            val status = TinyAsrEngine.shared.ensureInitialized(this@MainActivity, forceReload = forceReload)
            val libLinked = TinyAsrEngine.shared.isTinyAsrLinked()
            when (status) {
                is ModelStatus.Ready -> {
                    renderInstalledModels(status.installedFiles)
                    binding.tvEngineSub.text = if (libLinked) {
                        getString(R.string.engine_ready, status.formattedSize)
                    } else {
                        getString(R.string.engine_model_ready_pending_lib, status.formattedSize)
                    }
                }
                is ModelStatus.MissingModel -> {
                    renderInstalledModels(status.installedFiles)
                    binding.tvEngineSub.setText(R.string.models_none_short)
                }
                is ModelStatus.Error -> {
                    renderInstalledModels(ModelStorageManager.listInstalledFiles(this@MainActivity))
                    binding.tvEngineSub.text = getString(R.string.engine_error, status.reason)
                }
            }
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun isOpenFlowEnabled(): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun showImePicker() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.showInputMethodPicker()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
