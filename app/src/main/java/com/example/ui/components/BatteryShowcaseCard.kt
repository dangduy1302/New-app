package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.bluetooth.SonyFormFactor
import com.example.data.BudsLiveState
import com.example.data.ConnectionStatus
import com.example.ui.theme.BatteryLowCoral
import com.example.ui.theme.LocalAppDark
import com.example.ui.theme.SonyChargingGreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BatteryShowcaseCard(
    liveState: BudsLiveState,
    showProductImages: Boolean,
    onPreviewPopup: () -> Unit,
    onRefreshBattery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalAppDark.current
    val isConnected = liveState.connectionStatus == ConnectionStatus.CONNECTED
    val isConnecting = liveState.connectionStatus == ConnectionStatus.CONNECTING
    val detected = liveState.detectedDevice
    val formFactor = detected?.formFactor ?: SonyFormFactor.TRUE_WIRELESS
    val modelKey = detected?.modelCode ?: "XM4"

    val statusDotColor = when {
        isConnected -> if (isDark) Color(0xFF66BB6A) else SonyChargingGreen
        liveState.connectionStatus == ConnectionStatus.ERROR -> BatteryLowCoral
        else -> if (showProductImages) Color(0xFF8E8E93) else MaterialTheme.colorScheme.onSurfaceVariant
    }

    val statusText = when {
        isConnected -> stringResource(R.string.status_connected)
        isConnecting -> stringResource(R.string.status_connecting)
        liveState.serviceRunning -> "Đang chờ"
        else -> "Đang tắt"
    }

    val timeLabel = if (liveState.battery.updatedAtMillis > 0L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(liveState.battery.updatedAtMillis))
    } else {
        null
    }

    val heroPrimary = if (showProductImages) Color(0xFF111114) else MaterialTheme.colorScheme.onSurface
    val heroMuted = if (showProductImages) Color(0xFF6E6E73) else MaterialTheme.colorScheme.onSurfaceVariant
    val heroShape = RoundedCornerShape(28.dp)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Unified Liquid Glass hero card (stays seamless pure white when product renders are shown)
        val cardModifier = if (showProductImages) {
            Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (isDark) 14.dp else 10.dp,
                    shape = heroShape,
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.08f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.10f),
                )
                .clip(heroShape)
                .background(Color.White)
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(Color.White, Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.85f)),
                    ),
                    shape = heroShape,
                )
        } else {
            Modifier.fillMaxWidth()
        }

        val innerContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = detected?.displayName?.replace(Regex("""^Sony\s+""", RegexOption.IGNORE_CASE), "")
                        ?: stringResource(R.string.device_model_name),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp,
                    ),
                    color = heroPrimary,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = heroMuted,
                    )
                }

                if (showProductImages) {
                    Spacer(modifier = Modifier.height(14.dp))
                    if (formFactor == SonyFormFactor.TRUE_WIRELESS) {
                        val showLeft = liveState.battery.showLeftSlot
                        val showCase = liveState.battery.showCaseSlot
                        val showRight = liveState.battery.showRightSlot
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (showLeft) {
                                FloatingProductImage(
                                    animKey = "dash_${modelKey}_L",
                                    drawableRes = R.drawable.img_xm4_left_bud,
                                    contentDesc = stringResource(R.string.cd_left_bud),
                                    height = 88.dp,
                                    delayMs = 0L,
                                    reversePhase = false,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (showCase) {
                                FloatingProductImage(
                                    animKey = "dash_${modelKey}_CASE",
                                    drawableRes = R.drawable.img_xm4_case,
                                    contentDesc = stringResource(R.string.cd_charging_case),
                                    height = 104.dp,
                                    delayMs = if (showLeft) 70L else 0L,
                                    reversePhase = false,
                                    isCase = true,
                                    modifier = Modifier.weight(1.18f),
                                )
                            }
                            if (showRight) {
                                val rDelay = (if (showLeft) 70L else 0L) + (if (showCase) 70L else 0L)
                                FloatingProductImage(
                                    animKey = "dash_${modelKey}_R",
                                    drawableRes = R.drawable.img_xm4_right_bud,
                                    contentDesc = stringResource(R.string.cd_right_bud),
                                    height = 88.dp,
                                    delayMs = rDelay,
                                    reversePhase = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            FloatingProductImage(
                                animKey = "dash_${modelKey}_SINGLE",
                                drawableRes = R.drawable.img_sony_over_ear,
                                contentDesc = stringResource(R.string.cd_headphone),
                                height = 138.dp,
                                delayMs = 0L,
                                reversePhase = false,
                                modifier = Modifier.size(140.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (formFactor == SonyFormFactor.TRUE_WIRELESS) {
                    val showLeft = liveState.battery.showLeftSlot
                    val showCase = liveState.battery.showCaseSlot
                    val showRight = liveState.battery.showRightSlot
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (showLeft) {
                            MinimalBatteryColumn(
                                label = "Trái",
                                level = liveState.battery.left,
                                isCharging = liveState.battery.leftCharging,
                                textColor = heroPrimary,
                                mutedText = heroMuted,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (showCase) {
                            MinimalBatteryColumn(
                                label = "Hộp sạc",
                                level = liveState.battery.case,
                                isCharging = liveState.battery.caseCharging,
                                textColor = heroPrimary,
                                mutedText = heroMuted,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (showRight) {
                            MinimalBatteryColumn(
                                label = "Phải",
                                level = liveState.battery.right,
                                isCharging = liveState.battery.rightCharging,
                                textColor = heroPrimary,
                                mutedText = heroMuted,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                } else {
                    val level = liveState.battery.primarySingleLevel
                    val charging = liveState.battery.primarySingleCharging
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
                                fontSize = 24.sp,
                            ),
                            color = if (valid && level <= 15) BatteryLowCoral else if (valid) heroPrimary else heroMuted,
                        )
                        Text(
                            text = if (charging && valid) "Đang sạc" else "Pin",
                            style = MaterialTheme.typography.bodySmall,
                            color = heroMuted,
                        )
                    }
                }
            }
        }

        if (showProductImages) {
            Box(modifier = cardModifier) { innerContent() }
        } else {
            LiquidGlassCard(
                modifier = cardModifier,
                shape = heroShape,
                isDark = isDark,
            ) { innerContent() }
        }

        // Tidy 2-column Liquid Glass quick actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiquidActionTile(
                icon = Icons.Rounded.AutoAwesome,
                title = "Xem thử",
                subtitle = "Popup",
                isDark = isDark,
                onClick = onPreviewPopup,
                testTag = "preview_popup_button",
                modifier = Modifier.weight(1f),
            )
            LiquidActionTile(
                icon = Icons.Rounded.Refresh,
                title = "Làm mới",
                subtitle = timeLabel ?: "Quét pin",
                isDark = isDark,
                onClick = onRefreshBattery,
                testTag = "refresh_battery_button",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LiquidActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isDark: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    LiquidGlassCard(
        modifier = modifier
            .height(68.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(22.dp),
        isDark = isDark,
        elevation = 8.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsSquircleIcon(icon = icon, tint = Color.Unspecified, size = 32.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
