package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.backup.BACKUP_SCHEMA_VERSION
import com.example.data.backup.LocalBackupManager
import com.example.data.backup.LocalBackupSnapshot
import com.example.data.model.BookmarkEntry
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReadingProgress
import com.example.data.model.TitleMatchHelper
import com.example.data.model.curatedBuiltInSources
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.ceil

/**
 * Combined White-Box, Black-Box, and JVM/Robolectric Performance test suite for LuciHub.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class WhiteBoxBlackBoxPerformanceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun formatBenchLine(label: String, nanosList: List<Long>, note: String): String {
        val sortedMs = nanosList.map { it / 1_000_000.0 }.sorted()
        val avg = sortedMs.average()
        val p50 = sortedMs[(sortedMs.size * 0.50).toInt().coerceIn(0, sortedMs.lastIndex)]
        val p95 = sortedMs[(ceil(sortedMs.size * 0.95).toInt() - 1).coerceIn(0, sortedMs.lastIndex)]
        return String.format(
            "[BENCH] %-30s | n=%2d | avg=%6.2f ms | p50=%6.2f ms | p95=%6.2f ms | %s",
            label, sortedMs.size, avg, p50, p95, note
        )
    }

    // -------------------------------------------------------------------------
    // WHITE-BOX TESTS (internal branches, boundary clamping, large-scale throughput)
    // -------------------------------------------------------------------------

    @Test
    fun `whitebox backup parser handles error branches and clamps out-of-range fields`() {
        assertTrue(LocalBackupManager.decodeBackupJson("   ").isFailure)
        assertTrue(LocalBackupManager.decodeBackupJson("""{"schemaVersion":99}""").isFailure)
        val oversized = "{\"schemaVersion\":1,\"pad\":\"${"a".repeat(5 * 1024 * 1024 + 32)}\"}"
        assertTrue(LocalBackupManager.decodeBackupJson(oversized).isFailure)

        val hostileJson = """
            {
              "schemaVersion": $BACKUP_SCHEMA_VERSION,
              "preferences": {
                "dayStartHour": 1,
                "nightStartHour": 99,
                "readerFontSizeSp": 72.0,
                "appLanguage": "fr",
                "chapterPageSize": 999,
                "autoScrollSpeedPxPerSec": 5000
              },
              "library": [
                {
                  "id": "mh_1",
                  "title": "Solo Blade",
                  "rating": 99.5,
                  "totalChapters": -40
                },
                {
                  "id": "",
                  "title": "Invalid Blank Id"
                }
              ],
              "progress": [
                {
                  "manhwaId": "mh_1",
                  "lastPageIndex": 999,
                  "totalPages": 10,
                  "percentComplete": 250.0
                }
              ]
            }
        """.trimIndent()

        val decoded = LocalBackupManager.decodeBackupJson(hostileJson).getOrThrow()
        val prefs = decoded.preferences!!
        assertEquals(4, prefs.dayStartHour)
        assertEquals(23, prefs.nightStartHour)
        assertEquals(28f, prefs.readerFontSizeSp)
        assertEquals("id", prefs.appLanguage)
        assertEquals(100, prefs.chapterPageSize)
        assertEquals(420, prefs.autoScrollSpeedPxPerSec)
        assertEquals(1, decoded.library.size)
        assertEquals(10.0, decoded.library.single().rating, 0.001)
        assertEquals(0L, decoded.library.single().totalChapters)
        assertEquals(9L, decoded.progress.single().lastPageIndex)
        assertEquals(100.0, decoded.progress.single().percentComplete, 0.001)
    }

    @Test
    fun `whitebox 500-title scoring and backup roundtrip performance benchmark`() {
        val sampleLibrary = (1..500).map { idx ->
            ManhwaItem(
                id = "mh_$idx",
                title = if (idx == 250) "Omniscient Reader's Viewpoint" else "Chronicles of Sword Hero Season $idx",
                normalizedKey = "chronicles_sword_$idx",
                synopsis = "Action fantasy regression story number $idx",
                coverUrl = "https://cdn.example.com/cover_$idx.webp",
                status = if (idx % 2 == 0) ManhwaStatus.ONGOING.name else ManhwaStatus.COMPLETED.name,
                rating = 7.5 + (idx % 25) * 0.1,
                totalChapters = (idx % 200 + 10).toLong(),
                rawTags = listOf("Action", "Fantasy"),
                normalizedGenres = listOf("Action", "Fantasy"),
                sourceNames = listOf("Luacomic"),
                sourceUrls = listOf("https://luacomic.org/series/hero-$idx"),
                altTitles = if (idx == 250) listOf("Jeonjijeok Dokja Sijeom") else emptyList()
            )
        }
        val snapshot = LocalBackupSnapshot(
            preferences = ReaderPreferences(),
            library = sampleLibrary,
            progress = sampleLibrary.take(100).map {
                ReadingProgress(
                    id = it.id,
                    manhwaId = it.id,
                    manhwaTitle = it.title,
                    chapterId = "ch_1",
                    chapterNumber = 1.0,
                    lastPageIndex = 5,
                    totalPages = 20
                )
            },
            bookmarks = listOf(
                BookmarkEntry(
                    id = "bm_1",
                    manhwaId = "mh_250",
                    manhwaTitle = "Omniscient Reader's Viewpoint",
                    chapterId = "ch_10",
                    chapterNumber = 10.0,
                    pageNumber = 3
                )
            )
        )

        val encodeTimes = ArrayList<Long>(15)
        val decodeTimes = ArrayList<Long>(15)
        val score500Times = ArrayList<Long>(30)

        // Warm up
        repeat(3) {
            val encoded = LocalBackupManager.encodeBackupJson(snapshot)
            LocalBackupManager.decodeBackupJson(encoded).getOrThrow()
            sampleLibrary.forEach { item ->
                TitleMatchHelper.scoreCandidate(
                    originalQuery = "Omniscient Reader",
                    expandedVariants = listOf("ORV", "Jeonjijeok Dokja"),
                    candidateTitle = item.title,
                    altTitles = item.altTitles,
                    rawTags = item.rawTags
                )
            }
        }

        repeat(15) {
            val t0 = System.nanoTime()
            val json = LocalBackupManager.encodeBackupJson(snapshot)
            encodeTimes.add(System.nanoTime() - t0)

            val t1 = System.nanoTime()
            val parsed = LocalBackupManager.decodeBackupJson(json).getOrThrow()
            decodeTimes.add(System.nanoTime() - t1)
            assertEquals(500, parsed.library.size)
            assertEquals(100, parsed.progress.size)
        }

        repeat(30) {
            val t0 = System.nanoTime()
            var exactHitCount = 0
            sampleLibrary.forEach { item ->
                val score = TitleMatchHelper.scoreCandidate(
                    originalQuery = "Omniscient Reader's Viewpoint",
                    expandedVariants = listOf("Jeonjijeok Dokja Sijeom"),
                    candidateTitle = item.title,
                    altTitles = item.altTitles,
                    rawTags = item.rawTags
                )
                if (score.kind == MatchKind.EXACT) exactHitCount++
            }
            score500Times.add(System.nanoTime() - t0)
            assertTrue(exactHitCount >= 1)
        }

        println("=== WHITE-BOX PERFORMANCE BENCHMARK (500 TITLES, JVM) ===")
        println(formatBenchLine("backup_encode_500_titles", encodeTimes, "JSON serialize 500 library + 100 progress"))
        println(formatBenchLine("backup_decode_500_titles", decodeTimes, "JSON parse + clamp 500 library + 100 progress"))
        println(formatBenchLine("title_match_score_500_items", score500Times, "Fuzzy + exact matching pass over 500 items"))

        assertTrue("500-title backup encode p95 should stay well under 500ms", encodeTimes.max() < 500_000_000L)
        assertTrue("500-title backup decode p95 should stay well under 500ms", decodeTimes.max() < 500_000_000L)
        assertTrue("500-title matching pass should stay under 250ms", score500Times.max() < 250_000_000L)
    }

    // -------------------------------------------------------------------------
    // BLACK-BOX TESTS (user-facing flow, touch targets, clean non-technical UI)
    // -------------------------------------------------------------------------

    @Test
    fun `blackbox home user flow renders cleanly in light mode without technical jargon`() {
        val sampleItems = (1..20).map { idx ->
            ManhwaItem(
                id = "m_$idx",
                title = "Petualangan Komik #$idx",
                status = ManhwaStatus.ONGOING.name,
                rating = 8.9,
                totalChapters = (20 + idx).toLong(),
                normalizedGenres = listOf(if (idx % 2 == 0) "Action" else "Fantasy"),
                sourceNames = listOf("Luacomic"),
                favorite = idx <= 3
            )
        }
        val state = HalamanUiState(
            library = sampleItems,
            sources = curatedBuiltInSources(emptyList())
        )

        val homeRenderNs = mutableListOf<Long>()
        val tHome0 = System.nanoTime()
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                        HomeScreen(
                            state = state,
                            isDarkNow = false,
                            onGenreClick = {},
                            onOpenDetail = {},
                            onResumeReading = {},
                            onToggleFavorite = {},
                            onSyncSources = {},
                            onGenerateAiRecommendations = {},
                            onOpenSettings = {},
                            onQuickThemeTap = {},
                            onToggleLanguage = {},
                            onOpenExplorer = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        homeRenderNs.add(System.nanoTime() - tHome0)

        composeTestRule.onNodeWithText("20 judul · Luacomic").assertIsDisplayed()
        composeTestRule.onNodeWithText("HTTP", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Batch Fetch", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Parser", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Fetch:", substring = true).assertDoesNotExist()

        println("=== BLACK-BOX HOME COMPOSE LATENCY (JVM/ROBOLECTRIC) ===")
        println(formatBenchLine("ui_home_first_compose_20", homeRenderNs, "Light mode HomeScreen + 20 titles"))
        assertFalse(homeRenderNs.isEmpty())
    }

    @Test
    fun `blackbox explorer and add-sources sheet render cleanly in dark mode with 48dp targets`() {
        val sampleItems = (1..20).map { idx ->
            ManhwaItem(
                id = "m_$idx",
                title = "Petualangan Komik #$idx",
                status = ManhwaStatus.ONGOING.name,
                rating = 8.9,
                totalChapters = (20 + idx).toLong(),
                normalizedGenres = listOf(if (idx % 2 == 0) "Action" else "Fantasy"),
                sourceNames = listOf("Luacomic"),
                favorite = idx <= 3
            )
        }
        val state = HalamanUiState(
            library = sampleItems,
            sources = curatedBuiltInSources(emptyList())
        )

        val explorerRenderNs = mutableListOf<Long>()
        var fetchRequested = false

        val tExp0 = System.nanoTime()
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                        ExplorerScreen(
                            state = state,
                            showSourcesSheet = true,
                            onOpenSourcesSheet = {},
                            onDismissSourcesSheet = {},
                            onSearchChange = {},
                            onToggleSourceFilter = {},
                            onToggleGenreFilter = {},
                            onClearFilters = {},
                            onSyncSelected = { _, _ -> },
                            onTriggerSmartSearch = {},
                            onSaveSmartCandidate = {},
                            onNormalizeGenresAi = {},
                            onOpenDuplicateReview = {},
                            onToggleLanguage = {},
                            onRestoreDefaultSources = {},
                            onOpenDetail = {},
                            onToggleFavorite = {},
                            onSaveManhwa = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                            onDeleteManhwa = {},
                            onToggleSourceEnabled = { _, _ -> },
                            onRequestFetchNewWithGenre = { fetchRequested = true }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        explorerRenderNs.add(System.nanoTime() - tExp0)

        composeTestRule.onNodeWithText("Tambah Bacaan & Sumber").assertIsDisplayed()
        composeTestRule.onNodeWithText("Pilih genre lalu ketuk Ambil Baru").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sources_fetch_new_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertTrue(fetchRequested)
        composeTestRule.onNodeWithTag("sources_import_url_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        composeTestRule.onNodeWithText("Batch Fetch", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Aktif Fetch", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Search Saja", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Hal.", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("https://luacomic.org", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Perbaiki 6 Sumber Default", substring = true).assertDoesNotExist()

        println("=== BLACK-BOX EXPLORER COMPOSE LATENCY (JVM/ROBOLECTRIC) ===")
        println(formatBenchLine("ui_explorer_sheet_compose", explorerRenderNs, "Dark mode Explorer + SourcesSheet"))
        assertFalse(explorerRenderNs.isEmpty())
    }
}
