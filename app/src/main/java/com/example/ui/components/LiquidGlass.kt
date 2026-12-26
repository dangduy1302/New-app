package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalAppDark

/**
 * Pure monochrome Liquid Glass fluid backdrop (White/Silver mist in Light, Obsidian/Graphite sheen in Dark).
 * Uses drawWithCache so radial gradient brushes are allocated once per size/theme change (zero jank).
 */
@Composable
fun LiquidGlassAuroraBackground(
    modifier: Modifier = Modifier,
    isDark: Boolean = LocalAppDark.current,
    content: @Composable BoxScope.() -> Unit,
) {
    val baseColor = if (isDark) Color(0xFF070709) else Color(0xFFEBEBEF)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseColor),
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height

                    val c1 = Offset(w * 0.16f, h * 0.12f)
                    val r1 = w * 0.90f
                    val b1 = Brush.radialGradient(
                        colors = if (isDark) {
                            listOf(Color(0xFF34343C).copy(alpha = 0.72f), Color.Transparent)
                        } else {
                            listOf(Color(0xFFFFFFFF).copy(alpha = 0.95f), Color.Transparent)
                        },
                        center = c1,
                        radius = r1,
                    )

                    val c2 = Offset(w * 0.92f, h * 0.28f)
                    val r2 = w * 0.82f
                    val b2 = Brush.radialGradient(
                        colors = if (isDark) {
                            listOf(Color(0xFF23232A).copy(alpha = 0.85f), Color.Transparent)
                        } else {
                            listOf(Color(0xFFD6D6DE).copy(alpha = 0.85f), Color.Transparent)
                        },
                        center = c2,
                        radius = r2,
                    )

                    val c3 = Offset(w * 0.20f, h * 0.62f)
                    val r3 = w * 0.80f
                    val b3 = Brush.radialGradient(
                        colors = if (isDark) {
                            listOf(Color(0xFF2E2E36).copy(alpha = 0.60f), Color.Transparent)
                        } else {
                            listOf(Color(0xFFFCFCFE).copy(alpha = 0.92f), Color.Transparent)
                        },
                        center = c3,
                        radius = r3,
                    )

                    val c4 = Offset(w * 0.85f, h * 0.88f)
                    val r4 = w * 0.84f
                    val b4 = Brush.radialGradient(
                        colors = if (isDark) {
                            listOf(Color(0xFF3A3A44).copy(alpha = 0.48f), Color.Transparent)
                        } else {
                            listOf(Color(0xFFD9D9E1).copy(alpha = 0.78f), Color.Transparent)
                        },
                        center = c4,
                        radius = r4,
                    )

                    onDrawBehind {
                        drawCircle(brush = b1, center = c1, radius = r1)
                        drawCircle(brush = b2, center = c2, radius = r2)
                        drawCircle(brush = b3, center = c3, radius = r3)
                        drawCircle(brush = b4, center = c4, radius = r4)
                    }
                },
        )

        content()
    }
}

/**
 * Translucent monochrome Liquid Glass surface with cached brushes for smooth 60/120fps scrolling and switching.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    isDark: Boolean = LocalAppDark.current,
    elevation: Dp = 10.dp,
    fillAlpha: Float = if (isDark) 0.56f else 0.68f,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val fillBrush = remember(isDark, fillAlpha) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF2B2B32).copy(alpha = (fillAlpha + 0.08f).coerceAtMost(0.88f)),
                    Color(0xFF17171B).copy(alpha = fillAlpha),
                ),
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = (fillAlpha + 0.16f).coerceAtMost(0.94f)),
                    Color.White.copy(alpha = (fillAlpha - 0.12f).coerceAtLeast(0.42f)),
                ),
            )
        }
    }

    val specularRim = remember(isDark) {
        if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.32f),
                    Color.White.copy(alpha = 0.06f),
                    Color.White.copy(alpha = 0.18f),
                ),
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.96f),
                    Color.White.copy(alpha = 0.30f),
                    Color.White.copy(alpha = 0.78f),
                ),
            )
        }
    }

    val shadowColor = remember(isDark) {
        if (isDark) Color.Black.copy(alpha = 0.52f) else Color.Black.copy(alpha = 0.10f)
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = shadowColor,
                spotColor = shadowColor,
            )
            .clip(shape)
            .background(fillBrush)
            .border(width = 1.dp, brush = specularRim, shape = shape)
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            ),
        content = content,
    )
}
