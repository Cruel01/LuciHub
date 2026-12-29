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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.font.FontWeight
import com.example.core.LocalAppStrings
import com.example.core.formatRelativeTime
import com.example.data.model.AdapterType
import com.example.data.model.CanonicalGenres
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.MatchTier
import com.example.data.model.ReloadScopeMode
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.SourceFetchState
import com.example.data.model.SourceStatusSummary
import com.example.data.model.TitleMatchHelper
import com.example.data.model.curatedBuiltInSources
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
import com.example.ui.components.friendlySourceStatusMessage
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
    }
) {
    val strings = LocalAppStrings.current
    var editingManhwa by remember { mutableStateOf<ManhwaItem?>(null) }
    var showAddManhwaDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var showReloadDialog by remember { mutableStateOf(false) }
    var showImportUrlDialog by remember { mutableStateOf(false) }
    var importInitialUrl by remember { mutableStateOf("") }
    var webViewVerifyTarget by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var previewGroup by remember { mutableStateOf<SmartSearchGroup?>(null) }
    var previewInitialCandidateId by remember { mutableStateOf<String?>(null) }
    var expandedStatusSource by remember(state.smartSearchQuery) { mutableStateOf<String?>(null) }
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
                if (state.smartSearchStatuses.isNotEmpty()) {
                    item {
                        SearchSourceStatusesCard(
                            statuses = state.smartSearchStatuses,
                            sources = sortedSources,
                            isEn = strings.langCode == "en",
                            expandedSourceName = expandedStatusSource,
                            onToggleExpand = { sourceName ->
                                expandedStatusSource = if (expandedStatusSource == sourceName) null else sourceName
                            },
                            onOpenWebViewVerify = { sourceName, targetUrl ->
                                webViewVerifyTarget = Triple(sourceName, targetUrl, true)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                        )
                    }
                }
                if (state.smartSearchResults.isNotEmpty()) {
                    val directGroups = state.smartSearchResults.filter { it.matchTier == MatchTier.DIRECT }
                    val relatedGroups = state.smartSearchResults.filter { it.matchTier == MatchTier.RELATED }
                    val otherGroups = state.smartSearchResults.filter { it.matchTier == MatchTier.OTHER_SOURCE }

                    if (directGroups.isNotEmpty()) {
                        item {
                            SmartSearchSectionHeader(
                                title = "Cocok dengan Kata Kunci (${directGroups.size})",
                                subtitle = "Judul, alias terjemahan, atau tema yang sesuai langsung",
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
                    }

                    if (relatedGroups.isNotEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (directGroups.isNotEmpty()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                }
                                SmartSearchSectionHeader(
                                    title = "Terkait Tema (${relatedGroups.size})",
                                    subtitle = "Saran cerita dengan tema mirip — berbeda dari kata kunci utama",
                                    accent = false,
                                    modifier = Modifier.testTag("smart_section_related")
                                )
                            }
                        }
                        items(relatedGroups, key = { "smart_related_${it.normalizedKey}" }) { group ->
                            SmartSearchGroupCard(
                                group = group,
                                onOpenPreview = { selected ->
                                    previewInitialCandidateId = selected?.candidateId
                                    previewGroup = group
                                },
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                        }
                    }

                    if (otherGroups.isNotEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (directGroups.isNotEmpty() || relatedGroups.isNotEmpty()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                }
                                SmartSearchSectionHeader(
                                    title = if (strings.langCode == "en") {
                                        "Other Results (${otherGroups.size})"
                                    } else {
                                        "Hasil Lainnya (${otherGroups.size})"
                                    },
                                    subtitle = if (strings.langCode == "en") {
                                        "Additional results from sources with lower title match score"
                                    } else {
                                        "Hasil valid dari sumber lain dengan kecocokan judul lebih longgar"
                                    },
                                    accent = false,
                                    modifier = Modifier.testTag("smart_section_other")
                                )
                            }
                        }
                        items(otherGroups, key = { "smart_other_${it.normalizedKey}" }) { group ->
                            SmartSearchGroupCard(
                                group = group,
                                onOpenPreview = { selected ->
                                    previewInitialCandidateId = selected?.candidateId
                                    previewGroup = group
                                },
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                        }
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

        // Floating Reload pill opens scope confirmation popup (All / By Site / By Genre)
        FloatingActionButton(
            onClick = { if (!state.isSyncingSources) showReloadDialog = true },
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
                    text = if (state.isSyncingSources) strings.syncingLabel else strings.reloadButton,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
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
            }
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
                    refererUrl = item.coverRefererUrl.ifBlank { item.sourceUrls.firstOrNull().orEmpty() }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartSearchGroupCard(
    group: SmartSearchGroup,
    onOpenPreview: (SmartSearchCandidate?) -> Unit,
    modifier: Modifier = Modifier
) {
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
            .clickable { onOpenPreview(group.candidates.firstOrNull()) }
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
                val groupReferer = remember(group) {
                    group.coverRefererUrl
                        .ifBlank { group.candidates.firstOrNull { it.coverRefererUrl.isNotBlank() }?.coverRefererUrl.orEmpty() }
                        .ifBlank { group.candidates.firstOrNull()?.sourceUrl.orEmpty() }
                }
                ManhwaCoverImage(
                    coverUrl = group.coverUrl,
                    contentDescription = group.displayTitle,
                    modifier = Modifier.size(width = 66.dp, height = 94.dp),
                    cornerRadius = 12,
                    refererUrl = groupReferer
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = group.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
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
                    if (group.altTitles.isNotEmpty()) {
                        Text(
                            text = "Alias: ${group.altTitles.take(2).joinToString(" · ")}",
                            style = MaterialTheme.typography.labelSmall.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = if (group.candidates.size >= 2) {
                            "Ketemu di $sourceNamesText · ketuk untuk preview"
                        } else {
                            "Ketemu di $sourceNamesText · ketuk untuk preview"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (group.genres.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            group.genres.take(3).forEach { g ->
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
                        val chSuffix = if (candidate.totalChapters > 0L) " (${candidate.totalChapters} bab)" else ""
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCandidateId by remember(group.normalizedKey, initialCandidateId) {
        mutableStateOf(
            initialCandidateId
                ?.takeIf { id -> group.candidates.any { it.candidateId == id } }
                ?: group.candidates.firstOrNull()?.candidateId
        )
    }
    val selected = group.candidates.firstOrNull { it.candidateId == selectedCandidateId }
        ?: group.candidates.first()
    val isSaving = savingCandidateId == selected.candidateId
    val previewGenres = remember(selected, group) {
        (selected.rawTags + group.genres).map { it.trim() }.filter { it.isNotBlank() }.distinct().take(6)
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
                ManhwaCoverImage(
                    coverUrl = selected.coverUrl.ifBlank { group.coverUrl },
                    contentDescription = selected.title,
                    modifier = Modifier.size(width = 96.dp, height = 136.dp),
                    cornerRadius = 16,
                    refererUrl = selected.coverRefererUrl.ifBlank { group.coverRefererUrl }.ifBlank { selected.sourceUrl }
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selected.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (group.matchLabel.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = when (group.matchTier) {
                                MatchTier.DIRECT -> MaterialTheme.colorScheme.primaryContainer
                                MatchTier.RELATED -> MaterialTheme.colorScheme.secondaryContainer
                                MatchTier.OTHER_SOURCE -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = group.matchLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (group.matchTier) {
                                    MatchTier.DIRECT -> MaterialTheme.colorScheme.onPrimaryContainer
                                    MatchTier.RELATED -> MaterialTheme.colorScheme.onSecondaryContainer
                                    MatchTier.OTHER_SOURCE -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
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
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = selected.status.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (selected.totalChapters > 0L) {
                            Text(
                                text = "· ${selected.totalChapters} bab",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
                    if (alreadyInLibrary) {
                        Text(
                            text = "Sudah tersimpan di pustakamu",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }

            if (group.altTitles.isNotEmpty()) {
                Text(
                    text = "Judul lain: ${group.altTitles.take(4).joinToString(" · ")}",
                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (group.candidates.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Pilih Sumber Scanlation",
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
                                    val ch = if (c.totalChapters > 0L) " (${c.totalChapters})" else ""
                                    Text("${c.sourceName}$ch")
                                }
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Sumber: ${selected.sourceName}" +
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
                    text = "Sinopsis",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = selected.synopsis.ifBlank {
                        "Sinopsis belum tersedia dari ${selected.sourceName}. Simpan & lihat bab untuk memuat detail terbaru."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                        Text("Simpan", maxLines = 1)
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
                    Text("Simpan & Lihat Bab", maxLines = 1)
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
    onOpenSourceWebView: (ManhwaSource) -> Unit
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
                text = "Tambah Bacaan & Situs",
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
                        text = "Ambil Bacaan Baru (Maks. 50 judul)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Judul dengan bab sampel kosong akan dilewati otomatis supaya semua bacaan yang masuk bisa dibuka.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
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
                            if (selectedGenre.isBlank()) "Ambil Bacaan Baru" else "Ambil $selectedGenre Baru"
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

            sources.forEach { src ->
                val isMangaDex = src.adapter() == AdapterType.MANGADEX ||
                    src.name.contains("mangadex", true)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(src.name, style = MaterialTheme.typography.titleSmall)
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
                            checked = src.enabled,
                            onCheckedChange = { onToggleEnabled(src, it) },
                            modifier = Modifier.testTag("source_switch_${src.id}")
                        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchSourceStatusesCard(
    statuses: List<SourceStatusSummary>,
    sources: List<ManhwaSource>,
    isEn: Boolean,
    expandedSourceName: String?,
    onToggleExpand: (String) -> Unit,
    onOpenWebViewVerify: (sourceName: String, targetUrl: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeStatus = statuses.firstOrNull { it.sourceName == expandedSourceName }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        modifier = modifier.testTag("smart_search_status_bar")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isEn) "Source Fetch Status (tap for details)" else "Status Fetch Sumber (ketuk untuk detail)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                statuses.forEach { st ->
                    val slug = st.sourceName.lowercase().replace(Regex("[^a-z0-9]+"), "_")
                    val isSelected = expandedSourceName == st.sourceName
                    val isBlocked = st.failureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE ||
                        st.failureCategory == FetchFailureCategory.ACCESS_DENIED_403 ||
                        (!st.success && st.httpCode == 403)
                    val chipBg = when {
                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                        st.success && st.fetchState == SourceFetchState.PARTIAL -> MaterialTheme.colorScheme.secondaryContainer
                        st.success -> MaterialTheme.colorScheme.surface
                        isBlocked -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                        else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    }
                    val badgeText = when {
                        st.success && st.itemCount > 0 -> "${st.sourceName} (${st.itemCount})"
                        st.success -> "${st.sourceName} (0)"
                        st.httpCode > 0 -> "${st.sourceName} · ${st.httpCode}"
                        st.fetchState == SourceFetchState.TIMEOUT -> "${st.sourceName} · Timeout"
                        else -> "${st.sourceName} · Gagal"
                    }
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = chipBg,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            }
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .clickable { onToggleExpand(st.sourceName) }
                            .testTag("search_status_chip_$slug")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = when {
                                    st.success -> Icons.Rounded.CheckCircle
                                    isBlocked -> Icons.Rounded.WarningAmber
                                    else -> Icons.Rounded.ErrorOutline
                                },
                                contentDescription = null,
                                tint = when {
                                    st.success -> MaterialTheme.colorScheme.tertiary
                                    isBlocked -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            if (activeStatus != null) {
                val activeSlug = activeStatus.sourceName.lowercase().replace(Regex("[^a-z0-9]+"), "_")
                val canOpenWebView = activeStatus.failureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE ||
                    activeStatus.failureCategory == FetchFailureCategory.ACCESS_DENIED_403 ||
                    (!activeStatus.success && activeStatus.httpCode == 403)
                val targetUrl = activeStatus.finalUrl.ifBlank { activeStatus.endpointUrl }.ifBlank {
                    sources.firstOrNull { it.name.equals(activeStatus.sourceName, ignoreCase = true) }?.baseUrl.orEmpty()
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_status_detail_$activeSlug")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = activeStatus.sourceName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = buildString {
                                    append(activeStatus.fetchState.name)
                                    if (activeStatus.httpCode > 0) append(" · HTTP ${activeStatus.httpCode}")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (activeStatus.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = friendlySourceStatusMessage(activeStatus, isEn = isEn),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (activeStatus.failureCategory != FetchFailureCategory.NONE) {
                            Text(
                                text = "Kategori: ${activeStatus.failureCategory.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val shownUrl = activeStatus.finalUrl.ifBlank { activeStatus.endpointUrl }
                        if (shownUrl.isNotBlank()) {
                            Text(
                                text = "URL: $shownUrl",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (activeStatus.contentType.isNotBlank()) {
                            Text(
                                text = "Content-Type: ${activeStatus.contentType}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (activeStatus.errorDetail.isNotBlank()) {
                            Text(
                                text = activeStatus.errorDetail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (activeStatus.responseSnippet.isNotBlank()) {
                            Text(
                                text = activeStatus.responseSnippet,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (canOpenWebView && targetUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = { onOpenWebViewVerify(activeStatus.sourceName, targetUrl) },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("search_status_webview_$activeSlug")
                            ) {
                                Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isEn) "Verify in WebView" else "Verifikasi WebView")
                            }
                        }
                    }
                }
            }
        }
    }
}

