package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppStrings
import com.example.core.ContentQualityScorer
import com.example.core.LocalAppStrings
import com.example.core.WebViewPageSnapshot
import com.example.core.WebViewRequestFilter
import com.example.core.WebViewSnapshotProvider
import com.example.data.local.HalamanDatabase
import com.example.data.local.PendingUnlockChapterEntity
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterSummary
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ReaderPreferences
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.HalamanRepository
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.ReaderSessionState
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QualityScorerAndQueueUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: HalamanDatabase

    @Before
    fun setupDb() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            HalamanDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun teardownDb() {
        db.close()
    }

    private data class MockReply(
        val body: String,
        val code: Int = 200,
        val contentType: String = "text/html"
    )

    private fun buildFetcher(handler: (String) -> MockReply): MultiSourceFetcher {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val reply = handler(url)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(reply.code)
                .message(if (reply.code in 200..299) "OK" else "ERR")
                .header("Content-Type", reply.contentType)
                .body(reply.body.toResponseBody(reply.contentType.toMediaType()))
                .build()
        }
        return MultiSourceFetcher(
            client = OkHttpClient.Builder().addInterceptor(interceptor).build()
        )
    }

    @Test
    fun `ContentQualityScorer blocks cross-series chapter leaks and allows rotating hash suffix`() {
        val targetSeries = "https://asuracomic.net/comics/the-academy-veteran-breaks-the-game-6e0e08db"
        assertFalse(
            ContentQualityScorer.isChapterUrlBelongingToSeries(
                chapterUrl = "https://asuracomic.net/comics/damn-reincarnation-6e0e08db/chapter/47",
                targetSeriesUrl = targetSeries
            )
        )
        assertTrue(
            ContentQualityScorer.isChapterUrlBelongingToSeries(
                chapterUrl = "https://asuracomic.net/comics/the-academy-veteran-breaks-the-game-abc12345/chapter/10",
                targetSeriesUrl = targetSeries
            )
        )
        assertTrue(
            ContentQualityScorer.isChapterUrlBelongingToSeries(
                chapterUrl = "https://asuracomic.net/comics/murim-login-abc12345/chapter/10",
                targetSeriesUrl = "https://asuracomic.net/comics/murim-login-6e0e08db"
            )
        )
        assertTrue(ContentQualityScorer.hasAnomalousGap(listOf(22.0, 1.0)))
        assertFalse(ContentQualityScorer.hasAnomalousGap(listOf(5.0, 4.0, 3.0, 2.0, 1.0)))
    }

    @Test
    fun `ContentQualityScorer filterChapterPanelsByCluster keeps dominant panel folder and drops stray promo images`() {
        val cover = "https://gg.asuracomic.net/storage/media/901/cover.webp"
        val candidates = listOf(
            cover,
            "https://gg.asuracomic.net/storage/media/555/conversions/01-optimized.webp",
            "https://gg.asuracomic.net/storage/media/555/conversions/02-optimized.webp",
            "https://gg.asuracomic.net/storage/media/555/conversions/03-optimized.webp",
            "https://gg.asuracomic.net/storage/media/promo-goldengacha.webp",
            "https://gg.asuracomic.net/storage/media/999/stray-novel-thumb.webp"
        )
        val (kept, dropped) = ContentQualityScorer.filterChapterPanelsByCluster(
            urls = candidates,
            seriesCoverUrl = cover
        )
        assertEquals(3, kept.size)
        assertEquals(3, dropped)
        assertTrue(kept.all { it.contains("/555/conversions/") })
    }

    @Test
    fun `WebViewRequestFilter blocks heavy assets in headless mode and allows comic panels in reader Mode WebView`() {
        assertTrue(WebViewRequestFilter.shouldBlockRequest("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", headlessMode = false))
        assertTrue(WebViewRequestFilter.shouldBlockRequest("https://cdn.example.com/fonts/roboto.woff2", headlessMode = false))
        assertTrue(WebViewRequestFilter.shouldBlockRequest("https://cdn.example.com/video/trailer.mp4", headlessMode = false))
        assertTrue(WebViewRequestFilter.shouldBlockRequest("https://gg.asuracomic.net/storage/media/promo/banner.webp", headlessMode = false))

        assertTrue(WebViewRequestFilter.shouldBlockRequest("https://gg.asuracomic.net/storage/media/555/01.webp", headlessMode = true))
        assertTrue(WebViewRequestFilter.shouldBlockRequest("https://asuracomic.net/_next/static/css/app.css", headlessMode = true))

        assertFalse(WebViewRequestFilter.shouldBlockRequest("https://gg.asuracomic.net/storage/media/555/01.webp", headlessMode = false))
        assertFalse(WebViewRequestFilter.shouldBlockRequest("https://asuracomic.net/_next/static/css/app.css", headlessMode = false))
    }

    @Test
    fun `captureBatch runs sequentially and trips Cloudflare circuit breaker after two consecutive challenges`() = runTest {
        val visited = mutableListOf<String>()
        val provider = WebViewSnapshotProvider { url, _ ->
            visited.add(url)
            WebViewPageSnapshot(
                finalUrl = url,
                isCloudflareChallenge = url.contains("cf-")
            )
        }
        val results = provider.captureBatch(
            urls = listOf(
                "https://example.com/ok-1",
                "https://example.com/cf-1",
                "https://example.com/cf-2",
                "https://example.com/should-not-run"
            ),
            delayBetweenMs = 0L
        )
        assertEquals(3, visited.size)
        assertEquals(3, results.size)
        assertFalse(visited.any { it.contains("should-not-run") })
    }

    @Test
    fun `Asurascan series page strips foreign sidebar links and keeps strict descending chapter order`() = runTest {
        val seriesHtml = """
            <html><body>
              <main>
                <a href="/comics/the-academy-veteran-breaks-the-game-6e0e08db/chapter/3">Chapter 3</a>
                <a href="/comics/the-academy-veteran-breaks-the-game-6e0e08db/chapter/2">Chapter 2</a>
                <a href="/comics/the-academy-veteran-breaks-the-game-6e0e08db/chapter/1">Chapter 1</a>
                <a href="/comics/damn-reincarnation-6e0e08db/chapter/47">Chapter 47</a>
              </main>
              <aside class="sidebar">
                <a href="/comics/damn-reincarnation-6e0e08db/chapter/48">Chapter 48</a>
              </aside>
            </body></html>
        """.trimIndent()
        val fetcher = buildFetcher { MockReply(seriesHtml) }
        val chapters = fetcher.fetchGenericWebsiteChapters(
            manhwaId = "m_acad_vet",
            seriesUrl = "https://asuracomic.net/comics/the-academy-veteran-breaks-the-game-6e0e08db",
            sourceName = "Asurascan"
        )
        assertEquals(listOf(3.0, 2.0, 1.0), chapters.map { it.number })
        assertTrue(chapters.none { it.externalUrl.contains("damn-reincarnation", ignoreCase = true) })
    }

    @Test
    fun `paid chapters stay hidden in pending_unlock_chapters until verified free after unlock schedule`() = runTest {
        var ch10Unlocked = false
        val seriesHtml = """
            <html><body>
              <a href="/comics/murim-login-6e0e08db/chapter/10">Chapter 10</a>
              <a href="/comics/murim-login-6e0e08db/chapter/9">Chapter 9</a>
            </body></html>
        """.trimIndent()
        val ch10LockedHtml = """
            <html><body>
              <main>
                <div class="paywall">This chapter is exclusive to Asura+ Early Access members.</div>
              </main>
            </body></html>
        """.trimIndent()
        val ch10FreeHtml = """
            <html><body>
              <img src="https://gg.asuracomic.net/storage/media/777/01.webp" />
              <img src="https://gg.asuracomic.net/storage/media/777/02.webp" />
              <img src="https://gg.asuracomic.net/storage/media/777/03.webp" />
            </body></html>
        """.trimIndent()

        val fetcher = buildFetcher { url ->
            when {
                url.endsWith("/comics/murim-login-6e0e08db") -> MockReply(seriesHtml)
                url.endsWith("/chapter/10") -> MockReply(if (ch10Unlocked) ch10FreeHtml else ch10LockedHtml)
                else -> MockReply(ch10FreeHtml)
            }
        }
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val item = ManhwaItem(
            id = "m_murim_unlock",
            title = "Murim Login",
            sourceNames = listOf("Asurascan"),
            sourceUrls = listOf("https://asuracomic.net/comics/murim-login-6e0e08db")
        )

        // Seed chapter 10 as a previously detected locked chapter scheduled in the past
        db.offlineDao().upsertPendingUnlockChapters(
            listOf(
                PendingUnlockChapterEntity(
                    chapterKey = "m_murim_unlock__10",
                    manhwaId = "m_murim_unlock",
                    chapterNumber = 10.0,
                    externalUrl = "https://asuracomic.net/comics/murim-login-6e0e08db/chapter/10",
                    sourceName = "Asurascan",
                    unlockAtMillis = System.currentTimeMillis() - 60_000L,
                    lastCheckedAtMillis = 0L
                )
            )
        )

        // When chapter 10 is still paid, list must NOT show chapter 10 (still pending)
        val stillLockedFetcher = buildFetcher { url ->
            when {
                url.endsWith("/comics/murim-login-6e0e08db") ->
                    MockReply("""<html><body><a href="/comics/murim-login-6e0e08db/chapter/9">Chapter 9</a></body></html>""")
                url.endsWith("/chapter/10") -> MockReply(ch10LockedHtml)
                else -> MockReply(ch10FreeHtml)
            }
        }
        val repoLocked = HalamanRepository(offlineDb = db, isGuest = true, fetcher = stillLockedFetcher)
        val listWhileLocked = repoLocked.loadChaptersForManhwa(item, preferredLanguage = "id")
        assertFalse("Locked chapter 10 must stay hidden", listWhileLocked.any { it.number == 10.0 })
        assertEquals(9.0, listWhileLocked.first().number, 0.001)
        assertEquals(1, db.offlineDao().getPendingUnlockChapters("m_murim_unlock").size)

        // Once unlocked and returning real comic pages, chapter 10 is promoted into the visible list and cleared from pending
        ch10Unlocked = true
        val listAfterUnlock = repo.loadChaptersForManhwa(item, preferredLanguage = "id", forceRefresh = true)
        assertEquals(10.0, listAfterUnlock.first().number, 0.001)
        assertTrue(listAfterUnlock.any { it.number == 9.0 })
        assertEquals(listAfterUnlock.map { it.number }.sortedDescending(), listAfterUnlock.map { it.number })
        assertTrue(db.offlineDao().getPendingUnlockChapters("m_murim_unlock").isEmpty())
    }

    @Test
    fun `ReaderScreen paywall empty state keeps floating Back button visible and clickable`() {
        var backClicked = false
        val item = ManhwaItem(id = "m_pay", title = "Locked Comic", sourceNames = listOf("Asurascan"))
        val ch = ChapterSummary(
            id = "ch_pay",
            manhwaId = item.id,
            number = 10.0,
            title = "Chapter 10",
            sourceName = "Asurascan",
            externalUrl = "https://asuracomic.net/comics/murim-login-6e0e08db/chapter/10"
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    ReaderScreen(
                        readerState = ReaderSessionState(
                            manhwa = item,
                            chapters = listOf(ch),
                            activeChapter = ch,
                            pages = emptyList(),
                            accessStatus = ChapterAccessStatus.PAYWALLED,
                            accessMessage = "Bab ini sedang akses awal/berbayar."
                        ),
                        prefs = ReaderPreferences(appLanguage = "id"),
                        onBack = { backClicked = true },
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_error_back_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertTrue(backClicked)
    }

    @Test
    fun `SettingsBottomSheet expands Cara Kerja Aplikasi guideline card cleanly`() {
        val sources = DefaultSourcesCatalog.ALL.map { seed ->
            ManhwaSource(
                id = seed.id,
                name = seed.name,
                baseUrl = seed.baseUrl,
                adapterType = seed.adapter.name,
                enabled = true
            )
        }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    SettingsBottomSheet(
                        prefs = ReaderPreferences(appLanguage = "id"),
                        onDismiss = {},
                        onThemeModeChange = {},
                        onScheduleHoursChange = { _, _ -> },
                        onFontSizeChange = {},
                        onSurfaceModeChange = {},
                        onHideControlsOnScrollChange = {},
                        onSignOut = {},
                        sources = sources
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_how_it_works_toggle")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_how_it_works_panel")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("API Cepat + Antrean 1 Headless WebView", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Bab Berbayar Disembunyikan & Cek Ulang", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }
}
