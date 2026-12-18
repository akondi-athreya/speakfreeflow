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

    /** Downloadable multilingual models. These cover Telugu. */
    val WHISPER_BASE = ModelSpec(
        id = "whisper-base",
        label = "Telugu + 99 languages — Whisper Base",
        detail = "197 MB download, about 155 MB on disk. Verified working for Telugu.",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2",
        approxMb = 197,
        languages = "Telugu, Hindi, English and 96 more",
        bundled = false,
    )

    val WHISPER_SMALL = ModelSpec(
        id = "whisper-small",
        label = "Telugu + 99 languages — Whisper Small",
        detail = "609 MB download, needs about 1 GB of free RAM while it runs. " +
            "Untested on this build — try it only if Base is not accurate enough.",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-small.tar.bz2",
        approxMb = 609,
        languages = "Telugu, Hindi, English and 96 more",
        bundled = false,
    )

    val all = listOf(MOONSHINE, WHISPER_BASE, WHISPER_SMALL)

    fun byId(id: String): ModelSpec = all.firstOrNull { it.id == id } ?: MOONSHINE

    /** The model that is selected and actually present on disk. */
    fun active(context: Context): ModelSpec {
        val selected = byId(Prefs.model(context))
        if (selected.bundled || ModelStore.isReady(context, selected.id)) return selected
        return MOONSHINE
    }
}
