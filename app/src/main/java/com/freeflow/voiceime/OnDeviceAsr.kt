package com.freeflow.voiceime

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig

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
    private var loadFailure: String? = null

    val lastFailure: String? get() = loadFailure

    private fun ensureLoaded(context: Context): OfflineRecognizer? {
        recognizer?.let { return it }
        synchronized(this) {
            recognizer?.let { return it }
            if (loadFailure != null) return null
            return try {
                val config = OfflineRecognizerConfig(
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
                OfflineRecognizer(context.applicationContext.assets, config).also {
                    recognizer = it
                }
            } catch (e: Throwable) {
                loadFailure = e.message ?: e.javaClass.simpleName
                null
            }
        }
    }

    /** Blocks. Call from a worker thread. */
    fun transcribe(context: Context, samples: FloatArray): String {
        if (samples.size < SAMPLE_RATE / 4) return ""
        val engine = ensureLoaded(context) ?: return ""
        return try {
            val stream = engine.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                engine.decode(stream)
                engine.getResult(stream).text.trim()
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
        }
    }
}
