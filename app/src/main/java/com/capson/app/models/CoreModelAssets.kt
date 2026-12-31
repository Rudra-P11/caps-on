package com.capson.app.models

import android.content.Context
import com.capson.app.BuildConfig
import java.io.File
import java.util.zip.GZIPInputStream

data class CoreAssetPaths(
    val vadFile: File,
    val lidFile: File,
    val paraFile: File,
    val extractedFreshly: Boolean
)

/**
 * Unpacks the bundled gzip-compressed core pipeline assets (.dat to prevent AAPT2 .gz stripping)
 * into internal app filesDir/models once per app version.
 */
object CoreModelAssets {
    private const val MODELS_DIR = "models"
    private const val VERSION_MARKER = ".core_assets_version"

    private data class BundledAsset(
        val assetPath: String,
        val outputName: String
    )

    private val coreAssets = listOf(
        BundledAsset("models/silero_vad.onnx.dat", "silero_vad.onnx"),
        BundledAsset("models/tinylid.bin.dat", "tinylid.bin"),
        BundledAsset("models/tinypar.tpar.dat", "tinypar.tpar")
    )

    fun modelsDirectory(context: Context): File =
        File(context.filesDir, MODELS_DIR).apply { mkdirs() }

    fun areCoreModelsExtracted(context: Context): Boolean {
        val dir = File(context.filesDir, MODELS_DIR)
        val marker = File(dir, VERSION_MARKER)
        if (!marker.exists() || marker.readText().trim() != BuildConfig.VERSION_CODE.toString()) {
            return false
        }
        return coreAssets.all { asset ->
            val file = File(dir, asset.outputName)
            file.exists() && file.length() > 0L
        }
    }

    fun ensureExtracted(context: Context): CoreAssetPaths {
        val dir = modelsDirectory(context)
        val alreadyReady = areCoreModelsExtracted(context)
        if (!alreadyReady) {
            coreAssets.forEach { asset ->
                val target = File(dir, asset.outputName)
                val temp = File(dir, "${asset.outputName}.tmp")
                context.assets.open(asset.assetPath).use { rawStream ->
                    GZIPInputStream(rawStream).use { gzipStream ->
                        temp.outputStream().use { out ->
                            gzipStream.copyTo(out, bufferSize = 32 * 1024)
                        }
                    }
                }
                if (target.exists()) {
                    target.delete()
                }
                check(temp.renameTo(target)) {
                    "Failed to finalize extracted model ${asset.outputName}"
                }
            }
            File(dir, VERSION_MARKER).writeText(BuildConfig.VERSION_CODE.toString())
        }

        return CoreAssetPaths(
            vadFile = File(dir, "silero_vad.onnx"),
            lidFile = File(dir, "tinylid.bin"),
            paraFile = File(dir, "tinypar.tpar"),
            extractedFreshly = !alreadyReady
        )
    }
}
