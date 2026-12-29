package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.CoverHeaderTier
import com.example.core.NetworkImageLoader
import com.example.data.ai.GeminiAiService
import com.example.data.local.GuestBookmarkEntity
import com.example.data.local.LocalResumeEntity
import com.example.data.local.HalamanDatabase
import com.example.data.model.AdapterType
import com.example.data.model.BookmarkType
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.GuestLocalRepository
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ValirCoverRootCauseRegressionTest {

    private lateinit var db: HalamanDatabase
    private lateinit var guestRepo: GuestLocalRepository

    private val valirSource = ManhwaSource(
        id = "src_valirscan",
        name = "Valirscan",
        baseUrl = "https://valirscans.org",
        adapterType = AdapterType.HEAN_CMS.name,
        enabled = true
    )

    private val seriesUrl = "https://valirscans.org/series/say-ah-the-golden-spoon-is-entering"

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        guestRepo = GuestLocalRepository(
            guestDao = db.guestDao(),
            offlineDao = db.offlineDao(),
            fetcher = MultiSourceFetcher(),
            aiService = GeminiAiService()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun mockFetcher(
        handler: (url: String) -> Pair<Int, Pair<String, String>>
    ): MultiSourceFetcher {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val (code, pair) = handler(url)
            val (body, contentType) = pair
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
    fun `1 - absolute og_image ONLY stays intact while og_description still strips raw URLs`() {
        val expectedCover = "https://media.valirscans.org/series/2026/02/cover-c036a8e8f78533d2938dfbb91aad85a3.webp"
        val html = """
            <!doctype html>
            <html>
              <head>
                <meta property="og:title" content="Say Ah, The Golden Spoon Is Entering - ValirScans" />
                <meta property="og:description" content="A brilliant heiress enters a chaotic noble family. Read more at https://spam.example.com/ad" />
                <meta property="og:image" content="$expectedCover" />
              </head>
              <body><h1>Say Ah, The Golden Spoon Is Entering</h1></body>
            </html>
        """.trimIndent()

        val draft = MultiSourceFetcher().parseSeriesMetadataFromHtml(html, seriesUrl, valirSource)
        assertNotNull(draft)
        assertEquals(expectedCover, draft!!.coverUrl)
        assertFalse(
            "Synopsis must still strip raw URLs via cleanSynopsisText",
            draft.synopsis.contains("https://spam.example.com")
        )
        assertTrue(draft.synopsis.contains("brilliant heiress"))
    }

    @Test
    fun `2 - absolute twitter_image ONLY preserves query parameters, ampersands, and underscores`() {
        val expectedCover = "https://media.valirscans.org/series/2026/02/cover_main_01.webp?v=2&size=large_hd&fmt=webp"
        val html = """
            <!doctype html>
            <html>
              <head>
                <meta name="twitter:title" content="Golden Spoon" />
                <meta name="twitter:image" content="https://media.valirscans.org/series/2026/02/cover_main_01.webp?v=2&amp;size=large_hd&amp;fmt=webp" />
              </head>
              <body><h1>Golden Spoon</h1></body>
            </html>
        """.trimIndent()

        val draft = MultiSourceFetcher().parseSeriesMetadataFromHtml(html, seriesUrl, valirSource)
        assertNotNull(draft)
        assertEquals(expectedCover, draft!!.coverUrl)
    }

    @Test
    fun `3 - API 200 with synopsis and blank cover must continue to HTML fallback and merge cleanly`() = runTest {
        val expectedCover = "https://media.valirscans.org/series/2026/02/cover-merged-from-html.webp"
        val apiJson = """
            {
              "slug": "say-ah-the-golden-spoon-is-entering",
              "title": "Say Ah, The Golden Spoon Is Entering",
              "description": "I want to fight for large properties, not just small side dishes! API synopsis stays intact.",
              "status": "completed",
              "total_chapters": 128,
              "cover_url": ""
            }
        """.trimIndent()
        val seriesHtml = """
            <!doctype html>
            <html>
              <head>
                <meta property="og:title" content="Say Ah, The Golden Spoon Is Entering" />
                <meta property="og:image" content="$expectedCover" />
              </head>
              <body><h1>Say Ah, The Golden Spoon Is Entering</h1></body>
            </html>
        """.trimIndent()

        var htmlFetched = false
        val fetcher = mockFetcher { url ->
            when {
                url.contains("/api/series/say-ah-the-golden-spoon-is-entering") ->
                    200 to (apiJson to "application/json")
                url == seriesUrl -> {
                    htmlFetched = true
                    200 to (seriesHtml to "text/html")
                }
                else -> 404 to ("not found" to "text/plain")
            }
        }

        val draft = fetcher.fetchSeriesDraftByUrl(seriesUrl, listOf(valirSource)).getOrThrow()
        assertTrue("HTML fallback must execute when API coverUrl is blank", htmlFetched)
        assertEquals(expectedCover, draft.coverUrl)
        assertTrue("API synopsis must be preserved", draft.synopsis.contains("API synopsis stays intact"))
        assertEquals(ManhwaStatus.COMPLETED, draft.status)
        assertEquals(128L, draft.totalChapters)

        val enriched = fetcher.enrichSeriesMetadata(valirSource, seriesUrl)
        assertEquals(expectedCover, enriched.coverUrl)
        assertEquals(ManhwaStatus.COMPLETED, enriched.status)
        assertEquals(128L, enriched.totalChapters)
    }

    @Test
    fun `4 - preload link, hero img, nested JSON, and Next_js image proxy URLs extract cleanly`() {
        val preloadUrl = "https://media.valirscans.org/series/2026/02/preload_cover.webp"
        val preloadHtml = """
            <html><head>
              <title>Golden Spoon</title>
              <link rel="preload" as="image" href="$preloadUrl" />
            </head><body><h1>Golden Spoon</h1></body></html>
        """.trimIndent()
        assertEquals(
            preloadUrl,
            MultiSourceFetcher().parseSeriesMetadataFromHtml(preloadHtml, seriesUrl, valirSource)?.coverUrl
        )

        val heroUrl = "https://media.valirscans.org/series/2026/02/hero_cover.webp"
        val heroHtml = """
            <html><head><title>Golden Spoon</title></head><body>
              <header><img src="https://valirscans.org/logo.png" alt="ValirScans Logo" /></header>
              <main>
                <img src="/_next/image?url=https%3A%2F%2Fmedia.valirscans.org%2Fseries%2F2026%2F02%2Fhero_cover.webp&amp;w=640&amp;q=75" alt="Golden Spoon Cover" />
              </main>
            </body></html>
        """.trimIndent()
        assertEquals(
            heroUrl,
            MultiSourceFetcher().parseSeriesMetadataFromHtml(heroHtml, seriesUrl, valirSource)?.coverUrl
        )

        val nestedUrl = "https://media.valirscans.org/series/2026/02/nested_cover.webp"
        val nestedHtml = """
            <html><head><title>Golden Spoon</title></head><body>
              <script>self.__next_f.push([1,"{\"coverImage\":{\"url\":\"$nestedUrl\",\"width\":400}}"])</script>
            </body></html>
        """.trimIndent()
        assertEquals(
            nestedUrl,
            MultiSourceFetcher().parseSeriesMetadataFromHtml(nestedHtml, seriesUrl, valirSource)?.coverUrl
        )
    }

    @Test
    fun `5 - cover propagation fills blank library, resume, and bookmark rows without overwriting valid covers`() = runTest {
        val emptyId = guestRepo.saveManhwaManual(
            existingId = "mh_spoon_empty",
            title = "Say Ah, The Golden Spoon Is Entering",
            author = "",
            synopsis = "Existing synopsis",
            coverUrl = "",
            status = ManhwaStatus.COMPLETED,
            rating = 9.0,
            totalChapters = 128L,
            rawTags = listOf("Fantasy"),
            normalizedGenres = listOf("Fantasy"),
            sourceName = "Valirscan",
            sourceUrl = seriesUrl
        ).getOrThrow()

        db.offlineDao().upsertResumePosition(
            LocalResumeEntity(
                manhwaId = emptyId,
                chapterId = "ch-1",
                chapterNumber = 1.0,
                chapterTitle = "Bab 1",
                lastPageIndex = 0,
                totalPages = 20,
                scrollOffset = 0,
                readingSeconds = 30L,
                manhwaTitle = "Say Ah, The Golden Spoon Is Entering",
                coverUrl = "",
                coverRefererUrl = ""
            )
        )
        db.guestDao().upsertBookmark(
            GuestBookmarkEntity(
                id = "bm_empty_1",
                manhwaId = emptyId,
                manhwaTitle = "Say Ah, The Golden Spoon Is Entering",
                coverUrl = "",
                bookmarkType = BookmarkType.PAGE.name,
                chapterId = "ch-1",
                chapterNumber = 1.0,
                pageNumber = 1L,
                note = "Fav",
                coverRefererUrl = ""
            )
        )

        val validId = guestRepo.saveManhwaManual(
            existingId = "mh_valid_keep",
            title = "Valid Cover Manhwa",
            author = "",
            synopsis = "Keep me",
            coverUrl = "https://media.valirscans.org/series/existing_valid.webp",
            status = ManhwaStatus.ONGOING,
            rating = 8.5,
            totalChapters = 40L,
            rawTags = listOf("Action"),
            normalizedGenres = listOf("Action"),
            sourceName = "Valirscan",
            sourceUrl = "https://valirscans.org/series/valid-cover"
        ).getOrThrow()
        db.offlineDao().upsertResumePosition(
            LocalResumeEntity(
                manhwaId = validId,
                chapterId = "ch-2",
                chapterNumber = 2.0,
                chapterTitle = "Bab 2",
                lastPageIndex = 3,
                totalPages = 25,
                scrollOffset = 0,
                readingSeconds = 60L,
                manhwaTitle = "Valid Cover Manhwa",
                coverUrl = "https://media.valirscans.org/series/existing_valid.webp",
                coverRefererUrl = "https://valirscans.org/"
            )
        )
        db.guestDao().upsertBookmark(
            GuestBookmarkEntity(
                id = "bm_valid_1",
                manhwaId = validId,
                manhwaTitle = "Valid Cover Manhwa",
                coverUrl = "https://media.valirscans.org/series/existing_valid.webp",
                bookmarkType = BookmarkType.PAGE.name,
                chapterId = "ch-2",
                chapterNumber = 2.0,
                pageNumber = 3L,
                note = "Keep",
                coverRefererUrl = "https://valirscans.org/"
            )
        )

        val backfilledCover = "https://media.valirscans.org/series/2026/02/backfilled_spoon.webp"
        guestRepo.updateManhwaDetailMetadata(
            manhwaId = emptyId,
            coverUrl = backfilledCover,
            coverRefererUrl = "$seriesUrl",
            allowReplaceCover = false
        ).getOrThrow()

        assertEquals(backfilledCover, db.guestDao().getManhwa(emptyId)?.coverUrl)
        assertEquals(backfilledCover, db.offlineDao().getResumePosition(emptyId)?.coverUrl)
        assertEquals(seriesUrl, db.offlineDao().getResumePosition(emptyId)?.coverRefererUrl)
        db.openHelper.readableDatabase.query(
            "SELECT coverUrl, coverRefererUrl FROM guest_bookmarks WHERE id = 'bm_empty_1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(backfilledCover, c.getString(0))
            assertEquals(seriesUrl, c.getString(1))
        }

        // Non-destructive guard: valid cover MUST NOT be overwritten when allowReplaceCover = false
        guestRepo.updateManhwaDetailMetadata(
            manhwaId = validId,
            coverUrl = "https://media.valirscans.org/series/should_not_overwrite.webp",
            coverRefererUrl = "https://valirscans.org/series/other",
            allowReplaceCover = false
        ).getOrThrow()

        assertEquals(
            "https://media.valirscans.org/series/existing_valid.webp",
            db.guestDao().getManhwa(validId)?.coverUrl
        )
        assertEquals(
            "https://media.valirscans.org/series/existing_valid.webp",
            db.offlineDao().getResumePosition(validId)?.coverUrl
        )
        db.openHelper.readableDatabase.query(
            "SELECT coverUrl FROM guest_bookmarks WHERE id = 'bm_valid_1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("https://media.valirscans.org/series/existing_valid.webp", c.getString(0))
        }
    }

    @Test
    fun `6 - Stage 1 sends full series URL as Referer, Stage 2 omits Origin and Cookie, Stage 3 strips all`() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val coverUrl = "https://media.valirscans.org/series/2026/02/cover.webp"

        val headerInterceptor = NetworkImageLoader.buildHeaderInterceptor()

        fun executeThroughInterceptor(tier: CoverHeaderTier): Request {
            val imageReq = NetworkImageLoader.buildImageRequest(
                context = ctx,
                imageUrl = coverUrl,
                sourceOrChapterUrl = seriesUrl,
                headerTier = tier
            )
            val okReqBuilder = Request.Builder().url(coverUrl)
            for (name in imageReq.headers.names()) {
                imageReq.headers[name]?.let { value ->
                    okReqBuilder.header(name, value)
                }
            }
            var captured: Request? = null
            val spyClient = OkHttpClient.Builder()
                .addInterceptor(headerInterceptor)
                .addInterceptor { chain ->
                    captured = chain.request()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(ByteArray(0).toResponseBody("image/webp".toMediaType()))
                        .build()
                }
                .build()
            spyClient.newCall(okReqBuilder.build()).execute().close()
            return captured!!
        }

        val stage1 = executeThroughInterceptor(CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN)
        assertEquals(seriesUrl, stage1.header("Referer"))
        assertEquals("https://valirscans.org", stage1.header("Origin"))
        assertNull(stage1.header("X-LuciHub-Header-Mode"))

        val stage2 = executeThroughInterceptor(CoverHeaderTier.CDN_REFERER_NO_ORIGIN)
        assertEquals("https://valirscans.org/", stage2.header("Referer"))
        assertNull(stage2.header("Origin"))
        assertNull(stage2.header("Cookie"))
        assertNull(stage2.header("X-LuciHub-Header-Mode"))

        val stage3 = executeThroughInterceptor(CoverHeaderTier.BARE_NO_HEADERS)
        assertNull(stage3.header("Referer"))
        assertNull(stage3.header("Origin"))
        assertNull(stage3.header("Cookie"))
        assertNull(stage3.header("X-LuciHub-Header-Mode"))
    }

    @Test
    fun `7 - ValirScan page with both dynamic OG share card and CDN portrait picks portrait cover`() {
        val portraitCover = "https://media.valirscans.org/series/2026/02/cover-c036a8e8f78533d2938dfbb91aad85a3.webp"
        val html = """
            <!doctype html>
            <html>
              <head>
                <meta property="og:title" content="Say Ah, The Golden Spoon Is Entering - ValirScans" />
                <meta property="og:image" content="https://valirscans.org/series/say-ah-the-golden-spoon-is-entering/opengraph-image?12345" />
                <meta name="twitter:image" content="https://valirscans.org/api/og?slug=say-ah-the-golden-spoon-is-entering" />
              </head>
              <body>
                <h1>Say Ah, The Golden Spoon Is Entering</h1>
                <img src="$portraitCover" alt="Cover" />
              </body>
            </html>
        """.trimIndent()

        val draft = MultiSourceFetcher().parseSeriesMetadataFromHtml(html, seriesUrl, valirSource)
        assertNotNull(draft)
        assertEquals(portraitCover, draft!!.coverUrl)
    }

    @Test
    fun `8 - ValirScan page with ONLY dynamic OG share card rejects it and returns blank cover`() {
        val ogUrls = listOf(
            "https://valirscans.org/series/say-ah-the-golden-spoon-is-entering/opengraph-image",
            "https://valirscans.org/series/say-ah-the-golden-spoon-is-entering/twitter-image?v=1",
            "https://valirscans.org/api/og?title=spoon",
            "https://valirscans.org/og-image/golden-spoon.png",
            "https://valirscans.org/series/golden-spoon/share-card"
        )
        for (ogUrl in ogUrls) {
            val html = """
                <html><head>
                  <meta property="og:title" content="Golden Spoon" />
                  <meta property="og:image" content="$ogUrl" />
                  <meta name="twitter:image" content="$ogUrl" />
                </head><body><h1>Golden Spoon</h1></body></html>
            """.trimIndent()
            val draft = MultiSourceFetcher().parseSeriesMetadataFromHtml(html, seriesUrl, valirSource)
            assertNotNull(draft)
            assertEquals("Must reject ValirScan OG card: $ogUrl", "", draft!!.coverUrl)
            assertTrue("Detector must flag saved OG card: $ogUrl", com.example.data.network.isValirScanOgCardUrl(ogUrl))
        }

        // Valid ValirScan portrait CDN URL must NOT be flagged
        assertFalse(
            com.example.data.network.isValirScanOgCardUrl(
                "https://media.valirscans.org/series/2026/02/cover-c036a8e8f78533d2938dfbb91aad85a3.webp"
            )
        )
    }

    @Test
    fun `9 - Non-ValirScan sources are completely unaffected by ValirScan OG rejection rules`() {
        val otherSource = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val otherUrl = "https://luacomic.org/series/golden-spoon"
        val otherOg = "https://luacomic.org/api/og?series=golden-spoon"
        assertFalse(com.example.data.network.isValirScanOgCardUrl(otherOg))
        val html = """
            <html><head>
              <meta property="og:title" content="Golden Spoon" />
              <meta property="og:image" content="$otherOg" />
            </head><body><h1>Golden Spoon</h1></body></html>
        """.trimIndent()
        val draft = MultiSourceFetcher().parseSeriesMetadataFromHtml(html, otherUrl, otherSource)
        assertNotNull(draft)
        assertEquals(otherOg, draft!!.coverUrl)
    }
}
