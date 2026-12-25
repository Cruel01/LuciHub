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
        return MultiSourceFetcher(OkHttpClient.Builder().addInterceptor(interceptor).build())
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
    fun `HeanCMS preserves Cloudflare 403 status instead of masking with later 404`() = runTest {
        val fetcher = buildMockFetcher { url ->
            if (url.startsWith("https://luacomic.org/api/posts")) {
                MockHttpReply.Ok("<html><title>Just a moment...</title>cf-chl-bypass</html>", code = 403, contentType = "text/html")
            } else {
                MockHttpReply.Ok("Not found", code = 404, contentType = "text/html")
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
    }

    @Test
    fun `HeanCMS falls back to api subdomain when main api posts returns 404`() = runTest {
        val payload = """
            {
              "data": [
                {
                  "id": 7,
                  "title": "Reaper of the Drifting Moon",
                  "series_type": "Manhwa",
                  "status": "Ongoing",
                  "series_slug": "reaper-moon",
                  "tags": [{"name": "Murim"}, {"name": "Action"}],
                  "total_chapters": 90
                }
              ]
            }
        """.trimIndent()
        val fetcher = buildMockFetcher { url ->
            if (url.startsWith("https://api.luacomic.org/api/posts")) {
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
                  "tags": [{"name": "Romance"}],
                  "series_slug": "sweet-office"
                },
                {
                  "id": 2,
                  "title": "Bloody Dungeon Survival",
                  "series_type": "Comic",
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
            val startId = (page - 1) * 50 + 1
            val items = (0 until count).joinToString(",") { offset ->
                val id = startId + offset
                """{"id": $id, "title": "Wave Comic $id", "series_type": "Comic", "series_slug": "wave-comic-$id", "tags": [{"name": "Action"}], "total_chapters": 20}"""
            }
            return """{"data": [$items]}"""
        }

        val fetcher = buildMockFetcher { url ->
            val page = Regex("""page=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            if (url.contains("luacomic.org/api/posts")) {
                when (page) {
                    in 1..4 -> MockHttpReply.Ok(pagePayload(page, 50))
                    else -> MockHttpReply.Ok(pagePayload(page, 12))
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

        // Wave 1 (capacity 150, pages 1..3 @ 50 per page)
        val wave1 = fetcher.fetchFromSource(src, maxItemsPerSource = 150, startPage = 1)
        assertTrue(wave1.success)
        assertEquals(150, wave1.items.size)
        assertEquals("Wave Comic 1", wave1.items.first().title)
        assertEquals("Wave Comic 150", wave1.items.last().title)
        assertFalse(wave1.reachedEnd)
        assertEquals(4, wave1.nextPageSuggestion)

        // Wave 2 starts automatically at page 4 -> hits site end (50 on p4 + 12 on p5 = 62 items)
        val wave2 = fetcher.fetchFromSource(src, maxItemsPerSource = 150, startPage = wave1.nextPageSuggestion)
        assertTrue(wave2.success)
        assertEquals(62, wave2.items.size)
        assertEquals("Wave Comic 151", wave2.items.first().title)
        assertEquals("Wave Comic 212", wave2.items.last().title)
        assertTrue(wave2.reachedEnd)
        assertEquals(1, wave2.nextPageSuggestion)
    }
}
