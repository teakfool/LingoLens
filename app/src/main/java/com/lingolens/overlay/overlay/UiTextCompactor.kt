package com.lingolens.overlay.overlay

/**
 * Cleans noisy OCR/MT punctuation artifacts and optionally tightens verbose English labels
 * so small game buttons and HUD badges stay crisp and readable without overflowing.
 */
object UiTextCompactor {

    private val whitespaceRegex = Regex("\\s+")
    private val trailingJunkQuoteRegex = Regex("""[\s"'`“”‘’]+$""")
    private val leadingJunkQuoteRegex = Regex("""^[\s"'`“”‘’]+""")

    fun formatForPill(
        translatedText: String,
        isTightBox: Boolean,
        conciseEnabled: Boolean
    ): String {
        var text = translatedText.replace(whitespaceRegex, " ").trim()
        if (text.isEmpty()) return ""

        // Strip unbalanced stray OCR quotes (e.g. `Relaxation tips "` -> `Relaxation tips`)
        val quoteCount = text.count { it == '"' || it == '\'' || it == '“' || it == '”' }
        if (quoteCount % 2 == 1) {
            text = text.replace(trailingJunkQuoteRegex, "").replace(leadingJunkQuoteRegex, "").trim()
        }

        // Collapse immediate exact duplicate tokens caused by OCR echo (e.g. "Start Start" -> "Start")
        text = collapseRepeatedPhrases(text)

        if (!conciseEnabled) return text

        // Safe universal compact abbreviations for legal/UI boilerplate
        text = text
            .replace("Technology Co., Ltd.", "Tech Ltd.", ignoreCase = true)
            .replace("Co., Ltd.", "Ltd.", ignoreCase = true)
            .replace("Co.,Ltd.", "Ltd.", ignoreCase = true)
            .replace("Limited Company", "Ltd.", ignoreCase = true)
            .replace("Corporation", "Corp.", ignoreCase = true)

        if (isTightBox) {
            // Trim filler prefixes on compact game buttons (only when >1 word remains)
            val lower = text.lowercase()
            text = when {
                lower.startsWith("please ") && text.length > 10 -> text.substring(7).replaceFirstChar { it.uppercase() }
                lower.startsWith("click to ") && text.length > 12 -> text.substring(9).replaceFirstChar { it.uppercase() }
                lower.startsWith("tap to ") && text.length > 10 -> text.substring(7).replaceFirstChar { it.uppercase() }
                lower.startsWith("the ") && text.length in 7..22 -> text.substring(4).replaceFirstChar { it.uppercase() }
                else -> text
            }
            // Drop trailing period on short button labels
            if (text.length <= 28 && text.endsWith(".") && !text.endsWith("...") && !text.endsWith("Ltd.") && !text.endsWith("Corp.")) {
                text = text.dropLast(1)
            }
        }

        return text.trim()
    }

    private fun collapseRepeatedPhrases(input: String): String {
        val words = input.split(' ').filter { it.isNotEmpty() }
        if (words.size < 2) return input

        // Collapse immediate repeated word ("OK OK" -> "OK")
        val dedupWords = ArrayList<String>(words.size)
        for (w in words) {
            if (dedupWords.isEmpty() || !dedupWords.last().equals(w, ignoreCase = true)) {
                dedupWords += w
            }
        }

        // Collapse repeated 2-word or 3-word tail (e.g. "23 service three countries 23 service" -> "23 service three countries")
        if (dedupWords.size >= 4) {
            for (k in 2..minOf(3, dedupWords.size / 2)) {
                val head = dedupWords.subList(0, k).joinToString(" ").lowercase()
                val tail = dedupWords.subList(dedupWords.size - k, dedupWords.size).joinToString(" ").lowercase()
                if (head == tail) {
                    return dedupWords.subList(0, dedupWords.size - k).joinToString(" ")
                }
            }
        }
        return dedupWords.joinToString(" ")
    }
}
