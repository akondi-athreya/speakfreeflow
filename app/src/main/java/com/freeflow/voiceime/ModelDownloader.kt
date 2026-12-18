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
 * Downloads a model archive and unpacks it on the device.
 *
 * The download resumes from whatever is already on disk, so a drop at 99%
 * costs seconds, not the whole file. Each attempt is verified against the
 * server's Content-Length before anything is unpacked.
 */
object ModelDownloader {

    class Result(val ok: Boolean, val message: String)

    private const val MAX_ATTEMPTS = 3

    fun download(
        context: Context,
        spec: ModelSpec,
        onProgress: (Float, String) -> Unit,
    ): Result {
        val archive = File(context.cacheDir, "${spec.id}.tar.bz2")

        var lastError = "unknown error"
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                val total = remoteSize(spec.url)
                if (total > 0 && archive.exists() && archive.length() > total) {
                    archive.delete()
                }
                onProgress(0.02f, if (attempt == 1) "Connecting…" else "Retrying ($attempt/$MAX_ATTEMPTS)…")
                if (!fetch(spec.url, archive, total) { fraction ->
                        onProgress(fraction * 0.8f, "Downloading ${(fraction * 100).toInt()}%")
                    }) {
                    lastError = "connection failed"
                    continue
                }
                if (total > 0 && archive.length() != total) {
                    lastError = "incomplete file (${archive.length()} of $total bytes)"
                    continue
                }

                onProgress(0.82f, "Unpacking…")
                val staging = File(context.filesDir, "models/${spec.id}.partial")
                staging.deleteRecursively()
                staging.mkdirs()

                val written = extract(archive, staging) { fraction ->
                    onProgress(0.82f + fraction * 0.15f, "Unpacking ${(fraction * 100).toInt()}%")
                }
                if (written.isEmpty()) {
                    staging.deleteRecursively()
                    lastError = "archive held no usable model"
                    continue
                }

                val target = ModelStore.modelDir(context, spec.id)
                target.deleteRecursively()
                target.parentFile?.mkdirs()
                if (!staging.renameTo(target)) {
                    staging.copyRecursively(target, overwrite = true)
                    staging.deleteRecursively()
                }
                archive.delete()
                onProgress(1f, "Ready")
                return Result(true, "Installed, ${ModelStore.sizeMb(context, spec.id)} MB")
            } catch (e: Throwable) {
                lastError = e.message ?: e.javaClass.simpleName
            }
        }
        archive.delete()
        return Result(false, lastError)
    }

    private fun remoteSize(url: String): Long = try {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 20000
            readTimeout = 20000
            instanceFollowRedirects = true
        }
        try {
            connection.contentLengthLong
        } finally {
            connection.disconnect()
        }
    } catch (e: Throwable) {
        -1L
    }

    /** Appends to whatever is already downloaded, using an HTTP Range request. */
    private fun fetch(
        url: String,
        destination: File,
        total: Long,
        onProgress: (Float) -> Unit,
    ): Boolean {
        var have = if (destination.exists()) destination.length() else 0L
        if (total > 0 && have == total) return true

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) return false
            // Server ignored the range and is sending the whole file again.
            if (have > 0 && code == HttpURLConnection.HTTP_OK) have = 0L

            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(destination, have > 0).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        have += read
                        if (total > 0) {
                            val percent = (have * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress((have.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                    output.flush()
                }
            }
            return true
        } finally {
            connection.disconnect()
        }
    }

    /** Copies only the int8 weights out, renaming them to a fixed layout. */
    private fun extract(
        archive: File,
        destination: File,
        onProgress: (Float) -> Unit,
    ): List<String> {
        val written = mutableListOf<String>()
        val archiveSize = archive.length().coerceAtLeast(1L)
        BufferedInputStream(archive.inputStream(), 128 * 1024).use { raw ->
            BZip2CompressorInputStream(raw, true).use { bz ->
                TarArchiveInputStream(bz).use { tar ->
                    var entry = tar.nextEntry
                    var consumed = 0L
                    var lastPercent = -1
                    while (entry != null) {
                        val name = entry.name.substringAfterLast('/')
                        val targetName = canonicalName(name)
                        if (!entry.isDirectory && targetName != null) {
                            val file = File(destination, targetName)
                            FileOutputStream(file).use { out ->
                                val buffer = ByteArray(128 * 1024)
                                while (true) {
                                    val read = tar.read(buffer)
                                    if (read < 0) break
                                    out.write(buffer, 0, read)
                                    consumed += read
                                    val percent = (consumed * 100 / archiveSize).toInt()
                                    if (percent != lastPercent && percent <= 100) {
                                        lastPercent = percent
                                        onProgress((consumed.toFloat() / archiveSize).coerceIn(0f, 1f))
                                    }
                                }
                            }
                            written.add(targetName)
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
