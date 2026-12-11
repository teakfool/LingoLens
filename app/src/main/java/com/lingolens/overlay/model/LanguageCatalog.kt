package com.lingolens.overlay.model

import com.google.mlkit.nl.translate.TranslateLanguage

enum class LanguageRegion(val displayName: String) {
    ASIA_PRIORITY("Major Asian Languages"),
    ASIA_EXTENDED("More Asian & Middle East"),
    EUROPE_AMERICAS("Europe & Americas"),
    GLOBAL_OTHER("Africa & Global")
}

enum class OcrScript(val displayName: String) {
    JAPANESE("Japanese"),
    CHINESE("Chinese"),
    KOREAN("Korean"),
    DEVANAGARI("Devanagari"),
    LATIN("Latin"),
    CLOUD_EXTENDED("Extended Script")
}

data class SupportedLanguage(
    val code: String,
    val name: String,
    val nativeName: String,
    val region: LanguageRegion,
    val ocrScript: OcrScript,
    val mlKitTranslateCode: String,
    val supportsOfflineOcr: Boolean,
    val flagBadge: String
)

/**
 * Asia-first, then global language catalog covering all major languages in Asia
 * and major world languages supported by ML Kit On-Device Translation (59 languages).
 */
object LanguageCatalog {
    const val AUTO_DETECT_CODE = "auto"

    /** Core Asian pack offered as a 1-tap offline model download bundle. */
    val CORE_ASIAN_PACK_CODES = listOf(
        TranslateLanguage.JAPANESE,
        TranslateLanguage.CHINESE,
        TranslateLanguage.KOREAN,
        TranslateLanguage.HINDI,
        TranslateLanguage.VIETNAMESE,
        TranslateLanguage.INDONESIAN
    )

    val allLanguages: List<SupportedLanguage> = listOf(
        // ============================================================
        // 1. MAJOR ASIAN LANGUAGES (Priority — Full On-Device OCR + Offline Translate)
        // ============================================================
        SupportedLanguage(
            code = "ja",
            name = "Japanese",
            nativeName = "日本語",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.JAPANESE,
            mlKitTranslateCode = TranslateLanguage.JAPANESE,
            supportsOfflineOcr = true,
            flagBadge = "JA"
        ),
        SupportedLanguage(
            code = "zh",
            name = "Chinese (Simplified & Traditional)",
            nativeName = "中文 / 繁體",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.CHINESE,
            mlKitTranslateCode = TranslateLanguage.CHINESE,
            supportsOfflineOcr = true,
            flagBadge = "ZH"
        ),
        SupportedLanguage(
            code = "ko",
            name = "Korean",
            nativeName = "한국어",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.KOREAN,
            mlKitTranslateCode = TranslateLanguage.KOREAN,
            supportsOfflineOcr = true,
            flagBadge = "KO"
        ),
        SupportedLanguage(
            code = "hi",
            name = "Hindi",
            nativeName = "हिन्दी",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.DEVANAGARI,
            mlKitTranslateCode = TranslateLanguage.HINDI,
            supportsOfflineOcr = true,
            flagBadge = "HI"
        ),
        SupportedLanguage(
            code = "vi",
            name = "Vietnamese",
            nativeName = "Tiếng Việt",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.VIETNAMESE,
            supportsOfflineOcr = true,
            flagBadge = "VI"
        ),
        SupportedLanguage(
            code = "id",
            name = "Indonesian",
            nativeName = "Bahasa Indonesia",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.INDONESIAN,
            supportsOfflineOcr = true,
            flagBadge = "ID"
        ),
        SupportedLanguage(
            code = "ms",
            name = "Malay",
            nativeName = "Bahasa Melayu",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.MALAY,
            supportsOfflineOcr = true,
            flagBadge = "MS"
        ),
        SupportedLanguage(
            code = "tl",
            name = "Filipino (Tagalog)",
            nativeName = "Tagalog",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.TAGALOG,
            supportsOfflineOcr = true,
            flagBadge = "TL"
        ),
        SupportedLanguage(
            code = "mr",
            name = "Marathi",
            nativeName = "मराठी",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.DEVANAGARI,
            mlKitTranslateCode = TranslateLanguage.MARATHI,
            supportsOfflineOcr = true,
            flagBadge = "MR"
        ),

        // ============================================================
        // 2. MORE ASIAN & MIDDLE EASTERN LANGUAGES
        //    (Offline ML Kit Translation + Optional Cloud OCR for non-CJK/Devanagari scripts)
        // ============================================================
        SupportedLanguage(
            code = "th",
            name = "Thai",
            nativeName = "ไทย",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.THAI,
            supportsOfflineOcr = false,
            flagBadge = "TH"
        ),
        SupportedLanguage(
            code = "bn",
            name = "Bengali",
            nativeName = "বাংলা",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.BENGALI,
            supportsOfflineOcr = false,
            flagBadge = "BN"
        ),
        SupportedLanguage(
            code = "ta",
            name = "Tamil",
            nativeName = "தமிழ்",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.TAMIL,
            supportsOfflineOcr = false,
            flagBadge = "TA"
        ),
        SupportedLanguage(
            code = "te",
            name = "Telugu",
            nativeName = "తెలుగు",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.TELUGU,
            supportsOfflineOcr = false,
            flagBadge = "TE"
        ),
        SupportedLanguage(
            code = "kn",
            name = "Kannada",
            nativeName = "ಕನ್ನಡ",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.KANNADA,
            supportsOfflineOcr = false,
            flagBadge = "KN"
        ),
        SupportedLanguage(
            code = "gu",
            name = "Gujarati",
            nativeName = "ગુજરાતી",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.GUJARATI,
            supportsOfflineOcr = false,
            flagBadge = "GU"
        ),
        SupportedLanguage(
            code = "ur",
            name = "Urdu",
            nativeName = "اردو",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.URDU,
            supportsOfflineOcr = false,
            flagBadge = "UR"
        ),
        SupportedLanguage(
            code = "ar",
            name = "Arabic",
            nativeName = "العربية",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.ARABIC,
            supportsOfflineOcr = false,
            flagBadge = "AR"
        ),
        SupportedLanguage(
            code = "fa",
            name = "Persian (Farsi)",
            nativeName = "فارسی",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.PERSIAN,
            supportsOfflineOcr = false,
            flagBadge = "FA"
        ),
        SupportedLanguage(
            code = "tr",
            name = "Turkish",
            nativeName = "Türkçe",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.TURKISH,
            supportsOfflineOcr = true,
            flagBadge = "TR"
        ),
        SupportedLanguage(
            code = "he",
            name = "Hebrew",
            nativeName = "עברית",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.HEBREW,
            supportsOfflineOcr = false,
            flagBadge = "HE"
        ),
        SupportedLanguage(
            code = "ka",
            name = "Georgian",
            nativeName = "ქართული",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.GEORGIAN,
            supportsOfflineOcr = false,
            flagBadge = "KA"
        ),

        // ============================================================
        // 3. MAJOR WORLD LANGUAGES — EUROPE & AMERICAS
        // ============================================================
        SupportedLanguage(
            code = "es",
            name = "Spanish",
            nativeName = "Español",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.SPANISH,
            supportsOfflineOcr = true,
            flagBadge = "ES"
        ),
        SupportedLanguage(
            code = "fr",
            name = "French",
            nativeName = "Français",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.FRENCH,
            supportsOfflineOcr = true,
            flagBadge = "FR"
        ),
        SupportedLanguage(
            code = "de",
            name = "German",
            nativeName = "Deutsch",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.GERMAN,
            supportsOfflineOcr = true,
            flagBadge = "DE"
        ),
        SupportedLanguage(
            code = "pt",
            name = "Portuguese",
            nativeName = "Português",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.PORTUGUESE,
            supportsOfflineOcr = true,
            flagBadge = "PT"
        ),
        SupportedLanguage(
            code = "it",
            name = "Italian",
            nativeName = "Italiano",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ITALIAN,
            supportsOfflineOcr = true,
            flagBadge = "IT"
        ),
        SupportedLanguage(
            code = "nl",
            name = "Dutch",
            nativeName = "Nederlands",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.DUTCH,
            supportsOfflineOcr = true,
            flagBadge = "NL"
        ),
        SupportedLanguage(
            code = "pl",
            name = "Polish",
            nativeName = "Polski",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.POLISH,
            supportsOfflineOcr = true,
            flagBadge = "PL"
        ),
        SupportedLanguage(
            code = "sv",
            name = "Swedish",
            nativeName = "Svenska",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.SWEDISH,
            supportsOfflineOcr = true,
            flagBadge = "SV"
        ),
        SupportedLanguage(
            code = "no",
            name = "Norwegian",
            nativeName = "Norsk",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.NORWEGIAN,
            supportsOfflineOcr = true,
            flagBadge = "NO"
        ),
        SupportedLanguage(
            code = "da",
            name = "Danish",
            nativeName = "Dansk",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.DANISH,
            supportsOfflineOcr = true,
            flagBadge = "DA"
        ),
        SupportedLanguage(
            code = "fi",
            name = "Finnish",
            nativeName = "Suomi",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.FINNISH,
            supportsOfflineOcr = true,
            flagBadge = "FI"
        ),
        SupportedLanguage(
            code = "cs",
            name = "Czech",
            nativeName = "Čeština",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.CZECH,
            supportsOfflineOcr = true,
            flagBadge = "CS"
        ),
        SupportedLanguage(
            code = "ro",
            name = "Romanian",
            nativeName = "Română",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ROMANIAN,
            supportsOfflineOcr = true,
            flagBadge = "RO"
        ),
        SupportedLanguage(
            code = "hu",
            name = "Hungarian",
            nativeName = "Magyar",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.HUNGARIAN,
            supportsOfflineOcr = true,
            flagBadge = "HU"
        ),
        SupportedLanguage(
            code = "hr",
            name = "Croatian",
            nativeName = "Hrvatski",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.CROATIAN,
            supportsOfflineOcr = true,
            flagBadge = "HR"
        ),
        SupportedLanguage(
            code = "sk",
            name = "Slovak",
            nativeName = "Slovenčina",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.SLOVAK,
            supportsOfflineOcr = true,
            flagBadge = "SK"
        ),
        SupportedLanguage(
            code = "ca",
            name = "Catalan",
            nativeName = "Català",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.CATALAN,
            supportsOfflineOcr = true,
            flagBadge = "CA"
        ),
        SupportedLanguage(
            code = "ru",
            name = "Russian",
            nativeName = "Русский",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.RUSSIAN,
            supportsOfflineOcr = false,
            flagBadge = "RU"
        ),
        SupportedLanguage(
            code = "uk",
            name = "Ukrainian",
            nativeName = "Українська",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.UKRAINIAN,
            supportsOfflineOcr = false,
            flagBadge = "UK"
        ),
        SupportedLanguage(
            code = "el",
            name = "Greek",
            nativeName = "Ελληνικά",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.GREEK,
            supportsOfflineOcr = false,
            flagBadge = "EL"
        ),
        SupportedLanguage(
            code = "bg",
            name = "Bulgarian",
            nativeName = "Български",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.CLOUD_EXTENDED,
            mlKitTranslateCode = TranslateLanguage.BULGARIAN,
            supportsOfflineOcr = false,
            flagBadge = "BG"
        ),

        // ============================================================
        // 4. AFRICA & OTHER GLOBAL LANGUAGES
        // ============================================================
        SupportedLanguage(
            code = "sw",
            name = "Swahili",
            nativeName = "Kiswahili",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.SWAHILI,
            supportsOfflineOcr = true,
            flagBadge = "SW"
        ),
        SupportedLanguage(
            code = "af",
            name = "Afrikaans",
            nativeName = "Afrikaans",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.AFRIKAANS,
            supportsOfflineOcr = true,
            flagBadge = "AF"
        ),
        SupportedLanguage(
            code = "et",
            name = "Estonian",
            nativeName = "Eesti",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ESTONIAN,
            supportsOfflineOcr = true,
            flagBadge = "ET"
        ),
        SupportedLanguage(
            code = "lt",
            name = "Lithuanian",
            nativeName = "Lietuvių",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.LITHUANIAN,
            supportsOfflineOcr = true,
            flagBadge = "LT"
        ),
        SupportedLanguage(
            code = "lv",
            name = "Latvian",
            nativeName = "Latviešu",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.LATVIAN,
            supportsOfflineOcr = true,
            flagBadge = "LV"
        ),
        SupportedLanguage(
            code = "sl",
            name = "Slovenian",
            nativeName = "Slovenščina",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.SLOVENIAN,
            supportsOfflineOcr = true,
            flagBadge = "SL"
        ),
        SupportedLanguage(
            code = "sq",
            name = "Albanian",
            nativeName = "Shqip",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ALBANIAN,
            supportsOfflineOcr = true,
            flagBadge = "SQ"
        ),
        SupportedLanguage(
            code = "is",
            name = "Icelandic",
            nativeName = "Íslenska",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ICELANDIC,
            supportsOfflineOcr = true,
            flagBadge = "IS"
        ),
        SupportedLanguage(
            code = "cy",
            name = "Welsh",
            nativeName = "Cymraeg",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.WELSH,
            supportsOfflineOcr = true,
            flagBadge = "CY"
        ),
        SupportedLanguage(
            code = "ga",
            name = "Irish",
            nativeName = "Gaeilge",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.IRISH,
            supportsOfflineOcr = true,
            flagBadge = "GA"
        ),
        SupportedLanguage(
            code = "ht",
            name = "Haitian Creole",
            nativeName = "Kreyòl Ayisyen",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.HAITIAN_CREOLE,
            supportsOfflineOcr = true,
            flagBadge = "HT"
        ),
        SupportedLanguage(
            code = "mt",
            name = "Maltese",
            nativeName = "Malti",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.MALTESE,
            supportsOfflineOcr = true,
            flagBadge = "MT"
        )
    )

    private val byCodeMap: Map<String, SupportedLanguage> = allLanguages.associateBy { it.code }

    fun findByCode(code: String?): SupportedLanguage? {
        if (code.isNullOrBlank()) return null
        val normalized = code.lowercase().substringBefore('-').substringBefore('_')
        return byCodeMap[normalized]
    }

    fun byRegion(region: LanguageRegion): List<SupportedLanguage> =
        allLanguages.filter { it.region == region }

    fun displayNameFor(code: String): String {
        if (code == AUTO_DETECT_CODE) return "Auto (Asian + World)"
        return findByCode(code)?.let { "${it.name} (${it.nativeName})" } ?: code.uppercase()
    }

    fun shortLabelFor(code: String): String {
        if (code == AUTO_DETECT_CODE) return "AUTO"
        return findByCode(code)?.flagBadge ?: code.uppercase()
    }

    /** Quick-pick languages pinned to the floating in-game/browser widget bar (Asia-first!). */
    val quickWidgetLanguageCodes = listOf(
        AUTO_DETECT_CODE, "ja", "zh", "ko", "hi", "vi", "id", "es", "fr", "de", "pt", "it"
    )
}
