package com.example.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.LocalResumeEntity
import com.example.data.local.OfflineChapterEntity
import com.example.data.model.AdapterType
import com.example.data.model.AiRecommendation
import com.example.data.model.BookmarkEntry
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterSummary
import com.example.data.model.LeaderboardEntry
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.ReadingProgress
import com.example.data.model.ReadingSession
import com.example.data.model.ThemeScheduleMode
import com.example.data.model.UserProfile
import com.example.data.preferences.ReaderPreferencesRepository
import com.example.data.repository.HalamanRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "HalamanViewModel"

sealed interface ScreenRoute {
    data object Home : ScreenRoute
    data object Explorer : ScreenRoute
    data object Library : ScreenRoute
    data object Profile : ScreenRoute
    data class Detail(val manhwaId: String) : ScreenRoute
    data class Reader(val manhwaId: String, val chapterId: String? = null) : ScreenRoute
}

data class ReaderSessionState(
    val manhwa: ManhwaItem? = null,
    val chapters: List<ChapterSummary> = emptyList(),
    val activeChapter: ChapterSummary? = null,
    val pages: List<ChapterPage> = emptyList(),
    val currentPageIndex: Int = 0,
    val initialScrollOffset: Int = 0,
    val loading: Boolean = false,
    val elapsedSessionSeconds: Long = 0L,
    val error: String? = null
)

data class HalamanUiState(
    val profile: UserProfile? = null,
    val leaderboard: List<LeaderboardEntry> = emptyList(),
    val sources: List<ManhwaSource> = emptyList(),
    val library: List<ManhwaItem> = emptyList(),
    val progressList: List<ReadingProgress> = emptyList(),
    val bookmarks: List<BookmarkEntry> = emptyList(),
    val recommendations: List<AiRecommendation> = emptyList(),
    val sessions: List<ReadingSession> = emptyList(),
    val offlineChapters: List<OfflineChapterEntity> = emptyList(),
    val preferences: ReaderPreferences = ReaderPreferences(),
    val searchQuery: String = "",
    val selectedSourceFilters: Set<String> = emptySet(),
    val selectedGenreFilters: Set<String> = emptySet(),
    val isSyncingSources: Boolean = false,
    val isNormalizingAi: Boolean = false,
    val isRecommendingAi: Boolean = false,
    val aiErrorMessage: String? = null,
    val syncReport: String? = null,
    val dataErrorMessage: String? = null
)

class HalamanViewModel(
    private val uid: String,
    private val repository: HalamanRepository,
    private val prefsRepository: ReaderPreferencesRepository
) : ViewModel() {

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _searchQuery = MutableStateFlow("")
    private val _selectedSources = MutableStateFlow<Set<String>>(emptySet())
    private val _selectedGenres = MutableStateFlow<Set<String>>(emptySet())
    private val _isSyncing = MutableStateFlow(false)
    private val _isNormalizing = MutableStateFlow(false)
    private val _isRecommending = MutableStateFlow(false)
    private val _aiError = MutableStateFlow<String?>(null)
    private val _syncReport = MutableStateFlow<String?>(null)
    private val _dataError = MutableStateFlow<String?>(null)

    private val _detailChapters = MutableStateFlow<List<ChapterSummary>>(emptyList())
    val detailChapters: StateFlow<List<ChapterSummary>> = _detailChapters.asStateFlow()

    private val _detailResume = MutableStateFlow<LocalResumeEntity?>(null)
    val detailResume: StateFlow<LocalResumeEntity?> = _detailResume.asStateFlow()

    private val _readerState = MutableStateFlow(ReaderSessionState())
    val readerState: StateFlow<ReaderSessionState> = _readerState.asStateFlow()

    private var timerJob: Job? = null

    private fun <T> FlowSafe(flow: kotlinx.coroutines.flow.Flow<T>, fallback: T): kotlinx.coroutines.flow.Flow<T> =
        flow.catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            val msg = (fsErr ?: error).message ?: "Gagal memuat data cloud."
            Log.e(TAG, "Stream error: $msg", error)
            _dataError.value = msg
            emit(fallback)
        }

    private val profileFlow = FlowSafe(repository.observeProfile(uid), null)
    private val leaderboardFlow = FlowSafe(repository.observeLeaderboard(), emptyList())
    private val sourcesFlow = FlowSafe(repository.observeSources(uid), emptyList())
    private val libraryFlow = FlowSafe(repository.observeLibrary(uid), emptyList())
    private val progressFlow = FlowSafe(repository.observeProgress(uid), emptyList())
    private val bookmarksFlow = FlowSafe(repository.observeBookmarks(uid), emptyList())
    private val recsFlow = FlowSafe(repository.observeRecommendations(uid), emptyList())
    private val sessionsFlow = FlowSafe(repository.observeSessions(uid), emptyList())
    private val offlineFlow = repository.observeOfflineChapters()
    private val prefsFlow = prefsRepository.preferencesFlow

    private data class CoreCloudData(
        val profile: UserProfile?,
        val leaderboard: List<LeaderboardEntry>,
        val sources: List<ManhwaSource>,
        val library: List<ManhwaItem>,
        val progressList: List<ReadingProgress>
    )

    private data class SecondaryCloudData(
        val bookmarks: List<BookmarkEntry>,
        val recommendations: List<AiRecommendation>,
        val sessions: List<ReadingSession>,
        val offlineChapters: List<OfflineChapterEntity>,
        val preferences: ReaderPreferences
    )

    private data class OperationFlags(
        val isSyncing: Boolean,
        val isNormalizing: Boolean,
        val isRecommending: Boolean,
        val aiError: String?,
        val syncReport: String?
    )

    val uiState: StateFlow<HalamanUiState> = combine(
        combine(profileFlow, leaderboardFlow, sourcesFlow, libraryFlow, progressFlow, ::CoreCloudData),
        combine(bookmarksFlow, recsFlow, sessionsFlow, offlineFlow, prefsFlow, ::SecondaryCloudData),
        combine(_searchQuery, _selectedSources, _selectedGenres, ::Triple),
        combine(_isSyncing, _isNormalizing, _isRecommending, _aiError, _syncReport, ::OperationFlags),
        _dataError
    ) { core, secondary, filters, ops, dErr ->
        HalamanUiState(
            profile = core.profile,
            leaderboard = core.leaderboard,
            sources = core.sources,
            library = core.library,
            progressList = core.progressList,
            bookmarks = secondary.bookmarks,
            recommendations = secondary.recommendations,
            sessions = secondary.sessions,
            offlineChapters = secondary.offlineChapters,
            preferences = secondary.preferences,
            searchQuery = filters.first,
            selectedSourceFilters = filters.second,
            selectedGenreFilters = filters.third,
            isSyncingSources = ops.isSyncing,
            isNormalizingAi = ops.isNormalizing,
            isRecommendingAi = ops.isRecommending,
            aiErrorMessage = ops.aiError,
            syncReport = ops.syncReport,
            dataErrorMessage = dErr
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = HalamanUiState()
    )

    init {
        viewModelScope.launch {
            val res = repository.ensureUserInitialized()
            if (res.isFailure) {
                _dataError.value = res.exceptionOrNull()?.localizedMessage
            }
        }
    }

    // --- Filters ---
    fun setSearchQuery(q: String) { _searchQuery.value = q }
    fun toggleSourceFilter(sourceName: String) {
        val current = _selectedSources.value.toMutableSet()
        if (!current.add(sourceName)) current.remove(sourceName)
        _selectedSources.value = current
    }
    fun toggleGenreFilter(genre: String) {
        val current = _selectedGenres.value.toMutableSet()
        if (!current.add(genre)) current.remove(genre)
        _selectedGenres.value = current
    }
    fun setSingleGenreFilter(genre: String) {
        _selectedGenres.value = setOf(genre)
    }
    fun clearFilters() {
        _searchQuery.value = ""
        _selectedSources.value = emptySet()
        _selectedGenres.value = emptySet()
    }
    fun clearAiError() { _aiError.value = null }
    fun clearSyncReport() { _syncReport.value = null }
    fun clearDataError() { _dataError.value = null }

    // --- Preferences ---
    fun setThemeMode(mode: ThemeScheduleMode) {
        viewModelScope.launch { prefsRepository.setThemeMode(mode) }
    }
    fun setScheduleHours(dayStart: Int, nightStart: Int) {
        viewModelScope.launch { prefsRepository.setScheduleHours(dayStart, nightStart) }
    }
    fun adjustFontSize(delta: Float) {
        viewModelScope.launch {
            val next = (uiState.value.preferences.readerFontSizeSp + delta).coerceIn(14f, 28f)
            prefsRepository.setFontSize(next)
        }
    }
    fun setFontSize(sizeSp: Float) {
        viewModelScope.launch { prefsRepository.setFontSize(sizeSp) }
    }
    fun setReaderSurface(mode: ReaderSurfaceMode) {
        viewModelScope.launch { prefsRepository.setReaderSurface(mode) }
    }
    fun setHideControlsOnScroll(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setHideControlsOnScroll(enabled) }
    }

    // --- Sources CRUD ---
    fun saveSource(existingId: String?, name: String, baseUrl: String, adapter: AdapterType, enabled: Boolean) {
        viewModelScope.launch {
            val res = repository.upsertSource(existingId, name, baseUrl, adapter, enabled)
            res.onSuccess {
                _messages.tryEmit(if (existingId == null) "Sumber ditambahkan." else "Sumber diperbarui.")
            }.onFailure {
                _messages.tryEmit(it.localizedMessage ?: "Gagal menyimpan sumber.")
            }
        }
    }

    fun toggleSourceEnabled(source: ManhwaSource, enabled: Boolean) {
        viewModelScope.launch {
            repository.toggleSourceEnabled(source, enabled)
                .onFailure { _messages.tryEmit(it.localizedMessage ?: "Gagal mengubah status sumber.") }
        }
    }

    fun deleteSource(sourceId: String) {
        viewModelScope.launch {
            repository.deleteSource(sourceId)
                .onSuccess { _messages.tryEmit("Sumber dihapus.") }
                .onFailure { _messages.tryEmit(it.localizedMessage ?: "Gagal menghapus sumber.") }
        }
    }

    // --- Manhwa CRUD ---
    fun saveManhwa(
        existingId: String?,
        title: String,
        author: String,
        synopsis: String,
        coverUrl: String,
        status: ManhwaStatus,
        rating: Double,
        totalChapters: Long,
        rawTagsCsv: String,
        normalizedGenres: List<String>,
        sourceName: String,
        sourceUrl: String
    ) {
        viewModelScope.launch {
            val rawTags = rawTagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            val res = repository.saveManhwaManual(
                existingId, title, author, synopsis, coverUrl, status, rating, totalChapters,
                rawTags, normalizedGenres, sourceName, sourceUrl
            )
            res.onSuccess {
                _messages.tryEmit(if (existingId == null) "Manhwa berhasil ditambahkan." else "Manhwa diperbarui.")
            }.onFailure {
                _messages.tryEmit(it.localizedMessage ?: "Gagal menyimpan manhwa.")
            }
        }
    }

    fun deleteManhwa(manhwaId: String) {
        viewModelScope.launch {
            repository.deleteManhwa(manhwaId)
                .onSuccess { _messages.tryEmit("Manhwa dihapus dari katalog.") }
                .onFailure { _messages.tryEmit(it.localizedMessage ?: "Gagal menghapus manhwa.") }
        }
    }

    fun toggleFavorite(item: ManhwaItem) {
        viewModelScope.launch {
            repository.toggleFavorite(item)
                .onSuccess {
                    _messages.tryEmit(if (!item.favorite) "Disimpan ke Favorit" else "Dihapus dari Favorit")
                }
                .onFailure {
                    _messages.tryEmit(it.localizedMessage ?: "Gagal memperbarui favorit.")
                }
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        viewModelScope.launch {
            repository.deleteBookmark(bookmarkId)
                .onSuccess { _messages.tryEmit("Bookmark dihapus.") }
                .onFailure { _messages.tryEmit(it.localizedMessage ?: "Gagal menghapus bookmark.") }
        }
    }

    // --- Live Multi-Source Sync + AI ---
    fun syncAllSources(query: String = "") {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _syncReport.value = null
            try {
                val (results, merged) = repository.syncSourcesAndMerge(
                    sources = uiState.value.sources,
                    existingLibrary = uiState.value.library,
                    query = query
                )
                val summary = buildString {
                    append("Tersinkron: $merged judul diproses.")
                    results.forEach { r ->
                        val mark = if (r.success) "✓" else "!"
                        append("\n$mark ${r.sourceName}: ${r.statusMessage}")
                    }
                }
                _syncReport.value = summary
                _messages.tryEmit("Sinkronisasi selesai ($merged judul).")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _syncReport.value = "Sinkronisasi gagal: ${e.localizedMessage ?: "error jaringan"}"
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun normalizeGenresWithAi() {
        if (_isNormalizing.value) return
        viewModelScope.launch {
            _isNormalizing.value = true
            _aiError.value = null
            val res = repository.runAiGenreNormalization(uiState.value.library)
            res.onSuccess { count ->
                _messages.tryEmit("AI Gemini menormalisasi genre untuk $count judul!")
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Normalisasi AI gagal."
                _aiError.value = msg
                _messages.tryEmit(msg)
            }
            _isNormalizing.value = false
        }
    }

    fun generateRecommendationsWithAi() {
        if (_isRecommending.value) return
        viewModelScope.launch {
            _isRecommending.value = true
            _aiError.value = null
            val res = repository.runAiRecommendations(
                library = uiState.value.library,
                progressList = uiState.value.progressList
            )
            res.onSuccess { list ->
                _messages.tryEmit("${list.size} rekomendasi AI personal diperbarui!")
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Rekomendasi AI gagal."
                _aiError.value = msg
                _messages.tryEmit(msg)
            }
            _isRecommending.value = false
        }
    }

    // --- Detail & Offline Download ---
    fun loadDetail(manhwa: ManhwaItem) {
        viewModelScope.launch {
            _detailResume.value = repository.getLocalResumePosition(manhwa.id)
            _detailChapters.value = repository.loadChaptersForManhwa(manhwa)
        }
    }

    fun downloadChapterOffline(manhwa: ManhwaItem, chapter: ChapterSummary) {
        viewModelScope.launch {
            _messages.tryEmit("Mengunduh ${chapter.title} untuk mode offline...")
            repository.downloadChapterOffline(manhwa, chapter)
                .onSuccess {
                    _detailChapters.value = _detailChapters.value.map {
                        if (it.id == chapter.id) it.copy(offlineSaved = true) else it
                    }
                    _messages.tryEmit("${chapter.title} siap dibaca offline!")
                }
                .onFailure {
                    _messages.tryEmit(it.localizedMessage ?: "Gagal mengunduh bab.")
                }
        }
    }

    fun deleteOfflineChapter(chapterKey: String) {
        viewModelScope.launch {
            repository.deleteOfflineChapter(chapterKey)
            _messages.tryEmit("Unduhan offline dihapus.")
        }
    }

    // --- Reader Session (Auto-Resume, Real-Time Timer, Page Bookmark) ---
    fun openReader(manhwa: ManhwaItem, requestedChapterId: String? = null) {
        stopReaderTimer()
        viewModelScope.launch {
            _readerState.value = ReaderSessionState(manhwa = manhwa, loading = true)
            val chapters = repository.loadChaptersForManhwa(manhwa)
            val localResume = repository.getLocalResumePosition(manhwa.id)
            val cloudResume = uiState.value.progressList.firstOrNull { it.manhwaId == manhwa.id }

            val targetChapter = when {
                requestedChapterId != null -> chapters.firstOrNull { it.id == requestedChapterId }
                localResume != null -> chapters.firstOrNull { it.id == localResume.chapterId }
                cloudResume != null -> chapters.firstOrNull { it.id == cloudResume.chapterId }
                else -> null
            } ?: chapters.lastOrNull() ?: ChapterSummary(
                id = "ch_${manhwa.id}_1",
                manhwaId = manhwa.id,
                number = 1.0,
                title = "Bab 1",
                sourceName = manhwa.sourceNames.firstOrNull() ?: "Halaman",
                pageCount = 4
            )

            val pages = repository.loadChapterPages(manhwa, targetChapter)
            val resumePage = when {
                localResume != null && localResume.chapterId == targetChapter.id -> localResume.lastPageIndex
                cloudResume != null && cloudResume.chapterId == targetChapter.id -> cloudResume.lastPageIndex.toInt()
                else -> 0
            }.coerceIn(0, (pages.size - 1).coerceAtLeast(0))

            val resumeScroll = if (localResume?.chapterId == targetChapter.id) localResume.scrollOffset else 0

            _readerState.value = ReaderSessionState(
                manhwa = manhwa,
                chapters = chapters,
                activeChapter = targetChapter,
                pages = pages,
                currentPageIndex = resumePage,
                initialScrollOffset = resumeScroll,
                loading = false,
                elapsedSessionSeconds = 0L
            )
            startReaderTimer()
        }
    }

    fun switchReaderChapter(chapter: ChapterSummary) {
        val manhwa = _readerState.value.manhwa ?: return
        saveCurrentProgressNow(completed = false)
        viewModelScope.launch {
            _readerState.value = _readerState.value.copy(loading = true, error = null)
            val pages = repository.loadChapterPages(manhwa, chapter)
            _readerState.value = _readerState.value.copy(
                activeChapter = chapter,
                pages = pages,
                currentPageIndex = 0,
                initialScrollOffset = 0,
                loading = false
            )
        }
    }

    fun updateReaderPage(pageIndex: Int, scrollOffset: Int) {
        val state = _readerState.value
        val maxIdx = (state.pages.size - 1).coerceAtLeast(0)
        val clamped = pageIndex.coerceIn(0, maxIdx)
        if (clamped != state.currentPageIndex) {
            _readerState.value = state.copy(currentPageIndex = clamped, initialScrollOffset = scrollOffset)
        }
    }

    fun bookmarkCurrentPage(note: String) {
        val state = _readerState.value
        val manhwa = state.manhwa ?: return
        val chapter = state.activeChapter ?: return
        viewModelScope.launch {
            repository.addPageBookmark(
                manhwa = manhwa,
                chapterId = chapter.id,
                chapterNumber = chapter.number,
                pageNumber = state.currentPageIndex + 1,
                note = note.ifBlank { "Halaman ${state.currentPageIndex + 1} (${chapter.title})" }
            ).onSuccess {
                _messages.tryEmit("Halaman ${state.currentPageIndex + 1} ditandai di Bookmark!")
            }.onFailure {
                _messages.tryEmit(it.localizedMessage ?: "Gagal menyimpan bookmark halaman.")
            }
        }
    }

    private fun startReaderTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            var unsavedSeconds = 0L
            while (isActive) {
                delay(1000L)
                _readerState.value = _readerState.value.copy(
                    elapsedSessionSeconds = _readerState.value.elapsedSessionSeconds + 1L
                )
                unsavedSeconds++
                if (unsavedSeconds >= 15L) {
                    val delta = unsavedSeconds
                    unsavedSeconds = 0L
                    persistProgress(deltaSeconds = delta, completed = false)
                }
            }
        }
    }

    fun stopReaderTimerAndSave(markCompleted: Boolean = false) {
        val elapsed = _readerState.value.elapsedSessionSeconds.coerceAtMost(30L)
        stopReaderTimer()
        persistProgress(deltaSeconds = elapsed, completed = markCompleted)
    }

    fun saveCurrentProgressNow(completed: Boolean) {
        persistProgress(deltaSeconds = 0L, completed = completed)
    }

    private fun persistProgress(deltaSeconds: Long, completed: Boolean) {
        val state = _readerState.value
        val manhwa = state.manhwa ?: return
        val chapter = state.activeChapter ?: return
        val totalPages = state.pages.size.coerceAtLeast(1)
        val isComplete = completed || (state.currentPageIndex >= totalPages - 1 && totalPages > 1)
        val snapshot = uiState.value
        viewModelScope.launch {
            repository.saveReadingProgress(
                manhwa = manhwa,
                chapter = chapter,
                pageIndex = state.currentPageIndex,
                totalPages = totalPages,
                scrollOffset = state.initialScrollOffset,
                sessionDeltaSeconds = deltaSeconds,
                chapterCompleted = isComplete,
                bookmarkCount = snapshot.bookmarks.size,
                activeSourceCount = snapshot.sources.count { it.enabled },
                offlineCount = snapshot.offlineChapters.size
            )
        }
    }

    private fun stopReaderTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    override fun onCleared() {
        stopReaderTimer()
        super.onCleared()
    }

    class Factory(
        private val uid: String,
        private val application: Application
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val repo = HalamanRepository(application.applicationContext)
            val prefs = ReaderPreferencesRepository(application.applicationContext)
            return HalamanViewModel(uid, repo, prefs) as T
        }
    }
}
