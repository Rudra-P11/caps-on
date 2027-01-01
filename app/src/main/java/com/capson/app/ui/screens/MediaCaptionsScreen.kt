package com.capson.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.capson.app.audio.AsrPreferencesRepository
import com.capson.app.audio.VoiceSensitivity
import com.capson.app.history.SrtFormatter
import com.capson.app.history.TranscriptRepository
import com.capson.app.media.ActiveMediaJobState
import com.capson.app.media.MediaAudioDecoder
import com.capson.app.media.MediaCaptionProject
import com.capson.app.media.MediaCaptionRepository
import com.capson.app.media.MediaInspectionResult
import com.capson.app.media.MediaJobStatus
import com.capson.app.media.MediaQualityPreset
import com.capson.app.media.MediaSubtitleSync
import com.capson.app.media.MediaTranscriptionService
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.ui.components.CoachTourController
import com.capson.app.ui.components.TourTargetId
import com.capson.app.ui.components.coachTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaCaptionsScreen(
    onOpenSettings: () -> Unit,
    onWatchProject: (MediaCaptionProject) -> Unit,
    onOpenTour: () -> Unit = {},
    tourController: CoachTourController? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        MediaCaptionRepository.ensureLoaded(context)
        ModelDownloadManager.ensureInitialized(context)
        TranscriptRepository.ensureLoaded(context)
        AsrPreferencesRepository.ensureLoaded(context)
    }

    val projects by MediaCaptionRepository.projects.collectAsStateWithLifecycle()
    val activeJob by MediaCaptionRepository.activeJob.collectAsStateWithLifecycle()
    val modelState by ModelDownloadManager.state.collectAsStateWithLifecycle()
    val asrSettings by AsrPreferencesRepository.settings.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    val tourStep = tourController?.currentStep
    LaunchedEffect(tourStep?.targetId, activeJob.status) {
        if (tourStep?.route == "media" && tourStep.targetId == TourTargetId.MOVIES_PICK_BUTTON) {
            val pickerIndex = if (activeJob.status != MediaJobStatus.IDLE) 2 else 1
            listState.animateScrollToItem(pickerIndex)
        }
    }

    var pendingInspection by remember { mutableStateOf<MediaInspectionResult?>(null) }
    var inspectingUri by remember { mutableStateOf(false) }
    var selectedTrackIndex by remember { mutableIntStateOf(-1) }
    var autoDetectLanguage by remember { mutableStateOf(true) }
    var manualLanguageCode by remember { mutableStateOf(modelState.manualLanguageCode) }
    var qualityPreset by remember { mutableStateOf(MediaQualityPreset.ACCURATE_BEAM) }
    var showLanguageDialog by remember { mutableStateOf(false) }

    var pendingSrtContent by remember { mutableStateOf<String?>(null) }

    val srtExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip")
    ) { destUri ->
        val content = pendingSrtContent ?: return@rememberLauncherForActivityResult
        pendingSrtContent = null
        if (destUri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(destUri)?.use { os ->
                            os.write(content.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot write destination")
                    }.isSuccess
                }
                Toast.makeText(
                    context,
                    if (ok) "Saved .srt subtitle file" else "Failed to save .srt file",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        inspectingUri = true
        pendingInspection = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                MediaAudioDecoder.inspectMedia(context, uri)
            }
            inspectingUri = false
            pendingInspection = result
            selectedTrackIndex = result.firstSupportedTrack?.trackIndex ?: -1
        }
    }

    fun exportProjectSrt(project: MediaCaptionProject) {
        val srt = SrtFormatter.formatSrt(project.words)
        if (srt.isEmpty()) {
            Toast.makeText(context, "No timed words in this subtitle project", Toast.LENGTH_SHORT).show()
            return
        }
        pendingSrtContent = srt
        srtExporter.launch("${MediaCaptionRepository.suggestedSrtBaseName(project)}.srt")
    }

    fun saveProjectToHistory(project: MediaCaptionProject) {
        TranscriptRepository.saveOrUpdateSessionAsync(
            context = context,
            id = "media_${project.id}",
            createdAtMs = project.createdAtMs,
            languageCode = project.languageCode,
            sourceMode = if (project.hasVideo) "Movie/Video file" else "Audio file",
            fullText = project.fullText,
            words = project.words,
            forceEvenIfDisabled = true
        )
        Toast.makeText(context, "Saved '${project.title}' to History", Toast.LENGTH_SHORT).show()
    }

    if (showLanguageDialog) {
        LanguageSelectorDialog(
            autoDetectEnabled = autoDetectLanguage,
            currentLanguageCode = manualLanguageCode,
            installedPackFileNames = modelState.installedFileNames,
            activeDownloads = modelState.downloads,
            onSelectAutoDetect = { autoDetectLanguage = true },
            onSelectManualLanguage = { code ->
                autoDetectLanguage = false
                manualLanguageCode = code
            },
            onDownloadPackForLanguage = { code, pack ->
                autoDetectLanguage = false
                manualLanguageCode = code
                ModelDownloadManager.startDownload(context, pack)
            },
            onPauseDownload = { pack -> ModelDownloadManager.pauseOrCancelDownload(context, pack.fileName) },
            onDeletePack = { pack -> ModelDownloadManager.deletePackOrPartial(context, pack) },
            onDismiss = { showLanguageDialog = false }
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Movies & Media",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Generate offline subtitles for any video or audio file, then watch inside CapsOn or export .srt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenTour) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = "Tour Movies & Media"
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

        // Active / Recent Job Progress Card
        if (activeJob.status != MediaJobStatus.IDLE) {
            item {
                ActiveJobCard(
                    job = activeJob,
                    completedProject = activeJob.completedProjectId?.let { cid ->
                        projects.firstOrNull { it.id == cid }
                    },
                    onCancel = { MediaTranscriptionService.cancel(context) },
                    onDismiss = { MediaCaptionRepository.resetJobStatusIfFinished() },
                    onWatchCompleted = { proj -> onWatchProject(proj) }
                )
            }
        }

        // Media Picker & Pre-Job Configuration Card
        item {
            Card {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Caption a Video or Audio File",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Pick any movie, episode, lecture, or recording stored on your phone. CapsOn works in the background cleanly—even long movies take no cloud uploads.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = { mediaPicker.launch(arrayOf("video/*", "audio/*")) },
                        enabled = !activeJob.isRunning && !inspectingUri,
                        modifier = Modifier
                            .fillMaxWidth()
                            .coachTarget(tourController, TourTargetId.MOVIES_PICK_BUTTON)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (pendingInspection == null) "Choose Video or Audio File" else "Choose Another File")
                    }

                    if (inspectingUri) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Reading media tracks...", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    pendingInspection?.let { info ->
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (info.hasVideo) Icons.Rounded.VideoFile else Icons.Rounded.AudioFile,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = info.displayTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val sizeMb = String.format(Locale.US, "%.1f MB", info.fileSizeBytes / (1024.0 * 1024.0))
                                        val durText = if (info.durationMs > 0L) MediaSubtitleSync.formatDurationClock(info.durationMs) else "Unknown length"
                                        Text(
                                            text = "$durText • $sizeMb" + if (info.videoWidth > 0) " • ${info.videoWidth}x${info.videoHeight}" else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (info.audioTracks.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text("Audio Track", style = MaterialTheme.typography.labelMedium)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        info.audioTracks.forEach { track ->
                                            FilterChip(
                                                selected = selectedTrackIndex == track.trackIndex,
                                                enabled = track.decoderSupported,
                                                onClick = { selectedTrackIndex = track.trackIndex },
                                                label = { Text(track.summaryLabel) }
                                            )
                                        }
                                    }
                                }

                                if (info.errorMessage != null) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = info.errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text("Spoken Language", style = MaterialTheme.typography.labelMedium)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = autoDetectLanguage,
                                            onClick = { autoDetectLanguage = true },
                                            label = { Text("Auto-detect (TinyLID)") }
                                        )
                                        FilterChip(
                                            selected = !autoDetectLanguage,
                                            onClick = { showLanguageDialog = true },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Translate, null, Modifier.size(16.dp))
                                            },
                                            label = {
                                                Text(
                                                    if (autoDetectLanguage) {
                                                        "Pick Language..."
                                                    } else {
                                                        MilestoneRegistry.displayNameForLanguage(manualLanguageCode)
                                                    }
                                                )
                                            }
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("Accuracy & Speed", style = MaterialTheme.typography.labelMedium)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MediaQualityPreset.entries.forEach { preset ->
                                            FilterChip(
                                                selected = qualityPreset == preset,
                                                onClick = { qualityPreset = preset },
                                                label = { Text(preset.label) }
                                            )
                                        }
                                    }
                                    Text(
                                        text = qualityPreset.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("Low-Voice Sensitivity", style = MaterialTheme.typography.labelMedium)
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

                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(
                                        onClick = {
                                            MediaTranscriptionService.start(
                                                context = context,
                                                uri = info.uri,
                                                trackIndex = selectedTrackIndex,
                                                autoDetectLanguage = autoDetectLanguage,
                                                manualLanguageCode = manualLanguageCode,
                                                qualityPreset = qualityPreset
                                            )
                                            pendingInspection = null
                                        },
                                        enabled = !activeJob.isRunning && info.hasSupportedAudioTrack,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Rounded.Subtitles, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Generate Subtitles Offline")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Captioned Media Library
        item {
            Text(
                text = "Your Captioned Videos & Audio (${projects.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (projects.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Text(
                        text = "No captioned media yet. Choose any movie, show, or video above—once generated, tap Watch to enjoy it with synchronized subtitles.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(projects, key = { it.id }) { project ->
                Card {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (project.hasVideo) Icons.Rounded.VideoFile else Icons.Rounded.AudioFile,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = project.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val langName = MilestoneRegistry.displayNameForLanguage(project.languageCode)
                                val durText = MediaSubtitleSync.formatDurationClock(project.durationMs)
                                val resumeNote = if (project.lastPlaybackPositionMs > 5_000L) {
                                    " • Resume at ${MediaSubtitleSync.formatDurationClock(project.lastPlaybackPositionMs)}"
                                } else {
                                    ""
                                }
                                Text(
                                    text = "$durText • $langName • ${project.cues.size} cues$resumeNote",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { MediaCaptionRepository.deleteProject(context, project.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete project",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        if (project.fullText.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = project.fullText.take(140) + if (project.fullText.length > 140) "..." else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(onClick = { onWatchProject(project) }) {
                                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (project.hasVideo) "Watch with Subtitles" else "Play with Captions")
                            }
                            OutlinedButton(onClick = { exportProjectSrt(project) }) {
                                Icon(Icons.Rounded.Download, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save .srt")
                            }
                            OutlinedButton(onClick = { saveProjectToHistory(project) }) {
                                Icon(Icons.Rounded.BookmarkAdd, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("To History")
                            }
                            if (project.fullText.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("CapsOn Subtitles", project.fullText))
                                        Toast.makeText(context, "Copied full transcript", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy Text")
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
private fun ActiveJobCard(
    job: ActiveMediaJobState,
    completedProject: MediaCaptionProject?,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onWatchCompleted: (MediaCaptionProject) -> Unit
) {
    val containerColor = when (job.status) {
        MediaJobStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
        MediaJobStatus.COMPLETED -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    Card(colors = CardDefaults.cardColors(containerColor = containerColor)) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (job.status == MediaJobStatus.COMPLETED) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Column {
                        Text(
                            text = job.title.ifBlank { "Processing Media" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = job.statusMessage,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (job.isRunning) {
                    TextButton(
                        onClick = onCancel,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Rounded.Cancel, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel")
                    }
                } else {
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
            }

            if (job.isRunning) {
                Spacer(modifier = Modifier.height(8.dp))
                val progress = job.progressFraction
                if (progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (job.livePreviewText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "\"${job.livePreviewText}\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (completedProject != null &&
                (job.status == MediaJobStatus.COMPLETED || job.status == MediaJobStatus.CANCELLED)
            ) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(onClick = { onWatchCompleted(completedProject) }) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (completedProject.hasVideo) "Watch Movie with Subtitles" else "Play with Captions")
                }
            }
        }
    }
}
