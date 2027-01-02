package com.example.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class MangaDexEndpoint {
    GLOBAL_API,
    AT_HOME
}

enum class MangaDexRateLimitScope {
    GLOBAL_API,
    AT_HOME,
    CDN_HOST,
    UNKNOWN
}

/**
 * Process-wide MangaDex API rate limiter and scoped HTTP 429 cooldown coordinator.
 *
 * Guarantees:
 * - Global API bucket: <= 4 req/s (250 ms minimum spacing), burst capacity = 1 token.
 * - AtHome bucket (`/at-home/server/{id}`): <= 40 req/min (1500 ms minimum spacing), burst capacity = 1 token.
 * - Scoped HTTP 429 cooldowns:
 *   - `AT_HOME` 429 stalls only `AT_HOME` calls.
 *   - `GLOBAL_API` / `UNKNOWN` 429 stalls both `GLOBAL_API` and `AT_HOME` calls conservatively.
 *   - `CDN_HOST` 429 is tracked per image host and NEVER touches API token buckets.
 * - Parses `X-RateLimit-Retry-After` (Unix epoch seconds/ms) and RFC `Retry-After` (delay-seconds or HTTP-date).
 * - Provides query/fragment-free diagnostic URL sanitization without leaking credentials.
 */
object MangaDexRateLimiter {
    const val MIN_INTERVAL_MS = 250L
    const val AT_HOME_MIN_INTERVAL_MS = 1_500L
    const val OFFICIAL_MAX_LISTING_OFFSET = 10_000
    const val DEFAULT_COOLDOWN_MS = 5_000L
    const val MIN_COOLDOWN_MS = 1_000L
    const val MAX_COOLDOWN_MS = 120_000L

    private val globalMutex = Mutex()
    private val atHomeMutex = Mutex()

    @Volatile
    private var lastGlobalRequestAtMs = 0L

    @Volatile
    private var lastAtHomeRequestAtMs = 0L

    @Volatile
    private var globalCooldownUntilMs = 0L

    @Volatile
    private var atHomeCooldownUntilMs = 0L

    private val cdnCooldownUntilByHost = ConcurrentHashMap<String, Long>()

    @Volatile
    var clockProvider: () -> Long = { System.currentTimeMillis() }

    @Volatile
    var delayProvider: suspend (Long) -> Unit = { ms -> delay(ms) }

    suspend fun awaitPermit(endpoint: MangaDexEndpoint = MangaDexEndpoint.GLOBAL_API) {
        when (endpoint) {
            MangaDexEndpoint.GLOBAL_API -> acquireGlobalPermit()
            MangaDexEndpoint.AT_HOME -> acquireAtHomePermit()
        }
    }

    private suspend fun acquireGlobalPermit() {
        globalMutex.withLock {
            var now = clockProvider()
            val cooldownRemaining = (globalCooldownUntilMs - now).coerceAtLeast(0L)
            if (cooldownRemaining > 0L) {
                delayProvider(cooldownRemaining)
                now = clockProvider()
            }
            val elapsed = now - lastGlobalRequestAtMs
            if (lastGlobalRequestAtMs > 0L && elapsed < MIN_INTERVAL_MS) {
                delayProvider(MIN_INTERVAL_MS - elapsed)
            }
            lastGlobalRequestAtMs = clockProvider()
        }
    }

    private suspend fun acquireAtHomePermit() {
        atHomeMutex.withLock {
            var now = clockProvider()
            val effectiveCooldownUntil = maxOf(globalCooldownUntilMs, atHomeCooldownUntilMs)
            val cooldownRemaining = (effectiveCooldownUntil - now).coerceAtLeast(0L)
            if (cooldownRemaining > 0L) {
                delayProvider(cooldownRemaining)
                now = clockProvider()
            }
            val elapsed = now - lastAtHomeRequestAtMs
            if (lastAtHomeRequestAtMs > 0L && elapsed < AT_HOME_MIN_INTERVAL_MS) {
                delayProvider(AT_HOME_MIN_INTERVAL_MS - elapsed)
            }
            lastAtHomeRequestAtMs = clockProvider()
        }
    }

    fun remainingCooldownMs(endpoint: MangaDexEndpoint = MangaDexEndpoint.GLOBAL_API): Long {
        val now = clockProvider()
        val until = when (endpoint) {
            MangaDexEndpoint.GLOBAL_API -> globalCooldownUntilMs
            MangaDexEndpoint.AT_HOME -> maxOf(globalCooldownUntilMs, atHomeCooldownUntilMs)
        }
        return (until - now).coerceAtLeast(0L)
    }

    fun remainingCdnCooldownMs(host: String): Long {
        val key = normalizeHost(host)
        if (key.isBlank()) return 0L
        val until = cdnCooldownUntilByHost[key] ?: return 0L
        val remaining = (until - clockProvider()).coerceAtLeast(0L)
        if (remaining == 0L) {
            cdnCooldownUntilByHost.remove(key, until)
        }
        return remaining
    }

    /**
     * Adds random jitter strictly AFTER the server-requested minimum wait duration,
     * guaranteeing retries never fire earlier than `Retry-After`.
     */
    fun nextRetryDelayWithPostMinJitter(
        minWaitMs: Long,
        maxJitterMs: Long = 800L,
        jitterRoll: (Long) -> Long = { bound ->
            if (bound <= 0L) 0L else kotlin.random.Random.nextLong(0L, bound + 1L)
        }
    ): Long {
        val base = minWaitMs.coerceIn(0L, MAX_COOLDOWN_MS)
        val extra = if (maxJitterMs > 0L) jitterRoll(maxJitterMs).coerceIn(0L, maxJitterMs) else 0L
        return (base + extra).coerceAtMost(MAX_COOLDOWN_MS + maxJitterMs.coerceAtLeast(0L))
    }

    fun recordRateLimit429(
        scope: MangaDexRateLimitScope,
        retryAfterHeader: String? = null,
        xRateLimitRetryAfter: String? = null,
        cdnHost: String? = null
    ): Long {
        val now = clockProvider()
        val waitMs = parseRetryAfterMs(
            retryAfterHeader = retryAfterHeader,
            xRateLimitRetryAfter = xRateLimitRetryAfter,
            nowMs = now
        )
        val until = now + waitMs
        when (scope) {
            MangaDexRateLimitScope.GLOBAL_API,
            MangaDexRateLimitScope.UNKNOWN -> {
                if (until > globalCooldownUntilMs) {
                    globalCooldownUntilMs = until
                }
            }
            MangaDexRateLimitScope.AT_HOME -> {
                if (until > atHomeCooldownUntilMs) {
                    atHomeCooldownUntilMs = until
                }
            }
            MangaDexRateLimitScope.CDN_HOST -> {
                val key = normalizeHost(cdnHost.orEmpty())
                if (key.isNotBlank()) {
                    cdnCooldownUntilByHost.merge(key, until) { old, new -> maxOf(old, new) }
                }
            }
        }
        return waitMs
    }

    fun parseRetryAfterMs(
        retryAfterHeader: String?,
        xRateLimitRetryAfter: String?,
        nowMs: Long = clockProvider()
    ): Long {
        // 1) MangaDex X-RateLimit-Retry-After (Unix epoch seconds, or millis defensively)
        val mdRaw = xRateLimitRetryAfter?.trim().orEmpty()
        if (mdRaw.isNotEmpty()) {
            mdRaw.toLongOrNull()?.let { parsed ->
                val targetMs = if (parsed > 1_000_000_000_000L) parsed else parsed * 1_000L
                val delta = targetMs - nowMs
                if (delta > 0L) return delta.coerceIn(MIN_COOLDOWN_MS, MAX_COOLDOWN_MS)
            }
        }

        // 2) Standard RFC Retry-After: delay-seconds or HTTP-date
        val rfcRaw = retryAfterHeader?.trim().orEmpty()
        if (rfcRaw.isNotEmpty()) {
            rfcRaw.toLongOrNull()?.let { seconds ->
                if (seconds >= 0L) {
                    return (seconds * 1_000L).coerceIn(MIN_COOLDOWN_MS, MAX_COOLDOWN_MS)
                }
            }
            val parsedEpochMs = parseHttpDateMillis(rfcRaw)
            if (parsedEpochMs != null) {
                val delta = parsedEpochMs - nowMs
                if (delta > 0L) return delta.coerceIn(MIN_COOLDOWN_MS, MAX_COOLDOWN_MS)
            }
        }

        return DEFAULT_COOLDOWN_MS
    }

    private fun parseHttpDateMillis(value: String): Long? = runCatching {
        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.getOrElse {
        runCatching {
            val cleaned = value.replace(Regex("\\s+"), " ").trim()
            val formatter = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss z", Locale.US)
            ZonedDateTime.parse(cleaned, formatter).toInstant().toEpochMilli()
        }.getOrNull()
    }

    fun inferScopeFromUrl(url: String): MangaDexRateLimitScope {
        val lower = url.lowercase()
        return when {
            lower.contains("/at-home/server/") -> MangaDexRateLimitScope.AT_HOME
            lower.contains("api.mangadex.org") -> MangaDexRateLimitScope.GLOBAL_API
            lower.contains("mangadex.network") || lower.contains("uploads.mangadex.org") ->
                MangaDexRateLimitScope.CDN_HOST
            else -> MangaDexRateLimitScope.UNKNOWN
        }
    }

    fun sanitizeDiagnosticUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return@runCatching ""
            val host = uri.host?.lowercase() ?: return@runCatching ""
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val path = uri.rawPath.orEmpty()
            "$scheme://$host$portPart$path"
        }.getOrElse {
            trimmed.substringBefore('?').substringBefore('#')
        }
    }

    private fun normalizeHost(raw: String): String =
        raw.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore(':')

    fun resetForTest() {
        lastGlobalRequestAtMs = 0L
        lastAtHomeRequestAtMs = 0L
        globalCooldownUntilMs = 0L
        atHomeCooldownUntilMs = 0L
        cdnCooldownUntilByHost.clear()
        clockProvider = { System.currentTimeMillis() }
        delayProvider = { ms -> delay(ms) }
    }
}

/**
 * Deduplicates concurrent in-flight requests for the same key so retries/scroll/prefetch
 * never trigger duplicate upstream network calls.
 */
class SingleFlightCoordinator<K : Any, V> {
    private val inFlight = ConcurrentHashMap<K, CompletableDeferred<V>>()

    suspend fun run(key: K, block: suspend () -> V): V {
        while (true) {
            val existing = inFlight[key]
            if (existing != null) {
                return existing.await()
            }
            val created = CompletableDeferred<V>()
            if (inFlight.putIfAbsent(key, created) == null) {
                return try {
                    val value = block()
                    created.complete(value)
                    value
                } catch (t: Throwable) {
                    created.completeExceptionally(t)
                    throw t
                } finally {
                    inFlight.remove(key, created)
                }
            }
        }
    }

    fun activeCount(): Int = inFlight.size
}
