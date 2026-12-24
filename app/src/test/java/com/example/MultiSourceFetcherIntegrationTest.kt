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
}
