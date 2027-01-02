package com.example.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.localizedErrorMessage
import com.example.core.suspendRunCatching
import com.example.data.local.LocalResumeEntity
import com.example.data.local.OfflineChapterEntity
import com.example.data.model.AdapterType
import com.example.data.model.AiRecommendation
import com.example.data.model.BatchDownloadState
import com.example.data.model.BookmarkEntry
import com.example.data.model.BulkGetSummary
import com.example.data.model.CandidateProcessingState
import com.example.data.model.ChapterAccessState
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterSummary
import com.example.data.model.CoverRecoveryKey
import com.example.data.model.CoverRecoveryState
import com.example.data.model.CoverRecoveryStatusEntry
import com.example.data.model.CursorDecodeResult
import com.example.data.model.CursorPairKey
import com.example.data.model.DEFAULT_ACTIVE_FETCH_SOURCE_ID
import com.example.data.model.DuplicateCandidate
import com.example.data.model.DuplicateGroup
import com.example.data.model.FetchCursor
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.PendingFetchRequest
import com.example.data.model.ProgressLinePosition
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderReadingMode
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.ReloadScopeMode
import com.example.data.model.ReadingProgress
import com.example.data.model.ReadingSession
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.SmartSearchOutcome
import com.example.data.model.SmartSearchSourceStatus
import com.example.data.model.SmartSearchSourceStatusCode
import com.example.data.model.SourceCursorStorageState
import com.example.data.model.SourceDiagnosticProbeResult
import com.example.data.model.SourceFetchState
import com.example.data.model.SourceWaveStatus
import com.example.data.model.ThemeScheduleMode
import com.example.data.model.UserProfile
import com.example.data.model.WaveFetchProgress
import com.example.data.model.cleanSynopsisText
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.resolveSingleActiveFetchSource
import com.example.data.model.resolveSourceResumePageNumber
import com.example.BuildConfig
import com.example.data.network.AppUpdateInfo
import com.example.data.network.DEFAULT_WAVE_CAPACITY
import com.example.data.network.GitHubUpdateChecker
import com.example.data.network.MangaRouteParser
import com.example.data.preferences.ReaderPreferencesRepository
import com.example.data.repository.HalamanRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.example.data.model.FetchDiagnosticSanitizer
import com.example.data.model.FetchDiagnosticsConfig
import com.example.data.model.PageStatus
import com.example.data.model.WaveCompletionReason
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "HalamanViewModel"

sealed interface ScreenRoute {
    data object Home : ScreenRoute
    data object Explorer : ScreenRoute
    data object BrowseCatalog : ScreenRoute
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
    val error: String? = null,
    val nextChapterPreloaded: Boolean = false,
    val preloadedNextImageUrls: List<String> = emptyList(),
    val accessStatus: com.example.data.model.ChapterAccessStatus = com.example.data.model.ChapterAccessStatus.OK,
    val accessMessage: String = "",
    val detectedCoinPrice: Int = 0,
    val detectedUnlockAtMillis: Long = 0L,
    val chapterSwitchToken: Long = 0L,
    val shouldResumeScroll: Boolean = false
)

data class DetailChapterStatusState(
    val fetchState: SourceFetchState = SourceFetchState.SUCCESS,
    val failureCategory: FetchFailureCategory = FetchFailureCategory.NONE,
    val needsWebViewFallback: Boolean = false,
    val errorMessage: String = "",
    val isPartialWarning: Boolean = false,
    val isStaleCacheFallback: Boolean = false
)

data class HalamanUiState(
    val profile: UserProfile? = null,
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
    val dataErrorMessage: String? = null,
    val isGuest: Boolean = false,
    val bulkGetSummary: BulkGetSummary? = null,
    val pendingDuplicates: List<DuplicateGroup> = emptyList(),
    val showDuplicateReview: Boolean = false,
    val detailChaptersLoading: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val isCheckingUpdate: Boolean = false,
    val updateStatusMessage: String? = null,
    val lastUpdateCheckMillis: Long = 0L,
    val isSearchingGlobal: Boolean = false,
    val smartSearchQuery: String = "",
    val smartSearchHasSearched: Boolean = false,
    val smartSearchResults: List<SmartSearchGroup> = emptyList(),
    val smartSearchVariants: List<String> = emptyList(),
    val smartSearchSourceStatuses: List<SmartSearchSourceStatus> = emptyList(),
    val savingSmartCandidateId: String? = null,
    val batchDownload: BatchDownloadState = BatchDownloadState(),
    val pendingFetch: PendingFetchRequest? = null,
    val waveFetchProgress: WaveFetchProgress? = null
)

class HalamanViewModel(
    private val uid: String,
    private val repository: HalamanRepository,
    private val prefsRepository: ReaderPreferencesRepository,
    private val isGuest: Boolean = false
) : ViewModel() {

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _searchQuery = MutableStateFlow("")
    private val _selectedSources = MutableStateFlow<Set<String>>(emptySet())
    private val _selectedGenres = MutableStateFlow<Set<String>>(emptySet())
    private val _isSyncing = MutableStateFlow(false)
    private val syncSessionReserved = AtomicBoolean(false)
    private val syncSessionIdGen = AtomicLong(0L)

    private data class ActiveFetchSessionSnapshot(
        val sessionId: Long,
        val activeSource: ManhwaSource,
        val targetGenre: String,
        val sourceConfigFingerprint: String,
        val preferredLang: String,
        val existingLibrary: List<ManhwaItem>,
        val sourcesSnapshot: List<ManhwaSource>
    )
    private val _isNormalizing = MutableStateFlow(false)
    private val _isRecommending = MutableStateFlow(false)
    private val _aiError = MutableStateFlow<String?>(null)
    private val _syncReport = MutableStateFlow<String?>(null)
    private val _dataError = MutableStateFlow<String?>(null)
    private val _bulkGetSummary = MutableStateFlow<BulkGetSummary?>(null)
    private val _lastSyncDiagnostics = MutableStateFlow<BulkGetSummary?>(null)
    val lastSyncDiagnostics: StateFlow<BulkGetSummary?> = _lastSyncDiagnostics.asStateFlow()
    private val _liveProbeResult = MutableStateFlow<SourceDiagnosticProbeResult?>(null)
    val liveProbeResult: StateFlow<SourceDiagnosticProbeResult?> = _liveProbeResult.asStateFlow()
    private var liveProbeJob: Job? = null
    private val _pendingDuplicates = MutableStateFlow<List<DuplicateGroup>>(emptyList())
    private val _showDuplicateReview = MutableStateFlow(false)
    private val _detailChaptersLoading = MutableStateFlow(false)
    private val updateChecker = GitHubUpdateChecker()
    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    private val _isCheckingUpdate = MutableStateFlow(false)
    private val _updateStatusMessage = MutableStateFlow<String?>(null)
    private val _lastUpdateCheckMillis = MutableStateFlow(0L)
    private var updatePollingJob: Job? = null
    private val _isSearchingGlobal = MutableStateFlow(false)
    private val _smartSearchQuery = MutableStateFlow("")
    private val _smartSearchHasSearched = MutableStateFlow(false)
    private val _smartSearchResults = MutableStateFlow<List<SmartSearchGroup>>(emptyList())
    private val _smartSearchVariants = MutableStateFlow<List<String>>(emptyList())
    private val _smartSearchSourceStatuses = MutableStateFlow<List<SmartSearchSourceStatus>>(emptyList())
    private val _savingSmartCandidateId = MutableStateFlow<String?>(null)
    private val searchGenerationId = AtomicLong(0L)
    private val activeSearchGenerationId = AtomicLong(0L)
    private var smartSearchJob: Job? = null
    private var metadataEnrichmentJob: Job? = null
    private val browseCoordinator = com.example.data.browse.CatalogBrowseCoordinator(
        registry = repository.createBrowseHandlerRegistry()
    )
    private val _browseSavingGroupKey = MutableStateFlow<String?>(null)
    val browseState: StateFlow<com.example.data.browse.CatalogBrowseUiState> =
        combine(browseCoordinator.state, _browseSavingGroupKey) { st, savingKey ->
            st.copy(savingGroupKey = savingKey)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, com.example.data.browse.CatalogBrowseUiState())
    private var browseJob: Job? = null
    private val _batchDownload = MutableStateFlow(BatchDownloadState())
    private val _pendingFetch = MutableStateFlow<PendingFetchRequest?>(null)
    private val _waveFetchProgress = MutableStateFlow<WaveFetchProgress?>(null)
    private var batchDownloadJob: Job? = null

    private val _detailChapters = MutableStateFlow<List<ChapterSummary>>(emptyList())
    val detailChapters: StateFlow<List<ChapterSummary>> = _detailChapters.asStateFlow()

    private val _detailChaptersCachedAt = MutableStateFlow(0L)
    val detailChaptersCachedAt: StateFlow<Long> = _detailChaptersCachedAt.asStateFlow()

    private val _detailChapterStatus = MutableStateFlow(DetailChapterStatusState())
    val detailChapterStatus: StateFlow<DetailChapterStatusState> = _detailChapterStatus.asStateFlow()

    private val _detailResume = MutableStateFlow<LocalResumeEntity?>(null)
    val detailResume: StateFlow<LocalResumeEntity?> = _detailResume.asStateFlow()

    private val _detailSynopsisLoading = MutableStateFlow(false)
    val detailSynopsisLoading: StateFlow<Boolean> = _detailSynopsisLoading.asStateFlow()

    private val _hydratedDetailSynopsis = MutableStateFlow("")
    val hydratedDetailSynopsis: StateFlow<String> = _hydratedDetailSynopsis.asStateFlow()

    private var detailLoadJob: Job? = null
    private var detailSynopsisJob: Job? = null
    private var detailCoverJob: Job? = null
    private val detailGenerationId = AtomicLong(0L)
    private val _coverRecoveryStates = MutableStateFlow<Map<String, CoverRecoveryStatusEntry>>(emptyMap())
    val coverRecoveryStates: StateFlow<Map<String, CoverRecoveryStatusEntry>> = _coverRecoveryStates.asStateFlow()
    private val coverRecoverySemaphore = Semaphore(2)
    private val activeCoverRecoveryKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private var activeDetailManhwaId: String = ""
    private var lastFetchTargetGenre: String = ""

    private val _readerState = MutableStateFlow(ReaderSessionState())
    val readerState: StateFlow<ReaderSessionState> = _readerState.asStateFlow()

    private val preloadedChapterPages = LinkedHashMap<String, List<ChapterPage>>()
    private var preloadJob: Job? = null
    private var timerJob: Job? = null

    private val isEn: Boolean
        get() = !uiState.value.preferences.appLanguage.equals("id", ignoreCase = true)

    private fun userError(
        error: Throwable?,
        fallbackEn: String,
        fallbackId: String,
        langCode: String = uiState.value.preferences.appLanguage
    ): String? = localizedErrorMessage(
        error = error,
        langCode = langCode,
        fallbackEn = fallbackEn,
        fallbackId = fallbackId
    )

    private fun <T> FlowSafe(flow: kotlinx.coroutines.flow.Flow<T>, fallback: T): kotlinx.coroutines.flow.Flow<T> =
        flow.catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            val friendly = userError(
                error = fsErr ?: error,
                fallbackEn = if (isGuest) "Failed to load local data." else "Failed to load cloud data.",
                fallbackId = if (isGuest) "Gagal memuat data lokal." else "Gagal memuat data cloud."
            )
            Log.e(TAG, "Stream error: ${(fsErr ?: error).message}", error)
            if (friendly != null) _dataError.value = friendly
            emit(fallback)
        }

    private val profileFlow = FlowSafe(repository.observeProfile(uid), null)
    private val sourcesFlow = FlowSafe(repository.observeSources(uid), emptyList())
    private val libraryFlow = FlowSafe(repository.observeLibrary(uid), emptyList())
    private val progressFlow = FlowSafe(repository.observeProgress(uid), emptyList())
    private val bookmarksFlow = FlowSafe(repository.observeBookmarks(uid), emptyList())
    private val recsFlow = FlowSafe(repository.observeRecommendations(uid), emptyList())
    private val sessionsFlow = FlowSafe(repository.observeSessions(uid), emptyList())
    private val offlineFlow = repository.observeOfflineChapters()
    private val prefsFlow = prefsRepository.preferencesFlow.onEach { prefs ->
        HalamanRepository.lowPerformanceModeEnabled = prefs.lowPerformanceMode
    }

    private data class CoreCloudData(
        val profile: UserProfile?,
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

    private data class ExtraUiState(
        val dataError: String?,
        val bulkGetSummary: BulkGetSummary?,
        val pendingDuplicates: List<DuplicateGroup>,
        val showDuplicateReview: Boolean,
        val detailChaptersLoading: Boolean
    )

    private data class UpdateFlags(
        val availableUpdate: AppUpdateInfo?,
        val isChecking: Boolean,
        val statusMsg: String?,
        val lastCheckedMillis: Long
    )

    private data class SmartSearchState(
        val isSearching: Boolean,
        val query: String,
        val hasSearched: Boolean,
        val results: List<SmartSearchGroup>,
        val variants: List<String>,
        val sourceStatuses: List<SmartSearchSourceStatus>,
        val savingCandidateId: String?
    )

    private val updateFlagsFlow = combine(
        _availableUpdate,
        _isCheckingUpdate,
        _updateStatusMessage,
        _lastUpdateCheckMillis,
        ::UpdateFlags
    )

    private val smartSearchFlow = combine(
        combine(_isSearchingGlobal, _smartSearchQuery, _smartSearchHasSearched, ::Triple),
        combine(_smartSearchResults, _smartSearchVariants, _smartSearchSourceStatuses, ::Triple),
        _savingSmartCandidateId
    ) { left, right, savingId ->
        SmartSearchState(
            isSearching = left.first,
            query = left.second,
            hasSearched = left.third,
            results = right.first,
            variants = right.second,
            sourceStatuses = right.third,
            savingCandidateId = savingId
        )
    }

    private val baseUiState: StateFlow<HalamanUiState> = combine(
        combine(profileFlow, sourcesFlow, libraryFlow, progressFlow, ::CoreCloudData),
        combine(bookmarksFlow, recsFlow, sessionsFlow, offlineFlow, prefsFlow, ::SecondaryCloudData),
        combine(_searchQuery, _selectedSources, _selectedGenres, ::Triple),
        combine(_isSyncing, _isNormalizing, _isRecommending, _aiError, _syncReport, ::OperationFlags),
        combine(_dataError, _bulkGetSummary, _pendingDuplicates, _showDuplicateReview, _detailChaptersLoading, ::ExtraUiState)
    ) { core, secondary, filters, ops, extra ->
        val curated = curatedBuiltInSources(core.sources)
        val activeId = resolveSingleActiveFetchSource(curated, secondary.preferences.activeFetchSourceId)?.id
            ?: DEFAULT_ACTIVE_FETCH_SOURCE_ID
        val syncedSources = curated.map { src -> src.copy(enabled = src.id == activeId) }
        HalamanUiState(
            profile = core.profile,
            sources = syncedSources,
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
            dataErrorMessage = extra.dataError,
            isGuest = isGuest,
            bulkGetSummary = extra.bulkGetSummary,
            pendingDuplicates = extra.pendingDuplicates,
            showDuplicateReview = extra.showDuplicateReview,
            detailChaptersLoading = extra.detailChaptersLoading
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = HalamanUiState(isGuest = isGuest)
    )

    private val fetchMetaFlow = combine(_pendingFetch, _waveFetchProgress, ::Pair)

    val uiState: StateFlow<HalamanUiState> = combine(
        baseUiState,
        updateFlagsFlow,
        smartSearchFlow,
        _batchDownload,
        fetchMetaFlow
    ) { base, upd, smart, batch, fetchMeta ->
        base.copy(
            availableUpdate = upd.availableUpdate,
            isCheckingUpdate = upd.isChecking,
            updateStatusMessage = upd.statusMsg,
            lastUpdateCheckMillis = upd.lastCheckedMillis,
            isSearchingGlobal = smart.isSearching,
            smartSearchQuery = smart.query,
            smartSearchHasSearched = smart.hasSearched,
            smartSearchResults = smart.results,
            smartSearchVariants = smart.variants,
            smartSearchSourceStatuses = smart.sourceStatuses,
            savingSmartCandidateId = smart.savingCandidateId,
            batchDownload = batch,
            pendingFetch = fetchMeta.first,
            waveFetchProgress = fetchMeta.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = HalamanUiState(isGuest = isGuest)
    )

    init {
        viewModelScope.launch {
            val res = repository.ensureUserInitialized()
            if (res.isFailure) {
                val err = res.exceptionOrNull()
                Log.w(TAG, "ensureUserInitialized failed: ${err?.message}")
                _dataError.value = userError(
                    error = err,
                    fallbackEn = "Failed to initialize account.",
                    fallbackId = "Gagal menyiapkan akun."
                )
            } else {
                val currentSources = repository.observeSources(uid).first()
                repository.ensureDefaultSourcesPresent(currentSources)
                val curated = curatedBuiltInSources(repository.observeSources(uid).first())
                val freshPrefs = suspendRunCatching { prefsRepository.preferencesFlow.first() }.getOrNull()
                if (freshPrefs != null) {
                    val onlyEnabled = curated.filter { it.enabled }
                    val targetActiveId = if (
                        freshPrefs.activeFetchSourceId == DEFAULT_ACTIVE_FETCH_SOURCE_ID &&
                        onlyEnabled.size == 1 &&
                        onlyEnabled.first().id != DEFAULT_ACTIVE_FETCH_SOURCE_ID
                    ) {
                        val adoptedId = onlyEnabled.first().id
                        prefsRepository.setActiveFetchSourceId(adoptedId)
                        adoptedId
                    } else {
                        resolveSingleActiveFetchSource(curated, freshPrefs.activeFetchSourceId)?.id
                            ?: DEFAULT_ACTIVE_FETCH_SOURCE_ID
                    }
                    val needsAlign = curated.any { it.enabled != (it.id == targetActiveId) }
                    if (needsAlign) {
                        repository.setSingleActiveEnabledSource(targetActiveId, curated)
                    }
                }
            }
        }
        if (BuildConfig.GITHUB_RELEASES_REPO.isNotBlank()) {
            checkForAppUpdate(silentIfCurrent = true)
        }
    }

    fun cancelSmartSearch(clearResults: Boolean = false) {
        val cancelledGeneration = activeSearchGenerationId.getAndSet(0L)
        searchGenerationId.incrementAndGet()
        val prevSearch = smartSearchJob
        smartSearchJob = null
        prevSearch?.cancel()
        val prevEnrich = metadataEnrichmentJob
        metadataEnrichmentJob = null
        prevEnrich?.cancel()
        if (cancelledGeneration > 0L) {
            val detached = repository.detachSmartSearchCalls(cancelledGeneration)
            if (detached.isNotEmpty()) {
                viewModelScope.launch(Dispatchers.IO) {
                    detached.forEach { call -> runCatching { call.cancel() } }
                }
            }
        }
        _isSearchingGlobal.value = false
        if (clearResults) {
            _smartSearchHasSearched.value = false
            _smartSearchResults.value = emptyList()
            _smartSearchVariants.value = emptyList()
            _smartSearchSourceStatuses.value = emptyList()
        }
    }

    // --- Filters ---
    fun setSearchQuery(q: String) {
        _searchQuery.value = q
        if (q.trim() != _smartSearchQuery.value.trim()) {
            cancelSmartSearch(clearResults = true)
        }
    }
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
        cancelSmartSearch(clearResults = true)
        _searchQuery.value = ""
        _selectedSources.value = emptySet()
        _selectedGenres.value = emptySet()
        _smartSearchQuery.value = ""
    }
    fun removeRecentSearch(query: String) {
        viewModelScope.launch { prefsRepository.removeRecentSearch(query) }
    }
    fun clearRecentSearches() {
        viewModelScope.launch { prefsRepository.clearRecentSearches() }
    }
    fun clearAiError() { _aiError.value = null }
    fun clearSyncReport() { _syncReport.value = null }
    fun clearDataError() { _dataError.value = null }
    fun dismissBulkGetPopup(openDuplicatesIfPending: Boolean = true) {
        _bulkGetSummary.value = null
        if (openDuplicatesIfPending && _pendingDuplicates.value.isNotEmpty()) {
            _showDuplicateReview.value = true
        }
    }
    fun openDuplicateReview() {
        _bulkGetSummary.value = null
        _showDuplicateReview.value = true
    }
    fun dismissDuplicateReview(markRejected: Boolean = false) {
        val currentGroups = _pendingDuplicates.value
        _showDuplicateReview.value = false
        if (currentGroups.isNotEmpty()) {
            viewModelScope.launch {
                repository.markDuplicateCandidatesResolution(
                    selectedByGroup = emptyMap(),
                    allGroups = currentGroups,
                    markRejectedOnDismiss = markRejected,
                    targetGenre = lastFetchTargetGenre
                )
            }
            if (markRejected) {
                _pendingDuplicates.value = emptyList()
            }
        }
    }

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
    fun setContinuousReading(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setContinuousReading(enabled) }
    }
    fun setAutoScrollSpeed(pxPerSec: Int) {
        viewModelScope.launch { prefsRepository.setAutoScrollSpeed(pxPerSec) }
    }
    fun setProgressLinePosition(position: ProgressLinePosition) {
        viewModelScope.launch { prefsRepository.setProgressLinePosition(position) }
    }
    fun setReadingMode(mode: ReaderReadingMode) {
        viewModelScope.launch { prefsRepository.setReadingMode(mode) }
    }
    fun setLowPerformanceMode(enabled: Boolean) {
        HalamanRepository.lowPerformanceModeEnabled = enabled
        viewModelScope.launch { prefsRepository.setLowPerformanceMode(enabled) }
    }
    fun setReducedMotionMode(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setReducedMotionMode(enabled) }
    }
    fun resetReaderSettings() {
        viewModelScope.launch { prefsRepository.resetReaderSettings() }
    }

    suspend fun exportLocalBackupJson(): Result<String> {
        val current = uiState.value
        return repository.exportLocalBackupJson(
            preferences = current.preferences,
            currentLibrary = current.library,
            currentProgress = current.progressList,
            currentBookmarks = current.bookmarks
        )
    }

    fun importLocalBackupJson(rawJson: String) {
        viewModelScope.launch {
            repository.importLocalBackupJson(rawJson) { restoredPrefs ->
                prefsRepository.applyBackupPreferences(restoredPrefs)
            }.onSuccess { summary ->
                val isEn = uiState.value.preferences.appLanguage == "en"
                val msg = if (isEn) {
                    "Backup restored: ${summary.libraryCount} titles, ${summary.progressCount} progress, ${summary.bookmarkCount} bookmarks."
                } else {
                    "Backup dipulihkan: ${summary.libraryCount} judul, ${summary.progressCount} progres, ${summary.bookmarkCount} bookmark."
                }
                _messages.tryEmit(msg)
            }.onFailure { err ->
                Log.w(TAG, "Backup import failed: ${err.message}")
                userError(
                    error = err,
                    fallbackEn = "Failed to import backup file.",
                    fallbackId = "Gagal mengimpor file cadangan."
                )?.let { _messages.tryEmit(it) }
            }
        }
    }

    fun syncCloudDataNow() {
        viewModelScope.launch {
            repository.syncLocalProgressToCloud()
                .onSuccess { count ->
                    val isEn = uiState.value.preferences.appLanguage == "en"
                    _messages.tryEmit(
                        if (isEn) "Cloud sync complete ($count reading progress synced)."
                        else "Sinkronisasi cloud berhasil ($count progres baca diselaraskan)."
                    )
                }
                .onFailure { err ->
                    Log.w(TAG, "Cloud sync failed: ${err.message}")
                    userError(
                        error = err,
                        fallbackEn = "Cloud sync failed.",
                        fallbackId = "Sinkronisasi cloud gagal."
                    )?.let { _messages.tryEmit(it) }
                }
        }
    }

    fun notifyBackupMessage(message: String) {
        _messages.tryEmit(message)
    }
    fun toggleAppLanguage() {
        val current = uiState.value.preferences.appLanguage
        val next = if (current == "en") "id" else "en"
        viewModelScope.launch {
            prefsRepository.setAppLanguage(next)
            _messages.tryEmit(
                if (next == "id") "Bahasa aplikasi diubah ke Bahasa Indonesia."
                else "App language switched to English."
            )
        }
    }
    fun setChapterPageSize(size: Int) {
        viewModelScope.launch { prefsRepository.setChapterPageSize(size) }
    }
    fun dismissUpdateNotice() {
        _availableUpdate.value = null
    }

    /**
     * Runs an immediate silent check if returning to foreground after a brief debounce,
     * then keeps polling every 30 minutes while the app stays active.
     */
    fun startRealtimeUpdateChecks() {
        stopRealtimeUpdateChecks()
        val repo = BuildConfig.GITHUB_RELEASES_REPO.trim()
        if (repo.isBlank()) return
        updatePollingJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            val last = _lastUpdateCheckMillis.value
            if (last == 0L || now - last >= 60_000L) {
                checkForAppUpdate(silentIfCurrent = true)
            }
            while (true) {
                delay(30L * 60L * 1000L)
                checkForAppUpdate(silentIfCurrent = true)
            }
        }
    }

    fun stopRealtimeUpdateChecks() {
        updatePollingJob?.cancel()
        updatePollingJob = null
    }

    fun checkForAppUpdate(silentIfCurrent: Boolean = false, overrideRepo: String? = null) {
        val targetRepo = (overrideRepo ?: BuildConfig.GITHUB_RELEASES_REPO).trim()
        if (targetRepo.isBlank()) {
            if (!silentIfCurrent) {
                _updateStatusMessage.value = if (isEn) {
                    "Using the version installed on this device."
                } else {
                    "Menggunakan versi terpasang di perangkat."
                }
            }
            return
        }
        if (_isCheckingUpdate.value) return
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            if (!silentIfCurrent) {
                _updateStatusMessage.value = if (isEn) "Checking for app updates..." else "Memeriksa pembaruan aplikasi..."
            }
            val result = updateChecker.checkLatestRelease(targetRepo, BuildConfig.VERSION_NAME)
            _lastUpdateCheckMillis.value = System.currentTimeMillis()
            result.onSuccess { info ->
                if (info.isUpdateAvailable) {
                    _availableUpdate.value = info
                    _updateStatusMessage.value = if (isEn) {
                        "Update available: ${info.latestTag} (current v${info.currentVersion})."
                    } else {
                        "Pembaruan tersedia: ${info.latestTag} (versi saat ini v${info.currentVersion})."
                    }
                    _messages.tryEmit(
                        if (isEn) "New version ${info.latestTag} is now available!"
                        else "Versi baru ${info.latestTag} sudah tersedia!"
                    )
                } else {
                    _availableUpdate.value = null
                    val msg = if (isEn) {
                        "Already on the latest version (v${info.currentVersion})."
                    } else {
                        "Sudah memakai versi terbaru (v${info.currentVersion})."
                    }
                    _updateStatusMessage.value = msg
                    if (!silentIfCurrent) _messages.tryEmit(msg)
                }
            }.onFailure { err ->
                Log.w(TAG, "Update check failed: ${err.message}")
                val msg = userError(
                    error = err,
                    fallbackEn = "Failed to check for updates.",
                    fallbackId = "Gagal memeriksa pembaruan."
                )
                if (!silentIfCurrent && msg != null) {
                    _updateStatusMessage.value = msg
                    _messages.tryEmit(msg)
                }
            }
            _isCheckingUpdate.value = false
        }
    }
    fun restoreDefaultSources() {
        viewModelScope.launch {
            repository.ensureDefaultSourcesPresent(uiState.value.sources)
            _messages.tryEmit(if (isEn) "Source list updated." else "Daftar sumber berhasil diperbarui.")
        }
    }

    // --- Sources CRUD ---
    fun saveSource(existingId: String?, name: String, baseUrl: String, adapter: AdapterType, enabled: Boolean) {
        viewModelScope.launch {
            val res = repository.upsertSource(existingId, name, baseUrl, adapter, enabled)
            res.onSuccess {
                _messages.tryEmit(
                    if (existingId == null) {
                        if (isEn) "Source added." else "Sumber ditambahkan."
                    } else {
                        if (isEn) "Source updated." else "Sumber diperbarui."
                    }
                )
            }.onFailure { err ->
                Log.w(TAG, "Save source failed: ${err.message}")
                userError(err, "Failed to save source.", "Gagal menyimpan sumber.")?.let { _messages.tryEmit(it) }
            }
        }
    }

    fun toggleSourceEnabled(source: ManhwaSource, enabled: Boolean) {
        if (enabled) {
            setActiveFetchSource(source.id)
            return
        }
        val state = uiState.value
        val activeId = resolveSingleActiveSource(
            curatedBuiltInSources(state.sources),
            state.preferences.activeFetchSourceId
        )?.id
        if (source.id == activeId) {
            val isEn = state.preferences.appLanguage == "en"
            _messages.tryEmit(
                if (isEn) {
                    "Batch fetch requires 1 active site (${source.name}). Turn on another site to switch."
                } else {
                    "Batch fetch butuh tepat 1 situs aktif (${source.name}). Nyalakan situs lain untuk berpindah."
                }
            )
        }
    }

    fun deleteSource(sourceId: String) {
        viewModelScope.launch {
            repository.deleteSource(sourceId)
                .onSuccess { _messages.tryEmit(if (isEn) "Source deleted." else "Sumber dihapus.") }
                .onFailure { err ->
                    Log.w(TAG, "Delete source failed: ${err.message}")
                    userError(err, "Failed to delete source.", "Gagal menghapus sumber.")?.let { _messages.tryEmit(it) }
                }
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
                _messages.tryEmit(
                    if (existingId == null) {
                        if (isEn) "Manhwa added." else "Manhwa berhasil ditambahkan."
                    } else {
                        if (isEn) "Manhwa updated." else "Manhwa diperbarui."
                    }
                )
            }.onFailure { err ->
                Log.w(TAG, "Save manhwa failed: ${err.message}")
                userError(err, "Failed to save manhwa.", "Gagal menyimpan manhwa.")?.let { _messages.tryEmit(it) }
            }
        }
    }

    fun deleteManhwa(manhwaId: String) {
        viewModelScope.launch {
            repository.deleteManhwa(manhwaId)
                .onSuccess { _messages.tryEmit(if (isEn) "Manhwa removed from catalog." else "Manhwa dihapus dari katalog.") }
                .onFailure { err ->
                    Log.w(TAG, "Delete manhwa failed: ${err.message}")
                    userError(err, "Failed to delete manhwa.", "Gagal menghapus manhwa.")?.let { _messages.tryEmit(it) }
                }
        }
    }

    fun deleteAllReadings() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            repository.clearAllReadings()
                .onSuccess {
                    preloadedChapterPages.clear()
                    _pendingDuplicates.value = emptyList()
                    _showDuplicateReview.value = false
                    _pendingFetch.value = null
                    _smartSearchHasSearched.value = false
                    _smartSearchResults.value = emptyList()
                    _smartSearchVariants.value = emptyList()
                    prefsRepository.clearFetchPageCursors()
                    repository.clearAllPendingCheckpoints()
                    _messages.tryEmit(if (isEn) "All readings deleted." else "Semua bacaan berhasil dihapus.")
                }
                .onFailure { err ->
                    Log.w(TAG, "Delete all readings failed: ${err.message}")
                    userError(err, "Failed to delete all readings.", "Gagal menghapus semua bacaan.")?.let { _messages.tryEmit(it) }
                }
        }
    }

    fun toggleFavorite(item: ManhwaItem) {
        viewModelScope.launch {
            repository.toggleFavorite(item)
                .onSuccess {
                    _messages.tryEmit(
                        if (!item.favorite) {
                            if (isEn) "Saved to Favorites" else "Disimpan ke Favorit"
                        } else {
                            if (isEn) "Removed from Favorites" else "Dihapus dari Favorit"
                        }
                    )
                }
                .onFailure { err ->
                    Log.w(TAG, "Toggle favorite failed: ${err.message}")
                    userError(err, "Failed to update favorite.", "Gagal memperbarui favorit.")?.let { _messages.tryEmit(it) }
                }
        }
    }

    fun updateReadingStatus(item: ManhwaItem, newStatus: ReadingShelfStatus) {
        val next = if (item.readingShelfStatus() == newStatus) ReadingShelfStatus.NONE else newStatus
        viewModelScope.launch {
            repository.updateReadingStatus(item, next)
                .onSuccess {
                    val msg = if (next == ReadingShelfStatus.NONE) {
                        if (isEn) "Reading shelf status cleared." else "Status rak baca dihapus."
                    } else {
                        val label = next.displayLabel(isEn = isEn)
                        if (isEn) "Moved to shelf: $label" else "Masuk ke rak: $label"
                    }
                    _messages.tryEmit(msg)
                }
                .onFailure { err ->
                    Log.w(TAG, "Update status failed: ${err.message}")
                    userError(err, "Failed to update reading status.", "Gagal memperbarui status baca.")?.let { _messages.tryEmit(it) }
                }
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        viewModelScope.launch {
            repository.deleteBookmark(bookmarkId)
                .onSuccess { _messages.tryEmit(if (isEn) "Bookmark deleted." else "Bookmark dihapus.") }
                .onFailure { err ->
                    Log.w(TAG, "Delete bookmark failed: ${err.message}")
                    userError(err, "Failed to delete bookmark.", "Gagal menghapus bookmark.")?.let { _messages.tryEmit(it) }
                }
        }
    }

    private fun resolveSingleActiveSource(
        normalizedAll: List<ManhwaSource>,
        preferredSourceId: String?
    ): ManhwaSource? = resolveSingleActiveFetchSource(normalizedAll, preferredSourceId)

    fun setActiveFetchSource(sourceId: String) {
        viewModelScope.launch {
            val normalizedAll = curatedBuiltInSources(uiState.value.sources)
            val chosen = resolveSingleActiveSource(normalizedAll, sourceId) ?: return@launch
            prefsRepository.setActiveFetchSourceId(chosen.id)
            repository.setSingleActiveEnabledSource(chosen.id, normalizedAll)
                .onFailure { err ->
                    Log.w(TAG, "Save active source failed: ${err.message}")
                    userError(err, "Failed to save source status.", "Gagal menyimpan status sumber.")?.let { _messages.tryEmit(it) }
                }
            _pendingFetch.value?.let { req ->
                requestFetchConfirmation(
                    selectedSourceIds = setOf(chosen.id),
                    targetGenre = req.targetGenre
                )
            }
            val freshPrefs = suspendRunCatching { prefsRepository.preferencesFlow.first() }
                .getOrDefault(uiState.value.preferences)
            val isEn = freshPrefs.appLanguage == "en"
            val shortName = chosen.name.removeSuffix(" API")
            _messages.tryEmit(
                if (isEn) {
                    "Active source: $shortName."
                } else {
                    "Sumber aktif: $shortName."
                }
            )
        }
    }

    // --- Direct Confirmation Popup + Single-Source Adaptive Wave Sync + Scoped Reset ---
    fun requestFetchConfirmation(
        selectedSourceIds: Set<String>? = null,
        targetGenre: String = ""
    ) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            val freshPrefs = suspendRunCatching { prefsRepository.preferencesFlow.first() }
                .getOrDefault(uiState.value.preferences)
            val normalizedAll = curatedBuiltInSources(uiState.value.sources)
            val activeSource = if (!selectedSourceIds.isNullOrEmpty() && selectedSourceIds.size > 1) {
                resolveSingleActiveSource(normalizedAll, freshPrefs.activeFetchSourceId)
            } else {
                resolveSingleActiveSource(
                    normalizedAll,
                    selectedSourceIds?.firstOrNull() ?: freshPrefs.activeFetchSourceId
                )
            }
            val targets = when {
                !selectedSourceIds.isNullOrEmpty() -> normalizedAll.filter { it.id in selectedSourceIds }
                activeSource != null -> listOf(activeSource)
                else -> emptyList()
            }
            val resolvedActiveId = targets.singleOrNull()?.id
                ?: activeSource?.id
                ?: DEFAULT_ACTIVE_FETCH_SOURCE_ID
            val genreNorm = CursorPairKey.normalizeGenre(targetGenre)
            val perSourceStatuses = targets.map { src ->
                val pairKey = CursorPairKey.encode(src.id, targetGenre)
                val storedWave = freshPrefs.sourceWaveStatuses[pairKey]
                val rawCursor = freshPrefs.fetchCursorsV1[pairKey]
                val invalidReason = freshPrefs.invalidFetchCursors[pairKey]
                val decoded = FetchCursor.deserialize(rawCursor, src)
                when {
                    invalidReason != null || decoded is CursorDecodeResult.Invalid -> SourceWaveStatus(
                        sourceId = src.id,
                        sourceName = src.name,
                        genre = genreNorm,
                        cursor = null,
                        cursorInvalidReason = invalidReason
                            ?: (decoded as? CursorDecodeResult.Invalid)?.reason
                            ?: if (isEn) "Cursor could not be read" else "Cursor tidak dapat dibaca",
                        storageState = SourceCursorStorageState.CURSOR_INVALID
                    )
                    pairKey in freshPrefs.exhaustedFetchCursors -> SourceWaveStatus(
                        sourceId = src.id,
                        sourceName = src.name,
                        genre = genreNorm,
                        cursor = (decoded as? CursorDecodeResult.Valid)?.cursor,
                        storageState = SourceCursorStorageState.EXHAUSTED
                    )
                    storedWave != null -> storedWave.copy(
                        sourceName = src.name,
                        cursor = (decoded as? CursorDecodeResult.Valid)?.cursor ?: storedWave.cursor
                    )
                    else -> SourceWaveStatus(
                        sourceId = src.id,
                        sourceName = src.name,
                        genre = genreNorm,
                        cursor = (decoded as? CursorDecodeResult.Valid)?.cursor,
                        storageState = SourceCursorStorageState.READY
                    )
                }
            }
            val activeCount = perSourceStatuses.count {
                it.storageState == SourceCursorStorageState.READY ||
                    it.storageState == SourceCursorStorageState.TRANSIENT_FAILURE
            }
            val exhaustedCount = perSourceStatuses.count {
                it.storageState == SourceCursorStorageState.EXHAUSTED
            }
            val invalidCount = perSourceStatuses.count {
                it.storageState == SourceCursorStorageState.CURSOR_INVALID
            }
            val targetIds = targets.map { it.id }.toSet()
            val skippedOldOrPendingHint = freshPrefs.candidateStates.values.count {
                it.sourceId in targetIds &&
                    (genreNorm == CursorPairKey.ALL_GENRES_KEY || it.genreKey == genreNorm) &&
                    (it.state == CandidateProcessingState.ACCEPTED ||
                        it.state == CandidateProcessingState.PENDING_REVIEW ||
                        it.state == CandidateProcessingState.REJECTED)
            }
            val isEnNow = !freshPrefs.appLanguage.equals("id", ignoreCase = true)
            val summaryName = when (targets.size) {
                0 -> "Luacomic"
                1 -> targets.first().name
                2 -> "${targets[0].name} & ${targets[1].name}"
                else -> if (isEnNow) {
                    "${targets.size} sites (${targets.take(2).joinToString(", ") { it.name }}, etc.)"
                } else {
                    "${targets.size} situs (${targets.take(2).joinToString(", ") { it.name }}, dll.)"
                }
            }
            val startPages = targets.map { src ->
                resolveSourceResumePageNumber(src, freshPrefs, targetGenre)
            }
            val minPage = startPages.minOrNull() ?: 1
            val maxPage = startPages.maxOrNull() ?: 1
            val pagePrefix = if (isEnNow) "Pg." else "Hal."
            val wavePageLabel = if (minPage == maxPage) "$pagePrefix $minPage" else "$pagePrefix $minPage–$maxPage"
            _pendingFetch.value = PendingFetchRequest(
                sourcesSummary = summaryName,
                sourceCount = targets.size.coerceAtLeast(1),
                estimatedMaxItems = DEFAULT_WAVE_CAPACITY,
                wavePageLabel = wavePageLabel,
                targetGenre = targetGenre,
                selectedSourceIds = targets.map { it.id }.toSet().takeIf { it.isNotEmpty() },
                sourceStatuses = perSourceStatuses,
                activeSourcesCount = activeCount,
                exhaustedSourcesCount = exhaustedCount,
                invalidCursorSourcesCount = invalidCount,
                skippedOldOrPendingHint = skippedOldOrPendingHint,
                activeSourceId = resolvedActiveId,
                availableSources = normalizedAll
            )
        }
    }

    fun resetSourcePagination(
        sourceId: String,
        targetGenre: String = "",
        resetRejectedCandidates: Boolean = false
    ) {
        viewModelScope.launch {
            prefsRepository.resetPaginationForPair(
                sourceId = sourceId,
                targetGenre = targetGenre,
                resetRejectedCandidates = resetRejectedCandidates
            )
            repository.deletePendingCheckpoint(
                sourceId = sourceId,
                targetGenre = targetGenre,
                resetRejectedCandidates = resetRejectedCandidates
            )
            // Refresh pending confirmation dialog immediately if open
            _pendingFetch.value?.let { req ->
                if (req.targetGenre.equals(targetGenre, ignoreCase = true) || targetGenre.isBlank()) {
                    requestFetchConfirmation(
                        selectedSourceIds = req.selectedSourceIds,
                        targetGenre = req.targetGenre
                    )
                }
            }
            val sourceName = (uiState.value.sources.firstOrNull { it.id == sourceId }?.name ?: sourceId).removeSuffix(" API")
            _messages.tryEmit(
                if (isEn) "$sourceName list is ready to start from page 1."
                else "Daftar $sourceName siap dimulai dari awal."
            )
        }
    }

    fun resetAllPagination() {
        viewModelScope.launch {
            prefsRepository.clearFetchPageCursors()
            repository.clearAllPendingCheckpoints()
            _pendingFetch.value?.let { req ->
                requestFetchConfirmation(
                    selectedSourceIds = req.selectedSourceIds,
                    targetGenre = req.targetGenre
                )
            }
            _messages.tryEmit(
                if (isEn) "All source lists are ready to start from page 1."
                else "Semua daftar sumber siap dimulai dari awal."
            )
        }
    }

    fun dismissFetchConfirmation() {
        _pendingFetch.value = null
    }

    fun confirmPendingFetch() {
        val req = _pendingFetch.value ?: return
        val started = startSyncAllSourcesInternal(
            query = "",
            selectedSourceIds = req.selectedSourceIds,
            targetGenre = req.targetGenre
        )
        if (started) {
            _pendingFetch.value = null
        }
    }

    fun syncAllSources(
        query: String = "",
        selectedSourceIds: Set<String>? = null,
        targetGenre: String = ""
    ) {
        startSyncAllSourcesInternal(
            query = query,
            selectedSourceIds = selectedSourceIds,
            targetGenre = targetGenre
        )
    }

    private fun startSyncAllSourcesInternal(
        query: String,
        selectedSourceIds: Set<String>?,
        targetGenre: String
    ): Boolean {
        if (selectedSourceIds != null && selectedSourceIds.size > 1) {
            _messages.tryEmit(if (isEn) "Select 1 active source first." else "Pilih 1 sumber aktif terlebih dahulu.")
            return false
        }
        // Reserve synchronously BEFORE launching so rapid double-taps cannot start two waves.
        if (!syncSessionReserved.compareAndSet(false, true)) return false

        val stateSnapshot = uiState.value
        val normalizedAll = curatedBuiltInSources(stateSnapshot.sources)
        val resolvedActiveSource = when {
            !selectedSourceIds.isNullOrEmpty() -> {
                val targetId = selectedSourceIds.first()
                normalizedAll.firstOrNull { it.id == targetId }
            }
            else -> resolveSingleActiveSource(normalizedAll, stateSnapshot.preferences.activeFetchSourceId)
        }
        if (resolvedActiveSource == null) {
            syncSessionReserved.set(false)
            _messages.tryEmit(
                if (isEn) "Active site not found. Choose 1 site from the menu."
                else "Situs aktif tidak ditemukan. Pilih 1 situs di menu."
            )
            return false
        }

        val sessionSnapshot = ActiveFetchSessionSnapshot(
            sessionId = syncSessionIdGen.incrementAndGet(),
            activeSource = resolvedActiveSource,
            targetGenre = targetGenre,
            sourceConfigFingerprint = ReaderPreferencesRepository.computeSourceConfigFingerprint(resolvedActiveSource),
            preferredLang = stateSnapshot.preferences.appLanguage,
            existingLibrary = stateSnapshot.library,
            sourcesSnapshot = stateSnapshot.sources
        )

        lastFetchTargetGenre = sessionSnapshot.targetGenre
        _isSyncing.value = true
        _waveFetchProgress.value = null
        _syncReport.value = null

        viewModelScope.launch {
            try {
                repository.ensureDefaultSourcesPresent(sessionSnapshot.sourcesSnapshot)
                val freshPrefs = suspendRunCatching { prefsRepository.preferencesFlow.first() }
                    .getOrDefault(stateSnapshot.preferences)
                val srcId = sessionSnapshot.activeSource.id
                if (query.isBlank()) {
                    val pairKey = CursorPairKey.encode(srcId, sessionSnapshot.targetGenre)
                    val storedState = freshPrefs.sourceWaveStatuses[pairKey]?.storageState
                    val needsReset = pairKey in freshPrefs.exhaustedFetchCursors ||
                        freshPrefs.invalidFetchCursors.containsKey(pairKey) ||
                        storedState == SourceCursorStorageState.PAGINATION_LOOP ||
                        storedState == SourceCursorStorageState.CURSOR_INVALID
                    if (needsReset) {
                        requestFetchConfirmation(
                            selectedSourceIds = setOf(srcId),
                            targetGenre = sessionSnapshot.targetGenre
                        )
                        return@launch
                    }
                }
                val (summary, duplicates) = repository.syncSourcesAndMerge(
                    sources = listOf(sessionSnapshot.activeSource),
                    existingLibrary = sessionSnapshot.existingLibrary,
                    query = query,
                    preferredLang = sessionSnapshot.preferredLang,
                    selectedSourceIds = setOf(srcId),
                    targetGenre = sessionSnapshot.targetGenre,
                    maxItemsPerSource = DEFAULT_WAVE_CAPACITY,
                    pageBySourceId = emptyMap(),
                    validateReadableChapters = false,
                    onProgress = { progress -> _waveFetchProgress.value = progress }
                )
                val scannedPages = if (summary.logicalPagesVisited > 0) {
                    summary.logicalPagesVisited
                } else {
                    _waveFetchProgress.value?.pagesScanned ?: 0
                }
                _pendingDuplicates.value = duplicates
                _bulkGetSummary.value = summary
                _lastSyncDiagnostics.value = summary
                _syncReport.value = null
                val msg = buildWaveSummaryMessage(
                    summary = summary,
                    scannedPages = scannedPages,
                    duplicateCount = duplicates.size,
                    targetGenre = sessionSnapshot.targetGenre,
                    isEn = !sessionSnapshot.preferredLang.equals("id", ignoreCase = true)
                )
                _messages.tryEmit(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(
                    if (isEn) "Failed to fetch new titles. Check your connection and try again."
                    else "Gagal mengambil bacaan baru. Periksa koneksi lalu coba lagi."
                )
            } finally {
                _waveFetchProgress.value = null
                _isSyncing.value = false
                syncSessionReserved.set(false)
            }
        }
        return true
    }

    private fun buildWaveSummaryMessage(
        summary: BulkGetSummary,
        scannedPages: Int,
        duplicateCount: Int,
        targetGenre: String,
        isEn: Boolean = true
    ): String {
        val primary = summary.sourceStatuses.firstOrNull()
        val sourceLabel = (primary?.sourceName ?: if (isEn) "active source" else "sumber aktif").removeSuffix(" API")
        if (summary.succeededSources == 0 && summary.newlyAddedCount == 0) {
            return when (summary.completionReason) {
                WaveCompletionReason.CURSOR_INVALID,
                WaveCompletionReason.LOOP_DETECTED ->
                    if (isEn) "$sourceLabel list needs to restart from page 1."
                    else "Daftar $sourceLabel perlu dimulai ulang dari awal."
                WaveCompletionReason.SOURCE_EXHAUSTED ->
                    if (isEn) "All titles from $sourceLabel have been fetched."
                    else "Semua judul dari $sourceLabel sudah selesai diambil."
                WaveCompletionReason.ATTEMPT_BUDGET_REACHED ->
                    if (isEn) "$sourceLabel is busy right now. Try again shortly."
                    else "$sourceLabel sedang sibuk. Coba lagi sebentar lagi."
                WaveCompletionReason.SCAN_LIMIT_REACHED ->
                    if (isEn) "No new matching titles on $sourceLabel yet. Try again later."
                    else "Belum ada judul baru yang cocok di $sourceLabel. Coba lagi nanti."
                WaveCompletionReason.UNSUPPORTED ->
                    if (isEn) "$sourceLabel is currently unavailable."
                    else "$sourceLabel sedang tidak tersedia saat ini."
                WaveCompletionReason.BLOCKED_OR_FAILED -> when (primary?.failureCategory) {
                    FetchFailureCategory.RATE_LIMITED_429 ->
                        if (isEn) "$sourceLabel is busy. Wait a moment and try again."
                        else "$sourceLabel sedang sibuk. Tunggu sebentar lalu coba lagi."
                    FetchFailureCategory.CLOUDFLARE_CHALLENGE,
                    FetchFailureCategory.ACCESS_DENIED_403 ->
                        if (isEn) "$sourceLabel requires browser verification first."
                        else "$sourceLabel memerlukan verifikasi di peramban terlebih dahulu."
                    FetchFailureCategory.TIMEOUT ->
                        if (isEn) "Connection to $sourceLabel timed out."
                        else "Koneksi ke $sourceLabel terlalu lama."
                    FetchFailureCategory.SERVER_ERROR_5XX,
                    FetchFailureCategory.ENDPOINT_NOT_FOUND_404 ->
                        if (isEn) "$sourceLabel is temporarily unreachable."
                        else "$sourceLabel sedang tidak dapat diakses sementara."
                    FetchFailureCategory.NETWORK_ERROR ->
                        if (isEn) "Could not connect to $sourceLabel. Check your internet."
                        else "Tidak dapat terhubung ke $sourceLabel. Periksa koneksi."
                    else ->
                        if (isEn) "Could not get new titles from $sourceLabel yet."
                        else "Belum bisa mengambil bacaan baru dari $sourceLabel."
                }
                WaveCompletionReason.QUOTA_REACHED ->
                    if (isEn) "No new titles saved from $sourceLabel yet."
                    else "Belum ada judul baru yang tersimpan dari $sourceLabel."
            }
        }
        val genrePrefix = targetGenre.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return if (summary.newlyAddedCount > 0) {
            if (isEn) {
                "Added ${summary.newlyAddedCount} new titles from $sourceLabel$genrePrefix."
            } else {
                "Berhasil menambahkan ${summary.newlyAddedCount} judul baru dari $sourceLabel$genrePrefix."
            }
        } else {
            if (isEn) {
                "All latest titles from $sourceLabel are already in your library."
            } else {
                "Semua judul terbaru dari $sourceLabel sudah ada di pustakamu."
            }
        }
    }

    /**
     * Reloads chapter metadata only for already-saved titles matching the chosen scope
     * (ALL, SOURCE, or GENRE). Never pulls random new titles into the catalog.
     */
    fun reloadSavedReadings(
        scopeMode: ReloadScopeMode,
        selectedSource: String = "",
        selectedGenre: String = ""
    ) {
        if (_isSyncing.value) return
        val targets = uiState.value.library.filter { item ->
            when (scopeMode) {
                ReloadScopeMode.ALL -> true
                ReloadScopeMode.SOURCE -> selectedSource.isNotBlank() &&
                    item.sourceNames.any { it.equals(selectedSource, ignoreCase = true) }
                ReloadScopeMode.GENRE -> selectedGenre.isNotBlank() && (
                    item.effectiveGenres().any { it.equals(selectedGenre, ignoreCase = true) } ||
                        item.rawTags.any { it.equals(selectedGenre, ignoreCase = true) }
                    )
            }
        }
        if (targets.isEmpty()) {
            _messages.tryEmit(
                if (isEn) "No matching saved titles to refresh." else "Belum ada bacaan tersimpan yang cocok untuk diperbarui."
            )
            return
        }
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val (updated, failed) = repository.reloadExistingReadings(
                    items = targets,
                    preferredLang = uiState.value.preferences.appLanguage
                )
                val suffix = if (failed > 0) {
                    if (isEn) " · $failed failed" else " · $failed gagal"
                } else ""
                _messages.tryEmit(
                    if (isEn) "Refresh complete: $updated updated$suffix"
                    else "Pembaruan selesai: $updated diperbarui$suffix"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "reloadSavedReadings failed: ${e.message}")
                userError(
                    error = e,
                    fallbackEn = "Refresh failed. Check your internet connection.",
                    fallbackId = "Pembaruan gagal. Periksa koneksi internet."
                )?.let { _messages.tryEmit(it) }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    // --- Smart Global Search across ALL 6 default sources (even OFF ones) ---
    fun triggerSmartGlobalSearch(query: String = uiState.value.searchQuery) {
        val clean = query.trim()
        if (clean.isBlank()) return

        // Cancel any previous session cleanly so a new search is NEVER rejected or stuck
        cancelSmartSearch(clearResults = false)
        // Synchronously reserve new sessionId and loading state BEFORE launching coroutine
        val sessionId = searchGenerationId.incrementAndGet()
        activeSearchGenerationId.set(sessionId)
        _searchQuery.value = clean
        _smartSearchQuery.value = clean
        _smartSearchHasSearched.value = true
        _smartSearchResults.value = emptyList()
        _smartSearchVariants.value = emptyList()
        _smartSearchSourceStatuses.value = uiState.value.sources.map { src ->
            SmartSearchSourceStatus(
                sourceId = src.id,
                sourceName = src.name,
                statusCode = SmartSearchSourceStatusCode.LOADING,
                message = if (isEn) "Searching..." else "Mencari..."
            )
        }
        _isSearchingGlobal.value = true

        val sourcesSnapshot = uiState.value.sources
        val preferredLang = uiState.value.preferences.appLanguage
        val isEnSearch = !preferredLang.equals("id", ignoreCase = true)

        smartSearchJob = viewModelScope.launch {
            var lastOutcome: SmartSearchOutcome? = null
            try {
                suspendRunCatching { prefsRepository.addRecentSearch(clean) }
                repository.searchAcrossAllDefaultSourcesProgressive(
                    sources = sourcesSnapshot,
                    query = clean,
                    preferredLang = preferredLang,
                    generationId = sessionId
                ).collect { outcome ->
                    if (searchGenerationId.get() != sessionId) return@collect
                    lastOutcome = outcome
                    // Publish results & per-site statuses progressively as each source finishes
                    _smartSearchResults.value = outcome.groups
                    _smartSearchVariants.value = outcome.expandedVariants
                    _smartSearchSourceStatuses.value = outcome.sourceStatuses
                }
                if (searchGenerationId.get() != sessionId) return@launch
                val finalOutcome = lastOutcome
                if (finalOutcome == null || finalOutcome.groups.isEmpty()) {
                    _messages.tryEmit(
                        if (isEnSearch) "No matching results across 6 sites for \"$clean\"."
                        else "Tidak ditemukan hasil cocok di 6 situs untuk \"$clean\"."
                    )
                } else {
                    _messages.tryEmit(
                        if (isEnSearch) "Found ${finalOutcome.groups.size} matching titles across scanlation sites!"
                        else "Ketemu ${finalOutcome.groups.size} judul terdekat di situs scanlation!"
                    )
                    launchSmartMetadataEnrichment(
                        generation = sessionId,
                        initialGroups = finalOutcome.groups,
                        sources = sourcesSnapshot
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "SmartSearch failed: ${e.message}")
                if (searchGenerationId.get() == sessionId) {
                    userError(
                        error = e,
                        fallbackEn = "Search failed. Check your connection and try again.",
                        fallbackId = "Pencarian gagal. Periksa koneksi lalu coba lagi.",
                        langCode = preferredLang
                    )?.let { _messages.tryEmit(it) }
                }
            } finally {
                activeSearchGenerationId.compareAndSet(sessionId, 0L)
                if (searchGenerationId.get() == sessionId) {
                    _isSearchingGlobal.value = false
                    smartSearchJob = null
                }
            }
        }
    }

    private fun launchSmartMetadataEnrichment(
        generation: Long,
        initialGroups: List<SmartSearchGroup>,
        sources: List<ManhwaSource>
    ) {
        val targets = initialGroups
            .flatMap { group ->
                val repFirst = group.candidates.sortedByDescending {
                    it.candidateId == group.representativeCandidateId
                }
                repFirst
            }
            .filter { c ->
                !c.sourceId.equals("src_mangadex", ignoreCase = true) &&
                    (c.coverUrl.isBlank() || c.status == ManhwaStatus.UNKNOWN || c.totalChapters == 0L)
            }
            .distinctBy { c ->
                val canonical = MangaRouteParser.parse(c.sourceUrl).canonicalSeriesUrl.ifBlank { c.sourceUrl }
                "${c.sourceId}|${canonical.lowercase()}"
            }
            .take(8)
        if (targets.isEmpty()) return

        val targetKeys = targets.map { c ->
            val canonical = MangaRouteParser.parse(c.sourceUrl).canonicalSeriesUrl.ifBlank { c.sourceUrl }
            "${c.sourceId}|${canonical.lowercase()}"
        }.toSet()

        _smartSearchResults.update { groups ->
            groups.map { group ->
                group.copy(
                    candidates = group.candidates.map { c ->
                        val canonical = MangaRouteParser.parse(c.sourceUrl).canonicalSeriesUrl.ifBlank { c.sourceUrl }
                        val key = "${c.sourceId}|${canonical.lowercase()}"
                        if (key in targetKeys) c.copy(isEnriching = true) else c
                    }
                )
            }
        }

        metadataEnrichmentJob = viewModelScope.launch {
            val semaphore = Semaphore(3)
            supervisorScope {
                targets.map { candidate ->
                    async(Dispatchers.IO) {
                        val canonicalUrl = MangaRouteParser.parse(candidate.sourceUrl)
                            .canonicalSeriesUrl.ifBlank { candidate.sourceUrl }
                        val updated = try {
                            semaphore.withPermit {
                                withTimeoutOrNull(6_000L) {
                                    repository.enrichSmartSearchCandidate(candidate, sources)
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        } ?: candidate.copy(isEnriching = false)

                        if (searchGenerationId.get() != generation || !isActive) return@async
                        applyEnrichedCandidateUpdate(
                            generation = generation,
                            sourceId = candidate.sourceId,
                            canonicalSeriesUrl = canonicalUrl,
                            updated = updated.copy(isEnriching = false)
                        )
                    }
                }.awaitAll()
            }
        }
    }

    private fun applyEnrichedCandidateUpdate(
        generation: Long,
        sourceId: String,
        canonicalSeriesUrl: String,
        updated: SmartSearchCandidate
    ) {
        if (searchGenerationId.get() != generation) return
        val matchCanonical = canonicalSeriesUrl.lowercase()
        _smartSearchResults.update { groups ->
            if (searchGenerationId.get() != generation) return@update groups
            groups.map { group ->
            var touched = false
            val nextCandidates = group.candidates.map { c ->
                val cCanonical = MangaRouteParser.parse(c.sourceUrl)
                    .canonicalSeriesUrl.ifBlank { c.sourceUrl }.lowercase()
                if (c.sourceId == sourceId && cCanonical == matchCanonical) {
                    touched = true
                    // Strictly isolate metadata to this candidate's sourceId + canonical URL
                    c.copy(
                        coverUrl = c.coverUrl.ifBlank { updated.coverUrl },
                        coverRefererUrl = c.coverRefererUrl.ifBlank { updated.coverRefererUrl },
                        synopsis = c.synopsis.ifBlank { updated.synopsis },
                        author = c.author.ifBlank { updated.author },
                        status = if (c.status != ManhwaStatus.UNKNOWN) c.status else updated.status,
                        totalChapters = if (c.totalChapters > 0L) c.totalChapters else updated.totalChapters,
                        chapterCountKind = if (c.totalChapters > 0L) c.chapterCountKind else updated.chapterCountKind,
                        rawTags = c.rawTags.ifEmpty { updated.rawTags },
                        altTitles = c.altTitles.ifEmpty { updated.altTitles },
                        isEnriching = false
                    )
                } else {
                    c
                }
            }
            if (!touched) {
                group
            } else {
                val representative = nextCandidates.firstOrNull { it.candidateId == group.representativeCandidateId }
                    ?.let { currentRep ->
                        // Only switch representative if current representative still lacks a cover while another candidate has one
                        if (currentRep.coverUrl.isNotBlank()) {
                            currentRep
                        } else {
                            nextCandidates.maxByOrNull { c ->
                                var score = (c.matchScore * 100.0).toInt()
                                if (c.coverUrl.isNotBlank()) score += 40
                                if (c.status != ManhwaStatus.UNKNOWN) score += 15
                                if (c.totalChapters > 0L) score += 15
                                score
                            } ?: currentRep
                        }
                    } ?: nextCandidates.first()
                group.copy(
                    displayTitle = representative.title,
                    coverUrl = representative.coverUrl,
                    coverRefererUrl = representative.coverRefererUrl,
                    genres = representative.rawTags.distinct().take(4),
                    altTitles = representative.altTitles,
                    representativeCandidateId = representative.candidateId,
                    candidates = nextCandidates
                )
                }
            }
        }
    }

    fun saveSmartSearchCandidate(
        candidate: SmartSearchCandidate,
        onSaved: (String) -> Unit
    ) {
        if (_savingSmartCandidateId.value != null) return
        viewModelScope.launch {
            _savingSmartCandidateId.value = candidate.candidateId
            val res = repository.saveSingleSmartMatch(candidate)
            res.onSuccess { savedId ->
                _messages.tryEmit(
                    if (isEn) "${candidate.title} saved from ${candidate.sourceName}!"
                    else "${candidate.title} disimpan dari ${candidate.sourceName}!"
                )
                onSaved(savedId)
            }.onFailure { err ->
                Log.w(TAG, "Save smart candidate failed: ${err.message}")
                userError(err, "Failed to save manhwa.", "Gagal menyimpan manhwa.")?.let { _messages.tryEmit(it) }
            }
            _savingSmartCandidateId.value = null
        }
    }

    fun openBrowseCatalog() {
        val current = browseCoordinator.state.value
        if (current.sessionId.isNotBlank() && (current.feed.isNotEmpty() || current.isInitialLoading)) return
        val sources = curatedBuiltInSources(uiState.value.sources)
        if (sources.isEmpty()) return
        startBrowseSession(sources, current.filter, forceRefresh = false)
    }

    fun updateBrowseFilter(filter: com.example.data.browse.CatalogBrowseFilter) {
        val sources = curatedBuiltInSources(uiState.value.sources)
        startBrowseSession(sources, filter, forceRefresh = false)
    }

    fun refreshBrowseCatalog() {
        val sources = curatedBuiltInSources(uiState.value.sources)
        startBrowseSession(sources, browseCoordinator.state.value.filter, forceRefresh = true)
    }

    fun cancelBrowseSession() {
        browseCoordinator.cancelActiveSession()
        browseJob?.cancel()
        browseJob = null
    }

    private fun startBrowseSession(
        sources: List<ManhwaSource>,
        filter: com.example.data.browse.CatalogBrowseFilter,
        forceRefresh: Boolean
    ) {
        browseCoordinator.cancelActiveSession()
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            try {
                browseCoordinator.startSession(sources, filter, forceRefresh = forceRefresh)
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun loadMoreBrowse() {
        val prev = browseJob
        if (prev?.isActive == true) return
        browseJob = viewModelScope.launch {
            try {
                browseCoordinator.loadMore()
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun retryBrowseSource(sourceId: String) {
        viewModelScope.launch {
            try {
                browseCoordinator.retrySource(sourceId)
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun saveBrowseVariantToLibrary(
        groupKey: String,
        title: String,
        variant: com.example.data.browse.CatalogSourceVariant,
        onSaved: (String) -> Unit = {}
    ) {
        if (_browseSavingGroupKey.value != null) return
        viewModelScope.launch {
            _browseSavingGroupKey.value = groupKey
            val res = repository.saveBrowseVariant(title, variant)
            res.onSuccess { savedId ->
                _messages.tryEmit(
                    if (isEn) "$title saved from ${variant.sourceName}!"
                    else "$title disimpan dari ${variant.sourceName}!"
                )
                onSaved(savedId)
            }.onFailure { err ->
                Log.w(TAG, "Save browse variant failed: ${err.message}")
                userError(err, "Failed to save title from catalog.", "Gagal menyimpan judul dari katalog.")?.let { _messages.tryEmit(it) }
            }
            _browseSavingGroupKey.value = null
        }
    }

    fun importSeriesFromUrl(
        rawUrl: String,
        onComplete: (Result<String>) -> Unit
    ) {
        viewModelScope.launch {
            val draftResult = repository.fetcher.fetchSeriesDraftByUrl(
                rawUrl = rawUrl,
                knownSources = uiState.value.sources
            )
            val draft = draftResult.getOrElse { err ->
                Log.w(TAG, "Import series URL failed: ${err.message}")
                val msg = userError(err, "Failed to read series link.", "Gagal membaca tautan seri.")
                if (msg != null) _messages.tryEmit(msg)
                onComplete(Result.failure(err))
                return@launch
            }
            val candidate = SmartSearchCandidate(
                candidateId = "${draft.sourceId}_${draft.externalId.ifBlank { draft.normalizedKey }}",
                title = draft.title,
                normalizedKey = draft.normalizedKey,
                synopsis = draft.synopsis,
                coverUrl = draft.coverUrl,
                author = draft.author,
                status = draft.status,
                rating = draft.rating,
                totalChapters = draft.totalChapters,
                rawTags = draft.rawTags,
                sourceId = draft.sourceId,
                sourceName = draft.sourceName,
                sourceUrl = draft.sourceUrl,
                externalId = draft.externalId,
                lastUpdatedMillis = draft.lastUpdatedMillis,
                latestChapterLabel = draft.latestChapterLabel,
                recentChaptersSummary = draft.recentChaptersSummary,
                altTitles = draft.altTitles,
                matchScore = 1.0,
                matchKind = MatchKind.EXACT,
                matchLabel = if (isEn) "Series Link" else "Link Seri",
                matchTier = MatchTier.DIRECT,
                coverRefererUrl = draft.coverRefererUrl.ifBlank {
                    MangaRouteParser.pickBestCoverReferer(draft.coverUrl, "", listOf(draft.sourceUrl))
                }
            )
            val saveRes = repository.saveSingleSmartMatch(candidate)
            saveRes.onSuccess { savedId ->
                _messages.tryEmit(
                    if (isEn) "${draft.title} imported from ${draft.sourceName}!"
                    else "${draft.title} berhasil diimpor dari ${draft.sourceName}!"
                )
            }.onFailure { err ->
                Log.w(TAG, "Save imported manhwa failed: ${err.message}")
                userError(err, "Failed to save manhwa from link.", "Gagal menyimpan manhwa dari tautan.")?.let { _messages.tryEmit(it) }
            }
            onComplete(saveRes)
        }
    }

    fun resolveDuplicates(selectedCandidates: Map<String, DuplicateCandidate>) {
        val currentGroups = _pendingDuplicates.value
        viewModelScope.launch {
            var saved = 0
            selectedCandidates.values.forEach { candidate ->
                val res = repository.saveSelectedDuplicateCandidate(candidate)
                if (res.isSuccess) saved++
            }
            repository.markDuplicateCandidatesResolution(
                selectedByGroup = selectedCandidates,
                allGroups = currentGroups,
                markRejectedOnDismiss = false,
                targetGenre = lastFetchTargetGenre
            )
            _pendingDuplicates.value = emptyList()
            _showDuplicateReview.value = false
            _messages.tryEmit(
                if (isEn) "$saved duplicate titles saved with your chosen source."
                else "$saved judul duplikat disimpan sesuai sumber pilihanmu."
            )
        }
    }

    fun normalizeGenresWithAi() {
        if (_isNormalizing.value) return
        viewModelScope.launch {
            _isNormalizing.value = true
            _aiError.value = null
            val res = repository.runAiGenreNormalization(uiState.value.library)
            res.onSuccess { count ->
                _messages.tryEmit(
                    if (isEn) "Genres tidied for $count titles!"
                    else "Genre berhasil dirapikan untuk $count judul!"
                )
            }.onFailure { err ->
                Log.w(TAG, "AI normalize genres failed: ${err.message}")
                val msg = userError(err, "Failed to tidy genres.", "Gagal merapikan genre.")
                _aiError.value = msg
                if (msg != null) _messages.tryEmit(msg)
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
                _messages.tryEmit(
                    if (isEn) "${list.size} personal AI picks updated!"
                    else "${list.size} rekomendasi AI personal diperbarui!"
                )
            }.onFailure { err ->
                Log.w(TAG, "AI recommendations failed: ${err.message}")
                val msg = userError(err, "AI recommendations failed.", "Rekomendasi AI gagal.")
                _aiError.value = msg
                if (msg != null) _messages.tryEmit(msg)
            }
            _isRecommending.value = false
        }
    }

    fun updateDisplayName(newName: String) {
        viewModelScope.launch {
            repository.updateDisplayName(newName)
                .onSuccess { saved ->
                    val isEnNow = uiState.value.preferences.appLanguage == "en"
                    _messages.tryEmit(if (isEnNow) "Name updated to $saved." else "Nama diubah menjadi $saved.")
                }
                .onFailure { err ->
                    Log.w(TAG, "Update display name failed: ${err.message}")
                    userError(err, "Failed to save name.", "Gagal menyimpan nama.")?.let { _messages.tryEmit(it) }
                }
        }
    }

    // --- Detail & Offline Download ---
    fun loadDetail(manhwa: ManhwaItem, forceRefresh: Boolean = false) {
        val switchingTitle = activeDetailManhwaId != manhwa.id
        val gen = detailGenerationId.incrementAndGet()
        // Cancel in-flight loads; clear previous title's stale rows only when switching titles
        // so manual Reload keeps cached chapters visible while spinning.
        detailLoadJob?.cancel()
        detailSynopsisJob?.cancel()
        detailCoverJob?.cancel()
        activeDetailManhwaId = manhwa.id
        if (switchingTitle) {
            _detailChapters.value = emptyList()
            _detailChaptersCachedAt.value = 0L
            _detailChapterStatus.value = DetailChapterStatusState()
            _detailResume.value = null
            _hydratedDetailSynopsis.value = cleanSynopsisText(manhwa.synopsis)
            _detailSynopsisLoading.value = false
        } else if (cleanSynopsisText(manhwa.synopsis).isNotBlank() && _hydratedDetailSynopsis.value.isBlank()) {
            _hydratedDetailSynopsis.value = cleanSynopsisText(manhwa.synopsis)
        }
        _detailChaptersLoading.value = true

        detailLoadJob = viewModelScope.launch {
            val resume = repository.getLocalResumePosition(manhwa.id)
            if (activeDetailManhwaId == manhwa.id) {
                _detailResume.value = resume
            }

            // Instant local cache read: show cached chapters immediately; return early if cache is fresh.
            if (!forceRefresh) {
                val snapshot = repository.getCachedChaptersSnapshot(manhwa)
                if (snapshot.chapters.isNotEmpty()) {
                    if (activeDetailManhwaId == manhwa.id) {
                        _detailChapters.value = snapshot.chapters
                        _detailChaptersCachedAt.value = snapshot.cachedAtMillis
                        if (snapshot.chapters.size.toLong() > manhwa.totalChapters) {
                            repository.updateManhwaDetailMetadata(
                                manhwaId = manhwa.id,
                                totalChapters = snapshot.chapters.size.toLong()
                            )
                        }
                    }
                    if (repository.isCachedChaptersFresh(manhwa)) {
                        if (activeDetailManhwaId == manhwa.id) {
                            _detailChapterStatus.value = DetailChapterStatusState(
                                fetchState = SourceFetchState.SUCCESS,
                                needsWebViewFallback = snapshot.meta?.needsWebViewFallback == true,
                                isPartialWarning = snapshot.meta?.lastFetchState == SourceFetchState.PARTIAL.name,
                                isStaleCacheFallback = false
                            )
                            _detailChaptersLoading.value = false
                        }
                        return@launch
                    }
                }
            }

            val outcome = repository.loadChaptersForManhwaDetailed(
                manhwa = manhwa,
                preferredLanguage = uiState.value.preferences.appLanguage,
                forceRefresh = forceRefresh
            )
            if (activeDetailManhwaId == manhwa.id) {
                val chapters = outcome.chapters
                _detailChapters.value = chapters
                val updatedSnapshot = repository.getCachedChaptersSnapshot(manhwa)
                _detailChaptersCachedAt.value = updatedSnapshot.cachedAtMillis
                _detailChapterStatus.value = DetailChapterStatusState(
                    fetchState = outcome.fetchState,
                    failureCategory = outcome.failureCategory,
                    needsWebViewFallback = outcome.needsWebViewFallback,
                    errorMessage = outcome.errorMessage,
                    isPartialWarning = outcome.fetchState == SourceFetchState.PARTIAL,
                    isStaleCacheFallback = chapters.isNotEmpty() && (
                        outcome.fetchState == SourceFetchState.FAILED ||
                            outcome.fetchState == SourceFetchState.TIMEOUT ||
                            outcome.fetchState == SourceFetchState.EMPTY
                        )
                )
                _detailChaptersLoading.value = false
                // Persist real chapter count back into Room so cards no longer show "0 bab" / "Cek saat dibuka"
                if (chapters.isNotEmpty() && chapters.size.toLong() > manhwa.totalChapters) {
                    repository.updateManhwaDetailMetadata(
                        manhwaId = manhwa.id,
                        totalChapters = chapters.size.toLong()
                    )
                }
            }
        }

        // Lazily fetch & cache synopsis once if missing (Valirscan, Asurascan, Nyxscan, Vortexscan, MangaDex)
        if (cleanSynopsisText(manhwa.synopsis).isBlank() && (switchingTitle || forceRefresh || _hydratedDetailSynopsis.value.isBlank())) {
            _detailSynopsisLoading.value = true
            detailSynopsisJob = viewModelScope.launch {
                val fetched = repository.fetchSynopsisForManhwa(manhwa, uiState.value.sources)
                if (detailGenerationId.get() == gen && activeDetailManhwaId == manhwa.id) {
                    if (fetched.isNotBlank()) {
                        _hydratedDetailSynopsis.value = fetched
                        repository.updateManhwaDetailMetadata(
                            manhwaId = manhwa.id,
                            synopsis = fetched
                        )
                    }
                    _detailSynopsisLoading.value = false
                }
            }
        }

        // Automatic non-destructive cover/status backfill strictly from the same source + canonical URL
        // Also auto-replaces previously saved ValirScan dynamic OG share-card banners with real portrait covers
        val hasSavedValirOgCard = com.example.data.network.isValirScanOgCardUrl(manhwa.coverUrl)
        if (manhwa.coverUrl.isBlank() || hasSavedValirOgCard || manhwa.statusEnum() == ManhwaStatus.UNKNOWN || forceRefresh) {
            triggerDetailCoverBackfill(
                manhwa = manhwa,
                generation = gen,
                allowReplaceCover = hasSavedValirOgCard,
                forceIgnoreCooldown = forceRefresh || hasSavedValirOgCard
            )
        }
    }

    fun onDetailCoverLoadFailed(
        manhwa: ManhwaItem,
        failureKind: com.example.core.ImageFailureKind
    ) {
        // Respect rate limits and challenge policies: never trigger backfill storms
        if (failureKind == com.example.core.ImageFailureKind.RATE_LIMITED_429 ||
            failureKind == com.example.core.ImageFailureKind.CHALLENGE_BLOCKED
        ) {
            return
        }
        if (activeDetailManhwaId != manhwa.id) return
        val gen = detailGenerationId.get()
        triggerDetailCoverBackfill(
            manhwa = manhwa,
            generation = gen,
            allowReplaceCover = true,
            forceIgnoreCooldown = false
        )
    }

    private fun updateCoverRecoveryState(entry: CoverRecoveryStatusEntry) {
        val current = _coverRecoveryStates.value.toMutableMap()
        current[entry.key] = entry
        if (current.size > 96) {
            val oldest = current.entries.minByOrNull { it.value.lastAttemptAtMillis }?.key
            if (oldest != null) current.remove(oldest)
        }
        _coverRecoveryStates.value = current
    }

    private fun canStartCoverRecovery(
        identityKey: String,
        forceIgnoreCooldown: Boolean
    ): Pair<Boolean, Int> {
        val now = System.currentTimeMillis()
        val existing = _coverRecoveryStates.value[identityKey]
        if (existing != null) {
            if (existing.state == CoverRecoveryState.RECOVERING) return false to existing.attemptCount
            if (!forceIgnoreCooldown && existing.state == CoverRecoveryState.FAILED_PERMANENT) {
                return false to existing.attemptCount
            }
            if (!forceIgnoreCooldown && now < existing.nextRetryAfterMillis) {
                return false to existing.attemptCount
            }
        }
        return true to (existing?.attemptCount ?: 0)
    }

    private fun computeCoverBackoffMs(attemptCount: Int): Long = when (attemptCount) {
        1 -> 5L * 60L * 1000L
        2 -> 15L * 60L * 1000L
        else -> 45L * 60L * 1000L
    }

    private fun triggerDetailCoverBackfill(
        manhwa: ManhwaItem,
        generation: Long,
        allowReplaceCover: Boolean,
        forceIgnoreCooldown: Boolean
    ) {
        val rawUrl = manhwa.sourceUrls.firstOrNull { it.startsWith("http", ignoreCase = true) } ?: return
        val canonical = MangaRouteParser.parse(rawUrl).canonicalSeriesUrl.ifBlank { rawUrl.trim() }
        val identityKey = CoverRecoveryKey.build(manhwa.primarySourceId, canonical)
        val (allowed, prevAttempts) = canStartCoverRecovery(identityKey, forceIgnoreCooldown)
        if (!allowed) return
        val nextAttempt = prevAttempts + 1
        val now = System.currentTimeMillis()
        updateCoverRecoveryState(
            CoverRecoveryStatusEntry(
                key = identityKey,
                state = CoverRecoveryState.RECOVERING,
                attemptCount = nextAttempt,
                lastAttemptAtMillis = now,
                nextRetryAfterMillis = 0L
            )
        )
        detailCoverJob?.cancel()
        detailCoverJob = viewModelScope.launch {
            val enriched = try {
                repository.backfillManhwaSeriesMetadata(manhwa, uiState.value.sources)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateCoverRecoveryState(
                    CoverRecoveryStatusEntry(
                        key = identityKey,
                        state = CoverRecoveryState.FAILED_TEMPORARY,
                        attemptCount = nextAttempt,
                        lastAttemptAtMillis = now,
                        nextRetryAfterMillis = now + computeCoverBackoffMs(nextAttempt),
                        lastError = e.localizedMessage.orEmpty()
                    )
                )
                return@launch
            }
            if (enriched == null) {
                updateCoverRecoveryState(
                    CoverRecoveryStatusEntry(
                        key = identityKey,
                        state = if (nextAttempt >= 3) CoverRecoveryState.FAILED_PERMANENT else CoverRecoveryState.FAILED_TEMPORARY,
                        attemptCount = nextAttempt,
                        lastAttemptAtMillis = now,
                        nextRetryAfterMillis = now + computeCoverBackoffMs(nextAttempt)
                    )
                )
                return@launch
            }
            // Race guard: never mutate UI/storage if user already navigated to another Detail screen
            if (detailGenerationId.get() != generation || activeDetailManhwaId != manhwa.id) return@launch
            val candidateCover = enriched.coverUrl?.trim()?.takeIf {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            }
            val coverToWrite = if (candidateCover != null &&
                (manhwa.coverUrl.isBlank() || (allowReplaceCover && candidateCover != manhwa.coverUrl))
            ) {
                candidateCover
            } else {
                null
            }
            val refToWrite = if (coverToWrite != null) {
                enriched.coverRefererUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
            } else {
                null
            }
            val statusToWrite = enriched.status?.takeIf {
                it != ManhwaStatus.UNKNOWN && manhwa.statusEnum() == ManhwaStatus.UNKNOWN
            }
            val chaptersToWrite = enriched.totalChapters?.takeIf { it > manhwa.totalChapters }
            val synToWrite = enriched.synopsis?.trim()?.takeIf {
                it.isNotBlank() && cleanSynopsisText(manhwa.synopsis).isBlank()
            }
            if (coverToWrite != null || statusToWrite != null || chaptersToWrite != null || synToWrite != null) {
                repository.updateManhwaDetailMetadata(
                    manhwaId = manhwa.id,
                    synopsis = synToWrite,
                    totalChapters = chaptersToWrite,
                    coverUrl = coverToWrite,
                    coverRefererUrl = refToWrite,
                    status = statusToWrite,
                    allowReplaceCover = allowReplaceCover && coverToWrite != null,
                    expectedOldCoverUrl = manhwa.coverUrl
                )
                if (synToWrite != null && detailGenerationId.get() == generation && activeDetailManhwaId == manhwa.id) {
                    _hydratedDetailSynopsis.value = synToWrite
                }
            }
            updateCoverRecoveryState(
                CoverRecoveryStatusEntry(
                    key = identityKey,
                    state = if (coverToWrite != null || manhwa.coverUrl.isNotBlank()) {
                        CoverRecoveryState.SUCCESS
                    } else {
                        CoverRecoveryState.FAILED_TEMPORARY
                    },
                    attemptCount = if (coverToWrite != null) 0 else nextAttempt,
                    lastAttemptAtMillis = now,
                    nextRetryAfterMillis = if (coverToWrite != null) 0L else now + computeCoverBackoffMs(nextAttempt)
                )
            )
        }
    }

    /**
     * Bounded, silent cover recovery for saved library items displayed on Home/Explorer/Library
     * so missing or broken covers recover without forcing the user to open Detail.
     */
    fun recoverSavedItemCover(
        manhwa: ManhwaItem,
        failureKind: com.example.core.ImageFailureKind? = null,
        allowReplaceCover: Boolean = failureKind != null
    ) {
        if (failureKind == com.example.core.ImageFailureKind.RATE_LIMITED_429 ||
            failureKind == com.example.core.ImageFailureKind.CHALLENGE_BLOCKED
        ) {
            return
        }
        val rawUrl = manhwa.sourceUrls.firstOrNull { it.startsWith("http", ignoreCase = true) } ?: return
        val canonical = MangaRouteParser.parse(rawUrl).canonicalSeriesUrl.ifBlank { rawUrl.trim() }
        if (manhwa.primarySourceId.equals("src_mangadex", ignoreCase = true) ||
            canonical.contains("mangadex.org", ignoreCase = true)
        ) {
            return
        }
        val identityKey = CoverRecoveryKey.build(manhwa.primarySourceId, canonical)
        val (allowed, prevAttempts) = canStartCoverRecovery(identityKey, forceIgnoreCooldown = false)
        if (!allowed || !activeCoverRecoveryKeys.add(identityKey)) return
        val nextAttempt = prevAttempts + 1
        val now = System.currentTimeMillis()
        updateCoverRecoveryState(
            CoverRecoveryStatusEntry(
                key = identityKey,
                state = CoverRecoveryState.RECOVERING,
                attemptCount = nextAttempt,
                lastAttemptAtMillis = now
            )
        )

        viewModelScope.launch {
            try {
                coverRecoverySemaphore.withPermit {
                    val enriched = try {
                        repository.backfillManhwaSeriesMetadata(manhwa, uiState.value.sources)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        updateCoverRecoveryState(
                            CoverRecoveryStatusEntry(
                                key = identityKey,
                                state = CoverRecoveryState.FAILED_TEMPORARY,
                                attemptCount = nextAttempt,
                                lastAttemptAtMillis = now,
                                nextRetryAfterMillis = now + computeCoverBackoffMs(nextAttempt),
                                lastError = e.localizedMessage.orEmpty()
                            )
                        )
                        return@withPermit
                    }
                    if (enriched == null) {
                        updateCoverRecoveryState(
                            CoverRecoveryStatusEntry(
                                key = identityKey,
                                state = if (nextAttempt >= 3) CoverRecoveryState.FAILED_PERMANENT else CoverRecoveryState.FAILED_TEMPORARY,
                                attemptCount = nextAttempt,
                                lastAttemptAtMillis = now,
                                nextRetryAfterMillis = now + computeCoverBackoffMs(nextAttempt)
                            )
                        )
                        return@withPermit
                    }
                    val candidateCover = enriched.coverUrl?.trim()?.takeIf {
                        it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
                    }
                    val coverToWrite = if (candidateCover != null &&
                        (manhwa.coverUrl.isBlank() || (allowReplaceCover && candidateCover != manhwa.coverUrl))
                    ) {
                        candidateCover
                    } else {
                        null
                    }
                    val refToWrite = if (coverToWrite != null) {
                        enriched.coverRefererUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                    } else {
                        null
                    }
                    val statusToWrite = enriched.status?.takeIf {
                        it != ManhwaStatus.UNKNOWN && manhwa.statusEnum() == ManhwaStatus.UNKNOWN
                    }
                    val chaptersToWrite = enriched.totalChapters?.takeIf { it > manhwa.totalChapters }
                    val synToWrite = enriched.synopsis?.trim()?.takeIf {
                        it.isNotBlank() && cleanSynopsisText(manhwa.synopsis).isBlank()
                    }
                    if (coverToWrite != null || statusToWrite != null || chaptersToWrite != null || synToWrite != null) {
                        repository.updateManhwaDetailMetadata(
                            manhwaId = manhwa.id,
                            synopsis = synToWrite,
                            totalChapters = chaptersToWrite,
                            coverUrl = coverToWrite,
                            coverRefererUrl = refToWrite,
                            status = statusToWrite,
                            allowReplaceCover = allowReplaceCover && coverToWrite != null,
                            expectedOldCoverUrl = manhwa.coverUrl
                        )
                    }
                    updateCoverRecoveryState(
                        CoverRecoveryStatusEntry(
                            key = identityKey,
                            state = if (coverToWrite != null || manhwa.coverUrl.isNotBlank()) {
                                CoverRecoveryState.SUCCESS
                            } else {
                                CoverRecoveryState.FAILED_TEMPORARY
                            },
                            attemptCount = if (coverToWrite != null) 0 else nextAttempt,
                            lastAttemptAtMillis = now,
                            nextRetryAfterMillis = if (coverToWrite != null) 0L else now + computeCoverBackoffMs(nextAttempt)
                        )
                    )
                }
            } finally {
                activeCoverRecoveryKeys.remove(identityKey)
            }
        }
    }

    fun enqueueMissingCoverRecovery(items: List<ManhwaItem>) {
        items.asSequence()
            .filter {
                (it.coverUrl.isBlank() || com.example.data.network.isValirScanOgCardUrl(it.coverUrl)) &&
                    it.sourceUrls.any { u -> u.startsWith("http", ignoreCase = true) }
            }
            .filterNot { it.primarySourceId.equals("src_mangadex", ignoreCase = true) }
            .take(6)
            .forEach { item ->
                val isValirOg = com.example.data.network.isValirScanOgCardUrl(item.coverUrl)
                recoverSavedItemCover(
                    manhwa = item,
                    failureKind = null,
                    allowReplaceCover = isValirOg
                )
            }
    }

    fun downloadChapterOffline(manhwa: ManhwaItem, chapter: ChapterSummary) {
        viewModelScope.launch {
            val lang = uiState.value.preferences.appLanguage
            val isEnNow = !lang.equals("id", ignoreCase = true)
            _messages.tryEmit(
                if (isEnNow) "Downloading ${chapter.title} for offline reading..."
                else "Mengunduh ${chapter.title} untuk mode offline..."
            )
            repository.downloadChapterOffline(manhwa, chapter, preferredLang = lang)
                .onSuccess {
                    _detailChapters.value = _detailChapters.value.map {
                        if (it.id == chapter.id) it.copy(offlineSaved = true) else it
                    }
                    _messages.tryEmit(
                        if (isEnNow) "${chapter.title} is ready offline!"
                        else "${chapter.title} siap dibaca offline!"
                    )
                }
                .onFailure { err ->
                    Log.w(TAG, "Chapter download failed: ${err.message}")
                    userError(
                        error = err,
                        fallbackEn = "Failed to download chapter.",
                        fallbackId = "Gagal mengunduh bab.",
                        langCode = if (isEnNow) "en" else "id"
                    )?.let { _messages.tryEmit(it) }
                }
        }
    }

    fun downloadChaptersBatch(manhwa: ManhwaItem, chapters: List<ChapterSummary>) {
        val targets = chapters.filter { !it.offlineSaved }.distinctBy { it.id }
        val lang = uiState.value.preferences.appLanguage
        val isEnNow = !lang.equals("id", ignoreCase = true)
        if (targets.isEmpty()) {
            _messages.tryEmit(
                if (isEnNow) "All selected chapters are already saved offline."
                else "Semua bab yang dipilih sudah tersimpan offline."
            )
            return
        }
        batchDownloadJob?.cancel()
        batchDownloadJob = viewModelScope.launch {
            var completed = 0
            var failed = 0
            _batchDownload.value = BatchDownloadState(
                active = true,
                manhwaId = manhwa.id,
                completed = 0,
                total = targets.size,
                failed = 0,
                currentChapterTitle = targets.first().title
            )
            try {
                for (ch in targets) {
                    _batchDownload.value = _batchDownload.value.copy(
                        currentChapterTitle = ch.title,
                        completed = completed,
                        failed = failed
                    )
                    val res = repository.downloadChapterOffline(manhwa, ch, preferredLang = lang)
                    if (res.isSuccess) {
                        completed++
                        _detailChapters.value = _detailChapters.value.map {
                            if (it.id == ch.id) it.copy(offlineSaved = true) else it
                        }
                    } else {
                        failed++
                    }
                }
                _messages.tryEmit(
                    if (failed == 0) {
                        if (isEnNow) "$completed chapters ready for offline reading!"
                        else "$completed bab siap dibaca offline!"
                    } else {
                        if (isEnNow) "Done: $completed saved, $failed failed."
                        else "Selesai: $completed berhasil, $failed gagal diunduh."
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } finally {
                _batchDownload.value = BatchDownloadState()
            }
        }
    }

    fun cancelBatchDownload() {
        batchDownloadJob?.cancel()
        batchDownloadJob = null
        _batchDownload.value = BatchDownloadState()
        _messages.tryEmit(if (isEn) "Batch download cancelled." else "Unduhan massal dibatalkan.")
    }

    fun deleteOfflineChapter(chapterKey: String) {
        viewModelScope.launch {
            repository.deleteOfflineChapter(chapterKey)
            _messages.tryEmit(if (isEn) "Offline download deleted." else "Unduhan offline dihapus.")
        }
    }

    // --- Reader Session (Auto-Resume, Real-Time Timer, Page Bookmark) ---
    private var chapterSwitchSeq: Long = 0L
    private var readerLoadJob: Job? = null

    fun openReader(manhwa: ManhwaItem, requestedChapterId: String? = null) {
        stopReaderTimer()
        readerLoadJob?.cancel()
        val token = ++chapterSwitchSeq
        readerLoadJob = viewModelScope.launch {
            val lang = uiState.value.preferences.appLanguage
            val isEnNow = !lang.equals("id", ignoreCase = true)
            _readerState.value = ReaderSessionState(
                manhwa = manhwa,
                loading = true,
                chapterSwitchToken = token
            )
            val chapters = repository.loadChaptersForManhwa(
                manhwa = manhwa,
                preferredLanguage = lang
            )
            if (chapterSwitchSeq != token) return@launch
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
                title = if (isEnNow) "Chapter 1" else "Bab 1",
                sourceName = manhwa.sourceNames.firstOrNull() ?: "LuciHub",
                pageCount = 4
            )

            val cacheKey = "${manhwa.id}__${targetChapter.id}"
            val cachedPages = preloadedChapterPages[cacheKey]
            val loadResult = if (cachedPages != null) {
                com.example.data.model.ChapterPagesResult(
                    pages = cachedPages,
                    status = com.example.data.model.ChapterAccessStatus.OK
                )
            } else {
                repository.loadChapterPagesDetailed(manhwa, targetChapter, preferredLang = lang)
            }
            if (chapterSwitchSeq != token) return@launch
            val pages = loadResult.pages
            val effectiveChapter = if (loadResult.status == com.example.data.model.ChapterAccessStatus.PAYWALLED &&
                (!targetChapter.isLocked || targetChapter.accessState != ChapterAccessState.PAID)
            ) {
                val paidChapter = targetChapter.copy(
                    isLocked = true,
                    accessState = ChapterAccessState.PAID,
                    coinPrice = loadResult.coinPrice,
                    unlockAtMillis = loadResult.unlockAtMillis,
                    lockReason = loadResult.message
                )
                repository.updateChapterAccessState(
                    manhwaId = manhwa.id,
                    chapter = paidChapter,
                    accessState = ChapterAccessState.PAID,
                    coinPrice = loadResult.coinPrice,
                    unlockAtMillis = loadResult.unlockAtMillis,
                    lockReason = loadResult.message
                )
                paidChapter
            } else {
                targetChapter
            }
            val resumePage = when {
                localResume != null && localResume.chapterId == targetChapter.id -> localResume.lastPageIndex
                cloudResume != null && cloudResume.chapterId == targetChapter.id -> cloudResume.lastPageIndex.toInt()
                else -> 0
            }.coerceIn(0, (pages.size - 1).coerceAtLeast(0))

            val resumeScroll = if (localResume?.chapterId == targetChapter.id) localResume.scrollOffset else 0

            _readerState.value = ReaderSessionState(
                manhwa = manhwa,
                chapters = chapters.map { if (it.id == effectiveChapter.id) effectiveChapter else it },
                activeChapter = effectiveChapter,
                pages = pages,
                currentPageIndex = resumePage,
                initialScrollOffset = resumeScroll,
                loading = false,
                elapsedSessionSeconds = 0L,
                nextChapterPreloaded = false,
                preloadedNextImageUrls = emptyList(),
                accessStatus = loadResult.status,
                accessMessage = loadResult.message,
                detectedCoinPrice = loadResult.coinPrice.takeIf { it > 0 } ?: effectiveChapter.coinPrice,
                detectedUnlockAtMillis = loadResult.unlockAtMillis.takeIf { it > 0L } ?: effectiveChapter.unlockAtMillis,
                chapterSwitchToken = token,
                shouldResumeScroll = resumePage > 0 || resumeScroll > 0
            )
            startReaderTimer()
            preloadNextChapter(manhwa, chapters, effectiveChapter)
        }
    }

    fun switchReaderChapter(chapter: ChapterSummary) {
        val currentState = _readerState.value
        val manhwa = currentState.manhwa ?: return
        saveCurrentProgressNow(completed = false)
        readerLoadJob?.cancel()
        val token = ++chapterSwitchSeq
        val cacheKey = "${manhwa.id}__${chapter.id}"
        val cachedPages = preloadedChapterPages[cacheKey]
        if (cachedPages != null && !chapter.isLocked) {
            _readerState.value = currentState.copy(
                activeChapter = chapter,
                pages = cachedPages,
                currentPageIndex = 0,
                initialScrollOffset = 0,
                loading = false,
                error = null,
                nextChapterPreloaded = false,
                preloadedNextImageUrls = emptyList(),
                accessStatus = com.example.data.model.ChapterAccessStatus.OK,
                accessMessage = "",
                detectedCoinPrice = 0,
                detectedUnlockAtMillis = 0L,
                chapterSwitchToken = token,
                shouldResumeScroll = false
            )
            preloadNextChapter(manhwa, currentState.chapters, chapter)
            return
        }
        readerLoadJob = viewModelScope.launch {
            _readerState.value = _readerState.value.copy(
                activeChapter = chapter,
                pages = emptyList(),
                currentPageIndex = 0,
                initialScrollOffset = 0,
                loading = true,
                error = null,
                nextChapterPreloaded = false,
                preloadedNextImageUrls = emptyList(),
                chapterSwitchToken = token,
                shouldResumeScroll = false
            )
            val lang = uiState.value.preferences.appLanguage
            val loadResult = repository.loadChapterPagesDetailed(manhwa, chapter, preferredLang = lang)
            if (chapterSwitchSeq != token) return@launch
            val effectiveChapter = if (loadResult.status == com.example.data.model.ChapterAccessStatus.PAYWALLED &&
                (!chapter.isLocked || chapter.accessState != ChapterAccessState.PAID)
            ) {
                val paidChapter = chapter.copy(
                    isLocked = true,
                    accessState = ChapterAccessState.PAID,
                    coinPrice = loadResult.coinPrice,
                    unlockAtMillis = loadResult.unlockAtMillis,
                    lockReason = loadResult.message
                )
                repository.updateChapterAccessState(
                    manhwaId = manhwa.id,
                    chapter = paidChapter,
                    accessState = ChapterAccessState.PAID,
                    coinPrice = loadResult.coinPrice,
                    unlockAtMillis = loadResult.unlockAtMillis,
                    lockReason = loadResult.message
                )
                paidChapter
            } else {
                chapter
            }
            _readerState.value = _readerState.value.copy(
                chapters = _readerState.value.chapters.map { if (it.id == effectiveChapter.id) effectiveChapter else it },
                activeChapter = effectiveChapter,
                pages = loadResult.pages,
                currentPageIndex = 0,
                initialScrollOffset = 0,
                loading = false,
                accessStatus = loadResult.status,
                accessMessage = loadResult.message,
                detectedCoinPrice = loadResult.coinPrice.takeIf { it > 0 } ?: effectiveChapter.coinPrice,
                detectedUnlockAtMillis = loadResult.unlockAtMillis.takeIf { it > 0L } ?: effectiveChapter.unlockAtMillis,
                chapterSwitchToken = token,
                shouldResumeScroll = false
            )
            preloadNextChapter(manhwa, _readerState.value.chapters, effectiveChapter)
        }
    }

    private fun preloadNextChapter(
        manhwa: ManhwaItem,
        chapters: List<ChapterSummary>,
        activeChapter: ChapterSummary
    ) {
        preloadJob?.cancel()
        val idx = chapters.indexOfFirst { it.id == activeChapter.id }
        val next = if (idx > 0) chapters[idx - 1] else return
        if (next.isLocked) return
        val key = "${manhwa.id}__${next.id}"
        preloadedChapterPages[key]?.let { existing ->
            val urls = existing.mapNotNull { it.imageUrl?.takeIf { u -> u.isNotBlank() } }.take(2)
            _readerState.value = _readerState.value.copy(
                nextChapterPreloaded = true,
                preloadedNextImageUrls = urls
            )
            return
        }
        preloadJob = viewModelScope.launch {
            try {
                val nextResult = repository.loadChapterPagesDetailed(
                    manhwa = manhwa,
                    chapter = next,
                    preferredLang = uiState.value.preferences.appLanguage
                )
                val nextPages = nextResult.pages
                if (nextPages.isNotEmpty()) {
                    while (preloadedChapterPages.size >= 1) {
                        val oldestKey = preloadedChapterPages.keys.firstOrNull() ?: break
                        preloadedChapterPages.remove(oldestKey)
                    }
                    preloadedChapterPages[key] = nextPages
                    val urls = nextPages.mapNotNull { it.imageUrl?.takeIf { u -> u.isNotBlank() } }.take(2)
                    if (_readerState.value.activeChapter?.id == activeChapter.id) {
                        _readerState.value = _readerState.value.copy(
                            nextChapterPreloaded = true,
                            preloadedNextImageUrls = urls
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Silent background preload failure
            }
        }
    }

    /**
     * Promotes chapter access state strictly from reader proof, keeping access state
     * independent from per-image download errors:
     * - Explicit paywall -> [ChapterAccessState.PAID]
     * - At least 1 loaded panel / text page with no paywall -> [ChapterAccessState.FREE]
     *   (even e.g. 19/20 panels loaded with 1 broken image)
     * - 0 panels & no paywall (timeout/network error) -> stays [ChapterAccessState.UNVERIFIED]
     */
    fun reportChapterAccessProof(
        manhwaId: String,
        chapter: ChapterSummary,
        loadedPanelCount: Int,
        totalPanelCount: Int,
        isPaywallDetected: Boolean
    ) {
        val nextState = when {
            isPaywallDetected -> ChapterAccessState.PAID
            chapter.accessState == ChapterAccessState.EXTERNAL -> return
            chapter.accessState == ChapterAccessState.UPCOMING -> return
            loadedPanelCount > 0 && chapter.accessState == ChapterAccessState.UNVERIFIED -> ChapterAccessState.FREE
            else -> return
        }
        val effectiveLocked = nextState == ChapterAccessState.PAID
        val updatedChapter = chapter.copy(
            accessState = nextState,
            isLocked = effectiveLocked,
            coinPrice = if (nextState == ChapterAccessState.FREE) 0 else chapter.coinPrice,
            unlockAtMillis = if (nextState == ChapterAccessState.FREE) 0L else chapter.unlockAtMillis,
            lockReason = if (nextState == ChapterAccessState.FREE) "" else chapter.lockReason
        )
        _detailChapters.value = _detailChapters.value.map {
            if (it.id == chapter.id) updatedChapter else it
        }
        val rs = _readerState.value
        if (rs.manhwa?.id == manhwaId) {
            _readerState.value = rs.copy(
                chapters = rs.chapters.map { if (it.id == chapter.id) updatedChapter else it },
                activeChapter = if (rs.activeChapter?.id == chapter.id) updatedChapter else rs.activeChapter
            )
        }
        viewModelScope.launch {
            repository.updateChapterAccessState(
                manhwaId = manhwaId,
                chapter = updatedChapter,
                accessState = nextState
            )
        }
    }

    fun updateReaderPage(pageIndex: Int, scrollOffset: Int) {
        val state = _readerState.value
        if (state.loading || state.pages.isEmpty()) return
        val maxIdx = (state.pages.size - 1).coerceAtLeast(0)
        val clamped = pageIndex.coerceIn(0, maxIdx)
        if (clamped != state.currentPageIndex || (clamped == 0 && state.initialScrollOffset != scrollOffset)) {
            _readerState.value = state.copy(
                currentPageIndex = clamped,
                initialScrollOffset = scrollOffset,
                shouldResumeScroll = false
            )
            val manhwa = state.manhwa
            val active = state.activeChapter
            if (manhwa != null && active != null && !state.nextChapterPreloaded && clamped >= maxIdx / 2) {
                preloadNextChapter(manhwa, state.chapters, active)
            }
        }
    }

    fun bookmarkCurrentPage(note: String) {
        val state = _readerState.value
        val manhwa = state.manhwa ?: return
        val chapter = state.activeChapter ?: return
        viewModelScope.launch {
            val isEnNow = isEn
            val fallbackNote = if (isEnNow) {
                "Page ${state.currentPageIndex + 1} (${chapter.title})"
            } else {
                "Halaman ${state.currentPageIndex + 1} (${chapter.title})"
            }
            repository.addPageBookmark(
                manhwa = manhwa,
                chapterId = chapter.id,
                chapterNumber = chapter.number,
                pageNumber = state.currentPageIndex + 1,
                note = note.ifBlank { fallbackNote }
            ).onSuccess {
                _messages.tryEmit(
                    if (isEnNow) "Page ${state.currentPageIndex + 1} bookmarked!"
                    else "Halaman ${state.currentPageIndex + 1} ditandai di Bookmark!"
                )
            }.onFailure { err ->
                Log.w(TAG, "Save page bookmark failed: ${err.message}")
                userError(
                    error = err,
                    fallbackEn = "Failed to save page bookmark.",
                    fallbackId = "Gagal menyimpan bookmark halaman.",
                    langCode = if (isEnNow) "en" else "id"
                )?.let { _messages.tryEmit(it) }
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
        readerLoadJob?.cancel()
        readerLoadJob = null
        preloadJob?.cancel()
        preloadedChapterPages.clear()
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

    fun runLiveSourceDiagnostic(source: ManhwaSource) {
        liveProbeJob?.cancel()
        val lang = uiState.value.preferences.appLanguage
        val isEnNow = !lang.equals("id", ignoreCase = true)
        _liveProbeResult.value = SourceDiagnosticProbeResult(
            sourceId = source.id,
            sourceName = source.name,
            inProgress = true,
            catalogNote = if (isEnNow) {
                "Testing catalog, chapters, and panels for ${source.name}..."
            } else {
                "Menguji katalog, daftar bab, dan panel ${source.name}..."
            }
        )
        liveProbeJob = viewModelScope.launch {
            try {
                val result = repository.runLiveSourceDiagnostic(
                    source = source,
                    preferredLang = lang
                )
                _liveProbeResult.value = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Live diagnostic failed: ${e.message}")
                _liveProbeResult.value = SourceDiagnosticProbeResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    inProgress = false,
                    catalogNote = userError(
                        error = e,
                        fallbackEn = "Source check failed. Please try again.",
                        fallbackId = "Gagal memeriksa sumber. Silakan coba lagi.",
                        langCode = lang
                    ).orEmpty(),
                    pagesNote = if (isEnNow) "Try again or open the site page." else "Coba lagi atau buka halaman situs."
                )
            }
        }
    }

    override fun onCleared() {
        stopReaderTimer()
        readerLoadJob?.cancel()
        preloadJob?.cancel()
        batchDownloadJob?.cancel()
        liveProbeJob?.cancel()
        val cancelledGeneration = activeSearchGenerationId.getAndSet(0L)
        smartSearchJob?.cancel()
        if (cancelledGeneration > 0L) {
            val detached = repository.detachSmartSearchCalls(cancelledGeneration)
            if (detached.isNotEmpty()) {
                CoroutineScope(Dispatchers.IO).launch {
                    detached.forEach { call -> runCatching { call.cancel() } }
                }
            }
        }
        browseCoordinator.cancelActiveSession()
        browseJob?.cancel()
        super.onCleared()
    }

    class Factory(
        private val uid: String,
        private val application: Application,
        private val isGuest: Boolean = false
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val prefs = ReaderPreferencesRepository(application.applicationContext)
            val repo = HalamanRepository(
                application.applicationContext,
                isGuest = isGuest,
                paginationStore = prefs
            )
            return HalamanViewModel(uid, repo, prefs, isGuest = isGuest) as T
        }
    }
}
