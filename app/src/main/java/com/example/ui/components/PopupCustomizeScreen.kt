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
    isDarkCard: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textColor = if (isDarkCard) PorcelainText else ObsidianInk

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 30.dp,
        darkOverride = isDarkCard,
        contentPadding = 16.dp,
        elevation = if (isDarkCard) 18.dp else 12.dp,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Chấm camera mô phỏng vị trí đục lỗ
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (isDarkCard) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.14f)),
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(HeyEmeraldBright),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = deviceInfo.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (deviceInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
                val hasL = battery.left in 1..100 || (battery.left == 0 && battery.leftCharging)
                val hasR = battery.right in 1..100 || (battery.right == 0 && battery.rightCharging)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasL || !hasR) {
                        IslandPreviewUnit(
                            label = stringResource(R.string.label_left_bud),
                            drawableRes = R.drawable.img_xm4_left_bud,
                            level = if (hasL) battery.left else -1,
                            charging = battery.leftCharging,
                            isBudBadge = true,
                            isDarkCard = isDarkCard,
                            imageSizeDp = 38,
                        )
                    }
                    IslandPreviewUnit(
                        label = stringResource(R.string.label_charging_case),
                        drawableRes = R.drawable.img_xm4_case,
                        level = battery.case,
                        charging = battery.caseCharging,
                        isBudBadge = false,
                        isDarkCard = isDarkCard,
                        imageSizeDp = 42,
                    )
                    if (hasR || !hasL) {
                        IslandPreviewUnit(
                            label = stringResource(R.string.label_right_bud),
                            drawableRes = R.drawable.img_xm4_right_bud,
                            level = if (hasR) battery.right else -1,
                            charging = battery.rightCharging,
                            isBudBadge = true,
                            isDarkCard = isDarkCard,
                            imageSizeDp = 38,
                        )
                    }
                }
            } else {
                IslandPreviewUnit(
                    label = if (deviceInfo.formFactor == SonyFormFactor.OVER_EAR) {
                        stringResource(R.string.label_headphone)
                    } else {
                        stringResource(R.string.label_neckband)
                    },
                    drawableRes = R.drawable.img_sony_over_ear,
                    level = battery.primarySingleLevel,
                    charging = battery.primarySingleCharging,
                    isBudBadge = false,
                    isDarkCard = isDarkCard,
                    imageSizeDp = 48,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}

@Composable
private fun IslandPreviewUnit(
    label: String,
    drawableRes: Int,
    level: Int,
    charging: Boolean,
    isBudBadge: Boolean,
    isDarkCard: Boolean,
    imageSizeDp: Int,
) {
    val valid = level in 0..100
    val textColor = if (isDarkCard) PorcelainText else ObsidianInk
    val levelColor = when {
        !valid -> if (isDarkCard) Color(0xFF6E6E77) else Color(0xFF9CA3AF)
        !charging && level < 20 -> BatteryLowCoral
        else -> textColor
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = label,
            modifier = Modifier.size(imageSizeDp.dp),
            contentScale = ContentScale.Fit,
        )
        Spacer(modifier = Modifier.width(5.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (valid) "$level%" else "--",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.5.sp,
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
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            if (isBudBadge) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFD93025)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = textColor,
                        maxLines = 1,
                    )
                }
            } else {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
            }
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
