package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import com.example.core.NetworkImageLoader
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Full-screen pure-black gallery cover inspector with iOS-smooth spring entrance,
 * pinch-to-zoom (1x..4x), double-tap zoom (1x <-> 2.5x), clamped pan,
 * vertical drag-to-dismiss when unzoomed, and an accessible close button.
 */
@Composable
fun CoverGalleryInspector(
    coverUrl: String,
    title: String,
    sourceUrl: String = "",
    coverRefererUrl: String = "",
    isEn: Boolean = false,
    onDismiss: () -> Unit
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val dismissThresholdPx = with(density) { 120.dp.toPx() }

    LaunchedEffect(context) {
        NetworkImageLoader.ensureInstalled(context)
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var targetScale by remember { mutableFloatStateOf(1f) }
    var targetOffsetX by remember { mutableFloatStateOf(0f) }
    var targetOffsetY by remember { mutableFloatStateOf(0f) }
    var targetDismissY by remember { mutableFloatStateOf(0f) }
    var isGestureActive by remember { mutableStateOf(false) }

    val entranceProgress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            entranceProgress.snapTo(1f)
        } else {
            entranceProgress.animateTo(1f, animationSpec = MotionTokens.iosFluidSpring())
        }
    }

    val animSpecFloat = if (reduceMotion || isGestureActive) snap<Float>() else MotionTokens.iosFluidSpring()
    val scale by animateFloatAsState(targetValue = targetScale, animationSpec = animSpecFloat, label = "coverScale")
    val offsetX by animateFloatAsState(targetValue = targetOffsetX, animationSpec = animSpecFloat, label = "coverOffsetX")
    val offsetY by animateFloatAsState(targetValue = targetOffsetY, animationSpec = animSpecFloat, label = "coverOffsetY")
    val dismissY by animateFloatAsState(targetValue = targetDismissY, animationSpec = animSpecFloat, label = "coverDismissY")

    val dragFade = (1f - (abs(dismissY) / (dismissThresholdPx * 3.2f))).coerceIn(0.32f, 1f)
    val backdropAlpha = (entranceProgress.value * dragFade).coerceIn(0f, 1f)
    val entranceScale = if (reduceMotion) 1f else (0.90f + 0.10f * entranceProgress.value)
    val dismissScale = (1f - (abs(dismissY) / (dismissThresholdPx * 9f)).coerceAtMost(0.12f))

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backdropAlpha))
                .testTag("cover_gallery_inspector")
        ) {
            val containerWidthPx = with(density) { maxWidth.toPx() }
            val containerHeightPx = with(density) { maxHeight.toPx() }

            fun clampOffset(x: Float, y: Float, forScale: Float): Pair<Float, Float> {
                val maxX = ((forScale - 1f) * containerWidthPx / 2f).coerceAtLeast(0f)
                val maxY = ((forScale - 1f) * containerHeightPx / 2f).coerceAtLeast(0f)
                return x.coerceIn(-maxX, maxX) to y.coerceIn(-maxY, maxY)
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(containerWidthPx, containerHeightPx) {
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                            },
                            onDoubleTap = { tapOffset ->
                                haptics.tick()
                                if (targetScale > 1.25f) {
                                    targetScale = 1f
                                    targetOffsetX = 0f
                                    targetOffsetY = 0f
                                    targetDismissY = 0f
                                } else {
                                    val newScale = 2.5f
                                    val centerX = containerWidthPx / 2f
                                    val centerY = containerHeightPx / 2f
                                    val rawX = (centerX - tapOffset.x) * (newScale - 1f)
                                    val rawY = (centerY - tapOffset.y) * (newScale - 1f)
                                    val (clampedX, clampedY) = clampOffset(rawX, rawY, newScale)
                                    targetScale = newScale
                                    targetOffsetX = clampedX
                                    targetOffsetY = clampedY
                                    targetDismissY = 0f
                                }
                            }
                        )
                    }
                    .pointerInput(containerWidthPx, containerHeightPx, touchSlop) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var accPanX = 0f
                            var accPanY = 0f
                            var dragging = false
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount == 0) break

                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    accPanX += panChange.x
                                    accPanY += panChange.y

                                    val crossedSlop = abs(accPanX) > touchSlop || abs(accPanY) > touchSlop
                                    if (pressedCount >= 2 || targetScale > 1.02f || crossedSlop) {
                                        dragging = true
                                        isGestureActive = true
                                    }

                                    if (dragging) {
                                        if (pressedCount >= 2 || targetScale > 1.02f) {
                                            val newScale = (targetScale * zoomChange).coerceIn(1f, 4f)
                                            val (cx, cy) = clampOffset(
                                                targetOffsetX + panChange.x,
                                                targetOffsetY + panChange.y,
                                                newScale
                                            )
                                            targetScale = newScale
                                            targetOffsetX = cx
                                            targetOffsetY = cy
                                            targetDismissY = 0f
                                            event.changes.forEach { it.consume() }
                                        } else if (abs(accPanY) > abs(accPanX) * 0.85f) {
                                            targetDismissY += panChange.y
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                }
                            } finally {
                                isGestureActive = false
                                if (targetScale <= 1.02f) {
                                    targetScale = 1f
                                    targetOffsetX = 0f
                                    targetOffsetY = 0f
                                    if (abs(targetDismissY) > dismissThresholdPx) {
                                        haptics.tick()
                                        scope.launch { onDismiss() }
                                    } else {
                                        targetDismissY = 0f
                                    }
                                } else {
                                    targetDismissY = 0f
                                }
                            }
                        }
                    }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val totalScale = scale * entranceScale * dismissScale
                            scaleX = totalScale
                            scaleY = totalScale
                            translationX = offsetX
                            translationY = offsetY + dismissY
                            alpha = entranceProgress.value
                        }
                        .testTag("cover_inspector_image")
                ) {
                    if (coverUrl.isNotBlank()) {
                        val effectiveReferer = coverRefererUrl.ifBlank { sourceUrl }
                        val request = remember(coverUrl, effectiveReferer) {
                            NetworkImageLoader.buildImageRequest(
                                context = context,
                                imageUrl = coverUrl,
                                sourceOrChapterUrl = effectiveReferer
                            )
                        }
                        SubcomposeAsyncImage(
                            model = request,
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                            loading = {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.5.dp
                                    )
                                }
                            },
                            error = {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoStories,
                                        contentDescription = title,
                                        tint = Color.White.copy(alpha = 0.7f),
                                        modifier = Modifier.size(64.dp)
                                    )
                                }
                            }
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoStories,
                            contentDescription = title,
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(64.dp)
                        )
                    }
                }
            }

            // Floating top-right close button respecting safeDrawing insets and >= 48.dp touch target
            AnimatedVisibility(
                visible = controlsVisible,
                enter = if (reduceMotion) {
                    fadeIn(androidx.compose.animation.core.tween(MotionTokens.REDUCED_MS))
                } else {
                    fadeIn(androidx.compose.animation.core.tween(MotionTokens.QUICK_MS)) +
                        scaleIn(initialScale = 0.85f, animationSpec = MotionTokens.iosSpring())
                },
                exit = if (reduceMotion) {
                    fadeOut(androidx.compose.animation.core.tween(MotionTokens.REDUCED_MS))
                } else {
                    fadeOut(androidx.compose.animation.core.tween(MotionTokens.INSTANT_MS)) +
                        scaleOut(targetScale = 0.85f)
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                val closeInteraction = remember { MutableInteractionSource() }
                Surface(
                    shape = CircleShape,
                    color = Color(0xAA161618),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                    modifier = Modifier.pressScale(closeInteraction, pressedScale = 0.9f)
                ) {
                    IconButton(
                        onClick = {
                            haptics.tick()
                            onDismiss()
                        },
                        interactionSource = closeInteraction,
                        modifier = Modifier.testTag("cover_inspector_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = if (isEn) "Close image preview" else "Tutup pratinjau gambar",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}
