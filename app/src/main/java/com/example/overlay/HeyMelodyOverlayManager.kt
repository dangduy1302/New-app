package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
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
 * Quản lý hiển thị cửa sổ nổi Popup Liquid Glass qua WindowManager.
 * Giữ nguyên chữ ký hàm để tương thích hoàn toàn với BudsMonitorService bản cũ.
 */
class HeyMelodyOverlayManager(private val context: Context) {

    companion object {
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile
        private var activeView: HeyMelodyPopupView? = null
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
            if (existing != null && !isDismissing) {
                existing.updateDeviceAndBattery(deviceInfo, battery)
                scheduleAutoDismiss(settings.autoDismissSeconds)
                return@post
            }

            if (existing != null) {
                safeRemove(existing)
                activeView = null
                isDismissing = false
            }

            addPopupWindow(deviceInfo, battery, settings, isPreview, animateIn = true)
        }
    }

    /** Làm mới màu sắc ngay lập tức khi đổi Trắng / Đen / Hệ thống lúc popup đang hiển thị. */
    fun refreshTheme(settings: PopupSettings) {
        mainHandler.post {
            val view = activeView ?: return@post
            val info = lastDeviceInfo ?: return@post
            val bat = lastBattery ?: return@post
            safeRemove(view)
            activeView = null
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
        val maxCardWidth = (420 * d).toInt()
        val cardWidth = min(screenWidth - (28 * d).toInt(), maxCardWidth)

        val popup = HeyMelodyPopupView(
            context = context,
            deviceInfo = deviceInfo,
            isPreview = isPreview,
            settings = settings,
            onDismissClick = { dismiss() },
            onOpenAppClick = {
                dismiss()
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                context.startActivity(intent)
            },
            onInteraction = {
                if (settings.autoDismissSeconds > 0) {
                    scheduleAutoDismiss(settings.autoDismissSeconds)
                }
            },
        )

        popup.setOnTouchListener { _, event ->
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
            fitInsetsTypes = WindowInsets.Type.navigationBars()
            if (settings.position == PopupPosition.CENTER) {
                gravity = Gravity.CENTER
                y = 0
            } else {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = (16 * d).toInt().coerceAtLeast(if (navInsetBottom > 0) (16 * d).toInt() else (18 * d).toInt())
            }
        }

        runCatching {
            windowManager.addView(popup, params)
            activeView = popup
            isDismissing = false
            popup.updateDeviceAndBattery(deviceInfo, battery)

            if (animateIn) {
                popup.translationY = 160f * d
                popup.scaleX = 0.90f
                popup.scaleY = 0.90f
                popup.alpha = 0f
                popup.animate()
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
            view.animate()
                .translationY(140f * d)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .alpha(0f)
                .setDuration(210L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .withEndAction {
                    safeRemove(view)
                    if (activeView === view) activeView = null
                    isDismissing = false
                }
                .start()

            mainHandler.postDelayed({
                if (activeView === view) {
                    safeRemove(view)
                    activeView = null
                    isDismissing = false
                }
            }, 340L)
        }
    }

    private fun safeRemove(view: HeyMelodyPopupView) {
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
