package com.freeflow.voiceime

import android.content.Context

/** A speech model the app can run. */
data class ModelSpec(
    val id: String,
    val label: String,
    val detail: String,
    val url: String,
    val approxMb: Int,
    val languages: String,
    val bundled: Boolean,
)

object ModelCatalog {

    /** Bundled in the APK: English, instant, no download. */
    val MOONSHINE = ModelSpec(
        id = "moonshine",
        label = "English — Moonshine Tiny",
        detail = "Bundled with the app. Fast, works offline, English only.",
        url = "",
        approxMb = 0,
        languages = "English",
        bundled = true,
    )

    val WHISPER_TINY = ModelSpec(
        id = "whisper-tiny",
        label = "Telugu + 99 languages — Whisper Tiny",
        detail = "110 MB download, about 90 MB on disk. The smallest multilingual " +
            "option; the least accurate of the three.",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2",
        approxMb = 110,
        languages = "Telugu, Hindi, English and 96 more",
        bundled = false,
    )

    /** Downloadable multilingual models. These cover Telugu. */
    val WHISPER_BASE = ModelSpec(
        id = "whisper-base",
        label = "Telugu + 99 languages — Whisper Base",
        detail = "197 MB download, about 155 MB on disk. Rough for Telugu: it gets " +
            "the words but mangles the spelling. Best used for Hindi or other languages.",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2",
        approxMb = 197,
        languages = "Telugu, Hindi, English and 96 more",
        bundled = false,
    )

    val all = listOf(MOONSHINE, WHISPER_TINY, WHISPER_BASE)

    fun byId(id: String): ModelSpec = all.firstOrNull { it.id == id } ?: MOONSHINE

    /** The model that is selected and actually present on disk. */
    fun active(context: Context): ModelSpec {
        val selected = byId(Prefs.model(context))
        if (selected.bundled || ModelStore.isReady(context, selected.id)) return selected
        return MOONSHINE
    }
}
