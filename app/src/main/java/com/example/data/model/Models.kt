package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

// --- Safe Enum Helpers ---
enum class AdapterType(val label: String) {
    HEAN_CMS("HeanCMS (Lua Comic)"),
    MANGADEX("MangaDex API"),
    MADARA("WordPress Madara"),
    CUSTOM_JSON("JSON API Kustom"),
    MANUAL("Manual");

    companion object {
        fun fromRaw(raw: String?): AdapterType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CUSTOM_JSON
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
}

// --- Firestore Models (@Keep + @IgnoreExtraProperties + No `id` in write maps) ---

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Pembaca Halaman",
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
    val adapterType: String = AdapterType.HEAN_CMS.name,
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
    val sourceNames: List<String> = emptyList(),
    val sourceUrls: List<String> = emptyList(),
    val primarySourceId: String = "",
    val externalId: String = "",
    val favorite: Boolean = false,
    val manualEntry: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun statusEnum(): ManhwaStatus = ManhwaStatus.fromRaw(status)
    fun effectiveGenres(): List<String> =
        normalizedGenres.ifEmpty { rawTags.take(6) }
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
data class ChapterSummary(
    val id: String,
    val manhwaId: String,
    val number: Double,
    val title: String,
    val sourceName: String,
    val externalUrl: String = "",
    val pageCount: Int = 8,
    val offlineSaved: Boolean = false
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
    val hideControlsOnScroll: Boolean = true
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
        AchievementBadge("first_chapter", "Bab Pertama", "Mulai membaca bab pertamamu di Halaman.", "menu_book", 50),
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
