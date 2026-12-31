package com.capson.app.ui.screens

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
    onRequestBatteryUnrestricted: () -> Unit,
    onDismiss: () -> Unit
) {
    val nextAction: Pair<String, () -> Unit>? = when {
        !snapshot.hasRecordAudioPermission -> "Grant Audio Permission" to onGrantRecordAudio
        snapshot.requiresNotificationRuntimePermission && !snapshot.hasNotificationPermission ->
            "Grant Notification Permission" to onGrantNotifications
        !snapshot.hasOverlayPermission -> "Enable Overlay Switch" to onGrantOverlay
        !snapshot.isIgnoringBatteryOptimizations -> "Allow Background Running" to onRequestBatteryUnrestricted
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Quick Permission Setup",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Grant these once so CapsOn can capture eligible app audio and display floating subtitles cleanly. " +
                        "(System screen/audio capture consent is asked per session when you press Start Captions.)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                PermissionDialogItem(
                    title = "1. Audio Capture (In-app popup)",
                    description = "Required by Android for internal playback capture.",
                    granted = snapshot.hasRecordAudioPermission,
                    onClick = onGrantRecordAudio
                )

                if (snapshot.requiresNotificationRuntimePermission) {
                    PermissionDialogItem(
                        title = "2. Notifications (In-app popup)",
                        description = "Shows persistent capture & overlay controls.",
                        granted = snapshot.hasNotificationPermission,
                        onClick = onGrantNotifications
                    )
                }

                PermissionDialogItem(
                    title = if (snapshot.requiresNotificationRuntimePermission) {
                        "3. Display Over Other Apps (System toggle)"
                    } else {
                        "2. Display Over Other Apps (System toggle)"
                    },
                    description = "Android opens CapsOn's single overlay switch — toggle it on and press Back.",
                    granted = snapshot.hasOverlayPermission,
                    onClick = onGrantOverlay
                )

                PermissionDialogItem(
                    title = if (snapshot.requiresNotificationRuntimePermission) {
                        "4. Unrestricted Battery (Optional popup)"
                    } else {
                        "3. Unrestricted Battery (Optional popup)"
                    },
                    description = "Recommended on Samsung One UI so long videos stay uninterrupted.",
                    granted = snapshot.isIgnoringBatteryOptimizations,
                    onClick = onRequestBatteryUnrestricted
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (snapshot.areCorePermissionsGranted) "Done" else "Skip for now")
            }
        },
        confirmButton = {
            if (nextAction != null) {
                Button(onClick = nextAction.second) {
                    Text(nextAction.first)
                }
            } else {
                Button(onClick = onDismiss) {
                    Text("All Set")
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
                Text("Grant")
            }
        }
    }
}
