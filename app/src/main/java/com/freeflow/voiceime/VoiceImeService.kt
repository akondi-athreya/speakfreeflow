package com.freeflow.voiceime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Voice-first input method: tap the mic, speak, and the recognised words are
 * committed into whatever field currently has focus.
 */
class VoiceImeService : InputMethodService(), RecognitionListener {

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var shift = false

    private var rootView: View? = null
    private var statusView: TextView? = null
    private var micButton: ImageButton? = null
    private var qwertyContainer: LinearLayout? = null
    private var abcKey: TextView? = null

    // ---------------------------------------------------------------- input view

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_view, null)
        rootView = view
        statusView = view.findViewById(R.id.status)
        micButton = view.findViewById(R.id.mic)
        qwertyContainer = view.findViewById(R.id.qwerty_container)
        abcKey = view.findViewById(R.id.btn_abc)

        micButton?.setOnClickListener { toggleDictation() }
        view.findViewById<View>(R.id.btn_settings).setOnClickListener { openSettings() }
        view.findViewById<View>(R.id.btn_abc).setOnClickListener { toggleQwerty() }
        view.findViewById<View>(R.id.key_space).setOnClickListener { commitText(" ") }
        view.findViewById<View>(R.id.key_del).setOnClickListener { deleteBackward() }
        view.findViewById<View>(R.id.key_enter).setOnClickListener { sendEnter() }
        view.findViewById<View>(R.id.key_hide).setOnClickListener { requestHideSelf(0) }

        qwertyContainer?.let { buildQwerty(it) }
        setStatus(getString(R.string.status_idle))
        renderState()
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!listening) setStatus(getString(R.string.status_idle))
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        cancelDictation()
    }

    override fun onDestroy() {
        cancelDictation()
        super.onDestroy()
    }

    private fun openSettings() {
        val intent = Intent(this, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    // ------------------------------------------------------------------ qwerty

    private fun toggleQwerty() {
        val container = qwertyContainer ?: return
        val show = container.visibility != View.VISIBLE
        container.visibility = if (show) View.VISIBLE else View.GONE
        abcKey?.text = if (show) getString(R.string.key_voice) else getString(R.string.key_abc)
    }

    private fun buildQwerty(container: LinearLayout) {
        container.removeAllViews()
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        rows.forEachIndexed { index, letters ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            if (index == 2) {
                row.addView(makeKey("\u21E7") { toggleShift() }, keyParams(1.4f))
            }
            for (ch in letters) {
                val label = if (shift) ch.uppercaseChar().toString() else ch.toString()
                row.addView(makeKey(label) { typeChar(ch) }, keyParams(1f))
            }
            if (index == 2) {
                row.addView(makeKey("\u232B") { deleteBackward() }, keyParams(1.4f))
            }
            container.addView(row)
        }
    }

    private fun toggleShift() {
        shift = !shift
        qwertyContainer?.let { buildQwerty(it) }
    }

    private fun typeChar(ch: Char) {
        val out = if (shift) ch.uppercaseChar() else ch
        commitText(out.toString())
        if (shift) {
            shift = false
            qwertyContainer?.let { buildQwerty(it) }
        }
    }

    private fun makeKey(label: String, onClick: () -> Unit): TextView {
        val key = TextView(this)
        key.text = label
        key.gravity = Gravity.CENTER
        key.textSize = 16f
        key.setTextColor(getColor(R.color.key_text))
        key.setBackgroundResource(R.drawable.bg_key)
        key.isClickable = true
        key.isFocusable = false
        key.setOnClickListener { onClick() }
        return key
    }

    private fun keyParams(weight: Float): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
        val m = (3 * resources.displayMetrics.density).toInt()
        lp.setMargins(m, m, m, m)
        return lp
    }

    // ------------------------------------------------------------- text editing

    private fun commitText(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun deleteBackward() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun sendEnter() {
        val ic = currentInputConnection ?: return
        val options = currentInputEditorInfo?.imeOptions ?: 0
        val action = options and EditorInfo.IME_MASK_ACTION
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            ic.commitText("\n", 1)
        }
    }

    // --------------------------------------------------------------- dictation

    private fun toggleDictation() {
        if (listening) {
            stopDictation()
        } else {
            startDictation()
        }
    }

    private fun startDictation() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus(getString(R.string.err_no_recognizer))
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setStatus(getString(R.string.err_need_mic))
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(this)
            }
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.language(this@VoiceImeService))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        listening = true
        setStatus(getString(R.string.status_listening))
        renderState()
        recognizer?.startListening(intent)
    }

    private fun stopDictation() {
        listening = false
        renderState()
        setStatus(getString(R.string.status_processing))
        recognizer?.stopListening()
    }

    private fun cancelDictation() {
        listening = false
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        renderState()
    }

    private fun renderState() {
        micButton?.setBackgroundResource(
            if (listening) R.drawable.bg_mic_active else R.drawable.bg_mic
        )
    }

    private fun setStatus(text: String?) {
        statusView?.text = text ?: ""
    }

    private fun insertRecognised(text: String) {
        val ic = currentInputConnection ?: return
        ic.finishComposingText()
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val needsSpace = Prefs.autoSpace(this) &&
            !trimmed.endsWith(" ") &&
            !trimmed.endsWith("\n")
        ic.commitText(if (needsSpace) "$trimmed " else trimmed, 1)
    }

    // ------------------------------------------------------- RecognitionListener

    override fun onReadyForSpeech(params: Bundle?) {
        setStatus(getString(R.string.status_listening))
    }

    override fun onBeginningOfSpeech() {
        setStatus(getString(R.string.status_listening))
    }

    override fun onRmsChanged(rmsdB: Float) = Unit

    override fun onBufferReceived(buffer: ByteArray?) = Unit

    override fun onEndOfSpeech() {
        setStatus(getString(R.string.status_processing))
    }

    override fun onError(error: Int) {
        listening = false
        renderState()
        val message = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> R.string.err_audio
            SpeechRecognizer.ERROR_CLIENT -> R.string.err_client
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.err_need_mic
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.err_network
            SpeechRecognizer.ERROR_NO_MATCH -> R.string.err_no_match
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> R.string.err_busy
            SpeechRecognizer.ERROR_SERVER -> R.string.err_server
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.err_speech_timeout
            else -> R.string.err_generic
        }
        setStatus(getString(message))
    }

    override fun onResults(results: Bundle?) {
        listening = false
        renderState()
        val text = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        if (text.isEmpty()) {
            setStatus(getString(R.string.status_nothing))
            return
        }
        insertRecognised(text)
        setStatus(getString(R.string.status_inserted, text.take(60)))
        if (Prefs.continuous(this)) {
            rootView?.postDelayed({ if (isInputViewShown) startDictation() }, 350L)
        }
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val text = partialResults
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        if (text.isEmpty()) return
        setStatus(text)
        if (Prefs.livePreview(this)) {
            currentInputConnection?.setComposingText(text, 1)
        }
    }

    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}
