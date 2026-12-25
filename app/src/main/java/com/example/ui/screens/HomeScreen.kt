package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.LocalAppStrings
import com.example.core.formatRelativeTime
import com.example.core.timeBasedGreeting
import com.example.data.model.ManhwaItem
import com.example.data.model.ReadingProgress
import com.example.ui.components.FloatingTopBarSurface
import com.example.ui.components.GlobeLanguageButton
import com.example.ui.components.LucielleBrandAvatar
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.QuickPlusButton
import com.example.ui.components.SourceBadgePill
import com.example.ui.components.ThemeQuickToggleIcon
import com.example.ui.components.formatDurationIndonesian
import com.example.viewmodel.HalamanUiState

private data class GenreTile(
    val name: String,
    val subtitle: String,
    val icon: ImageVector,
    val tint: Color
)

private val homeGenreTiles = listOf(
    GenreTile("Action", "Laga cepat", Icons.Rounded.Bolt, Color(0xFFD76E3F)),          // Fox jacket orange
    GenreTile("Romance", "Hangat", Icons.Rounded.Favorite, Color(0xFFB54B45)),         // Crimson scarf
    GenreTile("Fantasy", "Dunia sihir", Icons.Rounded.AutoFixHigh, Color(0xFF48787C)), // Icon muted teal
    GenreTile("Comedy", "Santai", Icons.Rounded.SentimentVerySatisfied, Color(0xFFD8A85B)), // Blonde gold
    GenreTile("Murim", "Pendekar", Icons.Rounded.LocalFireDepartment, Color(0xFF9E4A37)),   // Rust bark
    GenreTile("Slice of Life", "Harian", Icons.Rounded.Spa, Color(0xFF489964))         // Emerald eye green
)

@Composable
fun HomeScreen(
    state: HalamanUiState,
    isDarkNow: Boolean,
    onGenreClick: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onResumeReading: (ManhwaItem) -> Unit,
    onToggleFavorite: (ManhwaItem) -> Unit,
    onSyncSources: () -> Unit,
    onGenerateAiRecommendations: () -> Unit,
    onOpenSettings: () -> Unit,
    onQuickThemeTap: () -> Unit,
    onToggleLanguage: () -> Unit,
    onOpenExplorer: () -> Unit
) {
    val strings = LocalAppStrings.current
    val libraryById = remember(state.library) { state.library.associateBy { it.id } }

    // Storefront curation lists
    val trendingList = remember(state.library) {
        state.library.sortedWith(
            compareByDescending<ManhwaItem> { if (it.favorite) 1 else 0 }
                .thenByDescending { it.rating }
                .thenByDescending { it.totalChapters }
        ).take(10)
    }
    val latestUpdatesList = remember(state.library) {
        state.library.sortedByDescending { it.effectiveUpdatedMillis() }.take(8)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = statusTop + 84.dp, bottom = navBottom + 104.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // --- Warm Featured Storefront Banner ---
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .height(158.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .clickable { onOpenExplorer() }
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_lucihub_reading_banner_1798085016018),
                        contentDescription = "Banner membaca LuciHub",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(0xD9192628),
                                        Color(0x55192628),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = timeBasedGreeting(strings.langCode),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFF6D9BF)
                            )
                            Text(
                                text = strings.bannerHeadline,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White
                            )
                        }
                        Button(
                            onClick = onOpenExplorer,
                            shape = RoundedCornerShape(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("home_explore_chip")
                        ) {
                            Icon(
                                Icons.Rounded.Explore,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.bannerCtaSync,
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // --- Continue Reading ---
            if (state.progressList.isNotEmpty()) {
                item {
                    SectionHeading(
                        title = strings.sectionContinue,
                        trailing = "${state.progressList.size}"
                    )
                }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.progressList.take(8), key = { it.manhwaId }) { prog ->
                            val item = libraryById[prog.manhwaId]
                            ContinueReadingCard(
                                progress = prog,
                                sourceName = item?.sourceNames?.firstOrNull().orEmpty(),
                                onClick = {
                                    if (item != null) onResumeReading(item)
                                    else onOpenDetail(prog.manhwaId)
                                }
                            )
                        }
                    }
                }
            }

            // --- Storefront Section 1: Rekomendasi untukmu ---
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = strings.sectionRecommended,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    TextButton(
                        onClick = onGenerateAiRecommendations,
                        enabled = !state.isRecommendingAi,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.testTag("home_refresh_ai_recs")
                    ) {
                        if (state.isRecommendingAi) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Text(
                                text = if (state.recommendations.isEmpty()) strings.analyzeAi else strings.refresh,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (state.aiErrorMessage != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                    ) {
                        Text(
                            text = state.aiErrorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            if (state.recommendations.isNotEmpty()) {
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.recommendations, key = { it.id.ifBlank { it.manhwaId } }) { rec ->
                            val item = libraryById[rec.manhwaId]
                            RecommendationCard(
                                title = rec.title,
                                coverUrl = rec.coverUrl,
                                sourceName = item?.sourceNames?.firstOrNull().orEmpty(),
                                score = rec.matchScore.toInt(),
                                reason = rec.reason,
                                isFavorite = item?.favorite ?: false,
                                onOpen = { onOpenDetail(rec.manhwaId) },
                                onQuickBookmark = { if (item != null) onToggleFavorite(item) }
                            )
                        }
                    }
                }
            } else if (state.library.isNotEmpty()) {
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.library.shuffled().take(6), key = { "pick_${it.id}" }) { item ->
                            CompactManhwaCard(
                                item = item,
                                rankBadge = null,
                                onOpen = { onOpenDetail(item.id) },
                                onQuickBookmark = { onToggleFavorite(item) }
                            )
                        }
                    }
                }
            }

            // --- Storefront Section 2: Trending Sekarang ---
            if (trendingList.isNotEmpty()) {
                item {
                    SectionHeading(
                        title = strings.sectionTrending,
                        trailing = strings.seeAll,
                        onTrailingClick = onOpenExplorer
                    )
                }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(trendingList, key = { _, it -> "trend_${it.id}" }) { idx, item ->
                            CompactManhwaCard(
                                item = item,
                                rankBadge = "#${idx + 1}",
                                onOpen = { onOpenDetail(item.id) },
                                onQuickBookmark = { onToggleFavorite(item) }
                            )
                        }
                    }
                }
            }

            // --- Storefront Section 3: Terbaru Diperbarui (LuaComic-style card) ---
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Update,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = strings.sectionLatestUpdates,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    if (latestUpdatesList.isNotEmpty()) {
                        TextButton(
                            onClick = onOpenExplorer,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(strings.seeAll, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            if (state.library.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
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
                                contentDescription = "Rak manhwa masih kosong",
                                modifier = Modifier
                                    .size(116.dp)
                                    .clip(RoundedCornerShape(20.dp))
                            )
                            Text("Rak LuciHub masih kosong", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Ketuk tombol di bawah untuk mengambil library dari MangaDex API, Luacomic, Valirscan, Asurascan, Nyxscan, & Vortexscan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onSyncSources,
                                enabled = !state.isSyncingSources,
                                shape = RoundedCornerShape(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("home_empty_sync_button")
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (state.isSyncingSources) strings.syncingLabel else strings.syncAllSources)
                            }
                        }
                    }
                }
            } else {
                items(latestUpdatesList, key = { "upd_${it.id}" }) { item ->
                    LatestUpdateStoreCard(
                        item = item,
                        langCode = strings.langCode,
                        onOpen = { onOpenDetail(item.id) },
                        modifier = Modifier.padding(horizontal = 18.dp)
                    )
                }
            }

            // --- Compact 2x3 Genre Tiles ---
            item {
                SectionHeading(title = strings.sectionGenres)
            }
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    homeGenreTiles.chunked(3).forEach { rowTiles ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowTiles.forEach { tile ->
                                val count = state.library.count { item ->
                                    item.effectiveGenres().any { it.equals(tile.name, ignoreCase = true) }
                                }
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(86.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { onGenreClick(tile.name) }
                                        .testTag("genre_tile_${tile.name.lowercase().replace(" ", "_")}")
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = tile.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Bottom
                                        ) {
                                            Text(
                                                text = if (count > 0) "$count" else tile.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Icon(
                                                imageVector = tile.icon,
                                                contentDescription = null,
                                                tint = tile.tint,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // --- Floating Sticky Top Bar (follows user on scroll!) ---
        FloatingTopBarSurface(modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    LucielleBrandAvatar(sizeDp = 38)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "LuciHub",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val activeSrc = state.sources.count { it.enabled }
                        Text(
                            text = "${state.library.size} ${strings.titlesSuffix} · $activeSrc ${strings.activeSourcesSuffix}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlobeLanguageButton(
                        langCode = strings.langCode,
                        onClick = onToggleLanguage
                    )
                    ThemeQuickToggleIcon(
                        themeMode = state.preferences.themeMode,
                        isDarkNow = isDarkNow,
                        onClick = onQuickThemeTap
                    )
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("home_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Pengaturan",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LatestUpdateStoreCard(
    item: ManhwaItem,
    langCode: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sourceName = item.sourceNames.firstOrNull() ?: "LuciHub"
    val recentChapters = item.parsedRecentChapters()
    val updatedMs = item.effectiveUpdatedMillis()

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable { onOpen() }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(width = 88.dp, height = 118.dp)) {
                ManhwaCoverImage(
                    coverUrl = item.coverUrl,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 16
                )
                SourceBadgePill(
                    sourceName = sourceName,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$sourceName · ${formatRelativeTime(updatedMs, langCode)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                if (recentChapters.isNotEmpty()) {
                    recentChapters.forEach { (label, ts) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = formatRelativeTime(ts, langCode),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (item.totalChapters > 0) "Bab ${item.totalChapters}" else item.statusEnum().label,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = formatRelativeTime(updatedMs, langCode),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(
    title: String,
    trailing: String? = null,
    onTrailingClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (!trailing.isNullOrBlank()) {
            if (onTrailingClick != null) {
                TextButton(
                    onClick = onTrailingClick,
                    shape = RoundedCornerShape(50.dp)
                ) {
                    Text(
                        text = trailing,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ContinueReadingCard(
    progress: ReadingProgress,
    sourceName: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .width(236.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable { onClick() }
            .testTag("continue_card_${progress.manhwaId}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
            ) {
                ManhwaCoverImage(
                    coverUrl = progress.coverUrl,
                    contentDescription = progress.manhwaTitle,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0
                )
                if (sourceName.isNotBlank()) {
                    SourceBadgePill(
                        sourceName = sourceName,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50.dp),
                    color = Color(0xD92B2324),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Hal ${progress.lastPageIndex + 1}/${progress.totalPages.coerceAtLeast(1)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = progress.manhwaTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = progress.chapterTitle.ifBlank { "Bab ${progress.chapterNumber.toInt()}" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Text(
                        text = formatDurationIndonesian(progress.readingSeconds),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = { (progress.percentComplete / 100.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
            }
        }
    }
}

@Composable
private fun CompactManhwaCard(
    item: ManhwaItem,
    rankBadge: String?,
    onOpen: () -> Unit,
    onQuickBookmark: () -> Unit
) {
    val srcName = item.sourceNames.firstOrNull().orEmpty()
    Column(
        modifier = Modifier
            .width(138.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable { onOpen() }
            .testTag("home_manhwa_card_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(178.dp)
        ) {
            ManhwaCoverImage(
                coverUrl = item.coverUrl,
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 18
            )
            if (srcName.isNotBlank()) {
                SourceBadgePill(
                    sourceName = srcName,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                )
            }
            if (!rankBadge.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(50.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = rankBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            QuickPlusButton(
                isActive = item.favorite,
                contentDescription = "Simpan ${item.title}",
                onClick = onQuickBookmark,
                modifier = Modifier.align(Alignment.BottomEnd),
                testTag = "quick_fav_${item.id}"
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = item.effectiveGenres().take(2).joinToString(" · ").ifBlank { srcName.ifBlank { "Manhwa" } },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RecommendationCard(
    title: String,
    coverUrl: String,
    sourceName: String,
    score: Int,
    reason: String,
    isFavorite: Boolean,
    onOpen: () -> Unit,
    onQuickBookmark: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .width(256.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable { onOpen() }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(width = 76.dp, height = 104.dp)) {
                ManhwaCoverImage(
                    coverUrl = coverUrl,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 14
                )
                if (sourceName.isNotBlank()) {
                    SourceBadgePill(
                        sourceName = sourceName,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Rounded.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "$score% cocok",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            QuickPlusButton(
                isActive = isFavorite,
                contentDescription = "Bookmark $title",
                onClick = onQuickBookmark
            )
        }
    }
}
