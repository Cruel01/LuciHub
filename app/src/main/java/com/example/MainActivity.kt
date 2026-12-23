package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.configureAppCheck
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.ThemeScheduleMode
import com.example.ui.components.FloatingBottomNavBar
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.signOutUser
import com.example.ui.theme.HalamanTheme
import com.example.ui.theme.shouldUseDarkTheme
import com.example.viewmodel.HalamanViewModel
import com.example.viewmodel.ScreenRoute
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            HalamanRoot(application = application)
        }
    }
}

@Composable
private fun HalamanRoot(application: Application) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    val systemDark = isSystemInDarkTheme()

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    if (currentUser == null) {
        HalamanTheme(darkTheme = systemDark) {
            AuthScreen(
                onAuthSuccess = { currentUser = Firebase.auth.currentUser }
            )
        }
    } else {
        val uid = currentUser!!.uid
        key(uid) {
            HalamanAuthenticatedApp(
                uid = uid,
                application = application,
                systemDark = systemDark
            )
        }
    }
}

@Composable
private fun HalamanAuthenticatedApp(
    uid: String,
    application: Application,
    systemDark: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val vm: HalamanViewModel = viewModel(
        key = uid,
        factory = HalamanViewModel.Factory(uid, application)
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val detailChapters by vm.detailChapters.collectAsStateWithLifecycle()
    val detailResume by vm.detailResume.collectAsStateWithLifecycle()
    val readerState by vm.readerState.collectAsStateWithLifecycle()

    val isDarkNow = shouldUseDarkTheme(state.preferences, systemDark)
    var currentRoute by remember { mutableStateOf<ScreenRoute>(ScreenRoute.Home) }
    var previousTabRoute by remember { mutableStateOf<ScreenRoute>(ScreenRoute.Home) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(vm) {
        vm.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Sub-screen back handling to previous tab
    if (currentRoute is ScreenRoute.Explorer || currentRoute is ScreenRoute.Library || currentRoute is ScreenRoute.Profile) {
        BackHandler { currentRoute = ScreenRoute.Home }
    }

    HalamanTheme(darkTheme = isDarkNow) {
        Scaffold(
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (currentRoute is ScreenRoute.Reader) 0.dp else 88.dp)
                )
            }
        ) { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                when (val route = currentRoute) {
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
                            onOpenExplorer = { currentRoute = ScreenRoute.Explorer }
                        )
                    }

                    is ScreenRoute.Explorer -> {
                        previousTabRoute = ScreenRoute.Explorer
                        ExplorerScreen(
                            state = state,
                            onSearchChange = vm::setSearchQuery,
                            onToggleSourceFilter = vm::toggleSourceFilter,
                            onToggleGenreFilter = vm::toggleGenreFilter,
                            onClearFilters = vm::clearFilters,
                            onSyncAll = { vm.syncAllSources(state.searchQuery) },
                            onNormalizeGenresAi = vm::normalizeGenresWithAi,
                            onOpenDetail = { id -> currentRoute = ScreenRoute.Detail(id) },
                            onToggleFavorite = vm::toggleFavorite,
                            onSaveManhwa = vm::saveManhwa,
                            onDeleteManhwa = vm::deleteManhwa,
                            onSaveSource = vm::saveSource,
                            onToggleSourceEnabled = vm::toggleSourceEnabled,
                            onDeleteSource = vm::deleteSource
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
                            onSyncAll = { vm.syncAllSources() }
                        )
                    }

                    is ScreenRoute.Profile -> {
                        previousTabRoute = ScreenRoute.Profile
                        ProfileScreen(
                            state = state,
                            currentUid = uid,
                            onOpenSettings = { showSettingsSheet = true }
                        )
                    }

                    is ScreenRoute.Detail -> {
                        val manhwa = state.library.firstOrNull { it.id == route.manhwaId }
                        if (manhwa == null) {
                            currentRoute = previousTabRoute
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
                                onDeleteManhwa = vm::deleteManhwa
                            )
                        }
                    }

                    is ScreenRoute.Reader -> {
                        ReaderScreen(
                            readerState = readerState,
                            prefs = state.preferences,
                            appIsDark = isDarkNow,
                            onBack = { currentRoute = ScreenRoute.Detail(route.manhwaId) },
                            onPageChanged = vm::updateReaderPage,
                            onFontSizeDelta = vm::adjustFontSize,
                            onCycleSurface = {
                                val next = when (state.preferences.readerSurfaceMode) {
                                    ReaderSurfaceMode.FOLLOW_APP -> ReaderSurfaceMode.WARM_CREAM
                                    ReaderSurfaceMode.WARM_CREAM -> ReaderSurfaceMode.SEPIA
                                    ReaderSurfaceMode.SEPIA -> ReaderSurfaceMode.DARK
                                    ReaderSurfaceMode.DARK -> ReaderSurfaceMode.FOLLOW_APP
                                }
                                vm.setReaderSurface(next)
                            },
                            onSwitchChapter = vm::switchReaderChapter,
                            onBookmarkPage = vm::bookmarkCurrentPage,
                            onExitAndSave = vm::stopReaderTimerAndSave
                        )
                    }
                }

                // Show floating bottom nav bar on the 4 main tabs only
                val showNavBar = currentRoute is ScreenRoute.Home ||
                    currentRoute is ScreenRoute.Explorer ||
                    currentRoute is ScreenRoute.Library ||
                    currentRoute is ScreenRoute.Profile

                if (showNavBar) {
                    FloatingBottomNavBar(
                        currentRoute = currentRoute,
                        onNavigate = { dest -> currentRoute = dest },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }

        if (showSettingsSheet) {
            SettingsBottomSheet(
                prefs = state.preferences,
                onDismiss = { showSettingsSheet = false },
                onThemeModeChange = vm::setThemeMode,
                onScheduleHoursChange = vm::setScheduleHours,
                onFontSizeChange = vm::setFontSize,
                onSurfaceModeChange = vm::setReaderSurface,
                onHideControlsOnScrollChange = vm::setHideControlsOnScroll,
                onSignOut = {
                    signOutUser(credentialManager, scope)
                }
            )
        }
    }
}
