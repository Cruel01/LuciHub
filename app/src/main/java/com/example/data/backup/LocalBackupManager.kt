package com.example.data.backup

import com.example.data.model.BookmarkEntry
import com.example.data.model.BookmarkType
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaStatus
import com.example.data.model.ProgressLinePosition
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderReadingMode
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.ReadingProgress
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.ThemeScheduleMode
import com.example.data.model.normalizeTitleKey
import org.json.JSONArray
import org.json.JSONObject

const val BACKUP_SCHEMA_VERSION = 1
const val MAX_BACKUP_BYTES = 5 * 1024 * 1024 // 5 MB safety limit

data class LocalBackupSnapshot(
    val schemaVersion: Int = BACKUP_SCHEMA_VERSION,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val preferences: ReaderPreferences? = null,
    val library: List<ManhwaItem> = emptyList(),
    val progress: List<ReadingProgress> = emptyList(),
    val bookmarks: List<BookmarkEntry> = emptyList()
)

data class BackupImportSummary(
    val libraryCount: Int,
    val progressCount: Int,
    val bookmarkCount: Int,
    val preferencesApplied: Boolean
)

/**
 * Pure JSON serializer/deserializer for local LuciHub backups (zero extra dependencies,
 * strict schema version validation, and input clamping to prevent malformed imports).
 */
object LocalBackupManager {

    fun encodeBackupJson(snapshot: LocalBackupSnapshot): String {
        val root = JSONObject()
        root.put("schemaVersion", BACKUP_SCHEMA_VERSION)
        root.put("app", "LuciHub")
        root.put("exportedAtMillis", snapshot.exportedAtMillis)

        snapshot.preferences?.let { prefs ->
            val prefObj = JSONObject()
                .put("themeMode", prefs.themeMode.name)
                .put("dayStartHour", prefs.dayStartHour.coerceIn(4, 11))
                .put("nightStartHour", prefs.nightStartHour.coerceIn(15, 23))
                .put("readerFontSizeSp", prefs.readerFontSizeSp.toDouble().coerceIn(14.0, 28.0))
                .put("readerSurfaceMode", prefs.readerSurfaceMode.name)
                .put("appLanguage", if (prefs.appLanguage.equals("id", ignoreCase = true)) "id" else "en")
                .put("chapterPageSize", prefs.chapterPageSize.coerceIn(10, 100))
                .put("continuousReading", prefs.continuousReading)
                .put("autoScrollSpeedPxPerSec", prefs.autoScrollSpeedPxPerSec.coerceIn(60, 420))
                .put("progressLinePosition", prefs.progressLinePosition.name)
                .put("readingMode", prefs.readingMode.name)
                .put("lowPerformanceMode", prefs.lowPerformanceMode)
                .put("reducedMotionMode", prefs.reducedMotionMode)
            root.put("preferences", prefObj)
        }

        val libArr = JSONArray()
        snapshot.library.forEach { item ->
            if (item.id.isBlank() || item.title.isBlank()) return@forEach
            val obj = JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("normalizedKey", item.normalizedKey.ifBlank { normalizeTitleKey(item.title) })
                .put("synopsis", item.synopsis)
                .put("coverUrl", item.coverUrl)
                .put("coverRefererUrl", item.coverRefererUrl)
                .put("author", item.author)
                .put("status", item.statusEnum().name)
                .put("rating", item.rating.coerceIn(0.0, 10.0))
                .put("totalChapters", item.totalChapters.coerceAtLeast(0L))
                .put("rawTags", JSONArray(item.rawTags))
                .put("normalizedGenres", JSONArray(item.normalizedGenres))
                .put("altTitles", JSONArray(item.altTitles))
                .put("sourceNames", JSONArray(item.sourceNames))
                .put("sourceUrls", JSONArray(item.sourceUrls))
                .put("primarySourceId", item.primarySourceId)
                .put("externalId", item.externalId)
                .put("favorite", item.favorite)
                .put("readingStatus", item.readingShelfStatus().name)
                .put("manualEntry", item.manualEntry)
                .put("lastUpdatedMillis", item.effectiveUpdatedMillis())
                .put("latestChapterLabel", item.latestChapterLabel)
                .put("recentChaptersSummary", item.recentChaptersSummary)
            libArr.put(obj)
        }
        root.put("library", libArr)

        val progArr = JSONArray()
        snapshot.progress.forEach { p ->
            if (p.manhwaId.isBlank()) return@forEach
            val obj = JSONObject()
                .put("manhwaId", p.manhwaId)
                .put("manhwaTitle", p.manhwaTitle)
                .put("coverUrl", p.coverUrl)
                .put("coverRefererUrl", p.coverRefererUrl)
                .put("chapterId", p.chapterId)
                .put("chapterNumber", p.chapterNumber.coerceAtLeast(0.0))
                .put("chapterTitle", p.chapterTitle)
                .put("lastPageIndex", p.lastPageIndex.coerceAtLeast(0L))
                .put("totalPages", p.totalPages.coerceAtLeast(1L))
                .put("scrollOffset", p.scrollOffset.coerceAtLeast(0L))
                .put("percentComplete", p.percentComplete.coerceIn(0.0, 100.0))
                .put("readingSeconds", p.readingSeconds.coerceAtLeast(0L))
                .put("completed", p.completed)
                .put("genres", JSONArray(p.genres))
            progArr.put(obj)
        }
        root.put("progress", progArr)

        val bmArr = JSONArray()
        snapshot.bookmarks.forEach { b ->
            if (b.id.isBlank() || b.manhwaId.isBlank()) return@forEach
            val obj = JSONObject()
                .put("id", b.id)
                .put("manhwaId", b.manhwaId)
                .put("manhwaTitle", b.manhwaTitle)
                .put("coverUrl", b.coverUrl)
                .put("coverRefererUrl", b.coverRefererUrl)
                .put("bookmarkType", b.typeEnum().name)
                .put("chapterId", b.chapterId)
                .put("chapterNumber", b.chapterNumber.coerceAtLeast(0.0))
                .put("pageNumber", b.pageNumber.coerceAtLeast(0L))
                .put("note", b.note)
            bmArr.put(obj)
        }
        root.put("bookmarks", bmArr)

        return root.toString(2)
    }

    fun decodeBackupJson(rawJson: String): Result<LocalBackupSnapshot> {
        if (rawJson.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup file is empty."))
        }
        if (rawJson.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) {
            return Result.failure(IllegalArgumentException("Backup file size exceeds the 5 MB limit."))
        }
        return runCatching {
            val root = JSONObject(rawJson)
            val version = root.optInt("schemaVersion", -1)
            if (version != BACKUP_SCHEMA_VERSION) {
                throw IllegalArgumentException(
                    "Unsupported backup format version (v$version). Use a LuciHub v$BACKUP_SCHEMA_VERSION backup file."
                )
            }
            val exportedAt = root.optLong("exportedAtMillis", System.currentTimeMillis())

            val prefs = root.optJSONObject("preferences")?.let { p ->
                ReaderPreferences(
                    themeMode = ThemeScheduleMode.fromRaw(p.optString("themeMode")),
                    dayStartHour = p.optInt("dayStartHour", 6).coerceIn(4, 11),
                    nightStartHour = p.optInt("nightStartHour", 18).coerceIn(15, 23),
                    readerFontSizeSp = p.optDouble("readerFontSizeSp", 17.0).toFloat().coerceIn(14f, 28f),
                    readerSurfaceMode = ReaderSurfaceMode.fromRaw(p.optString("readerSurfaceMode")),
                    appLanguage = if (p.optString("appLanguage").equals("id", ignoreCase = true)) "id" else "en",
                    chapterPageSize = p.optInt("chapterPageSize", 20).coerceIn(10, 100),
                    continuousReading = p.optBoolean("continuousReading", false),
                    autoScrollSpeedPxPerSec = p.optInt("autoScrollSpeedPxPerSec", 180).coerceIn(60, 420),
                    progressLinePosition = ProgressLinePosition.fromRaw(p.optString("progressLinePosition")),
                    readingMode = ReaderReadingMode.fromRaw(p.optString("readingMode")),
                    lowPerformanceMode = p.optBoolean("lowPerformanceMode", false),
                    reducedMotionMode = p.optBoolean("reducedMotionMode", false)
                )
            }

            val library = mutableListOf<ManhwaItem>()
            val libArr = root.optJSONArray("library")
            if (libArr != null) {
                for (i in 0 until libArr.length().coerceAtMost(5000)) {
                    val obj = libArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().take(120)
                    val title = obj.optString("title").trim().take(200)
                    if (id.isBlank() || title.isBlank()) continue
                    library.add(
                        ManhwaItem(
                            id = id,
                            title = title,
                            normalizedKey = obj.optString("normalizedKey").trim().ifBlank { normalizeTitleKey(title) }.take(200),
                            synopsis = obj.optString("synopsis").take(4000),
                            coverUrl = obj.optString("coverUrl").take(600),
                            coverRefererUrl = obj.optString("coverRefererUrl").take(600),
                            author = obj.optString("author").take(120),
                            status = ManhwaStatus.fromRaw(obj.optString("status")).name,
                            rating = obj.optDouble("rating", 0.0).coerceIn(0.0, 10.0),
                            totalChapters = obj.optLong("totalChapters", 0L).coerceIn(0L, 50000L),
                            rawTags = obj.optJSONArray("rawTags").toStringList(40),
                            normalizedGenres = obj.optJSONArray("normalizedGenres").toStringList(20),
                            altTitles = obj.optJSONArray("altTitles").toStringList(20),
                            sourceNames = obj.optJSONArray("sourceNames").toStringList(10),
                            sourceUrls = obj.optJSONArray("sourceUrls").toStringList(10),
                            primarySourceId = obj.optString("primarySourceId").take(100),
                            externalId = obj.optString("externalId").take(200),
                            favorite = obj.optBoolean("favorite", false),
                            readingStatus = ReadingShelfStatus.fromRaw(obj.optString("readingStatus")).name,
                            manualEntry = obj.optBoolean("manualEntry", false),
                            lastUpdatedMillis = obj.optLong("lastUpdatedMillis", 0L).coerceAtLeast(0L),
                            latestChapterLabel = obj.optString("latestChapterLabel").take(100),
                            recentChaptersSummary = obj.optString("recentChaptersSummary").take(500)
                        )
                    )
                }
            }

            val progress = mutableListOf<ReadingProgress>()
            val progArr = root.optJSONArray("progress")
            if (progArr != null) {
                for (i in 0 until progArr.length().coerceAtMost(5000)) {
                    val obj = progArr.optJSONObject(i) ?: continue
                    val manhwaId = obj.optString("manhwaId").trim().take(128)
                    if (manhwaId.isBlank()) continue
                    val totalPages = obj.optLong("totalPages", 1L).coerceAtLeast(1L)
                    val lastPage = obj.optLong("lastPageIndex", 0L).coerceIn(0L, totalPages - 1L)
                    val pct = obj.optDouble(
                        "percentComplete",
                        (((lastPage + 1).toDouble() / totalPages.toDouble()) * 100.0)
                    ).coerceIn(0.0, 100.0)
                    progress.add(
                        ReadingProgress(
                            id = manhwaId,
                            manhwaId = manhwaId,
                            manhwaTitle = obj.optString("manhwaTitle").take(200),
                            coverUrl = obj.optString("coverUrl").take(600),
                            coverRefererUrl = obj.optString("coverRefererUrl").take(600),
                            chapterId = obj.optString("chapterId").take(200),
                            chapterNumber = obj.optDouble("chapterNumber", 1.0).coerceAtLeast(0.0),
                            chapterTitle = obj.optString("chapterTitle").take(200),
                            lastPageIndex = lastPage,
                            totalPages = totalPages,
                            scrollOffset = obj.optLong("scrollOffset", 0L).coerceAtLeast(0L),
                            percentComplete = pct,
                            readingSeconds = obj.optLong("readingSeconds", 0L).coerceAtLeast(0L),
                            completed = obj.optBoolean("completed", false),
                            genres = obj.optJSONArray("genres").toStringList(20)
                        )
                    )
                }
            }

            val bookmarks = mutableListOf<BookmarkEntry>()
            val bmArr = root.optJSONArray("bookmarks")
            if (bmArr != null) {
                for (i in 0 until bmArr.length().coerceAtMost(5000)) {
                    val obj = bmArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim().take(120)
                    val manhwaId = obj.optString("manhwaId").trim().take(128)
                    if (id.isBlank() || manhwaId.isBlank()) continue
                    bookmarks.add(
                        BookmarkEntry(
                            id = id,
                            manhwaId = manhwaId,
                            manhwaTitle = obj.optString("manhwaTitle").take(200),
                            coverUrl = obj.optString("coverUrl").take(600),
                            coverRefererUrl = obj.optString("coverRefererUrl").take(600),
                            bookmarkType = BookmarkType.fromRaw(obj.optString("bookmarkType")).name,
                            chapterId = obj.optString("chapterId").take(200),
                            chapterNumber = obj.optDouble("chapterNumber", 1.0).coerceAtLeast(0.0),
                            pageNumber = obj.optLong("pageNumber", 1L).coerceAtLeast(0L),
                            note = obj.optString("note").take(500)
                        )
                    )
                }
            }

            LocalBackupSnapshot(
                schemaVersion = version,
                exportedAtMillis = exportedAt,
                preferences = prefs,
                library = library,
                progress = progress,
                bookmarks = bookmarks
            )
        }
    }

    private fun JSONArray?.toStringList(limit: Int): List<String> {
        if (this == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until length().coerceAtMost(limit)) {
            val s = optString(i).trim()
            if (s.isNotBlank()) out.add(s)
        }
        return out
    }
}
