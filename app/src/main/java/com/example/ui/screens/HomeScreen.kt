package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.example.ui.theme.luciHubScreenBackground
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.LocalAppStrings
import com.example.core.formatRelativeTime
import com.example.data.model.ManhwaItem
import com.example.data.model.ReadingProgress
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.resolveSingleActiveFetchSource
import com.example.ui.components.ContinueReadingDeck
import com.example.ui.components.FloatingTopBarSurface
import com.example.ui.components.GlobeLanguageButton
import com.example.ui.components.IosButtonPhase
import com.example.ui.components.IosMorphActionButton
import com.example.ui.components.LucielleBrandAvatar
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.QuickPlusButton
import com.example.ui.components.SourceBadgePill
import com.example.ui.components.ThemeQuickToggleIcon
import com.example.ui.components.TrendingHeroBanner
import com.example.ui.components.formatDurationIndonesian
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic
import com.example.ui.components.staggeredEntrance
import com.example.viewmodel.HalamanUiState

private data class GenreTile(
    val name: String,
    val subtitle: String,
    val subtitleEn: String,
    val icon: ImageVector,
    val tint: Color
)

private val homeGenreTiles = listOf(
    GenreTile("Action", "Laga cepat", "Fast action", Icons.Rounded.Bolt, Color(0xFFD76E3F)),          // Fox jacket orange
    GenreTile("Romance", "Hangat", "Warm", Icons.Rounded.Favorite, Color(0xFFB54B45)),         // Crimson scarf
    GenreTile("Fantasy", "Dunia sihir", "Magic world", Icons.Rounded.AutoFixHigh, Color(0xFF48787C)), // Icon muted teal
    GenreTile("Comedy", "Santai", "Lighthearted", Icons.Rounded.SentimentVerySatisfied, Color(0xFFD8A85B)), // Blonde gold
    GenreTile("Murim", "Pendekar", "Martial arts", Icons.Rounded.LocalFireDepartment, Color(0xFF9E4A37)),   // Rust bark
    GenreTile("Slice of Life", "Harian", "Daily life", Icons.Rounded.Spa, Color(0xFF489964))         // Emerald eye green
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
    onOpenExplorer: () -> Unit,
    onOpenProfile: () -> Unit = {},
    onCoverLoadFailed: (ManhwaItem, com.example.core.ImageFailureKind) -> Unit = { _, _ -> },
    onRequestMissingCovers: (List<ManhwaItem>) -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
    val libraryById = remember(state.library) { state.library.associateBy { it.id } }
    val progressByManhwaId = remember(state.progressList) { state.progressList.associateBy { it.manhwaId } }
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

    // Storefront curation lists (bounded Top-K selection avoids full O(N log N) library sort)
    val trendingList = remember(state.library) {
        com.example.data.model.selectTopTrending(state.library, limit = 10)
    }
    val latestUpdatesList = remember(state.library) {
        com.example.data.model.selectTopLatestUpdates(state.library, limit = 8)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .luciHubScreenBackground()
    ) {
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = statusTop + 84.dp, bottom = navBottom + 104.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // --- Auto-Sliding Trending Manhwa Hero Banner (Luacomic style) ---
            item {
                TrendingHeroBanner(
                    trendingItems = trendingList,
                    onOpenDetail = onOpenDetail,
                    onOpenExplorer = onOpenExplorer
                )
            }

            // --- Continue Reading (adaptive full card vs stacked deck) ---
            if (state.progressList.isNotEmpty()) {
                item {
                    SectionHeading(
                        title = strings.sectionContinue,
                        trailing = "${state.progressList.size}"
                    )
                }
                item {
                    ContinueReadingDeck(
                        progressList = state.progressList,
                        sourceNameFor = { id -> libraryById[id]?.sourceNames?.firstOrNull().orEmpty() },
                        langCode = strings.langCode,
                        onResume = { prog ->
                            val item = libraryById[prog.manhwaId]
                            if (item != null) onResumeReading(item)
                            else onOpenDetail(prog.manhwaId)
                        }
                    )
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
                                coverRefererUrl = rec.coverRefererUrl.ifBlank {
                                    item?.coverRefererUrl.orEmpty().ifBlank { item?.sourceUrls?.firstOrNull().orEmpty() }
                                },
                                sourceName = item?.sourceNames?.firstOrNull().orEmpty(),
                                score = rec.matchScore.toInt(),
                                reason = rec.reason,
                                isFavorite = item?.favorite ?: false,
                                isEn = isEn,
                                onOpen = { onOpenDetail(rec.manhwaId) },
                                onQuickBookmark = { if (item != null) onToggleFavorite(item) },
                                onCoverLoadFailed = { kind ->
                                    if (item != null) onCoverLoadFailed(item, kind)
                                }
                            )
                        }
                    }
                }
            } else if (state.library.isNotEmpty()) {
                item {
                    val libraryPickIds = remember(state.library) { state.library.map { it.id } }
                    val fallbackPicks = remember(libraryPickIds) { state.library.shuffled().take(6) }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(fallbackPicks, key = { "pick_${it.id}" }) { item ->
                            CompactManhwaCard(
                                item = item,
                                rankBadge = null,
                                unreadCount = com.example.data.model.computeUnreadChaptersCount(item, progressByManhwaId[item.id]),
                                isEn = strings.langCode == "en",
                                onOpen = { onOpenDetail(item.id) },
                                onQuickBookmark = { onToggleFavorite(item) },
                                onCoverLoadFailed = { kind -> onCoverLoadFailed(item, kind) }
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
                                unreadCount = com.example.data.model.computeUnreadChaptersCount(item, progressByManhwaId[item.id]),
                                isEn = strings.langCode == "en",
                                onOpen = { onOpenDetail(item.id) },
                                onQuickBookmark = { onToggleFavorite(item) },
                                onCoverLoadFailed = { kind -> onCoverLoadFailed(item, kind) },
                                modifier = Modifier.staggeredEntrance(index = idx, key = "trend_${item.id}")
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
                    val g = com.example.ui.theme.LuciHubTheme.gradients
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, g.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .background(g.heroCardSurface, RoundedCornerShape(24.dp))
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
                                contentDescription = if (isEn) "Empty manhwa shelf" else "Rak manhwa masih kosong",
                                modifier = Modifier
                                    .size(116.dp)
                                    .clip(RoundedCornerShape(20.dp))
                            )
                            Text(
                                text = if (isEn) "LuciHub Shelf is Empty" else "Rak LuciHub masih kosong",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (isEn) {
                                    "Tap the button below to fetch comics from available reading sources."
                                } else {
                                    "Ketuk tombol di bawah untuk mengambil bacaan dari sumber komik yang tersedia."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IosMorphActionButton(
                                label = strings.syncAllSources,
                                loadingLabel = strings.syncingLabel,
                                phase = if (state.isSyncingSources) IosButtonPhase.LOADING else IosButtonPhase.IDLE,
                                icon = Icons.Rounded.Sync,
                                onClick = onSyncSources,
                                modifier = Modifier.testTag("home_empty_sync_button")
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(latestUpdatesList, key = { _, it -> "upd_${it.id}" }) { idx, item ->
                    LatestUpdateStoreCard(
                        item = item,
                        langCode = strings.langCode,
                        unreadCount = com.example.data.model.computeUnreadChaptersCount(item, progressByManhwaId[item.id]),
                        onOpen = { onOpenDetail(item.id) },
                        onCoverLoadFailed = { kind -> onCoverLoadFailed(item, kind) },
                        modifier = Modifier
                            .padding(horizontal = 18.dp)
                            .staggeredEntrance(index = idx, key = "upd_${item.id}")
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
                    val genreCountsByName = remember(state.library) {
                        val counts = HashMap<String, Int>()
                        for (tile in homeGenreTiles) {
                            counts[tile.name] = state.library.count { item ->
                                item.effectiveGenres().any { it.equals(tile.name, ignoreCase = true) }
                            }
                        }
                        counts
                    }
                    homeGenreTiles.chunked(3).forEach { rowTiles ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowTiles.forEach { tile ->
                                val count = genreCountsByName[tile.name] ?: 0
                                val tileInteraction = remember { MutableInteractionSource() }
                                val haptics = rememberIosHaptic()
                                val g = com.example.ui.theme.LuciHubTheme.gradients
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, g.cardBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(86.dp)
                                        .pressScale(tileInteraction, pressedScale = 0.96f)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(g.cardSurface, RoundedCornerShape(20.dp))
                                        .clickable(
                                            interactionSource = tileInteraction,
                                            indication = LocalIndication.current
                                        ) {
                                            haptics.tick()
                                            onGenreClick(tile.name)
                                        }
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
                                                text = if (count > 0) "$count" else if (isEn) tile.subtitleEn else tile.subtitle,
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
                val brandInteraction = remember { MutableInteractionSource() }
                val brandHaptics = rememberIosHaptic()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .pressScale(brandInteraction, pressedScale = 0.96f)
                        .clickable(
                            interactionSource = brandInteraction,
                            indication = LocalIndication.current,
                            role = Role.Button
                        ) {
                            brandHaptics.tick()
                            onOpenProfile()
                        }
                        .semantics(mergeDescendants = true) {
                            contentDescription = if (strings.langCode == "en") {
                                "LuciHub, open profile"
                            } else {
                                "LuciHub, buka profil"
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .testTag("home_brand_profile_button")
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
                        val activeFetchSourceName = remember(state.sources, state.preferences.activeFetchSourceId) {
                            val norm = curatedBuiltInSources(state.sources)
                            resolveSingleActiveFetchSource(norm, state.preferences.activeFetchSourceId)
                                ?.name?.removeSuffix(" API")
                                ?: "Luacomic"
                        }
                        Text(
                            text = "${state.library.size} ${strings.titlesSuffix} · $activeFetchSourceName",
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
                    val settingsInteraction = remember { MutableInteractionSource() }
                    val haptics = rememberIosHaptic()
                    IconButton(
                        onClick = {
                            haptics.tick()
                            onOpenSettings()
                        },
                        interactionSource = settingsInteraction,
                        modifier = Modifier
                            .pressScale(settingsInteraction, pressedScale = 0.92f)
                            .testTag("home_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = if (isEn) "Settings" else "Pengaturan",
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
    unreadCount: Int = 0,
    onOpen: () -> Unit,
    onCoverLoadFailed: (com.example.core.ImageFailureKind) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sourceName = item.sourceNames.firstOrNull() ?: "LuciHub"
    val recentChapters = item.parsedRecentChapters()
    val updatedMs = item.effectiveUpdatedMillis()
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberIosHaptic()

    val g = com.example.ui.theme.LuciHubTheme.gradients
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, g.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interactionSource, pressedScale = 0.975f)
            .clip(RoundedCornerShape(22.dp))
            .background(g.cardSurface, RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current
            ) {
                haptics.tick()
                onOpen()
            }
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
                    cornerRadius = 16,
                    refererUrl = item.coverRefererUrl.ifBlank { item.sourceUrls.firstOrNull().orEmpty() },
                    onCoverLoadFailed = { _, kind -> onCoverLoadFailed(kind) }
                )
                SourceBadgePill(
                    sourceName = sourceName,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                )
                if (unreadCount > 0) {
                    com.example.ui.components.UnreadChaptersBadge(
                        count = unreadCount,
                        isEn = langCode == "en",
                        testTag = "home_update_unread_badge_${item.id}",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(5.dp)
                    )
                }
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
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
                            if (ts > 0L) {
                                Text(
                                    text = formatRelativeTime(ts, langCode),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (item.totalChapters > 0) {
                                if (langCode == "en") "Ch. ${item.totalChapters}" else "Bab ${item.totalChapters}"
                            } else {
                                item.statusEnum().displayLabel(langCode == "en")
                            },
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
private fun CompactManhwaCard(
    item: ManhwaItem,
    rankBadge: String?,
    unreadCount: Int = 0,
    isEn: Boolean = false,
    onOpen: () -> Unit,
    onQuickBookmark: () -> Unit,
    onCoverLoadFailed: (com.example.core.ImageFailureKind) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val srcName = item.sourceNames.firstOrNull().orEmpty()
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberIosHaptic()
    Column(
        modifier = modifier
            .width(138.dp)
            .pressScale(interactionSource, pressedScale = 0.96f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current
            ) {
                haptics.tick()
                onOpen()
            }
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
                cornerRadius = 18,
                refererUrl = item.coverRefererUrl.ifBlank { item.sourceUrls.firstOrNull().orEmpty() },
                onCoverLoadFailed = { _, kind -> onCoverLoadFailed(kind) }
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
                val g = com.example.ui.theme.LuciHubTheme.gradients
                Surface(
                    shape = RoundedCornerShape(50.dp),
                    color = Color.Transparent,
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(g.accentFill, RoundedCornerShape(50.dp))
                ) {
                    Text(
                        text = rankBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            if (unreadCount > 0) {
                com.example.ui.components.UnreadChaptersBadge(
                    count = unreadCount,
                    isEn = isEn,
                    testTag = "home_compact_unread_badge_${item.id}",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                )
            }
            QuickPlusButton(
                isActive = item.favorite,
                contentDescription = if (isEn) "Save ${item.title}" else "Simpan ${item.title}",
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
    coverRefererUrl: String = "",
    sourceName: String,
    score: Int,
    reason: String,
    isFavorite: Boolean,
    isEn: Boolean = false,
    onOpen: () -> Unit,
    onQuickBookmark: () -> Unit,
    onCoverLoadFailed: (com.example.core.ImageFailureKind) -> Unit = {}
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberIosHaptic()
    val g = com.example.ui.theme.LuciHubTheme.gradients
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, g.cardBorder),
        modifier = Modifier
            .width(256.dp)
            .pressScale(interactionSource, pressedScale = 0.97f)
            .clip(RoundedCornerShape(22.dp))
            .background(g.heroCardSurface, RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current
            ) {
                haptics.tick()
                onOpen()
            }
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
                    cornerRadius = 14,
                    refererUrl = coverRefererUrl,
                    onCoverLoadFailed = { _, kind -> onCoverLoadFailed(kind) }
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
                        text = if (isEn) "$score% match" else "$score% cocok",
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
