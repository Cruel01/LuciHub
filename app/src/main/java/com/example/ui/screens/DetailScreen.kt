package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.example.ui.theme.LuciHubTheme
import com.example.ui.theme.luciHubScreenBackground
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.LocalAppStrings
import com.example.core.formatRelativeTime
import com.example.data.local.LocalResumeEntity
import com.example.data.model.BatchDownloadState
import com.example.data.model.ChapterAccessState
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.model.PaginationUrlValidator
import com.example.data.model.ReadingShelfStatus
import com.example.data.model.ValidatedPaginationUrl
import com.example.data.model.cleanChapterSubtitleAndTimestamp
import com.example.data.model.cleanSynopsisText
import com.example.data.model.decodeHtmlEntities
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.WarningAmber
import com.example.data.model.FetchFailureCategory
import com.example.data.model.SourceFetchState
import com.example.ui.components.ConfirmDeleteManhwaDialog
import com.example.ui.components.CoverGalleryInspector
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.IosButtonPhase
import com.example.ui.components.IosMorphActionButton
import com.example.ui.components.IosSegmentOption
import com.example.ui.components.IosSegmentedPill
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.ManhwaCoverImage
import com.example.ui.components.MotionTokens
import com.example.ui.components.SourceBadgePill
import com.example.ui.components.SourceVerificationWebViewDialog
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic
import com.example.ui.components.rememberTogglePopScale
import com.example.viewmodel.DetailChapterStatusState
import kotlinx.coroutines.launch

private val PAGE_SIZE_OPTIONS = listOf(10, 20, 30, 50)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    manhwa: ManhwaItem,
    chapters: List<ChapterSummary>,
    resumePos: LocalResumeEntity?,
    onBack: () -> Unit,
    onLoadDetail: (ManhwaItem) -> Unit,
    onToggleFavorite: (ManhwaItem) -> Unit,
    onStartOrResumeReader: (ManhwaItem, String?) -> Unit,
    onDownloadChapter: (ManhwaItem, ChapterSummary) -> Unit,
    onDeleteManhwa: (String) -> Unit,
    pageSize: Int = 20,
    onPageSizeChange: (Int) -> Unit = {},
    chaptersLoading: Boolean = false,
    batchDownload: BatchDownloadState = BatchDownloadState(),
    onDownloadChaptersBatch: (ManhwaItem, List<ChapterSummary>) -> Unit = { _, _ -> },
    onCancelBatchDownload: () -> Unit = {},
    onUpdateReadingStatus: (ManhwaItem, ReadingShelfStatus) -> Unit = { _, _ -> },
    hydratedSynopsis: String = "",
    synopsisLoading: Boolean = false,
    onReloadDetail: (ManhwaItem) -> Unit = onLoadDetail,
    cachedAtMillis: Long = 0L,
    chapterStatus: DetailChapterStatusState = DetailChapterStatusState(),
    onCoverLoadFailed: (ManhwaItem, com.example.core.ImageFailureKind) -> Unit = { _, _ -> },
    initialChapterLanguage: String? = null
) {
    BackHandler { onBack() }
    LaunchedEffect(manhwa.id) { onLoadDetail(manhwa) }

    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
    val reduceMotion = LocalReduceMotion.current
    val detailHaptics = rememberIosHaptic()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    var showRawTagsDialog by remember { mutableStateOf(false) }
    var expandSynopsis by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showCoverInspector by remember { mutableStateOf(false) }
    var showWebViewVerify by remember { mutableStateOf(false) }
    val effectiveCoverReferer = remember(manhwa.coverRefererUrl, manhwa.sourceUrls) {
        manhwa.coverRefererUrl.ifBlank { manhwa.sourceUrls.firstOrNull().orEmpty() }
    }

    // Chapter list & batch download controls
    val isMangaDexSource = manhwa.primarySourceId == "src_mangadex"
    val initialLangNormalized = remember(manhwa.id, initialChapterLanguage) {
        when (initialChapterLanguage?.trim()?.lowercase()) {
            "en" -> "en"
            "id" -> "id"
            else -> "en" // Default EN on MangaDex detail pages
        }
    }
    var selectedChapterLang by remember(manhwa.id, initialLangNormalized) {
        mutableStateOf(initialLangNormalized)
    }
    var chapterQuery by remember { mutableStateOf("") }
    var sortNewest by remember { mutableStateOf(true) }
    var currentPage by remember(manhwa.id) { mutableIntStateOf(1) }
    var pageJumpInput by remember { mutableStateOf("") }
    var pageJumpError by remember { mutableStateOf<String?>(null) }
    var batchSelectMode by remember(manhwa.id) { mutableStateOf(false) }
    var selectedChapterIds by remember(manhwa.id) { mutableStateOf(setOf<String>()) }

    fun switchChapterLanguage(nextLang: String) {
        val normalized = if (nextLang.equals("en", ignoreCase = true)) "en" else "id"
        if (selectedChapterLang == normalized) return
        selectedChapterLang = normalized
        currentPage = 1
        selectedChapterIds = emptySet()
        batchSelectMode = false
    }

    val (enChapterCount, idChapterCount) = remember(chapters) {
        var en = 0
        var id = 0
        chapters.forEach { ch ->
            when (ch.languageCode.trim().lowercase()) {
                "en" -> en++
                "id" -> id++
            }
        }
        en to id
    }

    val cleanedSynopsis = remember(manhwa.synopsis, hydratedSynopsis) {
        cleanSynopsisText(hydratedSynopsis).ifBlank { cleanSynopsisText(manhwa.synopsis) }
    }

    val languageFilteredChapters = remember(chapters, isMangaDexSource, selectedChapterLang) {
        if (!isMangaDexSource) {
            chapters
        } else {
            chapters.filter { ch ->
                ch.languageCode.trim().lowercase() == selectedChapterLang
            }
        }
    }

    val filteredChapters = remember(languageFilteredChapters, chapterQuery, sortNewest) {
        val trimmed = chapterQuery.trim()
        val list = if (trimmed.isBlank()) {
            languageFilteredChapters
        } else {
            languageFilteredChapters.filter { ch ->
                val numStr = formatChapterNumber(ch.number)
                numStr.contains(trimmed, ignoreCase = true) ||
                    ch.title.contains(trimmed, ignoreCase = true)
            }
        }
        if (sortNewest) {
            list.sortedWith(compareByDescending<ChapterSummary> { it.number }.thenByDescending { it.publishedAtMillis })
        } else {
            list.sortedWith(compareBy<ChapterSummary> { it.number }.thenBy { it.publishedAtMillis })
        }
    }

    val safePageSize = pageSize.coerceIn(10, 50)
    val totalPages = ((filteredChapters.size + safePageSize - 1) / safePageSize).coerceAtLeast(1)
    LaunchedEffect(totalPages, chapterQuery, sortNewest, safePageSize, selectedChapterLang) {
        if (currentPage > totalPages) currentPage = 1
    }

    val pagedChapters = remember(filteredChapters, currentPage, safePageSize) {
        val startIdx = ((currentPage - 1) * safePageSize).coerceAtLeast(0)
        val endIdx = (startIdx + safePageSize).coerceAtMost(filteredChapters.size)
        if (startIdx >= filteredChapters.size) emptyList() else filteredChapters.subList(startIdx, endIdx)
    }

    val jumpToPage: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(1, totalPages)
        currentPage = clamped
        pageJumpError = null
        scope.launch {
            listState.animateScrollToItem(index = 2)
        }
    }

    val safeResumeTitle = remember(resumePos, isEn) {
        if (resumePos == null) {
            null
        } else {
            val raw = resumePos.chapterTitle.trim()
            if (raw.isBlank() || raw.equals("null", ignoreCase = true)) {
                val numLabel = formatChapterNumber(resumePos.chapterNumber)
                if (isEn) "Ch. $numLabel" else "Bab $numLabel"
            } else {
                raw
            }
        }
    }

    val detailGradients = LuciHubTheme.gradients
    Box(
        modifier = Modifier
            .fillMaxSize()
            .luciHubScreenBackground()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("detail_lazy_list"),
            contentPadding = PaddingValues(bottom = 120.dp)
        ) {
            // Item 0: Hero cover framed on soft LuciHub teal-to-charcoal gradient backdrop
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(352.dp)
                        .background(detailGradients.heroCardSurface),
                    contentAlignment = Alignment.Center
                ) {
                    val heroReveal = remember(manhwa.id) { Animatable(0f) }
                    LaunchedEffect(manhwa.id) {
                        heroReveal.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(MotionTokens.EMPHASIZED_MS, easing = FastOutSlowInEasing)
                        )
                    }
                    val heroInteraction = remember { MutableInteractionSource() }
                    val heroHaptics = rememberIosHaptic()
                    val cleanTitle = remember(manhwa.title) { decodeHtmlEntities(manhwa.title) }
                    Box(
                        modifier = Modifier
                            .padding(top = 74.dp, bottom = 22.dp)
                            .size(width = 186.dp, height = 256.dp)
                            .graphicsLayer {
                                val v = heroReveal.value
                                val s = 0.92f + 0.08f * v
                                scaleX = s
                                scaleY = s
                                alpha = v
                            }
                            .pressScale(heroInteraction, pressedScale = 0.96f)
                            .shadow(14.dp, RoundedCornerShape(22.dp))
                            .clip(RoundedCornerShape(22.dp))
                            .clickable(
                                interactionSource = heroInteraction,
                                indication = LocalIndication.current,
                                role = Role.Button
                            ) {
                                heroHaptics.tick()
                                showCoverInspector = true
                            }
                            .semantics {
                                contentDescription = if (isEn) {
                                    "Inspect cover image for $cleanTitle"
                                } else {
                                    "Perbesar ilustrasi sampul $cleanTitle"
                                }
                            }
                            .testTag("detail_hero_cover")
                    ) {
                        ManhwaCoverImage(
                            coverUrl = manhwa.coverUrl,
                            contentDescription = cleanTitle,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 22,
                            refererUrl = effectiveCoverReferer,
                            onCoverLoadFailed = { _, kind ->
                                onCoverLoadFailed(manhwa, kind)
                            }
                        )
                    }

                    // Bottom overlay row: Source badge (left) and rating/status pill (right)
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val firstSource = manhwa.sourceNames.firstOrNull().orEmpty()
                        if (firstSource.isNotBlank()) {
                            SourceBadgePill(
                                sourceName = firstSource,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(end = 8.dp)
                                    .testTag("detail_source_badge")
                            )
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("detail_rating_status_pill")
                        ) {
                            Text(
                                text = if (manhwa.rating > 0) "★ %.1f · %s".format(manhwa.rating, manhwa.statusEnum().displayLabel(isEn))
                                else manhwa.statusEnum().displayLabel(isEn),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Item 1: Editorial title + metadata + genres + clean expandable synopsis
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val totalChapCount = chapters.size.coerceAtLeast(manhwa.totalChapters.toInt())
                    val cleanHeaderTitle = remember(manhwa.title) { decodeHtmlEntities(manhwa.title) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = cleanHeaderTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("detail_title_text")
                        )
                        val countLabel = if (isEn) "$totalChapCount ch" else "$totalChapCount bab"
                        val cacheLabel = remember(cachedAtMillis, isEn) {
                            formatCacheTimestampLabel(cachedAtMillis, isEn)
                        }
                        Text(
                            text = if (cacheLabel.isNotBlank()) "$countLabel · $cacheLabel" else countLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Text(
                        text = buildString {
                            if (manhwa.author.isNotBlank()) {
                                append(if (isEn) "By ${manhwa.author} · " else "Oleh ${manhwa.author} · ")
                            }
                            append(if (isEn) "Source: " else "Sumber: ")
                            append(manhwa.sourceNames.joinToString(", ").ifBlank { "Manual" })
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        manhwa.effectiveGenres().forEach { genre ->
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50.dp))
                                    .clickable { showRawTagsDialog = true }
                            ) {
                                Text(
                                    text = genre,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                        if (manhwa.rawTags.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50.dp))
                                    .clickable { showRawTagsDialog = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        if (isEn) "Raw tags" else "Tag asli",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }

                    // Clean synopsis with expandable toggle & automatic lazy-load indicator
                    val displaySynopsis = when {
                        cleanedSynopsis.isNotBlank() -> cleanedSynopsis
                        synopsisLoading -> if (isEn) "Loading synopsis..." else "Memuat sinopsis..."
                        else -> if (isEn) "No synopsis available for this title." else "Belum ada sinopsis untuk judul ini."
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                    ) {
                        Text(
                            text = displaySynopsis,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                            maxLines = if (expandSynopsis) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (displaySynopsis.length > 200) {
                            TextButton(
                                onClick = { expandSynopsis = !expandSynopsis },
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("detail_synopsis_toggle")
                            ) {
                                Text(
                                    text = if (expandSynopsis) {
                                        if (isEn) "Show less" else "Ringkas"
                                    } else {
                                        if (isEn) "Read more" else "Selengkapnya"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // Reading Status Shelves (Rak Status Baca)
                    val activeShelf = manhwa.readingShelfStatus()
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isEn) "Reading Shelf" else "Rak Status Baca",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReadingShelfStatus.SHELVES.forEach { shelf ->
                                val selected = activeShelf == shelf
                                FilterChip(
                                    selected = selected,
                                    onClick = { onUpdateReadingStatus(manhwa, shelf) },
                                    shape = RoundedCornerShape(50.dp),
                                    label = {
                                        Text(
                                            shelf.displayLabel(isEn = isEn),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier.testTag("detail_shelf_${shelf.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // Item 2: LuaComic-style chapter header + search + sort + language filter + page size
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.chapterListTitle,
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = if (isEn) "${filteredChapters.size} ch" else "${filteredChapters.size} bab",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (chapters.isNotEmpty() && !(batchDownload.active && batchDownload.manhwaId == manhwa.id)) {
                            val batchToggleInteraction = remember { MutableInteractionSource() }
                            val batchToggleBg by animateColorAsState(
                                targetValue = if (batchSelectMode) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                animationSpec = if (reduceMotion) snap() else tween(MotionTokens.INSTANT_MS),
                                label = "batch_toggle_bg"
                            )
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = batchToggleBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (batchSelectMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .pressScale(batchToggleInteraction, pressedScale = 0.95f)
                                    .clip(RoundedCornerShape(50.dp))
                                    .clickable(
                                        interactionSource = batchToggleInteraction,
                                        indication = LocalIndication.current
                                    ) {
                                        detailHaptics.tick()
                                        batchSelectMode = !batchSelectMode
                                        if (!batchSelectMode) selectedChapterIds = emptySet()
                                    }
                                    .testTag("detail_batch_download_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    AnimatedContent(
                                        targetState = batchSelectMode,
                                        transitionSpec = { MotionTokens.statusFadeTransition(reduceMotion) },
                                        label = "batch_toggle_label"
                                    ) { selecting ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (selecting) Icons.Rounded.Close else Icons.Rounded.LibraryAddCheck,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = if (selecting) {
                                                    if (isEn) "Cancel" else "Batal"
                                                } else {
                                                    if (isEn) "Batch" else "Unduh Massal"
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Active Batch Download Progress Card
                    val showBatchCard = batchDownload.active && batchDownload.manhwaId == manhwa.id
                    AnimatedVisibility(
                        visible = showBatchCard,
                        enter = if (reduceMotion) fadeIn(tween(MotionTokens.REDUCED_MS)) else expandVertically(MotionTokens.iosSpring()) + fadeIn(tween(MotionTokens.INSTANT_MS)),
                        exit = if (reduceMotion) fadeOut(tween(MotionTokens.REDUCED_MS)) else shrinkVertically(MotionTokens.iosSpring()) + fadeOut(tween(MotionTokens.INSTANT_MS))
                    ) {
                        val frac = if (batchDownload.total > 0) {
                            (batchDownload.completed + batchDownload.failed).toFloat() / batchDownload.total.toFloat()
                        } else 0f
                        val animatedBatchFrac by animateFloatAsState(
                            targetValue = frac.coerceIn(0f, 1f),
                            animationSpec = MotionTokens.progressAnimationSpec(reduceMotion),
                            label = "batch_progress_frac"
                        )
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detail_batch_progress_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isEn) {
                                            "Downloading ${batchDownload.currentChapterTitle} (${batchDownload.completed + batchDownload.failed}/${batchDownload.total})"
                                        } else {
                                            "Mengunduh ${batchDownload.currentChapterTitle} (${batchDownload.completed + batchDownload.failed}/${batchDownload.total})"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = onCancelBatchDownload,
                                        modifier = Modifier.testTag("detail_batch_download_cancel")
                                    ) {
                                        Text(if (isEn) "Cancel" else "Batal")
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { animatedBatchFrac },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50.dp)),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // Batch selection controls bar
                    if (batchSelectMode) {
                        val unsavedOnPage = pagedChapters.filter { canChapterDownloadOffline(it) }.map { it.id }.toSet()
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, detailGradients.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(detailGradients.cardSurface, RoundedCornerShape(18.dp))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TextButton(
                                    onClick = {
                                        selectedChapterIds = if (unsavedOnPage.isNotEmpty() && unsavedOnPage.all { it in selectedChapterIds }) {
                                            selectedChapterIds - unsavedOnPage
                                        } else {
                                            selectedChapterIds + unsavedOnPage
                                        }
                                    },
                                    modifier = Modifier.testTag("detail_batch_select_page")
                                ) {
                                    Text(
                                        text = if (isEn) "This Page" else "Pilih Hal Ini",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                IosMorphActionButton(
                                    label = if (isEn) "Download (${selectedChapterIds.size})" else "Unduh (${selectedChapterIds.size})",
                                    phase = if (batchDownload.active) IosButtonPhase.LOADING else IosButtonPhase.IDLE,
                                    loadingLabel = if (isEn) "Downloading..." else "Mengunduh...",
                                    icon = Icons.Rounded.Download,
                                    enabled = selectedChapterIds.isNotEmpty(),
                                    onClick = {
                                        val chosen = chapters.filter { it.id in selectedChapterIds && canChapterDownloadOffline(it) }
                                        onDownloadChaptersBatch(manhwa, chosen)
                                        batchSelectMode = false
                                        selectedChapterIds = emptySet()
                                    },
                                    modifier = Modifier.testTag("detail_batch_download_start")
                                )
                            }
                        }
                    }

                    val showChapterStatusBanner = !chaptersLoading && (
                        chapterStatus.isPartialWarning ||
                            chapterStatus.isStaleCacheFallback ||
                            chapterStatus.needsWebViewFallback ||
                            (chapters.isEmpty() && chapterStatus.fetchState != SourceFetchState.SUCCESS)
                        )
                    if (showChapterStatusBanner) {
                        val isBlocked = chapterStatus.needsWebViewFallback ||
                            chapterStatus.failureCategory == FetchFailureCategory.CLOUDFLARE_CHALLENGE ||
                            chapterStatus.failureCategory == FetchFailureCategory.ACCESS_DENIED_403
                        val bannerSummary = when {
                            isBlocked ->
                                if (isEn) "This site needs browser verification before chapters can load."
                                else "Situs memerlukan verifikasi browser sebelum daftar bab bisa dimuat."
                            chapterStatus.isStaleCacheFallback ->
                                if (isEn) "Showing saved chapters because refreshing from source failed."
                                else "Menampilkan bab tersimpan karena pembaruan dari sumber gagal."
                            chapterStatus.isPartialWarning ->
                                if (isEn) "Chapter list looks incomplete (${chapters.size} loaded). Try reloading or opening the site."
                                else "Daftar bab terlihat belum lengkap (${chapters.size} termuat). Coba muat ulang atau buka halaman situs."
                            chapterStatus.fetchState == SourceFetchState.TIMEOUT ->
                                if (isEn) "Loading chapters timed out. Cached list is preserved."
                                else "Memuat daftar bab terlalu lama. Daftar tersimpan tetap dipertahankan."
                            else ->
                                if (isEn) "Could not load full chapters from source right now."
                                else "Belum bisa memuat daftar bab lengkap dari sumber saat ini."
                        }
                        val canShowWebView = (isBlocked || chapters.isEmpty()) &&
                            manhwa.sourceUrls.any { it.startsWith("http", ignoreCase = true) }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (isBlocked) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isBlocked) {
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detail_chapter_status_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = if (isBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = bannerSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onReloadDetail(manhwa) },
                                        shape = RoundedCornerShape(50.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("detail_banner_retry_button")
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isEn) "Retry" else "Coba Lagi")
                                    }
                                    if (canShowWebView) {
                                        Button(
                                            onClick = { showWebViewVerify = true },
                                            shape = RoundedCornerShape(50.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("detail_banner_webview_button")
                                        ) {
                                            Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (isEn) "Open Site" else "Buka Situs")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Search + Sort row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = chapterQuery,
                            onValueChange = {
                                chapterQuery = it
                                currentPage = 1
                            },
                            placeholder = {
                                Text(
                                    strings.chapterSearchPlaceholder,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            trailingIcon = {
                                if (chapterQuery.isNotEmpty()) {
                                    IconButton(onClick = { chapterQuery = ""; currentPage = 1 }) {
                                        Icon(Icons.Rounded.Clear, contentDescription = if (isEn) "Clear" else "Hapus")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("detail_chapter_search")
                        )

                        val sortInteraction = remember { MutableInteractionSource() }
                        val sortRotation by animateFloatAsState(
                            targetValue = if (sortNewest) 0f else 180f,
                            animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
                            label = "sort_icon_rot"
                        )
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, detailGradients.cardBorder),
                            modifier = Modifier
                                .height(52.dp)
                                .pressScale(sortInteraction, pressedScale = 0.95f)
                                .clip(RoundedCornerShape(50.dp))
                                .background(detailGradients.chipSurface, RoundedCornerShape(50.dp))
                                .clickable(
                                    interactionSource = sortInteraction,
                                    indication = LocalIndication.current
                                ) {
                                    detailHaptics.tick()
                                    sortNewest = !sortNewest
                                }
                                .testTag("detail_chapter_sort")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.SwapVert,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .graphicsLayer { rotationZ = sortRotation }
                                )
                                AnimatedContent(
                                    targetState = if (sortNewest) strings.sortNewest else strings.sortOldest,
                                    transitionSpec = { MotionTokens.statusFadeTransition(reduceMotion) },
                                    label = "sort_label"
                                ) { label ->
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    if (isMangaDexSource) {
                        IosSegmentedPill(
                            options = listOf(
                                IosSegmentOption(
                                    value = "en",
                                    label = "EN ($enChapterCount)",
                                    testTag = "detail_chapter_lang_en"
                                ),
                                IosSegmentOption(
                                    value = "id",
                                    label = "ID ($idChapterCount)",
                                    testTag = "detail_chapter_lang_id"
                                )
                            ),
                            selectedValue = selectedChapterLang,
                            onSelect = { nextLang -> switchChapterLanguage(nextLang) },
                            indicatorColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = Color.White,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detail_chapter_lang_pill")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${strings.itemsPerPage}:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IosSegmentedPill(
                            options = PAGE_SIZE_OPTIONS.map { sizeOption ->
                                IosSegmentOption(
                                    value = sizeOption,
                                    label = "$sizeOption",
                                    testTag = "page_size_$sizeOption"
                                )
                            },
                            selectedValue = safePageSize,
                            onSelect = { sizeOption ->
                                onPageSizeChange(sizeOption)
                                currentPage = 1
                            },
                            indicatorColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = Color.White,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (totalPages > 1) {
                            Text(
                                text = "${if (isEn) "Page" else "Hal"} $currentPage/$totalPages",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                }
            }

            // Chapter list body
            if (chaptersLoading && chapters.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else if (pagedChapters.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, detailGradients.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .background(detailGradients.cardSurface, RoundedCornerShape(22.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val altLang = if (selectedChapterLang == "id") "en" else "id"
                            val altCount = if (altLang == "en") enChapterCount else idChapterCount
                            val showLangEmptyQuickSwitch = isMangaDexSource &&
                                chapterQuery.isBlank() &&
                                languageFilteredChapters.isEmpty() &&
                                altCount > 0
                            Text(
                                text = when {
                                    showLangEmptyQuickSwitch ->
                                        if (isEn) {
                                            "No ${selectedChapterLang.uppercase()} chapters available."
                                        } else {
                                            "Belum ada bab bahasa ${selectedChapterLang.uppercase()}."
                                        }
                                    else ->
                                        if (isEn) "No matching chapters found." else "Tidak ada bab yang cocok."
                                },
                                style = MaterialTheme.typography.titleSmall,
                                textAlign = TextAlign.Center
                            )
                            if (showLangEmptyQuickSwitch) {
                                Button(
                                    onClick = { switchChapterLanguage(altLang) },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("detail_lang_quick_switch_button")
                                ) {
                                    Text(
                                        if (isEn) {
                                            "Switch to ${altLang.uppercase()} ($altCount)"
                                        } else {
                                            "Lihat ${altLang.uppercase()} ($altCount)"
                                        }
                                    )
                                }
                            } else if (chapterQuery.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        chapterQuery = ""
                                        currentPage = 1
                                    },
                                    shape = RoundedCornerShape(50.dp)
                                ) {
                                    Text(if (isEn) "Show all chapters" else "Tampilkan semua bab")
                                }
                            }
                        }
                    }
                }
            } else {
                items(pagedChapters, key = { it.id }) { ch ->
                    val isSelected = ch.id in selectedChapterIds
                    LuaComicChapterRow(
                        chapter = ch,
                        fallbackCoverUrl = manhwa.coverUrl,
                        fallbackRefererUrl = effectiveCoverReferer,
                        isEn = isEn,
                        freeLabel = strings.freeLabel,
                        selectionMode = batchSelectMode,
                        selected = isSelected,
                        onOpen = {
                            if (batchSelectMode) {
                                if (canChapterDownloadOffline(ch)) {
                                    selectedChapterIds = if (isSelected) selectedChapterIds - ch.id else selectedChapterIds + ch.id
                                }
                            } else if (ch.accessState == ChapterAccessState.EXTERNAL) {
                                when (val validated = PaginationUrlValidator.validate(ch.externalUrl)) {
                                    is ValidatedPaginationUrl.Valid -> runCatching { uriHandler.openUri(validated.normalizedUrl) }
                                    is ValidatedPaginationUrl.Rejected -> onStartOrResumeReader(manhwa, ch.id)
                                }
                            } else {
                                onStartOrResumeReader(manhwa, ch.id)
                            }
                        },
                        onDownload = { onDownloadChapter(manhwa, ch) },
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS),
                                placementSpec = if (reduceMotion) null else MotionTokens.iosSpring(),
                                fadeOutSpec = if (reduceMotion) null else tween(MotionTokens.INSTANT_MS)
                            )
                            .padding(horizontal = 20.dp, vertical = 5.dp)
                    )
                }
            }

            // Smart Ellipsis Pagination Bar (< 1 2 3 4 ... 20 > + jump input)
            if (filteredChapters.isNotEmpty() && totalPages > 1) {
                item {
                    SmartPaginationBar(
                        currentPage = currentPage,
                        totalPages = totalPages,
                        jumpInput = pageJumpInput,
                        jumpError = pageJumpError,
                        jumpPlaceholder = strings.jumpPagePlaceholder,
                        goLabel = strings.goButton,
                        onPageSelect = jumpToPage,
                        onJumpInputChange = { txt ->
                            pageJumpInput = txt.filter { it.isDigit() }.take(4)
                            pageJumpError = null
                        },
                        onJumpSubmit = {
                            val parsed = pageJumpInput.toIntOrNull()
                            if (parsed == null || parsed !in 1..totalPages) {
                                pageJumpError = if (isEn) "Enter 1–$totalPages" else "Masukkan 1–$totalPages"
                            } else {
                                jumpToPage(parsed)
                                pageJumpInput = ""
                            }
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                    )
                }
            }
        }

        // PINNED Floating Top Bar outside LazyColumn so bright covers never obscure controls
        val reduceMotion = LocalReduceMotion.current
        val detailHaptics = rememberIosHaptic()
        val backInteraction = remember { MutableInteractionSource() }
        val reloadInteraction = remember { MutableInteractionSource() }
        val deleteInteraction = remember { MutableInteractionSource() }
        val favInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shadowElevation = 6.dp,
                tonalElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.pressScale(backInteraction, pressedScale = 0.9f)
            ) {
                IconButton(
                    onClick = {
                        detailHaptics.tick()
                        onBack()
                    },
                    interactionSource = backInteraction,
                    modifier = Modifier.testTag("detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = if (isEn) "Back" else "Kembali",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shadowElevation = 6.dp,
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    modifier = Modifier.pressScale(reloadInteraction, pressedScale = 0.9f)
                ) {
                    IconButton(
                        onClick = {
                            detailHaptics.tick()
                            onReloadDetail(manhwa)
                        },
                        enabled = !chaptersLoading,
                        interactionSource = reloadInteraction,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("detail_reload_button")
                    ) {
                        if (chaptersLoading) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = if (isEn) "Reload chapters" else "Muat ulang daftar bab",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shadowElevation = 6.dp,
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    modifier = Modifier.pressScale(deleteInteraction, pressedScale = 0.9f)
                ) {
                    IconButton(
                        onClick = {
                            detailHaptics.tick()
                            showDeleteConfirmDialog = true
                        },
                        interactionSource = deleteInteraction,
                        modifier = Modifier.testTag("detail_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = if (isEn) "Delete manhwa" else "Hapus manhwa",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shadowElevation = 6.dp,
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    modifier = Modifier.pressScale(favInteraction, pressedScale = 0.9f)
                ) {
                    val favPopScale = rememberTogglePopScale(active = manhwa.favorite, peakScale = 1.28f)
                    IconButton(
                        onClick = {
                            detailHaptics.confirm()
                            onToggleFavorite(manhwa)
                        },
                        interactionSource = favInteraction,
                        modifier = Modifier.testTag("detail_favorite_button")
                    ) {
                        AnimatedContent(
                            targetState = manhwa.favorite,
                            transitionSpec = {
                                if (reduceMotion) {
                                    fadeIn(tween(MotionTokens.REDUCED_MS)) togetherWith fadeOut(tween(MotionTokens.REDUCED_MS))
                                } else {
                                    (scaleIn(MotionTokens.iosPopSpring(), initialScale = 0.65f) + fadeIn(tween(110))) togetherWith
                                        (scaleOut(targetScale = 0.65f) + fadeOut(tween(90)))
                                }
                            },
                            label = "detailFavoriteIcon",
                            modifier = Modifier.graphicsLayer {
                                scaleX = favPopScale
                                scaleY = favPopScale
                            }
                        ) { fav ->
                            Icon(
                                imageVector = if (fav) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = if (isEn) "Bookmark" else "Simpan ke Pustaka",
                                tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Floating Bottom Rounded Apricot CTA Bar
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            val readCtaInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = {
                    detailHaptics.confirm()
                    onStartOrResumeReader(manhwa, resumePos?.chapterId)
                },
                interactionSource = readCtaInteraction,
                shape = RoundedCornerShape(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .pressScale(readCtaInteraction, pressedScale = 0.965f)
                    .shadow(10.dp, RoundedCornerShape(50.dp))
                    .testTag("detail_read_cta")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null)
                        Text(
                            text = if (resumePos != null) {
                                "${if (isEn) "Pg" else "Hal"} ${resumePos.lastPageIndex + 1}/${resumePos.totalPages.coerceAtLeast(1)}"
                            } else {
                                if (isEn) "Ready to read" else "Siap dibaca"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = if (safeResumeTitle != null) {
                            "${strings.continueReadingPrefix} · $safeResumeTitle"
                        } else {
                            strings.startReading
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showRawTagsDialog) {
        AlertDialog(
            onDismissRequest = { showRawTagsDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(if (isEn) "Cross-Site Tag Normalization" else "Normalisasi Tag Lintas Situs")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isEn) {
                            "Canonical Genres: ${manhwa.normalizedGenres.joinToString(", ").ifBlank { "Not normalized by AI yet" }}"
                        } else {
                            "Genre Kanonikal (Terpadu): ${manhwa.normalizedGenres.joinToString(", ").ifBlank { "Belum dinormalisasi AI" }}"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = if (isEn) {
                            "Original Source Tags: ${manhwa.rawTags.joinToString(", ").ifBlank { "None" }}"
                        } else {
                            "Tag Mentah Situs Asal: ${manhwa.rawTags.joinToString(", ").ifBlank { "Tidak ada" }}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showRawTagsDialog = false },
                    shape = RoundedCornerShape(50.dp)
                ) {
                    Text(strings.close)
                }
            }
        )
    }

    if (showDeleteConfirmDialog) {
        ConfirmDeleteManhwaDialog(
            title = decodeHtmlEntities(manhwa.title),
            isEn = isEn,
            onConfirm = {
                showDeleteConfirmDialog = false
                onDeleteManhwa(manhwa.id)
                onBack()
            },
            onDismiss = { showDeleteConfirmDialog = false }
        )
    }

    if (showCoverInspector) {
        CoverGalleryInspector(
            coverUrl = manhwa.coverUrl,
            title = decodeHtmlEntities(manhwa.title),
            sourceUrl = manhwa.sourceUrls.firstOrNull().orEmpty(),
            coverRefererUrl = manhwa.coverRefererUrl,
            isEn = isEn,
            onDismiss = { showCoverInspector = false }
        )
    }

    if (showWebViewVerify) {
        val targetUrl = manhwa.sourceUrls.firstOrNull { it.startsWith("http", ignoreCase = true) }.orEmpty()
        if (targetUrl.isNotBlank()) {
            SourceVerificationWebViewDialog(
                sourceName = manhwa.sourceNames.firstOrNull() ?: if (isEn) "Source" else "Sumber",
                targetUrl = targetUrl,
                onDismiss = { showWebViewVerify = false },
                onVerifiedAndRetry = {
                    showWebViewVerify = false
                    onReloadDetail(manhwa)
                }
            )
        }
    }
}

@Composable
private fun LuaComicChapterRow(
    chapter: ChapterSummary,
    fallbackCoverUrl: String,
    fallbackRefererUrl: String = "",
    isEn: Boolean,
    freeLabel: String,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    selected: Boolean = false
) {
    val numText = formatChapterNumber(chapter.number)
    val mainLabel = if (isEn) "Chapter $numText" else "Bab $numText"
    val (parsedSubtitleText, parsedSubtitleTs) = remember(chapter.title) {
        cleanChapterSubtitleAndTimestamp(chapter.title)
    }
    val cleanSubtitle = remember(parsedSubtitleText, numText) {
        val t = decodeHtmlEntities(parsedSubtitleText).trim()
        when {
            t.isBlank() || t.equals("null", ignoreCase = true) -> null
            t.equals("Chapter $numText", ignoreCase = true) -> null
            t.equals("Bab $numText", ignoreCase = true) -> null
            t.equals("Ch. $numText", ignoreCase = true) -> null
            t.equals(numText, ignoreCase = true) -> null
            else -> t.replace(Regex("""^(Chapter|Bab|Ch\.?)\s*\d+(\.\d+)?\s*[-:·]?\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { null }
        }
    }
    val effectivePublishedMs = remember(chapter.publishedAtMillis, parsedSubtitleTs) {
        val now = System.currentTimeMillis()
        when {
            parsedSubtitleTs > 0L && (chapter.publishedAtMillis <= 0L || (now - chapter.publishedAtMillis) < 120_000L) -> parsedSubtitleTs
            else -> chapter.publishedAtMillis
        }
    }
    val relTime = remember(effectivePublishedMs, isEn) {
        if (effectivePublishedMs > 0L) {
            formatRelativeTime(effectivePublishedMs, if (isEn) "en" else "id")
        } else {
            ""
        }
    }
    val unlockDateShort = remember(chapter.unlockAtMillis, isEn) {
        if (chapter.unlockAtMillis > System.currentTimeMillis()) {
            val locale = if (isEn) Locale.ENGLISH else Locale.forLanguageTag("id-ID")
            SimpleDateFormat("d MMM", locale).format(Date(chapter.unlockAtMillis))
        } else ""
    }
    val effectiveAccessState = when {
        chapter.accessState == ChapterAccessState.EXTERNAL -> ChapterAccessState.EXTERNAL
        chapter.accessState == ChapterAccessState.UPCOMING -> ChapterAccessState.UPCOMING
        chapter.accessState == ChapterAccessState.PAID || chapter.isLocked -> ChapterAccessState.PAID
        chapter.accessState == ChapterAccessState.UNVERIFIED -> ChapterAccessState.UNVERIFIED
        else -> ChapterAccessState.FREE
    }
    val isPaid = effectiveAccessState == ChapterAccessState.PAID
    val isUpcoming = effectiveAccessState == ChapterAccessState.UPCOMING
    val isExternal = effectiveAccessState == ChapterAccessState.EXTERNAL
    val isUnverified = effectiveAccessState == ChapterAccessState.UNVERIFIED
    val isDownloadBlocked = isPaid || isUpcoming || isExternal
    val paidBadgeText = remember(chapter.coinPrice, isEn) {
        when {
            chapter.coinPrice > 0 && isEn -> "${chapter.coinPrice} coins"
            chapter.coinPrice > 0 -> "${chapter.coinPrice} koin"
            isEn -> "Paid"
            else -> "Berbayar"
        }
    }
    val upcomingBadgeText = remember(unlockDateShort, isEn) {
        when {
            unlockDateShort.isNotBlank() && isEn -> "Free $unlockDateShort"
            unlockDateShort.isNotBlank() -> "Gratis $unlockDateShort"
            isEn -> "Upcoming"
            else -> "Segera"
        }
    }
    val externalBadgeText = if (isEn) "Official" else "Resmi"
    val unverifiedBadgeText = if (isEn) "Unverified" else "Belum dicek"

    val reduceMotion = LocalReduceMotion.current
    val rowInteraction = remember { MutableInteractionSource() }
    val downloadInteraction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isPaid || isUpcoming) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        border = if (isPaid || isUpcoming) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        } else null,
        modifier = modifier
            .fillMaxWidth()
            .pressScale(rowInteraction, pressedScale = 0.98f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = rowInteraction,
                indication = LocalIndication.current
            ) { onOpen() }
            .testTag("chapter_row_${chapter.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 54.dp, height = 76.dp)
                    .testTag("chapter_thumb_${chapter.id}")
            ) {
                // Single cover source: every chapter row always uses the series cover & referer
                ManhwaCoverImage(
                    coverUrl = fallbackCoverUrl,
                    contentDescription = mainLabel,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 10,
                    refererUrl = fallbackRefererUrl
                )
                if (isPaid || isUpcoming || isExternal) {
                    val overlayIcon = when {
                        isExternal -> Icons.Rounded.OpenInBrowser
                        isUpcoming -> Icons.Rounded.Schedule
                        else -> Icons.Rounded.Lock
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.42f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = overlayIcon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = mainLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isPaid || isUpcoming) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (cleanSubtitle != null) {
                    Text(
                        text = cleanSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isPaid || isUpcoming) 0.58f else 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val metaParts = buildList {
                    if (relTime.isNotBlank()) add(relTime)
                    when {
                        isPaid && unlockDateShort.isNotBlank() ->
                            add(if (isEn) "Free $unlockDateShort" else "Gratis $unlockDateShort")
                        isPaid && chapter.lockReason.isNotBlank() ->
                            add(chapter.lockReason)
                        isUpcoming && chapter.lockReason.isNotBlank() ->
                            add(chapter.lockReason)
                        isExternal ->
                            add(if (isEn) "Opens official site" else "Buka situs resmi")
                        isUnverified ->
                            add(unverifiedBadgeText)
                    }
                }
                val metaText = metaParts.joinToString(" · ")
                if (metaText.isNotBlank()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            AnimatedContent(
                targetState = selectionMode,
                transitionSpec = { MotionTokens.statusFadeTransition(reduceMotion) },
                label = "chapter_trailing_mode"
            ) { inSelectionMode ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (inSelectionMode) {
                        Checkbox(
                            checked = !isDownloadBlocked && (chapter.offlineSaved || selected),
                            enabled = !chapter.offlineSaved && !isDownloadBlocked,
                            onCheckedChange = { onOpen() },
                            modifier = Modifier.testTag("batch_check_${chapter.id}")
                        )
                    } else if (isPaid || isUpcoming || isExternal) {
                        val badgeIcon = when {
                            isExternal -> Icons.Rounded.OpenInBrowser
                            isUpcoming -> Icons.Rounded.Schedule
                            else -> Icons.Rounded.Lock
                        }
                        val badgeText = when {
                            isExternal -> externalBadgeText
                            isUpcoming -> upcomingBadgeText
                            else -> paidBadgeText
                        }
                        val badgeTint = when {
                            isExternal -> MaterialTheme.colorScheme.secondary
                            isUpcoming -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, badgeTint.copy(alpha = 0.42f)),
                            modifier = Modifier.testTag("chapter_locked_badge_${chapter.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = badgeIcon,
                                    contentDescription = badgeText,
                                    tint = badgeTint,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = badgeTint,
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        val dlCircleBg by animateColorAsState(
                            targetValue = if (chapter.offlineSaved) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            animationSpec = if (reduceMotion) snap() else tween(MotionTokens.INSTANT_MS),
                            label = "chapter_dl_bg"
                        )
                        IconButton(
                            onClick = onDownload,
                            interactionSource = downloadInteraction,
                            modifier = Modifier
                                .pressScale(downloadInteraction, pressedScale = 0.90f)
                                .testTag("download_chapter_${chapter.id}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(dlCircleBg),
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedContent(
                                    targetState = chapter.offlineSaved,
                                    transitionSpec = { MotionTokens.statusFadeTransition(reduceMotion) },
                                    label = "chapter_dl_icon"
                                ) { saved ->
                                    Icon(
                                        imageVector = if (saved) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                        contentDescription = if (isEn) "Download offline $mainLabel" else "Unduh offline $mainLabel",
                                        tint = if (saved) Color.White else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = if (isUnverified) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            } else null
                        ) {
                            if (isUnverified) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                        contentDescription = unverifiedBadgeText,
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
                            } else {
                                Text(
                                    text = freeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun canChapterDownloadOffline(chapter: ChapterSummary): Boolean =
    !chapter.offlineSaved &&
        !chapter.isLocked &&
        chapter.accessState != ChapterAccessState.PAID &&
        chapter.accessState != ChapterAccessState.UPCOMING &&
        chapter.accessState != ChapterAccessState.EXTERNAL

/**
 * Smart ellipsis pagination bar: < 1 2 3 4 ... 20 > with direct page jump box.
 */
@Composable
private fun SmartPaginationBar(
    currentPage: Int,
    totalPages: Int,
    jumpInput: String,
    jumpError: String?,
    jumpPlaceholder: String,
    goLabel: String,
    onPageSelect: (Int) -> Unit,
    onJumpInputChange: (String) -> Unit,
    onJumpSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val tokens = remember(currentPage, totalPages) {
        buildPaginationTokens(currentPage, totalPages)
    }

    val g = LuciHubTheme.gradients
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, g.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .background(g.cardSurface, RoundedCornerShape(24.dp))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val prevInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        if (currentPage > 1) {
                            haptics.tick()
                            onPageSelect(currentPage - 1)
                        }
                    },
                    enabled = currentPage > 1,
                    interactionSource = prevInteraction,
                    modifier = Modifier
                        .size(48.dp)
                        .pressScale(prevInteraction, pressedScale = 0.90f)
                        .testTag("pagination_prev")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Previous",
                            tint = if (currentPage > 1) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                        )
                    }
                }

                tokens.forEach { token ->
                    if (token == -1) {
                        Text(
                            text = "…",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    } else {
                        val isActive = token == currentPage
                        val pageInteraction = remember(token) { MutableInteractionSource() }
                        val pageBg by animateColorAsState(
                            targetValue = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            animationSpec = if (reduceMotion) snap() else tween(MotionTokens.INSTANT_MS),
                            label = "page_bg_$token"
                        )
                        val pageTextColor by animateColorAsState(
                            targetValue = if (isActive) Color.White else MaterialTheme.colorScheme.onSurface,
                            animationSpec = if (reduceMotion) snap() else tween(MotionTokens.INSTANT_MS),
                            label = "page_fg_$token"
                        )
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .padding(horizontal = 1.dp)
                                .size(48.dp)
                                .pressScale(pageInteraction, pressedScale = 0.92f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(
                                    interactionSource = pageInteraction,
                                    indication = LocalIndication.current
                                ) {
                                    haptics.tick()
                                    onPageSelect(token)
                                }
                                .testTag("pagination_page_$token"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(pageBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$token",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = pageTextColor,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                val nextInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        if (currentPage < totalPages) {
                            haptics.tick()
                            onPageSelect(currentPage + 1)
                        }
                    },
                    enabled = currentPage < totalPages,
                    interactionSource = nextInteraction,
                    modifier = Modifier
                        .size(48.dp)
                        .pressScale(nextInteraction, pressedScale = 0.90f)
                        .testTag("pagination_next")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Next",
                            tint = if (currentPage < totalPages) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                        )
                    }
                }
            }

            // Direct page jump box
            val jumpKeyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            val jumpFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
            val jumpBtnInteraction = remember { MutableInteractionSource() }
            val submitJumpAndHideKeyboard: () -> Unit = {
                jumpFocusManager.clearFocus()
                jumpKeyboardController?.hide()
                onJumpSubmit()
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = jumpInput,
                    onValueChange = onJumpInputChange,
                    placeholder = {
                        Text(jumpPlaceholder, style = MaterialTheme.typography.bodySmall)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(50.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submitJumpAndHideKeyboard() }),
                    modifier = Modifier
                        .width(120.dp)
                        .testTag("pagination_jump_input")
                )
                Button(
                    onClick = {
                        haptics.tick()
                        submitJumpAndHideKeyboard()
                    },
                    interactionSource = jumpBtnInteraction,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .pressScale(jumpBtnInteraction, pressedScale = 0.95f)
                        .testTag("pagination_jump_button")
                ) {
                    Text(goLabel)
                }
            }

            AnimatedVisibility(
                visible = jumpError != null,
                enter = if (reduceMotion) fadeIn(tween(MotionTokens.REDUCED_MS)) else expandVertically(MotionTokens.iosSpring()) + fadeIn(tween(MotionTokens.INSTANT_MS)),
                exit = if (reduceMotion) fadeOut(tween(MotionTokens.REDUCED_MS)) else shrinkVertically(MotionTokens.iosSpring()) + fadeOut(tween(MotionTokens.INSTANT_MS))
            ) {
                Text(
                    text = jumpError.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * Generates compact page number tokens using -1 as an ellipsis marker.
 * Example for total=20, current=1: [1, 2, 3, 4, -1, 20]
 * Example for total=20, current=10: [1, -1, 9, 10, 11, -1, 20]
 */
private fun buildPaginationTokens(current: Int, total: Int): List<Int> {
    if (total <= 6) return (1..total).toList()
    val result = mutableListOf<Int>()
    when {
        current <= 3 -> {
            result.addAll(listOf(1, 2, 3, 4, -1, total))
        }
        current >= total - 2 -> {
            result.addAll(listOf(1, -1, total - 3, total - 2, total - 1, total))
        }
        else -> {
            result.addAll(listOf(1, -1, current - 1, current, current + 1, -1, total))
        }
    }
    return result
}

private fun formatChapterNumber(number: Double): String =
    if (number % 1.0 == 0.0) number.toInt().toString() else number.toString()

private fun formatCacheTimestampLabel(cachedAtMillis: Long, isEn: Boolean): String {
    if (cachedAtMillis <= 0L) return ""
    val diffMs = (System.currentTimeMillis() - cachedAtMillis).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    val hours = mins / 60L
    val days = hours / 24L
    return when {
        mins < 1L -> if (isEn) "Cached just now" else "Cache baru saja"
        mins < 60L -> if (isEn) "Cached ${mins}m ago" else "Cache $mins mnt lalu"
        hours < 24L -> if (isEn) "Cached ${hours}h ago" else "Cache $hours jam lalu"
        else -> if (isEn) "Cached ${days}d ago" else "Cache $days hr lalu"
    }
}
