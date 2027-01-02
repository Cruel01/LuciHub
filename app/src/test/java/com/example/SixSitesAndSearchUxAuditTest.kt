package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.ai.GeminiAiService
import com.example.data.local.HalamanDatabase
import com.example.data.model.ManhwaSource
import com.example.data.model.ReaderPreferences
import com.example.data.model.curatedBuiltInSources
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.GuestLocalRepository
import com.example.ui.components.FloatingBottomNavBar
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.ScreenRoute
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp")
class SixSitesAndSearchUxAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun mockFetcher(handler: (String) -> Pair<Int, Pair<String, String>>): MultiSourceFetcher {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val (code, bodyAndType) = handler(url)
            val (body, contentType) = bodyAndType
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "ERR")
                .header("Content-Type", contentType)
                .body(body.toResponseBody(contentType.toMediaType()))
                .build()
        }
        return MultiSourceFetcher(
            client = OkHttpClient.Builder().addInterceptor(interceptor).build()
        )
    }

    @Test
    fun valirscan_rejectsTaxonomyGenresInRscAndJson_keepsRealSeries() = runTest {
        val rscWithGenresAndSeries = """
            <html><body>
            <script>self.__next_f.push([1,"{\"genres\":[{\"id\":1,\"name\":\"Magic\",\"slug\":\"magic\"},{\"id\":2,\"name\":\"Reincarnation\",\"slug\":\"reincarnation\"},{\"id\":3,\"name\":\"Nobles\",\"slug\":\"nobles\"},{\"id\":4,\"name\":\"Royalty\",\"slug\":\"royalty\"},{\"id\":5,\"name\":\"Aristocracy\",\"slug\":\"aristocracy\"},{\"id\":6,\"name\":\"Revenge\",\"slug\":\"revenge\"}],\"posts\":[{\"id\":301,\"title\":\"Say Ah, The Golden Spoon Is Entering\",\"slug\":\"say-ah-golden-spoon\",\"series_slug\":\"say-ah-golden-spoon\",\"featuredImage\":\"https://media.valirscans.org/spoon.webp\",\"totalChapters\":48,\"isNovel\":false}]}"])</script>
            <a href="/genre/magic">Magic</a>
            <a href="/tag/reincarnation">Reincarnation</a>
            <a href="/series/say-ah-golden-spoon">Say Ah, The Golden Spoon Is Entering</a>
            </body></html>
        """.trimIndent()

        val fetcher = mockFetcher { url ->
            when {
                url.contains("valirscans.org") && !url.contains("api/query") && !url.contains("api/posts") ->
                    200 to (rscWithGenresAndSeries to "text/html")
                else -> 404 to ("404" to "text/html")
            }
        }
        val valir = curatedBuiltInSources(emptyList()).first { it.id == "src_valirscan" }.copy(enabled = true)
        val res = fetcher.fetchFromSource(valir, maxItemsPerSource = 50)

        assertTrue("Expected Valirscan fetch to succeed: ${res.statusMessage}", res.success)
        assertEquals(listOf("Say Ah, The Golden Spoon Is Entering"), res.items.map { it.title })
        val forbidden = setOf("Magic", "Reincarnation", "Nobles", "Royalty", "Aristocracy", "Revenge")
        assertFalse(res.items.any { it.title in forbidden })
    }

    @Test
    fun allSixBuiltInSites_parseCatalogAndSearchWithApostropheWithoutTaxonomyLeaks() = runTest {
        val fetcher = mockFetcher { url ->
            when {
                url.contains("api.mangadex.org/manga") -> 200 to ("""
                    {
                      "data": [{
                        "id": "md-orv-1",
                        "type": "manga",
                        "attributes": {
                          "title": {"en": "Omniscient Reader's Viewpoint"},
                          "description": {"en": "Dokja survives his favorite webnovel."},
                          "status": "ongoing",
                          "tags": [{"attributes": {"name": {"en": "Action"}}}]
                        },
                        "relationships": [{"type": "cover_art", "attributes": {"fileName": "orv.jpg"}}]
                      }]
                    }
                """.trimIndent() to "application/json")

                url.contains("luacomic.org") && url.contains("api") -> 200 to ("""
                    {
                      "tags": [{"name": "Magic", "slug": "magic"}],
                      "data": [
                        {"id": 11, "name": "Revenge", "slug": "revenge"},
                        {"id": 12, "title": "Omniscient Reader's Viewpoint", "series_type": "Comic", "series_slug": "omniscient-readers-viewpoint", "thumbnail": "https://media.luacomic.org/orv.webp"}
                      ]
                    }
                """.trimIndent() to "application/json")

                url.contains("valirscans.org") && url.contains("posts") -> 200 to ("""
                    {
                      "genres": [{"name": "Nobles", "slug": "nobles"}, {"name": "Royalty", "slug": "royalty"}],
                      "posts": [
                        {"id": 21, "postTitle": "Omniscient Reader's Viewpoint", "slug": "omniscient-readers-viewpoint", "featuredImage": "https://media.valirscans.org/orv.webp", "isNovel": false, "totalChapters": 210}
                      ]
                    }
                """.trimIndent() to "application/json")

                url.contains("asurascans.com") && (url.contains("name=") || url.contains("search=")) -> 200 to ("""
                    <html><body>
                      <a href="/genres/magic">Magic</a>
                      <a href="/series/omniscient-readers-viewpoint-999"><img src="https://gg.asuracomic.net/orv.webp" alt="Omniscient Reader's Viewpoint" /></a>
                    </body></html>
                """.trimIndent() to "text/html")

                url.contains("nyxscans.com") && url.contains("posts") -> 200 to ("""
                    {
                      "posts": [
                        {"id": 31, "name": "Aristocracy", "slug": "aristocracy"},
                        {"id": 32, "postTitle": "Omniscient Reader's Viewpoint", "slug": "orv-nyx", "featuredImage": "https://nyxscans.com/orv.jpg", "isNovel": false, "totalChapters": 195}
                      ]
                    }
                """.trimIndent() to "application/json")

                url.contains("vortexscans.org") && url.contains("posts") -> 200 to ("""
                    {
                      "posts": [
                        {"id": 41, "postTitle": "Omniscient Reader's Viewpoint", "slug": "orv-vortex", "featuredImage": "https://vortexscans.org/orv.jpg", "isNovel": false, "totalChapters": 190}
                      ]
                    }
                """.trimIndent() to "application/json")

                else -> 404 to ("404" to "text/html")
            }
        }

        val allSix = curatedBuiltInSources(emptyList()).map { it.copy(enabled = true) }
        assertEquals(6, allSix.size)

        val results = fetcher.searchTitlesAcrossSources(
            sources = allSix,
            query = "Omniscient Reader’s Viewpoint",
            expandedQueries = emptyList(),
            limitPerSource = 10
        )

        assertEquals(6, results.size)
        val taxonomyLeak = setOf("Magic", "Revenge", "Nobles", "Royalty", "Aristocracy")
        results.forEach { res ->
            assertTrue("Expected ${res.sourceName} to succeed: ${res.statusMessage}", res.success)
            assertTrue(
                "Expected ${res.sourceName} to match Omniscient Reader's Viewpoint: ${res.items.map { it.title }}",
                res.items.any { it.title.contains("Omniscient Reader", ignoreCase = true) }
            )
            assertFalse(
                "Taxonomy leak found in ${res.sourceName}: ${res.items.map { it.title }}",
                res.items.any { it.title in taxonomyLeak }
            )
        }
    }

    @Test
    fun guestLocalRepository_searchAcrossAllDefaultSources_succeedsWithoutFirebaseAiBlocking() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val fetcher = mockFetcher { url ->
                when {
                    url.contains("valirscans.org") && url.contains("posts") -> 200 to ("""
                        {"posts":[{"id":55,"postTitle":"Say Ah, The Golden Spoon Is Entering","slug":"golden-spoon","featuredImage":"https://media.valirscans.org/spoon.jpg","isNovel":false,"totalChapters":70}]}
                    """.trimIndent() to "application/json")
                    url.contains("luacomic.org") && url.contains("api") -> 200 to ("""
                        {"data":[{"id":56,"title":"The Golden Spoon","series_type":"Comic","series_slug":"the-golden-spoon","thumbnail":"https://media.luacomic.org/spoon.jpg"}]}
                    """.trimIndent() to "application/json")
                    url.contains("asurascans.com") && url.contains("name=") -> 200 to ("""
                        <html><body><a href="/series/golden-spoon-77"><img src="https://gg.asuracomic.net/spoon.jpg" alt="The Golden Spoon Returns" /></a></body></html>
                    """.trimIndent() to "text/html")
                    else -> 404 to ("404" to "text/html")
                }
            }
            val repo = GuestLocalRepository(
                guestDao = db.guestDao(),
                offlineDao = db.offlineDao(),
                fetcher = fetcher,
                aiService = GeminiAiService()
            )
            repo.ensureInitialized()

            val sources = curatedBuiltInSources(emptyList()).map { it.copy(enabled = true) }
            val outcome = repo.searchAcrossAllDefaultSources(sources = sources, query = "golden spoon")
            val groups = outcome.groups
            assertTrue("Expected matched groups from search", groups.isNotEmpty())
            assertTrue(
                "Expected Valirscan candidate to appear in grouped results",
                groups.flatMap { it.candidates }.any { it.sourceName == "Valirscan" && it.title.contains("Golden Spoon") }
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun settingsBottomSheet_compactPhone_languageButtonFitsOneLineAndNoGoogleAuthUi() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppStrings provides AppStrings.EN,
                LocalReduceMotion provides true
            ) {
                HalamanTheme(darkTheme = false) {
                    SettingsBottomSheet(
                        prefs = ReaderPreferences(),
                        onDismiss = {},
                        onThemeModeChange = {},
                        onScheduleHoursChange = { _, _ -> },
                        onFontSizeChange = {},
                        onSurfaceModeChange = {},
                        onHideControlsOnScrollChange = {},
                        onSignOut = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val langBtn = composeRule.onNodeWithTag("settings_language_toggle_button")
        langBtn.assertIsDisplayed()
        composeRule.onNodeWithText("EN → ID").assertIsDisplayed()
        val bounds = langBtn.getBoundsInRoot()
        assertTrue(
            "Language button width (${bounds.right - bounds.left}) must fit 'EN → ID' cleanly without wrapping",
            (bounds.right - bounds.left) >= 88.dp
        )
        assertTrue(
            "Language button height (${bounds.bottom - bounds.top}) must be >= 48dp",
            (bounds.bottom - bounds.top) >= 48.dp
        )
        composeRule.onNodeWithTag("settings_firebase_status_card").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_google_sign_in_button").assertDoesNotExist()
        composeRule.onNodeWithTag("sign_out_button").assertDoesNotExist()
    }

    @Test
    fun horizontalPagerAndFloatingNavBar_syncAcrossAllFourTabs() {
        val routes = listOf(ScreenRoute.Home, ScreenRoute.Explorer, ScreenRoute.Library, ScreenRoute.Profile)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppStrings provides AppStrings.ID,
                LocalReduceMotion provides true
            ) {
                HalamanTheme(darkTheme = false) {
                    val pagerState = rememberPagerState(initialPage = 0, pageCount = { routes.size })
                    val scope = rememberCoroutineScope()
                    val fraction = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 3f)
                    Column(modifier = Modifier.fillMaxSize()) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_tabs_pager")
                        ) { page ->
                            Box(modifier = Modifier.fillMaxSize()) {
                                Text(text = "Tab_$page", modifier = Modifier.testTag("tab_page_$page"))
                            }
                        }
                        FloatingBottomNavBar(
                            currentRoute = routes[pagerState.currentPage],
                            selectedTabFraction = fraction,
                            onNavigate = { dest ->
                                val idx = routes.indexOfFirst { it::class == dest::class }
                                if (idx >= 0) {
                                    scope.launch { pagerState.scrollToPage(idx) }
                                }
                            }
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_page_0").assertIsDisplayed()

        // Swipe left moves Beranda -> Jelajah smoothly
        composeRule.onNodeWithTag("test_tabs_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_page_1").assertIsDisplayed()

        // Clicking Profil jumps directly to Tab_3
        composeRule.onNodeWithTag("nav_profile").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_page_3").assertIsDisplayed()

        // Clicking Pustaka moves to Tab_2
        composeRule.onNodeWithTag("nav_library").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_page_2").assertIsDisplayed()
    }
}
