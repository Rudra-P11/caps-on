package com.capson.app.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.capson.app.models.DeviceCompatibilitySnapshot

@Composable
fun PermissionSetupDialog(
    snapshot: DeviceCompatibilitySnapshot,
    onGrantRecordAudio: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantOverlay: () -> Unit,
    onOpenAppInfo: () -> Unit = {},
    onRequestBatteryUnrestricted: () -> Unit,
    onDismiss: () -> Unit
) {
    val nextRequired: Pair<String, () -> Unit>? = when {
        !snapshot.hasRecordAudioPermission -> "Allow Audio Capture" to onGrantRecordAudio
        snapshot.requiresNotificationRuntimePermission && !snapshot.hasNotificationPermission ->
            "Allow Notifications" to onGrantNotifications
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Quick Setup",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "CapsOn processes all speech strictly on your phone. Grant audio access below to start captioning videos and streams.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                PermissionDialogItem(
                    title = "Audio Capture (Required)",
                    description = "Allows Android to stream eligible app playback audio locally.",
                    granted = snapshot.hasRecordAudioPermission,
                    actionLabel = "Allow",
                    onClick = onGrantRecordAudio
                )

                if (snapshot.requiresNotificationRuntimePermission) {
                    PermissionDialogItem(
                        title = "Notifications (Required)",
                        description = "Shows quick pause/stop controls while live captions run.",
                        granted = snapshot.hasNotificationPermission,
                        actionLabel = "Allow",
                        onClick = onGrantNotifications
                    )
                }

                PermissionDialogItem(
                    title = "Floating Subtitles Over Apps (Optional)",
                    description = "Lets subtitles float over YouTube, movies, or games. In-app live captions still work if skipped.",
                    granted = snapshot.hasOverlayPermission,
                    actionLabel = "Enable",
                    onClick = onGrantOverlay
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !snapshot.hasOverlayPermission) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Android 13–15 Sideload Note: If 'Display over other apps' is greyed out as a restricted setting, open App Info → top-right ⋮ menu → Allow restricted settings.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = onOpenAppInfo) {
                                Text("Open App Info")
                            }
                        }
                    }
                }

                PermissionDialogItem(
                    title = "Unrestricted Background Battery (Recommended)",
                    description = if (snapshot.isSamsungDevice) {
                        "Open App Info → Battery → select Unrestricted so Samsung One UI never pauses long captions."
                    } else {
                        "Open App Info → Battery → select Unrestricted so live captions stay active on long videos."
                    },
                    granted = snapshot.isIgnoringBatteryOptimizations,
                    actionLabel = "App Info",
                    onClick = onRequestBatteryUnrestricted
                )
            }
        },
        dismissButton = {
            if (nextRequired != null) {
                TextButton(onClick = onDismiss) {
                    Text("Not Now")
                }
            } else if (!snapshot.hasOverlayPermission) {
                TextButton(onClick = onGrantOverlay) {
                    Text("Overlay Settings")
                }
            }
        },
        confirmButton = {
            if (nextRequired != null) {
                Button(onClick = nextRequired.second) {
                    Text(nextRequired.first)
                }
            } else {
                Button(onClick = onDismiss) {
                    Text("Continue")
                }
            }
        }
    )
}

@Composable
private fun PermissionDialogItem(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (granted) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!granted) {
            TextButton(onClick = onClick) {
                Text(actionLabel)
            }
        }
    }
}
