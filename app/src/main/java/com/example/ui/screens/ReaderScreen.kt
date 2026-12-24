package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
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
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.example.data.model.ChapterSummary
import com.example.data.model.ReaderPreferences
import com.example.data.model.ReaderSurfaceMode
import com.example.ui.components.formatDurationIndonesian
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.DarkTextPrimary
import com.example.ui.theme.LightSurfaceCream
import com.example.ui.theme.LightTextPrimary
import com.example.ui.theme.SepiaBackground
import com.example.ui.theme.SepiaText
import com.example.viewmodel.ReaderSessionState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Clean, distraction-free reader with floating anti-misclick controls:
 * - Auto-hides floating capsules during active scrolling so buttons are never accidentally tapped.
 * - Subtle unobtrusive pill remains accessible so users always know where controls live.
 * - Auto-resumes directly to the last saved page & scroll offset.
 * - Live font size adjustment, surface tones (Cream/Sepia/Dark), page bookmarking, & session timer.
 */
@Composable
fun ReaderScreen(
    readerState: ReaderSessionState,
    prefs: ReaderPreferences,
    appIsDark: Boolean,
    onBack: () -> Unit,
    onPageChanged: (Int, Int) -> Unit,
    onFontSizeDelta: (Float) -> Unit,
    onCycleSurface: () -> Unit,
    onSwitchChapter: (ChapterSummary) -> Unit,
    onBookmarkPage: (String) -> Unit,
    onExitAndSave: (Boolean) -> Unit
) {
    val currentOnExitAndSave by androidx.compose.runtime.rememberUpdatedState(onExitAndSave)
    var exitSaved by remember(readerState.manhwa?.id) { mutableStateOf(false) }

    BackHandler {
        if (!exitSaved) {
            exitSaved = true
            currentOnExitAndSave(false)
        }
        onBack()
    }

    DisposableEffect(readerState.manhwa?.id) {
        onDispose {
            if (!exitSaved) {
                exitSaved = true
                currentOnExitAndSave(false)
            }
        }
    }

    var controlsVisible by remember { mutableStateOf(false) }
    var showBookmarkDialog by remember { mutableStateOf(false) }
    var zoomScale by remember(readerState.activeChapter?.id) { mutableFloatStateOf(1f) }
    var panX by remember(readerState.activeChapter?.id) { mutableFloatStateOf(0f) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val (bgColor, fgColor) = when (prefs.readerSurfaceMode) {
        ReaderSurfaceMode.WARM_CREAM -> LightSurfaceCream to LightTextPrimary
        ReaderSurfaceMode.SEPIA -> SepiaBackground to SepiaText
        ReaderSurfaceMode.DARK -> DarkBackground to DarkTextPrimary
        ReaderSurfaceMode.FOLLOW_APP -> if (appIsDark) DarkBackground to DarkTextPrimary else LightSurfaceCream to LightTextPrimary
    }

    // Prefetch first few panels of the preloaded next chapter into Coil's cache
    LaunchedEffect(readerState.preloadedNextImageUrls) {
        if (readerState.preloadedNextImageUrls.isNotEmpty()) {
            val loader = context.imageLoader
            readerState.preloadedNextImageUrls.forEach { url ->
                val req = ImageRequest.Builder(context)
                    .data(url)
                    .build()
                loader.enqueue(req)
            }
        }
    }

    // Auto-resume straight to the last read page/offset once pages load
    LaunchedEffect(readerState.activeChapter?.id, readerState.pages.size) {
        if (readerState.pages.isNotEmpty() && readerState.currentPageIndex > 0) {
            val target = readerState.currentPageIndex.coerceIn(0, readerState.pages.lastIndex)
            listState.scrollToItem(target, readerState.initialScrollOffset.coerceAtLeast(0))
        }
    }

    // Track visible page index & auto-hide floating controls while scrolling
    LaunchedEffect(listState, prefs.hideControlsOnScroll) {
        snapshotFlow { listState.isScrollInProgress }.distinctUntilChanged().collect { scrolling ->
            if (scrolling && prefs.hideControlsOnScroll && controlsVisible) {
                controlsVisible = false
            }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().collect { (idx, offset) ->
            if (readerState.pages.isNotEmpty()) {
                onPageChanged(idx, offset)
            }
        }
    }

    val totalPages = readerState.pages.size.coerceAtLeast(1)
    val chapterIdx = readerState.chapters.indexOfFirst { it.id == readerState.activeChapter?.id }
    val prevChapter = if (chapterIdx >= 0 && chapterIdx < readerState.chapters.lastIndex) readerState.chapters[chapterIdx + 1] else null
    val nextChapter = if (chapterIdx > 0) readerState.chapters[chapterIdx - 1] else null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("reader_surface")
    ) {
        val uriHandler = LocalUriHandler.current
        val externalLink = readerState.activeChapter?.externalUrl?.takeIf { it.startsWith("http") }
            ?: readerState.manhwa?.sourceUrls?.firstOrNull()?.takeIf { it.startsWith("http") }
            ?: ""
        if (readerState.loading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        } else if (readerState.pages.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 420.dp)
                    .padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "Panel gambar bab tidak dapat dimuat",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Situs sumber kemungkinan melindungi halaman gambar dengan JavaScript/Cloudflare. Kamu tetap bisa membuka bab asli langsung di browser agar tampil sebagai manhwa penuh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (externalLink.isNotBlank()) {
                            Button(
                                onClick = { runCatching { uriHandler.openUri(externalLink) } },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("reader_open_browser_button")
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buka di Browser")
                            }
                        }
                        readerState.activeChapter?.let { active ->
                            OutlinedButton(
                                onClick = { onSwitchChapter(active) },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("reader_retry_chapter_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Coba Lagi")
                            }
                        }
                    }
                }
            }
        } else {
            val density = LocalDensity.current
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            ) {
                val maxWidthPx = with(density) { maxWidth.toPx() }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(readerState.activeChapter?.id) {
                            detectTapGestures(
                                onTap = {
                                    if (!listState.isScrollInProgress) {
                                        controlsVisible = !controlsVisible
                                    }
                                },
                                onDoubleTap = {
                                    if (zoomScale > 1.05f) {
                                        zoomScale = 1f
                                        panX = 0f
                                    } else {
                                        zoomScale = 2f
                                        panX = 0f
                                    }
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
                        },
                    contentPadding = PaddingValues(top = 72.dp, bottom = 120.dp),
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
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("reader_low_pages_banner")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Hanya ${readerState.pages.size} gambar terdeteksi. Situs sumber mungkin memuat panel lewat JavaScript atau butuh verifikasi browser.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (externalLink.isNotBlank()) {
                                            Button(
                                                onClick = { runCatching { uriHandler.openUri(externalLink) } },
                                                shape = RoundedCornerShape(50.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("reader_low_pages_browser_button")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.OpenInBrowser,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Buka di Browser")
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
                                                Icon(
                                                    Icons.Rounded.Refresh,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Coba Lagi")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(readerState.pages, key = { idx, _ -> "${readerState.activeChapter?.id}_$idx" }) { idx, page ->
                        if (!page.imageUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = page.imageUrl,
                                contentDescription = "Halaman ${idx + 1}",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 760.dp)
                                    .heightIn(min = 240.dp)
                            )
                        } else if (!page.textParagraph.isNullOrBlank()) {
                            Surface(
                                color = Color.Transparent,
                                modifier = Modifier
                                    .widthIn(max = 680.dp)
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 14.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Halaman ${idx + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = fgColor.copy(alpha = 0.45f)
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
                                        "Lanjut ke ${nextChapter.title} (Siap)"
                                    } else {
                                        "Lanjut ke ${nextChapter.title}"
                                    }
                                } else {
                                    "Selesai & Simpan Progres"
                                }
                            )
                        }
                    }
                }
            }
        }

        // Floating zoom indicator/reset pill while zoomed in
        AnimatedVisibility(
            visible = zoomScale > 1.05f && !controlsVisible,
            enter = fadeIn(spring()),
            exit = fadeOut(spring()),
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50.dp))
                    .clickable {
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
            enter = fadeIn(spring()),
            exit = fadeOut(spring()),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50.dp))
                    .clickable { controlsVisible = true }
                    .testTag("reader_show_controls_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
                        contentDescription = "Tampilkan kontrol baca",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Floating Top Capsule
        AnimatedVisibility(
            visible = controlsVisible,
            enter = slideInVertically(spring()) { -it } + fadeIn(),
            exit = slideOutVertically(spring()) { -it } + fadeOut(),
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
                            onExitAndSave(false)
                            onBack()
                        },
                        modifier = Modifier.testTag("reader_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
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
                                maxLines = 1
                            )
                            Icon(
                                Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = formatDurationIndonesian(readerState.elapsedSessionSeconds),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = { showBookmarkDialog = true },
                        modifier = Modifier.testTag("reader_bookmark_page_button")
                    ) {
                        Icon(
                            Icons.Rounded.BookmarkAdd,
                            contentDescription = "Bookmark halaman ini",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Floating Bottom Anti-Misclick Control Capsule
        AnimatedVisibility(
            visible = controlsVisible,
            enter = slideInVertically(spring()) { it } + fadeIn(),
            exit = slideOutVertically(spring()) { it } + fadeOut(),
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
                            text = "Hal ${readerState.currentPageIndex + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(50.dp)
                        )
                        Slider(
                            value = readerState.currentPageIndex.toFloat(),
                            onValueChange = { target ->
                                val idx = target.toInt().coerceIn(0, (totalPages - 1).coerceAtLeast(0))
                                onPageChanged(idx, 0)
                                scope.launch { listState.scrollToItem(idx) }
                            },
                            valueRange = 0f..(totalPages - 1).coerceAtLeast(1).toFloat(),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$totalPages",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    // Generously spaced >=48dp actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { if (prevChapter != null) onSwitchChapter(prevChapter) },
                                enabled = prevChapter != null
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = "Bab sebelumnya")
                            }
                            IconButton(
                                onClick = { if (nextChapter != null) onSwitchChapter(nextChapter) },
                                enabled = nextChapter != null
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = "Bab berikutnya")
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onFontSizeDelta(-1f) },
                                modifier = Modifier.testTag("reader_font_decrease")
                            ) {
                                Text("A-", style = MaterialTheme.typography.titleSmall)
                            }
                            Icon(
                                Icons.Rounded.FormatSize,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            IconButton(
                                onClick = { onFontSizeDelta(1f) },
                                modifier = Modifier.testTag("reader_font_increase")
                            ) {
                                Text("A+", style = MaterialTheme.typography.titleSmall)
                            }
                        }

                        IconButton(
                            onClick = onCycleSurface,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .testTag("reader_surface_toggle")
                        ) {
                            Icon(
                                Icons.Rounded.Palette,
                                contentDescription = "Ganti tema layar baca",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBookmarkDialog) {
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBookmarkDialog = false },
            title = { Text("Tandai Halaman ${readerState.currentPageIndex + 1}") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Catatan singkat (opsional)") },
                    placeholder = { Text("Dialog favorit / adegan klimaks") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onBookmarkPage(note)
                        showBookmarkDialog = false
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showBookmarkDialog = false }) { Text("Batal") }
            }
        )
    }
}
