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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import com.capson.app.models.MilestoneRegistry

@Composable
fun FirstLaunchLanguageDialog(
    initialSelectedPacks: Set<String>,
    onConfirmSelection: (Set<String>) -> Unit,
    onSkipWithAutoDetect: () -> Unit
) {
    val starterPacks = remember { MilestoneRegistry.allPacks.filter { it.isSuggestedStarter } }
    var selected by remember(initialSelectedPacks) {
        mutableStateOf(
            if (initialSelectedPacks.isEmpty()) setOf("en-es-it-pt.tzf.gz") else initialSelectedPacks
        )
    }

    AlertDialog(
        onDismissRequest = onSkipWithAutoDetect,
        title = {
            Text(
                text = "Default Language (Optional)",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column {
                Text(
                    text = "English is set as the default language (TinyASR bundles English inside a single 30.7 MiB pack). " +
                        "Bookmark any packs you want ready on the Models screen, or skip and download on demand anytime.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(starterPacks, key = { it.fileName }) { pack ->
                        val checked = selected.contains(pack.fileName)
                        val title = if (pack.fileName == "en-es-it-pt.tzf.gz") {
                            "English (Default • shared es/it/pt)"
                        } else {
                            pack.languagesLabel
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (checked) {
                                        selected - pack.fileName
                                    } else {
                                        selected + pack.fileName
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { nowChecked ->
                                    selected = if (nowChecked) {
                                        selected + pack.fileName
                                    } else {
                                        selected - pack.fileName
                                    }
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${pack.fileName} • ${pack.sizeMiB} MiB",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onSkipWithAutoDetect) {
                Text("Skip (Auto-detect)")
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirmSelection(selected) }) {
                Text(if (selected.isEmpty()) "Continue" else "Save (${selected.size})")
            }
        }
    )
}
