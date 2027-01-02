package com.example.data.network

import com.example.data.ai.TitleQueryExpansion
import com.example.data.model.CatalogResponseOutcome
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.FetchDiagnosticSanitizer
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.SmartSearchOutcome
import com.example.data.model.SmartSearchSourceStatus
import com.example.data.model.SmartSearchSourceStatusCode
import com.example.data.model.SourceFetchState
import com.example.data.model.SourceStatusSummary
import com.example.data.model.TitleMatchHelper
import com.example.data.model.cleanSynopsisText
import com.example.data.model.normalizeTitleKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared, platform-independent progressive coordinator for Smart Search across the 6 built-in sources.
 * Guarantees:
 * - Fast sources emit immediately without waiting for slow sources or AI expansion.
 * - Strict NETWORK_ONLY policy (no headless WebView fallback contention).
 * - Hard wall-clock deadline for the primary pass (default 18s).
 * - Honest per-site status distinction (empty confirmed vs parser failure vs timeout vs blocked).
 * - CancellationException is never swallowed or converted to network failure.
 */
object SmartSearchCoordinator {
    const val DEFAULT_PER_SOURCE_TIMEOUT_MS = 7_500L
    const val DEFAULT_MAIN_WALL_CLOCK_MS = 18_000L
    const val DEFAULT_AI_WAIT_BUDGET_MS = 2_600L

    fun toSmartSearchSourceStatus(
        res: SourceFetchResult,
        directMatchCount: Int,
        isEn: Boolean = true
    ): SmartSearchSourceStatus {
        val code = when {
            res.failureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE -> SmartSearchSourceStatusCode.CLOUDFLARE_BLOCKED
            res.failureCategory == FetchFailureCategory.RATE_LIMITED_429 || res.httpCode == 429 -> SmartSearchSourceStatusCode.RATE_LIMITED
            res.fetchState == SourceFetchState.TIMEOUT || res.failureCategory == FetchFailureCategory.TIMEOUT -> SmartSearchSourceStatusCode.TIMEOUT
            res.failureCategory == FetchFailureCategory.PARSER_FAILURE ||
                res.responseOutcome == CatalogResponseOutcome.SCHEMA_UNRECOGNIZED ||
                res.responseOutcome == CatalogResponseOutcome.MALFORMED_RESPONSE ||
                res.responseOutcome == CatalogResponseOutcome.HTML_EMPTY -> SmartSearchSourceStatusCode.PARSER_FAILURE
            res.failureCategory == FetchFailureCategory.ACCESS_DENIED_403 ||
                res.failureCategory == FetchFailureCategory.ENDPOINT_NOT_FOUND_404 ||
                res.failureCategory == FetchFailureCategory.SERVER_ERROR_5XX ||
                (res.httpCode in 400..599 && !res.success) -> SmartSearchSourceStatusCode.HTTP_ERROR
            res.success && directMatchCount > 0 -> SmartSearchSourceStatusCode.SUCCESS_WITH_RESULTS
            res.success && (res.responseOutcome == CatalogResponseOutcome.RECOGNIZED_EMPTY || res.items.isEmpty()) ->
                SmartSearchSourceStatusCode.EMPTY_CONFIRMED
            res.failureCategory == FetchFailureCategory.NETWORK_ERROR -> SmartSearchSourceStatusCode.NETWORK_ERROR
            !res.success -> SmartSearchSourceStatusCode.HTTP_ERROR
            else -> SmartSearchSourceStatusCode.EMPTY_CONFIRMED
        }
        val safeMsg = FetchDiagnosticSanitizer.sanitizeText(
            when (code) {
                SmartSearchSourceStatusCode.SUCCESS_WITH_RESULTS ->
                    if (isEn) "$directMatchCount matching titles" else "$directMatchCount judul cocok"
                SmartSearchSourceStatusCode.EMPTY_CONFIRMED ->
                    if (isEn) "0 confirmed results" else "0 hasil terkonfirmasi"
                SmartSearchSourceStatusCode.PARSER_FAILURE -> res.statusMessage.ifBlank {
                    if (isEn) "Unrecognized response structure" else "Struktur respons tidak dikenali"
                }
                SmartSearchSourceStatusCode.TIMEOUT ->
                    if (isEn) "Timeout > ${res.durationMs / 1000}s" else "Timeout > ${res.durationMs / 1000}d"
                SmartSearchSourceStatusCode.RATE_LIMITED -> "Rate limit (HTTP 429)"
                SmartSearchSourceStatusCode.CLOUDFLARE_BLOCKED ->
                    if (isEn) "Blocked by Cloudflare / anti-bot" else "Diblokir Cloudflare / anti-bot"
                SmartSearchSourceStatusCode.HTTP_ERROR -> res.statusMessage.ifBlank { "HTTP ${res.httpCode}" }
                SmartSearchSourceStatusCode.NETWORK_ERROR -> res.statusMessage.ifBlank {
                    if (isEn) "Network connection failed" else "Gagal koneksi jaringan"
                }
                SmartSearchSourceStatusCode.UNSUPPORTED ->
                    if (isEn) "Unsupported" else "Tidak didukung"
                SmartSearchSourceStatusCode.CANCELLED ->
                    if (isEn) "Cancelled" else "Dibatalkan"
                SmartSearchSourceStatusCode.LOADING ->
                    if (isEn) "Searching..." else "Mencari..."
            }
        )
        return SmartSearchSourceStatus(
            sourceId = res.sourceId,
            sourceName = res.sourceName,
            statusCode = code,
            itemCount = directMatchCount,
            durationMs = res.durationMs,
            httpCode = res.httpCode,
            message = safeMsg
        )
    }

    fun toStatusSummary(res: SourceFetchResult): SourceStatusSummary = SourceStatusSummary(
        sourceName = res.sourceName,
        success = res.success,
        itemCount = res.items.size,
        message = FetchDiagnosticSanitizer.sanitizeText(res.statusMessage),
        httpCode = res.httpCode,
        endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(res.endpointUrl),
        errorDetail = FetchDiagnosticSanitizer.sanitizeText(res.errorDetail),
        rejectedJunkCount = res.rejectedJunkCount,
        fetchState = res.fetchState,
        failureCategory = res.failureCategory,
        finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(res.finalUrl),
        contentType = res.contentType,
        responseSnippet = FetchDiagnosticSanitizer.sanitizeText(res.responseSnippet),
        sourceId = res.sourceId,
        durationMs = res.durationMs,
        responseOutcome = res.responseOutcome
    )

    fun scoreDirectCandidates(
        results: Collection<SourceFetchResult>,
        query: String,
        allScoringVariants: List<String>,
        relatedThemes: List<String>
    ): List<SmartSearchCandidate> {
        val preparedQuery = TitleMatchHelper.prepareQuery(query, allScoringVariants, relatedThemes)
        return results.filter { it.success }.flatMap { res ->
            res.items.mapNotNull { d ->
                val cleanSyn = cleanSynopsisText(d.synopsis)
                val match = TitleMatchHelper.scoreCandidate(
                    preparedQuery = preparedQuery,
                    candidateTitle = d.title,
                    altTitles = d.altTitles,
                    synopsis = cleanSyn,
                    rawTags = d.rawTags
                )
                if (match.score <= 0.0 || match.tier != MatchTier.DIRECT) return@mapNotNull null

            val savedAliases = TitleMatchHelper.mergeAltTitles(
                d.title,
                d.altTitles,
                if (match.kind == MatchKind.EXACT || match.kind == MatchKind.ALIAS || match.score >= 0.75) {
                    listOf(query.trim())
                } else {
                    emptyList()
                },
                if (match.kind == MatchKind.ALIAS && match.matchedTerm.isNotBlank()) {
                    listOf(match.matchedTerm)
                } else {
                    emptyList()
                }
            )
            val resolvedReferer = d.coverRefererUrl.ifBlank {
                MangaRouteParser.pickBestCoverReferer(d.coverUrl, "", listOf(d.sourceUrl))
            }
            SmartSearchCandidate(
                candidateId = "${d.sourceId}_${d.externalId.ifBlank { d.normalizedKey }}",
                title = d.title,
                normalizedKey = d.normalizedKey.ifBlank { normalizeTitleKey(d.title) },
                synopsis = cleanSyn,
                coverUrl = d.coverUrl,
                author = d.author,
                status = d.status,
                rating = d.rating,
                totalChapters = d.totalChapters,
                rawTags = d.rawTags,
                sourceId = d.sourceId,
                sourceName = d.sourceName,
                sourceUrl = d.sourceUrl,
                externalId = d.externalId,
                lastUpdatedMillis = d.lastUpdatedMillis,
                latestChapterLabel = d.latestChapterLabel,
                recentChaptersSummary = d.recentChaptersSummary,
                altTitles = savedAliases,
                matchScore = match.score,
                matchKind = match.kind,
                matchLabel = match.badgeLabel,
                matchTier = MatchTier.DIRECT,
                relatedThemeLabel = match.relatedThemeLabel,
                coverRefererUrl = resolvedReferer,
                chapterCountKind = d.chapterCountKind
            )
        }
    }
    }

    private fun normalizeAuthorToken(raw: String): String {
        val cleaned = raw.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
        return if (cleaned in setOf("", "unknown", "n a", "na", "anon", "anonymous")) "" else cleaned
    }

    private fun authorsCompatible(a: String, b: String): Boolean {
        val na = normalizeAuthorToken(a)
        val nb = normalizeAuthorToken(b)
        if (na.isEmpty() || nb.isEmpty()) return true
        if (na == nb || na.contains(nb) || nb.contains(na)) return true
        val ta = na.split(' ').filter { it.length >= 3 }.toSet()
        val tb = nb.split(' ').filter { it.length >= 3 }.toSet()
        return ta.isNotEmpty() && tb.isNotEmpty() && ta.intersect(tb).isNotEmpty()
    }

    private fun candidateAliasKeys(c: SmartSearchCandidate): Set<String> {
        val keys = LinkedHashSet<String>()
        if (c.normalizedKey.isNotBlank()) keys.add(c.normalizedKey)
        val titleNorm = normalizeTitleKey(c.title)
        if (titleNorm.isNotBlank()) keys.add(titleNorm)
        for (alt in c.altTitles) {
            val k = normalizeTitleKey(alt)
            if (k.length >= 3) keys.add(k)
        }
        return keys
    }

    fun buildRankedGroups(candidates: List<SmartSearchCandidate>): List<SmartSearchGroup> {
        val valid = candidates.filter { it.normalizedKey.isNotBlank() }
        if (valid.isEmpty()) return emptyList()

        data class CompositeCluster(
            val primaryKey: String,
            val allKeys: MutableSet<String>,
            val members: MutableList<SmartSearchCandidate>,
            val sourceIds: MutableSet<String>
        )

        val clusters = mutableListOf<CompositeCluster>()
        val ordered = valid.sortedByDescending { it.matchScore }

        for (candidate in ordered) {
            val cKeys = candidateAliasKeys(candidate)
            val srcKey = candidate.sourceId.ifBlank { candidate.sourceName }.lowercase()

            val targetCluster = clusters.firstOrNull { cluster ->
                val sharesExactTitle = candidate.normalizedKey == cluster.primaryKey
                val sharesAliasAcrossSources = srcKey !in cluster.sourceIds && cKeys.any { it in cluster.allKeys }
                if (!sharesExactTitle && !sharesAliasAcrossSources) return@firstOrNull false
                val authorOk = cluster.members.all { existing ->
                    authorsCompatible(existing.author, candidate.author)
                }
                authorOk
            }

            if (targetCluster != null) {
                targetCluster.members.add(candidate)
                targetCluster.allKeys.addAll(cKeys)
                if (srcKey.isNotBlank()) targetCluster.sourceIds.add(srcKey)
            } else {
                clusters.add(
                    CompositeCluster(
                        primaryKey = candidate.normalizedKey,
                        allKeys = cKeys.toMutableSet(),
                        members = mutableListOf(candidate),
                        sourceIds = if (srcKey.isNotBlank()) mutableSetOf(srcKey) else mutableSetOf()
                    )
                )
            }
        }

        return clusters
            .map { cluster ->
                val uniqueBySource = cluster.members
                    .sortedByDescending { it.matchScore }
                    .distinctBy { it.sourceName.lowercase() }
                    .sortedWith(
                        compareByDescending<SmartSearchCandidate> { it.matchScore }
                            .thenBy { c ->
                                DefaultSourcesCatalog.ALL.indexOfFirst {
                                    it.id == c.sourceId || it.name.equals(c.sourceName, ignoreCase = true)
                                }.takeIf { it >= 0 } ?: 99
                            }
                    )
                val representative = uniqueBySource.maxByOrNull { c ->
                    var score = (c.matchScore * 100.0).toInt()
                    if (c.coverUrl.isNotBlank()) score += 40
                    if (c.status != ManhwaStatus.UNKNOWN) score += 15
                    if (c.totalChapters > 0L) score += 15
                    score
                } ?: uniqueBySource.first()
                val genres = representative.rawTags.distinct().take(4)
                val mergedAlts = TitleMatchHelper.mergeAltTitles(
                    representative.title,
                    cluster.members.flatMap { listOf(it.title) + it.altTitles }
                )
                SmartSearchGroup(
                    normalizedKey = cluster.primaryKey,
                    displayTitle = representative.title,
                    coverUrl = representative.coverUrl,
                    genres = genres,
                    candidates = uniqueBySource,
                    altTitles = mergedAlts,
                    matchScore = representative.matchScore,
                    matchKind = representative.matchKind,
                    matchLabel = representative.matchLabel,
                    matchTier = MatchTier.DIRECT,
                    relatedThemeLabel = representative.relatedThemeLabel,
                    coverRefererUrl = representative.coverRefererUrl,
                    representativeCandidateId = representative.candidateId
                )
            }
            .sortedWith(
                compareByDescending<SmartSearchGroup> { it.matchScore }
                    .thenByDescending { it.candidates.size }
            )
            .take(24)
    }

    fun searchProgressive(
        fetcher: MultiSourceFetcher,
        searchTargets: List<ManhwaSource>,
        query: String,
        preferredLang: String,
        cacheMap: MutableMap<String, Map<String, List<SmartSearchCandidate>>>,
        expandQuery: suspend (String) -> TitleQueryExpansion?,
        perSourceTimeoutMs: Long = DEFAULT_PER_SOURCE_TIMEOUT_MS,
        mainWallClockMs: Long = DEFAULT_MAIN_WALL_CLOCK_MS,
        maxConcurrency: Int = 3,
        generationId: Long = 0L
    ): Flow<SmartSearchOutcome> = channelFlow {
        val isEn = !preferredLang.equals("id", ignoreCase = true)
        val localCorePhrases = TitleMatchHelper.extractCoreSearchPhrases(query)
        val localRelatedThemes = TitleMatchHelper.extractLocalRelatedThemes(query)
        val queryNorm = normalizeTitleKey(query)
        val startedAtMs = System.currentTimeMillis()

        val initialStatuses = searchTargets.associate { src ->
            src.id to SmartSearchSourceStatus(
                sourceId = src.id,
                sourceName = src.name,
                statusCode = SmartSearchSourceStatusCode.LOADING,
                message = if (isEn) "Searching..." else "Mencari..."
            )
        }.toMutableMap()

        val resultsById = linkedMapOf<String, SourceFetchResult>()
        var currentVariants = localCorePhrases.distinctBy(::normalizeTitleKey).take(4)

        fun buildSnapshot(aiExpansion: TitleQueryExpansion?): SmartSearchOutcome {
            val relatedThemes = buildList {
                aiExpansion?.relatedThemes?.let(::addAll)
                addAll(localRelatedThemes)
            }.map { it.trim() }
                .filter { it.length >= 3 && normalizeTitleKey(it) != queryNorm }
                .distinctBy { normalizeTitleKey(it) }
                .take(4)

            val allScoringVariants = buildList {
                aiExpansion?.allAliases?.let(::addAll)
                aiExpansion?.primaryVariants?.let(::addAll)
                aiExpansion?.coreKeywords?.let(::addAll)
                addAll(localCorePhrases)
            }.map { it.trim() }
                .filter { it.length >= 3 }
                .distinctBy { normalizeTitleKey(it) }

            val freshDirect = scoreDirectCandidates(
                results = resultsById.values,
                query = query,
                allScoringVariants = allScoringVariants,
                relatedThemes = relatedThemes
            )
            val freshBySourceId = freshDirect.groupBy { it.sourceId }
            val successfulSourceIds = resultsById.values.filter { it.success }.map { it.sourceId }.toSet()

            val mergedMap = LinkedHashMap<String, List<SmartSearchCandidate>>()
            if (queryNorm.isNotBlank()) {
                val previous = cacheMap[queryNorm].orEmpty()
                previous.forEach { (srcId, list) ->
                    if (srcId !in successfulSourceIds) mergedMap[srcId] = list
                }
                freshBySourceId.forEach { (srcId, list) ->
                    if (list.isNotEmpty()) mergedMap[srcId] = list
                }
                if (mergedMap.isNotEmpty()) {
                    cacheMap[queryNorm] = mergedMap
                }
            } else {
                mergedMap.putAll(freshBySourceId)
            }

            resultsById.values.forEach { res ->
                val count = freshBySourceId[res.sourceId]?.size ?: 0
                initialStatuses[res.sourceId] = toSmartSearchSourceStatus(res, count, isEn = isEn)
            }

            val orderedStatuses = searchTargets.mapNotNull { initialStatuses[it.id] }
            val groups = buildRankedGroups(mergedMap.values.flatten())
            return SmartSearchOutcome(
                groups = groups,
                statuses = resultsById.values.map(::toStatusSummary),
                expandedVariants = currentVariants,
                sourceStatuses = orderedStatuses
            )
        }

        try {
            supervisorScope {
            // Launch AI expansion lazily in parallel without blocking primary source results
            val aiDeferred = async(start = CoroutineStart.LAZY) {
                try {
                    withTimeoutOrNull(DEFAULT_AI_WAIT_BUDGET_MS) { expandQuery(query) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            aiDeferred.start()

            // Emit initial LOADING state for all 6 sites immediately
            send(buildSnapshot(null))

            // Primary progressive pass with hard wall-clock deadline & NETWORK_ONLY
            withTimeoutOrNull(mainWallClockMs) {
                fetcher.searchTitlesAcrossSourcesFlow(
                    sources = searchTargets,
                    query = query,
                    expandedQueries = localCorePhrases,
                    preferredLang = preferredLang,
                    limitPerSource = DEFAULT_SEARCH_DISPLAY_LIMIT,
                    perSourceTimeoutMs = perSourceTimeoutMs,
                    maxConcurrency = maxConcurrency,
                    smartSearchGenerationId = generationId
                ).collect { res ->
                    resultsById[res.sourceId] = res
                    send(buildSnapshot(null))
                }
            }

            // Any source that didn't finish before the global wall-clock deadline is marked TIMEOUT honestly
            searchTargets.forEach { src ->
                if (src.id !in resultsById) {
                    val elapsed = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                    resultsById[src.id] = SourceFetchResult(
                        sourceId = src.id,
                        sourceName = src.name,
                        items = emptyList(),
                        statusMessage = if (isEn) "Search time limit reached" else "Batas waktu pencarian tercapai",
                        success = false,
                        endpointUrl = src.baseUrl,
                        fetchState = SourceFetchState.TIMEOUT,
                        failureCategory = FetchFailureCategory.TIMEOUT,
                        durationMs = elapsed
                    )
                }
            }
            send(buildSnapshot(null))

            // Non-blocking AI expansion merge & optional single supplemental retry ONLY if time remains
            val remainingMs = (mainWallClockMs - (System.currentTimeMillis() - startedAtMs)).coerceAtLeast(0L)
            val aiExpansion = try {
                withTimeoutOrNull(minOf(DEFAULT_AI_WAIT_BUDGET_MS, remainingMs.coerceAtLeast(400L))) {
                    aiDeferred.await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } finally {
                if (aiDeferred.isActive) aiDeferred.cancel()
            }

            if (aiExpansion != null) {
                val localKeySet = (localCorePhrases + query).map(::normalizeTitleKey).toSet()
                val aiOnlyFetchKeywords = buildList {
                    aiExpansion.coreKeywords.let(::addAll)
                    aiExpansion.primaryVariants.let(::addAll)
                }.map { it.trim() }
                    .filter { it.length >= 3 && normalizeTitleKey(it) !in localKeySet }
                    .distinctBy { normalizeTitleKey(it) }
                    .take(2)

                currentVariants = (localCorePhrases + aiOnlyFetchKeywords)
                    .distinctBy(::normalizeTitleKey)
                    .take(5)

                val retryTargetIds = resultsById.values
                    .filter { it.success && it.items.isEmpty() }
                    .map { it.sourceId }
                    .toSet()

                val budgetAfterAi = (mainWallClockMs - (System.currentTimeMillis() - startedAtMs)).coerceAtLeast(0L)
                if (aiOnlyFetchKeywords.isNotEmpty() && retryTargetIds.isNotEmpty() && budgetAfterAi >= 2_500L) {
                    val retrySources = searchTargets.filter { it.id in retryTargetIds }
                    withTimeoutOrNull(budgetAfterAi) {
                        fetcher.searchTitlesAcrossSourcesFlow(
                            sources = retrySources,
                            query = aiOnlyFetchKeywords.first(),
                            expandedQueries = aiOnlyFetchKeywords.drop(1),
                            preferredLang = preferredLang,
                            limitPerSource = DEFAULT_SEARCH_DISPLAY_LIMIT,
                            perSourceTimeoutMs = minOf(perSourceTimeoutMs, budgetAfterAi),
                            maxConcurrency = maxConcurrency,
                            smartSearchGenerationId = generationId
                        ).collect { extra ->
                            if (extra.items.isNotEmpty()) {
                                resultsById[extra.sourceId] = extra
                                send(buildSnapshot(aiExpansion))
                            }
                        }
                    }
                }
                send(buildSnapshot(aiExpansion))
            }
            }
        } finally {
            fetcher.finishSmartSearchGeneration(generationId)
        }
    }
}
