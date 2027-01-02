package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.core.WebViewRequestFilter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.LocalAppStrings
import com.example.core.WebViewCookieBridge
import com.example.core.WebViewDiagnostics
import com.example.data.model.ChapterSummary
import com.example.data.model.ProgressLinePosition
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderReadingMode
import com.example.ui.components.IosSlider
import com.example.ui.components.IosSwitch
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.MotionTokens
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderChapterPickerSheet(
    chapters: List<ChapterSummary>,
    activeChapterId: String?,
    onSelectChapter: (ChapterSummary) -> Unit,
    onDismiss: () -> Unit
) {
    val isEn = LocalAppStrings.current.langCode == "en"
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    LaunchedEffect(activeChapterId, chapters.size) {
        val activeIdx = chapters.indexOfFirst { it.id == activeChapterId }
        if (activeIdx > 2) {
            listState.scrollToItem((activeIdx - 2).coerceAtLeast(0))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("reader_chapter_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = if (isEn) "Chapter List" else "Daftar Bab",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = if (isEn) "${chapters.size} chapters available" else "${chapters.size} bab tersedia",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("reader_chapter_sheet_close")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = if (isEn) "Close chapter list" else "Tutup daftar bab")
                }
            }

            if (chapters.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isEn) "No chapter list available for this title yet." else "Belum ada daftar bab untuk judul ini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    items(chapters, key = { it.id }) { chapter ->
                        val isActive = chapter.id == activeChapterId
                        val accessState = when {
                            chapter.accessState == com.example.data.model.ChapterAccessState.EXTERNAL ->
                                com.example.data.model.ChapterAccessState.EXTERNAL
                            chapter.accessState == com.example.data.model.ChapterAccessState.UPCOMING ->
                                com.example.data.model.ChapterAccessState.UPCOMING
                            chapter.accessState == com.example.data.model.ChapterAccessState.PAID || chapter.isLocked ->
                                com.example.data.model.ChapterAccessState.PAID
                            chapter.accessState == com.example.data.model.ChapterAccessState.UNVERIFIED ->
                                com.example.data.model.ChapterAccessState.UNVERIFIED
                            else -> com.example.data.model.ChapterAccessState.FREE
                        }
                        val isPaid = accessState == com.example.data.model.ChapterAccessState.PAID
                        val isUpcoming = accessState == com.example.data.model.ChapterAccessState.UPCOMING
                        val isExternal = accessState == com.example.data.model.ChapterAccessState.EXTERNAL
                        val isUnverified = accessState == com.example.data.model.ChapterAccessState.UNVERIFIED
                        val isDimmed = isPaid || isUpcoming
                        val unlockShort = remember(chapter.unlockAtMillis, isEn) {
                            if (chapter.unlockAtMillis > System.currentTimeMillis()) {
                                SimpleDateFormat("d MMM", if (isEn) Locale.US else Locale.forLanguageTag("id-ID"))
                                    .format(Date(chapter.unlockAtMillis))
                            } else ""
                        }
                        val sheetReduceMotion = LocalReduceMotion.current
                        val chapterItemInteraction = remember(chapter.id) { MutableInteractionSource() }
                        val chapterItemBg by animateColorAsState(
                            targetValue = when {
                                isActive -> MaterialTheme.colorScheme.primaryContainer
                                isDimmed -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            animationSpec = if (sheetReduceMotion) snap() else tween(MotionTokens.INSTANT_MS),
                            label = "reader_ch_bg_${chapter.id}"
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = chapterItemBg,
                            border = when {
                                isActive -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                                isDimmed -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                else -> null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .pressScale(chapterItemInteraction, pressedScale = 0.98f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(
                                    interactionSource = chapterItemInteraction,
                                    indication = LocalIndication.current
                                ) { onSelectChapter(chapter) }
                                .testTag("reader_chapter_item_${chapter.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = chapter.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = when {
                                            isActive -> MaterialTheme.colorScheme.onPrimaryContainer
                                            isDimmed -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                            else -> MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val metaParts = buildList {
                                        if (chapter.sourceName.isNotBlank()) add(chapter.sourceName)
                                        if (chapter.pageCount > 0 && !isDimmed && !isExternal) {
                                            add(if (isEn) "${chapter.pageCount} pg" else "${chapter.pageCount} hal")
                                        }
                                        when {
                                            isPaid && unlockShort.isNotBlank() ->
                                                add(if (isEn) "Free $unlockShort" else "Gratis $unlockShort")
                                            isPaid && chapter.lockReason.isNotBlank() -> add(chapter.lockReason)
                                            isUpcoming && unlockShort.isNotBlank() ->
                                                add(if (isEn) "Free $unlockShort" else "Gratis $unlockShort")
                                            isExternal -> add(if (isEn) "Official site" else "Situs resmi")
                                            isUnverified -> add(if (isEn) "Not checked" else "Belum dicek")
                                        }
                                    }
                                    if (metaParts.isNotEmpty()) {
                                        Text(
                                            text = metaParts.joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isActive) {
                                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                when (accessState) {
                                    com.example.data.model.ChapterAccessState.PAID,
                                    com.example.data.model.ChapterAccessState.UPCOMING,
                                    com.example.data.model.ChapterAccessState.EXTERNAL -> {
                                        val badgeIcon = when (accessState) {
                                            com.example.data.model.ChapterAccessState.EXTERNAL -> Icons.Rounded.OpenInBrowser
                                            com.example.data.model.ChapterAccessState.UPCOMING -> Icons.Rounded.Schedule
                                            else -> Icons.Rounded.Lock
                                        }
                                        val badgeText = when (accessState) {
                                            com.example.data.model.ChapterAccessState.EXTERNAL -> if (isEn) "Official" else "Resmi"
                                            com.example.data.model.ChapterAccessState.UPCOMING ->
                                                if (unlockShort.isNotBlank()) {
                                                    if (isEn) "Free $unlockShort" else "Gratis $unlockShort"
                                                } else {
                                                    if (isEn) "Soon" else "Segera"
                                                }
                                            else -> if (chapter.coinPrice > 0) {
                                                if (isEn) "${chapter.coinPrice} coins" else "${chapter.coinPrice} koin"
                                            } else {
                                                if (isEn) "Paid" else "Berbayar"
                                            }
                                        }
                                        val badgeTint = when (accessState) {
                                            com.example.data.model.ChapterAccessState.EXTERNAL -> MaterialTheme.colorScheme.secondary
                                            com.example.data.model.ChapterAccessState.UPCOMING -> MaterialTheme.colorScheme.tertiary
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(50.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, badgeTint.copy(alpha = 0.4f)),
                                            modifier = Modifier.testTag("reader_chapter_locked_${chapter.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(
                                                    imageVector = badgeIcon,
                                                    contentDescription = badgeText,
                                                    tint = badgeTint,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = badgeTint,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    com.example.data.model.ChapterAccessState.UNVERIFIED -> {
                                        Surface(
                                            shape = RoundedCornerShape(50.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                            modifier = Modifier.testTag("reader_chapter_unverified_${chapter.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                                    contentDescription = if (isEn) "Not checked" else "Belum dicek",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = if (isEn) "Check" else "Cek",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    com.example.data.model.ChapterAccessState.FREE -> {
                                        if (!isActive && !chapter.offlineSaved) {
                                            Surface(
                                                shape = RoundedCornerShape(50.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                modifier = Modifier.testTag("reader_chapter_free_${chapter.id}")
                                            ) {
                                                Text(
                                                    text = if (isEn) "Free" else "Gratis",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (chapter.offlineSaved && !isDimmed && !isExternal) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDone,
                                        contentDescription = if (isEn) "Saved offline" else "Tersimpan offline",
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (isActive) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = if (isEn) "Currently reading chapter" else "Bab sedang dibaca",
                                        tint = MaterialTheme.colorScheme.primary,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSettingsSheet(
    prefs: ReaderPreferences,
    isAutoScrolling: Boolean,
    hasExternalUrl: Boolean,
    useWebViewMode: Boolean,
    onToggleContinuousReading: (Boolean) -> Unit,
    onToggleAutoScroll: () -> Unit,
    onAutoScrollSpeedChange: (Int) -> Unit,
    onProgressLineChange: (ProgressLinePosition) -> Unit,
    onReadingModeChange: (ReaderReadingMode) -> Unit = {},
    onToggleWebViewMode: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val isEn = LocalAppStrings.current.langCode == "en"
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("reader_settings_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isEn) "Reader Settings" else "Pengaturan Baca",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(
                        onClick = onReset,
                        shape = RoundedCornerShape(50.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("reader_settings_reset_button")
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reset", style = MaterialTheme.typography.labelLarge)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("reader_settings_close_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = if (isEn) "Close reader settings" else "Tutup pengaturan baca")
                    }
                }
            }

            Text(
                text = if (isEn) "READING" else "MEMBACA",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Reading mode picker (Vertical continuous vs Horizontal paged)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isEn) "Reading mode" else "Mode baca",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReaderReadingMode.entries.forEach { mode ->
                                val selected = prefs.readingMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = { onReadingModeChange(mode) },
                                    shape = RoundedCornerShape(50.dp),
                                    label = {
                                        Text(
                                            text = mode.displayLabel(isEn),
                                            maxLines = 1,
                                            modifier = Modifier.fillMaxWidth(),
                                            textAlign = TextAlign.Center
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("reader_mode_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                    )

                    // Continuous reading toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "Continuous reading" else "Baca berkelanjutan",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isEn) "Opens the next chapter automatically at the end" else "Bab berikutnya terbuka otomatis saat sampai akhir",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IosSwitch(
                            checked = prefs.continuousReading,
                            onCheckedChange = onToggleContinuousReading,
                            modifier = Modifier.testTag("reader_continuous_switch")
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                    )

                    // Auto-scroll start/pause + speed slider
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-scroll",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isEn) "Touch or swipe the screen to pause" else "Sentuh atau geser layar untuk jeda",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val autoScrollInteraction = remember { MutableInteractionSource() }
                            val haptics = rememberIosHaptic()
                            Button(
                                onClick = {
                                    haptics.confirm()
                                    onToggleAutoScroll()
                                    if (!isAutoScrolling) onDismiss()
                                },
                                interactionSource = autoScrollInteraction,
                                shape = RoundedCornerShape(50.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .pressScale(autoScrollInteraction, pressedScale = 0.95f)
                                    .testTag("reader_settings_autoscroll_button")
                            ) {
                                Icon(
                                    imageVector = if (isAutoScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isAutoScrolling) (if (isEn) "Pause" else "Jeda") else (if (isEn) "Start" else "Mulai"))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (isEn) "Speed" else "Kecepatan",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IosSlider(
                                value = prefs.autoScrollSpeedPxPerSec.toFloat(),
                                onValueChange = { onAutoScrollSpeedChange(it.toInt()) },
                                valueRange = 60f..420f,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reader_autoscroll_speed_slider")
                            )
                            Text(
                                text = "${prefs.autoScrollSpeedPxPerSec}\npx/s",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(42.dp)
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                    )

                    // Progress line 5-position picker stacked cleanly for narrow screens
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (isEn) "Progress bar" else "Garis progres",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ProgressLinePosition.entries.forEach { pos ->
                                val selected = prefs.progressLinePosition == pos
                                val tag = "reader_progress_${pos.name.lowercase()}"
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                        }
                                    ),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onProgressLineChange(pos) }
                                        .testTag(tag)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (pos == ProgressLinePosition.HIDDEN) {
                                            Icon(
                                                imageVector = Icons.Rounded.VisibilityOff,
                                                contentDescription = if (isEn) "Hide progress bar" else "Sembunyikan garis progres",
                                                tint = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                        } else {
                                            ProgressPositionIcon(
                                                position = pos,
                                                strokeColor = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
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

            if (hasExternalUrl) {
                OutlinedButton(
                    onClick = {
                        onToggleWebViewMode()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reader_settings_webview_button")
                ) {
                    Icon(
                        imageVector = if (useWebViewMode) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.Language,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (useWebViewMode) {
                            if (isEn) "Back to Reader Mode" else "Kembali ke Mode Baca"
                        } else {
                            if (isEn) "Open Site Page" else "Buka Halaman Situs"
                        }
                    )
                }
            }

            Text(
                text = if (isEn) "Automatically saved on this device." else "Tersimpan otomatis di perangkat ini.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
            )
        }
    }
}

@Composable
private fun ProgressPositionIcon(
    position: ProgressLinePosition,
    strokeColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val pad = size.minDimension * 0.14f
        val rectW = size.width - pad * 2f
        val rectH = size.height - pad * 2f
        drawRoundRect(
            color = strokeColor.copy(alpha = 0.72f),
            topLeft = Offset(pad, pad),
            size = Size(rectW, rectH),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = 1.6.dp.toPx())
        )
        val barThickness = 2.6.dp.toPx()
        when (position) {
            ProgressLinePosition.TOP -> drawRoundRect(
                color = strokeColor,
                topLeft = Offset(pad + 2f, pad + 2f),
                size = Size(rectW - 4f, barThickness),
                cornerRadius = CornerRadius(2f, 2f)
            )
            ProgressLinePosition.BOTTOM -> drawRoundRect(
                color = strokeColor,
                topLeft = Offset(pad + 2f, pad + rectH - barThickness - 2f),
                size = Size(rectW - 4f, barThickness),
                cornerRadius = CornerRadius(2f, 2f)
            )
            ProgressLinePosition.LEFT -> drawRoundRect(
                color = strokeColor,
                topLeft = Offset(pad + 2f, pad + 2f),
                size = Size(barThickness, rectH - 4f),
                cornerRadius = CornerRadius(2f, 2f)
            )
            ProgressLinePosition.RIGHT -> drawRoundRect(
                color = strokeColor,
                topLeft = Offset(pad + rectW - barThickness - 2f, pad + 2f),
                size = Size(barThickness, rectH - 4f),
                cornerRadius = CornerRadius(2f, 2f)
            )
            ProgressLinePosition.HIDDEN -> Unit
        }
    }
}

@Composable
internal fun ReaderProgressIndicatorOverlay(
    position: ProgressLinePosition,
    progress: Float,
    modifier: Modifier = Modifier
) {
    if (position == ProgressLinePosition.HIDDEN) return
    val clamped = progress.coerceIn(0f, 1f)
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val barColor = MaterialTheme.colorScheme.primary

    Box(modifier = modifier.fillMaxSize()) {
        when (position) {
            ProgressLinePosition.TOP -> Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(trackColor)
                    .testTag("reader_progress_line_top")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .background(barColor)
                )
            }
            ProgressLinePosition.BOTTOM -> Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    // Flush at screen bottom on gesture nav / immersive; clears opaque 3-button nav bar
                    .windowInsetsPadding(WindowInsets.tappableElement.only(WindowInsetsSides.Bottom))
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(trackColor)
                    .testTag("reader_progress_line_bottom")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .background(barColor)
                )
            }
            ProgressLinePosition.LEFT -> Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.tappableElement.only(WindowInsetsSides.Bottom))
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(trackColor)
                    .testTag("reader_progress_line_left")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(clamped)
                        .background(barColor)
                )
            }
            ProgressLinePosition.RIGHT -> Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.tappableElement.only(WindowInsetsSides.Bottom))
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(trackColor)
                    .testTag("reader_progress_line_right")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(clamped)
                        .background(barColor)
                )
            }
            ProgressLinePosition.HIDDEN -> Unit
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ReaderWebViewFallback(
    chapterUrl: String,
    chapterTitle: String,
    onExitWebView: () -> Unit,
    onBack: () -> Unit
) {
    val isEn = LocalAppStrings.current.langCode == "en"
    val uriHandler = LocalUriHandler.current
    var loadProgress by remember(chapterUrl) { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var renderProcessGone by remember(chapterUrl) { mutableStateOf(false) }
    var renderGoneDidCrash by remember(chapterUrl) { mutableStateOf<Boolean?>(null) }
    var renderGonePriority by remember(chapterUrl) { mutableStateOf<Int?>(null) }
    var renderGoneMessage by remember(chapterUrl) { mutableStateOf("") }
    var webErrorTitle by remember(chapterUrl) { mutableStateOf<String?>(null) }
    var webErrorDetail by remember(chapterUrl) { mutableStateOf<String?>(null) }
    var loadGeneration by remember(chapterUrl) { mutableIntStateOf(0) }
    var isPageLoading by remember(chapterUrl) { mutableStateOf(true) }
    var reloadNonce by remember(chapterUrl) { mutableIntStateOf(0) }
    var lastLoadedUrl by remember(chapterUrl, reloadNonce) { mutableStateOf("") }

    fun resetErrorAndReload(recreateWebView: Boolean = false) {
        webErrorTitle = null
        webErrorDetail = null
        renderProcessGone = false
        renderGoneDidCrash = null
        renderGonePriority = null
        renderGoneMessage = ""
        isPageLoading = true
        loadProgress = 5
        loadGeneration++
        if (recreateWebView || webViewRef == null) {
            reloadNonce++
        } else {
            webViewRef?.reload()
        }
    }

    // Single 15s main-frame load timeout for ReaderWebViewFallback
    LaunchedEffect(chapterUrl, reloadNonce, loadGeneration, isPageLoading) {
        if (!isPageLoading || webErrorTitle != null || renderProcessGone) return@LaunchedEffect
        val expectedGen = loadGeneration
        kotlinx.coroutines.delay(15_000L)
        if (isPageLoading && loadGeneration == expectedGen && webErrorTitle == null && !renderProcessGone) {
            isPageLoading = false
            loadProgress = 0
            webErrorTitle = if (isEn) "Page timed out" else "Waktu muat habis"
            webErrorDetail = if (isEn) {
                "The site took too long to respond. Retry or open it in your browser."
            } else {
                "Situs terlalu lama merespons. Muat ulang atau buka di browser luar."
            }
        }
    }

    DisposableEffect(reloadNonce) {
        onDispose {
            val ref = webViewRef
            webViewRef = null
            WebViewRequestFilter.disposeDeadWebView(ref)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .testTag("reader_webview_container")
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val webBackInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onBack,
                    interactionSource = webBackInteraction,
                    modifier = Modifier
                        .pressScale(webBackInteraction, pressedScale = 0.90f)
                        .testTag("reader_webview_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = if (isEn) "Back" else "Kembali")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = chapterTitle.ifBlank { if (isEn) "Site Page" else "Halaman Situs" },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isEn) "Source site view" else "Tampilan situs sumber",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                val webReloadInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { resetErrorAndReload(recreateWebView = renderProcessGone) },
                    interactionSource = webReloadInteraction,
                    modifier = Modifier
                        .pressScale(webReloadInteraction, pressedScale = 0.90f)
                        .testTag("reader_webview_reload_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = if (isEn) "Reload page" else "Muat ulang halaman")
                }
                val webExtInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { runCatching { uriHandler.openUri(chapterUrl) } },
                    interactionSource = webExtInteraction,
                    modifier = Modifier
                        .pressScale(webExtInteraction, pressedScale = 0.90f)
                        .testTag("reader_webview_external_button")
                ) {
                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = if (isEn) "Open in external browser" else "Buka di browser luar")
                }
                val webExitInteraction = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = onExitWebView,
                    interactionSource = webExitInteraction,
                    shape = RoundedCornerShape(50.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .pressScale(webExitInteraction, pressedScale = 0.95f)
                        .testTag("reader_webview_exit_button")
                ) {
                    Text(if (isEn) "Panels" else "Panel", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        val webReduceMotion = LocalReduceMotion.current
        val animatedWebProgress by animateFloatAsState(
            targetValue = (loadProgress / 100f).coerceIn(0f, 1f),
            animationSpec = MotionTokens.progressAnimationSpec(webReduceMotion),
            label = "reader_webview_progress"
        )
        AnimatedVisibility(
            visible = loadProgress in 1..99,
            enter = fadeIn(tween(if (webReduceMotion) MotionTokens.REDUCED_MS else MotionTokens.INSTANT_MS)),
            exit = fadeOut(tween(if (webReduceMotion) MotionTokens.REDUCED_MS else MotionTokens.INSTANT_MS))
        ) {
            LinearProgressIndicator(
                progress = { animatedWebProgress },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (renderProcessGone || webErrorTitle != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .testTag("reader_webview_error_state"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (renderProcessGone) {
                        renderGoneMessage.ifBlank {
                            WebViewDiagnostics.formatRendererGoneMessage(renderGoneDidCrash, renderGonePriority, isEn = isEn)
                        }
                    } else {
                        webErrorTitle.orEmpty()
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                if (!renderProcessGone && !webErrorDetail.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = webErrorDetail.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { resetErrorAndReload(recreateWebView = true) },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("reader_webview_recover_button")
                    ) {
                        Text(if (isEn) "Retry" else "Muat Ulang")
                    }
                    OutlinedButton(
                        onClick = { runCatching { uriHandler.openUri(chapterUrl) } },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("reader_webview_error_open_browser")
                    ) {
                        Text(if (isEn) "Browser" else "Browser")
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onExitWebView,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (isEn) "Back to Panels" else "Kembali ke Panel")
                }
            }
        } else {
            androidx.compose.runtime.key(reloadNonce) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            onResume()
                            resumeTimers()
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            // Use Android System WebView default User-Agent without spoofing a fixed device/Chrome version
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    return if (WebViewRequestFilter.shouldBlockRequest(reqUrl, headlessMode = false)) {
                                        WebViewRequestFilter.emptyBlockedResponse()
                                    } else {
                                        null
                                    }
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    isPageLoading = true
                                    loadProgress = 10
                                    webErrorTitle = null
                                    webErrorDetail = null
                                }

                                override fun onPageCommitVisible(view: WebView?, url: String?) {
                                    view?.evaluateJavascript(WebViewRequestFilter.READER_CLEANUP_CSS_JS, null)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isPageLoading = false
                                    loadProgress = 100
                                    view?.evaluateJavascript(WebViewRequestFilter.READER_CLEANUP_CSS_JS, null)
                                    WebViewCookieBridge.flushCookies()
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame != true) return
                                    isPageLoading = false
                                    loadProgress = 0
                                    webErrorTitle = if (isEn) "Connection failed" else "Koneksi gagal"
                                    webErrorDetail = when (error?.errorCode) {
                                        WebViewClient.ERROR_TIMEOUT ->
                                            if (isEn) "Connection timed out. Please retry or open in browser."
                                            else "Waktu koneksi habis. Muat ulang atau buka di browser."
                                        WebViewClient.ERROR_HOST_LOOKUP ->
                                            if (isEn) "Could not reach the site address. Check DNS or connection."
                                            else "Alamat situs tidak dapat dijangkau. Periksa DNS atau koneksi."
                                        else ->
                                            if (isEn) "Unable to load this chapter page. Check your internet and retry."
                                            else "Tidak dapat memuat halaman bab ini. Periksa internet lalu coba lagi."
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?
                                ) {
                                    if (request?.isForMainFrame != true) return
                                    val statusCode = errorResponse?.statusCode ?: return
                                    if (statusCode < 400) return
                                    isPageLoading = false
                                    loadProgress = 0
                                    webErrorTitle = when {
                                        statusCode == 429 -> if (isEn) "Too many requests (HTTP 429)" else "Terlalu banyak permintaan (HTTP 429)"
                                        statusCode in 500..599 -> if (isEn) "Server unavailable (HTTP $statusCode)" else "Gangguan server (HTTP $statusCode)"
                                        statusCode == 403 -> if (isEn) "Verification required (HTTP 403)" else "Verifikasi diperlukan (HTTP 403)"
                                        else -> if (isEn) "Page error (HTTP $statusCode)" else "Gagal memuat (HTTP $statusCode)"
                                    }
                                    webErrorDetail = com.example.core.localizedHttpErrorMessage(statusCode, if (isEn) "en" else "id")
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: SslErrorHandler?,
                                    error: SslError?
                                ) {
                                    // Never bypass invalid TLS certificates
                                    handler?.cancel()
                                    isPageLoading = false
                                    loadProgress = 0
                                    webErrorTitle = if (isEn) "Insecure connection blocked" else "Koneksi tidak aman diblokir"
                                    webErrorDetail = if (isEn) {
                                        "The site's SSL/TLS certificate could not be verified."
                                    } else {
                                        "Sertifikat SSL/TLS situs tidak dapat diverifikasi."
                                    }
                                }

                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val targetUrl = request?.url?.toString().orEmpty()
                                    return !targetUrl.startsWith("https://", ignoreCase = true) &&
                                        !targetUrl.startsWith("http://", ignoreCase = true)
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    val didCrash = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) detail?.didCrash() else null
                                    val priority = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) detail?.rendererPriorityAtExit() else null
                                    val env = WebViewDiagnostics.captureEnvSnapshot(view?.context)
                                    runCatching {
                                        android.util.Log.w(
                                            "ReaderWebView",
                                            WebViewDiagnostics.formatSanitizedLog(
                                                surface = "reader",
                                                event = "render_process_gone",
                                                env = env,
                                                initialUrl = chapterUrl,
                                                finalUrl = lastLoadedUrl,
                                                didCrash = didCrash,
                                                rendererPriorityAtExit = priority
                                            )
                                        )
                                    }
                                    val deadView = view ?: webViewRef
                                    webViewRef = null
                                    WebViewRequestFilter.disposeDeadWebView(deadView)
                                    loadProgress = 0
                                    renderGoneDidCrash = didCrash
                                    renderGonePriority = priority
                                    renderGoneMessage = WebViewDiagnostics.formatRendererGoneMessage(
                                        didCrash = didCrash,
                                        priority = priority,
                                        isEn = isEn
                                    )
                                    renderProcessGone = true
                                    return true
                                }
                            }
                            lastLoadedUrl = chapterUrl
                            loadUrl(chapterUrl)
                            webViewRef = this
                        }
                    },
                    update = { webView ->
                        if (!renderProcessGone) {
                            webViewRef = webView
                            if (lastLoadedUrl != chapterUrl && chapterUrl.startsWith("http")) {
                                lastLoadedUrl = chapterUrl
                                webView.loadUrl(chapterUrl)
                            }
                        }
                    },
                    onRelease = { webView ->
                        if (webViewRef === webView) {
                            webViewRef = null
                        }
                        WebViewRequestFilter.disposeDeadWebView(webView)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
