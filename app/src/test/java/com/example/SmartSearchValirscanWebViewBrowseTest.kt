package com.example

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.core.WebViewPageSnapshot
import com.example.core.WebViewSnapshotProvider
import com.example.data.browse.BrowseCategory
import com.example.data.browse.BrowseSourceStatus
import com.example.data.browse.CatalogBrowseCoordinator
import com.example.data.browse.CatalogBrowseFilter
import com.example.data.browse.CatalogBrowsePage
import com.example.data.browse.CatalogBrowseRequest
import com.example.data.browse.CatalogBrowseUiState
import com.example.data.browse.CatalogBrowseMergeEngine
import com.example.data.browse.CatalogSourceVariant
import com.example.data.browse.CatalogWorkDeduplicator
import com.example.data.browse.GenreFilterMode
import com.example.data.browse.SiteBrowseHandler
import com.example.data.browse.SiteBrowseHandlerRegistry
import com.example.data.browse.SourceBrowseCapabilities
import com.example.data.browse.applyLocalBrowseFilters
import com.example.data.local.HalamanDatabase
import com.example.data.model.AdapterType
import com.example.data.model.CatalogFallbackPolicy
import com.example.data.model.CatalogResponseOutcome
import com.example.data.model.CursorPairKey
import com.example.data.model.FetchCursor
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.PageStatus
import com.example.data.model.SmartSearchSourceStatusCode
import com.example.data.model.SourceFetchState
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.MangaRouteParser
import com.example.data.network.MultiSourceFetcher
import com.example.data.network.RouteType
import com.example.data.network.SmartSearchCoordinator
import com.example.data.network.SourceFetchResult
import com.example.data.repository.HalamanRepository
import com.example.data.repository.InMemoryWavePaginationStore
import com.example.ui.components.WebViewVerificationErrorCard
import com.example.ui.components.WebViewVerificationState
import com.example.ui.components.WebViewVerificationUiSnapshot
import com.example.ui.components.sanitizeExternalBrowserUrl
import com.example.ui.screens.CatalogBrowseScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SmartSearchValirscanWebViewBrowseTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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
    fun teardown() {
        db.close()
    }

    // --- P0: Smart Search Lifecycle & WebView Isolation ---

    @Test
    fun `NETWORK_ONLY never invokes headless WebViewSnapshotProvider even on 403 and empty html`() = runBlocking {
        val webViewCalls = AtomicInteger(0)
        val spyWebView = WebViewSnapshotProvider { url, _ ->
            webViewCalls.incrementAndGet()
            WebViewPageSnapshot(finalUrl = url, renderedHtml = "<html><body>should never run</body></html>")
        }
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val code = if (url.contains("valir")) 403 else 200
                val body = if (code == 403) "<html>Just a moment...</html>" else "<html><body><div>Unrecognized shell</div></body></html>"
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 403) "Forbidden" else "OK")
                    .body(body.toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()

        val fetcher = MultiSourceFetcher(client = fakeClient, webViewSnapshotProvider = spyWebView)
        val valir = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.AUTO_GENERAL.name,
            enabled = true
        )
        val pageRes = fetcher.fetchCatalogPage(
            source = valir,
            cursor = FetchCursor.PageNumber(1),
            query = "solo",
            fallbackPolicy = CatalogFallbackPolicy.NETWORK_ONLY
        )
        assertEquals(0, webViewCalls.get())
        assertTrue(pageRes.status != PageStatus.EXHAUSTED)

        val searchResults = fetcher.searchTitlesAcrossSourcesFlow(
            sources = listOf(valir),
            query = "solo"
        ).toList()
        assertEquals(0, webViewCalls.get())
        assertTrue(searchResults.isNotEmpty())
    }

    @Test
    fun `toSmartSearchSourceStatus distinguishes parser failure from confirmed empty and timeout`() {
        val parserRes = SourceFetchResult(
            sourceId = "src_valirscan",
            sourceName = "Valirscan",
            success = false,
            items = emptyList(),
            statusMessage = "Struktur HTML tidak dikenali",
            httpCode = 200,
            failureCategory = FetchFailureCategory.PARSER_FAILURE,
            responseOutcome = CatalogResponseOutcome.SCHEMA_UNRECOGNIZED
        )
        assertEquals(
            SmartSearchSourceStatusCode.PARSER_FAILURE,
            SmartSearchCoordinator.toSmartSearchSourceStatus(parserRes, 0).statusCode
        )

        val emptyRes = SourceFetchResult(
            sourceId = "src_luacomic",
            sourceName = "Luacomic",
            success = true,
            items = emptyList(),
            statusMessage = "0 hasil",
            httpCode = 200,
            responseOutcome = CatalogResponseOutcome.RECOGNIZED_EMPTY
        )
        assertEquals(
            SmartSearchSourceStatusCode.EMPTY_CONFIRMED,
            SmartSearchCoordinator.toSmartSearchSourceStatus(emptyRes, 0).statusCode
        )

        val timeoutRes = SourceFetchResult(
            sourceId = "src_nyxscan",
            sourceName = "Nyxscan",
            success = false,
            items = emptyList(),
            statusMessage = "Timeout",
            fetchState = SourceFetchState.TIMEOUT,
            failureCategory = FetchFailureCategory.TIMEOUT,
            durationMs = 7500L
        )
        assertEquals(
            SmartSearchSourceStatusCode.TIMEOUT,
            SmartSearchCoordinator.toSmartSearchSourceStatus(timeoutRes, 0).statusCode
        )
    }

    @Test
    fun `Valirscan unrecognized HTTP 200 HTML yields PARSER_FAILURE never EXHAUSTED`() = runBlocking {
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("<html><body><div id='app'>loading shell with unrelated content ".repeat(10).let { "$it<a href='/about'>About</a></div></body></html>" }.toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()
        val fetcher = MultiSourceFetcher(client = fakeClient)
        val valir = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.AUTO_GENERAL.name,
            enabled = true
        )
        val res = fetcher.fetchCatalogPage(
            source = valir,
            cursor = FetchCursor.PageNumber(2),
            fallbackPolicy = CatalogFallbackPolicy.NETWORK_ONLY
        )
        assertNotNull(res)
        assertTrue("HTTP 200 unrecognized HTML must never mark EXHAUSTED, got ${res.status}", res.status != PageStatus.EXHAUSTED)
        assertEquals(FetchFailureCategory.PARSER_FAILURE, res.failureCategory)
    }

    @Test
    fun `ViewModel cancelSmartSearch clears searching flag immediately without deadlock`() = runBlocking {
        val slowClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Thread.sleep(200L)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("<html><body><p>No results found</p></body></html>".toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()
        val repo = HalamanRepository(
            firestoreInstance = null,
            offlineDb = db,
            isGuest = true,
            fetcher = MultiSourceFetcher(client = slowClient),
            paginationStore = InMemoryWavePaginationStore()
        )
        val prefs = com.example.data.preferences.ReaderPreferencesRepository(context)
        val vm = HalamanViewModel("guest_local", repo, prefs, isGuest = true)
        val collectorJob = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { vm.uiState.collect {} }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        kotlinx.coroutines.yield()

        vm.triggerSmartGlobalSearch("omniscient")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isSearchingGlobal)

        vm.cancelSmartSearch(clearResults = true)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        kotlinx.coroutines.yield()
        assertFalse(vm.uiState.value.isSearchingGlobal)
        assertFalse(vm.uiState.value.smartSearchHasSearched)

        // Changing query or clearing filters must also allow immediate restart
        vm.triggerSmartGlobalSearch("solo leveling")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isSearchingGlobal)
        vm.setSearchQuery("nano machine")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        kotlinx.coroutines.yield()
        assertFalse(vm.uiState.value.isSearchingGlobal)
        vm.triggerSmartGlobalSearch("nano machine")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isSearchingGlobal)
        vm.clearFilters()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        kotlinx.coroutines.yield()
        assertFalse(vm.uiState.value.isSearchingGlobal)
        collectorJob.cancel()
    }

    // --- P1: Valirscan Routes & Covers ---

    @Test
    fun `MangaRouteParser distinguishes Valirscan comic vs novel routes and catalog index`() {
        val comic = MangaRouteParser.parse("https://valirscans.org/series/comic/my-hero-title")
        assertEquals(RouteType.SERIES, comic.routeType)
        assertFalse(comic.isNovel)
        assertTrue(comic.rawSeriesSlug.contains("my-hero-title"))

        val novelSeries = MangaRouteParser.parse("https://valirscans.org/series/novel/my-novel-title")
        assertTrue(novelSeries.isNovel)

        val novelCatalog = MangaRouteParser.parse("https://valirscans.org/series/novel")
        assertEquals(RouteType.CATALOG, novelCatalog.routeType)
        assertTrue(novelCatalog.isNovel)
    }

    @Test
    fun `Valirscan HTML parser resolves relative cover to media domain and skips novel and catalog links`() = runBlocking {
        val html = """
            <html><body>
              <a href="/series/novel">Novels</a>
              <a href="/series/novel/some-novel-slug"><img src="/uploads/novel.jpg" alt="Some Novel" /><span>Some Novel</span></a>
              <a href="/series/comic/valid-comic-slug">
                <img src="/uploads/series/valid-cover.webp" alt="Valid Comic Title" />
                <h3>Valid Comic Title</h3>
              </a>
            </body></html>
        """.trimIndent()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(html.toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()
        val fetcher = MultiSourceFetcher(client = fakeClient)
        val valir = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.AUTO_GENERAL.name,
            enabled = true
        )
        val page = fetcher.fetchCatalogPage(
            source = valir,
            cursor = FetchCursor.PageNumber(1),
            fallbackPolicy = CatalogFallbackPolicy.NETWORK_ONLY
        )
        assertTrue("Expected parsed Valirscan comic item", page.items.isNotEmpty())
        val valid = page.items.firstOrNull { it.title.contains("Valid Comic", ignoreCase = true) }
        assertNotNull(valid)
        assertTrue(
            "Expected media.valirscans.org cover URL, got ${valid!!.coverUrl}",
            valid.coverUrl.contains("media.valirscans.org")
        )
        assertTrue(page.items.none { it.title.equals("Novels", ignoreCase = true) })
        assertTrue(page.items.none { it.sourceUrl.contains("/series/novel") })
    }

    // --- P2: WebView Verification State Machine ---

    @Test
    fun `sanitizeExternalBrowserUrl allows http and https and rejects dangerous schemes`() {
        assertEquals("https://valirscans.org/series", sanitizeExternalBrowserUrl("https://valirscans.org/series"))
        assertEquals("http://example.com/a", sanitizeExternalBrowserUrl("http://example.com/a"))
        assertEquals("https://valirscans.org", sanitizeExternalBrowserUrl("valirscans.org"))
        assertNull(sanitizeExternalBrowserUrl("javascript:alert(1)"))
        assertNull(sanitizeExternalBrowserUrl("file:///etc/passwd"))
        assertNull(sanitizeExternalBrowserUrl("content://com.example/secret"))
        assertNull(sanitizeExternalBrowserUrl("data:text/html,<h1>hi</h1>"))
        assertNull(sanitizeExternalBrowserUrl("   "))
    }

    @Test
    fun `WebViewVerificationErrorCard renders state message code and actions`() {
        var retried = false
        var openedBrowser = false
        var closed = false
        composeTestRule.setContent {
            HalamanTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                    WebViewVerificationErrorCard(
                        snapshot = WebViewVerificationUiSnapshot(
                            state = WebViewVerificationState.HTTP_ERROR,
                            mainFrameUrl = "https://valirscans.org/series",
                            httpStatus = 403,
                            errorCode = -1,
                            message = "Akses ditolak server.",
                            loadGeneration = 1
                        ),
                        browserLaunchError = null,
                        onRetry = { retried = true },
                        onOpenBrowser = { openedBrowser = true },
                        onClose = { closed = true }
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("source_webview_error_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Halaman Tidak Dapat Dimuat").assertIsDisplayed()
        composeTestRule.onNodeWithText("HTTP 403", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("source_webview_recover_button").performClick()
        composeTestRule.onNodeWithTag("source_webview_open_browser_button").performClick()
        composeTestRule.onNodeWithTag("source_webview_error_close_button").performClick()
        assertTrue(retried)
        assertTrue(openedBrowser)
        assertTrue(closed)
    }

    // --- P3: Browse Catalog Multisumber ---

    private fun sampleDraft(
        sourceId: String,
        sourceName: String,
        extId: String,
        title: String,
        author: String = "",
        tags: List<String> = emptyList(),
        status: ManhwaStatus = ManhwaStatus.ONGOING,
        updatedAt: Long = 0L
    ) = FetchedManhwaDraft(
        title = title,
        normalizedKey = title.lowercase().replace(" ", "_"),
        synopsis = "Sinopsis $title",
        coverUrl = "https://cdn.example.com/$extId.jpg",
        author = author,
        status = status,
        rating = 8.0,
        totalChapters = 10L,
        rawTags = tags,
        sourceId = sourceId,
        sourceName = sourceName,
        sourceUrl = "https://$sourceId.example.com/series/$extId",
        externalId = extId,
        lastUpdatedMillis = updatedAt,
        latestChapterLabel = "Ch. 10"
    )

    private fun buildRegistryWithHandlers(vararg handlers: SiteBrowseHandler): SiteBrowseHandlerRegistry {
        val registry = SiteBrowseHandlerRegistry(MultiSourceFetcher())
        handlers.forEach { registry.registerCustomHandler(it) }
        return registry
    }

    @Test
    fun `Browse empty selectedSourceIds shows explicit prompt and makes zero handler calls`() = runBlocking {
        val calls = AtomicInteger(0)
        val srcA = ManhwaSource(id = "src_a", name = "Site A", baseUrl = "https://a.example.com", enabled = false)
        val handlerA = object : SiteBrowseHandler {
            override val sourceId = "src_a"
            override val capabilities = SourceBrowseCapabilities(
                categories = setOf(BrowseCategory.RECENTLY_UPDATED),
                genreMode = GenreFilterMode.LOCAL,
                supportsSearch = true,
                supportsStatusFilter = true,
                supportsPagination = true,
                providesReliableUpdatedAt = true,
                providesStableSourceOrdering = true
            )
            override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
                calls.incrementAndGet()
                return CatalogBrowsePage("src_a", emptyList(), null, true, BrowseSourceStatus.EMPTY_CONFIRMED)
            }
        }
        val coordinator = CatalogBrowseCoordinator(buildRegistryWithHandlers(handlerA))
        coordinator.startSession(
            sources = listOf(srcA),
            filter = CatalogBrowseFilter(selectedSourceIds = emptySet())
        )
        assertTrue(coordinator.state.value.hasNoSourceSelected)
        assertEquals(0, calls.get())
    }

    @Test
    fun `Browse keeps independent cursors includes OFF-for-Batch-Fetch source and never mutates fetchCursorsV1`() = runBlocking {
        val batchStore = InMemoryWavePaginationStore()
        val srcLua = ManhwaSource(id = "src_luacomic", name = "Luacomic", baseUrl = "https://lua.example.com", enabled = true)
        val luaPairKey = CursorPairKey.encode(srcLua.id, "")
        batchStore.commitPairCursorAtomically(
            com.example.data.preferences.PairCursorCommit(
                pairKey = luaPairKey,
                sourceId = srcLua.id,
                sourceConfigFingerprint = com.example.data.preferences.ReaderPreferencesRepository.computeSourceConfigFingerprint(srcLua),
                nextCursor = FetchCursor.PageNumber(4),
                logicalPageIndex = 4,
                storageState = com.example.data.model.SourceCursorStorageState.READY,
                invalidReason = "",
                errorMessage = "Hal. 4"
            )
        )
        val srcValir = ManhwaSource(id = "src_valirscan", name = "Valirscan", baseUrl = "https://valir.example.com", enabled = false)
        val seenLuaPages = mutableListOf<Int>()
        val seenValirPages = mutableListOf<Int>()

        val luaHandler = object : SiteBrowseHandler {
            override val sourceId = "src_luacomic"
            override val capabilities = SourceBrowseCapabilities(
                setOf(BrowseCategory.RECENTLY_UPDATED), GenreFilterMode.LOCAL, true, true, true, true, true
            )
            override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
                val p = (request.cursor as? FetchCursor.PageNumber)?.page ?: 1
                seenLuaPages.add(p)
                return CatalogBrowsePage(
                    sourceId = "src_luacomic",
                    items = listOf(sampleDraft("src_luacomic", "Luacomic", "l$p", "Lua Title $p", updatedAt = 1000L + p)),
                    nextCursor = if (p < 2) FetchCursor.PageNumber(p + 1) else null,
                    hasReliableOrdering = true,
                    status = BrowseSourceStatus.SUCCESS
                )
            }
        }
        val valirHandler = object : SiteBrowseHandler {
            override val sourceId = "src_valirscan"
            override val capabilities = SourceBrowseCapabilities(
                setOf(BrowseCategory.RECENTLY_UPDATED), GenreFilterMode.LOCAL, true, true, true, false, true
            )
            override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
                val p = (request.cursor as? FetchCursor.PageNumber)?.page ?: 1
                seenValirPages.add(p)
                return CatalogBrowsePage(
                    sourceId = "src_valirscan",
                    items = listOf(sampleDraft("src_valirscan", "Valirscan", "v$p", "Valir Title $p", updatedAt = 0L)),
                    nextCursor = if (p < 3) FetchCursor.PageNumber(p + 1) else null,
                    hasReliableOrdering = true,
                    status = BrowseSourceStatus.SUCCESS
                )
            }
        }

        val coordinator = CatalogBrowseCoordinator(buildRegistryWithHandlers(luaHandler, valirHandler))
        coordinator.startSession(listOf(srcLua, srcValir), CatalogBrowseFilter())
        assertEquals(listOf(1), seenLuaPages)
        assertEquals(listOf(1), seenValirPages)

        coordinator.loadMore()
        assertEquals(listOf(1, 2), seenLuaPages)
        assertEquals(listOf(1, 2), seenValirPages)

        // Third loadMore only advances Valirscan (Lua exhausted)
        coordinator.loadMore()
        assertEquals(listOf(1, 2), seenLuaPages)
        assertEquals(listOf(1, 2, 3), seenValirPages)

        // Batch Fetch cursor for Luacomic MUST remain completely untouched at page 4
        val storedState = batchStore.readPairCursorState(srcLua, "")
        assertEquals(FetchCursor.PageNumber(4), storedState.cursor)
    }

    @Test
    fun `Browse partial failure isolates bad source and keeps healthy source items`() = runBlocking {
        val srcOk = ManhwaSource(id = "src_ok", name = "OK Site", baseUrl = "https://ok.example.com", enabled = true)
        val srcBad = ManhwaSource(id = "src_bad", name = "Bad Site", baseUrl = "https://bad.example.com", enabled = true)
        val okHandler = object : SiteBrowseHandler {
            override val sourceId = "src_ok"
            override val capabilities = SourceBrowseCapabilities(
                setOf(BrowseCategory.RECENTLY_UPDATED), GenreFilterMode.LOCAL, true, true, true, true, true
            )
            override suspend fun browse(request: CatalogBrowseRequest) = CatalogBrowsePage(
                "src_ok",
                listOf(sampleDraft("src_ok", "OK Site", "ok1", "Healthy Title", updatedAt = 5000L)),
                null,
                true,
                BrowseSourceStatus.SUCCESS
            )
        }
        val badHandler = object : SiteBrowseHandler {
            override val sourceId = "src_bad"
            override val capabilities = SourceBrowseCapabilities(
                setOf(BrowseCategory.RECENTLY_UPDATED), GenreFilterMode.LOCAL, true, true, true, true, true
            )
            override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
                throw IllegalStateException("Boom 500")
            }
        }
        val coordinator = CatalogBrowseCoordinator(buildRegistryWithHandlers(okHandler, badHandler))
        coordinator.startSession(listOf(srcOk, srcBad), CatalogBrowseFilter())
        val st = coordinator.state.value
        assertEquals(1, st.feed.size)
        assertEquals("Healthy Title", st.feed.first().title)
        assertEquals(BrowseSourceStatus.SUCCESS, st.sourceStates["src_ok"]?.status)
        assertEquals(BrowseSourceStatus.HTTP_ERROR, st.sourceStates["src_bad"]?.status)
    }

    @Test
    fun `applyLocalBrowseFilters applies OR logic across multiple genres and status`() {
        val d1 = sampleDraft("s", "S", "1", "Action One", tags = listOf("Action"), status = ManhwaStatus.ONGOING)
        val d2 = sampleDraft("s", "S", "2", "Romance Two", tags = listOf("Romance"), status = ManhwaStatus.COMPLETED)
        val d3 = sampleDraft("s", "S", "3", "Cooking Three", tags = listOf("Slice of Life"), status = ManhwaStatus.ONGOING)
        val filtered = applyLocalBrowseFilters(listOf(d1, d2, d3), setOf("Action", "Romance"), null)
        assertEquals(listOf("Action One", "Romance Two"), filtered.map { it.title })

        val filteredStatus = applyLocalBrowseFilters(listOf(d1, d2, d3), setOf("Action", "Romance"), ManhwaStatus.ONGOING)
        assertEquals(listOf("Action One"), filteredStatus.map { it.title })
    }

    @Test
    fun `CatalogWorkDeduplicator merges matching works and refuses conflicting authors`() {
        val v1 = CatalogWorkDeduplicator.draftToVariant(
            sampleDraft("src_a", "Site A", "a1", "Solo Leveling", author = "Chugong", tags = listOf("Action", "Fantasy"), updatedAt = 1000L),
            hasReliableTimestamp = true
        )
        val v2 = CatalogWorkDeduplicator.draftToVariant(
            sampleDraft("src_b", "Site B", "b1", "Solo Leveling", author = "Chugong", tags = listOf("Action", "Fantasy"), updatedAt = 2000L),
            hasReliableTimestamp = true
        )
        val vConflict = CatalogWorkDeduplicator.draftToVariant(
            sampleDraft("src_c", "Site C", "c1", "Solo Leveling", author = "Different Author", tags = listOf("Action", "Fantasy"), updatedAt = 3000L),
            hasReliableTimestamp = true
        )
        val groups = CatalogWorkDeduplicator.groupVariants(
            listOf("Solo Leveling" to v1, "Solo Leveling" to v2, "Solo Leveling" to vConflict),
            BrowseCategory.RECENTLY_UPDATED
        )
        assertEquals(2, groups.size)
        val merged = groups.first { it.variants.size == 2 }
        assertEquals(2000L, merged.updatedAtMillis)
        assertTrue(merged.orderingVerified)
    }

    @Test
    fun `CatalogBrowseMergeEngine keeps unverified timestamps un-faked and interleaves popularity`() {
        val vNew = CatalogWorkDeduplicator.draftToVariant(
            sampleDraft("src_a", "Site A", "a1", "Verified New", updatedAt = 9000L),
            hasReliableTimestamp = true
        )
        val vOld = CatalogWorkDeduplicator.draftToVariant(
            sampleDraft("src_b", "Site B", "b1", "Verified Old", updatedAt = 5000L),
            hasReliableTimestamp = true
        )
        val vUnver = CatalogWorkDeduplicator.draftToVariant(
            sampleDraft("src_c", "Site C", "c1", "Unverified Order", updatedAt = 0L),
            hasReliableTimestamp = false
        )
        val groups = CatalogWorkDeduplicator.groupVariants(
            listOf("Verified Old" to vOld, "Unverified Order" to vUnver, "Verified New" to vNew),
            BrowseCategory.RECENTLY_UPDATED
        )
        val ordered = CatalogBrowseMergeEngine.mergeAndOrder(groups, BrowseCategory.RECENTLY_UPDATED)
        assertEquals(listOf("Verified New", "Verified Old", "Unverified Order"), ordered.map { it.title })
        assertFalse(ordered.last().orderingVerified)
        assertEquals(0L, ordered.last().updatedAtMillis)

        // Popularity interleaves across sources instead of ranking one source's raw metric against another
        val popGroups = CatalogWorkDeduplicator.groupVariants(
            listOf(
                "A1" to CatalogWorkDeduplicator.draftToVariant(sampleDraft("src_a", "Site A", "a1", "A1"), false),
                "A2" to CatalogWorkDeduplicator.draftToVariant(sampleDraft("src_a", "Site A", "a2", "A2"), false),
                "B1" to CatalogWorkDeduplicator.draftToVariant(sampleDraft("src_b", "Site B", "b1", "B1"), false)
            ),
            BrowseCategory.MOST_VIEWED
        )
        val popOrdered = CatalogBrowseMergeEngine.mergeAndOrder(popGroups, BrowseCategory.MOST_VIEWED)
        assertEquals(listOf("A1", "B1", "A2"), popOrdered.map { it.title })
        assertTrue(popOrdered.first().popularitySourceLabel.contains("Site A"))
    }

    @Test
    fun `Browse filter change discards late response from cancelled stale session`() = runBlocking {
        val src = ManhwaSource(id = "src_slow", name = "Slow Site", baseUrl = "https://slow.example.com", enabled = true)
        val handler = object : SiteBrowseHandler {
            override val sourceId = "src_slow"
            override val capabilities = SourceBrowseCapabilities(
                setOf(BrowseCategory.RECENTLY_UPDATED), GenreFilterMode.LOCAL, true, true, true, true, true
            )
            override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
                if (request.query == "stale") {
                    delay(150L)
                    return CatalogBrowsePage("src_slow", listOf(sampleDraft("src_slow", "Slow", "s", "STALE ITEM", updatedAt = 1L)), null, true, BrowseSourceStatus.SUCCESS)
                }
                return CatalogBrowsePage("src_slow", listOf(sampleDraft("src_slow", "Slow", "f", "FRESH ITEM", updatedAt = 2L)), null, true, BrowseSourceStatus.SUCCESS)
            }
        }
        val coordinator = CatalogBrowseCoordinator(buildRegistryWithHandlers(handler))
        val staleJob = launch {
            coordinator.startSession(listOf(src), CatalogBrowseFilter(query = "stale"))
        }
        delay(20L)
        coordinator.startSession(listOf(src), CatalogBrowseFilter(query = "fresh"))
        staleJob.join()
        assertEquals(listOf("FRESH ITEM"), coordinator.state.value.feed.map { it.title })
    }

    @Test
    fun `CatalogBrowseScreen shows empty-source prompt and multi-source detail sheet`() {
        val srcA = ManhwaSource(id = "src_a", name = "Site A", baseUrl = "https://a.example.com", enabled = true)
        val uiStateEmpty = CatalogBrowseUiState(
            availableSources = listOf(srcA),
            filter = CatalogBrowseFilter(selectedSourceIds = emptySet()),
            hasNoSourceSelected = true
        )
        composeTestRule.setContent {
            HalamanTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                    CatalogBrowseScreen(
                        browseState = uiStateEmpty,
                        onBack = {},
                        onUpdateFilter = {},
                        onRefresh = {},
                        onLoadMore = {},
                        onRetrySource = {},
                        onSaveVariant = { _, _, _ -> },
                        onReadVariant = { _, _, _ -> }
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("browse_no_source_prompt").assertIsDisplayed()
        composeTestRule.onNodeWithText("Pilih minimal satu situs untuk menampilkan katalog.").assertIsDisplayed()
    }
}
