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
import android.os.Build
import android.os.SystemClock
import android.view.*
import android.widget.*
import com.singalarm.R
import com.singalarm.data.Alarm
import com.singalarm.data.SILENT_RING_URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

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
    private var backChevronView: RingIconView? = null
    private val heartbeat = ImageView(context)
    private val slide = RingSlide(context, context.getString(if (alarm.singing) R.string.notif_ring_slide_sing else R.string.notif_ring_slide_dismiss), slideAction, colors)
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
        clipChildren = false
        clipToPadding = false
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
                text = context.getString(R.string.ring_force_close)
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
                contentDescription = context.getString(R.string.ring_force_close)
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
                val backView = RingIconView(context, RingVectorIcon.CHEVRON_LEFT, dp(24).toFloat()).apply {
                    contentDescription = context.getString(R.string.common_back)
                    isClickable = true
                    isFocusable = true
                    iconColor = colors.foreground
                    attachSmoothPress(glowColor = { colors.foreground }, cornerRadiusPx = dp(22).toFloat())
                    setOnClickListener { back() }
                }
                backChevronView = backView
                addView(backView, dp(44), dp(48))
                addView(text(context.getString(if (alarm.singing) R.string.home_singing_alarm else R.string.home_normal_alarm), 21f).apply {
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
                    val box = CheckBox(context).apply { text = context.getString(R.string.ring_trial_capture_checkbox); isChecked = recordTrial }
                    android.app.AlertDialog.Builder(context).setTitle(R.string.ring_trial_capture_title).setView(box)
                        .setPositiveButton(R.string.common_confirm) { _, _ -> recordTrial = box.isChecked; trial(recordTrial) }
                        .setNegativeButton(R.string.common_cancel, null).show()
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

        val body = column().apply {
            clipChildren = false
            clipToPadding = false
            setPadding(dp(28), dp(if (preview) 10 else 0), dp(28), dp(22))
        }
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            overScrollMode = OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            addView(body, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        }
        addView(scroll, LayoutParams(-1, 0, 1f))

        body.addView(text(DateFormatting.formatMonthDayWeekday(context), 14f, AppTheme::muted))
        clock.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        body.addView(clock, -1, dp(92))

        val customLabel = alarm.label.trim().takeIf { it.isNotEmpty() && it != "闹钟" && it != context.getString(R.string.page_alarms) }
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
            body.addView(text(SnoozeNotification.buttonText(context, alarm.snoozeSeconds), 14f, AppTheme::foreground).apply {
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
            row.addView(legendItem(0xFFB496FF.toInt(), context.getString(R.string.ring_original_vocal)), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(14)
            })
            row.addView(legendItem(0xFF52FFCA.toInt(), context.getString(R.string.ring_my_voice)), LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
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

        val hint = context.getString(if (alarm.singing) R.string.notif_ring_slide_sing else R.string.notif_ring_slide_dismiss)
        val slidePadX = slide.overflowPadX
        val slidePadY = slide.overflowPadY
        gesture.clipChildren = false
        gesture.clipToPadding = false
        gesture.setPadding(0, dp(14), 0, dp(12))
        gesture.addView(
            slide.apply { contentDescription = hint },
            LayoutParams(-1, dp(72) + slidePadY * 2).apply {
                leftMargin = -slidePadX
                rightMargin = -slidePadX
                topMargin = -slidePadY
                bottomMargin = -slidePadY
            }
        )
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

        backChevronView?.apply {
            iconColor = theme.foreground
            invalidate()
        }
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
        footer.addView(text(context.getString(R.string.ring_back_preview), 14f, AppTheme::muted).apply {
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

internal enum class RingVectorIcon(buildPath: Path.() -> Unit) {
    // 对齐 SingAlarmIcons.ArrowForward（高对比双峰箭）
    ARROW_FORWARD({
        moveTo(3f, 12f)
        lineTo(9.6f, 12f)
        lineTo(11.2f, 4.6f)
        lineTo(13.2f, 19.4f)
        lineTo(15.2f, 9.6f)
        lineTo(16.9f, 14.8f)
        lineTo(18.2f, 12f)
        lineTo(21.0f, 12f)
    }),
    // 对齐 SingAlarmIcons.ChevronLeft（表盘弧线）
    CHEVRON_LEFT({
        moveTo(14.6f, 5.8f)
        cubicTo(12.4f, 7.8f, 10.2f, 9.9f, 9.0f, 12.0f)
        cubicTo(10.2f, 14.1f, 12.4f, 16.2f, 14.6f, 18.2f)
    }),
    // 对齐 SingAlarmIcons.ChevronRight（表盘弧线）
    CHEVRON_RIGHT({
        moveTo(9.4f, 5.8f)
        cubicTo(11.6f, 7.8f, 13.8f, 9.9f, 15.0f, 12.0f)
        cubicTo(13.8f, 14.1f, 11.6f, 16.2f, 9.4f, 18.2f)
    }),
    // 对齐 SingAlarmIcons.AlarmOff（弧肩心电耳斜杠）
    ALARM_OFF({
        val body = RectF(5.6f, 7.6f, 18.4f, 20.4f)
        addArc(body, -120f, 146f)
        addArc(body, 58f, 138f)
        moveTo(7.8f, 19.3f); lineTo(6.5f, 20.8f)
        moveTo(16.2f, 19.3f); lineTo(17.3f, 20.6f)
        moveTo(4.2f, 8.6f); lineTo(5.5f, 5.6f); lineTo(6.8f, 8.0f); lineTo(8.2f, 4.4f); lineTo(9.2f, 6.6f)
        moveTo(19.8f, 8.6f); lineTo(18.5f, 5.6f); lineTo(17.2f, 8.0f); lineTo(15.8f, 4.4f); lineTo(14.8f, 6.6f)
        moveTo(3.8f, 3.8f); lineTo(20.2f, 20.2f)
    }),
    // 对齐 SingAlarmIcons.AlarmCancel（声波耳闹钟框 + 中央叉号）
    ALARM_CANCEL({
        addCircle(12f, 14f, 6.4f, Path.Direction.CW)
        moveTo(7.8f, 19.3f); lineTo(6.5f, 20.8f)
        moveTo(16.2f, 19.3f); lineTo(17.5f, 20.8f)
        moveTo(4.2f, 8.6f); lineTo(5.5f, 5.6f); lineTo(6.8f, 8.0f); lineTo(8.2f, 4.4f); lineTo(9.2f, 6.6f)
        moveTo(19.8f, 8.6f); lineTo(18.5f, 5.6f); lineTo(17.2f, 8.0f); lineTo(15.8f, 4.4f); lineTo(14.8f, 6.6f)
        moveTo(9.6f, 11.6f); lineTo(14.4f, 16.4f)
        moveTo(14.4f, 11.6f); lineTo(9.6f, 16.4f)
    }),
    // 对齐 SingAlarmIcons.AlarmChecked（声波耳闹钟框 + 中央勾选）
    ALARM_CHECKED({
        addCircle(12f, 14f, 6.4f, Path.Direction.CW)
        moveTo(7.8f, 19.3f); lineTo(6.5f, 20.8f)
        moveTo(16.2f, 19.3f); lineTo(17.5f, 20.8f)
        moveTo(4.2f, 8.6f); lineTo(5.5f, 5.6f); lineTo(6.8f, 8.0f); lineTo(8.2f, 4.4f); lineTo(9.2f, 6.6f)
        moveTo(19.8f, 8.6f); lineTo(18.5f, 5.6f); lineTo(17.2f, 8.0f); lineTo(15.8f, 4.4f); lineTo(14.8f, 6.6f)
        moveTo(9.2f, 14.1f); lineTo(11.1f, 16.0f); lineTo(15.0f, 11.9f)
    });

    private val path: Path = Path().apply(buildPath)

    fun draw(
        canvas: Canvas,
        paint: Paint,
        centerX: Float,
        centerY: Float,
        sizePx: Float,
        strokeWidthPx: Float
    ) {
        if (sizePx <= 0f) return
        val scale = sizePx / 24f
        canvas.save()
        canvas.translate(centerX - sizePx * 0.5f, centerY - sizePx * 0.5f)
        canvas.scale(scale, scale)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = strokeWidthPx / scale
        canvas.drawPath(path, paint)
        canvas.restore()
    }
}

internal class RingIconView(
    context: Context,
    private val icon: RingVectorIcon,
    private val iconSizePx: Float
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var iconColor: Int = 0xfff2f7f5.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    override fun onDraw(canvas: Canvas) {
        paint.color = iconColor
        icon.draw(
            canvas = canvas,
            paint = paint,
            centerX = width * 0.5f,
            centerY = height * 0.5f,
            sizePx = iconSizePx,
            strokeWidthPx = 1.75f * density
        )
    }
}

private class RingSlide(
    c: Context,
    private val label: String,
    private val activate: () -> Unit,
    var colors: AppTheme
) : View(c) {
    private class WaveRing {
        var active = false
        var originX = 0f
        var originY = 0f
        var delaySec = 0f
        var elapsedSec = 0f
        var durationSec = 0.68f
        var startRadius = 0f
        var endRadius = 0f
        var peakAlpha = 0.5f
    }

    private class TrailParticle {
        var active = false
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var radius = 0f
        var elapsedSec = 0f
        var lifeSec = 0.48f
        var peakAlpha = 0.7f
    }

    private val density = resources.displayMetrics.density
    val overflowPadX = (24 * density).roundToInt()
    val overflowPadY = (36 * density).roundToInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonPath = Path()
    private val coreRibbonPath = Path()
    private val handleRadius = 28 * density

    private var fraction = 0f
    private var maxDragFraction = 0f
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var offset = 0f
    private var rebound: ValueAnimator? = null

    private var lastFrameMs = 0L
    private var bloomIntensity = 0f
    private var pressScale = 0f
    private var holdElapsedSec = 0f
    private var nextHoldRingSec = 0.95f

    private var trailTailX = 0f
    private var trailAlpha = 0f
    private var lastSpawnX = 0f
    private var particleSeed = 17

    private var hintPulseActive = false
    private var hintPulseElapsedSec = 0f
    private val hintPulseDurationSec = 0.58f

    private val waveRings = Array(8) { WaveRing() }
    private val particles = Array(32) { TrailParticle() }

    private val pillLeft get() = overflowPadX.toFloat()
    private val pillTop get() = overflowPadY.toFloat()
    private val pillRight get() = (width - overflowPadX).toFloat()
    private val pillBottom get() = (height - overflowPadY).toFloat()
    private val pillWidth get() = (pillRight - pillLeft).coerceAtLeast(0f)
    private val pillHeight get() = (pillBottom - pillTop).coerceAtLeast(0f)
    private val pillRadius get() = pillHeight * 0.5f
    private val pillCenterY get() = (pillTop + pillBottom) * 0.5f
    private val travel get() = (pillWidth - pillHeight).coerceAtLeast(0f)
    private val startCenterX get() = pillLeft + pillRadius
    private val center get() = startCenterX + travel * fraction

    init {
        isClickable = true
        isFocusable = true
    }

    private fun nextUnitFloat(): Float {
        particleSeed = (particleSeed * 1103515245 + 12345) and 0x7fffffff
        return (particleSeed % 1000) / 1000f
    }

    private fun withAlpha(color: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0x00ffffff)
    }

    private fun blendWithWhite(color: Int, whiteRatio: Float): Int {
        val t = whiteRatio.coerceIn(0f, 1f)
        val r = (((color shr 16) and 0xff) * (1f - t) + 255f * t).roundToInt().coerceIn(0, 255)
        val g = (((color shr 8) and 0xff) * (1f - t) + 255f * t).roundToInt().coerceIn(0, 255)
        val b = ((color and 0xff) * (1f - t) + 255f * t).roundToInt().coerceIn(0, 255)
        return (0xff shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun spawnWaveRing(
        originX: Float,
        originY: Float,
        delaySec: Float,
        durationSec: Float,
        maxExtraRadius: Float,
        peakAlpha: Float
    ) {
        val slot = waveRings.firstOrNull { !it.active } ?: waveRings.maxByOrNull { it.elapsedSec } ?: return
        slot.active = true
        slot.originX = originX
        slot.originY = originY
        slot.delaySec = delaySec
        slot.elapsedSec = 0f
        slot.durationSec = durationSec
        slot.startRadius = handleRadius * 0.92f
        slot.endRadius = handleRadius + maxExtraRadius
        slot.peakAlpha = peakAlpha
    }

    private fun spawnParticle(
        x: Float,
        y: Float,
        vx: Float,
        vy: Float,
        radius: Float,
        lifeSec: Float,
        peakAlpha: Float
    ) {
        val slot = particles.firstOrNull { !it.active } ?: particles.maxByOrNull { it.elapsedSec } ?: return
        slot.active = true
        slot.x = x
        slot.y = y
        slot.vx = vx
        slot.vy = vy
        slot.radius = radius
        slot.elapsedSec = 0f
        slot.lifeSec = lifeSec
        slot.peakAlpha = peakAlpha
    }

    private fun spawnDragParticles(handleX: Float, handleY: Float, speedFactor: Float) {
        val count = if (speedFactor > 0.6f) 2 else 1
        repeat(count) {
            val side = if (nextUnitFloat() < 0.5f) -1f else 1f
            val angleSpread = (0.35f + nextUnitFloat() * 0.65f) * side
            val spawnX = handleX - handleRadius * (0.35f + nextUnitFloat() * 0.45f)
            val spawnY = handleY + angleSpread * handleRadius * 0.85f
            val vx = -(18f + nextUnitFloat() * 34f + speedFactor * 26f) * density
            val vy = side * (16f + nextUnitFloat() * 34f) * density
            val radius = (1.6f + nextUnitFloat() * 2.1f) * density
            val life = 0.36f + nextUnitFloat() * 0.26f
            val alpha = 0.55f + nextUnitFloat() * 0.30f
            spawnParticle(spawnX, spawnY, vx, vy, radius, life, alpha)
        }
    }

    private fun triggerPressWaves() {
        val cx = center
        val cy = pillCenterY
        spawnWaveRing(cx, cy, delaySec = 0f, durationSec = 0.64f, maxExtraRadius = 32f * density, peakAlpha = 0.52f)
        spawnWaveRing(cx, cy, delaySec = 0.095f, durationSec = 0.70f, maxExtraRadius = 35f * density, peakAlpha = 0.36f)
        spawnWaveRing(cx, cy, delaySec = 0.195f, durationSec = 0.74f, maxExtraRadius = 36f * density, peakAlpha = 0.24f)
    }

    private fun triggerTapHintPulse() {
        hintPulseActive = true
        hintPulseElapsedSec = 0f
        val startX = startCenterX + handleRadius * 0.6f
        val cy = pillCenterY
        repeat(5) { idx ->
            val side = if (idx % 2 == 0) -1f else 1f
            spawnParticle(
                x = startX + idx * 8f * density,
                y = cy + side * (4f + nextUnitFloat() * 14f) * density,
                vx = (75f + nextUnitFloat() * 65f) * density,
                vy = side * (10f + nextUnitFloat() * 20f) * density,
                radius = (1.5f + nextUnitFloat() * 1.6f) * density,
                lifeSec = 0.42f + nextUnitFloat() * 0.18f,
                peakAlpha = 0.58f
            )
        }
    }

    private fun stepAnimations(animate: Boolean): Boolean {
        if (!animate) {
            bloomIntensity = 0f
            pressScale = 0f
            trailAlpha = 0f
            hintPulseActive = false
            waveRings.forEach { it.active = false }
            particles.forEach { it.active = false }
            lastFrameMs = 0L
            return false
        }

        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs == 0L) 0.016f else ((now - lastFrameMs) / 1000f).coerceIn(0.001f, 0.05f)
        lastFrameMs = now

        val pressed = pointer != MotionEvent.INVALID_POINTER_ID
        val targetBloom = if (pressed) 1f else 0f
        val bloomRate = if (pressed) 9.5f else 3.6f
        bloomIntensity += (targetBloom - bloomIntensity) * (1f - kotlin.math.exp(-bloomRate * dt))
        if (!pressed && bloomIntensity < 0.004f) bloomIntensity = 0f

        val targetScale = if (pressed) 1f else 0f
        val scaleRate = if (pressed) 14f else 10f
        pressScale += (targetScale - pressScale) * (1f - kotlin.math.exp(-scaleRate * dt))
        if (!pressed && pressScale < 0.004f) pressScale = 0f

        if (pressed) {
            holdElapsedSec += dt
            if (holdElapsedSec >= nextHoldRingSec) {
                nextHoldRingSec += 0.95f
                spawnWaveRing(
                    originX = center,
                    originY = pillCenterY,
                    delaySec = 0f,
                    durationSec = 0.72f,
                    maxExtraRadius = 30f * density,
                    peakAlpha = 0.28f
                )
            }
        } else {
            holdElapsedSec = 0f
            nextHoldRingSec = 0.95f
        }

        val currentX = center
        if (trailTailX == 0f || trailTailX < pillLeft) {
            trailTailX = currentX
        }
        val draggingRight = pressed && currentX > startCenterX + 2f * density
        if (draggingRight) {
            val lagRate = 6.8f
            trailTailX += (currentX - trailTailX) * (1f - kotlin.math.exp(-lagRate * dt))
            val targetTrailAlpha = ((currentX - trailTailX) / (20f * density)).coerceIn(0.25f, 1f)
            trailAlpha += (targetTrailAlpha - trailAlpha) * (1f - kotlin.math.exp(-10f * dt))
        } else {
            val catchUpRate = 8.5f
            trailTailX += (currentX - trailTailX) * (1f - kotlin.math.exp(-catchUpRate * dt))
            trailAlpha += (0f - trailAlpha) * (1f - kotlin.math.exp(-5.2f * dt))
            if (trailAlpha < 0.004f) {
                trailAlpha = 0f
                trailTailX = currentX
            }
        }

        var anyRingActive = false
        for (ring in waveRings) {
            if (!ring.active) continue
            if (ring.delaySec > 0f) {
                ring.delaySec = (ring.delaySec - dt).coerceAtLeast(0f)
                anyRingActive = true
                continue
            }
            ring.elapsedSec += dt
            if (ring.elapsedSec >= ring.durationSec) {
                ring.active = false
            } else {
                anyRingActive = true
            }
        }

        var anyParticleActive = false
        for (p in particles) {
            if (!p.active) continue
            p.elapsedSec += dt
            if (p.elapsedSec >= p.lifeSec) {
                p.active = false
            } else {
                val drag = kotlin.math.exp(-2.1f * dt)
                p.vx *= drag
                p.vy *= drag
                p.x += p.vx * dt
                p.y += p.vy * dt
                anyParticleActive = true
            }
        }

        if (hintPulseActive) {
            hintPulseElapsedSec += dt
            if (hintPulseElapsedSec >= hintPulseDurationSec) {
                hintPulseActive = false
                hintPulseElapsedSec = 0f
            }
        }

        val keepRunning = pressed ||
            bloomIntensity > 0.004f ||
            pressScale > 0.004f ||
            trailAlpha > 0.004f ||
            anyRingActive ||
            anyParticleActive ||
            hintPulseActive ||
            (rebound?.isRunning == true)

        if (!keepRunning) {
            lastFrameMs = 0L
        }
        return keepRunning
    }

    override fun onDraw(canvas: Canvas) {
        if (pillWidth <= 0f || pillHeight <= 0f) return
        val animate = ValueAnimator.areAnimatorsEnabled()
        val keepAnimating = stepAnimations(animate)

        val cy = pillCenterY
        val pRadius = pillRadius
        val margin = density
        val x = center
        val accent = colors.accent
        val brightAccent = blendWithWhite(accent, 0.45f)

        val breath = if (pointer != MotionEvent.INVALID_POINTER_ID && animate) {
            0.88f + 0.12f * sin(holdElapsedSec * 2f * PI.toFloat() * 0.9f)
        } else 1f
        val effectiveBloom = (bloomIntensity * breath).coerceIn(0f, 1f)

        // 1. 圆角滑槽底色与边框
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = colors.card
        canvas.drawRoundRect(
            pillLeft + margin,
            pillTop + margin,
            pillRight - margin,
            pillBottom - margin,
            pRadius,
            pRadius,
            paint
        )
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = colors.border
        canvas.drawRoundRect(
            pillLeft + margin,
            pillTop + margin,
            pillRight - margin,
            pillBottom - margin,
            pRadius,
            pRadius,
            paint
        )
        if (animate && (effectiveBloom > 0.01f || hintPulseActive)) {
            val hintBoost = if (hintPulseActive) {
                val t = (hintPulseElapsedSec / hintPulseDurationSec).coerceIn(0f, 1f)
                sin(t * PI.toFloat()) * 0.28f
            } else 0f
            paint.color = withAlpha(accent, (effectiveBloom * 0.26f + hintBoost).coerceAtMost(0.45f))
            canvas.drawRoundRect(
                pillLeft + margin,
                pillTop + margin,
                pillRight - margin,
                pillBottom - margin,
                pRadius,
                pRadius,
                paint
            )
        }
        paint.style = Paint.Style.FILL

        // 2. 滑槽提示文案 + 右侧系统专属折角图标（ChevronRight）
        paint.color = colors.muted
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 14 * resources.displayMetrics.scaledDensity
        val labelStart = startCenterX + handleRadius + 8 * density
        val labelEnd = pillRight - 36 * density
        val measured = paint.measureText(label)
        if (measured > 0f) {
            paint.textSize *= ((labelEnd - labelStart).coerceAtLeast(0f) / measured).coerceAtMost(1f)
        }
        val textAlphaFactor = if (animate) (1f - fraction * 2f).coerceIn(0f, 1f)
            else if (fraction == 0f) 1f else 0f
        paint.alpha = (255 * textAlphaFactor).roundToInt()
        val baseline = cy - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(label, (labelStart + labelEnd) * 0.5f, baseline, paint)

        val chevronX = pillRight - 22 * density
        var chevronHighlight = 0f
        if (animate && hintPulseActive) {
            val t = (hintPulseElapsedSec / hintPulseDurationSec).coerceIn(0f, 1f)
            val dist = abs(t - 0.82f)
            chevronHighlight = (1f - dist / 0.26f).coerceIn(0f, 1f)
        }
        paint.color = if (chevronHighlight > 0.05f) {
            withAlpha(accent, (0.45f + 0.55f * chevronHighlight) * textAlphaFactor.coerceAtLeast(0.35f))
        } else {
            withAlpha(colors.muted, (0.78f * textAlphaFactor).coerceAtLeast(0f))
        }
        RingVectorIcon.CHEVRON_RIGHT.draw(
            canvas = canvas,
            paint = paint,
            centerX = chevronX,
            centerY = cy,
            sizePx = 20f * density,
            strokeWidthPx = 1.65f * density
        )
        paint.style = Paint.Style.FILL

        // 3. 轻点松手后的右滑微光提示波（允许柔和溢出圆角框）
        if (animate && hintPulseActive) {
            val rawT = (hintPulseElapsedSec / hintPulseDurationSec).coerceIn(0f, 1f)
            val easedT = 1f - (1f - rawT) * (1f - rawT) * (1f - rawT)
            val envelope = sin(rawT * PI.toFloat()).coerceIn(0f, 1f)
            val headX = startCenterX + handleRadius * 0.35f + (pillRight - 18f * density - startCenterX) * easedT
            val tailX = (headX - 88f * density * (0.45f + 0.55f * envelope)).coerceAtLeast(startCenterX)
            if (headX - tailX > 2f * density) {
                paint.shader = LinearGradient(
                    tailX, cy, headX, cy,
                    intArrayOf(
                        withAlpha(accent, 0f),
                        withAlpha(accent, 0.24f * envelope),
                        withAlpha(brightAccent, 0.34f * envelope),
                        withAlpha(accent, 0f)
                    ),
                    floatArrayOf(0f, 0.55f, 0.88f, 1f),
                    Shader.TileMode.CLAMP
                )
                val bandHalfH = pRadius + 10f * density * envelope
                canvas.drawRoundRect(
                    tailX, cy - bandHalfH, headX + 12f * density, cy + bandHalfH,
                    bandHalfH, bandHalfH, paint
                )
                paint.shader = null
            }
        }

        // 4. 向右拖动时的柔光能量流带拖尾（突破圆角框上下边缘）
        if (animate && trailAlpha > 0.005f) {
            val tail = trailTailX.coerceAtMost(x)
            val span = x - tail
            if (span > 2f * density) {
                val outerHalfH = handleRadius * 1.18f
                ribbonPath.reset()
                ribbonPath.moveTo(tail, cy)
                ribbonPath.quadTo((tail + x) * 0.5f, cy - outerHalfH * 0.88f, x, cy - outerHalfH)
                ribbonPath.lineTo(x, cy + outerHalfH)
                ribbonPath.quadTo((tail + x) * 0.5f, cy + outerHalfH * 0.88f, tail, cy)
                ribbonPath.close()

                paint.shader = LinearGradient(
                    tail, cy, x, cy,
                    intArrayOf(
                        withAlpha(accent, 0f),
                        withAlpha(accent, 0.16f * trailAlpha),
                        withAlpha(accent, 0.32f * trailAlpha)
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawPath(ribbonPath, paint)

                val coreHalfH = handleRadius * 0.46f
                coreRibbonPath.reset()
                coreRibbonPath.moveTo(tail + span * 0.15f, cy)
                coreRibbonPath.quadTo((tail + x) * 0.58f, cy - coreHalfH * 0.85f, x, cy - coreHalfH)
                coreRibbonPath.lineTo(x, cy + coreHalfH)
                coreRibbonPath.quadTo((tail + x) * 0.58f, cy + coreHalfH * 0.85f, tail + span * 0.15f, cy)
                coreRibbonPath.close()

                paint.shader = LinearGradient(
                    tail + span * 0.15f, cy, x, cy,
                    intArrayOf(
                        withAlpha(accent, 0f),
                        withAlpha(accent, 0.34f * trailAlpha),
                        withAlpha(brightAccent, 0.56f * trailAlpha)
                    ),
                    floatArrayOf(0f, 0.6f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawPath(coreRibbonPath, paint)
                paint.shader = null
            }
        }

        // 5. 飘散微光粒子（可飘出圆角框外）
        if (animate) {
            paint.shader = null
            paint.style = Paint.Style.FILL
            for (p in particles) {
                if (!p.active) continue
                val t = (p.elapsedSec / p.lifeSec).coerceIn(0f, 1f)
                val fadeIn = (t / 0.16f).coerceIn(0f, 1f)
                val fadeOut = (1f - t) * (1f - t)
                val alpha = p.peakAlpha * fadeIn * fadeOut
                if (alpha <= 0.01f) continue
                val r = p.radius * (1f - 0.35f * t)
                paint.color = withAlpha(accent, alpha * 0.32f)
                canvas.drawCircle(p.x, p.y, r * 2.3f, paint)
                paint.color = withAlpha(brightAccent, alpha)
                canvas.drawCircle(p.x, p.y, r, paint)
            }
        }

        // 6. 中心径向柔光晕开（突破圆角框上下/左边界）
        if (animate && effectiveBloom > 0.005f) {
            val bloomRadius = handleRadius + (14f + 22f * effectiveBloom) * density
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                x, cy, bloomRadius,
                intArrayOf(
                    withAlpha(accent, 0.38f * effectiveBloom),
                    withAlpha(accent, 0.22f * effectiveBloom),
                    withAlpha(accent, 0.08f * effectiveBloom),
                    withAlpha(accent, 0f)
                ),
                floatArrayOf(0f, 0.44f, 0.74f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, cy, bloomRadius, paint)
            paint.shader = null
        }

        // 7. 同心声波扩散环（2~3 道柔光环向外扩散淡出，突破圆角框）
        if (animate) {
            paint.shader = null
            paint.style = Paint.Style.STROKE
            for (ring in waveRings) {
                if (!ring.active || ring.delaySec > 0f) continue
                val t = (ring.elapsedSec / ring.durationSec).coerceIn(0f, 1f)
                val eased = 1f - (1f - t) * (1f - t) * (1f - t)
                val r = ring.startRadius + (ring.endRadius - ring.startRadius) * eased
                val fadeIn = (t / 0.14f).coerceIn(0f, 1f)
                val fadeOut = (1f - t) * (1f - t)
                val alpha = ring.peakAlpha * fadeIn * fadeOut
                if (alpha <= 0.008f) continue

                val coreWidth = (2.3f - 1.4f * eased) * density
                paint.color = withAlpha(accent, alpha * 0.32f)
                paint.strokeWidth = coreWidth * 3.0f
                canvas.drawCircle(ring.originX, ring.originY, r, paint)

                paint.color = withAlpha(brightAccent, alpha)
                paint.strokeWidth = coreWidth
                canvas.drawCircle(ring.originX, ring.originY, r, paint)
            }
            paint.style = Paint.Style.FILL
        }

        // 8. 绿色圆形滑块 + 系统专属前进箭头（SingAlarmIcons.ArrowForward）
        val drawRadius = handleRadius * (1f + 0.045f * pressScale)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(accent, 0.05f + 0.08f * effectiveBloom)
        canvas.drawCircle(x, cy, drawRadius + 4 * density, paint)
        paint.color = withAlpha(accent, 0.09f + 0.11f * effectiveBloom)
        canvas.drawCircle(x, cy, drawRadius + 2 * density, paint)

        paint.color = colors.gradientStart
        canvas.drawCircle(x, cy, drawRadius, paint)

        paint.color = if (effectiveBloom > 0.05f) blendWithWhite(accent, 0.18f * effectiveBloom) else accent
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        canvas.drawCircle(x, cy, drawRadius - density, paint)

        RingVectorIcon.ARROW_FORWARD.draw(
            canvas = canvas,
            paint = paint,
            centerX = x,
            centerY = cy,
            sizePx = 26f * density * (1f + 0.04f * pressScale),
            strokeWidthPx = 1.9f * density
        )
        paint.style = Paint.Style.FILL

        if (keepAnimating) {
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dx = e.x - center
                val dy = e.y - pillCenterY
                val hitRadius = handleRadius + 4 * density
                if (travel == 0f || dx * dx + dy * dy > hitRadius * hitRadius) return false
                rebound?.cancel()
                rebound = null
                pointer = e.getPointerId(0)
                offset = dx
                maxDragFraction = fraction
                trailTailX = center
                lastSpawnX = center
                holdElapsedSec = 0f
                nextHoldRingSec = 0.95f
                parent.requestDisallowInterceptTouchEvent(true)
                if (ValueAnimator.areAnimatorsEnabled()) {
                    triggerPressWaves()
                }
                postInvalidateOnAnimation()
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (pointer == MotionEvent.INVALID_POINTER_ID) return true
                val index = e.findPointerIndex(pointer)
                if (index < 0 || travel == 0f) {
                    resetDrag(true)
                    return true
                }
                val prevX = center
                fraction = ((e.getX(index) - offset - startCenterX) / travel).coerceIn(0f, 1f)
                if (fraction > maxDragFraction) maxDragFraction = fraction
                val currX = center

                if (ValueAnimator.areAnimatorsEnabled() && currX - lastSpawnX >= 7f * density) {
                    val speedFactor = ((currX - prevX) / (18f * density)).coerceIn(0f, 1f)
                    spawnDragParticles(currX, pillCenterY, speedFactor)
                    lastSpawnX = currX
                }

                invalidate()
                if (fraction == 1f) {
                    performClick()
                } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                    val wasTap = maxDragFraction < 0.08f
                    resetDrag(true)
                    if (wasTap && ValueAnimator.areAnimatorsEnabled()) {
                        triggerTapHintPulse()
                        postInvalidateOnAnimation()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> resetDrag(true)
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointer) resetDrag(true)
        }
        return true
    }

    override fun performClick(): Boolean {
        if (!isShown || !isEnabled) return false
        val hapticCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        performHapticFeedback(hapticCode)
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
                duration = 200
                interpolator = SmoothPressOutInterpolator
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
        bloomIntensity = 0f
        pressScale = 0f
        trailAlpha = 0f
        hintPulseActive = false
        lastFrameMs = 0L
        waveRings.forEach { it.active = false }
        particles.forEach { it.active = false }
        super.onDetachedFromWindow()
    }
}
