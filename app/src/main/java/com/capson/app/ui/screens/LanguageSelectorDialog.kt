package com.capson.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.capson.app.models.ActiveDownloadState
import com.capson.app.models.DownloadStage
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.TinyAsrPackEntry

@Composable
fun LanguageSelectorDialog(
    autoDetectEnabled: Boolean,
    currentLanguageCode: String,
    installedPackFileNames: Set<String>,
    activeDownloads: Map<String, ActiveDownloadState> = emptyMap(),
    onSelectAutoDetect: () -> Unit,
    onSelectManualLanguage: (String) -> Unit,
    onDownloadPackForLanguage: (code: String, pack: TinyAsrPackEntry) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    val allCodes = remember(search) {
        val q = search.trim().lowercase()
        MilestoneRegistry.allCandidateCodes.filter { code ->
            q.isEmpty() ||
                code.lowercase().contains(q) ||
                MilestoneRegistry.displayNameForLanguage(code).lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Select Language & Model",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectAutoDetect()
                            onDismiss()
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = autoDetectEnabled,
                        onClick = {
                            onSelectAutoDetect()
                            onDismiss()
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Automatic Detection (TinyLID)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Detects spoken language automatically and reuses or downloads the needed pack",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search 75 languages (e.g. English, Hindi, Japanese)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 270.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(allCodes, key = { it }) { code ->
                        val resolved = MilestoneRegistry.resolvePackForLanguage(code, installedPackFileNames)
                        val isSelected = !autoDetectEnabled &&
                            MilestoneRegistry.codeMatches(currentLanguageCode, code)
                        val pack = resolved?.pack
                        val download = pack?.let { activeDownloads[it.fileName] }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (resolved != null && !resolved.isAlreadyInstalled && pack != null) {
                                        onDownloadPackForLanguage(code, pack)
                                    } else {
                                        onSelectManualLanguage(code)
                                    }
                                    onDismiss()
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    onSelectManualLanguage(code)
                                    onDismiss()
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${MilestoneRegistry.displayNameForLanguage(code)} ($code)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                val packInfo = when {
                                    resolved == null -> "No pack"
                                    resolved.isAlreadyInstalled -> "Installed (${resolved.pack.tzfFileName})"
                                    download != null && download.stage == DownloadStage.DOWNLOADING ->
                                        "Downloading ${(download.progressFraction * 100).toInt()}%"
                                    else -> "${resolved.pack.fileName} (${resolved.pack.sizeMiB} MiB)"
                                }
                                Text(
                                    text = packInfo,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (resolved?.isAlreadyInstalled == true) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            if (resolved != null && !resolved.isAlreadyInstalled && pack != null && download == null) {
                                FilledTonalButton(
                                    onClick = {
                                        onDownloadPackForLanguage(code, pack)
                                        onDismiss()
                                    }
                                ) {
                                    Text("Get")
                                }
                            }
                        }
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
