package com.lingolens.overlay.ocr

import com.lingolens.overlay.model.OcrScript

/**
 * Ultra-fast Unicode script classifier and text noise filter covering ALL 53 languages
 * in [com.lingolens.overlay.model.LanguageCatalog] — including Persian (Farsi), Urdu, Arabic,
 * Bengali, Gujarati, Tamil, Telugu, Kannada, Thai, Georgian, Cyrillic (Russian/Ukrainian/Bulgarian),
 * Greek, Hebrew, Devanagari (Hindi/Marathi), CJK, Hangul, Vietnamese, and Latin.
 */
object ScriptClassifier {

    data class ScriptAnalysis(
        val dominantScript: OcrScript,
        val guessedLangCode: String?,
        val hasNonAsciiLetters: Boolean,
        val letterCount: Int,
        val isLikelyTranslatable: Boolean,
        /** True when multiple languages share this script (e.g. fa/ar/ur, ru/uk/bg, hi/mr, ja/zh) and Language ID should refine. */
        val needsLanguageDisambiguation: Boolean = false
    )

    private val commonEnglishWords = setOf(
        "the", "and", "for", "that", "with", "this", "from", "you", "are", "have",
        "was", "not", "but", "your", "all", "can", "will", "one", "out", "use",
        "play", "start", "menu", "back", "next", "open", "save", "load", "skip",
        "auto", "shop", "home", "settings", "cancel", "confirm", "level", "attack",
        "hp", "mp", "xp", "fps", "ok", "yes", "no", "on", "off", "new", "more"
    )

    fun analyze(text: String): ScriptAnalysis {
        var hiraganaKatakana = 0
        var cjkHan = 0
        var hangul = 0
        var devanagari = 0
        var bengali = 0
        var gujarati = 0
        var tamil = 0
        var telugu = 0
        var kannada = 0
        var thai = 0
        var georgian = 0
        var arabicScript = 0
        var persianSpecific = 0
        var urduSpecific = 0
        var cyrillic = 0
        var ukrainianSpecific = 0
        var greek = 0
        var hebrew = 0
        var latinAscii = 0
        var latinExtended = 0
        var digits = 0

        for (ch in text) {
            val code = ch.code
            when {
                // Hiragana + Katakana + Halfwidth Katakana
                code in 0x3040..0x30FF || code in 0xFF66..0xFF9F -> hiraganaKatakana++
                // CJK Unified Ideographs + Extension A
                code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF -> cjkHan++
                // Hangul Syllables + Jamo
                code in 0xAC00..0xD7AF || code in 0x1100..0x11FF || code in 0x3130..0x318F -> hangul++
                // Devanagari (Hindi, Marathi)
                code in 0x0900..0x097F -> devanagari++
                // Bengali
                code in 0x0980..0x09FF -> bengali++
                // Gujarati
                code in 0x0A80..0x0AFF -> gujarati++
                // Tamil
                code in 0x0B80..0x0BFF -> tamil++
                // Telugu
                code in 0x0C00..0x0C7F -> telugu++
                // Kannada
                code in 0x0C80..0x0CFF -> kannada++
                // Thai
                code in 0x0E00..0x0E7F -> thai++
                // Georgian
                code in 0x10A0..0x10FF || code in 0x1C90..0x1CBF -> georgian++
                // Arabic / Persian (Farsi) / Urdu (including Presentation Forms & Arabic-Indic digits exclusion)
                code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF -> {
                    // Arabic-Indic (0660..0669) & Extended Persian digits (06F0..06F9) count as digits
                    if (code in 0x0660..0x0669 || code in 0x06F0..0x06F9) {
                        digits++
                    } else if (Character.isLetter(ch)) {
                        arabicScript++
                        // Persian-distinctive letters: پ چ ژ گ ک ی
                        if (code == 0x067E || code == 0x0686 || code == 0x0698 ||
                            code == 0x06AF || code == 0x06A9 || code == 0x06CC
                        ) {
                            persianSpecific++
                        }
                        // Urdu-distinctive letters: ٹ ڈ ڑ ے ں ہ
                        if (code == 0x0679 || code == 0x0688 || code == 0x0691 ||
                            code == 0x06D2 || code == 0x06BA || code == 0x06C1
                        ) {
                            urduSpecific++
                        }
                    }
                }
                // Cyrillic (Russian, Ukrainian, Bulgarian)
                code in 0x0400..0x04FF -> {
                    cyrillic++
                    // Ukrainian-distinctive letters: Є І Ї Ґ є і ї ґ
                    if (code == 0x0404 || code == 0x0454 || code == 0x0406 || code == 0x0456 ||
                        code == 0x0407 || code == 0x0457 || code == 0x0490 || code == 0x0491
                    ) {
                        ukrainianSpecific++
                    }
                }
                // Greek
                code in 0x0370..0x03FF -> greek++
                // Hebrew
                code in 0x0590..0x05FF -> hebrew++
                // ASCII Latin
                ch in 'A'..'Z' || ch in 'a'..'z' -> latinAscii++
                // Accented / Vietnamese / European Latin Extended
                code in 0x00C0..0x024F || code in 0x1E00..0x1EFF -> latinExtended++
                ch in '0'..'9' -> digits++
            }
        }

        val totalLetters = hiraganaKatakana + cjkHan + hangul + devanagari +
            bengali + gujarati + tamil + telugu + kannada + thai + georgian +
            arabicScript + cyrillic + greek + hebrew + latinAscii + latinExtended
        val nonAsciiLetters = totalLetters - latinAscii

        if (totalLetters == 0) {
            return ScriptAnalysis(OcrScript.LATIN, null, false, 0, false)
        }
        // Single ASCII letter (e.g. "A", "X" game button prompt) isn't worth translating,
        // whereas a single CJK/Kanji/Hangul character (e.g. "戦", "火", "불") IS meaningful!
        if (nonAsciiLetters == 0 && latinAscii <= 1) {
            return ScriptAnalysis(OcrScript.LATIN, null, false, totalLetters, false)
        }
        // Skip short alphanumeric HUD/stat tokens (e.g. "LV.99", "HP99", "9999/9999", "12:30 PM")
        if (nonAsciiLetters == 0 && digits >= latinAscii && latinAscii <= 3) {
            return ScriptAnalysis(OcrScript.LATIN, null, false, totalLetters, false)
        }

        return when {
            hiraganaKatakana > 0 -> ScriptAnalysis(OcrScript.JAPANESE, "ja", true, totalLetters, true)
            hangul > 0 && hangul >= cjkHan -> ScriptAnalysis(OcrScript.KOREAN, "ko", true, totalLetters, true)
            cjkHan > 0 -> ScriptAnalysis(OcrScript.CHINESE, "zh", true, totalLetters, true, needsLanguageDisambiguation = true)
            devanagari > 0 -> ScriptAnalysis(OcrScript.DEVANAGARI, "hi", true, totalLetters, true, needsLanguageDisambiguation = true)
            bengali > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "bn", true, totalLetters, true)
            gujarati > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "gu", true, totalLetters, true)
            tamil > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "ta", true, totalLetters, true)
            telugu > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "te", true, totalLetters, true)
            kannada > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "kn", true, totalLetters, true)
            thai > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "th", true, totalLetters, true)
            georgian > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "ka", true, totalLetters, true)
            arabicScript > 0 -> {
                val guessed = when {
                    urduSpecific > 0 -> "ur"
                    persianSpecific > 0 -> "fa"
                    else -> "ar"
                }
                ScriptAnalysis(
                    dominantScript = OcrScript.TESSERACT_OFFLINE,
                    guessedLangCode = guessed,
                    hasNonAsciiLetters = true,
                    letterCount = totalLetters,
                    isLikelyTranslatable = true,
                    needsLanguageDisambiguation = true
                )
            }
            cyrillic > 0 -> {
                val guessed = if (ukrainianSpecific > 0) "uk" else "ru"
                ScriptAnalysis(
                    dominantScript = OcrScript.TESSERACT_OFFLINE,
                    guessedLangCode = guessed,
                    hasNonAsciiLetters = true,
                    letterCount = totalLetters,
                    isLikelyTranslatable = true,
                    needsLanguageDisambiguation = true
                )
            }
            greek > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "el", true, totalLetters, true)
            hebrew > 0 -> ScriptAnalysis(OcrScript.TESSERACT_OFFLINE, "he", true, totalLetters, true)
            else -> {
                val guessed = if (hasVietnameseSpecificDiacritics(text)) "vi" else null
                ScriptAnalysis(OcrScript.LATIN, guessed, latinExtended > 0, totalLetters, true)
            }
        }
    }

    fun isLikelyPureEnglish(text: String): Boolean {
        val analysis = analyze(text)
        if (analysis.hasNonAsciiLetters) return false
        val words = text.lowercase()
            .split(Regex("[^a-z]+"))
            .filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val hits = words.count { it in commonEnglishWords }
        return hits > 0 && (hits.toFloat() / words.size >= 0.45f || (words.size == 1 && hits == 1))
    }

    private fun hasVietnameseSpecificDiacritics(text: String): Boolean {
        for (ch in text) {
            val c = ch.code
            if (c in 0x1EA0..0x1EF9 || c == 0x0110 || c == 0x0111 ||
                c == 0x0102 || c == 0x0103 || c == 0x01A0 || c == 0x01A1 ||
                c == 0x01AF || c == 0x01B0
            ) {
                return true
            }
        }
        return false
    }
}
