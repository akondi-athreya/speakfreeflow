package com.freeflow.voiceime

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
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
 * Tap once to start. It keeps listening across the recogniser's natural
 * pauses, stitching the fragments into one sentence, until you tap again.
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
        private const val STOP_GRACE_MS = 2000L
    }

    private val handler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var root: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var mic: ImageButton? = null
    private var status: TextView? = null

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var sessionActive = false
    private var userStopped = false
    private var restarts = 0

    /** Words recognised since the last insert. */
    private val spoken = StringBuilder()
    private var lastInserted = ""
    private var lastInsertedAt = 0L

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

    // -------------------------------------------------------------------- bubble

    private fun addBubble() {
        val wm = windowManager ?: return
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_bubble, null)
        root = view
        mic = view.findViewById(R.id.bubble_mic)
        status = view.findViewById(R.id.bubble_status)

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
    }

    private fun showStatus(text: String, hideAfterMs: Long = 0L) {
        val view = status ?: return
        view.text = text
        view.visibility = View.VISIBLE
        view.removeCallbacks(hideStatus)
        if (hideAfterMs > 0L) view.postDelayed(hideStatus, hideAfterMs)
    }

    private val hideStatus = Runnable { status?.visibility = View.GONE }

    // ---------------------------------------------------------------- dictation

    private fun toggleDictation() {
        if (sessionActive) stopDictation() else startDictation()
    }

    private fun startDictation() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showStatus(getString(R.string.err_no_recognizer), 5000)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showStatus(getString(R.string.err_need_mic), 5000)
            return
        }
        spoken.setLength(0)
        sessionActive = true
        userStopped = false
        restarts = 0
        listening = true
        updateMic()
        showStatus(getString(R.string.status_listening))
        launchRecognizer()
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
            // Ask the recogniser to wait longer before deciding you stopped.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1000L)
        }
        val started = runCatching { recognizer?.startListening(intent) }.isSuccess
        if (!started) {
            listening = false
            sessionActive = false
            updateMic()
            showStatus(getString(R.string.err_generic), 3000)
        }
    }

    /** The recogniser stopped on its own; keep going if the user did not. */
    private fun continueListening() {
        if (restarts >= MAX_RESTARTS) {
            endSession()
            return
        }
        restarts++
        listening = true
        updateMic()
        showStatus(if (spoken.isEmpty()) getString(R.string.status_listening) else spoken.toString())
        handler.postDelayed({
            if (sessionActive && !userStopped) launchRecognizer()
        }, RESTART_DELAY_MS)
    }

    private fun stopDictation() {
        userStopped = true
        handler.removeCallbacksAndMessages(null)
        listening = false
        updateMic()
        showStatus(if (spoken.isEmpty()) getString(R.string.status_processing) else spoken.toString())
        runCatching { recognizer?.stopListening() }
        // Give the recogniser a moment to hand over the last phrase, then
        // insert the whole session as one block. If it never calls back, this
        // timer does the insert instead.
        handler.postDelayed({ endSession() }, STOP_GRACE_MS)
    }

    private fun appendSpoken(text: String) {
        val piece = text.trim()
        if (piece.isEmpty()) return
        if (spoken.isEmpty()) {
            spoken.append(piece)
        } else {
            spoken.append(' ').append(piece)
        }
    }

    /** Inserts whatever has been recognised since the last insert. */
    private fun deliverSegment() {
        val text = spoken.toString().trim()
        spoken.setLength(0)
        if (text.isEmpty()) return
        // Guard against the recogniser firing the same phrase twice, but let
        // a deliberate repeat ("hello ... hello") through.
        if (text == lastInserted && System.currentTimeMillis() - lastInsertedAt < 1500L) return
        lastInserted = text
        lastInsertedAt = System.currentTimeMillis()
        if (FreeFlowAccessibilityService.insertText(text)) {
            showStatus(getString(R.string.status_inserted_short), 1200)
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("FreeFlow", text))
        showStatus(getString(R.string.status_copied), 4000)
    }

    private fun endSession() {
        handler.removeCallbacksAndMessages(null)
        val hadText = spoken.isNotEmpty()
        deliverSegment()
        sessionActive = false
        listening = false
        userStopped = false
        lastInserted = ""
        updateMic()
        if (!hadText) showStatus(getString(R.string.status_nothing), 2000)
    }

    // ------------------------------------------------------- RecognitionListener

    override fun onReadyForSpeech(params: Bundle?) = Unit

    override fun onBeginningOfSpeech() = Unit

    override fun onRmsChanged(rmsdB: Float) = Unit

    override fun onBufferReceived(buffer: ByteArray?) = Unit

    override fun onEndOfSpeech() = Unit

    override fun onError(error: Int) {
        // Silence and no-match are not failures: the user simply has not
        // finished talking. Keep the session alive.
        if (!userStopped && (error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        ) {
            continueListening()
            return
        }
        if (userStopped) {
            endSession()
            return
        }
        listening = false
        updateMic()
        val message = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> R.string.err_audio
            SpeechRecognizer.ERROR_CLIENT -> R.string.err_client
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.err_need_mic
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.err_network
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> R.string.err_busy
            SpeechRecognizer.ERROR_SERVER -> R.string.err_server
            else -> R.string.err_generic
        }
        showStatus(getString(message), 4000)
        if (spoken.isNotEmpty()) {
            deliverSegment()
        } else {
            sessionActive = false
        }
    }

    override fun onResults(results: Bundle?) {
        val text = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        appendSpoken(text)
        // Hold everything until the user taps stop: one block of text, one
        // insert, no fragments landing while they are still thinking.
        if (userStopped) {
            endSession()
        } else {
            continueListening()
        }
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val text = partialResults
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        if (text.isEmpty()) return
        val preview = if (spoken.isEmpty()) text else spoken.toString() + " " + text
        showStatus(preview)
    }

    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}
