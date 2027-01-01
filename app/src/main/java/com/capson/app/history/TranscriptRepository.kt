package com.capson.app.history

import android.content.Context
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.models.MilestoneRegistry
import com.capson.app.nativebridge.AsrWord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class TranscriptRecord(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val durationSec: Float,
    val languageCode: String,
    val sourceMode: String,
    val fullText: String,
    val words: List<AsrWord>
) {
    val wordCount: Int
        get() = words.size

    val hasTimestamps: Boolean
        get() = words.isNotEmpty()
}

object TranscriptRepository {
    private const val PREFS_NAME = "capson_history_prefs"
    private const val KEY_SAVE_TRANSCRIPTS = "save_transcripts_enabled"
    private const val DIR_NAME = "transcripts"

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fileLock = Any()

    @Volatile
    private var initialized = false

    private val _records = MutableStateFlow<List<TranscriptRecord>>(emptyList())
    val records: StateFlow<List<TranscriptRecord>> = _records.asStateFlow()

    private val _saveEnabled = MutableStateFlow(true)
    val saveEnabled: StateFlow<Boolean> = _saveEnabled.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _saveEnabled.value = prefs.getBoolean(KEY_SAVE_TRANSCRIPTS, true)
            refreshFromDisk(appCtx)
            initialized = true
        }
    }

    fun isSaveEnabled(context: Context): Boolean {
        ensureLoaded(context)
        return _saveEnabled.value
    }

    fun setSaveEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SAVE_TRANSCRIPTS, enabled)
            .apply()
        _saveEnabled.value = enabled
        DiagnosticLogRepository.log("History", "Local transcript saving ${if (enabled) "enabled" else "disabled"}")
    }

    fun newSessionId(): String = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"

    fun saveOrUpdateSessionAsync(
        context: Context,
        id: String,
        createdAtMs: Long,
        languageCode: String,
        sourceMode: String,
        fullText: String,
        words: List<AsrWord>,
        forceEvenIfDisabled: Boolean = false
    ) {
        val trimmed = fullText.trim()
        if (trimmed.isEmpty() || words.isEmpty()) return
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (!forceEvenIfDisabled && !_saveEnabled.value) return

        val wordsCopy = words.toList()
        ioScope.launch {
            saveOrUpdateSync(
                context = appCtx,
                id = id,
                createdAtMs = createdAtMs,
                languageCode = languageCode,
                sourceMode = sourceMode,
                fullText = trimmed,
                words = wordsCopy
            )
        }
    }

    fun updateTranscript(
        context: Context,
        id: String,
        newTitle: String,
        newFullText: String
    ) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        val existing = _records.value.firstOrNull { it.id == id } ?: return
        val cleanedText = newFullText.trim()
        val cleanedTitle = newTitle.trim().ifEmpty {
            buildTitle(cleanedText, existing.languageCode)
        }
        val updatedWords = if (cleanedText == existing.fullText.trim()) {
            existing.words
        } else {
            val startSec = existing.words.firstOrNull()?.startSec ?: 0f
            val endSec = existing.words.lastOrNull()?.endSec ?: existing.durationSec
            SrtFormatter.remapTextOntoSpan(
                spanStartSec = startSec,
                spanEndSec = endSec,
                newText = cleanedText,
                originalWords = existing.words
            )
        }
        val updated = existing.copy(
            title = cleanedTitle,
            fullText = cleanedText,
            words = updatedWords,
            updatedAtMs = System.currentTimeMillis()
        )
        ioScope.launch {
            val dir = transcriptsDir(appCtx)
            val target = File(dir, "$id.json")
            val tmp = File(dir, "$id.json.tmp")
            val json = encodeRecord(updated)
            synchronized(fileLock) {
                runCatching {
                    tmp.writeText(json)
                    if (target.exists()) target.delete()
                    check(tmp.renameTo(target)) { "Failed to rename $id.json" }
                    refreshFromDisk(appCtx)
                }.onFailure { err ->
                    tmp.delete()
                    DiagnosticLogRepository.log("History", "Failed updating transcript $id: ${err.message}", isError = true)
                }
            }
        }
    }

    fun deleteTranscript(context: Context, id: String) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        ioScope.launch {
            synchronized(fileLock) {
                File(transcriptsDir(appCtx), "$id.json").delete()
                File(transcriptsDir(appCtx), "$id.json.tmp").delete()
                refreshFromDisk(appCtx)
            }
            DiagnosticLogRepository.log("History", "Deleted transcript $id")
        }
    }

    fun deleteAll(context: Context) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        ioScope.launch {
            synchronized(fileLock) {
                transcriptsDir(appCtx).listFiles().orEmpty().forEach { it.delete() }
                refreshFromDisk(appCtx)
            }
            DiagnosticLogRepository.log("History", "Cleared all local transcripts")
        }
    }

    fun suggestedExportBaseName(record: TranscriptRecord): String {
        val clean = record.title
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(36)
        return if (clean.isNotEmpty()) "capson_$clean" else "capson_${record.id}"
    }

    private fun transcriptsDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    private fun saveOrUpdateSync(
        context: Context,
        id: String,
        createdAtMs: Long,
        languageCode: String,
        sourceMode: String,
        fullText: String,
        words: List<AsrWord>
    ) {
        val now = System.currentTimeMillis()
        val durationSec = (words.lastOrNull()?.endSec ?: 0f).coerceAtLeast(0f)
        val record = TranscriptRecord(
            id = id,
            title = buildTitle(fullText, languageCode),
            createdAtMs = createdAtMs,
            updatedAtMs = now,
            durationSec = durationSec,
            languageCode = languageCode,
            sourceMode = sourceMode,
            fullText = fullText,
            words = words
        )

        val dir = transcriptsDir(context)
        val target = File(dir, "$id.json")
        val tmp = File(dir, "$id.json.tmp")
        val json = encodeRecord(record)

        synchronized(fileLock) {
            runCatching {
                tmp.writeText(json)
                if (target.exists()) target.delete()
                check(tmp.renameTo(target)) { "Failed to rename $id.json" }
                refreshFromDisk(context)
            }.onFailure { err ->
                tmp.delete()
                DiagnosticLogRepository.log("History", "Failed saving transcript $id: ${err.message}", isError = true)
            }
        }
    }

    private fun refreshFromDisk(context: Context) {
        synchronized(fileLock) {
            val dir = transcriptsDir(context)
            val loaded = dir.listFiles()
                .orEmpty()
                .filter { it.isFile && it.name.endsWith(".json") }
                .mapNotNull { file -> runCatching { decodeRecord(file.readText()) }.getOrNull() }
                .sortedByDescending { it.updatedAtMs }
            _records.value = loaded
        }
    }

    private fun buildTitle(fullText: String, languageCode: String): String {
        val singleLine = fullText.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (singleLine.isEmpty()) {
            return "${MilestoneRegistry.displayNameForLanguage(languageCode)} Captions"
        }
        return if (singleLine.length <= 54) {
            singleLine
        } else {
            singleLine.take(51).substringBeforeLast(' ', singleLine.take(51)).trimEnd() + "..."
        }
    }

    private fun encodeRecord(record: TranscriptRecord): String {
        val wordsArr = JSONArray()
        for (w in record.words) {
            wordsArr.put(
                JSONObject()
                    .put("t", w.text)
                    .put("s", w.startSec.toDouble())
                    .put("e", w.endSec.toDouble())
                    .put("j", w.join)
            )
        }
        return JSONObject()
            .put("id", record.id)
            .put("title", record.title)
            .put("createdAtMs", record.createdAtMs)
            .put("updatedAtMs", record.updatedAtMs)
            .put("durationSec", record.durationSec.toDouble())
            .put("languageCode", record.languageCode)
            .put("sourceMode", record.sourceMode)
            .put("fullText", record.fullText)
            .put("words", wordsArr)
            .toString()
    }

    private fun decodeRecord(raw: String): TranscriptRecord? {
        val obj = JSONObject(raw)
        val id = obj.optString("id")
        if (id.isBlank()) return null
        val wordsArr = obj.optJSONArray("words")
        val words = buildList(wordsArr?.length() ?: 0) {
            if (wordsArr != null) {
                for (i in 0 until wordsArr.length()) {
                    val w = wordsArr.getJSONObject(i)
                    add(
                        AsrWord(
                            text = w.getString("t"),
                            startSec = w.optDouble("s", 0.0).toFloat(),
                            endSec = w.optDouble("e", 0.0).toFloat(),
                            join = w.optBoolean("j", false)
                        )
                    )
                }
            }
        }
        return TranscriptRecord(
            id = id,
            title = obj.optString("title", "Transcript"),
            createdAtMs = obj.optLong("createdAtMs", 0L),
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
            durationSec = obj.optDouble("durationSec", 0.0).toFloat(),
            languageCode = obj.optString("languageCode", "en"),
            sourceMode = obj.optString("sourceMode", "Internal playback"),
            fullText = obj.optString("fullText", ""),
            words = words
        )
    }
}
