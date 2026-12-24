package com.lingolens.overlay.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.util.Base64
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.lingolens.overlay.model.DetectedTextBox
import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.OcrScript
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.TextGranularity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min

/**
 * Unified 53-language offline screen OCR engine combining:
 * 1. Bundled 16 KB-aligned ML Kit Text Recognition v2 (Japanese, Chinese, Korean, Devanagari, Latin).
 * 2. Bundled 16 KB-aligned Tesseract 5.5.1 LSTM OCR (Persian/Farsi, Arabic, Urdu, Thai, Russian,
 *    Ukrainian, Bulgarian, Greek, Hebrew, Bengali, Tamil, Telugu, Kannada, Gujarati, Georgian).
 * 3. Optional Google Cloud Vision OCR override if the user supplies their own API key.
 *
 * Also samples exact perimeter RGB color + luminance around every text box for Seamless Cover
 * and Adaptive Grey rendering with zero bleed-through.
 */
class ScreenOcrEngine(private val context: Context) {

    data class OcrOutcome(
        val boxes: List<DetectedTextBox>,
        val rawBlockCount: Int = 0,
        val activeEngineLabel: String = "ML Kit",
        val errorMessage: String? = null
    )

    private val recognizers = mutableMapOf<OcrScript, TextRecognizer>()
    val tesseractEngine = TesseractOcrEngine(context)

    @Volatile
    private var lastAutoMatchedMlScript: OcrScript? = null

    @Volatile
    private var lastAutoMatchedTessLang: String? = null

    private fun getRecognizer(script: OcrScript): TextRecognizer {
        return synchronized(recognizers) {
            recognizers.getOrPut(script) {
                when (script) {
                    OcrScript.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                    OcrScript.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                    OcrScript.KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                    OcrScript.DEVANAGARI -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                    OcrScript.LATIN, OcrScript.TESSERACT_OFFLINE -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                }
            }
        }
    }

    suspend fun recognizeScreen(
        frame: Bitmap,
        screenWidth: Int,
        screenHeight: Int,
        config: OverlayConfig,
        downloadedTranslateCodes: Set<String> = emptySet(),
        excludedRects: List<RectF> = emptyList()
    ): OcrOutcome = withContext(Dispatchers.Default) {
        if (frame.isRecycled) return@withContext OcrOutcome(emptyList(), errorMessage = "Frame recycled")
        val frameWidth = frame.width
        val frameHeight = frame.height
        if (frameWidth <= 2 || frameHeight <= 2) return@withContext OcrOutcome(emptyList())

        val cropLeft: Int
        val cropTop: Int
        val workBitmap: Bitmap
        val ownsWorkBitmap: Boolean

        if (config.useFocusRegion && !config.focusRegion.isFullScreen) {
            val r = config.focusRegion
            cropLeft = (r.left * frameWidth).toInt().coerceIn(0, frameWidth - 2)
            cropTop = (r.top * frameHeight).toInt().coerceIn(0, frameHeight - 2)
            val cropRight = (r.right * frameWidth).toInt().coerceIn(cropLeft + 2, frameWidth)
            val cropBottom = (r.bottom * frameHeight).toInt().coerceIn(cropTop + 2, frameHeight)
            workBitmap = Bitmap.createBitmap(frame, cropLeft, cropTop, cropRight - cropLeft, cropBottom - cropTop)
            ownsWorkBitmap = true
        } else {
            cropLeft = 0
            cropTop = 0
            workBitmap = frame
            ownsWorkBitmap = false
        }

        val scaleX = screenWidth.toFloat() / frameWidth.toFloat()
        val scaleY = screenHeight.toFloat() / frameHeight.toFloat()

        try {
            val selectedLang = LanguageCatalog.findByCode(config.sourceLanguageCode)

            // 1. Explicit Tesseract-script language (Persian/Farsi, Arabic, Urdu, Thai, Russian, Bengali, etc.)
            if (selectedLang != null && selectedLang.usesTesseractOcr) {
                if (config.cloudVisionApiKey.isNotBlank()) {
                    val cloudBoxes = recognizeWithCloudVision(
                        bitmap = workBitmap,
                        apiKey = config.cloudVisionApiKey,
                        cropLeft = cropLeft,
                        cropTop = cropTop,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        langHint = selectedLang.code,
                        excludedRects = excludedRects
                    )
                    if (cloudBoxes.isNotEmpty()) {
                        return@withContext OcrOutcome(
                            boxes = cloudBoxes,
                            rawBlockCount = cloudBoxes.size,
                            activeEngineLabel = "Cloud Vision (${selectedLang.flagBadge})"
                        )
                    }
                }
                return@withContext runTesseractForLanguage(
                    workBitmap = workBitmap,
                    langCode = selectedLang.code,
                    tessCode = selectedLang.tesseractCode!!,
                    granularity = config.granularity,
                    cropLeft = cropLeft,
                    cropTop = cropTop,
                    scaleX = scaleX,
                    scaleY = scaleY,
                    excludedRects = excludedRects
                )
            }

            // 2. If in Auto-Detect and we previously locked onto a downloaded Tesseract language (e.g. Persian!), try it first!
            if (config.sourceLanguageCode == LanguageCatalog.AUTO_DETECT_CODE) {
                val cachedTessCode = lastAutoMatchedTessLang
                val cachedTessLang = LanguageCatalog.findByCode(cachedTessCode)
                if (cachedTessLang?.tesseractCode != null &&
                    cachedTessLang.mlKitTranslateCode in downloadedTranslateCodes
                ) {
                    val tessOutcome = runTesseractForLanguage(
                        workBitmap = workBitmap,
                        langCode = cachedTessLang.code,
                        tessCode = cachedTessLang.tesseractCode,
                        granularity = config.granularity,
                        cropLeft = cropLeft,
                        cropTop = cropTop,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        excludedRects = excludedRects
                    )
                    if (tessOutcome.boxes.any { ScriptClassifier.analyze(it.sourceText).hasNonAsciiLetters }) {
                        return@withContext tessOutcome
                    }
                    lastAutoMatchedTessLang = null
                }
            }

            // 3. Bundled ML Kit v2 multi-script OCR (Japanese, Chinese, Korean, Devanagari, Latin)
            val scriptPlan = buildMlKitScriptPlan(config, downloadedTranslateCodes)
            val inputImage = InputImage.fromBitmap(workBitmap, 0)
            var lastError: String? = null
            var bestBoxes = emptyList<DetectedTextBox>()
            var bestScript = scriptPlan.first()
            var bestScore = -1f
            var totalRawBlocks = 0

            for (script in scriptPlan) {
                val result = try {
                    getRecognizer(script).process(inputImage).await()
                } catch (e: Exception) {
                    Log.e(TAG, "ML Kit OCR failed for $script: ${e.message}", e)
                    lastError = "${script.displayName} OCR error: ${e.message}"
                    continue
                }

                totalRawBlocks = max(totalRawBlocks, result.textBlocks.size)
                val extracted = mutableListOf<DetectedTextBox>()
                extractMlKitDetections(
                    result = result,
                    script = script,
                    workBitmap = workBitmap,
                    cropLeft = cropLeft,
                    cropTop = cropTop,
                    scaleX = scaleX,
                    scaleY = scaleY,
                    granularity = config.granularity,
                    excludedRects = excludedRects,
                    out = extracted
                )

                val deduped = deduplicateOverlappingDetections(extracted)
                val cleaned = if (config.granularity != TextGranularity.WORD) {
                    mergeAdjacentSameLineFragments(deduped)
                } else {
                    deduped
                }

                val hasKana = cleaned.any { containsJapaneseKana(it.sourceText) }
                val hasHangul = cleaned.any { containsHangul(it.sourceText) }
                val hasDevanagari = cleaned.any { containsDevanagari(it.sourceText) }
                val hasCjk = cleaned.any { containsCjkIdeograph(it.sourceText) }
                val nonAsciiChars = cleaned.sumOf { box -> box.sourceText.count { ch -> ch.code > 127 } }

                var score = cleaned.size * 10f + nonAsciiChars * 1.5f
                // Strongly favor Chinese OCR when screen has Hanzi/Kanji with ZERO Hiragana/Katakana!
                if (script == OcrScript.CHINESE && hasCjk && !hasKana) score += 80f
                if (script == OcrScript.JAPANESE && hasKana) score += 90f
                if (script == OcrScript.KOREAN && hasHangul) score += 90f
                if (script == OcrScript.DEVANAGARI && hasDevanagari) score += 90f

                if (score > bestScore && cleaned.isNotEmpty()) {
                    bestScore = score
                    bestBoxes = cleaned
                    bestScript = script
                }

                if (config.sourceLanguageCode != LanguageCatalog.AUTO_DETECT_CODE) {
                    break
                }

                // Only break early in AUTO mode when the matched script is unambiguous!
                // (Pure Hanzi with zero Hiragana/Katakana must still test OcrScript.CHINESE so Simplified Chinese games aren't misread by Japanese OCR!)
                val unambiguousMatch = when (script) {
                    OcrScript.JAPANESE -> hasKana
                    OcrScript.CHINESE -> hasCjk && !hasKana
                    OcrScript.KOREAN -> hasHangul
                    OcrScript.DEVANAGARI -> hasDevanagari
                    else -> false
                }
                if (unambiguousMatch) {
                    lastAutoMatchedMlScript = script
                    break
                }
            }

            if (config.sourceLanguageCode == LanguageCatalog.AUTO_DETECT_CODE && bestBoxes.isNotEmpty()) {
                val hasNonAscii = bestBoxes.any { ScriptClassifier.analyze(it.sourceText).hasNonAsciiLetters }
                if (hasNonAscii) {
                    lastAutoMatchedMlScript = bestScript
                }
            }

            // 4. Smart Auto-Detect fallback to user's downloaded Tesseract languages (Persian, Arabic, Thai, Russian, etc.)
            //    when ML Kit found 0 non-English foreign boxes!
            val hasUsefulMlForeign = bestBoxes.any { box ->
                val a = ScriptClassifier.analyze(box.sourceText)
                a.hasNonAsciiLetters || !ScriptClassifier.isLikelyPureEnglish(box.sourceText)
            }
            if (config.sourceLanguageCode == LanguageCatalog.AUTO_DETECT_CODE && !hasUsefulMlForeign) {
                val tessCandidates = LanguageCatalog.allLanguages
                    .filter { it.usesTesseractOcr && it.mlKitTranslateCode in downloadedTranslateCodes }
                    .take(2)
                for (cand in tessCandidates) {
                    val tessRes = runTesseractForLanguage(
                        workBitmap = workBitmap,
                        langCode = cand.code,
                        tessCode = cand.tesseractCode!!,
                        granularity = config.granularity,
                        cropLeft = cropLeft,
                        cropTop = cropTop,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        excludedRects = excludedRects
                    )
                    if (tessRes.boxes.any { ScriptClassifier.analyze(it.sourceText).hasNonAsciiLetters }) {
                        lastAutoMatchedTessLang = cand.code
                        return@withContext tessRes
                    }
                }
            }

            OcrOutcome(
                boxes = bestBoxes,
                rawBlockCount = totalRawBlocks,
                activeEngineLabel = bestScript.displayName,
                errorMessage = if (bestBoxes.isEmpty()) lastError else null
            )
        } finally {
            if (ownsWorkBitmap && !workBitmap.isRecycled) {
                workBitmap.recycle()
            }
        }
    }

    private suspend fun runTesseractForLanguage(
        workBitmap: Bitmap,
        langCode: String,
        tessCode: String,
        granularity: TextGranularity,
        cropLeft: Int,
        cropTop: Int,
        scaleX: Float,
        scaleY: Float,
        excludedRects: List<RectF>
    ): OcrOutcome {
        val result = tesseractEngine.recognize(workBitmap, tessCode, granularity)
        val rawList = result.getOrElse { err ->
            return OcrOutcome(
                boxes = emptyList(),
                activeEngineLabel = "Tesseract ($tessCode)",
                errorMessage = err.message ?: "Tesseract OCR error ($tessCode)"
            )
        }

        val out = mutableListOf<DetectedTextBox>()
        for (item in rawList) {
            appendIfValid(
                text = item.text,
                box = item.rect,
                langTag = langCode,
                script = OcrScript.TESSERACT_OFFLINE,
                workBitmap = workBitmap,
                cropLeft = cropLeft,
                cropTop = cropTop,
                scaleX = scaleX,
                scaleY = scaleY,
                excludedRects = excludedRects,
                out = out
            )
        }

        val deduped = deduplicateOverlappingDetections(out)
        val finalBoxes = if (granularity != TextGranularity.WORD) {
            mergeAdjacentSameLineFragments(deduped)
        } else {
            deduped
        }

        return OcrOutcome(
            boxes = finalBoxes,
            rawBlockCount = rawList.size,
            activeEngineLabel = "Tesseract 5 (${langCode.uppercase()})"
        )
    }

    private fun buildMlKitScriptPlan(
        config: OverlayConfig,
        downloadedTranslateCodes: Set<String>
    ): List<OcrScript> {
        if (config.sourceLanguageCode != LanguageCatalog.AUTO_DETECT_CODE) {
            val lang = LanguageCatalog.findByCode(config.sourceLanguageCode)
            val script = lang?.ocrScript ?: OcrScript.LATIN
            return listOf(if (script == OcrScript.TESSERACT_OFFLINE) OcrScript.LATIN else script)
        }

        val plan = LinkedHashSet<OcrScript>()
        lastAutoMatchedMlScript?.let { plan += it }
        val primary = config.autoDetectPrimaryAsiaScript
        plan += if (primary == OcrScript.TESSERACT_OFFLINE) OcrScript.JAPANESE else primary

        // Always pair Chinese right after Japanese (and vice-versa) so AUTO detects Simplified Chinese games cleanly!
        if (OcrScript.JAPANESE in plan) plan += OcrScript.CHINESE
        if (OcrScript.CHINESE in plan) plan += OcrScript.JAPANESE
        if ("zh" in downloadedTranslateCodes) plan += OcrScript.CHINESE
        if ("ja" in downloadedTranslateCodes) plan += OcrScript.JAPANESE
        if ("ko" in downloadedTranslateCodes) plan += OcrScript.KOREAN
        if ("hi" in downloadedTranslateCodes || "mr" in downloadedTranslateCodes) plan += OcrScript.DEVANAGARI

        return plan.take(3)
    }

    private fun extractMlKitDetections(
        result: Text,
        script: OcrScript,
        workBitmap: Bitmap,
        cropLeft: Int,
        cropTop: Int,
        scaleX: Float,
        scaleY: Float,
        granularity: TextGranularity,
        excludedRects: List<RectF>,
        out: MutableList<DetectedTextBox>
    ) {
        for (block in result.textBlocks) {
            when (granularity) {
                TextGranularity.BLOCK -> {
                    val rect = block.boundingBox ?: continue
                    appendIfValid(
                        text = block.text.trim(),
                        box = rect,
                        langTag = block.recognizedLanguage,
                        script = script,
                        workBitmap = workBitmap,
                        cropLeft = cropLeft,
                        cropTop = cropTop,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        excludedRects = excludedRects,
                        out = out
                    )
                }

                TextGranularity.LINE -> {
                    for (line in block.lines) {
                        val rect = line.boundingBox ?: continue
                        appendIfValid(
                            text = line.text.trim(),
                            box = rect,
                            langTag = line.recognizedLanguage.ifBlank { block.recognizedLanguage },
                            script = script,
                            workBitmap = workBitmap,
                            cropLeft = cropLeft,
                            cropTop = cropTop,
                            scaleX = scaleX,
                            scaleY = scaleY,
                            excludedRects = excludedRects,
                            out = out
                        )
                    }
                }

                TextGranularity.WORD -> {
                    for (line in block.lines) {
                        for (element in line.elements) {
                            val rect = element.boundingBox ?: continue
                            appendIfValid(
                                text = element.text.trim(),
                                box = rect,
                                langTag = element.recognizedLanguage.ifBlank { line.recognizedLanguage },
                                script = script,
                                workBitmap = workBitmap,
                                cropLeft = cropLeft,
                                cropTop = cropTop,
                                scaleX = scaleX,
                                scaleY = scaleY,
                                excludedRects = excludedRects,
                                out = out
                            )
                        }
                    }
                }
            }
        }
    }

    private fun appendIfValid(
        text: String,
        box: Rect,
        langTag: String?,
        script: OcrScript,
        workBitmap: Bitmap,
        cropLeft: Int,
        cropTop: Int,
        scaleX: Float,
        scaleY: Float,
        excludedRects: List<RectF>,
        out: MutableList<DetectedTextBox>
    ) {
        if (text.isEmpty() || box.width() < 5 || box.height() < 5) return
        val analysis = ScriptClassifier.analyze(text)
        if (!analysis.isLikelyTranslatable) return

        val screenRect = RectF(
            (box.left + cropLeft) * scaleX,
            (box.top + cropTop) * scaleY,
            (box.right + cropLeft) * scaleX,
            (box.bottom + cropTop) * scaleY
        )

        if (excludedRects.any { overlapsSignificantly(screenRect, it) }) return

        val sampledBg = samplePerimeterBackground(workBitmap, box)
        val cleanLang = langTag?.takeIf { it.isNotBlank() && it != "und" } ?: analysis.guessedLangCode

        out += DetectedTextBox(
            sourceText = text,
            screenRect = screenRect,
            detectedLanguageTag = cleanLang,
            backgroundLuminance = sampledBg.luminance,
            backgroundColorRgb = sampledBg.rgb,
            scriptHint = analysis.dominantScript
        )
    }

    private data class BackgroundSample(val rgb: Int, val luminance: Float)

    /**
     * Samples perimeter pixels just outside the text bounding box to capture BOTH the true
     * underlying surface RGB color (for Seamless Color-Match Cover) and luminance (for Adaptive Grey).
     */
    private fun samplePerimeterBackground(bitmap: Bitmap, box: Rect): BackgroundSample {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 2 || h <= 2 || bitmap.isRecycled) {
            return BackgroundSample(Color.rgb(28, 32, 40), 0.25f)
        }

        val pad = 3
        val left = (box.left - pad).coerceIn(0, w - 1)
        val right = (box.right + pad).coerceIn(0, w - 1)
        val top = (box.top - pad).coerceIn(0, h - 1)
        val bottom = (box.bottom + pad).coerceIn(0, h - 1)

        val rs = ArrayList<Int>(20)
        val gs = ArrayList<Int>(20)
        val bs = ArrayList<Int>(20)
        val steps = 4

        for (i in 0..steps) {
            val frac = i.toFloat() / steps
            val x = (left + (right - left) * frac).toInt().coerceIn(0, w - 1)
            val y = (top + (bottom - top) * frac).toInt().coerceIn(0, h - 1)

            val samples = intArrayOf(
                bitmap.getPixel(x, top),
                bitmap.getPixel(x, bottom),
                bitmap.getPixel(left, y),
                bitmap.getPixel(right, y)
            )
            for (px in samples) {
                rs += Color.red(px)
                gs += Color.green(px)
                bs += Color.blue(px)
            }
        }

        if (rs.isEmpty()) return BackgroundSample(Color.rgb(28, 32, 40), 0.25f)

        // Use median channel values to ignore stray borders or neighboring text glyphs
        rs.sort()
        gs.sort()
        bs.sort()
        val mid = rs.size / 2
        val mr = rs[mid]
        val mg = gs[mid]
        val mb = bs[mid]
        val lum = (0.2126f * mr + 0.7152f * mg + 0.0722f * mb) / 255f
        return BackgroundSample(Color.rgb(mr, mg, mb), lum.coerceIn(0f, 1f))
    }

    private fun overlapsSignificantly(a: RectF, b: RectF): Boolean {
        val interL = max(a.left, b.left)
        val interT = max(a.top, b.top)
        val interR = min(a.right, b.right)
        val interB = min(a.bottom, b.bottom)
        if (interR <= interL || interB <= interT) return false
        val interArea = (interR - interL) * (interB - interT)
        val areaA = max(1f, a.width() * a.height())
        return (interArea / areaA) > 0.35f
    }

    private fun deduplicateOverlappingDetections(boxes: List<DetectedTextBox>): List<DetectedTextBox> {
        if (boxes.size <= 1) return boxes
        val kept = mutableListOf<DetectedTextBox>()
        for (candidate in boxes) {
            val duplicate = kept.any { existing -> computeIoU(existing.screenRect, candidate.screenRect) > 0.55f }
            if (!duplicate) kept += candidate
        }
        return kept
    }

    /**
     * Merges horizontally fragmented pieces of the same continuous prose line (common on dense
     * game footers and articles) while keeping separate buttons distinct by verifying tight
     * baseline alignment, narrow gap (< 1.05 * lineHeight), and matching perimeter background color.
     */
    private fun mergeAdjacentSameLineFragments(boxes: List<DetectedTextBox>): List<DetectedTextBox> {
        if (boxes.size <= 1) return boxes
        val sorted = boxes.sortedWith(compareBy<DetectedTextBox> { it.screenRect.top }.thenBy { it.screenRect.left })
        val merged = mutableListOf<DetectedTextBox>()
        val used = BooleanArray(sorted.size)

        for (i in sorted.indices) {
            if (used[i]) continue
            used[i] = true
            var acc = sorted[i]

            var extended = true
            while (extended) {
                extended = false
                var bestIdx = -1
                var bestGap = Float.MAX_VALUE

                for (j in sorted.indices) {
                    if (used[j]) continue
                    val cand = sorted[j]
                    val aRect = acc.screenRect
                    val bRect = cand.screenRect

                    val minH = max(1f, min(aRect.height(), bRect.height()))
                    val maxH = max(aRect.height(), bRect.height())
                    if (maxH / minH > 1.38f) continue

                    val centerYDiff = kotlin.math.abs(aRect.centerY() - bRect.centerY())
                    if (centerYDiff > minH * 0.35f) continue

                    val gap = bRect.left - aRect.right
                    if (gap < -minH * 0.25f || gap > minH * 1.05f) continue

                    // Different button backgrounds stay separate! Only merge continuous same-surface text.
                    if (rgbDistance(acc.backgroundColorRgb, cand.backgroundColorRgb) > 52) continue

                    if (gap < bestGap) {
                        bestGap = gap
                        bestIdx = j
                    }
                }

                if (bestIdx >= 0) {
                    used[bestIdx] = true
                    val next = sorted[bestIdx]
                    val joiner = if (isNoSpaceScript(acc.sourceText) && isNoSpaceScript(next.sourceText)) "" else " "
                    val combinedRect = RectF(
                        min(acc.screenRect.left, next.screenRect.left),
                        min(acc.screenRect.top, next.screenRect.top),
                        max(acc.screenRect.right, next.screenRect.right),
                        max(acc.screenRect.bottom, next.screenRect.bottom)
                    )
                    acc = acc.copy(
                        sourceText = acc.sourceText + joiner + next.sourceText,
                        screenRect = combinedRect,
                        backgroundLuminance = (acc.backgroundLuminance + next.backgroundLuminance) * 0.5f
                    )
                    extended = true
                }
            }
            merged += acc
        }
        return merged
    }

    private fun rgbDistance(c1: Int, c2: Int): Int {
        val dr = kotlin.math.abs(Color.red(c1) - Color.red(c2))
        val dg = kotlin.math.abs(Color.green(c1) - Color.green(c2))
        val db = kotlin.math.abs(Color.blue(c1) - Color.blue(c2))
        return max(dr, max(dg, db))
    }

    private fun isNoSpaceScript(text: String): Boolean {
        return text.any { ch ->
            ch.code in 0x4E00..0x9FFF || ch.code in 0x3040..0x30FF || ch.code in 0x0E00..0x0E7F
        }
    }

    private fun containsJapaneseKana(text: String): Boolean =
        text.any { it.code in 0x3040..0x30FF || it.code in 0x31F0..0x31FF }

    private fun containsCjkIdeograph(text: String): Boolean =
        text.any { it.code in 0x4E00..0x9FFF || it.code in 0x3400..0x4DBF }

    private fun containsHangul(text: String): Boolean =
        text.any { it.code in 0xAC00..0xD7AF || it.code in 0x1100..0x11FF }

    private fun containsDevanagari(text: String): Boolean =
        text.any { it.code in 0x0900..0x097F }

    private fun computeIoU(a: RectF, b: RectF): Float {
        val interL = max(a.left, b.left)
        val interT = max(a.top, b.top)
        val interR = min(a.right, b.right)
        val interB = min(a.bottom, b.bottom)
        if (interR <= interL || interB <= interT) return 0f
        val inter = (interR - interL) * (interB - interT)
        val union = a.width() * a.height() + b.width() * b.height() - inter
        return if (union > 0f) inter / union else 0f
    }

    private suspend fun recognizeWithCloudVision(
        bitmap: Bitmap,
        apiKey: String,
        cropLeft: Int,
        cropTop: Int,
        scaleX: Float,
        scaleY: Float,
        langHint: String,
        excludedRects: List<RectF>
    ): List<DetectedTextBox> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 78, stream)
            val base64Img = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)

            val payload = JSONObject().put(
                "requests",
                JSONArray().put(
                    JSONObject()
                        .put("image", JSONObject().put("content", base64Img))
                        .put("features", JSONArray().put(JSONObject().put("type", "TEXT_DETECTION")))
                        .put("imageContext", JSONObject().put("languageHints", JSONArray().put(langHint)))
                )
            )

            val url = URL("https://vision.googleapis.com/v1/images:annotate?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 5000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return@runCatching emptyList()
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val out = mutableListOf<DetectedTextBox>()
            val responses = JSONObject(body).optJSONArray("responses") ?: return@runCatching out
            val first = responses.optJSONObject(0) ?: return@runCatching out
            val annotations = first.optJSONArray("textAnnotations") ?: return@runCatching out

            for (i in 1 until annotations.length()) {
                val item = annotations.optJSONObject(i) ?: continue
                val text = item.optString("description").trim()
                val vertices = item.optJSONObject("boundingPoly")?.optJSONArray("vertices") ?: continue
                var minX = Int.MAX_VALUE
                var minY = Int.MAX_VALUE
                var maxX = Int.MIN_VALUE
                var maxY = Int.MIN_VALUE
                for (v in 0 until vertices.length()) {
                    val pt = vertices.optJSONObject(v) ?: continue
                    val x = pt.optInt("x", 0)
                    val y = pt.optInt("y", 0)
                    minX = min(minX, x)
                    minY = min(minY, y)
                    maxX = max(maxX, x)
                    maxY = max(maxY, y)
                }
                if (maxX > minX && maxY > minY) {
                    appendIfValid(
                        text = text,
                        box = Rect(minX, minY, maxX, maxY),
                        langTag = langHint,
                        script = OcrScript.TESSERACT_OFFLINE,
                        workBitmap = bitmap,
                        cropLeft = cropLeft,
                        cropTop = cropTop,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        excludedRects = excludedRects,
                        out = out
                    )
                }
            }
            out
        }.getOrElse { e ->
            Log.w(TAG, "Cloud Vision OCR fallback failed: ${e.message}")
            emptyList()
        }
    }

    fun close() {
        synchronized(recognizers) {
            recognizers.values.forEach { runCatching { it.close() } }
            recognizers.clear()
        }
        tesseractEngine.close()
    }

    companion object {
        private const val TAG = "ScreenOcrEngine"
    }
}
