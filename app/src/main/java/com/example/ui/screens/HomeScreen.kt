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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.CanonicalGenres
import com.example.data.model.ManhwaItem
import com.example.data.model.ReadingProgress
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.QuickPlusButton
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
    GenreTile("Action", "Laga cepat", Icons.Rounded.Bolt, Color(0xFFEE9254)),
    GenreTile("Romance", "Hangat", Icons.Rounded.Favorite, Color(0xFFDF7E6D)),
    GenreTile("Fantasy", "Dunia sihir", Icons.Rounded.AutoFixHigh, Color(0xFF7B8FD4)),
    GenreTile("Comedy", "Santai", Icons.Rounded.SentimentVerySatisfied, Color(0xFFE0A44A)),
    GenreTile("Murim", "Pendekar", Icons.Rounded.LocalFireDepartment, Color(0xFFC96446)),
    GenreTile("Slice of Life", "Harian", Icons.Rounded.Spa, Color(0xFF6DA67D))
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
    onOpenExplorer: () -> Unit
) {
    val libraryById = state.library.associateBy { it.id }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars),
        contentPadding = PaddingValues(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // --- Header matching editorial reference ---
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    EditorialTitleText(
                        primary = "Halaman",
                        secondary = "${state.library.size} judul"
                    )
                    val activeSrc = state.sources.count { it.enabled }
                    Text(
                        text = "$activeSrc sumber aktif · ${state.preferences.themeMode.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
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

        // --- Warm Featured Editorial Banner ---
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(152.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { onOpenExplorer() }
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_featured_banner_1798038087622),
                    contentDescription = "Suasana baca malam Halaman",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xD91E1612),
                                    Color(0x661E1612),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isDarkNow) "Selamat Malam" else "Selamat Membaca",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFFFD8BA)
                        )
                        Text(
                            text = "Satu rak untuk\nsemua sumbermu",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable(enabled = !state.isSyncingSources) { onSyncSources() }
                                .testTag("home_sync_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (state.isSyncingSources) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.Sync,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = if (state.isSyncingSources) "Menyinkronkan..." else "Ambil Library",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- 2x3 Soft Cream Genre Visual Grid (echoing reference category tiles) ---
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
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
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(92.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { onGenreClick(tile.name) }
                                    .testTag("genre_tile_${tile.name.lowercase().replace(" ", "_")}")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = tile.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        Text(
                                            text = if (count > 0) "$count judul" else tile.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Icon(
                                            imageVector = tile.icon,
                                            contentDescription = null,
                                            tint = tile.tint,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // --- Lanjutkan Membaca (wide horizontal cards mirroring "Places") ---
        if (state.progressList.isNotEmpty()) {
            item {
                SectionHeading(
                    title = "Lanjutkan membaca",
                    trailing = "${state.progressList.size} aktif"
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(state.progressList.take(8), key = { it.manhwaId }) { prog ->
                        ContinueReadingCard(
                            progress = prog,
                            onClick = {
                                val item = libraryById[prog.manhwaId]
                                if (item != null) onResumeReading(item)
                                else onOpenDetail(prog.manhwaId)
                            }
                        )
                    }
                }
            }
        }

        // --- Rekomendasi AI Personal (mirroring "Best prices" + quick apricot "+" badge) ---
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Rekomendasi untukmu",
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
                    modifier = Modifier.testTag("home_refresh_ai_recs")
                ) {
                    if (state.isRecommendingAi) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = if (state.recommendations.isEmpty()) "Analisis AI" else "Segarkan",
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
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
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
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.recommendations, key = { it.id.ifBlank { it.manhwaId } }) { rec ->
                        val item = libraryById[rec.manhwaId]
                        RecommendationCard(
                            title = rec.title,
                            coverUrl = rec.coverUrl,
                            score = rec.matchScore.toInt(),
                            reason = rec.reason,
                            isFavorite = item?.favorite ?: false,
                            onOpen = { onOpenDetail(rec.manhwaId) },
                            onQuickBookmark = { if (item != null) onToggleFavorite(item) }
                        )
                    }
                }
            }
        }

        // --- Koleksi Terbaru (vertical-card scroller mirroring "Best prices") ---
        item {
            SectionHeading(
                title = "Baru ditambahkan",
                trailing = if (state.library.isNotEmpty()) "Lihat semua" else null,
                onTrailingClick = onOpenExplorer
            )
        }

        if (state.library.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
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
                                .size(120.dp)
                                .clip(RoundedCornerShape(20.dp))
                        )
                        Text(
                            text = "Rak bacamu masih kosong",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Ambil library langsung dari MangaDex API, Lua Comic, atau tambahkan manhwa manual di tab Jelajah.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onSyncSources,
                            enabled = !state.isSyncingSources,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("home_empty_sync_button")
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (state.isSyncingSources) "Mengambil katalog..." else "Sinkronkan Sumber Sekarang")
                        }
                    }
                }
            }
        } else {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(state.library.take(12), key = { it.id }) { item ->
                        CompactManhwaCard(
                            item = item,
                            onOpen = { onOpenDetail(item.id) },
                            onQuickBookmark = { onToggleFavorite(item) }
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
            .padding(horizontal = 20.dp),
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
                TextButton(onClick = onTrailingClick) {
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
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .width(236.dp)
            .clip(RoundedCornerShape(20.dp))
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
                Surface(
                    shape = RoundedCornerShape(50.dp),
                    color = Color(0xCC221D1A),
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
                            Icons.Rounded.MenuBook,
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
    onOpen: () -> Unit,
    onQuickBookmark: () -> Unit
) {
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
                .height(172.dp)
        ) {
            ManhwaCoverImage(
                coverUrl = item.coverUrl,
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 18
            )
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
            text = item.effectiveGenres().take(2).joinToString(" · ").ifBlank { item.sourceNames.firstOrNull() ?: "Manhwa" },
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
    score: Int,
    reason: String,
    isFavorite: Boolean,
    onOpen: () -> Unit,
    onQuickBookmark: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .width(248.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable { onOpen() }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(width = 76.dp, height = 102.dp)) {
                ManhwaCoverImage(
                    coverUrl = coverUrl,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 14
                )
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
