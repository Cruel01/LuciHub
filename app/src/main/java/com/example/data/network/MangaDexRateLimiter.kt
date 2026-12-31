package com.example.data.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-wide MangaDex API rate limiter shared across ALL MangaDex requests
 * (batch catalog fetch, Smart Search, URL import, chapter & page lookups).
 * Respects MangaDex's documented ~5 requests/second per IP limit using >= 210ms spacing.
 */
object MangaDexRateLimiter {
    const val MIN_INTERVAL_MS = 210L
    const val OFFICIAL_MAX_LISTING_OFFSET = 10_000

    private val mutex = Mutex()
    private var lastRequestAtMs = 0L

    @Volatile
    var clockProvider: () -> Long = { System.currentTimeMillis() }

    @Volatile
    var delayProvider: suspend (Long) -> Unit = { ms -> delay(ms) }

    suspend fun awaitPermit() {
        mutex.withLock {
            val now = clockProvider()
            val elapsed = now - lastRequestAtMs
            if (lastRequestAtMs > 0L && elapsed < MIN_INTERVAL_MS) {
                delayProvider(MIN_INTERVAL_MS - elapsed)
            }
            lastRequestAtMs = clockProvider()
        }
    }

    fun resetForTest() {
        lastRequestAtMs = 0L
        clockProvider = { System.currentTimeMillis() }
        delayProvider = { ms -> delay(ms) }
    }
}
