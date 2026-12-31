package com.example.data.network

import com.example.data.model.CatalogPageResult
import com.example.data.model.FetchCursor
import com.example.data.model.ManhwaSource
import com.example.data.model.PageStatus
import com.example.data.model.PaginationUrlValidator
import com.example.data.model.ValidatedPaginationUrl

enum class PageAdvanceDecision {
    ADVANCED,
    ANOMALY_ADVANCED,
    STALE,
    PAGINATION_LOOP
}

data class PageAdvanceEvaluation(
    val decision: PageAdvanceDecision,
    val pageFingerprint: String?,
    val anomalyNote: String = "",
    val reason: String = ""
)

enum class Http200SchemaClassification {
    RECOGNIZED_WITH_ITEMS,
    RECOGNIZED_EMPTY,
    UNRECOGNIZED_SCHEMA,
    MALFORMED_JSON
}

/**
 * Single source of truth for evaluating whether a fetched catalog page genuinely advanced,
 * resolving conflicting signals between server metadata and full-page sorted fingerprints,
 * and enforcing strategy-based continuation cursor progression.
 */
object PageAdvanceVerifier {

    fun evaluate(
        requestedPageIndex: Int,
        reportedCurrentPage: Int?,
        items: List<FetchedManhwaDraft>,
        previousFingerprints: List<String>,
        hasValidNextCursor: Boolean,
        isExplicitEndOfCatalog: Boolean = false
    ): PageAdvanceEvaluation {
        val safeRequested = requestedPageIndex.coerceAtLeast(1)
        val fp = CatalogPageResult.computeDraftPageFingerprint(items)
        val prevSet = previousFingerprints.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        val isDuplicateFingerprint = fp != null && fp.lowercase() in prevSet
        val isMetadataStale = safeRequested > 1 && reportedCurrentPage != null && reportedCurrentPage in 1 until safeRequested
        val isMetadataAdvanced = reportedCurrentPage == null || reportedCurrentPage >= safeRequested

        if (isDuplicateFingerprint) {
            return PageAdvanceEvaluation(
                decision = PageAdvanceDecision.STALE,
                pageFingerprint = fp,
                reason = if (isMetadataStale) {
                    "Metadata tertinggal (Hal. $reportedCurrentPage vs diminta Hal. $safeRequested) dan fingerprint identik penuh"
                } else {
                    "Fingerprint halaman identik penuh dengan salah satu dari 8 halaman terakhir"
                }
            )
        }

        if (isMetadataStale) {
            // Conflicting signal: server reports older current_page, YET full-page fingerprint is genuinely new!
            val note = "Anomali metadata: diminta Hal. $safeRequested tetapi server melaporkan Hal. $reportedCurrentPage; fingerprint unik sehingga tetap diterima."
            return PageAdvanceEvaluation(
                decision = PageAdvanceDecision.ANOMALY_ADVANCED,
                pageFingerprint = fp,
                anomalyNote = note,
                reason = note
            )
        }

        if (items.isEmpty() && isExplicitEndOfCatalog) {
            return PageAdvanceEvaluation(
                decision = PageAdvanceDecision.ADVANCED,
                pageFingerprint = fp,
                reason = "Akhir katalog resmi tercapai"
            )
        }

        if (reportedCurrentPage == null && fp != null && (hasValidNextCursor || isExplicitEndOfCatalog)) {
            return PageAdvanceEvaluation(
                decision = PageAdvanceDecision.ADVANCED,
                pageFingerprint = fp,
                reason = "Metadata halaman tidak tersedia, tetapi fingerprint baru dan cursor lanjutan sah"
            )
        }

        return if (isMetadataAdvanced) {
            PageAdvanceEvaluation(
                decision = PageAdvanceDecision.ADVANCED,
                pageFingerprint = fp,
                reason = "Halaman maju dengan fingerprint unik"
            )
        } else {
            PageAdvanceEvaluation(
                decision = PageAdvanceDecision.STALE,
                pageFingerprint = fp,
                reason = "Halaman tidak maju"
            )
        }
    }

    /**
     * Validates that a continuation cursor strictly differs and advances from [usedCursor]
     * and that any [FetchCursor.NextUrl] stays inside [allowedFetchHosts].
     */
    fun validateNextCursorProgression(
        usedCursor: FetchCursor,
        candidateNext: FetchCursor?,
        source: ManhwaSource,
        allowedFetchHosts: Set<String>
    ): FetchCursor? {
        if (candidateNext == null) return null
        return when (candidateNext) {
            is FetchCursor.PageNumber -> {
                val basePage = when (usedCursor) {
                    is FetchCursor.PageNumber -> usedCursor.page
                    is FetchCursor.Offset -> (usedCursor.offset / usedCursor.limit.coerceAtLeast(1)) + 1
                    else -> 0
                }
                if (candidateNext.page >= 1 && (basePage == 0 || candidateNext.page > basePage)) {
                    candidateNext
                } else {
                    null
                }
            }
            is FetchCursor.Offset -> {
                val baseOffset = (usedCursor as? FetchCursor.Offset)?.offset ?: -1
                if (candidateNext.offset > baseOffset && candidateNext.limit >= 1) {
                    candidateNext
                } else {
                    null
                }
            }
            is FetchCursor.NextUrl -> {
                val check = PaginationUrlValidator.validate(candidateNext.url, source, allowedFetchHosts)
                if (check !is ValidatedPaginationUrl.Valid) return null
                if (usedCursor is FetchCursor.NextUrl &&
                    usedCursor.url.trim().equals(check.normalizedUrl.trim(), ignoreCase = true)
                ) {
                    return null
                }
                FetchCursor.NextUrl(check.normalizedUrl)
            }
            is FetchCursor.CursorToken -> {
                val token = candidateNext.token.trim()
                if (token.isBlank()) return null
                if (usedCursor is FetchCursor.CursorToken && usedCursor.token.trim() == token) return null
                FetchCursor.CursorToken(token)
            }
        }
    }

    fun isRootOnlyPaginationUrl(rawUrl: String): Boolean {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return false
        val path = runCatching {
            if (clean.startsWith("/")) clean.substringBefore('?').substringBefore('#')
            else java.net.URI(clean).rawPath.orEmpty()
        }.getOrDefault("")
        return path.isBlank() || path == "/"
    }

    /**
     * Computes the strategy-based continuation cursor directly from the strategy that succeeded,
     * NEVER from anomalous `current_page` metadata reported by the server.
     */
    fun computeStrategyNextCursor(
        usedCursor: FetchCursor,
        actualReturnedCount: Int,
        serverNextUrl: String? = null,
        serverNextToken: String? = null,
        source: ManhwaSource,
        allowedFetchHosts: Set<String>
    ): FetchCursor? {
        if (!serverNextUrl.isNullOrBlank() && !isRootOnlyPaginationUrl(serverNextUrl)) {
            validateNextCursorProgression(usedCursor, FetchCursor.NextUrl(serverNextUrl), source, allowedFetchHosts)
                ?.let { return it }
        }
        if (!serverNextToken.isNullOrBlank()) {
            validateNextCursorProgression(usedCursor, FetchCursor.CursorToken(serverNextToken), source, allowedFetchHosts)
                ?.let { return it }
        }
        return when (usedCursor) {
            is FetchCursor.Offset -> {
                val step = actualReturnedCount.coerceAtLeast(1)
                FetchCursor.Offset(offset = usedCursor.offset + step, limit = usedCursor.limit.coerceAtLeast(1))
            }
            is FetchCursor.PageNumber -> {
                FetchCursor.PageNumber(usedCursor.page.coerceAtLeast(1) + 1)
            }
            is FetchCursor.NextUrl, is FetchCursor.CursorToken -> null
        }
    }

    /**
     * Distinguishes valid empty catalogs from unrecognized JSON schemas or malformed/truncated JSON
     * so an API shape change never masquerades as `EXHAUSTED`.
     */
    fun classifyHttp200JsonBody(
        rawBody: String,
        extractRecognizedArraySize: (org.json.JSONObject) -> Int?
    ): Http200SchemaClassification {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank()) return Http200SchemaClassification.MALFORMED_JSON
        return when {
            trimmed.startsWith("[") -> {
                val arr = runCatching { org.json.JSONArray(trimmed) }.getOrNull()
                    ?: return Http200SchemaClassification.MALFORMED_JSON
                if (arr.length() == 0) {
                    Http200SchemaClassification.RECOGNIZED_EMPTY
                } else {
                    Http200SchemaClassification.RECOGNIZED_WITH_ITEMS
                }
            }
            trimmed.startsWith("{") -> {
                val obj = runCatching { org.json.JSONObject(trimmed) }.getOrNull()
                    ?: return Http200SchemaClassification.MALFORMED_JSON
                val count = extractRecognizedArraySize(obj)
                when {
                    count == null -> Http200SchemaClassification.UNRECOGNIZED_SCHEMA
                    count == 0 -> Http200SchemaClassification.RECOGNIZED_EMPTY
                    else -> Http200SchemaClassification.RECOGNIZED_WITH_ITEMS
                }
            }
            else -> Http200SchemaClassification.MALFORMED_JSON
        }
    }

    fun statusForSchemaClassification(classification: Http200SchemaClassification): PageStatus =
        when (classification) {
            Http200SchemaClassification.RECOGNIZED_EMPTY -> PageStatus.EXHAUSTED
            Http200SchemaClassification.UNRECOGNIZED_SCHEMA -> PageStatus.UNSUPPORTED
            Http200SchemaClassification.MALFORMED_JSON -> PageStatus.TRANSIENT_FAILURE
            Http200SchemaClassification.RECOGNIZED_WITH_ITEMS -> PageStatus.HAS_NEXT
        }
}
