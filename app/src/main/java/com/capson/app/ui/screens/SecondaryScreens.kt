package com.capson.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.capson.app.BuildConfig
import com.capson.app.audio.AsrLatencyProfile
import com.capson.app.audio.AsrPreferencesRepository
import com.capson.app.audio.CaptureRepository
import com.capson.app.audio.VoiceSensitivity
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.history.TranscriptRepository
import com.capson.app.models.ActiveDownloadState
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.DeviceCompatibility
import com.capson.app.models.DownloadStage
import com.capson.app.models.InstalledPackInfo
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.models.TinyAsrPackEntry
import com.capson.app.nativebridge.CoreAssetSelfTestResult
import com.capson.app.nativebridge.TinyAsrNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ModelFilter {
    ALL,
    INSTALLED,
    POPULAR
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    preferredPacks: Set<String>,
    onEditPreferredPacks: () -> Unit,
    onOpenGuide: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        ModelDownloadManager.ensureInitialized(context)
        ModelDownloadManager.refreshInstalledState(context)
    }

    val modelState by ModelDownloadManager.state.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ModelFilter.ALL) }
    var showLanguageSelector by remember { mutableStateOf(false) }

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

    val pendingStarterPacks = remember(preferredPacks, modelState.installedPacks) {
        MilestoneRegistry.allPacks.filter {
            preferredPacks.contains(it.fileName) && !modelState.installedPacks.containsKey(it.fileName)
        }
    }

    val filteredPacks = remember(searchQuery, filter, modelState.installedPacks) {
        val q = searchQuery.trim().lowercase()
        MilestoneRegistry.allPacks.filter { pack ->
            val matchesFilter = when (filter) {
                ModelFilter.ALL -> true
                ModelFilter.INSTALLED -> modelState.installedPacks.containsKey(pack.fileName)
                ModelFilter.POPULAR -> pack.isSuggestedStarter || preferredPacks.contains(pack.fileName)
            }
            val matchesSearch = q.isEmpty() ||
                pack.languagesLabel.lowercase().contains(q) ||
                pack.fileName.lowercase().contains(q) ||
                pack.languageCodes.any { it.lowercase().contains(q) }
            matchesFilter && matchesSearch
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Offline Languages",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "75 languages supported offline. Download once and caption anywhere with zero mobile data.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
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

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Quick Language Installer",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Pick a language by name to switch and download its offline speech pack in one tap.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = { showLanguageSelector = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick Language & Download")
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    SettingToggleRow(
                        title = "Automatic Language Detection",
                        subtitle = "Identify spoken language automatically from initial speech",
                        checked = modelState.autoLanguageDetect,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                CaptureRepository.enableAutoDetectAndApply(context)
                            } else {
                                CaptureRepository.setManualLanguageAndApply(context, modelState.manualLanguageCode)
                            }
                        }
                    )
                    SettingToggleRow(
                        title = "Auto-download Needed Languages",
                        subtitle = "Download a missing offline pack automatically when a new language is detected",
                        checked = modelState.autoDownloadMissingModel,
                        onCheckedChange = { enabled ->
                            ModelDownloadManager.setAutoDownloadMissingModel(context, enabled)
                        }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Offline storage used: ${formatSizeMb(modelState.totalStorageBytes)} " +
                            "(${modelState.installedPacks.size} language packs installed)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showLanguageSelector = true }) {
                            Text(
                                if (modelState.autoLanguageDetect) {
                                    "Manual Override"
                                } else {
                                    "Manual: ${MilestoneRegistry.displayNameForLanguage(modelState.manualLanguageCode)}"
                                }
                            )
                        }
                        OutlinedButton(onClick = onEditPreferredPacks) {
                            Text("Bookmarked (${preferredPacks.size})")
                        }
                    }
                }
            }
        }

        if (pendingStarterPacks.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Bookmarked Languages Ready (${pendingStarterPacks.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = pendingStarterPacks.joinToString(", ") { it.languagesLabel },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                pendingStarterPacks.forEach { pack ->
                                    ModelDownloadManager.startDownload(context, pack)
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Download Bookmarked")
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search 75 languages") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = filter == ModelFilter.ALL,
                    onClick = { filter = ModelFilter.ALL },
                    label = { Text("All (${MilestoneRegistry.allPacks.size})") }
                )
                FilterChip(
                    selected = filter == ModelFilter.INSTALLED,
                    onClick = { filter = ModelFilter.INSTALLED },
                    label = { Text("Downloaded (${modelState.installedPacks.size})") }
                )
                FilterChip(
                    selected = filter == ModelFilter.POPULAR,
                    onClick = { filter = ModelFilter.POPULAR },
                    label = { Text("Popular") }
                )
            }
        }

        if (filteredPacks.isEmpty()) {
            item {
                Text(
                    text = if (filter == ModelFilter.INSTALLED) {
                        "No speech packs downloaded yet. Pick a language above to install it offline."
                    } else {
                        "No language packs match \"$searchQuery\"."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            items(filteredPacks, key = { it.fileName }) { pack ->
                PackCard(
                    pack = pack,
                    installed = modelState.installedPacks[pack.fileName],
                    download = modelState.downloads[pack.fileName],
                    onDownload = { ModelDownloadManager.startDownload(context, pack) },
                    onPause = { ModelDownloadManager.pauseOrCancelDownload(context, pack.fileName) },
                    onDelete = { ModelDownloadManager.deletePackOrPartial(context, pack) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun PackCard(
    pack: TinyAsrPackEntry,
    installed: InstalledPackInfo?,
    download: ActiveDownloadState?,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDelete: () -> Unit
) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pack.languagesLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${pack.sizeMiB} MiB offline pack • ${pack.fileName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when {
                    installed != null -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = "Ready",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            IconButton(onClick = onDelete) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete ${pack.languagesLabel}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    download != null && download.stage == DownloadStage.DOWNLOADING -> {
                        IconButton(onClick = onPause) {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = "Pause download"
                            )
                        }
                    }
                    download != null && (download.stage == DownloadStage.PAUSED || download.stage == DownloadStage.FAILED) -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onDownload) {
                                Icon(
                                    imageVector = if (download.stage == DownloadStage.FAILED) {
                                        Icons.Rounded.Refresh
                                    } else {
                                        Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = "Resume download"
                                )
                            }
                            IconButton(onClick = onDelete) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Discard partial download",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    download != null -> {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = download.stage.name.lowercase().replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    else -> {
                        IconButton(onClick = onDownload) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Download ${pack.languagesLabel}"
                            )
                        }
                    }
                }
            }

            if (installed != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Installed offline (${formatSizeMb(installed.sizeBytesOnDisk)} on device)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            } else if (download != null) {
                Spacer(modifier = Modifier.height(6.dp))
                if (download.stage == DownloadStage.DECOMPRESSING || download.stage == DownloadStage.VERIFYING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(
                        progress = { download.progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val detail = when (download.stage) {
                    DownloadStage.QUEUED -> "Preparing download..."
                    DownloadStage.DOWNLOADING ->
                        "Downloading: ${formatSizeMb(download.bytesDownloaded)} / ${formatSizeMb(download.totalBytes)} (${(download.progressFraction * 100).toInt()}%)"
                    DownloadStage.DECOMPRESSING -> "Unpacking offline model..."
                    DownloadStage.VERIFYING -> "Verifying integrity..."
                    DownloadStage.PAUSED ->
                        "Paused (${formatSizeMb(download.bytesDownloaded)} cached — tap Play to resume)"
                    DownloadStage.FAILED ->
                        "Failed: ${download.errorMessage ?: "Network error"} (tap Retry)"
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (download.stage == DownloadStage.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

private fun formatSizeMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onOpenLanguagePrompt: () -> Unit,
    onOpenPermissionPopup: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        CaptureRepository.ensureLoaded(context)
        ModelDownloadManager.ensureInitialized(context)
        AsrPreferencesRepository.ensureLoaded(context)
        TranscriptRepository.ensureLoaded(context)
    }
    val captureState by CaptureRepository.state.collectAsStateWithLifecycle()
    val modelState by ModelDownloadManager.state.collectAsStateWithLifecycle()
    val asrSettings by AsrPreferencesRepository.settings.collectAsStateWithLifecycle()
    val saveTranscripts by TranscriptRepository.saveEnabled.collectAsStateWithLifecycle()
    val diagnosticLogs by DiagnosticLogRepository.logs.collectAsStateWithLifecycle()
    val settings = captureState.settings

    var showLanguageSelector by remember { mutableStateOf(false) }
    var showAdvancedTuning by remember { mutableStateOf(false) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var selfTestRunning by remember { mutableStateOf(false) }
    var selfTestSummary by remember { mutableStateOf<String?>(null) }

    fun runEngineCheck() {
        if (selfTestRunning) return
        selfTestRunning = true
        selfTestSummary = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val paths = CoreModelAssets.ensureExtracted(context)
                    val res: CoreAssetSelfTestResult = TinyAsrNative.verifyCoreAssets(
                        vadPath = paths.vadFile.absolutePath,
                        lidPath = paths.lidFile.absolutePath,
                        paraPath = paths.paraFile.absolutePath
                    )
                    res
                }
            }
            outcome.onSuccess { res ->
                selfTestSummary = if (res.ok) {
                    "Healthy • v${res.tinyasrApiVersion} • ${res.nativeArch} • ${res.lidLanguagesCount} LID languages (${res.elapsedMs} ms)"
                } else {
                    "Check failed: ${res.errorMessage}"
                }
            }.onFailure { err ->
                selfTestSummary = "Error: ${err.message}"
            }
            selfTestRunning = false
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

    if (showPrivacyPolicy) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false })
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Caption Speed & Behavior",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    Text("Latency Profile", style = MaterialTheme.typography.labelMedium)
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AsrLatencyProfile.entries.forEach { profile ->
                            FilterChip(
                                selected = asrSettings.profile == profile,
                                onClick = {
                                    AsrPreferencesRepository.update(context) { cur ->
                                        when (profile) {
                                            AsrLatencyProfile.INSTANT_LIVE -> cur.copy(
                                                cpuThreads = 4,
                                                beamWidth = 1,
                                                lowCpuMode = false
                                            )
                                            AsrLatencyProfile.BALANCED -> cur.copy(
                                                cpuThreads = 4,
                                                beamWidth = 1,
                                                lowCpuMode = true
                                            )
                                            AsrLatencyProfile.HIGH_ACCURACY -> cur.copy(
                                                cpuThreads = 4,
                                                beamWidth = 4,
                                                lowCpuMode = false
                                            )
                                        }
                                    }
                                },
                                label = { Text(profile.label) }
                            )
                        }
                    }
                    Text(
                        text = asrSettings.profile.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    SettingToggleRow(
                        title = "Instant Live Words",
                        subtitle = "Show words immediately while speaking before finalizing sentences",
                        checked = asrSettings.showProvisionalCaptions,
                        onCheckedChange = { checked ->
                            AsrPreferencesRepository.update(context) {
                                it.copy(showProvisionalCaptions = checked)
                            }
                        }
                    )
                    SettingToggleRow(
                        title = "Smooth Word Reveal",
                        subtitle = "Paces multi-word engine bursts word-by-word so subtitles stay readable without sudden jumps",
                        checked = asrSettings.smoothWordPacing,
                        onCheckedChange = { checked ->
                            AsrPreferencesRepository.update(context) {
                                it.copy(smoothWordPacing = checked)
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Voice Sensitivity & Quiet Audio Boost", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VoiceSensitivity.entries.forEach { level ->
                            FilterChip(
                                selected = asrSettings.voiceSensitivity == level,
                                onClick = {
                                    AsrPreferencesRepository.update(context) {
                                        it.copy(voiceSensitivity = level)
                                    }
                                },
                                label = { Text(level.label) }
                            )
                        }
                    }
                    Text(
                        text = asrSettings.voiceSensitivity.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SettingToggleRow(
                        title = "Smart Punctuation & Paragraphs",
                        subtitle = "Formats transcripts cleanly when finishing turns or saving to History",
                        checked = asrSettings.useParagraphFormatting,
                        onCheckedChange = { checked ->
                            AsrPreferencesRepository.update(context) {
                                it.copy(useParagraphFormatting = checked)
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Auto-clear Subtitles After Silence", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Never", 3 to "3s", 5 to "5s", 8 to "8s", 15 to "15s").forEach { (sec, lbl) ->
                            FilterChip(
                                selected = asrSettings.silenceClearSeconds == sec,
                                onClick = {
                                    AsrPreferencesRepository.update(context) {
                                        it.copy(silenceClearSeconds = sec)
                                    }
                                },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    TextButton(onClick = { showAdvancedTuning = !showAdvancedTuning }) {
                        Text(if (showAdvancedTuning) "Hide Advanced Engine Tuning" else "Advanced Engine Tuning")
                    }
                    if (showAdvancedTuning) {
                        Text("CPU Worker Threads", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3, 4).forEach { count ->
                                FilterChip(
                                    selected = asrSettings.cpuThreads == count,
                                    onClick = {
                                        AsrPreferencesRepository.update(context) { it.copy(cpuThreads = count) }
                                    },
                                    label = { Text("$count") }
                                )
                            }
                        }
                        SettingToggleRow(
                            title = "Word-Streaming Guard",
                            subtitle = "Spaces out heavy full-sentence re-decodes so streaming stays instant on mid-range phones",
                            checked = asrSettings.lowCpuMode,
                            onCheckedChange = { checked ->
                                AsrPreferencesRepository.update(context) { it.copy(lowCpuMode = checked) }
                            }
                        )
                    }
                }
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Language Automation",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingToggleRow(
                        title = "Automatic Language Detection",
                        subtitle = "Detect spoken language automatically when captions start",
                        checked = modelState.autoLanguageDetect,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                CaptureRepository.enableAutoDetectAndApply(context)
                            } else {
                                CaptureRepository.setManualLanguageAndApply(context, modelState.manualLanguageCode)
                            }
                        }
                    )
                    SettingToggleRow(
                        title = "Auto-download Missing Packs",
                        subtitle = "Fetch missing offline pack while buffering initial speech",
                        checked = modelState.autoDownloadMissingModel,
                        onCheckedChange = { enabled ->
                            ModelDownloadManager.setAutoDownloadMissingModel(context, enabled)
                        }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = { showLanguageSelector = true }) {
                        Text(
                            if (modelState.autoLanguageDetect) {
                                "Select Language & Model"
                            } else {
                                "Default Language: ${MilestoneRegistry.displayNameForLanguage(modelState.manualLanguageCode)}"
                            }
                        )
                    }
                }
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Audio Capture Sources",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Choose which app audio streams CapsOn captures locally.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    SettingToggleRow(
                        title = "Videos, Streaming & Music",
                        subtitle = "Standard media players and browsers",
                        checked = settings.captureMediaUsage,
                        onCheckedChange = { checked ->
                            CaptureRepository.updateSettings(context) { it.copy(captureMediaUsage = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Games",
                        subtitle = "Cutscenes and dialogue",
                        checked = settings.captureGameUsage,
                        onCheckedChange = { checked ->
                            CaptureRepository.updateSettings(context) { it.copy(captureGameUsage = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Other App Audio",
                        subtitle = "Apps that don't tag media playback explicitly",
                        checked = settings.captureUnknownUsage,
                        onCheckedChange = { checked ->
                            CaptureRepository.updateSettings(context) { it.copy(captureUnknownUsage = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Microphone Fallback Mode",
                        subtitle = "Uses phone microphone for apps that block internal capture (requires audible speaker sound)",
                        checked = settings.microphoneFallbackEnabled,
                        onCheckedChange = { checked ->
                            CaptureRepository.updateSettings(context) {
                                it.copy(microphoneFallbackEnabled = checked)
                            }
                        }
                    )
                }
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Privacy & History",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SettingToggleRow(
                        title = "Save Transcripts Locally",
                        subtitle = "Audio and speech recognition never leave this device. Network is only used for optional language downloads.",
                        checked = saveTranscripts,
                        onCheckedChange = { checked ->
                            TranscriptRepository.setSaveEnabled(context, checked)
                        }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = { showPrivacyPolicy = true }) {
                        Icon(Icons.Rounded.Security, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Read Privacy Policy")
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Permissions & About",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "CapsOn v${BuildConfig.VERSION_NAME} • 100% On-device speech engine\nFor reliable long captions, open Battery Settings → set Battery to Unrestricted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(onClick = onOpenPermissionPopup) {
                            Text("Permission Setup")
                        }
                        OutlinedButton(onClick = onOpenLanguagePrompt) {
                            Text("Popular Languages")
                        }
                        OutlinedButton(onClick = { DeviceCompatibility.openAppDetailsSettings(context) }) {
                            Icon(Icons.Rounded.BatteryChargingFull, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Battery Settings")
                        }
                        OutlinedButton(onClick = { showPrivacyPolicy = true }) {
                            Icon(Icons.Rounded.Security, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Privacy Policy")
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(onClick = { showDiagnostics = !showDiagnostics }) {
                        Text(if (showDiagnostics) "Hide System Diagnostics" else "System Diagnostics & Telemetry")
                    }

                    if (showDiagnostics) {
                        val cap = captureState.captionState
                        Text(
                            text = "App ID: ${BuildConfig.APPLICATION_ID} (code ${BuildConfig.VERSION_CODE})\n" +
                                "Cert: ${BuildConfig.KEYSTORE_CERT_SHA256}\n" +
                                "Capture: ${captureState.status.name} • ${captureState.inputSampleRateHz} Hz • ${captureState.inputChannels} ch\n" +
                                "ASR: pack=${cap.activeAsrModelPack ?: "idle"} • lang=${cap.activeAsrLanguage ?: "auto"} • ${String.format(Locale.US, "%.2fx RT", cap.lastPushRtf)} (${cap.partialEventCount} live / ${cap.commitEventCount} final)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        selfTestSummary?.let { summary ->
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = ::runEngineCheck,
                                enabled = !selfTestRunning
                            ) {
                                if (selfTestRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text("Engine Self-Test")
                            }
                            OutlinedButton(onClick = { showLogs = !showLogs }) {
                                Text(if (showLogs) "Hide Logs" else "Logs (${diagnosticLogs.size})")
                            }
                            OutlinedButton(
                                onClick = {
                                    val report = DiagnosticLogRepository.formatReport(context)
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("CapsOn Diagnostics", report))
                                    Toast.makeText(context, "Diagnostic report copied", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("Copy Report")
                            }
                            OutlinedButton(onClick = { DiagnosticLogRepository.clear() }) {
                                Text("Clear")
                            }
                        }

                        if (showLogs) {
                            Spacer(modifier = Modifier.height(8.dp))
                            val logText = if (diagnosticLogs.isEmpty()) {
                                "No diagnostic events logged yet."
                            } else {
                                val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
                                diagnosticLogs.takeLast(40).joinToString("\n") { entry ->
                                    val tag = if (entry.isError) "!${entry.tag}" else entry.tag
                                    "${fmt.format(Date(entry.timestampMs))} [$tag] ${entry.message}"
                                }
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = logText,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "CapsOn Privacy Policy",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "100% On-Device Speech Processing",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "All captured app audio, speaker microphone input, and selected movie files are processed strictly locally on your device using TinyASR, TinyLID, Silero VAD, and TinyPAR. No audio is ever uploaded, recorded to external servers, or shared with third parties.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Network Usage",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Internet access is only used when downloading offline speech language packs that you request from Hugging Face. Once downloaded, CapsOn runs completely offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Analytics & Data Control",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "CapsOn contains zero ads, zero tracking SDKs, and zero telemetry uploads. Saved transcripts, movie subtitle projects, and downloaded models remain on your phone and can be deleted anytime inside History, Movies, or Languages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
