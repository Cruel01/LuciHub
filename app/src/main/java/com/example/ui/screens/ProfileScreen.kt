package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import coil.compose.AsyncImage
import com.example.core.FirebaseInitStatus
import com.example.core.FirebaseState
import com.example.core.LocalAppStrings
import com.example.data.model.AchievementCatalog
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.FloatingTopBarSurface
import com.example.ui.components.GlobeLanguageButton
import com.example.ui.components.LucielleBrandAvatar
import com.example.ui.components.formatDurationIndonesian
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic
import com.example.viewmodel.HalamanUiState

private val genreChartPalette = listOf(
    Color(0xFFD76E3F), // Fox jacket orange
    Color(0xFF48787C), // Muted teal backdrop
    Color(0xFF489964), // Emerald eye green
    Color(0xFFB54B45), // Crimson scarf red
    Color(0xFFD8A85B), // Warm blonde gold
    Color(0xFF69453A)  // Cocoa leather brown
)

@Composable
fun ProfileScreen(
    state: HalamanUiState,
    currentUid: String,
    onOpenSettings: () -> Unit,
    isGuest: Boolean = false,
    onSignInWithGoogle: () -> Unit = {},
    onToggleLanguage: () -> Unit = {},
    firebaseState: FirebaseState? = null,
    appVersionLabel: String = "",
    onRetryFirebaseInit: () -> Unit = {},
    onSyncCloudNow: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onUpdateDisplayName: (String) -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
    val profile = state.profile
    val currentDisplayName = profile?.displayName?.ifBlank {
        if (isEn) "LuciHub Reader" else "Pembaca LuciHub"
    } ?: if (isEn) "LuciHub Reader" else "Pembaca LuciHub"
    var showEditNameDialog by remember { mutableStateOf(false) }
    var nameDraft by remember(currentDisplayName) { mutableStateOf(currentDisplayName) }
    var nameError by remember { mutableStateOf<String?>(null) }
    val totalSeconds = profile?.totalReadingSeconds ?: state.progressList.sumOf { it.readingSeconds }
    val chaptersRead = profile?.chaptersRead ?: 0L
    val streak = profile?.streakDays ?: 0L
    val xp = profile?.xpPoints ?: 0L
    val level = (xp / 250L) + 1L
    val levelProgress = ((xp % 250L).toFloat() / 250f).coerceIn(0f, 1f)
    val unlockedSet = profile?.unlockedBadges?.toSet() ?: emptySet()

    // Proportional genre distribution (share reading duration across each book's genres for fair weighting)
    val genreSlices = remember(state.progressList) {
        val map = mutableMapOf<String, Double>()
        state.progressList.forEach { prog ->
            val genres = prog.genres.filter { it.isNotBlank() }.distinct()
            if (genres.isEmpty()) return@forEach
            val baseSecs = prog.readingSeconds.coerceAtLeast(1L).toDouble()
            // Slightly weight primary listed genre higher so slices feel natural and varied
            val totalWeight = genres.indices.sumOf { (genres.size - it).toDouble() }
            genres.forEachIndexed { idx, genre ->
                val weight = (genres.size - idx).toDouble() / totalWeight
                map[genre] = (map[genre] ?: 0.0) + (baseSecs * weight)
            }
        }
        map.entries.sortedByDescending { it.value }.take(6).map { it.key to it.value }
    }
    val totalChartSeconds = remember(genreSlices) {
        genreSlices.sumOf { it.second }.coerceAtLeast(1.0)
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
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = statusTop + 84.dp, bottom = navBottom + 108.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // User Card & XP Level Progress
            item {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!profile?.photoUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = profile.photoUrl,
                                        contentDescription = if (isEn) "Profile photo" else "Foto profil",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    LucielleBrandAvatar(sizeDp = 64)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = currentDisplayName,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .testTag("profile_display_name")
                                    )
                                    IconButton(
                                        onClick = {
                                            nameDraft = currentDisplayName
                                            nameError = null
                                            showEditNameDialog = true
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("profile_edit_name_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = if (isEn) "Edit display name" else "Ubah nama profil",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "$xp XP · ${unlockedSet.size}/${AchievementCatalog.ALL.size} " +
                                        if (isEn) "badges unlocked" else "lencana terbuka",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    if (isEn) "To Level ${level + 1}" else "Menuju Level ${level + 1}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    "${xp % 250}/250 XP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            LinearProgressIndicator(
                                progress = { levelProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            )
                        }

                        // Key real-time telemetry stats
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StatMiniCard(
                                label = if (isEn) "Read Time" else "Waktu Baca",
                                value = formatDurationIndonesian(totalSeconds),
                                icon = Icons.Rounded.Schedule,
                                modifier = Modifier.weight(1f)
                            )
                            StatMiniCard(
                                label = if (isEn) "Chapters" else "Bab Dibaca",
                                value = "$chaptersRead",
                                icon = Icons.AutoMirrored.Rounded.MenuBook,
                                modifier = Modifier.weight(1f)
                            )
                            StatMiniCard(
                                label = "Streak",
                                value = if (isEn) "${streak}d" else "$streak hr",
                                icon = Icons.Rounded.LocalFireDepartment,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Local Storage & Zero-Permission JSON Backup Controls
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_local_storage_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DownloadDone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = if (isEn) "Local Storage Active" else "Penyimpanan Lokal Aktif",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (appVersionLabel.isNotBlank()) {
                                Text(
                                    text = appVersionLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }

                        Text(
                            text = if (isEn) {
                                "Reading history, bookmarks, and chapters stay safely on your device. Export a JSON backup anytime to move data across phones."
                            } else {
                                "Riwayat baca, bookmark, dan progres tersimpan aman langsung di perangkat ini. Ekspor atau impor file JSON kapan saja untuk pindah perangkat."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                        )

                        val haptics = rememberIosHaptic()
                        // Zero-permission local JSON backup export/import
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val exportInteraction = remember { MutableInteractionSource() }
                            val importInteraction = remember { MutableInteractionSource() }
                            OutlinedButton(
                                onClick = {
                                    haptics.tick()
                                    onExportBackup()
                                },
                                interactionSource = exportInteraction,
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .pressScale(exportInteraction, pressedScale = 0.96f)
                                    .testTag("profile_export_backup_button")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isEn) "Backup JSON" else "Ekspor JSON", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    haptics.tick()
                                    onImportBackup()
                                },
                                interactionSource = importInteraction,
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .pressScale(importInteraction, pressedScale = 0.96f)
                                    .testTag("profile_import_backup_button")
                            ) {
                                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isEn) "Import" else "Impor JSON", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Real-time monitoring per title
            item {
                Text(
                    text = strings.realtimeMonitor,
                    style = MaterialTheme.typography.titleLarge
                )
            }

            if (state.progressList.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isEn) {
                                "Start reading a chapter to monitor progress, last page, and reading time in real time."
                            } else {
                                "Mulai membaca satu bab untuk memantau progres, halaman terakhir, dan durasi membaca secara real-time."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            state.progressList.take(5).forEach { prog ->
                                val cleanChTitle = prog.chapterTitle.trim().let {
                                    if (it.isBlank() || it.equals("null", ignoreCase = true)) {
                                        if (isEn) "Chapter" else "Bab"
                                    } else it
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            prog.manhwaTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "${prog.percentComplete.toInt()}% · ${formatDurationIndonesian(prog.readingSeconds)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (prog.percentComplete / 100.0).toFloat().coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50.dp)),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                    )
                                    Text(
                                        text = if (isEn) {
                                            "$cleanChTitle · Stopped at page ${prog.lastPageIndex + 1}/${prog.totalPages.coerceAtLeast(1)}"
                                        } else {
                                            "$cleanChTitle · Berhenti di halaman ${prog.lastPageIndex + 1}/${prog.totalPages.coerceAtLeast(1)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Favorite Genre Round / Donut Chart
            if (genreSlices.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_genre_donut_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = strings.genreDistribution,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                // Donut Chart Canvas
                                Box(
                                    modifier = Modifier.size(142.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val strokeWidthPx = 24.dp.toPx()
                                        val diameter = size.minDimension - strokeWidthPx
                                        val topLeft = Offset(strokeWidthPx / 2f, strokeWidthPx / 2f)
                                        val arcSize = Size(diameter, diameter)

                                        drawArc(
                                            color = trackColor,
                                            startAngle = 0f,
                                            sweepAngle = 360f,
                                            useCenter = false,
                                            topLeft = topLeft,
                                            size = arcSize,
                                            style = Stroke(width = strokeWidthPx, cap = StrokeCap.Butt)
                                        )

                                        var startAngle = -90f
                                        genreSlices.forEachIndexed { idx, (_, secs) ->
                                            val sweep = ((secs / totalChartSeconds) * 360.0).toFloat()
                                            val gap = if (genreSlices.size > 1) 2.2f else 0f
                                            drawArc(
                                                color = genreChartPalette[idx % genreChartPalette.size],
                                                startAngle = startAngle,
                                                sweepAngle = (sweep - gap).coerceAtLeast(1f),
                                                useCenter = false,
                                                topLeft = topLeft,
                                                size = arcSize,
                                                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Butt)
                                            )
                                            startAngle += sweep
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = formatDurationIndonesian(totalSeconds),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (isEn) "${genreSlices.size} genres" else "${genreSlices.size} genre",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                // Proportional Legend
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    genreSlices.forEachIndexed { idx, (genre, secs) ->
                                        val pct = ((secs / totalChartSeconds) * 100.0).toInt().coerceAtLeast(1)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(genreChartPalette[idx % genreChartPalette.size])
                                            )
                                            Text(
                                                text = genre,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "$pct%",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Achievement Badges
            item {
                Text(
                    text = strings.achievementBadges,
                    style = MaterialTheme.typography.titleLarge
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AchievementCatalog.ALL.chunked(3).forEach { rowBadges ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowBadges.forEach { badge ->
                                val isUnlocked = badge.id in unlockedSet
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (isUnlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = badgeIconForKey(badge.iconKey),
                                            contentDescription = badge.title,
                                            tint = if (isUnlocked) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                            modifier = Modifier.size(26.dp)
                                        )
                                        Text(
                                            text = badge.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isUnlocked) "+${badge.xpReward} XP" else if (isEn) "Locked" else "Terkunci",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isUnlocked) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Real-time Leaderboard
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = strings.leaderboardTitle,
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }

            if (state.leaderboard.isEmpty()) {
                item {
                    Text(
                        text = if (isEn) {
                            "Your reading stats, streak, and unlocked achievement badges are recorded locally on this device."
                        } else {
                            "Statistik baca, streak harian, dan lencana pencapaianmu tercatat langsung di perangkat ini."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                itemsIndexed(state.leaderboard, key = { _, e -> e.userId }) { idx, entry ->
                    val isMe = entry.userId == currentUid
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "#${idx + 1}",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (idx < 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(30.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.displayName + if (isMe) (if (isEn) " (You)" else " (Kamu)") else "",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.chaptersRead} ${if (isEn) "ch" else "bab"} · ${formatDurationIndonesian(entry.totalReadingSeconds)} · ${entry.badgeCount} ${if (isEn) "badges" else "lencana"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${entry.xpPoints} XP",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // Pinned Floating Top Bar
        FloatingTopBarSurface(
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    LucielleBrandAvatar(sizeDp = 34)
                    EditorialTitleText(primary = strings.profileTitle, secondary = "Lv. $level")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlobeLanguageButton(
                        langCode = strings.langCode,
                        onClick = onToggleLanguage
                    )
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("profile_settings_button")
                    ) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = if (isEn) "Settings" else "Pengaturan"
                        )
                    }
                }
            }
        }
    }

    if (showEditNameDialog) {
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            modifier = Modifier.testTag("profile_edit_name_dialog"),
            title = {
                Text(if (isEn) "Edit Display Name" else "Ubah Nama Profil")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { raw ->
                            nameDraft = raw.take(40)
                            if (nameError != null) nameError = null
                        },
                        singleLine = true,
                        label = { Text(if (isEn) "Name" else "Nama") },
                        isError = nameError != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_edit_name_input")
                    )
                    Text(
                        text = nameError ?: "${nameDraft.trim().length}/40",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (nameError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.testTag("profile_edit_name_helper")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = nameDraft.trim().replace(Regex("\\s+"), " ")
                        if (cleaned.isEmpty()) {
                            nameError = if (isEn) "Name cannot be empty." else "Nama tidak boleh kosong."
                        } else {
                            onUpdateDisplayName(cleaned)
                            showEditNameDialog = false
                        }
                    },
                    modifier = Modifier.testTag("profile_edit_name_save_button")
                ) {
                    Text(if (isEn) "Save" else "Simpan")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showEditNameDialog = false },
                    modifier = Modifier.testTag("profile_edit_name_cancel_button")
                ) {
                    Text(if (isEn) "Cancel" else "Batal")
                }
            }
        )
    }
}

@Composable
private fun StatMiniCard(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

private fun badgeIconForKey(key: String): ImageVector = when (key) {
    "menu_book" -> Icons.AutoMirrored.Rounded.MenuBook
    "local_fire_department" -> Icons.Rounded.LocalFireDepartment
    "nights_stay" -> Icons.Rounded.NightsStay
    "bookmark" -> Icons.Rounded.Bookmark
    "public" -> Icons.Rounded.Public
    "download_done" -> Icons.Rounded.DownloadDone
    "auto_awesome" -> Icons.Rounded.AutoAwesome
    "schedule" -> Icons.Rounded.Schedule
    else -> Icons.Rounded.EmojiEvents
}
