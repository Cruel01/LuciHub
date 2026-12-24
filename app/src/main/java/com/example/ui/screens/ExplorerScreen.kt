package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import com.example.core.LocalAppStrings
import com.example.core.formatRelativeTime
import com.example.data.model.AdapterType
import com.example.data.model.CanonicalGenres
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.data.model.MatchKind
import com.example.data.model.SmartSearchCandidate
import com.example.data.model.SmartSearchGroup
import com.example.data.model.TitleMatchHelper
import com.example.data.model.curatedBuiltInSources
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.FloatingTopBarSurface
import com.example.ui.components.GlobeLanguageButton
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.QuickPlusButton
import com.example.ui.components.SourceBadgePill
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
    onToggleSourceEnabled: (ManhwaSource, Boolean) -> Unit
) {
    val strings = LocalAppStrings.current
    var editingManhwa by remember { mutableStateOf<ManhwaItem?>(null) }
    var showAddManhwaDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showFetchPickerSheet by remember { mutableStateOf(false) }
    val sortedSources = remember(state.sources) { curatedBuiltInSources(state.sources) }

    val hasLibraryItems = state.library.isNotEmpty()
    val activeFilterCount = state.selectedSourceFilters.size + state.selectedGenreFilters.size
    // Only show source chips for sources that actually have fetched books
    val fetchedSourceNames = remember(state.library) {
        state.library.flatMap { it.sourceNames }.distinct()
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 104.dp, bottom = 128.dp),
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .testTag("explorer_search_input")
                )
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
                            Icon(Icons.Rounded.CompareArrows, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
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

            // Filters ONLY appear once readings have been fetched successfully
            item {
                AnimatedVisibility(
                    visible = hasLibraryItems,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Left Grid icon button to open full filter popup sheet without horizontal scrolling
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (activeFilterCount > 0) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (activeFilterCount > 0) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { showFilterSheet = true }
                                .testTag("open_filter_grid_button")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(width = 48.dp, height = 56.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GridView,
                                    contentDescription = "Buka semua filter",
                                    tint = if (activeFilterCount > 0) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                                if (activeFilterCount > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(50.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                    ) {
                                        Text(
                                            text = "$activeFilterCount",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (fetchedSourceNames.isNotEmpty()) {
                                LazyRow(
                                    contentPadding = PaddingValues(end = 18.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(fetchedSourceNames) { srcName ->
                                        val selected = srcName in state.selectedSourceFilters
                                        FilterChip(
                                            selected = selected,
                                            onClick = { onToggleSourceFilter(srcName) },
                                            shape = RoundedCornerShape(50.dp),
                                            label = { Text(srcName, maxLines = 1) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        )
                                    }
                                }
                            }
                            LazyRow(
                                contentPadding = PaddingValues(end = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (activeFilterCount > 0) {
                                    item {
                                        FilterChip(
                                            selected = false,
                                            onClick = onClearFilters,
                                            shape = RoundedCornerShape(50.dp),
                                            label = { Text(strings.resetFilter) },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.Clear,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                                items(CanonicalGenres.ALL) { genre ->
                                    val selected = genre in state.selectedGenreFilters
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onToggleGenreFilter(genre) },
                                        shape = RoundedCornerShape(50.dp),
                                        label = { Text(genre, maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (filteredLibrary.isEmpty()) {
                val hasActiveSearchQuery = state.searchQuery.isNotBlank()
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
                                    else -> "Ketuk tombol Fetch di kanan bawah untuk memilih situs dan genre yang ingin diambil."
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
                                // Keep AI Tag & Manual Add as small subtle buttons inside the empty card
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

                // Smart Global Search Results (grouped by title with scanlation choices)
                if (hasActiveSearchQuery && state.smartSearchHasSearched && !state.isSearchingGlobal) {
                    if (state.smartSearchVariants.isNotEmpty()) {
                        item {
                            AnimatedVisibility(
                                visible = state.smartSearchVariants.isNotEmpty(),
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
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
                    }
                    if (state.smartSearchResults.isNotEmpty()) {
                        item {
                            Text(
                                text = "Ditemukan ${state.smartSearchResults.size} judul terdekat di situs scanlation",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                            )
                        }
                        items(state.smartSearchResults, key = { "smart_${it.normalizedKey}" }) { group ->
                            SmartSearchGroupCard(
                                group = group,
                                savingCandidateId = state.savingSmartCandidateId,
                                onSelectCandidate = onSaveSmartCandidate,
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                        }
                    } else {
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Belum ditemukan di 6 situs scanlation",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    state.smartSearchStatuses.forEach { st ->
                                        Text(
                                            text = "${st.sourceName}: ${if (st.success) "0 hasil" else st.message}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (st.success) MaterialTheme.colorScheme.onSurfaceVariant
                                            else MaterialTheme.colorScheme.error,
                                            maxLines = 2
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                items(filteredLibrary, key = { it.id }) { item ->
                    ExplorerManhwaRow(
                        item = item,
                        langCode = strings.langCode,
                        onOpen = { onOpenDetail(item.id) },
                        onToggleFavorite = { onToggleFavorite(item) },
                        onEdit = { editingManhwa = item },
                        onDelete = { onDeleteManhwa(item.id) },
                        modifier = Modifier.padding(horizontal = 18.dp)
                    )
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
                            imageVector = Icons.Rounded.Dns,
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

        // Floating Fetch pill opens the Source & Genre Picker popup first
        FloatingActionButton(
            onClick = { if (!state.isSyncingSources) showFetchPickerSheet = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(50.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = 98.dp)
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
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = if (state.isSyncingSources) strings.syncingLabel else strings.fetchButton,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }

    if (showFetchPickerSheet) {
        FetchSourceGenreSheet(
            sources = sortedSources,
            onDismiss = { showFetchPickerSheet = false },
            onOpenManageSources = {
                showFetchPickerSheet = false
                onOpenSourcesSheet()
            },
            onStartFetch = { selectedIds, targetGenre ->
                showFetchPickerSheet = false
                onSyncSelected(selectedIds, targetGenre)
            }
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
            onDismiss = onDismissSourcesSheet,
            onToggleEnabled = onToggleSourceEnabled,
            onRestoreDefaults = onRestoreDefaultSources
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExplorerManhwaRow(
    item: ManhwaItem,
    langCode: String,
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
                    cornerRadius = 14
                )
                SourceBadgePill(
                    sourceName = srcName,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                )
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
private fun SmartSearchGroupCard(
    group: SmartSearchGroup,
    savingCandidateId: String?,
    onSelectCandidate: (SmartSearchCandidate) -> Unit,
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
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                ManhwaCoverImage(
                    coverUrl = group.coverUrl,
                    contentDescription = group.displayTitle,
                    modifier = Modifier.size(width = 66.dp, height = 94.dp),
                    cornerRadius = 12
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
                            "Ada di $sourceNamesText — mau pilih yang mana?"
                        } else {
                            "Ketemu di $sourceNamesText"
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
                    val isSavingThis = savingCandidateId == candidate.candidateId
                    FilledTonalButton(
                        onClick = { onSelectCandidate(candidate) },
                        enabled = savingCandidateId == null,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("smart_pick_${candidate.sourceName.lowercase()}")
                    ) {
                        if (isSavingThis) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        } else {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        val chSuffix = if (candidate.totalChapters > 0L) " (${candidate.totalChapters} bab)" else ""
                        Text("Pilih ${candidate.sourceName}$chSuffix", maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FetchSourceGenreSheet(
    sources: List<ManhwaSource>,
    onDismiss: () -> Unit,
    onOpenManageSources: () -> Unit,
    onStartFetch: (selectedSourceIds: Set<String>, targetGenre: String) -> Unit
) {
    val selectableSources = remember(sources) {
        sources.filter { it.adapter() != AdapterType.MANUAL }
    }
    var selectedIds by remember(selectableSources) {
        val enabled = selectableSources.filter { it.enabled }.map { it.id }.toSet()
        mutableStateOf(
            enabled.ifEmpty {
                selectableSources
                    .filter { it.id == "src_luacomic" || it.name.contains("lua", true) }
                    .map { it.id }
                    .toSet()
                    .ifEmpty { selectableSources.take(1).map { it.id }.toSet() }
            }
        )
    }
    var selectedGenre by remember { mutableStateOf("") }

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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Pilih Sumber & Genre",
                    style = MaterialTheme.typography.headlineSmall
                )
                TextButton(
                    onClick = onOpenManageSources,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Situs & API")
                }
            }

            Text(
                text = "Pilih situs tujuan • semua komik bergambar (tanpa novel)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                selectableSources.forEach { src ->
                    val checked = src.id in selectedIds
                    val isMangaDex = src.adapter() == AdapterType.MANGADEX ||
                        src.name.contains("mangadex", true)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                selectedIds = if (checked) selectedIds - src.id else selectedIds + src.id
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedIds = if (isChecked) selectedIds + src.id else selectedIds - src.id
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(src.name, style = MaterialTheme.typography.titleSmall)
                                if (isMangaDex) {
                                    Text(
                                        text = "Perlu VPN/WARP di beberapa jaringan",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            Text(
                text = "Fokus Genre (lebih ringan & akurat)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedGenre.isBlank(),
                    onClick = { selectedGenre = "" },
                    shape = RoundedCornerShape(50.dp),
                    label = { Text("Semua") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
                CanonicalGenres.ALL.forEach { genre ->
                    val active = selectedGenre == genre
                    FilterChip(
                        selected = active,
                        onClick = { selectedGenre = if (active) "" else genre },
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
                onClick = { onStartFetch(selectedIds, selectedGenre) },
                enabled = selectedIds.isNotEmpty(),
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("fetch_picker_start_button")
            ) {
                val genreText = selectedGenre.ifBlank { "Semua" }
                Text("Fetch $genreText • ${selectedIds.size} situs")
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManageSourcesSheet(
    sources: List<ManhwaSource>,
    onDismiss: () -> Unit,
    onToggleEnabled: (ManhwaSource, Boolean) -> Unit,
    onRestoreDefaults: () -> Unit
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Situs & API",
                style = MaterialTheme.typography.headlineSmall
            )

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
                        }
                        Switch(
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
