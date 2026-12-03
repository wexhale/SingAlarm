package com.singalarm.ui.brand

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.font.*
import com.singalarm.R
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object BrandTiming {
    const val drawStart = 0
    private const val drawEnd = 1500
    private const val scanEnd = drawEnd + 500
    private const val titleStart = scanEnd + 260
    private const val titleEnd = titleStart + 320
    private const val holdEnd = titleEnd + 800
    const val duration = holdEnd + 100

    private fun phase(time: Float, from: Int, to: Int) =
        ((time - from) / (to - from)).coerceIn(0f, 1f)

    private fun decelerate(p: Float) = p + .8f * p * (1f - p)
    fun clockFade(time: Float) = phase(time, 0, 250)
    fun pulse(time: Float) = uniform(time) * (1f - phase(time, scanEnd + 40, scanEnd + 160))
    fun uniform(time: Float) = phase(time, scanEnd, scanEnd + 40)
    fun reveal(time: Float): Float {
        val p = phase(time, drawStart, drawEnd)
        return p + .25f * p * (1f - p)
    }
    fun tip(time: Float) = 1f - phase(time, drawEnd - 36, drawEnd)
    fun scan(time: Float) = decelerate(phase(time, drawEnd, scanEnd))
    fun title(time: Float) = LinearOutSlowInEasing.transform(phase(time, titleStart, titleEnd))
    fun entrance(time: Float) = phase(time, holdEnd, duration)

    fun brightness(time: Float): Float {
        fun smooth(p: Float) = p * p * (3f - 2f * p)
        return .34f + .66f * smooth(phase(time, scanEnd, scanEnd + 40)) -
            .17f * smooth(phase(time, scanEnd + 40, scanEnd + 160))
    }
}

@Composable
internal fun BrandLaunch(active: Boolean, splashGone: Boolean, finish: () -> Unit, content: @Composable () -> Unit) {
    val clock = remember { Animatable(0f) }
    val onFinish by rememberUpdatedState(finish)
    LaunchedEffect(active, splashGone) {
        if (active && splashGone) {
            clock.animateTo(BrandTiming.duration.toFloat(), tween(BrandTiming.duration, easing = LinearEasing))
            onFinish()
        }
    }
    val homepage by remember(active) { derivedStateOf { !active || BrandTiming.entrance(clock.value) > 0f } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (active) {
            BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - BrandTiming.entrance(clock.value) }) {
                val originalStyle = LocalTextStyle.current.copy(fontSize = 28.sp)
                val originalHeight = rememberTextMeasurer().measure("SingAlarm", originalStyle).size.height
                val waveHeight = minOf(maxWidth, 420.dp) * .9f / 4
                val waveTop = (maxHeight - waveHeight - 12.dp - with(LocalDensity.current) { originalHeight.toDp() }) / 2
                val clockSize = minOf(minOf(maxWidth, 420.dp) * .58f, (waveTop - 8.dp).coerceAtLeast(0.dp))
                IntroClock(Modifier.align(Alignment.TopCenter).offset(y = waveTop - clockSize - 8.dp).size(clockSize)) { clock.value }
                val logoReveal = Modifier.graphicsLayer {
                        val progress = BrandTiming.title(clock.value)
                        alpha = progress
                        scaleX = .95f + .05f * progress
                        scaleY = scaleX
                    }
                Box(Modifier.align(Alignment.TopCenter).offset(y = waveTop)) { LaunchWave { clock.value } }
                Text("SingAlarm", style = originalStyle.copy(
                    fontSize = 32.sp, fontFamily = WordmarkFont, fontWeight = FontWeight.SemiBold,
                    brush = WordmarkBrush, lineHeight = 42.sp
                ), modifier = Modifier.align(Alignment.TopCenter).offset(y = waveTop + waveHeight + 18.dp).then(logoReveal))
            }
        }
        if (homepage) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (active) BrandTiming.entrance(clock.value) else 1f }) { content() }
        }
    }
}

private val BrandMint = Color(0xff32efd6)
private val WordmarkBrush = Brush.horizontalGradient(listOf(Color(0xfff5fffd), BrandMint))
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val WordmarkFont = FontFamily(Font(R.font.oxanium, weight = FontWeight.SemiBold,
    variationSettings = FontVariation.Settings(FontVariation.weight(600))))

@Composable
private fun IntroClock(modifier: Modifier, elapsed: () -> Float) {
    Canvas(modifier) {
        val time = elapsed()
        val fade = BrandTiming.clockFade(time)
        if (fade <= 0f) return@Canvas
        val seconds = (time / 1000f).coerceIn(0f, 2f)
        val pulse = BrandTiming.pulse(time)
        val light = fade * (.88f + .05f * kotlin.math.sin(seconds * 5f) + .10f * pulse)
        val radius = size.minDimension * .48f
        fun hand(angle: Float, length: Float, width: Float, color: Color, strength: Float = 1f) {
            rotate(angle, center) {
                val end = center - Offset(0f, radius * length)
                val alpha = light * strength
                drawLine(color, center, end, (width + 4f).dp.toPx(), StrokeCap.Round, alpha = alpha * .09f)
                drawLine(androidx.compose.ui.graphics.lerp(color, Color.White, .70f * pulse),
                    center, end, width.dp.toPx(), StrokeCap.Round, alpha = alpha)
            }
        }
        hand(247.5f + (seconds - 2f) / 120f, .52f, 3.5f, BrandMint)
        hand(90f + (seconds - 2f) / 10f, .76f, 2.4f, Color(0xff41ccff))
        for (i in 4 downTo 1) {
            val delayed = (time / 1000f - i * .075f).coerceIn(0f, 2f)
            hand(348f + delayed * 6f, .89f, 1f, BrandMint, (5 - i) * .055f)
        }
        hand(348f + seconds * 6f, .89f, 1.15f, Color(0xff86fffa))
        drawCircle(BrandMint, 5.dp.toPx(), center, alpha = light * .19f)
        drawCircle(Color(0xffd7fffa), 2.5.dp.toPx(), center, alpha = light)
    }
}

@Composable
private fun LaunchWave(elapsed: () -> Float) {
    // Three packets with progressively taller, irregular peaks in a 320 x 80 viewport.
    val path = remember {
        val wave = "M8,40 H26 L29,39 31,42 34,32 37,43 40,23 41,55 44,39 46,36 49,44 " +
            "52,38 55,42 58,30 61,41 64,38 67,49 70,39 74,40 78,29 80,53 84,37 88,41 91,33 94,40 H107 " +
            "L111,38 114,43 117,32 119,47 122,38 126,41 129,34 132,44 136,30 138,52 " +
            "142,21 144,48 148,10 150,67 154,24 157,51 161,15 164,55 168,31 172,46 176,35 180,41 " +
            "184,38 188,42 192,35 196,40 201,39 205,42 209,37 214,40 H221 " +
            "L225,38 228,43 232,26 234,53 239,32 241,48 246,28 249,46 254,20 256,56 " +
            "261,9 263,70 268,22 270,53 274,12 277,61 281,34 285,48 289,38 293,42 297,30 300,46 304,36 307,40 H312"
        PathParser().parsePathString(wave).toPath()
    }
    val measure = remember(path) { PathMeasure().apply { setPath(path, false) } }
    // All corners of this linear ECG have integer x coordinates.
    val distances = remember(path) {
        val points = path.asAndroidPath().approximate(.01f)
        var i = 0
        FloatArray(305) { column ->
            val x = 8f + column
            while (i + 6 < points.size && x > points[i + 4]) i += 3
            val fraction = (x - points[i + 1]) / (points[i + 4] - points[i + 1])
            measure.length * (points[i] + fraction * (points[i + 3] - points[i]))
        }
    }
    val tailSection = remember { Path() }
    val glow = remember {
        Brush.radialGradient(0f to Color.White, .15f to Color.White, .30f to BrandMint,
            .52f to BrandMint.copy(alpha = .34f), 1f to BrandMint.copy(alpha = 0f),
            center = Offset.Zero, radius = 6.5f)
    }
    val segment = remember { Path() }
    Canvas(Modifier.widthIn(max = 420.dp).fillMaxWidth(.9f).aspectRatio(4f)) {
        val time = elapsed()
        if (time < BrandTiming.drawStart) return@Canvas
        val progress = BrandTiming.reveal(time)
        val headX = 8f + 304f * progress
        fun distanceAt(x: Float): Float {
            val index = (x - 8f).coerceIn(0f, 304f)
            val left = index.toInt().coerceAtMost(303)
            return distances[left] + (index - left) * (distances[left + 1] - distances[left])
        }
        val distance = distanceAt(headX)
        val lit = if (progress == 1f) path else segment.apply {
            reset()
            measure.getSegment(0f, distance, this, true)
        }
        val light = BrandTiming.brightness(time)
        scale(size.width / 320f, pivot = Offset.Zero) {
            fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(lit, BrandMint, alpha = .04f * light, style = stroke(14f))
            drawPath(lit, BrandMint, alpha = .09f * light, style = stroke(8f))
            drawPath(lit, BrandMint, alpha = .28f * light, style = stroke(4f))
            val uniform = BrandTiming.uniform(time)
            if (uniform < 1f) {
                val neon = Brush.horizontalGradient(listOf(Color(0xff183b55), Color(0xff235f82),
                    Color(0xff158eaa), BrandMint), startX = headX - 304f, endX = headX)
                drawPath(lit, neon, alpha = .88f * (1f - uniform), style = stroke(1.7f))
            }
            if (uniform > 0f) {
                drawPath(lit, BrandMint, alpha = light * uniform, style = stroke(1.7f))
                drawPath(lit, Color(0xffbefff1), alpha = light * .8f * uniform, style = stroke(.75f))
            }

            val tip = BrandTiming.tip(time)
            if (tip > 0f) {
                val center = measure.getPosition(distance)
                // Measure the fade along the ECG so it follows both sides of each peak.
                val tailLength = 80f
                var from = (distance - tailLength).coerceAtLeast(0f)
                for (i in 1..24) {
                    val level = i / 24f
                    val behindTip = tailLength * (1f - level)
                    val to = (distance - behindTip).coerceAtLeast(0f)
                    tailSection.reset()
                    if (measure.getSegment(from, to, tailSection, true)) {
                        val color = androidx.compose.ui.graphics.lerp(BrandMint, Color(0xffc6fff6),
                            (1f - behindTip / 8f).coerceIn(0f, 1f))
                        drawPath(tailSection, color, alpha = level * level * .95f * tip,
                            style = stroke(1.7f + 1.4f * level))
                    }
                    from = to
                }
                translate(center.x, center.y) { drawCircle(glow, 6.5f, Offset.Zero, alpha = tip) }
            }
            val scan = BrandTiming.scan(time)
            if (scan > 0f && scan < 1f) {
                val head = 8f + 416f * scan
                val from = Offset(head - 112f, 40f)
                val to = Offset(head, 40f)
                clipRect(8f, 0f, 312f, 80f) {
                    val streak = Brush.linearGradient(
                        0f to BrandMint.copy(alpha = 0f), .46f to BrandMint,
                        .91f to Color(0xffdcfff7), 1f to Color.White,
                        start = from, end = to
                    )
                    drawLine(streak, from, to, strokeWidth = 7f, alpha = .12f)
                    drawLine(streak, from, to, strokeWidth = 3.5f, alpha = .4f)
                    drawLine(streak, from, to, strokeWidth = 1.65f)
                }
            }
        }
    }
}
