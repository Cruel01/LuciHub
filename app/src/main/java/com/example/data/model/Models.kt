package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

// --- Safe Enum Helpers ---
enum class AdapterType(val label: String) {
    AUTO_GENERAL("Otomatis"),
    MANGADEX("MangaDex API"),
    HEAN_CMS("HeanCMS"),
    IKEN_CMS("Iken CMS"),
    ASURA_NEXT("Asura Next.js"),
    MADARA("WordPress Madara"),
    CUSTOM_JSON("JSON API Kustom"),
    MANUAL("Manual");

    companion object {
        fun fromRaw(raw: String?): AdapterType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO_GENERAL
    }
}

enum class ManhwaStatus(val label: String) {
    ONGOING("Berlanjut"),
    COMPLETED("Tamat"),
    HIATUS("Hiatus"),
    UNKNOWN("Tidak Diketahui");

    companion object {
        fun fromRaw(raw: String?): ManhwaStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class ReadingShelfStatus(val labelId: String, val labelEn: String) {
    NONE("Belum Diatur", "Unset"),
    READING("Sedang Dibaca", "Reading"),
    PLAN_TO_READ("Rencana Baca", "Plan to Read"),
    COMPLETED("Selesai", "Completed"),
    ON_HOLD("Ditunda", "On Hold");

    fun displayLabel(isEn: Boolean = false): String = if (isEn) labelEn else labelId

    companion object {
        val SHELVES = listOf(READING, PLAN_TO_READ, COMPLETED, ON_HOLD)

        fun fromRaw(raw: String?): ReadingShelfStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class BookmarkType {
    TITLE,
    PAGE;

    companion object {
        fun fromRaw(raw: String?): BookmarkType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TITLE
    }
}

enum class ThemeScheduleMode(val label: String) {
    AUTO_SCHEDULE("Otomatis Waktu"),
    LIGHT("Terang"),
    DARK("Gelap"),
    SYSTEM("Ikuti Sistem");

    companion object {
        fun fromRaw(raw: String?): ThemeScheduleMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO_SCHEDULE
    }
}

enum class ReaderSurfaceMode(val label: String) {
    WARM_CREAM("Krem"),
    SEPIA("Sepia"),
    DARK("Gelap"),
    FOLLOW_APP("Ikuti Aplikasi");

    companion object {
        fun fromRaw(raw: String?): ReaderSurfaceMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FOLLOW_APP
    }
}

enum class ProgressLinePosition(val labelId: String, val labelEn: String) {
    TOP("Atas", "Top"),
    BOTTOM("Bawah", "Bottom"),
    LEFT("Kiri", "Left"),
    RIGHT("Kanan", "Right"),
    HIDDEN("Sembunyi", "Off");

    companion object {
        fun fromRaw(raw: String?): ProgressLinePosition =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BOTTOM
    }
}

enum class ReaderReadingMode(val labelId: String, val labelEn: String) {
    VERTICAL_SCROLL("Vertikal", "Vertical"),
    HORIZONTAL_PAGED("Horizontal", "Horizontal");

    fun displayLabel(isEn: Boolean = false): String = if (isEn) labelEn else labelId

    companion object {
        fun fromRaw(raw: String?): ReaderReadingMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: VERTICAL_SCROLL
    }
}

enum class ReloadScopeMode {
    ALL,
    SOURCE,
    GENRE
}

// --- Canonical Genre List ---
object CanonicalGenres {
    val ALL = listOf(
        "Action",
        "Adventure",
        "Comedy",
        "Drama",
        "Fantasy",
        "Horror",
        "Isekai",
        "Murim",
        "Mystery",
        "Psychological",
        "Romance",
        "Sci-Fi",
        "Slice of Life",
        "Sports",
        "Supernatural",
        "Thriller"
    )

    val FEATURED_HOME = listOf(
        "Action",
        "Romance",
        "Fantasy",
        "Comedy",
        "Murim",
        "Slice of Life"
    )

    val QUICK_DISCOVERY_THEMES = listOf(
        "Reincarnation",
        "Regression",
        "Murim",
        "Villainess",
        "Dungeon",
        "System",
        "Academy",
        "Returner"
    )
}

// --- Firestore Models (@Keep + @IgnoreExtraProperties + No `id` in write maps) ---

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Pembaca LuciHub",
    val photoUrl: String? = null,
    val totalReadingSeconds: Long = 0L,
    val chaptersRead: Long = 0L,
    val booksCompleted: Long = 0L,
    val streakDays: Long = 0L,
    val xpPoints: Long = 0L,
    val unlockedBadges: List<String> = emptyList(),
    val lastReadDate: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LeaderboardEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Pembaca",
    val photoUrl: String? = null,
    val xpPoints: Long = 0L,
    val chaptersRead: Long = 0L,
    val totalReadingSeconds: Long = 0L,
    val streakDays: Long = 0L,
    val badgeCount: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ManhwaSource(
    @DocumentId val id: String = "",
    val name: String = "",
    val baseUrl: String = "",
    val adapterType: String = AdapterType.AUTO_GENERAL.name,
    val enabled: Boolean = true,
    val lastSyncStatus: String = "Belum disinkronkan",
    val lastSyncedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun adapter(): AdapterType = AdapterType.fromRaw(adapterType)
}

@Keep
@IgnoreExtraProperties
data class ManhwaItem(
    @DocumentId val id: String = "",
    val title: String = "",
    val normalizedKey: String = "",
    val synopsis: String = "",
    val coverUrl: String = "",
    val author: String = "",
    val status: String = ManhwaStatus.ONGOING.name,
    val rating: Double = 0.0,
    val totalChapters: Long = 0L,
    val rawTags: List<String> = emptyList(),
    val normalizedGenres: List<String> = emptyList(),
    val altTitles: List<String> = emptyList(),
    val sourceNames: List<String> = emptyList(),
    val sourceUrls: List<String> = emptyList(),
    val primarySourceId: String = "",
    val externalId: String = "",
    val favorite: Boolean = false,
    val readingStatus: String = ReadingShelfStatus.NONE.name,
    val manualEntry: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val latestChapterLabel: String = "",
    val recentChaptersSummary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun statusEnum(): ManhwaStatus = ManhwaStatus.fromRaw(status)
    fun readingShelfStatus(): ReadingShelfStatus = ReadingShelfStatus.fromRaw(readingStatus)
    fun effectiveGenres(): List<String> =
        normalizedGenres.ifEmpty { rawTags.take(6) }

    fun primarySourceBadge(): String =
        sourceBadgeCode(sourceNames.firstOrNull().orEmpty())

    fun effectiveUpdatedMillis(): Long =
        lastUpdatedMillis.takeIf { it > 0L } ?: updatedAt?.toDate()?.time ?: 0L

    fun parsedRecentChapters(): List<Pair<String, Long>> =
        recentChaptersSummary.split("||")
            .mapNotNull { entry ->
                val parts = entry.split("::")
                val label = parts.getOrNull(0)?.trim().orEmpty()
                if (label.isBlank()) null
                else label to (parts.getOrNull(1)?.toLongOrNull() ?: effectiveUpdatedMillis())
            }
            .take(3)
}

@Keep
@IgnoreExtraProperties
data class ReadingProgress(
    @DocumentId val id: String = "",
    val manhwaId: String = "",
    val manhwaTitle: String = "",
    val coverUrl: String = "",
    val chapterId: String = "",
    val chapterNumber: Double = 1.0,
    val chapterTitle: String = "",
    val lastPageIndex: Long = 0L,
    val totalPages: Long = 1L,
    val scrollOffset: Long = 0L,
    val percentComplete: Double = 0.0,
    val readingSeconds: Long = 0L,
    val completed: Boolean = false,
    val genres: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BookmarkEntry(
    @DocumentId val id: String = "",
    val manhwaId: String = "",
    val manhwaTitle: String = "",
    val coverUrl: String = "",
    val bookmarkType: String = BookmarkType.TITLE.name,
    val chapterId: String = "",
    val chapterNumber: Double = 1.0,
    val pageNumber: Long = 1L,
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun typeEnum(): BookmarkType = BookmarkType.fromRaw(bookmarkType)
}

@Keep
@IgnoreExtraProperties
data class AiRecommendation(
    @DocumentId val id: String = "",
    val manhwaId: String = "",
    val title: String = "",
    val coverUrl: String = "",
    val matchScore: Long = 80L,
    val reason: String = "",
    val suggestedGenres: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReadingSession(
    @DocumentId val id: String = "",
    val manhwaId: String = "",
    val manhwaTitle: String = "",
    val genres: List<String> = emptyList(),
    val durationSeconds: Long = 0L,
    val chaptersIncrement: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

// --- Chapter & Reader Domain Models ---
enum class ChapterAccessStatus {
    OK,
    PAYWALLED,
    BLOCKED,
    EMPTY
}

data class ChapterPagesResult(
    val pages: List<ChapterPage> = emptyList(),
    val status: ChapterAccessStatus = if (pages.isNotEmpty()) ChapterAccessStatus.OK else ChapterAccessStatus.EMPTY,
    val coinPrice: Int = 0,
    val unlockAtMillis: Long = 0L,
    val message: String = "",
    val filteredNoiseCount: Int = 0
)

data class ChapterSummary(
    val id: String,
    val manhwaId: String,
    val number: Double,
    val title: String,
    val sourceName: String,
    val externalUrl: String = "",
    val pageCount: Int = 8,
    val offlineSaved: Boolean = false,
    val languageCode: String = "id",
    val publishedAtMillis: Long = 0L,
    val thumbnailUrl: String = "",
    val isLocked: Boolean = false,
    val coinPrice: Int = 0,
    val unlockAtMillis: Long = 0L,
    val lockReason: String = ""
)

data class ChapterPage(
    val index: Int,
    val imageUrl: String? = null,
    val textParagraph: String? = null
)

data class ReaderPreferences(
    val themeMode: ThemeScheduleMode = ThemeScheduleMode.AUTO_SCHEDULE,
    val dayStartHour: Int = 6,
    val nightStartHour: Int = 18,
    val readerFontSizeSp: Float = 17f,
    val readerSurfaceMode: ReaderSurfaceMode = ReaderSurfaceMode.FOLLOW_APP,
    val hideControlsOnScroll: Boolean = true,
    val appLanguage: String = "id",
    val chapterPageSize: Int = 20,
    val githubReleasesRepo: String = "",
    val recentSearches: List<String> = emptyList(),
    val fetchPageCursors: Map<String, Int> = emptyMap(),
    val continuousReading: Boolean = false,
    val autoScrollSpeedPxPerSec: Int = 180,
    val progressLinePosition: ProgressLinePosition = ProgressLinePosition.BOTTOM,
    val readingMode: ReaderReadingMode = ReaderReadingMode.VERTICAL_SCROLL
)

data class BatchDownloadState(
    val active: Boolean = false,
    val manhwaId: String = "",
    val completed: Int = 0,
    val total: Int = 0,
    val failed: Int = 0,
    val currentChapterTitle: String = ""
)

// --- Gamification Badges ---
data class AchievementBadge(
    val id: String,
    val title: String,
    val description: String,
    val iconKey: String,
    val xpReward: Int
)

object AchievementCatalog {
    val ALL = listOf(
        AchievementBadge("first_chapter", "Bab Pertama", "Mulai membaca bab pertamamu di LuciHub.", "menu_book", 50),
        AchievementBadge("chapter_10", "Pembaca Tekun", "Selesaikan 10 bab manhwa.", "local_fire_department", 150),
        AchievementBadge("night_owl", "Pembaca Malam", "Baca selama 15 menit pada jam malam.", "nights_stay", 120),
        AchievementBadge("collector_5", "Kolektor Rak", "Simpan 5 judul ke favorit atau bookmark.", "bookmark", 100),
        AchievementBadge("multi_source", "Penjelajah Sumber", "Hubungkan minimal 2 sumber situs aktif.", "public", 150),
        AchievementBadge("offline_ready", "Siap Offline", "Unduh bab untuk dibaca tanpa internet.", "download_done", 100),
        AchievementBadge("genre_master", "Kurator Genre", "Normalisasi genre lintas situs dengan AI.", "auto_awesome", 200),
        AchievementBadge("marathon_1h", "Maraton 1 Jam", "Total waktu baca mencapai 60 menit.", "schedule", 250),
        AchievementBadge("streak_3", "Konsisten 3 Hari", "Pertahankan kebiasaan baca 3 hari beruntun.", "emoji_events", 200)
    )

    fun evaluateUnlocked(
        existing: Set<String>,
        chaptersRead: Long,
        totalSeconds: Long,
        bookmarkCount: Int,
        activeSourceCount: Int,
        offlineChapterCount: Int,
        streakDays: Long,
        aiNormalizedUsed: Boolean,
        readAtNight: Boolean
    ): Set<String> {
        val unlocked = existing.toMutableSet()
        if (chaptersRead >= 1) unlocked.add("first_chapter")
        if (chaptersRead >= 10) unlocked.add("chapter_10")
        if (readAtNight && totalSeconds >= 900L) unlocked.add("night_owl")
        if (bookmarkCount >= 5) unlocked.add("collector_5")
        if (activeSourceCount >= 2) unlocked.add("multi_source")
        if (offlineChapterCount >= 1) unlocked.add("offline_ready")
        if (aiNormalizedUsed) unlocked.add("genre_master")
        if (totalSeconds >= 3600L) unlocked.add("marathon_1h")
        if (streakDays >= 3) unlocked.add("streak_3")
        return unlocked
    }
}

fun normalizeTitleKey(title: String): String =
    title.lowercase()
        .replace(Regex("[^a-z0-9\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

fun sourceBadgeCode(sourceName: String): String {
    val lower = sourceName.lowercase()
    return when {
        lower.contains("mangadex") -> "MD"
        lower.contains("lua") -> "LUA"
        lower.contains("valir") -> "VLR"
        lower.contains("asura") -> "ASR"
        lower.contains("nyx") -> "NYX"
        lower.contains("vortex") -> "VTX"
        lower.contains("manual") -> "MAN"
        sourceName.isBlank() -> "SRC"
        else -> sourceName.replace(Regex("[^A-Za-z0-9]"), "").take(3).uppercase().ifBlank { "SRC" }
    }
}

private val chapterNumberRegex = Regex("""(?:ch(?:apter)?|bab|ep(?:isode)?)\s*[.#:\-]?\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
private val fallbackNumberRegex = Regex("""(\d+(?:\.\d+)?)""")

/**
 * Extracts a numeric chapter index from labels like "Chapter 42", "Bab 12.5", or "Ch. 108".
 */
fun extractChapterNumber(raw: String?): Double? {
    if (raw.isNullOrBlank()) return null
    val match = chapterNumberRegex.find(raw) ?: fallbackNumberRegex.find(raw)
    return match?.groupValues?.getOrNull(1)?.toDoubleOrNull()
}

/**
 * Computes how many unread chapters are ahead of the user's last recorded reading position.
 * Returns 0 if the user has no reading progress yet for this title or is already caught up.
 */
fun computeUnreadChaptersCount(item: ManhwaItem, progress: ReadingProgress?): Int {
    if (progress == null) return 0
    val readChapter = progress.chapterNumber.coerceAtLeast(0.0)
    val latestFromLabel = extractChapterNumber(item.latestChapterLabel) ?: 0.0
    val latestFromRecent = item.parsedRecentChapters()
        .mapNotNull { extractChapterNumber(it.first) }
        .maxOrNull() ?: 0.0
    val latestAvailable = maxOf(
        item.totalChapters.toDouble().coerceAtLeast(0.0),
        latestFromLabel,
        latestFromRecent
    )
    if (latestAvailable <= 0.0) return 0
    val diff = kotlin.math.floor(latestAvailable) - kotlin.math.floor(readChapter)
    return if (diff >= 1.0) diff.toInt().coerceAtMost(999) else 0
}

/**
 * Strips raw markdown links, HTML tags, "---" footers, and MangaDex official-translation
 * reference sections so descriptions stay clean, readable, and story-focused.
 */
fun cleanSynopsisText(raw: String): String {
    if (raw.isBlank() || raw.trim().equals("null", ignoreCase = true)) return ""
    var text = raw.replace("\r\n", "\n").replace("\r", "\n")
    // Strip HTML tags first
    text = text.replace(Regex("<[^>]*>"), " ")
    // Drop trailing metadata sections commonly appended on MangaDex
    val cutMarkers = listOf(
        Regex("\\n\\s*---+[\\s\\S]*$"),
        Regex("\\n?\\s*\\*\\*\\s*Original\\s+Webtoon[\\s\\S]*$", RegexOption.IGNORE_CASE),
        Regex("\\n?\\s*\\*\\*\\s*Original\\s+Novel[\\s\\S]*$", RegexOption.IGNORE_CASE),
        Regex("\\n?\\s*\\*\\*\\s*Official\\s+Translations?[\\s\\S]*$", RegexOption.IGNORE_CASE),
        Regex("\\n?\\s*\\*\\*\\s*Alt(ernate)?\\s+Titles?[\\s\\S]*$", RegexOption.IGNORE_CASE),
        Regex("\\n?\\s*\\*\\*\\s*Links?[\\s\\S]*$", RegexOption.IGNORE_CASE),
        Regex("\\n?\\s*Original\\s+Webtoon\\s*:[\\s\\S]*$", RegexOption.IGNORE_CASE),
        Regex("\\n?\\s*Official\\s+Translations?\\s*:[\\s\\S]*$", RegexOption.IGNORE_CASE)
    )
    cutMarkers.forEach { rx -> text = text.replace(rx, "") }
    // Convert markdown links [Label](url) -> Label, drop bare URLs & stray emphasis
    text = text.replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
    text = text.replace(Regex("https?://\\S+"), "")
    text = text.replace(Regex("[*_`~]+"), "")
    text = text.lines()
        .map { it.trim() }
        .filter { line ->
            line.isNotBlank() &&
                !line.equals("---", ignoreCase = true) &&
                !line.startsWith("Source:", ignoreCase = true)
        }
        .joinToString("\n\n")
        .replace(Regex("[ \\t]{2,}"), " ")
        .trim()
    return text
}

// --- Default Multi-Scanlation Sources ---
data class DefaultSourceSeed(
    val id: String,
    val name: String,
    val baseUrl: String,
    val adapter: AdapterType,
    val defaultEnabled: Boolean = false
)

object DefaultSourcesCatalog {
    val ALL = listOf(
        DefaultSourceSeed("src_luacomic", "Luacomic", "https://luacomic.org", AdapterType.HEAN_CMS, defaultEnabled = true),
        DefaultSourceSeed("src_valirscan", "Valirscan", "https://valirscans.org", AdapterType.HEAN_CMS, defaultEnabled = false),
        DefaultSourceSeed("src_asurascan", "Asurascan", "https://asurascans.com", AdapterType.ASURA_NEXT, defaultEnabled = false),
        DefaultSourceSeed("src_nyxscan", "Nyxscan", "https://nyxscans.com", AdapterType.IKEN_CMS, defaultEnabled = false),
        DefaultSourceSeed("src_vortexscan", "Vortexscan", "https://vortexscans.org", AdapterType.IKEN_CMS, defaultEnabled = false),
        DefaultSourceSeed("src_mangadex", "MangaDex API", "https://api.mangadex.org", AdapterType.MANGADEX, defaultEnabled = false)
    )

    private val defaultIds: Set<String> = ALL.map { it.id }.toSet()
    private val defaultNames: Set<String> = ALL.map { it.name.lowercase() }.toSet()
    private val orderIndexById: Map<String, Int> = ALL.mapIndexed { idx, seed -> seed.id to idx }.toMap()
    private val orderIndexByName: Map<String, Int> = ALL.mapIndexed { idx, seed -> seed.name.lowercase() to idx }.toMap()

    fun isBuiltIn(source: ManhwaSource): Boolean =
        source.id in defaultIds || source.name.lowercase() in defaultNames

    fun seedFor(source: ManhwaSource): DefaultSourceSeed? =
        ALL.firstOrNull { it.id == source.id || it.name.equals(source.name, ignoreCase = true) }

    fun permanentSortKey(source: ManhwaSource): Pair<Int, String> {
        val idx = orderIndexById[source.id]
            ?: orderIndexByName[source.name.lowercase()]
            ?: 100
        return idx to source.name.lowercase() + "|" + source.id.lowercase()
    }
}

fun curatedBuiltInSources(sources: List<ManhwaSource>): List<ManhwaSource> {
    val byId = sources.associateBy { it.id }
    val byName = sources.associateBy { it.name.lowercase() }
    return DefaultSourcesCatalog.ALL.map { seed ->
        val existing = byId[seed.id] ?: byName[seed.name.lowercase()]
        existing?.copy(
            id = existing.id,
            name = seed.name,
            baseUrl = seed.baseUrl,
            adapterType = seed.adapter.name
        ) ?: ManhwaSource(
            id = seed.id,
            name = seed.name,
            baseUrl = seed.baseUrl,
            adapterType = seed.adapter.name,
            enabled = seed.defaultEnabled,
            lastSyncStatus = if (seed.adapter == AdapterType.MANGADEX) "Perlu VPN/WARP" else "Siap digunakan"
        )
    }
}

fun sortSourcesPermanently(sources: List<ManhwaSource>): List<ManhwaSource> =
    sources.sortedWith(
        compareBy<ManhwaSource>(
            { DefaultSourcesCatalog.permanentSortKey(it).first },
            { DefaultSourcesCatalog.permanentSortKey(it).second }
        )
    )

// --- Bulk GET Summary & Duplicate Review Models ---
data class SourceStatusSummary(
    val sourceName: String,
    val success: Boolean,
    val itemCount: Int,
    val message: String,
    val httpCode: Int = 0,
    val endpointUrl: String = "",
    val errorDetail: String = "",
    val rejectedJunkCount: Int = 0
)

data class BulkGetSummary(
    val totalSources: Int,
    val succeededSources: Int,
    val savedUniqueCount: Int,
    val duplicateGroupCount: Int,
    val sourceStatuses: List<SourceStatusSummary>,
    val targetGenre: String = "",
    val newlyAddedCount: Int = savedUniqueCount,
    val updatedCount: Int = 0,
    val skippedEmptyCount: Int = 0,
    val rejectedJunkCount: Int = 0,
    val reachedEndSources: List<String> = emptyList(),
    val nextPageCursors: Map<String, Int> = emptyMap()
)

data class PendingFetchRequest(
    val sourcesSummary: String,
    val sourceCount: Int,
    val estimatedMaxItems: Int,
    val wavePageLabel: String,
    val targetGenre: String = "",
    val selectedSourceIds: Set<String>? = null
)

data class DuplicateCandidate(
    val candidateId: String,
    val existingManhwaId: String? = null,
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
    val sourceUrl: String,
    val externalId: String,
    val lastUpdatedMillis: Long = 0L,
    val latestChapterLabel: String = "",
    val recentChaptersSummary: String = ""
)

data class DuplicateGroup(
    val normalizedKey: String,
    val displayTitle: String,
    val candidates: List<DuplicateCandidate>
)

// --- Smart Global Search Models ---
data class SmartSearchCandidate(
    val candidateId: String,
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
    val sourceUrl: String,
    val externalId: String,
    val lastUpdatedMillis: Long = 0L,
    val latestChapterLabel: String = "",
    val recentChaptersSummary: String = "",
    val altTitles: List<String> = emptyList(),
    val matchScore: Double = 0.0,
    val matchKind: MatchKind = MatchKind.FUZZY,
    val matchLabel: String = "",
    val matchTier: MatchTier = MatchTier.DIRECT,
    val relatedThemeLabel: String = ""
)

data class SmartSearchGroup(
    val normalizedKey: String,
    val displayTitle: String,
    val coverUrl: String,
    val genres: List<String>,
    val candidates: List<SmartSearchCandidate>,
    val altTitles: List<String> = emptyList(),
    val matchScore: Double = 0.0,
    val matchKind: MatchKind = MatchKind.FUZZY,
    val matchLabel: String = "",
    val matchTier: MatchTier = MatchTier.DIRECT,
    val relatedThemeLabel: String = ""
)

data class SmartSearchOutcome(
    val groups: List<SmartSearchGroup>,
    val statuses: List<SourceStatusSummary>,
    val expandedVariants: List<String> = emptyList()
)

data class SourceDiagnosticProbeResult(
    val sourceId: String,
    val sourceName: String,
    val inProgress: Boolean = false,
    val catalogOk: Boolean = false,
    val catalogCount: Int = 0,
    val catalogNote: String = "",
    val chaptersOk: Boolean = false,
    val chapterCount: Int = 0,
    val testedTitle: String = "",
    val chaptersNote: String = "",
    val pagesOk: Boolean = false,
    val pageCount: Int = 0,
    val filteredNoiseCount: Int = 0,
    val accessStatus: ChapterAccessStatus = ChapterAccessStatus.EMPTY,
    val testedChapterTitle: String = "",
    val testedChapterUrl: String = "",
    val pagesNote: String = "",
    val technicalTrace: String = ""
)

