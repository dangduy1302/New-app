package com.example.ui.components

import android.os.Build
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.PermissionStatus
import com.example.ui.theme.HeyEmeraldBright
import com.example.ui.theme.SonyGold

@Composable
fun PermissionsAndServiceCard(
    permissions: PermissionStatus,
    serviceRunning: Boolean,
    onRequestNextPermission: () -> Unit,
    onToggleService: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val requiresBt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val requiresNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val totalCount = 1 + (if (requiresBt) 1 else 0) + (if (requiresNotif) 1 else 0)
    val grantedCount = (if (permissions.hasOverlayPermission) 1 else 0) +
        (if (requiresBt && permissions.hasBluetoothConnect) 1 else 0) +
        (if (requiresNotif && permissions.hasNotificationPermission) 1 else 0)
    val allGranted = grantedCount >= totalCount

    val nextStepLabel = when {
        requiresBt && !permissions.hasBluetoothConnect -> stringResource(R.string.perm_bluetooth_title)
        requiresNotif && !permissions.hasNotificationPermission -> stringResource(R.string.perm_notif_title)
        !permissions.hasOverlayPermission -> stringResource(R.string.perm_overlay_title)
        else -> null
    }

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
                text = stringResource(R.string.section_permissions_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Surface(
                shape = CircleShape,
                color = if (serviceRunning) {
                    HeyEmeraldBright.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
            ) {
                Text(
                    text = if (serviceRunning) "Đang bật" else "Đã tắt",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (serviceRunning) HeyEmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Một dòng quyền gọn duy nhất — bấm vào sẽ tự động hướng dẫn cấp từng quyền còn thiếu
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .clickable(enabled = !allGranted, onClick = onRequestNextPermission)
                .testTag("guided_permissions_row"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = if (allGranted) {
                        HeyEmeraldBright.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Icon(
                        imageVector = if (allGranted) Icons.Rounded.CheckCircle else Icons.Rounded.Security,
                        contentDescription = null,
                        tint = if (allGranted) HeyEmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(9.dp),
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (allGranted) "Đã cấp đủ quyền ($grantedCount/$totalCount)" else "Quyền ứng dụng ($grantedCount/$totalCount)",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (nextStepLabel != null) {
                            "Tiếp theo: $nextStepLabel"
                        } else {
                            "Sẵn sàng tự nhận diện & bật Popup"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (!allGranted) {
                    Spacer(modifier = Modifier.width(8.dp))
                    LiquidGlassPillButton(
                        text = stringResource(R.string.action_grant_permission),
                        primary = false,
                        height = 48.dp,
                        onClick = onRequestNextPermission,
                        testTag = "grant_next_permission_button",
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        LiquidGlassPillButton(
            text = if (serviceRunning) {
                stringResource(R.string.action_stop_service)
            } else {
                stringResource(R.string.action_start_service)
            },
            leadingIcon = if (serviceRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
            primary = !serviceRunning,
            onClick = onToggleService,
            modifier = Modifier.fillMaxWidth(),
            testTag = "service_toggle_button",
        )

        Spacer(modifier = Modifier.height(14.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = SonyGold,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.note_sony_app_conflict),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
