package com.example.data.repository

import com.example.data.local.PendingPageCheckpointEntity
import com.example.data.local.SourceCandidateStateEntity
import com.example.data.local.WaveStagingDao
import com.example.data.model.CandidateProcessingState
import com.example.data.model.ChapterCountKind
import com.example.data.model.CursorDecodeResult
import com.example.data.model.CursorPairKey
import com.example.data.model.FetchCursor
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.PendingPageCheckpoint
import com.example.data.model.SourceCandidateRecord
import com.example.data.network.FetchedManhwaDraft
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Durable staging contract for [PendingPageCheckpoint] so candidate snapshots survive
 * mid-page quota cutoffs, catalog reordering between waves, and app restarts.
 */
interface PendingPageCheckpointStore {
    suspend fun readCheckpoint(source: ManhwaSource, targetGenre: String): PendingPageCheckpoint?
    suspend fun saveCheckpoint(checkpoint: PendingPageCheckpoint)
    suspend fun updateNextCandidateIndex(sourceId: String, targetGenre: String, nextCandidateIndex: Int)
    suspend fun deleteCheckpoint(sourceId: String, targetGenre: String)
    suspend fun clearAllCheckpoints()

    suspend fun readCandidateStates(): Map<String, SourceCandidateRecord> = emptyMap()

    suspend fun commitCandidateStatesAndIndex(
        records: List<SourceCandidateRecord>,
        sourceId: String,
        targetGenre: String,
        nextCandidateIndex: Int
    ) {
        updateNextCandidateIndex(sourceId, targetGenre, nextCandidateIndex)
    }

    suspend fun deleteRejectedCandidateStates(sourceId: String, targetGenre: String) {}
}

internal object DraftCheckpointCodec {
    fun encodeDrafts(drafts: List<FetchedManhwaDraft>): String {
        val arr = JSONArray()
        drafts.forEach { d ->
            arr.put(
                JSONObject()
                    .put("externalId", d.externalId)
                    .put("title", d.title)
                    .put("normalizedKey", d.normalizedKey)
                    .put("synopsis", d.synopsis)
                    .put("coverUrl", d.coverUrl)
                    .put("author", d.author)
                    .put("status", d.status.name)
                    .put("rating", d.rating)
                    .put("totalChapters", d.totalChapters)
                    .put("rawTags", JSONArray(d.rawTags))
                    .put("sourceId", d.sourceId)
                    .put("sourceName", d.sourceName)
                    .put("sourceUrl", d.sourceUrl)
                    .put("lastUpdatedMillis", d.lastUpdatedMillis)
                    .put("latestChapterLabel", d.latestChapterLabel)
                    .put("recentChaptersSummary", d.recentChaptersSummary)
                    .put("altTitles", JSONArray(d.altTitles))
                    .put("coverRefererUrl", d.coverRefererUrl)
                    .put("chapterCountKind", d.chapterCountKind.name)
            )
        }
        return arr.toString()
    }

    fun decodeDrafts(raw: String): List<FetchedManhwaDraft> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rawTags = o.optJSONArray("rawTags")?.let { ta ->
                        buildList { for (j in 0 until ta.length()) ta.optString(j).takeIf { it.isNotBlank() }?.let(::add) }
                    }.orEmpty()
                    val altTitles = o.optJSONArray("altTitles")?.let { aa ->
                        buildList { for (j in 0 until aa.length()) aa.optString(j).takeIf { it.isNotBlank() }?.let(::add) }
                    }.orEmpty()
                    val totalChapters = o.optLong("totalChapters", 0L)
                    val kind = runCatching {
                        ChapterCountKind.valueOf(o.optString("chapterCountKind", ""))
                    }.getOrElse {
                        if (totalChapters > 0L) ChapterCountKind.REPORTED else ChapterCountKind.UNKNOWN
                    }
                    add(
                        FetchedManhwaDraft(
                            externalId = o.optString("externalId", ""),
                            title = o.optString("title", ""),
                            normalizedKey = o.optString("normalizedKey", ""),
                            synopsis = o.optString("synopsis", ""),
                            coverUrl = o.optString("coverUrl", ""),
                            author = o.optString("author", ""),
                            status = ManhwaStatus.fromRaw(o.optString("status", "")),
                            rating = o.optDouble("rating", 0.0),
                            totalChapters = totalChapters,
                            rawTags = rawTags,
                            sourceId = o.optString("sourceId", ""),
                            sourceName = o.optString("sourceName", ""),
                            sourceUrl = o.optString("sourceUrl", ""),
                            lastUpdatedMillis = o.optLong("lastUpdatedMillis", 0L),
                            latestChapterLabel = o.optString("latestChapterLabel", ""),
                            recentChaptersSummary = o.optString("recentChaptersSummary", ""),
                            altTitles = altTitles,
                            coverRefererUrl = o.optString("coverRefererUrl", ""),
                            chapterCountKind = kind
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}

class RoomPendingPageCheckpointStore(
    private val dao: WaveStagingDao
) : PendingPageCheckpointStore {

    override suspend fun readCheckpoint(source: ManhwaSource, targetGenre: String): PendingPageCheckpoint? {
        val pairKey = CursorPairKey.encode(source.id, targetGenre)
        val entity = dao.getCheckpoint(pairKey) ?: return null
        val requested = (FetchCursor.deserialize(entity.requestedCursorJson, source) as? CursorDecodeResult.Valid)?.cursor
        val next = (FetchCursor.deserialize(entity.nextCursorJson, source) as? CursorDecodeResult.Valid)?.cursor
        val drafts = DraftCheckpointCodec.decodeDrafts(entity.candidatesPayloadJson)
        if (drafts.isEmpty() || entity.nextCandidateIndex >= drafts.size) {
            dao.deleteCheckpoint(pairKey)
            return null
        }
        return PendingPageCheckpoint(
            sourceId = entity.sourceId,
            genreKey = entity.genreKey,
            requestedCursor = requested,
            nextCursor = next,
            logicalPageIndex = entity.logicalPageIndex.coerceAtLeast(1),
            pageFingerprint = entity.pageFingerprint,
            candidates = drafts,
            nextCandidateIndex = entity.nextCandidateIndex.coerceAtLeast(0),
            nextIsExhausted = entity.nextIsExhausted,
            createdAtMillis = entity.createdAtMillis
        )
    }

    override suspend fun saveCheckpoint(checkpoint: PendingPageCheckpoint) {
        val pairKey = CursorPairKey.encode(checkpoint.sourceId, checkpoint.genreKey)
        dao.upsertCheckpoint(
            PendingPageCheckpointEntity(
                pairKey = pairKey,
                sourceId = checkpoint.sourceId,
                genreKey = CursorPairKey.normalizeGenre(checkpoint.genreKey),
                requestedCursorJson = checkpoint.requestedCursor?.serialize().orEmpty(),
                nextCursorJson = checkpoint.nextCursor?.serialize().orEmpty(),
                logicalPageIndex = checkpoint.logicalPageIndex.coerceAtLeast(1),
                pageFingerprint = checkpoint.pageFingerprint,
                candidatesPayloadJson = DraftCheckpointCodec.encodeDrafts(checkpoint.candidates),
                nextCandidateIndex = checkpoint.nextCandidateIndex.coerceAtLeast(0),
                nextIsExhausted = checkpoint.nextIsExhausted,
                createdAtMillis = checkpoint.createdAtMillis
            )
        )
    }

    override suspend fun updateNextCandidateIndex(
        sourceId: String,
        targetGenre: String,
        nextCandidateIndex: Int
    ) {
        val pairKey = CursorPairKey.encode(sourceId, targetGenre)
        dao.updateNextCandidateIndex(pairKey, nextCandidateIndex.coerceAtLeast(0))
    }

    override suspend fun deleteCheckpoint(sourceId: String, targetGenre: String) {
        val pairKey = CursorPairKey.encode(sourceId, targetGenre)
        dao.deleteCheckpoint(pairKey)
    }

    override suspend fun clearAllCheckpoints() {
        dao.clearAllCheckpoints()
    }

    override suspend fun readCandidateStates(): Map<String, SourceCandidateRecord> =
        dao.getAllCandidateStates().mapNotNull { entity ->
            val st = runCatching { CandidateProcessingState.valueOf(entity.state) }.getOrNull()
                ?: return@mapNotNull null
            SourceCandidateRecord(
                candidateKey = entity.candidateKey,
                sourceId = entity.sourceId,
                genreKey = entity.genreKey,
                normalizedTitleKey = entity.normalizedTitleKey,
                state = st,
                updatedAtMillis = entity.updatedAtMillis
            )
        }.associateBy { it.candidateKey }

    override suspend fun commitCandidateStatesAndIndex(
        records: List<SourceCandidateRecord>,
        sourceId: String,
        targetGenre: String,
        nextCandidateIndex: Int
    ) {
        val pairKey = CursorPairKey.encode(sourceId, targetGenre)
        val entities = records.map { rec ->
            SourceCandidateStateEntity(
                candidateKey = rec.candidateKey,
                sourceId = rec.sourceId,
                genreKey = rec.genreKey,
                normalizedTitleKey = rec.normalizedTitleKey,
                state = rec.state.name,
                updatedAtMillis = rec.updatedAtMillis
            )
        }
        dao.commitCandidateStatesAndCheckpointIndex(
            entities = entities,
            pairKey = pairKey,
            nextIndex = nextCandidateIndex.coerceAtLeast(0)
        )
    }

    override suspend fun deleteRejectedCandidateStates(sourceId: String, targetGenre: String) {
        val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
        val allGenres = if (genreNorm == CursorPairKey.ALL_GENRES_KEY) 1 else 0
        dao.deleteRejectedCandidateStates(
            sourceId = sourceId.trim(),
            genreKey = genreNorm,
            allGenres = allGenres
        )
    }
}

class InMemoryPendingPageCheckpointStore : PendingPageCheckpointStore {
    private val mutex = Mutex()
    private val checkpoints = mutableMapOf<String, PendingPageCheckpoint>()
    private val candidateStates = mutableMapOf<String, SourceCandidateRecord>()

    override suspend fun readCheckpoint(source: ManhwaSource, targetGenre: String): PendingPageCheckpoint? =
        mutex.withLock {
            val pairKey = CursorPairKey.encode(source.id, targetGenre)
            val cp = checkpoints[pairKey] ?: return@withLock null
            if (cp.candidates.isEmpty() || cp.nextCandidateIndex >= cp.candidates.size) {
                checkpoints.remove(pairKey)
                null
            } else {
                cp
            }
        }

    override suspend fun saveCheckpoint(checkpoint: PendingPageCheckpoint) = mutex.withLock {
        val pairKey = CursorPairKey.encode(checkpoint.sourceId, checkpoint.genreKey)
        checkpoints[pairKey] = checkpoint.copy(genreKey = CursorPairKey.normalizeGenre(checkpoint.genreKey))
    }

    override suspend fun updateNextCandidateIndex(
        sourceId: String,
        targetGenre: String,
        nextCandidateIndex: Int
    ) {
        mutex.withLock {
            val pairKey = CursorPairKey.encode(sourceId, targetGenre)
            checkpoints[pairKey]?.let { cp ->
                checkpoints[pairKey] = cp.copy(nextCandidateIndex = nextCandidateIndex.coerceAtLeast(0))
            }
        }
    }

    override suspend fun deleteCheckpoint(sourceId: String, targetGenre: String) {
        mutex.withLock {
            val pairKey = CursorPairKey.encode(sourceId, targetGenre)
            checkpoints.remove(pairKey)
        }
    }

    override suspend fun clearAllCheckpoints() {
        mutex.withLock {
            checkpoints.clear()
            candidateStates.clear()
        }
    }

    override suspend fun readCandidateStates(): Map<String, SourceCandidateRecord> = mutex.withLock {
        candidateStates.toMap()
    }

    override suspend fun commitCandidateStatesAndIndex(
        records: List<SourceCandidateRecord>,
        sourceId: String,
        targetGenre: String,
        nextCandidateIndex: Int
    ) {
        mutex.withLock {
            records.forEach { candidateStates[it.candidateKey] = it }
            val pairKey = CursorPairKey.encode(sourceId, targetGenre)
            checkpoints[pairKey]?.let { cp ->
                checkpoints[pairKey] = cp.copy(nextCandidateIndex = nextCandidateIndex.coerceAtLeast(0))
            }
        }
    }

    override suspend fun deleteRejectedCandidateStates(sourceId: String, targetGenre: String) {
        mutex.withLock {
            val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
            candidateStates.entries.removeIf { (_, rec) ->
                rec.sourceId == sourceId.trim() &&
                    (genreNorm == CursorPairKey.ALL_GENRES_KEY || rec.genreKey == genreNorm) &&
                    rec.state == CandidateProcessingState.REJECTED
            }
        }
    }
}
