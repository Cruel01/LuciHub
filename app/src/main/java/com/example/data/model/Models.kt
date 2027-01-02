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

    fun displayLabel(isEn: Boolean = false): String = when (this) {
        AUTO_GENERAL -> if (isEn) "Automatic" else "Otomatis"
        CUSTOM_JSON -> if (isEn) "Custom JSON API" else "JSON API Kustom"
        else -> label
    }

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

    fun displayLabel(isEn: Boolean = false): String = when (this) {
        ONGOING -> if (isEn) "Ongoing" else "Berlanjut"
        COMPLETED -> if (isEn) "Completed" else "Tamat"
        HIATUS -> "Hiatus"
        UNKNOWN -> if (isEn) "Unknown" else "Tidak Diketahui"
    }

    companion object {
        fun fromRaw(raw: String?): ManhwaStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN

        fun parseFromText(raw: String?): ManhwaStatus {
            val clean = raw.orEmpty().trim().lowercase()
                .replace('_', ' ')
                .replace('-', ' ')
                .replace(Regex("""\s+"""), " ")
            if (clean.isBlank()) return UNKNOWN
            return when {
                clean in setOf("completed", "complete", "finished", "tamat", "selesai", "end", "ended") ||
                    Regex("""\b(?:completed|complete|finished|tamat)\b""").containsMatchIn(clean) -> COMPLETED
                clean in setOf("ongoing", "publishing", "berlanjut", "releasing", "active") ||
                    Regex("""\b(?:ongoing|publishing|berlanjut)\b""").containsMatchIn(clean) -> ONGOING
                clean in setOf("hiatus", "on hiatus", "paused") ||
                    Regex("""\bhiatus\b""").containsMatchIn(clean) -> HIATUS
                else -> UNKNOWN
            }
        }
    }
}

enum class ChapterCountKind {
    UNKNOWN,
    REPORTED,
    LOADED,
    PARTIAL_AT_LEAST
}

fun formatChapterCountLabel(
    count: Long,
    kind: ChapterCountKind,
    isEn: Boolean = false
): String = when {
    count <= 0L || kind == ChapterCountKind.UNKNOWN ->
        if (isEn) "Chapter count unknown" else "Jumlah bab belum diketahui"
    kind == ChapterCountKind.LOADED ->
        if (isEn) "$count ch loaded" else "$count bab berhasil dimuat"
    kind == ChapterCountKind.PARTIAL_AT_LEAST ->
        if (isEn) "At least $count ch" else "Sedikitnya $count bab"
    else ->
        if (isEn) "$count ch reported" else "$count bab dilaporkan situs"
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

    fun displayLabel(isEn: Boolean = false): String = when (this) {
        AUTO_SCHEDULE -> if (isEn) "Auto Schedule" else "Otomatis Waktu"
        LIGHT -> if (isEn) "Light" else "Terang"
        DARK -> if (isEn) "Dark" else "Gelap"
        SYSTEM -> if (isEn) "System" else "Ikuti Sistem"
    }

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

    fun displayLabel(isEn: Boolean = false): String = when (this) {
        WARM_CREAM -> if (isEn) "Warm Cream" else "Krem"
        SEPIA -> "Sepia"
        DARK -> if (isEn) "Dark" else "Gelap"
        FOLLOW_APP -> if (isEn) "Follow App" else "Ikuti Aplikasi"
    }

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

    fun displayLabel(isEn: Boolean = false): String = if (isEn) labelEn else labelId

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

    fun displayLastSyncStatus(isEn: Boolean = false): String {
        if (!isEn) return lastSyncStatus
        return when (lastSyncStatus.trim()) {
            "Belum disinkronkan" -> "Not synced yet"
            "Siap digunakan" -> "Ready to use"
            "Siap disinkronkan" -> "Ready to sync"
            "Perlu VPN/WARP" -> "Needs VPN/WARP"
            "Nonaktif (perlu VPN/WARP)" -> "Disabled (needs VPN/WARP)"
            else -> when {
                lastSyncStatus.startsWith("Diperbarui ke ") ->
                    "Updated to " + lastSyncStatus.removePrefix("Diperbarui ke ")
                else -> lastSyncStatus
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class ManhwaItem(
    @DocumentId val id: String = "",
    val title: String = "",
    val normalizedKey: String = "",
    val synopsis: String = "",
    val coverUrl: String = "",
    val coverRefererUrl: String = "",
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
    val coverRefererUrl: String = "",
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
    val coverRefererUrl: String = "",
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
    val coverRefererUrl: String = "",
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

enum class ChapterAccessState {
    FREE,
    PAID,
    UPCOMING,
    EXTERNAL,
    UNVERIFIED;

    companion object {
        fun fromRaw(raw: String?): ChapterAccessState =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNVERIFIED
    }
}

data class ChapterSummary(
    val id: String,
    val manhwaId: String,
    val number: Double,
    val title: String,
    val sourceName: String,
    val externalUrl: String = "",
    val pageCount: Int = 8,
    val offlineSaved: Boolean = false,
    val languageCode: String = "en",
    val publishedAtMillis: Long = 0L,
    val thumbnailUrl: String = "",
    val isLocked: Boolean = false,
    val coinPrice: Int = 0,
    val unlockAtMillis: Long = 0L,
    val lockReason: String = "",
    val accessState: ChapterAccessState = ChapterAccessState.UNVERIFIED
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
    val appLanguage: String = "en",
    val chapterPageSize: Int = 20,
    val githubReleasesRepo: String = "",
    val recentSearches: List<String> = emptyList(),
    val fetchPageCursors: Map<String, Int> = emptyMap(),
    val continuousReading: Boolean = false,
    val autoScrollSpeedPxPerSec: Int = 180,
    val progressLinePosition: ProgressLinePosition = ProgressLinePosition.BOTTOM,
    val readingMode: ReaderReadingMode = ReaderReadingMode.VERTICAL_SCROLL,
    val lowPerformanceMode: Boolean = false,
    val reducedMotionMode: Boolean = false,
    val fetchCursorsV1: Map<String, String> = emptyMap(),
    val exhaustedFetchCursors: Set<String> = emptySet(),
    val invalidFetchCursors: Map<String, String> = emptyMap(),
    val paginationFingerprints: Map<String, List<String>> = emptyMap(),
    val sourceWaveStatuses: Map<String, SourceWaveStatus> = emptyMap(),
    val candidateStates: Map<String, SourceCandidateRecord> = emptyMap(),
    val activeFetchSourceId: String = DEFAULT_ACTIVE_FETCH_SOURCE_ID
)

const val DEFAULT_ACTIVE_FETCH_SOURCE_ID = "src_luacomic"

fun resolveSingleActiveFetchSource(
    sources: List<ManhwaSource>,
    preferredSourceId: String?
): ManhwaSource? {
    val cleanPref = preferredSourceId?.trim().orEmpty()
    return sources.firstOrNull { cleanPref.isNotBlank() && it.id == cleanPref }
        ?: sources.firstOrNull { it.id == DEFAULT_ACTIVE_FETCH_SOURCE_ID || it.name.contains("lua", true) }
        ?: sources.firstOrNull()
}

fun resolveSourceResumePageNumber(
    source: ManhwaSource,
    prefs: ReaderPreferences,
    targetGenre: String = ""
): Int {
    val pairKey = CursorPairKey.encode(source.id, targetGenre)
    val waveStatus = prefs.sourceWaveStatuses[pairKey]
    val rawCursor = prefs.fetchCursorsV1[pairKey]
    val decoded = (FetchCursor.deserialize(rawCursor, source) as? CursorDecodeResult.Valid)?.cursor
        ?: waveStatus?.cursor
    val waveLogical = waveStatus?.logicalPageIndex?.takeIf { it >= 1 }
    return when {
        waveLogical != null && (decoded == null || decoded is FetchCursor.NextUrl || decoded is FetchCursor.CursorToken) ->
            waveLogical
        decoded != null -> maxOf(decoded.approxPageNumber(), waveLogical ?: 1)
        waveLogical != null -> waveLogical
        else -> 1
    }.coerceAtLeast(1)
}

fun formatSourceResumeShortLabel(
    source: ManhwaSource,
    prefs: ReaderPreferences,
    targetGenre: String = "",
    isEn: Boolean = false
): String {
    val pairKey = CursorPairKey.encode(source.id, targetGenre)
    val waveStatus = prefs.sourceWaveStatuses[pairKey]
    val invalidReason = prefs.invalidFetchCursors[pairKey]
    val decoded = FetchCursor.deserialize(prefs.fetchCursorsV1[pairKey], source)
    return when {
        invalidReason != null ||
            decoded is CursorDecodeResult.Invalid ||
            waveStatus?.storageState == SourceCursorStorageState.CURSOR_INVALID ->
            "Invalid"
        pairKey in prefs.exhaustedFetchCursors ||
            waveStatus?.storageState == SourceCursorStorageState.EXHAUSTED ->
            if (isEn) "Done" else "Selesai"
        waveStatus?.storageState == SourceCursorStorageState.PAGINATION_LOOP ->
            "Loop"
        else -> {
            val page = resolveSourceResumePageNumber(source, prefs, targetGenre)
            if (isEn) "P.$page" else "Hal. $page"
        }
    }
}

data class WaveFetchProgress(
    val sourceId: String = "",
    val sourceName: String = "",
    val currentPageLabel: String = "",
    val newlyAddedCount: Int = 0,
    val targetCount: Int = 30,
    val skippedExistingCount: Int = 0,
    val pagesScanned: Int = 0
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
    val xpReward: Int,
    val titleEn: String = title,
    val descriptionEn: String = description
) {
    fun displayTitle(isEn: Boolean = false): String = if (isEn) titleEn else title
    fun displayDescription(isEn: Boolean = false): String = if (isEn) descriptionEn else description
}

object AchievementCatalog {
    val ALL = listOf(
        AchievementBadge("first_chapter", "Bab Pertama", "Mulai membaca bab pertamamu di LuciHub.", "menu_book", 50, "First Chapter", "Start reading your first chapter on LuciHub."),
        AchievementBadge("chapter_10", "Pembaca Tekun", "Selesaikan 10 bab manhwa.", "local_fire_department", 150, "Avid Reader", "Finish 10 manhwa chapters."),
        AchievementBadge("night_owl", "Pembaca Malam", "Baca selama 15 menit pada jam malam.", "nights_stay", 120, "Night Owl", "Read for 15 minutes during night hours."),
        AchievementBadge("collector_5", "Kolektor Rak", "Simpan 5 judul ke favorit atau bookmark.", "bookmark", 100, "Shelf Collector", "Save 5 titles to favorites or bookmarks."),
        AchievementBadge("multi_source", "Penjelajah Sumber", "Hubungkan minimal 2 sumber situs aktif.", "public", 150, "Source Explorer", "Connect at least 2 active site sources."),
        AchievementBadge("offline_ready", "Siap Offline", "Unduh bab untuk dibaca tanpa internet.", "download_done", 100, "Offline Ready", "Download a chapter to read offline."),
        AchievementBadge("genre_master", "Kurator Genre", "Normalisasi genre lintas situs dengan AI.", "auto_awesome", 200, "Genre Curator", "Normalize cross-site genres using AI."),
        AchievementBadge("marathon_1h", "Maraton 1 Jam", "Total waktu baca mencapai 60 menit.", "schedule", 250, "1-Hour Marathon", "Reach 60 minutes of total reading time."),
        AchievementBadge("streak_3", "Konsisten 3 Hari", "Pertahankan kebiasaan baca 3 hari beruntun.", "emoji_events", 200, "3-Day Streak", "Keep your reading habit for 3 days in a row.")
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

private val badgeNonAlnumRegex = Regex("[^A-Za-z0-9]")
private val whitespaceRunRegex = Regex("""\s+""")
private val multiSpaceTabRegex = Regex("""[ \t]{2,}""")
private val htmlHexEntityRegex = Regex("""&#[xX]([0-9a-fA-F]{1,6});""")
private val htmlDecEntityRegex = Regex("""&#(\d{1,7});""")
private val namedHtmlEntities: Array<Pair<String, String>> = arrayOf(
    "&amp;" to "&",
    "&lt;" to "<",
    "&gt;" to ">",
    "&quot;" to "\"",
    "&apos;" to "'",
    "&#39;" to "'",
    "&#039;" to "'",
    "&#x27;" to "'",
    "&#X27;" to "'",
    "&nbsp;" to " ",
    "&rsquo;" to "'",
    "&lsquo;" to "'",
    "&rdquo;" to "\"",
    "&ldquo;" to "\"",
    "&ndash;" to "-",
    "&mdash;" to "—",
    "&hellip;" to "..."
)
private val genericSiteSloganRegex = Regex(
    """^(?:read\s+(?:the\s+)?latest\s+(?:manga|manhwa|manhua|comics?|webtoons?)|""" +
        """read\s+(?:manga|manhwa|manhua|comics?|webtoons?)(?:\s+and\s+(?:manga|manhwa|manhua|comics?|webtoons?))*\s+online(?:\s+for\s+free)?|""" +
        """read\s+.{0,60}\s+online\s+(?:for\s+free|in\s+high\s+quality|free\s+at)|""" +
        """discover\s+the\s+best\s+(?:manga|manhwa|manhua|comics?|webtoons?)|""" +
        """welcome\s+to\s+(?:asura|lua|valir|nyx|vortex|our\s+(?:site|website|comic))|""" +
        """(?:asura|lua|valir|nyx|vortex)\s*(?:scans?|comics?)\s*[-–|]\s*read\s+)""",
    RegexOption.IGNORE_CASE
)
private val comicMediaWordRegex = Regex("""\b(?:manga|manhwa|manhua|comics?|webtoons?)\b""", RegexOption.IGNORE_CASE)
private val numericRelativeTimeRegex = Regex(
    """\b(\d+|an?|one)\s*(sec(?:ond)?s?|min(?:ute)?s?|h(?:ou)?rs?|days?|weeks?|mo(?:nth)?s?|y(?:ea)?rs?|detik|menit|mnt|jam|hari|minggu|bulan|bln|tahun|thn)\s*(?:ago|yang\s+lalu|lalu)\b""",
    RegexOption.IGNORE_CASE
)
private val wordRelativeTimeRegex = Regex(
    """\b(just\s+now|baru\s+saja|today|hari\s+ini|yesterday|kemarin|last\s+week|minggu\s+lalu|last\s+month|bulan\s+lalu|last\s+year|tahun\s+lalu)\b""",
    RegexOption.IGNORE_CASE
)
private val compactRelativeTimeRegex = Regex("""\b(\d+)\s*([smhdwy])\s*ago\b""", RegexOption.IGNORE_CASE)
private val bareDurationBadgeRegex = Regex(
    """\b(\d+)\s*(sec(?:ond)?s?|min(?:ute)?s?|h(?:ou)?rs?|days?|weeks?|mo(?:nth)?s?|y(?:ea)?rs?)\s*$""",
    RegexOption.IGNORE_CASE
)
private val trailingNewBadgeRegex = Regex("""\s+(?:new|baru)\s*$""", RegexOption.IGNORE_CASE)
private val trailingPunctuationRegex = Regex("""\s*[-–—|·•,:]+\s*$""")
private val leadingPunctuationRegex = Regex("""^\s*[-–—|·•,:]+\s*""")
private val multiSpaceTwoPlusRegex = Regex("""\s{2,}""")
private val htmlTagRegex = Regex("<[^>]*>")
private val synopsisCutMarkers: Array<Regex> = arrayOf(
    Regex("\\n\\s*---+[\\s\\S]*$"),
    Regex("\\n?\\s*\\*\\*\\s*Original\\s+Webtoon[\\s\\S]*$", RegexOption.IGNORE_CASE),
    Regex("\\n?\\s*\\*\\*\\s*Original\\s+Novel[\\s\\S]*$", RegexOption.IGNORE_CASE),
    Regex("\\n?\\s*\\*\\*\\s*Official\\s+Translations?[\\s\\S]*$", RegexOption.IGNORE_CASE),
    Regex("\\n?\\s*\\*\\*\\s*Alt(ernate)?\\s+Titles?[\\s\\S]*$", RegexOption.IGNORE_CASE),
    Regex("\\n?\\s*\\*\\*\\s*Links?[\\s\\S]*$", RegexOption.IGNORE_CASE),
    Regex("\\n?\\s*Original\\s+Webtoon\\s*:[\\s\\S]*$", RegexOption.IGNORE_CASE),
    Regex("\\n?\\s*Official\\s+Translations?\\s*:[\\s\\S]*$", RegexOption.IGNORE_CASE)
)
private val markdownLinkRegex = Regex("\\[([^\\]]+)]\\([^)]+\\)")
private val bareUrlRegex = Regex("https?://\\S+")
private val markdownDecorationRegex = Regex("[*_`~]+")

fun normalizeTitleKey(title: String): String {
    if (title.isEmpty()) return ""
    val len = title.length
    var hasNonAscii = false
    for (i in 0 until len) {
        if (title[i].code >= 128) {
            hasNonAscii = true
            break
        }
    }
    val sb = StringBuilder(len)
    var pendingSpace = false
    if (!hasNonAscii) {
        for (i in 0 until len) {
            val c = title[i]
            val lowerC = when {
                c in 'a'..'z' || c in '0'..'9' -> c
                c in 'A'..'Z' -> (c.code + 32).toChar()
                else -> {
                    if (sb.isNotEmpty()) pendingSpace = true
                    continue
                }
            }
            if (pendingSpace) {
                sb.append(' ')
                pendingSpace = false
            }
            sb.append(lowerC)
        }
    } else {
        val lower = title.lowercase()
        var i = 0
        while (i < lower.length) {
            val cp = lower.codePointAt(i)
            val cc = Character.charCount(cp)
            val type = Character.getType(cp)
            // Unicode general categories: 1..5 (\p{L}), 6..8 (\p{M}), 9..11 (\p{N})
            if (type in 1..11) {
                if (pendingSpace) {
                    sb.append(' ')
                    pendingSpace = false
                }
                sb.appendCodePoint(cp)
            } else if (sb.isNotEmpty()) {
                pendingSpace = true
            }
            i += cc
        }
    }
    return sb.toString()
}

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
        else -> sourceName.replace(badgeNonAlnumRegex, "").take(3).uppercase().ifBlank { "SRC" }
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
 * Pure-Kotlin HTML entity decoder so titles, synopses, and chapter names never leak raw
 * entities such as `&#x27;`, `&amp;`, `&quot;`, `&rsquo;`, or numeric `&#8217;`.
 */
fun decodeHtmlEntities(raw: String): String {
    if (raw.isEmpty() || !raw.contains('&')) return raw
    var text = raw
    // Run up to 2 passes to handle double-escaped entities like `&amp;#x27;`
    repeat(2) {
        if (!text.contains('&')) return text
        for (i in namedHtmlEntities.indices) {
            val (entity, replacement) = namedHtmlEntities[i]
            if (text.contains(entity, ignoreCase = entity != "&nbsp;")) {
                text = text.replace(entity, replacement, ignoreCase = true)
            }
        }
        if (text.contains("&#")) {
            text = text.replace(htmlHexEntityRegex) { m ->
                val cp = m.groupValues[1].toIntOrNull(16)
                if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else m.value
            }
            text = text.replace(htmlDecEntityRegex) { m ->
                val cp = m.groupValues[1].toIntOrNull()
                if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else m.value
            }
        }
    }
    return text
}

/**
 * Returns true when text is a generic scanlation site SEO tagline rather than a real synopsis.
 * Intentionally avoids matching short series titles like "Welcome to Demon School!".
 */
fun isGenericSiteSlogan(text: String): Boolean {
    val trimmed = decodeHtmlEntities(text).trim()
    if (trimmed.isBlank()) return false
    if (genericSiteSloganRegex.containsMatchIn(trimmed)) return true
    if (trimmed.length <= 120 &&
        trimmed.contains("online for free", ignoreCase = true) &&
        comicMediaWordRegex.containsMatchIn(trimmed)
    ) {
        return true
    }
    return false
}

/**
 * Strips trailing or standalone relative time tokens (e.g., `1 day ago`, `last week`, `yesterday`,
 * `2 hari lalu`) from chapter titles/subtitles and parses them into approximate epoch millis.
 * Returns `(cleanedSubtitle, parsedTimestampMillis)` where timestamp is `0L` if none matched.
 */
fun cleanChapterSubtitleAndTimestamp(
    rawTitle: String,
    nowMs: Long = System.currentTimeMillis()
): Pair<String, Long> {
    var text = decodeHtmlEntities(rawTitle).replace(whitespaceRunRegex, " ").trim()
    if (text.isBlank()) return "" to 0L
    var parsedMs = 0L

    val numMatch = numericRelativeTimeRegex.find(text)
    if (numMatch != null) {
        val qtyRaw = numMatch.groupValues[1].lowercase()
        val qty = qtyRaw.toLongOrNull() ?: 1L
        val unit = numMatch.groupValues[2].lowercase()
        val unitMs = when {
            unit.startsWith("sec") || unit.startsWith("detik") -> 1_000L
            unit.startsWith("min") || unit.startsWith("menit") || unit == "mnt" -> 60_000L
            unit.startsWith("h") && !unit.startsWith("hari") -> 3_600_000L
            unit == "jam" -> 3_600_000L
            unit.startsWith("d") || unit.startsWith("hari") -> 86_400_000L
            unit.startsWith("w") || unit.startsWith("minggu") -> 7L * 86_400_000L
            unit.startsWith("mo") || unit.startsWith("bulan") || unit == "bln" -> 30L * 86_400_000L
            unit.startsWith("y") || unit.startsWith("tahun") || unit == "thn" -> 365L * 86_400_000L
            else -> 0L
        }
        if (unitMs > 0L) {
            parsedMs = (nowMs - qty * unitMs).coerceAtLeast(1L)
        }
        text = numericRelativeTimeRegex.replace(text, " ")
    }

    val wordMatch = wordRelativeTimeRegex.find(text)
    if (wordMatch != null) {
        if (parsedMs <= 0L) {
            val token = wordMatch.groupValues[1].lowercase().replace(whitespaceRunRegex, " ")
            parsedMs = when (token) {
                "just now", "baru saja" -> nowMs
                "today", "hari ini" -> nowMs
                "yesterday", "kemarin" -> (nowMs - 86_400_000L).coerceAtLeast(1L)
                "last week", "minggu lalu" -> (nowMs - 7L * 86_400_000L).coerceAtLeast(1L)
                "last month", "bulan lalu" -> (nowMs - 30L * 86_400_000L).coerceAtLeast(1L)
                "last year", "tahun lalu" -> (nowMs - 365L * 86_400_000L).coerceAtLeast(1L)
                else -> 0L
            }
        }
        text = wordRelativeTimeRegex.replace(text, " ")
    }

    val compactMatch = compactRelativeTimeRegex.find(text)
    if (compactMatch != null) {
        if (parsedMs <= 0L) {
            val qty = compactMatch.groupValues[1].toLongOrNull() ?: 1L
            val unitMs = when (compactMatch.groupValues[2].lowercase()) {
                "s" -> 1_000L
                "m" -> 60_000L
                "h" -> 3_600_000L
                "d" -> 86_400_000L
                "w" -> 7L * 86_400_000L
                "y" -> 365L * 86_400_000L
                else -> 0L
            }
            if (unitMs > 0L) parsedMs = (nowMs - qty * unitMs).coerceAtLeast(1L)
        }
        text = compactRelativeTimeRegex.replace(text, " ")
    }

    val bareMatch = bareDurationBadgeRegex.find(text)
    if (bareMatch != null) {
        if (parsedMs <= 0L) {
            val qty = bareMatch.groupValues[1].toLongOrNull() ?: 1L
            val unit = bareMatch.groupValues[2].lowercase()
            val unitMs = when {
                unit.startsWith("sec") -> 1_000L
                unit.startsWith("min") -> 60_000L
                unit.startsWith("h") -> 3_600_000L
                unit.startsWith("d") -> 86_400_000L
                unit.startsWith("w") -> 7L * 86_400_000L
                unit.startsWith("mo") -> 30L * 86_400_000L
                unit.startsWith("y") -> 365L * 86_400_000L
                else -> 0L
            }
            if (unitMs > 0L) parsedMs = (nowMs - qty * unitMs).coerceAtLeast(1L)
        }
        text = bareDurationBadgeRegex.replace(text, " ").trim()
    }

    text = text.replace(trailingNewBadgeRegex, "")
        .replace(trailingPunctuationRegex, "")
        .replace(leadingPunctuationRegex, "")
        .replace(multiSpaceTwoPlusRegex, " ")
        .trim()
    return text to parsedMs
}

/**
 * Strips raw markdown links, HTML tags, HTML entities, "---" footers, generic site slogans,
 * and MangaDex official-translation reference sections so descriptions stay clean and story-focused.
 */
fun cleanSynopsisText(raw: String): String {
    if (raw.isBlank() || raw.trim().equals("null", ignoreCase = true)) return ""
    var text = raw
    if (text.indexOf('\r') >= 0) {
        text = text.replace("\r\n", "\n").replace("\r", "\n")
    }
    if (text.indexOf('<') >= 0) {
        text = text.replace(htmlTagRegex, " ")
    }
    text = decodeHtmlEntities(text)
    for (i in synopsisCutMarkers.indices) {
        text = text.replace(synopsisCutMarkers[i], "")
    }
    if (text.indexOf('[') >= 0) {
        text = text.replace(markdownLinkRegex, "$1")
    }
    if (text.contains("http")) {
        text = text.replace(bareUrlRegex, "")
    }
    text = text.replace(markdownDecorationRegex, "")
    text = text.lines()
        .asSequence()
        .map { it.trim() }
        .filter { line ->
            line.isNotBlank() &&
                !line.equals("---", ignoreCase = true) &&
                !line.startsWith("Source:", ignoreCase = true)
        }
        .joinToString("\n\n")
        .replace(multiSpaceTabRegex, " ")
        .trim()
    if (isGenericSiteSlogan(text)) return ""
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

// --- Centralized Fetch State, Failure Category & Cover Source Models ---
enum class SourceFetchState {
    SUCCESS,
    EMPTY,
    PARTIAL,
    FAILED,
    TIMEOUT
}

enum class FetchFailureCategory {
    NONE,
    NETWORK_ERROR,
    TIMEOUT,
    CLOUDFLARE_CHALLENGE,
    ACCESS_DENIED_403,
    ENDPOINT_NOT_FOUND_404,
    RATE_LIMITED_429,
    SERVER_ERROR_5XX,
    PAYWALLED,
    PARSER_FAILURE
}

enum class CatalogResponseOutcome {
    PARSED_WITH_ITEMS,
    RECOGNIZED_EMPTY,
    HTML_EMPTY,
    SCHEMA_UNRECOGNIZED,
    MALFORMED_RESPONSE,
    HTTP_ERROR
}

enum class CatalogFallbackPolicy {
    NETWORK_ONLY,
    NETWORK_WITH_WEBVIEW,
    MANUAL_VERIFICATION_ONLY
}

enum class SmartSearchSourceStatusCode {
    LOADING,
    SUCCESS_WITH_RESULTS,
    EMPTY_CONFIRMED,
    PARSER_FAILURE,
    HTTP_ERROR,
    TIMEOUT,
    RATE_LIMITED,
    CLOUDFLARE_BLOCKED,
    NETWORK_ERROR,
    UNSUPPORTED,
    CANCELLED
}

data class SmartSearchSourceStatus(
    val sourceId: String,
    val sourceName: String,
    val statusCode: SmartSearchSourceStatusCode,
    val itemCount: Int = 0,
    val durationMs: Long = 0L,
    val httpCode: Int = 0,
    val message: String = ""
)

data class CoverSource(
    val imageUrl: String = "",
    val refererUrl: String = ""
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
    val rejectedJunkCount: Int = 0,
    val fetchState: SourceFetchState = if (success) {
        if (itemCount > 0) SourceFetchState.SUCCESS else SourceFetchState.EMPTY
    } else {
        SourceFetchState.FAILED
    },
    val failureCategory: FetchFailureCategory = FetchFailureCategory.NONE,
    val finalUrl: String = endpointUrl,
    val contentType: String = "",
    val responseSnippet: String = "",
    val pageStatus: PageStatus = if (success) PageStatus.HAS_NEXT else PageStatus.TRANSIENT_FAILURE,
    val logicalPageIndex: Int = 1,
    val attempts: List<FetchAttemptDiagnostic> = emptyList(),
    val anomalyNotes: List<String> = emptyList(),
    val sourceId: String = "",
    val durationMs: Long = 0L,
    val timingBreakdown: FetchWaveTimingBreakdown = FetchWaveTimingBreakdown(),
    val responseOutcome: CatalogResponseOutcome = when {
        success && itemCount > 0 -> CatalogResponseOutcome.PARSED_WITH_ITEMS
        success && itemCount == 0 -> CatalogResponseOutcome.RECOGNIZED_EMPTY
        failureCategory == FetchFailureCategory.PARSER_FAILURE -> CatalogResponseOutcome.SCHEMA_UNRECOGNIZED
        else -> CatalogResponseOutcome.HTTP_ERROR
    }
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
    val nextPageCursors: Map<String, Int> = emptyMap(),
    val scanlationAddedCount: Int = 0,
    val skippedExistingCount: Int = 0,
    val paginationLoopSources: List<String> = emptyList(),
    val invalidCursorSources: List<String> = emptyList(),
    val unsupportedSources: List<String> = emptyList(),
    val failedSources: List<String> = emptyList(),
    val completionReason: WaveCompletionReason = WaveCompletionReason.QUOTA_REACHED,
    val logicalPagesVisited: Int = 0,
    val totalHttpAttempts: Int = 0,
    val activeSourceId: String = "",
    val hasPendingCheckpoint: Boolean = false,
    val totalDurationMs: Long = 0L,
    val timingBreakdown: FetchWaveTimingBreakdown = FetchWaveTimingBreakdown()
)

data class PendingFetchRequest(
    val sourcesSummary: String,
    val sourceCount: Int,
    val estimatedMaxItems: Int,
    val wavePageLabel: String,
    val targetGenre: String = "",
    val selectedSourceIds: Set<String>? = null,
    val sourceStatuses: List<SourceWaveStatus> = emptyList(),
    val activeSourcesCount: Int = sourceCount,
    val exhaustedSourcesCount: Int = 0,
    val invalidCursorSourcesCount: Int = 0,
    val skippedOldOrPendingHint: Int = 0,
    val activeSourceId: String = DEFAULT_ACTIVE_FETCH_SOURCE_ID,
    val availableSources: List<ManhwaSource> = emptyList()
)

data class DuplicateCandidate(
    val candidateId: String,
    val existingManhwaId: String? = null,
    val title: String,
    val normalizedKey: String,
    val synopsis: String,
    val coverUrl: String,
    val author: String,
    val coverRefererUrl: String = "",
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
    val relatedThemeLabel: String = "",
    val coverRefererUrl: String = "",
    val chapterCountKind: ChapterCountKind = if (totalChapters > 0L) ChapterCountKind.REPORTED else ChapterCountKind.UNKNOWN,
    val isEnriching: Boolean = false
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
    val relatedThemeLabel: String = "",
    val coverRefererUrl: String = "",
    val representativeCandidateId: String = ""
)

data class SmartSearchOutcome(
    val groups: List<SmartSearchGroup>,
    val statuses: List<SourceStatusSummary>,
    val expandedVariants: List<String> = emptyList(),
    val sourceStatuses: List<SmartSearchSourceStatus> = emptyList()
)

data class SmartSearchUiState(
    val isSearching: Boolean = false,
    val activeQuery: String = "",
    val hasSearched: Boolean = false,
    val sessionId: Long = 0L,
    val groups: List<SmartSearchGroup> = emptyList(),
    val expandedVariants: List<String> = emptyList(),
    val sourceStatuses: List<SmartSearchSourceStatus> = emptyList(),
    val errorMessage: String? = null
)

data class SmartSearchDerivedCounts(
    val localUniqueTitleCount: Int = 0,
    val onlineUniqueTitleCount: Int = 0,
    val onlineTitleSourcePairCount: Int = 0,
    val onlineDistinctSourceCount: Int = 0,
    val activeSourceCount: Int = 0,
    val isAnySourceActive: Boolean = false
)

fun computeSmartSearchDerivedCounts(
    localUniqueTitleCount: Int,
    onlineGroups: List<SmartSearchGroup>,
    sourceStatuses: List<SmartSearchSourceStatus>
): SmartSearchDerivedCounts {
    val distinctSources = HashSet<String>()
    var pairCount = 0
    for (group in onlineGroups) {
        val seenInGroup = HashSet<String>()
        for (candidate in group.candidates) {
            val srcKey = candidate.sourceId.ifBlank { candidate.sourceName }.lowercase()
            if (srcKey.isNotBlank() && seenInGroup.add(srcKey)) {
                pairCount++
                distinctSources.add(srcKey)
            }
        }
    }
    val activeCount = sourceStatuses.count { it.statusCode == SmartSearchSourceStatusCode.LOADING }
    return SmartSearchDerivedCounts(
        localUniqueTitleCount = localUniqueTitleCount.coerceAtLeast(0),
        onlineUniqueTitleCount = onlineGroups.size,
        onlineTitleSourcePairCount = pairCount,
        onlineDistinctSourceCount = distinctSources.size,
        activeSourceCount = activeCount,
        isAnySourceActive = activeCount > 0
    )
}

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

private fun isBetterTrending(a: ManhwaItem, b: ManhwaItem): Boolean {
    val favA = if (a.favorite) 1 else 0
    val favB = if (b.favorite) 1 else 0
    if (favA != favB) return favA > favB
    if (a.rating != b.rating) return a.rating > b.rating
    return a.totalChapters > b.totalChapters
}

/**
 * Bounded Top-K selector for HomeScreen Trending shelf (preserves exact stable tie order
 * matching `sortedWith(favorite desc, rating desc, totalChapters desc).take(limit)` without
 * sorting the full library or allocating boxing comparators).
 */
fun selectTopTrending(items: List<ManhwaItem>, limit: Int = 10): List<ManhwaItem> {
    if (limit <= 0 || items.isEmpty()) return emptyList()
    if (items.size <= limit) {
        return items.sortedWith(
            compareByDescending<ManhwaItem> { if (it.favorite) 1 else 0 }
                .thenByDescending { it.rating }
                .thenByDescending { it.totalChapters }
        )
    }
    val top = arrayOfNulls<ManhwaItem>(limit)
    var count = 0
    for (i in items.indices) {
        val item = items[i]
        if (count == limit && !isBetterTrending(item, top[limit - 1]!!)) continue
        var pos = if (count < limit) count else limit - 1
        while (pos > 0 && isBetterTrending(item, top[pos - 1]!!)) {
            top[pos] = top[pos - 1]
            pos--
        }
        top[pos] = item
        if (count < limit) count++
    }
    return List(count) { top[it]!! }
}

/**
 * Bounded primitive-timestamp Top-K selector for HomeScreen Latest Updates shelf (preserves
 * exact stable tie order matching `sortedByDescending { effectiveUpdatedMillis() }.take(limit)`
 * without boxing `Long` or sorting the entire collection).
 */
fun selectTopLatestUpdates(items: List<ManhwaItem>, limit: Int = 8): List<ManhwaItem> {
    if (limit <= 0 || items.isEmpty()) return emptyList()
    if (items.size <= limit) {
        return items.sortedByDescending { it.effectiveUpdatedMillis() }
    }
    val topItems = arrayOfNulls<ManhwaItem>(limit)
    val topTimes = LongArray(limit)
    var count = 0
    for (i in items.indices) {
        val item = items[i]
        val t = item.effectiveUpdatedMillis()
        if (count == limit && t <= topTimes[limit - 1]) continue
        var pos = if (count < limit) count else limit - 1
        while (pos > 0 && t > topTimes[pos - 1]) {
            topItems[pos] = topItems[pos - 1]
            topTimes[pos] = topTimes[pos - 1]
            pos--
        }
        topItems[pos] = item
        topTimes[pos] = t
        if (count < limit) count++
    }
    return List(count) { topItems[it]!! }
}

