package com.example.data.model

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

internal fun normalizeWaveBaseUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim().trimEnd('/')
    if (trimmed.isBlank()) return ""
    return when {
        trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed
        else -> "https://$trimmed"
    }
}

enum class PageStatus {
    HAS_NEXT,
    EXHAUSTED,
    PAGINATION_LOOP,
    CURSOR_INVALID,
    TRANSIENT_FAILURE,
    UNSUPPORTED
}

enum class SourceCursorStorageState {
    READY,
    EXHAUSTED,
    PAGINATION_LOOP,
    TRANSIENT_FAILURE,
    CURSOR_INVALID,
    UNSUPPORTED
}

enum class CandidateProcessingState {
    DISCOVERED,
    PENDING_REVIEW,
    ACCEPTED,
    REJECTED
}

enum class CoverRecoveryState {
    IDLE,
    RECOVERING,
    SUCCESS,
    FAILED_TEMPORARY,
    FAILED_PERMANENT
}

sealed class FetchCursor {
    data class PageNumber(val page: Int) : FetchCursor()
    data class Offset(val offset: Int, val limit: Int = 30) : FetchCursor()
    data class NextUrl(val url: String) : FetchCursor()
    data class CursorToken(val token: String) : FetchCursor()

    fun displayPageLabel(): String = when (this) {
        is PageNumber -> "Hal. $page"
        is Offset -> {
            val safeLimit = limit.coerceAtLeast(1)
            "Hal. ${(offset / safeLimit) + 1}"
        }
        is NextUrl -> {
            val pageMatch = Regex("""(?:[?&]page=|/page/)(\d+)""", RegexOption.IGNORE_CASE).find(url)
            val p = pageMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (p != null && p >= 1) "Hal. $p" else "Hal. lanjutan"
        }
        is CursorToken -> "Cursor ${token.take(8)}"
    }

    fun approxPageNumber(): Int = when (this) {
        is PageNumber -> page.coerceAtLeast(1)
        is Offset -> (offset / limit.coerceAtLeast(1)) + 1
        is NextUrl -> Regex("""(?:[?&]page=|/page/)(\d+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        is CursorToken -> 1
    }

    fun serialize(): String {
        val obj = JSONObject().put("v", CURSOR_FORMAT_VERSION)
        when (this) {
            is PageNumber -> obj.put("type", TYPE_PAGE).put("page", page.coerceAtLeast(1))
            is Offset -> obj.put("type", TYPE_OFFSET).put("offset", offset.coerceAtLeast(0)).put("limit", limit.coerceAtLeast(1))
            is NextUrl -> obj.put("type", TYPE_NEXT_URL).put("url", url)
            is CursorToken -> obj.put("type", TYPE_TOKEN).put("token", token)
        }
        return obj.toString()
    }

    companion object {
        const val CURSOR_FORMAT_VERSION = 1
        private const val TYPE_PAGE = "page"
        private const val TYPE_OFFSET = "offset"
        private const val TYPE_NEXT_URL = "next_url"
        private const val TYPE_TOKEN = "cursor"

        fun deserialize(raw: String?, source: ManhwaSource? = null): CursorDecodeResult {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return CursorDecodeResult.Empty

            // Migrate legacy plain positive integer cursors (e.g. "1", "3") cleanly to v1 PageNumber
            trimmed.toIntOrNull()?.let { legacyPage ->
                return if (legacyPage >= 1) {
                    CursorDecodeResult.Valid(PageNumber(legacyPage))
                } else {
                    CursorDecodeResult.Invalid(trimmed, "Nomor halaman cursor tidak valid ($legacyPage)")
                }
            }

            if (!trimmed.startsWith("{")) {
                return CursorDecodeResult.Invalid(trimmed, "Format cursor tidak dikenali")
            }

            return try {
                val obj = JSONObject(trimmed)
                val version = obj.optInt("v", -1)
                if (version != CURSOR_FORMAT_VERSION) {
                    return CursorDecodeResult.Invalid(trimmed, "Versi cursor tidak didukung (v=$version)")
                }
                when (obj.optString("type", "").trim()) {
                    TYPE_PAGE -> {
                        if (!obj.has("page") || obj.isNull("page")) {
                            return CursorDecodeResult.Invalid(trimmed, "Field page hilang")
                        }
                        val page = obj.optInt("page", -1)
                        if (page < 1) {
                            CursorDecodeResult.Invalid(trimmed, "Nomor halaman harus >= 1")
                        } else {
                            CursorDecodeResult.Valid(PageNumber(page))
                        }
                    }
                    TYPE_OFFSET -> {
                        if (!obj.has("offset") || obj.isNull("offset")) {
                            return CursorDecodeResult.Invalid(trimmed, "Field offset hilang")
                        }
                        val offset = obj.optInt("offset", -1)
                        val limit = obj.optInt("limit", 30)
                        if (offset < 0 || limit <= 0) {
                            CursorDecodeResult.Invalid(trimmed, "Nilai offset/limit tidak valid")
                        } else {
                            CursorDecodeResult.Valid(Offset(offset = offset, limit = limit))
                        }
                    }
                    TYPE_NEXT_URL -> {
                        val url = obj.optString("url", "").trim()
                        val check = PaginationUrlValidator.validate(url, source)
                        if (check is ValidatedPaginationUrl.Valid) {
                            CursorDecodeResult.Valid(NextUrl(check.normalizedUrl))
                        } else {
                            val reason = (check as ValidatedPaginationUrl.Rejected).reason
                            CursorDecodeResult.Invalid(trimmed, reason)
                        }
                    }
                    TYPE_TOKEN -> {
                        val token = obj.optString("token", "").trim()
                        if (token.isBlank()) {
                            CursorDecodeResult.Invalid(trimmed, "Token cursor kosong")
                        } else {
                            CursorDecodeResult.Valid(CursorToken(token))
                        }
                    }
                    else -> CursorDecodeResult.Invalid(trimmed, "Tipe cursor tidak dikenal")
                }
            } catch (e: Exception) {
                CursorDecodeResult.Invalid(trimmed, e.message ?: "Cursor JSON korup")
            }
        }
    }
}

sealed class CursorDecodeResult {
    data class Valid(val cursor: FetchCursor) : CursorDecodeResult()
    data object Empty : CursorDecodeResult()
    data class Invalid(val raw: String, val reason: String) : CursorDecodeResult()
}

object CursorPairKey {
    const val ALL_GENRES_KEY = "_all_"

    fun normalizeGenre(genre: String?): String {
        val clean = genre.orEmpty().trim()
        return if (clean.isBlank() || clean.equals("Semua", ignoreCase = true) || clean == ALL_GENRES_KEY) {
            ALL_GENRES_KEY
        } else {
            clean.lowercase()
        }
    }

    fun encode(sourceId: String, genre: String?): String {
        val s = URLEncoder.encode(sourceId.trim(), "UTF-8")
        val g = URLEncoder.encode(normalizeGenre(genre), "UTF-8")
        return "$s|$g"
    }

    fun decode(key: String): Pair<String, String>? {
        val parts = key.split('|')
        if (parts.size != 2) return null
        return runCatching {
            URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts[1], "UTF-8")
        }.getOrNull()
    }
}

sealed class ValidatedPaginationUrl {
    data class Valid(val normalizedUrl: String, val host: String) : ValidatedPaginationUrl()
    data class Rejected(val reason: String) : ValidatedPaginationUrl()
}

object PaginationUrlValidator {
    private val localOrPrivateHosts = setOf("localhost", "127.0.0.1", "0.0.0.0", "::1", "[::1]")

    fun validate(
        rawUrl: String,
        source: ManhwaSource? = null,
        allowedFetchHosts: Set<String> = emptySet()
    ): ValidatedPaginationUrl {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ValidatedPaginationUrl.Rejected("URL paginasi kosong")

        val resolved = if (source != null && trimmed.startsWith("/")) {
            val base = normalizeWaveBaseUrl(source.baseUrl).trimEnd('/')
            if (base.isBlank()) trimmed else "$base$trimmed"
        } else {
            trimmed
        }

        val uri = runCatching { URI(resolved) }.getOrNull()
            ?: return ValidatedPaginationUrl.Rejected("URI paginasi tidak valid")

        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") {
            return ValidatedPaginationUrl.Rejected("Skema URL tidak diizinkan: $scheme")
        }
        if (!uri.userInfo.isNullOrBlank()) {
            return ValidatedPaginationUrl.Rejected("URL paginasi tidak boleh memuat kredensial")
        }
        val targetHost = uri.host?.lowercase()?.trim('.').orEmpty()
        if (targetHost.isBlank()) {
            return ValidatedPaginationUrl.Rejected("Host URL paginasi kosong")
        }

        if (source != null && source.baseUrl.isNotBlank()) {
            val sourceUri = runCatching { URI(normalizeWaveBaseUrl(source.baseUrl)) }.getOrNull()
            val sourceScheme = sourceUri?.scheme?.lowercase().orEmpty()
            val sourceHost = sourceUri?.host?.lowercase()?.trim('.').orEmpty()

            // Block cross-scheme downgrade from HTTPS source to HTTP next_url
            if (sourceScheme == "https" && scheme != "https") {
                return ValidatedPaginationUrl.Rejected("Downgrade skema HTTPS ke HTTP ditolak")
            }

            if (sourceHost.isNotBlank()) {
                val sourceIsLocal = sourceHost in localOrPrivateHosts
                val targetIsLocal = targetHost in localOrPrivateHosts || isPrivateIpLiteral(targetHost)
                if (targetIsLocal && (!sourceIsLocal || targetHost != sourceHost)) {
                    return ValidatedPaginationUrl.Rejected("Host lokal/privat tidak diizinkan: $targetHost")
                }

                val normalizedAllowlist = allowedFetchHosts.map { it.trim().lowercase().trim('.') }.toSet()
                val allowedByPolicy = if (normalizedAllowlist.isNotEmpty()) {
                    targetHost in normalizedAllowlist
                } else {
                    isAllowedHostForSource(targetHost, sourceHost, source.adapterType)
                }
                if (!allowedByPolicy) {
                    return ValidatedPaginationUrl.Rejected("Host URL paginasi tidak cocok kebijakan sumber ($targetHost)")
                }
            }
        } else if (allowedFetchHosts.isNotEmpty()) {
            val normalizedAllowlist = allowedFetchHosts.map { it.trim().lowercase().trim('.') }.toSet()
            if (targetHost in localOrPrivateHosts || isPrivateIpLiteral(targetHost)) {
                return ValidatedPaginationUrl.Rejected("Host lokal/privat tidak diizinkan: $targetHost")
            }
            if (targetHost !in normalizedAllowlist) {
                return ValidatedPaginationUrl.Rejected("Host URL paginasi di luar allowlist ($targetHost)")
            }
        } else if (targetHost in localOrPrivateHosts || isPrivateIpLiteral(targetHost)) {
            return ValidatedPaginationUrl.Rejected("Host lokal/privat tanpa sumber tidak diizinkan")
        }

        return ValidatedPaginationUrl.Valid(uri.toASCIIString(), targetHost)
    }

    fun isTrustedOriginForCredentials(
        targetUrl: String,
        source: ManhwaSource,
        trustedCredentialHosts: Set<String> = emptySet()
    ): Boolean {
        val check = validate(targetUrl, source, allowedFetchHosts = trustedCredentialHosts)
        return check is ValidatedPaginationUrl.Valid
    }

    private fun isAllowedHostForSource(targetHost: String, sourceHost: String, adapterType: String): Boolean {
        if (targetHost == sourceHost) return true
        val rootDomain = extractRegistrableDomain(sourceHost)
        val targetRoot = extractRegistrableDomain(targetHost)
        if (rootDomain.isNotBlank() && rootDomain == targetRoot) return true
        if (adapterType == AdapterType.MANGADEX.name || sourceHost.contains("mangadex.org")) {
            if (targetHost == "api.mangadex.org" || targetHost.endsWith(".mangadex.org")) return true
        }
        return false
    }

    private fun extractRegistrableDomain(host: String): String {
        val clean = host.trim('.').lowercase()
        val parts = clean.split('.').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[parts.lastIndex - 1]}.${parts.last()}" else clean
    }

    private fun isPrivateIpLiteral(host: String): Boolean {
        val clean = host.trim('[', ']')
        if (clean.startsWith("10.") || clean.startsWith("192.168.") || clean.startsWith("169.254.")) return true
        val parts = clean.split('.')
        if (parts.size == 4 && parts[0] == "172") {
            val second = parts[1].toIntOrNull() ?: return false
            if (second in 16..31) return true
        }
        return false
    }
}

data class CatalogPageResult(
    val sourceId: String,
    val sourceName: String = "",
    val items: List<com.example.data.network.FetchedManhwaDraft> = emptyList(),
    val nextCursor: FetchCursor? = null,
    val rawItemCount: Int = items.size,
    val pageFingerprint: String? = null,
    val status: PageStatus,
    val errorMessage: String = "",
    val currentCursorLabel: String = "",
    val httpCode: Int = 0,
    val endpointUrl: String = "",
    val errorDetail: String = "",
    val rejectedJunkCount: Int = 0,
    val failureCategory: FetchFailureCategory = FetchFailureCategory.NONE,
    val finalUrl: String = endpointUrl,
    val contentType: String = "",
    val responseSnippet: String = "",
    val reportedCurrentPage: Int? = null,
    val reportedTotalPages: Int? = null,
    val attempts: List<FetchAttemptDiagnostic> = emptyList(),
    val anomalyNotes: List<String> = emptyList(),
    val verifierDecision: String = "",
    val logicalPageIndex: Int = 1,
    val schemaRecognized: Boolean = true,
    val httpDurationMs: Long = 0L,
    val parsingDurationMs: Long = 0L,
    val qualityGateDurationMs: Long = 0L,
    val responseOutcome: CatalogResponseOutcome = when {
        items.isNotEmpty() || rawItemCount > 0 -> CatalogResponseOutcome.PARSED_WITH_ITEMS
        status == PageStatus.EXHAUSTED -> CatalogResponseOutcome.RECOGNIZED_EMPTY
        !schemaRecognized -> CatalogResponseOutcome.SCHEMA_UNRECOGNIZED
        else -> CatalogResponseOutcome.HTTP_ERROR
    }
) {
    companion object {
        /**
         * Computes a deterministic full-page identity fingerprint from the deduplicated, sorted
         * set of item identities so reordering or partial overlap never falsely triggers a loop.
         */
        fun computeFingerprint(keys: List<String>): String? {
            val cleaned = keys
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
            if (cleaned.isEmpty()) return null
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(cleaned.joinToString("\n").toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }

        fun computeDraftPageFingerprint(
            items: List<com.example.data.network.FetchedManhwaDraft>
        ): String? {
            val keys = items.map { draft ->
                val ext = draft.externalId.trim().lowercase()
                if (ext.isNotBlank()) return@map "ext:$ext"
                val url = draft.sourceUrl.trim()
                if (url.isNotBlank()) {
                    val canon = runCatching {
                        val u = URI(url)
                        val host = u.host?.lowercase()?.removePrefix("www.").orEmpty()
                        val path = u.rawPath.orEmpty().lowercase().replace(Regex("/+"), "/").trimEnd('/')
                        if (host.isNotBlank()) "url:$host$path" else ""
                    }.getOrDefault("")
                    if (canon.isNotBlank()) return@map canon
                }
                "title:${draft.normalizedKey.ifBlank { normalizeTitleKey(draft.title) }}"
            }
            return computeFingerprint(keys)
        }
    }
}

/**
 * Durable staging checkpoint persisted before processing page candidates so a mid-page
 * quota cutoff or process restart never loses remaining candidates when site ordering shifts.
 */
data class PendingPageCheckpoint(
    val sourceId: String,
    val genreKey: String,
    val requestedCursor: FetchCursor?,
    val nextCursor: FetchCursor?,
    val logicalPageIndex: Int,
    val pageFingerprint: String,
    val candidates: List<com.example.data.network.FetchedManhwaDraft>,
    val nextCandidateIndex: Int = 0,
    val nextIsExhausted: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class SourceCandidateRecord(
    val candidateKey: String,
    val sourceId: String,
    val genreKey: String,
    val normalizedTitleKey: String,
    val state: CandidateProcessingState,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject()
        .put("k", candidateKey)
        .put("s", sourceId)
        .put("g", genreKey)
        .put("t", normalizedTitleKey)
        .put("st", state.name)
        .put("ts", updatedAtMillis)

    companion object {
        fun fromJson(obj: JSONObject): SourceCandidateRecord? {
            val k = obj.optString("k", "").trim()
            val s = obj.optString("s", "").trim()
            val t = obj.optString("t", "").trim()
            val stName = obj.optString("st", "").trim()
            val st = runCatching { CandidateProcessingState.valueOf(stName) }.getOrNull() ?: return null
            if (k.isBlank() || s.isBlank()) return null
            return SourceCandidateRecord(
                candidateKey = k,
                sourceId = s,
                genreKey = obj.optString("g", CursorPairKey.ALL_GENRES_KEY),
                normalizedTitleKey = t,
                state = st,
                updatedAtMillis = obj.optLong("ts", 0L)
            )
        }
    }
}

data class SourceWaveStatus(
    val sourceId: String,
    val sourceName: String = "",
    val genre: String = CursorPairKey.ALL_GENRES_KEY,
    val cursor: FetchCursor? = null,
    val cursorInvalidReason: String = "",
    val storageState: SourceCursorStorageState = SourceCursorStorageState.READY,
    val lastPageItemsCount: Int = 0,
    val errorMessage: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val logicalPageIndex: Int = 1
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", sourceId)
        .put("name", sourceName)
        .put("genre", genre)
        .put("cursor", cursor?.serialize().orEmpty())
        .put("invalidReason", cursorInvalidReason)
        .put("state", storageState.name)
        .put("count", lastPageItemsCount)
        .put("err", errorMessage)
        .put("ts", updatedAtMillis)
        .put("logicalPage", logicalPageIndex.coerceAtLeast(1))

    companion object {
        fun fromJson(obj: JSONObject, source: ManhwaSource? = null): SourceWaveStatus? {
            val id = obj.optString("id", "").trim()
            if (id.isBlank()) return null
            val rawCursor = obj.optString("cursor", "")
            val decoded = FetchCursor.deserialize(rawCursor, source)
            val parsedState = runCatching {
                SourceCursorStorageState.valueOf(obj.optString("state", "READY"))
            }.getOrDefault(SourceCursorStorageState.READY)
            val finalState = if (decoded is CursorDecodeResult.Invalid) {
                SourceCursorStorageState.CURSOR_INVALID
            } else {
                parsedState
            }
            val parsedLogical = obj.optInt("logicalPage", 0).takeIf { it >= 1 }
                ?: (decoded as? CursorDecodeResult.Valid)?.cursor?.approxPageNumber()
                ?: 1
            return SourceWaveStatus(
                sourceId = id,
                sourceName = obj.optString("name", ""),
                genre = obj.optString("genre", CursorPairKey.ALL_GENRES_KEY),
                cursor = (decoded as? CursorDecodeResult.Valid)?.cursor,
                cursorInvalidReason = obj.optString("invalidReason", "")
                    .ifBlank { (decoded as? CursorDecodeResult.Invalid)?.reason.orEmpty() },
                storageState = finalState,
                lastPageItemsCount = obj.optInt("count", 0),
                errorMessage = obj.optString("err", ""),
                updatedAtMillis = obj.optLong("ts", 0L),
                logicalPageIndex = parsedLogical
            )
        }
    }
}

data class CoverRecoveryStatusEntry(
    val key: String,
    val state: CoverRecoveryState = CoverRecoveryState.IDLE,
    val attemptCount: Int = 0,
    val lastAttemptAtMillis: Long = 0L,
    val nextRetryAfterMillis: Long = 0L,
    val lastError: String = ""
)

object CoverRecoveryKey {
    fun build(sourceId: String, canonicalSeriesUrl: String): String {
        val cleanSource = sourceId.trim().lowercase().ifBlank { "default" }
        val cleanUrl = normalizeWaveBaseUrl(canonicalSeriesUrl).lowercase()
        return CursorPairKey.encode(cleanSource, cleanUrl)
    }
}
