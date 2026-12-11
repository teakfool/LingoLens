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
 * On-device offline neural translation engine powered by Google ML Kit Translate
 * and Play Services Language Identification, with an in-memory LRU cache so recurring
 * game UI words and scrolled web text resolve in sub-millisecond time.
 */
class TranslationEngine(private val context: Context) {

    data class TranslationResult(
        val translatedText: String,
        val resolvedSourceLang: String,
        val fromCache: Boolean
    )

    private val modelManager = RemoteModelManager.getInstance()
    private val languageIdentifier = LanguageIdentification.getClient(
        LanguageIdentificationOptions.Builder()
            .setConfidenceThreshold(0.45f)
            .build()
    )

    private val translators = mutableMapOf<String, Translator>()
    private val translatorMutex = Mutex()
    private val downloadLocks = mutableMapOf<String, Mutex>()

    // Key: "$sourceLang|$normalizedSourceText" -> translated English text
    private val translationCache = LruCache<String, String>(2500)

    private val _downloadedLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadedLanguages: StateFlow<Set<String>> = _downloadedLanguages.asStateFlow()

    private val _downloadingLanguages = MutableStateFlow<Set<String>>(emptySet())
    val downloadingLanguages: StateFlow<Set<String>> = _downloadingLanguages.asStateFlow()

    suspend fun refreshDownloadedModels(): Set<String> = withContext(Dispatchers.IO) {
        val models = runCatching {
            modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
        }.getOrDefault(emptySet())
        val codes = models.map { it.language }.toSet()
        _downloadedLanguages.value = codes
        codes
    }

    suspend fun downloadLanguageModel(mlKitCode: String, requireWifi: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            val lock = synchronized(downloadLocks) {
                downloadLocks.getOrPut(mlKitCode) { Mutex() }
            }
            lock.withLock {
                if (_downloadedLanguages.value.contains(mlKitCode)) return@withLock true
                _downloadingLanguages.value = _downloadingLanguages.value + mlKitCode
                try {
                    val model = TranslateRemoteModel.Builder(mlKitCode).build()
                    val conditionsBuilder = DownloadConditions.Builder()
                    if (requireWifi) conditionsBuilder.requireWifi()
                    modelManager.download(model, conditionsBuilder.build()).await()
                    // Also make sure English target model is downloaded
                    if (mlKitCode != TranslateLanguage.ENGLISH &&
                        !_downloadedLanguages.value.contains(TranslateLanguage.ENGLISH)
                    ) {
                        val enModel = TranslateRemoteModel.Builder(TranslateLanguage.ENGLISH).build()
                        modelManager.download(enModel, conditionsBuilder.build()).await()
                    }
                    refreshDownloadedModels()
                    true
                } catch (e: Exception) {
                    Log.w(TAG, "Failed downloading ML Kit model [$mlKitCode]: ${e.message}")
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
     * Resolves source language (explicit or auto-detected via script + ML Kit Language ID)
     * and translates [text] into English using on-device neural translation.
     */
    suspend fun translateToEnglish(
        text: String,
        configuredSourceCode: String,
        ocrLangHint: String?,
        skipEnglish: Boolean
    ): TranslationResult? = withContext(Dispatchers.Default) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return@withContext null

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

        // Ensure model is available (auto-downloads seamlessly on first encounter)
        if (!_downloadedLanguages.value.contains(mlKitSource)) {
            val downloaded = downloadLanguageModel(mlKitSource, requireWifi = false)
            if (!downloaded) return@withContext null
        }

        val translator = getOrCreateTranslator(mlKitSource)
        val translated = runCatching {
            translator.translate(cleaned).await().trim()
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

        // 1. Fast Unicode script analysis (instant for Japanese Kana, Hangul, Devanagari, Vietnamese, etc.)
        val scriptInfo = ScriptClassifier.analyze(text)
        if (scriptInfo.guessedLangCode != null) {
            // Disambiguate pure Kanji (no Kana) between Chinese & Japanese using ML Kit Language ID
            if (scriptInfo.guessedLangCode == "zh") {
                val identified = identifyLanguageSafe(text)
                if (identified == "ja" || identified == "zh") return identified
                if (ocrLangHint?.startsWith("ja", ignoreCase = true) == true) return "ja"
                return "zh"
            }
            return scriptInfo.guessedLangCode
        }

        // 2. ML Kit Language ID for Latin-script languages (Indonesian, Malay, Spanish, French, German, etc.)
        val identified = identifyLanguageSafe(text)
        if (identified != null && identified != "und") {
            return TranslateLanguage.fromLanguageTag(identified)
        }

        // 3. OCR line hint fallback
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
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
    }

    companion object {
        private const val TAG = "TranslationEngine"
    }
}
