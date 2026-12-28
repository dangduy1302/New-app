package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Earbuds
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.bluetooth.SonyFormFactor
import com.example.ui.PairedDeviceInfo
import com.example.ui.theme.HeyEmeraldBright
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SonyGold

@Composable
fun PairedDevicesCard(
    bluetoothEnabled: Boolean,
    hasPermission: Boolean,
    devices: List<PairedDeviceInfo>,
    modifier: Modifier = Modifier,
) {
    val sonyCount = devices.count { it.isSonyHeadphone }

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 30.dp,
        contentPadding = 20.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.section_paired_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (hasPermission && bluetoothEnabled && devices.isNotEmpty()) {
                StatusChip(
                    text = "$sonyCount Sony",
                    accent = if (sonyCount > 0) HeyEmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Chỉ tự động kích hoạt Popup cho tai nghe không dây hãng Sony (bỏ qua loa & hãng khác).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(14.dp))

        when {
            !hasPermission -> {
                EmptyDeviceHint("Hãy cấp quyền Bluetooth để quét và nhận diện các tai nghe Sony đã ghép đôi.")
            }
            !bluetoothEnabled -> {
                EmptyDeviceHint("Bluetooth trên điện thoại đang tắt. Hãy bật Bluetooth rồi kết nối tai nghe Sony.")
            }
            devices.isEmpty() -> {
                EmptyDeviceHint("Chưa thấy thiết bị Bluetooth nào đã ghép đôi trong hệ thống.")
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    devices.take(4).forEach { device ->
                        PairedDeviceRow(device)
                    }
                }
            }
        }
    }
}

@Composable
private fun PairedDeviceRow(device: PairedDeviceInfo) {
    val sony = device.sonyInfo
    val icon = when (sony?.formFactor) {
        SonyFormFactor.TRUE_WIRELESS -> Icons.Rounded.Earbuds
        else -> Icons.Rounded.Headphones
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (device.isSonyHeadphone) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sony?.displayName ?: device.rawName,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val subtitle = when {
                    sony != null && sony.displayName != device.rawName -> "${device.rawName} • ${device.address}"
                    device.address.isNotBlank() -> device.address
                    else -> ""
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            when {
                device.isConnectedNow && device.isSonyHeadphone -> {
                    StatusChip(text = "Đang kết nối", accent = HeyEmeraldBright)
                }
                sony != null -> {
                    StatusChip(text = sony.seriesTag, accent = SonyGold)
                }
                else -> {
                    StatusChip(text = "Hãng khác", accent = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StatusChip(text: String, accent: Color) {
    Surface(
        shape = CircleShape,
        color = accent.copy(alpha = 0.16f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun EmptyDeviceHint(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.BluetoothDisabled,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
