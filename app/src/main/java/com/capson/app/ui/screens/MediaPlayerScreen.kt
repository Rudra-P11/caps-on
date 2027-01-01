package com.capson.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionDisabled
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.capson.app.history.SrtCue
import com.capson.app.history.SrtFormatter
import com.capson.app.media.MediaCaptionProject
import com.capson.app.media.MediaCaptionRepository
import com.capson.app.media.MediaSubtitleSync
import com.capson.app.models.MilestoneRegistry
import com.capson.app.overlay.CaptionBgWidthMode
import com.capson.app.overlay.CaptionFontFamily
import com.capson.app.overlay.CaptionStyleConfig
import com.capson.app.overlay.CaptionTextAlign
import com.capson.app.overlay.OverlayRepository
import kotlinx.coroutines.delay
import java.util.Locale

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(UnstableApi::class)
@ExperimentalLayoutApi
@Composable
fun MediaPlayerScreen(
    project: MediaCaptionProject,
    onBack: () -> Unit,
    onExportSrt: (MediaCaptionProject) -> Unit,
    onSaveToHistory: (MediaCaptionProject) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val rootView = LocalView.current

    LaunchedEffect(Unit) {
        OverlayRepository.ensureLoaded(context)
        MediaCaptionRepository.ensureLoaded(context)
    }

    val overlayState by OverlayRepository.state.collectAsStateWithLifecycle()
    val allProjects by MediaCaptionRepository.projects.collectAsStateWithLifecycle()
    val liveProject = remember(project.id, allProjects) {
        allProjects.firstOrNull { it.id == project.id } ?: project
    }
    val captionStyle = overlayState.captionStyle
    val cues = remember(liveProject.id, liveProject.words) { liveProject.cues }
    var editingCue by remember { mutableStateOf<SrtCue?>(null) }

    var isFullscreen by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var subtitlesEnabled by remember { mutableStateOf(true) }
    var subtitleOffsetMs by remember(project.id) { mutableLongStateOf(project.subtitleOffsetMs) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    var positionMs by remember(project.id) { mutableLongStateOf(project.lastPlaybackPositionMs) }
    var totalDurationMs by remember(project.id) { mutableLongStateOf(project.durationMs.coerceAtLeast(1L)) }
    var isPlaying by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var cueQuery by remember { mutableStateOf("") }

    val exoPlayer = remember(project.id) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(project.sourceUriString)))
            if (project.lastPlaybackPositionMs > 0L) {
                seekTo(project.lastPlaybackPositionMs)
            }
            prepare()
            playWhenReady = true
        }
    }

    BackHandler {
        if (isFullscreen) {
            isFullscreen = false
        } else {
            onBack()
        }
    }

    // Handle fullscreen landscape orientation & system bars cleanly.
    DisposableEffect(isFullscreen) {
        val activity = context.findActivity()
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, rootView) }
        if (isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Player listener & lifecycle cleanup.
    DisposableEffect(exoPlayer, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = exoPlayer.duration
                if (dur > 0L) totalDurationMs = dur
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = "Unable to open this video file (${error.errorCodeName}). You can still search or export its subtitles below."
            }
        }
        val lifecycleObs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                exoPlayer.pause()
            }
        }
        exoPlayer.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObs)

        onDispose {
            MediaCaptionRepository.updatePlaybackStateAsync(
                context = context,
                projectId = project.id,
                positionMs = exoPlayer.currentPosition,
                subtitleOffsetMs = subtitleOffsetMs
            )
            exoPlayer.removeListener(listener)
            lifecycleOwner.lifecycle.removeObserver(lifecycleObs)
            exoPlayer.release()
        }
    }

    // High-frequency subtitle polling & periodic bookmark saving.
    LaunchedEffect(exoPlayer) {
        var saveCounter = 0
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration
            if (dur > 0L) totalDurationMs = dur
            saveCounter++
            if (saveCounter >= 100) { // ~5 seconds
                saveCounter = 0
                MediaCaptionRepository.updatePlaybackStateAsync(
                    context = context,
                    projectId = project.id,
                    positionMs = positionMs,
                    subtitleOffsetMs = subtitleOffsetMs
                )
            }
            delay(50L)
        }
    }

    // Auto-hide controls after inactivity while video plays.
    LaunchedEffect(showControls, isPlaying) {
        if (showControls && isPlaying && project.hasVideo) {
            delay(3_200L)
            showControls = false
        }
    }

    val activeCue = remember(cues, positionMs, subtitleOffsetMs, subtitlesEnabled) {
        if (!subtitlesEnabled) null else MediaSubtitleSync.findActiveCue(cues, positionMs, subtitleOffsetMs)
    }

    editingCue?.let { cue ->
        var draftText by remember(cue.index, cue.text) { mutableStateOf(cue.text) }
        AlertDialog(
            onDismissRequest = { editingCue = null },
            title = {
                Text(
                    text = "Edit Subtitle (${SrtFormatter.formatTimestamp(cue.startSec).substringBefore(',')})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    minLines = 2,
                    maxLines = 5,
                    label = { Text("Subtitle Dialogue") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = {
                TextButton(onClick = { editingCue = null }) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        MediaCaptionRepository.updateCueText(
                            context = context,
                            projectId = liveProject.id,
                            cueIndex = cue.index,
                            newText = draftText
                        )
                        editingCue = null
                    }
                ) {
                    Text("Save Line")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isFullscreen) Color.Black else MaterialTheme.colorScheme.background)
    ) {
        // Video / Audio Theater Viewport
        Box(
            modifier = if (isFullscreen) {
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { showControls = !showControls }
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { showControls = !showControls }
            }
        ) {
            if (project.hasVideo && playerError == null) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            player = exoPlayer
                        }
                    },
                    update = { pv ->
                        if (pv.player !== exoPlayer) {
                            pv.player = exoPlayer
                        }
                    }
                )
            } else {
                // Audio-only theater or fallback display
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = Color(0xFF93C5FD),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = playerError ?: project.title,
                        color = if (playerError != null) Color(0xFFFCA5A5) else Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Live Synchronized Subtitle Overlay (Styled using user's CapsOn Style preferences)
            if (subtitlesEnabled && activeCue != null) {
                PlayerSubtitleBadge(
                    text = activeCue.text,
                    style = captionStyle,
                    isFullscreen = isFullscreen,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            horizontal = captionStyle.horizontalMarginDp.dp,
                            vertical = if (showControls) 56.dp else if (isFullscreen) 24.dp else 14.dp
                        )
                )
            }

            // Custom Sleek HUD Overlay
            if (showControls || playerError != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                        .padding(10.dp)
                ) {
                    // Top bar: Back, Title, Subtitles toggle, Fullscreen toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (isFullscreen) isFullscreen = false else onBack()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = liveProject.title,
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${MilestoneRegistry.displayNameForLanguage(liveProject.languageCode)} • ${cues.size} cues",
                                color = Color(0xFFCBD5E1),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        IconButton(onClick = { subtitlesEnabled = !subtitlesEnabled }) {
                            Icon(
                                imageVector = if (subtitlesEnabled) {
                                    Icons.Rounded.ClosedCaption
                                } else {
                                    Icons.Rounded.ClosedCaptionDisabled
                                },
                                contentDescription = "Toggle subtitles",
                                tint = if (subtitlesEnabled) Color(0xFF93C5FD) else Color.White.copy(alpha = 0.6f)
                            )
                        }
                        IconButton(
                            onClick = {
                                val nextSpeed = when {
                                    playbackSpeed < 1.15f -> 1.25f
                                    playbackSpeed < 1.4f -> 1.5f
                                    playbackSpeed < 1.8f -> 2.0f
                                    else -> 1.0f
                                }
                                playbackSpeed = nextSpeed
                                exoPlayer.setPlaybackSpeed(nextSpeed)
                            }
                        ) {
                            Text(
                                text = "${playbackSpeed}x",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (project.hasVideo) {
                            IconButton(onClick = { isFullscreen = !isFullscreen }) {
                                Icon(
                                    imageVector = if (isFullscreen) {
                                        Icons.Rounded.FullscreenExit
                                    } else {
                                        Icons.Rounded.Fullscreen
                                    },
                                    contentDescription = "Fullscreen",
                                    tint = Color.White
                                )
                            }
                        }
                    }

                    // Center transport controls (-10s / Play-Pause / +10s)
                    if (playerError == null) {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay10,
                                    contentDescription = "Rewind 10s",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.22f),
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = Color.White,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(totalDurationMs))
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Forward10,
                                    contentDescription = "Forward 10s",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        // Bottom timeline slider
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = MediaSubtitleSync.formatDurationClock(positionMs),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall
                            )
                            Slider(
                                value = positionMs.toFloat().coerceIn(0f, totalDurationMs.toFloat()),
                                onValueChange = { next ->
                                    positionMs = next.toLong()
                                    exoPlayer.seekTo(next.toLong())
                                },
                                valueRange = 0f..totalDurationMs.toFloat().coerceAtLeast(1f),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            )
                            Text(
                                text = MediaSubtitleSync.formatDurationClock(totalDurationMs),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }

        if (!isFullscreen) {
            // Below-video tools & interactive timestamped cue script
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(onClick = { onExportSrt(liveProject) }) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save .srt")
                    }
                    OutlinedButton(onClick = { onSaveToHistory(liveProject) }) {
                        Icon(Icons.Rounded.BookmarkAdd, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy to History")
                    }
                    FilterChip(
                        selected = subtitleOffsetMs != 0L,
                        onClick = { subtitleOffsetMs = 0L },
                        label = {
                            val sec = subtitleOffsetMs / 1000.0
                            Text(
                                if (subtitleOffsetMs == 0L) "Sync 0.0s"
                                else String.format(Locale.US, "Sync %+.2fs (reset)", sec)
                            )
                        }
                    )
                    TextButton(onClick = { subtitleOffsetMs -= 250L }) { Text("-0.25s") }
                    TextButton(onClick = { subtitleOffsetMs += 250L }) { Text("+0.25s") }
                }

                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = cueQuery,
                    onValueChange = { cueQuery = it },
                    singleLine = true,
                    placeholder = { Text("Search movie dialogue...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                val filteredCues = remember(cues, cueQuery) {
                    if (cueQuery.isBlank()) {
                        cues
                    } else {
                        cues.filter { it.text.contains(cueQuery.trim(), ignoreCase = true) }
                    }
                }
                val listState = rememberLazyListState()
                val activeCueListIdx = remember(filteredCues, activeCue) {
                    activeCue?.let { active -> filteredCues.indexOfFirst { it.index == active.index } } ?: -1
                }
                LaunchedEffect(activeCueListIdx, cueQuery) {
                    if (cueQuery.isBlank() && activeCueListIdx >= 0) {
                        val firstVis = listState.firstVisibleItemIndex
                        val lastVis = firstVis + listState.layoutInfo.visibleItemsInfo.size
                        if (activeCueListIdx < firstVis || activeCueListIdx >= lastVis) {
                            listState.animateScrollToItem((activeCueListIdx - 1).coerceAtLeast(0))
                        }
                    }
                }

                if (filteredCues.isEmpty()) {
                    Text(
                        text = if (cues.isEmpty()) "No spoken dialogue was detected in this file." else "No matching subtitle lines.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(filteredCues, key = { _, item -> item.index }) { _, cue ->
                            val isActive = activeCue?.index == cue.index
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isActive) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val targetMs = ((cue.startSec * 1000f).toLong() + subtitleOffsetMs).coerceAtLeast(0L)
                                        positionMs = targetMs
                                        exoPlayer.seekTo(targetMs)
                                        if (!exoPlayer.isPlaying && playerError == null) {
                                            exoPlayer.play()
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 7.dp, bottom = 7.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = SrtFormatter.formatTimestamp(cue.startSec).substringBefore(','),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = cue.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { editingCue = cue },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "Edit subtitle line",
                                            modifier = Modifier.size(16.dp),
                                            tint = if (isActive) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerSubtitleBadge(
    text: String,
    style: CaptionStyleConfig,
    isFullscreen: Boolean,
    modifier: Modifier = Modifier
) {
    val bgColor = if (style.backgroundTransparent) {
        Color.Transparent
    } else {
        Color(style.backgroundColorArgb).copy(alpha = style.effectiveBackgroundOpacity)
    }
    val txtColor = Color(style.textColorArgb).copy(alpha = style.textOpacity)
    val fontFamily = when (style.fontFamily) {
        CaptionFontFamily.SANS_SERIF -> FontFamily.SansSerif
        CaptionFontFamily.SERIF -> FontFamily.Serif
        CaptionFontFamily.MONOSPACE -> FontFamily.Monospace
        CaptionFontFamily.CASUAL -> FontFamily.SansSerif
    }
    val fontWeight = if (style.isBold) FontWeight.Bold else FontWeight(style.fontWeight.weightValue)
    val fontStyle = if (style.isItalic) FontStyle.Italic else FontStyle.Normal
    val scaledSize = if (isFullscreen) style.fontSizeSp.sp else (style.fontSizeSp * 0.88f).coerceAtLeast(12f).sp
    val textAlign = when (style.textAlignment) {
        CaptionTextAlign.LEFT -> TextAlign.Start
        CaptionTextAlign.CENTER -> TextAlign.Center
        CaptionTextAlign.RIGHT -> TextAlign.End
    }
    val shadow = if (style.textShadowEnabled) {
        Shadow(
            color = Color.Black.copy(alpha = 0.88f),
            offset = Offset(0f, 2f),
            blurRadius = style.textShadowRadius
        )
    } else {
        null
    }

    Box(
        modifier = modifier
            .then(
                if (style.backgroundWidthMode == CaptionBgWidthMode.FILL_MAX_WIDTH) {
                    Modifier.fillMaxWidth(style.maxWidthPercent / 100f)
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(style.cornerRadiusDp.dp))
            .background(bgColor)
            .padding(horizontal = style.paddingHorizontalDp.dp, vertical = style.paddingVerticalDp.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = txtColor,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                fontSize = scaledSize,
                letterSpacing = style.letterSpacingEm.sp,
                lineHeight = scaledSize * style.lineSpacingMultiplier,
                textAlign = textAlign,
                shadow = shadow
            ),
            maxLines = style.maxLines.coerceIn(1, 4),
            overflow = TextOverflow.Ellipsis
        )
    }
}
