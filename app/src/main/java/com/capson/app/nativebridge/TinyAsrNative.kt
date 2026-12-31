package com.capson.app.nativebridge

import org.json.JSONObject

data class EngineInfo(
    val tinyasrApiVersion: Int,
    val expectedSampleRate: Int,
    val nativeArch: String,
    val vadChunkSamples: Int
)

data class CoreAssetSelfTestResult(
    val ok: Boolean,
    val tinyasrApiVersion: Int = 0,
    val sampleRate: Int = 0,
    val nativeArch: String = "",
    val lidLanguagesCount: Int = 0,
    val lidHasVad: Boolean = false,
    val vadSilenceProb: Double = 0.0,
    val paraHeaderValid: Boolean = false,
    val paraBytes: Long = 0L,
    val elapsedMs: Long = 0L,
    val errorMessage: String? = null
)

object TinyAsrNative {
    const val VAD_CHUNK_SAMPLES = 512

    private var loadError: String? = null

    val isLibraryLoaded: Boolean
        get() = loadError == null

    val libraryLoadError: String?
        get() = loadError

    init {
        try {
            System.loadLibrary("tinyasr_jni")
        } catch (t: Throwable) {
            loadError = t.message ?: t.javaClass.simpleName
        }
    }

    private external fun nativeGetEngineInfo(): String
    private external fun nativeVerifyCoreAssets(
        vadPath: String,
        lidPath: String,
        paraPath: String
    ): String

    private external fun nativeVadCreate(vadPath: String): Long
    private external fun nativeVadReset(handle: Long)
    private external fun nativeVadProcess(handle: Long, samples: FloatArray): Float
    private external fun nativeVadDestroy(handle: Long)

    fun getEngineInfo(): Result<EngineInfo> {
        loadError?.let { return Result.failure(IllegalStateException("Native library unavailable: $it")) }
        return runCatching {
            val json = JSONObject(nativeGetEngineInfo())
            EngineInfo(
                tinyasrApiVersion = json.getInt("tinyasrApiVersion"),
                expectedSampleRate = json.getInt("expectedSampleRate"),
                nativeArch = json.getString("nativeArch"),
                vadChunkSamples = json.getInt("vadChunkSamples")
            )
        }
    }

    fun verifyCoreAssets(
        vadPath: String,
        lidPath: String,
        paraPath: String
    ): CoreAssetSelfTestResult {
        loadError?.let {
            return CoreAssetSelfTestResult(ok = false, errorMessage = "Native library unavailable: $it")
        }
        return runCatching {
            val json = JSONObject(nativeVerifyCoreAssets(vadPath, lidPath, paraPath))
            val ok = json.optBoolean("ok", false)
            if (ok) {
                CoreAssetSelfTestResult(
                    ok = true,
                    tinyasrApiVersion = json.optInt("tinyasrApiVersion"),
                    sampleRate = json.optInt("sampleRate"),
                    nativeArch = json.optString("nativeArch"),
                    lidLanguagesCount = json.optInt("lidLanguagesCount"),
                    lidHasVad = json.optBoolean("lidHasVad"),
                    vadSilenceProb = json.optDouble("vadSilenceProb"),
                    paraHeaderValid = json.optBoolean("paraHeaderValid"),
                    paraBytes = json.optLong("paraBytes"),
                    elapsedMs = json.optLong("elapsedMs")
                )
            } else {
                CoreAssetSelfTestResult(
                    ok = false,
                    errorMessage = json.optString("error", "Unknown native verification error")
                )
            }
        }.getOrElse { t ->
            CoreAssetSelfTestResult(
                ok = false,
                errorMessage = t.message ?: t.javaClass.simpleName
            )
        }
    }

    fun createVadSession(vadPath: String): Long {
        if (!isLibraryLoaded) return 0L
        return nativeVadCreate(vadPath)
    }

    fun resetVadSession(handle: Long) {
        if (handle != 0L && isLibraryLoaded) {
            nativeVadReset(handle)
        }
    }

    fun processVadChunk(handle: Long, samples512: FloatArray): Float {
        if (handle == 0L || !isLibraryLoaded || samples512.size != VAD_CHUNK_SAMPLES) {
            return -1f
        }
        return nativeVadProcess(handle, samples512)
    }

    fun destroyVadSession(handle: Long) {
        if (handle != 0L && isLibraryLoaded) {
            nativeVadDestroy(handle)
        }
    }
}
