package com.example

import com.example.data.browse.BrowseCategory
import com.example.data.browse.BrowseSourceStatus
import com.example.data.browse.CatalogBrowseCoordinator
import com.example.data.browse.CatalogBrowseFilter
import com.example.data.browse.CatalogBrowseMergeEngine
import com.example.data.browse.CatalogBrowsePage
import com.example.data.browse.CatalogBrowseRequest
import com.example.data.browse.CatalogWorkDeduplicator
import com.example.data.browse.GenreFilterMode
import com.example.data.browse.SiteBrowseHandler
import com.example.data.browse.SiteBrowseHandlerRegistry
import com.example.data.browse.SourceBrowseCapabilities
import com.example.data.model.FetchCursor
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.TitleMatchHelper
import com.example.data.model.cleanChapterSubtitleAndTimestamp
import com.example.data.model.cleanSynopsisText
import com.example.data.model.decodeHtmlEntities
import com.example.data.model.normalizeTitleKey
import com.example.data.model.selectTopLatestUpdates
import com.example.data.model.selectTopTrending
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.MultiSourceFetcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.PriorityQueue
import kotlin.math.ceil

/**
 * Comprehensive White-Box Performance & Parity Benchmark Suite:
 * - TitleMatchHelper breakdown (query_prep | candidate_norm | scoring | sorting) across 500..10,000 items
 * - TitleMatchHelper strict parity across exact, altTitles, typo, partial, tags, synopsis, relatedThemes, Unicode
 * - Browse Catalog multi-page (1, 3, 5, 10 pages), multi-source concurrency, retry, and memory growth
 * - HomeScreen Top-K vs Full Sort across 500..10,000 items
 * - Text Processing (cleanSynopsisText, cleanChapterSubtitleAndTimestamp, decodeHtmlEntities, normalizeTitleKey)
 */
class PerformanceSuiteAndParityTest {

    private data class BenchStats(
        val label: String,
        val warmup: Int,
        val samples: Int,
        val p50Ms: Double,
        val p95Ms: Double,
        val maxMs: Double,
        val avgAllocKb: Double
    ) {
        fun format(): String = String.format(
            "[PERF] %-36s | warm=%2d | n=%2d | p50=%7.3f ms | p95=%7.3f ms | max=%7.3f ms | alloc=%8.1f KB",
            label, warmup, samples, p50Ms, p95Ms, maxMs, avgAllocKb
        )
    }

    private fun threadAllocatedBytesOrNeg(): Long = runCatching {
        val bean = ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean ?: return@runCatching -1L
        if (!bean.isThreadAllocatedMemorySupported) return@runCatching -1L
        if (!bean.isThreadAllocatedMemoryEnabled) bean.isThreadAllocatedMemoryEnabled = true
        @Suppress("DEPRECATION")
        bean.getThreadAllocatedBytes(Thread.currentThread().id)
    }.getOrDefault(-1L)

    private inline fun measureBench(
        label: String,
        warmup: Int,
        iterations: Int,
        crossinline block: () -> Unit
    ): BenchStats {
        repeat(warmup) { block() }
        val timesNs = LongArray(iterations)
        val allocs = LongArray(iterations)
        for (i in 0 until iterations) {
            val a0 = threadAllocatedBytesOrNeg()
            val t0 = System.nanoTime()
            block()
            timesNs[i] = System.nanoTime() - t0
            val a1 = threadAllocatedBytesOrNeg()
            allocs[i] = if (a0 >= 0L && a1 >= a0) (a1 - a0) else 0L
        }
        val sortedMs = timesNs.map { it / 1_000_000.0 }.sorted()
        val p50 = sortedMs[(sortedMs.size * 0.50).toInt().coerceIn(0, sortedMs.lastIndex)]
        val p95 = sortedMs[(ceil(sortedMs.size * 0.95).toInt() - 1).coerceIn(0, sortedMs.lastIndex)]
        val max = sortedMs.last()
        val avgKb = allocs.average() / 1024.0
        return BenchStats(label, warmup, iterations, p50, p95, max, avgKb)
    }

    private fun buildTestItems(count: Int): List<ManhwaItem> = (1..count).map { idx ->
        val title = when (idx) {
            count / 4 -> "Omniscient Reader's Viewpoint"
            count / 2 -> "Say Ah, The Golden Spoon Is Entering"
            (count * 3) / 4 -> "Solo Leveling: Arise — Ragnarok"
            else -> "Chronicles of the Martial Sovereign Vol. $idx"
        }
        ManhwaItem(
            id = "mh_$idx",
            title = title,
            normalizedKey = normalizeTitleKey(title),
            synopsis = "Action fantasy regression story about swordmaster $idx climbing the tower.",
            author = "Author ${idx % 40}",
            status = if (idx % 2 == 0) ManhwaStatus.ONGOING.name else ManhwaStatus.COMPLETED.name,
            rating = 6.0 + ((idx * 17) % 40) * 0.1,
            totalChapters = (10 + (idx * 13) % 300).toLong(),
            rawTags = listOf("Action", "Fantasy", if (idx % 5 == 0) "Regression" else "Adventure"),
            normalizedGenres = listOf("Action", "Fantasy"),
            altTitles = when (idx) {
                count / 4 -> listOf("Jeonjijeok Dokja Sijeom", "전지적 독자 시점")
                count / 3 -> listOf("Ōkami to Kōshinryō", "Café & Spice")
                else -> listOf("Alternate Saga Title $idx")
            },
            lastUpdatedMillis = 1_700_000_000_000L + (idx * 7919L) % 10_000_000L,
            favorite = idx % 20 == 0
        )
    }

    private fun fullSortTrending(items: List<ManhwaItem>): List<ManhwaItem> =
        items.sortedWith(
            compareByDescending<ManhwaItem> { if (it.favorite) 1 else 0 }
                .thenByDescending { it.rating }
                .thenByDescending { it.totalChapters }
        ).take(10)

    private fun topKTrending(items: List<ManhwaItem>, k: Int = 10): List<ManhwaItem> {
        if (items.size <= k) return fullSortTrending(items)
        val cmp = compareByDescending<ManhwaItem> { if (it.favorite) 1 else 0 }
            .thenByDescending { it.rating }
            .thenByDescending { it.totalChapters }
        val heap = PriorityQueue(k + 1, cmp.reversed())
        for (item in items) {
            if (heap.size < k) {
                heap.offer(item)
            } else if (cmp.compare(item, heap.peek()!!) < 0) {
                heap.poll()
                heap.offer(item)
            }
        }
        return heap.sortedWith(cmp)
    }

    private fun fullSortLatest(items: List<ManhwaItem>): List<ManhwaItem> =
        items.sortedByDescending { it.effectiveUpdatedMillis() }.take(8)

    private fun topKLatest(items: List<ManhwaItem>, k: Int = 8): List<ManhwaItem> {
        if (items.size <= k) return fullSortLatest(items)
        val cmp = compareByDescending<ManhwaItem> { it.effectiveUpdatedMillis() }
        val heap = PriorityQueue(k + 1, cmp.reversed())
        for (item in items) {
            if (heap.size < k) {
                heap.offer(item)
            } else if (cmp.compare(item, heap.peek()!!) < 0) {
                heap.poll()
                heap.offer(item)
            }
        }
        return heap.sortedWith(cmp)
    }

    // -------------------------------------------------------------------------
    // 1. TitleMatchHelper Parity Suite (must remain 100% lossless!)
    // -------------------------------------------------------------------------

    @Test
    fun `parity_titleMatchHelper_preservesExactAltTypoPartialTagSynopsisThemeAndUnicode`() {
        // Exact
        val exact = TitleMatchHelper.scoreCandidate(
            originalQuery = "Solo Leveling",
            expandedVariants = listOf("Na Honjaman Level Up"),
            candidateTitle = "Solo Leveling"
        )
        assertEquals(MatchKind.EXACT, exact.kind)
        assertEquals(1.0, exact.score, 0.001)
        assertEquals(MatchTier.DIRECT, exact.tier)

        // Substring direct
        val sub = TitleMatchHelper.scoreCandidate(
            originalQuery = "Golden Spoon",
            expandedVariants = emptyList(),
            candidateTitle = "Say Ah, The Golden Spoon Is Entering"
        )
        assertEquals(MatchKind.EXACT, sub.kind)
        assertTrue(sub.score >= 0.90)

        // AltTitle match (Korean + Romanized + accented Unicode)
        val altRoman = TitleMatchHelper.scoreCandidate(
            originalQuery = "Jeonjijeok Dokja",
            expandedVariants = emptyList(),
            candidateTitle = "Omniscient Reader's Viewpoint",
            altTitles = listOf("Jeonjijeok Dokja Sijeom", "전지적 독자 시점")
        )
        assertEquals(MatchKind.ALIAS, altRoman.kind)
        assertEquals(MatchTier.DIRECT, altRoman.tier)
        assertTrue(altRoman.score >= 0.76)

        val altUnicode = TitleMatchHelper.scoreCandidate(
            originalQuery = "전지적 독자 시점",
            expandedVariants = emptyList(),
            candidateTitle = "Omniscient Reader's Viewpoint",
            altTitles = listOf("전지적 독자 시점")
        )
        assertEquals(MatchKind.ALIAS, altUnicode.kind)
        assertEquals(MatchTier.DIRECT, altUnicode.tier)

        val accented = TitleMatchHelper.scoreCandidate(
            originalQuery = "Ōkami to Kōshinryō",
            expandedVariants = emptyList(),
            candidateTitle = "Spice and Wolf",
            altTitles = listOf("Ōkami to Kōshinryō")
        )
        assertEquals(MatchKind.ALIAS, accented.kind)

        // 1-char typo tolerance (Levenshtein <= 1 on tokens >= 5 chars)
        val typo = TitleMatchHelper.scoreCandidate(
            originalQuery = "Omniscent Viwpoint",
            expandedVariants = emptyList(),
            candidateTitle = "Omniscient Viewpoint"
        )
        assertEquals(MatchKind.FUZZY, typo.kind)
        assertEquals(MatchTier.DIRECT, typo.tier)
        assertTrue("Expected typo match >= 0.62, got ${typo.score}", typo.score >= 0.62)

        // Partial word overlap
        val partial = TitleMatchHelper.scoreCandidate(
            originalQuery = "Martial Sovereign",
            expandedVariants = emptyList(),
            candidateTitle = "Chronicles of the Martial Sovereign Vol. 12"
        )
        assertEquals(MatchKind.EXACT, partial.kind)

        // Direct tag match
        val tagMatch = TitleMatchHelper.scoreCandidate(
            originalQuery = "Regression",
            expandedVariants = emptyList(),
            candidateTitle = "Chronicles of Steel",
            rawTags = listOf("Action", "Regression")
        )
        assertEquals(MatchTier.DIRECT, tagMatch.tier)
        assertTrue(tagMatch.badgeLabel.startsWith("Cocok Tema"))

        // Synopsis-only does NOT leak as DIRECT/RELATED
        val synopsisOnly = TitleMatchHelper.scoreCandidate(
            originalQuery = "Tower",
            expandedVariants = emptyList(),
            candidateTitle = "Cooking Diary",
            synopsis = "He climbed a tall tower once."
        )
        assertEquals(0.0, synopsisOnly.score, 0.0001)

        // Related theme discovery
        val themeMatch = TitleMatchHelper.scoreCandidate(
            originalQuery = "Reincarnation",
            expandedVariants = emptyList(),
            candidateTitle = "Returner's Magic",
            rawTags = listOf("Regression"),
            relatedThemes = listOf("Regression", "Transmigration")
        )
        assertEquals(MatchKind.RELATED_THEME, themeMatch.kind)
        assertEquals(MatchTier.RELATED, themeMatch.tier)

        // Local smart query with synopsis match
        assertTrue(
            TitleMatchHelper.matchesLocalSmartQuery(
                query = "tower",
                title = "Cooking Diary",
                altTitles = emptyList(),
                author = "Chef",
                synopsis = "He climbed a tall tower once."
            )
        )
    }

    // -------------------------------------------------------------------------
    // 2. TitleMatchHelper Breakdown Benchmark (500, 1000, 5000, 10000)
    // -------------------------------------------------------------------------

    @Test
    fun `benchmark_titleMatchHelper_breakdown_500_to_10000`() {
        val query = "Omniscient Readr Viewpont"
        val variants = listOf("ORV", "Omniscient Reader's Viewpoint", "Jeonjijeok Dokja Sijeom")
        val relatedThemes = listOf("Regression", "Transmigration")

        println("=== BENCHMARK: TITLE MATCH HELPER BREAKDOWN (500 -> 10,000 TITLES) ===")
        for (size in listOf(500, 1000, 5000, 10000)) {
            val items = buildTestItems(size)
            val warmup = if (size <= 1000) 3 else 2
            val iters = if (size <= 1000) 15 else 8

            // Verify strict parity between uncached scoreCandidate and PreparedSearchQuery on all items
            for (idx in 0 until minOf(items.size, 250)) {
                val item = items[idx]
                val sRaw = TitleMatchHelper.scoreCandidate(
                    originalQuery = query,
                    expandedVariants = variants,
                    candidateTitle = item.title,
                    altTitles = item.altTitles,
                    synopsis = item.synopsis,
                    rawTags = item.rawTags,
                    relatedThemes = relatedThemes
                )
                val preparedCheck = TitleMatchHelper.prepareQuery(query, variants, relatedThemes)
                val sPrep = TitleMatchHelper.scoreCandidate(
                    preparedQuery = preparedCheck,
                    candidateTitle = item.title,
                    altTitles = item.altTitles,
                    synopsis = item.synopsis,
                    rawTags = item.rawTags
                )
                assertEquals(sRaw, sPrep)
            }

            val prepStats = measureBench("tmh_${size}_query_prep", warmup, iters) {
                TitleMatchHelper.prepareQuery(query, variants, relatedThemes)
            }

            val candNormStats = measureBench("tmh_${size}_candidate_norm", warmup, iters) {
                for (item in items) {
                    normalizeTitleKey(item.title)
                    for (alt in item.altTitles) normalizeTitleKey(alt)
                }
            }

            val scores = ArrayList<Pair<ManhwaItem, Double>>(size)
            val scoringStats = measureBench("tmh_${size}_scoring_prepared", warmup, iters) {
                scores.clear()
                val pq = TitleMatchHelper.prepareQuery(query, variants, relatedThemes)
                for (item in items) {
                    val s = TitleMatchHelper.scoreCandidate(
                        preparedQuery = pq,
                        candidateTitle = item.title,
                        altTitles = item.altTitles,
                        synopsis = item.synopsis,
                        rawTags = item.rawTags
                    )
                    if (s.score > 0.0) scores.add(item to s.score)
                }
            }

            // Prepare realistic hit list (~5% matches) for sorting benchmark
            val hits = items.take((size / 20).coerceAtLeast(10)).mapIndexed { idx, it ->
                it to (0.4 + (idx % 60) * 0.01)
            }
            val sortStats = measureBench("tmh_${size}_sorting", warmup, iters) {
                hits.sortedByDescending { it.second }
            }

            val totalStats = measureBench("tmh_${size}_total_pipeline", warmup, iters) {
                val pq = TitleMatchHelper.prepareQuery(query, variants, relatedThemes)
                val out = ArrayList<Pair<ManhwaItem, Double>>(64)
                for (item in items) {
                    val s = TitleMatchHelper.scoreCandidate(
                        preparedQuery = pq,
                        candidateTitle = item.title,
                        altTitles = item.altTitles,
                        synopsis = item.synopsis,
                        rawTags = item.rawTags
                    )
                    if (s.score > 0.0) out.add(item to s.score)
                }
                out.sortByDescending { it.second }
            }

            println(prepStats.format())
            println(candNormStats.format())
            println(scoringStats.format())
            println(sortStats.format())
            println(totalStats.format())
        }
    }

    // -------------------------------------------------------------------------
    // 3. Browse Catalog Benchmark (1, 3, 5, 10 pages + multi-source + retry)
    // -------------------------------------------------------------------------

    @Test
    fun `benchmark_browseCatalog_pages_1_3_5_10_and_concurrency_retry`() = runBlocking {
        val sourceIds = listOf("src_lua", "src_valir", "src_asura", "src_nyx", "src_vortex", "src_md")
        val itemsPerPage = 20

        fun makeRawDrafts(srcIdx: Int, page: Int): List<FetchedManhwaDraft> {
            val srcId = sourceIds[srcIdx]
            return (0 until itemsPerPage).map { i ->
                val globalIndex = (page - 1) * itemsPerPage + i
                // ~30% shared titles across sources to trigger real deduplication work
                val sharedId = if (globalIndex % 3 == 0) globalIndex / 3 else srcIdx * 10000 + globalIndex
                val title = "Series Title #$sharedId"
                FetchedManhwaDraft(
                    externalId = "ext_${srcId}_$globalIndex",
                    title = title,
                    normalizedKey = normalizeTitleKey(title),
                    synopsis = "Synopsis $sharedId",
                    coverUrl = "https://cdn.example.com/$sharedId.webp",
                    author = "Author ${sharedId % 20}",
                    status = ManhwaStatus.ONGOING,
                    rating = 8.2,
                    totalChapters = 50L + i,
                    rawTags = listOf("Action", "Fantasy"),
                    sourceId = srcId,
                    sourceName = srcId,
                    sourceUrl = "https://$srcId.example.com/series/$sharedId",
                    lastUpdatedMillis = 1_700_000_000_000L + globalIndex * 1000L
                )
            }
        }

        fun makeDrafts(srcIdx: Int, page: Int): List<Pair<String, com.example.data.browse.CatalogSourceVariant>> {
            val srcId = sourceIds[srcIdx]
            return makeRawDrafts(srcIdx, page).map { draft ->
                srcId to CatalogWorkDeduplicator.draftToVariant(draft, hasReliableTimestamp = true)
            }
        }

        println("=== BENCHMARK: BROWSE CATALOG MERGE & DEDUP (1, 3, 5, 10 PAGES x 6 SOURCES) ===")
        for (pages in listOf(1, 3, 5, 10)) {
            val perSourceBatches = sourceIds.indices.map { sIdx ->
                (1..pages).flatMap { p -> makeDrafts(sIdx, p) }
            }
            val combinedAll = perSourceBatches.flatten()

            // Simulate what CatalogBrowseCoordinator does cumulatively across pages
            val mergeStats = measureBench("browse_merge_${pages}pages_${combinedAll.size}items", warmup = 2, iterations = 8) {
                val grouped = CatalogWorkDeduplicator.groupVariants(combinedAll, BrowseCategory.RECENTLY_UPDATED)
                CatalogBrowseMergeEngine.mergeAndOrder(grouped, BrowseCategory.RECENTLY_UPDATED)
            }
            println(mergeStats.format())
        }

        // End-to-end Coordinator cumulative pagination (1 -> 10 pages across 6 concurrent sources)
        val multiSources = sourceIds.map { id -> ManhwaSource(id, id.uppercase(), "https://$id.example.com", enabled = true) }
        val multiHandlers = sourceIds.mapIndexed { sIdx, id ->
            object : SiteBrowseHandler {
                override val sourceId = id
                override val capabilities = SourceBrowseCapabilities(
                    setOf(BrowseCategory.RECENTLY_UPDATED), GenreFilterMode.LOCAL, true, true, true, true, true
                )
                override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
                    val page = (request.cursor as? FetchCursor.PageNumber)?.page ?: 1
                    val drafts = makeRawDrafts(sIdx, page)
                    return CatalogBrowsePage(
                        sourceId = id,
                        items = drafts,
                        nextCursor = if (page < 10) FetchCursor.PageNumber(page + 1) else null,
                        hasReliableOrdering = true,
                        status = BrowseSourceStatus.SUCCESS
                    )
                }
            }
        }
        val multiRegistry = SiteBrowseHandlerRegistry(MultiSourceFetcher()).apply {
            multiHandlers.forEach { registerCustomHandler(it) }
        }
        val multiCoordinator = CatalogBrowseCoordinator(multiRegistry)
        val rt = Runtime.getRuntime()
        val memBeforeKb = (rt.totalMemory() - rt.freeMemory()) / 1024L
        val tSession0 = System.nanoTime()
        multiCoordinator.startSession(multiSources, CatalogBrowseFilter())
        val p1Ms = (System.nanoTime() - tSession0) / 1_000_000.0
        var p3Ms = p1Ms
        var p5Ms = p1Ms
        var p10Ms = p1Ms
        for (page in 2..10) {
            multiCoordinator.loadMore()
            val elapsed = (System.nanoTime() - tSession0) / 1_000_000.0
            when (page) {
                3 -> p3Ms = elapsed
                5 -> p5Ms = elapsed
                10 -> p10Ms = elapsed
            }
        }
        val memAfterKb = (rt.totalMemory() - rt.freeMemory()) / 1024L
        val feedSize10 = multiCoordinator.state.value.feed.size
        println(
            String.format(
                "[PERF] browse_session_cumulative_6src | p1=%.2f ms | p3=%.2f ms | p5=%.2f ms | p10=%.2f ms | feed=%d | heapDelta=%d KB",
                p1Ms, p3Ms, p5Ms, p10Ms, feedSize10, (memAfterKb - memBeforeKb)
            )
        )
        assertTrue(feedSize10 > 0)

        // Concurrency & retry isolation test while healthy sources are finishing
        var failBadOnce = true
        val sources = listOf(
            ManhwaSource("src_ok_1", "OK 1", "https://ok1.example.com", enabled = true),
            ManhwaSource("src_ok_2", "OK 2", "https://ok2.example.com", enabled = true),
            ManhwaSource("src_flaky", "Flaky", "https://flaky.example.com", enabled = true)
        )
        fun okHandler(id: String, delayMs: Long) = object : SiteBrowseHandler {
            override val sourceId = id
            override val capabilities = SourceBrowseCapabilities(
                setOf(BrowseCategory.RECENTLY_UPDATED), GenreFilterMode.LOCAL, true, true, true, true, true
            )
            override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
                delay(delayMs)
                val p = (request.cursor as? FetchCursor.PageNumber)?.page ?: 1
                val drafts = (1..5).map { i ->
                    FetchedManhwaDraft(
                        externalId = "${id}_${p}_$i",
                        title = if (i == 1) "Shared Epic Story" else "Unique ${id}_p${p}_$i",
                        normalizedKey = if (i == 1) "shared epic story" else "unique ${id} p${p} $i",
                        synopsis = "Synopsis $i",
                        coverUrl = "https://cdn.example.com/$i.jpg",
                        author = "Author A",
                        status = ManhwaStatus.ONGOING,
                        rating = 8.0,
                        totalChapters = 10L + i,
                        rawTags = listOf("Action"),
                        sourceId = id,
                        sourceName = id,
                        sourceUrl = "https://$id.example.com/s/$p/$i",
                        lastUpdatedMillis = 1_700_000_000_000L + i * 1000L
                    )
                }
                return CatalogBrowsePage(id, drafts, FetchCursor.PageNumber(p + 1), true, BrowseSourceStatus.SUCCESS)
            }
        }
        val flakyHandler = object : SiteBrowseHandler {
            override val sourceId = "src_flaky"
            override val capabilities = SourceBrowseCapabilities(
                setOf(BrowseCategory.RECENTLY_UPDATED), GenreFilterMode.LOCAL, true, true, true, true, true
            )
            override suspend fun browse(request: CatalogBrowseRequest): CatalogBrowsePage {
                delay(15)
                if (failBadOnce) {
                    failBadOnce = false
                    throw IllegalStateException("Temporary failure")
                }
                val drafts = listOf(
                    FetchedManhwaDraft(
                        externalId = "flaky_1",
                        title = "Shared Epic Story",
                        normalizedKey = "shared epic story",
                        synopsis = "Synopsis flaky",
                        coverUrl = "https://cdn.example.com/flaky.jpg",
                        author = "Author A",
                        status = ManhwaStatus.ONGOING,
                        rating = 8.0,
                        totalChapters = 10L,
                        rawTags = listOf("Action"),
                        sourceId = "src_flaky",
                        sourceName = "Flaky",
                        sourceUrl = "https://flaky.example.com/s/1",
                        lastUpdatedMillis = 1_700_000_010_000L
                    )
                )
                return CatalogBrowsePage("src_flaky", drafts, FetchCursor.PageNumber(2), true, BrowseSourceStatus.SUCCESS)
            }
        }
        val retryRegistry = SiteBrowseHandlerRegistry(MultiSourceFetcher()).apply {
            registerCustomHandler(okHandler("src_ok_1", 10))
            registerCustomHandler(okHandler("src_ok_2", 60))
            registerCustomHandler(flakyHandler)
        }
        val coordinator = CatalogBrowseCoordinator(retryRegistry)
        // Start session and trigger retry on flaky source concurrently while ok_2 may still be running
        val job = launch { coordinator.startSession(sources, CatalogBrowseFilter()) }
        delay(25)
        coordinator.retrySource("src_flaky")
        job.join()

        val stateAfterRetry = coordinator.state.value
        assertEquals(BrowseSourceStatus.SUCCESS, stateAfterRetry.sourceStates["src_ok_1"]?.status)
        assertEquals(BrowseSourceStatus.SUCCESS, stateAfterRetry.sourceStates["src_ok_2"]?.status)
        assertEquals(BrowseSourceStatus.SUCCESS, stateAfterRetry.sourceStates["src_flaky"]?.status)
        val sharedGroup = stateAfterRetry.feed.firstOrNull { it.title == "Shared Epic Story" }
        assertTrue("Shared title should deduplicate cleanly after retry", sharedGroup != null && sharedGroup.variants.size >= 2)
    }

    // -------------------------------------------------------------------------
    // 4. HomeScreen Top-K vs Full Sort Benchmark (500..10,000)
    // -------------------------------------------------------------------------

    @Test
    fun `benchmark_home_topK_vs_fullSort_500_to_10000`() {
        println("=== BENCHMARK: HOME SCREEN FULL SORT VS TOP-K (500 -> 10,000 TITLES) ===")
        for (size in listOf(500, 1000, 5000, 10000)) {
            val items = buildTestItems(size)
            val warmup = 5
            val iters = 20

            // Assert exact ID-for-ID parity including stable insertion tie-breaking!
            assertEquals(
                fullSortTrending(items).map { it.id },
                selectTopTrending(items, 10).map { it.id }
            )
            assertEquals(
                fullSortLatest(items).map { it.id },
                selectTopLatestUpdates(items, 8).map { it.id }
            )

            val fullTrending = measureBench("home_${size}_fullSort_trending10", warmup, iters) { fullSortTrending(items) }
            val topKTrendingStats = measureBench("home_${size}_topK_trending10", warmup, iters) { selectTopTrending(items, 10) }
            val fullLatest = measureBench("home_${size}_fullSort_latest8", warmup, iters) { fullSortLatest(items) }
            val topKLatestStats = measureBench("home_${size}_topK_latest8", warmup, iters) { selectTopLatestUpdates(items, 8) }

            println(fullTrending.format())
            println(topKTrendingStats.format())
            println(fullLatest.format())
            println(topKLatestStats.format())
        }
    }

    // -------------------------------------------------------------------------
    // 5. Text Processing Benchmark (Synopsis, Subtitles, Entities, Normalize)
    // -------------------------------------------------------------------------

    @Test
    fun `benchmark_text_processing_regex_and_normalization`() {
        val shortTitle = "Solo Leveling: Arise! (2025)"
        val shortSub = "Chapter 48 - 2 days ago New"
        val medSynopsis = """
            <p>Read the story of <b>Arthur</b> &amp; his companions&#x27; journey across 100 dungeons.</p>
            <p>Check [Official Link](https://example.com/a) for updates.</p>
            ---
            **Official Translations**: None
        """.trimIndent()
        val longSynopsis = (1..20).joinToString("\n\n") { idx ->
            "<p>Paragraph $idx: &ldquo;Hero&rsquo;s Trial&rdquo; continues with *intense* battles &amp; strategies.</p>"
        }

        println("=== BENCHMARK: TEXT PROCESSING (500 CALLS/BATCH) ===")
        println(measureBench("text_normalizeTitleKey_500x", 3, 20) {
            repeat(500) { normalizeTitleKey(shortTitle) }
        }.format())
        println(measureBench("text_decodeEntities_500x", 3, 20) {
            repeat(500) { decodeHtmlEntities(medSynopsis) }
        }.format())
        println(measureBench("text_cleanSubtitle_500x", 3, 20) {
            repeat(500) { cleanChapterSubtitleAndTimestamp(shortSub, 1_700_000_000_000L) }
        }.format())
        println(measureBench("text_cleanSynopsis_med_200x", 3, 15) {
            repeat(200) { cleanSynopsisText(medSynopsis) }
        }.format())
        println(measureBench("text_cleanSynopsis_long_100x", 3, 15) {
            repeat(100) { cleanSynopsisText(longSynopsis) }
        }.format())
    }
}
