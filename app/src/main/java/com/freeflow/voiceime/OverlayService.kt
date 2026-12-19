package com.freeflow.voiceime

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.animation.ValueAnimator
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import kotlin.math.abs

/**
 * The floating mic: a draggable bubble above every app.
 *
 * One tap starts a session. Words are previewed live in the field you are
 * typing in, kept across the recogniser's natural pauses, and committed once
 * when you tap again. Nothing is written mid-session.
 */
class OverlayService : Service(), RecognitionListener {

    companion object {
        @Volatile
        var isRunning = false
            private set

        private const val CHANNEL_ID = "freeflow_bubble"
        private const val NOTIF_ID = 7
        private const val DRAG_SLOP = 12
        private const val RESTART_DELAY_MS = 200L
        private const val MAX_RESTARTS = 80
        private const val STOP_GRACE_MS = 900L

        /** Nobody dictates for longer than this; stop rather than grow forever. */
        private const val MAX_RECORDING_MS = 180_000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val recorder = AudioRecorder()

    private var windowManager: WindowManager? = null
    private var root: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var mic: ImageButton? = null
    private var status: TextView? = null
    private var halo: View? = null
    private var pulse: ValueAnimator? = null

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var sessionActive = false
    private var userStopped = false
    private var restarts = 0

    /** Words recognised since the session began. */
    private val spoken = StringBuilder()

    /** Field contents when the session started; null if unreadable. */
    private var baseText: String? = null

    /** True while the preview is being written into the field itself. */
    private var liveInField = false

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragged = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForegroundCompat()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        addBubble()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        isRunning = false
        listening = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        recorder.cancel()
        stopPulse()
        muteSystemSounds(false)
        root?.let { runCatching { windowManager?.removeView(it) } }
        root = null
        super.onDestroy()
    }

    // ------------------------------------------------------------- notification

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel),
                    NotificationManager.IMPORTANCE_LOW
                )
                channel.setShowBadge(false)
                channel.setSound(null, null)
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun startForegroundCompat() {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_running))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    // ------------------------------------------------------------ sound muting

    /**
     * The speech service plays a chime when it starts and stops. Android has
     * no switch for it, so the streams it uses are muted while we listen and
     * restored afterwards.
     */
    private fun muteSystemSounds(mute: Boolean) {
        val manager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        @Suppress("DEPRECATION")
        runCatching {
            manager.setStreamMute(AudioManager.STREAM_MUSIC, mute)
            manager.setStreamMute(AudioManager.STREAM_SYSTEM, mute)
            manager.setStreamMute(AudioManager.STREAM_NOTIFICATION, mute)
        }
    }

    // -------------------------------------------------------------------- bubble

    private fun addBubble() {
        val wm = windowManager ?: return
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_bubble, null)
        root = view
        mic = view.findViewById(R.id.bubble_mic)
        status = view.findViewById(R.id.bubble_status)
        halo = view.findViewById(R.id.bubble_halo)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = Prefs.bubbleX(this)
        lp.y = Prefs.bubbleY(this)
        params = lp

        view.setOnTouchListener { _, event -> handleTouch(event) }
        runCatching { wm.addView(view, lp) }
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        val lp = params ?: return false
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startX = lp.x
                startY = lp.y
                dragged = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - downRawX).toInt()
                val dy = (event.rawY - downRawY).toInt()
                if (abs(dx) > DRAG_SLOP || abs(dy) > DRAG_SLOP) dragged = true
                lp.x = startX + dx
                lp.y = startY + dy
                runCatching { windowManager?.updateViewLayout(root, lp) }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragged) {
                    Prefs.setBubblePosition(this, lp.x, lp.y)
                } else {
                    toggleDictation()
                }
                return true
            }
        }
        return false
    }

    private fun updateMic() {
        mic?.setBackgroundResource(if (listening) R.drawable.bg_mic_active else R.drawable.bg_mic)
        halo?.setBackgroundResource(
            if (listening) R.drawable.bg_halo_active else R.drawable.bg_halo
        )
        if (listening) startPulse() else stopPulse()
    }

    /** Soft breathing ring while the microphone is open. */
    private fun startPulse() {
        if (pulse != null) return
        val ring = halo ?: return
        ring.visibility = View.VISIBLE
        pulse = ValueAnimator.ofFloat(0.72f, 1.0f).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { animation ->
                val scale = animation.animatedValue as Float
                ring.scaleX = scale
                ring.scaleY = scale
                ring.alpha = ((scale - 0.6f) / 0.4f).coerceIn(0.25f, 1f)
            }
            start()
        }
    }

    private fun stopPulse() {
        pulse?.cancel()
        pulse = null
        halo?.apply {
            visibility = View.GONE
            scaleX = 1f
            scaleY = 1f
            alpha = 1f
        }
    }

    private fun showStatus(text: String, hideAfterMs: Long = 0L) {
        val view = status ?: return
        view.text = text
        view.visibility = View.VISIBLE
        view.removeCallbacks(hideStatus)
        if (hideAfterMs > 0L) view.postDelayed(hideStatus, hideAfterMs)
    }

    private val hideStatus = Runnable { status?.visibility = View.GONE }

    /** Hides the pill: while listening, the ring alone shows the state. */
    private fun clearStatus() {
        val view = status ?: return
        view.removeCallbacks(hideStatus)
        view.visibility = View.GONE
    }

    // ---------------------------------------------------------------- dictation

    private fun toggleDictation() {
        if (sessionActive) stopDictation() else startDictation()
    }

    private fun startDictation() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showStatus(getString(R.string.err_need_mic), 5000)
            return
        }
        spoken.setLength(0)
        restarts = 0
        userStopped = false
        sessionActive = true
        baseText = FreeFlowAccessibilityService.focusedText()

        if (Prefs.engine(this) == Prefs.ENGINE_DEVICE) {
            // The bundled model transcribes the whole utterance at the end, so
            // there is no running preview to write into the field.
            liveInField = false
            startDeviceSession()
            return
        }

        liveInField = baseText != null && Prefs.liveInField(this)
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            sessionActive = false
            showStatus(getString(R.string.err_no_recognizer), 5000)
            return
        }
        muteSystemSounds(true)
        listening = true
        clearStatus()
        updateMic()
        launchRecognizer()
    }

    private fun startDeviceSession() {
        listening = true
        clearStatus()
        updateMic()
        handler.postDelayed(maxRecordingStop, MAX_RECORDING_MS)
        if (!recorder.start()) {
            listening = false
            sessionActive = false
            updateMic()
            showStatus(getString(R.string.err_audio), 4000)
        }
    }

    private val maxRecordingStop = Runnable {
        if (sessionActive && listening) stopDictation()
    }

    private fun stopDeviceSession() {
        handler.removeCallbacks(maxRecordingStop)
        listening = false
        updateMic()
        sessionActive = false
        userStopped = false
        showStatus(getString(R.string.status_transcribing))
        val samples = recorder.stop()
        Thread {
            val text = runCatching { OnDeviceAsr.transcribe(this, samples) }
                .getOrNull()
                .orEmpty()
            handler.post {
                if (text.isBlank()) {
                    val failure = OnDeviceAsr.lastFailure
                    if (failure != null) {
                        showStatus(getString(R.string.err_model, failure.take(80)), 6000)
                    } else {
                        showStatus(
                            getString(R.string.status_nothing_heard, recorder.lastSeconds),
                            3500
                        )
                    }
                } else {
                    insertAndReport(text)
                }
                baseText = null
                liveInField = false
            }
        }.start()
    }

    private fun launchRecognizer() {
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
            val language = Prefs.language(this@OverlayService)
            if (language.isNotEmpty() && language != Prefs.LANGUAGE_AUTO) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1000L)
        }
        val started = runCatching { recognizer?.startListening(intent) }.isSuccess
        if (!started) {
            listening = false
            updateMic()
            showStatus(getString(R.string.err_generic), 3000)
        }
    }

    private fun continueListening() {
        if (restarts >= MAX_RESTARTS) {
            endSession()
            return
        }
        restarts++
        listening = true
        updateMic()
        if (spoken.isEmpty()) clearStatus()
        handler.postDelayed({
            if (sessionActive && !userStopped) launchRecognizer()
        }, RESTART_DELAY_MS)
    }

    private fun stopDictation() {
        if (Prefs.engine(this) == Prefs.ENGINE_DEVICE) {
            stopDeviceSession()
            return
        }
        userStopped = true
        handler.removeCallbacksAndMessages(null)
        listening = false
        updateMic()
        if (spoken.isEmpty()) showStatus(getString(R.string.status_processing))
        runCatching { recognizer?.stopListening() }
        handler.postDelayed({ endSession() }, STOP_GRACE_MS)
    }

    private fun appendSpoken(text: String) {
        val piece = text.trim()
        if (piece.isEmpty()) return
        if (spoken.isEmpty()) spoken.append(piece) else spoken.append(' ').append(piece)
    }

    /**
     * What to write into the field. By default this is only our own text, so a
     * placeholder reported as field contents can never end up in front of it.
     */
    private fun composed(preview: String): String {
        if (!Prefs.appendToField(this)) return preview.trim()
        val base = baseText.orEmpty().trimEnd()
        val piece = preview.trim()
        return when {
            piece.isEmpty() -> base
            base.isEmpty() -> piece
            else -> "$base $piece"
        }
    }

    /** Writes the running preview into the field itself. */
    private fun renderPreview(preview: String): Boolean {
        if (!liveInField) return false
        // Same transliteration as the final insert, so the text does not change
        // script the moment it is committed.
        val shown = if (Prefs.transliterate(this) && Transliterate.containsTelugu(preview)) {
            Transliterate.teluguToLatin(preview)
        } else {
            preview
        }
        val ok = FreeFlowAccessibilityService.setFocusedText(composed(shown))
        if (!ok) liveInField = false
        return ok
    }

    private fun endSession() {
        handler.removeCallbacksAndMessages(null)
        sessionActive = false
        listening = false
        userStopped = false
        updateMic()
        muteSystemSounds(false)

        val text = spoken.toString().trim()
        spoken.setLength(0)
        if (text.isEmpty()) {
            showStatus(getString(R.string.status_nothing), 2000)
            baseText = null
            liveInField = false
            return
        }

        insertAndReport(text)

        baseText = null
        liveInField = false
    }

    /** Writes the finished text into the field, preferring the live preview. */
    private fun insertAndReport(rawText: String) {
        // Telugu speech often comes back in Telugu script; give the user the
        // Latin letters they actually type.
        val text = if (Prefs.transliterate(this) && Transliterate.containsTelugu(rawText)) {
            Transliterate.teluguToLatin(rawText)
        } else {
            rawText
        }
        if (liveInField && FreeFlowAccessibilityService.setFocusedText(composed(text))) {
            showStatus(getString(R.string.status_inserted_short), 1200)
            return
        }
        if (FreeFlowAccessibilityService.insertText(text)) {
            showStatus(getString(R.string.status_inserted_short), 1200)
            return
        }
        // The live preview may already have written the words; that counts.
        if (FreeFlowAccessibilityService.containsFocusedText(text)) {
            showStatus(getString(R.string.status_inserted_short), 1200)
            return
        }
        showStatus(
            getString(
                if (FreeFlowAccessibilityService.hasFocusedField()) R.string.err_cannot_insert
                else R.string.err_no_field
            ),
            4000
        )
    }

    // ------------------------------------------------------- RecognitionListener

    override fun onReadyForSpeech(params: Bundle?) = Unit

    override fun onBeginningOfSpeech() = Unit

    override fun onRmsChanged(rmsdB: Float) = Unit

    override fun onBufferReceived(buffer: ByteArray?) = Unit

    override fun onEndOfSpeech() = Unit

    override fun onError(error: Int) {
        if (userStopped) {
            endSession()
            return
        }
        // Everything except a hard failure is just the recogniser pausing
        // between phrases. ERROR_CLIENT in particular fires when a restart
        // races the previous session, and used to end the session early.
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                continueListening()
                return
            }
            else -> Unit
        }
        listening = false
        updateMic()
        val message = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> R.string.err_audio
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.err_need_mic
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.err_network
            SpeechRecognizer.ERROR_SERVER -> R.string.err_server
            else -> R.string.err_generic
        }
        showStatus(getString(message), 4000)
        endSession()
    }

    override fun onResults(results: Bundle?) {
        val text = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        appendSpoken(text)
        if (userStopped) {
            endSession()
            return
        }
        renderPreview(spoken.toString())
        continueListening()
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val partial = partialResults
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        if (partial.isEmpty()) return
        val preview = if (spoken.isEmpty()) partial else spoken.toString() + " " + partial
        if (!renderPreview(preview)) showStatus(preview)
    }

    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}
