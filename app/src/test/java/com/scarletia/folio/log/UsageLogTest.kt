package com.scarletia.folio.log

import com.scarletia.folio.data.log.UsageLogFormat
import com.scarletia.folio.data.log.UsageLogStore
import com.scarletia.folio.data.log.UsageLogger
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class UsageLogTest {
    @Test
    fun redactsTokensAndAuth() {
        val line = UsageLogFormat.line("t", "CATALOG", mapOf("url" to "https://x.test/a?token=secret123", "h" to "Authorization=Bearer abc.def"))
        assertFalse(line.contains("secret123"))
        assertTrue(line.contains("***"))
    }

    @Test
    fun concurrentWritesDoNotDropLines() {
        val dir = createTempDir(prefix = "folio-log")
        val store = UsageLogStore(dir, maxFileBytes = 64 * 1024, maxTotalBytes = 5 * 1024 * 1024)
        val logger = UsageLogger(store, "header")
        val pool = Executors.newFixedThreadPool(8)
        repeat(200) { i ->
            pool.execute { logger.logCatalogRequest("bangumi", "api.bgm.tv", "/v0", 200, 10, i, null) }
        }
        pool.shutdown()
        pool.awaitTermination(5, TimeUnit.SECONDS)
        Thread.sleep(300)
        val text = logger.exportText()
        assertTrue(text.contains("header") || text.contains("CATALOG"))
        assertTrue(logger.summary().first >= 200)
        dir.deleteRecursively()
    }

    @Test
    fun rotationKeepsTotalUnderCap() {
        val dir = createTempDir(prefix = "folio-rot")
        val store = UsageLogStore(dir, maxFileBytes = 1024, maxTotalBytes = 8 * 1024, keepDays = 7)
        repeat(400) { store.append("line-$it-" + "x".repeat(40)) }
        assertTrue(store.totalBytes() <= 8 * 1024 + 2048)
        dir.deleteRecursively()
    }
}
