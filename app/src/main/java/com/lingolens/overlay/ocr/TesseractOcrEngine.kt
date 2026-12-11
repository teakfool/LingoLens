package com.lingolens.overlay.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.TextGranularity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min

/**
 * 16 KB-aligned on-device Tesseract 5.5.1 LSTM OCR engine for all scripts beyond ML Kit's 5:
 * Persian (Farsi), Arabic, Urdu, Thai, Russian, Ukrainian, Bulgarian, Greek, Hebrew,
 * Bengali, Tamil, Telugu, Kannada, Gujarati, and Georgian.
 *
 * Features:
 * - Instant zero-download offline OCR for bundled `fas` (Persian), `ara` (Arabic),
 *   `tha` (Thai), and `rus` (Russian) models stored in `assets/tessdata/`.
 * - Automatic on-demand download of any other `tessdata_fast` language file into app storage.
 * - Smart Dark-Mode Auto-Inversion + contrast stretch so white text on dark websites & games
 *   is converted to crisp dark-on-light grayscale before LSTM recognition.
 */
class TesseractOcrEngine(private val context: Context) {

    data class RawTesseractBox(
        val text: String,
        val rect: Rect,
        val confidence: Float
    )

    private val tessRootDir = File(context.filesDir, "tesseract")
    private val tessDataDir = File(tessRootDir, "tessdata")
    private val engineMutex = Mutex()
    private val downloadLocks = mutableMapOf<String, Mutex>()

    private var tessApi: TessBaseAPI? = null
    private var loadedTessCode: String? = null

    fun isModelReady(tessCode: String): Boolean {
        val local = File(tessDataDir, "$tessCode.traineddata")
        if (local.exists() && local.length() > 50_000L) return true
        return tessCode in LanguageCatalog.BUNDLED_TESSDATA_CODES
    }

    /**
     * Ensures `<tessCode>.traineddata` exists in [tessDataDir] — extracting from APK assets
     * if bundled (`fas`, `ara`, `tha`, `rus`) or downloading from official `tessdata_fast`
     * over HTTPS otherwise.
     */
    suspend fun ensureTrainedData(tessCode: String): Boolean = withContext(Dispatchers.IO) {
        val lock = synchronized(downloadLocks) {
            downloadLocks.getOrPut(tessCode) { Mutex() }
        }
        lock.withLock {
            if (!tessDataDir.exists()) tessDataDir.mkdirs()
            val targetFile = File(tessDataDir, "$tessCode.traineddata")
            if (targetFile.exists() && targetFile.length() > 50_000L) return@withLock true

            // 1. Try copying from bundled APK assets first (instant, works offline!)
            if (tessCode in LanguageCatalog.BUNDLED_TESSDATA_CODES) {
                val extracted = runCatching {
                    val tmp = File(tessDataDir, "$tessCode.traineddata.tmp")
                    context.assets.open("tessdata/$tessCode.traineddata").use { input ->
                        FileOutputStream(tmp).use { output -> input.copyTo(output) }
                    }
                    tmp.renameTo(targetFile)
                }.getOrDefault(false)
                if (extracted && targetFile.exists() && targetFile.length() > 50_000L) {
                    return@withLock true
                }
            }

            // 2. Download fast LSTM model on demand from official tesseract-ocr/tessdata_fast
            val urlStr = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/$tessCode.traineddata"
            runCatching {
                val tmp = File(tessDataDir, "$tessCode.traineddata.tmp")
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 20000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    return@runCatching false
                }
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                }
                conn.disconnect()
                if (tmp.length() > 50_000L) {
                    if (targetFile.exists()) targetFile.delete()
                    tmp.renameTo(targetFile)
                } else {
                    tmp.delete()
                    false
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed downloading tessdata [$tessCode]: ${e.message}")
            }.getOrDefault(false)
        }
    }

    /**
     * Runs Tesseract 5.5.1 LSTM OCR on [bitmap] using [tessCode] (e.g. `"fas"` for Persian).
     */
    suspend fun recognize(
        bitmap: Bitmap,
        tessCode: String,
        granularity: TextGranularity
    ): Result<List<RawTesseractBox>> = withContext(Dispatchers.Default) {
        if (bitmap.isRecycled || bitmap.width < 8 || bitmap.height < 8) {
            return@withContext Result.success(emptyList())
        }

        val ready = ensureTrainedData(tessCode)
        if (!ready) {
            return@withContext Result.failure(
                IllegalStateException("Could not load offline OCR model ($tessCode) — check internet once to download")
            )
        }

        engineMutex.withLock {
            try {
                val api = getOrInitApi(tessCode)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Tesseract init failed for $tessCode")
                    )

                // Convert to contrast-enhanced 1-byte grayscale; auto-invert dark-mode screens so
                // white Persian/Arabic/Thai/Russian text on dark backgrounds reads cleanly!
                val w = bitmap.width
                val h = bitmap.height
                val gray = preprocessToLightBackgroundGrayscale(bitmap)

                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                api.setImage(gray, w, h, 1, w)
                var boxes = extractBoxesFromCurrentImage(api, w, h, granularity)

                // Fallback to PSM_SPARSE_TEXT for game UI / scattered labels if PSM_AUTO found nothing
                if (boxes.isEmpty()) {
                    api.clear()
                    api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                    api.setImage(gray, w, h, 1, w)
                    boxes = extractBoxesFromCurrentImage(api, w, h, granularity)
                }

                api.clear()
                Result.success(boxes)
            } catch (t: Throwable) {
                Log.e(TAG, "Tesseract recognition failed for $tessCode", t)
                Result.failure(t)
            }
        }
    }

    private fun getOrInitApi(tessCode: String): TessBaseAPI? {
        if (tessApi != null && loadedTessCode == tessCode) {
            return tessApi
        }
        runCatching { tessApi?.recycle() }
        tessApi = null
        loadedTessCode = null

        val api = TessBaseAPI()
        val ok = api.init(tessRootDir.absolutePath, tessCode, TessBaseAPI.OEM_LSTM_ONLY)
        if (!ok) {
            runCatching { api.recycle() }
            return null
        }
        // Keep Tesseract responsive on mobile screens
        api.setVariable("debug_file", "/dev/null")
        api.setVariable("preserve_interword_spaces", "1")
        tessApi = api
        loadedTessCode = tessCode
        return api
    }

    private fun extractBoxesFromCurrentImage(
        api: TessBaseAPI,
        imgW: Int,
        imgH: Int,
        granularity: TextGranularity
    ): List<RawTesseractBox> {
        // Trigger native LSTM recognition before iterating layout results
        val fullText = api.utF8Text
        if (fullText.isNullOrBlank()) return emptyList()

        val level = when (granularity) {
            TextGranularity.BLOCK -> TessBaseAPI.PageIteratorLevel.RIL_BLOCK
            TextGranularity.LINE -> TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
            TextGranularity.WORD -> TessBaseAPI.PageIteratorLevel.RIL_WORD
        }

        val results = mutableListOf<RawTesseractBox>()
        val iter = api.resultIterator ?: return results
        try {
            iter.begin()
            do {
                val rawText = iter.getUTF8Text(level)?.trim().orEmpty()
                if (rawText.isEmpty()) continue
                val conf = iter.confidence(level)
                if (conf < MIN_CONFIDENCE) continue

                val rect = iter.getBoundingRect(level) ?: continue
                val bw = rect.width()
                val bh = rect.height()
                if (bw < 6 || bh < 6) continue
                // Skip bogus full-screen framing boxes sometimes emitted by layout analysis
                if (bw > imgW * 0.96f && bh > imgH * 0.70f) continue

                results += RawTesseractBox(
                    text = rawText.replace(Regex("\\s+"), " "),
                    rect = rect,
                    confidence = conf
                )
            } while (iter.next(level))
        } finally {
            runCatching { iter.delete() }
        }
        return results
    }

    /**
     * Converts [bitmap] to a 1-bpp grayscale byte array optimized for Tesseract 5 LSTM:
     * detects dark-mode backgrounds (`meanLuma < 122`) and auto-inverts to black-on-white
     * with mild contrast stretching so dark websites and games recognize accurately.
     */
    private fun preprocessToLightBackgroundGrayscale(bitmap: Bitmap): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = ByteArray(w * h)
        var sum = 0L
        var minL = 255
        var maxL = 0

        for (i in pixels.indices) {
            val px = pixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val y = (77 * r + 150 * g + 29 * b) ushr 8
            luma[i] = y.toByte()
            sum += y
            if (y < minL) minL = y
            if (y > maxL) maxL = y
        }

        val mean = (sum / max(1, pixels.size)).toInt()
        val invertForDarkMode = mean < 122
        val span = max(1, maxL - minL)
        val shouldStretch = span in 35..215

        if (!invertForDarkMode && !shouldStretch) {
            return luma
        }

        for (i in luma.indices) {
            var v = luma[i].toInt() and 0xFF
            if (shouldStretch) {
                v = ((v - minL) * 255 / span).coerceIn(0, 255)
            }
            if (invertForDarkMode) {
                v = 255 - v
            }
            luma[i] = v.toByte()
        }
        return luma
    }

    fun close() {
        runCatching { tessApi?.recycle() }
        tessApi = null
        loadedTessCode = null
    }

    companion object {
        private const val TAG = "TesseractOcrEngine"
        private const val MIN_CONFIDENCE = 38f
    }
}
