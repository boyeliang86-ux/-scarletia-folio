package com.scarletia.folio.data.translate

import com.scarletia.folio.data.download.DownloadEngine
import com.scarletia.folio.domain.model.TranslationEngine
import java.util.concurrent.ConcurrentHashMap

data class CachedTranslation(
    val key: String,
    val sourceText: String,
    val translatedText: String,
    val targetLang: String,
    val engine: TranslationEngine,
    val createdAt: Long,
)

interface TranslationCacheStore {
    fun get(key: String): CachedTranslation?
    fun put(entry: CachedTranslation)
}

class MemoryTranslationCache : TranslationCacheStore {
    private val map = ConcurrentHashMap<String, CachedTranslation>()
    override fun get(key: String) = map[key]
    override fun put(entry: CachedTranslation) { map[entry.key] = entry }
}

object TranslationCacheKey {
    fun of(sourceText: String, targetLang: String, engine: TranslationEngine): String {
        val hash = DownloadEngine.sha256(sourceText)
        return "$hash|$targetLang|${engine.name}"
    }
}

class TranslationService(
    private val cache: TranslationCacheStore,
    private val mlkit: suspend (String, String, String) -> String,
    private val publicApi: suspend (String, String, String) -> String,
    private val llm: suspend (String, String, String) -> String,
    private val engine: () -> TranslationEngine,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun translate(text: String, sourceLang: String, targetLang: String = "zh"): String {
        if (text.isBlank()) return text
        val eng = engine()
        val key = TranslationCacheKey.of(text, targetLang, eng)
        cache.get(key)?.let { return it.translatedText }
        val translated = try {
            when (eng) {
                TranslationEngine.MLKIT -> mlkit(text, sourceLang, targetLang)
                TranslationEngine.PUBLIC -> publicApi(text, sourceLang, targetLang)
                TranslationEngine.LLM -> llm(text, sourceLang, targetLang)
            }
        } catch (_: Exception) {
            try {
                publicApi(text, sourceLang, targetLang)
            } catch (_: Exception) {
                mlkit(text, sourceLang, targetLang)
            }
        }
        cache.put(CachedTranslation(key, text, translated, targetLang, eng, clock()))
        return translated
    }

    suspend fun translateBatch(texts: List<String>, sourceLang: String, targetLang: String = "zh"): List<String> {
        return texts.map { translate(it, sourceLang, targetLang) }
    }
}
