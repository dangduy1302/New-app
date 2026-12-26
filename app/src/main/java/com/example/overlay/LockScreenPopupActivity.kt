package com.example.overlay

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.MainActivity
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceCatalog
import com.example.bluetooth.SonyFormFactor
import com.example.data.BudsStateRepository
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode
import com.example.data.SettingsRepository
import com.example.ui.components.HeyMelodyCardMockPreview
import com.example.ui.theme.SonyBudsTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

/**
 * Activity nền trong suốt dùng để hiển thị Popup Sony ngay trên màn hình khóa
 * (do Android chặn TYPE_APPLICATION_OVERLAY hiển thị đè lên Keyguard từ Android 8+).
 */
class LockScreenPopupActivity : ComponentActivity() {

    companion object {
        const val EXTRA_IS_PREVIEW = "extra_is_preview"
        const val EXTRA_MODEL_CODE = "extra_model_code"
    }

    private lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableOnLockScreen()
        enableEdgeToEdge()
        settingsRepository = SettingsRepository(applicationContext)

        setContent {
            SonyBudsTheme {
                val liveState by BudsStateRepository.state.collectAsStateWithLifecycle()
                val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = PopupSettings())
                val dismissTick by BudsStateRepository.lockPopupDismissTick.collectAsStateWithLifecycle()

                val isPreview = intent?.getBooleanExtra(EXTRA_IS_PREVIEW, false) ?: false
                val overrideModel = intent?.getStringExtra(EXTRA_MODEL_CODE)

                var visible by remember { mutableStateOf(false) }
                var dragOffsetY by remember { mutableFloatStateOf(0f) }
                val initialDismissTick = remember { dismissTick }

                LaunchedEffect(Unit) {
                    visible = true
                }

                // Tự đóng khi dịch vụ báo ngắt kết nối tai nghe
                LaunchedEffect(dismissTick) {
                    if (dismissTick != initialDismissTick) {
                        visible = false
                        delay(150L)
                        finishNoAnim()
                    }
                }

                // Tự đóng theo thời gian người dùng cài đặt
                LaunchedEffect(settings.autoDismissSeconds, liveState.battery.updatedAtMillis) {
                    val cfg = settingsRepository.settings.first()
                    if (cfg.autoDismissSeconds > 0) {
                        delay(cfg.autoDismissSeconds * 1000L)
                        visible = false
                        delay(150L)
                        finishNoAnim()
                    }
                }

                val deviceInfo = liveState.detectedDevice
                    ?: overrideModel?.let { code ->
                        SonyDeviceCatalog.previewPresets.firstOrNull { it.modelCode.equals(code, ignoreCase = true) }
                            ?: SonyDeviceCatalog.identify(code)
                    }
                    ?: SonyDeviceCatalog.previewPresets.first()

                val battery = if (liveState.battery.hasAnyData) {
                    liveState.battery
                } else if (isPreview) {
                    if (deviceInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
                        BatteryState(left = 88, right = 92, case = 65, caseCharging = true)
                    } else {
                        BatteryState(single = 84)
                    }
                } else {
                    BatteryState()
                }

                val isDarkCard = when (settings.themeMode) {
                    PopupThemeMode.DARK_OBSIDIAN -> true
                    PopupThemeMode.LIGHT_CERAMIC -> false
                    PopupThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
                }

                val alignment = if (settings.position == PopupPosition.CENTER) {
                    Alignment.Center
                } else {
                    Alignment.BottomCenter
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            visible = false
                            finishNoAnim()
                        },
                    contentAlignment = alignment,
                ) {
                    AnimatedVisibility(
                        visible = visible,
                        enter = slideInVertically(
                            animationSpec = tween(120, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 1f, 0.35f, 1f)),
                            initialOffsetY = { it / 4 },
                        ) + fadeIn(tween(80)),
                        exit = slideOutVertically(
                            animationSpec = tween(120),
                            targetOffsetY = { it / 2 },
                        ) + fadeOut(tween(100)),
                    ) {
                        HeyMelodyCardMockPreview(
                            deviceInfo = deviceInfo,
                            battery = battery,
                            isDarkCard = isDarkCard,
                            showProductImages = settings.showProductImages,
                            isPreviewBadge = isPreview,
                            isEdgeToEdgeSheet = true,
                            onDismiss = {
                                visible = false
                                finishNoAnim()
                            },
                            onOpenDetails = {
                                startActivity(
                                    Intent(this@LockScreenPopupActivity, MainActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                    }
                                )
                                finishNoAnim()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset { IntOffset(0, dragOffsetY.roundToInt()) }
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragEnd = {
                                            if (dragOffsetY > 120f) {
                                                visible = false
                                                finishNoAnim()
                                            } else {
                                                dragOffsetY = 0f
                                            }
                                        },
                                        onVerticalDrag = { _, dragAmount ->
                                            dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                        },
                                    )
                                },
                        )
                    }
                }
            }
        }
    }

    private fun enableOnLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun finishNoAnim() {
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
