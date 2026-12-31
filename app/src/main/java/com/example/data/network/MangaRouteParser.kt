package com.example.data.network

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

enum class RouteType {
    SERIES,
    CHAPTER,
    READER,
    CATALOG,
    UNKNOWN
}

data class ParsedMangaRoute(
    val routeType: RouteType,
    val normalizedHost: String,
    val origin: String,
    val rawUrl: String,
    val canonicalSeriesUrl: String = "",
    val canonicalChapterUrl: String = "",
    val rawSeriesSlug: String = "",
    val normalizedSeriesSlug: String = "",
    val rawChapterSlug: String = "",
    val chapterNumberHint: Double? = null,
    val apiIdentifier: String = "",
    val seriesType: String = "",
    val isNovel: Boolean = false
)

object MangaRouteParser {
    private val genericSeriesPrefixes = setOf(
        "series", "comic", "comics", "manga", "manhwa", "webtoon", "title"
    )
    private val catalogRoots = setOf(
        "series", "comic", "comics", "manga", "manhwa", "webtoon", "search", "genres", "genre", "tags", "tag", "latest", "browse", "catalog"
    )
    private val chapterKeywords = setOf("chapter", "ch", "bab")
    private val mangaDexUuidRx = Regex(
        """^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$""",
        RegexOption.IGNORE_CASE
    )
    private val chapterNumberHintRx = Regex(
        """(?:^|(?:chapter|ch|bab)[-_/\s]*)(\d+(?:\.\d+)?)""",
        RegexOption.IGNORE_CASE
    )
    private val exactNumberRx = Regex("""^(\d+(?:\.\d+)?)$""")
    private val asuraHashSuffixRx = Regex("""-[0-9a-f]{6,10}$""", RegexOption.IGNORE_CASE)

    fun cleanAsuraSlug(slug: String): String =
        slug.trim().replace(asuraHashSuffixRx, "")

    /**
     * Decodes percent-encoded bytes (%XX) in a single URL path segment ONCE without converting '+' to space.
     * Invalid % sequences are preserved literally.
     */
    fun decodePathSegmentOnce(rawSegment: String): String {
        if (!rawSegment.contains('%')) return rawSegment
        val bytes = ByteArrayOutputStream(rawSegment.length)
        var i = 0
        while (i < rawSegment.length) {
            val ch = rawSegment[i]
            if (ch == '%' && i + 2 < rawSegment.length) {
                val hi = Character.digit(rawSegment[i + 1], 16)
                val lo = Character.digit(rawSegment[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    bytes.write((hi shl 4) + lo)
                    i += 3
                    continue
                }
            }
            val encoded = ch.toString().toByteArray(StandardCharsets.UTF_8)
            bytes.write(encoded)
            i++
        }
        return String(bytes.toByteArray(), StandardCharsets.UTF_8)
    }

    fun normalizeHost(rawHost: String?): String =
        rawHost.orEmpty().trim().lowercase().removePrefix("www.")

    fun extractChapterNumberHint(rawChapterSlug: String): Double? {
        val decoded = decodePathSegmentOnce(rawChapterSlug.trim())
        if (decoded.isBlank()) return null
        exactNumberRx.find(decoded)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { return it }
        return chapterNumberHintRx.find(decoded)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    fun isValirHost(normalizedHost: String): Boolean =
        normalizedHost == "valirscans.org" || normalizedHost.endsWith(".valirscans.org")

    fun isAsuraHost(normalizedHost: String): Boolean =
        normalizedHost == "asurascans.com" || normalizedHost.endsWith(".asurascans.com") ||
            normalizedHost == "asuracomic.net" || normalizedHost.endsWith(".asuracomic.net")

    fun isLuaHost(normalizedHost: String): Boolean =
        normalizedHost == "luacomic.org" || normalizedHost.endsWith(".luacomic.org")

    fun isNyxHost(normalizedHost: String): Boolean =
        normalizedHost == "nyxscans.com" || normalizedHost.endsWith(".nyxscans.com")

    fun isVortexHost(normalizedHost: String): Boolean =
        normalizedHost == "vortexscans.org" || normalizedHost.endsWith(".vortexscans.org")

    fun isMangaDexHost(normalizedHost: String): Boolean =
        normalizedHost == "mangadex.org" || normalizedHost.endsWith(".mangadex.org")

    /**
     * Parses a manga/manhwa URL using host + recognized path patterns while preserving:
     * - raw encoded path segments (splits on '/' BEFORE decoding, so %2F never splits a slug)
     * - exact capitalization of rawSeriesSlug and rawChapterSlug
     * - non-numeric chapter slugs (e.g. prologue, chapter-12, extra-1)
     * - AsuraScan 8-hex suffix in canonical URLs
     */
    fun parse(rawUrl: String): ParsedMangaRoute {
        val cleanedInput = rawUrl.trim().substringBefore('#')
        val uri = runCatching { URI(cleanedInput) }.getOrNull()
            ?: return ParsedMangaRoute(
                routeType = RouteType.UNKNOWN,
                normalizedHost = "",
                origin = "",
                rawUrl = cleanedInput
            )
        val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" }
            ?: return ParsedMangaRoute(
                routeType = RouteType.UNKNOWN,
                normalizedHost = "",
                origin = "",
                rawUrl = cleanedInput
            )
        val rawHost = uri.host?.trim().orEmpty()
        if (rawHost.isBlank()) {
            return ParsedMangaRoute(
                routeType = RouteType.UNKNOWN,
                normalizedHost = "",
                origin = "",
                rawUrl = cleanedInput
            )
        }
        val normalizedHost = normalizeHost(rawHost)
        val portPart = if (uri.port > 0 && ((scheme == "http" && uri.port != 80) || (scheme == "https" && uri.port != 443))) {
            ":${uri.port}"
        } else ""
        val canonicalHost = if (isAsuraHost(normalizedHost) || isValirHost(normalizedHost) ||
            isLuaHost(normalizedHost) || isNyxHost(normalizedHost) || isVortexHost(normalizedHost) ||
            isMangaDexHost(normalizedHost)
        ) {
            normalizedHost
        } else {
            rawHost.lowercase()
        }
        val origin = "$scheme://$canonicalHost$portPart"
        val rawPath = uri.rawPath.orEmpty().trimEnd('/')
        val rawSegments = rawPath.split('/').filter { it.isNotBlank() }
        val lowerDecodedSegments = rawSegments.map { decodePathSegmentOnce(it).lowercase() }

        if (rawSegments.isEmpty()) {
            return ParsedMangaRoute(
                routeType = RouteType.CATALOG,
                normalizedHost = normalizedHost,
                origin = origin,
                rawUrl = cleanedInput
            )
        }

        val firstLower = lowerDecodedSegments[0]

        // 1. MangaDex official routes (/title/{uuid} and /chapter/{uuid})
        if (isMangaDexHost(normalizedHost)) {
            return when {
                firstLower == "title" && rawSegments.size >= 2 -> {
                    val rawId = rawSegments[1]
                    val decodedId = decodePathSegmentOnce(rawId)
                    val apiId = if (mangaDexUuidRx.matches(decodedId)) decodedId.lowercase() else decodedId
                    ParsedMangaRoute(
                        routeType = RouteType.SERIES,
                        normalizedHost = normalizedHost,
                        origin = origin,
                        rawUrl = cleanedInput,
                        canonicalSeriesUrl = "$origin/title/$rawId",
                        rawSeriesSlug = rawId,
                        normalizedSeriesSlug = decodedId.lowercase(),
                        apiIdentifier = apiId
                    )
                }
                firstLower == "chapter" && rawSegments.size >= 2 -> {
                    val rawChId = rawSegments[1]
                    val decodedChId = decodePathSegmentOnce(rawChId)
                    ParsedMangaRoute(
                        routeType = RouteType.CHAPTER,
                        normalizedHost = normalizedHost,
                        origin = origin,
                        rawUrl = cleanedInput,
                        canonicalChapterUrl = "$origin/chapter/$rawChId",
                        rawChapterSlug = rawChId,
                        chapterNumberHint = null,
                        apiIdentifier = if (mangaDexUuidRx.matches(decodedChId)) decodedChId.lowercase() else decodedChId
                    )
                }
                else -> ParsedMangaRoute(
                    routeType = RouteType.CATALOG,
                    normalizedHost = normalizedHost,
                    origin = origin,
                    rawUrl = cleanedInput
                )
            }
        }

        // 2. Explicit /read/... reader route (NEVER treated as a generic SERIES page)
        if (firstLower == "read") {
            val rawSeries = rawSegments.getOrNull(1).orEmpty()
            val rawChapter = when {
                rawSegments.size >= 4 && lowerDecodedSegments[2] in chapterKeywords -> rawSegments[3]
                rawSegments.size >= 3 -> rawSegments[2]
                else -> ""
            }
            return ParsedMangaRoute(
                routeType = RouteType.READER,
                normalizedHost = normalizedHost,
                origin = origin,
                rawUrl = cleanedInput,
                canonicalChapterUrl = "$origin/${rawSegments.joinToString("/")}",
                rawSeriesSlug = rawSeries,
                normalizedSeriesSlug = decodePathSegmentOnce(rawSeries).lowercase(),
                rawChapterSlug = rawChapter,
                chapterNumberHint = extractChapterNumberHint(rawChapter),
                apiIdentifier = decodePathSegmentOnce(rawSeries)
            )
        }

        // 3. ValirScan routes: /series/comic/{slug} and /series/novel/{slug} (plus legacy /series/{slug} & /comics/{slug})
        if (isValirHost(normalizedHost)) {
            if (firstLower == "series" && rawSegments.size >= 2) {
                val segmentType = lowerDecodedSegments[1]
                if (segmentType == "comic" || segmentType == "comics" || segmentType == "novel" || segmentType == "novels") {
                    val normalizedType = if (segmentType.startsWith("novel")) "novel" else "comic"
                    val isNovelRoute = normalizedType == "novel"
                    return if (rawSegments.size >= 3) {
                        val rawSlug = rawSegments[2]
                        val decodedSlug = decodePathSegmentOnce(rawSlug)
                        val seriesUrl = "$origin/series/$normalizedType/$rawSlug"
                        when {
                            rawSegments.size >= 5 && lowerDecodedSegments[3] in chapterKeywords -> {
                                val rawCh = rawSegments[4]
                                ParsedMangaRoute(
                                    routeType = RouteType.CHAPTER,
                                    normalizedHost = normalizedHost,
                                    origin = origin,
                                    rawUrl = cleanedInput,
                                    canonicalSeriesUrl = seriesUrl,
                                    canonicalChapterUrl = "$seriesUrl/chapter/$rawCh",
                                    rawSeriesSlug = rawSlug,
                                    normalizedSeriesSlug = decodedSlug.lowercase(),
                                    rawChapterSlug = rawCh,
                                    chapterNumberHint = extractChapterNumberHint(rawCh),
                                    apiIdentifier = decodedSlug,
                                    seriesType = normalizedType,
                                    isNovel = isNovelRoute
                                )
                            }
                            rawSegments.size == 4 && lowerDecodedSegments[3].startsWith("chapter") -> {
                                val rawCh = rawSegments[3]
                                ParsedMangaRoute(
                                    routeType = RouteType.CHAPTER,
                                    normalizedHost = normalizedHost,
                                    origin = origin,
                                    rawUrl = cleanedInput,
                                    canonicalSeriesUrl = seriesUrl,
                                    canonicalChapterUrl = "$seriesUrl/$rawCh",
                                    rawSeriesSlug = rawSlug,
                                    normalizedSeriesSlug = decodedSlug.lowercase(),
                                    rawChapterSlug = rawCh,
                                    chapterNumberHint = extractChapterNumberHint(rawCh),
                                    apiIdentifier = decodedSlug,
                                    seriesType = normalizedType,
                                    isNovel = isNovelRoute
                                )
                            }
                            else -> ParsedMangaRoute(
                                routeType = RouteType.SERIES,
                                normalizedHost = normalizedHost,
                                origin = origin,
                                rawUrl = cleanedInput,
                                canonicalSeriesUrl = seriesUrl,
                                rawSeriesSlug = rawSlug,
                                normalizedSeriesSlug = decodedSlug.lowercase(),
                                apiIdentifier = decodedSlug,
                                seriesType = normalizedType,
                                isNovel = isNovelRoute
                            )
                        }
                    } else {
                        ParsedMangaRoute(
                            routeType = RouteType.CATALOG,
                            normalizedHost = normalizedHost,
                            origin = origin,
                            rawUrl = cleanedInput,
                            seriesType = normalizedType,
                            isNovel = isNovelRoute
                        )
                    }
                }
            }
        }

        // 4. AsuraScan routes: preserve full rawSlug including -c987e2a8 hash suffix!
        if (isAsuraHost(normalizedHost)) {
            if ((firstLower == "comics" || firstLower == "series") && rawSegments.size >= 2) {
                val rawPrefix = rawSegments[0]
                val rawSlug = rawSegments[1]
                val decodedSlug = decodePathSegmentOnce(rawSlug)
                val seriesUrl = "$origin/$rawPrefix/$rawSlug"
                return when {
                    rawSegments.size >= 4 && lowerDecodedSegments[2] in chapterKeywords -> {
                        val rawCh = rawSegments[3]
                        ParsedMangaRoute(
                            routeType = RouteType.CHAPTER,
                            normalizedHost = normalizedHost,
                            origin = origin,
                            rawUrl = cleanedInput,
                            canonicalSeriesUrl = seriesUrl,
                            canonicalChapterUrl = "$seriesUrl/chapter/$rawCh",
                            rawSeriesSlug = rawSlug,
                            normalizedSeriesSlug = cleanAsuraSlug(decodedSlug).lowercase(),
                            rawChapterSlug = rawCh,
                            chapterNumberHint = extractChapterNumberHint(rawCh),
                            apiIdentifier = decodedSlug
                        )
                    }
                    rawSegments.size == 3 && (lowerDecodedSegments[2].startsWith("chapter") || lowerDecodedSegments[2].startsWith("ch-")) -> {
                        val rawCh = rawSegments[2]
                        ParsedMangaRoute(
                            routeType = RouteType.CHAPTER,
                            normalizedHost = normalizedHost,
                            origin = origin,
                            rawUrl = cleanedInput,
                            canonicalSeriesUrl = seriesUrl,
                            canonicalChapterUrl = "$seriesUrl/$rawCh",
                            rawSeriesSlug = rawSlug,
                            normalizedSeriesSlug = cleanAsuraSlug(decodedSlug).lowercase(),
                            rawChapterSlug = rawCh,
                            chapterNumberHint = extractChapterNumberHint(rawCh),
                            apiIdentifier = decodedSlug
                        )
                    }
                    else -> ParsedMangaRoute(
                        routeType = RouteType.SERIES,
                        normalizedHost = normalizedHost,
                        origin = origin,
                        rawUrl = cleanedInput,
                        canonicalSeriesUrl = seriesUrl,
                        rawSeriesSlug = rawSlug,
                        normalizedSeriesSlug = cleanAsuraSlug(decodedSlug).lowercase(),
                        apiIdentifier = decodedSlug
                    )
                }
            }
        }

        // 5. Known scanlation & generic explicit series/chapter patterns (LuaComic, NyxScan, VortexScan, legacy Valir, custom)
        if (firstLower in genericSeriesPrefixes && rawSegments.size >= 2) {
            val rawPrefix = rawSegments[0]
            val rawSlug = rawSegments[1]
            val decodedSlug = decodePathSegmentOnce(rawSlug)
            val seriesUrl = "$origin/$rawPrefix/$rawSlug"

            // Explicit /chapter/{chapterSlug} pattern (preserves non-numeric slugs like /manga/{slug}/chapter/chapter-12 or /prologue)
            if (rawSegments.size >= 4 && lowerDecodedSegments[2] in chapterKeywords) {
                val rawCh = rawSegments[3]
                return ParsedMangaRoute(
                    routeType = RouteType.CHAPTER,
                    normalizedHost = normalizedHost,
                    origin = origin,
                    rawUrl = cleanedInput,
                    canonicalSeriesUrl = seriesUrl,
                    canonicalChapterUrl = "$seriesUrl/${rawSegments[2]}/$rawCh",
                    rawSeriesSlug = rawSlug,
                    normalizedSeriesSlug = decodedSlug.lowercase(),
                    rawChapterSlug = rawCh,
                    chapterNumberHint = extractChapterNumberHint(rawCh),
                    apiIdentifier = decodedSlug
                )
            }

            // Explicit chapter-prefixed single segment (/series/{slug}/chapter-12 or /ch-12) — NEVER arbitrary /{anySegment}
            if (rawSegments.size == 3) {
                val thirdLower = lowerDecodedSegments[2]
                val looksLikeChapterSegment = thirdLower.startsWith("chapter-") ||
                    thirdLower.startsWith("chapter_") ||
                    thirdLower.startsWith("ch-") ||
                    thirdLower.startsWith("ch_") ||
                    thirdLower.startsWith("bab-") ||
                    thirdLower.startsWith("bab_") ||
                    thirdLower == "prologue" ||
                    thirdLower == "oneshot" ||
                    thirdLower == "one-shot"
                if (looksLikeChapterSegment) {
                    val rawCh = rawSegments[2]
                    return ParsedMangaRoute(
                        routeType = RouteType.CHAPTER,
                        normalizedHost = normalizedHost,
                        origin = origin,
                        rawUrl = cleanedInput,
                        canonicalSeriesUrl = seriesUrl,
                        canonicalChapterUrl = "$seriesUrl/$rawCh",
                        rawSeriesSlug = rawSlug,
                        normalizedSeriesSlug = decodedSlug.lowercase(),
                        rawChapterSlug = rawCh,
                        chapterNumberHint = extractChapterNumberHint(rawCh),
                        apiIdentifier = decodedSlug
                    )
                }
            }

            // Two-segment series URL (/series/{slug}, /comics/{slug}, /manga/{slug}, etc.)
            if (rawSegments.size == 2) {
                return ParsedMangaRoute(
                    routeType = RouteType.SERIES,
                    normalizedHost = normalizedHost,
                    origin = origin,
                    rawUrl = cleanedInput,
                    canonicalSeriesUrl = seriesUrl,
                    rawSeriesSlug = rawSlug,
                    normalizedSeriesSlug = decodedSlug.lowercase(),
                    apiIdentifier = decodedSlug
                )
            }

            return ParsedMangaRoute(
                routeType = RouteType.UNKNOWN,
                normalizedHost = normalizedHost,
                origin = origin,
                rawUrl = cleanedInput,
                canonicalSeriesUrl = seriesUrl,
                rawSeriesSlug = rawSlug,
                normalizedSeriesSlug = decodedSlug.lowercase(),
                apiIdentifier = decodedSlug
            )
        }

        if (rawSegments.size == 1 && firstLower in catalogRoots) {
            return ParsedMangaRoute(
                routeType = RouteType.CATALOG,
                normalizedHost = normalizedHost,
                origin = origin,
                rawUrl = cleanedInput
            )
        }

        return ParsedMangaRoute(
            routeType = RouteType.UNKNOWN,
            normalizedHost = normalizedHost,
            origin = origin,
            rawUrl = cleanedInput
        )
    }

    /**
     * Builds the canonical series URL when an API response omits an explicit URL.
     * Preserves raw slug case and suffix as supplied by the source.
     */
    fun buildCanonicalSeriesUrl(baseUrl: String, rawSlug: String): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val slug = rawSlug.trim().trim('/')
        if (cleanBase.isBlank() || slug.isBlank()) return cleanBase
        val host = normalizeHost(runCatching { URI(cleanBase).host }.getOrNull())
        return when {
            isValirHost(host) -> "$cleanBase/series/comic/$slug"
            isAsuraHost(host) -> "$cleanBase/comics/$slug"
            isMangaDexHost(host) -> "https://mangadex.org/title/$slug"
            else -> "$cleanBase/series/$slug"
        }
    }

    /**
     * Returns host-specific alternate chapter URLs to try ONLY on HTTP 404 or non-blocked empty results.
     * Preserves non-numeric chapter slugs and never brute-forces random patterns across unrelated sites.
     */
    fun buildHostSpecificAlternateChapterUrls(route: ParsedMangaRoute): List<String> {
        if (route.rawSeriesSlug.isBlank() || route.rawChapterSlug.isBlank() || route.origin.isBlank()) {
            return emptyList()
        }
        val currentUrl = route.canonicalChapterUrl.ifBlank { route.rawUrl.substringBefore('?').substringBefore('#') }
        val rawSeries = route.rawSeriesSlug
        val rawChapter = route.rawChapterSlug
        val chapterNumSuffix = route.chapterNumberHint?.let {
            if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
        }
        val candidates = when {
            isValirHost(route.normalizedHost) -> buildList {
                add("${route.origin}/series/comic/$rawSeries/chapter/$rawChapter")
                add("${route.origin}/series/$rawSeries/chapter/$rawChapter")
                if (chapterNumSuffix != null && !rawChapter.equals(chapterNumSuffix, true)) {
                    add("${route.origin}/series/comic/$rawSeries/chapter/$chapterNumSuffix")
                    add("${route.origin}/series/$rawSeries/chapter-$chapterNumSuffix")
                }
            }
            isAsuraHost(route.normalizedHost) -> buildList {
                // Always keep rawSeriesSlug (including hash suffix!) intact on AsuraScan navigation URLs.
                add("${route.origin}/comics/$rawSeries/chapter/$rawChapter")
                if (chapterNumSuffix != null && !rawChapter.equals(chapterNumSuffix, true)) {
                    add("${route.origin}/comics/$rawSeries/chapter/$chapterNumSuffix")
                }
            }
            isLuaHost(route.normalizedHost) -> buildList {
                add("${route.origin}/series/$rawSeries/$rawChapter")
                if (chapterNumSuffix != null && !rawChapter.equals(chapterNumSuffix, true)) {
                    add("${route.origin}/series/$rawSeries/chapter-$chapterNumSuffix")
                }
            }
            isNyxHost(route.normalizedHost) || isVortexHost(route.normalizedHost) -> buildList {
                add("${route.origin}/series/$rawSeries/$rawChapter")
                add("${route.origin}/series/$rawSeries/chapter/$rawChapter")
                if (chapterNumSuffix != null && !rawChapter.equals(chapterNumSuffix, true)) {
                    add("${route.origin}/series/$rawSeries/chapter-$chapterNumSuffix")
                }
            }
            else -> emptyList()
        }
        return candidates
            .distinct()
            .filterNot { it.equals(currentUrl.trimEnd('/'), ignoreCase = true) }
    }

    /**
     * Unwraps Next.js /_next/image?url=... proxy URLs into the direct CDN image URL.
     */
    fun unwrapNextImageProxyUrl(rawUrl: String, baseUrl: String = ""): String {
        val trimmed = rawUrl.trim().replace("\\/", "/").replace("&amp;", "&")
        if (!trimmed.contains("/_next/image", ignoreCase = true) || !trimmed.contains("url=")) {
            return trimmed
        }
        val encodedTarget = trimmed.substringAfter("url=").substringBefore('&')
        val decoded = runCatching { URLDecoder.decode(encodedTarget, "UTF-8") }.getOrNull()?.trim()
        if (decoded.isNullOrBlank()) return trimmed
        if (decoded.startsWith("http://", ignoreCase = true) || decoded.startsWith("https://", ignoreCase = true)) {
            return decoded
        }
        if (decoded.startsWith("//")) return "https:$decoded"
        if (baseUrl.isNotBlank()) {
            return "${baseUrl.trimEnd('/')}/${decoded.trimStart('/')}"
        }
        return decoded
    }

    /**
     * Picks the most accurate Referer URL for a cover image:
     * 1) Explicit coverRefererUrl if present
     * 2) Matching host/root domain entry inside sourceUrls
     * 3) Empty string so NetworkImageLoader falls back to inferRefererFromUrl(coverUrl)
     */
    fun pickBestCoverReferer(
        coverUrl: String,
        coverRefererUrl: String,
        sourceUrls: List<String>
    ): String {
        if (coverRefererUrl.startsWith("http", ignoreCase = true)) {
            return coverRefererUrl
        }
        val coverHost = normalizeHost(runCatching { URI(coverUrl).host }.getOrNull())
        if (coverHost.isBlank()) return ""
        val coverRoot = coverHost
            .removePrefix("media.")
            .removePrefix("cdn.")
            .removePrefix("img.")
            .removePrefix("images.")
            .removePrefix("static.")
            .removePrefix("storage.")
            .removePrefix("assets.")
            .removePrefix("gg.")
            .removePrefix("uploads.")
        return sourceUrls.firstOrNull { srcUrl ->
            if (!srcUrl.startsWith("http", ignoreCase = true)) return@firstOrNull false
            val srcHost = normalizeHost(runCatching { URI(srcUrl).host }.getOrNull())
            srcHost.isNotBlank() && (srcHost == coverRoot || srcHost.endsWith(".$coverRoot") || coverHost.endsWith(".$srcHost"))
        }.orEmpty()
    }
}
