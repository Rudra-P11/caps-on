package com.capson.app.audio

import android.content.Context
import com.capson.app.models.DownloadStage
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.models.ResolvedPackChoice
import com.capson.app.nativebridge.LidCandidate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class CaptureSourceMode {
    INTERNAL_PLAYBACK,
    MICROPHONE_FALLBACK
}

enum class CaptureStatus {
    IDLE,
    REQUESTING_CONSENT,
    CAPTURING,
    PAUSED,
    BLOCKED_OR_SILENT,
    ERROR
}

enum class LanguagePhase {
    IDLE,
    DETECTING_LANGUAGE,
    DOWNLOADING_MODEL,
    MODEL_MISSING,
    MODEL_READY
}

data class CaptureSettings(
    val captureMediaUsage: Boolean = true,
    val captureGameUsage: Boolean = true,
    val captureUnknownUsage: Boolean = true,
    val microphoneFallbackEnabled: Boolean = false
) {
    val hasAnyPlaybackUsageSelected: Boolean
        get() = captureMediaUsage || captureGameUsage || captureUnknownUsage
}

data class LanguagePipelineState(
    val phase: LanguagePhase = LanguagePhase.IDLE,
    val isAutoDetected: Boolean = true,
    val languageCode: String? = null,
    val confidence: Float = 0f,
    val topCandidates: List<LidCandidate> = emptyList(),
    val targetPackFileName: String? = null,
    val reusedExistingPack: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadStage: DownloadStage? = null,
    val statusDetail: String = "Waiting for capture start"
) {
    val displayLanguageName: String
        get() = languageCode?.let { MilestoneRegistry.displayNameForLanguage(it) } ?: "Detecting..."
}

data class CaptureState(
    val status: CaptureStatus = CaptureStatus.IDLE,
    val activeSourceMode: CaptureSourceMode = CaptureSourceMode.INTERNAL_PLAYBACK,
    val hasActiveMediaProjection: Boolean = false,
    val inputSampleRateHz: Int = 0,
    val inputChannels: Int = 0,
    val rmsLevel: Float = 0f,
    val vadSpeechProb: Float = 0f,
    val isReceivingNonSilentAudio: Boolean = false,
    val isBlockedOrDrmSuspected: Boolean = false,
    val castBlockedBySystem: Boolean = false,
    val totalSamples16k: Long = 0L,
    val bufferedSeconds: Float = 0f,
    val statusMessage: String = "Idle • Ready to capture internal audio",
    val lastError: String? = null,
    val settings: CaptureSettings = CaptureSettings(),
    val languageState: LanguagePipelineState = LanguagePipelineState(),
    val captionState: LiveCaptionState = LiveCaptionState()
) {
    val isRunning: Boolean
        get() = status == CaptureStatus.CAPTURING ||
            status == CaptureStatus.PAUSED ||
            status == CaptureStatus.BLOCKED_OR_SILENT
}

object CaptureRepository {
    private const val PREFS_NAME = "capson_capture_prefs"
    private const val KEY_MEDIA_USAGE = "capture_media_usage"
    private const val KEY_GAME_USAGE = "capture_game_usage"
    private const val KEY_UNKNOWN_USAGE = "capture_unknown_usage"
    private const val KEY_MIC_FALLBACK = "microphone_fallback_enabled"

    @Volatile
    private var initialized = false

    @Volatile
    var onLanguageConfigChanged: (() -> Unit)? = null

    @Volatile
    var onSaveTranscriptRequested: (() -> Unit)? = null

    private val _state = MutableStateFlow(CaptureState())
    val state: StateFlow<CaptureState> = _state.asStateFlow()

    val ringBuffer16k = AudioRingBuffer16k(capacitySeconds = 15)

    fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            ModelDownloadManager.ensureInitialized(appCtx)
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val loadedSettings = CaptureSettings(
                captureMediaUsage = prefs.getBoolean(KEY_MEDIA_USAGE, true),
                captureGameUsage = prefs.getBoolean(KEY_GAME_USAGE, true),
                captureUnknownUsage = prefs.getBoolean(KEY_UNKNOWN_USAGE, true),
                microphoneFallbackEnabled = prefs.getBoolean(KEY_MIC_FALLBACK, false)
            )
            _state.update { it.copy(settings = loadedSettings) }
            initialized = true
        }
    }

    fun updateSettings(context: Context, transform: (CaptureSettings) -> CaptureSettings) {
        ensureLoaded(context)
        val updated = transform(_state.value.settings)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MEDIA_USAGE, updated.captureMediaUsage)
            .putBoolean(KEY_GAME_USAGE, updated.captureGameUsage)
            .putBoolean(KEY_UNKNOWN_USAGE, updated.captureUnknownUsage)
            .putBoolean(KEY_MIC_FALLBACK, updated.microphoneFallbackEnabled)
            .apply()
        _state.update { it.copy(settings = updated) }
    }

    fun setManualLanguageAndApply(context: Context, languageCode: String) {
        ModelDownloadManager.setAutoLanguageDetect(context, false)
        ModelDownloadManager.setManualLanguage(context, languageCode)
        onLanguageConfigChanged?.invoke()
    }

    fun enableAutoDetectAndApply(context: Context) {
        ModelDownloadManager.setAutoLanguageDetect(context, true)
        onLanguageConfigChanged?.invoke()
    }

    fun requestSaveCurrentTranscript() {
        onSaveTranscriptRequested?.invoke()
    }

    fun updateLanguageState(languageState: LanguagePipelineState) {
        _state.update { it.copy(languageState = languageState) }
    }

    fun updateCaptionState(captionState: LiveCaptionState) {
        _state.update { it.copy(captionState = captionState) }
    }

    fun setRequestingConsent() {
        _state.update {
            it.copy(
                status = CaptureStatus.REQUESTING_CONSENT,
                castBlockedBySystem = false,
                statusMessage = "Waiting for Android screen cast consent...",
                lastError = null
            )
        }
    }

    fun setIdle(error: String? = null, castBlockedBySystem: Boolean = false) {
        ringBuffer16k.clear()
        _state.update {
            it.copy(
                status = if (error != null) CaptureStatus.ERROR else CaptureStatus.IDLE,
                hasActiveMediaProjection = false,
                rmsLevel = 0f,
                vadSpeechProb = 0f,
                isReceivingNonSilentAudio = false,
                isBlockedOrDrmSuspected = false,
                castBlockedBySystem = castBlockedBySystem,
                bufferedSeconds = 0f,
                statusMessage = error ?: "Stopped • No audio capture running",
                lastError = error,
                languageState = LanguagePipelineState(),
                captionState = LiveCaptionState()
            )
        }
    }

    fun setPaused(hasMediaProjection: Boolean, sourceMode: CaptureSourceMode) {
        _state.update {
            it.copy(
                status = CaptureStatus.PAUSED,
                activeSourceMode = sourceMode,
                hasActiveMediaProjection = hasMediaProjection,
                castBlockedBySystem = false,
                rmsLevel = 0f,
                vadSpeechProb = 0f,
                statusMessage = if (hasMediaProjection) {
                    "Paused • Capture permission kept alive (tap Resume)"
                } else {
                    "Paused"
                },
                lastError = null
            )
        }
    }

    fun updateTelemetry(
        sourceMode: CaptureSourceMode,
        hasMediaProjection: Boolean,
        sampleRateHz: Int,
        channels: Int,
        rmsLevel: Float,
        vadSpeechProb: Float,
        nonSilent: Boolean,
        blockedSuspected: Boolean,
        totalSamples16k: Long,
        bufferedSeconds: Float
    ) {
        _state.update {
            val status = if (blockedSuspected) CaptureStatus.BLOCKED_OR_SILENT else CaptureStatus.CAPTURING
            val msg = when {
                blockedSuspected ->
                    "App or DRM is blocking internal audio (receiving silence)"
                sourceMode == CaptureSourceMode.MICROPHONE_FALLBACK && vadSpeechProb >= 0.5f ->
                    "Mic fallback active • Speech detected (${(vadSpeechProb * 100).toInt()}%)"
                sourceMode == CaptureSourceMode.MICROPHONE_FALLBACK ->
                    "Mic fallback active • Listening for speaker audio"
                vadSpeechProb >= 0.5f ->
                    "Capturing internal audio • Speech detected (${(vadSpeechProb * 100).toInt()}%)"
                nonSilent ->
                    "Capturing internal audio • Non-speech / music (${(vadSpeechProb * 100).toInt()}% speech)"
                else ->
                    "Listening for internal playback audio..."
            }
            it.copy(
                status = status,
                activeSourceMode = sourceMode,
                hasActiveMediaProjection = hasMediaProjection,
                inputSampleRateHz = sampleRateHz,
                inputChannels = channels,
                rmsLevel = rmsLevel,
                vadSpeechProb = vadSpeechProb,
                isReceivingNonSilentAudio = nonSilent,
                isBlockedOrDrmSuspected = blockedSuspected,
                castBlockedBySystem = false,
                totalSamples16k = totalSamples16k,
                bufferedSeconds = bufferedSeconds,
                statusMessage = msg,
                lastError = null
            )
        }
    }

    fun resolvePackForUi(languageCode: String): ResolvedPackChoice? {
        val installed = ModelDownloadManager.state.value.installedFileNames
        return MilestoneRegistry.resolvePackForLanguage(languageCode, installed)
    }
}
