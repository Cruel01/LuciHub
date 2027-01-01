package com.example

import com.example.data.model.ManhwaStatus
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchSourceStatus
import com.example.data.model.SmartSearchSourceStatusCode
import com.example.data.model.computeSmartSearchDerivedCounts
import com.example.data.network.MangaDexEndpoint
import com.example.data.network.MangaDexRateLimitScope
import com.example.data.network.MangaDexRateLimiter
import com.example.data.network.SingleFlightCoordinator
import com.example.data.network.SmartSearchCoordinator
import com.example.ui.screens.ReaderPageKey
import com.example.ui.screens.ReaderPageLoadState
import com.example.ui.screens.ReaderPagePriority
import com.example.ui.screens.ReaderPageStateTracker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

class LuciHubFixesRegressionTest {

    @Before
    fun setUp() {
        MangaDexRateLimiter.resetForTest()
    }

    @After
    fun tearDown() {
        MangaDexRateLimiter.resetForTest()
    }

    @Test
    fun mangaDexRateLimiter_enforcesGlobalAndAtHomeBucketsSeparately() = runBlocking {
        var now = 10_000L
        val delays = mutableListOf<Long>()
        MangaDexRateLimiter.clockProvider = { now }
        MangaDexRateLimiter.delayProvider = { ms ->
            delays.add(ms)
            now += ms
        }

        // First global + first at-home should not wait on each other
        MangaDexRateLimiter.awaitPermit(MangaDexEndpoint.GLOBAL_API)
        MangaDexRateLimiter.awaitPermit(MangaDexEndpoint.AT_HOME)
        assertTrue(delays.isEmpty())

        // Second global after 50ms waits 200ms (4 req/s => 250ms spacing)
        now += 50L
        MangaDexRateLimiter.awaitPermit(MangaDexEndpoint.GLOBAL_API)
        assertEquals(listOf(200L), delays)

        // Second at-home after 250ms total waits 1250ms (40 req/min => 1500ms spacing)
        MangaDexRateLimiter.awaitPermit(MangaDexEndpoint.AT_HOME)
        assertEquals(listOf(200L, 1_250L), delays)
    }

    @Test
    fun mangaDexRateLimiter_scopes429CooldownsProperly() = runBlocking {
        var now = 100_000L
        MangaDexRateLimiter.clockProvider = { now }

        // AT_HOME 429 must NOT stall GLOBAL_API
        MangaDexRateLimiter.recordRateLimit429(
            scope = MangaDexRateLimitScope.AT_HOME,
            retryAfterHeader = "10"
        )
        assertEquals(0L, MangaDexRateLimiter.remainingCooldownMs(MangaDexEndpoint.GLOBAL_API))
        assertEquals(10_000L, MangaDexRateLimiter.remainingCooldownMs(MangaDexEndpoint.AT_HOME))

        // CDN_HOST 429 is isolated per host and never stalls API buckets
        MangaDexRateLimiter.recordRateLimit429(
            scope = MangaDexRateLimitScope.CDN_HOST,
            retryAfterHeader = "7",
            cdnHost = "uploads.mangadex.org"
        )
        assertEquals(7_000L, MangaDexRateLimiter.remainingCdnCooldownMs("uploads.mangadex.org"))
        assertEquals(0L, MangaDexRateLimiter.remainingCdnCooldownMs("cmdxd98sb0x3yprd.mangadex.network"))
        assertEquals(0L, MangaDexRateLimiter.remainingCooldownMs(MangaDexEndpoint.GLOBAL_API))

        // UNKNOWN scope falls back conservatively to GLOBAL_API cooldown (affects both)
        MangaDexRateLimiter.recordRateLimit429(
            scope = MangaDexRateLimitScope.UNKNOWN,
            retryAfterHeader = "15"
        )
        assertEquals(15_000L, MangaDexRateLimiter.remainingCooldownMs(MangaDexEndpoint.GLOBAL_API))
        assertEquals(15_000L, MangaDexRateLimiter.remainingCooldownMs(MangaDexEndpoint.AT_HOME))
    }

    @Test
    fun mangaDexRateLimiter_parsesUnixDelaySecondsAndHttpDateRetryAfter() {
        val baseNow = ZonedDateTime.of(2027, 1, 1, 12, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()

        // Unix epoch seconds header (X-RateLimit-Retry-After)
        val unixSec = (baseNow / 1000L) + 12L
        assertEquals(
            12_000L,
            MangaDexRateLimiter.parseRetryAfterMs(
                retryAfterHeader = "5",
                xRateLimitRetryAfter = unixSec.toString(),
                nowMs = baseNow
            )
        )

        // RFC delay-seconds
        assertEquals(
            8_000L,
            MangaDexRateLimiter.parseRetryAfterMs(
                retryAfterHeader = "8",
                xRateLimitRetryAfter = null,
                nowMs = baseNow
            )
        )

        // RFC HTTP-date
        val futureHttpDate = ZonedDateTime.of(2027, 1, 1, 12, 0, 20, 0, ZoneOffset.UTC)
            .format(DateTimeFormatter.RFC_1123_DATE_TIME)
        assertEquals(
            20_000L,
            MangaDexRateLimiter.parseRetryAfterMs(
                retryAfterHeader = futureHttpDate,
                xRateLimitRetryAfter = null,
                nowMs = baseNow
            )
        )

        // Missing/invalid fallback
        assertEquals(
            MangaDexRateLimiter.DEFAULT_COOLDOWN_MS,
            MangaDexRateLimiter.parseRetryAfterMs(null, "invalid", nowMs = baseNow)
        )
    }

    @Test
    fun mangaDexRateLimiter_sanitizesQueryAndFragmentFromDiagnosticUrls() {
        val raw = "https://api.mangadex.org/at-home/server/ch-123?token=secret&hash=abc#frag"
        assertEquals(
            "https://api.mangadex.org/at-home/server/ch-123",
            MangaDexRateLimiter.sanitizeDiagnosticUrl(raw)
        )
    }

    @Test
    fun singleFlightCoordinator_deduplicatesConcurrentRequests() = runBlocking {
        val coordinator = SingleFlightCoordinator<String, String>()
        val upstreamCalls = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()

        val first = async {
            coordinator.run("same-key") {
                upstreamCalls.incrementAndGet()
                started.complete(Unit)
                gate.await()
                "payload-ok"
            }
        }
        started.await()
        val second = async {
            coordinator.run("same-key") {
                upstreamCalls.incrementAndGet()
                "should-not-run"
            }
        }
        // Yield so second attaches to the existing in-flight CompletableDeferred
        while (coordinator.activeCount() == 1 && !second.isActive) {
            kotlinx.coroutines.yield()
        }
        kotlinx.coroutines.yield()
        gate.complete(Unit)
        assertEquals("payload-ok", first.await())
        assertEquals("payload-ok", second.await())
        assertEquals(1, upstreamCalls.get())
        assertEquals(0, coordinator.activeCount())
    }

    @Test
    fun smartSearch_compositeDedupGuardsHomonymsAndMergesAliases() {
        val homonymA = SmartSearchCandidate(
            candidateId = "lua_1",
            title = "Echoes of Dawn",
            normalizedKey = "echoes of dawn",
            synopsis = "",
            coverUrl = "https://example.com/a.jpg",
            author = "Kim Author",
            status = ManhwaStatus.ONGOING,
            rating = 8.0,
            totalChapters = 10,
            rawTags = listOf("Action"),
            sourceId = "src_luacomic",
            sourceName = "Luacomic",
            sourceUrl = "https://luacomic.org/1",
            externalId = "1",
            matchScore = 0.95
        )
        val homonymB = homonymA.copy(
            candidateId = "valir_1",
            author = "Park CompletelyDifferent",
            sourceId = "src_valirscan",
            sourceName = "Valirscan",
            sourceUrl = "https://valirscans.org/1",
            externalId = "2",
            matchScore = 0.90
        )
        val aliasMatchOfA = homonymA.copy(
            candidateId = "asura_1",
            title = "Dawn's Echo",
            normalizedKey = "dawns echo",
            altTitles = listOf("Echoes of Dawn"),
            author = "Kim Author",
            sourceId = "src_asurascan",
            sourceName = "Asurascan",
            sourceUrl = "https://asurascans.com/1",
            externalId = "3",
            matchScore = 0.88
        )

        val groups = SmartSearchCoordinator.buildRankedGroups(listOf(homonymA, homonymB, aliasMatchOfA))
        assertEquals(2, groups.size)
        val kimGroup = groups.first { it.displayTitle == "Echoes of Dawn" && it.candidates.any { c -> c.sourceId == "src_luacomic" } }
        assertEquals(2, kimGroup.candidates.size)
        assertTrue(kimGroup.candidates.any { it.sourceId == "src_asurascan" })

        val counts = computeSmartSearchDerivedCounts(
            localUniqueTitleCount = 0,
            onlineGroups = groups,
            sourceStatuses = listOf(
                SmartSearchSourceStatus("src_luacomic", "Luacomic", SmartSearchSourceStatusCode.SUCCESS_WITH_RESULTS, itemCount = 1),
                SmartSearchSourceStatus("src_nyxscan", "Nyxscan", SmartSearchSourceStatusCode.LOADING)
            )
        )
        assertEquals(0, counts.localUniqueTitleCount)
        assertEquals(2, counts.onlineUniqueTitleCount)
        assertEquals(3, counts.onlineTitleSourcePairCount)
        assertEquals(3, counts.onlineDistinctSourceCount)
        assertEquals(1, counts.activeSourceCount)
        assertTrue(counts.isAnySourceActive)
    }

    @Test
    fun readerPageTracker_isolates4PartKeyGuardsStaleResultsAndPreemptsLowPriority() {
        val tracker = ReaderPageStateTracker(maxConcurrency = 2)
        val p0 = ReaderPageKey("src_luacomic", "m1", "ch1", 0)
        val p0OtherManga = ReaderPageKey("src_luacomic", "m2", "ch1", 0)
        val p2 = ReaderPageKey("src_luacomic", "m1", "ch1", 2)
        val p3 = ReaderPageKey("src_luacomic", "m1", "ch1", 3)

        // Start two low-priority prefetches occupying both slots
        val (r2, _) = tracker.beginRequest(p2, ReaderPagePriority.PREFETCH)
        val (r3, _) = tracker.beginRequest(p3, ReaderPagePriority.FAR)
        assertEquals(2, tracker.activeCount())

        // ACTIVE page arrives -> must preempt FAR slot (p3)
        val (r0First, preempted) = tracker.beginRequest(p0, ReaderPagePriority.ACTIVE)
        assertEquals(listOf(p3), preempted)
        assertEquals(ReaderPageLoadState.QUEUED, tracker.stateFor(p3))
        assertEquals(ReaderPageLoadState.LOADING, tracker.stateFor(p0))
        assertEquals(ReaderPageLoadState.NOT_REQUESTED, tracker.stateFor(p0OtherManga))

        // Retry page 0 -> stale first request completion/error must be ignored
        val (r0Retry, _) = tracker.beginRequest(p0, ReaderPagePriority.ACTIVE)
        assertFalse(tracker.markFailed(p0, r0First, "old timeout"))
        assertEquals(ReaderPageLoadState.LOADING, tracker.stateFor(p0))
        assertTrue(tracker.markLoaded(p0, r0Retry))
        assertEquals(ReaderPageLoadState.LOADED, tracker.stateFor(p0))

        // Verify bounded prefetch window
        assertEquals(listOf(1, 2), ReaderPageStateTracker.selectPrefetchIndices(0, totalPages = 5, maxAhead = 2))
        assertEquals(listOf(4), ReaderPageStateTracker.selectPrefetchIndices(3, totalPages = 5, maxAhead = 2))
        assertEquals(emptyList<Int>(), ReaderPageStateTracker.selectPrefetchIndices(4, totalPages = 5, maxAhead = 2))

        // Confirm p2 & p3 still isolated cleanly
        assertTrue(tracker.markLoaded(p2, r2))
        assertEquals(ReaderPageLoadState.LOADED, tracker.stateFor(p2))
        assertEquals(ReaderPageLoadState.QUEUED, tracker.stateFor(p3))
        assertTrue(r3 > 0L)
    }
}
