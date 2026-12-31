package com.capson.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.capson.app.BuildConfig
import com.capson.app.audio.CaptureRepository
import com.capson.app.audio.CaptionWordFormatter
import com.capson.app.audio.CaptureService
import com.capson.app.audio.CaptureSourceMode
import com.capson.app.audio.CaptureState
import com.capson.app.audio.CaptureStatus
import com.capson.app.audio.LanguagePhase
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.DeviceCompatibility
import com.capson.app.models.DeviceCompatibilitySnapshot
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.models.ModelManagerState
import com.capson.app.nativebridge.CoreAssetSelfTestResult
import com.capson.app.nativebridge.EngineInfo
import com.capson.app.nativebridge.TinyAsrNative
import com.capson.app.overlay.OverlayRepository
import com.capson.app.overlay.OverlayService
import com.capson.app.overlay.OverlayState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun HomeScreen(
    preferredPacks: Set<String>,
    onOpenLanguagePrompt: () -> Unit,
    onOpenPermissionPopup: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        OverlayRepository.ensureLoaded(context)
        CaptureRepository.ensureLoaded(context)
        ModelDownloadManager.ensureInitialized(context)
    }

    val overlayState by OverlayRepository.state.collectAsStateWithLifecycle()
    val captureState by CaptureRepository.state.collectAsStateWithLifecycle()
    val modelState by ModelDownloadManager.state.collectAsStateWithLifecycle()

    var showLanguageSelector by remember { mutableStateOf(false) }
    var deviceSnapshot by remember { mutableStateOf(DeviceCompatibility.inspect(context)) }
    val engineInfoResult = remember { TinyAsrNative.getEngineInfo() }
    var isTestingEngine by remember { mutableStateOf(false) }
    var selfTestResult by remember { mutableStateOf<CoreAssetSelfTestResult?>(null) }
    var selfTestError by remember { mutableStateOf<String?>(null) }
    var extractedFreshly by remember { mutableStateOf<Boolean?>(null) }

    val recordAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        deviceSnapshot = DeviceCompatibility.inspect(context)
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        deviceSnapshot = DeviceCompatibility.inspect(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                deviceSnapshot = DeviceCompatibility.inspect(context)
                ModelDownloadManager.refreshInstalledState(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showLanguageSelector) {
        LanguageSelectorDialog(
            autoDetectEnabled = modelState.autoLanguageDetect,
            currentLanguageCode = modelState.manualLanguageCode,
            installedPackFileNames = modelState.installedFileNames,
            activeDownloads = modelState.downloads,
            onSelectAutoDetect = { CaptureRepository.enableAutoDetectAndApply(context) },
            onSelectManualLanguage = { code -> CaptureRepository.setManualLanguageAndApply(context, code) },
            onDownloadPackForLanguage = { code, pack ->
                CaptureRepository.setManualLanguageAndApply(context, code)
                ModelDownloadManager.startDownload(context, pack)
            },
            onPauseDownload = { pack -> ModelDownloadManager.pauseOrCancelDownload(context, pack.fileName) },
            onDeletePack = { pack -> ModelDownloadManager.deletePackOrPartial(context, pack) },
            onDismiss = { showLanguageSelector = false }
        )
    }

    fun runSelfTest() {
        if (isTestingEngine) return
        isTestingEngine = true
        selfTestError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val paths = CoreModelAssets.ensureExtracted(context)
                    val result = TinyAsrNative.verifyCoreAssets(
                        vadPath = paths.vadFile.absolutePath,
                        lidPath = paths.lidFile.absolutePath,
                        paraPath = paths.paraFile.absolutePath
                    )
                    Pair(paths.extractedFreshly, result)
                }
            }
            outcome.onSuccess { (fresh, res) ->
                extractedFreshly = fresh
                selfTestResult = res
                if (!res.ok) {
                    selfTestError = res.errorMessage ?: "Native verification failed"
                }
            }.onFailure { err ->
                selfTestError = err.message ?: err.javaClass.simpleName
            }
            isTestingEngine = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "CapsOn",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = "Milestone ${BuildConfig.MILESTONE_NUMBER} • v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Offline on-device live captions powered by TinyASR & TinyLID. " +
                            "Milestones 5 & 6 add real-time streaming speech recognition with buffer backfill, " +
                            "1-tap language model downloads, and full subtitle & floating button customization.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        item {
            AudioCaptureCard(
                captureState = captureState,
                modelState = modelState,
                deviceSnapshot = deviceSnapshot,
                onRequestAudioPermission = {
                    recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onStartCapture = { CaptureService.startRequestedMode(context) },
                onPauseCapture = { CaptureService.pause(context) },
                onResumeCapture = { CaptureService.resume(context) },
                onStopCapture = { CaptureService.stop(context) },
                onOpenLanguageSelector = { showLanguageSelector = true },
                onRedetectLanguage = { CaptureRepository.enableAutoDetectAndApply(context) }
            )
        }

        item {
            OverlayControlCard(
                overlayState = overlayState,
                deviceSnapshot = deviceSnapshot,
                onGrantOverlay = { DeviceCompatibility.openOverlaySettings(context) },
                onStartOverlay = { OverlayService.start(context) },
                onStopOverlay = { OverlayService.stop(context) },
                onToggleCaptions = { OverlayRepository.toggleCaptionVisible() },
                onToggleReposition = { OverlayRepository.toggleRepositionMode() },
                onTogglePreviewText = {
                    OverlayRepository.setPreviewTextVisible(
                        context,
                        !overlayState.isPreviewTextVisible
                    )
                },
                onToggleBubbleVisible = {
                    OverlayRepository.setBubbleVisible(!overlayState.isBubbleVisible)
                },
                onResetPositions = { OverlayRepository.resetPositions(context) }
            )
        }

        item {
            PermissionsOnboardingCard(
                deviceSnapshot = deviceSnapshot,
                preferredPacksCount = preferredPacks.size,
                onOpenPermissionPopup = onOpenPermissionPopup,
                onRequestOverlay = { DeviceCompatibility.openOverlaySettings(context) },
                onRequestRecordAudio = {
                    recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onRequestNotifications = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onRequestBatteryPopup = { DeviceCompatibility.requestIgnoreBatteryOptimizations(context) },
                onOpenAppBatteryDetails = { DeviceCompatibility.openAppDetailsSettings(context) },
                onOpenLanguagePrompt = onOpenLanguagePrompt
            )
        }

        item {
            NativeEngineCard(
                engineInfoResult = engineInfoResult,
                isTesting = isTestingEngine,
                extractedFreshly = extractedFreshly,
                selfTestResult = selfTestResult,
                selfTestError = selfTestError,
                onRunSelfTest = ::runSelfTest
            )
        }

        item {
            Text(
                text = "Implementation Roadmap",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(MilestoneRegistry.milestones, key = { it.number }) { item ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (item.isComplete) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (item.isComplete) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "M${item.number}: ${item.title}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun AudioCaptureCard(
    captureState: CaptureState,
    modelState: ModelManagerState,
    deviceSnapshot: DeviceCompatibilitySnapshot,
    onRequestAudioPermission: () -> Unit,
    onStartCapture: () -> Unit,
    onPauseCapture: () -> Unit,
    onResumeCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onOpenLanguageSelector: () -> Unit,
    onRedetectLanguage: () -> Unit
) {
    val langState = captureState.languageState
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (captureState.isBlockedOrDrmSuspected) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = if (captureState.isBlockedOrDrmSuspected) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Audio Capture & Language ID",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = captureState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = if (captureState.isBlockedOrDrmSuspected) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )

            Spacer(modifier = Modifier.height(8.dp))
            StatusRow(
                label = "Language Mode",
                value = if (modelState.autoLanguageDetect) {
                    "Auto-detect (TinyLID)"
                } else {
                    "Manual: ${MilestoneRegistry.displayNameForLanguage(modelState.manualLanguageCode)}"
                }
            )
            StatusRow(
                label = "Installed Packs",
                value = "${modelState.installedPacks.size} downloaded (${formatMb(modelState.installedPacksBytes)})"
            )

            val activeDownload = modelState.downloads.values.firstOrNull {
                it.stage == com.capson.app.models.DownloadStage.DOWNLOADING ||
                    it.stage == com.capson.app.models.DownloadStage.QUEUED ||
                    it.stage == com.capson.app.models.DownloadStage.DECOMPRESSING ||
                    it.stage == com.capson.app.models.DownloadStage.VERIFYING
            }
            if (activeDownload != null && !captureState.isRunning) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when (activeDownload.stage) {
                        com.capson.app.models.DownloadStage.QUEUED ->
                            "Preparing ${activeDownload.packFileName}..."
                        com.capson.app.models.DownloadStage.DOWNLOADING ->
                            "Downloading ${activeDownload.packFileName}: ${(activeDownload.progressFraction * 100).toInt()}%"
                        com.capson.app.models.DownloadStage.DECOMPRESSING ->
                            "Unpacking ${activeDownload.packFileName}..."
                        com.capson.app.models.DownloadStage.VERIFYING ->
                            "Verifying ${activeDownload.packFileName}..."
                        else -> activeDownload.packFileName
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (activeDownload.stage == com.capson.app.models.DownloadStage.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { activeDownload.progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            if (captureState.isRunning) {
                Spacer(modifier = Modifier.height(6.dp))
                val sourceLabel = if (captureState.activeSourceMode == CaptureSourceMode.MICROPHONE_FALLBACK) {
                    "Microphone fallback"
                } else {
                    "Internal playback (MediaProjection)"
                }
                StatusRow("Source", sourceLabel)
                StatusRow(
                    "Stream Format",
                    "${captureState.inputSampleRateHz} Hz (${captureState.inputChannels} ch) → 16000 Hz mono f32"
                )
                StatusRow(
                    "15s Ring Buffer",
                    String.format(Locale.US, "%.1f / 15.0 s cached in RAM", captureState.bufferedSeconds)
                )

                StatusRow(
                    label = "Detected Language",
                    value = langState.statusDetail,
                    isPositive = when (langState.phase) {
                        LanguagePhase.MODEL_READY -> true
                        LanguagePhase.MODEL_MISSING -> false
                        else -> null
                    }
                )

                if (langState.topCandidates.isNotEmpty()) {
                    val topStr = langState.topCandidates.joinToString(" • ") {
                        "${MilestoneRegistry.displayNameForLanguage(it.lang)} ${(it.probability * 100).toInt()}%"
                    }
                    StatusRow("TinyLID Top Match", topStr)
                }

                if (langState.phase == LanguagePhase.DOWNLOADING_MODEL) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { langState.downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val cap = captureState.captionState
                if (cap.isEngineLoadingModel || cap.isBackfillingBuffer || cap.hasAnyCaptionText || cap.asrError != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = when {
                                    cap.isEngineLoadingModel -> "Loading TinyASR model..."
                                    cap.isBackfillingBuffer -> "Transcribing buffered audio..."
                                    cap.activeAsrLanguage != null -> {
                                        val rtfNote = if (cap.lastPushRtf > 0f) {
                                            String.format(Locale.US, " • %.2fx RT", cap.lastPushRtf)
                                        } else {
                                            ""
                                        }
                                        "Live Captions (${MilestoneRegistry.displayNameForLanguage(cap.activeAsrLanguage)}$rtfNote • ${cap.partialEventCount} live / ${cap.commitEventCount} final)"
                                    }
                                    else -> "Live Captions"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            if (cap.hasAnyCaptionText) {
                                val provisional = listOf(cap.partialOpenText, cap.partialTailText)
                                    .filter { it.isNotEmpty() }
                                    .joinToString(" ")
                                val committedBudget = (135 - provisional.length - 1).coerceAtLeast(24)
                                val trimmedCommitted = if (cap.committedTailText.isNotEmpty()) {
                                    CaptionWordFormatter.tailWindow(cap.committedTailText, maxChars = committedBudget)
                                } else {
                                    ""
                                }
                                Text(
                                    text = buildAnnotatedString {
                                        if (trimmedCommitted.isNotEmpty()) {
                                            append(trimmedCommitted)
                                        }
                                        if (provisional.isNotEmpty()) {
                                            if (trimmedCommitted.isNotEmpty()) append(" ")
                                            withStyle(
                                                SpanStyle(
                                                    fontStyle = FontStyle.Italic,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            ) {
                                                append(provisional)
                                            }
                                        }
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 3
                                )
                            } else if (cap.asrError != null) {
                                Text(
                                    text = cap.asrError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Audio Level (RMS)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinearProgressIndicator(
                    progress = { (captureState.rmsLevel * 4f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )

                Text(
                    text = "Silero VAD Speech Probability: ${(captureState.vadSpeechProb * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinearProgressIndicator(
                    progress = { captureState.vadSpeechProb.coerceIn(0f, 1f) },
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
            }

            if (captureState.isBlockedOrDrmSuspected) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "The active player appears to restrict internal capture or use DRM (Android is returning silent PCM). " +
                        "You can optionally enable Microphone Fallback in Settings if audio is playing aloud over speakers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }

            captureState.lastError?.let { err ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!deviceSnapshot.hasRecordAudioPermission) {
                    Button(onClick = onRequestAudioPermission) {
                        Text("Grant Audio Permission")
                    }
                } else {
                    when (captureState.status) {
                        CaptureStatus.IDLE, CaptureStatus.ERROR -> {
                            Button(onClick = onStartCapture) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (captureState.settings.microphoneFallbackEnabled) {
                                        "Start Mic Fallback"
                                    } else {
                                        "Start Audio Capture"
                                    }
                                )
                            }
                        }
                        CaptureStatus.REQUESTING_CONSENT -> {
                            Button(onClick = {}, enabled = false) {
                                Text("Waiting for Consent...")
                            }
                        }
                        CaptureStatus.CAPTURING, CaptureStatus.BLOCKED_OR_SILENT -> {
                            OutlinedButton(onClick = onPauseCapture) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pause")
                            }
                            Button(
                                onClick = onStopCapture,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Stop")
                            }
                        }
                        CaptureStatus.PAUSED -> {
                            Button(onClick = onResumeCapture) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Resume")
                            }
                            OutlinedButton(onClick = onStopCapture) {
                                Text("Stop")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenLanguageSelector) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Select Language / Model")
                }
                if (captureState.isRunning) {
                    OutlinedButton(onClick = onRedetectLanguage) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Re-detect")
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverlayControlCard(
    overlayState: OverlayState,
    deviceSnapshot: DeviceCompatibilitySnapshot,
    onGrantOverlay: () -> Unit,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onToggleCaptions: () -> Unit,
    onToggleReposition: () -> Unit,
    onTogglePreviewText: () -> Unit,
    onToggleBubbleVisible: () -> Unit,
    onResetPositions: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Floating Button & Subtitle Overlay",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when {
                    !deviceSnapshot.canStartOverlay ->
                        "Grant Display over other apps first to launch the floating bubble and subtitle box."
                    !overlayState.isOverlayServiceRunning ->
                        "Start the overlay bubble so you can launch/pause audio capture directly inside any video app."
                    overlayState.isRepositionMode ->
                        "Reposition mode unlocked: drag the subtitle box over any app, then tap Lock."
                    overlayState.isCaptionVisible ->
                        "Overlay running (locked pass-through mode)."
                    else ->
                        "Floating button active (caption overlay temporarily hidden)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            overlayState.lastError?.let { errorText ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!deviceSnapshot.canStartOverlay) {
                    Button(onClick = onGrantOverlay) {
                        Text("Grant Overlay Permission")
                    }
                } else if (!overlayState.isOverlayServiceRunning) {
                    Button(onClick = onStartOverlay) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Floating Overlay")
                    }
                } else {
                    Button(
                        onClick = onStopOverlay,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop Overlay")
                    }
                }

                OutlinedButton(onClick = onResetPositions) {
                    Text("Reset Positions")
                }
            }

            if (overlayState.isOverlayServiceRunning) {
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = overlayState.isCaptionVisible,
                        onClick = onToggleCaptions,
                        leadingIcon = {
                            Icon(
                                imageVector = if (overlayState.isCaptionVisible) {
                                    Icons.Rounded.Visibility
                                } else {
                                    Icons.Rounded.VisibilityOff
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(if (overlayState.isCaptionVisible) "Captions Visible" else "Captions Hidden")
                        }
                    )
                    FilterChip(
                        selected = overlayState.isRepositionMode,
                        onClick = onToggleReposition,
                        leadingIcon = {
                            Icon(
                                imageVector = if (overlayState.isRepositionMode) {
                                    Icons.Rounded.LockOpen
                                } else {
                                    Icons.Rounded.Lock
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(if (overlayState.isRepositionMode) "Position Unlocked" else "Position Locked")
                        }
                    )
                    FilterChip(
                        selected = overlayState.isPreviewTextVisible,
                        onClick = onTogglePreviewText,
                        label = {
                            Text(if (overlayState.isPreviewTextVisible) "Preview Text On" else "Preview Text Off")
                        }
                    )
                    FilterChip(
                        selected = overlayState.isBubbleVisible,
                        onClick = onToggleBubbleVisible,
                        label = {
                            Text(if (overlayState.isBubbleVisible) "Bubble Shown" else "Restore Bubble")
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionsOnboardingCard(
    deviceSnapshot: DeviceCompatibilitySnapshot,
    preferredPacksCount: Int,
    onOpenPermissionPopup: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestRecordAudio: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryPopup: () -> Unit,
    onOpenAppBatteryDetails: () -> Unit,
    onOpenLanguagePrompt: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Permissions & Device Setup",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = onOpenPermissionPopup) {
                    Text("Setup Popup")
                }
            }
            StatusRow(
                label = "Device",
                value = "${deviceSnapshot.manufacturer} ${deviceSnapshot.model} (Android ${deviceSnapshot.androidRelease}, API ${deviceSnapshot.sdkInt})"
            )
            StatusRow(
                label = "CPU ABI",
                value = if (deviceSnapshot.supportsArm64) {
                    "arm64-v8a supported"
                } else {
                    "Unsupported (${deviceSnapshot.supportedAbis.joinToString()})"
                },
                isPositive = deviceSnapshot.supportsArm64
            )

            Spacer(modifier = Modifier.height(6.dp))
            PermissionActionRow(
                title = "Display over other apps",
                subtitle = "Required for floating CC button & subtitle overlay",
                granted = deviceSnapshot.hasOverlayPermission,
                actionLabel = "Grant",
                onAction = onRequestOverlay
            )
            PermissionActionRow(
                title = "Audio capture permission",
                subtitle = "Required by Android for internal playback capture",
                granted = deviceSnapshot.hasRecordAudioPermission,
                actionLabel = "Grant",
                onAction = onRequestRecordAudio
            )
            if (deviceSnapshot.requiresNotificationRuntimePermission) {
                PermissionActionRow(
                    title = "Notifications (Android 13+)",
                    subtitle = "Shows persistent capture & overlay controls",
                    granted = deviceSnapshot.hasNotificationPermission,
                    actionLabel = "Grant",
                    onAction = onRequestNotifications
                )
            } else {
                StatusRow(
                    label = "Notifications",
                    value = "Active automatically on Android ${deviceSnapshot.androidRelease}",
                    isPositive = true
                )
            }

            StatusRow(
                label = "Battery Exemption",
                value = if (deviceSnapshot.isIgnoringBatteryOptimizations) "Unrestricted" else "Optimized (recommended: Unrestricted)",
                isPositive = deviceSnapshot.isIgnoringBatteryOptimizations
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!deviceSnapshot.isIgnoringBatteryOptimizations) {
                    OutlinedButton(onClick = onRequestBatteryPopup) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryChargingFull,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Allow Background")
                    }
                }
                OutlinedButton(onClick = onOpenAppBatteryDetails) {
                    Text("App Battery Info")
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(onClick = onOpenLanguagePrompt) {
                Text(
                    if (preferredPacksCount == 0) "Pick Starter Languages" else "Starter Languages ($preferredPacksCount)"
                )
            }
        }
    }
}

@Composable
private fun PermissionActionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted) {
            Text(
                text = "Granted",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.SemiBold
            )
        } else {
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun NativeEngineCard(
    engineInfoResult: Result<EngineInfo>,
    isTesting: Boolean,
    extractedFreshly: Boolean?,
    selfTestResult: CoreAssetSelfTestResult?,
    selfTestError: String?,
    onRunSelfTest: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Native TinyASR & TinyLID Engine",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            engineInfoResult.onSuccess { info ->
                StatusRow("JNI Library", "Loaded (libtinyasr_jni.so • ${info.nativeArch})", isPositive = true)
                StatusRow("TinyASR API Version", "v${info.tinyasrApiVersion} (${info.expectedSampleRate} Hz PCM f32)")
            }.onFailure { err ->
                StatusRow("JNI Library", "Failed: ${err.message}", isPositive = false)
            }

            if (selfTestResult != null && selfTestResult.ok) {
                Spacer(modifier = Modifier.height(6.dp))
                StatusRow(
                    "Core Models Verified",
                    "TinyLID (${selfTestResult.lidLanguagesCount} classes, VAD=${selfTestResult.lidHasVad}), " +
                        "TinyPAR TPAR4 (${selfTestResult.paraBytes / 1024} KB), ${selfTestResult.elapsedMs} ms" +
                        if (extractedFreshly == true) " [freshly extracted]" else " [cached]",
                    isPositive = true
                )
            } else if (selfTestError != null) {
                Spacer(modifier = Modifier.height(6.dp))
                StatusRow("Self-Test Error", selfTestError, isPositive = false)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onRunSelfTest,
                enabled = !isTesting && TinyAsrNative.isLibraryLoaded
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verifying Native Runtime...")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Run Native Engine Self-Test")
                }
            }
        }
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    isPositive: Boolean? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = when (isPositive) {
                true -> MaterialTheme.colorScheme.secondary
                false -> MaterialTheme.colorScheme.error
                null -> MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f)
        )
    }
}
