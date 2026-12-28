package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.bluetooth.SonyFormFactor
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode
import com.example.ui.theme.BatteryLowCoral
import com.example.ui.theme.HeyEmeraldBright
import com.example.ui.theme.ObsidianInk
import com.example.ui.theme.PorcelainText

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PopupCustomizeScreen(
    settings: PopupSettings,
    previewDevice: SonyDeviceInfo,
    previewBattery: BatteryState,
    onThemeModeChange: (PopupThemeMode) -> Unit,
    onAutoDismissChange: (Int) -> Unit,
    onPositionChange: (PopupPosition) -> Unit,
    onTriggerOverlayPreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDarkPreview = when (settings.themeMode) {
        PopupThemeMode.LIGHT_CERAMIC -> false
        PopupThemeMode.DARK_OBSIDIAN -> true
        PopupThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AnimatedContent(
            targetState = settings.position == PopupPosition.ISLAND,
            transitionSpec = { fadeIn().togetherWith(fadeOut()) },
            label = "preview_style",
        ) { isIsland ->
            if (isIsland) {
                OriginIslandMockPreview(
                    deviceInfo = previewDevice,
                    battery = previewBattery,
                    isDarkCard = isDarkPreview,
                    onClick = onTriggerOverlayPreview,
                )
            } else {
                HeyMelodyCardMockPreview(
                    deviceInfo = previewDevice,
                    battery = previewBattery,
                    isDarkCard = isDarkPreview,
                    showProductImages = true,
                    onDismiss = {},
                    onOpenDetails = onTriggerOverlayPreview,
                )
            }
        }

        // Theme & Behavior Glass Card (giữ đúng 3 mục: Giao diện, Vị trí, Tự động đóng)
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 30.dp,
            contentPadding = 20.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = "Giao diện thẻ Popup",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidGlassChip(
                        label = "Trắng",
                        selected = settings.themeMode == PopupThemeMode.LIGHT_CERAMIC,
                        onClick = { onThemeModeChange(PopupThemeMode.LIGHT_CERAMIC) },
                        testTag = "theme_light_chip",
                    )
                    LiquidGlassChip(
                        label = "Đen",
                        selected = settings.themeMode == PopupThemeMode.DARK_OBSIDIAN,
                        onClick = { onThemeModeChange(PopupThemeMode.DARK_OBSIDIAN) },
                        testTag = "theme_dark_chip",
                    )
                    LiquidGlassChip(
                        label = "Hệ thống",
                        selected = settings.themeMode == PopupThemeMode.FOLLOW_SYSTEM,
                        onClick = { onThemeModeChange(PopupThemeMode.FOLLOW_SYSTEM) },
                        testTag = "theme_system_chip",
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Text(
                    text = "Vị trí xuất hiện",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidGlassChip(
                        label = "Dưới đáy",
                        selected = settings.position == PopupPosition.BOTTOM,
                        onClick = { onPositionChange(PopupPosition.BOTTOM) },
                        testTag = "pos_bottom_chip",
                    )
                    LiquidGlassChip(
                        label = "Giữa màn hình",
                        selected = settings.position == PopupPosition.CENTER,
                        onClick = { onPositionChange(PopupPosition.CENTER) },
                        testTag = "pos_center_chip",
                    )
                    LiquidGlassChip(
                        label = "Trên đảo",
                        selected = settings.position == PopupPosition.ISLAND,
                        onClick = { onPositionChange(PopupPosition.ISLAND) },
                        testTag = "pos_island_chip",
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Text(
                    text = "Tự động đóng Popup sau",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(5 to "5 giây", 8 to "8 giây", 12 to "12 giây", 0 to "Thủ công").forEach { (sec, label) ->
                        LiquidGlassChip(
                            label = label,
                            selected = settings.autoDismissSeconds == sec,
                            onClick = { onAutoDismissChange(sec) },
                            testTag = "dismiss_${sec}_chip",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OriginIslandMockPreview(
    deviceInfo: SonyDeviceInfo,
    battery: BatteryState,
    @Suppress("UNUSED_PARAMETER") isDarkCard: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasL = battery.left in 1..100 || (battery.left == 0 && battery.leftCharging)
    val hasR = battery.right in 1..100 || (battery.right == 0 && battery.rightCharging)
    val showLeft = deviceInfo.formFactor != SonyFormFactor.TRUE_WIRELESS || hasL || !hasR
    val showRight = deviceInfo.formFactor != SonyFormFactor.TRUE_WIRELESS || hasR || !hasL

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 30.dp,
        contentPadding = 18.dp,
        elevation = 10.dp,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Mô phỏng thanh trạng thái & camera đục lỗ phía trên để thấy khoảng cách thả xuống
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "15:14",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)),
                )
                Text(
                    text = "74%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black)
                    .height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (showLeft) {
                    Spacer(modifier = Modifier.width(10.dp))
                    if (deviceInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
                        IslandMiniBudSide(
                            drawableRes = R.drawable.img_xm4_left_bud,
                            level = if (hasL) battery.left else -1,
                            charging = battery.leftCharging,
                            imageFirst = true,
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.img_sony_over_ear),
                            contentDescription = stringResource(R.string.label_headphone),
                            modifier = Modifier.size(24.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                }

                if (showLeft && showRight) {
                    Box(
                        modifier = Modifier
                            .size(3.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.3f)),
                    )
                }

                if (showRight) {
                    Spacer(modifier = Modifier.width(10.dp))
                    if (deviceInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
                        IslandMiniBudSide(
                            drawableRes = R.drawable.img_xm4_right_bud,
                            level = if (hasR) battery.right else -1,
                            charging = battery.rightCharging,
                            imageFirst = false,
                        )
                    } else {
                        IslandMiniPercentOnly(
                            level = battery.primarySingleLevel,
                            charging = battery.primarySingleCharging,
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Chạm để xem thử hiệu ứng thả xuống & dãn",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun IslandMiniBudSide(
    drawableRes: Int,
    level: Int,
    charging: Boolean,
    imageFirst: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (imageFirst) {
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = stringResource(R.string.label_left_bud),
                modifier = Modifier.size(24.dp),
                contentScale = ContentScale.Fit,
            )
            Spacer(modifier = Modifier.width(4.dp))
            IslandMiniPercentOnly(level = level, charging = charging)
        } else {
            IslandMiniPercentOnly(level = level, charging = charging)
            Spacer(modifier = Modifier.width(4.dp))
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = stringResource(R.string.label_right_bud),
                modifier = Modifier.size(24.dp),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
private fun IslandMiniPercentOnly(
    level: Int,
    charging: Boolean,
) {
    val valid = level in 0..100
    val levelColor = when {
        !valid -> Color(0xFF8E8E93)
        !charging && level < 20 -> BatteryLowCoral
        else -> Color.White
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (valid) "$level%" else "--",
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = levelColor,
            maxLines = 1,
        )
        if (charging && valid) {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = stringResource(R.string.label_charging),
                tint = HeyEmeraldBright,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

@Composable
fun HeyMelodyCardMockPreview(
    deviceInfo: SonyDeviceInfo,
    battery: BatteryState,
    isDarkCard: Boolean,
    showProductImages: Boolean,
    onDismiss: () -> Unit,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textColor = if (isDarkCard) PorcelainText else ObsidianInk

    LiquidGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 310.dp),
        cornerRadius = 32.dp,
        darkOverride = isDarkCard,
        contentPadding = 24.dp,
        elevation = if (isDarkCard) 18.dp else 12.dp,
        onClick = onOpenDetails,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = deviceInfo.displayName,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 18.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = textColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )

            Spacer(modifier = Modifier.height(18.dp))

            BatteryDisplayForFormFactor(
                formFactor = deviceInfo.formFactor,
                battery = battery,
                showProductImages = showProductImages,
                isDarkCard = isDarkCard,
                animateFloat = true,
            )

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
