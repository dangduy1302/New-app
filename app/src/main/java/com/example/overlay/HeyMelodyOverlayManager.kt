package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import com.example.MainActivity
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import kotlin.math.min

/**
 * Quản lý hiển thị cửa sổ nổi Popup qua WindowManager:
 * - BOTTOM / CENTER: thẻ kính Liquid Glass (HeyMelodyPopupView).
 * - ISLAND: viên nang đen "Trên đảo" dãn ra/co vào từ chính giọt nước camera (OriginIslandPopupView).
 */
class HeyMelodyOverlayManager(private val context: Context) {

    companion object {
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile
        private var activeView: View? = null
        @Volatile
        private var activePosition: PopupPosition? = null
        @Volatile
        private var dismissRunnable: Runnable? = null
        @Volatile
        private var lastDeviceInfo: SonyDeviceInfo? = null
        @Volatile
        private var lastBattery: BatteryState? = null
        @Volatile
        private var lastIsPreview: Boolean = false
        @Volatile
        private var isDismissing: Boolean = false
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    val isShowing: Boolean
        get() = activeView != null

    fun showOrUpdate(
        deviceInfo: SonyDeviceInfo,
        battery: BatteryState,
        settings: PopupSettings,
        isPreview: Boolean = false,
    ) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post

            lastDeviceInfo = deviceInfo
            lastBattery = battery
            lastIsPreview = isPreview

            val existing = activeView
            if (existing != null && !isDismissing && activePosition == settings.position) {
                when (existing) {
                    is HeyMelodyPopupView -> existing.updateDeviceAndBattery(deviceInfo, battery)
                    is OriginIslandPopupView -> existing.updateDeviceAndBattery(deviceInfo, battery)
                }
                scheduleAutoDismiss(settings.autoDismissSeconds)
                return@post
            }

            if (existing != null) {
                safeRemove(existing)
                activeView = null
                activePosition = null
                isDismissing = false
            }

            addPopupWindow(deviceInfo, battery, settings, isPreview, animateIn = true)
        }
    }

    /** Làm mới màu sắc / vị trí ngay lập tức khi đổi giao diện lúc popup đang hiển thị. */
    fun refreshTheme(settings: PopupSettings) {
        mainHandler.post {
            val view = activeView ?: return@post
            val info = lastDeviceInfo ?: return@post
            val bat = lastBattery ?: return@post
            safeRemove(view)
            activeView = null
            activePosition = null
            isDismissing = false
            addPopupWindow(info, bat, settings, lastIsPreview, animateIn = false)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addPopupWindow(
        deviceInfo: SonyDeviceInfo,
        battery: BatteryState,
        settings: PopupSettings,
        isPreview: Boolean,
        animateIn: Boolean,
    ) {
        val d = context.resources.displayMetrics.density
        val metrics = windowManager.currentWindowMetrics
        val navInsetBottom = metrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
        val screenWidth = metrics.bounds.width()
        val isIsland = settings.position == PopupPosition.ISLAND

        val cutoutRect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            metrics.windowInsets.displayCutout?.boundingRects
                ?.filter { it.top < screenWidth / 4 && it.height() > 0 }
                ?.minByOrNull { kotlin.math.abs((it.left + it.right) / 2 - screenWidth / 2) }
        } else {
            null
        }

        val islandPillHeightPx = if (cutoutRect != null) {
            (cutoutRect.height() + (4 * d).toInt()).coerceIn((28 * d).toInt(), (38 * d).toInt())
        } else {
            (32 * d).toInt()
        }
        val islandGapPx = if (cutoutRect != null) {
            (cutoutRect.width() + (10 * d).toInt()).coerceIn(islandPillHeightPx, (58 * d).toInt())
        } else {
            islandPillHeightPx
        }
        val islandTopY = if (cutoutRect != null) {
            (cutoutRect.top - (islandPillHeightPx - cutoutRect.height()) / 2).coerceAtLeast((2 * d).toInt())
        } else {
            (8 * d).toInt()
        }
        val islandOffsetX = if (cutoutRect != null) {
            ((cutoutRect.left + cutoutRect.right) / 2) - (screenWidth / 2)
        } else {
            0
        }

        val cardWidth = if (isIsland) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            min(screenWidth - (28 * d).toInt(), (420 * d).toInt())
        }

        val openAppAction = {
            dismiss()
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(intent)
        }
        val interactionAction = {
            if (settings.autoDismissSeconds > 0) {
                scheduleAutoDismiss(settings.autoDismissSeconds)
            }
        }

        val popupView: View = if (isIsland) {
            OriginIslandPopupView(
                context = context,
                deviceInfo = deviceInfo,
                isPreview = isPreview,
                pillHeightPx = islandPillHeightPx,
                cutoutGapPx = islandGapPx,
                onDismissClick = { dismiss() },
                onOpenAppClick = openAppAction,
                onInteraction = interactionAction,
            )
        } else {
            HeyMelodyPopupView(
                context = context,
                deviceInfo = deviceInfo,
                isPreview = isPreview,
                settings = settings,
                onDismissClick = { dismiss() },
                onOpenAppClick = openAppAction,
                onInteraction = interactionAction,
            )
        }

        popupView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                dismiss()
                true
            } else {
                false
            }
        }

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

        val params = WindowManager.LayoutParams(
            cardWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            when (settings.position) {
                PopupPosition.ISLAND -> {
                    fitInsetsTypes = 0
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    x = islandOffsetX
                    y = islandTopY
                }
                PopupPosition.CENTER -> {
                    fitInsetsTypes = WindowInsets.Type.navigationBars()
                    gravity = Gravity.CENTER
                    y = 0
                }
                PopupPosition.BOTTOM -> {
                    fitInsetsTypes = WindowInsets.Type.navigationBars()
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = (16 * d).toInt().coerceAtLeast(if (navInsetBottom > 0) (16 * d).toInt() else (18 * d).toInt())
                }
            }
        }

        runCatching {
            windowManager.addView(popupView, params)
            activeView = popupView
            activePosition = settings.position
            isDismissing = false

            when (popupView) {
                is HeyMelodyPopupView -> popupView.updateDeviceAndBattery(deviceInfo, battery)
                is OriginIslandPopupView -> {
                    popupView.updateDeviceAndBattery(deviceInfo, battery)
                    popupView.animateExpandIn(animate = animateIn)
                }
            }

            if (animateIn && popupView !is OriginIslandPopupView) {
                popupView.translationY = 160f * d
                popupView.scaleX = 0.90f
                popupView.scaleY = 0.90f
                popupView.alpha = 0f
                popupView.animate()
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(380L)
                    .setInterpolator(OvershootInterpolator(0.85f))
                    .start()
            }

            scheduleAutoDismiss(settings.autoDismissSeconds)
        }
    }

    fun dismiss() {
        mainHandler.post {
            cancelAutoDismiss()
            val view = activeView ?: return@post
            if (isDismissing) return@post
            isDismissing = true
            val d = context.resources.displayMetrics.density
            view.animate().cancel()

            if (view is OriginIslandPopupView) {
                view.animateCollapseOut {
                    safeRemove(view)
                    if (activeView === view) {
                        activeView = null
                        activePosition = null
                    }
                    isDismissing = false
                }
            } else {
                view.animate()
                    .translationY(140f * d)
                    .scaleX(0.92f)
                    .scaleY(0.92f)
                    .alpha(0f)
                    .setDuration(210L)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .withEndAction {
                        safeRemove(view)
                        if (activeView === view) {
                            activeView = null
                            activePosition = null
                        }
                        isDismissing = false
                    }
                    .start()
            }

            mainHandler.postDelayed({
                if (activeView === view) {
                    safeRemove(view)
                    activeView = null
                    activePosition = null
                    isDismissing = false
                }
            }, 380L)
        }
    }

    private fun safeRemove(view: View) {
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun scheduleAutoDismiss(seconds: Int) {
        cancelAutoDismiss()
        if (seconds <= 0) return
        val runnable = Runnable { dismiss() }
        dismissRunnable = runnable
        mainHandler.postDelayed(runnable, seconds * 1000L)
    }

    private fun cancelAutoDismiss() {
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
    }
}
