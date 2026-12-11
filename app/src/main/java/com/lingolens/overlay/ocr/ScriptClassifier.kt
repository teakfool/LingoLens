package com.lingolens.overlay.ocr

import com.lingolens.overlay.model.OcrScript

/**
 * Ultra-fast Unicode script classifier and text noise filter.
 * Runs in microseconds on-device to:
 * 1. Instantly identify Asian & global scripts without waiting on ML Language ID.
 * 2. Skip pure numbers, FPS counters, timers, punctuation, and already-English text
 *    so game HUD stats ("HP 1200/1500", "99%", "12:45") don't get covered by overlay clutter.
 */
object ScriptClassifier {

    data class ScriptAnalysis(
        val dominantScript: OcrScript,
        val guessedLangCode: String?,
        val hasNonAsciiLetters: Boolean,
        val letterCount: Int,
        val isLikelyTranslatable: Boolean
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
        var thai = 0
        var arabic = 0
        var cyrillic = 0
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
                // Devanagari (Hindi, Marathi, Sanskrit, Nepali)
                code in 0x0900..0x097F -> devanagari++
                // Thai
                code in 0x0E00..0x0E7F -> thai++
                // Arabic / Persian / Urdu
                code in 0x0600..0x06FF || code in 0x0750..0x077F -> arabic++
                // Cyrillic (Russian, Ukrainian, Bulgarian)
                code in 0x0400..0x04FF -> cyrillic++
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
            thai + arabic + cyrillic + greek + hebrew + latinAscii + latinExtended
        val nonAsciiLetters = totalLetters - latinAscii

        // Pure punctuation, symbols, single-char noise, or pure numbers/scores
        if (totalLetters == 0) {
            return ScriptAnalysis(OcrScript.LATIN, null, false, 0, false)
        }
        // Single ASCII letter (e.g. "A", "X" game button prompt) isn't worth translating,
        // whereas a single CJK/Kanji/Hangul character (e.g. "戦", "火", "戻る", "はい") IS meaningful!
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
            cjkHan > 0 -> ScriptAnalysis(OcrScript.CHINESE, "zh", true, totalLetters, true)
            devanagari > 0 -> ScriptAnalysis(OcrScript.DEVANAGARI, "hi", true, totalLetters, true)
            thai > 0 -> ScriptAnalysis(OcrScript.CLOUD_EXTENDED, "th", true, totalLetters, true)
            arabic > 0 -> ScriptAnalysis(OcrScript.CLOUD_EXTENDED, "ar", true, totalLetters, true)
            cyrillic > 0 -> ScriptAnalysis(OcrScript.CLOUD_EXTENDED, "ru", true, totalLetters, true)
            greek > 0 -> ScriptAnalysis(OcrScript.CLOUD_EXTENDED, "el", true, totalLetters, true)
            hebrew > 0 -> ScriptAnalysis(OcrScript.CLOUD_EXTENDED, "he", true, totalLetters, true)
            else -> {
                // Latin script (Vietnamese, Indonesian, Spanish, French, German, English, etc.)
                val guessed = if (hasVietnameseSpecificDiacritics(text)) "vi" else null
                ScriptAnalysis(OcrScript.LATIN, guessed, latinExtended > 0, totalLetters, true)
            }
        }
    }

    /**
     * Quick heuristic check for text that is clearly already English so we can skip
     * translating English UI chrome when `skipEnglishText = true`.
     */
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
            // Vietnamese-specific precomposed letters (ă, đ, ơ, ư, and tone+vowel combos in 0x1EA0..0x1EF9)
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
