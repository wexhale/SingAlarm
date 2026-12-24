package com.singalarm.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class ThemeSweepStyle {
    /** 能量光刃 + 微光网格拖尾 */
    BEAM_GRID,
    /** 强赛博声波刷 + 发光粒子拖尾 */
    CYBER_WAVE,
    /** 极简冷光光幕 */
    MINIMAL_GLOW
}

internal data class ThemeSweepConfig(
    val style: ThemeSweepStyle = ThemeSweepStyle.BEAM_GRID,
    val bidirectional: Boolean = true,
    val durationMs: Int = 550
)

internal class ThemeSweepController(
    private val onTrigger: (AppTheme, ThemeSweepConfig) -> Unit
) {
    fun switchTheme(target: AppTheme, config: ThemeSweepConfig = ThemeSweepConfig()) {
        onTrigger(target, config)
    }
}

internal val LocalThemeSweepController = staticCompositionLocalOf<ThemeSweepController?> { null }

private data class ActiveThemeSweep(
    val oldSnapshot: ImageBitmap,
    val targetTheme: AppTheme,
    val config: ThemeSweepConfig,
    val reverse: Boolean
)

private val SweepEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
internal fun ThemeSweepHost(
    currentTheme: AppTheme,
    onCommitTheme: (AppTheme) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val latestTheme by rememberUpdatedState(currentTheme)
    val latestCommit by rememberUpdatedState(onCommitTheme)
    val graphicsLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var activeSweep by remember { mutableStateOf<ActiveThemeSweep?>(null) }
    var sweepJob by remember { mutableStateOf<Job?>(null) }

    val controller = remember(graphicsLayer, scope) {
        ThemeSweepController { target, config ->
            if (target == latestTheme) return@ThemeSweepController
            if (!ValueAnimator.areAnimatorsEnabled()) {
                sweepJob?.cancel()
                activeSweep = null
                latestCommit(target)
                return@ThemeSweepController
            }
            sweepJob?.cancel()
            sweepJob = scope.launch {
                val snapshot = runCatching { graphicsLayer.toImageBitmap() }.getOrNull()
                if (snapshot == null) {
                    activeSweep = null
                    latestCommit(target)
                    return@launch
                }
                val reverse = config.bidirectional && target == AppTheme.Midnight
                progress.snapTo(0f)
                activeSweep = ActiveThemeSweep(
                    oldSnapshot = snapshot,
                    targetTheme = target,
                    config = config,
                    reverse = reverse
                )
                latestCommit(target)
                try {
                    progress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = config.durationMs, easing = SweepEasing)
                    )
                } finally {
                    activeSweep = null
                }
            }
        }
    }

    CompositionLocalProvider(LocalThemeSweepController provides controller) {
        Box(modifier = modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        graphicsLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(graphicsLayer)
                    }
            ) {
                content()
            }

            activeSweep?.let { sweep ->
                val p = progress.value.coerceIn(0f, 1f)
                Canvas(Modifier.fillMaxSize()) {
                    drawThemeSweepFrame(sweep = sweep, progress = p)
                }
            }
        }
    }
}

private fun DrawScope.drawThemeSweepFrame(sweep: ActiveThemeSweep, progress: Float) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val slant = h * 0.26f
    val margin = 40.dp.toPx()
    val totalSpan = w + slant + margin * 2f
    val dir = if (sweep.reverse) -1f else 1f
    // Frontier anchor x at y = 0 (for forward) or y = h (for reverse)
    val leadX = if (!sweep.reverse) {
        -margin + totalSpan * progress
    } else {
        (w + slant + margin) - totalSpan * progress
    }

    val accent = Color(sweep.targetTheme.accent)
    val style = sweep.config.style
    val edgeFade = when {
        progress < 0.08f -> (progress / 0.08f).coerceIn(0f, 1f)
        progress > 0.88f -> ((1f - progress) / 0.12f).coerceIn(0f, 1f)
        else -> 1f
    }

    val steps = if (style == ThemeSweepStyle.CYBER_WAVE) 64 else 2
    val waveAmp = if (style == ThemeSweepStyle.CYBER_WAVE) 14.dp.toPx() * edgeFade else 0f
    val phase = progress * (6.0 * PI).toFloat()

    fun frontX(y: Float): Float {
        val base = leadX - (y / h) * slant
        if (waveAmp <= 0.01f) return base
        val t = y / h
        val wave = sin(t * 14f + phase) * 0.55f +
            sin(t * 29f - phase * 1.6f) * 0.30f +
            sin(t * 53f + phase * 2.3f) * 0.15f
        return base + wave * waveAmp * dir
    }

    // 1) Clip the old-theme snapshot to the UNPAINTED side so the live new theme shines through behind the beam
    val oldMaskPath = Path().apply {
        if (!sweep.reverse) {
            moveTo(frontX(0f), 0f)
            for (i in 1..steps) {
                val y = h * (i.toFloat() / steps)
                lineTo(frontX(y), y)
            }
            lineTo(w + margin * 2f, h)
            lineTo(w + margin * 2f, 0f)
            close()
        } else {
            moveTo(frontX(0f), 0f)
            for (i in 1..steps) {
                val y = h * (i.toFloat() / steps)
                lineTo(frontX(y), y)
            }
            lineTo(-margin * 2f, h)
            lineTo(-margin * 2f, 0f)
            close()
        }
    }

    clipPath(oldMaskPath) {
        drawImage(
            image = sweep.oldSnapshot,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(w.roundToInt(), h.roundToInt())
        )
    }

    if (edgeFade <= 0.005f) return

    // Frontier polyline path
    val frontierPath = Path().apply {
        moveTo(frontX(0f), 0f)
        for (i in 1..steps) {
            val y = h * (i.toFloat() / steps)
            lineTo(frontX(y), y)
        }
    }

    // 2) Draw style-specific trailing paint wash & leading beam
    when (style) {
        ThemeSweepStyle.BEAM_GRID -> drawBeamGridEffect(
            frontierPath = frontierPath,
            frontX = ::frontX,
            dir = dir,
            accent = accent,
            edgeFade = edgeFade
        )
        ThemeSweepStyle.CYBER_WAVE -> drawCyberWaveEffect(
            frontierPath = frontierPath,
            frontX = ::frontX,
            dir = dir,
            accent = accent,
            progress = progress,
            edgeFade = edgeFade
        )
        ThemeSweepStyle.MINIMAL_GLOW -> drawMinimalGlowEffect(
            frontierPath = frontierPath,
            frontX = ::frontX,
            dir = dir,
            accent = accent,
            edgeFade = edgeFade
        )
    }
}

private fun DrawScope.drawBeamGridEffect(
    frontierPath: Path,
    frontX: (Float) -> Float,
    dir: Float,
    accent: Color,
    edgeFade: Float
) {
    val h = size.height
    val trailWidth = 148.dp.toPx()
    val trailPath = buildTrailBandPath(h, steps = 2, frontX = frontX, dir = dir, trailWidth = trailWidth)

    val topFront = frontX(0f)
    val midY = h * 0.5f
    val midFront = frontX(midY)
    val washBrush = Brush.linearGradient(
        colorStops = arrayOf(
            0f to accent.copy(alpha = 0.28f * edgeFade),
            0.35f to accent.copy(alpha = 0.13f * edgeFade),
            1f to Color.Transparent
        ),
        start = Offset(midFront, midY),
        end = Offset(midFront - dir * trailWidth, midY)
    )
    drawPath(trailPath, brush = washBrush)

    // Micro tech grid + intersection nodes clipped inside the freshly painted trailing band
    clipPath(trailPath) {
        val spacing = 18.dp.toPx()
        val minX = minOf(topFront, frontX(h), topFront - dir * trailWidth, frontX(h) - dir * trailWidth)
        val maxX = maxOf(topFront, frontX(h), topFront - dir * trailWidth, frontX(h) - dir * trailWidth)
        val startCol = (minX / spacing).toInt() - 1
        val endCol = ceil(maxX / spacing).toInt() + 1
        val rows = ceil(h / spacing).toInt()
        val lineStroke = 0.9.dp.toPx()

        for (col in startCol..endCol) {
            val x = col * spacing
            val distMid = ((midFront - x) * dir).coerceIn(0f, trailWidth)
            val falloff = (1f - distMid / trailWidth).coerceIn(0f, 1f)
            if (falloff <= 0.02f) continue
            drawLine(
                color = accent.copy(alpha = 0.24f * falloff * edgeFade),
                start = Offset(x, 0f),
                end = Offset(x, h),
                strokeWidth = lineStroke
            )
        }
        for (row in 0..rows) {
            val y = row * spacing
            val fx = frontX(y)
            drawLine(
                brush = Brush.horizontalGradient(
                    colorStops = if (dir > 0f) {
                        arrayOf(0f to Color.Transparent, 0.7f to accent.copy(alpha = 0.18f * edgeFade), 1f to accent.copy(alpha = 0.34f * edgeFade))
                    } else {
                        arrayOf(0f to accent.copy(alpha = 0.34f * edgeFade), 0.3f to accent.copy(alpha = 0.18f * edgeFade), 1f to Color.Transparent)
                    },
                    startX = minOf(fx, fx - dir * trailWidth),
                    endX = maxOf(fx, fx - dir * trailWidth)
                ),
                start = Offset(minOf(fx, fx - dir * trailWidth), y),
                end = Offset(maxOf(fx, fx - dir * trailWidth), y),
                strokeWidth = lineStroke
            )
        }
        // Subtle glowing nodes at grid intersections near the leading edge
        val dotRadius = 1.6.dp.toPx()
        for (row in 0..rows step 2) {
            val y = row * spacing
            val fx = frontX(y)
            for (col in startCol..endCol step 2) {
                val x = col * spacing
                val dist = (fx - x) * dir
                if (dist in 0f..(trailWidth * 0.72f)) {
                    val f = (1f - dist / (trailWidth * 0.72f))
                    drawCircle(
                        color = Color.White.copy(alpha = 0.55f * f * edgeFade),
                        radius = dotRadius,
                        center = Offset(x, y)
                    )
                }
            }
        }
    }

    // Triple-layer energy blade along frontier
    drawPath(frontierPath, color = accent.copy(alpha = 0.24f * edgeFade), style = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Round))
    drawPath(frontierPath, color = accent.copy(alpha = 0.72f * edgeFade), style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round))
    drawPath(frontierPath, color = Color.White.copy(alpha = 0.92f * edgeFade), style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round))
}

private fun DrawScope.drawCyberWaveEffect(
    frontierPath: Path,
    frontX: (Float) -> Float,
    dir: Float,
    accent: Color,
    progress: Float,
    edgeFade: Float
) {
    val h = size.height
    val trailWidth = 170.dp.toPx()
    val iceCyan = Color(0xFF7CF4FF)
    val trailPath = buildTrailBandPath(h, steps = 64, frontX = frontX, dir = dir, trailWidth = trailWidth)

    val midY = h * 0.5f
    val midFront = frontX(midY)
    drawPath(
        trailPath,
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to iceCyan.copy(alpha = 0.34f * edgeFade),
                0.28f to accent.copy(alpha = 0.22f * edgeFade),
                0.68f to accent.copy(alpha = 0.06f * edgeFade),
                1f to Color.Transparent
            ),
            start = Offset(midFront, midY),
            end = Offset(midFront - dir * trailWidth, midY)
        )
    )

    // Deterministic flying cyber-spark particles trailing behind the acoustic wave
    val particleCount = 34
    for (i in 0 until particleCount) {
        val seed1 = ((i * 73 + 19) % 100) / 100f
        val seed2 = ((i * 41 + 7) % 100) / 100f
        val seed3 = ((i * 29 + 53) % 100) / 100f
        val y = h * (0.04f + 0.92f * seed1)
        val drift = ((progress * (1.2f + seed2 * 1.4f) + seed3) % 1f)
        val dist = drift * trailWidth * 0.95f
        val x = frontX(y) - dir * dist
        val alpha = (1f - drift) * edgeFade * (0.45f + 0.55f * seed2)
        val sparkLen = (8.dp.toPx() + 14.dp.toPx() * seed3) * (1f - drift * 0.5f)
        val sparkColor = if (i % 3 == 0) Color.White else if (i % 2 == 0) iceCyan else accent
        drawLine(
            color = sparkColor.copy(alpha = alpha),
            start = Offset(x, y),
            end = Offset(x - dir * sparkLen, y + sparkLen * 0.26f * dir),
            strokeWidth = (1.4f + seed2 * 1.4f).dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = Color.White.copy(alpha = alpha * 0.9f),
            radius = (1.3f + seed3 * 1.2f).dp.toPx(),
            center = Offset(x, y)
        )
    }

    // Pulsing dual-tone acoustic frontier strokes
    drawPath(
        frontierPath,
        color = accent.copy(alpha = 0.30f * edgeFade),
        style = Stroke(width = 26.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        frontierPath,
        color = iceCyan.copy(alpha = 0.80f * edgeFade),
        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        frontierPath,
        color = Color.White.copy(alpha = 0.96f * edgeFade),
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawMinimalGlowEffect(
    frontierPath: Path,
    frontX: (Float) -> Float,
    dir: Float,
    accent: Color,
    edgeFade: Float
) {
    val h = size.height
    val trailWidth = 176.dp.toPx()
    val trailPath = buildTrailBandPath(h, steps = 2, frontX = frontX, dir = dir, trailWidth = trailWidth)
    val midY = h * 0.5f
    val midFront = frontX(midY)

    drawPath(
        trailPath,
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to accent.copy(alpha = 0.22f * edgeFade),
                0.42f to accent.copy(alpha = 0.08f * edgeFade),
                1f to Color.Transparent
            ),
            start = Offset(midFront, midY),
            end = Offset(midFront - dir * trailWidth, midY)
        )
    )
    drawPath(
        frontierPath,
        color = accent.copy(alpha = 0.36f * edgeFade),
        style = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round)
    )
    drawPath(
        frontierPath,
        color = Color.White.copy(alpha = 0.78f * edgeFade),
        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
    )
}

private fun buildTrailBandPath(
    height: Float,
    steps: Int,
    frontX: (Float) -> Float,
    dir: Float,
    trailWidth: Float
): Path = Path().apply {
    moveTo(frontX(0f), 0f)
    for (i in 1..steps) {
        val y = height * (i.toFloat() / steps)
        lineTo(frontX(y), y)
    }
    for (i in steps downTo 0) {
        val y = height * (i.toFloat() / steps)
        lineTo(frontX(y) - dir * trailWidth, y)
    }
    close()
}
