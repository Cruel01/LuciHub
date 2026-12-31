package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.example.core.AppStrings
import com.example.core.FirebaseInitStatus
import com.example.core.LocalAppStrings
import com.example.core.evaluateFirebaseState
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReadingProgress
import com.example.ui.components.ContinueReadingDeck
import com.example.ui.components.computeDeckCardTransform
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import com.example.viewmodel.ReaderSessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlin.math.abs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ReaderPolishAndDeckUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun evaluateFirebaseState_reportsExactMissingKeys() {
        val state = evaluateFirebaseState(
            configFlag = false,
            hasResources = false,
            missingKeys = listOf("google_app_id", "project_id"),
            ensureDefaultApp = { Result.success(Unit) }
        )
        assertEquals(FirebaseInitStatus.MISSING_CONFIG, state.status)
        assertEquals(listOf("google_app_id", "project_id"), state.missingKeys)
        assertTrue(state.detail.contains("google_app_id"))
        assertTrue(state.detail.contains("project_id"))
    }

    @Test
    fun continueReadingDeck_singleItem_rendersFullWidthCard() {
        var resumedId = ""
        val single = listOf(
            ReadingProgress(
                manhwaId = "m1",
                manhwaTitle = "Obsessed With Shuelina",
                chapterId = "ch93",
                chapterTitle = "Chapter 93",
                chapterNumber = 93.0,
                lastPageIndex = 0,
                totalPages = 12,
                percentComplete = 8.0,
                readingSeconds = 120L
            )
        )
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                ContinueReadingDeck(
                    progressList = single,
                    sourceNameFor = { "Luacomic" },
                    langCode = "id",
                    onResume = { resumedId = it.manhwaId }
                )
            }
        }
        composeRule.onNodeWithTag("continue_full_width_card").assertIsDisplayed()
        composeRule.onNodeWithTag("continue_resume_cta_m1").performClick()
        assertEquals("m1", resumedId)
    }

    @Test
    fun continueReadingDeck_multipleItems_rendersCenteredCarouselWithoutNextButton_andSwipesBidirectionally() {
        val items = listOf(
            ReadingProgress(manhwaId = "m1", manhwaTitle = "Series One", chapterTitle = "Chapter 10", lastPageIndex = 1, totalPages = 10),
            ReadingProgress(manhwaId = "m2", manhwaTitle = "Series Two", chapterTitle = "Chapter 22", lastPageIndex = 2, totalPages = 12),
            ReadingProgress(manhwaId = "m3", manhwaTitle = "Series Three", chapterTitle = "Chapter 5", lastPageIndex = 0, totalPages = 8)
        )
        var resumedId = ""
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                ContinueReadingDeck(
                    progressList = items,
                    sourceNameFor = { "Luacomic" },
                    langCode = "id",
                    onResume = { resumedId = it.manhwaId }
                )
            }
        }
        composeRule.onNodeWithTag("continue_stacked_deck").assertIsDisplayed()
        composeRule.onNodeWithTag("continue_pager").assertIsDisplayed()
        composeRule.onNodeWithTag("continue_deck_indicator_row").assertIsDisplayed()
        composeRule.onNodeWithTag("continue_deck_next_button").assertDoesNotExist()
        composeRule.onNodeWithText("1/3").assertIsDisplayed()

        // Tap active centered card to resume
        composeRule.onNodeWithTag("continue_card_m1").performClick()
        assertEquals("m1", resumedId)

        // Natural swipe left across centered card advances to 2/3
        composeRule.onNodeWithTag("continue_pager").performTouchInput {
            swipeLeft(startX = width * 0.82f, endX = width * 0.12f, durationMillis = 100L)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2/3").assertIsDisplayed()

        // Natural swipe right across centered card returns to 1/3
        composeRule.onNodeWithTag("continue_pager").performTouchInput {
            swipeRight(startX = width * 0.18f, endX = width * 0.88f, durationMillis = 100L)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1/3").assertIsDisplayed()
    }

    @Test
    fun computeDeckCardTransform_handlesTwoSidedStackPeeksAndVisibleCompensation() {
        val cardWidthDp = 335f
        val front = computeDeckCardTransform(delta = 0f, cardWidthDp = cardWidthDp, reduceMotion = false)
        assertEquals(0f, front.translationXDp, 0.01f)
        assertEquals(1f, front.scale, 0.001f)
        assertEquals(1f, front.alpha, 0.001f)
        assertEquals(0f, front.rotationZDeg, 0.001f)
        assertTrue(front.visible)

        // Position 1/3: upcoming cards peek cleanly to the right with compensated scale shrinkage
        val right1 = computeDeckCardTransform(delta = 1f, cardWidthDp = cardWidthDp, reduceMotion = false)
        val right2 = computeDeckCardTransform(delta = 2f, cardWidthDp = cardWidthDp, reduceMotion = false)
        assertTrue(right1.translationXDp > 0f)
        assertTrue(right2.translationXDp > right1.translationXDp)
        assertTrue(front.zIndex > right1.zIndex && right1.zIndex > right2.zIndex)
        assertTrue(front.scale > right1.scale && right1.scale > right2.scale)
        assertTrue(front.alpha > right1.alpha && right1.alpha > right2.alpha)

        val visiblePeek1 = right1.translationXDp - (cardWidthDp * (1f - right1.scale)) / 2f
        val visiblePeek2 = right2.translationXDp - (cardWidthDp * (1f - right2.scale)) / 2f
        assertTrue("Layer 1 peek ($visiblePeek1 dp) should visibly protrude", visiblePeek1 in 11f..16f)
        assertTrue("Layer 2 peek ($visiblePeek2 dp) should visibly protrude beyond layer 1", visiblePeek2 in 20f..28f)

        // Position 3/3: passed cards stack symmetrically to the left
        val left1 = computeDeckCardTransform(delta = -1f, cardWidthDp = cardWidthDp, reduceMotion = false)
        val left2 = computeDeckCardTransform(delta = -2f, cardWidthDp = cardWidthDp, reduceMotion = false)
        assertEquals(-right1.translationXDp, left1.translationXDp, 0.01f)
        assertEquals(-right2.translationXDp, left2.translationXDp, 0.01f)
        assertEquals(right1.scale, left1.scale, 0.001f)
        assertEquals(right1.alpha, left1.alpha, 0.001f)
        assertEquals(-right1.rotationZDeg, left1.rotationZDeg, 0.001f)

        // Position 2/3: mid-drag peel arc & tilt vs reduced motion
        val midMotion = computeDeckCardTransform(delta = 0.5f, cardWidthDp = cardWidthDp, reduceMotion = false)
        val midReduced = computeDeckCardTransform(delta = 0.5f, cardWidthDp = cardWidthDp, reduceMotion = true)
        assertTrue(abs(midMotion.rotationZDeg) > 1f)
        assertTrue(midMotion.translationXDp > midReduced.translationXDp)
        assertEquals(0f, midReduced.rotationZDeg, 0.001f)

        // Beyond layer 2: hidden for lightweight rendering
        val hidden = computeDeckCardTransform(delta = 2.5f, cardWidthDp = cardWidthDp, reduceMotion = false)
        assertFalse(hidden.visible)
        assertEquals(0f, hidden.alpha, 0.001f)
    }

    @Test
    fun reader_chapterSwitchResetsToFirstPage_andSingleTapTogglesControlsInstantly() {
        val manhwa = ManhwaItem(id = "m_read", title = "Test Manhwa", sourceNames = listOf("Luacomic"))
        val ch1 = ChapterSummary(id = "ch1", manhwaId = "m_read", number = 1.0, title = "Chapter 1", sourceName = "Luacomic")
        val ch30 = ChapterSummary(id = "ch30", manhwaId = "m_read", number = 30.0, title = "Chapter 30", sourceName = "Luacomic")
        val pagesCh1 = (1..8).map { ChapterPage(index = it - 1, textParagraph = "Ch1 Paragraph $it with text content") }
        val pagesCh30 = (1..8).map { ChapterPage(index = it - 1, textParagraph = "Ch30 Paragraph $it with text content") }

        var readerState by mutableStateOf(
            ReaderSessionState(
                manhwa = manhwa,
                chapters = listOf(ch30, ch1),
                activeChapter = ch1,
                pages = pagesCh1,
                currentPageIndex = 4,
                initialScrollOffset = 10,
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
                        prefs = ReaderPreferences(),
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

        // Switch from Ch 1 (mid-page) to Ch 30 -> must reset to page 1 (index 0)
        readerState = readerState.copy(
            activeChapter = ch30,
            pages = pagesCh30,
            currentPageIndex = 0,
            initialScrollOffset = 0,
            chapterSwitchToken = 2L,
            shouldResumeScroll = false
        )
        composeRule.waitForIdle()
        assertEquals(0, readerState.currentPageIndex)
        composeRule.onNodeWithText("1/8").assertIsDisplayed()

        // Single tap immediately toggles floating controls without double-tap timeout
        composeRule.onNodeWithTag("reader_surface").performTouchInput { click() }
        composeRule.mainClock.advanceTimeBy(180L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_back_button").assertIsDisplayed()
    }

    @Test
    fun explorer_showsUnifiedSingleRowFilterPillAndChips() {
        val sample = ManhwaItem(
            id = "e1",
            title = "Sample Action Title",
            sourceNames = listOf("Luacomic"),
            normalizedGenres = listOf("Action")
        )
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                    ExplorerScreen(
                        state = HalamanUiState(library = listOf(sample)),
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
        composeRule.onNodeWithTag("open_filter_grid_button").assertIsDisplayed()
        composeRule.onNodeWithTag("explorer_source_chip_luacomic").assertIsDisplayed()
        composeRule.onNodeWithTag("explorer_genre_chip_action").assertIsDisplayed()
    }
}
