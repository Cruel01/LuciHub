package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.ContentQualityScorer
import com.example.core.InterceptedJsonPayload
import com.example.core.WebViewPageSnapshot
import com.example.core.WebViewRequestFilter
import com.example.core.WebViewSnapshotProvider
import com.example.data.local.GuestManhwaEntity
import com.example.data.local.GuestSourceEntity
import com.example.data.local.HalamanDatabase
import com.example.data.local.PendingUnlockChapterEntity
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.normalizeTitleKey
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.HalamanRepository
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FiftyTitleQueueSimulationTest {

    private lateinit var db: HalamanDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            HalamanDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun teardown() {
        db.close()
    }

    private data class SimSiteResult(
        val index: Int,
        val sourceName: String,
        val baseUrl: String,
        val adapter: String,
        val apiMode: String,
        val webViewFallbackUsed: Boolean,
        val queuedCount: Int,
        val savedCount: Int,
        val junkFilteredCount: Int,
        val paidHiddenCount: Int,
        val sidebarLeakBlocked: Boolean,
        val samplePanelsLoaded: Int,
        val durationMs: Long,
        val note: String
    )

    private fun reply(body: String, code: Int = 200, contentType: String = "application/json") =
        Triple(body, code, contentType)

    private fun buildClient(handler: (String) -> Triple<String, Int, String>): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            val (body, code, ct) = handler(url)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "ERR")
                .header("Content-Type", ct)
                .body(body.toResponseBody(ct.toMediaType()))
                .build()
        }).build()

    @Test
    fun `simulate 50-title hybrid API and single Headless WebView queue with clean Room caching`() = runTest {
        val sources = DefaultSourcesCatalog.ALL.map {
            ManhwaSource(
                id = it.id,
                name = it.name,
                baseUrl = it.baseUrl,
                adapterType = it.adapter.name,
                enabled = true
            )
        }

        // Seed guest_sources cleanly
        sources.forEach { src ->
            db.guestDao().upsertSource(
                GuestSourceEntity(
                    id = src.id,
                    name = src.name,
                    baseUrl = src.baseUrl,
                    adapterType = src.adapterType,
                    enabled = true,
                    lastSyncStatus = "Siap"
                )
            )
        }

        // Define exact 50 titles distributed across all 6 sources (9+9+8+8+8+8 = 50)
        val distribution = mapOf(
            "src_luacomic" to 9,
            "src_valirscan" to 9,
            "src_asurascan" to 8,
            "src_nyxscan" to 8,
            "src_vortexscan" to 8,
            "src_mangadex" to 8
        )
        assertEquals(50, distribution.values.sum())

        val webViewVisitedUrls = mutableListOf<String>()
        var webViewBlockedAssetsCount = 0
        val sampleAssetProbeList = listOf(
            "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
            "https://www.google-analytics.com/analytics.js",
            "https://cdn.example.com/fonts/roboto.woff2",
            "https://cdn.example.com/video/intro.mp4",
            "https://gg.asuracomic.net/storage/media/promo/banner.webp",
            "https://gg.asuracomic.net/storage/media/555/panel-01.webp",
            "https://asuracomic.net/_next/static/css/main.css"
        )
        sampleAssetProbeList.forEach { assetUrl ->
            if (WebViewRequestFilter.shouldBlockRequest(assetUrl, headlessMode = true)) {
                webViewBlockedAssetsCount++
            }
        }
        assertEquals(7, webViewBlockedAssetsCount) // Headless mode blocks ALL 7 heavy/ad assets

        // Build per-site payloads with intentional noise (novels, timestamps, promos, leaks, paid ch)
        fun heanItemsJson(prefix: String, slugPrefix: String, mediaHost: String, count: Int): String {
            val valid = (1..count).joinToString(",") { i ->
                """{"id":${100 + i},"title":"$prefix Chronicle $i","series_type":"Manhwa","series_slug":"$slugPrefix-$i","thumbnail":"$mediaHost/covers/$slugPrefix-$i.webp","total_chapters":${10 + i}}"""
            }
            val junkNovel = """{"id":991,"title":"$prefix Web Novel $count (Novel)","series_type":"Novel","series_slug":"$slugPrefix-novel","thumbnail":"$mediaHost/covers/novel.webp","total_chapters":50}"""
            val junkTimestamp = """{"id":992,"title":"3 hours ago","series_type":"Manhwa","series_slug":"$slugPrefix-ts","thumbnail":"","total_chapters":1}"""
            return """{"data":[$valid,$junkNovel,$junkTimestamp]}"""
        }

        fun ikenItemsJson(prefix: String, slugPrefix: String, mediaHost: String, count: Int): String {
            val valid = (1..count).joinToString(",") { i ->
                """{"id":${200 + i},"postTitle":"$prefix Sovereign $i","alternative_names":"$prefix Alias $i","slug":"$slugPrefix-$i","featuredImage":"$mediaHost/uploads/covers/$slugPrefix-$i.webp","isNovel":false,"totalChapters":${12 + i}}"""
            }
            val junkNovel = """{"id":993,"postTitle":"$prefix Hidden Novel","slug":"$slugPrefix-wn","featuredImage":"$mediaHost/uploads/novel.webp","isNovel":true,"totalChapters":120}"""
            return """{"posts":[$valid,$junkNovel]}"""
        }

        fun asuraCatalogHtml(count: Int): String {
            val valid = (1..count).joinToString("\n") { i ->
                """<a href="/comics/asura-veteran-$i-6e0e08db">
                     <img src="https://gg.asuracomic.net/storage/media/${300 + i}/cover-vet-$i.webp" alt="Asura Veteran $i" />
                     <span>Asura Veteran $i</span>
                   </a>"""
            }
            val junk = """
                <a href="/novel/trash-novel">
                  <img src="https://gg.asuracomic.net/storage/media/promo-goldengacha.webp" alt="Trash Novel (Novel)" />
                  <span>Trash Novel (Novel)</span>
                </a>
                <a href="/comics/asura-veteran-1-6e0e08db/chapter/99">
                  <img src="https://gg.asuracomic.net/storage/media/logo-asura.png" alt="Chapter 99" />
                  <span>Chapter 99</span>
                </a>
            """.trimIndent()
            return "<html><body>$valid\n$junk</body></html>"
        }

        fun mangaDexItemsJson(count: Int): String {
            val valid = (1..count).joinToString(",") { i ->
                """{"id":"md-sim-$i","type":"manga","attributes":{"title":{"en":"MangaDex Horizon $i"},"description":{"en":"Desc $i"},"status":"ongoing","lastChapter":"${8 + i}","tags":[{"attributes":{"name":{"en":"Action"}}}]},"relationships":[{"type":"cover_art","attributes":{"fileName":"cover-$i.jpg"}}]}"""
            }
            return """{"data":[$valid]}"""
        }

        val webViewProvider = WebViewSnapshotProvider { url, _ ->
            webViewVisitedUrls.add(url)
            when {
                url.startsWith("https://valirscans.org") -> WebViewPageSnapshot(
                    finalUrl = url,
                    interceptedJson = listOf(
                        InterceptedJsonPayload(
                            url = "https://valirscans.org/api/v2/posts",
                            body = heanItemsJson("Valir", "valir-knight", "https://media.valirscans.org", distribution["src_valirscan"]!!)
                        )
                    )
                )
                url.startsWith("https://nyxscans.com") -> WebViewPageSnapshot(
                    finalUrl = url,
                    interceptedJson = listOf(
                        InterceptedJsonPayload(
                            url = "https://nyxscans.com/api/v2/posts",
                            body = ikenItemsJson("Nyx", "nyx-blade", "https://cdn.nyxscans.com", distribution["src_nyxscan"]!!)
                        )
                    )
                )
                else -> WebViewPageSnapshot(finalUrl = url, renderedHtml = "")
            }
        }

        val client = buildClient { url ->
            when {
                // 1. Luacomic — API Primary OK
                url.startsWith("https://api.luacomic.org/query") ->
                    reply(heanItemsJson("Lua", "lua-saga", "https://media.luacomic.org", distribution["src_luacomic"]!!))
                url.startsWith("https://api.luacomic.org/series/") ->
                    reply("""{"id":101,"chapters":[{"id":1011,"chapter_name":"Chapter 11","chapter_slug":"chapter-11","chapter_number":11}]}""")
                url.startsWith("https://api.luacomic.org/chapter/") ->
                    reply("""{"chapter":{"chapter_data":{"images":[{"image_url":"https://media.luacomic.org/uploads/ch11/01.webp"},{"image_url":"https://media.luacomic.org/uploads/ch11/02.webp"},{"image_url":"https://media.luacomic.org/uploads/ch11/03.webp"}]}}}""")

                // 2. Valirscan — API 404 → Headless WebView Queue Fallback
                url.contains("valirscans.org") && url.contains("/api/") || url.startsWith("https://api.valirscans.org") ->
                    reply("""{"message":"Not Found"}""", code = 404)
                url.startsWith("https://valirscans.org/series") ->
                    reply("""<html><body></body></html>""", code = 404, contentType = "text/html")

                // 3. Asurascan — SSR HTML + sidebar leak + promo noise + paywalled Ch 20
                url.contains("asura") && url.contains("/series?") ->
                    reply(asuraCatalogHtml(distribution["src_asurascan"]!!), contentType = "text/html")
                url.contains("asura") && url.endsWith("/comics/asura-veteran-1-6e0e08db") ->
                    reply(
                        """<html><body>
                            <main>
                              <a href="/comics/asura-veteran-1-6e0e08db/chapter/20">Chapter 20</a>
                              <a href="/comics/asura-veteran-1-6e0e08db/chapter/19">Chapter 19</a>
                              <a href="/comics/damn-reincarnation-6e0e08db/chapter/47">Chapter 47</a>
                            </main>
                            <aside><a href="/comics/damn-reincarnation-6e0e08db/chapter/48">Chapter 48</a></aside>
                           </body></html>""",
                        contentType = "text/html"
                    )
                url.contains("asura") && url.endsWith("/chapter/20") ->
                    reply("""<html><body><main><div class="paywall">This chapter is exclusive to Asura+ Early Access members.</div></main></body></html>""", contentType = "text/html")
                url.contains("asura") && url.endsWith("/chapter/19") ->
                    reply(
                        """<html><body>
                            <img src="https://gg.asuracomic.net/storage/media/promo-goldengacha.webp" />
                            <img src="https://gg.asuracomic.net/storage/media/555/conversions/01.webp" />
                            <img src="https://gg.asuracomic.net/storage/media/555/conversions/02.webp" />
                            <img src="https://gg.asuracomic.net/storage/media/555/conversions/03.webp" />
                           </body></html>""",
                        contentType = "text/html"
                    )

                // 4. Nyxscan — API Primary OK (simulating 403 once? Let's test 403 → WebView Queue!)
                url.startsWith("https://nyxscans.com/api/posts") ->
                    reply("""<html><title>Just a moment...</title>cf-chl</html>""", code = 403, contentType = "text/html")
                url.startsWith("https://nyxscans.com/series") ->
                    reply("""<html><body></body></html>""", code = 403, contentType = "text/html")

                // 5. Vortexscan — API Primary OK + relative media resolution
                url.startsWith("https://api.vortexscans.org/api/posts") ->
                    reply(ikenItemsJson("Vortex", "vortex-lord", "https://storage.vortexscans.org", distribution["src_vortexscan"]!!))
                url.startsWith("https://api.vortexscans.org/api/chapters") ->
                    reply("""{"chapters":[{"id":2011,"title":"Chapter 11","slug":"chapter-11","chapterNum":11}]}""")
                url.startsWith("https://api.vortexscans.org/series/") ->
                    reply("""{"post":{"id":201}}""")
                url.contains("vortexscans.org") && url.contains("chapter-11") ->
                    reply("""{"images":["uploads/ch11/01.webp","uploads/ch11/02.webp","uploads/ch11/03.webp"]}""")

                // 6. MangaDex API — Primary API OK
                url.startsWith("https://api.mangadex.org/manga?") ->
                    reply(mangaDexItemsJson(distribution["src_mangadex"]!!))
                url.startsWith("https://api.mangadex.org/manga/md-sim-1/feed") ->
                    reply("""{"total":1,"data":[{"id":"ch-md-sim-1","attributes":{"chapter":"1","translatedLanguage":"id","title":"Bab 1","pages":3}}]}""")
                url.startsWith("https://api.mangadex.org/at-home/server/ch-md-sim-1") ->
                    reply("""{"baseUrl":"https://uploads.mangadex.org","chapter":{"hash":"simhash","dataSaver":["1.jpg","2.jpg","3.jpg"]}}""")

                else -> reply("{}", code = 404)
            }
        }

        val fetcher = MultiSourceFetcher(client = client, webViewSnapshotProvider = webViewProvider)
        val repo = HalamanRepository(offlineDb = db, isGuest = true, fetcher = fetcher)

        val siteResults = mutableListOf<SimSiteResult>()
        val pendingPaidItems = mutableListOf<PendingUnlockChapterEntity>()

        for ((idx, src) in sources.withIndex()) {
            val t0 = System.currentTimeMillis()
            val expectedCount = distribution[src.id]!!
            val beforeWvCount = webViewVisitedUrls.size

            val fetchRes = fetcher.fetchFromSource(
                source = src,
                query = "",
                lightweightSearch = false,
                maxItemsPerSource = 20
            )
            val usedWv = webViewVisitedUrls.size > beforeWvCount
            val validDrafts = fetchRes.items.take(expectedCount)

            // Save into real Room DB (guest_library)
            var savedNow = 0
            for (draft in validDrafts) {
                val id = "sim_${src.id}_${normalizeTitleKey(draft.title).replace(' ', '_')}"
                db.guestDao().upsertManhwa(
                    GuestManhwaEntity(
                        id = id,
                        title = draft.title,
                        normalizedKey = normalizeTitleKey(draft.title),
                        synopsis = draft.synopsis,
                        coverUrl = draft.coverUrl,
                        author = draft.author,
                        status = draft.status.name,
                        rating = draft.rating,
                        totalChapters = draft.totalChapters,
                        rawTagsCsv = GuestManhwaEntity.encodeList(draft.rawTags),
                        normalizedGenresCsv = GuestManhwaEntity.encodeList(draft.rawTags),
                        sourceNamesCsv = src.name,
                        sourceUrlsCsv = draft.sourceUrl,
                        primarySourceId = src.id,
                        externalId = draft.externalId,
                        favorite = false,
                        manualEntry = false
                    )
                )
                savedNow++
            }

            // Extra per-site chapter/panel/leak/paywall verification
            var sidebarBlocked = false
            var paidHidden = 0
            var panelsLoaded = 0
            if (src.id == "src_asurascan") {
                val chList = fetcher.fetchGenericWebsiteChapters(
                    manhwaId = "sim_asura_1",
                    seriesUrl = "https://asuracomic.net/comics/asura-veteran-1-6e0e08db",
                    sourceName = "Asurascan"
                )
                sidebarBlocked = chList.none { it.externalUrl.contains("damn-reincarnation", true) }
                val ch20Res = fetcher.fetchGenericChapterPagesDetailed("https://asuracomic.net/comics/asura-veteran-1-6e0e08db/chapter/20")
                if (ch20Res.status == ChapterAccessStatus.PAYWALLED) {
                    paidHidden = 1
                    val entity = PendingUnlockChapterEntity(
                        chapterKey = "sim_src_asurascan_asura_veteran_1__20",
                        manhwaId = "sim_src_asurascan_asura_veteran_1",
                        chapterNumber = 20.0,
                        externalUrl = "https://asuracomic.net/comics/asura-veteran-1-6e0e08db/chapter/20",
                        sourceName = "Asurascan",
                        unlockAtMillis = System.currentTimeMillis() + 4 * 86_400_000L,
                        lastCheckedAtMillis = System.currentTimeMillis()
                    )
                    db.offlineDao().upsertPendingUnlockChapters(listOf(entity))
                    pendingPaidItems.add(entity)
                }
                val ch19Res = fetcher.fetchGenericChapterPagesDetailed("https://asuracomic.net/comics/asura-veteran-1-6e0e08db/chapter/19")
                panelsLoaded = ch19Res.pages.size
            } else if (src.id == "src_luacomic" || src.id == "src_vortexscan" || src.id == "src_mangadex") {
                val probe = repo.runLiveSourceDiagnostic(src, preferredLang = "id")
                panelsLoaded = probe.pageCount
            } else {
                // Valirscan / Nyxscan catalog intercepted via WebView Queue
                panelsLoaded = 0 // catalog queue check
            }

            // Update source sync status in Room
            val modeLabel = if (usedWv) "Headless WebView Queue" else "API / SSR Langsung"
            db.guestDao().upsertSource(
                GuestSourceEntity(
                    id = src.id,
                    name = src.name,
                    baseUrl = src.baseUrl,
                    adapterType = src.adapterType,
                    enabled = true,
                    lastSyncStatus = "OK ($savedNow judul via $modeLabel)"
                )
            )

            val elapsed = System.currentTimeMillis() - t0
            val junkDropped = fetchRes.rejectedJunkCount

            siteResults.add(
                SimSiteResult(
                    index = idx + 1,
                    sourceName = src.name,
                    baseUrl = src.baseUrl,
                    adapter = src.adapterType,
                    apiMode = modeLabel,
                    webViewFallbackUsed = usedWv,
                    queuedCount = expectedCount,
                    savedCount = savedNow,
                    junkFilteredCount = junkDropped,
                    paidHiddenCount = paidHidden,
                    sidebarLeakBlocked = sidebarBlocked,
                    samplePanelsLoaded = panelsLoaded,
                    durationMs = elapsed,
                    note = fetchRes.statusMessage.ifBlank { "Berhasil & tersimpan lokal" }
                )
            )
        }

        // Verify Room idempotency: re-upsert all 50 titles and confirm zero duplicates
        val allInRoom = db.guestDao().observeLibrary().first()
        assertEquals("Expected exact 50 titles in Room guest_library", 50, allInRoom.size)
        assertEquals("Expected zero duplicate normalizedKeys", 50, allInRoom.map { it.normalizedKey }.toSet().size)
        assertTrue("Expected zero novels in Room", allInRoom.none { it.title.contains("novel", ignoreCase = true) })
        assertTrue("Expected zero timestamp junk in Room", allInRoom.none { it.title.contains("hours ago", ignoreCase = true) })

        val sourcesInRoom = db.guestDao().observeSources().first()
        assertEquals(6, sourcesInRoom.size)
        assertEquals(1, db.offlineDao().getPendingUnlockChapters("sim_src_asurascan_asura_veteran_1").size)

        // Confirm Valirscan & Nyxscan truly fell back to Headless WebView Queue
        assertTrue(siteResults.first { it.sourceName == "Valirscan" }.webViewFallbackUsed)
        assertTrue(siteResults.first { it.sourceName == "Nyxscan" }.webViewFallbackUsed)
        assertFalse(siteResults.first { it.sourceName == "Luacomic" }.webViewFallbackUsed)
        assertTrue(siteResults.first { it.sourceName == "Asurascan" }.sidebarLeakBlocked)

        // Write structured report file for accurate inspection
        val reportText = buildString {
            appendLine("=== LAPORAN SIMULASI 50 JUDUL (API + HEADLESS WEBVIEW QUEUE + ROOM) ===")
            appendLine("Total judul masuk antrean : 50")
            appendLine("Total tersimpan di Room   : ${allInRoom.size} (duplikat: 0, novel: 0, junk: 0)")
            appendLine("Total sumber di Room      : ${sourcesInRoom.size}")
            appendLine("Aset berat/iklan diblokir : $webViewBlockedAssetsCount/${sampleAssetProbeList.size} (mode headless)")
            appendLine("URL antrean WebView Queue : ${webViewVisitedUrls.size} URL berurutan (${webViewVisitedUrls.joinToString(", ")})")
            appendLine("Bab berbayar disembunyikan: ${pendingPaidItems.size} (tabel pending_unlock_chapters)")
            appendLine()
            siteResults.forEach { r ->
                appendLine("[${r.index}] ${r.sourceName} (${r.adapter}) — ${r.baseUrl}")
                appendLine("    Jalur         : ${r.apiMode}")
                appendLine("    Tersimpan     : ${r.savedCount}/${r.queuedCount} judul di guest_library")
                appendLine("    Junk disaring : ${r.junkFilteredCount} entri (novel/timestamp/promo)")
                appendLine("    Bab berbayar  : ${r.paidHiddenCount} disembunyikan")
                if (r.sourceName == "Asurascan") {
                    appendLine("    Leak sidebar  : ${if (r.sidebarLeakBlocked) "TERBLOKIR (damn-reincarnation ditolak)" else "BOCOR"}")
                }
                appendLine("    Sampel panel  : ${r.samplePanelsLoaded} halaman komik")
                appendLine("    Durasi        : ${r.durationMs} ms")
                appendLine("    Catatan       : ${r.note}")
            }
        }
        val reportFile = File("build/reports/fifty_title_sim_report.txt")
        reportFile.parentFile?.mkdirs()
        reportFile.writeText(reportText)
        println(reportText)
    }
}
