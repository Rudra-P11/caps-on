package com.capson.app.ui.screens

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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.capson.app.BuildConfig
import com.capson.app.audio.AsrPreferencesRepository
import com.capson.app.audio.CaptureRepository
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.history.TranscriptRepository
import com.capson.app.models.ActiveDownloadState
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.DownloadStage
import com.capson.app.models.InstalledPackInfo
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.models.TinyAsrPackEntry
import java.util.Locale

private enum class ModelFilter {
    ALL,
    INSTALLED,
    STARTER
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    preferredPacks: Set<String>,
    onEditPreferredPacks: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        ModelDownloadManager.ensureInitialized(context)
        ModelDownloadManager.refreshInstalledState(context)
    }

    val modelState by ModelDownloadManager.state.collectAsStateWithLifecycle()
    val coreExtracted = remember { CoreModelAssets.areCoreModelsExtracted(context) }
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
                ModelFilter.STARTER -> pack.isSuggestedStarter || preferredPacks.contains(pack.fileName)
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
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Models & Languages",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Quick Language & Model Installer",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Pick any language by name and install its TinyASR speech model in one tap.",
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
                        Text("Select Language & Download Model")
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
                    Text(
                        text = "Language Detection & Storage",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SettingToggleRow(
                        title = "Automatic Language ID (TinyLID)",
                        subtitle = "Detect spoken language from initial audio automatically",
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
                        subtitle = "Download required TinyASR pack automatically if detected language is missing",
                        checked = modelState.autoDownloadMissingModel,
                        onCheckedChange = { enabled ->
                            ModelDownloadManager.setAutoDownloadMissingModel(context, enabled)
                        }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Total storage: ${formatSizeMb(modelState.totalStorageBytes)} " +
                            "(Core: ${formatSizeMb(modelState.coreModelsBytes)} • " +
                            "Packs: ${formatSizeMb(modelState.installedPacksBytes)} • " +
                            "Partial: ${formatSizeMb(modelState.partialCacheBytes)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Core pipeline (TinyLID, Silero VAD, TinyPAR): ${if (coreExtracted) "Extracted offline" else "Bundled in APK"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            Text("Starter Picks (${preferredPacks.size})")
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
                            text = "Bookmarked Starter Languages (${pendingStarterPacks.size})",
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
                            Text("Download Bookmarked Packs")
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search 38 TinyASR packs (75 languages)") },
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
                    label = { Text("Installed (${modelState.installedPacks.size})") }
                )
                FilterChip(
                    selected = filter == ModelFilter.STARTER,
                    onClick = { filter = ModelFilter.STARTER },
                    label = { Text("Starter") }
                )
            }
        }

        if (filteredPacks.isEmpty()) {
            item {
                Text(
                    text = if (filter == ModelFilter.INSTALLED) {
                        "No speech packs installed yet. Tap Select Language & Download Model above or browse All."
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
                        text = "${pack.fileName} • ${pack.sizeMiB} MiB download",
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
                                    text = "Installed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            IconButton(onClick = onDelete) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete ${pack.fileName}",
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
                                contentDescription = "Download ${pack.fileName}"
                            )
                        }
                    }
                }
            }

            if (installed != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Verified TinyASR codes: ${installed.modelInternalLangs.joinToString()} • ${formatSizeMb(installed.sizeBytesOnDisk)} on disk",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            } else if (download != null) {
                Spacer(modifier = Modifier.height(6.dp))
                if (download.stage == DownloadStage.DECOMPRESSING || download.stage == DownloadStage.VERIFYING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(
                        progress = { download.progressFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val detail = when (download.stage) {
                    DownloadStage.QUEUED -> "Preparing download..."
                    DownloadStage.DOWNLOADING ->
                        "Downloading: ${formatSizeMb(download.bytesDownloaded)} / ${formatSizeMb(download.totalBytes)} (${(download.progressFraction * 100).toInt()}%)"
                    DownloadStage.DECOMPRESSING -> "Unpacking gzip archive..."
                    DownloadStage.VERIFYING -> "Validating TinyASR tensor headers..."
                    DownloadStage.PAUSED ->
                        "Paused (${formatSizeMb(download.bytesDownloaded)} cached — tap Play to resume)"
                    DownloadStage.FAILED ->
                        "Failed: ${download.errorMessage ?: "Network error"} (tap Retry to resume)"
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
    onOpenPermissionPopup: () -> Unit
) {
    val context = LocalContext.current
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
    var showDiagnosticsPanel by remember { mutableStateOf(false) }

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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Settings & Advanced Preferences",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Language & Model Automation",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingToggleRow(
                        title = "Automatic Language Detection (TinyLID)",
                        subtitle = "Identify language from initial speech automatically",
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
                        title = "Auto-download Missing Language Packs",
                        subtitle = "Download needed TinyASR pack automatically while buffering audio",
                        checked = modelState.autoDownloadMissingModel,
                        onCheckedChange = { enabled ->
                            ModelDownloadManager.setAutoDownloadMissingModel(context, enabled)
                        }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = { showLanguageSelector = true }) {
                        Text(
                            if (modelState.autoLanguageDetect) {
                                "Select Language & Download Model"
                            } else {
                                "Manual Language: ${MilestoneRegistry.displayNameForLanguage(modelState.manualLanguageCode)}"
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
                        text = "Speech Recognition & Performance",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    Text("CPU Threads", style = MaterialTheme.typography.labelMedium)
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

                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Decoding Accuracy vs Speed", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = asrSettings.beamWidth == 1,
                            onClick = {
                                AsrPreferencesRepository.update(context) { it.copy(beamWidth = 1) }
                            },
                            label = { Text("Fast Word-by-Word (Beam 1)") }
                        )
                        FilterChip(
                            selected = asrSettings.beamWidth == 4,
                            onClick = {
                                AsrPreferencesRepository.update(context) { it.copy(beamWidth = 4) }
                            },
                            label = { Text("Higher Beam (Beam 4)") }
                        )
                    }

                    SettingToggleRow(
                        title = "Fast Word-Streaming Guard (Low-CPU Re-decode)",
                        subtitle = "Spaces out heavy full-sentence re-decodes so word-by-word live streaming stays smooth on mid-range phones",
                        checked = asrSettings.lowCpuMode,
                        onCheckedChange = { checked ->
                            AsrPreferencesRepository.update(context) { it.copy(lowCpuMode = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Show Live Provisional Captions",
                        subtitle = "Display words immediately as they are recognized before sentence finalization",
                        checked = asrSettings.showProvisionalCaptions,
                        onCheckedChange = { checked ->
                            AsrPreferencesRepository.update(context) {
                                it.copy(showProvisionalCaptions = checked)
                            }
                        }
                    )
                    SettingToggleRow(
                        title = "Paragraph Formatting (TinyPAR)",
                        subtitle = "Applies smart line and paragraph breaks when finishing turns",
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
                        listOf(0 to "Never", 5 to "5s", 8 to "8s", 15 to "15s").forEach { (sec, lbl) ->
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
                }
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Internal Audio Usages (AudioPlaybackCapture)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Choose which audio stream types CapsOn captures from other apps. Changes apply on next capture start.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    SettingToggleRow(
                        title = "Media Playback (USAGE_MEDIA)",
                        subtitle = "Videos, movies, streaming players, music, browsers",
                        checked = settings.captureMediaUsage,
                        onCheckedChange = { checked ->
                            CaptureRepository.updateSettings(context) { it.copy(captureMediaUsage = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Games (USAGE_GAME)",
                        subtitle = "Game cutscenes, dialogue, and in-game audio",
                        checked = settings.captureGameUsage,
                        onCheckedChange = { checked ->
                            CaptureRepository.updateSettings(context) { it.copy(captureGameUsage = checked) }
                        }
                    )
                    SettingToggleRow(
                        title = "Other App Audio (USAGE_UNKNOWN)",
                        subtitle = "Apps that do not tag media or game audio attributes",
                        checked = settings.captureUnknownUsage,
                        onCheckedChange = { checked ->
                            CaptureRepository.updateSettings(context) { it.copy(captureUnknownUsage = checked) }
                        }
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingToggleRow(
                        title = "Optional Microphone Fallback",
                        subtitle = "Disabled by default. Uses the phone microphone instead of internal MediaProjection capture.",
                        checked = settings.microphoneFallbackEnabled,
                        onCheckedChange = { checked ->
                            CaptureRepository.updateSettings(context) {
                                it.copy(microphoneFallbackEnabled = checked)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Note: Microphone fallback only works when device speakers are audible to the microphone (not headphones) and may introduce room noise, echo/feedback, or lower caption accuracy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Caption History & Local Privacy",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SettingToggleRow(
                        title = "Save Transcript History Locally",
                        subtitle = "Stores transcripts on-device with word timestamps for .srt export (never uploaded)",
                        checked = saveTranscripts,
                        onCheckedChange = { checked ->
                            TranscriptRepository.setSaveEnabled(context, checked)
                        }
                    )
                }
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Debug Info & Diagnostics",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        androidx.compose.material3.TextButton(
                            onClick = { showDiagnosticsPanel = !showDiagnosticsPanel }
                        ) {
                            Text(if (showDiagnosticsPanel) "Hide Logs" else "Show Logs (${diagnosticLogs.size})")
                        }
                    }
                    val cap = captureState.captionState
                    Text(
                        text = "Capture: ${captureState.status.name} (${captureState.activeSourceMode.name})\n" +
                            "Audio Format: ${captureState.inputSampleRateHz} Hz • ${captureState.inputChannels} ch • ${String.format(Locale.US, "%.1fs", captureState.bufferedSeconds)} RAM buffer\n" +
                            "ASR Engine: pack=${cap.activeAsrModelPack ?: "idle"} • lang=${cap.activeAsrLanguage ?: "auto"} • ${String.format(Locale.US, "%.2fx RT", cap.lastPushRtf)} (${cap.partialEventCount} live / ${cap.commitEventCount} final)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val report = DiagnosticLogRepository.formatReport(context)
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("CapsOn Diagnostics", report))
                                android.widget.Toast.makeText(context, "Diagnostic report copied", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Copy Report")
                        }
                        OutlinedButton(onClick = { DiagnosticLogRepository.clear() }) {
                            Text("Clear Logs")
                        }
                    }

                    if (showDiagnosticsPanel) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val logText = if (diagnosticLogs.isEmpty()) {
                            "No diagnostic events logged yet."
                        } else {
                            val fmt = java.text.SimpleDateFormat("HH:mm:ss", Locale.US)
                            diagnosticLogs.takeLast(40).joinToString("\n") { entry ->
                                val tag = if (entry.isError) "!${entry.tag}" else entry.tag
                                "${fmt.format(java.util.Date(entry.timestampMs))} [$tag] ${entry.message}"
                            }
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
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
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Build & Onboarding",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Application ID: ${BuildConfig.APPLICATION_ID}\n" +
                            "Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})\n" +
                            "Target ABI: arm64-v8a • Min Android: 11 (API 30) • Target Android: 15 (API 35)\n" +
                            "Cert SHA-256: ${BuildConfig.KEYSTORE_CERT_SHA256}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenPermissionPopup) {
                            Text("Permission Setup")
                        }
                        OutlinedButton(onClick = onOpenLanguagePrompt) {
                            Text("Starter Languages")
                        }
                    }
                }
            }
        }

        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Known Android Platform Limitations",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "• DRM-protected streams (Widevine L1, Netflix, etc.) and apps with allowAudioPlaybackCapture=false return silence at the OS level.\n" +
                            "• Android 14+ enforces single-use MediaProjection consent tokens when starting new capture sessions.\n" +
                            "• Android 12+ untrusted touch rules require locked overlays to use FLAG_NOT_TOUCHABLE so video controls remain clickable.\n" +
                            "• Speech recognition never uploads audio; network access is used solely for optional model downloads.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
