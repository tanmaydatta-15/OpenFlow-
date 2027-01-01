package com.tanmaydatta.openwhispr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import com.tanmaydatta.openwhispr.databinding.ActivityOnboardingBinding
import com.tanmaydatta.openwhispr.engine.KeyboardTheme
import com.tanmaydatta.openwhispr.engine.OpenWhisprLanguage
import com.tanmaydatta.openwhispr.engine.OpenWhisprPrefs
import com.tanmaydatta.openwhispr.engine.WaveStyle
import com.tanmaydatta.openwhispr.ui.KeyboardThemePalette
import com.tanmaydatta.openwhispr.ui.VoiceWaveView

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var prefs: OpenWhisprPrefs
    private var currentStep = 0
    private var micRequestedBefore = false
    private val languageRows = mutableListOf<Triple<OpenWhisprLanguage, TextView, ImageView>>()

    private val requestMicLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        micRequestedBefore = true
        refreshDynamicStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = OpenWhisprPrefs(this)

        applyInsets()
        buildLanguageRows()
        setupListeners()
        binding.previewCream.setPalette(KeyboardThemePalette.Cream)
        binding.previewDark.setPalette(KeyboardThemePalette.Darkmatter)
        binding.obWavePreview.setMode(VoiceWaveView.Mode.PREVIEW)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (currentStep > 0) {
                        goToStep(currentStep - 1)
                    } else {
                        finish()
                    }
                }
            },
        )

        goToStep(0)
        applyPalette()
    }

    override fun onResume() {
        super.onResume()
        refreshDynamicStatus()
        applyPalette()
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.onboardingRoot) { view, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = sys.left,
                top = sys.top,
                right = sys.right,
                bottom = sys.bottom,
            )
            insets
        }
    }

    private fun buildLanguageRows() {
        binding.obLanguageCard.removeAllViews()
        languageRows.clear()

        val all = OpenWhisprLanguage.entries
        all.forEachIndexed { index, lang ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52f).toInt()
                setPadding(dp(18f).toInt(), 0, dp(16f).toInt(), 0)
                setOnClickListener {
                    prefs.selectedLanguage = lang
                    refreshLanguageSelection()
                }
            }
            val label = TextView(this).apply {
                text = getString(lang.labelRes)
                textSize = 15.5f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val check = ImageView(this).apply {
                setImageResource(R.drawable.ic_check_circle)
                contentDescription = getString(R.string.cd_status_icon)
                layoutParams = LinearLayout.LayoutParams(dp(20f).toInt(), dp(20f).toInt())
            }
            row.addView(label)
            row.addView(check)
            binding.obLanguageCard.addView(row)
            languageRows.add(Triple(lang, label, check))

            if (index < all.lastIndex) {
                val divider = View(this).apply {
                    tag = "ob_lang_divider"
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(0.5f).toInt().coerceAtLeast(1),
                    ).apply {
                        marginStart = dp(18f).toInt()
                    }
                }
                binding.obLanguageCard.addView(divider)
            }
        }
    }

    private fun setupListeners() {
        binding.btnSkipOnboarding.setOnClickListener { finishOnboarding() }
        binding.btnObBack.setOnClickListener {
            if (currentStep > 0) goToStep(currentStep - 1)
        }
        binding.btnObNext.setOnClickListener {
            if (currentStep < LAST_STEP) {
                goToStep(currentStep + 1)
            } else {
                finishOnboarding()
            }
        }

        binding.cardLookCream.setOnClickListener {
            prefs.keyboardTheme = KeyboardTheme.CREAM
            prefs.matchSystemDarkMode = false
            applyPalette()
        }
        binding.cardLookDark.setOnClickListener {
            prefs.keyboardTheme = KeyboardTheme.DARKMATTER
            prefs.matchSystemDarkMode = false
            applyPalette()
        }

        binding.btnObEnableIme.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        binding.btnObSelectIme.setOnClickListener {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }

        binding.btnObGrantMic.setOnClickListener {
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

        mapOf(
            binding.btnWaveSquiggles to WaveStyle.SQUIGGLES,
            binding.btnWaveCursive to WaveStyle.CURSIVE,
            binding.btnWaveScript to WaveStyle.SCRIPT,
            binding.btnWaveRibbon to WaveStyle.RIBBON,
        ).forEach { (view, style) ->
            view.setOnClickListener {
                prefs.waveStyle = style
                binding.obWavePreview.setWaveStyle(style)
                refreshWaveStyleCards()
            }
        }
    }

    private fun goToStep(step: Int) {
        currentStep = step.coerceIn(0, LAST_STEP)
        binding.stepFlipper.displayedChild = currentStep
        binding.tvStepLabel.text = getString(R.string.ob_step_label, currentStep + 1)
        binding.btnObBack.visibility = if (currentStep == 0) View.GONE else View.VISIBLE
        binding.btnObNext.setText(if (currentStep == LAST_STEP) R.string.ob_finish else R.string.ob_continue)
        binding.btnSkipOnboarding.visibility = if (currentStep == LAST_STEP) View.INVISIBLE else View.VISIBLE
        binding.onboardingScroll.smoothScrollTo(0, 0)
        refreshProgressSegments()
        refreshDynamicStatus()
    }

    private fun finishOnboarding() {
        prefs.onboardingCompleted = true
        finish()
    }

    private fun applyPalette() {
        val p = KeyboardThemePalette.resolve(this, prefs)

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !p.isDark
            isAppearanceLightNavigationBars = !p.isDark
        }

        binding.onboardingRoot.setBackgroundColor(p.screenBackground)
        binding.tvStepLabel.setTextColor(p.secondaryLabel)
        binding.btnSkipOnboarding.setTextColor(p.secondaryLabel)

        listOf(
            binding.tvObLangTitle,
            binding.tvObPrivacyTitle,
            binding.tvObLookTitle,
            binding.tvObEnableTitle,
            binding.tvObMicTitle,
            binding.tvObWaveTitle,
            binding.tvObPrivacyBody,
            binding.tvLookCreamTitle,
            binding.tvLookDarkTitle,
            binding.tvObEnableRowTitle,
            binding.tvObSelectRowTitle,
        ).forEach { it.setTextColor(p.keyLabel) }

        listOf(
            binding.tvObLangSub,
            binding.tvObPrivacyP1,
            binding.tvObPrivacyP2,
            binding.tvObPrivacyP3,
            binding.tvObLookSub,
            binding.tvLookCreamSub,
            binding.tvLookDarkSub,
            binding.tvObEnableSub,
            binding.tvObEnableRowSub,
            binding.tvObSelectRowSub,
            binding.tvObMicSub,
            binding.tvObMicStatusNote,
            binding.tvObWaveSub,
        ).forEach { it.setTextColor(p.secondaryLabel) }

        listOf(binding.ivObPrivacyIcon, binding.ivObMicIcon).forEach {
            it.setColorFilter(p.keyLabel)
        }

        listOf(binding.obLanguageCard, binding.obPrivacyCard, binding.obEnableCard, binding.obWavePreviewCard).forEach {
            it.background = roundedCard(p.cardBackground, p.hairline, 16f, 0.7f)
        }

        listOf(binding.divObPriv1, binding.divObPriv2, binding.divObEnable).forEach {
            it.setBackgroundColor(p.hairline)
        }
        for (i in 0 until binding.obLanguageCard.childCount) {
            val child = binding.obLanguageCard.getChildAt(i)
            if (child.tag == "ob_lang_divider") {
                child.setBackgroundColor(p.hairline)
            }
        }

        binding.btnObNext.backgroundTintList = ColorStateList.valueOf(p.accent)
        binding.btnObNext.setTextColor(p.onAccent)
        binding.btnObBack.setTextColor(p.secondaryLabel)
        binding.btnObGrantMic.setTextColor(p.keyLabel)
        binding.btnObGrantMic.strokeColor = ColorStateList.valueOf(p.hairline)
        binding.btnObEnableIme.setTextColor(p.keyLabel)
        binding.btnObSelectIme.setTextColor(p.keyLabel)

        binding.obWavePreview.setPalette(p)
        binding.obWavePreview.setWaveStyle(prefs.waveStyle)

        refreshProgressSegments()
        refreshLanguageSelection()
        refreshLookSelection()
        refreshWaveStyleCards()
        refreshDynamicStatus()
    }

    private fun refreshProgressSegments() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        val segs = listOf(binding.seg0, binding.seg1, binding.seg2, binding.seg3, binding.seg4, binding.seg5)
        segs.forEachIndexed { idx, view ->
            val color = if (idx <= currentStep) p.accent else p.hairline
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(99f)
                setColor(color)
            }
        }
    }

    private fun refreshLanguageSelection() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        languageRows.forEach { (lang, label, check) ->
            val selected = (lang == prefs.selectedLanguage)
            label.setTextColor(if (selected) p.keyLabel else p.secondaryLabel)
            check.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            check.setColorFilter(p.accent)
        }
    }

    private fun refreshLookSelection() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        val isCream = prefs.keyboardTheme == KeyboardTheme.CREAM
        binding.cardLookCream.background = roundedCard(
            fill = p.cardBackground,
            stroke = if (isCream) p.accent else p.hairline,
            radiusDp = 16f,
            strokeDp = if (isCream) 1.8f else 0.7f,
        )
        binding.cardLookDark.background = roundedCard(
            fill = p.cardBackground,
            stroke = if (!isCream) p.accent else p.hairline,
            radiusDp = 16f,
            strokeDp = if (!isCream) 1.8f else 0.7f,
        )
    }

    private fun refreshWaveStyleCards() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        mapOf(
            binding.btnWaveSquiggles to WaveStyle.SQUIGGLES,
            binding.btnWaveCursive to WaveStyle.CURSIVE,
            binding.btnWaveScript to WaveStyle.SCRIPT,
            binding.btnWaveRibbon to WaveStyle.RIBBON,
        ).forEach { (view, style) ->
            val selected = (style == prefs.waveStyle)
            view.background = roundedCard(
                fill = if (selected) p.accent else p.cardBackground,
                stroke = if (selected) p.accent else p.hairline,
                radiusDp = 14f,
                strokeDp = 0.8f,
            )
            view.setTextColor(if (selected) p.onAccent else p.keyLabel)
        }
    }

    private fun refreshDynamicStatus() {
        val p = KeyboardThemePalette.resolve(this, prefs)
        val imeEnabled = isOpenFlowEnabled()
        val micGranted = hasMicPermission()

        binding.ivObEnableIcon.setImageResource(
            if (imeEnabled) R.drawable.ic_check_circle else R.drawable.ic_keyboard_switch,
        )
        binding.ivObEnableIcon.setColorFilter(if (imeEnabled) p.success else p.keyLabel)
        binding.tvObEnableRowSub.setText(
            if (imeEnabled) R.string.row_enable_keyboard_enabled else R.string.row_enable_keyboard_needed,
        )
        binding.btnObEnableIme.setText(if (imeEnabled) R.string.action_done else R.string.action_enable)
        binding.btnObEnableIme.isEnabled = !imeEnabled
        binding.btnObSelectIme.isEnabled = imeEnabled
        binding.ivObSelectIcon.setColorFilter(if (imeEnabled) p.keyLabel else p.secondaryLabel)

        if (micGranted) {
            binding.ivObMicIcon.setImageResource(R.drawable.ic_check_circle)
            binding.ivObMicIcon.setColorFilter(p.success)
            binding.btnObGrantMic.setText(R.string.status_allowed)
            binding.btnObGrantMic.isEnabled = false
            binding.tvObMicStatusNote.visibility = View.VISIBLE
        } else {
            binding.ivObMicIcon.setImageResource(R.drawable.ic_whispr_voice)
            binding.ivObMicIcon.setColorFilter(p.keyLabel)
            val permanent = micRequestedBefore &&
                !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            binding.btnObGrantMic.setText(if (permanent) R.string.action_settings else R.string.action_grant)
            binding.btnObGrantMic.isEnabled = true
            binding.tvObMicStatusNote.visibility = View.GONE
        }
    }

    private fun roundedCard(fill: Int, stroke: Int, radiusDp: Float, strokeDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp)
            setColor(fill)
            setStroke(dp(strokeDp).toInt().coerceAtLeast(1), stroke)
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

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    companion object {
        private const val LAST_STEP = 5
    }
}
