package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppStrings
import com.example.core.InterceptedJsonPayload
import com.example.core.LocalAppStrings
import com.example.core.WebViewPageSnapshot
import com.example.core.WebViewSnapshotProvider
import com.example.data.local.HalamanDatabase
import com.example.data.model.AdapterType
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterSummary
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ReaderPreferences
import com.example.data.model.SourceDiagnosticProbeResult
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.HalamanRepository
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.ReaderSessionState
import kotlinx.coroutines.runBlocking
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
class FrontendScanlationAuditUiTest {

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
        val contentType: String = "application/json"
    )

    private fun buildFetcher(
        webViewProvider: WebViewSnapshotProvider? = null,
        handler: (String) -> MockReply
    ): MultiSourceFetcher {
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
            client = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            webViewSnapshotProvider = webViewProvider
        )
    }

    private fun allSixSources(): List<ManhwaSource> = DefaultSourcesCatalog.ALL.map { seed ->
        ManhwaSource(
            id = seed.id,
            name = seed.name,
            baseUrl = seed.baseUrl,
            adapterType = seed.adapter.name,
            enabled = true
        )
    }

    private fun buildSixSourceFetcher(asuraWidgetOnly: Boolean = false, asuraBlocked: Boolean = false): MultiSourceFetcher {
        val asuraCatalogHtml = """
            <html><body>
              <script>self.__next_f.push([1,"{\"title\":\"The Necromancer Who Spares No Extras\",\"slug\":\"necromancer-extras\",\"thumbnail\":\"https://gg.asuracomic.net/storage/media/901/cover-necromancer.webp\"}"])</script>
            </body></html>
        """.trimIndent()

        val asuraSeriesHtml = """
            <html><body>
              <a href="/series/necromancer-extras/chapter/225">Chapter 225</a>
              <a href="/series/necromancer-extras/chapter/224">Chapter 224</a>
            </body></html>
        """.trimIndent()

        val asuraChapterWidgetsHtml = """
            <header class="site-header">
              <img src="https://gg.asuracomic.net/storage/media/logo-asura.png" alt="Asura Logo" />
            </header>
            <div class="announcement-gacha promo-banner">
              <img src="https://gg.asuracomic.net/storage/media/promo-goldengacha.webp" alt="GoldenGacha" />
            </div>
            <div class="carousel">
              <a href="/series/my-girlfriend-returned-as-a-dragon">
                <img src="https://gg.asuracomic.net/storage/media/102/conversions/dragon-girl-optimized.webp" alt="Dragon Girl" />
              </a>
            </div>
            <aside class="trending-novels">
              <h3>Trending Novels</h3>
              <a href="/novel/i-became-the-first-prince">
                <img src="https://gg.asuracomic.net/storage/media/103/conversions/first-prince-optimized.webp" alt="I Became the First Prince" />
              </a>
              <a href="/novel/solo-swordmaster">
                <img src="https://gg.asuracomic.net/storage/media/104/conversions/solo-swordmaster-optimized.webp" alt="Solo Swordmaster" />
              </a>
            </aside>
        """.trimIndent()

        val asuraChapterRealHtml = if (asuraWidgetOnly) {
            "<html><body>$asuraChapterWidgetsHtml</body></html>"
        } else {
            """
            <html><body>
              $asuraChapterWidgetsHtml
              <script>
                self.__next_f.push([1,"{\"pages\":[{\"order\":1,\"url\":\"https://gg.asuracomic.net/storage/media/555/conversions/panel-01-optimized.webp\"},{\"order\":2,\"url\":\"https://gg.asuracomic.net/storage/media/555/conversions/panel-02-optimized.webp\"},{\"order\":3,\"url\":\"https://gg.asuracomic.net/storage/media/555/conversions/panel-03-optimized.webp\"}]}"])
              </script>
            </body></html>
            """.trimIndent()
        }

        return buildFetcher { url ->
            when {
                // 1. Asurascan
                url.contains("asura") && asuraBlocked ->
                    MockReply("<html><title>Just a moment...</title>cf-chl-bypass</html>", code = 403, contentType = "text/html")
                url.contains("asura") && url.contains("/chapter/225") ->
                    MockReply(asuraChapterRealHtml, contentType = "text/html")
                url.contains("asura") && url.contains("/series/necromancer-extras") ->
                    MockReply(asuraSeriesHtml, contentType = "text/html")
                url.contains("asura") && url.contains("/series?") ->
                    MockReply(asuraCatalogHtml, contentType = "text/html")

                // 2. Luacomic (HeanCMS)
                url.startsWith("https://api.luacomic.org/query") ->
                    MockReply("""{"data":[{"id":11,"title":"Lua Chronicle","series_type":"Comic","series_slug":"lua-chronicle","thumbnail":"uploads/series/lua.jpg","total_chapters":10}]}""")
                url.startsWith("https://api.luacomic.org/series/lua-chronicle") ->
                    MockReply("""{"id":11,"chapters":[{"id":1010,"chapter_name":"Chapter 10","chapter_slug":"chapter-10","chapter_number":10}]}""")
                url.startsWith("https://api.luacomic.org/chapter/lua-chronicle/chapter-10") ->
                    MockReply("""{"chapter":{"chapter_data":{"images":[{"image_url":"https://media.luacomic.org/uploads/ch10/01.jpg"},{"image_url":"https://media.luacomic.org/uploads/ch10/02.jpg"},{"image_url":"https://media.luacomic.org/uploads/ch10/03.jpg"}]}}}""")

                // 3. Valirscan (HeanCMS + nested data.post + paginated chapter query)
                url.startsWith("https://valirscans.org/api/query") || url.startsWith("https://api.valirscans.org/query") ->
                    MockReply("""{"data":[{"id":77,"title":"Valir Knight","series_type":"Manhwa","series_slug":"valir-knight","thumbnail":"uploads/series/valir.jpg","total_chapters":5}]}""")
                url.startsWith("https://api.valirscans.org/series/valir-knight") ->
                    MockReply("""{"data":{"post":{"id":77,"title":"Valir Knight"}}}""")
                url.startsWith("https://api.valirscans.org/chapter/query") ->
                    MockReply("""{"data":[{"id":7705,"chapter_name":"Chapter 5","chapter_slug":"chapter-5","chapter_number":5}]}""")
                url.contains("valirscans.org") && url.contains("chapter-5") ->
                    MockReply("""{"images":["https://media.valirscans.org/uploads/ch5/p1.webp","https://media.valirscans.org/uploads/ch5/p2.webp","https://media.valirscans.org/uploads/ch5/p3.webp"]}""")

                // 4. Nyxscan (IkenCMS + altTitles + chapterNum)
                url.startsWith("https://nyxscans.com/api/posts") ->
                    MockReply("""{"posts":[{"id":88,"postTitle":"Nyx Blade","alternative_names":"Pedang Malam Nyx","slug":"nyx-blade","featuredImage":"https://cdn.nyxscans.com/cover.jpg","isNovel":false,"totalChapters":12}]}""")
                url.startsWith("https://nyxscans.com/api/series/nyx-blade") ->
                    MockReply("""{"post":{"id":88,"postTitle":"Nyx Blade"}}""")
                url.startsWith("https://nyxscans.com/api/chapters") ->
                    MockReply("""{"chapters":[{"id":8812,"title":"Chapter 12","slug":"chapter-12","chapterNum":12}]}""")
                url.contains("nyxscans.com") && url.contains("chapter-12") ->
                    MockReply("""{"images":["https://cdn.nyxscans.com/ch12/01.webp","https://cdn.nyxscans.com/ch12/02.webp","https://cdn.nyxscans.com/ch12/03.webp"]}""")

                // 5. Vortexscan (IkenCMS + storage.vortexscans.org relative media paths)
                url.startsWith("https://api.vortexscans.org/api/posts") ->
                    MockReply("""{"posts":[{"id":99,"postTitle":"Vortex Sovereign","slug":"vortex-sovereign","featuredImage":"uploads/series/vortex.jpg","isNovel":false,"totalChapters":8}]}""")
                url.startsWith("https://api.vortexscans.org/api/chapters") ->
                    MockReply("""{"chapters":[{"id":9908,"title":"Chapter 8","slug":"chapter-8","chapterNum":8}]}""")
                url.startsWith("https://api.vortexscans.org/series/vortex-sovereign") ->
                    MockReply("""{"post":{"id":99}}""")
                url.contains("vortexscans.org") && url.contains("chapter-8") ->
                    MockReply("""{"images":["uploads/ch8/01.webp","uploads/ch8/02.webp","uploads/ch8/03.webp"]}""")

                // 6. MangaDex API
                url.startsWith("https://api.mangadex.org/manga?") ->
                    MockReply("""{"data":[{"id":"md-series-1","type":"manga","attributes":{"title":{"en":"MD Dawn"},"description":{"en":"Desc"},"status":"ongoing","lastChapter":"2","tags":[{"attributes":{"name":{"en":"Action"}}}]},"relationships":[{"type":"cover_art","attributes":{"fileName":"cover.jpg"}}]}]}""")
                url.startsWith("https://api.mangadex.org/manga/md-series-1/feed") ->
                    MockReply("""{"total":2,"data":[{"id":"ch-md-ext","attributes":{"chapter":"2","translatedLanguage":"en","title":"External Official","pages":0,"externalUrl":"https://mangaplus.shueisha.co.jp/viewer/123"}},{"id":"ch-md-1","attributes":{"chapter":"1","translatedLanguage":"id","title":"Bab 1","pages":3}}]}""")
                url.startsWith("https://api.mangadex.org/at-home/server/ch-md-1") ->
                    MockReply("""{"baseUrl":"https://uploads.mangadex.org","chapter":{"hash":"abc123","dataSaver":["1.jpg","2.jpg","3.jpg"]}}""")

                else -> MockReply("{}", code = 404, contentType = "text/html")
            }
        }
    }

    @Test
    fun `asurascan chapter 225 loads only real comic panels and strips trending novels widgets in ReaderScreen`() = runTest {
        val fetcher = buildSixSourceFetcher(asuraWidgetOnly = false)
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val item = ManhwaItem(
            id = "m_asura_225",
            title = "The Necromancer Who Spares No Extras",
            coverUrl = "https://gg.asuracomic.net/storage/media/901/cover-necromancer.webp",
            sourceNames = listOf("Asurascan"),
            sourceUrls = listOf("https://asuracomic.net/series/necromancer-extras"),
            totalChapters = 225
        )
        val chapters = repo.loadChaptersForManhwa(item, preferredLanguage = "id")
        val ch225 = chapters.first { it.number == 225.0 }
        assertTrue(
            "Expected Asura slash URL /chapter/225, got: ${ch225.externalUrl}",
            ch225.externalUrl.endsWith("/chapter/225")
        )

        val result = repo.loadChapterPagesDetailed(item, ch225)
        assertEquals(ChapterAccessStatus.OK, result.status)
        assertEquals(3, result.pages.size)
        assertTrue(result.pages.all { it.imageUrl!!.contains("/555/conversions/panel-") })
        assertFalse(result.pages.any { it.imageUrl!!.contains("goldengacha", true) })
        assertFalse(result.pages.any { it.imageUrl!!.contains("first-prince", true) })
        assertFalse(result.pages.any { it.imageUrl!!.contains("solo-swordmaster", true) })
        assertFalse(result.pages.any { it.imageUrl!!.contains("dragon-girl", true) })

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    ReaderScreen(
                        readerState = ReaderSessionState(
                            manhwa = item,
                            chapters = chapters,
                            activeChapter = ch225,
                            pages = result.pages,
                            accessStatus = result.status
                        ),
                        prefs = ReaderPreferences(appLanguage = "id"),
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_show_controls_pill").assertIsDisplayed()
        composeTestRule.onNodeWithText("1/3").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_empty_card").assertDoesNotExist()
    }

    @Test
    fun `widget-only Asurascan page rejects promo and novel images and offers Mode WebView in ReaderScreen`() = runTest {
        val fetcher = buildSixSourceFetcher(asuraWidgetOnly = true)
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val item = ManhwaItem(
            id = "m_asura_widget",
            title = "The Necromancer Who Spares No Extras",
            coverUrl = "https://gg.asuracomic.net/storage/media/901/cover-necromancer.webp",
            sourceNames = listOf("Asurascan"),
            sourceUrls = listOf("https://asuracomic.net/series/necromancer-extras")
        )
        val ch225 = ChapterSummary(
            id = "ch_225",
            manhwaId = item.id,
            number = 225.0,
            title = "Chapter 225",
            sourceName = "Asurascan",
            externalUrl = "https://asuracomic.net/series/necromancer-extras/chapter/225"
        )
        val result = repo.loadChapterPagesDetailed(item, ch225)
        assertEquals(ChapterAccessStatus.EMPTY, result.status)
        assertTrue(result.pages.isEmpty())
        assertTrue("Expected filtered widget count >= 4, got ${result.filteredNoiseCount}", result.filteredNoiseCount >= 4)
        assertTrue(result.message.contains("promo/widget", ignoreCase = true))

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    ReaderScreen(
                        readerState = ReaderSessionState(
                            manhwa = item,
                            chapters = listOf(ch225),
                            activeChapter = ch225,
                            pages = result.pages,
                            accessStatus = result.status,
                            accessMessage = result.message
                        ),
                        prefs = ReaderPreferences(appLanguage = "id"),
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_empty_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("promo/widget", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_open_webview_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `all 6 scanlation adapters pass live 3-stage probe and drive Settings live source tester UI`() = runTest {
        val fetcher = buildSixSourceFetcher()
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val sources = allSixSources()

        val probeBySource = mutableMapOf<String, SourceDiagnosticProbeResult>()
        for (src in sources) {
            val probe = repo.runLiveSourceDiagnostic(src, preferredLang = "id")
            probeBySource[src.id] = probe
            assertTrue("${src.name} catalog failed: ${probe.catalogNote}", probe.catalogOk)
            assertTrue("${src.name} chapters failed: ${probe.chaptersNote}", probe.chaptersOk)
            assertTrue("${src.name} pages failed: ${probe.pagesNote}", probe.pagesOk)
            assertEquals("${src.name} expected 3 panels", 3, probe.pageCount)
        }

        // Verify Vortexscan resolved relative image path to storage.vortexscans.org CDN
        val vortexChapters = fetcher.fetchGenericWebsiteChapters(
            manhwaId = "vortex_1",
            seriesUrl = "https://vortexscans.org/series/vortex-sovereign",
            sourceName = "Vortexscan"
        )
        val vortexPages = fetcher.fetchGenericChapterPagesDetailed(vortexChapters.first().externalUrl)
        assertEquals(ChapterAccessStatus.OK, vortexPages.status)
        assertTrue(vortexPages.pages.first().imageUrl!!.startsWith("https://storage.vortexscans.org/"))

        // Verify Nyxscan non-lightweight search matches altTitles
        val nyxSearch = fetcher.fetchFromSource(
            source = sources.first { it.id == "src_nyxscan" },
            query = "Pedang Malam",
            lightweightSearch = false
        )
        assertTrue(nyxSearch.success)
        assertEquals(1, nyxSearch.items.size)

        // Drive live source tester UI inside SettingsBottomSheet
        composeTestRule.setContent {
            var currentProbe by remember { mutableStateOf<SourceDiagnosticProbeResult?>(null) }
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
                        sources = sources,
                        liveProbeResult = currentProbe,
                        onRunLiveSourceTest = { src ->
                            currentProbe = probeBySource[src.id]
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_diagnostics_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("probe_source_chip_src_vortexscan").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("settings_run_live_probe_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_live_probe_result").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Hasil Uji: Vortexscan", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("1. Daftar Judul", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("3. Halaman Isi Komik", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("3 halaman komik berhasil dimuat", substring = true).assertIsDisplayed()
    }

    @Test
    fun `cloudflare blocked probe offers WebView verification button and invokes handler`() {
        val fetcher = buildSixSourceFetcher(asuraBlocked = true)
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val sources = allSixSources()
        val asuraSource = sources.first { it.id == "src_asurascan" }
        val probe = runBlocking { repo.runLiveSourceDiagnostic(asuraSource, preferredLang = "id") }
        assertFalse(probe.catalogOk)
        assertEquals(ChapterAccessStatus.BLOCKED, probe.accessStatus)

        var webViewOpenedFor = ""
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
                        sources = sources,
                        liveProbeResult = probe,
                        onOpenSourceWebView = { src -> webViewOpenedFor = src.name }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_diagnostics_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_probe_open_webview_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("Asurascan", webViewOpenedFor)
    }

    @Test
    fun `MangaDex external chapter with zero pages routes cleanly to Mode WebView prompt in ReaderScreen`() = runTest {
        val fetcher = buildSixSourceFetcher()
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val item = ManhwaItem(
            id = "m_md_ext",
            externalId = "md-series-1",
            title = "MD Dawn",
            sourceNames = listOf("MangaDex API"),
            sourceUrls = listOf("https://mangadex.org/title/md-series-1")
        )
        val chapters = repo.loadChaptersForManhwa(item, preferredLanguage = "id")
        val extChapter = chapters.first { it.number == 2.0 }
        assertEquals("https://mangaplus.shueisha.co.jp/viewer/123", extChapter.externalUrl)

        val result = repo.loadChapterPagesDetailed(item, extChapter)
        assertEquals(ChapterAccessStatus.EMPTY, result.status)
        assertTrue(result.message.contains("situs resmi eksternal", ignoreCase = true))

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    ReaderScreen(
                        readerState = ReaderSessionState(
                            manhwa = item,
                            chapters = chapters,
                            activeChapter = extChapter,
                            pages = result.pages,
                            accessStatus = result.status,
                            accessMessage = result.message
                        ),
                        prefs = ReaderPreferences(appLanguage = "id"),
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_empty_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("eksternal", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_open_webview_button").assertIsDisplayed()
    }

    @Test
    fun `Valirscan HTTP 404 on old API endpoints recovers via direct HTML catalog fallback`() = runTest {
        val valirHtmlCatalog = """
            <html><body>
              <a href="/series/for-my-derelict-favorite">
                <img src="/_next/image?url=https%3A%2F%2Fmedia.valirscans.org%2Fuploads%2Fseries%2Fderelict.webp&w=640" alt="For My Derelict Favorite" />
                <span>For My Derelict Favorite</span>
              </a>
            </body></html>
        """.trimIndent()
        val valirSeriesHtml = """
            <html><body>
              <a href="/series/for-my-derelict-favorite/chapter-14">Chapter 14</a>
            </body></html>
        """.trimIndent()
        val valirChapterHtml = """
            <html><body>
              <img src="https://media.valirscans.org/uploads/ch14/p01.webp" />
              <img src="https://media.valirscans.org/uploads/ch14/p02.webp" />
              <img src="https://media.valirscans.org/uploads/ch14/p03.webp" />
            </body></html>
        """.trimIndent()

        val fetcher = buildFetcher { url ->
            when {
                url == "https://valirscans.org/series?page=1" || url == "https://valirscans.org/series" ->
                    MockReply(valirHtmlCatalog, contentType = "text/html")
                url == "https://valirscans.org/series/for-my-derelict-favorite" ->
                    MockReply(valirSeriesHtml, contentType = "text/html")
                url == "https://valirscans.org/series/for-my-derelict-favorite/chapter-14" ->
                    MockReply(valirChapterHtml, contentType = "text/html")
                else -> MockReply("""{"message":"Not Found"}""", code = 404)
            }
        }
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val valir = allSixSources().first { it.id == "src_valirscan" }
        val probe = repo.runLiveSourceDiagnostic(valir, preferredLang = "id")

        assertTrue("Expected Valirscan HTML catalog fallback success: ${probe.catalogNote}", probe.catalogOk)
        assertTrue("Expected Valirscan chapters success: ${probe.chaptersNote}", probe.chaptersOk)
        assertTrue("Expected Valirscan pages success: ${probe.pagesNote}", probe.pagesOk)
        assertEquals(3, probe.pageCount)
    }

    @Test
    fun `Valirscan total 404 recovers via background WebView JSON and DOM interception and displays in Settings UI`() = runTest {
        val mockWebViewProvider = WebViewSnapshotProvider { url, _ ->
            when {
                url.startsWith("https://valirscans.org") && !url.contains("/chapter-") ->
                    if (url.contains("/series/comic/golden-spoon") || url.contains("/series/golden-spoon")) {
                        WebViewPageSnapshot(
                            finalUrl = url,
                            renderedHtml = """<html><body><a href="/series/comic/golden-spoon/chapter-12">Chapter 12</a></body></html>"""
                        )
                    } else {
                        WebViewPageSnapshot(
                            finalUrl = url,
                            interceptedJson = listOf(
                                InterceptedJsonPayload(
                                    url = "https://valirscans.org/api/v2/catalog",
                                    body = """{"data":[{"id":501,"title":"Golden Spoon","series_type":"Comic","series_slug":"golden-spoon","thumbnail":"uploads/series/golden.webp","total_chapters":12}]}"""
                                )
                            )
                        )
                    }
                url.contains("golden-spoon") && url.contains("chapter-12") ->
                    WebViewPageSnapshot(
                        finalUrl = url,
                        interceptedJson = listOf(
                            InterceptedJsonPayload(
                                url = "https://valirscans.org/api/v2/chapter/golden-spoon/chapter-12",
                                body = """{"images":["https://media.valirscans.org/uploads/ch12/01.webp","https://media.valirscans.org/uploads/ch12/02.webp","https://media.valirscans.org/uploads/ch12/03.webp"]}"""
                            )
                        )
                    )
                else -> null
            }
        }
        val fetcher = buildFetcher(webViewProvider = mockWebViewProvider) { url ->
            if (url == "https://valirscans.org/series/comic/golden-spoon" || url == "https://valirscans.org/series/golden-spoon") {
                MockReply("""<html><body><div id="__next">Loading chapters...</div></body></html>""", code = 200, contentType = "text/html")
            } else {
                MockReply("""{"message":"Not Found"}""", code = 404)
            }
        }
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val sources = allSixSources()
        val valir = sources.first { it.id == "src_valirscan" }
        val probe = repo.runLiveSourceDiagnostic(valir, preferredLang = "id")

        assertTrue("Expected WebView interceptor catalog ok: ${probe.catalogNote}", probe.catalogOk)
        assertTrue("Expected WebView interceptor chapters ok: ${probe.chaptersNote}", probe.chaptersOk)
        assertTrue("Expected WebView interceptor pages ok: ${probe.pagesNote}", probe.pagesOk)
        assertEquals(3, probe.pageCount)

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
                        sources = sources,
                        liveProbeResult = probe
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_diagnostics_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_live_probe_result").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Hasil Uji: Valirscan").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("3. Halaman Isi Komik: 3 halaman komik berhasil dimuat", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `Asurascan Early Access newest chapter skips to nearest free chapter and ignores navbar Asura plus banner`() = runTest {
        val asuraCatalog = """
            <html><body>
              <a href="/comics/murim-login-6e0e08db">
                <img src="https://gg.asuracomic.net/storage/media/701/cover-murim.webp" alt="Murim Login" />
                <span>Murim Login</span>
              </a>
            </body></html>
        """.trimIndent()
        val asuraSeries = """
            <html><body>
              <a href="/comics/murim-login-6e0e08db/chapter/226">Chapter 226</a>
              <a href="/comics/murim-login-6e0e08db/chapter/225">Chapter 225</a>
            </body></html>
        """.trimIndent()
        val asuraCh226Paywalled = """
            <html><body>
              <main>
                <div class="paywall-banner">
                  <h3>This chapter is exclusive to Asura+ Early Access members.</h3>
                  <p>Purchase this chapter with 20 coins or wait 6 hours.</p>
                </div>
              </main>
            </body></html>
        """.trimIndent()
        val asuraCh225FreeWithNavbarPromo = """
            <html><body>
              <header>
                <a href="/plus">Upgrade Asura+ Early Access members only</a>
                <img src="https://gg.asuracomic.net/storage/media/logo-asura.png" alt="Logo" />
              </header>
              <script>
                self.__next_f.push([1,"{\"pages\":[{\"url\":\"https://gg.asuracomic.net/storage/media/888/panel-1.webp\"},{\"url\":\"https://gg.asuracomic.net/storage/media/888/panel-2.webp\"},{\"url\":\"https://gg.asuracomic.net/storage/media/888/panel-3.webp\"}]}"])
              </script>
            </body></html>
        """.trimIndent()

        val fetcher = buildFetcher { url ->
            when {
                url.contains("/series?") -> MockReply(asuraCatalog, contentType = "text/html")
                url.endsWith("/comics/murim-login-6e0e08db") -> MockReply(asuraSeries, contentType = "text/html")
                url.endsWith("/chapter/226") -> MockReply(asuraCh226Paywalled, contentType = "text/html")
                url.endsWith("/chapter/225") -> MockReply(asuraCh225FreeWithNavbarPromo, contentType = "text/html")
                else -> MockReply("404", code = 404, contentType = "text/html")
            }
        }
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)
        val asura = allSixSources().first { it.id == "src_asurascan" }

        // Direct chapter 225 check must NOT false-trigger paywall from <header> Asura+ promo
        val ch225Res = fetcher.fetchGenericChapterPagesDetailed("https://asuracomic.net/comics/murim-login-6e0e08db/chapter/225")
        assertEquals(ChapterAccessStatus.OK, ch225Res.status)
        assertEquals(3, ch225Res.pages.size)

        // Diagnostic probe must auto-skip paywalled Ch 226 and verify free Ch 225 cleanly
        val probe = repo.runLiveSourceDiagnostic(asura, preferredLang = "id")
        assertTrue(probe.catalogOk)
        assertTrue(probe.chaptersOk)
        assertTrue("Expected auto-skip to Ch 225 to succeed: ${probe.pagesNote}", probe.pagesOk)
        assertEquals(3, probe.pageCount)
        assertTrue(probe.pagesNote.contains("otomatis menguji", ignoreCase = true))
        assertTrue(probe.pagesNote.contains("halaman komik", ignoreCase = true))
    }
}

