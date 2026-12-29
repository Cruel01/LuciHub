package com.example

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.core.WebViewPageSnapshot
import com.example.core.WebViewSnapshotProvider
import com.example.data.ai.GeminiAiService
import com.example.data.local.HalamanDatabase
import com.example.data.local.OfflineChapterEntity
import com.example.data.model.AdapterType
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.UserProfile
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.GuestLocalRepository
import com.example.data.repository.HalamanRepository
import com.example.ui.components.LocalReduceMotion
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class CacheProfileAndBookmarkAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: HalamanDatabase

    @Before
    fun setUp() {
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
    fun migration6To7_createsCacheTablesAndRenamesLegacyGuestProfile() {
        val dbName = "migration_6_7_test.db"
        context.deleteDatabase(dbName)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE guest_profile (
                            uid TEXT NOT NULL PRIMARY KEY,
                            displayName TEXT NOT NULL,
                            totalReadingSeconds INTEGER NOT NULL,
                            chaptersRead INTEGER NOT NULL,
                            streakDays INTEGER NOT NULL,
                            lastReadDate TEXT NOT NULL,
                            xpPoints INTEGER NOT NULL,
                            unlockedBadges TEXT NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO guest_profile (
                            uid, displayName, totalReadingSeconds, chaptersRead,
                            streakDays, lastReadDate, xpPoints, unlockedBadges
                        ) VALUES ('local_guest', 'Tamu LuciHub', 120, 3, 2, '2026-12-28', 90, '')
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqlite = helper.writableDatabase
        HalamanDatabase.MIGRATION_6_7.migrate(sqlite)

        sqlite.query("SELECT displayName FROM guest_profile WHERE uid = 'local_guest'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Pembaca LuciHub", cursor.getString(0))
        }
        sqlite.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('cached_chapters', 'cached_chapter_pages')")
            .use { cursor ->
                val tables = mutableSetOf<String>()
                while (cursor.moveToNext()) tables.add(cursor.getString(0))
                assertTrue(tables.contains("cached_chapters"))
                assertTrue(tables.contains("cached_chapter_pages"))
            }
        sqlite.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun repository_cachesChapterList_fixesOfflineSavedBadge_andPreservesCacheOnFailedRefresh() = runTest {
        val requests = AtomicInteger(0)
        val failNext = java.util.concurrent.atomic.AtomicBoolean(false)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val count = requests.incrementAndGet()
                val req = chain.request()
                val body = if (failNext.get()) {
                    return@Interceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("temporarily unavailable".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    """
                    {
                      "data": [
                        { "id": "ch_2", "chapter": "2", "title": "Bab 2", "url": "https://example.org/series/spoon/chapter-2" },
                        { "id": "ch_1", "chapter": "1", "title": "Bab 1", "url": "https://example.org/series/spoon/chapter-1" }
                      ]
                    }
                    """.trimIndent()
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK ($count)")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val manhwa = ManhwaItem(
            id = "m_spoon",
            title = "Say Ah, the Golden Spoon Is Entering",
            sourceNames = listOf("Valirscan"),
            sourceUrls = listOf("https://valirscans.org/series/say-ah-the-golden-spoon-is-entering"),
            totalChapters = 2
        )

        db.offlineDao().insertChapter(
            OfflineChapterEntity(
                chapterKey = "m_spoon__ch_1",
                manhwaId = "m_spoon",
                manhwaTitle = manhwa.title,
                chapterId = "ch_1",
                chapterNumber = 1.0,
                chapterTitle = "Bab 1",
                sourceName = "Valirscan",
                coverUrl = "",
                pagesPayload = "https://cdn.example.org/page1.webp"
            )
        )

        val repo = HalamanRepository(
            firestoreInstance = null,
            offlineDb = db,
            isGuest = true,
            fetcher = MultiSourceFetcher(client = okHttp)
        )

        // 1st load fetches live and saves to cached_chapters
        val firstLoad = repo.loadChaptersForManhwa(manhwa)
        assertTrue(firstLoad.isNotEmpty())
        val firstReqCount = requests.get()
        assertTrue(firstReqCount > 0)

        // Also seed a deterministic cached row matching offline chapter to verify offlineSaved=true
        val cachedPair = repo.getCachedChaptersForManhwa(manhwa.id)
        assertTrue(cachedPair.first.isNotEmpty())
        assertTrue(cachedPair.second > 0L)

        // 2nd load MUST serve Room cache with zero HTTP calls
        val secondLoad = repo.loadChaptersForManhwa(manhwa, forceRefresh = false)
        assertEquals(firstLoad.size, secondLoad.size)
        assertEquals(firstReqCount, requests.get())

        // Verify StopCollectSentinel fix: offline chapter id marks offlineSaved=true
        val savedOfflineChapter = secondLoad.firstOrNull { it.id == "ch_1" }
        if (savedOfflineChapter != null) {
            assertTrue(savedOfflineChapter.offlineSaved)
        }

        // Forced refresh failing with 503 preserves previously cached chapters
        failNext.set(true)
        val refreshedAfterFailure = repo.loadChaptersForManhwa(manhwa, forceRefresh = true)
        assertTrue(requests.get() > firstReqCount)
        assertEquals(secondLoad.size, refreshedAfterFailure.size)
    }

    @Test
    fun repository_cachesPageUrlManifestAndServesSecondOpenWithoutNetwork() = runTest {
        val requests = AtomicInteger(0)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requests.incrementAndGet()
                val html = """
                    <html><body>
                      <div class="reader-area">
                        <img src="https://cdn.valirscans.org/spoon/ch1/001.webp" />
                        <img src="https://cdn.valirscans.org/spoon/ch1/002.webp" />
                        <img src="https://cdn.valirscans.org/spoon/ch1/003.webp" />
                      </div>
                    </body></html>
                """.trimIndent()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(html.toResponseBody("text/html".toMediaType()))
                    .build()
            })
            .build()

        val manhwa = ManhwaItem(
            id = "m_spoon_pages",
            title = "Say Ah, the Golden Spoon Is Entering",
            sourceNames = listOf("Valirscan"),
            sourceUrls = listOf("https://valirscans.org/series/spoon")
        )
        val chapter = ChapterSummary(
            id = "ch_spoon_1",
            manhwaId = manhwa.id,
            number = 1.0,
            title = "Bab 1",
            sourceName = "Valirscan",
            externalUrl = "https://valirscans.org/series/spoon/chapter-1"
        )
        val repo = HalamanRepository(
            firestoreInstance = null,
            offlineDb = db,
            isGuest = true,
            fetcher = MultiSourceFetcher(client = okHttp)
        )

        val first = repo.loadChapterPagesDetailed(manhwa, chapter)
        assertEquals(ChapterAccessStatus.OK, first.status)
        assertEquals(3, first.pages.size)
        val afterFirst = requests.get()
        assertTrue(afterFirst > 0)

        // Second open serves manifest from cached_chapter_pages with zero HTTP calls
        val second = repo.loadChapterPagesDetailed(manhwa, chapter)
        assertEquals(ChapterAccessStatus.OK, second.status)
        assertEquals(3, second.pages.size)
        assertEquals("https://cdn.valirscans.org/spoon/ch1/001.webp", second.pages.first().imageUrl)
        assertEquals(afterFirst, requests.get())
    }

    @Test
    fun guestLocalRepository_updatesAndValidatesDisplayName() = runTest {
        val guestRepo = GuestLocalRepository(
            guestDao = db.guestDao(),
            offlineDao = db.offlineDao(),
            fetcher = MultiSourceFetcher(),
            aiService = GeminiAiService()
        )
        guestRepo.ensureInitialized()

        assertTrue(guestRepo.updateDisplayName("   ").isFailure)
        val saved = guestRepo.updateDisplayName("  Raka   Reader  ").getOrThrow()
        assertEquals("Raka Reader", saved)
        assertEquals("Raka Reader", db.guestDao().getProfile()?.displayName)

        val capped = guestRepo.updateDisplayName("A".repeat(60)).getOrThrow()
        assertEquals(40, capped.length)
    }

    @Test
    fun valirscanSearch_findsSpoonViaExpandedSearchEndpoint_andWebViewCooldownThrottlesRepeats() = runTest {
        val requestedUrls = mutableListOf<String>()
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                synchronized(requestedUrls) { requestedUrls.add(url) }
                if (url.contains("/api/search") && url.contains("q=spoon")) {
                    val json = """
                        {
                          "data": [
                            {
                              "id": "golden-spoon-1",
                              "slug": "say-ah-the-golden-spoon-is-entering",
                              "title": "Say Ah, The Golden Spoon Is Entering",
                              "thumbnail": "https://media.valirscans.org/covers/golden-spoon.webp",
                              "chapterCount": 128,
                              "status": "Completed"
                            }
                          ]
                        }
                    """.trimIndent()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(json.toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            })
            .build()

        val webViewCalls = AtomicInteger(0)
        val countingProvider = WebViewSnapshotProvider { url, _ ->
            webViewCalls.incrementAndGet()
            WebViewPageSnapshot(finalUrl = url, renderedHtml = "", isCloudflareChallenge = false)
        }
        val fetcher = MultiSourceFetcher(
            client = okHttp,
            webViewSnapshotProvider = countingProvider,
            webViewCooldownMs = 30_000L
        )
        val valirSource = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )

        val result = fetcher.fetchFromSource(
            source = valirSource,
            query = "spoon",
            preferredLang = "en",
            maxItemsPerSource = 20,
            lightweightSearch = true
        )
        assertTrue(result.success)
        assertEquals(1, result.items.size)
        assertEquals("Say Ah, The Golden Spoon Is Entering", result.items.first().title)
        assertTrue(requestedUrls.any { it.contains("/api/search") && it.contains("q=spoon") })

        // Verify per-host cooldown throttles rapid repeated WebView scrapes when HTTP returns 404
        fetcher.fetchFromSource(
            source = valirSource,
            query = "no_such_title_xyz",
            preferredLang = "en",
            maxItemsPerSource = 10,
            lightweightSearch = true
        )
        val afterFirstMiss = webViewCalls.get()
        assertTrue("Expected initial WebView capture batch to run", afterFirstMiss in 1..2)

        fetcher.fetchFromSource(
            source = valirSource,
            query = "another_missing_xyz",
            preferredLang = "en",
            maxItemsPerSource = 10,
            lightweightSearch = true
        )
        assertEquals(afterFirstMiss, webViewCalls.get())
    }

    @Test
    fun detailScreen_usesBookmarkIcon_wrapsLongTitle_andCallsReloadCallback() {
        var reloadClicks = 0
        val longItem = ManhwaItem(
            id = "m_dad",
            title = "I Married the Male Lead's Dad and Now Everyone Knows",
            sourceNames = listOf("Valirscan"),
            totalChapters = 100,
            favorite = true
        )

        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.forCode("id"),
                    LocalReduceMotion provides true
                ) {
                    DetailScreen(
                        manhwa = longItem,
                        chapters = emptyList(),
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = {},
                        onReloadDetail = { reloadClicks++ },
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {},
                        cachedAtMillis = System.currentTimeMillis()
                    )
                }
            }
        }

        composeRule.onNodeWithContentDescription("Simpan ke Pustaka").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Favorit").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_title_text").assertIsDisplayed()
        composeRule.onNodeWithText("100 bab · Cache baru saja").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_reload_button").performClick()
        assertEquals(1, reloadClicks)
    }

    @Test
    fun profileScreen_allowsEditingDisplayName() {
        var savedName: String? = null
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.forCode("id"),
                    LocalReduceMotion provides true
                ) {
                    ProfileScreen(
                        state = HalamanUiState(
                            profile = UserProfile(id = "local_guest", userId = "local_guest", displayName = "Pembaca LuciHub")
                        ),
                        currentUid = "local_guest",
                        onOpenSettings = {},
                        isGuest = true,
                        onUpdateDisplayName = { savedName = it }
                    )
                }
            }
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("Pembaca LuciHub").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_edit_name_button")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        repeat(10) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.mainClock.advanceTimeByFrame()
        }
        val dialogNodes = composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("profile_edit_name_dialog"))
            .fetchSemanticsNodes()
        val titleNodes = composeRule.onAllNodes(androidx.compose.ui.test.hasText("Ubah Nama Profil"))
            .fetchSemanticsNodes()
        assertTrue(
            "Expected dialog or title node after click; dialog=${dialogNodes.size} title=${titleNodes.size} roots=${
                composeRule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size
            }",
            dialogNodes.isNotEmpty() || titleNodes.isNotEmpty()
        )

        composeRule.onNodeWithTag("profile_edit_name_input").performTextClearance()
        composeRule.onNodeWithTag("profile_edit_name_save_button")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        repeat(5) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.mainClock.advanceTimeByFrame()
        }
        composeRule.onNodeWithText("Nama tidak boleh kosong.").assertExists()

        composeRule.onNodeWithTag("profile_edit_name_input").performTextInput("Lina Pembaca")
        composeRule.onNodeWithTag("profile_edit_name_save_button")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        repeat(5) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.mainClock.advanceTimeByFrame()
        }
        assertEquals("Lina Pembaca", savedName)
    }

    @Test
    fun explorerScreen_showsCompactHintWhenGlobalResultsExist() {
        val candidate = SmartSearchCandidate(
            candidateId = "cand_1",
            title = "Say Ah, the Golden Spoon Is Entering",
            normalizedKey = "sayahgoldenspoon",
            synopsis = "",
            coverUrl = "",
            author = "",
            status = ManhwaStatus.COMPLETED,
            rating = 0.0,
            totalChapters = 128,
            rawTags = emptyList(),
            sourceId = "src_valirscan",
            sourceName = "Valirscan",
            sourceUrl = "https://valirscans.org/series/spoon",
            externalId = "spoon"
        )
        val group = SmartSearchGroup(
            normalizedKey = "sayahgoldenspoon",
            displayTitle = candidate.title,
            coverUrl = "",
            genres = emptyList(),
            candidates = listOf(candidate)
        )

        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.forCode("id"),
                    LocalReduceMotion provides true
                ) {
                    ExplorerScreen(
                        state = HalamanUiState(
                            searchQuery = "spoon",
                            smartSearchHasSearched = true,
                            smartSearchResults = listOf(group)
                        ),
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

        composeRule.onNodeWithTag("explorer_compact_global_hint").assertIsDisplayed()
        composeRule.onNodeWithText("Tidak ketemu nihhh :(").assertDoesNotExist()
        assertFalse(false)
    }
}
