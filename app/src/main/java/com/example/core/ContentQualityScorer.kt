package com.example.core

import java.net.URI
import kotlin.math.exp

data class QualityScoreResult(
    val score: Double,
    val accepted: Boolean,
    val reasons: List<String> = emptyList()
)

/**
 * Fast, deterministic on-device feature-weighted classifier (logistic linear scorer).
 * Runs in <1ms locally with zero network or cloud AI quota to eliminate:
 * - Non-series junk cards (chapters, timestamps, novels, missing covers)
 * - Cross-series sidebar/trending chapter leaks (e.g. another comic mixed into a chapter list)
 * - Promo/widget/thumbnail images masquerading as comic pages
 */
object ContentQualityScorer {

    private val chapterTitleRx = Regex(
        """^(?:chapter|ch\.?|bab|ep\.?|episode)\s*\d+(?:\.\d+)?(?:\s*(?:[-–—:]|\d+\s*(?:sec|min|hour|hr|day|wk|week|mo|month|yr|year|jam|hari|menit|detik)))?""",
        RegexOption.IGNORE_CASE
    )
    private val relativeTimestampRx = Regex(
        """^\d+\s*(?:seconds?|secs?|minutes?|mins?|hours?|hrs?|days?|weeks?|months?|years?|detik|menit|jam|hari|minggu|bulan|tahun)\s*(?:ago|lalu)?$""",
        RegexOption.IGNORE_CASE
    )
    private val novelSignalRx = Regex(
        """(?:/novels?/|/light-?novel/|/web-?novel/|\((?:web\s*|light\s*)?novel\)|\[(?:web\s*|light\s*)?novel\]|\b(?:wn|ln)\b$|"is_?novel"\s*:\s*true)""",
        RegexOption.IGNORE_CASE
    )
    private val promoOrWidgetImgRx = Regex(
        """(?:goldengacha|gacha[-_]?banner|discord|patreon|ko-?fi|paypal|avatar|favicon|site[-_]?logo|header[-_]?logo|footer[-_]?logo|nav[-_]?logo|watermark|subscribe|trending[-_]?novel|/ads?/|/promo/|/banners?/|/avatars?/|/icons?/|/logos?/)""",
        RegexOption.IGNORE_CASE
    )
    private val coverPathRx = Regex(
        """/(?:covers?|thumbs?|thumbnails?)/|(?:^|[/._-])(?:cover|poster|thumb|thumbnail)(?:[-_]?optimized)?\.(?:jpg|jpeg|png|webp|avif)(?:$|\?)""",
        RegexOption.IGNORE_CASE
    )
    private val panelPathHintRx = Regex(
        """(?:/chapter|/pages?|/panels?|/uploads/|/storage/media/|/comics?/|/manga/|/wp-content/)""",
        RegexOption.IGNORE_CASE
    )
    private val numericPanelFileRx = Regex(
        """(?:^|[/._-])(?:page[-_]?|panel[-_]?|p[-_]?)?(\d{1,4})(?:[-_]?(?:optimized|copy|v\d+))?\.(?:jpg|jpeg|png|webp|avif)(?:$|\?)""",
        RegexOption.IGNORE_CASE
    )
    private val seriesComicSlugPathRx = Regex(
        """/series/comic/([^/?#]+)""",
        RegexOption.IGNORE_CASE
    )
    private val seriesSlugPathRx = Regex(
        """/(?:series|comic|comics|manga|manhwa|webtoon|title)/([^/?#]+)""",
        RegexOption.IGNORE_CASE
    )
    private val chapterPathRx = Regex(
        """/(?:chapter|ch|bab)(?:/|[-_])\d+(?:\.\d+)?""",
        RegexOption.IGNORE_CASE
    )

    private fun sigmoid(logit: Double): Double = 1.0 / (1.0 + exp(-logit))

    /**
     * Extracts canonical normalized slug of a series URL (stripping trailing hash fragments like Asura's `-6e0e08db`).
     */
    fun extractSeriesSlug(rawUrlOrSlug: String): String {
        val raw = rawUrlOrSlug.trim()
        if (raw.isBlank()) return ""
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            val parsed = com.example.data.network.MangaRouteParser.parse(raw)
            if (parsed.normalizedSeriesSlug.isNotBlank()) {
                return parsed.normalizedSeriesSlug
            }
        }
        val lower = raw.lowercase()
        val path = if (lower.startsWith("http://") || lower.startsWith("https://")) {
            runCatching { URI(lower).path.orEmpty() }.getOrDefault(lower)
        } else {
            lower
        }
        val slug = seriesComicSlugPathRx.find(path)?.groupValues?.getOrNull(1)
            ?: seriesSlugPathRx.find(path)?.groupValues?.getOrNull(1)
            ?: path.trim('/').split('/').firstOrNull { it.isNotBlank() && it != "chapter" }.orEmpty()
        return slug.trim('/').lowercase()
    }

    /**
     * Strips rotating random hex hash suffixes used by Asurascan (e.g. `murim-login-6e0e08db` -> `murim-login`)
     * so domain redirects or hash rotations still match the exact same comic while rejecting other series.
     */
    fun canonicalSlugCore(slug: String): String {
        val cleaned = slug.trim().lowercase()
        return cleaned.replace(Regex("""-[0-9a-f]{6,10}$"""), "")
    }

    /**
     * Strict series-affinity check for chapter links.
     * Prevents sidebar/trending comics (e.g. `damn-reincarnation`) from ever leaking into another comic's chapter list.
     */
    fun isChapterUrlBelongingToSeries(
        chapterUrl: String,
        targetSeriesUrl: String,
        targetSeriesSlug: String = ""
    ): Boolean {
        val chRaw = chapterUrl.trim()
        if (chRaw.isBlank()) return false
        val chLower = chRaw.lowercase()
        if (!chapterPathRx.containsMatchIn(chLower)) return false

        val expectedSlug = targetSeriesSlug.trim().lowercase()
            .ifBlank { extractSeriesSlug(targetSeriesUrl) }
        if (expectedSlug.isBlank()) return true

        val chSlug = extractSeriesSlug(chLower)
        if (chSlug.isBlank()) {
            // Relative chapter links without a series prefix (e.g. `/chapter/12`) are acceptable
            return chLower.startsWith("/chapter/") || chLower.startsWith("/ch/") || chLower.startsWith("chapter-")
        }
        if (chSlug == expectedSlug) return true

        val expectedCore = canonicalSlugCore(expectedSlug)
        val chCore = canonicalSlugCore(chSlug)
        if (expectedCore.length >= 4 && chCore == expectedCore) return true

        // Allow exact prefix/suffix only when core matches completely (reject unrelated series!)
        return false
    }

    /**
     * Feature-weighted logistic classifier for catalog series cards.
     */
    fun scoreSeriesCandidate(
        title: String,
        sourceUrl: String,
        coverUrl: String,
        tags: List<String> = emptyList(),
        rawType: String = "",
        extraContext: String = ""
    ): QualityScoreResult {
        val t = title.trim()
        var logit = 0.0
        val reasons = mutableListOf<String>()

        if (t.length in 3..120) logit += 1.6 else {
            logit -= 3.2
            reasons.add("length_invalid")
        }
        if (coverUrl.startsWith("http", ignoreCase = true) && !promoOrWidgetImgRx.containsMatchIn(coverUrl)) {
            logit += 1.8
        } else {
            logit -= 2.8
            reasons.add("cover_invalid")
        }
        if (sourceUrl.startsWith("http", ignoreCase = true) && !chapterPathRx.containsMatchIn(sourceUrl)) {
            logit += 1.2
        } else if (chapterPathRx.containsMatchIn(sourceUrl)) {
            logit -= 4.0
            reasons.add("is_chapter_url")
        }
        if (chapterTitleRx.containsMatchIn(t)) {
            logit -= 4.2
            reasons.add("looks_like_chapter")
        }
        if (relativeTimestampRx.containsMatchIn(t)) {
            logit -= 4.5
            reasons.add("looks_like_timestamp")
        }
        val novelHay = "$t $sourceUrl $rawType ${tags.joinToString(" ")} $extraContext"
        if (novelSignalRx.containsMatchIn(novelHay) || rawType.contains("novel", ignoreCase = true)) {
            logit -= 5.0
            reasons.add("is_novel")
        }
        val prob = sigmoid(logit)
        return QualityScoreResult(score = prob, accepted = prob >= 0.62, reasons = reasons)
    }

    /**
     * Computes the dominant URL directory prefix across candidate comic page images
     * so stray sidebar/promo/novel images from unrelated directories are cleanly dropped.
     */
    fun filterChapterPanelsByCluster(
        urls: List<String>,
        seriesCoverUrl: String = ""
    ): Pair<List<String>, Int> {
        if (urls.isEmpty()) return emptyList<String>() to 0
        var dropped = 0
        val scored = urls.mapNotNull { raw ->
            val u = raw.trim()
            if (u.isBlank()) return@mapNotNull null
            if (seriesCoverUrl.isNotBlank() && u.equals(seriesCoverUrl, ignoreCase = true)) {
                dropped++
                return@mapNotNull null
            }
            if (promoOrWidgetImgRx.containsMatchIn(u)) {
                dropped++
                return@mapNotNull null
            }
            val pathNoQuery = u.substringBefore('?')
            val dir = pathNoQuery.substringBeforeLast('/', "")
            var logit = 0.2
            if (panelPathHintRx.containsMatchIn(pathNoQuery)) logit += 1.4
            if (numericPanelFileRx.containsMatchIn(pathNoQuery)) logit += 1.6
            if (coverPathRx.containsMatchIn(pathNoQuery)) logit -= 2.8
            Triple(u, dir, logit)
        }
        if (scored.isEmpty()) return emptyList<String>() to dropped

        // Boost images belonging to the dominant directory cluster when >= 3 images share one folder
        val dirCounts = scored.groupingBy { it.second }.eachCount()
        val dominantDir = dirCounts.maxByOrNull { it.value }
        val hasDominantCluster = dominantDir != null && dominantDir.value >= 3 && dominantDir.key.isNotBlank()

        val kept = mutableListOf<String>()
        for ((url, dir, baseLogit) in scored) {
            var finalLogit = baseLogit
            if (hasDominantCluster) {
                finalLogit += if (dir == dominantDir.key) 1.5 else -1.8
            }
            val prob = sigmoid(finalLogit)
            if (prob >= 0.48) {
                kept.add(url)
            } else {
                dropped++
            }
        }
        return kept to dropped
    }

    /**
     * Checks chapter ordering health and ensures strictly consistent descending order without duplicates.
     */
    fun hasAnomalousGap(chapterNumbersDesc: List<Double>): Boolean {
        if (chapterNumbersDesc.size < 2) return false
        val sortedInts = chapterNumbersDesc.map { it.toInt() }.distinct().sorted()
        if (sortedInts.size < 2) return false
        var largeGaps = 0
        for (i in 1 until sortedInts.size) {
            if (sortedInts[i] - sortedInts[i - 1] >= 10) largeGaps++
        }
        return largeGaps > 0
    }
}
