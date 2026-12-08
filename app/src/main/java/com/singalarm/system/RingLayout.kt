package com.singalarm.system

import com.singalarm.ui.AppTheme
import android.animation.ValueAnimator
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

    private val voiceGroup = column()
    private val progressGroup = column()
    private val gesture = column()
    private val footer = column()
    private var recordTrial = false
    private val singingMode = alarm.singing

    val song = text("", 14f, AppTheme::muted)
    val clock = text("", 76f)
    val status = text("", 14f, AppTheme::muted)
    val total = text("", 12f, AppTheme::muted)
    val music = Signal(context, !alarm.singing, false)
    val voice = Signal(context, false, true)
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
            setImageResource(R.drawable.ic_heartbeat)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        if (preview) {
            val toolbar = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(20), 0)
                addView(heartbeat, dp(24), dp(24))
                addView(text("‹", 32f).apply {
                    contentDescription = "返回"
                    isFocusable = true
                    setOnClickListener { back() }
                }, dp(44), dp(48))
                addView(text(if (alarm.singing) "跟唱闹钟" else "普通闹钟", 21f).apply {
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(12), 0, 0, 0)
                })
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
            addView(heartbeat, LayoutParams(dp(24), dp(24)).apply {
                marginStart = dp(16)
                topMargin = dp(8)
            })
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

        val title = text(alarm.label.ifBlank { "闹钟" }, 22f).apply { typeface = Typeface.DEFAULT_BOLD }
        body.addView(title, -1, -2)
        body.addView(song, -1, -2)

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
                setOnClickListener { snooze() }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14)
            })
        }

        body.addView(Space(context), LayoutParams(1, 0, 0.65f))

        val waves = column()
        val ringtoneLabel = text("铃声", 13f, AppTheme::muted).apply { gravity = Gravity.START }
        waves.addView(ringtoneLabel, -1, -2)

        waves.addView(music, LayoutParams(-1, dp(86)))

        voiceGroup.addView(text("我的声音", 13f, AppTheme::muted).apply { gravity = Gravity.START }, -1, -2)
        voiceGroup.addView(voice, LayoutParams(-1, dp(78)))
        voiceGroup.visibility = GONE
        waves.addView(voiceGroup, -1, -2)

        progress.max = (alarm.targetSeconds * 1000).coerceAtLeast(1)

        progressGroup.addView(progress, -1, dp(10))
        progressGroup.addView(total, -1, -2)
        progressGroup.visibility = GONE
        waves.addView(progressGroup, -1, -2)

        body.addView(waves, -1, -2)
        body.addView(Space(context), LayoutParams(1, 0, 0.55f))
        body.addView(status, -1, -2)

        val hint = if (alarm.singing) "滑动开始跟唱" else "滑动关闭闹钟"
        gesture.setPadding(0, dp(14), 0, 0)
        gesture.addView(slide.apply { contentDescription = hint }, -1, dp(72))
        gesture.addView(text("按住圆环，向右滑动", 13f, AppTheme::muted).apply {
            setPadding(0, dp(14), 0, dp(14))
        }, -1, -2)
        body.addView(gesture, -1, -2)

        if (alarm.singing) footer.addView(text("强制关闭", 14f, AppTheme::muted).apply {
            isFocusable = true
            setOnClickListener { challenge() }
        }, -1, dp(44))
        body.addView(footer, -1, -2)

        applyColors(colors)
        showCapture(false)
    }

    fun applyColors(theme: AppTheme) {
        colors = theme
        surface.colors = lockGradient(singingMode)
        labels.forEach { (label, tint) -> label.setTextColor(tint(theme)) }
        heartbeat.setColorFilter(theme.accent)
        progress.progressTintList = ColorStateList.valueOf(theme.accent)
        progress.progressBackgroundTintList = ColorStateList.valueOf(theme.border)

        snoozeBackground?.apply {
            setColor(theme.card)
            setStroke(dp(1).coerceAtLeast(1), theme.border)
        }

        slide.colors = theme
        slide.invalidate()
    }

    fun showCapture(active: Boolean) {
        if (singingMode) voiceGroup.visibility = if (active) VISIBLE else GONE
        progressGroup.visibility = if (active) VISIBLE else GONE
        gesture.visibility = if (active) GONE else VISIBLE
    }

    fun showFinished(message: String, back: () -> Unit) {
        snoozeView?.visibility = GONE
        gesture.visibility = GONE
        progressGroup.visibility = GONE
        music.advance(-1)
        voice.advance(-1)
        status.text = message
        labels[status] = AppTheme::accent
        status.setTextColor(colors.accent)
        footer.removeAllViews()
        footer.addView(text("返回预览", 14f, AppTheme::muted).apply {
            isFocusable = true
            setOnClickListener { back() }
        }, -1, dp(44))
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
