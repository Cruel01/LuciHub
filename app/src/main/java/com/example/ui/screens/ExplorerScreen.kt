package com.example.ui.screens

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
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AdapterType
import com.example.data.model.CanonicalGenres
import com.example.data.model.ManhwaItem
import com.example.data.model.ManhwaSource
import com.example.data.model.ManhwaStatus
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.QuickPlusButton
import com.example.viewmodel.HalamanUiState

@Composable
fun ExplorerScreen(
    state: HalamanUiState,
    onSearchChange: (String) -> Unit,
    onToggleSourceFilter: (String) -> Unit,
    onToggleGenreFilter: (String) -> Unit,
    onClearFilters: () -> Unit,
    onSyncAll: () -> Unit,
    onNormalizeGenresAi: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onToggleFavorite: (ManhwaItem) -> Unit,
    onSaveManhwa: (
        existingId: String?, title: String, author: String, synopsis: String, coverUrl: String,
        status: ManhwaStatus, rating: Double, totalChapters: Long, rawTagsCsv: String,
        normalizedGenres: List<String>, sourceName: String, sourceUrl: String
    ) -> Unit,
    onDeleteManhwa: (String) -> Unit,
    onSaveSource: (String?, String, String, AdapterType, Boolean) -> Unit,
    onToggleSourceEnabled: (ManhwaSource, Boolean) -> Unit,
    onDeleteSource: (String) -> Unit
) {
    var showSourcesSheet by remember { mutableStateOf(false) }
    var editingManhwa by remember { mutableStateOf<ManhwaItem?>(null) }
    var showAddManhwaDialog by remember { mutableStateOf(false) }

    val availableSourceNames = remember(state.sources, state.library) {
        (state.sources.map { it.name } + state.library.flatMap { it.sourceNames }).distinct()
    }

    val filteredLibrary = remember(
        state.library,
        state.searchQuery,
        state.selectedSourceFilters,
        state.selectedGenreFilters
    ) {
        state.library.filter { item ->
            val matchesQuery = state.searchQuery.isBlank() ||
                item.title.contains(state.searchQuery, ignoreCase = true) ||
                item.author.contains(state.searchQuery, ignoreCase = true) ||
                item.synopsis.contains(state.searchQuery, ignoreCase = true)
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
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    EditorialTitleText(
                        primary = "Jelajah",
                        secondary = "${filteredLibrary.size} hasil",
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { showSourcesSheet = true },
                        modifier = Modifier.testTag("manage_sources_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = "Kelola sumber situs",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Search bar
            item {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Cari judul, penulis, atau sinopsis...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Hapus pencarian")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .testTag("explorer_search_input")
                )
            }

            // Multi-Source HTTP GET & AI Normalization Actions
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onSyncAll,
                        enabled = !state.isSyncingSources,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("sync_sources_button")
                    ) {
                        if (state.isSyncingSources) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isSyncingSources) "Mengambil..." else "Sinkronkan", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onNormalizeGenresAi,
                        enabled = !state.isNormalizingAi,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("normalize_genres_ai_button")
                    ) {
                        if (state.isNormalizingAi) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isNormalizingAi) "AI Proses..." else "Rapikan Genre", maxLines = 1)
                    }
                }
            }

            if (state.syncReport != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        Text(
                            text = state.syncReport,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Concurrent Source Filters
            if (availableSourceNames.isNotEmpty()) {
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(availableSourceNames) { srcName ->
                            val selected = srcName in state.selectedSourceFilters
                            FilterChip(
                                selected = selected,
                                onClick = { onToggleSourceFilter(srcName) },
                                label = { Text(srcName, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }
            }

            // Concurrent Normalized Genre Filters
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.selectedGenreFilters.isNotEmpty() || state.selectedSourceFilters.isNotEmpty()) {
                        item {
                            FilterChip(
                                selected = false,
                                onClick = onClearFilters,
                                label = { Text("Reset Filter") },
                                leadingIcon = { Icon(Icons.Rounded.Clear, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                    items(CanonicalGenres.ALL) { genre ->
                        val selected = genre in state.selectedGenreFilters
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleGenreFilter(genre) },
                            label = { Text(genre, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }
            }

            if (filteredLibrary.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Belum ada judul yang cocok",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Ketuk Sinkronkan untuk mengambil library live dari situs sumber, atau tombol + untuk menambah manhwa secara manual.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filteredLibrary, key = { it.id }) { item ->
                    ExplorerManhwaRow(
                        item = item,
                        onOpen = { onOpenDetail(item.id) },
                        onToggleFavorite = { onToggleFavorite(item) },
                        onEdit = { editingManhwa = item },
                        onDelete = { onDeleteManhwa(item.id) },
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddManhwaDialog = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 100.dp)
                .testTag("add_manhwa_fab")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Tambah manhwa manual")
        }
    }

    if (showSourcesSheet) {
        ManageSourcesSheet(
            sources = state.sources,
            onDismiss = { showSourcesSheet = false },
            onSaveSource = onSaveSource,
            onToggleEnabled = onToggleSourceEnabled,
            onDeleteSource = onDeleteSource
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
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onOpen() }
            .testTag("explorer_row_${item.id}")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            ManhwaCoverImage(
                coverUrl = item.coverUrl,
                contentDescription = item.title,
                modifier = Modifier.size(width = 74.dp, height = 104.dp),
                cornerRadius = 14
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.sourceNames.joinToString(" · ").ifBlank { "Manual" }} · ${item.statusEnum().label}",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManageSourcesSheet(
    sources: List<ManhwaSource>,
    onDismiss: () -> Unit,
    onSaveSource: (String?, String, String, AdapterType, Boolean) -> Unit,
    onToggleEnabled: (ManhwaSource, Boolean) -> Unit,
    onDeleteSource: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var selectedAdapter by remember { mutableStateOf(AdapterType.HEAN_CMS) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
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
                text = "Sumber Situs & API",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "Hubungkan situs berbasis HeanCMS (seperti luacomic.org), MangaDex API, WordPress Madara, atau feed JSON kustom.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            sources.forEach { src ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(src.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${src.baseUrl} (${src.adapter().label})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                src.lastSyncStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2
                            )
                        }
                        Switch(
                            checked = src.enabled,
                            onCheckedChange = { onToggleEnabled(src, it) }
                        )
                        IconButton(onClick = { onDeleteSource(src.id) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Hapus sumber ${src.name}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text("Tambah Sumber Baru", style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama Sumber") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("URL Dasar (cth: https://luacomic.org)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(AdapterType.entries.filter { it != AdapterType.MANUAL }) { type ->
                    FilterChip(
                        selected = selectedAdapter == type,
                        onClick = { selectedAdapter = type },
                        label = { Text(type.label, maxLines = 1) }
                    )
                }
            }
            Button(
                onClick = {
                    if (name.isNotBlank() && url.isNotBlank()) {
                        onSaveSource(null, name, url, selectedAdapter, true)
                        name = ""
                        url = ""
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Simpan Sumber")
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
                    modifier = Modifier.fillMaxWidth().testTag("crud_title_input")
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("Penulis / Studio") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = chaptersText,
                    onValueChange = { chaptersText = it.filter(Char::isDigit) },
                    label = { Text("Jumlah Bab") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = coverUrl,
                    onValueChange = { coverUrl = it },
                    label = { Text("URL Sampul (opsional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rawTagsCsv,
                    onValueChange = { rawTagsCsv = it },
                    label = { Text("Tag Mentah (pisah koma)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = synopsis,
                    onValueChange = { synopsis = it },
                    label = { Text("Sinopsis") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Status", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ManhwaStatus.ONGOING, ManhwaStatus.COMPLETED, ManhwaStatus.HIATUS).forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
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
                modifier = Modifier.testTag("crud_save_button")
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
