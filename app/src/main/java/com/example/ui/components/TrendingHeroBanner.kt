package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.LocalAppStrings
import com.example.data.model.ManhwaItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Luacomic-inspired auto-sliding trending poster banner that keeps the time-based
 * greeting visible while rotating featured manhwa every 3 seconds.
 * Pauses automatically while the user drags/interacts with the carousel.
 */
@Composable
fun TrendingHeroBanner(
    trendingItems: List<ManhwaItem>,
    onOpenDetail: (String) -> Unit,
    onOpenExplorer: () -> Unit,
    modifier: Modifier = Modifier,
    autoSlideIntervalMs: Long = 3000L
) {
    val strings = LocalAppStrings.current
    val slides = remember(trendingItems) {
        val withCovers = trendingItems.filter { it.coverUrl.isNotBlank() }
        (if (withCovers.isNotEmpty()) withCovers else trendingItems).take(6)
    }

    if (slides.isEmpty()) {
        EmptyLibraryHeroBanner(
            greeting = strings.bannerTeaser,
            headline = strings.bannerHeadline,
            ctaLabel = strings.bannerCtaSync,
            isEn = strings.langCode == "en",
            onOpenExplorer = onOpenExplorer,
            modifier = modifier
        )
        return
    }

    val reduceMotion = LocalReduceMotion.current
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { slides.size })
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(slides.size, autoSlideIntervalMs, reduceMotion) {
        if (slides.size <= 1 || reduceMotion) return@LaunchedEffect
        while (isActive) {
            delay(autoSlideIntervalMs)
            if (!isDragged && !pagerState.isScrollInProgress) {
                val next = (pagerState.currentPage + 1) % slides.size
                pagerState.animateScrollToPage(
                    page = next,
                    animationSpec = tween(durationMillis = 480)
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .height(188.dp)
            .clip(RoundedCornerShape(26.dp))
            .testTag("home_trending_hero_banner")
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { pageIdx ->
            val item = slides[pageIdx]
            TrendingBannerSlide(
                item = item,
                langCode = strings.langCode,
                onOpenDetail = { onOpenDetail(item.id) },
                onOpenExplorer = onOpenExplorer
            )
        }

        // Persistent greeting + trending pill anchored at top-left while posters slide underneath
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.bannerTeaser,
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFFF6D9BF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = Color(0xB3192021),
                border = BorderStroke(0.75.dp, Color(0x40FFFFFF))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (strings.langCode == "en") "Trending" else "Populer",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                }
            }
        }

        // Bottom controls: sleek pager indicator dots tucked cleanly under the spotlight cover
        if (slides.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 22.dp, bottom = 14.dp)
                    .testTag("home_trending_indicators")
            ) {
                repeat(slides.size) { idx ->
                    val active = pagerState.currentPage == idx
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 18.dp else 6.dp,
                        animationSpec = if (reduceMotion) snap() else tween(200),
                        label = "hero_dot_w"
                    )
                    val dotColor by animateColorAsState(
                        targetValue = if (active) MaterialTheme.colorScheme.primary else Color(0x80FFFFFF),
                        animationSpec = if (reduceMotion) snap() else tween(200),
                        label = "hero_dot_c"
                    )
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(dotWidth)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun TrendingBannerSlide(
    item: ManhwaItem,
    langCode: String,
    onOpenDetail: () -> Unit,
    onOpenExplorer: () -> Unit
) {
    val strings = LocalAppStrings.current
    val genres = item.effectiveGenres().take(2).joinToString(" · ")
    val chapterMeta = if (item.totalChapters > 0L) {
        if (langCode == "en") "${item.totalChapters} Ch" else "${item.totalChapters} Bab"
    } else ""
    val metaLine = listOf(genres, chapterMeta).filter { it.isNotBlank() }.joinToString(" · ")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onOpenDetail)
    ) {
        // Soft dimmed backdrop poster + layered gradient scrim (zero software blur overhead on older Android GPUs)
        val effectiveReferer = item.coverRefererUrl.ifBlank { item.sourceUrls.firstOrNull().orEmpty() }
        ManhwaCoverImage(
            coverUrl = item.coverUrl,
            contentDescription = item.title,
            cornerRadius = 0,
            refererUrl = effectiveReferer,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.44f }
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xEB151819),
                            Color(0xC2151819),
                            Color(0x75151819)
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0x66151819),
                            Color.Transparent,
                            Color(0xAA151819)
                        )
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 18.dp, end = 16.dp, top = 40.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (metaLine.isNotBlank()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFDDE2E2),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val readInteraction = remember { MutableInteractionSource() }
                    val exploreInteraction = remember { MutableInteractionSource() }
                    val haptics = rememberIosHaptic()
                    Button(
                        onClick = {
                            haptics.tick()
                            onOpenDetail()
                        },
                        interactionSource = readInteraction,
                        shape = RoundedCornerShape(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(40.dp)
                            .pressScale(readInteraction, pressedScale = 0.95f)
                            .testTag("home_trending_read_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (langCode == "en") "Read" else "Baca",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = Color(0xB3192021),
                        border = BorderStroke(0.75.dp, Color(0x45FFFFFF)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(40.dp)
                            .pressScale(exploreInteraction, pressedScale = 0.95f)
                            .clip(RoundedCornerShape(50.dp))
                            .clickable(
                                interactionSource = exploreInteraction,
                                indication = androidx.compose.foundation.LocalIndication.current,
                                onClick = {
                                    haptics.tick()
                                    onOpenExplorer()
                                }
                            )
                            .testTag("home_explore_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Explore,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = strings.bannerCtaSync,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Crisp tilted spotlight poster on the right
            Surface(
                shape = RoundedCornerShape(14.dp),
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, Color(0x45FFFFFF)),
                modifier = Modifier
                    .width(82.dp)
                    .height(116.dp)
                    .rotate(2.5f)
            ) {
                ManhwaCoverImage(
                    coverUrl = item.coverUrl,
                    contentDescription = item.title,
                    cornerRadius = 14,
                    refererUrl = effectiveReferer,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryHeroBanner(
    greeting: String,
    headline: String,
    ctaLabel: String,
    isEn: Boolean = true,
    onOpenExplorer: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .height(158.dp)
            .clip(RoundedCornerShape(26.dp))
            .clickable { onOpenExplorer() }
            .testTag("home_trending_hero_banner")
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_lucihub_reading_banner_1798085016018),
            contentDescription = if (isEn) "LuciHub reading banner" else "Banner membaca LuciHub",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xD9192628),
                            Color(0x55192628),
                            Color.Transparent
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFF6D9BF)
                )
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
            }
            val emptyExploreInteraction = remember { MutableInteractionSource() }
            val emptyHaptics = rememberIosHaptic()
            Button(
                onClick = {
                    emptyHaptics.tick()
                    onOpenExplorer()
                },
                interactionSource = emptyExploreInteraction,
                shape = RoundedCornerShape(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                modifier = Modifier
                    .height(44.dp)
                    .pressScale(emptyExploreInteraction, pressedScale = 0.95f)
                    .testTag("home_explore_chip")
            ) {
                Icon(
                    Icons.Rounded.Explore,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = ctaLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
            }
        }
    }
}
