package com.singalarm.ui

import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import com.singalarm.R
import com.singalarm.ui.onboarding.LocalOnboardingRegistry
import com.singalarm.ui.onboarding.OnboardingCatalog
import com.singalarm.ui.onboarding.onboardingTarget
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

internal enum class ClockHand { HOUR, MINUTE }

internal data class ClockHandPalette(
    val hour: Color,
    val minute: Color,
    val second: Color,
    val centerDot: Color,
    val numMuted: Color,
    val tickMuted: Color,
    val glowMul: Float
)

internal fun clockHandPalette(theme: AppTheme): ClockHandPalette = when (theme) {
    AppTheme.Midnight -> ClockHandPalette(
        hour = Color(0xFF45E0B5),
        minute = Color(0xFF48C6F0),
        second = Color(0xFFAEFCF0),
        centerDot = Color(0xFFE6FFFB),
        numMuted = Color(0xFF7F9096),
        tickMuted = Color(0xFF4C5C62),
        glowMul = 1.0f
    )
    AppTheme.Graphite -> ClockHandPalette(
        hour = Color(0xFFAFF1DF),
        minute = Color(0xFF82CBE6),
        second = Color(0xFFD9F0EA),
        centerDot = Color(0xFFF2F7F5),
        numMuted = Color(0xFF8C9C99),
        tickMuted = Color(0xFF52615F),
        glowMul = 0.72f
    )
}

internal fun shortestAngleDiffDeg(a: Float, b: Float): Float {
    val d = abs(a - b) % 360f
    return if (d > 180f) 360f - d else d
}

internal fun lerpAngleDeg(current: Float, target: Float, factor: Float): Float {
    val delta = ((target - current + 540f) % 360f) - 180f
    return (current + delta * factor + 360f) % 360f
}

internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun hourTargetAngleDeg(hour24: Int, minute: Int, alignedToInteger: Boolean): Float {
    val h12 = ((hour24 % 12) + 12) % 12
    return if (alignedToInteger) h12 * 30f else (h12 + minute / 60f) * 30f
}

internal fun minuteTargetAngleDeg(minute: Int): Float = (((minute % 60) + 60) % 60) * 6f

internal fun angleToHour24(deg: Float, isPm: Boolean): Int {
    val norm = ((deg % 360f) + 360f) % 360f
    val h12 = (round(norm / 30f).toInt()) % 12
    return (if (isPm) 12 else 0) + h12
}

internal fun angleToMinute(deg: Float): Int {
    val norm = ((deg % 360f) + 360f) % 360f
    return (round(norm / 6f).toInt()) % 60
}

internal fun toggleAmPmHour(hour24: Int, toPm: Boolean): Int {
    val h12 = ((hour24 % 12) + 12) % 12
    return (if (toPm) 12 else 0) + h12
}

internal fun pointToClockAngleDeg(px: Float, py: Float, cx: Float, cy: Float): Float {
    val rad = atan2((py - cy).toDouble(), (px - cx).toDouble())
    var deg = Math.toDegrees(rad).toFloat() + 90f
    if (deg < 0f) deg += 360f
    return deg % 360f
}

internal fun distanceToSegment(
    px: Float, py: Float,
    x1: Float, y1: Float,
    x2: Float, y2: Float
): Float {
    val dx = x2 - x1
    val dy = y2 - y1
    val lenSq = dx * dx + dy * dy
    val t = if (lenSq == 0f) 0f else (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
    return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
}

internal fun hitTestClockHand(
    px: Float, py: Float,
    cx: Float, cy: Float,
    hourDeg: Float, minuteDeg: Float,
    hourLen: Float, minuteLen: Float,
    threshold: Float,
    overlapBias: Float
): ClockHand? {
    val hRad = Math.toRadians((hourDeg - 90f).toDouble())
    val mRad = Math.toRadians((minuteDeg - 90f).toDouble())
    val dHour = distanceToSegment(
        px, py, cx, cy,
        cx + cos(hRad).toFloat() * hourLen,
        cy + sin(hRad).toFloat() * hourLen
    )
    val dMin = distanceToSegment(
        px, py, cx, cy,
        cx + cos(mRad).toFloat() * minuteLen,
        cy + sin(mRad).toFloat() * minuteLen
    )
    val hitHour = dHour <= threshold
    val hitMin = dMin <= threshold
    if (!hitHour && !hitMin) return null
    if (hitHour && hitMin) {
        if (abs(dMin - dHour) <= overlapBias) return ClockHand.MINUTE
        return if (dMin < dHour) ClockHand.MINUTE else ClockHand.HOUR
    }
    return if (hitMin) ClockHand.MINUTE else ClockHand.HOUR
}

@Composable
internal fun ClockHandPicker(
    hour: Int,
    minute: Int,
    onTimeChange: (hour: Int, minute: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalAppTheme.current
    val palette = remember(theme) { clockHandPalette(theme) }
    val accent = Color(theme.accent)
    val muted = Color(theme.muted)
    val foreground = Color(theme.foreground)
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val currentHour by rememberUpdatedState(hour)
    val currentMinute by rememberUpdatedState(minute)
    val notifyTime by rememberUpdatedState(onTimeChange)

    var activeHand by remember { mutableStateOf<ClockHand?>(null) }
    var draggingHand by remember { mutableStateOf<ClockHand?>(null) }
    var lockedHand by remember { mutableStateOf<ClockHand?>(null) }
    var dragAngleDeg by remember { mutableFloatStateOf(0f) }
    var hasMovedDuringDrag by remember { mutableStateOf(false) }

    // 帧循环平滑状态
    var displayHourDeg by remember { mutableFloatStateOf(hourTargetAngleDeg(hour, minute, false)) }
    var displayMinuteDeg by remember { mutableFloatStateOf(minuteTargetAngleDeg(minute)) }
    var displaySecondDeg by remember { mutableFloatStateOf(0f) }
    var hourDialAlpha by remember { mutableFloatStateOf(0f) }
    var minuteDialAlpha by remember { mutableFloatStateOf(0f) }
    var backdropAlpha by remember { mutableFloatStateOf(0f) }
    var coneDeg by remember { mutableFloatStateOf(displayHourDeg) }
    var lastBackdropHand by remember { mutableStateOf(ClockHand.HOUR) }
    var lastTickMs by remember { mutableLongStateOf(Long.MIN_VALUE) }

    fun emitTick() {
        val now = SystemClock.uptimeMillis()
        if (shouldEmitWheelTick(now, lastTickMs, minIntervalMs = 26L)) {
            WheelTickPlayer.play(view.context)
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            lastTickMs = now
        }
    }

    LaunchedEffect(view) {
        WheelTickPlayer.prepare(view.context)
    }

    // 松手后柔和延迟渐隐
    LaunchedEffect(draggingHand, lockedHand, activeHand) {
        if (draggingHand == null && lockedHand == null && activeHand != null) {
            delay(280L)
            activeHand = null
        }
    }

    // 60/120fps 帧率无关阻尼动画循环（实时秒针 + 指针平滑跟手/归位 + 背景与刻度渐显渐隐）
    LaunchedEffect(Unit) {
        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val dt = if (lastFrameNanos == 0L) 1f / 60f
                else ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastFrameNanos = frameNanos

                val nowMs = System.currentTimeMillis()
                val secInMin = (nowMs % 60_000L) / 1000f
                displaySecondDeg = secInMin * 6f

                val targetHour = if (draggingHand == ClockHand.HOUR && hasMovedDuringDrag) {
                    dragAngleDeg
                } else {
                    hourTargetAngleDeg(currentHour, currentMinute, alignedToInteger = activeHand == ClockHand.HOUR)
                }
                val targetMin = if (draggingHand == ClockHand.MINUTE && hasMovedDuringDrag) {
                    dragAngleDeg
                } else {
                    minuteTargetAngleDeg(currentMinute)
                }

                val hSpeed = if (draggingHand == ClockHand.HOUR) 26f else 10.5f
                val mSpeed = if (draggingHand == ClockHand.MINUTE) 30f else 12f
                displayHourDeg = lerpAngleDeg(displayHourDeg, targetHour, 1f - exp(-hSpeed * dt))
                displayMinuteDeg = lerpAngleDeg(displayMinuteDeg, targetMin, 1f - exp(-mSpeed * dt))

                val targetHAlpha = if (activeHand == ClockHand.HOUR) 1f else 0f
                val targetMAlpha = if (activeHand == ClockHand.MINUTE) 1f else 0f
                val targetBgAlpha = if (activeHand != null) 1f else 0f

                val hAlphaSpeed = if (targetHAlpha > hourDialAlpha) 11f else 6f
                val mAlphaSpeed = if (targetMAlpha > minuteDialAlpha) 11f else 6f
                val bgAlphaSpeed = if (targetBgAlpha > backdropAlpha) 10f else 5.5f

                hourDialAlpha += (targetHAlpha - hourDialAlpha) * (1f - exp(-hAlphaSpeed * dt))
                minuteDialAlpha += (targetMAlpha - minuteDialAlpha) * (1f - exp(-mAlphaSpeed * dt))
                backdropAlpha += (targetBgAlpha - backdropAlpha) * (1f - exp(-bgAlphaSpeed * dt))

                if (hourDialAlpha < 0.002f) hourDialAlpha = 0f
                if (minuteDialAlpha < 0.002f) minuteDialAlpha = 0f
                if (backdropAlpha < 0.002f) backdropAlpha = 0f

                activeHand?.let { lastBackdropHand = it }
                val targetCone = if (lastBackdropHand == ClockHand.MINUTE) displayMinuteDeg else displayHourDeg
                coneDeg = lerpAngleDeg(coneDeg, targetCone, 1f - exp(-16f * dt))
            }
        }
    }

    val isPm = hour >= 12
    val onboardingRegistry = LocalOnboardingRegistry.current

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 上方分区：左侧 太阳/月亮无框图标，右侧 融入背景的 24h 数字
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.onboardingTarget(OnboardingCatalog.TARGET_EDITOR_AM_PM),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PeriodIconButton(
                    isSun = true,
                    active = !isPm,
                    activeColor = accent,
                    inactiveColor = muted,
                    description = stringResource(R.string.clock_am),
                    onClick = {
                        val next = toggleAmPmHour(currentHour, toPm = false)
                        if (next != currentHour) {
                            emitTick()
                            notifyTime(next, currentMinute)
                        }
                        onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_AM_PM)
                    }
                )
                PeriodIconButton(
                    isSun = false,
                    active = isPm,
                    activeColor = accent,
                    inactiveColor = muted,
                    description = stringResource(R.string.clock_pm),
                    onClick = {
                        val next = toggleAmPmHour(currentHour, toPm = true)
                        if (next != currentHour) {
                            emitTick()
                            notifyTime(next, currentMinute)
                        }
                        onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_AM_PM)
                    }
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                BlendedTimePart(
                    text = "%02d".format(hour),
                    active = activeHand == ClockHand.HOUR,
                    activeColor = palette.hour,
                    normalColor = foreground,
                    description = stringResource(R.string.clock_hour_cd, hour),
                    onClick = {
                        if (lockedHand == ClockHand.HOUR) {
                            lockedHand = null
                            activeHand = null
                        } else {
                            lockedHand = ClockHand.HOUR
                            activeHand = ClockHand.HOUR
                            emitTick()
                        }
                    }
                )
                Text(
                    text = ":",
                    color = muted.copy(alpha = 0.45f),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Light,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                BlendedTimePart(
                    text = "%02d".format(minute),
                    active = activeHand == ClockHand.MINUTE,
                    activeColor = palette.minute,
                    normalColor = foreground,
                    description = stringResource(R.string.clock_minute_cd, minute),
                    onClick = {
                        if (lockedHand == ClockHand.MINUTE) {
                            lockedHand = null
                            activeHand = null
                        } else {
                            lockedHand = ClockHand.MINUTE
                            activeHand = ClockHand.MINUTE
                            emitTick()
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // 中部三指针表盘
        val textPaint = remember {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
        }
        val boldTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val normalTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL) }

        val dialCd = stringResource(R.string.clock_dial_cd)
        Box(
            modifier = Modifier
                .size(256.dp)
                .onboardingTarget(OnboardingCatalog.TARGET_EDITOR_DIAL)
                .semantics { contentDescription = dialCd }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val scale = min(size.width, size.height) / 300f
                        val targetHand = lockedHand ?: hitTestClockHand(
                            px = down.position.x,
                            py = down.position.y,
                            cx = cx,
                            cy = cy,
                            hourDeg = displayHourDeg,
                            minuteDeg = displayMinuteDeg,
                            hourLen = 68f * scale,
                            minuteLen = 102f * scale,
                            threshold = 38f * scale,
                            overlapBias = 10f * scale
                        ) ?: return@awaitEachGesture

                        down.consume()
                        draggingHand = targetHand
                        activeHand = targetHand
                        hasMovedDuringDrag = false
                        dragAngleDeg = if (targetHand == ClockHand.HOUR) displayHourDeg else displayMinuteDeg

                        val downPos = down.position
                        fun applyAngle(pos: Offset) {
                            if (hypot(pos.x - cx, pos.y - cy) < 12f * scale) return
                            val deg = pointToClockAngleDeg(pos.x, pos.y, cx, cy)
                            dragAngleDeg = deg
                            if (targetHand == ClockHand.HOUR) {
                                val nextHour = angleToHour24(deg, currentHour >= 12)
                                if (nextHour != currentHour) {
                                    emitTick()
                                    notifyTime(nextHour, currentMinute)
                                }
                            } else {
                                val nextMin = angleToMinute(deg)
                                if (nextMin != currentMinute) {
                                    emitTick()
                                    notifyTime(currentHour, nextMin)
                                }
                            }
                        }

                        if (lockedHand != null && hypot(downPos.x - cx, downPos.y - cy) > 16f * scale) {
                            hasMovedDuringDrag = true
                            applyAngle(downPos)
                        }

                        var pointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull()
                                ?: break
                            pointerId = change.id
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            if (change.positionChanged()) {
                                change.consume()
                                if (!hasMovedDuringDrag &&
                                    hypot(change.position.x - downPos.x, change.position.y - downPos.y) > 4f * scale
                                ) {
                                    hasMovedDuringDrag = true
                                }
                                if (hasMovedDuringDrag) {
                                    applyAngle(change.position)
                                }
                            }
                        }

                        val moved = hasMovedDuringDrag
                        draggingHand = null
                        lockedHand = null
                        hasMovedDuringDrag = false
                        if (moved) {
                            onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_DIAL)
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val center = Offset(cx, cy)
                val scale = min(size.width, size.height) / 300f

                // 1. 触摸时丝滑渐显的无硬边柔光背景（整圆底晕 + 指针指向柔和径向光斑）
                if (backdropAlpha > 0f) {
                    val glowColor = if (lastBackdropHand == ClockHand.MINUTE) palette.minute else palette.hour
                    val alphaMul = backdropAlpha * palette.glowMul

                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to glowColor.copy(alpha = 0.12f * alphaMul),
                            0.65f to glowColor.copy(alpha = 0.045f * alphaMul),
                            1f to Color.Transparent,
                            center = center,
                            radius = 144f * scale
                        ),
                        radius = 144f * scale,
                        center = center
                    )

                    val coneRad = Math.toRadians((coneDeg - 90f).toDouble())
                    val spotCenter = Offset(
                        cx + cos(coneRad).toFloat() * (68f * scale),
                        cy + sin(coneRad).toFloat() * (68f * scale)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to glowColor.copy(alpha = 0.22f * alphaMul),
                            0.55f to glowColor.copy(alpha = 0.08f * alphaMul),
                            1f to Color.Transparent,
                            center = spotCenter,
                            radius = 96f * scale
                        ),
                        radius = 96f * scale,
                        center = spotCenter
                    )
                }

                // 2. 时针局部刻度：仅渐显靠近时针指向位置的周围 5 个数字
                if (hourDialAlpha > 0f) {
                    val dialR = 124f * scale
                    for (h in 1..12) {
                        val deg = (h % 12) * 30f
                        val diff = shortestAngleDiffDeg(deg, displayHourDeg)
                        val alpha = hourDialAlpha * smoothstep(76f, 8f, diff)
                        if (alpha > 0.01f) {
                            val focus = smoothstep(26f, 0f, diff)
                            val rad = Math.toRadians((deg - 90f).toDouble())
                            val x = cx + cos(rad).toFloat() * dialR
                            val y = cy + sin(rad).toFloat() * dialR
                            val color = if (focus > 0.55f) palette.hour else palette.numMuted
                            textPaint.color = color.copy(alpha = alpha).toArgb()
                            textPaint.textSize = (14f + focus * 4.8f) * scale
                            textPaint.typeface = if (focus > 0.55f) boldTypeface else normalTypeface
                            val fm = textPaint.fontMetrics
                            val baseline = y - (fm.ascent + fm.descent) / 2f
                            drawContext.canvas.nativeCanvas.drawText(h.toString(), x, baseline, textPaint)
                        }
                    }
                }

                // 3. 分针局部刻度：仅渐显周围 3 个 5 分钟区域（约 15 个点 + 落在其中的 5 分钟数字）
                if (minuteDialAlpha > 0f) {
                    val tickR = 114f * scale
                    val numR = 132f * scale
                    for (m in 0 until 60) {
                        val deg = m * 6f
                        val diff = shortestAngleDiffDeg(deg, displayMinuteDeg)
                        val alpha = minuteDialAlpha * smoothstep(52f, 6f, diff)
                        val isMajor = m % 5 == 0
                        if (alpha > 0.01f) {
                            val rad = Math.toRadians((deg - 90f).toDouble())
                            val x = cx + cos(rad).toFloat() * tickR
                            val y = cy + sin(rad).toFloat() * tickR
                            val isFocus = diff < 3.6f
                            val nearFocus = smoothstep(14f, 0f, diff)
                            val radius = ((if (isMajor) 2.2f else 1.35f) + nearFocus * 1.4f) * scale
                            val dotColor = when {
                                isFocus -> palette.minute
                                isMajor -> palette.numMuted
                                else -> palette.tickMuted
                            }
                            drawCircle(
                                color = dotColor.copy(alpha = alpha),
                                radius = radius,
                                center = Offset(x, y)
                            )
                        }

                        if (isMajor) {
                            val numAlpha = minuteDialAlpha * smoothstep(54f, 8f, diff)
                            if (numAlpha > 0.01f) {
                                val focus = smoothstep(15f, 0f, diff)
                                val rad = Math.toRadians((deg - 90f).toDouble())
                                val x = cx + cos(rad).toFloat() * numR
                                val y = cy + sin(rad).toFloat() * numR
                                val color = if (focus > 0.5f) palette.minute else palette.numMuted
                                textPaint.color = color.copy(alpha = numAlpha).toArgb()
                                textPaint.textSize = (12.5f + focus * 3.0f) * scale
                                textPaint.typeface = if (focus > 0.5f) boldTypeface else normalTypeface
                                val fm = textPaint.fontMetrics
                                val baseline = y - (fm.ascent + fm.descent) / 2f
                                drawContext.canvas.nativeCanvas.drawText("%02d".format(m), x, baseline, textPaint)
                            }
                        }
                    }
                }

                // 4. 三根无尾微光指针（激活一根时，另两根平滑淡化至约 45% 仍清晰可见）
                val hOp = (1f - minuteDialAlpha * 0.55f).coerceIn(0f, 1f)
                val mOp = (1f - hourDialAlpha * 0.55f).coerceIn(0f, 1f)
                val sOp = (0.90f - backdropAlpha * 0.45f).coerceIn(0f, 1f)

                drawGlowingHand(
                    center = center,
                    angleDeg = displaySecondDeg,
                    length = 112f * scale,
                    strokeWidth = 2.1f * scale,
                    color = palette.second,
                    alpha = sOp,
                    glowMul = palette.glowMul * 0.8f
                )
                drawGlowingHand(
                    center = center,
                    angleDeg = displayMinuteDeg,
                    length = 102f * scale,
                    strokeWidth = 3.8f * scale,
                    color = palette.minute,
                    alpha = mOp,
                    glowMul = palette.glowMul
                )
                drawGlowingHand(
                    center = center,
                    angleDeg = displayHourDeg,
                    length = 68f * scale,
                    strokeWidth = 5.2f * scale,
                    color = palette.hour,
                    alpha = hOp,
                    glowMul = palette.glowMul
                )

                // 5. 发光中心圆点
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to palette.centerDot.copy(alpha = 0.36f * palette.glowMul),
                        0.5f to palette.centerDot.copy(alpha = 0.12f * palette.glowMul),
                        1f to Color.Transparent,
                        center = center,
                        radius = 14f * scale
                    ),
                    radius = 14f * scale,
                    center = center
                )
                drawCircle(
                    color = palette.centerDot,
                    radius = 4.8f * scale,
                    center = center
                )
            }
        }
    }
}

private fun DrawScope.drawGlowingHand(
    center: Offset,
    angleDeg: Float,
    length: Float,
    strokeWidth: Float,
    color: Color,
    alpha: Float,
    glowMul: Float
) {
    val rad = Math.toRadians((angleDeg - 90f).toDouble())
    val end = Offset(
        center.x + cos(rad).toFloat() * length,
        center.y + sin(rad).toFloat() * length
    )
    // 外层柔和光晕
    drawLine(
        color = color.copy(alpha = 0.16f * alpha * glowMul),
        start = center,
        end = end,
        strokeWidth = strokeWidth * 2.9f,
        cap = StrokeCap.Round
    )
    // 中层微光
    drawLine(
        color = color.copy(alpha = 0.32f * alpha * glowMul),
        start = center,
        end = end,
        strokeWidth = strokeWidth * 1.75f,
        cap = StrokeCap.Round
    )
    // 核心实线
    drawLine(
        color = color.copy(alpha = alpha),
        start = center,
        end = end,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round
    )
}

@Composable
private fun PeriodIconButton(
    isSun: Boolean,
    active: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    description: String,
    onClick: () -> Unit
) {
    val iconColor by animateColorAsState(
        targetValue = if (active) activeColor else inactiveColor,
        animationSpec = tween(240),
        label = "periodColor"
    )
    val iconAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0.34f,
        animationSpec = tween(240),
        label = "periodAlpha"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (active) 0.24f else 0f,
        animationSpec = tween(240),
        label = "periodGlow"
    )

    val iconInteraction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .semantics {
                contentDescription = description
                selected = active
            }
            .clickable(
                interactionSource = iconInteraction,
                indication = rememberSmoothIndication(accent = active),
                role = Role.RadioButton,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(26.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            if (glowAlpha > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to activeColor.copy(alpha = glowAlpha),
                        1f to Color.Transparent,
                        center = c,
                        radius = size.minDimension * 0.65f
                    ),
                    radius = size.minDimension * 0.65f,
                    center = c
                )
            }
            val stroke = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val tint = iconColor.copy(alpha = iconAlpha)
            if (isSun) {
                val r = size.minDimension * 0.21f
                drawCircle(color = tint, radius = r, center = c, style = stroke)
                val inner = size.minDimension * 0.33f
                val outer = size.minDimension * 0.43f
                for (i in 0 until 8) {
                    val rad = Math.toRadians(i * 45.0)
                    drawLine(
                        color = tint,
                        start = Offset(c.x + cos(rad).toFloat() * inner, c.y + sin(rad).toFloat() * inner),
                        end = Offset(c.x + cos(rad).toFloat() * outer, c.y + sin(rad).toFloat() * outer),
                        strokeWidth = 1.75.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            } else {
                // 极简线条弯月
                val path = androidx.compose.ui.graphics.Path().apply {
                    val s = size.minDimension / 24f
                    moveTo(19.6f * s, 14.2f * s)
                    cubicTo(18.0f * s, 15.0f * s, 16.0f * s, 15.2f * s, 14.0f * s, 14.4f * s)
                    cubicTo(10.8f * s, 13.1f * s, 9.2f * s, 9.5f * s, 10.5f * s, 6.2f * s)
                    cubicTo(10.8f * s, 5.4f * s, 11.2f * s, 4.7f * s, 11.8f * s, 4.1f * s)
                    cubicTo(7.7f * s, 4.6f * s, 4.6f * s, 8.1f * s, 4.6f * s, 12.3f * s)
                    cubicTo(4.6f * s, 16.8f * s, 8.2f * s, 20.4f * s, 12.7f * s, 20.4f * s)
                    cubicTo(16.1f * s, 20.4f * s, 19.0f * s, 18.2f * s, 20.0f * s, 15.1f * s)
                    close()
                }
                drawPath(path = path, color = tint, style = stroke)
            }
        }
    }
}

@Composable
private fun BlendedTimePart(
    text: String,
    active: Boolean,
    activeColor: Color,
    normalColor: Color,
    description: String,
    onClick: () -> Unit
) {
    val textColor by animateColorAsState(
        targetValue = if (active) activeColor else normalColor.copy(alpha = 0.78f),
        animationSpec = tween(240),
        label = "timePartColor"
    )
    val bgAlpha by animateFloatAsState(
        targetValue = if (active) 0.08f else 0f,
        animationSpec = tween(240),
        label = "timePartBg"
    )
    val lineScale by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(240),
        label = "timePartLine"
    )

    val partInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .defaultMinSize(minWidth = 52.dp, minHeight = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(activeColor.copy(alpha = bgAlpha))
            .semantics {
                contentDescription = description
                selected = active
            }
            .clickable(
                interactionSource = partInteraction,
                indication = rememberSmoothIndication(accent = active),
                onClick = onClick
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            color = textColor,
            style = TextStyle(
                fontSize = 30.sp,
                fontWeight = FontWeight.Normal,
                fontFeatureSettings = "tnum"
            )
        )
        Spacer(Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .width(18.dp * lineScale)
                .height(2.dp)
                .alpha(lineScale)
                .clip(RoundedCornerShape(1.dp))
                .background(activeColor)
        )
    }
}
