package com.example.ui.components

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode

/**
 * Hiển thị bản xem thử Popup Liquid Glass ngay trong app khi chưa cấp quyền SYSTEM_ALERT_WINDOW.
 */
@Composable
fun InAppPopupPreviewDialog(
    settings: PopupSettings,
    deviceInfo: SonyDeviceInfo,
    battery: BatteryState,
    onGrantOverlay: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = when (settings.themeMode) {
        PopupThemeMode.LIGHT_CERAMIC -> false
        PopupThemeMode.DARK_OBSIDIAN -> true
        PopupThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeyMelodyCardMockPreview(
                deviceInfo = deviceInfo,
                battery = battery,
                isDarkCard = isDark,
                showProductImages = settings.showProductImages,
                onDismiss = onDismiss,
                onOpenDetails = onDismiss,
            )

            LiquidGlassCard(
                cornerRadius = 26.dp,
                contentPadding = 16.dp,
            ) {
                Text(
                    text = "Để Popup tự nổi lên trên màn hình chính hoặc app khác khi tai nghe Sony kết nối, hãy cấp quyền \"Hiển thị trên ứng dụng khác\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                LiquidGlassPillButton(
                    text = "Cấp quyền hiển thị nổi ngay",
                    primary = true,
                    onClick = {
                        onDismiss()
                        onGrantOverlay()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
