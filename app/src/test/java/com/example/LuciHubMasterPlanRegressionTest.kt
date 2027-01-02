package com.example

import android.app.Application
import android.webkit.WebView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil.network.HttpException
import coil.request.CachePolicy
import com.example.core.AndroidHeadlessWebViewProvider
import com.example.core.AppStrings
import com.example.core.CdnCooldownException
import com.example.core.CoverHeaderPolicy
import com.example.core.CoverHeaderTier
import com.example.core.CoverRecoveryAction
import com.example.core.CoverRetryBudget
import com.example.core.HeadlessCaptureOutcome
import com.example.core.ImageFailure
import com.example.core.LocalAppStrings
import com.example.core.MangaDexCoverStage
import com.example.core.NetworkImageLoader
import com.example.core.WebViewDiagnostics
import com.example.core.WebViewEnvSnapshot
import com.example.data.local.GuestManhwaEntity
import com.example.data.local.HalamanDatabase
import com.example.data.model.AdapterType
import com.example.data.model.BulkGetSummary
import com.example.data.model.CandidateProcessingState
import com.example.data.model.ChapterAccessState
import com.example.data.model.ChapterSummary
import com.example.data.model.FetchAttemptDiagnostic
import com.example.data.model.FetchWaveTimingBreakdown
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.SourceStatusSummary
import com.example.data.model.WaveCompletionReason
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.MangaDexRateLimiter
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.InMemoryWavePaginationStore
import com.example.data.repository.RoomPendingPageCheckpointStore
import com.example.data.repository.WaveFetchCoordinator
import com.example.data.repository.WaveLibraryPort
import com.example.data.repository.WavePaginationStore
import com.example.ui.components.BulkGetResultDialog
import com.example.ui.components.WebViewVerificationState
import com.example.ui.components.WebViewVerificationUiSnapshot
import com.example.ui.components.reduceWebViewPageFinished
import com.example.ui.components.reduceWebViewRenderProcessGone
import com.example.ui.screens.DetailScreen
import com.example.ui.theme.HalamanTheme
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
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
import java.io.IOException
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class LuciHubMasterPlanRegressionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        MangaDexRateLimiter.resetForTest()
    }

    @After
    fun tearDown() {
        MangaDexRateLimiter.resetForTest()
    }

    private fun testManhwa(
        id: String = "manhwa_md_1",
        sourceId: String = "src_mangadex",
        title: String = "MangaDex Regression Title"
    ) = ManhwaItem(
        id = id,
        title = title,
        synopsis = "Regression synopsis",
        coverUrl = "https://uploads.mangadex.org/covers/abc/cover.jpg.512.jpg",
        author = "Tester",
        status = ManhwaStatus.ONGOING.name,
        rating = 4.5,
        totalChapters = 10,
        rawTags = listOf("Action"),
        normalizedGenres = listOf("Action"),
        primarySourceId = sourceId,
        sourceNames = listOf(if (sourceId == "src_mangadex") "MangaDex API" else "ValirScan"),
        sourceUrls = listOf(if (sourceId == "src_mangadex") "https://mangadex.org/title/abc" else "https://valirscan.test/series/abc")
    )

    // --- P0-B1: Exact Host Routing & Honest APP_USER_AGENT ---

    @Test
    fun `exact host check and image request remove Chrome Pixel UA for all CDNs`() {
        assertEquals("LuciHub/1.0 (Android)", NetworkImageLoader.APP_USER_AGENT)
        assertTrue(NetworkImageLoader.isExactMangaDexCoverHost("uploads.mangadex.org"))
        assertTrue(NetworkImageLoader.isExactMangaDexCoverHost("UPLOADS.MANGADEX.ORG."))
        assertFalse(NetworkImageLoader.isExactMangaDexCoverHost("mangadex.network"))
        assertFalse(NetworkImageLoader.isExactMangaDexCoverHost("uploads.mangadex.org.evil.com"))
        assertFalse(NetworkImageLoader.isExactMangaDexCoverHost("evil-uploads.mangadex.org"))

        val mdReq = NetworkImageLoader.buildImageRequest(
            context = app,
            imageUrl = "https://uploads.mangadex.org/covers/11111111-1111-1111-1111-111111111111/abc.jpg.512.jpg",
            sourceOrChapterUrl = "https://valirscan.org/series/xyz"
        )
        val mdNetReq = NetworkImageLoader.buildImageRequest(
            context = app,
            imageUrl = "https://s1.mangadex.network/data/hash/1.png",
            sourceOrChapterUrl = "https://mangadex.org/chapter/123"
        )
        val luaReq = NetworkImageLoader.buildImageRequest(
            context = app,
            imageUrl = "https://media.luacomic.org/uploads/series/a/01.webp",
            sourceOrChapterUrl = "https://luacomic.org/series/a"
        )

        listOf(mdReq, mdNetReq, luaReq).forEach { req ->
            val ua = req.headers["User-Agent"].orEmpty()
            assertEquals(NetworkImageLoader.APP_USER_AGENT, ua)
            assertFalse(ua.contains("Chrome/"))
            assertFalse(ua.contains("Pixel"))
        }
        assertEquals("https://mangadex.org/", mdReq.headers["Referer"])
        assertNull(mdReq.headers["Origin"])
        assertEquals("https://mangadex.org/chapter/123", mdNetReq.headers["Referer"])
        assertEquals("https://mangadex.org", mdNetReq.headers["Origin"])
    }

    @Test
    fun `header interceptor enforces 2-stage MangaDex policy and strips Origin and Cookie`() {
        val capturedRequests = mutableListOf<Request>()
        val client = OkHttpClient.Builder()
            .addInterceptor(NetworkImageLoader.buildHeaderInterceptor())
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedRequests.add(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        // Stage 1: caller injects Origin, Cookie, and Chrome UA -> must be stripped/replaced
        val stage1Req = Request.Builder()
            .url("https://uploads.mangadex.org/covers/11111111-1111-1111-1111-111111111111/c1.jpg.512.jpg")
            .header("User-Agent", "Mozilla/5.0 Chrome/126.0.0.0")
            .header("Origin", "https://evil.test")
            .header("Cookie", "cf_clearance=secret123")
            .header("X-LuciHub-Header-Mode", CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_WITH_REFERER).modeToken)
            .build()
        client.newCall(stage1Req).execute().close()

        val wire1 = capturedRequests[0]
        assertEquals(NetworkImageLoader.APP_USER_AGENT, wire1.header("User-Agent"))
        assertEquals("https://mangadex.org/", wire1.header("Referer"))
        assertNull(wire1.header("Origin"))
        assertNull(wire1.header("Cookie"))
        assertNull(wire1.header("X-LuciHub-Header-Mode"))

        // Stage 2: APP_UA_ONLY drops Referer too
        val stage2Req = Request.Builder()
            .url("https://uploads.mangadex.org/covers/11111111-1111-1111-1111-111111111111/c1.jpg.512.jpg")
            .header("Origin", "https://mangadex.org")
            .header("Cookie", "session=abc")
            .header("X-LuciHub-Header-Mode", CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_ONLY).modeToken)
            .build()
        client.newCall(stage2Req).execute().close()

        val wire2 = capturedRequests[1]
        assertEquals(NetworkImageLoader.APP_USER_AGENT, wire2.header("User-Agent"))
        assertNull(wire2.header("Referer"))
        assertNull(wire2.header("Origin"))
        assertNull(wire2.header("Cookie"))
    }

    // --- P0-B2: Loopback HttpServer Dispatcher.maxRequestsPerHost = 3 ---

    @Test
    fun `shared image OkHttpClient limits concurrent requests per host to 3 against loopback HttpServer`() = runBlocking {
        val activeCount = AtomicInteger(0)
        val peakActive = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newFixedThreadPool(8)
        server.executor = executor
        server.createContext("/cover") { exchange ->
            val current = activeCount.incrementAndGet()
            peakActive.updateAndGet { prev -> maxOf(prev, current) }
            try {
                Thread.sleep(110)
                val body = "img".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            } finally {
                activeCount.decrementAndGet()
            }
        }
        server.start()
        try {
            val client = NetworkImageLoader.buildSharedOkHttpClient()
            assertEquals(3, client.dispatcher.maxRequestsPerHost)
            val port = server.address.port
            val codes = coroutineScope {
                (1..8).map { idx ->
                    async(Dispatchers.IO) {
                        val req = Request.Builder()
                            .url("http://127.0.0.1:$port/cover?n=$idx")
                            .build()
                        val call = client.newCall(req)
                        suspendCancellableCoroutine<Int> { cont ->
                            cont.invokeOnCancellation { call.cancel() }
                            call.enqueue(object : Callback {
                                override fun onFailure(call: Call, e: IOException) {
                                    if (cont.isActive) cont.resumeWithException(e)
                                }
                                override fun onResponse(call: Call, response: Response) {
                                    response.use { r ->
                                        if (cont.isActive) cont.resume(r.code)
                                    }
                                }
                            })
                        }
                    }
                }.awaitAll()
            }
            assertTrue(codes.all { it == 200 })
            assertTrue("Expected peak concurrency <= 3 but saw ${peakActive.get()}", peakActive.get() <= 3)
            assertTrue("Expected concurrent execution >= 2 but saw ${peakActive.get()}", peakActive.get() >= 2)
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    // --- P0-B2: Single Cooldown, Post-Min Jitter, Cancellation, 8-Way Recovery & RequestGeneration ---

    @Test
    fun `cooldown interceptor records 429 in MangaDexRateLimiter and short-circuits next call without blocking`() {
        var calls = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(NetworkImageLoader.buildCdnCooldownInterceptor())
            .addInterceptor(Interceptor { chain ->
                calls++
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "2")
                    .body("rate limit".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()

        val req = Request.Builder()
            .url("https://uploads.mangadex.org/covers/abc/test.jpg")
            .build()

        client.newCall(req).execute().use { resp ->
            assertEquals(429, resp.code)
        }
        assertEquals(1, calls)
        assertTrue(MangaDexRateLimiter.remainingCdnCooldownMs("uploads.mangadex.org") >= 1_500L)

        val startMs = System.currentTimeMillis()
        var thrown: CdnCooldownException? = null
        try {
            client.newCall(req).execute().close()
        } catch (e: CdnCooldownException) {
            thrown = e
        }
        val elapsedMs = System.currentTimeMillis() - startMs
        assertNotNull(thrown)
        assertTrue(thrown!!.fromLocalCooldown)
        assertTrue(thrown.retryAfterMs >= 1_000L)
        assertEquals("uploads.mangadex.org", thrown.host)
        assertTrue("Cooldown short-circuit should not sleep; took ${elapsedMs}ms", elapsedMs < 200L)
        assertEquals(1, calls)

        val detail = NetworkImageLoader.classifyImageFailureDetail(thrown)
        assertTrue(detail is ImageFailure.RateLimited429)
        assertTrue((detail as ImageFailure.RateLimited429).fromLocalCooldown)

        // Post-minimum jitter never shoots below Retry-After
        assertEquals(
            2_500L,
            MangaDexRateLimiter.nextRetryDelayWithPostMinJitter(2_500L, 600L) { 0L }
        )
        assertEquals(
            3_100L,
            MangaDexRateLimiter.nextRetryDelayWithPostMinJitter(2_500L, 600L) { 600L }
        )

        // Cancellation is never classified as an image load error
        assertNull(NetworkImageLoader.classifyImageFailureDetail(CancellationException("scroll")))
        assertNull(NetworkImageLoader.classifyImageFailureDetail(IOException(CancellationException("scroll"))))
    }

    @Test
    fun `8-way classification, MangaDex thumbnail fallback, retry caps, and WRITE_ONLY requestGeneration work accurately`() {
        fun mockHttpException(
            code: Int,
            url: String = "https://uploads.mangadex.org/covers/abc/file.jpg",
            headers: Map<String, String> = emptyMap()
        ): HttpException {
            val req = Request.Builder().url(url).build()
            val rb = Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("HTTP $code")
                .body("err".toResponseBody("text/plain".toMediaType()))
            headers.forEach { (k, v) -> rb.header(k, v) }
            return HttpException(rb.build())
        }

        assertTrue(NetworkImageLoader.classifyImageFailureDetail(mockHttpException(403)) is ImageFailure.AccessDenied403)
        assertTrue(NetworkImageLoader.classifyImageFailureDetail(mockHttpException(404)) is ImageFailure.NotFound404Or410)
        assertTrue(NetworkImageLoader.classifyImageFailureDetail(mockHttpException(410)) is ImageFailure.NotFound404Or410)
        assertTrue(
            NetworkImageLoader.classifyImageFailureDetail(
                mockHttpException(429, headers = mapOf("Retry-After" to "3"))
            ) == ImageFailure.RateLimited429(3_000L, fromLocalCooldown = false)
        )
        assertTrue(NetworkImageLoader.classifyImageFailureDetail(mockHttpException(502)) is ImageFailure.ServerError5xx)
        assertTrue(NetworkImageLoader.classifyImageFailureDetail(SocketTimeoutException("read timed out")) is ImageFailure.Timeout)
        assertTrue(
            NetworkImageLoader.classifyImageFailureDetail(
                mockHttpException(403, headers = mapOf("cf-mitigated" to "challenge"))
            ) is ImageFailure.ChallengeBlocked
        )
        assertTrue(NetworkImageLoader.classifyImageFailureDetail(IllegalStateException("Unable to decode image bitmap")) is ImageFailure.DecodeFailure)
        assertTrue(NetworkImageLoader.classifyImageFailureDetail(IOException("Connection reset")) is ImageFailure.NetworkOrOther)

        // MangaDex-only .512.jpg -> .256.jpg -> original on 404/410
        val u512 = "https://uploads.mangadex.org/covers/11111111-1111-1111-1111-111111111111/cover.jpg.512.jpg"
        val mdPolicy = CoverHeaderPolicy.MangaDexCoverPolicy(MangaDexCoverStage.APP_UA_WITH_REFERER)
        val (step1Action, budget1) = NetworkImageLoader.planNextRecovery(
            currentUrl = u512,
            currentPolicy = mdPolicy,
            failure = ImageFailure.NotFound404Or410(404),
            budget = CoverRetryBudget()
        )
        assertTrue(step1Action is CoverRecoveryAction.RetryNow)
        val r1 = step1Action as CoverRecoveryAction.RetryNow
        assertEquals(
            "https://uploads.mangadex.org/covers/11111111-1111-1111-1111-111111111111/cover.jpg.256.jpg",
            r1.nextUrl
        )
        assertEquals(mdPolicy, r1.nextPolicy)
        assertTrue(r1.bypassCache)

        val (step2Action, budget2) = NetworkImageLoader.planNextRecovery(
            currentUrl = r1.nextUrl,
            currentPolicy = r1.nextPolicy,
            failure = ImageFailure.NotFound404Or410(404),
            budget = budget1
        )
        assertTrue(step2Action is CoverRecoveryAction.RetryNow)
        assertEquals(
            "https://uploads.mangadex.org/covers/11111111-1111-1111-1111-111111111111/cover.jpg",
            (step2Action as CoverRecoveryAction.RetryNow).nextUrl
        )

        val step2ReqUrl = (step2Action as CoverRecoveryAction.RetryNow).nextUrl
        val (step3Action, _) = NetworkImageLoader.planNextRecovery(
            currentUrl = step2ReqUrl,
            currentPolicy = r1.nextPolicy,
            failure = ImageFailure.NotFound404Or410(404),
            budget = budget2
        )
        assertEquals(CoverRecoveryAction.StopExhausted, step3Action)

        // Non-MangaDex URL never gets .512->.256 rewrite
        val (other404Action, _) = NetworkImageLoader.planNextRecovery(
            currentUrl = "https://cdn.example.com/covers/art.512.jpg",
            currentPolicy = CoverHeaderPolicy.GenericCoverPolicy(CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN),
            failure = ImageFailure.NotFound404Or410(404),
            budget = CoverRetryBudget()
        )
        assertEquals(CoverRecoveryAction.StopExhausted, other404Action)

        // Challenge stops immediately
        val (cfAction, _) = NetworkImageLoader.planNextRecovery(
            currentUrl = u512,
            currentPolicy = mdPolicy,
            failure = ImageFailure.ChallengeBlocked,
            budget = CoverRetryBudget()
        )
        assertEquals(CoverRecoveryAction.StopExhausted, cfAction)

        // 429 retry budget stops cleanly after MAX_RATE_LIMIT_RETRIES
        var rlBudget = CoverRetryBudget()
        repeat(NetworkImageLoader.MAX_RATE_LIMIT_RETRIES) {
            val (act, nextB) = NetworkImageLoader.planNextRecovery(
                currentUrl = u512,
                currentPolicy = mdPolicy,
                failure = ImageFailure.RateLimited429(1_200L),
                budget = rlBudget,
                jitterRoll = { 0L }
            )
            assertTrue(act is CoverRecoveryAction.RetryNow)
            assertTrue((act as CoverRecoveryAction.RetryNow).delayMs >= 1_200L)
            rlBudget = nextB
        }
        val (exhaustedRl, _) = NetworkImageLoader.planNextRecovery(
            currentUrl = u512,
            currentPolicy = mdPolicy,
            failure = ImageFailure.RateLimited429(1_200L),
            budget = rlBudget,
            jitterRoll = { 0L }
        )
        assertEquals(CoverRecoveryAction.StopExhausted, exhaustedRl)

        // Request generation + WRITE_ONLY bypass cache on retries
        val retryReq = NetworkImageLoader.buildImageRequest(
            context = app,
            imageUrl = u512,
            requestGeneration = 2,
            bypassCache = true
        )
        assertEquals(2, retryReq.parameters.value<Int>("lu_gen"))
        assertEquals(CachePolicy.WRITE_ONLY, retryReq.memoryCachePolicy)
        assertEquals(CachePolicy.WRITE_ONLY, retryReq.diskCachePolicy)
    }

    // --- P0-A1: WebView Compatibility, Interactive Challenge, RenderProcessGone & Diagnostics ---

    @Test
    fun `WebView challenge stays interactive despite cf_clearance cookie and render gone diagnostics record priority and didCrash`() = runTest {
        val base = WebViewVerificationUiSnapshot(
            state = WebViewVerificationState.LOADING,
            mainFrameUrl = "https://vortexscan.org/"
        )
        val afterChallenge = reduceWebViewPageFinished(
            current = base,
            url = "https://vortexscan.org/cdn-cgi/challenge-platform/h/b",
            hasCookie = true,
            challengeDetected = true,
            durationMs = 450L
        )
        assertEquals(WebViewVerificationState.CHALLENGE_REQUIRED, afterChallenge.state)
        assertFalse(afterChallenge.isErrorState)

        val afterClean = reduceWebViewPageFinished(
            current = afterChallenge,
            url = "https://vortexscan.org/series",
            hasCookie = true,
            challengeDetected = false,
            durationMs = 600L
        )
        assertEquals(WebViewVerificationState.SUCCESS, afterClean.state)

        val crashed = reduceWebViewRenderProcessGone(
            current = base,
            didCrash = true,
            rendererPriorityAtExit = WebView.RENDERER_PRIORITY_IMPORTANT,
            durationMs = 120L
        )
        assertEquals(WebViewVerificationState.RENDER_PROCESS_GONE, crashed.state)
        assertEquals(true, crashed.didCrash)
        assertEquals(WebView.RENDERER_PRIORITY_IMPORTANT, crashed.rendererPriorityAtExit)
        assertTrue(crashed.message.contains("crash", ignoreCase = true))

        val evicted = reduceWebViewRenderProcessGone(
            current = base,
            didCrash = false,
            rendererPriorityAtExit = WebView.RENDERER_PRIORITY_BOUND,
            durationMs = 120L
        )
        assertEquals(false, evicted.didCrash)
        assertEquals(WebView.RENDERER_PRIORITY_BOUND, evicted.rendererPriorityAtExit)
        assertTrue(evicted.message.contains("memori", ignoreCase = true))

        // Low-performance mode returns structured SKIPPED_LOW_PERFORMANCE outcome
        val headless = AndroidHeadlessWebViewProvider(app, isLowPerformanceEnabled = { true })
        val headlessRes = headless.captureBatchWithOutcome(listOf("https://vortexscan.org/"))
        assertEquals(HeadlessCaptureOutcome.SKIPPED_LOW_PERFORMANCE, headlessRes.outcome)

        // Diagnostics log captures device/sdk/host/priority/didCrash and omits secrets/cookies
        val log = WebViewDiagnostics.formatSanitizedLog(
            surface = "visible",
            event = "render_process_gone",
            env = WebViewEnvSnapshot(
                deviceModel = "Redmi Note 10 Pro",
                sdkInt = 33,
                miuiVersion = "V14",
                providerPackage = "com.google.android.webview",
                providerVersion = "126.0",
                defaultUserAgent = "Mozilla/5.0 (Linux; Android 13; M2101K6G) AppleWebKit/537.36"
            ),
            initialUrl = "https://vortexscan.org/?cookie=secret_val&token=abc",
            finalUrl = "https://vortexscan.org/series",
            durationMs = 310L,
            didCrash = true,
            rendererPriorityAtExit = WebView.RENDERER_PRIORITY_IMPORTANT,
            outcome = "RENDER_PROCESS_GONE"
        )
        assertTrue(log.contains("model=Redmi Note 10 Pro"))
        assertTrue(log.contains("sdk=33"))
        assertTrue(log.contains("didCrash=true"))
        assertTrue(log.contains("priority=IMPORTANT"))
        assertFalse(log.contains("secret_val"))
        assertFalse(log.contains("cf_clearance"))
        assertFalse(log.contains("<html"))
    }

    // --- P0-B3: DetailScreen EN / ID Chapter Language Switcher ---

    @Test
    fun `DetailScreen hides EN-ID switcher for non-MangaDex sources`() {
        val nonMd = testManhwa(sourceId = "src_valirscan")
        val chs = listOf(
            ChapterSummary(
                id = "v1",
                manhwaId = nonMd.id,
                number = 1.0,
                title = "Bab 1",
                sourceName = "ValirScan",
                externalUrl = "https://valirscan.test/1",
                accessState = ChapterAccessState.FREE
            )
        )
        composeTestRule.setContent {
            HalamanTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                    DetailScreen(
                        manhwa = nonMd,
                        chapters = chs,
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
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithTag("detail_chapter_lang_pill").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `DetailScreen MangaDex switcher defaults to EN even when UI is ID, resets page and batch selection, handles empty quick switch and separate downloads`() {
        val md = testManhwa(sourceId = "src_mangadex")
        val chs = buildList {
            for (i in 1..15) {
                add(
                    ChapterSummary(
                        id = "ch-en-$i",
                        manhwaId = md.id,
                        number = i.toDouble(),
                        title = "Chapter $i (EN)",
                        sourceName = "MangaDex API",
                        externalUrl = "https://mangadex.org/chapter/en-$i",
                        languageCode = "en",
                        publishedAtMillis = i * 2_000L,
                        accessState = ChapterAccessState.FREE
                    )
                )
            }
            for (i in 1..12) {
                add(
                    ChapterSummary(
                        id = "ch-id-$i",
                        manhwaId = md.id,
                        number = i.toDouble(),
                        title = "Bab $i (ID)",
                        sourceName = "MangaDex API",
                        externalUrl = "https://mangadex.org/chapter/id-$i",
                        languageCode = "id",
                        publishedAtMillis = i * 1_000L,
                        accessState = ChapterAccessState.FREE
                    )
                )
            }
        }
        val singleDownloadedIds = mutableListOf<String>()

        composeTestRule.setContent {
            HalamanTheme(darkTheme = false) {
                // Intentionally set app UI language to ID to verify MangaDex chapter switcher still defaults to EN
                CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                    DetailScreen(
                        manhwa = md,
                        chapters = chs,
                        resumePos = null,
                        pageSize = 10,
                        onBack = {},
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, ch -> singleDownloadedIds.add(ch.id) },
                        onDeleteManhwa = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Switcher shows deduplicated counts and defaults to EN
        val list = composeTestRule.onNodeWithTag("detail_lazy_list")
        list.performScrollToNode(hasTestTag("detail_chapter_lang_pill"))
        composeTestRule.onNodeWithTag("detail_chapter_lang_en").assertIsDisplayed()
        composeTestRule.onNodeWithTag("detail_chapter_lang_id").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("chapter_row_ch-en-15"))
        composeTestRule.onNodeWithTag("chapter_row_ch-en-15").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithTag("chapter_row_ch-id-12").fetchSemanticsNodes().isEmpty())

        // Enter batch select mode, select Ch 15..6 EN, and switch to page 2
        list.performScrollToNode(hasTestTag("detail_batch_download_toggle"))
        composeTestRule.onNodeWithTag("detail_batch_download_toggle").performClick()
        composeTestRule.waitForIdle()
        list.performScrollToNode(hasTestTag("detail_batch_select_page"))
        composeTestRule.onNodeWithTag("detail_batch_select_page").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Unduh (10)").assertIsDisplayed()

        // Jump to page 2 of EN chapters
        list.performScrollToNode(hasTestTag("pagination_page_2"))
        composeTestRule.onNodeWithTag("pagination_page_2").performClick()
        composeTestRule.waitForIdle()
        list.performScrollToNode(hasTestTag("chapter_row_ch-en-5"))
        composeTestRule.onNodeWithTag("chapter_row_ch-en-5").assertIsDisplayed()
        list.performScrollToNode(hasText("Hal 2/2", substring = true))
        composeTestRule.onNodeWithText("Hal 2/2").assertIsDisplayed()

        // Switch to ID -> must reset to Page 1/2, clear batchSelectMode & selectedChapterIds
        list.performScrollToNode(hasTestTag("detail_chapter_lang_id"))
        composeTestRule.onNodeWithTag("detail_chapter_lang_id").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Hal 1/2").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithTag("detail_batch_select_page").fetchSemanticsNodes().isEmpty())
        list.performScrollToNode(hasTestTag("chapter_row_ch-id-12"))
        composeTestRule.onNodeWithTag("chapter_row_ch-id-12").assertIsDisplayed()

        // Download Ch 1 in ID vs Ch 1 in EN independently
        list.performScrollToNode(hasTestTag("pagination_page_2"))
        composeTestRule.onNodeWithTag("pagination_page_2").performClick()
        composeTestRule.waitForIdle()
        list.performScrollToNode(hasTestTag("download_chapter_ch-id-1"))
        composeTestRule.onNodeWithTag("download_chapter_ch-id-1").performClick()
        composeTestRule.waitForIdle()
        list.performScrollToNode(hasTestTag("detail_chapter_lang_en"))
        composeTestRule.onNodeWithTag("detail_chapter_lang_en").performClick()
        composeTestRule.waitForIdle()
        list.performScrollToNode(hasTestTag("pagination_page_2"))
        composeTestRule.onNodeWithTag("pagination_page_2").performClick()
        composeTestRule.waitForIdle()
        list.performScrollToNode(hasTestTag("download_chapter_ch-en-1"))
        composeTestRule.onNodeWithTag("download_chapter_ch-en-1").performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf("ch-id-1", "ch-en-1"), singleDownloadedIds)
    }

    @Test
    fun `DetailScreen shows quick switch button when default language has zero chapters`() {
        val md = testManhwa(sourceId = "src_mangadex")
        val idOnlyChapters = listOf(
            ChapterSummary(
                id = "ch-id-only-1",
                manhwaId = md.id,
                number = 1.0,
                title = "Hanya Indonesia",
                sourceName = "MangaDex API",
                externalUrl = "https://mangadex.org/chapter/id-only-1",
                languageCode = "id",
                accessState = ChapterAccessState.FREE
            )
        )
        composeTestRule.setContent {
            HalamanTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("en")) {
                    DetailScreen(
                        manhwa = md,
                        chapters = idOnlyChapters,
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
        composeTestRule.waitForIdle()
        val list = composeTestRule.onNodeWithTag("detail_lazy_list")
        list.performScrollToNode(hasTestTag("detail_lang_quick_switch_button"))
        list.performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_lang_quick_switch_button").performClick()
        composeTestRule.waitForIdle()
        list.performScrollToNode(hasTestTag("chapter_row_ch-id-only-1"))
        composeTestRule.onNodeWithTag("chapter_row_ch-id-only-1").assertIsDisplayed()
    }

    // --- P1: Fetch Profiling & Collapsed-by-Default Expandable Diagnostics ---

    @Test
    fun `WaveFetchCoordinator populates timing metrics without double counting fallback attempts`() = runTest {
        val source = ManhwaSource(
            id = "src_prof",
            name = "ProfilingSource",
            baseUrl = "https://prof.example",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        var httpCalls = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                httpCalls++
                Thread.sleep(25)
                val body = """
                    {
                      "data": [
                        {
                          "id": 1,
                          "title": "Profiled Comic One",
                          "series_type": "Comic",
                          "status": "Ongoing",
                          "description": "Test desc",
                          "thumbnail": "https://cdn.prof.example/1.jpg",
                          "series_slug": "profiled-comic-one",
                          "total_chapters": 12
                        }
                      ],
                      "meta": {"current_page": 1, "last_page": 1}
                    }
                """.trimIndent()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val persisted = mutableListOf<ManhwaItem>()
        val port = object : WaveLibraryPort {
            override suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String) {}
            override suspend fun persistSingleDraft(
                key: String,
                draft: FetchedManhwaDraft,
                existing: ManhwaItem?
            ): ManhwaItem {
                val item = ManhwaItem(
                    id = "item_${draft.externalId}",
                    title = draft.title,
                    normalizedKey = draft.normalizedKey,
                    synopsis = draft.synopsis,
                    coverUrl = draft.coverUrl,
                    author = draft.author,
                    status = draft.status.name,
                    rating = draft.rating,
                    totalChapters = draft.totalChapters,
                    rawTags = draft.rawTags,
                    normalizedGenres = draft.rawTags,
                    primarySourceId = source.id,
                    sourceNames = listOf(source.name),
                    sourceUrls = listOf(draft.sourceUrl)
                )
                persisted.add(item)
                return item
            }
        }

        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            activeSource = source,
            existingLibrary = emptyList()
        )
        assertTrue(httpCalls >= 1)
        assertEquals(1, persisted.size)
        assertTrue("Expected totalDurationMs > 0, got ${summary.totalDurationMs}", summary.totalDurationMs > 0L)
        assertTrue("Expected source durationMs > 0", summary.sourceStatuses.first().durationMs > 0L)
        assertTrue("Expected httpDurationMs >= 20", summary.timingBreakdown.httpDurationMs >= 20L)
        assertTrue(summary.totalDurationMs >= summary.timingBreakdown.httpDurationMs)
    }

    @Test
    fun `BulkGetResultDialog keeps diagnostics collapsed by default and expands sanitized timing details on click`() {
        val summary = BulkGetSummary(
            totalSources = 1,
            succeededSources = 1,
            savedUniqueCount = 8,
            duplicateGroupCount = 0,
            sourceStatuses = listOf(
                SourceStatusSummary(
                    sourceId = "src_vortexscan",
                    sourceName = "VortexScan",
                    success = true,
                    itemCount = 8,
                    message = "Berhasil mengambil 8 judul",
                    httpCode = 200,
                    durationMs = 340L,
                    attempts = listOf(
                        FetchAttemptDiagnostic(
                            strategyName = "IKEN_API",
                            requestedUrl = "https://vortexscan.org/api/posts?page=1&token=secret123",
                            finalUrl = "https://vortexscan.org/api/posts?page=1&token=secret123",
                            httpCode = 200,
                            rawItemCount = 8,
                            validItemCount = 8,
                            durationMs = 280L
                        )
                    )
                )
            ),
            totalDurationMs = 410L,
            timingBreakdown = FetchWaveTimingBreakdown(
                totalWaveDurationMs = 410L,
                httpDurationMs = 280L,
                parsingDurationMs = 20L,
                qualityGateDurationMs = 5L,
                persistenceDurationMs = 60L,
                checkpointDurationMs = 15L
            )
        )

        composeTestRule.setContent {
            HalamanTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                    BulkGetResultDialog(
                        summary = summary,
                        onDismiss = {},
                        onReviewDuplicates = {},
                        onOpenSources = {},
                        onRetry = {},
                        onResetSourcePagination = { _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Default state: toggle exists, details are collapsed, raw token is never exposed
        composeTestRule.onNodeWithTag("bulk_result_diagnostics_toggle").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithTag("bulk_result_expandable_details").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("secret123", substring = true).fetchSemanticsNodes().isEmpty())

        // Expand details
        composeTestRule.onNodeWithTag("bulk_result_diagnostics_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bulk_result_expandable_details").assertIsDisplayed()
        composeTestRule.onNodeWithText("HTTP 280ms", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("token=REDACTED", substring = true).assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("secret123", substring = true).fetchSemanticsNodes().isEmpty())
    }

    // --- P2: Atomic Small-Batch Persistence & Checkpoint Replay ---

    @Test
    fun `atomic batch checkpoint commits batch 1 on mid-wave failure and resumes batch 2 without duplicates or skips`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val guestDao = db.guestDao()
            val stagingDao = db.waveStagingDao()
            val cpStore = RoomPendingPageCheckpointStore(stagingDao)

            val source = ManhwaSource(
                id = "src_atomic",
                name = "AtomicScan",
                baseUrl = "https://atomic.example",
                adapterType = AdapterType.HEAN_CMS.name,
                enabled = true
            )
            val jsonItems = (1..15).joinToString(",") { idx ->
                """
                {
                  "id": ${100 + idx},
                  "title": "Atomic Title $idx",
                  "series_type": "Comic",
                  "status": "Ongoing",
                  "description": "Desc $idx",
                  "thumbnail": "https://cdn.atomic.example/$idx.jpg",
                  "series_slug": "atomic-title-$idx",
                  "total_chapters": $idx
                }
                """.trimIndent()
            }
            val payload = """{"data":[$jsonItems],"meta":{"current_page":1,"last_page":1}}"""

            var serverCalls = 0
            val client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    serverCalls++
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/json")
                        .body(payload.toResponseBody("application/json".toMediaType()))
                        .build()
                })
                .build()
            val fetcher = MultiSourceFetcher(client = client)
            val store: WavePaginationStore = InMemoryWavePaginationStore()

            fun toEntity(key: String, draft: FetchedManhwaDraft): GuestManhwaEntity = GuestManhwaEntity(
                id = "manhwa_${draft.externalId}",
                title = draft.title,
                normalizedKey = draft.normalizedKey,
                synopsis = draft.synopsis,
                coverUrl = draft.coverUrl,
                author = draft.author,
                status = draft.status.name,
                rating = draft.rating,
                totalChapters = draft.totalChapters,
                rawTagsCsv = GuestManhwaEntity.encodeList(draft.rawTags),
                normalizedGenresCsv = GuestManhwaEntity.encodeList(draft.rawTags),
                sourceNamesCsv = draft.sourceName,
                sourceUrlsCsv = draft.sourceUrl,
                primarySourceId = draft.sourceId,
                externalId = draft.externalId,
                favorite = false,
                manualEntry = false,
                lastUpdatedMillis = draft.lastUpdatedMillis,
                coverRefererUrl = draft.coverRefererUrl
            )

            var batchWrites = 0
            val failingOnSecondBatchPort = object : WaveLibraryPort {
                override suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String) {}
                override suspend fun persistSingleDraft(
                    key: String,
                    draft: FetchedManhwaDraft,
                    existing: ManhwaItem?
                ): ManhwaItem {
                    val entity = toEntity(key, draft)
                    guestDao.upsertManhwa(entity)
                    return entity.toDomain()
                }

                override suspend fun persistBatchDrafts(
                    items: List<Triple<String, FetchedManhwaDraft, ManhwaItem?>>
                ): List<ManhwaItem> {
                    batchWrites++
                    if (batchWrites == 2) {
                        throw IOException("Simulated failure during batch 2 persistence")
                    }
                    val entities = items.map { (k, d, _) -> toEntity(k, d) }
                    guestDao.upsertManhwaBatch(entities)
                    return entities.map { it.toDomain() }
                }
            }

            val (partialSummary, _) = WaveFetchCoordinator.runWave(
                fetcher = fetcher,
                store = store,
                libraryPort = failingOnSecondBatchPort,
                activeSource = source,
                existingLibrary = emptyList(),
                checkpointStore = cpStore,
                persistenceBatchSize = 8
            )
            assertEquals(WaveCompletionReason.BLOCKED_OR_FAILED, partialSummary.completionReason)
            assertTrue(partialSummary.hasPendingCheckpoint)
            assertEquals(8, partialSummary.newlyAddedCount)

            // Batch 1 (items 1..8) and its atomic checkpoint + candidate ledger MUST be durably committed
            val afterPartial = guestDao.observeLibrary().first()
            assertEquals(8, afterPartial.size)
            val cpAfterPartial = cpStore.readCheckpoint(source, "")
            assertNotNull(cpAfterPartial)
            assertEquals(8, cpAfterPartial!!.nextCandidateIndex)
            val statesAfterPartial = cpStore.readCandidateStates()
            assertEquals(8, statesAfterPartial.values.count { it.state == CandidateProcessingState.ACCEPTED })

            // Now replay with healthy WaveLibraryPort -> must resume from index 8 without duplicates or skips!
            val serverCallsBeforeReplay = serverCalls
            val healthyPort = object : WaveLibraryPort {
                override suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String) {}
                override suspend fun persistSingleDraft(
                    key: String,
                    draft: FetchedManhwaDraft,
                    existing: ManhwaItem?
                ): ManhwaItem {
                    val entity = toEntity(key, draft)
                    guestDao.upsertManhwa(entity)
                    return entity.toDomain()
                }

                override suspend fun persistBatchDrafts(
                    items: List<Triple<String, FetchedManhwaDraft, ManhwaItem?>>
                ): List<ManhwaItem> {
                    val entities = items.map { (k, d, _) -> toEntity(k, d) }
                    guestDao.upsertManhwaBatch(entities)
                    return entities.map { it.toDomain() }
                }
            }

            val (replaySummary, _) = WaveFetchCoordinator.runWave(
                fetcher = fetcher,
                store = store,
                libraryPort = healthyPort,
                activeSource = source,
                existingLibrary = afterPartial.map { it.toDomain() },
                checkpointStore = cpStore,
                persistenceBatchSize = 8
            )

            // Must have drained existing checkpoint directly without re-fetching page 1 unnecessarily
            assertEquals(serverCallsBeforeReplay, serverCalls)
            assertEquals(7, replaySummary.newlyAddedCount)
            val finalRows = guestDao.observeLibrary().first()
            assertEquals(15, finalRows.size)
            assertEquals(15, finalRows.map { it.title }.distinct().size)
            assertNull(cpStore.readCheckpoint(source, ""))
            val finalStates = cpStore.readCandidateStates()
            assertEquals(15, finalStates.values.count { it.state == CandidateProcessingState.ACCEPTED })
        } finally {
            db.close()
        }
    }
}
