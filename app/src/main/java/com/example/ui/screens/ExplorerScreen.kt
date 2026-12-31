package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import com.example.core.LocalAppStrings
import com.example.core.formatRelativeTime
import com.example.data.model.AdapterType
import com.example.data.model.CanonicalGenres
import com.example.data.model.ChapterCountKind
import com.example.data.model.CursorPairKey
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReloadScopeMode
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.SourceCursorStorageState
import com.example.data.model.SourceWaveStatus
import com.example.data.model.formatSourceResumeShortLabel
import com.example.data.model.resolveSingleActiveFetchSource
import com.example.data.model.resolveSourceResumePageNumber
import com.example.data.model.TitleMatchHelper
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.formatChapterCountLabel
import com.example.data.network.MangaRouteParser
import java.net.URI
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import com.example.ui.components.DeleteAllReadingsDialog
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.FloatingTopBarSurface
import com.example.ui.components.GlobeLanguageButton
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.MotionTokens
import com.example.ui.components.ReloadExistingDialog
import com.example.ui.components.QuickPlusButton
import androidx.compose.material.icons.rounded.Link
import androidx.compose.foundation.layout.heightIn
import com.example.core.WebViewCookieBridge
import com.example.ui.components.ImportSeriesByUrlDialog
import com.example.ui.components.IosSwitch
import com.example.ui.components.SourceBadgePill
import com.example.ui.components.SourceVerificationWebViewDialog
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic
import com.example.ui.components.staggeredEntrance
import com.example.viewmodel.HalamanUiState

@Composable
fun ExplorerScreen(
    state: HalamanUiState,
    showSourcesSheet: Boolean,
    onOpenSourcesSheet: () -> Unit,
    onDismissSourcesSheet: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleSourceFilter: (String) -> Unit,
    onToggleGenreFilter: (String) -> Unit,
    onClearFilters: () -> Unit,
    onSyncSelected: (selectedSourceIds: Set<String>, targetGenre: String) -> Unit,
    onTriggerSmartSearch: (String) -> Unit,
    onSaveSmartCandidate: (SmartSearchCandidate) -> Unit,
    onNormalizeGenresAi: () -> Unit,
    onOpenDuplicateReview: () -> Unit,
    onToggleLanguage: () -> Unit,
    onRestoreDefaultSources: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onToggleFavorite: (ManhwaItem) -> Unit,
    onSaveManhwa: (
        existingId: String?, title: String, author: String, synopsis: String, coverUrl: String,
        status: ManhwaStatus, rating: Double, totalChapters: Long, rawTagsCsv: String,
        normalizedGenres: List<String>, sourceName: String, sourceUrl: String
    ) -> Unit,
    onDeleteManhwa: (String) -> Unit,
    onToggleSourceEnabled: (ManhwaSource, Boolean) -> Unit,
    onSaveSmartCandidateAndOpen: (SmartSearchCandidate) -> Unit = onSaveSmartCandidate,
    onRemoveRecentSearch: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit = {},
    onRequestFetchConfirmation: () -> Unit = { onSyncSelected(emptySet(), "") },
    onRequestFetchNewWithGenre: (String) -> Unit = { g -> onSyncSelected(emptySet(), g) },
    onReloadSavedReadings: (ReloadScopeMode, String, String) -> Unit = { _, _, _ -> onRequestFetchConfirmation() },
    onDeleteAllReadings: () -> Unit = {},
    onImportSeriesUrl: (url: String, onComplete: (Result<String>) -> Unit) -> Unit = { _, cb ->
        cb(Result.failure(UnsupportedOperationException("Impor URL belum dihubungkan.")))
    },
    onCoverLoadFailed: (ManhwaItem, com.example.core.ImageFailureKind) -> Unit = { _, _ -> },
    onRequestMissingCovers: (List<ManhwaItem>) -> Unit = {},
    onResetSourcePagination: (sourceId: String, targetGenre: String) -> Unit = { _, _ -> },
    onSelectActiveFetchSource: (sourceId: String) -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val missingCoverIdsKey = remember(state.library) {
        state.library.asSequence()
            .filter { it.coverUrl.isBlank() || com.example.data.network.isValirScanOgCardUrl(it.coverUrl) }
            .take(6)
            .joinToString(",") { it.id }
    }
    LaunchedEffect(missingCoverIdsKey) {
        if (missingCoverIdsKey.isNotBlank()) {
            onRequestMissingCovers(state.library)
        }
    }
    var editingManhwa by remember { mutableStateOf<ManhwaItem?>(null) }
    var showAddManhwaDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var showReloadDialog by remember { mutableStateOf(false) }
    var showFabActionDialog by remember { mutableStateOf(false) }
    var showImportUrlDialog by remember { mutableStateOf(false) }
    var importInitialUrl by remember { mutableStateOf("") }
    var webViewVerifyTarget by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var previewGroup by remember { mutableStateOf<SmartSearchGroup?>(null) }
    var previewInitialCandidateId by remember { mutableStateOf<String?>(null) }
    val sortedSources = remember(state.sources) { curatedBuiltInSources(state.sources) }

    val hasLibraryItems = state.library.isNotEmpty()
    val activeFilterCount = state.selectedSourceFilters.size + state.selectedGenreFilters.size
    // Only show source chips for sources that actually have fetched books
    val fetchedSourceNames = remember(state.library) {
        state.library.flatMap { it.sourceNames }.distinct()
    }
    val savedGenres = remember(state.library) {
        state.library.flatMap { it.effectiveGenres() }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .sorted()
    }

    val filteredLibrary = remember(
        state.library,
        state.searchQuery,
        state.selectedSourceFilters,
        state.selectedGenreFilters
    ) {
        state.library.filter { item ->
            val matchesQuery = TitleMatchHelper.matchesLocalSmartQuery(
                query = state.searchQuery,
                title = item.title,
                altTitles = item.altTitles,
                author = item.author,
                synopsis = item.synopsis
            )
            val matchesSource = state.selectedSourceFilters.isEmpty() ||
                item.sourceNames.any { it in state.selectedSourceFilters }
            val matchesGenre = state.selectedGenreFilters.isEmpty() ||
                state.selectedGenreFilters.all { sel ->
                    item.effectiveGenres().any { it.equals(sel, ignoreCase = true) } ||
                        item.rawTags.any { it.equals(sel, ignoreCase = true) }
                }
            matchesQuery && matchesSource && matchesGenre
        }
    }

    val progressByManhwaId = remember(state.progressList) {
        state.progressList.associateBy { it.manhwaId }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("explorer_lazy_list"),
            contentPadding = PaddingValues(top = statusTop + 84.dp, bottom = navBottom + 168.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Search bar (pill rounded)
            item {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text(strings.explorerSearchPlaceholder) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Hapus pencarian")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(50.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (state.searchQuery.isNotBlank()) {
                                onTriggerSmartSearch(state.searchQuery)
                            }
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .testTag("explorer_search_input")
                )
            }

            // Quick Theme Chips & Recent Search History (shown when search box is empty)
            if (state.searchQuery.isBlank()) {
                if (state.preferences.recentSearches.isNotEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (strings.langCode == "en") "Recent Searches" else "Riwayat Pencarian",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                TextButton(
                                    onClick = onClearRecentSearches,
                                    modifier = Modifier.testTag("explorer_clear_history_button")
                                ) {
                                    Text(
                                        text = if (strings.langCode == "en") "Clear" else "Hapus",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.preferences.recentSearches.forEach { term ->
                                    Surface(
                                        shape = RoundedCornerShape(50.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50.dp))
                                            .clickable {
                                                onSearchChange(term)
                                                onTriggerSmartSearch(term)
                                            }
                                            .testTag("explorer_recent_${term.lowercase().replace(' ', '_')}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = term,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            IconButton(
                                                onClick = { onRemoveRecentSearch(term) },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = "Hapus $term",
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (strings.langCode == "en") "Popular Themes" else "Tema Populer",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(CanonicalGenres.QUICK_DISCOVERY_THEMES) { theme ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        onSearchChange(theme)
                                        onTriggerSmartSearch(theme)
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    label = { Text(theme, maxLines = 1) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                        labelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.testTag("explorer_theme_${theme.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // Pending Duplicate Review Banner
            if (state.pendingDuplicates.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .clickable { onOpenDuplicateReview() }
                            .testTag("open_duplicate_review_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                text = "${state.pendingDuplicates.size} judul duplikat siap dipilih sumbernya",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Unified single-row filter bar (Filter pill + Reset + Sources + Divider + Genres)
            item {
                AnimatedVisibility(
                    visible = hasLibraryItems,
                    enter = fadeIn(tween(MotionTokens.QUICK_MS)),
                    exit = fadeOut(tween(MotionTokens.INSTANT_MS))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Compact Filter pill button with animated active badge
                        val filterBtnInteraction = remember { MutableInteractionSource() }
                        val haptics = rememberIosHaptic()
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = if (activeFilterCount > 0) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (activeFilterCount > 0) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .pressScale(filterBtnInteraction, pressedScale = 0.95f)
                                .clip(RoundedCornerShape(50.dp))
                                .clickable(
                                    interactionSource = filterBtnInteraction,
                                    indication = LocalIndication.current
                                ) {
                                    haptics.tick()
                                    showFilterSheet = true
                                }
                                .testTag("open_filter_grid_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GridView,
                                    contentDescription = "Buka semua filter",
                                    tint = if (activeFilterCount > 0) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Filter",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (activeFilterCount > 0) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                AnimatedContent(
                                    targetState = activeFilterCount,
                                    transitionSpec = {
                                        (scaleIn(MotionTokens.popSpring()) + fadeIn()) togetherWith
                                            (scaleOut() + fadeOut())
                                    },
                                    label = "filterBadgeCount"
                                ) { count ->
                                    if (count > 0) {
                                        Surface(
                                            shape = RoundedCornerShape(50.dp),
                                            color = MaterialTheme.colorScheme.primary
                                        ) {
                                            Text(
                                                text = "$count",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        LazyRow(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(end = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeFilterCount > 0) {
                                item(key = "filter_reset") {
                                    FilterChip(
                                        selected = false,
                                        onClick = onClearFilters,
                                        shape = RoundedCornerShape(50.dp),
                                        label = { Text(strings.resetFilter, maxLines = 1) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.Clear,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        modifier = Modifier.testTag("explorer_reset_filter_chip")
                                    )
                                }
                            }
                            items(fetchedSourceNames, key = { "src_$it" }) { srcName ->
                                val selected = srcName in state.selectedSourceFilters
                                FilterChip(
                                    selected = selected,
                                    onClick = { onToggleSourceFilter(srcName) },
                                    shape = RoundedCornerShape(50.dp),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Public,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    label = { Text(srcName, maxLines = 1, softWrap = false) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("explorer_source_chip_${srcName.lowercase().replace(' ', '_')}")
                                )
                            }
                            if (fetchedSourceNames.isNotEmpty()) {
                                item(key = "filter_divider") {
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(22.dp)
                                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                                    )
                                }
                            }
                            items(CanonicalGenres.ALL, key = { "genre_$it" }) { genre ->
                                val selected = genre in state.selectedGenreFilters
                                FilterChip(
                                    selected = selected,
                                    onClick = { onToggleGenreFilter(genre) },
                                    shape = RoundedCornerShape(50.dp),
                                    label = { Text(genre, maxLines = 1, softWrap = false) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier.testTag("explorer_genre_chip_${genre.lowercase().replace(' ', '_')}")
                                )
                            }
                        }
                    }
                }
            }

            if (hasLibraryItems) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (strings.langCode == "en") {
                                "${filteredLibrary.size} of ${state.library.size} saved titles"
                            } else {
                                "${filteredLibrary.size} dari ${state.library.size} bacaan tersimpan"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showDeleteAllDialog = true },
                            enabled = !state.isSyncingSources,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("explorer_delete_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (strings.langCode == "en") "Clear All" else "Hapus Semua",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            val hasActiveSearchQuery = state.searchQuery.isNotBlank()

            // Always show a direct website search card whenever the user types a query,
            // even if partial/unrelated items matched in the local catalog.
            if (hasActiveSearchQuery && filteredLibrary.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (strings.langCode == "en") {
                                        "Not what you wanted locally?"
                                    } else {
                                        "Belum ketemu yang dicari?"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (strings.langCode == "en") {
                                        "Search \"${state.searchQuery.trim()}\" across all 6 sites"
                                    } else {
                                        "Cari \"${state.searchQuery.trim()}\" di 6 situs scanlation"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { onTriggerSmartSearch(state.searchQuery) },
                                enabled = !state.isSearchingGlobal,
                                shape = RoundedCornerShape(50.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("smart_search_global_button")
                            ) {
                                if (state.isSearchingGlobal) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(
                                        text = if (state.smartSearchHasSearched) {
                                            if (strings.langCode == "en") "Retry" else "Cari Ulang"
                                        } else {
                                            if (strings.langCode == "en") "Search Sites" else "Cari Situs"
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (filteredLibrary.isEmpty()) {
                if (hasActiveSearchQuery && state.smartSearchResults.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 6.dp)
                                .testTag("explorer_compact_global_hint")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (strings.langCode == "en") {
                                        "Not in local library · ${state.smartSearchResults.size} found online"
                                    } else {
                                        "Belum ada di pustaka lokal · ${state.smartSearchResults.size} hasil ditemukan di situs"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                } else {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (hasActiveSearchQuery) Icons.Rounded.Public
                                else if (hasLibraryItems) Icons.Rounded.Search
                                else Icons.Rounded.Sync,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = when {
                                    hasActiveSearchQuery -> "Tidak ketemu nihhh :("
                                    hasLibraryItems -> "Tidak ada bacaan yang cocok"
                                    else -> "Katalog masih kosong"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = when {
                                    hasActiveSearchQuery -> "Judul \"${state.searchQuery.trim()}\" belum ada di pustaka. Cari melalui situs scanlation?"
                                    hasLibraryItems -> "Coba ubah filter sumber atau genre."
                                    else -> "Ketuk tombol Fetch di kanan bawah untuk mengambil katalog terbaru dari situs yang aktif."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (hasActiveSearchQuery) {
                                Button(
                                    onClick = { onTriggerSmartSearch(state.searchQuery) },
                                    enabled = !state.isSearchingGlobal,
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .height(50.dp)
                                        .testTag("smart_search_global_button")
                                ) {
                                    if (state.isSearchingGlobal) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Mencari alias & 6 situs...")
                                    } else {
                                        Icon(
                                            Icons.Rounded.Public,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(if (state.smartSearchHasSearched) "Cari Ulang di Scanlation" else "Cari di Situs Scanlation")
                                    }
                                }
                                if (hasLibraryItems) {
                                    TextButton(
                                        onClick = onClearFilters,
                                        shape = RoundedCornerShape(50.dp),
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text(strings.resetFilter)
                                    }
                                }
                            } else if (hasLibraryItems) {
                                OutlinedButton(
                                    onClick = onClearFilters,
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.resetFilter)
                                }
                            } else {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = onNormalizeGenresAi,
                                        enabled = !state.isNormalizingAi,
                                        shape = RoundedCornerShape(50.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("empty_ai_tag_button")
                                    ) {
                                        if (state.isNormalizingAi) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(
                                                Icons.Rounded.AutoAwesome,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("AI Tag", style = MaterialTheme.typography.labelMedium)
                                    }
                                    TextButton(
                                        onClick = { showAddManhwaDialog = true },
                                        shape = RoundedCornerShape(50.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("empty_add_manual_button")
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Tambah Manual", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
                }
            } else {
                if (hasActiveSearchQuery) {
                    item {
                        Text(
                            text = if (strings.langCode == "en") {
                                "In Local Library (${filteredLibrary.size})"
                            } else {
                                "Di Pustaka Lokal (${filteredLibrary.size})"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
                        )
                    }
                }
                itemsIndexed(filteredLibrary, key = { _, it -> it.id }) { idx, item ->
                    ExplorerManhwaRow(
                        item = item,
                        langCode = strings.langCode,
                        unreadCount = com.example.data.model.computeUnreadChaptersCount(item, progressByManhwaId[item.id]),
                        onOpen = { onOpenDetail(item.id) },
                        onToggleFavorite = { onToggleFavorite(item) },
                        onEdit = { editingManhwa = item },
                        onDelete = { onDeleteManhwa(item.id) },
                        onCoverLoadFailed = { kind -> onCoverLoadFailed(item, kind) },
                        modifier = Modifier
                            .padding(horizontal = 18.dp)
                            .staggeredEntrance(index = idx, key = "exp_${item.id}")
                    )
                }
            }

            // Smart Global Search Results (ALWAYS shown when user runs site search, even if local matches exist)
            if (hasActiveSearchQuery && state.isSearchingGlobal) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .testTag("smart_search_loading_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Mencari \"${state.searchQuery.trim()}\" di 6 situs scanlation...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            } else if (hasActiveSearchQuery && state.smartSearchHasSearched) {
                if (state.smartSearchVariants.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Mencari juga dengan alias / kata kunci inti:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    state.smartSearchVariants.forEach { variant ->
                                        Surface(
                                            shape = RoundedCornerShape(50.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                        ) {
                                            Text(
                                                text = variant,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                val directGroups = state.smartSearchResults.filter { it.matchTier == MatchTier.DIRECT }
                if (directGroups.isNotEmpty()) {
                    item {
                        SmartSearchSectionHeader(
                            title = if (strings.langCode == "en") {
                                "Matching Results (${directGroups.size})"
                            } else {
                                "Cocok dengan Kata Kunci (${directGroups.size})"
                            },
                            subtitle = if (strings.langCode == "en") {
                                "Titles and aliases matching your search keyword"
                            } else {
                                "Judul dan alias yang sesuai langsung dengan kata kunci"
                            },
                            accent = true,
                            modifier = Modifier
                                .padding(horizontal = 20.dp, vertical = 4.dp)
                                .testTag("smart_section_direct")
                        )
                    }
                    items(directGroups, key = { "smart_direct_${it.normalizedKey}" }) { group ->
                        SmartSearchGroupCard(
                            group = group,
                            onOpenPreview = { selected ->
                                previewInitialCandidateId = selected?.candidateId
                                previewGroup = group
                            },
                            modifier = Modifier.padding(horizontal = 18.dp)
                        )
                    }
                } else if (filteredLibrary.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                                .testTag("smart_search_empty_status_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Belum ditemukan hasil untuk \"${state.searchQuery.trim()}\"",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Coba kata kunci lain atau masukkan tautan seri langsung.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(
                                    onClick = {
                                        importInitialUrl = ""
                                        showImportUrlDialog = true
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("smart_search_import_url_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Link,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Tambah dari Link Seri")
                                }
                            }
                        }
                    }
                }
            }
        }

        // --- Floating Sticky Top Header: [Jelajah]   [Situs & API] [Globe Language] ---
        FloatingTopBarSurface(modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                EditorialTitleText(
                    primary = strings.explorerTitle,
                    secondary = if (hasLibraryItems) "${filteredLibrary.size} ${strings.resultsSuffix}" else null,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onOpenSourcesSheet,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("explorer_top_sources_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryAdd,
                            contentDescription = strings.sitesApiButton,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    GlobeLanguageButton(
                        langCode = strings.langCode,
                        onClick = onToggleLanguage
                    )
                }
            }
        }

        // Floating action pill offers choice between fetching a new wave or reloading saved readings
        FloatingActionButton(
            onClick = { if (!state.isSyncingSources) showFabActionDialog = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(50.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(end = 18.dp, bottom = 92.dp)
                .testTag("sync_sources_fab")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.isSyncingSources) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = if (state.isSyncingSources) {
                        val p = state.waveFetchProgress
                        if (p != null && p.currentPageLabel.isNotBlank()) {
                            "${p.currentPageLabel} (${p.newlyAddedCount}/${p.targetCount})"
                        } else {
                            strings.syncingLabel
                        }
                    } else {
                        strings.reloadButton
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }

    if (showFabActionDialog) {
        val isEn = strings.langCode == "en"
        AlertDialog(
            onDismissRequest = { showFabActionDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(
                    text = if (isEn) "Explorer Actions" else "Aksi Jelajah",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isEn) {
                            "Choose 1 active site for Batch Fetch (each site tracks its own page) or reload saved readings."
                        } else {
                            "Pilih 1 situs aktif untuk Batch Fetch (tiap situs menyimpan halaman sendiri) atau muat ulang bacaan tersimpan."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val curatedQuickSources = remember(state.sources) {
                        curatedBuiltInSources(state.sources)
                    }
                    val activeFetchSrc = remember(curatedQuickSources, state.preferences.activeFetchSourceId) {
                        resolveSingleActiveFetchSource(curatedQuickSources, state.preferences.activeFetchSourceId)
                    }
                    val activeFetchSrcName = activeFetchSrc?.name?.removeSuffix(" API").orEmpty()
                    Text(
                        text = if (isEn) "Active Fetch Site:" else "Situs Fetch Aktif:",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        curatedQuickSources.forEach { src ->
                            val isSelected = src.id == activeFetchSrc?.id
                            val pageTag = formatSourceResumeShortLabel(src, state.preferences, isEn = isEn)
                            val shortName = src.name.removeSuffix(" API")
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    if (!isSelected) onSelectActiveFetchSource(src.id)
                                },
                                shape = RoundedCornerShape(50.dp),
                                label = {
                                    Text(
                                        text = "$shortName · $pageTag",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("explorer_action_source_${src.id}")
                            )
                        }
                    }
                    Button(
                        onClick = {
                            showFabActionDialog = false
                            onRequestFetchConfirmation()
                        },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("explorer_fab_action_fetch_new")
                    ) {
                        Icon(Icons.Rounded.LibraryAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (isEn) {
                                if (activeFetchSrcName.isNotBlank()) "Fetch 30 New · $activeFetchSrcName" else "Fetch New Wave"
                            } else {
                                if (activeFetchSrcName.isNotBlank()) "Ambil 30 Baru · $activeFetchSrcName" else "Ambil Gelombang Baru"
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showFabActionDialog = false
                            showReloadDialog = true
                        },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("explorer_fab_action_reload_saved")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isEn) "Reload Saved Readings" else "Reload Bacaan Tersimpan")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showFabActionDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (isEn) "Cancel" else "Batal")
                }
            }
        )
    }

    if (showReloadDialog) {
        ReloadExistingDialog(
            totalSavedCount = state.library.size,
            availableSources = fetchedSourceNames,
            availableGenres = savedGenres,
            isEn = strings.langCode == "en",
            onConfirm = { mode, src, genre ->
                showReloadDialog = false
                onReloadSavedReadings(mode, src, genre)
            },
            onDismiss = { showReloadDialog = false }
        )
    }

    if (showFilterSheet) {
        FilterCatalogSheet(
            sources = fetchedSourceNames,
            selectedSources = state.selectedSourceFilters,
            selectedGenres = state.selectedGenreFilters,
            matchedCount = filteredLibrary.size,
            onToggleSource = onToggleSourceFilter,
            onToggleGenre = onToggleGenreFilter,
            onClearAll = onClearFilters,
            onDismiss = { showFilterSheet = false }
        )
    }

    if (showSourcesSheet) {
        ManageSourcesSheet(
            sources = sortedSources,
            isSyncing = state.isSyncingSources,
            onDismiss = onDismissSourcesSheet,
            onToggleEnabled = onToggleSourceEnabled,
            onRestoreDefaults = onRestoreDefaultSources,
            onFetchNewReadings = { genre ->
                onDismissSourcesSheet()
                onRequestFetchNewWithGenre(genre)
            },
            onOpenImportUrl = {
                onDismissSourcesSheet()
                importInitialUrl = ""
                showImportUrlDialog = true
            },
            onOpenSourceWebView = { src ->
                onDismissSourcesSheet()
                webViewVerifyTarget = Triple(src.name, src.baseUrl, false)
            },
            sourceWaveStatuses = state.preferences.sourceWaveStatuses,
            onResetSourcePagination = onResetSourcePagination,
            activeFetchSourceId = state.preferences.activeFetchSourceId,
            preferences = state.preferences,
            isEn = strings.langCode == "en"
        )
    }

    if (showDeleteAllDialog) {
        DeleteAllReadingsDialog(
            totalCount = state.library.size,
            isEn = strings.langCode == "en",
            onConfirm = {
                showDeleteAllDialog = false
                onDeleteAllReadings()
            },
            onDismiss = { showDeleteAllDialog = false }
        )
    }

    previewGroup?.let { group ->
        val alreadySaved = state.library.any { it.normalizedKey == group.normalizedKey }
        SmartSearchPreviewSheet(
            group = group,
            initialCandidateId = previewInitialCandidateId,
            alreadyInLibrary = alreadySaved,
            savingCandidateId = state.savingSmartCandidateId,
            onDismiss = {
                previewGroup = null
                previewInitialCandidateId = null
            },
            onSaveOnly = { candidate ->
                onSaveSmartCandidate(candidate)
            },
            onSaveAndOpenChapters = { candidate ->
                previewGroup = null
                previewInitialCandidateId = null
                onSaveSmartCandidateAndOpen(candidate)
            }
        )
    }

    if (showAddManhwaDialog || editingManhwa != null) {
        ManhwaCrudDialog(
            existing = editingManhwa,
            onDismiss = {
                showAddManhwaDialog = false
                editingManhwa = null
            },
            onSave = { title, author, synopsis, coverUrl, status, rating, totalCh, rawTags, normGenres, srcName, srcUrl ->
                onSaveManhwa(
                    editingManhwa?.id, title, author, synopsis, coverUrl, status, rating,
                    totalCh, rawTags, normGenres, srcName, srcUrl
                )
                showAddManhwaDialog = false
                editingManhwa = null
            }
        )
    }

    if (showImportUrlDialog) {
        ImportSeriesByUrlDialog(
            initialUrl = importInitialUrl,
            onDismiss = { showImportUrlDialog = false },
            onImport = { url, onComplete ->
                onImportSeriesUrl(url, onComplete)
            },
            onOpenWebView = { url ->
                importInitialUrl = url
                showImportUrlDialog = false
                webViewVerifyTarget = Triple("Verifikasi Situs", url, false)
            }
        )
    }

    webViewVerifyTarget?.let { (sourceName, url, retrySearchOnDone) ->
        SourceVerificationWebViewDialog(
            sourceName = sourceName,
            targetUrl = url,
            onDismiss = {
                webViewVerifyTarget = null
            },
            onVerifiedAndRetry = {
                webViewVerifyTarget = null
                if (retrySearchOnDone && state.searchQuery.isNotBlank()) {
                    onTriggerSmartSearch(state.searchQuery)
                } else if (importInitialUrl.isNotBlank()) {
                    showImportUrlDialog = true
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExplorerManhwaRow(
    item: ManhwaItem,
    langCode: String,
    unreadCount: Int = 0,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCoverLoadFailed: (com.example.core.ImageFailureKind) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val srcName = item.sourceNames.firstOrNull() ?: "Manual"
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable { onOpen() }
            .testTag("explorer_row_${item.id}")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(modifier = Modifier.size(width = 76.dp, height = 108.dp)) {
                ManhwaCoverImage(
                    coverUrl = item.coverUrl,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 14,
                    refererUrl = item.coverRefererUrl.ifBlank { item.sourceUrls.firstOrNull().orEmpty() },
                    onCoverLoadFailed = { _, kind -> onCoverLoadFailed(kind) }
                )
                SourceBadgePill(
                    sourceName = srcName,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                )
                if (unreadCount > 0) {
                    com.example.ui.components.UnreadChaptersBadge(
                        count = unreadCount,
                        isEn = langCode == "en",
                        testTag = "explorer_unread_badge_${item.id}",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$srcName · ${item.statusEnum().label} · ${formatRelativeTime(item.effectiveUpdatedMillis(), langCode)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item.effectiveGenres().take(4).forEach { g ->
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Text(
                                text = g,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit ${item.title}", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Hapus ${item.title}",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            QuickPlusButton(
                isActive = item.favorite,
                contentDescription = "Favorit ${item.title}",
                onClick = onToggleFavorite
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterCatalogSheet(
    sources: List<String>,
    selectedSources: Set<String>,
    selectedGenres: Set<String>,
    matchedCount: Int,
    onToggleSource: (String) -> Unit,
    onToggleGenre: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Filter Katalog",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = onClearAll,
                    enabled = selectedSources.isNotEmpty() || selectedGenres.isNotEmpty(),
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Reset Semua")
                }
            }

            if (sources.isNotEmpty()) {
                Text(
                    text = "Sumber Scanlation",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sources.forEach { src ->
                        val selected = src in selectedSources
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleSource(src) },
                            shape = RoundedCornerShape(50.dp),
                            label = { Text(src) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }
            }

            Text(
                text = "Genre",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CanonicalGenres.ALL.forEach { genre ->
                    val selected = genre in selectedGenres
                    FilterChip(
                        selected = selected,
                        onClick = { onToggleGenre(genre) },
                        shape = RoundedCornerShape(50.dp),
                        label = { Text(genre) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
            }

            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("filter_sheet_apply_button")
            ) {
                Text("Terapkan ($matchedCount judul)")
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartSearchSectionHeader(
    title: String,
    subtitle: String,
    accent: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun safeCanonicalSeriesUrl(rawUrl: String): String? {
    if (rawUrl.isBlank()) return null
    val clean = MangaRouteParser.parse(rawUrl).canonicalSeriesUrl.ifBlank { rawUrl.trim() }.trim()
    return try {
        val uri = URI(clean)
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host.orEmpty()
        val path = uri.path.orEmpty()
        if ((scheme == "https" || scheme == "http") &&
            host.isNotBlank() &&
            !host.startsWith("api.", ignoreCase = true) &&
            !path.startsWith("/api/", ignoreCase = true)
        ) {
            clean
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}

private fun sourceDomainLabel(rawUrl: String): String {
    val candidate = safeCanonicalSeriesUrl(rawUrl) ?: rawUrl.trim()
    return try {
        URI(candidate).host.orEmpty().removePrefix("www.")
    } catch (_: Exception) {
        ""
    }
}

@Composable
private fun ManhwaStatusBadge(
    status: ManhwaStatus,
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    if (status == ManhwaStatus.UNKNOWN) return
    val (bg, fg) = when (status) {
        ManhwaStatus.COMPLETED ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ManhwaStatus.ONGOING ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ManhwaStatus.HIATUS ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        ManhwaStatus.UNKNOWN ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(50.dp),
        color = bg,
        modifier = modifier
    ) {
        Text(
            text = status.displayLabel(isEn),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartSearchGroupCard(
    group: SmartSearchGroup,
    onOpenPreview: (SmartSearchCandidate?) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
    // Strict per-source isolation: card metadata comes ONLY from ONE representative candidate.
    val representative = remember(group) {
        group.candidates.firstOrNull { it.candidateId == group.representativeCandidateId }
            ?: group.candidates.firstOrNull()
    }
    val cardTitle = representative?.title?.ifBlank { group.displayTitle } ?: group.displayTitle
    val cardCover = representative?.coverUrl.orEmpty()
    val cardReferer = remember(representative) {
        representative?.coverRefererUrl?.ifBlank { representative.sourceUrl }.orEmpty()
    }
    val cardDomain = remember(representative) {
        representative?.sourceUrl?.let(::sourceDomainLabel).orEmpty()
    }
    val cardGenres = remember(representative) {
        representative?.rawTags.orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct().take(3)
    }
    val cardAlts = remember(representative) {
        representative?.altTitles.orEmpty().filter { it.isNotBlank() }.distinct().take(2)
    }
    val chapterLabel = remember(representative, isEn) {
        if (representative != null) {
            formatChapterCountLabel(representative.totalChapters, representative.chapterCountKind, isEn)
        } else {
            ""
        }
    }
    val sourceNamesText = remember(group.candidates) {
        when (group.candidates.size) {
            1 -> group.candidates.first().sourceName
            2 -> "${group.candidates[0].sourceName} & ${group.candidates[1].sourceName}"
            else -> group.candidates.joinToString(", ") { it.sourceName }
        }
    }
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable { onOpenPreview(representative) }
            .testTag("smart_card_${group.normalizedKey}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(contentAlignment = Alignment.Center) {
                    ManhwaCoverImage(
                        coverUrl = cardCover,
                        contentDescription = cardTitle,
                        modifier = Modifier.size(width = 66.dp, height = 94.dp),
                        cornerRadius = 12,
                        refererUrl = cardReferer
                    )
                    if (representative?.isEnriching == true && cardCover.isBlank()) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = cardTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (group.matchLabel.isNotBlank()) {
                            val (pillBg, pillFg, pillBorder) = when (group.matchKind) {
                                MatchKind.EXACT -> Triple(
                                    MaterialTheme.colorScheme.tertiaryContainer,
                                    MaterialTheme.colorScheme.onTertiaryContainer,
                                    null
                                )
                                MatchKind.ALIAS -> Triple(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.onPrimaryContainer,
                                    null
                                )
                                MatchKind.RELATED_THEME -> Triple(
                                    MaterialTheme.colorScheme.secondaryContainer,
                                    MaterialTheme.colorScheme.onSecondaryContainer,
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                )
                                MatchKind.FUZZY -> Triple(
                                    MaterialTheme.colorScheme.surface,
                                    MaterialTheme.colorScheme.onSurfaceVariant,
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = pillBg,
                                border = pillBorder
                            ) {
                                Text(
                                    text = group.matchLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pillFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (representative != null && representative.status != ManhwaStatus.UNKNOWN) {
                            ManhwaStatusBadge(
                                status = representative.status,
                                isEn = isEn,
                                modifier = Modifier.testTag("smart_status_${group.normalizedKey}")
                            )
                        }
                    }
                    if (chapterLabel.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = chapterLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (representative?.isEnriching == true) {
                                CircularProgressIndicator(
                                    strokeWidth = 1.5.dp,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                    if (cardAlts.isNotEmpty()) {
                        Text(
                            text = if (isEn) "Alias: ${cardAlts.joinToString(" · ")}" else "Alias: ${cardAlts.joinToString(" · ")}",
                            style = MaterialTheme.typography.labelSmall.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = buildString {
                            if (isEn) {
                                append("Found on $sourceNamesText")
                            } else {
                                append("Ketemu di $sourceNamesText")
                            }
                            if (cardDomain.isNotBlank()) append(" · $cardDomain")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (cardGenres.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            cardGenres.forEach { g ->
                                Surface(
                                    shape = RoundedCornerShape(50.dp),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Text(
                                        text = g,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                group.candidates.forEach { candidate ->
                    FilledTonalButton(
                        onClick = { onOpenPreview(candidate) },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("smart_pick_${candidate.sourceName.lowercase()}")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val chSuffix = when {
                            candidate.totalChapters <= 0L -> ""
                            candidate.chapterCountKind == ChapterCountKind.PARTIAL_AT_LEAST ->
                                " (${candidate.totalChapters}+)"
                            else -> " (${candidate.totalChapters})"
                        }
                        Text("Preview ${candidate.sourceName}$chSuffix", maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SmartSearchPreviewSheet(
    group: SmartSearchGroup,
    initialCandidateId: String?,
    alreadyInLibrary: Boolean,
    savingCandidateId: String?,
    onDismiss: () -> Unit,
    onSaveOnly: (SmartSearchCandidate) -> Unit,
    onSaveAndOpenChapters: (SmartSearchCandidate) -> Unit
) {
    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
    val uriHandler = LocalUriHandler.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCandidateId by remember(group.normalizedKey, initialCandidateId) {
        mutableStateOf(
            initialCandidateId
                ?.takeIf { id -> group.candidates.any { it.candidateId == id } }
                ?: group.representativeCandidateId.takeIf { id -> group.candidates.any { it.candidateId == id } }
                ?: group.candidates.firstOrNull()?.candidateId
        )
    }
    val selected = group.candidates.firstOrNull { it.candidateId == selectedCandidateId }
        ?: group.candidates.first()
    val isSaving = savingCandidateId == selected.candidateId
    // Strict per-source isolation: never fall back to group-level fields from another source.
    val previewGenres = remember(selected) {
        selected.rawTags.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(6)
    }
    val previewReferer = remember(selected) {
        selected.coverRefererUrl.ifBlank { selected.sourceUrl }
    }
    val officialBrowserUrl = remember(selected.sourceUrl) {
        safeCanonicalSeriesUrl(selected.sourceUrl)
    }
    val officialDomain = remember(selected.sourceUrl) {
        sourceDomainLabel(selected.sourceUrl)
    }
    val honestChapterText = remember(selected.totalChapters, selected.chapterCountKind, isEn) {
        formatChapterCountLabel(selected.totalChapters, selected.chapterCountKind, isEn)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(contentAlignment = Alignment.Center) {
                    ManhwaCoverImage(
                        coverUrl = selected.coverUrl,
                        contentDescription = selected.title,
                        modifier = Modifier.size(width = 96.dp, height = 136.dp),
                        cornerRadius = 16,
                        refererUrl = previewReferer
                    )
                    if (selected.isEnriching && selected.coverUrl.isBlank()) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selected.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (selected.matchLabel.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = when (selected.matchTier) {
                                    MatchTier.DIRECT -> MaterialTheme.colorScheme.primaryContainer
                                    MatchTier.RELATED -> MaterialTheme.colorScheme.secondaryContainer
                                    MatchTier.OTHER_SOURCE -> MaterialTheme.colorScheme.surfaceVariant
                                }
                            ) {
                                Text(
                                    text = selected.matchLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (selected.matchTier) {
                                        MatchTier.DIRECT -> MaterialTheme.colorScheme.onPrimaryContainer
                                        MatchTier.RELATED -> MaterialTheme.colorScheme.onSecondaryContainer
                                        MatchTier.OTHER_SOURCE -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (selected.status != ManhwaStatus.UNKNOWN) {
                            ManhwaStatusBadge(
                                status = selected.status,
                                isEn = isEn,
                                modifier = Modifier.testTag("preview_status_badge")
                            )
                        }
                    }
                    if (selected.author.isNotBlank()) {
                        Text(
                            text = selected.author,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = honestChapterText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("preview_chapter_count_label")
                        )
                        if (selected.rating > 0.0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = String.format("%.1f", selected.rating),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    if (officialDomain.isNotBlank()) {
                        Text(
                            text = if (isEn) "Official domain: $officialDomain" else "Domain resmi: $officialDomain",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("preview_source_domain")
                        )
                    }
                    if (alreadyInLibrary) {
                        Text(
                            text = if (isEn) "Already saved in your library" else "Sudah tersimpan di pustakamu",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }

            if (selected.altTitles.isNotEmpty()) {
                Text(
                    text = if (isEn) {
                        "Other titles: ${selected.altTitles.take(4).joinToString(" · ")}"
                    } else {
                        "Judul lain: ${selected.altTitles.take(4).joinToString(" · ")}"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (group.candidates.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isEn) "Choose Scanlation Source" else "Pilih Sumber Scanlation",
                        style = MaterialTheme.typography.titleSmall
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        group.candidates.forEach { c ->
                            val isSel = c.candidateId == selected.candidateId
                            FilterChip(
                                selected = isSel,
                                onClick = { selectedCandidateId = c.candidateId },
                                shape = RoundedCornerShape(50.dp),
                                label = {
                                    val ch = when {
                                        c.totalChapters <= 0L -> ""
                                        c.chapterCountKind == ChapterCountKind.PARTIAL_AT_LEAST -> " (${c.totalChapters}+)"
                                        else -> " (${c.totalChapters})"
                                    }
                                    Text("${c.sourceName}$ch")
                                }
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = (if (isEn) "Source: ${selected.sourceName}" else "Sumber: ${selected.sourceName}") +
                        if (selected.latestChapterLabel.isNotBlank()) " · ${selected.latestChapterLabel}" else "",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (previewGenres.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    previewGenres.forEach { g ->
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = g,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isEn) "Synopsis" else "Sinopsis",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = selected.synopsis.ifBlank {
                        if (isEn) {
                            "Synopsis is not available yet from ${selected.sourceName}. Save & view chapters to fetch the latest details."
                        } else {
                            "Sinopsis belum tersedia dari ${selected.sourceName}. Simpan & lihat bab untuk memuat detail terbaru."
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (officialBrowserUrl != null) {
                OutlinedButton(
                    onClick = {
                        try {
                            uriHandler.openUri(officialBrowserUrl)
                        } catch (_: Exception) {
                            // Ignore if no browser activity can handle the URI
                        }
                    },
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("preview_open_browser_button")
                ) {
                    Icon(
                        Icons.Rounded.OpenInBrowser,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isEn) "Check in Browser" else "Cek di Browser",
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onSaveOnly(selected) },
                    enabled = savingCandidateId == null,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("preview_save_button")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isEn) "Save" else "Simpan", maxLines = 1)
                    }
                }
                Button(
                    onClick = { onSaveAndOpenChapters(selected) },
                    enabled = savingCandidateId == null,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .weight(1.35f)
                        .height(48.dp)
                        .testTag("preview_save_and_open_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEn) "Save & Chapters" else "Simpan & Lihat Bab", maxLines = 1)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ManageSourcesSheet(
    sources: List<ManhwaSource>,
    isSyncing: Boolean,
    onDismiss: () -> Unit,
    onToggleEnabled: (ManhwaSource, Boolean) -> Unit,
    onRestoreDefaults: () -> Unit,
    onFetchNewReadings: (targetGenre: String) -> Unit,
    onOpenImportUrl: () -> Unit,
    onOpenSourceWebView: (ManhwaSource) -> Unit,
    sourceWaveStatuses: Map<String, SourceWaveStatus> = emptyMap(),
    onResetSourcePagination: (sourceId: String, targetGenre: String) -> Unit = { _, _ -> },
    activeFetchSourceId: String = com.example.data.model.DEFAULT_ACTIVE_FETCH_SOURCE_ID,
    preferences: ReaderPreferences = ReaderPreferences(),
    isEn: Boolean = false
) {
    var selectedGenre by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isEn) "Add Readings & Sites" else "Tambah Bacaan & Situs",
                style = MaterialTheme.typography.headlineSmall
            )

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (isEn) "Fetch New Readings (Max 30 new titles)" else "Ambil Bacaan Baru (Maks. 30 judul baru)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = if (isEn) {
                            "Switch rule: Batch Fetch runs 1 active site at a time (turning one ON turns the others OFF). Each site keeps its own page progress — switching to a new site starts at Page 1, and returning to a previous site resumes from its next page. Smart Search & URL import stay active across all 6 sites."
                        } else {
                            "Aturan switch: Batch Fetch hanya berjalan pada 1 situs aktif dalam satu waktu (nyalakan satu otomatis mematikan yang lain). Setiap situs menyimpan halaman sendiri — pindah ke situs lain mulai dari Hal. 1, dan kembali ke situs lama otomatis lanjut dari halaman berikutnya. Smart Search & impor link tetap aktif di semua 6 situs."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
                        modifier = Modifier.testTag("sources_single_switch_rule_note")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = selectedGenre.isBlank(),
                            onClick = { selectedGenre = "" },
                            shape = RoundedCornerShape(50.dp),
                            label = { Text("Semua Genre", style = MaterialTheme.typography.labelSmall) }
                        )
                        CanonicalGenres.FEATURED_HOME.forEach { g ->
                            FilterChip(
                                selected = selectedGenre == g,
                                onClick = { selectedGenre = g },
                                shape = RoundedCornerShape(50.dp),
                                label = { Text(g, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    val activeSrc = remember(sources, activeFetchSourceId) {
                        resolveSingleActiveFetchSource(sources, activeFetchSourceId)
                    }
                    val activeSrcLabel = activeSrc?.name?.removeSuffix(" API").orEmpty()
                    val activePageTag = remember(activeSrc, preferences, selectedGenre, isEn) {
                        activeSrc?.let { formatSourceResumeShortLabel(it, preferences, selectedGenre, isEn) }.orEmpty()
                    }
                    Button(
                        onClick = { onFetchNewReadings(selectedGenre) },
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sources_fetch_new_button")
                    ) {
                        Icon(Icons.Rounded.LibraryAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            when {
                                selectedGenre.isBlank() && activeSrcLabel.isNotBlank() && activePageTag.isNotBlank() ->
                                    "Ambil 30 Baru · $activeSrcLabel ($activePageTag)"
                                selectedGenre.isBlank() && activeSrcLabel.isNotBlank() ->
                                    "Ambil 30 Baru · $activeSrcLabel"
                                selectedGenre.isBlank() -> "Ambil Bacaan Baru"
                                activeSrcLabel.isNotBlank() -> "Ambil $selectedGenre · $activeSrcLabel"
                                else -> "Ambil $selectedGenre Baru"
                            }
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRestoreDefaults,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("restore_default_sources_button")
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Perbaiki 6 Sumber Default")
                }
                OutlinedButton(
                    onClick = onOpenImportUrl,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("sources_import_url_button")
                ) {
                    Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tambah dari Link Seri")
                }
            }

            val activeSrcResolvedId = resolveSingleActiveFetchSource(sources, activeFetchSourceId)?.id
                ?: activeFetchSourceId
            sources.forEach { src ->
                val isMangaDex = src.adapter() == AdapterType.MANGADEX ||
                    src.name.contains("mangadex", true)
                val isActiveFetch = src.id == activeSrcResolvedId
                val pairKey = CursorPairKey.encode(src.id, selectedGenre)
                val waveStatus = sourceWaveStatuses[pairKey]
                val resumePageNum = resolveSourceResumePageNumber(src, preferences, selectedGenre)
                val hasNonDefaultCursor = resumePageNum > 1 || (waveStatus != null && (
                    waveStatus.cursor != null ||
                        waveStatus.storageState != SourceCursorStorageState.READY
                    ))
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isActiveFetch) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    border = if (isActiveFetch) {
                        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(src.name, style = MaterialTheme.typography.titleSmall)
                                    Surface(
                                        shape = RoundedCornerShape(50.dp),
                                        color = if (isActiveFetch) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        }
                                    ) {
                                        Text(
                                            text = if (isActiveFetch) {
                                                if (isEn) "Active Fetch" else "Aktif Fetch"
                                            } else {
                                                if (isEn) "Search Only" else "Search Saja"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isActiveFetch) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    src.baseUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val displayStatus = if (isMangaDex && src.lastSyncStatus.contains("Belum", true)) {
                                    "Perlu VPN/WARP"
                                } else src.lastSyncStatus
                                Text(
                                    displayStatus,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        displayStatus.contains("Berhasil", true) || displayStatus.contains("Ditemukan", true) ->
                                            MaterialTheme.colorScheme.tertiary
                                        displayStatus.contains("Belum", true) ||
                                            displayStatus.contains("Siap", true) ||
                                            displayStatus.contains("Nonaktif", true) ||
                                            displayStatus.contains("VPN", true) ||
                                            displayStatus.contains("Diperbarui", true) ->
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        else -> MaterialTheme.colorScheme.error
                                    },
                                    maxLines = 2
                                )
                                val hasCfSession = remember(src.baseUrl) {
                                    !isMangaDex && WebViewCookieBridge.hasCloudflareCookie(src.baseUrl)
                                }
                                if (hasCfSession) {
                                    Text(
                                        text = "Sesi WebView/Cloudflare aktif",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            }
                            if (!isMangaDex) {
                                IconButton(
                                    onClick = { onOpenSourceWebView(src) },
                                    modifier = Modifier.testTag("source_webview_${src.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = "Buka WebView ${src.name}",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            IosSwitch(
                                checked = isActiveFetch || src.enabled,
                                onCheckedChange = { onToggleEnabled(src, it) },
                                modifier = Modifier.testTag("source_switch_${src.id}")
                            )
                        }
                        val waveLabel = when (waveStatus?.storageState) {
                            SourceCursorStorageState.EXHAUSTED ->
                                if (isEn) "Done (all pages fetched)" else "Selesai (semua halaman habis)"
                            SourceCursorStorageState.PAGINATION_LOOP ->
                                if (isEn) "Pagination loop detected" else "Loop paginasi terdeteksi"
                            SourceCursorStorageState.TRANSIENT_FAILURE ->
                                if (isEn) "Temporary failure · resumes p. $resumePageNum" else "Gagal sementara · lanjut Hal. $resumePageNum"
                            SourceCursorStorageState.CURSOR_INVALID ->
                                "Cursor tidak dapat dibaca" + if (!waveStatus.cursorInvalidReason.isNullOrBlank()) ": ${waveStatus.cursorInvalidReason}" else ""
                            SourceCursorStorageState.UNSUPPORTED ->
                                if (isEn) "Pagination unsupported" else "Paginasi tidak didukung"
                            SourceCursorStorageState.READY, null -> when {
                                resumePageNum > 1 ->
                                    if (isEn) "Resume position: Page $resumePageNum" else "Posisi gelombang: lanjut Hal. $resumePageNum"
                                else ->
                                    if (isEn) "Ready from Page 1" else "Siap mulai dari Hal. 1"
                            }
                        }
                        val waveColor = when (waveStatus?.storageState) {
                            SourceCursorStorageState.CURSOR_INVALID,
                            SourceCursorStorageState.PAGINATION_LOOP -> MaterialTheme.colorScheme.error
                            SourceCursorStorageState.EXHAUSTED -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> if (resumePageNum > 1) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = waveLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = waveColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("source_page_status_${src.id}")
                            )
                            if (hasNonDefaultCursor) {
                                TextButton(
                                    onClick = { onResetSourcePagination(src.id, selectedGenre) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("source_reset_pagination_${src.id}")
                                ) {
                                    Text(
                                        text = "Reset pagination",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManhwaCrudDialog(
    existing: ManhwaItem?,
    onDismiss: () -> Unit,
    onSave: (
        title: String, author: String, synopsis: String, coverUrl: String,
        status: ManhwaStatus, rating: Double, totalChapters: Long, rawTagsCsv: String,
        normalizedGenres: List<String>, sourceName: String, sourceUrl: String
    ) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var author by remember { mutableStateOf(existing?.author.orEmpty()) }
    var synopsis by remember { mutableStateOf(existing?.synopsis.orEmpty()) }
    var coverUrl by remember { mutableStateOf(existing?.coverUrl.orEmpty()) }
    var chaptersText by remember { mutableStateOf((existing?.totalChapters ?: 1L).toString()) }
    var rawTagsCsv by remember { mutableStateOf(existing?.rawTags?.joinToString(", ").orEmpty()) }
    var status by remember { mutableStateOf(existing?.statusEnum() ?: ManhwaStatus.ONGOING) }
    var selectedGenres by remember { mutableStateOf(existing?.normalizedGenres?.toSet() ?: emptySet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                text = if (existing == null) "Tambah Manhwa Manual" else "Edit Manhwa",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Judul *") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("crud_title_input")
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("Penulis / Studio") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = chaptersText,
                    onValueChange = { chaptersText = it.filter(Char::isDigit) },
                    label = { Text("Jumlah Bab") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = coverUrl,
                    onValueChange = { coverUrl = it },
                    label = { Text("URL Sampul (opsional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rawTagsCsv,
                    onValueChange = { rawTagsCsv = it },
                    label = { Text("Tag Mentah (pisah koma)") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = synopsis,
                    onValueChange = { synopsis = it },
                    label = { Text("Sinopsis") },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Status", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ManhwaStatus.ONGOING, ManhwaStatus.COMPLETED, ManhwaStatus.HIATUS).forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            shape = RoundedCornerShape(50.dp),
                            label = { Text(st.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Text("Genre Kanonikal", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CanonicalGenres.ALL.take(10).forEach { g ->
                        val picked = g in selectedGenres
                        FilterChip(
                            selected = picked,
                            onClick = {
                                selectedGenres = if (picked) selectedGenres - g else selectedGenres + g
                            },
                            shape = RoundedCornerShape(50.dp),
                            label = { Text(g, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        onSave(
                            title, author, synopsis, coverUrl, status,
                            existing?.rating ?: 0.0,
                            chaptersText.toLongOrNull() ?: 1L,
                            rawTagsCsv,
                            selectedGenres.toList(),
                            existing?.sourceNames?.firstOrNull() ?: "Manual",
                            existing?.sourceUrls?.firstOrNull().orEmpty()
                        )
                    }
                },
                enabled = title.isNotBlank(),
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.testTag("crud_save_button")
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = RoundedCornerShape(50.dp)) { Text("Batal") }
        }
    )
}
