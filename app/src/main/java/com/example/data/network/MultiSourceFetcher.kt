package com.example.data.network

import com.example.core.ContentQualityScorer
import com.example.core.WebViewCookieBridge
import com.example.core.WebViewSnapshotProvider
import com.example.data.model.AdapterType
import com.example.data.model.CatalogFallbackPolicy
import com.example.data.model.CatalogPageResult
import com.example.data.model.CatalogResponseOutcome
import com.example.data.model.ChapterAccessState
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterPagesResult
import com.example.data.model.ChapterSummary
import com.example.data.model.FetchAttemptDiagnostic
import com.example.data.model.FetchCursor
import com.example.data.model.FetchDiagnosticSanitizer
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.PageStatus
import com.example.data.model.PaginationUrlValidator
import com.example.data.model.SourceFetchState
import com.example.data.model.TitleMatchHelper
import com.example.data.model.ValidatedPaginationUrl
import com.example.data.model.cleanChapterSubtitleAndTimestamp
import com.example.data.model.cleanSynopsisText
import com.example.data.model.decodeHtmlEntities
import com.example.data.model.isGenericSiteSlogan
import com.example.data.model.normalizeTitleKey
import com.example.core.executeInScope
import com.example.core.withCancellableIo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class FetchedManhwaDraft(
    val externalId: String,
    val title: String,
    val normalizedKey: String,
    val synopsis: String,
    val coverUrl: String,
    val author: String,
    val status: ManhwaStatus,
    val rating: Double,
    val totalChapters: Long,
    val rawTags: List<String>,
    val sourceId: String,
    val sourceName: String,
    val sourceUrl: String,
    val lastUpdatedMillis: Long = 0L,
    val latestChapterLabel: String = "",
    val recentChaptersSummary: String = "",
    val altTitles: List<String> = emptyList(),
    val coverRefererUrl: String = "",
    val chapterCountKind: com.example.data.model.ChapterCountKind =
        if (totalChapters > 0L) com.example.data.model.ChapterCountKind.REPORTED else com.example.data.model.ChapterCountKind.UNKNOWN
)

data class SeriesMetadataEnrichment(
    val sourceId: String,
    val canonicalSeriesUrl: String,
    val coverUrl: String? = null,
    val coverRefererUrl: String? = null,
    val synopsis: String? = null,
    val author: String? = null,
    val status: ManhwaStatus? = null,
    val totalChapters: Long? = null,
    val chapterCountKind: com.example.data.model.ChapterCountKind? = null,
    val rawTags: List<String>? = null,
    val altTitles: List<String>? = null
)

data class SourceFetchResult(
    val sourceId: String,
    val sourceName: String,
    val items: List<FetchedManhwaDraft>,
    val statusMessage: String,
    val success: Boolean,
    val httpCode: Int = 0,
    val endpointUrl: String = "",
    val errorDetail: String = "",
    val startPage: Int = 1,
    val nextPageSuggestion: Int = startPage + 1,
    val reachedEnd: Boolean = false,
    val rejectedJunkCount: Int = 0,
    val fetchState: SourceFetchState = if (success) {
        if (items.isEmpty()) SourceFetchState.EMPTY else SourceFetchState.SUCCESS
    } else {
        SourceFetchState.FAILED
    },
    val failureCategory: FetchFailureCategory = FetchFailureCategory.NONE,
    val finalUrl: String = endpointUrl,
    val contentType: String = "",
    val responseSnippet: String = "",
    val durationMs: Long = 0L,
    val responseOutcome: CatalogResponseOutcome = when {
        success && items.isNotEmpty() -> CatalogResponseOutcome.PARSED_WITH_ITEMS
        success && items.isEmpty() -> CatalogResponseOutcome.RECOGNIZED_EMPTY
        failureCategory == FetchFailureCategory.PARSER_FAILURE -> CatalogResponseOutcome.SCHEMA_UNRECOGNIZED
        else -> CatalogResponseOutcome.HTTP_ERROR
    }
)

data class ChapterFetchOutcome(
    val chapters: List<ChapterSummary>,
    val fetchState: SourceFetchState,
    val failureCategory: FetchFailureCategory = FetchFailureCategory.NONE,
    val httpCode: Int = 0,
    val knownTotalChapters: Long? = null,
    val isConfirmedComplete: Boolean = false,
    val isConfirmedOneshot: Boolean = false,
    val needsWebViewFallback: Boolean = false,
    val canonicalSeriesUrl: String = "",
    val errorMessage: String = ""
)

internal data class HttpClassification(
    val httpCode: Int,
    val failureCategory: FetchFailureCategory,
    val isCloudflareChallenge: Boolean,
    val isPaywalled: Boolean,
    val isRetryableAlternateUrl: Boolean,
    val contentType: String = "",
    val finalUrl: String = "",
    val snippet: String = ""
)

const val DEFAULT_WAVE_CAPACITY = 30
const val DEFAULT_SEARCH_MAX_PAGES = 2
const val DEFAULT_SEARCH_PER_PAGE = 24
const val DEFAULT_SEARCH_MAX_CANDIDATES = 48
const val DEFAULT_SEARCH_DISPLAY_LIMIT = 15

class MultiSourceFetcher(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .callTimeout(11, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(false)
        .build(),
    private val cookieProvider: (String) -> String = WebViewCookieBridge::cookieHeaderForUrl,
    private val webViewSnapshotProvider: WebViewSnapshotProvider? = null,
    private val webViewCooldownMs: Long = 8_000L
) {
    private val lastWebViewCallByKey = ConcurrentHashMap<String, Long>()
    private val smartSearchCallRegistry = GenerationCallRegistry()
    private val mangaDexClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /**
     * Atomically detaches in-flight OkHttp calls belonging only to [generationId] so callers
     * can perform socket/stream teardown cleanup off the UI thread without racing newer queries.
     */
    fun detachSmartSearchCalls(generationId: Long): List<okhttp3.Call> =
        smartSearchCallRegistry.detachGeneration(generationId)

    /**
     * Releases tracking metadata for a completed Smart Search generation.
     */
    fun finishSmartSearchGeneration(generationId: Long) {
        smartSearchCallRegistry.markGenerationFinished(generationId)
    }

    /**
     * Cancels all currently running or queued Smart Search OkHttp calls (legacy fallback).
     */
    fun cancelSmartSearchCalls() {
        smartSearchCallRegistry.detachAll().forEach { call ->
            runCatching { call.cancel() }
        }
    }

    private fun isMangaDexUrl(url: String): Boolean =
        url.contains("mangadex.org", ignoreCase = true)

    private fun recordMangaDex429IfNeeded(url: String, code: Int, response: okhttp3.Response) {
        if (code == 429 && isMangaDexUrl(url)) {
            MangaDexRateLimiter.recordRateLimit429(
                scope = MangaDexRateLimiter.inferScopeFromUrl(url),
                retryAfterHeader = response.header("Retry-After"),
                xRateLimitRetryAfter = response.header("X-RateLimit-Retry-After")
            )
        }
    }

    private fun webViewHostOf(url: String): String =
        runCatching { URI(url).host.orEmpty().lowercase().removePrefix("www.") }.getOrDefault(url.lowercase())

    private fun tryAcquireWebViewSlot(key: String, cooldownMs: Long = webViewCooldownMs): Boolean {
        if (cooldownMs <= 0L) return true
        val now = System.currentTimeMillis()
        while (true) {
            val prev = lastWebViewCallByKey[key]
            if (prev != null && (now - prev) < cooldownMs) return false
            val updated = if (prev == null) {
                lastWebViewCallByKey.putIfAbsent(key, now) == null
            } else {
                lastWebViewCallByKey.replace(key, prev, now)
            }
            if (updated) return true
        }
    }

    private val userAgent =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val mangaDexUserAgent = "LuciHub/1.0 (Android)"

    private fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        return when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            else -> "https://$trimmed"
        }
    }

    private fun optCleanString(obj: JSONObject?, key: String): String {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return ""
        val raw = obj.optString(key, "").trim()
        return if (raw.equals("null", ignoreCase = true)) "" else decodeHtmlEntities(raw).trim()
    }

    private fun formatExceptionDetail(e: Exception): String = when (e) {
        is UnknownHostException -> "Host unreachable (DNS / connection / domain changed)."
        is SocketTimeoutException -> "Connection timed out — server took too long to respond."
        is SSLException -> "SSL/TLS verification failed (${e.localizedMessage?.take(90) ?: "certificate or network block"})."
        else -> "${e::class.java.simpleName}: ${e.localizedMessage?.take(140) ?: "network error"}"
    }

    private fun parseIsoTimestamp(raw: String): Long = parseFlexibleTimestamp(raw)

    private data class HttpResponseSnapshot(
        val code: Int,
        val contentType: String,
        val body: String,
        val finalUrl: String,
        val cfMitigated: String = "",
        val totalPagesHeader: Int? = null,
        val requestId: String = "",
        val retryAfter: String = "",
        val xRateLimitRetryAfter: String = ""
    )

    private fun executeGet(
        url: String,
        preferJson: Boolean = false,
        referer: String? = null,
        strictPaginationSource: ManhwaSource? = null,
        allowedFetchHosts: Set<String> = emptySet(),
        trustedCredentialHosts: Set<String> = emptySet(),
        onRedirect: ((String) -> Unit)? = null,
        trackAsSmartSearch: Boolean = false,
        smartSearchGenerationId: Long = 0L
    ): HttpResponseSnapshot {
        val acceptHeader = if (preferJson) {
            "application/json, text/plain, */*"
        } else {
            "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.8,*/*;q=0.7"
        }
        val isMd = isMangaDexUrl(url)
        val effectiveClient = if (isMd) mangaDexClient else client
        val effectiveUa = if (isMd) mangaDexUserAgent else userAgent

        if (strictPaginationSource == null) {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", effectiveUa)
                .header("Accept", acceptHeader)
                .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
            if (!referer.isNullOrBlank()) {
                val cleanRef = referer.trimEnd('/')
                builder.header("Referer", "$cleanRef/")
                builder.header("Origin", cleanRef)
            }
            if (!isMd) {
                val cookieHeader = cookieProvider(url).trim()
                if (cookieHeader.isNotBlank()) {
                    builder.header("Cookie", cookieHeader)
                }
            }
            val call = effectiveClient.newCall(builder.build())
            if (trackAsSmartSearch && !smartSearchCallRegistry.register(smartSearchGenerationId, call)) {
                runCatching { call.cancel() }
                throw CancellationException("Smart search generation $smartSearchGenerationId dibatalkan")
            }
            return try {
                call.executeInScope { response ->
                    recordMangaDex429IfNeeded(url, response.code, response)
                    val contentType = response.header("Content-Type").orEmpty()
                    val cfMitigated = response.header("cf-mitigated").orEmpty()
                    val totalPages = response.header("X-WP-TotalPages")?.toIntOrNull()
                    val reqId = response.header("X-Request-ID").orEmpty().take(64)
                    val body = response.body?.string().orEmpty()
                    HttpResponseSnapshot(
                        code = response.code,
                        contentType = contentType,
                        body = body,
                        finalUrl = response.request.url.toString(),
                        cfMitigated = cfMitigated,
                        totalPagesHeader = totalPages,
                        requestId = reqId,
                        retryAfter = response.header("Retry-After").orEmpty(),
                        xRateLimitRetryAfter = response.header("X-RateLimit-Retry-After").orEmpty()
                    )
                }
            } finally {
                if (trackAsSmartSearch) smartSearchCallRegistry.unregister(smartSearchGenerationId, call)
            }
        }

        // Strict redirect & credential guard for catalog pagination URLs
        val initialCheck = PaginationUrlValidator.validate(
            rawUrl = url,
            source = strictPaginationSource,
            allowedFetchHosts = allowedFetchHosts
        )
        if (initialCheck is ValidatedPaginationUrl.Rejected) {
            throw SecurityException(initialCheck.reason)
        }
        val noRedirectClient = effectiveClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
        var currentUrl = (initialCheck as ValidatedPaginationUrl.Valid).normalizedUrl
        for (hop in 0..5) {
            val isHopMd = isMangaDexUrl(currentUrl)
            val isTrustedHost = PaginationUrlValidator.isTrustedOriginForCredentials(
                targetUrl = currentUrl,
                source = strictPaginationSource,
                trustedCredentialHosts = trustedCredentialHosts
            )
            val builder = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", if (isHopMd) mangaDexUserAgent else userAgent)
                .header("Accept", acceptHeader)
                .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
            if (isTrustedHost && !referer.isNullOrBlank()) {
                val cleanRef = referer.trimEnd('/')
                builder.header("Referer", "$cleanRef/")
                builder.header("Origin", cleanRef)
            }
            if (isTrustedHost && !isHopMd) {
                val cookieHeader = cookieProvider(currentUrl).trim()
                if (cookieHeader.isNotBlank()) {
                    builder.header("Cookie", cookieHeader)
                }
            }
            val call = noRedirectClient.newCall(builder.build())
            if (trackAsSmartSearch && !smartSearchCallRegistry.register(smartSearchGenerationId, call)) {
                runCatching { call.cancel() }
                throw CancellationException("Smart search generation $smartSearchGenerationId dibatalkan")
            }
            try {
                val snapshot = call.executeInScope { response ->
                    recordMangaDex429IfNeeded(currentUrl, response.code, response)
                    val location = response.header("Location")?.trim().orEmpty()
                    if (response.isRedirect && location.isNotBlank()) {
                        val resolvedRedirect = runCatching { URI(currentUrl).resolve(location).toASCIIString() }.getOrDefault(location)
                        onRedirect?.invoke(resolvedRedirect)
                        val redirectCheck = PaginationUrlValidator.validate(
                            rawUrl = resolvedRedirect,
                            source = strictPaginationSource,
                            allowedFetchHosts = allowedFetchHosts
                        )
                        if (redirectCheck is ValidatedPaginationUrl.Rejected) {
                            throw SecurityException("Redirect ditolak: ${redirectCheck.reason}")
                        }
                        currentUrl = (redirectCheck as ValidatedPaginationUrl.Valid).normalizedUrl
                        null
                    } else {
                        val contentType = response.header("Content-Type").orEmpty()
                        val cfMitigated = response.header("cf-mitigated").orEmpty()
                        val totalPages = response.header("X-WP-TotalPages")?.toIntOrNull()
                        val reqId = response.header("X-Request-ID").orEmpty().take(64)
                        val body = response.body?.string().orEmpty()
                        HttpResponseSnapshot(
                            code = response.code,
                            contentType = contentType,
                            body = body,
                            finalUrl = response.request.url.toString(),
                            cfMitigated = cfMitigated,
                            totalPagesHeader = totalPages,
                            requestId = reqId,
                            retryAfter = response.header("Retry-After").orEmpty(),
                            xRateLimitRetryAfter = response.header("X-RateLimit-Retry-After").orEmpty()
                        )
                    }
                }
                if (snapshot != null) return snapshot
            } finally {
                if (trackAsSmartSearch) smartSearchCallRegistry.unregister(smartSearchGenerationId, call)
            }
        }
        throw SecurityException("Terlalu banyak redirect paginasi")
    }

    private fun executePostEmpty(
        url: String,
        referer: String? = null
    ): HttpResponseSnapshot {
        val builder = Request.Builder()
            .url(url)
            .post(ByteArray(0).toRequestBody(null))
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/json,*/*")
            .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
        if (!referer.isNullOrBlank()) {
            val cleanRef = referer.trimEnd('/')
            builder.header("Referer", "$cleanRef/")
            builder.header("Origin", cleanRef)
        }
        if (!url.contains("mangadex.org", ignoreCase = true)) {
            val cookieHeader = cookieProvider(url).trim()
            if (cookieHeader.isNotBlank()) {
                builder.header("Cookie", cookieHeader)
            }
        }
        return client.newCall(builder.build()).executeInScope { response ->
            val contentType = response.header("Content-Type").orEmpty()
            val cfMitigated = response.header("cf-mitigated").orEmpty()
            val body = response.body?.string().orEmpty()
            HttpResponseSnapshot(
                code = response.code,
                contentType = contentType,
                body = body,
                finalUrl = response.request.url.toString(),
                cfMitigated = cfMitigated
            )
        }
    }

    private fun isCloudflareChallenge(code: Int, body: String, cfMitigated: String = ""): Boolean {
        return classifyHttpResponse(code, body, cfMitigated = cfMitigated).isCloudflareChallenge
    }

    private fun compactSnippet(body: String): String {
        val titleMatch = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(body)
        if (titleMatch != null) {
            val t = cleanSynopsisText(titleMatch.groupValues[1]).take(90)
            if (t.isNotBlank()) return "Title HTML: \"$t\""
        }
        return body.replace(Regex("\\s+"), " ").trim().take(120)
    }

    private val mangaDexGenreUuids = mapOf(
        "action" to "391b0423-d847-456f-aff0-8b0cfc03066b",
        "adventure" to "87cc87cd-a395-47af-b27a-93258283bbc6",
        "comedy" to "4d32cc48-9f00-4cca-9b5a-a839f0764984",
        "drama" to "b9af3a63-f058-46de-a9a0-e0c13906197a",
        "fantasy" to "cdc58593-87dd-415e-bbc0-2ec27bf404cc",
        "horror" to "cdad7e68-1419-41dd-bdce-27753074a640",
        "isekai" to "ace04997-f6bd-436e-b261-779182193d3d",
        "murim" to "799c202e-7daa-44eb-9cf7-8a3c0441531e",
        "mystery" to "ee968100-4191-4968-93d3-f82d72be7e46",
        "psychological" to "3b60b75c-a2d7-4860-ab56-0af36939ce56",
        "romance" to "423e2eae-a7a2-4a8b-ac03-a8351462d71d",
        "sci-fi" to "256c8bd9-4904-4360-bf4f-508a76d67183",
        "slice of life" to "e5301a23-ebd9-49dd-a0cb-2add944c7fe9",
        "sports" to "69964a64-2f90-4d33-beeb-f3ed2875eb4c",
        "supernatural" to "eabc5b4c-6aff-42f3-b657-3e90cbd00b75",
        "thriller" to "07251805-a27e-4d59-b488-f0bfbec15168"
    )

    private val genreAliases = mapOf(
        "action" to listOf("action", "aksi", "battle", "fighting"),
        "adventure" to listOf("adventure", "petualangan"),
        "comedy" to listOf("comedy", "komedi", "humour", "humor"),
        "drama" to listOf("drama", "melodrama"),
        "fantasy" to listOf("fantasy", "fantasi", "magic", "sihir"),
        "horror" to listOf("horror", "horor"),
        "isekai" to listOf("isekai", "reincarnation", "regression", "transmigration", "time travel"),
        "murim" to listOf("murim", "martial arts", "martial art", "wuxia", "xianxia", "cultivation"),
        "mystery" to listOf("mystery", "misteri", "detective"),
        "psychological" to listOf("psychological", "psikologis"),
        "romance" to listOf("romance", "romantis", "romantic", "shoujo", "josei", "love"),
        "sci-fi" to listOf("sci-fi", "scifi", "sci fi", "science fiction", "mecha", "cyberpunk"),
        "slice of life" to listOf("slice of life", "daily life", "school life"),
        "sports" to listOf("sports", "sport", "olahraga"),
        "supernatural" to listOf("supernatural", "demons", "monsters", "vampire", "magic"),
        "thriller" to listOf("thriller", "suspense", "survival")
    )

    private fun matchesTargetGenre(draft: FetchedManhwaDraft, targetGenre: String): Boolean {
        val clean = targetGenre.trim().lowercase()
        if (clean.isBlank() || clean == "semua" || clean == "all") return true
        val needles = genreAliases[clean] ?: listOf(clean)
        if (draft.rawTags.any { tag ->
                val lowerTag = tag.lowercase()
                needles.any { n -> lowerTag == n || lowerTag.contains(n) }
            }
        ) return true
        if (draft.rawTags.isEmpty()) {
            val lowerSyn = draft.synopsis.lowercase()
            return needles.any { n -> lowerSyn.contains(n) }
        }
        return false
    }

    private val chapterUrlRx = Regex(
        """(?:/chapter[/_-]?\d|/ch[/_-]?\d|/chapter(?:/|$|\?|#)|/ep(?:isode)?[/_-]?\d|/read(?:/|$|\?|#)|/\d+(?:\.\d+)?/?$)""",
        RegexOption.IGNORE_CASE
    )
    private val junkChapterTitleRx = Regex(
        """^(?:chapter|ch\.?|chap\.?|ep(?:isode)?\.?|bab)\s*\d+""",
        RegexOption.IGNORE_CASE
    )
    private val relativeTimestampTitleRx = Regex(
        """\b(?:\d+\s*(?:sec(?:ond)?s?|min(?:ute)?s?|hours?|hrs?|days?|weeks?|months?|years?)\s*ago|just\s+now|last\s+(?:week|month|year)|yesterday|new\s+chapter)\b""",
        RegexOption.IGNORE_CASE
    )
    private val junkCoverHintRx = Regex(
        """(?:logo|favicon|avatar|placeholder|spinner|discord|advert|/ads/|banner|promo|icon[-_]?\d*|no[-_]?cover|default[-_]?cover|missing[-_]?cover|cover[-_]?not[-_]?found|no[-_]?image)""",
        RegexOption.IGNORE_CASE
    )
    private val taxonomyUrlRx = Regex(
        """(?:/genres?/|/tags?/|/categor(?:y|ies)/|/authors?/|/artists?/|/themes?/|/types?/|(?:\?|&)genre=|(?:\?|&)tag=)""",
        RegexOption.IGNORE_CASE
    )
    private val commonTaxonomyNames = setOf(
        "magic", "reincarnation", "nobles", "royalty", "aristocracy", "revenge",
        "fantasy", "action", "romance", "drama", "comedy", "adventure", "horror",
        "mystery", "psychological", "sci-fi", "scifi", "slice of life", "sports",
        "supernatural", "thriller", "martial arts", "isekai", "murim", "school life",
        "harem", "ecchi", "seinen", "shounen", "shoujo", "josei", "historical",
        "tragedy", "system", "dungeon", "necromancer", "regression", "overpowered",
        "academy", "monsters", "demons", "villainess", "transmigration", "wuxia",
        "xianxia", "cultivation", "adapted to manhwa", "webtoon", "manhua",
        "one shot", "oneshot", "full color", "official", "long strip", "mature",
        "adult", "smut", "gore", "mecha", "cyberpunk", "military", "music",
        "cooking", "medical", "time travel", "returner", "post-apocalyptic"
    )

    internal fun isValidSeriesDraft(draft: FetchedManhwaDraft): Boolean {
        val title = draft.title.trim()
        if (title.length < 3) return false
        val lowerTitle = title.lowercase()
        if (lowerTitle == "series" || lowerTitle == "comics" ||
            lowerTitle == "home" || lowerTitle == "unknown" ||
            lowerTitle == "untitled" || lowerTitle == "manga" ||
            lowerTitle == "manhwa" || lowerTitle == "read more" ||
            lowerTitle == "view all" || lowerTitle == "see all" ||
            lowerTitle == "login" || lowerTitle == "register" ||
            lowerTitle == "genres" || lowerTitle == "tags" ||
            lowerTitle == "categories" || lowerTitle == "all series" ||
            lowerTitle == "bookmarks" || lowerTitle == "latest updates"
        ) return false
        if (junkChapterTitleRx.containsMatchIn(title)) return false
        if (relativeTimestampTitleRx.containsMatchIn(title)) return false

        val url = draft.sourceUrl.trim()
        if (url.isNotBlank() && (chapterUrlRx.containsMatchIn(url) || taxonomyUrlRx.containsMatchIn(url))) {
            return false
        }

        // Block bare taxonomy/genre labels (e.g. Valirscan scraping genre pills: Magic, Reincarnation, Nobles, Royalty)
        if (draft.coverUrl.isBlank() &&
            draft.totalChapters == 0L &&
            draft.synopsis.isBlank() &&
            draft.author.isBlank() &&
            draft.rawTags.isEmpty() &&
            lowerTitle in commonTaxonomyNames
        ) {
            return false
        }

        return true
    }

    internal fun applySeriesQualityGate(items: List<FetchedManhwaDraft>): Pair<List<FetchedManhwaDraft>, Int> {
        val valid = ArrayList<FetchedManhwaDraft>(items.size)
        var rejected = 0
        for (item in items) {
            if (isValidSeriesDraft(item)) {
                val sanitizedCover = item.coverUrl.trim().takeUnless {
                    it.isNotBlank() && junkCoverHintRx.containsMatchIn(it)
                }.orEmpty()
                valid.add(if (sanitizedCover == item.coverUrl) item else item.copy(coverUrl = sanitizedCover))
            } else {
                rejected++
            }
        }
        return valid to rejected
    }

    private fun withRejectedSuffix(baseMessage: String, rejectedCount: Int): String =
        if (rejectedCount > 0) "$baseMessage · $rejectedCount item sampah/chapter ditolak." else baseMessage

    private fun resolveMediaCoverUrl(rawThumb: String, baseUrl: String): String {
        val unwrapped = MangaRouteParser.unwrapNextImageProxyUrl(rawThumb, baseUrl)
        val trimmed = unwrapped.trim()
        if (trimmed.isBlank() || trimmed.equals("null", ignoreCase = true)) return ""
        if (junkCoverHintRx.containsMatchIn(trimmed)) return ""
        if (baseUrl.contains("valirscans.org", ignoreCase = true) || trimmed.contains("valirscans.org", ignoreCase = true)) {
            if (isValirScanOgCardUrl(trimmed)) return ""
        }
        if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            return trimmed
        }
        if (trimmed.startsWith("//")) return "https:$trimmed"
        val path = trimmed.trimStart('/')
        return when {
            baseUrl.contains("luacomic.org", ignoreCase = true) &&
                (path.startsWith("uploads/") || path.startsWith("series/")) -> "https://media.luacomic.org/$path"
            baseUrl.contains("valirscans.org", ignoreCase = true) &&
                (path.startsWith("uploads/") || path.startsWith("series/")) -> "https://media.valirscans.org/$path"
            baseUrl.contains("vortexscans.org", ignoreCase = true) &&
                (path.startsWith("uploads/") || path.startsWith("series/")) -> "https://storage.vortexscans.org/$path"
            else -> "${baseUrl.trimEnd('/')}/$path"
        }
    }

    private fun extractJsonCoverUrl(obj: JSONObject?, baseUrl: String): String {
        if (obj == null) return ""
        val coverKeys = listOf(
            "thumbnail", "featuredImage", "featured_image",
            "cover", "cover_image", "coverImage", "cover_url", "coverUrl",
            "poster", "image", "img", "thumb"
        )
        for (key in coverKeys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val rawCandidate = when (val v = obj.opt(key)) {
                is String -> v
                is JSONObject -> optCleanString(v, "url")
                    .ifBlank { optCleanString(v, "src") }
                    .ifBlank { optCleanString(v, "path") }
                    .ifBlank { optCleanString(v, "image") }
                    .ifBlank { optCleanString(v, "thumbnail") }
                    .ifBlank { optCleanString(v, "fileName") }
                is JSONArray -> (0 until v.length()).asSequence().mapNotNull { idx ->
                    when (val elem = v.opt(idx)) {
                        is String -> elem.takeIf { it.isNotBlank() }
                        is JSONObject -> optCleanString(elem, "url")
                            .ifBlank { optCleanString(elem, "src") }
                            .takeIf { it.isNotBlank() }
                        else -> null
                    }
                }.firstOrNull().orEmpty()
                else -> ""
            }
            val resolved = resolveMediaCoverUrl(rawCandidate, baseUrl)
            if (resolved.isNotBlank()) return resolved
        }
        return ""
    }

    /**
     * Verifies whether a fetched manhwa draft exposes at least one accessible chapter
     * with real image panels so empty/broken titles are skipped before entering the catalog.
     */
    suspend fun validateDraftHasReadableChapter(
        draft: FetchedManhwaDraft,
        preferredLang: String = "en"
    ): Boolean = withCancellableIo(Dispatchers.IO) {
        val tempId = "probe_${draft.normalizedKey.ifBlank { normalizeTitleKey(draft.title) }.take(24)}"
        val sampleChapters = com.example.core.suspendRunCatching {
            withTimeoutOrNull(5_500L) {
                when {
                    draft.sourceName.contains("mangadex", ignoreCase = true) && draft.externalId.isNotBlank() ->
                        fetchMangaDexChapters(
                            manhwaId = tempId,
                            externalId = draft.externalId,
                            sourceName = draft.sourceName,
                            preferredLanguage = preferredLang,
                            seriesCoverUrl = draft.coverUrl
                        )
                    draft.sourceUrl.startsWith("http", ignoreCase = true) ->
                        fetchGenericWebsiteChapters(
                            manhwaId = tempId,
                            seriesUrl = draft.sourceUrl,
                            sourceName = draft.sourceName,
                            preferredLanguage = preferredLang,
                            seriesCoverUrl = draft.coverUrl,
                            externalId = draft.externalId,
                            expectedTotalChapters = draft.totalChapters
                        )
                    else -> emptyList()
                }
            }
        }.getOrNull().orEmpty()

        val probeChapter = sampleChapters.firstOrNull { it.externalUrl.startsWith("http", ignoreCase = true) }
            ?: sampleChapters.firstOrNull()
            ?: return@withCancellableIo false

        val pages = com.example.core.suspendRunCatching {
            withTimeoutOrNull(5_500L) {
                if (draft.sourceName.contains("mangadex", ignoreCase = true) ||
                    probeChapter.externalUrl.contains("mangadex.org", ignoreCase = true)
                ) {
                    fetchMangaDexChapterPages(probeChapter.id)
                } else {
                    fetchGenericChapterPages(
                        chapterUrl = probeChapter.externalUrl,
                        seriesCoverUrl = draft.coverUrl
                    )
                }
            }
        }.getOrNull().orEmpty()

        pages.any { !it.imageUrl.isNullOrBlank() }
    }

    /**
     * Filters fetched drafts to keep only titles with at least one verified readable chapter.
     * Uses bounded concurrency to stay gentle on scanlation hosts.
     */
    suspend fun filterReadableDrafts(
        drafts: List<FetchedManhwaDraft>,
        preferredLang: String = "en"
    ): Pair<List<FetchedManhwaDraft>, Int> = coroutineScope {
        if (drafts.isEmpty()) return@coroutineScope emptyList<FetchedManhwaDraft>() to 0
        val semaphore = Semaphore(4)
        val checks = drafts.map { draft ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val ok = validateDraftHasReadableChapter(draft, preferredLang)
                    draft to ok
                }
            }
        }.awaitAll()
        val valid = checks.filter { it.second }.map { it.first }
        val skipped = checks.size - valid.size
        valid to skipped
    }

    private suspend fun fetchSourceSafely(
        source: ManhwaSource,
        timeoutMs: Long = 20_000L,
        block: suspend () -> SourceFetchResult
    ): SourceFetchResult {
        return try {
            withTimeoutOrNull(timeoutMs) {
                block()
            } ?: SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Timeout",
                success = false,
                endpointUrl = source.baseUrl,
                finalUrl = source.baseUrl,
                errorDetail = "Timeout > ${timeoutMs / 1000} detik",
                fetchState = SourceFetchState.TIMEOUT,
                failureCategory = FetchFailureCategory.NETWORK_ERROR
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Gagal memuat ${source.name}",
                success = false,
                endpointUrl = source.baseUrl,
                finalUrl = source.baseUrl,
                errorDetail = formatExceptionDetail(e),
                fetchState = SourceFetchState.FAILED,
                failureCategory = FetchFailureCategory.NETWORK_ERROR
            )
        }
    }

    /**
     * Fetches selected sources concurrently (capped at 3 in-flight requests)
     * with supervisorScope isolation so one failing source never cancels others.
     */
    suspend fun fetchSourcesConcurrently(
        sources: List<ManhwaSource>,
        query: String = "",
        preferredLang: String = "en",
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        pageBySourceId: Map<String, Int> = emptyMap()
    ): List<SourceFetchResult> = supervisorScope {
        val semaphore = Semaphore(3)
        sources.map { src ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    fetchSourceSafely(source = src, timeoutMs = 28_000L) {
                        fetchFromSource(
                            source = src,
                            query = query,
                            preferredLang = preferredLang,
                            targetGenre = targetGenre,
                            maxItemsPerSource = maxItemsPerSource,
                            startPage = (pageBySourceId[src.id] ?: 1).coerceAtLeast(1)
                        )
                    }
                }
            }
        }.awaitAll()
    }

    /**
     * Fast, lightweight parallel title search across all given sources (including OFF sources).
     * Isolates every adapter with supervisorScope + fetchSourceSafely so one crash/timeout never
     * cancels healthy sources, and decouples candidate collection (48) from UI display limit (15).
     */
    /**
     * Progressive, network-only parallel title search across all given sources (including OFF sources).
     * Emits each [SourceFetchResult] immediately upon completion so fast sources never wait for slow ones.
     * Enforces [CatalogFallbackPolicy.NETWORK_ONLY] across all adapters to avoid global WebView mutex contention.
     */
    fun searchTitlesAcrossSourcesFlow(
        sources: List<ManhwaSource>,
        query: String,
        expandedQueries: List<String> = emptyList(),
        preferredLang: String = "en",
        limitPerSource: Int = DEFAULT_SEARCH_DISPLAY_LIMIT,
        maxCandidatesPerSource: Int = maxOf(limitPerSource, DEFAULT_SEARCH_MAX_CANDIDATES),
        perSourceTimeoutMs: Long = 7_500L,
        maxConcurrency: Int = 3,
        smartSearchGenerationId: Long = 0L
    ): Flow<SourceFetchResult> = channelFlow {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank() && expandedQueries.isEmpty()) return@channelFlow

        val normOriginal = normalizeTitleKey(cleanQuery)
        val distinctExpanded = expandedQueries
            .map { it.trim() }
            .filter { it.length >= 3 && normalizeTitleKey(it) != normOriginal }
            .distinctBy { normalizeTitleKey(it) }

        val shortCore = distinctExpanded.firstOrNull { it.split(" ").size in 1..3 }
        val origWordCount = cleanQuery.split(Regex("\\s+")).count { it.isNotBlank() }
        val queryQueue = buildList {
            if (origWordCount in 1..3 && cleanQuery.isNotBlank()) {
                add(cleanQuery)
                if (!shortCore.isNullOrBlank()) add(shortCore)
            } else {
                if (!shortCore.isNullOrBlank()) add(shortCore)
                if (cleanQuery.isNotBlank()) add(cleanQuery)
            }
            if (isEmpty() && distinctExpanded.isNotEmpty()) {
                add(distinctExpanded.first())
            }
        }.distinctBy { normalizeTitleKey(it) }.take(2)

        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 6))
        supervisorScope {
            sources.forEach { src ->
                launch(Dispatchers.IO) {
                    val startMs = System.currentTimeMillis()
                    val result = semaphore.withPermit {
                        fetchSourceSafely(source = src, timeoutMs = perSourceTimeoutMs) {
                            val mergedItems = linkedMapOf<String, FetchedManhwaDraft>()
                            var bestSuccess: SourceFetchResult? = null
                            var lastFailure: SourceFetchResult? = null
                            val fetchBudget = maxCandidatesPerSource.coerceAtLeast(DEFAULT_SEARCH_DISPLAY_LIMIT)
                            for (q in queryQueue) {
                                val res = fetchFromSource(
                                    source = src,
                                    query = q,
                                    preferredLang = preferredLang,
                                    targetGenre = "",
                                    maxItemsPerSource = fetchBudget,
                                    lightweightSearch = true,
                                    fallbackPolicy = CatalogFallbackPolicy.NETWORK_ONLY,
                                    smartSearchGenerationId = smartSearchGenerationId
                                )
                                if (res.success) {
                                    if (bestSuccess == null || (bestSuccess.items.isEmpty() && res.items.isNotEmpty())) {
                                        bestSuccess = res
                                    }
                                    res.items.forEach { d ->
                                        val key = "${d.sourceId}|${d.sourceUrl.ifBlank { d.normalizedKey }}".lowercase()
                                        val prev = mergedItems[key]
                                        if (prev == null) {
                                            mergedItems[key] = d
                                        } else {
                                            mergedItems[key] = prev.copy(
                                                coverUrl = prev.coverUrl.ifBlank { d.coverUrl },
                                                coverRefererUrl = prev.coverRefererUrl.ifBlank { d.coverRefererUrl },
                                                synopsis = prev.synopsis.ifBlank { d.synopsis },
                                                totalChapters = maxOf(prev.totalChapters, d.totalChapters),
                                                rawTags = (prev.rawTags + d.rawTags).distinct().take(20),
                                                altTitles = TitleMatchHelper.mergeAltTitles(
                                                    prev.title, prev.altTitles, d.altTitles
                                                )
                                            )
                                        }
                                    }
                                    val hasStrongHit = mergedItems.values.any { d ->
                                        val normTitle = normalizeTitleKey(d.title)
                                        normOriginal.isNotBlank() && (normTitle == normOriginal || normTitle.contains(normOriginal))
                                    }
                                    if (hasStrongHit || mergedItems.size >= fetchBudget) break
                                } else {
                                    lastFailure = res
                                    val shouldStop = res.failureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE ||
                                        res.failureCategory == FetchFailureCategory.RATE_LIMITED_429 ||
                                        res.failureCategory == FetchFailureCategory.ACCESS_DENIED_403 ||
                                        res.failureCategory == FetchFailureCategory.PAYWALLED ||
                                        res.failureCategory == FetchFailureCategory.PARSER_FAILURE ||
                                        res.fetchState == SourceFetchState.TIMEOUT ||
                                        res.httpCode == 403 ||
                                        res.httpCode == 429
                                    val lowerErr = res.errorDetail.lowercase()
                                    if (shouldStop || lowerErr.contains("timeout") || lowerErr.contains("dns") || lowerErr.contains("ssl")) {
                                        break
                                    }
                                }
                            }
                            if (bestSuccess != null) {
                                val list = mergedItems.values.toList()
                                bestSuccess.copy(
                                    items = list,
                                    fetchState = if (list.isEmpty()) SourceFetchState.EMPTY else SourceFetchState.SUCCESS,
                                    failureCategory = FetchFailureCategory.NONE,
                                    statusMessage = if (list.isEmpty()) "0 hasil cocok." else "Ditemukan ${list.size} kandidat.",
                                    responseOutcome = if (list.isEmpty()) CatalogResponseOutcome.RECOGNIZED_EMPTY else CatalogResponseOutcome.PARSED_WITH_ITEMS
                                )
                            } else {
                                lastFailure ?: SourceFetchResult(
                                    sourceId = src.id,
                                    sourceName = src.name,
                                    items = emptyList(),
                                    statusMessage = "Tidak ada hasil di ${src.name}.",
                                    success = false,
                                    endpointUrl = src.baseUrl,
                                    fetchState = SourceFetchState.FAILED,
                                    failureCategory = FetchFailureCategory.NETWORK_ERROR,
                                    responseOutcome = CatalogResponseOutcome.HTTP_ERROR
                                )
                            }
                        }
                    }.copy(durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L))
                    send(result)
                }
            }
        }
    }

    suspend fun searchTitlesAcrossSources(
        sources: List<ManhwaSource>,
        query: String,
        expandedQueries: List<String> = emptyList(),
        preferredLang: String = "en",
        limitPerSource: Int = DEFAULT_SEARCH_DISPLAY_LIMIT,
        maxCandidatesPerSource: Int = maxOf(limitPerSource, DEFAULT_SEARCH_MAX_CANDIDATES)
    ): List<SourceFetchResult> {
        val collected = mutableListOf<SourceFetchResult>()
        searchTitlesAcrossSourcesFlow(
            sources = sources,
            query = query,
            expandedQueries = expandedQueries,
            preferredLang = preferredLang,
            limitPerSource = limitPerSource,
            maxCandidatesPerSource = maxCandidatesPerSource
        ).collect { collected.add(it) }
        return collected
    }

    private data class JsonPaginationInfo(
        val currentPage: Int = 0,
        val lastPage: Int = 0,
        val hasMore: Boolean? = null,
        val nextPageUrlRaw: String = "",
        val nextCursorToken: String = ""
    )

    private fun extractJsonPaginationInfo(trimmedJson: String): JsonPaginationInfo {
        if (!trimmedJson.startsWith("{")) return JsonPaginationInfo()
        return runCatching {
            val root = JSONObject(trimmedJson)
            val meta = root.optJSONObject("meta")
                ?: root.optJSONObject("pagination")
                ?: root.optJSONObject("links")
                ?: root
            val currentPage = listOf(
                meta.optInt("current_page", 0),
                meta.optInt("currentPage", 0),
                meta.optInt("page", 0),
                root.optInt("current_page", 0),
                root.optInt("currentPage", 0),
                root.optInt("page", 0)
            ).firstOrNull { it > 0 } ?: 0
            val lastPage = listOf(
                meta.optInt("last_page", 0),
                meta.optInt("lastPage", 0),
                meta.optInt("total_pages", 0),
                meta.optInt("totalPages", 0),
                root.optInt("last_page", 0),
                root.optInt("lastPage", 0),
                root.optInt("total_pages", 0),
                root.optInt("totalPages", 0)
            ).firstOrNull { it > 0 } ?: 0
            val hasMore: Boolean? = listOf("has_more", "hasMore", "has_next", "hasNext", "hasNextPage", "has_next_page")
                .firstNotNullOfOrNull { k ->
                    when {
                        meta.has(k) && !meta.isNull(k) -> meta.optBoolean(k)
                        root.has(k) && !root.isNull(k) -> root.optBoolean(k)
                        else -> null
                    }
                }
            val nextUrlRaw = listOf("next_page_url", "nextPageUrl", "next")
                .firstNotNullOfOrNull { k ->
                    val v = optCleanString(meta, k).ifBlank { optCleanString(root, k) }
                    v.takeIf { it.startsWith("http", true) || it.startsWith("/") }
                }.orEmpty()
            val nextToken = listOf("next_cursor", "nextCursor", "cursor")
                .firstNotNullOfOrNull { k ->
                    optCleanString(meta, k).ifBlank { optCleanString(root, k) }.takeIf { it.isNotBlank() }
                }.orEmpty()
            JsonPaginationInfo(
                currentPage = currentPage,
                lastPage = lastPage,
                hasMore = hasMore,
                nextPageUrlRaw = nextUrlRaw,
                nextCursorToken = nextToken
            )
        }.getOrDefault(JsonPaginationInfo())
    }

    private fun resolveNextCursorFromJsonMeta(
        info: JsonPaginationInfo,
        currentPage: Int,
        source: ManhwaSource
    ): Pair<FetchCursor?, String?> {
        if (info.hasMore == false || (info.lastPage > 0 && currentPage >= info.lastPage)) {
            return null to null
        }
        if (info.nextPageUrlRaw.isNotBlank()) {
            return when (val check = PaginationUrlValidator.validate(info.nextPageUrlRaw, source)) {
                is ValidatedPaginationUrl.Valid -> FetchCursor.NextUrl(check.normalizedUrl) to null
                is ValidatedPaginationUrl.Rejected -> null to check.reason
            }
        }
        if (info.nextCursorToken.isNotBlank()) {
            return FetchCursor.CursorToken(info.nextCursorToken) to null
        }
        return FetchCursor.PageNumber(currentPage + 1) to null
    }

    private fun computeCatalogFingerprint(rawDrafts: List<FetchedManhwaDraft>): String? {
        if (rawDrafts.isEmpty()) return null
        val keys = rawDrafts.map { d ->
            d.externalId.ifBlank { d.sourceUrl.ifBlank { d.normalizedKey } }
        }
        return CatalogPageResult.computeFingerprint(keys)
    }

    /**
     * Strict ONE-LOGICAL-PAGE catalog fetch contract delegated to [SiteCatalogHandlerRegistry]
     * by `sourceId`. Every attempt inside the fallback ladder is sanitized via [FetchDiagnosticSanitizer].
     */
    suspend fun fetchCatalogPage(
        source: ManhwaSource,
        cursor: FetchCursor? = null,
        query: String = "",
        preferredLang: String = "en",
        targetGenre: String = "",
        maxItemsHint: Int = DEFAULT_WAVE_CAPACITY,
        lightweightSearch: Boolean = false,
        logicalPageIndex: Int = cursor?.approxPageNumber()?.coerceAtLeast(1) ?: 1,
        previousFingerprints: List<String> = emptyList(),
        remainingAttemptBudget: Int = SiteCatalogHandlerRegistry.MAX_ATTEMPTS_PER_LOGICAL_PAGE,
        fallbackPolicy: CatalogFallbackPolicy = CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW,
        smartSearchGenerationId: Long = 0L
    ): CatalogPageResult = withCancellableIo(Dispatchers.IO) {
        val handler = SiteCatalogHandlerRegistry.handlerFor(source)
        val request = CatalogPageRequest(
            source = source,
            cursor = cursor,
            logicalPageIndex = logicalPageIndex.coerceAtLeast(1),
            previousFingerprints = previousFingerprints,
            query = query,
            preferredLang = preferredLang,
            targetGenre = targetGenre,
            maxItemsHint = maxItemsHint,
            lightweightSearch = lightweightSearch,
            remainingAttemptBudget = remainingAttemptBudget.coerceAtLeast(0),
            fallbackPolicy = fallbackPolicy,
            smartSearchGenerationId = smartSearchGenerationId
        )
        if (cursor is FetchCursor.NextUrl) {
            val allowFetch = if (handler.allowedFetchHosts.isNotEmpty()) {
                effectiveHostAllowlist(handler.allowedFetchHosts, source)
            } else {
                emptySet()
            }
            val check = PaginationUrlValidator.validate(cursor.url, source, allowedFetchHosts = allowFetch)
            if (check is ValidatedPaginationUrl.Rejected) {
                val sanitizedAttempt = FetchDiagnosticSanitizer.sanitizeAttempt(
                    FetchAttemptDiagnostic(
                        strategyName = "validate_next_url",
                        requestedUrl = cursor.url,
                        verifierDecision = "URL_REJECTED",
                        reason = check.reason,
                        logicalPageIndex = request.logicalPageIndex
                    )
                )
                return@withCancellableIo CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    nextCursor = null,
                    rawItemCount = 0,
                    status = PageStatus.CURSOR_INVALID,
                    errorMessage = check.reason,
                    errorDetail = check.reason,
                    currentCursorLabel = cursor.displayPageLabel(),
                    attempts = listOf(sanitizedAttempt),
                    logicalPageIndex = request.logicalPageIndex
                )
            }
        }
        handler.fetchPage(this@MultiSourceFetcher, request)
    }

    internal suspend fun fetchGenericCatalogPage(request: CatalogPageRequest): CatalogPageResult {
        val source = request.source
        val isMangaDex = source.adapter() == AdapterType.MANGADEX ||
            source.baseUrl.contains("mangadex.org", ignoreCase = true)
        return when {
            isMangaDex -> fetchMangaDexCatalogPage(request, effectiveHostAllowlist(setOf("api.mangadex.org"), source))
            source.adapter() == AdapterType.HEAN_CMS -> fetchHeanCmsPage(source, request.cursor, request.query, request.targetGenre, request.maxItemsHint, request.lightweightSearch, request.fallbackPolicy, request.smartSearchGenerationId)
            source.adapter() == AdapterType.IKEN_CMS -> fetchIkenCmsPage(source, request.cursor, request.query, request.targetGenre, request.maxItemsHint, request.lightweightSearch, request.fallbackPolicy, request.smartSearchGenerationId)
            source.adapter() == AdapterType.ASURA_NEXT -> fetchAsuraNextPage(source, request.cursor, request.query, request.targetGenre, request.maxItemsHint, request.lightweightSearch, request.fallbackPolicy, request.smartSearchGenerationId)
            source.adapter() == AdapterType.AUTO_GENERAL -> fetchGeneralWebsitePage(source, request.cursor, request.query, request.targetGenre, request.maxItemsHint, request.lightweightSearch, request.fallbackPolicy, request.smartSearchGenerationId)
            source.adapter() == AdapterType.MADARA -> fetchMadaraPage(source, request.cursor, request.query, request.targetGenre, request.maxItemsHint)
            source.adapter() == AdapterType.CUSTOM_JSON -> CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                nextCursor = null,
                rawItemCount = 0,
                status = PageStatus.UNSUPPORTED,
                errorMessage = "JSON kustom tidak mendukung paginasi halaman.",
                currentCursorLabel = "Tidak didukung",
                logicalPageIndex = request.logicalPageIndex
            )
            else -> CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                nextCursor = null,
                rawItemCount = 0,
                status = PageStatus.UNSUPPORTED,
                errorMessage = "Sumber manual tidak memiliki katalog otomatis.",
                currentCursorLabel = "Manual",
                logicalPageIndex = request.logicalPageIndex
            )
        }
    }

    private fun extractRecognizedCatalogArraySize(root: JSONObject): Int? {
        val candidateKeys = listOf("posts", "data", "results", "items", "series", "comics", "manga")
        for (key in candidateKeys) {
            val arr = root.optJSONArray(key)
            if (arr != null) return arr.length()
        }
        return null
    }

    private fun extractAsuraSeriesApiDrafts(trimmed: String, source: ManhwaSource, apiBase: String): List<FetchedManhwaDraft> {
        val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
        val dataArr = root.optJSONArray("data") ?: return emptyList()
        val rawDrafts = mutableListOf<FetchedManhwaDraft>()
        for (i in 0 until dataArr.length()) {
            val obj = dataArr.optJSONObject(i) ?: continue
            val rawSlug = optCleanString(obj, "slug").trim().trim('/')
            val title = optCleanString(obj, "title")
            if (rawSlug.isBlank() || title.isBlank()) continue
            val coverUrl = resolveMediaCoverUrl(
                optCleanString(obj, "cover_url")
                    .ifBlank { optCleanString(obj, "cover") }
                    .ifBlank { optCleanString(obj, "thumbnail") }
                    .ifBlank { optCleanString(obj, "featured_image") }
                    .ifBlank { optCleanString(obj, "poster") }
                    .ifBlank { optCleanString(obj, "thumb") },
                apiBase
            )
            val seriesType = optCleanString(obj, "type").lowercase()
            val desc = cleanSynopsisText(optCleanString(obj, "description").ifBlank { optCleanString(obj, "synopsis") }).take(1600)
            val tags = buildList {
                val gArr = obj.optJSONArray("genres") ?: obj.optJSONArray("tags") ?: JSONArray()
                for (g in 0 until gArr.length()) {
                    val elem = gArr.opt(g)
                    val label = when (elem) {
                        is JSONObject -> optCleanString(elem, "name")
                        is String -> elem.trim()
                        else -> ""
                    }
                    if (label.isNotBlank()) add(label)
                }
            }
            val seriesUrl = "$apiBase/comics/$rawSlug"
            if (isNovelEntry(title, seriesUrl, tags, seriesType, extraContext = desc)) continue
            val chapCount = obj.optLong("chapter_count", obj.optLong("chapterCount", 0L)).coerceAtLeast(0L)
            val status = ManhwaStatus.parseFromText(optCleanString(obj, "status"))
            val updatedMs = normalizeEpochMillis(
                parseIsoTimestamp(optCleanString(obj, "updated_at").ifBlank { optCleanString(obj, "latest_chapter_at") })
            ).takeIf { it > 0L } ?: System.currentTimeMillis()
            val latestLabel = if (chapCount > 0L) "Bab $chapCount" else ""
            rawDrafts.add(
                FetchedManhwaDraft(
                    externalId = rawSlug,
                    title = title,
                    normalizedKey = normalizeTitleKey(title),
                    synopsis = desc,
                    coverUrl = coverUrl,
                    coverRefererUrl = "$apiBase/",
                    author = optCleanString(obj, "author"),
                    status = status,
                    rating = obj.optDouble("rating", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    totalChapters = chapCount,
                    rawTags = tags.take(20),
                    sourceId = source.id,
                    sourceName = source.name,
                    sourceUrl = seriesUrl,
                    lastUpdatedMillis = updatedMs,
                    latestChapterLabel = latestLabel,
                    recentChaptersSummary = if (latestLabel.isNotBlank()) "$latestLabel::$updatedMs" else ""
                )
            )
        }
        return rawDrafts
    }

    internal suspend fun executeStrategyLadder(
        request: CatalogPageRequest,
        allowedFetchHosts: Set<String>,
        trustedCredentialHosts: Set<String>,
        strategies: List<CatalogStrategy>,
        allowBoundedWebViewFallback: Boolean = false
    ): CatalogPageResult {
        val source = request.source
        val cleanBase = normalizeBaseUrl(source.baseUrl)
        if (request.cursor is FetchCursor.NextUrl) {
            val cursorCheck = PaginationUrlValidator.validate(request.cursor.url, source, allowedFetchHosts)
            if (cursorCheck is ValidatedPaginationUrl.Rejected) {
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    nextCursor = null,
                    rawItemCount = 0,
                    status = PageStatus.CURSOR_INVALID,
                    errorMessage = cursorCheck.reason,
                    errorDetail = cursorCheck.reason,
                    currentCursorLabel = "Hal. ${request.logicalPageIndex}",
                    attempts = listOf(
                        FetchDiagnosticSanitizer.sanitizeAttempt(
                            FetchAttemptDiagnostic(
                                strategyName = "${source.id}_next_url_guard",
                                requestedUrl = request.cursor.url,
                                verifierDecision = "CURSOR_INVALID",
                                reason = cursorCheck.reason,
                                logicalPageIndex = request.logicalPageIndex
                            )
                        )
                    ),
                    logicalPageIndex = request.logicalPageIndex
                )
            }
        }
        val attempts = mutableListOf<FetchAttemptDiagnostic>()
        val anomalyNotes = mutableListOf<String>()
        var lastCode = 0
        var lastUrl = cleanBase
        var lastContentType = ""
        var lastSnippet = ""
        var lastFailureCategory = FetchFailureCategory.NONE
        var totalRejectedJunk = 0
        var sawStale = false
        var sawUnrecognizedSchema = false
        var sawMalformedJson = false
        var sawHtmlEmpty = false
        var sawHtmlParserFailure = false
        var blockedOrRateLimited = false

        val notFoundPaths = mutableSetOf<String>()
        var httpDurationNs = 0L
        var parseDurationNs = 0L
        var qualityGateDurationNs = 0L
        var attemptsBudgetLeft = minOf(
            SiteCatalogHandlerRegistry.MAX_ATTEMPTS_PER_LOGICAL_PAGE,
            request.remainingAttemptBudget.coerceAtLeast(0)
        )

        for (strategy in strategies) {
            if (attempts.size >= attemptsBudgetLeft) break
            val validation = PaginationUrlValidator.validate(strategy.url, source, allowedFetchHosts)
            if (validation is ValidatedPaginationUrl.Rejected) {
                attempts.add(
                    FetchDiagnosticSanitizer.sanitizeAttempt(
                        FetchAttemptDiagnostic(
                            strategyName = strategy.name,
                            requestedUrl = strategy.url,
                            verifierDecision = "URL_REJECTED",
                            reason = validation.reason,
                            logicalPageIndex = request.logicalPageIndex
                        )
                    )
                )
                continue
            }
            val validUrl = (validation as ValidatedPaginationUrl.Valid).normalizedUrl
            val pathKey = runCatching {
                val u = URI(validUrl)
                "${u.host?.lowercase().orEmpty()}|${u.rawPath.orEmpty()}"
            }.getOrDefault("")
            if (pathKey.isNotBlank() && pathKey in notFoundPaths) {
                continue
            }

            val startNs = System.nanoTime()
            val httpStartNs = startNs
            var redirectSeen = ""
            try {
                val resp = executeGet(
                    url = validUrl,
                    preferJson = strategy.isJson,
                    referer = strategy.referer,
                    strictPaginationSource = source,
                    allowedFetchHosts = allowedFetchHosts,
                    trustedCredentialHosts = trustedCredentialHosts,
                    onRedirect = { redirectSeen = it },
                    trackAsSmartSearch = request.query.isNotBlank(),
                    smartSearchGenerationId = request.smartSearchGenerationId
                )
                val httpCallNs = (System.nanoTime() - httpStartNs).coerceAtLeast(0L)
                httpDurationNs += httpCallNs
                val duration = (httpCallNs / 1_000_000L).coerceAtLeast(0L)
                val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                lastCode = resp.code
                lastUrl = resp.finalUrl
                lastContentType = resp.contentType
                lastSnippet = cls.snippet

                if (cls.isCloudflareChallenge || cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429) {
                    val cat = if (cls.isCloudflareChallenge) {
                        FetchFailureCategory.CLOUDFLARE_CHALLENGE
                    } else {
                        FetchFailureCategory.RATE_LIMITED_429
                    }
                    lastFailureCategory = cat
                    blockedOrRateLimited = true
                    attempts.add(
                        FetchDiagnosticSanitizer.sanitizeAttempt(
                            FetchAttemptDiagnostic(
                                strategyName = strategy.name,
                                requestedUrl = validUrl,
                                finalUrl = resp.finalUrl,
                                redirectUrl = redirectSeen,
                                httpCode = resp.code,
                                contentType = resp.contentType,
                                failureCategory = cat,
                                verifierDecision = "STOP_BLOCKED",
                                reason = if (cat == FetchFailureCategory.RATE_LIMITED_429) "HTTP 429 rate limit" else "Tantangan Cloudflare/anti-bot",
                                responseSnippet = cls.snippet,
                                durationMs = duration,
                                logicalPageIndex = request.logicalPageIndex
                            )
                        )
                    )
                    // NEVER continue fallbacks or invoke WebView on 429 or Cloudflare challenge
                    break
                }

                if (resp.code !in 200..299) {
                    if (resp.code == 404 && pathKey.isNotBlank()) {
                        notFoundPaths.add(pathKey)
                    }
                    lastFailureCategory = cls.failureCategory.takeIf { it != FetchFailureCategory.NONE }
                        ?: FetchFailureCategory.NETWORK_ERROR
                    attempts.add(
                        FetchDiagnosticSanitizer.sanitizeAttempt(
                            FetchAttemptDiagnostic(
                                strategyName = strategy.name,
                                requestedUrl = validUrl,
                                finalUrl = resp.finalUrl,
                                redirectUrl = redirectSeen,
                                httpCode = resp.code,
                                contentType = resp.contentType,
                                failureCategory = lastFailureCategory,
                                verifierDecision = "HTTP_ERROR",
                                reason = "HTTP ${resp.code}",
                                responseSnippet = cls.snippet,
                                durationMs = duration,
                                logicalPageIndex = request.logicalPageIndex
                            )
                        )
                    )
                    continue
                }

                val trimmed = resp.body.trimStart()
                if (strategy.isJson) {
                    val schemaCls = PageAdvanceVerifier.classifyHttp200JsonBody(
                        trimmed,
                        ::extractRecognizedCatalogArraySize
                    )
                    when (schemaCls) {
                        Http200SchemaClassification.MALFORMED_JSON -> {
                            sawMalformedJson = true
                            attempts.add(
                                FetchDiagnosticSanitizer.sanitizeAttempt(
                                    FetchAttemptDiagnostic(
                                        strategyName = strategy.name,
                                        requestedUrl = validUrl,
                                        finalUrl = resp.finalUrl,
                                        redirectUrl = redirectSeen,
                                        httpCode = resp.code,
                                        contentType = resp.contentType,
                                        verifierDecision = "MALFORMED_JSON",
                                        reason = "Respons JSON rusak atau terpotong",
                                        responseSnippet = cls.snippet,
                                        durationMs = duration,
                                        logicalPageIndex = request.logicalPageIndex
                                    )
                                )
                            )
                            continue
                        }
                        Http200SchemaClassification.UNRECOGNIZED_SCHEMA -> {
                            sawUnrecognizedSchema = true
                            attempts.add(
                                FetchDiagnosticSanitizer.sanitizeAttempt(
                                    FetchAttemptDiagnostic(
                                        strategyName = strategy.name,
                                        requestedUrl = validUrl,
                                        finalUrl = resp.finalUrl,
                                        redirectUrl = redirectSeen,
                                        httpCode = resp.code,
                                        contentType = resp.contentType,
                                        verifierDecision = "SCHEMA_UNRECOGNIZED",
                                        reason = "Struktur JSON valid tetapi skema katalog tidak dikenali",
                                        responseSnippet = cls.snippet,
                                        durationMs = duration,
                                        logicalPageIndex = request.logicalPageIndex
                                    )
                                )
                            )
                            continue
                        }
                        Http200SchemaClassification.RECOGNIZED_EMPTY -> {
                            attempts.add(
                                FetchDiagnosticSanitizer.sanitizeAttempt(
                                    FetchAttemptDiagnostic(
                                        strategyName = strategy.name,
                                        requestedUrl = validUrl,
                                        finalUrl = resp.finalUrl,
                                        redirectUrl = redirectSeen,
                                        httpCode = resp.code,
                                        contentType = resp.contentType,
                                        itemCount = 0,
                                        verifierDecision = "EXHAUSTED_EMPTY",
                                        reason = "Array katalog dikenali dan kosong",
                                        durationMs = duration,
                                        logicalPageIndex = request.logicalPageIndex
                                    )
                                )
                            )
                            return CatalogPageResult(
                                sourceId = source.id,
                                sourceName = source.name,
                                items = emptyList(),
                                nextCursor = null,
                                rawItemCount = 0,
                                status = PageStatus.EXHAUSTED,
                                httpCode = resp.code,
                                endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                                finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                                contentType = resp.contentType,
                                responseSnippet = FetchDiagnosticSanitizer.sanitizeText(cls.snippet),
                                rejectedJunkCount = totalRejectedJunk,
                                attempts = attempts,
                                logicalPageIndex = request.logicalPageIndex,
                                verifierDecision = "EXHAUSTED_EMPTY",
                                httpDurationMs = (httpDurationNs / 1_000_000L).coerceAtLeast(0L),
                                parsingDurationMs = (parseDurationNs / 1_000_000L).coerceAtLeast(0L),
                                qualityGateDurationMs = (qualityGateDurationNs / 1_000_000L).coerceAtLeast(0L)
                            )
                        }
                        Http200SchemaClassification.RECOGNIZED_WITH_ITEMS -> {
                            val parseStartNs = System.nanoTime()
                            val rawDrafts = if (strategy.isAsuraApiSeries) {
                                extractAsuraSeriesApiDrafts(trimmed, source, strategy.referer.ifBlank { cleanBase })
                            } else {
                                extractJsonCatalog(trimmed, source, cleanBase)
                                    .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                            }
                            parseDurationNs += (System.nanoTime() - parseStartNs).coerceAtLeast(0L)
                            if (rawDrafts.isEmpty()) {
                                // Array had elements but none parsed into valid series (schema shift or all novels)
                                sawUnrecognizedSchema = true
                                attempts.add(
                                    FetchDiagnosticSanitizer.sanitizeAttempt(
                                        FetchAttemptDiagnostic(
                                            strategyName = strategy.name,
                                            requestedUrl = validUrl,
                                            finalUrl = resp.finalUrl,
                                            redirectUrl = redirectSeen,
                                            httpCode = resp.code,
                                            contentType = resp.contentType,
                                            itemCount = 0,
                                            verifierDecision = "SCHEMA_UNRECOGNIZED",
                                            reason = "Entri array tidak cocok parser seri",
                                            responseSnippet = cls.snippet,
                                            durationMs = duration,
                                            logicalPageIndex = request.logicalPageIndex
                                        )
                                    )
                                )
                                continue
                            }
                            val gateStartNs = System.nanoTime()
                            val (validDrafts, rejectedNow) = applySeriesQualityGate(rawDrafts)
                            qualityGateDurationNs += (System.nanoTime() - gateStartNs).coerceAtLeast(0L)
                            totalRejectedJunk += rejectedNow
                            val filtered = filterCatalogDrafts(validDrafts, request.query, request.targetGenre, request.lightweightSearch)
                            if (request.lightweightSearch && request.query.isNotBlank() && filtered.isEmpty()) {
                                attempts.add(
                                    FetchDiagnosticSanitizer.sanitizeAttempt(
                                        FetchAttemptDiagnostic(
                                            strategyName = strategy.name,
                                            requestedUrl = validUrl,
                                            finalUrl = resp.finalUrl,
                                            httpCode = resp.code,
                                            itemCount = 0,
                                            rawItemCount = rawDrafts.size,
                                            validItemCount = validDrafts.size,
                                            rejectedJunkCount = rejectedNow,
                                            verifierDecision = "NO_QUERY_MATCH",
                                            reason = "Tidak cocok kata kunci",
                                            durationMs = duration,
                                            logicalPageIndex = request.logicalPageIndex
                                        )
                                    )
                                )
                                continue
                            }
                            val meta = extractJsonPaginationInfo(trimmed)
                            val reportedCur = meta.currentPage.takeIf { it > 0 }
                            val reportedLast = meta.lastPage.takeIf { it > 0 }
                            val isExplicitEnd = meta.hasMore == false ||
                                (reportedLast != null && request.logicalPageIndex >= reportedLast)

                            // Compute continuation cursor strictly from strategy that succeeded (NEVER anomalous meta.currentPage)
                            val strategyNextCursor = if (isExplicitEnd) {
                                null
                            } else {
                                PageAdvanceVerifier.computeStrategyNextCursor(
                                    usedCursor = strategy.usedCursor,
                                    actualReturnedCount = rawDrafts.size,
                                    serverNextUrl = meta.nextPageUrlRaw.takeIf { it.isNotBlank() },
                                    serverNextToken = meta.nextCursorToken.takeIf { it.isNotBlank() },
                                    source = source,
                                    allowedFetchHosts = allowedFetchHosts
                                )
                            }

                            val eval = PageAdvanceVerifier.evaluate(
                                requestedPageIndex = request.logicalPageIndex,
                                reportedCurrentPage = reportedCur,
                                items = rawDrafts,
                                previousFingerprints = request.previousFingerprints,
                                hasValidNextCursor = strategyNextCursor != null,
                                isExplicitEndOfCatalog = isExplicitEnd
                            )
                            attempts.add(
                                FetchDiagnosticSanitizer.sanitizeAttempt(
                                    FetchAttemptDiagnostic(
                                        strategyName = strategy.name,
                                        requestedUrl = validUrl,
                                        finalUrl = resp.finalUrl,
                                        redirectUrl = redirectSeen,
                                        httpCode = resp.code,
                                        contentType = resp.contentType,
                                        itemCount = rawDrafts.size,
                                        rawItemCount = rawDrafts.size,
                                        validItemCount = validDrafts.size,
                                        rejectedJunkCount = rejectedNow,
                                        reportedCurrentPage = reportedCur,
                                        reportedTotalPages = reportedLast,
                                        pageFingerprint = eval.pageFingerprint.orEmpty(),
                                        verifierDecision = eval.decision.name,
                                        reason = eval.reason,
                                        responseSnippet = cls.snippet,
                                        durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                                        logicalPageIndex = request.logicalPageIndex
                                    )
                                )
                            )
                            if (eval.decision == PageAdvanceDecision.STALE) {
                                sawStale = true
                                continue
                            }
                            if (eval.decision == PageAdvanceDecision.ANOMALY_ADVANCED && eval.anomalyNote.isNotBlank()) {
                                anomalyNotes.add(eval.anomalyNote)
                            }
                            val finalStatus = if (isExplicitEnd || strategyNextCursor == null) {
                                PageStatus.EXHAUSTED
                            } else {
                                PageStatus.HAS_NEXT
                            }
                            return CatalogPageResult(
                                sourceId = source.id,
                                sourceName = source.name,
                                items = filtered,
                                nextCursor = strategyNextCursor,
                                rawItemCount = rawDrafts.size,
                                pageFingerprint = eval.pageFingerprint,
                                status = finalStatus,
                                currentCursorLabel = strategy.usedCursor.displayPageLabel(),
                                httpCode = resp.code,
                                endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                                finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                                contentType = resp.contentType,
                                responseSnippet = FetchDiagnosticSanitizer.sanitizeText(cls.snippet),
                                rejectedJunkCount = totalRejectedJunk,
                                reportedCurrentPage = reportedCur,
                                reportedTotalPages = reportedLast,
                                attempts = attempts,
                                anomalyNotes = anomalyNotes,
                                verifierDecision = eval.decision.name,
                                logicalPageIndex = request.logicalPageIndex,
                                httpDurationMs = (httpDurationNs / 1_000_000L).coerceAtLeast(0L),
                                parsingDurationMs = (parseDurationNs / 1_000_000L).coerceAtLeast(0L),
                                qualityGateDurationMs = (qualityGateDurationNs / 1_000_000L).coerceAtLeast(0L)
                            )
                        }
                    }
                } else {
                    // HTML fallback strategy using shared extractDraftsFromHtmlPayload helper
                    val parseHtmlStartNs = System.nanoTime()
                    val (drafts, rejectedNow) = extractDraftsFromHtmlPayload(resp.body, source, strategy.referer.ifBlank { cleanBase })
                    parseDurationNs += (System.nanoTime() - parseHtmlStartNs).coerceAtLeast(0L)
                    totalRejectedJunk += rejectedNow
                    if (drafts.isEmpty()) {
                        val isBodyBlank = resp.body.isBlank()
                        val recognizedEmpty = !isBodyBlank && hasExplicitEmptyCatalogMarker(resp.body)
                        if (recognizedEmpty) {
                            return CatalogPageResult(
                                sourceId = source.id,
                                sourceName = source.name,
                                items = emptyList(),
                                nextCursor = null,
                                rawItemCount = 0,
                                status = PageStatus.EXHAUSTED,
                                httpCode = resp.code,
                                endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                                finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                                contentType = resp.contentType,
                                rejectedJunkCount = totalRejectedJunk,
                                attempts = attempts,
                                logicalPageIndex = request.logicalPageIndex,
                                schemaRecognized = true,
                                httpDurationMs = (httpDurationNs / 1_000_000L).coerceAtLeast(0L),
                                parsingDurationMs = (parseDurationNs / 1_000_000L).coerceAtLeast(0L),
                                qualityGateDurationMs = (qualityGateDurationNs / 1_000_000L).coerceAtLeast(0L),
                                responseOutcome = CatalogResponseOutcome.RECOGNIZED_EMPTY
                            )
                        }
                        if (isBodyBlank) {
                            sawHtmlEmpty = true
                        } else {
                            sawHtmlParserFailure = true
                        }
                        attempts.add(
                            FetchDiagnosticSanitizer.sanitizeAttempt(
                                FetchAttemptDiagnostic(
                                    strategyName = strategy.name,
                                    requestedUrl = validUrl,
                                    finalUrl = resp.finalUrl,
                                    httpCode = resp.code,
                                    contentType = resp.contentType,
                                    itemCount = 0,
                                    verifierDecision = if (isBodyBlank) "HTML_EMPTY" else "SCHEMA_UNRECOGNIZED",
                                    reason = if (isBodyBlank) {
                                        "Halaman HTML kosong diterima (HTTP ${resp.code})"
                                    } else {
                                        "Struktur HTML diterima (HTTP ${resp.code}), tetapi daftar seri tidak dikenali"
                                    },
                                    responseSnippet = cls.snippet,
                                    durationMs = duration,
                                    logicalPageIndex = request.logicalPageIndex
                                )
                            )
                        )
                        continue
                    }
                    val eval = PageAdvanceVerifier.evaluate(
                        requestedPageIndex = request.logicalPageIndex,
                        reportedCurrentPage = null,
                        items = drafts,
                        previousFingerprints = request.previousFingerprints,
                        hasValidNextCursor = true
                    )
                    val nextC = PageAdvanceVerifier.computeStrategyNextCursor(
                        usedCursor = strategy.usedCursor,
                        actualReturnedCount = drafts.size,
                        source = source,
                        allowedFetchHosts = allowedFetchHosts
                    )
                    attempts.add(
                        FetchDiagnosticSanitizer.sanitizeAttempt(
                            FetchAttemptDiagnostic(
                                strategyName = strategy.name,
                                requestedUrl = validUrl,
                                finalUrl = resp.finalUrl,
                                redirectUrl = redirectSeen,
                                httpCode = resp.code,
                                contentType = resp.contentType,
                                itemCount = drafts.size,
                                rawItemCount = drafts.size + rejectedNow,
                                validItemCount = drafts.size,
                                rejectedJunkCount = rejectedNow,
                                pageFingerprint = eval.pageFingerprint.orEmpty(),
                                verifierDecision = eval.decision.name,
                                reason = eval.reason,
                                durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                                logicalPageIndex = request.logicalPageIndex
                            )
                        )
                    )
                    if (eval.decision == PageAdvanceDecision.STALE) {
                        sawStale = true
                        continue
                    }
                    val filtered = filterCatalogDrafts(drafts, request.query, request.targetGenre, request.lightweightSearch)
                    return CatalogPageResult(
                        sourceId = source.id,
                        sourceName = source.name,
                        items = filtered,
                        nextCursor = nextC,
                        rawItemCount = drafts.size,
                        pageFingerprint = eval.pageFingerprint,
                        status = if (nextC == null) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                        currentCursorLabel = strategy.usedCursor.displayPageLabel(),
                        httpCode = resp.code,
                        endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                        finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                        contentType = resp.contentType,
                        rejectedJunkCount = totalRejectedJunk,
                        attempts = attempts,
                        anomalyNotes = anomalyNotes,
                        verifierDecision = eval.decision.name,
                        logicalPageIndex = request.logicalPageIndex,
                        httpDurationMs = (httpDurationNs / 1_000_000L).coerceAtLeast(0L),
                        parsingDurationMs = (parseDurationNs / 1_000_000L).coerceAtLeast(0L),
                        qualityGateDurationMs = (qualityGateDurationNs / 1_000_000L).coerceAtLeast(0L)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                attempts.add(
                    FetchDiagnosticSanitizer.sanitizeAttempt(
                        FetchAttemptDiagnostic(
                            strategyName = strategy.name,
                            requestedUrl = strategy.url,
                            redirectUrl = redirectSeen,
                            verifierDecision = "REDIRECT_REJECTED",
                            reason = e.message.orEmpty().ifBlank { "Redirect ditolak validator URL" },
                            logicalPageIndex = request.logicalPageIndex
                        )
                    )
                )
                lastFailureCategory = FetchFailureCategory.ACCESS_DENIED_403
            } catch (e: SocketTimeoutException) {
                httpDurationNs += (System.nanoTime() - startNs).coerceAtLeast(0L)
                lastFailureCategory = FetchFailureCategory.TIMEOUT
                attempts.add(
                    FetchDiagnosticSanitizer.sanitizeAttempt(
                        FetchAttemptDiagnostic(
                            strategyName = strategy.name,
                            requestedUrl = strategy.url,
                            failureCategory = FetchFailureCategory.TIMEOUT,
                            verifierDecision = "TIMEOUT",
                            reason = formatExceptionDetail(e),
                            durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                            logicalPageIndex = request.logicalPageIndex
                        )
                    )
                )
            } catch (e: Exception) {
                httpDurationNs += (System.nanoTime() - startNs).coerceAtLeast(0L)
                lastFailureCategory = FetchFailureCategory.NETWORK_ERROR
                attempts.add(
                    FetchDiagnosticSanitizer.sanitizeAttempt(
                        FetchAttemptDiagnostic(
                            strategyName = strategy.name,
                            requestedUrl = strategy.url,
                            failureCategory = FetchFailureCategory.NETWORK_ERROR,
                            verifierDecision = "NETWORK_ERROR",
                            reason = formatExceptionDetail(e),
                            durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                            logicalPageIndex = request.logicalPageIndex
                        )
                    )
                )
            }
        }

        // Bounded WebView fallback ONLY for allowed sites, ONLY when policy permits, and NEVER on 429 / Cloudflare challenge
        val canTryWebView = allowBoundedWebViewFallback &&
            request.fallbackPolicy == CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW &&
            !blockedOrRateLimited &&
            !sawStale &&
            (request.query.isNotBlank() || attempts.size < request.remainingAttemptBudget) &&
            webViewSnapshotProvider != null &&
            lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429 &&
            lastFailureCategory != FetchFailureCategory.CLOUDFLARE_CHALLENGE
        if (canTryWebView) {
            val wvUrl = if (request.query.isNotBlank()) {
                "$cleanBase/series?search=${URLEncoder.encode(request.query.trim(), "UTF-8")}"
            } else {
                "$cleanBase/series?page=${request.logicalPageIndex}"
            }
            if (PaginationUrlValidator.validate(wvUrl, source, allowedFetchHosts) is ValidatedPaginationUrl.Valid) {
                val (drafts, wvSawChallenge) = captureCatalogViaWebView(
                    urlCandidates = listOf(wvUrl),
                    source = source,
                    baseUrl = cleanBase,
                    query = request.query,
                    targetGenre = request.targetGenre,
                    lightweightSearch = request.lightweightSearch,
                    maxItemsPerSource = request.maxItemsHint
                )
                if (wvSawChallenge) {
                    lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                    blockedOrRateLimited = true
                    attempts.add(
                        FetchDiagnosticSanitizer.sanitizeAttempt(
                            FetchAttemptDiagnostic(
                                strategyName = "${source.id}_webview_fallback",
                                requestedUrl = wvUrl,
                                failureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE,
                                verifierDecision = "STOP_BLOCKED",
                                reason = "WebView mendeteksi tantangan Cloudflare/anti-bot",
                                logicalPageIndex = request.logicalPageIndex
                            )
                        )
                    )
                } else {
                    val eval = PageAdvanceVerifier.evaluate(
                        requestedPageIndex = request.logicalPageIndex,
                        reportedCurrentPage = null,
                        items = drafts,
                        previousFingerprints = request.previousFingerprints,
                        hasValidNextCursor = drafts.isNotEmpty()
                    )
                    attempts.add(
                        FetchDiagnosticSanitizer.sanitizeAttempt(
                            FetchAttemptDiagnostic(
                                strategyName = "${source.id}_webview_fallback",
                                requestedUrl = wvUrl,
                                itemCount = drafts.size,
                                pageFingerprint = eval.pageFingerprint.orEmpty(),
                                verifierDecision = if (drafts.isNotEmpty()) eval.decision.name else "WEBVIEW_EMPTY",
                                logicalPageIndex = request.logicalPageIndex
                            )
                        )
                    )
                    if (drafts.isNotEmpty() && eval.decision != PageAdvanceDecision.STALE) {
                        return CatalogPageResult(
                            sourceId = source.id,
                            sourceName = source.name,
                            items = drafts,
                            nextCursor = FetchCursor.PageNumber(request.logicalPageIndex + 1),
                            rawItemCount = drafts.size,
                            pageFingerprint = eval.pageFingerprint,
                            status = PageStatus.HAS_NEXT,
                            currentCursorLabel = "Hal. ${request.logicalPageIndex}",
                            endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(wvUrl),
                            finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(wvUrl),
                            rejectedJunkCount = totalRejectedJunk,
                            attempts = attempts,
                            anomalyNotes = anomalyNotes,
                            verifierDecision = eval.decision.name,
                            logicalPageIndex = request.logicalPageIndex,
                            httpDurationMs = (httpDurationNs / 1_000_000L).coerceAtLeast(0L),
                            parsingDurationMs = (parseDurationNs / 1_000_000L).coerceAtLeast(0L),
                            qualityGateDurationMs = (qualityGateDurationNs / 1_000_000L).coerceAtLeast(0L)
                        )
                    } else if (eval.decision == PageAdvanceDecision.STALE) {
                        sawStale = true
                    }
                }
            }
        }

        val finalOutcome = when {
            blockedOrRateLimited || lastFailureCategory in setOf(
                FetchFailureCategory.RATE_LIMITED_429,
                FetchFailureCategory.CLOUDFLARE_CHALLENGE,
                FetchFailureCategory.ACCESS_DENIED_403,
                FetchFailureCategory.SERVER_ERROR_5XX,
                FetchFailureCategory.TIMEOUT,
                FetchFailureCategory.NETWORK_ERROR
            ) -> CatalogResponseOutcome.HTTP_ERROR
            sawMalformedJson -> CatalogResponseOutcome.MALFORMED_RESPONSE
            sawUnrecognizedSchema || sawHtmlParserFailure -> CatalogResponseOutcome.SCHEMA_UNRECOGNIZED
            sawHtmlEmpty -> CatalogResponseOutcome.HTML_EMPTY
            else -> CatalogResponseOutcome.HTTP_ERROR
        }
        val finalFailureCategory = when {
            lastFailureCategory == FetchFailureCategory.RATE_LIMITED_429 ||
                lastFailureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE ||
                lastFailureCategory == FetchFailureCategory.TIMEOUT ||
                lastFailureCategory == FetchFailureCategory.ACCESS_DENIED_403 ||
                lastFailureCategory == FetchFailureCategory.SERVER_ERROR_5XX -> lastFailureCategory
            sawUnrecognizedSchema || sawHtmlParserFailure || sawHtmlEmpty || sawMalformedJson -> FetchFailureCategory.PARSER_FAILURE
            else -> lastFailureCategory
        }
        val finalStatus = when {
            blockedOrRateLimited -> PageStatus.TRANSIENT_FAILURE
            sawStale -> PageStatus.PAGINATION_LOOP
            sawUnrecognizedSchema -> PageStatus.UNSUPPORTED
            sawHtmlParserFailure || sawMalformedJson || sawHtmlEmpty -> PageStatus.TRANSIENT_FAILURE
            else -> PageStatus.TRANSIENT_FAILURE
        }
        val finalMsg = when {
            lastFailureCategory == FetchFailureCategory.RATE_LIMITED_429 -> "Rate limit (HTTP 429) dari ${source.name}. Tunggu beberapa saat."
            lastFailureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE -> "${source.name} sedang dilindungi verifikasi Cloudflare/anti-bot."
            lastFailureCategory == FetchFailureCategory.TIMEOUT -> "Koneksi ke ${source.name} timeout."
            sawStale -> "Semua strategi (${attempts.size}) mengembalikan halaman yang sama (loop paginasi)."
            sawHtmlParserFailure -> "Halaman katalog ${source.name} diterima (HTTP $lastCode), tetapi struktur daftar seri tidak dikenali."
            sawHtmlEmpty -> "Halaman katalog ${source.name} kosong (HTTP $lastCode)."
            sawUnrecognizedSchema -> "Struktur respons JSON dari ${source.name} berubah atau tidak dikenali."
            sawMalformedJson -> "Respons JSON dari ${source.name} rusak atau terpotong."
            else -> "Gagal mengambil data dari ${source.name}."
        }
        return CatalogPageResult(
            sourceId = source.id,
            sourceName = source.name,
            items = emptyList(),
            nextCursor = null,
            rawItemCount = 0,
            status = finalStatus,
            errorMessage = finalMsg,
            errorDetail = attempts.lastOrNull()?.reason.orEmpty(),
            httpCode = lastCode,
            endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(lastUrl),
            finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(lastUrl),
            contentType = lastContentType,
            responseSnippet = FetchDiagnosticSanitizer.sanitizeText(lastSnippet),
            rejectedJunkCount = totalRejectedJunk,
            failureCategory = finalFailureCategory,
            currentCursorLabel = "Hal. ${request.logicalPageIndex}",
            attempts = attempts,
            anomalyNotes = anomalyNotes,
            verifierDecision = if (sawStale) "PAGINATION_LOOP" else attempts.lastOrNull()?.verifierDecision.orEmpty(),
            logicalPageIndex = request.logicalPageIndex,
            schemaRecognized = !(sawUnrecognizedSchema || sawHtmlParserFailure),
            httpDurationMs = (httpDurationNs / 1_000_000L).coerceAtLeast(0L),
            parsingDurationMs = (parseDurationNs / 1_000_000L).coerceAtLeast(0L),
            qualityGateDurationMs = (qualityGateDurationNs / 1_000_000L).coerceAtLeast(0L),
            responseOutcome = finalOutcome
        )
    }

    private fun hasExplicitEmptyCatalogMarker(html: String): Boolean {
        val lower = html.lowercase()
        val markers = listOf(
            "no series found",
            "no comics found",
            "no manga found",
            "no manhwa found",
            "no results found",
            "no matching series",
            "no matching results",
            "nothing found",
            "0 results",
            "0 series",
            "tidak ada hasil",
            "tidak ditemukan seri",
            "data-empty=\"true\""
        )
        return markers.any { it in lower }
    }

    internal suspend fun fetchMangaDexCatalogPage(
        request: CatalogPageRequest,
        allowedFetchHosts: Set<String>
    ): CatalogPageResult {
        val source = request.source
        val cursor = request.cursor
        // Strictly reject non-Offset cursors BEFORE any HTTP request is dispatched
        if (cursor != null && cursor !is FetchCursor.Offset) {
            val reason = "MangaDex hanya mendukung cursor Offset (diterima: ${cursor::class.java.simpleName})."
            val attempt = FetchDiagnosticSanitizer.sanitizeAttempt(
                FetchAttemptDiagnostic(
                    strategyName = "mangadex_cursor_guard",
                    verifierDecision = "CURSOR_INVALID",
                    reason = reason,
                    logicalPageIndex = request.logicalPageIndex
                )
            )
            return CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                nextCursor = null,
                rawItemCount = 0,
                status = PageStatus.CURSOR_INVALID,
                errorMessage = reason,
                errorDetail = reason,
                currentCursorLabel = cursor.displayPageLabel(),
                attempts = listOf(attempt),
                logicalPageIndex = request.logicalPageIndex
            )
        }

        val defaultLimit = if (request.lightweightSearch) {
            request.maxItemsHint.coerceIn(10, 25)
        } else {
            minOf(request.maxItemsHint.coerceIn(25, 100), 50)
        }
        val offset = cursor?.offset?.coerceAtLeast(0) ?: 0
        val pageLimit = cursor?.limit?.coerceIn(1, 100) ?: defaultLimit
        val remaining = MangaDexRateLimiter.OFFICIAL_MAX_LISTING_OFFSET - offset
        if (remaining <= 0) {
            return CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                nextCursor = null,
                rawItemCount = 0,
                status = PageStatus.EXHAUSTED,
                currentCursorLabel = "Hal. akhir (batas 10.000 MangaDex)",
                logicalPageIndex = request.logicalPageIndex
            )
        }
        val requestLimit = minOf(pageLimit, remaining)
        val rawBase = normalizeBaseUrl(source.baseUrl).ifBlank { "https://api.mangadex.org" }
        val base = if (rawBase.contains("mangadex.org", ignoreCase = true) &&
            !rawBase.contains("api.mangadex.org", ignoreCase = true)
        ) {
            "https://api.mangadex.org"
        } else {
            rawBase
        }
        val cleanSearchQuery = request.query.trim().replace('\u2019', '\'').replace('\u2018', '\'')
        val encodedQuery = URLEncoder.encode(cleanSearchQuery, "UTF-8")
        val tagUuid = mangaDexGenreUuids[request.targetGenre.trim().lowercase()]
        val attemptedUrl = buildString {
            append("$base/manga?limit=$requestLimit&offset=$offset&includes[]=cover_art&includes[]=author")
            append("&contentRating[]=safe&contentRating[]=suggestive")
            append("&originalLanguage[]=ko&originalLanguage[]=zh&originalLanguage[]=zh-hk&originalLanguage[]=ja")
            if (!tagUuid.isNullOrBlank()) append("&includedTags[]=$tagUuid")
            if (request.preferredLang.equals("id", ignoreCase = true) && request.query.isBlank()) {
                append("&order[latestUploadedChapter]=desc")
            } else if (request.query.isBlank()) {
                append("&order[followedCount]=desc")
            }
            if (request.query.isNotBlank()) append("&title=$encodedQuery")
        }

        val check = PaginationUrlValidator.validate(attemptedUrl, source, allowedFetchHosts)
        if (check is ValidatedPaginationUrl.Rejected) {
            val attempt = FetchDiagnosticSanitizer.sanitizeAttempt(
                FetchAttemptDiagnostic(
                    strategyName = "mangadex_api_offset",
                    requestedUrl = attemptedUrl,
                    verifierDecision = "URL_REJECTED",
                    reason = check.reason,
                    logicalPageIndex = request.logicalPageIndex
                )
            )
            return CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = check.reason,
                attempts = listOf(attempt),
                logicalPageIndex = request.logicalPageIndex
            )
        }
        val validUrl = (check as ValidatedPaginationUrl.Valid).normalizedUrl

        val startNs = System.nanoTime()
        var redirectSeen = ""
        return try {
            MangaDexRateLimiter.awaitPermit()
            val httpStartNs = System.nanoTime()
            val resp = executeGet(
                url = validUrl,
                preferJson = true,
                strictPaginationSource = source,
                allowedFetchHosts = allowedFetchHosts,
                trustedCredentialHosts = allowedFetchHosts,
                onRedirect = { redirectSeen = it },
                trackAsSmartSearch = request.query.isNotBlank(),
                smartSearchGenerationId = request.smartSearchGenerationId
            )
            val httpDurationMs = ((System.nanoTime() - httpStartNs) / 1_000_000L).coerceAtLeast(0L)
            val duration = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
            val trimmed = resp.body.trimStart()
            val isEdgeChallenge = resp.finalUrl.contains("/edge/challenge", ignoreCase = true) ||
                cls.isCloudflareChallenge ||
                (resp.contentType.contains("text/html", ignoreCase = true) &&
                    resp.body.contains("Browser verification", ignoreCase = true))
            if (isEdgeChallenge || resp.code !in 200..299) {
                val cat = when {
                    isEdgeChallenge -> FetchFailureCategory.CLOUDFLARE_CHALLENGE
                    cls.failureCategory != FetchFailureCategory.NONE -> cls.failureCategory
                    else -> FetchFailureCategory.NETWORK_ERROR
                }
                val attempt = FetchDiagnosticSanitizer.sanitizeAttempt(
                    FetchAttemptDiagnostic(
                        strategyName = "mangadex_api_offset",
                        requestedUrl = MangaDexRateLimiter.sanitizeDiagnosticUrl(validUrl),
                        finalUrl = MangaDexRateLimiter.sanitizeDiagnosticUrl(resp.finalUrl),
                        redirectUrl = MangaDexRateLimiter.sanitizeDiagnosticUrl(redirectSeen),
                        httpCode = resp.code,
                        contentType = resp.contentType,
                        failureCategory = cat,
                        verifierDecision = "STOP_ERROR",
                        reason = buildString {
                            append("HTTP ${resp.code}")
                            if (resp.requestId.isNotBlank()) append(" [ReqID:${resp.requestId}]")
                        },
                        responseSnippet = cls.snippet,
                        durationMs = duration,
                        logicalPageIndex = request.logicalPageIndex
                    )
                )
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    status = PageStatus.TRANSIENT_FAILURE,
                    errorMessage = when (cat) {
                        FetchFailureCategory.CLOUDFLARE_CHALLENGE -> "MangaDex sedang dilindungi verifikasi browser."
                        FetchFailureCategory.RATE_LIMITED_429 -> "Rate limit MangaDex (HTTP 429). Berhenti otomatis tanpa retry."
                        FetchFailureCategory.ACCESS_DENIED_403 -> "MangaDex menolak permintaan (HTTP 403)."
                        else -> "HTTP ${resp.code} dari MangaDex API."
                    },
                    httpCode = resp.code,
                    endpointUrl = MangaDexRateLimiter.sanitizeDiagnosticUrl(resp.finalUrl),
                    finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                    contentType = resp.contentType,
                    responseSnippet = FetchDiagnosticSanitizer.sanitizeText(cls.snippet),
                    failureCategory = cat,
                    attempts = listOf(attempt),
                    logicalPageIndex = request.logicalPageIndex,
                    httpDurationMs = httpDurationMs
                )
            }

            val schemaCls = PageAdvanceVerifier.classifyHttp200JsonBody(trimmed) { obj ->
                obj.optJSONArray("data")?.length()
            }
            if (schemaCls != Http200SchemaClassification.RECOGNIZED_WITH_ITEMS &&
                schemaCls != Http200SchemaClassification.RECOGNIZED_EMPTY
            ) {
                val status = PageAdvanceVerifier.statusForSchemaClassification(schemaCls)
                val attempt = FetchDiagnosticSanitizer.sanitizeAttempt(
                    FetchAttemptDiagnostic(
                        strategyName = "mangadex_api_offset",
                        requestedUrl = validUrl,
                        finalUrl = resp.finalUrl,
                        httpCode = resp.code,
                        contentType = resp.contentType,
                        verifierDecision = schemaCls.name,
                        reason = if (schemaCls == Http200SchemaClassification.UNRECOGNIZED_SCHEMA) {
                            "Struktur JSON MangaDex tidak dikenali"
                        } else {
                            "Respons JSON MangaDex rusak/terpotong"
                        },
                        responseSnippet = cls.snippet,
                        durationMs = duration,
                        logicalPageIndex = request.logicalPageIndex
                    )
                )
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    status = status,
                    errorMessage = attempt.reason,
                    httpCode = resp.code,
                    endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                    finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                    contentType = resp.contentType,
                    responseSnippet = FetchDiagnosticSanitizer.sanitizeText(cls.snippet),
                    attempts = listOf(attempt),
                    logicalPageIndex = request.logicalPageIndex,
                    schemaRecognized = schemaCls != Http200SchemaClassification.UNRECOGNIZED_SCHEMA,
                    httpDurationMs = httpDurationMs
                )
            }

            val parseStartNs = System.nanoTime()
            val root = JSONObject(trimmed)
            val data = root.optJSONArray("data") ?: JSONArray()
            val serverTotal = root.optInt("total", -1)
            if (data.length() == 0) {
                val parseMs = ((System.nanoTime() - parseStartNs) / 1_000_000L).coerceAtLeast(0L)
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    nextCursor = null,
                    rawItemCount = 0,
                    status = PageStatus.EXHAUSTED,
                    httpCode = resp.code,
                    endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                    finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                    contentType = resp.contentType,
                    logicalPageIndex = request.logicalPageIndex,
                    httpDurationMs = httpDurationMs,
                    parsingDurationMs = parseMs
                )
            }

            val parsed = parseMangaDexCatalogArray(data, source, request.preferredLang)
            val eval = PageAdvanceVerifier.evaluate(
                requestedPageIndex = request.logicalPageIndex,
                reportedCurrentPage = null,
                items = parsed,
                previousFingerprints = request.previousFingerprints,
                hasValidNextCursor = true
            )
            val parseDurationMs = ((System.nanoTime() - parseStartNs) / 1_000_000L).coerceAtLeast(0L)

            val gateStartNs = System.nanoTime()
            val (qualityDrafts, rejectedJunkCount) = applySeriesQualityGate(
                parsed.distinctBy { it.externalId.ifBlank { it.normalizedKey } }
            )
            val genreMatched = qualityDrafts.filter { matchesTargetGenre(it, request.targetGenre) }
            val qualityGateDurationMs = ((System.nanoTime() - gateStartNs) / 1_000_000L).coerceAtLeast(0L)

            val nextOffset = offset + data.length()
            val isServerEnd =
                (serverTotal >= 0 && nextOffset >= serverTotal) ||
                    (nextOffset >= MangaDexRateLimiter.OFFICIAL_MAX_LISTING_OFFSET)
            val nextCursor = if (isServerEnd) null else FetchCursor.Offset(nextOffset, requestLimit)
            val attempt = FetchDiagnosticSanitizer.sanitizeAttempt(
                FetchAttemptDiagnostic(
                    strategyName = "mangadex_api_offset",
                    requestedUrl = validUrl,
                    finalUrl = resp.finalUrl,
                    redirectUrl = redirectSeen,
                    httpCode = resp.code,
                    contentType = resp.contentType,
                    itemCount = data.length(),
                    rawItemCount = parsed.size,
                    validItemCount = genreMatched.size,
                    rejectedJunkCount = rejectedJunkCount,
                    pageFingerprint = eval.pageFingerprint.orEmpty(),
                    verifierDecision = eval.decision.name,
                    durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                    logicalPageIndex = request.logicalPageIndex
                )
            )
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                items = genreMatched,
                nextCursor = nextCursor,
                rawItemCount = data.length(),
                pageFingerprint = eval.pageFingerprint,
                status = when {
                    eval.decision == PageAdvanceDecision.STALE -> PageStatus.PAGINATION_LOOP
                    isServerEnd -> PageStatus.EXHAUSTED
                    else -> PageStatus.HAS_NEXT
                },
                httpCode = resp.code,
                endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(resp.finalUrl),
                contentType = resp.contentType,
                rejectedJunkCount = rejectedJunkCount,
                currentCursorLabel = FetchCursor.Offset(offset, requestLimit).displayPageLabel(),
                attempts = listOf(attempt),
                verifierDecision = eval.decision.name,
                logicalPageIndex = request.logicalPageIndex,
                httpDurationMs = httpDurationMs,
                parsingDurationMs = parseDurationMs,
                qualityGateDurationMs = qualityGateDurationMs
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = "Koneksi ke MangaDex API timeout.",
                errorDetail = formatExceptionDetail(e),
                endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(attemptedUrl),
                failureCategory = FetchFailureCategory.TIMEOUT,
                logicalPageIndex = request.logicalPageIndex,
                httpDurationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            )
        } catch (e: Exception) {
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = "Gagal terhubung ke MangaDex API.",
                errorDetail = formatExceptionDetail(e),
                endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(attemptedUrl),
                failureCategory = FetchFailureCategory.NETWORK_ERROR,
                logicalPageIndex = request.logicalPageIndex,
                httpDurationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            )
        }
    }

    private fun parseMangaDexCatalogArray(
        data: JSONArray,
        source: ManhwaSource,
        preferredLang: String
    ): List<FetchedManhwaDraft> {
        val rawDrafts = mutableListOf<FetchedManhwaDraft>()
        for (i in 0 until data.length()) {
            val obj = data.optJSONObject(i) ?: continue
            val id = optCleanString(obj, "id")
            val attr = obj.optJSONObject("attributes") ?: continue
            val titleObj = attr.optJSONObject("title")
            val title = optCleanString(titleObj, "id").takeIf { preferredLang == "id" && it.isNotBlank() }
                ?: optCleanString(titleObj, "en").takeIf { it.isNotBlank() }
                ?: optCleanString(titleObj, "ko-ro").takeIf { it.isNotBlank() }
                ?: titleObj?.keys()?.asSequence()?.firstOrNull()?.let { optCleanString(titleObj, it) }
                ?: continue
            val descObj = attr.optJSONObject("description")
            val rawDesc = if (preferredLang.equals("id", ignoreCase = true)) {
                optCleanString(descObj, "id").ifBlank { optCleanString(descObj, "en") }
            } else {
                optCleanString(descObj, "en").ifBlank { optCleanString(descObj, "id") }
            }
            val cleanSynopsis = cleanSynopsisText(rawDesc).take(1600)
            val tagsArr = attr.optJSONArray("tags") ?: JSONArray()
            val rawTags = mutableListOf<String>()
            for (t in 0 until tagsArr.length()) {
                val tagObj = tagsArr.optJSONObject(t)?.optJSONObject("attributes")?.optJSONObject("name")
                val name = optCleanString(tagObj, "en")
                if (name.isNotBlank()) rawTags.add(name)
            }
            val status = when (optCleanString(attr, "status").lowercase()) {
                "ongoing" -> ManhwaStatus.ONGOING
                "completed" -> ManhwaStatus.COMPLETED
                "hiatus" -> ManhwaStatus.HIATUS
                else -> ManhwaStatus.UNKNOWN
            }
            var coverFile = ""
            var authorName = ""
            val rels = obj.optJSONArray("relationships") ?: JSONArray()
            for (r in 0 until rels.length()) {
                val rel = rels.optJSONObject(r) ?: continue
                when (optCleanString(rel, "type")) {
                    "cover_art" -> coverFile = optCleanString(rel.optJSONObject("attributes"), "fileName")
                    "author" -> if (authorName.isBlank()) {
                        authorName = optCleanString(rel.optJSONObject("attributes"), "name")
                    }
                }
            }
            val coverUrl = if (coverFile.isNotBlank()) {
                "https://uploads.mangadex.org/covers/$id/$coverFile.512.jpg"
            } else ""
            val lastChapStr = optCleanString(attr, "lastChapter")
            val lastChap = lastChapStr.toDoubleOrNull()?.toLong() ?: 0L
            val updatedMs = normalizeEpochMillis(
                parseIsoTimestamp(optCleanString(attr, "updatedAt"))
            ).takeIf { it > 0L } ?: System.currentTimeMillis()
            val latestLabel = if (lastChap > 0L) "Bab $lastChap" else ""
            val recentSummary = if (lastChap > 0L) {
                (lastChap downTo maxOf(1L, lastChap - 2L)).mapIndexed { idx, num ->
                    val ts = updatedMs - (idx * 86_400_000L * 2L)
                    "Bab $num::$ts"
                }.joinToString("||")
            } else ""
            val altTitlesArr = attr.optJSONArray("altTitles") ?: JSONArray()
            val rawAltTitles = mutableListOf<String>()
            for (a in 0 until altTitlesArr.length()) {
                val altObj = altTitlesArr.optJSONObject(a) ?: continue
                listOf("en", "ko-ro", "ko", "id", "ja-ro").forEach { code ->
                    optCleanString(altObj, code).takeIf { it.isNotBlank() }?.let(rawAltTitles::add)
                }
            }
            val mergedAltTitles = TitleMatchHelper.mergeAltTitles(title, rawAltTitles, maxCount = 12)
            rawDrafts.add(
                FetchedManhwaDraft(
                    externalId = id,
                    title = title,
                    normalizedKey = normalizeTitleKey(title),
                    synopsis = cleanSynopsis,
                    coverUrl = coverUrl,
                    coverRefererUrl = "https://mangadex.org/",
                    author = authorName,
                    status = status,
                    rating = 0.0,
                    totalChapters = lastChap,
                    rawTags = rawTags.take(20),
                    sourceId = source.id,
                    sourceName = source.name,
                    sourceUrl = "https://mangadex.org/title/$id",
                    lastUpdatedMillis = updatedMs,
                    latestChapterLabel = latestLabel,
                    recentChaptersSummary = recentSummary,
                    altTitles = mergedAltTitles
                )
            )
        }
        return rawDrafts
    }

    /**
     * Compatibility wrapper over [fetchCatalogPage] for direct single-source callers (live source
     * probes, Smart Search across sources, and legacy integration tests). Batch wave harvesting
     * uses [WaveFetchCoordinator] + [fetchCatalogPage] directly.
     */
    suspend fun fetchFromSource(
        source: ManhwaSource,
        query: String = "",
        preferredLang: String = "en",
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        lightweightSearch: Boolean = false,
        startPage: Int = 1,
        fallbackPolicy: CatalogFallbackPolicy = CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW,
        smartSearchGenerationId: Long = 0L
    ): SourceFetchResult = withCancellableIo(Dispatchers.IO) {
        if (source.adapter() == AdapterType.CUSTOM_JSON) {
            return@withCancellableIo fetchCustomJson(source, query, targetGenre, maxItemsPerSource)
        }
        if (source.adapter() == AdapterType.MANUAL) {
            return@withCancellableIo SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Sumber manual.",
                success = true,
                endpointUrl = source.baseUrl,
                startPage = startPage.coerceAtLeast(1),
                nextPageSuggestion = 1,
                reachedEnd = true
            )
        }

        val safeStartPage = startPage.coerceAtLeast(1)
        val hasGenreFilter = targetGenre.isNotBlank() && !targetGenre.equals("semua", true) && !targetGenre.equals("all", true)
        val maxLoopPages = when {
            lightweightSearch -> DEFAULT_SEARCH_MAX_PAGES
            hasGenreFilter -> 6
            source.adapter() == AdapterType.MADARA -> 1
            else -> 4
        }
        val collectLimit = if (lightweightSearch) {
            maxOf(maxItemsPerSource, DEFAULT_SEARCH_MAX_CANDIDATES)
        } else {
            maxItemsPerSource.coerceAtLeast(1)
        }

        val isMdSource = source.adapter() == AdapterType.MANGADEX ||
            source.baseUrl.contains("mangadex.org", ignoreCase = true)
        var cursor: FetchCursor? = if (isMdSource) {
            FetchCursor.Offset(((safeStartPage - 1) * collectLimit.coerceIn(1, 50)), collectLimit.coerceIn(1, 50))
        } else {
            FetchCursor.PageNumber(safeStartPage)
        }
        val collected = linkedMapOf<String, FetchedManhwaDraft>()
        val seenFingerprints = mutableSetOf<String>()
        var pagesFetched = 0
        var lastPageRes: CatalogPageResult? = null
        var reachedEnd = false
        var totalRejected = 0
        val normQuery = normalizeTitleKey(query)

        while (pagesFetched < maxLoopPages && collected.size < collectLimit) {
            if (pagesFetched > 0) delay(250L)
            val pageRes = fetchCatalogPage(
                source = source,
                cursor = cursor,
                query = query,
                preferredLang = preferredLang,
                targetGenre = targetGenre,
                maxItemsHint = collectLimit,
                lightweightSearch = lightweightSearch,
                fallbackPolicy = fallbackPolicy,
                smartSearchGenerationId = smartSearchGenerationId
            )
            lastPageRes = pageRes

            if (pageRes.status == PageStatus.TRANSIENT_FAILURE || pageRes.status == PageStatus.UNSUPPORTED) {
                totalRejected += pageRes.rejectedJunkCount
                if (collected.isEmpty()) {
                    return@withCancellableIo SourceFetchResult(
                        sourceId = source.id,
                        sourceName = source.name,
                        items = emptyList(),
                        statusMessage = pageRes.errorMessage.ifBlank { "Gagal memuat ${source.name}." },
                        success = false,
                        httpCode = pageRes.httpCode,
                        endpointUrl = pageRes.endpointUrl.ifBlank { source.baseUrl },
                        errorDetail = pageRes.errorDetail,
                        startPage = safeStartPage,
                        nextPageSuggestion = safeStartPage,
                        reachedEnd = false,
                        rejectedJunkCount = totalRejected,
                        fetchState = if (pageRes.failureCategory == FetchFailureCategory.TIMEOUT || pageRes.errorDetail.contains("timeout", true)) SourceFetchState.TIMEOUT else SourceFetchState.FAILED,
                        failureCategory = pageRes.failureCategory,
                        finalUrl = pageRes.finalUrl,
                        contentType = pageRes.contentType,
                        responseSnippet = pageRes.responseSnippet,
                        responseOutcome = pageRes.responseOutcome
                    )
                }
                break
            }

            if (pageRes.pageFingerprint != null && !seenFingerprints.add(pageRes.pageFingerprint)) {
                reachedEnd = true
                break
            }
            totalRejected += pageRes.rejectedJunkCount

            pageRes.items.forEach { d ->
                val dedupKey = "${d.sourceId}|${d.sourceUrl.ifBlank { d.normalizedKey }}".lowercase()
                if (collected.size < collectLimit) {
                    collected.putIfAbsent(dedupKey, d)
                }
            }
            if (pageRes.rawItemCount > 0 || pageRes.items.isNotEmpty()) {
                pagesFetched++
            }

            val foundExact = lightweightSearch && normQuery.isNotBlank() &&
                collected.values.any { normalizeTitleKey(it.title) == normQuery }
            if (foundExact) break

            if (pageRes.status == PageStatus.EXHAUSTED || pageRes.nextCursor == null) {
                reachedEnd = true
                break
            }
            cursor = pageRes.nextCursor
        }

        val finalRes = lastPageRes
        val itemsList = collected.values.take(collectLimit)
        val genreLabel = if (hasGenreFilter) " ($targetGenre)" else ""
        val nextSuggestion = if (reachedEnd) {
            1
        } else {
            cursor?.approxPageNumber()?.coerceAtLeast(safeStartPage + 1) ?: (safeStartPage + pagesFetched.coerceAtLeast(1))
        }
        return@withCancellableIo SourceFetchResult(
            sourceId = source.id,
            sourceName = source.name,
            items = itemsList,
            statusMessage = withRejectedSuffix(
                if (itemsList.isNotEmpty()) "Berhasil: ${itemsList.size} komik$genreLabel dari ${source.name}."
                else "Tidak ada hasil cocok di ${source.name}.",
                totalRejected
            ),
            success = true,
            httpCode = finalRes?.httpCode?.takeIf { it > 0 } ?: 200,
            endpointUrl = finalRes?.endpointUrl.orEmpty().ifBlank { source.baseUrl },
            startPage = safeStartPage,
            nextPageSuggestion = nextSuggestion,
            reachedEnd = reachedEnd,
            rejectedJunkCount = totalRejected,
            fetchState = if (itemsList.isEmpty()) SourceFetchState.EMPTY else SourceFetchState.SUCCESS,
            failureCategory = FetchFailureCategory.NONE,
            finalUrl = finalRes?.finalUrl.orEmpty().ifBlank { source.baseUrl },
            contentType = finalRes?.contentType.orEmpty(),
            responseSnippet = finalRes?.responseSnippet.orEmpty()
        )
    }

    private fun fetchMangaDexPage(
        source: ManhwaSource,
        cursor: FetchCursor?,
        query: String,
        preferredLang: String,
        targetGenre: String,
        maxItemsHint: Int,
        lightweightSearch: Boolean,
        smartSearchGenerationId: Long = 0L
    ): CatalogPageResult {
        var attemptedUrl = ""
        return try {
            val rawBase = normalizeBaseUrl(source.baseUrl).ifBlank { "https://api.mangadex.org" }
            val base = if (rawBase.contains("mangadex.org", ignoreCase = true) &&
                !rawBase.contains("api.mangadex.org", ignoreCase = true)
            ) {
                "https://api.mangadex.org"
            } else {
                rawBase
            }
            val cleanSearchQuery = query.trim().replace('\u2019', '\'').replace('\u2018', '\'')
            val encodedQuery = URLEncoder.encode(cleanSearchQuery, "UTF-8")
            val tagUuid = mangaDexGenreUuids[targetGenre.trim().lowercase()]
            val defaultLimit = if (lightweightSearch) maxItemsHint.coerceIn(10, 25) else minOf(maxItemsHint.coerceIn(25, 100), 50)
            val (offset, pageLimit) = when (cursor) {
                is FetchCursor.Offset -> cursor.offset.coerceAtLeast(0) to cursor.limit.coerceIn(1, 100)
                is FetchCursor.PageNumber -> ((cursor.page.coerceAtLeast(1) - 1) * defaultLimit) to defaultLimit
                is FetchCursor.NextUrl, is FetchCursor.CursorToken, null -> 0 to defaultLimit
            }
            // NEVER reset offset back to 0 once MangaDex pagination boundary is reached
            if (offset >= 9950) {
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    nextCursor = null,
                    rawItemCount = 0,
                    status = PageStatus.EXHAUSTED,
                    currentCursorLabel = "Hal. akhir (batas offset MangaDex)"
                )
            }
            attemptedUrl = if (cursor is FetchCursor.NextUrl) {
                cursor.url
            } else {
                buildString {
                    append("$base/manga?limit=$pageLimit&offset=$offset&includes[]=cover_art&includes[]=author")
                    append("&contentRating[]=safe&contentRating[]=suggestive")
                    append("&originalLanguage[]=ko&originalLanguage[]=zh&originalLanguage[]=zh-hk&originalLanguage[]=ja")
                    if (!tagUuid.isNullOrBlank()) {
                        append("&includedTags[]=$tagUuid")
                    }
                    if (preferredLang.equals("id", ignoreCase = true) && query.isBlank()) {
                        append("&order[latestUploadedChapter]=desc")
                    } else if (query.isBlank()) {
                        append("&order[followedCount]=desc")
                    }
                    if (query.isNotBlank()) {
                        append("&title=$encodedQuery")
                    }
                }
            }
            val resp = executeGet(
                attemptedUrl,
                preferJson = true,
                strictPaginationSource = source,
                trackAsSmartSearch = query.isNotBlank(),
                smartSearchGenerationId = smartSearchGenerationId
            )
            val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
            val trimmed = resp.body.trimStart()
            val isEdgeChallenge = resp.finalUrl.contains("/edge/challenge", ignoreCase = true) ||
                cls.isCloudflareChallenge ||
                (resp.contentType.contains("text/html", ignoreCase = true) &&
                    resp.body.contains("Browser verification", ignoreCase = true))
            if (isEdgeChallenge) {
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    status = PageStatus.TRANSIENT_FAILURE,
                    errorMessage = "MangaDex sementara tidak tersedia.",
                    errorDetail = "Redirect atau verifikasi browser aktif.",
                    httpCode = resp.code,
                    endpointUrl = resp.finalUrl,
                    finalUrl = resp.finalUrl,
                    contentType = resp.contentType,
                    responseSnippet = cls.snippet,
                    failureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                )
            }
            if (resp.code !in 200..299 || !trimmed.startsWith("{") || resp.contentType.contains("text/html", ignoreCase = true)) {
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    status = PageStatus.TRANSIENT_FAILURE,
                    errorMessage = when (cls.failureCategory) {
                        FetchFailureCategory.ACCESS_DENIED_403 -> "MangaDex sementara tidak dapat diakses (HTTP 403)"
                        FetchFailureCategory.RATE_LIMITED_429 -> "Rate limit MangaDex (HTTP 429)"
                        else -> "HTTP ${resp.code} dari MangaDex API."
                    },
                    errorDetail = "Content-Type: ${resp.contentType.ifBlank { "-" }}",
                    httpCode = resp.code,
                    endpointUrl = resp.finalUrl,
                    finalUrl = resp.finalUrl,
                    contentType = resp.contentType,
                    responseSnippet = cls.snippet,
                    failureCategory = if (cls.failureCategory != FetchFailureCategory.NONE) cls.failureCategory else FetchFailureCategory.NETWORK_ERROR
                )
            }

            val root = JSONObject(trimmed)
            val data = root.optJSONArray("data") ?: JSONArray()
            val serverTotal = root.optInt("total", -1)
            if (data.length() == 0) {
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    nextCursor = null,
                    rawItemCount = 0,
                    status = PageStatus.EXHAUSTED,
                    httpCode = resp.code,
                    endpointUrl = resp.finalUrl,
                    finalUrl = resp.finalUrl,
                    contentType = resp.contentType
                )
            }

            val rawDrafts = mutableListOf<FetchedManhwaDraft>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = optCleanString(obj, "id")
                val attr = obj.optJSONObject("attributes") ?: continue
                val titleObj = attr.optJSONObject("title")
                val title = optCleanString(titleObj, "id").takeIf { preferredLang == "id" && it.isNotBlank() }
                    ?: optCleanString(titleObj, "en").takeIf { it.isNotBlank() }
                    ?: optCleanString(titleObj, "ko-ro").takeIf { it.isNotBlank() }
                    ?: titleObj?.keys()?.asSequence()?.firstOrNull()?.let { optCleanString(titleObj, it) }
                    ?: continue

                val descObj = attr.optJSONObject("description")
                val rawDesc = if (preferredLang.equals("id", ignoreCase = true)) {
                    optCleanString(descObj, "id").ifBlank { optCleanString(descObj, "en") }
                } else {
                    optCleanString(descObj, "en").ifBlank { optCleanString(descObj, "id") }
                }
                val cleanSynopsis = cleanSynopsisText(rawDesc).take(1600)

                val tagsArr = attr.optJSONArray("tags") ?: JSONArray()
                val rawTags = mutableListOf<String>()
                for (t in 0 until tagsArr.length()) {
                    val tagObj = tagsArr.optJSONObject(t)?.optJSONObject("attributes")?.optJSONObject("name")
                    val name = optCleanString(tagObj, "en")
                    if (name.isNotBlank()) rawTags.add(name)
                }

                val status = when (optCleanString(attr, "status").lowercase()) {
                    "ongoing" -> ManhwaStatus.ONGOING
                    "completed" -> ManhwaStatus.COMPLETED
                    "hiatus" -> ManhwaStatus.HIATUS
                    else -> ManhwaStatus.UNKNOWN
                }

                var coverFile = ""
                var authorName = ""
                val rels = obj.optJSONArray("relationships") ?: JSONArray()
                for (r in 0 until rels.length()) {
                    val rel = rels.optJSONObject(r) ?: continue
                    when (optCleanString(rel, "type")) {
                        "cover_art" -> coverFile = optCleanString(rel.optJSONObject("attributes"), "fileName")
                        "author" -> if (authorName.isBlank()) {
                            authorName = optCleanString(rel.optJSONObject("attributes"), "name")
                        }
                    }
                }
                val coverUrl = if (coverFile.isNotBlank()) {
                    "https://uploads.mangadex.org/covers/$id/$coverFile.512.jpg"
                } else ""

                val lastChapStr = optCleanString(attr, "lastChapter")
                val lastChap = lastChapStr.toDoubleOrNull()?.toLong() ?: 0L
                val updatedMs = normalizeEpochMillis(
                    parseIsoTimestamp(optCleanString(attr, "updatedAt"))
                ).takeIf { it > 0L } ?: System.currentTimeMillis()
                val latestLabel = if (lastChap > 0L) "Bab $lastChap" else ""
                val recentSummary = if (lastChap > 0L) {
                    (lastChap downTo maxOf(1L, lastChap - 2L)).mapIndexed { idx, num ->
                        val ts = updatedMs - (idx * 86_400_000L * 2L)
                        "Bab $num::$ts"
                    }.joinToString("||")
                } else ""

                val altTitlesArr = attr.optJSONArray("altTitles") ?: JSONArray()
                val rawAltTitles = mutableListOf<String>()
                for (a in 0 until altTitlesArr.length()) {
                    val altObj = altTitlesArr.optJSONObject(a) ?: continue
                    listOf("en", "ko-ro", "ko", "id", "ja-ro").forEach { code ->
                        optCleanString(altObj, code).takeIf { it.isNotBlank() }?.let(rawAltTitles::add)
                    }
                }
                val mergedAltTitles = TitleMatchHelper.mergeAltTitles(title, rawAltTitles, maxCount = 12)

                rawDrafts.add(
                    FetchedManhwaDraft(
                        externalId = id,
                        title = title,
                        normalizedKey = normalizeTitleKey(title),
                        synopsis = cleanSynopsis,
                        coverUrl = coverUrl,
                        coverRefererUrl = "https://mangadex.org/",
                        author = authorName,
                        status = status,
                        rating = 0.0,
                        totalChapters = lastChap,
                        rawTags = rawTags.take(20),
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceUrl = "https://mangadex.org/title/$id",
                        lastUpdatedMillis = updatedMs,
                        latestChapterLabel = latestLabel,
                        recentChaptersSummary = recentSummary,
                        altTitles = mergedAltTitles
                    )
                )
            }

            val fingerprint = computeCatalogFingerprint(rawDrafts)
            val (qualityDrafts, rejectedJunkCount) = applySeriesQualityGate(
                rawDrafts.distinctBy { it.externalId.ifBlank { it.normalizedKey } }
            )
            val genreMatched = qualityDrafts.filter { matchesTargetGenre(it, targetGenre) }
            val nextOffset = offset + pageLimit
            val isServerEnd = (serverTotal >= 0 && (offset + data.length()) >= serverTotal) || nextOffset >= 9950
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                items = genreMatched,
                nextCursor = if (isServerEnd) null else FetchCursor.Offset(nextOffset, pageLimit),
                rawItemCount = data.length(),
                pageFingerprint = fingerprint,
                status = if (isServerEnd) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                httpCode = resp.code,
                endpointUrl = resp.finalUrl,
                finalUrl = resp.finalUrl,
                contentType = resp.contentType,
                rejectedJunkCount = rejectedJunkCount,
                currentCursorLabel = FetchCursor.Offset(offset, pageLimit).displayPageLabel()
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = "Gagal terhubung ke MangaDex API.",
                errorDetail = formatExceptionDetail(e),
                endpointUrl = attemptedUrl.ifBlank { source.baseUrl },
                finalUrl = attemptedUrl.ifBlank { source.baseUrl },
                failureCategory = FetchFailureCategory.NETWORK_ERROR
            )
        }
    }

    private suspend fun fetchGeneralWebsitePage(
        source: ManhwaSource,
        cursor: FetchCursor?,
        query: String,
        targetGenre: String,
        maxItemsHint: Int,
        lightweightSearch: Boolean,
        fallbackPolicy: CatalogFallbackPolicy = CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW,
        smartSearchGenerationId: Long = 0L
    ): CatalogPageResult {
        val page = cursor?.approxPageNumber()?.coerceAtLeast(1) ?: 1
        val cleanBase = normalizeBaseUrl(source.baseUrl)
        val hasGenreFilter = targetGenre.isNotBlank() && !targetGenre.equals("semua", true) && !targetGenre.equals("all", true)
        val genreSlug = targetGenre.trim().lowercase().replace(" ", "-")
        return try {
            val host = URI(cleanBase).host ?: return CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = "Format URL situs tidak valid.",
                endpointUrl = source.baseUrl,
                errorDetail = "Pastikan URL diawali https://"
            )
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            val perPage = if (lightweightSearch) maxItemsHint.coerceIn(10, 18) else 30

            // If cursor is a validated NextUrl, fetch that exact URL (one page)
            if (cursor is FetchCursor.NextUrl) {
                val resp = executeGet(cursor.url, preferJson = false, referer = cleanBase, strictPaginationSource = source)
                val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                if (cls.isCloudflareChallenge || cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429 || resp.code !in 200..299) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                        httpCode = resp.code, endpointUrl = resp.finalUrl, finalUrl = resp.finalUrl,
                        errorMessage = "HTTP ${resp.code} dari ${source.name}", failureCategory = cls.failureCategory
                    )
                }
                val trimmed = resp.body.trimStart()
                return if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                    val rawDrafts = extractJsonCatalog(trimmed, source, cleanBase)
                        .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                    if (rawDrafts.isEmpty()) {
                        CatalogPageResult(source.id, source.name, emptyList(), null, 0, null, PageStatus.EXHAUSTED, httpCode = resp.code, endpointUrl = resp.finalUrl)
                    } else {
                        val (valid, rejected) = applySeriesQualityGate(rawDrafts)
                        val filtered = filterCatalogDrafts(valid, query, targetGenre, lightweightSearch)
                        val meta = extractJsonPaginationInfo(trimmed)
                        if (page > 1 && meta.currentPage in 1 until page) {
                            CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = rawDrafts.size,
                                pageFingerprint = computeCatalogFingerprint(rawDrafts),
                                status = PageStatus.PAGINATION_LOOP,
                                errorMessage = "Server mengabaikan parameter halaman (tetap Hal. ${meta.currentPage}).",
                                httpCode = resp.code, endpointUrl = resp.finalUrl, rejectedJunkCount = rejected,
                                currentCursorLabel = FetchCursor.PageNumber(page).displayPageLabel()
                            )
                        } else {
                            val (nextC, invalidNextErr) = resolveNextCursorFromJsonMeta(meta, page, source)
                            CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = filtered,
                                nextCursor = if (invalidNextErr != null) null else nextC,
                                rawItemCount = rawDrafts.size, pageFingerprint = computeCatalogFingerprint(rawDrafts),
                                status = if (invalidNextErr != null || nextC == null) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                                httpCode = resp.code, endpointUrl = resp.finalUrl, rejectedJunkCount = rejected,
                                errorMessage = invalidNextErr.orEmpty()
                            )
                        }
                    }
                } else {
                    val (drafts, rejected) = extractDraftsFromHtmlPayload(resp.body, source, cleanBase)
                    val filtered = filterCatalogDrafts(drafts, query, targetGenre, lightweightSearch)
                    val fp = computeCatalogFingerprint(drafts)
                    if (drafts.isEmpty()) {
                        CatalogPageResult(source.id, source.name, emptyList(), null, 0, null, PageStatus.EXHAUSTED, httpCode = resp.code, endpointUrl = resp.finalUrl, rejectedJunkCount = rejected)
                    } else {
                        CatalogPageResult(source.id, source.name, filtered, FetchCursor.PageNumber(page + 1), drafts.size, fp, PageStatus.HAS_NEXT, httpCode = resp.code, endpointUrl = resp.finalUrl, rejectedJunkCount = rejected)
                    }
                }
            }

            // 1. Primary API endpoints (1 page per call)
            val apiUrls = buildList {
                if (!host.startsWith("api.")) add("https://api.$host/query?series_type=Comic&perPage=$perPage&page=$page${if (query.isNotBlank()) "&query_string=$enc" else ""}")
                add("$cleanBase/api/query?series_type=Comic&perPage=$perPage&page=$page${if (query.isNotBlank()) "&query_string=$enc" else ""}")
                add("$cleanBase/wp-json/wp/v2/wp-manga?per_page=${perPage.coerceAtMost(100)}&page=$page${if (query.isNotBlank()) "&search=$enc" else ""}")
                add("$cleanBase/api/comics?page=$page${if (query.isNotBlank()) "&q=$enc" else ""}")
                add("$cleanBase/api/series?page=$page${if (query.isNotBlank()) "&q=$enc" else ""}")
            }.distinct()

            var lastCode = 0
            var lastUrl = cleanBase
            var lastContentType = ""
            var lastSnippet = ""
            var lastFailureCategory = FetchFailureCategory.NONE
            var sawCloudflare = false
            val diagnostics = mutableListOf<String>()

            for (apiUrl in apiUrls) {
                try {
                    val resp = executeGet(
                        apiUrl,
                        preferJson = true,
                        referer = cleanBase,
                        strictPaginationSource = source,
                        trackAsSmartSearch = query.isNotBlank(),
                        smartSearchGenerationId = smartSearchGenerationId
                    )
                    val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                    lastCode = resp.code
                    lastUrl = resp.finalUrl
                    lastContentType = resp.contentType
                    lastSnippet = cls.snippet
                    if (cls.isCloudflareChallenge) {
                        sawCloudflare = true
                        lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                        break
                    }
                    if (cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429) {
                        lastFailureCategory = FetchFailureCategory.RATE_LIMITED_429
                        break
                    }
                    val trimmed = resp.body.trimStart()
                    if (resp.code in 200..299 && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
                        val rawDrafts = extractJsonCatalog(trimmed, source, cleanBase)
                            .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                        if (rawDrafts.isEmpty()) {
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                                httpCode = resp.code, endpointUrl = resp.finalUrl, finalUrl = resp.finalUrl,
                                contentType = resp.contentType, responseSnippet = cls.snippet
                            )
                        }
                        val (valid, rejected) = applySeriesQualityGate(rawDrafts)
                        val filtered = filterCatalogDrafts(valid, query, targetGenre, lightweightSearch)
                        val meta = extractJsonPaginationInfo(trimmed)
                        if (page > 1 && meta.currentPage in 1 until page) {
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = rawDrafts.size,
                                pageFingerprint = computeCatalogFingerprint(rawDrafts),
                                status = PageStatus.PAGINATION_LOOP,
                                errorMessage = "Server mengabaikan parameter halaman (tetap Hal. ${meta.currentPage}).",
                                httpCode = resp.code, endpointUrl = resp.finalUrl, finalUrl = resp.finalUrl,
                                contentType = resp.contentType, responseSnippet = cls.snippet,
                                rejectedJunkCount = rejected,
                                currentCursorLabel = FetchCursor.PageNumber(page).displayPageLabel()
                            )
                        }
                        val (resolvedNext, unsafeErr) = if (resp.totalPagesHeader != null && page >= resp.totalPagesHeader) {
                            null to null
                        } else {
                            resolveNextCursorFromJsonMeta(meta, page, source)
                        }
                        val finalStatus = when {
                            unsafeErr != null -> PageStatus.EXHAUSTED
                            resolvedNext == null -> PageStatus.EXHAUSTED
                            else -> PageStatus.HAS_NEXT
                        }
                        return CatalogPageResult(
                            sourceId = source.id,
                            sourceName = source.name,
                            items = filtered,
                            nextCursor = if (unsafeErr != null) null else resolvedNext,
                            rawItemCount = rawDrafts.size,
                            pageFingerprint = computeCatalogFingerprint(rawDrafts),
                            status = finalStatus,
                            errorMessage = unsafeErr.orEmpty(),
                            httpCode = resp.code,
                            endpointUrl = resp.finalUrl,
                            finalUrl = resp.finalUrl,
                            contentType = resp.contentType,
                            responseSnippet = cls.snippet,
                            rejectedJunkCount = rejected
                        )
                    } else if (resp.code != 404) {
                        lastFailureCategory = cls.failureCategory
                        diagnostics.add("${apiUrl.substringAfter(host).take(32)}: HTTP ${resp.code}")
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    diagnostics.add("${apiUrl.substringAfter(host).take(32)}: ${e::class.java.simpleName}")
                }
            }

            // 2. HTML listing fallback for this single page
            if (!sawCloudflare && lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429) {
                val htmlPages = when {
                    lightweightSearch -> listOf("$cleanBase/search?q=$enc", "$cleanBase/?s=$enc", "$cleanBase/series?search=$enc")
                    hasGenreFilter -> listOfNotNull(
                        if (page > 1) "$cleanBase/comics?genre=$genreSlug&page=$page" else "$cleanBase/comics?genre=$genreSlug",
                        if (page > 1) "$cleanBase/series?genre=$genreSlug&page=$page" else "$cleanBase/series?genre=$genreSlug",
                        "$cleanBase/manga-genre/$genreSlug/page/$page/"
                    )
                    else -> listOfNotNull(
                        "$cleanBase/series?page=$page",
                        "$cleanBase/comics?page=$page",
                        if (page == 1) cleanBase else null
                    )
                }.distinct()

                for (pageUrl in htmlPages) {
                    try {
                        val pageResp = executeGet(pageUrl, preferJson = false, referer = cleanBase, strictPaginationSource = source)
                        val cls = classifyHttpResponse(pageResp.code, pageResp.body, pageResp.contentType, pageResp.cfMitigated, pageResp.finalUrl)
                        lastCode = pageResp.code
                        lastUrl = pageResp.finalUrl
                        lastContentType = pageResp.contentType
                        lastSnippet = cls.snippet
                        if (cls.isCloudflareChallenge) {
                            sawCloudflare = true
                            lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                            break
                        }
                        if (pageResp.code !in 200..299 || pageResp.body.isBlank()) {
                            if (lastFailureCategory == FetchFailureCategory.NONE) lastFailureCategory = cls.failureCategory
                            continue
                        }
                        val trimmed = pageResp.body.trimStart()
                        val (drafts, rejected) = if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                            applySeriesQualityGate(extractJsonCatalog(trimmed, source, cleanBase).filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) })
                        } else {
                            extractDraftsFromHtmlPayload(pageResp.body, source, cleanBase)
                        }
                        if (drafts.isEmpty() && page > 1) {
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                                httpCode = pageResp.code, endpointUrl = pageResp.finalUrl, rejectedJunkCount = rejected
                            )
                        }
                        if (drafts.isNotEmpty()) {
                            val filtered = filterCatalogDrafts(drafts, query, targetGenre, lightweightSearch)
                            return CatalogPageResult(
                                sourceId = source.id,
                                sourceName = source.name,
                                items = filtered,
                                nextCursor = FetchCursor.PageNumber(page + 1),
                                rawItemCount = drafts.size,
                                pageFingerprint = computeCatalogFingerprint(drafts),
                                status = PageStatus.HAS_NEXT,
                                httpCode = pageResp.code,
                                endpointUrl = pageResp.finalUrl,
                                finalUrl = pageResp.finalUrl,
                                contentType = pageResp.contentType,
                                responseSnippet = cls.snippet,
                                rejectedJunkCount = rejected
                            )
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                    }
                }
            }

            // 3. RSS (page 1 only, non-search)
            if (!lightweightSearch && page == 1 && !sawCloudflare && lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429) {
                runCatching {
                    val rssResp = executeGet("$cleanBase/feed", preferJson = false, referer = cleanBase, strictPaginationSource = source)
                    if (rssResp.code in 200..299 && rssResp.body.isNotBlank()) {
                        val raw = parseRssFeed(rssResp.body, source, cleanBase)
                        if (raw.isNotEmpty()) {
                            val (valid, rejected) = applySeriesQualityGate(raw)
                            val filtered = filterCatalogDrafts(valid, query, targetGenre, false)
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = filtered,
                                nextCursor = null, rawItemCount = raw.size,
                                pageFingerprint = computeCatalogFingerprint(raw), status = PageStatus.EXHAUSTED,
                                httpCode = rssResp.code, endpointUrl = rssResp.finalUrl, rejectedJunkCount = rejected
                            )
                        }
                    }
                }
            }

            // 4. WebView fallback for JS-rendered page (only when fallbackPolicy allows)
            if (fallbackPolicy == CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW &&
                !sawCloudflare && lastFailureCategory != FetchFailureCategory.CLOUDFLARE_CHALLENGE &&
                lastFailureCategory != FetchFailureCategory.ACCESS_DENIED_403 &&
                lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429 &&
                webViewSnapshotProvider != null
            ) {
                val webUrls = if (query.isNotBlank()) {
                    listOf("$cleanBase/series?search=$enc", "$cleanBase/search?q=$enc")
                } else {
                    listOf("$cleanBase/series?page=$page", if (page == 1) cleanBase else "$cleanBase/comics?page=$page")
                }.distinct()
                val (captured, sawCfInWebView) = captureCatalogViaWebView(
                    urlCandidates = webUrls, source = source, baseUrl = cleanBase, query = query,
                    targetGenre = targetGenre, lightweightSearch = lightweightSearch, maxItemsPerSource = maxItemsHint
                )
                if (captured.isNotEmpty()) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, items = captured,
                        nextCursor = FetchCursor.PageNumber(page + 1), rawItemCount = captured.size,
                        pageFingerprint = computeCatalogFingerprint(captured), status = PageStatus.HAS_NEXT,
                        httpCode = 200, endpointUrl = webUrls.first(), finalUrl = webUrls.first()
                    )
                } else if (sawCfInWebView) {
                    sawCloudflare = true
                    lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                }
            }

            if (lastCode in 200..299 && !sawCloudflare) {
                return CatalogPageResult(
                    sourceId = source.id, sourceName = source.name, items = emptyList(),
                    nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                    httpCode = lastCode, endpointUrl = lastUrl
                )
            }

            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = when {
                    sawCloudflare -> "Diblokir proteksi Cloudflare / anti-bot (HTTP $lastCode)."
                    lastCode == 404 -> "Halaman/API tidak ditemukan (HTTP 404)."
                    lastCode > 0 -> "Situs mengembalikan HTTP $lastCode."
                    else -> "Tidak dapat terhubung ke $host."
                },
                errorDetail = diagnostics.take(3).joinToString(" · "),
                httpCode = lastCode,
                endpointUrl = lastUrl,
                finalUrl = lastUrl,
                contentType = lastContentType,
                responseSnippet = lastSnippet,
                failureCategory = if (sawCloudflare) FetchFailureCategory.CLOUDFLARE_CHALLENGE else lastFailureCategory
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            CatalogPageResult(
                sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = "Gagal memuat ${source.name}.", errorDetail = formatExceptionDetail(e),
                endpointUrl = cleanBase, failureCategory = FetchFailureCategory.NETWORK_ERROR
            )
        }
    }

    private suspend fun fetchHeanCmsPage(
        source: ManhwaSource,
        cursor: FetchCursor?,
        query: String,
        targetGenre: String,
        maxItemsHint: Int,
        lightweightSearch: Boolean,
        fallbackPolicy: CatalogFallbackPolicy = CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW,
        smartSearchGenerationId: Long = 0L
    ): CatalogPageResult {
        val page = cursor?.approxPageNumber()?.coerceAtLeast(1) ?: 1
        val cleanBase = normalizeBaseUrl(source.baseUrl)
        return try {
            val host = URI(cleanBase).host ?: return CatalogPageResult(
                sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = "URL tidak valid.", endpointUrl = source.baseUrl
            )
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            val qSuffix = if (query.isNotBlank()) "&query_string=$enc" else ""
            val isValir = source.id.equals("src_valirscan", true) || host.contains("valirscans", true)
            val perPage = if (lightweightSearch) DEFAULT_SEARCH_PER_PAGE else 30

            val baseApiCandidates = buildList {
                if (isValir) {
                    add("$cleanBase/api/query")
                    add("$cleanBase/api/posts")
                    if (query.isNotBlank()) add("$cleanBase/api/search")
                } else {
                    add(if (host.startsWith("api.")) "$cleanBase/query" else "https://api.$host/query")
                    add("$cleanBase/api/query")
                }
            }.distinct()

            var lastCode = 0
            var lastUrl = cleanBase
            var lastContentType = ""
            var lastSnippet = ""
            var lastFailureCategory = FetchFailureCategory.NONE
            var totalRejectedJunk = 0
            var stopAllEndpoints = false
            val diagnostics = mutableListOf<String>()

            if (cursor is FetchCursor.NextUrl) {
                val resp = executeGet(cursor.url, preferJson = true, referer = cleanBase, strictPaginationSource = source)
                val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                val trimmed = resp.body.trimStart()
                if (cls.isCloudflareChallenge || cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429 ||
                    resp.code !in 200..299 || (!trimmed.startsWith("{") && !trimmed.startsWith("["))
                ) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                        errorMessage = "HTTP ${resp.code} dari ${source.name}", httpCode = resp.code,
                        endpointUrl = resp.finalUrl, failureCategory = cls.failureCategory
                    )
                }
                val rawDrafts = extractJsonCatalog(trimmed, source, cleanBase)
                    .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                if (rawDrafts.isEmpty()) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, items = emptyList(),
                        nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                        httpCode = resp.code, endpointUrl = resp.finalUrl
                    )
                }
                val (valid, rejectedNow) = applySeriesQualityGate(rawDrafts)
                val filtered = filterCatalogDrafts(valid, query, targetGenre, lightweightSearch)
                val meta = extractJsonPaginationInfo(trimmed)
                val (nextC, unsafeErr) = resolveNextCursorFromJsonMeta(meta, page, source)
                return CatalogPageResult(
                    sourceId = source.id, sourceName = source.name, items = filtered,
                    nextCursor = if (unsafeErr != null) null else nextC, rawItemCount = rawDrafts.size,
                    pageFingerprint = computeCatalogFingerprint(rawDrafts),
                    status = if (unsafeErr != null || nextC == null) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                    errorMessage = unsafeErr.orEmpty(), httpCode = resp.code, endpointUrl = resp.finalUrl,
                    rejectedJunkCount = rejectedNow
                )
            }

            for (apiBase in baseApiCandidates) {
                if (stopAllEndpoints) break
                val shortLabel = apiBase.removePrefix("https://").removePrefix("http://").take(38)
                val url = when {
                    apiBase.endsWith("/api/search") -> "$apiBase?q=$enc&page=$page&perPage=$perPage"
                    apiBase.endsWith("/posts") -> {
                        val qParam = if (query.isNotBlank()) "&searchTerm=$enc&q=$enc" else ""
                        "$apiBase?page=$page&perPage=$perPage&isNovel=false$qParam"
                    }
                    isValir -> {
                        val qParam = if (query.isNotBlank()) "&query_string=$enc&searchTerm=$enc&q=$enc" else ""
                        "$apiBase?series_type=Comic&isNovel=false&perPage=$perPage&page=$page&order=desc&orderBy=latest$qParam"
                    }
                    else -> "$apiBase?series_type=Comic&perPage=$perPage&page=$page&order=desc&orderBy=latest$qSuffix"
                }
                try {
                    val resp = executeGet(
                        url,
                        preferJson = true,
                        referer = cleanBase,
                        strictPaginationSource = source,
                        trackAsSmartSearch = query.isNotBlank(),
                        smartSearchGenerationId = smartSearchGenerationId
                    )
                    val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                    lastCode = resp.code
                    lastUrl = resp.finalUrl
                    lastContentType = resp.contentType
                    lastSnippet = cls.snippet
                    if (cls.isCloudflareChallenge) {
                        lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                        diagnostics.add("$shortLabel: HTTP ${resp.code} (CF)")
                        stopAllEndpoints = true
                        break
                    }
                    if (cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429) {
                        lastFailureCategory = FetchFailureCategory.RATE_LIMITED_429
                        diagnostics.add("$shortLabel: HTTP 429")
                        stopAllEndpoints = true
                        break
                    }
                    val trimmed = resp.body.trimStart()
                    val validJson = resp.code in 200..299 && (trimmed.startsWith("{") || trimmed.startsWith("[")) &&
                        runCatching {
                            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
                            true
                        }.getOrDefault(false)
                    if (validJson) {
                        val rawDrafts = extractJsonCatalog(trimmed, source, cleanBase)
                            .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                        if (rawDrafts.isEmpty()) {
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                                httpCode = resp.code, endpointUrl = resp.finalUrl, finalUrl = resp.finalUrl,
                                contentType = resp.contentType, responseSnippet = cls.snippet
                            )
                        }
                        val (drafts, rejectedNow) = applySeriesQualityGate(rawDrafts)
                        totalRejectedJunk += rejectedNow
                        val filtered = filterCatalogDrafts(drafts, query, targetGenre, lightweightSearch)
                        if (lightweightSearch && query.isNotBlank() && filtered.isEmpty()) {
                            diagnostics.add("$shortLabel: tidak cocok '$query'")
                            continue
                        }
                        val meta = extractJsonPaginationInfo(trimmed)
                        if (page > 1 && meta.currentPage in 1 until page) {
                            return CatalogPageResult(
                                sourceId = source.id,
                                sourceName = source.name,
                                items = emptyList(),
                                nextCursor = null,
                                rawItemCount = rawDrafts.size,
                                pageFingerprint = computeCatalogFingerprint(rawDrafts),
                                status = PageStatus.PAGINATION_LOOP,
                                errorMessage = "Server mengabaikan parameter halaman (tetap Hal. ${meta.currentPage}).",
                                httpCode = resp.code,
                                endpointUrl = resp.finalUrl,
                                finalUrl = resp.finalUrl,
                                contentType = resp.contentType,
                                responseSnippet = cls.snippet,
                                rejectedJunkCount = totalRejectedJunk,
                                currentCursorLabel = FetchCursor.PageNumber(page).displayPageLabel()
                            )
                        }
                        val (nextC, unsafeErr) = resolveNextCursorFromJsonMeta(meta, page, source)
                        return CatalogPageResult(
                            sourceId = source.id,
                            sourceName = source.name,
                            items = filtered,
                            nextCursor = if (unsafeErr != null) null else nextC,
                            rawItemCount = rawDrafts.size,
                            pageFingerprint = computeCatalogFingerprint(rawDrafts),
                            status = if (unsafeErr != null || nextC == null) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                            errorMessage = unsafeErr.orEmpty(),
                            httpCode = resp.code,
                            endpointUrl = resp.finalUrl,
                            finalUrl = resp.finalUrl,
                            contentType = resp.contentType,
                            responseSnippet = cls.snippet,
                            rejectedJunkCount = totalRejectedJunk,
                            currentCursorLabel = FetchCursor.PageNumber(page).displayPageLabel()
                        )
                    } else {
                        lastFailureCategory = cls.failureCategory
                        diagnostics.add("$shortLabel: HTTP ${resp.code}")
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    lastFailureCategory = FetchFailureCategory.NETWORK_ERROR
                    diagnostics.add("$shortLabel: ${e::class.java.simpleName}")
                }
            }

            // Fallback A: single-page HTML
            if (!stopAllEndpoints && lastFailureCategory != FetchFailureCategory.CLOUDFLARE_CHALLENGE &&
                lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429
            ) {
                val htmlUrls = if (query.isNotBlank()) {
                    buildList {
                        if (isValir) {
                            add("$cleanBase/comics?search=$enc")
                            add("$cleanBase/comics?q=$enc")
                        }
                        add("$cleanBase/series?q=$enc")
                        add("$cleanBase/series?search=$enc")
                        add("$cleanBase/search?q=$enc")
                    }
                } else {
                    listOfNotNull(
                        "$cleanBase/series?page=$page",
                        "$cleanBase/comics?page=$page",
                        if (page == 1) cleanBase else null
                    )
                }.distinct()

                for (htmlUrl in htmlUrls) {
                    try {
                        val resp = executeGet(htmlUrl, preferJson = false, referer = cleanBase, strictPaginationSource = source)
                        val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                        lastCode = resp.code
                        lastUrl = resp.finalUrl
                        lastContentType = resp.contentType
                        lastSnippet = cls.snippet
                        if (cls.isCloudflareChallenge) {
                            lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                            stopAllEndpoints = true
                            break
                        }
                        if (cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429) {
                            lastFailureCategory = FetchFailureCategory.RATE_LIMITED_429
                            stopAllEndpoints = true
                            break
                        }
                        if (resp.code in 200..299 && resp.body.isNotBlank()) {
                            val (drafts, rejectedNow) = extractDraftsFromHtmlPayload(resp.body, source, cleanBase)
                            totalRejectedJunk += rejectedNow
                            if (drafts.isEmpty() && page > 1) {
                                return CatalogPageResult(
                                    sourceId = source.id, sourceName = source.name, items = emptyList(),
                                    nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                                    httpCode = resp.code, endpointUrl = resp.finalUrl, rejectedJunkCount = totalRejectedJunk
                                )
                            }
                            if (drafts.isNotEmpty()) {
                                val filtered = filterCatalogDrafts(drafts, query, targetGenre, lightweightSearch)
                                return CatalogPageResult(
                                    sourceId = source.id, sourceName = source.name, items = filtered,
                                    nextCursor = FetchCursor.PageNumber(page + 1), rawItemCount = drafts.size,
                                    pageFingerprint = computeCatalogFingerprint(drafts), status = PageStatus.HAS_NEXT,
                                    httpCode = resp.code, endpointUrl = resp.finalUrl, finalUrl = resp.finalUrl,
                                    contentType = resp.contentType, responseSnippet = cls.snippet,
                                    rejectedJunkCount = totalRejectedJunk
                                )
                            }
                        } else if (resp.code != 404) {
                            lastFailureCategory = cls.failureCategory
                            diagnostics.add("${htmlUrl.removePrefix(cleanBase)}: HTTP ${resp.code}")
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        lastFailureCategory = FetchFailureCategory.NETWORK_ERROR
                    }
                }
            }

            // Fallback B: Background WebView Interceptor for 1 page (only when fallbackPolicy allows)
            if (fallbackPolicy == CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW &&
                !stopAllEndpoints &&
                lastFailureCategory != FetchFailureCategory.CLOUDFLARE_CHALLENGE &&
                lastFailureCategory != FetchFailureCategory.ACCESS_DENIED_403 &&
                lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429 &&
                webViewSnapshotProvider != null
            ) {
                val webCandidates = if (query.isNotBlank()) {
                    listOf("$cleanBase/comics?search=$enc", "$cleanBase/series?q=$enc", "$cleanBase/series?search=$enc")
                } else {
                    listOfNotNull("$cleanBase/series?page=$page", if (page == 1) cleanBase else "$cleanBase/comics?page=$page")
                }.distinct()
                val (captured, sawCfInWebView) = captureCatalogViaWebView(
                    urlCandidates = webCandidates, source = source, baseUrl = cleanBase, query = query,
                    targetGenre = targetGenre, lightweightSearch = lightweightSearch, maxItemsPerSource = maxItemsHint
                )
                if (captured.isNotEmpty()) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, items = captured,
                        nextCursor = FetchCursor.PageNumber(page + 1), rawItemCount = captured.size,
                        pageFingerprint = computeCatalogFingerprint(captured), status = PageStatus.HAS_NEXT,
                        httpCode = 200, endpointUrl = webCandidates.first(), finalUrl = webCandidates.first(),
                        rejectedJunkCount = totalRejectedJunk
                    )
                } else if (sawCfInWebView) {
                    lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                    lastCode = 403
                }
            }

            val resolvedCategory = when {
                lastFailureCategory != FetchFailureCategory.NONE -> lastFailureCategory
                lastCode == 429 -> FetchFailureCategory.RATE_LIMITED_429
                lastCode == 403 -> FetchFailureCategory.ACCESS_DENIED_403
                lastCode == 404 -> FetchFailureCategory.ENDPOINT_NOT_FOUND_404
                lastCode in 500..599 -> FetchFailureCategory.SERVER_ERROR_5XX
                else -> FetchFailureCategory.NETWORK_ERROR
            }
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = when (resolvedCategory) {
                    FetchFailureCategory.CLOUDFLARE_CHALLENGE -> "Perlu verifikasi WebView / Cloudflare (HTTP $lastCode)"
                    FetchFailureCategory.RATE_LIMITED_429 -> "Rate limit (HTTP 429) — coba beberapa saat lagi"
                    FetchFailureCategory.ACCESS_DENIED_403 -> "Akses ditolak situs (HTTP 403)"
                    FetchFailureCategory.ENDPOINT_NOT_FOUND_404 -> "Jalur API & halaman katalog ${source.name} tidak tersedia (HTTP 404)"
                    FetchFailureCategory.SERVER_ERROR_5XX -> "Server ${source.name} bermasalah (HTTP $lastCode)"
                    else -> if (lastCode > 0) "HTTP $lastCode dari ${source.name}" else "Tidak dapat terhubung ke ${source.name}"
                },
                errorDetail = diagnostics.take(5).joinToString(" · "),
                httpCode = lastCode,
                endpointUrl = lastUrl,
                finalUrl = lastUrl,
                contentType = lastContentType,
                responseSnippet = lastSnippet,
                rejectedJunkCount = totalRejectedJunk,
                failureCategory = resolvedCategory
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            CatalogPageResult(
                sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = if (e is SocketTimeoutException) "Timeout" else "Gagal memuat ${source.name}",
                errorDetail = formatExceptionDetail(e), endpointUrl = cleanBase,
                failureCategory = FetchFailureCategory.NETWORK_ERROR
            )
        }
    }

    private suspend fun fetchIkenCmsPage(
        source: ManhwaSource,
        cursor: FetchCursor?,
        query: String,
        targetGenre: String,
        maxItemsHint: Int,
        lightweightSearch: Boolean,
        fallbackPolicy: CatalogFallbackPolicy = CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW,
        smartSearchGenerationId: Long = 0L
    ): CatalogPageResult {
        val page = cursor?.approxPageNumber()?.coerceAtLeast(1) ?: 1
        val cleanBase = normalizeBaseUrl(source.baseUrl)
        return try {
            val host = URI(cleanBase).host ?: return CatalogPageResult(
                sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = "URL tidak valid.", endpointUrl = source.baseUrl
            )
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            val perPage = if (lightweightSearch) DEFAULT_SEARCH_PER_PAGE else 30

            val endpoints = listOf(
                "$cleanBase/api/posts",
                "$cleanBase/api/query",
                if (!host.startsWith("api.")) "https://api.$host/api/posts" else ""
            ).filter { it.isNotBlank() }.distinct()

            var lastCode = 0
            var lastUrl = cleanBase
            var lastContentType = ""
            var lastSnippet = ""
            var lastFailureCategory = FetchFailureCategory.NONE
            var totalRejectedJunk = 0
            var stopAllEndpoints = false
            val diagnostics = mutableListOf<String>()

            if (cursor is FetchCursor.NextUrl) {
                val resp = executeGet(cursor.url, preferJson = true, referer = cleanBase, strictPaginationSource = source)
                val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                val trimmed = resp.body.trimStart()
                if (cls.isCloudflareChallenge || cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429 ||
                    resp.code !in 200..299 || (!trimmed.startsWith("{") && !trimmed.startsWith("["))
                ) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                        errorMessage = "HTTP ${resp.code} dari ${source.name}", httpCode = resp.code,
                        endpointUrl = resp.finalUrl, failureCategory = cls.failureCategory
                    )
                }
                val rawDrafts = extractJsonCatalog(trimmed, source, cleanBase)
                    .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                if (rawDrafts.isEmpty()) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, items = emptyList(),
                        nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                        httpCode = resp.code, endpointUrl = resp.finalUrl
                    )
                }
                val (valid, rejectedNow) = applySeriesQualityGate(rawDrafts)
                val filtered = filterCatalogDrafts(valid, query, targetGenre, lightweightSearch)
                val meta = extractJsonPaginationInfo(trimmed)
                val (nextC, unsafeErr) = resolveNextCursorFromJsonMeta(meta, page, source)
                return CatalogPageResult(
                    sourceId = source.id, sourceName = source.name, items = filtered,
                    nextCursor = if (unsafeErr != null) null else nextC, rawItemCount = rawDrafts.size,
                    pageFingerprint = computeCatalogFingerprint(rawDrafts),
                    status = if (unsafeErr != null || nextC == null) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                    errorMessage = unsafeErr.orEmpty(), httpCode = resp.code, endpointUrl = resp.finalUrl,
                    rejectedJunkCount = rejectedNow
                )
            }

            for (ep in endpoints) {
                if (stopAllEndpoints) break
                val shortLabel = ep.removePrefix("https://").removePrefix("http://").take(38)
                val url = when {
                    ep.endsWith("/posts") -> {
                        val qParam = if (query.isNotBlank()) "&searchTerm=$enc" else ""
                        "$ep?page=$page&perPage=$perPage&isNovel=false$qParam"
                    }
                    else -> {
                        val qParam = if (query.isNotBlank()) "&searchTerm=$enc&query_string=$enc" else ""
                        "$ep?page=$page&perPage=$perPage&isNovel=false&series_type=Comic$qParam"
                    }
                }
                try {
                    val resp = executeGet(
                        url,
                        preferJson = true,
                        referer = cleanBase,
                        strictPaginationSource = source,
                        trackAsSmartSearch = query.isNotBlank(),
                        smartSearchGenerationId = smartSearchGenerationId
                    )
                    val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                    lastCode = resp.code
                    lastUrl = resp.finalUrl
                    lastContentType = resp.contentType
                    lastSnippet = cls.snippet
                    if (cls.isCloudflareChallenge) {
                        lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                        diagnostics.add("$shortLabel: HTTP ${resp.code} (CF)")
                        stopAllEndpoints = true
                        break
                    }
                    if (cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429) {
                        lastFailureCategory = FetchFailureCategory.RATE_LIMITED_429
                        diagnostics.add("$shortLabel: HTTP 429")
                        stopAllEndpoints = true
                        break
                    }
                    val trimmed = resp.body.trimStart()
                    val validJson = resp.code in 200..299 && (trimmed.startsWith("{") || trimmed.startsWith("[")) &&
                        runCatching {
                            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
                            true
                        }.getOrDefault(false)
                    if (validJson) {
                        val rawDrafts = extractJsonCatalog(trimmed, source, cleanBase)
                            .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                        if (rawDrafts.isEmpty()) {
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                                httpCode = resp.code, endpointUrl = resp.finalUrl, finalUrl = resp.finalUrl,
                                contentType = resp.contentType, responseSnippet = cls.snippet
                            )
                        }
                        val (drafts, rejectedNow) = applySeriesQualityGate(rawDrafts)
                        totalRejectedJunk += rejectedNow
                        val filtered = filterCatalogDrafts(drafts, query, targetGenre, lightweightSearch)
                        if (lightweightSearch && query.isNotBlank() && filtered.isEmpty()) {
                            diagnostics.add("$shortLabel: tidak cocok '$query'")
                            continue
                        }
                        val meta = extractJsonPaginationInfo(trimmed)
                        if (page > 1 && meta.currentPage in 1 until page) {
                            return CatalogPageResult(
                                sourceId = source.id,
                                sourceName = source.name,
                                items = emptyList(),
                                nextCursor = null,
                                rawItemCount = rawDrafts.size,
                                pageFingerprint = computeCatalogFingerprint(rawDrafts),
                                status = PageStatus.PAGINATION_LOOP,
                                errorMessage = "Server mengabaikan parameter halaman (tetap Hal. ${meta.currentPage}).",
                                httpCode = resp.code,
                                endpointUrl = resp.finalUrl,
                                finalUrl = resp.finalUrl,
                                contentType = resp.contentType,
                                responseSnippet = cls.snippet,
                                rejectedJunkCount = totalRejectedJunk,
                                currentCursorLabel = FetchCursor.PageNumber(page).displayPageLabel()
                            )
                        }
                        val (nextC, unsafeErr) = resolveNextCursorFromJsonMeta(meta, page, source)
                        return CatalogPageResult(
                            sourceId = source.id, sourceName = source.name, items = filtered,
                            nextCursor = if (unsafeErr != null) null else nextC, rawItemCount = rawDrafts.size,
                            pageFingerprint = computeCatalogFingerprint(rawDrafts),
                            status = if (unsafeErr != null || nextC == null) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                            errorMessage = unsafeErr.orEmpty(), httpCode = resp.code, endpointUrl = resp.finalUrl,
                            finalUrl = resp.finalUrl, contentType = resp.contentType, responseSnippet = cls.snippet,
                            rejectedJunkCount = totalRejectedJunk,
                            currentCursorLabel = FetchCursor.PageNumber(page).displayPageLabel()
                        )
                    } else {
                        lastFailureCategory = cls.failureCategory
                        diagnostics.add("$shortLabel: HTTP ${resp.code}")
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    lastFailureCategory = FetchFailureCategory.NETWORK_ERROR
                    diagnostics.add("$shortLabel: ${e::class.java.simpleName}")
                }
            }

            // Fallback A: HTML
            if (!stopAllEndpoints && lastFailureCategory != FetchFailureCategory.CLOUDFLARE_CHALLENGE &&
                lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429
            ) {
                val htmlUrls = if (query.isNotBlank()) {
                    listOf("$cleanBase/series?search=$enc", "$cleanBase/series?q=$enc", "$cleanBase/search?q=$enc")
                } else {
                    listOfNotNull("$cleanBase/series?page=$page", if (page == 1) cleanBase else "$cleanBase/comics?page=$page")
                }.distinct()
                for (htmlUrl in htmlUrls) {
                    try {
                        val resp = executeGet(htmlUrl, preferJson = false, referer = cleanBase, strictPaginationSource = source)
                        val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                        lastCode = resp.code
                        lastUrl = resp.finalUrl
                        lastContentType = resp.contentType
                        lastSnippet = cls.snippet
                        if (cls.isCloudflareChallenge) {
                            lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                            stopAllEndpoints = true
                            break
                        }
                        if (resp.code in 200..299 && resp.body.isNotBlank()) {
                            val (drafts, rejectedNow) = extractDraftsFromHtmlPayload(resp.body, source, cleanBase)
                            totalRejectedJunk += rejectedNow
                            if (drafts.isEmpty() && page > 1) {
                                return CatalogPageResult(
                                    sourceId = source.id, sourceName = source.name, items = emptyList(),
                                    nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                                    httpCode = resp.code, endpointUrl = resp.finalUrl, rejectedJunkCount = totalRejectedJunk
                                )
                            }
                            if (drafts.isNotEmpty()) {
                                val filtered = filterCatalogDrafts(drafts, query, targetGenre, lightweightSearch)
                                return CatalogPageResult(
                                    sourceId = source.id, sourceName = source.name, items = filtered,
                                    nextCursor = FetchCursor.PageNumber(page + 1), rawItemCount = drafts.size,
                                    pageFingerprint = computeCatalogFingerprint(drafts), status = PageStatus.HAS_NEXT,
                                    httpCode = resp.code, endpointUrl = resp.finalUrl, finalUrl = resp.finalUrl,
                                    contentType = resp.contentType, responseSnippet = cls.snippet,
                                    rejectedJunkCount = totalRejectedJunk
                                )
                            }
                        } else if (resp.code != 404) {
                            lastFailureCategory = cls.failureCategory
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                    }
                }
            }

            // Fallback B: WebView (only when fallbackPolicy allows)
            if (fallbackPolicy == CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW &&
                !stopAllEndpoints &&
                lastFailureCategory != FetchFailureCategory.CLOUDFLARE_CHALLENGE &&
                lastFailureCategory != FetchFailureCategory.ACCESS_DENIED_403 &&
                lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429 &&
                webViewSnapshotProvider != null
            ) {
                val webCandidates = if (query.isNotBlank()) {
                    listOf("$cleanBase/series?search=$enc", "$cleanBase/search?q=$enc")
                } else {
                    listOfNotNull("$cleanBase/series?page=$page", if (page == 1) cleanBase else null)
                }.distinct()
                val (captured, sawCfInWebView) = captureCatalogViaWebView(
                    urlCandidates = webCandidates, source = source, baseUrl = cleanBase, query = query,
                    targetGenre = targetGenre, lightweightSearch = lightweightSearch, maxItemsPerSource = maxItemsHint
                )
                if (captured.isNotEmpty()) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, items = captured,
                        nextCursor = FetchCursor.PageNumber(page + 1), rawItemCount = captured.size,
                        pageFingerprint = computeCatalogFingerprint(captured), status = PageStatus.HAS_NEXT,
                        httpCode = 200, endpointUrl = webCandidates.first(), rejectedJunkCount = totalRejectedJunk
                    )
                } else if (sawCfInWebView) {
                    lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                    lastCode = 403
                }
            }

            val resolvedCategory = when {
                lastFailureCategory != FetchFailureCategory.NONE -> lastFailureCategory
                lastCode == 429 -> FetchFailureCategory.RATE_LIMITED_429
                lastCode == 403 -> FetchFailureCategory.ACCESS_DENIED_403
                lastCode == 404 -> FetchFailureCategory.ENDPOINT_NOT_FOUND_404
                lastCode in 500..599 -> FetchFailureCategory.SERVER_ERROR_5XX
                else -> FetchFailureCategory.NETWORK_ERROR
            }
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = when (resolvedCategory) {
                    FetchFailureCategory.CLOUDFLARE_CHALLENGE -> "Perlu verifikasi WebView / Cloudflare (HTTP $lastCode)"
                    FetchFailureCategory.RATE_LIMITED_429 -> "Rate limit (HTTP 429) — coba beberapa saat lagi"
                    FetchFailureCategory.ACCESS_DENIED_403 -> "Akses ditolak situs (HTTP 403)"
                    FetchFailureCategory.ENDPOINT_NOT_FOUND_404 -> "Endpoint IkenCMS API tidak ditemukan (HTTP 404)"
                    FetchFailureCategory.SERVER_ERROR_5XX -> "Server ${source.name} bermasalah (HTTP $lastCode)"
                    else -> if (lastCode > 0) "HTTP $lastCode dari API ${source.name}" else "Tidak dapat terhubung ke API ${source.name}"
                },
                errorDetail = diagnostics.take(5).joinToString(" · "),
                httpCode = lastCode,
                endpointUrl = lastUrl,
                finalUrl = lastUrl,
                contentType = lastContentType,
                responseSnippet = lastSnippet,
                rejectedJunkCount = totalRejectedJunk,
                failureCategory = resolvedCategory
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            CatalogPageResult(
                sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = if (e is SocketTimeoutException) "Timeout" else "Gagal memuat ${source.name}",
                errorDetail = formatExceptionDetail(e), endpointUrl = cleanBase,
                failureCategory = FetchFailureCategory.NETWORK_ERROR
            )
        }
    }

    private suspend fun fetchAsuraNextPage(
        source: ManhwaSource,
        cursor: FetchCursor?,
        query: String,
        targetGenre: String,
        maxItemsHint: Int,
        lightweightSearch: Boolean,
        fallbackPolicy: CatalogFallbackPolicy = CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW,
        smartSearchGenerationId: Long = 0L
    ): CatalogPageResult {
        val page = cursor?.approxPageNumber()?.coerceAtLeast(1) ?: 1
        val primaryBase = normalizeBaseUrl(source.baseUrl).ifBlank { "https://asurascans.com" }
        val baseCandidates = buildList {
            add(primaryBase)
            if (primaryBase.contains("asurascans.com", ignoreCase = true)) {
                add("https://asuracomic.net")
            } else if (primaryBase.contains("asuracomic.net", ignoreCase = true)) {
                add("https://asurascans.com")
            }
        }.distinct()
        return try {
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            var lastCode = 0
            var lastUrl = primaryBase
            var lastContentType = ""
            var lastSnippet = ""
            var lastFailureCategory = FetchFailureCategory.NONE
            var totalRejectedJunk = 0
            var sawCloudflare = false
            var sawRateLimit = false
            val diagnostics = mutableListOf<String>()

            // 0. Probe Asurascan official JSON API for 1 page
            val apiBase = if (primaryBase.contains("localhost", true) || primaryBase.contains("127.0.0.1")) {
                primaryBase
            } else {
                "https://asurascans.com"
            }
            val apiPerPage = if (lightweightSearch) maxItemsHint.coerceIn(15, 30) else 30
            val apiUrl = if (cursor is FetchCursor.NextUrl) {
                cursor.url
            } else if (query.isNotBlank()) {
                "$apiBase/api/series?page=$page&limit=$apiPerPage&search=$enc"
            } else {
                "$apiBase/api/series?page=$page&limit=$apiPerPage"
            }
            val apiResp = runCatching {
                executeGet(
                    apiUrl,
                    preferJson = true,
                    referer = apiBase,
                    strictPaginationSource = source,
                    trackAsSmartSearch = query.isNotBlank(),
                    smartSearchGenerationId = smartSearchGenerationId
                )
            }.getOrNull()
            if (apiResp != null) {
                val apiCls = classifyHttpResponse(apiResp.code, apiResp.body, apiResp.contentType, apiResp.cfMitigated, apiResp.finalUrl)
                lastCode = apiResp.code
                lastUrl = apiResp.finalUrl
                lastContentType = apiResp.contentType
                lastSnippet = apiCls.snippet
                val trimmed = apiResp.body.trimStart()
                if (apiResp.code in 200..299 && trimmed.startsWith("{")) {
                    val root = runCatching { JSONObject(trimmed) }.getOrNull()
                    val dataArr = root?.optJSONArray("data")
                    if (dataArr != null) {
                        if (dataArr.length() == 0) {
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                                httpCode = apiResp.code, endpointUrl = apiResp.finalUrl
                            )
                        }
                        val rawDrafts = mutableListOf<FetchedManhwaDraft>()
                        for (i in 0 until dataArr.length()) {
                            val obj = dataArr.optJSONObject(i) ?: continue
                            val rawSlug = optCleanString(obj, "slug").trim().trim('/')
                            val title = optCleanString(obj, "title")
                            if (rawSlug.isBlank() || title.isBlank()) continue
                            val coverUrl = resolveMediaCoverUrl(
                                optCleanString(obj, "cover_url")
                                    .ifBlank { optCleanString(obj, "cover") }
                                    .ifBlank { optCleanString(obj, "thumbnail") }
                                    .ifBlank { optCleanString(obj, "featured_image") }
                                    .ifBlank { optCleanString(obj, "poster") }
                                    .ifBlank { optCleanString(obj, "thumb") },
                                apiBase
                            )
                            val seriesType = optCleanString(obj, "type").lowercase()
                            val desc = cleanSynopsisText(optCleanString(obj, "description").ifBlank { optCleanString(obj, "synopsis") }).take(1600)
                            val tags = buildList {
                                val gArr = obj.optJSONArray("genres") ?: obj.optJSONArray("tags") ?: JSONArray()
                                for (g in 0 until gArr.length()) {
                                    val elem = gArr.opt(g)
                                    val label = when (elem) {
                                        is JSONObject -> optCleanString(elem, "name")
                                        is String -> elem.trim()
                                        else -> ""
                                    }
                                    if (label.isNotBlank()) add(label)
                                }
                            }
                            val seriesUrl = "$apiBase/comics/$rawSlug"
                            if (isNovelEntry(title, seriesUrl, tags, seriesType, extraContext = desc)) continue
                            val chapCount = obj.optLong("chapter_count", obj.optLong("chapterCount", 0L)).coerceAtLeast(0L)
                            val status = ManhwaStatus.parseFromText(optCleanString(obj, "status"))
                            val updatedMs = normalizeEpochMillis(
                                parseIsoTimestamp(optCleanString(obj, "updated_at").ifBlank { optCleanString(obj, "latest_chapter_at") })
                            ).takeIf { it > 0L } ?: System.currentTimeMillis()
                            val latestLabel = if (chapCount > 0L) "Bab $chapCount" else ""
                            rawDrafts.add(
                                FetchedManhwaDraft(
                                    externalId = rawSlug,
                                    title = title,
                                    normalizedKey = normalizeTitleKey(title),
                                    synopsis = desc,
                                    coverUrl = coverUrl,
                                    coverRefererUrl = "$apiBase/",
                                    author = optCleanString(obj, "author"),
                                    status = status,
                                    rating = obj.optDouble("rating", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                                    totalChapters = chapCount,
                                    rawTags = tags.take(20),
                                    sourceId = source.id,
                                    sourceName = source.name,
                                    sourceUrl = seriesUrl,
                                    lastUpdatedMillis = updatedMs,
                                    latestChapterLabel = latestLabel,
                                    recentChaptersSummary = if (latestLabel.isNotBlank()) "$latestLabel::$updatedMs" else ""
                                )
                            )
                        }
                        val (cleanSeries, rejectedNow) = applySeriesQualityGate(rawDrafts)
                        totalRejectedJunk += rejectedNow
                        val filtered = filterCatalogDrafts(cleanSeries, query, targetGenre, lightweightSearch)
                        val meta = extractJsonPaginationInfo(trimmed)
                        if (page > 1 && meta.currentPage in 1 until page) {
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = dataArr.length(),
                                pageFingerprint = computeCatalogFingerprint(rawDrafts),
                                status = PageStatus.PAGINATION_LOOP,
                                errorMessage = "Server mengabaikan parameter halaman (tetap Hal. ${meta.currentPage}).",
                                httpCode = apiResp.code, endpointUrl = apiResp.finalUrl,
                                finalUrl = apiResp.finalUrl, contentType = apiResp.contentType, responseSnippet = apiCls.snippet,
                                rejectedJunkCount = totalRejectedJunk,
                                currentCursorLabel = FetchCursor.PageNumber(page).displayPageLabel()
                            )
                        }
                        val (nextC, unsafeErr) = resolveNextCursorFromJsonMeta(meta, page, source)
                        return CatalogPageResult(
                            sourceId = source.id, sourceName = source.name, items = filtered,
                            nextCursor = if (unsafeErr != null) null else nextC, rawItemCount = dataArr.length(),
                            pageFingerprint = computeCatalogFingerprint(rawDrafts),
                            status = if (unsafeErr != null || nextC == null) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                            errorMessage = unsafeErr.orEmpty(), httpCode = apiResp.code, endpointUrl = apiResp.finalUrl,
                            finalUrl = apiResp.finalUrl, contentType = apiResp.contentType, responseSnippet = apiCls.snippet,
                            rejectedJunkCount = totalRejectedJunk
                        )
                    }
                } else {
                    lastFailureCategory = apiCls.failureCategory
                    if (apiCls.isCloudflareChallenge) sawCloudflare = true
                    if (apiCls.failureCategory == FetchFailureCategory.RATE_LIMITED_429) sawRateLimit = true
                }
            }

            // 1. HTML single-page fallback (/comics then /series)
            if (!sawCloudflare && !sawRateLimit) {
                for (cleanBase in baseCandidates) {
                    for (pathPrefix in listOf("comics", "series")) {
                        val pageUrl = if (query.isNotBlank()) {
                            "$cleanBase/$pathPrefix?page=$page&name=$enc"
                        } else {
                            "$cleanBase/$pathPrefix?page=$page&order=update"
                        }
                        val resp = runCatching {
                            executeGet(pageUrl, preferJson = false, referer = cleanBase, strictPaginationSource = source)
                        }.getOrNull() ?: continue
                        val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                        lastCode = resp.code
                        lastUrl = resp.finalUrl
                        lastContentType = resp.contentType
                        lastSnippet = cls.snippet
                        if (cls.isCloudflareChallenge) {
                            sawCloudflare = true
                            lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                            break
                        }
                        if (cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429) {
                            sawRateLimit = true
                            lastFailureCategory = FetchFailureCategory.RATE_LIMITED_429
                            break
                        }
                        if (resp.code !in 200..299 || resp.body.isBlank()) {
                            lastFailureCategory = cls.failureCategory
                            continue
                        }
                        val rawParsed = buildList {
                            if (resp.body.contains("__NEXT_DATA__")) addAll(parseNextDataHtml(resp.body, source, cleanBase))
                            addAll(parseEscapedRscSeries(resp.body, source, cleanBase))
                            addAll(parseGenericHtmlCatalog(resp.body, source, cleanBase))
                        }
                            .distinctBy { "${it.sourceId}|${it.sourceUrl.ifBlank { it.normalizedKey }}".lowercase() }
                            .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                        if (rawParsed.isEmpty() && page > 1) {
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = emptyList(),
                                nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                                httpCode = resp.code, endpointUrl = resp.finalUrl
                            )
                        }
                        if (rawParsed.isNotEmpty()) {
                            val (cleanSeries, rejectedNow) = applySeriesQualityGate(rawParsed)
                            totalRejectedJunk += rejectedNow
                            val parsed = filterCatalogDrafts(cleanSeries, query, targetGenre, lightweightSearch)
                            // Never set reachedEnd = true just because filtered genre matches are empty!
                            return CatalogPageResult(
                                sourceId = source.id, sourceName = source.name, items = parsed,
                                nextCursor = FetchCursor.PageNumber(page + 1), rawItemCount = cleanSeries.size,
                                pageFingerprint = computeCatalogFingerprint(cleanSeries), status = PageStatus.HAS_NEXT,
                                httpCode = resp.code, endpointUrl = resp.finalUrl, finalUrl = resp.finalUrl,
                                contentType = resp.contentType, responseSnippet = cls.snippet,
                                rejectedJunkCount = totalRejectedJunk
                            )
                        }
                    }
                    if (sawCloudflare || sawRateLimit) break
                }
            }

            // 2. WebView fallback (only when fallbackPolicy allows)
            if (fallbackPolicy == CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW &&
                !sawRateLimit && !sawCloudflare && lastCode != 403 &&
                lastFailureCategory != FetchFailureCategory.CLOUDFLARE_CHALLENGE &&
                lastFailureCategory != FetchFailureCategory.ACCESS_DENIED_403 &&
                webViewSnapshotProvider != null
            ) {
                val webUrls = baseCandidates.take(2).map { base ->
                    if (query.isNotBlank()) "$base/comics?page=$page&name=$enc" else "$base/comics?page=$page&order=update"
                }
                val (captured, sawCfInWebView) = captureCatalogViaWebView(
                    urlCandidates = webUrls, source = source, baseUrl = primaryBase, query = query,
                    targetGenre = targetGenre, lightweightSearch = lightweightSearch, maxItemsPerSource = maxItemsHint
                )
                if (captured.isNotEmpty()) {
                    return CatalogPageResult(
                        sourceId = source.id, sourceName = source.name, items = captured,
                        nextCursor = FetchCursor.PageNumber(page + 1), rawItemCount = captured.size,
                        pageFingerprint = computeCatalogFingerprint(captured), status = PageStatus.HAS_NEXT,
                        httpCode = 200, endpointUrl = webUrls.first()
                    )
                } else if (sawCfInWebView) {
                    sawCloudflare = true
                    lastFailureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE
                }
            }

            if (lastCode in 200..299 && !sawCloudflare) {
                return CatalogPageResult(
                    sourceId = source.id, sourceName = source.name, items = emptyList(),
                    nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                    httpCode = lastCode, endpointUrl = lastUrl
                )
            }

            CatalogPageResult(
                sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = when {
                    sawCloudflare -> "Perlu VPN/Cloudflare (HTTP $lastCode)"
                    sawRateLimit -> "Rate limit (HTTP 429) — coba beberapa saat lagi"
                    lastCode > 0 -> "HTTP $lastCode dari Asurascan"
                    else -> "Gagal memuat Asurascan"
                },
                errorDetail = diagnostics.take(4).joinToString(" · "),
                httpCode = lastCode, endpointUrl = lastUrl, finalUrl = lastUrl,
                contentType = lastContentType, responseSnippet = lastSnippet,
                rejectedJunkCount = totalRejectedJunk,
                failureCategory = when {
                    sawCloudflare -> FetchFailureCategory.CLOUDFLARE_CHALLENGE
                    sawRateLimit -> FetchFailureCategory.RATE_LIMITED_429
                    lastFailureCategory != FetchFailureCategory.NONE -> lastFailureCategory
                    else -> FetchFailureCategory.NETWORK_ERROR
                }
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            CatalogPageResult(
                sourceId = source.id, sourceName = source.name, status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = if (e is SocketTimeoutException) "Timeout" else "Gagal memuat Asurascan",
                errorDetail = formatExceptionDetail(e), endpointUrl = primaryBase,
                failureCategory = FetchFailureCategory.NETWORK_ERROR
            )
        }
    }

    internal fun isNovelEntry(
        title: String,
        url: String,
        tags: List<String> = emptyList(),
        rawType: String = "",
        extraContext: String = ""
    ): Boolean {
        val lowerType = rawType.lowercase().trim()
        if (lowerType.contains("novel") ||
            lowerType == "book" ||
            lowerType == "light_novel" ||
            lowerType == "web_novel" ||
            lowerType == "lightnovel" ||
            lowerType == "webnovel" ||
            lowerType == "wn" ||
            lowerType == "ln" ||
            lowerType == "prose"
        ) return true

        val lowerUrl = url.lowercase()
        val lowerTitle = title.lowercase().trim()
        if (lowerUrl.contains("/novel/") || lowerUrl.contains("/novels/") ||
            lowerUrl.contains("/light-novel/") || lowerUrl.contains("/web-novel/") ||
            lowerUrl.contains("/webnovel/") || lowerUrl.contains("/lightnovel/") ||
            lowerUrl.contains("/read-novel/") ||
            Regex("""/(?:web-?)?(?:light-?)?novels?(?:$|[?#])""").containsMatchIn(lowerUrl) ||
            Regex("""-(?:web-?)?(?:light-?)?novel(?:$|[/?#])""").containsMatchIn(lowerUrl)
        ) return true

        if (lowerTitle.contains("(novel)") || lowerTitle.contains("[novel]") ||
            lowerTitle.contains("(web novel)") || lowerTitle.contains("[web novel]") ||
            lowerTitle.contains("(light novel)") || lowerTitle.contains("[light novel]") ||
            lowerTitle.contains("(wn)") || lowerTitle.contains("(ln)") ||
            lowerTitle.contains("light novel") || lowerTitle.contains("web novel") ||
            lowerTitle.contains("webnovel") ||
            Regex("""(?:\s-\s|:\s)\s*novel$""").containsMatchIn(lowerTitle)
        ) return true

        val novelTagSet = setOf(
            "novel", "novels", "light novel", "web novel", "webnovel",
            "lightnovel", "ln", "wn", "korean novel", "chinese novel", "japanese novel"
        )
        if (tags.any { it.lowercase().trim() in novelTagSet }) return true

        if (extraContext.isNotBlank()) {
            val lowerCtx = extraContext.lowercase()
            if (Regex(""""(?:isnovel|is_novel)"\s*:\s*true""").containsMatchIn(lowerCtx) ||
                Regex(""""(?:series_type|seriestype|type|format)"\s*:\s*"[^"]*novel[^"]*"""").containsMatchIn(lowerCtx) ||
                Regex(""">\s*(?:web\s*|light\s*)?novels?\s*<""").containsMatchIn(lowerCtx) ||
                Regex("""(?:type|format)\s*[:\-]\s*(?:web\s*|light\s*)?novel\b""").containsMatchIn(lowerCtx)
            ) return true
        }
        return false
    }

    private fun extractJsonCatalog(
        rawJson: String,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        val trimmed = rawJson.trimStart()
        return try {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                val madara = parseMadaraJsonArray(arr, source, baseUrl)
                if (madara.isNotEmpty()) madara else parseGenericJsonArray(arr, source, baseUrl)
            } else {
                val root = JSONObject(trimmed)
                val candidateKeys = listOf("posts", "data", "results", "items", "series", "comics", "manga")
                for (key in candidateKeys) {
                    val arr = root.optJSONArray(key)
                    if (arr != null && arr.length() > 0) {
                        val parsed = parseGenericJsonArray(arr, source, baseUrl)
                        if (parsed.isNotEmpty()) return parsed
                    }
                }
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseJsonLdCatalog(
        html: String,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        return try {
            val rx = Regex("""<script[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val out = mutableListOf<FetchedManhwaDraft>()
            val seen = mutableSetOf<String>()
            rx.findAll(html).forEach { match ->
                val raw = match.groupValues[1].trim()
                if (!raw.startsWith("{") && !raw.startsWith("[")) return@forEach
                fun visit(node: Any?) {
                    when (node) {
                        is JSONArray -> for (i in 0 until node.length()) visit(node.opt(i))
                        is JSONObject -> {
                            val listArr = node.optJSONArray("itemListElement")
                            if (listArr != null) {
                                for (i in 0 until listArr.length()) {
                                    val elem = listArr.optJSONObject(i) ?: continue
                                    val inner = elem.optJSONObject("item") ?: elem
                                    val title = cleanSynopsisText(optCleanString(inner, "name"))
                                    val link = optCleanString(inner, "url").ifBlank { baseUrl }
                                    val ldType = optCleanString(inner, "@type").ifBlank { optCleanString(inner, "genre") }
                                    if (isNovelEntry(title, link, rawType = ldType)) continue
                                    val normKey = normalizeTitleKey(title)
                                    if (title.length >= 3 && normKey !in seen) {
                                        seen.add(normKey)
                                        val img = optCleanString(inner, "image")
                                        out.add(
                                            FetchedManhwaDraft(
                                                externalId = link.trimEnd('/').substringAfterLast('/'),
                                                title = title,
                                                normalizedKey = normKey,
                                                synopsis = cleanSynopsisText(optCleanString(inner, "description")).take(800),
                                                coverUrl = if (img.startsWith("http")) img else "",
                                                coverRefererUrl = "${baseUrl.trimEnd('/')}/",
                                                author = "",
                                                status = ManhwaStatus.UNKNOWN,
                                                rating = 0.0,
                                                totalChapters = 0L,
                                                rawTags = emptyList(),
                                                sourceId = source.id,
                                                sourceName = source.name,
                                                sourceUrl = link,
                                                lastUpdatedMillis = System.currentTimeMillis()
                                            )
                                        )
                                    }
                                }
                            } else {
                                node.keys().forEach { k -> visit(node.opt(k)) }
                            }
                        }
                    }
                }
                val parsed = if (raw.startsWith("[")) JSONArray(raw) else JSONObject(raw)
                visit(parsed)
            }
            out.take(120)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseEscapedRscSeries(
        html: String,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        return try {
            val unescaped = html.replace("\\\"", "\"").replace("\\/", "/")
            val rx = Regex(
                """"(title|postTitle|name)"\s*:\s*"([^"]{2,120})"[^{}]{0,340}?"(series_slug|urlSlug|url_slug|slug)"\s*:\s*"([a-z0-9\-_]{2,120})"""",
                RegexOption.IGNORE_CASE
            )
            val rxSlugFirst = Regex(
                """"(series_slug|urlSlug|url_slug|slug)"\s*:\s*"([a-z0-9\-_]{2,120})"[^{}]{0,340}?"(title|postTitle|name)"\s*:\s*"([^"]{2,120})"""",
                RegexOption.IGNORE_CASE
            )
            val novelChunkRx = Regex(
                """"(?:isNovel|is_novel)"\s*:\s*true|"(?:series_type|seriesType|type|format)"\s*:\s*"[^"]*novel[^"]*"""",
                RegexOption.IGNORE_CASE
            )
            val taxonomyArrayStartRx = Regex(
                """"(?:genres|tags|categories|taxonomy|filters)"\s*:\s*\[[^\]]*$""",
                RegexOption.IGNORE_CASE
            )
            val seriesMetaHintRx = Regex(
                """"(?:thumbnail|featuredImage|featured_image|cover_image|coverImage|cover_url|coverUrl|cover|poster|thumb|total_chapters|totalChapters|chapter_count|chapters|free_chapters|description|postContent|synopsis|series_type|seriesType|isNovel|is_novel|updated_at|updatedAt|author)"\s*:""",
                RegexOption.IGNORE_CASE
            )
            val seen = mutableSetOf<String>()
            val out = mutableListOf<FetchedManhwaDraft>()
            val rawMatches = buildList {
                rx.findAll(unescaped).forEach { m ->
                    add(Triple(m.range, m.groupValues[1].lowercase() to m.groupValues[2], m.groupValues[3].lowercase() to m.groupValues[4]))
                }
                rxSlugFirst.findAll(unescaped).forEach { m ->
                    add(Triple(m.range, m.groupValues[3].lowercase() to m.groupValues[4], m.groupValues[1].lowercase() to m.groupValues[2]))
                }
            }
            rawMatches.forEach { (matchRange, titlePair, slugPair) ->
                val titleKey = titlePair.first
                val title = cleanSynopsisText(titlePair.second)
                val slugKey = slugPair.first
                val slug = slugPair.second
                val normKey = normalizeTitleKey(title)
                if (title.length < 3 || normKey in seen) return@forEach
                if (title.contains("cookie", true) || title.contains("login", true)) return@forEach

                val beforeStart = (matchRange.first - 360).coerceAtLeast(0)
                val beforeCtx = unescaped.substring(beforeStart, matchRange.first)
                if (taxonomyArrayStartRx.containsMatchIn(beforeCtx)) return@forEach

                val windowStart = (matchRange.first - 520).coerceAtLeast(0)
                val windowEnd = (matchRange.last + 720).coerceAtMost(unescaped.length)
                val chunk = unescaped.substring(windowStart, windowEnd)
                // Strictly reject novels inside Next.js __next_f flight chunks & tag arrays
                if (novelChunkRx.containsMatchIn(chunk)) return@forEach
                if (Regex(""""(?:tags|genres)"\s*:\s*\[[^\]]*"(?:web\s*|light\s*)?novel"""", RegexOption.IGNORE_CASE).containsMatchIn(chunk)) return@forEach
                val canonicalUrl = MangaRouteParser.buildCanonicalSeriesUrl(baseUrl, slug)
                if (isNovelEntry(title, canonicalUrl, extraContext = chunk)) return@forEach

                val flatCover = Regex(""""(?:thumbnail|featuredImage|featured_image|cover_image|coverImage|coverImageUrl|cover_url|coverUrl|thumbnailUrl|posterUrl|poster|seriesCover|series_cover|ogImage|cover|imageUrl|image|img|thumb)"\s*:\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(chunk)?.groupValues?.getOrNull(1).orEmpty()
                val nestedCover = Regex(""""(?:thumbnail|featuredImage|featured_image|cover_image|coverImage|coverImageUrl|cover_url|coverUrl|thumbnailUrl|posterUrl|poster|seriesCover|series_cover|ogImage|cover|imageUrl|image|img|thumb)"\s*:\s*\{[^{}]{0,260}?"(?:url|src|path|image|thumbnail)"\s*:\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(chunk)?.groupValues?.getOrNull(1).orEmpty()
                val coverUrl = resolveMediaCoverUrl(flatCover.ifBlank { nestedCover }, baseUrl)
                val statusStr = Regex(""""(?:status|seriesStatus|series_status)"\s*:\s*"([^"]{2,24})"""", RegexOption.IGNORE_CASE).find(chunk)?.groupValues?.getOrNull(1).orEmpty()
                val status = ManhwaStatus.parseFromText(statusStr)
                val totalCh = Regex(""""(?:total_chapters|totalChapters|chapter_count|chapterCount|chapters_count)"\s*:\s*(\d{1,5})""", RegexOption.IGNORE_CASE).find(chunk)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

                // If matched only via generic "name"+"slug" (e.g. {"id":1,"name":"Magic","slug":"magic"}),
                // require at least one real series metadata field in the same object chunk.
                val hasStrongSeriesKey = titleKey == "title" || titleKey == "posttitle" ||
                    slugKey == "series_slug" || slugKey == "urlslug" || slugKey == "url_slug"
                if (!hasStrongSeriesKey && coverUrl.isBlank() && !seriesMetaHintRx.containsMatchIn(chunk)) {
                    return@forEach
                }

                seen.add(normKey)

                out.add(
                    FetchedManhwaDraft(
                        externalId = slug,
                        title = title,
                        normalizedKey = normKey,
                        synopsis = "",
                        coverUrl = coverUrl,
                        coverRefererUrl = "${baseUrl.trimEnd('/')}/",
                        author = "",
                        status = status,
                        rating = 0.0,
                        totalChapters = totalCh,
                        rawTags = emptyList(),
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceUrl = canonicalUrl,
                        lastUpdatedMillis = System.currentTimeMillis(),
                        chapterCountKind = if (totalCh > 0L) com.example.data.model.ChapterCountKind.REPORTED else com.example.data.model.ChapterCountKind.UNKNOWN
                    )
                )
            }
            out.take(120)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractDraftsFromHtmlPayload(
        html: String,
        source: ManhwaSource,
        baseUrl: String
    ): Pair<List<FetchedManhwaDraft>, Int> {
        val rawParsed = buildList {
            if (html.contains("__NEXT_DATA__")) addAll(parseNextDataHtml(html, source, baseUrl))
            addAll(parseEscapedRscSeries(html, source, baseUrl))
            addAll(parseGenericHtmlCatalog(html, source, baseUrl))
        }
            .distinctBy { it.normalizedKey }
            .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
        return applySeriesQualityGate(rawParsed)
    }

    private fun draftMatchesSearchQuery(
        draft: FetchedManhwaDraft,
        query: String,
        queryTokens: List<String> = TitleMatchHelper.extractDistinctiveWords(query)
    ): Boolean {
        val normQ = normalizeTitleKey(query)
        if (normQ.isBlank()) return true
        val slugHint = draft.sourceUrl.substringAfterLast('/').replace('-', ' ').replace('_', ' ')
        val normHay = normalizeTitleKey(
            "${draft.title} ${draft.altTitles.joinToString(" ")} ${draft.rawTags.joinToString(" ")} $slugHint ${draft.synopsis.take(280)}"
        )
        if (normHay.contains(normQ)) return true
        if (queryTokens.isEmpty()) return false
        val hayTokens = TitleMatchHelper.normalizeTokens(normHay)
        return queryTokens.any { tok ->
            normHay.contains(tok) ||
                (tok.length >= 4 && hayTokens.any { it.contains(tok) || tok.contains(it) })
        }
    }

    private fun filterCatalogDrafts(
        drafts: List<FetchedManhwaDraft>,
        query: String,
        targetGenre: String,
        lightweightSearch: Boolean
    ): List<FetchedManhwaDraft> {
        val queryTokens = if (query.isNotBlank()) {
            TitleMatchHelper.extractDistinctiveWords(query)
        } else {
            emptyList()
        }
        return drafts
            .filter { d ->
                when {
                    query.isBlank() -> true
                    lightweightSearch -> draftMatchesSearchQuery(d, query, queryTokens)
                    else -> d.title.contains(query, ignoreCase = true) ||
                        d.altTitles.any { it.contains(query, ignoreCase = true) } ||
                        draftMatchesSearchQuery(d, query, queryTokens)
                }
            }
            .filter { matchesTargetGenre(it, targetGenre) }
    }

    private suspend fun captureCatalogViaWebView(
        urlCandidates: List<String>,
        source: ManhwaSource,
        baseUrl: String,
        query: String,
        targetGenre: String,
        lightweightSearch: Boolean,
        maxItemsPerSource: Int
    ): Pair<List<FetchedManhwaDraft>, Boolean> {
        val provider = webViewSnapshotProvider ?: return emptyList<FetchedManhwaDraft>() to false
        val cooldownKey = "catalog:${webViewHostOf(baseUrl)}"
        if (!tryAcquireWebViewSlot(cooldownKey, webViewCooldownMs)) {
            return emptyList<FetchedManhwaDraft>() to false
        }
        val collected = linkedMapOf<String, FetchedManhwaDraft>()
        var sawChallenge = false
        val queue = urlCandidates.take(2)
        val timeoutMs = if (lightweightSearch) 6_500L else 8_500L
        val betweenMs = if (lightweightSearch) 450L else 750L
        val batchResult = provider.captureBatchWithOutcome(
            urls = queue,
            timeoutPerUrlMs = timeoutMs,
            delayBetweenMs = betweenMs
        ) { _, snap ->
            if (snap.isCloudflareChallenge) {
                sawChallenge = true
                return@captureBatchWithOutcome
            }
            val effectiveBase = normalizeBaseUrl(
                runCatching {
                    val u = URI(snap.finalUrl)
                    if (!u.host.isNullOrBlank()) "${u.scheme ?: "https"}://${u.host}" else baseUrl
                }.getOrDefault(baseUrl)
            ).ifBlank { baseUrl }

            // 1) Parse live JSON responses intercepted directly inside WebView (skip genre/tag/nav API payloads)
            snap.interceptedJson.forEach { payload ->
                val lowerPayloadUrl = payload.url.lowercase()
                if (lowerPayloadUrl.contains("/genre") ||
                    lowerPayloadUrl.contains("/tag") ||
                    lowerPayloadUrl.contains("/categor") ||
                    lowerPayloadUrl.contains("/notification") ||
                    lowerPayloadUrl.contains("/auth") ||
                    lowerPayloadUrl.contains("/user") ||
                    lowerPayloadUrl.contains("/banner")
                ) {
                    return@forEach
                }
                val raw = extractJsonCatalog(payload.body, source, effectiveBase)
                    .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                val (valid, _) = applySeriesQualityGate(raw)
                filterCatalogDrafts(valid, query, targetGenre, lightweightSearch).forEach { d ->
                    if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                }
            }
            // 2) Parse rendered DOM HTML (for SSR / hydrated SPA cards)
            if (collected.isEmpty() && snap.renderedHtml.isNotBlank()) {
                val (valid, _) = extractDraftsFromHtmlPayload(snap.renderedHtml, source, effectiveBase)
                filterCatalogDrafts(valid, query, targetGenre, lightweightSearch).forEach { d ->
                    if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                }
            }
        }
        if (batchResult.outcome == com.example.core.HeadlessCaptureOutcome.STOP_BLOCKED) {
            sawChallenge = true
        }
        if (batchResult.outcome != com.example.core.HeadlessCaptureOutcome.SUCCESS) {
            runCatching {
                android.util.Log.i(
                    "MultiSourceFetcher",
                    com.example.core.WebViewDiagnostics.formatSanitizedLog(
                        surface = "catalog_headless",
                        event = "batch_outcome",
                        initialUrl = queue.firstOrNull().orEmpty(),
                        durationMs = batchResult.durationMs,
                        challengeDetected = sawChallenge,
                        didCrash = batchResult.didCrash,
                        rendererPriorityAtExit = batchResult.rendererPriorityAtExit,
                        outcome = batchResult.outcome.name
                    )
                )
            }
        }
        return if (collected.isNotEmpty()) {
            collected.values.toList() to false
        } else {
            emptyList<FetchedManhwaDraft>() to sawChallenge
        }
    }

    private fun parseGenericHtmlCatalog(
        html: String,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        return try {
            val anchorRx = Regex(
                """<a\b[^>]*href=["']([^"']*?(?:/series/|/manga/|/manhwa/|/webtoon/|/comic/|/comics/|/title/|/read/)[^"'?#]+)["'][^>]*>(.*?)</a>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val dataImgRx = Regex(
                """<img\b[^>]*?(?:data-src|data-lazy-src|data-original|data-url)=["']([^"']+)["'][^>]*>""",
                RegexOption.IGNORE_CASE
            )
            val imgRx = Regex(
                """<img\b[^>]*?\bsrc=["']([^"']+)["'][^>]*>""",
                RegexOption.IGNORE_CASE
            )
            val srcsetRx = Regex("""(?:data-srcset|srcset)=["']([^"'\s,]+)""", RegexOption.IGNORE_CASE)
            val bgImageRx = Regex("""background-image\s*:\s*url\(\s*['"]?([^'")\s]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)
            val altRx = Regex("""alt=["']([^"']{3,120})["']""", RegexOption.IGNORE_CASE)
            val titleAttrRx = Regex("""title=["']([^"']{3,120})["']""", RegexOption.IGNORE_CASE)

            fun extractCoverCandidate(snippet: String): String {
                val rawBeforeProxy = dataImgRx.find(snippet)?.groupValues?.getOrNull(1)
                    ?: srcsetRx.find(snippet)?.groupValues?.getOrNull(1)
                    ?: imgRx.find(snippet)?.groupValues?.getOrNull(1)
                    ?: bgImageRx.find(snippet)?.groupValues?.getOrNull(1)
                    ?: ""
                val rawCover = MangaRouteParser.unwrapNextImageProxyUrl(rawBeforeProxy, baseUrl)
                val resolved = if (rawCover.startsWith("data:", ignoreCase = true)) {
                    ""
                } else {
                    resolveMediaCoverUrl(rawCover, baseUrl)
                }
                return if (resolved.isNotBlank() && junkCoverHintRx.containsMatchIn(resolved)) "" else resolved
            }

            val seen = mutableSetOf<String>()
            val out = mutableListOf<FetchedManhwaDraft>()
            anchorRx.findAll(html).forEach { m ->
                val rawHref = m.groupValues[1].trim()
                val inner = m.groupValues[2]
                val fullHref = when {
                    rawHref.startsWith("http") -> rawHref
                    rawHref.startsWith("//") -> "https:$rawHref"
                    rawHref.startsWith("/") -> "$baseUrl$rawHref"
                    else -> "$baseUrl/$rawHref"
                }
                val parsedRoute = MangaRouteParser.parse(fullHref)
                if (parsedRoute.routeType == RouteType.CATALOG ||
                    parsedRoute.routeType == RouteType.CHAPTER ||
                    parsedRoute.routeType == RouteType.READER ||
                    parsedRoute.isNovel ||
                    chapterUrlRx.containsMatchIn(fullHref) ||
                    taxonomyUrlRx.containsMatchIn(fullHref)
                ) {
                    return@forEach
                }
                val canonicalHref = parsedRoute.canonicalSeriesUrl.ifBlank { fullHref }
                var coverUrl = extractCoverCandidate(inner)
                if (coverUrl.isBlank()) {
                    // Check enclosing card container (parent/sibling img next to <a> in Next.js/Tailwind cards)
                    val beforeStart = (m.range.first - 650).coerceAtLeast(0)
                    val beforeSlice = html.substring(beforeStart, m.range.first)
                    val afterEnd = (m.range.last + 260).coerceAtMost(html.length)
                    val afterSlice = html.substring((m.range.last + 1).coerceAtMost(html.length), afterEnd)
                    val cardPrefix = beforeSlice.substringAfterLast("<article").let {
                        if (it.length == beforeSlice.length) beforeSlice.substringAfterLast("<li") else it
                    }.let {
                        if (it.length == beforeSlice.length) beforeSlice.substringAfterLast("</a>") else it
                    }
                    val cardSuffix = afterSlice.substringBefore("<a ").substringBefore("</article>").substringBefore("</li>")
                    coverUrl = extractCoverCandidate(cardPrefix).ifBlank { extractCoverCandidate(cardSuffix) }
                }
                val headingRx = Regex("""<(?:h[1-6]|span)[^>]*class=["'][^"']*(?:font-bold|font-semibold|text-white|title|series-title)[^"']*["'][^>]*>(.*?)</(?:h[1-6]|span)>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                val hTagRx = Regex("""<h[1-6][^>]*>(.*?)</h[1-6]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                val rawTitle = altRx.find(inner)?.groupValues?.getOrNull(1)
                    ?: titleAttrRx.find(m.value)?.groupValues?.getOrNull(1)
                    ?: hTagRx.find(inner)?.groupValues?.getOrNull(1)?.replace(Regex("<[^>]+>"), " ")
                    ?: headingRx.find(inner)?.groupValues?.getOrNull(1)?.replace(Regex("<[^>]+>"), " ")
                    ?: inner.replace(Regex("<[^>]+>"), " ")
                val title = cleanSynopsisText(rawTitle)
                    .lineSequence()
                    .firstOrNull()
                    ?.replace(Regex("""^(?:Manhwa|Manhua|Manga|Ongoing|Completed|Hiatus)\s+""", RegexOption.IGNORE_CASE), "")
                    ?.replace(Regex("""^\d+(?:\.\d+)?\s+(?=[A-Za-z])"""), "")
                    ?.trim()
                    .orEmpty()
                val normKey = normalizeTitleKey(title)
                if (title.length < 3 || title.length > 100 || normKey in seen) return@forEach
                if (title.equals("series", true) || title.equals("comics", true) ||
                    title.equals("home", true) || title.equals("read more", true) ||
                    title.equals("view all", true) || title.equals("see all", true) ||
                    title.equals("unknown", true) || title.equals("untitled", true)
                ) {
                    return@forEach
                }
                if (coverUrl.isBlank() && title.lowercase() in commonTaxonomyNames) {
                    return@forEach
                }
                if (junkChapterTitleRx.containsMatchIn(title) || relativeTimestampTitleRx.containsMatchIn(title)) {
                    return@forEach
                }
                if (isNovelEntry(title, fullHref, extraContext = inner)) return@forEach
                if (Regex(""">\s*(?:web\s*|light\s*)?novel\s*<""", RegexOption.IGNORE_CASE).containsMatchIn(inner)) {
                    return@forEach
                }
                seen.add(normKey)

                val slug = parsedRoute.rawSeriesSlug.ifBlank {
                    canonicalHref.trimEnd('/').substringAfterLast('/')
                }
                out.add(
                    FetchedManhwaDraft(
                        externalId = slug.ifBlank { normKey.replace(' ', '_') },
                        title = title,
                        normalizedKey = normKey,
                        synopsis = "",
                        coverUrl = coverUrl,
                        coverRefererUrl = "${baseUrl.trimEnd('/')}/",
                        author = "",
                        status = ManhwaStatus.UNKNOWN,
                        rating = 0.0,
                        totalChapters = 0L,
                        rawTags = emptyList(),
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceUrl = canonicalHref,
                        lastUpdatedMillis = System.currentTimeMillis(),
                        chapterCountKind = com.example.data.model.ChapterCountKind.UNKNOWN
                    )
                )
            }
            out.take(120)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseRssFeed(
        xml: String,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        return try {
            val itemRx = Regex("""<item>(.*?)</item>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val titleRx = Regex("""<title>(?:<!\[CDATA\[)?(.*?)(?:]]>)?</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val linkRx = Regex("""<link>(.*?)</link>""", RegexOption.IGNORE_CASE)
            val pubRx = Regex("""<pubDate>(.*?)</pubDate>""", RegexOption.IGNORE_CASE)
            val descRx = Regex("""<description>(?:<!\[CDATA\[)?(.*?)(?:]]>)?</description>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

            val seen = mutableSetOf<String>()
            val out = mutableListOf<FetchedManhwaDraft>()
            itemRx.findAll(xml).forEach { match ->
                val chunk = match.groupValues[1]
                val rawTitle = titleRx.find(chunk)?.groupValues?.getOrNull(1).orEmpty()
                val title = cleanSynopsisText(rawTitle).substringBefore(" Chapter ").substringBefore(" Ch.").trim()
                val normKey = normalizeTitleKey(title)
                if (title.length < 3 || normKey in seen) return@forEach
                val link = linkRx.find(chunk)?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { baseUrl }
                val pubMs = parseIsoTimestamp(pubRx.find(chunk)?.groupValues?.getOrNull(1).orEmpty())
                    .takeIf { it > 0L } ?: System.currentTimeMillis()
                val desc = cleanSynopsisText(descRx.find(chunk)?.groupValues?.getOrNull(1).orEmpty()).take(800)
                if (isNovelEntry(rawTitle, link, extraContext = "$rawTitle $desc")) return@forEach
                seen.add(normKey)

                out.add(
                    FetchedManhwaDraft(
                        externalId = link.trimEnd('/').substringAfterLast('/'),
                        title = title,
                        normalizedKey = normKey,
                        synopsis = desc,
                        coverUrl = "",
                        coverRefererUrl = "${baseUrl.trimEnd('/')}/",
                        author = "",
                        status = ManhwaStatus.UNKNOWN,
                        rating = 0.0,
                        totalChapters = 0L,
                        rawTags = emptyList(),
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceUrl = link,
                        lastUpdatedMillis = pubMs
                    )
                )
            }
            out.take(100)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseNextDataHtml(
        html: String,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        return try {
            val regex = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            val jsonText = regex.find(html)?.groupValues?.getOrNull(1) ?: return emptyList()
            val found = mutableListOf<FetchedManhwaDraft>()
            fun walk(node: Any?) {
                when (node) {
                    is JSONArray -> {
                        val parsed = parseGenericJsonArray(node, source, baseUrl)
                        if (parsed.size >= 2) {
                            found.addAll(parsed)
                            return
                        }
                        for (i in 0 until node.length()) walk(node.opt(i))
                    }
                    is JSONObject -> {
                        node.keys().forEach { key -> walk(node.opt(key)) }
                    }
                }
            }
            walk(JSONObject(jsonText))
            found.distinctBy { it.normalizedKey }.take(120)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseGenericJsonArray(
        arr: JSONArray,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        val drafts = mutableListOf<FetchedManhwaDraft>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            // Reject novels across HeanCMS, Iken CMS, and generic JSON schemas
            if (obj.optBoolean("isNovel", false) || obj.optBoolean("is_novel", false)) continue
            val seriesType = optCleanString(obj, "series_type")
                .ifBlank { optCleanString(obj, "seriesType") }
                .ifBlank { optCleanString(obj, "type") }
                .ifBlank { optCleanString(obj, "format") }
                .ifBlank { optCleanString(obj, "category") }
                .lowercase()
            val explicitTitle = optCleanString(obj, "title")
                .ifBlank { optCleanString(obj, "postTitle") }
            val title = explicitTitle.ifBlank { optCleanString(obj, "name") }
            if (title.isBlank()) continue
            val explicitSeriesSlug = optCleanString(obj, "series_slug")
            val slug = explicitSeriesSlug
                .ifBlank { optCleanString(obj, "slug") }
                .ifBlank { optCleanString(obj, "id") }
            val coverUrl = extractJsonCoverUrl(obj, baseUrl)
            val desc = cleanSynopsisText(
                optCleanString(obj, "description")
                    .ifBlank { optCleanString(obj, "postContent") }
                    .ifBlank { optCleanString(obj, "summary") }
            ).take(1600)
            val tagsArr = obj.optJSONArray("tags") ?: obj.optJSONArray("genres") ?: JSONArray()
            val rawTags = mutableListOf<String>()
            for (t in 0 until tagsArr.length()) {
                val item = tagsArr.opt(t)
                when (item) {
                    is JSONObject -> optCleanString(item, "name").takeIf { it.isNotBlank() }?.let(rawTags::add)
                    is String -> if (item.isNotBlank() && !item.equals("null", true)) rawTags.add(item)
                }
            }
            val rawSeriesUrl = optCleanString(obj, "url").ifBlank { optCleanString(obj, "series_url") }
            val fullUrl = when {
                rawSeriesUrl.startsWith("http", true) -> rawSeriesUrl
                rawSeriesUrl.startsWith("/") -> "${baseUrl.trimEnd('/')}$rawSeriesUrl"
                slug.isNotBlank() -> MangaRouteParser.buildCanonicalSeriesUrl(baseUrl, slug)
                else -> baseUrl
            }
            if (taxonomyUrlRx.containsMatchIn(fullUrl)) continue
            if (isNovelEntry(title, fullUrl, rawTags, seriesType, extraContext = desc)) continue
            val rawStatusStr = optCleanString(obj, "status")
                .ifBlank { optCleanString(obj, "seriesStatus") }
                .ifBlank { optCleanString(obj, "series_status") }
            val status = ManhwaStatus.parseFromText(rawStatusStr)
            val freeChapters = obj.optJSONArray("free_chapters")
                ?: obj.optJSONArray("latest_chapters")
                ?: obj.optJSONArray("chapters")
            // Never treat free_chapters / latest_chapters array length as total chapter count.
            val chapCount = obj.optLong("total_chapters", -1L).takeIf { it > 0L }
                ?: obj.optLong("totalChapters", -1L).takeIf { it > 0L }
                ?: obj.optLong("chapter_count", -1L).takeIf { it > 0L }
                ?: obj.optLong("chapterCount", -1L).takeIf { it > 0L }
                ?: obj.optLong("chapters_count", -1L).takeIf { it > 0L }
                ?: obj.optJSONObject("_count")?.optLong("chapters", -1L)?.takeIf { it > 0L }
                ?: obj.optJSONObject("meta")?.optLong("chapters_count", -1L)?.takeIf { it > 0L }
                ?: 0L
            val updatedIso = optCleanString(obj, "updated_at")
                .ifBlank { optCleanString(obj, "updatedAt") }
                .ifBlank { optCleanString(obj, "latest_chapter_date") }
            val authorName = optCleanString(obj, "author")
            val hasSeriesMetadata = coverUrl.isNotBlank() ||
                chapCount > 0L ||
                freeChapters != null ||
                desc.isNotBlank() ||
                authorName.isNotBlank() ||
                seriesType.isNotBlank() ||
                rawStatusStr.isNotBlank() ||
                rawTags.isNotEmpty() ||
                updatedIso.isNotBlank() ||
                explicitSeriesSlug.isNotBlank()
            // Reject genre/tag taxonomy objects such as {"id": 1, "name": "Magic", "slug": "magic"}
            if (!hasSeriesMetadata && explicitTitle.isBlank()) continue
            val updatedMs = parseIsoTimestamp(updatedIso).takeIf { it > 0L } ?: System.currentTimeMillis()
            val recentSummary = if (freeChapters != null && freeChapters.length() > 0) {
                (0 until minOf(3, freeChapters.length())).mapNotNull { idx ->
                    val ch = freeChapters.optJSONObject(idx) ?: return@mapNotNull null
                    val lbl = optCleanString(ch, "chapter_name")
                        .ifBlank { optCleanString(ch, "title") }
                        .ifBlank { optCleanString(ch, "number").takeIf { it.isNotBlank() }?.let { "Bab $it" }.orEmpty() }
                    val chTs = parseIsoTimestamp(
                        optCleanString(ch, "created_at").ifBlank { optCleanString(ch, "createdAt") }
                    ).takeIf { it > 0L } ?: updatedMs
                    if (lbl.isNotBlank()) "$lbl::$chTs" else null
                }.joinToString("||")
            } else if (chapCount > 0L) {
                "Bab $chapCount::$updatedMs"
            } else ""

            val rawAltTitles = mutableListOf<String>()
            listOf(
                "alternative_names", "altNames", "alt_names", "alternativeTitles",
                "altTitle", "alt_title", "otherNames", "other_names", "korean_title"
            ).forEach { key ->
                if (!obj.has(key) || obj.isNull(key)) return@forEach
                when (val value = obj.opt(key)) {
                    is JSONArray -> {
                        for (a in 0 until value.length()) {
                            when (val elem = value.opt(a)) {
                                is String -> elem.trim().takeIf { it.isNotBlank() && !it.equals("null", true) }?.let(rawAltTitles::add)
                                is JSONObject -> optCleanString(elem, "name")
                                    .ifBlank { optCleanString(elem, "title") }
                                    .takeIf { it.isNotBlank() }?.let(rawAltTitles::add)
                            }
                        }
                    }
                    is String -> {
                        value.split(",", ";", "|", "\n")
                            .map { it.trim() }
                            .filter { it.length >= 2 && !it.equals("null", true) }
                            .forEach(rawAltTitles::add)
                    }
                }
            }
            val mergedAltTitles = TitleMatchHelper.mergeAltTitles(title, rawAltTitles, maxCount = 12)

            drafts.add(
                FetchedManhwaDraft(
                    externalId = slug,
                    title = title,
                    normalizedKey = normalizeTitleKey(title),
                    synopsis = desc,
                    coverUrl = coverUrl,
                    coverRefererUrl = "${baseUrl.trimEnd('/')}/",
                    author = authorName,
                    status = status,
                    rating = obj.optDouble("rating", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    totalChapters = chapCount.coerceAtLeast(0L),
                    rawTags = rawTags.take(20),
                    sourceId = source.id,
                    sourceName = source.name,
                    sourceUrl = fullUrl,
                    lastUpdatedMillis = updatedMs,
                    latestChapterLabel = if (chapCount > 0L) "Bab $chapCount" else "",
                    recentChaptersSummary = recentSummary,
                    altTitles = mergedAltTitles
                )
            )
        }
        return drafts
    }

    private fun parseMadaraJsonArray(
        arr: JSONArray,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        val drafts = mutableListOf<FetchedManhwaDraft>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val titleObj = obj.optJSONObject("title") ?: continue
            val title = cleanSynopsisText(optCleanString(titleObj, "rendered"))
            if (title.isBlank()) continue
            val excerpt = cleanSynopsisText(optCleanString(obj.optJSONObject("excerpt"), "rendered")).take(1600)
            val link = optCleanString(obj, "link").ifBlank { baseUrl }
            val wpType = optCleanString(obj, "type").ifBlank { optCleanString(obj, "format") }
            if (isNovelEntry(title, link, rawType = wpType, extraContext = excerpt)) continue
            val updatedMs = parseIsoTimestamp(optCleanString(obj, "modified_gmt").ifBlank { optCleanString(obj, "date") })
                .takeIf { it > 0L } ?: System.currentTimeMillis()
            drafts.add(
                FetchedManhwaDraft(
                    externalId = optCleanString(obj, "id"),
                    title = title,
                    normalizedKey = normalizeTitleKey(title),
                    synopsis = excerpt,
                    coverUrl = "",
                    coverRefererUrl = "${baseUrl.trimEnd('/')}/",
                    author = "",
                    status = ManhwaStatus.ONGOING,
                    rating = 0.0,
                    totalChapters = 0L,
                    rawTags = emptyList(),
                    sourceId = source.id,
                    sourceName = source.name,
                    sourceUrl = link,
                    lastUpdatedMillis = updatedMs
                )
            )
        }
        return drafts
    }

    private fun fetchMadaraPage(
        source: ManhwaSource,
        cursor: FetchCursor?,
        query: String,
        targetGenre: String,
        maxItemsHint: Int
    ): CatalogPageResult {
        val page = cursor?.approxPageNumber()?.coerceAtLeast(1) ?: 1
        val base = normalizeBaseUrl(source.baseUrl)
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val perPage = maxItemsHint.coerceIn(10, 100)
        val url = if (cursor is FetchCursor.NextUrl) {
            cursor.url
        } else {
            "$base/wp-json/wp/v2/wp-manga?per_page=$perPage&page=$page${if (query.isNotBlank()) "&search=$encoded" else ""}"
        }
        return try {
            val resp = executeGet(url, preferJson = true, strictPaginationSource = source)
            val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
            if (resp.code !in 200..299 || !resp.body.trimStart().startsWith("[")) {
                return CatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    status = PageStatus.TRANSIENT_FAILURE,
                    errorMessage = "Endpoint Madara tidak tersedia (HTTP ${resp.code}).",
                    errorDetail = "Content-Type: ${resp.contentType.ifBlank { "-" }} · ${compactSnippet(resp.body)}",
                    httpCode = resp.code,
                    endpointUrl = resp.finalUrl,
                    finalUrl = resp.finalUrl,
                    contentType = resp.contentType,
                    responseSnippet = cls.snippet,
                    failureCategory = cls.failureCategory
                )
            }
            val rawArray = JSONArray(resp.body)
            if (rawArray.length() == 0) {
                return CatalogPageResult(
                    sourceId = source.id, sourceName = source.name, items = emptyList(),
                    nextCursor = null, rawItemCount = 0, status = PageStatus.EXHAUSTED,
                    httpCode = resp.code, endpointUrl = resp.finalUrl
                )
            }
            val rawDrafts = parseMadaraJsonArray(rawArray, source, base)
                .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
            val (valid, rejected) = applySeriesQualityGate(rawDrafts)
            val filtered = valid.filter { matchesTargetGenre(it, targetGenre) }
            val reachedEnd = resp.totalPagesHeader != null && page >= resp.totalPagesHeader
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                items = filtered,
                nextCursor = if (reachedEnd) null else FetchCursor.PageNumber(page + 1),
                rawItemCount = rawArray.length(),
                pageFingerprint = computeCatalogFingerprint(rawDrafts),
                status = if (reachedEnd) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT,
                httpCode = resp.code,
                endpointUrl = resp.finalUrl,
                finalUrl = resp.finalUrl,
                contentType = resp.contentType,
                rejectedJunkCount = rejected
            )
        } catch (e: Exception) {
            CatalogPageResult(
                sourceId = source.id,
                sourceName = source.name,
                status = PageStatus.TRANSIENT_FAILURE,
                errorMessage = "Gagal memuat ${source.name}.",
                errorDetail = formatExceptionDetail(e),
                endpointUrl = url,
                failureCategory = FetchFailureCategory.NETWORK_ERROR
            )
        }
    }

    private fun fetchCustomJson(
        source: ManhwaSource,
        query: String,
        targetGenre: String = "",
        maxItemsPerSource: Int = 45
    ): SourceFetchResult {
        val url = normalizeBaseUrl(source.baseUrl)
        return try {
            val resp = executeGet(url, preferJson = true)
            val trimmed = resp.body.trimStart()
            if (resp.code !in 200..299) {
                return SourceFetchResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    statusMessage = "HTTP ${resp.code} dari URL JSON kustom.",
                    success = false,
                    httpCode = resp.code,
                    endpointUrl = resp.finalUrl,
                    errorDetail = "Content-Type: ${resp.contentType.ifBlank { "-" }} · ${compactSnippet(resp.body)}"
                )
            }
            if ((!trimmed.startsWith("{") && !trimmed.startsWith("[")) || resp.contentType.contains("text/html", true)) {
                return SourceFetchResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    statusMessage = "URL tidak mengembalikan JSON valid.",
                    success = false,
                    httpCode = resp.code,
                    endpointUrl = resp.finalUrl,
                    errorDetail = "Content-Type: ${resp.contentType.ifBlank { "-" }} · ${compactSnippet(resp.body)}"
                )
            }
            val drafts = extractJsonCatalog(trimmed, source, url)
                .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
                .filter { matchesTargetGenre(it, targetGenre) }
                .take(maxItemsPerSource)
            SourceFetchResult(
                source.id, source.name, drafts,
                "Ditemukan ${drafts.size} manhwa dari feed JSON kustom.",
                success = true, httpCode = resp.code, endpointUrl = resp.finalUrl
            )
        } catch (e: Exception) {
            SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Gagal parsing JSON kustom.",
                success = false,
                endpointUrl = url,
                errorDetail = formatExceptionDetail(e)
            )
        }
    }

    /**
     * Fetches MangaDex chapters with clean null-safe titles, real publish timestamps,
     * language tags, and full pagination (up to 600 chapters).
     */
    suspend fun fetchMangaDexChapters(
        manhwaId: String,
        externalId: String,
        sourceName: String,
        preferredLanguage: String = "en",
        seriesCoverUrl: String = ""
    ): List<ChapterSummary> = withCancellableIo(Dispatchers.IO) {
        if (externalId.isBlank()) return@withCancellableIo emptyList()
        try {
            val allChapters = mutableListOf<ChapterSummary>()
            val langQuery = if (preferredLanguage.equals("id", ignoreCase = true)) {
                "translatedLanguage[]=id&translatedLanguage[]=en"
            } else {
                "translatedLanguage[]=en&translatedLanguage[]=id"
            }
            var offset = 0
            val pageLimit = 100
            var total = Int.MAX_VALUE
            var pageCountFetched = 0

            while (offset < total && pageCountFetched < 12) {
                MangaDexRateLimiter.awaitPermit()
                val url = "https://api.mangadex.org/manga/$externalId/feed?limit=$pageLimit&offset=$offset&$langQuery&order[chapter]=desc&contentRating[]=safe&contentRating[]=suggestive"
                val resp = executeGet(url, preferJson = true)
                val trimmed = resp.body.trimStart()
                if (resp.finalUrl.contains("/edge/challenge", ignoreCase = true) ||
                    resp.code !in 200..299 ||
                    !trimmed.startsWith("{") ||
                    resp.contentType.contains("text/html", ignoreCase = true)
                ) {
                    break
                }
                val root = JSONObject(trimmed)
                total = root.optInt("total", 0)
                val arr = root.optJSONArray("data") ?: JSONArray()
                if (arr.length() == 0) break

                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = optCleanString(obj, "id")
                    val attr = obj.optJSONObject("attributes") ?: continue
                    val numStr = optCleanString(attr, "chapter")
                    val num = numStr.toDoubleOrNull() ?: continue
                    val lang = optCleanString(attr, "translatedLanguage").lowercase().ifBlank { "en" }
                    val rawTitle = optCleanString(attr, "title")
                    val numDisplay = if (num % 1.0 == 0.0) num.toInt().toString() else num.toString()
                    val displayTitle = when {
                        rawTitle.isNotBlank() -> rawTitle
                        lang == "id" -> "Bab $numDisplay"
                        else -> "Chapter $numDisplay"
                    }
                    val rawPages = attr.optInt("pages", -1)
                    val extLink = optCleanString(attr, "externalUrl")
                    val isExternalRedirect = rawPages == 0 && extLink.startsWith("http", ignoreCase = true)
                    val pages = if (rawPages >= 0) rawPages else 10
                    val pubMs = normalizeEpochMillis(
                        parseIsoTimestamp(
                            optCleanString(attr, "readableAt")
                                .ifBlank { optCleanString(attr, "publishAt") }
                                .ifBlank { optCleanString(attr, "updatedAt") }
                        )
                    )
                    val isFutureRelease = pubMs > System.currentTimeMillis() + 60_000L
                    val accessState = when {
                        isFutureRelease -> ChapterAccessState.UPCOMING
                        isExternalRedirect -> ChapterAccessState.EXTERNAL
                        rawPages > 0 && extLink.isBlank() -> ChapterAccessState.FREE
                        else -> ChapterAccessState.UNVERIFIED
                    }
                    allChapters.add(
                        ChapterSummary(
                            id = id,
                            manhwaId = manhwaId,
                            number = num,
                            title = displayTitle,
                            sourceName = sourceName,
                            externalUrl = if (isExternalRedirect) extLink else "https://mangadex.org/chapter/$id",
                            pageCount = pages,
                            languageCode = lang,
                            publishedAtMillis = pubMs,
                            thumbnailUrl = seriesCoverUrl,
                            isLocked = isFutureRelease,
                            unlockAtMillis = if (isFutureRelease) pubMs else 0L,
                            lockReason = when {
                                isFutureRelease -> "Belum dirilis"
                                isExternalRedirect -> "Bab resmi eksternal"
                                else -> ""
                            },
                            accessState = accessState
                        )
                    )
                }
                offset += pageLimit
                pageCountFetched++
            }

            allChapters
                .groupBy { "${it.number}_${it.languageCode}" }
                .values
                .map { group -> group.maxByOrNull { it.publishedAtMillis } ?: group.first() }
                .sortedWith(
                    compareByDescending<ChapterSummary> { it.number }
                        .thenBy { if (it.languageCode == preferredLanguage) 0 else 1 }
                )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchMangaDexChapterPages(chapterId: String): List<ChapterPage> = withCancellableIo(Dispatchers.IO) {
        if (chapterId.isBlank()) return@withCancellableIo emptyList()
        try {
            MangaDexRateLimiter.awaitPermit(MangaDexEndpoint.AT_HOME)
            val resp = executeGet("https://api.mangadex.org/at-home/server/$chapterId", preferJson = true)
            val trimmed = resp.body.trimStart()
            if (resp.finalUrl.contains("/edge/challenge", ignoreCase = true) ||
                resp.code !in 200..299 ||
                resp.contentType.contains("text/html", ignoreCase = true) ||
                !trimmed.startsWith("{")
            ) {
                return@withCancellableIo emptyList()
            }
            val root = JSONObject(trimmed)
            val baseUrl = optCleanString(root, "baseUrl")
            val chapterObj = root.optJSONObject("chapter") ?: return@withCancellableIo emptyList()
            val hash = optCleanString(chapterObj, "hash")
            val dataArr = chapterObj.optJSONArray("dataSaver") ?: chapterObj.optJSONArray("data") ?: JSONArray()
            val folder = if (chapterObj.has("dataSaver")) "data-saver" else "data"
            val pages = mutableListOf<ChapterPage>()
            for (i in 0 until dataArr.length()) {
                val file = dataArr.optString(i)
                if (file.isNotBlank() && !file.equals("null", true)) {
                    pages.add(ChapterPage(index = i, imageUrl = "$baseUrl/$folder/$hash/$file"))
                }
            }
            pages
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Extracts full chapter lists from non-MangaDex scanlation sites:
     * 1) HeanCMS & IkenCMS series/chapter APIs (with pagination so Ch 1..N are all fetched)
     * 2) HTML anchors + Next.js __NEXT_DATA__ / __next_f RSC payloads + WP/Madara AJAX
     * 3) Strict novel series rejection if API/page flags series as novel
     * 4) Guaranteed 1..N fallback gap-fill if site SSR only exposed latest ~10 chapters (e.g. Ch 63..72)
     */
    suspend fun fetchGenericWebsiteChapters(
        manhwaId: String,
        seriesUrl: String,
        sourceName: String,
        preferredLanguage: String = "en",
        seriesCoverUrl: String = "",
        externalId: String = "",
        expectedTotalChapters: Long = 0L
    ): List<ChapterSummary> = fetchGenericWebsiteChaptersDetailed(
        manhwaId = manhwaId,
        seriesUrl = seriesUrl,
        sourceName = sourceName,
        preferredLanguage = preferredLanguage,
        seriesCoverUrl = seriesCoverUrl,
        externalId = externalId,
        expectedTotalChapters = expectedTotalChapters
    ).chapters

    suspend fun fetchGenericWebsiteChaptersDetailed(
        manhwaId: String,
        seriesUrl: String,
        sourceName: String,
        preferredLanguage: String = "en",
        seriesCoverUrl: String = "",
        externalId: String = "",
        expectedTotalChapters: Long = 0L
    ): ChapterFetchOutcome = withCancellableIo(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(seriesUrl)
        if (cleanUrl.isBlank()) {
            return@withCancellableIo ChapterFetchOutcome(
                chapters = emptyList(),
                fetchState = SourceFetchState.FAILED,
                failureCategory = FetchFailureCategory.NETWORK_ERROR,
                errorMessage = "URL seri kosong."
            )
        }
        try {
            val parsedRoute = MangaRouteParser.parse(cleanUrl)
            val uri = URI(cleanUrl)
            val host = parsedRoute.normalizedHost.ifBlank { uri.host.orEmpty().lowercase().removePrefix("www.") }
            if (host.isBlank()) {
                return@withCancellableIo ChapterFetchOutcome(
                    chapters = emptyList(),
                    fetchState = SourceFetchState.FAILED,
                    failureCategory = FetchFailureCategory.NETWORK_ERROR,
                    errorMessage = "Host tidak valid."
                )
            }
            val origin = "${uri.scheme ?: "https"}://${uri.host ?: host}"
            val rawSeriesSlug = parsedRoute.rawSeriesSlug.ifBlank {
                externalId.trim().substringBefore('?').substringBefore('#')
            }
            val canonicalSeriesUrl = parsedRoute.canonicalSeriesUrl.ifBlank { cleanUrl }

            val isAsuraHost = host.contains("asura", ignoreCase = true)
            val found = linkedMapOf<Double, ChapterSummary>()
            var detectedTotal = expectedTotalChapters.toInt().coerceAtLeast(0)
            var discoveredSeriesId = ""
            var discoveredAsNovel = false
            var isConfirmedOneshot = false
            var hasJsShellEvidence = false
            var lastHttpCode = 0
            var lastFailureCategory = FetchFailureCategory.NONE
            var sawApiSuccess = false
            val numRx = Regex("""(?:chapter|ch|bab)[-_/\s]*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
            val explicitOneshotRx = Regex(
                """"(?:is_oneshot|isOneshot|oneshot)"\s*:\s*true|"(?:format|type|series_type|seriesType|genre|tag)"\s*:\s*"[^"]*one[\s_-]?shot[^"]*"""",
                RegexOption.IGNORE_CASE
            )

            fun buildChapterHref(rawSlugOrUrl: String, fallbackNumDisplay: String): String {
                val raw = rawSlugOrUrl.trim()
                if (raw.isBlank()) {
                    return if (isAsuraHost) {
                        "${canonicalSeriesUrl.trimEnd('/')}/chapter/$fallbackNumDisplay"
                    } else {
                        "${canonicalSeriesUrl.trimEnd('/')}/chapter-$fallbackNumDisplay"
                    }
                }
                if (raw.startsWith("http", ignoreCase = true)) return raw
                if (raw.startsWith("//")) return "https:$raw"
                if (raw.startsWith("/")) return "$origin$raw"
                if (canonicalSeriesUrl.contains("/series/", true) || canonicalSeriesUrl.contains("/comic/", true) ||
                    canonicalSeriesUrl.contains("/comics/", true) || canonicalSeriesUrl.contains("/manga/", true) ||
                    canonicalSeriesUrl.contains("/manhwa/", true)
                ) {
                    return "${canonicalSeriesUrl.trimEnd('/')}/${raw.trimStart('/')}"
                }
                return if (rawSeriesSlug.isNotBlank()) {
                    "${MangaRouteParser.buildCanonicalSeriesUrl(origin, rawSeriesSlug).trimEnd('/')}/${raw.trimStart('/')}"
                } else {
                    "${canonicalSeriesUrl.trimEnd('/')}/${raw.trimStart('/')}"
                }
            }

            fun upsertChapter(
                num: Double,
                rawId: String,
                rawTitle: String,
                externalUrl: String,
                pubMs: Long,
                lockInfo: ChapterLockInfo = ChapterLockInfo()
            ) {
                if (num < 0.0 || num > 20000.0) return
                val numDisplay = if (num % 1.0 == 0.0) num.toInt().toString() else num.toString()
                val (cleanedSubtitle, parsedRelMs) = cleanChapterSubtitleAndTimestamp(rawTitle)
                val cleanTitle = cleanedSubtitle.trim().take(90)
                val finalTitle = when {
                    cleanTitle.isNotBlank() && !cleanTitle.equals("null", true) && !cleanTitle.contains("http", true) -> cleanTitle
                    preferredLanguage == "en" -> "Chapter $numDisplay"
                    else -> "Bab $numDisplay"
                }
                val resolvedPubMs = normalizeEpochMillis(
                    when {
                        pubMs > 0L -> pubMs
                        parsedRelMs > 0L -> parsedRelMs
                        else -> 0L
                    }
                )
                val normalizedUnlockMs = normalizeEpochMillis(lockInfo.unlockAtMillis)
                val nowMs = System.currentTimeMillis()
                val resolvedAccessState = when {
                    normalizedUnlockMs > nowMs + 60_000L -> ChapterAccessState.UPCOMING
                    lockInfo.isLocked -> ChapterAccessState.PAID
                    lockInfo.explicitlyUnlocked || lockInfo.hasExplicitFreeSignal -> ChapterAccessState.FREE
                    else -> ChapterAccessState.UNVERIFIED
                }
                val id = rawId.trim().takeIf { it.isNotBlank() && !it.equals("null", true) }
                    ?: "web_${manhwaId}_$numDisplay".replace(".", "_")
                val candidate = ChapterSummary(
                    id = id,
                    manhwaId = manhwaId,
                    number = num,
                    title = finalTitle,
                    sourceName = sourceName,
                    externalUrl = externalUrl,
                    pageCount = 0,
                    languageCode = preferredLanguage,
                    publishedAtMillis = resolvedPubMs,
                    thumbnailUrl = seriesCoverUrl,
                    isLocked = resolvedAccessState == ChapterAccessState.PAID || resolvedAccessState == ChapterAccessState.UPCOMING,
                    coinPrice = lockInfo.coinPrice,
                    unlockAtMillis = normalizedUnlockMs,
                    lockReason = lockInfo.reason,
                    accessState = resolvedAccessState
                )
                val existing = found[num]
                if (existing == null) {
                    found[num] = candidate
                } else {
                    val preferNewId = existing.id.startsWith("web_") && !id.startsWith("web_")
                    val preferNewTitle = existing.title.length < finalTitle.length &&
                        !finalTitle.startsWith("Bab ") && !finalTitle.startsWith("Chapter ")
                    val shouldLock = if (lockInfo.explicitlyUnlocked) {
                        false
                    } else {
                        existing.isLocked || candidate.isLocked
                    }
                    val bestPublished = when {
                        existing.publishedAtMillis > 0L -> existing.publishedAtMillis
                        candidate.publishedAtMillis > 0L -> candidate.publishedAtMillis
                        else -> 0L
                    }
                    val mergedCoin = maxOf(existing.coinPrice, candidate.coinPrice)
                    val mergedUnlock = maxOf(existing.unlockAtMillis, candidate.unlockAtMillis)
                    val mergedAccess = when {
                        mergedUnlock > nowMs + 60_000L -> ChapterAccessState.UPCOMING
                        shouldLock -> ChapterAccessState.PAID
                        lockInfo.explicitlyUnlocked || candidate.accessState == ChapterAccessState.FREE || existing.accessState == ChapterAccessState.FREE -> ChapterAccessState.FREE
                        else -> ChapterAccessState.UNVERIFIED
                    }
                    val mergedReason = when {
                        !shouldLock -> ""
                        candidate.isLocked && candidate.lockReason.isNotBlank() &&
                            (candidate.coinPrice >= existing.coinPrice || existing.lockReason.isBlank()) -> candidate.lockReason
                        existing.lockReason.isNotBlank() -> existing.lockReason
                        else -> candidate.lockReason
                    }
                    found[num] = existing.copy(
                        id = if (preferNewId) candidate.id else existing.id,
                        title = if (preferNewTitle) candidate.title else existing.title,
                        externalUrl = if (candidate.externalUrl.startsWith("http") &&
                            (!existing.externalUrl.startsWith("http") || preferNewId)
                        ) candidate.externalUrl else existing.externalUrl,
                        publishedAtMillis = bestPublished,
                        isLocked = shouldLock,
                        coinPrice = if (shouldLock) mergedCoin else 0,
                        unlockAtMillis = if (shouldLock) mergedUnlock else 0L,
                        lockReason = mergedReason,
                        accessState = mergedAccess
                    )
                }
            }

            fun extractChaptersFromHtmlAnchors(rawHtml: String, targetOrigin: String) {
                val strippedHtml = stripHtmlChrome(rawHtml, stripSvg = false).first
                val anchorRx = Regex(
                    """<a\b[^>]*href=["']([^"']*?(?:chapter|ch|bab)[-_/\s]?\d+(?:\.\d+)?[^"'?#]*)["'][^>]*>(.*?)</a>""",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                )
                val timeDatetimeRx = Regex("""<time\b[^>]*\bdatetime=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                val humanDateRx = Regex(
                    """\b(\d{4}-\d{2}-\d{2}|(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+\d{1,2},?\s+\d{4}|\d{1,2}\s+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+\d{4})\b""",
                    RegexOption.IGNORE_CASE
                )
                anchorRx.findAll(strippedHtml).forEach { m ->
                    val rawHref = m.groupValues[1].trim()
                    val fullHref = when {
                        rawHref.startsWith("http") -> rawHref
                        rawHref.startsWith("//") -> "https:$rawHref"
                        rawHref.startsWith("/") -> "$targetOrigin$rawHref"
                        else -> "$targetOrigin/$rawHref"
                    }
                    if (!ContentQualityScorer.isChapterUrlBelongingToSeries(fullHref, canonicalSeriesUrl, rawSeriesSlug)) {
                        return@forEach
                    }
                    val numStr = numRx.find(rawHref)?.groupValues?.getOrNull(1) ?: return@forEach
                    val num = numStr.toDoubleOrNull() ?: return@forEach
                    val innerHtml = m.groupValues[2]
                    val plainInner = decodeHtmlEntities(innerHtml.replace(Regex("<[^>]+>"), " "))
                        .replace(Regex("""\s+"""), " ")
                        .trim()

                    val prevCloseA = strippedHtml.lastIndexOf("</a>", m.range.first, ignoreCase = true)
                        .let { if (it >= 0) it + 4 else 0 }
                    val prevLi = strippedHtml.lastIndexOf("<li", m.range.first, ignoreCase = true)
                    val searchFloor = maxOf(prevCloseA, m.range.first - 220).coerceAtLeast(0)
                    val rowStart = if (prevLi >= searchFloor) prevLi else maxOf(prevCloseA, m.range.first - 80).coerceAtLeast(0)
                    val nextOpenA = strippedHtml.indexOf("<a", m.range.last + 1, ignoreCase = true)
                        .let { if (it >= 0) it else strippedHtml.length }
                    val nextCloseLi = strippedHtml.indexOf("</li>", m.range.last + 1, ignoreCase = true)
                        .let { if (it >= 0) it + 5 else strippedHtml.length }
                    val rowEnd = minOf(nextOpenA, nextCloseLi, m.range.last + 260).coerceAtMost(strippedHtml.length)
                    val rowHtml = strippedHtml.substring(
                        rowStart.coerceAtMost(m.range.first),
                        rowEnd.coerceAtLeast(m.range.last + 1)
                    )
                    val plainRow = decodeHtmlEntities(rowHtml.replace(Regex("<[^>]+>"), " "))
                        .replace(Regex("""\s+"""), " ")
                        .trim()

                    val (cleanedTitle, relMsInner) = cleanChapterSubtitleAndTimestamp(plainInner)
                    val timeAttrMs = timeDatetimeRx.find(rowHtml)?.groupValues?.getOrNull(1)
                        ?.let(::parseFlexibleTimestamp) ?: 0L
                    val rowRelMs = if (relMsInner > 0L) {
                        relMsInner
                    } else {
                        cleanChapterSubtitleAndTimestamp(plainRow).second
                            .takeIf { it > 0L }
                            ?: humanDateRx.find(plainRow)?.groupValues?.getOrNull(1)
                                ?.let(::parseFlexibleTimestamp)
                            ?: 0L
                    }
                    val finalPubMs = timeAttrMs.takeIf { it > 0L } ?: rowRelMs
                    val safeTitle = if (cleanedTitle.length in 3..80) cleanedTitle else ""
                    val htmlLock = detectHtmlChapterLock(rowHtml, "$plainInner $plainRow")
                    upsertChapter(num, "", safeTitle, fullHref, finalPubMs, htmlLock)
                }
            }

            fun parseChapterJsonArray(arr: JSONArray?, defaultLocked: Boolean = false) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val ch = arr.optJSONObject(i) ?: continue
                    val slug = optCleanString(ch, "chapter_slug")
                        .ifBlank { optCleanString(ch, "slug") }
                        .ifBlank { optCleanString(ch, "url") }
                    val name = optCleanString(ch, "chapter_name")
                        .ifBlank { optCleanString(ch, "title") }
                        .ifBlank { optCleanString(ch, "name") }
                    if (name.contains("oneshot", ignoreCase = true) || name.contains("one-shot", ignoreCase = true)) {
                        isConfirmedOneshot = true
                    }
                    val numFromField = listOf("chapter_number", "chapterNumber", "chapterNum", "chap_number", "number", "index", "chapter")
                        .firstNotNullOfOrNull { key ->
                            val v = optCleanString(ch, key)
                            v.toDoubleOrNull()
                        }
                    val numFromText = numRx.find("$name $slug")?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                        ?: Regex("""(\d+(?:\.\d+)?)$""").find(name)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                    val num = numFromField ?: numFromText ?: continue
                    val numDisplay = if (num % 1.0 == 0.0) num.toInt().toString() else num.toString()
                    val href = buildChapterHref(slug, numDisplay)
                    val chTitle = optCleanString(ch, "chapter_title")
                        .ifBlank { name }
                    val pubMs = extractChapterTimestampFromJson(ch)
                    val chId = optCleanString(ch, "id").takeIf { it.isNotBlank() }
                        ?.let { "api_${manhwaId}_$it" } ?: ""
                    val lockInfo = detectChapterLock(
                        obj = ch,
                        defaultLocked = defaultLocked,
                        dateParser = ::parseIsoTimestamp
                    )
                    upsertChapter(num, chId, chTitle, href, pubMs, lockInfo)
                }
            }

            fun inspectSeriesJsonObject(rootObj: JSONObject): Boolean {
                val dataObj = rootObj.optJSONObject("data")
                val obj = dataObj?.optJSONObject("post")
                    ?: dataObj?.optJSONObject("series")
                    ?: dataObj
                    ?: rootObj.optJSONObject("series")
                    ?: rootObj.optJSONObject("post")
                    ?: rootObj
                if (obj.optBoolean("isNovel", false) || obj.optBoolean("is_novel", false)) {
                    discoveredAsNovel = true
                    return false
                }
                if (obj.optBoolean("is_oneshot", false) || obj.optBoolean("isOneshot", false) ||
                    obj.optBoolean("oneshot", false)
                ) {
                    isConfirmedOneshot = true
                }
                val sType = optCleanString(obj, "series_type")
                    .ifBlank { optCleanString(obj, "seriesType") }
                    .ifBlank { optCleanString(obj, "type") }
                if (sType.contains("novel", ignoreCase = true)) {
                    discoveredAsNovel = true
                    return false
                }
                if (sType.contains("oneshot", ignoreCase = true) || sType.contains("one-shot", ignoreCase = true)) {
                    isConfirmedOneshot = true
                }
                val tagsArr = obj.optJSONArray("tags") ?: obj.optJSONArray("genres")
                if (tagsArr != null) {
                    for (t in 0 until tagsArr.length()) {
                        val item = tagsArr.opt(t)
                        val tName = when (item) {
                            is JSONObject -> optCleanString(item, "name")
                            is String -> item
                            else -> ""
                        }
                        if (tName.contains("oneshot", ignoreCase = true) || tName.contains("one-shot", ignoreCase = true)) {
                            isConfirmedOneshot = true
                        }
                    }
                }
                val sid = optCleanString(obj, "id")
                    .ifBlank { optCleanString(obj, "series_id") }
                    .ifBlank { optCleanString(obj, "postId") }
                if (sid.isNotBlank() && discoveredSeriesId.isBlank()) discoveredSeriesId = sid

                val reportedTotal = listOf(
                    obj.optInt("total_chapters", -1),
                    obj.optInt("totalChapters", -1),
                    obj.optInt("chapter_count", -1),
                    obj.optInt("chapterCount", -1),
                    obj.optInt("chapters_count", -1),
                    obj.optJSONObject("_count")?.optInt("chapters", -1) ?: -1,
                    obj.optJSONObject("meta")?.optInt("chapters_count", -1) ?: -1
                ).firstOrNull { it > 0 } ?: 0
                if (reportedTotal > detectedTotal) detectedTotal = reportedTotal

                val seasons = obj.optJSONArray("seasons")
                if (seasons != null) {
                    for (s in 0 until seasons.length()) {
                        parseChapterJsonArray(seasons.optJSONObject(s)?.optJSONArray("chapters"))
                    }
                }
                parseChapterJsonArray(obj.optJSONArray("chapters"))
                parseChapterJsonArray(obj.optJSONArray("free_chapters"), defaultLocked = false)
                parseChapterJsonArray(obj.optJSONArray("paid_chapters"), defaultLocked = true)
                parseChapterJsonArray(rootObj.optJSONArray("chapters"))
                parseChapterJsonArray(rootObj.optJSONArray("data"))
                return found.isNotEmpty() || discoveredSeriesId.isNotBlank()
            }

            fun fetchPaginatedChapterApis(seriesId: String) {
                if (seriesId.isBlank()) return
                val isValirHost = host.contains("valirscans", ignoreCase = true)
                val chapterEndpoints = buildList {
                    if (isValirHost) {
                        add("$origin/api/chapter/query")
                        add("$origin/api/chapters")
                        if (!host.startsWith("api.")) {
                            add("https://api.$host/chapter/query")
                            add("https://api.$host/api/chapters")
                        }
                    } else {
                        if (!host.startsWith("api.")) add("https://api.$host/chapter/query") else add("$origin/chapter/query")
                        add("$origin/api/chapter/query")
                        add("$origin/api/chapters")
                        if (!host.startsWith("api.")) add("https://api.$host/api/chapters")
                    }
                }.filter { it.isNotBlank() }.distinct()

                val maxSafePages = 30
                for (ep in chapterEndpoints) {
                    val isIkenChapters = ep.endsWith("/chapters")
                    val seenPageFingerprints = mutableSetOf<String>()
                    var pageSizeHint = 0
                    var confirmedEndpointComplete = false
                    var cursorSkip = 0
                    for (page in 1..maxSafePages) {
                        val url = if (isIkenChapters) {
                            "$ep?postId=$seriesId&skip=$cursorSkip&take=200&order=desc"
                        } else {
                            "$ep?page=$page&perPage=200&series_id=$seriesId&order=desc"
                        }
                        try {
                            val resp = executeGet(url, preferJson = true, referer = canonicalSeriesUrl)
                            val trimmed = resp.body.trimStart()
                            if (resp.code !in 200..299 || (!trimmed.startsWith("{") && !trimmed.startsWith("["))) break
                            val beforePageCount = found.size
                            val arr: JSONArray?
                            var lastPage = 0
                            if (trimmed.startsWith("[")) {
                                arr = JSONArray(trimmed)
                            } else {
                                val root = JSONObject(trimmed)
                                val metaObj = root.optJSONObject("meta") ?: root.optJSONObject("pagination")
                                val totalMeta = listOf(
                                    metaObj?.optInt("total", -1) ?: -1,
                                    metaObj?.optInt("totalItems", -1) ?: -1,
                                    root.optInt("total", -1)
                                ).firstOrNull { it > 0 } ?: 0
                                if (totalMeta > detectedTotal) detectedTotal = totalMeta
                                lastPage = listOf(
                                    metaObj?.optInt("last_page", -1) ?: -1,
                                    metaObj?.optInt("lastPage", -1) ?: -1,
                                    metaObj?.optInt("total_pages", -1) ?: -1,
                                    metaObj?.optInt("totalPages", -1) ?: -1
                                ).firstOrNull { it > 0 } ?: 0
                                arr = root.optJSONArray("data")
                                    ?: root.optJSONArray("chapters")
                                    ?: root.optJSONObject("post")?.optJSONArray("chapters")
                                    ?: root.optJSONObject("data")?.optJSONArray("chapters")
                            }
                            // Stop rule 1: empty response
                            if (arr == null || arr.length() == 0) {
                                confirmedEndpointComplete = beforePageCount > 0 || page > 1
                                break
                            }
                            // Stop rule 3: repeated page fingerprint
                            val firstItem = arr.optJSONObject(0)
                            val lastItem = arr.optJSONObject(arr.length() - 1)
                            val fingerprint = buildString {
                                append(arr.length()).append('|')
                                append(optCleanString(firstItem, "id")).append('|')
                                append(optCleanString(firstItem, "chapter_number").ifBlank { optCleanString(firstItem, "number") }).append('|')
                                append(optCleanString(lastItem, "id")).append('|')
                                append(optCleanString(lastItem, "chapter_number").ifBlank { optCleanString(lastItem, "number") })
                            }
                            if (!seenPageFingerprints.add(fingerprint)) {
                                confirmedEndpointComplete = true
                                break
                            }
                            parseChapterJsonArray(arr)
                            if (page == 1 && pageSizeHint == 0) {
                                pageSizeHint = arr.length()
                            }
                            cursorSkip += arr.length()
                            val addedUnique = found.size - beforePageCount
                            // Stop rule 2: zero new unique chapters added
                            if (addedUnique == 0) {
                                confirmedEndpointComplete = true
                                break
                            }
                            // Stop rule 4: server reported last page reached
                            if (lastPage > 0 && page >= lastPage) {
                                confirmedEndpointComplete = true
                                break
                            }
                            // Stop rule 5: unique chapters reached server-reported total
                            if (detectedTotal > 0 && found.size >= detectedTotal) {
                                confirmedEndpointComplete = true
                                break
                            }
                            // Also stop if server returned fewer items than its own page 1 cap when no total is known
                            if (lastPage == 0 && detectedTotal == 0 && page > 1 && pageSizeHint > 0 && arr.length() < pageSizeHint) {
                                confirmedEndpointComplete = true
                                break
                            }
                        } catch (_: Exception) {
                            break
                        }
                    }
                    // Do not abandon alternate endpoints merely because found.size grew;
                    // stop only once pagination finished cleanly or reached the server-reported total.
                    if (found.isNotEmpty() && (confirmedEndpointComplete && (detectedTotal == 0 || found.size >= detectedTotal))) {
                        break
                    }
                }
            }

            // 1. Probe API series endpoints first
            if (isAsuraHost && rawSeriesSlug.isNotBlank()) {
                val asuraNormalizedSlug = cleanAsuraSlug(rawSeriesSlug)
                val asuraApiSlugs = listOf(rawSeriesSlug, asuraNormalizedSlug).filter { it.isNotBlank() }.distinct()
                val asuraChCandidates = asuraApiSlugs.flatMap { slug ->
                    listOf(
                        "https://asurascans.com/api/series/$slug/chapters",
                        "$origin/api/series/$slug/chapters"
                    )
                }.distinct()
                for (ep in asuraChCandidates) {
                    try {
                        val resp = executeGet(ep, preferJson = true, referer = "https://asurascans.com/")
                        val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                        lastHttpCode = resp.code
                        lastFailureCategory = cls.failureCategory
                        val trimmed = resp.body.trimStart()
                        if (resp.code in 200..299 && trimmed.startsWith("{")) {
                            val root = JSONObject(trimmed)
                            val arr = root.optJSONArray("data") ?: root.optJSONArray("chapters")
                            if (arr != null && arr.length() > 0) {
                                sawApiSuccess = true
                                for (i in 0 until arr.length()) {
                                    val ch = arr.optJSONObject(i) ?: continue
                                    val num = optCleanString(ch, "number").toDoubleOrNull()
                                        ?: optCleanString(ch, "chapter_number").toDoubleOrNull()
                                        ?: continue
                                    val numDisplay = if (num % 1.0 == 0.0) num.toInt().toString() else num.toString()
                                    val chTitle = optCleanString(ch, "title").ifBlank { optCleanString(ch, "name") }
                                        .replace(Regex("""^\{([^}]+)\}$"""), "($1)")
                                        .trim()
                                    val pubMs = extractChapterTimestampFromJson(ch)
                                    val chId = optCleanString(ch, "id").takeIf { it.isNotBlank() }
                                        ?.let { "asura_${manhwaId}_$it" } ?: ""
                                    val lockInfo = detectChapterLock(
                                        obj = ch,
                                        defaultLocked = false,
                                        dateParser = ::parseIsoTimestamp
                                    )
                                    // Preserve rawSeriesSlug (with 8-hex hash) on navigation URLs!
                                    val chUrl = "https://asurascans.com/comics/$rawSeriesSlug/chapter/$numDisplay"
                                    upsertChapter(num, chId, chTitle, chUrl, pubMs, lockInfo)
                                }
                                if (found.isNotEmpty()) {
                                    val sorted = found.values.sortedByDescending { it.number }.take(2000)
                                    return@withCancellableIo ChapterFetchOutcome(
                                        chapters = sorted,
                                        fetchState = SourceFetchState.SUCCESS,
                                        failureCategory = FetchFailureCategory.NONE,
                                        httpCode = resp.code,
                                        knownTotalChapters = maxOf(detectedTotal, sorted.size).toLong(),
                                        isConfirmedComplete = true,
                                        isConfirmedOneshot = isConfirmedOneshot,
                                        canonicalSeriesUrl = canonicalSeriesUrl
                                    )
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
            if (rawSeriesSlug.isNotBlank() && !host.contains("mangadex.org", true)) {
                val isValirSeriesHost = host.contains("valirscans", ignoreCase = true)
                val seriesApiCandidates = buildList {
                    if (isValirSeriesHost) {
                        add("$origin/api/series/$rawSeriesSlug")
                        add("$origin/api/posts?slug=$rawSeriesSlug")
                        add("$origin/api/post?slug=$rawSeriesSlug")
                        if (!host.startsWith("api.")) {
                            add("https://api.$host/series/$rawSeriesSlug")
                            add("https://api.$host/api/series/$rawSeriesSlug")
                            add("https://api.$host/api/posts?slug=$rawSeriesSlug")
                        }
                    } else {
                        if (!host.startsWith("api.")) add("https://api.$host/series/$rawSeriesSlug") else add("$origin/series/$rawSeriesSlug")
                        add("$origin/api/series/$rawSeriesSlug")
                        if (!host.startsWith("api.")) add("https://api.$host/api/series/$rawSeriesSlug")
                        add("$origin/api/posts?slug=$rawSeriesSlug")
                        if (!host.startsWith("api.")) add("https://api.$host/api/posts?slug=$rawSeriesSlug")
                        add("$origin/api/post?slug=$rawSeriesSlug")
                    }
                }.filter { it.isNotBlank() }.distinct()
                for (apiUrl in seriesApiCandidates) {
                    if (discoveredAsNovel) break
                    try {
                        val resp = executeGet(apiUrl, preferJson = true, referer = canonicalSeriesUrl)
                        val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                        lastHttpCode = resp.code
                        lastFailureCategory = cls.failureCategory
                        if (cls.isCloudflareChallenge || cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429) break
                        val trimmed = resp.body.trimStart()
                        if (resp.code in 200..299 && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
                            val ok = if (trimmed.startsWith("{")) {
                                val rootObj = JSONObject(trimmed)
                                val postsArr = rootObj.optJSONArray("posts")
                                if (postsArr != null && postsArr.length() > 0) {
                                    var matchedPost: JSONObject? = null
                                    for (pIdx in 0 until postsArr.length()) {
                                        val p = postsArr.optJSONObject(pIdx) ?: continue
                                        if (optCleanString(p, "slug").equals(rawSeriesSlug, ignoreCase = true)) {
                                            matchedPost = p
                                            break
                                        }
                                    }
                                    matchedPost?.let { inspectSeriesJsonObject(it) } ?: false
                                } else {
                                    inspectSeriesJsonObject(rootObj)
                                }
                            } else {
                                val arr = JSONArray(trimmed)
                                val firstObj = arr.optJSONObject(0)
                                if (firstObj != null) inspectSeriesJsonObject(firstObj) else false
                            }
                            if (discoveredAsNovel) {
                                return@withCancellableIo ChapterFetchOutcome(
                                    chapters = emptyList(),
                                    fetchState = SourceFetchState.EMPTY,
                                    failureCategory = FetchFailureCategory.NONE,
                                    httpCode = resp.code,
                                    canonicalSeriesUrl = canonicalSeriesUrl,
                                    errorMessage = "Seri berupa novel."
                                )
                            }
                            if (ok) {
                                sawApiSuccess = true
                                break
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
                if (discoveredSeriesId.isNotBlank() &&
                    (found.isEmpty() || (found.keys.minOrNull() ?: 2.0) > 1.0 || found.size < detectedTotal)
                ) {
                    fetchPaginatedChapterApis(discoveredSeriesId)
                }
            }

            // 2. Fetch HTML series page if API didn't already give complete 1..N chapters
            val needHtmlFetch = found.isEmpty() ||
                (found.size == 1 && !isConfirmedOneshot) ||
                (found.keys.minOrNull() ?: Double.MAX_VALUE) > 1.0 ||
                (detectedTotal > found.size) ||
                found.size < 15

            if (needHtmlFetch && !discoveredAsNovel &&
                lastFailureCategory != FetchFailureCategory.CLOUDFLARE_CHALLENGE &&
                lastFailureCategory != FetchFailureCategory.RATE_LIMITED_429
            ) {
                val htmlCandidates = buildList {
                    add(canonicalSeriesUrl)
                    if (cleanUrl != canonicalSeriesUrl) add(cleanUrl)
                    if (isAsuraHost && rawSeriesSlug.isNotBlank()) {
                        add("$origin/comics/$rawSeriesSlug")
                        add("$origin/series/$rawSeriesSlug")
                        if (host.contains("asurascans.com", ignoreCase = true)) {
                            add("https://asuracomic.net/comics/$rawSeriesSlug")
                            add("https://asuracomic.net/series/$rawSeriesSlug")
                        } else if (host.contains("asuracomic.net", ignoreCase = true)) {
                            add("https://asurascans.com/comics/$rawSeriesSlug")
                            add("https://asurascans.com/series/$rawSeriesSlug")
                        }
                    }
                }.distinct()

                for (pageTargetUrl in htmlCandidates) {
                    val targetHost = runCatching { URI(pageTargetUrl).host ?: host }.getOrDefault(host)
                    val targetOrigin = "${uri.scheme ?: "https"}://$targetHost"
                    val resp = runCatching { executeGet(pageTargetUrl, preferJson = false, referer = targetOrigin) }.getOrNull()
                        ?: continue
                    val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                    lastHttpCode = resp.code
                    lastFailureCategory = cls.failureCategory
                    if (cls.isCloudflareChallenge || cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429 ||
                        resp.code == 402
                    ) {
                        break
                    }
                    if (resp.code !in 200..299 || resp.body.isBlank()) continue
                    val html = resp.body
                    if (hasJsChapterShellEvidence(html)) hasJsShellEvidence = true
                    val unescaped = html.replace("\\\"", "\"").replace("\\/", "/")
                    if (explicitOneshotRx.containsMatchIn(unescaped)) {
                        isConfirmedOneshot = true
                    }

                    // Reject series if page explicitly marks it as a novel
                    if (Regex(""""(?:isNovel|is_novel)"\s*:\s*true|"(?:series_type|seriesType)"\s*:\s*"[^"]*novel[^"]*"""", RegexOption.IGNORE_CASE).containsMatchIn(unescaped)) {
                        return@withCancellableIo ChapterFetchOutcome(
                            chapters = emptyList(),
                            fetchState = SourceFetchState.EMPTY,
                            httpCode = resp.code,
                            canonicalSeriesUrl = canonicalSeriesUrl,
                            errorMessage = "Seri berupa novel."
                        )
                    }

                    if (discoveredSeriesId.isBlank()) {
                        val idMatch = Regex(""""(?:series_id|postId|seriesId)"\s*:\s*(\d{1,12})""").find(unescaped)
                            ?: Regex("""data-id=["'](\d{1,12})["']""", RegexOption.IGNORE_CASE).find(html)
                        val foundId = idMatch?.groupValues?.getOrNull(1).orEmpty()
                        if (foundId.isNotBlank()) {
                            discoveredSeriesId = foundId
                            fetchPaginatedChapterApis(foundId)
                        }
                    }

                    Regex(""""(?:total_chapters|totalChapters|chapters_count)"\s*:\s*(\d{1,5})""").find(unescaped)
                        ?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { countHint ->
                            if (countHint > detectedTotal) detectedTotal = countHint
                        }

                    val nextDataMatch = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
                    if (nextDataMatch != null) {
                        runCatching {
                            fun walkChapters(node: Any?) {
                                when (node) {
                                    is JSONObject -> {
                                        parseChapterJsonArray(node.optJSONArray("chapters"))
                                        parseChapterJsonArray(node.optJSONArray("seasons"))
                                        node.keys().forEach { k -> walkChapters(node.opt(k)) }
                                    }
                                    is JSONArray -> {
                                        for (i in 0 until node.length()) walkChapters(node.opt(i))
                                    }
                                }
                            }
                            walkChapters(JSONObject(nextDataMatch.groupValues[1]))
                        }
                    }

                    extractChaptersFromHtmlAnchors(html, targetOrigin)

                    val chObjRx = Regex(
                        """"(?:chapter_slug|slug)"\s*:\s*"((?:chapter|ch)[-_]?\d+(?:\.\d+)?[^"]*)"""",
                        RegexOption.IGNORE_CASE
                    )
                    chObjRx.findAll(unescaped).forEach { m ->
                        val slug = m.groupValues[1]
                        val numStr = numRx.find(slug)?.groupValues?.getOrNull(1) ?: return@forEach
                        val num = numStr.toDoubleOrNull() ?: return@forEach
                        val numDisplay = if (num % 1.0 == 0.0) num.toInt().toString() else num.toString()
                        val chJson = extractEnclosingJsonObject(unescaped, m.range.first)
                        if (chJson != null) {
                            val objSeriesId = optCleanString(chJson, "series_id")
                                .ifBlank { optCleanString(chJson, "seriesId") }
                                .ifBlank { optCleanString(chJson, "postId") }
                            if (discoveredSeriesId.isNotBlank() && objSeriesId.isNotBlank() && objSeriesId != discoveredSeriesId) {
                                return@forEach
                            }
                        }
                        val rscLock = chJson?.let { detectChapterLock(it, dateParser = ::parseFlexibleTimestamp) }
                            ?: ChapterLockInfo()
                        val rscPubMs = chJson?.let(::extractChapterTimestampFromJson) ?: 0L
                        val rscTitle = chJson?.let {
                            optCleanString(it, "chapter_title")
                                .ifBlank { optCleanString(it, "chapter_name") }
                                .ifBlank { optCleanString(it, "title") }
                                .ifBlank { optCleanString(it, "name") }
                        }.orEmpty()
                        val rscId = chJson?.let {
                            optCleanString(it, "id").takeIf { id -> id.isNotBlank() }?.let { id -> "rsc_${manhwaId}_$id" }
                        }.orEmpty()
                        upsertChapter(num, rscId, rscTitle, buildChapterHref(slug, numDisplay), rscPubMs, rscLock)
                    }

                    // WP-Madara AJAX chapters POST fallback when HTML still shows partial/empty list
                    val minAfterHtml = found.keys.minOrNull() ?: Double.MAX_VALUE
                    if ((found.isEmpty() || minAfterHtml > 1.0) &&
                        (html.contains("wp-manga", ignoreCase = true) || pageTargetUrl.contains("/manga/", ignoreCase = true))
                    ) {
                        runCatching {
                            val ajaxResp = executePostEmpty("${pageTargetUrl.trimEnd('/')}/ajax/chapters/", referer = pageTargetUrl)
                            if (ajaxResp.code in 200..299 && ajaxResp.body.isNotBlank()) {
                                extractChaptersFromHtmlAnchors(ajaxResp.body, targetOrigin)
                            }
                        }
                    }

                    // Do NOT break early on 1-chapter unconfirmed results so alternate host URLs can still be checked.
                    if (found.size > 1 || (found.size == 1 && isConfirmedOneshot)) break
                }
            }

            // 2b. Pure WebView fallback decision — requires ALL 4 conditions!
            val knownTotalLong = detectedTotal.takeIf { it > 0 }?.toLong()
            val allowWebView = !discoveredAsNovel && shouldUseWebViewFallback(
                httpCode = lastHttpCode,
                failureCategory = lastFailureCategory,
                foundChapterCount = found.size,
                knownTotalChapters = knownTotalLong,
                isConfirmedOneshot = isConfirmedOneshot,
                hasJsRenderingEvidence = hasJsShellEvidence
            )
            if (allowWebView && webViewSnapshotProvider != null &&
                tryAcquireWebViewSlot("detail:${canonicalSeriesUrl.lowercase()}", webViewCooldownMs)
            ) {
                val snap = runCatching { webViewSnapshotProvider.capturePage(canonicalSeriesUrl, 9_000L) }.getOrNull()
                if (snap != null && !snap.isCloudflareChallenge) {
                    snap.interceptedJson.forEach { payload ->
                        runCatching {
                            val t = payload.body.trimStart()
                            if (t.startsWith("{")) {
                                inspectSeriesJsonObject(JSONObject(t))
                            } else if (t.startsWith("[")) {
                                parseChapterJsonArray(JSONArray(t))
                            }
                        }
                    }
                    if (snap.renderedHtml.isNotBlank()) {
                        extractChaptersFromHtmlAnchors(snap.renderedHtml, origin)
                    }
                }
            }

            // 3. Fallback 1..N gap-fill when only latest chapters (e.g. Ch 63..72) or totalChapters count exist
            val maxFoundInt = found.keys.maxOrNull()?.toInt() ?: 0
            val targetMaxInt = maxOf(maxFoundInt, detectedTotal).coerceAtMost(2000)
            val minFound = found.keys.minOrNull() ?: Double.MAX_VALUE
            val preGapSize = found.size
            val allowGapFill = (preGapSize >= 2 && (minFound > 1.0 || maxFoundInt < detectedTotal)) ||
                (preGapSize == 0 && detectedTotal > 0 && lastFailureCategory == FetchFailureCategory.NONE)
            if (targetMaxInt >= 1 && allowGapFill) {
                val sampleChapterUrl = found.values.firstOrNull { it.externalUrl.startsWith("http") }?.externalUrl.orEmpty()
                val patternMatch = Regex("""^(.*?(?:chapter|ch|bab)[-_/\s]*)(\d+(?:\.\d+)?)(.*)$""", RegexOption.IGNORE_CASE)
                    .find(sampleChapterUrl)
                for (num in 1..targetMaxInt) {
                    val hasIntegerNum = found.keys.any { kotlin.math.abs(it - num.toDouble()) < 0.001 }
                    if (!hasIntegerNum) {
                        val syntheticUrl = when {
                            patternMatch != null -> "${patternMatch.groupValues[1]}$num${patternMatch.groupValues[3]}"
                            isAsuraHost -> "${canonicalSeriesUrl.trimEnd('/')}/chapter/$num"
                            else -> "${canonicalSeriesUrl.trimEnd('/')}/chapter-$num"
                        }
                        upsertChapter(num.toDouble(), "web_${manhwaId}_$num", "", syntheticUrl, 0L)
                    }
                }
            }

            val sorted = found.values.sortedByDescending { it.number }.take(2000)
            val finalKnownTotal = maxOf(detectedTotal, preGapSize).takeIf { it > 0 }?.toLong()
            val isPartial = sorted.size == 1 && !isConfirmedOneshot && (finalKnownTotal == null || finalKnownTotal > 1L)
            val isBlockedOrFailed = sorted.isEmpty() && lastFailureCategory != FetchFailureCategory.NONE
            val state = when {
                isBlockedOrFailed -> SourceFetchState.FAILED
                sorted.isEmpty() -> SourceFetchState.EMPTY
                isPartial -> SourceFetchState.PARTIAL
                else -> SourceFetchState.SUCCESS
            }
            val confirmedComplete = sorted.isNotEmpty() && !isPartial && (sawApiSuccess || sorted.size >= (detectedTotal.takeIf { it > 0 } ?: 1) || isConfirmedOneshot)
            ChapterFetchOutcome(
                chapters = sorted,
                fetchState = state,
                failureCategory = if (sorted.isEmpty()) lastFailureCategory else FetchFailureCategory.NONE,
                httpCode = lastHttpCode,
                knownTotalChapters = finalKnownTotal,
                isConfirmedComplete = confirmedComplete,
                isConfirmedOneshot = isConfirmedOneshot,
                needsWebViewFallback = allowWebView && sorted.isEmpty(),
                canonicalSeriesUrl = canonicalSeriesUrl
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ChapterFetchOutcome(
                chapters = emptyList(),
                fetchState = if (e is SocketTimeoutException) SourceFetchState.TIMEOUT else SourceFetchState.FAILED,
                failureCategory = FetchFailureCategory.NETWORK_ERROR,
                errorMessage = formatExceptionDetail(e)
            )
        }
    }

    /**
     * Extracts real vertical manhwa panel image URLs from a scanlation chapter page.
     * 1) Probes HeanCMS / IkenCMS chapter JSON APIs first when slug pattern matches
     * 2) Unwraps Next.js /_next/image proxy URLs and parses __NEXT_DATA__ + __next_f JSON arrays
     * 3) Parses HTML <img> attributes (data-src, data-lazy-src, data-original, srcset, src)
     * 4) Uses path/filename-aware filtering so valid CDN paths like /uploads/ are never dropped by "ads"
     */
    suspend fun fetchGenericChapterPages(
        chapterUrl: String,
        seriesCoverUrl: String = ""
    ): List<ChapterPage> = fetchGenericChapterPagesDetailed(chapterUrl, seriesCoverUrl).pages

    suspend fun fetchGenericChapterPagesDetailed(
        chapterUrl: String,
        seriesCoverUrl: String = ""
    ): ChapterPagesResult = withCancellableIo(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(chapterUrl)
        if (cleanUrl.isBlank()) {
            return@withCancellableIo ChapterPagesResult(status = ChapterAccessStatus.EMPTY)
        }
        try {
            val uri = URI(cleanUrl)
            val host = uri.host ?: return@withCancellableIo ChapterPagesResult(status = ChapterAccessStatus.EMPTY)
            val origin = "${uri.scheme ?: "https"}://$host"
            val mediaBase = when {
                host.contains("vortexscans", ignoreCase = true) -> "https://storage.vortexscans.org"
                host.contains("asura", ignoreCase = true) -> "https://gg.asuracomic.net"
                !host.startsWith("api.") && !host.startsWith("media.") -> "https://media.$host"
                else -> origin
            }

            val noiseSegmentRx = Regex(
                """/(?:ads?|advert|banners?|avatars?|icons?|logos?|emojis?|stickers?|buttons?|spinners?|badges?|assets/flags?|brand|site[-_]?icons?|_next/static|promo|widgets?|gacha)(?:/|$|\?)""",
                RegexOption.IGNORE_CASE
            )
            val noiseFilenameRx = Regex(
                """(?:^|[/._-])(?:logo|favicon|avatar|discord|banner|advert|placeholder|loading|spinner|watermark|credit[-_]?banner|subscribe|patreon|kofi|paypal|qr[-_]?code|promo|emblem|brand[-_]?mark|site[-_]?logo|header[-_]?logo|footer[-_]?logo|nav[-_]?logo|mascot|apple[-_]?touch[-_]?icon|android[-_]?chrome|og[-_]?image|lua[-_]?logo|luacomic[-_]?logo|valir[-_]?logo|asura[-_]?logo|nyx[-_]?logo|vortex[-_]?logo|moon[-_]?icon|crescent|goldengacha|gacha[-_]?banner)(?:[/._-]|\.(?:jpg|jpeg|png|webp|avif)|$)""",
                RegexOption.IGNORE_CASE
            )
            val extRx = Regex("""\.(?:jpg|jpeg|png|webp|avif)(?:$|\?)""", RegexOption.IGNORE_CASE)
            val coverOrThumbNoiseRx = Regex(
                """/(?:covers?|thumbs?|thumbnails?)/|(?:^|[/._-])(?:cover|poster|thumb|thumbnail)(?:[-_]?optimized)?\.(?:jpg|jpeg|png|webp|avif)(?:$|\?)""",
                RegexOption.IGNORE_CASE
            )

            var paywallDetected = false
            var blockedDetected = false
            var detectedCoinPrice = 0
            var detectedUnlockAt = 0L
            var detectedLockReason = ""
            var filteredNoiseCount = 0

            val imageUrls = linkedSetOf<String>()
            fun acceptUrl(raw: String, relativeBase: String = origin) {
                var u = raw.trim()
                    .replace("\\/", "/")
                    .replace("&amp;", "&")
                if (u.isBlank() || u.startsWith("data:")) return

                // Unwrap Next.js <Image> optimization proxy (/ _next / image ? url = https%3A%2F%2F...)
                if (u.contains("/_next/image", ignoreCase = true) && u.contains("url=")) {
                    val encodedTarget = u.substringAfter("url=").substringBefore("&")
                    val decoded = runCatching { URLDecoder.decode(encodedTarget, "UTF-8") }.getOrNull()
                    if (!decoded.isNullOrBlank()) {
                        u = decoded.trim()
                    }
                }

                val full = when {
                    u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true) -> u
                    u.startsWith("//") -> "https:$u"
                    u.startsWith("/") -> "${relativeBase.trimEnd('/')}$u"
                    u.contains(".") && !u.contains(" ") -> "${relativeBase.trimEnd('/')}/$u"
                    else -> return
                }.replace(" ", "%20")
                val lower = full.lowercase()
                if (!extRx.containsMatchIn(lower)) return
                if (seriesCoverUrl.isNotBlank() && full.equals(seriesCoverUrl, ignoreCase = true)) {
                    filteredNoiseCount++
                    return
                }
                if (noiseSegmentRx.containsMatchIn(lower)) {
                    filteredNoiseCount++
                    return
                }
                val filename = lower.substringAfterLast('/').substringBefore('?')
                if (noiseFilenameRx.containsMatchIn(filename)) {
                    filteredNoiseCount++
                    return
                }
                imageUrls.add(full)
            }

            fun extractImagesFromJsonNode(node: Any?, relativeBase: String) {
                when (node) {
                    is JSONArray -> {
                        for (i in 0 until node.length()) {
                            when (val elem = node.opt(i)) {
                                is String -> acceptUrl(elem, relativeBase)
                                is JSONObject -> {
                                    listOf(
                                        "url", "src", "image", "image_url", "imageUrl",
                                        "mediaUrl", "src_url", "img", "path", "file", "link"
                                    ).forEach { key ->
                                        optCleanString(elem, key).takeIf { it.isNotBlank() }?.let { acceptUrl(it, relativeBase) }
                                    }
                                    extractImagesFromJsonNode(elem, relativeBase)
                                }
                                else -> extractImagesFromJsonNode(elem, relativeBase)
                            }
                        }
                    }
                    is JSONObject -> {
                        val sizeBeforeDirect = imageUrls.size
                        val directKeys = listOf("images", "pages", "files", "chapter_images", "chapterImages", "panels")
                        directKeys.forEach { key ->
                            if (node.has(key)) extractImagesFromJsonNode(node.opt(key), relativeBase)
                        }
                        listOf("chapter_data", "chapterData", "chapter", "data", "post", "content").forEach { key ->
                            when (val v = node.opt(key)) {
                                is JSONObject, is JSONArray -> extractImagesFromJsonNode(v, relativeBase)
                                is String -> if (v.contains("<img", ignoreCase = true)) {
                                    Regex("""(?:data-src|data-lazy-src|data-original|src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                        .findAll(v)
                                        .forEach { m -> acceptUrl(m.groupValues[1], relativeBase) }
                                }
                            }
                        }
                        if (imageUrls.size - sizeBeforeDirect < 3) {
                            val fallbackKeys = node.keys()
                            val skipSiblingKeys = setOf(
                                "chapter_data", "chapterData", "chapter", "data", "post", "content",
                                "series", "recommended", "related", "trending", "novels", "popular",
                                "next_chapter", "prev_chapter", "nextChapter", "prevChapter"
                            )
                            while (fallbackKeys.hasNext()) {
                                val k = fallbackKeys.next()
                                if (k !in directKeys && k !in skipSiblingKeys) {
                                    val child = node.opt(k)
                                    if (child is JSONObject || child is JSONArray) {
                                        extractImagesFromJsonNode(child, relativeBase)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val parsedRoute = MangaRouteParser.parse(cleanUrl)
            val isAsuraChapterHost = host.contains("asura", ignoreCase = true)
            val seriesSlug = parsedRoute.rawSeriesSlug
            val chapterSlug = parsedRoute.rawChapterSlug
            if (isAsuraChapterHost && seriesSlug.isNotBlank() && chapterSlug.isNotBlank()) {
                val asuraNormalizedSlug = cleanAsuraSlug(seriesSlug)
                val asuraChNum = Regex("""(\d+(?:\.\d+)?)""").find(chapterSlug)?.groupValues?.getOrNull(1) ?: chapterSlug
                val asuraSlugs = listOf(seriesSlug, asuraNormalizedSlug).filter { it.isNotBlank() }.distinct()
                for (slugTry in asuraSlugs) {
                    val asuraApiUrl = "https://asurascans.com/api/series/$slugTry/chapters/$asuraChNum"
                    try {
                        val apiResp = executeGet(asuraApiUrl, preferJson = true, referer = "https://asurascans.com/")
                        val trimmed = apiResp.body.trimStart()
                        if (apiResp.code in 200..299 && trimmed.startsWith("{")) {
                            val root = JSONObject(trimmed)
                            val dataObj = root.optJSONObject("data") ?: root
                            val accessGate = optCleanString(dataObj, "access_gate")
                            val chapterObj = dataObj.optJSONObject("chapter") ?: dataObj
                            val lock = detectChapterLock(chapterObj, dateParser = ::parseIsoTimestamp)
                            if (accessGate.isNotBlank() || lock.isLocked) {
                                paywallDetected = true
                                if (lock.coinPrice > detectedCoinPrice) detectedCoinPrice = lock.coinPrice
                                if (lock.unlockAtMillis > detectedUnlockAt) detectedUnlockAt = lock.unlockAtMillis
                                detectedLockReason = when {
                                    lock.reason.isNotBlank() -> lock.reason
                                    accessGate.contains("early", true) -> "Akses awal"
                                    accessGate.contains("premium", true) -> "Berbayar / Premium"
                                    else -> "Bab berbayar atau terkunci di situs sumber."
                                }
                            }
                            val pagesArr = chapterObj.optJSONArray("pages")
                            if (pagesArr != null) {
                                for (i in 0 until pagesArr.length()) {
                                    val p = pagesArr.opt(i)
                                    when (p) {
                                        is JSONObject -> optCleanString(p, "url").ifBlank { optCleanString(p, "imageUrl") }.let { acceptUrl(it, "https://asurascans.com") }
                                        is String -> acceptUrl(p, "https://asurascans.com")
                                    }
                                }
                            }
                            if (imageUrls.size >= 1) {
                                if (accessGate.isBlank() && !lock.isLocked) {
                                    paywallDetected = false
                                }
                                break
                            }
                        } else if (apiResp.code != 404) {
                            break
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            if (imageUrls.size < 3 && seriesSlug.isNotBlank() && chapterSlug.isNotBlank() && !host.contains("mangadex.org", true)) {
                val chapterJsonEndpoints = listOf(
                    if (!host.startsWith("api.")) "https://api.$host/chapter/$seriesSlug/$chapterSlug" else "$origin/chapter/$seriesSlug/$chapterSlug",
                    "$origin/api/chapter/$seriesSlug/$chapterSlug",
                    "$origin/api/chapter?seriesSlug=$seriesSlug&chapterSlug=$chapterSlug",
                    if (!host.startsWith("api.")) "https://api.$host/chapter?series_slug=$seriesSlug&chapter_slug=$chapterSlug" else ""
                ).filter { it.isNotBlank() }

                for (apiUrl in chapterJsonEndpoints) {
                    try {
                        val apiResp = executeGet(apiUrl, preferJson = true, referer = cleanUrl)
                        val cls = classifyHttpResponse(apiResp.code, apiResp.body, apiResp.contentType, apiResp.cfMitigated, apiResp.finalUrl)
                        if (apiResp.code == 402 || cls.isPaywalled) {
                            paywallDetected = true
                            detectedLockReason = "Bab terkunci / memerlukan koin di situs sumber."
                            continue
                        }
                        if (cls.isCloudflareChallenge || cls.failureCategory == FetchFailureCategory.ACCESS_DENIED_403 ||
                            cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429 ||
                            cls.failureCategory == FetchFailureCategory.SERVER_ERROR_5XX
                        ) {
                            blockedDetected = true
                            continue
                        }
                        val trimmed = apiResp.body.trimStart()
                        if (apiResp.code in 200..299 && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
                            val relBase = if (apiUrl.contains("api.$host")) mediaBase else origin
                            val parsed: Any = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
                            if (parsed is JSONObject) {
                                val lockCandidate = parsed.optJSONObject("chapter")
                                    ?: parsed.optJSONObject("data")
                                    ?: parsed
                                val lock = detectChapterLock(lockCandidate, dateParser = ::parseIsoTimestamp)
                                if (lock.isLocked) {
                                    paywallDetected = true
                                    if (lock.coinPrice > detectedCoinPrice) detectedCoinPrice = lock.coinPrice
                                    if (lock.unlockAtMillis > detectedUnlockAt) detectedUnlockAt = lock.unlockAtMillis
                                    if (lock.reason.isNotBlank()) detectedLockReason = lock.reason
                                } else if (hasPaywallSignal(optCleanString(parsed, "message"))) {
                                    paywallDetected = true
                                    detectedLockReason = "Bab berbayar / memerlukan koin."
                                }
                            }
                            extractImagesFromJsonNode(parsed, relBase)
                            if (imageUrls.size >= 3) break
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            // 2. HTML chapter page + host-specific alternate chapter URLs ONLY on 404 or non-blocked empty
            if (imageUrls.size < 3 && !paywallDetected) {
                var htmlUrlsToTry = listOf(cleanUrl)
                var triedAlternates = false
                var urlIdx = 0
                while (urlIdx < htmlUrlsToTry.size && imageUrls.size < 3 && !paywallDetected) {
                    val targetUrl = htmlUrlsToTry[urlIdx++]
                    val resp = runCatching { executeGet(targetUrl, preferJson = false, referer = origin) }.getOrNull() ?: continue
                    val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
                    if (resp.code == 402) {
                        paywallDetected = true
                        if (detectedLockReason.isBlank()) detectedLockReason = "Bab terkunci / berbayar di situs sumber."
                        break
                    }
                    if (cls.isCloudflareChallenge || cls.failureCategory == FetchFailureCategory.ACCESS_DENIED_403 ||
                        cls.failureCategory == FetchFailureCategory.RATE_LIMITED_429 ||
                        cls.failureCategory == FetchFailureCategory.SERVER_ERROR_5XX
                    ) {
                        blockedDetected = true
                        break
                    }
                    if (resp.code == 404) {
                        if (!triedAlternates) {
                            triedAlternates = true
                            val alts = MangaRouteParser.buildHostSpecificAlternateChapterUrls(parsedRoute)
                                .filterNot { it.equals(cleanUrl, ignoreCase = true) }
                            if (alts.isNotEmpty()) {
                                htmlUrlsToTry = htmlUrlsToTry + alts
                            }
                        }
                        continue
                    }
                    if (resp.code in 200..299 && resp.body.isNotBlank()) {
                        val html = resp.body
                    val unescaped = html.replace("\\\"", "\"").replace("\\/", "/").replace("&amp;", "&")
                    val (sanitizedHtml, _) = sanitizeReaderHtml(html)
                    val visibleReaderText = stripScriptsAndStyles(sanitizedHtml)
                        .replace("\\\"", "\"").replace("\\/", "/").replace("&amp;", "&")

                    if (hasPaywallSignal(visibleReaderText, visibleOnly = true)) {
                        paywallDetected = true
                        if (detectedLockReason.isBlank()) detectedLockReason = "Bab berbayar atau terkunci (memerlukan koin/akses awal)."
                        val priceMatch = Regex("""(?:price|coin_price|coinPrice|coins?)\D{0,10}(\d{1,4})""", RegexOption.IGNORE_CASE).find(visibleReaderText)
                        val parsedPrice = priceMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                        if (parsedPrice in 1..999 && detectedCoinPrice == 0) {
                            detectedCoinPrice = parsedPrice
                        }
                    }

                    // Reject pure text novel chapters if page declares isNovel
                    if (Regex(""""(?:isNovel|is_novel)"\s*:\s*true""", RegexOption.IGNORE_CASE).containsMatchIn(unescaped) &&
                        !unescaped.contains("chapter_data", ignoreCase = true)
                    ) {
                        return@withCancellableIo ChapterPagesResult(status = ChapterAccessStatus.EMPTY, message = "Bab ini berupa teks novel.")
                    }

                    // 2a. Parse __NEXT_DATA__ JSON for chapter images
                    val nextDataMatch = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
                    if (nextDataMatch != null) {
                        runCatching { extractImagesFromJsonNode(JSONObject(nextDataMatch.groupValues[1]), mediaBase) }
                    }

                    // 2b. Balanced JSON image array extraction inside Next.js __next_f RSC chunks
                    extractBalancedJsonArraysAfterKeys(
                        unescaped = unescaped,
                        keys = setOf("images", "pages", "files", "chapter_images", "chapterImages", "chapter_data", "panels", "initialPages", "chapterPages")
                    ).forEach { jsonArrLiteral ->
                        runCatching { extractImagesFromJsonNode(JSONArray(jsonArrLiteral), mediaBase) }
                    }

                    // 2b-ii. HeanCMS / Valirscan RSC direct page objects (e.g. {"pageNumber":4,"kind":"CONTENT","isRedacted":false,"imageUrl":"https://media.valirscans.org/..."})
                    if (imageUrls.size < 5 && (unescaped.contains("\"imageUrl\"", ignoreCase = true) || unescaped.contains("\"kind\":\"CONTENT\"", ignoreCase = true))) {
                        val contentObjRx = Regex(
                            """\{[^{}]{0,400}"kind"\s*:\s*"CONTENT"[^{}]{0,400}"imageUrl"\s*:\s*"(https?://[^"]+)"[^{}]{0,120}\}""",
                            RegexOption.IGNORE_CASE
                        )
                        contentObjRx.findAll(unescaped).forEach { m ->
                            if (!m.value.contains("\"isRedacted\":true", ignoreCase = true)) {
                                acceptUrl(m.groupValues[1], mediaBase)
                            }
                        }
                        if (imageUrls.size < 5) {
                            val pageImgRx = Regex(
                                """"imageUrl"\s*:\s*"(https?://[^"]+\.(?:webp|jpg|jpeg|png|avif)(?:\?[^"]*)?)"""",
                                RegexOption.IGNORE_CASE
                            )
                            pageImgRx.findAll(unescaped).forEach { m ->
                                val urlVal = m.groupValues[1]
                                if (!coverOrThumbNoiseRx.containsMatchIn(urlVal)) {
                                    acceptUrl(urlVal, mediaBase)
                                }
                            }
                        }
                    }

                    // If structured Next.js JSON already provided reader panels, skip noisy HTML fallback
                    if (imageUrls.isEmpty()) {
                        // 2c. Strict HTML <img> fallback after stripping nav/header/footer/aside and series/novel/promo cards
                        val (sanitizedHtml, strippedNoiseImgs) = sanitizeReaderHtml(html)
                        filteredNoiseCount += strippedNoiseImgs
                        val imgTagRx = Regex("""<img\b([^>]+)>""", RegexOption.IGNORE_CASE)
                        val altAttrRx = Regex("""\balt\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                        val noiseAltRx = Regex("""(?:avatar|logo|icon|badge|promo|banner|gacha|discord|trending\s+novel)""", RegexOption.IGNORE_CASE)
                        val orderedAttrRxList = listOf("data-src", "data-lazy-src", "data-original", "data-cfsrc", "data-srcset", "srcset", "src").map { attr ->
                            Regex("""\b$attr\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                        }
                        imgTagRx.findAll(sanitizedHtml).forEach { tagMatch ->
                            val attrs = tagMatch.groupValues[1]
                            val altText = altAttrRx.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                            if (noiseAltRx.containsMatchIn(altText)) {
                                filteredNoiseCount++
                                return@forEach
                            }
                            val before = imageUrls.size
                            for (attrRx in orderedAttrRxList) {
                                val valMatch = attrRx.find(attrs) ?: continue
                                val firstCandidate = valMatch.groupValues[1].trim()
                                    .substringBefore(",").trim()
                                    .substringBefore(" ").trim()
                                if (coverOrThumbNoiseRx.containsMatchIn(firstCandidate)) {
                                    filteredNoiseCount++
                                    break
                                }
                                acceptUrl(firstCandidate, origin)
                                if (imageUrls.size > before) break
                            }
                        }

                        // 2d. Fallback scan of CDN image URLs strictly inside <script> payloads (never raw HTML widgets)
                        if (imageUrls.isEmpty()) {
                            val scriptBodyRx = Regex("""<script\b[^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
                            val urlRx = Regex("""https?://[^"'\s<>\\]+?\.(?:jpg|jpeg|png|webp|avif)(?:\?[^"'\s<>\\]*)?""", RegexOption.IGNORE_CASE)
                            val coverKeyPrefixRx = Regex(""""(?:thumbnail|featuredImage|cover|poster|avatar|icon|banner|og_?image)"\s*:\s*"?$""", RegexOption.IGNORE_CASE)
                            scriptBodyRx.findAll(html).forEach { scriptMatch ->
                                val scriptUnescaped = scriptMatch.groupValues[1]
                                    .replace("\\\"", "\"")
                                    .replace("\\/", "/")
                                    .replace("&amp;", "&")
                                urlRx.findAll(scriptUnescaped).forEach { m ->
                                    val candidate = m.groupValues[0]
                                    val lowerCand = candidate.lowercase()
                                    val prefixStart = (m.range.first - 60).coerceAtLeast(0)
                                    val prefix = scriptUnescaped.substring(prefixStart, m.range.first)
                                    val winStart = (m.range.first - 220).coerceAtLeast(0)
                                    val winEnd = (m.range.last + 220).coerceAtMost(scriptUnescaped.length)
                                    val ctxWindow = scriptUnescaped.substring(winStart, winEnd)
                                    if (coverKeyPrefixRx.containsMatchIn(prefix) ||
                                        Regex(""""(?:isNovel|is_novel)"\s*:\s*true|"(?:series_type|seriesType)"\s*:\s*"[^"]*novel[^"]*"|Trending Novels""", RegexOption.IGNORE_CASE).containsMatchIn(ctxWindow)
                                    ) {
                                        filteredNoiseCount++
                                        return@forEach
                                    }
                                    if (lowerCand.contains("chapter") || lowerCand.contains("media") ||
                                        lowerCand.contains("uploads") || lowerCand.contains("cdn") ||
                                        lowerCand.contains("storage") || lowerCand.contains("wp-content") ||
                                        lowerCand.contains("/comics/") || lowerCand.contains("/manga/") ||
                                        lowerCand.contains("/pages/") || lowerCand.contains("/panels/")
                                    ) {
                                        acceptUrl(candidate, origin)
                                    }
                                }
                            }
                        }
                    }
                    }
                    if (imageUrls.isEmpty() && !triedAlternates && !blockedDetected && !paywallDetected) {
                        triedAlternates = true
                        val alts = MangaRouteParser.buildHostSpecificAlternateChapterUrls(parsedRoute)
                            .filterNot { it.equals(cleanUrl, ignoreCase = true) }
                        if (alts.isNotEmpty()) {
                            htmlUrlsToTry = htmlUrlsToTry + alts
                        }
                    }
                }
            }

            // 3. Background WebView Interceptor fallback (separate reader cooldown key) when not paywalled/blocked
            if (imageUrls.isEmpty() && !paywallDetected && !blockedDetected && webViewSnapshotProvider != null &&
                tryAcquireWebViewSlot("reader:${cleanUrl.lowercase()}", webViewCooldownMs)
            ) {
                val snap = runCatching { webViewSnapshotProvider.capturePage(cleanUrl, 10_000L) }.getOrNull()
                if (snap != null) {
                    if (snap.isCloudflareChallenge) {
                        blockedDetected = true
                    } else {
                        snap.interceptedJson.forEach { payload ->
                            runCatching {
                                val t = payload.body.trimStart()
                                val parsed: Any = if (t.startsWith("[")) JSONArray(t) else JSONObject(t)
                                extractImagesFromJsonNode(parsed, mediaBase)
                            }
                        }
                        if (imageUrls.isEmpty() && snap.renderedHtml.isNotBlank()) {
                            val (sanitizedDom, strippedDomNoise) = sanitizeReaderHtml(snap.renderedHtml)
                            filteredNoiseCount += strippedDomNoise
                            val visibleDomText = stripScriptsAndStyles(sanitizedDom)
                            if (hasPaywallSignal(visibleDomText, visibleOnly = true)) {
                                paywallDetected = true
                                if (detectedLockReason.isBlank()) {
                                    detectedLockReason = "Bab berbayar atau terkunci (memerlukan koin/akses awal)."
                                }
                            }
                            val imgTagRx = Regex("""<img\b([^>]+)>""", RegexOption.IGNORE_CASE)
                            val altAttrRx = Regex("""\balt\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                            val noiseAltRx = Regex("""(?:avatar|logo|icon|badge|promo|banner|gacha|discord|trending\s+novel)""", RegexOption.IGNORE_CASE)
                            val orderedAttrRxList = listOf("data-src", "data-lazy-src", "data-original", "data-cfsrc", "data-srcset", "srcset", "src").map { attr ->
                                Regex("""\b$attr\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                            }
                            imgTagRx.findAll(sanitizedDom).forEach { tagMatch ->
                                val attrs = tagMatch.groupValues[1]
                                val altText = altAttrRx.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                                if (noiseAltRx.containsMatchIn(altText)) {
                                    filteredNoiseCount++
                                    return@forEach
                                }
                                val before = imageUrls.size
                                for (attrRx in orderedAttrRxList) {
                                    val valMatch = attrRx.find(attrs) ?: continue
                                    val firstCandidate = valMatch.groupValues[1].trim()
                                        .substringBefore(",").trim()
                                        .substringBefore(" ").trim()
                                    if (coverOrThumbNoiseRx.containsMatchIn(firstCandidate)) {
                                        filteredNoiseCount++
                                        break
                                    }
                                    acceptUrl(firstCandidate, origin)
                                    if (imageUrls.size > before) break
                                }
                            }
                        }
                        if (imageUrls.isNotEmpty()) {
                            blockedDetected = false
                        }
                    }
                }
            }

            // On-device quality scorer: cluster by dominant image folder and drop stray promo/cover/novel images
            val (clustered, clusterDropped) = ContentQualityScorer.filterChapterPanelsByCluster(
                urls = imageUrls.toList(),
                seriesCoverUrl = seriesCoverUrl
            )
            filteredNoiseCount += clusterDropped
            val cleaned = if (clustered.isNotEmpty()) {
                clustered
            } else if (imageUrls.size >= 4) {
                val withoutCovers = imageUrls.filterNot { url -> coverOrThumbNoiseRx.containsMatchIn(url) }
                val dropped = imageUrls.size - withoutCovers.size
                if (withoutCovers.size >= 3) {
                    filteredNoiseCount += dropped
                    withoutCovers
                } else {
                    imageUrls.toList()
                }
            } else {
                emptyList()
            }

            val pages = cleaned.take(300).mapIndexed { idx, imgUrl ->
                ChapterPage(index = idx, imageUrl = imgUrl)
            }
            when {
                paywallDetected && pages.size <= 2 -> ChapterPagesResult(
                    pages = emptyList(),
                    status = ChapterAccessStatus.PAYWALLED,
                    coinPrice = detectedCoinPrice,
                    unlockAtMillis = detectedUnlockAt,
                    message = detectedLockReason.ifBlank { "Bab ini berbayar atau terkunci di situs sumber." },
                    filteredNoiseCount = filteredNoiseCount
                )
                pages.isNotEmpty() -> ChapterPagesResult(
                    pages = pages,
                    status = ChapterAccessStatus.OK,
                    coinPrice = detectedCoinPrice,
                    unlockAtMillis = detectedUnlockAt,
                    filteredNoiseCount = filteredNoiseCount
                )
                paywallDetected -> ChapterPagesResult(
                    pages = emptyList(),
                    status = ChapterAccessStatus.PAYWALLED,
                    coinPrice = detectedCoinPrice,
                    unlockAtMillis = detectedUnlockAt,
                    message = detectedLockReason.ifBlank { "Bab ini berbayar atau terkunci di situs sumber." },
                    filteredNoiseCount = filteredNoiseCount
                )
                blockedDetected -> ChapterPagesResult(
                    pages = emptyList(),
                    status = ChapterAccessStatus.BLOCKED,
                    message = "Server sumber menolak atau membatasi akses (Cloudflare/403). Coba Mode WebView.",
                    filteredNoiseCount = filteredNoiseCount
                )
                filteredNoiseCount > 0 -> ChapterPagesResult(
                    pages = emptyList(),
                    status = ChapterAccessStatus.EMPTY,
                    message = "Hanya ditemukan elemen promo/widget halaman, bukan panel komik asli. Gunakan Mode WebView untuk membaca bab ini.",
                    filteredNoiseCount = filteredNoiseCount
                )
                else -> ChapterPagesResult(
                    pages = emptyList(),
                    status = ChapterAccessStatus.EMPTY,
                    message = "Panel gambar bab tidak ditemukan.",
                    filteredNoiseCount = filteredNoiseCount
                )
            }
        } catch (_: Exception) {
            ChapterPagesResult(
                pages = emptyList(),
                status = ChapterAccessStatus.BLOCKED,
                message = "Gagal menghubungi server gambar bab."
            )
        }
    }

    /**
     * Imports a single series directly from its URL (e.g. https://valirscans.org/series/foo),
     * trying MangaDex / HeanCMS / IkenCMS JSON endpoints first and falling back to HTML OpenGraph metadata.
     */
    suspend fun fetchSeriesDraftByUrl(
        rawUrl: String,
        knownSources: List<ManhwaSource>
    ): Result<FetchedManhwaDraft> = withCancellableIo(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim().substringBefore('#')
        val uri = runCatching { URI(cleanUrl) }.getOrNull()
        val scheme = uri?.scheme?.lowercase().orEmpty()
        val host = uri?.host?.lowercase().orEmpty()
        if (scheme !in setOf("https", "http") || host.isBlank() || !host.contains('.')) {
            return@withCancellableIo Result.failure(
                IllegalArgumentException("URL tidak valid. Masukkan tautan lengkap diawali https://")
            )
        }

        val origin = "$scheme://$host"
        val normalizedHost = host.removePrefix("www.")
        val matchedSource = knownSources.firstOrNull { src ->
            val srcHost = runCatching { URI(normalizeBaseUrl(src.baseUrl)).host?.lowercase().orEmpty() }
                .getOrDefault("").removePrefix("www.")
            srcHost.isNotBlank() && (normalizedHost == srcHost || normalizedHost.endsWith(".$srcHost"))
        } ?: ManhwaSource(
            id = "src_custom_${normalizedHost.replace(Regex("[^a-z0-9]"), "_").take(24)}",
            name = normalizedHost.substringBefore('.').replaceFirstChar { it.uppercase() },
            baseUrl = origin,
            adapterType = AdapterType.AUTO_GENERAL.name,
            enabled = true
        )

        val parsedRoute = MangaRouteParser.parse(cleanUrl)
        val seriesSlug = parsedRoute.rawSeriesSlug
        val canonicalSeriesUrl = parsedRoute.canonicalSeriesUrl.ifBlank { cleanUrl }
        if (seriesSlug.isBlank()) {
            return@withCancellableIo Result.failure(
                IllegalArgumentException("URL harus mengarah ke halaman judul/seri, bukan halaman utama.")
            )
        }

        // 1. MangaDex direct UUID endpoint
        if (normalizedHost.contains("mangadex.org") && parsedRoute.routeType == RouteType.SERIES) {
            return@withCancellableIo com.example.core.suspendRunCatching {
                val resp = executeGet(
                    "https://api.mangadex.org/manga/$seriesSlug?includes[]=cover_art&includes[]=author&includes[]=tag",
                    preferJson = true,
                    referer = origin
                )
                if (resp.code !in 200..299) {
                    error("MangaDex menolak permintaan (HTTP ${resp.code}).")
                }
                val dataObj = JSONObject(resp.body).optJSONObject("data")
                    ?: error("Data seri MangaDex tidak ditemukan.")
                val attrs = dataObj.optJSONObject("attributes") ?: error("Atribut MangaDex kosong.")
                val titleObj = attrs.optJSONObject("title")
                val title = optCleanString(titleObj, "en")
                    .ifBlank { optCleanString(titleObj, "id") }
                    .ifBlank { titleObj?.keys()?.asSequence()?.firstOrNull()?.let { optCleanString(titleObj, it) }.orEmpty() }
                if (title.isBlank()) error("Judul MangaDex kosong.")
                val descObj = attrs.optJSONObject("description")
                val synopsis = cleanSynopsisText(
                    optCleanString(descObj, "id").ifBlank { optCleanString(descObj, "en") }
                ).take(1600)
                val tagsArr = attrs.optJSONArray("tags") ?: JSONArray()
                val rawTags = (0 until tagsArr.length()).mapNotNull { idx ->
                    val nameObj = tagsArr.optJSONObject(idx)?.optJSONObject("attributes")?.optJSONObject("name")
                    optCleanString(nameObj, "en").takeIf { it.isNotBlank() }
                }
                val rels = dataObj.optJSONArray("relationships") ?: JSONArray()
                var coverFile = ""
                var author = ""
                for (r in 0 until rels.length()) {
                    val rel = rels.optJSONObject(r) ?: continue
                    when (optCleanString(rel, "type")) {
                        "cover_art" -> coverFile = optCleanString(rel.optJSONObject("attributes"), "fileName")
                        "author" -> if (author.isBlank()) author = optCleanString(rel.optJSONObject("attributes"), "name")
                    }
                }
                val coverUrl = if (coverFile.isNotBlank()) "https://uploads.mangadex.org/covers/$seriesSlug/$coverFile" else ""
                val status = when (optCleanString(attrs, "status").lowercase()) {
                    "ongoing" -> ManhwaStatus.ONGOING
                    "completed" -> ManhwaStatus.COMPLETED
                    "hiatus" -> ManhwaStatus.HIATUS
                    else -> ManhwaStatus.UNKNOWN
                }
                FetchedManhwaDraft(
                    externalId = seriesSlug,
                    title = title,
                    normalizedKey = normalizeTitleKey(title),
                    synopsis = synopsis,
                    coverUrl = coverUrl,
                    coverRefererUrl = "https://mangadex.org/",
                    author = author,
                    status = status,
                    rating = 0.0,
                    totalChapters = optCleanString(attrs, "lastChapter").toLongOrNull() ?: 0L,
                    rawTags = rawTags,
                    sourceId = matchedSource.id,
                    sourceName = matchedSource.name,
                    sourceUrl = canonicalSeriesUrl,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            }
        }

        // 1b. Asurascan official JSON API (preserves full raw slug including 8-hex hash!)
        if (normalizedHost.contains("asura")) {
            val asuraCleanSlug = cleanAsuraSlug(seriesSlug)
            val slugTitleHint = asuraCleanSlug.replace('-', ' ').trim()
            runCatching {
                val searchUrl = "https://asurascans.com/api/series?page=1&limit=10&search=${URLEncoder.encode(slugTitleHint, "UTF-8")}"
                val resp = executeGet(searchUrl, preferJson = true, referer = "https://asurascans.com/")
                val trimmed = resp.body.trimStart()
                if (resp.code in 200..299 && trimmed.startsWith("{")) {
                    val dataArr = JSONObject(trimmed).optJSONArray("data")
                    if (dataArr != null) {
                        var bestObj: JSONObject? = null
                        for (i in 0 until dataArr.length()) {
                            val obj = dataArr.optJSONObject(i) ?: continue
                            val itemSlug = optCleanString(obj, "slug").trim()
                            if (itemSlug.equals(seriesSlug, ignoreCase = true) ||
                                cleanAsuraSlug(itemSlug).equals(asuraCleanSlug, ignoreCase = true)
                            ) {
                                bestObj = obj
                                break
                            }
                        }
                        if (bestObj != null) {
                            val title = optCleanString(bestObj, "title")
                            val rawApiSlug = optCleanString(bestObj, "slug").trim().ifBlank { seriesSlug }
                            val desc = cleanSynopsisText(optCleanString(bestObj, "description").ifBlank { optCleanString(bestObj, "synopsis") }).take(1600)
                            val cover = extractJsonCoverUrl(bestObj, "https://asurascans.com")
                            val chCount = bestObj.optLong("chapter_count", bestObj.optLong("total_chapters", 0L)).coerceAtLeast(0L)
                            val rating = bestObj.optDouble("rating", 0.0).takeIf { !it.isNaN() } ?: 0.0
                            val status = ManhwaStatus.parseFromText(optCleanString(bestObj, "status"))
                            if (title.isNotBlank()) {
                                return@withCancellableIo Result.success(
                                    FetchedManhwaDraft(
                                        externalId = rawApiSlug,
                                        title = title,
                                        normalizedKey = normalizeTitleKey(title),
                                        synopsis = desc,
                                        coverUrl = cover,
                                        coverRefererUrl = "https://asurascans.com/",
                                        author = optCleanString(bestObj, "author"),
                                        status = status,
                                        rating = rating,
                                        totalChapters = chCount,
                                        rawTags = emptyList(),
                                        sourceId = matchedSource.id,
                                        sourceName = matchedSource.name,
                                        sourceUrl = "https://asurascans.com/comics/$rawApiSlug",
                                        lastUpdatedMillis = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Scanlation JSON API endpoints (HeanCMS / IkenCMS)
        var cfDetected = false
        var bestApiDraft: FetchedManhwaDraft? = null
        val apiCandidates = listOf(
            "$origin/api/series/$seriesSlug",
            if (!normalizedHost.startsWith("api.")) "https://api.$normalizedHost/series/$seriesSlug" else "$origin/series/$seriesSlug",
            if (!normalizedHost.startsWith("api.")) "https://api.$normalizedHost/api/series/$seriesSlug" else "",
            "$origin/api/posts?slug=$seriesSlug",
            if (!normalizedHost.startsWith("api.")) "https://api.$normalizedHost/api/posts?slug=$seriesSlug" else "",
            "$origin/api/post?slug=$seriesSlug"
        ).filter { it.isNotBlank() }.distinct()

        for (apiUrl in apiCandidates) {
            val resp = runCatching { executeGet(apiUrl, preferJson = true, referer = canonicalSeriesUrl) }.getOrNull() ?: continue
            val cls = classifyHttpResponse(resp.code, resp.body, resp.contentType, resp.cfMitigated, resp.finalUrl)
            if (cls.isCloudflareChallenge) {
                cfDetected = true
                break
            }
            val trimmed = resp.body.trimStart()
            if (resp.code in 200..299 && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
                val arr = runCatching {
                    when {
                        trimmed.startsWith("[") -> JSONArray(trimmed)
                        else -> {
                            val root = JSONObject(trimmed)
                            root.optJSONArray("posts")
                                ?: root.optJSONArray("data")
                                ?: root.optJSONObject("post")?.let { JSONArray().put(it) }
                                ?: root.optJSONObject("series")?.let { JSONArray().put(it) }
                                ?: root.optJSONObject("data")?.let { JSONArray().put(it) }
                                ?: JSONArray().put(root)
                        }
                    }
                }.getOrNull()
                if (arr != null && arr.length() > 0) {
                    val drafts = parseGenericJsonArray(arr, matchedSource, origin)
                    val picked = drafts.firstOrNull {
                        it.externalId.equals(seriesSlug, true) || it.sourceUrl.contains(seriesSlug, true)
                    } ?: if (drafts.size == 1) drafts.firstOrNull() else null
                    if (picked != null && picked.title.isNotBlank()) {
                        val normalizedPicked = picked.copy(
                            sourceUrl = picked.sourceUrl.ifBlank { canonicalSeriesUrl },
                            externalId = picked.externalId.ifBlank { seriesSlug },
                            coverRefererUrl = picked.coverRefererUrl.ifBlank { "$origin/" }
                        )
                        if (cleanSynopsisText(normalizedPicked.synopsis).isNotBlank() &&
                            normalizedPicked.coverUrl.isNotBlank()
                        ) {
                            return@withCancellableIo Result.success(normalizedPicked)
                        }
                        if (bestApiDraft == null || (bestApiDraft.coverUrl.isBlank() && normalizedPicked.coverUrl.isNotBlank())) {
                            bestApiDraft = normalizedPicked
                        }
                    }
                }
            }
        }

        // 3. Fallback (or cover/synopsis enrichment): direct series HTML metadata (if not Cloudflare-blocked)
        if (!cfDetected) {
            val htmlResp = runCatching { executeGet(canonicalSeriesUrl, preferJson = false, referer = origin) }.getOrNull()
            if (htmlResp != null) {
                val htmlCls = classifyHttpResponse(htmlResp.code, htmlResp.body, htmlResp.contentType, htmlResp.cfMitigated, htmlResp.finalUrl)
                if (htmlCls.isCloudflareChallenge) {
                    cfDetected = true
                } else if (htmlResp.code in 200..299 && htmlResp.body.isNotBlank()) {
                    val draft = parseSeriesMetadataFromHtml(htmlResp.body, canonicalSeriesUrl, matchedSource)
                    if (draft != null) {
                        val merged = bestApiDraft?.copy(
                            synopsis = cleanSynopsisText(bestApiDraft.synopsis).ifBlank { draft.synopsis },
                            coverUrl = bestApiDraft.coverUrl.ifBlank { draft.coverUrl },
                            coverRefererUrl = bestApiDraft.coverRefererUrl.ifBlank { draft.coverRefererUrl.ifBlank { "$origin/" } },
                            status = if (bestApiDraft.status != ManhwaStatus.UNKNOWN) bestApiDraft.status else draft.status,
                            totalChapters = if (bestApiDraft.totalChapters > 0L) bestApiDraft.totalChapters else draft.totalChapters,
                            chapterCountKind = if (bestApiDraft.totalChapters > 0L) bestApiDraft.chapterCountKind else draft.chapterCountKind
                        ) ?: draft.copy(coverRefererUrl = draft.coverRefererUrl.ifBlank { "$origin/" })
                        return@withCancellableIo Result.success(merged)
                    }
                }
            }
        }

        if (bestApiDraft != null) {
            return@withCancellableIo Result.success(bestApiDraft)
        }

        if (cfDetected) {
            Result.failure(
                IllegalStateException(
                    "Situs ${matchedSource.name} meminta verifikasi Cloudflare. Ketuk tombol Verifikasi WebView lalu coba impor lagi."
                )
            )
        } else {
            Result.failure(
                IllegalStateException(
                    "Gagal membaca detail seri dari tautan tersebut. Pastikan URL mengarah ke halaman judul yang valid."
                )
            )
        }
    }

    internal fun parseSeriesMetadataFromHtml(
        html: String,
        seriesUrl: String,
        source: ManhwaSource
    ): FetchedManhwaDraft? {
        val uri = runCatching { URI(seriesUrl) }.getOrNull()
        val origin = if (uri?.scheme != null && uri.host != null) "${uri.scheme}://${uri.host}" else normalizeBaseUrl(source.baseUrl)
        val slug = uri?.path.orEmpty().split('/').lastOrNull { it.isNotBlank() }.orEmpty()

        fun rawMetaValue(nameOrProp: String): String {
            val patterns = listOf(
                Regex("""<meta[^>]+(?:property|name)=["']${Regex.escape(nameOrProp)}["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
                Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']${Regex.escape(nameOrProp)}["']""", RegexOption.IGNORE_CASE)
            )
            for (rx in patterns) {
                val match = rx.find(html)?.groupValues?.getOrNull(1)?.trim()
                if (!match.isNullOrBlank()) return match
            }
            return ""
        }

        fun metaText(nameOrProp: String): String {
            val raw = rawMetaValue(nameOrProp)
            if (raw.isBlank()) return ""
            return decodeHtmlEntities(raw.replace(Regex("<[^>]*>"), " "))
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        fun metaUrl(nameOrProp: String): String {
            val raw = rawMetaValue(nameOrProp)
            if (raw.isBlank()) return ""
            return decodeHtmlEntities(raw).trim()
        }

        fun firstSrcFromSrcset(rawSrcset: String): String =
            rawSrcset.split(',')
                .map { it.trim().substringBefore(' ').trim() }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()

        val isValirScanSource = source.id.equals("src_valirscan", ignoreCase = true) ||
            origin.contains("valirscans.org", ignoreCase = true) ||
            seriesUrl.contains("valirscans.org", ignoreCase = true)

        fun acceptCandidate(raw: String): String {
            val resolved = resolveMediaCoverUrl(raw, origin)
            if (resolved.isBlank()) return ""
            if (isValirScanSource && isValirScanOgCardUrl(resolved)) return ""
            return resolved
        }

        fun extractValirDirectPortrait(unesc: String): String {
            val valirCoverRx = Regex(
                """https?://media\.valirscans\.org/series/[^"'\s<>\\]+\.(?:webp|jpg|jpeg|png|avif)(?:\?[^"'\s<>\\]*)?""",
                RegexOption.IGNORE_CASE
            )
            val allMatches = valirCoverRx.findAll(unesc)
                .map { acceptCandidate(decodeHtmlEntities(it.value).trim()) }
                .filter { it.isNotBlank() }
                .toList()
            // Prefer files explicitly named with "cover" when multiple series images appear
            return allMatches.firstOrNull { it.contains("cover", ignoreCase = true) }
                ?: allMatches.firstOrNull().orEmpty()
        }

        fun extractFromPreload(): String {
            val linkTagRx = Regex("""<link\b([^>]+)>""", RegexOption.IGNORE_CASE)
            val preloadRelRx = Regex("""\brel=["']preload["']""", RegexOption.IGNORE_CASE)
            val asImageRx = Regex("""\bas=["']image["']""", RegexOption.IGNORE_CASE)
            val hrefAttrRx = Regex("""\bhref=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val imageSrcsetAttrRx = Regex("""\bimagesrcset=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            for (m in linkTagRx.findAll(html)) {
                val attrs = m.groupValues[1]
                if (!preloadRelRx.containsMatchIn(attrs) || !asImageRx.containsMatchIn(attrs)) continue
                val rawHref = hrefAttrRx.find(attrs)?.groupValues?.getOrNull(1)?.let { decodeHtmlEntities(it).trim() }.orEmpty()
                val rawSet = imageSrcsetAttrRx.find(attrs)?.groupValues?.getOrNull(1)?.let {
                    firstSrcFromSrcset(decodeHtmlEntities(it).trim())
                }.orEmpty()
                val resolved = acceptCandidate(rawHref.ifBlank { rawSet })
                if (resolved.isNotBlank()) return resolved
            }
            return ""
        }

        fun extractFromJsonKeys(unesc: String): String {
            val coverKeyUnion = """thumbnail|featuredImage|featured_image|cover_url|coverUrl|cover_image|coverImage|coverImageUrl|thumbnailUrl|posterUrl|poster|seriesCover|series_cover|ogImage|cover|imageUrl|image"""
            val flatJsonCoverRx = Regex(""""(?:$coverKeyUnion)"\s*:\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
            for (m in flatJsonCoverRx.findAll(unesc)) {
                val resolved = acceptCandidate(decodeHtmlEntities(m.groupValues[1]).trim())
                if (resolved.isNotBlank()) return resolved
            }
            val nestedJsonCoverRx = Regex(
                """"(?:$coverKeyUnion)"\s*:\s*\{[^{}]{0,260}?"(?:url|src|path|image|thumbnail)"\s*:\s*"([^"]+)"""",
                RegexOption.IGNORE_CASE
            )
            for (m in nestedJsonCoverRx.findAll(unesc)) {
                val resolved = acceptCandidate(decodeHtmlEntities(m.groupValues[1]).trim())
                if (resolved.isNotBlank()) return resolved
            }
            return ""
        }

        fun extractFromHeroImg(): String {
            val cleanedBodyHtml = stripScriptsAndStyles(html)
                .replace(Regex("""<(?:header|nav|footer)\b[^>]*>[\s\S]*?</(?:header|nav|footer)>""", RegexOption.IGNORE_CASE), " ")
            val imgTagRx = Regex("""<img\b([^>]+)>""", RegexOption.IGNORE_CASE)
            val imgSrcAttrRxList = listOf("data-src", "data-lazy-src", "data-original", "srcset", "src").map { attr ->
                Regex("""\b$attr=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            }
            for (m in imgTagRx.findAll(cleanedBodyHtml)) {
                val attrs = m.groupValues[1]
                if (Regex("""\balt=["'][^"']*(?:logo|avatar|icon|discord|banner|promo|ad\b)[^"']*["']""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)) {
                    continue
                }
                for (rx in imgSrcAttrRxList) {
                    val rawAttr = rx.find(attrs)?.groupValues?.getOrNull(1)?.let { decodeHtmlEntities(it).trim() }.orEmpty()
                    if (rawAttr.isBlank() || rawAttr.startsWith("data:", ignoreCase = true)) continue
                    val candidate = if (rx.pattern.contains("srcset")) firstSrcFromSrcset(rawAttr) else rawAttr
                    val resolved = acceptCandidate(candidate)
                    if (resolved.isNotBlank()) return resolved
                }
            }
            return ""
        }

        fun extractFromMetaTags(): String {
            val metaCandidates = listOf("og:image", "og:image:url", "twitter:image", "twitter:image:src")
            for (key in metaCandidates) {
                val resolved = acceptCandidate(metaUrl(key))
                if (resolved.isNotBlank()) {
                    val isGenuineValirMedia = resolved.contains("media.valirscans.org/series/", ignoreCase = true) ||
                        resolved.contains("media.valirscans.org/uploads/", ignoreCase = true)
                    if (!isValirScanSource || isGenuineValirMedia) {
                        return resolved
                    }
                }
            }
            return ""
        }

        fun extractCoverFromSeriesHtml(unesc: String): String {
            if (isValirScanSource) {
                // ValirScan-only portrait-first order: strictly avoid dynamic OG share-card banners!
                return extractValirDirectPortrait(unesc)
                    .ifBlank { extractFromJsonKeys(unesc) }
                    .ifBlank { extractFromPreload() }
                    .ifBlank { extractFromHeroImg() }
                    .ifBlank { extractFromMetaTags() }
            }
            // All other sources keep existing behavior unchanged
            return extractFromMetaTags()
                .ifBlank { extractFromPreload() }
                .ifBlank { extractFromJsonKeys(unesc) }
                .ifBlank { extractFromHeroImg() }
        }

        val ogTitle = metaText("og:title")
            .ifBlank { metaText("twitter:title") }
            .ifBlank {
                Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.getOrNull(1)?.let(::cleanSynopsisText).orEmpty()
            }
            .ifBlank {
                Regex("""<h1[^>]*>(.*?)</h1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.getOrNull(1)?.let(::cleanSynopsisText).orEmpty()
            }
        val cleanedTitle = decodeHtmlEntities(ogTitle)
            .replace(Regex("""\s*[-|–—]\s*(?:read\s+online|valir\s*scans?|lua\s*comic|nyx\s*scans?|vortex\s*scans?|asura\s*scans?).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^read\s+""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleanedTitle.length < 2 || cleanedTitle.contains("just a moment", true) || cleanedTitle.contains("attention required", true)) {
            return null
        }
        val unescapedAll = html.replace("\\\"", "\"").replace("\\/", "/").replace("\\n", "\n")
        val coverUrl = extractCoverFromSeriesHtml(unescapedAll)
        val rawMetaDesc = cleanSynopsisText(metaText("og:description"))
            .ifBlank { cleanSynopsisText(metaText("twitter:description")) }
            .ifBlank { cleanSynopsisText(metaText("description")) }
        val jsonDesc = run {
            val candidates = Regex(""""(?:synopsis|description|summary|postContent)"\s*:\s*"([^"]{35,2500})"""", RegexOption.IGNORE_CASE)
                .findAll(unescapedAll)
                .map { cleanSynopsisText(it.groupValues[1]) }
                .filter { it.length >= 35 && !isGenericSiteSlogan(it) }
                .toList()
            candidates.maxByOrNull { it.length }.orEmpty()
        }
        val htmlBodyDesc = run {
            val bodyPatterns = listOf(
                Regex("""<div[^>]*itemprop=["']description["'][^>]*>([\s\S]{35,2500}?)</div>""", RegexOption.IGNORE_CASE),
                Regex("""<(?:div|section|p)[^>]*class=["'][^"']*(?:synopsis|summary__content|entry-content_wrap|description-summary|series-desc)[^"']*["'][^>]*>([\s\S]{35,2500}?)</(?:div|section|p)>""", RegexOption.IGNORE_CASE),
                Regex("""<span[^>]*class=["'][^"']*font-medium[^"']*text-sm[^"']*text-\[#A2A2A2\][^"']*["'][^>]*>([\s\S]{35,2500}?)</span>""", RegexOption.IGNORE_CASE)
            )
            bodyPatterns.asSequence()
                .mapNotNull { rx -> rx.find(stripScriptsAndStyles(html))?.groupValues?.getOrNull(1) }
                .map(::cleanSynopsisText)
                .firstOrNull { it.length >= 35 && !isGenericSiteSlogan(it) }
                .orEmpty()
        }
        val desc = when {
            rawMetaDesc.length >= 35 && !isGenericSiteSlogan(rawMetaDesc) -> rawMetaDesc
            jsonDesc.isNotBlank() -> jsonDesc
            htmlBodyDesc.isNotBlank() -> htmlBodyDesc
            !isGenericSiteSlogan(rawMetaDesc) -> rawMetaDesc
            else -> ""
        }.take(1600)

        // Extract real status without assuming ONGOING
        val stripped = stripScriptsAndStyles(html)
        val rawStatusCandidate = Regex(""""(?:status|seriesStatus|series_status)"\s*:\s*"([^"]{2,24})"""", RegexOption.IGNORE_CASE)
            .find(unescapedAll)?.groupValues?.getOrNull(1).orEmpty()
            .ifBlank {
                Regex("""Status\s*</[^>]+>\s*<[^>]+>\s*(Completed|Complete|Finished|Tamat|Ongoing|Publishing|Hiatus)""", RegexOption.IGNORE_CASE)
                    .find(stripped)?.groupValues?.getOrNull(1).orEmpty()
            }
            .ifBlank {
                Regex("""\bStatus\s*[:\-]\s*(Completed|Complete|Finished|Tamat|Ongoing|Publishing|Hiatus)\b""", RegexOption.IGNORE_CASE)
                    .find(stripped.replace(Regex("<[^>]+>"), " "))?.groupValues?.getOrNull(1).orEmpty()
            }
        val parsedStatus = ManhwaStatus.parseFromText(rawStatusCandidate)

        // Extract reported total chapters only when explicitly present (never fabricate count)
        val reportedChapters = Regex(""""(?:total_chapters|totalChapters|chapter_count|chapterCount|chapters_count)"\s*:\s*(\d{1,5})""", RegexOption.IGNORE_CASE)
            .find(unescapedAll)?.groupValues?.getOrNull(1)?.toLongOrNull()
            ?.takeIf { it > 0L }
            ?: 0L

        return FetchedManhwaDraft(
            externalId = slug,
            title = cleanedTitle,
            normalizedKey = normalizeTitleKey(cleanedTitle),
            synopsis = desc,
            coverUrl = coverUrl,
            coverRefererUrl = "${origin.trimEnd('/')}/",
            author = "",
            status = parsedStatus,
            rating = 0.0,
            totalChapters = reportedChapters,
            rawTags = emptyList(),
            sourceId = source.id,
            sourceName = source.name,
            sourceUrl = seriesUrl,
            lastUpdatedMillis = System.currentTimeMillis(),
            chapterCountKind = if (reportedChapters > 0L) com.example.data.model.ChapterCountKind.REPORTED else com.example.data.model.ChapterCountKind.UNKNOWN
        )
    }

    /**
     * Enriches a single SmartSearchCandidate from its own source/canonical URL only.
     * Uses nullable fields so unknown facts on the series page never overwrite valid data.
     */
    suspend fun enrichSeriesMetadata(
        source: ManhwaSource,
        seriesUrl: String
    ): SeriesMetadataEnrichment = withCancellableIo(Dispatchers.IO) {
        val parsedRoute = MangaRouteParser.parse(seriesUrl)
        val canonicalUrl = parsedRoute.canonicalSeriesUrl.ifBlank { seriesUrl.trim() }
        if (!canonicalUrl.startsWith("http", ignoreCase = true) ||
            source.id.equals("src_mangadex", ignoreCase = true)
        ) {
            return@withCancellableIo SeriesMetadataEnrichment(source.id, canonicalUrl)
        }
        val draft = fetchSeriesDraftByUrl(canonicalUrl, listOf(source)).getOrNull()
            ?: return@withCancellableIo SeriesMetadataEnrichment(source.id, canonicalUrl)
        SeriesMetadataEnrichment(
            sourceId = source.id,
            canonicalSeriesUrl = canonicalUrl,
            coverUrl = draft.coverUrl.takeIf { it.isNotBlank() },
            coverRefererUrl = draft.coverRefererUrl.takeIf { it.isNotBlank() },
            synopsis = draft.synopsis.takeIf { it.isNotBlank() },
            author = draft.author.takeIf { it.isNotBlank() },
            status = draft.status.takeIf { it != ManhwaStatus.UNKNOWN },
            totalChapters = draft.totalChapters.takeIf { it > 0L },
            chapterCountKind = if (draft.totalChapters > 0L) draft.chapterCountKind else null,
            rawTags = draft.rawTags.takeIf { it.isNotEmpty() },
            altTitles = draft.altTitles.takeIf { it.isNotEmpty() }
        )
    }
}

internal data class ChapterLockInfo(
    val isLocked: Boolean = false,
    val coinPrice: Int = 0,
    val unlockAtMillis: Long = 0L,
    val reason: String = "",
    val explicitlyUnlocked: Boolean = false,
    val hasExplicitFreeSignal: Boolean = false
)

internal fun normalizeEpochMillis(raw: Long): Long = when {
    raw <= 0L -> 0L
    raw in 946_684_800L..9_999_999_999L -> raw * 1000L
    else -> raw
}

/**
 * Detects ValirScan's dynamic OpenGraph / social share-card generator URLs
 * (e.g. /opengraph-image, /twitter-image, /api/og, extensionless root-host image routes)
 * so they are strictly rejected and replaced with real portrait covers on
 * media.valirscans.org/series/...
 * Never matches other scanlation sources or direct image files.
 */
internal fun isValirScanOgCardUrl(url: String): Boolean {
    val clean = url.trim().lowercase()
    if (clean.isBlank()) return false
    if (!clean.contains("valirscans.org")) return false
    if (clean.contains("media.valirscans.org/series/") || clean.contains("media.valirscans.org/uploads/")) return false
    val ogRouteRx = Regex(
        """(?:/opengraph-image|/twitter-image|/api/og\b|/og-image|/og(?:\?|/|$)|social[-_]?card|share[-_]?card)""",
        RegexOption.IGNORE_CASE
    )
    if (ogRouteRx.containsMatchIn(clean)) return true
    val uri = runCatching { URI(clean) }.getOrNull() ?: return false
    val host = uri.host.orEmpty()
    val path = uri.path.orEmpty()
    val isRootValirHost = host == "valirscans.org" || host == "www.valirscans.org"
    val hasDirectImageExt = Regex("""\.(?:webp|jpe?g|png|avif)$""").containsMatchIn(path)
    return isRootValirHost && path.isNotBlank() && !hasDirectImageExt
}

internal fun stripScriptsAndStyles(html: String): String {
    if (html.isBlank()) return ""
    return html
        .replace(Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""<style\b[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""<noscript\b[^>]*>[\s\S]*?</noscript>""", RegexOption.IGNORE_CASE), " ")
}

/**
 * Centralized HTTP status & content classifier.
 * - CLOUDFLARE_CHALLENGE ONLY when cf-mitigated: challenge header OR real challenge HTML markers
 *   (NEVER bare cf-ray, bare 403, or bare 503).
 * - PAYWALLED strictly from explicit content indicators (NEVER bare 401 or 403).
 */
internal fun classifyHttpResponse(
    code: Int,
    body: String,
    contentType: String = "",
    cfMitigated: String = "",
    finalUrl: String = ""
): HttpClassification {
    val pageTitle = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .find(body)
        ?.groupValues
        ?.getOrNull(1)
        ?.let(::cleanSynopsisText)
        .orEmpty()
    val snippet = pageTitle.take(120).ifBlank {
        body.replace(Regex("\\s+"), " ").trim().take(160)
    }
    val lowerTitle = pageTitle.lowercase()
    val lowerFinalUrl = finalUrl.lowercase()
    val visibleText = stripScriptsAndStyles(body)
    val hasCfChallengeHeader = cfMitigated.equals("challenge", ignoreCase = true)
    val hasChallengeRoute = lowerFinalUrl.contains("/edge/challenge") ||
        lowerFinalUrl.contains("/cdn-cgi/challenge-platform")
    val hasInterstitialTitle = lowerTitle.contains("just a moment") ||
        lowerTitle.contains("attention required") ||
        lowerTitle.contains("browser verification")
    val hasInterstitialVisibleText = visibleText.contains("checking your browser", ignoreCase = true) ||
        visibleText.contains("verify you are human", ignoreCase = true) ||
        visibleText.contains("enable javascript and cookies to continue", ignoreCase = true) ||
        body.contains("cf-browser-verification", ignoreCase = true) ||
        Regex("""<form[^>]*id=["']challenge-form["']""", RegexOption.IGNORE_CASE).containsMatchIn(body)
    val hasStatusLockedCfMarker = (code == 403 || code == 503) && (
        body.contains("cf-chl-", ignoreCase = true) ||
            body.contains("challenge-platform", ignoreCase = true)
        )
    val isCfChallenge = hasCfChallengeHeader ||
        hasChallengeRoute ||
        hasInterstitialTitle ||
        hasInterstitialVisibleText ||
        hasStatusLockedCfMarker
    val isContentPaywall = hasPaywallSignal(body)

    val category = when {
        isCfChallenge -> FetchFailureCategory.CLOUDFLARE_CHALLENGE
        code == 429 -> FetchFailureCategory.RATE_LIMITED_429
        isContentPaywall && (code == 402 || code in 200..299 || code == 403 || code == 401) -> FetchFailureCategory.PAYWALLED
        code == 402 -> FetchFailureCategory.PAYWALLED
        code == 403 -> FetchFailureCategory.ACCESS_DENIED_403
        code == 404 -> FetchFailureCategory.ENDPOINT_NOT_FOUND_404
        code in 500..599 -> FetchFailureCategory.SERVER_ERROR_5XX
        code == 0 -> FetchFailureCategory.NETWORK_ERROR
        code in 200..299 -> FetchFailureCategory.NONE
        else -> FetchFailureCategory.NETWORK_ERROR
    }
    val retryableAlternate = code == 404 && !isCfChallenge && !isContentPaywall
    return HttpClassification(
        httpCode = code,
        failureCategory = category,
        isCloudflareChallenge = isCfChallenge,
        isPaywalled = category == FetchFailureCategory.PAYWALLED,
        isRetryableAlternateUrl = retryableAlternate,
        contentType = contentType,
        finalUrl = finalUrl,
        snippet = snippet
    )
}

internal fun hasJsChapterShellEvidence(html: String): Boolean {
    if (html.isBlank()) return false
    return html.contains("id=\"__next\"", ignoreCase = true) ||
        html.contains("id=\"root\"", ignoreCase = true) ||
        html.contains("id=\"app\"", ignoreCase = true) ||
        html.contains("__next_f", ignoreCase = true) ||
        html.contains("data-reactroot", ignoreCase = true) ||
        html.contains("loading chapters", ignoreCase = true) ||
        html.contains("chapter-list-skeleton", ignoreCase = true)
}

/**
 * Pure WebView fallback decision function.
 * found.isEmpty() alone is NEVER sufficient permission to trigger WebView.
 * Requires ALL 4 conditions:
 * 1) HTTP 2xx
 * 2) NO Cloudflare challenge, 429, PAYWALLED, or 403
 * 3) Explicit JS/SPA rendering evidence OR proven incomplete chapter list (found == 1 && knownTotal > 1)
 * 4) !isConfirmedOneshot
 */
internal fun shouldUseWebViewFallback(
    httpCode: Int,
    failureCategory: FetchFailureCategory,
    foundChapterCount: Int,
    knownTotalChapters: Long?,
    isConfirmedOneshot: Boolean,
    hasJsRenderingEvidence: Boolean
): Boolean {
    if (httpCode !in 200..299) return false
    if (failureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE ||
        failureCategory == FetchFailureCategory.RATE_LIMITED_429 ||
        failureCategory == FetchFailureCategory.PAYWALLED ||
        failureCategory == FetchFailureCategory.ACCESS_DENIED_403 ||
        failureCategory == FetchFailureCategory.SERVER_ERROR_5XX
    ) {
        return false
    }
    if (isConfirmedOneshot) return false
    val provenIncomplete = foundChapterCount == 1 && knownTotalChapters != null && knownTotalChapters > 1L
    return hasJsRenderingEvidence || provenIncomplete
}

internal fun hasPaywallSignal(text: String, visibleOnly: Boolean = false): Boolean {
    if (text.isBlank()) return false
    val rx = if (visibleOnly) {
        Regex(
            """(?:unlock\s+(?:this\s+)?chapter|purchase\s+(?:this\s+)?chapter|buy\s+(?:this\s+chapter\s+)?with\s+coins?|requires?\s+\d+\s+coins?|coins?\s+to\s+unlock|exclusive\s+to\s+[^.]{0,30}early[-_\s]access|chapter\s+is\s+(?:locked|exclusive|early[-_\s]access|paid)|premium\s+chapter|locked\s+chapter|early[-_\s]access\s+members?|paywall-banner|class="[^"]*paywall[^"]*")""",
            RegexOption.IGNORE_CASE
        )
    } else {
        Regex(
            """(?:paywall|unlock\s+(?:this\s+)?chapter|purchase\s+(?:this\s+)?chapter|buy\s+(?:with|this)\s+coins?|requires?\s+\d+\s+coins?|coins?\s+to\s+unlock|premium\s+chapter|early[-_\s]access|members?\s+only|locked\s+chapter|chapter\s+is\s+locked|"is_locked"\s*:\s*true|"isLocked"\s*:\s*true|"is_paid"\s*:\s*true|"isPaid"\s*:\s*true|"requires_coin"\s*:\s*true|"has_access"\s*:\s*false|"hasAccess"\s*:\s*false|"is_free"\s*:\s*false|"isFree"\s*:\s*false)""",
            RegexOption.IGNORE_CASE
        )
    }
    return rx.containsMatchIn(text)
}

internal fun parseFlexibleTimestamp(raw: String): Long {
    val trimmed = raw.trim()
    if (trimmed.isBlank() || trimmed.equals("null", ignoreCase = true)) return 0L

    if (Regex("""^\d{13}$""").matches(trimmed)) {
        val ms = trimmed.toLongOrNull() ?: 0L
        if (ms > 946_684_800_000L) return ms
    }
    if (Regex("""^\d{10}$""").matches(trimmed)) {
        val sec = trimmed.toLongOrNull() ?: 0L
        if (sec > 946_684_800L) return sec * 1000L
    }

    // Normalize microsecond/nanosecond fractions (e.g. .123456Z or .5+07:00) to 3-digit millis
    val normalizedFrac = trimmed.replace(
        Regex("""\.(\d+)(?=(?:Z|[+-]\d{2}:?\d{2})?$)""", RegexOption.IGNORE_CASE)
    ) { m ->
        val digits = m.groupValues[1]
        "." + digits.take(3).padEnd(3, '0')
    }
    // Normalize space-separated ISO offset (`2026-01-15 10:20:30+00:00`) -> `T`
    val normalizedIso = normalizedFrac.replace(
        Regex("""^(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2}:\d{2})"""),
        "$1T$2"
    )

    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
        "yyyy-MM-dd'T'HH:mm:ssZ",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd",
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "MMM d, yyyy",
        "MMMM d, yyyy",
        "d MMM yyyy",
        "d MMMM yyyy"
    )
    for (pattern in patterns) {
        try {
            val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val parsed = fmt.parse(normalizedIso)
            if (parsed != null && parsed.time > 0L) return parsed.time
        } catch (_: Exception) {
        }
    }
    return 0L
}

internal fun extractChapterTimestampFromJson(obj: JSONObject?): Long {
    if (obj == null) return 0L
    val keys = listOf(
        "published_at", "publishedAt", "publish_at", "publishAt",
        "release_date", "releaseDate", "released_at", "releasedAt",
        "created_at", "createdAt", "updated_at", "updatedAt",
        "date", "humanDate", "human_date", "time_ago", "timeAgo"
    )
    for (key in keys) {
        if (!obj.has(key) || obj.isNull(key)) continue
        val rawVal = obj.opt(key)
        when (rawVal) {
            is Number -> {
                val n = rawVal.toLong()
                if (n > 946_684_800_000L) return n
                if (n in 946_684_800L..9_999_999_999L) return n * 1000L
            }
            is String -> {
                val clean = decodeHtmlEntities(rawVal).trim()
                if (clean.isBlank() || clean.equals("null", ignoreCase = true)) continue
                val ts = parseFlexibleTimestamp(clean)
                    .takeIf { it > 0L }
                    ?: cleanChapterSubtitleAndTimestamp(clean).second
                if (ts > 0L) return ts
            }
        }
    }
    return 0L
}

internal fun extractEnclosingJsonObject(text: String, pos: Int): JSONObject? {
    if (text.isBlank() || pos !in text.indices) return null
    val minStart = (pos - 1200).coerceAtLeast(0)
    var braceBalance = 0
    var inStr = false
    var objStart = -1
    var i = if (text[pos] == '"') pos - 1 else pos
    while (i >= minStart) {
        val c = text[i]
        val escaped = i > 0 && text[i - 1] == '\\' && !(i > 1 && text[i - 2] == '\\')
        if (c == '"' && !escaped) {
            inStr = !inStr
        } else if (!inStr) {
            if (c == '}') {
                braceBalance++
            } else if (c == '{') {
                if (braceBalance == 0) {
                    objStart = i
                    break
                }
                braceBalance--
            }
        }
        i--
    }
    if (objStart < 0) return null
    val maxEnd = (objStart + 1800).coerceAtMost(text.length)
    var depth = 0
    inStr = false
    var esc = false
    for (j in objStart until maxEnd) {
        val c = text[j]
        if (inStr) {
            if (esc) {
                esc = false
            } else if (c == '\\') {
                esc = true
            } else if (c == '"') {
                inStr = false
            }
        } else {
            when (c) {
                '"' -> inStr = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        val candidate = text.substring(objStart, j + 1)
                        return runCatching { JSONObject(candidate) }.getOrNull()
                    }
                }
            }
        }
    }
    return null
}

internal fun detectChapterLock(
    obj: JSONObject,
    defaultLocked: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
    dateParser: (String) -> Long = ::parseFlexibleTimestamp
): ChapterLockInfo {
    fun optBool(vararg keys: String): Boolean? {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val v = obj.opt(k)
            when (v) {
                is Boolean -> return v
                is Number -> return v.toInt() != 0
                is String -> when (v.trim().lowercase()) {
                    "true", "1", "yes" -> return true
                    "false", "0", "no" -> return false
                }
            }
        }
        return null
    }

    fun optPositiveInt(vararg keys: String): Int {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val parsed = when (val raw = obj.opt(k)) {
                is Number -> raw.toInt()
                is String -> raw.trim().toDoubleOrNull()?.toInt() ?: 0
                null -> 0
                else -> 0
            }
            if (parsed > 0) return parsed
        }
        return 0
    }

    val explicitUnlock = (optBool("unlocked", "is_unlocked", "isUnlocked", "is_purchased", "isPurchased") == true) ||
        (optBool("has_access", "hasAccess", "can_read", "canRead") == true)
    if (explicitUnlock) {
        return ChapterLockInfo(isLocked = false, explicitlyUnlocked = true, hasExplicitFreeSignal = true)
    }

    val explicitFreeAttr = optBool("is_free", "isFree", "free") == true

    val price = optPositiveInt(
        "price", "coin_price", "coinPrice", "coins", "coin", "cost",
        "unlock_price", "unlockPrice", "required_coins", "requiredCoins",
        "coin_cost", "coinCost", "chapter_price", "chapterPrice", "credits", "points"
    )
    val lockBool = optBool(
        "is_locked", "isLocked", "locked",
        "is_permanently_locked", "isPermanentlyLocked",
        "is_short_link_locked", "isShortLinkLocked",
        "is_paid", "isPaid",
        "is_premium", "isPremium",
        "early_access", "earlyAccess", "is_early_access", "isEarlyAccess",
        "requires_coin", "requiresCoin", "require_coin", "requireCoin",
        "is_vip", "vip", "members_only", "membersOnly"
    ) == true
    val accessDenied = (optBool("has_access", "hasAccess") == false) ||
        (optBool("is_free", "isFree", "free") == false) ||
        (optBool("is_public", "isPublic") == false) ||
        (optBool("can_read", "canRead") == false) ||
        (optBool("accessible", "is_accessible", "isAccessible") == false)

    val enumLockVal = listOf(
        "status", "access", "access_level", "accessLevel",
        "access_type", "accessType", "access_gate", "accessGate",
        "tier", "visibility", "lock_status", "lockStatus"
    ).firstNotNullOfOrNull { key ->
        val raw = if (obj.has(key) && !obj.isNull(key)) obj.optString(key, "").trim().lowercase() else ""
        raw.takeIf { it.isNotBlank() && !it.equals("null", true) }
    }.orEmpty()
    val enumExplicitFree = Regex("""\b(?:unlocked|free|public|open)\b""", RegexOption.IGNORE_CASE).containsMatchIn(enumLockVal)
    val enumEarly = enumLockVal.contains("early")
    val enumLocked = enumEarly || Regex(
        """\b(?:locked|paid|premium|coins?|vip|members?(?:\s+only)?|private|paywall|restricted|closed|subscription|berbayar|terkunci)\b""",
        RegexOption.IGNORE_CASE
    ).containsMatchIn(enumLockVal) && !Regex("""\b(?:unlocked|free|public|open|published|available)\b""", RegexOption.IGNORE_CASE).containsMatchIn(enumLockVal)

    val unlockMs = normalizeEpochMillis(
        listOf(
            "free_at", "freeAt", "unlock_at", "unlockAt", "public_at", "publicAt",
            "early_access_until", "earlyAccessUntil", "free_in", "freeIn",
            "available_at", "availableAt"
        ).firstNotNullOfOrNull { key ->
            if (!obj.has(key) || obj.isNull(key)) null
            else when (val rawAny = obj.opt(key)) {
                is Number -> {
                    val n = rawAny.toLong()
                    when {
                        n > 946_684_800_000L -> n
                        n in 946_684_800L..9_999_999_999L -> n * 1000L
                        else -> null
                    }
                }
                is String -> {
                    val raw = rawAny.trim()
                    if (raw.isBlank() || raw.equals("null", true)) null
                    else dateParser(raw).takeIf { it > 0L }
                }
                else -> null
            }
        } ?: 0L
    )
    val futureUnlock = unlockMs > nowMs + 60_000L

    val locked = defaultLocked || lockBool || accessDenied || price > 0 || futureUnlock || enumLocked
    if (!locked) return ChapterLockInfo(isLocked = false, hasExplicitFreeSignal = explicitFreeAttr || enumExplicitFree)

    val reason = when {
        price > 0 -> "$price koin"
        futureUnlock || enumEarly -> "Akses awal"
        defaultLocked -> "Bab berbayar"
        lockBool -> "Terkunci"
        accessDenied -> "Akses terbatas"
        else -> "Berbayar"
    }
    return ChapterLockInfo(
        isLocked = true,
        coinPrice = price,
        unlockAtMillis = if (futureUnlock) unlockMs else 0L,
        reason = reason
    )
}

internal fun cleanAsuraSlug(rawSlug: String): String =
    rawSlug.trim()
        .substringBefore('?')
        .substringBefore('#')
        .replace(Regex("""-[a-f0-9]{8}$""", RegexOption.IGNORE_CASE), "")

internal fun detectHtmlChapterLock(anchorHtml: String, anchorText: String): ChapterLockInfo {
    if (anchorHtml.isBlank() && anchorText.isBlank()) return ChapterLockInfo()
    val hasLockAttr = Regex(
        """(?:data-(?:locked|is-locked|paid|premium|vip|coin)\s*=\s*["'](?:true|1|yes)["']|data-(?:lucide|icon)\s*=\s*["']lock["']|aria-label\s*=\s*["'][^"']*(?:lock|terkunci|paid|berbayar|premium|coin|koin|early[-_\s]access|akses\s+awal)[^"']*["']|title\s*=\s*["'][^"']*(?:lock|terkunci|paid|berbayar|premium|coin|koin|early[-_\s]access)[^"']*["']|class\s*=\s*["'][^"']*\b(?:lucide-lock|fa-lock|bi-lock|mdi-lock|icon-lock|lock-icon|badge-lock|chapter-locked|is-locked|locked-chapter|premium-chapter|early-access|paid-chapter)\b[^"']*["'])""",
        RegexOption.IGNORE_CASE
    ).containsMatchIn(anchorHtml)
    val hasLockSvg = anchorHtml.contains("<svg", ignoreCase = true) &&
        Regex(
            """(?:lucide-lock|data-lucide\s*=\s*["']lock["']|data-icon\s*=\s*["']lock["']|<title[^>]*>\s*lock\s*</title>|M7 11V7a5 5 0 0 1 10 0v4|M18 8h-1V6c0-2\.76|M12 17a2 2 0 1 0 0-4|M16\.5 10\.5V6\.75|M17 11V7A5 5 0 0 0 7 7v4|V7a5 5 0 0 1 10 0|M5 11h14|V6a4 4 0)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(anchorHtml)
    val hasLockText = Regex(
        """\b(?:locked|terkunci|early[-_\s]access|akses\s+awal|premium|paid|berbayar|coins?|koins?|members?\s+only|khusus\s+member|unlock\s+in|buka\s+dengan)\b""",
        RegexOption.IGNORE_CASE
    ).containsMatchIn(anchorText)
    val coinPrice = Regex("""\b(\d{1,4})\s*(?:coins?|koins?)\b""", RegexOption.IGNORE_CASE)
        .find(anchorText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    if (!hasLockAttr && !hasLockSvg && !hasLockText && coinPrice <= 0) return ChapterLockInfo()
    val reason = when {
        coinPrice > 0 -> "$coinPrice koin"
        anchorText.contains("early", ignoreCase = true) ||
            anchorText.contains("akses awal", ignoreCase = true) -> "Akses awal"
        anchorText.contains("terkunci", ignoreCase = true) ||
            anchorText.contains("locked", ignoreCase = true) -> "Terkunci"
        hasLockAttr || hasLockSvg -> "Berbayar"
        else -> "Berbayar"
    }
    return ChapterLockInfo(isLocked = true, coinPrice = coinPrice, reason = reason)
}

internal fun extractBalancedJsonArraysAfterKeys(
    unescaped: String,
    keys: Set<String>
): List<String> {
    if (unescaped.isBlank() || keys.isEmpty()) return emptyList()
    val keyUnion = keys.joinToString("|") { Regex.escape(it) }
    val keyRx = Regex(""""(?:$keyUnion)"\s*:\s*\[""", RegexOption.IGNORE_CASE)
    val results = mutableListOf<String>()
    keyRx.findAll(unescaped).forEach { match ->
        val bracketStart = unescaped.indexOf('[', match.range.first)
        if (bracketStart < 0) return@forEach
        var depth = 0
        var inString = false
        var escaped = false
        var idx = bracketStart
        while (idx < unescaped.length) {
            val c = unescaped[idx]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) {
                            val literal = unescaped.substring(bracketStart, idx + 1)
                            if (literal.length >= 12) results.add(literal)
                            break
                        }
                    }
                }
            }
            idx++
            if (idx - bracketStart > 450_000) break
        }
    }
    return results
}

internal fun sanitizeReaderHtml(html: String): Pair<String, Int> =
    stripHtmlChrome(html, stripSvg = true)

internal fun stripHtmlChrome(html: String, stripSvg: Boolean): Pair<String, Int> {
    if (html.isBlank()) return "" to 0
    var cleaned = html
    var strippedImages = 0
    val imgCountRx = Regex("""<img\b""", RegexOption.IGNORE_CASE)

    // 1. Drop <head>, <script>, <style>, <noscript> (and optionally <svg>)
    val tagsToDrop = if (stripSvg) listOf("head", "script", "style", "noscript", "svg") else listOf("head", "script", "style", "noscript")
    tagsToDrop.forEach { tag ->
        cleaned = cleaned.replace(
            Regex("""<$tag\b[^>]*>[\s\S]*?</$tag>""", RegexOption.IGNORE_CASE),
            " "
        )
    }

    // 2. Strip chrome & sidebar containers and count any <img> widgets removed
    listOf("header", "nav", "aside", "footer").forEach { tag ->
        val rx = Regex("""<$tag\b[^>]*>[\s\S]*?</$tag>""", RegexOption.IGNORE_CASE)
        cleaned = rx.replace(cleaned) { match ->
            strippedImages += imgCountRx.findAll(match.value).count()
            " "
        }
    }

    // 3. Strip recommendation / widget / carousel / promo containers (balanced tag depth)
    val widgetOpenRx = Regex(
        """<(section|div|ul)\b([^>]*\b(?:id|class)=["'][^"']*(?:trending|related|recommend|popular|carousel|promo|gacha|sidebar|novel[-_]?card|chat[-_]?widget|announcement|comments|disqus)[^"']*["'][^>]*)>""",
        RegexOption.IGNORE_CASE
    )
    var searchFrom = 0
    while (searchFrom < cleaned.length) {
        val openMatch = widgetOpenRx.find(cleaned, searchFrom) ?: break
        val tagName = openMatch.groupValues[1]
        val attrs = openMatch.groupValues[2].lowercase()
        if (attrs.contains("reader") || attrs.contains("reading-content") || attrs.contains("chapter-content")) {
            searchFrom = openMatch.range.last + 1
            continue
        }
        val tagTokenRx = Regex("""<(/?)$tagName\b[^>]*>""", RegexOption.IGNORE_CASE)
        var depth = 1
        var endPos = -1
        for (tok in tagTokenRx.findAll(cleaned, openMatch.range.last + 1)) {
            if (tok.groupValues[1].isEmpty()) {
                if (!tok.value.trimEnd().endsWith("/>")) depth++
            } else {
                depth--
                if (depth == 0) {
                    endPos = tok.range.last + 1
                    break
                }
            }
        }
        if (endPos > openMatch.range.first) {
            val block = cleaned.substring(openMatch.range.first, endPos)
            strippedImages += imgCountRx.findAll(block).count()
            cleaned = cleaned.substring(0, openMatch.range.first) + " " + cleaned.substring(endPos)
            searchFrom = openMatch.range.first + 1
        } else {
            searchFrom = openMatch.range.last + 1
        }
    }

    // 4. Strip anchor-wrapped series/novel/promo cards (<a href="/series/..."> or <a href="/novel/...">)
    val anchorRx = Regex("""<a\b([^>]*)>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
    val hrefRx = Regex("""\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    val chapterHintRx = Regex("""(?:/chapter[/_-]?\d|/ch[/_-]?\d|/chapter/|/bab[/_-]?\d)""", RegexOption.IGNORE_CASE)
    val cardOrPromoHrefRx = Regex(
        """(?:/novels?/|/light-novel/|/web-novel/|/series/|/manga/|/manhwa/|/webtoon/|/comics?/|/title/|goldengacha|discord\.(?:gg|com)|patreon\.com|ko-fi\.com|paypal\.com|/promo|/gacha)""",
        RegexOption.IGNORE_CASE
    )
    cleaned = anchorRx.replace(cleaned) { match ->
        val attrs = match.groupValues[1]
        val inner = match.groupValues[2]
        val href = hrefRx.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
        val isPromoOrSeriesCard = href.isNotBlank() &&
            cardOrPromoHrefRx.containsMatchIn(href) &&
            (!chapterHintRx.containsMatchIn(href) || href.contains("/novel", ignoreCase = true))
        if (isPromoOrSeriesCard) {
            strippedImages += imgCountRx.findAll(inner).count()
            " "
        } else {
            match.value
        }
    }

    return cleaned to strippedImages
}

