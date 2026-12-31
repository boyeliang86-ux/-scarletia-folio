package com.scarletia.folio.data.translate

import com.scarletia.folio.data.local.dao.TranslationCacheDao
import com.scarletia.folio.data.local.entity.TranslationCacheEntity
import com.scarletia.folio.domain.model.TranslationEngine
import kotlinx.coroutines.runBlocking

class RoomTranslationCache(private val dao: TranslationCacheDao) : TranslationCacheStore {
    override fun get(key: String): CachedTranslation? = runBlocking {
        dao.get(key)?.let {
            CachedTranslation(
                key = it.key,
                sourceText = it.sourceText,
                translatedText = it.translatedText,
                targetLang = it.targetLang,
                engine = runCatching { TranslationEngine.valueOf(it.engine) }.getOrDefault(TranslationEngine.MLKIT),
                createdAt = it.createdAt,
            )
        }
    }

    override fun put(entry: CachedTranslation) {
        runBlocking {
            dao.upsert(
                TranslationCacheEntity(
                    key = entry.key,
                    sourceText = entry.sourceText,
                    translatedText = entry.translatedText,
                    targetLang = entry.targetLang,
                    engine = entry.engine.name,
                    createdAt = entry.createdAt,
                ),
            )
        }
    }
}
