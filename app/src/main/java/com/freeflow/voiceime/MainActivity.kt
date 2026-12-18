package com.freeflow.voiceime

import android.Manifest
import androidx.appcompat.app.AppCompatActivity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView

/** Setup screen: permissions, then the floating mic. */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQ_PERMS = 101
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<View>(R.id.btn_mic).setOnClickListener { requestNeededPermissions() }

        findViewById<View>(R.id.btn_overlay).setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }

        findViewById<View>(R.id.btn_access).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<View>(R.id.btn_bubble).setOnClickListener { toggleBubble() }

        findViewById<View>(R.id.btn_enable).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }

        findViewById<View>(R.id.btn_select).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        findViewById<View>(R.id.btn_models).setOnClickListener {
            startActivity(Intent(this, ModelsActivity::class.java))
        }

        findViewById<View>(R.id.btn_settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<TextView>(R.id.build_stamp).text =
            "Version ${BuildConfig.BUILD_STAMP} · ${BuildConfig.APPLICATION_ID}"
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshStatus()
    }

    private fun requestNeededPermissions() {
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        requestPermissions(wanted.toTypedArray(), REQ_PERMS)
    }

    private fun toggleBubble() {
        if (OverlayService.isRunning) {
            stopService(Intent(this, OverlayService::class.java))
        } else {
            if (!Settings.canDrawOverlays(this)) {
                refreshStatus()
                return
            }
            val intent = Intent(this, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }
        findViewById<View>(R.id.btn_bubble).postDelayed({ refreshStatus() }, 400L)
    }

    private fun refreshStatus() {
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val overlayOk = Settings.canDrawOverlays(this)
        val accessOk = FreeFlowAccessibilityService.isEnabled(this)

        setStatus(R.id.status_mic, micOk, "Microphone allowed")
        setStatus(R.id.status_overlay, overlayOk, "Floating button allowed")
        setStatus(R.id.status_access, accessOk, "Text insertion on")

        val button = findViewById<Button>(R.id.btn_bubble)
        val ready = micOk && overlayOk && accessOk
        when {
            OverlayService.isRunning -> {
                button.text = getString(R.string.bubble_stop)
                button.isEnabled = true
            }
            ready -> {
                button.text = getString(R.string.bubble_start)
                button.isEnabled = true
            }
            else -> {
                button.text = getString(R.string.bubble_start_locked)
                button.isEnabled = false
            }
        }

        setStatus(R.id.status_keyboard, isImeEnabled(), "Keyboard is on")
    }

    private fun setStatus(viewId: Int, ok: Boolean, okText: String) {
        val view = findViewById<TextView>(viewId)
        view.text = if (ok) getString(R.string.status_ok) + " · " + okText
        else getString(R.string.status_todo)
        view.setTextColor(getColor(if (ok) R.color.brand else R.color.muted))
    }

    private fun isImeEnabled(): Boolean {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }
}
