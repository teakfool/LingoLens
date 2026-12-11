package com.lingolens.overlay.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.util.Base64
import android.util.Log
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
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
 * Multi-script screen OCR engine backed by Play Services ML Kit Text Recognition v2
 * (16 KB page-size compliant, dynamic thin modules for Japanese, Chinese, Korean,
 * Devanagari, and Latin), plus optional Cloud Vision OCR fallback for extended scripts
 * (Thai, Arabic, Cyrillic, Bengali, Tamil, Greek, Hebrew).
 */
class ScreenOcrEngine(private val context: Context) {

    private val recognizers = mutableMapOf<OcrScript, TextRecognizer>()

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
     * Proactively triggers Google Play Services to fetch the 5 ML Kit OCR modules
     * (Latin, Japanese, Chinese, Korean, Devanagari) so offline OCR works immediately.
     */
    fun prefetchOcrModules() {
        runCatching {
            val client = ModuleInstall.getClient(context)
            val request = ModuleInstallRequest.newBuilder()
                .addApi(getRecognizer(OcrScript.LATIN))
                .addApi(getRecognizer(OcrScript.JAPANESE))
                .addApi(getRecognizer(OcrScript.CHINESE))
                .addApi(getRecognizer(OcrScript.KOREAN))
                .addApi(getRecognizer(OcrScript.DEVANAGARI))
                .build()
            client.installModules(request)
                .addOnFailureListener { e ->
                    Log.w(TAG, "Optional ML Kit module prefetch notice: ${e.message}")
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
        excludedRects: List<RectF> = emptyList()
    ): List<DetectedTextBox> = withContext(Dispatchers.Default) {
        val frameWidth = frame.width
        val frameHeight = frame.height
        if (frameWidth <= 0 || frameHeight <= 0) return@withContext emptyList()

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
            // If user picked an extended script (Thai/Arabic/Russian/Bengali/etc.) AND provided a Cloud Vision key, use it
            if (selectedLang != null && !selectedLang.supportsOfflineOcr && config.cloudVisionApiKey.isNotBlank()) {
                return@withContext recognizeWithCloudVision(
                    bitmap = workBitmap,
                    apiKey = config.cloudVisionApiKey,
                    cropLeft = cropLeft,
                    cropTop = cropTop,
                    scaleX = scaleX,
                    scaleY = scaleY,
                    langHint = selectedLang.code,
                    excludedRects = excludedRects
                )
            }

            val scriptsToRun = resolveScriptsForConfig(config)
            val inputImage = InputImage.fromBitmap(workBitmap, 0)
            val rawBoxes = mutableListOf<DetectedTextBox>()

            for (script in scriptsToRun) {
                val result = runCatching {
                    getRecognizer(script).process(inputImage).await()
                }.getOrNull() ?: continue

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
                    out = rawBoxes
                )
            }

            deduplicateOverlappingDetections(rawBoxes)
        } finally {
            if (ownsWorkBitmap && !workBitmap.isRecycled) {
                workBitmap.recycle()
            }
        }
    }

    private fun resolveScriptsForConfig(config: OverlayConfig): List<OcrScript> {
        if (config.sourceLanguageCode == LanguageCatalog.AUTO_DETECT_CODE) {
            // Prioritized primary Asian script recognizer (which also recognizes embedded Latin!)
            // plus secondary CJK/Korean/Devanagari fallback only if needed.
            val primary = config.autoDetectPrimaryAsiaScript
            return when (primary) {
                OcrScript.LATIN -> listOf(OcrScript.LATIN)
                OcrScript.CLOUD_EXTENDED -> listOf(OcrScript.JAPANESE)
                // Note: ML Kit Japanese, Chinese, Korean, and Devanagari recognizers ALSO recognize Latin text!
                else -> listOf(primary)
            }
        }
        val lang = LanguageCatalog.findByCode(config.sourceLanguageCode)
        val script = lang?.ocrScript ?: OcrScript.LATIN
        return listOf(if (script == OcrScript.CLOUD_EXTENDED) OcrScript.LATIN else script)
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
        if (text.isEmpty() || box.width() < 6 || box.height() < 6) return
        val analysis = ScriptClassifier.analyze(text)
        if (!analysis.isLikelyTranslatable) return

        val screenRect = RectF(
            (box.left + cropLeft) * scaleX,
            (box.top + cropTop) * scaleY,
            (box.right + cropLeft) * scaleX,
            (box.bottom + cropTop) * scaleY
        )

        // Exclude floating widget bubble / control panel area so we never OCR our own UI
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

    /**
     * Samples the border perimeter pixels around a detected text box to estimate the true
     * underlying screen background luminance [0f = dark .. 1f = bright] without being biased
     * by the text glyph strokes themselves.
     */
    private fun sampleBackgroundLuminance(bitmap: Bitmap, box: Rect): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 2 || h <= 2) return 0.25f

        val pad = 3
        val left = (box.left - pad).coerceIn(0, w - 1)
        val right = (box.right + pad).coerceIn(0, w - 1)
        val top = (box.top - pad).coerceIn(0, h - 1)
        val bottom = (box.bottom + pad).coerceIn(0, h - 1)

        var sumLum = 0f
        var count = 0
        val steps = 6

        for (i in 0..steps) {
            val frac = i.toFloat() / steps
            val x = (left + (right - left) * frac).toInt().coerceIn(0, w - 1)
            val y = (top + (bottom - top) * frac).toInt().coerceIn(0, h - 1)

            // Top edge, bottom edge, left edge, right edge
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
            val duplicate = kept.any { existing ->
                val iou = computeIoU(existing.screenRect, candidate.screenRect)
                iou > 0.55f
            }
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

    /**
     * Optional Cloud Vision OCR fallback for scripts outside ML Kit's 5 offline scripts
     * (e.g., Thai, Arabic, Russian/Cyrillic, Bengali, Tamil, Greek, Hebrew).
     * Only invoked if the user explicitly configures their own Google Cloud Vision API key.
     */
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
                        .put(
                            "features",
                            JSONArray().put(JSONObject().put("type", "TEXT_DETECTION"))
                        )
                        .put(
                            "imageContext",
                            JSONObject().put("languageHints", JSONArray().put(langHint))
                        )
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

            // Index 0 is the full-page summary; index 1..N are individual word/segment boxes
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
