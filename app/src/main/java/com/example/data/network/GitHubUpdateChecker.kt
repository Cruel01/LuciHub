package com.example.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val currentVersion: String,
    val latestTag: String,
    val latestVersion: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val isUpdateAvailable: Boolean,
    val repo: String
)

class GitHubUpdateChecker(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    /**
     * Normalizes user input such as "https://github.com/owner/repo" or "owner/repo"
     * into "owner/repo". Returns empty string if invalid.
     */
    fun normalizeRepoSlug(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .trim('/')
            .removeSuffix(".git")
            .trim('/')
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else ""
    }

    suspend fun checkLatestRelease(
        rawRepo: String,
        currentVersionName: String
    ): Result<AppUpdateInfo> = withContext(Dispatchers.IO) {
        val repo = normalizeRepoSlug(rawRepo)
        if (repo.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Masukkan repositori GitHub dengan format owner/repo.")
            )
        }
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$repo/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LuciHub-Android/$currentVersionName")
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 404) {
                    return@withContext Result.failure(
                        IllegalStateException("Belum ada rilis di GitHub untuk $repo.")
                    )
                }
                if (response.code !in 200..299 || !body.trimStart().startsWith("{")) {
                    return@withContext Result.failure(
                        IllegalStateException("GitHub API mengembalikan HTTP ${response.code}.")
                    )
                }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim()
                val latestVersion = tag.removePrefix("v").removePrefix("V").trim()
                val releaseTitle = json.optString("name", tag).ifBlank { tag }
                val notes = json.optString("body", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/$repo/releases/latest")

                val assets = json.optJSONArray("assets") ?: JSONArray()
                var apkUrl = ""
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    val url = asset.optString("browser_download_url", "")
                    if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                        apkUrl = url
                        break
                    }
                }
                val safeDownload = apkUrl.ifBlank {
                    if (htmlUrl.startsWith("https://")) htmlUrl else "https://github.com/$repo/releases/latest"
                }

                val hasNewer = isNewerSemanticVersion(latestVersion, currentVersionName)
                Result.success(
                    AppUpdateInfo(
                        currentVersion = currentVersionName,
                        latestTag = tag.ifBlank { "v$latestVersion" },
                        latestVersion = latestVersion,
                        releaseTitle = releaseTitle,
                        releaseNotes = notes,
                        downloadUrl = safeDownload,
                        isUpdateAvailable = hasNewer,
                        repo = repo
                    )
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Compares dotted version strings like "1.1" > "1.0" or "2.0.0" > "1.9.4".
     */
    fun isNewerSemanticVersion(latest: String, current: String): Boolean {
        val cleanLatest = latest.removePrefix("v").removePrefix("V").substringBefore('-').trim()
        val cleanCurrent = current.removePrefix("v").removePrefix("V").substringBefore('-').trim()
        if (cleanLatest.isBlank() || cleanLatest == cleanCurrent) return false

        val lParts = cleanLatest.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val cParts = cleanCurrent.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }
}
