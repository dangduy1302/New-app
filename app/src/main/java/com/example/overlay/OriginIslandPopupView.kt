package com.example.overlay

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import com.example.bluetooth.SonyFormFactor
import kotlin.math.abs

/**
 * Popup "Trên đảo" mô phỏng Dynamic Island / Origin Island:
 * - Không chấm xanh, không tên model, không pin Case.
 * - Nền đen tuyền khớp chiều cao camera đục lỗ; bắt đầu từ chính giọt nước camera rồi dãn mượt
 *   sang trái/phải (hoặc chỉ 1 bên L/R khi kết nối 1 tai).
 * - Giữ nguyên hiệu ứng lơ lửng của 2 tai nghe thu nhỏ, báo đỏ < 20%, tia sét xanh khi sạc.
 */
@SuppressLint("ViewConstructor")
class OriginIslandPopupView(
    context: Context,
    private var deviceInfo: SonyDeviceInfo,
    private val isPreview: Boolean,
    val pillHeightPx: Int,
    private val cutoutGapPx: Int,
    private val onDismissClick: () -> Unit,
    private val onOpenAppClick: () -> Unit,
    private val onInteraction: () -> Unit,
) : FrameLayout(context) {

    private val d = resources.displayMetrics.density
    private val effectiveGapPx: Int = cutoutGapPx.coerceAtLeast(pillHeightPx)
    private val cornerRadiusPx: Float = pillHeightPx / 2f

    private val pillRect = RectF()
    private val pillPath = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF000000.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x26FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 0.75f * d
    }

    private val sansFont: Typeface? = runCatching {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
    }.getOrNull()

    private val budImgSizePx: Int = (pillHeightPx - (5 * d).toInt()).coerceIn((20 * d).toInt(), (28 * d).toInt())

    private val leftWing: LinearLayout
    private val rightWing: LinearLayout
    private val leftImage: ImageView
    private val rightImage: ImageView
    private val leftPercent: TextView
    private val rightPercent: TextView
    private val leftBolt: ImageView
    private val rightBolt: ImageView

    private var leftExpand = 0f
    private var rightExpand = 0f
    private var targetLeftExpand = 0f
    private var targetRightExpand = 0f
    private var expandAnimator: ValueAnimator? = null
    private var isCollapsing = false

    private var leftFloatAnim: AnimatorSet? = null
    private var rightFloatAnim: AnimatorSet? = null
    private var currentFormFactor: SonyFormFactor? = null

    private var dragStartY = 0f
    private var dragStartX = 0f
    private var touchInsidePill = false
    private var hasAppeared = false

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        elevation = 20f * d

        leftImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.label_left_bud)
        }
        leftPercent = createPercentText()
        leftBolt = createBoltIcon()

        leftWing = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((9 * d).toInt(), 0, (4 * d).toInt(), 0)
            alpha = 0f
            addView(leftImage, LinearLayout.LayoutParams(budImgSizePx, budImgSizePx))
            addView(
                leftPercent,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { leftMargin = (4 * d).toInt() },
            )
            addView(
                leftBolt,
                LinearLayout.LayoutParams((11 * d).toInt(), (12 * d).toInt()).apply {
                    leftMargin = (1 * d).toInt()
                },
            )
        }

        rightBolt = createBoltIcon()
        rightPercent = createPercentText()
        rightImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.label_right_bud)
        }

        rightWing = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((4 * d).toInt(), 0, (9 * d).toInt(), 0)
            alpha = 0f
            addView(
                rightPercent,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                rightBolt,
                LinearLayout.LayoutParams((11 * d).toInt(), (12 * d).toInt()).apply {
                    leftMargin = (1 * d).toInt()
                },
            )
            addView(
                rightImage,
                LinearLayout.LayoutParams(budImgSizePx, budImgSizePx).apply {
                    leftMargin = (4 * d).toInt()
                },
            )
        }

        addView(leftWing, LayoutParams(LayoutParams.WRAP_CONTENT, pillHeightPx))
        addView(rightWing, LayoutParams(LayoutParams.WRAP_CONTENT, pillHeightPx))

        configureForFormFactor(deviceInfo.formFactor)
    }

    private fun createPercentText(): TextView = TextView(context).apply {
        text = "--"
        textSize = 11.5f
        typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
        fontFeatureSettings = "tnum"
        setTextColor(0xFFFFFFFF.toInt())
        includeFontPadding = false
        maxLines = 1
    }

    private fun createBoltIcon(): ImageView = ImageView(context).apply {
        setImageResource(R.drawable.ic_bolt_charge)
        setColorFilter(0xFF28CD41.toInt())
        scaleType = ImageView.ScaleType.FIT_CENTER
        visibility = View.GONE
        contentDescription = context.getString(R.string.label_charging)
    }

    private fun configureForFormFactor(formFactor: SonyFormFactor) {
        if (currentFormFactor == formFactor) return
        currentFormFactor = formFactor
        stopFloatAnimations()

        if (formFactor == SonyFormFactor.TRUE_WIRELESS) {
            leftImage.visibility = View.VISIBLE
            leftImage.setImageResource(R.drawable.img_xm4_left_bud)
            leftPercent.visibility = View.VISIBLE
            rightImage.visibility = View.VISIBLE
            rightImage.setImageResource(R.drawable.img_xm4_right_bud)
            rightPercent.visibility = View.VISIBLE
            leftFloatAnim = startFloat(leftImage, 0L)
            rightFloatAnim = startFloat(rightImage, 160L)
        } else {
            // Chụp tai / vòng cổ: icon bên trái camera, % pin bên phải camera
            leftImage.visibility = View.VISIBLE
            leftImage.setImageResource(R.drawable.img_sony_over_ear)
            leftPercent.visibility = View.GONE
            leftBolt.visibility = View.GONE
            rightImage.visibility = View.GONE
            rightPercent.visibility = View.VISIBLE
            leftFloatAnim = startFloat(leftImage, 0L)
        }
        requestLayout()
    }

    private fun startFloat(target: View, delayMs: Long): AnimatorSet {
        val floatY = ObjectAnimator.ofFloat(target, View.TRANSLATION_Y, 0f, -1.4f * d, 0f).apply {
            duration = 2300L
            startDelay = delayMs
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val scaleX = ObjectAnimator.ofFloat(target, View.SCALE_X, 1f, 1.05f, 1f).apply {
            duration = 2300L
            startDelay = delayMs
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val scaleY = ObjectAnimator.ofFloat(target, View.SCALE_Y, 1f, 1.05f, 1f).apply {
            duration = 2300L
            startDelay = delayMs
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        return AnimatorSet().apply {
            playTogether(floatY, scaleX, scaleY)
            start()
        }
    }

    private fun stopFloatAnimations() {
        leftFloatAnim?.cancel()
        leftFloatAnim = null
        rightFloatAnim?.cancel()
        rightFloatAnim = null
    }

    private fun isBudActive(level: Int, charging: Boolean): Boolean =
        level in 1..100 || (level == 0 && charging)

    fun updateDeviceAndBattery(newInfo: SonyDeviceInfo, battery: BatteryState) {
        deviceInfo = newInfo
        configureForFormFactor(newInfo.formFactor)

        if (newInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            val hasL = isBudActive(battery.left, battery.leftCharging)
            val hasR = isBudActive(battery.right, battery.rightCharging)

            bindPercent(leftPercent, leftBolt, if (hasL) battery.left else -1, battery.leftCharging)
            bindPercent(rightPercent, rightBolt, if (hasR) battery.right else -1, battery.rightCharging)

            // Nếu chưa nhận dữ liệu tai nào (hoặc preview mặc định) -> mở cả 2 bên
            val wantLeft = if (!hasL && !hasR) 1f else if (hasL) 1f else 0f
            val wantRight = if (!hasL && !hasR) 1f else if (hasR) 1f else 0f

            targetLeftExpand = wantLeft
            targetRightExpand = wantRight
        } else {
            bindPercent(rightPercent, rightBolt, battery.primarySingleLevel, battery.primarySingleCharging)
            targetLeftExpand = 1f
            targetRightExpand = 1f
        }

        requestLayout()
        if (hasAppeared && !isCollapsing) {
            animateTo(targetLeftExpand, targetRightExpand, durationMs = 360L, overshoot = true)
        }
    }

    private fun bindPercent(tv: TextView, bolt: ImageView, level: Int, charging: Boolean) {
        val valid = level in 0..100
        tv.text = if (valid) "$level%" else "--"
        tv.setTextColor(
            when {
                !valid -> 0xFF8E8E93.toInt()
                !charging && level < 20 -> 0xFFFF453A.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
        )
        bolt.visibility = if (charging && valid) View.VISIBLE else View.GONE
    }

    fun animateExpandIn(animate: Boolean = true) {
        hasAppeared = true
        isCollapsing = false
        if (!animate) {
            expandAnimator?.cancel()
            leftExpand = targetLeftExpand
            rightExpand = targetRightExpand
            applyWingVisuals()
            invalidate()
            return
        }
        leftExpand = 0f
        rightExpand = 0f
        applyWingVisuals()
        invalidate()
        post {
            if (!isCollapsing) {
                animateTo(targetLeftExpand, targetRightExpand, durationMs = 460L, overshoot = true)
            }
        }
    }

    fun animateCollapseOut(onEnd: () -> Unit) {
        if (isCollapsing) return
        isCollapsing = true
        animateTo(0f, 0f, durationMs = 260L, overshoot = false, onEnd = onEnd)
    }

    private fun animateTo(
        toLeft: Float,
        toRight: Float,
        durationMs: Long,
        overshoot: Boolean,
        onEnd: (() -> Unit)? = null,
    ) {
        expandAnimator?.cancel()
        val fromLeft = leftExpand
        val fromRight = rightExpand
        expandAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = if (overshoot) OvershootInterpolator(1.05f) else DecelerateInterpolator(1.8f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                leftExpand = (fromLeft + (toLeft - fromLeft) * t).coerceAtLeast(0f)
                rightExpand = (fromRight + (toRight - fromRight) * t).coerceAtLeast(0f)
                applyWingVisuals()
                invalidate()
            }
            if (onEnd != null) {
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: android.animation.Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (!cancelled) onEnd()
                    }
                })
            }
            start()
        }
    }

    private fun applyWingVisuals() {
        val lVis = ((leftExpand - 0.16f) / 0.62f).coerceIn(0f, 1f)
        leftWing.alpha = lVis
        leftWing.translationX = (1f - leftExpand.coerceIn(0f, 1f)) * (10f * d)

        val rVis = ((rightExpand - 0.16f) / 0.62f).coerceIn(0f, 1f)
        rightWing.alpha = rVis
        rightWing.translationX = -(1f - rightExpand.coerceIn(0f, 1f)) * (10f * d)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val hSpec = MeasureSpec.makeMeasureSpec(pillHeightPx, MeasureSpec.EXACTLY)
        val wChildSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        leftWing.measure(wChildSpec, hSpec)
        rightWing.measure(wChildSpec, hSpec)

        val maxWing = maxOf(leftWing.measuredWidth, rightWing.measuredWidth)
        // Đệm 16dp mỗi bên để hiệu ứng overshoot không bị cắt mép cửa sổ
        val desiredWidth = effectiveGapPx + maxWing * 2 + (32 * d).toInt()
        val finalW = resolveSize(desiredWidth, widthMeasureSpec)
        setMeasuredDimension(finalW, pillHeightPx + (4 * d).toInt())
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val centerX = width / 2
        val halfGap = effectiveGapPx / 2
        val vTop = 0

        leftWing.layout(
            centerX - halfGap - leftWing.measuredWidth,
            vTop,
            centerX - halfGap,
            vTop + pillHeightPx,
        )
        rightWing.layout(
            centerX + halfGap,
            vTop,
            centerX + halfGap + rightWing.measuredWidth,
            vTop + pillHeightPx,
        )
    }

    private fun currentPillBounds(): Pair<Float, Float> {
        val centerX = width / 2f
        val halfGap = effectiveGapPx / 2f
        val pLeft = centerX - halfGap - leftWing.measuredWidth * leftExpand
        val pRight = centerX + halfGap + rightWing.measuredWidth * rightExpand
        return pLeft to pRight
    }

    override fun dispatchDraw(canvas: Canvas) {
        val (pLeft, pRight) = currentPillBounds()
        val inset = borderPaint.strokeWidth / 2f
        pillRect.set(pLeft + inset, inset, pRight - inset, pillHeightPx - inset)
        pillPath.reset()
        pillPath.addRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)

        canvas.drawPath(pillPath, fillPaint)
        canvas.drawPath(pillPath, borderPaint)

        val save = canvas.save()
        canvas.clipPath(pillPath)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val (pLeft, pRight) = currentPillBounds()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartX = event.rawX
                dragStartY = event.rawY
                touchInsidePill = event.x in (pLeft - 8 * d)..(pRight + 8 * d)
                if (!touchInsidePill) {
                    onDismissClick()
                    return true
                }
                onInteraction()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!touchInsidePill) return false
                val rawDy = event.rawY - dragStartY
                translationY = if (rawDy < 0f) rawDy * 0.45f else rawDy * 0.1f
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!touchInsidePill) return false
                val dy = event.rawY - dragStartY
                val dx = event.rawX - dragStartX
                animate().translationY(0f).setDuration(180L).start()
                when {
                    dy < -22 * d -> onDismissClick()
                    abs(dy) < 8 * d && abs(dx) < 8 * d && event.actionMasked == MotionEvent.ACTION_UP -> {
                        if (!isPreview) {
                            onOpenAppClick()
                        } else {
                            // Xem thử: chạm vào đảo để phát lại hiệu ứng co giãn từ giọt nước
                            animateExpandIn(animate = true)
                        }
                        performClick()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDetachedFromWindow() {
        expandAnimator?.cancel()
        expandAnimator = null
        stopFloatAnimations()
        super.onDetachedFromWindow()
    }
}
