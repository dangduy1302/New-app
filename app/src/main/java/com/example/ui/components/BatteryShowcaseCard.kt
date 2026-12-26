package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
    val bat = liveState.battery

    val statusDotColor = when {
        isConnected -> if (isDark) Color(0xFF66BB6A) else SonyChargingGreen
        liveState.connectionStatus == ConnectionStatus.ERROR -> BatteryLowCoral
        else -> if (isDark) Color(0xFFA1A1A6) else Color(0xFF6E6E73)
    }

    val statusText = when {
        isConnected -> stringResource(R.string.status_connected)
        isConnecting -> stringResource(R.string.status_connecting)
        liveState.serviceRunning -> "Đang chờ"
        else -> "Đang tắt"
    }

    val timeLabel = remember(bat.updatedAtMillis) {
        if (bat.updatedAtMillis > 0L) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(bat.updatedAtMillis))
        } else {
            null
        }
    }

    val heroPrimary = if (isDark) Color.White else Color(0xFF111114)
    val heroMuted = if (isDark) Color(0xFFA1A1A6) else Color(0xFF6E6E73)
    val heroCardBg = if (isDark) Color(0xFF111114) else Color.White
    val heroShape = RoundedCornerShape(28.dp)

    val heroBorderBrush = remember(isDark) {
        if (isDark) {
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.16f)),
            )
        } else {
            Brush.linearGradient(
                listOf(Color.Black.copy(alpha = 0.09f), Color.Black.copy(alpha = 0.04f), Color.Black.copy(alpha = 0.08f)),
            )
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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
                .background(heroCardBg)
                .border(width = 1.dp, brush = heroBorderBrush, shape = heroShape)
        } else {
            Modifier.fillMaxWidth()
        }

        val innerContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                    )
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

                Spacer(modifier = Modifier.height(14.dp))

                if (formFactor == SonyFormFactor.TRUE_WIRELESS) {
                    when {
                        // Connected/connecting without RFCOMM data yet -> show clean waiting hint (no fake 2 buds)
                        (isConnecting || isConnected) && !bat.hasAnyEarbudOrCase && !bat.isSingleFallbackOnly -> {
                            Row(
                                modifier = Modifier.padding(vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = heroMuted,
                                )
                                Text(
                                    text = "Đang đọc mức pin…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = heroMuted,
                                )
                            }
                        }

                        // OS single-battery fallback when RFCOMM is busy -> show 1 unified device level
                        bat.isSingleFallbackOnly -> {
                            if (showProductImages) {
                                FloatingProductImage(
                                    animKey = "dash_${modelKey}_FALLBACK",
                                    drawableRes = R.drawable.img_xm4_case,
                                    contentDesc = stringResource(R.string.cd_charging_case),
                                    height = 98.dp,
                                    delayMs = 0L,
                                    reversePhase = false,
                                    isCase = true,
                                    modifier = Modifier.size(98.dp),
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                            MinimalBatteryColumn(
                                label = "Tai nghe",
                                level = bat.single,
                                isCharging = bat.singleCharging,
                                textColor = heroPrimary,
                                mutedText = heroMuted,
                            )
                        }

                        // Disconnected idle showcase OR real active slot(s) only!
                        else -> {
                            val showLeft = if (!bat.hasAnyData) true else bat.showLeftSlot
                            val showCase = if (!bat.hasAnyData) true else bat.showCaseSlot
                            val showRight = if (!bat.hasAnyData) true else bat.showRightSlot
                            val activeCount = (if (showLeft) 1 else 0) + (if (showCase) 1 else 0) + (if (showRight) 1 else 0)

                            if (showProductImages && activeCount > 0) {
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
                                            height = if (activeCount == 1) 96.dp else 86.dp,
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
                                            height = if (activeCount == 1) 104.dp else 100.dp,
                                            delayMs = if (showLeft) 50L else 0L,
                                            reversePhase = false,
                                            isCase = true,
                                            modifier = Modifier.weight(if (activeCount == 1) 1f else 1.18f),
                                        )
                                    }
                                    if (showRight) {
                                        val rDelay = (if (showLeft) 50L else 0L) + (if (showCase) 50L else 0L)
                                        FloatingProductImage(
                                            animKey = "dash_${modelKey}_R",
                                            drawableRes = R.drawable.img_xm4_right_bud,
                                            contentDesc = stringResource(R.string.cd_right_bud),
                                            height = if (activeCount == 1) 96.dp else 86.dp,
                                            delayMs = rDelay,
                                            reversePhase = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                if (showLeft) {
                                    MinimalBatteryColumn(
                                        label = "Trái",
                                        level = bat.left,
                                        isCharging = bat.leftCharging,
                                        textColor = heroPrimary,
                                        mutedText = heroMuted,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (showCase) {
                                    MinimalBatteryColumn(
                                        label = "Hộp sạc",
                                        level = bat.case,
                                        isCharging = bat.caseCharging,
                                        textColor = heroPrimary,
                                        mutedText = heroMuted,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (showRight) {
                                    MinimalBatteryColumn(
                                        label = "Phải",
                                        level = bat.right,
                                        isCharging = bat.rightCharging,
                                        textColor = heroPrimary,
                                        mutedText = heroMuted,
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
                                animKey = "dash_${modelKey}_SINGLE",
                                drawableRes = R.drawable.img_sony_over_ear,
                                contentDesc = stringResource(R.string.cd_headphone),
                                height = 134.dp,
                                delayMs = 0L,
                                reversePhase = false,
                                modifier = Modifier.size(134.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    val level = bat.primarySingleLevel
                    val charging = bat.primarySingleCharging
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
