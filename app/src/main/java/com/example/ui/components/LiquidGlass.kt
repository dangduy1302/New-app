package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Nền studio ánh sáng mềm mại tạo chiều sâu cho các thẻ kính mờ Liquid Glass
 * trên cả giao diện Trắng (Ceramic) và Đen (Obsidian).
 */
@Composable
fun LiquidGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    val baseColor = MaterialTheme.colorScheme.background

    val drift = rememberInfiniteTransition(label = "glass_ambient")
    val phase by drift.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ambient_phase",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseColor)
            .drawBehind {
                val w = size.width
                val h = size.height
                val topColor = if (isDark) Color(0xFF1F222E).copy(alpha = 0.65f) else Color(0xFFFFFFFF).copy(alpha = 0.95f)
                val warmColor = if (isDark) Color(0xFF2B2219).copy(alpha = 0.42f) else Color(0xFFE7E5F2).copy(alpha = 0.72f)
                val coolColor = if (isDark) Color(0xFF112321).copy(alpha = 0.38f) else Color(0xFFDCEEF2).copy(alpha = 0.65f)

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(topColor, Color.Transparent),
                        center = Offset(w * (0.18f + 0.12f * phase), h * 0.08f),
                        radius = w * 0.85f,
                    ),
                    radius = w * 0.85f,
                    center = Offset(w * (0.18f + 0.12f * phase), h * 0.08f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(warmColor, Color.Transparent),
                        center = Offset(w * (0.88f - 0.14f * phase), h * 0.28f),
                        radius = w * 0.75f,
                    ),
                    radius = w * 0.75f,
                    center = Offset(w * (0.88f - 0.14f * phase), h * 0.28f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(coolColor, Color.Transparent),
                        center = Offset(w * (0.42f + 0.10f * phase), h * 0.88f),
                        radius = w * 0.9f,
                    ),
                    radius = w * 0.9f,
                    center = Offset(w * (0.42f + 0.10f * phase), h * 0.88f),
                )
            },
        content = content,
    )
}

/**
 * Thẻ Liquid Glass nhiều lớp với bề mặt kính mờ, viền sáng specular phía trên và bóng mềm.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 30.dp,
    darkOverride: Boolean? = null,
    contentPadding: Dp = 20.dp,
    elevation: Dp? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = darkOverride ?: (MaterialTheme.colorScheme.surface.luminance() < 0.4f)
    val shape: Shape = RoundedCornerShape(cornerRadius)

    val fillBrush = if (isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xE81C1C22),
                Color(0xF0111115),
                Color(0xF50C0C0F),
            ),
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xF7FFFFFF),
                Color(0xF2FBFBFD),
                Color(0xEEF2F3F7),
            ),
        )
    }

    val specularBorder = if (isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.28f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.04f),
            ),
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                Color.Black.copy(alpha = 0.06f),
                Color.Black.copy(alpha = 0.10f),
            ),
        )
    }

    val shadowElev = elevation ?: if (isDark) 16.dp else 12.dp
    val shadowColor = if (isDark) Color.Black.copy(alpha = 0.65f) else Color.Black.copy(alpha = 0.10f)

    val clickableModifier = if (onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val pressScale by animateFloatAsState(
            targetValue = if (pressed) 0.982f else 1f,
            animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
            label = "glass_card_press",
        )
        Modifier
            .scale(pressScale)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    } else {
        Modifier.clip(shape)
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElev,
                shape = shape,
                ambientColor = shadowColor,
                spotColor = shadowColor,
            )
            .then(clickableModifier)
            .background(fillBrush, shape)
            .border(width = 1.dp, brush = specularBorder, shape = shape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

/**
 * Nút bấm dạng viên thuốc bóng mượt kiểu Liquid Glass với phản hồi nhún spring.
 */
@Composable
fun LiquidGlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    primary: Boolean = true,
    darkOverride: Boolean? = null,
    height: Dp = 50.dp,
    testTag: String? = null,
) {
    val isDark = darkOverride ?: (MaterialTheme.colorScheme.surface.luminance() < 0.4f)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 550f),
        label = "pill_press_scale",
    )

    val bgColor = when {
        primary && isDark -> Color.White
        primary && !isDark -> Color(0xFF09090B)
        !primary && isDark -> Color.White.copy(alpha = 0.10f)
        else -> Color.Black.copy(alpha = 0.06f)
    }
    val fgColor = when {
        primary && isDark -> Color(0xFF09090B)
        primary && !isDark -> Color.White
        !primary && isDark -> Color.White
        else -> Color(0xFF09090B)
    }
    val borderBrush = if (primary) {
        Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
    } else if (isDark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.9f), Color.Black.copy(alpha = 0.08f)))
    }

    val tagMod = if (testTag != null) Modifier.testTag(testTag) else Modifier

    Box(
        modifier = modifier
            .then(tagMod)
            .scale(scale)
            .height(height)
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(1.dp, borderBrush, CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                ),
                color = fgColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * Thanh chuyển đổi kiểu phân đoạn kính mờ (dùng cho Trắng / Đen / Hệ thống, vị trí, thời gian...).
 */
@Composable
fun LiquidGlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.4f
    val bgColor by animateColorAsState(
        targetValue = when {
            selected && isDark -> Color.White
            selected && !isDark -> Color(0xFF09090B)
            !selected && isDark -> Color.White.copy(alpha = 0.08f)
            else -> Color.Black.copy(alpha = 0.05f)
        },
        animationSpec = tween(180),
        label = "chip_bg",
    )
    val textColor by animateColorAsState(
        targetValue = when {
            selected && isDark -> Color(0xFF09090B)
            selected && !isDark -> Color.White
            !selected && isDark -> Color(0xFFD4D4DC)
            else -> Color(0xFF3A3A40)
        },
        animationSpec = tween(180),
        label = "chip_fg",
    )
    val borderColor = when {
        selected -> Color.Transparent
        isDark -> Color.White.copy(alpha = 0.14f)
        else -> Color.Black.copy(alpha = 0.06f)
    }

    val tagMod = if (testTag != null) Modifier.testTag(testTag) else Modifier
    Surface(
        onClick = onClick,
        modifier = modifier.then(tagMod),
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(
            modifier = Modifier
                .height(48.dp)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.5.sp,
                ),
                color = textColor,
                maxLines = 1,
            )
        }
    }
}

data class GlassNavDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

/**
 * Thanh điều hướng dưới cùng dạng viên thuốc nổi Liquid Glass với con trượt capsule đàn hồi.
 */
@Composable
fun LiquidGlassBottomBar(
    destinations: List<GlassNavDestination>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.4f
    val pillBg = if (isDark) Color(0xDC16161B) else Color(0xECFFFFFF)
    val borderBrush = if (isDark) {
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.08f)),
        )
    } else {
        Brush.verticalGradient(
            listOf(Color.White, Color.Black.copy(alpha = 0.09f)),
        )
    }
    val indicatorColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)
    val activeContent = if (isDark) Color.White else Color(0xFF09090B)
    val inactiveContent = if (isDark) Color(0xFF8E8E98) else Color(0xFF6E6E73)
    val shadowColor = if (isDark) Color.Black.copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.14f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .width(284.dp)
                .height(64.dp)
                .shadow(
                    elevation = 20.dp,
                    shape = CircleShape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor,
                )
                .clip(CircleShape)
                .background(pillBg, CircleShape)
                .border(1.dp, borderBrush, CircleShape)
                .padding(5.dp),
        ) {
            val itemWidth = maxWidth / destinations.size
            val indicatorOffset by animateDpAsState(
                targetValue = itemWidth * selectedIndex,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "nav_pill_offset",
            )

            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(indicatorColor, CircleShape)
                    .border(
                        width = 0.75.dp,
                        color = if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.9f),
                        shape = CircleShape,
                    ),
            )

            Row(modifier = Modifier.fillMaxSize()) {
                destinations.forEachIndexed { index, dest ->
                    val selected = index == selectedIndex
                    val tint by animateColorAsState(
                        targetValue = if (selected) activeContent else inactiveContent,
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                        label = "nav_item_tint",
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.06f else 0.96f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
                        label = "nav_icon_scale",
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .testTag(dest.testTag)
                            .clickable { onSelect(index) },
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                            contentDescription = dest.label,
                            tint = tint,
                            modifier = Modifier
                                .size(22.dp)
                                .scale(iconScale),
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = dest.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp,
                            ),
                            color = tint,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
