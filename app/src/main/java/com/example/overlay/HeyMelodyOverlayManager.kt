package com.example.overlay

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import com.example.MainActivity
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/**
 * Smooth, leak-proof WindowManager floating popup presenter:
 * - Sized cleanly inside screen width with side margins (never overflows).
 * - Positioned slightly above the navigation bar using WindowInsets safe-area fitting.
 * - Uses hardware-layered smooth enter (260ms) and exit (210ms) glide transitions.
 * - Guarantees windowManager.removeView() even if animations are cancelled or disabled.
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

    private fun computeSafePopupWidthPx(density: Float): Int {
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        val usableWidth = (metrics.bounds.width() - insets.left - insets.right).coerceAtLeast(1)
        val sideMargins = (28f * density).toInt() // 14dp on each side
        val maxCardWidth = (420f * density).toInt()
        return min((usableWidth - sideMargins).coerceAtLeast((240f * density).toInt()), maxCardWidth)
    }

    private fun resolveIsDark(settings: PopupSettings): Boolean {
        return when (settings.themeMode) {
            PopupThemeMode.LIGHT_CERAMIC -> false
            PopupThemeMode.DARK_OBSIDIAN -> true
            PopupThemeMode.FOLLOW_SYSTEM -> {
                val nightMask = appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightMask == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    fun refreshTheme(settings: PopupSettings) {
        runOnMainImmediate {
            globalActiveView?.applyTheme(resolveIsDark(settings))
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
            val isDark = resolveIsDark(settings)

            val existing = globalActiveView
            if (existing != null) {
                existing.applyTheme(isDark)
                existing.updateDeviceAndBattery(deviceInfo, battery)
                scheduleAutoDismiss(settings.autoDismissSeconds)
                return@runOnMainImmediate
            }

            val d = appContext.resources.displayMetrics.density
            val cardWidth = computeSafePopupWidthPx(d)

            val popup = HeyMelodyPopupView(
                context = appContext,
                deviceInfo = deviceInfo,
                isPreview = isPreview,
                settings = settings,
                initialDark = isDark,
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
                cardWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT,
            ).apply {
                // Respect system navigation bar, status bar, and display cutout automatically (minSdk 34)
                fitInsetsTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                fitInsetsSides = WindowInsets.Side.all()

                gravity = if (settings.position == PopupPosition.CENTER) {
                    Gravity.CENTER
                } else {
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                }
                x = 0
                // Float cleanly 14dp above the navigation bar (zero overlap with gesture pill or 3-button nav)
                y = if (settings.position == PopupPosition.CENTER) 0 else (14f * d).toInt()
            }

            runCatching {
                windowManager.addView(popup, params)
                globalActiveView = popup
                popup.updateDeviceAndBattery(deviceInfo, battery)

                // Silky hardware-layered glide-in
                popup.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                popup.translationY = 56f * d
                popup.scaleX = 0.95f
                popup.scaleY = 0.95f
                popup.alpha = 0f
                popup.animate()
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(260L)
                    .setInterpolator(PathInterpolator(0.18f, 1f, 0.3f, 1f))
                    .withEndAction {
                        popup.setLayerType(View.LAYER_TYPE_NONE, null)
                    }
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
                    view.setLayerType(View.LAYER_TYPE_NONE, null)
                    runCatching { windowManager.removeViewImmediate(view) }
                        .onFailure { runCatching { windowManager.removeView(view) } }
                }
            }

            val d = appContext.resources.displayMetrics.density
            view.animate().cancel()
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            view.animate()
                .translationY(76f * d)
                .scaleX(0.96f)
                .scaleY(0.96f)
                .alpha(0f)
                .setDuration(210L)
                .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
                .withEndAction { safeRemove.run() }
                .start()

            // Guaranteed fallback in case animator is cancelled or disabled on system settings
            mainHandler.postDelayed(safeRemove, 270L)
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
