package com.capson.app.nativebridge

import org.json.JSONArray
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

data class AsrModelsLoadResult(
    val ok: Boolean,
    val handle: Long = 0L,
    val langs: List<String> = emptyList(),
    val chunkMs: Int = 0,
    val paraLoaded: Boolean = false,
    val elapsedMs: Long = 0L,
    val errorMessage: String? = null
)

data class AsrSessionCreateResult(
    val ok: Boolean,
    val handle: Long = 0L,
    val resolvedLang: String = "",
    val errorMessage: String? = null
)

data class AsrWord(
    val text: String,
    val startSec: Float,
    val endSec: Float,
    val join: Boolean
)

sealed interface AsrStreamEvent {
    data class Commit(val words: List<AsrWord>) : AsrStreamEvent
    data class Replace(val words: List<AsrWord>) : AsrStreamEvent
    data class Partial(val open: List<AsrWord>, val tail: List<AsrWord>) : AsrStreamEvent
    data class Eou(val atSec: Float, val probability: Float) : AsrStreamEvent
}

data class AsrPushResult(
    val ok: Boolean,
    val events: List<AsrStreamEvent> = emptyList(),
    val elapsedMs: Long = 0L,
    val errorMessage: String? = null
)

data class FileTranscriptionInitResult(
    val ok: Boolean,
    val handle: Long = 0L,
    val resolvedLang: String = "",
    val errorMessage: String? = null
)

data class FileTranscriptionChunkResult(
    val ok: Boolean,
    val words: List<AsrWord> = emptyList(),
    val positionSec: Float = 0f,
    val durationSec: Float = 0f,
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

    private external fun nativeAsrLoadModels(
        tzfPath: String,
        vadPath: String,
        paraPath: String,
        threads: Int
    ): String
    private external fun nativeAsrModelsDestroy(handle: Long)

    private external fun nativeAsrSessionCreate(
        modelsHandle: Long,
        lang: String,
        beam: Int,
        lowCpu: Boolean
    ): String
    private external fun nativeAsrSessionPush(sessionHandle: Long, pcm16k: FloatArray): String
    private external fun nativeAsrSessionFinish(sessionHandle: Long): String
    private external fun nativeAsrSessionDestroy(sessionHandle: Long)

    private external fun nativeFileTranscriptionCreate(
        modelsHandle: Long,
        lang: String,
        beam: Int
    ): String
    private external fun nativeFileTranscriptionPush(fileHandle: Long, pcm16k: FloatArray): String
    private external fun nativeFileTranscriptionFinish(fileHandle: Long): String
    private external fun nativeFileTranscriptionDestroy(fileHandle: Long)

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

    fun loadAsrModels(
        tzfPath: String,
        vadPath: String,
        paraPath: String = "",
        threads: Int = 2
    ): AsrModelsLoadResult {
        loadError?.let {
            return AsrModelsLoadResult(ok = false, errorMessage = "Native library unavailable: $it")
        }
        return runCatching {
            val json = JSONObject(nativeAsrLoadModels(tzfPath, vadPath, paraPath, threads))
            if (json.optBoolean("ok", false)) {
                val langsArr = json.optJSONArray("langs")
                val langs = buildList {
                    if (langsArr != null) {
                        for (i in 0 until langsArr.length()) {
                            add(langsArr.getString(i))
                        }
                    }
                }
                AsrModelsLoadResult(
                    ok = true,
                    handle = json.getLong("handle"),
                    langs = langs,
                    chunkMs = json.optInt("chunkMs"),
                    paraLoaded = json.optBoolean("paraLoaded", false),
                    elapsedMs = json.optLong("elapsedMs")
                )
            } else {
                AsrModelsLoadResult(
                    ok = false,
                    errorMessage = json.optString("error", "Failed to load ASR model")
                )
            }
        }.getOrElse { t ->
            AsrModelsLoadResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun destroyAsrModels(handle: Long) {
        if (handle != 0L && isLibraryLoaded) {
            nativeAsrModelsDestroy(handle)
        }
    }

    fun createAsrSession(
        modelsHandle: Long,
        lang: String,
        beam: Int = 4,
        lowCpu: Boolean = false
    ): AsrSessionCreateResult {
        loadError?.let {
            return AsrSessionCreateResult(ok = false, errorMessage = "Native library unavailable: $it")
        }
        return runCatching {
            val json = JSONObject(nativeAsrSessionCreate(modelsHandle, lang, beam, lowCpu))
            if (json.optBoolean("ok", false)) {
                AsrSessionCreateResult(
                    ok = true,
                    handle = json.getLong("handle"),
                    resolvedLang = json.optString("lang", lang)
                )
            } else {
                AsrSessionCreateResult(
                    ok = false,
                    errorMessage = json.optString("error", "Failed to create ASR session")
                )
            }
        }.getOrElse { t ->
            AsrSessionCreateResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun pushAsrAudio(sessionHandle: Long, pcm16k: FloatArray): AsrPushResult {
        if (sessionHandle == 0L || !isLibraryLoaded) {
            return AsrPushResult(ok = false, errorMessage = "ASR session unavailable")
        }
        return runCatching {
            parseEventsJson(nativeAsrSessionPush(sessionHandle, pcm16k))
        }.getOrElse { t ->
            AsrPushResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun finishAsrSession(sessionHandle: Long): AsrPushResult {
        if (sessionHandle == 0L || !isLibraryLoaded) {
            return AsrPushResult(ok = false, errorMessage = "ASR session unavailable")
        }
        return runCatching {
            parseEventsJson(nativeAsrSessionFinish(sessionHandle))
        }.getOrElse { t ->
            AsrPushResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun destroyAsrSession(sessionHandle: Long) {
        if (sessionHandle != 0L && isLibraryLoaded) {
            nativeAsrSessionDestroy(sessionHandle)
        }
    }

    fun createFileTranscription(
        modelsHandle: Long,
        lang: String,
        beam: Int = 4
    ): FileTranscriptionInitResult {
        loadError?.let {
            return FileTranscriptionInitResult(ok = false, errorMessage = "Native library unavailable: $it")
        }
        return runCatching {
            val json = JSONObject(nativeFileTranscriptionCreate(modelsHandle, lang, beam))
            if (json.optBoolean("ok", false)) {
                FileTranscriptionInitResult(
                    ok = true,
                    handle = json.getLong("handle"),
                    resolvedLang = json.optString("lang", lang)
                )
            } else {
                FileTranscriptionInitResult(
                    ok = false,
                    errorMessage = json.optString("error", "Failed to create file transcription")
                )
            }
        }.getOrElse { t ->
            FileTranscriptionInitResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun pushFileTranscriptionAudio(fileHandle: Long, pcm16k: FloatArray): FileTranscriptionChunkResult {
        if (fileHandle == 0L || !isLibraryLoaded) {
            return FileTranscriptionChunkResult(ok = false, errorMessage = "File transcription handle unavailable")
        }
        return runCatching {
            parseFileTranscriptionJson(nativeFileTranscriptionPush(fileHandle, pcm16k))
        }.getOrElse { t ->
            FileTranscriptionChunkResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun finishFileTranscription(fileHandle: Long): FileTranscriptionChunkResult {
        if (fileHandle == 0L || !isLibraryLoaded) {
            return FileTranscriptionChunkResult(ok = false, errorMessage = "File transcription handle unavailable")
        }
        return runCatching {
            parseFileTranscriptionJson(nativeFileTranscriptionFinish(fileHandle))
        }.getOrElse { t ->
            FileTranscriptionChunkResult(ok = false, errorMessage = t.message ?: t.javaClass.simpleName)
        }
    }

    fun destroyFileTranscription(fileHandle: Long) {
        if (fileHandle != 0L && isLibraryLoaded) {
            nativeFileTranscriptionDestroy(fileHandle)
        }
    }

    private fun parseFileTranscriptionJson(rawJson: String): FileTranscriptionChunkResult {
        val json = JSONObject(rawJson)
        if (!json.optBoolean("ok", false)) {
            return FileTranscriptionChunkResult(
                ok = false,
                errorMessage = json.optString("error", "File transcription error")
            )
        }
        return FileTranscriptionChunkResult(
            ok = true,
            words = parseWords(json.optJSONArray("words")),
            positionSec = json.optDouble("positionSec", 0.0).toFloat(),
            durationSec = json.optDouble("durationSec", 0.0).toFloat(),
            elapsedMs = json.optLong("elapsedMs", 0L)
        )
    }

    private fun parseEventsJson(rawJson: String): AsrPushResult {
        val json = JSONObject(rawJson)
        if (!json.optBoolean("ok", false)) {
            return AsrPushResult(
                ok = false,
                errorMessage = json.optString("error", "ASR push failed")
            )
        }
        val eventsArr = json.optJSONArray("events") ?: return AsrPushResult(ok = true)
        val events = buildList {
            for (i in 0 until eventsArr.length()) {
                val obj = eventsArr.getJSONObject(i)
                when (obj.optString("type")) {
                    "commit" -> add(AsrStreamEvent.Commit(parseWords(obj.optJSONArray("words"))))
                    "replace" -> add(AsrStreamEvent.Replace(parseWords(obj.optJSONArray("words"))))
                    "partial" -> add(
                        AsrStreamEvent.Partial(
                            open = parseWords(obj.optJSONArray("open")),
                            tail = parseWords(obj.optJSONArray("tail"))
                        )
                    )
                    "eou" -> add(
                        AsrStreamEvent.Eou(
                            atSec = obj.optDouble("at", 0.0).toFloat(),
                            probability = obj.optDouble("p", 0.0).toFloat()
                        )
                    )
                }
            }
        }
        return AsrPushResult(
            ok = true,
            events = events,
            elapsedMs = json.optLong("elapsedMs", 0L)
        )
    }

    private fun parseWords(arr: JSONArray?): List<AsrWord> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val w = arr.getJSONObject(i)
                add(
                    AsrWord(
                        text = w.getString("text"),
                        startSec = w.optDouble("start", 0.0).toFloat(),
                        endSec = w.optDouble("end", 0.0).toFloat(),
                        join = w.optBoolean("join", false)
                    )
                )
            }
        }
    }
}
