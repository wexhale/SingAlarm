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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class LaunchStyle(val label: String, val drawStart: Int, val drawEnd: Int, val flashStart: Int, val clockSeconds: Int) {
    Ring("圆环时钟", 0, 2000, 2000, 2),
    Together("时钟与波形同步", 0, 1500, 1780, 2),
    Sequential("先时钟后波形", 1100, 2700, 2980, 1);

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

    fun brightness(time: Float) = .34f + .49f * uniform(time) + .17f * pulse(time)
}

@Composable
internal fun BrandLaunch(active: Boolean, splashGone: Boolean, style: LaunchStyle, finish: () -> Unit, content: @Composable () -> Unit) {
    val theme = LocalAppTheme.current
    val wordmarkBrush = remember(theme) { Brush.horizontalGradient(listOf(Color(theme.foreground), Color(theme.accent))) }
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
                            drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0xffaefffa),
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
private fun IntroClock(modifier: Modifier, timing: BrandTiming, elapsed: () -> Float) {
    val accent = Color(LocalAppTheme.current.accent)
    Canvas(modifier) {
        val time = elapsed()
        val fade = timing.clockFade(time)
        if (fade <= 0f) return@Canvas
        val clockDuration = timing.style.clockSeconds.toFloat()
        val seconds = (time / 1000f).coerceIn(0f, clockDuration)
        val pulse = timing.pulse(time)
        val light = fade * (.88f + .05f * kotlin.math.sin(seconds * 5f) + .10f * pulse)
        val radius = size.minDimension * .48f
        fun hand(angle: Float, length: Float, width: Float, color: Color, strength: Float = 1f) {
            rotate(angle, center) {
                val end = center - Offset(0f, radius * length)
                val alpha = (light * strength).coerceIn(0f, 1f)
                drawLine(color, center, end, (width + 8f).dp.toPx(), StrokeCap.Round, alpha = .15f * pulse * strength)
                drawLine(color, center, end, (width + 4f).dp.toPx(), StrokeCap.Round, alpha = alpha * (.09f + .25f * pulse))
                drawLine(androidx.compose.ui.graphics.lerp(color, Color.White, .70f * pulse),
                    center, end, width.dp.toPx(), StrokeCap.Round, alpha = alpha)
            }
        }
        hand(247.5f + (seconds - clockDuration) / 120f, .52f, 3.5f, accent)
        hand(90f + (seconds - clockDuration) / 10f, .76f, 2.4f, Color(0xff41ccff))
        for (i in 4 downTo 1) {
            val delayed = (time / 1000f - i * .075f).coerceIn(0f, clockDuration)
            hand(360f - clockDuration * 6f + delayed * 6f, .89f, 1f, accent, (5 - i) * .055f)
        }
        hand(360f - clockDuration * 6f + seconds * 6f, .89f, 1.15f, Color(0xff86fffa))
        drawCircle(accent, 5.dp.toPx(), center, alpha = light * .19f)
        drawCircle(Color(0xffd7fffa), 2.5.dp.toPx(), center, alpha = light)
    }
}

@Composable
private fun LaunchWave(timing: BrandTiming, elapsed: () -> Float) {
    // Three packets with progressively taller, irregular peaks in a 320 x 80 viewport.
    val theme = LocalAppTheme.current
    val accent = Color(theme.accent)
    val foreground = Color(theme.foreground)
    val circular = timing.style == LaunchStyle.Ring
    val (path, distances) = remember(circular) {
        val wave = "M8,40 H26 L29,39 31,42 34,32 37,43 40,23 41,55 44,39 46,36 49,44 " +
            "52,38 55,42 58,30 61,41 64,38 67,49 70,39 74,40 78,29 80,53 84,37 88,41 91,33 94,40 H107 " +
            "L111,38 114,43 117,32 119,47 122,38 126,41 129,34 132,44 136,30 138,52 " +
            "142,21 144,48 148,10 150,67 154,24 157,51 161,15 164,55 168,31 172,46 176,35 180,41 " +
            "184,38 188,42 192,35 196,40 201,39 205,42 209,37 214,40 H221 " +
            "L225,38 228,43 232,26 234,53 239,32 241,48 246,28 249,46 254,20 256,56 " +
            "261,9 263,70 268,22 270,53 274,12 277,61 281,34 285,48 289,38 293,42 297,30 300,46 304,36 307,40 H312"
        val points = PathParser().parsePathString(wave).toPath().asAndroidPath().approximate(.01f)
        val ring = Path()
        val lengths = FloatArray(305)
        var i = 0
        var previous = Offset.Zero
        for (column in lengths.indices) {
            val x = 8f + column
            while (i + 6 < points.size && x > points[i + 4]) i += 3
            val f = (x - points[i + 1]) / (points[i + 4] - points[i + 1])
            val y = points[i + 2] + f * (points[i + 5] - points[i + 2])
            val radius = 125f + (40f - y) * .82f
            val angle = Math.toRadians(247.475 - 90 + column * 360.0 / 304)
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
    val glow = remember(accent, foreground) {
        Brush.radialGradient(0f to foreground, .15f to foreground, .30f to accent,
            .52f to accent.copy(alpha = .34f), 1f to accent.copy(alpha = 0f),
            center = Offset.Zero, radius = 6.5f)
    }
    val segment = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val time = elapsed()
        if (time < timing.drawStart) return@Canvas
        val progress = timing.reveal(time)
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
        val light = timing.brightness(time)
        scale(size.width / 320f, pivot = Offset.Zero) {
            fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(lit, accent, alpha = .04f * light, style = stroke(14f))
            drawPath(lit, accent, alpha = .09f * light, style = stroke(8f))
            drawPath(lit, accent, alpha = .28f * light, style = stroke(4f))
            val pulse = timing.pulse(time)
            drawPath(lit, accent, alpha = .13f * pulse, style = stroke(11f))
            drawPath(lit, accent, alpha = .30f * pulse, style = stroke(6f))
            val uniform = timing.uniform(time)
            if (uniform < 1f) {
                val neon = if (!circular) Brush.horizontalGradient(listOf(Color(0xff183b55), accent),
                    startX = headX - 304f, endX = headX) else Brush.sweepGradient(listOf(accent, Color(0xff158eaa),
                    Color(0xff235f82), accent), center = Offset(160f, 160f))
                drawPath(lit, neon, alpha = .7f * (1f - uniform), style = stroke(1.7f))
            }
            if (uniform > 0f) {
                drawPath(lit, accent, alpha = light * uniform, style = stroke(1.7f))
                drawPath(lit, foreground, alpha = light * .8f * uniform, style = stroke(.75f))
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
                        val color = androidx.compose.ui.graphics.lerp(accent, Color(0xffc6fff6),
                            (1f - behindTip / 8f).coerceIn(0f, 1f))
                        drawPath(tailSection, color, alpha = level * level * .95f * tip,
                            style = stroke(1.7f + 1.4f * level))
                    }
                    from = to
                }
                translate(center.x, center.y) { drawCircle(glow, 6.5f, Offset.Zero, alpha = tip) }
            }
            val scan = timing.scan(time)
            if (scan > 0f && scan < 1f) {
                val head = 8f + 416f * scan
                val tail = head - 112f
                val streak = Brush.horizontalGradient(listOf(accent.copy(alpha = 0f), accent, Color.White), tail, head)
                val from = Offset(tail.coerceAtLeast(8f), 40f)
                val to = Offset(head.coerceAtMost(312f), 40f)
                drawLine(streak, from, to, strokeWidth = 5f, alpha = .26f)
                drawLine(streak, from, to, strokeWidth = 1.65f)
            }
        }
    }
}
