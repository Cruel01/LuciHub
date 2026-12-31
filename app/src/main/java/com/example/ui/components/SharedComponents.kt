package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.UploadFile
import com.example.core.FirebaseInitStatus
import com.example.core.FirebaseState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.R
import com.example.core.LocalAppStrings
import com.example.core.formatRelativeTime
import com.example.data.model.BulkGetSummary
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.DefaultSourcesCatalog
import com.example.data.model.DuplicateCandidate
import com.example.data.model.DuplicateGroup
import com.example.data.model.FetchFailureCategory
import com.example.data.model.ManhwaSource
import com.example.data.model.PendingFetchRequest
import com.example.data.model.ReaderPreferences
import com.example.data.model.SourceFetchState
import com.example.data.model.ReaderSurfaceMode
import com.example.data.model.ReloadScopeMode
import com.example.data.model.SourceDiagnosticProbeResult
import com.example.data.model.SourceStatusSummary
import com.example.data.model.ThemeScheduleMode
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import com.example.data.model.DEFAULT_ACTIVE_FETCH_SOURCE_ID
import com.example.data.model.FetchDiagnosticSanitizer
import com.example.data.model.FetchDiagnosticsConfig
import com.example.data.model.PageStatus
import com.example.data.model.WaveCompletionReason
import com.example.data.model.curatedBuiltInSources
import com.example.data.model.formatSourceResumeShortLabel
import com.example.data.model.resolveSingleActiveFetchSource
import com.example.data.model.sourceBadgeCode
import com.example.data.network.AppUpdateInfo
import com.example.viewmodel.ScreenRoute

/**
 * Brand avatar displaying the freshly generated 2D smiling Lucielle 1:1 portrait icon.
 */
@Composable
fun LucielleBrandAvatar(
    modifier: Modifier = Modifier,
    sizeDp: Int = 36
) {
    Image(
        painter = painterResource(id = R.drawable.lucihub_exact_vector_1798045279001),
        contentDescription = "Ikon LuciHub Lucielle",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), CircleShape)
    )
}

/**
 * Small crisp top-right overlay pill identifying which scanlation source a manhwa came from.
 */
@Composable
fun SourceBadgePill(
    sourceName: String,
    modifier: Modifier = Modifier
) {
    val code = sourceBadgeCode(sourceName)
    Surface(
        shape = RoundedCornerShape(50.dp),
        color = Color(0xD9262225),
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Text(
            text = code,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp
            ),
            color = Color.White,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

/**
 * Floating rounded header container that stays pinned above scrolling content.
 */
@Composable
fun FloatingTopBarSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}

/**
 * Globe icon strictly dedicated to toggling the app UI language (ID <-> EN).
 * When ID is active, MangaDex chapter fetching also prioritizes Indonesian automatically.
 */
@Composable
fun GlobeLanguageButton(
    langCode: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = langCode.uppercase().take(2)
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberIosHaptic()
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50.dp))
            .clickable(interactionSource = interactionSource, indication = null) {
                haptics.tick()
                onClick()
            }
            .pressScale(interactionSource, pressedScale = 0.94f)
            .semantics(mergeDescendants = true) {
                contentDescription = "Ganti bahasa aplikasi ($label)"
            }
            .testTag("globe_language_button")
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(50.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(16.dp)
                        .testTag("globe_language_icon")
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.3.sp
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("globe_language_label")
                )
            }
        }
    }
}

/**
 * Signature editorial header pairing warm serif primary title and muted taupe secondary descriptor.
 */
@Composable
fun EditorialTitleText(
    primary: String,
    secondary: String? = null,
    modifier: Modifier = Modifier
) {
    val cleanPrimary = remember(primary) { com.example.data.model.decodeHtmlEntities(primary) }
    val cleanSecondary = remember(secondary) { secondary?.let { com.example.data.model.decodeHtmlEntities(it) } }
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onBackground)) {
            append(cleanPrimary)
        }
        if (!cleanSecondary.isNullOrBlank()) {
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                append(", $cleanSecondary")
            }
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
fun ManhwaCoverImage(
    coverUrl: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Int = 18,
    refererUrl: String = "",
    onCoverLoadFailed: ((failedUrl: String, kind: com.example.core.ImageFailureKind) -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    if (!com.example.core.NetworkImageLoader.isInstalled()) {
        com.example.core.NetworkImageLoader.ensureInstalled(context)
    }
    val normalizedCoverUrl = remember(coverUrl, refererUrl) {
        com.example.core.NetworkImageLoader.normalizeImageUrl(coverUrl, refererUrl)
    }
    var currentTier by remember(normalizedCoverUrl, refererUrl) {
        mutableStateOf(com.example.core.CoverHeaderTier.SOURCE_REFERER_AND_ORIGIN)
    }
    var showFallback by remember(normalizedCoverUrl, refererUrl) {
        mutableStateOf(normalizedCoverUrl.isBlank())
    }
    var loadedSuccess by remember(normalizedCoverUrl, refererUrl) {
        mutableStateOf(false)
    }
    var failureReported by remember(normalizedCoverUrl, refererUrl) {
        mutableStateOf(false)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (normalizedCoverUrl.isNotBlank() && !showFallback) {
            val request = remember(normalizedCoverUrl, refererUrl, currentTier) {
                com.example.core.NetworkImageLoader.buildImageRequest(
                    context = context,
                    imageUrl = normalizedCoverUrl,
                    sourceOrChapterUrl = refererUrl,
                    preferCompactRgb565 = true,
                    headerTier = currentTier,
                    maxWidthPx = 480,
                    maxHeightPx = 720
                )
            }
            if (!loadedSuccess) {
                Icon(
                    imageVector = Icons.Rounded.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                    modifier = Modifier.size(28.dp)
                )
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onSuccess = { loadedSuccess = true },
                onError = { errState ->
                    val kind = com.example.core.NetworkImageLoader.classifyImageFailure(
                        errState.result.throwable
                    )
                    val nextTier = com.example.core.NetworkImageLoader.nextRetryTier(currentTier, kind)
                    if (nextTier != null) {
                        currentTier = nextTier
                    } else {
                        showFallback = true
                        if (!failureReported) {
                            failureReported = true
                            onCoverLoadFailed?.invoke(normalizedCoverUrl, kind)
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.AutoStories,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
fun QuickPlusButton(
    isActive: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "quick_action_button"
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(
        targetValue = if (isActive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "quickPlusBg"
    )
    val popScale = rememberTogglePopScale(active = isActive, peakScale = 1.24f)
    IconButton(
        onClick = {
            haptics.confirm()
            onClick()
        },
        interactionSource = interactionSource,
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.9f)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .graphicsLayer {
                    scaleX = popScale
                    scaleY = popScale
                }
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = isActive,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(tween(MotionTokens.REDUCED_MS)) togetherWith fadeOut(tween(MotionTokens.REDUCED_MS))
                    } else {
                        (scaleIn(MotionTokens.iosPopSpring(), initialScale = 0.6f) + fadeIn(tween(120))) togetherWith
                            (scaleOut(targetScale = 0.6f) + fadeOut(tween(100)))
                    }
                },
                label = "quickPlusIcon"
            ) { active ->
                Icon(
                    imageVector = if (active) Icons.Rounded.Bookmark else Icons.Rounded.Add,
                    contentDescription = contentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private data class NavTab(
    val route: ScreenRoute,
    val labelSelector: (com.example.core.AppStrings) -> String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val navTabs = listOf(
    NavTab(ScreenRoute.Home, { it.navHome }, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    NavTab(ScreenRoute.Explorer, { it.navExplorer }, Icons.Rounded.Explore, Icons.Outlined.Explore, "nav_explorer"),
    NavTab(ScreenRoute.Library, { it.navLibrary }, Icons.Rounded.Bookmark, Icons.Outlined.BookmarkBorder, "nav_library"),
    NavTab(ScreenRoute.Profile, { it.navProfile }, Icons.Rounded.Person, Icons.Outlined.PersonOutline, "nav_profile")
)

@Composable
fun FloatingBottomNavBar(
    currentRoute: ScreenRoute,
    onNavigate: (ScreenRoute) -> Unit,
    modifier: Modifier = Modifier,
    selectedTabFraction: Float? = null
) {
    val strings = LocalAppStrings.current
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val selectedIndex = navTabs.indexOfFirst { currentRoute::class == it.route::class }.coerceAtLeast(0)
    val clampedFraction = selectedTabFraction?.coerceIn(0f, (navTabs.size - 1).toFloat())

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(50.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                val tabWidth = maxWidth / navTabs.size
                val tabWidthPx = with(LocalDensity.current) { tabWidth.toPx() }
                val animatedOffsetPx by animateFloatAsState(
                    targetValue = selectedIndex * tabWidthPx,
                    animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
                    label = "floatingNavPillX"
                )
                val indicatorOffsetPx = if (clampedFraction != null) {
                    clampedFraction * tabWidthPx
                } else {
                    animatedOffsetPx
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    // Sliding capsule pill indicator
                    Box(
                        modifier = Modifier
                            .graphicsLayer { translationX = indicatorOffsetPx }
                            .width(tabWidth)
                            .fillMaxHeight()
                            .padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        navTabs.forEachIndexed { tabIndex, tab ->
                            val selected = if (clampedFraction != null) {
                                kotlin.math.round(clampedFraction).toInt() == tabIndex
                            } else {
                                currentRoute::class == tab.route::class
                            }
                            val interactionSource = remember { MutableInteractionSource() }
                            val contentColor by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
                                label = "navTint"
                            )
                            val iconScale by animateFloatAsState(
                                targetValue = if (selected && !reduceMotion) 1.09f else 1f,
                                animationSpec = if (reduceMotion) MotionTokens.adaptiveSpring(true) else MotionTokens.iosPopSpring(),
                                label = "navIconScale"
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(50.dp))
                                    .clickable(interactionSource = interactionSource, indication = null) {
                                        if (!selected) haptics.tick()
                                        onNavigate(tab.route)
                                    }
                                    .pressScale(interactionSource, pressedScale = 0.94f)
                                    .padding(horizontal = 4.dp, vertical = 8.dp)
                                    .testTag(tab.tag),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.labelSelector(strings),
                                    tint = contentColor,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        }
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = tab.labelSelector(strings),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ThemeQuickToggleIcon(
    themeMode: ThemeScheduleMode,
    isDarkNow: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val icon = when (themeMode) {
        ThemeScheduleMode.AUTO_SCHEDULE -> Icons.Rounded.Schedule
        ThemeScheduleMode.DARK -> Icons.Rounded.DarkMode
        ThemeScheduleMode.LIGHT -> Icons.Rounded.LightMode
        ThemeScheduleMode.SYSTEM -> if (isDarkNow) Icons.Rounded.DarkMode else Icons.Rounded.LightMode
    }
    IconButton(
        onClick = {
            haptics.tick()
            onClick()
        },
        interactionSource = interactionSource,
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.92f)
            .testTag("theme_quick_toggle")
    ) {
        AnimatedContent(
            targetState = icon,
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(tween(MotionTokens.REDUCED_MS)) togetherWith fadeOut(tween(MotionTokens.REDUCED_MS))
                } else {
                    (scaleIn(MotionTokens.iosPopSpring(), initialScale = 0.72f) + fadeIn(tween(140))) togetherWith
                        (scaleOut(targetScale = 0.72f) + fadeOut(tween(100)))
                }
            },
            label = "themeQuickToggleIcon"
        ) { targetIcon ->
            Icon(
                imageVector = targetIcon,
                contentDescription = "Pengaturan tema otomatis",
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
fun FetchConfirmationDialog(
    request: PendingFetchRequest,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onResetSourcePagination: (sourceId: String, targetGenre: String) -> Unit = { _, _ -> },
    onResetAllPagination: () -> Unit = {}
) {
    val hasActiveSources = request.activeSourcesCount > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text("Konfirmasi Fetch", style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = buildAnnotatedString {
                        append("Anda akan mengambil gelombang baru dari ")
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            append(request.sourcesSummary)
                        }
                        append(", hingga ")
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            append("±${request.estimatedMaxItems} judul baru unik")
                        }
                        append(" (${request.wavePageLabel}).")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (request.targetGenre.isNotBlank()) {
                    Text(
                        text = "Filter genre: ${request.targetGenre}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (request.exhaustedSourcesCount > 0 || request.invalidCursorSourcesCount > 0 || request.skippedOldOrPendingHint > 0) {
                    val hintParts = buildList {
                        add("${request.activeSourcesCount} aktif")
                        if (request.exhaustedSourcesCount > 0) add("${request.exhaustedSourcesCount} selesai")
                        if (request.invalidCursorSourcesCount > 0) add("${request.invalidCursorSourcesCount} cursor invalid")
                        if (request.skippedOldOrPendingHint > 0) add("${request.skippedOldOrPendingHint} riwayat kandidat tersimpan")
                    }
                    Text(
                        text = hintParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (request.invalidCursorSourcesCount > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.testTag("fetch_confirm_summary_counts")
                    )
                }
                if (request.sourceStatuses.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        request.sourceStatuses.forEach { st ->
                            val isInvalid = st.storageState == com.example.data.model.SourceCursorStorageState.CURSOR_INVALID
                            val isExhausted = st.storageState == com.example.data.model.SourceCursorStorageState.EXHAUSTED
                            val isLoop = st.storageState == com.example.data.model.SourceCursorStorageState.PAGINATION_LOOP
                            val canReset = isInvalid || isExhausted || isLoop || (st.cursor != null && st.cursor.approxPageNumber() > 1)
                            val label = when (st.storageState) {
                                com.example.data.model.SourceCursorStorageState.CURSOR_INVALID ->
                                    "Cursor tidak dapat dibaca"
                                com.example.data.model.SourceCursorStorageState.EXHAUSTED ->
                                    "Selesai (halaman akhir)"
                                com.example.data.model.SourceCursorStorageState.PAGINATION_LOOP ->
                                    "Loop paginasi terdeteksi"
                                com.example.data.model.SourceCursorStorageState.TRANSIENT_FAILURE ->
                                    "Gagal sementara · ${st.cursor?.displayPageLabel() ?: "Hal. 1"}"
                                com.example.data.model.SourceCursorStorageState.UNSUPPORTED ->
                                    "Tidak didukung"
                                com.example.data.model.SourceCursorStorageState.READY ->
                                    st.cursor?.displayPageLabel() ?: "Hal. 1"
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isInvalid) {
                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("fetch_confirm_source_${st.sourceId}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = st.sourceName.ifBlank { st.sourceId },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                isInvalid -> MaterialTheme.colorScheme.error
                                                isLoop -> MaterialTheme.colorScheme.error
                                                isExhausted -> MaterialTheme.colorScheme.tertiary
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 2
                                        )
                                    }
                                    if (canReset) {
                                        TextButton(
                                            onClick = { onResetSourcePagination(st.sourceId, request.targetGenre) },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("fetch_confirm_reset_${st.sourceId}")
                                        ) {
                                            Text(
                                                text = "Reset ke Hal. 1",
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (request.invalidCursorSourcesCount > 0 || request.exhaustedSourcesCount > 0) {
                    TextButton(
                        onClick = onResetAllPagination,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("fetch_confirm_reset_all_button")
                    ) {
                        Text("Reset semua halaman ke Hal. 1")
                    }
                }
                Text(
                    text = "Judul lama dilewati otomatis dan halaman maju sendiri sampai kuota baru terpenuhi. 5 situs lain tetap tersedia untuk Smart Search & impor link.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = hasActiveSources,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("fetch_confirm_yes_button")
            ) {
                Text("Ya, Fetch")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("fetch_confirm_no_button")
            ) {
                Text("Tidak")
            }
        }
    )
}

fun friendlySourceStatusMessage(
    status: SourceStatusSummary,
    isEn: Boolean = false,
    completionReason: WaveCompletionReason? = null
): String {
    if (status.success) {
        return when {
            status.pageStatus == PageStatus.EXHAUSTED ->
                if (isEn) {
                    if (status.itemCount > 0) "${status.itemCount} titles found · all pages reached."
                    else "All catalog pages have been fetched."
                } else {
                    if (status.itemCount > 0) "${status.itemCount} judul ditemukan · semua halaman selesai."
                    else "Semua halaman katalog sudah habis diambil."
                }
            completionReason == WaveCompletionReason.SCAN_LIMIT_REACHED ->
                if (isEn) "${status.itemCount} titles found · scan limit reached (tap Fetch to continue)."
                else "${status.itemCount} judul ditemukan · batas 20 halaman tercapai (tekan Fetch untuk lanjut)."
            completionReason == WaveCompletionReason.ATTEMPT_BUDGET_REACHED ->
                if (isEn) "${status.itemCount} titles found · HTTP attempt limit reached."
                else "${status.itemCount} judul ditemukan · batas percobaan HTTP tercapai."
            status.fetchState == SourceFetchState.PARTIAL && status.itemCount > 0 ->
                if (isEn) "${status.itemCount} titles found (partial)." else "${status.itemCount} judul ditemukan (parsial)."
            status.itemCount > 0 ->
                if (isEn) "${status.itemCount} titles found." else "${status.itemCount} judul ditemukan."
            else ->
                if (isEn) "No new titles available." else "Belum ada judul baru."
        }
    }
    when (status.pageStatus) {
        PageStatus.PAGINATION_LOOP ->
            return if (isEn) "Pagination stalled (repeated page). Reset to Page 1 to restart."
            else "Halaman tidak maju (data berulang). Reset ke Hal. 1 untuk mulai ulang."
        PageStatus.CURSOR_INVALID ->
            return if (isEn) "Saved cursor is invalid. Reset to Page 1 to continue."
            else "Cursor tersimpan tidak valid. Reset ke Hal. 1 untuk melanjutkan."
        PageStatus.EXHAUSTED ->
            return if (isEn) "All catalog pages have been fetched."
            else "Semua halaman katalog sudah habis diambil."
        PageStatus.UNSUPPORTED ->
            return if (isEn) "Catalog response format is not recognized."
            else "Format respons katalog belum dikenali."
        else -> Unit
    }
    if (completionReason == WaveCompletionReason.SCAN_LIMIT_REACHED) {
        return if (isEn) "Reached 20 scanned pages without filling quota. Tap Fetch to continue."
        else "Batas 20 halaman diperiksa tercapai. Tekan Fetch lagi untuk lanjut."
    }
    if (completionReason == WaveCompletionReason.ATTEMPT_BUDGET_REACHED) {
        return if (isEn) "HTTP attempt budget reached for this wave. Try again shortly."
        else "Batas percobaan HTTP wave tercapai. Coba lagi sebentar lagi."
    }
    if (status.fetchState == SourceFetchState.TIMEOUT || status.failureCategory == FetchFailureCategory.TIMEOUT) {
        return if (isEn) "Connection took too long (timeout)." else "Koneksi ke sumber terlalu lama (timeout)."
    }
    when (status.failureCategory) {
        FetchFailureCategory.CLOUDFLARE_CHALLENGE ->
            return if (isEn) "Needs browser verification (Cloudflare)." else "Perlu verifikasi situs di browser dulu (Cloudflare)."
        FetchFailureCategory.ACCESS_DENIED_403 ->
            return if (isEn) "Access denied by source (403). Try browser verification." else "Akses ditolak sumber (403). Coba verifikasi di browser."
        FetchFailureCategory.RATE_LIMITED_429 ->
            return if (isEn) "Rate limited by site (429). Wait a moment before retrying." else "Situs sedang sibuk (429). Tunggu sebentar lalu coba lagi."
        FetchFailureCategory.ENDPOINT_NOT_FOUND_404 ->
            return if (isEn) "Catalog page not found (404)." else "Halaman katalog sumber tidak ditemukan (404)."
        FetchFailureCategory.SERVER_ERROR_5XX ->
            return if (isEn) "Source server is temporarily unavailable (${status.httpCode})."
            else "Server sumber sedang gangguan (${status.httpCode})."
        FetchFailureCategory.PAYWALLED ->
            return if (isEn) "Content requires site login or coins." else "Konten memerlukan masuk akun atau koin di situs."
        FetchFailureCategory.NETWORK_ERROR ->
            return if (isEn) "Could not reach this source." else "Tidak dapat terhubung ke sumber."
        FetchFailureCategory.NONE -> Unit
    }
    val combined = "${status.message} ${status.errorDetail}".lowercase()
    return when {
        status.httpCode == 403 || combined.contains("cloudflare") || combined.contains("captcha") || combined.contains("verifikasi") ->
            if (isEn) "Needs browser verification first." else "Perlu verifikasi situs di browser dulu."
        status.httpCode == 429 || combined.contains("rate") || combined.contains("too many") ->
            if (isEn) "Rate limited by site (429). Wait a moment before retrying." else "Situs sedang sibuk (429). Tunggu sebentar lalu coba lagi."
        status.httpCode == 404 ->
            if (isEn) "Catalog page not found (404)." else "Halaman katalog sumber tidak ditemukan (404)."
        status.httpCode in 500..599 ->
            if (isEn) "Source server is temporarily unavailable (${status.httpCode})." else "Server sumber sedang gangguan (${status.httpCode})."
        combined.contains("timeout") || combined.contains("timed out") ->
            if (isEn) "Connection took too long (timeout)." else "Koneksi ke sumber terlalu lama (timeout)."
        combined.contains("unknownhost") || combined.contains("connect") || combined.contains("network") || combined.contains("koneksi") ->
            if (isEn) "Could not reach this source." else "Tidak dapat terhubung ke sumber."
        else ->
            if (isEn) "Could not fetch titles right now." else "Belum bisa mengambil data dari sumber ini."
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BulkGetResultDialog(
    summary: BulkGetSummary,
    onDismiss: () -> Unit,
    onReviewDuplicates: () -> Unit,
    onRetry: () -> Unit = {},
    onOpenSources: () -> Unit = {},
    onResetSourcePagination: (sourceId: String, targetGenre: String) -> Unit = { _, _ -> },
    availableSources: List<ManhwaSource> = emptyList(),
    activeFetchSourceId: String = DEFAULT_ACTIVE_FETCH_SOURCE_ID,
    preferences: ReaderPreferences? = null,
    onSelectActiveFetchSource: (sourceId: String) -> Unit = {},
    onFetchFromSource: (sourceId: String, targetGenre: String) -> Unit = { _, _ -> }
) {
    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
    val clipboardManager = LocalClipboardManager.current
    var copiedDiagnostics by remember(summary) { mutableStateOf(false) }
    val curatedSwitchSources = remember(availableSources) {
        if (availableSources.isEmpty()) emptyList() else curatedBuiltInSources(availableSources)
    }
    var selectedSwitchSourceId by remember(summary, activeFetchSourceId) {
        mutableStateOf(
            resolveSingleActiveFetchSource(curatedSwitchSources, activeFetchSourceId)?.id
                ?: activeFetchSourceId
        )
    }

    val primaryStatus = summary.sourceStatuses.firstOrNull()
    val hasFailures = summary.sourceStatuses.any { !it.success } ||
        summary.completionReason in setOf(
            WaveCompletionReason.LOOP_DETECTED,
            WaveCompletionReason.CURSOR_INVALID,
            WaveCompletionReason.BLOCKED_OR_FAILED,
            WaveCompletionReason.UNSUPPORTED,
            WaveCompletionReason.ATTEMPT_BUDGET_REACHED
        )
    val canResetPagination = summary.completionReason in setOf(
        WaveCompletionReason.SOURCE_EXHAUSTED,
        WaveCompletionReason.LOOP_DETECTED,
        WaveCompletionReason.CURSOR_INVALID
    ) || summary.sourceStatuses.any {
        it.pageStatus == PageStatus.EXHAUSTED ||
            it.pageStatus == PageStatus.PAGINATION_LOOP ||
            it.pageStatus == PageStatus.CURSOR_INVALID
    }
    val allAttempts = remember(summary) {
        summary.sourceStatuses.flatMap { it.attempts }.map { FetchDiagnosticSanitizer.sanitizeAttempt(it) }
    }
    val showDiagnosticsCard = FetchDiagnosticsConfig.SHOW_TEMPORARY_FETCH_DIAGNOSTICS &&
        (allAttempts.isNotEmpty() || hasFailures || summary.sourceStatuses.any { it.anomalyNotes.isNotEmpty() })
    val visibleAttempts = remember(allAttempts) {
        allAttempts.take(FetchDiagnosticsConfig.MAX_VISIBLE_ATTEMPTS_IN_DIALOG)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (summary.succeededSources > 0) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (summary.succeededSources > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Text(strings.getResultTitle, style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val genrePrefix = summary.targetGenre.takeIf { it.isNotBlank() }?.let { "Genre: $it · " }.orEmpty()
                val pageMeta = buildList {
                    if (summary.logicalPagesVisited > 0) {
                        add(if (isEn) "${summary.logicalPagesVisited} pages" else "${summary.logicalPagesVisited} hal.")
                    }
                    if (summary.totalHttpAttempts > 0) {
                        add(if (isEn) "${summary.totalHttpAttempts} tries" else "${summary.totalHttpAttempts} percobaan")
                    }
                }.joinToString(" · ")
                Text(
                    text = "$genrePrefix${summary.succeededSources}/${summary.totalSources} sumber berhasil · ${summary.savedUniqueCount} judul tersimpan" +
                        (if (pageMeta.isNotBlank()) " · $pageMeta" else "") +
                        if (summary.duplicateGroupCount > 0) " · ${summary.duplicateGroupCount} duplikat terdeteksi." else ".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("bulk_result_summary_text")
                )
                if (summary.hasPendingCheckpoint) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bulk_result_checkpoint_banner")
                    ) {
                        Text(
                            text = if (isEn) {
                                "Remaining titles from this page are saved and will continue on the next Fetch."
                            } else {
                                "Sisa judul dari halaman ini tersimpan dan akan dilanjutkan pada Fetch berikutnya."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
                if (summary.rejectedJunkCount > 0 || summary.skippedEmptyCount > 0) {
                    val qualityNotes = buildList {
                        if (summary.rejectedJunkCount > 0) {
                            add(
                                if (isEn) "${summary.rejectedJunkCount} invalid items filtered"
                                else "${summary.rejectedJunkCount} item tidak sesuai disaring"
                            )
                        }
                        if (summary.skippedEmptyCount > 0) {
                            add(
                                if (isEn) "${summary.skippedEmptyCount} without chapters skipped"
                                else "${summary.skippedEmptyCount} judul tanpa bab dilewati"
                            )
                        }
                    }.joinToString(" · ")
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bulk_result_quality_banner")
                    ) {
                        Text(
                            text = qualityNotes,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                summary.sourceStatuses.forEach { st ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (st.success) MaterialTheme.colorScheme.surfaceVariant
                        else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        border = if (!st.success) BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)) else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (st.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (st.success) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = st.sourceName,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                if (st.logicalPageIndex > 0) {
                                    Text(
                                        text = "Hal. ${st.logicalPageIndex}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = friendlySourceStatusMessage(
                                    status = st,
                                    isEn = isEn,
                                    completionReason = summary.completionReason
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                if (showDiagnosticsCard && primaryStatus != null) {
                    val reportText = remember(summary, allAttempts) {
                        FetchDiagnosticSanitizer.formatDiagnosticsReport(
                            sourceName = primaryStatus.sourceName,
                            completionReason = summary.completionReason,
                            pageStatus = primaryStatus.pageStatus,
                            failureCategory = primaryStatus.failureCategory,
                            logicalPageIndex = primaryStatus.logicalPageIndex,
                            attempts = allAttempts
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bulk_result_diagnostics_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isEn) "Testing Diagnostics" else "Diagnostik Testing",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${summary.completionReason.name} · ${primaryStatus.pageStatus.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (allAttempts.size > visibleAttempts.size) {
                                Text(
                                    text = if (isEn) {
                                        "Showing ${visibleAttempts.size} of ${allAttempts.size} attempts (all ${allAttempts.size} included when copied)."
                                    } else {
                                        "Menampilkan ${visibleAttempts.size} dari ${allAttempts.size} percobaan (semua ${allAttempts.size} disertakan saat disalin)."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (visibleAttempts.isEmpty()) {
                                val fallbackNote = primaryStatus.errorDetail.ifBlank { primaryStatus.message }
                                if (fallbackNote.isNotBlank()) {
                                    Text(
                                        text = FetchDiagnosticSanitizer.sanitizeText(fallbackNote),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                visibleAttempts.forEachIndexed { idx, attempt ->
                                    val line = buildString {
                                        append("#${idx + 1} ${attempt.strategyName}")
                                        if (attempt.httpCode > 0) append(" · HTTP ${attempt.httpCode}")
                                        append(" · ${attempt.itemCount} item")
                                        if (attempt.reportedCurrentPage != null) {
                                            append(" · cur=${attempt.reportedCurrentPage}")
                                            if (attempt.reportedTotalPages != null) append("/${attempt.reportedTotalPages}")
                                        }
                                        if (attempt.verifierDecision.isNotBlank()) append(" · ${attempt.verifierDecision}")
                                        if (attempt.failureCategory != FetchFailureCategory.NONE) {
                                            append(" · ${attempt.failureCategory.name}")
                                        }
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = line,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (attempt.reason.isNotBlank()) {
                                            Text(
                                                text = attempt.reason,
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (attempt.requestedUrl.isNotBlank()) {
                                            Text(
                                                text = attempt.requestedUrl,
                                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (idx < visibleAttempts.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    }
                                }
                            }
                            if (primaryStatus.anomalyNotes.isNotEmpty()) {
                                Text(
                                    text = primaryStatus.anomalyNotes.joinToString(" · ") { FetchDiagnosticSanitizer.sanitizeText(it) },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(reportText))
                                    copiedDiagnostics = true
                                },
                                shape = RoundedCornerShape(50.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("popup_copy_diagnostics_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = if (isEn) "Copy diagnostics" else "Salin diagnostik",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        copiedDiagnostics && isEn -> "Diagnostics Copied"
                                        copiedDiagnostics -> "Diagnostik Tersalin"
                                        isEn -> "Copy Diagnostics"
                                        else -> "Salin Diagnostik"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else if (hasFailures) {
                    Text(
                        text = if (isEn) {
                            "Technical details are available in Settings → Source Diagnostics."
                        } else {
                            "Detail teknis tersimpan di Pengaturan → Diagnostik Sumber."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("bulk_result_diagnostics_hint")
                    )
                }
                if (hasFailures || canResetPagination) {
                    val resetTargetId = summary.activeSourceId.ifBlank { primaryStatus?.sourceId.orEmpty() }
                    if (canResetPagination && resetTargetId.isNotBlank()) {
                        OutlinedButton(
                            onClick = { onResetSourcePagination(resetTargetId, summary.targetGenre) },
                            shape = RoundedCornerShape(50.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("popup_reset_page1_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = if (isEn) "Reset to Page 1" else "Reset ke halaman 1",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isEn) "Reset Page 1" else "Reset Hal. 1",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenSources,
                            shape = RoundedCornerShape(50.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("popup_open_sources_button")
                        ) {
                            Text(
                                text = if (isEn) "Switch Site" else "Ganti Situs",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onRetry,
                            shape = RoundedCornerShape(50.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("popup_retry_fetch_button")
                        ) {
                            Text(
                                text = strings.retryButton,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (curatedSwitchSources.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("popup_quick_switch_section")
                    ) {
                        Text(
                            text = if (isEn) {
                                "Switch Fetch Site (other sites start at p. 1, previous resumes)"
                            } else {
                                "Ganti Situs Fetch (situs lain mulai Hal. 1, situs lama lanjut)"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            curatedSwitchSources.forEach { src ->
                                val isSelected = src.id == selectedSwitchSourceId
                                val shortName = src.name.removeSuffix(" API")
                                val pageTag = preferences?.let {
                                    formatSourceResumeShortLabel(src, it, summary.targetGenre, isEn)
                                }
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        selectedSwitchSourceId = src.id
                                        onSelectActiveFetchSource(src.id)
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    label = {
                                        Text(
                                            text = if (pageTag != null) "$shortName · $pageTag" else shortName,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("popup_quick_switch_source_${src.id}")
                                )
                            }
                        }
                        val chosenSwitchSrc = curatedSwitchSources.firstOrNull { it.id == selectedSwitchSourceId }
                        val currentSummarySourceId = summary.activeSourceId.ifBlank { primaryStatus?.sourceId.orEmpty() }
                        if (chosenSwitchSrc != null && chosenSwitchSrc.id != currentSummarySourceId) {
                            val chosenShort = chosenSwitchSrc.name.removeSuffix(" API")
                            val chosenPage = preferences?.let {
                                formatSourceResumeShortLabel(chosenSwitchSrc, it, summary.targetGenre, isEn)
                            }.orEmpty()
                            Button(
                                onClick = { onFetchFromSource(chosenSwitchSrc.id, summary.targetGenre) },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("popup_fetch_selected_source_button")
                            ) {
                                Text(
                                    text = when {
                                        chosenPage.isNotBlank() && isEn -> "Fetch 30 from $chosenShort ($chosenPage)"
                                        chosenPage.isNotBlank() -> "Ambil 30 dari $chosenShort ($chosenPage)"
                                        isEn -> "Fetch 30 from $chosenShort"
                                        else -> "Ambil 30 dari $chosenShort"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else if (!(hasFailures || canResetPagination)) {
                            OutlinedButton(
                                onClick = onOpenSources,
                                shape = RoundedCornerShape(50.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("popup_open_sources_button")
                            ) {
                                Text(
                                    text = if (isEn) "Open Site Manager" else "Kelola Situs & Switch",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (summary.duplicateGroupCount > 0) {
                Button(
                    onClick = onReviewDuplicates,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("popup_review_duplicates_button")
                ) {
                    Text("${strings.reviewDuplicatesNow} (${summary.duplicateGroupCount})")
                }
            } else {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("popup_close_button")
                ) {
                    Text(strings.close)
                }
            }
        },
        dismissButton = {
            if (summary.duplicateGroupCount > 0) {
                TextButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("popup_close_duplicates_pending_button")
                ) {
                    Text(strings.close)
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicateReviewSheet(
    groups: List<DuplicateGroup>,
    onDismiss: () -> Unit,
    onResolve: (Map<String, DuplicateCandidate>) -> Unit
) {
    val strings = LocalAppStrings.current
    val selections = remember(groups) {
        mutableStateMapOf<String, DuplicateCandidate>().apply {
            groups.forEach { g ->
                val best = g.candidates.maxByOrNull { it.totalChapters } ?: g.candidates.firstOrNull()
                if (best != null) put(g.normalizedKey, best)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(strings.duplicateReviewTitle, style = MaterialTheme.typography.headlineSmall)
            }
            Text(
                strings.duplicateReviewSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = {
                    groups.forEach { g ->
                        val best = g.candidates.maxByOrNull { it.totalChapters } ?: g.candidates.firstOrNull()
                        if (best != null) selections[g.normalizedKey] = best
                    }
                },
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text(strings.pickMostChapters)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                groups.forEach { group ->
                    val chosen = selections[group.normalizedKey]
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                group.displayTitle,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            group.candidates.forEach { cand ->
                                val isPicked = chosen?.candidateId == cand.candidateId
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isPicked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    border = if (isPicked) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { selections[group.normalizedKey] = cand }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        RadioButton(
                                            selected = isPicked,
                                            onClick = { selections[group.normalizedKey] = cand }
                                        )
                                        Box(modifier = Modifier.size(width = 44.dp, height = 60.dp)) {
                                            ManhwaCoverImage(
                                                coverUrl = cand.coverUrl,
                                                contentDescription = cand.title,
                                                modifier = Modifier.fillMaxSize(),
                                                cornerRadius = 10,
                                                refererUrl = cand.coverRefererUrl.ifBlank { cand.sourceUrl }
                                            )
                                            SourceBadgePill(
                                                sourceName = cand.sourceName,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(2.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                cand.sourceName + if (cand.existingManhwaId != null) " (Tersimpan)" else "",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            val chLabel = if (cand.totalChapters > 0L) {
                                                if (strings.langCode == "en") "${cand.totalChapters} ch" else "${cand.totalChapters} bab"
                                            } else {
                                                if (strings.langCode == "en") "Check on open" else "Cek saat dibuka"
                                            }
                                            Text(
                                                "$chLabel · ${formatRelativeTime(cand.lastUpdatedMillis, strings.langCode)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { onResolve(selections.toMap()) },
                shape = RoundedCornerShape(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("duplicate_save_selection_button")
            ) {
                Text("${strings.saveSelected} (${selections.size})")
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
fun UpdateAvailableDialog(
    info: AppUpdateInfo,
    onDismiss: () -> Unit,
    onDownload: (String) -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val targetUrl = info.downloadUrl
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdateAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Update Tersedia",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "v${info.currentVersion} → ${info.latestTag}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Versi baru LuciHub sudah dirilis di GitHub. Sangat disarankan untuk memperbarui aplikasi agar fitur dan perbaikan terbaru langsung aktif.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (info.releaseNotes.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Catatan Rilis",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = info.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (targetUrl.startsWith("https://")) {
                        onDownload(targetUrl)
                        runCatching { uriHandler.openUri(targetUrl) }
                    }
                    onDismiss()
                },
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.testTag("update_download_button")
            ) {
                Text("Unduh Update")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.testTag("update_later_button")
            ) {
                Text("Nanti")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    prefs: ReaderPreferences,
    onDismiss: () -> Unit,
    onThemeModeChange: (ThemeScheduleMode) -> Unit,
    onScheduleHoursChange: (Int, Int) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onSurfaceModeChange: (ReaderSurfaceMode) -> Unit,
    onHideControlsOnScrollChange: (Boolean) -> Unit,
    onSignOut: () -> Unit,
    isGuest: Boolean = false,
    onSignInWithGoogle: () -> Unit = {},
    onToggleLanguage: () -> Unit = {},
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    onCheckForUpdate: () -> Unit = {},
    realtimeRepoSlug: String = "",
    lastUpdateCheckLabel: String? = null,
    firebaseState: FirebaseState? = null,
    appVersionLabel: String = "",
    onRetryFirebaseInit: () -> Unit = {},
    onSyncCloudNow: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    lastSyncDiagnostics: BulkGetSummary? = null,
    sources: List<ManhwaSource> = emptyList(),
    liveProbeResult: SourceDiagnosticProbeResult? = null,
    onRunLiveSourceTest: (ManhwaSource) -> Unit = {},
    onOpenSourceWebView: (ManhwaSource) -> Unit = {},
    onLowPerformanceModeChange: (Boolean) -> Unit = {},
    onReducedMotionModeChange: (Boolean) -> Unit = {}
) {
    val isEn = prefs.appLanguage == "en"
    var fontSizeInput by remember(prefs.readerFontSizeSp.toInt()) {
        mutableStateOf(prefs.readerFontSizeSp.toInt().toString())
    }
    var diagnosticsExpanded by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LucielleBrandAvatar(sizeDp = 36)
                Text(
                    text = if (isEn) "LuciHub Settings" else "Pengaturan LuciHub",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // App Language Switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Icon(Icons.Rounded.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (isEn) "App Language" else "Bahasa Aplikasi", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (isEn) "English (auto-priority ID when set to ID)" else "Bahasa Indonesia (prioritas bab ID MangaDex)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedButton(
                    onClick = onToggleLanguage,
                    shape = RoundedCornerShape(50.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 96.dp)
                        .testTag("settings_language_toggle_button")
                ) {
                    Text(
                        text = if (isEn) "EN → ID" else "ID → EN",
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            Text(
                text = if (isEn) "Theme & Auto Schedule" else "Mode Tema & Otomatis Waktu",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeScheduleMode.entries.take(2).forEach { mode ->
                    FilterChip(
                        selected = prefs.themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        shape = RoundedCornerShape(50.dp),
                        label = { Text(mode.label, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeScheduleMode.entries.drop(2).forEach { mode ->
                    FilterChip(
                        selected = prefs.themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        shape = RoundedCornerShape(50.dp),
                        label = { Text(mode.label, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (prefs.themeMode == ThemeScheduleMode.AUTO_SCHEDULE) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Terang mulai ${prefs.dayStartHour}:00 · Gelap mulai ${prefs.nightStartHour}:00",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Pagi", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(48.dp))
                            IosSlider(
                                value = prefs.dayStartHour.toFloat(),
                                onValueChange = { onScheduleHoursChange(it.toInt(), prefs.nightStartHour) },
                                valueRange = 4f..10f,
                                steps = 5,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Malam", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(48.dp))
                            IosSlider(
                                value = prefs.nightStartHour.toFloat(),
                                onValueChange = { onScheduleHoursChange(prefs.dayStartHour, it.toInt()) },
                                valueRange = 16f..22f,
                                steps = 5,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isEn) "Reader Font Size" else "Ukuran Font Reader",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = fontSizeInput,
                    onValueChange = { raw ->
                        val digits = raw.filter(Char::isDigit).take(2)
                        fontSizeInput = digits
                        val parsed = digits.toIntOrNull()
                        if (parsed != null && parsed in 14..28) {
                            onFontSizeChange(parsed.toFloat())
                        }
                    },
                    singleLine = true,
                    suffix = {
                        Text(
                            "sp",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .width(104.dp)
                        .testTag("settings_font_size_input")
                )
            }
            IosSlider(
                value = prefs.readerFontSizeSp,
                onValueChange = { next ->
                    fontSizeInput = next.toInt().toString()
                    onFontSizeChange(next)
                },
                valueRange = 14f..28f,
                modifier = Modifier.testTag("settings_font_size_slider")
            )
            Text(
                text = if (isEn) "Range 14–28 sp (type number or drag slider)" else "Rentang 14–28 sp (ketik angka atau geser)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = "Latar Halaman Baca",
                style = MaterialTheme.typography.titleSmall
            )
            IosSegmentedPill(
                options = ReaderSurfaceMode.entries.map { IosSegmentOption(it, it.label) },
                selectedValue = prefs.readerSurfaceMode,
                onSelect = onSurfaceModeChange
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            // Realtime GitHub Releases Update Checker (no manual repo input)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_update_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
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
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdateAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (isEn) "Realtime App Updates" else "Pembaruan Otomatis (GitHub)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = if (realtimeRepoSlug.isNotBlank()) {
                            if (isEn) "Auto-checks on launch, resume, and every 30 min."
                            else "Dicek otomatis saat dibuka, kembali aktif, dan tiap 30 menit."
                        } else {
                            if (isEn) "Auto-update activates automatically on GitHub Actions release builds."
                            else "Terhubung otomatis pada APK rilis dari GitHub Actions."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!lastUpdateCheckLabel.isNullOrBlank()) {
                        Text(
                            text = if (isEn) "Last checked: $lastUpdateCheckLabel" else "Terakhir dicek: $lastUpdateCheckLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IosMorphActionButton(
                            label = if (isEn) "Check Now" else "Cek Update Sekarang",
                            loadingLabel = if (isEn) "Checking..." else "Memeriksa...",
                            phase = if (isCheckingUpdate) IosButtonPhase.LOADING else IosButtonPhase.IDLE,
                            icon = Icons.Rounded.Refresh,
                            onClick = onCheckForUpdate,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_check_update_button")
                        )
                    }

                    if (!updateStatusMessage.isNullOrBlank()) {
                        Text(
                            text = updateStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Local JSON Backup (Zero-Permission SAF)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_backup_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isEn) "Local Progress Backup (JSON)" else "Backup Progres Lokal (JSON)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isEn) {
                            "Save or restore your library, reading progress, bookmarks, and preferences offline."
                        } else {
                            "Simpan atau pulihkan katalog, progres baca, bookmark, dan pengaturan langsung tanpa izin penyimpanan luas."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onExportBackup,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_export_backup_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isEn) "Export" else "Ekspor", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onImportBackup,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_import_backup_button")
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isEn) "Import" else "Impor", maxLines = 1)
                        }
                    }
                }
            }

            // Expandable Technical Source Diagnostics Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_diagnostics_card")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable { diagnosticsExpanded = !diagnosticsExpanded }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("settings_diagnostics_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "Source Diagnostics" else "Diagnostik Sumber",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (lastSyncDiagnostics == null && liveProbeResult == null) {
                                    if (isEn) "Test sources live or inspect sync logs."
                                    else "Uji langsung sumber & lihat catatan teknis."
                                } else {
                                    if (isEn) "Live source tester, HTTP codes, and details"
                                    else "Uji sumber langsung, kode HTTP, dan rincian teknis"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (diagnosticsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (diagnosticsExpanded) {
                                if (isEn) "Collapse diagnostics" else "Tutup diagnostik"
                            } else {
                                if (isEn) "Expand diagnostics" else "Buka diagnostik"
                            },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(
                        visible = diagnosticsExpanded,
                        enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
                    ) {
                        val probeSources = remember(sources) {
                            if (sources.isNotEmpty()) sources
                            else DefaultSourcesCatalog.ALL.map { seed ->
                                ManhwaSource(
                                    id = seed.id,
                                    name = seed.name,
                                    baseUrl = seed.baseUrl,
                                    adapterType = seed.adapter.name,
                                    enabled = seed.defaultEnabled
                                )
                            }
                        }
                        var selectedProbeId by remember(probeSources) {
                            mutableStateOf(
                                probeSources.firstOrNull { it.name.contains("Asura", true) }?.id
                                    ?: probeSources.firstOrNull()?.id.orEmpty()
                            )
                        }
                        val activeProbeSource = probeSources.firstOrNull { it.id == selectedProbeId }
                            ?: probeSources.firstOrNull()

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                                .testTag("settings_diagnostics_panel"),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                            // Interactive 3-Stage Live Front-End Source & Reader Tester
                            Text(
                                text = if (isEn) "Live Source & Comic Reader Test" else "Uji Langsung Sumber & Isi Komik",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isEn) {
                                    "Pick any scanlation below to check Titles, Chapters, and Comic Pages live."
                                } else {
                                    "Pilih salah satu sumber di bawah untuk mengecek Daftar Judul, Daftar Bab, dan Halaman Isi Komik secara langsung."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                probeSources.forEach { src ->
                                    val selected = src.id == activeProbeSource?.id
                                    FilterChip(
                                        selected = selected,
                                        onClick = { selectedProbeId = src.id },
                                        shape = RoundedCornerShape(50.dp),
                                        label = {
                                            Text(
                                                text = src.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1
                                            )
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("probe_source_chip_${src.id}")
                                    )
                                }
                            }
                            if (activeProbeSource != null) {
                                Button(
                                    onClick = { onRunLiveSourceTest(activeProbeSource) },
                                    enabled = liveProbeResult?.inProgress != true,
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_run_live_probe_button")
                                ) {
                                    if (liveProbeResult?.inProgress == true) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (liveProbeResult?.inProgress == true) {
                                            if (isEn) "Checking ${activeProbeSource.name}..." else "Mengecek ${activeProbeSource.name}..."
                                        } else {
                                            if (isEn) "Check Titles → Chapters → Comic Pages" else "Cek Daftar Judul → Bab → Halaman Komik"
                                        }
                                    )
                                }
                            }

                            if (liveProbeResult != null && !liveProbeResult.inProgress) {
                                val probeTarget = probeSources.firstOrNull { it.id == liveProbeResult.sourceId } ?: activeProbeSource
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (liveProbeResult.pagesOk) {
                                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_live_probe_result")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = if (isEn) "Probe Result: ${liveProbeResult.sourceName}" else "Hasil Uji: ${liveProbeResult.sourceName}",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        @Composable
                                        fun ProbeStageLine(ok: Boolean, stage: String, note: String) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                                    contentDescription = null,
                                                    tint = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "$stage: $note",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                        ProbeStageLine(
                                            ok = liveProbeResult.catalogOk,
                                            stage = if (isEn) "1. Titles" else "1. Daftar Judul",
                                            note = liveProbeResult.catalogNote
                                        )
                                        ProbeStageLine(
                                            ok = liveProbeResult.chaptersOk,
                                            stage = if (isEn) "2. Chapters" else "2. Daftar Bab",
                                            note = liveProbeResult.chaptersNote
                                        )
                                        ProbeStageLine(
                                            ok = liveProbeResult.pagesOk,
                                            stage = if (isEn) "3. Comic Pages" else "3. Halaman Isi Komik",
                                            note = liveProbeResult.pagesNote
                                        )
                                        if (liveProbeResult.technicalTrace.isNotBlank()) {
                                            Text(
                                                text = liveProbeResult.technicalTrace,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (!liveProbeResult.pagesOk && probeTarget != null &&
                                            (liveProbeResult.accessStatus == ChapterAccessStatus.BLOCKED ||
                                                liveProbeResult.accessStatus == ChapterAccessStatus.EMPTY ||
                                                liveProbeResult.accessStatus == ChapterAccessStatus.PAYWALLED)
                                        ) {
                                            OutlinedButton(
                                                onClick = { onOpenSourceWebView(probeTarget) },
                                                shape = RoundedCornerShape(50.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("settings_probe_open_webview_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Language,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    if (isEn) "Verify in WebView (${probeTarget.name})"
                                                    else "Verifikasi WebView (${probeTarget.name})"
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                            val diag = lastSyncDiagnostics
                            if (diag == null || diag.sourceStatuses.isEmpty()) {
                                Text(
                                    text = if (isEn) {
                                        "Run a library fetch to inspect batch source response details."
                                    } else {
                                        "Jalankan pengambilan library terlebih dahulu untuk melihat log batch tiap sumber."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = if (isEn) {
                                        "Last run: ${diag.succeededSources}/${diag.totalSources} ok · saved ${diag.savedUniqueCount} · filtered ${diag.rejectedJunkCount} · skipped ${diag.skippedEmptyCount}"
                                    } else {
                                        "Terakhir: ${diag.succeededSources}/${diag.totalSources} sukses · ${diag.savedUniqueCount} tersimpan · ${diag.rejectedJunkCount} disaring · ${diag.skippedEmptyCount} dilewati"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                diag.sourceStatuses.forEach { st ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = st.sourceName,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (st.httpCode > 0) {
                                                    Text(
                                                        text = "HTTP ${st.httpCode}",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold
                                                        ),
                                                        color = if (st.success) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                            Text(
                                                text = st.message,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (st.failureCategory != FetchFailureCategory.NONE || st.fetchState != SourceFetchState.SUCCESS) {
                                                Text(
                                                    text = "${st.fetchState.name} · ${st.failureCategory.name}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (st.rejectedJunkCount > 0) {
                                                Text(
                                                    text = "Disaring: ${st.rejectedJunkCount}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (st.endpointUrl.isNotBlank()) {
                                                Text(
                                                    text = "URL: ${st.endpointUrl}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (st.finalUrl.isNotBlank() && st.finalUrl != st.endpointUrl) {
                                                Text(
                                                    text = "Final: ${st.finalUrl}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (st.contentType.isNotBlank()) {
                                                Text(
                                                    text = "Type: ${st.contentType}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (st.errorDetail.isNotBlank()) {
                                                Text(
                                                    text = st.errorDetail,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.error,
                                                    maxLines = 4,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (st.responseSnippet.isNotBlank()) {
                                                Text(
                                                    text = st.responseSnippet,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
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

            // Optional Low Performance Mode toggle (disables background Headless WebView for emulators/low-RAM phones)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (isEn) "Low Performance Mode" else "Hemat Performa",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isEn) {
                                "API only — disables background Headless WebView to keep emulators and low-RAM phones smooth."
                            } else {
                                "Hanya jalur API — mematikan WebView latar agar emulator dan HP RAM kecil tetap mulus."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IosSwitch(
                        checked = prefs.lowPerformanceMode,
                        onCheckedChange = onLowPerformanceModeChange,
                        modifier = Modifier.testTag("settings_low_perf_switch")
                    )
                }
            }

            // Reduced Motion Toggle Card (auto-honors Android system animator scale == 0 too)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (isEn) "Reduce Motion" else "Animasi Ringan / Kurangi Gerak",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isEn) {
                                "Replaces spring slides with instant fades for low-spec phones and motion comfort."
                            } else {
                                "Mengganti animasi geser pegas dengan transisi instan untuk HP ringan & kenyamanan mata."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IosSwitch(
                        checked = prefs.reducedMotionMode,
                        onCheckedChange = onReducedMotionModeChange,
                        modifier = Modifier.testTag("settings_reduced_motion_switch")
                    )
                }
            }

            // Collapsible "Cara Kerja Aplikasi" Guideline Card
            var howItWorksExpanded by remember { mutableStateOf(false) }
            IosExpandableCard(
                title = if (isEn) "How This App Works" else "Cara Kerja Aplikasi",
                expanded = howItWorksExpanded,
                onToggle = { howItWorksExpanded = !howItWorksExpanded },
                leadingIcon = Icons.AutoMirrored.Rounded.MenuBook,
                headerTestTag = "settings_how_it_works_toggle",
                contentTestTag = "settings_how_it_works_panel"
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                val guideItems = if (isEn) {
                    listOf(
                        "Fast API + Single Headless WebView Queue" to "Titles and chapters load via fast APIs first. When a site blocks API calls or returns 404, one reusable hidden WebView queues requests sequentially while blocking images, fonts, video, and ads to keep RAM light.",
                        "Local-First Storage" to "Batch-fetched catalog data is stored directly on your device so browsing feels instant and saves cloud quota.",
                        "On-Device Smart Filtering (No Cloud AI)" to "A lightweight local scoring filter removes ads, novels, promo banners, and links from unrelated sidebar comics so chapter lists stay in order.",
                        "Paid Chapters Hidden & Auto Re-Checked" to "Paid or early-access chapters are hidden from your list instead of cluttering it. The app remembers when they unlock and re-checks automatically on reload or release date."
                    )
                } else {
                    listOf(
                        "API Cepat + Antrean 1 Headless WebView" to "Judul dan bab selalu diambil lewat jalur API tercepat dulu. Bila situs menutup API atau error 404, 1 WebView tersembunyi dipakai bergantian sambil memblokir gambar, font, video, dan iklan agar RAM tetap lega.",
                        "Simpan Lokal Super Cepat" to "Hasil pengambilan massal (misalnya 30 judul baru) langsung disimpan di perangkat agar jelajah terasa instan dan hemat kuota.",
                        "Filter Cerdas Lokal Tanpa Kuota AI" to "Penyaring statistik ringan di perangkat otomatis membuang iklan, novel, gambar promo, dan tautan seri lain dari menu samping sehingga urutan bab tetap rapi.",
                        "Bab Berbayar Disembunyikan & Cek Ulang" to "Bab berbayar atau akses awal tidak dimasukkan ke daftar baca agar tidak membingungkan. Aplikasi mencatat jadwal gratisnya dan otomatis mengecek ulang saat tanggal rilis tiba atau saat kamu memuat ulang halaman detail."
                    )
                }
                guideItems.forEachIndexed { idx, (heading, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${idx + 1}. $heading",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
fun DeleteAllReadingsDialog(
    totalCount: Int,
    isEn: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = if (isEn) "Delete all $totalCount titles?" else "Hapus semua $totalCount bacaan?",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = if (isEn) {
                    "Your catalog, bookmarks, reading progress, and offline chapters will be cleared. Fetch page cursors will also reset to page 1 so you can re-fetch cleanly."
                } else {
                    "Katalog bacaan, bookmark, progres baca, dan unduhan offline akan dihapus. Posisi halaman fetch juga di-reset ke halaman 1 supaya kamu bisa re-fetch bersih dari awal."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("delete_all_confirm_button")
            ) {
                Text(if (isEn) "Delete All" else "Hapus Semua")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("delete_all_cancel_button")
            ) {
                Text(if (isEn) "Cancel" else "Batal")
            }
        }
    )
}

@Composable
fun ConfirmDeleteManhwaDialog(
    title: String,
    isEn: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberIosHaptic()
    val confirmInteraction = remember { MutableInteractionSource() }
    val cancelInteraction = remember { MutableInteractionSource() }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = if (title.isNotBlank()) {
                    if (isEn) "Delete \"$title\"?" else "Hapus \"$title\"?"
                } else {
                    if (isEn) "Delete reading?" else "Hapus bacaan?"
                },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Text(
                text = if (isEn) {
                    "Are you sure you want to delete it?"
                } else {
                    "Apakah kamu benar-benar ingin menghapusnya?"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("detail_delete_confirm_message")
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    haptics.confirm()
                    onConfirm()
                },
                interactionSource = confirmInteraction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .height(48.dp)
                    .pressScale(confirmInteraction, pressedScale = 0.95f)
                    .testTag("detail_delete_confirm_button")
            ) {
                Text(if (isEn) "Yes" else "Ya")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    haptics.tick()
                    onDismiss()
                },
                interactionSource = cancelInteraction,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .height(48.dp)
                    .pressScale(cancelInteraction, pressedScale = 0.95f)
                    .testTag("detail_delete_cancel_button")
            ) {
                Text(if (isEn) "No" else "Tidak")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReloadExistingDialog(
    totalSavedCount: Int,
    availableSources: List<String>,
    availableGenres: List<String>,
    isEn: Boolean = false,
    onConfirm: (scopeMode: ReloadScopeMode, selectedSource: String, selectedGenre: String) -> Unit,
    onDismiss: () -> Unit
) {
    var mode by remember { mutableStateOf(ReloadScopeMode.ALL) }
    var selectedSource by remember(availableSources) { mutableStateOf(availableSources.firstOrNull().orEmpty()) }
    var selectedGenre by remember(availableGenres) { mutableStateOf(availableGenres.firstOrNull().orEmpty()) }

    val canConfirm = when (mode) {
        ReloadScopeMode.ALL -> totalSavedCount > 0
        ReloadScopeMode.SOURCE -> selectedSource.isNotBlank()
        ReloadScopeMode.GENRE -> selectedGenre.isNotBlank()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = if (isEn) "Reload Saved Readings" else "Reload Bacaan Tersimpan",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (isEn) {
                        "Choose whether to refresh all $totalSavedCount saved titles or filter by site or genre. New titles are only fetched from Add Readings & Sites."
                    } else {
                        "Pilih untuk memperbarui semua $totalSavedCount bacaan tersimpan atau filter berdasarkan situs/genre. Untuk menambah bacaan baru, gunakan menu Tambah Bacaan & Situs."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = mode == ReloadScopeMode.ALL,
                        onClick = { mode = ReloadScopeMode.ALL },
                        shape = RoundedCornerShape(50.dp),
                        label = { Text(if (isEn) "All ($totalSavedCount)" else "Semua ($totalSavedCount)") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("reload_scope_all")
                    )
                    FilterChip(
                        selected = mode == ReloadScopeMode.SOURCE,
                        onClick = { mode = ReloadScopeMode.SOURCE },
                        enabled = availableSources.isNotEmpty(),
                        shape = RoundedCornerShape(50.dp),
                        label = { Text(if (isEn) "By Site" else "Per Situs") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("reload_scope_source")
                    )
                    FilterChip(
                        selected = mode == ReloadScopeMode.GENRE,
                        onClick = { mode = ReloadScopeMode.GENRE },
                        enabled = availableGenres.isNotEmpty(),
                        shape = RoundedCornerShape(50.dp),
                        label = { Text(if (isEn) "By Genre" else "Per Genre") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("reload_scope_genre")
                    )
                }

                if (mode == ReloadScopeMode.SOURCE) {
                    if (availableSources.isEmpty()) {
                        Text(
                            text = if (isEn) "No saved sites found yet." else "Belum ada situs tersimpan.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            availableSources.forEach { src ->
                                FilterChip(
                                    selected = selectedSource == src,
                                    onClick = { selectedSource = src },
                                    shape = RoundedCornerShape(50.dp),
                                    label = { Text(src, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }

                if (mode == ReloadScopeMode.GENRE) {
                    if (availableGenres.isEmpty()) {
                        Text(
                            text = if (isEn) "No saved genres found yet." else "Belum ada genre tersimpan.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            availableGenres.forEach { g ->
                                FilterChip(
                                    selected = selectedGenre == g,
                                    onClick = { selectedGenre = g },
                                    shape = RoundedCornerShape(50.dp),
                                    label = { Text(g, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(mode, selectedSource, selectedGenre) },
                enabled = canConfirm,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("reload_confirm_button")
            ) {
                Text(if (isEn) "Start Reload" else "Mulai Reload")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("reload_cancel_button")
            ) {
                Text(if (isEn) "Cancel" else "Batal")
            }
        }
    )
}

@Composable
fun UnreadChaptersBadge(
    count: Int,
    isEn: Boolean = false,
    modifier: Modifier = Modifier,
    testTag: String = "unread_chapters_badge"
) {
    if (count <= 0) return
    Surface(
        shape = RoundedCornerShape(50.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.testTag(testTag)
    ) {
        Text(
            text = if (isEn) "+$count new" else "+$count baru",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

fun formatDurationIndonesian(totalSeconds: Long): String {
    if (totalSeconds < 60L) return "${totalSeconds} dtk"
    val mins = totalSeconds / 60L
    val hours = mins / 60L
    val remMins = mins % 60L
    return when {
        hours > 0 -> "${hours}j ${remMins}m"
        else -> "${mins} mnt"
    }
}
