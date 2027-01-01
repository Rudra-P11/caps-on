package com.capson.app.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.View
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.capson.app.audio.AsrPreferencesRepository
import com.capson.app.audio.AsrRecognitionSettings
import com.capson.app.audio.CaptionWordFormatter
import com.capson.app.audio.CaptureConsentHelper
import com.capson.app.audio.CaptureRepository
import com.capson.app.audio.CaptureService
import com.capson.app.audio.CaptureSourceMode
import com.capson.app.audio.CaptureState
import com.capson.app.audio.CaptureStatus
import com.capson.app.audio.LanguagePhase
import com.capson.app.audio.LiveCaptionState
import com.capson.app.audio.VoiceSensitivity
import com.capson.app.models.DeviceCompatibility
import com.capson.app.models.DeviceCompatibilitySnapshot
import com.capson.app.models.DownloadStage
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.models.ModelManagerState
import com.capson.app.models.OnboardingPreferences
import com.capson.app.overlay.OverlayRepository
import com.capson.app.overlay.OverlayService
import com.capson.app.overlay.OverlayState
import com.capson.app.overlay.SubtitleFlowMode
import com.capson.app.ui.components.CoachTourController
import com.capson.app.ui.components.TourTargetId
import com.capson.app.ui.components.coachTarget
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    onOpenStyle: () -> Unit,
    onOpenPermissionPopup: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGuide: () -> Unit,
    tourController: CoachTourController? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val onboardingPrefs = remember { OnboardingPreferences(context) }

    LaunchedEffect(Unit) {
        OverlayRepository.ensureLoaded(context)
        CaptureRepository.ensureLoaded(context)
        ModelDownloadManager.ensureInitialized(context)
        AsrPreferencesRepository.ensureLoaded(context)
    }

    val overlayState by OverlayRepository.state.collectAsStateWithLifecycle()
    val captureState by CaptureRepository.state.collectAsStateWithLifecycle()
    val modelState by ModelDownloadManager.state.collectAsStateWithLifecycle()
    val asrSettings by AsrPreferencesRepository.settings.collectAsStateWithLifecycle()

    var showLanguageSelector by remember { mutableStateOf(false) }
    var showTheaterReader by remember { mutableStateOf(false) }
    var showQuickTips by remember { mutableStateOf(!onboardingPrefs.hasDismissedHomeTips) }
    var deviceSnapshot by remember { mutableStateOf(DeviceCompatibility.inspect(context)) }
    var resumeTick by remember { mutableStateOf(0) }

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

    val screenCastLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        CaptureConsentHelper.handleActivityResult(context, result.resultCode, result.data)
    }

    fun startLiveCastFromHome() {
        OverlayRepository.setCaptionVisible(true)
        if (!overlayState.isOverlayServiceRunning && deviceSnapshot.hasOverlayPermission) {
            OverlayService.start(context)
        }
        if (captureState.settings.microphoneFallbackEnabled) {
            CaptureService.startRequestedMode(context)
        } else {
            CaptureRepository.setRequestingConsent()
            runCatching {
                screenCastLauncher.launch(CaptureConsentHelper.buildScreenCaptureIntent(context))
            }.onFailure { err ->
                CaptureRepository.setIdle(
                    error = "Screen cast prompt failed (${err.message ?: "blocked"}). Use Speaker Mic below or check Pop-up Settings.",
                    castBlockedBySystem = true
                )
            }
        }
    }

    val listState = rememberLazyListState()
    val quickTipsOffset = if (showQuickTips) 1 else 0
    val activeTourStep = tourController?.currentStep
    LaunchedEffect(activeTourStep?.targetId, quickTipsOffset) {
        if (activeTourStep?.route == "home") {
            when (activeTourStep.targetId) {
                TourTargetId.HOME_LIVE_CAST_BTN,
                TourTargetId.HOME_LANGUAGE_CHIP,
                TourTargetId.HOME_SOURCE_CHIP,
                TourTargetId.HOME_SENSITIVITY_CHIP -> listState.animateScrollToItem(1 + quickTipsOffset)
                TourTargetId.HOME_OVERLAY_CARD -> listState.animateScrollToItem(3 + quickTipsOffset)
                else -> {}
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                deviceSnapshot = DeviceCompatibility.inspect(context)
                ModelDownloadManager.refreshInstalledState(context)
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(resumeTick) {
        if (resumeTick > 0) {
            delay(450L)
            deviceSnapshot = DeviceCompatibility.inspect(context)
        }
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

    if (showTheaterReader) {
        TheaterReaderDialog(
            captureState = captureState,
            onCopy = { text -> copyText(context, text) },
            onSaveSnapshot = {
                CaptureRepository.requestSaveCurrentTranscript()
                Toast.makeText(context, "Saved transcript to History", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showTheaterReader = false }
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "CapsOn",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Private on-device live subtitles",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val pillColor = when (captureState.status) {
                    CaptureStatus.CAPTURING -> MaterialTheme.colorScheme.secondaryContainer
                    CaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiaryContainer
                    CaptureStatus.BLOCKED_OR_SILENT -> MaterialTheme.colorScheme.errorContainer
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
                val pillTextColor = when (captureState.status) {
                    CaptureStatus.CAPTURING -> MaterialTheme.colorScheme.onSecondaryContainer
                    CaptureStatus.PAUSED -> MaterialTheme.colorScheme.onTertiaryContainer
                    CaptureStatus.BLOCKED_OR_SILENT -> MaterialTheme.colorScheme.onErrorContainer
                    else -> MaterialTheme.colorScheme.onPrimaryContainer
                }
                val pillLabel = when (captureState.status) {
                    CaptureStatus.CAPTURING -> "Live"
                    CaptureStatus.PAUSED -> "Paused"
                    CaptureStatus.BLOCKED_OR_SILENT -> "Silent"
                    CaptureStatus.REQUESTING_CONSENT -> "Consent"
                    else -> "100% Offline"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = MaterialTheme.shapes.small, color = pillColor) {
                        Text(
                            text = pillLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = pillTextColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    IconButton(onClick = onOpenGuide) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = "Interactive guided tour"
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings"
                        )
                    }
                }
            }
        }

        if (showQuickTips) {
            item {
                QuickStartTipsCard(
                    onOpenFullGuide = onOpenGuide,
                    onDismissTips = {
                        onboardingPrefs.hasDismissedHomeTips = true
                        showQuickTips = false
                    }
                )
            }
        }

        item {
            LiveCaptionsControlCard(
                captureState = captureState,
                modelState = modelState,
                asrSettings = asrSettings,
                deviceSnapshot = deviceSnapshot,
                onRequestAudioPermission = {
                    recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onStartLiveCaptions = ::startLiveCastFromHome,
                onPauseCapture = { CaptureService.pause(context) },
                onResumeCapture = { CaptureService.resume(context) },
                onStopCapture = { CaptureService.stop(context) },
                onOpenLanguageSelector = { showLanguageSelector = true },
                onRedetectLanguage = { CaptureRepository.enableAutoDetectAndApply(context) },
                onToggleAudioSource = {
                    val nextMic = !captureState.settings.microphoneFallbackEnabled
                    CaptureRepository.updateSettings(context) {
                        it.copy(microphoneFallbackEnabled = nextMic)
                    }
                    val label = if (nextMic) "Speaker Mic mode" else "App Audio capture"
                    Toast.makeText(
                        context,
                        if (captureState.isRunning) "$label enabled — tap Stop & Start to switch active stream" else "Switched to $label",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onCycleSensitivity = {
                    val next = when (asrSettings.voiceSensitivity) {
                        VoiceSensitivity.STANDARD -> VoiceSensitivity.SENSITIVE
                        VoiceSensitivity.SENSITIVE -> VoiceSensitivity.WHISPER_BOOST
                        VoiceSensitivity.WHISPER_BOOST -> VoiceSensitivity.STANDARD
                    }
                    AsrPreferencesRepository.update(context) { it.copy(voiceSensitivity = next) }
                    Toast.makeText(context, "Voice sensitivity: ${next.label}", Toast.LENGTH_SHORT).show()
                },
                onSwitchToMicFallbackNow = {
                    CaptureRepository.updateSettings(context) {
                        it.copy(microphoneFallbackEnabled = true)
                    }
                    CaptureService.stop(context)
                    CaptureService.startMicrophoneFallback(context)
                    Toast.makeText(context, "Switched Live Cast to Speaker Mic", Toast.LENGTH_SHORT).show()
                },
                onOpenOemPopupFix = {
                    DeviceCompatibility.openOemPopupSettings(context)
                },
                onBoostNow = {
                    AsrPreferencesRepository.update(context) {
                        it.copy(voiceSensitivity = VoiceSensitivity.WHISPER_BOOST)
                    }
                    Toast.makeText(context, "Whisper Boost enabled", Toast.LENGTH_SHORT).show()
                },
                tourController = tourController
            )
        }

        item {
            InAppSubtitleTheaterCard(
                captureState = captureState,
                flowMode = overlayState.captionStyle.flowMode,
                onOpenTheaterMode = { showTheaterReader = true },
                onCopyCaption = { text -> copyText(context, text) },
                onSaveSnapshot = {
                    CaptureRepository.requestSaveCurrentTranscript()
                    Toast.makeText(context, "Saved transcript to History", Toast.LENGTH_SHORT).show()
                }
            )
        }

        item {
            FloatingOverlayControlCard(
                overlayState = overlayState,
                deviceSnapshot = deviceSnapshot,
                onStartOverlay = { OverlayService.start(context) },
                onStopOverlay = { OverlayService.stop(context) },
                onToggleCaptions = { OverlayRepository.toggleCaptionVisible() },
                onToggleReposition = { OverlayRepository.toggleRepositionMode() },
                onToggleBubbleVisible = {
                    OverlayRepository.setBubbleVisible(!overlayState.isBubbleVisible)
                },
                onResetPositions = { OverlayRepository.resetPositions(context) },
                onOpenOverlaySettings = { DeviceCompatibility.openOverlaySettings(context) },
                onOpenAppInfo = { DeviceCompatibility.openAppDetailsSettings(context) },
                onOpenStyle = onOpenStyle,
                tourController = tourController
            )
        }

        item {
            CompactSetupCard(
                snapshot = deviceSnapshot,
                onOpenSetupWizard = onOpenPermissionPopup,
                onRequestAudio = { recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                onRequestNotifications = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onRequestBatteryPopup = { DeviceCompatibility.requestIgnoreBatteryOptimizations(context) },
                onOpenBatteryDetails = { DeviceCompatibility.openAppDetailsSettings(context) }
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveCaptionsControlCard(
    captureState: CaptureState,
    modelState: ModelManagerState,
    asrSettings: AsrRecognitionSettings,
    deviceSnapshot: DeviceCompatibilitySnapshot,
    onRequestAudioPermission: () -> Unit,
    onStartLiveCaptions: () -> Unit,
    onPauseCapture: () -> Unit,
    onResumeCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onOpenLanguageSelector: () -> Unit,
    onRedetectLanguage: () -> Unit,
    onToggleAudioSource: () -> Unit,
    onCycleSensitivity: () -> Unit,
    onSwitchToMicFallbackNow: () -> Unit,
    onOpenOemPopupFix: () -> Unit,
    onBoostNow: () -> Unit,
    tourController: CoachTourController?
) {
    val langState = captureState.languageState
    val languageSummary = when {
        captureState.isRunning && langState.languageCode != null ->
            MilestoneRegistry.displayNameForLanguage(langState.languageCode)
        modelState.autoLanguageDetect -> "Auto-detect"
        else -> MilestoneRegistry.displayNameForLanguage(modelState.manualLanguageCode)
    }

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
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenLanguageSelector,
                    modifier = Modifier.coachTarget(tourController, TourTargetId.HOME_LANGUAGE_CHIP)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(languageSummary)
                }

                FilterChip(
                    selected = captureState.settings.microphoneFallbackEnabled,
                    onClick = onToggleAudioSource,
                    modifier = Modifier.coachTarget(tourController, TourTargetId.HOME_SOURCE_CHIP),
                    leadingIcon = {
                        Icon(
                            imageVector = if (captureState.settings.microphoneFallbackEnabled) {
                                Icons.Rounded.Mic
                            } else {
                                Icons.Rounded.GraphicEq
                            },
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = {
                        Text(
                            if (captureState.settings.microphoneFallbackEnabled) "Speaker Mic" else "App Audio"
                        )
                    }
                )

                FilterChip(
                    selected = asrSettings.voiceSensitivity != VoiceSensitivity.STANDARD,
                    onClick = onCycleSensitivity,
                    modifier = Modifier.coachTarget(tourController, TourTargetId.HOME_SENSITIVITY_CHIP),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = { Text(asrSettings.voiceSensitivity.label) }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            val activeDownload = modelState.downloads.values.firstOrNull {
                it.stage == DownloadStage.DOWNLOADING ||
                    it.stage == DownloadStage.QUEUED ||
                    it.stage == DownloadStage.DECOMPRESSING ||
                    it.stage == DownloadStage.VERIFYING
            }

            if (activeDownload != null) {
                Text(
                    text = when (activeDownload.stage) {
                        DownloadStage.QUEUED -> "Preparing language pack..."
                        DownloadStage.DOWNLOADING ->
                            "Downloading language pack: ${(activeDownload.progressFraction * 100).toInt()}%"
                        DownloadStage.DECOMPRESSING -> "Installing language pack..."
                        DownloadStage.VERIFYING -> "Finalizing model..."
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (activeDownload.stage == DownloadStage.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { activeDownload.progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (captureState.isRunning) {
                Text(
                    text = when {
                        captureState.isBlockedOrDrmSuspected ->
                            "Active app restricts internal audio (DRM). Try Speaker Mic mode in Settings."
                        langState.phase == LanguagePhase.DOWNLOADING_MODEL -> langState.statusDetail
                        langState.phase == LanguagePhase.MODEL_MISSING -> langState.statusDetail
                        captureState.vadSpeechProb >= 0.45f -> "Hearing speech — captioning live"
                        captureState.isReceivingNonSilentAudio -> "Audio active — waiting for speech"
                        else -> "Listening for app audio..."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (captureState.isBlockedOrDrmSuspected) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { captureState.vadSpeechProb.coerceIn(0f, 1f) },
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.fillMaxWidth()
                )
                if (captureState.isBlockedOrDrmSuspected) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = onSwitchToMicFallbackNow) {
                        Icon(Icons.Rounded.Mic, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Use Speaker Mic Instead")
                    }
                } else if (captureState.isReceivingNonSilentAudio &&
                    captureState.rmsLevel in 0.0004f..0.014f &&
                    captureState.vadSpeechProb < 0.25f &&
                    asrSettings.voiceSensitivity != VoiceSensitivity.WHISPER_BOOST
                ) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = onBoostNow) {
                        Text("Audio sounds quiet — Enable Whisper Boost")
                    }
                }
            } else {
                Text(
                    text = if (modelState.installedPacks.isEmpty()) {
                        "Tap Start Live Cast on any video—CapsOn downloads your language automatically, or pick one above."
                    } else {
                        "Tap Start Live Cast, then play any video, movie, stream, or podcast."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            captureState.lastError?.let { err ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                if (captureState.castBlockedBySystem && !captureState.settings.microphoneFallbackEnabled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(onClick = onSwitchToMicFallbackNow) {
                            Icon(Icons.Rounded.Mic, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Use Speaker Mic Instead")
                        }
                        OutlinedButton(onClick = onOpenOemPopupFix) {
                            Text("Pop-up Settings")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .coachTarget(tourController, TourTargetId.HOME_LIVE_CAST_BTN),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!deviceSnapshot.hasRecordAudioPermission) {
                    Button(
                        onClick = onRequestAudioPermission,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Allow Audio Capture")
                    }
                } else {
                    when (captureState.status) {
                        CaptureStatus.IDLE, CaptureStatus.ERROR -> {
                            Button(
                                onClick = onStartLiveCaptions,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (captureState.settings.microphoneFallbackEnabled) {
                                        "Start Live Cast (Mic)"
                                    } else {
                                        "Start Live Cast"
                                    }
                                )
                            }
                        }
                        CaptureStatus.REQUESTING_CONSENT -> {
                            Button(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Confirm Android Screen Cast Prompt...")
                            }
                        }
                        CaptureStatus.CAPTURING, CaptureStatus.BLOCKED_OR_SILENT -> {
                            OutlinedButton(onClick = onPauseCapture) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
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
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Turn Off Live Cast")
                            }
                            OutlinedButton(onClick = onRedetectLanguage) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Re-detect")
                            }
                        }
                        CaptureStatus.PAUSED -> {
                            Button(onClick = onResumeCapture) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Resume")
                            }
                            OutlinedButton(onClick = onStopCapture) {
                                Text("Stop")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickStartTipsCard(
    onOpenFullGuide: () -> Unit,
    onDismissTips: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Quick Start (4 Things to Know)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = onDismissTips) {
                    Text("Hide Tips")
                }
            }
            Text(
                text = "1. Tap Start Live Cast, then play any video or stream.\n" +
                    "2. Tap the floating CC button anytime for Live Cast On/Off, Captions On/Off, or Settings.\n" +
                    "3. Use the Movies tab to pre-caption saved video files & edit or export .srt.\n" +
                    "4. Customize fonts, 1-line ticker, or full-width bar anytime in Style.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onOpenFullGuide) {
                Text("Start Interactive Arrow Tour")
            }
        }
    }
}

@Composable
private fun InAppSubtitleTheaterCard(
    captureState: CaptureState,
    flowMode: SubtitleFlowMode,
    onOpenTheaterMode: () -> Unit,
    onCopyCaption: (String) -> Unit,
    onSaveSnapshot: () -> Unit
) {
    val cap = captureState.captionState
    Surface(
        shape = MaterialTheme.shapes.large,
        color = Color(0xFF0B1120),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Subtitles,
                        contentDescription = null,
                        tint = Color(0xFF93C5FD),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (cap.activeAsrLanguage != null) {
                            "Live Subtitles • ${MilestoneRegistry.displayNameForLanguage(cap.activeAsrLanguage)}"
                        } else {
                            "Live Subtitle Reader"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF93C5FD),
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (cap.committedWordCount > 0) {
                        IconButton(onClick = onSaveSnapshot) {
                            Icon(
                                imageVector = Icons.Rounded.BookmarkAdd,
                                contentDescription = "Save transcript",
                                tint = Color(0xFFCBD5E1),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (cap.fullTranscriptText.isNotBlank() || cap.hasAnyCaptionText) {
                        IconButton(
                            onClick = {
                                val text = cap.fullTranscriptText.ifBlank {
                                    listOf(cap.committedTailText, cap.partialOpenText, cap.partialTailText)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" ")
                                }
                                onCopyCaption(text)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy captions",
                                tint = Color(0xFFCBD5E1),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(onClick = onOpenTheaterMode) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Expand subtitle reader",
                            tint = Color(0xFFCBD5E1),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                when {
                    cap.isEngineLoadingModel -> {
                        Text(
                            text = "Preparing speech engine...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF94A3B8)
                        )
                    }
                    cap.isBackfillingBuffer -> {
                        Text(
                            text = "Catching up recent audio...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF94A3B8)
                        )
                    }
                    cap.hasAnyCaptionText -> {
                        val liveAnnotated = buildLiveTheaterText(cap)
                        if (flowMode == SubtitleFlowMode.SMOOTH_TICKER) {
                            val tickerText = remember(liveAnnotated) {
                                AnnotatedString(
                                    liveAnnotated.text.replace('\n', ' '),
                                    liveAnnotated.spanStyles
                                )
                            }
                            val hScroll = rememberScrollState()
                            LaunchedEffect(tickerText.text) {
                                hScroll.animateScrollTo(hScroll.maxValue)
                            }
                            Text(
                                text = tickerText,
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(hScroll)
                            )
                        } else {
                            val vScroll = rememberScrollState()
                            LaunchedEffect(liveAnnotated.text) {
                                vScroll.animateScrollTo(vScroll.maxValue)
                            }
                            Text(
                                text = liveAnnotated,
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                                color = Color.White,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 76.dp)
                                    .verticalScroll(vScroll)
                            )
                        }
                    }
                    cap.asrError != null -> {
                        Text(
                            text = cap.asrError,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFCA5A5)
                        )
                    }
                    else -> {
                        Text(
                            text = if (captureState.isRunning) {
                                "Listening — words will appear here in real time..."
                            } else {
                                "Live captions also stream directly here—handy if your phone restricts floating overlays."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF94A3B8)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TheaterReaderDialog(
    captureState: CaptureState,
    onCopy: (String) -> Unit,
    onSaveSnapshot: () -> Unit,
    onDismiss: () -> Unit
) {
    val rootView = LocalView.current
    DisposableEffect(rootView) {
        val prev = rootView.keepScreenOn
        rootView.keepScreenOn = true
        onDispose { rootView.keepScreenOn = prev }
    }

    val cap = captureState.captionState
    val combinedFull = remember(cap.fullTranscriptText, cap.partialOpenText, cap.partialTailText) {
        buildString {
            if (cap.fullTranscriptText.isNotBlank()) {
                append(cap.fullTranscriptText)
            }
            val provisional = listOf(cap.partialOpenText, cap.partialTailText)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            if (provisional.isNotBlank()) {
                if (isNotEmpty()) append(' ')
                append(provisional)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Live Reader",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = Color(0xFF090D16),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp, max = 380.dp)
            ) {
                val scroll = rememberScrollState()
                LaunchedEffect(combinedFull.length) {
                    scroll.animateScrollTo(scroll.maxValue)
                }
                SelectionContainer {
                    Text(
                        text = if (cap.hasAnyCaptionText || cap.fullTranscriptText.isNotBlank()) {
                            combinedFull
                        } else {
                            "Waiting for speech..."
                        },
                        style = MaterialTheme.typography.headlineSmall.copy(lineHeight = 32.sp),
                        color = Color.White,
                        modifier = Modifier
                            .verticalScroll(scroll)
                            .padding(16.dp)
                    )
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (combinedFull.isNotBlank()) {
                    TextButton(onClick = { onCopy(combinedFull) }) {
                        Text("Copy")
                    }
                }
                if (cap.committedWordCount > 0) {
                    TextButton(onClick = onSaveSnapshot) {
                        Text("Save")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FloatingOverlayControlCard(
    overlayState: OverlayState,
    deviceSnapshot: DeviceCompatibilitySnapshot,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onToggleCaptions: () -> Unit,
    onToggleReposition: () -> Unit,
    onToggleBubbleVisible: () -> Unit,
    onResetPositions: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenStyle: () -> Unit,
    tourController: CoachTourController?
) {
    Card(
        modifier = Modifier.coachTarget(tourController, TourTargetId.HOME_OVERLAY_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Floating Subtitles",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                TextButton(onClick = onOpenStyle) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Style")
                }
            }

            Text(
                text = when {
                    overlayState.isRepositionMode ->
                        "Drag the subtitle box anywhere on screen, then tap Lock."
                    overlayState.isOverlayServiceRunning ->
                        "Floating CC button active — tap it over any app for Live Cast On/Off, Captions On/Off, and Settings."
                    deviceSnapshot.hasOverlayPermission ->
                        "Show subtitles floating directly over YouTube, movies, streams, and games."
                    else ->
                        "Optional floating window over other apps (in-app subtitles still work either way)."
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

            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!overlayState.isOverlayServiceRunning) {
                    Button(onClick = onStartOverlay) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Turn On Floating CC")
                    }
                    if (!deviceSnapshot.hasOverlayPermission) {
                        OutlinedButton(onClick = onOpenOverlaySettings) {
                            Text("Overlay Permission")
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            OutlinedButton(onClick = onOpenAppInfo) {
                                Text("Restricted Fix")
                            }
                        }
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
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Turn Off Floating CC")
                    }
                    OutlinedButton(onClick = onResetPositions) {
                        Text("Reset Position")
                    }
                }
            }

            if (overlayState.isOverlayServiceRunning) {
                Spacer(modifier = Modifier.height(8.dp))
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
                        label = { Text(if (overlayState.isCaptionVisible) "Captions: On" else "Captions: Off") }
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
                        label = { Text(if (overlayState.isRepositionMode) "Drag Unlocked" else "Position Locked") }
                    )
                    FilterChip(
                        selected = overlayState.isBubbleVisible,
                        onClick = onToggleBubbleVisible,
                        label = { Text(if (overlayState.isBubbleVisible) "Bubble Shown" else "Show Bubble") }
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactSetupCard(
    snapshot: DeviceCompatibilitySnapshot,
    onOpenSetupWizard: () -> Unit,
    onRequestAudio: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryPopup: () -> Unit,
    onOpenBatteryDetails: () -> Unit
) {
    val allCoreReady = snapshot.areCorePermissionsGranted
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (allCoreReady) Icons.Rounded.CheckCircle else Icons.Rounded.Security,
                        contentDescription = null,
                        tint = if (allCoreReady) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (allCoreReady) {
                            "Core Permissions Ready"
                        } else {
                            "Setup Needed"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                TextButton(onClick = onOpenSetupWizard) {
                    Text("Manage")
                }
            }

            if (!snapshot.hasRecordAudioPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Audio Capture needed", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onRequestAudio) { Text("Allow") }
                }
            }
            if (snapshot.requiresNotificationRuntimePermission && !snapshot.hasNotificationPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Notification controls needed", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onRequestNotifications) { Text("Allow") }
                }
            }
            if (!snapshot.isIgnoringBatteryOptimizations) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = onRequestBatteryPopup) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryChargingFull,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Unrestricted Battery")
                    }
                    if (snapshot.isSamsungDevice) {
                        TextButton(onClick = onOpenBatteryDetails) {
                            Text("Samsung Battery")
                        }
                    }
                }
            }
        }
    }
}

private fun buildLiveTheaterText(cap: LiveCaptionState): AnnotatedString {
    val provisional = listOf(cap.partialOpenText, cap.partialTailText)
        .filter { it.isNotEmpty() }
        .joinToString(" ")
    val committedBudget = (210 - provisional.length - 1).coerceAtLeast(32)
    val trimmedCommitted = if (cap.committedTailText.isNotEmpty()) {
        CaptionWordFormatter.tailWindow(cap.committedTailText, maxChars = committedBudget)
    } else {
        ""
    }
    return buildAnnotatedString {
        if (trimmedCommitted.isNotEmpty()) {
            append(trimmedCommitted)
        }
        if (provisional.isNotEmpty()) {
            if (trimmedCommitted.isNotEmpty()) append(" ")
            withStyle(
                SpanStyle(
                    fontStyle = FontStyle.Italic,
                    color = Color(0xFF93C5FD)
                )
            ) {
                append(provisional)
            }
        }
    }
}

private fun copyText(context: Context, text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("CapsOn Subtitles", text))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}
