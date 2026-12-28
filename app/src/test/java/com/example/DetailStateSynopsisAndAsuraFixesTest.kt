package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.AndroidHeadlessWebViewProvider
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.local.GuestManhwaEntity
import com.example.data.local.HalamanDatabase
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ReaderPreferences
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.HalamanRepository
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.LibraryScreen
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DetailStateSynopsisAndAsuraFixesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: HalamanDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            HalamanDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun buildFetcher(handler: (String) -> Pair<Int, String>): MultiSourceFetcher {
        val interceptor = Interceptor { chain ->
            val (code, body) = handler(chain.request().url.toString())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "ERR")
                .header("Content-Type", "text/html")
                .body(body.toResponseBody("text/html".toMediaType()))
                .build()
        }
        return MultiSourceFetcher(client = OkHttpClient.Builder().addInterceptor(interceptor).build())
    }

    @Test
    fun `Asurascan free Chapter 1 ignores locked metadata for other chapters inside global Next script`() = runTest {
        val ch1Html = """
            <html><body>
              <script>
                self.__next_f.push([1,"{\"chapters\":[{\"number\":50,\"is_locked\":true,\"early_access\":true,\"has_access\":false}]}"])
              </script>
              <script>
                self.__next_f.push([1,"{\"pages\":[{\"url\":\"https://gg.asuracomic.net/storage/media/333/01.webp\"},{\"url\":\"https://gg.asuracomic.net/storage/media/333/02.webp\"},{\"url\":\"https://gg.asuracomic.net/storage/media/333/03.webp\"}]}"])
              </script>
            </body></html>
        """.trimIndent()
        val ch50LockedHtml = """
            <html><body>
              <main>
                <div class="paywall-banner">
                  <h3>This chapter is exclusive to Asura+ Early Access members.</h3>
                  <p>Purchase this chapter with 20 coins.</p>
                </div>
              </main>
            </body></html>
        """.trimIndent()

        val fetcher = buildFetcher { url ->
            when {
                url.endsWith("/chapter/1") -> 200 to ch1Html
                url.endsWith("/chapter/50") -> 200 to ch50LockedHtml
                else -> 404 to ""
            }
        }

        val ch1Res = fetcher.fetchGenericChapterPagesDetailed("https://asuracomic.net/comics/the-academy-veteran-breaks-the-game-6e0e08db/chapter/1")
        assertEquals(ChapterAccessStatus.OK, ch1Res.status)
        assertEquals(3, ch1Res.pages.size)

        val ch50Res = fetcher.fetchGenericChapterPagesDetailed("https://asuracomic.net/comics/the-academy-veteran-breaks-the-game-6e0e08db/chapter/50")
        assertEquals(ChapterAccessStatus.PAYWALLED, ch50Res.status)
        assertTrue(ch50Res.pages.isEmpty())
    }

    @Test
    fun `parseSeriesMetadataFromHtml prefers real RSC synopsis over generic site meta slogan`() {
        val src = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = "HEAN_CMS",
            enabled = true
        )
        val html = """
            <html>
              <head>
                <meta property="og:title" content="For My Derelict Favorite - Valirscans" />
                <meta property="og:description" content="Read the latest manhwa online for free at Valirscans." />
              </head>
              <body>
                <script>
                  self.__next_f.push([1,"{\"synopsis\":\"Hestia awakens inside her favorite novel and decides to rescue the forsaken second male lead from ruin.\"}"])
                </script>
              </body>
            </html>
        """.trimIndent()
        val fetcher = buildFetcher { 200 to html }
        val draft = fetcher.parseSeriesMetadataFromHtml(
            html = html,
            seriesUrl = "https://valirscans.org/series/for-my-derelict-favorite",
            source = src
        )
        assertTrue(draft != null)
        assertTrue(draft!!.synopsis.contains("Hestia awakens inside her favorite novel"))
    }

    @Test
    fun `Room updateManhwaDetailMetadata persists synopsis and real chapter count without downgrading`() = runTest {
        db.guestDao().upsertManhwa(
            GuestManhwaEntity(
                id = "mh_valir_1",
                title = "Not Your Typical Reincarnation Story",
                normalizedKey = "not your typical reincarnation story",
                synopsis = "",
                coverUrl = "https://media.valirscans.org/cover.webp",
                author = "",
                status = "ONGOING",
                rating = 8.5,
                totalChapters = 0L,
                rawTagsCsv = "Romance",
                normalizedGenresCsv = "Romance",
                sourceNamesCsv = "Valirscan",
                sourceUrlsCsv = "https://valirscans.org/series/comic/not-your-typical-reincarnation-story",
                primarySourceId = "src_valirscan",
                externalId = "not-your-typical-reincarnation-story",
                favorite = false,
                manualEntry = false
            )
        )
        val repo = HalamanRepository(offlineDb = db, isGuest = true)
        repo.updateManhwaDetailMetadata(
            manhwaId = "mh_valir_1",
            synopsis = "Edith finds herself transmigrated into a romance fantasy novel as the villainess.",
            totalChapters = 100L
        )
        val updated = db.guestDao().getManhwa("mh_valir_1")!!
        assertEquals(100L, updated.totalChapters)
        assertTrue(updated.synopsis.contains("Edith finds herself transmigrated"))

        // Calling with blank synopsis and lower chapter count must NOT overwrite valid cached values
        repo.updateManhwaDetailMetadata(manhwaId = "mh_valir_1", synopsis = "", totalChapters = 10L)
        val kept = db.guestDao().getManhwa("mh_valir_1")!!
        assertEquals(100L, kept.totalChapters)
        assertTrue(kept.synopsis.contains("Edith finds herself transmigrated"))
    }

    @Test
    fun `AndroidHeadlessWebViewProvider short-circuits immediately when lowPerformanceMode is enabled`() = runTest {
        val provider = AndroidHeadlessWebViewProvider(
            context = ApplicationProvider.getApplicationContext(),
            isLowPerformanceEnabled = { true }
        )
        val snaps = provider.captureBatch(listOf("https://valirscans.org/series"))
        assertTrue(snaps.isEmpty())
    }

    @Test
    fun `LibraryScreen displays Cek saat dibuka when totalChapters is 0 and real count once cached`() {
        val itemUnknown = ManhwaItem(
            id = "valir_0",
            title = "Valir New Title",
            sourceNames = listOf("Valirscan"),
            totalChapters = 0L,
            favorite = true
        )
        val itemKnown = ManhwaItem(
            id = "valir_100",
            title = "Valir Loaded Title",
            sourceNames = listOf("Valirscan"),
            totalChapters = 100L,
            favorite = true
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    LibraryScreen(
                        state = HalamanUiState(
                            library = listOf(itemUnknown, itemKnown),
                            preferences = ReaderPreferences(appLanguage = "id")
                        ),
                        onOpenDetail = {},
                        onOpenReader = { _, _ -> },
                        onDeleteBookmark = {},
                        onDeleteOffline = {},
                        onSyncAll = {},
                        onToggleLanguage = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Cek saat dibuka · Valirscan").assertIsDisplayed()
        composeTestRule.onNodeWithText("100 bab · Valirscan").assertIsDisplayed()
    }

    @Test
    fun `DetailScreen shows Memuat sinopsis state and SettingsBottomSheet toggles Hemat Performa`() {
        var lowPerfToggledTo = false
        val item = ManhwaItem(
            id = "det_1",
            title = "Nyx Blade",
            synopsis = "",
            sourceNames = listOf("Nyxscan")
        )
        val sources = DefaultSourcesCatalog.ALL.map {
            ManhwaSource(id = it.id, name = it.name, baseUrl = it.baseUrl, adapterType = it.adapter.name, enabled = true)
        }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    DetailScreen(
                        manhwa = item,
                        chapters = emptyList(),
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {},
                        hydratedSynopsis = "",
                        synopsisLoading = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Memuat sinopsis...")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `SettingsBottomSheet toggles Hemat Performa switch`() {
        var lowPerfValue = false
        val sources = DefaultSourcesCatalog.ALL.map {
            ManhwaSource(id = it.id, name = it.name, baseUrl = it.baseUrl, adapterType = it.adapter.name, enabled = true)
        }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    SettingsBottomSheet(
                        prefs = ReaderPreferences(appLanguage = "id", lowPerformanceMode = false),
                        onDismiss = {},
                        onThemeModeChange = {},
                        onScheduleHoursChange = { _, _ -> },
                        onFontSizeChange = {},
                        onSurfaceModeChange = {},
                        onHideControlsOnScrollChange = {},
                        onSignOut = {},
                        sources = sources,
                        onLowPerformanceModeChange = { lowPerfValue = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_low_perf_switch")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(lowPerfValue)
    }
}
