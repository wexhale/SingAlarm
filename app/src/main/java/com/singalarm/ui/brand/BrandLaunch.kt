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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.font.*
import com.singalarm.R
import com.singalarm.ui.LocalAppTheme
import com.singalarm.ui.clockHandPalette
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class LaunchStyle(@androidx.annotation.StringRes val labelRes: Int, val drawStart: Int, val drawEnd: Int, val flashStart: Int, val clockSeconds: Int) {
    Ring(R.string.launch_style_ring, 0, 3000, 3250, 3),
    Together(R.string.launch_style_together, 0, 1500, 1780, 2),
    Sequential(R.string.launch_style_sequential, 1100, 2700, 2980, 1);

    companion object {
        const val preference = "brandLaunchStyle"
        fun saved(prefs: android.content.SharedPreferences) =
            entries.firstOrNull { it.name == prefs.getString(preference, null) } ?: Ring
    }
}

internal class BrandTiming(val style: LaunchStyle) {
    val drawStart = style.drawStart
    private val drawEnd = style.drawEnd
    val titleStart = style.flashStart + 320
    val titleEnd = titleStart + 320
    val shineEnd = titleEnd + 450
    val holdEnd = shineEnd + 1200
    val duration = holdEnd + 100

    private fun phase(time: Float, from: Int, to: Int) =
        ((time - from) / (to - from)).coerceIn(0f, 1f)

    fun clockFade(time: Float) = phase(time, 0, 250) *
        (if (style == LaunchStyle.Sequential) 1f - phase(time, 1000, 1200) else 1f)
    fun pulse(time: Float) = uniform(time) * (1f - phase(time, style.flashStart + 140, style.flashStart + 320))
    fun uniform(time: Float) = phase(time, style.flashStart, style.flashStart + 60)
    fun reveal(time: Float): Float {
        val p = phase(time, drawStart, drawEnd)
        return p + .25f * p * (1f - p)
    }
    fun tip(time: Float) = 1f - phase(time, drawEnd - 36, drawEnd)
    fun scan(time: Float): Float {
        if (style == LaunchStyle.Ring) return 0f
        val p = phase(time, drawEnd, style.flashStart)
        return p + .8f * p * (1f - p)
    }
    fun shine(time: Float) = phase(time, titleEnd, shineEnd)
    fun title(time: Float) = LinearOutSlowInEasing.transform(phase(time, titleStart, titleEnd))
    fun entrance(time: Float) = phase(time, holdEnd, duration)

    fun brightness(time: Float) = .38f + .54f * uniform(time) + .08f * pulse(time)
}

private val BrandDeepIceBlue = Color(0xff1496c8)
private val BrandElectricCyan = Color(0xff38d4ff)
private val BrandLaserTeal = Color(0xff45e0b5)
private val BrandCoreHighlight = Color(0xffe6fffb)

@Composable
internal fun BrandLaunch(active: Boolean, splashGone: Boolean, style: LaunchStyle, finish: () -> Unit, content: @Composable () -> Unit) {
    val theme = LocalAppTheme.current
    val wordmarkBrush = remember { Brush.horizontalGradient(listOf(BrandCoreHighlight, BrandLaserTeal, BrandElectricCyan)) }
    val timing = remember(style) { BrandTiming(style) }
    val clock = remember { Animatable(0f) }
    val onFinish by rememberUpdatedState(finish)
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val sound = remember(active, splashGone, style, lifecycle) { LaunchSoundPlayer(context) }
    DisposableEffect(sound) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) sound.stopAndRelease()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            sound.stopAndRelease()
        }
    }
    LaunchedEffect(active, splashGone, style, sound) {
        if (active && splashGone) {
            try {
                clock.snapTo(0f)
                withContext(Dispatchers.Default) { sound.prepare(style) }
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) sound.play()
                clock.animateTo(timing.duration.toFloat(), tween(timing.duration, easing = LinearEasing))
                onFinish()
            } finally {
                sound.stopAndRelease()
            }
        }
    }
    val homepage by remember(active, timing) { derivedStateOf { !active || timing.entrance(clock.value) > 0f } }
    Box(Modifier.fillMaxSize().background(Color(theme.background))) {
        if (active) {
            BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - timing.entrance(clock.value) }) {
                val originalStyle = LocalTextStyle.current.copy(fontSize = 28.sp)
                val diameter = minOf(maxWidth * .88f, maxHeight * .65f, 380.dp)
                val labelHeight = with(LocalDensity.current) { 42.sp.toDp() }
                val top = (maxHeight - diameter - labelHeight - 12.dp) / 2
                val waveWidth = minOf(maxWidth, 420.dp) * .9f
                val waveHeight = waveWidth / 4
                val oldLabelHeight = androidx.compose.ui.text.rememberTextMeasurer().measure("SingAlarm", originalStyle).size.height
                val waveTop = (maxHeight - waveHeight - 12.dp - with(LocalDensity.current) { oldLabelHeight.toDp() }) / 2
                val labelTop = if (style == LaunchStyle.Ring) top + diameter + 12.dp else waveTop + waveHeight + 18.dp
                if (style == LaunchStyle.Ring) {
                    Box(Modifier.align(Alignment.TopCenter).offset(y = top).size(diameter), contentAlignment = Alignment.Center) {
                        LaunchWave(timing) { clock.value }
                        IntroClock(Modifier.fillMaxSize(.62f), timing) { clock.value }
                    }
                } else {
                    val clockSize = minOf(minOf(maxWidth, 420.dp) * .58f, (waveTop - 8.dp).coerceAtLeast(0.dp))
                    val clockTop = if (style == LaunchStyle.Sequential) (maxHeight - clockSize) / 2 else waveTop - clockSize - 8.dp
                    IntroClock(Modifier.align(Alignment.TopCenter).offset(y = clockTop).size(clockSize), timing) { clock.value }
                    Box(Modifier.align(Alignment.TopCenter).offset(y = waveTop).size(waveWidth, waveHeight)) {
                        LaunchWave(timing) { clock.value }
                    }
                }
                val logoReveal = Modifier.graphicsLayer {
                        val progress = timing.title(clock.value)
                        alpha = progress
                        scaleX = .95f + .05f * progress
                        scaleY = scaleX
                    }
                Text("SingAlarm", style = originalStyle.copy(
                    fontSize = 32.sp, fontFamily = WordmarkFont, fontWeight = FontWeight.SemiBold,
                    brush = wordmarkBrush, lineHeight = 42.sp
                ), modifier = Modifier.align(Alignment.TopCenter).offset(y = labelTop).then(logoReveal)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val p = timing.shine(clock.value)
                        if (p > 0f && p < 1f) {
                            val width = size.width * .19f
                            val x = -width + p * (size.width + 2f * width)
                            drawRect(Brush.linearGradient(listOf(Color.Transparent, BrandElectricCyan,
                                Color.White, Color.Transparent), Offset(x - width, size.height * .6f),
                                Offset(x, size.height * .4f)), blendMode = BlendMode.SrcAtop)
                        }
                    })
            }
        }
        if (homepage) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (active) timing.entrance(clock.value) else 1f }) { content() }
        }
    }
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val WordmarkFont = FontFamily(Font(R.font.oxanium, weight = FontWeight.SemiBold,
    variationSettings = FontVariation.Settings(FontVariation.weight(600))))

@Composable
internal fun BrandLaunchPreviewStage(
    style: LaunchStyle,
    playing: Boolean,
    modifier: Modifier = Modifier
) {
    val theme = LocalAppTheme.current
    val wordmarkBrush = remember { Brush.horizontalGradient(listOf(BrandCoreHighlight, BrandLaserTeal, BrandElectricCyan)) }
    val timing = remember(style) { BrandTiming(style) }
    val staticElapsed = remember(style, timing) { timing.shineEnd.toFloat() }
    val clock = remember(style) { Animatable(staticElapsed) }
    LaunchedEffect(style, playing) {
        if (!playing) {
            clock.snapTo(staticElapsed)
        } else {
            while (true) {
                clock.snapTo(0f)
                clock.animateTo(timing.duration.toFloat(), tween(timing.duration, easing = LinearEasing))
            }
        }
    }
    BoxWithConstraints(
        modifier
            .background(Color(theme.background))
            .graphicsLayer { alpha = if (playing) 1f - timing.entrance(clock.value) else 1f }
    ) {
        val scale = (maxWidth / 390.dp).coerceIn(0.25f, 1.2f)
        val originalStyle = LocalTextStyle.current.copy(fontSize = (28f * scale).sp)
        val diameter = minOf(maxWidth * .88f, maxHeight * .65f, 380.dp * scale)
        val labelHeight = with(LocalDensity.current) { (42f * scale).sp.toDp() }
        val top = (maxHeight - diameter - labelHeight - 12.dp * scale) / 2
        val waveWidth = minOf(maxWidth, 420.dp * scale) * .9f
        val waveHeight = waveWidth / 4
        val oldLabelHeight = androidx.compose.ui.text.rememberTextMeasurer().measure("SingAlarm", originalStyle).size.height
        val waveTop = (maxHeight - waveHeight - 12.dp * scale - with(LocalDensity.current) { oldLabelHeight.toDp() }) / 2
        val labelTop = if (style == LaunchStyle.Ring) top + diameter + 12.dp * scale else waveTop + waveHeight + 18.dp * scale
        val staticClockMinFade = if (!playing && style == LaunchStyle.Sequential) 0.28f else 0f
        if (style == LaunchStyle.Ring) {
            Box(Modifier.align(Alignment.TopCenter).offset(y = top).size(diameter), contentAlignment = Alignment.Center) {
                LaunchWave(timing) { clock.value }
                IntroClock(Modifier.fillMaxSize(.62f), timing, strokeScale = scale, minFade = staticClockMinFade) { clock.value }
            }
        } else {
            val clockSize = minOf(minOf(maxWidth, 420.dp * scale) * .58f, (waveTop - 8.dp * scale).coerceAtLeast(0.dp))
            val clockTop = if (style == LaunchStyle.Sequential) (maxHeight - clockSize) / 2 else waveTop - clockSize - 8.dp * scale
            IntroClock(Modifier.align(Alignment.TopCenter).offset(y = clockTop).size(clockSize), timing, strokeScale = scale, minFade = staticClockMinFade) { clock.value }
            Box(Modifier.align(Alignment.TopCenter).offset(y = waveTop).size(waveWidth, waveHeight)) {
                LaunchWave(timing) { clock.value }
            }
        }
        val logoReveal = Modifier.graphicsLayer {
            val progress = if (playing) timing.title(clock.value) else 1f
            alpha = progress
            scaleX = .95f + .05f * progress
            scaleY = scaleX
        }
        Text(
            "SingAlarm",
            style = originalStyle.copy(
                fontSize = (32f * scale).sp,
                fontFamily = WordmarkFont,
                fontWeight = FontWeight.SemiBold,
                brush = wordmarkBrush,
                lineHeight = (42f * scale).sp
            ),
            modifier = Modifier.align(Alignment.TopCenter).offset(y = labelTop).then(logoReveal)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val p = if (playing) timing.shine(clock.value) else 0f
                    if (p > 0f && p < 1f) {
                        val width = size.width * .19f
                        val x = -width + p * (size.width + 2f * width)
                        drawRect(
                            Brush.linearGradient(
                                listOf(Color.Transparent, BrandElectricCyan, Color.White, Color.Transparent),
                                Offset(x - width, size.height * .6f),
                                Offset(x, size.height * .4f)
                            ),
                            blendMode = BlendMode.SrcAtop
                        )
                    }
                }
        )
    }
}

@Composable
private fun IntroClock(
    modifier: Modifier,
    timing: BrandTiming,
    strokeScale: Float = 1f,
    minFade: Float = 0f,
    elapsed: () -> Float
) {
    val palette = clockHandPalette(LocalAppTheme.current)
    Canvas(modifier) {
        val time = elapsed()
        val fade = maxOf(timing.clockFade(time), minFade)
        if (fade <= 0f) return@Canvas
        val clockDuration = timing.style.clockSeconds.toFloat()
        val seconds = (time / 1000f).coerceIn(0f, clockDuration)
        val pulse = timing.pulse(time)
        val light = (fade * (.88f + .05f * kotlin.math.sin(seconds * 5f) + .10f * pulse)).coerceIn(0f, 1f)
        val radius = size.minDimension * .48f
        fun hand(angle: Float, length: Float, width: Float, color: Color, strength: Float = 1f) {
            rotate(angle, center) {
                val end = center - Offset(0f, radius * length)
                val alpha = (light * strength).coerceIn(0f, 1f)
                drawLine(color, center, end, ((width + 8f) * strokeScale).dp.toPx(), StrokeCap.Round, alpha = .18f * pulse * strength)
                drawLine(color, center, end, ((width + 4f) * strokeScale).dp.toPx(), StrokeCap.Round, alpha = alpha * (.12f + .26f * pulse))
                drawLine(androidx.compose.ui.graphics.lerp(color, palette.centerDot, .42f * pulse),
                    center, end, (width * strokeScale).dp.toPx(), StrokeCap.Round, alpha = alpha)
            }
        }
        hand(247.5f + (seconds - clockDuration) / 120f, .52f, 4.0f, palette.hour)
        hand(90f + (seconds - clockDuration) / 10f, .76f, 2.8f, palette.minute)
        for (i in 4 downTo 1) {
            val delayed = (time / 1000f - i * .075f).coerceIn(0f, clockDuration)
            hand(360f - clockDuration * 6f + delayed * 6f, .89f, 1.2f, palette.hour, (5 - i) * .06f)
        }
        hand(360f - clockDuration * 6f + seconds * 6f, .89f, 1.6f, palette.second)
        drawCircle(palette.hour, (6.2f * strokeScale).dp.toPx(), center, alpha = light * .24f)
        drawCircle(palette.centerDot, (3.0f * strokeScale).dp.toPx(), center, alpha = light)
    }
}

private val wavePoints = listOf(
    8 to 40, 26 to 40, 29 to 39, 31 to 42, 34 to 32, 37 to 43, 40 to 23, 41 to 55,
    44 to 39, 46 to 36, 49 to 44, 52 to 38, 55 to 42, 58 to 30, 61 to 41, 64 to 38,
    67 to 49, 70 to 39, 74 to 40, 78 to 29, 80 to 53, 84 to 37, 88 to 41, 91 to 33,
    94 to 40, 107 to 40, 111 to 38, 114 to 43, 117 to 32, 119 to 47, 122 to 38, 126 to 41,
    129 to 34, 132 to 44, 136 to 30, 138 to 52, 142 to 21, 144 to 48, 148 to 10, 150 to 67,
    154 to 24, 157 to 51, 161 to 15, 164 to 55, 168 to 31, 172 to 46, 176 to 35, 180 to 41,
    184 to 38, 188 to 42, 192 to 35, 196 to 40, 201 to 39, 205 to 42, 209 to 37, 214 to 40,
    221 to 40, 225 to 38, 228 to 43, 232 to 26, 234 to 53, 239 to 32, 241 to 48, 246 to 28,
    249 to 46, 254 to 20, 256 to 56, 261 to 9, 263 to 70, 268 to 22, 270 to 53, 274 to 12,
    277 to 61, 281 to 34, 285 to 48, 289 to 38, 293 to 42, 297 to 30, 300 to 46, 304 to 36,
    307 to 40, 312 to 40,
)

private val waveTangents = DoubleArray(wavePoints.size).apply {
    for (i in 1 until lastIndex) {
        val (x, y) = wavePoints[i]
        val before = x - wavePoints[i - 1].first
        val after = wavePoints[i + 1].first - x
        val left = (y - wavePoints[i - 1].second).toDouble() / before
        val right = (wavePoints[i + 1].second - y).toDouble() / after
        if (left * right > 0) {
            val w1 = 2 * after + before
            val w2 = after + 2 * before
            this[i] = (w1 + w2) / (w1 / left + w2 / right)
        }
    }
}

internal fun sampleLinearWaveY(x: Float): Float {
    val index = wavePoints.binarySearch { it.first.toFloat().compareTo(x) }
    if (index >= 0) return wavePoints[index].second.toFloat()
    val hi = -index - 1
    if (hi == 0) return wavePoints.first().second.toFloat()
    if (hi == wavePoints.size) return wavePoints.last().second.toFloat()
    val (x0, y0) = wavePoints[hi - 1]
    val (x1, y1) = wavePoints[hi]
    val fraction = (x - x0) / (x1 - x0)
    return y0 + fraction * (y1 - y0)
}

internal fun sampleWaveY(x: Float): Float {
    val index = wavePoints.binarySearch { it.first.toFloat().compareTo(x) }
    if (index >= 0) return wavePoints[index].second.toFloat()
    val hi = -index - 1
    if (hi == 0) return wavePoints.first().second.toFloat()
    if (hi == wavePoints.size) return wavePoints.last().second.toFloat()
    val (x0, y0) = wavePoints[hi - 1]
    val (x1, y1) = wavePoints[hi]
    val h = x1 - x0
    val t = (x.toDouble() - x0) / h
    val u = 1 - t
    return (y0 + t * t * (3 - 2 * t) * (y1 - y0) +
        h * t * u * (u * waveTangents[hi - 1] - t * waveTangents[hi])).toFloat()
}

@Composable
private fun LaunchWave(timing: BrandTiming, elapsed: () -> Float) {
    // Three packets with progressively taller, irregular peaks in a 320 x 80 viewport.
    val circular = timing.style == LaunchStyle.Ring
    val (path, distances) = remember(circular) {
        val ring = Path()
        val lengths = FloatArray(1217)
        var previous = Offset.Zero
        for (column in lengths.indices) {
            val x = 8f + column * .25f
            val y = if (circular) sampleWaveY(x) else sampleLinearWaveY(x)
            val radius = 125f + (40f - y) * .82f
            val angle = Math.toRadians(247.475 - 90 + column * 360.0 / lengths.lastIndex)
            val point = if (!circular) Offset(x, y) else Offset(160f + radius * cos(angle).toFloat(), 160f + radius * sin(angle).toFloat())
            if (column == 0) ring.moveTo(point.x, point.y) else {
                ring.lineTo(point.x, point.y)
                lengths[column] = lengths[column - 1] + (point - previous).getDistance()
            }
            previous = point
        }
        if (circular) ring.close()
        ring to lengths
    }
    val measure = remember(path) { PathMeasure().apply { setPath(path, false) } }
    val tailSection = remember { Path() }
    val glow = remember {
        Brush.radialGradient(0f to BrandCoreHighlight, .16f to BrandElectricCyan, .38f to BrandLaserTeal,
            .62f to BrandDeepIceBlue.copy(alpha = .42f), 1f to BrandDeepIceBlue.copy(alpha = 0f),
            center = Offset.Zero, radius = 6.5f)
    }
    val litBrush = remember(circular) {
        if (!circular) Brush.horizontalGradient(listOf(BrandDeepIceBlue, BrandElectricCyan, BrandLaserTeal),
            startX = 8f, endX = 312f)
        else Brush.sweepGradient(listOf(BrandElectricCyan, BrandLaserTeal, BrandDeepIceBlue, BrandElectricCyan),
            center = Offset(160f, 160f))
    }
    val segment = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val time = elapsed()
        if (time < timing.drawStart) return@Canvas
        val progress = timing.reveal(time)
        val headX = 8f + 304f * progress
        fun distanceAt(x: Float): Float {
            val index = ((x - 8f) * 4).coerceIn(0f, distances.lastIndex.toFloat())
            val left = index.toInt().coerceAtMost(distances.lastIndex - 1)
            return distances[left] + (index - left) * (distances[left + 1] - distances[left])
        }
        val distance = distanceAt(headX)
        val lit = if (progress == 1f) path else segment.apply {
            reset()
            measure.getSegment(0f, distance, this, true)
        }
        val light = timing.brightness(time)
        scale(size.width / 320f, pivot = Offset.Zero) {
            fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(lit, BrandDeepIceBlue, alpha = .09f * light, style = stroke(16.5f))
            drawPath(lit, BrandElectricCyan, alpha = .16f * light, style = stroke(9.5f))
            drawPath(lit, BrandLaserTeal, alpha = .32f * light, style = stroke(5f))
            val pulse = timing.pulse(time)
            drawPath(lit, BrandElectricCyan, alpha = .18f * pulse, style = stroke(9.5f))
            drawPath(lit, BrandLaserTeal, alpha = .34f * pulse, style = stroke(5f))
            val uniform = timing.uniform(time)
            if (uniform < 1f) {
                val neon = if (!circular) Brush.horizontalGradient(listOf(Color(0xff0b3558), BrandDeepIceBlue, BrandElectricCyan),
                    startX = headX - 304f, endX = headX) else Brush.sweepGradient(listOf(BrandElectricCyan, BrandDeepIceBlue,
                    Color(0xff0e4b73), BrandLaserTeal, BrandElectricCyan), center = Offset(160f, 160f))
                drawPath(lit, neon, alpha = .78f * (1f - uniform), style = stroke(2.5f))
            }
            if (uniform > 0f) {
                drawPath(lit, litBrush, alpha = light * uniform, style = stroke(2.6f))
                drawPath(lit, BrandCoreHighlight, alpha = light * .52f * uniform, style = stroke(.72f))
            }

            val tip = timing.tip(time)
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
                        val color = androidx.compose.ui.graphics.lerp(BrandElectricCyan, BrandCoreHighlight,
                            (1f - behindTip / 8f).coerceIn(0f, 1f))
                        drawPath(tailSection, color, alpha = level * level * .95f * tip,
                            style = stroke(2.4f + 1.7f * level))
                    }
                    from = to
                }
                translate(center.x, center.y) { drawCircle(glow, 6.5f, Offset.Zero, alpha = tip) }
            }
            val scan = timing.scan(time)
            if (scan > 0f && scan < 1f) {
                val head = 8f + 416f * scan
                val tail = head - 112f
                val streak = Brush.horizontalGradient(listOf(BrandDeepIceBlue.copy(alpha = 0f), BrandElectricCyan, BrandCoreHighlight), tail, head)
                val from = Offset(tail.coerceAtLeast(8f), 40f)
                val to = Offset(head.coerceAtMost(312f), 40f)
                drawLine(streak, from, to, strokeWidth = 5f, alpha = .30f)
                drawLine(streak, from, to, strokeWidth = 1.65f)
            }
        }
    }
}
