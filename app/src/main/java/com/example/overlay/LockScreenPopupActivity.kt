package com.example.overlay

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Activity nền trong suốt dùng để hiển thị thẻ Popup Sony nổi mượt mà ngay trên màn hình khóa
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
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = PopupSettings())
            val isDarkCard = when (settings.themeMode) {
                PopupThemeMode.DARK_OBSIDIAN -> true
                PopupThemeMode.LIGHT_CERAMIC -> false
                PopupThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
            }
            SonyBudsTheme(darkTheme = isDarkCard) {
                val liveState by BudsStateRepository.state.collectAsStateWithLifecycle()
                val dismissTick by BudsStateRepository.lockPopupDismissTick.collectAsStateWithLifecycle()
                val scope = rememberCoroutineScope()

                val isPreview = intent?.getBooleanExtra(EXTRA_IS_PREVIEW, false) ?: false
                val overrideModel = intent?.getStringExtra(EXTRA_MODEL_CODE)

                var visible by remember { mutableStateOf(false) }
                var closing by remember { mutableStateOf(false) }
                var dragOffsetY by remember { mutableFloatStateOf(0f) }
                val smoothDragY by animateFloatAsState(
                    targetValue = dragOffsetY,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f),
                    label = "lock_drag_y",
                )
                val initialDismissTick = remember { dismissTick }

                fun dismissSmoothly() {
                    if (closing) return
                    closing = true
                    visible = false
                    scope.launch {
                        delay(220L)
                        finishNoAnim()
                    }
                }

                LaunchedEffect(Unit) {
                    visible = true
                }

                // Tự đóng khi dịch vụ báo ngắt kết nối tai nghe
                LaunchedEffect(dismissTick) {
                    if (dismissTick != initialDismissTick) {
                        dismissSmoothly()
                    }
                }

                // Tự đóng theo thời gian người dùng cài đặt
                LaunchedEffect(settings.autoDismissSeconds, liveState.battery.updatedAtMillis) {
                    val cfg = settingsRepository.settings.first()
                    if (cfg.autoDismissSeconds > 0) {
                        delay(cfg.autoDismissSeconds * 1000L)
                        dismissSmoothly()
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
                        BatteryState(
                            left = 88,
                            right = 92,
                            case = 65,
                            caseCharging = true,
                            dualStatusReceived = true,
                            caseStatusReceived = true,
                        )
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

                val enterEase = remember { CubicBezierEasing(0.18f, 1f, 0.3f, 1f) }
                val exitEase = remember { CubicBezierEasing(0.4f, 0f, 1f, 1f) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .navigationBarsPadding()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { dismissSmoothly() }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    contentAlignment = alignment,
                ) {
                    AnimatedVisibility(
                        visible = visible,
                        enter = slideInVertically(
                            animationSpec = tween(260, easing = enterEase),
                            initialOffsetY = { it / 3 },
                        ) + scaleIn(
                            animationSpec = tween(260, easing = enterEase),
                            initialScale = 0.95f,
                        ) + fadeIn(tween(220)),
                        exit = slideOutVertically(
                            animationSpec = tween(210, easing = exitEase),
                            targetOffsetY = { it / 2 },
                        ) + scaleOut(
                            animationSpec = tween(210, easing = exitEase),
                            targetScale = 0.96f,
                        ) + fadeOut(tween(180)),
                    ) {
                        HeyMelodyCardMockPreview(
                            deviceInfo = deviceInfo,
                            battery = battery,
                            isDarkCard = isDarkCard,
                            showProductImages = settings.showProductImages,
                            isPreviewBadge = isPreview,
                            isEdgeToEdgeSheet = false,
                            onDismiss = { dismissSmoothly() },
                            onOpenDetails = {
                                startActivity(
                                    Intent(this@LockScreenPopupActivity, MainActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                    }
                                )
                                finishNoAnim()
                            },
                            modifier = Modifier
                                .widthIn(max = 420.dp)
                                .fillMaxWidth()
                                .offset { IntOffset(0, smoothDragY.roundToInt()) }
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragEnd = {
                                            if (dragOffsetY > 110f) {
                                                dismissSmoothly()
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
