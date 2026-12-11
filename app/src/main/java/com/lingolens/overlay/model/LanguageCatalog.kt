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
    TESSERACT_OFFLINE("Tesseract 5 Offline")
}

data class SupportedLanguage(
    val code: String,
    val name: String,
    val nativeName: String,
    val region: LanguageRegion,
    val ocrScript: OcrScript,
    val mlKitTranslateCode: String,
    val supportsOfflineOcr: Boolean = true,
    val flagBadge: String,
    /** Tesseract 5 `tessdata_fast` code for scripts outside ML Kit's 5 scripts (e.g. "fas" for Persian/Farsi). */
    val tesseractCode: String? = null
) {
    val usesTesseractOcr: Boolean get() = tesseractCode != null
}

/**
 * Asia-first, then global language catalog covering all 54 languages in the app.
 * Every single language has BOTH full on-device offline OCR (ML Kit v2 or Tesseract 5.5.1)
 * AND on-device offline ML Kit neural translation into English — zero API keys required!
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

    /** Tesseract models pre-bundled directly in `assets/tessdata/` for instant zero-download offline OCR. */
    val BUNDLED_TESSDATA_CODES = setOf("fas", "ara", "tha", "rus")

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
            flagBadge = "JA"
        ),
        SupportedLanguage(
            code = "zh",
            name = "Chinese (Simplified & Traditional)",
            nativeName = "中文 / 繁體",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.CHINESE,
            mlKitTranslateCode = TranslateLanguage.CHINESE,
            flagBadge = "ZH"
        ),
        SupportedLanguage(
            code = "ko",
            name = "Korean",
            nativeName = "한국어",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.KOREAN,
            mlKitTranslateCode = TranslateLanguage.KOREAN,
            flagBadge = "KO"
        ),
        SupportedLanguage(
            code = "hi",
            name = "Hindi",
            nativeName = "हिन्दी",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.DEVANAGARI,
            mlKitTranslateCode = TranslateLanguage.HINDI,
            flagBadge = "HI"
        ),
        SupportedLanguage(
            code = "vi",
            name = "Vietnamese",
            nativeName = "Tiếng Việt",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.VIETNAMESE,
            flagBadge = "VI"
        ),
        SupportedLanguage(
            code = "id",
            name = "Indonesian",
            nativeName = "Bahasa Indonesia",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.INDONESIAN,
            flagBadge = "ID"
        ),
        SupportedLanguage(
            code = "ms",
            name = "Malay",
            nativeName = "Bahasa Melayu",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.MALAY,
            flagBadge = "MS"
        ),
        SupportedLanguage(
            code = "tl",
            name = "Filipino (Tagalog)",
            nativeName = "Tagalog",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.TAGALOG,
            flagBadge = "TL"
        ),
        SupportedLanguage(
            code = "mr",
            name = "Marathi",
            nativeName = "मराठी",
            region = LanguageRegion.ASIA_PRIORITY,
            ocrScript = OcrScript.DEVANAGARI,
            mlKitTranslateCode = TranslateLanguage.MARATHI,
            flagBadge = "MR"
        ),

        // ============================================================
        // 2. MORE ASIAN & MIDDLE EASTERN LANGUAGES
        //    (Full On-Device Tesseract 5.5.1 Offline OCR + Offline ML Kit Translation!)
        // ============================================================
        SupportedLanguage(
            code = "fa",
            name = "Persian (Farsi)",
            nativeName = "فارسی",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.PERSIAN,
            flagBadge = "FA",
            tesseractCode = "fas"
        ),
        SupportedLanguage(
            code = "ar",
            name = "Arabic",
            nativeName = "العربية",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.ARABIC,
            flagBadge = "AR",
            tesseractCode = "ara"
        ),
        SupportedLanguage(
            code = "th",
            name = "Thai",
            nativeName = "ไทย",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.THAI,
            flagBadge = "TH",
            tesseractCode = "tha"
        ),
        SupportedLanguage(
            code = "ur",
            name = "Urdu",
            nativeName = "اردو",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.URDU,
            flagBadge = "UR",
            tesseractCode = "urd"
        ),
        SupportedLanguage(
            code = "bn",
            name = "Bengali",
            nativeName = "বাংলা",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.BENGALI,
            flagBadge = "BN",
            tesseractCode = "ben"
        ),
        SupportedLanguage(
            code = "ta",
            name = "Tamil",
            nativeName = "தமிழ்",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.TAMIL,
            flagBadge = "TA",
            tesseractCode = "tam"
        ),
        SupportedLanguage(
            code = "te",
            name = "Telugu",
            nativeName = "తెలుగు",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.TELUGU,
            flagBadge = "TE",
            tesseractCode = "tel"
        ),
        SupportedLanguage(
            code = "kn",
            name = "Kannada",
            nativeName = "ಕನ್ನಡ",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.KANNADA,
            flagBadge = "KN",
            tesseractCode = "kan"
        ),
        SupportedLanguage(
            code = "gu",
            name = "Gujarati",
            nativeName = "ગુજરાતી",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.GUJARATI,
            flagBadge = "GU",
            tesseractCode = "guj"
        ),
        SupportedLanguage(
            code = "tr",
            name = "Turkish",
            nativeName = "Türkçe",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.TURKISH,
            flagBadge = "TR"
        ),
        SupportedLanguage(
            code = "he",
            name = "Hebrew",
            nativeName = "עברית",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.HEBREW,
            flagBadge = "HE",
            tesseractCode = "heb"
        ),
        SupportedLanguage(
            code = "ka",
            name = "Georgian",
            nativeName = "ქართული",
            region = LanguageRegion.ASIA_EXTENDED,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.GEORGIAN,
            flagBadge = "KA",
            tesseractCode = "kat"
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
            flagBadge = "ES"
        ),
        SupportedLanguage(
            code = "fr",
            name = "French",
            nativeName = "Français",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.FRENCH,
            flagBadge = "FR"
        ),
        SupportedLanguage(
            code = "de",
            name = "German",
            nativeName = "Deutsch",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.GERMAN,
            flagBadge = "DE"
        ),
        SupportedLanguage(
            code = "pt",
            name = "Portuguese",
            nativeName = "Português",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.PORTUGUESE,
            flagBadge = "PT"
        ),
        SupportedLanguage(
            code = "it",
            name = "Italian",
            nativeName = "Italiano",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ITALIAN,
            flagBadge = "IT"
        ),
        SupportedLanguage(
            code = "nl",
            name = "Dutch",
            nativeName = "Nederlands",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.DUTCH,
            flagBadge = "NL"
        ),
        SupportedLanguage(
            code = "pl",
            name = "Polish",
            nativeName = "Polski",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.POLISH,
            flagBadge = "PL"
        ),
        SupportedLanguage(
            code = "sv",
            name = "Swedish",
            nativeName = "Svenska",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.SWEDISH,
            flagBadge = "SV"
        ),
        SupportedLanguage(
            code = "no",
            name = "Norwegian",
            nativeName = "Norsk",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.NORWEGIAN,
            flagBadge = "NO"
        ),
        SupportedLanguage(
            code = "da",
            name = "Danish",
            nativeName = "Dansk",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.DANISH,
            flagBadge = "DA"
        ),
        SupportedLanguage(
            code = "fi",
            name = "Finnish",
            nativeName = "Suomi",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.FINNISH,
            flagBadge = "FI"
        ),
        SupportedLanguage(
            code = "cs",
            name = "Czech",
            nativeName = "Čeština",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.CZECH,
            flagBadge = "CS"
        ),
        SupportedLanguage(
            code = "ro",
            name = "Romanian",
            nativeName = "Română",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ROMANIAN,
            flagBadge = "RO"
        ),
        SupportedLanguage(
            code = "hu",
            name = "Hungarian",
            nativeName = "Magyar",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.HUNGARIAN,
            flagBadge = "HU"
        ),
        SupportedLanguage(
            code = "hr",
            name = "Croatian",
            nativeName = "Hrvatski",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.CROATIAN,
            flagBadge = "HR"
        ),
        SupportedLanguage(
            code = "sk",
            name = "Slovak",
            nativeName = "Slovenčina",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.SLOVAK,
            flagBadge = "SK"
        ),
        SupportedLanguage(
            code = "ca",
            name = "Catalan",
            nativeName = "Català",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.CATALAN,
            flagBadge = "CA"
        ),
        SupportedLanguage(
            code = "ru",
            name = "Russian",
            nativeName = "Русский",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.RUSSIAN,
            flagBadge = "RU",
            tesseractCode = "rus"
        ),
        SupportedLanguage(
            code = "uk",
            name = "Ukrainian",
            nativeName = "Українська",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.UKRAINIAN,
            flagBadge = "UK",
            tesseractCode = "ukr"
        ),
        SupportedLanguage(
            code = "el",
            name = "Greek",
            nativeName = "Ελληνικά",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.GREEK,
            flagBadge = "EL",
            tesseractCode = "ell"
        ),
        SupportedLanguage(
            code = "bg",
            name = "Bulgarian",
            nativeName = "Български",
            region = LanguageRegion.EUROPE_AMERICAS,
            ocrScript = OcrScript.TESSERACT_OFFLINE,
            mlKitTranslateCode = TranslateLanguage.BULGARIAN,
            flagBadge = "BG",
            tesseractCode = "bul"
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
            flagBadge = "SW"
        ),
        SupportedLanguage(
            code = "af",
            name = "Afrikaans",
            nativeName = "Afrikaans",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.AFRIKAANS,
            flagBadge = "AF"
        ),
        SupportedLanguage(
            code = "et",
            name = "Estonian",
            nativeName = "Eesti",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ESTONIAN,
            flagBadge = "ET"
        ),
        SupportedLanguage(
            code = "lt",
            name = "Lithuanian",
            nativeName = "Lietuvių",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.LITHUANIAN,
            flagBadge = "LT"
        ),
        SupportedLanguage(
            code = "lv",
            name = "Latvian",
            nativeName = "Latviešu",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.LATVIAN,
            flagBadge = "LV"
        ),
        SupportedLanguage(
            code = "sl",
            name = "Slovenian",
            nativeName = "Slovenščina",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.SLOVENIAN,
            flagBadge = "SL"
        ),
        SupportedLanguage(
            code = "sq",
            name = "Albanian",
            nativeName = "Shqip",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ALBANIAN,
            flagBadge = "SQ"
        ),
        SupportedLanguage(
            code = "is",
            name = "Icelandic",
            nativeName = "Íslenska",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.ICELANDIC,
            flagBadge = "IS"
        ),
        SupportedLanguage(
            code = "cy",
            name = "Welsh",
            nativeName = "Cymraeg",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.WELSH,
            flagBadge = "CY"
        ),
        SupportedLanguage(
            code = "ga",
            name = "Irish",
            nativeName = "Gaeilge",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.IRISH,
            flagBadge = "GA"
        ),
        SupportedLanguage(
            code = "ht",
            name = "Haitian Creole",
            nativeName = "Kreyòl Ayisyen",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.HAITIAN_CREOLE,
            flagBadge = "HT"
        ),
        SupportedLanguage(
            code = "mt",
            name = "Maltese",
            nativeName = "Malti",
            region = LanguageRegion.GLOBAL_OTHER,
            ocrScript = OcrScript.LATIN,
            mlKitTranslateCode = TranslateLanguage.MALTESE,
            flagBadge = "MT"
        )
    )

    private val byCodeMap: Map<String, SupportedLanguage> = allLanguages.associateBy { it.code }
    private val byMlKitMap: Map<String, SupportedLanguage> = allLanguages.associateBy { it.mlKitTranslateCode.lowercase() }

    fun findByCode(code: String?): SupportedLanguage? {
        if (code.isNullOrBlank()) return null
        val normalized = code.lowercase().substringBefore('-').substringBefore('_')
        return byCodeMap[normalized] ?: byMlKitMap[normalized]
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

    /** Quick-pick languages pinned to the floating in-game/browser widget bar (Asia + Middle East + World). */
    val quickWidgetLanguageCodes = listOf(
        AUTO_DETECT_CODE, "ja", "zh", "ko", "hi", "fa", "ar", "th", "vi", "id", "ru", "es", "fr", "de", "pt", "it"
    )
}
