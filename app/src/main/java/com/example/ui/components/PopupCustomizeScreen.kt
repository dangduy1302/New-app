package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceCatalog
import com.example.bluetooth.SonyDeviceInfo
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode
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
    onAutoShowChange: (Boolean) -> Unit,
    onShowImagesChange: (Boolean) -> Unit,
    onPreviewModelChange: (String) -> Unit,
    onTriggerOverlayPreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDarkPreview = when (settings.themeMode) {
        PopupThemeMode.LIGHT_CERAMIC -> false
        PopupThemeMode.DARK_OBSIDIAN -> true
        PopupThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
    }
    val isDarkApp = MaterialTheme.colorScheme.surface.luminance() < 0.4f

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Live 1:1 Liquid Glass AirPods-tall popup preview
        HeyMelodyCardMockPreview(
            deviceInfo = previewDevice,
            battery = previewBattery,
            isDarkCard = isDarkPreview,
            showProductImages = settings.showProductImages,
            onDismiss = {},
            onOpenDetails = onTriggerOverlayPreview,
        )

        LiquidGlassPillButton(
            text = stringResource(R.string.action_preview_popup),
            leadingIcon = Icons.Rounded.OpenInNew,
            primary = true,
            height = 52.dp,
            onClick = onTriggerOverlayPreview,
            modifier = Modifier.fillMaxWidth(),
            testTag = "show_real_overlay_button",
        )

        // Theme & Behavior Glass Card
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Hiển thị ảnh tai nghe & hộp sạc",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Tự chọn ảnh tai nghe chụp tai hoặc earbuds theo đúng dòng Sony",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = settings.showProductImages,
                        onCheckedChange = onShowImagesChange,
                        colors = monochromeSwitchColors(isDarkApp),
                        modifier = Modifier.testTag("toggle_product_images"),
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Text(
                    text = "Vị trí xuất hiện",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tự bật Popup khi kết nối",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Tự động hiện thẻ pin đúng tên model Sony khi vừa kết nối",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = settings.autoShowOnConnect,
                        onCheckedChange = onAutoShowChange,
                        colors = monochromeSwitchColors(isDarkApp),
                        modifier = Modifier.testTag("toggle_auto_show"),
                    )
                }
            }
        }

        // Model Preview Card
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 30.dp,
            contentPadding = 20.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = null,
                        tint = HeyEmeraldBright,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Xem thử theo từng dòng Sony",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = "Ứng dụng tự nhận diện tất cả tai nghe không dây Sony và đổi tên + bố cục Popup tự động:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SonyDeviceCatalog.previewPresets.forEach { preset ->
                        LiquidGlassChip(
                            label = preset.displayName.removePrefix("Sony "),
                            selected = settings.previewModelCode.equals(preset.modelCode, ignoreCase = true),
                            onClick = { onPreviewModelChange(preset.modelCode) },
                            testTag = "preset_${preset.modelCode.lowercase().replace(" ", "_")}_chip",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun monochromeSwitchColors(isDark: Boolean) = SwitchDefaults.colors(
    checkedThumbColor = if (isDark) Color(0xFF09090B) else Color.White,
    checkedTrackColor = if (isDark) Color.White else Color(0xFF09090B),
    uncheckedThumbColor = if (isDark) Color(0xFFD4D4DC) else Color.White,
    uncheckedTrackColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.14f),
    uncheckedBorderColor = Color.Transparent,
)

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
    val closeBg = if (isDarkCard) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f)
    val closeBorder = if (isDarkCard) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.06f)

    LiquidGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 320.dp),
        cornerRadius = 34.dp,
        darkOverride = isDarkCard,
        contentPadding = 20.dp,
        elevation = if (isDarkCard) 20.dp else 14.dp,
        onClick = onOpenDetails,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(textColor.copy(alpha = 0.20f)),
            )

            Spacer(modifier = Modifier.height(10.dp))

            Box(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = deviceInfo.displayName,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = textColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 46.dp),
                )

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(closeBg)
                            .border(0.8.dp, closeBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close_popup),
                            tint = textColor.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            BatteryDisplayForFormFactor(
                formFactor = deviceInfo.formFactor,
                battery = battery,
                showProductImages = showProductImages,
                isDarkCard = isDarkCard,
                animateFloat = true,
            )

            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}
