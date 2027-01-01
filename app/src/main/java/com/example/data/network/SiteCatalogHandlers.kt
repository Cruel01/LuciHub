package com.example.data.network

import com.example.data.model.CatalogPageResult
import com.example.data.model.FetchCursor
import com.example.data.model.ManhwaSource
import java.net.URI
import java.net.URLEncoder

data class CatalogPageRequest(
    val source: ManhwaSource,
    val cursor: FetchCursor?,
    val logicalPageIndex: Int = 1,
    val previousFingerprints: List<String> = emptyList(),
    val query: String = "",
    val preferredLang: String = "id",
    val targetGenre: String = "",
    val maxItemsHint: Int = DEFAULT_WAVE_CAPACITY,
    val lightweightSearch: Boolean = false,
    val remainingAttemptBudget: Int = SiteCatalogHandlerRegistry.MAX_ATTEMPTS_PER_LOGICAL_PAGE,
    val fallbackPolicy: com.example.data.model.CatalogFallbackPolicy = com.example.data.model.CatalogFallbackPolicy.NETWORK_WITH_WEBVIEW,
    val smartSearchGenerationId: Long = 0L
)

internal data class CatalogStrategy(
    val name: String,
    val url: String,
    val usedCursor: FetchCursor,
    val isJson: Boolean,
    val referer: String,
    val isAsuraApiSeries: Boolean = false
)

/**
 * Contract for per-site catalog pagination handlers.
 * Each handler owns its host policies, endpoint strategy ladder, and cursor rules, while
 * sharing parsing, quality gate, URL validation, and [PageAdvanceVerifier] inside [MultiSourceFetcher].
 */
interface SiteCatalogHandler {
    val sourceId: String
    val allowedFetchHosts: Set<String>
    val trustedCredentialHosts: Set<String>

    suspend fun fetchPage(
        fetcher: MultiSourceFetcher,
        request: CatalogPageRequest
    ): CatalogPageResult
}

internal fun effectiveHostAllowlist(baseAllowlist: Set<String>, source: ManhwaSource): Set<String> {
    val sourceHost = runCatching {
        URI(source.baseUrl.trim().let {
            if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it"
        }).host?.lowercase()?.trim('.').orEmpty()
    }.getOrDefault("")
    val isLoopback = sourceHost in setOf("localhost", "127.0.0.1", "::1", "[::1]")
    return if (isLoopback) baseAllowlist + sourceHost else baseAllowlist
}

internal fun resolveBaseForRequest(source: ManhwaSource, defaultUrl: String): String {
    val clean = source.baseUrl.trim().trimEnd('/')
    if (clean.isBlank()) return defaultUrl
    return if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) clean else "https://$clean"
}

internal fun resolveLoopbackOrApiBase(source: ManhwaSource, cleanBase: String, prodApiBase: String): String {
    val host = runCatching { URI(cleanBase).host?.lowercase().orEmpty() }.getOrDefault("")
    return if (host in setOf("localhost", "127.0.0.1", "::1", "[::1]")) cleanBase else prodApiBase
}

internal fun buildOffsetAndPageCursorInfo(request: CatalogPageRequest, defaultLimit: Int): Triple<Int, Int, Int> {
    val perPage = if (request.lightweightSearch) DEFAULT_SEARCH_PER_PAGE else defaultLimit.coerceIn(1, 100)
    return when (val c = request.cursor) {
        is FetchCursor.Offset -> {
            val lim = c.limit.coerceIn(1, 100)
            val off = c.offset.coerceAtLeast(0)
            val pageNum = (off / lim) + 1
            Triple(pageNum, off, lim)
        }
        is FetchCursor.PageNumber -> {
            val pageNum = c.page.coerceAtLeast(1)
            Triple(pageNum, (pageNum - 1) * perPage, perPage)
        }
        is FetchCursor.NextUrl, is FetchCursor.CursorToken, null -> {
            val pageNum = request.logicalPageIndex.coerceAtLeast(1)
            Triple(pageNum, (pageNum - 1) * perPage, perPage)
        }
    }
}

class LuacomicCatalogHandler : SiteCatalogHandler {
    override val sourceId: String = "src_luacomic"
    override val allowedFetchHosts: Set<String> = setOf("luacomic.org", "www.luacomic.org", "api.luacomic.org")
    override val trustedCredentialHosts: Set<String> = setOf("luacomic.org", "www.luacomic.org", "api.luacomic.org")

    override suspend fun fetchPage(fetcher: MultiSourceFetcher, request: CatalogPageRequest): CatalogPageResult {
        val cleanBase = resolveBaseForRequest(request.source, "https://luacomic.org")
        val apiBase = resolveLoopbackOrApiBase(request.source, cleanBase, "https://api.luacomic.org")
        val enc = URLEncoder.encode(request.query.trim(), "UTF-8")
        val qSuffix = if (request.query.isNotBlank()) "&query_string=$enc" else ""
        val (pageNum, offset, perPage) = buildOffsetAndPageCursorInfo(request, 30)
        val allowFetch = effectiveHostAllowlist(allowedFetchHosts, request.source)
        val trustCred = effectiveHostAllowlist(trustedCredentialHosts, request.source)

        val strategies = buildList {
            if (request.cursor is FetchCursor.NextUrl && !PageAdvanceVerifier.isRootOnlyPaginationUrl(request.cursor.url)) {
                add(CatalogStrategy("luacomic_next_url", request.cursor.url, request.cursor, isJson = true, referer = cleanBase))
            }
            if (request.cursor is FetchCursor.Offset) {
                // Preserve Offset cursor continuity: Offset(30) -> Offset(60)
                add(
                    CatalogStrategy(
                        name = "luacomic_api_offset",
                        url = "$apiBase/query?series_type=Comic&offset=$offset&limit=$perPage&order=desc&orderBy=latest$qSuffix",
                        usedCursor = FetchCursor.Offset(offset, perPage),
                        isJson = true,
                        referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        name = "luacomic_web_api_offset",
                        url = "$cleanBase/api/query?series_type=Comic&offset=$offset&limit=$perPage&order=desc&orderBy=latest$qSuffix",
                        usedCursor = FetchCursor.Offset(offset, perPage),
                        isJson = true,
                        referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        name = "luacomic_api_page_fallback",
                        url = "$apiBase/query?series_type=Comic&perPage=$perPage&page=$pageNum&order=desc&orderBy=latest$qSuffix",
                        usedCursor = FetchCursor.PageNumber(pageNum),
                        isJson = true,
                        referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        name = "luacomic_html_series",
                        url = if (request.query.isNotBlank()) "$cleanBase/series?q=$enc&page=$pageNum" else "$cleanBase/series?page=$pageNum",
                        usedCursor = FetchCursor.PageNumber(pageNum),
                        isJson = false,
                        referer = cleanBase
                    )
                )
            } else {
                add(
                    CatalogStrategy(
                        name = "luacomic_api_page",
                        url = "$apiBase/query?series_type=Comic&perPage=$perPage&page=$pageNum&order=desc&orderBy=latest$qSuffix",
                        usedCursor = FetchCursor.PageNumber(pageNum),
                        isJson = true,
                        referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        name = "luacomic_api_offset",
                        url = "$apiBase/query?series_type=Comic&offset=$offset&limit=$perPage&order=desc&orderBy=latest$qSuffix",
                        usedCursor = FetchCursor.Offset(offset, perPage),
                        isJson = true,
                        referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        name = "luacomic_web_api_query",
                        url = "$cleanBase/api/query?series_type=Comic&perPage=$perPage&page=$pageNum&order=desc&orderBy=latest$qSuffix",
                        usedCursor = FetchCursor.PageNumber(pageNum),
                        isJson = true,
                        referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        name = "luacomic_html_series",
                        url = if (request.query.isNotBlank()) "$cleanBase/series?q=$enc&page=$pageNum" else "$cleanBase/series?page=$pageNum",
                        usedCursor = FetchCursor.PageNumber(pageNum),
                        isJson = false,
                        referer = cleanBase
                    )
                )
            }
        }
        return fetcher.executeStrategyLadder(request, allowFetch, trustCred, strategies)
    }
}

class ValirscanCatalogHandler : SiteCatalogHandler {
    override val sourceId: String = "src_valirscan"
    override val allowedFetchHosts: Set<String> = setOf("valirscans.org", "www.valirscans.org", "api.valirscans.org")
    override val trustedCredentialHosts: Set<String> = setOf("valirscans.org", "www.valirscans.org", "api.valirscans.org")

    override suspend fun fetchPage(fetcher: MultiSourceFetcher, request: CatalogPageRequest): CatalogPageResult {
        val cleanBase = resolveBaseForRequest(request.source, "https://valirscans.org")
        val enc = URLEncoder.encode(request.query.trim(), "UTF-8")
        val qParam = if (request.query.isNotBlank()) "&query_string=$enc&searchTerm=$enc&q=$enc" else ""
        val (pageNum, offset, perPage) = buildOffsetAndPageCursorInfo(request, 30)
        val allowFetch = effectiveHostAllowlist(allowedFetchHosts, request.source)
        val trustCred = effectiveHostAllowlist(trustedCredentialHosts, request.source)

        val strategies = buildList {
            if (request.cursor is FetchCursor.NextUrl && !PageAdvanceVerifier.isRootOnlyPaginationUrl(request.cursor.url)) {
                add(CatalogStrategy("valir_next_url", request.cursor.url, request.cursor, isJson = true, referer = cleanBase))
            }
            if (request.query.isNotBlank()) {
                add(
                    CatalogStrategy(
                        "valir_api_query_search",
                        "$cleanBase/api/query?series_type=Comic&isNovel=false&perPage=$perPage&page=$pageNum&order=desc&orderBy=latest$qParam",
                        FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_api_search",
                        "$cleanBase/api/search?q=$enc&query=$enc&searchTerm=$enc&page=$pageNum",
                        FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_html_series_search",
                        "$cleanBase/series?search=$enc&page=$pageNum",
                        FetchCursor.PageNumber(pageNum), isJson = false, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_api_posts_search",
                        "$cleanBase/api/posts?page=$pageNum&perPage=$perPage&isNovel=false$qParam",
                        FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                    )
                )
            } else if (request.cursor is FetchCursor.Offset) {
                add(
                    CatalogStrategy(
                        "valir_api_offset",
                        "$cleanBase/api/query?series_type=Comic&isNovel=false&offset=$offset&limit=$perPage&order=desc&orderBy=latest$qParam",
                        FetchCursor.Offset(offset, perPage), isJson = true, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_api_posts_offset",
                        "$cleanBase/api/posts?offset=$offset&limit=$perPage&isNovel=false$qParam",
                        FetchCursor.Offset(offset, perPage), isJson = true, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_html_series",
                        "$cleanBase/series?page=$pageNum",
                        FetchCursor.PageNumber(pageNum), isJson = false, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_api_query_page",
                        "$cleanBase/api/query?series_type=Comic&isNovel=false&perPage=$perPage&page=$pageNum&order=desc&orderBy=latest$qParam",
                        FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                    )
                )
            } else {
                add(
                    CatalogStrategy(
                        "valir_api_query",
                        "$cleanBase/api/query?series_type=Comic&isNovel=false&perPage=$perPage&page=$pageNum&order=desc&orderBy=latest$qParam",
                        FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_api_posts",
                        "$cleanBase/api/posts?page=$pageNum&perPage=$perPage&isNovel=false$qParam",
                        FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_html_series",
                        "$cleanBase/series?page=$pageNum",
                        FetchCursor.PageNumber(pageNum), isJson = false, referer = cleanBase
                    )
                )
                add(
                    CatalogStrategy(
                        "valir_api_offset",
                        "$cleanBase/api/query?series_type=Comic&isNovel=false&offset=$offset&limit=$perPage&order=desc&orderBy=latest$qParam",
                        FetchCursor.Offset(offset, perPage), isJson = true, referer = cleanBase
                    )
                )
            }
        }
        return fetcher.executeStrategyLadder(request, allowFetch, trustCred, strategies, allowBoundedWebViewFallback = true)
    }
}

class AsurascanCatalogHandler : SiteCatalogHandler {
    override val sourceId: String = "src_asurascan"
    // Mirror asuracomic.net is allowed for fetching, while credentials stay strictly on primary host
    override val allowedFetchHosts: Set<String> = setOf(
        "asurascans.com",
        "www.asurascans.com",
        "asuracomic.net",
        "www.asuracomic.net"
    )
    override val trustedCredentialHosts: Set<String> = setOf(
        "asurascans.com",
        "www.asurascans.com"
    )

    override suspend fun fetchPage(fetcher: MultiSourceFetcher, request: CatalogPageRequest): CatalogPageResult {
        val cleanBase = resolveBaseForRequest(request.source, "https://asurascans.com")
        val apiBase = resolveLoopbackOrApiBase(request.source, cleanBase, "https://asurascans.com")
        val mirrorBase = if (apiBase.contains("localhost", true) || apiBase.contains("127.0.0.1")) {
            cleanBase
        } else {
            "https://asuracomic.net"
        }
        val enc = URLEncoder.encode(request.query.trim(), "UTF-8")
        val (pageNum, _, perPage) = buildOffsetAndPageCursorInfo(request, 30)
        val allowFetch = effectiveHostAllowlist(allowedFetchHosts, request.source)
        val trustCred = effectiveHostAllowlist(trustedCredentialHosts, request.source)

        val strategies = buildList {
            if (request.cursor is FetchCursor.NextUrl && !PageAdvanceVerifier.isRootOnlyPaginationUrl(request.cursor.url)) {
                add(
                    CatalogStrategy(
                        "asura_next_url",
                        request.cursor.url,
                        request.cursor,
                        isJson = true,
                        referer = apiBase,
                        isAsuraApiSeries = true
                    )
                )
            }
            run {
                add(
                    CatalogStrategy(
                        name = "asura_api_series",
                        url = if (request.query.isNotBlank()) {
                            "$apiBase/api/series?page=$pageNum&limit=$perPage&search=$enc"
                        } else {
                            "$apiBase/api/series?page=$pageNum&limit=$perPage"
                        },
                        usedCursor = FetchCursor.PageNumber(pageNum),
                        isJson = true,
                        referer = apiBase,
                        isAsuraApiSeries = true
                    )
                )
                add(
                    CatalogStrategy(
                        name = "asura_mirror_series_html",
                        url = if (request.query.isNotBlank()) {
                            "$mirrorBase/series?page=$pageNum&name=$enc"
                        } else {
                            "$mirrorBase/series?page=$pageNum"
                        },
                        usedCursor = FetchCursor.PageNumber(pageNum),
                        isJson = false,
                        referer = mirrorBase
                    )
                )
                add(
                    CatalogStrategy(
                        name = "asura_primary_series_html",
                        url = if (request.query.isNotBlank()) {
                            "$apiBase/series?page=$pageNum&name=$enc"
                        } else {
                            "$apiBase/series?page=$pageNum"
                        },
                        usedCursor = FetchCursor.PageNumber(pageNum),
                        isJson = false,
                        referer = apiBase
                    )
                )
            }
        }
        return fetcher.executeStrategyLadder(request, allowFetch, trustCred, strategies, allowBoundedWebViewFallback = true)
    }
}

class NyxscanCatalogHandler : SiteCatalogHandler {
    override val sourceId: String = "src_nyxscan"
    override val allowedFetchHosts: Set<String> = setOf("nyxscans.com", "www.nyxscans.com", "api.nyxscans.com")
    override val trustedCredentialHosts: Set<String> = setOf("nyxscans.com", "www.nyxscans.com", "api.nyxscans.com")

    override suspend fun fetchPage(fetcher: MultiSourceFetcher, request: CatalogPageRequest): CatalogPageResult =
        executeIkenStyleSite(
            fetcher = fetcher,
            request = request,
            defaultBase = "https://nyxscans.com",
            prefix = "nyx",
            allowedFetchHosts = allowedFetchHosts,
            trustedCredentialHosts = trustedCredentialHosts
        )
}

class VortexscanCatalogHandler : SiteCatalogHandler {
    override val sourceId: String = "src_vortexscan"
    override val allowedFetchHosts: Set<String> = setOf("vortexscans.org", "www.vortexscans.org", "api.vortexscans.org")
    override val trustedCredentialHosts: Set<String> = setOf("vortexscans.org", "www.vortexscans.org", "api.vortexscans.org")

    override suspend fun fetchPage(fetcher: MultiSourceFetcher, request: CatalogPageRequest): CatalogPageResult =
        executeIkenStyleSite(
            fetcher = fetcher,
            request = request,
            defaultBase = "https://vortexscans.org",
            prefix = "vortex",
            allowedFetchHosts = allowedFetchHosts,
            trustedCredentialHosts = trustedCredentialHosts,
            prodApiBase = "https://api.vortexscans.org"
        )
}

private suspend fun executeIkenStyleSite(
    fetcher: MultiSourceFetcher,
    request: CatalogPageRequest,
    defaultBase: String,
    prefix: String,
    allowedFetchHosts: Set<String>,
    trustedCredentialHosts: Set<String>,
    prodApiBase: String? = null
): CatalogPageResult {
    val cleanBase = resolveBaseForRequest(request.source, defaultBase)
    val apiSubBase = prodApiBase?.let { resolveLoopbackOrApiBase(request.source, cleanBase, it) }
        ?.takeIf { !it.equals(cleanBase, ignoreCase = true) }
    val enc = URLEncoder.encode(request.query.trim(), "UTF-8")
    val qPosts = if (request.query.isNotBlank()) "&searchTerm=$enc" else ""
    val qQuery = if (request.query.isNotBlank()) "&searchTerm=$enc&query_string=$enc" else ""
    val (pageNum, offset, perPage) = buildOffsetAndPageCursorInfo(request, 30)
    val allowFetch = effectiveHostAllowlist(allowedFetchHosts, request.source)
    val trustCred = effectiveHostAllowlist(trustedCredentialHosts, request.source)

    val strategies = buildList {
        if (request.cursor is FetchCursor.NextUrl && !PageAdvanceVerifier.isRootOnlyPaginationUrl(request.cursor.url)) {
            add(CatalogStrategy("${prefix}_next_url", request.cursor.url, request.cursor, isJson = true, referer = cleanBase))
        }
        if (request.cursor is FetchCursor.Offset) {
            add(
                CatalogStrategy(
                    "${prefix}_api_posts_offset",
                    "$cleanBase/api/posts?offset=$offset&limit=$perPage&isNovel=false$qPosts",
                    FetchCursor.Offset(offset, perPage), isJson = true, referer = cleanBase
                )
            )
            if (apiSubBase != null) {
                add(
                    CatalogStrategy(
                        "${prefix}_sub_api_posts_offset",
                        "$apiSubBase/api/posts?offset=$offset&limit=$perPage&isNovel=false$qPosts",
                        FetchCursor.Offset(offset, perPage), isJson = true, referer = cleanBase
                    )
                )
            }
            add(
                CatalogStrategy(
                    "${prefix}_api_query_offset",
                    "$cleanBase/api/query?offset=$offset&limit=$perPage&isNovel=false&series_type=Comic$qQuery",
                    FetchCursor.Offset(offset, perPage), isJson = true, referer = cleanBase
                )
            )
            add(
                CatalogStrategy(
                    "${prefix}_api_posts_page",
                    "$cleanBase/api/posts?page=$pageNum&perPage=$perPage&isNovel=false$qPosts",
                    FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                )
            )
            add(
                CatalogStrategy(
                    "${prefix}_html_series",
                    if (request.query.isNotBlank()) "$cleanBase/series?search=$enc" else "$cleanBase/series?page=$pageNum",
                    FetchCursor.PageNumber(pageNum), isJson = false, referer = cleanBase
                )
            )
        } else {
            add(
                CatalogStrategy(
                    "${prefix}_api_posts",
                    "$cleanBase/api/posts?page=$pageNum&perPage=$perPage&isNovel=false$qPosts",
                    FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                )
            )
            if (apiSubBase != null) {
                add(
                    CatalogStrategy(
                        "${prefix}_sub_api_posts",
                        "$apiSubBase/api/posts?page=$pageNum&perPage=$perPage&isNovel=false$qPosts",
                        FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                    )
                )
            }
            add(
                CatalogStrategy(
                    "${prefix}_api_query",
                    "$cleanBase/api/query?page=$pageNum&perPage=$perPage&isNovel=false&series_type=Comic$qQuery",
                    FetchCursor.PageNumber(pageNum), isJson = true, referer = cleanBase
                )
            )
            add(
                CatalogStrategy(
                    "${prefix}_api_offset",
                    "$cleanBase/api/posts?offset=$offset&limit=$perPage&isNovel=false$qPosts",
                    FetchCursor.Offset(offset, perPage), isJson = true, referer = cleanBase
                )
            )
            add(
                CatalogStrategy(
                    "${prefix}_html_series",
                    if (request.query.isNotBlank()) "$cleanBase/series?search=$enc" else "$cleanBase/series?page=$pageNum",
                    FetchCursor.PageNumber(pageNum), isJson = false, referer = cleanBase
                )
            )
        }
    }
    return fetcher.executeStrategyLadder(request, allowFetch, trustCred, strategies, allowBoundedWebViewFallback = true)
}

class MangaDexCatalogHandler : SiteCatalogHandler {
    override val sourceId: String = "src_mangadex"
    override val allowedFetchHosts: Set<String> = setOf("api.mangadex.org")
    override val trustedCredentialHosts: Set<String> = setOf("api.mangadex.org")

    override suspend fun fetchPage(fetcher: MultiSourceFetcher, request: CatalogPageRequest): CatalogPageResult {
        val allowFetch = effectiveHostAllowlist(allowedFetchHosts, request.source)
        return fetcher.fetchMangaDexCatalogPage(request, allowFetch)
    }
}

class GenericCatalogHandler : SiteCatalogHandler {
    override val sourceId: String = "_generic_"
    override val allowedFetchHosts: Set<String> = emptySet()
    override val trustedCredentialHosts: Set<String> = emptySet()

    override suspend fun fetchPage(fetcher: MultiSourceFetcher, request: CatalogPageRequest): CatalogPageResult =
        fetcher.fetchGenericCatalogPage(request)
}

/**
 * Registry mapping the 6 built-in `sourceId`s to isolated handlers.
 * Custom user-added sources fall back cleanly to [GenericCatalogHandler].
 */
object SiteCatalogHandlerRegistry {
    const val MAX_ATTEMPTS_PER_LOGICAL_PAGE = 4
    const val MAX_TOTAL_ATTEMPTS_PER_WAVE = 40

    private val genericHandler = GenericCatalogHandler()
    private val handlersById: Map<String, SiteCatalogHandler> = listOf(
        LuacomicCatalogHandler(),
        ValirscanCatalogHandler(),
        AsurascanCatalogHandler(),
        NyxscanCatalogHandler(),
        VortexscanCatalogHandler(),
        MangaDexCatalogHandler()
    ).associateBy { it.sourceId }

    fun handlerFor(source: ManhwaSource): SiteCatalogHandler {
        val key = source.id.trim().lowercase()
        return handlersById[key] ?: genericHandler
    }

    fun builtInSourceIds(): Set<String> = handlersById.keys
}
