package com.example.core

import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.network.HttpException
import coil.request.ImageRequest
import okhttp3.OkHttpClient
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

enum class CoverHeaderTier {
    SOURCE_REFERER_AND_ORIGIN,
    CDN_REFERER_NO_ORIGIN,
    BARE_NO_HEADERS
}

enum class ImageFailureKind {
    HEADER_OR_NETWORK_RETRYABLE,
    NOT_FOUND_404,
    RATE_LIMITED_429,
    CHALLENGE_BLOCKED
}

object NetworkImageLoader {
    const val CHROME_MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private const val IMAGE_ACCEPT =
        "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"

    // Internal request marker stripped before sending over the network
    private const val INTERNAL_HEADER_MODE = "X-LuciHub-Header-Mode"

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
     * Classifies an image fetch failure so retries never hammer 404, 429, or challenge routes.
     */
    fun classifyImageFailure(throwable: Throwable?): ImageFailureKind {
        if (throwable == null) return ImageFailureKind.HEADER_OR_NETWORK_RETRYABLE
        val httpErr = generateSequence(throwable) { it.cause }
            .filterIsInstance<HttpException>()
            .firstOrNull()
        if (httpErr != null) {
            val response = httpErr.response
            val code = response.code
            val cfMitigated = response.headers["cf-mitigated"].orEmpty()
            val finalUrl = response.request.url.toString().lowercase()
            if (cfMitigated.equals("challenge", ignoreCase = true) ||
                finalUrl.contains("/edge/challenge") ||
                finalUrl.contains("/cdn-cgi/challenge-platform")
            ) {
                return ImageFailureKind.CHALLENGE_BLOCKED
            }
            return when (code) {
                404, 410 -> ImageFailureKind.NOT_FOUND_404
                429 -> ImageFailureKind.RATE_LIMITED_429
                else -> ImageFailureKind.HEADER_OR_NETWORK_RETRYABLE
            }
        }
        val msg = throwable.message.orEmpty().lowercase()
        return when {
            msg.contains("/edge/challenge") || msg.contains("challenge-platform") ->
                ImageFailureKind.CHALLENGE_BLOCKED
            else -> ImageFailureKind.HEADER_OR_NETWORK_RETRYABLE
        }
    }

    fun nextRetryTier(current: CoverHeaderTier, failureKind: ImageFailureKind): CoverHeaderTier? {
        if (failureKind != ImageFailureKind.HEADER_OR_NETWORK_RETRYABLE) return null
        return when (current) {
            CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN -> CoverHeaderTier.CDN_REFERER_NO_ORIGIN
            CoverHeaderTier.CDN_REFERER_NO_ORIGIN -> CoverHeaderTier.BARE_NO_HEADERS
            CoverHeaderTier.BARE_NO_HEADERS -> null
        }
    }

    internal fun buildHeaderInterceptor(): okhttp3.Interceptor = okhttp3.Interceptor { chain ->
        val req = chain.request()
        val rawMode = req.header(INTERNAL_HEADER_MODE)
        val tier = rawMode?.let { m ->
            CoverHeaderTier.entries.firstOrNull { it.name == m }
        } ?: CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN

        val builder = req.newBuilder()
            .removeHeader(INTERNAL_HEADER_MODE)
        if (req.header("User-Agent").isNullOrBlank()) {
            builder.header("User-Agent", CHROME_MOBILE_UA)
        }
        if (req.header("Accept").isNullOrBlank()) {
            builder.header("Accept", IMAGE_ACCEPT)
        }
        if (req.header("Accept-Language").isNullOrBlank()) {
            builder.header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
        }

        when (tier) {
            CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN -> {
                val explicitReferer = req.header("Referer").orEmpty().trim()
                val effectiveReferer = explicitReferer.ifBlank {
                    inferRefererFromUrl(req.url.toString())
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
                    val cookie = WebViewCookieBridge.cookieHeaderForUrl(req.url.toString())
                    if (cookie.isNotBlank()) {
                        builder.header("Cookie", cookie)
                    }
                }
            }
            CoverHeaderTier.CDN_REFERER_NO_ORIGIN -> {
                // Explicitly drop Origin and cookies; keep only matching CDN/source Referer
                builder.removeHeader("Origin")
                builder.removeHeader("Cookie")
                if (req.header("Referer").isNullOrBlank()) {
                    val inferred = inferRefererFromUrl(req.url.toString())
                    if (inferred.isNotBlank()) {
                        builder.header("Referer", inferred)
                    }
                }
            }
            CoverHeaderTier.BARE_NO_HEADERS -> {
                // Explicitly drop Referer, Origin, and cookies
                builder.removeHeader("Referer")
                builder.removeHeader("Origin")
                builder.removeHeader("Cookie")
            }
        }
        chain.proceed(builder.build())
    }

    private val cdnCooldownUntilByHost = java.util.concurrent.ConcurrentHashMap<String, Long>()

    internal fun clearCdnCooldownsForTest() {
        cdnCooldownUntilByHost.clear()
    }

    internal fun buildCdnCooldownInterceptor(): okhttp3.Interceptor = okhttp3.Interceptor { chain ->
        val req = chain.request()
        val host = req.url.host.lowercase()
        val now = System.currentTimeMillis()
        val cooldownUntil = cdnCooldownUntilByHost[host]
        if (cooldownUntil != null) {
            if (cooldownUntil > now) {
                val waitSec = ((cooldownUntil - now) / 1000L).coerceAtLeast(1L)
                throw java.io.IOException("CDN sedang dibatasi sementara (HTTP 429). Coba lagi dalam ${waitSec}d.")
            } else {
                cdnCooldownUntilByHost.remove(host, cooldownUntil)
            }
        }
        val response = chain.proceed(req)
        if (response.code == 429) {
            val waitMs = com.example.data.network.MangaDexRateLimiter.parseRetryAfterMs(
                retryAfterHeader = response.header("Retry-After"),
                xRateLimitRetryAfter = response.header("X-RateLimit-Retry-After"),
                nowMs = System.currentTimeMillis()
            )
            cdnCooldownUntilByHost.merge(host, System.currentTimeMillis() + waitMs) { old, new -> maxOf(old, new) }
            com.example.data.network.MangaDexRateLimiter.recordRateLimit429(
                scope = com.example.data.network.MangaDexRateLimitScope.CDN_HOST,
                retryAfterHeader = response.header("Retry-After"),
                xRateLimitRetryAfter = response.header("X-RateLimit-Retry-After"),
                cdnHost = host
            )
        }
        response
    }

    fun buildImageLoader(context: Context): ImageLoader {
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(buildCdnCooldownInterceptor())
            .addInterceptor(buildHeaderInterceptor())
            .build()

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
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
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
        maxWidthPx: Int? = null,
        maxHeightPx: Int? = null
    ): ImageRequest {
        val normalizedUrl = normalizeImageUrl(imageUrl, sourceOrChapterUrl)
        val cacheKey = normalizedUrl.ifBlank { imageUrl }
        val builder = ImageRequest.Builder(context)
            .data(cacheKey)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .setHeader("User-Agent", CHROME_MOBILE_UA)
            .setHeader("Accept", IMAGE_ACCEPT)
            .setHeader(INTERNAL_HEADER_MODE, headerTier.name)
            .allowRgb565(preferCompactRgb565)
        if (maxWidthPx != null || maxHeightPx != null) {
            val wDim = maxWidthPx?.takeIf { it > 0 }?.let { coil.size.Dimension(it) } ?: coil.size.Dimension.Undefined
            val hDim = maxHeightPx?.takeIf { it > 0 }?.let { coil.size.Dimension(it) } ?: coil.size.Dimension.Undefined
            builder.size(coil.size.Size(wDim, hDim))
            builder.precision(coil.size.Precision.INEXACT)
        }
        when (headerTier) {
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
