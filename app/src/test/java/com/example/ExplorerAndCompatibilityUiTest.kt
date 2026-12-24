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
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.curatedBuiltInSources
import com.example.ui.screens.ExplorerScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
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
                            onToggleSourceEnabled = onToggleSourceEnabled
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
        var picked: SmartSearchCandidate? = null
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
            onSaveSmartCandidate = { picked = it }
        )

        composeTestRule.onNodeWithText("golden spoon", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Alias · Here Comes the Golden Spoon", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("smart_pick_valirscan")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(candidate.candidateId, picked?.candidateId)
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
        assertTrue(composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Tambah Sumber")).fetchSemanticsNodes().isEmpty())
    }
}
