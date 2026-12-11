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
        assertEquals(OcrScript.TESSERACT_OFFLINE, th.dominantScript)
        assertEquals("th", th.guessedLangCode)
        assertTrue(th.isLikelyTranslatable)
    }

    @Test
    fun detectsPersianFarsiArabicUrduAndExtendedScriptsAccurately() {
        // Persian / Farsi (with Persian-specific letters پ چ ژ گ ک ی)
        val fa = ScriptClassifier.analyze("سلام، به دنیای جدید خوش آمدید — بازی شروع شد")
        assertEquals(OcrScript.TESSERACT_OFFLINE, fa.dominantScript)
        assertEquals("fa", fa.guessedLangCode)
        assertTrue(fa.isLikelyTranslatable)

        // Persian with گ and چ
        val faChars = ScriptClassifier.analyze("چگونه بازی را شروع کنیم")
        assertEquals(OcrScript.TESSERACT_OFFLINE, faChars.dominantScript)
        assertEquals("fa", faChars.guessedLangCode)
        assertTrue(faChars.isLikelyTranslatable)

        // Urdu (with Urdu-specific letters ٹ ڈ ڑ ے ں ہ)
        val ur = ScriptClassifier.analyze("نیا کھیل شروع کریں")
        assertEquals(OcrScript.TESSERACT_OFFLINE, ur.dominantScript)
        assertEquals("ur", ur.guessedLangCode)
        assertTrue(ur.isLikelyTranslatable)

        // Arabic
        val ar = ScriptClassifier.analyze("مرحبا بكم في عالم جديد")
        assertEquals(OcrScript.TESSERACT_OFFLINE, ar.dominantScript)
        assertEquals("ar", ar.guessedLangCode)
        assertTrue(ar.isLikelyTranslatable)

        // Indic, Georgian, Hebrew, Cyrillic & Greek scripts
        assertEquals("bn", ScriptClassifier.analyze("নতুন খেলা শুরু করুন").guessedLangCode)
        assertEquals("ta", ScriptClassifier.analyze("புதிய விளையாட்டை தொடங்கு").guessedLangCode)
        assertEquals("te", ScriptClassifier.analyze("కొత్త ఆట ప్రారంభించండి").guessedLangCode)
        assertEquals("kn", ScriptClassifier.analyze("ಹೊಸ ಆಟ ಪ್ರಾರಂಭಿಸಿ").guessedLangCode)
        assertEquals("gu", ScriptClassifier.analyze("નવી રમત શરૂ કરો").guessedLangCode)
        assertEquals("ka", ScriptClassifier.analyze("ახალი თამაშის დაწყება").guessedLangCode)
        assertEquals("he", ScriptClassifier.analyze("התחל הרפתקה חדשה").guessedLangCode)
        assertEquals("el", ScriptClassifier.analyze("Ξεκινήστε μια νέα περιπέτεια").guessedLangCode)
        assertEquals("ru", ScriptClassifier.analyze("Начать новое приключение").guessedLangCode)
        assertEquals("uk", ScriptClassifier.analyze("Почати нову пригоду цієї гри").guessedLangCode)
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
        assertFalse(ScriptClassifier.isLikelyPureEnglish("سلام به همه"))
        assertFalse(ScriptClassifier.isLikelyPureEnglish("Cómo jugar el nivel"))
    }
}
