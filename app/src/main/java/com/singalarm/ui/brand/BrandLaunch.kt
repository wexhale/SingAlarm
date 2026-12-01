package com.singalarm.ui.brand

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object BrandTiming {
    const val duration = 1000
    private const val fullLine = 650
    private const val hold = 850
    private const val fade = 900

    private fun phase(time: Float, from: Int, to: Int) =
        ((time - from) / (to - from)).coerceIn(0f, 1f)

    fun reveal(time: Float) = phase(time, 0, fullLine)
    fun title(time: Float) = phase(time, fullLine, hold)
    fun entrance(time: Float) = phase(time, fade, duration)
}

@Composable
internal fun BrandLaunch(active: Boolean, finish: () -> Unit, content: @Composable () -> Unit) {
    val clock = remember { Animatable(0f) }
    val onFinish by rememberUpdatedState(finish)
    LaunchedEffect(active) {
        if (active) {
            clock.animateTo(BrandTiming.duration.toFloat(), tween(BrandTiming.duration, easing = LinearEasing))
            onFinish()
        }
    }
    val entrance = if (active) BrandTiming.entrance(clock.value) else 1f
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (active) {
            Column(Modifier.align(Alignment.Center).graphicsLayer { alpha = 1f - entrance },
                horizontalAlignment = Alignment.CenterHorizontally) {
                LaunchWave(clock.value)
                Spacer(Modifier.height(12.dp))
                Text("SingAlarm", fontSize = 28.sp, color = Color(0xffd4ffff),
                    modifier = Modifier.graphicsLayer { alpha = BrandTiming.title(clock.value) })
            }
        }
        if (entrance > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = entrance }) { content() }
        }
    }
}

@Composable
private fun LaunchWave(time: Float) {
    // Three packets with progressively taller, irregular peaks in a 320 x 80 viewport.
    val measure = remember {
        val wave = "M8,40 H26 L29,39 31,42 34,32 37,43 40,23 41,55 44,39 46,36 49,44 " +
            "52,38 55,42 58,30 61,41 64,38 67,49 70,39 74,40 78,29 80,53 84,37 88,41 91,33 94,40 H107 " +
            "L111,38 114,43 117,32 119,47 122,38 126,41 129,34 132,44 136,30 138,52 " +
            "142,21 144,48 148,10 150,67 154,24 157,51 161,15 164,55 168,31 172,46 176,35 180,41 " +
            "184,38 188,42 192,35 196,40 201,39 205,42 209,37 214,40 H221 " +
            "L225,38 228,43 232,26 234,53 239,32 241,48 246,28 249,46 254,20 256,56 " +
            "261,9 263,70 268,22 270,53 274,12 277,61 281,34 285,48 289,38 293,42 297,30 300,46 304,36 307,40 H312"
        PathMeasure().apply { setPath(PathParser().parsePathString(wave).toPath(), false) }
    }
    val segment = remember { Path() }
    val cyan = Color(0xff00efef)
    Canvas(Modifier.widthIn(max = 420.dp).fillMaxWidth(.9f).aspectRatio(4f)) {
        segment.reset()
        if (measure.getSegment(0f, measure.length * BrandTiming.reveal(time), segment, true)) {
            scale(size.width / 320f, pivot = Offset.Zero) {
                fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawPath(segment, cyan, alpha = .04f, style = stroke(14f))
                drawPath(segment, cyan, alpha = .09f, style = stroke(8f))
                drawPath(segment, cyan, alpha = .28f, style = stroke(4f))
                drawPath(segment, cyan, style = stroke(1.7f))
                drawPath(segment, Color(0xffdcffff), style = stroke(.75f))
            }
        }
    }
}
