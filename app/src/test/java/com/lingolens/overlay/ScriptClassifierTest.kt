package com.lingolens.overlay

import com.lingolens.overlay.model.OcrScript
import com.lingolens.overlay.ocr.ScriptClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptClassifierTest {

    @Test
    fun detectsMajorAsianScriptsAccurately() {
        val ja = ScriptClassifier.analyze("必殺技を発動しますか？")
        assertEquals(OcrScript.JAPANESE, ja.dominantScript)
        assertEquals("ja", ja.guessedLangCode)
        assertTrue(ja.isLikelyTranslatable)

        val zh = ScriptClassifier.analyze("开始新的冒险任务")
        assertEquals(OcrScript.CHINESE, zh.dominantScript)
        assertEquals("zh", zh.guessedLangCode)
        assertTrue(zh.isLikelyTranslatable)

        val ko = ScriptClassifier.analyze("새로운 퀘스트가 도착했습니다")
        assertEquals(OcrScript.KOREAN, ko.dominantScript)
        assertEquals("ko", ko.guessedLangCode)
        assertTrue(ko.isLikelyTranslatable)

        val hi = ScriptClassifier.analyze("आज की ताज़ा खबरें")
        assertEquals(OcrScript.DEVANAGARI, hi.dominantScript)
        assertEquals("hi", hi.guessedLangCode)
        assertTrue(hi.isLikelyTranslatable)

        val vi = ScriptClassifier.analyze("Tiếng Việt hôm nay rất đẹp")
        assertEquals(OcrScript.LATIN, vi.dominantScript)
        assertEquals("vi", vi.guessedLangCode)
        assertTrue(vi.isLikelyTranslatable)

        val th = ScriptClassifier.analyze("สวัสดีชาวโลก")
        assertEquals(OcrScript.CLOUD_EXTENDED, th.dominantScript)
        assertEquals("th", th.guessedLangCode)
        assertTrue(th.isLikelyTranslatable)
    }

    @Test
    fun filtersGameHudNumbersAndSingleCharPrompts() {
        assertFalse(ScriptClassifier.analyze("1200 / 1500").isLikelyTranslatable)
        assertFalse(ScriptClassifier.analyze("LV.99").isLikelyTranslatable)
        assertFalse(ScriptClassifier.analyze("98%").isLikelyTranslatable)
        assertFalse(ScriptClassifier.analyze("A").isLikelyTranslatable)
        assertFalse(ScriptClassifier.analyze("...").isLikelyTranslatable)

        // Single Kanji / Hangul game button ("戦" = Fight) IS translatable!
        assertTrue(ScriptClassifier.analyze("戦").isLikelyTranslatable)
        assertTrue(ScriptClassifier.analyze("불").isLikelyTranslatable)
    }

    @Test
    fun identifiesAlreadyEnglishText() {
        assertTrue(ScriptClassifier.isLikelyPureEnglish("Start New Game"))
        assertTrue(ScriptClassifier.isLikelyPureEnglish("Settings"))
        assertFalse(ScriptClassifier.isLikelyPureEnglish("ゲームの開始"))
        assertFalse(ScriptClassifier.isLikelyPureEnglish("Cómo jugar el nivel"))
    }
}
