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
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "offline_chapters")
data class OfflineChapterEntity(
    @PrimaryKey val chapterKey: String, // "${manhwaId}__${chapterId}"
    val manhwaId: String,
    val manhwaTitle: String,
    val chapterId: String,
    val chapterNumber: Double,
    val chapterTitle: String,
    val sourceName: String,
    val coverUrl: String,
    val pagesPayload: String, // Newline/delimiter-serialized page URLs or text paragraphs
    val downloadedAt: Long = System.currentTimeMillis()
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
    val updatedAt: Long = System.currentTimeMillis()
)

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

    @Query("SELECT COUNT(*) FROM offline_chapters")
    fun observeOfflineCount(): Flow<Int>

    @Query("SELECT * FROM local_resume_positions WHERE manhwaId = :manhwaId LIMIT 1")
    suspend fun getResumePosition(manhwaId: String): LocalResumeEntity?

    @Query("SELECT * FROM local_resume_positions ORDER BY updatedAt DESC")
    fun observeAllResumePositions(): Flow<List<LocalResumeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResumePosition(pos: LocalResumeEntity)
}

@Database(
    entities = [OfflineChapterEntity::class, LocalResumeEntity::class],
    version = 1,
    exportSchema = false
)
abstract class HalamanDatabase : RoomDatabase() {
    abstract fun offlineDao(): OfflineDao

    companion object {
        @Volatile
        private var INSTANCE: HalamanDatabase? = null

        fun getInstance(context: Context): HalamanDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HalamanDatabase::class.java,
                    "halaman_offline.db"
                ).fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
