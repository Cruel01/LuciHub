package com.example.data.ai

import android.util.Log
import com.example.data.model.CanonicalGenres
import com.example.data.model.ManhwaItem
import com.example.data.model.ReadingProgress
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class GenreNormalizationInput(
    val manhwaId: String,
    val title: String,
    val synopsis: String,
    val rawTags: List<String>
)

data class GenreNormalizationResult(
    val manhwaId: String,
    val normalizedGenres: List<String>
)

data class AiRecommendationDraft(
    val manhwaId: String,
    val title: String,
    val coverUrl: String,
    val matchScore: Int,
    val reason: String,
    val suggestedGenres: List<String>
)

data class TitleQueryExpansion(
    val primaryVariants: List<String>,
    val coreKeywords: List<String>,
    val allAliases: List<String>,
    val relatedThemes: List<String> = emptyList()
)

class GeminiAiService {
    private val normalizeSchema = Schema.obj(
        properties = mapOf(
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "manhwaId" to Schema.string(description = "Exact manhwaId from input"),
                        "normalizedGenres" to Schema.array(
                            items = Schema.enumeration(values = CanonicalGenres.ALL),
                            description = "2 to 5 canonical genres matching tags and synopsis"
                        )
                    )
                ),
                description = "List of normalized manhwa genre mappings"
            )
        )
    )

    private val recommendationSchema = Schema.obj(
        properties = mapOf(
            "recommendations" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "manhwaId" to Schema.string(description = "Exact manhwaId from catalog"),
                        "matchScore" to Schema.integer(description = "Match percentage 50 to 99"),
                        "reason" to Schema.string(description = "Concise Indonesian explanation referencing user history/genres"),
                        "suggestedGenres" to Schema.array(
                            items = Schema.enumeration(values = CanonicalGenres.ALL),
                            description = "1 to 3 relevant canonical genres"
                        )
                    )
                ),
                description = "Up to 5 personalized recommendations ordered by matchScore descending"
            )
        )
    )

    private fun buildJsonConfig(schema: Schema, level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryNormalizeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildJsonConfig(normalizeSchema, ThinkingLevel.LOW)
        )
    }

    private val fallbackNormalizeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildJsonConfig(normalizeSchema, ThinkingLevel.MINIMAL)
        )
    }

    private val primaryRecommendModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildJsonConfig(recommendationSchema, ThinkingLevel.LOW)
        )
    }

    private val fallbackRecommendModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildJsonConfig(recommendationSchema, ThinkingLevel.MINIMAL)
        )
    }

    private val queryExpansionSchema = Schema.obj(
        properties = mapOf(
            "officialTitles" to Schema.array(
                items = Schema.string(description = "Official or popular alternative English scanlation titles"),
                description = "Up to 5 alternative English titles used by scanlation or webtoon sites"
            ),
            "koreanOrRomanized" to Schema.array(
                items = Schema.string(description = "Original Korean, Japanese, Chinese, or romanized title"),
                description = "Up to 3 original/romanized titles if known"
            ),
            "coreKeywords" to Schema.array(
                items = Schema.string(description = "Short 1-3 word distinctive English keyword phrase with the EXACT same meaning/title as query"),
                description = "Up to 3 short search phrases such as 'golden spoon' or exact synonym of the query"
            ),
            "relatedThemes" to Schema.array(
                items = Schema.string(description = "Closely related but DIFFERENT story trope/theme keyword for secondary discovery"),
                description = "Up to 3 related trope keywords (example: if query is 'reincarnation', put 'regression', 'transmigration', 'second chance' here — NEVER inside officialTitles or coreKeywords)"
            )
        )
    )

    private val primarySearchExpandModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = queryExpansionSchema
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackSearchExpandModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = queryExpansionSchema
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun runStreamingJson(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: String
    ): String {
        val streamCollect: suspend (GenerativeModel) -> String = { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val text = chunk.text
                if (!text.isNullOrEmpty()) buffer.append(text)
            }
            buffer.toString()
        }

        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { streamCollect(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient failure; failing over to gemini-3.5-flash-lite", e)
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) { streamCollect(fallback) }
    }

    suspend fun normalizeGenres(
        inputs: List<GenreNormalizationInput>
    ): Result<List<GenreNormalizationResult>> {
        if (inputs.isEmpty()) return Result.success(emptyList())
        return try {
            val allowed = CanonicalGenres.ALL.joinToString(", ")
            val batch = inputs.take(25).joinToString("\n") { item ->
                val tags = item.rawTags.joinToString(", ").ifBlank { "(tidak ada tag)" }
                val syn = item.synopsis.take(260).replace("\n", " ")
                "- id: ${item.manhwaId} | judul: ${item.title} | tag mentah: [$tags] | sinopsis: $syn"
            }
            val prompt = """
                Kamu adalah kurator katalog manhwa lintas situs.
                Normalisasikan tag genre mentah dari berbagai situs scanlation ke kategori kanonikal standar berikut:
                [$allowed]
                Aturan:
                1. Samakan sinonim (contoh: Humour/Funny/Gag -> Comedy; Martial Arts/Wuxia -> Murim; Magic/Dungeons -> Fantasy; Thriller/Suspense -> Thriller).
                2. Jika salah satu situs tidak menuliskan genre tertentu (misal Comedy atau Romance) padahal sinopsis/judul jelas menunjukkannya, tambahkan genre tersebut.
                3. Kembalikan 2 hingga 5 genre kanonikal per judul. Pertahankan manhwaId persis seperti input.

                Data:
                $batch
            """.trimIndent()

            val rawJson = runStreamingJson(primaryNormalizeModel, fallbackNormalizeModel, prompt)
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("Model AI mengembalikan respons kosong."))
            }

            val root = JSONObject(rawJson)
            val arr = root.getJSONArray("items")
            val results = mutableListOf<GenreNormalizationResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.getString("manhwaId")
                val genresArr = obj.getJSONArray("normalizedGenres")
                val genres = (0 until genresArr.length())
                    .map { genresArr.getString(it) }
                    .distinct()
                    .take(6)
                results.add(GenreNormalizationResult(manhwaId = id, normalizedGenres = genres))
            }
            Result.success(results)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Genre normalization timed out", e)
            Result.failure(IllegalStateException("Normalisasi AI habis waktu. Coba lagi sebentar."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Genre normalization failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateRecommendations(
        catalog: List<ManhwaItem>,
        progressList: List<ReadingProgress>,
        favoriteTitles: List<String>
    ): Result<List<AiRecommendationDraft>> {
        if (catalog.isEmpty()) {
            return Result.failure(IllegalStateException("Tambahkan atau sinkronkan minimal 1 manhwa untuk rekomendasi AI."))
        }
        return try {
            val historyLines = progressList
                .sortedByDescending { it.readingSeconds }
                .take(10)
                .joinToString("\n") { p ->
                    "- ${p.manhwaTitle} | genre: ${p.genres.joinToString(", ")} | progres: ${p.percentComplete.toInt()}% | durasi: ${p.readingSeconds / 60} menit"
                }
                .ifBlank { "- Belum ada riwayat bacaan tercatat." }

            val favLine = favoriteTitles.take(10).joinToString(", ").ifBlank { "(belum ada)" }

            val candidates = catalog.take(30).joinToString("\n") { item ->
                "- id: ${item.id} | judul: ${item.title} | genre: ${item.effectiveGenres().joinToString(", ")} | rating: ${item.rating} | status: ${item.status} | sinopsis: ${item.synopsis.take(160).replace("\n", " ")}"
            }

            val prompt = """
                Kamu adalah mesin rekomendasi manhwa personal berbasis riwayat bacaan pengguna.
                Analisis preferensi genre, durasi baca, dan favorit pengguna lalu pilih hingga 5 judul terbaik dari Katalog.
                Berikan skor kecocokan (50-99) dan alasan singkat Bahasa Indonesia yang hangat dan spesifik.

                Riwayat Bacaan Pengguna:
                $historyLines

                Favorit/Bookmark:
                $favLine

                Katalog Tersedia:
                $candidates
            """.trimIndent()

            val rawJson = runStreamingJson(primaryRecommendModel, fallbackRecommendModel, prompt)
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("Model AI mengembalikan respons kosong."))
            }

            val catalogById = catalog.associateBy { it.id }
            val root = JSONObject(rawJson)
            val arr = root.getJSONArray("recommendations")
            val drafts = mutableListOf<AiRecommendationDraft>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.getString("manhwaId")
                val item = catalogById[id] ?: continue
                val score = obj.optInt("matchScore", 78).coerceIn(50, 99)
                val reason = obj.optString("reason", "Cocok dengan pola bacaan dan genre favoritmu.")
                val gArr = obj.optJSONArray("suggestedGenres")
                val genres = if (gArr != null) {
                    (0 until gArr.length()).map { gArr.getString(it) }.distinct().take(4)
                } else {
                    item.effectiveGenres().take(3)
                }
                drafts.add(
                    AiRecommendationDraft(
                        manhwaId = item.id,
                        title = item.title,
                        coverUrl = item.coverUrl,
                        matchScore = score,
                        reason = reason,
                        suggestedGenres = genres
                    )
                )
            }
            Result.success(drafts.sortedByDescending { it.matchScore }.take(5))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI recommendations timed out", e)
            Result.failure(IllegalStateException("Rekomendasi AI habis waktu. Coba lagi sebentar."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI recommendations failed", e)
            Result.failure(e)
        }
    }

    /**
     * Expands a user's manhwa search query into alternative English scanlation titles,
     * Korean/romanized names, and short distinctive search keywords using fast Gemini Flash-Lite.
     * Uses a tight timeout so interactive search never stalls.
     */
    suspend fun expandManhwaSearchQuery(rawQuery: String): Result<TitleQueryExpansion> {
        val clean = rawQuery.trim()
        if (clean.length < 2) {
            return Result.success(TitleQueryExpansion(emptyList(), emptyList(), emptyList()))
        }
        return try {
            val prompt = """
                You help a manhwa/webtoon reader find a comic across scanlation sites that often translate Korean/Japanese/Chinese titles differently.
                Input title query: "$clean"

                Return JSON with:
                - officialTitles: up to 5 well-known English official or alternate fan-translation titles that match this exact comic (example: if user types "here come the golden spoon", include "Say Ah, The Golden Spoon Is Entering")
                - koreanOrRomanized: up to 3 original/romanized titles if known
                - coreKeywords: up to 3 short 1-3 word distinctive English phrases with the SAME meaning as the query (do NOT mix different tropes like putting "regression" when the user asked "reincarnation")
                - relatedThemes: up to 3 closely related but DISTINCT story trope/theme words for secondary discovery (example: if query is "reincarnation", include "regression", "transmigration", "second chance"; leave empty if the query is a very specific proper noun title)

                Do not invent unrelated series. Keep entries concise.
            """.trimIndent()

            val rawJson = withTimeout(6_500L) {
                runStreamingJson(primarySearchExpandModel, fallbackSearchExpandModel, prompt)
            }
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("Respons ekspansi pencarian kosong."))
            }
            val root = JSONObject(rawJson)
            fun readArr(key: String): List<String> {
                val arr = root.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length())
                    .mapNotNull { arr.optString(it, "").trim().takeIf { s -> s.length >= 2 && !s.equals("null", true) } }
                    .distinct()
            }
            val official = readArr("officialTitles").take(5)
            val original = readArr("koreanOrRomanized").take(3)
            val keywords = readArr("coreKeywords").take(3)
            val relatedThemes = readArr("relatedThemes").take(3)
            val all = (official + original).distinct().take(8)
            Result.success(
                TitleQueryExpansion(
                    primaryVariants = official,
                    coreKeywords = keywords,
                    allAliases = all,
                    relatedThemes = relatedThemes
                )
            )
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Search query expansion timed out; falling back to local keywords", e)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Search query expansion failed; falling back to local keywords", e)
            Result.failure(e)
        }
    }
}
