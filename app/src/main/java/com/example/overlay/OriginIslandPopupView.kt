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
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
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

/**
 * Giao diện Popup dạng viên thuốc "Trên đảo" (mô phỏng Origin Island trên OriginOS 7):
 * - Nằm gọn ở cạnh trên quanh vùng camera đục lỗ, bung mượt dạng capsule.
 * - Giữ nguyên đồng bộ màu Trắng / Đen / Hệ thống, lọc 1 tai / 2 tai, <20% đỏ,
 *   tia sét xanh chỉ hiện khi sạc, vòng tròn đỏ L/R và chữ Case in đậm cùng màu chữ.
 */
@SuppressLint("ViewConstructor")
class OriginIslandPopupView(
    context: Context,
    private var deviceInfo: SonyDeviceInfo,
    private val isPreview: Boolean,
    private val settings: PopupSettings,
    cutoutBottomPx: Int,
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

    private val cornerRadiusPx = 30f * d
    private val cardRect = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
    }

    private val titleView: TextView
    private val bodyContainer: LinearLayout
    private val sansFont: Typeface? = runCatching {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
    }.getOrNull()

    private var leftUnit: IslandUnitView? = null
    private var caseUnit: IslandUnitView? = null
    private var rightUnit: IslandUnitView? = null
    private var singleUnit: IslandUnitView? = null
    private var currentSignature: String = ""
    private var dragStartY = 0f

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        elevation = 24f * d

        // Đẩy nội dung xuống nhẹ ngay dưới vùng camera đục lỗ để viên thuốc ôm gọn quanh camera
        val topPadPx = if (cutoutBottomPx > 0) {
            (cutoutBottomPx - (6 * d).toInt()).coerceIn((16 * d).toInt(), (36 * d).toInt())
        } else {
            (12 * d).toInt()
        }
        setPadding((16 * d).toInt(), topPadPx, (16 * d).toInt(), (13 * d).toInt())

        // Thanh tiêu đề nhỏ kiểu Origin Island: chấm xanh + tên model Sony
        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        val statusDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF30D158.toInt())
            }
        }
        titleView = TextView(context).apply {
            text = deviceInfo.displayName
            textSize = 13f
            typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setTextColor(if (isDark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt())
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
        }
        headerRow.addView(
            statusDot,
            LayoutParams((7 * d).toInt(), (7 * d).toInt()).apply {
                rightMargin = (6 * d).toInt()
            },
        )
        headerRow.addView(titleView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(
            headerRow,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (10 * d).toInt()
            },
        )

        bodyContainer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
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
                intArrayOf(0xFA0C0C0F.toInt(), 0xFC060608.toInt()),
                null,
                Shader.TileMode.CLAMP,
            )
        } else {
            LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(0xFCFFFFFF.toInt(), 0xF8F3F4F8.toInt()),
                null,
                Shader.TileMode.CLAMP,
            )
        }

        borderPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            if (isDark) intArrayOf(0x38FFFFFF, 0x16FFFFFF) else intArrayOf(0xFFFFFFFF.toInt(), 0x1A000000),
            null,
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val inset = borderPaint.strokeWidth / 2f
        cardRect.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(cardRect, cornerRadiusPx, cornerRadiusPx, fillPaint)
        canvas.drawRoundRect(cardRect, cornerRadiusPx, cornerRadiusPx, borderPaint)
        super.onDraw(canvas)
    }

    private fun isBudActive(level: Int, charging: Boolean): Boolean =
        level in 1..100 || (level == 0 && charging)

    private fun resolveSignature(formFactor: SonyFormFactor, battery: BatteryState): String {
        if (formFactor != SonyFormFactor.TRUE_WIRELESS) return formFactor.name
        val hasL = isBudActive(battery.left, battery.leftCharging)
        val hasR = isBudActive(battery.right, battery.rightCharging)
        return when {
            hasL && !hasR -> "TWS_LEFT_CASE"
            hasR && !hasL -> "TWS_CASE_RIGHT"
            else -> "TWS_ALL"
        }
    }

    private fun stopAnimations() {
        leftUnit?.stopAnim()
        caseUnit?.stopAnim()
        rightUnit?.stopAnim()
        singleUnit?.stopAnim()
    }

    private fun rebuildLayoutFor(formFactor: SonyFormFactor, battery: BatteryState) {
        val sig = resolveSignature(formFactor, battery)
        if (sig == currentSignature) return
        currentSignature = sig

        stopAnimations()
        bodyContainer.removeAllViews()
        leftUnit = null
        caseUnit = null
        rightUnit = null
        singleUnit = null

        when (sig) {
            "TWS_LEFT_CASE" -> {
                val l = IslandUnitView(context, context.getString(R.string.label_left_bud), R.drawable.img_xm4_left_bud, isDark, sansFont, true, 42)
                val c = IslandUnitView(context, context.getString(R.string.label_charging_case), R.drawable.img_xm4_case, isDark, sansFont, false, 46)
                leftUnit = l
                caseUnit = c
                bodyContainer.addView(l, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                bodyContainer.addView(c, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                l.startFloat(0L)
                c.startFloat(120L)
            }
            "TWS_CASE_RIGHT" -> {
                val c = IslandUnitView(context, context.getString(R.string.label_charging_case), R.drawable.img_xm4_case, isDark, sansFont, false, 46)
                val r = IslandUnitView(context, context.getString(R.string.label_right_bud), R.drawable.img_xm4_right_bud, isDark, sansFont, true, 42)
                caseUnit = c
                rightUnit = r
                bodyContainer.addView(c, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                bodyContainer.addView(r, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                c.startFloat(0L)
                r.startFloat(120L)
            }
            "TWS_ALL" -> {
                val l = IslandUnitView(context, context.getString(R.string.label_left_bud), R.drawable.img_xm4_left_bud, isDark, sansFont, true, 38)
                val c = IslandUnitView(context, context.getString(R.string.label_charging_case), R.drawable.img_xm4_case, isDark, sansFont, false, 42)
                val r = IslandUnitView(context, context.getString(R.string.label_right_bud), R.drawable.img_xm4_right_bud, isDark, sansFont, true, 38)
                leftUnit = l
                caseUnit = c
                rightUnit = r
                bodyContainer.addView(l, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                bodyContainer.addView(c, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                bodyContainer.addView(r, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                l.startFloat(0L)
                c.startFloat(100L)
                r.startFloat(200L)
            }
            else -> {
                val label = if (formFactor == SonyFormFactor.OVER_EAR) {
                    context.getString(R.string.label_headphone)
                } else {
                    context.getString(R.string.label_neckband)
                }
                val s = IslandUnitView(context, label, R.drawable.img_sony_over_ear, isDark, sansFont, false, 50)
                singleUnit = s
                bodyContainer.addView(s, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                s.startFloat(0L)
            }
        }
    }

    fun updateDeviceAndBattery(newInfo: SonyDeviceInfo, battery: BatteryState) {
        deviceInfo = newInfo
        titleView.text = newInfo.displayName
        rebuildLayoutFor(newInfo.formFactor, battery)

        if (newInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            leftUnit?.setLevel(
                if (isBudActive(battery.left, battery.leftCharging)) battery.left else -1,
                battery.leftCharging,
            )
            caseUnit?.setLevel(battery.case, battery.caseCharging)
            rightUnit?.setLevel(
                if (isBudActive(battery.right, battery.rightCharging)) battery.right else -1,
                battery.rightCharging,
            )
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
                val dy = if (rawDy <= 0f) rawDy else rawDy * 0.2f
                translationY = dy
                val ratio = ((-rawDy).coerceAtLeast(0f) / (120f * d)).coerceIn(0f, 1f)
                alpha = 1f - ratio * 0.65f
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dy = event.rawY - dragStartY
                when {
                    dy < -34 * d -> onDismissClick()
                    abs(dy) < 8 * d && event.actionMasked == MotionEvent.ACTION_UP -> {
                        animate().translationY(0f).alpha(1f).setDuration(180L)
                            .setInterpolator(OvershootInterpolator(0.7f)).start()
                        performClick()
                    }
                    else -> {
                        animate().translationY(0f).alpha(1f).setDuration(200L)
                            .setInterpolator(OvershootInterpolator(0.75f)).start()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }

    private class IslandUnitView(
        context: Context,
        labelText: String,
        drawableRes: Int,
        private val isDark: Boolean,
        sansFont: Typeface?,
        isBudSideBadge: Boolean,
        imageSizeDp: Int,
    ) : LinearLayout(context) {

        private val d = resources.displayMetrics.density
        private val productImage: ImageView
        private val percentText: TextView
        private val chargingIcon: ImageView
        private var animSet: AnimatorSet? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)

            val imgSizePx = (imageSizeDp * d).toInt()
            productImage = ImageView(context).apply {
                setImageResource(drawableRes)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = labelText
            }
            addView(productImage, LayoutParams(imgSizePx, imgSizePx))

            val textCol = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding((5 * d).toInt(), 0, 0, 0)
            }

            val pctRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            percentText = TextView(context).apply {
                text = "--"
                textSize = 13.5f
                typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
                fontFeatureSettings = "tnum"
                setTextColor(if (isDark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt())
                includeFontPadding = false
                maxLines = 1
            }
            chargingIcon = ImageView(context).apply {
                setImageResource(R.drawable.ic_bolt_charge)
                setColorFilter(0xFF28CD41.toInt())
                scaleType = ImageView.ScaleType.FIT_CENTER
                visibility = View.GONE
                contentDescription = context.getString(R.string.label_charging)
            }
            pctRow.addView(percentText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            pctRow.addView(
                chargingIcon,
                LayoutParams((14 * d).toInt(), (15 * d).toInt()).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    leftMargin = (1 * d).toInt()
                },
            )
            textCol.addView(pctRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            val labelColor = if (isDark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt()
            if (isBudSideBadge) {
                val badgePx = (16 * d).toInt()
                val badge = TextView(context).apply {
                    text = labelText
                    textSize = 9.5f
                    typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
                    setTextColor(labelColor)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    maxLines = 1
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xFFD93025.toInt())
                    }
                }
                textCol.addView(
                    badge,
                    LayoutParams(badgePx, badgePx).apply {
                        topMargin = (3 * d).toInt()
                    },
                )
            } else {
                val label = TextView(context).apply {
                    text = labelText
                    textSize = 10f
                    typeface = Typeface.create(sansFont ?: Typeface.DEFAULT_BOLD, Typeface.BOLD)
                    setTextColor(labelColor)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    maxLines = 1
                }
                textCol.addView(
                    label,
                    LayoutParams(LayoutParams.WRAP_CONTENT, (16 * d).toInt()).apply {
                        topMargin = (3 * d).toInt()
                    },
                )
            }

            addView(textCol, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }

        fun setLevel(level: Int, charging: Boolean) {
            val valid = level in 0..100
            percentText.text = if (valid) "$level%" else "--"
            percentText.setTextColor(
                when {
                    !valid -> if (isDark) 0xFF6E6E77.toInt() else 0xFF9CA3AF.toInt()
                    !charging && level < 20 -> 0xFFFF453A.toInt()
                    else -> if (isDark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt()
                }
            )
            chargingIcon.visibility = if (charging && valid) View.VISIBLE else View.GONE
        }

        fun startFloat(delayMs: Long) {
            stopAnim()
            val floatY = ObjectAnimator.ofFloat(productImage, View.TRANSLATION_Y, 0f, -2.5f * d, 0f).apply {
                duration = 2400L
                startDelay = delayMs
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
            }
            val scale = ObjectAnimator.ofFloat(productImage, View.SCALE_X, 1f, 1.04f, 1f).apply {
                duration = 2400L
                startDelay = delayMs
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
            }
            val scaleY = ObjectAnimator.ofFloat(productImage, View.SCALE_Y, 1f, 1.04f, 1f).apply {
                duration = 2400L
                startDelay = delayMs
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
            }
            animSet = AnimatorSet().apply {
                playTogether(floatY, scale, scaleY)
                start()
            }
        }

        fun stopAnim() {
            animSet?.cancel()
            animSet = null
        }
    }
}
