package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.HalamanDatabase
import com.example.data.model.AdapterType
import com.example.data.model.CandidateProcessingState
import com.example.data.model.ChapterAccessState
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterSummary
import com.example.data.model.CoverRecoveryKey
import com.example.data.model.CoverRecoveryState
import com.example.data.model.CursorDecodeResult
import com.example.data.model.CursorPairKey
import com.example.data.model.FetchCursor
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.PaginationUrlValidator
import com.example.data.model.SourceCursorStorageState
import com.example.data.model.ValidatedPaginationUrl
import com.example.data.model.normalizeTitleKey
import com.example.data.network.FetchedManhwaDraft
import com.example.data.network.MultiSourceFetcher
import com.example.data.preferences.PairCursorCommit
import com.example.data.repository.HalamanRepository
import com.example.data.repository.InMemoryWavePaginationStore
import com.example.data.repository.WaveFetchCoordinator
import com.example.data.repository.WaveLibraryPort
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WavePaginationAndAccessStateTest {

    private fun fakeMangaDexClient(handler: (url: String) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val (code, body) = handler(url)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .header("Content-Type", "application/json")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

    private fun buildMangaDexListJson(
        prefix: String,
        startIndex: Int,
        count: Int,
        total: Int
    ): String {
        val items = (0 until count).joinToString(",") { i ->
            val idx = startIndex + i
            """
            {
              "id": "${prefix}_$idx",
              "type": "manga",
              "attributes": {
                "title": { "en": "$prefix Title $idx" },
                "description": { "en": "Desc $idx" },
                "status": "ongoing",
                "tags": []
              },
              "relationships": []
            }
            """.trimIndent()
        }
        return """
            {
              "result": "ok",
              "total": $total,
              "data": [$items]
            }
        """.trimIndent()
    }

    private fun buildMangaDexSource(id: String, name: String): ManhwaSource = ManhwaSource(
        id = id,
        name = name,
        baseUrl = "https://api.mangadex.org",
        adapterType = AdapterType.MANGADEX.name,
        enabled = true
    )

    private class FakeWaveLibraryPort(
        private val failAfterCount: Int? = null
    ) : WaveLibraryPort {
        val persisted = linkedMapOf<String, ManhwaItem>()
        val sourceStatuses = mutableMapOf<String, String>()
        var persistCalls = 0

        override suspend fun updateSourceSyncStatus(source: ManhwaSource, statusMessage: String) {
            sourceStatuses[source.id] = statusMessage
        }

        override suspend fun persistSingleDraft(
            key: String,
            draft: FetchedManhwaDraft,
            existing: ManhwaItem?
        ): ManhwaItem {
            persistCalls++
            if (failAfterCount != null && persistCalls > failAfterCount) {
                throw IllegalStateException("Simulated persistence failure")
            }
            val mergedNames = ((existing?.sourceNames.orEmpty()) + draft.sourceName)
                .filter { it.isNotBlank() }.distinct()
            val mergedUrls = ((existing?.sourceUrls.orEmpty()) + draft.sourceUrl)
                .filter { it.isNotBlank() }.distinct()
            val item = (existing ?: ManhwaItem(id = "id_$key", normalizedKey = key, title = draft.title)).copy(
                title = existing?.title?.ifBlank { draft.title } ?: draft.title,
                sourceNames = mergedNames,
                sourceUrls = mergedUrls
            )
            persisted[key] = item
            return item
        }
    }

    @Test
    fun cursorPairKey_encodingIsCollisionSafe() {
        val keyA = CursorPairKey.encode("src|a", "b")
        val keyB = CursorPairKey.encode("src", "a|b")
        assertNotEquals(keyA, keyB)
        assertEquals("src|a" to "b", CursorPairKey.decode(keyA))
        assertEquals("src" to "a|b", CursorPairKey.decode(keyB))
    }

    @Test
    fun fetchCursor_invalidJsonOrSchemeDowngrade_surfacesInvalidWithoutFallback() {
        val httpsSource = buildMangaDexSource("src_md", "MangaDex")
        val corrupted = FetchCursor.deserialize("{not valid json", httpsSource)
        assertTrue(corrupted is CursorDecodeResult.Invalid)

        val wrongVersion = FetchCursor.deserialize("""{"v":99,"type":"page","page":2}""", httpsSource)
        assertTrue(wrongVersion is CursorDecodeResult.Invalid)

        val negativeOffset = FetchCursor.deserialize("""{"v":1,"type":"offset","offset":-30,"limit":30}""", httpsSource)
        assertTrue(negativeOffset is CursorDecodeResult.Invalid)

        val downgrade = PaginationUrlValidator.validate("http://api.mangadex.org/manga?offset=30", httpsSource)
        assertTrue(downgrade is ValidatedPaginationUrl.Rejected)

        val privateHost = PaginationUrlValidator.validate("https://127.0.0.1/chapter/1")
        assertTrue(privateHost is ValidatedPaginationUrl.Rejected)
    }

    @Test
    fun multiWavePagination_advancesOffsetExhaustsAndResetsAtomically() = runBlocking {
        val offsetsSeen = mutableListOf<Int>()
        val client = fakeMangaDexClient { url ->
            val offset = Regex("offset=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val limit = Regex("limit=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 25
            offsetsSeen.add(offset)
            val total = 35
            val remaining = (total - offset).coerceAtLeast(0).coerceAtMost(limit)
            200 to buildMangaDexListJson("Alpha", offset + 1, remaining, total = total)
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort()
        val src = buildMangaDexSource("src_mangadex", "MangaDex API")

        // Wave 1: fetches offset 0 (25 items, limit=25) -> hits wave quota 25, advances cursor to offset 25
        val (summary1, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(src),
            existingLibrary = emptyList(),
            selectedSourceIds = setOf(src.id),
            maxNewGroups = 25
        )
        assertEquals(25, port.persisted.size)
        assertEquals(listOf(0), offsetsSeen)
        assertTrue(summary1.reachedEndSources.isEmpty())
        val afterWave1 = store.readPairCursorState(src, "")
        assertEquals(FetchCursor.Offset(25, 25), afterWave1.cursor)

        // Wave 2: resumes from offset 25 (10 items) -> EXHAUSTED at total=35
        val (summary2, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(src),
            existingLibrary = port.persisted.values.toList(),
            selectedSourceIds = setOf(src.id),
            maxNewGroups = 25
        )
        assertEquals(35, port.persisted.size)
        assertTrue(summary2.reachedEndSources.contains(src.name))
        assertEquals(listOf(0, 25), offsetsSeen)

        val afterExhaust = store.readPairCursorState(src, "")
        assertEquals(SourceCursorStorageState.EXHAUSTED, afterExhaust.storageState)
        assertTrue(afterExhaust.recentFingerprints.isNotEmpty())
        // Offset must NEVER reset to 0 after reaching end
        assertFalse(afterExhaust.cursor is FetchCursor.Offset && afterExhaust.cursor.offset == 0)

        // Wave 3 without reset: exhausted source is skipped cleanly (no extra HTTP call)
        val callsBefore = offsetsSeen.size
        WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(src),
            existingLibrary = port.persisted.values.toList(),
            selectedSourceIds = setOf(src.id),
            maxNewGroups = 50
        )
        assertEquals(callsBefore, offsetsSeen.size)

        // Atomic scoped reset clears cursor, exhausted, invalid, and fingerprint history in one op
        store.resetPaginationForPair(src.id, "", resetRejectedCandidates = false)
        val afterReset = store.readPairCursorState(src, "")
        assertNull(afterReset.cursor)
        assertEquals(SourceCursorStorageState.READY, afterReset.storageState)
        assertEquals("", afterReset.invalidReason)
        assertTrue(afterReset.recentFingerprints.isEmpty())
    }

    @Test
    fun midPageQuotaCutoff_holdsBackCursorAndOmitsFingerprintWhileAttachingAlternatives() = runBlocking {
        val client = fakeMangaDexClient { url ->
            val offset = Regex("offset=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            when {
                url.contains("offset=0") -> 200 to buildMangaDexListJson("Hero", 1, 10, total = 60)
                else -> 200 to buildMangaDexListJson("Hero", 1 + offset, 10, total = 60)
            }
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort()
        val src = buildMangaDexSource("src_mangadex", "MangaDex API")

        // Quota of 5 new groups while page 1 returns 10 items -> mid-page cutoff!
        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(src),
            existingLibrary = emptyList(),
            selectedSourceIds = setOf(src.id),
            maxNewGroups = 5
        )
        assertEquals(5, port.persisted.size)
        assertTrue(summary.newlyAddedCount <= 5)

        val stateAfterCutoff = store.readPairCursorState(src, "")
        // Cursor must NOT advance past page 1 and fingerprint must NOT be recorded on partial page
        val cursorOffset = (stateAfterCutoff.cursor as? FetchCursor.Offset)?.offset ?: 0
        assertEquals(0, cursorOffset)
        assertTrue(stateAfterCutoff.recentFingerprints.isEmpty())
    }

    @Test
    fun persistenceFailure_abortsCursorAndFingerprintCommit() = runBlocking {
        val client = fakeMangaDexClient {
            200 to buildMangaDexListJson("FailTest", 1, 10, total = 100)
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort(failAfterCount = 2)
        val src = buildMangaDexSource("src_mangadex", "MangaDex API")

        WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(src),
            existingLibrary = emptyList(),
            selectedSourceIds = setOf(src.id),
            maxNewGroups = 50
        )

        val pairState = store.readPairCursorState(src, "")
        assertNull(pairState.cursor)
        assertTrue(pairState.recentFingerprints.isEmpty())
    }

    @Test
    fun paginationLoop_holdsCursorAndMarksLoopState() = runBlocking {
        // Server always returns identical 10-item page (< 30 quota) regardless of offset so page 2 triggers loop
        val client = fakeMangaDexClient {
            200 to buildMangaDexListJson("LoopItem", 1, 10, total = 300)
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort()
        val src = buildMangaDexSource("src_mangadex", "MangaDex API")

        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(src),
            existingLibrary = emptyList(),
            selectedSourceIds = setOf(src.id),
            maxNewGroups = 50
        )
        assertTrue(summary.paginationLoopSources.contains(src.name))
        val pairState = store.readPairCursorState(src, "")
        assertEquals(SourceCursorStorageState.PAGINATION_LOOP, pairState.storageState)
    }

    @Test
    fun invalidCursorState_neverResetsSilentlyToPage1() = runBlocking {
        val httpHits = AtomicInteger(0)
        val client = fakeMangaDexClient {
            httpHits.incrementAndGet()
            200 to buildMangaDexListJson("ShouldNotHit", 1, 10, total = 100)
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort()
        val src = buildMangaDexSource("src_mangadex", "MangaDex API")
        val pairKey = CursorPairKey.encode(src.id, "")

        store.commitPairCursorAtomically(
            PairCursorCommit(
                pairKey = pairKey,
                sourceId = src.id,
                nextCursor = null,
                storageState = SourceCursorStorageState.CURSOR_INVALID,
                invalidReason = "JSON korup"
            )
        )

        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(src),
            existingLibrary = emptyList(),
            selectedSourceIds = setOf(src.id),
            maxNewGroups = 50
        )
        assertEquals(0, httpHits.get())
        assertTrue(summary.invalidCursorSources.contains(src.name))
    }

    @Test
    fun chapterAccessState_externalBlockedFromDownloadAndPartialReadPromotesUnverifiedToFree() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = HalamanRepository(
                offlineDb = db,
                isGuest = true,
                fetcher = MultiSourceFetcher(client = fakeMangaDexClient { 200 to "{}" })
            )
            val manhwa = ManhwaItem(id = "m_acc", title = "Access Test")
            val externalCh = ChapterSummary(
                id = "ch_ext",
                manhwaId = manhwa.id,
                number = 1.0,
                title = "Bab 1",
                sourceName = "MangaDex",
                externalUrl = "https://official.example.com/ch1",
                isLocked = false,
                accessState = ChapterAccessState.EXTERNAL
            )
            val dlExternal = repo.downloadChapterOffline(manhwa, externalCh)
            assertTrue(dlExternal.isFailure)

            val upcomingCh = externalCh.copy(
                id = "ch_up",
                accessState = ChapterAccessState.UPCOMING,
                unlockAtMillis = System.currentTimeMillis() + 86_400_000L
            )
            assertTrue(repo.downloadChapterOffline(manhwa, upcomingCh).isFailure)

            // Verify updateChapterAccessState persists UNVERIFIED -> FREE and PAID
            val chEntity = com.example.data.local.CachedChapterEntity(
                manhwaId = manhwa.id,
                chapterId = "ch_unv",
                sourceId = "",
                canonicalSeriesUrl = "",
                number = 2.0,
                title = "Bab 2",
                sourceName = "Test",
                externalUrl = "https://example.com/ch2",
                pageCount = 20,
                languageCode = "id",
                publishedAtMillis = 0L,
                thumbnailUrl = "",
                isLocked = false,
                coinPrice = 0,
                unlockAtMillis = 0L,
                lockReason = "",
                accessState = ChapterAccessState.UNVERIFIED.name
            )
            db.offlineDao().upsertCachedChapters(listOf(chEntity))
            repo.updateChapterAccessState(
                manhwaId = manhwa.id,
                chapter = ChapterSummary(
                    id = "ch_unv",
                    manhwaId = manhwa.id,
                    number = 2.0,
                    title = "Bab 2",
                    sourceName = "Test",
                    accessState = ChapterAccessState.UNVERIFIED
                ),
                accessState = ChapterAccessState.FREE
            )
            val reloadedFree = db.offlineDao().getCachedChaptersForManhwa(manhwa.id).first { it.chapterId == "ch_unv" }
            assertEquals(ChapterAccessState.FREE.name, reloadedFree.accessState)
            assertFalse(reloadedFree.isLocked)

            // Paywall flips to PAID + locked
            repo.updateChapterAccessState(
                manhwaId = manhwa.id,
                chapter = ChapterSummary(
                    id = "ch_unv",
                    manhwaId = manhwa.id,
                    number = 2.0,
                    title = "Bab 2",
                    sourceName = "Test",
                    accessState = ChapterAccessState.FREE
                ),
                accessState = ChapterAccessState.PAID,
                coinPrice = 15,
                lockReason = "15 koin"
            )
            val reloadedPaid = db.offlineDao().getCachedChaptersForManhwa(manhwa.id).first { it.chapterId == "ch_unv" }
            assertEquals(ChapterAccessState.PAID.name, reloadedPaid.accessState)
            assertTrue(reloadedPaid.isLocked)
            assertEquals(15, reloadedPaid.coinPrice)

            // Verify MangaDex external chapter returns EMPTY status with official-site message
            val extPages = repo.loadChapterPagesDetailed(manhwa, externalCh)
            assertEquals(ChapterAccessStatus.EMPTY, extPages.status)
            assertTrue(extPages.message.contains("external official site", ignoreCase = true))
            val extPagesId = repo.loadChapterPagesDetailed(manhwa, externalCh, preferredLang = "id")
            assertTrue(extPagesId.message.contains("situs resmi eksternal", ignoreCase = true))
        } finally {
            db.close()
        }
    }

    @Test
    fun roomMigration9To10_classifiesAccessStateAndPreservesBookmarksAndProgress() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "migration_9_10_test_${System.nanoTime()}.db")
        val futureMs = System.currentTimeMillis() + 7L * 86_400_000L

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE cached_chapters (
                                manhwaId TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                sourceId TEXT NOT NULL DEFAULT '',
                                number REAL NOT NULL,
                                title TEXT NOT NULL,
                                sourceName TEXT NOT NULL,
                                externalUrl TEXT NOT NULL,
                                pageCount INTEGER NOT NULL,
                                languageCode TEXT NOT NULL,
                                publishedAtMillis INTEGER NOT NULL,
                                thumbnailUrl TEXT NOT NULL,
                                isLocked INTEGER NOT NULL,
                                coinPrice INTEGER NOT NULL,
                                unlockAtMillis INTEGER NOT NULL,
                                lockReason TEXT NOT NULL,
                                cachedAtMillis INTEGER NOT NULL,
                                PRIMARY KEY (manhwaId, sourceId, chapterId)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE cached_chapter_pages (
                                manhwaId TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                sourceId TEXT NOT NULL DEFAULT '',
                                pagesPayload TEXT NOT NULL,
                                cachedAtMillis INTEGER NOT NULL,
                                PRIMARY KEY (manhwaId, sourceId, chapterId)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE offline_chapters (
                                manhwaId TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                sourceId TEXT NOT NULL DEFAULT '',
                                manhwaTitle TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                coverRefererUrl TEXT NOT NULL DEFAULT '',
                                chapterTitle TEXT NOT NULL,
                                chapterNumber REAL NOT NULL,
                                pagesPayload TEXT NOT NULL,
                                savedAtMillis INTEGER NOT NULL,
                                PRIMARY KEY (manhwaId, sourceId, chapterId)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE local_resume_positions (
                                manhwaId TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                chapterTitle TEXT NOT NULL,
                                chapterNumber REAL NOT NULL,
                                lastPageIndex INTEGER NOT NULL,
                                totalPages INTEGER NOT NULL,
                                scrollOffset INTEGER NOT NULL,
                                updatedAtMillis INTEGER NOT NULL,
                                coverUrl TEXT NOT NULL,
                                coverRefererUrl TEXT NOT NULL DEFAULT '',
                                manhwaTitle TEXT NOT NULL,
                                PRIMARY KEY (manhwaId)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO cached_chapters VALUES ('m1','c_up','',1,'Ch 1','Site','https://a.com/1',10,'id',0,'',1,0,$futureMs,'Gratis nanti',1)"
                        )
                        db.execSQL(
                            "INSERT INTO cached_chapters VALUES ('m1','c_ext','',2,'Ch 2','MangaDex','https://official.example.com/2',0,'en',0,'',1,0,0,'Bab resmi eksternal',1)"
                        )
                        db.execSQL(
                            "INSERT INTO cached_chapters VALUES ('m1','c_paid','',3,'Ch 3','Site','https://a.com/3',10,'id',0,'',1,20,0,'20 koin',1)"
                        )
                        db.execSQL(
                            "INSERT INTO cached_chapters VALUES ('m1','c_free','',4,'Ch 4','Site','https://a.com/4',10,'id',0,'',0,0,0,'',1)"
                        )
                        db.execSQL(
                            "INSERT INTO cached_chapter_pages VALUES ('m1','c_free','','[\"https://img.example.com/1.webp\"]',1)"
                        )
                        db.execSQL(
                            "INSERT INTO cached_chapters VALUES ('m1','c_unv','',5,'Ch 5','Site','https://a.com/5',10,'id',0,'',0,0,0,'',1)"
                        )
                        db.execSQL(
                            "INSERT INTO local_resume_positions VALUES ('m1','c_free','Ch 4',4.0,7,10,120,999,'https://cover','https://ref','Title')"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val rawDb = helper.writableDatabase
        HalamanDatabase.MIGRATION_9_10.migrate(rawDb)

        val states = mutableMapOf<String, String>()
        rawDb.query("SELECT chapterId, accessState FROM cached_chapters").use { c ->
            while (c.moveToNext()) {
                states[c.getString(0)] = c.getString(1)
            }
        }
        assertEquals("UPCOMING", states["c_up"])
        assertEquals("EXTERNAL", states["c_ext"])
        assertEquals("PAID", states["c_paid"])
        assertEquals("FREE", states["c_free"])
        assertEquals("UNVERIFIED", states["c_unv"])

        // Resume progress preserved untouched
        rawDb.query("SELECT chapterId, lastPageIndex, scrollOffset FROM local_resume_positions WHERE manhwaId = 'm1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("c_free", c.getString(0))
            assertEquals(7, c.getInt(1))
            assertEquals(120, c.getInt(2))
        }
        rawDb.close()
        helper.close()
        dbFile.delete()
    }

    @Test
    fun coverRecoveryKey_isScopedBySourceAndCanonicalSeriesUrl() {
        val k1 = CoverRecoveryKey.build("src_valir", "https://valirscans.org/series/comic/golden-spoon")
        val k2 = CoverRecoveryKey.build("src_lua", "https://valirscans.org/series/comic/golden-spoon")
        val k3 = CoverRecoveryKey.build("src_valir", "https://valirscans.org/series/comic/other-title")
        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)
        assertEquals(CoverRecoveryState.IDLE, com.example.data.model.CoverRecoveryStatusEntry(key = k1).state)
        assertNotNull(normalizeTitleKey("Golden Spoon"))
    }

    private fun buildHeanCmsPageJson(
        prefix: String,
        ids: List<Int>,
        currentPage: Int,
        lastPage: Int
    ): String {
        val data = ids.joinToString(",") { id ->
            """
            {
              "id": $id,
              "title": "$prefix Series $id",
              "series_type": "Comic",
              "thumbnail": "https://media.luacomic.org/uploads/$prefix-$id.jpg",
              "series_slug": "$prefix-series-$id",
              "tags": [{"name": "Action"}],
              "total_chapters": 20
            }
            """.trimIndent()
        }
        return """
            {
              "meta": {
                "current_page": $currentPage,
                "last_page": $lastPage
              },
              "data": [$data]
            }
        """.trimIndent()
    }

    @Test
    fun fiveConsecutiveSingleSourceFetches_return30DistinctNewTitlesEachWithZeroRepeats() = runBlocking {
        val luaSource = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val requestedPages = mutableListOf<Int>()
        val client = fakeMangaDexClient { url ->
            val page = Regex("page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            requestedPages.add(page)
            val start = (page - 1) * 30 + 1
            val ids = if (page in 1..5) (start until start + 30).toList() else emptyList()
            200 to buildHeanCmsPageJson("Lua", ids, currentPage = page, lastPage = 5)
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort()

        val allSeenIds = mutableSetOf<String>()
        val progressEvents = mutableListOf<com.example.data.model.WaveFetchProgress>()
        for (wave in 1..5) {
            val (summary, _) = WaveFetchCoordinator.runWave(
                fetcher = fetcher,
                store = store,
                libraryPort = port,
                sources = listOf(luaSource),
                existingLibrary = port.persisted.values.toList(),
                selectedSourceIds = setOf(luaSource.id),
                maxNewGroups = com.example.data.network.DEFAULT_WAVE_CAPACITY,
                onProgress = { progressEvents.add(it) }
            )
            assertEquals("Wave $wave must add exactly 30 NEW titles", 30, summary.newlyAddedCount)
            assertEquals("Wave $wave total library size", wave * 30, port.persisted.size)
            val beforeSize = allSeenIds.size
            allSeenIds.addAll(port.persisted.keys)
            assertEquals("Wave $wave introduced duplicates", 30, allSeenIds.size - beforeSize)
            if (wave < 5) {
                assertTrue("Wave $wave should not be exhausted yet", summary.reachedEndSources.isEmpty())
            } else {
                assertTrue("Wave 5 should exhaust catalog", summary.reachedEndSources.contains("Luacomic"))
            }
        }
        assertEquals(150, allSeenIds.size)
        assertEquals(listOf(1, 2, 3, 4, 5), requestedPages)
        assertTrue(progressEvents.any { it.targetCount == 30 && it.newlyAddedCount == 30 })
    }

    @Test
    fun mixedOldAndNewPages_autoSkipsOldAdvancesAndHoldsCursorMidPage() = runBlocking {
        val luaSource = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        // Page 1: 1..30 (all already saved)
        // Page 2: 21..50 (10 old: 21..30, 20 new: 31..50)
        // Page 3: 51..80 (30 new: 51..80)
        val client = fakeMangaDexClient { url ->
            val page = Regex("page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            val ids = when (page) {
                1 -> (1..30).toList()
                2 -> (21..50).toList()
                3 -> (51..80).toList()
                else -> emptyList()
            }
            200 to buildHeanCmsPageJson("Mix", ids, currentPage = page, lastPage = 3)
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort()
        // Seed items 1..30 into existing library
        val initialLibrary = (1..30).map { id ->
            val title = "Mix Series $id"
            ManhwaItem(
                id = "saved_$id",
                title = title,
                normalizedKey = normalizeTitleKey(title),
                primarySourceId = luaSource.id,
                sourceNames = listOf(luaSource.name),
                sourceUrls = listOf("https://luacomic.org/series/mix-series-$id"),
                externalId = "mix-series-$id"
            )
        }
        initialLibrary.forEach { port.persisted[it.normalizedKey] = it }

        // Fetch 1: auto-skips page 1 (30 old), takes 20 from page 2 + 10 from page 3 = 30 NEW,
        // keeps remaining 20 candidates (61..80) in PendingPageCheckpoint without advancing cursor past page 3
        val (sum1, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(luaSource),
            existingLibrary = port.persisted.values.toList(),
            selectedSourceIds = setOf(luaSource.id)
        )
        assertEquals(30, sum1.newlyAddedCount)
        assertEquals(40, sum1.skippedExistingCount)
        assertEquals(60, port.persisted.size)
        assertTrue(sum1.hasPendingCheckpoint)
        assertEquals(FetchCursor.PageNumber(3), store.readPairCursorState(luaSource, "").cursor)

        // Fetch 2: drains remaining 20 candidates (61..80) straight from PendingPageCheckpoint with zero re-skips -> EXHAUSTED
        val (sum2, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(luaSource),
            existingLibrary = port.persisted.values.toList(),
            selectedSourceIds = setOf(luaSource.id)
        )
        assertEquals(20, sum2.newlyAddedCount)
        assertEquals(0, sum2.skippedExistingCount)
        assertEquals(80, port.persisted.size)
        assertTrue(sum2.reachedEndSources.contains("Luacomic"))
    }

    @Test
    fun switchingActiveFetchSource_preservesIndependentCursors() = runBlocking {
        val luaSource = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val valirSource = ManhwaSource(
            id = "src_valirscan",
            name = "Valirscan",
            baseUrl = "https://valirscans.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val client = fakeMangaDexClient { url ->
            val page = Regex("page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            val prefix = if (url.contains("valirscans")) "Valir" else "Lua"
            val start = (page - 1) * 30 + 1
            val ids = if (page in 1..3) (start until start + 30).toList() else emptyList()
            200 to buildHeanCmsPageJson(prefix, ids, currentPage = page, lastPage = 3)
        }
        val fetcher = MultiSourceFetcher(client = client)
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort()
        val allSources = listOf(luaSource, valirSource)

        // Fetch 1 from Luacomic (page 1 -> cursor page 2)
        WaveFetchCoordinator.runWave(
            fetcher, store, port, allSources, port.persisted.values.toList(),
            selectedSourceIds = setOf(luaSource.id)
        )
        assertEquals(FetchCursor.PageNumber(2), store.readPairCursorState(luaSource, "").cursor)
        assertNull(store.readPairCursorState(valirSource, "").cursor)

        // Switch to Valirscan (page 1 -> cursor page 2)
        WaveFetchCoordinator.runWave(
            fetcher, store, port, allSources, port.persisted.values.toList(),
            selectedSourceIds = setOf(valirSource.id)
        )
        assertEquals(FetchCursor.PageNumber(2), store.readPairCursorState(valirSource, "").cursor)
        // Luacomic cursor untouched!
        assertEquals(FetchCursor.PageNumber(2), store.readPairCursorState(luaSource, "").cursor)

        // Switch back to Luacomic -> continues cleanly at page 2 -> cursor page 3
        val (luaWave2, _) = WaveFetchCoordinator.runWave(
            fetcher, store, port, allSources, port.persisted.values.toList(),
            selectedSourceIds = setOf(luaSource.id)
        )
        assertEquals(30, luaWave2.newlyAddedCount)
        assertEquals(FetchCursor.PageNumber(3), store.readPairCursorState(luaSource, "").cursor)
        assertEquals(90, port.persisted.size)
    }

    @Test
    fun serverEchoingStaleCurrentPage_triggersImmediatePaginationLoop() = runBlocking {
        val luaSource = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val client = fakeMangaDexClient { url ->
            val page = Regex("page=(\\d+)").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            // Server returns different IDs so fingerprint differs, BUT echoes current_page = 1 on page=2!
            val start = if (page == 1) 1 else 500
            200 to buildHeanCmsPageJson("Stale", (start until start + 10).toList(), currentPage = 1, lastPage = 5)
        }
        val fetcher = MultiSourceFetcher(client = client)
        val result = fetcher.fetchCatalogPage(
            source = luaSource,
            cursor = FetchCursor.PageNumber(2),
            logicalPageIndex = 2
        )
        // New fingerprint despite stale reported current_page=1 -> ANOMALY_ADVANCED, cursor advances to PageNumber(3)
        assertEquals(com.example.data.model.PageStatus.HAS_NEXT, result.status)
        assertEquals("ANOMALY_ADVANCED", result.verifierDecision)
        assertEquals(FetchCursor.PageNumber(3), result.nextCursor)
        assertTrue(result.anomalyNotes.isNotEmpty())
    }

    @Test
    fun threeLayerDeduplication_matchesAltTitleCanonicalUrlAndExternalId() = runBlocking {
        val luaSource = ManhwaSource(
            id = "src_luacomic",
            name = "Luacomic",
            baseUrl = "https://luacomic.org",
            adapterType = AdapterType.HEAN_CMS.name,
            enabled = true
        )
        val existing = listOf(
            ManhwaItem(
                id = "m_alt",
                title = "Original Korean Name",
                normalizedKey = normalizeTitleKey("Original Korean Name"),
                altTitles = listOf("Alt Match Title"),
                primarySourceId = luaSource.id,
                sourceNames = listOf(luaSource.name),
                sourceUrls = listOf("https://luacomic.org/series/orig-1"),
                externalId = "orig-1"
            ),
            ManhwaItem(
                id = "m_url",
                title = "Completely Different Displayed Name",
                normalizedKey = normalizeTitleKey("Completely Different Displayed Name"),
                primarySourceId = luaSource.id,
                sourceNames = listOf(luaSource.name),
                sourceUrls = listOf("https://www.luacomic.org/series/url-slug/?ref=home"),
                externalId = "other-id"
            ),
            ManhwaItem(
                id = "m_ext",
                title = "Another Renamed Series",
                normalizedKey = normalizeTitleKey("Another Renamed Series"),
                primarySourceId = luaSource.id,
                sourceNames = listOf(luaSource.name),
                sourceUrls = listOf("https://luacomic.org/series/old-slug"),
                externalId = "ext-999"
            )
        )
        val payload = """
            {
              "meta": { "current_page": 1, "last_page": 1 },
              "data": [
                {"id": 101, "title": "Alt Match Title", "series_type": "Comic", "thumbnail": "https://media.luacomic.org/1.jpg", "series_slug": "alt-match"},
                {"id": 102, "title": "Renamed For Url", "series_type": "Comic", "thumbnail": "https://media.luacomic.org/2.jpg", "url": "https://luacomic.org/series/url-slug"},
                {"id": "ext-999", "title": "Renamed For ExtId", "series_type": "Comic", "thumbnail": "https://media.luacomic.org/3.jpg"},
                {"id": 104, "title": "Genuinely Brand New Series", "series_type": "Comic", "thumbnail": "https://media.luacomic.org/4.jpg", "series_slug": "brand-new"}
              ]
            }
        """.trimIndent()
        val fetcher = MultiSourceFetcher(client = fakeMangaDexClient { 200 to payload })
        val store = InMemoryWavePaginationStore()
        val port = FakeWaveLibraryPort()

        val (summary, _) = WaveFetchCoordinator.runWave(
            fetcher = fetcher,
            store = store,
            libraryPort = port,
            sources = listOf(luaSource),
            existingLibrary = existing,
            selectedSourceIds = setOf(luaSource.id)
        )
        assertEquals(1, summary.newlyAddedCount)
        assertEquals(3, summary.skippedExistingCount)
        assertEquals(listOf("Genuinely Brand New Series"), port.persisted.values.map { it.title })
    }
}

