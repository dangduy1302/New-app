package com.example.overlay

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode
import kotlin.math.abs

enum class ProductMotionKind {
    LEFT_BUD,
    RIGHT_BUD,
    CASE,
    OVER_EAR,
}

/**
 * Thẻ hiển thị từng thành phần (Tai trái / Hộp sạc / Tai phải hoặc Tai nghe đơn)
 * phong cách AirPods tối giản: bỏ thanh pin xanh, giữ ảnh 3D nổi với hoạt ảnh xoay nghiêng + bay bồng bềnh mượt mà.
 */
class FloatingProductUnitView(
    context: Context,
    labelText: String,
    drawableRes: Int,
    private val isDark: Boolean,
    private val showProductImage: Boolean,
    imageSizeDp: Int,
    private val motionKind: ProductMotionKind,
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private val visualContainer: FrameLayout
    private val productImage: ImageView?
    private val percentText: TextView
    private val labelView: TextView
    private val chargingIcon: ImageView
    private var idleAnimatorSet: AnimatorSet? = null
    private var entranceStarted = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        clipToPadding = false

        val monoFont = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()
        val sansFont = runCatching { ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) }.getOrNull()

        val imgPx = if (showProductImage) {
            (imageSizeDp * d).toInt()
        } else {
            ((if (imageSizeDp >= 140) 118 else 86) * d).toInt()
        }
        // Chiều cao khung ảnh đồng nhất theo hàng để các con số % luôn thẳng hàng ngang tuyệt đối
        val slotHeightPx = when (motionKind) {
            ProductMotionKind.OVER_EAR -> (168 * d).toInt()
            else -> if (showProductImage) (132 * d).toInt() else (92 * d).toInt()
        }

        visualContainer = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }

        if (showProductImage) {
            val img = ImageView(context).apply {
                setImageResource(drawableRes)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = labelText
                cameraDistance = 12000f * d
            }
            productImage = img
            visualContainer.addView(
                img,
                FrameLayout.LayoutParams(
                    imgPx,
                    imgPx,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                ),
            )
        } else {
            productImage = null
            val ringBadge = SimpleRingBadge(context, isDark)
            visualContainer.addView(
                ringBadge,
                FrameLayout.LayoutParams(
                    imgPx,
                    imgPx,
                    Gravity.CENTER,
                ),
            )
        }

        addView(
            visualContainer,
            LayoutParams(LayoutParams.MATCH_PARENT, slotHeightPx).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            },
        )

        // Hàng hiển thị % có chiều cao cố định + icon sạc đặt đối xứng bên phải để số % luôn nằm chính giữa
        val boltSlotPx = (16 * d).toInt()
        val readoutRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, (12 * d).toInt(), 0, 0)
        }

        val leftSpacer = View(context)
        percentText = TextView(context).apply {
            text = "--"
            textSize = 21f
            typeface = Typeface.create(monoFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(if (isDark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt())
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
        }

        chargingIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_bolt_charge)
            setColorFilter(if (isDark) 0xE6FFFFFF.toInt() else 0xFF1C1C1E.toInt())
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.INVISIBLE
            contentDescription = context.getString(R.string.label_charging)
        }

        readoutRow.addView(leftSpacer, LayoutParams(boltSlotPx, (1 * d).toInt()))
        readoutRow.addView(
            percentText,
            LayoutParams(LayoutParams.WRAP_CONTENT, (28 * d).toInt()),
        )
        readoutRow.addView(
            chargingIcon,
            LayoutParams(boltSlotPx, (15 * d).toInt()).apply {
                gravity = Gravity.CENTER_VERTICAL
                leftMargin = (2 * d).toInt()
            },
        )
        addView(readoutRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        labelView = TextView(context).apply {
            text = labelText
            textSize = 12.5f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT, Typeface.NORMAL)
            setTextColor(if (isDark) 0xFFA1A1AA.toInt() else 0xFF6E6E73.toInt())
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            setPadding(0, (4 * d).toInt(), 0, 0)
        }
        addView(labelView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun playEntranceAndShowcase(delayMs: Long) {
        if (entranceStarted) return
        entranceStarted = true
        val target = productImage ?: visualContainer

        // Hoạt ảnh xuất hiện kiểu AirPods: bật lên từ dưới + phóng nhẹ + xoay 3D vào vị trí
        val startRotY = when (motionKind) {
            ProductMotionKind.LEFT_BUD -> -20f
            ProductMotionKind.RIGHT_BUD -> 20f
            ProductMotionKind.CASE -> -18f
            ProductMotionKind.OVER_EAR -> -22f
        }
        target.scaleX = 0.72f
        target.scaleY = 0.72f
        target.translationY = 24f * d
        target.rotationY = startRotY
        target.alpha = 0f

        target.animate()
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .rotationY(0f)
            .alpha(1f)
            .setStartDelay(delayMs)
            .setDuration(520L)
            .setInterpolator(OvershootInterpolator(1.1f))
            .start()

        // Khởi chạy hoạt ảnh lơ lửng + nghiêng/xoay 3D liên tục ngay sau khi xuất hiện
        postDelayed({ startContinuousShowcase() }, delayMs + 420L)
    }

    private fun startContinuousShowcase() {
        val target = productImage ?: return
        if (!isAttachedToWindow) return
        idleAnimatorSet?.cancel()

        val floatY = ObjectAnimator.ofFloat(target, View.TRANSLATION_Y, 0f, -6.5f * d, 0f).apply {
            duration = when (motionKind) {
                ProductMotionKind.CASE -> 2900L
                ProductMotionKind.OVER_EAR -> 3100L
                else -> 2500L
            }
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }

        val scaleX = ObjectAnimator.ofFloat(target, View.SCALE_X, 1f, 1.045f, 1f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val scaleY = ObjectAnimator.ofFloat(target, View.SCALE_Y, 1f, 1.045f, 1f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }

        val rotAnim = when (motionKind) {
            ProductMotionKind.LEFT_BUD -> ObjectAnimator.ofFloat(target, View.ROTATION, -3.5f, 4.5f, -3.5f).apply {
                duration = 2800L
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
            }
            ProductMotionKind.RIGHT_BUD -> ObjectAnimator.ofFloat(target, View.ROTATION, 3.5f, -4.5f, 3.5f).apply {
                duration = 2800L
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
            }
            ProductMotionKind.CASE -> ObjectAnimator.ofFloat(target, View.ROTATION_Y, -10f, 10f, -10f).apply {
                duration = 3600L
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
            }
            ProductMotionKind.OVER_EAR -> ObjectAnimator.ofFloat(target, View.ROTATION_Y, -13f, 13f, -13f).apply {
                duration = 3800L
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
            }
        }

        idleAnimatorSet = AnimatorSet().apply {
            playTogether(floatY, scaleX, scaleY, rotAnim)
            start()
        }
    }

    fun stopAnimations() {
        idleAnimatorSet?.cancel()
        idleAnimatorSet = null
        productImage?.animate()?.cancel()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (entranceStarted && idleAnimatorSet == null) {
            startContinuousShowcase()
        }
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }

    fun setLevel(level: Int, charging: Boolean) {
        val valid = level in 0..100
        percentText.text = if (valid) "$level%" else "--"
        percentText.setTextColor(
            when {
                !valid -> if (isDark) 0xFF6E6E77.toInt() else 0xFF9CA3AF.toInt()
                level <= 20 && !charging -> 0xFFFF453A.toInt()
                else -> if (isDark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt()
            }
        )
        chargingIcon.visibility = if (charging && valid) View.VISIBLE else View.INVISIBLE

        val ring = visualContainer.getChildAt(0) as? SimpleRingBadge
        ring?.setLevel(level, charging)
    }

    private class SimpleRingBadge(
        context: Context,
        private val isDark: Boolean,
    ) : View(context) {
        private val d = resources.displayMetrics.density
        private var animatedLevel = 0f
        private var targetLevel = -1
        private var isCharging = false
        private var animator: ValueAnimator? = null

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5.5f * d
            color = if (isDark) 0x26FFFFFF else 0x1609090B
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5.5f * d
            strokeCap = Paint.Cap.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt()
            textSize = 20f * d
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        private val rect = RectF()

        fun setLevel(level: Int, charging: Boolean) {
            isCharging = charging
            if (level == targetLevel) {
                invalidate()
                return
            }
            val start = animatedLevel
            targetLevel = level
            val end = level.coerceIn(0, 100).toFloat()
            animator?.cancel()
            animator = ValueAnimator.ofFloat(start, end).apply {
                duration = 560L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    animatedLevel = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val pad = 6f * d
            rect.set(pad, pad, width - pad, height - pad)
            canvas.drawArc(rect, 0f, 360f, false, trackPaint)
            if (targetLevel in 0..100) {
                arcPaint.color = when {
                    !isCharging && targetLevel <= 20 -> 0xFFFF453A.toInt()
                    isDark -> 0xFFFFFFFF.toInt()
                    else -> 0xFF09090B.toInt()
                }
                canvas.drawArc(rect, -90f, 360f * (animatedLevel / 100f), false, arcPaint)
            }
            val txt = if (targetLevel in 0..100) "${animatedLevel.toInt()}%" else "--"
            val y = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(txt, width / 2f, y, textPaint)
        }
    }
}

/**
 * Thẻ Popup nổi phong cách Liquid Glass + AirPods (chiều cao 320dp, bo góc 34dp):
 * - Bỏ hoàn toàn thanh pin xanh & chữ "Đã kết nối".
 * - Ảnh 3D tai nghe / hộp sạc nền trong suốt với hoạt ảnh xoay nghiêng + bay bồng bềnh mượt mà.
 */
@SuppressLint("ViewConstructor")
class HeyMelodyPopupView(
    context: Context,
    private var deviceInfo: SonyDeviceInfo,
    private val isPreview: Boolean,
    private val settings: PopupSettings,
    private val onDismissClick: () -> Unit,
    private val onOpenAppClick: () -> Unit,
    private val onInteraction: () -> Unit,
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    val isDark: Boolean = when (settings.themeMode) {
        PopupThemeMode.DARK_OBSIDIAN -> true
        PopupThemeMode.LIGHT_CERAMIC -> false
        PopupThemeMode.FOLLOW_SYSTEM ->
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    private val cornerRadiusPx = 34f * d
    private val cardRect = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * d
    }

    private val titleView: TextView
    private val bodyContainer: LinearLayout
    private var leftUnit: FloatingProductUnitView? = null
    private var caseUnit: FloatingProductUnitView? = null
    private var rightUnit: FloatingProductUnitView? = null
    private var singleUnit: FloatingProductUnitView? = null
    private var currentLayoutSignature: String = ""
    private var dragStartY = 0f

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        minimumHeight = (320 * d).toInt()
        clipChildren = false
        clipToPadding = false
        setPadding((20 * d).toInt(), (12 * d).toInt(), (20 * d).toInt(), (24 * d).toInt())
        elevation = 28f * d

        val sansFont = runCatching { ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) }.getOrNull()

        val handle = View(context).apply {
            background = GradientDrawable().apply {
                setColor(if (isDark) 0x3DFFFFFF else 0x2609090B)
                cornerRadius = 4f * d
            }
        }
        addView(
            handle,
            LayoutParams((36 * d).toInt(), (4 * d).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (10 * d).toInt()
            },
        )

        val header = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (18 * d).toInt()
            }
        }

        titleView = TextView(context).apply {
            text = deviceInfo.displayName
            textSize = 24f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setTextColor(if (isDark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
        }
        header.addView(
            titleView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.CENTER
                leftMargin = (46 * d).toInt()
                rightMargin = (46 * d).toInt()
                topMargin = (2 * d).toInt()
            },
        )

        val closeVisualSize = (32 * d).toInt()
        val closeTouchSize = (48 * d).toInt()
        val closeWrapper = FrameLayout(context).apply {
            contentDescription = context.getString(R.string.cd_close_popup)
            setOnClickListener {
                onInteraction()
                onDismissClick()
            }
        }
        val closeBadge = TextView(context).apply {
            text = "✕"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(if (isDark) 0xE6FFFFFF.toInt() else 0xFF1C1C1E.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isDark) 0x26FFFFFF else 0x1209090B)
                setStroke((0.8f * d).toInt(), if (isDark) 0x33FFFFFF else 0x14000000)
            }
        }
        closeWrapper.addView(
            closeBadge,
            FrameLayout.LayoutParams(closeVisualSize, closeVisualSize, Gravity.CENTER),
        )
        header.addView(
            closeWrapper,
            FrameLayout.LayoutParams(closeTouchSize, closeTouchSize, Gravity.END or Gravity.CENTER_VERTICAL),
        )
        addView(header)

        bodyContainer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            minimumHeight = (218 * d).toInt()
            clipChildren = false
            clipToPadding = false
            setPadding(0, (6 * d).toInt(), 0, (4 * d).toInt())
        }
        addView(bodyContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        setOnClickListener {
            if (!isPreview) {
                onInteraction()
                onOpenAppClick()
            }
        }

        rebuildLayoutFor(deviceInfo.formFactor, BatteryState())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        fillPaint.shader = if (isDark) {
            LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(0xF01C1C23.toInt(), 0xF5111115.toInt(), 0xFA0B0B0E.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        } else {
            LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(0xFAFFFFFF.toInt(), 0xF5FBFBFD.toInt(), 0xF2EFF1F6.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        glowPaint.shader = RadialGradient(
            w * 0.5f, 0f, w * 0.72f,
            if (isDark) intArrayOf(0x28FFFFFF, 0x00FFFFFF) else intArrayOf(0xFFFFFFFF.toInt(), 0x00FFFFFF),
            null,
            Shader.TileMode.CLAMP,
        )

        borderPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            if (isDark) {
                intArrayOf(0x52FFFFFF, 0x1AFFFFFF, 0x0CFFFFFF)
            } else {
                intArrayOf(0xFFFFFFFF.toInt(), 0x18000000, 0x22000000)
            },
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val inset = borderPaint.strokeWidth / 2f
        cardRect.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(cardRect, cornerRadiusPx, cornerRadiusPx, fillPaint)
        canvas.drawRoundRect(cardRect, cornerRadiusPx, cornerRadiusPx, glowPaint)
        canvas.drawRoundRect(cardRect, cornerRadiusPx, cornerRadiusPx, borderPaint)
        super.onDraw(canvas)
    }

    private fun resolveLayoutSignature(formFactor: SonyFormFactor, battery: BatteryState): String {
        if (formFactor != SonyFormFactor.TRUE_WIRELESS) return formFactor.name
        val hasL = battery.left in 0..100
        val hasR = battery.right in 0..100
        return when {
            hasL && !hasR -> "TWS_LEFT_CASE"
            hasR && !hasL -> "TWS_CASE_RIGHT"
            else -> "TWS_ALL"
        }
    }

    private fun stopUnitAnimations() {
        leftUnit?.stopAnimations()
        caseUnit?.stopAnimations()
        rightUnit?.stopAnimations()
        singleUnit?.stopAnimations()
    }

    private fun rebuildLayoutFor(formFactor: SonyFormFactor, battery: BatteryState) {
        val signature = resolveLayoutSignature(formFactor, battery)
        if (signature == currentLayoutSignature) return
        currentLayoutSignature = signature

        stopUnitAnimations()
        bodyContainer.removeAllViews()
        leftUnit = null
        caseUnit = null
        rightUnit = null
        singleUnit = null

        when (signature) {
            "TWS_LEFT_CASE" -> {
                val l = FloatingProductUnitView(
                    context,
                    context.getString(R.string.label_left_bud),
                    R.drawable.img_xm4_left_bud,
                    isDark,
                    settings.showProductImages,
                    imageSizeDp = 118,
                    motionKind = ProductMotionKind.LEFT_BUD,
                )
                val c = FloatingProductUnitView(
                    context,
                    context.getString(R.string.label_charging_case),
                    R.drawable.img_xm4_case,
                    isDark,
                    settings.showProductImages,
                    imageSizeDp = 132,
                    motionKind = ProductMotionKind.CASE,
                )
                leftUnit = l
                caseUnit = c
                bodyContainer.addView(l, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                bodyContainer.addView(c, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                l.playEntranceAndShowcase(40L)
                c.playEntranceAndShowcase(110L)
            }
            "TWS_CASE_RIGHT" -> {
                val c = FloatingProductUnitView(
                    context,
                    context.getString(R.string.label_charging_case),
                    R.drawable.img_xm4_case,
                    isDark,
                    settings.showProductImages,
                    imageSizeDp = 132,
                    motionKind = ProductMotionKind.CASE,
                )
                val r = FloatingProductUnitView(
                    context,
                    context.getString(R.string.label_right_bud),
                    R.drawable.img_xm4_right_bud,
                    isDark,
                    settings.showProductImages,
                    imageSizeDp = 118,
                    motionKind = ProductMotionKind.RIGHT_BUD,
                )
                caseUnit = c
                rightUnit = r
                bodyContainer.addView(c, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                bodyContainer.addView(r, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                c.playEntranceAndShowcase(40L)
                r.playEntranceAndShowcase(110L)
            }
            "TWS_ALL" -> {
                val l = FloatingProductUnitView(
                    context,
                    context.getString(R.string.label_left_bud),
                    R.drawable.img_xm4_left_bud,
                    isDark,
                    settings.showProductImages,
                    imageSizeDp = 108,
                    motionKind = ProductMotionKind.LEFT_BUD,
                )
                val c = FloatingProductUnitView(
                    context,
                    context.getString(R.string.label_charging_case),
                    R.drawable.img_xm4_case,
                    isDark,
                    settings.showProductImages,
                    imageSizeDp = 124,
                    motionKind = ProductMotionKind.CASE,
                )
                val r = FloatingProductUnitView(
                    context,
                    context.getString(R.string.label_right_bud),
                    R.drawable.img_xm4_right_bud,
                    isDark,
                    settings.showProductImages,
                    imageSizeDp = 108,
                    motionKind = ProductMotionKind.RIGHT_BUD,
                )
                leftUnit = l
                caseUnit = c
                rightUnit = r
                bodyContainer.addView(l, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                bodyContainer.addView(c, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                bodyContainer.addView(r, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                l.playEntranceAndShowcase(30L)
                c.playEntranceAndShowcase(95L)
                r.playEntranceAndShowcase(160L)
            }
            else -> {
                val label = if (formFactor == SonyFormFactor.OVER_EAR) {
                    context.getString(R.string.label_headphone)
                } else {
                    context.getString(R.string.label_neckband)
                }
                val s = FloatingProductUnitView(
                    context,
                    label,
                    R.drawable.img_sony_over_ear,
                    isDark,
                    settings.showProductImages,
                    imageSizeDp = 168,
                    motionKind = ProductMotionKind.OVER_EAR,
                )
                singleUnit = s
                bodyContainer.addView(
                    s,
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
                )
                s.playEntranceAndShowcase(40L)
            }
        }
    }

    fun updateDeviceAndBattery(newInfo: SonyDeviceInfo, battery: BatteryState) {
        deviceInfo = newInfo
        titleView.text = newInfo.displayName
        rebuildLayoutFor(newInfo.formFactor, battery)

        if (newInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            leftUnit?.setLevel(battery.left, battery.leftCharging)
            caseUnit?.setLevel(battery.case, battery.caseCharging)
            rightUnit?.setLevel(battery.right, battery.rightCharging)
        } else {
            singleUnit?.setLevel(battery.primarySingleLevel, battery.primarySingleCharging)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartY = event.rawY
                onInteraction()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val rawDy = event.rawY - dragStartY
                val dy = if (rawDy >= 0f) rawDy else rawDy * 0.22f
                translationY = dy
                val dragRatio = (rawDy.coerceAtLeast(0f) / (240f * d)).coerceIn(0f, 1f)
                alpha = 1f - dragRatio * 0.65f
                val sc = 1f - dragRatio * 0.05f
                scaleX = sc
                scaleY = sc
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dy = event.rawY - dragStartY
                when {
                    dy > 62 * d -> onDismissClick()
                    abs(dy) < 8 * d && event.actionMasked == MotionEvent.ACTION_UP -> {
                        animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                            .setInterpolator(OvershootInterpolator(0.7f))
                            .setDuration(220L).start()
                        performClick()
                    }
                    else -> {
                        animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                            .setInterpolator(OvershootInterpolator(0.8f))
                            .setDuration(240L).start()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDetachedFromWindow() {
        stopUnitAnimations()
        super.onDetachedFromWindow()
    }
}
