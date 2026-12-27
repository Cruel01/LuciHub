package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ReadingProgress
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Adaptive Continue Reading section:
 * - Single item: renders a full-width editorial featured card with zero dead space.
 * - Multiple items (2+): renders an interactive playing-card stacked deck with 1:1
 *   horizontal swipe physics, dynamic back-card reveal, indicator dots, and an
 *   accessible "Berikutnya" button.
 */
@Composable
fun ContinueReadingDeck(
    progressList: List<ReadingProgress>,
    sourceNameFor: (String) -> String,
    langCode: String,
    onResume: (ReadingProgress) -> Unit,
    modifier: Modifier = Modifier
) {
    if (progressList.isEmpty()) return
    val capped = remember(progressList) { progressList.take(8) }

    AnimatedContent(
        targetState = capped.size == 1,
        transitionSpec = {
            fadeIn(tween(MotionTokens.QUICK_MS)) togetherWith fadeOut(tween(MotionTokens.INSTANT_MS))
        },
        label = "continueDeckMode",
        modifier = modifier.fillMaxWidth()
    ) { isSingle ->
        if (isSingle) {
            val single = capped.first()
            FullWidthContinueCard(
                progress = single,
                sourceName = sourceNameFor(single.manhwaId),
                langCode = langCode,
                onClick = { onResume(single) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            )
        } else {
            StackedContinueCardDeck(
                items = capped,
                sourceNameFor = sourceNameFor,
                langCode = langCode,
                onResume = onResume,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            )
        }
    }
}

@Composable
private fun FullWidthContinueCard(
    progress: ReadingProgress,
    sourceName: String,
    langCode: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val percent = (progress.percentComplete / 100.0).toFloat().coerceIn(0f, 1f)
    Box(modifier = modifier.testTag("continue_full_width_card")) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
            shadowElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .pressScale(interactionSource, pressedScale = 0.98f)
                .clip(RoundedCornerShape(24.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick
                )
                .testTag("continue_card_${progress.manhwaId}")
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 86.dp, height = 118.dp)
            ) {
                ManhwaCoverImage(
                    coverUrl = progress.coverUrl,
                    contentDescription = progress.manhwaTitle,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 16
                )
                if (sourceName.isNotBlank()) {
                    SourceBadgePill(
                        sourceName = sourceName,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50.dp),
                    color = Color(0xD9201C1D),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = "${progress.lastPageIndex + 1}/${progress.totalPages.coerceAtLeast(1)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = progress.manhwaTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = progress.chapterTitle.ifBlank {
                            if (langCode == "en") "Ch. ${progress.chapterNumber.toInt()}" else "Bab ${progress.chapterNumber.toInt()}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = formatDurationIndonesian(progress.readingSeconds),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = { percent },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (langCode == "en") {
                            "Page ${progress.lastPageIndex + 1} of ${progress.totalPages.coerceAtLeast(1)}"
                        } else {
                            "Hal ${progress.lastPageIndex + 1} dari ${progress.totalPages.coerceAtLeast(1)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onClick,
                        shape = RoundedCornerShape(50.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("continue_resume_cta_${progress.manhwaId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (langCode == "en") "Resume" else "Lanjut",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun StackedContinueCardDeck(
    items: List<ReadingProgress>,
    sourceNameFor: (String) -> String,
    langCode: String,
    onResume: (ReadingProgress) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var topIndex by remember(items.size) { mutableIntStateOf(0) }
    val dragX = remember { Animatable(0f) }
    var cardWidthPx by remember { mutableIntStateOf(900) }
    val visibleDepth = items.size.coerceAtMost(3)

    val advanceCard: (Float) -> Unit = { direction ->
        scope.launch {
            val targetX = (cardWidthPx.coerceAtLeast(360) * 1.15f) * direction
            dragX.animateTo(
                targetValue = targetX,
                animationSpec = tween(durationMillis = 190)
            )
            topIndex = (topIndex + 1) % items.size
            dragX.snapTo(0f)
        }
    }

    Column(
        modifier = modifier.testTag("continue_stacked_deck"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(166.dp)
                .onSizeChanged { if (it.width > 0) cardWidthPx = it.width }
                .padding(end = 18.dp, bottom = 10.dp)
        ) {
            val dragFraction = (abs(dragX.value) / (cardWidthPx * 0.45f).coerceAtLeast(1f)).coerceIn(0f, 1f)

            // Draw back-to-front so front card sits crisp on top
            for (depth in (visibleDepth - 1) downTo 0) {
                val itemIdx = (topIndex + depth) % items.size
                val prog = items[itemIdx]
                val isFront = depth == 0

                key(prog.manhwaId) {
                    val baseOffsetX = depth * 12f
                    val baseOffsetY = depth * 6f
                    val baseScale = 1f - depth * 0.045f
                    val baseRotation = depth * 1.9f
                    val baseAlpha = (1f - depth * 0.14f).coerceAtLeast(0.65f)

                    val smoothOffsetX = if (isFront) dragX.value else {
                        (baseOffsetX - dragFraction * 12f) * (cardWidthPx / 360f).coerceIn(0.85f, 1.3f)
                    }
                    val smoothOffsetY = if (isFront) 0f else {
                        (baseOffsetY - dragFraction * 6f) * (cardWidthPx / 360f).coerceIn(0.85f, 1.3f)
                    }
                    val smoothScale = if (isFront) 1f else baseScale + dragFraction * 0.045f
                    val smoothRotation = if (isFront) {
                        (dragX.value / cardWidthPx.coerceAtLeast(1)) * 10f
                    } else {
                        baseRotation - dragFraction * 1.9f
                    }
                    val smoothAlpha = if (isFront) {
                        (1f - dragFraction * 0.22f).coerceIn(0.75f, 1f)
                    } else {
                        (baseAlpha + dragFraction * 0.14f).coerceIn(0.65f, 1f)
                    }

                    val cardModifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = smoothOffsetX
                            translationY = smoothOffsetY
                            scaleX = smoothScale
                            scaleY = smoothScale
                            rotationZ = smoothRotation
                            alpha = smoothAlpha
                        }
                        .then(
                            if (isFront) {
                                Modifier.pointerInput(items.size, topIndex) {
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { _, delta ->
                                            scope.launch {
                                                dragX.snapTo(dragX.value + delta)
                                            }
                                        },
                                        onDragEnd = {
                                            val threshold = cardWidthPx * 0.26f
                                            when {
                                                dragX.value > threshold -> advanceCard(1f)
                                                dragX.value < -threshold -> advanceCard(-1f)
                                                else -> scope.launch {
                                                    dragX.animateTo(0f, MotionTokens.expressiveSpring())
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            scope.launch {
                                                dragX.animateTo(0f, MotionTokens.expressiveSpring())
                                            }
                                        }
                                    )
                                }
                            } else {
                                Modifier
                            }
                        )

                    DeckCardFace(
                        progress = prog,
                        sourceName = sourceNameFor(prog.manhwaId),
                        langCode = langCode,
                        isFront = isFront,
                        onClick = {
                            if (isFront) onResume(prog) else advanceCard(-1f)
                        },
                        modifier = cardModifier
                    )
                }
            }
        }

        // Compact dot indicators + accessible Next card button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items.forEachIndexed { idx, _ ->
                    val active = idx == topIndex
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 20.dp else 6.dp,
                        animationSpec = MotionTokens.snappySpring(),
                        label = "deckDotWidth"
                    )
                    val dotColor by animateColorAsState(
                        targetValue = if (active) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                        },
                        animationSpec = tween(MotionTokens.QUICK_MS),
                        label = "deckDotColor"
                    )
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(dotWidth)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "${topIndex + 1}/${items.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = RoundedCornerShape(50.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50.dp))
                    .clickable { advanceCard(-1f) }
                    .testTag("continue_deck_next_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (langCode == "en") "Next" else "Berikutnya",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = if (langCode == "en") "Next card" else "Kartu berikutnya",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeckCardFace(
    progress: ReadingProgress,
    sourceName: String,
    langCode: String,
    isFront: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val percent = (progress.percentComplete / 100.0).toFloat().coerceIn(0f, 1f)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (isFront) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)
            }
        ),
        shadowElevation = if (isFront) 6.dp else 2.dp,
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .testTag(if (isFront) "continue_card_${progress.manhwaId}" else "continue_deck_back_${progress.manhwaId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 88.dp, height = 124.dp)
            ) {
                ManhwaCoverImage(
                    coverUrl = progress.coverUrl,
                    contentDescription = progress.manhwaTitle,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 16
                )
                if (sourceName.isNotBlank()) {
                    SourceBadgePill(
                        sourceName = sourceName,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = progress.manhwaTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = progress.chapterTitle.ifBlank {
                        if (langCode == "en") "Ch. ${progress.chapterNumber.toInt()}" else "Bab ${progress.chapterNumber.toInt()}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (langCode == "en") {
                            "Pg ${progress.lastPageIndex + 1}/${progress.totalPages.coerceAtLeast(1)}"
                        } else {
                            "Hal ${progress.lastPageIndex + 1}/${progress.totalPages.coerceAtLeast(1)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatDurationIndonesian(progress.readingSeconds),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = { percent },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                )
            }
        }
    }
}
