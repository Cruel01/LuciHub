package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.model.ManhwaItem
import com.example.ui.components.LocalReduceMotion
import com.example.ui.screens.DetailScreen
import com.example.ui.theme.HalamanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class DetailDeleteAndCoverGalleryUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleManhwa(): ManhwaItem = ManhwaItem(
        id = "manhwa_test_1",
        title = "Magic Academy's Genius Blinker",
        author = "Eunmilhi",
        coverUrl = "",
        sourceNames = listOf("Asurascan"),
        sourceUrls = listOf("https://asuracomic.net/series/magic-academys-genius-blinker"),
        rating = 9.4,
        normalizedGenres = listOf("Action", "Adventure", "Fantasy")
    )

    @Test
    fun detailDeleteButton_opensConfirmationDialog_andCancelDoesNotDelete() {
        var deletedId: String? = null
        var backCalled = false

        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.forCode("id"),
                    LocalReduceMotion provides true
                ) {
                    DetailScreen(
                        manhwa = sampleManhwa(),
                        chapters = emptyList(),
                        resumePos = null,
                        onBack = { backCalled = true },
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = { deletedId = it }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("detail_delete_button").performClick()
        composeRule.waitForIdle()

        // Dialog should appear and deletion must not have fired yet
        composeRule.onNodeWithText("Apakah kamu benar-benar ingin menghapusnya?").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_delete_confirm_button").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_delete_cancel_button").assertIsDisplayed()
        assertEquals(null, deletedId)
        assertFalse(backCalled)

        // Tap "Tidak" -> dismiss dialog without deleting
        composeRule.onNodeWithText("Tidak").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Apakah kamu benar-benar ingin menghapusnya?").assertDoesNotExist()
        assertEquals(null, deletedId)
        assertFalse(backCalled)
    }

    @Test
    fun detailDeleteConfirm_invokesDeleteAndBack() {
        var deletedId: String? = null
        var backCalled = false
        val item = sampleManhwa()

        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.forCode("id"),
                    LocalReduceMotion provides true
                ) {
                    DetailScreen(
                        manhwa = item,
                        chapters = emptyList(),
                        resumePos = null,
                        onBack = { backCalled = true },
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = { deletedId = it }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("detail_delete_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ya").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Apakah kamu benar-benar ingin menghapusnya?").assertDoesNotExist()
        assertEquals(item.id, deletedId)
        assertTrue(backCalled)
    }

    @Test
    fun heroCoverClick_opensGalleryInspector_supportsDoubleTapAndClose() {
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.forCode("id"),
                    LocalReduceMotion provides true
                ) {
                    DetailScreen(
                        manhwa = sampleManhwa(),
                        chapters = emptyList(),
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

        composeRule.onNodeWithTag("cover_gallery_inspector").assertDoesNotExist()

        composeRule.onNodeWithTag("detail_hero_cover").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("cover_gallery_inspector").assertIsDisplayed()
        composeRule.onNodeWithTag("cover_inspector_image").assertIsDisplayed()
        composeRule.onNodeWithTag("cover_inspector_close_button").assertIsDisplayed()

        // Double-tap toggles zoom smoothly and keeps gallery open
        composeRule.onNodeWithTag("cover_inspector_image").performTouchInput {
            doubleClick()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cover_gallery_inspector").assertIsDisplayed()

        // Close button dismisses gallery inspector
        composeRule.onNodeWithTag("cover_inspector_close_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cover_gallery_inspector").assertDoesNotExist()
    }
}
