package com.freeflow.voiceime

import android.content.Context

/** Tiny SharedPreferences wrapper. Every setting lives here. */
object Prefs {
    private const val FILE = "freeflow_settings"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_AUTO_SPACE = "auto_space"
    private const val KEY_LIVE_PREVIEW = "live_preview"
    private const val KEY_CONTINUOUS = "continuous"
    private const val KEY_LIVE_IN_FIELD = "live_in_field"
    private const val KEY_ENGINE = "engine"
    private const val KEY_MODEL = "model"
    private const val KEY_TRANSLITERATE = "transliterate"
    private const val KEY_PENDING_MODEL = "pending_model"
    private const val KEY_APPEND = "append_to_field"
    private const val KEY_BUBBLE_X = "bubble_x"
    private const val KEY_BUBBLE_Y = "bubble_y"

    /** "auto" lets the recogniser pick the language, which is the only way
     *  code-mixed speech (English words inside Telugu) survives. */
    const val LANGUAGE_AUTO = "auto"

    /** Bundled Moonshine model, works offline. */
    const val ENGINE_DEVICE = "device"

    /** The phone's own speech service. */
    const val ENGINE_PHONE = "phone"

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun language(c: Context): String =
        sp(c).getString(KEY_LANGUAGE, LANGUAGE_AUTO) ?: LANGUAGE_AUTO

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

    fun engine(c: Context): String =
        sp(c).getString(KEY_ENGINE, ENGINE_DEVICE) ?: ENGINE_DEVICE

    fun setEngine(c: Context, value: String) =
        sp(c).edit().putString(KEY_ENGINE, value).apply()

    fun model(c: Context): String =
        sp(c).getString(KEY_MODEL, "moonshine") ?: "moonshine"

    fun setModel(c: Context, id: String) =
        sp(c).edit().putString(KEY_MODEL, id).apply()

    /** Off by default: writing only our own text can never inherit a placeholder. */
    fun appendToField(c: Context): Boolean = sp(c).getBoolean(KEY_APPEND, false)

    fun setAppendToField(c: Context, value: Boolean) =
        sp(c).edit().putBoolean(KEY_APPEND, value).apply()

    fun pendingModel(c: Context): String =
        sp(c).getString(KEY_PENDING_MODEL, "") ?: ""

    fun setPendingModel(c: Context, id: String) =
        sp(c).edit().putString(KEY_PENDING_MODEL, id).apply()

    fun transliterate(c: Context): Boolean = sp(c).getBoolean(KEY_TRANSLITERATE, true)

    fun setTransliterate(c: Context, value: Boolean) =
        sp(c).edit().putBoolean(KEY_TRANSLITERATE, value).apply()

    fun liveInField(c: Context): Boolean = sp(c).getBoolean(KEY_LIVE_IN_FIELD, true)

    fun setLiveInField(c: Context, value: Boolean) =
        sp(c).edit().putBoolean(KEY_LIVE_IN_FIELD, value).apply()

    fun bubbleX(c: Context): Int = sp(c).getInt(KEY_BUBBLE_X, 24)

    fun bubbleY(c: Context): Int = sp(c).getInt(KEY_BUBBLE_Y, 340)

    fun setBubblePosition(c: Context, x: Int, y: Int) =
        sp(c).edit().putInt(KEY_BUBBLE_X, x).putInt(KEY_BUBBLE_Y, y).apply()
}
