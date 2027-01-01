package com.tanmaydatta.openwhispr.ime

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.text.InputType
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.view.ContextThemeWrapper
import com.google.android.material.color.DynamicColors
import com.tanmaydatta.openwhispr.MainActivity
import com.tanmaydatta.openwhispr.R
import com.tanmaydatta.openwhispr.audio.AudioRecorderManager
import com.tanmaydatta.openwhispr.data.ClipboardStore
import com.tanmaydatta.openwhispr.databinding.ImeOpenwhisprBinding
import com.tanmaydatta.openwhispr.engine.DictationMode
import com.tanmaydatta.openwhispr.engine.ModelStatus
import com.tanmaydatta.openwhispr.engine.OpenWhisprLanguage
import com.tanmaydatta.openwhispr.engine.OpenWhisprPrefs
import com.tanmaydatta.openwhispr.engine.TextPolisher
import com.tanmaydatta.openwhispr.engine.TinyAsrEngine
import com.tanmaydatta.openwhispr.engine.TranscriptionResult
import com.tanmaydatta.openwhispr.feedback.KeyFeedbackManager
import com.tanmaydatta.openwhispr.ui.ClipboardDrawerView
import com.tanmaydatta.openwhispr.ui.EmojiPickerView
import com.tanmaydatta.openwhispr.ui.KeyboardThemePalette
import com.tanmaydatta.openwhispr.ui.KeyboardView
import com.tanmaydatta.openwhispr.ui.VoiceWaveView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

class OpenWhisprIMEService :
    InputMethodService(),
    KeyboardView.Listener,
    EmojiPickerView.Listener,
    ClipboardDrawerView.Listener {

    private enum class ActivePanel { KEYBOARD, EMOJI, CLIPBOARD }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var prefs: OpenWhisprPrefs
    private lateinit var recorder: AudioRecorderManager
    private lateinit var feedback: KeyFeedbackManager
    private lateinit var clipboardStore: ClipboardStore
    private var clipboardManager: ClipboardManager? = null

    private var binding: ImeOpenwhisprBinding? = null
    private var activePalette: KeyboardThemePalette = KeyboardThemePalette.Darkmatter
    private var activePanel: ActivePanel = ActivePanel.KEYBOARD
    private var isTranscribing: Boolean = false
    private var statusResetJob: Job? = null
    private var statusOpensApp: Boolean = false
    private var currentImeAction: Int = EditorInfo.IME_ACTION_NONE
    private var currentInputType: Int = InputType.TYPE_CLASS_TEXT

    // Double-space period tracking
    private var lastSpaceTapMs: Long = 0L

    // Last committed dictation state (for Undo + Raw/Fix swap in place)
    private var lastCommittedLength: Int = 0
    private var lastRawTranscript: String = ""
    private var lastPolishedTranscript: String = ""
    private var showingRawAfterCommit: Boolean = false

    // Pending preview strip transcript
    private var pendingRaw: String = ""
    private var pendingPolished: String = ""
    private var pendingShowRaw: Boolean = false

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = OpenWhisprPrefs(this)
        recorder = AudioRecorderManager(this, serviceScope)
        feedback = KeyFeedbackManager(serviceScope)
        clipboardStore = ClipboardStore(this)
        clipboardManager = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipboardListener)
        captureCurrentClipboard()

        serviceScope.launch {
            TinyAsrEngine.shared.ensureInitialized(this@OpenWhisprIMEService)
        }
    }

    override fun onCreateInputView(): View {
        val themedContext = DynamicColors.wrapContextIfAvailable(
            ContextThemeWrapper(this, R.style.Theme_OpenWhispr_IME),
        )
        val viewBinding = ImeOpenwhisprBinding.inflate(LayoutInflater.from(themedContext))
        binding = viewBinding
        viewBinding.keyboardView.listener = this
        viewBinding.emojiPickerView.listener = this
        viewBinding.clipboardDrawerView.listener = this
        setupTopBarControls(viewBinding)
        setupPreviewControls(viewBinding)
        observeRecorderStreams()
        applyThemeAndSettings()
        return viewBinding.root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        currentImeAction = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        currentInputType = info?.inputType ?: InputType.TYPE_CLASS_TEXT
        clearLastDictationState()
        dismissPreview()
        switchPanel(ActivePanel.KEYBOARD)
        captureCurrentClipboard()
        applyThemeAndSettings()
        updateAutoCapitalize()
        checkReadyState()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        updateAutoCapitalize()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopDictationImmediate()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        stopDictationImmediate()
        super.onWindowHidden()
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipboardListener)
        stopDictationImmediate()
        serviceScope.cancel()
        binding = null
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTopBarControls(viewBinding: ImeOpenwhisprBinding) {
        viewBinding.btnTools.setOnClickListener { view ->
            onKeyFeedback(view, isSpecial = true)
            openSettingsApp()
        }

        viewBinding.btnClipboard.setOnClickListener { view ->
            onKeyFeedback(view, isSpecial = true)
            if (activePanel == ActivePanel.CLIPBOARD) {
                switchPanel(ActivePanel.KEYBOARD)
            } else {
                captureCurrentClipboard()
                switchPanel(ActivePanel.CLIPBOARD)
            }
        }

        viewBinding.tvLangBadge.setOnClickListener { view ->
            onKeyFeedback(view, isSpecial = true)
            val all = OpenWhisprLanguage.entries
            val nextIdx = (all.indexOf(prefs.selectedLanguage) + 1) % all.size
            prefs.selectedLanguage = all[nextIdx]
            viewBinding.tvLangBadge.text = prefs.selectedLanguage.shortBadge
        }

        viewBinding.btnUndo.setOnClickListener { view ->
            onKeyFeedback(view, isSpecial = true)
            if (lastCommittedLength > 0) {
                currentInputConnection?.deleteSurroundingText(lastCommittedLength, 0)
                clearLastDictationState()
            }
        }

        // Toggle between raw and polished transcript right after insertion
        viewBinding.tvRawToggle.setOnClickListener { view ->
            onKeyFeedback(view, isSpecial = true)
            if (lastCommittedLength <= 0 || lastRawTranscript == lastPolishedTranscript) return@setOnClickListener
            val ic = currentInputConnection ?: return@setOnClickListener
            val nextShowRaw = !showingRawAfterCommit
            val replacement = (if (nextShowRaw) lastRawTranscript else lastPolishedTranscript) + " "
            ic.deleteSurroundingText(lastCommittedLength, 0)
            ic.commitText(replacement, 1)
            lastCommittedLength = replacement.length
            showingRawAfterCommit = nextShowRaw
            updateUndoAndRawVisibility()
        }

        viewBinding.tvDictationStatus.setOnClickListener {
            if (statusOpensApp) {
                openSettingsApp()
            }
        }

        viewBinding.btnVoice.setOnTouchListener { view, event ->
            if (prefs.dictationMode == DictationMode.HOLD_TO_SPEAK) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        onKeyFeedback(view, isSpecial = true)
                        startDictation(autoStopOnSilence = false)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        if (recorder.isRecording) {
                            onKeyFeedback(view, isSpecial = true)
                            recorder.stopRecording()
                        }
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        }

        viewBinding.btnVoice.setOnClickListener { view ->
            if (prefs.dictationMode == DictationMode.TAP_TO_SPEAK) {
                onKeyFeedback(view, isSpecial = true)
                if (recorder.isRecording) {
                    recorder.stopRecording()
                } else {
                    startDictation(autoStopOnSilence = true)
                }
            }
        }
    }

    private fun setupPreviewControls(viewBinding: ImeOpenwhisprBinding) {
        viewBinding.btnPreviewRawToggle.setOnClickListener { view ->
            onKeyFeedback(view, isSpecial = true)
            pendingShowRaw = !pendingShowRaw
            refreshPreviewStrip()
        }
        viewBinding.btnPreviewDiscard.setOnClickListener { view ->
            onKeyFeedback(view, isSpecial = true)
            dismissPreview()
            setIdlePrompt()
        }
        viewBinding.btnPreviewInsert.setOnClickListener { view ->
            onKeyFeedback(view, isSpecial = true)
            val chosen = if (pendingShowRaw) pendingRaw else pendingPolished
            commitDictatedPair(raw = pendingRaw, polished = pendingPolished, insertRaw = pendingShowRaw)
            dismissPreview()
            if (chosen.isNotEmpty()) {
                showTransientStatus(getString(R.string.ime_status_inserted_short))
            }
        }
    }

    private fun observeRecorderStreams() {
        serviceScope.launch {
            recorder.amplitude.collectLatest { level ->
                binding?.voiceWaveView?.updateAmplitude(level)
            }
        }
        serviceScope.launch {
            recorder.elapsedMs.collectLatest { _ ->
                // Waveform fills the entire 48dp bar cleanly with no cluttered timer labels
            }
        }
    }

    private fun applyThemeAndSettings() {
        val viewBinding = binding ?: return
        val palette = KeyboardThemePalette.resolve(this, prefs)
        activePalette = palette

        viewBinding.imeContainer.setBackgroundColor(palette.keyboardBackground)
        viewBinding.dictationBar.setBackgroundColor(palette.barBackground)

        viewBinding.previewStrip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12f)
            setColor(palette.cardBackground)
            setStroke(dp(0.6f).toInt().coerceAtLeast(1), palette.hairline)
        }
        viewBinding.tvPreviewText.setTextColor(palette.keyLabel)
        viewBinding.btnPreviewRawToggle.background = pillDrawable(palette.accentSoft, 10f)
        viewBinding.btnPreviewRawToggle.setTextColor(palette.keyLabel)
        viewBinding.btnPreviewDiscard.background = pillDrawable(palette.specialKeyBackground, 10f)
        viewBinding.btnPreviewDiscard.setTextColor(palette.secondaryLabel)
        viewBinding.btnPreviewInsert.background = pillDrawable(palette.accent, 10f)
        viewBinding.btnPreviewInsert.setTextColor(palette.onAccent)

        // Quiet text-only utility styling (no pill clutter)
        viewBinding.tvLangBadge.setTextColor(palette.secondaryLabel)
        viewBinding.tvLangBadge.text = prefs.selectedLanguage.shortBadge
        viewBinding.tvRawToggle.setTextColor(palette.keyLabel)

        viewBinding.btnTools.imageTintList = ColorStateList.valueOf(palette.secondaryLabel)
        viewBinding.btnClipboard.imageTintList = ColorStateList.valueOf(
            if (activePanel == ActivePanel.CLIPBOARD) palette.keyLabel else palette.secondaryLabel,
        )
        viewBinding.btnUndo.setTextColor(palette.keyLabel)
        viewBinding.btnUndo.iconTint = ColorStateList.valueOf(palette.keyLabel)
        viewBinding.tvDictationStatus.setTextColor(palette.secondaryLabel)

        viewBinding.voiceWaveView.setPalette(palette)
        viewBinding.voiceWaveView.setWaveStyle(prefs.waveStyle)
        refreshVoiceButtonStyle()

        viewBinding.keyboardView.applyConfig(
            themePalette = palette,
            numberRow = prefs.numberRowEnabled,
            swipeDeleteWords = prefs.swipeDeleteWordsEnabled,
            sizePercent = prefs.keyboardSizePercent,
            enterImeAction = currentImeAction,
            spaceLabel = getString(R.string.ime_space),
        )
        viewBinding.emojiPickerView.setPalette(palette)
        if (activePanel == ActivePanel.CLIPBOARD) {
            viewBinding.clipboardDrawerView.render(palette, clipboardStore.loadEntries())
        }

        if (!recorder.isRecording && !isTranscribing && !statusOpensApp) {
            setIdlePrompt()
        }
    }

    private fun switchPanel(panel: ActivePanel) {
        activePanel = panel
        val viewBinding = binding ?: return
        viewBinding.keyboardView.visibility = if (panel == ActivePanel.KEYBOARD) View.VISIBLE else View.GONE
        viewBinding.emojiPickerView.visibility = if (panel == ActivePanel.EMOJI) View.VISIBLE else View.GONE
        viewBinding.clipboardDrawerView.visibility = if (panel == ActivePanel.CLIPBOARD) View.VISIBLE else View.GONE

        viewBinding.btnClipboard.imageTintList = ColorStateList.valueOf(
            if (panel == ActivePanel.CLIPBOARD) activePalette.accent else activePalette.secondaryLabel,
        )
        if (panel == ActivePanel.EMOJI) {
            viewBinding.emojiPickerView.setPalette(activePalette)
        } else if (panel == ActivePanel.CLIPBOARD) {
            viewBinding.clipboardDrawerView.render(activePalette, clipboardStore.loadEntries())
        }
    }

    private fun refreshVoiceButtonStyle() {
        val btn = binding?.btnVoice ?: return
        val isRecording = recorder.isRecording
        btn.background = null
        btn.imageTintList = ColorStateList.valueOf(
            if (isRecording) activePalette.recording else activePalette.keyLabel,
        )
        btn.setImageResource(if (isRecording) R.drawable.ic_stop else R.drawable.ic_whispr_voice)
        btn.contentDescription = getString(if (isRecording) R.string.cd_voice_stop else R.string.cd_voice_button)
    }

    private fun checkReadyState() {
        if (!recorder.hasRecordPermission()) {
            showSetupStatus(getString(R.string.ime_status_mic_needed))
            return
        }
        serviceScope.launch {
            when (TinyAsrEngine.shared.ensureInitialized(this@OpenWhisprIMEService)) {
                is ModelStatus.Ready -> {
                    if (!TinyAsrEngine.shared.isTinyAsrLinked()) {
                        showSetupStatus(getString(R.string.ime_status_lib_pending))
                    } else if (!recorder.isRecording && !isTranscribing) {
                        setIdlePrompt()
                    }
                }
                is ModelStatus.MissingModel -> showSetupStatus(getString(R.string.ime_status_model_missing))
                is ModelStatus.Error -> showSetupStatus(getString(R.string.ime_status_model_missing))
            }
        }
    }

    private fun startDictation(autoStopOnSilence: Boolean) {
        if (isTranscribing) return
        if (!recorder.hasRecordPermission()) {
            showSetupStatus(getString(R.string.ime_status_mic_needed))
            openSettingsApp()
            return
        }

        statusResetJob?.cancel()
        statusOpensApp = false
        val silenceMs = (prefs.pauseAutoStopSeconds * 1000f).toLong().coerceIn(500L, 3_000L)

        val started = recorder.startRecording(
            autoStopOnSilence = autoStopOnSilence,
            silenceAutoStopMs = silenceMs,
            onChunkReady = { pcmData, isFinalChunk ->
                handleChunkReady(pcmData, isFinalChunk)
            },
            onError = { err ->
                showWaveActive(VoiceWaveView.Mode.IDLE)
                refreshVoiceButtonStyle()
                showTransientStatus(err)
            },
        )
        if (started) {
            binding?.voiceWaveView?.setWaveStyle(prefs.waveStyle)
            showWaveActive(VoiceWaveView.Mode.LISTENING)
            refreshVoiceButtonStyle()
        }
    }

    private fun handleChunkReady(pcmData: FloatArray, isFinalChunk: Boolean) {
        if (pcmData.isEmpty()) {
            if (isFinalChunk) {
                showWaveActive(VoiceWaveView.Mode.IDLE)
                refreshVoiceButtonStyle()
                showTransientStatus(getString(R.string.ime_status_no_speech))
            }
            return
        }

        if (isFinalChunk) {
            isTranscribing = true
            showWaveActive(VoiceWaveView.Mode.TRANSCRIBING)
            refreshVoiceButtonStyle()
        }

        val lang = prefs.selectedLanguage
        val dictionary = prefs.personalDictionary
        val polishEnabled = prefs.smartCleanupEnabled
        val showPreview = prefs.previewBeforeCommit && isFinalChunk

        serviceScope.launch {
            val result = TinyAsrEngine.shared.transcribe(
                context = this@OpenWhisprIMEService,
                pcmData = pcmData,
                language = lang,
                contextTerms = dictionary,
            )
            if (isFinalChunk) {
                isTranscribing = false
                showWaveActive(VoiceWaveView.Mode.IDLE)
                refreshVoiceButtonStyle()
            }

            when (result) {
                is TranscriptionResult.Success -> {
                    val raw = result.text.trim()
                    val polished = TextPolisher.polish(raw, polishEnabled, dictionary)
                    if (polished.isEmpty() && raw.isEmpty()) {
                        if (isFinalChunk) showTransientStatus(getString(R.string.ime_status_no_speech))
                        return@launch
                    }

                    if (showPreview) {
                        pendingRaw = raw
                        pendingPolished = polished.ifEmpty { raw }
                        pendingShowRaw = !polishEnabled
                        refreshPreviewStrip()
                    } else {
                        commitDictatedPair(raw = raw, polished = polished.ifEmpty { raw }, insertRaw = !polishEnabled)
                        binding?.btnVoice?.let { onKeyFeedback(it, isSpecial = true) }
                        if (isFinalChunk) {
                            showTransientStatus(getString(R.string.ime_status_inserted, result.elapsedMs))
                        }
                    }
                }
                TranscriptionResult.Empty -> {
                    if (isFinalChunk) showTransientStatus(getString(R.string.ime_status_no_speech))
                }
                TranscriptionResult.ModelMissing -> showSetupStatus(getString(R.string.ime_status_model_missing))
                TranscriptionResult.EngineNotLinked -> showSetupStatus(getString(R.string.ime_status_lib_pending))
                is TranscriptionResult.Error -> showTransientStatus(result.message)
            }
        }
    }

    private fun commitDictatedPair(raw: String, polished: String, insertRaw: Boolean) {
        val textToCommit = (if (insertRaw) raw else polished) + " "
        currentInputConnection?.commitText(textToCommit, 1)
        lastCommittedLength = textToCommit.length
        lastRawTranscript = raw
        lastPolishedTranscript = polished
        showingRawAfterCommit = insertRaw
        updateUndoAndRawVisibility()
        updateAutoCapitalize()
    }

    private fun refreshPreviewStrip() {
        val viewBinding = binding ?: return
        if (pendingRaw.isEmpty() && pendingPolished.isEmpty()) {
            viewBinding.previewStrip.visibility = View.GONE
            return
        }
        viewBinding.previewStrip.visibility = View.VISIBLE
        viewBinding.tvPreviewText.text = if (pendingShowRaw) pendingRaw else pendingPolished
        val hasDiff = pendingRaw != pendingPolished
        viewBinding.btnPreviewRawToggle.visibility = if (hasDiff) View.VISIBLE else View.GONE
        viewBinding.btnPreviewRawToggle.text = getString(
            if (pendingShowRaw) R.string.ime_polished else R.string.ime_raw,
        )
    }

    private fun dismissPreview() {
        pendingRaw = ""
        pendingPolished = ""
        pendingShowRaw = false
        binding?.previewStrip?.visibility = View.GONE
    }

    private fun showWaveActive(mode: VoiceWaveView.Mode) {
        val viewBinding = binding ?: return
        viewBinding.voiceWaveView.setMode(mode)
        if (mode == VoiceWaveView.Mode.IDLE) {
            viewBinding.voiceWaveView.animate().cancel()
            viewBinding.idleBarContent.animate().cancel()
            viewBinding.voiceWaveView.animate()
                .alpha(0f)
                .setDuration(150L)
                .withEndAction {
                    viewBinding.voiceWaveView.visibility = View.GONE
                }
                .start()
            viewBinding.idleBarContent.visibility = View.VISIBLE
            viewBinding.idleBarContent.animate()
                .alpha(1f)
                .setDuration(180L)
                .start()
        } else {
            viewBinding.voiceWaveView.animate().cancel()
            viewBinding.idleBarContent.animate().cancel()
            viewBinding.idleBarContent.animate()
                .alpha(0f)
                .setDuration(120L)
                .withEndAction {
                    viewBinding.idleBarContent.visibility = View.INVISIBLE
                }
                .start()
            viewBinding.voiceWaveView.visibility = View.VISIBLE
            viewBinding.voiceWaveView.animate()
                .alpha(1f)
                .setDuration(180L)
                .start()
        }
    }

    private fun clearLastDictationState() {
        lastCommittedLength = 0
        lastRawTranscript = ""
        lastPolishedTranscript = ""
        showingRawAfterCommit = false
        updateUndoAndRawVisibility()
    }

    private fun updateUndoAndRawVisibility() {
        val viewBinding = binding ?: return
        val hasUndo = lastCommittedLength > 0
        viewBinding.btnUndo.visibility = if (hasUndo) View.VISIBLE else View.GONE
        val hasDiff = hasUndo && lastRawTranscript.isNotEmpty() && lastRawTranscript != lastPolishedTranscript
        viewBinding.tvRawToggle.visibility = if (hasDiff) View.VISIBLE else View.GONE
        viewBinding.tvRawToggle.text = getString(
            if (showingRawAfterCommit) R.string.ime_polished else R.string.ime_raw,
        )
    }

    private fun setIdlePrompt() {
        statusOpensApp = false
        binding?.tvDictationStatus?.text = ""
    }

    private fun showSetupStatus(msg: String) {
        statusResetJob?.cancel()
        statusOpensApp = true
        binding?.tvDictationStatus?.text = msg
    }

    private fun showTransientStatus(msg: String) {
        statusResetJob?.cancel()
        statusOpensApp = false
        binding?.tvDictationStatus?.text = msg
        statusResetJob = serviceScope.launch {
            delay(2_200L)
            if (!recorder.isRecording && !isTranscribing && !statusOpensApp) {
                setIdlePrompt()
            }
        }
    }

    private fun stopDictationImmediate() {
        statusResetJob?.cancel()
        recorder.cancelImmediately()
        isTranscribing = false
        showWaveActive(VoiceWaveView.Mode.IDLE)
        refreshVoiceButtonStyle()
    }

    private fun updateAutoCapitalize() {
        if (!prefs.autoCapitalizeEnabled) return
        val variation = currentInputType and InputType.TYPE_MASK_VARIATION
        val skipAutoCap = variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI
        if (skipAutoCap) {
            binding?.keyboardView?.setAutoCapitalize(false)
            return
        }

        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(4, 0)?.toString().orEmpty()
        val shouldCap = before.isEmpty() ||
            before.endsWith("\n") ||
            Regex("""[.!?]\s+$""").containsMatchIn(before)
        binding?.keyboardView?.setAutoCapitalize(shouldCap)
    }

    private fun captureCurrentClipboard() {
        val clip = clipboardManager?.primaryClip ?: return
        if (clip.itemCount <= 0) return
        val text = clip.getItemAt(0)?.coerceToText(this)?.toString()
        if (!text.isNullOrBlank()) {
            clipboardStore.recordClip(text)
        }
    }

    // KeyboardView.Listener
    override fun onTextKey(text: String) {
        currentInputConnection?.commitText(text, 1)
        clearLastDictationState()
        updateAutoCapitalize()
    }

    override fun onSpaceKey() {
        val ic = currentInputConnection ?: return
        val now = System.currentTimeMillis()
        val isDoubleSpace = prefs.doubleSpacePeriodEnabled && (now - lastSpaceTapMs) < 420L
        lastSpaceTapMs = now

        if (isDoubleSpace) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            if (before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                clearLastDictationState()
                updateAutoCapitalize()
                lastSpaceTapMs = 0L
                return
            }
        }
        ic.commitText(" ", 1)
        clearLastDictationState()
        updateAutoCapitalize()
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
        clearLastDictationState()
        updateAutoCapitalize()
    }

    override fun onDeleteWord() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            clearLastDictationState()
            updateAutoCapitalize()
            return
        }
        val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
        if (before.isEmpty()) return

        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        val deleteCount = (before.length - i).coerceAtLeast(1)
        ic.deleteSurroundingText(deleteCount, 0)
        clearLastDictationState()
        updateAutoCapitalize()
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val imeAction = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val isMultiLine = ((info?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0

        val handled = if (!isMultiLine && imeAction != EditorInfo.IME_ACTION_NONE && imeAction != EditorInfo.IME_ACTION_UNSPECIFIED) {
            sendDefaultEditorAction(true)
        } else {
            false
        }
        if (!handled) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        clearLastDictationState()
        updateAutoCapitalize()
    }

    override fun onCursorMove(deltaSteps: Int) {
        val ic = currentInputConnection ?: return
        val keyCode = if (deltaSteps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(deltaSteps).coerceAtMost(8)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    override fun onOpenEmoji() {
        switchPanel(ActivePanel.EMOJI)
    }

    override fun onSwitchKeyboard() {
        stopDictationImmediate()
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToNextInputMethod(false) || switchToPreviousInputMethod()
        } else {
            false
        }
        if (!switched) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }
    }

    override fun onKeyFeedback(view: View, isSpecial: Boolean) {
        feedback.performTap(
            view = view,
            hapticsEnabled = prefs.hapticsEnabled,
            soundsEnabled = prefs.soundsEnabled,
            soundSoftnessPercent = prefs.soundSoftnessPercent,
            isSpecialKey = isSpecial,
        )
    }

    override fun onCursorHaptic(view: View) {
        feedback.performCursorTick(view, prefs.hapticsEnabled)
    }

    // EmojiPickerView.Listener
    override fun onEmojiSelected(emoji: String) {
        currentInputConnection?.commitText(emoji, 1)
        clearLastDictationState()
    }

    override fun onCloseEmoji() {
        switchPanel(ActivePanel.KEYBOARD)
    }

    override fun onHaptic(view: View) {
        feedback.performTap(view, prefs.hapticsEnabled, soundsEnabled = false, soundSoftnessPercent = 50)
    }

    // ClipboardDrawerView.Listener
    override fun onPasteClip(text: String) {
        currentInputConnection?.commitText(text, 1)
        clearLastDictationState()
        switchPanel(ActivePanel.KEYBOARD)
    }

    override fun onTogglePin(id: Long) {
        val updated = clipboardStore.togglePin(id)
        binding?.clipboardDrawerView?.render(activePalette, updated)
    }

    override fun onDeleteClip(id: Long) {
        val updated = clipboardStore.deleteEntry(id)
        binding?.clipboardDrawerView?.render(activePalette, updated)
    }

    override fun onClearUnpinned() {
        val updated = clipboardStore.clearUnpinned()
        binding?.clipboardDrawerView?.render(activePalette, updated)
    }

    override fun onCloseClipboard() {
        switchPanel(ActivePanel.KEYBOARD)
    }

    private fun openSettingsApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private fun pillDrawable(color: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp)
            setColor(color)
        }
    }

    private fun formatDuration(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%d:%02d", total / 60L, total % 60L)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
