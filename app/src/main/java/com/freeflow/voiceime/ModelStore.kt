package com.freeflow.voiceime

import android.content.Context
import java.io.File

/** Where downloaded models live, and whether they are complete. */
object ModelStore {

    private const val DIR = "models"

    fun modelDir(context: Context, id: String): File = File(context.filesDir, "$DIR/$id")

    fun isReady(context: Context, id: String): Boolean {
        val dir = modelDir(context, id)
        if (!dir.isDirectory) return false
        val files = dir.listFiles()?.map { it.name }.orEmpty()
        return files.any { it.startsWith("encoder") } &&
            files.any { it.startsWith("decoder") } &&
            files.contains("tokens.txt")
    }

    fun delete(context: Context, id: String): Boolean =
        modelDir(context, id).deleteRecursively()

    fun sizeMb(context: Context, id: String): Long {
        val dir = modelDir(context, id)
        if (!dir.isDirectory) return 0
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total / (1024 * 1024)
    }

    /** Finds the encoder/decoder/tokens inside an extracted model directory. */
    fun locate(context: Context, id: String): Triple<File, File, File>? {
        val dir = modelDir(context, id)
        val files = dir.listFiles() ?: return null
        val encoder = files.firstOrNull { it.name.startsWith("encoder") && it.name.endsWith(".onnx") }
            ?: return null
        val decoder = files.firstOrNull { it.name.startsWith("decoder") && it.name.endsWith(".onnx") }
            ?: return null
        val tokens = files.firstOrNull { it.name == "tokens.txt" } ?: return null
        return Triple(encoder, decoder, tokens)
    }
}
