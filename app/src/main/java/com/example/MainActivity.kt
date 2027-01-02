package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.core.NetworkImageLoader
import com.example.core.configureAppCheck
import com.example.data.backup.MAX_BACKUP_BYTES
import com.example.data.model.ManhwaSource
import com.example.data.model.ThemeScheduleMode
import com.example.ui.components.BulkGetResultDialog
import com.example.ui.components.DuplicateReviewSheet
import com.example.ui.components.FetchConfirmationDialog
import com.example.ui.components.FloatingBottomNavBar
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.MotionTokens
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.components.SourceVerificationWebViewDialog
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.components.isSystemReduceMotionEnabled
import com.example.ui.screens.CatalogBrowseScreen
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.OpeningTransitionOverlay
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.HalamanTheme
import com.example.ui.theme.shouldUseDarkTheme
import com.example.viewmodel.HalamanViewModel
import com.example.viewmodel.ScreenRoute
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Configure App Check & bounded Coil image caches before UI/ViewModels initialize
        configureAppCheck(this, intent)
        NetworkImageLoader.ensureInstalled(applicationContext)

        setContent {
            HalamanRoot(application = application)
        }
    }
}

@Composable
private fun HalamanRoot(application: Application) {
    val systemDark = isSystemInDarkTheme()
    val appVersionLabel = remember { "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" }

    key("guest_local") {
        HalamanAuthenticatedApp(
            uid = "guest_local",
            isGuest = true,
            application = application,
            systemDark = systemDark,
            appVersionLabel = appVersionLabel
        )
    }
}

@Composable
private fun HalamanAuthenticatedApp(
    uid: String,
    isGuest: Boolean,
    application: Application,
    systemDark: Boolean,
    appVersionLabel: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val vm: HalamanViewModel = viewModel(
        key = uid,
        factory = HalamanViewModel.Factory(uid, application, isGuest = isGuest)
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val detailChapters by vm.detailChapters.collectAsStateWithLifecycle()
    val detailChaptersCachedAt by vm.detailChaptersCachedAt.collectAsStateWithLifecycle()
    val detailChapterStatus by vm.detailChapterStatus.collectAsStateWithLifecycle()
    val detailResume by vm.detailResume.collectAsStateWithLifecycle()
    val hydratedSynopsis by vm.hydratedDetailSynopsis.collectAsStateWithLifecycle()
    val detailSynopsisLoading by vm.detailSynopsisLoading.collectAsStateWithLifecycle()
    val readerState by vm.readerState.collectAsStateWithLifecycle()
    val lastSyncDiagnostics by vm.lastSyncDiagnostics.collectAsStateWithLifecycle()
    val liveProbeResult by vm.liveProbeResult.collectAsStateWithLifecycle()
    val browseState by vm.browseState.collectAsStateWithLifecycle()

    val isDarkNow = shouldUseDarkTheme(state.preferences, systemDark)
    val systemReduceMotion = remember(context) { isSystemReduceMotionEnabled(context) }
    val reduceMotion = systemReduceMotion || state.preferences.reducedMotionMode

    var showOpeningOverlay by rememberSaveable { mutableStateOf(true) }
    val tabRoutes = remember {
        listOf(
            ScreenRoute.Home,
            ScreenRoute.Explorer,
            ScreenRoute.Library,
            ScreenRoute.Profile
        )
    }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabRoutes.size })
    var overlayRoute by remember { mutableStateOf<ScreenRoute?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    var probeWebViewSource by remember { mutableStateOf<ManhwaSource?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    val navigateToTab: (ScreenRoute) -> Unit = { dest ->
        val idx = tabRoutes.indexOfFirst { it::class == dest::class }
        if (idx >= 0) {
            overlayRoute = null
            scope.launch {
                if (reduceMotion) {
                    pagerState.scrollToPage(idx)
                } else {
                    pagerState.animateScrollToPage(
                        page = idx,
                        animationSpec = MotionTokens.iosFluidSpring()
                    )
                }
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val isEn = state.preferences.appLanguage == "en"
            val result = vm.exportLocalBackupJson()
            result.onSuccess { json ->
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException(
                        if (isEn) "Cannot open file location." else "Tidak dapat membuka lokasi file."
                    )
                }.onSuccess {
                    vm.notifyBackupMessage(
                        if (isEn) "Backup JSON saved successfully." else "Backup JSON berhasil disimpan."
                    )
                }.onFailure { err ->
                    vm.notifyBackupMessage(
                        err.localizedMessage ?: if (isEn) "Failed to write backup file." else "Gagal menulis file backup."
                    )
                }
            }.onFailure { err ->
                vm.notifyBackupMessage(
                    err.localizedMessage ?: if (isEn) "Failed to export backup." else "Gagal membuat backup JSON."
                )
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val isEn = state.preferences.appLanguage == "en"
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(MAX_BACKUP_BYTES + 1)
                    var total = 0
                    while (total < buffer.size) {
                        val read = input.read(buffer, total, buffer.size - total)
                        if (read <= 0) break
                        total += read
                    }
                    if (total > MAX_BACKUP_BYTES) {
                        throw IllegalArgumentException(
                            if (isEn) "Backup file exceeds 5 MB limit." else "Ukuran file backup melebihi batas 5 MB."
                        )
                    }
                    String(buffer, 0, total, Charsets.UTF_8)
                } ?: throw IllegalStateException(
                    if (isEn) "Backup file could not be read." else "File backup tidak dapat dibaca."
                )
            }.onSuccess { rawJson ->
                vm.importLocalBackupJson(rawJson)
            }.onFailure { err ->
                vm.notifyBackupMessage(
                    err.localizedMessage ?: if (isEn) "Failed to read backup file." else "Gagal membaca file backup."
                )
            }
        }
    }

    val triggerExportBackup: () -> Unit = {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        exportBackupLauncher.launch("lucihub_backup_$stamp.json")
    }
    val triggerImportBackup: () -> Unit = {
        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> vm.startRealtimeUpdateChecks()
                Lifecycle.Event.ON_PAUSE -> vm.stopRealtimeUpdateChecks()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.stopRealtimeUpdateChecks()
        }
    }

    LaunchedEffect(vm) {
        vm.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Back press on Jelajah/Pustaka/Profil glides smoothly back to Beranda
    if (overlayRoute == null && pagerState.currentPage != 0) {
        BackHandler { navigateToTab(ScreenRoute.Home) }
    }

    val currentTabRoute = tabRoutes[pagerState.currentPage.coerceIn(0, tabRoutes.lastIndex)]
    val tabFractionProvider = remember(pagerState, tabRoutes) {
        {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, tabRoutes.lastIndex.toFloat())
        }
    }
    ReportDrawnWhen { !showOpeningOverlay || state.sources.isNotEmpty() }

    HalamanTheme(darkTheme = isDarkNow) {
        CompositionLocalProvider(
            LocalAppStrings provides AppStrings.forCode(state.preferences.appLanguage),
            LocalReduceMotion provides reduceMotion
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onBackground,
                    contentWindowInsets = WindowInsets(0),
                    snackbarHost = {
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.padding(
                                bottom = if (overlayRoute is ScreenRoute.Reader) 0.dp else 88.dp
                            )
                        )
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        HorizontalPager(
                            state = pagerState,
                            beyondViewportPageCount = 1,
                            userScrollEnabled = overlayRoute == null,
                            key = { it },
                            modifier = Modifier.fillMaxSize()
                        ) { page ->
                            when (page) {
                                0 -> HomeScreen(
                                    state = state,
                                    isDarkNow = isDarkNow,
                                    onGenreClick = { genre ->
                                        vm.setSingleGenreFilter(genre)
                                        navigateToTab(ScreenRoute.Explorer)
                                    },
                                    onOpenDetail = { id -> overlayRoute = ScreenRoute.Detail(id) },
                                    onResumeReading = { item ->
                                        vm.openReader(item)
                                        overlayRoute = ScreenRoute.Reader(item.id)
                                    },
                                    onToggleFavorite = { vm.toggleFavorite(it) },
                                    onSyncSources = { vm.syncAllSources() },
                                    onGenerateAiRecommendations = { vm.generateRecommendationsWithAi() },
                                    onOpenSettings = { showSettingsSheet = true },
                                    onQuickThemeTap = {
                                        val next = when (state.preferences.themeMode) {
                                            ThemeScheduleMode.AUTO_SCHEDULE -> ThemeScheduleMode.DARK
                                            ThemeScheduleMode.DARK -> ThemeScheduleMode.LIGHT
                                            ThemeScheduleMode.LIGHT -> ThemeScheduleMode.AUTO_SCHEDULE
                                            ThemeScheduleMode.SYSTEM -> ThemeScheduleMode.AUTO_SCHEDULE
                                        }
                                        vm.setThemeMode(next)
                                    },
                                    onToggleLanguage = vm::toggleAppLanguage,
                                    onOpenExplorer = { navigateToTab(ScreenRoute.Explorer) },
                                    onOpenProfile = { navigateToTab(ScreenRoute.Profile) },
                                    onCoverLoadFailed = { item, kind -> vm.recoverSavedItemCover(item, failureKind = kind, allowReplaceCover = true) },
                                    onRequestMissingCovers = vm::enqueueMissingCoverRecovery
                                )

                                1 -> ExplorerScreen(
                                    state = state,
                                    showSourcesSheet = showSourcesSheet,
                                    onOpenSourcesSheet = { showSourcesSheet = true },
                                    onDismissSourcesSheet = { showSourcesSheet = false },
                                    onSearchChange = vm::setSearchQuery,
                                    onToggleSourceFilter = vm::toggleSourceFilter,
                                    onToggleGenreFilter = vm::toggleGenreFilter,
                                    onClearFilters = vm::clearFilters,
                                    onSyncSelected = { selectedIds, targetGenre ->
                                        vm.syncAllSources(
                                            query = "",
                                            selectedSourceIds = selectedIds,
                                            targetGenre = targetGenre
                                        )
                                    },
                                    onTriggerSmartSearch = { q -> vm.triggerSmartGlobalSearch(q) },
                                    onSaveSmartCandidate = { candidate ->
                                        vm.saveSmartSearchCandidate(candidate) { _ -> }
                                    },
                                    onSaveSmartCandidateAndOpen = { candidate ->
                                        vm.saveSmartSearchCandidate(candidate) { savedId ->
                                            overlayRoute = ScreenRoute.Detail(savedId)
                                        }
                                    },
                                    onNormalizeGenresAi = vm::normalizeGenresWithAi,
                                    onOpenDuplicateReview = vm::openDuplicateReview,
                                    onToggleLanguage = vm::toggleAppLanguage,
                                    onRestoreDefaultSources = vm::restoreDefaultSources,
                                    onOpenDetail = { id -> overlayRoute = ScreenRoute.Detail(id) },
                                    onToggleFavorite = vm::toggleFavorite,
                                    onSaveManhwa = vm::saveManhwa,
                                    onDeleteManhwa = vm::deleteManhwa,
                                    onToggleSourceEnabled = vm::toggleSourceEnabled,
                                    onRemoveRecentSearch = vm::removeRecentSearch,
                                    onClearRecentSearches = vm::clearRecentSearches,
                                    onRequestFetchConfirmation = { vm.syncAllSources() },
                                    onRequestFetchNewWithGenre = { genre -> vm.syncAllSources(targetGenre = genre) },
                                    onReloadSavedReadings = vm::reloadSavedReadings,
                                    onDeleteAllReadings = vm::deleteAllReadings,
                                    onImportSeriesUrl = { url, onComplete ->
                                        vm.importSeriesFromUrl(url) { res ->
                                            res.onSuccess { savedId ->
                                                overlayRoute = ScreenRoute.Detail(savedId)
                                            }
                                            onComplete(res)
                                        }
                                    },
                                    onCoverLoadFailed = { item, kind -> vm.recoverSavedItemCover(item, failureKind = kind, allowReplaceCover = true) },
                                    onRequestMissingCovers = vm::enqueueMissingCoverRecovery,
                                    onResetSourcePagination = { srcId, genre -> vm.resetSourcePagination(srcId, genre) },
                                    onSelectActiveFetchSource = vm::setActiveFetchSource,
                                    onOpenBrowseCatalog = {
                                        vm.openBrowseCatalog()
                                        overlayRoute = ScreenRoute.BrowseCatalog
                                    }
                                )

                                2 -> LibraryScreen(
                                    state = state,
                                    onOpenDetail = { id -> overlayRoute = ScreenRoute.Detail(id) },
                                    onOpenReader = { manhwaId, chapId ->
                                        val item = state.library.firstOrNull { it.id == manhwaId }
                                        if (item != null) {
                                            vm.openReader(item, chapId)
                                            overlayRoute = ScreenRoute.Reader(manhwaId, chapId)
                                        } else {
                                            overlayRoute = ScreenRoute.Detail(manhwaId)
                                        }
                                    },
                                    onDeleteBookmark = vm::deleteBookmark,
                                    onDeleteOffline = vm::deleteOfflineChapter,
                                    onSyncAll = { vm.syncAllSources() },
                                    onToggleLanguage = vm::toggleAppLanguage,
                                    onDeleteAllReadings = vm::deleteAllReadings
                                )

                                3 -> ProfileScreen(
                                    state = state,
                                    currentUid = uid,
                                    onOpenSettings = { showSettingsSheet = true },
                                    isGuest = isGuest,
                                    onSignInWithGoogle = {},
                                    onToggleLanguage = vm::toggleAppLanguage,
                                    firebaseState = null,
                                    appVersionLabel = appVersionLabel,
                                    onRetryFirebaseInit = {},
                                    onSyncCloudNow = {},
                                    onExportBackup = triggerExportBackup,
                                    onImportBackup = triggerImportBackup,
                                    onUpdateDisplayName = vm::updateDisplayName
                                )
                            }
                        }

                        AnimatedContent(
                            targetState = overlayRoute,
                            transitionSpec = {
                                if (targetState != null) {
                                    MotionTokens.iosPushTransition(reduceMotion = reduceMotion)
                                } else {
                                    MotionTokens.iosPopTransition(reduceMotion = reduceMotion)
                                }
                            },
                            contentKey = { route ->
                                when (route) {
                                    null -> "tabs_visible"
                                    ScreenRoute.BrowseCatalog -> "browse_catalog"
                                    is ScreenRoute.Detail -> "detail_${route.manhwaId}"
                                    is ScreenRoute.Reader -> "reader_${route.manhwaId}"
                                    else -> "tabs_visible"
                                }
                            },
                            label = "overlayRouteTransition",
                            modifier = Modifier.fillMaxSize()
                        ) { route ->
                            when (route) {
                                ScreenRoute.BrowseCatalog -> {
                                    CatalogBrowseScreen(
                                        browseState = browseState,
                                        onBack = { overlayRoute = null },
                                        onUpdateFilter = vm::updateBrowseFilter,
                                        onRefresh = vm::refreshBrowseCatalog,
                                        onLoadMore = vm::loadMoreBrowse,
                                        onRetrySource = vm::retryBrowseSource,
                                        onSaveVariant = { groupKey, title, variant ->
                                            vm.saveBrowseVariantToLibrary(groupKey, title, variant)
                                        },
                                        onReadVariant = { groupKey, title, variant ->
                                            vm.saveBrowseVariantToLibrary(groupKey, title, variant) { savedId ->
                                                overlayRoute = ScreenRoute.Detail(savedId)
                                            }
                                        }
                                    )
                                }

                                is ScreenRoute.Detail -> {
                                    val manhwa = state.library.firstOrNull { it.id == route.manhwaId }
                                    if (manhwa == null) {
                                        LaunchedEffect(route.manhwaId) {
                                            delay(2500L)
                                            if (state.library.none { it.id == route.manhwaId } &&
                                                overlayRoute is ScreenRoute.Detail &&
                                                (overlayRoute as ScreenRoute.Detail).manhwaId == route.manhwaId
                                            ) {
                                                overlayRoute = null
                                            }
                                        }
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator()
                                        }
                                    } else {
                                        DetailScreen(
                                            manhwa = manhwa,
                                            chapters = detailChapters,
                                            resumePos = detailResume,
                                            onBack = { overlayRoute = null },
                                            onLoadDetail = vm::loadDetail,
                                            onToggleFavorite = vm::toggleFavorite,
                                            onStartOrResumeReader = { item, chapId ->
                                                vm.openReader(item, chapId)
                                                overlayRoute = ScreenRoute.Reader(item.id, chapId)
                                            },
                                            onDownloadChapter = vm::downloadChapterOffline,
                                            onDeleteManhwa = vm::deleteManhwa,
                                            pageSize = state.preferences.chapterPageSize,
                                            onPageSizeChange = vm::setChapterPageSize,
                                            chaptersLoading = state.detailChaptersLoading,
                                            batchDownload = state.batchDownload,
                                            onDownloadChaptersBatch = vm::downloadChaptersBatch,
                                            onCancelBatchDownload = vm::cancelBatchDownload,
                                            onUpdateReadingStatus = vm::updateReadingStatus,
                                            hydratedSynopsis = hydratedSynopsis,
                                            synopsisLoading = detailSynopsisLoading,
                                            onReloadDetail = { vm.loadDetail(it, forceRefresh = true) },
                                            cachedAtMillis = detailChaptersCachedAt,
                                            chapterStatus = detailChapterStatus,
                                            onCoverLoadFailed = vm::onDetailCoverLoadFailed
                                        )
                                    }
                                }

                                is ScreenRoute.Reader -> {
                                    ReaderScreen(
                                        readerState = readerState,
                                        prefs = state.preferences,
                                        onBack = { overlayRoute = ScreenRoute.Detail(route.manhwaId) },
                                        onPageChanged = vm::updateReaderPage,
                                        onSwitchChapter = vm::switchReaderChapter,
                                        onBookmarkPage = vm::bookmarkCurrentPage,
                                        onExitAndSave = vm::stopReaderTimerAndSave,
                                        onContinuousReadingChange = vm::setContinuousReading,
                                        onAutoScrollSpeedChange = vm::setAutoScrollSpeed,
                                        onProgressLineChange = vm::setProgressLinePosition,
                                        onReadingModeChange = vm::setReadingMode,
                                        onResetReaderSettings = vm::resetReaderSettings,
                                        onReportChapterAccessProof = vm::reportChapterAccessProof
                                    )
                                }

                                else -> Unit
                            }
                        }

                        AnimatedVisibility(
                            visible = overlayRoute == null,
                            enter = if (reduceMotion) {
                                fadeIn(tween(MotionTokens.REDUCED_MS))
                            } else {
                                slideInVertically(MotionTokens.iosFluidSpring()) { it } + fadeIn(tween(MotionTokens.QUICK_MS))
                            },
                            exit = if (reduceMotion) {
                                fadeOut(tween(MotionTokens.REDUCED_MS))
                            } else {
                                slideOutVertically(MotionTokens.iosSpring()) { it } + fadeOut(tween(MotionTokens.INSTANT_MS))
                            },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        ) {
                            FloatingBottomNavBar(
                                currentRoute = currentTabRoute,
                                selectedTabFractionProvider = tabFractionProvider,
                                onNavigate = navigateToTab
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showOpeningOverlay,
                    enter = EnterTransition.None,
                    exit = if (reduceMotion) {
                        fadeOut(tween(MotionTokens.REDUCED_MS))
                    } else {
                        fadeOut(tween(320)) + scaleOut(
                            targetScale = 1.04f,
                            animationSpec = tween(320)
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                ) {
                    OpeningTransitionOverlay(
                        onComplete = { showOpeningOverlay = false },
                        appVersionLabel = appVersionLabel,
                        isEn = state.preferences.appLanguage == "en"
                    )
                }
            }

            if (showSettingsSheet) {
                val lastCheckLabel = remember(state.lastUpdateCheckMillis) {
                    if (state.lastUpdateCheckMillis <= 0L) null
                    else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.lastUpdateCheckMillis))
                }
                SettingsBottomSheet(
                    prefs = state.preferences,
                    onDismiss = { showSettingsSheet = false },
                    onThemeModeChange = vm::setThemeMode,
                    onScheduleHoursChange = vm::setScheduleHours,
                    onFontSizeChange = vm::setFontSize,
                    onSurfaceModeChange = vm::setReaderSurface,
                    onHideControlsOnScrollChange = vm::setHideControlsOnScroll,
                    onSignOut = {},
                    isGuest = isGuest,
                    onSignInWithGoogle = {},
                    onToggleLanguage = vm::toggleAppLanguage,
                    isCheckingUpdate = state.isCheckingUpdate,
                    updateStatusMessage = state.updateStatusMessage,
                    onCheckForUpdate = { vm.checkForAppUpdate(silentIfCurrent = false) },
                    realtimeRepoSlug = BuildConfig.GITHUB_RELEASES_REPO,
                    lastUpdateCheckLabel = lastCheckLabel,
                    firebaseState = null,
                    appVersionLabel = appVersionLabel,
                    onRetryFirebaseInit = {},
                    onSyncCloudNow = {},
                    onExportBackup = triggerExportBackup,
                    onImportBackup = triggerImportBackup,
                    lastSyncDiagnostics = lastSyncDiagnostics,
                    sources = state.sources,
                    liveProbeResult = liveProbeResult,
                    onRunLiveSourceTest = vm::runLiveSourceDiagnostic,
                    onOpenSourceWebView = { src -> probeWebViewSource = src },
                    onLowPerformanceModeChange = vm::setLowPerformanceMode,
                    onReducedMotionModeChange = vm::setReducedMotionMode
                )
            }

            probeWebViewSource?.let { src ->
                val targetUrl = liveProbeResult?.takeIf { it.sourceId == src.id }
                    ?.testedChapterUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: src.baseUrl
                SourceVerificationWebViewDialog(
                    sourceName = src.name,
                    targetUrl = targetUrl,
                    onDismiss = { probeWebViewSource = null },
                    onVerifiedAndRetry = {
                        probeWebViewSource = null
                        vm.runLiveSourceDiagnostic(src)
                    }
                )
            }

            state.pendingFetch?.let { req ->
                FetchConfirmationDialog(
                    request = req,
                    onConfirm = vm::confirmPendingFetch,
                    onDismiss = vm::dismissFetchConfirmation,
                    onResetSourcePagination = { srcId, genre -> vm.resetSourcePagination(srcId, genre) },
                    onResetAllPagination = vm::resetAllPagination
                )
            }

            state.bulkGetSummary?.let { summary ->
                BulkGetResultDialog(
                    summary = summary,
                    onDismiss = { vm.dismissBulkGetPopup(openDuplicatesIfPending = true) },
                    onReviewDuplicates = vm::openDuplicateReview,
                    onRetry = {
                        val retryGenre = summary.targetGenre
                        vm.dismissBulkGetPopup(openDuplicatesIfPending = false)
                        vm.syncAllSources(targetGenre = retryGenre)
                    },
                    onOpenSources = {
                        vm.dismissBulkGetPopup(openDuplicatesIfPending = false)
                        navigateToTab(ScreenRoute.Explorer)
                        showSourcesSheet = true
                    },
                    onResetSourcePagination = { sourceId, genre ->
                        vm.dismissBulkGetPopup(openDuplicatesIfPending = false)
                        vm.resetSourcePagination(sourceId, genre)
                    },
                    availableSources = state.sources,
                    activeFetchSourceId = state.preferences.activeFetchSourceId,
                    preferences = state.preferences,
                    onSelectActiveFetchSource = vm::setActiveFetchSource,
                    onFetchFromSource = { sourceId, genre ->
                        vm.dismissBulkGetPopup(openDuplicatesIfPending = false)
                        vm.setActiveFetchSource(sourceId)
                        vm.syncAllSources(selectedSourceIds = setOf(sourceId), targetGenre = genre)
                    }
                )
            }

            if (state.showDuplicateReview && state.pendingDuplicates.isNotEmpty()) {
                DuplicateReviewSheet(
                    groups = state.pendingDuplicates,
                    onDismiss = vm::dismissDuplicateReview,
                    onResolve = vm::resolveDuplicates
                )
            }

            state.availableUpdate?.let { updateInfo ->
                UpdateAvailableDialog(
                    info = updateInfo,
                    onDismiss = vm::dismissUpdateNotice,
                    onDownload = {
                        // Browser download launched safely via LocalUriHandler inside UpdateAvailableDialog
                    }
                )
            }
        }
    }
}
