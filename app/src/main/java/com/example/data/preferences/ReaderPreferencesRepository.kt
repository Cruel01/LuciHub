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
import com.example.data.model.CandidateProcessingState
import com.example.data.model.CursorDecodeResult
import com.example.data.model.CursorPairKey
import com.example.data.model.DEFAULT_ACTIVE_FETCH_SOURCE_ID
import com.example.data.model.FetchCursor
import com.example.data.model.ManhwaSource
import com.example.data.model.ProgressLinePosition
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderReadingMode
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.SourceCandidateRecord
import com.example.data.model.SourceCursorStorageState
import com.example.data.model.SourceWaveStatus
import com.example.data.model.ThemeScheduleMode
import com.example.data.repository.WavePaginationStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.halamanDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "halaman_reader_prefs"
)

data class PairCursorState(
    val pairKey: String,
    val cursor: FetchCursor?,
    val storageState: SourceCursorStorageState,
    val invalidReason: String = "",
    val recentFingerprints: List<String> = emptyList(),
    val lastStatusMessage: String = "",
    val logicalPageIndex: Int = 1
)

data class PairCursorCommit(
    val pairKey: String,
    val nextCursor: FetchCursor?,
    val storageState: SourceCursorStorageState,
    val sourceId: String = "",
    val sourceName: String = "",
    val genre: String = CursorPairKey.ALL_GENRES_KEY,
    val invalidReason: String = "",
    val newFingerprint: String? = null,
    val lastPageItemsCount: Int = 0,
    val errorMessage: String = "",
    val sourceConfigFingerprint: String = "",
    val logicalPageIndex: Int = 1
)

class ReaderPreferencesRepository(private val context: Context) : WavePaginationStore {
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
        val FETCH_CURSORS_V1_JSON = stringPreferencesKey("fetch_cursors_v1_json")
        val EXHAUSTED_CURSORS_JSON = stringPreferencesKey("exhausted_cursors_json")
        val INVALID_CURSORS_JSON = stringPreferencesKey("invalid_cursors_json")
        val PAGINATION_FINGERPRINTS_JSON = stringPreferencesKey("pagination_fingerprints_json")
        val SOURCE_CONFIG_FINGERPRINTS_JSON = stringPreferencesKey("source_config_fingerprints_json")
        val ADAPTER_VERSION_KEY = intPreferencesKey("pagination_adapter_version")
        val CANDIDATE_STATES_JSON = stringPreferencesKey("candidate_states_json")
        val SOURCE_WAVE_STATUSES_JSON = stringPreferencesKey("source_wave_statuses_json")
        val LOGICAL_PAGE_INDICES_JSON = stringPreferencesKey("logical_page_indices_json")
        val CONTINUOUS_READING = booleanPreferencesKey("continuous_reading")
        val AUTO_SCROLL_SPEED = intPreferencesKey("auto_scroll_speed_px_per_sec")
        val PROGRESS_LINE_POSITION = stringPreferencesKey("progress_line_position")
        val READER_READING_MODE = stringPreferencesKey("reader_reading_mode")
        val LOW_PERFORMANCE_MODE = booleanPreferencesKey("low_performance_mode")
        val REDUCED_MOTION_MODE = booleanPreferencesKey("reduced_motion_mode")
        val ACTIVE_FETCH_SOURCE_ID = stringPreferencesKey("active_fetch_source_id")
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

        val v1Raw = parseStringMapJson(prefs[Keys.FETCH_CURSORS_V1_JSON].orEmpty())
        val legacyInt = parseLegacyCursors(prefs[Keys.FETCH_PAGE_CURSORS].orEmpty())
        val mergedCursorsV1 = mergeLegacyAndV1Cursors(v1Raw, legacyInt)
        val exhaustedSet = parseStringSetJson(prefs[Keys.EXHAUSTED_CURSORS_JSON].orEmpty())
        val invalidMap = parseStringMapJson(prefs[Keys.INVALID_CURSORS_JSON].orEmpty()).toMutableMap()
        val fingerprintsMap = parseFingerprintMapJson(prefs[Keys.PAGINATION_FINGERPRINTS_JSON].orEmpty())
        val waveStatuses = parseWaveStatusesJson(prefs[Keys.SOURCE_WAVE_STATUSES_JSON].orEmpty())
        val candidateStates = parseCandidateStatesJson(prefs[Keys.CANDIDATE_STATES_JSON].orEmpty())

        val approxPageMap = mutableMapOf<String, Int>()
        mergedCursorsV1.forEach { (k, rawCursor) ->
            when (val decoded = FetchCursor.deserialize(rawCursor)) {
                is CursorDecodeResult.Valid -> approxPageMap[k] = decoded.cursor.approxPageNumber()
                is CursorDecodeResult.Invalid -> if (!invalidMap.containsKey(k)) invalidMap[k] = decoded.reason
                CursorDecodeResult.Empty -> Unit
            }
        }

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
            fetchPageCursors = approxPageMap,
            continuousReading = prefs[Keys.CONTINUOUS_READING] ?: false,
            autoScrollSpeedPxPerSec = (prefs[Keys.AUTO_SCROLL_SPEED] ?: 180).coerceIn(60, 420),
            progressLinePosition = ProgressLinePosition.fromRaw(prefs[Keys.PROGRESS_LINE_POSITION]),
            readingMode = ReaderReadingMode.fromRaw(prefs[Keys.READER_READING_MODE]),
            lowPerformanceMode = prefs[Keys.LOW_PERFORMANCE_MODE] ?: false,
            reducedMotionMode = prefs[Keys.REDUCED_MOTION_MODE] ?: false,
            fetchCursorsV1 = mergedCursorsV1,
            exhaustedFetchCursors = exhaustedSet,
            invalidFetchCursors = invalidMap,
            paginationFingerprints = fingerprintsMap,
            sourceWaveStatuses = waveStatuses,
            candidateStates = candidateStates,
            activeFetchSourceId = prefs[Keys.ACTIVE_FETCH_SOURCE_ID]
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: DEFAULT_ACTIVE_FETCH_SOURCE_ID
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
            it[Keys.ACTIVE_FETCH_SOURCE_ID] = prefs.activeFetchSourceId.trim().ifBlank { DEFAULT_ACTIVE_FETCH_SOURCE_ID }
        }
    }

    suspend fun setActiveFetchSourceId(sourceId: String) {
        val clean = sourceId.trim().ifBlank { DEFAULT_ACTIVE_FETCH_SOURCE_ID }
        context.halamanDataStore.edit { it[Keys.ACTIVE_FETCH_SOURCE_ID] = clean }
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

    override suspend fun readPairCursorState(source: ManhwaSource, targetGenre: String): PairCursorState {
        val pairKey = cursorKey(source.id, targetGenre)
        val prefs = context.halamanDataStore.data.first()
        val storedAdapterVer = prefs[Keys.ADAPTER_VERSION_KEY] ?: 0
        val v1Map = parseStringMapJson(prefs[Keys.FETCH_CURSORS_V1_JSON].orEmpty())
        val legacyMap = parseLegacyCursors(prefs[Keys.FETCH_PAGE_CURSORS].orEmpty())
        val mergedRawMap = mergeLegacyAndV1Cursors(v1Map, legacyMap)
        val exhaustedSet = parseStringSetJson(prefs[Keys.EXHAUSTED_CURSORS_JSON].orEmpty())
        val invalidMap = parseStringMapJson(prefs[Keys.INVALID_CURSORS_JSON].orEmpty())
        val sourceConfigFps = parseStringMapJson(prefs[Keys.SOURCE_CONFIG_FINGERPRINTS_JSON].orEmpty())
        val fpMap = parseFingerprintMapJson(prefs[Keys.PAGINATION_FINGERPRINTS_JSON].orEmpty())
        val waveStatus = parseWaveStatusesJson(prefs[Keys.SOURCE_WAVE_STATUSES_JSON].orEmpty())[pairKey]
        val logicalIndices = parseStringMapJson(prefs[Keys.LOGICAL_PAGE_INDICES_JSON].orEmpty())
        val storedLogicalPage = logicalIndices[pairKey]?.toIntOrNull()?.takeIf { it >= 1 }
            ?: waveStatus?.logicalPageIndex?.takeIf { it >= 1 }

        val currentSourceConfigFp = computeSourceConfigFingerprint(source)
        val recordedSourceConfigFp = sourceConfigFps[source.id]
        val adapterOrConfigChanged = (storedAdapterVer != CURRENT_PAGINATION_ADAPTER_VERSION) ||
            (!recordedSourceConfigFp.isNullOrBlank() && recordedSourceConfigFp != currentSourceConfigFp)
        val effectiveFingerprints = if (adapterOrConfigChanged) emptyList() else fpMap[pairKey].orEmpty()

        val rawToken = mergedRawMap[pairKey]
        if (invalidMap.containsKey(pairKey)) {
            return PairCursorState(
                pairKey = pairKey,
                cursor = null,
                storageState = SourceCursorStorageState.CURSOR_INVALID,
                invalidReason = invalidMap[pairKey].orEmpty().ifBlank { "Cursor tersimpan tidak valid" },
                recentFingerprints = effectiveFingerprints,
                lastStatusMessage = waveStatus?.errorMessage.orEmpty(),
                logicalPageIndex = storedLogicalPage ?: 1
            )
        }

        val decoded = FetchCursor.deserialize(rawToken, source)
        return when (decoded) {
            is CursorDecodeResult.Invalid -> PairCursorState(
                pairKey = pairKey,
                cursor = null,
                storageState = SourceCursorStorageState.CURSOR_INVALID,
                invalidReason = decoded.reason,
                recentFingerprints = effectiveFingerprints,
                lastStatusMessage = decoded.reason,
                logicalPageIndex = storedLogicalPage ?: 1
            )
            is CursorDecodeResult.Valid -> PairCursorState(
                pairKey = pairKey,
                cursor = decoded.cursor,
                storageState = when {
                    pairKey in exhaustedSet -> SourceCursorStorageState.EXHAUSTED
                    waveStatus != null && waveStatus.storageState != SourceCursorStorageState.CURSOR_INVALID -> waveStatus.storageState
                    else -> SourceCursorStorageState.READY
                },
                recentFingerprints = effectiveFingerprints,
                lastStatusMessage = waveStatus?.errorMessage.orEmpty(),
                logicalPageIndex = storedLogicalPage ?: decoded.cursor.approxPageNumber().coerceAtLeast(1)
            )
            CursorDecodeResult.Empty -> PairCursorState(
                pairKey = pairKey,
                cursor = null,
                storageState = when {
                    pairKey in exhaustedSet -> SourceCursorStorageState.EXHAUSTED
                    waveStatus != null && waveStatus.storageState != SourceCursorStorageState.CURSOR_INVALID -> waveStatus.storageState
                    else -> SourceCursorStorageState.READY
                },
                recentFingerprints = effectiveFingerprints,
                lastStatusMessage = waveStatus?.errorMessage.orEmpty(),
                logicalPageIndex = storedLogicalPage ?: 1
            )
        }
    }

    /**
     * Atomically commits cursor, exhausted flag, invalid flag, wave status, and bounded fingerprint
     * history (window max 8) for a single `(sourceId, genre)` pair in one DataStore transaction.
     * Fingerprints are appended ONLY when [PairCursorCommit.newFingerprint] is passed after persistence succeeds.
     */
    override suspend fun commitPairCursorAtomically(commit: PairCursorCommit) {
        context.halamanDataStore.edit { prefs ->
            val v1Map = parseStringMapJson(prefs[Keys.FETCH_CURSORS_V1_JSON].orEmpty()).toMutableMap()
            val exhaustedSet = parseStringSetJson(prefs[Keys.EXHAUSTED_CURSORS_JSON].orEmpty()).toMutableSet()
            val invalidMap = parseStringMapJson(prefs[Keys.INVALID_CURSORS_JSON].orEmpty()).toMutableMap()
            val fpMap = parseFingerprintMapJson(prefs[Keys.PAGINATION_FINGERPRINTS_JSON].orEmpty()).toMutableMap()
            val waveMap = parseWaveStatusesJson(prefs[Keys.SOURCE_WAVE_STATUSES_JSON].orEmpty()).toMutableMap()
            val logicalMap = parseStringMapJson(prefs[Keys.LOGICAL_PAGE_INDICES_JSON].orEmpty()).toMutableMap()
            val sourceConfigFps = parseStringMapJson(prefs[Keys.SOURCE_CONFIG_FINGERPRINTS_JSON].orEmpty()).toMutableMap()

            val prevVersion = prefs[Keys.ADAPTER_VERSION_KEY] ?: 0
            if (prevVersion != CURRENT_PAGINATION_ADAPTER_VERSION) {
                fpMap.clear()
                prefs[Keys.ADAPTER_VERSION_KEY] = CURRENT_PAGINATION_ADAPTER_VERSION
            }
            if (commit.sourceId.isNotBlank() && commit.sourceConfigFingerprint.isNotBlank()) {
                val oldFp = sourceConfigFps[commit.sourceId]
                if (!oldFp.isNullOrBlank() && oldFp != commit.sourceConfigFingerprint) {
                    val keysForSource = fpMap.keys.filter {
                        CursorPairKey.decode(it)?.first == commit.sourceId
                    }
                    keysForSource.forEach { fpMap.remove(it) }
                }
                sourceConfigFps[commit.sourceId] = commit.sourceConfigFingerprint
            }

            val safeLogicalPage = commit.logicalPageIndex.coerceAtLeast(1)
            logicalMap[commit.pairKey] = safeLogicalPage.toString()

            if (commit.nextCursor != null) {
                v1Map[commit.pairKey] = commit.nextCursor.serialize()
            } else if (commit.storageState == SourceCursorStorageState.CURSOR_INVALID) {
                // Keep corrupted raw payload flagged until user explicitly resets it
            }

            when (commit.storageState) {
                SourceCursorStorageState.EXHAUSTED -> {
                    exhaustedSet.add(commit.pairKey)
                    invalidMap.remove(commit.pairKey)
                }
                SourceCursorStorageState.CURSOR_INVALID -> {
                    invalidMap[commit.pairKey] = commit.invalidReason.ifBlank { "Cursor tidak dapat dibaca" }
                }
                else -> {
                    exhaustedSet.remove(commit.pairKey)
                    invalidMap.remove(commit.pairKey)
                }
            }

            val fp = commit.newFingerprint?.trim().orEmpty()
            if (fp.isNotBlank()) {
                val updatedWindow = (fpMap[commit.pairKey].orEmpty().filterNot { it == fp } + fp)
                    .takeLast(MAX_FINGERPRINT_WINDOW)
                fpMap[commit.pairKey] = updatedWindow
            }

            waveMap[commit.pairKey] = SourceWaveStatus(
                sourceId = commit.sourceId.ifBlank { CursorPairKey.decode(commit.pairKey)?.first.orEmpty() },
                sourceName = commit.sourceName,
                genre = commit.genre,
                cursor = commit.nextCursor,
                cursorInvalidReason = commit.invalidReason,
                storageState = commit.storageState,
                lastPageItemsCount = commit.lastPageItemsCount,
                errorMessage = commit.errorMessage,
                updatedAtMillis = System.currentTimeMillis(),
                logicalPageIndex = safeLogicalPage
            )

            prefs[Keys.FETCH_CURSORS_V1_JSON] = encodeStringMapJson(v1Map)
            prefs[Keys.EXHAUSTED_CURSORS_JSON] = encodeStringSetJson(exhaustedSet)
            prefs[Keys.INVALID_CURSORS_JSON] = encodeStringMapJson(invalidMap)
            prefs[Keys.PAGINATION_FINGERPRINTS_JSON] = encodeFingerprintMapJson(fpMap)
            prefs[Keys.SOURCE_WAVE_STATUSES_JSON] = encodeWaveStatusesJson(waveMap)
            prefs[Keys.LOGICAL_PAGE_INDICES_JSON] = encodeStringMapJson(logicalMap)
            prefs[Keys.SOURCE_CONFIG_FINGERPRINTS_JSON] = encodeStringMapJson(sourceConfigFps)
        }
    }

    /**
     * Single logical reset for `(sourceId, genre)`: clears cursor, exhausted state,
     * `CURSOR_INVALID` flag, wave status, and bounded fingerprint history together in one edit.
     * Optionally clears [CandidateProcessingState.REJECTED] records for that pair when requested.
     */
    override suspend fun resetPaginationForPair(
        sourceId: String,
        targetGenre: String,
        resetRejectedCandidates: Boolean
    ) {
        val pairKey = cursorKey(sourceId, targetGenre)
        val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
        context.halamanDataStore.edit { prefs ->
            val v1Map = parseStringMapJson(prefs[Keys.FETCH_CURSORS_V1_JSON].orEmpty()).toMutableMap()
            val legacyMap = parseLegacyCursors(prefs[Keys.FETCH_PAGE_CURSORS].orEmpty()).toMutableMap()
            val exhaustedSet = parseStringSetJson(prefs[Keys.EXHAUSTED_CURSORS_JSON].orEmpty()).toMutableSet()
            val invalidMap = parseStringMapJson(prefs[Keys.INVALID_CURSORS_JSON].orEmpty()).toMutableMap()
            val fpMap = parseFingerprintMapJson(prefs[Keys.PAGINATION_FINGERPRINTS_JSON].orEmpty()).toMutableMap()
            val waveMap = parseWaveStatusesJson(prefs[Keys.SOURCE_WAVE_STATUSES_JSON].orEmpty()).toMutableMap()
            val logicalMap = parseStringMapJson(prefs[Keys.LOGICAL_PAGE_INDICES_JSON].orEmpty()).toMutableMap()

            v1Map.remove(pairKey)
            legacyMap.remove(pairKey)
            legacyMap.remove("${sourceId.trim()}|$genreNorm")
            exhaustedSet.remove(pairKey)
            invalidMap.remove(pairKey)
            fpMap.remove(pairKey)
            waveMap.remove(pairKey)
            logicalMap.remove(pairKey)

            prefs[Keys.FETCH_CURSORS_V1_JSON] = encodeStringMapJson(v1Map)
            prefs[Keys.FETCH_PAGE_CURSORS] = legacyMap.entries.joinToString(cursorEntrySep) { "${it.key}$cursorKvSep${it.value}" }
            prefs[Keys.EXHAUSTED_CURSORS_JSON] = encodeStringSetJson(exhaustedSet)
            prefs[Keys.INVALID_CURSORS_JSON] = encodeStringMapJson(invalidMap)
            prefs[Keys.PAGINATION_FINGERPRINTS_JSON] = encodeFingerprintMapJson(fpMap)
            prefs[Keys.SOURCE_WAVE_STATUSES_JSON] = encodeWaveStatusesJson(waveMap)
            prefs[Keys.LOGICAL_PAGE_INDICES_JSON] = encodeStringMapJson(logicalMap)

            if (resetRejectedCandidates) {
                val candMap = parseCandidateStatesJson(prefs[Keys.CANDIDATE_STATES_JSON].orEmpty()).toMutableMap()
                val toRemove = candMap.values
                    .filter {
                        it.sourceId == sourceId.trim() &&
                            (genreNorm == CursorPairKey.ALL_GENRES_KEY || it.genreKey == genreNorm) &&
                            it.state == CandidateProcessingState.REJECTED
                    }
                    .map { it.candidateKey }
                toRemove.forEach { candMap.remove(it) }
                prefs[Keys.CANDIDATE_STATES_JSON] = encodeCandidateStatesJson(candMap)
            }
        }
    }

    /**
     * Explicit rescan helper: resets fingerprint history for `(sourceId, genre)` or all pairs
     * so sources recovered from temporary pagination issues can be re-evaluated cleanly.
     */
    override suspend fun resetFingerprintHistory(sourceId: String?, targetGenre: String?) {
        context.halamanDataStore.edit { prefs ->
            val fpMap = parseFingerprintMapJson(prefs[Keys.PAGINATION_FINGERPRINTS_JSON].orEmpty()).toMutableMap()
            val waveMap = parseWaveStatusesJson(prefs[Keys.SOURCE_WAVE_STATUSES_JSON].orEmpty()).toMutableMap()
            if (sourceId.isNullOrBlank()) {
                fpMap.clear()
                waveMap.entries.forEach { (k, st) ->
                    if (st.storageState == SourceCursorStorageState.PAGINATION_LOOP) {
                        waveMap[k] = st.copy(storageState = SourceCursorStorageState.READY, errorMessage = "")
                    }
                }
            } else {
                val pairKey = cursorKey(sourceId, targetGenre.orEmpty())
                fpMap.remove(pairKey)
                waveMap[pairKey]?.let { st ->
                    if (st.storageState == SourceCursorStorageState.PAGINATION_LOOP) {
                        waveMap[pairKey] = st.copy(storageState = SourceCursorStorageState.READY, errorMessage = "")
                    }
                }
            }
            prefs[Keys.PAGINATION_FINGERPRINTS_JSON] = encodeFingerprintMapJson(fpMap)
            prefs[Keys.SOURCE_WAVE_STATUSES_JSON] = encodeWaveStatusesJson(waveMap)
        }
    }

    override suspend fun upsertCandidateStates(records: List<SourceCandidateRecord>) {
        if (records.isEmpty()) return
        context.halamanDataStore.edit { prefs ->
            val map = parseCandidateStatesJson(prefs[Keys.CANDIDATE_STATES_JSON].orEmpty()).toMutableMap()
            records.forEach { rec ->
                map[rec.candidateKey] = rec
            }
            // Keep bounded size (3000 most recent records) while retaining all ACCEPTED/REJECTED/PENDING_REVIEW
            val compacted = if (map.size > MAX_CANDIDATE_RECORDS) {
                map.values.sortedByDescending { it.updatedAtMillis }.take(MAX_CANDIDATE_RECORDS)
                    .associateBy { it.candidateKey }
            } else {
                map
            }
            prefs[Keys.CANDIDATE_STATES_JSON] = encodeCandidateStatesJson(compacted)
        }
    }

    override suspend fun readCandidateStates(): Map<String, SourceCandidateRecord> {
        val prefs = context.halamanDataStore.data.first()
        return parseCandidateStatesJson(prefs[Keys.CANDIDATE_STATES_JSON].orEmpty())
    }

    suspend fun markCorruptCursorRawForTest(sourceId: String, targetGenre: String, rawCorrupt: String, reason: String = "Cursor korup") {
        val pairKey = cursorKey(sourceId, targetGenre)
        context.halamanDataStore.edit { prefs ->
            val v1Map = parseStringMapJson(prefs[Keys.FETCH_CURSORS_V1_JSON].orEmpty()).toMutableMap()
            val invalidMap = parseStringMapJson(prefs[Keys.INVALID_CURSORS_JSON].orEmpty()).toMutableMap()
            v1Map[pairKey] = rawCorrupt
            invalidMap[pairKey] = reason
            prefs[Keys.FETCH_CURSORS_V1_JSON] = encodeStringMapJson(v1Map)
            prefs[Keys.INVALID_CURSORS_JSON] = encodeStringMapJson(invalidMap)
        }
    }

    suspend fun updateFetchPageCursors(updates: Map<String, Int>) {
        if (updates.isEmpty()) return
        context.halamanDataStore.edit { prefs ->
            val v1Map = parseStringMapJson(prefs[Keys.FETCH_CURSORS_V1_JSON].orEmpty()).toMutableMap()
            val invalidMap = parseStringMapJson(prefs[Keys.INVALID_CURSORS_JSON].orEmpty()).toMutableMap()
            updates.forEach { (k, page) ->
                val cleanKey = migrateLegacyRawPairKey(k.trim())
                if (cleanKey.isNotBlank()) {
                    v1Map[cleanKey] = FetchCursor.PageNumber(page.coerceAtLeast(1)).serialize()
                    invalidMap.remove(cleanKey)
                }
            }
            prefs[Keys.FETCH_CURSORS_V1_JSON] = encodeStringMapJson(v1Map)
            prefs[Keys.INVALID_CURSORS_JSON] = encodeStringMapJson(invalidMap)
        }
    }

    suspend fun clearFetchPageCursors() {
        context.halamanDataStore.edit { prefs ->
            prefs.remove(Keys.FETCH_PAGE_CURSORS)
            prefs.remove(Keys.FETCH_CURSORS_V1_JSON)
            prefs.remove(Keys.EXHAUSTED_CURSORS_JSON)
            prefs.remove(Keys.INVALID_CURSORS_JSON)
            prefs.remove(Keys.PAGINATION_FINGERPRINTS_JSON)
            prefs.remove(Keys.SOURCE_WAVE_STATUSES_JSON)
            prefs.remove(Keys.LOGICAL_PAGE_INDICES_JSON)
        }
    }

    private fun mergeLegacyAndV1Cursors(
        v1Map: Map<String, String>,
        legacyMap: Map<String, Int>
    ): Map<String, String> {
        val out = v1Map.toMutableMap()
        legacyMap.forEach { (rawKey, page) ->
            val encodedKey = migrateLegacyRawPairKey(rawKey)
            if (!out.containsKey(encodedKey)) {
                out[encodedKey] = FetchCursor.PageNumber(page.coerceAtLeast(1)).serialize()
            }
        }
        return out
    }

    private fun migrateLegacyRawPairKey(rawKey: String): String {
        if (rawKey.isBlank()) return ""
        val decoded = CursorPairKey.decode(rawKey)
        if (decoded != null) {
            return CursorPairKey.encode(decoded.first, decoded.second)
        }
        val sep = rawKey.lastIndexOf('|')
        return if (sep > 0) {
            CursorPairKey.encode(rawKey.substring(0, sep), rawKey.substring(sep + 1))
        } else {
            CursorPairKey.encode(rawKey, CursorPairKey.ALL_GENRES_KEY)
        }
    }

    private fun parseLegacyCursors(raw: String): Map<String, Int> {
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

    private fun parseStringMapJson(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { k ->
                    put(k, obj.optString(k, ""))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeStringMapJson(map: Map<String, String>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun parseStringSetJson(raw: String): Set<String> {
        if (raw.isBlank()) return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "").trim()
                    if (v.isNotBlank()) add(v)
                }
            }
        }.getOrDefault(emptySet())
    }

    private fun encodeStringSetJson(set: Set<String>): String =
        JSONArray().apply { set.forEach { put(it) } }.toString()

    private fun parseFingerprintMapJson(raw: String): Map<String, List<String>> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { k ->
                    val arr = obj.optJSONArray(k) ?: return@forEach
                    val list = buildList {
                        for (i in 0 until arr.length()) {
                            val s = arr.optString(i, "").trim()
                            if (s.isNotBlank()) add(s)
                        }
                    }.takeLast(MAX_FINGERPRINT_WINDOW)
                    if (list.isNotEmpty()) put(k, list)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeFingerprintMapJson(map: Map<String, List<String>>): String {
        val obj = JSONObject()
        map.forEach { (k, list) ->
            val arr = JSONArray()
            list.takeLast(MAX_FINGERPRINT_WINDOW).forEach { arr.put(it) }
            obj.put(k, arr)
        }
        return obj.toString()
    }

    private fun parseWaveStatusesJson(raw: String): Map<String, SourceWaveStatus> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { k ->
                    val stObj = obj.optJSONObject(k) ?: return@forEach
                    SourceWaveStatus.fromJson(stObj)?.let { put(k, it) }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeWaveStatusesJson(map: Map<String, SourceWaveStatus>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v.toJson()) }
        return obj.toString()
    }

    private fun parseCandidateStatesJson(raw: String): Map<String, SourceCandidateRecord> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { k ->
                    val recObj = obj.optJSONObject(k) ?: return@forEach
                    SourceCandidateRecord.fromJson(recObj)?.let { put(k, it) }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeCandidateStatesJson(map: Map<String, SourceCandidateRecord>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v.toJson()) }
        return obj.toString()
    }

    companion object {
        const val MAX_FINGERPRINT_WINDOW = 8
        const val CURRENT_PAGINATION_ADAPTER_VERSION = 2
        const val MAX_CANDIDATE_RECORDS = 3000

        fun cursorKey(sourceId: String, targetGenre: String): String =
            CursorPairKey.encode(sourceId, targetGenre)

        fun computeSourceConfigFingerprint(source: ManhwaSource): String =
            "${source.baseUrl.trim().lowercase()}|${source.adapterType.trim().uppercase()}"
    }
}
