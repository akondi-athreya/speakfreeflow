package com.freeflow.voiceime

import android.content.Context

/** Tiny SharedPreferences wrapper. Every setting lives here. */
object Prefs {
    private const val FILE = "freeflow_settings"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_AUTO_SPACE = "auto_space"
    private const val KEY_LIVE_PREVIEW = "live_preview"
    private const val KEY_CONTINUOUS = "continuous"

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun language(c: Context): String = sp(c).getString(KEY_LANGUAGE, "en-IN") ?: "en-IN"

    fun setLanguage(c: Context, tag: String) =
        sp(c).edit().putString(KEY_LANGUAGE, tag).apply()

    fun autoSpace(c: Context): Boolean = sp(c).getBoolean(KEY_AUTO_SPACE, true)

    fun setAutoSpace(c: Context, value: Boolean) =
        sp(c).edit().putBoolean(KEY_AUTO_SPACE, value).apply()

    fun livePreview(c: Context): Boolean = sp(c).getBoolean(KEY_LIVE_PREVIEW, true)

    fun setLivePreview(c: Context, value: Boolean) =
        sp(c).edit().putBoolean(KEY_LIVE_PREVIEW, value).apply()

    fun continuous(c: Context): Boolean = sp(c).getBoolean(KEY_CONTINUOUS, false)

    fun setContinuous(c: Context, value: Boolean) =
        sp(c).edit().putBoolean(KEY_CONTINUOUS, value).apply()
}
