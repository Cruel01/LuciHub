package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.core.AppStrings
import com.example.core.FirebaseState
import com.example.core.LocalAppStrings
import com.example.core.NetworkImageLoader
import com.example.core.configureAppCheck
import com.example.core.getFirebaseAuthOrNull
import com.example.core.resolveFirebaseState
import com.example.data.backup.MAX_BACKUP_BYTES
import com.example.data.model.ManhwaSource
import com.example.data.model.ProgressLinePosition
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.ThemeScheduleMode
import com.example.data.preferences.ReaderPreferencesRepository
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
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.onGoogleSignInClicked
import com.example.ui.screens.signOutUser
import com.example.ui.theme.HalamanTheme
import com.example.ui.theme.shouldUseDarkTheme
import com.example.viewmodel.HalamanViewModel
import com.example.viewmodel.ScreenRoute
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)
        NetworkImageLoader.ensureInstalled(applicationContext)

        enableEdgeToEdge()
        setContent {
            HalamanRoot(application = application)
        }
    }
}

@Composable
private fun HalamanRoot(application: Application) {
    val prefsRepo = remember(application) { ReaderPreferencesRepository(application.applicationContext) }
    val isGuestMode by prefsRepo.guestModeFlow.collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    var firebaseState by remember(application) { mutableStateOf(resolveFirebaseState(application)) }
    val firebaseAuth = remember(firebaseState.isReady) {
        if (firebaseState.isReady) getFirebaseAuthOrNull(application) else null
    }
    val retryFirebaseInit: () -> Unit = {
        val next = resolveFirebaseState(application)
        firebaseState = next
        if (next.isReady) {
            runCatching { configureAppCheck(application, null) }
        }
    }
    var currentUser by remember(firebaseAuth) {
        mutableStateOf(runCatching { firebaseAuth?.currentUser }.getOrNull())
    }
    val systemDark = isSystemInDarkTheme()
    val appVersionLabel = remember { "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" }

    DisposableEffect(firebaseAuth) {
        if (firebaseAuth == null) {
            return@DisposableEffect onDispose {}
        }
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        runCatching { firebaseAuth.addAuthStateListener(listener) }
        onDispose {
            runCatching { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    when {
        currentUser != null -> {
            val uid = currentUser!!.uid
            key(uid) {
                HalamanAuthenticatedApp(
                    uid = uid,
                    isGuest = false,
                    application = application,
                    systemDark = systemDark,
                    firebaseState = firebaseState,
                    appVersionLabel = appVersionLabel,
                    onRetryFirebaseInit = retryFirebaseInit,
                    onGoogleUpgradeSuccess = {
                        currentUser = runCatching { firebaseAuth?.currentUser }.getOrNull()
                        scope.launch { prefsRepo.setGuestMode(false) }
                    },
                    onGuestSignOut = {
                        scope.launch { prefsRepo.setGuestMode(false) }
                    }
                )
            }
        }

        isGuestMode -> {
            key("guest_local") {
                HalamanAuthenticatedApp(
                    uid = "guest_local",
                    isGuest = true,
                    application = application,
                    systemDark = systemDark,
                    firebaseState = firebaseState,
                    appVersionLabel = appVersionLabel,
                    onRetryFirebaseInit = retryFirebaseInit,
                    onGoogleUpgradeSuccess = {
                        currentUser = runCatching { firebaseAuth?.currentUser }.getOrNull()
                        scope.launch { prefsRepo.setGuestMode(false) }
                    },
                    onGuestSignOut = {
                        scope.launch { prefsRepo.setGuestMode(false) }
                    }
                )
            }
        }

        else -> {
            HalamanTheme(darkTheme = systemDark) {
                AuthScreen(
                    onAuthSuccess = {
                        currentUser = runCatching { firebaseAuth?.currentUser }.getOrNull()
                        scope.launch { prefsRepo.setGuestMode(false) }
                    },
                    onContinueAsGuest = {
                        scope.launch { prefsRepo.setGuestMode(true) }
                    },
                    firebaseState = firebaseState,
                    appVersionLabel = appVersionLabel
                )
            }
        }
    }
}

@Composable
private fun HalamanAuthenticatedApp(
    uid: String,
    isGuest: Boolean,
    application: Application,
    systemDark: Boolean,
    firebaseState: FirebaseState,
    appVersionLabel: String,
    onRetryFirebaseInit: () -> Unit,
    onGoogleUpgradeSuccess: () -> Unit,
    onGuestSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val vm: HalamanViewModel = viewModel(
        key = uid,
        factory = HalamanViewModel.Factory(uid, application, isGuest = isGuest)
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val detailChapters by vm.detailChapters.collectAsStateWithLifecycle()
    val detailResume by vm.detailResume.collectAsStateWithLifecycle()
    val hydratedSynopsis by vm.hydratedDetailSynopsis.collectAsStateWithLifecycle()
    val detailSynopsisLoading by vm.detailSynopsisLoading.collectAsStateWithLifecycle()
    val readerState by vm.readerState.collectAsStateWithLifecycle()
    val lastSyncDiagnostics by vm.lastSyncDiagnostics.collectAsStateWithLifecycle()
    val liveProbeResult by vm.liveProbeResult.collectAsStateWithLifecycle()

    val isDarkNow = shouldUseDarkTheme(state.preferences, systemDark)
    var currentRoute by remember { mutableStateOf<ScreenRoute>(ScreenRoute.Home) }
    var previousTabRoute by remember { mutableStateOf<ScreenRoute>(ScreenRoute.Home) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showSourcesSheet by remember { mutableStateOf(false) }
    var probeWebViewSource by remember { mutableStateOf<ManhwaSource?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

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
                    } ?: throw IllegalStateException("Tidak dapat membuka lokasi file.")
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
                } ?: throw IllegalStateException("File backup tidak dapat dibaca.")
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
    val triggerRetryFirebase: () -> Unit = {
        onRetryFirebaseInit()
        val refreshed = resolveFirebaseState(application)
        val isEn = state.preferences.appLanguage == "en"
        vm.notifyBackupMessage(
            if (refreshed.isReady) {
                if (isEn) "Firebase connected and ready." else "Firebase siap digunakan."
            } else {
                refreshed.detail.ifBlank {
                    if (isEn) "Firebase is still unavailable on this build." else "Firebase masih belum tersedia di build ini."
                }
            }
        )
    }

    val triggerGoogleSignIn: () -> Unit = {
        onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onGoogleUpgradeSuccess,
            onAuthError = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
            scope = scope
        )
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

    // Sub-screen back handling to previous tab
    if (currentRoute is ScreenRoute.Explorer || currentRoute is ScreenRoute.Library || currentRoute is ScreenRoute.Profile) {
        BackHandler { currentRoute = ScreenRoute.Home }
    }

    val systemReduceMotion = remember(context) { isSystemReduceMotionEnabled(context) }
    val reduceMotion = systemReduceMotion || state.preferences.reducedMotionMode

    HalamanTheme(darkTheme = isDarkNow) {
        CompositionLocalProvider(
            LocalAppStrings provides AppStrings.forCode(state.preferences.appLanguage),
            LocalReduceMotion provides reduceMotion
        ) {
            Scaffold(
                contentWindowInsets = WindowInsets(0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(bottom = if (currentRoute is ScreenRoute.Reader) 0.dp else 88.dp)
                    )
                }
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    AnimatedContent(
                        targetState = currentRoute,
                        transitionSpec = {
                            val tabOrder: (ScreenRoute) -> Int = { r ->
                                when (r) {
                                    is ScreenRoute.Home -> 0
                                    is ScreenRoute.Explorer -> 1
                                    is ScreenRoute.Library -> 2
                                    is ScreenRoute.Profile -> 3
                                    else -> -1
                                }
                            }
                            val fromTab = tabOrder(initialState)
                            val toTab = tabOrder(targetState)
                            if (fromTab >= 0 && toTab >= 0 && fromTab != toTab) {
                                MotionTokens.tabTransition(forward = toTab > fromTab, reduceMotion = reduceMotion)
                            } else if (targetState is ScreenRoute.Detail || targetState is ScreenRoute.Reader) {
                                MotionTokens.iosPushTransition(reduceMotion = reduceMotion)
                            } else if (initialState is ScreenRoute.Detail || initialState is ScreenRoute.Reader) {
                                MotionTokens.iosPopTransition(reduceMotion = reduceMotion)
                            } else {
                                fadeIn(tween(MotionTokens.REDUCED_MS)) togetherWith fadeOut(tween(MotionTokens.REDUCED_MS))
                            }
                        },
                        contentKey = { route ->
                            when (route) {
                                is ScreenRoute.Home -> "home"
                                is ScreenRoute.Explorer -> "explorer"
                                is ScreenRoute.Library -> "library"
                                is ScreenRoute.Profile -> "profile"
                                is ScreenRoute.Detail -> "detail_${route.manhwaId}"
                                is ScreenRoute.Reader -> "reader_${route.manhwaId}"
                            }
                        },
                        label = "screenRouteTransition",
                        modifier = Modifier.fillMaxSize()
                    ) { route ->
                        when (route) {
                        is ScreenRoute.Home -> {
                            previousTabRoute = ScreenRoute.Home
                            HomeScreen(
                                state = state,
                                isDarkNow = isDarkNow,
                                onGenreClick = { genre ->
                                    vm.setSingleGenreFilter(genre)
                                    currentRoute = ScreenRoute.Explorer
                                },
                                onOpenDetail = { id -> currentRoute = ScreenRoute.Detail(id) },
                                onResumeReading = { item ->
                                    vm.openReader(item)
                                    currentRoute = ScreenRoute.Reader(item.id)
                                },
                                onToggleFavorite = { vm.toggleFavorite(it) },
                                onSyncSources = { vm.requestFetchConfirmation() },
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
                                onOpenExplorer = { currentRoute = ScreenRoute.Explorer }
                            )
                        }

                        is ScreenRoute.Explorer -> {
                            previousTabRoute = ScreenRoute.Explorer
                            ExplorerScreen(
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
                                        currentRoute = ScreenRoute.Detail(savedId)
                                    }
                                },
                                onNormalizeGenresAi = vm::normalizeGenresWithAi,
                                onOpenDuplicateReview = vm::openDuplicateReview,
                                onToggleLanguage = vm::toggleAppLanguage,
                                onRestoreDefaultSources = vm::restoreDefaultSources,
                                onOpenDetail = { id -> currentRoute = ScreenRoute.Detail(id) },
                                onToggleFavorite = vm::toggleFavorite,
                                onSaveManhwa = vm::saveManhwa,
                                onDeleteManhwa = vm::deleteManhwa,
                                onToggleSourceEnabled = vm::toggleSourceEnabled,
                                onRemoveRecentSearch = vm::removeRecentSearch,
                                onClearRecentSearches = vm::clearRecentSearches,
                                onRequestFetchConfirmation = { vm.requestFetchConfirmation() },
                                onRequestFetchNewWithGenre = { genre -> vm.requestFetchConfirmation(targetGenre = genre) },
                                onReloadSavedReadings = vm::reloadSavedReadings,
                                onDeleteAllReadings = vm::deleteAllReadings,
                                onImportSeriesUrl = { url, onComplete ->
                                    vm.importSeriesFromUrl(url) { res ->
                                        res.onSuccess { savedId ->
                                            currentRoute = ScreenRoute.Detail(savedId)
                                        }
                                        onComplete(res)
                                    }
                                }
                            )
                        }

                        is ScreenRoute.Library -> {
                            previousTabRoute = ScreenRoute.Library
                            LibraryScreen(
                                state = state,
                                onOpenDetail = { id -> currentRoute = ScreenRoute.Detail(id) },
                                onOpenReader = { manhwaId, chapId ->
                                    val item = state.library.firstOrNull { it.id == manhwaId }
                                    if (item != null) {
                                        vm.openReader(item, chapId)
                                        currentRoute = ScreenRoute.Reader(manhwaId, chapId)
                                    } else {
                                        currentRoute = ScreenRoute.Detail(manhwaId)
                                    }
                                },
                                onDeleteBookmark = vm::deleteBookmark,
                                onDeleteOffline = vm::deleteOfflineChapter,
                                onSyncAll = { vm.requestFetchConfirmation() },
                                onToggleLanguage = vm::toggleAppLanguage,
                                onDeleteAllReadings = vm::deleteAllReadings
                            )
                        }

                        is ScreenRoute.Profile -> {
                            previousTabRoute = ScreenRoute.Profile
                            ProfileScreen(
                                state = state,
                                currentUid = uid,
                                onOpenSettings = { showSettingsSheet = true },
                                isGuest = isGuest,
                                onSignInWithGoogle = triggerGoogleSignIn,
                                onToggleLanguage = vm::toggleAppLanguage,
                                firebaseState = firebaseState,
                                appVersionLabel = appVersionLabel,
                                onRetryFirebaseInit = triggerRetryFirebase,
                                onSyncCloudNow = vm::syncCloudDataNow,
                                onExportBackup = triggerExportBackup,
                                onImportBackup = triggerImportBackup
                            )
                        }

                        is ScreenRoute.Detail -> {
                            val manhwa = state.library.firstOrNull { it.id == route.manhwaId }
                            if (manhwa == null) {
                                LaunchedEffect(route.manhwaId) {
                                    delay(2500L)
                                    if (state.library.none { it.id == route.manhwaId } &&
                                        currentRoute is ScreenRoute.Detail &&
                                        (currentRoute as ScreenRoute.Detail).manhwaId == route.manhwaId
                                    ) {
                                        currentRoute = previousTabRoute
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
                                    onBack = { currentRoute = previousTabRoute },
                                    onLoadDetail = vm::loadDetail,
                                    onToggleFavorite = vm::toggleFavorite,
                                    onStartOrResumeReader = { item, chapId ->
                                        vm.openReader(item, chapId)
                                        currentRoute = ScreenRoute.Reader(item.id, chapId)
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
                                    synopsisLoading = detailSynopsisLoading
                                )
                            }
                        }

                        is ScreenRoute.Reader -> {
                            ReaderScreen(
                                readerState = readerState,
                                prefs = state.preferences,
                                onBack = { currentRoute = ScreenRoute.Detail(route.manhwaId) },
                                onPageChanged = vm::updateReaderPage,
                                onSwitchChapter = vm::switchReaderChapter,
                                onBookmarkPage = vm::bookmarkCurrentPage,
                                onExitAndSave = vm::stopReaderTimerAndSave,
                                onContinuousReadingChange = vm::setContinuousReading,
                                onAutoScrollSpeedChange = vm::setAutoScrollSpeed,
                                onProgressLineChange = vm::setProgressLinePosition,
                                onReadingModeChange = vm::setReadingMode,
                                onResetReaderSettings = vm::resetReaderSettings
                            )
                        }
                        }
                    }

                    // Show floating bottom nav bar on the 4 main tabs only (smooth slide/fade)
                    val showNavBar = currentRoute is ScreenRoute.Home ||
                        currentRoute is ScreenRoute.Explorer ||
                        currentRoute is ScreenRoute.Library ||
                        currentRoute is ScreenRoute.Profile

                    AnimatedVisibility(
                        visible = showNavBar,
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
                            currentRoute = currentRoute,
                            onNavigate = { dest -> currentRoute = dest }
                        )
                    }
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
                    onSignOut = {
                        if (isGuest) {
                            onGuestSignOut()
                        } else {
                            signOutUser(credentialManager, scope)
                        }
                    },
                    isGuest = isGuest,
                    onSignInWithGoogle = triggerGoogleSignIn,
                    onToggleLanguage = vm::toggleAppLanguage,
                    isCheckingUpdate = state.isCheckingUpdate,
                    updateStatusMessage = state.updateStatusMessage,
                    onCheckForUpdate = { vm.checkForAppUpdate(silentIfCurrent = false) },
                    realtimeRepoSlug = BuildConfig.GITHUB_RELEASES_REPO,
                    lastUpdateCheckLabel = lastCheckLabel,
                    firebaseState = firebaseState,
                    appVersionLabel = appVersionLabel,
                    onRetryFirebaseInit = triggerRetryFirebase,
                    onSyncCloudNow = vm::syncCloudDataNow,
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
                    onDismiss = vm::dismissFetchConfirmation
                )
            }

            state.bulkGetSummary?.let { summary ->
                BulkGetResultDialog(
                    summary = summary,
                    onDismiss = { vm.dismissBulkGetPopup(openDuplicatesIfPending = true) },
                    onReviewDuplicates = vm::openDuplicateReview,
                    onRetry = {
                        vm.dismissBulkGetPopup(openDuplicatesIfPending = false)
                        vm.requestFetchConfirmation()
                    },
                    onOpenSources = {
                        vm.dismissBulkGetPopup(openDuplicatesIfPending = false)
                        currentRoute = ScreenRoute.Explorer
                        showSourcesSheet = true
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
