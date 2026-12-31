package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Centralized LuciHub icon-inspired gradient palette.
 * Derived directly from the Lucielle icon:
 * - Muted Teal backdrop (#48787C / #7FB3B7)
 * - Velvet Charcoal harness (#19171A / #2B2324)
 * - Fox-Orange jacket (#D76E3F / #EB8A5B)
 * - Crimson scarf (#A93D38 / #DF6C64)
 * - Cream-Blonde hair (#F6ECDD / #F5EBDC)
 */
@Immutable
data class LuciHubGradients(
    val isDark: Boolean,
    val screenBackground: Brush,
    val ambientGlowTopStart: Color,
    val ambientGlowTopEnd: Color,
    val cardSurface: Brush,
    val cardBorder: Color,
    val backCardSurface: Brush,
    val backCardBorder: Color,
    val heroCardSurface: Brush,
    val heroCardBorder: Color,
    val glassBarSurface: Brush,
    val glassBarBorder: Color,
    val sheetSurface: Brush,
    val accentFill: Brush,
    val accentSoftFill: Brush,
    val accentBorder: Color,
    val chipSurface: Brush,
    val progressTrack: Color,
    val progressFill: Brush
)

val DarkLuciHubGradients = LuciHubGradients(
    isDark = true,
    screenBackground = Brush.verticalGradient(
        0.0f to Color(0xFF1E3033),
        0.34f to Color(0xFF1C2124),
        0.72f to Color(0xFF19171B),
        1.0f to Color(0xFF161316)
    ),
    ambientGlowTopStart = Color(0xFF48787C).copy(alpha = 0.22f),
    ambientGlowTopEnd = Color(0xFFD76E3F).copy(alpha = 0.11f),
    cardSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFF313D40),
            Color(0xFF2B272B),
            Color(0xFF252124)
        )
    ),
    cardBorder = Color(0xFF7FB3B7).copy(alpha = 0.24f),
    backCardSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFF283336),
            Color(0xFF211E22)
        )
    ),
    backCardBorder = Color(0xFF7FB3B7).copy(alpha = 0.28f),
    heroCardSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFF354C50),
            Color(0xFF312C2F),
            Color(0xFF372725)
        )
    ),
    heroCardBorder = Color(0xFFEB8A5B).copy(alpha = 0.34f),
    glassBarSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFF26363A),
            Color(0xFF201D22)
        )
    ),
    glassBarBorder = Color(0xFF7FB3B7).copy(alpha = 0.28f),
    sheetSurface = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF253235),
            Color(0xFF1E1B1E),
            Color(0xFF191619)
        )
    ),
    accentFill = Brush.linearGradient(
        colors = listOf(
            Color(0xFFEB8A5B),
            Color(0xFFD0604A),
            Color(0xFFB94741)
        )
    ),
    accentSoftFill = Brush.linearGradient(
        colors = listOf(
            Color(0xFF48787C).copy(alpha = 0.44f),
            Color(0xFFD76E3F).copy(alpha = 0.28f)
        )
    ),
    accentBorder = Color(0xFFEB8A5B).copy(alpha = 0.42f),
    chipSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFF2A3639).copy(alpha = 0.90f),
            Color(0xFF242023).copy(alpha = 0.90f)
        )
    ),
    progressTrack = Color(0xFF7FB3B7).copy(alpha = 0.18f),
    progressFill = Brush.horizontalGradient(
        colors = listOf(
            Color(0xFFEB8A5B),
            Color(0xFFDF6C64)
        )
    )
)

val LightLuciHubGradients = LuciHubGradients(
    isDark = false,
    screenBackground = Brush.verticalGradient(
        0.0f to Color(0xFFE5EFEF),
        0.32f to Color(0xFFF3F4F1),
        0.68f to Color(0xFFFCF7EE),
        1.0f to Color(0xFFFFFCF6)
    ),
    ambientGlowTopStart = Color(0xFF48787C).copy(alpha = 0.15f),
    ambientGlowTopEnd = Color(0xFFD76E3F).copy(alpha = 0.08f),
    cardSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFFFFFFFF),
            Color(0xFFF6F2EC),
            Color(0xFFF4EAE0)
        )
    ),
    cardBorder = Color(0xFF48787C).copy(alpha = 0.18f),
    backCardSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFFF1F5F4),
            Color(0xFFEEE4D7)
        )
    ),
    backCardBorder = Color(0xFF48787C).copy(alpha = 0.24f),
    heroCardSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFFE2EDED),
            Color(0xFFF7F2EA),
            Color(0xFFFBE9DD)
        )
    ),
    heroCardBorder = Color(0xFFD76E3F).copy(alpha = 0.26f),
    glassBarSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFFFFFFFF),
            Color(0xFFEEF4F4)
        )
    ),
    glassBarBorder = Color(0xFF48787C).copy(alpha = 0.24f),
    sheetSurface = Brush.verticalGradient(
        colors = listOf(
            Color(0xFFEDF4F4),
            Color(0xFFFBF7F0),
            Color(0xFFFFFCF7)
        )
    ),
    accentFill = Brush.linearGradient(
        colors = listOf(
            Color(0xFFE07A49),
            Color(0xFFC95A3A),
            Color(0xFFA93D38)
        )
    ),
    accentSoftFill = Brush.linearGradient(
        colors = listOf(
            Color(0xFF48787C).copy(alpha = 0.18f),
            Color(0xFFD76E3F).copy(alpha = 0.18f)
        )
    ),
    accentBorder = Color(0xFFD76E3F).copy(alpha = 0.36f),
    chipSurface = Brush.linearGradient(
        colors = listOf(
            Color(0xFFFFFFFF).copy(alpha = 0.92f),
            Color(0xFFF1EAE0).copy(alpha = 0.92f)
        )
    ),
    progressTrack = Color(0xFF48787C).copy(alpha = 0.16f),
    progressFill = Brush.horizontalGradient(
        colors = listOf(
            Color(0xFFD76E3F),
            Color(0xFFA93D38)
        )
    )
)

val LocalLuciHubGradients = staticCompositionLocalOf { DarkLuciHubGradients }

/**
 * Full-screen subtle LuciHub gradient canvas with soft muted-teal and warm fox-orange corner glows.
 * Designed for all non-reader screens so reading surfaces remain neutral and distraction-free.
 */
@Composable
fun Modifier.luciHubScreenBackground(): Modifier {
    val g = LocalLuciHubGradients.current
    return this
        .background(g.screenBackground)
        .drawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawBehind
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(g.ambientGlowTopStart, Color.Transparent),
                    center = Offset(w * 0.08f, h * 0.04f),
                    radius = maxOf(w, h) * 0.56f
                ),
                radius = maxOf(w, h) * 0.56f,
                center = Offset(w * 0.08f, h * 0.04f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(g.ambientGlowTopEnd, Color.Transparent),
                    center = Offset(w * 0.94f, h * 0.14f),
                    radius = maxOf(w, h) * 0.44f
                ),
                radius = maxOf(w, h) * 0.44f,
                center = Offset(w * 0.94f, h * 0.14f)
            )
        }
}

/**
 * Applies a subtle clipped LuciHub gradient fill + optional hairline border to any card/box.
 */
@Composable
fun Modifier.luciHubSurface(
    brush: Brush = LocalLuciHubGradients.current.cardSurface,
    borderColor: Color = LocalLuciHubGradients.current.cardBorder,
    shape: Shape = RoundedCornerShape(24.dp),
    borderWidth: Dp = 1.dp
): Modifier = this
    .clip(shape)
    .background(brush, shape)
    .then(
        if (borderWidth > 0.dp && borderColor.alpha > 0f) {
            Modifier.border(BorderStroke(borderWidth, borderColor), shape)
        } else Modifier
    )

/**
 * Convenient accessor matching MaterialTheme style.
 */
object LuciHubTheme {
    val gradients: LuciHubGradients
        @Composable get() = LocalLuciHubGradients.current
}
