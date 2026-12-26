package com.example.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.PathInterpolator
import com.example.MainActivity
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Low-latency, leak-proof WindowManager popup presenter:
 * - Tracks a single process-wide active view so overlays from MainViewModel and BudsMonitorService never stack or get orphaned.
 * - Supports tap-outside-to-dismiss (FLAG_WATCH_OUTSIDE_TOUCH), easy swipe-down dismiss, and safe auto-dismiss re-arming.
 * - Guarantees windowManager.removeView() even if exit animations are cancelled or disabled.
 */
class HeyMelodyOverlayManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val mainLooper = Looper.getMainLooper()
    private val mainHandler = Handler(mainLooper)
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    companion object {
        @Volatile
        private var globalActiveView: HeyMelodyPopupView? = null
        private var globalDismissRunnable: Runnable? = null
        private var globalAutoDismissSeconds: Int = 8
    }

    val isShowing: Boolean
        get() = globalActiveView != null

    private inline fun runOnMainImmediate(crossinline block: () -> Unit) {
        if (Looper.myLooper() == mainLooper) {
            block()
        } else {
            mainHandler.postAtFrontOfQueue { block() }
        }
    }

    fun showOrUpdate(
        deviceInfo: SonyDeviceInfo,
        battery: BatteryState,
        settings: PopupSettings,
        isPreview: Boolean = false,
    ) {
        runOnMainImmediate {
            if (!Settings.canDrawOverlays(appContext)) return@runOnMainImmediate
            globalAutoDismissSeconds = settings.autoDismissSeconds

            val existing = globalActiveView
            if (existing != null) {
                existing.updateDeviceAndBattery(deviceInfo, battery)
                scheduleAutoDismiss(settings.autoDismissSeconds)
                return@runOnMainImmediate
            }

            val d = appContext.resources.displayMetrics.density

            val popup = HeyMelodyPopupView(
                context = appContext,
                deviceInfo = deviceInfo,
                isPreview = isPreview,
                settings = settings,
                onDismissClick = { dismiss() },
                onOpenAppClick = {
                    dismiss()
                    val intent = Intent(appContext, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    appContext.startActivity(intent)
                },
                onInteraction = { cancelAutoDismiss() },
                onInteractionEnd = { scheduleAutoDismiss(globalAutoDismissSeconds) },
            )

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = if (settings.position == PopupPosition.CENTER) {
                    Gravity.CENTER
                } else {
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                }
                x = 0
                y = 0
            }

            runCatching {
                windowManager.addView(popup, params)
                globalActiveView = popup
                popup.updateDeviceAndBattery(deviceInfo, battery)
                // Frame-1 visible instant pop with snappy 140ms glide
                popup.translationY = 44f * d
                popup.alpha = 0.92f
                popup.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(140L)
                    .setInterpolator(PathInterpolator(0.2f, 1f, 0.35f, 1f))
                    .start()

                scheduleAutoDismiss(settings.autoDismissSeconds)
            }
        }
    }

    fun dismiss() {
        runOnMainImmediate {
            cancelAutoDismiss()
            val view = globalActiveView ?: return@runOnMainImmediate
            globalActiveView = null

            val removed = AtomicBoolean(false)
            val safeRemove = Runnable {
                if (removed.compareAndSet(false, true)) {
                    runCatching { windowManager.removeViewImmediate(view) }
                        .onFailure { runCatching { windowManager.removeView(view) } }
                }
            }

            val d = appContext.resources.displayMetrics.density
            view.animate().cancel()
            view.animate()
                .translationY(80f * d)
                .alpha(0f)
                .setDuration(120L)
                .withEndAction { safeRemove.run() }
                .start()

            // Guaranteed fallback in case animator is cancelled or disabled on system settings
            mainHandler.postDelayed(safeRemove, 180L)
        }
    }

    private fun scheduleAutoDismiss(seconds: Int) {
        cancelAutoDismiss()
        if (seconds <= 0) return
        val runnable = Runnable { dismiss() }
        globalDismissRunnable = runnable
        mainHandler.postDelayed(runnable, seconds * 1000L)
    }

    private fun cancelAutoDismiss() {
        globalDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        globalDismissRunnable = null
    }
}
