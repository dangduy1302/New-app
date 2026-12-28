package com.example.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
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
 * Popup "Trên đảo" phiên bản thả xuống ngay dưới thanh trạng thái / camera OriginOS:
 * - Không đè lên đồng hồ, biểu tượng OriginOS hay giọt nước camera.
 * - Hiệu ứng 2 nhịp mượt mà:
 *   1) Viên tròn đen nhỏ rớt nhẹ từ vùng camera xuống dưới thanh trạng thái.
 *   2) Thanh đen dãn ra 2 bên nếu kết nối 2 tai (hoặc chỉ 1 bên L/R nếu kết nối 1 tai).
 * - Khi đóng: co ngang về viên tròn rồi kéo ngược lên trên và mờ dần.
 * - Nhận initialBattery ngay khi tạo để tuyệt đối không bị nháy 2 tai khi chỉ kết nối 1 tai.
 */
@SuppressLint("ViewConstructor")
class OriginIslandPopupView(
    context: Context,
    private var deviceInfo: SonyDeviceInfo,
    initialBattery: BatteryState,
    private val isPreview: Boolean,
    private val dropDistancePx: Int,
    private val onDismissClick: () -> Unit,
    private val onOpenAppClick: () -> Unit,
    private val onInteraction: () -> Unit,
) : FrameLayout(context) {

    private val d = resources.displayMetrics.density
    val pillHeightPx: Int = (36 * d).toInt()
    private val cornerRadiusPx: Float = pillHeightPx / 2f
    private val baseCircleWidthPx: Int = pillHeightPx

    private val pillRect = RectF()
    private val pillPath = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF000000.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x2EFFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 0.75f * d
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x4DFFFFFF
        style = Paint.Style.FILL
    }

    private val sansFont: Typeface? = runCatching {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
    }.getOrNull()

    private val budImgSizePx: Int = (24 * d).toInt()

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
    private var dropOffsetY = 0f
    private var currentAlpha = 1f

    private var activeAnim: Animator? = null
    private var isCollapsing = false
    private var hasAppeared = false

    private var leftFloatAnim: AnimatorSet? = null
    private var rightFloatAnim: AnimatorSet? = null
    private var currentFormFactor: SonyFormFactor? = null

    private var dragStartY = 0f
    private var dragStartX = 0f
    private var touchInsidePill = false

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        elevation = 16f * d

        leftImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.label_left_bud)
        }
        leftPercent = createPercentText()
        leftBolt = createBoltIcon()

        leftWing = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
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
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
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

        // Khởi tạo ngay theo dữ liệu pin thực tế để tránh nháy 2 tai khi chỉ kết nối 1 tai
        updateDeviceAndBattery(deviceInfo, initialBattery)
    }

    private fun createPercentText(): TextView = TextView(context).apply {
        text = "--"
        textSize = 12f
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
            rightFloatAnim = startFloat(rightImage, 150L)
        } else {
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

            targetLeftExpand = if (!hasL && !hasR) 1f else if (hasL) 1f else 0f
            targetRightExpand = if (!hasL && !hasR) 1f else if (hasR) 1f else 0f
        } else {
            bindPercent(rightPercent, rightBolt, battery.primarySingleLevel, battery.primarySingleCharging)
            targetLeftExpand = 1f
            targetRightExpand = 1f
        }

        requestLayout()
        if (hasAppeared && !isCollapsing) {
            animateWingsTo(targetLeftExpand, targetRightExpand, durationMs = 340L, overshoot = true)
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

    /**
     * Hiệu ứng 2 nhịp:
     * 1) Rớt từ vùng camera xuống dưới thanh trạng thái thành viên tròn đen nhỏ.
     * 2) Dãn ra 2 bên (2 tai) hoặc chỉ 1 bên L/R (1 tai).
     */
    fun animateExpandIn(animate: Boolean = true) {
        hasAppeared = true
        isCollapsing = false
        activeAnim?.cancel()

        if (!animate) {
            dropOffsetY = 0f
            currentAlpha = 1f
            alpha = 1f
            translationY = 0f
            leftExpand = targetLeftExpand
            rightExpand = targetRightExpand
            applyWingVisuals()
            invalidate()
            return
        }

        val startDrop = -dropDistancePx.toFloat().coerceAtLeast(24f * d)
        dropOffsetY = startDrop
        currentAlpha = 0f
        alpha = 0f
        translationY = startDrop
        leftExpand = 0f
        rightExpand = 0f
        applyWingVisuals()
        invalidate()

        post {
            if (isCollapsing) return@post

            val dropAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 210L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    dropOffsetY = startDrop * (1f - t)
                    translationY = dropOffsetY
                    currentAlpha = (t * 1.6f).coerceIn(0f, 1f)
                    alpha = currentAlpha
                    invalidate()
                }
            }

            val expandAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                startDelay = 150L
                duration = 360L
                interpolator = OvershootInterpolator(1.0f)
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    leftExpand = (targetLeftExpand * t).coerceAtLeast(0f)
                    rightExpand = (targetRightExpand * t).coerceAtLeast(0f)
                    applyWingVisuals()
                    invalidate()
                }
            }

            activeAnim = AnimatorSet().apply {
                playTogether(dropAnim, expandAnim)
                start()
            }
        }
    }

    fun animateCollapseOut(onEnd: () -> Unit) {
        if (isCollapsing) return
        isCollapsing = true
        activeAnim?.cancel()

        val fromLeft = leftExpand
        val fromRight = rightExpand
        val endDrop = -dropDistancePx.toFloat().coerceAtLeast(24f * d)

        val collapseAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 190L
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                leftExpand = (fromLeft * (1f - t)).coerceAtLeast(0f)
                rightExpand = (fromRight * (1f - t)).coerceAtLeast(0f)
                applyWingVisuals()
                invalidate()
            }
        }

        val liftAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 120L
            duration = 180L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                dropOffsetY = endDrop * t
                translationY = dropOffsetY
                currentAlpha = (1f - t).coerceIn(0f, 1f)
                alpha = currentAlpha
            }
        }

        activeAnim = AnimatorSet().apply {
            playTogether(collapseAnim, liftAnim)
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) onEnd()
                }
            })
            start()
        }
    }

    private fun animateWingsTo(
        toLeft: Float,
        toRight: Float,
        durationMs: Long,
        overshoot: Boolean,
    ) {
        activeAnim?.cancel()
        val fromLeft = leftExpand
        val fromRight = rightExpand
        activeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = if (overshoot) OvershootInterpolator(0.95f) else DecelerateInterpolator(1.6f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                leftExpand = (fromLeft + (toLeft - fromLeft) * t).coerceAtLeast(0f)
                rightExpand = (fromRight + (toRight - fromRight) * t).coerceAtLeast(0f)
                applyWingVisuals()
                invalidate()
            }
            start()
        }
    }

    private fun applyWingVisuals() {
        val lVis = ((leftExpand - 0.14f) / 0.62f).coerceIn(0f, 1f)
        leftWing.alpha = lVis
        leftWing.translationX = (1f - leftExpand.coerceIn(0f, 1f)) * (10f * d)

        val rVis = ((rightExpand - 0.14f) / 0.62f).coerceIn(0f, 1f)
        rightWing.alpha = rVis
        rightWing.translationX = -(1f - rightExpand.coerceIn(0f, 1f)) * (10f * d)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val hSpec = MeasureSpec.makeMeasureSpec(pillHeightPx, MeasureSpec.EXACTLY)
        val wChildSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        leftWing.measure(wChildSpec, hSpec)
        rightWing.measure(wChildSpec, hSpec)

        val maxWing = maxOf(leftWing.measuredWidth, rightWing.measuredWidth)
        // Đệm 20dp mỗi bên để hiệu ứng overshoot không bị cắt mép cửa sổ
        val desiredWidth = baseCircleWidthPx + maxWing * 2 + (40 * d).toInt()
        val finalW = resolveSize(desiredWidth, widthMeasureSpec)
        setMeasuredDimension(finalW, pillHeightPx + (4 * d).toInt())
    }

    private fun currentPillBounds(): Pair<Float, Float> {
        val centerX = width / 2f
        val bothActive = targetLeftExpand > 0.5f && targetRightExpand > 0.5f
        val onlyLeft = targetLeftExpand > 0.5f && targetRightExpand <= 0.5f
        val onlyRight = targetRightExpand > 0.5f && targetLeftExpand <= 0.5f

        val lW = leftWing.measuredWidth.toFloat()
        val rW = rightWing.measuredWidth.toFloat()

        return when {
            bothActive -> {
                val fullL = lW * leftExpand
                val fullR = rW * rightExpand
                val halfBase = baseCircleWidthPx / 2f * (1f - maxOf(leftExpand, rightExpand).coerceIn(0f, 1f))
                (centerX - halfBase - fullL) to (centerX + halfBase + fullR)
            }
            onlyLeft -> {
                val targetW = lW.coerceAtLeast(baseCircleWidthPx.toFloat())
                val curW = baseCircleWidthPx + (targetW - baseCircleWidthPx) * leftExpand
                val anchorRight = centerX + baseCircleWidthPx / 2f
                (anchorRight - curW) to anchorRight
            }
            onlyRight -> {
                val targetW = rW.coerceAtLeast(baseCircleWidthPx.toFloat())
                val curW = baseCircleWidthPx + (targetW - baseCircleWidthPx) * rightExpand
                val anchorLeft = centerX - baseCircleWidthPx / 2f
                anchorLeft to (anchorLeft + curW)
            }
            else -> (centerX - baseCircleWidthPx / 2f) to (centerX + baseCircleWidthPx / 2f)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val centerX = width / 2
        val onlyLeft = targetLeftExpand > 0.5f && targetRightExpand <= 0.5f
        val onlyRight = targetRightExpand > 0.5f && targetLeftExpand <= 0.5f

        when {
            onlyLeft -> {
                val anchorRight = centerX + baseCircleWidthPx / 2
                leftWing.layout(
                    anchorRight - leftWing.measuredWidth,
                    0,
                    anchorRight,
                    pillHeightPx,
                )
                rightWing.layout(centerX, 0, centerX, pillHeightPx)
            }
            onlyRight -> {
                val anchorLeft = centerX - baseCircleWidthPx / 2
                leftWing.layout(centerX, 0, centerX, pillHeightPx)
                rightWing.layout(
                    anchorLeft,
                    0,
                    anchorLeft + rightWing.measuredWidth,
                    pillHeightPx,
                )
            }
            else -> {
                leftWing.layout(
                    centerX - leftWing.measuredWidth,
                    0,
                    centerX,
                    pillHeightPx,
                )
                rightWing.layout(
                    centerX,
                    0,
                    centerX + rightWing.measuredWidth,
                    pillHeightPx,
                )
            }
        }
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

        // Vạch chấm ngăn cách mảnh ở giữa khi hiển thị đồng thời cả 2 bên
        val showDivider = leftExpand > 0.45f && rightExpand > 0.45f
        if (showDivider) {
            dividerPaint.alpha = (((minOf(leftExpand, rightExpand) - 0.45f) / 0.4f).coerceIn(0f, 1f) * 90).toInt()
            canvas.drawCircle(width / 2f, pillHeightPx / 2f, 1.5f * d, dividerPaint)
        }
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
        activeAnim?.cancel()
        activeAnim = null
        stopFloatAnimations()
        super.onDetachedFromWindow()
    }
}
