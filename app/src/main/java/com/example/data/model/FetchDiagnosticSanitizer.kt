package com.example.data.model

import com.example.BuildConfig
import java.net.URI
import java.util.Locale

/**
 * Central switch controlling visibility of the temporary technical diagnostics card & copy button
 * inside `BulkGetResultDialog`. Defaults to [BuildConfig.DEBUG] and can be overridden in tests.
 */
object FetchDiagnosticsConfig {
    @Volatile
    var overrideForTesting: Boolean? = null

    val SHOW_TEMPORARY_FETCH_DIAGNOSTICS: Boolean
        get() = overrideForTesting ?: BuildConfig.DEBUG

    const val MAX_VISIBLE_ATTEMPTS_IN_DIALOG = 12
    const val MAX_SNIPPET_LENGTH = 180
}

/**
 * Reason why a single-source batch wave stopped. Kept orthogonal from [PageStatus] and
 * [FetchFailureCategory] so UI messaging never conflates scan limits with exhaustion or blocks.
 */
enum class WaveCompletionReason {
    QUOTA_REACHED,
    SCAN_LIMIT_REACHED,
    ATTEMPT_BUDGET_REACHED,
    SOURCE_EXHAUSTED,
    LOOP_DETECTED,
    CURSOR_INVALID,
    BLOCKED_OR_FAILED,
    UNSUPPORTED
}

data class FetchWaveTimingBreakdown(
    val totalWaveDurationMs: Long = 0L,
    val httpDurationMs: Long = 0L,
    val parsingDurationMs: Long = 0L,
    val qualityGateDurationMs: Long = 0L,
    val persistenceDurationMs: Long = 0L,
    val checkpointDurationMs: Long = 0L
)

/**
 * Sanitized diagnostic record for one HTTP / fallback / WebView attempt during catalog pagination.
 */
data class FetchAttemptDiagnostic(
    val strategyName: String,
    val requestedUrl: String = "",
    val finalUrl: String = "",
    val redirectUrl: String = "",
    val httpCode: Int = 0,
    val contentType: String = "",
    val itemCount: Int = 0,
    val rawItemCount: Int = itemCount,
    val validItemCount: Int = itemCount,
    val rejectedJunkCount: Int = 0,
    val reportedCurrentPage: Int? = null,
    val reportedTotalPages: Int? = null,
    val pageFingerprint: String = "",
    val verifierDecision: String = "",
    val failureCategory: FetchFailureCategory = FetchFailureCategory.NONE,
    val reason: String = "",
    val responseSnippet: String = "",
    val durationMs: Long = 0L,
    val logicalPageIndex: Int = 1
)

/**
 * Sanitizes URLs, redirect targets, headers, snippets, and error strings BEFORE storing,
 * displaying, or copying diagnostics.
 */
object FetchDiagnosticSanitizer {
    private val SENSITIVE_QUERY_KEYS = setOf(
        "token",
        "access_token",
        "key",
        "apikey",
        "api_key",
        "auth",
        "authorization",
        "sig",
        "signature",
        "cookie",
        "session",
        "sid",
        "expires"
    )

    private val SENSITIVE_HEADER_KEYS = setOf(
        "authorization",
        "cookie",
        "set-cookie",
        "proxy-authorization"
    )

    private val BEARER_PATTERN = Regex("""(?i)\b(bearer|basic)\s+[A-Za-z0-9\-._~+/]+=*""")
    private val INLINE_KV_PATTERN = Regex(
        """(?i)\b(token|access_token|apikey|api_key|auth|authorization|sig|signature|cookie|session|sid|expires)\s*([=:])\s*([^\s&;,\"']+)"""
    )
    private val INLINE_URL_PATTERN = Regex("""https?://[^\s\"'<>]+""")

    fun sanitizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            val uri = URI(trimmed)
            val rawQuery = uri.rawQuery
            val sanitizedQuery = if (rawQuery.isNullOrBlank()) {
                null
            } else {
                rawQuery.split('&').joinToString("&") { part ->
                    val eqIdx = part.indexOf('=')
                    if (eqIdx < 0) {
                        val keyLower = part.lowercase(Locale.ROOT)
                        if (keyLower in SENSITIVE_QUERY_KEYS) "$part=REDACTED" else part
                    } else {
                        val rawKey = part.substring(0, eqIdx)
                        val keyLower = rawKey.lowercase(Locale.ROOT)
                        if (keyLower in SENSITIVE_QUERY_KEYS) "$rawKey=REDACTED" else part
                    }
                }
            }
            val safeUserInfo = if (!uri.userInfo.isNullOrBlank()) "REDACTED" else null
            val portPart = if (uri.port != -1) ":${uri.port}" else ""
            val userPart = if (safeUserInfo != null) "$safeUserInfo@" else ""
            val schemePart = if (!uri.scheme.isNullOrBlank()) "${uri.scheme}://" else ""
            val hostPart = uri.host.orEmpty()
            val pathPart = uri.rawPath.orEmpty()
            val queryPart = if (!sanitizedQuery.isNullOrBlank()) "?$sanitizedQuery" else ""
            "$schemePart$userPart$hostPart$portPart$pathPart$queryPart"
        }.getOrElse {
            sanitizeText(trimmed, maxLength = 300)
        }
    }

    fun sanitizeHeaders(headers: Map<String, String>): Map<String, String> =
        headers.filterKeys { key -> key.trim().lowercase(Locale.ROOT) !in SENSITIVE_HEADER_KEYS }

    fun sanitizeText(raw: String, maxLength: Int = FetchDiagnosticsConfig.MAX_SNIPPET_LENGTH): String {
        if (raw.isBlank()) return ""
        var text = raw.replace(Regex("""\s+"""), " ").trim()
        text = INLINE_URL_PATTERN.replace(text) { match -> sanitizeUrl(match.value) }
        text = BEARER_PATTERN.replace(text) { match -> "${match.groupValues[1]} REDACTED" }
        text = INLINE_KV_PATTERN.replace(text) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}REDACTED"
        }
        return if (text.length > maxLength) text.take(maxLength - 1).trimEnd() + "…" else text
    }

    fun sanitizeAttempt(attempt: FetchAttemptDiagnostic): FetchAttemptDiagnostic =
        attempt.copy(
            strategyName = attempt.strategyName.trim().take(64),
            requestedUrl = sanitizeUrl(attempt.requestedUrl),
            finalUrl = sanitizeUrl(attempt.finalUrl),
            redirectUrl = sanitizeUrl(attempt.redirectUrl),
            contentType = attempt.contentType.trim().take(64),
            pageFingerprint = attempt.pageFingerprint.trim().take(32),
            verifierDecision = attempt.verifierDecision.trim().take(48),
            reason = sanitizeText(attempt.reason),
            responseSnippet = sanitizeText(attempt.responseSnippet)
        )

    fun formatDiagnosticsReport(
        sourceName: String,
        completionReason: WaveCompletionReason,
        pageStatus: PageStatus,
        failureCategory: FetchFailureCategory,
        logicalPageIndex: Int,
        attempts: List<FetchAttemptDiagnostic>
    ): String = buildString {
        appendLine("LuciHub Fetch Diagnostics")
        appendLine("Situs: $sourceName")
        appendLine("Hal. Logis: $logicalPageIndex")
        appendLine("WaveReason: ${completionReason.name}")
        appendLine("PageStatus: ${pageStatus.name}")
        appendLine("FailureCategory: ${failureCategory.name}")
        appendLine("Total Attempts: ${attempts.size}")
        attempts.forEachIndexed { idx, raw ->
            val a = sanitizeAttempt(raw)
            append("#${idx + 1} [${a.strategyName}]")
            if (a.httpCode > 0) append(" HTTP ${a.httpCode}")
            append(" raw=${a.rawItemCount} valid=${a.validItemCount} junk=${a.rejectedJunkCount}")
            if (a.durationMs > 0L) append(" ${a.durationMs}ms")
            if (a.reportedCurrentPage != null) append(" cur=${a.reportedCurrentPage}")
            if (a.reportedTotalPages != null) append(" total=${a.reportedTotalPages}")
            if (a.verifierDecision.isNotBlank()) append(" verdict=${a.verifierDecision}")
            if (a.failureCategory != FetchFailureCategory.NONE) append(" fail=${a.failureCategory.name}")
            if (a.requestedUrl.isNotBlank()) append(" url=${a.requestedUrl}")
            if (a.redirectUrl.isNotBlank()) append(" redirect=${a.redirectUrl}")
            if (a.reason.isNotBlank()) append(" reason=${a.reason}")
            if (a.responseSnippet.isNotBlank()) append(" snippet=\"${a.responseSnippet}\"")
            appendLine()
        }
    }.trimEnd()
}
