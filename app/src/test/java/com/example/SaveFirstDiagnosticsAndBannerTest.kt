package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.model.BulkGetSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ReaderPreferences
import com.example.data.model.SourceStatusSummary
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.components.TrendingHeroBanner
import com.example.ui.components.friendlySourceStatusMessage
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
@Config(sdk = [36])
class SaveFirstDiagnosticsAndBannerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `friendly source status hides HTTP codes and technical strings`() {
        val ok = SourceStatusSummary(
            sourceName = "Asurascan",
            success = true,
            itemCount = 50,
            message = "HTTP 200 OK https://api.asura.test",
            httpCode = 200
        )
        val cf = SourceStatusSummary(
            sourceName = "Valirscan",
            success = false,
            itemCount = 0,
            message = "Cloudflare challenge HTTP 403",
            httpCode = 403,
            errorDetail = "cf-mitigated: challenge"
        )
        val rate = SourceStatusSummary(
            sourceName = "Valirscan",
            success = false,
            itemCount = 0,
            message = "Too Many Requests",
            httpCode = 429
        )
        val server = SourceStatusSummary(
            sourceName = "Luacomic",
            success = false,
            itemCount = 0,
            message = "502 Bad Gateway",
            httpCode = 502
        )

        val okMsg = friendlySourceStatusMessage(ok, isEn = false)
        val cfMsg = friendlySourceStatusMessage(cf, isEn = false)
        val rateMsg = friendlySourceStatusMessage(rate, isEn = false)
        val serverMsg = friendlySourceStatusMessage(server, isEn = false)

        assertEquals("50 judul ditemukan.", okMsg)
        assertFalse(okMsg.contains("HTTP"))
        assertTrue(cfMsg.contains("verifikasi", ignoreCase = true))
        assertFalse(cfMsg.contains("403"))
        assertTrue(rateMsg.contains("sibuk", ignoreCase = true))
        assertTrue(serverMsg.contains("gangguan", ignoreCase = true))
    }

    @Test
    fun `settings diagnostics panel expands to reveal HTTP URL and error detail`() {
        val diag = BulkGetSummary(
            totalSources = 2,
            succeededSources = 1,
            savedUniqueCount = 50,
            duplicateGroupCount = 0,
            rejectedJunkCount = 2,
            sourceStatuses = listOf(
                SourceStatusSummary(
                    sourceName = "Asurascan",
                    success = true,
                    itemCount = 50,
                    message = "Berhasil: 50 komik.",
                    httpCode = 200
                ),
                SourceStatusSummary(
                    sourceName = "Valirscan",
                    success = false,
                    itemCount = 0,
                    message = "Perlu verifikasi (HTTP 403)",
                    httpCode = 403,
                    endpointUrl = "https://api.valirscans.org/api/posts",
                    errorDetail = "cf-mitigated: challenge"
                )
            )
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    SettingsBottomSheet(
                        prefs = ReaderPreferences(appLanguage = "id"),
                        onDismiss = {},
                        onThemeModeChange = {},
                        onScheduleHoursChange = { _, _ -> },
                        onFontSizeChange = {},
                        onSurfaceModeChange = {},
                        onHideControlsOnScrollChange = {},
                        onSignOut = {},
                        lastSyncDiagnostics = diag
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_diagnostics_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_diagnostics_panel").assertDoesNotExist()

        composeTestRule.onNodeWithTag("settings_diagnostics_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_diagnostics_panel").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("HTTP 403", substring = false).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("URL: https://api.valirscans.org/api/posts", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("cf-mitigated: challenge", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `detail screen reload button meets touch target and triggers callback`() {
        var loadCalls = 0
        val item = ManhwaItem(
            id = "m_asura_1",
            title = "Solo Test Series",
            coverUrl = "https://example.com/cover.jpg",
            sourceNames = listOf("Asurascan"),
            totalChapters = 12
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = false) {
                    DetailScreen(
                        manhwa = item,
                        chapters = emptyList(),
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = { loadCalls++ },
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {},
                        chaptersLoading = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, loadCalls)

        val reloadBtn = composeTestRule.onNodeWithTag("detail_reload_button")
        reloadBtn.assertIsDisplayed()
        reloadBtn.assertHeightIsAtLeast(48.dp)
        reloadBtn.assertWidthIsAtLeast(48.dp)
        reloadBtn.performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, loadCalls)
    }

    @Test
    fun `trending hero banner auto-slides to next poster after 3 seconds`() {
        composeTestRule.mainClock.autoAdvance = false
        val items = listOf(
            ManhwaItem(
                id = "t1",
                title = "Alpha Trending Manhwa",
                coverUrl = "https://example.com/1.jpg",
                totalChapters = 45
            ),
            ManhwaItem(
                id = "t2",
                title = "Beta Trending Manhwa",
                coverUrl = "https://example.com/2.jpg",
                totalChapters = 88
            )
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    TrendingHeroBanner(
                        trendingItems = items,
                        onOpenDetail = {},
                        onOpenExplorer = {},
                        autoSlideIntervalMs = 3000L
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithText("Alpha Trending Manhwa").assertIsDisplayed()

        composeTestRule.mainClock.advanceTimeBy(3100L)
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Beta Trending Manhwa").assertIsDisplayed()
    }
}
