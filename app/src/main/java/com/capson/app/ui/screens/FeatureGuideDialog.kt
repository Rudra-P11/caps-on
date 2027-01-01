package com.capson.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class GuideItem(
    val stepNumber: String,
    val title: String,
    val description: String,
    val icon: ImageVector
)

private val capsonFeatureGuideItems = listOf(
    GuideItem(
        stepNumber = "1",
        title = "Live Subtitles Over Any App",
        description = "Tap Start Live Captions, then switch to YouTube, Reels, streams, or games. Subtitles appear directly in your cinema bar.",
        icon = Icons.Rounded.Subtitles
    ),
    GuideItem(
        stepNumber = "2",
        title = "Floating CC Button",
        description = "Tap the draggable CC bubble anytime to Pause, Hide subtitles, Unlock & move the box, or switch languages without leaving your video.",
        icon = Icons.Rounded.TouchApp
    ),
    GuideItem(
        stepNumber = "3",
        title = "Works Without Overlay Too",
        description = "Even if your phone blocks floating windows, CapsOn streams smooth subtitles in the Home Live Reader & full-screen Theater Mode.",
        icon = Icons.Rounded.Layers
    ),
    GuideItem(
        stepNumber = "4",
        title = "Offline Movie & .srt Generator",
        description = "Open the Movies tab to pick any video or audio file on your phone, generate complete subtitles once, and watch with built-in player or save .srt.",
        icon = Icons.Rounded.Movie
    ),
    GuideItem(
        stepNumber = "5",
        title = "Style & Quiet-Voice Boost",
        description = "Customize fonts, 1-line ticker or 2-line roll-up in Style. If dialogue is soft, switch Sensitivity to Sensitive or Whisper Boost.",
        icon = Icons.Rounded.Tune
    )
)

@Composable
fun FeatureGuideDialog(
    isFirstTimeWelcome: Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = if (isFirstTimeWelcome) "Welcome to CapsOn" else "Quick Feature Guide",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "5 simple ways to use private offline captions",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 390.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                capsonFeatureGuideItems.forEach { item ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = item.stepNumber,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(if (isFirstTimeWelcome) "Continue Setup" else "Got It")
            }
        }
    )
}
