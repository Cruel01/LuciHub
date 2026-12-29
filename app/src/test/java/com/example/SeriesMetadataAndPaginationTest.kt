package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.model.AdapterType
import com.example.data.model.ChapterCountKind
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.formatChapterCountLabel
import com.example.data.network.MultiSourceFetcher
import com.example.ui.screens.ExplorerScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SeriesMetadataAndPaginationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildMockFetcher(
        handler: (url: String) -> Pair<Int, Pair<String, String>>
    ): MultiSourceFetcher {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val (code, contentAndType) = handler(url)
            val (body, contentType) = contentAndType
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

    private fun buildChapterJsonPage(startChapter: Int, count: Int): String {
        val items = (0 until count).joinToString(",") { idx ->
            val num = startChapter - idx
            """{"id":$num,"chapter_name":"Chapter $num","chapter_number":"$num","chapter_slug":"chapter-$num"}"""
        }
        return """{"data":[$items]}"""
    }

    @Test
    fun `ManhwaStatus parseFromText maps known values and defaults unknown cleanly`() {
        assertEquals(ManhwaStatus.COMPLETED, ManhwaStatus.parseFromText("Completed"))
        assertEquals(ManhwaStatus.COMPLETED, ManhwaStatus.parseFromText("complete"))
        assertEquals(ManhwaStatus.COMPLETED, ManhwaStatus.parseFromText("FINISHED"))
        assertEquals(ManhwaStatus.COMPLETED, ManhwaStatus.parseFromText("Tamat"))
        assertEquals(ManhwaStatus.ONGOING, ManhwaStatus.parseFromText("Ongoing"))
        assertEquals(ManhwaStatus.ONGOING, ManhwaStatus.parseFromText("Publishing"))
        assertEquals(ManhwaStatus.ONGOING, ManhwaStatus.parseFromText("Berlanjut"))
        assertEquals(ManhwaStatus.HIATUS, ManhwaStatus.parseFromText("On Hiatus"))
        assertEquals(ManhwaStatus.UNKNOWN, ManhwaStatus.parseFromText(""))
        assertEquals(ManhwaStatus.UNKNOWN, ManhwaStatus.parseFromText(null))
        assertEquals(ManhwaStatus.UNKNOWN, ManhwaStatus.parseFromText("???"))
    }

    @Test
    fun `formatChapterCountLabel distinguishes reported, loaded, partial, and unknown`() {
        assertEquals("125 bab dilaporkan situs", formatChapterCountLabel(125L, ChapterCountKind.REPORTED, isEn = false))
        assertEquals("125 bab berhasil dimuat", formatChapterCountLabel(125L, ChapterCountKind.LOADED, isEn = false))
        assertEquals("Sedikitnya 100 bab", formatChapterCountLabel(100L, ChapterCountKind.PARTIAL_AT_LEAST, isEn = false))
        assertEquals("Jumlah bab belum diketahui", formatChapterCountLabel(0L, ChapterCountKind.UNKNOWN, isEn = false))
        assertEquals("Jumlah bab belum diketahui", formatChapterCountLabel(12L, ChapterCountKind.UNKNOWN, isEn = false))

        assertEquals("125 ch reported", formatChapterCountLabel(125L, ChapterCountKind.REPORTED, isEn = true))
        assertEquals("125 ch loaded", formatChapterCountLabel(125L, ChapterCountKind.LOADED, isEn = true))
        assertEquals("At least 100 ch", formatChapterCountLabel(100L, ChapterCountKind.PARTIAL_AT_LEAST, isEn = true))
        assertEquals("Chapter count unknown", formatChapterCountLabel(0L, ChapterCountKind.UNKNOWN, isEn = true))
    }

    @Test
    fun `ValirScan pagination fetches all 125 chapters across 100 plus 25 pages without meta last_page`() = runTest {
        val pageCalls = mutableListOf<String>()
        val fetcher = buildMockFetcher { url ->
            when {
                url.contains("valirscans.org/api/series/") -> {
                    200 to ("""{"id":777,"title":"Say Ah, The Golden Spoon Is Entering","status":"Completed"}""" to "application/json")
                }
                url.contains("valirscans.org/api/chapter/query") -> {
                    pageCalls.add(url)
                    when {
                        url.contains("page=1&") -> 200 to (buildChapterJsonPage(125, 100) to "application/json")
                        url.contains("page=2&") -> 200 to (buildChapterJsonPage(25, 25) to "application/json")
                        else -> 200 to ("""{"data":[]}""" to "application/json")
                    }
                }
                else -> 404 to ("""{"error":"not found"}""" to "application/json")
            }
        }

        val result = fetcher.fetchGenericWebsiteChaptersDetailed(
            manhwaId = "m1",
            seriesUrl = "https://valirscans.org/series/say-ah-golden-spoon",
            sourceName = "Valirscan"
        )
        assertEquals("Expected all 125 unique chapters across 2 pages", 125, result.chapters.size)
        assertTrue("Expected same-origin ValirScan chapter endpoint first", pageCalls.first().contains("valirscans.org/api/chapter/query"))
        assertEquals(2, pageCalls.size)
    }

    @Test
    fun `ValirScan pagination stops on repeated page fingerprint`() = runTest {
        val calls = AtomicInteger(0)
        val fetcher = buildMockFetcher { url ->
            when {
                url.contains("valirscans.org/api/series/") -> {
                    200 to ("""{"id":888,"title":"Loop Series"}""" to "application/json")
                }
                url.contains("valirscans.org/api/chapter/query") -> {
                    calls.incrementAndGet()
                    // Server ignores page parameter and repeats identical first 100 chapters
                    200 to (buildChapterJsonPage(100, 100) to "application/json")
                }
                else -> 404 to ("""{}""" to "application/json")
            }
        }

        val result = fetcher.fetchGenericWebsiteChaptersDetailed(
            manhwaId = "m2",
            seriesUrl = "https://valirscans.org/series/loop-series",
            sourceName = "Valirscan"
        )
        assertEquals(100, result.chapters.size)
        assertEquals("Must stop immediately after detecting repeated page fingerprint on page 2", 2, calls.get())
    }

    @Test
    fun `ValirScan pagination respects 30 page safety cap`() = runTest {
        val calls = AtomicInteger(0)
        val fetcher = buildMockFetcher { url ->
            when {
                url.contains("valirscans.org/api/series/") -> {
                    200 to ("""{"id":999,"title":"Endless Series"}""" to "application/json")
                }
                url.contains("valirscans.org/api/chapter/query") -> {
                    val pageNum = Regex("""page=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
                    calls.incrementAndGet()
                    200 to (buildChapterJsonPage(5000 - (pageNum - 1) * 100, 100) to "application/json")
                }
                else -> 404 to ("""{}""" to "application/json")
            }
        }

        val result = fetcher.fetchGenericWebsiteChaptersDetailed(
            manhwaId = "m3",
            seriesUrl = "https://valirscans.org/series/endless-series",
            sourceName = "Valirscan"
        )
        assertEquals("Safety cap must stop at 30 pages", 30, calls.get())
        assertEquals("Chapter list is capped at 2000 sorted entries", 2000, result.chapters.size)
    }

    @Test
    fun `parseSeriesMetadataFromHtml never fabricates ongoing or chapters and extracts real values`() {
        val fetcher = buildMockFetcher { 404 to ("" to "text/html") }
        val source = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )

        val bare = fetcher.parseSeriesMetadataFromHtml(
            "<html><head><title>Test</title></head><body>Hello</body></html>",
            "https://valirscans.org/series/test",
            source
        )
        assertTrue(bare != null)
        assertEquals(ManhwaStatus.UNKNOWN, bare!!.status)
        assertEquals(0L, bare.totalChapters)
        assertEquals(ChapterCountKind.UNKNOWN, bare.chapterCountKind)

        val richHtml = """
            <html>
              <head>
                <meta property="og:image" content="https://cdn.valirscans.org/golden-spoon.webp" />
                <script>self.__next_f.push([1,"{\"featuredImage\":{\"url\":\"https://cdn.valirscans.org/golden-spoon.webp\"},\"status\":\"Completed\",\"totalChapters\":125}"])</script>
              </head>
              <body><h1>Say Ah, The Golden Spoon Is Entering</h1><span>Status: Tamat</span></body>
            </html>
        """.trimIndent()
        val rich = fetcher.parseSeriesMetadataFromHtml(
            richHtml,
            "https://valirscans.org/series/say-ah-golden-spoon",
            source
        )
        assertTrue(rich != null)
        assertEquals("https://cdn.valirscans.org/golden-spoon.webp", rich!!.coverUrl)
        assertEquals(ManhwaStatus.COMPLETED, rich.status)
        assertEquals(125L, rich.totalChapters)
        assertEquals(ChapterCountKind.REPORTED, rich.chapterCountKind)
    }

    @Test
    fun `generic json catalog never uses freeChapters length as total chapters`() = runTest {
        val json = """
            {
              "data": [
                {
                  "id": "s1",
                  "slug": "say-ah-golden-spoon",
                  "title": "Say Ah, The Golden Spoon Is Entering",
                  "status": "Completed",
                  "thumbnail": "https://cdn.valirscans.org/spoon.jpg",
                  "freeChapters": [
                    {"number": 125},
                    {"number": 124},
                    {"number": 123}
                  ]
                }
              ]
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            if (url.contains("api.valirscans.org") || url.contains("/api/")) {
                200 to (json to "application/json")
            } else {
                404 to ("" to "text/html")
            }
        }
        val source = ManhwaSource(
            id = "src_custom_json",
            name = "CustomValir",
            baseUrl = "https://valirscans.org/api/query",
            adapterType = AdapterType.CUSTOM_JSON.name,
            enabled = true
        )
        val res = fetcher.searchTitlesAcrossSources(listOf(source), "spoon", limitPerSource = 5).first()
        assertTrue(res.success)
        assertEquals(1, res.items.size)
        assertEquals(ManhwaStatus.COMPLETED, res.items.first().status)
        assertEquals("freeChapters.length must never be used as totalChapters", 0L, res.items.first().totalChapters)
        assertEquals(ChapterCountKind.UNKNOWN, res.items.first().chapterCountKind)
    }

    @Test
    fun `HTML catalog extracts CSS background-image cover from enclosing card`() = runTest {
        val html = """
            <html><body>
              <div class="series-card" style="background-image: url('https://cdn.example.test/bg-cover.jpg')">
                <a href="/series/golden-spoon">Say Ah, The Golden Spoon Is Entering</a>
              </div>
            </body></html>
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            if (url.contains("/api/")) 404 to ("" to "text/html")
            else 200 to (html to "text/html")
        }
        val source = ManhwaSource(
            id = "src_html_test",
            name = "HtmlTest",
            baseUrl = "https://example.test",
            adapterType = AdapterType.AUTO_GENERAL.name,
            enabled = true
        )
        val res = fetcher.searchTitlesAcrossSources(listOf(source), "spoon", limitPerSource = 5).first()
        assertTrue(res.success)
        assertEquals(1, res.items.size)
        assertEquals("https://cdn.example.test/bg-cover.jpg", res.items.first().coverUrl)
        assertEquals(ManhwaStatus.UNKNOWN, res.items.first().status)
        assertEquals(ChapterCountKind.UNKNOWN, res.items.first().chapterCountKind)
    }

    @Test
    fun `enrichSeriesMetadata skips MangaDex and fills missing ValirScan metadata strictly from its own page`() = runTest {
        val calls = AtomicInteger(0)
        val fetcher = buildMockFetcher { url ->
            calls.incrementAndGet()
            when {
                url.contains("valirscans.org/api/series/") -> {
                    200 to (
                        """{"id":55,"title":"Say Ah, The Golden Spoon Is Entering","cover":"https://cdn.valirscans.org/real.webp","status":"Completed","chapters_count":125}"""
                            to "application/json"
                        )
                }
                else -> 404 to ("" to "text/html")
            }
        }
        val mdxSource = ManhwaSource(
            id = "src_mangadex",
            name = "MangaDex API",
            baseUrl = "https://api.mangadex.org",
            adapterType = AdapterType.MANGADEX.name,
            enabled = true
        )
        val mdxEnriched = fetcher.enrichSeriesMetadata(mdxSource, "https://mangadex.org/title/abc")
        assertNull(mdxEnriched.coverUrl)
        assertEquals("MangaDex must be skipped without HTTP calls", 0, calls.get())

        val valirSource = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val valirEnriched = fetcher.enrichSeriesMetadata(valirSource, "https://valirscans.org/series/say-ah-golden-spoon")
        assertEquals("https://cdn.valirscans.org/real.webp", valirEnriched.coverUrl)
        assertEquals(ManhwaStatus.COMPLETED, valirEnriched.status)
        assertEquals(125L, valirEnriched.totalChapters)
        assertEquals(ChapterCountKind.REPORTED, valirEnriched.chapterCountKind)
    }

    @Test
    fun `Explorer card and preview display representative status, honest chapters, domain, and 48dp Cek di Browser`() {
        val luaCandidate = SmartSearchCandidate(
            candidateId = "lua_1",
            title = "Say Ah, The Golden Spoon Is Entering",
            normalizedKey = "say ah the golden spoon is entering",
            synopsis = "Lua synopsis",
            coverUrl = "https://lua.test/cover.jpg",
            author = "Author A",
            status = ManhwaStatus.ONGOING,
            rating = 8.4,
            totalChapters = 80L,
            rawTags = listOf("Fantasy"),
            sourceId = "src_luacomic",
            sourceName = "Luacomic",
            sourceUrl = "https://luacomic.org/series/say-ah-golden-spoon",
            externalId = "lua_1",
            matchScore = 0.95,
            matchKind = MatchKind.EXACT,
            matchLabel = "Cocok Persis",
            matchTier = MatchTier.DIRECT,
            chapterCountKind = ChapterCountKind.REPORTED
        )
        val valirCandidate = SmartSearchCandidate(
            candidateId = "valir_1",
            title = "Say Ah, The Golden Spoon Is Entering",
            normalizedKey = "say ah the golden spoon is entering",
            synopsis = "Valir synopsis",
            coverUrl = "",
            author = "Author V",
            status = ManhwaStatus.COMPLETED,
            rating = 9.1,
            totalChapters = 125L,
            rawTags = listOf("Comedy"),
            sourceId = "src_valirscan",
            sourceName = "Valirscan",
            sourceUrl = "https://valirscans.org/series/say-ah-golden-spoon",
            externalId = "valir_1",
            matchScore = 1.0,
            matchKind = MatchKind.EXACT,
            matchLabel = "Cocok Persis",
            matchTier = MatchTier.DIRECT,
            chapterCountKind = ChapterCountKind.REPORTED
        )
        val group = SmartSearchGroup(
            normalizedKey = valirCandidate.normalizedKey,
            displayTitle = valirCandidate.title,
            coverUrl = "",
            genres = listOf("Comedy"),
            candidates = listOf(valirCandidate, luaCandidate),
            matchScore = 1.0,
            matchKind = MatchKind.EXACT,
            matchLabel = "Cocok Persis",
            matchTier = MatchTier.DIRECT,
            representativeCandidateId = valirCandidate.candidateId
        )

        val state = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            searchQuery = "spoon",
            smartSearchQuery = "spoon",
            smartSearchHasSearched = true,
            smartSearchResults = listOf(group)
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    Box(modifier = Modifier.size(width = 390.dp, height = 844.dp)) {
                        ExplorerScreen(
                            state = state,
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
                            onToggleSourceEnabled = { _, _ -> },
                            onSaveSmartCandidateAndOpen = {}
                        )
                    }
                }
            }
        }

        // Card reflects ONLY the representative (Valirscan) candidate
        composeTestRule.onNodeWithTag("smart_status_${group.normalizedKey}", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        assertTrue(
            "Expected card to show honest chapter count for ValirScan",
            composeTestRule.onAllNodesWithText("125 bab dilaporkan situs", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            "Expected card to display official ValirScan domain",
            composeTestRule.onAllNodesWithText("valirscans.org", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Open preview sheet for ValirScan
        composeTestRule.onNodeWithTag("smart_pick_valirscan")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("preview_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_chapter_count_label").assertIsDisplayed()
        assertEquals(
            "Expected honest chapter label on both card and preview sheet",
            2,
            composeTestRule.onAllNodesWithText("125 bab dilaporkan situs", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithText("Domain resmi: valirscans.org").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_open_browser_button")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
    }
}
