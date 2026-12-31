package com.capson.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.capson.app.BuildConfig
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.DeviceCompatibility
import com.capson.app.models.MilestoneRegistry
import com.capson.app.nativebridge.CoreAssetSelfTestResult
import com.capson.app.nativebridge.EngineInfo
import com.capson.app.nativebridge.TinyAsrNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    preferredPacks: Set<String>,
    onOpenLanguagePrompt: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var deviceSnapshot by remember { mutableStateOf(DeviceCompatibility.inspect(context)) }
    val engineInfoResult = remember { TinyAsrNative.getEngineInfo() }
    var isTestingEngine by remember { mutableStateOf(false) }
    var selfTestResult by remember { mutableStateOf<CoreAssetSelfTestResult?>(null) }
    var selfTestError by remember { mutableStateOf<String?>(null) }
    var extractedFreshly by remember { mutableStateOf<Boolean?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                deviceSnapshot = DeviceCompatibility.inspect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun runSelfTest() {
        if (isTestingEngine) return
        isTestingEngine = true
        selfTestError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val paths = CoreModelAssets.ensureExtracted(context)
                    val result = TinyAsrNative.verifyCoreAssets(
                        vadPath = paths.vadFile.absolutePath,
                        lidPath = paths.lidFile.absolutePath,
                        paraPath = paths.paraFile.absolutePath
                    )
                    Pair(paths.extractedFreshly, result)
                }
            }
            outcome.onSuccess { (fresh, res) ->
                extractedFreshly = fresh
                selfTestResult = res
                if (!res.ok) {
                    selfTestError = res.errorMessage ?: "Native verification failed"
                }
            }.onFailure { err ->
                selfTestError = err.message ?: err.javaClass.simpleName
            }
            isTestingEngine = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "CapsOn",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = "Milestone ${BuildConfig.MILESTONE_NUMBER} • v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Offline on-device live captions powered by TinyASR & TinyLID. " +
                            "Milestone 1 validates the native Rust arm64-v8a JNI runtime, bundled core models, " +
                            "and Android compatibility on your physical device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        item {
            NativeEngineCard(
                engineInfoResult = engineInfoResult,
                isTesting = isTestingEngine,
                extractedFreshly = extractedFreshly,
                selfTestResult = selfTestResult,
                selfTestError = selfTestError,
                onRunSelfTest = ::runSelfTest
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Device & Permission Readiness",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    StatusRow(
                        label = "Device",
                        value = "${deviceSnapshot.manufacturer} ${deviceSnapshot.model} (Android ${deviceSnapshot.androidRelease}, API ${deviceSnapshot.sdkInt})"
                    )
                    StatusRow(
                        label = "CPU ABI",
                        value = if (deviceSnapshot.supportsArm64) {
                            "arm64-v8a supported (${deviceSnapshot.supportedAbis.joinToString()})"
                        } else {
                            "Unsupported ABI (${deviceSnapshot.supportedAbis.joinToString()})"
                        },
                        isPositive = deviceSnapshot.supportsArm64
                    )
                    StatusRow(
                        label = "Overlay Permission (M2)",
                        value = if (deviceSnapshot.hasOverlayPermission) "Granted" else "Not granted yet",
                        isPositive = deviceSnapshot.hasOverlayPermission
                    )
                    StatusRow(
                        label = "Audio Permission (M3)",
                        value = if (deviceSnapshot.hasRecordAudioPermission) "Granted" else "Not granted yet",
                        isPositive = deviceSnapshot.hasRecordAudioPermission
                    )
                    StatusRow(
                        label = "Battery Exemption",
                        value = if (deviceSnapshot.isIgnoringBatteryOptimizations) "Unrestricted" else "Optimized",
                        isPositive = deviceSnapshot.isIgnoringBatteryOptimizations
                    )

                    if (deviceSnapshot.isSamsungDevice) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Samsung One UI Note: Ensure CapsOn is not placed in Sleeping or Deep Sleeping apps so long captioning sessions stay alive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { DeviceCompatibility.openBatteryOptimizationSettings(context) }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BatteryChargingFull,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Battery Settings")
                        }
                        OutlinedButton(onClick = onOpenLanguagePrompt) {
                            Text(
                                if (preferredPacks.isEmpty()) "Pick Languages" else "Languages (${preferredPacks.size})"
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Implementation Roadmap",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(MilestoneRegistry.milestones, key = { it.number }) { item ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (item.isComplete) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (item.isComplete) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "M${item.number}: ${item.title}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun NativeEngineCard(
    engineInfoResult: Result<EngineInfo>,
    isTesting: Boolean,
    extractedFreshly: Boolean?,
    selfTestResult: CoreAssetSelfTestResult?,
    selfTestError: String?,
    onRunSelfTest: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Native TinyASR & TinyLID Engine",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            engineInfoResult.onSuccess { info ->
                StatusRow("JNI Library", "Loaded (libtinyasr_jni.so • ${info.nativeArch})", isPositive = true)
                StatusRow("TinyASR API Version", "v${info.tinyasrApiVersion} (${info.expectedSampleRate} Hz PCM f32)")
            }.onFailure { err ->
                StatusRow("JNI Library", "Failed: ${err.message}", isPositive = false)
            }

            if (selfTestResult != null && selfTestResult.ok) {
                Spacer(modifier = Modifier.height(6.dp))
                StatusRow(
                    "Core Models Verified",
                    "TinyLID (${selfTestResult.lidLanguagesCount} langs, VAD=${selfTestResult.lidHasVad}), " +
                        "TinyPAR TPAR4 (${selfTestResult.paraBytes / 1024} KB), ${selfTestResult.elapsedMs} ms" +
                        if (extractedFreshly == true) " [freshly extracted]" else " [cached]",
                    isPositive = true
                )
            } else if (selfTestError != null) {
                Spacer(modifier = Modifier.height(6.dp))
                StatusRow("Self-Test Error", selfTestError, isPositive = false)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onRunSelfTest,
                enabled = !isTesting && TinyAsrNative.isLibraryLoaded
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verifying Native Runtime...")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Run Native Engine Self-Test")
                }
            }
        }
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    isPositive: Boolean? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = when (isPositive) {
                true -> MaterialTheme.colorScheme.secondary
                false -> MaterialTheme.colorScheme.error
                null -> MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f)
        )
    }
}
