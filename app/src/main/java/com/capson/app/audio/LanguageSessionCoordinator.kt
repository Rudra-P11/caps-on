package com.capson.app.audio

import android.content.Context
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.DownloadStage
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.nativebridge.LidCandidate
import com.capson.app.nativebridge.TinyAsrNative
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread

object LanguageSessionFormatter {
    fun formatReadyStatus(prefix: String, reusedNote: String, bufferedSeconds: Float): String {
        val buffered = String.format(Locale.US, "%.1fs", bufferedSeconds)
        return "$prefix • Model ready ($reusedNote) • $buffered buffered"
    }

    fun formatDownloadingStatus(prefix: String, stageText: String, bufferedSeconds: Float): String {
        val buffered = String.format(Locale.US, "%.1fs", bufferedSeconds)
        return "$prefix • $stageText • Buffering audio ($buffered)"
    }
}

/**
 * Coordinates TinyLID spoken-language identification, smart pack reuse / on-demand download,
 * manual language overrides, and buffered-audio tracking during active capture sessions.
 */
class LanguageSessionCoordinator(
    private val context: Context,
    private val onModelReadyForAsr: (tzfFile: File, languageCode: String) -> Unit,
    private val onModelDeleted: (packFileName: String) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()
    private val lidLock = Any()

    @Volatile
    private var lidHandle: Long = 0L

    @Volatile
    private var destroyed = false

    @Volatile
    private var speechSamplesAccumulated = 0L

    @Volatile
    private var detectionInProgress = false

    @Volatile
    private var activeLanguageLocked: String? = null

    @Volatile
    private var activeConfidence: Float = 0f

    @Volatile
    private var activeTopCandidates: List<LidCandidate> = emptyList()

    @Volatile
    private var isAutoDetectedCurrent = true

    @Volatile
    private var detectionAttempts = 0

    @Volatile
    private var lastNotifiedPackPath: String? = null

    @Volatile
    private var lastNotifiedLangCode: String? = null

    private var monitorJob: Job? = null

    fun start() {
        ModelDownloadManager.ensureInitialized(context)
        ModelDownloadManager.clearDeletedMarks()
        CaptureRepository.onLanguageConfigChanged = { resetForConfigChange() }
        ModelDownloadManager.onPackDeleted = { deletedPackFileName ->
            onModelDeleted(deletedPackFileName)
            scope.launch {
                synchronized(stateLock) {
                    if (!destroyed) {
                        lastNotifiedPackPath = null
                        lastNotifiedLangCode = null
                        val lang = activeLanguageLocked
                        if (lang != null) {
                            syncDownloadOrReadyState(lang)
                        }
                    }
                }
            }
        }

        scope.launch {
            try {
                val corePaths = CoreModelAssets.ensureExtracted(context)
                synchronized(lidLock) {
                    if (!destroyed && lidHandle == 0L) {
                        lidHandle = TinyAsrNative.createLidModel(
                            lidPath = corePaths.lidFile.absolutePath,
                            vadPath = corePaths.vadFile.absolutePath,
                            threads = 2
                        )
                    }
                }
                synchronized(stateLock) {
                    if (!destroyed) {
                        applyCurrentPolicy()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                CaptureRepository.updateLanguageState(
                    LanguagePipelineState(
                        phase = LanguagePhase.MODEL_MISSING,
                        statusDetail = "Language coordinator error: ${t.message ?: t.javaClass.simpleName}"
                    )
                )
            }
        }

        monitorJob?.cancel()
        monitorJob = scope.launch {
            while (!destroyed) {
                delay(250L)
                try {
                    synchronized(stateLock) {
                        val lang = activeLanguageLocked
                        if (lang != null) {
                            syncDownloadOrReadyState(lang)
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    CaptureRepository.updateLanguageState(
                        CaptureRepository.state.value.languageState.copy(
                            statusDetail = "Language sync warning: ${t.message ?: t.javaClass.simpleName}"
                        )
                    )
                }
            }
        }
    }

    fun onSpeechAudioChunk(vadSpeechProb: Float, sampleCount16k: Int) {
        if (destroyed || !ModelDownloadManager.state.value.autoLanguageDetect) return

        if (vadSpeechProb >= 0.40f) {
            speechSamplesAccumulated += sampleCount16k.toLong()
        }

        if (activeLanguageLocked != null) {
            val needsRefinement = isAutoDetectedCurrent &&
                activeConfidence < 0.55f &&
                detectionAttempts < 2 &&
                speechSamplesAccumulated >= REFINEMENT_SPEECH_SAMPLES
            if (!needsRefinement) return
        }

        if (!detectionInProgress && speechSamplesAccumulated >= INITIAL_LID_SPEECH_SAMPLES) {
            triggerDetectionPass()
        }
    }

    fun resetForConfigChange() {
        scope.launch {
            synchronized(stateLock) {
                if (destroyed) return@synchronized
                speechSamplesAccumulated = 0L
                activeLanguageLocked = null
                activeConfidence = 0f
                activeTopCandidates = emptyList()
                detectionAttempts = 0
                lastNotifiedPackPath = null
                lastNotifiedLangCode = null
                applyCurrentPolicy()
            }
        }
    }

    fun reapplyOnResume() {
        scope.launch {
            synchronized(stateLock) {
                if (destroyed) return@synchronized
                lastNotifiedPackPath = null
                lastNotifiedLangCode = null
                val lang = activeLanguageLocked
                if (lang != null) {
                    syncDownloadOrReadyState(lang)
                } else {
                    applyCurrentPolicy()
                }
            }
        }
    }

    fun destroy() {
        destroyed = true
        CaptureRepository.onLanguageConfigChanged = null
        ModelDownloadManager.onPackDeleted = null
        monitorJob?.cancel()
        monitorJob = null
        scope.cancel()
        val handleToFree = synchronized(lidLock) {
            val h = lidHandle
            lidHandle = 0L
            h
        }
        if (handleToFree != 0L) {
            thread(start = true, name = "CapsOn-LidDestroy") {
                synchronized(lidLock) {
                    TinyAsrNative.destroyLidModel(handleToFree)
                }
            }
        }
    }

    private fun applyCurrentPolicy() {
        val modelState = ModelDownloadManager.state.value
        if (!modelState.autoLanguageDetect) {
            val manualLang = modelState.manualLanguageCode
            activeLanguageLocked = manualLang
            activeConfidence = 1.0f
            activeTopCandidates = listOf(LidCandidate(manualLang, 1.0f))
            isAutoDetectedCurrent = false
            syncDownloadOrReadyState(manualLang)
        } else {
            activeLanguageLocked = null
            isAutoDetectedCurrent = true
            CaptureRepository.updateLanguageState(
                LanguagePipelineState(
                    phase = LanguagePhase.DETECTING_LANGUAGE,
                    isAutoDetected = true,
                    statusDetail = "Listening for speech to identify language (TinyLID)..."
                )
            )
        }
    }

    private fun triggerDetectionPass() {
        if (destroyed || detectionInProgress) return
        val audioSnapshot = CaptureRepository.ringBuffer16k.snapshot()
        if (audioSnapshot.size < INITIAL_LID_SPEECH_SAMPLES) return

        detectionInProgress = true
        detectionAttempts++

        scope.launch {
            try {
                val result = synchronized(lidLock) {
                    val handle = lidHandle
                    if (destroyed || handle == 0L) {
                        null
                    } else {
                        TinyAsrNative.detectLanguage(
                            handle = handle,
                            audio16k = audioSnapshot,
                            candidatesCsv = MilestoneRegistry.allCandidateCodesCsv
                        )
                    }
                } ?: return@launch

                synchronized(stateLock) {
                    if (destroyed || !ModelDownloadManager.state.value.autoLanguageDetect) {
                        return@synchronized
                    }
                    if (result.ok && result.language.isNotBlank()) {
                        // Only switch if no language locked yet OR confidence clearly improves
                        if (activeLanguageLocked == null || result.confidence > activeConfidence + 0.1f) {
                            activeLanguageLocked = result.language
                            activeConfidence = result.confidence
                            activeTopCandidates = result.topCandidates
                            isAutoDetectedCurrent = true
                            DiagnosticLogRepository.log(
                                "TinyLID",
                                "Identified ${result.language} (${(result.confidence * 100).toInt()}%, ${result.elapsedMs} ms)"
                            )
                            syncDownloadOrReadyState(result.language)
                        }
                    } else if (result.noSpeech && activeLanguageLocked == null) {
                        // Reset speech accumulator slightly so we try again on actual speech
                        speechSamplesAccumulated = (INITIAL_LID_SPEECH_SAMPLES / 2).toLong()
                        CaptureRepository.updateLanguageState(
                            LanguagePipelineState(
                                phase = LanguagePhase.DETECTING_LANGUAGE,
                                isAutoDetected = true,
                                statusDetail = "Waiting for clear spoken speech for TinyLID..."
                            )
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                CaptureRepository.updateLanguageState(
                    CaptureRepository.state.value.languageState.copy(
                        statusDetail = "Language detection error: ${t.message ?: t.javaClass.simpleName}"
                    )
                )
            } finally {
                detectionInProgress = false
            }
        }
    }

    private fun syncDownloadOrReadyState(langCode: String) {
        val modelState = ModelDownloadManager.state.value
        val resolved = MilestoneRegistry.resolvePackForLanguage(
            languageCode = langCode,
            installedPackFileNames = modelState.installedFileNames
        )
        val langDisplay = MilestoneRegistry.displayNameForLanguage(langCode)
        val prefix = if (isAutoDetectedCurrent) {
            "Detected $langDisplay (${(activeConfidence * 100).toInt()}%)"
        } else {
            "Selected $langDisplay"
        }

        if (resolved == null) {
            CaptureRepository.updateLanguageState(
                LanguagePipelineState(
                    phase = LanguagePhase.MODEL_MISSING,
                    isAutoDetected = isAutoDetectedCurrent,
                    languageCode = langCode,
                    confidence = activeConfidence,
                    topCandidates = activeTopCandidates,
                    statusDetail = "$prefix • No TinyASR pack mapped"
                )
            )
            return
        }

        if (resolved.isAlreadyInstalled) {
            val installedInfo = modelState.installedPacks[resolved.pack.fileName]
            val bufferedSec = CaptureRepository.ringBuffer16k.bufferedSeconds()
            val reusedNote = if (resolved.pack.languageCodes.size > 1) {
                "reusing ${resolved.pack.tzfFileName}"
            } else {
                resolved.pack.tzfFileName
            }
            CaptureRepository.updateLanguageState(
                LanguagePipelineState(
                    phase = LanguagePhase.MODEL_READY,
                    isAutoDetected = isAutoDetectedCurrent,
                    languageCode = langCode,
                    confidence = activeConfidence,
                    topCandidates = activeTopCandidates,
                    targetPackFileName = resolved.pack.fileName,
                    reusedExistingPack = true,
                    downloadProgress = 1f,
                    statusDetail = LanguageSessionFormatter.formatReadyStatus(
                        prefix = prefix,
                        reusedNote = reusedNote,
                        bufferedSeconds = bufferedSec
                    )
                )
            )
            if (installedInfo != null) {
                val packPath = installedInfo.localTzfFile.absolutePath
                if (lastNotifiedPackPath != packPath || !lastNotifiedLangCode.equals(langCode, ignoreCase = true)) {
                    lastNotifiedPackPath = packPath
                    lastNotifiedLangCode = langCode
                    onModelReadyForAsr(installedInfo.localTzfFile, langCode)
                }
            }
            return
        }

        val activeDownload = modelState.downloads[resolved.pack.fileName]
        val isDeletedByUser = ModelDownloadManager.isRecentlyDeletedByUser(resolved.pack.fileName)
        val shouldAutoResumeRecoveredPartial =
            activeDownload?.stage == DownloadStage.PAUSED &&
                !ModelDownloadManager.isPausedByUser(resolved.pack.fileName)
        if (!isDeletedByUser &&
            (activeDownload == null || shouldAutoResumeRecoveredPartial) &&
            modelState.autoDownloadMissingModel
        ) {
            ModelDownloadManager.startDownload(context, resolved.pack)
        }

        val latestDownload = ModelDownloadManager.state.value.downloads[resolved.pack.fileName]
        val bufferedSec = CaptureRepository.ringBuffer16k.bufferedSeconds()

        if (latestDownload != null &&
            latestDownload.stage != DownloadStage.FAILED &&
            latestDownload.stage != DownloadStage.PAUSED
        ) {
            val stageText = when (latestDownload.stage) {
                DownloadStage.QUEUED -> "Preparing download"
                DownloadStage.DOWNLOADING ->
                    "Downloading ${resolved.pack.fileName} (${(latestDownload.progressFraction * 100).toInt()}%)"
                DownloadStage.DECOMPRESSING -> "Unpacking ${resolved.pack.fileName}..."
                DownloadStage.VERIFYING -> "Verifying ${resolved.pack.tzfFileName}..."
                else -> "Preparing..."
            }
            CaptureRepository.updateLanguageState(
                LanguagePipelineState(
                    phase = LanguagePhase.DOWNLOADING_MODEL,
                    isAutoDetected = isAutoDetectedCurrent,
                    languageCode = langCode,
                    confidence = activeConfidence,
                    topCandidates = activeTopCandidates,
                    targetPackFileName = resolved.pack.fileName,
                    downloadProgress = latestDownload.progressFraction,
                    downloadStage = latestDownload.stage,
                    statusDetail = LanguageSessionFormatter.formatDownloadingStatus(
                        prefix = prefix,
                        stageText = stageText,
                        bufferedSeconds = bufferedSec
                    )
                )
            )
        } else {
            val failNote = when {
                latestDownload?.stage == DownloadStage.FAILED ->
                    "Download failed: ${latestDownload.errorMessage ?: "Network error"}"
                latestDownload?.stage == DownloadStage.PAUSED ->
                    "Download paused (${(latestDownload.progressFraction * 100).toInt()}%) — tap Resume"
                isDeletedByUser ->
                    "Model deleted (tap Get in Select Language to re-download)"
                else -> "Pack ${resolved.pack.fileName} (${resolved.pack.sizeMiB} MiB) required"
            }
            CaptureRepository.updateLanguageState(
                LanguagePipelineState(
                    phase = LanguagePhase.MODEL_MISSING,
                    isAutoDetected = isAutoDetectedCurrent,
                    languageCode = langCode,
                    confidence = activeConfidence,
                    topCandidates = activeTopCandidates,
                    targetPackFileName = resolved.pack.fileName,
                    downloadStage = latestDownload?.stage,
                    statusDetail = "$prefix • $failNote"
                )
            )
        }
    }

    companion object {
        private const val INITIAL_LID_SPEECH_SAMPLES = 24_000 // ~1.5s of VAD-detected speech
        private const val REFINEMENT_SPEECH_SAMPLES = 64_000  // ~4.0s for low-confidence re-check
    }
}
