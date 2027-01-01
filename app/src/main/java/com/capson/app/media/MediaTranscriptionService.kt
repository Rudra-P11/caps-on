package com.capson.app.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.capson.app.MainActivity
import com.capson.app.R
import com.capson.app.audio.AsrPreferencesRepository
import com.capson.app.audio.CaptionWordFormatter
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.history.TranscriptRepository
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.DownloadStage
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.nativebridge.AsrWord
import com.capson.app.nativebridge.TinyAsrNative
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Background foreground service that decodes an offline movie/video/audio file cleanly,
 * detects spoken language via TinyLID if set to Auto, downloads the required TinyASR pack
 * when missing, and generates timed subtitles using TinyASR batch Transcription.
 */
class MediaTranscriptionService : Service() {

    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var workerThread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        AsrPreferencesRepository.ensureLoaded(applicationContext)
        ModelDownloadManager.ensureInitialized(applicationContext)
        MediaCaptionRepository.ensureLoaded(applicationContext)
        TranscriptRepository.ensureLoaded(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelRequested.set(true)
                updateNotification("Cancelling subtitle generation...", progressPercent = -1)
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val uriStr = intent.getStringExtra(EXTRA_URI)
                val trackIdx = intent.getIntExtra(EXTRA_TRACK_INDEX, -1)
                val autoDetect = intent.getBooleanExtra(EXTRA_AUTO_LANGUAGE, true)
                val manualLang = intent.getStringExtra(EXTRA_MANUAL_LANGUAGE) ?: "en"
                val qualityName = intent.getStringExtra(EXTRA_QUALITY_PRESET)
                    ?: MediaQualityPreset.ACCURATE_BEAM.name
                val quality = runCatching { MediaQualityPreset.valueOf(qualityName) }
                    .getOrDefault(MediaQualityPreset.ACCURATE_BEAM)

                if (uriStr.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (MediaCaptionRepository.activeJob.value.isRunning) {
                    return START_NOT_STICKY
                }

                promoteToForeground("Preparing media transcription...", -1)
                cancelRequested.set(false)
                workerThread = thread(start = true, name = "CapsOn-MediaTranscribe") {
                    runJob(
                        uri = Uri.parse(uriStr),
                        requestedTrackIndex = trackIdx,
                        autoDetectLanguage = autoDetect,
                        manualLanguageCode = manualLang,
                        qualityPreset = quality
                    )
                }
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cancelRequested.set(true)
        super.onDestroy()
    }

    private fun runJob(
        uri: Uri,
        requestedTrackIndex: Int,
        autoDetectLanguage: Boolean,
        manualLanguageCode: String,
        qualityPreset: MediaQualityPreset
    ) {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CapsOn::MediaTranscribe")
        runCatching { wakeLock.acquire(3 * 60 * 60 * 1000L) } // up to 3h cap for feature-length films

        var modelsHandle = 0L
        var fileHandle = 0L
        val decodedWords = ArrayList<AsrWord>()
        var currentState = ActiveMediaJobState(
            status = MediaJobStatus.INSPECTING,
            sourceUriString = uri.toString(),
            statusMessage = "Inspecting media tracks..."
        )
        MediaCaptionRepository.updateActiveJob(currentState)

        try {
            val inspection = MediaAudioDecoder.inspectMedia(applicationContext, uri)
            currentState = currentState.copy(
                title = inspection.displayTitle,
                fileName = inspection.fileName,
                hasVideo = inspection.hasVideo,
                durationMs = inspection.durationMs
            )
            MediaCaptionRepository.updateActiveJob(currentState)

            if (inspection.errorMessage != null || !inspection.hasSupportedAudioTrack) {
                failJob(currentState, inspection.errorMessage ?: "Unsupported audio track")
                return
            }

            val chosenTrack = inspection.audioTracks.firstOrNull {
                it.trackIndex == requestedTrackIndex && it.decoderSupported
            } ?: inspection.firstSupportedTrack!!

            if (cancelRequested.get()) {
                cancelJob(currentState, decodedWords, inspection.displayTitle, chosenTrack.trackIndex, "en", autoDetectLanguage, qualityPreset)
                return
            }

            // 1. Resolve language (auto via TinyLID over movie dialogue or user override)
            var resolvedLang = manualLanguageCode.ifBlank { "en" }
            if (autoDetectLanguage) {
                currentState = currentState.copy(
                    status = MediaJobStatus.DETECTING_LANGUAGE,
                    statusMessage = "Detecting spoken language in ${inspection.displayTitle}..."
                )
                MediaCaptionRepository.updateActiveJob(currentState)
                updateNotification("Detecting spoken language...", -1, inspection.displayTitle)

                val lidRes = MediaAudioDecoder.detectMediaLanguage(
                    context = applicationContext,
                    uri = uri,
                    trackIndex = chosenTrack.trackIndex,
                    durationMs = inspection.durationMs,
                    isCancelled = { cancelRequested.get() }
                )
                if (cancelRequested.get()) {
                    cancelJob(currentState, decodedWords, inspection.displayTitle, chosenTrack.trackIndex, resolvedLang, true, qualityPreset)
                    return
                }
                if (lidRes.ok && lidRes.language.isNotBlank()) {
                    resolvedLang = lidRes.language
                    DiagnosticLogRepository.log(
                        "Media",
                        "TinyLID detected '$resolvedLang' (${(lidRes.confidence * 100).toInt()}%) for ${inspection.fileName}"
                    )
                } else {
                    resolvedLang = chosenTrack.languageTag
                        ?.takeIf { !it.equals("und", ignoreCase = true) && MilestoneRegistry.resolvePackForLanguage(it, emptySet()) != null }
                        ?: ModelDownloadManager.state.value.manualLanguageCode
                    DiagnosticLogRepository.log("Media", "TinyLID fallback to '$resolvedLang' (${lidRes.errorMessage})")
                }
            }

            val displayLang = MilestoneRegistry.displayNameForLanguage(resolvedLang)
            currentState = currentState.copy(languageCode = resolvedLang)
            MediaCaptionRepository.updateActiveJob(currentState)

            // 2. Ensure the target TinyASR language pack is installed locally
            val resolvedChoice = MilestoneRegistry.resolvePackForLanguage(
                languageCode = resolvedLang,
                installedPackFileNames = ModelDownloadManager.state.value.installedFileNames
            )
            if (resolvedChoice == null) {
                failJob(currentState, "No TinyASR model pack available for $displayLang ($resolvedLang).")
                return
            }

            var tzfFile = ModelDownloadManager.state.value.installedPacks[resolvedChoice.pack.fileName]?.localTzfFile
            if (tzfFile == null || !tzfFile.exists()) {
                currentState = currentState.copy(
                    status = MediaJobStatus.DOWNLOADING_MODEL,
                    statusMessage = "Downloading $displayLang offline model (${resolvedChoice.pack.sizeMiB} MiB)..."
                )
                MediaCaptionRepository.updateActiveJob(currentState)
                updateNotification("Downloading $displayLang language pack...", 0, inspection.displayTitle)
                ModelDownloadManager.startDownload(applicationContext, resolvedChoice.pack)

                while (!cancelRequested.get()) {
                    val mState = ModelDownloadManager.state.value
                    val readyPack = mState.installedPacks[resolvedChoice.pack.fileName]
                    if (readyPack != null && readyPack.localTzfFile.exists()) {
                        tzfFile = readyPack.localTzfFile
                        break
                    }
                    val dl = mState.downloads[resolvedChoice.pack.fileName]
                    if (dl != null) {
                        when (dl.stage) {
                            DownloadStage.FAILED -> {
                                failJob(currentState, dl.errorMessage ?: "Model download failed")
                                return
                            }
                            DownloadStage.PAUSED -> {
                                failJob(currentState, "Model download paused before completion")
                                return
                            }
                            DownloadStage.DOWNLOADING -> {
                                currentState = currentState.copy(
                                    downloadProgress = dl.progressFraction,
                                    statusMessage = "Downloading $displayLang model: ${(dl.progressFraction * 100).toInt()}%"
                                )
                                MediaCaptionRepository.updateActiveJob(currentState)
                                updateNotification(
                                    "Downloading $displayLang model...",
                                    (dl.progressFraction * 100).toInt(),
                                    inspection.displayTitle
                                )
                            }
                            DownloadStage.DECOMPRESSING, DownloadStage.VERIFYING, DownloadStage.QUEUED -> {
                                currentState = currentState.copy(
                                    downloadProgress = dl.progressFraction,
                                    statusMessage = "Preparing $displayLang model..."
                                )
                                MediaCaptionRepository.updateActiveJob(currentState)
                            }
                        }
                    }
                    Thread.sleep(250L)
                }

                if (cancelRequested.get()) {
                    cancelJob(currentState, decodedWords, inspection.displayTitle, chosenTrack.trackIndex, resolvedLang, autoDetectLanguage, qualityPreset)
                    return
                }
            }

            val finalTzf = tzfFile ?: run {
                failJob(currentState, "Model pack missing after download")
                return
            }

            // 3. Load TinyASR models & start file transcription handle
            currentState = currentState.copy(
                status = MediaJobStatus.LOADING_MODEL,
                statusMessage = "Loading $displayLang speech engine..."
            )
            MediaCaptionRepository.updateActiveJob(currentState)
            updateNotification("Loading $displayLang engine...", -1, inspection.displayTitle)

            val corePaths = CoreModelAssets.ensureExtracted(applicationContext)
            val paraPath = if (AsrPreferencesRepository.settings.value.useParagraphFormatting) {
                corePaths.paraFile.absolutePath
            } else {
                ""
            }
            val loadRes = TinyAsrNative.loadAsrModels(
                tzfPath = finalTzf.absolutePath,
                vadPath = corePaths.vadFile.absolutePath,
                paraPath = paraPath,
                threads = 4
            )
            if (!loadRes.ok || loadRes.handle == 0L) {
                failJob(currentState, loadRes.errorMessage ?: "Failed to load $displayLang ASR model")
                return
            }
            modelsHandle = loadRes.handle

            val transInit = TinyAsrNative.createFileTranscription(
                modelsHandle = modelsHandle,
                lang = resolvedLang,
                beam = qualityPreset.beamWidth
            )
            if (!transInit.ok || transInit.handle == 0L) {
                failJob(currentState, transInit.errorMessage ?: "Failed to start movie transcription")
                return
            }
            fileHandle = transInit.handle
            val actualLang = transInit.resolvedLang.ifBlank { resolvedLang }

            // 4. Decode audio sequentially and push bounded 16k chunks to TinyASR
            val startWallMs = System.currentTimeMillis()
            var lastNotifyMs = 0L

            currentState = currentState.copy(
                status = MediaJobStatus.TRANSCRIBING,
                languageCode = actualLang,
                statusMessage = "Generating $displayLang subtitles..."
            )
            MediaCaptionRepository.updateActiveJob(currentState)

            MediaAudioDecoder.decodeAudioTrackStream(
                context = applicationContext,
                uri = uri,
                trackIndex = chosenTrack.trackIndex,
                isCancelled = { cancelRequested.get() }
            ) { chunk16k, decodedPositionMs ->
                if (cancelRequested.get()) return@decodeAudioTrackStream false
                val pushRes = TinyAsrNative.pushFileTranscriptionAudio(fileHandle, chunk16k)
                if (!pushRes.ok) {
                    throw IllegalStateException(pushRes.errorMessage ?: "Transcription push failed")
                }
                if (pushRes.words.isNotEmpty()) {
                    decodedWords.addAll(pushRes.words)
                }

                val posMs = maxOf(decodedPositionMs, (pushRes.positionSec * 1000f).toLong())
                val elapsedWallSec = ((System.currentTimeMillis() - startWallMs) / 1000.0).coerceAtLeast(1.0)
                val etaSec = if (inspection.durationMs > 0L && posMs > 3_000L) {
                    val rateMsPerSec = posMs.toDouble() / elapsedWallSec
                    val remainingMs = (inspection.durationMs - posMs).coerceAtLeast(0L)
                    if (rateMsPerSec > 10.0) (remainingMs / rateMsPerSec).toLong() else null
                } else {
                    null
                }
                val pct = if (inspection.durationMs > 0L) {
                    ((posMs * 100L) / inspection.durationMs).toInt().coerceIn(0, 99)
                } else {
                    -1
                }
                val preview = CaptionWordFormatter.tailWindow(
                    CaptionWordFormatter.formatWords(decodedWords.takeLast(28)),
                    maxChars = 120
                )

                currentState = currentState.copy(
                    status = MediaJobStatus.TRANSCRIBING,
                    processedPositionMs = posMs,
                    etaSeconds = etaSec,
                    decodedWordCount = decodedWords.size,
                    livePreviewText = preview,
                    statusMessage = buildString {
                        append("Captioning ($displayLang)")
                        if (pct >= 0) append(" • $pct%")
                        if (etaSec != null) append(" • ~${formatEta(etaSec)} left")
                    }
                )
                MediaCaptionRepository.updateActiveJob(currentState)

                val now = System.currentTimeMillis()
                if (now - lastNotifyMs >= 900L) {
                    lastNotifyMs = now
                    val notifText = if (etaSec != null) {
                        "$displayLang • ${decodedWords.size} words • ~${formatEta(etaSec)} remaining"
                    } else {
                        "$displayLang • ${decodedWords.size} words generated"
                    }
                    updateNotification(notifText, pct, inspection.displayTitle)
                }
                !cancelRequested.get()
            }

            if (cancelRequested.get()) {
                cancelJob(currentState, decodedWords, inspection.displayTitle, chosenTrack.trackIndex, actualLang, autoDetectLanguage, qualityPreset)
                return
            }

            // 5. Finalize remaining words + TinyPAR formatting
            currentState = currentState.copy(
                status = MediaJobStatus.FINALIZING,
                processedPositionMs = inspection.durationMs,
                etaSeconds = 0L,
                statusMessage = "Finalizing subtitle timing..."
            )
            MediaCaptionRepository.updateActiveJob(currentState)

            val finishRes = TinyAsrNative.finishFileTranscription(fileHandle)
            if (finishRes.ok && finishRes.words.isNotEmpty()) {
                decodedWords.addAll(finishRes.words)
            }

            val projectId = MediaCaptionRepository.newProjectId()
            val nowMs = System.currentTimeMillis()
            val project = MediaCaptionProject(
                id = projectId,
                sourceUriString = uri.toString(),
                title = inspection.displayTitle,
                fileName = inspection.fileName,
                durationMs = inspection.durationMs.coerceAtLeast(
                    ((decodedWords.lastOrNull()?.endSec ?: 0f) * 1000f).toLong()
                ),
                hasVideo = inspection.hasVideo,
                selectedTrackIndex = chosenTrack.trackIndex,
                languageCode = actualLang,
                autoDetectedLanguage = autoDetectLanguage,
                qualityPreset = qualityPreset,
                createdAtMs = nowMs,
                updatedAtMs = nowMs,
                words = decodedWords.toList()
            )
            MediaCaptionRepository.saveProjectSync(applicationContext, project)
            DiagnosticLogRepository.log(
                "Media",
                "Generated ${decodedWords.size} words for ${inspection.fileName} ($actualLang)"
            )

            MediaCaptionRepository.updateActiveJob(
                currentState.copy(
                    status = MediaJobStatus.COMPLETED,
                    processedPositionMs = project.durationMs,
                    decodedWordCount = decodedWords.size,
                    etaSeconds = 0L,
                    statusMessage = "Ready: ${project.cues.size} subtitle cues generated!",
                    completedProjectId = projectId
                )
            )
        } catch (t: Throwable) {
            DiagnosticLogRepository.log("Media", "Media transcription error: ${t.message}", isError = true)
            failJob(currentState, t.message ?: t.javaClass.simpleName)
        } finally {
            if (fileHandle != 0L) TinyAsrNative.destroyFileTranscription(fileHandle)
            if (modelsHandle != 0L) TinyAsrNative.destroyAsrModels(modelsHandle)
            if (wakeLock.isHeld) {
                runCatching { wakeLock.release() }
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun failJob(state: ActiveMediaJobState, message: String) {
        MediaCaptionRepository.updateActiveJob(
            state.copy(
                status = MediaJobStatus.FAILED,
                statusMessage = message,
                errorMessage = message
            )
        )
    }

    private fun cancelJob(
        state: ActiveMediaJobState,
        partialWords: List<AsrWord>,
        title: String,
        trackIndex: Int,
        langCode: String,
        autoLang: Boolean,
        quality: MediaQualityPreset
    ) {
        var savedId: String? = null
        if (partialWords.size >= 10) {
            val nowMs = System.currentTimeMillis()
            val id = MediaCaptionRepository.newProjectId()
            val partialProject = MediaCaptionProject(
                id = id,
                sourceUriString = state.sourceUriString,
                title = "$title (Partial)",
                fileName = state.fileName,
                durationMs = state.durationMs,
                hasVideo = state.hasVideo,
                selectedTrackIndex = trackIndex,
                languageCode = langCode,
                autoDetectedLanguage = autoLang,
                qualityPreset = quality,
                createdAtMs = nowMs,
                updatedAtMs = nowMs,
                words = partialWords.toList()
            )
            MediaCaptionRepository.saveProjectSync(applicationContext, partialProject)
            savedId = id
        }
        MediaCaptionRepository.updateActiveJob(
            state.copy(
                status = MediaJobStatus.CANCELLED,
                statusMessage = if (savedId != null) {
                    "Cancelled — kept ${partialWords.size} partial words"
                } else {
                    "Subtitle generation cancelled"
                },
                completedProjectId = savedId
            )
        )
    }

    private fun promoteToForeground(text: String, progressPercent: Int) {
        val notification = buildNotification(text, progressPercent, "CapsOn Media Captions")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String, progressPercent: Int, title: String = "CapsOn Media Captions") {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(text, progressPercent, title))
    }

    private fun buildNotification(text: String, progressPercent: Int, title: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            30,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, "media")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this,
            31,
            Intent(this, MediaTranscriptionService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_capson_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .apply {
                if (progressPercent in 0..100) {
                    setProgress(100, progressPercent, false)
                } else {
                    setProgress(100, 0, true)
                }
            }
            .addAction(0, "Cancel", cancelIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Media File Captioning",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress while generating offline subtitles for videos and movies"
                }
            )
        }
    }

    private fun formatEta(seconds: Long): String {
        val s = seconds.coerceAtLeast(1L)
        val m = s / 60L
        val remS = s % 60L
        return if (m >= 60L) {
            "${m / 60L}h ${m % 60L}m"
        } else if (m > 0L) {
            "${m}m ${remS}s"
        } else {
            "${remS}s"
        }
    }

    companion object {
        private const val CHANNEL_ID = "capson_media_caption_channel"
        private const val NOTIFICATION_ID = 2002

        const val ACTION_START = "com.capson.app.media.ACTION_START"
        const val ACTION_CANCEL = "com.capson.app.media.ACTION_CANCEL"
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_TRACK_INDEX = "extra_track_index"
        const val EXTRA_AUTO_LANGUAGE = "extra_auto_language"
        const val EXTRA_MANUAL_LANGUAGE = "extra_manual_language"
        const val EXTRA_QUALITY_PRESET = "extra_quality_preset"

        fun start(
            context: Context,
            uri: Uri,
            trackIndex: Int,
            autoDetectLanguage: Boolean,
            manualLanguageCode: String,
            qualityPreset: MediaQualityPreset
        ) {
            val intent = Intent(context, MediaTranscriptionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_URI, uri.toString())
                .putExtra(EXTRA_TRACK_INDEX, trackIndex)
                .putExtra(EXTRA_AUTO_LANGUAGE, autoDetectLanguage)
                .putExtra(EXTRA_MANUAL_LANGUAGE, manualLanguageCode)
                .putExtra(EXTRA_QUALITY_PRESET, qualityPreset.name)
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, MediaTranscriptionService::class.java).setAction(ACTION_CANCEL)
            runCatching { context.startService(intent) }
        }
    }
}
