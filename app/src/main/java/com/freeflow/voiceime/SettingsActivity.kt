package com.freeflow.voiceime

import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.Spinner

class SettingsActivity : AppCompatActivity() {

    private val languages = listOf(
        "Auto-detect (English + Telugu, code-mixed)" to Prefs.LANGUAGE_AUTO,
        "English (India)" to "en-IN",
        "English (US)" to "en-US",
        "Hindi / हिन्दी" to "hi-IN",
        "Tamil / தமிழ்" to "ta-IN",
        "Telugu / తెలుగు" to "te-IN",
        "Kannada / ಕನ್ನಡ" to "kn-IN",
        "Malayalam / മലയാളം" to "ml-IN",
        "Marathi / मराठी" to "mr-IN",
        "Bengali / বাংলা" to "bn-IN",
        "Gujarati / ગુજરાતી" to "gu-IN",
        "Punjabi / ਪੰਜਾਬੀ" to "pa-IN",
        "Urdu / اردو" to "ur-IN"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val engines = listOf(
            getString(R.string.engine_device) to Prefs.ENGINE_DEVICE,
            getString(R.string.engine_phone) to Prefs.ENGINE_PHONE
        )
        val engineSpinner = findViewById<Spinner>(R.id.engine_spinner)
        engineSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, engines.map { it.first }
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        engineSpinner.setSelection(
            engines.indexOfFirst { it.second == Prefs.engine(this) }.coerceAtLeast(0)
        )
        engineSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?, view: View?, position: Int, id: Long
            ) {
                Prefs.setEngine(this@SettingsActivity, engines[position].second)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val spinner = findViewById<Spinner>(R.id.lang_spinner)
        val labels = languages.map { it.first }
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, labels
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        val current = Prefs.language(this)
        val index = languages.indexOfFirst { it.second == current }.coerceAtLeast(0)
        spinner.setSelection(index)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?, view: View?, position: Int, id: Long
            ) {
                Prefs.setLanguage(this@SettingsActivity, languages[position].second)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val autoSpace = findViewById<CheckBox>(R.id.check_auto_space)
        autoSpace.isChecked = Prefs.autoSpace(this)
        autoSpace.setOnCheckedChangeListener { _, checked ->
            Prefs.setAutoSpace(this, checked)
        }

        val livePreview = findViewById<CheckBox>(R.id.check_live_preview)
        livePreview.isChecked = Prefs.livePreview(this)
        livePreview.setOnCheckedChangeListener { _, checked ->
            Prefs.setLivePreview(this, checked)
        }

        val append = findViewById<CheckBox>(R.id.check_append)
        append.isChecked = Prefs.appendToField(this)
        append.setOnCheckedChangeListener { _, checked ->
            Prefs.setAppendToField(this, checked)
        }

        val transliterate = findViewById<CheckBox>(R.id.check_transliterate)
        transliterate.isChecked = Prefs.transliterate(this)
        transliterate.setOnCheckedChangeListener { _, checked ->
            Prefs.setTransliterate(this, checked)
        }

        val liveInField = findViewById<CheckBox>(R.id.check_live_in_field)
        liveInField.isChecked = Prefs.liveInField(this)
        liveInField.setOnCheckedChangeListener { _, checked ->
            Prefs.setLiveInField(this, checked)
        }

        val continuous = findViewById<CheckBox>(R.id.check_continuous)
        continuous.isChecked = Prefs.continuous(this)
        continuous.setOnCheckedChangeListener { _, checked ->
            Prefs.setContinuous(this, checked)
        }

        findViewById<View>(R.id.btn_done).setOnClickListener { finish() }
    }
}
