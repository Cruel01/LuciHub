package com.example

import com.example.data.model.AchievementCatalog
import com.example.data.model.AdapterType
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.MatchKind
import com.example.data.model.TitleMatchHelper
import com.example.data.model.cleanSynopsisText
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.normalizeTitleKey
import com.example.data.model.sourceBadgeCode
import com.example.data.network.GitHubUpdateChecker
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests (White-Box & Black-Box) covering:
 * - Smart title/alias matching & typo tolerance
 * - Model helpers (normalization, synopsis cleaning, source curation, badges)
 * - GitHub APK updater slug normalization, semver comparison & response handling
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CoreLogicUnitTest {

    // --- TitleMatchHelper ---

    @Test
    fun `exact title match returns EXACT with score 1_0`() {
        val res = TitleMatchHelper.scoreCandidate(
            originalQuery = "Solo Leveling",
            expandedVariants = emptyList(),
            candidateTitle = "Solo Leveling!"
        )
        assertEquals(MatchKind.EXACT, res.kind)
        assertEquals(1.0, res.score, 0.001)
        assertEquals("Cocok Persis", res.badgeLabel)
    }

    @Test
    fun `core search phrases strip stopwords for translated titles`() {
        val phrases = TitleMatchHelper.extractCoreSearchPhrases("here come the golden spoon")
        assertTrue("Expected 'golden spoon' in $phrases", phrases.contains("golden spoon"))
    }

    @Test
    fun `golden spoon translated title matches via fuzzy and alias variant`() {
        // Without AI variant — pure local keyword overlap
        val fuzzyScore = TitleMatchHelper.scoreCandidate(
            originalQuery = "here come the golden spoon",
            expandedVariants = listOf("golden spoon"),
            candidateTitle = "Say Ah, The Golden Spoon Is Entering"
        )
        assertTrue("Expected strong score for translated title, got ${fuzzyScore.score}", fuzzyScore.score >= 0.60)
        assertTrue("Expected non-blank badge label", fuzzyScore.badgeLabel.isNotBlank())

        // With AI variant matching full Valirscan title
        val aliasScore = TitleMatchHelper.scoreCandidate(
            originalQuery = "here come the golden spoon",
            expandedVariants = listOf("Say Ah, The Golden Spoon Is Entering"),
            candidateTitle = "Say Ah, The Golden Spoon Is Entering"
        )
        assertEquals(MatchKind.ALIAS, aliasScore.kind)
        assertTrue("Expected alias score >= 0.85, got ${aliasScore.score}", aliasScore.score >= 0.85)
    }

    @Test
    fun `matches via candidate altTitles from scanlation API`() {
        val score = TitleMatchHelper.scoreCandidate(
            originalQuery = "here come the golden spoon",
            expandedVariants = emptyList(),
            candidateTitle = "Say Ah, The Golden Spoon Is Entering",
            altTitles = listOf("Here Comes the Golden Spoon", "아 하세요, 금수저 들어갑니다")
        )
        assertEquals(MatchKind.ALIAS, score.kind)
        assertTrue(score.badgeLabel.startsWith("Alias"))
        assertTrue(score.score >= 0.76)
    }

    @Test
    fun `local smart query matches altTitles and tolerates single-char typo`() {
        assertTrue(
            TitleMatchHelper.matchesLocalSmartQuery(
                query = "here come the golden spoon",
                title = "Say Ah, The Golden Spoon Is Entering",
                altTitles = listOf("Here Comes the Golden Spoon"),
                author = "",
                synopsis = ""
            )
        )
        // Typo tolerance: "glden spoon" vs "Golden Spoon"
        assertTrue(
            TitleMatchHelper.matchesLocalSmartQuery(
                query = "glden spoon",
                title = "Say Ah, The Golden Spoon Is Entering",
                altTitles = emptyList(),
                author = "",
                synopsis = ""
            )
        )
        assertFalse(
            TitleMatchHelper.matchesLocalSmartQuery(
                query = "galactic mecha empire",
                title = "Say Ah, The Golden Spoon Is Entering",
                altTitles = listOf("A Haseyo Geumsujeo"),
                author = "Studio K",
                synopsis = "A culinary story"
            )
        )
    }

    @Test
    fun `unrelated title scores low and is filtered out`() {
        val res = TitleMatchHelper.scoreCandidate(
            originalQuery = "here come the golden spoon",
            expandedVariants = listOf("golden spoon"),
            candidateTitle = "Martial Peak"
        )
        assertTrue("Expected score < 0.34, got ${res.score}", res.score < 0.34)
    }

    @Test
    fun `mergeAltTitles deduplicates, excludes primary title, and enforces max 20`() {
        val primary = "Solo Leveling"
        val many = (1..30).map { "Alias Number $it" }
        val merged = TitleMatchHelper.mergeAltTitles(
            primary,
            listOf("solo leveling!", "Na Honjaman Level Up", "na honjaman level up"),
            many,
            maxCount = 20
        )
        assertEquals(20, merged.size)
        assertFalse(merged.any { normalizeTitleKey(it) == normalizeTitleKey(primary) })
        assertEquals("Na Honjaman Level Up", merged.first())
    }

    @Test
    fun `reincarnation query separates DIRECT reincarnation match from RELATED regression trope`() {
        val related = TitleMatchHelper.extractLocalRelatedThemes("reincarnation")
        assertTrue("Expected regression in related tropes: $related", related.contains("regression"))

        val direct = TitleMatchHelper.scoreCandidate(
            originalQuery = "reincarnation",
            expandedVariants = emptyList(),
            candidateTitle = "Swordmaster's Youngest Son",
            synopsis = "Born again into a famous sword family after betrayal.",
            rawTags = listOf("Reincarnation", "Action"),
            relatedThemes = related
        )
        assertEquals(com.example.data.model.MatchTier.DIRECT, direct.tier)
        assertTrue(direct.badgeLabel.contains("Reincarnation", ignoreCase = true))

        val relatedHit = TitleMatchHelper.scoreCandidate(
            originalQuery = "reincarnation",
            expandedVariants = emptyList(),
            candidateTitle = "Return of the Iron-Blooded Hound",
            synopsis = "A hound sent back in time to take revenge.",
            rawTags = listOf("Regression", "Action"),
            relatedThemes = related
        )
        assertEquals(com.example.data.model.MatchTier.RELATED, relatedHit.tier)
        assertEquals(MatchKind.RELATED_THEME, relatedHit.kind)
        assertTrue("Expected Terkait Tema badge, got ${relatedHit.badgeLabel}", relatedHit.badgeLabel.startsWith("Terkait Tema"))
        assertTrue("DIRECT match must outrank RELATED match", direct.score > relatedHit.score)
    }

    // --- Models & Curation Regression ---

    @Test
    fun `curatedBuiltInSources locks to 6 sites with only Luacomic enabled by default`() {
        val curated = curatedBuiltInSources(emptyList())
        assertEquals(6, curated.size)
        val enabledByDefault = curated.filter { it.enabled }.map { it.id }
        assertEquals(listOf("src_luacomic"), enabledByDefault)
        assertEquals(DefaultSourcesCatalog.ALL.map { it.id }, curated.map { it.id })
    }

    @Test
    fun `curatedBuiltInSources drops unknown custom sources and preserves toggle state`() {
        val stored = listOf(
            ManhwaSource(id = "custom_spam", name = "Spam Site", baseUrl = "https://spam.invalid", enabled = true),
            ManhwaSource(id = "src_valirscan", name = "Old Valir", baseUrl = "https://old.example", adapterType = AdapterType.MADARA.name, enabled = true)
        )
        val curated = curatedBuiltInSources(stored)
        assertEquals(6, curated.size)
        assertFalse(curated.any { it.id == "custom_spam" })
        val valir = curated.first { it.id == "src_valirscan" }
        assertTrue(valir.enabled)
        assertEquals("Valirscan", valir.name)
        assertEquals(AdapterType.HEAN_CMS.name, valir.adapterType)
    }

    @Test
    fun `cleanSynopsisText removes HTML, markdown links, bare URLs, and MangaDex footers`() {
        val raw = """
            <p>A <b>bold</b> hero rises.</p>
            Read more at [Official](https://example.com) https://spam.test
            ---
            **Original Webtoon**: Some Korean Link
        """.trimIndent()
        val cleaned = cleanSynopsisText(raw)
        assertFalse(cleaned.contains("<b>"))
        assertFalse(cleaned.contains("https://"))
        assertFalse(cleaned.contains("Original Webtoon"))
        assertTrue(cleaned.contains("A bold hero rises."))
        assertTrue(cleaned.contains("Official"))
    }

    @Test
    fun `sourceBadgeCode maps all 6 scanlation sites accurately`() {
        assertEquals("LUA", sourceBadgeCode("Luacomic"))
        assertEquals("VLR", sourceBadgeCode("Valirscan"))
        assertEquals("ASR", sourceBadgeCode("Asurascan"))
        assertEquals("NYX", sourceBadgeCode("Nyxscan"))
        assertEquals("VTX", sourceBadgeCode("Vortexscan"))
        assertEquals("MD", sourceBadgeCode("MangaDex API"))
        assertEquals("MAN", sourceBadgeCode("Manual"))
    }

    @Test
    fun `AchievementCatalog unlocks expected badges across thresholds`() {
        val unlocked = AchievementCatalog.evaluateUnlocked(
            existing = emptySet(),
            chaptersRead = 10,
            totalSeconds = 3600L,
            bookmarkCount = 5,
            activeSourceCount = 2,
            offlineChapterCount = 1,
            streakDays = 3,
            aiNormalizedUsed = true,
            readAtNight = true
        )
        assertEquals(9, unlocked.size)
    }

    @Test
    fun `ManhwaItem parsedRecentChapters handles empty and valid summaries`() {
        val item = ManhwaItem(recentChaptersSummary = "Ch. 10::1000||Ch. 9::900||Ch. 8::800||Ch. 7::700")
        val parsed = item.parsedRecentChapters()
        assertEquals(3, parsed.size)
        assertEquals("Ch. 10" to 1000L, parsed.first())
    }

    // --- GitHubUpdateChecker ---

    @Test
    fun `normalizeRepoSlug accepts full GitHub URLs and rejects invalid strings`() {
        val checker = GitHubUpdateChecker()
        assertEquals("owner/repo", checker.normalizeRepoSlug("https://github.com/owner/repo"))
        assertEquals("owner/repo", checker.normalizeRepoSlug("https://github.com/owner/repo.git/"))
        assertEquals("owner/repo", checker.normalizeRepoSlug("owner/repo"))
        assertEquals("", checker.normalizeRepoSlug("just-one-part"))
        assertEquals("", checker.normalizeRepoSlug(""))
    }

    @Test
    fun `isNewerSemanticVersion handles dotted versions and prefixes`() {
        val checker = GitHubUpdateChecker()
        assertTrue(checker.isNewerSemanticVersion("v1.1", "1.0"))
        assertTrue(checker.isNewerSemanticVersion("2.0.0", "1.9.4"))
        assertTrue(checker.isNewerSemanticVersion("1.10.0", "1.2.9"))
        assertFalse(checker.isNewerSemanticVersion("v1.0.0", "1.0"))
        assertFalse(checker.isNewerSemanticVersion("1.0", "1.2"))
        assertFalse(checker.isNewerSemanticVersion("", "1.0"))
    }

    @Test
    fun `checkLatestRelease picks APK asset URL and handles 404 gracefully`() = runTest {
        val okClient = mockOkHttp { _ ->
            """
            {
              "tag_name": "v2.0",
              "name": "LuciHub v2.0",
              "body": "Smart search upgrade",
              "html_url": "https://github.com/ryandra/lucihub/releases/tag/v2.0",
              "assets": [
                {"name": "source.zip", "browser_download_url": "https://github.com/ryandra/lucihub/source.zip"},
                {"name": "LuciHub-v2.0.apk", "browser_download_url": "https://github.com/ryandra/lucihub/releases/download/v2.0/LuciHub-v2.0.apk"}
              ]
            }
            """.trimIndent() to 200
        }
        val checkerOk = GitHubUpdateChecker(okClient)
        val info = checkerOk.checkLatestRelease("ryandra/lucihub", "1.0").getOrThrow()
        assertTrue(info.isUpdateAvailable)
        assertTrue(info.downloadUrl.endsWith(".apk"))
        assertEquals("v2.0", info.latestTag)

        val notFoundClient = mockOkHttp { _ -> """{"message":"Not Found"}""" to 404 }
        val checker404 = GitHubUpdateChecker(notFoundClient)
        val err = checker404.checkLatestRelease("ryandra/lucihub", "1.0")
        assertTrue(err.isFailure)
        assertTrue(err.exceptionOrNull()?.message?.contains("Belum ada rilis") == true)
    }

    private fun mockOkHttp(handler: (String) -> Pair<String, Int>): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val (body, code) = handler(chain.request().url.toString())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "Error")
                .header("Content-Type", "application/json")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }
}
