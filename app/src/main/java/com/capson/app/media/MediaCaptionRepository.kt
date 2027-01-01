package com.capson.app.media

import android.content.Context
import com.capson.app.audio.CaptionWordFormatter
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.history.SrtCue
import com.capson.app.history.SrtFormatter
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

enum class MediaQualityPreset(
    val label: String,
    val description: String,
    val beamWidth: Int
) {
    FAST_GREEDY("Fast (Greedy)", "Quicker processing for long videos", 1),
    ACCURATE_BEAM("Accurate (Beam 4)", "Higher movie subtitle accuracy (Recommended)", 4)
}

enum class MediaJobStatus {
    IDLE,
    INSPECTING,
    DETECTING_LANGUAGE,
    DOWNLOADING_MODEL,
    LOADING_MODEL,
    TRANSCRIBING,
    FINALIZING,
    COMPLETED,
    CANCELLED,
    FAILED
}

data class MediaCaptionProject(
    val id: String,
    val sourceUriString: String,
    val title: String,
    val fileName: String,
    val durationMs: Long,
    val hasVideo: Boolean,
    val selectedTrackIndex: Int,
    val languageCode: String,
    val autoDetectedLanguage: Boolean,
    val qualityPreset: MediaQualityPreset,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val lastPlaybackPositionMs: Long = 0L,
    val subtitleOffsetMs: Long = 0L,
    val words: List<AsrWord>
) {
    val cues: List<SrtCue> by lazy { MediaSubtitleSync.buildPlaybackCues(words) }
    val wordCount: Int get() = words.size
    val fullText: String by lazy { CaptionWordFormatter.formatWords(words).trim() }
}

data class ActiveMediaJobState(
    val status: MediaJobStatus = MediaJobStatus.IDLE,
    val sourceUriString: String = "",
    val title: String = "",
    val fileName: String = "",
    val hasVideo: Boolean = true,
    val durationMs: Long = 0L,
    val processedPositionMs: Long = 0L,
    val etaSeconds: Long? = null,
    val languageCode: String? = null,
    val downloadProgress: Float = 0f,
    val decodedWordCount: Int = 0,
    val livePreviewText: String = "",
    val statusMessage: String = "Ready to transcribe media",
    val errorMessage: String? = null,
    val completedProjectId: String? = null
) {
    val isRunning: Boolean
        get() = status == MediaJobStatus.INSPECTING ||
            status == MediaJobStatus.DETECTING_LANGUAGE ||
            status == MediaJobStatus.DOWNLOADING_MODEL ||
            status == MediaJobStatus.LOADING_MODEL ||
            status == MediaJobStatus.TRANSCRIBING ||
            status == MediaJobStatus.FINALIZING

    val progressFraction: Float
        get() = when {
            status == MediaJobStatus.COMPLETED -> 1f
            status == MediaJobStatus.DOWNLOADING_MODEL -> downloadProgress.coerceIn(0f, 1f)
            durationMs > 0L -> (processedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

object MediaCaptionRepository {
    private const val DIR_NAME = "media_projects"
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fileLock = Any()

    @Volatile
    private var initialized = false

    private val _projects = MutableStateFlow<List<MediaCaptionProject>>(emptyList())
    val projects: StateFlow<List<MediaCaptionProject>> = _projects.asStateFlow()

    private val _activeJob = MutableStateFlow(ActiveMediaJobState())
    val activeJob: StateFlow<ActiveMediaJobState> = _activeJob.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            refreshFromDisk(context.applicationContext)
            initialized = true
        }
    }

    fun newProjectId(): String = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"

    fun updateActiveJob(state: ActiveMediaJobState) {
        _activeJob.value = state
    }

    fun resetJobStatusIfFinished() {
        val current = _activeJob.value
        if (!current.isRunning) {
            _activeJob.value = ActiveMediaJobState()
        }
    }

    fun saveProjectSync(context: Context, project: MediaCaptionProject) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        val dir = projectsDir(appCtx)
        val target = File(dir, "${project.id}.json")
        val tmp = File(dir, "${project.id}.json.tmp")
        val encoded = encodeProject(project)

        synchronized(fileLock) {
            runCatching {
                tmp.writeText(encoded)
                if (target.exists()) target.delete()
                check(tmp.renameTo(target)) { "Failed to persist media project ${project.id}" }
                refreshFromDisk(appCtx)
            }.onFailure { err ->
                tmp.delete()
                DiagnosticLogRepository.log("Media", "Failed saving media project: ${err.message}", isError = true)
            }
        }
    }

    fun updatePlaybackStateAsync(
        context: Context,
        projectId: String,
        positionMs: Long,
        subtitleOffsetMs: Long
    ) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        val existing = _projects.value.firstOrNull { it.id == projectId } ?: return
        val updated = existing.copy(
            lastPlaybackPositionMs = positionMs.coerceAtLeast(0L),
            subtitleOffsetMs = subtitleOffsetMs,
            updatedAtMs = System.currentTimeMillis()
        )
        ioScope.launch {
            saveProjectSync(appCtx, updated)
        }
    }

    fun updateCueText(
        context: Context,
        projectId: String,
        cueIndex: Int,
        newText: String
    ) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        val existing = _projects.value.firstOrNull { it.id == projectId } ?: return
        val updatedWords = SrtFormatter.replaceCueWords(
            words = existing.words,
            cueIndex = cueIndex,
            newText = newText
        )
        val updated = existing.copy(
            words = updatedWords,
            updatedAtMs = System.currentTimeMillis()
        )
        ioScope.launch {
            saveProjectSync(appCtx, updated)
        }
    }

    fun deleteProject(context: Context, projectId: String) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        ioScope.launch {
            synchronized(fileLock) {
                File(projectsDir(appCtx), "$projectId.json").delete()
                File(projectsDir(appCtx), "$projectId.json.tmp").delete()
                refreshFromDisk(appCtx)
            }
            DiagnosticLogRepository.log("Media", "Deleted media caption project $projectId")
        }
    }

    fun suggestedSrtBaseName(project: MediaCaptionProject): String {
        val base = MultiChannelPcmResampler16k.stripExtension(project.fileName)
            .ifBlank { project.title }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .take(64)
        return base.ifEmpty { "capson_subtitles_${project.id}" }
    }

    private fun projectsDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    private fun refreshFromDisk(context: Context) {
        synchronized(fileLock) {
            val dir = projectsDir(context)
            val loaded = dir.listFiles()
                .orEmpty()
                .filter { it.isFile && it.name.endsWith(".json") }
                .mapNotNull { file -> runCatching { decodeProject(file.readText()) }.getOrNull() }
                .sortedByDescending { it.updatedAtMs }
            _projects.value = loaded
        }
    }

    private fun encodeProject(project: MediaCaptionProject): String {
        val wordsArr = JSONArray()
        for (w in project.words) {
            wordsArr.put(
                JSONObject()
                    .put("t", w.text)
                    .put("s", w.startSec.toDouble())
                    .put("e", w.endSec.toDouble())
                    .put("j", w.join)
            )
        }
        return JSONObject()
            .put("id", project.id)
            .put("uri", project.sourceUriString)
            .put("title", project.title)
            .put("fileName", project.fileName)
            .put("durationMs", project.durationMs)
            .put("hasVideo", project.hasVideo)
            .put("trackIndex", project.selectedTrackIndex)
            .put("lang", project.languageCode)
            .put("autoLang", project.autoDetectedLanguage)
            .put("quality", project.qualityPreset.name)
            .put("createdAtMs", project.createdAtMs)
            .put("updatedAtMs", project.updatedAtMs)
            .put("posMs", project.lastPlaybackPositionMs)
            .put("offsetMs", project.subtitleOffsetMs)
            .put("words", wordsArr)
            .toString()
    }

    private fun decodeProject(raw: String): MediaCaptionProject? {
        val obj = JSONObject(raw)
        val id = obj.optString("id")
        val uri = obj.optString("uri")
        if (id.isBlank() || uri.isBlank()) return null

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
        val qualityName = obj.optString("quality", MediaQualityPreset.ACCURATE_BEAM.name)
        val quality = runCatching { MediaQualityPreset.valueOf(qualityName) }
            .getOrDefault(MediaQualityPreset.ACCURATE_BEAM)

        return MediaCaptionProject(
            id = id,
            sourceUriString = uri,
            title = obj.optString("title", "Media Captions"),
            fileName = obj.optString("fileName", "media"),
            durationMs = obj.optLong("durationMs", 0L),
            hasVideo = obj.optBoolean("hasVideo", true),
            selectedTrackIndex = obj.optInt("trackIndex", 0),
            languageCode = obj.optString("lang", "en"),
            autoDetectedLanguage = obj.optBoolean("autoLang", true),
            qualityPreset = quality,
            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
            updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
            lastPlaybackPositionMs = obj.optLong("posMs", 0L),
            subtitleOffsetMs = obj.optLong("offsetMs", 0L),
            words = words
        )
    }
}
