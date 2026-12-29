package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil.network.HttpException
import com.example.core.AppStrings
import com.example.core.CoverHeaderTier
import com.example.core.ImageFailureKind
import com.example.core.LocalAppStrings
import com.example.core.NetworkImageLoader
import com.example.data.ai.GeminiAiService
import com.example.data.local.HalamanDatabase
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaStatus
import com.example.data.model.curatedBuiltInSources
import com.example.data.network.MultiSourceFetcher
import com.example.data.repository.GuestLocalRepository
import com.example.ui.components.IosSegmentOption
import com.example.ui.components.IosSegmentedPill
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class UiFixesAndCoverRecoveryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: HalamanDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `Home brand block opens Profile and keeps right-side controls independent`() {
        var profileOpened = 0
        var settingsOpened = 0
        var languageToggled = 0
        val state = HalamanUiState(sources = curatedBuiltInSources(emptyList()))

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    Box(modifier = Modifier.size(width = 360.dp, height = 800.dp)) {
                        HomeScreen(
                            state = state,
                            isDarkNow = true,
                            onGenreClick = {},
                            onOpenDetail = {},
                            onResumeReading = {},
                            onToggleFavorite = {},
                            onSyncSources = {},
                            onGenerateAiRecommendations = {},
                            onOpenSettings = { settingsOpened++ },
                            onQuickThemeTap = {},
                            onToggleLanguage = { languageToggled++ },
                            onOpenExplorer = {},
                            onOpenProfile = { profileOpened++ }
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("home_brand_profile_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, profileOpened)
        assertEquals(0, settingsOpened)
        assertEquals(0, languageToggled)

        composeTestRule.onNodeWithTag("home_settings_button")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, profileOpened)
        assertEquals(1, settingsOpened)
    }

    @Test
    fun `Detail source badge sits bottom-left without overlapping rating pill or top Reload button`() {
        val item = ManhwaItem(
            id = "m_valir",
            title = "Say Ah, The Golden Spoon Is Entering",
            normalizedKey = "say ah the golden spoon is entering",
            synopsis = "A comedic fantasy tale.",
            coverUrl = "",
            status = ManhwaStatus.COMPLETED.name,
            rating = 9.0,
            totalChapters = 128L,
            sourceNames = listOf("Valirscan Long Source Name"),
            sourceUrls = listOf("https://valirscans.org/series/say-ah-golden-spoon"),
            primarySourceId = "src_valirscan"
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides AppStrings.forCode("id")) {
                HalamanTheme(darkTheme = true) {
                    Box(modifier = Modifier.size(width = 360.dp, height = 800.dp)) {
                        DetailScreen(
                            manhwa = item,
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
        }
        composeTestRule.waitForIdle()

        val badgeBounds = composeTestRule.onNodeWithTag("detail_source_badge").getUnclippedBoundsInRoot()
        val ratingBounds = composeTestRule.onNodeWithTag("detail_rating_status_pill").getUnclippedBoundsInRoot()
        val reloadBounds = composeTestRule.onNodeWithTag("detail_reload_button").getUnclippedBoundsInRoot()

        assertTrue(
            "Source badge ($badgeBounds) must stay strictly left of rating pill ($ratingBounds)",
            badgeBounds.right <= ratingBounds.left
        )
        assertTrue(
            "Source badge ($badgeBounds) must sit cleanly below top Reload button ($reloadBounds)",
            badgeBounds.top >= reloadBounds.bottom
        )
    }

    @Test
    fun `IosSegmentedPill keeps 48dp touch height and selectable options at normal and 1_5x font scale`() {
        var selectedSize = 10
        val options = listOf(10, 20, 30, 50).map {
            IosSegmentOption(value = it, label = "$it", testTag = "page_size_$it")
        }

        composeTestRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.5f)) {
                HalamanTheme(darkTheme = true) {
                    Box(modifier = Modifier.padding(16.dp)) {
                        IosSegmentedPill(
                            options = options,
                            selectedValue = selectedSize,
                            onSelect = { selectedSize = it }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        listOf(10, 20, 30, 50).forEach { value ->
            composeTestRule.onNodeWithTag("page_size_$value")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
        }
        composeTestRule.onNodeWithTag("page_size_30").performClick()
        assertEquals(30, selectedSize)
    }

    @Test
    fun `NetworkImageLoader normalizes URLs and enforces 3-tier header retry with 404, 429, and challenge guards`() {
        assertEquals(
            "https://cdn.valirscans.org/spoon.webp",
            NetworkImageLoader.normalizeImageUrl("//cdn.valirscans.org/spoon.webp", "https://valirscans.org/")
        )
        assertEquals(
            "https://cdn.valirscans.org/spoon.webp",
            NetworkImageLoader.normalizeImageUrl(
                "https://valirscans.org/_next/image?url=https%3A%2F%2Fcdn.valirscans.org%2Fspoon.webp&w=384&q=75",
                "https://valirscans.org/"
            )
        )

        // Retryable 403 steps through all 3 tiers then stops
        val err403 = buildHttpException("https://cdn.valirscans.org/cover.jpg", 403)
        val kind403 = NetworkImageLoader.classifyImageFailure(err403)
        assertEquals(ImageFailureKind.HEADER_OR_NETWORK_RETRYABLE, kind403)
        assertEquals(
            CoverHeaderTier.CDN_REFERER_NO_ORIGIN,
            NetworkImageLoader.nextRetryTier(CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN, kind403)
        )
        assertEquals(
            CoverHeaderTier.BARE_NO_HEADERS,
            NetworkImageLoader.nextRetryTier(CoverHeaderTier.CDN_REFERER_NO_ORIGIN, kind403)
        )
        assertNull(NetworkImageLoader.nextRetryTier(CoverHeaderTier.BARE_NO_HEADERS, kind403))

        // 404 stops retrying headers immediately
        val kind404 = NetworkImageLoader.classifyImageFailure(buildHttpException("https://cdn.valirscans.org/missing.jpg", 404))
        assertEquals(ImageFailureKind.NOT_FOUND_404, kind404)
        assertNull(NetworkImageLoader.nextRetryTier(CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN, kind404))

        // 429 stops retrying immediately to respect rate limits
        val kind429 = NetworkImageLoader.classifyImageFailure(buildHttpException("https://cdn.valirscans.org/limit.jpg", 429))
        assertEquals(ImageFailureKind.RATE_LIMITED_429, kind429)
        assertNull(NetworkImageLoader.nextRetryTier(CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN, kind429))

        // Challenge route/header stops retrying immediately
        val kindChallenge = NetworkImageLoader.classifyImageFailure(
            buildHttpException(
                url = "https://mangadex.org/edge/challenge?src=abc",
                code = 403,
                cfMitigated = "challenge"
            )
        )
        assertEquals(ImageFailureKind.CHALLENGE_BLOCKED, kindChallenge)
        assertNull(NetworkImageLoader.nextRetryTier(CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN, kindChallenge))

        // Request builder omits Origin on stage 2 and both Referer/Origin on stage 3
        val stage1 = NetworkImageLoader.buildImageRequest(
            context = context,
            imageUrl = "https://cdn.valirscans.org/a.webp",
            sourceOrChapterUrl = "https://valirscans.org/series/a",
            headerTier = CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN
        )
        assertNotNull(stage1.headers["Referer"])
        assertNotNull(stage1.headers["Origin"])

        val stage2 = NetworkImageLoader.buildImageRequest(
            context = context,
            imageUrl = "https://cdn.valirscans.org/a.webp",
            sourceOrChapterUrl = "https://valirscans.org/series/a",
            headerTier = CoverHeaderTier.CDN_REFERER_NO_ORIGIN
        )
        assertNotNull(stage2.headers["Referer"])
        assertNull(stage2.headers["Origin"])

        val stage3 = NetworkImageLoader.buildImageRequest(
            context = context,
            imageUrl = "https://cdn.valirscans.org/a.webp",
            sourceOrChapterUrl = "https://valirscans.org/series/a",
            headerTier = CoverHeaderTier.BARE_NO_HEADERS
        )
        assertNull(stage3.headers["Referer"])
        assertNull(stage3.headers["Origin"])
    }

    @Test
    fun `GuestLocalRepository updateManhwaDetailMetadata protects valid covers and persists valid backfills`() = runTest {
        val repo = GuestLocalRepository(
            guestDao = db.guestDao(),
            offlineDao = db.offlineDao(),
            fetcher = MultiSourceFetcher(),
            aiService = GeminiAiService()
        )
        repo.ensureInitialized()
        val id = repo.saveManhwaManual(
            existingId = null,
            title = "Say Ah, The Golden Spoon Is Entering",
            author = "Author V",
            synopsis = "",
            coverUrl = "",
            status = ManhwaStatus.UNKNOWN,
            rating = 9.0,
            totalChapters = 100L,
            rawTags = listOf("Fantasy"),
            normalizedGenres = listOf("Fantasy"),
            sourceName = "Valirscan",
            sourceUrl = "https://valirscans.org/series/say-ah-golden-spoon"
        ).getOrThrow()

        // 1. Backfill fills empty coverUrl, status, referer, and higher chapter count
        repo.updateManhwaDetailMetadata(
            manhwaId = id,
            coverUrl = "https://cdn.valirscans.org/good.webp",
            coverRefererUrl = "https://valirscans.org/",
            status = ManhwaStatus.COMPLETED,
            totalChapters = 128L
        )
        val afterFill = repo.observeLibrary().first().first { it.id == id }
        assertEquals("https://cdn.valirscans.org/good.webp", afterFill.coverUrl)
        assertEquals("https://valirscans.org/", afterFill.coverRefererUrl)
        assertEquals(ManhwaStatus.COMPLETED, afterFill.statusEnum())
        assertEquals(128L, afterFill.totalChapters)

        // 2. Blank / invalid / non-replace update must NEVER overwrite valid metadata
        repo.updateManhwaDetailMetadata(
            manhwaId = id,
            coverUrl = "",
            status = ManhwaStatus.UNKNOWN,
            totalChapters = 50L,
            allowReplaceCover = false
        )
        repo.updateManhwaDetailMetadata(
            manhwaId = id,
            coverUrl = "https://cdn.valirscans.org/other.webp",
            allowReplaceCover = false
        )
        val afterProtected = repo.observeLibrary().first().first { it.id == id }
        assertEquals("https://cdn.valirscans.org/good.webp", afterProtected.coverUrl)
        assertEquals(ManhwaStatus.COMPLETED, afterProtected.statusEnum())
        assertEquals(128L, afterProtected.totalChapters)

        // 3. Explicit replace after exhausted non-429/non-challenge failure updates URL cleanly
        repo.updateManhwaDetailMetadata(
            manhwaId = id,
            coverUrl = "https://cdn.valirscans.org/refreshed.webp",
            coverRefererUrl = "https://cdn.valirscans.org/",
            allowReplaceCover = true
        )
        val afterReplace = repo.observeLibrary().first().first { it.id == id }
        assertEquals("https://cdn.valirscans.org/refreshed.webp", afterReplace.coverUrl)
        assertEquals("https://cdn.valirscans.org/", afterReplace.coverRefererUrl)
    }

    private fun buildHttpException(
        url: String,
        code: Int,
        cfMitigated: String = ""
    ): HttpException {
        val req = Request.Builder().url(url).build()
        val respBuilder = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("ERR")
            .body("".toResponseBody("text/plain".toMediaType()))
        if (cfMitigated.isNotBlank()) {
            respBuilder.header("cf-mitigated", cfMitigated)
        }
        return HttpException(respBuilder.build())
    }
}
