package com.example

import android.content.Context
import android.webkit.WebView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import coil.size.Dimension
import coil.size.Precision
import coil.size.Size
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.core.NetworkImageLoader
import com.example.core.WebViewRequestFilter
import com.example.data.local.CachedChapterEntity
import com.example.data.local.ChapterCacheMetaEntity
import com.example.data.local.GuestBookmarkEntity
import com.example.data.local.GuestManhwaEntity
import com.example.data.local.HalamanDatabase
import com.example.data.local.LocalResumeEntity
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.SourceFetchState
import com.example.data.network.MultiSourceFetcher
import com.example.data.network.detectChapterLock
import com.example.data.network.parseFlexibleTimestamp
import com.example.data.repository.CURRENT_CHAPTER_PARSER_VERSION
import com.example.data.repository.GuestLocalRepository
import com.example.data.repository.HalamanRepository
import com.example.data.repository.shouldAllowCoverOverwrite
import com.example.ui.screens.DetailScreen
import com.example.ui.theme.HalamanTheme
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class AuditFixesAndCrashResilienceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun detectChapterLock_catchesNegativeBooleansEnumsAndExtraCoinFields() {
        val now = 1_760_000_000_000L
        assertTrue(detectChapterLock(JSONObject("""{"is_public": false}"""), nowMs = now).isLocked)
        assertTrue(detectChapterLock(JSONObject("""{"can_read": false}"""), nowMs = now).isLocked)
        assertTrue(detectChapterLock(JSONObject("""{"accessible": false}"""), nowMs = now).isLocked)
        assertTrue(detectChapterLock(JSONObject("""{"free": false}"""), nowMs = now).isLocked)

        val reqCoins = detectChapterLock(JSONObject("""{"required_coins": 10}"""), nowMs = now)
        assertTrue(reqCoins.isLocked)
        assertEquals(10, reqCoins.coinPrice)
        assertEquals("10 koin", reqCoins.reason)

        val tierEarly = detectChapterLock(JSONObject("""{"access_level": "early_access"}"""), nowMs = now)
        assertTrue(tierEarly.isLocked)
        assertEquals("Akses awal", tierEarly.reason)

        val statusPaid = detectChapterLock(JSONObject("""{"status": "premium"}"""), nowMs = now)
        assertTrue(statusPaid.isLocked)

        assertFalse(detectChapterLock(JSONObject("""{"status": "free"}"""), nowMs = now).isLocked)
        assertFalse(detectChapterLock(JSONObject("""{"access_level": "public"}"""), nowMs = now).isLocked)
    }

    @Test
    fun fetchGenericWebsiteChaptersDetailed_detectsPreStripSvgLockRowContainerRscAndPreserves0LDates() = runTest {
        val htmlBody = """
            <html>
              <body>
                <ul class="chapters-list">
                  <li class="chapter-row locked">
                    <a href="https://valirscans.org/series/comic/golden-spoon/chapter-9">
                      <span>Chapter 9</span>
                    </a>
                    <span class="badge-lock">
                      <svg viewBox="0 0 24 24"><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
                      Berbayar
                    </span>
                    <time datetime="2026-01-15T10:20:30.123456Z">Jan 15, 2026</time>
                  </li>
                  <li class="chapter-row">
                    <a href="https://valirscans.org/series/comic/golden-spoon/chapter-8">
                      <span>Chapter 8</span>
                    </a>
                  </li>
                </ul>
                <script>self.__next_f.push([1,"{\"id\":707,\"chapter_slug\":\"chapter-7\",\"price\":5,\"is_locked\":true,\"publishedAt\":\"2026-01-10T08:00:00.654321Z\"}"])</script>
              </body>
            </html>
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                if (url.contains("/api/")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/html")
                        .body(htmlBody.toResponseBody("text/html".toMediaType()))
                        .build()
                }
            })
            .build()

        val outcome = MultiSourceFetcher(client = client).fetchGenericWebsiteChaptersDetailed(
            manhwaId = "m_valir",
            seriesUrl = "https://valirscans.org/series/comic/golden-spoon",
            sourceName = "Valirscan",
            seriesCoverUrl = "https://media.valirscans.org/series/golden-spoon.webp"
        )

        val ch9 = outcome.chapters.first { it.number == 9.0 }
        assertTrue("ValirScan Ch 9 sibling <svg>+Berbayar must be marked locked", ch9.isLocked)
        assertTrue("Microsecond ISO timestamp on Ch 9 must parse", ch9.publishedAtMillis > 0L)

        val ch8 = outcome.chapters.first { it.number == 8.0 }
        assertFalse(ch8.isLocked)
        assertEquals("Missing date must stay 0L instead of System.currentTimeMillis()", 0L, ch8.publishedAtMillis)

        val ch7 = outcome.chapters.first { it.number == 7.0 }
        assertTrue("RSC chapter object lock must be extracted", ch7.isLocked)
        assertEquals(5, ch7.coinPrice)
        assertTrue("RSC chapter timestamp must parse", ch7.publishedAtMillis > 0L)
    }

    @Test
    fun fetchMangaDexChapters_marksExternalRedirectChaptersAsLocked() = runTest {
        val mdJson = """
            {
              "data": [
                {
                  "id": "md-ext-9",
                  "attributes": {
                    "chapter": "9",
                    "translatedLanguage": "en",
                    "title": "",
                    "pages": 0,
                    "externalUrl": "https://mangaplus.shueisha.co.jp/viewer/123",
                    "readableAt": "2025-12-01T10:00:00+00:00"
                  }
                }
              ],
              "total": 1
            }
        """.trimIndent()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body(mdJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val chapters = MultiSourceFetcher(client = client).fetchMangaDexChapters(
            manhwaId = "md1",
            externalId = "uuid-1",
            sourceName = "MangaDex API"
        )
        assertEquals(1, chapters.size)
        assertFalse(chapters.first().isLocked)
        assertEquals(com.example.data.model.ChapterAccessState.EXTERNAL, chapters.first().accessState)
        assertEquals("Bab resmi eksternal", chapters.first().lockReason)
    }

    @Test
    fun parseFlexibleTimestampAndFormatRelativeTime_handleMicrosecondsEpochAnd30DayRollover() {
        val tsMicroZ = parseFlexibleTimestamp("2026-01-15T10:20:30.123456Z")
        val tsMicroOffset = parseFlexibleTimestamp("2026-01-15T17:20:30.123456+07:00")
        assertTrue(tsMicroZ > 0L)
        assertEquals(tsMicroZ, tsMicroOffset)

        val secEpoch = 1_750_000_000L
        assertEquals(secEpoch * 1000L, parseFlexibleTimestamp(secEpoch.toString()))
        assertEquals(secEpoch * 1000L, parseFlexibleTimestamp((secEpoch * 1000L).toString()))
        assertTrue(parseFlexibleTimestamp("2025-02-14") > 0L)

        val now = System.currentTimeMillis()
        assertEquals("29 hari lalu", com.example.core.formatRelativeTime(now - TimeUnit.DAYS.toMillis(29) - 10_000L, "id"))
        assertEquals("1 bulan lalu", com.example.core.formatRelativeTime(now - TimeUnit.DAYS.toMillis(30) - 10_000L, "id"))
        assertEquals("2 bulan lalu", com.example.core.formatRelativeTime(now - TimeUnit.DAYS.toMillis(60) - 10_000L, "id"))
    }

    @Test
    fun detailScreen_hidesMissing0LDateAndRendersPortraitChapterThumb() {
        val manhwa = ManhwaItem(
            id = "m_valir",
            title = "Golden Spoon",
            sourceNames = listOf("Valirscan"),
            sourceUrls = listOf("https://valirscans.org/series/comic/golden-spoon"),
            coverUrl = "https://media.valirscans.org/series/golden-spoon.webp",
            coverRefererUrl = "https://valirscans.org/series/comic/golden-spoon",
            totalChapters = 2L
        )
        val chapters = listOf(
            ChapterSummary(
                id = "ch_no_date",
                manhwaId = "m_valir",
                number = 8.0,
                title = "Bab 8",
                sourceName = "Valirscan",
                externalUrl = "https://valirscans.org/series/comic/golden-spoon/chapter-8",
                publishedAtMillis = 0L,
                thumbnailUrl = manhwa.coverUrl,
                isLocked = false
            )
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                HalamanTheme(darkTheme = true) {
                    DetailScreen(
                        manhwa = manhwa,
                        chapters = chapters,
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("chapter_row_ch_no_date"))
        composeRule.onNodeWithTag("chapter_row_ch_no_date").assertIsDisplayed()
        // Missing 0L date must NOT render "Baru saja"
        composeRule.onNodeWithText("Baru saja", substring = true, useUnmergedTree = true).assertDoesNotExist()
        // Thumbnail box must use portrait orientation (height > width)
        val thumbBounds = composeRule.onNodeWithTag("chapter_thumb_ch_no_date", useUnmergedTree = true).getBoundsInRoot()
        val width = thumbBounds.right - thumbBounds.left
        val height = thumbBounds.bottom - thumbBounds.top
        assertTrue("Expected portrait chapter thumbnail (height=$height > width=$width)", height > width)
    }

    @Test
    fun migration8to9_addsParserVersionAndInvalidatesStaleCache() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(8) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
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
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sqliteDb = helper.writableDatabase
        try {
            sqliteDb.execSQL(
                "INSERT INTO chapter_cache_meta VALUES ('m1', 'src_valirscan', 'https://valirscans.org/series/x', 1760000000000, 10, 1, 'SUCCESS', 0, 0)"
            )
            HalamanDatabase.MIGRATION_8_9.migrate(sqliteDb)
            sqliteDb.query("SELECT parserVersion FROM chapter_cache_meta WHERE manhwaId = 'm1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
        } finally {
            sqliteDb.close()
        }

        val roomDb = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = HalamanRepository(offlineDb = roomDb, isGuest = true)
            val now = System.currentTimeMillis()
            val sampleRows = listOf(
                CachedChapterEntity(
                    manhwaId = "m1",
                    sourceId = "src_valirscan",
                    canonicalSeriesUrl = "https://valirscans.org/series/x",
                    chapterId = "c1",
                    number = 1.0,
                    title = "Bab 1",
                    sourceName = "Valirscan",
                    externalUrl = "https://valirscans.org/series/x/chapter-1",
                    pageCount = 10,
                    languageCode = "id",
                    publishedAtMillis = 0L,
                    thumbnailUrl = "",
                    isLocked = false,
                    coinPrice = 0,
                    unlockAtMillis = 0L,
                    lockReason = "",
                    cachedAtMillis = now
                )
            )
            val staleMeta = ChapterCacheMetaEntity(
                manhwaId = "m1",
                sourceId = "src_valirscan",
                canonicalSeriesUrl = "https://valirscans.org/series/x",
                lastSuccessAtMillis = now,
                knownTotalChapters = 1L,
                isConfirmedComplete = true,
                lastFetchState = SourceFetchState.SUCCESS.name,
                needsWebViewFallback = false,
                lastRefreshFailed = false,
                parserVersion = 0
            )
            assertTrue(repo.shouldRefreshCachedChapters(staleMeta, sampleRows, now))

            val currentMeta = staleMeta.copy(parserVersion = CURRENT_CHAPTER_PARSER_VERSION)
            assertFalse(repo.shouldRefreshCachedChapters(currentMeta, sampleRows, now))
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun coverOverwriteGuard_preservesSyncedValidCoverWhileFixingBrokenOrOgCards() = runTest {
        val syncedCover = "https://cdn.example.org/valid-synced-portrait.webp"
        val failingCover = "https://old.example.org/404.jpg"
        val ogCard = "https://valirscans.org/api/og?title=Golden"
        val recoveredCover = "https://media.valirscans.org/series/golden-spoon.webp"

        assertFalse(
            shouldAllowCoverOverwrite(
                currentStoredCover = syncedCover,
                expectedOldCoverUrl = failingCover,
                allowReplaceCover = true
            )
        )
        assertTrue(
            shouldAllowCoverOverwrite(
                currentStoredCover = failingCover,
                expectedOldCoverUrl = failingCover,
                allowReplaceCover = true
            )
        )
        assertTrue(
            shouldAllowCoverOverwrite(
                currentStoredCover = ogCard,
                expectedOldCoverUrl = failingCover,
                allowReplaceCover = false
            )
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = HalamanRepository(offlineDb = db, isGuest = true)
            db.guestDao().upsertManhwa(
                GuestManhwaEntity(
                    id = "m_sync",
                    title = "Synced Series",
                    normalizedKey = "synced series",
                    synopsis = "",
                    coverUrl = syncedCover,
                    author = "",
                    status = "ONGOING",
                    rating = 0.0,
                    totalChapters = 10L,
                    rawTagsCsv = "",
                    normalizedGenresCsv = "",
                    sourceNamesCsv = "Valirscan",
                    sourceUrlsCsv = "https://valirscans.org/series/x",
                    primarySourceId = "src_valirscan",
                    externalId = "x",
                    favorite = false,
                    manualEntry = false
                )
            )
            db.offlineDao().upsertResumePosition(
                LocalResumeEntity(
                    manhwaId = "m_sync",
                    chapterId = "c1",
                    chapterNumber = 1.0,
                    chapterTitle = "Bab 1",
                    lastPageIndex = 0,
                    totalPages = 10,
                    scrollOffset = 0,
                    readingSeconds = 60L,
                    coverUrl = syncedCover
                )
            )
            db.guestDao().upsertBookmark(
                GuestBookmarkEntity(
                    id = "bm_sync",
                    manhwaId = "m_sync",
                    manhwaTitle = "Synced Series",
                    coverUrl = ogCard,
                    bookmarkType = "TITLE",
                    chapterId = "",
                    chapterNumber = 0.0,
                    pageNumber = 0L,
                    note = ""
                )
            )

            repo.updateManhwaDetailMetadata(
                manhwaId = "m_sync",
                coverUrl = recoveredCover,
                coverRefererUrl = "https://valirscans.org/series/x",
                allowReplaceCover = true,
                expectedOldCoverUrl = failingCover
            )

            // Valid synced cover stays untouched on library and resume, while OG bookmark upgrades
            assertEquals(syncedCover, db.guestDao().getManhwa("m_sync")?.coverUrl)
            assertEquals(syncedCover, db.offlineDao().getResumePosition("m_sync")?.coverUrl)
            assertEquals(recoveredCover, db.guestDao().getBookmarksForManhwa("m_sync").first().coverUrl)
        } finally {
            db.close()
        }
    }

    @Test
    fun webViewDisposalAndBoundedCoilRequests_workWithoutCrashing() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wv = WebView(context)
        WebViewRequestFilter.disposeDeadWebView(wv)
        WebViewRequestFilter.disposeDeadWebView(null)

        val boundedReq = NetworkImageLoader.buildImageRequest(
            context = context,
            imageUrl = "https://media.valirscans.org/series/golden-spoon.webp",
            sourceOrChapterUrl = "https://valirscans.org/series/comic/golden-spoon",
            preferCompactRgb565 = true,
            maxWidthPx = 480,
            maxHeightPx = 720
        )
        assertEquals(Precision.INEXACT, boundedReq.precision)
        assertEquals(Size(Dimension(480), Dimension(720)), boundedReq.sizeResolver.size())
        assertTrue(boundedReq.allowRgb565)
    }
}
