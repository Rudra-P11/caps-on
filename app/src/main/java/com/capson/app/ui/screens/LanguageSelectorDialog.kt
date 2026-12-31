package com.capson.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
    onPauseDownload: (TinyAsrPackEntry) -> Unit = {},
    onDeletePack: (TinyAsrPackEntry) -> Unit = {},
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    val allCodes = remember(search) {
        val q = search.trim().lowercase()
        MilestoneRegistry.orderedLanguageCodes.filter { code ->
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
                            text = "Detects spoken language automatically and downloads only if needed",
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
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(allCodes, key = { it }) { code ->
                        val resolved = MilestoneRegistry.resolvePackForLanguage(code, installedPackFileNames)
                        val isSelected = !autoDetectEnabled &&
                            MilestoneRegistry.codeMatches(currentLanguageCode, code)
                        val pack = resolved?.pack
                        val download = pack?.let { activeDownloads[it.fileName] }
                        val isActivelyDownloading = download != null && (
                            download.stage == DownloadStage.QUEUED ||
                                download.stage == DownloadStage.DOWNLOADING ||
                                download.stage == DownloadStage.DECOMPRESSING ||
                                download.stage == DownloadStage.VERIFYING
                            )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (resolved != null && resolved.isAlreadyInstalled) {
                                        onSelectManualLanguage(code)
                                        onDismiss()
                                    } else if (pack != null && !isActivelyDownloading) {
                                        onDownloadPackForLanguage(code, pack)
                                    } else {
                                        onSelectManualLanguage(code)
                                    }
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        onSelectManualLanguage(code)
                                        if (resolved?.isAlreadyInstalled == true) {
                                            onDismiss()
                                        }
                                    }
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 6.dp)
                                ) {
                                    val defaultTag = if (code.equals("en", ignoreCase = true)) " • Default" else ""
                                    Text(
                                        text = "${MilestoneRegistry.displayNameForLanguage(code)} ($code)$defaultTag",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    val packInfo = when {
                                        resolved == null -> "No pack"
                                        resolved.isAlreadyInstalled -> {
                                            if (resolved.pack.fileName == "en-es-it-pt.tzf.gz" &&
                                                !code.equals("en", ignoreCase = true)
                                            ) {
                                                "Installed (shares English pack ${resolved.pack.tzfFileName})"
                                            } else {
                                                "Installed (${resolved.pack.tzfFileName})"
                                            }
                                        }
                                        download?.stage == DownloadStage.QUEUED -> "Preparing download..."
                                        download?.stage == DownloadStage.DOWNLOADING ->
                                            "Downloading ${(download.progressFraction * 100).toInt()}% (${resolved.pack.sizeMiB} MiB)"
                                        download?.stage == DownloadStage.DECOMPRESSING -> "Unpacking model..."
                                        download?.stage == DownloadStage.VERIFYING -> "Verifying model..."
                                        download?.stage == DownloadStage.PAUSED ->
                                            "Paused ${(download.progressFraction * 100).toInt()}% • ${resolved.pack.fileName}"
                                        download?.stage == DownloadStage.FAILED ->
                                            "Failed: ${download.errorMessage ?: "Network error"}"
                                        code.equals("en", ignoreCase = true) ->
                                            "${resolved.pack.fileName} (${resolved.pack.sizeMiB} MiB • tinyasr English pack)"
                                        else -> "${resolved.pack.fileName} (${resolved.pack.sizeMiB} MiB)"
                                    }
                                    Text(
                                        text = packInfo,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = when {
                                            resolved?.isAlreadyInstalled == true -> MaterialTheme.colorScheme.secondary
                                            download?.stage == DownloadStage.FAILED -> MaterialTheme.colorScheme.error
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                if (resolved != null && pack != null) {
                                    when {
                                        resolved.isAlreadyInstalled -> {
                                            IconButton(onClick = { onDeletePack(pack) }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Delete,
                                                    contentDescription = "Delete ${pack.fileName}",
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                        download?.stage == DownloadStage.DOWNLOADING -> {
                                            OutlinedButton(
                                                onClick = { onPauseDownload(pack) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text("Pause")
                                            }
                                        }
                                        isActivelyDownloading -> {
                                            Text(
                                                text = "...",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp)
                                            )
                                        }
                                        else -> {
                                            val buttonLabel = when (download?.stage) {
                                                DownloadStage.PAUSED -> "Resume"
                                                DownloadStage.FAILED -> "Retry"
                                                else -> "Get"
                                            }
                                            FilledTonalButton(
                                                onClick = { onDownloadPackForLanguage(code, pack) },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                            ) {
                                                Text(buttonLabel)
                                            }
                                        }
                                    }
                                }
                            }
                            if (isActivelyDownloading && download != null) {
                                if (download.stage == DownloadStage.DOWNLOADING) {
                                    LinearProgressIndicator(
                                        progress = { download.progressFraction.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 48.dp, end = 8.dp, top = 2.dp)
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 48.dp, end = 8.dp, top = 2.dp)
                                    )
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
