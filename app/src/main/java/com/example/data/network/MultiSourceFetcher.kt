package com.example.data.network

import com.example.data.model.AdapterType
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.normalizeTitleKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class FetchedManhwaDraft(
    val externalId: String,
    val title: String,
    val normalizedKey: String,
    val synopsis: String,
    val coverUrl: String,
    val author: String,
    val status: ManhwaStatus,
    val rating: Double,
    val totalChapters: Long,
    val rawTags: List<String>,
    val sourceId: String,
    val sourceName: String,
    val sourceUrl: String
)

data class SourceFetchResult(
    val sourceId: String,
    val sourceName: String,
    val items: List<FetchedManhwaDraft>,
    val statusMessage: String,
    val success: Boolean
)

class MultiSourceFetcher(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val userAgent = "HalamanManhwaReader/1.0 (Android; okhttp)"

    private fun executeGet(url: String): Pair<Int, String> {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/html;q=0.9")
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            return response.code to body
        }
    }

    suspend fun fetchFromSource(
        source: ManhwaSource,
        query: String = ""
    ): SourceFetchResult = withContext(Dispatchers.IO) {
        when (source.adapter()) {
            AdapterType.MANGADEX -> fetchMangaDex(source, query)
            AdapterType.HEAN_CMS -> fetchHeanCms(source, query)
            AdapterType.MADARA -> fetchMadara(source, query)
            AdapterType.CUSTOM_JSON -> fetchCustomJson(source, query)
            AdapterType.MANUAL -> SourceFetchResult(
                sourceId = source.id,
                sourceName = source.name,
                items = emptyList(),
                statusMessage = "Sumber manual — dikelola langsung lewat CRUD.",
                success = true
            )
        }
    }

    private fun fetchMangaDex(source: ManhwaSource, query: String): SourceFetchResult {
        return try {
            val base = source.baseUrl.trimEnd('/').ifBlank { "https://api.mangadex.org" }
            val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
            val url = buildString {
                append("$base/manga?limit=15&includes[]=cover_art&includes[]=author")
                append("&contentRating[]=safe&contentRating[]=suggestive")
                append("&originalLanguage[]=ko")
                append("&order[followedCount]=desc")
                if (query.isNotBlank()) {
                    append("&title=$encodedQuery")
                }
            }
            val (code, body) = executeGet(url)
            if (code !in 200..299) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    "HTTP $code dari MangaDex API.", false
                )
            }
            val root = JSONObject(body)
            val data = root.optJSONArray("data") ?: JSONArray()
            val drafts = mutableListOf<FetchedManhwaDraft>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val attr = obj.optJSONObject("attributes") ?: continue
                val titleObj = attr.optJSONObject("title")
                val title = titleObj?.optString("en")?.takeIf { it.isNotBlank() }
                    ?: titleObj?.optString("id")?.takeIf { it.isNotBlank() }
                    ?: titleObj?.keys()?.asSequence()?.firstOrNull()?.let { titleObj.optString(it) }
                    ?: continue

                val descObj = attr.optJSONObject("description")
                val synopsis = descObj?.optString("id")?.takeIf { it.isNotBlank() }
                    ?: descObj?.optString("en")?.takeIf { it.isNotBlank() }
                    ?: ""

                val tagsArr = attr.optJSONArray("tags") ?: JSONArray()
                val rawTags = mutableListOf<String>()
                for (t in 0 until tagsArr.length()) {
                    val tagObj = tagsArr.optJSONObject(t)?.optJSONObject("attributes")?.optJSONObject("name")
                    val name = tagObj?.optString("en").orEmpty()
                    if (name.isNotBlank()) rawTags.add(name)
                }

                val status = when (attr.optString("status").lowercase()) {
                    "ongoing" -> ManhwaStatus.ONGOING
                    "completed" -> ManhwaStatus.COMPLETED
                    "hiatus" -> ManhwaStatus.HIATUS
                    else -> ManhwaStatus.UNKNOWN
                }

                var coverFile = ""
                var authorName = ""
                val rels = obj.optJSONArray("relationships") ?: JSONArray()
                for (r in 0 until rels.length()) {
                    val rel = rels.optJSONObject(r) ?: continue
                    when (rel.optString("type")) {
                        "cover_art" -> coverFile = rel.optJSONObject("attributes")?.optString("fileName").orEmpty()
                        "author" -> if (authorName.isBlank()) {
                            authorName = rel.optJSONObject("attributes")?.optString("name").orEmpty()
                        }
                    }
                }
                val coverUrl = if (coverFile.isNotBlank()) {
                    "https://uploads.mangadex.org/covers/$id/$coverFile.512.jpg"
                } else ""

                val lastChap = attr.optString("lastChapter").toLongOrNull() ?: 0L
                drafts.add(
                    FetchedManhwaDraft(
                        externalId = id,
                        title = title,
                        normalizedKey = normalizeTitleKey(title),
                        synopsis = synopsis.take(1500),
                        coverUrl = coverUrl,
                        author = authorName,
                        status = status,
                        rating = 0.0,
                        totalChapters = lastChap,
                        rawTags = rawTags.take(20),
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceUrl = "https://mangadex.org/title/$id"
                    )
                )
            }
            SourceFetchResult(
                source.id, source.name, drafts,
                "Berhasil memuat ${drafts.size} manhwa dari MangaDex API.", true
            )
        } catch (e: Exception) {
            SourceFetchResult(
                source.id, source.name, emptyList(),
                "Gagal terhubung ke MangaDex: ${e.localizedMessage ?: "error jaringan"}", false
            )
        }
    }

    /**
     * Adapter for HeanCMS-based sites such as luacomic.org (queries public /query endpoint).
     * Reports honest HTTP / anti-bot status when blocked by Cloudflare or changed paths.
     */
    private fun fetchHeanCms(source: ManhwaSource, query: String): SourceFetchResult {
        return try {
            val cleanBase = source.baseUrl.trimEnd('/')
            val uri = URI(cleanBase)
            val host = uri.host ?: return SourceFetchResult(
                source.id, source.name, emptyList(),
                "URL sumber tidak valid: ${source.baseUrl}", false
            )
            val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
            val candidateUrls = listOfNotNull(
                if (host.startsWith("api.")) {
                    "$cleanBase/query?series_type=Comic&perPage=20&page=1${if (query.isNotBlank()) "&query_string=$encodedQuery" else ""}"
                } else {
                    "https://api.$host/query?series_type=Comic&perPage=20&page=1${if (query.isNotBlank()) "&query_string=$encodedQuery" else ""}"
                },
                "$cleanBase/api/query?series_type=Comic&perPage=20&page=1${if (query.isNotBlank()) "&query_string=$encodedQuery" else ""}"
            )

            var lastError = "Endpoint tidak merespons."
            for (url in candidateUrls) {
                try {
                    val (code, body) = executeGet(url)
                    if (code in 200..299 && body.trimStart().startsWith("{")) {
                        val root = JSONObject(body)
                        val arr = root.optJSONArray("data") ?: root.optJSONArray("results") ?: JSONArray()
                        val drafts = parseHeanCmsArray(arr, source, cleanBase)
                        if (drafts.isNotEmpty()) {
                            return SourceFetchResult(
                                source.id, source.name, drafts,
                                "Berhasil memuat ${drafts.size} judul dari ${source.name}.", true
                            )
                        }
                        lastError = "Respons JSON diterima namun katalog kosong."
                    } else if (code == 403 || code == 503) {
                        lastError = "HTTP $code — situs mungkin dilindungi Cloudflare/anti-bot."
                    } else {
                        lastError = "HTTP $code dari $url"
                    }
                } catch (e: Exception) {
                    lastError = e.localizedMessage ?: "Koneksi ditolak."
                }
            }
            SourceFetchResult(source.id, source.name, emptyList(), lastError, false)
        } catch (e: Exception) {
            SourceFetchResult(
                source.id, source.name, emptyList(),
                "Gagal memuat ${source.name}: ${e.localizedMessage ?: "error"}", false
            )
        }
    }

    private fun parseHeanCmsArray(
        arr: JSONArray,
        source: ManhwaSource,
        baseUrl: String
    ): List<FetchedManhwaDraft> {
        val drafts = mutableListOf<FetchedManhwaDraft>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
            val slug = obj.optString("series_slug").ifBlank { obj.optString("id") }
            val thumb = obj.optString("thumbnail")
            val coverUrl = when {
                thumb.startsWith("http") -> thumb
                thumb.isNotBlank() -> "$baseUrl/${thumb.trimStart('/')}"
                else -> ""
            }
            val desc = obj.optString("description").replace(Regex("<[^>]*>"), "").trim()
            val tagsArr = obj.optJSONArray("tags") ?: JSONArray()
            val rawTags = mutableListOf<String>()
            for (t in 0 until tagsArr.length()) {
                val item = tagsArr.opt(t)
                when (item) {
                    is JSONObject -> item.optString("name").takeIf { it.isNotBlank() }?.let(rawTags::add)
                    is String -> if (item.isNotBlank()) rawTags.add(item)
                }
            }
            val status = when (obj.optString("status").lowercase()) {
                "ongoing" -> ManhwaStatus.ONGOING
                "completed" -> ManhwaStatus.COMPLETED
                "hiatus" -> ManhwaStatus.HIATUS
                else -> ManhwaStatus.UNKNOWN
            }
            val chapCount = obj.optLong("total_chapters", obj.optJSONObject("meta")?.optLong("chapters_count", 0L) ?: 0L)
            drafts.add(
                FetchedManhwaDraft(
                    externalId = slug,
                    title = title,
                    normalizedKey = normalizeTitleKey(title),
                    synopsis = desc.take(1500),
                    coverUrl = coverUrl,
                    author = obj.optString("author"),
                    status = status,
                    rating = obj.optDouble("rating", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    totalChapters = chapCount.coerceAtLeast(0L),
                    rawTags = rawTags.take(20),
                    sourceId = source.id,
                    sourceName = source.name,
                    sourceUrl = if (slug.isNotBlank()) "$baseUrl/series/$slug" else baseUrl
                )
            )
        }
        return drafts
    }

    private fun fetchMadara(source: ManhwaSource, query: String): SourceFetchResult {
        return try {
            val base = source.baseUrl.trimEnd('/')
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "$base/wp-json/wp/v2/wp-manga?per_page=15${if (query.isNotBlank()) "&search=$encoded" else ""}"
            val (code, body) = executeGet(url)
            if (code !in 200..299 || !body.trimStart().startsWith("[")) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    "HTTP $code — endpoint WordPress REST Madara tidak tersedia.", false
                )
            }
            val arr = JSONArray(body)
            val drafts = mutableListOf<FetchedManhwaDraft>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optJSONObject("title")?.optString("rendered")
                    ?.replace(Regex("<[^>]*>"), "")?.trim().orEmpty()
                if (title.isBlank()) continue
                val excerpt = obj.optJSONObject("excerpt")?.optString("rendered")
                    ?.replace(Regex("<[^>]*>"), "")?.trim().orEmpty()
                val link = obj.optString("link").ifBlank { base }
                drafts.add(
                    FetchedManhwaDraft(
                        externalId = obj.optString("id"),
                        title = title,
                        normalizedKey = normalizeTitleKey(title),
                        synopsis = excerpt.take(1500),
                        coverUrl = "",
                        author = "",
                        status = ManhwaStatus.ONGOING,
                        rating = 0.0,
                        totalChapters = 0L,
                        rawTags = emptyList(),
                        sourceId = source.id,
                        sourceName = source.name,
                        sourceUrl = link
                    )
                )
            }
            SourceFetchResult(
                source.id, source.name, drafts,
                "Berhasil memuat ${drafts.size} judul dari ${source.name}.", true
            )
        } catch (e: Exception) {
            SourceFetchResult(
                source.id, source.name, emptyList(),
                "Gagal memuat WordPress Madara: ${e.localizedMessage ?: "error"}", false
            )
        }
    }

    private fun fetchCustomJson(source: ManhwaSource, query: String): SourceFetchResult {
        return try {
            val (code, body) = executeGet(source.baseUrl.trim())
            if (code !in 200..299) {
                return SourceFetchResult(
                    source.id, source.name, emptyList(),
                    "HTTP $code dari URL JSON kustom.", false
                )
            }
            val arr = if (body.trimStart().startsWith("[")) {
                JSONArray(body)
            } else {
                val root = JSONObject(body)
                root.optJSONArray("data") ?: root.optJSONArray("items") ?: root.optJSONArray("results") ?: JSONArray()
            }
            val drafts = parseHeanCmsArray(arr, source, source.baseUrl.trimEnd('/'))
                .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
            SourceFetchResult(
                source.id, source.name, drafts,
                "Berhasil memuat ${drafts.size} judul dari feed JSON kustom.", true
            )
        } catch (e: Exception) {
            SourceFetchResult(
                source.id, source.name, emptyList(),
                "Gagal parsing JSON kustom: ${e.localizedMessage ?: "error"}", false
            )
        }
    }

    suspend fun fetchMangaDexChapters(
        manhwaId: String,
        externalId: String,
        sourceName: String
    ): List<ChapterSummary> = withContext(Dispatchers.IO) {
        if (externalId.isBlank()) return@withContext emptyList()
        try {
            val url = "https://api.mangadex.org/manga/$externalId/feed?limit=25&translatedLanguage[]=en&translatedLanguage[]=id&order[chapter]=desc&contentRating[]=safe&contentRating[]=suggestive"
            val (code, body) = executeGet(url)
            if (code !in 200..299) return@withContext emptyList()
            val arr = JSONObject(body).optJSONArray("data") ?: JSONArray()
            val list = mutableListOf<ChapterSummary>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val attr = obj.optJSONObject("attributes") ?: continue
                val num = attr.optString("chapter").toDoubleOrNull() ?: (arr.length() - i).toDouble()
                val title = attr.optString("title").ifBlank { "Bab ${if (num % 1.0 == 0.0) num.toInt() else num}" }
                val pages = attr.optInt("pages", 10).coerceAtLeast(1)
                list.add(
                    ChapterSummary(
                        id = id,
                        manhwaId = manhwaId,
                        number = num,
                        title = title,
                        sourceName = sourceName,
                        externalUrl = "https://mangadex.org/chapter/$id",
                        pageCount = pages
                    )
                )
            }
            list.sortedByDescending { it.number }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchMangaDexChapterPages(chapterId: String): List<ChapterPage> = withContext(Dispatchers.IO) {
        if (chapterId.isBlank()) return@withContext emptyList()
        try {
            val (code, body) = executeGet("https://api.mangadex.org/at-home/server/$chapterId")
            if (code !in 200..299) return@withContext emptyList()
            val root = JSONObject(body)
            val baseUrl = root.optString("baseUrl")
            val chapterObj = root.optJSONObject("chapter") ?: return@withContext emptyList()
            val hash = chapterObj.optString("hash")
            val dataArr = chapterObj.optJSONArray("dataSaver") ?: chapterObj.optJSONArray("data") ?: JSONArray()
            val folder = if (chapterObj.has("dataSaver")) "data-saver" else "data"
            val pages = mutableListOf<ChapterPage>()
            for (i in 0 until dataArr.length()) {
                val file = dataArr.optString(i)
                if (file.isNotBlank()) {
                    pages.add(ChapterPage(index = i, imageUrl = "$baseUrl/$folder/$hash/$file"))
                }
            }
            pages
        } catch (_: Exception) {
            emptyList()
        }
    }
}
