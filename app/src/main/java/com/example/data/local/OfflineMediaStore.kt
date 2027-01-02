package com.example.data.local

import android.content.Context
import android.net.Uri
import com.example.core.WebViewCookieBridge
import com.example.core.executeInScope
import com.example.core.withCancellableIo
import com.example.data.model.ChapterPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Persistent private file storage for downloaded offline chapter panel images.
 * Uses context.filesDir/offline_chapters (never volatile cacheDir) and performs
 * atomic staging-and-swap writes so cancelled or failed downloads never corrupt
 * a previously saved chapter.
 */
class OfflineMediaStore(
    private val baseDir: File,
    private val httpClient: OkHttpClient
) {
    constructor(context: Context, httpClient: OkHttpClient) : this(
        baseDir = File(context.applicationContext.filesDir, ROOT_DIR_NAME),
        httpClient = httpClient
    )

    companion object {
        const val ROOT_DIR_NAME = "offline_chapters"
        private const val MIN_VALID_IMAGE_BYTES = 128L

        fun sanitizeSegment(raw: String): String =
            raw.trim()
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .trim('_', '.')
                .take(80)
                .ifBlank { "item" }

        /**
         * Returns true when every file:// reference inside [pagesPayload] exists and is non-empty.
         */
        fun allLocalFilesPresent(pages: List<ChapterPage>): Boolean {
            val filePages = pages.mapNotNull { it.imageUrl?.takeIf { u -> u.startsWith("file://") } }
            if (filePages.isEmpty()) return true
            return filePages.all { uriStr ->
                val path = runCatching { Uri.parse(uriStr).path }.getOrNull()
                    ?: uriStr.removePrefix("file://")
                val f = File(path)
                f.exists() && f.isFile && f.length() > 0L
            }
        }
    }

    fun chapterDir(manhwaId: String, chapterId: String): File =
        File(File(baseDir, sanitizeSegment(manhwaId)), sanitizeSegment(chapterId))

    /**
     * Atomically downloads every HTTP image panel into a staging directory, verifies
     * non-empty image bytes for each page, and swaps into the final chapter directory.
     * On error or coroutine cancellation, cleans up staging files and leaves any
     * prior valid download completely untouched.
     *
     * Returns updated [ChapterPage] entries pointing to persistent `file://` URIs.
     */
    suspend fun downloadChapterPanelsAtomic(
        manhwaId: String,
        chapterId: String,
        pages: List<ChapterPage>,
        referer: String = "",
        cookieUrl: String = ""
    ): List<ChapterPage> = withCancellableIo(Dispatchers.IO) {
        val imagePages = pages.filter { !it.imageUrl.isNullOrBlank() }
        if (imagePages.isEmpty()) {
            return@withCancellableIo pages
        }
        val parentDir = File(baseDir, sanitizeSegment(manhwaId))
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            throw IOException("Failed to create offline storage directory.")
        }
        val finalDir = chapterDir(manhwaId, chapterId)
        val stageDir = File(parentDir, "${sanitizeSegment(chapterId)}.tmp.${UUID.randomUUID().toString().take(8)}")
        val backupDir = File(parentDir, "${sanitizeSegment(chapterId)}.bak.${UUID.randomUUID().toString().take(8)}")

        if (!stageDir.mkdirs()) {
            throw IOException("Failed to create temporary download directory.")
        }

        val stagedRelativeNames = LinkedHashMap<Int, String>()
        try {
            pages.forEachIndexed { idx, page ->
                val rawUrl = page.imageUrl?.trim().orEmpty()
                if (rawUrl.isBlank()) return@forEachIndexed
                if (rawUrl.startsWith("file://")) {
                    val existing = File(runCatching { Uri.parse(rawUrl).path }.getOrNull() ?: rawUrl.removePrefix("file://"))
                    if (!existing.exists() || existing.length() <= 0L) {
                        throw IOException("Missing local offline panel at page ${idx + 1}.")
                    }
                    val targetName = "page_${idx.toString().padStart(3, '0')}.img"
                    existing.copyTo(File(stageDir, targetName), overwrite = true)
                    stagedRelativeNames[idx] = targetName
                    return@forEachIndexed
                }

                val targetName = "page_${idx.toString().padStart(3, '0')}.img"
                val outFile = File(stageDir, targetName)
                val reqBuilder = Request.Builder().url(rawUrl)
                if (referer.startsWith("http", ignoreCase = true)) {
                    reqBuilder.header("Referer", referer)
                }
                val cookies = if (cookieUrl.startsWith("http", ignoreCase = true)) {
                    WebViewCookieBridge.cookieHeaderForUrl(cookieUrl)
                } else {
                    WebViewCookieBridge.cookieHeaderForUrl(rawUrl)
                }
                if (cookies.isNotBlank()) {
                    reqBuilder.header("Cookie", cookies)
                }

                httpClient.newCall(reqBuilder.build()).executeInScope { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} downloading panel ${idx + 1}.")
                    }
                    val body = response.body ?: throw IOException("Empty response body for panel ${idx + 1}.")
                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    if (contentType.contains("text/html")) {
                        throw IOException("Unexpected HTML response instead of image for panel ${idx + 1}.")
                    }
                    body.byteStream().use { input ->
                        outFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }

                if (!outFile.exists() || outFile.length() < MIN_VALID_IMAGE_BYTES) {
                    throw IOException("Downloaded panel ${idx + 1} is empty or incomplete.")
                }
                stagedRelativeNames[idx] = targetName
            }

            // Verify every staged image exists and is non-empty before swapping
            if (stagedRelativeNames.size != imagePages.size) {
                throw IOException("Incomplete offline chapter download.")
            }
            stagedRelativeNames.values.forEach { fileName ->
                val f = File(stageDir, fileName)
                if (!f.exists() || f.length() < MIN_VALID_IMAGE_BYTES) {
                    throw IOException("Verification failed for offline panel $fileName.")
                }
            }

            // Atomic swap preserving prior valid chapter on rename failure
            val hadPrevious = finalDir.exists()
            if (hadPrevious && !finalDir.renameTo(backupDir)) {
                throw IOException("Could not prepare existing offline chapter for replacement.")
            }
            if (!stageDir.renameTo(finalDir)) {
                if (hadPrevious) {
                    backupDir.renameTo(finalDir)
                }
                throw IOException("Failed to commit downloaded offline chapter.")
            }
            if (backupDir.exists()) {
                backupDir.deleteRecursively()
            }

            pages.mapIndexed { idx, page ->
                val rel = stagedRelativeNames[idx]
                if (rel != null) {
                    val committedFile = File(finalDir, rel)
                    page.copy(imageUrl = Uri.fromFile(committedFile).toString())
                } else {
                    page
                }
            }
        } catch (ce: CancellationException) {
            stageDir.deleteRecursively()
            throw ce
        } catch (t: Throwable) {
            stageDir.deleteRecursively()
            throw t
        }
    }

    fun deleteChapterFiles(manhwaId: String, chapterId: String) {
        runCatching {
            val dir = chapterDir(manhwaId, chapterId)
            if (dir.exists()) dir.deleteRecursively()
            val parent = dir.parentFile
            if (parent != null && parent.exists() && parent.listFiles().isNullOrEmpty()) {
                parent.delete()
            }
        }
    }

    fun deleteAllFiles() {
        runCatching {
            if (baseDir.exists()) baseDir.deleteRecursively()
        }
    }
}
