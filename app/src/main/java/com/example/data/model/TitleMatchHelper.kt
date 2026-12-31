package com.example.data.model

enum class MatchTier(val label: String) {
    DIRECT("Hasil Utama"),
    RELATED("Hasil Terkait"),
    OTHER_SOURCE("Hasil Lainnya")
}

enum class MatchKind(val label: String) {
    EXACT("Cocok Persis"),
    ALIAS("Alias Terjemahan"),
    FUZZY("Mirip"),
    RELATED_THEME("Terkait Tema")
}

data class TitleMatchScore(
    val score: Double,
    val kind: MatchKind,
    val matchedTerm: String = "",
    val badgeLabel: String = kind.label,
    val tier: MatchTier = MatchTier.DIRECT,
    val relatedThemeLabel: String = ""
)

class PreparedSearchText internal constructor(
    val raw: String,
    val norm: String,
    val tokens: List<String>,
    val distinctiveWords: List<String>,
    val distinctiveStems: List<String>,
    val sortedUniqueBigrams: IntArray
)

class PreparedSearchQuery internal constructor(
    val original: PreparedSearchText,
    val allVariants: List<PreparedSearchText>,
    val directVariants: List<PreparedSearchText>,
    val activeRelatedThemes: List<Pair<String, String>>
)

object TitleMatchHelper {
    private val stopWords = setOf(
        "the", "a", "an", "of", "to", "in", "on", "at", "for", "with", "by", "from", "as",
        "is", "are", "was", "were", "be", "been", "being", "am", "do", "does", "did",
        "i", "me", "my", "you", "your", "he", "him", "his", "she", "her", "it", "its", "we", "they",
        "and", "or", "but", "if", "so", "that", "this", "these", "those", "who", "what", "when", "where",
        "here", "there", "come", "comes", "coming", "go", "goes", "going", "become", "becomes",
        "has", "have", "had", "will", "would", "can", "could", "just", "all", "very", "no", "not",
        "into", "out", "up", "down", "over", "after", "before", "about", "oh", "ah", "say", "hey",
        "yang", "dan", "di", "ke", "dari", "ini", "itu", "si", "sang", "aku", "kamu", "dengan", "untuk"
    )

    private fun splitNormalizedTokens(norm: String): List<String> {
        if (norm.isEmpty()) return emptyList()
        val firstSpace = norm.indexOf(' ')
        if (firstSpace < 0) return listOf(norm)
        val out = ArrayList<String>(6)
        var start = 0
        var spaceIdx = firstSpace
        while (spaceIdx >= 0) {
            if (spaceIdx > start) {
                out.add(norm.substring(start, spaceIdx))
            }
            start = spaceIdx + 1
            spaceIdx = norm.indexOf(' ', start)
        }
        if (start < norm.length) {
            out.add(norm.substring(start))
        }
        return out
    }

    fun normalizeTokens(text: String): List<String> =
        splitNormalizedTokens(normalizeTitleKey(text))

    private fun simpleStem(word: String): String = when {
        word.length > 5 && word.endsWith("ing") -> word.dropLast(3)
        word.length > 5 && word.endsWith("ies") -> word.dropLast(3) + "y"
        word.length > 4 && word.endsWith("ed") -> word.dropLast(2)
        word.length > 4 && word.endsWith("es") -> word.dropLast(2)
        word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
        else -> word
    }

    private fun extractDistinctiveFromTokens(raw: List<String>): List<String> {
        if (raw.isEmpty()) return emptyList()
        val filtered = ArrayList<String>(raw.size)
        for (i in raw.indices) {
            val w = raw[i]
            if (w.length >= 2 && w !in stopWords && !filtered.contains(w)) {
                filtered.add(w)
            }
        }
        if (filtered.isNotEmpty()) return filtered
        val fallback = ArrayList<String>(raw.size)
        for (i in raw.indices) {
            val w = raw[i]
            if (w.length >= 2 && !fallback.contains(w)) {
                fallback.add(w)
            }
        }
        return fallback
    }

    /**
     * Returns meaningful words (stopwords removed) in original order.
     */
    fun extractDistinctiveWords(query: String): List<String> =
        extractDistinctiveFromTokens(normalizeTokens(query))

    /**
     * Builds compact search phrases to send to scanlation APIs so differing prefixes
     * (e.g. "here come the golden spoon" vs "Say Ah, The Golden Spoon Is Entering")
     * still hit the right comic.
     */
    fun extractCoreSearchPhrases(query: String): List<String> {
        val clean = query.trim()
        if (clean.isBlank()) return emptyList()
        val words = extractDistinctiveWords(clean)
        val phrases = linkedSetOf<String>()
        if (words.size >= 2) {
            // Last 2-3 distinctive words are usually the core noun phrase (e.g., "golden spoon")
            phrases.add(words.takeLast(minOf(3, words.size)).joinToString(" "))
            if (words.size >= 3) {
                phrases.add(words.takeLast(2).joinToString(" "))
                phrases.add(words.take(2).joinToString(" "))
            }
        } else if (words.size == 1 && words.first().length >= 3) {
            phrases.add(words.first())
        }
        return phrases.filter { it.length >= 3 }.take(3)
    }

    private val relatedThemeClusters: Map<String, List<String>> = mapOf(
        "reincarnation" to listOf("regression", "transmigration", "isekai", "second chance"),
        "reinkarnasi" to listOf("regression", "transmigration", "isekai", "reincarnation"),
        "regression" to listOf("reincarnation", "time travel", "returner", "second chance"),
        "regresi" to listOf("reincarnation", "time travel", "returner", "regression"),
        "transmigration" to listOf("reincarnation", "isekai", "possession", "regression"),
        "isekai" to listOf("reincarnation", "transmigration", "summoned"),
        "murim" to listOf("martial arts", "wuxia", "xianxia", "cultivation"),
        "cultivation" to listOf("murim", "xianxia", "wuxia", "martial arts"),
        "dungeon" to listOf("hunter", "gate", "tower", "system"),
        "necromancer" to listOf("summoner", "undead", "hunter", "system"),
        "villainess" to listOf("reincarnation", "transmigration", "otome", "regression"),
        "academy" to listOf("school life", "magic", "instructor")
    )

    /**
     * Returns closely related story tropes/themes for discovery (distinct from exact query matches).
     */
    fun extractLocalRelatedThemes(query: String): List<String> {
        val normQ = normalizeTitleKey(query)
        val tokens = extractDistinctiveWords(query)
        val out = linkedSetOf<String>()
        relatedThemeClusters.forEach { (key, related) ->
            if (normQ == key || key in tokens) {
                related.forEach { trope ->
                    if (trope != normQ && trope !in tokens) out.add(trope)
                }
            }
        }
        return out.take(4)
    }

    private fun buildSortedUniqueBigrams(norm: String): IntArray {
        val n = norm.length
        if (n < 2) return IntArray(0)
        val buf = IntArray(n - 1)
        for (i in 0 until n - 1) {
            buf[i] = (norm[i].code shl 16) or norm[i + 1].code
        }
        java.util.Arrays.sort(buf)
        var uniqueCount = 0
        for (i in buf.indices) {
            if (i == 0 || buf[i] != buf[i - 1]) {
                buf[uniqueCount++] = buf[i]
            }
        }
        return if (uniqueCount == buf.size) buf else buf.copyOf(uniqueCount)
    }

    private fun bigramDiceSorted(normA: String, bigramsA: IntArray, normB: String, bigramsB: IntArray): Double {
        if (normA.length < 2 || normB.length < 2) return if (normA == normB) 1.0 else 0.0
        var i = 0
        var j = 0
        var inter = 0
        val lenA = bigramsA.size
        val lenB = bigramsB.size
        while (i < lenA && j < lenB) {
            val va = bigramsA[i]
            val vb = bigramsB[j]
            when {
                va == vb -> {
                    inter++
                    i++
                    j++
                }
                va < vb -> i++
                else -> j++
            }
        }
        return (2.0 * inter) / (lenA + lenB).coerceAtLeast(1)
    }

    private fun prepareText(raw: String): PreparedSearchText {
        val norm = normalizeTitleKey(raw)
        if (norm.isEmpty()) {
            return PreparedSearchText(raw, "", emptyList(), emptyList(), emptyList(), IntArray(0))
        }
        val tokens = splitNormalizedTokens(norm)
        val distinctive = extractDistinctiveFromTokens(tokens)
        val stems = if (distinctive.isEmpty()) emptyList() else ArrayList<String>(distinctive.size).apply {
            for (i in distinctive.indices) add(simpleStem(distinctive[i]))
        }
        val bigrams = buildSortedUniqueBigrams(norm)
        return PreparedSearchText(raw, norm, tokens, distinctive, stems, bigrams)
    }

    /**
     * Pre-computes normalized query, distinctive tokens, stems, packed character bigrams,
     * and filtered variants/themes ONCE so scoring hundreds/thousands of candidates avoids
     * redundant allocations and repeated normalizations.
     */
    fun prepareQuery(
        originalQuery: String,
        expandedVariants: List<String> = emptyList(),
        relatedThemes: List<String> = emptyList()
    ): PreparedSearchQuery {
        val orig = prepareText(originalQuery)
        val relatedNormSet = if (relatedThemes.isEmpty()) {
            emptySet()
        } else {
            HashSet<String>(relatedThemes.size * 2).apply {
                for (i in relatedThemes.indices) {
                    val nk = normalizeTitleKey(relatedThemes[i])
                    if (nk.isNotBlank()) add(nk)
                }
            }
        }
        val allVariants = if (expandedVariants.isEmpty()) {
            emptyList()
        } else {
            ArrayList<PreparedSearchText>(expandedVariants.size).apply {
                for (i in expandedVariants.indices) add(prepareText(expandedVariants[i]))
            }
        }
        val directVariants = if (allVariants.isEmpty()) {
            emptyList()
        } else {
            ArrayList<PreparedSearchText>(allVariants.size).apply {
                for (i in allVariants.indices) {
                    val v = allVariants[i]
                    if (v.norm != orig.norm && v.norm !in relatedNormSet) {
                        add(v)
                    }
                }
            }
        }
        val activeRelated = if (relatedThemes.isEmpty()) {
            emptyList()
        } else {
            ArrayList<Pair<String, String>>(relatedThemes.size).apply {
                for (i in relatedThemes.indices) {
                    val trimmed = relatedThemes[i].trim()
                    if (trimmed.length >= 3) {
                        val nt = normalizeTitleKey(trimmed)
                        if (nt.length >= 3 && nt != orig.norm) {
                            add(trimmed to nt)
                        }
                    }
                }
            }
        }
        return PreparedSearchQuery(
            original = orig,
            allVariants = allVariants,
            directVariants = directVariants,
            activeRelatedThemes = activeRelated
        )
    }

    private fun levenshteinAtMost1(a: String, b: String): Boolean {
        if (a == b) return true
        val la = a.length
        val lb = b.length
        if (kotlin.math.abs(la - lb) > 1) return false
        if (la == lb) {
            var diffs = 0
            for (i in 0 until la) {
                if (a[i] != b[i]) {
                    diffs++
                    if (diffs > 1) return false
                }
            }
            return true
        }
        val shorter = if (la < lb) a else b
        val longer = if (la < lb) b else a
        var i = 0
        var j = 0
        var skipped = false
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++
                j++
            } else {
                if (skipped) return false
                skipped = true
                j++
            }
        }
        return true
    }

    private fun tokenMatchesPrepared(
        qToken: String,
        qStem: String,
        candidateTokens: List<String>,
        candidateStems: List<String>
    ): Boolean {
        for (i in candidateStems.indices) {
            if (candidateStems[i] == qStem || candidateTokens[i] == qToken) return true
        }
        if (qToken.length >= 4) {
            for (i in candidateTokens.indices) {
                val ct = candidateTokens[i]
                if (ct.length >= 4 && (ct.contains(qToken) || qToken.contains(ct))) return true
            }
        }
        if (qToken.length >= 5) {
            for (i in candidateTokens.indices) {
                val ct = candidateTokens[i]
                if (ct.length >= 5 && levenshteinAtMost1(qToken, ct)) return true
            }
        }
        return false
    }

    private class LazyTarget(val raw: String, val norm: String) {
        private var prepared: Boolean = false
        var tokens: List<String> = emptyList()
            private set
        var distinctiveWords: List<String> = emptyList()
            private set
        var stems: List<String> = emptyList()
            private set
        var bigrams: IntArray = IntArray(0)
            private set

        fun ensurePrepared() {
            if (prepared) return
            prepared = true
            if (norm.isEmpty()) return
            tokens = splitNormalizedTokens(norm)
            distinctiveWords = extractDistinctiveFromTokens(tokens)
            stems = if (tokens.isEmpty()) emptyList() else ArrayList<String>(tokens.size).apply {
                for (i in tokens.indices) add(simpleStem(tokens[i]))
            }
            bigrams = buildSortedUniqueBigrams(norm)
        }
    }

    private fun scoreSinglePairPrepared(
        query: PreparedSearchText,
        target: LazyTarget,
        collectMatchedWords: Boolean
    ): Pair<Double, List<String>> {
        val normQ = query.norm
        val normT = target.norm
        if (normQ.isBlank() || normT.isBlank()) return 0.0 to emptyList()
        if (normQ == normT) {
            return 1.0 to if (collectMatchedWords) query.distinctiveWords else emptyList()
        }
        if (normT.contains(normQ) && normQ.length >= 4) {
            val s = (0.90 + (normQ.length.toDouble() / normT.length.coerceAtLeast(1)) * 0.08).coerceAtMost(0.97)
            return s to if (collectMatchedWords) query.distinctiveWords else emptyList()
        }
        if (normQ.contains(normT) && normT.length >= 5) {
            return if (collectMatchedWords) {
                target.ensurePrepared()
                0.84 to target.distinctiveWords
            } else {
                0.84 to emptyList()
            }
        }

        val qWords = query.distinctiveWords
        if (qWords.isEmpty()) return 0.0 to emptyList()
        target.ensurePrepared()
        val tTokens = target.tokens
        if (tTokens.isEmpty()) return 0.0 to emptyList()
        val tStems = target.stems
        val qStems = query.distinctiveStems

        var matchedCount = 0
        var matchedList: ArrayList<String>? = null
        for (i in qWords.indices) {
            val qw = qWords[i]
            if (tokenMatchesPrepared(qw, qStems[i], tTokens, tStems)) {
                matchedCount++
                if (collectMatchedWords) {
                    if (matchedList == null) matchedList = ArrayList(qWords.size)
                    matchedList.add(qw)
                }
            }
        }
        val coverage = matchedCount.toDouble() / qWords.size.toDouble()
        val dice = bigramDiceSorted(normQ, query.sortedUniqueBigrams, normT, target.bigrams)
        val combined = (coverage * 0.72) + (dice * 0.28)
        return combined to (matchedList ?: emptyList())
    }

    fun scoreCandidate(
        originalQuery: String,
        expandedVariants: List<String>,
        candidateTitle: String,
        altTitles: List<String> = emptyList(),
        synopsis: String = "",
        rawTags: List<String> = emptyList(),
        relatedThemes: List<String> = emptyList()
    ): TitleMatchScore = scoreCandidate(
        preparedQuery = prepareQuery(originalQuery, expandedVariants, relatedThemes),
        candidateTitle = candidateTitle,
        altTitles = altTitles,
        synopsis = synopsis,
        rawTags = rawTags
    )

    /**
     * High-throughput overload sharing a [PreparedSearchQuery] across all candidates in a search.
     * Preserves identical scoring, tiering, and badge labels as the uncached [scoreCandidate].
     */
    fun scoreCandidate(
        preparedQuery: PreparedSearchQuery,
        candidateTitle: String,
        altTitles: List<String> = emptyList(),
        synopsis: String = "",
        rawTags: List<String> = emptyList()
    ): TitleMatchScore {
        val orig = preparedQuery.original
        val normOrig = orig.norm
        val normTitle = normalizeTitleKey(candidateTitle)
        if (normOrig.isBlank() || normTitle.isBlank()) {
            return TitleMatchScore(0.0, MatchKind.FUZZY, "", "Dari Sumber", MatchTier.OTHER_SOURCE)
        }

        // 1. Exact or strong substring match on primary title
        if (normTitle == normOrig) {
            return TitleMatchScore(1.0, MatchKind.EXACT, candidateTitle, "Cocok Persis", MatchTier.DIRECT)
        }
        if (normTitle.contains(normOrig) && normOrig.length >= 4) {
            return TitleMatchScore(0.95, MatchKind.EXACT, orig.raw.trim(), "Cocok Persis", MatchTier.DIRECT)
        }

        // 2. Match against candidate's real altTitles
        var bestAliasScore = 0.0
        var bestAliasTerm = ""
        var altNormsCache: ArrayList<String>? = null
        if (altTitles.isNotEmpty()) {
            altNormsCache = if (preparedQuery.activeRelatedThemes.isNotEmpty()) ArrayList(altTitles.size) else null
            for (i in altTitles.indices) {
                val alt = altTitles[i]
                val altNorm = normalizeTitleKey(alt)
                altNormsCache?.add(altNorm)
                if (altNorm.isBlank()) continue
                val lazyAlt = LazyTarget(alt, altNorm)
                val (s, _) = scoreSinglePairPrepared(orig, lazyAlt, collectMatchedWords = false)
                if (s > bestAliasScore) {
                    bestAliasScore = s
                    bestAliasTerm = alt
                }
                val variants = preparedQuery.allVariants
                for (j in variants.indices) {
                    val (vs, _) = scoreSinglePairPrepared(variants[j], lazyAlt, collectMatchedWords = false)
                    if (vs > bestAliasScore) {
                        bestAliasScore = vs
                        bestAliasTerm = alt
                    }
                }
            }
            if (bestAliasScore >= 0.72) {
                val shortAlias = bestAliasTerm.take(36)
                return TitleMatchScore(
                    score = (bestAliasScore * 0.94).coerceIn(0.76, 0.94),
                    kind = MatchKind.ALIAS,
                    matchedTerm = shortAlias,
                    badgeLabel = "Alias · $shortAlias",
                    tier = MatchTier.DIRECT
                )
            }
        }

        val lazyTitle = LazyTarget(candidateTitle, normTitle)

        // 3. Match primary title against AI-expanded direct title variants (excluding related tropes)
        var bestVariantScore = 0.0
        var bestVariantTerm = ""
        val directVariants = preparedQuery.directVariants
        for (i in directVariants.indices) {
            val variant = directVariants[i]
            val (vs, matched) = scoreSinglePairPrepared(variant, lazyTitle, collectMatchedWords = true)
            if (vs > bestVariantScore) {
                bestVariantScore = vs
                bestVariantTerm = if (matched.isNotEmpty() && vs < 0.88) {
                    matched.take(3).joinToString(" ")
                } else {
                    variant.raw
                }
            }
        }
        if (bestVariantScore >= 0.70) {
            val label = if (bestVariantScore >= 0.86) "Alias Terjemahan" else "Mirip · \"${bestVariantTerm.take(28)}\""
            return TitleMatchScore(
                score = (bestVariantScore * 0.92).coerceIn(0.70, 0.92),
                kind = if (bestVariantScore >= 0.86) MatchKind.ALIAS else MatchKind.FUZZY,
                matchedTerm = bestVariantTerm.take(32),
                badgeLabel = label,
                tier = MatchTier.DIRECT
            )
        }

        // 4. Token-level fuzzy match against original query directly
        val (directScore, matchedWords) = scoreSinglePairPrepared(orig, lazyTitle, collectMatchedWords = true)
        if (directScore >= 0.42 || matchedWords.size >= 2) {
            val boosted = if (matchedWords.size >= 2) maxOf(directScore, 0.62) else directScore
            val term = matchedWords.take(3).joinToString(" ")
            return TitleMatchScore(
                score = boosted.coerceAtMost(0.84),
                kind = MatchKind.FUZZY,
                matchedTerm = term,
                badgeLabel = if (term.isNotBlank()) "Mirip · \"$term\"" else "Mirip",
                tier = MatchTier.DIRECT
            )
        }

        // 5. Direct tag match for explicit genre/theme queries (synopsis alone is NOT enough for DIRECT/RELATED!)
        var lowerTagsCache: List<String>? = null
        fun getLowerTags(): List<String> {
            lowerTagsCache?.let { return it }
            val built = if (rawTags.isEmpty()) {
                emptyList()
            } else {
                ArrayList<String>(rawTags.size).apply {
                    for (i in rawTags.indices) {
                        val lt = rawTags[i].trim().lowercase()
                        if (lt.isNotBlank()) add(lt)
                    }
                }
            }
            lowerTagsCache = built
            return built
        }

        val origWords = orig.distinctiveWords
        if (origWords.isNotEmpty() && rawTags.isNotEmpty()) {
            val lowerTags = getLowerTags()
            var matchedTag: String? = null
            for (i in lowerTags.indices) {
                val tag = lowerTags[i]
                if (tag.contains(normOrig)) {
                    matchedTag = tag
                    break
                }
                var allLongMatch = true
                for (j in origWords.indices) {
                    val w = origWords[j]
                    if (w.length < 4 || !tag.contains(w)) {
                        allLongMatch = false
                        break
                    }
                }
                if (allLongMatch) {
                    matchedTag = tag
                    break
                }
            }
            if (matchedTag != null) {
                val label = matchedTag.replaceFirstChar { it.uppercase() }.take(24)
                return TitleMatchScore(
                    score = 0.68,
                    kind = MatchKind.FUZZY,
                    matchedTerm = orig.raw.trim(),
                    badgeLabel = "Cocok Tema · $label",
                    tier = MatchTier.DIRECT
                )
            }
        }

        // 6. Weak direct fallback using title/alias/variant similarity -> Hasil Terkait (not primary)
        val bestFallback = maxOf(bestVariantScore, bestAliasScore, directScore)
        if (bestFallback >= 0.34) {
            return TitleMatchScore(
                score = bestFallback,
                kind = MatchKind.FUZZY,
                matchedTerm = bestVariantTerm.ifBlank { matchedWords.joinToString(" ") }.take(28),
                badgeLabel = "Hasil Terdekat",
                tier = MatchTier.RELATED
            )
        }

        // 7. Category 2: Related Theme / Trope discovery (e.g. regression when user searched reincarnation)
        val activeThemes = preparedQuery.activeRelatedThemes
        if (activeThemes.isNotEmpty()) {
            val lowerTags = getLowerTags()
            val candidateTropeHaystack = buildString {
                append(normTitle)
                if (altNormsCache != null && altNormsCache.isNotEmpty()) {
                    for (i in altNormsCache.indices) {
                        val an = altNormsCache[i]
                        if (an.isNotEmpty()) append(' ').append(an)
                    }
                }
                if (lowerTags.isNotEmpty()) {
                    for (i in lowerTags.indices) {
                        append(' ').append(lowerTags[i])
                    }
                }
            }
            var matchedThemeRaw: String? = null
            for (i in activeThemes.indices) {
                val (rawTheme, normTheme) = activeThemes[i]
                if (candidateTropeHaystack.contains(normTheme)) {
                    matchedThemeRaw = rawTheme
                    break
                }
            }
            if (matchedThemeRaw != null) {
                val pretty = matchedThemeRaw.replaceFirstChar { it.uppercase() }.take(24)
                return TitleMatchScore(
                    score = 0.45,
                    kind = MatchKind.RELATED_THEME,
                    matchedTerm = pretty,
                    badgeLabel = "Terkait Tema · $pretty",
                    tier = MatchTier.RELATED,
                    relatedThemeLabel = pretty
                )
            }
        }

        // 8. Do NOT return unrelated/synopsis-only candidates ("Hasil Lainnya" removed)
        return TitleMatchScore(
            score = 0.0,
            kind = MatchKind.FUZZY,
            matchedTerm = "",
            badgeLabel = "",
            tier = MatchTier.DIRECT
        )
    }

    /**
     * Instant 0 ms local catalog matcher across primary title, saved altTitles, author, synopsis,
     * and distinctive token overlap (with light typo tolerance).
     */
    fun matchesLocalSmartQuery(
        query: String,
        title: String,
        altTitles: List<String>,
        author: String,
        synopsis: String
    ): Boolean {
        val clean = query.trim()
        if (clean.isBlank()) return true
        return matchesLocalSmartQuery(
            preparedQuery = prepareQuery(clean),
            cleanQuery = clean,
            title = title,
            altTitles = altTitles,
            author = author,
            synopsis = synopsis
        )
    }

    /**
     * Fast overload reusing a [PreparedSearchQuery] across all items in the local library filter.
     */
    fun matchesLocalSmartQuery(
        preparedQuery: PreparedSearchQuery,
        cleanQuery: String,
        title: String,
        altTitles: List<String>,
        author: String,
        synopsis: String
    ): Boolean {
        if (cleanQuery.isBlank()) return true
        if (title.contains(cleanQuery, ignoreCase = true) ||
            author.contains(cleanQuery, ignoreCase = true) ||
            synopsis.contains(cleanQuery, ignoreCase = true) ||
            altTitles.any { it.contains(cleanQuery, ignoreCase = true) }
        ) return true
        val score = scoreCandidate(
            preparedQuery = preparedQuery,
            candidateTitle = title,
            altTitles = altTitles,
            synopsis = synopsis
        )
        return score.score >= 0.46
    }

    /**
     * Merges unique alternative titles (capped for Firestore limits) excluding the exact primary title.
     */
    fun mergeAltTitles(primaryTitle: String, vararg lists: List<String>, maxCount: Int = 20): List<String> {
        val normPrimary = normalizeTitleKey(primaryTitle)
        val seen = mutableSetOf<String>()
        if (normPrimary.isNotBlank()) seen.add(normPrimary)
        val out = mutableListOf<String>()
        for (list in lists) {
            for (raw in list) {
                val cleaned = raw.trim().take(180)
                val key = normalizeTitleKey(cleaned)
                if (cleaned.length < 2 || key.isBlank() || !seen.add(key)) continue
                out.add(cleaned)
                if (out.size >= maxCount) return out
            }
        }
        return out
    }
}
