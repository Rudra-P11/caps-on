package com.capson.app.diagnostics

import android.content.Context
import com.capson.app.BuildConfig
import com.capson.app.audio.AsrPreferencesRepository
import com.capson.app.audio.CaptureRepository
import com.capson.app.models.DeviceCompatibility
import com.capson.app.models.ModelDownloadManager
import com.capson.app.overlay.OverlayRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DiagnosticLogEntry(
    val timestampMs: Long,
    val tag: String,
    val message: String,
    val isError: Boolean = false
)

object DiagnosticLogRepository {
    private const val MAX_ENTRIES = 250
    private val entries = ArrayDeque<DiagnosticLogEntry>(MAX_ENTRIES)
    private val lock = Any()

    private val _logs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticLogEntry>> = _logs.asStateFlow()

    fun log(tag: String, message: String, isError: Boolean = false) {
        val entry = DiagnosticLogEntry(
            timestampMs = System.currentTimeMillis(),
            tag = tag,
            message = message,
            isError = isError
        )
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(entry)
            _logs.value = entries.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            _logs.value = emptyList()
        }
    }

    fun formatReport(context: Context): String {
        val device = DeviceCompatibility.inspect(context)
        val capture = CaptureRepository.state.value
        val model = ModelDownloadManager.state.value
        val asr = AsrPreferencesRepository.settings.value
        val overlay = OverlayRepository.state.value
        val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

        return buildString {
            appendLine("=== CapsOn Diagnostic Report ===")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE}, M${BuildConfig.MILESTONE_NUMBER})")
            appendLine("Device: ${device.manufacturer} ${device.model} (Android ${device.androidRelease}, API ${device.sdkInt})")
            appendLine("ABIs: ${device.supportedAbis.joinToString()}")
            appendLine("Permissions: overlay=${device.hasOverlayPermission}, audio=${device.hasRecordAudioPermission}, notif=${device.hasNotificationPermission}, batteryUnrestricted=${device.isIgnoringBatteryOptimizations}")
            appendLine("Overlay: running=${overlay.isOverlayServiceRunning}, visible=${overlay.isCaptionVisible}, lines=${if (overlay.captionStyle.autoLineWrap) overlay.captionStyle.maxLines else 1}")
            appendLine("Capture: status=${capture.status}, source=${capture.activeSourceMode}, rate=${capture.inputSampleRateHz}Hz, ch=${capture.inputChannels}, buffered=${String.format(Locale.US, "%.1fs", capture.bufferedSeconds)}")
            appendLine("Language: phase=${capture.languageState.phase}, code=${capture.languageState.languageCode ?: "none"}, auto=${model.autoLanguageDetect}, installed=${model.installedPacks.keys.joinToString().ifEmpty { "none" }}")
            appendLine("ASR Config: threads=${asr.cpuThreads}, beam=${asr.beamWidth}, lowCpu=${asr.lowCpuMode}, provisional=${asr.showProvisionalCaptions}, tinypar=${asr.useParagraphFormatting}")
            appendLine("ASR Stats: pack=${capture.captionState.activeAsrModelPack ?: "none"}, words=${capture.captionState.committedWordCount}, liveEvents=${capture.captionState.partialEventCount}, commits=${capture.captionState.commitEventCount}, rtf=${String.format(Locale.US, "%.2fx", capture.captionState.lastPushRtf)}")
            appendLine()
            appendLine("--- Recent Logs ---")
            val snapshot = synchronized(lock) { entries.toList() }
            if (snapshot.isEmpty()) {
                appendLine("(No diagnostic events recorded yet)")
            } else {
                for (item in snapshot) {
                    val lvl = if (item.isError) "ERR" else "INF"
                    appendLine("${timeFmt.format(Date(item.timestampMs))} [$lvl/${item.tag}] ${item.message}")
                }
            }
        }
    }
}
