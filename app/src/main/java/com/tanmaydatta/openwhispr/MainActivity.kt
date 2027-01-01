package com.tanmaydatta.openwhispr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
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
        refreshSetupChecklist()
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

        applyInsets()
        setupChecklistListeners()
        buildDynamicChips()
        setupSettingsListeners()
        syncControlsFromPrefs()
        applyPalette()
        verifyOfflineEngine()
    }

    override fun onResume() {
        super.onResume()
        refreshSetupChecklist()
        syncControlsFromPrefs()
        applyPalette()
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

    private fun setupChecklistListeners() {
        binding.btnEnableKeyboard.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        binding.btnSelectKeyboard.setOnClickListener {
            showImePicker()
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
        binding.btnImportModel.setOnClickListener {
            // Zero-permission Android Storage Access Framework document picker
            importModelLauncher.launch(arrayOf("*/*"))
        }
        binding.btnAddDictTerm.setOnClickListener {
            addDictionaryTermFromInput()
        }
        binding.etDictTerm.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addDictionaryTermFromInput()
                true
            } else {
                false
            }
        }
        binding.btnSwitchKeyboardSandbox.setOnClickListener {
            binding.etSandbox.requestFocus()
            showImePicker()
        }
        binding.btnClearSandbox.setOnClickListener {
            binding.etSandbox.text?.clear()
        }
    }

    private fun addDictionaryTermFromInput() {
        val term = binding.etDictTerm.text?.toString()?.trim().orEmpty()
        if (term.isEmpty()) return
        prefs.addDictionaryTerm(term)
        binding.etDictTerm.text?.clear()
        renderDictionaryChips()
    }

    private fun renderDictionaryChips() {
        binding.dictionaryChipGroup.removeAllViews()
        prefs.personalDictionary.forEach { term ->
            val chip = Chip(this).apply {
                text = term
                isCloseIconVisible = true
                setOnCloseIconClickListener {
                    prefs.removeDictionaryTerm(term)
                    renderDictionaryChips()
                }
            }
            binding.dictionaryChipGroup.addView(chip)
        }
    }

    private fun renderInstalledModels(files: List<InstalledModelFile>) {
        binding.installedModelsChipGroup.removeAllViews()
        files.forEach { model ->
            val chip = Chip(this).apply {
                text = "${model.name} (${model.formattedSize})"
                isCloseIconVisible = true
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

    private fun buildDynamicChips() {
        binding.languageChipGroup.removeAllViews()
        OpenWhisprLanguage.entries.forEach { lang ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = getString(lang.labelRes)
                isCheckable = true
                isClickable = true
                tag = lang
                setOnClickListener { prefs.selectedLanguage = lang }
            }
            binding.languageChipGroup.addView(chip)
        }

        binding.waveStyleChipGroup.removeAllViews()
        WaveStyle.entries.forEach { style ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = style.label
                isCheckable = true
                isClickable = true
                tag = style
                setOnClickListener {
                    prefs.waveStyle = style
                    binding.wavePreview.setWaveStyle(style)
                }
            }
            binding.waveStyleChipGroup.addView(chip)
        }

        binding.wavePreview.setMode(VoiceWaveView.Mode.PREVIEW)
    }

    private fun setupSettingsListeners() {
        binding.toggleMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressingListeners) return@addOnButtonCheckedListener
            prefs.dictationMode = if (checkedId == R.id.btnModeHold) {
                DictationMode.HOLD_TO_SPEAK
            } else {
                DictationMode.TAP_TO_SPEAK
            }
        }

        binding.switchSmartCleanup.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.smartCleanupEnabled = isChecked
        }

        binding.switchPreviewBeforeInsert.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.previewBeforeCommit = isChecked
        }

        binding.sliderPauseAutoStop.addOnChangeListener { _, value, fromUser ->
            binding.tvPauseValue.text = String.format(Locale.US, "%.1fs", value)
            if (fromUser) prefs.pauseAutoStopSeconds = value
        }

        binding.toggleTheme.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressingListeners) return@addOnButtonCheckedListener
            prefs.keyboardTheme = if (checkedId == R.id.btnThemeCream) {
                KeyboardTheme.CREAM
            } else {
                KeyboardTheme.DARKMATTER
            }
            if (prefs.matchSystemDarkMode) {
                prefs.matchSystemDarkMode = false
                suppressingListeners = true
                binding.switchMatchDarkMode.isChecked = false
                suppressingListeners = false
            }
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

        binding.switchHaptics.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressingListeners) prefs.hapticsEnabled = isChecked
        }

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
    }

    private fun syncControlsFromPrefs() {
        suppressingListeners = true
        binding.toggleMode.check(
            if (prefs.dictationMode == DictationMode.HOLD_TO_SPEAK) R.id.btnModeHold else R.id.btnModeTap,
        )
        binding.switchSmartCleanup.isChecked = prefs.smartCleanupEnabled
        binding.switchPreviewBeforeInsert.isChecked = prefs.previewBeforeCommit
        binding.sliderPauseAutoStop.value = prefs.pauseAutoStopSeconds
        binding.tvPauseValue.text = String.format(Locale.US, "%.1fs", prefs.pauseAutoStopSeconds)

        binding.toggleTheme.check(
            if (prefs.keyboardTheme == KeyboardTheme.CREAM) R.id.btnThemeCream else R.id.btnThemeDarkmatter,
        )
        binding.switchMatchDarkMode.isChecked = prefs.matchSystemDarkMode
        binding.sliderKeyboardSize.value = prefs.keyboardSizePercent.toFloat()
        binding.tvSizeValue.text = "${prefs.keyboardSizePercent}%"
        binding.switchNumberRow.isChecked = prefs.numberRowEnabled
        binding.switchAutoCap.isChecked = prefs.autoCapitalizeEnabled
        binding.switchDoubleSpace.isChecked = prefs.doubleSpacePeriodEnabled
        binding.switchSwipeDelete.isChecked = prefs.swipeDeleteWordsEnabled

        binding.switchHaptics.isChecked = prefs.hapticsEnabled
        binding.switchSounds.isChecked = prefs.soundsEnabled
        binding.sliderSoundSoftness.value = prefs.soundSoftnessPercent.toFloat()
        binding.sliderSoundSoftness.isEnabled = prefs.soundsEnabled
        binding.tvSoftnessValue.text = "${prefs.soundSoftnessPercent}%"

        for (i in 0 until binding.languageChipGroup.childCount) {
            val chip = binding.languageChipGroup.getChildAt(i) as? Chip ?: continue
            chip.isChecked = (chip.tag == prefs.selectedLanguage)
        }
        for (i in 0 until binding.waveStyleChipGroup.childCount) {
            val chip = binding.waveStyleChipGroup.getChildAt(i) as? Chip ?: continue
            chip.isChecked = (chip.tag == prefs.waveStyle)
        }
        binding.wavePreview.setWaveStyle(prefs.waveStyle)
        renderDictionaryChips()
        suppressingListeners = false
    }

    private fun applyPalette() {
        val p = KeyboardThemePalette.resolve(this, prefs)

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !p.isDark
            isAppearanceLightNavigationBars = !p.isDark
        }

        binding.mainScrollView.setBackgroundColor(p.screenBackground)

        listOf(
            binding.cardSetup,
            binding.cardDictation,
            binding.cardTyping,
            binding.cardFeedback,
            binding.cardSandbox,
        ).forEach { card ->
            card.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18f)
                setColor(p.cardBackground)
                setStroke(dp(0.6f).toInt().coerceAtLeast(1), p.hairline)
            }
        }

        binding.offlineBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999f)
            setColor(p.cardBackground)
            setStroke(dp(0.6f).toInt().coerceAtLeast(1), p.hairline)
        }

        listOf(
            binding.divSetup1, binding.divSetup2, binding.divSetup3,
            binding.divDict1, binding.divDict2, binding.divDict3, binding.divDict4, binding.divDict5, binding.divDict6,
            binding.divTyp1, binding.divTyp2, binding.divTyp3, binding.divTyp4, binding.divTyp5, binding.divTyp6,
            binding.divFb1, binding.divFb2,
        ).forEach { it.setBackgroundColor(p.hairline) }

        listOf(
            binding.hdrSetup, binding.hdrDictation, binding.hdrTyping, binding.hdrFeedback, binding.hdrSandbox,
        ).forEach { it.setTextColor(p.secondaryLabel) }

        listOf(
            binding.tvAppTitle,
            binding.tvEnableTitle, binding.tvSelectTitle, binding.tvMicTitle, binding.tvEngineTitle,
            binding.tvModeLabel, binding.tvCleanupLabel, binding.tvLanguagesLabel,
            binding.tvPauseLabel, binding.tvWaveLabel, binding.tvPreviewSettingLabel, binding.tvDictionaryLabel,
            binding.tvThemeLabel, binding.tvMatchDarkLabel, binding.tvSizeLabel, binding.tvNumberRowLabel,
            binding.tvAutoCapLabel, binding.tvDoubleSpaceLabel, binding.tvSwipeDeleteLabel,
            binding.tvHapticsLabel, binding.tvSoundsLabel, binding.tvSoftnessLabel,
        ).forEach { it.setTextColor(p.keyLabel) }

        listOf(
            binding.tvHeroSubtitle,
            binding.tvEnableSub, binding.tvSelectSub, binding.tvMicSub, binding.tvEngineSub, binding.tvModelImportHint,
            binding.tvCleanupSub, binding.tvPreviewSettingSub,
            binding.tvMatchDarkSub, binding.tvNumberRowSub, binding.tvAutoCapSub, binding.tvDoubleSpaceSub, binding.tvSwipeDeleteSub,
        ).forEach { it.setTextColor(p.secondaryLabel) }

        listOf(binding.tvPauseValue, binding.tvSizeValue, binding.tvSoftnessValue).forEach {
            it.setTextColor(p.accent)
        }

        binding.etDictTerm.setTextColor(p.keyLabel)
        binding.etSandbox.setTextColor(p.keyLabel)
        binding.wavePreview.setPalette(p)
        refreshSetupChecklist()
    }

    private fun refreshSetupChecklist() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        val successColor = ContextCompat.getColor(this, R.color.ow_success)
        val imeEnabled = isOpenWhisprEnabled()
        val micGranted = hasMicPermission()

        if (imeEnabled) {
            binding.ivEnableIcon.setImageResource(R.drawable.ic_check_circle)
            binding.ivEnableIcon.setColorFilter(successColor)
            binding.tvEnableSub.setText(R.string.row_enable_keyboard_enabled)
            binding.btnEnableKeyboard.setText(R.string.action_done)
            binding.btnEnableKeyboard.isEnabled = false
            binding.btnSelectKeyboard.isEnabled = true
        } else {
            binding.ivEnableIcon.setImageResource(R.drawable.ic_keyboard_switch)
            binding.ivEnableIcon.setColorFilter(p.accent)
            binding.tvEnableSub.setText(R.string.row_enable_keyboard_needed)
            binding.btnEnableKeyboard.setText(R.string.action_enable)
            binding.btnEnableKeyboard.isEnabled = true
            binding.btnSelectKeyboard.isEnabled = false
        }

        binding.ivSelectIcon.setColorFilter(p.accent)

        if (micGranted) {
            binding.ivMicIcon.setImageResource(R.drawable.ic_check_circle)
            binding.ivMicIcon.setColorFilter(successColor)
            binding.tvMicSub.setText(R.string.row_mic_granted)
            binding.btnMicAccess.setText(R.string.action_done)
            binding.btnMicAccess.isEnabled = false
        } else {
            binding.ivMicIcon.setImageResource(R.drawable.ic_whispr_voice)
            binding.ivMicIcon.setColorFilter(p.accent)
            binding.tvMicSub.setText(R.string.row_mic_needed)
            val permanent = micRequestedBefore &&
                !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            binding.btnMicAccess.setText(if (permanent) R.string.action_settings else R.string.action_grant)
            binding.btnMicAccess.isEnabled = true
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
                    if (libLinked) {
                        binding.ivEngineIcon.setColorFilter(ContextCompat.getColor(this@MainActivity, R.color.ow_success))
                        binding.tvEngineSub.text = getString(R.string.engine_ready, status.formattedSize)
                    } else {
                        binding.ivEngineIcon.setColorFilter(ContextCompat.getColor(this@MainActivity, R.color.ow_warning))
                        binding.tvEngineSub.text = getString(R.string.engine_model_ready_pending_lib, status.formattedSize)
                    }
                }
                is ModelStatus.MissingModel -> {
                    renderInstalledModels(status.installedFiles)
                    binding.ivEngineIcon.setColorFilter(ContextCompat.getColor(this@MainActivity, R.color.ow_warning))
                    binding.tvEngineSub.setText(R.string.engine_missing_model)
                }
                is ModelStatus.Error -> {
                    renderInstalledModels(ModelStorageManager.listInstalledFiles(this@MainActivity))
                    binding.ivEngineIcon.setColorFilter(ContextCompat.getColor(this@MainActivity, R.color.ow_error))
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

    private fun isOpenWhisprEnabled(): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun showImePicker() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.showInputMethodPicker()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
