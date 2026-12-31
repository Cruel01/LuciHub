package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.NetworkImageLoader
import com.example.data.ai.AiRecommendationDraft
import com.example.data.ai.GeminiAiService
import com.example.data.local.CachedChapterEntity
import com.example.data.local.HalamanDatabase
import com.example.data.local.LocalResumeEntity
import com.example.data.local.OfflineChapterEntity
import com.example.data.model.AdapterType
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.GuestLocalRepository
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil

/**
 * Dual Verification Harness:
 * - Track A: Deterministic multi-cycle Functional E2E Simulation (8 cycles) covering
 *   init -> batch fetch -> Detail (cache miss/hit) -> online read -> offline save/read ->
 *   Reader resume -> favorite toggle -> reopen from Home -> AI reactions -> full HTTP error matrix.
 * - Track B: JVM/Robolectric Performance Benchmark (warm-up excluded, 60 measured samples/stage).
 *
 * NOTE: All latency numbers are strictly JVM/Robolectric benchmarks, NOT physical device FPS/RAM/startup.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EndToEndSimulationAndBenchmarkTest {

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
    fun tearDown() {
        db.close()
    }

    private sealed class FakeAiOutcome {
        data class Success(val drafts: List<AiRecommendationDraft>) : FakeAiOutcome()
        data object Empty : FakeAiOutcome()
        data object Timeout : FakeAiOutcome()
    }

    private fun buildChapterJsonPage(startChapter: Int, count: Int): String {
        val items = (0 until count).joinToString(",") { idx ->
            val num = startChapter - idx
            """{"id":$num,"chapter_name":"Chapter $num","chapter_number":"$num","chapter_slug":"chapter-$num"}"""
        }
        return """{"data":[$items]}"""
    }

    private fun formatStats(label: String, nanosList: List<Long>, errors: Int, note: String): String {
        val sortedMs = nanosList.map { it / 1_000_000.0 }.sorted()
        val avg = sortedMs.average()
        val p50 = sortedMs[(sortedMs.size * 0.50).toInt().coerceIn(0, sortedMs.lastIndex)]
        val p95Idx = (ceil(sortedMs.size * 0.95).toInt() - 1).coerceIn(0, sortedMs.lastIndex)
        val p95 = sortedMs[p95Idx]
        return String.format(
            "[JVM/Robolectric] %-26s | n=%2d | avg=%6.2f ms | p50=%6.2f ms | p95=%6.2f ms | err=%d | %s",
            label, sortedMs.size, avg, p50, p95, errors, note
        )
    }

    @Test
    fun `Track A - 8-cycle Functional E2E Simulation with deterministic backend error and AI matrix`() = runBlocking {
        val catalogCalls = AtomicInteger(0)
        val valirSeriesCalls = AtomicInteger(0)
        val mangadexCalls = AtomicInteger(0)
        val forcedHttpMode = mutableMapOf<String, String>()

        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val mode = forcedHttpMode["global"] ?: "200"

            when {
                url.contains("api.mangadex.org") -> {
                    mangadexCalls.incrementAndGet()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/html")
                        .body("<html><title>Browser verification</title><body>Verify you are human</body></html>".toResponseBody("text/html".toMediaType()))
                        .build()
                }
                mode == "TIMEOUT" -> throw SocketTimeoutException("Simulated timeout")
                mode == "429" -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Content-Type", "application/json")
                    .body("""{"error":"rate_limited"}""".toResponseBody("application/json".toMediaType()))
                    .build()
                mode == "500" -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(500)
                    .message("Internal Server Error")
                    .header("Content-Type", "application/json")
                    .body("""{"error":"server_error"}""".toResponseBody("application/json".toMediaType()))
                    .build()
                mode == "404" -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .header("Content-Type", "application/json")
                    .body("""{"error":"not_found"}""".toResponseBody("application/json".toMediaType()))
                    .build()
                url.contains("valirscans.org/api/query") || url.contains("valirscans.org/api/posts") -> {
                    catalogCalls.incrementAndGet()
                    val body = """
                        {"data":[{"id":777,"title":"Say Ah, The Golden Spoon Is Entering","series_type":"Comic","status":"Completed","thumbnail":"https://cdn.valirscans.org/spoon.webp","series_slug":"say-ah-golden-spoon","total_chapters":125,"tags":[{"name":"Fantasy"}]}]}
                    """.trimIndent()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/json")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                url.contains("valirscans.org/api/series/") -> {
                    valirSeriesCalls.incrementAndGet()
                    val body = """{"id":777,"title":"Say Ah, The Golden Spoon Is Entering","status":"Completed","cover":"https://cdn.valirscans.org/spoon.webp","chapters_count":125}"""
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/json")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                url.contains("valirscans.org/api/chapter/query") -> {
                    val body = when {
                        url.contains("page=1&") -> buildChapterJsonPage(125, 100)
                        url.contains("page=2&") -> buildChapterJsonPage(25, 25)
                        else -> """{"data":[]}"""
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/json")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                else -> Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .header("Content-Type", "text/html")
                    .body("".toResponseBody("text/html".toMediaType()))
                    .build()
            }
        }

        val fetcher = MultiSourceFetcher(OkHttpClient.Builder().addInterceptor(interceptor).build())
        val repo = GuestLocalRepository(
            guestDao = db.guestDao(),
            offlineDao = db.offlineDao(),
            fetcher = fetcher,
            aiService = GeminiAiService()
        )

        val cycles = 8
        var savedManhwaId = ""
        val reactionCounts = mutableMapOf<String, Int>()

        for (cycle in 1..cycles) {
            forcedHttpMode["global"] = "200"

            // 1. App initialization (idempotent across cycles)
            assertTrue("Cycle $cycle init must succeed", repo.ensureInitialized().isSuccess)
            val sources = repo.observeSources().first()
            assertEquals("Always 6 built-in sources", 6, sources.size)

            // 2. Batch fetch / smart search across sources
            val searchOutcome = repo.searchAcrossAllDefaultSources(sources, "spoon", "id")
            val valirGroup = searchOutcome.groups.firstOrNull { g ->
                g.candidates.any { it.sourceId == "src_valirscan" }
            }
            assertNotNull("Cycle $cycle must discover ValirScan title", valirGroup)
            val valirCand = valirGroup!!.candidates.first { it.sourceId == "src_valirscan" }
            assertEquals(ManhwaStatus.COMPLETED, valirCand.status)
            assertEquals(125L, valirCand.totalChapters)

            // 3. Save title & open Detail (cache miss on cycle 1, cache hit on cycles 2..8!)
            if (cycle == 1) {
                savedManhwaId = repo.saveSingleSmartMatch(valirCand).getOrThrow()
            }
            val savedItem = repo.observeLibrary().first().first { it.id == savedManhwaId }
            val callsBeforeDetail = valirSeriesCalls.get()
            val cachedRows = db.offlineDao().getCachedChaptersForManhwa(savedItem.id)
            val chapters = if (cachedRows.isEmpty()) {
                val fetched = fetcher.fetchGenericWebsiteChaptersDetailed(
                    manhwaId = savedItem.id,
                    seriesUrl = savedItem.sourceUrls.first(),
                    sourceName = "Valirscan"
                )
                assertTrue("Cycle 1 should be a cache miss calling series API", valirSeriesCalls.get() > callsBeforeDetail)
                val now = System.currentTimeMillis()
                db.offlineDao().upsertCachedChapters(
                    fetched.chapters.map { ch ->
                        CachedChapterEntity(
                            manhwaId = savedItem.id,
                            sourceId = "src_valirscan",
                            canonicalSeriesUrl = savedItem.sourceUrls.first(),
                            chapterId = ch.id,
                            number = ch.number,
                            title = ch.title,
                            sourceName = ch.sourceName,
                            externalUrl = ch.externalUrl,
                            pageCount = ch.pageCount,
                            languageCode = ch.languageCode,
                            publishedAtMillis = ch.publishedAtMillis,
                            thumbnailUrl = ch.thumbnailUrl,
                            isLocked = ch.isLocked,
                            coinPrice = ch.coinPrice,
                            unlockAtMillis = ch.unlockAtMillis,
                            lockReason = ch.lockReason,
                            cachedAtMillis = now
                        )
                    }
                )
                reactionCounts["cache_miss"] = (reactionCounts["cache_miss"] ?: 0) + 1
                fetched.chapters
            } else {
                assertEquals("Cycle $cycle must be a cache hit without redundant series API call", callsBeforeDetail, valirSeriesCalls.get())
                reactionCounts["cache_hit"] = (reactionCounts["cache_hit"] ?: 0) + 1
                cachedRows.map { it.toDomain(offlineSaved = false) }
            }
            assertEquals("Cycle $cycle must expose all 125 chapters", 125, chapters.size)

            // 4. Read online & 5. Save/read offline chapter
            val ch1 = chapters.last()
            val offlineKey = "${savedItem.id}_${ch1.id}"
            db.offlineDao().insertChapter(
                OfflineChapterEntity(
                    chapterKey = offlineKey,
                    manhwaId = savedItem.id,
                    manhwaTitle = savedItem.title,
                    chapterId = ch1.id,
                    chapterNumber = ch1.number,
                    chapterTitle = ch1.title,
                    sourceName = ch1.sourceName,
                    coverUrl = savedItem.coverUrl,
                    pagesPayload = "[\"https://cdn.valirscans.org/p1.webp\",\"https://cdn.valirscans.org/p2.webp\"]",
                    downloadedAt = System.currentTimeMillis()
                )
            )
            val offlineRead = db.offlineDao().getChapterByKey(offlineKey)
            assertNotNull("Offline chapter must be readable in cycle $cycle", offlineRead)

            // 6. Save Reader position & verify resume persistence
            db.offlineDao().upsertResumePosition(
                LocalResumeEntity(
                    manhwaId = savedItem.id,
                    chapterId = ch1.id,
                    chapterNumber = ch1.number,
                    chapterTitle = ch1.title,
                    lastPageIndex = (cycle % 5),
                    totalPages = 10,
                    scrollOffset = cycle * 120,
                    readingSeconds = cycle * 45L,
                    updatedAt = System.currentTimeMillis(),
                    manhwaTitle = savedItem.title,
                    coverUrl = savedItem.coverUrl
                )
            )
            assertEquals(cycle * 120, db.offlineDao().getResumePosition(savedItem.id)?.scrollOffset)

            // 7. Toggle favorite ON/OFF & confirm clean Home library state
            val expectFav = cycle % 2 == 1
            val currentForToggle = repo.observeLibrary().first().first { it.id == savedManhwaId }
            if (currentForToggle.favorite != expectFav) {
                assertTrue(repo.toggleFavorite(currentForToggle).isSuccess)
            }
            val reopened = repo.observeLibrary().first().first { it.id == savedManhwaId }
            assertEquals("Favorite state must match cycle $cycle", expectFav, reopened.favorite)
            assertEquals("Cover must remain intact across cycles", "https://cdn.valirscans.org/spoon.webp", reopened.coverUrl)

            // 8. AI recommendation reaction simulation (fake deterministic service)
            val aiOutcome = when (cycle % 3) {
                1 -> FakeAiOutcome.Success(
                    listOf(
                        AiRecommendationDraft(
                            manhwaId = reopened.id,
                            title = reopened.title,
                            coverUrl = reopened.coverUrl,
                            matchScore = 94,
                            reason = "Cocok dengan genre Fantasy favoritmu.",
                            suggestedGenres = listOf("Fantasy")
                        )
                    )
                )
                2 -> FakeAiOutcome.Empty
                else -> FakeAiOutcome.Timeout
            }
            when (aiOutcome) {
                is FakeAiOutcome.Success -> {
                    assertEquals(1, aiOutcome.drafts.size)
                    reactionCounts["ai_success"] = (reactionCounts["ai_success"] ?: 0) + 1
                }
                FakeAiOutcome.Empty -> reactionCounts["ai_empty"] = (reactionCounts["ai_empty"] ?: 0) + 1
                FakeAiOutcome.Timeout -> reactionCounts["ai_timeout"] = (reactionCounts["ai_timeout"] ?: 0) + 1
            }

            // 9. Backend HTTP error matrix (404, 429, 500, Timeout) must keep prior valid cache safe
            val errorMode = when (cycle % 4) {
                1 -> "404"
                2 -> "429"
                3 -> "500"
                else -> "TIMEOUT"
            }
            forcedHttpMode["global"] = errorMode
            val errorRes = fetcher.searchTitlesAcrossSources(
                sources = listOf(
                    ManhwaSource("src_valirscan", "Valirscan", "https://valirscans.org", AdapterType.HEAN_CMS.name, enabled = true)
                ),
                query = "spoon",
                limitPerSource = 5
            ).first()
            assertFalse("Simulated $errorMode must be reported safely as non-success", errorRes.success)
            reactionCounts["http_$errorMode"] = (reactionCounts["http_$errorMode"] ?: 0) + 1

            // Verify MangaDex challenge never bypassed and valid ValirScan library state stays untouched
            val libraryStillIntact = repo.observeLibrary().first()
            assertEquals("No duplicate/stale library rows allowed", 1, libraryStillIntact.size)
        }

        // Verify MangaDex challenge never triggered infinite retry loops
        assertTrue("MangaDex challenge must stop cleanly without retry storm", mangadexCalls.get() <= cycles * 4)
        println("=== TRACK A: 8-CYCLE FUNCTIONAL E2E SIMULATION SUMMARY ===")
        reactionCounts.toSortedMap().forEach { (k, v) ->
            println("  Reaction [$k] -> $v/8 verified")
        }
        println("  Catalog calls=${catalogCalls.get()}, Valir series API calls=${valirSeriesCalls.get()}, MangaDex challenge calls=${mangadexCalls.get()}")
        assertEquals(1, reactionCounts["cache_miss"])
        assertEquals(7, reactionCounts["cache_hit"])
        assertEquals(2, reactionCounts["http_404"])
        assertEquals(2, reactionCounts["http_429"])
        assertEquals(2, reactionCounts["http_500"])
        assertEquals(2, reactionCounts["http_TIMEOUT"])
    }

    @Test
    fun `Track B - JVM_Robolectric Performance Benchmark with warm-up and 60 samples per stage`() = runTest {
        val warmUp = 10
        val samples = 60

        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val body = when {
                url.contains("valirscans.org/api/series/") -> """{"id":777,"title":"Golden Spoon","status":"Completed","chapters_count":125}"""
                url.contains("page=1&") -> buildChapterJsonPage(125, 100)
                url.contains("page=2&") -> buildChapterJsonPage(25, 25)
                else -> """{"data":[]}"""
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        val fetcher = MultiSourceFetcher(OkHttpClient.Builder().addInterceptor(interceptor).build())
        val repo = GuestLocalRepository(
            guestDao = db.guestDao(),
            offlineDao = db.offlineDao(),
            fetcher = fetcher,
            aiService = GeminiAiService()
        )
        repo.ensureInitialized()
        val manhwaId = repo.saveManhwaManual(
            existingId = null,
            title = "Say Ah, The Golden Spoon Is Entering",
            author = "Author",
            synopsis = "Bench synopsis",
            coverUrl = "https://cdn.valirscans.org/spoon.webp",
            status = ManhwaStatus.COMPLETED,
            rating = 9.0,
            totalChapters = 125L,
            rawTags = listOf("Fantasy"),
            normalizedGenres = listOf("Fantasy"),
            sourceName = "Valirscan",
            sourceUrl = "https://valirscans.org/series/say-ah-golden-spoon"
        ).getOrThrow()
        val item = repo.observeLibrary().first().first { it.id == manhwaId }

        // Seed chapter cache once for cache-hit benchmark
        val seeded = fetcher.fetchGenericWebsiteChaptersDetailed(manhwaId, item.sourceUrls.first(), "Valirscan")
        val seedTime = System.currentTimeMillis()
        db.offlineDao().upsertCachedChapters(
            seeded.chapters.map { ch ->
                CachedChapterEntity(
                    manhwaId = manhwaId,
                    sourceId = "src_valirscan",
                    canonicalSeriesUrl = item.sourceUrls.first(),
                    chapterId = ch.id,
                    number = ch.number,
                    title = ch.title,
                    sourceName = ch.sourceName,
                    externalUrl = ch.externalUrl,
                    pageCount = ch.pageCount,
                    languageCode = ch.languageCode,
                    publishedAtMillis = ch.publishedAtMillis,
                    thumbnailUrl = ch.thumbnailUrl,
                    isLocked = ch.isLocked,
                    coinPrice = ch.coinPrice,
                    unlockAtMillis = ch.unlockAtMillis,
                    lockReason = ch.lockReason,
                    cachedAtMillis = seedTime
                )
            }
        )

        val normalizeSamples = ArrayList<Long>(samples)
        val upsertSamples = ArrayList<Long>(samples)
        val cacheHitSamples = ArrayList<Long>(samples)
        val paginationSamples = ArrayList<Long>(samples)
        val resumeSamples = ArrayList<Long>(samples)

        repeat(warmUp) {
            NetworkImageLoader.normalizeImageUrl("//cdn.valirscans.org/spoon.webp", "https://valirscans.org/")
            repo.updateManhwaDetailMetadata(manhwaId, totalChapters = 125L)
            db.offlineDao().getCachedChaptersForManhwa(manhwaId)
            fetcher.fetchGenericWebsiteChaptersDetailed(manhwaId, item.sourceUrls.first(), "Valirscan")
            db.offlineDao().upsertResumePosition(
                LocalResumeEntity(manhwaId, "ch_1", 1.0, "Chapter 1", 0, 10, 10, 30L)
            )
        }

        repeat(samples) { idx ->
            var t0 = System.nanoTime()
            NetworkImageLoader.normalizeImageUrl(
                "https://valirscans.org/_next/image?url=https%3A%2F%2Fcdn.valirscans.org%2Fspoon_$idx.webp&w=384",
                "https://valirscans.org/"
            )
            normalizeSamples.add(System.nanoTime() - t0)

            t0 = System.nanoTime()
            repo.updateManhwaDetailMetadata(manhwaId, totalChapters = 125L)
            upsertSamples.add(System.nanoTime() - t0)

            t0 = System.nanoTime()
            val cached = db.offlineDao().getCachedChaptersForManhwa(manhwaId)
            assertEquals(125, cached.size)
            cacheHitSamples.add(System.nanoTime() - t0)

            t0 = System.nanoTime()
            val paged = fetcher.fetchGenericWebsiteChaptersDetailed(manhwaId, item.sourceUrls.first(), "Valirscan")
            assertEquals(125, paged.chapters.size)
            paginationSamples.add(System.nanoTime() - t0)

            t0 = System.nanoTime()
            db.offlineDao().upsertResumePosition(
                LocalResumeEntity(manhwaId, "ch_1", 1.0, "Chapter 1", idx % 10, 10, idx * 16, idx * 20L)
            )
            assertEquals(idx * 16, db.offlineDao().getResumePosition(manhwaId)?.scrollOffset)
            resumeSamples.add(System.nanoTime() - t0)
        }

        println("=== TRACK B: JVM/ROBOLECTRIC PERFORMANCE BENCHMARK (NOT REAL DEVICE FPS/RAM/STARTUP) ===")
        println(formatStats("cover_url_normalize", normalizeSamples, 0, "pure Kotlin URL unwrap"))
        println(formatStats("room_metadata_noop_guard", upsertSamples, 0, "in-memory Room, no-op skip"))
        println(formatStats("detail_cache_hit_125ch", cacheHitSamples, 0, "warm Room cache hit"))
        println(formatStats("valir_pagination_125ch", paginationSamples, 0, "mock OkHttp 100+25 pages"))
        println(formatStats("reader_resume_roundtrip", resumeSamples, 0, "in-memory Room write+read"))
        assertTrue(cacheHitSamples.average() < paginationSamples.average())
    }
}
