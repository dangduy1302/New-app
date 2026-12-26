package com.example.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.bluetooth.SonyFormFactor
import com.example.data.PopupPosition
import com.example.data.PopupSettings

/**
 * Clean single-color full-bleed popup sheet: seamless pure white canvas matching studio renders,
 * floating 3D rotating earbuds/headphones, and simple text-only battery percentages.
 * No X button, no Detail button, no green circular rings, no split two-tone boxes.
 */
@SuppressLint("ViewConstructor")
class HeyMelodyPopupView(
    context: Context,
    private var deviceInfo: SonyDeviceInfo,
    private val isPreview: Boolean,
    private val settings: PopupSettings,
    private val onDismissClick: () -> Unit,
    @Suppress("UNUSED_PARAMETER") private val onOpenAppClick: () -> Unit,
    private val onInteraction: () -> Unit,
    private val onInteractionEnd: () -> Unit = {},
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private val sansFont = runCatching { ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) }.getOrNull()

    // Unified pure white seamless canvas (exact match with product render #FFFFFF corners)
    private val sheetColor = 0xFFFFFFFF.toInt()
    private val primaryText = 0xFF111114.toInt()
    private val mutedText = 0xFF6E6E73.toInt()
    private val lowBatteryText = 0xFFD93025.toInt()

    private val titleView: TextView
    private val bodyContainer: LinearLayout
    private val runningAnimators = mutableListOf<Animator>()

    private var leftPct: TextView? = null
    private var casePct: TextView? = null
    private var rightPct: TextView? = null
    private var singlePct: TextView? = null
    private var singleSub: TextView? = null
    private var currentSlotMask: Int = 7

    private var dragStartY = 0f

    init {
        orientation = VERTICAL
        val bottomPad = if (settings.position == PopupPosition.CENTER) (32 * d).toInt() else (42 * d).toInt()
        setPadding((20 * d).toInt(), (12 * d).toInt(), (20 * d).toInt(), bottomPad)

        val topCorner = 32f * d
        val bottomCorner = if (settings.position == PopupPosition.CENTER) 32f * d else 0f
        background = GradientDrawable().apply {
            setColor(sheetColor)
            cornerRadii = floatArrayOf(
                topCorner, topCorner,
                topCorner, topCorner,
                bottomCorner, bottomCorner,
                bottomCorner, bottomCorner,
            )
        }
        elevation = 18 * d

        // Subtle drag handle
        val handle = View(context).apply {
            background = GradientDrawable().apply {
                setColor(0x1F111114)
                cornerRadius = 2.5f * d
            }
        }
        addView(
            handle,
            LayoutParams((36 * d).toInt(), (4 * d).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (16 * d).toInt()
            },
        )

        // Clean centered model title
        titleView = TextView(context).apply {
            text = cleanModelLabel(deviceInfo)
            textSize = 22f
            letterSpacing = -0.02f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setTextColor(primaryText)
            gravity = Gravity.CENTER
        }
        addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        bodyContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            clipChildren = false
        }
        addView(
            bodyContainer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (16 * d).toInt()
            },
        )
        rebuildLayout(deviceInfo.formFactor, BatteryState())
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
            setBackgroundColor(sheetColor)
            contentDescription = null
            cameraDistance = 24f * d * sizeDp
            alpha = 0f
            scaleX = 0.84f
            scaleY = 0.84f
            translationY = 12f * d
        }

        val startRotY = if (reversePhase) 360f else -360f
        val silkyEaseOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)

        val entrance = AnimatorSet().apply {
            startDelay = delayMs
            playTogether(
                ObjectAnimator.ofFloat(img, View.ALPHA, 0f, 1f).setDuration(280L),
                ObjectAnimator.ofFloat(img, View.SCALE_X, 0.84f, 1f).apply {
                    duration = 520L
                    interpolator = OvershootInterpolator(1.04f)
                },
                ObjectAnimator.ofFloat(img, View.SCALE_Y, 0.84f, 1f).apply {
                    duration = 520L
                    interpolator = OvershootInterpolator(1.04f)
                },
                ObjectAnimator.ofFloat(img, View.TRANSLATION_Y, 12f * d, 0f).apply {
                    duration = 480L
                    interpolator = DecelerateInterpolator(2.2f)
                },
                ObjectAnimator.ofFloat(img, View.ROTATION_Y, startRotY, 0f).apply {
                    duration = 1000L
                    interpolator = silkyEaseOut
                },
            )
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    val swayAmp = if (isCase) 9f else 14f
                    val fromY = if (reversePhase) swayAmp else -swayAmp
                    val swayY = ObjectAnimator.ofFloat(img, View.ROTATION_Y, fromY, -fromY).apply {
                        duration = if (isCase) 3800L else 3400L
                        repeatCount = ValueAnimator.INFINITE
                        repeatMode = ValueAnimator.REVERSE
                        interpolator = AccelerateDecelerateInterpolator()
                        start()
                    }
                    val floatAmp = if (isCase) 2.5f * d else 3.5f * d
                    val floatY = ObjectAnimator.ofFloat(img, View.TRANSLATION_Y, -floatAmp, floatAmp).apply {
                        duration = if (isCase) 2800L else 2400L
                        repeatCount = ValueAnimator.INFINITE
                        repeatMode = ValueAnimator.REVERSE
                        interpolator = AccelerateDecelerateInterpolator()
                        start()
                    }
                    runningAnimators.add(swayY)
                    runningAnimators.add(floatY)
                    if (!isCase) {
                        val tiltZ = ObjectAnimator.ofFloat(
                            img,
                            View.ROTATION,
                            if (reversePhase) 2f else -2f,
                            if (reversePhase) -2f else 2f,
                        ).apply {
                            duration = 3900L
                            repeatCount = ValueAnimator.INFINITE
                            repeatMode = ValueAnimator.REVERSE
                            interpolator = AccelerateDecelerateInterpolator()
                            start()
                        }
                        runningAnimators.add(tiltZ)
                    }
                }
            })
            start()
        }
        runningAnimators.add(entrance)
        return img
    }

    private fun rebuildLayout(formFactor: SonyFormFactor, battery: BatteryState) {
        clearAnimators()
        bodyContainer.removeAllViews()
        leftPct = null; casePct = null; rightPct = null
        singlePct = null; singleSub = null

        if (formFactor == SonyFormFactor.TRUE_WIRELESS) {
            val showLeft = battery.showLeftSlot
            val showCase = battery.showCaseSlot
            val showRight = battery.showRightSlot
            currentSlotMask = battery.slotMask

            if (settings.showProductImages) {
                val heroRow = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER
                    clipChildren = false
                }
                if (showLeft) {
                    val lImg = makeFloatingProductView(R.drawable.img_xm4_left_bud, 96, 0L, reversePhase = false, isCase = false)
                    heroRow.addView(lImg, LayoutParams(0, (112 * d).toInt(), 1f))
                }
                if (showCase) {
                    val cImg = makeFloatingProductView(R.drawable.img_xm4_case, 120, if (showLeft) 70L else 0L, reversePhase = false, isCase = true)
                    heroRow.addView(cImg, LayoutParams(0, (128 * d).toInt(), 1.22f))
                }
                if (showRight) {
                    val rDelay = (if (showLeft) 70L else 0L) + (if (showCase) 70L else 0L)
                    val rImg = makeFloatingProductView(R.drawable.img_xm4_right_bud, 96, rDelay, reversePhase = true, isCase = false)
                    heroRow.addView(rImg, LayoutParams(0, (112 * d).toInt(), 1f))
                }

                bodyContainer.addView(
                    heroRow,
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = (18 * d).toInt()
                    },
                )
            }

            // Clean text-only battery row showing only active earbud(s) / case
            val batteryRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            if (showLeft) {
                val (lCol, lVal) = buildMinimalBatteryColumn("Trái")
                leftPct = lVal
                batteryRow.addView(lCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            if (showCase) {
                val (cCol, cVal) = buildMinimalBatteryColumn("Hộp sạc")
                casePct = cVal
                batteryRow.addView(cCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            if (showRight) {
                val (rCol, rVal) = buildMinimalBatteryColumn("Phải")
                rightPct = rVal
                batteryRow.addView(rCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            bodyContainer.addView(batteryRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        } else {
            if (settings.showProductImages) {
                val heroWrap = FrameLayout(context).apply { clipChildren = false }
                val singleImg = makeFloatingProductView(R.drawable.img_sony_over_ear, 176, 0L, reversePhase = false, isCase = false)
                heroWrap.addView(
                    singleImg,
                    FrameLayout.LayoutParams((176 * d).toInt(), (176 * d).toInt(), Gravity.CENTER),
                )
                bodyContainer.addView(
                    heroWrap,
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = (16 * d).toInt()
                    },
                )
            }

            val col = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val pct = TextView(context).apply {
                text = "--"
                textSize = 26f
                letterSpacing = -0.02f
                typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
                setTextColor(primaryText)
                gravity = Gravity.CENTER
            }
            val sub = TextView(context).apply {
                text = if (formFactor == SonyFormFactor.OVER_EAR) {
                    context.getString(R.string.label_headphone)
                } else {
                    context.getString(R.string.label_neckband)
                }
                textSize = 13f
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
            singlePct = pct; singleSub = sub
            bodyContainer.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun buildMinimalBatteryColumn(labelText: String): Pair<LinearLayout, TextView> {
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val value = TextView(context).apply {
            text = "--"
            textSize = 20f
            letterSpacing = -0.01f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setTextColor(primaryText)
            gravity = Gravity.CENTER
        }
        val label = TextView(context).apply {
            text = labelText
            textSize = 12.5f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT, Typeface.NORMAL)
            setTextColor(mutedText)
            gravity = Gravity.CENTER
        }
        col.addView(value)
        col.addView(
            label,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (3 * d).toInt()
            },
        )
        return col to value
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
        val formChanged = newInfo.formFactor != deviceInfo.formFactor
        val slotsChanged = newInfo.formFactor == SonyFormFactor.TRUE_WIRELESS &&
            battery.slotMask != currentSlotMask
        deviceInfo = newInfo
        titleView.text = cleanModelLabel(newInfo)

        if (formChanged || slotsChanged) {
            rebuildLayout(newInfo.formFactor, battery)
        }

        if (newInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            formatBatteryText(leftPct, battery.left, battery.leftCharging)
            formatBatteryText(casePct, battery.case, battery.caseCharging)
            formatBatteryText(rightPct, battery.right, battery.rightCharging)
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
                alpha = (1f - (dy / (220 * d))).coerceIn(0.35f, 1f)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dy = event.rawY - dragStartY
                when {
                    dy > 44 * d -> onDismissClick()
                    isPreview && kotlin.math.abs(dy) < 10 * d -> onDismissClick()
                    else -> {
                        animate().translationY(0f).alpha(1f).setDuration(180L).start()
                        onInteractionEnd()
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                animate().translationY(0f).alpha(1f).setDuration(180L).start()
                onInteractionEnd()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
