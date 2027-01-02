package com.example

import com.example.data.model.AdapterType
import com.example.data.model.ManhwaSource
import com.example.data.network.MultiSourceFetcher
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Component & Integration tests for MultiSourceFetcher using deterministic mock OkHttp interceptors:
 * - HeanCMS, Iken CMS, MangaDex parsing & altTitles extraction
 * - Strict novel filtering (keep manhwa/manga/manhua, skip novels)
 * - Cloudflare 403/503 detection & fast-skip on secondary query
 * - Fallback to api.<host>/api/posts when primary /api/posts returns 404
 * - Resilience on timeouts & malformed JSON
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiSourceFetcherIntegrationTest {

    private fun buildMockFetcher(
        webViewSnapshotProvider: com.example.core.WebViewSnapshotProvider? = null,
        handler: (url: String) -> MockHttpReply
    ): MultiSourceFetcher {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            when (val reply = handler(url)) {
                is MockHttpReply.Error -> throw reply.exception
                is MockHttpReply.Ok -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(reply.code)
                    .message(if (reply.code in 200..299) "OK" else "ERR")
                    .header("Content-Type", reply.contentType)
                    .body(reply.body.toResponseBody(reply.contentType.toMediaType()))
                    .build()
            }
        }
        return MultiSourceFetcher(
            client = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            webViewSnapshotProvider = webViewSnapshotProvider
        )
    }

    private sealed class MockHttpReply {
        data class Ok(
            val body: String,
            val code: Int = 200,
            val contentType: String = "application/json"
        ) : MockHttpReply()
        data class Error(val exception: Exception) : MockHttpReply()
    }

    @Test
    fun `HeanCMS skips novels, keeps comics, and extracts alternative_names`() = runTest {
        val json = """
            {
              "data": [
                {
                  "id": 101,
                  "title": "Say Ah, The Golden Spoon Is Entering",
                  "alternative_names": "Here Comes the Golden Spoon, A Haseyo Geumsujeo",
                  "series_type": "Comic",
                  "status": "Ongoing",
                  "description": "A prince story.",
                  "thumbnail": "https://cdn.valir.test/spoon.jpg",
                  "series_slug": "say-ah-golden-spoon",
                  "tags": [{"name": "Romance"}, {"name": "Fantasy"}],
                  "total_chapters": 48
                },
                {
                  "id": 202,
                  "title": "The Golden Spoon Novel Edition",
                  "series_type": "Novel",
                  "status": "Ongoing",
                  "description": "Text novel only.",
                  "series_slug": "golden-spoon-novel",
                  "tags": [{"name": "Novel"}]
                }
              ]
            }
        """.trimIndent()

        val fetcher = buildMockFetcher { MockHttpReply.Ok(json) }
        val src = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, query = "", maxItemsPerSource = 20)
        assertTrue("Expected success: ${res.statusMessage}", res.success)
        assertEquals("Novel must be skipped", 1, res.items.size)
        val item = res.items.first()
        assertEquals("Say Ah, The Golden Spoon Is Entering", item.title)
        assertTrue("Expected altTitles extracted: ${item.altTitles}", item.altTitles.any { it.contains("Here Comes", true) })
    }

    @Test
    fun `HeanCMS preserves Cloudflare 403 status instead of falling back to HTML`() = runTest {
        val requestedUrls = mutableListOf<String>()
        val fetcher = buildMockFetcher { url ->
            synchronized(requestedUrls) { requestedUrls.add(url) }
            if (url.startsWith("https://api.luacomic.org/query")) {
                MockHttpReply.Ok("<html><title>Just a moment...</title>cf-chl-bypass</html>", code = 403, contentType = "text/html")
            } else {
                MockHttpReply.Ok("<html><a href='/series/fake'><img src='https://cdn.test/a.jpg'/>Fake</a></html>", code = 200, contentType = "text/html")
            }
        }
        val src = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src)
        assertFalse(res.success)
        assertEquals(403, res.httpCode)
        assertTrue("Expected Cloudflare message, got: ${res.statusMessage}", res.statusMessage.contains("Cloudflare", true))
        assertTrue("HeanCMS must not scrape generic HTML after CF 403", requestedUrls.none { it.endsWith("/series") || it == "https://luacomic.org" })
    }

    @Test
    fun `HeanCMS falls back from api subdomain query to main api query when subdomain returns 404`() = runTest {
        val payload = """
            {
              "data": [
                {
                  "id": 7,
                  "title": "Reaper of the Drifting Moon",
                  "series_type": "Manhwa",
                  "status": "Ongoing",
                  "thumbnail": "uploads/series/reaper.jpg",
                  "series_slug": "reaper-moon",
                  "tags": [{"name": "Murim"}, {"name": "Action"}],
                  "total_chapters": 90
                }
              ]
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            if (url.startsWith("https://luacomic.org/api/query")) {
                MockHttpReply.Ok(payload)
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val src = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src)
        assertTrue("Expected fallback success, got: ${res.statusMessage}", res.success)
        assertEquals(1, res.items.size)
        assertEquals("Reaper of the Drifting Moon", res.items.first().title)
        assertEquals("https://media.luacomic.org/uploads/series/reaper.jpg", res.items.first().coverUrl)
    }

    @Test
    fun `MangaDex extracts multilingual altTitles properly`() = runTest {
        val mdJson = """
            {
              "data": [
                {
                  "id": "md-uuid-1",
                  "type": "manga",
                  "attributes": {
                    "title": {"en": "Say Ah, The Golden Spoon Is Entering"},
                    "altTitles": [
                      {"en": "Here Comes the Golden Spoon"},
                      {"ko-ro": "A Haseyo, Geumsujeo Deureomnida"},
                      {"id": "Sendok Emas Datang"}
                    ],
                    "description": {"en": "Fun fantasy manhwa."},
                    "status": "ongoing",
                    "lastChapter": "55",
                    "tags": [{"attributes": {"name": {"en": "Romance"}}}]
                  },
                  "relationships": [
                    {"type": "cover_art", "attributes": {"fileName": "cover.jpg"}}
                  ]
                }
              ]
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { MockHttpReply.Ok(mdJson) }
        val src = ManhwaSource(
            id = "src_mangadex",
            name = "MangaDex API",
            baseUrl = "https://api.mangadex.org",
            adapterType = AdapterType.MANGADEX.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, query = "golden spoon", maxItemsPerSource = 10)
        assertTrue("Expected success: ${res.statusMessage}", res.success)
        assertEquals(1, res.items.size)
        val item = res.items.first()
        assertTrue(item.altTitles.contains("Here Comes the Golden Spoon"))
        assertTrue(item.altTitles.contains("Sendok Emas Datang"))
    }

    @Test
    fun `searchTitlesAcrossSources finds translated title via expanded core keyword`() = runTest {
        val fetcher = buildMockFetcher { url ->
            if (url.contains("golden", ignoreCase = true) && !url.contains("here", ignoreCase = true)) {
                MockHttpReply.Ok(
                    """
                    {
                      "data": [
                        {
                          "id": 101,
                          "title": "Say Ah, The Golden Spoon Is Entering",
                          "series_type": "Comic",
                          "status": "Ongoing",
                          "thumbnail": "https://cdn.valir.test/golden-spoon.jpg",
                          "series_slug": "say-ah-golden-spoon",
                          "tags": [{"name": "Fantasy"}],
                          "total_chapters": 50
                        }
                      ]
                    }
                    """.trimIndent()
                )
            } else {
                MockHttpReply.Ok("""{"data": []}""")
            }
        }
        val src = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = false
        )
        val results = fetcher.searchTitlesAcrossSources(
            sources = listOf(src),
            query = "here come the golden spoon",
            expandedQueries = listOf("golden spoon"),
            limitPerSource = 10
        )
        assertEquals(1, results.size)
        assertTrue(results.first().success)
        assertTrue(results.first().items.any { it.title == "Say Ah, The Golden Spoon Is Entering" })
    }

    @Test
    fun `searchTitlesAcrossSources fast-skips second query on timeout or Cloudflare`() = runTest {
        val hitCounter = AtomicInteger(0)
        val fetcher = buildMockFetcher { _ ->
            hitCounter.incrementAndGet()
            MockHttpReply.Error(SocketTimeoutException("Slow network"))
        }
        val src = ManhwaSource(
            id = "src_mangadex",
            name = "MangaDex API",
            baseUrl = "https://api.mangadex.org",
            adapterType = AdapterType.MANGADEX.name,
            enabled = false
        )
        val results = fetcher.searchTitlesAcrossSources(
            sources = listOf(src),
            query = "here come the golden spoon",
            expandedQueries = listOf("golden spoon", "say ah golden spoon"),
            limitPerSource = 10
        )
        assertFalse(results.first().success)
        assertEquals("Should stop after first timeout without spamming 2nd query", 1, hitCounter.get())
    }

    @Test
    fun `malformed JSON never crashes fetcher`() = runTest {
        val fetcher = buildMockFetcher { MockHttpReply.Ok("{not-valid-json", code = 200, contentType = "application/json") }
        val src = ManhwaSource(
            id = "src_nyxscan",
            name = "Nyxscan",
            baseUrl = "https://nyxscans.com",
            adapterType = AdapterType.IKEN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src)
        assertFalse(res.success)
    }

    @Test
    fun `genre-targeted bulk fetch filters to matching Romance comics only`() = runTest {
        val json = """
            {
              "data": [
                {
                  "id": 1,
                  "title": "Sweet Office Romance",
                  "series_type": "Comic",
                  "thumbnail": "https://media.luacomic.org/uploads/sweet.jpg",
                  "tags": [{"name": "Romance"}],
                  "series_slug": "sweet-office"
                },
                {
                  "id": 2,
                  "title": "Bloody Dungeon Survival",
                  "series_type": "Comic",
                  "thumbnail": "https://media.luacomic.org/uploads/bloody.jpg",
                  "tags": [{"name": "Horror"}, {"name": "Thriller"}],
                  "series_slug": "bloody-dungeon"
                }
              ]
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { MockHttpReply.Ok(json) }
        val src = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, targetGenre = "Romance", maxItemsPerSource = 20)
        assertTrue(res.success)
        assertEquals(1, res.items.size)
        assertEquals("Sweet Office Romance", res.items.first().title)
    }

    @Test
    fun `fetchGenericWebsiteChapters pulls full 1 to 72 chapters from HeanCMS API despite partial SSR HTML`() = runTest {
        val chaptersJson = (1..72).joinToString(",") { num ->
            """{"id": $num, "chapter_name": "Chapter $num", "chapter_slug": "chapter-$num", "index": $num}"""
        }
        val seriesApiJson = """{"id": 55, "series_type": "Comic", "total_chapters": 72, "seasons": [{"chapters": [$chaptersJson]}]}"""
        val partialSsrHtml = (63..72).joinToString("\n") { num ->
            """<a href="/series/villainess-life/chapter-$num">Chapter $num</a>"""
        }

        val fetcher = buildMockFetcher { url ->
            when {
                url.contains("api.luacomic.org/series/villainess-life") -> MockHttpReply.Ok(seriesApiJson)
                url == "https://luacomic.org/series/villainess-life" -> MockHttpReply.Ok("<html><body>$partialSsrHtml</body></html>", contentType = "text/html")
                else -> MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }

        val chapters = fetcher.fetchGenericWebsiteChapters(
            manhwaId = "mh_vil",
            seriesUrl = "https://luacomic.org/series/villainess-life",
            sourceName = "Luacomic",
            preferredLanguage = "id"
        )
        assertEquals(72, chapters.size)
        assertEquals(72.0, chapters.first().number, 0.01)
        assertEquals(1.0, chapters.last().number, 0.01)
        assertTrue(chapters.last().externalUrl.endsWith("/series/villainess-life/chapter-1"))
    }

    @Test
    fun `fetchGenericWebsiteChapters fills chapters 1 to N when HTML only exposes 63 to 72`() = runTest {
        val partialSsrHtml = (63..72).joinToString("\n") { num ->
            """<a href="/series/villainess-life/chapter-$num">Chapter $num</a>"""
        }
        val fetcher = buildMockFetcher { url ->
            if (url == "https://luacomic.org/series/villainess-life") {
                MockHttpReply.Ok("<html><body>$partialSsrHtml</body></html>", contentType = "text/html")
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }

        val chapters = fetcher.fetchGenericWebsiteChapters(
            manhwaId = "mh_vil",
            seriesUrl = "https://luacomic.org/series/villainess-life",
            sourceName = "Luacomic",
            preferredLanguage = "id"
        )
        assertEquals(72, chapters.size)
        assertEquals(72.0, chapters.first().number, 0.01)
        assertEquals(1.0, chapters.last().number, 0.01)
        assertEquals("https://luacomic.org/series/villainess-life/chapter-1", chapters.last().externalUrl)
    }

    @Test
    fun `fetchGenericChapterPages accepts uploads CDN URLs and Next image proxies while dropping ads and logos`() = runTest {
        val html = """
            <html><body>
              <img src="https://luacomic.org/assets/discord-logo.png" />
              <img src="https://luacomic.org/ads/banner.jpg" />
              <img src="https://media.luacomic.org/uploads/series/villainess/ch-72/01.webp" />
              <img src="/_next/image?url=https%3A%2F%2Fmedia.luacomic.org%2Fuploads%2Fseries%2Fvillainess%2Fch-72%2F02.webp&w=1080&q=75" />
              <img data-src="https://media.luacomic.org/uploads/series/villainess/ch-72/03.webp" />
              <img src="https://media.luacomic.org/uploads/series/villainess/ch-72/04.webp" />
            </body></html>
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            if (url == "https://luacomic.org/series/villainess/chapter-72") {
                MockHttpReply.Ok(html, contentType = "text/html")
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }

        val pages = fetcher.fetchGenericChapterPages("https://luacomic.org/series/villainess/chapter-72")
        assertEquals(4, pages.size)
        assertTrue(pages.any { it.imageUrl?.contains("/uploads/series/villainess/ch-72/01.webp") == true })
        assertTrue(pages.any { it.imageUrl == "https://media.luacomic.org/uploads/series/villainess/ch-72/02.webp" })
        assertFalse(pages.any { it.imageUrl?.contains("/ads/") == true || it.imageUrl?.contains("logo") == true })
    }

    @Test
    fun `fetchGenericChapterPages extracts chapter_data from HeanCMS JSON API before HTML promo banners`() = runTest {
        val chapterJson = """
            {
              "chapter_data": {
                "images": [
                  "https://media.luacomic.org/uploads/ch72/p01.webp",
                  "https://media.luacomic.org/uploads/ch72/p02.webp",
                  "https://media.luacomic.org/uploads/ch72/p03.webp",
                  "https://media.luacomic.org/uploads/ch72/p04.webp"
                ]
              }
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            when {
                url.contains("api.luacomic.org/chapter/villainess-life/chapter-72") -> MockHttpReply.Ok(chapterJson)
                else -> MockHttpReply.Ok("<html><img src='https://luacomic.org/promo/credit.png'/></html>", contentType = "text/html")
            }
        }

        val pages = fetcher.fetchGenericChapterPages("https://luacomic.org/series/villainess-life/chapter-72")
        assertEquals(4, pages.size)
        assertEquals("https://media.luacomic.org/uploads/ch72/p01.webp", pages.first().imageUrl)
    }

    @Test
    fun `strict novel filter rejects novel markers while keeping manhwa named The Novel's Extra`() = runTest {
        val fetcher = buildMockFetcher { MockHttpReply.Ok("{}") }
        assertTrue(
            fetcher.isNovelEntry(
                title = "Villainess Story",
                url = "https://example.org/series/villainess",
                extraContext = """{"isNovel": true}"""
            )
        )
        assertTrue(
            fetcher.isNovelEntry(
                title = "Some Title",
                url = "https://example.org/novel/some-title"
            )
        )
        assertFalse(
            fetcher.isNovelEntry(
                title = "The Novel's Extra",
                url = "https://example.org/series/the-novels-extra",
                tags = listOf("Action", "Fantasy"),
                rawType = "Comic"
            )
        )
    }

    @Test
    fun `HeanCMS adaptive wave fetch paginates without repeating and advances nextPageSuggestion`() = runTest {
        fun pagePayload(page: Int, count: Int): String {
            val startId = (page - 1) * 30 + 1
            val items = (0 until count).joinToString(",") { offset ->
                val id = startId + offset
                """{"id": $id, "title": "Wave Comic $id", "series_type": "Comic", "thumbnail": "https://media.luacomic.org/uploads/wave-$id.jpg", "series_slug": "wave-comic-$id", "tags": [{"name": "Action"}], "total_chapters": 20}"""
            }
            return """{"data": [$items]}"""
        }

        val fetcher = buildMockFetcher { url ->
            val page = Regex("""page=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            if (url.contains("api.luacomic.org/query")) {
                when (page) {
                    1 -> MockHttpReply.Ok(pagePayload(page, 30))
                    2 -> MockHttpReply.Ok(pagePayload(page, 30))
                    3 -> MockHttpReply.Ok(pagePayload(page, 12))
                    else -> MockHttpReply.Ok(pagePayload(page, 0))
                }
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val src = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )

        // Wave 1 (capacity 50, pages 1..2 @ 30 per page -> capped at 50)
        val wave1 = fetcher.fetchFromSource(src, maxItemsPerSource = 50, startPage = 1)
        assertTrue(wave1.success)
        assertEquals(50, wave1.items.size)
        assertEquals("Wave Comic 1", wave1.items.first().title)
        assertEquals("Wave Comic 50", wave1.items.last().title)
        assertFalse(wave1.reachedEnd)
        assertEquals(3, wave1.nextPageSuggestion)

        // Wave 2 starts automatically at page 3 -> hits site end (12 items)
        val wave2 = fetcher.fetchFromSource(src, maxItemsPerSource = 50, startPage = wave1.nextPageSuggestion)
        assertTrue(wave2.success)
        assertEquals(12, wave2.items.size)
        assertEquals("Wave Comic 61", wave2.items.first().title)
        assertEquals("Wave Comic 72", wave2.items.last().title)
        assertTrue(wave2.reachedEnd)
        assertEquals(1, wave2.nextPageSuggestion)
    }

    @Test
    fun `fetchGenericChapterPages prioritizes data-src over placeholder src and skips next_chapter sibling`() = runTest {
        val html = """
            <html><body>
              <img src="https://luacomic.org/assets/placeholder.png" data-src="https://media.luacomic.org/uploads/series/avatar-king/ch-1/01.webp" />
              <img src="https://luacomic.org/assets/placeholder.png" data-src="https://media.luacomic.org/uploads/series/avatar-king/ch-1/02.webp" />
              <img src="https://luacomic.org/assets/placeholder.png" data-src="https://media.luacomic.org/uploads/series/avatar-king/ch-1/03.webp" />
              <img src="https://luacomic.org/assets/placeholder.png" data-src="https://media.luacomic.org/uploads/series/avatar-king/ch-1/04.webp" />
            </body></html>
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            if (url == "https://luacomic.org/series/avatar-king/chapter-1") {
                MockHttpReply.Ok(html, contentType = "text/html")
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val pages = fetcher.fetchGenericChapterPages("https://luacomic.org/series/avatar-king/chapter-1")
        assertEquals(4, pages.size)
        assertTrue(pages.all { it.imageUrl?.contains("/avatar-king/ch-1/") == true })
        assertFalse(pages.any { it.imageUrl?.contains("placeholder") == true })
    }

    @Test
    fun `NetworkImageLoader infers root site Referer and attaches browser headers for media CDNs`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        assertEquals(
            "https://luacomic.org/",
            com.example.core.NetworkImageLoader.inferRefererFromUrl("https://media.luacomic.org/uploads/shuelina/01.webp")
        )
        assertEquals(
            "https://luacomic.org/",
            com.example.core.NetworkImageLoader.normalizeOriginReferer("https://luacomic.org/series/obsessed-with-shuelina/chapter-87")
        )
        val req = com.example.core.NetworkImageLoader.buildImageRequest(
            context = app,
            imageUrl = "https://media.luacomic.org/uploads/shuelina/01.webp",
            sourceOrChapterUrl = "https://luacomic.org/series/obsessed-with-shuelina/chapter-87"
        )
        assertEquals("https://luacomic.org/series/obsessed-with-shuelina/chapter-87", req.headers["Referer"])
        assertEquals("https://luacomic.org", req.headers["Origin"])
        assertEquals(com.example.core.NetworkImageLoader.APP_USER_AGENT, req.headers["User-Agent"])
        assertFalse(req.headers["User-Agent"].orEmpty().contains("Chrome/"))
    }

    @Test
    fun `searchTitlesAcrossSources always includes original short query spoon even with expanded variants`() = runTest {
        val requestedUrls = mutableListOf<String>()
        val fetcher = buildMockFetcher { url ->
            synchronized(requestedUrls) { requestedUrls.add(url) }
            if (url.contains("title=spoon", ignoreCase = true)) {
                MockHttpReply.Ok(
                    """
                    {
                      "data": [
                        {
                          "id": "md-spoon-1",
                          "type": "manga",
                          "attributes": {
                            "title": {"en": "The Golden Spoon"},
                            "description": {"en": "A magical spoon changes fate."},
                            "status": "ongoing",
                            "tags": []
                          },
                          "relationships": [
                            {"type": "cover_art", "attributes": {"fileName": "spoon.jpg"}}
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                )
            } else {
                MockHttpReply.Ok("""{"data": []}""")
            }
        }
        val src = ManhwaSource(
            id = "src_mangadex",
            name = "MangaDex API",
            baseUrl = "https://api.mangadex.org",
            adapterType = AdapterType.MANGADEX.name,
            enabled = false
        )
        val results = fetcher.searchTitlesAcrossSources(
            sources = listOf(src),
            query = "spoon",
            expandedQueries = listOf("silver spoon", "golden spoon", "the golden spoon"),
            limitPerSource = 10
        )
        assertTrue("Expected original query 'spoon' to be sent: $requestedUrls", requestedUrls.any { it.contains("title=spoon") })
        assertTrue(results.first().success)
        assertTrue(results.first().items.any { it.title == "The Golden Spoon" })
    }

    @Test
    fun `HeanCMS lightweight search skips endpoint returning unrelated comics and finds match on next endpoint`() = runTest {
        val unrelatedPayload = """
            {
              "data": [
                {"id": 1, "title": "Random Dungeon Hunter", "series_type": "Comic", "thumbnail": "https://media.luacomic.org/uploads/dungeon.jpg", "series_slug": "random-dungeon"}
              ]
            }
        """.trimIndent()
        val spoonPayload = """
            {
              "data": [
                {"id": 2, "title": "Say Ah, The Golden Spoon Is Entering", "series_type": "Comic", "thumbnail": "https://media.luacomic.org/uploads/spoon.jpg", "series_slug": "golden-spoon"}
              ]
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            when {
                url.contains("api.luacomic.org/query") -> MockHttpReply.Ok(unrelatedPayload)
                url.contains("luacomic.org/api/query") -> MockHttpReply.Ok(spoonPayload)
                else -> MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val src = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, query = "spoon", lightweightSearch = true, maxItemsPerSource = 10)
        assertTrue(res.success)
        assertEquals(1, res.items.size)
        assertEquals("Say Ah, The Golden Spoon Is Entering", res.items.first().title)
    }

    @Test
    fun `Asurascan rejects chapter rows while accepting valid series including missing covers on asurascans_com`() = runTest {
        val html = """
            <html><body>
              <a href="/series/solo-leveling-123/chapter/101">Chapter 101 16 hours ago</a>
              <a href="/series/solo-leveling-123/chapter/20"><img src="https://gg.asuracomic.net/storage/media/1/conversions/cover.webp" alt="Chapter 20 last week" /></a>
              <a href="/series/no-cover-series">No Cover Series</a>
              <a href="/series/omni-reader-456"><img src="https://gg.asuracomic.net/storage/media/2/conversions/orv.webp" alt="Omniscient Reader" /></a>
            </body></html>
        """.trimIndent()
        val requestedUrls = mutableListOf<String>()
        val fetcher = buildMockFetcher { url ->
            synchronized(requestedUrls) { requestedUrls.add(url) }
            if (url.startsWith("https://asurascans.com/series")) {
                MockHttpReply.Ok(html, code = 200, contentType = "text/html")
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val src = ManhwaSource(
            id = "src_asurascan",
            name = "Asurascan",
            baseUrl = "https://asurascans.com",
            adapterType = AdapterType.ASURA_NEXT.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, maxItemsPerSource = 20)
        assertTrue("Expected Asurascan to hit primary asurascans.com", requestedUrls.any { it.startsWith("https://asurascans.com/series") })
        assertTrue("Expected success: ${res.statusMessage}", res.success)
        assertEquals(2, res.items.size)
        assertTrue(res.items.any { it.title == "Omniscient Reader" && it.coverUrl == "https://gg.asuracomic.net/storage/media/2/conversions/orv.webp" })
        assertTrue(res.items.any { it.title == "No Cover Series" })
    }

    @Test
    fun `quality gate counts rejected chapter titles while keeping valid series without cover in SourceFetchResult`() = runTest {
        val json = """
            {
              "data": [
                {"id": 1, "title": "Chapter 101 16 hours ago", "series_type": "Comic", "thumbnail": "https://cdn.test/c1.jpg", "series_slug": "chapter-101"},
                {"id": 2, "title": "Chapter 20 last week", "series_type": "Comic", "thumbnail": "", "series_slug": "bad-2"},
                {"id": 3, "title": "Missing Cover Title", "series_type": "Comic", "thumbnail": "", "series_slug": "missing-cover"},
                {"id": 4, "title": "Valid Fantasy Manhwa", "series_type": "Comic", "thumbnail": "https://cdn.test/valid.jpg", "series_slug": "valid-fantasy"}
              ]
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { MockHttpReply.Ok(json) }
        val src = ManhwaSource(
            id = "src_nyxscan",
            name = "Nyxscan",
            baseUrl = "https://nyxscans.com",
            adapterType = AdapterType.IKEN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, maxItemsPerSource = 20)
        assertTrue(res.success)
        assertEquals(2, res.items.size)
        assertTrue(res.items.any { it.title == "Valid Fantasy Manhwa" })
        assertTrue(res.items.any { it.title == "Missing Cover Title" })
        assertEquals(2, res.rejectedJunkCount)
        assertTrue(res.statusMessage.contains("2 item sampah", ignoreCase = true))
    }

    @Test
    fun `IkenCMS follows API then HTML search fallback order when API returns 404`() = runTest {
        val requestedUrls = mutableListOf<String>()
        val htmlSearchReply = """
            <html><body>
              <a href="/series/vortex-blade">Vortex Blade Chronicle</a>
            </body></html>
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            synchronized(requestedUrls) { requestedUrls.add(url) }
            if (url.contains("/series?search=vortex")) {
                MockHttpReply.Ok(htmlSearchReply, code = 200, contentType = "text/html")
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val src = ManhwaSource(
            id = "src_vortexscan",
            name = "Vortexscan",
            baseUrl = "https://vortexscans.org",
            adapterType = AdapterType.IKEN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, query = "vortex", lightweightSearch = true, maxItemsPerSource = 20)
        assertTrue("Expected HTML search fallback success: ${res.statusMessage}", res.success)
        assertEquals("Vortex Blade Chronicle", res.items.first().title)
        assertTrue(
            "Vortexscan must check same-origin vortexscans.org/api/posts first",
            requestedUrls.first().startsWith("https://vortexscans.org/api/posts")
        )
        assertTrue(
            "Expected HTML search URL tried after API 404",
            requestedUrls.any { it.contains("vortexscans.org/series?search=vortex") }
        )
    }

    @Test
    fun `Valirscan falls back to api_posts with searchTerm and maps relative cover to media_valirscans_org`() = runTest {
        val requestedUrls = mutableListOf<String>()
        val postsPayload = """
            {
              "posts": [
                {
                  "id": 301,
                  "postTitle": "Say Ah, The Golden Spoon Is Entering",
                  "alternative_names": "Here Comes the Golden Spoon",
                  "slug": "say-ah-golden-spoon",
                  "isNovel": false,
                  "featuredImage": "uploads/series/golden-spoon.webp",
                  "totalChapters": 42
                }
              ]
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            synchronized(requestedUrls) { requestedUrls.add(url) }
            if (url.startsWith("https://valirscans.org/api/posts")) {
                MockHttpReply.Ok(postsPayload)
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val src = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, query = "Here Comes the Golden Spoon", lightweightSearch = false, maxItemsPerSource = 20)
        assertTrue("Expected Valirscan /api/posts fallback success: ${res.statusMessage}", res.success)
        assertEquals(1, res.items.size)
        assertEquals("https://media.valirscans.org/uploads/series/golden-spoon.webp", res.items.first().coverUrl)
        assertTrue(
            "Expected searchTerm param sent to /api/posts: $requestedUrls",
            requestedUrls.any { it.startsWith("https://valirscans.org/api/posts") && it.contains("searchTerm=") }
        )
    }

    @Test
    fun `Valirscan preserves Cloudflare 403 without probing api_posts fallback`() = runTest {
        val requestedUrls = mutableListOf<String>()
        val fetcher = buildMockFetcher { url ->
            synchronized(requestedUrls) { requestedUrls.add(url) }
            MockHttpReply.Ok("<html><title>Just a moment...</title>cf-chl-bypass</html>", code = 403, contentType = "text/html")
        }
        val src = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, query = "golden spoon", lightweightSearch = true)
        assertFalse(res.success)
        assertEquals(403, res.httpCode)
        assertEquals("Should stop immediately on CF 403", 1, requestedUrls.size)
    }

    @Test
    fun `Valirscan fetches chapters via api_valirscans_org api_posts slug fallback`() = runTest {
        val postDetail = """
            {
              "post": {
                "id": 99,
                "isNovel": false,
                "chapters": [
                  {"id": 1, "number": 1, "slug": "chapter-1", "title": "Chapter 1"},
                  {"id": 2, "number": 2, "slug": "chapter-2", "title": "Chapter 2"}
                ]
              }
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            if (url.contains("api.valirscans.org/api/posts?slug=golden-spoon")) {
                MockHttpReply.Ok(postDetail)
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val chapters = fetcher.fetchGenericWebsiteChapters(
            manhwaId = "mh_valir",
            seriesUrl = "https://valirscans.org/series/golden-spoon",
            sourceName = "Valirscan",
            preferredLanguage = "id"
        )
        assertEquals(2, chapters.size)
        assertEquals(2.0, chapters.first().number, 0.01)
    }

    @Test
    fun `Valirscan uses HTML search match without invoking Headless WebView`() = runTest {
        val webViewCalls = AtomicInteger(0)
        val htmlWithTitle = """
            <html><body>
              <a href="/series/shadow-monarch">Shadow Monarch Return</a>
            </body></html>
        """.trimIndent()
        val fetcher = buildMockFetcher(
            webViewSnapshotProvider = { _, _ ->
                webViewCalls.incrementAndGet()
                null
            }
        ) { url ->
            if (url.contains("valirscans.org/series?search=shadow")) {
                MockHttpReply.Ok(htmlWithTitle, code = 200, contentType = "text/html")
            } else {
                MockHttpReply.Ok("404", code = 404, contentType = "text/html")
            }
        }
        val src = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, query = "shadow", lightweightSearch = true)
        assertTrue(res.success)
        assertEquals("Shadow Monarch Return", res.items.first().title)
        assertEquals("WebView should not run when HTML search succeeds", 0, webViewCalls.get())
    }

    @Test
    fun `Valirscan falls back to Headless WebView when API and HTML fail and accepts match without cover`() = runTest {
        val webViewUrls = mutableListOf<String>()
        val fetcher = buildMockFetcher(
            webViewSnapshotProvider = { url, _ ->
                synchronized(webViewUrls) { webViewUrls.add(url) }
                com.example.core.WebViewPageSnapshot(
                    finalUrl = url,
                    renderedHtml = """<html><body><a href="/series/hidden-valir-gem">Hidden Valir Gem</a></body></html>"""
                )
            }
        ) { _ ->
            MockHttpReply.Ok("404", code = 404, contentType = "text/html")
        }
        val src = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val res = fetcher.fetchFromSource(src, query = "hidden valir", lightweightSearch = true)
        assertTrue("Expected WebView fallback success: ${res.statusMessage}", res.success)
        assertEquals(1, res.items.size)
        assertEquals("Hidden Valir Gem", res.items.first().title)
        assertTrue("WebView must inspect search URL first: $webViewUrls", webViewUrls.first().contains("search=hidden"))
    }
}
