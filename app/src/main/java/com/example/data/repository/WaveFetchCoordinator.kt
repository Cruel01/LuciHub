package com.example.data.repository

import com.example.core.suspendRunCatching
import com.example.data.model.BulkGetSummary
import com.example.data.model.CandidateProcessingState
import com.example.data.model.CatalogPageResult
import com.example.data.model.CursorPairKey
import com.example.data.model.DuplicateCandidate
import com.example.data.model.DuplicateGroup
import com.example.data.model.FetchAttemptDiagnostic
import com.example.data.model.FetchCursor
import com.example.data.model.FetchDiagnosticSanitizer
import com.example.data.model.FetchFailureCategory
import com.example.data.model.FetchWaveTimingBreakdown
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.PageStatus
import com.example.data.model.PendingPageCheckpoint
import com.example.data.model.SourceCandidateRecord
import com.example.data.model.SourceCursorStorageState
import com.example.data.model.SourceFetchState
import com.example.data.model.SourceStatusSummary
import com.example.data.model.WaveCompletionReason
import com.example.data.model.WaveFetchProgress
import com.example.data.model.cleanSynopsisText
import com.example.data.model.normalizeTitleKey
import com.example.data.network.DEFAULT_WAVE_CAPACITY
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.MangaRouteParser
import com.example.data.network.MultiSourceFetcher
import com.example.data.network.SiteCatalogHandlerRegistry
import com.example.data.preferences.PairCursorCommit
import com.example.data.preferences.PairCursorState
import com.example.data.preferences.ReaderPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI

/**
 * Contract for atomic per-(sourceId, genre) cursor/logicalPageIndex/exhausted/invalid/fingerprint
 * persistence plus candidate state ledger.
 */
interface WavePaginationStore {
    val checkpointStore: PendingPageCheckpointStore? get() = null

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

    /**
     * Commits candidate processing states and checkpoint `nextCandidateIndex` atomically
     * when backed by a shared local transactional store (e.g., Room `@Transaction`).
     */
    suspend fun commitCandidateStatesAndCheckpoint(
        records: List<SourceCandidateRecord>,
        sourceId: String,
        targetGenre: String,
        nextCandidateIndex: Int,
        checkpointStore: PendingPageCheckpointStore?
    ) {
        if (checkpointStore != null) {
            checkpointStore.commitCandidateStatesAndIndex(
                records = records,
                sourceId = sourceId,
                targetGenre = targetGenre,
                nextCandidateIndex = nextCandidateIndex
            )
        } else {
            this.checkpointStore?.commitCandidateStatesAndIndex(
                records = records,
                sourceId = sourceId,
                targetGenre = targetGenre,
                nextCandidateIndex = nextCandidateIndex
            )
        }
        if (records.isNotEmpty()) {
            upsertCandidateStates(records)
        }
    }
}

class InMemoryWavePaginationStore : WavePaginationStore {
    private val mutex = Mutex()
    private val cursors = mutableMapOf<String, FetchCursor?>()
    private val logicalPages = mutableMapOf<String, Int>()
    private val states = mutableMapOf<String, SourceCursorStorageState>()
    private val invalidReasons = mutableMapOf<String, String>()
    private val fingerprints = mutableMapOf<String, List<String>>()
    private val messages = mutableMapOf<String, String>()
    private val configFps = mutableMapOf<String, String>()
    private val candidates = mutableMapOf<String, SourceCandidateRecord>()
    override val checkpointStore: PendingPageCheckpointStore = InMemoryPendingPageCheckpointStore()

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
            val storedCursor = cursors[pairKey]
            val storedLogical = logicalPages[pairKey]
                ?: storedCursor?.approxPageNumber()?.coerceAtLeast(1)
                ?: 1
            PairCursorState(
                pairKey = pairKey,
                cursor = storedCursor,
                storageState = states[pairKey] ?: SourceCursorStorageState.READY,
                invalidReason = invalidReasons[pairKey].orEmpty(),
                recentFingerprints = effectiveFps,
                lastStatusMessage = messages[pairKey].orEmpty(),
                logicalPageIndex = storedLogical.coerceAtLeast(1)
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
        logicalPages[commit.pairKey] = commit.logicalPageIndex.coerceAtLeast(1)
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
    ) {
        checkpointStore.deleteCheckpoint(sourceId, targetGenre)
        mutex.withLock {
            val pairKey = CursorPairKey.encode(sourceId, targetGenre)
            val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
            cursors.remove(pairKey)
            logicalPages.remove(pairKey)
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
        if (resetRejectedCandidates) {
            checkpointStore.deleteRejectedCandidateStates(sourceId, targetGenre)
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

    override suspend fun commitCandidateStatesAndCheckpoint(
        records: List<SourceCandidateRecord>,
        sourceId: String,
        targetGenre: String,
        nextCandidateIndex: Int,
        checkpointStore: PendingPageCheckpointStore?
    ) {
        val targetCpStore = checkpointStore ?: this.checkpointStore
        if (targetCpStore !== this.checkpointStore) {
            targetCpStore.commitCandidateStatesAndIndex(records, sourceId, targetGenre, nextCandidateIndex)
        }
        mutex.withLock {
            records.forEach { candidates[it.candidateKey] = it }
            if (targetCpStore === this.checkpointStore) {
                this.checkpointStore.commitCandidateStatesAndIndex(records, sourceId, targetGenre, nextCandidateIndex)
            }
        }
    }
}

interface WaveLibraryPort {
    suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String)
    suspend fun persistSingleDraft(
        key: String,
        draft: FetchedManhwaDraft,
        existing: ManhwaItem?
    ): ManhwaItem

    suspend fun persistBatchDrafts(
        items: List<Triple<String, FetchedManhwaDraft, ManhwaItem?>>
    ): List<ManhwaItem> = items.map { (key, draft, existing) ->
        persistSingleDraft(key, draft, existing)
    }
}

/**
 * Strict single-source wave-fetch coordinator enforcing:
 * - Exactly ONE `activeSource: ManhwaSource` per wave (multi-source calls explicitly rejected)
 * - Quota of up to 30 NEW unique title groups per wave
 * - Separate counters: `logicalPagesVisited` (cap 20) vs persistent `logicalPageIndex` (resume)
 * - Separate HTTP attempt budgets: 4 per logical page, 40 global per wave
 * - Durable [PendingPageCheckpoint] + Idempotent Commit Protocol + Atomic Pagination Checkpoint
 * - Full retention of sanitized diagnostic attempts (UI dialog caps display to 12)
 */
object WaveFetchCoordinator {
    const val MAX_LOGICAL_PAGES_PER_WAVE = 20
    const val MAX_PAGES_PER_SINGLE_SOURCE_WAVE = MAX_LOGICAL_PAGES_PER_WAVE
    const val MAX_ATTEMPTS_PER_LOGICAL_PAGE = SiteCatalogHandlerRegistry.MAX_ATTEMPTS_PER_LOGICAL_PAGE
    const val MAX_TOTAL_ATTEMPTS_PER_WAVE = SiteCatalogHandlerRegistry.MAX_TOTAL_ATTEMPTS_PER_WAVE
    const val DEFAULT_MAX_NEW_GROUPS = DEFAULT_WAVE_CAPACITY
    const val DEFAULT_PERSISTENCE_BATCH_SIZE = 8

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

    /**
     * Explicit compatibility guard: rejects any request specifying more than 1 source without
     * issuing HTTP requests (never silently falls back to `first()`).
     */
    suspend fun runWave(
        fetcher: MultiSourceFetcher,
        store: WavePaginationStore,
        libraryPort: WaveLibraryPort,
        sources: List<ManhwaSource>,
        existingLibrary: List<ManhwaItem>,
        query: String = "",
        preferredLang: String = "en",
        selectedSourceIds: Set<String>? = null,
        targetGenre: String = "",
        maxNewGroups: Int = DEFAULT_MAX_NEW_GROUPS,
        pageBySourceId: Map<String, Int> = emptyMap(),
        validateReadableChapters: Boolean = false,
        onProgress: (WaveFetchProgress) -> Unit = {},
        checkpointStore: PendingPageCheckpointStore? = null
    ): Pair<BulkGetSummary, List<DuplicateGroup>> {
        if (selectedSourceIds != null && selectedSourceIds.size > 1) {
            throw IllegalArgumentException(
                "Batch wave hanya menerima tepat 1 situs aktif (diterima ${selectedSourceIds.size}: ${selectedSourceIds.joinToString()})."
            )
        }
        val activeSource = when {
            selectedSourceIds != null && selectedSourceIds.size == 1 -> {
                val targetId = selectedSourceIds.first()
                sources.firstOrNull { it.id == targetId }
                    ?: throw IllegalArgumentException("Situs aktif '$targetId' tidak ditemukan.")
            }
            sources.size == 1 -> sources.first()
            else -> {
                val enabled = sources.filter { it.enabled }
                if (enabled.size == 1) {
                    enabled.first()
                } else {
                    throw IllegalArgumentException(
                        "Batch wave wajib menerima tepat 1 sumber aktif (ditemukan ${enabled.size} sumber aktif dari ${sources.size})."
                    )
                }
            }
        }
        return runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = libraryPort,
            activeSource = activeSource,
            existingLibrary = existingLibrary,
            query = query,
            preferredLang = preferredLang,
            targetGenre = targetGenre,
            maxNewGroups = maxNewGroups,
            initialPageHint = pageBySourceId[activeSource.id],
            validateReadableChapters = validateReadableChapters,
            onProgress = onProgress,
            checkpointStore = checkpointStore
        )
    }

    /**
     * Runs one single-source wave fetch.
     * Note: [onProgress] fires at page and checkpoint boundaries rather than per-title persistence steps.
     */
    suspend fun runWave(
        fetcher: MultiSourceFetcher,
        store: WavePaginationStore,
        libraryPort: WaveLibraryPort,
        activeSource: ManhwaSource,
        existingLibrary: List<ManhwaItem>,
        query: String = "",
        preferredLang: String = "en",
        targetGenre: String = "",
        maxNewGroups: Int = DEFAULT_MAX_NEW_GROUPS,
        initialPageHint: Int? = null,
        validateReadableChapters: Boolean = false,
        onProgress: (WaveFetchProgress) -> Unit = {},
        checkpointStore: PendingPageCheckpointStore? = null,
        persistenceBatchSize: Int = DEFAULT_PERSISTENCE_BATCH_SIZE
    ): Pair<BulkGetSummary, List<DuplicateGroup>> = commitMutex.withLock {
        val isEn = !preferredLang.equals("id", ignoreCase = true)
        val waveStartNs = System.nanoTime()
        var totalHttpDurationNs = 0L
        var totalParsingDurationNs = 0L
        var totalQualityGateDurationNs = 0L
        var totalPersistenceDurationNs = 0L
        var totalCheckpointDurationNs = 0L
        val effectiveBatchSize = persistenceBatchSize.coerceIn(1, 10)
        val safeQuota = maxNewGroups.coerceIn(1, DEFAULT_WAVE_CAPACITY)
        val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
        val pairKey = CursorPairKey.encode(activeSource.id, targetGenre)
        val configFp = ReaderPreferencesRepository.computeSourceConfigFingerprint(activeSource)
        val effectiveCheckpointStore = checkpointStore ?: store.checkpointStore

        // 3-layer deduplication index:
        // 1) normalizedTitleKey (primary + altTitles)
        // 2) canonicalSourceUrl
        // 3) scoped externalId
        val existingByKey = mutableMapOf<String, ManhwaItem>()
        val existingByCanonicalUrl = mutableMapOf<String, ManhwaItem>()
        val existingByExternalId = mutableMapOf<String, ManhwaItem>()
        fun indexExistingItem(item: ManhwaItem) {
            val primaryKey = item.normalizedKey.ifBlank { normalizeTitleKey(item.title) }
            if (primaryKey.isNotBlank()) existingByKey[primaryKey] = item
            item.altTitles.forEach { alt ->
                val altKey = normalizeTitleKey(alt)
                if (altKey.isNotBlank() && !existingByKey.containsKey(altKey)) existingByKey[altKey] = item
            }
            item.sourceUrls.forEach { u ->
                val canon = canonicalizeSourceUrl(u)
                if (canon.isNotBlank() && !existingByCanonicalUrl.containsKey(canon)) existingByCanonicalUrl[canon] = item
            }
            buildExternalIdKeys(item.primarySourceId, item.sourceNames, item.externalId).forEach { ek ->
                if (!existingByExternalId.containsKey(ek)) existingByExternalId[ek] = item
            }
        }
        existingLibrary.forEach(::indexExistingItem)

        fun findExistingMatch(draft: FetchedManhwaDraft, normKey: String): ManhwaItem? {
            if (normKey.isNotBlank()) existingByKey[normKey]?.let { return it }
            for (alt in draft.altTitles) {
                val ak = normalizeTitleKey(alt)
                if (ak.isNotBlank()) existingByKey[ak]?.let { return it }
            }
            val canonUrl = canonicalizeSourceUrl(draft.sourceUrl)
            if (canonUrl.isNotBlank()) existingByCanonicalUrl[canonUrl]?.let { return it }
            for (ek in buildExternalIdKeys(draft.sourceId, listOf(draft.sourceName), draft.externalId)) {
                existingByExternalId[ek]?.let { return it }
            }
            return null
        }

        val candidateStateMap = (
            store.readCandidateStates() + effectiveCheckpointStore?.readCandidateStates().orEmpty()
        ).toMutableMap()
        val pairState = store.readPairCursorState(activeSource, targetGenre)

        var activeCursor: FetchCursor? = pairState.cursor ?: initialPageHint?.takeIf { it > 1 }?.let {
            if (activeSource.baseUrl.contains("mangadex.org", true)) {
                FetchCursor.Offset((it - 1) * safeQuota, safeQuota)
            } else {
                FetchCursor.PageNumber(it)
            }
        }
        var currentLogicalPage = pairState.logicalPageIndex.coerceAtLeast(1)
        var recentFingerprints = pairState.recentFingerprints
        var logicalPagesVisited = 0
        var totalHttpAttempts = 0
        val allAttempts = mutableListOf<FetchAttemptDiagnostic>()
        val allAnomalies = mutableListOf<String>()

        val admittedNewGroupKeys = linkedSetOf<String>()
        val singlePersistedByKey = linkedMapOf<String, Pair<FetchedManhwaDraft, ManhwaItem>>()
        val duplicateDraftsByKey = linkedMapOf<String, MutableList<FetchedManhwaDraft>>()
        var newlyAddedCount = 0
        var scanlationAddedCount = 0
        var skippedExistingCount = 0
        var skippedEmptyCount = 0
        var totalRejectedJunk = 0
        var itemsProcessedCount = 0
        var anyPageSucceeded = false
        var hasPendingCheckpoint = false

        var finalStorageState = pairState.storageState
        var finalPageStatus = PageStatus.HAS_NEXT
        var finalFailureCategory = FetchFailureCategory.NONE
        var finalCompletionReason = WaveCompletionReason.QUOTA_REACHED
        var finalHttpCode = 0
        var finalEndpointUrl = activeSource.baseUrl
        var finalUrl = activeSource.baseUrl
        var finalContentType = ""
        var finalSnippet = ""
        var finalErrorDetail = ""
        var finalMessage = ""

        data class StagedNewDraft(
            val normKey: String,
            val draft: FetchedManhwaDraft,
            val candidateKey: String
        )

        // Shared Idempotent Candidate Processor over a checkpointed snapshot with atomic batch commits
        suspend fun drainCheckpoint(checkpoint: PendingPageCheckpoint): Pair<Boolean, String?> {
            var idx = checkpoint.nextCandidateIndex.coerceAtLeast(0)
            var committedIdx = idx
            val pendingCandidateStates = mutableListOf<SourceCandidateRecord>()
            val stagedNewDrafts = mutableListOf<StagedNewDraft>()
            val stagedNewKeys = linkedSetOf<String>()

            suspend fun commitProgressAtomically(targetIndex: Int) {
                val ckStartNs = System.nanoTime()
                try {
                    store.commitCandidateStatesAndCheckpoint(
                        records = pendingCandidateStates.toList(),
                        sourceId = activeSource.id,
                        targetGenre = genreNorm,
                        nextCandidateIndex = targetIndex,
                        checkpointStore = effectiveCheckpointStore
                    )
                    pendingCandidateStates.clear()
                    committedIdx = targetIndex
                } finally {
                    totalCheckpointDurationNs += (System.nanoTime() - ckStartNs).coerceAtLeast(0L)
                }
            }

            suspend fun flushStagedBatch(targetIndex: Int): String? {
                if (stagedNewDrafts.isEmpty()) {
                    if (pendingCandidateStates.isNotEmpty() || targetIndex != committedIdx) {
                        commitProgressAtomically(targetIndex)
                    }
                    return null
                }
                val batchPayload = stagedNewDrafts.map { Triple(it.normKey, it.draft, null as ManhwaItem?) }
                val savedItems = try {
                    val pStartNs = System.nanoTime()
                    try {
                        libraryPort.persistBatchDrafts(batchPayload)
                    } finally {
                        totalPersistenceDurationNs += (System.nanoTime() - pStartNs).coerceAtLeast(0L)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Flush only prior completed state records; keep checkpoint index at committedIdx for safe replay
                    if (pendingCandidateStates.isNotEmpty()) {
                        suspendRunCatching { commitProgressAtomically(committedIdx) }
                    }
                    return com.example.core.localizedErrorMessage(
                        error = e,
                        langCode = if (isEn) "en" else "id",
                        fallbackEn = "Failed to save titles to storage.",
                        fallbackId = "Gagal menyimpan judul ke penyimpanan."
                    ).orEmpty()
                }
                stagedNewDrafts.forEachIndexed { batchIdx, staged ->
                    val savedItem = savedItems.getOrNull(batchIdx) ?: return@forEachIndexed
                    admittedNewGroupKeys.add(staged.normKey)
                    indexExistingItem(savedItem)
                    singlePersistedByKey[staged.normKey] = staged.draft to savedItem
                    newlyAddedCount++
                    itemsProcessedCount++
                    val rec = SourceCandidateRecord(
                        staged.candidateKey,
                        activeSource.id,
                        genreNorm,
                        staged.normKey,
                        CandidateProcessingState.ACCEPTED
                    )
                    pendingCandidateStates.add(rec)
                    candidateStateMap[staged.candidateKey] = rec
                }
                stagedNewDrafts.clear()
                stagedNewKeys.clear()
                commitProgressAtomically(targetIndex)
                return null
            }

            while (idx < checkpoint.candidates.size) {
                val draft = checkpoint.candidates[idx]
                val normKey = draft.normalizedKey.ifBlank { normalizeTitleKey(draft.title) }
                val candIdentity = draft.externalId.ifBlank { draft.sourceUrl.ifBlank { normKey } }
                val candidateKey = "$pairKey::${candIdentity.lowercase()}"
                val prevState = candidateStateMap[candidateKey]?.state

                if (prevState == CandidateProcessingState.REJECTED) {
                    skippedExistingCount++
                    idx++
                    if (stagedNewDrafts.isEmpty() && idx - committedIdx >= effectiveBatchSize) {
                        commitProgressAtomically(idx)
                    }
                    continue
                }

                // If same title key is already queued in current uncommitted batch, commit batch first so duplicate merges cleanly
                if (normKey in stagedNewKeys) {
                    val err = flushStagedBatch(idx)
                    if (err != null) return false to err
                }

                val existing = findExistingMatch(draft, normKey)
                if (existing != null) {
                    val existingCanonicalKey = existing.normalizedKey.ifBlank { normalizeTitleKey(existing.title) }.ifBlank { normKey }
                    val draftCanonUrl = canonicalizeSourceUrl(draft.sourceUrl)
                    val sameSource = existing.sourceNames.any { it.equals(draft.sourceName, ignoreCase = true) } ||
                        (existing.primarySourceId.isNotBlank() && draft.sourceId.isNotBlank() && existing.primarySourceId.equals(draft.sourceId, ignoreCase = true)) ||
                        (draftCanonUrl.isNotBlank() && existing.sourceUrls.any { canonicalizeSourceUrl(it) == draftCanonUrl })
                    if (sameSource) {
                        skippedExistingCount++
                        val rec = SourceCandidateRecord(candidateKey, activeSource.id, genreNorm, existingCanonicalKey, CandidateProcessingState.ACCEPTED)
                        pendingCandidateStates.add(rec)
                        candidateStateMap[candidateKey] = rec
                    } else {
                        val list = duplicateDraftsByKey.getOrPut(existingCanonicalKey) { mutableListOf() }
                        if (list.none { it.sourceName.equals(draft.sourceName, ignoreCase = true) }) {
                            list.add(draft)
                            scanlationAddedCount++
                        }
                        val rec = SourceCandidateRecord(candidateKey, activeSource.id, genreNorm, existingCanonicalKey, CandidateProcessingState.PENDING_REVIEW)
                        pendingCandidateStates.add(rec)
                        candidateStateMap[candidateKey] = rec
                    }
                    itemsProcessedCount++
                    idx++
                    if (stagedNewDrafts.isEmpty() && (pendingCandidateStates.size >= effectiveBatchSize || idx - committedIdx >= effectiveBatchSize)) {
                        commitProgressAtomically(idx)
                    }
                    continue
                }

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
                    val rec = SourceCandidateRecord(candidateKey, activeSource.id, genreNorm, normKey, CandidateProcessingState.PENDING_REVIEW)
                    pendingCandidateStates.add(rec)
                    candidateStateMap[candidateKey] = rec
                    itemsProcessedCount++
                    idx++
                    if (stagedNewDrafts.isEmpty() && (pendingCandidateStates.size >= effectiveBatchSize || idx - committedIdx >= effectiveBatchSize)) {
                        commitProgressAtomically(idx)
                    }
                    continue
                }

                // Quota reached mid-page -> commit completed batch & keep checkpoint at exact index `idx`!
                if (admittedNewGroupKeys.size + stagedNewDrafts.size >= safeQuota) {
                    val err = flushStagedBatch(idx)
                    if (err != null) return false to err
                    hasPendingCheckpoint = true
                    return true to null
                }

                stagedNewDrafts.add(StagedNewDraft(normKey, draft, candidateKey))
                stagedNewKeys.add(normKey)
                idx++
                if (stagedNewDrafts.size >= effectiveBatchSize ||
                    admittedNewGroupKeys.size + stagedNewDrafts.size >= safeQuota
                ) {
                    val err = flushStagedBatch(idx)
                    if (err != null) return false to err
                }
            }
            val tailErr = flushStagedBatch(idx)
            if (tailErr != null) return false to tailErr
            return false to null
        }

        // STEP 1: Always drain existing PendingPageCheckpoint BEFORE issuing any HTTP request
        val pendingCheckpoint = effectiveCheckpointStore?.readCheckpoint(activeSource, targetGenre)
        if (pendingCheckpoint != null) {
            onProgress(
                WaveFetchProgress(
                    sourceId = activeSource.id,
                    sourceName = activeSource.name,
                    currentPageLabel = if (isEn) "Pg. ${pendingCheckpoint.logicalPageIndex}" else "Hal. ${pendingCheckpoint.logicalPageIndex}",
                    newlyAddedCount = admittedNewGroupKeys.size,
                    targetCount = safeQuota,
                    skippedExistingCount = skippedExistingCount,
                    pagesScanned = logicalPagesVisited
                )
            )
            val (pausedByQuota, persistErr) = drainCheckpoint(pendingCheckpoint)
            anyPageSucceeded = true
            if (persistErr != null) {
                hasPendingCheckpoint = true
                finalStorageState = SourceCursorStorageState.TRANSIENT_FAILURE
                finalPageStatus = PageStatus.TRANSIENT_FAILURE
                finalCompletionReason = WaveCompletionReason.BLOCKED_OR_FAILED
                finalMessage = persistErr
                store.commitPairCursorAtomically(
                    PairCursorCommit(
                        pairKey = pairKey,
                        nextCursor = activeCursor,
                        storageState = SourceCursorStorageState.TRANSIENT_FAILURE,
                        sourceId = activeSource.id,
                        sourceName = activeSource.name,
                        genre = genreNorm,
                        lastPageItemsCount = itemsProcessedCount,
                        errorMessage = persistErr,
                        sourceConfigFingerprint = configFp,
                        logicalPageIndex = currentLogicalPage
                    )
                )
            } else if (pausedByQuota) {
                hasPendingCheckpoint = true
                finalStorageState = SourceCursorStorageState.READY
                finalPageStatus = PageStatus.HAS_NEXT
                finalCompletionReason = WaveCompletionReason.QUOTA_REACHED
                finalMessage = if (isEn) {
                    "Quota of $safeQuota titles reached; remaining candidates saved in checkpoint for the next wave."
                } else {
                    "Kuota $safeQuota judul tercapai; sisa kandidat disimpan di checkpoint untuk wave berikutnya."
                }
                store.commitPairCursorAtomically(
                    PairCursorCommit(
                        pairKey = pairKey,
                        nextCursor = activeCursor,
                        storageState = SourceCursorStorageState.READY,
                        sourceId = activeSource.id,
                        sourceName = activeSource.name,
                        genre = genreNorm,
                        newFingerprint = null,
                        lastPageItemsCount = itemsProcessedCount,
                        errorMessage = finalMessage,
                        sourceConfigFingerprint = configFp,
                        logicalPageIndex = currentLogicalPage
                    )
                )
            } else {
                // Entire checkpoint completed -> Atomic Pagination Checkpoint commit & delete staging row
                val isEx = pendingCheckpoint.nextIsExhausted || pendingCheckpoint.nextCursor == null
                val committedCursor = if (isEx) pendingCheckpoint.requestedCursor else pendingCheckpoint.nextCursor
                val committedLogical = if (isEx) pendingCheckpoint.logicalPageIndex else pendingCheckpoint.logicalPageIndex + 1
                val committedState = if (isEx) SourceCursorStorageState.EXHAUSTED else SourceCursorStorageState.READY
                val msg = if (isEx) {
                    if (isEn) "All pages fetched ($itemsProcessedCount processed)."
                    else "Semua halaman sudah diambil ($itemsProcessedCount diproses)."
                } else {
                    if (isEn) "Succeeded ($itemsProcessedCount processed · next Pg. $committedLogical)"
                    else "Berhasil ($itemsProcessedCount diproses · lanjut Hal. $committedLogical)"
                }
                val ckCommitStartNs = System.nanoTime()
                try {
                    store.commitPairCursorAtomically(
                        PairCursorCommit(
                            pairKey = pairKey,
                            nextCursor = committedCursor,
                            storageState = committedState,
                            sourceId = activeSource.id,
                            sourceName = activeSource.name,
                            genre = genreNorm,
                            newFingerprint = pendingCheckpoint.pageFingerprint.ifBlank { null },
                            lastPageItemsCount = pendingCheckpoint.candidates.size,
                            errorMessage = msg,
                            sourceConfigFingerprint = configFp,
                            logicalPageIndex = committedLogical
                        )
                    )
                    effectiveCheckpointStore?.deleteCheckpoint(activeSource.id, targetGenre)
                } finally {
                    totalCheckpointDurationNs += (System.nanoTime() - ckCommitStartNs).coerceAtLeast(0L)
                }
                activeCursor = committedCursor
                currentLogicalPage = committedLogical
                if (pendingCheckpoint.pageFingerprint.isNotBlank()) {
                    recentFingerprints = (recentFingerprints.filterNot { it == pendingCheckpoint.pageFingerprint } + pendingCheckpoint.pageFingerprint)
                        .takeLast(ReaderPreferencesRepository.MAX_FINGERPRINT_WINDOW)
                }
                finalStorageState = committedState
                finalPageStatus = if (isEx) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT
                finalMessage = msg
                if (isEx) {
                    finalCompletionReason = WaveCompletionReason.SOURCE_EXHAUSTED
                }
            }
        }

        // STEP 2: Check persisted terminal state if we haven't already paused or finished from checkpoint
        val canProceedToNetwork = !hasPendingCheckpoint &&
            admittedNewGroupKeys.size < safeQuota &&
            finalCompletionReason != WaveCompletionReason.SOURCE_EXHAUSTED &&
            finalCompletionReason != WaveCompletionReason.BLOCKED_OR_FAILED &&
            when (finalStorageState) {
                SourceCursorStorageState.CURSOR_INVALID -> {
                    finalPageStatus = PageStatus.CURSOR_INVALID
                    finalCompletionReason = WaveCompletionReason.CURSOR_INVALID
                    finalMessage = pairState.invalidReason.ifBlank {
                        if (isEn) "Cursor could not be read — reset to Pg. 1 required."
                        else "Cursor tidak dapat dibaca — reset ke Hal. 1 diperlukan."
                    }
                    false
                }
                SourceCursorStorageState.EXHAUSTED -> {
                    finalPageStatus = PageStatus.EXHAUSTED
                    finalCompletionReason = WaveCompletionReason.SOURCE_EXHAUSTED
                    finalMessage = if (isEn) {
                        "All pages have been fetched. Reset Pg. 1 to restart."
                    } else {
                        "Semua halaman sudah diambil. Reset Hal. 1 untuk mulai ulang."
                    }
                    false
                }
                SourceCursorStorageState.PAGINATION_LOOP -> {
                    finalPageStatus = PageStatus.PAGINATION_LOOP
                    finalCompletionReason = WaveCompletionReason.LOOP_DETECTED
                    finalMessage = pairState.lastStatusMessage.ifBlank {
                        if (isEn) "Pagination loop detected. Reset Pg. 1 to fetch again."
                        else "Loop paginasi terdeteksi. Reset Hal. 1 untuk mengambil ulang."
                    }
                    false
                }
                SourceCursorStorageState.UNSUPPORTED -> {
                    finalPageStatus = PageStatus.UNSUPPORTED
                    finalCompletionReason = WaveCompletionReason.UNSUPPORTED
                    finalMessage = pairState.lastStatusMessage.ifBlank {
                        if (isEn) "This source does not support automatic pagination yet."
                        else "Sumber ini belum mendukung paginasi otomatis."
                    }
                    false
                }
                SourceCursorStorageState.READY, SourceCursorStorageState.TRANSIENT_FAILURE -> true
            }

        // STEP 3: Single-source wave loop with separate logicalPagesVisited vs logicalPageIndex
        if (canProceedToNetwork) {
            while (admittedNewGroupKeys.size < safeQuota) {
                if (logicalPagesVisited >= MAX_LOGICAL_PAGES_PER_WAVE) {
                    finalStorageState = SourceCursorStorageState.READY
                    finalPageStatus = PageStatus.HAS_NEXT
                    finalCompletionReason = WaveCompletionReason.SCAN_LIMIT_REACHED
                    finalMessage = if (isEn) {
                        "Limit of $MAX_LOGICAL_PAGES_PER_WAVE pages reached — $newlyAddedCount new titles saved."
                    } else {
                        "Batas $MAX_LOGICAL_PAGES_PER_WAVE halaman tercapai — $newlyAddedCount judul baru tersimpan."
                    }
                    break
                }
                val remainingAttemptBudget = MAX_TOTAL_ATTEMPTS_PER_WAVE - totalHttpAttempts
                if (remainingAttemptBudget <= 0) {
                    finalStorageState = SourceCursorStorageState.READY
                    finalPageStatus = PageStatus.TRANSIENT_FAILURE
                    finalCompletionReason = WaveCompletionReason.ATTEMPT_BUDGET_REACHED
                    finalMessage = if (isEn) {
                        "Limit of $MAX_TOTAL_ATTEMPTS_PER_WAVE HTTP attempts reached — Pg. $currentLogicalPage position held."
                    } else {
                        "Batas $MAX_TOTAL_ATTEMPTS_PER_WAVE percobaan HTTP tercapai — posisi Hal. $currentLogicalPage ditahan."
                    }
                    store.commitPairCursorAtomically(
                        PairCursorCommit(
                            pairKey = pairKey,
                            nextCursor = activeCursor,
                            storageState = SourceCursorStorageState.READY,
                            sourceId = activeSource.id,
                            sourceName = activeSource.name,
                            genre = genreNorm,
                            lastPageItemsCount = itemsProcessedCount,
                            errorMessage = finalMessage,
                            sourceConfigFingerprint = configFp,
                            logicalPageIndex = currentLogicalPage
                        )
                    )
                    break
                }

                // Increment logicalPagesVisited ONCE per logical page (NOT per fallback attempt!)
                logicalPagesVisited++
                val pageLabel = if (isEn) "Pg. $currentLogicalPage" else "Hal. $currentLogicalPage"
                onProgress(
                    WaveFetchProgress(
                        sourceId = activeSource.id,
                        sourceName = activeSource.name,
                        currentPageLabel = pageLabel,
                        newlyAddedCount = admittedNewGroupKeys.size,
                        targetCount = safeQuota,
                        skippedExistingCount = skippedExistingCount,
                        pagesScanned = logicalPagesVisited
                    )
                )

                val pageAttemptLimit = minOf(MAX_ATTEMPTS_PER_LOGICAL_PAGE, remainingAttemptBudget)
                val pageFetchStartNs = System.nanoTime()
                val pageRes = try {
                    fetcher.fetchCatalogPage(
                        source = activeSource,
                        cursor = activeCursor,
                        query = query,
                        preferredLang = preferredLang,
                        targetGenre = targetGenre,
                        maxItemsHint = safeQuota,
                        lightweightSearch = false,
                        logicalPageIndex = currentLogicalPage,
                        previousFingerprints = recentFingerprints,
                        remainingAttemptBudget = pageAttemptLimit
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    CatalogPageResult(
                        sourceId = activeSource.id,
                        sourceName = activeSource.name,
                        status = PageStatus.TRANSIENT_FAILURE,
                        errorMessage = e.localizedMessage ?: if (isEn) {
                            "Failed to connect to ${activeSource.name}"
                        } else {
                            "Gagal terhubung ke ${activeSource.name}"
                        },
                        errorDetail = e.message.orEmpty(),
                        currentCursorLabel = pageLabel,
                        failureCategory = FetchFailureCategory.NETWORK_ERROR,
                        logicalPageIndex = currentLogicalPage
                    )
                }
                val pageFetchElapsedNs = (System.nanoTime() - pageFetchStartNs).coerceAtLeast(0L)
                if (pageRes.httpDurationMs > 0L || pageRes.parsingDurationMs > 0L || pageRes.qualityGateDurationMs > 0L) {
                    totalHttpDurationNs += pageRes.httpDurationMs * 1_000_000L
                    totalParsingDurationNs += pageRes.parsingDurationMs * 1_000_000L
                    totalQualityGateDurationNs += pageRes.qualityGateDurationMs * 1_000_000L
                } else {
                    totalHttpDurationNs += pageFetchElapsedNs
                }

                val attemptsThisPage = pageRes.attempts.map(FetchDiagnosticSanitizer::sanitizeAttempt)
                allAttempts.addAll(attemptsThisPage)
                totalHttpAttempts += attemptsThisPage.size.coerceAtLeast(1)
                allAnomalies.addAll(pageRes.anomalyNotes)
                totalRejectedJunk += pageRes.rejectedJunkCount
                finalHttpCode = pageRes.httpCode
                finalEndpointUrl = pageRes.endpointUrl.ifBlank { activeSource.baseUrl }
                finalUrl = pageRes.finalUrl.ifBlank { finalEndpointUrl }
                finalContentType = pageRes.contentType
                finalSnippet = pageRes.responseSnippet
                finalErrorDetail = pageRes.errorDetail
                finalFailureCategory = pageRes.failureCategory
                finalPageStatus = pageRes.status

                when (pageRes.status) {
                    PageStatus.CURSOR_INVALID -> {
                        val msg = pageRes.errorMessage.ifBlank {
                            if (isEn) "Invalid cursor for ${activeSource.name}."
                            else "Cursor tidak valid untuk ${activeSource.name}."
                        }
                        store.commitPairCursorAtomically(
                            PairCursorCommit(
                                pairKey = pairKey,
                                nextCursor = activeCursor,
                                storageState = SourceCursorStorageState.CURSOR_INVALID,
                                sourceId = activeSource.id,
                                sourceName = activeSource.name,
                                genre = genreNorm,
                                invalidReason = msg,
                                errorMessage = msg,
                                sourceConfigFingerprint = configFp,
                                logicalPageIndex = currentLogicalPage
                            )
                        )
                        finalStorageState = SourceCursorStorageState.CURSOR_INVALID
                        finalCompletionReason = WaveCompletionReason.CURSOR_INVALID
                        finalMessage = msg
                        break
                    }
                    PageStatus.UNSUPPORTED -> {
                        val msg = pageRes.errorMessage.ifBlank {
                            if (isEn) "Schema or pagination for ${activeSource.name} is unsupported."
                            else "Skema atau paginasi ${activeSource.name} tidak didukung."
                        }
                        store.commitPairCursorAtomically(
                            PairCursorCommit(
                                pairKey = pairKey,
                                nextCursor = activeCursor,
                                storageState = SourceCursorStorageState.UNSUPPORTED,
                                sourceId = activeSource.id,
                                sourceName = activeSource.name,
                                genre = genreNorm,
                                errorMessage = msg,
                                sourceConfigFingerprint = configFp,
                                logicalPageIndex = currentLogicalPage
                            )
                        )
                        finalStorageState = SourceCursorStorageState.UNSUPPORTED
                        finalCompletionReason = WaveCompletionReason.UNSUPPORTED
                        finalMessage = msg
                        break
                    }
                    PageStatus.TRANSIENT_FAILURE -> {
                        val msg = pageRes.errorMessage.ifBlank {
                            if (isEn) "Temporarily failed to load ${activeSource.name}."
                            else "Gagal sementara memuat ${activeSource.name}."
                        }
                        store.commitPairCursorAtomically(
                            PairCursorCommit(
                                pairKey = pairKey,
                                nextCursor = activeCursor,
                                storageState = SourceCursorStorageState.TRANSIENT_FAILURE,
                                sourceId = activeSource.id,
                                sourceName = activeSource.name,
                                genre = genreNorm,
                                errorMessage = msg,
                                sourceConfigFingerprint = configFp,
                                logicalPageIndex = currentLogicalPage
                            )
                        )
                        finalStorageState = SourceCursorStorageState.TRANSIENT_FAILURE
                        finalCompletionReason = WaveCompletionReason.BLOCKED_OR_FAILED
                        finalMessage = msg
                        break
                    }
                    PageStatus.PAGINATION_LOOP -> {
                        val msg = pageRes.errorMessage.ifBlank {
                            if (isEn) "All strategies returned the same page (pagination loop)."
                            else "Semua strategi mengembalikan halaman yang sama (loop paginasi)."
                        }
                        store.commitPairCursorAtomically(
                            PairCursorCommit(
                                pairKey = pairKey,
                                nextCursor = activeCursor,
                                storageState = SourceCursorStorageState.PAGINATION_LOOP,
                                sourceId = activeSource.id,
                                sourceName = activeSource.name,
                                genre = genreNorm,
                                lastPageItemsCount = pageRes.rawItemCount,
                                errorMessage = msg,
                                sourceConfigFingerprint = configFp,
                                logicalPageIndex = currentLogicalPage
                            )
                        )
                        finalStorageState = SourceCursorStorageState.PAGINATION_LOOP
                        finalCompletionReason = WaveCompletionReason.LOOP_DETECTED
                        finalMessage = msg
                        break
                    }
                    PageStatus.HAS_NEXT, PageStatus.EXHAUSTED -> {
                        val fp = pageRes.pageFingerprint?.trim().orEmpty()
                        if (fp.isNotBlank() && fp in recentFingerprints) {
                            val msg = if (isEn) {
                                "Duplicate page detected (pagination loop). Reset Pg. 1 to restart."
                            } else {
                                "Halaman duplikat terdeteksi (loop paginasi). Reset Hal. 1 untuk mulai ulang."
                            }
                            store.commitPairCursorAtomically(
                                PairCursorCommit(
                                    pairKey = pairKey,
                                    nextCursor = activeCursor,
                                    storageState = SourceCursorStorageState.PAGINATION_LOOP,
                                    sourceId = activeSource.id,
                                    sourceName = activeSource.name,
                                    genre = genreNorm,
                                    lastPageItemsCount = pageRes.rawItemCount,
                                    errorMessage = msg,
                                    sourceConfigFingerprint = configFp,
                                    logicalPageIndex = currentLogicalPage
                                )
                            )
                            finalStorageState = SourceCursorStorageState.PAGINATION_LOOP
                            finalPageStatus = PageStatus.PAGINATION_LOOP
                            finalCompletionReason = WaveCompletionReason.LOOP_DETECTED
                            finalMessage = msg
                            break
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
                        val isExhausted = pageRes.status == PageStatus.EXHAUSTED || pageRes.nextCursor == null

                        // Idempotent Commit Protocol: persist PendingPageCheckpoint BEFORE processing candidates
                        val checkpoint = PendingPageCheckpoint(
                            sourceId = activeSource.id,
                            genreKey = genreNorm,
                            requestedCursor = activeCursor,
                            nextCursor = pageRes.nextCursor,
                            logicalPageIndex = currentLogicalPage,
                            pageFingerprint = fp,
                            candidates = readableDrafts,
                            nextCandidateIndex = 0,
                            nextIsExhausted = isExhausted
                        )
                        if (readableDrafts.isNotEmpty()) {
                            val ckSaveStartNs = System.nanoTime()
                            try {
                                effectiveCheckpointStore?.saveCheckpoint(checkpoint)
                            } finally {
                                totalCheckpointDurationNs += (System.nanoTime() - ckSaveStartNs).coerceAtLeast(0L)
                            }
                        }

                        val (pausedByQuota, persistErr) = drainCheckpoint(checkpoint)
                        if (persistErr != null) {
                            hasPendingCheckpoint = readableDrafts.isNotEmpty()
                            store.commitPairCursorAtomically(
                                PairCursorCommit(
                                    pairKey = pairKey,
                                    nextCursor = activeCursor,
                                    storageState = SourceCursorStorageState.TRANSIENT_FAILURE,
                                    sourceId = activeSource.id,
                                    sourceName = activeSource.name,
                                    genre = genreNorm,
                                    lastPageItemsCount = readableDrafts.size,
                                    errorMessage = persistErr,
                                    sourceConfigFingerprint = configFp,
                                    logicalPageIndex = currentLogicalPage
                                )
                            )
                            finalStorageState = SourceCursorStorageState.TRANSIENT_FAILURE
                            finalPageStatus = PageStatus.TRANSIENT_FAILURE
                            finalCompletionReason = WaveCompletionReason.BLOCKED_OR_FAILED
                            finalMessage = persistErr
                            break
                        }

                        anyPageSucceeded = true
                        if (pausedByQuota) {
                            hasPendingCheckpoint = true
                            finalStorageState = SourceCursorStorageState.READY
                            finalPageStatus = PageStatus.HAS_NEXT
                            finalCompletionReason = WaveCompletionReason.QUOTA_REACHED
                            finalMessage = if (isEn) {
                                "Quota of $safeQuota titles reached; remaining candidates saved in checkpoint for the next wave."
                            } else {
                                "Kuota $safeQuota judul tercapai; sisa kandidat disimpan di checkpoint untuk wave berikutnya."
                            }
                            store.commitPairCursorAtomically(
                                PairCursorCommit(
                                    pairKey = pairKey,
                                    nextCursor = activeCursor,
                                    storageState = SourceCursorStorageState.READY,
                                    sourceId = activeSource.id,
                                    sourceName = activeSource.name,
                                    genre = genreNorm,
                                    newFingerprint = null,
                                    lastPageItemsCount = readableDrafts.size,
                                    errorMessage = finalMessage,
                                    sourceConfigFingerprint = configFp,
                                    logicalPageIndex = currentLogicalPage
                                )
                            )
                            break
                        }

                        // All candidates finished -> Atomic Pagination Checkpoint commit & delete staging row
                        val nextCursorToCommit = if (isExhausted) activeCursor else pageRes.nextCursor
                        val nextLogicalToCommit = if (isExhausted) currentLogicalPage else currentLogicalPage + 1
                        val nextStorageState = if (isExhausted) SourceCursorStorageState.EXHAUSTED else SourceCursorStorageState.READY
                        val commitMsg = if (isExhausted) {
                            if (isEn) "All pages fetched ($itemsProcessedCount processed)."
                            else "Semua halaman sudah diambil ($itemsProcessedCount diproses)."
                        } else {
                            if (isEn) "Succeeded ($itemsProcessedCount processed · next Pg. $nextLogicalToCommit)"
                            else "Berhasil ($itemsProcessedCount diproses · lanjut Hal. $nextLogicalToCommit)"
                        }
                        val ckCommitStartNs = System.nanoTime()
                        try {
                            store.commitPairCursorAtomically(
                                PairCursorCommit(
                                    pairKey = pairKey,
                                    nextCursor = nextCursorToCommit,
                                    storageState = nextStorageState,
                                    sourceId = activeSource.id,
                                    sourceName = activeSource.name,
                                    genre = genreNorm,
                                    newFingerprint = fp.ifBlank { null },
                                    lastPageItemsCount = readableDrafts.size,
                                    errorMessage = commitMsg,
                                    sourceConfigFingerprint = configFp,
                                    logicalPageIndex = nextLogicalToCommit
                                )
                            )
                            effectiveCheckpointStore?.deleteCheckpoint(activeSource.id, targetGenre)
                        } finally {
                            totalCheckpointDurationNs += (System.nanoTime() - ckCommitStartNs).coerceAtLeast(0L)
                        }

                        activeCursor = nextCursorToCommit
                        currentLogicalPage = nextLogicalToCommit
                        if (fp.isNotBlank()) {
                            recentFingerprints = (recentFingerprints.filterNot { it == fp } + fp)
                                .takeLast(ReaderPreferencesRepository.MAX_FINGERPRINT_WINDOW)
                        }
                        finalStorageState = nextStorageState
                        finalPageStatus = if (isExhausted) PageStatus.EXHAUSTED else PageStatus.HAS_NEXT
                        finalMessage = commitMsg

                        onProgress(
                            WaveFetchProgress(
                                sourceId = activeSource.id,
                                sourceName = activeSource.name,
                                currentPageLabel = if (isEn) "Pg. $currentLogicalPage" else "Hal. $currentLogicalPage",
                                newlyAddedCount = admittedNewGroupKeys.size,
                                targetCount = safeQuota,
                                skippedExistingCount = skippedExistingCount,
                                pagesScanned = logicalPagesVisited
                            )
                        )

                        if (isExhausted) {
                            finalCompletionReason = WaveCompletionReason.SOURCE_EXHAUSTED
                            break
                        }
                        if (admittedNewGroupKeys.size >= safeQuota) {
                            finalCompletionReason = WaveCompletionReason.QUOTA_REACHED
                            break
                        }
                    }
                }
            }
        }

        // Build duplicate review groups if any alternate scanlations collided
        val duplicateGroups = buildDuplicateGroups(duplicateDraftsByKey, existingByKey, isEn)

        val statusMsg = finalMessage.ifBlank { if (isEn) "Ready" else "Siap digunakan" }
        suspendRunCatching { libraryPort.updateSourceSyncStatus(activeSource, statusMsg) }

        val ok = anyPageSucceeded || finalStorageState == SourceCursorStorageState.EXHAUSTED
        val fetchState = when {
            finalFailureCategory == FetchFailureCategory.TIMEOUT -> SourceFetchState.TIMEOUT
            finalStorageState == SourceCursorStorageState.TRANSIENT_FAILURE ||
                finalStorageState == SourceCursorStorageState.CURSOR_INVALID ||
                finalStorageState == SourceCursorStorageState.UNSUPPORTED ||
                finalStorageState == SourceCursorStorageState.PAGINATION_LOOP ||
                finalCompletionReason == WaveCompletionReason.ATTEMPT_BUDGET_REACHED -> SourceFetchState.FAILED
            itemsProcessedCount > 0 -> SourceFetchState.SUCCESS
            else -> SourceFetchState.EMPTY
        }

        val totalWaveDurationMs = ((System.nanoTime() - waveStartNs) / 1_000_000L).coerceAtLeast(0L)
        val timingBreakdown = FetchWaveTimingBreakdown(
            totalWaveDurationMs = totalWaveDurationMs,
            httpDurationMs = (totalHttpDurationNs / 1_000_000L).coerceAtLeast(0L),
            parsingDurationMs = (totalParsingDurationNs / 1_000_000L).coerceAtLeast(0L),
            qualityGateDurationMs = (totalQualityGateDurationNs / 1_000_000L).coerceAtLeast(0L),
            persistenceDurationMs = (totalPersistenceDurationNs / 1_000_000L).coerceAtLeast(0L),
            checkpointDurationMs = (totalCheckpointDurationNs / 1_000_000L).coerceAtLeast(0L)
        )

        val statusSummary = SourceStatusSummary(
            sourceId = activeSource.id,
            sourceName = activeSource.name,
            success = ok,
            itemCount = itemsProcessedCount,
            message = statusMsg,
            httpCode = finalHttpCode,
            endpointUrl = FetchDiagnosticSanitizer.sanitizeUrl(finalEndpointUrl),
            errorDetail = FetchDiagnosticSanitizer.sanitizeText(finalErrorDetail),
            rejectedJunkCount = totalRejectedJunk,
            fetchState = fetchState,
            failureCategory = finalFailureCategory,
            finalUrl = FetchDiagnosticSanitizer.sanitizeUrl(finalUrl),
            contentType = finalContentType,
            responseSnippet = FetchDiagnosticSanitizer.sanitizeText(finalSnippet),
            pageStatus = finalPageStatus,
            logicalPageIndex = currentLogicalPage,
            attempts = allAttempts, // Retain ALL sanitized attempts; dialog caps display at 12
            anomalyNotes = allAnomalies,
            durationMs = totalWaveDurationMs,
            timingBreakdown = timingBreakdown
        )

        val summary = BulkGetSummary(
            totalSources = 1,
            succeededSources = if (ok) 1 else 0,
            savedUniqueCount = newlyAddedCount,
            duplicateGroupCount = duplicateGroups.size,
            sourceStatuses = listOf(statusSummary),
            targetGenre = targetGenre,
            newlyAddedCount = newlyAddedCount,
            updatedCount = 0,
            skippedEmptyCount = skippedEmptyCount,
            rejectedJunkCount = totalRejectedJunk,
            reachedEndSources = if (finalStorageState == SourceCursorStorageState.EXHAUSTED) listOf(activeSource.name) else emptyList(),
            nextPageCursors = emptyMap(),
            scanlationAddedCount = scanlationAddedCount,
            skippedExistingCount = skippedExistingCount,
            paginationLoopSources = if (finalStorageState == SourceCursorStorageState.PAGINATION_LOOP) listOf(activeSource.name) else emptyList(),
            invalidCursorSources = if (finalStorageState == SourceCursorStorageState.CURSOR_INVALID) listOf(activeSource.name) else emptyList(),
            unsupportedSources = if (finalStorageState == SourceCursorStorageState.UNSUPPORTED) listOf(activeSource.name) else emptyList(),
            failedSources = if (finalStorageState == SourceCursorStorageState.TRANSIENT_FAILURE ||
                finalCompletionReason == WaveCompletionReason.ATTEMPT_BUDGET_REACHED
            ) listOf(activeSource.name) else emptyList(),
            completionReason = finalCompletionReason,
            logicalPagesVisited = logicalPagesVisited,
            totalHttpAttempts = totalHttpAttempts,
            activeSourceId = activeSource.id,
            hasPendingCheckpoint = hasPendingCheckpoint,
            totalDurationMs = totalWaveDurationMs,
            timingBreakdown = timingBreakdown
        )
        summary to duplicateGroups
    }

    private fun buildDuplicateGroups(
        duplicateDraftsByKey: Map<String, MutableList<FetchedManhwaDraft>>,
        existingByKey: Map<String, ManhwaItem>,
        isEn: Boolean = true
    ): List<DuplicateGroup> {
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
                        sourceName = existing.sourceNames.firstOrNull() ?: if (isEn) "Saved" else "Tersimpan",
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
        return duplicateGroups
    }
}
