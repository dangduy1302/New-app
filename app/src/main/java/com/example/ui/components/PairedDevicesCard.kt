package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Earbuds
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bluetooth.SonyFormFactor
import com.example.ui.PairedDeviceInfo
import com.example.ui.theme.BatteryGreenDark
import com.example.ui.theme.LocalAppDark
import com.example.ui.theme.SonyChargingGreen

@Composable
fun PairedDevicesCard(
    bluetoothEnabled: Boolean,
    hasPermission: Boolean,
    devices: List<PairedDeviceInfo>,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalAppDark.current
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "ĐÃ GHÉP ĐÔI",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.8.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp),
        )

        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            isDark = isDark,
        ) {
            when {
                !hasPermission -> EmptyDeviceHint("Cần quyền Bluetooth để xem thiết bị.")
                !bluetoothEnabled -> EmptyDeviceHint("Bluetooth đang tắt.")
                devices.isEmpty() -> EmptyDeviceHint("Chưa có thiết bị nào.")
                else -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val visible = devices.take(8)
                        visible.forEachIndexed { idx, device ->
                            PairedDeviceRow(device, isDark = isDark)
                            if (idx < visible.lastIndex) {
                                HorizontalDivider(
                                    color = dividerColor,
                                    modifier = Modifier.padding(start = 58.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PairedDeviceRow(device: PairedDeviceInfo, isDark: Boolean) {
    val sony = device.sonyInfo
    val icon = when (sony?.formFactor) {
        SonyFormFactor.TRUE_WIRELESS -> Icons.Rounded.Earbuds
        else -> Icons.Rounded.Headphones
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsSquircleIcon(icon = icon, tint = Color.Unspecified)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = sony?.displayName ?: device.rawName,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )

        if (device.isConnectedNow && device.isSonyHeadphone) {
            Text(
                text = "Kết nối",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (isDark) BatteryGreenDark else SonyChargingGreen,
            )
        } else if (sony != null) {
            Text(
                text = sony.seriesTag,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyDeviceHint(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.BluetoothDisabled,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
