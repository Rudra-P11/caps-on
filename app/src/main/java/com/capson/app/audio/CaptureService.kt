package com.capson.app.audio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioPlaybackConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.capson.app.MainActivity
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.models.CoreModelAssets
import com.capson.app.nativebridge.TinyAsrNative
import com.capson.app.overlay.CapsOnTileService
import kotlin.concurrent.thread
import kotlin.math.sqrt

class CaptureService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var audioManager: AudioManager

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var playbackCallback: AudioManager.AudioPlaybackCallback? = null
    private var asrEngine: AsrStreamEngine? = null
    private var languageCoordinator: LanguageSessionCoordinator? = null
    private var activeSourceMode = CaptureSourceMode.INTERNAL_PLAYBACK

    @Volatile
    private var workerRunning = false
    private var workerThread: Thread? = null

    @Volatile
    private var externalMatchingPlaybackDetected = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        CaptureRepository.ensureLoaded(this)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_PROJECTION -> {
                promoteToForeground(
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                    "Starting internal audio capture..."
                )
                handleStartProjection(intent)
            }
            ACTION_START_MIC_FALLBACK -> {
                promoteToForeground(
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                    "Starting microphone fallback capture..."
                )
                handleStartMicrophone()
            }
            ACTION_PAUSE -> {
                pauseCaptureOnly()
            }
            ACTION_RESUME -> {
                resumeCapture()
            }
            ACTION_STOP -> {
                stopAllCaptureAndSelf(errorMessage = null)
            }
            else -> {
                promoteToForeground(
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                    "CapsOn Capture"
                )
                stopAllCaptureAndSelf(errorMessage = null)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        teardownWorker()
        languageCoordinator?.destroy()
        languageCoordinator = null
        asrEngine?.stopAndDestroy()
        asrEngine = null
        releaseProjection()
        unregisterPlaybackMonitor()
        if (CaptureRepository.state.value.isRunning) {
            CaptureRepository.setIdle()
        }
        super.onDestroy()
    }

    private fun handleStartProjection(intent: Intent) {
        if (!hasRecordAudioPermission()) {
            stopAllCaptureAndSelf("Audio capture permission (RECORD_AUDIO) is not granted.")
            return
        }

        val settings = CaptureRepository.state.value.settings
        if (!settings.hasAnyPlaybackUsageSelected) {
            stopAllCaptureAndSelf("Enable at least one audio usage (Media, Game, or Other) in Settings.")
            return
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Int.MIN_VALUE)
        val dataIntent = getDataIntent(intent)
        if (resultCode == Int.MIN_VALUE || dataIntent == null) {
            stopAllCaptureAndSelf("Missing MediaProjection consent token.")
            return
        }

        teardownWorker()
        releaseProjection()

        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching {
            projectionManager.getMediaProjection(resultCode, dataIntent)
        }.onFailure { err ->
            DiagnosticLogRepository.log("Capture", "getMediaProjection failed: ${err.message}", isError = true)
        }.getOrNull()

        if (projection == null) {
            stopAllCaptureAndSelf(
                errorMessage = "Screen cast session could not start on this device. Retry Live Cast or switch to Speaker Mic.",
                castBlockedBySystem = true
            )
            return
        }

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    stopAllCaptureAndSelf("Capture session ended by system or user.")
                }
            }
        }
        projection.registerCallback(callback, mainHandler)
        mediaProjection = projection
        projectionCallback = callback
        activeSourceMode = CaptureSourceMode.INTERNAL_PLAYBACK
        DiagnosticLogRepository.log("Capture", "Internal audio capture started (MediaProjection active)")

        registerPlaybackMonitor()
        ensureLanguageCoordinatorStarted()
        startCaptureWorker()
        updateNotification(CaptureStatus.CAPTURING)
    }

    private fun handleStartMicrophone() {
        if (!hasRecordAudioPermission()) {
            stopAllCaptureAndSelf("Microphone permission (RECORD_AUDIO) is not granted.")
            return
        }
        teardownWorker()
        releaseProjection()
        unregisterPlaybackMonitor()
        activeSourceMode = CaptureSourceMode.MICROPHONE_FALLBACK
        DiagnosticLogRepository.log("Capture", "Microphone fallback capture started")
        ensureLanguageCoordinatorStarted()
        startCaptureWorker()
        updateNotification(CaptureStatus.CAPTURING)
    }

    private fun pauseCaptureOnly() {
        teardownWorker()
        asrEngine?.pauseAndFlush()
        val hasProjection = mediaProjection != null
        if (!hasProjection && activeSourceMode == CaptureSourceMode.INTERNAL_PLAYBACK) {
            stopAllCaptureAndSelf(null)
            return
        }
        DiagnosticLogRepository.log("Capture", "Capture paused (projectionKept=$hasProjection)")
        CaptureRepository.setPaused(hasProjection, activeSourceMode)
        updateNotification(CaptureStatus.PAUSED)
    }

    private fun resumeCapture() {
        if (activeSourceMode == CaptureSourceMode.MICROPHONE_FALLBACK) {
            if (!hasRecordAudioPermission()) {
                stopAllCaptureAndSelf("RECORD_AUDIO permission revoked.")
                return
            }
            promoteToForeground(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                "Resuming microphone fallback..."
            )
            ensureLanguageCoordinatorStarted()
            languageCoordinator?.reapplyOnResume()
            startCaptureWorker()
            updateNotification(CaptureStatus.CAPTURING)
            return
        }

        if (mediaProjection == null) {
            // Android 14+ tokens are single-use; request fresh consent instead of reusing expired tokens.
            CaptureRepository.setIdle()
            MediaProjectionConsentActivity.launch(this)
            stopSelf()
            return
        }

        promoteToForeground(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            "Resuming internal audio capture..."
        )
        ensureLanguageCoordinatorStarted()
        languageCoordinator?.reapplyOnResume()
        startCaptureWorker()
        updateNotification(CaptureStatus.CAPTURING)
    }

    private fun ensureLanguageCoordinatorStarted() {
        if (asrEngine == null) {
            asrEngine = AsrStreamEngine(applicationContext).also { engine ->
                engine.start()
                CaptureRepository.onSaveTranscriptRequested = { engine.saveTranscriptSnapshotNow() }
            }
        }
        if (languageCoordinator == null) {
            languageCoordinator = LanguageSessionCoordinator(
                context = applicationContext,
                onModelReadyForAsr = { tzfFile, languageCode ->
                    asrEngine?.activateModel(tzfFile, languageCode)
                },
                onModelDeleted = { packFileName ->
                    asrEngine?.unloadPack(packFileName)
                }
            ).also { it.start() }
        }
    }

    private fun stopAllCaptureAndSelf(
        errorMessage: String?,
        castBlockedBySystem: Boolean = false
    ) {
        if (errorMessage != null) {
            DiagnosticLogRepository.log("Capture", "Capture stopped with error: $errorMessage", isError = true)
        } else {
            DiagnosticLogRepository.log("Capture", "Capture stopped cleanly")
        }
        CaptureRepository.onSaveTranscriptRequested = null
        teardownWorker()
        languageCoordinator?.destroy()
        languageCoordinator = null
        asrEngine?.stopAndDestroy()
        asrEngine = null
        releaseProjection()
        unregisterPlaybackMonitor()
        CaptureRepository.setIdle(errorMessage, castBlockedBySystem)
        CapsOnTileService.requestRefresh(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @SuppressLint("MissingPermission")
    private fun startCaptureWorker() {
        if (workerRunning) return
        workerRunning = true

        workerThread = thread(start = true, name = "CapsOn-AudioCapture") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)

            val vadHandle = runCatching {
                val paths = CoreModelAssets.ensureExtracted(applicationContext)
                TinyAsrNative.createVadSession(paths.vadFile.absolutePath)
            }.getOrDefault(0L)

            val audioSetup = createAudioRecord()
            if (audioSetup == null) {
                if (vadHandle != 0L) TinyAsrNative.destroyVadSession(vadHandle)
                workerRunning = false
                mainHandler.post {
                    stopAllCaptureAndSelf("Unable to initialize AudioRecord on this device.")
                }
                return@thread
            }

            val (audioRecord, sampleRateHz, channels) = audioSetup
            AsrPreferencesRepository.ensureLoaded(applicationContext)
            val resampler = AudioResampler16k(sampleRateHz, channels)
            val gainProcessor = SoftVoiceGainProcessor()
            val readShortBuffer = ShortArray(
                ((sampleRateHz / 50) * channels).coerceAtLeast(1024)
            )
            val vadAccum = FloatArray(TinyAsrNative.VAD_CHUNK_SAMPLES)
            var vadAccumPos = 0

            var lastTelemetryMs = 0L
            var lastVadProb = 0f
            var totalSamples16k = CaptureRepository.state.value.totalSamples16k
            var zeroWhilePlayingMs = 0L
            var lastFrameTimeMs = System.currentTimeMillis()
            var smoothedRms = 0f
            var lastNotifiedBlocked = false

            try {
                audioRecord.startRecording()
                if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    mainHandler.post {
                        stopAllCaptureAndSelf("AudioRecord failed to enter recording state.")
                    }
                    return@thread
                }

                while (workerRunning) {
                    val readCount = audioRecord.read(
                        readShortBuffer,
                        0,
                        readShortBuffer.size,
                        AudioRecord.READ_BLOCKING
                    )
                    if (readCount <= 0) {
                        if (readCount < 0) break
                        continue
                    }

                    val nowMs = System.currentTimeMillis()
                    val dtMs = (nowMs - lastFrameTimeMs).coerceIn(0L, 500L)
                    lastFrameTimeMs = nowMs

                    val rawSamples16k = resampler.processPcm16(readShortBuffer, readCount)
                    if (rawSamples16k.isEmpty()) continue

                    var rawPeak = 0f
                    for (s in rawSamples16k) {
                        val absS = if (s < 0f) -s else s
                        if (absS > rawPeak) rawPeak = absS
                    }

                    val sensitivity = AsrPreferencesRepository.settings.value.voiceSensitivity
                    val samples16k = gainProcessor.processChunked(rawSamples16k, sensitivity)

                    CaptureRepository.ringBuffer16k.append(samples16k)
                    asrEngine?.enqueueLiveAudio(samples16k)
                    totalSamples16k += samples16k.size.toLong()

                    var sumSq = 0.0
                    for (s in samples16k) {
                        sumSq += (s * s).toDouble()

                        vadAccum[vadAccumPos++] = s
                        if (vadAccumPos == TinyAsrNative.VAD_CHUNK_SAMPLES) {
                            if (vadHandle != 0L) {
                                val prob = TinyAsrNative.processVadChunk(vadHandle, vadAccum)
                                if (prob >= 0f) {
                                    lastVadProb = prob
                                }
                            }
                            vadAccumPos = 0
                        }
                    }

                    val chunkRms = sqrt((sumSq / samples16k.size).toFloat()).coerceIn(0f, 1f)
                    smoothedRms = (smoothedRms * 0.65f) + (chunkRms * 0.35f)
                    val nonSilent = rawPeak >= 1e-4f
                    languageCoordinator?.onSpeechAudioChunk(lastVadProb, samples16k.size)

                    val isDeviceMediaActive =
                        activeSourceMode == CaptureSourceMode.INTERNAL_PLAYBACK &&
                            (externalMatchingPlaybackDetected || audioManager.isMusicActive)

                    if (nonSilent || !isDeviceMediaActive) {
                        zeroWhilePlayingMs = 0L
                    } else {
                        zeroWhilePlayingMs += dtMs
                    }

                    val blockedSuspected =
                        activeSourceMode == CaptureSourceMode.INTERNAL_PLAYBACK &&
                            zeroWhilePlayingMs >= BLOCKED_SILENCE_THRESHOLD_MS

                    if (blockedSuspected != lastNotifiedBlocked) {
                        lastNotifiedBlocked = blockedSuspected
                        DiagnosticLogRepository.log(
                            "Capture",
                            if (blockedSuspected) "Playback silence detected (DRM or blocked app)" else "Audio signal resumed",
                            isError = blockedSuspected
                        )
                        mainHandler.post {
                            if (workerRunning) {
                                updateNotification(
                                    if (blockedSuspected) CaptureStatus.BLOCKED_OR_SILENT else CaptureStatus.CAPTURING
                                )
                            }
                        }
                    }

                    if (nowMs - lastTelemetryMs >= 100L) {
                        lastTelemetryMs = nowMs
                        CaptureRepository.updateTelemetry(
                            sourceMode = activeSourceMode,
                            hasMediaProjection = mediaProjection != null,
                            sampleRateHz = sampleRateHz,
                            channels = channels,
                            rmsLevel = smoothedRms,
                            vadSpeechProb = lastVadProb,
                            nonSilent = nonSilent,
                            blockedSuspected = blockedSuspected,
                            totalSamples16k = totalSamples16k,
                            bufferedSeconds = CaptureRepository.ringBuffer16k.bufferedSeconds()
                        )
                    }
                }
            } catch (_: Throwable) {
                if (workerRunning) {
                    mainHandler.post {
                        stopAllCaptureAndSelf("Audio capture stream interrupted.")
                    }
                }
            } finally {
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
                if (vadHandle != 0L) {
                    TinyAsrNative.destroyVadSession(vadHandle)
                }
            }
        }
    }

    private data class AudioRecordSetup(
        val record: AudioRecord,
        val sampleRateHz: Int,
        val channels: Int
    )

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(): AudioRecordSetup? {
        val rates = if (activeSourceMode == CaptureSourceMode.MICROPHONE_FALLBACK) {
            intArrayOf(16_000, 48_000, 44_100)
        } else {
            intArrayOf(48_000, 44_100)
        }
        val channelConfigs = listOf(
            AudioFormat.CHANNEL_IN_MONO to 1,
            AudioFormat.CHANNEL_IN_STEREO to 2
        )

        for (rate in rates) {
            for ((mask, count) in channelConfigs) {
                val minBytes = AudioRecord.getMinBufferSize(
                    rate,
                    mask,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBytes <= 0) continue

                val bufferBytes = (minBytes * 2).coerceAtLeast((rate / 25) * count * 2)
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(mask)
                    .build()

                val builder = AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)

                if (activeSourceMode == CaptureSourceMode.INTERNAL_PLAYBACK) {
                    val projection = mediaProjection ?: return null
                    val settings = CaptureRepository.state.value.settings
                    val configBuilder = AudioPlaybackCaptureConfiguration.Builder(projection)
                    if (settings.captureMediaUsage) {
                        configBuilder.addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    }
                    if (settings.captureGameUsage) {
                        configBuilder.addMatchingUsage(AudioAttributes.USAGE_GAME)
                    }
                    if (settings.captureUnknownUsage) {
                        configBuilder.addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    }
                    builder.setAudioPlaybackCaptureConfig(configBuilder.build())
                } else {
                    builder.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                }

                val record = runCatching { builder.build() }.getOrNull()
                if (record != null && record.state == AudioRecord.STATE_INITIALIZED) {
                    return AudioRecordSetup(record, rate, count)
                }
                record?.release()
            }
        }
        return null
    }

    private fun teardownWorker() {
        workerRunning = false
        workerThread?.let { t ->
            runCatching { t.join(700L) }
        }
        workerThread = null
    }

    private fun releaseProjection() {
        val cb = projectionCallback
        val proj = mediaProjection
        if (proj != null && cb != null) {
            runCatching { proj.unregisterCallback(cb) }
        }
        runCatching { proj?.stop() }
        projectionCallback = null
        mediaProjection = null
    }

    private fun registerPlaybackMonitor() {
        if (playbackCallback != null) return
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                refreshExternalPlaybackFlag(configs)
            }
        }
        playbackCallback = cb
        audioManager.registerAudioPlaybackCallback(cb, mainHandler)
        refreshExternalPlaybackFlag(audioManager.activePlaybackConfigurations)
    }

    private fun unregisterPlaybackMonitor() {
        playbackCallback?.let { cb ->
            runCatching { audioManager.unregisterAudioPlaybackCallback(cb) }
        }
        playbackCallback = null
        externalMatchingPlaybackDetected = false
    }

    private fun refreshExternalPlaybackFlag(configs: List<AudioPlaybackConfiguration>?) {
        val settings = CaptureRepository.state.value.settings
        externalMatchingPlaybackDetected = configs.orEmpty().any { cfg ->
            when (cfg.audioAttributes.usage) {
                AudioAttributes.USAGE_MEDIA -> settings.captureMediaUsage
                AudioAttributes.USAGE_GAME -> settings.captureGameUsage
                AudioAttributes.USAGE_UNKNOWN -> settings.captureUnknownUsage
                else -> false
            }
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun promoteToForeground(serviceType: Int, message: String) {
        val notification = buildNotification(CaptureStatus.CAPTURING, message)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, serviceType)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            serviceType == ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        ) {
            startForeground(NOTIFICATION_ID, notification, serviceType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "CapsOn Audio Capture",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Runs on-device internal audio capture for live captions."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(status: CaptureStatus) {
        val text = when (status) {
            CaptureStatus.PAUSED -> "Paused • Capture permission ready (tap Resume)"
            CaptureStatus.BLOCKED_OR_SILENT -> "Active playback appears blocked by app/DRM"
            else -> if (activeSourceMode == CaptureSourceMode.MICROPHONE_FALLBACK) {
                "Listening via microphone fallback (100% local)"
            } else {
                "Capturing internal device audio (100% local)"
            }
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(status, text))
        CapsOnTileService.requestRefresh(this)
    }

    private fun buildNotification(status: CaptureStatus, message: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            200,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseOrResumeAction = if (status == CaptureStatus.PAUSED) {
            PendingIntent.getService(
                this,
                201,
                Intent(this, CaptureService::class.java).setAction(ACTION_RESUME),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ) to "Resume"
        } else {
            PendingIntent.getService(
                this,
                202,
                Intent(this, CaptureService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ) to "Pause"
        }
        val stopIntent = PendingIntent.getService(
            this,
            203,
            Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("CapsOn Audio Capture")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, pauseOrResumeAction.second, pauseOrResumeAction.first)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun getDataIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA_INTENT)
        }

    companion object {
        private const val CHANNEL_ID = "capson_capture_channel"
        private const val NOTIFICATION_ID = 2002
        private const val BLOCKED_SILENCE_THRESHOLD_MS = 2_000L

        private const val ACTION_START_PROJECTION = "com.capson.app.audio.ACTION_START_PROJECTION"
        private const val ACTION_START_MIC_FALLBACK = "com.capson.app.audio.ACTION_START_MIC_FALLBACK"
        const val ACTION_PAUSE = "com.capson.app.audio.ACTION_PAUSE"
        const val ACTION_RESUME = "com.capson.app.audio.ACTION_RESUME"
        const val ACTION_STOP = "com.capson.app.audio.ACTION_STOP"

        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_DATA_INTENT = "extra_data_intent"

        fun startRequestedMode(context: Context) {
            CaptureRepository.ensureLoaded(context)
            val hasAudioPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasAudioPerm) {
                CaptureRepository.setIdle("Audio capture permission (RECORD_AUDIO) is required first.")
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                return
            }
            val state = CaptureRepository.state.value
            if (state.status == CaptureStatus.PAUSED) {
                resume(context)
                return
            }
            if (state.settings.microphoneFallbackEnabled) {
                startMicrophoneFallback(context)
            } else {
                MediaProjectionConsentActivity.launch(context)
            }
        }

        fun startWithProjection(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, CaptureService::class.java)
                .setAction(ACTION_START_PROJECTION)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA_INTENT, data)
            context.startForegroundService(intent)
        }

        fun startMicrophoneFallback(context: Context) {
            val intent = Intent(context, CaptureService::class.java)
                .setAction(ACTION_START_MIC_FALLBACK)
            context.startForegroundService(intent)
        }

        fun pause(context: Context) {
            val intent = Intent(context, CaptureService::class.java).setAction(ACTION_PAUSE)
            context.startService(intent)
        }

        fun resume(context: Context) {
            val intent = Intent(context, CaptureService::class.java).setAction(ACTION_RESUME)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CaptureService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
