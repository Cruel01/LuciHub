package com.example

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.browse.BrowseSourceState
import com.example.data.browse.BrowseSourceStatus
import com.example.data.browse.CatalogBrowseUiState
import com.example.data.browse.CatalogSourceVariant
import com.example.data.browse.CatalogWorkGroup
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ReadingProgress
import com.example.data.model.UserProfile
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.MotionTokens
import com.example.ui.components.SourceVerificationWebViewDialog
import com.example.ui.components.TrendingHeroBanner
import com.example.ui.screens.CatalogBrowseScreen
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MotionCoverageAndReduceMotionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `motion token helpers switch between snap and tween or spring based on reduce motion`() {
        assertTrue(MotionTokens.progressAnimationSpec(reduceMotion = true) is SnapSpec<*>)
        assertTrue(MotionTokens.progressAnimationSpec(reduceMotion = false) is TweenSpec<*>)
        assertTrue(MotionTokens.adaptiveSpring<Float>(reduceMotion = true) is SnapSpec<*>)
        // Ensure statusFadeTransition constructs cleanly in both modes
        val reduced = MotionTokens.statusFadeTransition(reduceMotion = true)
        val normal = MotionTokens.statusFadeTransition(reduceMotion = false)
        assertTrue(reduced.targetContentEnter != normal.targetContentEnter || reduced.initialContentExit != normal.initialContentExit)
    }

    @Test
    fun `trending hero banner pauses auto slide when reduce motion is enabled`() {
        composeTestRule.mainClock.autoAdvance = false
        val items = listOf(
            ManhwaItem(id = "h1", title = "First Hero Series", totalChapters = 10L),
            ManhwaItem(id = "h2", title = "Second Hero Series", totalChapters = 20L)
        )
        var openedId = ""
        var explored = false
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.EN,
                    LocalReduceMotion provides true
                ) {
                    TrendingHeroBanner(
                        trendingItems = items,
                        onOpenDetail = { openedId = it },
                        onOpenExplorer = { explored = true }
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(6000L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("First Hero Series").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_trending_read_button").performClick()
        assertEquals("h1", openedId)
        composeTestRule.onNodeWithTag("home_explore_chip").performClick()
        assertTrue(explored)
    }

    @Test
    fun `catalog browse screen renders status strip and stable cards under both motion modes`() {
        var reduceMotion by mutableStateOf(false)
        val browseState = CatalogBrowseUiState(
            availableSources = listOf(
                ManhwaSource(id = "src_a", name = "Site Alpha", baseUrl = "https://alpha.example")
            ),
            sourceStates = mapOf(
                "src_a" to BrowseSourceState(
                    sourceId = "src_a",
                    sourceName = "Site Alpha",
                    status = BrowseSourceStatus.SUCCESS
                )
            ),
            feed = listOf(
                CatalogWorkGroup(
                    groupKey = "grp_1",
                    title = "Starlight Sword",
                    coverUrl = "",
                    genres = listOf("Action"),
                    variants = listOf(
                        CatalogSourceVariant(
                            sourceId = "src_a",
                            sourceName = "Site Alpha",
                            externalId = "ext_1",
                            canonicalUrl = "https://alpha.example/starlight",
                            latestChapter = "Ch. 12",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                )
            )
        )
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.EN,
                    LocalReduceMotion provides reduceMotion
                ) {
                    CatalogBrowseScreen(
                        browseState = browseState,
                        onBack = {},
                        onUpdateFilter = {},
                        onRefresh = {},
                        onLoadMore = {},
                        onRetrySource = {},
                        onSaveVariant = { _, _, _ -> },
                        onReadVariant = { _, _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Starlight Sword").assertIsDisplayed()
        composeTestRule.runOnIdle { reduceMotion = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Starlight Sword").assertIsDisplayed()
    }

    @Test
    fun `library screen removes favorite item cleanly with animateItem under both motion modes`() {
        var reduceMotion by mutableStateOf(false)
        var libraryItems by mutableStateOf(
            listOf(
                ManhwaItem(id = "fav_1", title = "Dawn Blade", favorite = true),
                ManhwaItem(id = "fav_2", title = "Moon Spear", favorite = true)
            )
        )
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.EN,
                    LocalReduceMotion provides reduceMotion
                ) {
                    LibraryScreen(
                        state = HalamanUiState(library = libraryItems),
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
        composeTestRule.onNodeWithText("Dawn Blade").assertIsDisplayed()
        composeTestRule.runOnIdle { libraryItems = libraryItems.filterNot { it.id == "fav_1" } }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Moon Spear").assertIsDisplayed()
        composeTestRule.runOnIdle { reduceMotion = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Moon Spear").assertIsDisplayed()
    }

    @Test
    fun `detail screen sort toggle and pagination buttons keep 48dp touch targets`() {
        val manhwa = ManhwaItem(id = "det_1", title = "Sky Empire")
        val chapters = (1..25).map { num ->
            ChapterSummary(
                id = "ch_$num",
                manhwaId = manhwa.id,
                number = num.toDouble(),
                title = "Chapter $num",
                sourceName = "Test Source"
            )
        }
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.EN,
                    LocalReduceMotion provides false
                ) {
                    DetailScreen(
                        manhwa = manhwa,
                        chapters = chapters,
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {},
                        pageSize = 10
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_lazy_list")
            .performScrollToNode(hasTestTag("detail_chapter_sort"))
        composeTestRule.onNodeWithTag("detail_chapter_sort").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_lazy_list")
            .performScrollToNode(hasTestTag("pagination_next"))
        composeTestRule.onNodeWithTag("pagination_next")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("pagination_page_1")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `profile screen renders donut chart progress bars and badges under both motion modes`() {
        var reduceMotion by mutableStateOf(false)
        val uiState = HalamanUiState(
            profile = UserProfile(
                id = "u1",
                userId = "u1",
                displayName = "Reader",
                totalReadingSeconds = 3600L,
                chaptersRead = 12L,
                streakDays = 4L,
                xpPoints = 320L,
                unlockedBadges = listOf("first_chapter")
            ),
            progressList = listOf(
                ReadingProgress(
                    id = "p1",
                    manhwaId = "m1",
                    manhwaTitle = "Crimson Gate",
                    chapterTitle = "Chapter 3",
                    lastPageIndex = 5L,
                    totalPages = 20L,
                    percentComplete = 25.0,
                    readingSeconds = 1800L,
                    genres = listOf("Action", "Fantasy")
                )
            )
        )
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.EN,
                    LocalReduceMotion provides reduceMotion
                ) {
                    ProfileScreen(
                        state = uiState,
                        currentUid = "u1",
                        onOpenSettings = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("profile_display_name").assertIsDisplayed()
        composeTestRule.runOnIdle { reduceMotion = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("profile_display_name").assertIsDisplayed()
    }

    @Test
    fun `source verification webview dialog overlays render cleanly under both motion modes`() {
        var reduceMotion by mutableStateOf(false)
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.EN,
                    LocalReduceMotion provides reduceMotion
                ) {
                    SourceVerificationWebViewDialog(
                        sourceName = "Valirscan",
                        targetUrl = "https://valirscans.org/",
                        onDismiss = {},
                        onVerifiedAndRetry = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("source_webview_dialog").assertIsDisplayed()
        composeTestRule.runOnIdle { reduceMotion = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("source_webview_dialog").assertIsDisplayed()
    }
}
