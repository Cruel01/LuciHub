package com.example.data.browse

import com.example.data.model.FetchCursor
import com.example.data.model.ManhwaSource
import com.example.data.model.normalizeTitleKey
import com.example.data.network.FetchedManhwaDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates multi-source remote catalog browsing with:
 * - Independent BrowseSourceState cursor & buffer per source (NEVER touching Batch Fetch cursors).
 * - Filter-change session cancellation (old session results are discarded).
 * - Concurrency cap (max 3 in-flight requests) & partial-result fault isolation.
 * - Memory cache keyed by (sourceId, category, genres, status, query, cursor).
 */
class CatalogBrowseCoordinator(
    private val registry: SiteBrowseHandlerRegistry,
    private val pageSize: Int = 20,
    private val maxConcurrency: Int = 3
) {
    private val sessionSeq = AtomicLong(0L)
    private val pageCache = ConcurrentHashMap<CatalogBrowseCacheKey, CatalogBrowsePage>()
    private val rawItemsBySource = ConcurrentHashMap<String, MutableList<Pair<String, CatalogSourceVariant>>>()

    private val _state = MutableStateFlow(CatalogBrowseUiState())
    val state: StateFlow<CatalogBrowseUiState> = _state.asStateFlow()

    fun cancelActiveSession() {
        sessionSeq.incrementAndGet()
    }

    fun clearCache() {
        pageCache.clear()
    }

    private fun buildCacheKey(request: CatalogBrowseRequest): CatalogBrowseCacheKey {
        val genresKey = request.genres.map { it.trim().lowercase() }.filter { it.isNotBlank() }.sorted().joinToString(",")
        val cursorKey = when (val c = request.cursor) {
            null -> "start"
            is FetchCursor.PageNumber -> "p:${c.page}"
            is FetchCursor.Offset -> "o:${c.offset}:${c.limit}"
            is FetchCursor.NextUrl -> "u:${c.url}"
            is FetchCursor.CursorToken -> "t:${c.token}"
        }
        return CatalogBrowseCacheKey(
            sourceId = request.source.id,
            category = request.category,
            genresKey = genresKey,
            statusName = request.status?.name ?: "ALL",
            queryNorm = normalizeTitleKey(request.query),
            cursorKey = cursorKey
        )
    }

    private fun resolveTargetSources(
        sources: List<ManhwaSource>,
        filter: CatalogBrowseFilter
    ): List<ManhwaSource> {
        val caps = registry.capabilitiesMap(sources)
        val capable = sources.filter { src ->
            val cap = caps[src.id] ?: return@filter false
            filter.category in cap.categories
        }
        val selectedIds = filter.selectedSourceIds
        return when {
            selectedIds == null -> capable
            selectedIds.isEmpty() -> emptyList()
            else -> capable.filter { it.id in selectedIds }
        }
    }

    suspend fun startSession(
        sources: List<ManhwaSource>,
        filter: CatalogBrowseFilter,
        forceRefresh: Boolean = false
    ) {
        val sessionIdNum = sessionSeq.incrementAndGet()
        val sessionId = "browse_$sessionIdNum"
        if (forceRefresh) {
            pageCache.clear()
        }
        rawItemsBySource.clear()

        val capsMap = registry.capabilitiesMap(sources)
        val explicitEmptySelection = filter.selectedSourceIds != null && filter.selectedSourceIds.isEmpty()
        val targets = resolveTargetSources(sources, filter)

        if (explicitEmptySelection || targets.isEmpty()) {
            _state.value = CatalogBrowseUiState(
                sessionId = sessionId,
                filter = filter,
                availableSources = sources,
                capabilitiesBySourceId = capsMap,
                sourceStates = emptyMap(),
                feed = emptyList(),
                isInitialLoading = false,
                isLoadingMore = false,
                hasNoSourceSelected = explicitEmptySelection
            )
            return
        }

        val initialStates = targets.associate { src ->
            src.id to BrowseSourceState(
                sourceId = src.id,
                sourceName = src.name,
                cursor = null,
                isLoading = true,
                status = BrowseSourceStatus.LOADING
            )
        }
        _state.value = CatalogBrowseUiState(
            sessionId = sessionId,
            filter = filter,
            availableSources = sources,
            capabilitiesBySourceId = capsMap,
            sourceStates = initialStates,
            feed = emptyList(),
            isInitialLoading = true,
            isLoadingMore = false,
            hasNoSourceSelected = false
        )

        fetchTargets(
            sessionIdNum = sessionIdNum,
            sessionId = sessionId,
            targets = targets,
            filter = filter,
            isLoadMore = false
        )
    }

    suspend fun loadMore() {
        val current = _state.value
        if (current.isInitialLoading || current.isLoadingMore || current.hasNoSourceSelected) return
        val sessionIdNum = sessionSeq.get()
        if (current.sessionId != "browse_$sessionIdNum") return

        val targets = current.availableSources.filter { src ->
            val st = current.sourceStates[src.id] ?: return@filter false
            !st.isExhausted && !st.isLoading && st.cursor != null &&
                st.status in setOf(BrowseSourceStatus.SUCCESS, BrowseSourceStatus.EMPTY_CONFIRMED)
        }
        if (targets.isEmpty()) return

        val updatedStates = current.sourceStates.toMutableMap()
        targets.forEach { src ->
            updatedStates[src.id]?.let { prev ->
                updatedStates[src.id] = prev.copy(isLoading = true, status = BrowseSourceStatus.LOADING, error = null)
            }
        }
        _state.value = current.copy(sourceStates = updatedStates, isLoadingMore = true)

        fetchTargets(
            sessionIdNum = sessionIdNum,
            sessionId = current.sessionId,
            targets = targets,
            filter = current.filter,
            isLoadMore = true
        )
    }

    suspend fun retrySource(sourceId: String) {
        val current = _state.value
        val src = current.availableSources.firstOrNull { it.id == sourceId } ?: return
        val sessionIdNum = sessionSeq.get()
        if (current.sessionId != "browse_$sessionIdNum") return

        val prev = current.sourceStates[sourceId] ?: BrowseSourceState(sourceId = sourceId, sourceName = src.name)
        val updatedStates = current.sourceStates.toMutableMap()
        updatedStates[sourceId] = prev.copy(isLoading = true, status = BrowseSourceStatus.LOADING, error = null)
        _state.value = current.copy(sourceStates = updatedStates)

        fetchTargets(
            sessionIdNum = sessionIdNum,
            sessionId = current.sessionId,
            targets = listOf(src),
            filter = current.filter,
            isLoadMore = prev.cursor != null
        )
    }

    private suspend fun fetchTargets(
        sessionIdNum: Long,
        sessionId: String,
        targets: List<ManhwaSource>,
        filter: CatalogBrowseFilter,
        isLoadMore: Boolean
    ) {
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 3))
        try {
            supervisorScope {
                targets.forEach { src ->
                    launch(Dispatchers.IO) {
                        val handler = registry.handlerFor(src) ?: return@launch
                        val prevState = _state.value.sourceStates[src.id]
                        var cursor = prevState?.cursor
                        val request = CatalogBrowseRequest(
                            source = src,
                            category = filter.category,
                            genres = filter.genres,
                            status = filter.status,
                            query = filter.query,
                            cursor = cursor,
                            pageSize = pageSize,
                            sessionId = sessionId
                        )
                        val page = try {
                            semaphore.withPermit {
                                val cacheKey = buildCacheKey(request)
                                val cached = pageCache[cacheKey]
                                cached ?: handler.browse(request).also { fetched ->
                                    if (fetched.status == BrowseSourceStatus.SUCCESS || fetched.status == BrowseSourceStatus.EMPTY_CONFIRMED) {
                                        pageCache[cacheKey] = fetched
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            CatalogBrowsePage(
                                sourceId = src.id,
                                items = emptyList(),
                                nextCursor = cursor,
                                hasReliableOrdering = false,
                                status = BrowseSourceStatus.HTTP_ERROR,
                                errorMessage = e.localizedMessage ?: "Failed to load ${src.name}"
                            )
                        }

                        if (sessionSeq.get() != sessionIdNum) return@launch

                        val newVariants = page.items.map { draft: FetchedManhwaDraft ->
                            draft.title to CatalogWorkDeduplicator.draftToVariant(
                                draft = draft,
                                hasReliableTimestamp = handler.capabilities.providesReliableUpdatedAt
                            )
                        }
                        synchronized(rawItemsBySource) {
                            if (sessionSeq.get() != sessionIdNum) return@synchronized
                            if (newVariants.isNotEmpty()) {
                                val list = rawItemsBySource.getOrPut(src.id) { mutableListOf() }
                                list.addAll(newVariants)
                            }

                            val allCollected = rawItemsBySource.values.flatten()
                            val grouped = CatalogWorkDeduplicator.groupVariants(allCollected, filter.category)
                            val mergedFeed = CatalogBrowseMergeEngine.mergeAndOrder(grouped, filter.category)

                            _state.update { snapshot ->
                                if (snapshot.sessionId != sessionId) {
                                    snapshot
                                } else {
                                    val updatedStates = snapshot.sourceStates.toMutableMap()
                                    val oldSrcState = updatedStates[src.id] ?: BrowseSourceState(sourceId = src.id, sourceName = src.name)
                                    val exhausted = page.status == BrowseSourceStatus.EXHAUSTED ||
                                        (page.status == BrowseSourceStatus.SUCCESS && page.nextCursor == null)
                                    val updatedScanPages = oldSrcState.localScanPages +
                                        if (filter.genres.isNotEmpty() && handler.capabilities.genreMode == GenreFilterMode.LOCAL) 1 else 0
                                    updatedStates[src.id] = oldSrcState.copy(
                                        cursor = page.nextCursor,
                                        bufferedItems = oldSrcState.bufferedItems + newVariants.map { it.second },
                                        isExhausted = exhausted,
                                        isLoading = false,
                                        status = page.status,
                                        httpCode = page.httpCode,
                                        error = page.errorMessage.takeIf {
                                            page.status !in setOf(BrowseSourceStatus.SUCCESS, BrowseSourceStatus.EMPTY_CONFIRMED, BrowseSourceStatus.EXHAUSTED)
                                        },
                                        localScanPages = updatedScanPages
                                    )
                                    val anyLoading = updatedStates.values.any { it.isLoading }
                                    snapshot.copy(
                                        sourceStates = updatedStates,
                                        feed = mergedFeed,
                                        isInitialLoading = if (isLoadMore) snapshot.isInitialLoading else anyLoading,
                                        isLoadingMore = if (isLoadMore) anyLoading else snapshot.isLoadingMore
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            if (sessionSeq.get() == sessionIdNum) {
                _state.update { cur ->
                    if (cur.sessionId == sessionId) {
                        cur.copy(isInitialLoading = false, isLoadingMore = false)
                    } else cur
                }
            }
        }
    }
}
