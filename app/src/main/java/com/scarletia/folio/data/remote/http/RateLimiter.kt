package com.scarletia.folio.data.remote.http

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RateLimiter(
    private val permitsPerSecond: Double,
    private val minIntervalMs: Long = 0,
) {
    private val mutex = Mutex()
    private var tokens = permitsPerSecond
    private var last = System.currentTimeMillis()

    suspend fun acquire() {
        mutex.withLock {
            while (true) {
                val now = System.currentTimeMillis()
                val elapsed = (now - last).coerceAtLeast(0)
                tokens = (tokens + elapsed / 1000.0 * permitsPerSecond).coerceAtMost(permitsPerSecond)
                last = now
                val waitInterval = minIntervalMs - elapsed
                if (tokens >= 1.0 && waitInterval <= 0) {
                    tokens -= 1.0
                    return
                }
                val waitTokens = if (tokens < 1.0) ((1.0 - tokens) / permitsPerSecond * 1000).toLong() else 0
                delay(maxOf(20L, waitTokens, waitInterval.coerceAtLeast(0)))
            }
        }
    }
}
