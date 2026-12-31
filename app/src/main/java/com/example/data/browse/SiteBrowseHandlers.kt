package com.example.data.browse

import com.example.data.model.CatalogFallbackPolicy
import com.example.data.model.CatalogPageResult
import com.example.data.model.CatalogResponseOutcome
import com.example.data.model.CanonicalGenres
import com.example.data.model.FetchCursor
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.PageStatus
import com.example.data.model.TitleMatchHelper
import com.example.data.model.normalizeTitleKey
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.MangaRouteParser
import com.example.data.network.MultiSourceFetcher
import java.util.concurrent.ConcurrentHashMap

internal const val MAX_LOCAL_GENRE_SCAN_PAGES = 2

/**
 * Default adapter wrapping MultiSourceFetcher.fetchCatalogPage strictly with NETWORK_ONLY
 * and an isolated Browse cursor (never reading or updating fetchCursorsV1 / PendingPageCheckpoint).
 */
class VerifiedFetcherBrowseHandler(
    override val sourceId: String,
    override val capabilities: SourceBrowseCapabilities,
    private val fetcher: MultiSourceFetcher
) : SiteBrowseHandler {
    override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
        if (request.category !in capabilities.categories) {
            return CatalogBrowsePage(
                sourceId = request.source.id,
                items = emptyList(),
                nextCursor = null,
                hasReliableOrdering = false,
                status = BrowseSourceStatus.UNSUPPORTED,
                errorMessage = "Kategori tidak didukung ${request.source.name}."
            )
        }
        val initialCursor = request.cursor ?: if (sourceId == "src_mangadex") {
            FetchCursor.Offset(0, request.pageSize.coerceIn(1, 40))
        } else {
            FetchCursor.PageNumber(1)
        }
        val singleRemoteGenre = if (capabilities.genreMode == GenreFilterMode.REMOTE && request.genres.size == 1) {
            request.genres.first()
        } else {
            ""
        }
        val pageRes = fetcher.fetchCatalogPage(
            source = request.source,
            cursor = initialCursor,
            query = if (capabilities.supportsSearch) request.query else "",
            preferredLang = "en",
            targetGenre = singleRemoteGenre,
            maxItemsHint = request.pageSize.coerceIn(1, 40),
            lightweightSearch = request.query.isNotBlank(),
            logicalPageIndex = initialCursor.approxPageNumber().coerceAtLeast(1),
            fallbackPolicy = CatalogFallbackPolicy.NETWORK_ONLY
        )
        val filteredItems = applyLocalBrowseFilters(pageRes.items, request.genres, request.status)
        val status = when {
            pageRes.failureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE -> BrowseSourceStatus.CLOUDFLARE_BLOCKED
            pageRes.failureCategory == FetchFailureCategory.RATE_LIMITED_429 || pageRes.httpCode == 429 -> BrowseSourceStatus.RATE_LIMITED
            pageRes.failureCategory == FetchFailureCategory.TIMEOUT -> BrowseSourceStatus.TIMEOUT
            pageRes.failureCategory == FetchFailureCategory.PARSER_FAILURE ||
                pageRes.responseOutcome == CatalogResponseOutcome.SCHEMA_UNRECOGNIZED ||
                pageRes.responseOutcome == CatalogResponseOutcome.MALFORMED_RESPONSE ||
                pageRes.responseOutcome == CatalogResponseOutcome.HTML_EMPTY -> BrowseSourceStatus.PARSER_FAILURE
            pageRes.status == PageStatus.UNSUPPORTED -> BrowseSourceStatus.UNSUPPORTED
            pageRes.status == PageStatus.EXHAUSTED && filteredItems.isEmpty() -> BrowseSourceStatus.EXHAUSTED
            pageRes.status == PageStatus.TRANSIENT_FAILURE -> BrowseSourceStatus.HTTP_ERROR
            filteredItems.isNotEmpty() -> BrowseSourceStatus.SUCCESS
            pageRes.responseOutcome == CatalogResponseOutcome.RECOGNIZED_EMPTY -> BrowseSourceStatus.EMPTY_CONFIRMED
            pageRes.items.isNotEmpty() && filteredItems.isEmpty() -> BrowseSourceStatus.EMPTY_CONFIRMED
            else -> BrowseSourceStatus.PARSER_FAILURE
        }
        return CatalogBrowsePage(
            sourceId = request.source.id,
            items = filteredItems,
            nextCursor = if (status == BrowseSourceStatus.EXHAUSTED) null else pageRes.nextCursor,
            hasReliableOrdering = capabilities.providesStableSourceOrdering &&
                (capabilities.providesReliableUpdatedAt || request.category == BrowseCategory.RECENTLY_UPDATED),
            status = status,
            httpCode = pageRes.httpCode,
            errorMessage = pageRes.errorMessage
        )
    }
}

private fun normalizeBrowseGenres(raw: List<String>): List<String> {
    val canonicalLookup = CanonicalGenres.ALL.associateBy { it.lowercase() }
    return raw.mapNotNull { item ->
        val trimmed = item.trim()
        if (trimmed.isBlank()) null
        else canonicalLookup[trimmed.lowercase()] ?: trimmed.replaceFirstChar { it.uppercase() }
    }.distinctBy { it.lowercase() }
}

internal fun applyLocalBrowseFilters(
    items: List<FetchedManhwaDraft>,
    genres: Set<String>,
    statusFilter: ManhwaStatus?
): List<FetchedManhwaDraft> {
    val normalizedSelectedGenres = genres
        .map { normalizeBrowseGenres(listOf(it)).firstOrNull() ?: it.trim() }
        .map { it.lowercase() }
        .filter { it.isNotBlank() }
        .toSet()

    return items.filter { draft ->
        val matchesGenre = if (normalizedSelectedGenres.isEmpty()) {
            true
        } else {
            val draftGenres = (normalizeBrowseGenres(draft.rawTags) + draft.rawTags)
                .map { it.trim().lowercase() }
                .toSet()
            // Multi-genre filter uses OR rule
            normalizedSelectedGenres.any { sel -> draftGenres.any { it == sel || it.contains(sel) } }
        }
        val matchesStatus = if (statusFilter == null) {
            true
        } else {
            draft.status == statusFilter
        }
        matchesGenre && matchesStatus
    }
}

/**
 * Registry of verified Browse handlers. Only exposes capabilities that have been verified;
 * custom sources can register handlers once their capabilities are verified.
 */
class SiteBrowseHandlerRegistry(fetcher: MultiSourceFetcher) {
    private val handlers = ConcurrentHashMap<String, SiteBrowseHandler>()

    init {
        val builtIns = listOf(
            VerifiedFetcherBrowseHandler(
                sourceId = "src_mangadex",
                capabilities = SourceBrowseCapabilities(
                    categories = setOf(BrowseCategory.RECENTLY_UPDATED, BrowseCategory.TOP_RATED),
                    genreMode = GenreFilterMode.LOCAL,
                    supportsSearch = true,
                    supportsStatusFilter = true,
                    supportsPagination = true,
                    providesReliableUpdatedAt = true,
                    providesStableSourceOrdering = true
                ),
                fetcher = fetcher
            ),
            VerifiedFetcherBrowseHandler(
                sourceId = "src_luacomic",
                capabilities = SourceBrowseCapabilities(
                    categories = setOf(BrowseCategory.RECENTLY_UPDATED),
                    genreMode = GenreFilterMode.LOCAL,
                    supportsSearch = true,
                    supportsStatusFilter = true,
                    supportsPagination = true,
                    providesReliableUpdatedAt = true,
                    providesStableSourceOrdering = true
                ),
                fetcher = fetcher
            ),
            VerifiedFetcherBrowseHandler(
                sourceId = "src_valirscan",
                capabilities = SourceBrowseCapabilities(
                    categories = setOf(BrowseCategory.RECENTLY_UPDATED),
                    genreMode = GenreFilterMode.LOCAL,
                    supportsSearch = true,
                    supportsStatusFilter = true,
                    supportsPagination = true,
                    providesReliableUpdatedAt = false,
                    providesStableSourceOrdering = true
                ),
                fetcher = fetcher
            ),
            VerifiedFetcherBrowseHandler(
                sourceId = "src_asurascan",
                capabilities = SourceBrowseCapabilities(
                    categories = setOf(BrowseCategory.RECENTLY_UPDATED),
                    genreMode = GenreFilterMode.LOCAL,
                    supportsSearch = true,
                    supportsStatusFilter = true,
                    supportsPagination = true,
                    providesReliableUpdatedAt = false,
                    providesStableSourceOrdering = true
                ),
                fetcher = fetcher
            ),
            VerifiedFetcherBrowseHandler(
                sourceId = "src_nyxscan",
                capabilities = SourceBrowseCapabilities(
                    categories = setOf(BrowseCategory.RECENTLY_UPDATED),
                    genreMode = GenreFilterMode.LOCAL,
                    supportsSearch = true,
                    supportsStatusFilter = true,
                    supportsPagination = true,
                    providesReliableUpdatedAt = false,
                    providesStableSourceOrdering = true
                ),
                fetcher = fetcher
            ),
            VerifiedFetcherBrowseHandler(
                sourceId = "src_vortexscan",
                capabilities = SourceBrowseCapabilities(
                    categories = setOf(BrowseCategory.RECENTLY_UPDATED),
                    genreMode = GenreFilterMode.LOCAL,
                    supportsSearch = true,
                    supportsStatusFilter = true,
                    supportsPagination = true,
                    providesReliableUpdatedAt = false,
                    providesStableSourceOrdering = true
                ),
                fetcher = fetcher
            )
        )
        builtIns.forEach { handlers[it.sourceId.lowercase()] = it }
    }

    fun registerCustomHandler(handler: SiteBrowseHandler) {
        handlers[handler.sourceId.trim().lowercase()] = handler
    }

    fun handlerFor(source: ManhwaSource): SiteBrowseHandler? =
        handlers[source.id.trim().lowercase()]

    fun capabilitiesMap(sources: List<ManhwaSource>): Map<String, SourceBrowseCapabilities> =
        sources.mapNotNull { src ->
            handlerFor(src)?.let { src.id to it.capabilities }
        }.toMap()

    fun supportedCategoriesFor(sources: List<ManhwaSource>): Set<BrowseCategory> =
        sources.flatMap { handlerFor(it)?.capabilities?.categories.orEmpty() }.toSet()
}

/**
 * Conservative cross-source deduplication:
 * - Same source: matches externalId, then canonical URL.
 * - Cross source: requires strong confidence from title + alt title / author / metadata overlap.
 *   Never merges two ambiguous works solely on normalized title substring!
 */
object CatalogWorkDeduplicator {
    private const val CROSS_SOURCE_MERGE_THRESHOLD = 0.85

    fun draftToVariant(
        draft: FetchedManhwaDraft,
        hasReliableTimestamp: Boolean
    ): CatalogSourceVariant {
        val canonical = MangaRouteParser.parse(draft.sourceUrl).canonicalSeriesUrl
            .ifBlank { draft.sourceUrl.trim() }
        val resolvedReferer = draft.coverRefererUrl.ifBlank {
            MangaRouteParser.pickBestCoverReferer(draft.coverUrl, "", listOf(canonical))
        }
        return CatalogSourceVariant(
            sourceId = draft.sourceId,
            sourceName = draft.sourceName,
            externalId = draft.externalId.trim(),
            canonicalUrl = canonical,
            latestChapter = draft.latestChapterLabel,
            updatedAtMillis = if (hasReliableTimestamp && draft.lastUpdatedMillis > 0L) draft.lastUpdatedMillis else 0L,
            coverUrl = draft.coverUrl,
            coverRefererUrl = resolvedReferer,
            synopsis = draft.synopsis,
            author = draft.author,
            status = draft.status,
            rating = draft.rating,
            totalChapters = draft.totalChapters,
            rawTags = draft.rawTags,
            altTitles = draft.altTitles,
            hasReliableTimestamp = hasReliableTimestamp && draft.lastUpdatedMillis > 0L
        )
    }

    internal fun variantIdentityTitle(variant: CatalogSourceVariant): String =
        variant.canonicalUrl.substringAfterLast('/').replace('-', ' ').replace('_', ' ')

    private fun computeConfidence(
        aTitle: String,
        aAlts: List<String>,
        aAuthor: String,
        aGenres: Set<String>,
        bTitle: String,
        bAlts: List<String>,
        bAuthor: String,
        bGenres: Set<String>
    ): Double {
        val aNames = (listOf(aTitle) + aAlts).map(::normalizeTitleKey).filter { it.length >= 3 }.toSet()
        val bNames = (listOf(bTitle) + bAlts).map(::normalizeTitleKey).filter { it.length >= 3 }.toSet()
        val exactNameOverlap = aNames.intersect(bNames).isNotEmpty()
        if (!exactNameOverlap) return 0.0

        var score = 0.65
        val normAuthorA = normalizeTitleKey(aAuthor)
        val normAuthorB = normalizeTitleKey(bAuthor)
        if (normAuthorA.isNotBlank() && normAuthorB.isNotBlank()) {
            if (normAuthorA == normAuthorB) {
                score += 0.30
            } else {
                // Conflicting known authors => distinct works even if titles match!
                return 0.0
            }
        }
        val genreOverlap = if (aGenres.isNotEmpty() && bGenres.isNotEmpty()) {
            aGenres.intersect(bGenres).size.toDouble() / minOf(aGenres.size, bGenres.size).toDouble()
        } else 0.0
        if (genreOverlap >= 0.5) score += 0.25
        else if (aGenres.isEmpty() || bGenres.isEmpty()) score += 0.20
        return score.coerceAtMost(1.0)
    }

    fun groupVariants(
        items: List<Pair<String, CatalogSourceVariant>>, // (displayTitle, variant)
        category: BrowseCategory
    ): List<CatalogWorkGroup> {
        val groups = mutableListOf<MutableList<Pair<String, CatalogSourceVariant>>>()
        val seenSameSource = mutableSetOf<String>()

        items.forEach { pair ->
            val (title, variant) = pair
            val sameSourceKey = when {
                variant.externalId.isNotBlank() -> "${variant.sourceId}|ext:${variant.externalId.lowercase()}"
                variant.canonicalUrl.isNotBlank() -> "${variant.sourceId}|url:${variant.canonicalUrl.lowercase()}"
                else -> "${variant.sourceId}|t:${normalizeTitleKey(title)}"
            }
            if (!seenSameSource.add(sameSourceKey)) return@forEach

            val vGenres = normalizeBrowseGenres(variant.rawTags).map { it.lowercase() }.toSet()
            val matchIdx = groups.indexOfFirst { existingList ->
                val (repTitle, repVar) = existingList.first()
                if (existingList.any { it.second.sourceId == variant.sourceId }) return@indexOfFirst false
                val repGenres = normalizeBrowseGenres(repVar.rawTags).map { it.lowercase() }.toSet()
                computeConfidence(
                    aTitle = repTitle,
                    aAlts = repVar.altTitles,
                    aAuthor = repVar.author,
                    aGenres = repGenres,
                    bTitle = title,
                    bAlts = variant.altTitles,
                    bAuthor = variant.author,
                    bGenres = vGenres
                ) >= CROSS_SOURCE_MERGE_THRESHOLD
            }
            if (matchIdx >= 0) {
                groups[matchIdx].add(pair)
            } else {
                groups.add(mutableListOf(pair))
            }
        }

        return groups.map { entries ->
            val repPair = entries.maxByOrNull { (_, v) ->
                (if (v.coverUrl.isNotBlank()) 40 else 0) +
                    (if (v.hasReliableTimestamp) 20 else 0) +
                    (if (v.totalChapters > 0L) 15 else 0) +
                    (if (v.status != ManhwaStatus.UNKNOWN) 10 else 0)
            } ?: entries.first()
            val repTitle = repPair.first
            val repVar = repPair.second
            val verifiedTimestamp = entries.mapNotNull { (_, v) ->
                v.updatedAtMillis.takeIf { v.hasReliableTimestamp && it > 0L }
            }.maxOrNull() ?: 0L
            val allVariants = entries.map { it.second }
            val normalizedKey = normalizeTitleKey(repTitle).ifBlank { repVar.externalId.ifBlank { repVar.sourceId } }
            val popLabel = if (category.isPopularityMetric()) {
                "${category.labelId} di ${repVar.sourceName}"
            } else ""
            CatalogWorkGroup(
                groupKey = "${repVar.sourceId}|$normalizedKey|${repVar.externalId.ifBlank { repVar.canonicalUrl.hashCode().toString() }}",
                title = TitleMatchHelper.mergeAltTitles(repTitle).firstOrNull() ?: repTitle,
                coverUrl = repVar.coverUrl,
                coverRefererUrl = repVar.coverRefererUrl,
                genres = normalizeBrowseGenres(repVar.rawTags).take(4),
                status = repVar.status,
                latestChapter = repVar.latestChapter,
                updatedAtMillis = verifiedTimestamp,
                orderingVerified = verifiedTimestamp > 0L,
                popularitySourceLabel = popLabel,
                variants = allVariants
            )
        }
    }
}

/**
 * Merges multi-source CatalogWorkGroups honestly:
 * - For RECENTLY_UPDATED / NEWEST: k-way orders verified-timestamp groups descending first,
 *   then appends unverified groups interleaved by source (never inventing fake timestamps!).
 * - For popularity categories: interleaves groups per source without comparing disparate raw metrics.
 */
object CatalogBrowseMergeEngine {
    fun mergeAndOrder(
        groups: List<CatalogWorkGroup>,
        category: BrowseCategory
    ): List<CatalogWorkGroup> {
        if (category.isPopularityMetric()) {
            val bySource = groups.groupBy { it.variants.firstOrNull()?.sourceId.orEmpty() }
            val queues = bySource.values.map { ArrayDeque(it) }.toMutableList()
            val out = mutableListOf<CatalogWorkGroup>()
            while (queues.any { it.isNotEmpty() }) {
                queues.forEach { q ->
                    if (q.isNotEmpty()) out.add(q.removeFirst())
                }
            }
            return out
        }

        val withValidTime = groups
            .filter { it.orderingVerified && it.updatedAtMillis > 0L }
            .sortedByDescending { it.updatedAtMillis }
        val withoutTime = groups.filterNot { it.orderingVerified && it.updatedAtMillis > 0L }
        val unverifiedBySource = withoutTime.groupBy { it.variants.firstOrNull()?.sourceId.orEmpty() }
        val unverifiedQueues = unverifiedBySource.values.map { ArrayDeque(it) }.toMutableList()
        val interleavedUnverified = mutableListOf<CatalogWorkGroup>()
        while (unverifiedQueues.any { it.isNotEmpty() }) {
            unverifiedQueues.forEach { q ->
                if (q.isNotEmpty()) interleavedUnverified.add(q.removeFirst())
            }
        }
        return withValidTime + interleavedUnverified
    }
}
