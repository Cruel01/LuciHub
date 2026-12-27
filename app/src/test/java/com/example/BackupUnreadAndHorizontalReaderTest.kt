package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.example.core.AppStrings
import com.example.core.FirebaseInitStatus
import com.example.core.FirebaseState
import com.example.core.LocalAppStrings
import com.example.data.backup.BACKUP_SCHEMA_VERSION
import com.example.data.backup.LocalBackupManager
import com.example.data.backup.LocalBackupSnapshot
import com.example.data.backup.MAX_BACKUP_BYTES
import com.example.data.model.BookmarkEntry
import com.example.data.model.BookmarkType
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderReadingMode
import com.example.data.model.ReadingProgress
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.computeUnreadChaptersCount
import com.example.data.model.extractChapterNumber
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.ReaderSettingsSheet
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import com.example.viewmodel.ReaderSessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class BackupUnreadAndHorizontalReaderTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun computeUnreadChaptersCount_handlesAllCasesAccurately() {
        assertEquals(42.0, extractChapterNumber("Chapter 42") ?: 0.0, 0.001)
        assertEquals(12.5, extractChapterNumber("Bab 12.5") ?: 0.0, 0.001)
        assertEquals(108.0, extractChapterNumber("Ch. 108 - Finale") ?: 0.0, 0.001)

        val item = ManhwaItem(
            id = "m1",
            title = "Chronicles",
            totalChapters = 50L,
            latestChapterLabel = "Chapter 54",
            recentChaptersSummary = "Chapter 54::1000||Chapter 53::900"
        )

        // No reading progress yet -> 0
        assertEquals(0, computeUnreadChaptersCount(item, null))

        // Caught up -> 0
        val caughtUp = ReadingProgress(manhwaId = "m1", chapterNumber = 54.0)
        assertEquals(0, computeUnreadChaptersCount(item, caughtUp))

        // Behind by 4 (uses latestChapterLabel 54 > totalChapters 50)
        val behind = ReadingProgress(manhwaId = "m1", chapterNumber = 50.0)
        assertEquals(4, computeUnreadChaptersCount(item, behind))
    }

    @Test
    fun localBackupManager_roundTripAndValidation() {
        val snapshot = LocalBackupSnapshot(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            exportedAtMillis = 123456789L,
            preferences = ReaderPreferences(
                appLanguage = "en",
                readerFontSizeSp = 20f,
                readingMode = ReaderReadingMode.HORIZONTAL_PAGED,
                continuousReading = true
            ),
            library = listOf(
                ManhwaItem(
                    id = "mh_1",
                    title = "Solo Reader",
                    favorite = true,
                    totalChapters = 120L,
                    readingStatus = ReadingShelfStatus.READING.name,
                    sourceNames = listOf("Luacomic"),
                    normalizedGenres = listOf("Action")
                )
            ),
            progress = listOf(
                ReadingProgress(
                    manhwaId = "mh_1",
                    manhwaTitle = "Solo Reader",
                    chapterId = "ch_45",
                    chapterNumber = 45.0,
                    lastPageIndex = 3,
                    totalPages = 10,
                    readingSeconds = 400L
                )
            ),
            bookmarks = listOf(
                BookmarkEntry(
                    id = "bm_1",
                    manhwaId = "mh_1",
                    manhwaTitle = "Solo Reader",
                    bookmarkType = BookmarkType.PAGE.name,
                    chapterId = "ch_45",
                    chapterNumber = 45.0,
                    pageNumber = 4L,
                    note = "Favorite scene"
                )
            )
        )

        val encoded = LocalBackupManager.encodeBackupJson(snapshot)
        val decoded = LocalBackupManager.decodeBackupJson(encoded).getOrThrow()

        assertEquals(ReaderReadingMode.HORIZONTAL_PAGED, decoded.preferences?.readingMode)
        assertEquals("en", decoded.preferences?.appLanguage)
        assertEquals(1, decoded.library.size)
        assertEquals("Solo Reader", decoded.library.first().title)
        assertEquals(ReadingShelfStatus.READING, decoded.library.first().readingShelfStatus())
        assertEquals(1, decoded.progress.size)
        assertEquals(45.0, decoded.progress.first().chapterNumber, 0.001)
        assertEquals(1, decoded.bookmarks.size)
        assertEquals("Favorite scene", decoded.bookmarks.first().note)

        // Reject blank, unsupported schema version, and oversized JSON
        assertTrue(LocalBackupManager.decodeBackupJson("   ").isFailure)
        assertTrue(LocalBackupManager.decodeBackupJson("""{"schemaVersion":99}""").isFailure)
        val huge = "x".repeat(MAX_BACKUP_BYTES + 10)
        assertTrue(LocalBackupManager.decodeBackupJson(huge).isFailure)
    }

    @Test
    fun readerSettingsSheet_switchesToHorizontalMode() {
        var selectedMode = ReaderReadingMode.VERTICAL_SCROLL
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                ReaderSettingsSheet(
                    prefs = ReaderPreferences(readingMode = selectedMode),
                    isAutoScrolling = false,
                    hasExternalUrl = true,
                    useWebViewMode = false,
                    onToggleContinuousReading = {},
                    onToggleAutoScroll = {},
                    onAutoScrollSpeedChange = {},
                    onProgressLineChange = {},
                    onReadingModeChange = { selectedMode = it },
                    onToggleWebViewMode = {},
                    onReset = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithTag("reader_mode_horizontal_paged").performClick()
        assertEquals(ReaderReadingMode.HORIZONTAL_PAGED, selectedMode)
    }

    @Test
    fun readerScreen_horizontalMode_rendersPagerAndResetsOnSwitch() {
        val manhwa = ManhwaItem(id = "mh_h", title = "Horizontal Test", sourceNames = listOf("Luacomic"))
        val ch1 = ChapterSummary(id = "ch1", manhwaId = "mh_h", number = 1.0, title = "Chapter 1", sourceName = "Luacomic")
        val ch2 = ChapterSummary(id = "ch2", manhwaId = "mh_h", number = 2.0, title = "Chapter 2", sourceName = "Luacomic")
        var readerState by mutableStateOf(
            ReaderSessionState(
                manhwa = manhwa,
                chapters = listOf(ch2, ch1),
                activeChapter = ch1,
                pages = (1..4).map { ChapterPage(index = it - 1, textParagraph = "Ch1 Page $it") },
                currentPageIndex = 2,
                loading = false,
                chapterSwitchToken = 1L,
                shouldResumeScroll = true
            )
        )
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                    ReaderScreen(
                        readerState = readerState,
                        prefs = ReaderPreferences(readingMode = ReaderReadingMode.HORIZONTAL_PAGED),
                        onBack = {},
                        onPageChanged = { idx, offset ->
                            readerState = readerState.copy(currentPageIndex = idx, initialScrollOffset = offset)
                        },
                        onSwitchChapter = {},
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_horizontal_pager").assertIsDisplayed()
        composeRule.onNodeWithText("3/4").assertIsDisplayed()

        // Switch chapter -> resets cleanly to page 1/3
        readerState = readerState.copy(
            activeChapter = ch2,
            pages = (1..3).map { ChapterPage(index = it - 1, textParagraph = "Ch2 Page $it") },
            currentPageIndex = 0,
            initialScrollOffset = 0,
            chapterSwitchToken = 2L,
            shouldResumeScroll = false
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1/3").assertIsDisplayed()

        // Single-tap immediately toggles overlay controls
        composeRule.onNodeWithTag("reader_horizontal_pager").performTouchInput { click() }
        composeRule.mainClock.advanceTimeBy(180L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_back_button").assertIsDisplayed()
    }

    @Test
    fun libraryExplorerAndHome_showUnreadNewChapterBadge() {
        val item = ManhwaItem(
            id = "u1",
            title = "Tower Climber",
            favorite = true,
            totalChapters = 25L,
            sourceNames = listOf("Luacomic"),
            normalizedGenres = listOf("Action")
        )
        val prog = ReadingProgress(
            manhwaId = "u1",
            manhwaTitle = "Tower Climber",
            chapterId = "ch20",
            chapterNumber = 20.0,
            totalPages = 10,
            lastPageIndex = 2
        )
        val uiState = HalamanUiState(library = listOf(item), progressList = listOf(prog))

        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                    LibraryScreen(
                        state = uiState,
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
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_unread_badge_u1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("+5 baru", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun profileScreen_surfacesMissingFirebaseStatusAndBackupButtons() {
        var retried = false
        var exported = false
        var imported = false
        val missingState = FirebaseState(
            status = FirebaseInitStatus.MISSING_CONFIG,
            detail = "Resource hilang: google_app_id, project_id",
            missingKeys = listOf("google_app_id", "project_id")
        )
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                    ProfileScreen(
                        state = HalamanUiState(),
                        currentUid = "guest_local",
                        onOpenSettings = {},
                        isGuest = true,
                        firebaseState = missingState,
                        appVersionLabel = "v1.0.9 (9)",
                        onRetryFirebaseInit = { retried = true },
                        onExportBackup = { exported = true },
                        onImportBackup = { imported = true }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("profile_firebase_status_card").assertIsDisplayed()
        composeRule.onNodeWithText("v1.0.9 (9)").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_retry_firebase_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("profile_export_backup_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("profile_import_backup_button").performScrollTo().performClick()
        assertTrue(retried)
        assertTrue(exported)
        assertTrue(imported)
    }

    @Test
    fun homeAndExplorer_displayUnreadBadge() {
        val item = ManhwaItem(
            id = "u2",
            title = "Returner Mage",
            favorite = true,
            totalChapters = 30L,
            sourceNames = listOf("Luacomic"),
            normalizedGenres = listOf("Fantasy")
        )
        val prog = ReadingProgress(manhwaId = "u2", manhwaTitle = "Returner Mage", chapterNumber = 27.0)
        val uiState = HalamanUiState(library = listOf(item), progressList = listOf(prog))

        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                    ExplorerScreen(
                        state = uiState,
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
                        onToggleSourceEnabled = { _, _ -> }
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explorer_unread_badge_u2", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("+3 baru", useUnmergedTree = true).assertIsDisplayed()
    }
}
