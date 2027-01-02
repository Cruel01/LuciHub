package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import com.example.ui.theme.LuciHubTheme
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.LucielleBrandAvatar
import com.example.ui.components.MotionTokens
import com.example.ui.components.formatDurationIndonesian
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic
import com.example.ui.components.rememberTogglePopScale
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
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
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
    val animatedLevelProgress by animateFloatAsState(
        targetValue = levelProgress,
        animationSpec = MotionTokens.progressAnimationSpec(reduceMotion),
        label = "profile_level_progress"
    )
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
    val genreSignature = remember(genreSlices) {
        genreSlices.joinToString("|") { "${it.first}:${it.second.toLong()}" }
    }
    val donutSweepProgress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(genreSignature, reduceMotion) {
        if (reduceMotion || genreSlices.isEmpty()) {
            donutSweepProgress.snapTo(1f)
        } else {
            donutSweepProgress.snapTo(0f)
            donutSweepProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing)
            )
        }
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
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = statusTop + 84.dp, bottom = navBottom + 108.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // User Card & XP Level Progress
            item {
                val g = LuciHubTheme.gradients
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, g.heroCardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(g.heroCardSurface, RoundedCornerShape(26.dp))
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
                                    val editNameInteraction = remember { MutableInteractionSource() }
                                    IconButton(
                                        onClick = {
                                            haptics.tick()
                                            nameDraft = currentDisplayName
                                            nameError = null
                                            showEditNameDialog = true
                                        },
                                        interactionSource = editNameInteraction,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .pressScale(editNameInteraction, pressedScale = 0.90f)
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
                                progress = { animatedLevelProgress },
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
                                value = formatDurationIndonesian(totalSeconds, isEn = isEn),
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
                                "JSON backup saves your library, progress, bookmarks, and preferences. Downloaded offline chapter images are not included and need re-downloading after restore."
                            } else {
                                "Cadangan JSON menyimpan pustaka, progres, bookmark, dan preferensi. Gambar chapter offline tidak ikut tersimpan dan perlu diunduh ulang setelah pemulihan."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                        )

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
                                Text(if (isEn) "Backup" else "Ekspor", maxLines = 1)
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
                                Text(if (isEn) "Import" else "Impor", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Real-time monitoring per title
            item {
                Text(
                    text = strings.realtimeMonitor,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (state.progressList.isEmpty()) {
                item {
                    val g = LuciHubTheme.gradients
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, g.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(g.cardSurface, RoundedCornerShape(20.dp))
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
                    val g = LuciHubTheme.gradients
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, g.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(g.cardSurface, RoundedCornerShape(22.dp))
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
                                            "${prog.percentComplete.toInt()}% · ${formatDurationIndonesian(prog.readingSeconds, isEn = isEn)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    val barProgress = (prog.percentComplete / 100.0).toFloat().coerceIn(0f, 1f)
                                    val animatedBarProgress by animateFloatAsState(
                                        targetValue = barProgress,
                                        animationSpec = MotionTokens.progressAnimationSpec(reduceMotion),
                                        label = "prog_bar_${prog.manhwaId}"
                                    )
                                    val barG = LuciHubTheme.gradients
                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50.dp))
                                    ) {
                                        val corner = CornerRadius(size.height / 2f, size.height / 2f)
                                        drawRoundRect(
                                            color = barG.progressTrack,
                                            cornerRadius = corner
                                        )
                                        val fillWidth = (size.width * animatedBarProgress).coerceIn(0f, size.width)
                                        if (fillWidth > 0f) {
                                            drawRoundRect(
                                                brush = barG.progressFill,
                                                size = Size(fillWidth, size.height),
                                                cornerRadius = corner
                                            )
                                        }
                                    }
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
                    val g = LuciHubTheme.gradients
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, g.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(g.cardSurface, RoundedCornerShape(24.dp))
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
                                    val sweepFactor = donutSweepProgress.value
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
                                            val fullSweep = ((secs / totalChartSeconds) * 360.0).toFloat()
                                            val gap = if (genreSlices.size > 1) 2.2f else 0f
                                            val animatedSweep = ((fullSweep - gap).coerceAtLeast(1f)) * sweepFactor
                                            if (animatedSweep > 0.5f) {
                                                drawArc(
                                                    color = genreChartPalette[idx % genreChartPalette.size],
                                                    startAngle = startAngle,
                                                    sweepAngle = animatedSweep,
                                                    useCenter = false,
                                                    topLeft = topLeft,
                                                    size = arcSize,
                                                    style = Stroke(width = strokeWidthPx, cap = StrokeCap.Butt)
                                                )
                                            }
                                            startAngle += fullSweep
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = formatDurationIndonesian(totalSeconds, isEn = isEn),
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
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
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
                                val badgePopScale = rememberTogglePopScale(active = isUnlocked, peakScale = 1.08f)
                                val badgeBg by animateColorAsState(
                                    targetValue = if (isUnlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    animationSpec = if (reduceMotion) snap() else tween(MotionTokens.STANDARD_MS),
                                    label = "badge_bg_${badge.id}"
                                )
                                val badgeIconTint by animateColorAsState(
                                    targetValue = if (isUnlocked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                    animationSpec = if (reduceMotion) snap() else tween(MotionTokens.STANDARD_MS),
                                    label = "badge_tint_${badge.id}"
                                )
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = badgeBg,
                                    modifier = Modifier
                                        .weight(1f)
                                        .graphicsLayer {
                                            scaleX = badgePopScale
                                            scaleY = badgePopScale
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = badgeIconForKey(badge.iconKey),
                                            contentDescription = badge.displayTitle(isEn),
                                            tint = badgeIconTint,
                                            modifier = Modifier.size(26.dp)
                                        )
                                        Text(
                                            text = badge.displayTitle(isEn),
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
                    val settingsInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = {
                            haptics.tick()
                            onOpenSettings()
                        },
                        interactionSource = settingsInteraction,
                        modifier = Modifier
                            .pressScale(settingsInteraction, pressedScale = 0.90f)
                            .testTag("profile_settings_button")
                    ) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = if (isEn) "Settings" else "Pengaturan",
                            tint = MaterialTheme.colorScheme.onSurface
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
                val saveInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        val cleaned = nameDraft.trim().replace(Regex("\\s+"), " ")
                        if (cleaned.isEmpty()) {
                            nameError = if (isEn) "Name cannot be empty." else "Nama tidak boleh kosong."
                        } else {
                            haptics.tick()
                            onUpdateDisplayName(cleaned)
                            showEditNameDialog = false
                        }
                    },
                    interactionSource = saveInteraction,
                    modifier = Modifier
                        .pressScale(saveInteraction, pressedScale = 0.95f)
                        .testTag("profile_edit_name_save_button")
                ) {
                    Text(if (isEn) "Save" else "Simpan")
                }
            },
            dismissButton = {
                val cancelInteraction = remember { MutableInteractionSource() }
                TextButton(
                    onClick = { showEditNameDialog = false },
                    interactionSource = cancelInteraction,
                    modifier = Modifier
                        .pressScale(cancelInteraction, pressedScale = 0.95f)
                        .testTag("profile_edit_name_cancel_button")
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
    val g = LuciHubTheme.gradients
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, g.cardBorder),
        modifier = modifier.background(g.cardSurface, RoundedCornerShape(18.dp))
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
