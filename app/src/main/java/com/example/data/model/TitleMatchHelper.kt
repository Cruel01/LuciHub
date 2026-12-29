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

    fun normalizeTokens(text: String): List<String> =
        normalizeTitleKey(text)
            .split(" ")
            .map { it.trim() }
            .filter { it.isNotBlank() }

    private fun simpleStem(word: String): String = when {
        word.length > 5 && word.endsWith("ing") -> word.dropLast(3)
        word.length > 5 && word.endsWith("ies") -> word.dropLast(3) + "y"
        word.length > 4 && word.endsWith("ed") -> word.dropLast(2)
        word.length > 4 && word.endsWith("es") -> word.dropLast(2)
        word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
        else -> word
    }

    /**
     * Returns meaningful words (stopwords removed) in original order.
     */
    fun extractDistinctiveWords(query: String): List<String> {
        val raw = normalizeTokens(query)
        val filtered = raw.filter { it.length >= 2 && it !in stopWords }
        return if (filtered.isNotEmpty()) filtered.distinct() else raw.filter { it.length >= 2 }.distinct()
    }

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

    private fun levenshteinAtMost(a: String, b: String, maxDist: Int = 1): Boolean {
        if (a == b) return true
        if (kotlin.math.abs(a.length - b.length) > maxDist) return false
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxDist) return false
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length] <= maxDist
    }

    private fun tokenMatches(qToken: String, candidateTokens: List<String>, candidateStems: Set<String>): Boolean {
        val qStem = simpleStem(qToken)
        if (qStem in candidateStems || qToken in candidateTokens) return true
        if (qToken.length >= 4 && candidateTokens.any { it.length >= 4 && (it.contains(qToken) || qToken.contains(it)) }) return true
        if (qToken.length >= 5 && candidateTokens.any { it.length >= 5 && levenshteinAtMost(qToken, it, 1) }) return true
        return false
    }

    private fun bigramDice(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
        val setA = a.windowed(2).toSet()
        val setB = b.windowed(2).toSet()
        val inter = setA.intersect(setB).size.toDouble()
        return (2.0 * inter) / (setA.size + setB.size).coerceAtLeast(1)
    }

    private fun scoreSinglePair(query: String, target: String): Pair<Double, List<String>> {
        val normQ = normalizeTitleKey(query)
        val normT = normalizeTitleKey(target)
        if (normQ.isBlank() || normT.isBlank()) return 0.0 to emptyList()
        if (normQ == normT) return 1.0 to extractDistinctiveWords(query)
        if (normT.contains(normQ) && normQ.length >= 4) {
            return (0.90 + (normQ.length.toDouble() / normT.length.coerceAtLeast(1)) * 0.08).coerceAtMost(0.97) to
                extractDistinctiveWords(query)
        }
        if (normQ.contains(normT) && normT.length >= 5) {
            return 0.84 to extractDistinctiveWords(target)
        }

        val qWords = extractDistinctiveWords(query)
        val tTokens = normalizeTokens(target)
        val tStems = tTokens.map(::simpleStem).toSet()
        if (qWords.isEmpty() || tTokens.isEmpty()) return 0.0 to emptyList()

        val matchedWords = qWords.filter { tokenMatches(it, tTokens, tStems) }
        val coverage = matchedWords.size.toDouble() / qWords.size.toDouble()
        val dice = bigramDice(normQ, normT)
        val combined = (coverage * 0.72) + (dice * 0.28)
        return combined to matchedWords
    }

    fun scoreCandidate(
        originalQuery: String,
        expandedVariants: List<String>,
        candidateTitle: String,
        altTitles: List<String> = emptyList(),
        synopsis: String = "",
        rawTags: List<String> = emptyList(),
        relatedThemes: List<String> = emptyList()
    ): TitleMatchScore {
        val normOrig = normalizeTitleKey(originalQuery)
        val normTitle = normalizeTitleKey(candidateTitle)
        if (normOrig.isBlank() || normTitle.isBlank()) {
            return TitleMatchScore(0.0, MatchKind.FUZZY, "", "Dari Sumber", MatchTier.OTHER_SOURCE)
        }

        val lowerSyn = synopsis.lowercase()
        val lowerTags = rawTags.map { it.trim().lowercase() }.filter { it.isNotBlank() }

        // 1. Exact or strong substring match on primary title
        if (normTitle == normOrig) {
            return TitleMatchScore(1.0, MatchKind.EXACT, candidateTitle, "Cocok Persis", MatchTier.DIRECT)
        }
        if (normTitle.contains(normOrig) && normOrig.length >= 4) {
            return TitleMatchScore(0.95, MatchKind.EXACT, originalQuery.trim(), "Cocok Persis", MatchTier.DIRECT)
        }

        // 2. Match against candidate's real altTitles
        var bestAliasScore = 0.0
        var bestAliasTerm = ""
        altTitles.forEach { alt ->
            val (s, _) = scoreSinglePair(originalQuery, alt)
            if (s > bestAliasScore) {
                bestAliasScore = s
                bestAliasTerm = alt
            }
            expandedVariants.forEach { variant ->
                val (vs, _) = scoreSinglePair(variant, alt)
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

        // 3. Match primary title against AI-expanded direct title variants (excluding related tropes)
        val relatedNormSet = relatedThemes.map(::normalizeTitleKey).filter { it.isNotBlank() }.toSet()
        var bestVariantScore = 0.0
        var bestVariantTerm = ""
        expandedVariants
            .filter {
                val vk = normalizeTitleKey(it)
                vk != normOrig && vk !in relatedNormSet
            }
            .forEach { variant ->
                val (vs, matched) = scoreSinglePair(variant, candidateTitle)
                if (vs > bestVariantScore) {
                    bestVariantScore = vs
                    bestVariantTerm = if (matched.isNotEmpty() && vs < 0.88) {
                        matched.take(3).joinToString(" ")
                    } else {
                        variant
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
        val (directScore, matchedWords) = scoreSinglePair(originalQuery, candidateTitle)
        if (directScore >= 0.42 || (matchedWords.size >= 2)) {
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
        val origWords = extractDistinctiveWords(originalQuery)
        if (origWords.isNotEmpty()) {
            val matchedTag = lowerTags.firstOrNull { tag ->
                tag.contains(normOrig) || origWords.all { w -> w.length >= 4 && tag.contains(w) }
            }
            if (matchedTag != null) {
                val label = matchedTag.replaceFirstChar { it.uppercase() }.take(24)
                return TitleMatchScore(
                    score = 0.68,
                    kind = MatchKind.FUZZY,
                    matchedTerm = originalQuery.trim(),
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
        val candidateTropeHaystack = buildString {
            append(normTitle).append(' ')
            append(altTitles.joinToString(" ") { normalizeTitleKey(it) }).append(' ')
            append(lowerTags.joinToString(" "))
        }
        val matchedTheme = relatedThemes
            .map { it.trim() }
            .filter { it.length >= 3 && normalizeTitleKey(it) != normOrig }
            .firstOrNull { theme ->
                val normTheme = normalizeTitleKey(theme)
                normTheme.length >= 3 && candidateTropeHaystack.contains(normTheme)
            }
        if (matchedTheme != null) {
            val pretty = matchedTheme.replaceFirstChar { it.uppercase() }.take(24)
            return TitleMatchScore(
                score = 0.45,
                kind = MatchKind.RELATED_THEME,
                matchedTerm = pretty,
                badgeLabel = "Terkait Tema · $pretty",
                tier = MatchTier.RELATED,
                relatedThemeLabel = pretty
            )
        }

        // 8. Synopsis is a supporting signal ONLY -> keeps candidate inside OTHER_SOURCE ("Hasil Lainnya")
        val synopsisBonus = if (origWords.isNotEmpty() && synopsis.isNotBlank() &&
            (lowerSyn.contains(normOrig) || origWords.all { w -> w.length >= 4 && lowerSyn.contains(w) })
        ) {
            0.08
        } else {
            0.0
        }
        val otherScore = (bestFallback + synopsisBonus).coerceIn(0.05, 0.33)
        return TitleMatchScore(
            score = otherScore,
            kind = MatchKind.FUZZY,
            matchedTerm = if (synopsisBonus > 0.0) origWords.take(2).joinToString(" ") else "",
            badgeLabel = if (synopsisBonus > 0.0) "Sinopsis Terkait" else "Hasil Sumber",
            tier = MatchTier.OTHER_SOURCE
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
        if (title.contains(clean, ignoreCase = true) ||
            author.contains(clean, ignoreCase = true) ||
            synopsis.contains(clean, ignoreCase = true) ||
            altTitles.any { it.contains(clean, ignoreCase = true) }
        ) return true
        val score = scoreCandidate(
            originalQuery = clean,
            expandedVariants = emptyList(),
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
