package com.singalarm.system

import android.content.Context
import android.graphics.*
import android.view.View
import com.singalarm.audio.MelodyTemplate

/**
 * Low-power dynamic wave & melody comparison View for RingActivity (APP-030).
 * Uses batched Paths and layered strokes/circles without BlurMaskFilter/ShadowLayer.
 */
internal class RingWaveView(context: Context, private val mode: Mode) : View(context) {
    enum class Mode { NORMAL, SINGING }

    val engine = RingWaveEngine()

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var running = false
    private var captureActive = false
    private var lastFrameNs = 0L

    private var barGrad: LinearGradient? = null
    private var normalLineGrad: LinearGradient? = null

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2.05f)
        pathEffect = DashPathEffect(floatArrayOf(dp(2.3f), dp(2.5f)), 0f)
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = Color.argb(30, 255, 255, 255)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val path = Path()

    private val barLayerFrom = floatArrayOf(0f, 0.46f, 0.78f)
    private val barLayerTo = floatArrayOf(0.46f, 0.78f, 1f)
    private val barLayerAlpha = floatArrayOf(0.86f, 0.50f, 0.22f)

    fun start() {
        if (running) return
        running = true
        lastFrameNs = System.nanoTime()
        postInvalidateOnAnimation()
    }

    fun stop() {
        running = false
    }

    fun setCaptureActive(active: Boolean) {
        captureActive = active
        invalidate()
    }

    fun updateMusic(positionMs: Long?, template: MelodyTemplate?, playing: Boolean) {
        engine.feedMusic(positionMs, template, playing)
    }

    fun updateVoice(block: ShortArray, sampleRate: Int, matched: Boolean? = null) {
        engine.feedVoice(block, sampleRate, matched)
    }

    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0) return
        val wf = w.toFloat()
        barGrad = if (mode == Mode.NORMAL) {
            LinearGradient(
                0f, 0f, wf, 0f,
                intArrayOf(0xFF50E8BE.toInt(), 0xFF92A2FF.toInt(), 0xFF50E8BE.toInt()),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            LinearGradient(
                0f, 0f, wf, 0f,
                intArrayOf(0xFF886BFF.toInt(), 0xFFAB8EFF.toInt(), 0xFFCBB5FF.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        normalLineGrad = LinearGradient(
            0f, 0f, wf, 0f,
            intArrayOf(0xFF72F2CE.toInt(), 0xFFB6A0FF.toInt(), 0xFF64F7CE.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (running) {
            val now = System.nanoTime()
            val dt = if (lastFrameNs == 0L) 1f / 60f else ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
            lastFrameNs = now
            engine.step(dt)
        }

        val cy = h * 0.5f
        val maxBarH = h * 0.47f
        val lineRange = maxBarH * 0.5f // Strictly within ±1/2 of max wave height

        // 1) 3-layer dotted background bars
        val dim = if (mode == Mode.NORMAL) 1f else 0.92f
        barPaint.shader = barGrad
        val bars = RingWaveEngine.BARS
        for (layer in 0..2) {
            val a = barLayerFrom[layer]
            val b = barLayerTo[layer]
            barPaint.alpha = (255f * barLayerAlpha[layer] * dim).toInt().coerceIn(0, 255)
            path.rewind()
            for (i in 0 until bars) {
                val x = (i + 0.5f) / bars * w
                val bh = engine.barHeights[i].coerceIn(0.04f, 1f) * maxBarH
                path.moveTo(x, cy - bh * a)
                path.lineTo(x, cy - bh * b)
                path.moveTo(x, cy + bh * a)
                path.lineTo(x, cy + bh * b)
            }
            canvas.drawPath(path, barPaint)
        }
        canvas.drawLine(0f, cy, w, cy, axisPaint)

        // 2) Original melody glowing line (solid all the way to left edge x = 0)
        val origHead = if (mode == Mode.NORMAL) w * 0.52f else w * 0.58f
        val singHead = w * 0.22f
        val stepX = (w * 0.36f) / RingWaveEngine.LEAD_STEPS.toFloat()
        drawOrigLine(canvas, cy, origHead, stepX, lineRange)

        // 3) Singing glowing cyan-green line (only in SINGING mode when capture is active)
        if (mode == Mode.SINGING && captureActive) {
            drawUserLine(canvas, cy, singHead, stepX, lineRange)
        }

        if (running) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawOrigLine(canvas: Canvas, cy: Float, headX: Float, stepX: Float, range: Float) {
        val len = engine.origTrailSize
        if (len < 2) return

        path.rewind()
        var started = false
        for (i in 0 until len) {
            val x = headX - (len - 1 - i) * stepX
            if (x < -stepX) continue
            val y = cy - engine.origTrailAt(i).coerceIn(-1f, 1f) * range
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }

        // Outer soft glow
        linePaint.shader = null
        linePaint.color = if (mode == Mode.NORMAL) 0xFF58E2BE.toInt() else 0xFF8E6BFF.toInt()
        linePaint.alpha = 56
        linePaint.strokeWidth = dp(6.5f)
        canvas.drawPath(path, linePaint)

        // Main luminous line
        if (mode == Mode.NORMAL) {
            linePaint.shader = normalLineGrad
            linePaint.color = Color.WHITE
        } else {
            linePaint.shader = null
            linePaint.color = 0xFFB496FF.toInt()
        }
        linePaint.alpha = 242
        linePaint.strokeWidth = dp(2.4f)
        canvas.drawPath(path, linePaint)

        // Bright thin core
        linePaint.shader = null
        linePaint.color = if (mode == Mode.NORMAL) 0xFFEBFFF9.toInt() else 0xFFF2EBFF.toInt()
        linePaint.alpha = 184
        linePaint.strokeWidth = dp(0.95f)
        canvas.drawPath(path, linePaint)

        // Glowing head dot
        val headY = cy - engine.origTrailAt(len - 1).coerceIn(-1f, 1f) * range
        val r = dp(4.2f + 0.8f * engine.amp)
        val dotColor = if (mode == Mode.NORMAL) 0xFF58F0C6.toInt() else 0xFF9D7EFF.toInt()
        val coreColor = if (mode == Mode.NORMAL) 0xFFEBFFF9.toInt() else 0xFFF8F4FF.toInt()
        drawGlowDot(canvas, headX, headY, r, dotColor, coreColor, 1f)
    }

    private fun drawUserLine(canvas: Canvas, cy: Float, singHead: Float, stepX: Float, range: Float) {
        val len = engine.userTrailSize
        if (len > 1) {
            val fadeZone = singHead * 0.36f
            linePaint.shader = null
            for (i in 1 until len) {
                val vol = engine.userTrailVolAt(i)
                if (vol < 0.08f) continue
                val x1 = singHead - (len - 1 - i) * stepX
                val x0 = x1 - stepX
                if (x1 < 0f) continue

                val y0 = cy - engine.userTrailPitchAt(i - 1).coerceIn(-1f, 1f) * range
                val y1 = cy - engine.userTrailPitchAt(i).coerceIn(-1f, 1f) * range
                val m = engine.userTrailMatchAt(i)
                val edgeFade = if (x1 < fadeZone) (x1 / fadeZone).coerceIn(0f, 1f) else 1f
                val volA = 0.42f + 0.58f * vol
                val mainCol = if (m > 0.55f) 0xFF52FFCA.toInt() else 0xFF32C49C.toInt()

                linePaint.color = mainCol
                linePaint.alpha = (255f * edgeFade * (0.14f + 0.16f * m) * volA).toInt().coerceIn(0, 255)
                linePaint.strokeWidth = dp(6.5f)
                canvas.drawLine(x0, y0, x1, y1, linePaint)

                linePaint.alpha = (255f * edgeFade * (0.66f + 0.34f * m) * volA).toInt().coerceIn(0, 255)
                linePaint.strokeWidth = dp(2.5f + 0.6f * m)
                canvas.drawLine(x0, y0, x1, y1, linePaint)

                if (m > 0.45f) {
                    linePaint.color = 0xFFE0FFF6.toInt()
                    linePaint.alpha = (255f * edgeFade * (m - 0.45f) * 1.15f * volA).toInt().coerceIn(0, 255)
                    linePaint.strokeWidth = dp(1.0f)
                    canvas.drawLine(x0, y0, x1, y1, linePaint)
                }
            }
        }

        val headY = cy - (engine.pitchNow + engine.userDev).coerceIn(-1f, 1f) * range
        val alpha = 0.3f + 0.7f * engine.userVol
        val mainCol = if (engine.userMatch > 0.55f) 0xFF52FFCA.toInt() else 0xFF32C49C.toInt()
        val r = dp((4.2f + 1.1f * engine.userVol) * (0.9f + 0.15f * engine.userMatch))
        drawGlowDot(canvas, singHead, headY, r, mainCol, 0xFFF0FFFB.toInt(), alpha)
    }

    private fun drawGlowDot(canvas: Canvas, x: Float, y: Float, r: Float, color: Int, core: Int, alpha: Float) {
        dotPaint.color = color
        dotPaint.alpha = (255f * 0.22f * alpha).toInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, r * 2.5f, dotPaint)
        dotPaint.alpha = (255f * 0.48f * alpha).toInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, r * 1.45f, dotPaint)
        dotPaint.alpha = (255f * alpha).toInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, r, dotPaint)
        dotPaint.color = core
        dotPaint.alpha = (255f * 0.95f * alpha).toInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, r * 0.48f, dotPaint)
    }
}
