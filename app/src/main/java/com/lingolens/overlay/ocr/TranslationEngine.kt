package com.lingolens.overlay.ocr

import android.content.Context
import android.util.Log
import android.util.LruCache
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.lingolens.overlay.model.LanguageCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * On-device offline neural translation engine powered by Google ML Kit Translate (59 languages)
 * and bundled ML Kit Language Identification, plus automatic Tesseract 5 OCR model syncing
 * for scripts like Persian (Farsi), Arabic, Urdu, Thai, Cyrillic, Greek, Hebrew, and Indic.
 */
class TranslationEngine(private val context: Context) {

    data class TranslationResult(
        val translatedText: String,
        val resolvedSourceLang: String,
        val fromCache: Boolean
    )

    private val modelManager = RemoteModelManager.getInstance()
    private val tesseractPrefetch = TesseractOcrEngine(context)
    private val languageIdentifier = LanguageIdentification.getClient(
        LanguageIdentificationOptions.Builder()
            .setConfidenceThreshold(0.40f)
            .build()
    )

    private val translators = mutableMapOf<String, Translator>()
    private val translatorMutex = Mutex()
    private val downloadLocks = mutableMapOf<String, Mutex>()

    private val translationCache = LruCache<String, String>(2500)

    private val _downloadedLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadedLanguages: StateFlow<Set<String>> = _downloadedLanguages.asStateFlow()

    private val _downloadingLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadingLanguages: StateFlow<Set<String>> = _downloadingLanguages.asStateFlow()

    @Volatile
    private var modelsInitialized = false

    suspend fun refreshDownloadedModels(): Set<String> = withContext(Dispatchers.IO) {
        val models = runCatching {
            modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
        }.getOrDefault(emptySet())
        val codes = models.map { it.language }.toSet()
        _downloadedLanguages.value = codes
        modelsInitialized = true
        codes
    }

    /**
     * Downloads the ML Kit offline translation model (+ English target if missing) AND
     * ensures the matching Tesseract 5 `.traineddata` OCR model is ready for non-MLKit scripts
     * (e.g., Persian `fas`, Arabic `ara`, Thai `tha`, Russian `rus`, Urdu `urd`, etc.).
     */
    suspend fun downloadLanguageModel(mlKitCode: String, requireWifi: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            val lock = synchronized(downloadLocks) {
                downloadLocks.getOrPut(mlKitCode) { Mutex() }
            }
            lock.withLock {
                if (!modelsInitialized) refreshDownloadedModels()
                val langEntry = LanguageCatalog.findByCode(mlKitCode)
                val tessCode = langEntry?.tesseractCode

                val hasSource = _downloadedLanguages.value.contains(mlKitCode)
                val hasEnglish = _downloadedLanguages.value.contains(TranslateLanguage.ENGLISH)
                val hasTess = tessCode == null || tesseractPrefetch.isModelReady(tessCode)
                if (hasSource && hasEnglish && hasTess) return@withLock true

                _downloadingLanguages.value = _downloadingLanguages.value + mlKitCode
                try {
                    val conditionsBuilder = DownloadConditions.Builder()
                    if (requireWifi) conditionsBuilder.requireWifi()
                    val conditions = conditionsBuilder.build()

                    if (!hasSource) {
                        val model = TranslateRemoteModel.Builder(mlKitCode).build()
                        modelManager.download(model, conditions).await()
                    }
                    if (mlKitCode != TranslateLanguage.ENGLISH && !hasEnglish) {
                        val enModel = TranslateRemoteModel.Builder(TranslateLanguage.ENGLISH).build()
                        modelManager.download(enModel, conditions).await()
                    }
                    if (tessCode != null) {
                        tesseractPrefetch.ensureTrainedData(tessCode)
                    }
                    refreshDownloadedModels()
                    true
                } catch (e: Exception) {
                    Log.w(TAG, "Failed downloading model [$mlKitCode]: ${e.message}")
                    false
                } finally {
                    _downloadingLanguages.value = _downloadingLanguages.value - mlKitCode
                }
            }
        }

    suspend fun deleteLanguageModel(mlKitCode: String) = withContext(Dispatchers.IO) {
        runCatching {
            val model = TranslateRemoteModel.Builder(mlKitCode).build()
            modelManager.deleteDownloadedModel(model).await()
            translatorMutex.withLock {
                translators.remove("$mlKitCode->${TranslateLanguage.ENGLISH}")?.close()
            }
            refreshDownloadedModels()
        }
    }

    suspend fun downloadCoreAsianPack(): Int {
        var successCount = 0
        for (code in LanguageCatalog.CORE_ASIAN_PACK_CODES) {
            if (downloadLanguageModel(code, requireWifi = false)) {
                successCount++
            }
        }
        return successCount
    }

    /**
     * Quick offline self-test verifying BOTH OCR model availability and offline ML Kit
     * neural translation for the user's currently selected language (including Persian/Farsi!).
     */
    suspend fun runSelfTest(configuredSourceCode: String): String = withContext(Dispatchers.Default) {
        if (!modelsInitialized) refreshDownloadedModels()
        val (sampleCode, sampleText) = when (configuredSourceCode) {
            "fa" -> "fa" to "سلام، به دنیای جدید خوش آمدید"
            "ar" -> "ar" to "مرحبا بك في المغامرة الجديدة"
            "ur" -> "ur" to "نیا کھیل شروع کریں"
            "th" -> "th" to "เริ่มการผจญภัยครั้งใหม่"
            "ru" -> "ru" to "Начать новое приключение"
            "uk" -> "uk" to "Почати нову пригоду"
            "el" -> "el" to "Ξεκινήστε μια νέα περιπέτεια"
            "he" -> "he" to "התחל הרפתקה חדשה"
            "bn" -> "bn" to "নতুন খেলা শুরু করুন"
            "ta" -> "ta" to "புதிய விளையாட்டை தொடங்கு"
            "ko" -> "ko" to "새로운 모험을 시작하세요"
            "zh" -> "zh" to "开始新的冒险"
            "hi" -> "hi" to "नया खेल शुरू करें"
            "vi" -> "vi" to "Bắt đầu cuộc phiêu lưu mới"
            "es" -> "es" to "Comenzar nueva aventura"
            "fr" -> "fr" to "Commencer une nouvelle aventure"
            "de" -> "de" to "Neues Abenteuer starten"
            else -> "ja" to "新しい冒険を始める"
        }

        val langMeta = LanguageCatalog.findByCode(sampleCode)
        val ocrStatus = if (langMeta?.tesseractCode != null) {
            val ok = tesseractPrefetch.ensureTrainedData(langMeta.tesseractCode)
            if (ok) "Tesseract 5 OCR (${langMeta.tesseractCode}) OK" else "OCR model downloading…"
        } else {
            "Bundled ML Kit OCR OK"
        }

        val res = translateToEnglish(
            text = sampleText,
            configuredSourceCode = sampleCode,
            ocrLangHint = sampleCode,
            skipEnglish = false
        )
        if (res != null) {
            "$ocrStatus • ${sampleCode.uppercase()}→EN: \"$sampleText\" → \"${res.translatedText}\""
        } else {
            "$ocrStatus • ${sampleCode.uppercase()} translate model not ready — download it in Languages."
        }
    }

    suspend fun translateToEnglish(
        text: String,
        configuredSourceCode: String,
        ocrLangHint: String?,
        skipEnglish: Boolean
    ): TranslationResult? = withContext(Dispatchers.Default) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return@withContext null

        if (!modelsInitialized) {
            refreshDownloadedModels()
        }

        val sourceCode = resolveSourceLanguage(cleaned, configuredSourceCode, ocrLangHint)
            ?: return@withContext null

        if (sourceCode == TranslateLanguage.ENGLISH) {
            return@withContext if (skipEnglish) null else TranslationResult(cleaned, "en", true)
        }

        if (skipEnglish && ScriptClassifier.isLikelyPureEnglish(cleaned) &&
            configuredSourceCode == LanguageCatalog.AUTO_DETECT_CODE
        ) {
            return@withContext null
        }

        val cacheKey = "$sourceCode|$cleaned"
        synchronized(translationCache) {
            translationCache.get(cacheKey)?.let { cached ->
                return@withContext TranslationResult(cached, sourceCode, fromCache = true)
            }
        }

        val mlKitSource = TranslateLanguage.fromLanguageTag(sourceCode) ?: return@withContext null

        // Ensure both source and English models are available
        val ready = _downloadedLanguages.value
        if (!ready.contains(mlKitSource) || !ready.contains(TranslateLanguage.ENGLISH)) {
            val downloaded = downloadLanguageModel(mlKitSource, requireWifi = false)
            if (!downloaded) return@withContext null
        }

        val translator = getOrCreateTranslator(mlKitSource)
        val translated = runCatching {
            translator.translate(cleaned).await().trim()
        }.onFailure { e ->
            Log.w(TAG, "Translate call failed ($mlKitSource->en): ${e.message}")
        }.getOrNull() ?: return@withContext null

        if (translated.isEmpty()) return@withContext null
        if (skipEnglish && translated.equals(cleaned, ignoreCase = true) && !ScriptClassifier.analyze(cleaned).hasNonAsciiLetters) {
            return@withContext null
        }

        synchronized(translationCache) {
            translationCache.put(cacheKey, translated)
        }
        TranslationResult(translated, sourceCode, fromCache = false)
    }

    private suspend fun resolveSourceLanguage(
        text: String,
        configuredSourceCode: String,
        ocrLangHint: String?
    ): String? {
        if (configuredSourceCode != LanguageCatalog.AUTO_DETECT_CODE) {
            return LanguageCatalog.findByCode(configuredSourceCode)?.mlKitTranslateCode
                ?: TranslateLanguage.fromLanguageTag(configuredSourceCode)
        }

        // 1. Fast Unicode script analysis
        val scriptInfo = ScriptClassifier.analyze(text)
        if (scriptInfo.guessedLangCode != null) {
            // Disambiguate shared scripts (Persian/Arabic/Urdu, Russian/Ukrainian/Bulgarian, Hindi/Marathi, Chinese/Japanese)
            if (scriptInfo.needsLanguageDisambiguation) {
                val identified = identifyLanguageSafe(text)
                if (identified != null) {
                    val validMl = TranslateLanguage.fromLanguageTag(identified)
                    if (validMl != null && validMl != TranslateLanguage.ENGLISH) {
                        return validMl
                    }
                }
                if (!ocrLangHint.isNullOrBlank() && ocrLangHint != "und" && ocrLangHint != "en") {
                    val hintValid = TranslateLanguage.fromLanguageTag(ocrLangHint)
                    if (hintValid != null) return hintValid
                }
            }
            return scriptInfo.guessedLangCode
        }

        // 2. Bundled ML Kit Language ID for Latin-script languages
        val identified = identifyLanguageSafe(text)
        if (identified != null && identified != "und") {
            return TranslateLanguage.fromLanguageTag(identified)
        }

        // 3. OCR hint fallback
        if (!ocrLangHint.isNullOrBlank() && ocrLangHint != "und") {
            return TranslateLanguage.fromLanguageTag(ocrLangHint)
        }

        return null
    }

    private suspend fun identifyLanguageSafe(text: String): String? {
        return runCatching {
            val tag = languageIdentifier.identifyLanguage(text).await()
            tag.takeIf { it != "und" && it.isNotBlank() }
        }.getOrNull()
    }

    private suspend fun getOrCreateTranslator(mlKitSource: String): Translator {
        val key = "$mlKitSource->${TranslateLanguage.ENGLISH}"
        return translatorMutex.withLock {
            translators.getOrPut(key) {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(mlKitSource)
                    .setTargetLanguage(TranslateLanguage.ENGLISH)
                    .build()
                Translation.getClient(options)
            }
        }
    }

    fun clearCache() {
        synchronized(translationCache) {
            translationCache.evictAll()
        }
    }

    fun close() {
        runCatching { languageIdentifier.close() }
        tesseractPrefetch.close()
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
    }

    companion object {
        private const val TAG = "TranslationEngine"
    }
}
