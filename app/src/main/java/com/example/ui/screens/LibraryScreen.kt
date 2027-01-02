package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.LuciHubTheme
import com.example.ui.theme.luciHubScreenBackground
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.LocalAppStrings
import com.example.data.model.BookmarkType
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.computeUnreadChaptersCount
import com.example.ui.components.DeleteAllReadingsDialog
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.FloatingTopBarSurface
import com.example.ui.components.GlobeLanguageButton
import com.example.ui.components.IosSegmentOption
import com.example.ui.components.IosSegmentedPill
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.MotionTokens
import com.example.ui.components.SourceBadgePill
import com.example.ui.components.UnreadChaptersBadge
import com.example.ui.components.formatDurationIndonesian
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic
import com.example.viewmodel.HalamanUiState

private enum class LibraryTab {
    FAVORITES,
    PAGES,
    OFFLINE,
    HISTORY
}

@Composable
fun LibraryScreen(
    state: HalamanUiState,
    onOpenDetail: (String) -> Unit,
    onOpenReader: (String, String?) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDeleteOffline: (String) -> Unit,
    onSyncAll: () -> Unit,
    onToggleLanguage: () -> Unit,
    onDeleteAllReadings: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
    var activeTab by remember { mutableStateOf(LibraryTab.FAVORITES) }
    var selectedShelfFilter by remember { mutableStateOf<ReadingShelfStatus?>(null) }
    var showDeleteAllDialog by remember { mutableStateOf(false) }

    val allShelvedBooks = remember(state.library) {
        state.library.filter { it.favorite || it.readingShelfStatus() != ReadingShelfStatus.NONE }
    }
    val favoriteBooks = remember(allShelvedBooks, selectedShelfFilter) {
        if (selectedShelfFilter == null) allShelvedBooks
        else allShelvedBooks.filter { it.readingShelfStatus() == selectedShelfFilter }
    }
    val pageBookmarks = remember(state.bookmarks) {
        state.bookmarks.filter { it.typeEnum() == BookmarkType.PAGE }
    }
    val progressByManhwaId = remember(state.progressList) {
        state.progressList.associateBy { it.manhwaId }
    }

    val totalCount = when (activeTab) {
        LibraryTab.FAVORITES -> favoriteBooks.size
        LibraryTab.PAGES -> pageBookmarks.size
        LibraryTab.OFFLINE -> state.offlineChapters.size
        LibraryTab.HISTORY -> state.progressList.size
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .luciHubScreenBackground()
    ) {
        FloatingTopBarSurface {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                EditorialTitleText(
                    primary = strings.libraryTitle,
                    secondary = if (isEn) {
                        if (totalCount == 1) "1 item" else "$totalCount items"
                    } else {
                        "$totalCount item"
                    },
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.library.isNotEmpty()) {
                        IconButton(
                            onClick = { showDeleteAllDialog = true },
                            enabled = !state.isSyncingSources,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("library_delete_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = if (isEn) "Delete all readings" else "Hapus semua bacaan",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    GlobeLanguageButton(
                        langCode = strings.langCode,
                        onClick = onToggleLanguage
                    )
                }
            }
        }

        val tabOptions = remember(strings) {
            LibraryTab.entries.map { tab ->
                val lbl = when (tab) {
                    LibraryTab.FAVORITES -> strings.tabFavorites
                    LibraryTab.PAGES -> strings.tabPages
                    LibraryTab.OFFLINE -> strings.tabOffline
                    LibraryTab.HISTORY -> strings.tabHistory
                }
                IosSegmentOption(
                    value = tab,
                    label = lbl,
                    testTag = "library_tab_${tab.name.lowercase()}"
                )
            }
        }
        IosSegmentedPill(
            options = tabOptions,
            selectedValue = activeTab,
            onSelect = { activeTab = it },
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
        )

        if (activeTab == LibraryTab.FAVORITES && allShelvedBooks.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val allShelfInteraction = remember { MutableInteractionSource() }
                FilterChip(
                    selected = selectedShelfFilter == null,
                    onClick = { selectedShelfFilter = null },
                    interactionSource = allShelfInteraction,
                    shape = RoundedCornerShape(50.dp),
                    label = {
                        Text(
                            "${if (isEn) "All" else "Semua"} (${allShelvedBooks.size})",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .pressScale(allShelfInteraction, pressedScale = 0.95f)
                        .testTag("library_shelf_all")
                )
                ReadingShelfStatus.SHELVES.forEach { shelf ->
                    val count = allShelvedBooks.count { it.readingShelfStatus() == shelf }
                    val shelfInteraction = remember { MutableInteractionSource() }
                    FilterChip(
                        selected = selectedShelfFilter == shelf,
                        onClick = { selectedShelfFilter = shelf },
                        interactionSource = shelfInteraction,
                        shape = RoundedCornerShape(50.dp),
                        label = {
                            Text(
                                "${shelf.displayLabel(isEn = isEn)} ($count)",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .pressScale(shelfInteraction, pressedScale = 0.95f)
                            .testTag("library_shelf_${shelf.name.lowercase()}")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        val reduceMotion = LocalReduceMotion.current
        AnimatedContent(
            targetState = activeTab,
            transitionSpec = {
                MotionTokens.tabTransition(
                    forward = targetState.ordinal >= initialState.ordinal,
                    reduceMotion = reduceMotion
                )
            },
            label = "libraryTabContent",
            modifier = Modifier.weight(1f)
        ) { currentTab ->
            val currentTabCount = when (currentTab) {
                LibraryTab.FAVORITES -> favoriteBooks.size
                LibraryTab.PAGES -> pageBookmarks.size
                LibraryTab.OFFLINE -> state.offlineChapters.size
                LibraryTab.HISTORY -> state.progressList.size
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (currentTabCount == 0) {
                    item {
                        val currentTabLabel = when (currentTab) {
                            LibraryTab.FAVORITES -> strings.tabFavorites
                            LibraryTab.PAGES -> strings.tabPages
                            LibraryTab.OFFLINE -> strings.tabOffline
                            LibraryTab.HISTORY -> strings.tabHistory
                        }
                        LibraryEmptyState(
                            tab = currentTab,
                            tabLabel = currentTabLabel,
                            isEn = isEn
                        )
                    }
                } else {
                    when (currentTab) {
                        LibraryTab.FAVORITES -> {
                            itemsIndexed(favoriteBooks, key = { _, it -> it.id }) { _, item ->
                                val cardInteraction = remember { MutableInteractionSource() }
                                val haptics = rememberIosHaptic()
                                val g = LuciHubTheme.gradients
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, g.cardBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animateItem(
                                            fadeInSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS),
                                            placementSpec = if (reduceMotion) null else MotionTokens.iosSpring(),
                                            fadeOutSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS)
                                        )
                                        .pressScale(cardInteraction, pressedScale = 0.975f)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(g.cardSurface, RoundedCornerShape(18.dp))
                                        .clickable(
                                            interactionSource = cardInteraction,
                                            indication = LocalIndication.current
                                        ) {
                                            haptics.tick()
                                            onOpenDetail(item.id)
                                        }
                                ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(modifier = Modifier.size(width = 58.dp, height = 78.dp)) {
                                        ManhwaCoverImage(
                                            coverUrl = item.coverUrl,
                                            contentDescription = item.title,
                                            modifier = Modifier.fillMaxSize(),
                                            cornerRadius = 12,
                                            refererUrl = item.coverRefererUrl.ifBlank { item.sourceUrls.firstOrNull().orEmpty() }
                                        )
                                        SourceBadgePill(
                                            sourceName = item.sourceNames.firstOrNull().orEmpty(),
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(3.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            item.effectiveGenres().take(3).joinToString(" · ").ifBlank { item.statusEnum().displayLabel(isEn) },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            val chapterBadgeText = if (item.totalChapters > 0L) {
                                                if (isEn) "${item.totalChapters} ch" else "${item.totalChapters} bab"
                                            } else {
                                                if (isEn) "Check on open" else "Cek saat dibuka"
                                            }
                                            Text(
                                                "$chapterBadgeText · ${item.sourceNames.firstOrNull() ?: "Manual"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            val unreadCount = computeUnreadChaptersCount(item, progressByManhwaId[item.id])
                                            UnreadChaptersBadge(
                                                count = unreadCount,
                                                isEn = isEn,
                                                testTag = "library_unread_badge_${item.id}"
                                            )
                                            val shelf = item.readingShelfStatus()
                                            if (shelf != ReadingShelfStatus.NONE) {
                                                Surface(
                                                    shape = RoundedCornerShape(50.dp),
                                                    color = MaterialTheme.colorScheme.primaryContainer
                                                ) {
                                                    Text(
                                                        text = shelf.displayLabel(isEn = isEn),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        maxLines = 1,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    LibraryTab.PAGES -> {
                        items(pageBookmarks, key = { it.id }) { bm ->
                            val g = LuciHubTheme.gradients
                            val bmInteraction = remember { MutableInteractionSource() }
                            val delBmInteraction = remember { MutableInteractionSource() }
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(1.dp, g.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        fadeInSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS),
                                        placementSpec = if (reduceMotion) null else MotionTokens.iosSpring(),
                                        fadeOutSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS)
                                    )
                                    .pressScale(bmInteraction, pressedScale = 0.975f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(g.cardSurface, RoundedCornerShape(18.dp))
                                    .clickable(
                                        interactionSource = bmInteraction,
                                        indication = LocalIndication.current
                                    ) { onOpenReader(bm.manhwaId, bm.chapterId.ifBlank { null }) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ManhwaCoverImage(
                                        coverUrl = bm.coverUrl,
                                        contentDescription = bm.manhwaTitle,
                                        modifier = Modifier.size(width = 54.dp, height = 72.dp),
                                        cornerRadius = 12,
                                        refererUrl = bm.coverRefererUrl
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.manhwaTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (isEn) "Ch. ${bm.chapterNumber.toInt()} · Page ${bm.pageNumber}"
                                            else "Bab ${bm.chapterNumber.toInt()} · Halaman ${bm.pageNumber}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (bm.note.isNotBlank()) {
                                            Text(bm.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                        }
                                    }
                                    IconButton(
                                        onClick = { onDeleteBookmark(bm.id) },
                                        interactionSource = delBmInteraction,
                                        modifier = Modifier.pressScale(delBmInteraction, pressedScale = 0.9f)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = if (isEn) "Delete bookmark" else "Hapus bookmark",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LibraryTab.OFFLINE -> {
                        items(state.offlineChapters, key = { it.chapterKey }) { off ->
                            val g = LuciHubTheme.gradients
                            val offInteraction = remember { MutableInteractionSource() }
                            val delOffInteraction = remember { MutableInteractionSource() }
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(1.dp, g.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        fadeInSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS),
                                        placementSpec = if (reduceMotion) null else MotionTokens.iosSpring(),
                                        fadeOutSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS)
                                    )
                                    .pressScale(offInteraction, pressedScale = 0.975f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(g.cardSurface, RoundedCornerShape(18.dp))
                                    .clickable(
                                        interactionSource = offInteraction,
                                        indication = LocalIndication.current
                                    ) { onOpenReader(off.manhwaId, off.chapterId) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.DownloadDone,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(off.manhwaTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (isEn) "${off.chapterTitle} · Ready offline" else "${off.chapterTitle} · Siap offline",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteOffline(off.chapterKey) },
                                        interactionSource = delOffInteraction,
                                        modifier = Modifier.pressScale(delOffInteraction, pressedScale = 0.9f)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = if (isEn) "Delete download" else "Hapus unduhan",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LibraryTab.HISTORY -> {
                        items(state.progressList, key = { it.manhwaId }) { prog ->
                            val g = LuciHubTheme.gradients
                            val histInteraction = remember { MutableInteractionSource() }
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(1.dp, g.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        fadeInSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS),
                                        placementSpec = if (reduceMotion) null else MotionTokens.iosSpring(),
                                        fadeOutSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS)
                                    )
                                    .pressScale(histInteraction, pressedScale = 0.975f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(g.cardSurface, RoundedCornerShape(18.dp))
                                    .clickable(
                                        interactionSource = histInteraction,
                                        indication = LocalIndication.current
                                    ) { onOpenReader(prog.manhwaId, prog.chapterId) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ManhwaCoverImage(
                                        coverUrl = prog.coverUrl,
                                        contentDescription = prog.manhwaTitle,
                                        modifier = Modifier.size(width = 54.dp, height = 72.dp),
                                        cornerRadius = 12,
                                        refererUrl = prog.coverRefererUrl
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(prog.manhwaTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${prog.chapterTitle} · ${if (isEn) "Pg" else "Hal"} ${prog.lastPageIndex + 1}/${prog.totalPages.coerceAtLeast(1)} (${prog.percentComplete.toInt()}%)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            if (isEn) {
                                                "Duration: ${formatDurationIndonesian(prog.readingSeconds, isEn = true)}"
                                            } else {
                                                "Durasi: ${formatDurationIndonesian(prog.readingSeconds, isEn = false)}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // Bottom terracotta CTA matching left screen in reference
            item {
                Spacer(modifier = Modifier.height(8.dp))
                val g = LuciHubTheme.gradients
                Button(
                    onClick = onSyncAll,
                    enabled = !state.isSyncingSources,
                    shape = RoundedCornerShape(50.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = Color.White,
                        disabledContainerColor = Color.Transparent,
                        disabledContentColor = Color.White.copy(alpha = 0.7f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .background(g.accentFill, RoundedCornerShape(50.dp))
                        .testTag("library_sync_cta")
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (state.isSyncingSources) strings.syncingLabel else strings.syncAllSources
                        )
                    }
                }
            }
        }
    }

    if (showDeleteAllDialog) {
        DeleteAllReadingsDialog(
            totalCount = state.library.size,
            isEn = isEn,
            onConfirm = {
                showDeleteAllDialog = false
                onDeleteAllReadings()
            },
            onDismiss = { showDeleteAllDialog = false }
        )
    }
}

@Composable
private fun LibraryEmptyState(
    tab: LibraryTab,
    tabLabel: String,
    isEn: Boolean
) {
    val msg = when (tab) {
        LibraryTab.FAVORITES -> if (isEn) {
            "Tap the heart or + icon on any manhwa to access it quickly here."
        } else {
            "Ketuk ikon hati atau + pada manhwa agar cepat diakses kembali di sini."
        }
        LibraryTab.PAGES -> if (isEn) {
            "While reading, tap the bookmark icon to save an important page or scene."
        } else {
            "Saat membaca, ketuk ikon bookmark untuk menyimpan halaman atau adegan penting."
        }
        LibraryTab.OFFLINE -> if (isEn) {
            "Download chapters from a manhwa's detail page to read without internet."
        } else {
            "Unduh bab dari halaman detail manhwa agar bisa dibaca tanpa internet."
        }
        LibraryTab.HISTORY -> if (isEn) {
            "Your reading history and last page position are recorded automatically while you read."
        } else {
            "Riwayat dan posisi halaman terakhir akan tercatat otomatis saat kamu membaca."
        }
    }
    val g = LuciHubTheme.gradients
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, g.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .background(g.heroCardSurface, RoundedCornerShape(22.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_library_1798038088370),
                contentDescription = if (isEn) "Empty list" else "Daftar kosong",
                modifier = Modifier
                    .size(116.dp)
                    .clip(RoundedCornerShape(18.dp))
            )
            Text(
                text = if (isEn) "No ${tabLabel.lowercase()} yet" else "Belum ada ${tabLabel.lowercase()}",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
