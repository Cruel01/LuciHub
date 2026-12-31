package com.example

import android.content.Context
import android.os.Looper
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.core.WebViewPageSnapshot
import com.example.core.WebViewSnapshotProvider
import com.example.data.local.HalamanDatabase
import com.example.data.model.AdapterType
import com.example.data.model.BulkGetSummary
import com.example.data.model.CatalogPageResult
import com.example.data.model.CursorPairKey
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.FetchAttemptDiagnostic
import com.example.data.model.FetchCursor
import com.example.data.model.FetchDiagnosticSanitizer
import com.example.data.model.FetchDiagnosticsConfig
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.PageStatus
import com.example.data.model.PaginationUrlValidator
import com.example.data.model.SourceCursorStorageState
import com.example.data.model.SourceFetchState
import com.example.data.model.SourceStatusSummary
import com.example.data.model.ValidatedPaginationUrl
import com.example.data.model.WaveCompletionReason
import com.example.data.model.normalizeTitleKey
import com.example.data.network.AsurascanCatalogHandler
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.GenericCatalogHandler
import com.example.data.network.LuacomicCatalogHandler
import com.example.data.network.MangaDexCatalogHandler
import com.example.data.network.MangaDexRateLimiter
import com.example.data.network.MangaRouteParser
import com.example.data.network.MultiSourceFetcher
import com.example.data.network.NyxscanCatalogHandler
import com.example.data.network.PageAdvanceDecision
import com.example.data.network.PageAdvanceVerifier
import com.example.data.network.RouteType
import com.example.data.network.SiteCatalogHandlerRegistry
import com.example.data.network.ValirscanCatalogHandler
import com.example.data.network.VortexscanCatalogHandler
import com.example.data.preferences.PairCursorCommit
import com.example.data.preferences.ReaderPreferencesRepository
import com.example.data.repository.HalamanRepository
import com.example.data.repository.InMemoryWavePaginationStore
import com.example.data.repository.RoomPendingPageCheckpointStore
import com.example.data.repository.WaveFetchCoordinator
import com.example.data.repository.WaveLibraryPort
import com.example.ui.components.BulkGetResultDialog
import com.example.ui.components.friendlySourceStatusMessage
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanViewModel
import kotlinx.coroutines.delay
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SiteCatalogHandlersAndCheckpointTest {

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
        FetchDiagnosticsConfig.overrideForTesting = null
        MangaDexRateLimiter.resetForTest()
        MangaDexRateLimiter.delayProvider = { _: Long -> }
    }

    @After
    fun teardown() {
        FetchDiagnosticsConfig.overrideForTesting = null
        MangaDexRateLimiter.resetForTest()
        db.close()
    }

    private fun builtInSource(id: String): ManhwaSource {
        val seed = DefaultSourcesCatalog.ALL.first { it.id == id }
        return ManhwaSource(
            id = seed.id,
            name = seed.name,
            baseUrl = seed.baseUrl,
            adapterType = seed.adapter.name,
            enabled = true
        )
    }

    private fun buildClient(
        handler: (url: String, headers: Map<String, String>) -> Triple<Int, String, String>
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val req = chain.request()
            val headers = req.headers.names().associateWith { req.header(it).orEmpty() }
            val (code, body, contentType) = handler(req.url.toString(), headers)
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "ERR")
                .header("Content-Type", contentType)
                .body(body.toResponseBody(contentType.toMediaType()))
                .build()
        }
        .build()

    private fun buildHeanJson(
        prefix: String,
        ids: List<Int>,
        currentPage: Int? = null,
        lastPage: Int? = null,
        nextPageUrl: String? = null
    ): String {
        val items = ids.joinToString(",") { id ->
            val slug = "${prefix.lowercase()}-title-$id"
            """{"id":$id,"title":"$prefix Title $id","series_type":"Manhwa","series_slug":"$slug","thumbnail":"https://media.luacomic.org/$slug.webp","total_chapters":${10 + (id % 5)}}"""
        }
        val metaFields = buildList {
            if (currentPage != null) add("\"current_page\":$currentPage")
            if (lastPage != null) add("\"last_page\":$lastPage")
            if (nextPageUrl != null) add("\"next_page_url\":\"$nextPageUrl\"")
        }.joinToString(",")
        val metaBlock = if (metaFields.isNotBlank()) ",\"meta\":{$metaFields}" else ""
        return """{"data":[$items]$metaBlock}"""
    }

    private class FakePort : WaveLibraryPort {
        val persisted = linkedMapOf<String, ManhwaItem>()
        override suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String) {}
        override suspend fun persistSingleDraft(
            key: String,
            draft: FetchedManhwaDraft,
            existing: ManhwaItem?
        ): ManhwaItem {
            val normKey = key.ifBlank { draft.normalizedKey.ifBlank { normalizeTitleKey(draft.title) } }
            val item = ManhwaItem(
                id = existing?.id ?: "id_${draft.sourceId}_$normKey",
                title = draft.title,
                normalizedKey = normKey,
                coverUrl = draft.coverUrl,
                primarySourceId = draft.sourceId,
                sourceNames = listOf(draft.sourceName),
                sourceUrls = listOf(draft.sourceUrl),
                externalId = draft.externalId,
                totalChapters = draft.totalChapters
            )
            persisted[normKey] = item
            return item
        }
    }

    private fun sampleDraft(source: ManhwaSource, index: Int): FetchedManhwaDraft {
        val title = "${source.name} Series $index"
        return FetchedManhwaDraft(
            externalId = "${source.id}-ext-$index",
            title = title,
            normalizedKey = normalizeTitleKey(title),
            synopsis = "Synopsis $index",
            coverUrl = "https://cdn.example.com/$index.webp",
            author = "Author $index",
            status = ManhwaStatus.ONGOING,
            rating = 8.5,
            totalChapters = 12L,
            rawTags = listOf("Action"),
            sourceId = source.id,
            sourceName = source.name,
            sourceUrl = "${source.baseUrl.trimEnd('/')}/series/${source.id}-$index"
        )
    }

    // #1 Registry enam situs
    @Test
    fun scenario01_registryMapsAllSixSourcesToDedicatedHandlersAndCustomToGeneric() {
        assertTrue(SiteCatalogHandlerRegistry.handlerFor(builtInSource("src_luacomic")) is LuacomicCatalogHandler)
        assertTrue(SiteCatalogHandlerRegistry.handlerFor(builtInSource("src_valirscan")) is ValirscanCatalogHandler)
        assertTrue(SiteCatalogHandlerRegistry.handlerFor(builtInSource("src_asurascan")) is AsurascanCatalogHandler)
        assertTrue(SiteCatalogHandlerRegistry.handlerFor(builtInSource("src_nyxscan")) is NyxscanCatalogHandler)
        assertTrue(SiteCatalogHandlerRegistry.handlerFor(builtInSource("src_vortexscan")) is VortexscanCatalogHandler)
        assertTrue(SiteCatalogHandlerRegistry.handlerFor(builtInSource("src_mangadex")) is MangaDexCatalogHandler)

        val custom = ManhwaSource(
            id = "custom_site_1",
            name = "Custom",
            baseUrl = "https://custom.example.org",
            adapterType = AdapterType.AUTO_GENERAL.name,
            enabled = true
        )
        assertTrue(SiteCatalogHandlerRegistry.handlerFor(custom) is GenericCatalogHandler)
    }

    // #2 Luacomic Hal. 2 stale -> fallback offset=30 succeeds with new titles
    @Test
    fun scenario02_luacomicPage2StaleFallsBackToOffset30AndSucceeds() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val page1Json = buildHeanJson("Lua", (1..30).toList(), currentPage = 1, lastPage = 5)
        val page2Json = buildHeanJson("Lua", (31..60).toList(), currentPage = 2, lastPage = 5)
        val client = buildClient { url, _ ->
            when {
                url.contains("offset=30") -> Triple(200, page2Json, "application/json")
                else -> Triple(200, page1Json, "application/json")
            }
        }
        val fetcher = MultiSourceFetcher(client = client)
        val page1 = fetcher.fetchCatalogPage(lua, FetchCursor.PageNumber(1), logicalPageIndex = 1)
        val fp1 = listOfNotNull(page1.pageFingerprint)

        val res = fetcher.fetchCatalogPage(
            source = lua,
            cursor = FetchCursor.PageNumber(2),
            logicalPageIndex = 2,
            previousFingerprints = fp1
        )
        assertEquals(PageStatus.HAS_NEXT, res.status)
        assertEquals(30, res.items.size)
        assertEquals("Lua Title 31", res.items.first().title)
        assertEquals(FetchCursor.Offset(60, 30), res.nextCursor)
        assertTrue(res.attempts.any { it.strategyName == "luacomic_api_page" && it.verifierDecision == "STALE" })
        assertTrue(res.attempts.any { it.strategyName == "luacomic_api_offset" && it.verifierDecision == "ADVANCED" })
    }

    // #3 Luacomic semua fallback stale -> PAGINATION_LOOP, cursor & logicalPageIndex held, ALL attempts saved
    @Test
    fun scenario03_luacomicAllFallbacksStaleTriggersPaginationLoopAndRetainsAllAttempts() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val page1Items = (1..30).toList()
        val staleJson = buildHeanJson("Lua", page1Items, currentPage = 1, lastPage = 5)
        val client = buildClient { url, _ ->
            if (url.contains("/series")) Triple(200, "<html><body></body></html>", "text/html")
            else Triple(200, staleJson, "application/json")
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakePort()
        // Pre-seed page 1 fingerprint via actual page 1 fetch and set cursor at Hal. 2
        val page1 = fetcher.fetchCatalogPage(lua, FetchCursor.PageNumber(1), logicalPageIndex = 1)
        store.commitPairCursorAtomically(
            PairCursorCommit(
                pairKey = CursorPairKey.encode(lua.id, ""),
                sourceId = lua.id,
                nextCursor = FetchCursor.PageNumber(2),
                storageState = SourceCursorStorageState.READY,
                newFingerprint = page1.pageFingerprint,
                logicalPageIndex = 2
            )
        )

        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            activeSource = lua,
            existingLibrary = emptyList()
        )
        assertEquals(WaveCompletionReason.LOOP_DETECTED, summary.completionReason)
        assertEquals(PageStatus.PAGINATION_LOOP, summary.sourceStatuses.single().pageStatus)
        assertTrue(summary.sourceStatuses.single().attempts.size >= 3)
        val heldState = store.readPairCursorState(lua, "")
        assertEquals(FetchCursor.PageNumber(2), heldState.cursor)
        assertEquals(2, heldState.logicalPageIndex)
        assertEquals(SourceCursorStorageState.PAGINATION_LOOP, heldState.storageState)
    }

    // #4 Metadata tidak tersedia
    @Test
    fun scenario04_missingPaginationMetadataAcceptedAsAdvancedWhenFingerprintIsNew() {
        val items = (1..10).map { sampleDraft(builtInSource("src_luacomic"), it) }
        val eval = PageAdvanceVerifier.evaluate(
            requestedPageIndex = 2,
            reportedCurrentPage = null,
            items = items,
            previousFingerprints = listOf("previous_fp"),
            hasValidNextCursor = true
        )
        assertEquals(PageAdvanceDecision.ADVANCED, eval.decision)
        assertNotNull(eval.pageFingerprint)
    }

    // #5 Fingerprint duplikat walau current_page naik memicu fallback
    @Test
    fun scenario05_duplicateFingerprintDespiteIncrementedCurrentPageTriggersStaleAndFallback() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val dupIds = (1..15).toList()
        val freshIds = (16..30).toList()
        val client = buildClient { url, _ ->
            if (url.contains("offset=30")) {
                Triple(200, buildHeanJson("Lua", freshIds, currentPage = 2, lastPage = 5), "application/json")
            } else {
                // Claims current_page = 2, yet identical sorted items as page 1!
                Triple(200, buildHeanJson("Lua", dupIds, currentPage = 2, lastPage = 5), "application/json")
            }
        }
        val fetcher = MultiSourceFetcher(client = client)
        val page1 = fetcher.fetchCatalogPage(lua, FetchCursor.PageNumber(1), logicalPageIndex = 1)
        val res = fetcher.fetchCatalogPage(
            source = lua,
            cursor = FetchCursor.PageNumber(2),
            logicalPageIndex = 2,
            previousFingerprints = listOfNotNull(page1.pageFingerprint)
        )
        assertEquals(PageStatus.HAS_NEXT, res.status)
        assertEquals("Lua Title 16", res.items.first().title)
        assertEquals("STALE", res.attempts.first().verifierDecision)
    }

    // #6 Offset fallback berhasil -> cursor berikutnya tetap Offset(60)
    @Test
    fun scenario06_offsetCursorContinuityPreservesOffset60() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val json = buildHeanJson("Lua", (31..60).toList(), currentPage = null, lastPage = null)
        val client = buildClient { _, _ -> Triple(200, json, "application/json") }
        val fetcher = MultiSourceFetcher(client = client)
        val res = fetcher.fetchCatalogPage(
            source = lua,
            cursor = FetchCursor.Offset(30, 30),
            logicalPageIndex = 2
        )
        assertEquals(PageStatus.HAS_NEXT, res.status)
        assertEquals(FetchCursor.Offset(60, 30), res.nextCursor)
    }

    // #7 Asura pindah domain
    @Test
    fun scenario07_asurascanAllowsMirrorHostAndRejectsForeignHost() {
        val asura = builtInSource("src_asurascan")
        val allow = AsurascanCatalogHandler().allowedFetchHosts
        val okMirror = PaginationUrlValidator.validate("https://asuracomic.net/series?page=2", asura, allow)
        val badHost = PaginationUrlValidator.validate("https://evil.example.com/series?page=2", asura, allow)
        assertTrue(okMirror is ValidatedPaginationUrl.Valid)
        assertTrue(badHost is ValidatedPaginationUrl.Rejected)
    }

    // #8 HTTP 429 / Cloudflare menghentikan fallback seketika tanpa WebView
    @Test
    fun scenario08_http429AndCloudflareStopImmediatelyWithoutWebView() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val asura = builtInSource("src_asurascan")
        val httpCalls429 = AtomicInteger(0)
        val wvCalls = AtomicInteger(0)
        val wv = WebViewSnapshotProvider { url, _ ->
            wvCalls.incrementAndGet()
            WebViewPageSnapshot(finalUrl = url)
        }

        val fetcher429 = MultiSourceFetcher(
            client = buildClient { _, _ ->
                httpCalls429.incrementAndGet()
                Triple(429, """{"error":"too many"}""", "application/json")
            },
            webViewSnapshotProvider = wv
        )
        val res429 = fetcher429.fetchCatalogPage(lua, FetchCursor.PageNumber(1))
        assertEquals(1, httpCalls429.get())
        assertEquals(0, wvCalls.get())
        assertEquals(FetchFailureCategory.RATE_LIMITED_429, res429.failureCategory)

        val httpCallsCf = AtomicInteger(0)
        val fetcherCf = MultiSourceFetcher(
            client = buildClient { _, _ ->
                httpCallsCf.incrementAndGet()
                Triple(403, "<html><title>Just a moment...</title>cf-chl-bypass</html>", "text/html")
            },
            webViewSnapshotProvider = wv
        )
        val resCf = fetcherCf.fetchCatalogPage(asura, FetchCursor.PageNumber(1))
        assertEquals(1, httpCallsCf.get())
        assertEquals(0, wvCalls.get())
        assertEquals(FetchFailureCategory.CLOUDFLARE_CHALLENGE, resCf.failureCategory)
    }

    // #9 20 halaman dikunjungi -> SCAN_LIMIT_REACHED, situs tetap READY (bukan EXHAUSTED)
    @Test
    fun scenario09_twentyLogicalPagesVisitedStopsWithScanLimitReachedAndKeepsReady() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val port = FakePort()
        (1..600).forEach { i ->
            val t = "Seed Title $i"
            port.persisted[normalizeTitleKey(t)] = ManhwaItem(
                id = "seed_$i",
                title = t,
                normalizedKey = normalizeTitleKey(t),
                sourceUrls = listOf("https://luacomic.org/series/seed-title-$i"),
                externalId = "seed-$i"
            )
        }
        val client = buildClient { url, _ ->
            val p = Regex("page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            val start = (p - 1) * 30 + 1
            Triple(200, buildHeanJson("Seed", (start until start + 30).toList(), currentPage = p, lastPage = 50), "application/json")
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            activeSource = lua,
            existingLibrary = port.persisted.values.toList()
        )
        assertEquals(WaveCompletionReason.SCAN_LIMIT_REACHED, summary.completionReason)
        assertEquals(20, summary.logicalPagesVisited)
        assertNotEquals(PageStatus.EXHAUSTED, summary.sourceStatuses.single().pageStatus)
        val persistedState = store.readPairCursorState(lua, "")
        assertEquals(SourceCursorStorageState.READY, persistedState.storageState)
        assertEquals(21, persistedState.logicalPageIndex)
    }

    // #10 Lima wave berulang: 5 x 30 = 150 judul baru unik tanpa duplikat, tanpa kehilangan kandidat, cursor utuh
    @Test
    fun scenario10_fiveConsecutiveWavesProduce150UniqueTitlesWithMidPageCheckpointsAcrossRestarts() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val dbFile = File.createTempFile("wave150_", ".db", context.cacheDir)
        dbFile.delete()
        val port = FakePort()
        val client = buildClient { url, _ ->
            val p = Regex("page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            val start = (p - 1) * 40 + 1
            val ids = if (p in 1..4) (start until start + 40).toList() else emptyList()
            Triple(200, buildHeanJson("Saga", ids, currentPage = p, lastPage = 4), "application/json")
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        try {
            repeat(5) { waveIdx ->
                val diskDb = Room.databaseBuilder(context, HalamanDatabase::class.java, dbFile.absolutePath)
                    .allowMainThreadQueries()
                    .build()
                val roomCheckpointStore = RoomPendingPageCheckpointStore(diskDb.waveStagingDao())
                val (summary, _) = WaveFetchCoordinator.runWave(
                    fetcher = fetcher,
                    store = store,
                    libraryPort = port,
                    activeSource = lua,
                    existingLibrary = port.persisted.values.toList(),
                    checkpointStore = roomCheckpointStore
                )
                assertEquals("Wave ${waveIdx + 1} must save 30 unique titles", 30, summary.newlyAddedCount)
                diskDb.close()
            }
            assertEquals(150, port.persisted.size)
        } finally {
            dbFile.delete()
        }
    }

    // #11 Pergantian situs / config saat fetch -> sesi aktif menyelesaikan snapshot awal
    @Test
    fun scenario11_viewModelFreezesActiveSourceSnapshotMidWaveUntilNextWave() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val valir = builtInSource("src_valirscan")
        val requestedHosts = CopyOnWriteArrayList<String>()
        val client = buildClient { url, _ ->
            requestedHosts.add(url)
            Thread.sleep(80L)
            Triple(200, buildHeanJson("Snap", (1..30).toList(), currentPage = 1, lastPage = 2), "application/json")
        }
        val fetcher = MultiSourceFetcher(client = client)
        val prefs = ReaderPreferencesRepository(context)
        prefs.clearFetchPageCursors()
        prefs.setActiveFetchSourceId(lua.id)
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher, paginationStore = prefs)
        val vm = HalamanViewModel(uid = "guest", repository = repo, prefsRepository = prefs, isGuest = true)
        val uiSub = launch { vm.uiState.collect {} }
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            vm.setActiveFetchSource(lua.id)
            repeat(10) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.preferences.activeFetchSourceId == lua.id && vm.uiState.value.sources.isNotEmpty()) return@repeat
                delay(25L)
            }
            vm.syncAllSources()
            vm.setActiveFetchSource(valir.id)
            repeat(150) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (!vm.uiState.value.isSyncingSources &&
                    vm.lastSyncDiagnostics.value != null &&
                    vm.uiState.value.preferences.activeFetchSourceId == valir.id
                ) return@repeat
                delay(30L)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val diag = vm.lastSyncDiagnostics.value
            assertNotNull(diag)
            assertEquals(lua.id, diag!!.activeSourceId)
            assertTrue(requestedHosts.isNotEmpty())
            assertTrue(requestedHosts.all { it.contains("luacomic") })
            assertEquals(valir.id, vm.uiState.value.preferences.activeFetchSourceId)
        } finally {
            uiSub.cancel()
        }
    }

    // #12 Dua klik fetch cepat -> hanya satu sesi direservasi sinkron; request pending tidak hilang
    @Test
    fun scenario12_rapidDoubleTapReservesSingleSessionAndPreservesPendingIfReservationFails() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val requestCounter = AtomicInteger(0)
        val releaseHttpLatch = java.util.concurrent.CountDownLatch(1)
        val client = buildClient { _, _ ->
            requestCounter.incrementAndGet()
            releaseHttpLatch.await(5, java.util.concurrent.TimeUnit.SECONDS)
            Triple(200, buildHeanJson("Double", (1..30).toList(), currentPage = 1, lastPage = 2), "application/json")
        }
        val fetcher = MultiSourceFetcher(client = client)
        val prefs = ReaderPreferencesRepository(context)
        prefs.clearFetchPageCursors()
        prefs.setActiveFetchSourceId(lua.id)
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher, paginationStore = prefs)
        val vm = HalamanViewModel(uid = "guest", repository = repo, prefsRepository = prefs, isGuest = true)
        val uiSub = launch { vm.uiState.collect {} }
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            // Open a pending confirmation BEFORE syncing starts, then test rapid sync + failed reservation
            vm.requestFetchConfirmation(selectedSourceIds = setOf(lua.id))
            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.pendingFetch != null) return@repeat
                delay(20L)
            }
            assertNotNull(vm.uiState.value.pendingFetch)

            vm.syncAllSources()
            vm.syncAllSources()
            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.isSyncingSources) return@repeat
                delay(10L)
            }
            assertTrue(vm.uiState.value.isSyncingSources)

            // Reservation fails while active session holds syncSessionReserved -> pendingFetch must remain
            vm.confirmPendingFetch()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNotNull("Pending fetch must remain if session reservation fails", vm.uiState.value.pendingFetch)

            releaseHttpLatch.countDown()
            repeat(150) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (!vm.uiState.value.isSyncingSources && vm.lastSyncDiagnostics.value != null) return@repeat
                delay(30L)
            }
            assertEquals("Only 1 HTTP wave should execute on double tap", 1, requestCounter.get())
        } finally {
            releaseHttpLatch.countDown()
            uiSub.cancel()
        }
    }

    // #13 Diagnostik ON/OFF, retensi (>12) & sanitasi + tombol popup
    @Test
    fun scenario13_diagnosticsFlagSanitizationRetentionAndDialogControls() {
        val secretUrl = "https://api.luacomic.org/query?page=2&Token=abc123&Access_Token=secret&ApiKey=k1&sig=s9&Expires=999"
        val sanitized = FetchDiagnosticSanitizer.sanitizeUrl(secretUrl)
        assertFalse(sanitized.contains("abc123"))
        assertFalse(sanitized.contains("secret"))
        assertFalse(sanitized.contains("k1"))
        assertFalse(sanitized.contains("s9"))
        assertFalse(sanitized.contains("999"))
        assertTrue(sanitized.contains("Token=REDACTED"))
        assertTrue(sanitized.contains("Access_Token=REDACTED"))

        val headers = FetchDiagnosticSanitizer.sanitizeHeaders(
            mapOf("Authorization" to "Bearer xyz", "Cookie" to "sid=1", "Set-Cookie" to "a=b", "Accept" to "application/json")
        )
        assertEquals(setOf("Accept"), headers.keys)

        val snippet = FetchDiagnosticSanitizer.sanitizeText("Bearer supersecret " + "x".repeat(250))
        assertFalse(snippet.contains("supersecret"))
        assertTrue(snippet.length <= FetchDiagnosticsConfig.MAX_SNIPPET_LENGTH)

        val attempts15 = (1..15).map { idx ->
            FetchDiagnosticSanitizer.sanitizeAttempt(
                FetchAttemptDiagnostic(
                    strategyName = "strat_$idx",
                    requestedUrl = secretUrl,
                    redirectUrl = "https://luacomic.org/login?signature=red",
                    httpCode = 500,
                    reason = "Bearer topsecret $idx",
                    logicalPageIndex = 2
                )
            )
        }
        val summary429 = BulkGetSummary(
            totalSources = 1,
            succeededSources = 0,
            savedUniqueCount = 0,
            duplicateGroupCount = 0,
            completionReason = WaveCompletionReason.BLOCKED_OR_FAILED,
            logicalPagesVisited = 1,
            totalHttpAttempts = 15,
            activeSourceId = "src_luacomic",
            sourceStatuses = listOf(
                SourceStatusSummary(
                    sourceName = "Luacomic",
                    sourceId = "src_luacomic",
                    success = false,
                    itemCount = 0,
                    message = "429",
                    httpCode = 429,
                    failureCategory = FetchFailureCategory.RATE_LIMITED_429,
                    pageStatus = PageStatus.TRANSIENT_FAILURE,
                    logicalPageIndex = 2,
                    attempts = attempts15
                )
            )
        )
        assertEquals(15, summary429.sourceStatuses.single().attempts.size)

        var retried = false
        var resetCalled = false
        var activeSummary by mutableStateOf(summary429)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    BulkGetResultDialog(
                        summary = activeSummary,
                        onDismiss = {},
                        onReviewDuplicates = {},
                        onRetry = { retried = true },
                        onResetSourcePagination = { _, _ -> resetCalled = true }
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("bulk_result_summary_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bulk_result_diagnostics_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("popup_copy_diagnostics_button").assertDoesNotExist()
        composeTestRule.onNodeWithText("429", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("api.luacomic.org", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Ganti Sumber").assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_reset_page1_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("popup_retry_fetch_button").performClick()
        assertTrue(retried)

        val timeoutMsg = friendlySourceStatusMessage(
            SourceStatusSummary(
                sourceName = "Asurascan",
                success = false,
                itemCount = 0,
                message = "timeout",
                fetchState = SourceFetchState.TIMEOUT,
                failureCategory = FetchFailureCategory.TIMEOUT
            )
        )
        assertTrue(timeoutMsg.contains("lama", ignoreCase = true))
        assertFalse(timeoutMsg.contains("timeout", ignoreCase = true))

        activeSummary = summary429.copy(
            completionReason = WaveCompletionReason.LOOP_DETECTED,
            sourceStatuses = listOf(
                summary429.sourceStatuses.single().copy(
                    pageStatus = PageStatus.PAGINATION_LOOP,
                    failureCategory = FetchFailureCategory.NONE,
                    httpCode = 200
                )
            )
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bulk_result_diagnostics_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("popup_reset_page1_button").assertIsDisplayed().performClick()
        assertTrue(resetCalled)
    }

    // #14 Smart Search & impor URL across 6 sites without regression
    @Test
    fun scenario14_smartSearchAndUrlImportRouteParserAcrossSixSitesWorkCleanly() = runBlocking {
        val urls = listOf(
            "https://luacomic.org/series/solo-max-level-newbie",
            "https://valirscans.org/series/golden-spoon",
            "https://asuracomic.net/series/necromancer-extras-1234abcd",
            "https://nyxscans.com/series/nyx-blade",
            "https://vortexscans.org/series/vortex-sovereign",
            "https://mangadex.org/title/32d76d19-8a05-4db0-9fc2-e0b0648fe9d0"
        )
        urls.forEach { u ->
            val parsed = MangaRouteParser.parse(u)
            assertTrue("Expected route parser match for $u", parsed.routeType != RouteType.UNKNOWN)
        }
        val lua = builtInSource("src_luacomic")
        val fetcher = MultiSourceFetcher(
            client = buildClient { url, _ ->
                val ids = if (url.contains("query_string=", ignoreCase = true)) listOf(1) else listOf(1, 2)
                Triple(200, buildHeanJson("Lua", ids, currentPage = 1, lastPage = 1), "application/json")
            }
        )
        val searchRes = fetcher.fetchFromSource(lua, query = "Lua Title 1", lightweightSearch = true)
        assertTrue(searchRes.success)
        assertEquals(1, searchRes.items.size)
    }

    // #15 Restart dengan NextUrl -> logicalPageIndex tetap terbaca akurat (tidak kembali ke 1)
    @Test
    fun scenario15_nextUrlCursorPersistsLogicalPageIndexAcrossRepositoryRestart() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val store1 = ReaderPreferencesRepository(context)
        store1.clearFetchPageCursors()
        store1.commitPairCursorAtomically(
            PairCursorCommit(
                pairKey = CursorPairKey.encode(lua.id, ""),
                sourceId = lua.id,
                nextCursor = FetchCursor.NextUrl("https://api.luacomic.org/query?cursor=opaque_token_xyz"),
                storageState = SourceCursorStorageState.READY,
                logicalPageIndex = 7
            )
        )
        val store2 = ReaderPreferencesRepository(context)
        val restored = store2.readPairCursorState(lua, "")
        assertTrue(restored.cursor is FetchCursor.NextUrl)
        assertEquals(7, restored.logicalPageIndex)
    }

    // #16 Metadata stale, fingerprint baru -> ANOMALY_ADVANCED, tidak salah menandai loop
    @Test
    fun scenario16_staleMetadataWithNewFingerprintIsAnomalyAdvancedNotLoop() {
        val lua = builtInSource("src_luacomic")
        val items = (31..60).map { sampleDraft(lua, it) }
        val eval = PageAdvanceVerifier.evaluate(
            requestedPageIndex = 2,
            reportedCurrentPage = 1,
            items = items,
            previousFingerprints = listOf("older_page_fp"),
            hasValidNextCursor = true
        )
        assertEquals(PageAdvanceDecision.ANOMALY_ADVANCED, eval.decision)
        assertNotNull(eval.anomalyNote)
    }

    // #17 Halaman dengan sebagian item sama / beda urutan
    @Test
    fun scenario17_partialOverlapAdvancesWhileIdenticalReorderedSetIsStale() {
        val lua = builtInSource("src_luacomic")
        val page1 = (1..30).map { sampleDraft(lua, it) }
        val fp1 = CatalogPageResult.computeDraftPageFingerprint(page1)!!

        val reorderedSame = page1.reversed()
        val evalReordered = PageAdvanceVerifier.evaluate(
            requestedPageIndex = 2,
            reportedCurrentPage = 2,
            items = reorderedSame,
            previousFingerprints = listOf(fp1),
            hasValidNextCursor = true
        )
        assertEquals(PageAdvanceDecision.STALE, evalReordered.decision)

        val partialOverlap = page1.take(5) + (31..55).map { sampleDraft(lua, it) }
        val evalPartial = PageAdvanceVerifier.evaluate(
            requestedPageIndex = 2,
            reportedCurrentPage = 2,
            items = partialOverlap,
            previousFingerprints = listOf(fp1),
            hasValidNextCursor = true
        )
        assertEquals(PageAdvanceDecision.ADVANCED, evalPartial.decision)
    }

    // #18 Request multi-source ke coordinator ditolak eksplisit tanpa HTTP
    @Test
    fun scenario18_multiSourceWaveRequestRejectedWithoutHttpRequests() = runBlocking {
        val httpCount = AtomicInteger(0)
        val fetcher = MultiSourceFetcher(
            client = buildClient { _, _ ->
                httpCount.incrementAndGet()
                Triple(200, "{}", "application/json")
            }
        )
        val store = InMemoryWavePaginationStore()
        val port = FakePort()
        var thrown: Throwable? = null
        try {
            WaveFetchCoordinator.runWave(
                fetcher = fetcher,
                store = store,
                libraryPort = port,
                sources = listOf(builtInSource("src_luacomic"), builtInSource("src_valirscan")),
                existingLibrary = emptyList(),
                selectedSourceIds = setOf("src_luacomic", "src_valirscan")
            )
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(thrown is IllegalArgumentException)
        assertEquals(0, httpCount.get())
    }

    // #19 Fallback mencapai batas percobaan (MAX_TOTAL_ATTEMPTS_PER_WAVE = 40)
    @Test
    fun scenario19_attemptBudgetCapStopsCleanlyHoldingCursorAndLogicalPageIndex() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val port = FakePort()
        (1..300).forEach { i ->
            val t = "Budget Seed $i"
            port.persisted[normalizeTitleKey(t)] = ManhwaItem(
                id = "bseed_$i",
                title = t,
                normalizedKey = normalizeTitleKey(t),
                sourceUrls = listOf("https://luacomic.org/series/budget-seed-$i"),
                externalId = "budget-seed-$i"
            )
        }
        val client = buildClient { url, _ ->
            if (url.contains("api.luacomic.org/query") && url.contains("page=")) {
                Triple(500, "err", "text/plain")
            } else if (url.contains("api.luacomic.org/query") && url.contains("offset=")) {
                Triple(500, "err", "text/plain")
            } else if (url.contains("luacomic.org/api/query")) {
                Triple(500, "err", "text/plain")
            } else {
                val p = Regex("page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
                val start = (p - 1) * 30 + 1
                val links = (start until start + 30).joinToString("\n") { i ->
                    """<a href="/series/budget-seed-$i"><img src="https://media.luacomic.org/$i.webp" /><span>Budget Seed $i</span></a>"""
                }
                Triple(200, "<html><body>$links</body></html>", "text/html")
            }
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            activeSource = lua,
            existingLibrary = port.persisted.values.toList()
        )
        assertEquals(WaveCompletionReason.ATTEMPT_BUDGET_REACHED, summary.completionReason)
        assertEquals(SiteCatalogHandlerRegistry.MAX_TOTAL_ATTEMPTS_PER_WAVE, summary.totalHttpAttempts)
        assertEquals(11, store.readPairCursorState(lua, "").logicalPageIndex)
    }

    // #20 URL fallback ditolak validator -> tidak ada HTTP request ke host terlarang
    @Test
    fun scenario20_forbiddenFallbackOrRedirectUrlBlockedBeforeHttp() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val requestedHosts = CopyOnWriteArrayList<String>()
        val client = buildClient { url, _ ->
            requestedHosts.add(url)
            Triple(200, "{}", "application/json")
        }
        val fetcher = MultiSourceFetcher(client = client)
        val res = fetcher.fetchCatalogPage(
            source = lua,
            cursor = FetchCursor.NextUrl("https://evil.attacker.example/steal?page=2"),
            logicalPageIndex = 2
        )
        assertEquals(PageStatus.CURSOR_INVALID, res.status)
        assertEquals(0, requestedHosts.size)
    }

    // #21-#23 PendingPageCheckpoint di Room staging: kuota tengah halaman, lanjut wave checkpoint dulu, tahan reorder katalog
    @Test
    fun scenarios21to23_midPageCheckpointInRoomSurvivesRestartAndCatalogReordering() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val dbFile = File.createTempFile("cp_room_", ".db", context.cacheDir)
        dbFile.delete()
        val port = FakePort()
        val requestedPages = CopyOnWriteArrayList<Int>()
        var serverShuffledCatalog = false

        val client = buildClient { url, _ ->
            val p = Regex("page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            requestedPages.add(p)
            if (serverShuffledCatalog) {
                // Page 2 has 25 titles so 5 remaining from Page 1 checkpoint + 25 = 30 exact wave quota
                Triple(200, buildHeanJson("Reordered", (500..524).toList(), currentPage = p, lastPage = 5), "application/json")
            } else {
                val ids = if (p == 1) (1..35).toList() else (36..65).toList()
                Triple(200, buildHeanJson("Mid", ids, currentPage = p, lastPage = 3), "application/json")
            }
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()

        try {
            val db1 = Room.databaseBuilder(context, HalamanDatabase::class.java, dbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
            val cpStore1 = RoomPendingPageCheckpointStore(db1.waveStagingDao())
            val (sum1, _) = WaveFetchCoordinator.runWave(
                fetcher = fetcher,
                store = store,
                libraryPort = port,
                activeSource = lua,
                existingLibrary = port.persisted.values.toList(),
                checkpointStore = cpStore1
            )
            assertEquals(30, sum1.newlyAddedCount)
            assertTrue(sum1.hasPendingCheckpoint)
            assertNull(store.readPairCursorState(lua, "").cursor)
            assertEquals(1, store.readPairCursorState(lua, "").logicalPageIndex)
            val savedCp = cpStore1.readCheckpoint(lua, "")
            assertNotNull(savedCp)
            assertEquals(35, savedCp!!.candidates.size)
            assertEquals(30, savedCp.nextCandidateIndex)
            db1.close()

            serverShuffledCatalog = true
            requestedPages.clear()
            val db2 = Room.databaseBuilder(context, HalamanDatabase::class.java, dbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
            val cpStore2 = RoomPendingPageCheckpointStore(db2.waveStagingDao())
            val (sum2, _) = WaveFetchCoordinator.runWave(
                fetcher = fetcher,
                store = store,
                libraryPort = port,
                activeSource = lua,
                existingLibrary = port.persisted.values.toList(),
                checkpointStore = cpStore2
            )
            assertEquals(30, sum2.newlyAddedCount)
            (31..35).forEach { id ->
                assertTrue("Checkpoint candidate Mid Title $id must not be lost", port.persisted.containsKey(normalizeTitleKey("Mid Title $id")))
            }
            assertFalse(requestedPages.contains(1))
            assertNull(cpStore2.readCheckpoint(lua, ""))
            db2.close()
        } finally {
            dbFile.delete()
        }
    }

    // #24 4 fallback pada satu halaman -> logicalPagesVisited = 1, 4 HTTP attempt
    @Test
    fun scenario24_fourFallbacksOnOneLogicalPageCountAs1VisitedAnd4HttpAttempts() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val httpCount = AtomicInteger(0)
        val client = buildClient { _, _ ->
            httpCount.incrementAndGet()
            Triple(500, "err", "text/plain")
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakePort()
        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            activeSource = lua,
            existingLibrary = emptyList()
        )
        assertEquals(1, summary.logicalPagesVisited)
        assertEquals(4, summary.totalHttpAttempts)
        assertEquals(4, httpCount.get())
    }

    // #25 Metadata anomali & cursor progression -> PageNumber(3), bukan PageNumber(2)
    @Test
    fun scenario25_anomalousCurrentPage1OnPage2AdvancesCursorToPage3() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val client = buildClient { _, _ ->
            Triple(200, buildHeanJson("Anom", (31..60).toList(), currentPage = 1, lastPage = 5), "application/json")
        }
        val fetcher = MultiSourceFetcher(client = client)
        val res = fetcher.fetchCatalogPage(
            source = lua,
            cursor = FetchCursor.PageNumber(2),
            logicalPageIndex = 2
        )
        assertEquals(PageStatus.HAS_NEXT, res.status)
        assertEquals("ANOMALY_ADVANCED", res.verifierDecision)
        assertEquals(FetchCursor.PageNumber(3), res.nextCursor)
    }

    // #26 Kredensial pada mirror Asura: Cookie/Referer dari asurascans.com tidak ikut terkirim ke asuracomic.net
    @Test
    fun scenario26_asuraCredentialsSentOnlyToPrimaryHostAndStrippedOnMirror() = runBlocking {
        val asura = builtInSource("src_asurascan")
        val seenHeadersByHost = mutableMapOf<String, Map<String, String>>()
        val client = buildClient { url, headers ->
            val host = java.net.URI(url).host.lowercase()
            seenHeadersByHost[host] = headers
            when {
                host.contains("asurascans.com") && url.contains("/api/series") ->
                    Triple(404, "{}", "application/json")
                host.contains("asuracomic.net") ->
                    Triple(
                        200,
                        """<html><body><a href="/series/mirror-blade-1234abcd"><img src="https://gg.asuracomic.net/m.webp" /><span>Mirror Blade</span></a></body></html>""",
                        "text/html"
                    )
                else -> Triple(404, "", "text/html")
            }
        }
        val fetcher = MultiSourceFetcher(
            client = client,
            cookieProvider = { "cf_clearance=secret_cookie_value" }
        )
        val res = fetcher.fetchCatalogPage(asura, FetchCursor.PageNumber(1))
        assertEquals(PageStatus.HAS_NEXT, res.status)
        val primaryHeaders = seenHeadersByHost["asurascans.com"] ?: emptyMap()
        val mirrorHeaders = seenHeadersByHost["asuracomic.net"] ?: emptyMap()
        assertEquals("cf_clearance=secret_cookie_value", primaryHeaders["Cookie"])
        assertNull("Cookie MUST NOT leak to asuracomic.net mirror", mirrorHeaders["Cookie"])
        assertNull("Referer from primary MUST NOT be forced on untrusted mirror", mirrorHeaders["Referer"])
    }

    // #27 JSON schema berubah (HTTP 200) -> tidak salah menyatakan EXHAUSTED
    @Test
    fun scenario27_http200UnknownJsonSchemaClassifiedAsUnsupportedNeverExhausted() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val fetcherUnknown = MultiSourceFetcher(
            client = buildClient { _, _ ->
                Triple(200, """{"unexpected_schema":[{"name":"Something"}]}""", "application/json")
            }
        )
        val unknownRes = fetcherUnknown.fetchCatalogPage(lua, FetchCursor.PageNumber(1))
        assertEquals(PageStatus.UNSUPPORTED, unknownRes.status)
        assertNotEquals(PageStatus.EXHAUSTED, unknownRes.status)

        val fetcherMalformed = MultiSourceFetcher(
            client = buildClient { _, _ ->
                Triple(200, """{"data":[{"id":1,"title":"Truncated""", "application/json")
            }
        )
        val malformedRes = fetcherMalformed.fetchCatalogPage(lua, FetchCursor.PageNumber(1))
        assertEquals(PageStatus.TRANSIENT_FAILURE, malformedRes.status)
        assertNotEquals(PageStatus.EXHAUSTED, malformedRes.status)

        val fetcherEmpty = MultiSourceFetcher(
            client = buildClient { _, _ ->
                Triple(200, """{"data":[]}""", "application/json")
            }
        )
        val emptyRes = fetcherEmpty.fetchCatalogPage(lua, FetchCursor.PageNumber(2))
        assertEquals(PageStatus.EXHAUSTED, emptyRes.status)
    }

    // #28 MangaDex cursor non-offset + rate limiter global + 10.000 limit math
    @Test
    fun scenario28_mangaDexRejectsNonOffsetBeforeHttpAndEnforcesRateLimiterAnd10000Cap() = runBlocking {
        val md = builtInSource("src_mangadex")
        val httpCalls = AtomicInteger(0)
        val requestedUrls = CopyOnWriteArrayList<String>()

        val fetcher = MultiSourceFetcher(
            client = buildClient { url, _ ->
                httpCalls.incrementAndGet()
                requestedUrls.add(url)
                val items = (1..10).joinToString(",") { i ->
                    """{"id":"md-cap-$i","type":"manga","attributes":{"title":{"en":"Cap Title $i"},"status":"ongoing"}}"""
                }
                Triple(200, """{"total":15000,"data":[$items]}""", "application/json")
            }
        )

        listOf(
            FetchCursor.PageNumber(2),
            FetchCursor.NextUrl("https://api.mangadex.org/manga?offset=30"),
            FetchCursor.CursorToken("tok_123")
        ).forEach { invalidCursor ->
            val res = fetcher.fetchCatalogPage(md, invalidCursor, logicalPageIndex = 2)
            assertEquals(PageStatus.CURSOR_INVALID, res.status)
            assertEquals("No HTTP request may be sent for invalid MangaDex cursor", 0, httpCalls.get())
        }

        val capRes = fetcher.fetchCatalogPage(md, FetchCursor.Offset(9990, 30), logicalPageIndex = 334)
        assertEquals(1, httpCalls.get())
        assertTrue(requestedUrls.single().contains("limit=10"))
        assertEquals(PageStatus.EXHAUSTED, capRes.status)
        assertNull(capRes.nextCursor)

        val recordedDelays = mutableListOf<Long>()
        var fakeNow = 1000L
        MangaDexRateLimiter.resetForTest()
        MangaDexRateLimiter.clockProvider = { fakeNow }
        MangaDexRateLimiter.delayProvider = { ms: Long ->
            recordedDelays.add(ms)
            fakeNow += ms
        }
        MangaDexRateLimiter.awaitPermit()
        fakeNow += 50L
        MangaDexRateLimiter.awaitPermit()
        assertEquals(listOf(160L), recordedDelays)
    }

    // #29 Regresi AdonisJS next_page_url="/?page=2" & fallback saat NextUrl mengembalikan HTML HTTP 200
    @Test
    fun scenario29_luacomicIgnoresRootNextPageUrlAndFallsBackFromHtmlNextUrl() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val fetcher = MultiSourceFetcher(
            client = buildClient { url, _ ->
                when {
                    url.contains("//luacomic.org/query") || (url.endsWith("luacomic.org/?page=2")) ->
                        Triple(200, "<!DOCTYPE html><html><body>Homepage HTML</body></html>", "text/html")
                    url.contains("api.luacomic.org/query") && url.contains("page=1") ->
                        Triple(200, buildHeanJson("LuaRoot", (1..30).toList(), currentPage = 1, lastPage = 5, nextPageUrl = "/?page=2"), "application/json")
                    url.contains("api.luacomic.org/query") && url.contains("page=2") ->
                        Triple(200, buildHeanJson("LuaRoot", (31..60).toList(), currentPage = 2, lastPage = 5, nextPageUrl = "/?page=3"), "application/json")
                    else -> Triple(404, "{}", "application/json")
                }
            }
        )

        // 1) Page 1 returning next_page_url="/?page=2" must NOT produce NextUrl("https://luacomic.org/?page=2")
        val page1 = fetcher.fetchCatalogPage(lua, FetchCursor.PageNumber(1), logicalPageIndex = 1)
        assertEquals(PageStatus.HAS_NEXT, page1.status)
        assertEquals(FetchCursor.PageNumber(2), page1.nextCursor)

        // 2) Already-persisted root NextUrl("https://luacomic.org/?page=2") must recover via fallback ladder
        val recoveredFromRoot = fetcher.fetchCatalogPage(
            lua,
            FetchCursor.NextUrl("https://luacomic.org/?page=2"),
            logicalPageIndex = 2
        )
        assertEquals(PageStatus.HAS_NEXT, recoveredFromRoot.status)
        assertEquals(30, recoveredFromRoot.items.size)
        assertEquals("LuaRoot Title 31", recoveredFromRoot.items.first().title)

        // 3) Non-root NextUrl returning HTTP 200 HTML must fall back to api_page/api_offset instead of failing at 1 attempt
        val recoveredFromHtmlNextUrl = fetcher.fetchCatalogPage(
            lua,
            FetchCursor.NextUrl("https://luacomic.org/query?page=2"),
            logicalPageIndex = 2
        )
        assertEquals(PageStatus.HAS_NEXT, recoveredFromHtmlNextUrl.status)
        assertEquals(30, recoveredFromHtmlNextUrl.items.size)
        assertTrue(recoveredFromHtmlNextUrl.attempts.size >= 2)
        assertEquals("MALFORMED_JSON", recoveredFromHtmlNextUrl.attempts.first().verifierDecision)
    }

    // #30 Switch tunggal saling eksklusif: nyalakan Valirscan otomatis matikan lainnya, larang matikan satu-satunya aktif, Smart Search tetap 6 situs
    @Test
    fun scenario30_singleActiveSwitchTogglesMutuallyExclusiveAndKeepsSmartSearchAllSixSites() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val valir = builtInSource("src_valirscan")
        val requestedFetchUrls = CopyOnWriteArrayList<String>()
        val requestedSearchUrls = CopyOnWriteArrayList<String>()
        val client = buildClient { url, _ ->
            if (url.contains("query_string=") ||
                url.contains("mangadex.org/manga") ||
                url.contains("series?name=") ||
                url.contains("searchTerm=") ||
                url.contains("asurascans.com")
            ) {
                requestedSearchUrls.add(url)
                Triple(200, """{"data":[]}""", "application/json")
            } else {
                requestedFetchUrls.add(url)
                val prefix = if (url.contains("valirscans")) "ValirItem" else "LuaItem"
                Triple(200, buildHeanJson(prefix, (1..30).toList(), currentPage = 1, lastPage = 3), "application/json")
            }
        }
        val fetcher = MultiSourceFetcher(client = client)
        val prefs = ReaderPreferencesRepository(context)
        prefs.clearFetchPageCursors()
        prefs.setActiveFetchSourceId(lua.id)
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher, paginationStore = prefs)
        val vm = HalamanViewModel(uid = "guest", repository = repo, prefsRepository = prefs, isGuest = true)
        val messages = CopyOnWriteArrayList<String>()
        val uiSub = launch { vm.uiState.collect {} }
        val msgSub = launch { vm.messages.collect { messages.add(it) } }
        try {
            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.sources.size == 6) return@repeat
                delay(20L)
            }

            // Toggle Valirscan ON -> Valirscan enabled, Luacomic & all others OFF, activeFetchSourceId = Valirscan
            vm.toggleSourceEnabled(valir, true)
            repeat(30) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                val srcs = vm.uiState.value.sources
                if (vm.uiState.value.preferences.activeFetchSourceId == valir.id &&
                    srcs.count { it.enabled } == 1 &&
                    srcs.first { it.id == valir.id }.enabled
                ) return@repeat
                delay(25L)
            }
            val srcsAfterToggle = vm.uiState.value.sources
            assertEquals(valir.id, vm.uiState.value.preferences.activeFetchSourceId)
            assertEquals(1, srcsAfterToggle.count { it.enabled })
            assertTrue(srcsAfterToggle.first { it.id == valir.id }.enabled)
            assertFalse(srcsAfterToggle.first { it.id == lua.id }.enabled)

            // Trying to turn OFF the only active site keeps it active and emits an explanatory message
            vm.toggleSourceEnabled(srcsAfterToggle.first { it.id == valir.id }, false)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(25L)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(valir.id, vm.uiState.value.preferences.activeFetchSourceId)
            assertTrue(vm.uiState.value.sources.first { it.id == valir.id }.enabled)
            assertTrue(messages.any { it.contains("1 situs aktif", ignoreCase = true) || it.contains("1 active site", ignoreCase = true) })

            // Batch fetch now hits Valirscan, NOT Luacomic
            vm.syncAllSources()
            repeat(120) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (!vm.uiState.value.isSyncingSources && vm.lastSyncDiagnostics.value != null) return@repeat
                delay(25L)
            }
            assertEquals(valir.id, vm.lastSyncDiagnostics.value?.activeSourceId)
            assertTrue(requestedFetchUrls.isNotEmpty())
            assertTrue(requestedFetchUrls.all { it.contains("valirscans") })

            // Smart Search still hits ALL 6 default sites even though 5 are OFF for Fetch
            vm.triggerSmartGlobalSearch("Solo Leveling")
            repeat(150) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.smartSearchHasSearched &&
                    !vm.uiState.value.isSearchingGlobal &&
                    requestedSearchUrls.any { it.contains("mangadex") }
                ) return@repeat
                delay(25L)
            }
            assertTrue(requestedSearchUrls.any { it.contains("luacomic") })
            assertTrue(requestedSearchUrls.any { it.contains("valirscans") })
            assertTrue(requestedSearchUrls.any { it.contains("mangadex") })
        } finally {
            uiSub.cancel()
            msgSub.cancel()
        }
    }

    // #31 Luacomic Hal. 1-3 -> pindah Valirscan mulai Hal. 1 -> kembali Luacomic lanjut Hal. 4
    @Test
    fun scenario31_crossSiteCursorIsolationStartsNewSiteAtPage1AndResumesPreviousSiteAtPage4() = runBlocking {
        val lua = builtInSource("src_luacomic")
        val valir = builtInSource("src_valirscan")
        val requestedLuaPages = CopyOnWriteArrayList<Int>()
        val requestedValirPages = CopyOnWriteArrayList<Int>()
        val client = buildClient { url, _ ->
            val pageNum = Regex("[?&]page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            when {
                url.contains("luacomic.org/query") -> {
                    requestedLuaPages.add(pageNum)
                    val start = ((pageNum - 1) * 10) + 1
                    val ids = (start until start + 10).toList()
                    Triple(200, buildHeanJson("LuaSeq", ids, currentPage = pageNum, lastPage = 6), "application/json")
                }
                url.contains("valirscans.org/api/query") || url.contains("valirscans.org/query") -> {
                    requestedValirPages.add(pageNum)
                    val start = ((pageNum - 1) * 30) + 1
                    val ids = (start until start + 30).toList()
                    Triple(200, buildHeanJson("ValirSeq", ids, currentPage = pageNum, lastPage = 4), "application/json")
                }
                else -> Triple(404, "{}", "application/json")
            }
        }
        val fetcher = MultiSourceFetcher(client = client)
        val prefs = ReaderPreferencesRepository(context)
        prefs.clearFetchPageCursors()
        prefs.setActiveFetchSourceId(lua.id)
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher, paginationStore = prefs)
        val vm = HalamanViewModel(uid = "guest", repository = repo, prefsRepository = prefs, isGuest = true)
        val uiSub = launch { vm.uiState.collect {} }
        try {
            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.sources.size == 6) return@repeat
                delay(20L)
            }

            // 1) Fetch Luacomic (10 items/page * 3 pages = 30 quota -> advances cursor to Page 4)
            vm.syncAllSources()
            repeat(150) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (!vm.uiState.value.isSyncingSources && vm.lastSyncDiagnostics.value?.activeSourceId == lua.id) return@repeat
                delay(25L)
            }
            assertEquals(listOf(1, 2, 3), requestedLuaPages)
            val prefsAfterLua = prefs.preferencesFlow.first()
            assertEquals(4, com.example.data.model.resolveSourceResumePageNumber(lua, prefsAfterLua))
            assertEquals(1, com.example.data.model.resolveSourceResumePageNumber(valir, prefsAfterLua))

            // 2) Switch to Valirscan -> Valirscan starts from Page 1
            vm.toggleSourceEnabled(valir, true)
            repeat(30) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.preferences.activeFetchSourceId == valir.id) return@repeat
                delay(20L)
            }
            vm.syncAllSources()
            repeat(150) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (!vm.uiState.value.isSyncingSources && vm.lastSyncDiagnostics.value?.activeSourceId == valir.id) return@repeat
                delay(25L)
            }
            assertEquals(listOf(1), requestedValirPages)

            // 3) Switch back to Luacomic -> Luacomic resumes from Page 4 (never re-fetches 1..3)
            vm.toggleSourceEnabled(lua, true)
            repeat(30) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.preferences.activeFetchSourceId == lua.id) return@repeat
                delay(20L)
            }
            val prefsBeforeSecondLua = prefs.preferencesFlow.first()
            assertEquals(4, com.example.data.model.resolveSourceResumePageNumber(lua, prefsBeforeSecondLua))

            requestedLuaPages.clear()
            vm.syncAllSources()
            repeat(150) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (!vm.uiState.value.isSyncingSources && requestedLuaPages.isNotEmpty()) return@repeat
                delay(25L)
            }
            assertEquals(4, requestedLuaPages.first())
            assertFalse(requestedLuaPages.any { it <= 3 })
        } finally {
            uiSub.cancel()
        }
    }
}
