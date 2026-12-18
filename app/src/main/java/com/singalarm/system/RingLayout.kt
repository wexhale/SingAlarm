package com.singalarm.system

import com.singalarm.ui.AppTheme
import android.animation.ValueAnimator
import android.view.animation.PathInterpolator
import com.singalarm.ui.SmoothMotion
import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import com.singalarm.R
import com.singalarm.data.Alarm
import com.singalarm.data.SILENT_RING_URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal class RingLayout(
    activity: Activity, private var colors: AppTheme, alarm: Alarm, preview: Boolean, back: () -> Unit,
    slideAction: () -> Unit, challenge: () -> Unit, trial: (Boolean) -> Unit,
    canSnooze: Boolean, snooze: () -> Unit
) : LinearLayout(activity) {
    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private val labels = mutableMapOf<TextView, AppTheme.() -> Int>()
    var snoozeView: TextView? = null
        private set
    private var snoozeBackground: GradientDrawable? = null
    private var forceCloseView: TextView? = null
    private var forceCloseContainer: View? = null
    private var forceCloseBackground: GradientDrawable? = null
    private var forceCloseHighlighted = false
    private var legendRow: LinearLayout? = null
    private val heartbeat = ImageView(context)
    private val slide = RingSlide(context, if (alarm.singing) "滑动开始跟唱" else "滑动关闭闹钟", slideAction, colors)
    private val surface = GradientDrawable()

    private fun text(value: String, size: Float, tint: AppTheme.() -> Int = AppTheme::foreground) = TextView(context).apply {
        text = value
        textSize = size
        labels[this] = tint
        setTextColor(tint(colors))
        gravity = Gravity.CENTER
        includeFontPadding = false
    }

    private fun column() = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    private val progressGroup = column()
    private val gesture = column()
    private val footer = column()
    private var recordTrial = false
    private val singingMode = alarm.singing

    val song = text("", 14f, AppTheme::muted)
    val clock = text("", 76f)
    val status = text("", 14f, AppTheme::muted)
    val total = text("", 12f, AppTheme::muted)
    val wave = RingWaveView(context, if (alarm.singing) RingWaveView.Mode.SINGING else RingWaveView.Mode.NORMAL)
    val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal)

    init {
        orientation = VERTICAL
        surface.orientation = GradientDrawable.Orientation.TL_BR
        background = surface
        setOnApplyWindowInsetsListener { view, insets ->
            val sides = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(sides.left, sides.top, sides.right, sides.bottom)
            insets
        }

        heartbeat.apply {
            setImageResource(R.drawable.brand_header_icon)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val forceCloseSlot = if (alarm.singing) {
            val pill = GradientDrawable().apply { cornerRadius = dp(16).toFloat() }
            forceCloseBackground = pill
            val label = TextView(context).apply {
                text = "强制关闭"
                textSize = 12f
                gravity = Gravity.CENTER
                includeFontPadding = false
                background = pill
                setPadding(dp(12), dp(6), dp(12), dp(6))
            }
            forceCloseView = label
            FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
                contentDescription = "强制关闭"
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                attachSmoothPress(glowColor = { 0xFFB496FF.toInt() }, cornerRadiusPx = dp(16).toFloat())
                setOnClickListener { challenge() }
                addView(label, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            }.also { forceCloseContainer = it }
        } else null

        if (preview) {
            val toolbar = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(12), 0)
                addView(heartbeat, dp(28), dp(28))
                addView(text("‹", 32f).apply {
                    contentDescription = "返回"
                    isFocusable = true
                    attachSmoothPress(glowColor = { colors.foreground }, cornerRadiusPx = dp(22).toFloat())
                    setOnClickListener { back() }
                }, dp(44), dp(48))
                addView(text(if (alarm.singing) "跟唱闹钟" else "普通闹钟", 21f).apply {
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(12), 0, 0, 0)
                })
                addView(Space(context), LayoutParams(0, 1, 1f))
                if (forceCloseSlot != null) {
                    addView(forceCloseSlot, LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)))
                }
            }
            addView(toolbar, -1, dp(56))
            if (alarm.singing && context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                toolbar.setOnLongClickListener {
                    val box = CheckBox(context).apply { text = "保存本次采样（录音与播放参考）"; isChecked = recordTrial }
                    android.app.AlertDialog.Builder(context).setTitle("试次采样").setView(box)
                        .setPositiveButton("确认") { _, _ -> recordTrial = box.isChecked; trial(recordTrial) }
                        .setNegativeButton("取消", null).show()
                    true
                }
            }
        } else {
            val topBar = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(4), dp(12), 0)
                addView(heartbeat, dp(28), dp(28))
                addView(Space(context), LayoutParams(0, 1, 1f))
                if (forceCloseSlot != null) {
                    addView(forceCloseSlot, LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)))
                }
            }
            addView(topBar, -1, dp(52))
        }

        val body = column().apply { setPadding(dp(28), dp(if (preview) 10 else 0), dp(28), dp(22)) }
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            overScrollMode = OVER_SCROLL_NEVER
            addView(body, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        }
        addView(scroll, LayoutParams(-1, 0, 1f))

        body.addView(text(LocalDate.now().format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)), 14f, AppTheme::muted))
        clock.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        body.addView(clock, -1, dp(92))

        val customLabel = alarm.label.trim().takeIf { it.isNotEmpty() && it != "闹钟" }
        song.maxLines = 1
        song.ellipsize = android.text.TextUtils.TruncateAt.END
        if (customLabel != null) {
            val title = text(customLabel, 19f).apply {
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            body.addView(title, -1, -2)
            song.textSize = 13f
            body.addView(song, LayoutParams(-1, -2).apply { topMargin = dp(4) })
        } else {
            song.textSize = 15f
            body.addView(song, LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }

        if (canSnooze) {
            val pill = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
            }
            snoozeBackground = pill
            body.addView(text(SnoozeNotification.buttonText(alarm.snoozeSeconds), 14f, AppTheme::foreground).apply {
                isClickable = true
                isFocusable = true
                background = pill
                minHeight = dp(44)
                setPadding(dp(20), dp(10), dp(20), dp(10))
                snoozeView = this
                attachSmoothPress(glowColor = { colors.foreground }, cornerRadiusPx = dp(22).toFloat())
                setOnClickListener { snooze() }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14)
            })
        }

        body.addView(Space(context), LayoutParams(1, 0, 0.65f))

        val waves = column()
        if (alarm.singing) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            fun legendItem(dotColor: Int, labelText: String) = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val dot = View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(dotColor)
                    }
                }
                addView(dot, LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(5) })
                addView(text(labelText, 12f, AppTheme::muted), LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            }
            row.addView(legendItem(0xFFB496FF.toInt(), "原唱"), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(14)
            })
            row.addView(legendItem(0xFF52FFCA.toInt(), "我的声音"), LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            row.visibility = GONE
            legendRow = row
            waves.addView(row, LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }

        waves.addView(wave, LayoutParams(-1, dp(if (alarm.singing) 182 else 172)))

        progress.max = (alarm.targetSeconds * 1000).coerceAtLeast(1)

        progressGroup.addView(progress, LayoutParams(-1, dp(8)).apply { topMargin = dp(10); bottomMargin = dp(8) })
        progressGroup.addView(total, -1, -2)
        progressGroup.visibility = GONE
        waves.addView(progressGroup, -1, -2)

        body.addView(waves, -1, -2)
        body.addView(Space(context), LayoutParams(1, 0, 0.55f))
        body.addView(status, -1, -2)

        val hint = if (alarm.singing) "滑动开始跟唱" else "滑动关闭闹钟"
        gesture.setPadding(0, dp(14), 0, dp(12))
        gesture.addView(slide.apply { contentDescription = hint }, -1, dp(72))
        body.addView(gesture, -1, -2)
        body.addView(footer, -1, -2)

        applyColors(colors)
        showCapture(false)
    }

    fun emphasizeForceClose(highlight: Boolean) {
        forceCloseHighlighted = highlight
        applyForceCloseStyle()
    }

    private fun applyForceCloseStyle() {
        val bg = forceCloseBackground ?: return
        val label = forceCloseView ?: return
        if (forceCloseHighlighted) {
            bg.setColor(0x444D466E)
            bg.setStroke(dp(1).coerceAtLeast(1), 0xAAB496FF.toInt())
            label.setTextColor(colors.foreground)
        } else {
            bg.setColor(0x284B4F66)
            bg.setStroke(dp(1).coerceAtLeast(1), 0x2E7B809C)
            label.setTextColor(0x8AA6ABC2.toInt())
        }
    }

    fun applyColors(theme: AppTheme) {
        colors = theme
        surface.colors = lockGradient(singingMode)
        labels.forEach { (label, tint) -> label.setTextColor(tint(theme)) }
        progress.progressTintList = ColorStateList.valueOf(theme.accent)
        progress.progressBackgroundTintList = ColorStateList.valueOf(theme.border)

        snoozeBackground?.apply {
            setColor(theme.card)
            setStroke(dp(1).coerceAtLeast(1), theme.border)
        }
        applyForceCloseStyle()

        slide.colors = theme
        slide.invalidate()
    }

    fun showCapture(active: Boolean) {
        wave.setCaptureActive(singingMode && active)
        legendRow?.visibility = if (singingMode && active) VISIBLE else GONE
        progressGroup.visibility = if (active) VISIBLE else GONE
        gesture.visibility = if (active) GONE else VISIBLE
    }

    fun showFinished(message: String, back: () -> Unit) {
        snoozeView?.visibility = GONE
        forceCloseContainer?.visibility = GONE
        legendRow?.visibility = GONE
        gesture.visibility = GONE
        progressGroup.visibility = GONE
        wave.stop()
        status.text = message
        labels[status] = AppTheme::accent
        status.setTextColor(colors.accent)
        footer.removeAllViews()
        footer.addView(text("返回预览", 14f, AppTheme::muted).apply {
            isFocusable = true
            attachSmoothPress(glowColor = { colors.foreground }, cornerRadiusPx = dp(12).toFloat())
            setOnClickListener { back() }
        }, -1, dp(44))
    }
}

private val SmoothPressInInterpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
private val SmoothPressOutInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

private class SmoothRippleDrawable(
    private val cornerRadiusPx: Float
) : android.graphics.drawable.Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()
    private val rectF = RectF()
    var originX = 0f
    var originY = 0f
    var radiusProgress = 0f
    var alphaProgress = 0f
    var maxAlpha = 31
    var colorRgb = 0x00f2f7f5

    override fun draw(canvas: Canvas) {
        if (alphaProgress <= 0.001f) return
        val b = bounds
        if (b.isEmpty) return
        val cx = originX.coerceIn(b.left.toFloat(), b.right.toFloat())
        val cy = originY.coerceIn(b.top.toFloat(), b.bottom.toFloat())
        val maxDistX = maxOf(cx - b.left, b.right - cx)
        val maxDistY = maxOf(cy - b.top, b.bottom - cy)
        val maxRadius = kotlin.math.hypot(maxDistX.toDouble(), maxDistY.toDouble()).toFloat() * 1.18f
        val r = (maxRadius * (0.14f + 0.86f * radiusProgress)).coerceAtLeast(1f)
        val peakA = (maxAlpha * alphaProgress).roundToInt().coerceIn(0, 255)
        val midA = (peakA * 0.86f).roundToInt()
        val outerA = (peakA * 0.34f).roundToInt()
        paint.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(
                (peakA shl 24) or colorRgb,
                (midA shl 24) or colorRgb,
                (outerA shl 24) or colorRgb,
                colorRgb
            ),
            floatArrayOf(0f, 0.60f, 0.84f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.save()
        if (cornerRadiusPx > 0f) {
            rectF.set(b)
            clipPath.reset()
            clipPath.addRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
            canvas.clipPath(clipPath)
        } else {
            canvas.clipRect(b)
        }
        canvas.drawCircle(cx, cy, r, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

internal fun View.attachSmoothPress(
    glowColor: () -> Int = { 0xfff2f7f5.toInt() },
    maxGlowAlpha: Int = 31,
    cornerRadiusPx: Float = 0f
) {
    val ripple = SmoothRippleDrawable(cornerRadiusPx).apply {
        maxAlpha = maxGlowAlpha
        colorRgb = glowColor() and 0x00ffffff
    }
    foreground = ripple
    var expandAnimator: ValueAnimator? = null
    var alphaAnimator: ValueAnimator? = null
    var pressedAtMs = 0L

    fun startPress(x: Float, y: Float) {
        expandAnimator?.cancel()
        alphaAnimator?.cancel()
        pressedAtMs = System.currentTimeMillis()
        ripple.originX = x
        ripple.originY = y
        ripple.colorRgb = glowColor() and 0x00ffffff
        ripple.maxAlpha = maxGlowAlpha
        ripple.radiusProgress = 0f
        expandAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SmoothMotion.RIPPLE_EXPAND_MS.toLong()
            interpolator = SmoothPressOutInterpolator
            addUpdateListener { anim ->
                ripple.radiusProgress = anim.animatedValue as Float
                ripple.invalidateSelf()
            }
            start()
        }
        alphaAnimator = ValueAnimator.ofFloat(ripple.alphaProgress, 1f).apply {
            duration = SmoothMotion.RIPPLE_FADE_IN_MS.toLong()
            interpolator = SmoothPressInInterpolator
            addUpdateListener { anim ->
                ripple.alphaProgress = anim.animatedValue as Float
                ripple.invalidateSelf()
            }
            start()
        }
    }

    fun finishPress() {
        val elapsed = System.currentTimeMillis() - pressedAtMs
        val holdDelay = (SmoothMotion.RIPPLE_MIN_HOLD_MS - elapsed).coerceAtLeast(0L)
        alphaAnimator?.cancel()
        alphaAnimator = ValueAnimator.ofFloat(ripple.alphaProgress.coerceAtLeast(0.85f), 0f).apply {
            startDelay = holdDelay
            duration = SmoothMotion.RIPPLE_FADE_OUT_MS.toLong()
            interpolator = SmoothPressOutInterpolator
            addUpdateListener { anim ->
                ripple.alphaProgress = anim.animatedValue as Float
                ripple.invalidateSelf()
            }
            start()
        }
    }

    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            expandAnimator?.cancel()
            alphaAnimator?.cancel()
            expandAnimator = null
            alphaAnimator = null
            ripple.alphaProgress = 0f
            ripple.radiusProgress = 0f
            ripple.invalidateSelf()
        }
    })

    setOnTouchListener { _, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> startPress(event.x, event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finishPress()
        }
        false
    }
}

private class RingSlide(c: Context, private val label: String, private val activate: () -> Unit, var colors: AppTheme) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val handleRadius = 28 * density
    private var fraction = 0f
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var offset = 0f
    private var rebound: ValueAnimator? = null
    private val travel get() = (width - height).coerceAtLeast(0)
    private val center get() = height * .5f + travel * fraction

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val y = height * .5f
        val margin = density
        val radius = handleRadius
        paint.color = colors.card
        canvas.drawRoundRect(margin, margin, width - margin, height - margin, y, y, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = colors.border
        canvas.drawRoundRect(margin, margin, width - margin, height - margin, y, y, paint)
        paint.style = Paint.Style.FILL

        paint.color = colors.muted
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 14 * resources.displayMetrics.scaledDensity
        val labelStart = y + radius + 8 * density
        val labelEnd = width - 36 * density
        paint.textSize *= ((labelEnd - labelStart).coerceAtLeast(0f) / paint.measureText(label)).coerceAtMost(1f)
        val animate = ValueAnimator.areAnimatorsEnabled()
        paint.alpha = if (animate) (255 * (1 - fraction * 2).coerceAtLeast(0f)).toInt()
            else if (fraction == 0f) 255 else 0
        val baseline = y - (paint.descent() + paint.ascent()) / 2
        canvas.drawText(label, (labelStart + labelEnd) * .5f, baseline, paint)
        val endX = width - 22 * density
        paint.color = colors.muted
        paint.strokeWidth = 1.5f * density
        canvas.drawLine(endX - 4 * density, y - 5 * density, endX, y, paint)
        canvas.drawLine(endX, y, endX - 4 * density, y + 5 * density, paint)
        val x = center
        paint.color = colors.accent
        if (animate && pointer != MotionEvent.INVALID_POINTER_ID) {
            for (i in 1..5) {
                val px = x - radius - i * 5 * density
                if (px < y) break
                paint.alpha = 110 - i * 16
                canvas.drawCircle(px, y + (i % 3 - 1) * 3 * density, (6 - i) * .45f * density, paint)
            }
        }
        paint.alpha = 12
        canvas.drawCircle(x, y, radius + 4 * density, paint)
        paint.alpha = 22
        canvas.drawCircle(x, y, radius + 2 * density, paint)
        paint.color = colors.gradientStart
        canvas.drawCircle(x, y, radius, paint)
        paint.color = colors.accent
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        canvas.drawCircle(x, y, radius - density, paint)
        val arrow = 6 * density
        canvas.drawLine(x - arrow, y, x + arrow, y, paint)
        canvas.drawLine(x, y - arrow, x + arrow, y, paint)
        canvas.drawLine(x, y + arrow, x + arrow, y, paint)
        paint.style = Paint.Style.FILL
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dx = e.x - center
                val dy = e.y - height * .5f
                val radius = handleRadius
                if (travel == 0 || dx * dx + dy * dy > radius * radius) return false
                rebound?.cancel()
                pointer = e.getPointerId(0)
                offset = dx
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (pointer == MotionEvent.INVALID_POINTER_ID) return true
                val index = e.findPointerIndex(pointer)
                if (index < 0 || travel == 0) {
                    resetDrag(true)
                    return true
                }
                fraction = ((e.getX(index) - offset - height * .5f) / travel).coerceIn(0f, 1f)
                invalidate()
                if (fraction == 1f) performClick()
                else if (e.actionMasked == MotionEvent.ACTION_UP) resetDrag(true)
            }
            MotionEvent.ACTION_CANCEL -> resetDrag(true)
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointer) resetDrag(true)
        }
        return true
    }

    override fun performClick(): Boolean {
        if (!isShown || !isEnabled) return false
        resetDrag(false)
        super.performClick()
        activate()
        return true
    }

    private fun resetDrag(animated: Boolean) {
        if (pointer != MotionEvent.INVALID_POINTER_ID) parent?.requestDisallowInterceptTouchEvent(false)
        pointer = MotionEvent.INVALID_POINTER_ID
        rebound?.cancel()
        rebound = null
        if (animated && fraction > 0f && ValueAnimator.areAnimatorsEnabled()) {
            rebound = ValueAnimator.ofFloat(fraction, 0f).apply {
                duration = 180
                addUpdateListener {
                    fraction = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            fraction = 0f
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        resetDrag(false)
        super.onDetachedFromWindow()
    }
}
