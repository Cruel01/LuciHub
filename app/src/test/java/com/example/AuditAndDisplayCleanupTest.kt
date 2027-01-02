package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.cleanChapterSubtitleAndTimestamp
import com.example.data.model.cleanSynopsisText
import com.example.data.model.decodeHtmlEntities
import com.example.data.model.isGenericSiteSlogan
import com.example.data.network.cleanAsuraSlug
import com.example.data.network.detectChapterLock
import com.example.data.network.detectHtmlChapterLock
import com.example.ui.screens.DetailScreen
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
@Config(sdk = [36])
class AuditAndDisplayCleanupTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun decodeHtmlEntities_decodesCommonNumericAndDoubleEscapedEntities() {
        assertEquals(
            "A Villain's Will to Survive",
            decodeHtmlEntities("A Villain&#x27;s Will to Survive")
        )
        assertEquals(
            "Hero's \"Return\" & Fate — Part 1",
            decodeHtmlEntities("Hero&amp;#x27;s &quot;Return&quot; &amp; Fate &mdash; Part 1")
        )
        assertEquals(
            "The Extra\u2019s Guide",
            decodeHtmlEntities("The Extra&#8217;s Guide")
        )
    }

    @Test
    fun cleanSynopsisText_rejectsSiteSlogansWithoutHurtingRealTitlesOrStories() {
        assertEquals("", cleanSynopsisText("Read manga and manhwa online for free"))
        assertEquals("", cleanSynopsisText("Read the latest manhwa online in high quality"))
        assertTrue(isGenericSiteSlogan("Read manga, manhwa, and manhua online for free."))
        assertFalse(isGenericSiteSlogan("Welcome to Demon School!"))
        assertEquals(
            "If I am fated to die, then I'll just twist said fate and survive.",
            cleanSynopsisText("<p>If I am fated to die, then I&#x27;ll just twist said fate and survive.</p>")
        )
    }

    @Test
    fun cleanChapterSubtitleAndTimestamp_stripsRelativeDatesAndBadges() {
        val now = 1_798_300_000_000L
        val (sub1, ts1) = cleanChapterSubtitleAndTimestamp("(S2 End) 1 day ago", nowMs = now)
        assertEquals("(S2 End)", sub1)
        assertEquals(now - 86_400_000L, ts1)

        val (sub2, ts2) = cleanChapterSubtitleAndTimestamp("last week", nowMs = now)
        assertEquals("", sub2)
        assertEquals(now - 7L * 86_400_000L, ts2)

        val (sub3, ts3) = cleanChapterSubtitleAndTimestamp("Chapter 48 6 days", nowMs = now)
        assertEquals("Chapter 48", sub3)
        assertEquals(now - 6L * 86_400_000L, ts3)

        val (sub4, ts4) = cleanChapterSubtitleAndTimestamp("Chapter 20 New", nowMs = now)
        assertEquals("Chapter 20", sub4)
        assertEquals(0L, ts4)
    }

    @Test
    fun cleanAsuraSlug_stripsRotatingHexSuffix() {
        assertEquals("a-villains-will-to-survive", cleanAsuraSlug("a-villains-will-to-survive-6e0e08db"))
        assertEquals("a-villains-will-to-survive", cleanAsuraSlug("a-villains-will-to-survive?ref=home"))
    }

    @Test
    fun lockDetectors_catchPermanentCoinsAndHtmlLockSignals() {
        val lockedJson = JSONObject()
            .put("isPermanentlyLocked", true)
            .put("price", 100)
        val jsonInfo = detectChapterLock(lockedJson)
        assertTrue(jsonInfo.isLocked)
        assertEquals(100, jsonInfo.coinPrice)
        assertEquals("100 koin", jsonInfo.reason)

        val htmlInfo = detectHtmlChapterLock(
            anchorHtml = """<a href="/comics/foo/chapter/77"><svg class="lucide-lock"></svg><span>Early Access</span></a>""",
            anchorText = "Chapter 77 Early Access"
        )
        assertTrue(htmlInfo.isLocked)
        assertEquals("Akses awal", htmlInfo.reason)
    }

    @Test
    fun detailScreen_decodesCachedTitleHidesSloganAndShowsPaidChapterBadge() {
        val now = System.currentTimeMillis()
        val cachedItem = ManhwaItem(
            id = "m_villain",
            title = "A Villain&#x27;s Will to Survive",
            synopsis = "Read manga and manhwa online for free",
            sourceNames = listOf("Asurascan"),
            totalChapters = 77L
        )
        val chapters = listOf(
            ChapterSummary(
                id = "ch_77",
                manhwaId = "m_villain",
                number = 77.0,
                title = "(S2 End) 1 day ago",
                sourceName = "Asurascan",
                publishedAtMillis = now,
                isLocked = true,
                coinPrice = 0,
                lockReason = "Berbayar"
            ),
            ChapterSummary(
                id = "ch_76",
                manhwaId = "m_villain",
                number = 76.0,
                title = "last week",
                sourceName = "Asurascan",
                publishedAtMillis = now,
                isLocked = false
            )
        )

        composeRule.setContent {
            MaterialTheme {
                DetailScreen(
                    manhwa = cachedItem,
                    chapters = chapters,
                    resumePos = null,
                    onBack = {},
                    onLoadDetail = {},
                    onToggleFavorite = {},
                    onStartOrResumeReader = { _, _ -> },
                    onDownloadChapter = { _, _ -> },
                    onDeleteManhwa = {},
                    synopsisLoading = true
                )
            }
        }

        // Decoded HTML entity in wrapping title + clean chapter count underneath
        composeRule.onNodeWithText("A Villain's Will to Survive", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("77 ch", substring = true)
            .assertIsDisplayed()
        // Generic slogan must NOT appear; loading indicator shows instead
        composeRule.onNodeWithText("Read manga and manhwa online for free").assertDoesNotExist()
        composeRule.onNodeWithText("Loading synopsis...").performScrollTo().assertIsDisplayed()
        // Paid chapter remains visible with Berbayar badge & clean subtitle (no "1 day ago" leak)
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("chapter_row_ch_77"))
        composeRule.onNodeWithTag("chapter_row_ch_77").assertIsDisplayed()
        composeRule.onNodeWithTag("chapter_locked_badge_ch_77", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("(S2 End)", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("(S2 End) 1 day ago", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("last week", useUnmergedTree = true).assertDoesNotExist()
    }
}
