package com.lingolens.overlay

import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.LanguageRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageCatalogTest {

    @Test
    fun startsWithMajorAsianLanguagesAndContinuesGlobally() {
        val all = LanguageCatalog.allLanguages
        assertTrue("Catalog should include 45+ languages", all.size >= 45)
        assertEquals(LanguageRegion.ASIA_PRIORITY, all.first().region)

        val priorityAsia = LanguageCatalog.byRegion(LanguageRegion.ASIA_PRIORITY).map { it.code }.toSet()
        listOf("ja", "zh", "ko", "hi", "vi", "id", "ms", "tl", "mr").forEach { code ->
            assertTrue("Expected major Asian language $code", code in priorityAsia)
        }

        // Extended Asia + Middle East + Global languages present
        listOf("th", "bn", "ta", "ar", "es", "fr", "de", "pt", "it", "ru", "sw").forEach { code ->
            assertNotNull("Expected global language $code", LanguageCatalog.findByCode(code))
        }
    }

    @Test
    fun languageCodesAreUnique() {
        val codes = LanguageCatalog.allLanguages.map { it.code }
        assertEquals(codes.size, codes.toSet().size)
    }
}
