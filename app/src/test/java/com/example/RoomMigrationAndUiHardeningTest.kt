package com.example

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.local.HalamanDatabase
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.SourceFetchState
import com.example.data.model.UserProfile
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.HalamanRepository
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.DetailChapterStatusState
import com.example.viewmodel.HalamanUiState
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp")
class RoomMigrationAndUiHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun readColumnsAndPk(db: SupportSQLiteDatabase, table: String): Pair<Set<String>, List<String>> {
        val cols = linkedSetOf<String>()
        val pkCols = mutableListOf<Pair<Int, String>>()
        db.query("PRAGMA table_info($table)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            val pkIdx = cursor.getColumnIndexOrThrow("pk")
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx)
                val pkPos = cursor.getInt(pkIdx)
                cols.add(name)
                if (pkPos > 0) pkCols.add(pkPos to name)
            }
        }
        return cols to pkCols.sortedBy { it.first }.map { it.second }
    }

    @Test
    fun `migration 7 to 8 rebuilds composite keys creates cache meta and adds coverRefererUrl`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null) // in-memory SQLite
                .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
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
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS guest_library (
                                id TEXT NOT NULL PRIMARY KEY,
                                title TEXT NOT NULL,
                                normalizedKey TEXT NOT NULL,
                                synopsis TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                author TEXT NOT NULL,
                                status TEXT NOT NULL,
                                rating REAL NOT NULL,
                                totalChapters INTEGER NOT NULL,
                                rawTagsCsv TEXT NOT NULL,
                                normalizedGenresCsv TEXT NOT NULL,
                                sourceNamesCsv TEXT NOT NULL,
                                sourceUrlsCsv TEXT NOT NULL,
                                primarySourceId TEXT NOT NULL,
                                externalId TEXT NOT NULL,
                                favorite INTEGER NOT NULL,
                                manualEntry INTEGER NOT NULL,
                                updatedAt INTEGER NOT NULL,
                                lastUpdatedMillis INTEGER NOT NULL,
                                latestChapterLabel TEXT NOT NULL,
                                recentChaptersSummary TEXT NOT NULL,
                                altTitlesCsv TEXT NOT NULL,
                                readingStatus TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS offline_chapters (
                                chapterKey TEXT NOT NULL PRIMARY KEY,
                                manhwaId TEXT NOT NULL,
                                manhwaTitle TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                chapterNumber REAL NOT NULL,
                                chapterTitle TEXT NOT NULL,
                                sourceName TEXT NOT NULL,
                                pagesPayload TEXT NOT NULL,
                                pageCount INTEGER NOT NULL,
                                downloadedAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS local_resume_positions (
                                manhwaId TEXT NOT NULL PRIMARY KEY,
                                manhwaTitle TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                chapterNumber REAL NOT NULL,
                                chapterTitle TEXT NOT NULL,
                                lastPageIndex INTEGER NOT NULL,
                                totalPages INTEGER NOT NULL,
                                readingSeconds INTEGER NOT NULL,
                                percentComplete REAL NOT NULL,
                                scrollOffsetPx INTEGER NOT NULL,
                                updatedAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS guest_bookmarks (
                                id TEXT NOT NULL PRIMARY KEY,
                                manhwaId TEXT NOT NULL,
                                manhwaTitle TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                bookmarkType TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                chapterNumber REAL NOT NULL,
                                pageNumber INTEGER NOT NULL,
                                note TEXT NOT NULL,
                                updatedAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS guest_recommendations (
                                id TEXT NOT NULL PRIMARY KEY,
                                manhwaId TEXT NOT NULL,
                                title TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                matchScore REAL NOT NULL,
                                reason TEXT NOT NULL,
                                suggestedGenresCsv TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val db = helper.writableDatabase
        try {
            db.execSQL(
                """
                INSERT INTO cached_chapters VALUES (
                    'm1__ch1', 'm1', 'ch1', 1.0, 'Chapter 1', 'Valirscan',
                    'https://valirscans.org/series/comic/test/chapter/1', 10, 'en', 1000, '', 0, 0, 0, '', 5000
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO guest_library VALUES (
                    'm1', 'Test Series', 'test series', '', 'https://media.valirscans.org/c.webp',
                    '', 'ONGOING', 0.0, 1, '', '', 'Valirscan', 'https://valirscans.org/series/comic/test',
                    'src_valirscan', 'test', 0, 0, 1000, 1000, '', '', '', 'NONE'
                )
                """.trimIndent()
            )

            HalamanDatabase.MIGRATION_7_8.migrate(db)

            val (chapCols, chapPk) = readColumnsAndPk(db, "cached_chapters")
            assertTrue("sourceId" in chapCols && "canonicalSeriesUrl" in chapCols)
            assertEquals(listOf("manhwaId", "sourceId", "canonicalSeriesUrl", "chapterId"), chapPk)

            val (pagesCols, pagesPk) = readColumnsAndPk(db, "cached_chapter_pages")
            assertTrue("sourceId" in pagesCols && "canonicalChapterUrl" in pagesCols)
            assertEquals(listOf("manhwaId", "sourceId", "canonicalChapterUrl", "chapterId"), pagesPk)

            val (metaCols, metaPk) = readColumnsAndPk(db, "chapter_cache_meta")
            assertTrue("lastSuccessAtMillis" in metaCols && "knownTotalChapters" in metaCols)
            assertEquals(listOf("manhwaId", "sourceId", "canonicalSeriesUrl"), metaPk)

            listOf(
                "guest_library",
                "offline_chapters",
                "local_resume_positions",
                "guest_bookmarks",
                "guest_recommendations"
            ).forEach { table ->
                val (cols, _) = readColumnsAndPk(db, table)
                assertTrue("Expected coverRefererUrl in $table", "coverRefererUrl" in cols)
            }

            db.query("SELECT coverRefererUrl FROM guest_library WHERE id = 'm1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("", c.getString(0))
            }
            db.query("SELECT chapterId FROM cached_chapters WHERE manhwaId = 'm1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ch1", c.getString(0))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `chapter cache guard preserves healthy cache on failed or partial refresh without bumping lastSuccessAtMillis`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val mode = AtomicInteger(0) // 0=healthy 5ch, 1=500 fail, 2=partial 1ch of 20
            val interceptor = Interceptor { chain ->
                val body = when (mode.get()) {
                    0 -> """
                        {
                          "chapters": [
                            {"id": 1, "number": 1, "slug": "1", "title": "Chapter 1"},
                            {"id": 2, "number": 2, "slug": "2", "title": "Chapter 2"},
                            {"id": 3, "number": 3, "slug": "3", "title": "Chapter 3"},
                            {"id": 4, "number": 4, "slug": "4", "title": "Chapter 4"},
                            {"id": 5, "number": 5, "slug": "5", "title": "Chapter 5"}
                          ]
                        }
                    """.trimIndent()
                    2 -> """
                        {
                          "totalChapters": 20,
                          "chapters": [
                            {"id": 1, "number": 1, "slug": "1", "title": "Chapter 1"}
                          ]
                        }
                    """.trimIndent()
                    else -> "Server Error"
                }
                val code = if (mode.get() == 1) 500 else 200
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "ERR")
                    .header("Content-Type", if (code == 200) "application/json" else "text/html")
                    .body(body.toResponseBody((if (code == 200) "application/json" else "text/html").toMediaType()))
                    .build()
            }
            val fetcher = MultiSourceFetcher(client = OkHttpClient.Builder().addInterceptor(interceptor).build())
            val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
            val manhwa = ManhwaItem(
                id = "m_valir_1",
                title = "Our Guild's Idol",
                primarySourceId = "src_valirscan",
                sourceNames = listOf("Valirscan"),
                sourceUrls = listOf("https://valirscans.org/series/comic/our-guilds-idol"),
                totalChapters = 5
            )

            // 1. Healthy load caches 5 chapters and records non-null lastSuccessAtMillis
            mode.set(0)
            val firstOutcome = repo.loadChaptersForManhwaDetailed(manhwa, forceRefresh = true)
            assertEquals(SourceFetchState.SUCCESS, firstOutcome.fetchState)
            assertEquals(5, firstOutcome.chapters.size)
            val canonicalSeriesUrl = "https://valirscans.org/series/comic/our-guilds-idol"
            val firstMeta = db.offlineDao().getChapterCacheMeta(manhwa.id, "src_valirscan", canonicalSeriesUrl)
            assertNotNull(firstMeta?.lastSuccessAtMillis)
            val firstSuccessAt = firstMeta!!.lastSuccessAtMillis!!

            // 2. Failed refresh (HTTP 500) preserves 5 cached chapters & leaves lastSuccessAtMillis unchanged
            mode.set(1)
            val failedOutcome = repo.loadChaptersForManhwaDetailed(manhwa, forceRefresh = true)
            assertEquals(SourceFetchState.FAILED, failedOutcome.fetchState)
            assertEquals(5, failedOutcome.chapters.size)
            val failedMeta = db.offlineDao().getChapterCacheMeta(manhwa.id, "src_valirscan", canonicalSeriesUrl)
            assertEquals(firstSuccessAt, failedMeta?.lastSuccessAtMillis)
            assertTrue(failedMeta?.lastRefreshFailed == true)

            // 3. Partial refresh (1 chapter when total=20) preserves richer 5-chapter cache
            mode.set(2)
            val partialOutcome = repo.loadChaptersForManhwaDetailed(manhwa, forceRefresh = true)
            assertEquals(SourceFetchState.PARTIAL, partialOutcome.fetchState)
            assertEquals(5, partialOutcome.chapters.size)
            val partialMeta = db.offlineDao().getChapterCacheMeta(manhwa.id, "src_valirscan", canonicalSeriesUrl)
            assertEquals(firstSuccessAt, partialMeta?.lastSuccessAtMillis)
        } finally {
            db.close()
        }
    }

    @Test
    fun `explorer screen hides source status panel and Hasil Lainnya while showing direct matches only`() {
        val directGroup = SmartSearchGroup(
            normalizedKey = "our guilds idol",
            displayTitle = "Our Guild's Idol",
            coverUrl = "",
            genres = listOf("Romance"),
            matchScore = 0.96,
            matchKind = MatchKind.EXACT,
            matchLabel = "Cocok Persis",
            matchTier = MatchTier.DIRECT,
            candidates = listOf(
                SmartSearchCandidate(
                    candidateId = "c1",
                    title = "Our Guild's Idol",
                    normalizedKey = "our guilds idol",
                    synopsis = "",
                    coverUrl = "",
                    author = "",
                    status = ManhwaStatus.ONGOING,
                    rating = 0.0,
                    totalChapters = 58,
                    rawTags = listOf("Romance"),
                    sourceId = "src_valirscan",
                    sourceName = "Valirscan",
                    sourceUrl = "https://valirscans.org/series/comic/our-guilds-idol",
                    externalId = "our-guilds-idol"
                )
            )
        )
        val otherGroup = SmartSearchGroup(
            normalizedKey = "academy heirloom",
            displayTitle = "Unrelated Academy Chronicles",
            coverUrl = "",
            genres = listOf("Fantasy"),
            matchScore = 0.18,
            matchKind = MatchKind.FUZZY,
            matchLabel = "Hasil Sumber",
            matchTier = MatchTier.OTHER_SOURCE,
            candidates = listOf(
                SmartSearchCandidate(
                    candidateId = "c2",
                    title = "Unrelated Academy Chronicles",
                    normalizedKey = "academy heirloom",
                    synopsis = "",
                    coverUrl = "",
                    author = "",
                    status = ManhwaStatus.ONGOING,
                    rating = 0.0,
                    totalChapters = 12,
                    rawTags = listOf("Fantasy"),
                    sourceId = "src_luacomic",
                    sourceName = "Luacomic",
                    sourceUrl = "https://luacomic.org/series/academy",
                    externalId = "academy",
                    matchTier = MatchTier.OTHER_SOURCE
                )
            )
        )

        val uiState = HalamanUiState(
            searchQuery = "Our Guild's Idol",
            smartSearchQuery = "Our Guild's Idol",
            smartSearchHasSearched = true,
            smartSearchResults = listOf(directGroup, otherGroup)
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                HalamanTheme(darkTheme = false) {
                    ExplorerScreen(
                        state = uiState,
                        showSourcesSheet = false,
                        onOpenSourcesSheet = {},
                        onDismissSourcesSheet = {},
                        onSearchChange = {},
                        onToggleSourceFilter = {},
                        onToggleGenreFilter = {},
                        onClearFilters = {},
                        onSyncSelected = { _, _ -> },
                        onTriggerSmartSearch = {},
                        onSaveSmartCandidate = {},
                        onNormalizeGenresAi = {},
                        onOpenDuplicateReview = {},
                        onToggleLanguage = {},
                        onRestoreDefaultSources = {},
                        onOpenDetail = {},
                        onToggleFavorite = {},
                        onSaveManhwa = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                        onDeleteManhwa = {},
                        onToggleSourceEnabled = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("smart_search_status_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("smart_section_other").assertDoesNotExist()
        composeRule.onNodeWithText("Hasil Lainnya (1)").assertDoesNotExist()
        composeRule.onNodeWithTag("smart_section_direct").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Cocok Persis", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `profile screen renders reading stats and badges without leaderboard`() {
        val uiState = HalamanUiState(
            profile = UserProfile(
                userId = "guest",
                displayName = "Pembaca LuciHub",
                chaptersRead = 42,
                totalReadingSeconds = 3600,
                streakDays = 7,
                xpPoints = 420,
                unlockedBadges = listOf("first_read")
            ),
            isGuest = true
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                HalamanTheme(darkTheme = false) {
                    ProfileScreen(
                        state = uiState,
                        currentUid = "guest",
                        onOpenSettings = {},
                        isGuest = true
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Lencana pencapaian").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Papan peringkat").assertDoesNotExist()
    }

    @Test
    fun `detail screen displays partial warning and webview fallback banner with 48dp buttons`() {
        var reloadClicks = 0
        val manhwa = ManhwaItem(
            id = "m_v1",
            title = "Our Guild's Idol",
            sourceNames = listOf("Valirscan"),
            sourceUrls = listOf("https://valirscans.org/series/comic/our-guilds-idol")
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                HalamanTheme(darkTheme = false) {
                    DetailScreen(
                        manhwa = manhwa,
                        chapters = emptyList(),
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {},
                        onReloadDetail = { reloadClicks++ },
                        chapterStatus = DetailChapterStatusState(
                            fetchState = SourceFetchState.FAILED,
                            failureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE,
                            needsWebViewFallback = true,
                            errorMessage = "cf-mitigated: challenge"
                        )
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_lazy_list").performScrollToNode(hasTestTag("detail_chapter_status_banner"))
        composeRule.onNodeWithTag("detail_lazy_list").performTouchInput {
            swipeUp(startY = bottom * 0.65f, endY = bottom * 0.30f)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_chapter_status_banner").assertIsDisplayed()
        val retryBtn = composeRule.onNodeWithTag("detail_banner_retry_button")
        retryBtn.assertHeightIsAtLeast(48.dp)
        retryBtn.performClick()
        composeRule.waitForIdle()
        assertEquals(1, reloadClicks)

        val webViewBtn = composeRule.onNodeWithTag("detail_banner_webview_button")
        webViewBtn.assertIsDisplayed()
        webViewBtn.assertHeightIsAtLeast(48.dp)
    }
}
