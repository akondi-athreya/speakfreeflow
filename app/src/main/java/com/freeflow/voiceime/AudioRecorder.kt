package com.freeflow.voiceime

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * Captures 16 kHz mono PCM for the on-device model. The model wants raw
 * float samples in [-1, 1], so the 16-bit stream is converted at the end.
 */
class AudioRecorder(private val sampleRate: Int = 16000) {

    private var record: AudioRecord? = null
    private var thread: Thread? = null

    @Volatile
    private var running = false

    private val chunks = ArrayList<ShortArray>()

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) return false

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer * 4
            )
        } catch (e: Exception) {
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        synchronized(chunks) { chunks.clear() }
        record = recorder
        running = true
        return try {
            recorder.startRecording()
            thread = Thread {
                val buffer = ShortArray(minBuffer)
                while (running) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        synchronized(chunks) { chunks.add(buffer.copyOf(read)) }
                    }
                }
            }.also { it.start() }
            true
        } catch (e: Exception) {
            running = false
            recorder.release()
            record = null
            false
        }
    }

    /** Stops capture and returns everything recorded as float samples. */
    fun stop(): FloatArray {
        running = false
        runCatching { thread?.join(600) }
        thread = null
        runCatching {
            record?.stop()
            record?.release()
        }
        record = null

        val samples: ShortArray
        synchronized(chunks) {
            var total = 0
            for (chunk in chunks) total += chunk.size
            samples = ShortArray(total)
            var offset = 0
            for (chunk in chunks) {
                chunk.copyInto(samples, offset)
                offset += chunk.size
            }
            chunks.clear()
        }

        val out = FloatArray(samples.size)
        for (i in samples.indices) out[i] = samples[i] / 32768.0f
        return out
    }

    fun cancel() {
        running = false
        runCatching { thread?.join(300) }
        thread = null
        runCatching {
            record?.stop()
            record?.release()
        }
        record = null
        synchronized(chunks) { chunks.clear() }
    }
}
