package com.capson.app.audio

import android.content.Context
import com.capson.app.nativebridge.AsrWord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AsrLatencyProfile(val label: String, val subtitle: String) {
    INSTANT_LIVE("Instant Live", "True 320 ms word-by-word streaming with fastest response"),
    BALANCED("Smooth & Balanced", "Adaptive CPU throttle guard for steady flow on mid-range phones"),
    HIGH_ACCURACY("High Accuracy", "Beam-4 sentence refinement for flagship devices")
}

data class AsrRecognitionSettings(
    val cpuThreads: Int = 4,
    val lowCpuMode: Boolean = false, // false enables 320 ms refresh + low latency; true throttles heavy re-decodes on slower CPUs
    val beamWidth: Int = 1, // 1 = fast greedy for real-time word-by-word streaming, 4 = higher re-decode beam
    val showProvisionalCaptions: Boolean = true,
    val useParagraphFormatting: Boolean = true,
    val silenceClearSeconds: Int = 5, // 0 = never auto-clear
    val smoothWordPacing: Boolean = true, // reveals multi-word ASR bursts progressively instead of flashing 3-4 words at once
    val voiceSensitivity: VoiceSensitivity = VoiceSensitivity.SENSITIVE
) {
    val profile: AsrLatencyProfile
        get() = when {
            beamWidth >= 4 -> AsrLatencyProfile.HIGH_ACCURACY
            lowCpuMode -> AsrLatencyProfile.BALANCED
            else -> AsrLatencyProfile.INSTANT_LIVE
        }
}

data class LiveCaptionState(
    val committedTailText: String = "",
    val partialOpenText: String = "",
    val partialTailText: String = "",
    val fullTranscriptText: String = "",
    val committedWordCount: Int = 0,
    val partialEventCount: Int = 0,
    val commitEventCount: Int = 0,
    val lastPushRtf: Float = 0f,
    val isBackfillingBuffer: Boolean = false,
    val isEngineLoadingModel: Boolean = false,
    val activeAsrModelPack: String? = null,
    val activeAsrLanguage: String? = null,
    val lastCaptionUpdateMs: Long = 0L,
    val asrError: String? = null
) {
    val hasAnyCaptionText: Boolean
        get() = committedTailText.isNotEmpty() || partialOpenText.isNotEmpty() || partialTailText.isNotEmpty()
}

object CaptionWordFormatter {
    fun appendWords(builder: StringBuilder, words: List<AsrWord>) {
        for (word in words) {
            if (word.text.isEmpty()) continue
            val lastChar = if (builder.isNotEmpty()) builder[builder.length - 1] else '\u0000'
            val needsSpace = builder.isNotEmpty() &&
                !word.join &&
                !word.text.startsWith('\n') &&
                lastChar != '\n' &&
                lastChar != ' '
            if (needsSpace) {
                builder.append(' ')
            }
            builder.append(word.text)
        }
    }

    fun formatWords(words: List<AsrWord>): String {
        if (words.isEmpty()) return ""
        val sb = StringBuilder()
        appendWords(sb, words)
        return sb.toString()
    }

    fun tailWindow(text: String, maxChars: Int = 240): String {
        if (text.length <= maxChars) return text
        val start = text.length - maxChars
        if (start > 0 && (text[start - 1] == ' ' || text[start - 1] == '\n')) {
            return text.substring(start)
        }
        val spaceBreak = text.indexOfAny(charArrayOf(' ', '\n'), startIndex = start)
        return if (spaceBreak in start until text.length - 1) {
            text.substring(spaceBreak + 1)
        } else {
            text.substring(start)
        }
    }
}

object AsrPreferencesRepository {
    private const val PREFS_NAME = "capson_asr_prefs"
    private const val KEY_SCHEMA_VERSION = "asr_schema_version"
    private const val CURRENT_SCHEMA_VERSION = 5
    private const val KEY_THREADS = "asr_threads"
    private const val KEY_LOW_CPU = "asr_low_cpu"
    private const val KEY_BEAM = "asr_beam"
    private const val KEY_PROVISIONAL = "asr_show_provisional"
    private const val KEY_TINYPAR = "asr_use_tinypar"
    private const val KEY_SILENCE_CLEAR_SEC = "asr_silence_clear_sec"
    private const val KEY_SMOOTH_WORD_PACING = "asr_smooth_word_pacing"
    private const val KEY_VOICE_SENSITIVITY = "asr_voice_sensitivity"

    @Volatile
    private var initialized = false

    private val _settings = MutableStateFlow(AsrRecognitionSettings())
    val settings: StateFlow<AsrRecognitionSettings> = _settings.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedVersion = prefs.getInt(KEY_SCHEMA_VERSION, 0)
            if (savedVersion < CURRENT_SCHEMA_VERSION) {
                prefs.edit()
                    .putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
                    .putInt(KEY_THREADS, 4)
                    .putBoolean(KEY_LOW_CPU, false)
                    .putInt(KEY_BEAM, 1)
                    .putInt(KEY_SILENCE_CLEAR_SEC, 5)
                    .putBoolean(KEY_SMOOTH_WORD_PACING, true)
                    .putString(KEY_VOICE_SENSITIVITY, VoiceSensitivity.SENSITIVE.name)
                    .apply()
            }
            val sensName = prefs.getString(KEY_VOICE_SENSITIVITY, VoiceSensitivity.SENSITIVE.name)
            val loadedSens = runCatching { VoiceSensitivity.valueOf(sensName ?: "") }
                .getOrDefault(VoiceSensitivity.SENSITIVE)
            _settings.value = AsrRecognitionSettings(
                cpuThreads = prefs.getInt(KEY_THREADS, 4).coerceIn(1, 4),
                lowCpuMode = prefs.getBoolean(KEY_LOW_CPU, false),
                beamWidth = prefs.getInt(KEY_BEAM, 1).coerceIn(1, 4),
                showProvisionalCaptions = prefs.getBoolean(KEY_PROVISIONAL, true),
                useParagraphFormatting = prefs.getBoolean(KEY_TINYPAR, true),
                silenceClearSeconds = prefs.getInt(KEY_SILENCE_CLEAR_SEC, 5).coerceIn(0, 30),
                smoothWordPacing = prefs.getBoolean(KEY_SMOOTH_WORD_PACING, true),
                voiceSensitivity = loadedSens
            )
            initialized = true
        }
    }

    fun update(context: Context, transform: (AsrRecognitionSettings) -> AsrRecognitionSettings) {
        ensureLoaded(context)
        val next = transform(_settings.value)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_THREADS, next.cpuThreads.coerceIn(1, 4))
            .putBoolean(KEY_LOW_CPU, next.lowCpuMode)
            .putInt(KEY_BEAM, next.beamWidth.coerceIn(1, 4))
            .putBoolean(KEY_PROVISIONAL, next.showProvisionalCaptions)
            .putBoolean(KEY_TINYPAR, next.useParagraphFormatting)
            .putInt(KEY_SILENCE_CLEAR_SEC, next.silenceClearSeconds.coerceIn(0, 30))
            .putBoolean(KEY_SMOOTH_WORD_PACING, next.smoothWordPacing)
            .putString(KEY_VOICE_SENSITIVITY, next.voiceSensitivity.name)
            .apply()
        _settings.value = next
    }
}
