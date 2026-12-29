package com.example

import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaSource
import com.example.data.model.MatchTier
import com.example.data.model.TitleMatchHelper
import com.example.data.model.curatedBuiltInSources
import com.example.data.network.MangaRouteParser
import com.example.data.network.MultiSourceFetcher
import com.example.data.network.RouteType
import com.example.data.network.classifyHttpResponse
import com.example.data.network.shouldUseWebViewFallback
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
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MangaRouteAndAdapterHardeningTest {

    @Test
    fun `valirscan parser extracts slug after series_comic and builds canonical URLs`() {
        val series = MangaRouteParser.parse("https://www.valirscans.org/series/comic/Our-Guilds-Idol/?utm_source=app#top")
        assertEquals(RouteType.SERIES, series.routeType)
        assertEquals("valirscans.org", series.normalizedHost)
        assertEquals("Our-Guilds-Idol", series.rawSeriesSlug)
        assertEquals("https://valirscans.org/series/comic/Our-Guilds-Idol", series.canonicalSeriesUrl)

        val chapter = MangaRouteParser.parse("https://valirscans.org/series/comic/our-guilds-idol/chapter/58/")
        assertEquals(RouteType.CHAPTER, chapter.routeType)
        assertEquals("our-guilds-idol", chapter.rawSeriesSlug)
        assertEquals("58", chapter.rawChapterSlug)
        assertEquals(58.0, chapter.chapterNumberHint ?: 0.0, 0.001)
        assertEquals("https://valirscans.org/series/comic/our-guilds-idol", chapter.canonicalSeriesUrl)
        assertEquals("https://valirscans.org/series/comic/our-guilds-idol/chapter/58", chapter.canonicalChapterUrl)

        assertEquals(
            "https://valirscans.org/series/comic/our-guilds-idol",
            MangaRouteParser.buildCanonicalSeriesUrl("https://valirscans.org", "our-guilds-idol")
        )
    }

    @Test
    fun `route parser preserves encoded segments, non-numeric chapter slugs, asura hashes, and reader exclusion`() {
        val encoded = MangaRouteParser.parse("https://luacomic.org/series/sword%2Fking/")
        assertEquals(RouteType.SERIES, encoded.routeType)
        assertEquals("sword%2Fking", encoded.rawSeriesSlug)

        val nonNumeric = MangaRouteParser.parse("https://example.org/manga/Solo-Level/chapter/prologue/")
        assertEquals(RouteType.CHAPTER, nonNumeric.routeType)
        assertEquals("Solo-Level", nonNumeric.rawSeriesSlug)
        assertEquals("prologue", nonNumeric.rawChapterSlug)
        assertEquals(null, nonNumeric.chapterNumberHint)

        val prefixedChapter = MangaRouteParser.parse("https://example.org/manga/Solo-Level/chapter/chapter-12")
        assertEquals(RouteType.CHAPTER, prefixedChapter.routeType)
        assertEquals("chapter-12", prefixedChapter.rawChapterSlug)
        assertEquals(12.0, prefixedChapter.chapterNumberHint ?: 0.0, 0.001)

        val asura = MangaRouteParser.parse("https://asuracomic.net/series/solo-max-level-c987e2a8/chapter/42")
        assertEquals(RouteType.CHAPTER, asura.routeType)
        assertEquals("solo-max-level-c987e2a8", asura.rawSeriesSlug)
        assertEquals("https://asuracomic.net/series/solo-max-level-c987e2a8", asura.canonicalSeriesUrl)

        val reader = MangaRouteParser.parse("https://example.org/read/some-series/chapter-5")
        assertEquals(RouteType.READER, reader.routeType)
    }

    @Test
    fun `next image proxy unwrap and cover referer picker resolve direct media and host origin`() {
        val unwrapped = MangaRouteParser.unwrapNextImageProxyUrl(
            "/_next/image?url=https%3A%2F%2Fmedia.valirscans.org%2Fcovers%2Fidol.webp&w=640&q=75",
            "https://valirscans.org"
        )
        assertEquals("https://media.valirscans.org/covers/idol.webp", unwrapped)

        val referer = MangaRouteParser.pickBestCoverReferer(
            coverUrl = "https://media.valirscans.org/covers/idol.webp",
            coverRefererUrl = "",
            sourceUrls = listOf("https://asurascans.com/comics/other", "https://valirscans.org/series/comic/our-guilds-idol")
        )
        assertEquals("https://valirscans.org/series/comic/our-guilds-idol", referer)
    }

    @Test
    fun `http classifier avoids false cloudflare and false paywall flags`() {
        val bare403 = classifyHttpResponse(code = 403, body = "<html><title>Forbidden</title></html>")
        assertFalse(bare403.isCloudflareChallenge)
        assertFalse(bare403.isPaywalled)
        assertEquals(FetchFailureCategory.ACCESS_DENIED_403, bare403.failureCategory)

        val bare503WithCfRay = classifyHttpResponse(
            code = 503,
            body = "<html><body>Service Unavailable cf-ray: 12345</body></html>"
        )
        assertFalse(bare503WithCfRay.isCloudflareChallenge)
        assertEquals(FetchFailureCategory.SERVER_ERROR_5XX, bare503WithCfRay.failureCategory)

        val realCf = classifyHttpResponse(
            code = 403,
            body = "<html><title>Just a moment...</title><div class=\"cf-browser-verification\"></div></html>",
            cfMitigated = "challenge"
        )
        assertTrue(realCf.isCloudflareChallenge)
        assertEquals(FetchFailureCategory.CLOUDFLARE_CHALLENGE, realCf.failureCategory)

        val paywall = classifyHttpResponse(
            code = 200,
            body = "<div>Unlock this chapter · requires 10 coins</div>"
        )
        assertTrue(paywall.isPaywalled)
        assertEquals(FetchFailureCategory.PAYWALLED, paywall.failureCategory)
    }

    @Test
    fun `webview fallback requires all four safety conditions`() {
        assertFalse(
            shouldUseWebViewFallback(
                httpCode = 403,
                failureCategory = FetchFailureCategory.CLOUDFLARE_CHALLENGE,
                foundChapterCount = 0,
                knownTotalChapters = 40,
                isConfirmedOneshot = false,
                hasJsRenderingEvidence = true
            )
        )
        assertFalse(
            shouldUseWebViewFallback(
                httpCode = 200,
                failureCategory = FetchFailureCategory.NONE,
                foundChapterCount = 0,
                knownTotalChapters = 1,
                isConfirmedOneshot = true,
                hasJsRenderingEvidence = true
            )
        )
        assertFalse(
            shouldUseWebViewFallback(
                httpCode = 200,
                failureCategory = FetchFailureCategory.NONE,
                foundChapterCount = 0,
                knownTotalChapters = null,
                isConfirmedOneshot = false,
                hasJsRenderingEvidence = false
            )
        )
        assertTrue(
            shouldUseWebViewFallback(
                httpCode = 200,
                failureCategory = FetchFailureCategory.NONE,
                foundChapterCount = 1,
                knownTotalChapters = 25,
                isConfirmedOneshot = false,
                hasJsRenderingEvidence = false
            )
        )
    }

    @Test
    fun `supervisorScope isolates crashing source while healthy sources succeed`() = runTest {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            when {
                url.contains("asurascans.com") -> throw IllegalStateException("Simulated adapter crash")
                url.contains("valirscans.org") && url.contains("posts") -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body(
                        """{"posts":[{"id":1,"postTitle":"Our Guild's Idol","slug":"our-guilds-idol","featuredImage":"https://media.valirscans.org/idol.webp","isNovel":false,"totalChapters":58}]}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
                else -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .header("Content-Type", "text/html")
                    .body("404".toResponseBody("text/html".toMediaType()))
                    .build()
            }
        }
        val fetcher = MultiSourceFetcher(client = OkHttpClient.Builder().addInterceptor(interceptor).build())
        val sources = curatedBuiltInSources(emptyList()).filter {
            it.id == "src_asurascan" || it.id == "src_valirscan"
        }.map { it.copy(enabled = true) }

        val results = fetcher.searchTitlesAcrossSources(
            sources = sources,
            query = "Our Guild's Idol",
            limitPerSource = 15
        )

        assertEquals(2, results.size)
        val valir = results.first { it.sourceName == "Valirscan" }
        val asura = results.first { it.sourceName == "Asurascan" }
        assertTrue(valir.success)
        assertEquals("https://valirscans.org/series/comic/our-guilds-idol", valir.items.first().sourceUrl)
        assertEquals("https://valirscans.org/", valir.items.first().coverRefererUrl)
        assertFalse(asura.success)
    }

    @Test
    fun `ikenCms preserves vortex same-origin priority and fetches nyxscan separately`() = runTest {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            requestedUrls.add(url)
            when {
                url.startsWith("https://vortexscans.org/api/posts") -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body(
                        """{"posts":[{"id":77,"postTitle":"Vortex Knight","slug":"vortex-knight","featuredImage":"https://storage.vortexscans.org/vk.jpg","isNovel":false,"totalChapters":19}]}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
                url.startsWith("https://api.vortexscans.org/") -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .header("Content-Type", "text/html")
                    .body("Forbidden".toResponseBody("text/html".toMediaType()))
                    .build()
                url.contains("nyxscans.com") && url.contains("/api/posts") -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body(
                        """{"posts":[{"id":88,"postTitle":"Nyx Shadow Blade","slug":"nyx-shadow-blade","featuredImage":"https://nyxscans.com/nyx.jpg","isNovel":false,"totalChapters":31}]}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
                else -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .header("Content-Type", "text/html")
                    .body("404".toResponseBody("text/html".toMediaType()))
                    .build()
            }
        }
        val fetcher = MultiSourceFetcher(client = OkHttpClient.Builder().addInterceptor(interceptor).build())
        val vortex = curatedBuiltInSources(emptyList()).first { it.id == "src_vortexscan" }.copy(enabled = true)
        val nyx = curatedBuiltInSources(emptyList()).first { it.id == "src_nyxscan" }.copy(enabled = true)

        val vortexRes = fetcher.fetchFromSource(vortex, query = "Vortex Knight")
        val nyxRes = fetcher.fetchFromSource(nyx, query = "Nyx Shadow")

        assertTrue(vortexRes.success)
        assertEquals("Vortex Knight", vortexRes.items.single().title)
        assertTrue(
            "Same-origin vortexscans.org/api/posts must be tried before api.vortexscans.org",
            requestedUrls.first { it.contains("vortexscans.org") }.startsWith("https://vortexscans.org/api/posts")
        )
        assertTrue(nyxRes.success)
        assertEquals("Nyx Shadow Blade", nyxRes.items.single().title)
    }

    @Test
    fun `title match helper assigns synopsis-only candidates to OTHER_SOURCE below 0_34`() {
        val exact = TitleMatchHelper.scoreCandidate(
            originalQuery = "Solo Leveling",
            expandedVariants = emptyList(),
            candidateTitle = "Solo Leveling"
        )
        assertEquals(MatchTier.DIRECT, exact.tier)
        assertTrue(exact.score >= 0.9)

        val relatedTheme = TitleMatchHelper.scoreCandidate(
            originalQuery = "Reincarnation",
            expandedVariants = emptyList(),
            candidateTitle = "Chronicles of the Returner",
            rawTags = listOf("Regression"),
            relatedThemes = listOf("Regression")
        )
        assertEquals(MatchTier.RELATED, relatedTheme.tier)

        val synopsisOnly = TitleMatchHelper.scoreCandidate(
            originalQuery = "Golden Spoon",
            expandedVariants = emptyList(),
            candidateTitle = "Unrelated Academy Chronicles",
            synopsis = "A tale featuring a golden spoon heirloom in the capital."
        )
        assertEquals(MatchTier.OTHER_SOURCE, synopsisOnly.tier)
        assertTrue(synopsisOnly.score < 0.34)
    }
}
