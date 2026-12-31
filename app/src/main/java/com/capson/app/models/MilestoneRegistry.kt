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
) {
    val packId: String
        get() = fileName.removeSuffix(".tzf.gz")

    val tzfFileName: String
        get() = "$packId.tzf"
}

data class ResolvedPackChoice(
    val pack: TinyAsrPackEntry,
    val isAlreadyInstalled: Boolean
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
            isComplete = true
        ),
        MilestoneItem(
            number = 3,
            title = "Internal Audio Playback Capture Service",
            summary = "MediaProjection foreground service, 16 kHz mono float32 resampler, silence/DRM-blocked detection, and optional mic fallback.",
            isComplete = true
        ),
        MilestoneItem(
            number = 4,
            title = "Model Manager & Automatic Language ID",
            summary = "Download/resume/delete TinyASR packs from Hugging Face, TinyLID auto-detection, smart pack reuse, and 10–15s startup audio buffering.",
            isComplete = true
        ),
        MilestoneItem(
            number = 5,
            title = "Real-Time Streaming Speech Recognition",
            summary = "Continuous streaming partial + committed captions, TinyPAR formatting, CPU/beam/thread tuning, and mid-session language switching.",
            isComplete = true
        ),
        MilestoneItem(
            number = 6,
            title = "Caption & Floating Button Customization",
            summary = "Live preview editor for all typography, shadow/outline, background, positioning, wrapping, and floating control settings.",
            isComplete = true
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
        TinyAsrPackEntry("ku.tzf.gz", "Kurdish (Sorani, Kurmanji)", listOf("ku-Sorani", "ku-Kurmanji"), 35.1)
    )

    private val defaultPackByBaseCode = mapOf(
        "en" to "en-es-it-pt.tzf.gz",
        "bn" to "bn.tzf.gz",
        "fa" to "fa.tzf.gz",
        "km" to "en-km.tzf.gz"
    )

    val languageDisplayNames = mapOf(
        "af" to "Afrikaans",
        "am" to "Amharic",
        "ar" to "Arabic",
        "as" to "Assamese",
        "az" to "Azerbaijani",
        "be" to "Belarusian",
        "bg" to "Bulgarian",
        "bn" to "Bengali",
        "bs" to "Bosnian",
        "ba" to "Bashkir",
        "cs" to "Czech",
        "da" to "Danish",
        "de" to "German",
        "el" to "Greek",
        "en" to "English",
        "es" to "Spanish",
        "et" to "Estonian",
        "fa" to "Persian",
        "fi" to "Finnish",
        "fr" to "French",
        "gu" to "Gujarati",
        "he" to "Hebrew",
        "hi" to "Hindi",
        "hr" to "Croatian",
        "hu" to "Hungarian",
        "hy" to "Armenian",
        "id" to "Indonesian",
        "is" to "Icelandic",
        "it" to "Italian",
        "ja" to "Japanese",
        "ka" to "Georgian",
        "kk" to "Kazakh",
        "km" to "Khmer",
        "kn" to "Kannada",
        "ko" to "Korean",
        "ku" to "Kurdish",
        "ku-kurmanji" to "Kurdish (Kurmanji)",
        "ku-sorani" to "Kurdish (Sorani)",
        "ky" to "Kyrgyz",
        "lo" to "Lao",
        "lt" to "Lithuanian",
        "lv" to "Latvian",
        "mk" to "Macedonian",
        "ml" to "Malayalam",
        "mn" to "Mongolian",
        "mr" to "Marathi",
        "ms" to "Malay",
        "my" to "Burmese",
        "nl" to "Dutch",
        "no" to "Norwegian",
        "or" to "Odia",
        "pa" to "Punjabi",
        "pl" to "Polish",
        "pt" to "Portuguese",
        "ro" to "Romanian",
        "ru" to "Russian",
        "si" to "Sinhala",
        "sk" to "Slovak",
        "sl" to "Slovenian",
        "sq" to "Albanian",
        "sr" to "Serbian",
        "sv" to "Swedish",
        "ta" to "Tamil",
        "te" to "Telugu",
        "tg" to "Tajik",
        "th" to "Thai",
        "tk" to "Turkmen",
        "tr" to "Turkish",
        "tt" to "Tatar",
        "uk" to "Ukrainian",
        "ur" to "Urdu",
        "uz" to "Uzbek",
        "vi" to "Vietnamese",
        "yue" to "Cantonese (Yue)",
        "zh" to "Mandarin Chinese"
    )

    val allCandidateCodes: List<String> by lazy {
        allPacks.flatMap { it.languageCodes }.distinct()
    }

    val orderedLanguageCodes: List<String> by lazy {
        val rest = allCandidateCodes
            .filterNot { it.equals("en", ignoreCase = true) }
            .sortedBy { displayNameForLanguage(it).lowercase() }
        listOf("en") + rest
    }

    val allCandidateCodesCsv: String by lazy {
        allCandidateCodes.joinToString(",")
    }

    fun displayNameForLanguage(code: String): String {
        val normalized = code.trim().replace('_', '-').lowercase()
        return languageDisplayNames[normalized]
            ?: languageDisplayNames[normalized.substringBefore('-')]
            ?: code
    }

    fun codeMatches(packCode: String, queryCode: String): Boolean {
        val a = packCode.trim().replace('_', '-').lowercase()
        val b = queryCode.trim().replace('_', '-').lowercase()
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || a.substringBefore('-') == b.substringBefore('-')
    }

    fun resolvePackForLanguage(
        languageCode: String,
        installedPackFileNames: Set<String>
    ): ResolvedPackChoice? {
        val installedMatch = allPacks.firstOrNull { pack ->
            installedPackFileNames.contains(pack.fileName) &&
                pack.languageCodes.any { codeMatches(it, languageCode) }
        }
        if (installedMatch != null) {
            return ResolvedPackChoice(pack = installedMatch, isAlreadyInstalled = true)
        }

        val base = languageCode.trim().replace('_', '-').lowercase().substringBefore('-')
        val preferredFile = defaultPackByBaseCode[base]
        if (preferredFile != null) {
            val preferredPack = allPacks.firstOrNull { it.fileName == preferredFile }
            if (preferredPack != null) {
                return ResolvedPackChoice(pack = preferredPack, isAlreadyInstalled = false)
            }
        }

        val fallbackMatch = allPacks.firstOrNull { pack ->
            pack.languageCodes.any { codeMatches(it, languageCode) }
        } ?: return null

        return ResolvedPackChoice(pack = fallbackMatch, isAlreadyInstalled = false)
    }
}
