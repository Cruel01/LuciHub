package com.example.core

import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.network.HttpException
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.data.network.MangaDexRateLimitScope
import com.example.data.network.MangaDexRateLimiter
import kotlinx.coroutines.CancellationException
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Legacy 3-tier generic cover header enum preserved for existing callers and tests.
 * For `uploads.mangadex.org`, [MangaDexCoverStage] is strictly used instead.
 */
enum class CoverHeaderTier {
    SOURCE_REFERER_AND_ORIGIN,
    CDN_REFERER_NO_ORIGIN,
    BARE_NO_HEADERS
}

/**
 * Dedicated 2-stage header policy for `uploads.mangadex.org` cover images.
 * Never carries `Origin`, `Cookie`, or spoofed Chromium User-Agent.
 */
enum class MangaDexCoverStage {
    APP_UA_WITH_REFERER,
    APP_UA_ONLY
}

/**
 * Separate policy families chosen strictly by normalized exact host matching.
 */
sealed class CoverHeaderPolicy {
    abstract val stageIndex: Int
    abstract val modeToken: String

    data class MangaDexCoverPolicy(val stage: MangaDexCoverStage) : CoverHeaderPolicy() {
        override val stageIndex: Int get() = stage.ordinal
        override val modeToken: String get() = "MD:${stage.name}"
    }

    data class GenericCoverPolicy(val tier: CoverHeaderTier) : CoverHeaderPolicy() {
        override val stageIndex: Int get() = tier.ordinal
        override val modeToken: String get() = "GEN:${tier.name}"
    }
}

/**
 * Legacy enum preserved for ViewModel cover backfill callback compatibility.
 */
enum class ImageFailureKind {
    HEADER_OR_NETWORK_RETRYABLE,
    NOT_FOUND_404,
    RATE_LIMITED_429,
    CHALLENGE_BLOCKED
}

/**
 * 8-way typed image failure classification driving bounded recovery policies.
 */
sealed class ImageFailure {
    data class AccessDenied403(val httpCode: Int = 403) : ImageFailure()
    data class NotFound404Or410(val httpCode: Int = 404) : ImageFailure()
    data class RateLimited429(
        val retryAfterMs: Long = MangaDexRateLimiter.DEFAULT_COOLDOWN_MS,
        val fromLocalCooldown: Boolean = false
    ) : ImageFailure()
    data class ServerError5xx(val httpCode: Int = 500) : ImageFailure()
    data object Timeout : ImageFailure()
    data object ChallengeBlocked : ImageFailure()
    data object DecodeFailure : ImageFailure()
    data class NetworkOrOther(val reason: String = "") : ImageFailure()

    val retryBucketKey: String
        get() = when (this) {
            is AccessDenied403 -> "403"
            is NotFound404Or410 -> "404"
            is RateLimited429 -> "429"
            is ServerError5xx -> "5xx"
            Timeout -> "timeout"
            ChallengeBlocked -> "challenge"
            DecodeFailure -> "decode"
            is NetworkOrOther -> "other"
        }

    fun toLegacyKind(): ImageFailureKind = when (this) {
        is NotFound404Or410 -> ImageFailureKind.NOT_FOUND_404
        is RateLimited429 -> ImageFailureKind.RATE_LIMITED_429
        ChallengeBlocked -> ImageFailureKind.CHALLENGE_BLOCKED
        is AccessDenied403,
        is ServerError5xx,
        Timeout,
        DecodeFailure,
        is NetworkOrOther -> ImageFailureKind.HEADER_OR_NETWORK_RETRYABLE
    }
}

/**
 * Typed exception thrown by the cooldown interceptor when a host is currently in cooldown.
 * Never blocks the OkHttp thread with `Thread.sleep()`.
 */
class CdnCooldownException(
    val host: String,
    val retryAfterMs: Long,
    val fromLocalCooldown: Boolean = true
) : IOException("CDN host $host is cooling down for ${retryAfterMs}ms (HTTP 429)")

/**
 * Planned recovery action returned by [NetworkImageLoader.planNextRecovery].
 */
sealed class CoverRecoveryAction {
    data class RetryNow(
        val nextUrl: String,
        val nextPolicy: CoverHeaderPolicy,
        val bypassCache: Boolean = true,
        val delayMs: Long = 0L
    ) : CoverRecoveryAction()

    data object StopExhausted : CoverRecoveryAction()
}

data class CoverRetryBudget(
    val countsByHostUrlKind: Map<String, Int> = emptyMap()
) {
    fun countFor(host: String, url: String, failure: ImageFailure): Int =
        countsByHostUrlKind[key(host, url, failure)] ?: 0

    fun incremented(host: String, url: String, failure: ImageFailure): CoverRetryBudget {
        val k = key(host, url, failure)
        val next = (countsByHostUrlKind[k] ?: 0) + 1
        return copy(countsByHostUrlKind = countsByHostUrlKind + (k to next))
    }

    private fun key(host: String, url: String, failure: ImageFailure): String =
        "${host.lowercase()}|$url|${failure.retryBucketKey}"
}

object NetworkImageLoader {
    const val APP_USER_AGENT = "LuciHub/1.0 (Android)"
    const val MANGADEX_COVER_HOST = "uploads.mangadex.org"
    const val MANGADEX_REFERER = "https://mangadex.org/"
    const val MAX_REQUESTS_PER_HOST = 3

    const val MAX_RATE_LIMIT_RETRIES = 3
    const val MAX_SERVER_ERROR_RETRIES = 2
    const val MAX_TIMEOUT_RETRIES = 2
    const val MAX_NETWORK_OTHER_RETRIES = 1

    private const val IMAGE_ACCEPT =
        "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"

    // Internal request marker stripped before sending over the network
    private const val INTERNAL_HEADER_MODE = "X-LuciHub-Header-Mode"

    private val MANGADEX_COVER_URL_RX = Regex(
        """^https://uploads\.mangadex\.org/covers/([0-9a-fA-F-]+)/([^/?#]+?)(?:\.(512|256)\.jpg)?([?#].*)?$""",
        RegexOption.IGNORE_CASE
    )

    @Volatile
    private var installed = false

    fun isInstalled(): Boolean = installed

    fun ensureInstalled(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            Coil.setImageLoader(buildImageLoader(context.applicationContext))
            installed = true
        }
    }

    /**
     * Exact normalized host check (never substring).
     */
    fun normalizedHostOf(url: String): String =
        runCatching { URI(url.trim()).host?.lowercase()?.trimEnd('.').orEmpty() }.getOrDefault("")

    fun isExactMangaDexCoverHost(host: String): Boolean =
        host.trim().lowercase().trimEnd('.') == MANGADEX_COVER_HOST

    fun isExactMangaDexCoverUrl(url: String): Boolean =
        isExactMangaDexCoverHost(normalizedHostOf(url))

    fun initialPolicyForUrl(url: String): CoverHeaderPolicy =
        if (isExactMangaDexCoverUrl(url)) {
            CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_WITH_REFERER)
        } else {
            CoverHeaderPolicy.GenericCoverPolicy(CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN)
        }

    fun nextPolicyStage(current: CoverHeaderPolicy): CoverHeaderPolicy? = when (current) {
        is CoverHeaderPolicy.MangaDexCoverPolicy -> when (current.stage) {
            MangaDexCoverStage.APP_UA_WITH_REFERER ->
                CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_ONLY)
            MangaDexCoverStage.APP_UA_ONLY -> null
        }
        is CoverHeaderPolicy.GenericCoverPolicy -> when (current.tier) {
            CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN ->
                CoverHeaderPolicy.GenericCoverPolicy(CoverHeaderTier.CDN_REFERER_NO_ORIGIN)
            CoverHeaderTier.CDN_REFERER_NO_ORIGIN ->
                CoverHeaderPolicy.GenericCoverPolicy(CoverHeaderTier.BARE_NO_HEADERS)
            CoverHeaderTier.BARE_NO_HEADERS -> null
        }
    }

    /**
     * Generates the next thumbnail fallback URL strictly for MangaDex `uploads.mangadex.org/covers/...` URLs:
     * `.512.jpg` -> `.256.jpg` -> original filename. Returns null for any other host/pattern.
     */
    fun nextMangaDexCoverVariant(currentUrl: String): String? {
        if (!isExactMangaDexCoverUrl(currentUrl)) return null
        val match = MANGADEX_COVER_URL_RX.matchEntire(currentUrl.trim()) ?: return null
        val mangaId = match.groupValues[1]
        val baseFile = match.groupValues[2]
        val sizeSuffix = match.groupValues[3]
        val tail = match.groupValues[4]
        return when (sizeSuffix) {
            "512" -> "https://$MANGADEX_COVER_HOST/covers/$mangaId/$baseFile.256.jpg$tail"
            "256" -> "https://$MANGADEX_COVER_HOST/covers/$mangaId/$baseFile$tail"
            else -> null
        }
    }

    /**
     * Normalizes protocol-relative URLs (`//cdn...`) and unwraps Next.js `/_next/image?url=...`
     * proxy wrappers when possible, preserving absolute HTTPS/HTTP image URLs intact.
     */
    fun normalizeImageUrl(rawUrl: String, fallbackOriginUrl: String = ""): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        var url = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> {
                val origin = extractOrigin(fallbackOriginUrl)
                if (origin != null) "$origin$trimmed" else trimmed
            }
            else -> trimmed
        }
        // Unwrap Next.js image optimizer proxy URLs (`/_next/image?url=<encoded>&w=...`)
        if (url.contains("/_next/image", ignoreCase = true) && url.contains("url=", ignoreCase = true)) {
            val encodedTarget = Regex("""[?&]url=([^&]+)""", RegexOption.IGNORE_CASE)
                .find(url)
                ?.groupValues
                ?.getOrNull(1)
            if (!encodedTarget.isNullOrBlank()) {
                val decoded = runCatching {
                    URLDecoder.decode(encodedTarget, StandardCharsets.UTF_8.name())
                }.getOrNull().orEmpty().trim()
                if (decoded.startsWith("https://", ignoreCase = true) || decoded.startsWith("http://", ignoreCase = true)) {
                    url = decoded
                } else if (decoded.startsWith("//")) {
                    url = "https:$decoded"
                } else if (decoded.startsWith("/")) {
                    extractOrigin(url)?.let { origin -> url = "$origin$decoded" }
                }
            }
        }
        return url
    }

    /**
     * Returns null when the failure is a coroutine [CancellationException], ensuring cancellations
     * are never classified or reported as image load errors.
     */
    fun classifyImageFailureDetail(throwable: Throwable?): ImageFailure? {
        if (throwable == null) return ImageFailure.NetworkOrOther("Unknown image error")
        val causeChain = generateSequence(throwable) { it.cause }.toList()
        if (causeChain.any { it is CancellationException }) return null

        val cooldownErr = causeChain.filterIsInstance<CdnCooldownException>().firstOrNull()
        if (cooldownErr != null) {
            return ImageFailure.RateLimited429(
                retryAfterMs = cooldownErr.retryAfterMs.coerceAtLeast(MangaDexRateLimiter.MIN_COOLDOWN_MS),
                fromLocalCooldown = cooldownErr.fromLocalCooldown
            )
        }

        val httpErr = causeChain.filterIsInstance<HttpException>().firstOrNull()
        if (httpErr != null) {
            val response = httpErr.response
            val code = response.code
            val cfMitigated = response.headers["cf-mitigated"].orEmpty()
            val finalUrl = response.request.url.toString().lowercase()
            if (cfMitigated.equals("challenge", ignoreCase = true) ||
                finalUrl.contains("/edge/challenge") ||
                finalUrl.contains("/cdn-cgi/challenge-platform")
            ) {
                return ImageFailure.ChallengeBlocked
            }
            return when (code) {
                403 -> ImageFailure.AccessDenied403(code)
                404, 410 -> ImageFailure.NotFound404Or410(code)
                429 -> {
                    val waitMs = MangaDexRateLimiter.parseRetryAfterMs(
                        retryAfterHeader = response.headers["Retry-After"],
                        xRateLimitRetryAfter = response.headers["X-RateLimit-Retry-After"]
                    )
                    ImageFailure.RateLimited429(retryAfterMs = waitMs, fromLocalCooldown = false)
                }
                in 500..599 -> ImageFailure.ServerError5xx(code)
                else -> ImageFailure.NetworkOrOther("HTTP $code")
            }
        }

        if (causeChain.any { it is SocketTimeoutException || it is TimeoutException || it is InterruptedIOException }) {
            return ImageFailure.Timeout
        }

        val msg = causeChain.mapNotNull { it.message }.joinToString(" ").lowercase()
        return when {
            msg.contains("/edge/challenge") || msg.contains("challenge-platform") ->
                ImageFailure.ChallengeBlocked
            msg.contains("timed out") || msg.contains("timeout") ->
                ImageFailure.Timeout
            msg.contains("decode") || msg.contains("unable to decode") ||
                msg.contains("corrupt") || msg.contains("bitmap") ||
                msg.contains("image format") ->
                ImageFailure.DecodeFailure
            else -> ImageFailure.NetworkOrOther(throwable.message.orEmpty())
        }
    }

    /**
     * Compatibility wrapper returning the legacy [ImageFailureKind].
     */
    fun classifyImageFailure(throwable: Throwable?): ImageFailureKind =
        classifyImageFailureDetail(throwable)?.toLegacyKind()
            ?: ImageFailureKind.HEADER_OR_NETWORK_RETRYABLE

    fun nextRetryTier(current: CoverHeaderTier, failureKind: ImageFailureKind): CoverHeaderTier? {
        if (failureKind != ImageFailureKind.HEADER_OR_NETWORK_RETRYABLE) return null
        return when (current) {
            CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN -> CoverHeaderTier.CDN_REFERER_NO_ORIGIN
            CoverHeaderTier.CDN_REFERER_NO_ORIGIN -> CoverHeaderTier.BARE_NO_HEADERS
            CoverHeaderTier.BARE_NO_HEADERS -> null
        }
    }

    /**
     * Computes the next bounded recovery step for a failed image fetch using the 8-way policy matrix
     * and per-(host, URL, kind) retry caps.
     */
    fun planNextRecovery(
        currentUrl: String,
        currentPolicy: CoverHeaderPolicy,
        failure: ImageFailure,
        budget: CoverRetryBudget,
        jitterRoll: (Long) -> Long = { bound ->
            if (bound <= 0L) 0L else kotlin.random.Random.nextLong(0L, bound + 1L)
        }
    ): Pair<CoverRecoveryAction, CoverRetryBudget> {
        val host = normalizedHostOf(currentUrl)
        val seenCount = budget.countFor(host, currentUrl, failure)
        val nextBudget = budget.incremented(host, currentUrl, failure)
        val action: CoverRecoveryAction = when (failure) {
            is ImageFailure.AccessDenied403 -> {
                val nextPolicy = nextPolicyStage(currentPolicy)
                if (nextPolicy != null && seenCount < 1) {
                    CoverRecoveryAction.RetryNow(
                        nextUrl = currentUrl,
                        nextPolicy = nextPolicy,
                        bypassCache = true,
                        delayMs = 0L
                    )
                } else {
                    CoverRecoveryAction.StopExhausted
                }
            }
            is ImageFailure.NotFound404Or410 -> {
                val nextVariant = nextMangaDexCoverVariant(currentUrl)
                if (nextVariant != null && seenCount < 1) {
                    CoverRecoveryAction.RetryNow(
                        nextUrl = nextVariant,
                        nextPolicy = currentPolicy,
                        bypassCache = true,
                        delayMs = 0L
                    )
                } else {
                    CoverRecoveryAction.StopExhausted
                }
            }
            is ImageFailure.RateLimited429 -> {
                if (seenCount < MAX_RATE_LIMIT_RETRIES) {
                    val waitMs = MangaDexRateLimiter.nextRetryDelayWithPostMinJitter(
                        minWaitMs = failure.retryAfterMs,
                        maxJitterMs = 750L,
                        jitterRoll = jitterRoll
                    )
                    CoverRecoveryAction.RetryNow(
                        nextUrl = currentUrl,
                        nextPolicy = currentPolicy,
                        bypassCache = true,
                        delayMs = waitMs
                    )
                } else {
                    CoverRecoveryAction.StopExhausted
                }
            }
            is ImageFailure.ServerError5xx -> {
                if (seenCount < MAX_SERVER_ERROR_RETRIES) {
                    val baseBackoff = 1_200L * (1L shl seenCount.coerceAtMost(2))
                    val waitMs = baseBackoff + jitterRoll(400L).coerceAtLeast(0L)
                    CoverRecoveryAction.RetryNow(
                        nextUrl = currentUrl,
                        nextPolicy = currentPolicy,
                        bypassCache = true,
                        delayMs = waitMs
                    )
                } else {
                    CoverRecoveryAction.StopExhausted
                }
            }
            ImageFailure.Timeout -> {
                if (seenCount < MAX_TIMEOUT_RETRIES) {
                    val baseBackoff = 1_000L * (1L shl seenCount.coerceAtMost(2))
                    val waitMs = baseBackoff + jitterRoll(350L).coerceAtLeast(0L)
                    CoverRecoveryAction.RetryNow(
                        nextUrl = currentUrl,
                        nextPolicy = currentPolicy,
                        bypassCache = true,
                        delayMs = waitMs
                    )
                } else {
                    CoverRecoveryAction.StopExhausted
                }
            }
            ImageFailure.ChallengeBlocked -> CoverRecoveryAction.StopExhausted
            ImageFailure.DecodeFailure -> {
                val nextVariant = nextMangaDexCoverVariant(currentUrl)
                if (nextVariant != null && seenCount < 1) {
                    CoverRecoveryAction.RetryNow(
                        nextUrl = nextVariant,
                        nextPolicy = currentPolicy,
                        bypassCache = true,
                        delayMs = 0L
                    )
                } else {
                    CoverRecoveryAction.StopExhausted
                }
            }
            is ImageFailure.NetworkOrOther -> {
                if (seenCount < MAX_NETWORK_OTHER_RETRIES) {
                    val nextPolicy = nextPolicyStage(currentPolicy) ?: currentPolicy
                    CoverRecoveryAction.RetryNow(
                        nextUrl = currentUrl,
                        nextPolicy = nextPolicy,
                        bypassCache = true,
                        delayMs = 350L
                    )
                } else {
                    CoverRecoveryAction.StopExhausted
                }
            }
        }
        return action to nextBudget
    }

    internal fun parsePolicyToken(rawMode: String?, url: String): CoverHeaderPolicy {
        if (!rawMode.isNullOrBlank()) {
            if (rawMode.startsWith("MD:")) {
                val stageName = rawMode.removePrefix("MD:")
                val stage = MangaDexCoverStage.entries.firstOrNull { it.name == stageName }
                if (stage != null) return CoverHeaderPolicy.MangaDexCoverPolicy(stage)
            } else if (rawMode.startsWith("GEN:")) {
                val tierName = rawMode.removePrefix("GEN:")
                val tier = CoverHeaderTier.entries.firstOrNull { it.name == tierName }
                if (tier != null) return CoverHeaderPolicy.GenericCoverPolicy(tier)
            } else {
                // Support legacy enum name tokens
                val legacyTier = CoverHeaderTier.entries.firstOrNull { it.name == rawMode }
                if (legacyTier != null) {
                    return if (isExactMangaDexCoverUrl(url)) {
                        when (legacyTier) {
                            CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN,
                            CoverHeaderTier.CDN_REFERER_NO_ORIGIN ->
                                CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_WITH_REFERER)
                            CoverHeaderTier.BARE_NO_HEADERS ->
                                CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_ONLY)
                        }
                    } else {
                        CoverHeaderPolicy.GenericCoverPolicy(legacyTier)
                    }
                }
            }
        }
        return initialPolicyForUrl(url)
    }

    internal fun buildHeaderInterceptor(): okhttp3.Interceptor = okhttp3.Interceptor { chain ->
        val req = chain.request()
        val urlString = req.url.toString()
        val host = req.url.host.lowercase().trimEnd('.')
        val rawMode = req.header(INTERNAL_HEADER_MODE)
        val parsedPolicy = parsePolicyToken(rawMode, urlString)

        val builder = req.newBuilder()
            .removeHeader(INTERNAL_HEADER_MODE)

        if (req.header("Accept").isNullOrBlank()) {
            builder.header("Accept", IMAGE_ACCEPT)
        }
        if (req.header("Accept-Language").isNullOrBlank()) {
            builder.header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
        }

        // Exact-host isolation: uploads.mangadex.org NEVER receives Origin, Cookie, or Chromium UA
        if (isExactMangaDexCoverHost(host)) {
            val mdStage = (parsedPolicy as? CoverHeaderPolicy.MangaDexCoverPolicy)?.stage
                ?: MangaDexCoverStage.APP_UA_WITH_REFERER
            builder.header("User-Agent", APP_USER_AGENT)
            builder.removeHeader("Origin")
            builder.removeHeader("Cookie")
            when (mdStage) {
                MangaDexCoverStage.APP_UA_WITH_REFERER ->
                    builder.header("Referer", MANGADEX_REFERER)
                MangaDexCoverStage.APP_UA_ONLY ->
                    builder.removeHeader("Referer")
            }
            return@Interceptor chain.proceed(builder.build())
        }

        // Generic policy (including mangadex.network) uses consistent app UA without Pixel spoofing
        val tier = (parsedPolicy as? CoverHeaderPolicy.GenericCoverPolicy)?.tier
            ?: CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN
        builder.header("User-Agent", APP_USER_AGENT)

        when (tier) {
            CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN -> {
                val explicitReferer = req.header("Referer").orEmpty().trim()
                val effectiveReferer = explicitReferer.ifBlank {
                    inferRefererFromUrl(urlString)
                }
                if (effectiveReferer.isNotBlank()) {
                    if (explicitReferer.isBlank()) {
                        builder.header("Referer", effectiveReferer)
                    }
                    if (req.header("Origin").isNullOrBlank()) {
                        extractOrigin(effectiveReferer)?.let { origin ->
                            builder.header("Origin", origin)
                        }
                    }
                }
                if (req.header("Cookie").isNullOrBlank()) {
                    val cookie = WebViewCookieBridge.cookieHeaderForUrl(urlString)
                    if (cookie.isNotBlank()) {
                        builder.header("Cookie", cookie)
                    }
                }
            }
            CoverHeaderTier.CDN_REFERER_NO_ORIGIN -> {
                builder.removeHeader("Origin")
                builder.removeHeader("Cookie")
                if (req.header("Referer").isNullOrBlank()) {
                    val inferred = inferRefererFromUrl(urlString)
                    if (inferred.isNotBlank()) {
                        builder.header("Referer", inferred)
                    }
                }
            }
            CoverHeaderTier.BARE_NO_HEADERS -> {
                builder.removeHeader("Referer")
                builder.removeHeader("Origin")
                builder.removeHeader("Cookie")
            }
        }
        chain.proceed(builder.build())
    }

    /**
     * Single source of truth CDN cooldown interceptor backed solely by [MangaDexRateLimiter].
     * Never blocks threads with `Thread.sleep()`; throws typed [CdnCooldownException] instead.
     */
    internal fun buildCdnCooldownInterceptor(): okhttp3.Interceptor = okhttp3.Interceptor { chain ->
        val req = chain.request()
        val host = req.url.host.lowercase().trimEnd('.')
        val remainingMs = MangaDexRateLimiter.remainingCdnCooldownMs(host)
        if (remainingMs > 0L) {
            throw CdnCooldownException(
                host = host,
                retryAfterMs = remainingMs,
                fromLocalCooldown = true
            )
        }
        val response = chain.proceed(req)
        if (response.code == 429) {
            MangaDexRateLimiter.recordRateLimit429(
                scope = MangaDexRateLimitScope.CDN_HOST,
                retryAfterHeader = response.header("Retry-After"),
                xRateLimitRetryAfter = response.header("X-RateLimit-Retry-After"),
                cdnHost = host
            )
        }
        response
    }

    internal fun buildSharedOkHttpClient(): OkHttpClient {
        // Caps concurrent active requests at 3 PER HOST (not 3 total globally)
        val dispatcher = Dispatcher().apply {
            maxRequestsPerHost = MAX_REQUESTS_PER_HOST
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(buildCdnCooldownInterceptor())
            .addInterceptor(buildHeaderInterceptor())
            .build()
    }

    fun buildImageLoader(context: Context): ImageLoader {
        val okHttpClient = buildSharedOkHttpClient()
        return ImageLoader.Builder(context.applicationContext)
            .okHttpClient(okHttpClient)
            .memoryCache {
                coil.memory.MemoryCache.Builder(context.applicationContext)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(context.applicationContext.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(50L * 1024 * 1024)
                    .build()
            }
            .respectCacheHeaders(false)
            .allowHardware(false)
            .crossfade(false)
            .build()
    }

    fun inferRefererFromUrl(url: String): String {
        val host = normalizedHostOf(url)
        if (host.isBlank()) return ""
        return inferRefererForHost(host)
    }

    fun inferRefererForHost(host: String): String {
        val cleanHost = host.trim().lowercase()
        if (cleanHost.isBlank()) return ""
        val rootDomain = when {
            cleanHost.startsWith("uploads.mangadex.") -> "mangadex.org"
            cleanHost.startsWith("media.") -> cleanHost.removePrefix("media.")
            cleanHost.startsWith("cdn.") -> cleanHost.removePrefix("cdn.")
            cleanHost.startsWith("img.") -> cleanHost.removePrefix("img.")
            cleanHost.startsWith("images.") -> cleanHost.removePrefix("images.")
            cleanHost.startsWith("static.") -> cleanHost.removePrefix("static.")
            cleanHost.startsWith("storage.") -> cleanHost.removePrefix("storage.")
            cleanHost.startsWith("assets.") -> cleanHost.removePrefix("assets.")
            cleanHost.startsWith("gg.") -> cleanHost.removePrefix("gg.")
            else -> cleanHost
        }
        return "https://$rootDomain/"
    }

    fun extractOrigin(url: String): String? {
        if (!url.startsWith("http", ignoreCase = true)) return null
        return runCatching {
            val uri = URI(url)
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return@runCatching null
            "$scheme://$host"
        }.getOrNull()
    }

    fun normalizeOriginReferer(sourceOrChapterUrl: String): String {
        val origin = extractOrigin(sourceOrChapterUrl) ?: return ""
        return "$origin/"
    }

    fun buildImageRequest(
        context: Context,
        imageUrl: String,
        sourceOrChapterUrl: String = "",
        preferCompactRgb565: Boolean = false,
        headerTier: CoverHeaderTier = CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN,
        policyOverride: CoverHeaderPolicy? = null,
        maxWidthPx: Int? = null,
        maxHeightPx: Int? = null,
        requestGeneration: Int = 0,
        bypassCache: Boolean = false
    ): ImageRequest {
        if (imageUrl.startsWith("file://", ignoreCase = true)) {
            val localPath = runCatching { android.net.Uri.parse(imageUrl).path }.getOrNull()
                ?: imageUrl.removePrefix("file://")
            val localBuilder = ImageRequest.Builder(context)
                .data(java.io.File(localPath))
                .diskCachePolicy(CachePolicy.DISABLED)
                .allowRgb565(preferCompactRgb565)
                .setParameter("lu_gen", requestGeneration)
            if (maxWidthPx != null || maxHeightPx != null) {
                val wDim = maxWidthPx?.takeIf { it > 0 }?.let { coil.size.Dimension(it) } ?: coil.size.Dimension.Undefined
                val hDim = maxHeightPx?.takeIf { it > 0 }?.let { coil.size.Dimension(it) } ?: coil.size.Dimension.Undefined
                localBuilder.size(coil.size.Size(wDim, hDim))
                localBuilder.precision(coil.size.Precision.INEXACT)
            }
            return localBuilder.build()
        }
        val normalizedUrl = normalizeImageUrl(imageUrl, sourceOrChapterUrl)
        val cacheKey = normalizedUrl.ifBlank { imageUrl }
        val effectivePolicy = policyOverride ?: if (isExactMangaDexCoverUrl(cacheKey)) {
            when (headerTier) {
                CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN,
                CoverHeaderTier.CDN_REFERER_NO_ORIGIN ->
                    CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_WITH_REFERER)
                CoverHeaderTier.BARE_NO_HEADERS ->
                    CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_ONLY)
            }
        } else {
            CoverHeaderPolicy.GenericCoverPolicy(headerTier)
        }

        val builder = ImageRequest.Builder(context)
            .data(cacheKey)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .setParameter("lu_gen", requestGeneration)
            .setHeader("User-Agent", APP_USER_AGENT)
            .setHeader("Accept", IMAGE_ACCEPT)
            .setHeader(INTERNAL_HEADER_MODE, effectivePolicy.modeToken)
            .allowRgb565(preferCompactRgb565)

        if (bypassCache) {
            builder.memoryCachePolicy(CachePolicy.WRITE_ONLY)
            builder.diskCachePolicy(CachePolicy.WRITE_ONLY)
        }

        if (maxWidthPx != null || maxHeightPx != null) {
            val wDim = maxWidthPx?.takeIf { it > 0 }?.let { coil.size.Dimension(it) } ?: coil.size.Dimension.Undefined
            val hDim = maxHeightPx?.takeIf { it > 0 }?.let { coil.size.Dimension(it) } ?: coil.size.Dimension.Undefined
            builder.size(coil.size.Size(wDim, hDim))
            builder.precision(coil.size.Precision.INEXACT)
        }

        when (effectivePolicy) {
            is CoverHeaderPolicy.MangaDexCoverPolicy -> {
                // Never attach Origin or Cookie on uploads.mangadex.org cover requests
                if (effectivePolicy.stage == MangaDexCoverStage.APP_UA_WITH_REFERER) {
                    builder.setHeader("Referer", MANGADEX_REFERER)
                }
            }
            is CoverHeaderPolicy.GenericCoverPolicy -> when (effectivePolicy.tier) {
                CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN -> {
                    val trimmedSource = sourceOrChapterUrl.trim()
                    val referer = when {
                        trimmedSource.startsWith("https://", ignoreCase = true) ||
                            trimmedSource.startsWith("http://", ignoreCase = true) -> {
                            val originOnly = extractOrigin(trimmedSource)
                            if (originOnly != null && trimmedSource.trimEnd('/').equals(originOnly, ignoreCase = true)) {
                                "$originOnly/"
                            } else {
                                trimmedSource
                            }
                        }
                        else -> inferRefererFromUrl(cacheKey)
                    }
                    if (referer.isNotBlank()) {
                        builder.setHeader("Referer", referer)
                        extractOrigin(referer)?.let { origin ->
                            builder.setHeader("Origin", origin)
                        }
                    }
                }
                CoverHeaderTier.CDN_REFERER_NO_ORIGIN -> {
                    val cdnReferer = inferRefererFromUrl(cacheKey).ifBlank {
                        normalizeOriginReferer(sourceOrChapterUrl)
                    }
                    if (cdnReferer.isNotBlank()) {
                        builder.setHeader("Referer", cdnReferer)
                    }
                }
                CoverHeaderTier.BARE_NO_HEADERS -> {
                    // Intentionally omit Referer and Origin; interceptor also strips cookies
                }
            }
        }
        return builder.build()
    }

    fun buildImageRequest(
        context: Context,
        cover: com.example.data.model.CoverSource
    ): ImageRequest = buildImageRequest(
        context = context,
        imageUrl = cover.imageUrl,
        sourceOrChapterUrl = cover.refererUrl
    )
}
