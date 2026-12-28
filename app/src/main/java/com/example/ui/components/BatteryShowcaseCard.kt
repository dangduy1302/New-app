package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyFormFactor
import com.example.data.BudsLiveState
import com.example.data.ConnectionStatus
import com.example.ui.theme.BatteryAmber
import com.example.ui.theme.BatteryLowCoral
import com.example.ui.theme.HeyEmeraldBright
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ComposeMotionKind {
    LEFT_BUD,
    RIGHT_BUD,
    CASE,
    OVER_EAR,
}

@Composable
fun BatteryShowcaseCard(
    liveState: BudsLiveState,
    showProductImages: Boolean,
    yieldToSoundConnect: Boolean,
    onPreviewPopup: () -> Unit,
    onToggleService: () -> Unit,
    onToggleYieldMode: () -> Unit,
    onRefreshBattery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isConnected = liveState.connectionStatus == ConnectionStatus.CONNECTED
    val isConnecting = liveState.connectionStatus == ConnectionStatus.CONNECTING
    val detected = liveState.detectedDevice
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.4f

    val infiniteTransition = rememberInfiniteTransition(label = "status_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )

    val statusColor = when {
        isConnected -> HeyEmeraldBright
        isConnecting -> BatteryAmber
        liveState.connectionStatus == ConnectionStatus.ERROR -> BatteryLowCoral
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val statusText = when {
        isConnected -> {
            val formLabel = when (detected?.formFactor) {
                SonyFormFactor.OVER_EAR -> "Chụp tai"
                SonyFormFactor.NECKBAND -> "Vòng cổ"
                SonyFormFactor.TRUE_WIRELESS -> "True Wireless"
                null -> null
            }
            if (formLabel != null) "${stringResource(R.string.status_connected)} • $formLabel"
            else stringResource(R.string.status_connected)
        }
        isConnecting -> stringResource(R.string.status_connecting)
        liveState.serviceRunning -> stringResource(R.string.status_waiting)
        else -> stringResource(R.string.status_service_off)
    }

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 32.dp,
        contentPadding = 22.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = detected?.displayName ?: stringResource(R.string.device_model_name),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (detected != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = detected.seriesTag,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                statusColor.copy(
                                    alpha = if (isConnected || isConnecting) pulseAlpha else 0.7f
                                )
                            ),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = statusColor,
                    )
                }
            }

            if (liveState.battery.updatedAtMillis > 0L) {
                val timeLabel = SimpleDateFormat("HH:mm", Locale.getDefault())
                    .format(Date(liveState.battery.updatedAtMillis))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }

        if (!liveState.statusDetail.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = liveState.statusDetail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        BatteryDisplayForFormFactor(
            formFactor = detected?.formFactor ?: SonyFormFactor.TRUE_WIRELESS,
            battery = liveState.battery,
            showProductImages = showProductImages,
            isDarkCard = isDarkSurface,
            animateFloat = true,
        )

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiquidGlassPillButton(
                text = stringResource(R.string.action_preview_popup),
                primary = true,
                height = 48.dp,
                onClick = onPreviewPopup,
                modifier = Modifier.weight(1f),
                testTag = "preview_popup_button",
            )

            LiquidGlassPillButton(
                text = if (liveState.serviceRunning) "Tắt" else "Bật",
                leadingIcon = if (liveState.serviceRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                primary = false,
                height = 48.dp,
                onClick = onToggleService,
                testTag = "service_toggle_button",
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (yieldToSoundConnect) {
                    "Nhường kênh: Bật (Sound Connect)"
                } else {
                    "Giữ kênh đọc pin liên tục"
                },
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = if (yieldToSoundConnect) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (yieldToSoundConnect) HeyEmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (yieldToSoundConnect) {
                                HeyEmeraldBright.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                        .then(
                            if (yieldToSoundConnect) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = HeyEmeraldBright.copy(alpha = 0.65f),
                                    shape = CircleShape,
                                )
                            } else {
                                Modifier
                            }
                        )
                        .testTag("yield_channel_button")
                        .clickable(onClick = onToggleYieldMode),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = "Chế độ nhường kênh cho Sony Sound Connect",
                        tint = if (yieldToSoundConnect) HeyEmeraldBright else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }

                if (liveState.serviceRunning) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag("refresh_battery_button")
                            .clickable(onClick = onRefreshBattery),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.action_refresh_battery),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BatteryDisplayForFormFactor(
    formFactor: SonyFormFactor,
    battery: BatteryState,
    showProductImages: Boolean,
    isDarkCard: Boolean,
    modifier: Modifier = Modifier,
    animateFloat: Boolean = true,
) {
    if (formFactor == SonyFormFactor.TRUE_WIRELESS) {
        val hasLeft = battery.left in 1..100 || (battery.left == 0 && battery.leftCharging)
        val hasRight = battery.right in 1..100 || (battery.right == 0 && battery.rightCharging)
        when {
            hasLeft && !hasRight -> {
                Row(
                    modifier = modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    BatteryUnitTile(
                        label = stringResource(R.string.label_left_bud),
                        level = battery.left,
                        isCharging = battery.leftCharging,
                        drawableRes = R.drawable.img_xm4_left_bud,
                        imageDescription = stringResource(R.string.cd_left_bud),
                        showProductImage = showProductImages,
                        isDarkCard = isDarkCard,
                        imageSize = 86.dp,
                        motionKind = ComposeMotionKind.LEFT_BUD,
                        animateFloat = animateFloat,
                        modifier = Modifier.weight(1f),
                    )
                    BatteryUnitTile(
                        label = stringResource(R.string.label_charging_case),
                        level = battery.case,
                        isCharging = battery.caseCharging,
                        drawableRes = R.drawable.img_xm4_case,
                        imageDescription = stringResource(R.string.cd_charging_case),
                        showProductImage = showProductImages,
                        isDarkCard = isDarkCard,
                        imageSize = 96.dp,
                        motionKind = ComposeMotionKind.CASE,
                        animateFloat = animateFloat,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            hasRight && !hasLeft -> {
                Row(
                    modifier = modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    BatteryUnitTile(
                        label = stringResource(R.string.label_charging_case),
                        level = battery.case,
                        isCharging = battery.caseCharging,
                        drawableRes = R.drawable.img_xm4_case,
                        imageDescription = stringResource(R.string.cd_charging_case),
                        showProductImage = showProductImages,
                        isDarkCard = isDarkCard,
                        imageSize = 96.dp,
                        motionKind = ComposeMotionKind.CASE,
                        animateFloat = animateFloat,
                        modifier = Modifier.weight(1f),
                    )
                    BatteryUnitTile(
                        label = stringResource(R.string.label_right_bud),
                        level = battery.right,
                        isCharging = battery.rightCharging,
                        drawableRes = R.drawable.img_xm4_right_bud,
                        imageDescription = stringResource(R.string.cd_right_bud),
                        showProductImage = showProductImages,
                        isDarkCard = isDarkCard,
                        imageSize = 86.dp,
                        motionKind = ComposeMotionKind.RIGHT_BUD,
                        animateFloat = animateFloat,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            else -> {
                Row(
                    modifier = modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    BatteryUnitTile(
                        label = stringResource(R.string.label_left_bud),
                        level = if (hasLeft) battery.left else -1,
                        isCharging = battery.leftCharging,
                        drawableRes = R.drawable.img_xm4_left_bud,
                        imageDescription = stringResource(R.string.cd_left_bud),
                        showProductImage = showProductImages,
                        isDarkCard = isDarkCard,
                        imageSize = 76.dp,
                        motionKind = ComposeMotionKind.LEFT_BUD,
                        animateFloat = animateFloat,
                        modifier = Modifier.weight(1f),
                    )
                    BatteryUnitTile(
                        label = stringResource(R.string.label_charging_case),
                        level = battery.case,
                        isCharging = battery.caseCharging,
                        drawableRes = R.drawable.img_xm4_case,
                        imageDescription = stringResource(R.string.cd_charging_case),
                        showProductImage = showProductImages,
                        isDarkCard = isDarkCard,
                        imageSize = 88.dp,
                        motionKind = ComposeMotionKind.CASE,
                        animateFloat = animateFloat,
                        modifier = Modifier.weight(1f),
                    )
                    BatteryUnitTile(
                        label = stringResource(R.string.label_right_bud),
                        level = if (hasRight) battery.right else -1,
                        isCharging = battery.rightCharging,
                        drawableRes = R.drawable.img_xm4_right_bud,
                        imageDescription = stringResource(R.string.cd_right_bud),
                        showProductImage = showProductImages,
                        isDarkCard = isDarkCard,
                        imageSize = 76.dp,
                        motionKind = ComposeMotionKind.RIGHT_BUD,
                        animateFloat = animateFloat,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    } else {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val label = if (formFactor == SonyFormFactor.OVER_EAR) {
                stringResource(R.string.label_headphone)
            } else {
                stringResource(R.string.label_neckband)
            }
            BatteryUnitTile(
                label = label,
                level = battery.primarySingleLevel,
                isCharging = battery.primarySingleCharging,
                drawableRes = R.drawable.img_sony_over_ear,
                imageDescription = stringResource(R.string.cd_headphone),
                showProductImage = showProductImages,
                isDarkCard = isDarkCard,
                imageSize = 122.dp,
                motionKind = ComposeMotionKind.OVER_EAR,
                animateFloat = animateFloat,
            )
        }
    }
}

@Composable
private fun BatteryUnitTile(
    label: String,
    level: Int,
    isCharging: Boolean,
    drawableRes: Int,
    imageDescription: String,
    showProductImage: Boolean,
    isDarkCard: Boolean,
    motionKind: ComposeMotionKind,
    modifier: Modifier = Modifier,
    imageSize: Dp = 108.dp,
    animateFloat: Boolean = true,
) {
    val valid = level in 0..100
    val animatedFraction by animateFloatAsState(
        targetValue = if (valid) (level / 100f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
        label = "battery_fraction",
    )

    // Pop-in nhẹ khi chuyển model
    var appeared by remember(drawableRes) { mutableStateOf(false) }
    LaunchedEffect(drawableRes) { appeared = true }
    val enterScale by animateFloatAsState(
        targetValue = if (appeared) 1f else 0.78f,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "enter_scale",
    )

    // Hoạt ảnh xoay 3D + nghiêng + lơ lửng kiểu AirPods
    val showcase = rememberInfiniteTransition(label = "showcase_${motionKind.name}")
    val bobY by showcase.animateFloat(
        initialValue = 0f,
        targetValue = if (animateFloat) -6.5f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (motionKind) {
                    ComposeMotionKind.CASE -> 2900
                    ComposeMotionKind.OVER_EAR -> 3100
                    else -> 2500
                },
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bob_y",
    )
    val pulseScale by showcase.animateFloat(
        initialValue = 1f,
        targetValue = if (animateFloat) 1.045f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_scale",
    )
    val rotZ by showcase.animateFloat(
        initialValue = when (motionKind) {
            ComposeMotionKind.LEFT_BUD -> if (animateFloat) -3.5f else 0f
            ComposeMotionKind.RIGHT_BUD -> if (animateFloat) 3.5f else 0f
            else -> 0f
        },
        targetValue = when (motionKind) {
            ComposeMotionKind.LEFT_BUD -> if (animateFloat) 4.5f else 0f
            ComposeMotionKind.RIGHT_BUD -> if (animateFloat) -4.5f else 0f
            else -> 0f
        },
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "rot_z",
    )
    val rotY by showcase.animateFloat(
        initialValue = when (motionKind) {
            ComposeMotionKind.CASE -> if (animateFloat) -10f else 0f
            ComposeMotionKind.OVER_EAR -> if (animateFloat) -13f else 0f
            else -> 0f
        },
        targetValue = when (motionKind) {
            ComposeMotionKind.CASE -> if (animateFloat) 10f else 0f
            ComposeMotionKind.OVER_EAR -> if (animateFloat) 13f else 0f
            else -> 0f
        },
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (motionKind == ComposeMotionKind.CASE) 3600 else 3800,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "rot_y",
    )

    val density = LocalDensity.current.density
    val ringAccent = when {
        !valid -> if (isDarkCard) Color.White.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.14f)
        !isCharging && level < 20 -> BatteryLowCoral
        isDarkCard -> Color.White
        else -> Color(0xFF09090B)
    }
    val trackColor = if (isDarkCard) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.10f)
    val primaryTextColor = if (isDarkCard) Color.White else Color(0xFF09090B)
    val secondaryTextColor = if (isDarkCard) Color(0xFFA1A1AA) else Color(0xFF6E6E73)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showProductImage) {
            val slotHeight = if (motionKind == ComposeMotionKind.OVER_EAR) 140.dp else 118.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(slotHeight),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Image(
                    painter = painterResource(id = drawableRes),
                    contentDescription = imageDescription,
                    modifier = Modifier
                        .size(imageSize)
                        .graphicsLayer {
                            translationY = bobY * density
                            scaleX = enterScale * pulseScale
                            scaleY = enterScale * pulseScale
                            rotationZ = rotZ
                            rotationY = rotY
                            cameraDistance = 14f * density
                        },
                    contentScale = ContentScale.Fit,
                )
            }
        } else {
            val slotHeight = if (motionKind == ComposeMotionKind.OVER_EAR) 116.dp else 100.dp
            val ringSize = if (imageSize >= 110.dp) 92.dp else 70.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(slotHeight),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.size(ringSize),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeWidth = 4.5.dp.toPx()
                        drawArc(
                            color = trackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                        if (valid) {
                            drawArc(
                                color = ringAccent,
                                startAngle = -90f,
                                sweepAngle = animatedFraction * 360f,
                                useCenter = false,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                            )
                        }
                    }
                    Text(
                        text = if (valid) "$level%" else "--",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.5.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = when {
                            !valid -> secondaryTextColor
                            !isCharging && level < 20 -> BatteryLowCoral
                            else -> primaryTextColor
                        },
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Spacer(modifier = Modifier.width(18.dp))
            Text(
                text = if (valid) "$level%" else "--",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = when {
                    !valid -> secondaryTextColor
                    !isCharging && level < 20 -> BatteryLowCoral
                    else -> primaryTextColor
                },
                maxLines = 1,
            )
            Box(
                modifier = Modifier.width(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isCharging && valid) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = stringResource(R.string.label_charging),
                        tint = HeyEmeraldBright,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        val isBudSideBadge = motionKind == ComposeMotionKind.LEFT_BUD || motionKind == ComposeMotionKind.RIGHT_BUD
        if (isBudSideBadge) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFD93025)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = primaryTextColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        } else {
            Box(
                modifier = Modifier.height(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = primaryTextColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}
