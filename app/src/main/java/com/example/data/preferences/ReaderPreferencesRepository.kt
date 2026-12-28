package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.data.model.ProgressLinePosition
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderReadingMode
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.ThemeScheduleMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.halamanDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "halaman_reader_prefs"
)

class ReaderPreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DAY_START_HOUR = intPreferencesKey("day_start_hour")
        val NIGHT_START_HOUR = intPreferencesKey("night_start_hour")
        val READER_FONT_SIZE = floatPreferencesKey("reader_font_size")
        val READER_SURFACE = stringPreferencesKey("reader_surface")
        val HIDE_CONTROLS_ON_SCROLL = booleanPreferencesKey("hide_controls_on_scroll")
        val GUEST_MODE = booleanPreferencesKey("guest_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val CHAPTER_PAGE_SIZE = intPreferencesKey("chapter_page_size")
        val GITHUB_RELEASES_REPO = stringPreferencesKey("github_releases_repo")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
        val FETCH_PAGE_CURSORS = stringPreferencesKey("fetch_page_cursors")
        val CONTINUOUS_READING = booleanPreferencesKey("continuous_reading")
        val AUTO_SCROLL_SPEED = intPreferencesKey("auto_scroll_speed_px_per_sec")
        val PROGRESS_LINE_POSITION = stringPreferencesKey("progress_line_position")
        val READER_READING_MODE = stringPreferencesKey("reader_reading_mode")
        val LOW_PERFORMANCE_MODE = booleanPreferencesKey("low_performance_mode")
        val REDUCED_MOTION_MODE = booleanPreferencesKey("reduced_motion_mode")
    }

    private val searchHistorySep = "|||"
    private val cursorEntrySep = "|||"
    private val cursorKvSep = "::"

    val guestModeFlow: Flow<Boolean> = context.halamanDataStore.data.map { prefs ->
        prefs[Keys.GUEST_MODE] ?: false
    }

    suspend fun setGuestMode(enabled: Boolean) {
        context.halamanDataStore.edit { it[Keys.GUEST_MODE] = enabled }
    }

    val preferencesFlow: Flow<ReaderPreferences> = context.halamanDataStore.data.map { prefs ->
        val rawHistory = prefs[Keys.RECENT_SEARCHES].orEmpty()
        val parsedHistory = rawHistory.split(searchHistorySep)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .take(10)
        val parsedCursors = parseCursors(prefs[Keys.FETCH_PAGE_CURSORS].orEmpty())
        ReaderPreferences(
            themeMode = ThemeScheduleMode.fromRaw(prefs[Keys.THEME_MODE]),
            dayStartHour = prefs[Keys.DAY_START_HOUR] ?: 6,
            nightStartHour = prefs[Keys.NIGHT_START_HOUR] ?: 18,
            readerFontSizeSp = (prefs[Keys.READER_FONT_SIZE] ?: 17f).coerceIn(14f, 28f),
            readerSurfaceMode = ReaderSurfaceMode.fromRaw(prefs[Keys.READER_SURFACE]),
            hideControlsOnScroll = true,
            appLanguage = prefs[Keys.APP_LANGUAGE] ?: "id",
            chapterPageSize = (prefs[Keys.CHAPTER_PAGE_SIZE] ?: 20).coerceIn(10, 100),
            githubReleasesRepo = BuildConfig.GITHUB_RELEASES_REPO,
            recentSearches = parsedHistory,
            fetchPageCursors = parsedCursors,
            continuousReading = prefs[Keys.CONTINUOUS_READING] ?: false,
            autoScrollSpeedPxPerSec = (prefs[Keys.AUTO_SCROLL_SPEED] ?: 180).coerceIn(60, 420),
            progressLinePosition = ProgressLinePosition.fromRaw(prefs[Keys.PROGRESS_LINE_POSITION]),
            readingMode = ReaderReadingMode.fromRaw(prefs[Keys.READER_READING_MODE]),
            lowPerformanceMode = prefs[Keys.LOW_PERFORMANCE_MODE] ?: false,
            reducedMotionMode = prefs[Keys.REDUCED_MOTION_MODE] ?: false
        )
    }

    suspend fun setThemeMode(mode: ThemeScheduleMode) {
        context.halamanDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setScheduleHours(dayStart: Int, nightStart: Int) {
        context.halamanDataStore.edit {
            it[Keys.DAY_START_HOUR] = dayStart.coerceIn(4, 11)
            it[Keys.NIGHT_START_HOUR] = nightStart.coerceIn(15, 23)
        }
    }

    suspend fun setFontSize(sizeSp: Float) {
        context.halamanDataStore.edit {
            it[Keys.READER_FONT_SIZE] = sizeSp.coerceIn(14f, 28f)
        }
    }

    suspend fun setReaderSurface(mode: ReaderSurfaceMode) {
        context.halamanDataStore.edit { it[Keys.READER_SURFACE] = mode.name }
    }

    suspend fun setHideControlsOnScroll(enabled: Boolean) {
        context.halamanDataStore.edit { it[Keys.HIDE_CONTROLS_ON_SCROLL] = enabled }
    }

    suspend fun setContinuousReading(enabled: Boolean) {
        context.halamanDataStore.edit { it[Keys.CONTINUOUS_READING] = enabled }
    }

    suspend fun setAutoScrollSpeed(pxPerSec: Int) {
        context.halamanDataStore.edit { it[Keys.AUTO_SCROLL_SPEED] = pxPerSec.coerceIn(60, 420) }
    }

    suspend fun setProgressLinePosition(position: ProgressLinePosition) {
        context.halamanDataStore.edit { it[Keys.PROGRESS_LINE_POSITION] = position.name }
    }

    suspend fun setReadingMode(mode: ReaderReadingMode) {
        context.halamanDataStore.edit { it[Keys.READER_READING_MODE] = mode.name }
    }

    suspend fun setLowPerformanceMode(enabled: Boolean) {
        context.halamanDataStore.edit { it[Keys.LOW_PERFORMANCE_MODE] = enabled }
    }

    suspend fun setReducedMotionMode(enabled: Boolean) {
        context.halamanDataStore.edit { it[Keys.REDUCED_MOTION_MODE] = enabled }
    }

    suspend fun applyBackupPreferences(prefs: ReaderPreferences) {
        val safeLang = if (prefs.appLanguage.equals("en", ignoreCase = true)) "en" else "id"
        context.halamanDataStore.edit {
            it[Keys.THEME_MODE] = prefs.themeMode.name
            it[Keys.DAY_START_HOUR] = prefs.dayStartHour.coerceIn(4, 11)
            it[Keys.NIGHT_START_HOUR] = prefs.nightStartHour.coerceIn(15, 23)
            it[Keys.READER_FONT_SIZE] = prefs.readerFontSizeSp.coerceIn(14f, 28f)
            it[Keys.READER_SURFACE] = prefs.readerSurfaceMode.name
            it[Keys.APP_LANGUAGE] = safeLang
            it[Keys.CHAPTER_PAGE_SIZE] = prefs.chapterPageSize.coerceIn(10, 100)
            it[Keys.CONTINUOUS_READING] = prefs.continuousReading
            it[Keys.AUTO_SCROLL_SPEED] = prefs.autoScrollSpeedPxPerSec.coerceIn(60, 420)
            it[Keys.PROGRESS_LINE_POSITION] = prefs.progressLinePosition.name
            it[Keys.READER_READING_MODE] = prefs.readingMode.name
            it[Keys.LOW_PERFORMANCE_MODE] = prefs.lowPerformanceMode
            it[Keys.REDUCED_MOTION_MODE] = prefs.reducedMotionMode
        }
    }

    suspend fun resetReaderSettings() {
        context.halamanDataStore.edit {
            it[Keys.CONTINUOUS_READING] = false
            it[Keys.AUTO_SCROLL_SPEED] = 180
            it[Keys.PROGRESS_LINE_POSITION] = ProgressLinePosition.BOTTOM.name
            it[Keys.READER_READING_MODE] = ReaderReadingMode.VERTICAL_SCROLL.name
        }
    }

    suspend fun setAppLanguage(langCode: String) {
        val safe = if (langCode.equals("en", ignoreCase = true)) "en" else "id"
        context.halamanDataStore.edit { it[Keys.APP_LANGUAGE] = safe }
    }

    suspend fun setChapterPageSize(size: Int) {
        context.halamanDataStore.edit { it[Keys.CHAPTER_PAGE_SIZE] = size.coerceIn(10, 100) }
    }

    suspend fun setGithubReleasesRepo(repo: String) {
        context.halamanDataStore.edit { it[Keys.GITHUB_RELEASES_REPO] = repo.trim() }
    }

    suspend fun addRecentSearch(query: String) {
        val clean = query.trim().take(80)
        if (clean.length < 2) return
        context.halamanDataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_SEARCHES].orEmpty()
                .split(searchHistorySep)
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }
            val updated = (listOf(clean) + current).take(10)
            prefs[Keys.RECENT_SEARCHES] = updated.joinToString(searchHistorySep)
        }
    }

    suspend fun removeRecentSearch(query: String) {
        val clean = query.trim()
        context.halamanDataStore.edit { prefs ->
            val updated = prefs[Keys.RECENT_SEARCHES].orEmpty()
                .split(searchHistorySep)
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }
            prefs[Keys.RECENT_SEARCHES] = updated.joinToString(searchHistorySep)
        }
    }

    suspend fun clearRecentSearches() {
        context.halamanDataStore.edit { prefs ->
            prefs.remove(Keys.RECENT_SEARCHES)
        }
    }

    suspend fun updateFetchPageCursors(updates: Map<String, Int>) {
        if (updates.isEmpty()) return
        context.halamanDataStore.edit { prefs ->
            val current = parseCursors(prefs[Keys.FETCH_PAGE_CURSORS].orEmpty()).toMutableMap()
            updates.forEach { (k, page) ->
                val cleanKey = k.trim()
                if (cleanKey.isNotBlank()) {
                    current[cleanKey] = page.coerceAtLeast(1)
                }
            }
            prefs[Keys.FETCH_PAGE_CURSORS] = current.entries
                .take(40)
                .joinToString(cursorEntrySep) { "${it.key}$cursorKvSep${it.value}" }
        }
    }

    suspend fun clearFetchPageCursors() {
        context.halamanDataStore.edit { prefs ->
            prefs.remove(Keys.FETCH_PAGE_CURSORS)
        }
    }

    private fun parseCursors(raw: String): Map<String, Int> {
        if (raw.isBlank()) return emptyMap()
        return raw.split(cursorEntrySep)
            .mapNotNull { entry ->
                val parts = entry.split(cursorKvSep)
                val key = parts.getOrNull(0)?.trim().orEmpty()
                val page = parts.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: return@mapNotNull null
                if (key.isBlank()) null else key to page
            }
            .toMap()
    }

    companion object {
        fun cursorKey(sourceId: String, targetGenre: String): String {
            val g = targetGenre.trim().lowercase().ifBlank { "all" }
            return "${sourceId.trim()}|$g"
        }
    }
}
