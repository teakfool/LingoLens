package com.lingolens.overlay

import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.LanguageRegion
import com.lingolens.overlay.model.OcrScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageCatalogTest {

    @Test
    fun startsWithMajorAsianLanguagesAndContinuesGlobally() {
        val all = LanguageCatalog.allLanguages
        assertEquals("Expected all 54 supported languages", 54, all.size)
        assertEquals(LanguageRegion.ASIA_PRIORITY, all.first().region)

        val priorityAsia = LanguageCatalog.byRegion(LanguageRegion.ASIA_PRIORITY).map { it.code }.toSet()
        listOf("ja", "zh", "ko", "hi", "vi", "id", "ms", "tl", "mr").forEach { code ->
            assertTrue("Expected major Asian language $code", code in priorityAsia)
        }

        // Extended Asia + Middle East (including Persian/Farsi) + Global languages present
        listOf("fa", "ar", "th", "ur", "bn", "ta", "te", "kn", "gu", "he", "ka", "es", "fr", "de", "pt", "it", "ru", "uk", "el", "bg", "sw").forEach { code ->
            assertNotNull("Expected global language $code", LanguageCatalog.findByCode(code))
        }
    }

    @Test
    fun everyLanguageHasOfflineOcrAndValidTesseractMapping() {
        for (lang in LanguageCatalog.allLanguages) {
            assertTrue("${lang.name} must support offline OCR", lang.supportsOfflineOcr)
            assertFalse("${lang.name} must have ML Kit translate code", lang.mlKitTranslateCode.isBlank())
            if (lang.ocrScript == OcrScript.TESSERACT_OFFLINE) {
                assertNotNull("${lang.name} must map to a Tesseract traineddata code", lang.tesseractCode)
                assertEquals(3, lang.tesseractCode!!.length)
            }
            // Verify lookup by both catalog code and ML Kit translate code
            assertEquals(lang, LanguageCatalog.findByCode(lang.code))
            assertEquals(lang, LanguageCatalog.findByCode(lang.mlKitTranslateCode))
        }

        val persian = LanguageCatalog.findByCode("fa")
        assertNotNull(persian)
        assertEquals("fas", persian!!.tesseractCode)
        assertTrue("fas" in LanguageCatalog.BUNDLED_TESSDATA_CODES)
        assertTrue("fa" in LanguageCatalog.quickWidgetLanguageCodes)
    }

    @Test
    fun languageCodesAreUnique() {
        val codes = LanguageCatalog.allLanguages.map { it.code }
        assertEquals(codes.size, codes.toSet().size)
    }
}
