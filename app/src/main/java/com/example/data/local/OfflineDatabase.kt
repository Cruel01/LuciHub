package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.AdapterType
import com.example.data.model.AiRecommendation
import com.example.data.model.BookmarkEntry
import com.example.data.model.BookmarkType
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
    val downloadedAt: Long = System.currentTimeMillis()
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
    val genresCsv: String = ""
) {
    fun toDomain(): ReadingProgress {
        val safeTotal = totalPages.coerceAtLeast(1)
        val pct = (((lastPageIndex + 1).toDouble() / safeTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        return ReadingProgress(
            id = manhwaId,
            manhwaId = manhwaId,
            manhwaTitle = manhwaTitle.ifBlank { chapterTitle },
            coverUrl = coverUrl,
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
    val displayName: String = "Tamu Halaman",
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
    val readingStatus: String = ReadingShelfStatus.NONE.name
) {
    fun toDomain(): ManhwaItem = ManhwaItem(
        id = id,
        title = title,
        normalizedKey = normalizedKey,
        synopsis = synopsis,
        coverUrl = coverUrl,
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
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDomain(): BookmarkEntry = BookmarkEntry(
        id = id,
        manhwaId = manhwaId,
        manhwaTitle = manhwaTitle,
        coverUrl = coverUrl,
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
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDomain(): AiRecommendation = AiRecommendation(
        id = id,
        manhwaId = manhwaId,
        title = title,
        coverUrl = coverUrl,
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

    @Query("DELETE FROM guest_library WHERE id = :id")
    suspend fun deleteManhwa(id: String)

    @Query("DELETE FROM guest_library")
    suspend fun clearAllManhwa()

    @Query("SELECT * FROM guest_bookmarks ORDER BY updatedAt DESC")
    fun observeBookmarks(): Flow<List<GuestBookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bm: GuestBookmarkEntity)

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

@Database(
    entities = [
        OfflineChapterEntity::class,
        LocalResumeEntity::class,
        GuestProfileEntity::class,
        GuestSourceEntity::class,
        GuestManhwaEntity::class,
        GuestBookmarkEntity::class,
        GuestRecommendationEntity::class,
        PendingUnlockChapterEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class HalamanDatabase : RoomDatabase() {
    abstract fun offlineDao(): OfflineDao
    abstract fun guestDao(): GuestDao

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

        fun getInstance(context: Context): HalamanDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HalamanDatabase::class.java,
                    "halaman_offline.db"
                ).addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
