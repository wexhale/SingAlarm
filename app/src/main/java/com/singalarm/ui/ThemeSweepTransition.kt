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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val THEME_SWEEP_DURATION_MS = 980

internal class ThemeSweepController(
    private val onTrigger: (AppTheme) -> Unit
) {
    fun switchTheme(target: AppTheme) {
        onTrigger(target)
    }
}

internal val LocalThemeSweepController = staticCompositionLocalOf<ThemeSweepController?> { null }

private data class ActiveThemeSweep(
    val oldSnapshot: ImageBitmap,
    val targetTheme: AppTheme,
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
    val ctx = LocalContext.current
    val latestTheme by rememberUpdatedState(currentTheme)
    val latestCommit by rememberUpdatedState(onCommitTheme)
    val graphicsLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var activeSweep by remember { mutableStateOf<ActiveThemeSweep?>(null) }
    var sweepJob by remember { mutableStateOf<Job?>(null) }

    val controller = remember(graphicsLayer, scope, ctx) {
        ThemeSweepController { target ->
            if (target == latestTheme) return@ThemeSweepController
            if (!ValueAnimator.areAnimatorsEnabled()) {
                sweepJob?.cancel()
                ThemeSweepSoundPlayer.stop()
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
                val reverse = target == AppTheme.Midnight
                progress.snapTo(0f)
                activeSweep = ActiveThemeSweep(
                    oldSnapshot = snapshot,
                    targetTheme = target,
                    reverse = reverse
                )
                ThemeSweepSoundPlayer.play(ctx, reverse, THEME_SWEEP_DURATION_MS)
                latestCommit(target)
                try {
                    progress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = THEME_SWEEP_DURATION_MS, easing = SweepEasing)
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
                    drawCyberWaveSweepFrame(sweep = sweep, progress = p)
                }
            }
        }
    }
}

private fun DrawScope.drawCyberWaveSweepFrame(sweep: ActiveThemeSweep, progress: Float) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val slant = h * 0.26f
    val margin = 40.dp.toPx()
    val totalSpan = w + slant + margin * 2f
    val dir = if (sweep.reverse) -1f else 1f
    val leadX = if (!sweep.reverse) {
        -margin + totalSpan * progress
    } else {
        (w + slant + margin) - totalSpan * progress
    }

    val accent = Color(sweep.targetTheme.accent)
    val toneScale = if (sweep.targetTheme == AppTheme.Graphite) 0.78f else 1f
    val edgeFade = when {
        progress < 0.08f -> (progress / 0.08f).coerceIn(0f, 1f)
        progress > 0.88f -> ((1f - progress) / 0.12f).coerceIn(0f, 1f)
        else -> 1f
    }
    val glowFade = edgeFade * toneScale

    val steps = 64
    val waveAmp = 14.dp.toPx() * edgeFade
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

    // 1) Clip old-theme snapshot to the unpainted side along the live acoustic waveform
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

    val frontierPath = Path().apply {
        moveTo(frontX(0f), 0f)
        for (i in 1..steps) {
            val y = h * (i.toFloat() / steps)
            lineTo(frontX(y), y)
        }
    }

    val trailWidth = 104.dp.toPx()
    val trailPath = Path().apply {
        moveTo(frontX(0f), 0f)
        for (i in 1..steps) {
            val y = h * (i.toFloat() / steps)
            lineTo(frontX(y), y)
        }
        for (i in steps downTo 0) {
            val y = h * (i.toFloat() / steps)
            lineTo(frontX(y) - dir * trailWidth, y)
        }
        close()
    }

    val midY = h * 0.5f
    val midFront = frontX(midY)
    drawPath(
        trailPath,
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to accent.copy(alpha = 0.13f * glowFade),
                0.38f to accent.copy(alpha = 0.06f * glowFade),
                0.78f to accent.copy(alpha = 0.015f * glowFade),
                1f to Color.Transparent
            ),
            start = Offset(midFront, midY),
            end = Offset(midFront - dir * trailWidth, midY)
        )
    )

    // Subtle low-glare accent micro-streaks trailing behind the acoustic wave
    val particleCount = 14
    for (i in 0 until particleCount) {
        val seed1 = ((i * 73 + 19) % 100) / 100f
        val seed2 = ((i * 41 + 7) % 100) / 100f
        val seed3 = ((i * 29 + 53) % 100) / 100f
        val y = h * (0.06f + 0.88f * seed1)
        val drift = ((progress * (1.15f + seed2 * 1.25f) + seed3) % 1f)
        val dist = drift * trailWidth * 0.92f
        val x = frontX(y) - dir * dist
        val alpha = (1f - drift) * glowFade * (0.14f + 0.18f * seed2)
        val sparkLen = (5.dp.toPx() + 8.dp.toPx() * seed3) * (1f - drift * 0.5f)
        drawLine(
            color = accent.copy(alpha = alpha),
            start = Offset(x, y),
            end = Offset(x - dir * sparkLen, y + sparkLen * 0.26f * dir),
            strokeWidth = (1.0f + seed2 * 0.8f).dp.toPx(),
            cap = StrokeCap.Round
        )
    }

    // Soft ambient acoustic frontier strokes (no glaring white or high-luminance cyan)
    drawPath(
        frontierPath,
        color = accent.copy(alpha = 0.11f * glowFade),
        style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        frontierPath,
        color = accent.copy(alpha = 0.44f * glowFade),
        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}
