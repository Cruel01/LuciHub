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

private val canonicalGenreLookup: Map<String, String> =
    CanonicalGenres.ALL.associateBy { it.lowercase() }

private fun normalizeBrowseGenres(raw: List<String>): List<String> {
    if (raw.isEmpty()) return emptyList()
    val out = ArrayList<String>(raw.size)
    val seenLower = HashSet<String>(raw.size * 2)
    for (i in raw.indices) {
        val trimmed = raw[i].trim()
        if (trimmed.isBlank()) continue
        val lower = trimmed.lowercase()
        if (seenLower.add(lower)) {
            out.add(canonicalGenreLookup[lower] ?: trimmed.replaceFirstChar { it.uppercase() })
        }
    }
    return out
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

    private fun extractNormalizedNames(primaryTitle: String, altTitles: List<String>): Set<String> {
        val names = LinkedHashSet<String>((1 + altTitles.size) * 2)
        val pNorm = normalizeTitleKey(primaryTitle)
        if (pNorm.length >= 3) names.add(pNorm)
        for (i in altTitles.indices) {
            val aNorm = normalizeTitleKey(altTitles[i])
            if (aNorm.length >= 3) names.add(aNorm)
        }
        return names
    }

    private fun extractGenreLowerSet(rawTags: List<String>): Set<String> {
        if (rawTags.isEmpty()) return emptySet()
        val normalized = normalizeBrowseGenres(rawTags)
        if (normalized.isEmpty()) return emptySet()
        val out = HashSet<String>(normalized.size * 2)
        for (i in normalized.indices) {
            out.add(normalized[i].lowercase())
        }
        return out
    }

    private fun computeConfidencePrepared(
        aNormAuthor: String,
        aGenres: Set<String>,
        bNormAuthor: String,
        bGenres: Set<String>
    ): Double {
        var score = 0.65
        if (aNormAuthor.isNotBlank() && bNormAuthor.isNotBlank()) {
            if (aNormAuthor == bNormAuthor) {
                score += 0.30
            } else {
                // Conflicting known authors => distinct works even if titles match!
                return 0.0
            }
        }
        val genreOverlap = if (aGenres.isNotEmpty() && bGenres.isNotEmpty()) {
            var inter = 0
            val (smaller, larger) = if (aGenres.size <= bGenres.size) aGenres to bGenres else bGenres to aGenres
            for (g in smaller) {
                if (g in larger) inter++
            }
            inter.toDouble() / minOf(aGenres.size, bGenres.size).toDouble()
        } else 0.0
        if (genreOverlap >= 0.5) score += 0.25
        else if (aGenres.isEmpty() || bGenres.isEmpty()) score += 0.20
        return score.coerceAtMost(1.0)
    }

    private class GroupAccumulator(
        val firstPair: Pair<String, CatalogSourceVariant>,
        val firstTitleNorm: String
    ) {
        val entries = ArrayList<Pair<String, CatalogSourceVariant>>(4).apply { add(firstPair) }
        val sourceIds = HashSet<String>(8).apply { add(firstPair.second.sourceId) }
        private var cachedAuthor: String? = null
        private var cachedGenres: Set<String>? = null

        fun repNormAuthor(): String {
            cachedAuthor?.let { return it }
            return normalizeTitleKey(firstPair.second.author).also { cachedAuthor = it }
        }

        fun repGenres(): Set<String> {
            cachedGenres?.let { return it }
            return extractGenreLowerSet(firstPair.second.rawTags).also { cachedGenres = it }
        }
    }

    fun groupVariants(
        items: List<Pair<String, CatalogSourceVariant>>, // (displayTitle, variant)
        category: BrowseCategory
    ): List<CatalogWorkGroup> {
        if (items.isEmpty()) return emptyList()
        val groups = ArrayList<GroupAccumulator>(items.size)
        val seenSameSource = HashSet<String>(items.size * 2)
        val nameToGroupIndices = HashMap<String, MutableList<Int>>(items.size * 2)
        val popSuffixCache = if (category.isPopularityMetric()) "${category.labelId} di " else ""

        for (i in items.indices) {
            val pair = items[i]
            val title = pair.first
            val variant = pair.second
            val vTitleNorm = normalizeTitleKey(title)
            val sameSourceKey = when {
                variant.externalId.isNotBlank() -> "${variant.sourceId}|ext:${variant.externalId.lowercase()}"
                variant.canonicalUrl.isNotBlank() -> "${variant.sourceId}|url:${variant.canonicalUrl.lowercase()}"
                else -> "${variant.sourceId}|t:$vTitleNorm"
            }
            if (!seenSameSource.add(sameSourceKey)) continue

            val vNames = if (variant.altTitles.isEmpty()) {
                if (vTitleNorm.length >= 3) listOf(vTitleNorm) else emptyList()
            } else {
                extractNormalizedNames(title, variant.altTitles).toList()
            }

            var bestMatchIdx = Int.MAX_VALUE
            if (vNames.isNotEmpty()) {
                var vNormAuthor: String? = null
                var vGenres: Set<String>? = null
                for (nIdx in vNames.indices) {
                    val bucket = nameToGroupIndices[vNames[nIdx]] ?: continue
                    for (bIdx in bucket.indices) {
                        val groupIdx = bucket[bIdx]
                        if (groupIdx >= bestMatchIdx) continue
                        val acc = groups[groupIdx]
                        if (variant.sourceId in acc.sourceIds) continue
                        val authorA = acc.repNormAuthor()
                        val authorB = vNormAuthor ?: normalizeTitleKey(variant.author).also { vNormAuthor = it }
                        val genresA = acc.repGenres()
                        val genresB = vGenres ?: extractGenreLowerSet(variant.rawTags).also { vGenres = it }
                        if (computeConfidencePrepared(authorA, genresA, authorB, genresB) >= CROSS_SOURCE_MERGE_THRESHOLD) {
                            bestMatchIdx = groupIdx
                        }
                    }
                }
            }

            if (bestMatchIdx < groups.size) {
                val matched = groups[bestMatchIdx]
                matched.entries.add(pair)
                matched.sourceIds.add(variant.sourceId)
            } else {
                val newIdx = groups.size
                groups.add(GroupAccumulator(pair, vTitleNorm))
                for (nIdx in vNames.indices) {
                    val name = vNames[nIdx]
                    val list = nameToGroupIndices.getOrPut(name) { ArrayList(2) }
                    list.add(newIdx)
                }
            }
        }

        return groups.map { acc ->
            val entries = acc.entries
            var repPair = entries[0]
            var bestMetaScore = -1
            var verifiedTimestamp = 0L
            val allVariants = ArrayList<CatalogSourceVariant>(entries.size)
            for (j in entries.indices) {
                val entry = entries[j]
                val v = entry.second
                allVariants.add(v)
                val metaScore = (if (v.coverUrl.isNotBlank()) 40 else 0) +
                    (if (v.hasReliableTimestamp) 20 else 0) +
                    (if (v.totalChapters > 0L) 15 else 0) +
                    (if (v.status != ManhwaStatus.UNKNOWN) 10 else 0)
                if (metaScore > bestMetaScore) {
                    bestMetaScore = metaScore
                    repPair = entry
                }
                if (v.hasReliableTimestamp && v.updatedAtMillis > verifiedTimestamp) {
                    verifiedTimestamp = v.updatedAtMillis
                }
            }
            val repTitle = repPair.first
            val repVar = repPair.second
            val normalizedKey = (if (repPair === acc.firstPair) acc.firstTitleNorm else normalizeTitleKey(repTitle))
                .ifBlank { repVar.externalId.ifBlank { repVar.sourceId } }
            val popLabel = if (popSuffixCache.isNotEmpty()) {
                popSuffixCache + repVar.sourceName
            } else ""
            val cleanTitle = repTitle.trim().take(180).takeIf {
                it.length >= 2 && normalizeTitleKey(it).isNotBlank()
            } ?: repTitle
            CatalogWorkGroup(
                groupKey = "${repVar.sourceId}|$normalizedKey|${repVar.externalId.ifBlank { repVar.canonicalUrl.hashCode().toString() }}",
                title = cleanTitle,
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
    private fun interleaveBySource(groups: List<CatalogWorkGroup>): List<CatalogWorkGroup> {
        if (groups.isEmpty()) return emptyList()
        val bySource = LinkedHashMap<String, ArrayList<CatalogWorkGroup>>()
        for (i in groups.indices) {
            val g = groups[i]
            val src = g.variants.firstOrNull()?.sourceId.orEmpty()
            bySource.getOrPut(src) { ArrayList() }.add(g)
        }
        val queues = bySource.values.toList()
        val out = ArrayList<CatalogWorkGroup>(groups.size)
        var round = 0
        while (out.size < groups.size) {
            var progressed = false
            for (qIdx in queues.indices) {
                val list = queues[qIdx]
                if (round < list.size) {
                    out.add(list[round])
                    progressed = true
                }
            }
            if (!progressed) break
            round++
        }
        return out
    }

    fun mergeAndOrder(
        groups: List<CatalogWorkGroup>,
        category: BrowseCategory
    ): List<CatalogWorkGroup> {
        if (groups.isEmpty()) return emptyList()
        if (category.isPopularityMetric()) {
            return interleaveBySource(groups)
        }

        val withValidTime = ArrayList<CatalogWorkGroup>(groups.size)
        val withoutTime = ArrayList<CatalogWorkGroup>()
        for (i in groups.indices) {
            val g = groups[i]
            if (g.orderingVerified && g.updatedAtMillis > 0L) {
                withValidTime.add(g)
            } else {
                withoutTime.add(g)
            }
        }
        withValidTime.sortByDescending { it.updatedAtMillis }
        if (withoutTime.isEmpty()) return withValidTime
        val interleavedUnverified = interleaveBySource(withoutTime)
        val result = ArrayList<CatalogWorkGroup>(withValidTime.size + interleavedUnverified.size)
        result.addAll(withValidTime)
        result.addAll(interleavedUnverified)
        return result
    }
}
