package com.example.data.network

import com.example.core.ContentQualityScorer
import com.example.core.WebViewCookieBridge
import com.example.core.WebViewSnapshotProvider
import com.example.data.model.AdapterType
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterPagesResult
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.TitleMatchHelper
import com.example.data.model.cleanChapterSubtitleAndTimestamp
import com.example.data.model.cleanSynopsisText
import com.example.data.model.decodeHtmlEntities
import com.example.data.model.isGenericSiteSlogan
import com.example.data.model.normalizeTitleKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    val altTitles: List<String> = emptyList()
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
    val rejectedJunkCount: Int = 0
)

const val DEFAULT_WAVE_CAPACITY = 50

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
    private val webViewSnapshotProvider: WebViewSnapshotProvider? = null
) {
    private val userAgent =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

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
        is UnknownHostException -> "Domain tidak dapat dijangkau (cek DNS / koneksi / URL berubah)."
        is SocketTimeoutException -> "Koneksi timeout — server terlalu lambat merespons."
        is SSLException -> "Gagal verifikasi SSL/TLS (${e.localizedMessage?.take(90) ?: "mungkin diblokir ISP"})."
        else -> "${e::class.java.simpleName}: ${e.localizedMessage?.take(140) ?: "error jaringan"}"
    }

    private fun parseIsoTimestamp(raw: String): Long {
        if (raw.isBlank()) return 0L
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss",
            "EEE, dd MMM yyyy HH:mm:ss Z"
        )
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = fmt.parse(raw)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    private data class HttpResponseSnapshot(
        val code: Int,
        val contentType: String,
        val body: String,
        val finalUrl: String
    )

    private fun executeGet(
        url: String,
        preferJson: Boolean = false,
        referer: String? = null
    ): HttpResponseSnapshot {
        val acceptHeader = if (preferJson) {
            "application/json, text/plain, */*"
        } else {
            "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.8,*/*;q=0.7"
        }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", acceptHeader)
            .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
        if (!referer.isNullOrBlank()) {
            val cleanRef = referer.trimEnd('/')
            builder.header("Referer", "$cleanRef/")
            builder.header("Origin", cleanRef)
        }
        val cookieHeader = cookieProvider(url).trim()
        if (cookieHeader.isNotBlank()) {
            builder.header("Cookie", cookieHeader)
        }
        client.newCall(builder.build()).execute().use { response ->
            val contentType = response.header("Content-Type").orEmpty()
            val body = response.body?.string().orEmpty()
            return HttpResponseSnapshot(
                code = response.code,
                contentType = contentType,
                body = body,
                finalUrl = response.request.url.toString()
            )
        }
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
        val cookieHeader = cookieProvider(url).trim()
        if (cookieHeader.isNotBlank()) {
            builder.header("Cookie", cookieHeader)
        }
        client.newCall(builder.build()).execute().use { response ->
            val contentType = response.header("Content-Type").orEmpty()
            val body = response.body?.string().orEmpty()
            return HttpResponseSnapshot(
                code = response.code,
                contentType = contentType,
                body = body,
                finalUrl = response.request.url.toString()
            )
        }
    }

    private fun isCloudflareChallenge(code: Int, body: String): Boolean {
        return code == 403 || code == 503 ||
            body.contains("cf-browser-verification", ignoreCase = true) ||
            body.contains("cf-chl-", ignoreCase = true) ||
            body.contains("Just a moment...", ignoreCase = true) ||
            body.contains("Attention Required! | Cloudflare", ignoreCase = true)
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
        """(?:logo|favicon|avatar|placeholder|spinner|discord|advert|/ads/|banner|promo|icon[-_]?\d*)""",
        RegexOption.IGNORE_CASE
    )

    internal fun isValidSeriesDraft(draft: FetchedManhwaDraft): Boolean {
        val title = draft.title.trim()
        if (title.length < 3) return false
        if (title.equals("series", true) || title.equals("comics", true) ||
            title.equals("home", true) || title.equals("unknown", true) ||
            title.equals("untitled", true) || title.equals("manga", true) ||
            title.equals("manhwa", true) || title.equals("read more", true) ||
            title.equals("view all", true) || title.equals("see all", true) ||
            title.equals("login", true) || title.equals("register", true)
        ) return false
        if (junkChapterTitleRx.containsMatchIn(title)) return false
        if (relativeTimestampTitleRx.containsMatchIn(title)) return false

        val url = draft.sourceUrl.trim()
        if (url.isNotBlank() && chapterUrlRx.containsMatchIn(url)) return false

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
        val trimmed = rawThumb.trim()
        if (trimmed.isBlank() || trimmed.equals("null", ignoreCase = true)) return ""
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
            else -> "$baseUrl/$path"
        }
    }

    /**
     * Verifies whether a fetched manhwa draft exposes at least one accessible chapter
     * with real image panels so empty/broken titles are skipped before entering the catalog.
     */
    suspend fun validateDraftHasReadableChapter(
        draft: FetchedManhwaDraft,
        preferredLang: String = "id"
    ): Boolean = withContext(Dispatchers.IO) {
        val tempId = "probe_${draft.normalizedKey.ifBlank { normalizeTitleKey(draft.title) }.take(24)}"
        val sampleChapters = runCatching {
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
            ?: return@withContext false

        val pages = runCatching {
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
        preferredLang: String = "id"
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

    /**
     * Fetches selected sources concurrently (capped at 3 in-flight requests)
     * using adaptive wave batching with per-source pagination cursors.
     */
    suspend fun fetchSourcesConcurrently(
        sources: List<ManhwaSource>,
        query: String = "",
        preferredLang: String = "id",
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        pageBySourceId: Map<String, Int> = emptyMap()
    ): List<SourceFetchResult> = coroutineScope {
        val semaphore = Semaphore(3)
        sources.map { src ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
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
        }.awaitAll()
    }

    /**
     * Fast, lightweight parallel title search across all given sources (including OFF sources).
     * Each source has a short timeout so a blocked/slow site never delays results from healthy sites.
     */
    suspend fun searchTitlesAcrossSources(
        sources: List<ManhwaSource>,
        query: String,
        expandedQueries: List<String> = emptyList(),
        preferredLang: String = "id",
        limitPerSource: Int = 15
    ): List<SourceFetchResult> = coroutineScope {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank() && expandedQueries.isEmpty()) return@coroutineScope emptyList()

        val normOriginal = normalizeTitleKey(cleanQuery)
        val distinctExpanded = expandedQueries
            .map { it.trim() }
            .filter { it.length >= 3 && normalizeTitleKey(it) != normOriginal }
            .distinctBy { normalizeTitleKey(it) }

        // Choose up to 2 highest-signal search terms per source to stay fast & avoid rate limits.
        // ALWAYS include the user's original query so expanded AI guesses never drop it (e.g. "spoon").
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

        val semaphore = Semaphore(4)
        sources.map { src ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    withTimeoutOrNull(24_000L) {
                        val mergedItems = linkedMapOf<String, FetchedManhwaDraft>()
                        var bestSuccess: SourceFetchResult? = null
                        var lastFailure: SourceFetchResult? = null
                        for (q in queryQueue) {
                            val res = fetchFromSource(
                                source = src,
                                query = q,
                                preferredLang = preferredLang,
                                targetGenre = "",
                                maxItemsPerSource = limitPerSource,
                                lightweightSearch = true
                            )
                            if (res.success) {
                                if (bestSuccess == null) bestSuccess = res
                                res.items.forEach { d ->
                                    val key = d.normalizedKey.ifBlank { normalizeTitleKey(d.title) }
                                    val prev = mergedItems[key]
                                    if (prev == null) {
                                        mergedItems[key] = d
                                    } else {
                                        mergedItems[key] = prev.copy(
                                            coverUrl = prev.coverUrl.ifBlank { d.coverUrl },
                                            synopsis = prev.synopsis.ifBlank { d.synopsis },
                                            totalChapters = maxOf(prev.totalChapters, d.totalChapters),
                                            rawTags = (prev.rawTags + d.rawTags).distinct().take(20),
                                            altTitles = TitleMatchHelper.mergeAltTitles(
                                                prev.title, prev.altTitles, d.altTitles
                                            )
                                        )
                                    }
                                }
                            } else {
                                lastFailure = res
                                // Fast-skip second query if site is blocked by Cloudflare/VPN/DNS/timeout
                                val lowerMsg = res.statusMessage.lowercase()
                                val lowerErr = res.errorDetail.lowercase()
                                if (lowerMsg.contains("cloudflare") ||
                                    lowerMsg.contains("vpn") ||
                                    lowerMsg.contains("timeout") ||
                                    lowerErr.contains("timeout") ||
                                    lowerErr.contains("dns") ||
                                    lowerErr.contains("ssl") ||
                                    res.httpCode == 403 ||
                                    res.httpCode == 429 ||
                                    res.httpCode == 503
                                ) {
                                    break
                                }
                            }
                        }
                        if (bestSuccess != null) {
                            bestSuccess.copy(
                                items = mergedItems.values.toList(),
                                statusMessage = if (mergedItems.isEmpty()) "0 hasil cocok." else "Ditemukan ${mergedItems.size} kandidat."
                            )
                        } else {
                            lastFailure ?: SourceFetchResult(
                                sourceId = src.id,
                                sourceName = src.name,
                                items = emptyList(),
                                statusMessage = "Tidak ada hasil di ${src.name}.",
                                success = false,
                                endpointUrl = src.baseUrl
                            )
                        }
                    } ?: SourceFetchResult(
                        sourceId = src.id,
                        sourceName = src.name,
                        items = emptyList(),
                        statusMessage = "Timeout",
                        success = false,
                        endpointUrl = src.baseUrl,
                        errorDetail = "Timeout > 24 detik"
                    )
                }
            }
        }.awaitAll()
    }

    suspend fun fetchFromSource(
        source: ManhwaSource,
        query: String = "",
        preferredLang: String = "id",
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        lightweightSearch: Boolean = false,
        startPage: Int = 1
    ): SourceFetchResult = withContext(Dispatchers.IO) {
        val isMangaDex = source.adapter() == AdapterType.MANGADEX ||
            source.baseUrl.contains("mangadex.org", ignoreCase = true)
        val safePage = startPage.coerceAtLeast(1)
        when {
            isMangaDex -> fetchMangaDex(source, query, preferredLang, targetGenre, maxItemsPerSource, lightweightSearch, safePage)
            source.adapter() == AdapterType.HEAN_CMS -> fetchHeanCms(source, query, targetGenre, maxItemsPerSource, lightweightSearch, safePage)
            source.adapter() == AdapterType.IKEN_CMS -> fetchIkenCms(source, query, targetGenre, maxItemsPerSource, lightweightSearch, safePage)
            source.adapter() == AdapterType.ASURA_NEXT -> fetchAsuraNext(source, query, targetGenre, maxItemsPerSource, lightweightSearch, safePage)
            source.adapter() == AdapterType.AUTO_GENERAL -> fetchGeneralWebsite(source, query, targetGenre, maxItemsPerSource, lightweightSearch, safePage)
            source.adapter() == AdapterType.MADARA -> fetchMadara(source, query, targetGenre, maxItemsPerSource, safePage)
            source.adapter() == AdapterType.CUSTOM_JSON -> fetchCustomJson(source, query, targetGenre, maxItemsPerSource)
            else -> SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Sumber manual.",
                success = true,
                endpointUrl = source.baseUrl,
                startPage = safePage,
                nextPageSuggestion = 1,
                reachedEnd = true
            )
        }
    }

    private fun fetchMangaDex(
        source: ManhwaSource,
        query: String,
        preferredLang: String,
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        lightweightSearch: Boolean = false,
        startPage: Int = 1
    ): SourceFetchResult {
        var attemptedUrl = ""
        return try {
            val safeStartPage = startPage.coerceAtLeast(1)
            val rawBase = normalizeBaseUrl(source.baseUrl).ifBlank { "https://api.mangadex.org" }
            val base = if (rawBase.contains("mangadex.org", ignoreCase = true) &&
                !rawBase.contains("api.mangadex.org", ignoreCase = true)
            ) {
                "https://api.mangadex.org"
            } else {
                rawBase
            }
            val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
            val tagUuid = mangaDexGenreUuids[targetGenre.trim().lowercase()]
            val pageLimit = if (lightweightSearch) maxItemsPerSource.coerceIn(5, 15) else minOf(maxItemsPerSource.coerceIn(25, 100), 50)
            var offset = (safeStartPage - 1) * pageLimit
            if (offset >= 9950) offset = 0
            val maxPages = if (lightweightSearch) 1 else ((maxItemsPerSource + pageLimit - 1) / pageLimit).coerceIn(2, 4)
            val drafts = mutableListOf<FetchedManhwaDraft>()
            var lastCode = 0
            var lastUrl = source.baseUrl
            var pagesFetched = 0
            var reachedEnd = false

            while (pagesFetched < maxPages && drafts.size < maxItemsPerSource) {
                if (pagesFetched > 0) Thread.sleep(350L) // Safe below MangaDex 5 req/s official IP limit
                attemptedUrl = buildString {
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
                val resp = executeGet(attemptedUrl, preferJson = true)
                lastCode = resp.code
                lastUrl = resp.finalUrl
                val trimmed = resp.body.trimStart()
                if (isCloudflareChallenge(resp.code, resp.body)) {
                    if (drafts.isNotEmpty()) break
                    return SourceFetchResult(
                        sourceId = source.id,
                        sourceName = source.name,
                        items = emptyList(),
                        statusMessage = "Perlu VPN/WARP (Cloudflare HTTP ${resp.code})",
                        success = false,
                        httpCode = resp.code,
                        endpointUrl = resp.finalUrl,
                        errorDetail = "Content-Type: ${resp.contentType.ifBlank { "-" }}"
                    )
                }
                if (resp.code !in 200..299) {
                    if (drafts.isNotEmpty()) break
                    return SourceFetchResult(
                        sourceId = source.id,
                        sourceName = source.name,
                        items = emptyList(),
                        statusMessage = if (resp.code == 403) "Perlu VPN/WARP (HTTP 403)" else "HTTP ${resp.code} dari MangaDex API.",
                        success = false,
                        httpCode = resp.code,
                        endpointUrl = resp.finalUrl,
                        errorDetail = "Content-Type: ${resp.contentType.ifBlank { "-" }}"
                    )
                }
                if (!trimmed.startsWith("{") || resp.contentType.contains("text/html", ignoreCase = true)) {
                    if (drafts.isNotEmpty()) break
                    return SourceFetchResult(
                        sourceId = source.id,
                        sourceName = source.name,
                        items = emptyList(),
                        statusMessage = "Perlu VPN/WARP (diblokir ISP / bukan JSON)",
                        success = false,
                        httpCode = resp.code,
                        endpointUrl = resp.finalUrl,
                        errorDetail = "Content-Type: ${resp.contentType.ifBlank { "-" }}"
                    )
                }
                val root = JSONObject(trimmed)
                val data = root.optJSONArray("data") ?: JSONArray()
                if (data.length() == 0) break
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
                val updatedMs = parseIsoTimestamp(optCleanString(attr, "updatedAt"))
                    .takeIf { it > 0L } ?: System.currentTimeMillis()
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

                drafts.add(
                    FetchedManhwaDraft(
                        externalId = id,
                        title = title,
                        normalizedKey = normalizeTitleKey(title),
                        synopsis = cleanSynopsis,
                        coverUrl = coverUrl,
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
                offset += pageLimit
                pagesFetched++
                if (data.length() < pageLimit || offset >= 9950) {
                    reachedEnd = true
                    break
                }
            }
            val filteredDrafts = drafts
                .distinctBy { it.externalId.ifBlank { it.normalizedKey } }
                .filter { matchesTargetGenre(it, targetGenre) }
            val (qualityDrafts, rejectedJunkCount) = applySeriesQualityGate(filteredDrafts)
            val uniqueDrafts = qualityDrafts.take(maxItemsPerSource)
            val genreLabel = targetGenre.takeIf { it.isNotBlank() && !it.equals("semua", true) }?.let { " ($it)" }.orEmpty()
            val nextPage = if (reachedEnd || (uniqueDrafts.isEmpty() && safeStartPage > 1)) 1 else safeStartPage + pagesFetched.coerceAtLeast(1)
            SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = uniqueDrafts,
                statusMessage = withRejectedSuffix(
                    "Ditemukan ${uniqueDrafts.size} manhwa$genreLabel dari MangaDex API.",
                    rejectedJunkCount
                ),
                success = true,
                httpCode = lastCode,
                endpointUrl = lastUrl,
                startPage = safeStartPage,
                nextPageSuggestion = nextPage,
                reachedEnd = reachedEnd,
                rejectedJunkCount = rejectedJunkCount
            )
        } catch (e: Exception) {
            SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Gagal terhubung ke MangaDex API.",
                success = false,
                endpointUrl = attemptedUrl.ifBlank { source.baseUrl },
                errorDetail = formatExceptionDetail(e)
            )
        }
    }

    /**
     * General multi-strategy fetcher designed to work independently for ANY comic/manhwa website:
     * 1) Homepage HTML (JSON, Next.js __NEXT_DATA__, App Router RSC, JSON-LD ItemList, generic cards)
     * 2) Common JSON REST API endpoints, WordPress REST API, and RSS feeds
     * IMPORTANT: Even when homepage HTML hits Cloudflare (403/503), we still probe API & RSS endpoints.
     */
    private suspend fun fetchGeneralWebsite(
        source: ManhwaSource,
        query: String,
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        lightweightSearch: Boolean = false,
        startPage: Int = 1
    ): SourceFetchResult {
        val safeStartPage = startPage.coerceAtLeast(1)
        val cleanBase = normalizeBaseUrl(source.baseUrl)
        val hasGenreFilter = targetGenre.isNotBlank() && !targetGenre.equals("semua", true) && !targetGenre.equals("all", true)
        val genreSlug = targetGenre.trim().lowercase().replace(" ", "-")
        val genreLabel = if (hasGenreFilter) " ($targetGenre)" else ""
        return try {
            val uri = URI(cleanBase)
            val host = uri.host ?: return SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Format URL situs tidak valid.",
                success = false,
                endpointUrl = source.baseUrl,
                errorDetail = "Pastikan URL diawali https:// (contoh: https://contohsitus.org)."
            )
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            val diagnostics = mutableListOf<String>()
            var homeCode = 0
            var homeUrl = cleanBase
            var homeBlockedByCf = false

            val collected = linkedMapOf<String, FetchedManhwaDraft>()
            var scannedAnyComic = 0
            fun collectAll(items: List<FetchedManhwaDraft>) {
                val comics = items.filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                scannedAnyComic += comics.size
                comics
                    .filter { lightweightSearch || query.isBlank() || it.title.contains(query, ignoreCase = true) }
                    .filter { matchesTargetGenre(it, targetGenre) }
                    .forEach { d ->
                        if (collected.size < maxItemsPerSource) {
                            collected.putIfAbsent(d.normalizedKey, d)
                        }
                    }
            }

            // 1. HeanCMS / Comic REST API endpoints (adaptive wave pagination with polite pacing)
            val perPage = if (lightweightSearch) maxItemsPerSource.coerceIn(10, 18) else 30
            val maxApiPages = when {
                lightweightSearch -> 1
                hasGenreFilter -> 6
                else -> ((maxItemsPerSource + perPage - 1) / perPage).coerceIn(3, 6)
            }
            val apiBaseCandidates = listOf(
                if (!host.startsWith("api.")) "https://api.$host/query" else "",
                "$cleanBase/api/query"
            ).filter { it.isNotBlank() }

            var lastApiCode = 0
            var apiSucceeded = false
            var apiPagesFetched = 0
            var apiReachedEnd = false
            for (apiBase in apiBaseCandidates) {
                var gotFromBase = false
                for (offsetIdx in 0 until maxApiPages) {
                    val page = safeStartPage + offsetIdx
                    if (collected.size >= maxItemsPerSource) break
                    if (offsetIdx > 0) Thread.sleep(250L)
                    val url = "$apiBase?series_type=Comic&perPage=$perPage&page=$page${if (query.isNotBlank()) "&query_string=$enc" else ""}"
                    try {
                        val resp = executeGet(url, preferJson = true)
                        lastApiCode = resp.code
                        if (resp.code == 429) {
                            diagnostics.add("$apiBase: HTTP 429 (Rate limit)")
                            break
                        }
                        if (resp.code !in 200..299 || resp.body.isBlank()) {
                            val pathLabel = url.substringAfter(host).ifBlank { url }.take(34)
                            diagnostics.add("$pathLabel: HTTP ${resp.code}")
                            break
                        }
                        val trimmed = resp.body.trimStart()
                        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                            val drafts = extractJsonCatalog(trimmed, source, cleanBase)
                            if (drafts.isEmpty()) {
                                if (apiPagesFetched > 0 || safeStartPage > 1) apiReachedEnd = true
                                break
                            }
                            gotFromBase = true
                            apiSucceeded = true
                            apiPagesFetched++
                            homeUrl = resp.finalUrl
                            collectAll(drafts)
                            if (drafts.size < minOf(perPage, 15)) {
                                apiReachedEnd = true
                                break
                            }
                        } else {
                            break
                        }
                    } catch (e: Exception) {
                        val pathLabel = url.substringAfter(host).ifBlank { url }.take(30)
                        diagnostics.add("$pathLabel: ${e::class.java.simpleName}")
                        break
                    }
                }
                if (gotFromBase) break
            }

            if (collected.isNotEmpty()) {
                val nextPage = if (apiReachedEnd) 1 else safeStartPage + apiPagesFetched.coerceAtLeast(1)
                return SourceFetchResult(
                    source.id, source.name, collected.values.take(maxItemsPerSource),
                    "Ditemukan ${collected.size} manhwa$genreLabel dari ${source.name}.",
                    success = true, httpCode = if (lastApiCode > 0) lastApiCode else 200, endpointUrl = homeUrl,
                    startPage = safeStartPage, nextPageSuggestion = nextPage, reachedEnd = apiReachedEnd
                )
            }

            // If API responded cleanly with comics but none matched search/genre, don't stall on unrelated fallbacks
            if (lightweightSearch && apiSucceeded && scannedAnyComic > 0) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    "Tidak ada judul cocok di ${source.name}.",
                    success = true, httpCode = if (lastApiCode > 0) lastApiCode else 200, endpointUrl = homeUrl
                )
            }

            // 1b. Secondary JSON API endpoints
            val secondaryApiEndpoints = listOf(
                "$cleanBase/wp-json/wp/v2/wp-manga?per_page=${perPage.coerceAtMost(100)}&page=$safeStartPage${if (query.isNotBlank()) "&search=$enc" else ""}",
                "$cleanBase/api/comics?page=$safeStartPage${if (query.isNotBlank()) "&q=$enc" else ""}",
                "$cleanBase/api/series?page=$safeStartPage${if (query.isNotBlank()) "&q=$enc" else ""}"
            )
            for (url in secondaryApiEndpoints) {
                if (collected.size >= maxItemsPerSource) break
                try {
                    val resp = executeGet(url, preferJson = true)
                    lastApiCode = resp.code
                    if (resp.code !in 200..299 || resp.body.isBlank()) continue
                    val trimmed = resp.body.trimStart()
                    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                        val drafts = extractJsonCatalog(trimmed, source, cleanBase)
                        if (drafts.isNotEmpty()) {
                            collectAll(drafts)
                            homeUrl = resp.finalUrl
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (collected.isNotEmpty()) {
                return SourceFetchResult(
                    source.id, source.name, collected.values.take(maxItemsPerSource),
                    "Ditemukan ${collected.size} manhwa$genreLabel dari ${source.name}.",
                    success = true, httpCode = if (lastApiCode > 0) lastApiCode else 200, endpointUrl = homeUrl,
                    startPage = safeStartPage, nextPageSuggestion = safeStartPage + 1
                )
            }

            // 2. HTML listing pages (prioritize search or genre URLs when applicable)
            val htmlPages = when {
                lightweightSearch -> listOf(
                    "$cleanBase/search?q=$enc",
                    "$cleanBase/?s=$enc",
                    "$cleanBase/series?search=$enc"
                )
                hasGenreFilter -> listOfNotNull(
                    if (safeStartPage > 1) "$cleanBase/comics?genre=$genreSlug&page=$safeStartPage" else null,
                    if (safeStartPage > 1) "$cleanBase/series?genre=$genreSlug&page=$safeStartPage" else null,
                    "$cleanBase/comics?genre=$genreSlug",
                    "$cleanBase/series?genre=$genreSlug",
                    "$cleanBase/manga-genre/$genreSlug/",
                    "$cleanBase/series",
                    "$cleanBase/comics"
                )
                else -> listOfNotNull(
                    if (safeStartPage > 1) "$cleanBase/series?page=$safeStartPage" else null,
                    if (safeStartPage > 1) "$cleanBase/comics?page=$safeStartPage" else null,
                    cleanBase,
                    "$cleanBase/series",
                    "$cleanBase/comics"
                )
            }
            for (pageUrl in htmlPages) {
                if (collected.size >= maxItemsPerSource) break
                try {
                    val page = executeGet(pageUrl, preferJson = false)
                    if (homeCode == 0) {
                        homeCode = page.code
                        homeUrl = page.finalUrl
                    }
                    if (isCloudflareChallenge(page.code, page.body)) {
                        if (pageUrl == cleanBase || homeBlockedByCf.not()) homeBlockedByCf = true
                        diagnostics.add("${pageUrl.substringAfter(host).ifBlank { "/" }}: HTTP ${page.code} (Cloudflare)")
                        continue
                    }
                    if (page.code !in 200..299 || page.body.isBlank()) {
                        diagnostics.add("${pageUrl.substringAfter(host).ifBlank { "/" }}: HTTP ${page.code}")
                        continue
                    }
                    val trimmed = page.body.trimStart()
                    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                        collectAll(extractJsonCatalog(trimmed, source, cleanBase))
                    } else {
                        if (page.body.contains("__NEXT_DATA__")) {
                            collectAll(parseNextDataHtml(page.body, source, cleanBase))
                        }
                        collectAll(parseJsonLdCatalog(page.body, source, cleanBase))
                        collectAll(parseEscapedRscSeries(page.body, source, cleanBase))
                        collectAll(parseGenericHtmlCatalog(page.body, source, cleanBase))
                    }
                } catch (e: Exception) {
                    diagnostics.add("${pageUrl.substringAfter(host).ifBlank { "/" }}: ${formatExceptionDetail(e)}")
                }
            }

            if (collected.isNotEmpty()) {
                return SourceFetchResult(
                    source.id, source.name, collected.values.take(maxItemsPerSource),
                    "Ditemukan ${collected.size} manhwa$genreLabel dari ${source.name}.",
                    success = true, httpCode = if (homeCode > 0) homeCode else 200, endpointUrl = homeUrl
                )
            }

            if (hasGenreFilter && scannedAnyComic > 0) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    "Belum ada manhwa genre $targetGenre ditemukan di halaman awal ${source.name}.",
                    success = true, httpCode = if (lastApiCode > 0) lastApiCode else homeCode, endpointUrl = homeUrl
                )
            }

            // 3. RSS fallback (skip during quick title search)
            if (!lightweightSearch) {
                try {
                    val rssResp = executeGet("$cleanBase/feed", preferJson = false)
                    if (rssResp.code in 200..299 && rssResp.body.isNotBlank()) {
                        collectAll(parseRssFeed(rssResp.body, source, cleanBase))
                        if (collected.isNotEmpty()) {
                            return SourceFetchResult(
                                source.id, source.name, collected.values.take(maxItemsPerSource),
                                "Ditemukan ${collected.size} manhwa$genreLabel dari RSS ${source.name}.",
                                success = true, httpCode = rssResp.code, endpointUrl = rssResp.finalUrl
                            )
                        }
                    }
                } catch (_: Exception) {
                }
            }

            // 4. Headless WebView fallback when API & HTML yield nothing (e.g. JS-only/Cloudflare)
            if (collected.isEmpty() && webViewSnapshotProvider != null) {
                val webUrls = if (query.isNotBlank()) {
                    listOf("$cleanBase/series?search=$enc", "$cleanBase/search?q=$enc", "$cleanBase/series")
                } else {
                    listOf("$cleanBase/series", cleanBase)
                }.distinct()
                val (captured, sawCfInWebView) = captureCatalogViaWebView(
                    urlCandidates = webUrls,
                    source = source,
                    baseUrl = cleanBase,
                    query = query,
                    targetGenre = targetGenre,
                    lightweightSearch = lightweightSearch,
                    maxItemsPerSource = maxItemsPerSource
                )
                if (captured.isNotEmpty()) {
                    captured.forEach { d ->
                        if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                    }
                    return SourceFetchResult(
                        source.id, source.name, collected.values.take(maxItemsPerSource),
                        "Ditemukan ${collected.size} manhwa$genreLabel dari ${source.name}.",
                        success = true, httpCode = 200, endpointUrl = cleanBase
                    )
                } else if (sawCfInWebView) {
                    homeBlockedByCf = true
                }
            }

            val message = when {
                homeBlockedByCf ->
                    "Diblokir proteksi Cloudflare / anti-bot (HTTP $homeCode)."
                homeCode in 200..299 ->
                    "Tidak ada manhwa$genreLabel ditemukan di ${source.name}."
                homeCode == 404 -> "Halaman/API tidak ditemukan (HTTP 404)."
                homeCode > 0 -> "Situs mengembalikan HTTP $homeCode."
                else -> "Tidak dapat terhubung ke $host."
            }
            val detailSummary = diagnostics.take(3).joinToString(" · ")
            SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = message,
                success = false,
                httpCode = if (homeCode > 0) homeCode else lastApiCode,
                endpointUrl = homeUrl,
                errorDetail = detailSummary
            )
        } catch (e: Exception) {
            SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Gagal memuat ${source.name}.",
                success = false,
                endpointUrl = cleanBase.ifBlank { source.baseUrl },
                errorDetail = formatExceptionDetail(e)
            )
        }
    }

    private suspend fun fetchHeanCms(
        source: ManhwaSource,
        query: String,
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        lightweightSearch: Boolean = false,
        startPage: Int = 1
    ): SourceFetchResult {
        val safeStartPage = startPage.coerceAtLeast(1)
        val cleanBase = normalizeBaseUrl(source.baseUrl)
        val hasGenreFilter = targetGenre.isNotBlank() && !targetGenre.equals("semua", true) && !targetGenre.equals("all", true)
        val genreLabel = if (hasGenreFilter) " ($targetGenre)" else ""
        return try {
            val host = URI(cleanBase).host ?: return SourceFetchResult(
                source.id, source.name, emptyList(), "URL tidak valid.", false, endpointUrl = source.baseUrl
            )
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            val qSuffix = if (query.isNotBlank()) "&query_string=$enc" else ""
            val collected = linkedMapOf<String, FetchedManhwaDraft>()
            val diagnostics = mutableListOf<String>()
            var lastCode = 0
            var lastUrl = cleanBase
            var cfCode = 0
            var cfUrl = ""
            val isValir = source.id.equals("src_valirscan", true) || host.contains("valirscans", true)
            val perPage = when {
                isValir && lightweightSearch -> maxItemsPerSource.coerceIn(24, 40)
                lightweightSearch -> maxItemsPerSource.coerceIn(15, 24)
                else -> 30
            }
            val maxPages = when {
                lightweightSearch -> 1
                hasGenreFilter -> 6
                else -> ((maxItemsPerSource + perPage - 1) / perPage).coerceIn(2, 4)
            }

            // Dedicated HeanCMS JSON API endpoints (Luacomic, Valirscan) — NO generic HTML guessing.
            // Valirscan also tries Iken/Next JSON API endpoints (/api/posts, api.<host>/api/query) if /query fails.
            val baseApiCandidates = buildList {
                add(if (host.startsWith("api.")) "$cleanBase/query" else "https://api.$host/query")
                add("$cleanBase/api/query")
                if (isValir) {
                    if (!host.startsWith("api.")) add("https://api.$host/api/posts")
                    add("$cleanBase/api/posts")
                    if (!host.startsWith("api.")) add("https://api.$host/api/query")
                }
            }.distinct()

            var apiRespondedCleanly = false
            var pagesFetched = 0
            var reachedEnd = false
            var totalRejectedJunk = 0
            for (apiBase in baseApiCandidates) {
                var gotAnyFromThisApi = false
                val shortLabel = apiBase.removePrefix("https://").removePrefix("http://").take(38)
                for (offsetIdx in 0 until maxPages) {
                    val page = safeStartPage + offsetIdx
                    if (collected.size >= maxItemsPerSource) break
                    if (offsetIdx > 0) Thread.sleep(400L) // Conservative pacing to avoid Cloudflare burst limits
                    val url = when {
                        apiBase.endsWith("/posts") -> {
                            val qParam = if (query.isNotBlank()) "&searchTerm=$enc" else ""
                            "$apiBase?page=$page&perPage=$perPage&isNovel=false$qParam"
                        }
                        isValir -> {
                            val qParam = if (query.isNotBlank()) "&query_string=$enc&searchTerm=$enc" else ""
                            "$apiBase?series_type=Comic&isNovel=false&perPage=$perPage&page=$page&order=desc&orderBy=latest$qParam"
                        }
                        else -> {
                            "$apiBase?series_type=Comic&perPage=$perPage&page=$page&order=desc&orderBy=latest$qSuffix"
                        }
                    }
                    try {
                        val resp = executeGet(url, preferJson = true, referer = cleanBase)
                        lastCode = resp.code
                        lastUrl = resp.finalUrl
                        if (isCloudflareChallenge(resp.code, resp.body)) {
                            if (cfCode == 0) {
                                cfCode = resp.code
                                cfUrl = resp.finalUrl
                            }
                            diagnostics.add("$shortLabel: HTTP ${resp.code} (CF)")
                            break
                        }
                        if (resp.code == 429) {
                            diagnostics.add("$shortLabel: HTTP 429 (Rate limit)")
                            break
                        }
                        val trimmed = resp.body.trimStart()
                        if (resp.code in 200..299 && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
                            val rawDrafts = extractJsonCatalog(trimmed, source, cleanBase)
                                .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                            val (drafts, rejectedNow) = applySeriesQualityGate(rawDrafts)
                            totalRejectedJunk += rejectedNow
                            if (drafts.isEmpty()) {
                                if (page == safeStartPage && safeStartPage == 1) {
                                    diagnostics.add(
                                        if (rejectedNow > 0) "$shortLabel: $rejectedNow item sampah/tanpa cover ditolak"
                                        else "$shortLabel: 0 item"
                                    )
                                } else {
                                    reachedEnd = true
                                }
                                break
                            }
                            val queryTokens = if (lightweightSearch && query.isNotBlank()) {
                                TitleMatchHelper.extractDistinctiveWords(query)
                            } else {
                                emptyList()
                            }
                            val hasQueryRelevantHit = queryTokens.isEmpty() || drafts.any { d ->
                                val hay = "${d.title} ${d.altTitles.joinToString(" ")} ${d.synopsis}".lowercase()
                                queryTokens.any { tok -> hay.contains(tok) }
                            }
                            if (!hasQueryRelevantHit) {
                                diagnostics.add("$shortLabel: hasil tidak relevan dengan \"$query\"")
                                break
                            }
                            apiRespondedCleanly = true
                            gotAnyFromThisApi = true
                            pagesFetched++
                            val itemsToCollect = if (lightweightSearch && queryTokens.isNotEmpty()) {
                                drafts.filter { d ->
                                    val hay = "${d.title} ${d.altTitles.joinToString(" ")} ${d.synopsis}".lowercase()
                                    queryTokens.any { tok -> hay.contains(tok) }
                                }
                            } else {
                                drafts
                            }
                            itemsToCollect
                                .filter { d ->
                                    lightweightSearch || query.isBlank() ||
                                        d.title.contains(query, ignoreCase = true) ||
                                        d.altTitles.any { it.contains(query, ignoreCase = true) }
                                }
                                .filter { matchesTargetGenre(it, targetGenre) }
                                .forEach { d ->
                                    if (collected.size < maxItemsPerSource) {
                                        collected.putIfAbsent(d.normalizedKey, d)
                                    }
                                }
                            if (rawDrafts.size < minOf(perPage, 15)) {
                                reachedEnd = true
                                break
                            }
                        } else {
                            diagnostics.add("$shortLabel: HTTP ${resp.code}")
                            break
                        }
                    } catch (e: Exception) {
                        diagnostics.add("$shortLabel: ${e::class.java.simpleName}")
                        break
                    }
                }
                if (gotAnyFromThisApi || collected.isNotEmpty()) break
                if (cfCode > 0 || lastCode == 429) break
            }
            // Fallback A: If HeanCMS JSON endpoints failed or ignored search (e.g. Valirscan HTTP 404), parse web search/catalog HTML
            if (collected.isEmpty() && cfCode == 0 && lastCode != 429) {
                val htmlUrls = if (query.isNotBlank()) {
                    listOf(
                        "$cleanBase/series?search=$enc",
                        "$cleanBase/series?name=$enc",
                        "$cleanBase/series?q=$enc",
                        "$cleanBase/search?q=$enc",
                        "$cleanBase/?s=$enc",
                        "$cleanBase/browse?search=$enc",
                        "$cleanBase/series",
                        cleanBase
                    )
                } else {
                    listOf(
                        "$cleanBase/series?page=$safeStartPage",
                        "$cleanBase/series",
                        "$cleanBase/comics",
                        "$cleanBase/manga",
                        cleanBase
                    )
                }.distinct()
                for (htmlUrl in htmlUrls) {
                    if (collected.size >= maxItemsPerSource) break
                    try {
                        val resp = executeGet(htmlUrl, preferJson = false, referer = cleanBase)
                        if (isCloudflareChallenge(resp.code, resp.body)) {
                            cfCode = resp.code
                            cfUrl = resp.finalUrl
                            diagnostics.add("${htmlUrl.removePrefix(cleanBase).ifBlank { "/" }}: HTTP ${resp.code} (CF)")
                            break
                        }
                        if (resp.code in 200..299 && resp.body.isNotBlank()) {
                            val (drafts, rejectedNow) = extractDraftsFromHtmlPayload(resp.body, source, cleanBase)
                            totalRejectedJunk += rejectedNow
                            val filtered = filterCatalogDrafts(
                                drafts = drafts,
                                query = query,
                                targetGenre = targetGenre,
                                lightweightSearch = lightweightSearch
                            )
                            filtered.forEach { d ->
                                if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                            }
                            if (collected.isNotEmpty()) {
                                lastCode = resp.code
                                lastUrl = resp.finalUrl
                                pagesFetched = 1
                                reachedEnd = true
                                break
                            }
                        } else if (resp.code != 404) {
                            diagnostics.add("${htmlUrl.removePrefix(cleanBase).ifBlank { "/" }}: HTTP ${resp.code}")
                        }
                    } catch (e: Exception) {
                        diagnostics.add("html: ${e::class.java.simpleName}")
                    }
                }
            }

            // Fallback B: On-device Background WebView Interceptor (intercepts SPA JSON & rendered DOM)
            if (collected.isEmpty() && lastCode != 429 && webViewSnapshotProvider != null) {
                val webCandidates = if (query.isNotBlank()) {
                    listOf("$cleanBase/series?search=$enc", "$cleanBase/search?q=$enc", "$cleanBase/series", cleanBase)
                } else {
                    listOf("$cleanBase/series", cleanBase)
                }.distinct()
                val (captured, sawCfInWebView) = captureCatalogViaWebView(
                    urlCandidates = webCandidates,
                    source = source,
                    baseUrl = cleanBase,
                    query = query,
                    targetGenre = targetGenre,
                    lightweightSearch = lightweightSearch,
                    maxItemsPerSource = maxItemsPerSource
                )
                if (captured.isNotEmpty()) {
                    captured.forEach { d ->
                        if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                    }
                    cfCode = 0
                    lastCode = 200
                    lastUrl = cleanBase
                    pagesFetched = 1
                    reachedEnd = true
                } else if (sawCfInWebView && cfCode == 0) {
                    cfCode = 403
                    cfUrl = cleanBase
                }
            }

            if (collected.isNotEmpty()) {
                val nextPage = if (reachedEnd) 1 else safeStartPage + pagesFetched.coerceAtLeast(1)
                return SourceFetchResult(
                    source.id, source.name, collected.values.take(maxItemsPerSource),
                    withRejectedSuffix("Berhasil: ${collected.size} komik$genreLabel.", totalRejectedJunk),
                    success = true, httpCode = if (lastCode > 0) lastCode else 200, endpointUrl = lastUrl,
                    startPage = safeStartPage, nextPageSuggestion = nextPage, reachedEnd = reachedEnd,
                    rejectedJunkCount = totalRejectedJunk
                )
            }
            if (apiRespondedCleanly) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    withRejectedSuffix(
                        if (hasGenreFilter) "Tidak ada komik genre $targetGenre." else "Tidak ada hasil cocok.",
                        totalRejectedJunk
                    ),
                    success = true, httpCode = if (lastCode > 0) lastCode else 200, endpointUrl = lastUrl,
                    startPage = safeStartPage, nextPageSuggestion = 1, reachedEnd = true,
                    rejectedJunkCount = totalRejectedJunk
                )
            }
            val finalCode = if (cfCode > 0) cfCode else lastCode
            val finalUrl = if (cfCode > 0 && cfUrl.isNotBlank()) cfUrl else lastUrl
            val msg = when {
                cfCode > 0 -> "Perlu verifikasi WebView / Cloudflare (HTTP $cfCode)"
                finalCode == 429 -> "Rate limit (HTTP 429) — coba beberapa saat lagi"
                finalCode == 404 -> "Jalur API & halaman katalog ${source.name} tidak tersedia (HTTP 404)"
                finalCode > 0 -> "HTTP $finalCode dari ${source.name}"
                else -> "Tidak dapat terhubung ke ${source.name}"
            }
            SourceFetchResult(
                source.id, source.name, emptyList(),
                withRejectedSuffix(msg, totalRejectedJunk),
                success = false,
                httpCode = finalCode,
                endpointUrl = finalUrl,
                errorDetail = diagnostics.take(5).joinToString(" · "),
                rejectedJunkCount = totalRejectedJunk
            )
        } catch (e: Exception) {
            SourceFetchResult(
                source.id, source.name, emptyList(),
                if (e is SocketTimeoutException) "Timeout" else "Gagal memuat ${source.name}",
                success = false, endpointUrl = cleanBase, errorDetail = formatExceptionDetail(e)
            )
        }
    }

    /**
     * Dedicated Iken CMS adapter (Nyxscan, Vortexscan).
     * Queries /api/posts (preferred) and /api/query with isNovel=false, strictly filtering out novels.
     */
    private suspend fun fetchIkenCms(
        source: ManhwaSource,
        query: String,
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        lightweightSearch: Boolean = false,
        startPage: Int = 1
    ): SourceFetchResult {
        val safeStartPage = startPage.coerceAtLeast(1)
        val cleanBase = normalizeBaseUrl(source.baseUrl)
        val hasGenreFilter = targetGenre.isNotBlank() && !targetGenre.equals("semua", true) && !targetGenre.equals("all", true)
        val genreLabel = if (hasGenreFilter) " ($targetGenre)" else ""
        return try {
            val host = URI(cleanBase).host ?: return SourceFetchResult(
                source.id, source.name, emptyList(), "URL tidak valid.", false, endpointUrl = source.baseUrl
            )
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            val perPage = if (lightweightSearch) maxItemsPerSource.coerceIn(10, 18) else 30
            val maxPages = when {
                lightweightSearch -> 1
                hasGenreFilter -> 6
                else -> ((maxItemsPerSource + perPage - 1) / perPage).coerceIn(2, 4)
            }
            val collected = linkedMapOf<String, FetchedManhwaDraft>()
            val diagnostics = mutableListOf<String>()
            var lastCode = 0
            var lastUrl = cleanBase
            var cfCode = 0
            var cfUrl = ""
            var apiRespondedCleanly = false
            var pagesFetched = 0
            var reachedEnd = false
            var totalRejectedJunk = 0

            // Dedicated per-site IkenCMS JSON API order (same-origin /api/posts first avoids api.* Cloudflare 403 on Vortexscan!).
            val isVortex = source.id.equals("src_vortexscan", true) || host.contains("vortexscans", true)
            val endpoints = if (isVortex) {
                listOf(
                    "$cleanBase/api/posts",
                    "$cleanBase/api/query",
                    if (!host.startsWith("api.")) "https://api.$host/api/posts" else ""
                )
            } else {
                listOf(
                    "$cleanBase/api/posts",
                    "$cleanBase/api/query",
                    if (!host.startsWith("api.")) "https://api.$host/api/posts" else ""
                )
            }.filter { it.isNotBlank() }.distinct()

            for (ep in endpoints) {
                var gotFromEp = false
                val shortLabel = ep.removePrefix("https://").removePrefix("http://").take(38)
                for (offsetIdx in 0 until maxPages) {
                    val page = safeStartPage + offsetIdx
                    if (collected.size >= maxItemsPerSource) break
                    if (offsetIdx > 0) Thread.sleep(400L) // Conservative pacing to avoid Cloudflare burst limits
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
                        val resp = executeGet(url, preferJson = true, referer = cleanBase)
                        lastCode = resp.code
                        lastUrl = resp.finalUrl
                        if (isCloudflareChallenge(resp.code, resp.body)) {
                            if (cfCode == 0) {
                                cfCode = resp.code
                                cfUrl = resp.finalUrl
                            }
                            diagnostics.add("$shortLabel: HTTP ${resp.code} (CF)")
                            break
                        }
                        if (resp.code == 429) {
                            diagnostics.add("$shortLabel: HTTP 429 (Rate limit)")
                            break
                        }
                        val trimmed = resp.body.trimStart()
                        if (resp.code in 200..299 && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
                            val rawDrafts = extractJsonCatalog(trimmed, source, cleanBase)
                                .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                            val (drafts, rejectedNow) = applySeriesQualityGate(rawDrafts)
                            totalRejectedJunk += rejectedNow
                            if (drafts.isEmpty()) {
                                if (page == safeStartPage && safeStartPage == 1) {
                                    diagnostics.add(
                                        if (rejectedNow > 0) "$shortLabel: $rejectedNow item sampah/tanpa cover ditolak"
                                        else "$shortLabel: 0 item"
                                    )
                                } else {
                                    reachedEnd = true
                                }
                                break
                            }
                            val queryTokens = if (lightweightSearch && query.isNotBlank()) {
                                TitleMatchHelper.extractDistinctiveWords(query)
                            } else {
                                emptyList()
                            }
                            val hasQueryRelevantHit = queryTokens.isEmpty() || drafts.any { d ->
                                val hay = "${d.title} ${d.altTitles.joinToString(" ")} ${d.synopsis}".lowercase()
                                queryTokens.any { tok -> hay.contains(tok) }
                            }
                            if (!hasQueryRelevantHit) {
                                diagnostics.add("$shortLabel: hasil tidak relevan dengan \"$query\"")
                                break
                            }
                            apiRespondedCleanly = true
                            gotFromEp = true
                            pagesFetched++
                            val itemsToCollect = if (lightweightSearch && queryTokens.isNotEmpty()) {
                                drafts.filter { d ->
                                    val hay = "${d.title} ${d.altTitles.joinToString(" ")} ${d.synopsis}".lowercase()
                                    queryTokens.any { tok -> hay.contains(tok) }
                                }
                            } else {
                                drafts
                            }
                            itemsToCollect
                                .filter { d ->
                                    lightweightSearch || query.isBlank() ||
                                        d.title.contains(query, ignoreCase = true) ||
                                        d.altTitles.any { it.contains(query, ignoreCase = true) }
                                }
                                .filter { matchesTargetGenre(it, targetGenre) }
                                .forEach { d ->
                                    if (collected.size < maxItemsPerSource) {
                                        collected.putIfAbsent(d.normalizedKey, d)
                                    }
                                }
                            if (rawDrafts.size < minOf(perPage, 15)) {
                                reachedEnd = true
                                break
                            }
                        } else {
                            diagnostics.add("$shortLabel: HTTP ${resp.code}")
                            break
                        }
                    } catch (e: Exception) {
                        diagnostics.add("$shortLabel: ${e::class.java.simpleName}")
                        break
                    }
                }
                if (gotFromEp || collected.isNotEmpty()) break
                if (cfCode > 0 || lastCode == 429) break
            }

            // Fallback A: HTML search / catalog pages when IkenCMS API fails or returns no match
            if (collected.isEmpty() && cfCode == 0 && lastCode != 429) {
                val htmlUrls = if (query.isNotBlank()) {
                    listOf(
                        "$cleanBase/series?search=$enc",
                        "$cleanBase/series?q=$enc",
                        "$cleanBase/search?q=$enc",
                        "$cleanBase/?s=$enc",
                        "$cleanBase/series"
                    )
                } else {
                    listOf(
                        "$cleanBase/series?page=$safeStartPage",
                        "$cleanBase/series",
                        cleanBase
                    )
                }.distinct()
                for (htmlUrl in htmlUrls) {
                    if (collected.size >= maxItemsPerSource) break
                    try {
                        val resp = executeGet(htmlUrl, preferJson = false, referer = cleanBase)
                        if (isCloudflareChallenge(resp.code, resp.body)) {
                            cfCode = resp.code
                            cfUrl = resp.finalUrl
                            diagnostics.add("${htmlUrl.removePrefix(cleanBase).ifBlank { "/" }}: HTTP ${resp.code} (CF)")
                            break
                        }
                        if (resp.code in 200..299 && resp.body.isNotBlank()) {
                            val (drafts, rejectedNow) = extractDraftsFromHtmlPayload(resp.body, source, cleanBase)
                            totalRejectedJunk += rejectedNow
                            val filtered = filterCatalogDrafts(
                                drafts = drafts,
                                query = query,
                                targetGenre = targetGenre,
                                lightweightSearch = lightweightSearch
                            )
                            filtered.forEach { d ->
                                if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                            }
                            if (collected.isNotEmpty()) {
                                lastCode = resp.code
                                lastUrl = resp.finalUrl
                                pagesFetched = 1
                                reachedEnd = true
                                break
                            }
                        } else if (resp.code != 404) {
                            diagnostics.add("${htmlUrl.removePrefix(cleanBase).ifBlank { "/" }}: HTTP ${resp.code}")
                        }
                    } catch (e: Exception) {
                        diagnostics.add("html: ${e::class.java.simpleName}")
                    }
                }
            }

            // Fallback B: Background WebView Interceptor when API & HTML fail or render via client JS
            if (collected.isEmpty() && lastCode != 429 && webViewSnapshotProvider != null) {
                val webCandidates = if (query.isNotBlank()) {
                    listOf("$cleanBase/series?search=$enc", "$cleanBase/search?q=$enc", "$cleanBase/series", cleanBase)
                } else {
                    listOf("$cleanBase/series", cleanBase)
                }.distinct()
                val (captured, sawCfInWebView) = captureCatalogViaWebView(
                    urlCandidates = webCandidates,
                    source = source,
                    baseUrl = cleanBase,
                    query = query,
                    targetGenre = targetGenre,
                    lightweightSearch = lightweightSearch,
                    maxItemsPerSource = maxItemsPerSource
                )
                if (captured.isNotEmpty()) {
                    captured.forEach { d ->
                        if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                    }
                    cfCode = 0
                    lastCode = 200
                    lastUrl = cleanBase
                    pagesFetched = 1
                    reachedEnd = true
                } else if (sawCfInWebView && cfCode == 0) {
                    cfCode = 403
                    cfUrl = cleanBase
                }
            }

            if (collected.isNotEmpty()) {
                val nextPage = if (reachedEnd) 1 else safeStartPage + pagesFetched.coerceAtLeast(1)
                return SourceFetchResult(
                    source.id, source.name, collected.values.take(maxItemsPerSource),
                    withRejectedSuffix("Berhasil: ${collected.size} komik$genreLabel.", totalRejectedJunk),
                    success = true, httpCode = if (lastCode > 0) lastCode else 200, endpointUrl = lastUrl,
                    startPage = safeStartPage, nextPageSuggestion = nextPage, reachedEnd = reachedEnd,
                    rejectedJunkCount = totalRejectedJunk
                )
            }
            if (apiRespondedCleanly) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    withRejectedSuffix(
                        if (hasGenreFilter) "Tidak ada komik genre $targetGenre." else "Tidak ada hasil cocok.",
                        totalRejectedJunk
                    ),
                    success = true, httpCode = if (lastCode > 0) lastCode else 200, endpointUrl = lastUrl,
                    startPage = safeStartPage, nextPageSuggestion = 1, reachedEnd = true,
                    rejectedJunkCount = totalRejectedJunk
                )
            }
            val finalCode = if (cfCode > 0) cfCode else lastCode
            val finalUrl = if (cfCode > 0 && cfUrl.isNotBlank()) cfUrl else lastUrl
            val msg = when {
                cfCode > 0 -> "Perlu VPN/Cloudflare (HTTP $cfCode)"
                finalCode == 429 -> "Rate limit (HTTP 429) — coba beberapa saat lagi"
                finalCode == 404 -> "Endpoint IkenCMS API tidak ditemukan (HTTP 404)"
                finalCode > 0 -> "HTTP $finalCode dari API ${source.name}"
                else -> "Tidak dapat terhubung ke API ${source.name}"
            }
            SourceFetchResult(
                source.id, source.name, emptyList(),
                withRejectedSuffix(msg, totalRejectedJunk),
                success = false,
                httpCode = finalCode,
                endpointUrl = finalUrl,
                errorDetail = diagnostics.take(5).joinToString(" · "),
                rejectedJunkCount = totalRejectedJunk
            )
        } catch (e: Exception) {
            SourceFetchResult(
                source.id, source.name, emptyList(),
                if (e is SocketTimeoutException) "Timeout" else "Gagal memuat ${source.name}",
                success = false, endpointUrl = cleanBase, errorDetail = formatExceptionDetail(e)
            )
        }
    }

    /**
     * Dedicated Asurascan Next.js App Router adapter.
     * Fast-skips immediately on Cloudflare 403/503; parses contextual __next_f chunks and HTML cards.
     */
    private suspend fun fetchAsuraNext(
        source: ManhwaSource,
        query: String,
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        lightweightSearch: Boolean = false,
        startPage: Int = 1
    ): SourceFetchResult {
        val safeStartPage = startPage.coerceAtLeast(1)
        val primaryBase = normalizeBaseUrl(source.baseUrl).ifBlank { "https://asurascans.com" }
        val baseCandidates = buildList {
            add(primaryBase)
            if (primaryBase.contains("asurascans.com", ignoreCase = true)) {
                add("https://asuracomic.net")
            } else if (primaryBase.contains("asuracomic.net", ignoreCase = true)) {
                add("https://asurascans.com")
            }
        }.distinct()
        val hasGenreFilter = targetGenre.isNotBlank() && !targetGenre.equals("semua", true) && !targetGenre.equals("all", true)
        val genreLabel = if (hasGenreFilter) " ($targetGenre)" else ""
        return try {
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            val maxPages = if (lightweightSearch) 1 else if (hasGenreFilter) 5 else ((maxItemsPerSource + 24) / 25).coerceIn(2, 4)
            val collected = linkedMapOf<String, FetchedManhwaDraft>()
            val diagnostics = mutableListOf<String>()
            var lastCode = 0
            var lastUrl = primaryBase
            var pagesFetched = 0
            var reachedEnd = false
            var totalRejectedJunk = 0
            var sawCloudflare = false
            var sawRateLimit = false

            // 0. Probe Asurascan's official Cloudflare-free JSON API first (returns real synopsis, chapters, ratings & covers)
            run {
                val apiBase = "https://asurascans.com"
                val apiPerPage = if (lightweightSearch) maxItemsPerSource.coerceIn(10, 20) else 30
                var apiWorked = false
                for (offsetIdx in 0 until maxPages) {
                    val page = safeStartPage + offsetIdx
                    if (collected.size >= maxItemsPerSource) break
                    if (offsetIdx > 0) Thread.sleep(250L)
                    val apiUrl = if (query.isNotBlank()) {
                        "$apiBase/api/series?page=$page&limit=$apiPerPage&search=$enc"
                    } else {
                        "$apiBase/api/series?page=$page&limit=$apiPerPage"
                    }
                    val apiResp = runCatching { executeGet(apiUrl, preferJson = true, referer = apiBase) }.getOrNull() ?: break
                    val trimmed = apiResp.body.trimStart()
                    if (apiResp.code !in 200..299 || !trimmed.startsWith("{")) {
                        diagnostics.add("asurascans.com/api/series: HTTP ${apiResp.code}")
                        break
                    }
                    val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: break
                    val dataArr = root.optJSONArray("data") ?: break
                    if (dataArr.length() == 0) {
                        reachedEnd = true
                        break
                    }
                    val rawDrafts = mutableListOf<FetchedManhwaDraft>()
                    for (i in 0 until dataArr.length()) {
                        val obj = dataArr.optJSONObject(i) ?: continue
                        val slug = cleanAsuraSlug(optCleanString(obj, "slug"))
                        val title = optCleanString(obj, "title")
                        if (slug.isBlank() || title.isBlank()) continue
                        val coverUrl = resolveMediaCoverUrl(optCleanString(obj, "cover_url").ifBlank { optCleanString(obj, "cover") }, apiBase)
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
                        val seriesUrl = "$apiBase/comics/$slug"
                        if (isNovelEntry(title, seriesUrl, tags, seriesType, extraContext = desc)) continue
                        val chapCount = obj.optLong("chapter_count", obj.optLong("chapterCount", 0L)).coerceAtLeast(0L)
                        val status = when (optCleanString(obj, "status").lowercase()) {
                            "ongoing" -> ManhwaStatus.ONGOING
                            "completed" -> ManhwaStatus.COMPLETED
                            "hiatus" -> ManhwaStatus.HIATUS
                            else -> ManhwaStatus.UNKNOWN
                        }
                        val updatedMs = parseIsoTimestamp(
                            optCleanString(obj, "updated_at").ifBlank { optCleanString(obj, "latest_chapter_at") }
                        ).takeIf { it > 0L } ?: System.currentTimeMillis()
                        val latestLabel = if (chapCount > 0L) "Bab $chapCount" else ""
                        rawDrafts.add(
                            FetchedManhwaDraft(
                                externalId = slug,
                                title = title,
                                normalizedKey = normalizeTitleKey(title),
                                synopsis = desc,
                                coverUrl = coverUrl,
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
                    val filtered = cleanSeries
                        .filter { lightweightSearch || query.isBlank() || it.title.contains(query, ignoreCase = true) }
                        .filter { matchesTargetGenre(it, targetGenre) }
                    if (cleanSeries.isNotEmpty()) {
                        apiWorked = true
                        pagesFetched++
                        lastCode = apiResp.code
                        lastUrl = apiResp.finalUrl
                        filtered.forEach { d ->
                            if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                        }
                    }
                    if (dataArr.length() < apiPerPage) {
                        reachedEnd = true
                        break
                    }
                }
                if (apiWorked && collected.isNotEmpty()) {
                    val out = collected.values.toList()
                    val junkSuffix = if (totalRejectedJunk > 0) " · $totalRejectedJunk item sampah/tanpa cover ditolak." else ""
                    return SourceFetchResult(
                        sourceId = source.id,
                        sourceName = source.name,
                        items = out,
                        statusMessage = "Berhasil: ${out.size} komik$genreLabel (API).$junkSuffix",
                        success = true,
                        httpCode = lastCode,
                        endpointUrl = lastUrl,
                        startPage = safeStartPage,
                        nextPageSuggestion = if (reachedEnd) safeStartPage else safeStartPage + pagesFetched.coerceAtLeast(1),
                        reachedEnd = reachedEnd,
                        rejectedJunkCount = totalRejectedJunk
                    )
                }
            }

            for (cleanBase in baseCandidates) {
                var baseSucceeded = false
                for (offsetIdx in 0 until maxPages) {
                    val page = safeStartPage + offsetIdx
                    if (collected.size >= maxItemsPerSource) break
                    if (offsetIdx > 0) Thread.sleep(400L) // Conservative pacing to avoid Cloudflare burst limits
                    val pageUrl = when {
                        query.isNotBlank() -> "$cleanBase/series?page=$page&name=$enc"
                        else -> "$cleanBase/series?page=$page&order=update"
                    }
                    val resp = try {
                        executeGet(pageUrl, preferJson = false, referer = cleanBase)
                    } catch (e: Exception) {
                        diagnostics.add("${cleanBase.removePrefix("https://")}: ${e::class.java.simpleName}")
                        break
                    }
                    lastCode = resp.code
                    lastUrl = resp.finalUrl
                    if (isCloudflareChallenge(resp.code, resp.body)) {
                        sawCloudflare = true
                        diagnostics.add("${cleanBase.removePrefix("https://")}: HTTP ${resp.code} (CF)")
                        break
                    }
                    if (resp.code == 429) {
                        sawRateLimit = true
                        diagnostics.add("${cleanBase.removePrefix("https://")}: HTTP 429 (Rate limit)")
                        break
                    }
                    if (resp.code !in 200..299 || resp.body.isBlank()) {
                        diagnostics.add("${cleanBase.removePrefix("https://")}: HTTP ${resp.code}")
                        if (collected.isNotEmpty()) {
                            reachedEnd = resp.code == 404
                        }
                        break
                    }
                    val rawParsed = buildList {
                        if (resp.body.contains("__NEXT_DATA__")) addAll(parseNextDataHtml(resp.body, source, cleanBase))
                        addAll(parseEscapedRscSeries(resp.body, source, cleanBase))
                        addAll(parseGenericHtmlCatalog(resp.body, source, cleanBase))
                    }
                        .distinctBy { it.normalizedKey }
                        .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                    val (cleanSeries, rejectedNow) = applySeriesQualityGate(rawParsed)
                    totalRejectedJunk += rejectedNow
                    val parsed = cleanSeries
                        .filter { lightweightSearch || query.isBlank() || it.title.contains(query, ignoreCase = true) }
                        .filter { matchesTargetGenre(it, targetGenre) }

                    val before = collected.size
                    parsed.forEach { d ->
                        if (collected.size < maxItemsPerSource) {
                            collected.putIfAbsent(d.normalizedKey, d)
                        }
                    }
                    if (cleanSeries.isNotEmpty()) baseSucceeded = true
                    if (parsed.isEmpty() || collected.size == before) {
                        if (rejectedNow > 0 && cleanSeries.isEmpty()) {
                            diagnostics.add("${cleanBase.removePrefix("https://")}: $rejectedNow item sampah/chapter ditolak")
                        }
                        reachedEnd = cleanSeries.isNotEmpty()
                        break
                    }
                    pagesFetched++
                }
                if (collected.isNotEmpty() || baseSucceeded || sawCloudflare || sawRateLimit) break
            }

            // Background WebView Interceptor fallback when HTTP hits Cloudflare/JS shell
            if (collected.isEmpty() && !sawRateLimit && webViewSnapshotProvider != null) {
                val webUrls = baseCandidates.take(2).map { base ->
                    if (query.isNotBlank()) "$base/series?page=$safeStartPage&name=$enc"
                    else "$base/series?page=$safeStartPage&order=update"
                }
                val (captured, sawCfInWebView) = captureCatalogViaWebView(
                    urlCandidates = webUrls,
                    source = source,
                    baseUrl = primaryBase,
                    query = query,
                    targetGenre = targetGenre,
                    lightweightSearch = lightweightSearch,
                    maxItemsPerSource = maxItemsPerSource
                )
                if (captured.isNotEmpty()) {
                    captured.forEach { d ->
                        if (collected.size < maxItemsPerSource) collected.putIfAbsent(d.normalizedKey, d)
                    }
                    sawCloudflare = false
                    lastCode = 200
                    pagesFetched = 1
                } else if (sawCfInWebView) {
                    sawCloudflare = true
                }
            }

            if (collected.isNotEmpty()) {
                val nextPage = if (reachedEnd) 1 else safeStartPage + pagesFetched.coerceAtLeast(1)
                return SourceFetchResult(
                    source.id, source.name, collected.values.take(maxItemsPerSource),
                    withRejectedSuffix("Berhasil: ${collected.size} komik$genreLabel.", totalRejectedJunk),
                    success = true, httpCode = if (lastCode > 0) lastCode else 200, endpointUrl = lastUrl,
                    startPage = safeStartPage, nextPageSuggestion = nextPage, reachedEnd = reachedEnd,
                    rejectedJunkCount = totalRejectedJunk
                )
            }
            if (sawCloudflare) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    withRejectedSuffix("Perlu VPN/Cloudflare (HTTP $lastCode)", totalRejectedJunk),
                    success = false, httpCode = lastCode, endpointUrl = lastUrl,
                    errorDetail = diagnostics.take(4).joinToString(" · "),
                    startPage = safeStartPage, nextPageSuggestion = safeStartPage,
                    rejectedJunkCount = totalRejectedJunk
                )
            }
            if (sawRateLimit) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    withRejectedSuffix("Rate limit (HTTP 429) — coba beberapa saat lagi", totalRejectedJunk),
                    success = false, httpCode = 429, endpointUrl = lastUrl,
                    errorDetail = diagnostics.take(4).joinToString(" · "),
                    startPage = safeStartPage, nextPageSuggestion = safeStartPage,
                    rejectedJunkCount = totalRejectedJunk
                )
            }
            if (lastCode !in 200..299 && lastCode != 0) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    withRejectedSuffix("HTTP $lastCode dari Asurascan", totalRejectedJunk),
                    success = false, httpCode = lastCode, endpointUrl = lastUrl,
                    errorDetail = diagnostics.take(4).joinToString(" · "),
                    startPage = safeStartPage, nextPageSuggestion = safeStartPage,
                    rejectedJunkCount = totalRejectedJunk
                )
            }
            SourceFetchResult(
                source.id, source.name, emptyList(),
                withRejectedSuffix(
                    if (hasGenreFilter) "Tidak ada komik genre $targetGenre di Asurascan." else "Tidak ada seri valid ditemukan di Asurascan.",
                    totalRejectedJunk
                ),
                success = totalRejectedJunk == 0 && lastCode in 200..299,
                httpCode = lastCode,
                endpointUrl = lastUrl,
                errorDetail = diagnostics.take(4).joinToString(" · "),
                startPage = safeStartPage,
                nextPageSuggestion = 1,
                reachedEnd = true,
                rejectedJunkCount = totalRejectedJunk
            )
        } catch (e: Exception) {
            SourceFetchResult(
                source.id, source.name, emptyList(),
                if (e is SocketTimeoutException) "Timeout" else "Gagal memuat Asurascan",
                success = false, endpointUrl = primaryBase, errorDetail = formatExceptionDetail(e)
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
                                                author = "",
                                                status = ManhwaStatus.ONGOING,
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
                """"(?:title|postTitle|name)"\s*:\s*"([^"]{2,120})"[^{}]{0,340}?"(?:series_slug|slug)"\s*:\s*"([a-z0-9\-_]{2,120})"""",
                RegexOption.IGNORE_CASE
            )
            val novelChunkRx = Regex(
                """"(?:isNovel|is_novel)"\s*:\s*true|"(?:series_type|seriesType|type|format)"\s*:\s*"[^"]*novel[^"]*"""",
                RegexOption.IGNORE_CASE
            )
            val seen = mutableSetOf<String>()
            val out = mutableListOf<FetchedManhwaDraft>()
            rx.findAll(unescaped).forEach { match ->
                val title = cleanSynopsisText(match.groupValues[1])
                val slug = match.groupValues[2]
                val normKey = normalizeTitleKey(title)
                if (title.length < 3 || normKey in seen) return@forEach
                if (title.contains("cookie", true) || title.contains("login", true)) return@forEach

                val windowStart = (match.range.first - 260).coerceAtLeast(0)
                val windowEnd = (match.range.last + 320).coerceAtMost(unescaped.length)
                val chunk = unescaped.substring(windowStart, windowEnd)
                // Strictly reject novels inside Next.js __next_f flight chunks & tag arrays
                if (novelChunkRx.containsMatchIn(chunk)) return@forEach
                if (Regex(""""(?:tags|genres)"\s*:\s*\[[^\]]*"(?:web\s*|light\s*)?novel"""", RegexOption.IGNORE_CASE).containsMatchIn(chunk)) return@forEach
                if (isNovelEntry(title, "$baseUrl/series/$slug", extraContext = chunk)) return@forEach

                seen.add(normKey)
                val coverMatch = Regex(""""(?:thumbnail|featuredImage|featured_image|cover_image|coverImage|cover_url|coverUrl|cover|image|img|poster|thumb)"\s*:\s*"([^"]+)"""").find(chunk)
                val coverUrl = resolveMediaCoverUrl(coverMatch?.groupValues?.getOrNull(1).orEmpty(), baseUrl)

                out.add(
                    FetchedManhwaDraft(
                        externalId = slug,
                        title = title,
                        normalizedKey = normKey,
                        synopsis = "",
                        coverUrl = coverUrl,
                        author = "",
                        status = ManhwaStatus.ONGOING,
                        rating = 0.0,
                        totalChapters = 0L,
                        rawTags = emptyList(),
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceUrl = "$baseUrl/series/$slug",
                        lastUpdatedMillis = System.currentTimeMillis()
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

    private fun filterCatalogDrafts(
        drafts: List<FetchedManhwaDraft>,
        query: String,
        targetGenre: String,
        lightweightSearch: Boolean
    ): List<FetchedManhwaDraft> {
        val queryTokens = if (lightweightSearch && query.isNotBlank()) {
            TitleMatchHelper.extractDistinctiveWords(query)
        } else {
            emptyList()
        }
        return drafts
            .filter { d ->
                when {
                    query.isBlank() -> true
                    lightweightSearch && queryTokens.isNotEmpty() -> {
                        val hay = "${d.title} ${d.altTitles.joinToString(" ")} ${d.synopsis}".lowercase()
                        queryTokens.any { tok -> hay.contains(tok) }
                    }
                    else -> d.title.contains(query, ignoreCase = true) ||
                        d.altTitles.any { it.contains(query, ignoreCase = true) }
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
        val collected = linkedMapOf<String, FetchedManhwaDraft>()
        var sawChallenge = false
        val queue = urlCandidates.take(2)
        provider.captureBatch(
            urls = queue,
            timeoutPerUrlMs = 9_000L,
            delayBetweenMs = 900L
        ) { _, snap ->
            if (snap.isCloudflareChallenge) {
                sawChallenge = true
                return@captureBatch
            }
            val effectiveBase = normalizeBaseUrl(
                runCatching {
                    val u = URI(snap.finalUrl)
                    if (!u.host.isNullOrBlank()) "${u.scheme ?: "https"}://${u.host}" else baseUrl
                }.getOrDefault(baseUrl)
            ).ifBlank { baseUrl }

            // 1) Parse live JSON responses intercepted directly inside WebView
            snap.interceptedJson.forEach { payload ->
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
                """<img\b[^>]*?(?:data-src|data-lazy-src)=["']([^"']+)["'][^>]*>""",
                RegexOption.IGNORE_CASE
            )
            val imgRx = Regex(
                """<img\b[^>]*?\bsrc=["']([^"']+)["'][^>]*>""",
                RegexOption.IGNORE_CASE
            )
            val srcsetRx = Regex("""(?:data-srcset|srcset)=["']([^"'\s,]+)""", RegexOption.IGNORE_CASE)
            val altRx = Regex("""alt=["']([^"']{3,120})["']""", RegexOption.IGNORE_CASE)
            val titleAttrRx = Regex("""title=["']([^"']{3,120})["']""", RegexOption.IGNORE_CASE)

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
                if (chapterUrlRx.containsMatchIn(fullHref)) {
                    return@forEach
                }
                val rawCoverBeforeProxy = dataImgRx.find(inner)?.groupValues?.getOrNull(1)
                    ?: srcsetRx.find(inner)?.groupValues?.getOrNull(1)
                    ?: imgRx.find(inner)?.groupValues?.getOrNull(1)
                    ?: ""
                val rawCover = if (rawCoverBeforeProxy.contains("/_next/image", ignoreCase = true) && rawCoverBeforeProxy.contains("url=")) {
                    val encCover = rawCoverBeforeProxy.substringAfter("url=").substringBefore("&")
                    runCatching { URLDecoder.decode(encCover, "UTF-8") }.getOrNull()?.trim().orEmpty()
                        .ifBlank { rawCoverBeforeProxy }
                } else {
                    rawCoverBeforeProxy
                }
                val resolvedCover = when {
                    rawCover.startsWith("data:", ignoreCase = true) -> ""
                    rawCover.startsWith("http") -> rawCover
                    rawCover.startsWith("//") -> "https:$rawCover"
                    rawCover.startsWith("/") -> "$baseUrl$rawCover"
                    else -> ""
                }
                val coverUrl = if (resolvedCover.isNotBlank() && junkCoverHintRx.containsMatchIn(resolvedCover)) {
                    ""
                } else {
                    resolvedCover
                }
                val rawTitle = altRx.find(inner)?.groupValues?.getOrNull(1)
                    ?: titleAttrRx.find(m.value)?.groupValues?.getOrNull(1)
                    ?: inner.replace(Regex("<[^>]+>"), " ")
                val title = cleanSynopsisText(rawTitle).lineSequence().firstOrNull()?.trim().orEmpty()
                val normKey = normalizeTitleKey(title)
                if (title.length < 3 || title.length > 100 || normKey in seen) return@forEach
                if (title.equals("series", true) || title.equals("comics", true) ||
                    title.equals("home", true) || title.equals("read more", true) ||
                    title.equals("view all", true) || title.equals("see all", true) ||
                    title.equals("unknown", true) || title.equals("untitled", true)
                ) {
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

                val slug = fullHref.trimEnd('/').substringAfterLast('/')
                out.add(
                    FetchedManhwaDraft(
                        externalId = slug.ifBlank { normKey.replace(' ', '_') },
                        title = title,
                        normalizedKey = normKey,
                        synopsis = "",
                        coverUrl = coverUrl,
                        author = "",
                        status = ManhwaStatus.ONGOING,
                        rating = 0.0,
                        totalChapters = 0L,
                        rawTags = emptyList(),
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceUrl = fullHref,
                        lastUpdatedMillis = System.currentTimeMillis()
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
                        author = "",
                        status = ManhwaStatus.ONGOING,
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
            val title = optCleanString(obj, "title")
                .ifBlank { optCleanString(obj, "postTitle") }
                .ifBlank { optCleanString(obj, "name") }
            if (title.isBlank()) continue
            val slug = optCleanString(obj, "series_slug")
                .ifBlank { optCleanString(obj, "slug") }
                .ifBlank { optCleanString(obj, "id") }
            val thumb = optCleanString(obj, "thumbnail")
                .ifBlank { optCleanString(obj, "featuredImage") }
                .ifBlank { optCleanString(obj, "featured_image") }
                .ifBlank { optCleanString(obj, "cover") }
                .ifBlank { optCleanString(obj, "cover_image") }
                .ifBlank { optCleanString(obj, "coverImage") }
                .ifBlank { optCleanString(obj, "cover_url") }
                .ifBlank { optCleanString(obj, "coverUrl") }
                .ifBlank { optCleanString(obj, "poster") }
                .ifBlank { optCleanString(obj, "image") }
                .ifBlank { optCleanString(obj, "img") }
                .ifBlank { optCleanString(obj, "thumb") }
            val coverUrl = resolveMediaCoverUrl(thumb, baseUrl)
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
                rawSeriesUrl.startsWith("/") -> "$baseUrl$rawSeriesUrl"
                slug.isNotBlank() -> "$baseUrl/series/$slug"
                else -> baseUrl
            }
            if (isNovelEntry(title, fullUrl, rawTags, seriesType, extraContext = desc)) continue
            val status = when (optCleanString(obj, "status").ifBlank { optCleanString(obj, "seriesStatus") }.lowercase()) {
                "ongoing" -> ManhwaStatus.ONGOING
                "completed" -> ManhwaStatus.COMPLETED
                "hiatus" -> ManhwaStatus.HIATUS
                else -> ManhwaStatus.UNKNOWN
            }
            val freeChapters = obj.optJSONArray("free_chapters")
                ?: obj.optJSONArray("latest_chapters")
                ?: obj.optJSONArray("chapters")
            val chapCount = obj.optLong(
                "total_chapters",
                obj.optLong(
                    "totalChapters",
                    obj.optJSONObject("_count")?.optLong("chapters", 0L)
                        ?: obj.optJSONObject("meta")?.optLong("chapters_count", 0L)
                        ?: (freeChapters?.length()?.toLong() ?: 0L)
                )
            )
            val updatedMs = parseIsoTimestamp(
                optCleanString(obj, "updated_at")
                    .ifBlank { optCleanString(obj, "updatedAt") }
                    .ifBlank { optCleanString(obj, "latest_chapter_date") }
            ).takeIf { it > 0L } ?: System.currentTimeMillis()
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
                    author = optCleanString(obj, "author"),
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

    private fun fetchMadara(
        source: ManhwaSource,
        query: String,
        targetGenre: String = "",
        maxItemsPerSource: Int = DEFAULT_WAVE_CAPACITY,
        startPage: Int = 1
    ): SourceFetchResult {
        val safeStartPage = startPage.coerceAtLeast(1)
        val base = normalizeBaseUrl(source.baseUrl)
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val perPage = maxItemsPerSource.coerceIn(10, 100)
        val url = "$base/wp-json/wp/v2/wp-manga?per_page=$perPage&page=$safeStartPage${if (query.isNotBlank()) "&search=$encoded" else ""}"
        return try {
            val resp = executeGet(url, preferJson = true)
            if (resp.code !in 200..299 || !resp.body.trimStart().startsWith("[")) {
                return SourceFetchResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    statusMessage = "Endpoint Madara tidak tersedia (HTTP ${resp.code}).",
                    success = false,
                    httpCode = resp.code,
                    endpointUrl = resp.finalUrl,
                    errorDetail = "Content-Type: ${resp.contentType.ifBlank { "-" }} · ${compactSnippet(resp.body)}",
                    startPage = safeStartPage,
                    nextPageSuggestion = safeStartPage
                )
            }
            val rawArray = JSONArray(resp.body)
            val drafts = parseMadaraJsonArray(rawArray, source, base)
                .filter { !isNovelEntry(it.title, it.sourceUrl, it.rawTags) }
                .filter { matchesTargetGenre(it, targetGenre) }
                .take(maxItemsPerSource)
            val reachedEnd = rawArray.length() < perPage
            SourceFetchResult(
                source.id, source.name, drafts,
                "Ditemukan ${drafts.size} manhwa dari ${source.name}.",
                success = true, httpCode = resp.code, endpointUrl = resp.finalUrl,
                startPage = safeStartPage,
                nextPageSuggestion = if (reachedEnd) 1 else safeStartPage + 1,
                reachedEnd = reachedEnd
            )
        } catch (e: Exception) {
            SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Gagal memuat ${source.name}.",
                success = false,
                endpointUrl = url,
                errorDetail = formatExceptionDetail(e)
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
        preferredLanguage: String = "id",
        seriesCoverUrl: String = ""
    ): List<ChapterSummary> = withContext(Dispatchers.IO) {
        if (externalId.isBlank()) return@withContext emptyList()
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
                val url = "https://api.mangadex.org/manga/$externalId/feed?limit=$pageLimit&offset=$offset&$langQuery&order[chapter]=desc&contentRating[]=safe&contentRating[]=suggestive"
                val resp = executeGet(url, preferJson = true)
                val trimmed = resp.body.trimStart()
                if (resp.code !in 200..299 || !trimmed.startsWith("{")) break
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
                    val pubMs = parseIsoTimestamp(
                        optCleanString(attr, "readableAt")
                            .ifBlank { optCleanString(attr, "publishAt") }
                            .ifBlank { optCleanString(attr, "updatedAt") }
                    )
                    val isFutureRelease = pubMs > System.currentTimeMillis() + 60_000L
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
                            }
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
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchMangaDexChapterPages(chapterId: String): List<ChapterPage> = withContext(Dispatchers.IO) {
        if (chapterId.isBlank()) return@withContext emptyList()
        try {
            val resp = executeGet("https://api.mangadex.org/at-home/server/$chapterId", preferJson = true)
            val trimmed = resp.body.trimStart()
            if (resp.code !in 200..299 || !trimmed.startsWith("{")) return@withContext emptyList()
            val root = JSONObject(trimmed)
            val baseUrl = optCleanString(root, "baseUrl")
            val chapterObj = root.optJSONObject("chapter") ?: return@withContext emptyList()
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
        preferredLanguage: String = "id",
        seriesCoverUrl: String = "",
        externalId: String = "",
        expectedTotalChapters: Long = 0L
    ): List<ChapterSummary> = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(seriesUrl)
        if (cleanUrl.isBlank()) return@withContext emptyList()
        try {
            val uri = URI(cleanUrl)
            val host = uri.host ?: return@withContext emptyList()
            val origin = "${uri.scheme ?: "https"}://$host"
            val pathSegments = uri.path.orEmpty().trim('/').split('/').filter { it.isNotBlank() }
            val seriesSlug = when {
                pathSegments.size >= 2 && pathSegments[0].lowercase() in setOf(
                    "series", "comic", "comics", "manga", "manhwa", "webtoon", "title", "read"
                ) -> pathSegments[1]
                pathSegments.isNotEmpty() -> pathSegments.last()
                else -> externalId.trim()
            }

            val isAsuraHost = host.contains("asura", ignoreCase = true)
            val found = linkedMapOf<Double, ChapterSummary>()
            var detectedTotal = expectedTotalChapters.toInt().coerceAtLeast(0)
            var discoveredSeriesId = ""
            var discoveredAsNovel = false
            val numRx = Regex("""(?:chapter|ch|bab)[-_/\s]*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)

            fun buildChapterHref(rawSlugOrUrl: String, fallbackNumDisplay: String): String {
                val raw = rawSlugOrUrl.trim()
                if (raw.isBlank()) {
                    return if (isAsuraHost) {
                        "${cleanUrl.trimEnd('/')}/chapter/$fallbackNumDisplay"
                    } else {
                        "${cleanUrl.trimEnd('/')}/chapter-$fallbackNumDisplay"
                    }
                }
                if (raw.startsWith("http", ignoreCase = true)) return raw
                if (raw.startsWith("//")) return "https:$raw"
                if (raw.startsWith("/")) return "$origin$raw"
                if (cleanUrl.contains("/series/", true) || cleanUrl.contains("/comic/", true) ||
                    cleanUrl.contains("/comics/", true) || cleanUrl.contains("/manga/", true) ||
                    cleanUrl.contains("/manhwa/", true)
                ) {
                    return "${cleanUrl.trimEnd('/')}/${raw.trimStart('/')}"
                }
                return if (seriesSlug.isNotBlank()) {
                    "$origin/series/$seriesSlug/${raw.trimStart('/')}"
                } else {
                    "${cleanUrl.trimEnd('/')}/${raw.trimStart('/')}"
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
                val resolvedPubMs = when {
                    pubMs > 0L -> pubMs
                    parsedRelMs > 0L -> parsedRelMs
                    else -> System.currentTimeMillis()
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
                    isLocked = lockInfo.isLocked,
                    coinPrice = lockInfo.coinPrice,
                    unlockAtMillis = lockInfo.unlockAtMillis,
                    lockReason = lockInfo.reason
                )
                val existing = found[num]
                if (existing == null ||
                    (existing.id.startsWith("web_") && !id.startsWith("web_")) ||
                    (existing.title.length < finalTitle.length && !finalTitle.startsWith("Bab ") && !finalTitle.startsWith("Chapter ")) ||
                    (!existing.isLocked && candidate.isLocked)
                ) {
                    val merged = if (existing != null && existing.isLocked && !candidate.isLocked && !lockInfo.explicitlyUnlocked) {
                        candidate.copy(
                            isLocked = true,
                            coinPrice = existing.coinPrice.takeIf { it > 0 } ?: candidate.coinPrice,
                            unlockAtMillis = existing.unlockAtMillis.takeIf { it > 0L } ?: candidate.unlockAtMillis,
                            lockReason = existing.lockReason.ifBlank { candidate.lockReason }
                        )
                    } else {
                        candidate
                    }
                    found[num] = merged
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
                    val pubMs = parseIsoTimestamp(
                        optCleanString(ch, "created_at")
                            .ifBlank { optCleanString(ch, "createdAt") }
                            .ifBlank { optCleanString(ch, "published_at") }
                            .ifBlank { optCleanString(ch, "updated_at") }
                    )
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
                val sType = optCleanString(obj, "series_type")
                    .ifBlank { optCleanString(obj, "seriesType") }
                    .ifBlank { optCleanString(obj, "type") }
                if (sType.contains("novel", ignoreCase = true)) {
                    discoveredAsNovel = true
                    return false
                }
                val sid = optCleanString(obj, "id")
                    .ifBlank { optCleanString(obj, "series_id") }
                    .ifBlank { optCleanString(obj, "postId") }
                if (sid.isNotBlank() && discoveredSeriesId.isBlank()) discoveredSeriesId = sid

                val reportedTotal = obj.optInt(
                    "total_chapters",
                    obj.optInt(
                        "totalChapters",
                        obj.optJSONObject("_count")?.optInt("chapters", 0)
                            ?: obj.optJSONObject("meta")?.optInt("chapters_count", 0)
                            ?: 0
                    )
                )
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
                val chapterEndpoints = listOf(
                    if (!host.startsWith("api.")) "https://api.$host/chapter/query" else "$origin/chapter/query",
                    "$origin/api/chapter/query",
                    "$origin/api/chapters",
                    if (!host.startsWith("api.")) "https://api.$host/api/chapters" else ""
                ).filter { it.isNotBlank() }

                for (ep in chapterEndpoints) {
                    val beforeSize = found.size
                    val isIkenChapters = ep.endsWith("/chapters")
                    for (page in 1..10) {
                        val skip = (page - 1) * 200
                        val url = if (isIkenChapters) {
                            "$ep?postId=$seriesId&skip=$skip&take=200&order=desc"
                        } else {
                            "$ep?page=$page&perPage=200&series_id=$seriesId&order=desc"
                        }
                        try {
                            val resp = executeGet(url, preferJson = true, referer = cleanUrl)
                            val trimmed = resp.body.trimStart()
                            if (resp.code !in 200..299 || (!trimmed.startsWith("{") && !trimmed.startsWith("["))) break
                            if (trimmed.startsWith("[")) {
                                val arr = JSONArray(trimmed)
                                if (arr.length() == 0) break
                                parseChapterJsonArray(arr)
                                if (arr.length() < 150) break
                            } else {
                                val root = JSONObject(trimmed)
                                val totalMeta = root.optJSONObject("meta")?.optInt("total", 0)
                                    ?: root.optInt("total", 0)
                                if (totalMeta > detectedTotal) detectedTotal = totalMeta
                                val arr = root.optJSONArray("data")
                                    ?: root.optJSONArray("chapters")
                                    ?: root.optJSONObject("post")?.optJSONArray("chapters")
                                    ?: root.optJSONObject("data")?.optJSONArray("chapters")
                                if (arr == null || arr.length() == 0) break
                                parseChapterJsonArray(arr)
                                val lastPage = root.optJSONObject("meta")?.optInt("last_page", 0) ?: 0
                                if (lastPage > 0 && page >= lastPage) break
                                if (arr.length() < 150 && lastPage == 0) break
                            }
                        } catch (_: Exception) {
                            break
                        }
                    }
                    if (found.size > beforeSize) break
                }
            }

            // 1. Probe API series endpoints first (gets full seasons/chapters or seriesId)
            if (isAsuraHost && seriesSlug.isNotBlank()) {
                val asuraCleanSlug = cleanAsuraSlug(seriesSlug)
                val asuraChCandidates = listOf(
                    "https://asurascans.com/api/series/$asuraCleanSlug/chapters",
                    "$origin/api/series/$asuraCleanSlug/chapters"
                ).distinct()
                for (ep in asuraChCandidates) {
                    try {
                        val resp = executeGet(ep, preferJson = true, referer = "https://asurascans.com/")
                        val trimmed = resp.body.trimStart()
                        if (resp.code in 200..299 && trimmed.startsWith("{")) {
                            val root = JSONObject(trimmed)
                            val arr = root.optJSONArray("data") ?: root.optJSONArray("chapters")
                            if (arr != null && arr.length() > 0) {
                                for (i in 0 until arr.length()) {
                                    val ch = arr.optJSONObject(i) ?: continue
                                    val num = optCleanString(ch, "number").toDoubleOrNull()
                                        ?: optCleanString(ch, "chapter_number").toDoubleOrNull()
                                        ?: continue
                                    val numDisplay = if (num % 1.0 == 0.0) num.toInt().toString() else num.toString()
                                    val chTitle = optCleanString(ch, "title").ifBlank { optCleanString(ch, "name") }
                                        .replace(Regex("""^\{([^}]+)\}$"""), "($1)")
                                        .trim()
                                    val pubMs = parseIsoTimestamp(
                                        optCleanString(ch, "published_at")
                                            .ifBlank { optCleanString(ch, "created_at") }
                                    )
                                    val chId = optCleanString(ch, "id").takeIf { it.isNotBlank() }
                                        ?.let { "asura_${manhwaId}_$it" } ?: ""
                                    val lockInfo = detectChapterLock(
                                        obj = ch,
                                        defaultLocked = false,
                                        dateParser = ::parseIsoTimestamp
                                    )
                                    val chUrl = "https://asurascans.com/comics/$asuraCleanSlug/chapter/$numDisplay"
                                    upsertChapter(num, chId, chTitle, chUrl, pubMs, lockInfo)
                                }
                                if (found.isNotEmpty()) {
                                    return@withContext found.values.sortedByDescending { it.number }.take(2000)
                                }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            if (seriesSlug.isNotBlank() && !host.contains("mangadex.org", true)) {
                val seriesApiCandidates = listOf(
                    if (!host.startsWith("api.")) "https://api.$host/series/$seriesSlug" else "$origin/series/$seriesSlug",
                    "$origin/api/series/$seriesSlug",
                    if (!host.startsWith("api.")) "https://api.$host/api/series/$seriesSlug" else "",
                    "$origin/api/posts?slug=$seriesSlug",
                    if (!host.startsWith("api.")) "https://api.$host/api/posts?slug=$seriesSlug" else "",
                    "$origin/api/post?slug=$seriesSlug"
                ).filter { it.isNotBlank() }.distinct()
                for (apiUrl in seriesApiCandidates) {
                    if (discoveredAsNovel) break
                    try {
                        val resp = executeGet(apiUrl, preferJson = true, referer = cleanUrl)
                        val trimmed = resp.body.trimStart()
                        if (resp.code in 200..299 && trimmed.startsWith("{")) {
                            val rootObj = JSONObject(trimmed)
                            val postsArr = rootObj.optJSONArray("posts")
                            val ok = if (postsArr != null && postsArr.length() > 0) {
                                var matchedPost: JSONObject? = null
                                for (pIdx in 0 until postsArr.length()) {
                                    val p = postsArr.optJSONObject(pIdx) ?: continue
                                    if (optCleanString(p, "slug").equals(seriesSlug, ignoreCase = true)) {
                                        matchedPost = p
                                        break
                                    }
                                }
                                matchedPost?.let { inspectSeriesJsonObject(it) } ?: false
                            } else {
                                inspectSeriesJsonObject(rootObj)
                            }
                            if (discoveredAsNovel) return@withContext emptyList()
                            if (ok) break
                        } else if (resp.code in 200..299 && trimmed.startsWith("[")) {
                            val arr = JSONArray(trimmed)
                            val firstObj = arr.optJSONObject(0)
                            if (firstObj != null) {
                                val ok = inspectSeriesJsonObject(firstObj)
                                if (discoveredAsNovel) return@withContext emptyList()
                                if (ok) break
                            }
                        }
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
                (found.keys.minOrNull() ?: Double.MAX_VALUE) > 1.0 ||
                (detectedTotal > found.size) ||
                found.size < 15

            if (needHtmlFetch && !discoveredAsNovel) {
                val htmlCandidates = buildList {
                    add(cleanUrl)
                    if (host.contains("asurascans.com", ignoreCase = true)) {
                        add(cleanUrl.replace("asurascans.com", "asuracomic.net", ignoreCase = true))
                    } else if (host.contains("asuracomic.net", ignoreCase = true)) {
                        add(cleanUrl.replace("asuracomic.net", "asurascans.com", ignoreCase = true))
                    }
                }.distinct()

                for (pageTargetUrl in htmlCandidates) {
                    val targetHost = runCatching { URI(pageTargetUrl).host ?: host }.getOrDefault(host)
                    val targetOrigin = "${uri.scheme ?: "https"}://$targetHost"
                    val resp = runCatching { executeGet(pageTargetUrl, preferJson = false, referer = targetOrigin) }.getOrNull()
                    if (resp == null || resp.code !in 200..299 || resp.body.isBlank()) continue
                    val html = resp.body
                    val unescaped = html.replace("\\\"", "\"").replace("\\/", "/")

                    // Reject series if page explicitly marks it as a novel
                    if (Regex(""""(?:isNovel|is_novel)"\s*:\s*true|"(?:series_type|seriesType)"\s*:\s*"[^"]*novel[^"]*"""", RegexOption.IGNORE_CASE).containsMatchIn(unescaped)) {
                        return@withContext emptyList()
                    }

                    // Discover seriesId / postId from HTML and query paginated chapter APIs if not done yet
                    if (discoveredSeriesId.isBlank()) {
                        val idMatch = Regex(""""(?:series_id|postId|seriesId)"\s*:\s*(\d{1,12})""").find(unescaped)
                            ?: Regex("""data-id=["'](\d{1,12})["']""", RegexOption.IGNORE_CASE).find(html)
                        val foundId = idMatch?.groupValues?.getOrNull(1).orEmpty()
                        if (foundId.isNotBlank()) {
                            discoveredSeriesId = foundId
                            fetchPaginatedChapterApis(foundId)
                        }
                    }

                    // Discover totalChapters count embedded in HTML/RSC
                    Regex(""""(?:total_chapters|totalChapters|chapters_count)"\s*:\s*(\d{1,5})""").find(unescaped)
                        ?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { countHint ->
                            if (countHint > detectedTotal) detectedTotal = countHint
                        }

                    // Parse Next.js __NEXT_DATA__ chapters arrays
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

                    // Parse HTML anchors ONLY after stripping header/nav/aside/footer/trending/carousel widgets
                    // and strictly verify each chapter URL belongs to THIS series (eliminates sidebar leaks like damn-reincarnation!)
                    val sanitizedSeriesHtml = sanitizeReaderHtml(html).first
                    val anchorRx = Regex(
                        """<a\b[^>]*href=["']([^"']*?(?:chapter|ch|bab)[-_/\s]?\d+(?:\.\d+)?[^"'?#]*)["'][^>]*>(.*?)</a>""",
                        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                    )
                    anchorRx.findAll(sanitizedSeriesHtml).forEach { m ->
                        val rawHref = m.groupValues[1].trim()
                        val fullHref = when {
                            rawHref.startsWith("http") -> rawHref
                            rawHref.startsWith("//") -> "https:$rawHref"
                            rawHref.startsWith("/") -> "$targetOrigin$rawHref"
                            else -> "$targetOrigin/$rawHref"
                        }
                        if (!ContentQualityScorer.isChapterUrlBelongingToSeries(fullHref, cleanUrl, seriesSlug)) {
                            return@forEach
                        }
                        val numStr = numRx.find(rawHref)?.groupValues?.getOrNull(1) ?: return@forEach
                        val num = numStr.toDoubleOrNull() ?: return@forEach
                        val innerHtml = m.groupValues[2]
                        val plainInner = decodeHtmlEntities(innerHtml.replace(Regex("<[^>]+>"), " "))
                            .replace(Regex("""\s+"""), " ")
                            .trim()
                        val (cleanedTitle, relMs) = cleanChapterSubtitleAndTimestamp(plainInner)
                        val safeTitle = if (cleanedTitle.length in 3..80) cleanedTitle else ""
                        val htmlLock = detectHtmlChapterLock(m.value, plainInner)
                        upsertChapter(num, "", safeTitle, fullHref, relMs, htmlLock)
                    }

                    // Parse escaped RSC / Next.js chapter slugs inside __next_f chunks
                    val chObjRx = Regex(
                        """"(?:chapter_slug|slug)"\s*:\s*"((?:chapter|ch)[-_]?\d+(?:\.\d+)?[^"]*)"""",
                        RegexOption.IGNORE_CASE
                    )
                    chObjRx.findAll(unescaped).forEach { m ->
                        val slug = m.groupValues[1]
                        val numStr = numRx.find(slug)?.groupValues?.getOrNull(1) ?: return@forEach
                        val num = numStr.toDoubleOrNull() ?: return@forEach
                        val numDisplay = if (num % 1.0 == 0.0) num.toInt().toString() else num.toString()
                        upsertChapter(num, "", "", buildChapterHref(slug, numDisplay), 0L)
                    }

                    // WP-Madara AJAX chapters POST fallback when HTML still shows partial/empty list
                    val minAfterHtml = found.keys.minOrNull() ?: Double.MAX_VALUE
                    if ((found.isEmpty() || minAfterHtml > 1.0) &&
                        (html.contains("wp-manga", ignoreCase = true) || pageTargetUrl.contains("/manga/", ignoreCase = true))
                    ) {
                        runCatching {
                            val ajaxResp = executePostEmpty("${pageTargetUrl.trimEnd('/')}/ajax/chapters/", referer = pageTargetUrl)
                            if (ajaxResp.code in 200..299 && ajaxResp.body.isNotBlank()) {
                                anchorRx.findAll(sanitizeReaderHtml(ajaxResp.body).first).forEach { m ->
                                    val rawHref = m.groupValues[1].trim()
                                    val fullHref = when {
                                        rawHref.startsWith("http") -> rawHref
                                        rawHref.startsWith("//") -> "https:$rawHref"
                                        rawHref.startsWith("/") -> "$targetOrigin$rawHref"
                                        else -> "$targetOrigin/$rawHref"
                                    }
                                    if (!ContentQualityScorer.isChapterUrlBelongingToSeries(fullHref, cleanUrl, seriesSlug)) {
                                        return@forEach
                                    }
                                    val numStr = numRx.find(rawHref)?.groupValues?.getOrNull(1) ?: return@forEach
                                    val num = numStr.toDoubleOrNull() ?: return@forEach
                                    val innerHtml = m.groupValues[2]
                                    val plainInner = decodeHtmlEntities(innerHtml.replace(Regex("<[^>]+>"), " "))
                                        .replace(Regex("""\s+"""), " ")
                                        .trim()
                                    val (cleanedTitle, relMs) = cleanChapterSubtitleAndTimestamp(plainInner)
                                    val htmlLock = detectHtmlChapterLock(m.value, plainInner)
                                    upsertChapter(num, "", cleanedTitle.takeIf { it.length in 3..80 }.orEmpty(), fullHref, relMs, htmlLock)
                                }
                            }
                        }
                    }

                    if (found.isNotEmpty()) break
                }
            }

            // 2b. Background WebView Interceptor fallback for JS-only / Cloudflare-protected series pages
            if (found.isEmpty() && !discoveredAsNovel && webViewSnapshotProvider != null) {
                val snap = runCatching { webViewSnapshotProvider.capturePage(cleanUrl, 9_000L) }.getOrNull()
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
                        val sanitizedDom = sanitizeReaderHtml(snap.renderedHtml).first
                        val anchorRx = Regex(
                            """<a\b[^>]*href=["']([^"']*?(?:chapter|ch|bab)[-_/\s]?\d+(?:\.\d+)?[^"'?#]*)["'][^>]*>(.*?)</a>""",
                            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                        )
                        anchorRx.findAll(sanitizedDom).forEach { m ->
                            val rawHref = m.groupValues[1].trim()
                            val fullHref = when {
                                rawHref.startsWith("http") -> rawHref
                                rawHref.startsWith("//") -> "https:$rawHref"
                                rawHref.startsWith("/") -> "$origin$rawHref"
                                else -> "$origin/$rawHref"
                            }
                            if (!ContentQualityScorer.isChapterUrlBelongingToSeries(fullHref, cleanUrl, seriesSlug)) {
                                return@forEach
                            }
                            val numStr = numRx.find(rawHref)?.groupValues?.getOrNull(1) ?: return@forEach
                            val num = numStr.toDoubleOrNull() ?: return@forEach
                            val innerHtml = m.groupValues[2]
                            val plainInner = decodeHtmlEntities(innerHtml.replace(Regex("<[^>]+>"), " "))
                                .replace(Regex("""\s+"""), " ")
                                .trim()
                            val (cleanedTitle, relMs) = cleanChapterSubtitleAndTimestamp(plainInner)
                            val htmlLock = detectHtmlChapterLock(m.value, plainInner)
                            upsertChapter(num, "", cleanedTitle.takeIf { it.length in 3..80 }.orEmpty(), fullHref, relMs, htmlLock)
                        }
                    }
                }
            }

            // 3. Fallback 1..N gap-fill when only latest chapters (e.g. Ch 63..72) or totalChapters count exist
            val maxFoundInt = found.keys.maxOrNull()?.toInt() ?: 0
            val targetMaxInt = maxOf(maxFoundInt, detectedTotal).coerceAtMost(2000)
            val minFound = found.keys.minOrNull() ?: Double.MAX_VALUE
            if (targetMaxInt >= 1 && (found.isEmpty() || minFound > 1.0 || maxFoundInt < detectedTotal)) {
                val sampleChapterUrl = found.values.firstOrNull { it.externalUrl.startsWith("http") }?.externalUrl.orEmpty()
                val patternMatch = Regex("""^(.*?(?:chapter|ch|bab)[-_/\s]*)(\d+(?:\.\d+)?)(.*)$""", RegexOption.IGNORE_CASE)
                    .find(sampleChapterUrl)
                for (num in 1..targetMaxInt) {
                    val hasIntegerNum = found.keys.any { kotlin.math.abs(it - num.toDouble()) < 0.001 }
                    if (!hasIntegerNum) {
                        val syntheticUrl = when {
                            patternMatch != null -> "${patternMatch.groupValues[1]}$num${patternMatch.groupValues[3]}"
                            isAsuraHost -> "${cleanUrl.trimEnd('/')}/chapter/$num"
                            else -> "${cleanUrl.trimEnd('/')}/chapter-$num"
                        }
                        upsertChapter(num.toDouble(), "web_${manhwaId}_$num", "", syntheticUrl, 0L)
                    }
                }
            }

            found.values.sortedByDescending { it.number }.take(2000)
        } catch (_: Exception) {
            emptyList()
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
    ): ChapterPagesResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(chapterUrl)
        if (cleanUrl.isBlank()) {
            return@withContext ChapterPagesResult(status = ChapterAccessStatus.EMPTY)
        }
        try {
            val uri = URI(cleanUrl)
            val host = uri.host ?: return@withContext ChapterPagesResult(status = ChapterAccessStatus.EMPTY)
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

            // 1. Probe Asurascan / HeanCMS / IkenCMS chapter JSON endpoints when URL carries seriesSlug + chapterSlug
            val isAsuraChapterHost = host.contains("asura", ignoreCase = true)
            val segments = uri.path.orEmpty().trim('/').split('/').filter { it.isNotBlank() }
            val (seriesSlug, chapterSlug) = when {
                segments.size >= 4 && segments[0].lowercase() in setOf(
                    "series", "comic", "comics", "manga", "manhwa", "webtoon", "title", "read"
                ) && segments[2].lowercase() in setOf("chapter", "ch", "bab") -> segments[1] to segments[3]
                segments.size >= 3 && segments[0].lowercase() in setOf(
                    "series", "comic", "comics", "manga", "manhwa", "webtoon", "title", "read"
                ) -> segments[1] to segments[2]
                segments.size == 2 -> segments[0] to segments[1]
                else -> "" to ""
            }
            if (isAsuraChapterHost && seriesSlug.isNotBlank() && chapterSlug.isNotBlank()) {
                val asuraCleanSlug = cleanAsuraSlug(seriesSlug)
                val asuraChNum = Regex("""(\d+(?:\.\d+)?)""").find(chapterSlug)?.groupValues?.getOrNull(1) ?: chapterSlug
                val asuraApiUrl = "https://asurascans.com/api/series/$asuraCleanSlug/chapters/$asuraChNum"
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
                            // Clear paywall flag if API explicitly gave us the full unlocked pages with empty gate
                            if (accessGate.isBlank() && !lock.isLocked) {
                                paywallDetected = false
                            }
                        }
                    }
                } catch (_: Exception) {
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
                        if (apiResp.code == 401 || apiResp.code == 402) {
                            paywallDetected = true
                            detectedLockReason = "Bab terkunci / memerlukan koin di situs sumber."
                            continue
                        }
                        if (apiResp.code == 403 || apiResp.code == 429 || apiResp.code == 503) {
                            if (hasPaywallSignal(apiResp.body)) {
                                paywallDetected = true
                                detectedLockReason = "Bab berbayar / memerlukan akses premium."
                            } else {
                                blockedDetected = true
                            }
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

            // 2. HTML chapter page + Next.js __NEXT_DATA__ & __next_f JSON arrays + HTML <img> tags
            if (imageUrls.size < 3) {
                val resp = executeGet(cleanUrl, preferJson = false, referer = origin)
                if (resp.code == 401 || resp.code == 402) {
                    paywallDetected = true
                    if (detectedLockReason.isBlank()) detectedLockReason = "Bab terkunci / berbayar di situs sumber."
                } else if (resp.code == 403 || resp.code == 429 || resp.code == 503) {
                    if (hasPaywallSignal(resp.body)) {
                        paywallDetected = true
                        if (detectedLockReason.isBlank()) detectedLockReason = "Bab berbayar / memerlukan akses premium."
                    } else {
                        blockedDetected = true
                    }
                } else if (resp.code in 200..299 && resp.body.isNotBlank()) {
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
                        return@withContext ChapterPagesResult(status = ChapterAccessStatus.EMPTY, message = "Bab ini berupa teks novel.")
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
            }

            // 3. Background WebView Interceptor fallback when HTTP returned blocked/404 or dynamic JS-only reader
            if (imageUrls.isEmpty() && !paywallDetected && webViewSnapshotProvider != null) {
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
    ): Result<FetchedManhwaDraft> = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim().substringBefore('#')
        val uri = runCatching { URI(cleanUrl) }.getOrNull()
        val scheme = uri?.scheme?.lowercase().orEmpty()
        val host = uri?.host?.lowercase().orEmpty()
        if (scheme !in setOf("https", "http") || host.isBlank() || !host.contains('.')) {
            return@withContext Result.failure(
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

        val segments = uri?.path.orEmpty().split('/').filter { it.isNotBlank() }
        val seriesSlug = when {
            segments.size >= 2 && segments[0].lowercase() in setOf(
                "series", "comic", "comics", "manga", "manhwa", "webtoon", "title", "read"
            ) -> segments[1]
            segments.isNotEmpty() -> segments.last()
            else -> ""
        }
        if (seriesSlug.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("URL harus mengarah ke halaman judul/seri, bukan halaman utama.")
            )
        }

        // 1. MangaDex direct UUID endpoint
        if (normalizedHost.contains("mangadex.org") && segments.firstOrNull()?.equals("title", true) == true) {
            return@withContext runCatching {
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
                    author = author,
                    status = status,
                    rating = 0.0,
                    totalChapters = optCleanString(attrs, "lastChapter").toLongOrNull() ?: 0L,
                    rawTags = rawTags,
                    sourceId = matchedSource.id,
                    sourceName = matchedSource.name,
                    sourceUrl = cleanUrl,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            }
        }

        // 1b. Asurascan official Cloudflare-free JSON API (exact title, synopsis, cover, chapter_count)
        if (normalizedHost.contains("asura")) {
            val asuraSlug = cleanAsuraSlug(seriesSlug)
            val slugTitleHint = asuraSlug.replace('-', ' ').trim()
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
                            val itemSlug = cleanAsuraSlug(optCleanString(obj, "slug"))
                            if (itemSlug.equals(asuraSlug, ignoreCase = true)) {
                                bestObj = obj
                                break
                            }
                        }
                        if (bestObj != null) {
                            val title = optCleanString(bestObj, "title")
                            val desc = cleanSynopsisText(optCleanString(bestObj, "description").ifBlank { optCleanString(bestObj, "synopsis") }).take(1600)
                            val cover = resolveMediaCoverUrl(optCleanString(bestObj, "cover_url").ifBlank { optCleanString(bestObj, "cover") }, "https://asurascans.com")
                            val chCount = bestObj.optLong("chapter_count", 0L).coerceAtLeast(0L)
                            val rating = bestObj.optDouble("rating", 0.0).takeIf { !it.isNaN() } ?: 0.0
                            val status = when (optCleanString(bestObj, "status").lowercase()) {
                                "ongoing" -> ManhwaStatus.ONGOING
                                "completed" -> ManhwaStatus.COMPLETED
                                "hiatus" -> ManhwaStatus.HIATUS
                                else -> ManhwaStatus.UNKNOWN
                            }
                            if (title.isNotBlank()) {
                                return@withContext Result.success(
                                    FetchedManhwaDraft(
                                        externalId = asuraSlug,
                                        title = title,
                                        normalizedKey = normalizeTitleKey(title),
                                        synopsis = desc,
                                        coverUrl = cover,
                                        author = optCleanString(bestObj, "author"),
                                        status = status,
                                        rating = rating,
                                        totalChapters = chCount,
                                        rawTags = emptyList(),
                                        sourceId = matchedSource.id,
                                        sourceName = matchedSource.name,
                                        sourceUrl = "https://asurascans.com/comics/$asuraSlug",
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
            val resp = runCatching { executeGet(apiUrl, preferJson = true, referer = cleanUrl) }.getOrNull() ?: continue
            if (isCloudflareChallenge(resp.code, resp.body)) {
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
                            sourceUrl = picked.sourceUrl.ifBlank { cleanUrl },
                            externalId = picked.externalId.ifBlank { seriesSlug }
                        )
                        if (cleanSynopsisText(normalizedPicked.synopsis).isNotBlank()) {
                            return@withContext Result.success(normalizedPicked)
                        }
                        if (bestApiDraft == null) bestApiDraft = normalizedPicked
                    }
                }
            }
        }

        // 3. Fallback (or synopsis enrichment): direct series HTML OpenGraph metadata (if not Cloudflare-blocked)
        if (!cfDetected) {
            val htmlResp = runCatching { executeGet(cleanUrl, preferJson = false, referer = origin) }.getOrNull()
            if (htmlResp != null) {
                if (isCloudflareChallenge(htmlResp.code, htmlResp.body)) {
                    cfDetected = true
                } else if (htmlResp.code in 200..299 && htmlResp.body.isNotBlank()) {
                    val draft = parseSeriesMetadataFromHtml(htmlResp.body, cleanUrl, matchedSource)
                    if (draft != null) {
                        val merged = bestApiDraft?.copy(
                            synopsis = cleanSynopsisText(bestApiDraft.synopsis).ifBlank { draft.synopsis },
                            coverUrl = bestApiDraft.coverUrl.ifBlank { draft.coverUrl }
                        ) ?: draft
                        return@withContext Result.success(merged)
                    }
                }
            }
        }

        if (bestApiDraft != null) {
            return@withContext Result.success(bestApiDraft)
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

        fun metaContent(nameOrProp: String): String {
            val patterns = listOf(
                Regex("""<meta[^>]+(?:property|name)=["']${Regex.escape(nameOrProp)}["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
                Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']${Regex.escape(nameOrProp)}["']""", RegexOption.IGNORE_CASE)
            )
            for (rx in patterns) {
                val match = rx.find(html)?.groupValues?.getOrNull(1)?.trim()
                if (!match.isNullOrBlank()) return cleanSynopsisText(match)
            }
            return ""
        }

        val ogTitle = metaContent("og:title")
            .ifBlank { metaContent("twitter:title") }
            .ifBlank {
                Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.getOrNull(1)?.let(::cleanSynopsisText).orEmpty()
            }
        val cleanedTitle = decodeHtmlEntities(ogTitle)
            .replace(Regex("""\s*[-|–—]\s*(?:read\s+online|valir\s*scans?|lua\s*comic|nyx\s*scans?|vortex\s*scans?|asura\s*scans?).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^read\s+""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleanedTitle.length < 2 || cleanedTitle.contains("just a moment", true) || cleanedTitle.contains("attention required", true)) {
            return null
        }
        val rawCover = metaContent("og:image").ifBlank { metaContent("twitter:image") }
        val coverUrl = resolveMediaCoverUrl(rawCover, origin)
        val rawMetaDesc = metaContent("og:description")
            .ifBlank { metaContent("twitter:description") }
            .ifBlank { metaContent("description") }
        val jsonDesc = run {
            val unesc = html.replace("\\\"", "\"").replace("\\/", "/").replace("\\n", "\n")
            val candidates = Regex(""""(?:synopsis|description|summary|postContent)"\s*:\s*"([^"]{35,2500})"""", RegexOption.IGNORE_CASE)
                .findAll(unesc)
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

        return FetchedManhwaDraft(
            externalId = slug,
            title = cleanedTitle,
            normalizedKey = normalizeTitleKey(cleanedTitle),
            synopsis = desc,
            coverUrl = coverUrl,
            author = "",
            status = ManhwaStatus.ONGOING,
            rating = 0.0,
            totalChapters = 0L,
            rawTags = emptyList(),
            sourceId = source.id,
            sourceName = source.name,
            sourceUrl = seriesUrl,
            lastUpdatedMillis = System.currentTimeMillis()
        )
    }
}

internal data class ChapterLockInfo(
    val isLocked: Boolean = false,
    val coinPrice: Int = 0,
    val unlockAtMillis: Long = 0L,
    val reason: String = "",
    val explicitlyUnlocked: Boolean = false
)

internal fun stripScriptsAndStyles(html: String): String {
    if (html.isBlank()) return ""
    return html
        .replace(Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""<style\b[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""<noscript\b[^>]*>[\s\S]*?</noscript>""", RegexOption.IGNORE_CASE), " ")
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

internal fun detectChapterLock(
    obj: JSONObject,
    defaultLocked: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
    dateParser: (String) -> Long = { 0L }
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
            val raw = obj.opt(k)
            val parsed = when (raw) {
                is Number -> raw.toInt()
                is String -> raw.trim().toDoubleOrNull()?.toInt() ?: 0
                else -> 0
            }
            if (parsed > 0) return parsed
        }
        return 0
    }

    val explicitUnlock = (optBool("unlocked", "is_unlocked", "isUnlocked", "is_purchased", "isPurchased") == true) ||
        (optBool("has_access", "hasAccess") == true)
    if (explicitUnlock) {
        return ChapterLockInfo(isLocked = false, explicitlyUnlocked = true)
    }

    val price = optPositiveInt("price", "coin_price", "coinPrice", "coins", "cost", "unlock_price", "unlockPrice")
    val lockBool = optBool(
        "is_locked", "isLocked", "locked",
        "is_permanently_locked", "isPermanentlyLocked",
        "is_short_link_locked", "isShortLinkLocked",
        "is_paid", "isPaid",
        "is_premium", "isPremium",
        "early_access", "earlyAccess",
        "requires_coin", "requiresCoin",
        "is_vip", "vip"
    ) == true
    val accessDenied = (optBool("has_access", "hasAccess") == false) || (optBool("is_free", "isFree") == false)

    val unlockMs = listOf("free_at", "freeAt", "unlock_at", "unlockAt", "public_at", "publicAt", "early_access_until", "earlyAccessUntil")
        .firstNotNullOfOrNull { key ->
            val raw = obj.optString(key, "").trim()
            if (raw.isBlank() || raw.equals("null", true)) null
            else dateParser(raw).takeIf { it > 0L }
        } ?: 0L
    val futureUnlock = unlockMs > nowMs + 60_000L

    val locked = defaultLocked || lockBool || accessDenied || price > 0 || futureUnlock
    if (!locked) return ChapterLockInfo(isLocked = false)

    val reason = when {
        price > 0 -> "$price koin"
        futureUnlock -> "Akses awal"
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
        """(?:data-locked\s*=\s*["']true["']|data-paid\s*=\s*["']true["']|aria-label\s*=\s*["'][^"']*(?:lock|paid|premium|coin|early[-_\s]access)[^"']*["']|class\s*=\s*["'][^"']*\b(?:lucide-lock|fa-lock|lock-icon|chapter-locked|is-locked|premium-chapter|early-access|paid-chapter)\b[^"']*["'])""",
        RegexOption.IGNORE_CASE
    ).containsMatchIn(anchorHtml)
    val hasLockSvg = anchorHtml.contains("<svg", ignoreCase = true) &&
        Regex("""(?:lucide-lock|M7 11V7a5 5 0 0 1 10 0v4|M18 8h-1V6c0-2\.76|M12 17a2 2 0 1 0 0-4|M16\.5 10\.5V6\.75|M17 11V7A5 5 0 0 0 7 7v4)""", RegexOption.IGNORE_CASE)
            .containsMatchIn(anchorHtml)
    val hasLockText = Regex(
        """\b(?:locked|early[-_\s]access|premium|paid|coins?|members?\s+only|unlock\s+in)\b""",
        RegexOption.IGNORE_CASE
    ).containsMatchIn(anchorText)
    val coinPrice = Regex("""\b(\d{1,4})\s*coins?\b""", RegexOption.IGNORE_CASE)
        .find(anchorText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    if (!hasLockAttr && !hasLockSvg && !hasLockText && coinPrice <= 0) return ChapterLockInfo()
    val reason = when {
        coinPrice > 0 -> "$coinPrice koin"
        anchorText.contains("early", ignoreCase = true) -> "Akses awal"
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

internal fun sanitizeReaderHtml(html: String): Pair<String, Int> {
    if (html.isBlank()) return "" to 0
    var cleaned = html
    var strippedImages = 0
    val imgCountRx = Regex("""<img\b""", RegexOption.IGNORE_CASE)

    // 1. Drop <head>, <script>, <style> without inflating image count
    listOf("head", "script", "style", "noscript", "svg").forEach { tag ->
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

