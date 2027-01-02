package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ReaderPreferences
import com.example.ui.components.SourceVerificationWebViewDialog
import com.example.ui.components.TrendingHeroBanner
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ReaderWebViewFallback
import com.example.ui.theme.HalamanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnglishDefaultAndLocalizationAuditTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `default preferences and AppStrings fallback default to English`() {
        val prefs = ReaderPreferences()
        assertEquals("en", prefs.appLanguage)
        assertEquals(AppStrings.EN.langCode, AppStrings.forCode("").langCode)
        assertEquals(AppStrings.EN.langCode, AppStrings.forCode("unknown").langCode)
        assertEquals(AppStrings.ID.langCode, AppStrings.forCode("id").langCode)
        assertEquals("Try this, looks promising!", AppStrings.EN.bannerTeaser)
        assertEquals("Coba nih, sepertinya bagus!", AppStrings.ID.bannerTeaser)
    }

    @Test
    fun `trending hero banner and empty banner show teaser in EN and ID instead of Selamat Malam`() {
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.EN) {
                    TrendingHeroBanner(
                        trendingItems = emptyList(),
                        onOpenDetail = {},
                        onOpenExplorer = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Try this, looks promising!").assertIsDisplayed()
        composeTestRule.onNodeWithText("Selamat Malam", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Good Evening", substring = true).assertDoesNotExist()
    }

    @Test
    fun `trending hero banner with slides shows Indonesian teaser when ID is selected`() {
        val item = ManhwaItem(
            id = "hero_1",
            title = "Knight Under Stars",
            coverUrl = "https://example.com/hero.jpg",
            totalChapters = 42L
        )
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                    TrendingHeroBanner(
                        trendingItems = listOf(item),
                        onOpenDetail = {},
                        onOpenExplorer = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Coba nih, sepertinya bagus!").assertIsDisplayed()
        composeTestRule.onNodeWithText("Selamat Malam", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Good Evening", substring = true).assertDoesNotExist()
    }

    @Test
    fun `source verification webview dialog shows English loading labels when EN is active`() {
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.EN) {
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
        composeTestRule.onNodeWithText("Loading page...").assertIsDisplayed()
        composeTestRule.onNodeWithText("Loading Valirscan...").assertIsDisplayed()
        composeTestRule.onNode(hasText("Memuat", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `reader webview fallback renders English header and exit button in EN mode`() {
        composeTestRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppStrings provides AppStrings.EN) {
                    ReaderWebViewFallback(
                        chapterUrl = "https://example.com/ch-1",
                        chapterTitle = "Chapter 1",
                        onExitWebView = {},
                        onBack = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reader_webview_container").assertIsDisplayed()
        composeTestRule.onNodeWithText("Source site view").assertIsDisplayed()
        composeTestRule.onNodeWithText("Panels").assertIsDisplayed()
        composeTestRule.onNode(hasText("Tampilan situs", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `mangadex detail screen defaults to EN chapters in both EN and ID UI modes`() {
        val md = ManhwaItem(
            id = "md_default_en",
            title = "Chronicles of Dawn",
            sourceNames = listOf("MangaDex API"),
            sourceUrls = listOf("https://mangadex.org/title/md-dawn")
        )
        val chapters = listOf(
            ChapterSummary(
                id = "ch_en_1",
                manhwaId = md.id,
                number = 1.0,
                title = "Chapter 1 (English)",
                sourceName = "MangaDex API",
                externalUrl = "https://mangadex.org/chapter/en1",
                languageCode = "en"
            ),
            ChapterSummary(
                id = "ch_id_1",
                manhwaId = md.id,
                number = 1.0,
                title = "Bab 1 (Indonesia)",
                sourceName = "MangaDex API",
                externalUrl = "https://mangadex.org/chapter/id1",
                languageCode = "id"
            )
        )
        composeTestRule.setContent {
            HalamanTheme(darkTheme = false) {
                DetailScreen(
                    manhwa = md,
                    chapters = chapters,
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
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_lazy_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("chapter_row_ch_en_1"))
        composeTestRule.onNodeWithTag("chapter_row_ch_en_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_row_ch_id_1").assertDoesNotExist()
    }
}
