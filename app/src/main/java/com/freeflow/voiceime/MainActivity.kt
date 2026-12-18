package com.freeflow.voiceime

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.TextView

/** Setup screen: microphone permission, enable the IME, select it. */
class MainActivity : Activity() {

    companion object {
        private const val REQ_MIC = 101
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<View>(R.id.btn_mic).setOnClickListener {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        }
        findViewById<View>(R.id.btn_enable).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        findViewById<View>(R.id.btn_select).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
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

    private fun refreshStatus() {
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val imeEnabled = isImeEnabled()
        val imeSelected = isImeSelected()

        setStatus(R.id.status_mic, micOk, "Microphone allowed")
        setStatus(R.id.status_enable, imeEnabled, "Keyboard is on")
        setStatus(R.id.status_select, imeSelected, "FreeFlow is your keyboard")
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

    private fun isImeSelected(): Boolean {
        val current = Settings.Secure.getString(
            contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
        ).orEmpty()
        return current.startsWith(packageName)
    }
}
