package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceCatalog
import com.example.bluetooth.SonyDeviceInfo
import com.example.bluetooth.SonyFormFactor
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode
import com.example.ui.theme.BatteryLowCoral
import com.example.ui.theme.LocalAppDark
import com.example.ui.theme.ObsidianInk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SilkyEaseOut = CubicBezierEasing(0.18f, 1f, 0.3f, 1f)

/**
 * Subtle frosted monochrome icon container matching Liquid Glass settings aesthetic.
 */
@Composable
fun SettingsSquircleIcon(
    icon: ImageVector,
    @Suppress("UNUSED_PARAMETER") tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
) {
    val isDark = LocalAppDark.current
    val containerColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.05f)
    val iconColor = MaterialTheme.colorScheme.onSurface

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(9.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PopupCustomizeScreen(
    settings: PopupSettings,
    previewDevice: SonyDeviceInfo,
    previewBattery: BatteryState,
    onThemeModeChange: (PopupThemeMode) -> Unit,
    onAutoDismissChange: (Int) -> Unit,
    onPositionChange: (PopupPosition) -> Unit,
    onAutoShowChange: (Boolean) -> Unit,
    onShowImagesChange: (Boolean) -> Unit,
    onPreviewModelChange: (String) -> Unit,
    onTriggerOverlayPreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalAppDark.current
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HeyMelodyCardMockPreview(
            deviceInfo = previewDevice,
            battery = previewBattery,
            isDarkCard = isDark,
            showProductImages = settings.showProductImages,
            isPreviewBadge = true,
            isEdgeToEdgeSheet = false,
            onDismiss = {},
            onOpenDetails = onTriggerOverlayPreview,
        )

        Button(
            onClick = onTriggerOverlayPreview,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("show_real_overlay_button"),
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(
                imageVector = Icons.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Xem thử popup",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }

        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            isDark = isDark,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsSquircleIcon(icon = Icons.Rounded.Contrast, tint = Color.Unspecified)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Giao diện",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                LiquidSegmentedRow(
                    items = listOf(
                        Triple(PopupThemeMode.LIGHT_CERAMIC, "Trắng", "theme_light_chip"),
                        Triple(PopupThemeMode.DARK_OBSIDIAN, "Đen", "theme_dark_chip"),
                        Triple(PopupThemeMode.FOLLOW_SYSTEM, "Hệ thống", "theme_system_chip"),
                    ),
                    selected = settings.themeMode,
                    onSelect = onThemeModeChange,
                    isDark = isDark,
                )

                HorizontalDivider(color = dividerColor)

                MinimalSwitchRow(
                    icon = Icons.Rounded.Image,
                    title = "Ảnh tai nghe 3D",
                    checked = settings.showProductImages,
                    onCheckedChange = onShowImagesChange,
                    testTag = "toggle_product_images",
                )

                HorizontalDivider(color = dividerColor)

                MinimalSwitchRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Tự hiện khi kết nối",
                    checked = settings.autoShowOnConnect,
                    onCheckedChange = onAutoShowChange,
                    testTag = "toggle_auto_show",
                )

                HorizontalDivider(color = dividerColor)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsSquircleIcon(icon = Icons.Rounded.Place, tint = Color.Unspecified)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Vị trí",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                LiquidSegmentedRow(
                    items = listOf(
                        Triple(PopupPosition.BOTTOM, "Dưới đáy", "pos_bottom_chip"),
                        Triple(PopupPosition.CENTER, "Giữa màn hình", "pos_center_chip"),
                    ),
                    selected = settings.position,
                    onSelect = onPositionChange,
                    isDark = isDark,
                )

                HorizontalDivider(color = dividerColor)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsSquircleIcon(icon = Icons.Rounded.Schedule, tint = Color.Unspecified)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Tự đóng",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                LiquidSegmentedRow(
                    items = listOf(
                        Triple(5, "5s", "dismiss_5_chip"),
                        Triple(8, "8s", "dismiss_8_chip"),
                        Triple(12, "12s", "dismiss_12_chip"),
                        Triple(0, "Tắt", "dismiss_0_chip"),
                    ),
                    selected = settings.autoDismissSeconds,
                    onSelect = onAutoDismissChange,
                    isDark = isDark,
                )
            }
        }

        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            isDark = isDark,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsSquircleIcon(icon = Icons.Rounded.Headphones, tint = Color.Unspecified)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Model xem thử",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SonyDeviceCatalog.previewPresets.forEach { preset ->
                        val selected = settings.previewModelCode.equals(preset.modelCode, ignoreCase = true)
                        GlassPillChip(
                            label = preset.displayName.removePrefix("Sony "),
                            selected = selected,
                            onClick = { onPreviewModelChange(preset.modelCode) },
                            tag = "preset_${preset.modelCode.lowercase().replace(" ", "_")}_chip",
                            isDark = isDark,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Silky spring-sliding segmented control matching Liquid Glass motion.
 */
@Composable
private fun <T> LiquidSegmentedRow(
    items: List<Triple<T, String, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    isDark: Boolean,
) {
    val trackColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val thumbBg = if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.94f)
    val thumbBorder = if (isDark) Color.White.copy(alpha = 0.24f) else Color.White
    val selectedIndex = items.indexOfFirst { it.first == selected }.coerceAtLeast(0)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(trackColor)
            .padding(3.dp),
    ) {
        val segmentWidth = maxWidth / items.size
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = spring(dampingRatio = 0.84f, stiffness = 520f),
            label = "segment_thumb",
        )

        Surface(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .fillMaxHeight(),
            shape = RoundedCornerShape(13.dp),
            color = thumbBg,
            border = BorderStroke(0.8.dp, thumbBorder),
            shadowElevation = if (!isDark) 2.dp else 0.dp,
            content = {},
        )

        Row(modifier = Modifier.fillMaxSize()) {
            items.forEach { (value, label, tag) ->
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag(tag)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    isDark: Boolean,
) {
    val bg = when {
        selected && isDark -> Color.White.copy(alpha = 0.22f)
        selected && !isDark -> Color(0xFF111114)
        isDark -> Color.White.copy(alpha = 0.08f)
        else -> Color.Black.copy(alpha = 0.05f)
    }
    val fg = when {
        selected -> Color.White
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun MinimalSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    val isDark = LocalAppDark.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsSquircleIcon(icon = icon, tint = Color.Unspecified)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = if (isDark) Color(0xFF111114) else Color.White,
                checkedTrackColor = if (isDark) Color.White else Color(0xFF111114),
                uncheckedThumbColor = if (isDark) Color(0xFF9A9AA0) else Color.White,
                uncheckedTrackColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.12f),
                checkedBorderColor = Color.Transparent,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

/**
 * Clean floating rounded popup card matching the live WindowManager overlay:
 * - Light mode: white card + black text & icons
 * - Dark mode: deep obsidian black card + white text & icons
 * - Zero fake 2 earbuds while loading or on single-battery OS fallback
 * - Smooth animateContentSize morphing when active slots change
 */
@Composable
fun HeyMelodyCardMockPreview(
    deviceInfo: SonyDeviceInfo,
    battery: BatteryState,
    isDarkCard: Boolean,
    showProductImages: Boolean,
    @Suppress("UNUSED_PARAMETER") isPreviewBadge: Boolean,
    @Suppress("UNUSED_PARAMETER") onDismiss: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") isEdgeToEdgeSheet: Boolean = false,
) {
    val sheetShape = RoundedCornerShape(32.dp)
    val cardColor = if (isDarkCard) Color(0xFF111114) else Color.White
    val borderColor = if (isDarkCard) Color(0x28FFFFFF) else Color(0x16000000)
    val handleColor = if (isDarkCard) Color(0x38FFFFFF) else Color(0x22111114)
    val textColor = if (isDarkCard) Color.White else ObsidianInk
    val mutedText = if (isDarkCard) Color(0xFFA1A1A6) else Color(0xFF6E6E73)
    val lowBatteryColor = if (isDarkCard) Color(0xFFFF6B6B) else BatteryLowCoral
    val cleanModel = remember(deviceInfo.displayName, deviceInfo.modelCode) {
        deviceInfo.displayName.replace(Regex("""^Sony\s+""", RegexOption.IGNORE_CASE), "").trim()
            .ifEmpty { deviceInfo.modelCode }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 320.dp)
            .clip(sheetShape)
            .background(cardColor)
            .border(1.dp, borderColor, sheetShape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                )
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(handleColor),
            )

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = cleanModel,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 23.sp,
                    letterSpacing = (-0.4).sp,
                ),
                color = textColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )

            Spacer(modifier = Modifier.height(3.dp))

            Text(
                text = if (isPreviewBadge) "Xem thử" else "Đã kết nối",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = mutedText,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )

            Spacer(modifier = Modifier.height(22.dp))

            if (deviceInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
                when {
                    !battery.hasAnyEarbudOrCase && !battery.isSingleFallbackOnly -> {
                        Row(
                            modifier = Modifier.padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = mutedText,
                            )
                            Text(
                                text = "Đang đọc mức pin…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = mutedText,
                            )
                        }
                    }

                    battery.isSingleFallbackOnly -> {
                        if (showProductImages) {
                            FloatingProductImage(
                                animKey = "${deviceInfo.modelCode}_FALLBACK",
                                drawableRes = R.drawable.img_xm4_case,
                                contentDesc = stringResource(R.string.cd_charging_case),
                                height = 94.dp,
                                delayMs = 0L,
                                reversePhase = false,
                                isCase = true,
                                modifier = Modifier.size(94.dp),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        MinimalBatteryColumn(
                            label = "Tai nghe",
                            level = battery.single,
                            isCharging = battery.singleCharging,
                            textColor = textColor,
                            mutedText = mutedText,
                        )
                    }

                    else -> {
                        val showLeft = battery.showLeftSlot
                        val showCase = battery.showCaseSlot
                        val showRight = battery.showRightSlot
                        val activeCount = (if (showLeft) 1 else 0) + (if (showCase) 1 else 0) + (if (showRight) 1 else 0)

                        if (showProductImages && activeCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                if (showLeft) {
                                    FloatingProductImage(
                                        animKey = "${deviceInfo.modelCode}_L",
                                        drawableRes = R.drawable.img_xm4_left_bud,
                                        contentDesc = stringResource(R.string.cd_left_bud),
                                        height = if (activeCount == 1) 136.dp else 112.dp,
                                        delayMs = 0L,
                                        reversePhase = false,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (showCase) {
                                    FloatingProductImage(
                                        animKey = "${deviceInfo.modelCode}_CASE",
                                        drawableRes = R.drawable.img_xm4_case,
                                        contentDesc = stringResource(R.string.cd_charging_case),
                                        height = if (activeCount == 1) 142.dp else 126.dp,
                                        delayMs = if (showLeft) 45L else 0L,
                                        reversePhase = false,
                                        isCase = true,
                                        modifier = Modifier.weight(if (activeCount == 1) 1f else 1.18f),
                                    )
                                }
                                if (showRight) {
                                    val rDelay = (if (showLeft) 45L else 0L) + (if (showCase) 45L else 0L)
                                    FloatingProductImage(
                                        animKey = "${deviceInfo.modelCode}_R",
                                        drawableRes = R.drawable.img_xm4_right_bud,
                                        contentDesc = stringResource(R.string.cd_right_bud),
                                        height = if (activeCount == 1) 136.dp else 112.dp,
                                        delayMs = rDelay,
                                        reversePhase = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (showLeft) {
                                MinimalBatteryColumn(
                                    label = "Trái",
                                    level = battery.left,
                                    isCharging = battery.leftCharging,
                                    textColor = textColor,
                                    mutedText = mutedText,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (showCase) {
                                MinimalBatteryColumn(
                                    label = "Hộp sạc",
                                    level = battery.case,
                                    isCharging = battery.caseCharging,
                                    textColor = textColor,
                                    mutedText = mutedText,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (showRight) {
                                MinimalBatteryColumn(
                                    label = "Phải",
                                    level = battery.right,
                                    isCharging = battery.rightCharging,
                                    textColor = textColor,
                                    mutedText = mutedText,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            } else {
                if (showProductImages) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        FloatingProductImage(
                            animKey = "${deviceInfo.modelCode}_SINGLE",
                            drawableRes = R.drawable.img_sony_over_ear,
                            contentDesc = stringResource(R.string.cd_headphone),
                            height = 158.dp,
                            delayMs = 0L,
                            reversePhase = false,
                            modifier = Modifier.size(158.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                }

                val level = battery.primarySingleLevel
                val charging = battery.primarySingleCharging
                val valid = level in 0..100
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = when {
                            !valid -> "--"
                            charging -> "⚡ $level%"
                            else -> "$level%"
                        },
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp,
                        ),
                        color = if (valid && level <= 15) lowBatteryColor else if (valid) textColor else mutedText,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(
                                if (deviceInfo.formFactor == SonyFormFactor.OVER_EAR) {
                                    stringResource(R.string.label_headphone)
                                } else {
                                    stringResource(R.string.label_neckband)
                                },
                            )
                            if (charging && valid) append(" • Đang sạc")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedText,
                    )
                }
            }
        }
    }
}

@Composable
fun MinimalBatteryColumn(
    label: String,
    level: Int,
    isCharging: Boolean,
    textColor: Color,
    mutedText: Color,
    modifier: Modifier = Modifier,
) {
    val valid = level in 0..100
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = when {
                !valid -> "--"
                isCharging -> "⚡ $level%"
                else -> "$level%"
            },
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                letterSpacing = (-0.3).sp,
            ),
            color = when {
                !valid -> mutedText
                level <= 15 -> BatteryLowCoral
                else -> textColor
            },
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
            ),
            color = mutedText,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Lightweight, silky 60/120fps floating product image (gentle 3D tilt-in instead of heavy 360° spin).
 */
@Composable
fun FloatingProductImage(
    animKey: String,
    drawableRes: Int,
    contentDesc: String,
    height: Dp,
    delayMs: Long,
    reversePhase: Boolean,
    modifier: Modifier = Modifier,
    isCase: Boolean = false,
) {
    val density = LocalDensity.current.density
    val alpha = remember(animKey) { Animatable(0.90f) }
    val scale = remember(animKey) { Animatable(0.94f) }
    val entryY = remember(animKey) { Animatable(6f) }
    val entryTilt = remember(animKey) { Animatable(if (reversePhase) 16f else -16f) }

    LaunchedEffect(animKey) {
        if (delayMs > 0L) delay(delayMs)
        launch { alpha.animateTo(1f, tween(200, easing = FastOutSlowInEasing)) }
        launch { scale.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)) }
        launch { entryY.animateTo(0f, tween(280, easing = SilkyEaseOut)) }
        launch { entryTilt.animateTo(0f, tween(360, easing = SilkyEaseOut)) }
    }

    val infinite = rememberInfiniteTransition(label = "sony_float")
    val swayAmp = if (isCase) 6f else 9f
    val idleRotY by infinite.animateFloat(
        initialValue = if (reversePhase) swayAmp else -swayAmp,
        targetValue = if (reversePhase) -swayAmp else swayAmp,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isCase) 3600 else 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "sway_y",
    )
    val floatAmp = if (isCase) 2f else 3f
    val idleFloatY by infinite.animateFloat(
        initialValue = -floatAmp,
        targetValue = floatAmp,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isCase) 2700 else 2300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "float_y",
    )

    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                this.alpha = alpha.value
                scaleX = scale.value
                scaleY = scale.value
                translationY = (entryY.value + idleFloatY) * density
                rotationY = entryTilt.value + idleRotY
                cameraDistance = 18f * density
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = contentDesc,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
    }
}
