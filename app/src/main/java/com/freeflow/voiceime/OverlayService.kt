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
import android.os.IBinder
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
 * The floating mic: a draggable bubble that sits above every app. Tap to
 * dictate, tap again to stop, and the words are typed into the focused field.
 */
class OverlayService : Service(), RecognitionListener {

    companion object {
        @Volatile
        var isRunning = false
            private set

        private const val CHANNEL_ID = "freeflow_bubble"
        private const val NOTIF_ID = 7
        private const val DRAG_SLOP = 12
    }

    private var windowManager: WindowManager? = null
    private var root: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var mic: ImageButton? = null
    private var status: TextView? = null

    private var recognizer: SpeechRecognizer? = null
    private var listening = false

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
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        root?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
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
        lp.x = 24
        lp.y = 340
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
                if (!dragged) toggleDictation()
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

    private val hideStatus = Runnable {
        status?.visibility = View.GONE
    }

    // ---------------------------------------------------------------- dictation

    private fun toggleDictation() {
        if (listening) stopDictation() else startDictation()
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
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.language(this@OverlayService))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        listening = true
        updateMic()
        showStatus(getString(R.string.status_listening))
        recognizer?.startListening(intent)
    }

    private fun stopDictation() {
        listening = false
        updateMic()
        showStatus(getString(R.string.status_processing))
        recognizer?.stopListening()
    }

    private fun deliver(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            showStatus(getString(R.string.status_nothing), 3000)
            return
        }
        if (FreeFlowAccessibilityService.insertText(trimmed)) {
            showStatus(getString(R.string.status_inserted_short), 1500)
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("FreeFlow", trimmed))
        showStatus(getString(R.string.status_copied), 5000)
    }

    // ------------------------------------------------------- RecognitionListener

    override fun onReadyForSpeech(params: Bundle?) = Unit

    override fun onBeginningOfSpeech() = Unit

    override fun onRmsChanged(rmsdB: Float) = Unit

    override fun onBufferReceived(buffer: ByteArray?) = Unit

    override fun onEndOfSpeech() {
        showStatus(getString(R.string.status_processing))
    }

    override fun onError(error: Int) {
        listening = false
        updateMic()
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
        showStatus(getString(message), 4000)
    }

    override fun onResults(results: Bundle?) {
        listening = false
        updateMic()
        val text = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        deliver(text)
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val text = partialResults
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        if (text.isNotEmpty()) showStatus(text)
    }

    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}
