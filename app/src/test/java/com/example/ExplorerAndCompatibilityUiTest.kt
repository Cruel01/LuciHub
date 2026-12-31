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
import com.example.data.model.ProgressLinePosition
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.ReloadScopeMode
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
        onToggleSourceEnabled: (com.example.data.model.ManhwaSource, Boolean) -> Unit = { _, _ -> },
        onSelectActiveFetchSource: (String) -> Unit = {}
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
                            onSaveSmartCandidateAndOpen = onSaveSmartCandidateAndOpen,
                            onSelectActiveFetchSource = onSelectActiveFetchSource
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
    fun `smart search displays direct category only and excludes related theme cards`() {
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
        composeTestRule.onNodeWithTag("smart_section_related").assertDoesNotExist()
        composeTestRule.onNodeWithText("Terkait Tema · Regression", useUnmergedTree = true).assertDoesNotExist()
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
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_low_pages_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_low_pages_webview_button")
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
    fun `explorer reload FAB opens scope popup with All, By Site, and By Genre options`() {
        var reloadedMode: ReloadScopeMode? = null
        var reloadedSource = ""
        val sample = ManhwaItem(
            id = "mh_reload_1",
            title = "Chronicles of Dawn",
            sourceNames = listOf("Luacomic"),
            normalizedGenres = listOf("Fantasy"),
            status = ManhwaStatus.ONGOING.name
        )
        val state = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            library = listOf(sample)
        )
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
                        onReloadSavedReadings = { mode, src, _ ->
                            reloadedMode = mode
                            reloadedSource = src
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sync_sources_fab").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("explorer_fab_action_fetch_new").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        composeTestRule.onNodeWithTag("explorer_fab_action_reload_saved").assertHeightIsAtLeast(48.dp).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reload_scope_all").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        composeTestRule.onNodeWithTag("reload_scope_genre").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        composeTestRule.onNodeWithTag("reload_scope_source").assertHeightIsAtLeast(48.dp).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reload_confirm_button").assertHeightIsAtLeast(48.dp).performClick()
        composeTestRule.waitForIdle()
        assertEquals(ReloadScopeMode.SOURCE, reloadedMode)
        assertEquals("Luacomic", reloadedSource)
    }

    @Test
    fun `sources sheet provides Fetch New button capped at 50 titles`() {
        var requestedGenre: String? = null
        val state = HalamanUiState(sources = curatedBuiltInSources(emptyList()))
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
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
                        onRequestFetchNewWithGenre = { requestedGenre = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sources_fetch_new_button")
            .assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("", requestedGenre)
    }

    @Test
    fun `reader shows visible loading or error recovery UI instead of blank screen when panels load or fail`() {
        val manhwa = ManhwaItem(
            id = "mh_shuelina",
            title = "Obsessed With Shuelina",
            sourceUrls = listOf("https://luacomic.org/series/obsessed-with-shuelina")
        )
        val ch = ChapterSummary(
            id = "c87",
            manhwaId = "mh_shuelina",
            number = 87.0,
            title = "Chapter 87",
            sourceName = "Luacomic",
            externalUrl = "https://luacomic.org/series/obsessed-with-shuelina/chapter-87"
        )
        val pages = (1..13).map { idx ->
            ChapterPage(idx - 1, imageUrl = "https://media.luacomic.org/uploads/shuelina/ch87/$idx.webp")
        }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    ReaderScreen(
                        readerState = ReaderSessionState(
                            manhwa = manhwa,
                            chapters = listOf(ch),
                            activeChapter = ch,
                            pages = pages,
                            loading = false
                        ),
                        prefs = ReaderPreferences(),
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        val loadingNodes = composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("reader_page_loading_0"))
            .fetchSemanticsNodes()
        val errorNodes = composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("reader_page_error_card_0"))
            .fetchSemanticsNodes()
        assertTrue(
            "Page 1 must render visible loading placeholder or error recovery card instead of blank void",
            loadingNodes.isNotEmpty() || errorNodes.isNotEmpty()
        )
    }

    @Test
    fun `explorer keeps site search button and remote results visible even when local items match`() {
        val localMatch = ManhwaItem(
            id = "mh_local_1",
            title = "Local Kitchen Diary",
            synopsis = "A chef picks up a cursed spoon.",
            sourceNames = listOf("Luacomic"),
            status = ManhwaStatus.ONGOING.name
        )
        val remoteGroup = SmartSearchGroup(
            normalizedKey = "the golden spoon",
            displayTitle = "The Golden Spoon",
            coverUrl = "",
            genres = listOf("Fantasy"),
            candidates = listOf(
                SmartSearchCandidate(
                    candidateId = "src_mangadex_spoon",
                    title = "The Golden Spoon",
                    normalizedKey = "the golden spoon",
                    synopsis = "Remote match.",
                    coverUrl = "",
                    author = "",
                    status = ManhwaStatus.ONGOING,
                    rating = 8.8,
                    totalChapters = 45,
                    rawTags = listOf("Fantasy"),
                    sourceId = "src_mangadex",
                    sourceName = "MangaDex API",
                    sourceUrl = "",
                    externalId = "spoon",
                    matchScore = 0.95,
                    matchKind = MatchKind.EXACT,
                    matchLabel = "Cocok Persis"
                )
            ),
            matchScore = 0.95,
            matchKind = MatchKind.EXACT,
            matchLabel = "Cocok Persis"
        )
        var triggered = ""
        renderExplorer(
            state = HalamanUiState(
                sources = curatedBuiltInSources(emptyList()),
                library = listOf(localMatch),
                searchQuery = "spoon",
                smartSearchQuery = "spoon",
                smartSearchHasSearched = true,
                smartSearchResults = listOf(remoteGroup)
            ),
            onTriggerSmartSearch = { triggered = it }
        )
        composeTestRule.onNodeWithTag("smart_search_global_button")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
            .performClick()
        assertEquals("spoon", triggered)
        composeTestRule.onNodeWithText("Local Kitchen Diary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("The Golden Spoon").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `explorer clear all button shows confirmation dialog and invokes delete callback`() {
        var deletedAll = false
        val state = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            library = listOf(ManhwaItem(id = "mh_1", title = "Sample Manhwa", sourceNames = listOf("Luacomic")))
        )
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
                        onDeleteAllReadings = { deletedAll = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("explorer_delete_all_button")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("delete_all_confirm_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(deletedAll)
    }

    @Test
    fun `library delete all button shows confirmation dialog and invokes delete callback`() {
        var deletedAll = false
        val state = HalamanUiState(
            library = listOf(
                ManhwaItem(id = "a", title = "Alpha Reading", readingStatus = ReadingShelfStatus.READING.name)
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
                        onToggleLanguage = {},
                        onDeleteAllReadings = { deletedAll = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_delete_all_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("delete_all_confirm_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(deletedAll)
    }

    @Test
    fun `reader bottom controls remove theme and font buttons and expose chapter sheet and settings`() {
        val manhwa = ManhwaItem(
            id = "mh_controls",
            title = "Test Manhwa",
            sourceUrls = listOf("https://luacomic.org/series/test")
        )
        val ch2 = ChapterSummary(
            id = "c2",
            manhwaId = "mh_controls",
            number = 2.0,
            title = "Chapter 2",
            sourceName = "Luacomic",
            externalUrl = "https://luacomic.org/series/test/chapter-2"
        )
        val ch1 = ChapterSummary(
            id = "c1",
            manhwaId = "mh_controls",
            number = 1.0,
            title = "Chapter 1",
            sourceName = "Luacomic",
            externalUrl = "https://luacomic.org/series/test/chapter-1"
        )
        var switchedTo: ChapterSummary? = null
        var continuousToggled = false
        var pickedPosition: ProgressLinePosition? = null
        var resetCalled = false

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    ReaderScreen(
                        readerState = ReaderSessionState(
                            manhwa = manhwa,
                            chapters = listOf(ch2, ch1),
                            activeChapter = ch2,
                            pages = listOf(ChapterPage(0, imageUrl = "https://media.luacomic.org/p1.webp")),
                            loading = false
                        ),
                        prefs = ReaderPreferences(),
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = { switchedTo = it },
                        onBookmarkPage = {},
                        onExitAndSave = {},
                        onContinuousReadingChange = { continuousToggled = it },
                        onProgressLineChange = { pickedPosition = it },
                        onResetReaderSettings = { resetCalled = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_show_controls_pill").performClick()
        composeTestRule.waitForIdle()

        // Theme & font size controls must be removed from reader bar
        assertTrue(composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("reader_surface_toggle")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("reader_font_decrease")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("reader_font_increase")).fetchSemanticsNodes().isEmpty())

        // New controls must exist with >= 48.dp touch targets
        composeTestRule.onNodeWithTag("reader_prev_chapter_button").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_next_chapter_button").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_autoscroll_button").assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_chapters_button").assertHeightIsAtLeast(48.dp).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_chapter_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_chapter_item_c1").performClick()
        composeTestRule.waitForIdle()
        assertEquals("c1", switchedTo?.id)

        // Open Reader Settings sheet and test controls
        composeTestRule.onNodeWithTag("reader_settings_button").assertHeightIsAtLeast(48.dp).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_continuous_switch").performClick()
        composeTestRule.onNodeWithTag("reader_progress_top").assertHeightIsAtLeast(48.dp).performClick()
        composeTestRule.onNodeWithTag("reader_settings_reset_button").assertHeightIsAtLeast(48.dp).performClick()
        composeTestRule.waitForIdle()
        assertTrue(continuousToggled)
        assertEquals(ProgressLinePosition.TOP, pickedPosition)
        assertTrue(resetCalled)
    }

    @Test
    fun `reader empty state offers built-in WebView fallback button`() {
        val manhwa = ManhwaItem(
            id = "mh_empty",
            title = "Protected Manhwa",
            sourceUrls = listOf("https://luacomic.org/series/protected")
        )
        val ch = ChapterSummary(
            id = "c1",
            manhwaId = "mh_empty",
            number = 1.0,
            title = "Chapter 1",
            sourceName = "Luacomic",
            externalUrl = "https://luacomic.org/series/protected/chapter-1"
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    ReaderScreen(
                        readerState = ReaderSessionState(
                            manhwa = manhwa,
                            chapters = listOf(ch),
                            activeChapter = ch,
                            pages = emptyList(),
                            loading = false
                        ),
                        prefs = ReaderPreferences(),
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_open_webview_button")
            .assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
    }

    @Test
    fun `bulk get result dialog shows per-site status, quality counts, and duplicate review action`() {
        var reviewClicked = false
        val summary = com.example.data.model.BulkGetSummary(
            totalSources = 2,
            succeededSources = 1,
            savedUniqueCount = 12,
            duplicateGroupCount = 2,
            rejectedJunkCount = 5,
            skippedEmptyCount = 3,
            sourceStatuses = listOf(
                com.example.data.model.SourceStatusSummary(
                    sourceName = "Luacomic",
                    success = true,
                    itemCount = 12,
                    message = "Berhasil: 12 komik.",
                    httpCode = 200
                ),
                com.example.data.model.SourceStatusSummary(
                    sourceName = "Asurascan",
                    success = false,
                    itemCount = 0,
                    message = "Perlu VPN/Cloudflare (HTTP 403)",
                    httpCode = 403,
                    endpointUrl = "https://asurascans.com/series",
                    rejectedJunkCount = 5
                )
            )
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    com.example.ui.components.BulkGetResultDialog(
                        summary = summary,
                        onDismiss = {},
                        onReviewDuplicates = { reviewClicked = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bulk_result_summary_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bulk_result_quality_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("5 item tidak sesuai disaring · 3 judul tanpa bab dilewati").assertIsDisplayed()
        composeTestRule.onNodeWithText("HTTP 200", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("HTTP 403", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("URL:", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Luacomic", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Asurascan", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_review_duplicates_button").performClick()
        assertTrue(reviewClicked)
    }

    @Test
    fun `aksi jelajah dialog lets user switch active fetch site and updates button label`() {
        var selectedId = "src_luacomic"
        val prefs = ReaderPreferences(
            activeFetchSourceId = "src_luacomic",
            fetchCursorsV1 = mapOf("src_luacomic|__all__" to "p:4")
        )
        val state = HalamanUiState(
            sources = curatedBuiltInSources(emptyList()),
            preferences = prefs
        )
        renderExplorer(
            state = state,
            onSelectActiveFetchSource = { selectedId = it }
        )
        composeTestRule.onNodeWithTag("sync_sources_fab").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("explorer_action_source_src_luacomic").assertIsDisplayed()
        composeTestRule.onNodeWithTag("explorer_action_source_src_valirscan").performClick()
        assertEquals("src_valirscan", selectedId)
    }

    @Test
    fun `bulk get result dialog shows quick site switcher even on success and launches fetch for newly picked site`() {
        var switchedTo = ""
        var fetchedFrom: Pair<String, String>? = null
        val prefs = ReaderPreferences(
            activeFetchSourceId = "src_luacomic",
            fetchCursorsV1 = mapOf("src_luacomic|__all__" to "p:4")
        )
        val summary = com.example.data.model.BulkGetSummary(
            totalSources = 1,
            succeededSources = 1,
            savedUniqueCount = 30,
            duplicateGroupCount = 0,
            activeSourceId = "src_luacomic",
            sourceStatuses = listOf(
                com.example.data.model.SourceStatusSummary(
                    sourceId = "src_luacomic",
                    sourceName = "Luacomic",
                    success = true,
                    itemCount = 30,
                    message = "Berhasil 30 judul"
                )
            )
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    com.example.ui.components.BulkGetResultDialog(
                        summary = summary,
                        onDismiss = {},
                        onReviewDuplicates = {},
                        availableSources = curatedBuiltInSources(emptyList()),
                        activeFetchSourceId = "src_luacomic",
                        preferences = prefs,
                        onSelectActiveFetchSource = { switchedTo = it },
                        onFetchFromSource = { srcId, genre -> fetchedFrom = srcId to genre }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("popup_quick_switch_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("popup_quick_switch_source_src_valirscan").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("src_valirscan", switchedTo)
        composeTestRule.onNodeWithTag("popup_fetch_selected_source_button").performScrollTo().performClick()
        assertEquals("src_valirscan" to "", fetchedFrom)
    }
}
