package com.example.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Centralized, balanced-expressive motion tokens for LuciHub.
 * Uses GPU-composited graphicsLayer transforms and short durations so animations feel
 * lively and cohesive while staying crisp at 60fps and gentle on battery.
 */
object MotionTokens {
    const val INSTANT_MS = 140
    const val QUICK_MS = 190
    const val STANDARD_MS = 230
    const val EMPHASIZED_MS = 260
    const val STAGGER_STEP_MS = 38L
    const val MAX_STAGGER_INDEX = 5

    fun <T> snappySpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun <T> expressiveSpring() = spring<T>(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMediumLow
    )

    fun <T> popSpring() = spring<T>(
        dampingRatio = 0.45f,
        stiffness = Spring.StiffnessMedium
    )

    fun tabTransition(forward: Boolean): ContentTransform {
        val enter = fadeIn(tween(QUICK_MS, easing = FastOutSlowInEasing)) +
            slideInHorizontally(tween(QUICK_MS, easing = FastOutSlowInEasing)) { width ->
                if (forward) width / 18 else -width / 18
            }
        val exit = fadeOut(tween(INSTANT_MS, easing = FastOutSlowInEasing)) +
            slideOutHorizontally(tween(INSTANT_MS, easing = FastOutSlowInEasing)) { width ->
                if (forward) -width / 24 else width / 24
            }
        return enter togetherWith exit
    }

    fun modalEnterTransition() = fadeIn(tween(STANDARD_MS, easing = FastOutSlowInEasing)) +
        scaleIn(
            initialScale = 0.96f,
            animationSpec = tween(EMPHASIZED_MS, easing = FastOutSlowInEasing)
        ) +
        slideInVertically(tween(STANDARD_MS, easing = FastOutSlowInEasing)) { it / 16 }

    fun modalExitTransition() = fadeOut(tween(INSTANT_MS, easing = FastOutSlowInEasing)) +
        slideOutVertically(tween(QUICK_MS, easing = FastOutSlowInEasing)) { it / 18 }

    fun readerOverlayEnterTop() = slideInVertically(
        animationSpec = tween(INSTANT_MS, easing = FastOutSlowInEasing)
    ) { -it } + fadeIn(tween(INSTANT_MS))

    fun readerOverlayExitTop() = slideOutVertically(
        animationSpec = tween(120, easing = FastOutSlowInEasing)
    ) { -it } + fadeOut(tween(120))

    fun readerOverlayEnterBottom() = slideInVertically(
        animationSpec = tween(INSTANT_MS, easing = FastOutSlowInEasing)
    ) { it } + fadeIn(tween(INSTANT_MS))

    fun readerOverlayExitBottom() = slideOutVertically(
        animationSpec = tween(120, easing = FastOutSlowInEasing)
    ) { it } + fadeOut(tween(120))
}

/**
 * Subtle staggered fade + vertical settle for the first few visible cards on screen.
 * Items beyond [MotionTokens.MAX_STAGGER_INDEX] render immediately with zero animation overhead.
 */
fun Modifier.staggeredEntrance(
    index: Int,
    enabled: Boolean = true,
    key: Any = index
): Modifier = composed {
    if (!enabled || index > MotionTokens.MAX_STAGGER_INDEX) {
        return@composed this
    }
    val offsetYPx = with(LocalDensity.current) { 14.dp.toPx() }
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        if (index > 0) {
            delay(index * MotionTokens.STAGGER_STEP_MS)
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = MotionTokens.STANDARD_MS,
                easing = FastOutSlowInEasing
            )
        )
    }
    graphicsLayer {
        val v = progress.value
        alpha = v
        translationY = (1f - v) * offsetYPx
    }
}

/**
 * Gentle GPU-composited tactile scale feedback when an interactive control is pressed.
 */
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = MotionTokens.snappySpring(),
        label = "pressScale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Remembers an expressive spring bounce multiplier triggered whenever [active] toggles.
 */
@Composable
fun rememberTogglePopScale(
    active: Boolean,
    peakScale: Float = 1.22f
): Float {
    val scale = remember { Animatable(1f) }
    val initialized = remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!initialized.value) {
            initialized.value = true
            return@LaunchedEffect
        }
        scale.snapTo(if (active) 0.86f else 0.92f)
        scale.animateTo(peakScale, animationSpec = tween(90, easing = FastOutSlowInEasing))
        scale.animateTo(1f, animationSpec = MotionTokens.popSpring())
    }
    return scale.value
}
