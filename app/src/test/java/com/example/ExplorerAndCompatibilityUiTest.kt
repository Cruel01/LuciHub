package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.PendingFetchRequest
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.curatedBuiltInSources
import com.example.ui.components.FetchConfirmationDialog
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import com.example.viewmodel.ReaderSessionState
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Automated Compose UI, Compatibility, Accessibility & Regression tests on Robolectric (SDK 36):
 * - Smart Search variant chips, match badge pill, and italic alias rendering
 * - Compact phone (360x800), expanded tablet (1024x768), large font scale (1.5x), Dark/Light theme
 * - 6 built-in sources lock (Add & Delete hidden, ON/OFF toggle works)
 * - Minimum 48.dp touch target checks
 * - Local smart search matches saved altTitles instantaneously
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class ExplorerAndCompatibilityUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun renderExplorer(
        state: HalamanUiState,
        showSourcesSheet: Boolean = false,
        darkTheme: Boolean = false,
        fontScale: Float = 1.0f,
        widthDp: Int = 390,
        heightDp: Int = 844,
        onTriggerSmartSearch: (String) -> Unit = {},
        onSaveSmartCandidate: (SmartSearchCandidate) -> Unit = {},
        onSaveSmartCandidateAndOpen: (SmartSearchCandidate) -> Unit = onSaveSmartCandidate,
        onToggleSourceEnabled: (com.example.data.model.ManhwaSource, Boolean) -> Unit = { _, _ -> }
    ) {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalAppStrings provides AppStrings.forCode("id"),
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale)
            ) {
                HalamanTheme(darkTheme = darkTheme) {
                    Box(modifier = Modifier.size(width = widthDp.dp, height = heightDp.dp)) {
                        ExplorerScreen(
                            state = state,
                            showSourcesSheet = showSourcesSheet,
                            onOpenSourcesSheet = {},
                            onDismissSourcesSheet = {},
                            onSearchChange = {},
                            onToggleSourceFilter = {},
                            onToggleGenreFilter = {},
                            onClearFilters = {},
                            onSyncSelected = { _, _ -> },
                            onTriggerSmartSearch = onTriggerSmartSearch,
                            onSaveSmartCandidate = onSaveSmartCandidate,
                            onNormalizeGenresAi = {},
                            onOpenDuplicateReview = {},
                            onToggleLanguage = {},
                            onRestoreDefaultSources = {},
                            onOpenDetail = {},
                            onToggleFavorite = {},
                            onSaveManhwa = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                            onDeleteManhwa = {},
                            onToggleSourceEnabled = onToggleSourceEnabled,
                            onSaveSmartCandidateAndOpen = onSaveSmartCandidateAndOpen
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `smart search displays variant chips, alias badge, and saves selected candidate`() {
        val candidate = SmartSearchCandidate(
            candidateId = "src_valirscan_101",
            title = "Say Ah, The Golden Spoon Is Entering",
            normalizedKey = "say ah the golden spoon is entering",
            synopsis = "A prince story",
            coverUrl = "",
            author = "Author",
            status = ManhwaStatus.ONGOING,
            rating = 9.1,
            totalChapters = 52L,
            rawTags = listOf("Fantasy", "Comedy"),
            sourceId = "src_valirscan",
            sourceName = "Valirscan",
            sourceUrl = "https://valirscans.org/series/golden-spoon",
            externalId = "101",
            altTitles = listOf("Here Comes the Golden Spoon"),
            matchScore = 0.91,
            matchKind = MatchKind.ALIAS,
            matchLabel = "Alias · Here Comes the Golden Spoon"
        )
        val group = SmartSearchGroup(
            normalizedKey = candidate.normalizedKey,
            displayTitle = candidate.title,
            coverUrl = "",
            genres = listOf("Fantasy", "Comedy"),
            candidates = listOf(candidate),
            altTitles = candidate.altTitles,
            matchScore = candidate.matchScore,
            matchKind = candidate.matchKind,
            matchLabel = candidate.matchLabel
        )
        var savedOnly: SmartSearchCandidate? = null
        var savedAndOpened: SmartSearchCandidate? = null
        val uiState = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            searchQuery = "here come the golden spoon",
            smartSearchQuery = "here come the golden spoon",
            smartSearchHasSearched = true,
            smartSearchVariants = listOf("golden spoon", "Say Ah, The Golden Spoon Is Entering"),
            smartSearchResults = listOf(group)
        )

        renderExplorer(
            state = uiState,
            darkTheme = false,
            onSaveSmartCandidate = { savedOnly = it },
            onSaveSmartCandidateAndOpen = { savedAndOpened = it }
        )

        composeTestRule.onNodeWithText("golden spoon", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Alias · Here Comes the Golden Spoon", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        // Tapping source pill opens PREVIEW sheet first (must NOT save yet!)
        composeTestRule.onNodeWithTag("smart_pick_valirscan")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("Preview must open before saving", null, savedOnly)
        composeTestRule.onNodeWithText("A prince story").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_save_button")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(candidate.candidateId, savedOnly?.candidateId)

        composeTestRule.onNodeWithTag("preview_save_and_open_button")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(candidate.candidateId, savedAndOpened?.candidateId)
    }

    @Test
    fun `smart search displays direct category before related theme category in one list`() {
        val direct = SmartSearchGroup(
            normalizedKey = "reincarnated archmage",
            displayTitle = "Reincarnated Archmage",
            coverUrl = "",
            genres = listOf("Reincarnation"),
            candidates = listOf(
                SmartSearchCandidate(
                    candidateId = "c1",
                    title = "Reincarnated Archmage",
                    normalizedKey = "reincarnated archmage",
                    synopsis = "Reborn with memories.",
                    coverUrl = "",
                    author = "",
                    status = ManhwaStatus.ONGOING,
                    rating = 8.9,
                    totalChapters = 40,
                    rawTags = listOf("Reincarnation"),
                    sourceId = "src_luacomic",
                    sourceName = "Luacomic",
                    sourceUrl = "",
                    externalId = "1",
                    matchScore = 0.95,
                    matchKind = MatchKind.EXACT,
                    matchLabel = "Cocok Persis",
                    matchTier = MatchTier.DIRECT
                )
            ),
            matchScore = 0.95,
            matchKind = MatchKind.EXACT,
            matchLabel = "Cocok Persis",
            matchTier = MatchTier.DIRECT
        )
        val related = SmartSearchGroup(
            normalizedKey = "iron blooded hound",
            displayTitle = "Return of the Iron-Blooded Hound",
            coverUrl = "",
            genres = listOf("Regression"),
            candidates = listOf(
                SmartSearchCandidate(
                    candidateId = "c2",
                    title = "Return of the Iron-Blooded Hound",
                    normalizedKey = "iron blooded hound",
                    synopsis = "Sent back in time.",
                    coverUrl = "",
                    author = "",
                    status = ManhwaStatus.ONGOING,
                    rating = 9.0,
                    totalChapters = 70,
                    rawTags = listOf("Regression"),
                    sourceId = "src_asurascan",
                    sourceName = "Asurascan",
                    sourceUrl = "",
                    externalId = "2",
                    matchScore = 0.45,
                    matchKind = MatchKind.RELATED_THEME,
                    matchLabel = "Terkait Tema · Regression",
                    matchTier = MatchTier.RELATED,
                    relatedThemeLabel = "Regression"
                )
            ),
            matchScore = 0.45,
            matchKind = MatchKind.RELATED_THEME,
            matchLabel = "Terkait Tema · Regression",
            matchTier = MatchTier.RELATED,
            relatedThemeLabel = "Regression"
        )
        renderExplorer(
            state = HalamanUiState(
                sources = curatedBuiltInSources(emptyList()),
                searchQuery = "reincarnation",
                smartSearchQuery = "reincarnation",
                smartSearchHasSearched = true,
                smartSearchResults = listOf(direct, related)
            )
        )
        composeTestRule.onNodeWithTag("smart_section_direct").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("smart_section_related").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Terkait Tema · Regression", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `local smart search finds saved title via altTitles immediately`() {
        val saved = ManhwaItem(
            id = "mh_valir_101",
            title = "Say Ah, The Golden Spoon Is Entering",
            normalizedKey = "say ah the golden spoon is entering",
            altTitles = listOf("Here Comes the Golden Spoon"),
            sourceNames = listOf("Valirscan"),
            status = ManhwaStatus.ONGOING.name
        )
        val state = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            library = listOf(saved),
            searchQuery = "here come the golden spoon"
        )
        renderExplorer(state = state, darkTheme = true)
        composeTestRule.onNodeWithTag("explorer_row_mh_valir_101").assertIsDisplayed()
        composeTestRule.onNodeWithText("Say Ah, The Golden Spoon Is Entering").assertIsDisplayed()
    }

    @Test
    fun `compatibility check - compact phone with 1_5x font scale meets 48dp touch targets`() {
        val state = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            searchQuery = "golden spoon"
        )
        renderExplorer(state = state, widthDp = 360, heightDp = 800, fontScale = 1.5f, darkTheme = false)
        composeTestRule.onNodeWithTag("smart_search_global_button").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        composeTestRule.onNodeWithTag("explorer_top_sources_button").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("sync_sources_fab").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `compatibility check - expanded tablet dark mode renders cleanly`() {
        val state = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            searchQuery = "golden spoon"
        )
        renderExplorer(state = state, widthDp = 1024, heightDp = 768, fontScale = 1.0f, darkTheme = true)
        composeTestRule.onNodeWithTag("smart_search_global_button").assertIsDisplayed()
    }

    @Test
    fun `regression check - manage sources sheet shows 6 locked sources with toggle and no add button`() {
        var toggledId = ""
        val state = HalamanUiState(sources = curatedBuiltInSources(emptyList()))
        renderExplorer(
            state = state,
            showSourcesSheet = true,
            onToggleSourceEnabled = { src, _ -> toggledId = src.id }
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("source_switch_src_valirscan").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("src_valirscan", toggledId)
        composeTestRule.onNodeWithText("Luacomic", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Valirscan", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText("Tambah Sumber")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `detail screen hides ID EN Semua language filter chips`() {
        val item = ManhwaItem(id = "mh_1", title = "Test Series", sourceNames = listOf("MangaDex API"))
        val chs = listOf(
            ChapterSummary(id = "c1", manhwaId = "mh_1", number = 1.0, title = "Bab 1", sourceName = "MangaDex API", languageCode = "id"),
            ChapterSummary(id = "c2", manhwaId = "mh_1", number = 2.0, title = "Ch 2", sourceName = "MangaDex API", languageCode = "en")
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    DetailScreen(
                        manhwa = item,
                        chapters = chs,
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodes(hasText("ID (1)")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText("EN (1)")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText("Semua (2)")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText("ID")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText("EN")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `settings sheet hides scroll toggle and manual repo input, allows direct font number entry`() {
        var fontUpdated = 0f
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    SettingsBottomSheet(
                        prefs = ReaderPreferences(readerFontSizeSp = 17f),
                        onDismiss = {},
                        onThemeModeChange = {},
                        onScheduleHoursChange = { _, _ -> },
                        onFontSizeChange = { fontUpdated = it },
                        onSurfaceModeChange = {},
                        onHideControlsOnScrollChange = {},
                        onSignOut = {},
                        realtimeRepoSlug = "owner/lucihub",
                        lastUpdateCheckLabel = "14:30"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodes(hasText("Sembunyikan tombol saat scroll")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText("Repo GitHub (owner/repo)")).fetchSemanticsNodes().isEmpty())
        composeTestRule.onNodeWithTag("settings_font_size_input")
            .performScrollTo()
            .performTextClearance()
        composeTestRule.onNodeWithTag("settings_font_size_input").performTextInput("24")
        composeTestRule.waitForIdle()
        assertEquals(24f, fontUpdated, 0.01f)
    }

    @Test
    fun `explorer shows popular theme chips and recent search history when query is empty`() {
        var triggeredQuery = ""
        val state = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            searchQuery = "",
            preferences = ReaderPreferences(recentSearches = listOf("golden spoon", "murim login"))
        )
        renderExplorer(
            state = state,
            onTriggerSmartSearch = { triggeredQuery = it }
        )
        composeTestRule.onNodeWithTag("explorer_recent_golden_spoon").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("explorer_theme_reincarnation").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Reincarnation", triggeredQuery)
    }

    @Test
    fun `detail screen supports reading shelf selection and batch offline download`() {
        val item = ManhwaItem(id = "mh_1", title = "Test Series", sourceNames = listOf("Luacomic"))
        val chs = listOf(
            ChapterSummary(id = "c1", manhwaId = "mh_1", number = 1.0, title = "Bab 1", sourceName = "Luacomic", offlineSaved = false),
            ChapterSummary(id = "c2", manhwaId = "mh_1", number = 2.0, title = "Bab 2", sourceName = "Luacomic", offlineSaved = false)
        )
        var pickedShelf: ReadingShelfStatus? = null
        var batchChosenIds: List<String> = emptyList()
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    DetailScreen(
                        manhwa = item,
                        chapters = chs,
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {},
                        onDownloadChaptersBatch = { _, selected -> batchChosenIds = selected.map { it.id } },
                        onUpdateReadingStatus = { _, status -> pickedShelf = status }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_shelf_reading").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(ReadingShelfStatus.READING, pickedShelf)

        composeTestRule.onNodeWithTag("detail_batch_download_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_batch_select_page").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_batch_download_start").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf("c1", "c2"), batchChosenIds.sorted())
    }

    @Test
    fun `library screen filters shelved titles by reading status`() {
        val state = HalamanUiState(
            library = listOf(
                ManhwaItem(id = "a", title = "Alpha Reading", readingStatus = ReadingShelfStatus.READING.name),
                ManhwaItem(id = "b", title = "Beta Done", readingStatus = ReadingShelfStatus.COMPLETED.name)
            )
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    LibraryScreen(
                        state = state,
                        onOpenDetail = {},
                        onOpenReader = { _, _ -> },
                        onDeleteBookmark = {},
                        onDeleteOffline = {},
                        onSyncAll = {},
                        onToggleLanguage = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Alpha Reading").assertIsDisplayed()
        composeTestRule.onNodeWithText("Beta Done").assertIsDisplayed()
        composeTestRule.onNodeWithTag("library_shelf_completed").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodes(hasText("Alpha Reading")).fetchSemanticsNodes().isEmpty())
        composeTestRule.onNodeWithText("Beta Done").assertIsDisplayed()
    }

    @Test
    fun `reader shows low pages warning banner with browser action when chapter has only 2 panels`() {
        val manhwa = ManhwaItem(
            id = "mh_vil",
            title = "A Strange But Effective Villainess Life",
            sourceUrls = listOf("https://luacomic.org/series/villainess-life")
        )
        val ch = ChapterSummary(
            id = "c72",
            manhwaId = "mh_vil",
            number = 72.0,
            title = "Chapter 72",
            sourceName = "Luacomic",
            externalUrl = "https://luacomic.org/series/villainess-life/chapter-72"
        )
        val readerState = ReaderSessionState(
            manhwa = manhwa,
            chapters = listOf(ch),
            activeChapter = ch,
            pages = listOf(
                ChapterPage(0, imageUrl = "https://example.org/promo1.jpg"),
                ChapterPage(1, imageUrl = "https://example.org/promo2.jpg")
            ),
            loading = false
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    ReaderScreen(
                        readerState = readerState,
                        prefs = ReaderPreferences(),
                        appIsDark = false,
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onFontSizeDelta = {},
                        onCycleSurface = {},
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_low_pages_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_low_pages_browser_button")
            .assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_low_pages_retry_button")
            .assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
    }

    @Test
    fun `fetch confirmation dialog shows target, capacity, and Ya Tidak buttons with 48dp touch targets`() {
        var confirmed = false
        var dismissed = false
        val request = PendingFetchRequest(
            sourcesSummary = "Luacomic",
            sourceCount = 1,
            estimatedMaxItems = 150,
            wavePageLabel = "Hal. 2"
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    FetchConfirmationDialog(
                        request = request,
                        onConfirm = { confirmed = true },
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Konfirmasi Fetch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_confirm_yes_button")
            .assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
            .performClick()
        assertTrue(confirmed)

        composeTestRule.onNodeWithTag("fetch_confirm_no_button")
            .assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
            .performClick()
        assertTrue(dismissed)
    }

    @Test
    fun `explorer fetch FAB opens confirmation callback directly without source picker`() {
        var requested = false
        val state = HalamanUiState(sources = curatedBuiltInSources(emptyList()))
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    ExplorerScreen(
                        state = state,
                        showSourcesSheet = false,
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
                        onRequestFetchConfirmation = { requested = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sync_sources_fab").performClick()
        composeTestRule.waitForIdle()
        assertTrue(requested)
        assertTrue(composeTestRule.onAllNodes(hasText("Pilih Sumber & Genre")).fetchSemanticsNodes().isEmpty())
    }
}
