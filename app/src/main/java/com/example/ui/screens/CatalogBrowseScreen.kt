package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.example.ui.theme.LuciHubTheme
import com.example.ui.theme.luciHubScreenBackground
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.LocalAppStrings
import com.example.core.formatRelativeTime
import com.example.data.browse.BrowseCategory
import com.example.data.browse.BrowseSourceState
import com.example.data.browse.BrowseSourceStatus
import com.example.data.browse.CatalogBrowseFilter
import com.example.data.browse.CatalogBrowseUiState
import com.example.data.browse.CatalogSourceVariant
import com.example.data.browse.CatalogWorkGroup
import com.example.data.model.CanonicalGenres
import com.example.data.model.ManhwaStatus
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.FloatingTopBarSurface
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.MotionTokens
import com.example.ui.components.SourceBadgePill
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CatalogBrowseScreen(
    browseState: CatalogBrowseUiState,
    onBack: () -> Unit,
    onUpdateFilter: (CatalogBrowseFilter) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onRetrySource: (String) -> Unit,
    onSaveVariant: (groupKey: String, title: String, variant: CatalogSourceVariant) -> Unit,
    onReadVariant: (groupKey: String, title: String, variant: CatalogSourceVariant) -> Unit
) {
    BackHandler { onBack() }

    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val filter = browseState.filter
    val browseKeyboardController = LocalSoftwareKeyboardController.current
    val browseFocusManager = LocalFocusManager.current

    var queryDraft by remember(filter.query) { mutableStateOf(filter.query) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var selectedGroup by remember { mutableStateOf<CatalogWorkGroup?>(null) }

    val gridState = rememberLazyGridState()
    val shouldAutoLoadMore by remember(browseState.feed.size, browseState.isLoadingMore, browseState.isInitialLoading) {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 4 &&
                !browseState.isInitialLoading &&
                !browseState.isLoadingMore &&
                browseState.sourceStates.values.any { !it.isExhausted && it.cursor != null && it.status in setOf(BrowseSourceStatus.SUCCESS, BrowseSourceStatus.EMPTY_CONFIRMED) }
        }
    }
    LaunchedEffect(shouldAutoLoadMore) {
        if (shouldAutoLoadMore) onLoadMore()
    }

    val supportedCategories = remember(browseState.availableSources, browseState.capabilitiesBySourceId, filter.selectedSourceIds) {
        val selectedIds = filter.selectedSourceIds
        val activeSources = when {
            selectedIds == null -> browseState.availableSources
            selectedIds.isEmpty() -> emptyList()
            else -> browseState.availableSources.filter { it.id in selectedIds }
        }
        activeSources.flatMap { browseState.capabilitiesBySourceId[it.id]?.categories.orEmpty() }.toSet()
    }

    val hasAnyMoreCursor = browseState.sourceStates.values.any {
        !it.isExhausted && it.cursor != null &&
            it.status in setOf(BrowseSourceStatus.SUCCESS, BrowseSourceStatus.EMPTY_CONFIRMED)
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = WindowInsets(0)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .luciHubScreenBackground()
                .padding(innerPadding)
        ) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 152.dp),
                contentPadding = PaddingValues(
                    top = 92.dp,
                    bottom = 112.dp,
                    start = 14.dp,
                    end = 14.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .testTag("browse_catalog_grid")
            ) {
                // Search + filter bar
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (isEn) {
                                "Explore live catalogs across reading sources."
                            } else {
                                "Jelajahi katalog langsung dari berbagai sumber bacaan."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = queryDraft,
                                onValueChange = { queryDraft = it },
                                placeholder = {
                                    Text(if (isEn) "Search catalog title..." else "Cari judul di katalog...")
                                },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (queryDraft.isNotBlank()) {
                                        IconButton(
                                            onClick = {
                                                queryDraft = ""
                                                if (filter.query.isNotBlank()) {
                                                    onUpdateFilter(filter.copy(query = ""))
                                                }
                                            },
                                            modifier = Modifier.testTag("browse_search_clear_button")
                                        ) {
                                            Icon(Icons.Rounded.Clear, contentDescription = if (isEn) "Clear" else "Hapus")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(50.dp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        browseFocusManager.clearFocus()
                                        browseKeyboardController?.hide()
                                        onUpdateFilter(filter.copy(query = queryDraft.trim()))
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("browse_search_input")
                            )
                            val searchBtnInteraction = remember { MutableInteractionSource() }
                            Button(
                                onClick = {
                                    haptics.tick()
                                    browseFocusManager.clearFocus()
                                    browseKeyboardController?.hide()
                                    onUpdateFilter(filter.copy(query = queryDraft.trim()))
                                },
                                interactionSource = searchBtnInteraction,
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .pressScale(searchBtnInteraction, pressedScale = 0.95f)
                                    .testTag("browse_search_button")
                            ) {
                                Text(if (isEn) "Go" else "Cari")
                            }
                        }

                        // Multi-select source chips
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item {
                                val allSelected = filter.selectedSourceIds == null
                                val allChipInteraction = remember { MutableInteractionSource() }
                                FilterChip(
                                    selected = allSelected,
                                    onClick = {
                                        haptics.tick()
                                        val nextIds: Set<String>? = if (allSelected) emptySet() else null
                                        onUpdateFilter(filter.copy(selectedSourceIds = nextIds))
                                    },
                                    interactionSource = allChipInteraction,
                                    label = { Text(if (isEn) "All Sites" else "Semua Situs") },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .pressScale(allChipInteraction, pressedScale = 0.95f)
                                        .testTag("browse_source_all_chip")
                                )
                            }
                            items(browseState.availableSources, key = { it.id }) { src ->
                                val isSelected = filter.selectedSourceIds == null || src.id in filter.selectedSourceIds
                                val srcChipInteraction = remember { MutableInteractionSource() }
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        haptics.tick()
                                        val base = filter.selectedSourceIds
                                            ?: browseState.availableSources.map { it.id }.toSet()
                                        val next = if (src.id in base) base - src.id else base + src.id
                                        onUpdateFilter(filter.copy(selectedSourceIds = next))
                                    },
                                    interactionSource = srcChipInteraction,
                                    label = { Text(src.name.removeSuffix(" API")) },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .pressScale(srcChipInteraction, pressedScale = 0.95f)
                                        .testTag("browse_source_chip_${src.id}")
                                )
                            }
                        }

                        // Category selector + genre/status filter button
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                val categories = BrowseCategory.entries.filter {
                                    it == BrowseCategory.RECENTLY_UPDATED || it in supportedCategories
                                }
                                items(categories, key = { it.name }) { cat ->
                                    val supported = supportedCategories.isEmpty() || cat in supportedCategories
                                    val catInteraction = remember { MutableInteractionSource() }
                                    FilterChip(
                                        selected = filter.category == cat,
                                        enabled = supported,
                                        onClick = {
                                            haptics.tick()
                                            onUpdateFilter(filter.copy(category = cat))
                                        },
                                        interactionSource = catInteraction,
                                        label = { Text(if (isEn) cat.labelEn else cat.labelId) },
                                        shape = RoundedCornerShape(50.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .pressScale(catInteraction, pressedScale = 0.95f)
                                            .testTag("browse_category_${cat.name}")
                                    )
                                }
                            }
                            val activeFilterCount = filter.genres.size + if (filter.status != null) 1 else 0
                            val filterBtnInteraction = remember { MutableInteractionSource() }
                            OutlinedButton(
                                onClick = {
                                    haptics.tick()
                                    showFilterSheet = true
                                },
                                interactionSource = filterBtnInteraction,
                                shape = RoundedCornerShape(50.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .pressScale(filterBtnInteraction, pressedScale = 0.95f)
                                    .testTag("browse_open_filters_button")
                            ) {
                                Icon(Icons.Rounded.FilterList, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                AnimatedContent(
                                    targetState = if (activeFilterCount > 0) "Filter ($activeFilterCount)" else "Filter",
                                    transitionSpec = { MotionTokens.statusFadeTransition(reduceMotion) },
                                    label = "browseFilterCount"
                                ) { label ->
                                    Text(label)
                                }
                            }
                        }

                        // Per-source honest status row
                        if (browseState.sourceStates.isNotEmpty()) {
                            BrowseSourceStatusStrip(
                                sourceStates = browseState.sourceStates.values.toList(),
                                isEn = isEn,
                                onRetrySource = onRetrySource
                            )
                        }
                    }
                }

                // Explicit empty-source selection prompt (never silently fallback to all)
                if (browseState.hasNoSourceSelected) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        BrowseEmptyMessageCard(
                            icon = Icons.Rounded.Public,
                            title = if (isEn) "No site selected" else "Belum ada situs dipilih",
                            subtitle = if (isEn) {
                                "Select at least one site above to display the live catalog."
                            } else {
                                "Pilih minimal satu situs untuk menampilkan katalog."
                            },
                            actionLabel = if (isEn) "Select All Sites" else "Pilih Semua Situs",
                            onAction = { onUpdateFilter(filter.copy(selectedSourceIds = null)) },
                            testTag = "browse_no_source_prompt"
                        )
                    }
                } else if (browseState.isInitialLoading && browseState.feed.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp)
                                .testTag("browse_initial_loading")
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = if (isEn) "Loading catalogs across selected sites..." else "Memuat katalog lintas situs terpilih...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (browseState.feed.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        val anyError = browseState.sourceStates.values.any {
                            it.status in setOf(
                                BrowseSourceStatus.HTTP_ERROR,
                                BrowseSourceStatus.PARSER_FAILURE,
                                BrowseSourceStatus.TIMEOUT,
                                BrowseSourceStatus.CLOUDFLARE_BLOCKED,
                                BrowseSourceStatus.RATE_LIMITED
                            )
                        }
                        BrowseEmptyMessageCard(
                            icon = if (anyError) Icons.Rounded.WarningAmber else Icons.Rounded.Search,
                            title = if (anyError) {
                                if (isEn) "Catalog could not be loaded" else "Katalog belum bisa dimuat"
                            } else {
                                if (isEn) "No matching titles" else "Tidak ada judul yang cocok"
                            },
                            subtitle = if (anyError) {
                                if (isEn) {
                                    "Check each site status chip above to retry failed sources."
                                } else {
                                    "Periksa status tiap situs di atas untuk mencoba ulang situs yang gagal."
                                }
                            } else {
                                if (isEn) {
                                    "Try adjusting your keyword, genre, or status filters."
                                } else {
                                    "Coba ubah kata kunci, filter genre, atau status seri."
                                }
                            },
                            actionLabel = if (isEn) "Reload" else "Muat Ulang",
                            onAction = onRefresh,
                            testTag = "browse_empty_card"
                        )
                    }
                } else {
                    items(browseState.feed, key = { it.groupKey }) { group ->
                        BrowseWorkCard(
                            group = group,
                            isEn = isEn,
                            onClick = { selectedGroup = group },
                            modifier = Modifier.animateItem(
                                fadeInSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS),
                                placementSpec = if (reduceMotion) null else MotionTokens.iosSpring(),
                                fadeOutSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS)
                            )
                        )
                    }
                    if (browseState.isLoadingMore || hasAnyMoreCursor) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                            ) {
                                if (browseState.isLoadingMore) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                } else {
                                    OutlinedButton(
                                        onClick = onLoadMore,
                                        shape = RoundedCornerShape(50.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("browse_load_more_button")
                                    ) {
                                        Text(if (isEn) "Load More" else "Muat Lagi")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Floating header bar
            FloatingTopBarSurface(modifier = Modifier.align(Alignment.TopCenter)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val backInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onBack,
                            interactionSource = backInteraction,
                            modifier = Modifier
                                .pressScale(backInteraction, pressedScale = 0.9f)
                                .testTag("browse_back_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = if (isEn) "Back" else "Kembali"
                            )
                        }
                        EditorialTitleText(
                            primary = if (isEn) "Browse Catalog" else "Jelajah Katalog"
                        )
                    }
                    val refreshInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = {
                            haptics.tick()
                            onRefresh()
                        },
                        interactionSource = refreshInteraction,
                        modifier = Modifier
                            .pressScale(refreshInteraction, pressedScale = 0.9f)
                            .testTag("browse_refresh_button")
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = if (isEn) "Refresh catalog" else "Muat ulang katalog",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var draftGenres by remember(filter.genres) { mutableStateOf(filter.genres) }
        var draftStatus by remember(filter.status) { mutableStateOf(filter.status) }
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = if (isEn) "Catalog Filters" else "Filter Katalog",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = if (isEn) "Genres" else "Genre",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CanonicalGenres.ALL.forEach { genre ->
                        val selected = genre in draftGenres
                        FilterChip(
                            selected = selected,
                            onClick = {
                                draftGenres = if (selected) draftGenres - genre else draftGenres + genre
                            },
                            label = { Text(genre) },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("browse_genre_chip_${genre.lowercase().replace(' ', '_')}")
                        )
                    }
                }
                Text(
                    text = if (isEn) "Series Status" else "Status Seri",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = draftStatus == null,
                        onClick = { draftStatus = null },
                        label = { Text(if (isEn) "All" else "Semua") },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    listOf(ManhwaStatus.ONGOING, ManhwaStatus.COMPLETED, ManhwaStatus.HIATUS).forEach { st ->
                        FilterChip(
                            selected = draftStatus == st,
                            onClick = { draftStatus = st },
                            label = { Text(st.displayLabel(isEn)) },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("browse_status_chip_${st.name}")
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            draftGenres = emptySet()
                            draftStatus = null
                        },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(if (isEn) "Reset" else "Atur Ulang")
                    }
                    Button(
                        onClick = {
                            showFilterSheet = false
                            onUpdateFilter(filter.copy(genres = draftGenres, status = draftStatus))
                        },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("browse_apply_filters_button")
                    ) {
                        Text(if (isEn) "Apply" else "Terapkan")
                    }
                }
            }
        }
    }

    selectedGroup?.let { group ->
        BrowseDetailSheet(
            group = group,
            isEn = isEn,
            isSaving = browseState.savingGroupKey == group.groupKey,
            onDismiss = { selectedGroup = null },
            onSave = { variant ->
                onSaveVariant(group.groupKey, group.title, variant)
            },
            onRead = { variant ->
                selectedGroup = null
                onReadVariant(group.groupKey, group.title, variant)
            }
        )
    }
}

@Composable
private fun BrowseSourceStatusStrip(
    sourceStates: List<BrowseSourceState>,
    isEn: Boolean,
    onRetrySource: (String) -> Unit
) {
    val reduceMotion = LocalReduceMotion.current
    val colorSpec = if (reduceMotion) snap<Color>() else tween<Color>(MotionTokens.INSTANT_MS)
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(sourceStates, key = { it.sourceId }) { st ->
            val shortName = st.sourceName.removeSuffix(" API").ifBlank { st.sourceId }
            val (statusLabel, isError) = when (st.status) {
                BrowseSourceStatus.LOADING -> (if (isEn) "Loading..." else "Memuat...") to false
                BrowseSourceStatus.SUCCESS -> "${st.bufferedItems.size}" to false
                BrowseSourceStatus.EMPTY_CONFIRMED -> "0" to false
                BrowseSourceStatus.EXHAUSTED -> (if (isEn) "End" else "Akhir") to false
                BrowseSourceStatus.PARSER_FAILURE -> (if (isEn) "Unavailable" else "Gangguan") to true
                BrowseSourceStatus.HTTP_ERROR -> (if (isEn) "Failed" else "Gagal") to true
                BrowseSourceStatus.TIMEOUT -> (if (isEn) "Slow" else "Lambat") to true
                BrowseSourceStatus.RATE_LIMITED -> (if (isEn) "Busy" else "Sibuk") to true
                BrowseSourceStatus.CLOUDFLARE_BLOCKED -> (if (isEn) "Blocked" else "Verifikasi") to true
                BrowseSourceStatus.UNSUPPORTED -> (if (isEn) "Unavailable" else "Tidak tersedia") to false
                BrowseSourceStatus.IDLE -> "" to false
            }
            val bgColor by animateColorAsState(
                targetValue = if (isError) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.surfaceVariant,
                animationSpec = colorSpec,
                label = "browseStatusBg_${st.sourceId}"
            )
            val borderColor by animateColorAsState(
                targetValue = if (isError) MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                animationSpec = colorSpec,
                label = "browseStatusBorder_${st.sourceId}"
            )
            val textColor by animateColorAsState(
                targetValue = if (isError) MaterialTheme.colorScheme.onErrorContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = colorSpec,
                label = "browseStatusText_${st.sourceId}"
            )
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = bgColor,
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier.testTag("browse_source_status_${st.sourceId}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(
                        start = 12.dp,
                        end = if (isError) 4.dp else 12.dp,
                        top = 4.dp,
                        bottom = 4.dp
                    )
                ) {
                    AnimatedContent(
                        targetState = Pair(st.status == BrowseSourceStatus.LOADING, "$shortName · $statusLabel"),
                        transitionSpec = { MotionTokens.statusFadeTransition(reduceMotion) },
                        label = "browseStatusLabel_${st.sourceId}"
                    ) { (loading, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = textColor,
                                maxLines = 1
                            )
                        }
                    }
                    if (isError) {
                        val retryInteraction = remember { MutableInteractionSource() }
                        TextButton(
                            onClick = { onRetrySource(st.sourceId) },
                            interactionSource = retryInteraction,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .pressScale(retryInteraction, pressedScale = 0.94f)
                                .testTag("browse_retry_source_${st.sourceId}")
                        ) {
                            Text(
                                text = if (isEn) "Retry" else "Ulang",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseWorkCard(
    group: CatalogWorkGroup,
    isEn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val firstSourceName = group.variants.firstOrNull()?.sourceName.orEmpty()
    val multiSourceCount = group.variants.size
    val g = LuciHubTheme.gradients
    val cardInteraction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, g.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .pressScale(cardInteraction, pressedScale = 0.965f)
            .background(g.cardSurface, RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = cardInteraction,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .testTag("browse_work_card_${group.groupKey}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
            ) {
                ManhwaCoverImage(
                    coverUrl = group.coverUrl,
                    contentDescription = group.title,
                    cornerRadius = 18,
                    refererUrl = group.coverRefererUrl,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.55f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.65f)
                            )
                        )
                )
                if (firstSourceName.isNotBlank()) {
                    SourceBadgePill(
                        sourceName = firstSourceName,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    )
                }
                if (multiSourceCount > 1) {
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                text = "$multiSourceCount",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                if (group.latestChapter.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = Color.Black.copy(alpha = 0.68f),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = group.latestChapter,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val metaLabel = when {
                    group.popularitySourceLabel.isNotBlank() -> group.popularitySourceLabel
                    group.orderingVerified && group.updatedAtMillis > 0L ->
                        formatRelativeTime(group.updatedAtMillis, if (isEn) "en" else "id")
                    else -> if (isEn) "Source order" else "Urutan sumber"
                }
                Text(
                    text = if (multiSourceCount > 1) {
                        if (isEn) "On $multiSourceCount sites · $metaLabel" else "Di $multiSourceCount situs · $metaLabel"
                    } else {
                        metaLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (group.genres.isNotEmpty()) {
                    Text(
                        text = group.genres.take(2).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BrowseDetailSheet(
    group: CatalogWorkGroup,
    isEn: Boolean,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (CatalogSourceVariant) -> Unit,
    onRead: (CatalogSourceVariant) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedVariant by remember(group.groupKey) { mutableStateOf(group.variants.first()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 28.dp)
                .testTag("browse_detail_sheet")
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                ManhwaCoverImage(
                    coverUrl = selectedVariant.coverUrl.ifBlank { group.coverUrl },
                    contentDescription = group.title,
                    cornerRadius = 14,
                    refererUrl = selectedVariant.coverRefererUrl.ifBlank { group.coverRefererUrl },
                    modifier = Modifier
                        .width(96.dp)
                        .aspectRatio(0.72f)
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = group.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (selectedVariant.author.isNotBlank()) {
                        Text(
                            text = selectedVariant.author,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = selectedVariant.status.displayLabel(isEn),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (group.variants.size > 1) {
                        Text(
                            text = if (isEn) "Available on ${group.variants.size} sites" else "Tersedia di ${group.variants.size} situs",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (group.genres.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    group.genres.forEach { g ->
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = g,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            Text(
                text = if (isEn) "Choose Source" else "Pilih Sumber",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                group.variants.forEach { variant ->
                    val active = variant.sourceId == selectedVariant.sourceId &&
                        variant.canonicalUrl == selectedVariant.canonicalUrl
                    val chipInteraction = remember { MutableInteractionSource() }
                    FilterChip(
                        selected = active,
                        onClick = { selectedVariant = variant },
                        interactionSource = chipInteraction,
                        label = {
                            val chSuffix = variant.latestChapter.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                            Text("${variant.sourceName.removeSuffix(" API")}$chSuffix")
                        },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .pressScale(chipInteraction, pressedScale = 0.95f)
                            .testTag("browse_variant_chip_${variant.sourceId}")
                    )
                }
            }

            if (selectedVariant.synopsis.isNotBlank()) {
                Text(
                    text = selectedVariant.synopsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val saveInteraction = remember { MutableInteractionSource() }
                val readInteraction = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = { onSave(selectedVariant) },
                    enabled = !isSaving,
                    interactionSource = saveInteraction,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .pressScale(saveInteraction, pressedScale = 0.96f)
                        .testTag("browse_save_to_library_button")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEn) "Save" else "Simpan")
                }
                Button(
                    onClick = { onRead(selectedVariant) },
                    enabled = !isSaving,
                    interactionSource = readInteraction,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .pressScale(readInteraction, pressedScale = 0.96f)
                        .testTag("browse_read_variant_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEn) "Read" else "Baca")
                }
            }
        }
    }
}

@Composable
private fun BrowseEmptyMessageCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    val g = LuciHubTheme.gradients
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, g.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp, horizontal = 8.dp)
            .background(g.heroCardSurface, RoundedCornerShape(22.dp))
            .testTag(testTag)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            val actionInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = onAction,
                interactionSource = actionInteraction,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .pressScale(actionInteraction, pressedScale = 0.95f)
            ) {
                Text(actionLabel)
            }
        }
    }
}
