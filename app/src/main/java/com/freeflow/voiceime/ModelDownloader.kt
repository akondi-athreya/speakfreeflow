package com.freeflow.voiceime

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads a model archive and unpacks only the files we need.
 *
 * sherpa-onnx ships models as .tar.bz2, which Android cannot open natively, so
 * commons-compress does the bzip2 + tar work. Each archive holds both fp32 and
 * int8 weights; only int8 is kept, and files are renamed to a fixed layout the
 * recogniser expects.
 */
object ModelDownloader {

    interface Listener {
        fun onProgress(fraction: Float, message: String)
        fun onFinished(ok: Boolean, message: String)
    }

    @Volatile
    private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    fun download(context: Context, spec: ModelSpec, listener: Listener) {
        cancelled = false
        val archive = File(context.cacheDir, "${spec.id}.tar.bz2")
        val target = ModelStore.modelDir(context, spec.id)
        try {
            listener.onProgress(0f, "Connecting…")
            if (!fetch(spec.url, archive) { fraction -> listener.onProgress(fraction * 0.85f, "Downloading ${(fraction * 100).toInt()}%") }) {
                listener.onFinished(false, "Download cancelled")
                archive.delete()
                return
            }
            if (cancelled) {
                listener.onFinished(false, "Download cancelled")
                archive.delete()
                return
            }
            listener.onProgress(0.88f, "Unpacking…")
            val staging = File(context.filesDir, "models/${spec.id}.partial")
            staging.deleteRecursively()
            staging.mkdirs()
            val written = extract(archive, staging)
            archive.delete()

            if (written.isEmpty()) {
                staging.deleteRecursively()
                listener.onFinished(false, "Archive did not contain a usable model")
                return
            }
            target.deleteRecursively()
            target.parentFile?.mkdirs()
            if (!staging.renameTo(target)) {
                staging.copyRecursively(target, overwrite = true)
                staging.deleteRecursively()
            }
            listener.onProgress(1f, "Ready")
            listener.onFinished(true, "Model installed (${ModelStore.sizeMb(context, spec.id)} MB)")
        } catch (e: Throwable) {
            archive.delete()
            listener.onFinished(false, "Failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun fetch(url: String, destination: File, onProgress: (Float) -> Unit): Boolean {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            instanceFollowRedirects = true
        }
        try {
            if (connection.responseCode !in 200..299) return false
            val total = connection.contentLengthLong
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    var lastReported = -1
                    while (true) {
                        if (cancelled) return false
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0) {
                            val percent = (copied * 100 / total).toInt()
                            if (percent != lastReported) {
                                lastReported = percent
                                onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            return true
        } finally {
            connection.disconnect()
        }
    }

    /** Copies the int8 weights out of the archive, renaming to a fixed layout. */
    private fun extract(archive: File, destination: File): List<String> {
        val written = mutableListOf<String>()
        BufferedInputStream(archive.inputStream()).use { raw ->
            BZip2CompressorInputStream(raw).use { bz ->
                TarArchiveInputStream(bz).use { tar ->
                    var entry = tar.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val name = entry.name.substringAfterLast('/')
                            val targetName = canonicalName(name)
                            if (targetName != null) {
                                val file = File(destination, targetName)
                                FileOutputStream(file).use { out -> tar.copyTo(out) }
                                written.add(targetName)
                            }
                        }
                        entry = tar.nextEntry
                    }
                }
            }
        }
        return written
    }

    private fun canonicalName(name: String): String? = when {
        name.endsWith(".int8.onnx") && name.contains("encoder") -> "encoder.onnx"
        name.endsWith(".int8.onnx") && name.contains("decoder") -> "decoder.onnx"
        name.endsWith("-tokens.txt") || name == "tokens.txt" -> "tokens.txt"
        else -> null
    }
}
