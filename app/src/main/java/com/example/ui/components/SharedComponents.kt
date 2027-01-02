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
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.data.model.DuplicateCandidate
import com.example.data.model.DuplicateGroup
import com.example.data.model.FetchDiagnosticSanitizer
import com.example.data.model.FetchDiagnosticsConfig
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
import androidx.compose.material.icons.rounded.RestartAlt
import com.example.data.model.DEFAULT_ACTIVE_FETCH_SOURCE_ID
import com.example.data.model.PageStatus
import com.example.data.model.WaveCompletionReason
import com.example.data.model.curatedBuiltInSources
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
    val isEn = LocalAppStrings.current.langCode == "en"
    Image(
        painter = painterResource(id = R.drawable.lucihub_exact_vector_1798045279001),
        contentDescription = if (isEn) "LuciHub Lucielle icon" else "Ikon LuciHub Lucielle",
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
    val g = com.example.ui.theme.LuciHubTheme.gradients
    val barShape = RoundedCornerShape(28.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(elevation = 6.dp, shape = barShape, clip = false)
                .clip(barShape)
                .background(g.glassBarSurface, barShape)
                .border(BorderStroke(1.dp, g.glassBarBorder), barShape)
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                content()
            }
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
                contentDescription = if (langCode.equals("id", ignoreCase = true)) {
                    "Ganti bahasa aplikasi ($label)"
                } else {
                    "Switch app language ($label)"
                }
            }
            .testTag("globe_language_button")
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        val g = com.example.ui.theme.LuciHubTheme.gradients
        Surface(
            shape = RoundedCornerShape(50.dp),
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary,
            border = BorderStroke(1.dp, g.accentBorder),
            modifier = Modifier.background(g.accentSoftFill, RoundedCornerShape(50.dp))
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
    var activeUrl by remember(normalizedCoverUrl, refererUrl) {
        mutableStateOf(normalizedCoverUrl)
    }
    var currentPolicy by remember(normalizedCoverUrl, refererUrl) {
        mutableStateOf(com.example.core.NetworkImageLoader.initialPolicyForUrl(normalizedCoverUrl))
    }
    var retryBudget by remember(normalizedCoverUrl, refererUrl) {
        mutableStateOf(com.example.core.CoverRetryBudget())
    }
    var requestGeneration by remember(normalizedCoverUrl, refererUrl) {
        mutableIntStateOf(0)
    }
    var pendingRetry by remember(normalizedCoverUrl, refererUrl) {
        mutableStateOf<com.example.core.CoverRecoveryAction.RetryNow?>(null)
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

    // Coroutine-driven non-blocking wait for cooldown/backoff retries; respects cancellation cleanly
    LaunchedEffect(pendingRetry, requestGeneration) {
        val scheduled = pendingRetry ?: return@LaunchedEffect
        if (scheduled.delayMs > 0L) {
            kotlinx.coroutines.delay(scheduled.delayMs)
        }
        activeUrl = scheduled.nextUrl
        currentPolicy = scheduled.nextPolicy
        pendingRetry = null
        requestGeneration++
    }

    val isWaitingRetry = pendingRetry != null

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (activeUrl.isNotBlank() && !showFallback) {
            if (!loadedSuccess) {
                Icon(
                    imageVector = Icons.Rounded.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = if (isWaitingRetry) 0.35f else 0.45f),
                    modifier = Modifier.size(28.dp)
                )
            }
            if (!isWaitingRetry) {
                val request = remember(activeUrl, refererUrl, currentPolicy, requestGeneration) {
                    com.example.core.NetworkImageLoader.buildImageRequest(
                        context = context,
                        imageUrl = activeUrl,
                        sourceOrChapterUrl = refererUrl,
                        preferCompactRgb565 = true,
                        policyOverride = currentPolicy,
                        maxWidthPx = 480,
                        maxHeightPx = 720,
                        requestGeneration = requestGeneration,
                        bypassCache = requestGeneration > 0
                    )
                }
                AsyncImage(
                    model = request,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    onSuccess = {
                        loadedSuccess = true
                        pendingRetry = null
                    },
                    onError = { errState ->
                        val failure = com.example.core.NetworkImageLoader.classifyImageFailureDetail(
                            errState.result.throwable
                        ) ?: return@AsyncImage // Ignore CancellationException
                        val (action, nextBudget) = com.example.core.NetworkImageLoader.planNextRecovery(
                            currentUrl = activeUrl,
                            currentPolicy = currentPolicy,
                            failure = failure,
                            budget = retryBudget
                        )
                        retryBudget = nextBudget
                        when (action) {
                            is com.example.core.CoverRecoveryAction.RetryNow -> {
                                if (action.delayMs > 0L) {
                                    // Stay softly in loading state during cooldown/backoff wait
                                    pendingRetry = action
                                } else {
                                    activeUrl = action.nextUrl
                                    currentPolicy = action.nextPolicy
                                    requestGeneration++
                                }
                            }
                            com.example.core.CoverRecoveryAction.StopExhausted -> {
                                pendingRetry = null
                                showFallback = true
                                if (!failureReported) {
                                    failureReported = true
                                    onCoverLoadFailed?.invoke(normalizedCoverUrl, failure.toLegacyKind())
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoStories,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    modifier = Modifier.size(28.dp)
                )
                if (normalizedCoverUrl.isNotBlank()) {
                    IconButton(
                        onClick = {
                            activeUrl = normalizedCoverUrl
                            currentPolicy = com.example.core.NetworkImageLoader.initialPolicyForUrl(normalizedCoverUrl)
                            retryBudget = com.example.core.CoverRetryBudget()
                            pendingRetry = null
                            showFallback = false
                            loadedSuccess = false
                            failureReported = false
                            requestGeneration++
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("cover_retry_button")
                    ) {
                        val isEn = LocalAppStrings.current.langCode == "en"
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = if (isEn) "Reload cover" else "Muat ulang sampul",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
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
        val g = com.example.ui.theme.LuciHubTheme.gradients
        Box(
            modifier = Modifier
                .size(32.dp)
                .graphicsLayer {
                    scaleX = popScale
                    scaleY = popScale
                }
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .then(
                    if (isActive) Modifier.background(bgColor)
                    else Modifier.background(g.accentFill)
                ),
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
    selectedTabFraction: Float? = null,
    selectedTabFractionProvider: (() -> Float)? = null
) {
    val strings = LocalAppStrings.current
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val maxIndex = (navTabs.size - 1).toFloat()
    val selectedIndex by remember(currentRoute, selectedTabFraction, selectedTabFractionProvider) {
        androidx.compose.runtime.derivedStateOf {
            when {
                selectedTabFractionProvider != null ->
                    kotlin.math.round(selectedTabFractionProvider().coerceIn(0f, maxIndex)).toInt()
                selectedTabFraction != null ->
                    kotlin.math.round(selectedTabFraction.coerceIn(0f, maxIndex)).toInt()
                else -> navTabs.indexOfFirst { currentRoute::class == it.route::class }.coerceAtLeast(0)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        val g = com.example.ui.theme.LuciHubTheme.gradients
        val navShape = RoundedCornerShape(50.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(elevation = 8.dp, shape = navShape, clip = false)
                .clip(navShape)
                .background(g.glassBarSurface, navShape)
                .border(BorderStroke(1.dp, g.glassBarBorder), navShape)
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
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

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    // Sliding capsule pill indicator with LuciHub teal-to-fox-orange soft tint
                    // Reading pager offset inside graphicsLayer keeps drag frames out of composition
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                val rawFraction = when {
                                    selectedTabFractionProvider != null -> selectedTabFractionProvider()
                                    selectedTabFraction != null -> selectedTabFraction
                                    else -> null
                                }
                                translationX = if (rawFraction != null) {
                                    rawFraction.coerceIn(0f, maxIndex) * tabWidthPx
                                } else {
                                    animatedOffsetPx
                                }
                            }
                            .width(tabWidth)
                            .fillMaxHeight()
                            .padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .background(g.accentSoftFill)
                            .border(BorderStroke(0.75.dp, g.accentBorder.copy(alpha = 0.55f)), RoundedCornerShape(50.dp))
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        navTabs.forEachIndexed { tabIndex, tab ->
                            val selected = selectedIndex == tabIndex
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
            val isEn = LocalAppStrings.current.langCode == "en"
            Icon(
                imageVector = targetIcon,
                contentDescription = if (isEn) "Automatic theme settings" else "Pengaturan tema otomatis",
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
    val strings = LocalAppStrings.current
    val isEn = strings.langCode == "en"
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
                Text(
                    text = if (isEn) "Get New Titles" else "Ambil Bacaan Baru",
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = buildAnnotatedString {
                        append(if (isEn) "You will add up to " else "Kamu akan mengambil hingga ")
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            append(if (isEn) "${request.estimatedMaxItems} new titles" else "${request.estimatedMaxItems} judul baru")
                        }
                        append(if (isEn) " from " else " dari ")
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            append(request.sourcesSummary)
                        }
                        append(".")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (request.targetGenre.isNotBlank()) {
                    Text(
                        text = if (isEn) "Genre: ${request.targetGenre}" else "Genre: ${request.targetGenre}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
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
                                com.example.data.model.SourceCursorStorageState.CURSOR_INVALID,
                                com.example.data.model.SourceCursorStorageState.PAGINATION_LOOP ->
                                    if (isEn) "Needs restart from beginning" else "Perlu dimulai ulang dari awal"
                                com.example.data.model.SourceCursorStorageState.EXHAUSTED ->
                                    if (isEn) "All available titles reached" else "Semua judul sudah diambil"
                                com.example.data.model.SourceCursorStorageState.TRANSIENT_FAILURE ->
                                    if (isEn) "Ready to retry" else "Siap dicoba kembali"
                                com.example.data.model.SourceCursorStorageState.UNSUPPORTED ->
                                    if (isEn) "Currently unavailable" else "Belum tersedia saat ini"
                                com.example.data.model.SourceCursorStorageState.READY ->
                                    if (st.cursor != null && st.cursor.approxPageNumber() > 1) {
                                        if (isEn) "Continues from next titles" else "Melanjutkan daftar berikutnya"
                                    } else {
                                        if (isEn) "Ready to get titles" else "Siap mengambil judul baru"
                                    }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isInvalid || isLoop) {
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
                                            text = st.sourceName.ifBlank { st.sourceId }.removeSuffix(" API"),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                isInvalid || isLoop -> MaterialTheme.colorScheme.error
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
                                                text = if (isEn) "Start Over" else "Dari Awal",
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
                        Text(if (isEn) "Restart all from beginning" else "Mulai ulang semua dari awal")
                    }
                }
                Text(
                    text = if (isEn) {
                        "Titles already in your library are skipped automatically."
                    } else {
                        "Judul yang sudah ada di pustakamu akan dilewati otomatis."
                    },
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
                Text(if (isEn) "Yes, Get Titles" else "Ya, Ambil")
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
                Text(if (isEn) "Cancel" else "Batal")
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
                    if (status.itemCount > 0) "${status.itemCount} titles found · all available titles reached."
                    else "All available titles from this source have been added."
                } else {
                    if (status.itemCount > 0) "${status.itemCount} judul ditemukan · semua daftar sudah selesai."
                    else "Semua judul dari sumber ini sudah selesai diambil."
                }
            completionReason == WaveCompletionReason.SCAN_LIMIT_REACHED ->
                if (isEn) "${status.itemCount} titles found."
                else "${status.itemCount} judul ditemukan."
            completionReason == WaveCompletionReason.ATTEMPT_BUDGET_REACHED ->
                if (isEn) "${status.itemCount} titles found."
                else "${status.itemCount} judul ditemukan."
            status.fetchState == SourceFetchState.PARTIAL && status.itemCount > 0 ->
                if (isEn) "${status.itemCount} titles found (partial)." else "${status.itemCount} judul ditemukan (sebagian)."
            status.itemCount > 0 ->
                if (isEn) "${status.itemCount} titles found." else "${status.itemCount} judul ditemukan."
            else ->
                if (isEn) "No new titles available right now." else "Belum ada judul baru saat ini."
        }
    }
    when (status.pageStatus) {
        PageStatus.PAGINATION_LOOP, PageStatus.CURSOR_INVALID ->
            return if (isEn) "Source list needs to restart from the beginning."
            else "Daftar sumber perlu dimulai ulang dari awal."
        PageStatus.EXHAUSTED ->
            return if (isEn) "All available titles from this source have been added."
            else "Semua judul dari sumber ini sudah selesai diambil."
        PageStatus.UNSUPPORTED ->
            return if (isEn) "This source is currently unavailable."
            else "Sumber ini belum tersedia saat ini."
        else -> Unit
    }
    if (completionReason == WaveCompletionReason.SCAN_LIMIT_REACHED) {
        return if (isEn) "No new matching titles found yet. Try again to continue."
        else "Belum ada judul baru yang cocok. Coba lagi untuk melanjutkan."
    }
    if (completionReason == WaveCompletionReason.ATTEMPT_BUDGET_REACHED) {
        return if (isEn) "Source is temporarily busy. Please try again shortly."
        else "Sumber sedang sibuk. Coba lagi sebentar lagi."
    }
    if (status.fetchState == SourceFetchState.TIMEOUT || status.failureCategory == FetchFailureCategory.TIMEOUT) {
        return if (isEn) "Connection took too long." else "Koneksi ke sumber terlalu lama."
    }
    when (status.failureCategory) {
        FetchFailureCategory.CLOUDFLARE_CHALLENGE,
        FetchFailureCategory.ACCESS_DENIED_403 ->
            return if (isEn) "Source needs quick browser verification first." else "Sumber memerlukan verifikasi di peramban terlebih dahulu."
        FetchFailureCategory.RATE_LIMITED_429 ->
            return if (isEn) "Source is temporarily busy. Wait a moment and try again." else "Sumber sedang sibuk. Tunggu sebentar lalu coba lagi."
        FetchFailureCategory.ENDPOINT_NOT_FOUND_404,
        FetchFailureCategory.SERVER_ERROR_5XX,
        FetchFailureCategory.PARSER_FAILURE ->
            return if (isEn) "Source is temporarily unavailable." else "Sumber sedang tidak dapat diakses sementara."
        FetchFailureCategory.PAYWALLED ->
            return if (isEn) "Content requires signing in on the source site." else "Konten memerlukan masuk akun di situs sumber."
        FetchFailureCategory.NETWORK_ERROR ->
            return if (isEn) "Could not reach this source. Check your connection." else "Tidak dapat terhubung ke sumber. Periksa koneksi internet."
        FetchFailureCategory.NONE -> Unit
    }
    val combined = "${status.message} ${status.errorDetail}".lowercase()
    return when {
        status.httpCode == 403 || combined.contains("cloudflare") || combined.contains("captcha") || combined.contains("verifikasi") ->
            if (isEn) "Source needs quick browser verification first." else "Sumber memerlukan verifikasi di peramban terlebih dahulu."
        status.httpCode == 429 || combined.contains("rate") || combined.contains("too many") ->
            if (isEn) "Source is temporarily busy. Wait a moment and try again." else "Sumber sedang sibuk. Tunggu sebentar lalu coba lagi."
        status.httpCode == 404 || status.httpCode in 500..599 ->
            if (isEn) "Source is temporarily unavailable." else "Sumber sedang tidak dapat diakses sementara."
        combined.contains("timeout") || combined.contains("timed out") ->
            if (isEn) "Connection took too long." else "Koneksi ke sumber terlalu lama."
        combined.contains("unknownhost") || combined.contains("connect") || combined.contains("network") || combined.contains("koneksi") ->
            if (isEn) "Could not reach this source. Check your connection." else "Tidak dapat terhubung ke sumber. Periksa koneksi internet."
        else ->
            if (isEn) "Could not get new titles right now." else "Belum bisa mengambil bacaan dari sumber ini."
    }
}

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
    val primaryStatus = summary.sourceStatuses.firstOrNull()
    val sourceLabel = primaryStatus?.sourceName?.removeSuffix(" API")?.takeIf { it.isNotBlank() }
    val isSuccess = summary.succeededSources > 0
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

    val summaryMessage = when {
        isSuccess && summary.savedUniqueCount > 0 -> {
            val fromSource = sourceLabel?.let { if (isEn) " from $it" else " dari $it" }.orEmpty()
            val genreNote = summary.targetGenre.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            if (isEn) {
                "Successfully added ${summary.savedUniqueCount} new titles$fromSource$genreNote."
            } else {
                "Berhasil menambahkan ${summary.savedUniqueCount} judul baru$fromSource$genreNote."
            }
        }
        isSuccess -> {
            val fromSource = sourceLabel?.let { if (isEn) " from $it" else " dari $it" }.orEmpty()
            if (isEn) {
                "All latest titles$fromSource are already in your library."
            } else {
                "Semua judul terbaru$fromSource sudah ada di pustakamu."
            }
        }
        primaryStatus != null -> friendlySourceStatusMessage(
            status = primaryStatus,
            isEn = isEn,
            completionReason = summary.completionReason
        )
        else -> {
            if (isEn) "Could not get new titles right now. Please try again."
            else "Belum bisa mengambil bacaan baru saat ini. Silakan coba lagi."
        }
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
                    imageVector = if (isSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Text(
                    text = if (isSuccess) {
                        if (isEn) "Added to Library" else "Berhasil Diambil"
                    } else {
                        if (isEn) "Could Not Get Titles" else "Gagal Mengambil Bacaan"
                    },
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = summaryMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("bulk_result_summary_text")
                )
                if (summary.duplicateGroupCount > 0) {
                    Text(
                        text = if (isEn) {
                            "${summary.duplicateGroupCount} matching titles were found across multiple sources."
                        } else {
                            "Ditemukan ${summary.duplicateGroupCount} judul yang sama di beberapa sumber."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!isSuccess && (hasFailures || canResetPagination)) {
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
                                contentDescription = if (isEn) "Start over" else "Mulai dari awal",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isEn) "Start From Beginning" else "Mulai dari Awal",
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
                                text = if (isEn) "Switch Source" else "Ganti Sumber",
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
                val sanitizedAttempts = remember(primaryStatus?.attempts) {
                    primaryStatus?.attempts.orEmpty()
                        .take(FetchDiagnosticsConfig.MAX_VISIBLE_ATTEMPTS_IN_DIALOG)
                        .map(FetchDiagnosticSanitizer::sanitizeAttempt)
                }
                val timing = summary.timingBreakdown
                val waveDurationMs = summary.totalDurationMs.takeIf { it > 0L }
                    ?: primaryStatus?.durationMs
                    ?: timing.totalWaveDurationMs
                val hasProcessDetails = sanitizedAttempts.isNotEmpty() ||
                    waveDurationMs > 0L ||
                    timing.httpDurationMs > 0L ||
                    timing.persistenceDurationMs > 0L
                if (hasProcessDetails) {
                    var diagnosticsExpanded by remember(summary) { mutableStateOf(false) }
                    TextButton(
                        onClick = { diagnosticsExpanded = !diagnosticsExpanded },
                        shape = RoundedCornerShape(50.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("bulk_result_diagnostics_toggle")
                    ) {
                        Text(
                            text = if (isEn) "Process Details" else "Detail Proses",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = if (diagnosticsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (isEn) "Toggle process details" else "Buka tutup detail proses",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    AnimatedVisibility(visible = diagnosticsExpanded) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bulk_result_expandable_details")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (isEn) {
                                        "Total wave: ${waveDurationMs}ms · Existing: ${summary.skippedExistingCount} · New: ${summary.newlyAddedCount}"
                                    } else {
                                        "Total wave: ${waveDurationMs}ms · Sudah ada: ${summary.skippedExistingCount} · Baru: ${summary.newlyAddedCount}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isEn) {
                                        "HTTP ${timing.httpDurationMs}ms · Parse ${timing.parsingDurationMs}ms · Gate ${timing.qualityGateDurationMs}ms · Save ${timing.persistenceDurationMs}ms · Ckpt ${timing.checkpointDurationMs}ms"
                                    } else {
                                        "HTTP ${timing.httpDurationMs}ms · Parse ${timing.parsingDurationMs}ms · Gate ${timing.qualityGateDurationMs}ms · Simpan ${timing.persistenceDurationMs}ms · Ckpt ${timing.checkpointDurationMs}ms"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (sanitizedAttempts.isNotEmpty()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    sanitizedAttempts.forEachIndexed { idx, attempt ->
                                        val endpoint = FetchDiagnosticSanitizer.sanitizeUrl(
                                            attempt.finalUrl.ifBlank { attempt.requestedUrl }
                                        )
                                        val statusLabel = buildString {
                                            if (attempt.httpCode > 0) append("HTTP ${attempt.httpCode}")
                                            if (attempt.failureCategory != FetchFailureCategory.NONE) {
                                                if (isNotEmpty()) append(" · ")
                                                append(attempt.failureCategory.name)
                                            } else if (attempt.verifierDecision.isNotBlank()) {
                                                if (isNotEmpty()) append(" · ")
                                                append(attempt.verifierDecision)
                                            }
                                        }.ifBlank { "OK" }
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "#${idx + 1} [${attempt.strategyName}] · $statusLabel · ${attempt.durationMs}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            if (endpoint.isNotBlank()) {
                                                Text(
                                                    text = endpoint,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = if (isEn) {
                                                    "raw=${attempt.rawItemCount} · valid=${attempt.validItemCount} · junk=${attempt.rejectedJunkCount}"
                                                } else {
                                                    "mentah=${attempt.rawItemCount} · valid=${attempt.validItemCount} · junk=${attempt.rejectedJunkCount}"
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
                                                cand.sourceName + if (cand.existingManhwaId != null) {
                                                    if (strings.langCode == "en") " (Saved)" else " (Tersimpan)"
                                                } else "",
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
    val isEn = LocalAppStrings.current.langCode == "en"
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
                        text = if (isEn) "Update Available" else "Update Tersedia",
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
                    text = if (isEn) {
                        "A new version of LuciHub is ready. Update the app to get the latest features and fixes."
                    } else {
                        "Versi baru LuciHub sudah tersedia. Perbarui aplikasi untuk mendapatkan fitur dan perbaikan terbaru."
                    },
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
                                text = if (isEn) "Release Notes" else "Catatan Rilis",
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
                Text(if (isEn) "Download Update" else "Unduh Update")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.testTag("update_later_button")
            ) {
                Text(if (isEn) "Later" else "Nanti")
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
    val sheetG = com.example.ui.theme.LuciHubTheme.gradients
    val sheetTopColor = if (sheetG.isDark) Color(0xFF253235) else Color(0xFFEDF4F4)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = sheetTopColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(sheetG.sheetSurface)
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
                            if (isEn) "English (MangaDex defaults to EN; switch ID anytime)" else "Bahasa Indonesia (prioritas bab ID MangaDex)",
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
                        label = { Text(mode.displayLabel(isEn), maxLines = 1) },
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
                        label = { Text(mode.displayLabel(isEn), maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (prefs.themeMode == ThemeScheduleMode.AUTO_SCHEDULE) {
                val g = com.example.ui.theme.LuciHubTheme.gradients
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, g.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(g.cardSurface, RoundedCornerShape(20.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isEn) {
                                "Light from ${prefs.dayStartHour}:00 · Dark from ${prefs.nightStartHour}:00"
                            } else {
                                "Terang mulai ${prefs.dayStartHour}:00 · Gelap mulai ${prefs.nightStartHour}:00"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (isEn) "Morning" else "Pagi",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.width(56.dp)
                            )
                            IosSlider(
                                value = prefs.dayStartHour.toFloat(),
                                onValueChange = { onScheduleHoursChange(it.toInt(), prefs.nightStartHour) },
                                valueRange = 4f..10f,
                                steps = 5,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (isEn) "Night" else "Malam",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.width(56.dp)
                            )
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
                text = if (isEn) "Reader Background" else "Latar Halaman Baca",
                style = MaterialTheme.typography.titleSmall
            )
            IosSegmentedPill(
                options = ReaderSurfaceMode.entries.map { IosSegmentOption(it, it.displayLabel(isEn)) },
                selectedValue = prefs.readerSurfaceMode,
                onSelect = onSurfaceModeChange
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            // Realtime GitHub Releases Update Checker (no manual repo input)
            val gUpdate = com.example.ui.theme.LuciHubTheme.gradients
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, gUpdate.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(gUpdate.cardSurface, RoundedCornerShape(20.dp))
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
                                text = if (isEn) "App Updates" else "Pembaruan Aplikasi",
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
                            if (isEn) "Auto-checks for new versions in the background."
                            else "Dicek otomatis secara berkala saat aplikasi aktif."
                        } else {
                            if (isEn) "Using the version installed on this device."
                            else "Menggunakan versi yang terpasang di perangkat."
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

            // Local Progress Backup
            val gBackup = com.example.ui.theme.LuciHubTheme.gradients
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, gBackup.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(gBackup.cardSurface, RoundedCornerShape(20.dp))
                    .testTag("settings_backup_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isEn) "Local Progress Backup" else "Cadangan Progres Lokal",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isEn) {
                            "Save or restore your library, reading progress, bookmarks, and preferences offline."
                        } else {
                            "Simpan atau pulihkan koleksi, progres baca, bookmark, dan pengaturan langsung ke perangkat."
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

            // Optional Low Performance Mode toggle
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, sheetG.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(sheetG.cardSurface, RoundedCornerShape(18.dp))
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
                                "Lightweight mode — simplifies background loading so lighter phones stay smooth."
                            } else {
                                "Mode ringan — menyederhanakan pemuatan latar agar ponsel tetap ringan dan lancar."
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
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, sheetG.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(sheetG.cardSurface, RoundedCornerShape(18.dp))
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
                                "Replaces spring slides with instant fades for lighter phones and eye comfort."
                            } else {
                                "Mengganti animasi geser dengan transisi instan agar lebih nyaman di mata."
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
                        "Fast & Data-Friendly Loading" to "Titles and chapters load directly from your chosen source while skipping heavy extras to save data.",
                        "Saved Locally on Device" to "Your library, bookmarks, and reading progress are kept right on your phone so browsing stays fast.",
                        "Clean Chapter Lists" to "Promo banners, ads, and unrelated links are filtered automatically so chapters stay neatly ordered.",
                        "Paid Chapters Hidden & Re-Checked" to "Paid or early-access chapters stay hidden instead of cluttering your list and refresh automatically when unlocked."
                    )
                } else {
                    listOf(
                        "Pemuatan Cepat & Hemat Data" to "Judul dan bab dimuat langsung dari sumber pilihanmu dengan pemuatan gambar yang ringan dan hemat kuota.",
                        "Tersimpan Aman di Perangkat" to "Koleksi bacaan, bookmark, dan progresmu disimpan langsung di ponsel agar selalu cepat dibuka kapan saja.",
                        "Daftar Bab Rapi Otomatis" to "Spanduk promo, iklan, dan tautan di luar komik disaring otomatis agar daftar bab tetap berurutan.",
                        "Bab Berbayar Disembunyikan" to "Bab berbayar atau akses awal disembunyikan sementara dan diperiksa kembali otomatis saat sudah terbuka gratis."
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
                    "Your catalog, bookmarks, reading progress, and offline chapters will be cleared so you can start fresh."
                } else {
                    "Semua koleksi, bookmark, progres baca, dan unduhan offline akan dihapus bersih agar kamu bisa memulai dari awal lagi."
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
                text = if (isEn) "Update Saved Readings" else "Perbarui Bacaan Tersimpan",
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
                        "Choose whether to refresh all $totalSavedCount saved titles or filter by site or genre."
                    } else {
                        "Pilih untuk memperbarui semua $totalSavedCount bacaan tersimpan atau filter berdasarkan sumber/genre."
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
                Text(if (isEn) "Update Now" else "Mulai Perbarui")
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

fun formatDurationIndonesian(totalSeconds: Long, isEn: Boolean = false): String {
    if (totalSeconds < 60L) return if (isEn) "${totalSeconds}s" else "${totalSeconds} dtk"
    val mins = totalSeconds / 60L
    val hours = mins / 60L
    val remMins = mins % 60L
    return when {
        hours > 0 -> if (isEn) "${hours}h ${remMins}m" else "${hours}j ${remMins}m"
        else -> if (isEn) "${mins}m" else "${mins} mnt"
    }
}
