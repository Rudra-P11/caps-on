package com.capson.app.models

data class MilestoneItem(
    val number: Int,
    val title: String,
    val summary: String,
    val isComplete: Boolean
)

data class TinyAsrPackEntry(
    val fileName: String,
    val languagesLabel: String,
    val languageCodes: List<String>,
    val sizeMiB: Double,
    val isSuggestedStarter: Boolean = false
)

object MilestoneRegistry {
    val milestones = listOf(
        MilestoneItem(
            number = 1,
            title = "Scaffold, Signing & TinyASR JNI Bridge",
            summary = "Kotlin/Compose shell, bundled core models (TinyLID, Silero VAD, TinyPAR), arm64 Rust JNI self-test, and signed CI APK builds.",
            isComplete = true
        ),
        MilestoneItem(
            number = 2,
            title = "Permissions Onboarding, Floating Button & Overlay",
            summary = "Guided Android 11–15 permission flow, draggable floating control bubble, and locked/repositionable subtitle overlay.",
            isComplete = false
        ),
        MilestoneItem(
            number = 3,
            title = "Internal Audio Playback Capture Service",
            summary = "MediaProjection foreground service, 16 kHz mono float32 resampler, silence/DRM-blocked detection, and optional mic fallback.",
            isComplete = false
        ),
        MilestoneItem(
            number = 4,
            title = "Model Manager & Automatic Language ID",
            summary = "Download/resume/delete TinyASR packs from Hugging Face, TinyLID auto-detection, smart pack reuse, and 10–15s startup buffering.",
            isComplete = false
        ),
        MilestoneItem(
            number = 5,
            title = "Real-Time Streaming Speech Recognition",
            summary = "Continuous streaming partial + committed captions, TinyPAR formatting, CPU/latency tuning, and mid-session language switching.",
            isComplete = false
        ),
        MilestoneItem(
            number = 6,
            title = "Caption & Floating Button Customization",
            summary = "Live preview editor for all typography, shadow/outline, background, positioning, wrapping, and floating control settings.",
            isComplete = false
        ),
        MilestoneItem(
            number = 7,
            title = "Transcript History, SRT Export & Diagnostics",
            summary = "Local transcript storage, copy/delete, timestamped .srt subtitle export, and advanced audio/ASR debug telemetry.",
            isComplete = false
        )
    )

    val allPacks = listOf(
        TinyAsrPackEntry("en-es-it-pt.tzf.gz", "English, Spanish, Italian, Portuguese", listOf("en", "es", "it", "pt"), 30.7, isSuggestedStarter = true),
        TinyAsrPackEntry("en-ru-uk.tzf.gz", "English, Russian, Ukrainian", listOf("en", "ru", "uk"), 31.9),
        TinyAsrPackEntry("en-fa.tzf.gz", "English, Persian", listOf("en", "fa"), 28.7),
        TinyAsrPackEntry("en-km.tzf.gz", "English, Khmer", listOf("en", "km"), 28.7),
        TinyAsrPackEntry("hi-mr-ur.tzf.gz", "Hindi, Marathi, Urdu", listOf("hi", "mr", "ur"), 30.4, isSuggestedStarter = true),
        TinyAsrPackEntry("fr-de.tzf.gz", "French, German", listOf("fr", "de"), 30.8, isSuggestedStarter = true),
        TinyAsrPackEntry("ar.tzf.gz", "Arabic", listOf("ar"), 29.8, isSuggestedStarter = true),
        TinyAsrPackEntry("ja.tzf.gz", "Japanese", listOf("ja"), 37.0, isSuggestedStarter = true),
        TinyAsrPackEntry("ko.tzf.gz", "Korean", listOf("ko"), 36.0, isSuggestedStarter = true),
        TinyAsrPackEntry("zh.tzf.gz", "Mandarin Chinese", listOf("zh"), 35.5, isSuggestedStarter = true),
        TinyAsrPackEntry("yue.tzf.gz", "Cantonese (Yue)", listOf("yue"), 37.9),
        TinyAsrPackEntry("ta-te-kn-ml.tzf.gz", "Tamil, Telugu, Kannada, Malayalam", listOf("ta", "te", "kn", "ml"), 37.0, isSuggestedStarter = true),
        TinyAsrPackEntry("gu-bn-pa-si-or-as.tzf.gz", "Gujarati, Bengali, Punjabi, Sinhala, Odia, Assamese", listOf("gu", "bn", "pa", "si", "or", "as"), 36.5),
        TinyAsrPackEntry("bn.tzf.gz", "Bengali", listOf("bn"), 34.2),
        TinyAsrPackEntry("id-ms.tzf.gz", "Indonesian, Malay", listOf("id", "ms"), 29.9),
        TinyAsrPackEntry("vi.tzf.gz", "Vietnamese", listOf("vi"), 35.1),
        TinyAsrPackEntry("th-lo.tzf.gz", "Thai, Lao", listOf("th", "lo"), 35.1),
        TinyAsrPackEntry("tr-az.tzf.gz", "Turkish, Azerbaijani", listOf("tr", "az"), 29.9),
        TinyAsrPackEntry("nl-sv-no-da-is-af.tzf.gz", "Dutch, Swedish, Norwegian, Danish, Icelandic, Afrikaans", listOf("nl", "sv", "no", "da", "is", "af"), 36.5),
        TinyAsrPackEntry("pl-cs-sk.tzf.gz", "Polish, Czech, Slovak", listOf("pl", "cs", "sk"), 30.3),
        TinyAsrPackEntry("bg-sr-hr-bs-sl-mk.tzf.gz", "Bulgarian, Serbian, Croatian, Bosnian, Slovenian, Macedonian", listOf("bg", "sr", "hr", "bs", "sl", "mk"), 35.1),
        TinyAsrPackEntry("hu-fi-et.tzf.gz", "Hungarian, Finnish, Estonian", listOf("hu", "fi", "et"), 36.0),
        TinyAsrPackEntry("ro-sq.tzf.gz", "Romanian, Albanian", listOf("ro", "sq"), 35.1),
        TinyAsrPackEntry("el.tzf.gz", "Greek", listOf("el"), 34.2),
        TinyAsrPackEntry("he.tzf.gz", "Hebrew", listOf("he"), 36.0),
        TinyAsrPackEntry("fa.tzf.gz", "Persian", listOf("fa"), 34.2),
        TinyAsrPackEntry("be.tzf.gz", "Belarusian", listOf("be"), 35.1),
        TinyAsrPackEntry("lt-lv.tzf.gz", "Lithuanian, Latvian", listOf("lt", "lv"), 35.1),
        TinyAsrPackEntry("ka-hy.tzf.gz", "Georgian, Armenian", listOf("ka", "hy"), 35.1),
        TinyAsrPackEntry("kk-ky.tzf.gz", "Kazakh, Kyrgyz", listOf("kk", "ky"), 36.0),
        TinyAsrPackEntry("uz.tzf.gz", "Uzbek", listOf("uz"), 32.6),
        TinyAsrPackEntry("tg.tzf.gz", "Tajik", listOf("tg"), 35.0),
        TinyAsrPackEntry("tk.tzf.gz", "Turkmen", listOf("tk"), 35.1),
        TinyAsrPackEntry("tt-ba.tzf.gz", "Tatar, Bashkir", listOf("tt", "ba"), 36.0),
        TinyAsrPackEntry("mn.tzf.gz", "Mongolian", listOf("mn"), 35.0),
        TinyAsrPackEntry("my.tzf.gz", "Burmese", listOf("my"), 34.2),
        TinyAsrPackEntry("am.tzf.gz", "Amharic", listOf("am"), 35.0),
        TinyAsrPackEntry("ku.tzf.gz", "Kurdish", listOf("ku"), 35.1)
    )
}
