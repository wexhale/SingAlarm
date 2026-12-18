package com.singalarm.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max

internal object SmoothMotion {
    const val RIPPLE_FADE_IN_MS = 120
    const val RIPPLE_EXPAND_MS = 360
    const val RIPPLE_MIN_HOLD_MS = 130L
    const val RIPPLE_FADE_OUT_MS = 320
    const val STATE_MS = 280

    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    const val GLOW_ALPHA_NEUTRAL = 0.12f
    const val GLOW_ALPHA_ACCENT = 0.18f

    fun colorSpec() = tween<Color>(STATE_MS, easing = EaseOut)
    fun floatSpec() = tween<Float>(STATE_MS, easing = EaseOut)
    fun dpSpec() = tween<Dp>(STATE_MS, easing = EaseOut)
}

internal class SmoothGlowIndication(
    private val glowColor: Color,
    private val maxAlpha: Float = SmoothMotion.GLOW_ALPHA_NEUTRAL
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        SmoothRippleNode(
            interactionSource = interactionSource,
            glowColor = glowColor,
            maxAlpha = maxAlpha,
            clipShape = null,
            enabled = true
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SmoothGlowIndication) return false
        return glowColor == other.glowColor && maxAlpha == other.maxAlpha
    }

    override fun hashCode(): Int = 31 * glowColor.hashCode() + maxAlpha.hashCode()
}

private class RippleWave(
    val press: PressInteraction.Press,
    val origin: Offset,
    val startedAtMs: Long
) {
    val radiusProgress = Animatable(0f)
    val alpha = Animatable(0f)
    var expandJob: Job? = null
    var alphaJob: Job? = null
    var released: Boolean = false
}

private class SmoothRippleNode(
    var interactionSource: InteractionSource,
    var glowColor: Color,
    var maxAlpha: Float,
    var clipShape: Shape?,
    var enabled: Boolean
) : Modifier.Node(), DrawModifierNode {
    private val waves = mutableListOf<RippleWave>()
    private var collectJob: Job? = null

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        stopAll()
    }

    fun update(
        interactionSource: InteractionSource,
        glowColor: Color,
        maxAlpha: Float,
        clipShape: Shape?,
        enabled: Boolean
    ) {
        val sourceChanged = this.interactionSource != interactionSource
        this.interactionSource = interactionSource
        this.glowColor = glowColor
        this.maxAlpha = maxAlpha
        this.clipShape = clipShape
        this.enabled = enabled
        if (sourceChanged && isAttached) {
            stopAll()
            startCollecting()
        } else if (!enabled && waves.isNotEmpty()) {
            clearWaves()
        }
        invalidateDraw()
    }

    private fun startCollecting() {
        collectJob?.cancel()
        clearWaves()
        collectJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        if (enabled) startWave(interaction)
                    }
                    is PressInteraction.Release -> finishWave(interaction.press)
                    is PressInteraction.Cancel -> finishWave(interaction.press)
                }
            }
        }
    }

    private fun startWave(press: PressInteraction.Press) {
        // Keep wave list bounded during very rapid tapping
        while (waves.size >= 4) {
            val oldest = waves.removeAt(0)
            oldest.expandJob?.cancel()
            oldest.alphaJob?.cancel()
        }
        val wave = RippleWave(
            press = press,
            origin = press.pressPosition,
            startedAtMs = System.currentTimeMillis()
        )
        waves.add(wave)
        wave.expandJob = coroutineScope.launch {
            wave.radiusProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(SmoothMotion.RIPPLE_EXPAND_MS, easing = SmoothMotion.EaseOut)
            ) {
                invalidateDraw()
            }
            invalidateDraw()
        }
        wave.alphaJob = coroutineScope.launch {
            wave.alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(SmoothMotion.RIPPLE_FADE_IN_MS, easing = FastOutSlowInEasing)
            ) {
                invalidateDraw()
            }
            invalidateDraw()
        }
    }

    private fun finishWave(press: PressInteraction.Press) {
        val wave = waves.lastOrNull { it.press == press && !it.released }
            ?: waves.lastOrNull { !it.released }
            ?: return
        wave.released = true
        wave.alphaJob?.cancel()
        wave.alphaJob = coroutineScope.launch {
            // Allow even a very quick tap to blossom smoothly before fading out
            val elapsed = System.currentTimeMillis() - wave.startedAtMs
            val holdRemaining = SmoothMotion.RIPPLE_MIN_HOLD_MS - elapsed
            if (holdRemaining > 0L) {
                if (wave.alpha.value < 0.85f) {
                    wave.alpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(holdRemaining.toInt().coerceAtLeast(32), easing = FastOutSlowInEasing)
                    ) {
                        invalidateDraw()
                    }
                } else {
                    delay(holdRemaining)
                }
            }
            wave.alpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(SmoothMotion.RIPPLE_FADE_OUT_MS, easing = SmoothMotion.EaseOut)
            ) {
                invalidateDraw()
            }
            wave.expandJob?.cancel()
            waves.remove(wave)
            invalidateDraw()
        }
    }

    private fun clearWaves() {
        waves.forEach {
            it.expandJob?.cancel()
            it.alphaJob?.cancel()
        }
        waves.clear()
        invalidateDraw()
    }

    private fun stopAll() {
        collectJob?.cancel()
        collectJob = null
        clearWaves()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (waves.isEmpty()) return

        val drawWaves: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
            for (i in waves.indices) {
                val wave = waves[i]
                val a = wave.alpha.value
                if (a <= 0.001f) continue
                val cx = wave.origin.x.coerceIn(0f, size.width)
                val cy = wave.origin.y.coerceIn(0f, size.height)
                val center = Offset(cx, cy)
                val maxDistX = max(cx, size.width - cx)
                val maxDistY = max(cy, size.height - cy)
                val maxRadius = hypot(maxDistX, maxDistY) * 1.18f
                val r = (maxRadius * (0.14f + 0.86f * wave.radiusProgress.value)).coerceAtLeast(1f)
                val peakAlpha = maxAlpha * a
                val peak = glowColor.copy(alpha = peakAlpha)
                val brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to peak,
                        0.60f to glowColor.copy(alpha = peakAlpha * 0.86f),
                        0.84f to glowColor.copy(alpha = peakAlpha * 0.34f),
                        1f to Color.Transparent
                    ),
                    center = center,
                    radius = r
                )
                drawCircle(brush = brush, radius = r, center = center)
            }
        }

        val shape = clipShape
        if (shape != null) {
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = Path().apply { addOutline(outline) }
            clipPath(path) { drawWaves() }
        } else {
            clipRect { drawWaves() }
        }
    }
}

private data class SmoothRippleSurfaceElement(
    val interactionSource: InteractionSource,
    val glowColor: Color,
    val maxAlpha: Float,
    val shape: Shape,
    val enabled: Boolean
) : ModifierNodeElement<SmoothRippleNode>() {
    override fun create() = SmoothRippleNode(
        interactionSource = interactionSource,
        glowColor = glowColor,
        maxAlpha = maxAlpha,
        clipShape = shape,
        enabled = enabled
    )

    override fun update(node: SmoothRippleNode) {
        node.update(
            interactionSource = interactionSource,
            glowColor = glowColor,
            maxAlpha = maxAlpha,
            clipShape = shape,
            enabled = enabled
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "smoothPressSurface"
        properties["shape"] = shape
        properties["enabled"] = enabled
    }
}

@Composable
internal fun rememberSmoothIndication(accent: Boolean = false): SmoothGlowIndication {
    val theme = LocalAppTheme.current
    val color = if (accent) Color(theme.accent) else Color(theme.foreground)
    val alpha = if (accent) SmoothMotion.GLOW_ALPHA_ACCENT else SmoothMotion.GLOW_ALPHA_NEUTRAL
    return remember(color, alpha) { SmoothGlowIndication(color, alpha) }
}

internal fun Modifier.smoothPressSurface(
    interactionSource: InteractionSource,
    shape: Shape,
    accent: Boolean = false,
    enabled: Boolean = true
): Modifier = composed {
    val theme = LocalAppTheme.current
    val glowColor = if (accent) Color(theme.accent) else Color(theme.foreground)
    val maxAlpha = if (accent) SmoothMotion.GLOW_ALPHA_ACCENT else SmoothMotion.GLOW_ALPHA_NEUTRAL
    this.then(
        SmoothRippleSurfaceElement(
            interactionSource = interactionSource,
            glowColor = glowColor,
            maxAlpha = maxAlpha,
            shape = shape,
            enabled = enabled
        )
    )
}

@Composable
internal fun SingSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    width: Dp = 48.dp,
    height: Dp = 28.dp,
    enabled: Boolean = true
) {
    val theme = LocalAppTheme.current
    val trackColor by animateColorAsState(
        targetValue = if (checked) Color(theme.accent) else Color(theme.border),
        animationSpec = SmoothMotion.colorSpec(),
        label = "singSwitchTrack"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) Color(theme.background) else Color(theme.muted),
        animationSpec = SmoothMotion.colorSpec(),
        label = "singSwitchThumb"
    )
    val thumbProgress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = SmoothMotion.floatSpec(),
        label = "singSwitchThumbPos"
    )
    val padding = 4.dp
    val thumbSize = (height - padding * 2).coerceAtLeast(16.dp)
    val travel = (width - padding * 2 - thumbSize).coerceAtLeast(0.dp)
    val interactionSource = remember { MutableInteractionSource() }

    val pill: @Composable (Modifier) -> Unit = { pillMod ->
        Box(
            modifier = pillMod
                .size(width = width, height = height)
                .alpha(if (enabled) 1f else 0.42f)
                .clip(CircleShape)
                .background(trackColor)
                .padding(padding),
            contentAlignment = Alignment.CenterStart
        ) {
            Spacer(
                modifier = Modifier
                    .offset(x = travel * thumbProgress)
                    .size(thumbSize)
                    .background(thumbColor, CircleShape)
            )
        }
    }

    if (onCheckedChange != null) {
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = width + 4.dp, minHeight = 44.dp)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    interactionSource = interactionSource,
                    indication = null,
                    onValueChange = onCheckedChange
                ),
            contentAlignment = Alignment.Center
        ) {
            pill(
                Modifier.smoothPressSurface(
                    interactionSource = interactionSource,
                    shape = CircleShape,
                    accent = checked,
                    enabled = enabled
                )
            )
        }
    } else {
        pill(modifier)
    }
}

@Composable
internal fun SmoothIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        modifier = modifier.smoothPressSurface(
            interactionSource = interactionSource,
            shape = CircleShape,
            accent = accent,
            enabled = enabled
        ),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
internal fun SmoothFilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    accent: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.filledIconButtonColors(),
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    FilledIconButton(
        onClick = onClick,
        modifier = modifier.smoothPressSurface(
            interactionSource = interactionSource,
            shape = shape,
            accent = accent,
            enabled = enabled
        ),
        enabled = enabled,
        shape = shape,
        colors = colors,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
internal fun SmoothButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    accent: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Button(
            onClick = onClick,
            modifier = modifier.smoothPressSurface(
                interactionSource = interactionSource,
                shape = shape,
                accent = accent,
                enabled = enabled
            ),
            enabled = enabled,
            shape = shape,
            colors = colors,
            elevation = elevation,
            border = border,
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content
        )
    }
}

@Composable
internal fun SmoothOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    accent: Boolean = false,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.smoothPressSurface(
                interactionSource = interactionSource,
                shape = shape,
                accent = accent,
                enabled = enabled
            ),
            enabled = enabled,
            shape = shape,
            colors = colors,
            border = border,
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content
        )
    }
}

@Composable
internal fun SmoothTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    accent: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        TextButton(
            onClick = onClick,
            modifier = modifier.smoothPressSurface(
                interactionSource = interactionSource,
                shape = shape,
                accent = accent,
                enabled = enabled
            ),
            enabled = enabled,
            shape = shape,
            colors = colors,
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content
        )
    }
}
