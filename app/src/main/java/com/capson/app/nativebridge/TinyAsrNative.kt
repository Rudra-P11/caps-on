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

data class LidCandidate(
    val lang: String,
    val probability: Float
)

data class LidDetectResult(
    val ok: Boolean,
    val noSpeech: Boolean = false,
    val language: String = "",
    val confidence: Float = 0f,
    val speechSamples: Int = 0,
    val elapsedMs: Long = 0L,
    val topCandidates: List<LidCandidate> = emptyList(),
    val errorMessage: String? = null
)

data class AsrPackInspectionResult(
    val ok: Boolean,
    val langs: List<String> = emptyList(),
    val chunkMs: Int = 0,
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

    private external fun nativeLidCreate(lidPath: String, vadPath: String, threads: Int): Long
    private external fun nativeLidDetect(
        handle: Long,
        audio16k: FloatArray,
        candidatesCsv: String
    ): String
    private external fun nativeLidDestroy(handle: Long)

    private external fun nativeInspectAsrPack(tzfPath: String, vadPath: String): String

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

    fun createLidModel(lidPath: String, vadPath: String, threads: Int = 2): Long {
        if (!isLibraryLoaded) return 0L
        return nativeLidCreate(lidPath, vadPath, threads)
    }

    fun detectLanguage(
        handle: Long,
        audio16k: FloatArray,
        candidatesCsv: String = ""
    ): LidDetectResult {
        if (handle == 0L || !isLibraryLoaded) {
            return LidDetectResult(ok = false, errorMessage = "TinyLID session unavailable")
        }
        return runCatching {
            val json = JSONObject(nativeLidDetect(handle, audio16k, candidatesCsv))
            val ok = json.optBoolean("ok", false)
            val noSpeech = json.optBoolean("noSpeech", false)
            if (ok) {
                val topArr = json.optJSONArray("top")
                val topList = buildList {
                    if (topArr != null) {
                        for (i in 0 until topArr.length()) {
                            val obj = topArr.getJSONObject(i)
                            add(
                                LidCandidate(
                                    lang = obj.getString("lang"),
                                    probability = obj.getDouble("p").toFloat()
                                )
                            )
                        }
                    }
                }
                LidDetectResult(
                    ok = true,
                    noSpeech = false,
                    language = json.getString("language"),
                    confidence = json.getDouble("confidence").toFloat(),
                    speechSamples = json.optInt("speechSamples"),
                    elapsedMs = json.optLong("elapsedMs"),
                    topCandidates = topList
                )
            } else {
                LidDetectResult(
                    ok = false,
                    noSpeech = noSpeech,
                    speechSamples = json.optInt("speechSamples"),
                    errorMessage = if (json.has("error")) json.getString("error") else null
                )
            }
        }.getOrElse { t ->
            LidDetectResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun destroyLidModel(handle: Long) {
        if (handle != 0L && isLibraryLoaded) {
            nativeLidDestroy(handle)
        }
    }

    fun inspectAsrPack(tzfPath: String, vadPath: String): AsrPackInspectionResult {
        loadError?.let {
            return AsrPackInspectionResult(ok = false, errorMessage = "Native library unavailable: $it")
        }
        return runCatching {
            val json = JSONObject(nativeInspectAsrPack(tzfPath, vadPath))
            val ok = json.optBoolean("ok", false)
            if (ok) {
                val langsArr = json.optJSONArray("langs")
                val langs = buildList {
                    if (langsArr != null) {
                        for (i in 0 until langsArr.length()) {
                            add(langsArr.getString(i))
                        }
                    }
                }
                AsrPackInspectionResult(
                    ok = true,
                    langs = langs,
                    chunkMs = json.optInt("chunkMs"),
                    elapsedMs = json.optLong("elapsedMs")
                )
            } else {
                AsrPackInspectionResult(
                    ok = false,
                    errorMessage = json.optString("error", "Pack inspection failed")
                )
            }
        }.getOrElse { t ->
            AsrPackInspectionResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }
}
