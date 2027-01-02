package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.model.ReadingProgress
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/**
 * Adaptive Continue Reading section:
 * - Single item: renders a full-width editorial featured card with zero dead space.
 * - Multiple items (2+): renders a compact, two-sided physical stacked card deck where upcoming
 *   cards peek behind on the right and already-passed cards stack behind on the left, supporting
 *   free horizontal drag/fling with subtle tilt and peel arc.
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
            LayeredContinueCardDeck(
                items = capped,
                sourceNameFor = sourceNameFor,
                langCode = langCode,
                onResume = onResume,
                modifier = Modifier.fillMaxWidth()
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
    val g = com.example.ui.theme.LuciHubTheme.gradients
    Box(modifier = modifier.testTag("continue_full_width_card")) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, g.heroCardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .pressScale(interactionSource, pressedScale = 0.98f)
                .clip(RoundedCornerShape(24.dp))
                .background(g.heroCardSurface, RoundedCornerShape(24.dp))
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
                    cornerRadius = 16,
                    refererUrl = progress.coverRefererUrl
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
                        text = formatDurationIndonesian(progress.readingSeconds, isEn = langCode == "en"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(g.progressTrack)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(percent)
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(g.progressFill)
                    )
                }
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
                            containerColor = Color.Transparent,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .background(g.accentFill, RoundedCornerShape(50.dp))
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

internal data class DeckCardTransform(
    val translationXDp: Float,
    val scale: Float,
    val alpha: Float,
    val rotationZDeg: Float,
    val zIndex: Float,
    val visible: Boolean,
    val elevationDp: Float
)

/**
 * Pure geometry for the two-sided stacked Continue Reading card deck.
 * - delta == 0f: active front card centered at full size.
 * - delta > 0f: upcoming cards peeking behind on the right edge.
 * - delta < 0f: passed cards stacked behind on the left edge.
 * Compensates for scale shrinkage so the visible peek stays crisp across phone/tablet widths.
 */
internal fun computeDeckCardTransform(
    delta: Float,
    cardWidthDp: Float,
    reduceMotion: Boolean
): DeckCardTransform {
    val absDelta = delta.absoluteValue
    if (absDelta > 2.35f) {
        return DeckCardTransform(
            translationXDp = 0f,
            scale = 0.80f,
            alpha = 0f,
            rotationZDeg = 0f,
            zIndex = 0f,
            visible = false,
            elevationDp = 0f
        )
    }

    val dir = delta.sign
    val peekLayer1 = (cardWidthDp * 0.044f).coerceIn(11f, 16f)
    val peekLayer2 = (cardWidthDp * 0.078f).coerceIn(20f, 28f)

    val scale = when {
        absDelta <= 1f -> 1f - 0.08f * absDelta
        absDelta <= 2f -> 0.92f - 0.08f * (absDelta - 1f)
        else -> (0.84f - 0.04f * (absDelta - 2f)).coerceAtLeast(0.78f)
    }
    val alpha = when {
        absDelta <= 1f -> 1f - 0.14f * absDelta
        absDelta <= 2f -> 0.86f - 0.24f * (absDelta - 1f)
        else -> (0.62f * (1f - (absDelta - 2f) / 0.35f)).coerceIn(0f, 0.62f)
    }
    val desiredPeekDp = when {
        absDelta <= 1f -> peekLayer1 * absDelta
        absDelta <= 2f -> peekLayer1 + (peekLayer2 - peekLayer1) * (absDelta - 1f)
        else -> peekLayer2 + 6f * (absDelta - 2f)
    }
    // Compensate half of the horizontal shrinkage from scaling so the stack edge visibly peeks out
    val halfWidthShrinkDp = (cardWidthDp * (1f - scale)) / 2f
    // Subtle outward peel arc while actively transitioning between front (0) and layer 1 (1)
    val peelArcDp = if (!reduceMotion && absDelta < 1f) {
        sin(absDelta * PI).toFloat() * (cardWidthDp * 0.11f).coerceIn(24f, 42f)
    } else 0f

    val rotationZ = if (!reduceMotion && absDelta < 1.6f) {
        if (absDelta <= 1f) {
            val peelTilt = sin(absDelta * PI).toFloat() * 4.2f
            dir * (peelTilt + absDelta * 1.1f)
        } else {
            val settleFade = 1f - ((absDelta - 1f) / 0.6f).coerceIn(0f, 1f)
            dir * 1.1f * settleFade
        }
    } else 0f

    val zIndex = when {
        absDelta < 0.5f -> 10f - absDelta
        absDelta <= 1.5f -> 6f - absDelta
        else -> 3f - absDelta.coerceAtMost(2.5f)
    }
    val elevationDp = when {
        absDelta < 0.5f -> 6f
        absDelta < 1.5f -> 3f
        else -> 1f
    }

    return DeckCardTransform(
        translationXDp = dir * (halfWidthShrinkDp + desiredPeekDp + peelArcDp),
        scale = scale,
        alpha = alpha,
        rotationZDeg = rotationZ,
        zIndex = zIndex,
        visible = alpha > 0.02f,
        elevationDp = elevationDp
    )
}

@Composable
private fun LayeredContinueCardDeck(
    items: List<ReadingProgress>,
    sourceNameFor: (String) -> String,
    langCode: String,
    onResume: (ReadingProgress) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val lastIndex = (items.size - 1).coerceAtLeast(0)
    val position = remember { Animatable(0f) }

    LaunchedEffect(lastIndex) {
        position.updateBounds(lowerBound = -0.35f, upperBound = lastIndex + 0.35f)
        if (position.value > lastIndex.toFloat()) {
            position.snapTo(lastIndex.toFloat())
        }
    }

    val currentIndex by remember(lastIndex) {
        derivedStateOf { position.value.roundToInt().coerceIn(0, lastIndex) }
    }

    fun settleTo(targetPage: Int, notifyHaptic: Boolean = false) {
        val clamped = targetPage.coerceIn(0, lastIndex)
        if (notifyHaptic && clamped != currentIndex) haptics.tick()
        scope.launch {
            if (reduceMotion) {
                position.snapTo(clamped.toFloat())
            } else {
                position.animateTo(
                    targetValue = clamped.toFloat(),
                    animationSpec = MotionTokens.iosFluidSpring()
                )
            }
        }
    }

    Column(
        modifier = modifier.testTag("continue_stacked_deck"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val horizontalInset = when {
                maxWidth > 540.dp -> ((maxWidth - 420.dp) / 2f).coerceAtLeast(48.dp)
                maxWidth < 380.dp -> 34.dp
                else -> 38.dp
            }
            val cardWidth = (maxWidth - horizontalInset * 2f).coerceAtLeast(220.dp)
            val cardWidthDp = cardWidth.value
            val cardWidthPx = with(density) { cardWidth.toPx() }.coerceAtLeast(1f)
            val velocityTracker = remember { VelocityTracker() }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .testTag("continue_pager")
                    .pointerInput(lastIndex, cardWidthPx, reduceMotion) {
                        var dragStartPage = 0
                        var dragPosition = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragPosition = position.value
                                dragStartPage = dragPosition.roundToInt().coerceIn(0, lastIndex)
                                velocityTracker.resetTracking()
                                scope.launch { position.stop() }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val rawDelta = -dragAmount / cardWidthPx
                                val dampedDelta = if (
                                    (dragPosition < 0f && rawDelta < 0f) ||
                                    (dragPosition > lastIndex.toFloat() && rawDelta > 0f)
                                ) {
                                    rawDelta * 0.28f
                                } else {
                                    rawDelta
                                }
                                dragPosition = (dragPosition + dampedDelta).coerceIn(-0.32f, lastIndex + 0.32f)
                                val snapTarget = dragPosition
                                scope.launch { position.snapTo(snapTarget) }
                            },
                            onDragCancel = {
                                settleTo(dragPosition.roundToInt())
                            },
                            onDragEnd = {
                                val velocityX = velocityTracker.calculateVelocity().x
                                val cur = dragPosition
                                val travel = cur - dragStartPage
                                val target = when {
                                    velocityX < -650f -> maxOf(dragStartPage + 1, cur.roundToInt())
                                    velocityX > 650f -> minOf(dragStartPage - 1, cur.roundToInt())
                                    travel >= 0.28f -> kotlin.math.ceil(cur).toInt()
                                    travel <= -0.28f -> kotlin.math.floor(cur).toInt()
                                    else -> dragStartPage
                                }.coerceIn(0, lastIndex)
                                settleTo(target, notifyHaptic = true)
                            }
                        )
                    }
            ) {
                items.forEachIndexed { idx, prog ->
                    val delta = idx - position.value
                    val t = computeDeckCardTransform(
                        delta = delta,
                        cardWidthDp = cardWidthDp,
                        reduceMotion = reduceMotion
                    )
                    if (!t.visible) return@forEachIndexed
                    val isFront = idx == currentIndex

                    DeckCardFace(
                        progress = prog,
                        sourceName = sourceNameFor(prog.manhwaId),
                        langCode = langCode,
                        isFront = isFront,
                        elevationDp = t.elevationDp,
                        onClick = {
                            if (isFront) {
                                onResume(prog)
                            } else {
                                settleTo(idx, notifyHaptic = true)
                            }
                        },
                        modifier = Modifier
                            .width(cardWidth)
                            .height(156.dp)
                            .zIndex(t.zIndex)
                            .graphicsLayer {
                                translationX = with(density) { t.translationXDp.dp.toPx() }
                                scaleX = t.scale
                                scaleY = t.scale
                                alpha = t.alpha
                                rotationZ = t.rotationZDeg
                            }
                    )
                }
            }
        }

        // Centered dot indicators + page count (e.g. 1/2)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("continue_deck_indicator_row"),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { idx, _ ->
                val active = idx == currentIndex
                val dotWidth by animateDpAsState(
                    targetValue = if (active) 20.dp else 6.dp,
                    animationSpec = if (reduceMotion) snap() else MotionTokens.snappySpring(),
                    label = "deckDotWidth"
                )
                val dotColor by animateColorAsState(
                    targetValue = if (active) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                    },
                    animationSpec = tween(if (reduceMotion) 0 else MotionTokens.QUICK_MS),
                    label = "deckDotColor"
                )
                val g = com.example.ui.theme.LuciHubTheme.gradients
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .height(6.dp)
                        .width(dotWidth)
                        .clip(CircleShape)
                        .then(
                            if (active) Modifier.background(g.progressFill)
                            else Modifier.background(dotColor)
                        )
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "${currentIndex + 1}/${items.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeckCardFace(
    progress: ReadingProgress,
    sourceName: String,
    langCode: String,
    isFront: Boolean,
    elevationDp: Float = if (isFront) 6f else 2f,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val percent = (progress.percentComplete / 100.0).toFloat().coerceIn(0f, 1f)
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberIosHaptic()
    val g = com.example.ui.theme.LuciHubTheme.gradients
    val cardShape = RoundedCornerShape(24.dp)
    Surface(
        shape = cardShape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isFront) g.heroCardBorder else g.backCardBorder
        ),
        modifier = modifier
            .pressScale(interactionSource, pressedScale = 0.975f)
            .graphicsLayer {
                shadowElevation = elevationDp.dp.toPx()
                shape = cardShape
                clip = false
            }
            .clip(cardShape)
            .background(if (isFront) g.heroCardSurface else g.backCardSurface, cardShape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple()
            ) {
                haptics.tick()
                onClick()
            }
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
                    cornerRadius = 16,
                    refererUrl = progress.coverRefererUrl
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
                        text = formatDurationIndonesian(progress.readingSeconds, isEn = langCode == "en"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(g.progressTrack)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(percent)
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(g.progressFill)
                    )
                }
            }
        }
    }
}
