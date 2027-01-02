package com.example.ui.components

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/**
 * Global reduce-motion flag driven by Android system animator scale == 0f
 * OR the user's explicit Settings toggle ("Animasi Ringan / Kurangi Gerak").
 */
val LocalReduceMotion = compositionLocalOf { false }

fun isSystemReduceMotionEnabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1.0f
    ) == 0f
}.getOrDefault(false)

/**
 * Tracks system ANIMATOR_DURATION_SCALE == 0f using lifecycle ON_RESUME refresh
 * and a ContentObserver cleaned up on dispose. Drives only LocalReduceMotion state
 * without introducing a second Compose animation duration scaler.
 */
@Composable
fun rememberSystemReduceMotion(context: Context): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    val appContext = remember(context) { context.applicationContext ?: context }
    var reduceMotion by remember(appContext) {
        mutableStateOf(isSystemReduceMotionEnabled(appContext))
    }

    DisposableEffect(appContext, lifecycleOwner) {
        val resolver = appContext.contentResolver
        val refresh: () -> Unit = {
            val latest = isSystemReduceMotionEnabled(appContext)
            if (latest != reduceMotion) {
                reduceMotion = latest
            }
        }
        val uri = runCatching {
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        }.getOrNull()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refresh()
            }
        }
        if (uri != null) {
            runCatching { resolver.registerContentObserver(uri, false, observer) }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        refresh()

        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    return reduceMotion
}

/**
 * Centralized, lightweight iOS-inspired motion tokens for LuciHub.
 * Uses GPU-composited graphicsLayer transforms, critically damped springs,
 * and zero heavy real-time blurs so animations stay smooth at 60fps on all devices.
 */
object MotionTokens {
    const val INSTANT_MS = 130
    const val QUICK_MS = 190
    const val STANDARD_MS = 230
    const val EMPHASIZED_MS = 260
    const val REDUCED_MS = 80
    const val STAGGER_STEP_MS = 32L
    const val MAX_STAGGER_INDEX = 5

    /** Standard iOS smooth-and-fast spring (crisp settle, minimal overshoot). */
    fun <T> iosSpring() = spring<T>(
        dampingRatio = 0.86f,
        stiffness = 460f
    )

    /** Slightly softer fluid spring for layered sheets, sliding pills, and push transitions. */
    fun <T> iosFluidSpring() = spring<T>(
        dampingRatio = 0.88f,
        stiffness = 380f
    )

    /** Crisp tactile spring bounce for circular toggles, favorites, and confirmation icons. */
    fun <T> iosPopSpring() = spring<T>(
        dampingRatio = 0.58f,
        stiffness = 500f
    )

    fun <T> snappySpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun <T> expressiveSpring() = iosFluidSpring<T>()

    fun <T> popSpring() = iosPopSpring<T>()

    fun <T> adaptiveSpring(reduceMotion: Boolean) = if (reduceMotion) snap<T>() else iosSpring<T>()

    fun progressAnimationSpec(reduceMotion: Boolean): AnimationSpec<Float> =
        if (reduceMotion) snap() else tween(durationMillis = QUICK_MS, easing = FastOutSlowInEasing)

    fun statusFadeTransition(reduceMotion: Boolean): ContentTransform =
        if (reduceMotion) {
            fadeIn(tween(REDUCED_MS)) togetherWith fadeOut(tween(REDUCED_MS))
        } else {
            fadeIn(tween(INSTANT_MS, easing = FastOutSlowInEasing)) togetherWith
                fadeOut(tween(INSTANT_MS, easing = FastOutSlowInEasing))
        }

    fun tabTransition(forward: Boolean, reduceMotion: Boolean = false): ContentTransform {
        if (reduceMotion) {
            return fadeIn(tween(REDUCED_MS)) togetherWith fadeOut(tween(REDUCED_MS))
        }
        val enter = fadeIn(tween(QUICK_MS, easing = FastOutSlowInEasing)) +
            slideInHorizontally(iosSpring()) { width ->
                if (forward) width / 14 else -width / 14
            }
        val exit = fadeOut(tween(INSTANT_MS, easing = FastOutSlowInEasing)) +
            slideOutHorizontally(iosSpring()) { width ->
                if (forward) -width / 18 else width / 18
            }
        return enter togetherWith exit
    }

    /** iOS layered horizontal push transition (incoming full-width slide + subtle parallax exit). */
    fun iosPushTransition(reduceMotion: Boolean = false): ContentTransform {
        if (reduceMotion) {
            return fadeIn(tween(REDUCED_MS)) togetherWith fadeOut(tween(REDUCED_MS))
        }
        val enter = slideInHorizontally(iosFluidSpring()) { it } +
            fadeIn(tween(QUICK_MS, easing = FastOutSlowInEasing))
        val exit = slideOutHorizontally(iosFluidSpring()) { -it / 4 } +
            fadeOut(tween(INSTANT_MS, easing = FastOutSlowInEasing))
        return enter togetherWith exit
    }

    /** iOS layered horizontal pop transition (previous screen glides back from parallax). */
    fun iosPopTransition(reduceMotion: Boolean = false): ContentTransform {
        if (reduceMotion) {
            return fadeIn(tween(REDUCED_MS)) togetherWith fadeOut(tween(REDUCED_MS))
        }
        val enter = slideInHorizontally(iosFluidSpring()) { -it / 4 } +
            fadeIn(tween(QUICK_MS, easing = FastOutSlowInEasing))
        val exit = slideOutHorizontally(iosFluidSpring()) { it } +
            fadeOut(tween(INSTANT_MS, easing = FastOutSlowInEasing))
        return enter togetherWith exit
    }

    fun modalEnterTransition(reduceMotion: Boolean = false) = if (reduceMotion) {
        fadeIn(tween(REDUCED_MS))
    } else {
        fadeIn(tween(STANDARD_MS, easing = FastOutSlowInEasing)) +
            scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(EMPHASIZED_MS, easing = FastOutSlowInEasing)
            ) +
            slideInVertically(iosFluidSpring()) { it / 14 }
    }

    fun modalExitTransition(reduceMotion: Boolean = false) = if (reduceMotion) {
        fadeOut(tween(REDUCED_MS))
    } else {
        fadeOut(tween(INSTANT_MS, easing = FastOutSlowInEasing)) +
            slideOutVertically(tween(QUICK_MS, easing = FastOutSlowInEasing)) { it / 16 }
    }

    fun readerOverlayEnterTop(reduceMotion: Boolean = false) = if (reduceMotion) {
        fadeIn(tween(REDUCED_MS))
    } else {
        slideInVertically(iosSpring()) { -it } + fadeIn(tween(INSTANT_MS))
    }

    fun readerOverlayExitTop(reduceMotion: Boolean = false) = if (reduceMotion) {
        fadeOut(tween(REDUCED_MS))
    } else {
        slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { -it } + fadeOut(tween(120))
    }

    fun readerOverlayEnterBottom(reduceMotion: Boolean = false) = if (reduceMotion) {
        fadeIn(tween(REDUCED_MS))
    } else {
        slideInVertically(iosSpring()) { it } + fadeIn(tween(INSTANT_MS))
    }

    fun readerOverlayExitBottom(reduceMotion: Boolean = false) = if (reduceMotion) {
        fadeOut(tween(REDUCED_MS))
    } else {
        slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(120))
    }
}

/**
 * Lightweight haptic controller for tactile iOS-like responses on primary interactions.
 */
class IosHapticController(private val haptic: HapticFeedback) {
    fun tick() {
        runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }

    fun confirm() {
        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    }
}

@Composable
fun rememberIosHaptic(): IosHapticController {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) { IosHapticController(haptic) }
}

/**
 * Subtle staggered fade + vertical settle for the first few visible cards on screen.
 * Items beyond [MotionTokens.MAX_STAGGER_INDEX], or when [LocalReduceMotion] is true,
 * render immediately with zero animation overhead.
 */
fun Modifier.staggeredEntrance(
    index: Int,
    enabled: Boolean = true,
    key: Any = index
): Modifier = composed {
    val reduceMotion = LocalReduceMotion.current
    if (!enabled || reduceMotion || index > MotionTokens.MAX_STAGGER_INDEX) {
        return@composed this
    }
    val offsetYPx = with(LocalDensity.current) { 12.dp.toPx() }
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
    val reduceMotion = LocalReduceMotion.current
    if (reduceMotion) return@composed this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = MotionTokens.iosSpring(),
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
    val reduceMotion = LocalReduceMotion.current
    val scale = remember { Animatable(1f) }
    val initialized = remember { mutableStateOf(false) }
    LaunchedEffect(active, reduceMotion) {
        if (reduceMotion) {
            scale.snapTo(1f)
            return@LaunchedEffect
        }
        if (!initialized.value) {
            initialized.value = true
            return@LaunchedEffect
        }
        scale.snapTo(if (active) 0.86f else 0.92f)
        scale.animateTo(peakScale, animationSpec = tween(85, easing = FastOutSlowInEasing))
        scale.animateTo(1f, animationSpec = MotionTokens.iosPopSpring())
    }
    return if (reduceMotion) 1f else scale.value
}
