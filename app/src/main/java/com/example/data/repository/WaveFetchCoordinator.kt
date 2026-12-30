package com.example.data.repository

import com.example.data.model.BulkGetSummary
import com.example.data.model.CandidateProcessingState
import com.example.data.model.CatalogPageResult
import com.example.data.model.CursorPairKey
import com.example.data.model.DuplicateCandidate
import com.example.data.model.DuplicateGroup
import com.example.data.model.FetchCursor
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.PageStatus
import com.example.data.model.SourceCandidateRecord
import com.example.data.model.SourceCursorStorageState
import com.example.data.model.SourceFetchState
import com.example.data.model.SourceStatusSummary
import com.example.data.model.WaveFetchProgress
import com.example.data.model.cleanSynopsisText
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.normalizeTitleKey
import com.example.data.network.DEFAULT_WAVE_CAPACITY
import java.net.URI
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.MangaRouteParser
import com.example.data.network.MultiSourceFetcher
import com.example.data.preferences.PairCursorCommit
import com.example.data.preferences.PairCursorState
import com.example.data.preferences.ReaderPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Contract for atomic per-(sourceId, genre) cursor/exhausted/invalid/fingerprint persistence
 * plus candidate processing state ledger. Implemented by [ReaderPreferencesRepository] in prod
 * and [InMemoryWavePaginationStore] for headless unit tests.
 */
interface WavePaginationStore {
    suspend fun readPairCursorState(source: ManhwaSource, targetGenre: String): PairCursorState
    suspend fun commitPairCursorAtomically(commit: PairCursorCommit)
    suspend fun resetPaginationForPair(
        sourceId: String,
        targetGenre: String,
        resetRejectedCandidates: Boolean = false
    )
    suspend fun resetFingerprintHistory(sourceId: String? = null, targetGenre: String? = null)
    suspend fun upsertCandidateStates(records: List<SourceCandidateRecord>)
    suspend fun readCandidateStates(): Map<String, SourceCandidateRecord>
}

/**
 * Thread-safe in-memory fallback implementing the exact same atomic cursor and candidate-state
 * contract as [ReaderPreferencesRepository] when repositories are created without a [android.content.Context].
 */
class InMemoryWavePaginationStore : WavePaginationStore {
    private val mutex = Mutex()
    private val cursors = mutableMapOf<String, FetchCursor?>()
    private val states = mutableMapOf<String, SourceCursorStorageState>()
    private val invalidReasons = mutableMapOf<String, String>()
    private val fingerprints = mutableMapOf<String, List<String>>()
    private val messages = mutableMapOf<String, String>()
    private val configFps = mutableMapOf<String, String>()
    private val candidates = mutableMapOf<String, SourceCandidateRecord>()

    override suspend fun readPairCursorState(source: ManhwaSource, targetGenre: String): PairCursorState =
        mutex.withLock {
            val pairKey = CursorPairKey.encode(source.id, targetGenre)
            val currentCfg = ReaderPreferencesRepository.computeSourceConfigFingerprint(source)
            val recordedCfg = configFps[source.id]
            val effectiveFps = if (!recordedCfg.isNullOrBlank() && recordedCfg != currentCfg) {
                emptyList()
            } else {
                fingerprints[pairKey].orEmpty()
            }
            PairCursorState(
                pairKey = pairKey,
                cursor = cursors[pairKey],
                storageState = states[pairKey] ?: SourceCursorStorageState.READY,
                invalidReason = invalidReasons[pairKey].orEmpty(),
                recentFingerprints = effectiveFps,
                lastStatusMessage = messages[pairKey].orEmpty()
            )
        }

    override suspend fun commitPairCursorAtomically(commit: PairCursorCommit) = mutex.withLock {
        if (commit.sourceId.isNotBlank() && commit.sourceConfigFingerprint.isNotBlank()) {
            val oldCfg = configFps[commit.sourceId]
            if (!oldCfg.isNullOrBlank() && oldCfg != commit.sourceConfigFingerprint) {
                fingerprints.keys.filter { CursorPairKey.decode(it)?.first == commit.sourceId }
                    .forEach { fingerprints.remove(it) }
            }
            configFps[commit.sourceId] = commit.sourceConfigFingerprint
        }
        if (commit.nextCursor != null) {
            cursors[commit.pairKey] = commit.nextCursor
        }
        states[commit.pairKey] = commit.storageState
        if (commit.storageState == SourceCursorStorageState.CURSOR_INVALID) {
            invalidReasons[commit.pairKey] = commit.invalidReason.ifBlank { "Cursor tidak valid" }
        } else {
            invalidReasons.remove(commit.pairKey)
        }
        messages[commit.pairKey] = commit.errorMessage
        val fp = commit.newFingerprint?.trim().orEmpty()
        if (fp.isNotBlank()) {
            fingerprints[commit.pairKey] = (fingerprints[commit.pairKey].orEmpty().filterNot { it == fp } + fp)
                .takeLast(ReaderPreferencesRepository.MAX_FINGERPRINT_WINDOW)
        }
    }

    override suspend fun resetPaginationForPair(
        sourceId: String,
        targetGenre: String,
        resetRejectedCandidates: Boolean
    ) = mutex.withLock {
        val pairKey = CursorPairKey.encode(sourceId, targetGenre)
        val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
        cursors.remove(pairKey)
        states.remove(pairKey)
        invalidReasons.remove(pairKey)
        fingerprints.remove(pairKey)
        messages.remove(pairKey)
        if (resetRejectedCandidates) {
            candidates.entries.removeIf { (_, rec) ->
                rec.sourceId == sourceId.trim() &&
                    (genreNorm == CursorPairKey.ALL_GENRES_KEY || rec.genreKey == genreNorm) &&
                    rec.state == CandidateProcessingState.REJECTED
            }
        }
    }

    override suspend fun resetFingerprintHistory(sourceId: String?, targetGenre: String?) = mutex.withLock {
        if (sourceId.isNullOrBlank()) {
            fingerprints.clear()
            states.entries.forEach { (k, st) ->
                if (st == SourceCursorStorageState.PAGINATION_LOOP) {
                    states[k] = SourceCursorStorageState.READY
                    messages[k] = ""
                }
            }
        } else {
            val pairKey = CursorPairKey.encode(sourceId, targetGenre.orEmpty())
            fingerprints.remove(pairKey)
            if (states[pairKey] == SourceCursorStorageState.PAGINATION_LOOP) {
                states[pairKey] = SourceCursorStorageState.READY
                messages[pairKey] = ""
            }
        }
    }

    override suspend fun upsertCandidateStates(records: List<SourceCandidateRecord>) = mutex.withLock {
        records.forEach { candidates[it.candidateKey] = it }
    }

    override suspend fun readCandidateStates(): Map<String, SourceCandidateRecord> = mutex.withLock {
        candidates.toMap()
    }
}

/**
 * Storage port allowing Cloud ([HalamanRepository]) and Guest ([GuestLocalRepository]) to share
 * the exact same [WaveFetchCoordinator] scheduler, dual reservation, and commit logic.
 */
interface WaveLibraryPort {
    suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String)
    suspend fun persistSingleDraft(
        key: String,
        draft: FetchedManhwaDraft,
        existing: ManhwaItem?
    ): ManhwaItem
}

/**
 * Single process-wide wave-fetch coordinator enforcing:
 * - One active wave commit session at a time via [commitMutex]
 * - Strict 1-page-per-request contract via [MultiSourceFetcher.fetchCatalogPage]
 * - Dual reservation: [Semaphore] capacity limit (3 concurrent sources) + serialized commit quota
 *   (up to 50 NEW unique `normalizedTitleKey` groups; scanlation alternatives continue attaching
 *   to already-admitted groups)
 * - At-least-once idempotent commit order: persist library items & candidate states BEFORE
 *   atomically committing `(cursor, exhausted, invalid, bounded 8-page fingerprint window)`
 * - Hold-back cursor on mid-page quota cutoff, in-flight overshoot, persistence error, or loop
 */
object WaveFetchCoordinator {
    const val MAX_CONCURRENT_SOURCES = 3
    const val MAX_PAGES_PER_SOURCE_PER_WAVE = 5
    const val MAX_PAGES_PER_SINGLE_SOURCE_WAVE = 20
    const val DEFAULT_MAX_NEW_GROUPS = DEFAULT_WAVE_CAPACITY

    private val commitMutex = Mutex()

    internal fun canonicalizeSourceUrl(rawUrl: String): String {
        val clean = rawUrl.trim()
        if (!clean.startsWith("http://", ignoreCase = true) && !clean.startsWith("https://", ignoreCase = true)) {
            return ""
        }
        return runCatching {
            val uri = URI(clean)
            val host = uri.host?.lowercase()?.removePrefix("www.").orEmpty()
            if (host.isBlank()) return ""
            val path = uri.rawPath.orEmpty()
                .lowercase()
                .replace(Regex("/+"), "/")
                .trimEnd('/')
            "$host$path"
        }.getOrElse {
            clean.substringBefore('?').substringBefore('#')
                .lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("www.")
                .replace(Regex("/+"), "/")
                .trimEnd('/')
        }
    }

    private fun buildExternalIdKeys(sourceId: String, sourceNames: List<String>, externalId: String): List<String> {
        val ext = externalId.trim().lowercase()
        if (ext.isBlank()) return emptyList()
        return buildList {
            val sid = sourceId.trim().lowercase()
            if (sid.isNotBlank()) add("id:$sid|$ext")
            sourceNames.forEach { name ->
                val sn = name.trim().lowercase()
                if (sn.isNotBlank()) add("nm:$sn|$ext")
            }
        }.distinct()
    }

    suspend fun runWave(
        fetcher: MultiSourceFetcher,
        store: WavePaginationStore,
        libraryPort: WaveLibraryPort,
        sources: List<ManhwaSource>,
        existingLibrary: List<ManhwaItem>,
        query: String = "",
        preferredLang: String = "id",
        selectedSourceIds: Set<String>? = null,
        targetGenre: String = "",
        maxNewGroups: Int = DEFAULT_MAX_NEW_GROUPS,
        pageBySourceId: Map<String, Int> = emptyMap(),
        validateReadableChapters: Boolean = false,
        onProgress: (WaveFetchProgress) -> Unit = {}
    ): Pair<BulkGetSummary, List<DuplicateGroup>> = commitMutex.withLock {
        val safeQuota = maxNewGroups.coerceIn(1, DEFAULT_WAVE_CAPACITY)
        val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
        val normalizedAll = curatedBuiltInSources(sources)
        val targetSources = when {
            !selectedSourceIds.isNullOrEmpty() -> normalizedAll.filter { it.id in selectedSourceIds }
            else -> {
                val enabledOnes = normalizedAll.filter { it.enabled }
                enabledOnes.ifEmpty {
                    normalizedAll.filter { it.id == "src_luacomic" || it.name.contains("lua", true) }.take(1)
                }
            }
        }
        val maxPagesForRun = if (targetSources.size == 1) {
            MAX_PAGES_PER_SINGLE_SOURCE_WAVE
        } else {
            MAX_PAGES_PER_SOURCE_PER_WAVE
        }

        // 3-layer deduplication index:
        // 1) normalizedTitleKey (primary + altTitles)
        // 2) canonicalSourceUrl (normalized host + path without query/fragment/trailing slash)
        // 3) scoped externalId (sourceId / sourceName + externalId)
        val existingByKey = mutableMapOf<String, ManhwaItem>()
        val existingByCanonicalUrl = mutableMapOf<String, ManhwaItem>()
        val existingByExternalId = mutableMapOf<String, ManhwaItem>()
        fun indexExistingItem(item: ManhwaItem) {
            val primaryKey = item.normalizedKey.ifBlank { normalizeTitleKey(item.title) }
            if (primaryKey.isNotBlank()) {
                existingByKey[primaryKey] = item
            }
            item.altTitles.forEach { alt ->
                val altKey = normalizeTitleKey(alt)
                if (altKey.isNotBlank() && !existingByKey.containsKey(altKey)) {
                    existingByKey[altKey] = item
                }
            }
            item.sourceUrls.forEach { u ->
                val canon = canonicalizeSourceUrl(u)
                if (canon.isNotBlank() && !existingByCanonicalUrl.containsKey(canon)) {
                    existingByCanonicalUrl[canon] = item
                }
            }
            buildExternalIdKeys(item.primarySourceId, item.sourceNames, item.externalId).forEach { ek ->
                if (!existingByExternalId.containsKey(ek)) {
                    existingByExternalId[ek] = item
                }
            }
        }
        existingLibrary.forEach(::indexExistingItem)

        fun findExistingMatch(draft: FetchedManhwaDraft, normKey: String): ManhwaItem? {
            if (normKey.isNotBlank()) {
                existingByKey[normKey]?.let { return it }
            }
            for (alt in draft.altTitles) {
                val ak = normalizeTitleKey(alt)
                if (ak.isNotBlank()) {
                    existingByKey[ak]?.let { return it }
                }
            }
            val canonUrl = canonicalizeSourceUrl(draft.sourceUrl)
            if (canonUrl.isNotBlank()) {
                existingByCanonicalUrl[canonUrl]?.let { return it }
            }
            for (ek in buildExternalIdKeys(draft.sourceId, listOf(draft.sourceName), draft.externalId)) {
                existingByExternalId[ek]?.let { return it }
            }
            return null
        }

        val candidateStateMap = store.readCandidateStates().toMutableMap()

        // Track per-source runtime wave state
        val sourceStateMap = linkedMapOf<String, PairCursorState>()
        val sourceActiveCursor = linkedMapOf<String, FetchCursor?>()
        val sourcePagesFetched = mutableMapOf<String, Int>()
        val sourceItemsReturned = mutableMapOf<String, Int>()
        val sourceRejectedJunk = mutableMapOf<String, Int>()
        val sourceFinalResult = mutableMapOf<String, CatalogPageResult>()
        val sourceFinalStorageState = mutableMapOf<String, SourceCursorStorageState>()
        val sourceFinalMessage = mutableMapOf<String, String>()
        val sourceSucceededAny = mutableSetOf<String>()
        val eligibleQueue = ArrayDeque<ManhwaSource>()

        val reachedEndSources = mutableListOf<String>()
        val paginationLoopSources = mutableListOf<String>()
        val invalidCursorSources = mutableListOf<String>()
        val unsupportedSources = mutableListOf<String>()
        val failedSources = mutableListOf<String>()

        for (src in targetSources) {
            val pairState = store.readPairCursorState(src, targetGenre)
            sourceStateMap[src.id] = pairState
            sourcePagesFetched[src.id] = 0
            sourceItemsReturned[src.id] = 0
            sourceRejectedJunk[src.id] = 0

            val initialCursor = pairState.cursor ?: pageBySourceId[src.id]?.takeIf { it > 1 }?.let {
                FetchCursor.PageNumber(it)
            }
            sourceActiveCursor[src.id] = initialCursor

            when (pairState.storageState) {
                SourceCursorStorageState.CURSOR_INVALID -> {
                    sourceFinalStorageState[src.id] = SourceCursorStorageState.CURSOR_INVALID
                    sourceFinalMessage[src.id] = pairState.invalidReason.ifBlank {
                        "Cursor tidak dapat dibaca — reset ke Hal. 1 diperlukan."
                    }
                    invalidCursorSources.add(src.name)
                }
                SourceCursorStorageState.EXHAUSTED -> {
                    sourceFinalStorageState[src.id] = SourceCursorStorageState.EXHAUSTED
                    sourceFinalMessage[src.id] = "Semua halaman sudah diambil. Reset pagination untuk mulai ulang."
                    reachedEndSources.add(src.name)
                }
                SourceCursorStorageState.PAGINATION_LOOP -> {
                    sourceFinalStorageState[src.id] = SourceCursorStorageState.PAGINATION_LOOP
                    sourceFinalMessage[src.id] = pairState.lastStatusMessage.ifBlank {
                        "Loop paginasi terdeteksi. Reset pagination untuk mengambil ulang."
                    }
                    paginationLoopSources.add(src.name)
                }
                SourceCursorStorageState.UNSUPPORTED -> {
                    sourceFinalStorageState[src.id] = SourceCursorStorageState.UNSUPPORTED
                    sourceFinalMessage[src.id] = pairState.lastStatusMessage.ifBlank {
                        "Sumber ini belum mendukung paginasi otomatis."
                    }
                    unsupportedSources.add(src.name)
                }
                SourceCursorStorageState.READY,
                SourceCursorStorageState.TRANSIENT_FAILURE -> {
                    eligibleQueue.addLast(src)
                }
            }
        }

        // Group tracking for this wave
        val admittedNewGroupKeys = linkedSetOf<String>()
        val singlePersistedByKey = linkedMapOf<String, Pair<FetchedManhwaDraft, ManhwaItem>>()
        val duplicateDraftsByKey = linkedMapOf<String, MutableList<FetchedManhwaDraft>>()
        var newlyAddedCount = 0
        var updatedCount = 0
        var scanlationAddedCount = 0
        var skippedExistingCount = 0
        var skippedEmptyCount = 0
        var totalRejectedJunk = 0

        val pageSemaphore = Semaphore(MAX_CONCURRENT_SOURCES)
        val perWaveCommitLock = Mutex()
        var stopLaunchingNewPages = false

        // Round-robin wave loop: launches up to 3 different sources per batch (1 req/source at a time).
        while (eligibleQueue.isNotEmpty() && !stopLaunchingNewPages) {
            val batch = mutableListOf<ManhwaSource>()
            while (batch.size < MAX_CONCURRENT_SOURCES && eligibleQueue.isNotEmpty()) {
                val nextSrc = eligibleQueue.removeFirst()
                if ((sourcePagesFetched[nextSrc.id] ?: 0) < maxPagesForRun) {
                    batch.add(nextSrc)
                }
            }
            if (batch.isEmpty()) break

            // Capture current cursor for each source in this parallel round
            val batchRequests = batch.map { src -> src to sourceActiveCursor[src.id] }
            batchRequests.firstOrNull()?.let { (firstSrc, firstCursor) ->
                onProgress(
                    WaveFetchProgress(
                        sourceId = firstSrc.id,
                        sourceName = firstSrc.name,
                        currentPageLabel = firstCursor?.displayPageLabel().orEmpty().ifBlank { "Hal. 1" },
                        newlyAddedCount = admittedNewGroupKeys.size,
                        targetCount = safeQuota,
                        skippedExistingCount = skippedExistingCount,
                        pagesScanned = sourcePagesFetched.values.sum()
                    )
                )
            }
            val batchResults = coroutineScope {
                batchRequests.map { (src, reqCursor) ->
                    async {
                        pageSemaphore.withPermit {
                            val res = try {
                                fetcher.fetchCatalogPage(
                                    source = src,
                                    cursor = reqCursor,
                                    query = query,
                                    preferredLang = preferredLang,
                                    targetGenre = targetGenre,
                                    maxItemsHint = safeQuota,
                                    lightweightSearch = false
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                CatalogPageResult(
                                    sourceId = src.id,
                                    sourceName = src.name,
                                    status = PageStatus.TRANSIENT_FAILURE,
                                    errorMessage = e.localizedMessage ?: "Gagal terhubung ke ${src.name}",
                                    errorDetail = e.message.orEmpty(),
                                    currentCursorLabel = reqCursor?.displayPageLabel().orEmpty(),
                                    failureCategory = FetchFailureCategory.NETWORK_ERROR
                                )
                            }
                            Triple(src, reqCursor, res)
                        }
                    }
                }.awaitAll()
            }

            // Serialized Commit Coordinator processes batch results strictly one page at a time
            val requeueList = mutableListOf<ManhwaSource>()
            for ((src, reqCursor, pageRes) in batchResults) {
                perWaveCommitLock.withLock {
                    val pairKey = CursorPairKey.encode(src.id, targetGenre)
                    val configFp = ReaderPreferencesRepository.computeSourceConfigFingerprint(src)
                    val pairState = sourceStateMap[src.id]!!
                    sourceFinalResult[src.id] = pageRes
                    sourcePagesFetched[src.id] = (sourcePagesFetched[src.id] ?: 0) + 1
                    sourceRejectedJunk[src.id] = (sourceRejectedJunk[src.id] ?: 0) + pageRes.rejectedJunkCount
                    totalRejectedJunk += pageRes.rejectedJunkCount

                    when (pageRes.status) {
                        PageStatus.UNSUPPORTED -> {
                            val msg = pageRes.errorMessage.ifBlank { "Sumber tidak mendukung paginasi halaman." }
                            store.commitPairCursorAtomically(
                                PairCursorCommit(
                                    pairKey = pairKey,
                                    nextCursor = reqCursor,
                                    storageState = SourceCursorStorageState.UNSUPPORTED,
                                    sourceId = src.id,
                                    sourceName = src.name,
                                    genre = genreNorm,
                                    lastPageItemsCount = 0,
                                    errorMessage = msg,
                                    sourceConfigFingerprint = configFp
                                )
                            )
                            sourceFinalStorageState[src.id] = SourceCursorStorageState.UNSUPPORTED
                            sourceFinalMessage[src.id] = msg
                            if (src.name !in unsupportedSources) unsupportedSources.add(src.name)
                            return@withLock
                        }

                        PageStatus.TRANSIENT_FAILURE -> {
                            val msg = pageRes.errorMessage.ifBlank { "Gagal sementara memuat ${src.name}." }
                            // Do NOT advance cursor and do NOT append fingerprint on failure.
                            store.commitPairCursorAtomically(
                                PairCursorCommit(
                                    pairKey = pairKey,
                                    nextCursor = reqCursor,
                                    storageState = SourceCursorStorageState.TRANSIENT_FAILURE,
                                    sourceId = src.id,
                                    sourceName = src.name,
                                    genre = genreNorm,
                                    lastPageItemsCount = 0,
                                    errorMessage = msg,
                                    sourceConfigFingerprint = configFp
                                )
                            )
                            sourceFinalStorageState[src.id] = SourceCursorStorageState.TRANSIENT_FAILURE
                            sourceFinalMessage[src.id] = msg
                            if (src.name !in failedSources) failedSources.add(src.name)
                            return@withLock
                        }

                        PageStatus.PAGINATION_LOOP -> {
                            val msg = pageRes.errorMessage.ifBlank {
                                "Server mengembalikan halaman yang sama (loop paginasi)."
                            }
                            store.commitPairCursorAtomically(
                                PairCursorCommit(
                                    pairKey = pairKey,
                                    nextCursor = reqCursor,
                                    storageState = SourceCursorStorageState.PAGINATION_LOOP,
                                    sourceId = src.id,
                                    sourceName = src.name,
                                    genre = genreNorm,
                                    lastPageItemsCount = pageRes.rawItemCount,
                                    errorMessage = msg,
                                    sourceConfigFingerprint = configFp
                                )
                            )
                            sourceFinalStorageState[src.id] = SourceCursorStorageState.PAGINATION_LOOP
                            sourceFinalMessage[src.id] = msg
                            if (src.name !in paginationLoopSources) paginationLoopSources.add(src.name)
                            return@withLock
                        }

                        PageStatus.HAS_NEXT, PageStatus.EXHAUSTED -> {
                            // Check duplicate fingerprint against last 8 committed pages for this pair
                            val fp = pageRes.pageFingerprint?.trim().orEmpty()
                            if (fp.isNotBlank() && fp in pairState.recentFingerprints) {
                                val msg = "Halaman duplikat terdeteksi (loop paginasi). Reset untuk ulang."
                                store.commitPairCursorAtomically(
                                    PairCursorCommit(
                                        pairKey = pairKey,
                                        nextCursor = reqCursor,
                                        storageState = SourceCursorStorageState.PAGINATION_LOOP,
                                        sourceId = src.id,
                                        sourceName = src.name,
                                        genre = genreNorm,
                                        lastPageItemsCount = pageRes.rawItemCount,
                                        errorMessage = msg,
                                        sourceConfigFingerprint = configFp
                                    )
                                )
                                sourceFinalStorageState[src.id] = SourceCursorStorageState.PAGINATION_LOOP
                                sourceFinalMessage[src.id] = msg
                                if (src.name !in paginationLoopSources) paginationLoopSources.add(src.name)
                                return@withLock
                            }

                            val dedupedPageDrafts = pageRes.items
                                .filter { it.normalizedKey.isNotBlank() || normalizeTitleKey(it.title).isNotBlank() }
                                .distinctBy {
                                    val k = it.normalizedKey.ifBlank { normalizeTitleKey(it.title) }
                                    "${it.sourceName.lowercase()}::${it.externalId.ifBlank { it.sourceUrl.ifBlank { k } }}"
                                }

                            val (readableDrafts, pageSkippedEmpty) = if (validateReadableChapters && dedupedPageDrafts.isNotEmpty()) {
                                fetcher.filterReadableDrafts(dedupedPageDrafts, preferredLang = preferredLang)
                            } else {
                                dedupedPageDrafts to 0
                            }
                            skippedEmptyCount += pageSkippedEmpty

                            var pageInterruptedByQuota = false
                            var persistFailed = false
                            var persistErrorMsg = ""
                            val candidateRecordsToWrite = mutableListOf<SourceCandidateRecord>()

                            for (draft in readableDrafts) {
                                val normKey = draft.normalizedKey.ifBlank { normalizeTitleKey(draft.title) }
                                val candIdentity = draft.externalId.ifBlank {
                                    draft.sourceUrl.ifBlank { normKey }
                                }
                                val candidateKey = "${pairKey}::${candIdentity.lowercase()}"
                                val prevState = candidateStateMap[candidateKey]?.state

                                // Skip permanently rejected candidates cleanly
                                if (prevState == CandidateProcessingState.REJECTED) {
                                    skippedExistingCount++
                                    continue
                                }

                                val existing = findExistingMatch(draft, normKey)
                                if (existing != null) {
                                    val existingCanonicalKey = existing.normalizedKey.ifBlank { normalizeTitleKey(existing.title) }.ifBlank { normKey }
                                    val draftCanonUrl = canonicalizeSourceUrl(draft.sourceUrl)
                                    val sameSource = existing.sourceNames.any {
                                        it.equals(draft.sourceName, ignoreCase = true)
                                    } || (existing.primarySourceId.isNotBlank() &&
                                        draft.sourceId.isNotBlank() &&
                                        existing.primarySourceId.equals(draft.sourceId, ignoreCase = true)) ||
                                        (draftCanonUrl.isNotBlank() && existing.sourceUrls.any {
                                            canonicalizeSourceUrl(it) == draftCanonUrl
                                        })
                                    if (sameSource) {
                                        // Existing saved title from same source: skip quota & record ACCEPTED
                                        skippedExistingCount++
                                        val rec = SourceCandidateRecord(
                                            candidateKey = candidateKey,
                                            sourceId = src.id,
                                            genreKey = genreNorm,
                                            normalizedTitleKey = existingCanonicalKey,
                                            state = CandidateProcessingState.ACCEPTED
                                        )
                                        candidateRecordsToWrite.add(rec)
                                        candidateStateMap[candidateKey] = rec
                                        continue
                                    } else {
                                        // Existing saved title from another scanlation: attach to duplicate review (does NOT consume new group quota)
                                        val list = duplicateDraftsByKey.getOrPut(existingCanonicalKey) { mutableListOf() }
                                        if (list.none { it.sourceName.equals(draft.sourceName, ignoreCase = true) }) {
                                            list.add(draft)
                                            scanlationAddedCount++
                                        }
                                        val rec = SourceCandidateRecord(
                                            candidateKey = candidateKey,
                                            sourceId = src.id,
                                            genreKey = genreNorm,
                                            normalizedTitleKey = existingCanonicalKey,
                                            state = CandidateProcessingState.PENDING_REVIEW
                                        )
                                        candidateRecordsToWrite.add(rec)
                                        candidateStateMap[candidateKey] = rec
                                        continue
                                    }
                                }

                                // Candidate for a title NOT yet in library:
                                // If group is already admitted in this wave, ALWAYS attach scanlation alternative even past quota 50!
                                if (normKey in admittedNewGroupKeys) {
                                    val prevSingle = singlePersistedByKey.remove(normKey)
                                    val list = duplicateDraftsByKey.getOrPut(normKey) { mutableListOf() }
                                    if (prevSingle != null && list.none { it.sourceName.equals(prevSingle.first.sourceName, ignoreCase = true) }) {
                                        list.add(prevSingle.first)
                                    }
                                    if (list.none { it.sourceName.equals(draft.sourceName, ignoreCase = true) }) {
                                        list.add(draft)
                                        scanlationAddedCount++
                                    }
                                    val rec = SourceCandidateRecord(
                                        candidateKey = candidateKey,
                                        sourceId = src.id,
                                        genreKey = genreNorm,
                                        normalizedTitleKey = normKey,
                                        state = CandidateProcessingState.PENDING_REVIEW
                                    )
                                    candidateRecordsToWrite.add(rec)
                                    candidateStateMap[candidateKey] = rec
                                    continue
                                }

                                // Check global wave quota (50 unique NEW title groups)
                                if (admittedNewGroupKeys.size >= safeQuota) {
                                    pageInterruptedByQuota = true
                                    stopLaunchingNewPages = true
                                    // Do NOT mark this candidate accepted or advance cursor!
                                    continue
                                }

                                // Reserve new group slot and persist BEFORE advancing cursor
                                try {
                                    val savedItem = libraryPort.persistSingleDraft(normKey, draft, existing = null)
                                    admittedNewGroupKeys.add(normKey)
                                    indexExistingItem(savedItem)
                                    singlePersistedByKey[normKey] = draft to savedItem
                                    newlyAddedCount++
                                    val rec = SourceCandidateRecord(
                                        candidateKey = candidateKey,
                                        sourceId = src.id,
                                        genreKey = genreNorm,
                                        normalizedTitleKey = normKey,
                                        state = CandidateProcessingState.ACCEPTED
                                    )
                                    candidateRecordsToWrite.add(rec)
                                    candidateStateMap[candidateKey] = rec
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    persistFailed = true
                                    persistErrorMsg = e.localizedMessage ?: "Gagal menyimpan judul ke penyimpanan."
                                    break
                                }
                            }

                            // Persist candidate state ledger BEFORE updating cursor/fingerprint
                            if (candidateRecordsToWrite.isNotEmpty()) {
                                store.upsertCandidateStates(candidateRecordsToWrite)
                            }

                            if (persistFailed) {
                                store.commitPairCursorAtomically(
                                    PairCursorCommit(
                                        pairKey = pairKey,
                                        nextCursor = reqCursor,
                                        storageState = SourceCursorStorageState.TRANSIENT_FAILURE,
                                        sourceId = src.id,
                                        sourceName = src.name,
                                        genre = genreNorm,
                                        lastPageItemsCount = readableDrafts.size,
                                        errorMessage = persistErrorMsg,
                                        sourceConfigFingerprint = configFp
                                    )
                                )
                                sourceFinalStorageState[src.id] = SourceCursorStorageState.TRANSIENT_FAILURE
                                sourceFinalMessage[src.id] = persistErrorMsg
                                if (src.name !in failedSources) failedSources.add(src.name)
                                return@withLock
                            }

                            sourceSucceededAny.add(src.id)
                            sourceItemsReturned[src.id] = (sourceItemsReturned[src.id] ?: 0) + readableDrafts.size

                            if (pageInterruptedByQuota) {
                                // HOLD BACK cursor at reqCursor and DO NOT record fingerprint so next wave resumes cleanly
                                val holdMsg = "Kuota $safeQuota judul tercapai; sisa halaman ditahan untuk gelombang berikutnya."
                                store.commitPairCursorAtomically(
                                    PairCursorCommit(
                                        pairKey = pairKey,
                                        nextCursor = reqCursor,
                                        storageState = SourceCursorStorageState.READY,
                                        sourceId = src.id,
                                        sourceName = src.name,
                                        genre = genreNorm,
                                        newFingerprint = null,
                                        lastPageItemsCount = readableDrafts.size,
                                        errorMessage = holdMsg,
                                        sourceConfigFingerprint = configFp
                                    )
                                )
                                sourceActiveCursor[src.id] = reqCursor
                                sourceFinalStorageState[src.id] = SourceCursorStorageState.READY
                                sourceFinalMessage[src.id] = holdMsg
                                return@withLock
                            }

                            val isExhausted = pageRes.status == PageStatus.EXHAUSTED || pageRes.nextCursor == null
                            val nextCursorToCommit = if (isExhausted) reqCursor else pageRes.nextCursor
                            val nextStorageState = if (isExhausted) {
                                SourceCursorStorageState.EXHAUSTED
                            } else {
                                SourceCursorStorageState.READY
                            }
                            val commitMsg = if (isExhausted) {
                                "Semua halaman sudah diambil (${sourceItemsReturned[src.id] ?: 0} diproses)."
                            } else {
                                "Berhasil (${sourceItemsReturned[src.id] ?: 0} diproses · lanjut ${nextCursorToCommit?.displayPageLabel().orEmpty()})"
                            }

                            // Persist cursor + bounded fingerprint window ONLY AFTER all items persisted
                            store.commitPairCursorAtomically(
                                PairCursorCommit(
                                    pairKey = pairKey,
                                    nextCursor = nextCursorToCommit,
                                    storageState = nextStorageState,
                                    sourceId = src.id,
                                    sourceName = src.name,
                                    genre = genreNorm,
                                    newFingerprint = fp.ifBlank { null },
                                    lastPageItemsCount = readableDrafts.size,
                                    errorMessage = commitMsg,
                                    sourceConfigFingerprint = configFp
                                )
                            )
                            val updatedFps = if (fp.isNotBlank()) {
                                (pairState.recentFingerprints.filterNot { it == fp } + fp)
                                    .takeLast(ReaderPreferencesRepository.MAX_FINGERPRINT_WINDOW)
                            } else {
                                pairState.recentFingerprints
                            }
                            sourceStateMap[src.id] = pairState.copy(
                                cursor = nextCursorToCommit,
                                storageState = nextStorageState,
                                recentFingerprints = updatedFps,
                                lastStatusMessage = commitMsg
                            )
                            sourceActiveCursor[src.id] = nextCursorToCommit
                            sourceFinalStorageState[src.id] = nextStorageState
                            sourceFinalMessage[src.id] = commitMsg

                            onProgress(
                                WaveFetchProgress(
                                    sourceId = src.id,
                                    sourceName = src.name,
                                    currentPageLabel = (nextCursorToCommit ?: reqCursor)?.displayPageLabel().orEmpty().ifBlank { "Hal. 1" },
                                    newlyAddedCount = admittedNewGroupKeys.size,
                                    targetCount = safeQuota,
                                    skippedExistingCount = skippedExistingCount,
                                    pagesScanned = sourcePagesFetched.values.sum()
                                )
                            )

                            if (isExhausted) {
                                if (src.name !in reachedEndSources) reachedEndSources.add(src.name)
                            } else if (
                                !stopLaunchingNewPages &&
                                admittedNewGroupKeys.size < safeQuota &&
                                (sourcePagesFetched[src.id] ?: 0) < maxPagesForRun
                            ) {
                                requeueList.add(src)
                            }
                        }
                    }
                }
            }

            if (admittedNewGroupKeys.size >= safeQuota) {
                stopLaunchingNewPages = true
            }
            if (!stopLaunchingNewPages) {
                requeueList.forEach { eligibleQueue.addLast(it) }
            }
        }

        // Build duplicate review groups for both existing-vs-new and multi-scanlation new titles
        val duplicateGroups = mutableListOf<DuplicateGroup>()
        for ((key, drafts) in duplicateDraftsByKey) {
            val distinctDrafts = drafts.distinctBy { it.sourceName.lowercase() }
            if (distinctDrafts.isEmpty()) continue
            val existing = existingByKey[key]
            val candidates = mutableListOf<DuplicateCandidate>()
            if (existing != null && distinctDrafts.any { d -> existing.sourceNames.none { it.equals(d.sourceName, true) } }) {
                candidates.add(
                    DuplicateCandidate(
                        candidateId = "existing_${existing.id}",
                        existingManhwaId = existing.id,
                        title = existing.title,
                        normalizedKey = key,
                        synopsis = cleanSynopsisText(existing.synopsis),
                        coverUrl = existing.coverUrl,
                        author = existing.author,
                        coverRefererUrl = existing.coverRefererUrl,
                        status = existing.statusEnum(),
                        rating = existing.rating,
                        totalChapters = existing.totalChapters,
                        rawTags = existing.rawTags,
                        sourceId = existing.primarySourceId,
                        sourceName = existing.sourceNames.firstOrNull() ?: "Tersimpan",
                        sourceUrl = existing.sourceUrls.firstOrNull().orEmpty(),
                        externalId = existing.externalId,
                        lastUpdatedMillis = existing.effectiveUpdatedMillis(),
                        latestChapterLabel = existing.latestChapterLabel,
                        recentChaptersSummary = existing.recentChaptersSummary
                    )
                )
            }
            distinctDrafts.forEach { d ->
                candidates.add(
                    DuplicateCandidate(
                        candidateId = "${d.sourceName}_${d.externalId.ifBlank { key }}",
                        existingManhwaId = null,
                        title = d.title,
                        normalizedKey = key,
                        synopsis = cleanSynopsisText(d.synopsis),
                        coverUrl = d.coverUrl,
                        author = d.author,
                        coverRefererUrl = d.coverRefererUrl.ifBlank {
                            MangaRouteParser.pickBestCoverReferer(d.coverUrl, "", listOf(d.sourceUrl))
                        },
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
                        recentChaptersSummary = d.recentChaptersSummary
                    )
                )
            }
            val uniqueCands = candidates.distinctBy { it.sourceName.lowercase() }
            if (uniqueCands.size >= 2) {
                duplicateGroups.add(
                    DuplicateGroup(
                        normalizedKey = key,
                        displayTitle = distinctDrafts.first().title,
                        candidates = uniqueCands
                    )
                )
            }
        }

        // Persist per-source status messages & build summary
        val statusSummaries = targetSources.map { src ->
            val st = sourceFinalStorageState[src.id] ?: SourceCursorStorageState.READY
            val lastRes = sourceFinalResult[src.id]
            val msg = sourceFinalMessage[src.id].orEmpty().ifBlank {
                lastRes?.errorMessage.orEmpty().ifBlank { "Siap digunakan" }
            }
            runCatching { libraryPort.updateSourceSyncStatus(src, msg) }

            val ok = src.id in sourceSucceededAny ||
                st == SourceCursorStorageState.EXHAUSTED
            val fetchState = when {
                st == SourceCursorStorageState.TRANSIENT_FAILURE &&
                    lastRes?.errorDetail?.contains("timeout", true) == true -> SourceFetchState.TIMEOUT
                st == SourceCursorStorageState.TRANSIENT_FAILURE ||
                    st == SourceCursorStorageState.CURSOR_INVALID ||
                    st == SourceCursorStorageState.UNSUPPORTED ||
                    st == SourceCursorStorageState.PAGINATION_LOOP -> SourceFetchState.FAILED
                (sourceItemsReturned[src.id] ?: 0) > 0 -> SourceFetchState.SUCCESS
                else -> SourceFetchState.EMPTY
            }
            SourceStatusSummary(
                sourceName = src.name,
                success = ok,
                itemCount = sourceItemsReturned[src.id] ?: 0,
                message = msg,
                httpCode = lastRes?.httpCode ?: 0,
                endpointUrl = lastRes?.endpointUrl.orEmpty().ifBlank { src.baseUrl },
                errorDetail = lastRes?.errorDetail.orEmpty(),
                rejectedJunkCount = sourceRejectedJunk[src.id] ?: 0,
                fetchState = fetchState,
                failureCategory = lastRes?.failureCategory ?: FetchFailureCategory.NONE,
                finalUrl = lastRes?.finalUrl.orEmpty().ifBlank { src.baseUrl },
                contentType = lastRes?.contentType.orEmpty(),
                responseSnippet = lastRes?.responseSnippet.orEmpty()
            )
        }

        val summary = BulkGetSummary(
            totalSources = targetSources.size,
            succeededSources = statusSummaries.count { it.success },
            savedUniqueCount = newlyAddedCount + updatedCount,
            duplicateGroupCount = duplicateGroups.size,
            sourceStatuses = statusSummaries,
            targetGenre = targetGenre,
            newlyAddedCount = newlyAddedCount,
            updatedCount = updatedCount,
            skippedEmptyCount = skippedEmptyCount,
            rejectedJunkCount = totalRejectedJunk,
            reachedEndSources = reachedEndSources.distinct(),
            nextPageCursors = emptyMap(), // Cursors are ALREADY atomically committed by coordinator
            scanlationAddedCount = scanlationAddedCount,
            skippedExistingCount = skippedExistingCount,
            paginationLoopSources = paginationLoopSources.distinct(),
            invalidCursorSources = invalidCursorSources.distinct(),
            unsupportedSources = unsupportedSources.distinct(),
            failedSources = failedSources.distinct()
        )
        summary to duplicateGroups
    }
}
