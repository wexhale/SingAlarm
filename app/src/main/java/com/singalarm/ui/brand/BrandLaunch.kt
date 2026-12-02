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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object BrandTiming {
    private const val drawStart = 160
    private const val drawEnd = drawStart + 1200
    private const val scanEnd = drawEnd + 480
    private const val titleStart = scanEnd + 260
    private const val titleEnd = titleStart + 320
    private const val holdEnd = titleEnd + 800
    const val duration = holdEnd + 100

    private fun phase(time: Float, from: Int, to: Int) =
        ((time - from) / (to - from)).coerceIn(0f, 1f)

    private fun decelerate(p: Float) = p + .8f * p * (1f - p)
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
    val entrance = if (active) BrandTiming.entrance(clock.value) else 1f
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (active) {
            Column(Modifier.align(Alignment.Center).graphicsLayer { alpha = 1f - entrance },
                horizontalAlignment = Alignment.CenterHorizontally) {
                val logoReveal = Modifier.graphicsLayer {
                        val progress = BrandTiming.title(clock.value)
                        alpha = progress
                        scaleX = .95f + .05f * progress
                        scaleY = scaleX
                    }
                Canvas(Modifier.widthIn(max = 420.dp).fillMaxWidth(.58f).aspectRatio(1f).then(logoReveal)) {
                    val radius = size.minDimension * .48f
                    drawCircle(BrandMint, radius, alpha = .46f, style = Stroke(1.dp.toPx()))
                    fun hand(angle: Float, length: Float, width: Float, color: Color) {
                        rotate(angle, center) {
                            drawLine(color, center, center - Offset(0f, radius * length),
                                width.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    hand(247.5f, .52f, 3.5f, BrandMint)
                    hand(90f, .76f, 2.4f, BrandMint)
                    hand(0f, .88f, 1f, Color(0xffcffff4))
                    drawCircle(BrandMint, 2.6.dp.toPx(), center)
                }
                Spacer(Modifier.height(8.dp))
                LaunchWave(clock.value)
                Spacer(Modifier.height(12.dp))
                Text("SingAlarm", fontSize = 28.sp, color = BrandMint, modifier = logoReveal)
            }
        }
        if (entrance > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = entrance }) { content() }
        }
    }
}

private val BrandMint = Color(0xff32efd6)

@Composable
private fun LaunchWave(time: Float) {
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
    val segment = remember { Path() }
    val trail = remember { Path() }
    Canvas(Modifier.widthIn(max = 420.dp).fillMaxWidth(.9f).aspectRatio(4f)) {
        val progress = BrandTiming.reveal(time)
        val distance = measure.length * progress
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
            drawPath(lit, BrandMint, alpha = light, style = stroke(1.7f))
            drawPath(lit, Color(0xffbefff1), alpha = light * .8f, style = stroke(.75f))

            val tip = BrandTiming.tip(time)
            if (tip > 0f) {
                val center = measure.getPosition(distance)
                trail.reset()
                measure.getSegment(measure.length * BrandTiming.reveal(time - 145f), distance, trail, true)
                val shimmer = (.48f + .24f * kotlin.math.sin(time * .035f) +
                    .11f * kotlin.math.sin(time * .059f)) * tip
                drawPath(trail, BrandMint, alpha = .24f * shimmer, style = stroke(4f))
                drawPath(trail, BrandMint, alpha = shimmer, style = stroke(1.7f))
                val glow = Brush.radialGradient(
                    0f to Color.White, .13f to Color.White, .25f to BrandMint,
                    .52f to BrandMint.copy(alpha = .34f), 1f to BrandMint.copy(alpha = 0f),
                    center = center, radius = 9f
                )
                drawCircle(glow, 9f, center, alpha = tip)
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
