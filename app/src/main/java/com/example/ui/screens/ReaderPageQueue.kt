package com.example.ui.screens

import java.util.concurrent.atomic.AtomicLong

/**
 * 4-part unique page identity for Reader image state, retries, and prefetch coordination.
 * Prevents cross-source, cross-manga, or cross-chapter collisions.
 */
data class ReaderPageKey(
    val sourceId: String,
    val mangaId: String,
    val chapterId: String,
    val pageIndex: Int
)

enum class ReaderPageLoadState {
    NOT_REQUESTED,
    QUEUED,
    LOADING,
    LOADED,
    FAILED
}

enum class ReaderPagePriority(val rank: Int) {
    ACTIVE(0),
    NEXT(1),
    PREFETCH(2),
    FAR(3)
}

data class ReaderPageEntry(
    val key: ReaderPageKey,
    val state: ReaderPageLoadState = ReaderPageLoadState.NOT_REQUESTED,
    val pageRequestId: Long = 0L,
    val priority: ReaderPagePriority = ReaderPagePriority.FAR,
    val errorReason: String? = null
)

/**
 * Deterministic priority queue & anti-race state coordinator for Reader pages.
 *
 * - Enforces 4-part [ReaderPageKey].
 * - Assigns monotonic `pageRequestId` per request so stale completions/errors never overwrite newer retries.
 * - Limits concurrent prefetch slots and returns preempted low-priority keys when ACTIVE/NEXT arrives.
 * - Never blocks displaying page 0 waiting for the rest of the chapter.
 */
class ReaderPageStateTracker(
    val maxConcurrency: Int = 3
) {
    private val requestSeq = AtomicLong(0L)
    private val entries = LinkedHashMap<ReaderPageKey, ReaderPageEntry>()
    private val activeSlots = LinkedHashMap<ReaderPageKey, ReaderPagePriority>()

    @Synchronized
    fun entryFor(key: ReaderPageKey): ReaderPageEntry =
        entries[key] ?: ReaderPageEntry(key = key)

    @Synchronized
    fun stateFor(key: ReaderPageKey): ReaderPageLoadState =
        entries[key]?.state ?: ReaderPageLoadState.NOT_REQUESTED

    @Synchronized
    fun errorFor(key: ReaderPageKey): String? =
        entries[key]?.errorReason

    @Synchronized
    fun requestIdFor(key: ReaderPageKey): Long =
        entries[key]?.pageRequestId ?: 0L

    @Synchronized
    fun markQueued(key: ReaderPageKey, priority: ReaderPagePriority): ReaderPageEntry {
        val existing = entries[key]
        if (existing != null &&
            (existing.state == ReaderPageLoadState.LOADED || existing.state == ReaderPageLoadState.LOADING)
        ) {
            return existing
        }
        val updated = ReaderPageEntry(
            key = key,
            state = ReaderPageLoadState.QUEUED,
            pageRequestId = existing?.pageRequestId ?: 0L,
            priority = priority,
            errorReason = null
        )
        entries[key] = updated
        return updated
    }

    /**
     * Begins loading [key] at [priority] and returns `(requestId, preemptedKeys)`.
     * If all [maxConcurrency] slots are occupied, the lowest-priority running slot (strictly lower
     * than [priority]) is preempted and returned so callers can cancel its prefetch request.
     */
    @Synchronized
    fun beginRequest(key: ReaderPageKey, priority: ReaderPagePriority): Pair<Long, List<ReaderPageKey>> {
        val preempted = mutableListOf<ReaderPageKey>()
        if (key !in activeSlots && activeSlots.size >= maxConcurrency) {
            val victim = activeSlots.entries
                .filter { it.value.rank > priority.rank }
                .maxByOrNull { it.value.rank }
            if (victim != null) {
                activeSlots.remove(victim.key)
                val prev = entries[victim.key]
                if (prev != null && prev.state == ReaderPageLoadState.LOADING) {
                    entries[victim.key] = prev.copy(state = ReaderPageLoadState.QUEUED)
                }
                preempted.add(victim.key)
            }
        }
        val reqId = requestSeq.incrementAndGet()
        activeSlots[key] = priority
        entries[key] = ReaderPageEntry(
            key = key,
            state = ReaderPageLoadState.LOADING,
            pageRequestId = reqId,
            priority = priority,
            errorReason = null
        )
        return reqId to preempted
    }

    /**
     * Returns true if [requestId] matched the latest active request for [key] and updated UI state.
     * Returns false for stale completions (caller may still retain decoded image in cache).
     */
    @Synchronized
    fun markLoaded(key: ReaderPageKey, requestId: Long): Boolean {
        val current = entries[key]
        if (current != null && current.pageRequestId != 0L && current.pageRequestId != requestId) {
            return false
        }
        activeSlots.remove(key)
        entries[key] = ReaderPageEntry(
            key = key,
            state = ReaderPageLoadState.LOADED,
            pageRequestId = if (requestId != 0L) requestId else (current?.pageRequestId ?: requestSeq.incrementAndGet()),
            priority = current?.priority ?: ReaderPagePriority.ACTIVE,
            errorReason = null
        )
        return true
    }

    /**
     * Returns true if [requestId] matched the latest active request for [key] and updated error state.
     */
    @Synchronized
    fun markFailed(key: ReaderPageKey, requestId: Long, reason: String): Boolean {
        val current = entries[key]
        if (current != null && current.pageRequestId != 0L && current.pageRequestId != requestId) {
            return false
        }
        activeSlots.remove(key)
        entries[key] = ReaderPageEntry(
            key = key,
            state = ReaderPageLoadState.FAILED,
            pageRequestId = if (requestId != 0L) requestId else (current?.pageRequestId ?: requestSeq.incrementAndGet()),
            priority = current?.priority ?: ReaderPagePriority.ACTIVE,
            errorReason = reason
        )
        return true
    }

    @Synchronized
    fun clearAll() {
        entries.clear()
        activeSlots.clear()
    }

    @Synchronized
    fun activeCount(): Int = activeSlots.size

    companion object {
        fun computePriority(pageIndex: Int, activePageIndex: Int): ReaderPagePriority {
            val delta = kotlin.math.abs(pageIndex - activePageIndex)
            return when {
                delta == 0 -> ReaderPagePriority.ACTIVE
                delta == 1 -> ReaderPagePriority.NEXT
                delta in 2..3 -> ReaderPagePriority.PREFETCH
                else -> ReaderPagePriority.FAR
            }
        }

        fun selectPrefetchIndices(
            activePageIndex: Int,
            totalPages: Int,
            maxAhead: Int = 2
        ): List<Int> {
            if (totalPages <= 0 || maxAhead <= 0) return emptyList()
            val start = (activePageIndex + 1).coerceAtLeast(0)
            val endExclusive = (activePageIndex + 1 + maxAhead).coerceAtMost(totalPages)
            if (start >= endExclusive) return emptyList()
            return (start until endExclusive).toList()
        }
    }
}
