package com.freeflow.voiceime

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig

/**
 * On-device recognition through sherpa-onnx (Apache-2.0).
 *
 * The bundled model is Moonshine Tiny, English, int8 — MIT licensed, ~44 MB,
 * loaded straight out of assets so nothing is copied or downloaded. It is a
 * whole-utterance model: audio is buffered and transcribed when you stop.
 */
object OnDeviceAsr {

    private const val MODEL_DIR = "moonshine"
    private const val SAMPLE_RATE = 16000

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    private var loadedId: String? = null

    @Volatile
    private var loadFailure: String? = null

    val lastFailure: String? get() = loadFailure

    private fun ensureLoaded(context: Context, spec: ModelSpec): OfflineRecognizer? {
        recognizer?.let { if (loadedId == spec.id) return it }
        synchronized(this) {
            recognizer?.let { if (loadedId == spec.id) return it }
            runCatching { recognizer?.release() }
            recognizer = null
            loadedId = null
            loadFailure = null
            return try {
                val config = if (spec.bundled) moonshineConfig() else whisperConfig(context, spec)
                if (config == null) {
                    loadFailure = "model files missing"
                    return null
                }
                OfflineRecognizer(context.applicationContext.assets, config).also {
                    recognizer = it
                    loadedId = spec.id
                }
            } catch (e: Throwable) {
                loadFailure = e.message ?: e.javaClass.simpleName
                null
            }
        }
    }

    private fun moonshineConfig(): OfflineRecognizerConfig = OfflineRecognizerConfig(
        modelConfig = OfflineModelConfig(
            moonshine = OfflineMoonshineModelConfig(
                encoder = "$MODEL_DIR/encoder_model.ort",
                mergedDecoder = "$MODEL_DIR/decoder_model_merged.ort",
            ),
            tokens = "$MODEL_DIR/tokens.txt",
            modelType = "moonshine",
            numThreads = 2,
            debug = false,
        )
    )

    private fun whisperConfig(context: Context, spec: ModelSpec): OfflineRecognizerConfig? {
        val files = ModelStore.locate(context, spec.id) ?: return null
        return OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = files.first.absolutePath,
                    decoder = files.second.absolutePath,
                    // Empty language lets Whisper detect it, which is the only
                    // way mixed English/Telugu survives.
                    language = "",
                    task = "transcribe",
                ),
                tokens = files.third.absolutePath,
                modelType = "whisper",
                numThreads = 2,
                debug = false,
            )
        )
    }

    /**
     * Blocks. Call from a worker thread.
     *
     * Synchronised because the recogniser is not thread-safe: tapping start and
     * stop quickly could otherwise run two decodes on one native object.
     */
    @Synchronized
    fun transcribe(context: Context, samples: FloatArray): String {
        if (samples.size < SAMPLE_RATE / 4) return ""
        val spec = ModelCatalog.active(context)
        val engine = ensureLoaded(context, spec) ?: return ""
        return try {
            val stream = engine.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                engine.decode(stream)
                val out = engine.getResult(stream).text.trim()
                loadFailure = null
                out
            } finally {
                stream.release()
            }
        } catch (e: Throwable) {
            loadFailure = e.message ?: e.javaClass.simpleName
            ""
        }
    }

    fun release() {
        synchronized(this) {
            runCatching { recognizer?.release() }
            recognizer = null
            loadedId = null
        }
    }
}
