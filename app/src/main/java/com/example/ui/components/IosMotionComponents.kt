package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import com.example.core.LocalAppStrings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

enum class IosButtonPhase {
    IDLE,
    LOADING,
    SUCCESS
}

@Immutable
data class IosSegmentOption<T>(
    val value: T,
    val label: String,
    val testTag: String? = null
)

private val IosSuccessGreen = Color(0xFF1DB954)

/**
 * Lightweight iOS-style morphing pill action button (IDLE -> LOADING -> SUCCESS checkmark).
 * Maintains >= 48.dp touch target, blocks double taps while loading, and honors LocalReduceMotion.
 */
@Composable
fun IosMorphActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    phase: IosButtonPhase = IosButtonPhase.IDLE,
    icon: ImageVector? = null,
    loadingLabel: String? = null,
    successLabel: String? = null,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    successColor: Color = IosSuccessGreen,
    height: Dp = 48.dp
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val interactionSource = remember { MutableInteractionSource() }

    val targetContainer = when (phase) {
        IosButtonPhase.IDLE -> containerColor
        IosButtonPhase.LOADING -> containerColor.copy(alpha = 0.85f)
        IosButtonPhase.SUCCESS -> successColor
    }
    val targetContent = when (phase) {
        IosButtonPhase.SUCCESS -> Color.White
        else -> contentColor
    }

    val animatedContainer by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "morphBtnContainer"
    )
    val animatedContent by animateColorAsState(
        targetValue = targetContent,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "morphBtnContent"
    )

    val haloAlpha = remember { Animatable(0f) }
    val haloScale = remember { Animatable(0.8f) }
    LaunchedEffect(phase, reduceMotion) {
        if (phase == IosButtonPhase.SUCCESS && !reduceMotion) {
            haloAlpha.snapTo(0.45f)
            haloScale.snapTo(0.85f)
            haloScale.animateTo(1.55f, animationSpec = tween(260))
            haloAlpha.animateTo(0f, animationSpec = tween(200))
        } else {
            haloAlpha.snapTo(0f)
        }
    }

    val isClickable = enabled && phase == IosButtonPhase.IDLE

    Button(
        onClick = {
            haptics.confirm()
            onClick()
        },
        enabled = isClickable,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(50.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = animatedContainer,
            contentColor = animatedContent,
            disabledContainerColor = if (phase != IosButtonPhase.IDLE) animatedContainer else containerColor.copy(alpha = 0.42f),
            disabledContentColor = if (phase != IosButtonPhase.IDLE) animatedContent else contentColor.copy(alpha = 0.65f)
        ),
        modifier = modifier
            .heightIn(min = height)
            .pressScale(interactionSource, pressedScale = 0.96f)
    ) {
        AnimatedContent(
            targetState = phase,
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(tween(MotionTokens.REDUCED_MS)) togetherWith fadeOut(tween(MotionTokens.REDUCED_MS))
                } else {
                    (fadeIn(tween(150)) + scaleIn(initialScale = 0.88f, animationSpec = MotionTokens.iosPopSpring())) togetherWith
                        (fadeOut(tween(110)) + scaleOut(targetScale = 0.92f))
                }
            },
            label = "morphBtnPhase"
        ) { currentPhase ->
            when (currentPhase) {
                IosButtonPhase.IDLE -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (icon != null) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IosButtonPhase.LOADING -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = animatedContent,
                            modifier = Modifier.size(16.dp)
                        )
                        if (!loadingLabel.isNullOrBlank()) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = loadingLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                IosButtonPhase.SUCCESS -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(22.dp)
                                .drawBehind {
                                    if (haloAlpha.value > 0.01f) {
                                        drawCircle(
                                            color = Color.White.copy(alpha = haloAlpha.value),
                                            radius = (size.minDimension / 2f) * haloScale.value
                                        )
                                    }
                                }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (!successLabel.isNullOrBlank()) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = successLabel,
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

/**
 * Tactile iOS-style capsule pill switch with spring-gliding thumb and press elongation.
 * Preserves Role.Switch semantics and minimum 48.dp touch target.
 */
@Composable
fun IosSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    activeTrackColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceVariant
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> activeTrackColor.copy(alpha = 0.45f)
            !enabled -> inactiveTrackColor.copy(alpha = 0.5f)
            checked -> activeTrackColor
            else -> inactiveTrackColor
        },
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "iosSwitchTrack"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) Color.Transparent else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "iosSwitchBorder"
    )

    val thumbWidth by animateDpAsState(
        targetValue = if (isPressed && !reduceMotion && enabled) 30.dp else 26.dp,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "iosSwitchThumbWidth"
    )
    val thumbMaxTravelDp = 52.dp - 6.dp - thumbWidth
    val thumbOffsetPx by animateFloatAsState(
        targetValue = with(LocalDensity.current) {
            if (checked) thumbMaxTravelDp.toPx() else 0f
        },
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "iosSwitchThumbOffset"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = null
            ) {
                haptics.tick()
                onCheckedChange(!checked)
            }
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .width(52.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(50))
                .background(trackColor)
                .border(1.dp, borderColor, RoundedCornerShape(50))
                .padding(horizontal = 3.dp)
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer { translationX = thumbOffsetPx }
                    .width(thumbWidth)
                    .height(26.dp)
                    .shadow(elevation = if (enabled) 2.dp else 0.dp, shape = CircleShape)
                    .background(Color.White, CircleShape)
            )
        }
    }
}

/**
 * Sleek iOS-inspired horizontal slider backed by M3 Slider semantics (preserving testTags,
 * TalkBack progress actions, and valueRange/steps) with custom capsule track & responsive thumb.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceVariant
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isDragged by interactionSource.collectIsDraggedAsState()
    var lastHapticBucket by remember { mutableIntStateOf(value.roundToInt()) }

    val thumbScale by animateFloatAsState(
        targetValue = if ((isPressed || isDragged) && !reduceMotion) 1.18f else 1f,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "iosSliderThumbScale"
    )

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    Slider(
        value = value,
        onValueChange = { next ->
            val bucket = if (steps > 0) {
                (((next - valueRange.start) / span) * (steps + 1)).roundToInt()
            } else {
                next.roundToInt()
            }
            if (bucket != lastHapticBucket) {
                lastHapticBucket = bucket
                haptics.tick()
            }
            onValueChange(next)
        },
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
        interactionSource = interactionSource,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = activeColor,
            inactiveTrackColor = inactiveTrackColor
        ),
        thumb = {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer {
                        scaleX = thumbScale
                        scaleY = thumbScale
                    }
                    .shadow(3.dp, CircleShape)
                    .background(Color.White, CircleShape)
                    .border(
                        width = 1.5.dp,
                        color = activeColor.copy(alpha = if (enabled) 0.55f else 0.25f),
                        shape = CircleShape
                    )
            )
        },
        track = {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(inactiveTrackColor.copy(alpha = 0.85f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(if (enabled) activeColor else activeColor.copy(alpha = 0.4f))
                )
            }
        },
        modifier = modifier
    )
}

/**
 * Continuous sliding-capsule segmented pill control inspired by iOS segmented pickers.
 * Uses GPU translationX inside BoxWithConstraints and preserves >= 48.dp tap height.
 */
@Composable
fun <T> IosSegmentedPill(
    options: List<IosSegmentOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
    indicatorColor: Color = MaterialTheme.colorScheme.surface,
    selectedTextColor: Color = MaterialTheme.colorScheme.onSurface,
    unselectedTextColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (options.isEmpty()) return
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val selectedIndex = options.indexOfFirst { it.value == selectedValue }.coerceAtLeast(0)

    Surface(
        shape = RoundedCornerShape(50.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
        ) {
            val count = options.size.coerceAtLeast(1)
            val segmentWidth = maxWidth / count
            val segmentWidthPx = with(LocalDensity.current) { segmentWidth.toPx() }
            val indicatorOffsetPx by animateFloatAsState(
                targetValue = selectedIndex * segmentWidthPx,
                animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
                label = "iosSegmentOffset"
            )

            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer { translationX = indicatorOffsetPx }
                    .width(segmentWidth)
                    .height(40.dp)
                    .shadow(elevation = 2.dp, shape = RoundedCornerShape(50.dp))
                    .background(indicatorColor, RoundedCornerShape(50.dp))
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEach { option ->
                    val isSelected = option.value == selectedValue
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) selectedTextColor else unselectedTextColor,
                        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
                        label = "iosSegmentText"
                    )
                    val interactionSource = remember { MutableInteractionSource() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .semantics { selected = isSelected }
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null
                            ) {
                                if (!isSelected) {
                                    haptics.tick()
                                    onSelect(option.value)
                                }
                            }
                            .pressScale(interactionSource, pressedScale = 0.96f)
                            .then(
                                if (option.testTag != null) Modifier.testTag(option.testTag) else Modifier
                            )
                            .padding(horizontal = 6.dp)
                    ) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tactile expandable card with rotating circular '+' action indicator and smooth vertical reveal.
 */
@Composable
fun IosExpandableCard(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    subtitle: String? = null,
    headerTestTag: String? = null,
    contentTestTag: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
    content: @Composable ColumnScope.() -> Unit
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 45f else 0f,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "expandPlusRotate"
    )
    val circleBg by animateColorAsState(
        targetValue = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "expandPlusBg"
    )
    val circleTint by animateColorAsState(
        targetValue = if (expanded) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "expandPlusTint"
    )

    val g = com.example.ui.theme.LuciHubTheme.gradients
    val useGradient = containerColor == MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (useGradient) Color.Transparent else containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, if (useGradient) g.cardBorder else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (useGradient) Modifier.background(g.cardSurface, RoundedCornerShape(18.dp))
                else Modifier
            )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable(interactionSource = interactionSource, indication = null) {
                        haptics.tick()
                        onToggle()
                    }
                    .pressScale(interactionSource, pressedScale = 0.985f)
                    .then(if (headerTestTag != null) Modifier.testTag(headerTestTag) else Modifier)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(circleBg)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), CircleShape)
                ) {
                    val isEn = LocalAppStrings.current.langCode == "en"
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = if (isEn) {
                            if (expanded) "Collapse" else "Expand"
                        } else {
                            if (expanded) "Tutup" else "Buka"
                        },
                        tint = circleTint,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { rotationZ = rotation }
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = if (reduceMotion) fadeIn(tween(MotionTokens.REDUCED_MS)) else expandVertically(MotionTokens.iosFluidSpring()) + fadeIn(tween(180)),
                exit = if (reduceMotion) fadeOut(tween(MotionTokens.REDUCED_MS)) else shrinkVertically(MotionTokens.iosSpring()) + fadeOut(tween(130))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (contentTestTag != null) Modifier.testTag(contentTestTag) else Modifier)
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * Circular iOS-style icon action button with guaranteed >= 48.dp touch target,
 * crisp color morph, and toggle pop spring.
 */
@Composable
fun IosCircularIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    inactiveContainerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    activeTint: Color = MaterialTheme.colorScheme.primary,
    inactiveTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    visualSize: Dp = 38.dp,
    iconSize: Dp = 20.dp
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val popScale = rememberTogglePopScale(active = active)

    val bg by animateColorAsState(
        targetValue = if (active) activeContainerColor else inactiveContainerColor,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "iosCircleBg"
    )
    val tint by animateColorAsState(
        targetValue = if (active) activeTint else inactiveTint,
        animationSpec = MotionTokens.adaptiveSpring(reduceMotion),
        label = "iosCircleTint"
    )

    IconButton(
        onClick = {
            haptics.tick()
            onClick()
        },
        interactionSource = interactionSource,
        modifier = modifier.pressScale(interactionSource, pressedScale = 0.92f)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(visualSize)
                .clip(CircleShape)
                .background(bg)
                .graphicsLayer {
                    scaleX = popScale
                    scaleY = popScale
                }
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}
