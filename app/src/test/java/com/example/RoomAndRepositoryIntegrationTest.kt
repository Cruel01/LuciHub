package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.GeminiAiService
import com.example.data.local.HalamanDatabase
import com.example.data.local.LocalResumeEntity
import com.example.data.local.OfflineChapterEntity
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.TitleMatchHelper
import com.example.data.network.MultiSourceFetcher
import com.example.data.preferences.ReaderPreferencesRepository
import com.example.data.repository.GuestLocalRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Integration & E2E Guest-Mode tests on Robolectric (SDK 36):
 * - Room v3 -> v4 non-destructive schema migration preserving existing rows
 * - GuestLocalRepository initialization (6 sources, only Luacomic enabled)
 * - Smart Search E2E -> save with altTitles -> instant 0 ms local search hit
 * - Duplicate detection across sources, favorites/bookmarks, offline chapters, resume & XP telemetry
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomAndRepositoryIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: HalamanDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `Room v3 to v4 migration preserves existing guest_library rows with empty altTitlesCsv`() {
        val dbName = "migration_test_${System.currentTimeMillis()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create a complete real v3 SQLite schema (all 7 tables) manually with one existing manhwa row
        val v3Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `offline_chapters` (
                                `chapterKey` TEXT NOT NULL, `manhwaId` TEXT NOT NULL, `manhwaTitle` TEXT NOT NULL,
                                `chapterId` TEXT NOT NULL, `chapterNumber` REAL NOT NULL, `chapterTitle` TEXT NOT NULL,
                                `sourceName` TEXT NOT NULL, `coverUrl` TEXT NOT NULL, `pagesPayload` TEXT NOT NULL,
                                `downloadedAt` INTEGER NOT NULL, PRIMARY KEY(`chapterKey`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `local_resume_positions` (
                                `manhwaId` TEXT NOT NULL, `chapterId` TEXT NOT NULL, `chapterNumber` REAL NOT NULL,
                                `chapterTitle` TEXT NOT NULL, `lastPageIndex` INTEGER NOT NULL, `totalPages` INTEGER NOT NULL,
                                `scrollOffset` INTEGER NOT NULL, `readingSeconds` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                                `manhwaTitle` TEXT NOT NULL, `coverUrl` TEXT NOT NULL, `completed` INTEGER NOT NULL,
                                `genresCsv` TEXT NOT NULL, PRIMARY KEY(`manhwaId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `guest_profile` (
                                `id` TEXT NOT NULL, `displayName` TEXT NOT NULL, `totalReadingSeconds` INTEGER NOT NULL,
                                `chaptersRead` INTEGER NOT NULL, `booksCompleted` INTEGER NOT NULL, `streakDays` INTEGER NOT NULL,
                                `xpPoints` INTEGER NOT NULL, `unlockedBadgesCsv` TEXT NOT NULL, `lastReadDate` TEXT NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `guest_sources` (
                                `id` TEXT NOT NULL, `name` TEXT NOT NULL, `baseUrl` TEXT NOT NULL,
                                `adapterType` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `lastSyncStatus` TEXT NOT NULL,
                                `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `guest_library` (
                                `id` TEXT NOT NULL, `title` TEXT NOT NULL, `normalizedKey` TEXT NOT NULL,
                                `synopsis` TEXT NOT NULL, `coverUrl` TEXT NOT NULL, `author` TEXT NOT NULL,
                                `status` TEXT NOT NULL, `rating` REAL NOT NULL, `totalChapters` INTEGER NOT NULL,
                                `rawTagsCsv` TEXT NOT NULL, `normalizedGenresCsv` TEXT NOT NULL,
                                `sourceNamesCsv` TEXT NOT NULL, `sourceUrlsCsv` TEXT NOT NULL,
                                `primarySourceId` TEXT NOT NULL, `externalId` TEXT NOT NULL,
                                `favorite` INTEGER NOT NULL, `manualEntry` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL, `lastUpdatedMillis` INTEGER NOT NULL,
                                `latestChapterLabel` TEXT NOT NULL, `recentChaptersSummary` TEXT NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `guest_bookmarks` (
                                `id` TEXT NOT NULL, `manhwaId` TEXT NOT NULL, `manhwaTitle` TEXT NOT NULL,
                                `coverUrl` TEXT NOT NULL, `bookmarkType` TEXT NOT NULL, `chapterId` TEXT NOT NULL,
                                `chapterNumber` REAL NOT NULL, `pageNumber` INTEGER NOT NULL, `note` TEXT NOT NULL,
                                `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `guest_recommendations` (
                                `id` TEXT NOT NULL, `manhwaId` TEXT NOT NULL, `title` TEXT NOT NULL,
                                `coverUrl` TEXT NOT NULL, `matchScore` INTEGER NOT NULL, `reason` TEXT NOT NULL,
                                `suggestedGenresCsv` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO guest_library VALUES (
                                'mh_legacy', 'Legacy Manhwa', 'legacy manhwa', 'Old synopsis', '', 'Author',
                                'ONGOING', 8.5, 25, 'Action', 'Action', 'Luacomic', 'https://luacomic.org',
                                'src_luacomic', '25', 1, 0, 1000, 1000, 'Ch. 25', ''
                            )
                            """.trimIndent()
                        )
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        v3Helper.writableDatabase.close()

        // Re-open with real production migration objects MIGRATION_3_4 + MIGRATION_4_5 + MIGRATION_5_6
        val migratedDb = Room.databaseBuilder(context, HalamanDatabase::class.java, dbName)
            .addMigrations(
                HalamanDatabase.MIGRATION_3_4,
                HalamanDatabase.MIGRATION_4_5,
                HalamanDatabase.MIGRATION_5_6,
                HalamanDatabase.MIGRATION_6_7,
                HalamanDatabase.MIGRATION_7_8,
                HalamanDatabase.MIGRATION_8_9,
                HalamanDatabase.MIGRATION_9_10,
                HalamanDatabase.MIGRATION_10_11
            )
            .allowMainThreadQueries()
            .build()

        val cursor = migratedDb.openHelper.readableDatabase.query(
            "SELECT id, title, favorite, altTitlesCsv, readingStatus FROM guest_library WHERE id = 'mh_legacy'"
        )
        assertTrue(cursor.moveToFirst())
        assertEquals("mh_legacy", cursor.getString(0))
        assertEquals("Legacy Manhwa", cursor.getString(1))
        assertEquals(1, cursor.getInt(2))
        assertEquals("", cursor.getString(3))
        assertEquals("NONE", cursor.getString(4))
        cursor.close()
        migratedDb.close()
        dbFile.delete()
    }

    @Test
    fun `E2E Guest flow - init 6 sources, smart search alias, save, local match, bookmark, offline, telemetry`() = runTest {
        val mockJson = """
            {
              "data": [
                {
                  "id": 999,
                  "title": "Say Ah, The Golden Spoon Is Entering",
                  "series_type": "Comic",
                  "status": "Ongoing",
                  "thumbnail": "https://cdn.valirscans.org/spoon.jpg",
                  "description": "Translated title test.",
                  "series_slug": "say-ah-golden-spoon",
                  "tags": [{"name": "Fantasy"}, {"name": "Comedy"}],
                  "total_chapters": 52
                }
              ]
            }
        """.trimIndent()

        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            val body = if (url.contains("valirscans.org") && url.contains("golden", true) && !url.contains("here", true)) {
                mockJson
            } else {
                """{"data": []}"""
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }).build()

        val repo = GuestLocalRepository(
            guestDao = db.guestDao(),
            offlineDao = db.offlineDao(),
            fetcher = MultiSourceFetcher(client),
            aiService = GeminiAiService() // Falls back cleanly to local core phrases when Firebase isn't initialized in JVM
        )

        // 1. Initialize guest profile & 6 default sources (only Luacomic ON)
        assertTrue(repo.ensureInitialized().isSuccess)
        val sources = repo.observeSources().first()
        assertEquals(6, sources.size)
        assertEquals(listOf("src_luacomic"), sources.filter { it.enabled }.map { it.id })

        // 2. Smart search across ALL 6 sources (including OFF Valirscan) with robust retry for test scheduling stability
        var outcome = com.example.data.model.SmartSearchOutcome(emptyList(), emptyList())
        for (attempt in 1..3) {
            outcome = repo.searchAcrossAllDefaultSources(sources, "here come the golden spoon", "id")
            if (outcome.groups.isNotEmpty()) break
            kotlinx.coroutines.delay(100L * attempt)
        }
        assertTrue("Expected Valirscan match, got empty groups; statuses=${outcome.statuses}", outcome.groups.isNotEmpty())
        val topGroup = outcome.groups.first()
        assertEquals("Say Ah, The Golden Spoon Is Entering", topGroup.displayTitle)
        assertTrue("Expected match label", topGroup.matchLabel.isNotBlank())
        assertTrue("Expected expanded variants shown", outcome.expandedVariants.isNotEmpty())

        // 3. Save candidate and verify altTitles stored for instant 0 ms local search
        val savedId = repo.saveSingleSmartMatch(topGroup.candidates.first()).getOrThrow()
        val library = repo.observeLibrary().first()
        assertEquals(1, library.size)
        val savedItem = library.first { it.id == savedId }
        assertTrue(
            "Local smart query must match saved item instantly",
            TitleMatchHelper.matchesLocalSmartQuery(
                query = "here come the golden spoon",
                title = savedItem.title,
                altTitles = savedItem.altTitles,
                author = savedItem.author,
                synopsis = savedItem.synopsis
            )
        )

        // 4. Toggle favorite adds TITLE bookmark; reading shelf status updates cleanly; page bookmark adds PAGE entry
        assertTrue(repo.toggleFavorite(savedItem).isSuccess)
        assertTrue(repo.updateReadingStatus(savedItem, ReadingShelfStatus.READING).isSuccess)
        assertEquals(ReadingShelfStatus.READING, repo.observeLibrary().first().first { it.id == savedId }.readingShelfStatus())
        assertTrue(repo.addPageBookmark(savedItem, "ch_1", 1.0, 4, "Panel keren!").isSuccess)
        val bookmarks = repo.observeBookmarks().first()
        assertEquals(2, bookmarks.size)

        // 5. Save offline chapter & resume position
        db.offlineDao().insertChapter(
            OfflineChapterEntity(
                chapterKey = "${savedId}_ch_1",
                manhwaId = savedId,
                manhwaTitle = savedItem.title,
                chapterId = "ch_1",
                chapterNumber = 1.0,
                chapterTitle = "Bab 1",
                sourceName = "Valirscan",
                coverUrl = "",
                pagesPayload = "Halaman 1"
            )
        )
        db.offlineDao().upsertResumePosition(
            LocalResumeEntity(
                manhwaId = savedId,
                chapterId = "ch_1",
                chapterNumber = 1.0,
                chapterTitle = "Bab 1",
                lastPageIndex = 3,
                totalPages = 10,
                scrollOffset = 150,
                readingSeconds = 900L,
                manhwaTitle = savedItem.title
            )
        )
        assertNotNull(db.offlineDao().getResumePosition(savedId))
        assertEquals(1, db.offlineDao().observeOfflineCount().first())

        // 6. Telemetry increments XP, chapters, streak & unlocks badges
        repo.updateTelemetry(
            deltaSeconds = 900L,
            chaptersIncrement = 1L,
            bookmarkCount = bookmarks.size,
            activeSourceCount = 2,
            offlineCount = 1
        )
        val profile = repo.observeProfile().first()!!
        assertEquals(1L, profile.chaptersRead)
        assertEquals(900L, profile.totalReadingSeconds)
        assertTrue(profile.xpPoints > 0L)
        assertTrue(profile.unlockedBadges.contains("first_chapter"))
        assertTrue(profile.unlockedBadges.contains("multi_source"))
        assertTrue(profile.unlockedBadges.contains("offline_ready"))
    }

    @Test
    fun `E2E Wave Sync - advances DataStore page cursor and distinguishes newlyAdded vs updated`() = runTest {
        fun pagePayload(startId: Int, count: Int): String {
            val items = (0 until count).joinToString(",") { offset ->
                val id = startId + offset
                """{"id": $id, "title": "Wave Series $id", "series_type": "Comic", "thumbnail": "https://media.luacomic.org/uploads/wave-$id.jpg", "series_slug": "wave-series-$id", "tags": [{"name": "Action"}], "total_chapters": 15}"""
            }
            return """{"data": [$items]}"""
        }

        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            val page = Regex("""page=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            val body = if (url.contains("api.luacomic.org/query")) {
                when (page) {
                    1 -> pagePayload(1, 30)
                    2 -> pagePayload(31, 30)
                    3 -> pagePayload(61, 10)
                    else -> pagePayload(999, 0)
                }
            } else {
                """{"data": []}"""
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }).build()

        val paginationStore = com.example.data.repository.InMemoryWavePaginationStore()
        val repo = GuestLocalRepository(
            guestDao = db.guestDao(),
            offlineDao = db.offlineDao(),
            fetcher = MultiSourceFetcher(client),
            aiService = GeminiAiService(),
            paginationStore = paginationStore
        )
        assertTrue(repo.ensureInitialized().isSuccess)
        val sources = repo.observeSources().first()
        val luaSource = sources.first { it.id == "src_luacomic" }

        // Wave 1 (page 1: 30 items -> quota 30 reached, advances cursor to page 2)
        val (sum1, dup1) = repo.syncSourcesAndMerge(
            sources = sources,
            existingLibrary = emptyList(),
            query = "",
            pageBySourceId = mapOf("src_luacomic" to 1),
            validateReadableChapters = false
        )
        assertTrue(dup1.isEmpty())
        assertEquals(30, sum1.newlyAddedCount)
        assertEquals(0, sum1.updatedCount)
        assertTrue(sum1.reachedEndSources.isEmpty())

        val stateAfterWave1 = paginationStore.readPairCursorState(luaSource, "")
        assertEquals(com.example.data.model.FetchCursor.PageNumber(2), stateAfterWave1.cursor)

        // Wave 2 (resumes at page 2: 30 new items -> quota 30 reached, advances cursor to page 3)
        val existingAfterWave1 = repo.observeLibrary().first()
        assertEquals(30, existingAfterWave1.size)
        val (sum2, dup2) = repo.syncSourcesAndMerge(
            sources = sources,
            existingLibrary = existingAfterWave1,
            query = "",
            validateReadableChapters = false
        )
        assertTrue(dup2.isEmpty())
        assertEquals(30, sum2.newlyAddedCount)
        assertEquals(0, sum2.updatedCount)
        assertTrue(sum2.reachedEndSources.isEmpty())
        assertEquals(60, repo.observeLibrary().first().size)

        // Wave 3 (resumes at page 3: 10 remaining items -> exhausted at 70 total)
        val existingAfterWave2 = repo.observeLibrary().first()
        val (sum3, dup3) = repo.syncSourcesAndMerge(
            sources = sources,
            existingLibrary = existingAfterWave2,
            query = "",
            validateReadableChapters = false
        )
        assertTrue(dup3.isEmpty())
        assertEquals(10, sum3.newlyAddedCount)
        assertEquals(0, sum3.updatedCount)
        assertTrue(sum3.reachedEndSources.contains("Luacomic"))
        assertEquals(70, repo.observeLibrary().first().size)

        // Exhausted source never silently resets cursor to page 1
        val stateAfterWave3 = paginationStore.readPairCursorState(luaSource, "")
        assertEquals(com.example.data.model.SourceCursorStorageState.EXHAUSTED, stateAfterWave3.storageState)
        assertNotEquals(com.example.data.model.FetchCursor.PageNumber(1), stateAfterWave3.cursor)

        // Validation enabled on a fresh reset store: titles without readable chapter panels are skipped
        val valStore = com.example.data.repository.InMemoryWavePaginationStore()
        val valRepo = GuestLocalRepository(
            guestDao = db.guestDao(),
            offlineDao = db.offlineDao(),
            fetcher = MultiSourceFetcher(client),
            aiService = GeminiAiService(),
            paginationStore = valStore
        )
        val (sumValidated, _) = valRepo.syncSourcesAndMerge(
            sources = sources,
            existingLibrary = emptyList(),
            query = "",
            pageBySourceId = mapOf("src_luacomic" to 3),
            validateReadableChapters = true
        )
        assertEquals(0, sumValidated.newlyAddedCount)
        assertEquals(10, sumValidated.skippedEmptyCount)
    }
}
