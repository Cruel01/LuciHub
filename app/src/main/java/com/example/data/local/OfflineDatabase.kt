package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.AdapterType
import com.example.data.model.AiRecommendation
import com.example.data.model.BookmarkEntry
import com.example.data.model.BookmarkType
import com.example.data.model.ChapterAccessState
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.ReadingProgress
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.UserProfile
import kotlinx.coroutines.flow.Flow

private const val LIST_SEP = "|||"

@Entity(tableName = "offline_chapters")
data class OfflineChapterEntity(
    @PrimaryKey val chapterKey: String,
    val manhwaId: String,
    val manhwaTitle: String,
    val chapterId: String,
    val chapterNumber: Double,
    val chapterTitle: String,
    val sourceName: String,
    val coverUrl: String,
    val pagesPayload: String,
    val downloadedAt: Long = System.currentTimeMillis(),
    val coverRefererUrl: String = ""
)

@Entity(tableName = "pending_unlock_chapters")
data class PendingUnlockChapterEntity(
    @PrimaryKey val chapterKey: String,
    val manhwaId: String,
    val chapterNumber: Double,
    val externalUrl: String,
    val sourceName: String,
    val unlockAtMillis: Long = 0L,
    val lastCheckedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "cached_chapters",
    primaryKeys = ["manhwaId", "sourceId", "canonicalSeriesUrl", "chapterId"],
    indices = [
        Index(value = ["manhwaId"]),
        Index(value = ["manhwaId", "sourceId", "canonicalSeriesUrl"])
    ]
)
data class CachedChapterEntity(
    val manhwaId: String,
    val sourceId: String,
    val canonicalSeriesUrl: String,
    val chapterId: String,
    val number: Double,
    val title: String,
    val sourceName: String,
    val externalUrl: String,
    val pageCount: Int,
    val languageCode: String,
    val publishedAtMillis: Long,
    val thumbnailUrl: String,
    val isLocked: Boolean,
    val coinPrice: Int,
    val unlockAtMillis: Long,
    val lockReason: String,
    val cachedAtMillis: Long = System.currentTimeMillis(),
    val accessState: String = ChapterAccessState.UNVERIFIED.name
) {
    fun toDomain(offlineSaved: Boolean): ChapterSummary {
        val resolvedAccess = ChapterAccessState.fromRaw(accessState)
        val effectiveLocked = when (resolvedAccess) {
            ChapterAccessState.PAID, ChapterAccessState.UPCOMING -> true
            ChapterAccessState.FREE, ChapterAccessState.EXTERNAL, ChapterAccessState.UNVERIFIED -> false
        }
        return ChapterSummary(
            id = chapterId,
            manhwaId = manhwaId,
            number = number,
            title = title,
            sourceName = sourceName,
            externalUrl = externalUrl,
            pageCount = pageCount,
            offlineSaved = offlineSaved,
            languageCode = languageCode,
            publishedAtMillis = publishedAtMillis,
            thumbnailUrl = thumbnailUrl,
            isLocked = effectiveLocked,
            coinPrice = coinPrice,
            unlockAtMillis = unlockAtMillis,
            lockReason = lockReason,
            accessState = resolvedAccess
        )
    }

    companion object {
        fun fromDomain(
            ch: ChapterSummary,
            cachedAtMillis: Long,
            sourceId: String = "",
            canonicalSeriesUrl: String = ""
        ): CachedChapterEntity =
            CachedChapterEntity(
                manhwaId = ch.manhwaId,
                sourceId = sourceId.trim(),
                canonicalSeriesUrl = canonicalSeriesUrl.trim().trimEnd('/'),
                chapterId = ch.id,
                number = ch.number,
                title = ch.title,
                sourceName = ch.sourceName,
                externalUrl = ch.externalUrl,
                pageCount = ch.pageCount,
                languageCode = ch.languageCode,
                publishedAtMillis = ch.publishedAtMillis,
                thumbnailUrl = ch.thumbnailUrl,
                isLocked = ch.isLocked,
                coinPrice = ch.coinPrice,
                unlockAtMillis = ch.unlockAtMillis,
                lockReason = ch.lockReason,
                cachedAtMillis = cachedAtMillis,
                accessState = ch.accessState.name
            )
    }
}

@Entity(
    tableName = "chapter_cache_meta",
    primaryKeys = ["manhwaId", "sourceId", "canonicalSeriesUrl"]
)
data class ChapterCacheMetaEntity(
    val manhwaId: String,
    val sourceId: String,
    val canonicalSeriesUrl: String,
    val lastSuccessAtMillis: Long? = null,
    val knownTotalChapters: Long? = null,
    val isConfirmedComplete: Boolean = false,
    val lastFetchState: String = "EMPTY",
    val needsWebViewFallback: Boolean = false,
    val lastRefreshFailed: Boolean = false,
    val parserVersion: Int = 0
)

@Entity(
    tableName = "cached_chapter_pages",
    primaryKeys = ["manhwaId", "sourceId", "canonicalChapterUrl", "chapterId"],
    indices = [
        Index(value = ["manhwaId"]),
        Index(value = ["manhwaId", "sourceId", "canonicalChapterUrl", "chapterId"], unique = true)
    ]
)
data class CachedChapterPagesEntity(
    val manhwaId: String,
    val sourceId: String,
    val canonicalChapterUrl: String,
    val chapterId: String,
    val pagesPayload: String,
    val cachedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "local_resume_positions")
data class LocalResumeEntity(
    @PrimaryKey val manhwaId: String,
    val chapterId: String,
    val chapterNumber: Double,
    val chapterTitle: String,
    val lastPageIndex: Int,
    val totalPages: Int,
    val scrollOffset: Int,
    val readingSeconds: Long,
    val updatedAt: Long = System.currentTimeMillis(),
    val manhwaTitle: String = "",
    val coverUrl: String = "",
    val completed: Boolean = false,
    val genresCsv: String = "",
    val coverRefererUrl: String = ""
) {
    fun toDomain(): ReadingProgress {
        val safeTotal = totalPages.coerceAtLeast(1)
        val pct = (((lastPageIndex + 1).toDouble() / safeTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        return ReadingProgress(
            id = manhwaId,
            manhwaId = manhwaId,
            manhwaTitle = manhwaTitle.ifBlank { chapterTitle },
            coverUrl = coverUrl,
            coverRefererUrl = coverRefererUrl,
            chapterId = chapterId,
            chapterNumber = chapterNumber,
            chapterTitle = chapterTitle,
            lastPageIndex = lastPageIndex.toLong(),
            totalPages = safeTotal.toLong(),
            scrollOffset = scrollOffset.toLong(),
            percentComplete = pct,
            readingSeconds = readingSeconds,
            completed = completed,
            genres = genresCsv.split(LIST_SEP).filter { it.isNotBlank() }
        )
    }
}

@Entity(tableName = "guest_profile")
data class GuestProfileEntity(
    @PrimaryKey val id: String = "guest_local",
    val displayName: String = "Pembaca LuciHub",
    val totalReadingSeconds: Long = 0L,
    val chaptersRead: Long = 0L,
    val booksCompleted: Long = 0L,
    val streakDays: Long = 0L,
    val xpPoints: Long = 0L,
    val unlockedBadgesCsv: String = "",
    val lastReadDate: String = ""
) {
    fun toDomain(): UserProfile = UserProfile(
        id = id,
        userId = id,
        displayName = displayName,
        totalReadingSeconds = totalReadingSeconds,
        chaptersRead = chaptersRead,
        booksCompleted = booksCompleted,
        streakDays = streakDays,
        xpPoints = xpPoints,
        unlockedBadges = unlockedBadgesCsv.split(LIST_SEP).filter { it.isNotBlank() },
        lastReadDate = lastReadDate
    )
}

@Entity(tableName = "guest_sources")
data class GuestSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val adapterType: String,
    val enabled: Boolean,
    val lastSyncStatus: String,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDomain(): ManhwaSource = ManhwaSource(
        id = id,
        name = name,
        baseUrl = baseUrl,
        adapterType = AdapterType.fromRaw(adapterType).name,
        enabled = enabled,
        lastSyncStatus = lastSyncStatus
    )
}

@Entity(tableName = "guest_library")
data class GuestManhwaEntity(
    @PrimaryKey val id: String,
    val title: String,
    val normalizedKey: String,
    val synopsis: String,
    val coverUrl: String,
    val author: String,
    val status: String,
    val rating: Double,
    val totalChapters: Long,
    val rawTagsCsv: String,
    val normalizedGenresCsv: String,
    val sourceNamesCsv: String,
    val sourceUrlsCsv: String,
    val primarySourceId: String,
    val externalId: String,
    val favorite: Boolean,
    val manualEntry: Boolean,
    val updatedAt: Long = System.currentTimeMillis(),
    val lastUpdatedMillis: Long = 0L,
    val latestChapterLabel: String = "",
    val recentChaptersSummary: String = "",
    val altTitlesCsv: String = "",
    val readingStatus: String = ReadingShelfStatus.NONE.name,
    val coverRefererUrl: String = ""
) {
    fun toDomain(): ManhwaItem = ManhwaItem(
        id = id,
        title = title,
        normalizedKey = normalizedKey,
        synopsis = synopsis,
        coverUrl = coverUrl,
        coverRefererUrl = coverRefererUrl,
        author = author,
        status = ManhwaStatus.fromRaw(status).name,
        rating = rating,
        totalChapters = totalChapters,
        rawTags = rawTagsCsv.split(LIST_SEP).filter { it.isNotBlank() },
        normalizedGenres = normalizedGenresCsv.split(LIST_SEP).filter { it.isNotBlank() },
        altTitles = altTitlesCsv.split(LIST_SEP).filter { it.isNotBlank() },
        sourceNames = sourceNamesCsv.split(LIST_SEP).filter { it.isNotBlank() },
        sourceUrls = sourceUrlsCsv.split(LIST_SEP).filter { it.isNotBlank() },
        primarySourceId = primarySourceId,
        externalId = externalId,
        favorite = favorite,
        readingStatus = ReadingShelfStatus.fromRaw(readingStatus).name,
        manualEntry = manualEntry,
        lastUpdatedMillis = lastUpdatedMillis.takeIf { it > 0L } ?: updatedAt,
        latestChapterLabel = latestChapterLabel,
        recentChaptersSummary = recentChaptersSummary
    )

    companion object {
        fun encodeList(items: List<String>): String =
            items.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(LIST_SEP)
    }
}

@Entity(tableName = "guest_bookmarks")
data class GuestBookmarkEntity(
    @PrimaryKey val id: String,
    val manhwaId: String,
    val manhwaTitle: String,
    val coverUrl: String,
    val bookmarkType: String,
    val chapterId: String,
    val chapterNumber: Double,
    val pageNumber: Long,
    val note: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val coverRefererUrl: String = ""
) {
    fun toDomain(): BookmarkEntry = BookmarkEntry(
        id = id,
        manhwaId = manhwaId,
        manhwaTitle = manhwaTitle,
        coverUrl = coverUrl,
        coverRefererUrl = coverRefererUrl,
        bookmarkType = BookmarkType.fromRaw(bookmarkType).name,
        chapterId = chapterId,
        chapterNumber = chapterNumber,
        pageNumber = pageNumber,
        note = note
    )
}

@Entity(tableName = "guest_recommendations")
data class GuestRecommendationEntity(
    @PrimaryKey val id: String,
    val manhwaId: String,
    val title: String,
    val coverUrl: String,
    val matchScore: Long,
    val reason: String,
    val suggestedGenresCsv: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val coverRefererUrl: String = ""
) {
    fun toDomain(): AiRecommendation = AiRecommendation(
        id = id,
        manhwaId = manhwaId,
        title = title,
        coverUrl = coverUrl,
        coverRefererUrl = coverRefererUrl,
        matchScore = matchScore,
        reason = reason,
        suggestedGenres = suggestedGenresCsv.split(LIST_SEP).filter { it.isNotBlank() }
    )
}

@Dao
interface OfflineDao {
    @Query("SELECT * FROM offline_chapters ORDER BY downloadedAt DESC")
    fun observeAllOfflineChapters(): Flow<List<OfflineChapterEntity>>

    @Query("SELECT * FROM offline_chapters WHERE manhwaId = :manhwaId ORDER BY chapterNumber ASC")
    fun observeOfflineForManhwa(manhwaId: String): Flow<List<OfflineChapterEntity>>

    @Query("SELECT * FROM offline_chapters WHERE chapterKey = :key LIMIT 1")
    suspend fun getChapterByKey(key: String): OfflineChapterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChapter(chapter: OfflineChapterEntity)

    @Query("DELETE FROM offline_chapters WHERE chapterKey = :key")
    suspend fun deleteChapterByKey(key: String)

    @Query("DELETE FROM offline_chapters")
    suspend fun clearAllOfflineChapters()

    @Query("SELECT COUNT(*) FROM offline_chapters")
    fun observeOfflineCount(): Flow<Int>

    @Query("SELECT * FROM local_resume_positions WHERE manhwaId = :manhwaId LIMIT 1")
    suspend fun getResumePosition(manhwaId: String): LocalResumeEntity?

    @Query("SELECT * FROM local_resume_positions ORDER BY updatedAt DESC")
    fun observeAllResumePositions(): Flow<List<LocalResumeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResumePosition(pos: LocalResumeEntity)

    @Query(
        """
        UPDATE local_resume_positions
        SET coverUrl = :coverUrl,
            coverRefererUrl = CASE WHEN TRIM(:coverRefererUrl) != '' THEN :coverRefererUrl ELSE coverRefererUrl END
        WHERE manhwaId = :manhwaId AND TRIM(coverUrl) = ''
        """
    )
    suspend fun backfillResumeCoverIfEmpty(
        manhwaId: String,
        coverUrl: String,
        coverRefererUrl: String
    ): Int

    @Query(
        """
        UPDATE local_resume_positions
        SET coverUrl = :coverUrl,
            coverRefererUrl = CASE WHEN TRIM(:coverRefererUrl) != '' THEN :coverRefererUrl ELSE coverRefererUrl END
        WHERE manhwaId = :manhwaId
        """
    )
    suspend fun replaceResumeCover(
        manhwaId: String,
        coverUrl: String,
        coverRefererUrl: String
    ): Int

    @Query("DELETE FROM local_resume_positions")
    suspend fun clearAllResumePositions()

    @Query("SELECT * FROM pending_unlock_chapters WHERE manhwaId = :manhwaId ORDER BY chapterNumber DESC")
    suspend fun getPendingUnlockChapters(manhwaId: String): List<PendingUnlockChapterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingUnlockChapters(list: List<PendingUnlockChapterEntity>)

    @Query("DELETE FROM pending_unlock_chapters WHERE chapterKey = :key")
    suspend fun deletePendingUnlockChapter(key: String)

    @Query("DELETE FROM pending_unlock_chapters WHERE manhwaId = :manhwaId")
    suspend fun clearPendingUnlockForManhwa(manhwaId: String)

    @Query(
        """
        SELECT * FROM cached_chapters
        WHERE manhwaId = :manhwaId AND sourceId = :sourceId AND canonicalSeriesUrl = :canonicalSeriesUrl
        ORDER BY number DESC
        """
    )
    suspend fun getCachedChaptersForSource(
        manhwaId: String,
        sourceId: String,
        canonicalSeriesUrl: String
    ): List<CachedChapterEntity>

    @Query("SELECT * FROM cached_chapters WHERE manhwaId = :manhwaId ORDER BY number DESC")
    suspend fun getCachedChaptersForManhwa(manhwaId: String): List<CachedChapterEntity>

    @Query(
        """
        SELECT MAX(cachedAtMillis) FROM cached_chapters
        WHERE manhwaId = :manhwaId AND sourceId = :sourceId AND canonicalSeriesUrl = :canonicalSeriesUrl
        """
    )
    suspend fun getLatestChapterCacheTimeForSource(
        manhwaId: String,
        sourceId: String,
        canonicalSeriesUrl: String
    ): Long?

    @Query("SELECT MAX(cachedAtMillis) FROM cached_chapters WHERE manhwaId = :manhwaId")
    suspend fun getLatestChapterCacheTime(manhwaId: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedChapters(list: List<CachedChapterEntity>)

    @Query(
        """
        UPDATE cached_chapters
        SET accessState = :accessState,
            isLocked = :isLocked,
            coinPrice = :coinPrice,
            unlockAtMillis = :unlockAtMillis,
            lockReason = :lockReason
        WHERE manhwaId = :manhwaId
          AND chapterId = :chapterId
          AND (:sourceId = '' OR sourceId = :sourceId)
        """
    )
    suspend fun updateChapterAccessState(
        manhwaId: String,
        chapterId: String,
        sourceId: String = "",
        accessState: String,
        isLocked: Boolean,
        coinPrice: Int = 0,
        unlockAtMillis: Long = 0L,
        lockReason: String = ""
    )

    @Query(
        """
        DELETE FROM cached_chapters
        WHERE manhwaId = :manhwaId AND sourceId = :sourceId AND canonicalSeriesUrl = :canonicalSeriesUrl
        """
    )
    suspend fun deleteCachedChaptersForSource(
        manhwaId: String,
        sourceId: String,
        canonicalSeriesUrl: String
    )

    @Query("DELETE FROM cached_chapters WHERE manhwaId = :manhwaId")
    suspend fun deleteCachedChaptersForManhwa(manhwaId: String)

    @Query("DELETE FROM cached_chapters")
    suspend fun clearAllCachedChapters()

    @Query(
        """
        SELECT * FROM chapter_cache_meta
        WHERE manhwaId = :manhwaId AND sourceId = :sourceId AND canonicalSeriesUrl = :canonicalSeriesUrl
        LIMIT 1
        """
    )
    suspend fun getChapterCacheMeta(
        manhwaId: String,
        sourceId: String,
        canonicalSeriesUrl: String
    ): ChapterCacheMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapterCacheMeta(meta: ChapterCacheMetaEntity)

    @Query(
        """
        DELETE FROM chapter_cache_meta
        WHERE manhwaId = :manhwaId AND sourceId = :sourceId AND canonicalSeriesUrl = :canonicalSeriesUrl
        """
    )
    suspend fun deleteChapterCacheMetaForSource(
        manhwaId: String,
        sourceId: String,
        canonicalSeriesUrl: String
    )

    @Query("DELETE FROM chapter_cache_meta WHERE manhwaId = :manhwaId")
    suspend fun deleteChapterCacheMetaForManhwa(manhwaId: String)

    @Query("DELETE FROM chapter_cache_meta")
    suspend fun clearAllChapterCacheMeta()

    @Query(
        """
        SELECT * FROM cached_chapter_pages
        WHERE manhwaId = :manhwaId
          AND sourceId = :sourceId
          AND canonicalChapterUrl = :canonicalChapterUrl
          AND chapterId = :chapterId
        LIMIT 1
        """
    )
    suspend fun getCachedChapterPages(
        manhwaId: String,
        sourceId: String,
        canonicalChapterUrl: String,
        chapterId: String
    ): CachedChapterPagesEntity?

    @Query(
        """
        SELECT * FROM cached_chapter_pages
        WHERE manhwaId = :manhwaId AND chapterId = :chapterId
        ORDER BY cachedAtMillis DESC
        LIMIT 1
        """
    )
    suspend fun getLegacyCachedChapterPages(
        manhwaId: String,
        chapterId: String
    ): CachedChapterPagesEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedChapterPages(entry: CachedChapterPagesEntity)

    @Query(
        """
        DELETE FROM cached_chapter_pages
        WHERE manhwaId = :manhwaId
          AND sourceId = :sourceId
          AND canonicalChapterUrl = :canonicalChapterUrl
          AND chapterId = :chapterId
        """
    )
    suspend fun deleteCachedChapterPagesForSource(
        manhwaId: String,
        sourceId: String,
        canonicalChapterUrl: String,
        chapterId: String
    )

    @Query("DELETE FROM cached_chapter_pages WHERE manhwaId = :manhwaId")
    suspend fun deleteCachedChapterPagesForManhwa(manhwaId: String)

    @Query("DELETE FROM cached_chapter_pages")
    suspend fun clearAllCachedChapterPages()

    @Query(
        """
        DELETE FROM cached_chapter_pages
        WHERE rowid NOT IN (
            SELECT rowid FROM cached_chapter_pages ORDER BY cachedAtMillis DESC LIMIT :keepCount
        )
        """
    )
    suspend fun pruneOldCachedChapterPages(keepCount: Int = 80)
}

@Dao
interface GuestDao {
    @Query("SELECT * FROM guest_profile WHERE id = 'guest_local' LIMIT 1")
    fun observeProfile(): Flow<GuestProfileEntity?>

    @Query("SELECT * FROM guest_profile WHERE id = 'guest_local' LIMIT 1")
    suspend fun getProfile(): GuestProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: GuestProfileEntity)

    @Query("SELECT * FROM guest_sources ORDER BY name ASC, id ASC")
    fun observeSources(): Flow<List<GuestSourceEntity>>

    @Query("SELECT COUNT(*) FROM guest_sources")
    suspend fun countSources(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSource(source: GuestSourceEntity)

    @Query("DELETE FROM guest_sources WHERE id = :id")
    suspend fun deleteSource(id: String)

    @Query("SELECT * FROM guest_library ORDER BY updatedAt DESC")
    fun observeLibrary(): Flow<List<GuestManhwaEntity>>

    @Query("SELECT * FROM guest_library WHERE id = :id LIMIT 1")
    suspend fun getManhwa(id: String): GuestManhwaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertManhwa(item: GuestManhwaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertManhwaBatch(items: List<GuestManhwaEntity>)

    @Query("DELETE FROM guest_library WHERE id = :id")
    suspend fun deleteManhwa(id: String)

    @Query("DELETE FROM guest_library")
    suspend fun clearAllManhwa()

    @Query("SELECT * FROM guest_bookmarks ORDER BY updatedAt DESC")
    fun observeBookmarks(): Flow<List<GuestBookmarkEntity>>

    @Query("SELECT * FROM guest_bookmarks WHERE manhwaId = :manhwaId")
    suspend fun getBookmarksForManhwa(manhwaId: String): List<GuestBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bm: GuestBookmarkEntity)

    @Query(
        """
        UPDATE guest_bookmarks
        SET coverUrl = :coverUrl,
            coverRefererUrl = CASE WHEN TRIM(:coverRefererUrl) != '' THEN :coverRefererUrl ELSE coverRefererUrl END
        WHERE manhwaId = :manhwaId AND TRIM(coverUrl) = ''
        """
    )
    suspend fun backfillBookmarksCoverIfEmpty(
        manhwaId: String,
        coverUrl: String,
        coverRefererUrl: String
    ): Int

    @Query(
        """
        UPDATE guest_bookmarks
        SET coverUrl = :coverUrl,
            coverRefererUrl = CASE WHEN TRIM(:coverRefererUrl) != '' THEN :coverRefererUrl ELSE coverRefererUrl END
        WHERE manhwaId = :manhwaId
        """
    )
    suspend fun replaceBookmarksCover(
        manhwaId: String,
        coverUrl: String,
        coverRefererUrl: String
    ): Int

    @Query("DELETE FROM guest_bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: String)

    @Query("DELETE FROM guest_bookmarks")
    suspend fun clearAllBookmarks()

    @Query("SELECT * FROM guest_recommendations ORDER BY matchScore DESC")
    fun observeRecommendations(): Flow<List<GuestRecommendationEntity>>

    @Query("DELETE FROM guest_recommendations")
    suspend fun clearRecommendations()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecommendations(list: List<GuestRecommendationEntity>)
}

@Entity(tableName = "pending_page_checkpoints")
data class PendingPageCheckpointEntity(
    @PrimaryKey val pairKey: String,
    val sourceId: String,
    val genreKey: String,
    val requestedCursorJson: String,
    val nextCursorJson: String,
    val logicalPageIndex: Int,
    val pageFingerprint: String,
    val candidatesPayloadJson: String,
    val nextCandidateIndex: Int,
    val nextIsExhausted: Boolean,
    val createdAtMillis: Long
)

@Entity(tableName = "source_candidate_states")
data class SourceCandidateStateEntity(
    @PrimaryKey val candidateKey: String,
    val sourceId: String,
    val genreKey: String,
    val normalizedTitleKey: String,
    val state: String,
    val updatedAtMillis: Long
)

@Dao
interface WaveStagingDao {
    @Query("SELECT * FROM pending_page_checkpoints WHERE pairKey = :pairKey LIMIT 1")
    suspend fun getCheckpoint(pairKey: String): PendingPageCheckpointEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpoint(entity: PendingPageCheckpointEntity)

    @Query("UPDATE pending_page_checkpoints SET nextCandidateIndex = :nextIndex WHERE pairKey = :pairKey")
    suspend fun updateNextCandidateIndex(pairKey: String, nextIndex: Int)

    @Query("DELETE FROM pending_page_checkpoints WHERE pairKey = :pairKey")
    suspend fun deleteCheckpoint(pairKey: String)

    @Query("DELETE FROM pending_page_checkpoints")
    suspend fun clearAllCheckpoints()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCandidateStates(entities: List<SourceCandidateStateEntity>)

    @Query("SELECT * FROM source_candidate_states")
    suspend fun getAllCandidateStates(): List<SourceCandidateStateEntity>

    @Query(
        """
        DELETE FROM source_candidate_states
        WHERE sourceId = :sourceId
          AND state = 'REJECTED'
          AND (:allGenres = 1 OR genreKey = :genreKey)
        """
    )
    suspend fun deleteRejectedCandidateStates(
        sourceId: String,
        genreKey: String,
        allGenres: Int
    )

    @Transaction
    suspend fun commitCandidateStatesAndCheckpointIndex(
        entities: List<SourceCandidateStateEntity>,
        pairKey: String,
        nextIndex: Int
    ) {
        if (entities.isNotEmpty()) {
            upsertCandidateStates(entities)
        }
        updateNextCandidateIndex(pairKey, nextIndex)
    }
}

@Database(
    entities = [
        OfflineChapterEntity::class,
        LocalResumeEntity::class,
        GuestProfileEntity::class,
        GuestSourceEntity::class,
        GuestManhwaEntity::class,
        GuestBookmarkEntity::class,
        GuestRecommendationEntity::class,
        PendingUnlockChapterEntity::class,
        CachedChapterEntity::class,
        ChapterCacheMetaEntity::class,
        CachedChapterPagesEntity::class,
        PendingPageCheckpointEntity::class,
        SourceCandidateStateEntity::class
    ],
    version = 12,
    exportSchema = true
)
abstract class HalamanDatabase : RoomDatabase() {
    abstract fun offlineDao(): OfflineDao
    abstract fun guestDao(): GuestDao
    abstract fun waveStagingDao(): WaveStagingDao

    companion object {
        @Volatile
        private var INSTANCE: HalamanDatabase? = null

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE guest_library ADD COLUMN altTitlesCsv TEXT NOT NULL DEFAULT ''")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE guest_library ADD COLUMN readingStatus TEXT NOT NULL DEFAULT 'NONE'")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_unlock_chapters (
                        chapterKey TEXT NOT NULL PRIMARY KEY,
                        manhwaId TEXT NOT NULL,
                        chapterNumber REAL NOT NULL,
                        externalUrl TEXT NOT NULL,
                        sourceName TEXT NOT NULL,
                        unlockAtMillis INTEGER NOT NULL,
                        lastCheckedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cached_chapters (
                        chapterKey TEXT NOT NULL PRIMARY KEY,
                        manhwaId TEXT NOT NULL,
                        chapterId TEXT NOT NULL,
                        number REAL NOT NULL,
                        title TEXT NOT NULL,
                        sourceName TEXT NOT NULL,
                        externalUrl TEXT NOT NULL,
                        pageCount INTEGER NOT NULL,
                        languageCode TEXT NOT NULL,
                        publishedAtMillis INTEGER NOT NULL,
                        thumbnailUrl TEXT NOT NULL,
                        isLocked INTEGER NOT NULL,
                        coinPrice INTEGER NOT NULL,
                        unlockAtMillis INTEGER NOT NULL,
                        lockReason TEXT NOT NULL,
                        cachedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cached_chapters_manhwaId ON cached_chapters(manhwaId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cached_chapter_pages (
                        chapterKey TEXT NOT NULL PRIMARY KEY,
                        manhwaId TEXT NOT NULL,
                        chapterId TEXT NOT NULL,
                        pagesPayload TEXT NOT NULL,
                        cachedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cached_chapter_pages_manhwaId ON cached_chapter_pages(manhwaId)")
                db.execSQL(
                    """
                    UPDATE guest_profile
                    SET displayName = 'Pembaca LuciHub'
                    WHERE displayName IN ('Tamu LuciHub', 'Tamu Halaman', '')
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Rebuild cached_chapters with composite PK (manhwaId, sourceId, canonicalSeriesUrl, chapterId)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cached_chapters_new (
                        manhwaId TEXT NOT NULL,
                        sourceId TEXT NOT NULL,
                        canonicalSeriesUrl TEXT NOT NULL,
                        chapterId TEXT NOT NULL,
                        number REAL NOT NULL,
                        title TEXT NOT NULL,
                        sourceName TEXT NOT NULL,
                        externalUrl TEXT NOT NULL,
                        pageCount INTEGER NOT NULL,
                        languageCode TEXT NOT NULL,
                        publishedAtMillis INTEGER NOT NULL,
                        thumbnailUrl TEXT NOT NULL,
                        isLocked INTEGER NOT NULL,
                        coinPrice INTEGER NOT NULL,
                        unlockAtMillis INTEGER NOT NULL,
                        lockReason TEXT NOT NULL,
                        cachedAtMillis INTEGER NOT NULL,
                        PRIMARY KEY (manhwaId, sourceId, canonicalSeriesUrl, chapterId)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO cached_chapters_new (
                        manhwaId, sourceId, canonicalSeriesUrl, chapterId, number, title, sourceName,
                        externalUrl, pageCount, languageCode, publishedAtMillis, thumbnailUrl,
                        isLocked, coinPrice, unlockAtMillis, lockReason, cachedAtMillis
                    )
                    SELECT
                        manhwaId, '', '', chapterId, number, title, sourceName,
                        externalUrl, pageCount, languageCode, publishedAtMillis, thumbnailUrl,
                        isLocked, coinPrice, unlockAtMillis, lockReason, cachedAtMillis
                    FROM cached_chapters
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE cached_chapters")
                db.execSQL("ALTER TABLE cached_chapters_new RENAME TO cached_chapters")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cached_chapters_manhwaId ON cached_chapters(manhwaId)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_cached_chapters_manhwaId_sourceId_canonicalSeriesUrl " +
                        "ON cached_chapters(manhwaId, sourceId, canonicalSeriesUrl)"
                )

                // 2. Rebuild cached_chapter_pages with composite PK (manhwaId, sourceId, canonicalChapterUrl, chapterId)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cached_chapter_pages_new (
                        manhwaId TEXT NOT NULL,
                        sourceId TEXT NOT NULL,
                        canonicalChapterUrl TEXT NOT NULL,
                        chapterId TEXT NOT NULL,
                        pagesPayload TEXT NOT NULL,
                        cachedAtMillis INTEGER NOT NULL,
                        PRIMARY KEY (manhwaId, sourceId, canonicalChapterUrl, chapterId)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO cached_chapter_pages_new (
                        manhwaId, sourceId, canonicalChapterUrl, chapterId, pagesPayload, cachedAtMillis
                    )
                    SELECT
                        manhwaId, '', '', chapterId, pagesPayload, cachedAtMillis
                    FROM cached_chapter_pages
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE cached_chapter_pages")
                db.execSQL("ALTER TABLE cached_chapter_pages_new RENAME TO cached_chapter_pages")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cached_chapter_pages_manhwaId ON cached_chapter_pages(manhwaId)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_cached_chapter_pages_manhwaId_sourceId_canonicalChapterUrl_chapterId " +
                        "ON cached_chapter_pages(manhwaId, sourceId, canonicalChapterUrl, chapterId)"
                )

                // 3. Create chapter_cache_meta with composite PK (manhwaId, sourceId, canonicalSeriesUrl)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS chapter_cache_meta (
                        manhwaId TEXT NOT NULL,
                        sourceId TEXT NOT NULL,
                        canonicalSeriesUrl TEXT NOT NULL,
                        lastSuccessAtMillis INTEGER,
                        knownTotalChapters INTEGER,
                        isConfirmedComplete INTEGER NOT NULL,
                        lastFetchState TEXT NOT NULL,
                        needsWebViewFallback INTEGER NOT NULL,
                        lastRefreshFailed INTEGER NOT NULL,
                        PRIMARY KEY (manhwaId, sourceId, canonicalSeriesUrl)
                    )
                    """.trimIndent()
                )

                // 4. Add coverRefererUrl with safe empty default to ALL 5 persistent cover-storing tables
                db.execSQL("ALTER TABLE guest_library ADD COLUMN coverRefererUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE offline_chapters ADD COLUMN coverRefererUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE local_resume_positions ADD COLUMN coverRefererUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE guest_bookmarks ADD COLUMN coverRefererUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE guest_recommendations ADD COLUMN coverRefererUrl TEXT NOT NULL DEFAULT ''")
            }
        }

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chapter_cache_meta ADD COLUMN parserVersion INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_chapters ADD COLUMN accessState TEXT NOT NULL DEFAULT 'UNVERIFIED'")
                db.execSQL(
                    """
                    UPDATE cached_chapters
                    SET accessState = CASE
                        WHEN unlockAtMillis > (strftime('%s','now') * 1000) THEN 'UPCOMING'
                        WHEN coinPrice <= 0
                             AND (lower(externalUrl) LIKE 'http://%' OR lower(externalUrl) LIKE 'https://%')
                             AND lower(externalUrl) NOT LIKE '%mangadex.org%'
                             AND (
                                 lower(sourceName) LIKE '%mangadex%'
                                 OR lower(lockReason) LIKE '%eksternal%'
                                 OR lower(lockReason) LIKE '%official%'
                             )
                        THEN 'EXTERNAL'
                        WHEN coinPrice > 0
                             OR lower(lockReason) LIKE '%koin%'
                             OR lower(lockReason) LIKE '%coin%'
                             OR lower(lockReason) LIKE '%berbayar%'
                             OR lower(lockReason) LIKE '%premium%'
                             OR lower(lockReason) LIKE '%paywall%'
                             OR lower(lockReason) LIKE '%terkunci%'
                             OR lower(lockReason) LIKE '%locked%'
                             OR lower(lockReason) LIKE '%early%'
                             OR lower(lockReason) LIKE '%awal%'
                        THEN 'PAID'
                        WHEN isLocked = 0
                             AND coinPrice <= 0
                             AND (
                                 EXISTS (
                                     SELECT 1 FROM cached_chapter_pages p
                                     WHERE p.manhwaId = cached_chapters.manhwaId
                                       AND p.chapterId = cached_chapters.chapterId
                                       AND LENGTH(TRIM(p.pagesPayload)) > 2
                                 )
                                 OR EXISTS (
                                     SELECT 1 FROM offline_chapters o
                                     WHERE o.manhwaId = cached_chapters.manhwaId
                                       AND o.chapterId = cached_chapters.chapterId
                                       AND LENGTH(TRIM(o.pagesPayload)) > 2
                                 )
                             )
                        THEN 'FREE'
                        ELSE 'UNVERIFIED'
                    END
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_page_checkpoints (
                        pairKey TEXT NOT NULL PRIMARY KEY,
                        sourceId TEXT NOT NULL,
                        genreKey TEXT NOT NULL,
                        requestedCursorJson TEXT NOT NULL,
                        nextCursorJson TEXT NOT NULL,
                        logicalPageIndex INTEGER NOT NULL,
                        pageFingerprint TEXT NOT NULL,
                        candidatesPayloadJson TEXT NOT NULL,
                        nextCandidateIndex INTEGER NOT NULL,
                        nextIsExhausted INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS source_candidate_states (
                        candidateKey TEXT NOT NULL PRIMARY KEY,
                        sourceId TEXT NOT NULL,
                        genreKey TEXT NOT NULL,
                        normalizedTitleKey TEXT NOT NULL,
                        state TEXT NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Flushes committed SQLite WAL frames into the main database file so Auto Backup
         * and device-transfer snapshots include all committed transactions safely.
         */
        fun checkpointWalTruncate(db: HalamanDatabase) {
            runCatching {
                db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { c ->
                    while (c.moveToNext()) { /* drain checkpoint result row */ }
                }
            }
        }

        // Supported non-destructive upgrade path: v3 -> v12 (MIGRATION_3_4 .. MIGRATION_11_12).
        // Legacy v1/v2 schemas are absent from this repository snapshot; no speculative SQL is added.
        // Destructive migration fallback is intentionally disabled to protect user data.
        fun getInstance(context: Context): HalamanDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HalamanDatabase::class.java,
                    "halaman_offline.db"
                ).addMigrations(
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12
                )
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
