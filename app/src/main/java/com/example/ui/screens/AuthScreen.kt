package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.LuciHubTheme
import com.example.ui.theme.luciHubScreenBackground
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.FirebaseInitStatus
import com.example.core.FirebaseState
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.MotionTokens
import com.example.ui.components.rememberIosHaptic
import kotlinx.coroutines.delay

/**
 * Brief, gentle iOS-style opening transition over Beranda.
 * Automatically settles after ~900 ms (or ~250 ms under reduced motion),
 * and allows instant tap-anywhere dismissal so users are never delayed.
 */
@Composable
fun OpeningTransitionOverlay(
    onComplete: () -> Unit,
    appVersionLabel: String = "",
    isEn: Boolean = false
) {
    val reduceMotion = LocalReduceMotion.current
    val haptics = rememberIosHaptic()
    val entranceProgress = remember { Animatable(if (reduceMotion) 1f else 0f) }

    LaunchedEffect(reduceMotion) {
        if (!reduceMotion) {
            entranceProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
            )
        }
        delay(if (reduceMotion) 250L else 650L)
        onComplete()
    }

    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .luciHubScreenBackground()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .clickable(interactionSource = interactionSource, indication = null) {
                haptics.tick()
                onComplete()
            }
            .testTag("opening_transition_overlay"),
        contentAlignment = Alignment.Center
    ) {
        val progress = entranceProgress.value
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 24.dp)
                .graphicsLayer {
                    alpha = progress
                    val s = 0.94f + (0.06f * progress)
                    scaleX = s
                    scaleY = s
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val g = LuciHubTheme.gradients
            Surface(
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(2.dp, g.accentBorder),
                modifier = Modifier
                    .size(144.dp)
                    .graphicsLayer {
                        shadowElevation = 8.dp.toPx()
                        shape = CircleShape
                        clip = false
                    }
                    .clip(CircleShape)
                    .background(g.heroCardSurface, CircleShape)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.lucihub_exact_vector_1798045279001),
                    contentDescription = if (isEn) "LuciHub Lucielle Mascot" else "Ikon Lucielle LuciHub",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            RowBrandMark()

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = if (isEn) "Read seamlessly\nin one place." else "Baca langsung\ndi satu tempat.",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = if (isEn) {
                    "Your library and progress stay local on device."
                } else {
                    "Pustaka dan progresmu siap dibuka langsung dari perangkat."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(26.dp))

            Surface(
                shape = RoundedCornerShape(50.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier.testTag("opening_skip_hint")
            ) {
                Text(
                    text = if (isEn) "Tap anywhere to continue" else "Ketuk di mana saja untuk lewati",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            if (appVersionLabel.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = appVersionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}

/**
 * Compatibility wrapper so existing call sites render the tap-to-skip iOS opening transition
 * with zero Google Sign-In gating.
 */
@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit = {},
    onContinueAsGuest: () -> Unit,
    firebaseState: FirebaseState = FirebaseState(FirebaseInitStatus.READY),
    appVersionLabel: String = ""
) {
    OpeningTransitionOverlay(
        onComplete = onContinueAsGuest,
        appVersionLabel = appVersionLabel
    )
}

@Composable
private fun RowBrandMark() {
    Surface(
        shape = RoundedCornerShape(50.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "LuciHub",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}
