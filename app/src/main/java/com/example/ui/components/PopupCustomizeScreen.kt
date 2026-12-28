package com.example.ui.components

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode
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
        // Live 1:1 Liquid Glass AirPods-tall popup preview
        HeyMelodyCardMockPreview(
            deviceInfo = previewDevice,
            battery = previewBattery,
            isDarkCard = isDarkPreview,
            showProductImages = true,
            onDismiss = {},
            onOpenDetails = onTriggerOverlayPreview,
        )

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
