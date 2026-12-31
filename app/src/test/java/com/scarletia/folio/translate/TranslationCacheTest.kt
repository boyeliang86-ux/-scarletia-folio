package com.scarletia.folio.translate

import com.scarletia.folio.data.translate.MemoryTranslationCache
import com.scarletia.folio.data.translate.TranslationCacheKey
import com.scarletia.folio.data.translate.TranslationService
import com.scarletia.folio.domain.model.TranslationEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TranslationCacheTest {
    @Test
    fun cacheKeyIncludesHashLangAndEngine() {
        val a = TranslationCacheKey.of("こんにちは", "zh", TranslationEngine.MLKIT)
        val b = TranslationCacheKey.of("こんにちは", "zh", TranslationEngine.LLM)
        val c = TranslationCacheKey.of("こんにちは", "en", TranslationEngine.MLKIT)
        assertNotEquals(a, b)
        assertNotEquals(a, c)
        assertEquals(a, TranslationCacheKey.of("こんにちは", "zh", TranslationEngine.MLKIT))
    }

    @Test
    fun secondCallHitsCacheWithoutInvokingEngine() = runBlocking {
        val calls = AtomicInteger()
        val service = TranslationService(
            cache = MemoryTranslationCache(),
            mlkit = { text, _, _ -> calls.incrementAndGet(); "译:$text" },
            publicApi = { _, _, _ -> error("no") },
            llm = { _, _, _ -> error("no") },
            engine = { TranslationEngine.MLKIT },
        )
        val first = service.translate("hello", "en")
        val second = service.translate("hello", "en")
        assertEquals("译:hello", first)
        assertEquals(first, second)
        assertEquals(1, calls.get())
    }
}
