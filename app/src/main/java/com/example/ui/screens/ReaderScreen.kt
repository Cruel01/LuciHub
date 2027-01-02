package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.imageLoader
import coil.network.HttpException
import coil.request.CachePolicy
import com.example.core.LocalAppStrings
import com.example.core.NetworkImageLoader
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterSummary
import com.example.data.model.ProgressLinePosition
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderReadingMode
import com.example.ui.components.IosSlider
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.MotionTokens
import com.example.ui.components.formatDurationIndonesian
import com.example.ui.components.pressScale
import com.example.ui.components.rememberIosHaptic
import com.example.viewmodel.ReaderSessionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLException

/**
 * Clean, distraction-free reader for scanned manhwa panels:
 * - Visible loading placeholders & tiny/broken image detection to eliminate blank black screens.
 * - Built-in WebView fallback when a scanlation host enforces Cloudflare/JS rendering.
 * - Horizontal floating bottom bar with Prev/Next chapter, Chapter List sheet, Auto-scroll,
 *   and Reader Settings (continuous reading, auto-scroll speed, 5-position progress line).
 */
@Composable
fun ReaderScreen(
    readerState: ReaderSessionState,
    prefs: ReaderPreferences,
    onBack: () -> Unit,
    onPageChanged: (Int, Int) -> Unit,
    onSwitchChapter: (ChapterSummary) -> Unit,
    onBookmarkPage: (String) -> Unit,
    onExitAndSave: (Boolean) -> Unit,
    onContinuousReadingChange: (Boolean) -> Unit = {},
    onAutoScrollSpeedChange: (Int) -> Unit = {},
    onProgressLineChange: (ProgressLinePosition) -> Unit = {},
    onReadingModeChange: (ReaderReadingMode) -> Unit = {},
    onResetReaderSettings: () -> Unit = {},
    onReportChapterAccessProof: (
        manhwaId: String,
        chapter: ChapterSummary,
        loadedPanelCount: Int,
        totalPanelCount: Int,
        isPaywallDetected: Boolean
    ) -> Unit = { _, _, _, _, _ -> }
) {
    val isEn = LocalAppStrings.current.langCode == "en"
    val currentOnReportProof by rememberUpdatedState(onReportChapterAccessProof)
    var proofReportedForChapterId by remember(readerState.activeChapter?.id) { mutableStateOf(false) }
    val currentOnExitAndSave by rememberUpdatedState(onExitAndSave)
    var exitSaved by remember(readerState.manhwa?.id) { mutableStateOf(false) }

    var useWebViewMode by remember(readerState.activeChapter?.id) { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(false) }
    var showBookmarkDialog by remember { mutableStateOf(false) }
    var showChapterSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var isAutoScrolling by remember(readerState.activeChapter?.id) { mutableStateOf(false) }
    var zoomScale by remember(readerState.activeChapter?.id) { mutableFloatStateOf(1f) }
    var panX by remember(readerState.activeChapter?.id) { mutableFloatStateOf(0f) }
    var autoAdvancedFromChapterId by remember(readerState.manhwa?.id) { mutableStateOf<String?>(null) }

    val isHorizontalMode = prefs.readingMode == ReaderReadingMode.HORIZONTAL_PAGED
    val listState = rememberLazyListState()
    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { readerState.pages.size.coerceAtLeast(1) }
    )
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var scrollReadyForToken by remember { mutableStateOf(-1L) }

    BackHandler {
        when {
            showSettingsSheet -> showSettingsSheet = false
            showChapterSheet -> showChapterSheet = false
            useWebViewMode -> useWebViewMode = false
            else -> {
                if (!exitSaved) {
                    exitSaved = true
                    currentOnExitAndSave(false)
                }
                onBack()
            }
        }
    }

    DisposableEffect(readerState.manhwa?.id) {
        onDispose {
            if (!exitSaved) {
                exitSaved = true
                currentOnExitAndSave(false)
            }
        }
    }

    LaunchedEffect(context) {
        NetworkImageLoader.ensureInstalled(context)
    }

    val bgColor = MaterialTheme.colorScheme.background
    val fgColor = MaterialTheme.colorScheme.onBackground

    val externalLink = readerState.activeChapter?.externalUrl?.takeIf { it.startsWith("http") }
        ?: readerState.manhwa?.sourceUrls?.firstOrNull()?.takeIf { it.startsWith("http") }
        ?: readerState.manhwa?.coverRefererUrl?.takeIf { it.startsWith("http") }
        ?: ""

    val totalPages = readerState.pages.size.coerceAtLeast(1)
    val chapterIdx = readerState.chapters.indexOfFirst { it.id == readerState.activeChapter?.id }
    val prevChapter = if (chapterIdx >= 0 && chapterIdx < readerState.chapters.lastIndex) readerState.chapters[chapterIdx + 1] else null
    val nextChapter = if (chapterIdx > 0) readerState.chapters[chapterIdx - 1] else null

    val latestAutoScrolling by rememberUpdatedState(isAutoScrolling)
    val latestSpeed by rememberUpdatedState(prefs.autoScrollSpeedPxPerSec)
    val latestContinuous by rememberUpdatedState(prefs.continuousReading)
    val latestNextChapter by rememberUpdatedState(nextChapter)

    // Prefetch up to 2 panels of the preloaded next chapter
    LaunchedEffect(readerState.preloadedNextImageUrls, externalLink) {
        if (readerState.preloadedNextImageUrls.isNotEmpty()) {
            val loader = context.imageLoader
            readerState.preloadedNextImageUrls.take(2).forEach { url ->
                val req = NetworkImageLoader.buildImageRequest(
                    context = context,
                    imageUrl = url,
                    sourceOrChapterUrl = externalLink,
                    maxWidthPx = 1280,
                    maxHeightPx = 3200
                )
                loader.enqueue(req)
            }
        }
    }

    val latestPagesNotEmpty by rememberUpdatedState(readerState.pages.isNotEmpty())
    val latestLoading by rememberUpdatedState(readerState.loading)
    val latestSwitchToken by rememberUpdatedState(readerState.chapterSwitchToken)

    // Stop auto-scroll cleanly if user switches to horizontal paged mode
    LaunchedEffect(isHorizontalMode) {
        if (isHorizontalMode && isAutoScrolling) {
            isAutoScrolling = false
        }
    }

    // Deterministically reset to page 1 (0, 0) on chapter switch, or auto-resume on initial open
    LaunchedEffect(readerState.chapterSwitchToken, readerState.activeChapter?.id, readerState.pages.isNotEmpty(), isHorizontalMode) {
        if (readerState.pages.isNotEmpty()) {
            val target = if (readerState.shouldResumeScroll && (readerState.currentPageIndex > 0 || readerState.initialScrollOffset > 0)) {
                readerState.currentPageIndex.coerceIn(0, readerState.pages.lastIndex)
            } else {
                0
            }
            if (isHorizontalMode) {
                pagerState.scrollToPage(target)
            } else {
                val offset = if (readerState.shouldResumeScroll) readerState.initialScrollOffset.coerceAtLeast(0) else 0
                listState.scrollToItem(target, offset)
            }
            scrollReadyForToken = readerState.chapterSwitchToken
        } else {
            scrollReadyForToken = -1L
            if (isHorizontalMode) {
                pagerState.scrollToPage(0)
            } else {
                listState.scrollToItem(0, 0)
            }
        }
    }

    // Auto-hide floating controls while actively scrolling/swiping
    LaunchedEffect(listState, pagerState, isHorizontalMode, prefs.hideControlsOnScroll) {
        val scrollingFlow = if (isHorizontalMode) {
            snapshotFlow { pagerState.isScrollInProgress }
        } else {
            snapshotFlow { listState.isScrollInProgress }
        }
        scrollingFlow.distinctUntilChanged().collect { scrolling ->
            if (scrolling && prefs.hideControlsOnScroll && controlsVisible && !isAutoScrolling) {
                controlsVisible = false
            }
        }
    }

    // Track visible page index (guarded so stale scroll index never leaks into a newly switched chapter)
    LaunchedEffect(listState, pagerState, isHorizontalMode) {
        if (isHorizontalMode) {
            snapshotFlow { pagerState.currentPage }.distinctUntilChanged().collect { page ->
                if (latestPagesNotEmpty && !latestLoading && scrollReadyForToken == latestSwitchToken) {
                    onPageChanged(page, 0)
                }
            }
        } else {
            snapshotFlow {
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }.distinctUntilChanged().collect { (idx, offset) ->
                if (latestPagesNotEmpty && !latestLoading && scrollReadyForToken == latestSwitchToken) {
                    onPageChanged(idx, offset)
                }
            }
        }
    }

    // Auto-scroll loop driven by frame clock (vertical mode only; touching/dragging pauses immediately)
    LaunchedEffect(isAutoScrolling, readerState.activeChapter?.id, useWebViewMode, isHorizontalMode) {
        if (!isAutoScrolling || useWebViewMode || isHorizontalMode) return@LaunchedEffect
        controlsVisible = false
        var lastNanos = 0L
        while (isActive && latestAutoScrolling) {
            val deltaPx = withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    0f
                } else {
                    val dtSec = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.08f)
                    lastNanos = frameNanos
                    latestSpeed.coerceIn(60, 420) * dtSec
                }
            }
            if (!listState.canScrollForward) {
                isAutoScrolling = false
                val targetNext = latestNextChapter
                val activeId = readerState.activeChapter?.id
                if (latestContinuous && targetNext != null && activeId != null && autoAdvancedFromChapterId != activeId) {
                    autoAdvancedFromChapterId = activeId
                    onSwitchChapter(targetNext)
                }
                break
            }
            if (deltaPx > 0f) {
                listState.scrollBy(deltaPx)
            }
        }
    }

    // Manual continuous reading: auto-advance when user settles at bottom of chapter (vertical mode)
    LaunchedEffect(listState, prefs.continuousReading, readerState.activeChapter?.id, nextChapter?.id, useWebViewMode, isHorizontalMode) {
        if (!prefs.continuousReading || isHorizontalMode || nextChapter == null || useWebViewMode || readerState.pages.isEmpty()) {
            return@LaunchedEffect
        }
        snapshotFlow { !listState.canScrollForward && listState.firstVisibleItemIndex >= (readerState.pages.lastIndex - 1).coerceAtLeast(0) }
            .distinctUntilChanged()
            .collect { atEnd ->
                val activeId = readerState.activeChapter?.id
                if (atEnd && activeId != null && autoAdvancedFromChapterId != activeId && !isAutoScrolling) {
                    delay(500L)
                    if (!listState.canScrollForward && autoAdvancedFromChapterId != activeId) {
                        autoAdvancedFromChapterId = activeId
                        onSwitchChapter(nextChapter)
                    }
                }
            }
    }

    val readProgress by remember(readerState.currentPageIndex, totalPages) {
        derivedStateOf {
            if (totalPages <= 1) 1f
            else (readerState.currentPageIndex.toFloat() / (totalPages - 1).toFloat()).coerceIn(0f, 1f)
        }
    }

    if (useWebViewMode && externalLink.isNotBlank()) {
        ReaderWebViewFallback(
            chapterUrl = externalLink,
            chapterTitle = readerState.activeChapter?.title ?: readerState.manhwa?.title.orEmpty(),
            onExitWebView = { useWebViewMode = false },
            onBack = {
                if (!exitSaved) {
                    exitSaved = true
                    currentOnExitAndSave(false)
                }
                onBack()
            }
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("reader_surface")
    ) {
        if (readerState.loading) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Text(
                    text = if (isEn) "Loading chapter..." else "Memuat bab...",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (readerState.pages.isEmpty()) {
            val isExternalRedirect = readerState.activeChapter?.let { ch ->
                ch.sourceName.contains("MangaDex", ignoreCase = true) &&
                    ch.externalUrl.startsWith("http", ignoreCase = true) &&
                    !ch.externalUrl.contains("mangadex.org", ignoreCase = true) &&
                    ch.coinPrice <= 0 &&
                    ch.unlockAtMillis <= System.currentTimeMillis()
            } == true
            val isPaywalled = readerState.accessStatus == ChapterAccessStatus.PAYWALLED ||
                (!isExternalRedirect && readerState.activeChapter?.isLocked == true)
            val coinPrice = readerState.detectedCoinPrice.takeIf { it > 0 }
                ?: readerState.activeChapter?.coinPrice ?: 0
            val unlockAt = readerState.detectedUnlockAtMillis.takeIf { it > 0L }
                ?: readerState.activeChapter?.unlockAtMillis ?: 0L
            val unlockDateText = remember(unlockAt, isEn) {
                if (unlockAt > 0L) {
                    val locale = if (isEn) Locale.ENGLISH else Locale.forLanguageTag("id-ID")
                    SimpleDateFormat("d MMM yyyy HH:mm", locale).format(Date(unlockAt))
                } else ""
            }
            val prevFree = if (chapterIdx >= 0) {
                readerState.chapters.drop(chapterIdx + 1).firstOrNull { !it.isLocked }
            } else null
            val nextFree = if (chapterIdx > 0) {
                readerState.chapters.take(chapterIdx).lastOrNull { !it.isLocked }
            } else null

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 84.dp),
                    contentAlignment = Alignment.Center
                ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = if (isPaywalled) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                        .testTag(if (isPaywalled) "reader_paywall_card" else "reader_empty_card")
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isPaywalled) Icons.Rounded.Lock else Icons.Rounded.BrokenImage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (isPaywalled) {
                                if (isEn) "Paid / restricted chapter" else "Bab berbayar / belum bisa diakses"
                            } else {
                                if (isEn) "Chapter panels could not be loaded" else "Panel gambar bab tidak dapat dimuat"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        if (isPaywalled && (coinPrice > 0 || unlockDateText.isNotBlank())) {
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                val badgeParts = buildList {
                                    if (coinPrice > 0) add(if (isEn) "$coinPrice coins" else "$coinPrice koin")
                                    if (unlockDateText.isNotBlank()) add(if (isEn) "Free $unlockDateText" else "Gratis $unlockDateText")
                                }
                                Text(
                                    text = badgeParts.joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        Text(
                            text = when {
                                isPaywalled && readerState.accessMessage.isNotBlank() ->
                                    if (isEn) {
                                        "${readerState.accessMessage}. If you have access on the source site, open it directly via the site page or browser."
                                    } else {
                                        "${readerState.accessMessage}. Jika kamu memiliki akses di situs sumber, buka langsung lewat halaman situs atau browser."
                                    }
                                isPaywalled ->
                                    if (isEn) {
                                        "This chapter is locked or requires early access on the source site. You can still open it in WebView or switch to a free chapter."
                                    } else {
                                        "Bab ini terkunci atau memerlukan akses awal di situs sumber. Kamu tetap bisa membukanya di halaman situs atau pindah ke bab gratis."
                                    }
                                readerState.accessMessage.isNotBlank() ->
                                    if (isEn) {
                                        "${readerState.accessMessage} You can open it directly via the in-app site page."
                                    } else {
                                        "${readerState.accessMessage} Kamu bisa langsung membukanya lewat halaman situs di dalam aplikasi."
                                    }
                                else ->
                                    if (isEn) {
                                        "This page requires verification on the source site. You can open it directly via the in-app site page."
                                    } else {
                                        "Halaman ini memerlukan verifikasi di situs sumber. Kamu bisa langsung membukanya lewat halaman situs di dalam aplikasi."
                                    }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (externalLink.isNotBlank()) {
                                Button(
                                    onClick = { useWebViewMode = true },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("reader_open_webview_button")
                                ) {
                                    Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(if (isEn) "Open Site Page" else "Buka Halaman Situs")
                                }
                            }
                            if (isPaywalled && (prevFree != null || nextFree != null)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (prevFree != null) {
                                        OutlinedButton(
                                            onClick = { onSwitchChapter(prevFree) },
                                            shape = RoundedCornerShape(50.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("reader_paywall_prev_free_button")
                                        ) {
                                            Text(
                                                text = if (isEn) "Prev Free Chapter" else "Bab Gratis Sebelumnya",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (nextFree != null) {
                                        OutlinedButton(
                                            onClick = { onSwitchChapter(nextFree) },
                                            shape = RoundedCornerShape(50.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("reader_paywall_next_free_button")
                                        ) {
                                            Text(
                                                text = if (isEn) "Next Free Chapter" else "Bab Gratis Berikutnya",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                readerState.activeChapter?.let { active ->
                                    OutlinedButton(
                                        onClick = { onSwitchChapter(active) },
                                        shape = RoundedCornerShape(50.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("reader_retry_chapter_button")
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isEn) "Retry" else "Coba Lagi")
                                    }
                                }
                                if (externalLink.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = { runCatching { uriHandler.openUri(externalLink) } },
                                        shape = RoundedCornerShape(50.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("reader_open_browser_button")
                                    ) {
                                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Browser")
                                    }
                                }
                            }
                        }
                    }
                }
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    IconButton(
                        onClick = {
                            if (!exitSaved) {
                                exitSaved = true
                                currentOnExitAndSave(false)
                            }
                            onBack()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("reader_error_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = if (isEn) "Back" else "Kembali",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        } else {
            val density = LocalDensity.current
            val activeSourceKey = readerState.activeChapter?.sourceName?.ifBlank {
                readerState.manhwa?.sourceNames?.firstOrNull().orEmpty()
            }.orEmpty()
            val activeMangaKey = readerState.manhwa?.id.orEmpty()
            val activeChapterKey = readerState.activeChapter?.id.orEmpty()
            var reloadAllNonce by remember(activeSourceKey, activeMangaKey, activeChapterKey) { mutableIntStateOf(0) }
            val pageReloadNonces = remember(activeSourceKey, activeMangaKey, activeChapterKey) { mutableStateMapOf<Int, Int>() }
            val failedPageReasons = remember(activeSourceKey, activeMangaKey, activeChapterKey) { mutableStateMapOf<Int, String>() }
            val pageTracker = remember(activeSourceKey, activeMangaKey, activeChapterKey) {
                ReaderPageStateTracker(maxConcurrency = 3)
            }
            val prefetchDisposables = remember(activeSourceKey, activeMangaKey, activeChapterKey) {
                mutableMapOf<ReaderPageKey, coil.request.Disposable>()
            }
            DisposableEffect(activeSourceKey, activeMangaKey, activeChapterKey) {
                onDispose {
                    prefetchDisposables.values.forEach { runCatching { it.dispose() } }
                    prefetchDisposables.clear()
                    pageTracker.clearAll()
                }
            }
            val activePageForPrefetch by remember(isHorizontalMode, pagerState, listState) {
                derivedStateOf {
                    if (isHorizontalMode) pagerState.currentPage else listState.firstVisibleItemIndex
                }
            }
            LaunchedEffect(activeSourceKey, activeMangaKey, activeChapterKey, activePageForPrefetch, readerState.pages.size, externalLink) {
                val pages = readerState.pages
                if (pages.isEmpty()) return@LaunchedEffect
                val aheadIndices = ReaderPageStateTracker.selectPrefetchIndices(
                    activePageIndex = activePageForPrefetch,
                    totalPages = pages.size,
                    maxAhead = 2
                )
                val loader = coil.Coil.imageLoader(context)
                for (pIdx in aheadIndices) {
                    val url = pages.getOrNull(pIdx)?.imageUrl ?: continue
                    if (url.isBlank()) continue
                    val pKey = ReaderPageKey(activeSourceKey, activeMangaKey, activeChapterKey, pIdx)
                    val curState = pageTracker.stateFor(pKey)
                    if (curState == ReaderPageLoadState.LOADED || curState == ReaderPageLoadState.LOADING) continue
                    val priority = ReaderPageStateTracker.computePriority(pIdx, activePageForPrefetch)
                    val (reqId, preempted) = pageTracker.beginRequest(pKey, priority)
                    preempted.forEach { victim ->
                        prefetchDisposables.remove(victim)?.dispose()
                    }
                    val req = NetworkImageLoader.buildImageRequest(
                        context = context,
                        imageUrl = url,
                        sourceOrChapterUrl = externalLink,
                        maxWidthPx = 1440,
                        maxHeightPx = 4096
                    ).newBuilder()
                        .listener(
                            onSuccess = { _, _ -> pageTracker.markLoaded(pKey, reqId) },
                            onError = { _, _ ->
                                pageTracker.markFailed(pKey, reqId, if (isEn) "Prefetch failed" else "Prefetch gagal")
                            }
                        )
                        .build()
                    prefetchDisposables[pKey]?.dispose()
                    prefetchDisposables[pKey] = loader.enqueue(req)
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            ) {
                val maxWidthPx = with(density) { maxWidth.toPx() }
                val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                if (isHorizontalMode) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        userScrollEnabled = zoomScale <= 1.02f,
                        key = { idx -> "${activeSourceKey}|${activeMangaKey}|${activeChapterKey}_h_$idx" },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("reader_horizontal_pager")
                            .pointerInput(readerState.activeChapter?.id) {
                                detectTapGestures(
                                    onTap = {
                                        controlsVisible = !controlsVisible
                                    }
                                )
                            }
                            .pointerInput(readerState.activeChapter?.id, maxWidthPx) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressedCount = event.changes.count { it.pressed }
                                        if (pressedCount >= 2) {
                                            val zoomDelta = event.calculateZoom()
                                            val pan = event.calculatePan()
                                            if (zoomDelta != 1f || pan.x != 0f) {
                                                val newScale = (zoomScale * zoomDelta).coerceIn(1f, 3f)
                                                val maxPan = ((maxWidthPx * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                                                zoomScale = newScale
                                                panX = if (newScale <= 1.02f) 0f else (panX + pan.x).coerceIn(-maxPan, maxPan)
                                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                            }
                                        } else if (pressedCount == 1 && zoomScale > 1.02f) {
                                            val pan = event.calculatePan()
                                            if (kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) * 1.15f && pan.x != 0f) {
                                                val maxPan = ((maxWidthPx * (zoomScale - 1f)) / 2f).coerceAtLeast(0f)
                                                panX = (panX + pan.x).coerceIn(-maxPan, maxPan)
                                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = panX
                            }
                    ) { idx ->
                        val page = readerState.pages.getOrNull(idx) ?: return@HorizontalPager
                        val isLastPage = idx == readerState.pages.lastIndex
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val imageUrl = page.imageUrl
                            if (!imageUrl.isNullOrBlank()) {
                                val retryToken = reloadAllNonce + (pageReloadNonces[idx] ?: 0)
                                val pageKey = remember(activeSourceKey, activeMangaKey, activeChapterKey, idx) {
                                    ReaderPageKey(activeSourceKey, activeMangaKey, activeChapterKey, idx)
                                }
                                val pageRequestId = remember(pageKey, imageUrl, retryToken) {
                                    val priority = ReaderPageStateTracker.computePriority(idx, activePageForPrefetch)
                                    val (reqId, preempted) = pageTracker.beginRequest(pageKey, priority)
                                    preempted.forEach { victim -> prefetchDisposables.remove(victim)?.dispose() }
                                    reqId
                                }
                                val request = remember(imageUrl, externalLink, retryToken) {
                                    val baseReq = NetworkImageLoader.buildImageRequest(
                                        context = context,
                                        imageUrl = imageUrl,
                                        sourceOrChapterUrl = externalLink,
                                        maxWidthPx = 1440,
                                        maxHeightPx = 4096
                                    )
                                    if (retryToken > 0) {
                                        baseReq.newBuilder()
                                            .memoryCachePolicy(CachePolicy.WRITE_ONLY)
                                            .diskCachePolicy(CachePolicy.WRITE_ONLY)
                                            .build()
                                    } else {
                                        baseReq
                                    }
                                }
                                val flaggedTiny = failedPageReasons[idx]?.let {
                                    it.contains("kosong", true) || it.contains("blank", true) || it.contains("empty", true)
                                } == true
                                if (flaggedTiny) {
                                    ReaderPageErrorCard(
                                        pageNumber = idx + 1,
                                        reason = failedPageReasons[idx].orEmpty(),
                                        externalLink = externalLink,
                                        testTagSuffix = "h_$idx",
                                        isEn = isEn,
                                        onRetry = {
                                            failedPageReasons.remove(idx)
                                            pageReloadNonces[idx] = (pageReloadNonces[idx] ?: 0) + 1
                                        },
                                        onOpenWebView = { useWebViewMode = true }
                                    )
                                } else {
                                    SubcomposeAsyncImage(
                                        model = request,
                                        contentDescription = if (isEn) "Page ${idx + 1}" else "Halaman ${idx + 1}",
                                        contentScale = ContentScale.FillWidth,
                                        onLoading = { failedPageReasons.remove(idx) },
                                        onSuccess = { state ->
                                            val drawable = state.result.drawable
                                            val w = drawable.intrinsicWidth
                                            val h = drawable.intrinsicHeight
                                            val isSpacer = (w <= 0 || h <= 0) ||
                                                (w in 1..20 || h in 1..20) ||
                                                (w.toFloat() / h.toFloat() > 25f)
                                            if (isSpacer) {
                                                val msg = if (isEn) {
                                                    "Server returned a blank/spacer image (${w}×${h}px)."
                                                } else {
                                                    "Server mengirim gambar kosong/spacer (${w}×${h}px)."
                                                }
                                                if (pageTracker.markFailed(pageKey, pageRequestId, msg)) {
                                                    failedPageReasons[idx] = msg
                                                }
                                            } else {
                                                if (pageTracker.markLoaded(pageKey, pageRequestId)) {
                                                    failedPageReasons.remove(idx)
                                                }
                                                if (!proofReportedForChapterId) {
                                                    val mId = readerState.manhwa?.id
                                                    val ch = readerState.activeChapter
                                                    if (mId != null && ch != null) {
                                                        proofReportedForChapterId = true
                                                        currentOnReportProof(mId, ch, 1, readerState.pages.size, false)
                                                    }
                                                }
                                            }
                                        },
                                        onError = { errorState ->
                                            val msg = formatReaderImageError(
                                                throwable = errorState.result.throwable,
                                                imageUrl = imageUrl,
                                                isEn = isEn
                                            )
                                            if (pageTracker.markFailed(pageKey, pageRequestId, msg)) {
                                                failedPageReasons[idx] = msg
                                            }
                                        },
                                        loading = {
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .widthIn(max = 760.dp)
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                                    .height(320.dp)
                                            ) {
                                                Column(
                                                    modifier = Modifier.fillMaxSize(),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center
                                                ) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(30.dp),
                                                        color = MaterialTheme.colorScheme.primary,
                                                        strokeWidth = 2.5.dp
                                                    )
                                                    Spacer(modifier = Modifier.height(10.dp))
                                                    Text(
                                                        text = if (isEn) "Loading page ${idx + 1}..." else "Memuat halaman ${idx + 1}...",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        },
                                        error = { errorState ->
                                            ReaderPageErrorCard(
                                                pageNumber = idx + 1,
                                                reason = formatReaderImageError(errorState.result.throwable, imageUrl, isEn = isEn),
                                                externalLink = externalLink,
                                                testTagSuffix = "h_$idx",
                                                isEn = isEn,
                                                onRetry = {
                                                    failedPageReasons.remove(idx)
                                                    pageReloadNonces[idx] = (pageReloadNonces[idx] ?: 0) + 1
                                                },
                                                onOpenWebView = { useWebViewMode = true }
                                            )
                                        },
                                        success = {
                                            SubcomposeAsyncImageContent(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .widthIn(max = 760.dp)
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = 760.dp)
                                    )
                                }
                            } else if (!page.textParagraph.isNullOrBlank()) {
                                LaunchedEffect(readerState.activeChapter?.id, idx) {
                                    if (!proofReportedForChapterId) {
                                        val mId = readerState.manhwa?.id
                                        val ch = readerState.activeChapter
                                        if (mId != null && ch != null) {
                                            proofReportedForChapterId = true
                                            currentOnReportProof(mId, ch, 1, readerState.pages.size, false)
                                        }
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = 680.dp)
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (isEn) "Page ${idx + 1}" else "Halaman ${idx + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = fgColor.copy(alpha = 0.5f)
                                    )
                                    Text(
                                        text = page.textParagraph,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = prefs.readerFontSizeSp.sp,
                                            lineHeight = (prefs.readerFontSizeSp * 1.55f).sp
                                        ),
                                        color = fgColor
                                    )
                                }
                            }
                            if (isLastPage) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        if (nextChapter != null) {
                                            onSwitchChapter(nextChapter)
                                        } else {
                                            onExitAndSave(true)
                                            onBack()
                                        }
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .padding(horizontal = 24.dp, vertical = 16.dp)
                                        .heightIn(min = 52.dp)
                                        .testTag("reader_finish_chapter_button")
                                ) {
                                    Text(
                                        text = if (nextChapter != null) {
                                            if (isEn) "Continue to ${nextChapter.title}" else "Lanjut ke ${nextChapter.title}"
                                        } else {
                                            if (isEn) "Finish & Save Progress" else "Selesai & Simpan Progres"
                                        }
                                    )
                                }
                                Spacer(modifier = Modifier.height(navBottom + 60.dp))
                            }
                        }
                    }
                } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(readerState.activeChapter?.id) {
                            // Single-tap only (no onDoubleTap) so controls toggle instantly with 0ms double-tap timeout wait.
                            detectTapGestures(
                                onTap = {
                                    if (latestAutoScrolling) {
                                        isAutoScrolling = false
                                    } else {
                                        controlsVisible = !controlsVisible
                                    }
                                }
                            )
                        }
                        .pointerInput(readerState.activeChapter?.id, maxWidthPx) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                if (latestAutoScrolling) {
                                    isAutoScrolling = false
                                }
                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        val zoomDelta = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        if (zoomDelta != 1f || pan.x != 0f) {
                                            val newScale = (zoomScale * zoomDelta).coerceIn(1f, 3f)
                                            val maxPan = ((maxWidthPx * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                                            zoomScale = newScale
                                            panX = if (newScale <= 1.02f) 0f else (panX + pan.x).coerceIn(-maxPan, maxPan)
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } else if (pressedCount == 1 && zoomScale > 1.02f) {
                                        val pan = event.calculatePan()
                                        if (kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) * 1.15f && pan.x != 0f) {
                                            val maxPan = ((maxWidthPx * (zoomScale - 1f)) / 2f).coerceAtLeast(0f)
                                            panX = (panX + pan.x).coerceIn(-maxPan, maxPan)
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = panX
                        },
                    contentPadding = PaddingValues(
                        top = 0.dp,
                        bottom = navBottom + 148.dp
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (readerState.pages.size in 1..2) {
                        item(key = "low_pages_warning") {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                tonalElevation = 2.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 560.dp)
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = statusTop + 68.dp,
                                        bottom = 10.dp
                                    )
                                    .testTag("reader_low_pages_banner")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = if (isEn) {
                                            "Only ${readerState.pages.size} panels detected. If chapter content is incomplete, try opening the site page inside the app."
                                        } else {
                                            "Hanya ${readerState.pages.size} panel terdeteksi. Jika isi bab belum lengkap, coba buka halaman situs di dalam aplikasi."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (externalLink.isNotBlank()) {
                                            Button(
                                                onClick = { useWebViewMode = true },
                                                shape = RoundedCornerShape(50.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("reader_low_pages_webview_button")
                                            ) {
                                                Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(if (isEn) "Open Site" else "Buka Situs")
                                            }
                                        }
                                        readerState.activeChapter?.let { active ->
                                            OutlinedButton(
                                                onClick = { onSwitchChapter(active) },
                                                shape = RoundedCornerShape(50.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("reader_low_pages_retry_button")
                                            ) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(if (isEn) "Retry" else "Coba Lagi")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (failedPageReasons.isNotEmpty() && readerState.pages.size > 2) {
                        item(key = "reader_image_error_banner") {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                tonalElevation = 2.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 560.dp)
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = statusTop + 68.dp,
                                        bottom = 10.dp
                                    )
                                    .testTag("reader_image_error_banner")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = if (isEn) {
                                            "${failedPageReasons.size} of ${readerState.pages.size} panels failed to load. Try reloading or opening the site page."
                                        } else {
                                            "${failedPageReasons.size} dari ${readerState.pages.size} panel gagal dimuat. Coba muat ulang atau buka halaman situs."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Button(
                                            onClick = {
                                                failedPageReasons.clear()
                                                reloadAllNonce++
                                            },
                                            shape = RoundedCornerShape(50.dp),
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("reader_reload_all_images_button")
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (isEn) "Reload" else "Muat Ulang")
                                        }
                                        if (externalLink.isNotBlank()) {
                                            OutlinedButton(
                                                onClick = { useWebViewMode = true },
                                                shape = RoundedCornerShape(50.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("reader_error_banner_webview_button")
                                            ) {
                                                Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(if (isEn) "Open Site" else "Buka Situs")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(readerState.pages, key = { idx, _ -> "${activeSourceKey}|${activeMangaKey}|${activeChapterKey}_$idx" }) { idx, page ->
                        val imageUrl = page.imageUrl
                        if (!imageUrl.isNullOrBlank()) {
                            val retryToken = reloadAllNonce + (pageReloadNonces[idx] ?: 0)
                            val pageKey = remember(activeSourceKey, activeMangaKey, activeChapterKey, idx) {
                                ReaderPageKey(activeSourceKey, activeMangaKey, activeChapterKey, idx)
                            }
                            val pageRequestId = remember(pageKey, imageUrl, retryToken) {
                                val priority = ReaderPageStateTracker.computePriority(idx, activePageForPrefetch)
                                val (reqId, preempted) = pageTracker.beginRequest(pageKey, priority)
                                preempted.forEach { victim -> prefetchDisposables.remove(victim)?.dispose() }
                                reqId
                            }
                            val request = remember(imageUrl, externalLink, retryToken) {
                                val baseReq = NetworkImageLoader.buildImageRequest(
                                    context = context,
                                    imageUrl = imageUrl,
                                    sourceOrChapterUrl = externalLink,
                                    maxWidthPx = 1440,
                                    maxHeightPx = 4096
                                )
                                if (retryToken > 0) {
                                    baseReq.newBuilder()
                                        .memoryCachePolicy(CachePolicy.WRITE_ONLY)
                                        .diskCachePolicy(CachePolicy.WRITE_ONLY)
                                        .build()
                                } else {
                                    baseReq
                                }
                            }
                            val flaggedTiny = failedPageReasons[idx]?.let {
                                it.contains("kosong", true) || it.contains("blank", true) || it.contains("empty", true)
                            } == true
                            if (flaggedTiny) {
                                ReaderPageErrorCard(
                                    pageNumber = idx + 1,
                                    reason = failedPageReasons[idx].orEmpty(),
                                    externalLink = externalLink,
                                    testTagSuffix = "$idx",
                                    isEn = isEn,
                                    onRetry = {
                                        failedPageReasons.remove(idx)
                                        pageReloadNonces[idx] = (pageReloadNonces[idx] ?: 0) + 1
                                    },
                                    onOpenWebView = { useWebViewMode = true }
                                )
                            } else {
                                SubcomposeAsyncImage(
                                    model = request,
                                    contentDescription = if (isEn) "Page ${idx + 1}" else "Halaman ${idx + 1}",
                                    contentScale = ContentScale.FillWidth,
                                    onLoading = {
                                        failedPageReasons.remove(idx)
                                    },
                                    onSuccess = { state ->
                                        val drawable = state.result.drawable
                                        val w = drawable.intrinsicWidth
                                        val h = drawable.intrinsicHeight
                                        val isSpacer = (w <= 0 || h <= 0) ||
                                            (w in 1..20 || h in 1..20) ||
                                            (w.toFloat() / h.toFloat() > 25f)
                                        if (isSpacer) {
                                            val msg = if (isEn) {
                                                "Server returned a blank/spacer image (${w}×${h}px)."
                                            } else {
                                                "Server mengirim gambar kosong/spacer (${w}×${h}px)."
                                            }
                                            if (pageTracker.markFailed(pageKey, pageRequestId, msg)) {
                                                failedPageReasons[idx] = msg
                                            }
                                        } else {
                                            if (pageTracker.markLoaded(pageKey, pageRequestId)) {
                                                failedPageReasons.remove(idx)
                                            }
                                            if (!proofReportedForChapterId) {
                                                val mId = readerState.manhwa?.id
                                                val ch = readerState.activeChapter
                                                if (mId != null && ch != null) {
                                                    proofReportedForChapterId = true
                                                    currentOnReportProof(mId, ch, 1, readerState.pages.size, false)
                                                }
                                            }
                                        }
                                    },
                                    onError = { errorState ->
                                        val msg = formatReaderImageError(
                                            throwable = errorState.result.throwable,
                                            imageUrl = imageUrl,
                                            isEn = isEn
                                        )
                                        if (pageTracker.markFailed(pageKey, pageRequestId, msg)) {
                                            failedPageReasons[idx] = msg
                                        }
                                    },
                                    loading = {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .widthIn(max = 760.dp)
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                                .height(320.dp)
                                                .testTag("reader_page_loading_$idx")
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxSize(),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(30.dp),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    strokeWidth = 2.5.dp
                                                )
                                                Spacer(modifier = Modifier.height(10.dp))
                                                Text(
                                                    text = if (isEn) "Loading page ${idx + 1}..." else "Memuat halaman ${idx + 1}...",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    },
                                    error = { errorState ->
                                        val reason = formatReaderImageError(
                                            throwable = errorState.result.throwable,
                                            imageUrl = imageUrl,
                                            isEn = isEn
                                        )
                                        ReaderPageErrorCard(
                                            pageNumber = idx + 1,
                                            reason = reason,
                                            externalLink = externalLink,
                                            testTagSuffix = "$idx",
                                            isEn = isEn,
                                            onRetry = {
                                                failedPageReasons.remove(idx)
                                                pageReloadNonces[idx] = (pageReloadNonces[idx] ?: 0) + 1
                                            },
                                            onOpenWebView = { useWebViewMode = true }
                                        )
                                    },
                                    success = {
                                        SubcomposeAsyncImageContent(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .widthIn(max = 760.dp)
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 760.dp)
                                )
                            }
                        } else if (!page.textParagraph.isNullOrBlank()) {
                            LaunchedEffect(readerState.activeChapter?.id, idx) {
                                if (!proofReportedForChapterId) {
                                    val mId = readerState.manhwa?.id
                                    val ch = readerState.activeChapter
                                    if (mId != null && ch != null) {
                                        proofReportedForChapterId = true
                                        currentOnReportProof(mId, ch, 1, readerState.pages.size, false)
                                    }
                                }
                            }
                            Surface(
                                color = Color.Transparent,
                                modifier = Modifier
                                    .widthIn(max = 680.dp)
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 14.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = if (isEn) "Page ${idx + 1}" else "Halaman ${idx + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = fgColor.copy(alpha = 0.5f)
                                    )
                                    Text(
                                        text = page.textParagraph,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = 17.sp,
                                            lineHeight = 26.sp
                                        ),
                                        color = fgColor
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(24.dp))
                        Button(
                            onClick = {
                                if (nextChapter != null) {
                                    onSwitchChapter(nextChapter)
                                } else {
                                    onExitAndSave(true)
                                    onBack()
                                }
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .height(52.dp)
                                .testTag("reader_finish_chapter_button")
                        ) {
                            if (nextChapter != null && readerState.nextChapterPreloaded) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = if (nextChapter != null) {
                                    if (readerState.nextChapterPreloaded) {
                                        if (isEn) "Continue to ${nextChapter.title} (Ready)" else "Lanjut ke ${nextChapter.title} (Siap)"
                                    } else {
                                        if (isEn) "Continue to ${nextChapter.title}" else "Lanjut ke ${nextChapter.title}"
                                    }
                                } else {
                                    if (isEn) "Finish & Save Progress" else "Selesai & Simpan Progres"
                                }
                            )
                        }
                    }
                }
                }
            }
        }

        // Configurable 5-position Progress Line overlay
        ReaderProgressIndicatorOverlay(
            position = prefs.progressLinePosition,
            progress = readProgress
        )

        val reduceMotion = LocalReduceMotion.current
        val readerHaptics = rememberIosHaptic()
        val pillEnter = if (reduceMotion) {
            fadeIn(tween(MotionTokens.REDUCED_MS))
        } else {
            fadeIn(MotionTokens.iosSpring())
        }
        val pillExit = if (reduceMotion) {
            fadeOut(tween(MotionTokens.REDUCED_MS))
        } else {
            fadeOut(tween(MotionTokens.INSTANT_MS))
        }

        // Floating auto-scroll active pill (tap to pause)
        AnimatedVisibility(
            visible = isAutoScrolling && !controlsVisible,
            enter = pillEnter,
            exit = pillExit,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 14.dp)
        ) {
            val autoScrollPillInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .pressScale(autoScrollPillInteraction, pressedScale = 0.94f)
                    .clip(RoundedCornerShape(50.dp))
                    .clickable(
                        interactionSource = autoScrollPillInteraction,
                        indication = androidx.compose.foundation.LocalIndication.current
                    ) {
                        readerHaptics.tick()
                        isAutoScrolling = false
                    }
                    .testTag("reader_autoscroll_active_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = if (isEn) "Pause auto-scroll" else "Jeda auto-scroll",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (isEn) {
                            "Auto-scroll ${prefs.autoScrollSpeedPxPerSec} px/s · Tap to pause"
                        } else {
                            "Auto-scroll ${prefs.autoScrollSpeedPxPerSec} px/s · Ketuk jeda"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Floating zoom indicator/reset pill while zoomed in
        AnimatedVisibility(
            visible = zoomScale > 1.05f && !controlsVisible && !isAutoScrolling,
            enter = pillEnter,
            exit = pillExit,
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(14.dp)
        ) {
            val zoomPillInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .pressScale(zoomPillInteraction, pressedScale = 0.94f)
                    .clip(RoundedCornerShape(50.dp))
                    .clickable(
                        interactionSource = zoomPillInteraction,
                        indication = androidx.compose.foundation.LocalIndication.current
                    ) {
                        readerHaptics.tick()
                        zoomScale = 1f
                        panX = 0f
                    }
                    .testTag("reader_zoom_reset_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Rounded.ZoomOutMap,
                        contentDescription = "Reset zoom",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = String.format("%.1f× · Reset", zoomScale),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Subtle always-discoverable top-right pill when floating controls are hidden
        AnimatedVisibility(
            visible = !controlsVisible,
            enter = pillEnter,
            exit = pillExit,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(14.dp)
        ) {
            val showControlsInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .pressScale(showControlsInteraction, pressedScale = 0.94f)
                    .clip(RoundedCornerShape(50.dp))
                    .clickable(
                        interactionSource = showControlsInteraction,
                        indication = androidx.compose.foundation.LocalIndication.current
                    ) {
                        readerHaptics.tick()
                        isAutoScrolling = false
                        controlsVisible = true
                    }
                    .testTag("reader_show_controls_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${readerState.currentPageIndex + 1}/$totalPages",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        Icons.Rounded.MoreHoriz,
                        contentDescription = if (isEn) "Show reader controls" else "Tampilkan kontrol baca",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Floating Top Capsule
        val readerBackInteraction = remember { MutableInteractionSource() }
        val readerBookmarkInteraction = remember { MutableInteractionSource() }
        AnimatedVisibility(
            visible = controlsVisible,
            enter = MotionTokens.readerOverlayEnterTop(reduceMotion),
            exit = MotionTokens.readerOverlayExitTop(reduceMotion),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shadowElevation = 10.dp,
                tonalElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = {
                            readerHaptics.tick()
                            if (!exitSaved) {
                                exitSaved = true
                                currentOnExitAndSave(false)
                            }
                            onBack()
                        },
                        interactionSource = readerBackInteraction,
                        modifier = Modifier
                            .pressScale(readerBackInteraction, pressedScale = 0.9f)
                            .testTag("reader_back_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = if (isEn) "Back" else "Kembali"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = readerState.manhwa?.title.orEmpty(),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = readerState.activeChapter?.title.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = formatDurationIndonesian(readerState.elapsedSessionSeconds, isEn = isEn),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            readerHaptics.confirm()
                            showBookmarkDialog = true
                        },
                        interactionSource = readerBookmarkInteraction,
                        modifier = Modifier
                            .pressScale(readerBookmarkInteraction, pressedScale = 0.9f)
                            .testTag("reader_bookmark_page_button")
                    ) {
                        Icon(
                            Icons.Rounded.BookmarkAdd,
                            contentDescription = if (isEn) "Bookmark this page" else "Bookmark halaman ini",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Redesigned Horizontal Floating Bottom Capsule (no theme/font controls)
        AnimatedVisibility(
            visible = controlsVisible,
            enter = MotionTokens.readerOverlayEnterBottom(reduceMotion),
            exit = MotionTokens.readerOverlayExitBottom(reduceMotion),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shadowElevation = 12.dp,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Page Slider
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${if (isEn) "Pg" else "Hal"} ${readerState.currentPageIndex + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            modifier = Modifier.widthIn(min = 50.dp)
                        )
                        IosSlider(
                            value = readerState.currentPageIndex.toFloat(),
                            onValueChange = { target ->
                                val idx = target.toInt().coerceIn(0, (totalPages - 1).coerceAtLeast(0))
                                onPageChanged(idx, 0)
                                scope.launch {
                                    if (isHorizontalMode) pagerState.scrollToPage(idx)
                                    else listState.scrollToItem(idx)
                                }
                            },
                            valueRange = 0f..(totalPages - 1).coerceAtLeast(1).toFloat(),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$totalPages",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    // Theme-matched >=48dp actions: Prev, Next, Chapter List, Auto-scroll, Settings
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val prevChInteraction = remember { MutableInteractionSource() }
                        val nextChInteraction = remember { MutableInteractionSource() }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    if (prevChapter != null) {
                                        readerHaptics.tick()
                                        onSwitchChapter(prevChapter)
                                    }
                                },
                                enabled = prevChapter != null,
                                interactionSource = prevChInteraction,
                                modifier = Modifier
                                    .size(48.dp)
                                    .pressScale(prevChInteraction, pressedScale = 0.9f)
                                    .clip(CircleShape)
                                    .background(
                                        if (prevChapter != null) MaterialTheme.colorScheme.surfaceVariant
                                        else Color.Transparent
                                    )
                                    .testTag("reader_prev_chapter_button")
                            ) {
                                Icon(
                                    Icons.Rounded.ChevronLeft,
                                    contentDescription = if (isEn) "Previous chapter" else "Bab sebelumnya",
                                    tint = if (prevChapter != null) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                                    }
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (nextChapter != null) {
                                        readerHaptics.tick()
                                        onSwitchChapter(nextChapter)
                                    }
                                },
                                enabled = nextChapter != null,
                                interactionSource = nextChInteraction,
                                modifier = Modifier
                                    .size(48.dp)
                                    .pressScale(nextChInteraction, pressedScale = 0.9f)
                                    .clip(CircleShape)
                                    .background(
                                        if (nextChapter != null) MaterialTheme.colorScheme.surfaceVariant
                                        else Color.Transparent
                                    )
                                    .testTag("reader_next_chapter_button")
                            ) {
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = if (isEn) "Next chapter" else "Bab berikutnya",
                                    tint = if (nextChapter != null) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                                    }
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            IconButton(
                                onClick = { showChapterSheet = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .testTag("reader_chapters_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.FormatListBulleted,
                                    contentDescription = if (isEn) "Chapter list" else "Daftar bab",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            IconButton(
                                onClick = { if (!isHorizontalMode) isAutoScrolling = !isAutoScrolling },
                                enabled = !isHorizontalMode,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isHorizontalMode -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            isAutoScrolling -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    )
                                    .testTag("reader_autoscroll_button")
                            ) {
                                Icon(
                                    imageVector = if (isAutoScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isHorizontalMode) {
                                        if (isEn) "Auto-scroll is only available in vertical mode" else "Auto-scroll hanya tersedia di mode vertikal"
                                    } else if (isAutoScrolling) {
                                        if (isEn) "Pause auto-scroll" else "Jeda auto-scroll"
                                    } else {
                                        if (isEn) "Start auto-scroll" else "Mulai auto-scroll"
                                    },
                                    tint = when {
                                        isHorizontalMode -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                                        isAutoScrolling -> MaterialTheme.colorScheme.onPrimary
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }

                            IconButton(
                                onClick = { showSettingsSheet = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .testTag("reader_settings_button")
                            ) {
                                Icon(
                                    Icons.Rounded.Tune,
                                    contentDescription = if (isEn) "Reading settings" else "Pengaturan baca",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showChapterSheet) {
        ReaderChapterPickerSheet(
            chapters = readerState.chapters,
            activeChapterId = readerState.activeChapter?.id,
            onSelectChapter = { ch ->
                showChapterSheet = false
                if (ch.id != readerState.activeChapter?.id) {
                    scrollReadyForToken = -1L
                    scope.launch {
                        if (isHorizontalMode) pagerState.scrollToPage(0)
                        else listState.scrollToItem(0, 0)
                    }
                    onSwitchChapter(ch)
                }
            },
            onDismiss = { showChapterSheet = false }
        )
    }

    if (showSettingsSheet) {
        ReaderSettingsSheet(
            prefs = prefs,
            isAutoScrolling = isAutoScrolling,
            hasExternalUrl = externalLink.isNotBlank(),
            useWebViewMode = useWebViewMode,
            onToggleContinuousReading = onContinuousReadingChange,
            onToggleAutoScroll = { isAutoScrolling = !isAutoScrolling },
            onAutoScrollSpeedChange = onAutoScrollSpeedChange,
            onProgressLineChange = onProgressLineChange,
            onReadingModeChange = onReadingModeChange,
            onToggleWebViewMode = { useWebViewMode = !useWebViewMode },
            onReset = onResetReaderSettings,
            onDismiss = { showSettingsSheet = false }
        )
    }

    if (showBookmarkDialog) {
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBookmarkDialog = false },
            title = {
                Text(
                    if (isEn) "Bookmark Page ${readerState.currentPageIndex + 1}"
                    else "Tandai Halaman ${readerState.currentPageIndex + 1}"
                )
            },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(if (isEn) "Short note (optional)" else "Catatan singkat (opsional)") },
                    placeholder = { Text(if (isEn) "Favorite dialogue / climax scene" else "Dialog favorit / adegan klimaks") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onBookmarkPage(note)
                        showBookmarkDialog = false
                    }
                ) { Text(if (isEn) "Save" else "Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showBookmarkDialog = false }) { Text(if (isEn) "Cancel" else "Batal") }
            }
        )
    }
}

@Composable
private fun ReaderPageErrorCard(
    pageNumber: Int,
    reason: String,
    externalLink: String,
    testTagSuffix: String,
    isEn: Boolean = false,
    onRetry: () -> Unit,
    onOpenWebView: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("reader_page_error_card_$testTagSuffix")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.BrokenImage,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(30.dp)
            )
            Text(
                text = if (isEn) "Page $pageNumber failed to load" else "Halaman $pageNumber gagal dimuat",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onRetry,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("reader_page_retry_$testTagSuffix")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEn) "Reload" else "Muat Ulang")
                }
                if (externalLink.isNotBlank()) {
                    Button(
                        onClick = onOpenWebView,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reader_page_webview_$testTagSuffix")
                    ) {
                        Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isEn) "Open Site" else "Buka Situs")
                    }
                }
            }
        }
    }
}

private fun formatReaderImageError(
    throwable: Throwable?,
    imageUrl: String,
    isEn: Boolean = false
): String {
    return when (throwable) {
        is HttpException -> when (throwable.response.code) {
            403 -> if (isEn) "Image access temporarily restricted" else "Akses gambar dibatasi sementara"
            404 -> if (isEn) "Image not found" else "Gambar tidak ditemukan"
            429 -> if (isEn) "Source is busy, try again shortly" else "Sumber sedang sibuk, coba lagi sebentar"
            503 -> if (isEn) "Source site is temporarily busy" else "Situs sumber sedang sibuk"
            else -> if (isEn) "Failed to load image" else "Gagal memuat gambar"
        }
        is SocketTimeoutException -> if (isEn) "Image load timed out" else "Waktu muat gambar habis"
        is UnknownHostException -> if (isEn) "Image host unreachable" else "Situs gambar tidak dapat dijangkau"
        is SSLException -> if (isEn) "Secure connection failed while loading image" else "Koneksi aman gagal saat memuat gambar"
        else -> if (isEn) "Failed to load image" else "Gagal memuat gambar"
    }
}
