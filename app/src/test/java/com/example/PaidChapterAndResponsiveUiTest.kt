package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.ReaderPreferences
import com.example.data.network.MultiSourceFetcher
import com.example.data.network.detectChapterLock
import com.example.data.network.hasPaywallSignal
import com.example.ui.components.FloatingBottomNavBar
import com.example.ui.components.GlobeLanguageButton
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import com.example.viewmodel.ReaderSessionState
import com.example.viewmodel.ScreenRoute
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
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
class PaidChapterAndResponsiveUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun detectChapterLock_handlesAllPaywallSignalsAndOverrides() {
        val now = 1_750_000_000_000L
        val future = now + 86_400_000L

        assertTrue(detectChapterLock(JSONObject("""{"is_locked": true}"""), nowMs = now).isLocked)

        val priced = detectChapterLock(JSONObject("""{"price": 5}"""), nowMs = now)
        assertTrue(priced.isLocked)
        assertEquals(5, priced.coinPrice)

        assertTrue(detectChapterLock(JSONObject("""{"has_access": false}"""), nowMs = now).isLocked)
        assertTrue(detectChapterLock(JSONObject("""{"early_access": true}"""), nowMs = now).isLocked)

        val futureFree = detectChapterLock(
            obj = JSONObject("""{"free_at": "future"}"""),
            nowMs = now,
            dateParser = { future }
        )
        assertTrue(futureFree.isLocked)
        assertEquals(future, futureFree.unlockAtMillis)

        assertTrue(detectChapterLock(JSONObject("{}"), defaultLocked = true, nowMs = now).isLocked)

        val unlockedOverride = detectChapterLock(
            obj = JSONObject("""{"is_locked": true, "price": 5, "unlocked": true}"""),
            defaultLocked = true,
            nowMs = now
        )
        assertFalse(unlockedOverride.isLocked)
        assertTrue(unlockedOverride.explicitlyUnlocked)

        assertFalse(detectChapterLock(JSONObject("""{"is_free": true}"""), nowMs = now).isLocked)
    }

    @Test
    fun hasPaywallSignal_detectsCommonMessagesAndFlags() {
        assertTrue(hasPaywallSignal("Please unlock this chapter with 5 coins to continue."))
        assertTrue(hasPaywallSignal("""{"data":{"is_paid":true}}"""))
        assertTrue(hasPaywallSignal("This is an early-access chapter for members only."))
        assertFalse(hasPaywallSignal("Chapter 12 - The beginning of the journey."))
    }

    @Test
    fun fetchGenericChapterPagesDetailed_detectsHttp402AndHtmlPaywallFilteringLogo() = runBlocking {
        val mock402 = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(402)
                    .message("Payment Required")
                    .body("""{"message":"requires 5 coins"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val res402 = MultiSourceFetcher(mock402).fetchGenericChapterPagesDetailed("https://example.org/chapter-51")
        assertEquals(ChapterAccessStatus.PAYWALLED, res402.status)
        assertTrue(res402.pages.isEmpty())

        val paywallHtml = """
            <html><body>
              <div class="paywall">Unlock this chapter with 5 coins</div>
              <img src="https://cdn.example.org/images/luacomic-logo.png" />
              <img src="https://cdn.example.org/uploads/chapter-51/page-01.jpg" />
            </body></html>
        """.trimIndent()
        val mockPaywallHtml = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(paywallHtml.toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()
        val resPaywall = MultiSourceFetcher(mockPaywallHtml).fetchGenericChapterPagesDetailed("https://example.org/chapter-51")
        assertEquals(ChapterAccessStatus.PAYWALLED, resPaywall.status)
        assertTrue(resPaywall.pages.isEmpty())

        val mock403 = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body("<html>Just a moment... Cloudflare</html>".toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()
        val res403 = MultiSourceFetcher(mock403).fetchGenericChapterPagesDetailed("https://example.org/chapter-52")
        assertEquals(ChapterAccessStatus.BLOCKED, res403.status)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h640dp")
    fun globeLanguageButton_narrowPhoneLargeFont_noOverlapAndMinTouchTarget() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.5f)
            ) {
                HalamanTheme(darkTheme = true) {
                    GlobeLanguageButton(langCode = "id", onClick = {})
                }
            }
        }
        composeRule.waitForIdle()
        assertGlobeIconAndLabelSeparated()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    fun explorerHeader_compactPhone_actionsDoNotOverlapOrClip() {
        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                HalamanTheme(darkTheme = true) {
                    ExplorerScreen(
                        state = HalamanUiState(
                            library = listOf(ManhwaItem(id = "m1", title = "Sample", totalChapters = 10L))
                        ),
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
        composeRule.waitForIdle()
        assertGlobeIconAndLabelSeparated()
        val srcBounds = composeRule.onNodeWithTag("explorer_top_sources_button").getBoundsInRoot()
        val globeBounds = composeRule.onNodeWithTag("globe_language_button").getBoundsInRoot()
        assertTrue(
            "Sources button right (${srcBounds.right}) overlaps Globe left (${globeBounds.left})",
            srcBounds.right <= globeBounds.left
        )
        assertTrue("Globe button right (${globeBounds.right}) exceeds 360dp", globeBounds.right <= 360.dp)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1024dp-h768dp")
    fun homeHeader_tablet_actionsAndBottomNavNoOverlap() {
        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                HalamanTheme(darkTheme = true) {
                    HomeScreen(
                        state = HalamanUiState(),
                        isDarkNow = true,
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
        composeRule.waitForIdle()
        assertGlobeIconAndLabelSeparated()
        val globeBounds = composeRule.onNodeWithTag("globe_language_button").getBoundsInRoot()
        val themeBounds = composeRule.onNodeWithTag("theme_quick_toggle").getBoundsInRoot()
        val settingsBounds = composeRule.onNodeWithTag("home_settings_button").getBoundsInRoot()
        assertTrue(globeBounds.right <= themeBounds.left)
        assertTrue(themeBounds.right <= settingsBounds.left)
        assertTrue(settingsBounds.right <= 1024.dp)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h640dp")
    fun floatingBottomNavBar_fitsNarrowPhoneWithLargeFont() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.5f),
                LocalAppStrings provides AppStrings.ID
            ) {
                HalamanTheme(darkTheme = true) {
                    Box(modifier = Modifier.width(320.dp)) {
                        FloatingBottomNavBar(
                            currentRoute = ScreenRoute.Explorer,
                            onNavigate = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        listOf("nav_home", "nav_explorer", "nav_library", "nav_profile").forEach { tag ->
            val bounds = composeRule.onNodeWithTag(tag).getBoundsInRoot()
            assertTrue("Tab $tag should fit within 320dp width (right=${bounds.right})", bounds.right <= 320.dp)
            assertTrue("Tab $tag height should be >= 48dp (height=${bounds.bottom - bounds.top})", (bounds.bottom - bounds.top) >= 48.dp)
        }
    }

    @Test
    fun detailScreen_showsLockedBadgeAndExcludesLockedFromBatchDownload() {
        val sampleManhwa = ManhwaItem(
            id = "m1",
            title = "Test Manhwa",
            totalChapters = 2L,
            sourceNames = listOf("LuaComic")
        )
        val chapters = listOf(
            ChapterSummary(
                id = "ch_free",
                manhwaId = "m1",
                title = "Chapter 50",
                number = 50.0,
                sourceName = "LuaComic",
                isLocked = false
            ),
            ChapterSummary(
                id = "ch_paid",
                manhwaId = "m1",
                title = "Chapter 51",
                number = 51.0,
                sourceName = "LuaComic",
                isLocked = true,
                coinPrice = 5,
                unlockAtMillis = System.currentTimeMillis() + 3 * 86_400_000L,
                lockReason = "5 koin"
            )
        )
        var downloadedBatch: List<ChapterSummary> = emptyList()

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                HalamanTheme(darkTheme = true) {
                    DetailScreen(
                        manhwa = sampleManhwa,
                        chapters = chapters,
                        resumePos = null,
                        onBack = {},
                        onLoadDetail = {},
                        onToggleFavorite = {},
                        onStartOrResumeReader = { _, _ -> },
                        onDownloadChapter = { _, _ -> },
                        onDeleteManhwa = {},
                        onDownloadChaptersBatch = { _, list -> downloadedBatch = list }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chapter_row_ch_paid").performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chapter_locked_badge_ch_paid", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("5 koin", useUnmergedTree = true).assertIsDisplayed()

        // Enter batch select mode and verify locked chapter checkbox is disabled & excluded
        composeRule.onNodeWithTag("detail_batch_download_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("batch_check_ch_paid", useUnmergedTree = true).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("detail_batch_select_page").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_batch_download_start").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("ch_free"), downloadedBatch.map { it.id })
    }

    @Test
    fun readerScreen_paywalledChapter_showsPaywallCardAndFreeNavigation() {
        val sampleManhwa = ManhwaItem(id = "m1", title = "The Obsessive Maniac", sourceNames = listOf("LuaComic"))
        val chPaid = ChapterSummary(
            id = "ch_51",
            manhwaId = "m1",
            title = "Chapter 51",
            number = 51.0,
            sourceName = "LuaComic",
            externalUrl = "https://example.org/chapter-51",
            isLocked = true,
            coinPrice = 5
        )
        val chFree = ChapterSummary(
            id = "ch_50",
            manhwaId = "m1",
            title = "Chapter 50",
            number = 50.0,
            sourceName = "LuaComic",
            externalUrl = "https://example.org/chapter-50",
            isLocked = false
        )
        var switchedTo: ChapterSummary? = null

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.ID) {
                HalamanTheme(darkTheme = true) {
                    ReaderScreen(
                        readerState = ReaderSessionState(
                            manhwa = sampleManhwa,
                            chapters = listOf(chPaid, chFree),
                            activeChapter = chPaid,
                            pages = emptyList(),
                            loading = false,
                            accessStatus = ChapterAccessStatus.PAYWALLED,
                            accessMessage = "Bab ini memerlukan koin di situs sumber",
                            detectedCoinPrice = 5
                        ),
                        prefs = ReaderPreferences(),
                        onBack = {},
                        onPageChanged = { _, _ -> },
                        onSwitchChapter = { switchedTo = it },
                        onBookmarkPage = {},
                        onExitAndSave = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_paywall_card").assertIsDisplayed()
        composeRule.onNodeWithText("5 koin", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("reader_paywall_prev_free_button").performClick()
        assertEquals("ch_50", switchedTo?.id)
    }

    private fun assertGlobeIconAndLabelSeparated() {
        val iconBounds = composeRule.onNodeWithTag("globe_language_icon", useUnmergedTree = true).getBoundsInRoot()
        val labelBounds = composeRule.onNodeWithTag("globe_language_label", useUnmergedTree = true).getBoundsInRoot()
        val btnBounds = composeRule.onNodeWithTag("globe_language_button").getBoundsInRoot()
        assertTrue(
            "Icon right (${iconBounds.right}) overlaps label left (${labelBounds.left})",
            iconBounds.right <= labelBounds.left
        )
        assertTrue("Touch target height must be >= 48dp", (btnBounds.bottom - btnBounds.top) >= 48.dp)
    }
}
