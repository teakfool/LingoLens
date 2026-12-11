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
 * Multi-script screen OCR engine backed by BUNDLED 16 KB-aligned ML Kit Text Recognition v2
 * (Japanese, Chinese, Korean, Devanagari, and Latin), so sideloaded APKs work immediately
 * offline with zero Play Store dynamic module download failures.
 *
 * Also supports smart Auto-Detect script fallback across installed Asian models and
 * optional Google Cloud Vision OCR for extended scripts (Thai, Arabic, Cyrillic, Bengali, etc.).
 */
class ScreenOcrEngine(private val context: Context) {

    data class OcrOutcome(
        val boxes: List<DetectedTextBox>,
        val rawBlockCount: Int = 0,
        val activeScript: OcrScript = OcrScript.LATIN,
        val errorMessage: String? = null
    )

    private val recognizers = mutableMapOf<OcrScript, TextRecognizer>()

    @Volatile
    private var lastAutoMatchedScript: OcrScript? = null

    private fun getRecognizer(script: OcrScript): TextRecognizer {
        return synchronized(recognizers) {
            recognizers.getOrPut(script) {
                when (script) {
                    OcrScript.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                    OcrScript.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                    OcrScript.KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                    OcrScript.DEVANAGARI -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                    OcrScript.LATIN, OcrScript.CLOUD_EXTENDED -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                }
            }
        }
    }

    /**
     * Recognizes text inside [frame] (or cropped sub-region) and maps all bounding boxes
     * cleanly into physical screen coordinates ([screenWidth] x [screenHeight]), sampling
     * local pixel luminance behind each text box for adaptive contrast rendering.
     */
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

        // Optional Focus Box crop (e.g. targeting a game dialogue box)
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
            if (selectedLang != null && !selectedLang.supportsOfflineOcr && config.cloudVisionApiKey.isNotBlank()) {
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
                return@withContext OcrOutcome(
                    boxes = cloudBoxes,
                    rawBlockCount = cloudBoxes.size,
                    activeScript = OcrScript.CLOUD_EXTENDED
                )
            }

            val scriptPlan = buildScriptPlan(config, downloadedTranslateCodes)
            val inputImage = InputImage.fromBitmap(workBitmap, 0)
            var lastError: String? = null
            var bestBoxes = emptyList<DetectedTextBox>()
            var bestScript = scriptPlan.first()
            var totalRawBlocks = 0

            for (script in scriptPlan) {
                val result = try {
                    getRecognizer(script).process(inputImage).await()
                } catch (e: Exception) {
                    Log.e(TAG, "OCR failed for $script: ${e.message}", e)
                    lastError = "${script.displayName} OCR error: ${e.message}"
                    continue
                }

                totalRawBlocks = max(totalRawBlocks, result.textBlocks.size)
                val extracted = mutableListOf<DetectedTextBox>()
                extractDetections(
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
                if (deduped.size > bestBoxes.size) {
                    bestBoxes = deduped
                    bestScript = script
                }

                // Stop probing extra scripts the instant we find non-English foreign script text
                val hasNonAscii = deduped.any { ScriptClassifier.analyze(it.sourceText).hasNonAsciiLetters }
                if (hasNonAscii) {
                    if (config.sourceLanguageCode == LanguageCatalog.AUTO_DETECT_CODE) {
                        lastAutoMatchedScript = script
                    }
                    break
                }
                // In explicit single-language mode, only run the requested script
                if (config.sourceLanguageCode != LanguageCatalog.AUTO_DETECT_CODE) {
                    break
                }
            }

            OcrOutcome(
                boxes = bestBoxes,
                rawBlockCount = totalRawBlocks,
                activeScript = bestScript,
                errorMessage = if (bestBoxes.isEmpty()) lastError else null
            )
        } finally {
            if (ownsWorkBitmap && !workBitmap.isRecycled) {
                workBitmap.recycle()
            }
        }
    }

    /**
     * Builds an ordered list of OCR scripts to run:
     * - Explicit language mode -> exact matching script only (1 fast pass).
     * - Auto-Detect mode -> primary Asian script first (or last-matched script), followed by
     *   up to 2 other downloaded Asian scripts only if the first pass found no non-ASCII text.
     */
    private fun buildScriptPlan(
        config: OverlayConfig,
        downloadedTranslateCodes: Set<String>
    ): List<OcrScript> {
        if (config.sourceLanguageCode != LanguageCatalog.AUTO_DETECT_CODE) {
            val lang = LanguageCatalog.findByCode(config.sourceLanguageCode)
            val script = lang?.ocrScript ?: OcrScript.LATIN
            return listOf(if (script == OcrScript.CLOUD_EXTENDED) OcrScript.LATIN else script)
        }

        val plan = LinkedHashSet<OcrScript>()
        lastAutoMatchedScript?.let { plan += it }
        val primary = config.autoDetectPrimaryAsiaScript
        plan += if (primary == OcrScript.CLOUD_EXTENDED) OcrScript.JAPANESE else primary

        // Add scripts corresponding to offline models the user explicitly downloaded
        if ("ja" in downloadedTranslateCodes) plan += OcrScript.JAPANESE
        if ("zh" in downloadedTranslateCodes) plan += OcrScript.CHINESE
        if ("ko" in downloadedTranslateCodes) plan += OcrScript.KOREAN
        if ("hi" in downloadedTranslateCodes || "mr" in downloadedTranslateCodes) plan += OcrScript.DEVANAGARI

        // Cap fallback probes to at most 3 scripts so Auto-Detect stays snappy & battery-friendly
        return plan.take(3)
    }

    private fun extractDetections(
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
                    val text = block.text.trim()
                    appendIfValid(
                        text = text,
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
                        val text = line.text.trim()
                        appendIfValid(
                            text = text,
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
                            val text = element.text.trim()
                            appendIfValid(
                                text = text,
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

        val luminance = sampleBackgroundLuminance(workBitmap, box)
        val cleanLang = langTag?.takeIf { it.isNotBlank() && it != "und" } ?: analysis.guessedLangCode

        out += DetectedTextBox(
            sourceText = text,
            screenRect = screenRect,
            detectedLanguageTag = cleanLang,
            backgroundLuminance = luminance,
            scriptHint = analysis.dominantScript
        )
    }

    private fun sampleBackgroundLuminance(bitmap: Bitmap, box: Rect): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 2 || h <= 2 || bitmap.isRecycled) return 0.25f

        val pad = 3
        val left = (box.left - pad).coerceIn(0, w - 1)
        val right = (box.right + pad).coerceIn(0, w - 1)
        val top = (box.top - pad).coerceIn(0, h - 1)
        val bottom = (box.bottom + pad).coerceIn(0, h - 1)

        var sumLum = 0f
        var count = 0
        val steps = 4

        for (i in 0..steps) {
            val frac = i.toFloat() / steps
            val x = (left + (right - left) * frac).toInt().coerceIn(0, w - 1)
            val y = (top + (bottom - top) * frac).toInt().coerceIn(0, h - 1)

            sumLum += pixelLuminance(bitmap.getPixel(x, top))
            sumLum += pixelLuminance(bitmap.getPixel(x, bottom))
            sumLum += pixelLuminance(bitmap.getPixel(left, y))
            sumLum += pixelLuminance(bitmap.getPixel(right, y))
            count += 4
        }

        return if (count > 0) (sumLum / count).coerceIn(0f, 1f) else 0.25f
    }

    private fun pixelLuminance(pixel: Int): Float {
        val r = Color.red(pixel) / 255f
        val g = Color.green(pixel) / 255f
        val b = Color.blue(pixel) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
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
                        script = OcrScript.CLOUD_EXTENDED,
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
    }

    companion object {
        private const val TAG = "ScreenOcrEngine"
    }
}
