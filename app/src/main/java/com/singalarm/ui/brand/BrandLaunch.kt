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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singalarm.R
import kotlin.math.sin
import kotlinx.coroutines.delay

internal object BrandTiming {
    const val systemFadeMs = 90L
    const val duration = 1000
    private const val start = 50
    private const val firstLine = 180
    private const val fullLine = 650
    private const val hold = 850
    private const val fade = 900

    private fun phase(time: Float, from: Int, to: Int) =
        ((time - from) / (to - from)).coerceIn(0f, 1f)

    fun distance(time: Float, first: Float, total: Float) =
        first * phase(time, start, firstLine) + (total - first) * phase(time, firstLine, fullLine)

    fun title(time: Float) = phase(time, fullLine, hold)
    fun pulse(time: Float) = sin(Math.PI * title(time)).toFloat()
    fun entrance(time: Float) = phase(time, fade, duration)
}

@Composable
internal fun BrandLaunch(active: Boolean, handedOff: Boolean, finish: () -> Unit, content: @Composable () -> Unit) {
    val clock = remember { Animatable(0f) }
    val onFinish by rememberUpdatedState(finish)
    LaunchedEffect(active, handedOff) {
        if (active) {
            if (handedOff) {
                clock.animateTo(BrandTiming.duration.toFloat(), tween(BrandTiming.duration, easing = LinearEasing))
            } else {
                // A launcher can omit the system splash. Never strand the entry behind it.
                delay(1500)
            }
            onFinish()
        }
    }
    val background = colorResource(R.color.brand_background)
    val entrance = if (active) BrandTiming.entrance(clock.value) else 1f
    Box(Modifier.fillMaxSize().background(background)) {
        if (active) {
            Row(Modifier.align(Alignment.Center).graphicsLayer { alpha = 1f - entrance },
                verticalAlignment = Alignment.CenterVertically) {
                Heartbeat(clock.value)
                Spacer(Modifier.width(12.dp))
                Text("SingAlarm", fontSize = 28.sp, color = colorResource(R.color.brand_primary),
                    modifier = Modifier.graphicsLayer { alpha = BrandTiming.title(clock.value) })
            }
        }
        if (entrance > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = entrance }) { content() }
        }
    }
}

@Composable
private fun Heartbeat(time: Float) {
    val data = stringResource(R.string.brand_heartbeat_path)
    val measure = remember(data) {
        PathMeasure().apply { setPath(PathParser().parsePathString(data).toPath(), false) }
    }
    val segment = remember { Path() }
    val primary = colorResource(R.color.brand_primary)
    val glow = colorResource(R.color.brand_glow)
    Canvas(Modifier.size(76.dp)) {
        segment.reset()
        // The first horizontal segment spans four units in the 24-unit SVG viewport.
        val end = BrandTiming.distance(time, 4f, measure.length)
        if (measure.getSegment(0f, end, segment, true)) {
            scale(size.minDimension / 24f, pivot = Offset.Zero) {
                val pulse = BrandTiming.pulse(time)
                drawPath(segment, glow, alpha = .10f + .18f * pulse,
                    style = Stroke(2.4f + pulse, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val radius = 2.4f
                val tipAlpha = ((measure.length - end) / radius).coerceIn(0f, 1f)
                if (tipAlpha > 0f) {
                    val tip = measure.getPosition(end)
                    drawCircle(
                        brush = Brush.radialGradient(listOf(glow, glow.copy(alpha = 0f)), tip, radius),
                        radius = radius,
                        center = tip,
                        alpha = .55f * tipAlpha
                    )
                }
                drawPath(segment, primary, style = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
