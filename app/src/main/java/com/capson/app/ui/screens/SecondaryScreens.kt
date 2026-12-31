package com.capson.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.capson.app.audio.CaptureRepository
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.MilestoneRegistry

@Composable
fun ModelsScreen(
    preferredPacks: Set<String>,
    onEditPreferredPacks: () -> Unit
) {
    val context = LocalContext.current
    val coreExtracted = remember { CoreModelAssets.areCoreModelsExtracted(context) }
    var searchQuery by remember { mutableStateOf("") }

    val filteredPacks = remember(searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            MilestoneRegistry.allPacks
        } else {
            MilestoneRegistry.allPacks.filter { pack ->
                pack.languagesLabel.lowercase().contains(q) ||
                    pack.fileName.lowercase().contains(q) ||
                    pack.languageCodes.any { it.lowercase().contains(q) }
            }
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
            Spacer(modifier = Modifier.height(6.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Bundled Core Pipeline (Offline)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "• TinyLID (~3.7 MiB): Spoken language identification (78 languages)\n" +
                            "• Silero VAD (~1.8 MiB): Voice activity detection\n" +
                            "• TinyPAR (~0.7 MiB): Line & paragraph segmentation\n" +
                            "Status: ${if (coreExtracted) "Extracted to app storage" else "Bundled in APK (extracts on first use)"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = onEditPreferredPacks) {
                        Text("Edit Starter Language Selection (${preferredPacks.size})")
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
            Text(
                text = "On-demand pack download, progress, resume, and deletion will activate in Milestone 4.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        items(filteredPacks, key = { it.fileName }) { pack ->
            val isBookmarked = preferredPacks.contains(pack.fileName)
            Card {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pack.languagesLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${pack.fileName} • ${pack.sizeMiB} MiB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (isBookmarked) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Text(
                            text = if (isBookmarked) "Bookmarked" else "M4 Download",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
fun UpcomingMilestoneScreen(
    title: String,
    milestoneNumber: Int,
    description: String,
    plannedItems: List<String>
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Scheduled for Milestone $milestoneNumber",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                plannedItems.forEach { item ->
                    Text(
                        text = "• $item",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    onOpenLanguagePrompt: () -> Unit,
    onOpenPermissionPopup: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        CaptureRepository.ensureLoaded(context)
    }
    val captureState by CaptureRepository.state.collectAsStateWithLifecycle()
    val settings = captureState.settings

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Settings & Advanced Capture",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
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
