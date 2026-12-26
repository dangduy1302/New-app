package com.example.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.bluetooth.SonyFormFactor
import com.example.data.PopupSettings
import kotlin.math.abs

/**
 * Compact floating rounded popup card:
 * - Rounded on all 4 corners, sits cleanly inside screen width and slightly above navigation bar.
 * - Shows ONLY active earbud(s) & case (never fakes 2 earbuds while loading or on OS fallback).
 * - Silky 60/120fps subtle 3D tilt-in + breathing float (no jarring 360° spin stutter).
 */
@SuppressLint("ViewConstructor")
class HeyMelodyPopupView(
    context: Context,
    private var deviceInfo: SonyDeviceInfo,
    private val isPreview: Boolean,
    private val settings: PopupSettings,
    initialDark: Boolean,
    private val onDismissClick: () -> Unit,
    @Suppress("UNUSED_PARAMETER") private val onOpenAppClick: () -> Unit,
    private val onInteraction: () -> Unit,
    private val onInteractionEnd: () -> Unit = {},
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private val sansFont = runCatching { ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) }.getOrNull()

    private var isDarkTheme: Boolean = initialDark
    private var sheetColor: Int = 0
    private var strokeColor: Int = 0
    private var handleColor: Int = 0
    private var primaryText: Int = 0
    private var mutedText: Int = 0
    private var lowBatteryText: Int = 0

    private val handleView: View
    private val titleView: TextView
    private val bodyContainer: LinearLayout
    private val runningAnimators = mutableListOf<Animator>()

    private var leftPct: TextView? = null
    private var casePct: TextView? = null
    private var rightPct: TextView? = null
    private var leftLabel: TextView? = null
    private var caseLabel: TextView? = null
    private var rightLabel: TextView? = null
    private var singlePct: TextView? = null
    private var singleSub: TextView? = null
    private var loadingSpinner: ProgressBar? = null
    private var loadingHint: TextView? = null
    private var lastBattery: BatteryState = BatteryState()
    private var currentSlotMask: Int = Int.MIN_VALUE
    private var lastFormFactor: SonyFormFactor = deviceInfo.formFactor

    private var dragStartY = 0f

    private val subtitleView: TextView

    init {
        orientation = VERTICAL
        minimumHeight = (320 * d).toInt()
        setPadding((20 * d).toInt(), (12 * d).toInt(), (20 * d).toInt(), (26 * d).toInt())

        resolvePalette(isDarkTheme)

        background = GradientDrawable().apply {
            setColor(sheetColor)
            cornerRadius = 32f * d
            setStroke((1 * d).toInt().coerceAtLeast(1), strokeColor)
        }
        elevation = 18 * d
        clipToOutline = true
        clipChildren = false

        // Subtle drag handle
        handleView = View(context).apply {
            background = GradientDrawable().apply {
                setColor(handleColor)
                cornerRadius = 2f * d
            }
        }
        addView(
            handleView,
            LayoutParams((36 * d).toInt(), (4 * d).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (18 * d).toInt()
            },
        )

        // Clean centered model title
        titleView = TextView(context).apply {
            text = cleanModelLabel(deviceInfo)
            textSize = 23f
            letterSpacing = -0.025f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setTextColor(primaryText)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        subtitleView = TextView(context).apply {
            text = if (isPreview) "Xem thử" else "Đã kết nối"
            textSize = 13f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT, Typeface.NORMAL)
            setTextColor(mutedText)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        addView(
            subtitleView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (3 * d).toInt()
            },
        )

        bodyContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = (208 * d).toInt()
            clipChildren = false
        }
        addView(
            bodyContainer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (14 * d).toInt()
            },
        )
    }

    private fun resolvePalette(dark: Boolean) {
        if (dark) {
            sheetColor = 0xFF111114.toInt()
            strokeColor = 0x28FFFFFF
            handleColor = 0x38FFFFFF
            primaryText = 0xFFFFFFFF.toInt()
            mutedText = 0xFFA1A1A6.toInt()
            lowBatteryText = 0xFFFF6B6B.toInt()
        } else {
            sheetColor = 0xFFFFFFFF.toInt()
            strokeColor = 0x16000000
            handleColor = 0x22111114
            primaryText = 0xFF111114.toInt()
            mutedText = 0xFF6E6E73.toInt()
            lowBatteryText = 0xFFD93025.toInt()
        }
    }

    fun applyTheme(isDark: Boolean) {
        if (isDarkTheme == isDark) return
        isDarkTheme = isDark
        resolvePalette(isDark)

        (background as? GradientDrawable)?.apply {
            setColor(sheetColor)
            setStroke((1 * d).toInt().coerceAtLeast(1), strokeColor)
        }
        (handleView.background as? GradientDrawable)?.setColor(handleColor)
        titleView.setTextColor(primaryText)
        subtitleView.setTextColor(mutedText)
        leftLabel?.setTextColor(mutedText)
        caseLabel?.setTextColor(mutedText)
        rightLabel?.setTextColor(mutedText)
        singleSub?.setTextColor(mutedText)
        loadingHint?.setTextColor(mutedText)
        loadingSpinner?.indeterminateTintList = ColorStateList.valueOf(mutedText)

        // Re-apply battery value text colors cleanly
        if (deviceInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            if (lastBattery.isSingleFallbackOnly) {
                formatBatteryText(singlePct, lastBattery.single, lastBattery.singleCharging)
            } else {
                formatBatteryText(leftPct, lastBattery.left, lastBattery.leftCharging)
                formatBatteryText(casePct, lastBattery.case, lastBattery.caseCharging)
                formatBatteryText(rightPct, lastBattery.right, lastBattery.rightCharging)
            }
        } else {
            formatBatteryText(singlePct, lastBattery.primarySingleLevel, lastBattery.primarySingleCharging)
        }
    }

    private fun clearAnimators() {
        runningAnimators.forEach { it.cancel() }
        runningAnimators.clear()
    }

    override fun onDetachedFromWindow() {
        clearAnimators()
        super.onDetachedFromWindow()
    }

    private fun cleanModelLabel(info: SonyDeviceInfo): String {
        val trimmed = info.displayName.replace(Regex("""^Sony\s+""", RegexOption.IGNORE_CASE), "").trim()
        return trimmed.ifEmpty { info.modelCode }
    }

    private fun makeFloatingProductView(
        drawableRes: Int,
        sizeDp: Int,
        delayMs: Long,
        reversePhase: Boolean,
        isCase: Boolean = false,
    ): ImageView {
        val img = ImageView(context).apply {
            setImageResource(drawableRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
            cameraDistance = 18f * d * sizeDp
            // Frame-1 visible with subtle tilt-in (no stuttery alpha=0 / 360° spin!)
            alpha = 0.88f
            scaleX = 0.94f
            scaleY = 0.94f
            translationY = 6f * d
            rotationY = if (reversePhase) 18f else -18f
        }

        val easeOut = PathInterpolator(0.18f, 1f, 0.3f, 1f)
        val entrance = AnimatorSet().apply {
            startDelay = delayMs
            playTogether(
                ObjectAnimator.ofFloat(img, View.ALPHA, 0.88f, 1f).setDuration(220L),
                ObjectAnimator.ofFloat(img, View.SCALE_X, 0.94f, 1f).apply {
                    duration = 320L
                    interpolator = easeOut
                },
                ObjectAnimator.ofFloat(img, View.SCALE_Y, 0.94f, 1f).apply {
                    duration = 320L
                    interpolator = easeOut
                },
                ObjectAnimator.ofFloat(img, View.TRANSLATION_Y, 6f * d, 0f).apply {
                    duration = 320L
                    interpolator = easeOut
                },
                ObjectAnimator.ofFloat(img, View.ROTATION_Y, if (reversePhase) 18f else -18f, 0f).apply {
                    duration = 420L
                    interpolator = easeOut
                },
            )
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!isAttachedToWindow) return
                    val swayAmp = if (isCase) 7f else 10f
                    val fromY = if (reversePhase) swayAmp else -swayAmp
                    val swayY = ObjectAnimator.ofFloat(img, View.ROTATION_Y, fromY, -fromY).apply {
                        duration = if (isCase) 3600L else 3200L
                        repeatCount = ValueAnimator.INFINITE
                        repeatMode = ValueAnimator.REVERSE
                        interpolator = AccelerateDecelerateInterpolator()
                        start()
                    }
                    val floatAmp = if (isCase) 2f * d else 3f * d
                    val floatY = ObjectAnimator.ofFloat(img, View.TRANSLATION_Y, -floatAmp, floatAmp).apply {
                        duration = if (isCase) 2700L else 2300L
                        repeatCount = ValueAnimator.INFINITE
                        repeatMode = ValueAnimator.REVERSE
                        interpolator = AccelerateDecelerateInterpolator()
                        start()
                    }
                    runningAnimators.add(swayY)
                    runningAnimators.add(floatY)
                }
            })
            start()
        }
        runningAnimators.add(entrance)
        return img
    }

    private fun rebuildLayout(formFactor: SonyFormFactor, battery: BatteryState, animateTransition: Boolean) {
        if (animateTransition && isAttachedToWindow) {
            val transition = TransitionSet().apply {
                ordering = TransitionSet.ORDERING_TOGETHER
                addTransition(ChangeBounds())
                addTransition(Fade(Fade.IN or Fade.OUT))
                duration = 200L
                interpolator = PathInterpolator(0.2f, 1f, 0.35f, 1f)
            }
            TransitionManager.beginDelayedTransition(this, transition)
        }

        clearAnimators()
        bodyContainer.removeAllViews()
        leftPct = null; casePct = null; rightPct = null
        leftLabel = null; caseLabel = null; rightLabel = null
        singlePct = null; singleSub = null
        loadingSpinner = null; loadingHint = null
        lastFormFactor = formFactor

        if (formFactor == SonyFormFactor.TRUE_WIRELESS) {
            currentSlotMask = battery.slotMask

            when {
                // While waiting for real RFCOMM battery, show clean compact loading state (never fake 2 earbuds)
                !battery.hasAnyEarbudOrCase && battery.single !in 0..100 -> {
                    buildLoadingRow()
                }
                // OS single-battery fallback when RFCOMM is occupied by Sound Connect
                battery.isSingleFallbackOnly -> {
                    buildSingleFallbackLayout(battery)
                }
                // Real True Wireless L / Case / R reading — show ONLY active slot(s)!
                else -> {
                    val showLeft = battery.showLeftSlot
                    val showCase = battery.showCaseSlot
                    val showRight = battery.showRightSlot
                    val activeCount = (if (showLeft) 1 else 0) + (if (showCase) 1 else 0) + (if (showRight) 1 else 0)

                    if (settings.showProductImages && activeCount > 0) {
                        val heroRow = LinearLayout(context).apply {
                            orientation = HORIZONTAL
                            gravity = Gravity.CENTER
                            clipChildren = false
                        }
                        val budHeight = if (activeCount == 1) (136 * d).toInt() else (112 * d).toInt()
                        val caseHeight = if (activeCount == 1) (142 * d).toInt() else (126 * d).toInt()
                        if (showLeft) {
                            val lImg = makeFloatingProductView(R.drawable.img_xm4_left_bud, 112, 0L, reversePhase = false, isCase = false)
                            heroRow.addView(lImg, LayoutParams(0, budHeight, 1f))
                        }
                        if (showCase) {
                            val cImg = makeFloatingProductView(R.drawable.img_xm4_case, 126, if (showLeft) 45L else 0L, reversePhase = false, isCase = true)
                            heroRow.addView(cImg, LayoutParams(0, caseHeight, if (activeCount == 1) 1f else 1.18f))
                        }
                        if (showRight) {
                            val rDelay = (if (showLeft) 45L else 0L) + (if (showCase) 45L else 0L)
                            val rImg = makeFloatingProductView(R.drawable.img_xm4_right_bud, 112, rDelay, reversePhase = true, isCase = false)
                            heroRow.addView(rImg, LayoutParams(0, budHeight, 1f))
                        }
                        bodyContainer.addView(
                            heroRow,
                            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                                bottomMargin = (20 * d).toInt()
                            },
                        )
                    }

                    val batteryRow = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        gravity = Gravity.CENTER
                    }
                    if (showLeft) {
                        val (lCol, lVal, lLbl) = buildMinimalBatteryColumn("Trái")
                        leftPct = lVal
                        leftLabel = lLbl
                        batteryRow.addView(lCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    }
                    if (showCase) {
                        val (cCol, cVal, cLbl) = buildMinimalBatteryColumn("Hộp sạc")
                        casePct = cVal
                        caseLabel = cLbl
                        batteryRow.addView(cCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    }
                    if (showRight) {
                        val (rCol, rVal, rLbl) = buildMinimalBatteryColumn("Phải")
                        rightPct = rVal
                        rightLabel = rLbl
                        batteryRow.addView(rCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    }
                    bodyContainer.addView(batteryRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }
            }
        } else {
            currentSlotMask = -1
            if (settings.showProductImages) {
                val heroWrap = FrameLayout(context).apply { clipChildren = false }
                val singleImg = makeFloatingProductView(R.drawable.img_sony_over_ear, 158, 0L, reversePhase = false, isCase = false)
                heroWrap.addView(
                    singleImg,
                    FrameLayout.LayoutParams((158 * d).toInt(), (158 * d).toInt(), Gravity.CENTER),
                )
                bodyContainer.addView(
                    heroWrap,
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = (18 * d).toInt()
                    },
                )
            }
            addSingleBatteryColumn(
                labelText = if (formFactor == SonyFormFactor.OVER_EAR) {
                    context.getString(R.string.label_headphone)
                } else {
                    context.getString(R.string.label_neckband)
                },
            )
        }
    }

    private fun buildLoadingRow() {
        val wrap = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, (12 * d).toInt(), 0, (10 * d).toInt())
        }
        val spinner = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(mutedText)
        }
        val hint = TextView(context).apply {
            text = "Đang đọc mức pin…"
            textSize = 13.5f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT, Typeface.NORMAL)
            setTextColor(mutedText)
            gravity = Gravity.CENTER
        }
        loadingSpinner = spinner
        loadingHint = hint
        wrap.addView(spinner, LayoutParams((22 * d).toInt(), (22 * d).toInt()))
        wrap.addView(
            hint,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * d).toInt()
            },
        )
        bodyContainer.addView(wrap, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun buildSingleFallbackLayout(@Suppress("UNUSED_PARAMETER") battery: BatteryState) {
        if (settings.showProductImages) {
            val heroWrap = FrameLayout(context).apply { clipChildren = false }
            val img = makeFloatingProductView(R.drawable.img_xm4_case, 96, 0L, reversePhase = false, isCase = true)
            heroWrap.addView(
                img,
                FrameLayout.LayoutParams((96 * d).toInt(), (96 * d).toInt(), Gravity.CENTER),
            )
            bodyContainer.addView(
                heroWrap,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (10 * d).toInt()
                },
            )
        }
        addSingleBatteryColumn("Tai nghe")
    }

    private fun addSingleBatteryColumn(labelText: String) {
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val pct = TextView(context).apply {
            text = "--"
            textSize = 22f
            letterSpacing = -0.02f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setTextColor(primaryText)
            gravity = Gravity.CENTER
        }
        val sub = TextView(context).apply {
            text = labelText
            textSize = 12f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT, Typeface.NORMAL)
            setTextColor(mutedText)
            gravity = Gravity.CENTER
        }
        col.addView(pct)
        col.addView(
            sub,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (2 * d).toInt()
            },
        )
        singlePct = pct
        singleSub = sub
        bodyContainer.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun buildMinimalBatteryColumn(labelText: String): Triple<LinearLayout, TextView, TextView> {
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val value = TextView(context).apply {
            text = "--"
            textSize = 20f
            letterSpacing = -0.015f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setTextColor(primaryText)
            gravity = Gravity.CENTER
        }
        val label = TextView(context).apply {
            text = labelText
            textSize = 12f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT, Typeface.NORMAL)
            setTextColor(mutedText)
            gravity = Gravity.CENTER
        }
        col.addView(value)
        col.addView(
            label,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (2 * d).toInt()
            },
        )
        return Triple(col, value, label)
    }

    private fun formatBatteryText(view: TextView?, level: Int, charging: Boolean) {
        view ?: return
        val valid = level in 0..100
        view.text = when {
            !valid -> "--"
            charging -> "⚡ $level%"
            else -> "$level%"
        }
        view.setTextColor(
            when {
                !valid -> mutedText
                level <= 15 -> lowBatteryText
                else -> primaryText
            },
        )
    }

    fun updateDeviceAndBattery(newInfo: SonyDeviceInfo, battery: BatteryState) {
        val firstBuild = currentSlotMask == Int.MIN_VALUE
        val formChanged = newInfo.formFactor != lastFormFactor
        val slotsChanged = newInfo.formFactor == SonyFormFactor.TRUE_WIRELESS &&
            battery.slotMask != currentSlotMask
        deviceInfo = newInfo
        lastBattery = battery
        titleView.text = cleanModelLabel(newInfo)

        if (firstBuild || formChanged || slotsChanged) {
            rebuildLayout(newInfo.formFactor, battery, animateTransition = !firstBuild)
        }

        if (newInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            if (battery.isSingleFallbackOnly) {
                formatBatteryText(singlePct, battery.single, battery.singleCharging)
                singleSub?.text = if (battery.singleCharging) "Tai nghe • Đang sạc" else "Tai nghe"
            } else {
                formatBatteryText(leftPct, battery.left, battery.leftCharging)
                formatBatteryText(casePct, battery.case, battery.caseCharging)
                formatBatteryText(rightPct, battery.right, battery.rightCharging)
            }
        } else {
            val level = battery.primarySingleLevel
            val charging = battery.primarySingleCharging
            formatBatteryText(singlePct, level, charging)
            singleSub?.text = buildString {
                append(
                    if (newInfo.formFactor == SonyFormFactor.OVER_EAR) {
                        context.getString(R.string.label_headphone)
                    } else {
                        context.getString(R.string.label_neckband)
                    },
                )
                if (charging && level in 0..100) append(" • Đang sạc")
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                onDismissClick()
                return true
            }
            MotionEvent.ACTION_DOWN -> {
                dragStartY = event.rawY
                onInteraction()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = (event.rawY - dragStartY).coerceAtLeast(0f)
                translationY = dy
                alpha = (1f - (dy / (190 * d))).coerceIn(0.35f, 1f)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dy = event.rawY - dragStartY
                when {
                    dy > 40 * d -> onDismissClick()
                    isPreview && abs(dy) < 10 * d -> onDismissClick()
                    else -> {
                        animate()
                            .translationY(0f)
                            .alpha(1f)
                            .setDuration(220L)
                            .setInterpolator(PathInterpolator(0.18f, 1f, 0.3f, 1f))
                            .start()
                        onInteractionEnd()
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(220L)
                    .setInterpolator(PathInterpolator(0.18f, 1f, 0.3f, 1f))
                    .start()
                onInteractionEnd()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
