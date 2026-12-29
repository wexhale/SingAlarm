package com.singalarm.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singalarm.R
import com.singalarm.data.Prefs
import com.singalarm.system.SingingSettings
import com.singalarm.ui.onboarding.OnboardingCatalog
import com.singalarm.ui.onboarding.onboardingTarget
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

internal object RecognitionParamsMath {
    val durationSnapPoints = listOf(10, 30, 60)
    val pitchScalePoints = listOf(0, 30, 60, 100)

    fun formatDurationLabel(seconds: Int): String =
        "${seconds.coerceIn(SettingsRanges.durationSeconds)} 秒"

    fun formatDurationLabel(context: Context, seconds: Int): String =
        context.getString(R.string.duration_seconds, seconds.coerceIn(SettingsRanges.durationSeconds))

    fun formatVolumeLabel(volume: Int): String {
        val clamped = volume.coerceIn(SettingsRanges.percent)
        return if (clamped == 0) "最低" else "$clamped%"
    }

    fun formatVolumeLabel(context: Context, volume: Int): String {
        val clamped = volume.coerceIn(SettingsRanges.percent)
        return if (clamped == 0) context.getString(R.string.recognition_volume_min) else "$clamped%"
    }

    fun snapDurationSeconds(raw: Float): Int {
        var value = raw.coerceIn(
            SettingsRanges.durationSeconds.first.toFloat(),
            SettingsRanges.durationSeconds.last.toFloat()
        )
        for (snap in durationSnapPoints) {
            if (abs(value - snap) < 1.2f) {
                value = snap.toFloat()
                break
            }
        }
        return value.roundToInt().coerceIn(SettingsRanges.durationSeconds)
    }

    @StringRes
    fun pitchModeLabelRes(pitch: Int): Int = when (pitch.coerceIn(SettingsRanges.percent)) {
        0 -> R.string.recognition_pitch_mode_0
        in 1..30 -> R.string.recognition_pitch_mode_loose
        in 31..60 -> R.string.recognition_pitch_mode_standard
        100 -> R.string.recognition_pitch_mode_challenge
        else -> R.string.recognition_pitch_mode_strict
    }

    fun pitchModeLabel(pitch: Int): String = when (pitch.coerceIn(SettingsRanges.percent)) {
        0 -> "仅看音量 · 不限音调"
        in 1..30 -> "宽松 · 允许八度"
        in 31..60 -> "标准 · 允许八度"
        100 -> "挑战 · 原曲音高"
        else -> "严格 · 需原八度"
    }

    @StringRes
    fun pitchModeDetailRes(pitch: Int): Int = when (pitch.coerceIn(SettingsRanges.percent)) {
        0 -> R.string.recognition_pitch_detail_0
        in 1..30 -> R.string.recognition_pitch_detail_loose
        in 31..60 -> R.string.recognition_pitch_detail_standard
        100 -> R.string.recognition_pitch_detail_challenge
        else -> R.string.recognition_pitch_detail_strict
    }

    fun pitchModeDetail(pitch: Int): String = when (pitch.coerceIn(SettingsRanges.percent)) {
        0 -> "只看音量。说话、拍手都可以累计达标时长。"
        in 1..30 -> "宽松模式，跟着大致旋律哼唱即可累计时长。"
        in 31..60 -> "标准模式，跟上主旋律即可，允许高或低一个八度。"
        100 -> "挑战模式，按原曲音高准确跟唱。"
        else -> "严格模式，音准要求更高，需更多音符唱在原八度。"
    }

    fun pitchBandHalfDp(pitch: Int): Float {
        val p = pitch.coerceIn(SettingsRanges.percent)
        if (p <= 0) return 22f
        val t = ((p - 1) / 99f).coerceIn(0f, 1f)
        return 18.5f * (1f - t * 0.816f).pow(1.05f)
    }

    fun pitchOctaveAlpha(pitch: Int): Float {
        val p = pitch.coerceIn(SettingsRanges.percent)
        return when {
            p <= 0 -> 0f
            p <= 48 -> 1f
            p >= 64 -> 0f
            else -> 1f - (p - 48f) / 16f
        }
    }

    fun melodyOffsetDp(u: Float): Float {
        val step = floor(u / 0.9f).toInt()
        val frac = u / 0.9f - step
        fun note(k: Int): Float =
            (sin(k * 2.3f) * 2f + cos(k * 1.1f) * 1.5f).roundToInt() * 4.8f
        val a = note(step)
        val b = note(step + 1)
        val s = if (frac < 0.8f) 0f else (frac - 0.8f) / 0.2f
        return a + (b - a) * (s * s * (3f - 2f * s))
    }
}

private enum class RecognitionTipCard { DURATION, VOLUME, PITCH }
private enum class ParamStatus { IDLE, PASS, WARN }
private data class PitchTrailPoint(val yDp: Float, val pass: Boolean)

@Composable
internal fun RecognitionParamsSection(
    prefs: SharedPreferences,
    snapshot: SingingSettings
) {
    val ctx = LocalContext.current
    val theme = LocalAppTheme.current
    val accent = Color(theme.accent)
    val warn = Color(theme.pending)
    val muted = Color(theme.muted)
    val surface = Color(theme.card)
    val outline = Color(theme.border)
    val foreground = Color(theme.foreground)
    val onAccent = Color(theme.background)
    val offTrack = remember(theme) {
        Color(theme.border).copy(alpha = 0.72f)
    }

    var duration by remember {
        mutableIntStateOf(prefs.getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds))
    }
    var volume by remember {
        mutableIntStateOf(snapshot.volume.coerceIn(SettingsRanges.percent))
    }
    var pitch by remember {
        mutableIntStateOf(snapshot.pitch.coerceIn(SettingsRanges.percent))
    }
    var expandedTip by remember { mutableStateOf<RecognitionTipCard?>(null) }

    LaunchedEffect(ctx) {
        WheelTickPlayer.prepare(ctx)
    }

    fun toggleTip(card: RecognitionTipCard) {
        expandedTip = if (expandedTip == card) null else card
        WheelTickPlayer.playSelect(ctx)
    }

    fun saveInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
        Prefs.mirrorSettings(ctx)
    }

    // 统一驱动动态示意帧循环（不占用麦克风，拖动参数实时联动视觉反馈）
    var animTime by remember { mutableFloatStateOf(0f) }
    var micLevel by remember { mutableFloatStateOf(0.14f) }
    var micPeak by remember { mutableFloatStateOf(0.14f) }
    var smoothBandDp by remember { mutableFloatStateOf(RecognitionParamsMath.pitchBandHalfDp(pitch)) }
    var smoothZeroAlpha by remember { mutableFloatStateOf(if (pitch == 0) 1f else 0f) }
    var smoothOctAlpha by remember { mutableFloatStateOf(RecognitionParamsMath.pitchOctaveAlpha(pitch)) }
    var voiceInside by remember { mutableStateOf(true) }
    var voiceYDp by remember { mutableFloatStateOf(63f) }
    val trail = remember { mutableStateListOf<PitchTrailPoint>() }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        var nextBurst = 0f
        var micTarget = 0.28f
        var voiceOff = 0f
        var voiceOct = 0f
        var octTimer = 1.8f
        val octDp = 36f
        val canvasCenterDp = 63f

        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 0.016f
                else ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = now
                animTime += dt

                // 模拟麦克风实时音量起伏
                nextBurst -= dt
                if (nextBurst < 0f) {
                    micTarget = if (Random.nextFloat() < 0.24f) 0.04f else 0.14f + Random.nextFloat() * 0.76f
                    nextBurst = 0.26f + Random.nextFloat() * 0.58f
                }
                val lerpRate = if (micTarget > micLevel) 13f else 5f
                micLevel = (micLevel + (micTarget + sin(animTime * 22f) * 0.028f - micLevel) * min(1f, dt * lerpRate))
                    .coerceIn(0f, 1f)
                micPeak = max(micPeak - 0.24f * dt, micLevel)

                // 音调容差与八度通道平滑过渡
                val isZero = pitch == 0
                smoothZeroAlpha += ((if (isZero) 1f else 0f) - smoothZeroAlpha) * min(1f, dt * 8f)
                smoothBandDp += (RecognitionParamsMath.pitchBandHalfDp(pitch) - smoothBandDp) * min(1f, dt * 9f)
                smoothOctAlpha += (RecognitionParamsMath.pitchOctaveAlpha(pitch) - smoothOctAlpha) * min(1f, dt * 8f)

                // 模拟人声相对主旋律的波动与偶发八度跳变
                val targetOff = sin(animTime * 1.35f) * 7.2f + sin(animTime * 3.5f) * 4.1f
                voiceOff += (targetOff - voiceOff) * min(1f, dt * 3.2f)
                octTimer -= dt
                if (octTimer < 0f) {
                    voiceOct = if (Random.nextFloat() < 0.34f) {
                        if (Random.nextBoolean()) -octDp else octDp
                    } else 0f
                    octTimer = 1.6f + Random.nextFloat() * 2.1f
                }
                val headMelody = canvasCenterDp - RecognitionParamsMath.melodyOffsetDp(animTime * 0.88f)
                val vy = (headMelody + voiceOff + voiceOct).coerceIn(10f, 116f)
                val inside = isZero || (abs(voiceOff) <= smoothBandDp + 1.8f && (voiceOct == 0f || pitch <= 60))
                voiceYDp = vy
                voiceInside = inside
                trail.add(PitchTrailPoint(vy, inside))
                if (trail.size > 72) {
                    trail.removeAt(0)
                }
            }
        }
    }

    val volumePassing = if (volume == 0) micLevel >= 0.08f else micLevel >= volume / 100f

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. 默认跟唱时长
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_RECOGNITION_DURATION)) {
            RecognitionVisualCard(
                passing = false,
                accent = accent,
                surface = surface,
                outline = outline
            ) {
            ParamCardHeader(
                icon = SingAlarmIcons.Timer,
                title = stringResource(R.string.recognition_duration_title),
                accent = accent,
                muted = muted,
                foreground = foreground,
                tipOpen = expandedTip == RecognitionTipCard.DURATION,
                onToggleTip = { toggleTip(RecognitionTipCard.DURATION) },
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        DurationMiniRing(
                            progress = (duration - SettingsRanges.durationSeconds.first).toFloat() /
                                (SettingsRanges.durationSeconds.last - SettingsRanges.durationSeconds.first),
                            accent = accent,
                            track = offTrack
                        )
                        Text(
                            text = RecognitionParamsMath.formatDurationLabel(ctx, duration),
                            color = accent,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            )
            TipBanner(
                visible = expandedTip == RecognitionTipCard.DURATION,
                text = stringResource(R.string.recognition_duration_tip),
                outline = outline,
                muted = muted,
                foreground = foreground
            )
            DurationWaveformSlider(
                seconds = duration,
                animTime = animTime,
                accent = accent,
                offTrack = offTrack,
                outline = outline,
                foreground = foreground,
                onSecondsChange = { next ->
                    if (next != duration) {
                        duration = next
                        saveInt("duration", next)
                    }
                }
            )
            }
        }

        // 2. 音量
        RecognitionVisualCard(
            passing = volumePassing,
            accent = accent,
            surface = surface,
            outline = outline
        ) {
            ParamCardHeader(
                icon = SingAlarmIcons.Mic,
                title = stringResource(R.string.recognition_volume_title),
                accent = accent,
                muted = muted,
                foreground = foreground,
                tipOpen = expandedTip == RecognitionTipCard.VOLUME,
                onToggleTip = { toggleTip(RecognitionTipCard.VOLUME) },
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = RecognitionParamsMath.formatVolumeLabel(ctx, volume),
                            color = accent,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        StatusBadge(
                            status = if (volumePassing) ParamStatus.PASS else ParamStatus.IDLE,
                            accent = accent,
                            warn = warn,
                            outline = outline,
                            onAccent = onAccent
                        )
                    }
                }
            )
            TipBanner(
                visible = expandedTip == RecognitionTipCard.VOLUME,
                text = stringResource(if (volume == 0) R.string.recognition_volume_tip_min else R.string.recognition_volume_tip_normal),
                outline = outline,
                muted = muted,
                foreground = foreground
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = SingAlarmIcons.VolumeDown,
                    contentDescription = null,
                    modifier = Modifier.size(SingAlarmIconSize.Medium),
                    tint = NormalIconTint
                )
                VolumeWedgeSlider(
                    modifier = Modifier.weight(1f),
                    volume = volume,
                    micLevel = micLevel,
                    micPeak = micPeak,
                    passing = volumePassing,
                    accent = accent,
                    offTrack = offTrack,
                    muted = muted,
                    foreground = foreground,
                    onVolumeChange = { next ->
                        if (next != volume) {
                            volume = next
                            saveInt(SingingSettings.VOLUME, next)
                        }
                    }
                )
                Icon(
                    imageVector = SingAlarmIcons.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(SingAlarmIconSize.Medium),
                    tint = NormalIconTint
                )
            }
        }

        // 3. 音调（0%–100% 连续微调）
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_RECOGNITION_PITCH)) {
        RecognitionVisualCard(
            passing = voiceInside,
            accent = accent,
            surface = surface,
            outline = outline
        ) {
            ParamCardHeader(
                icon = SingAlarmIcons.MusicNote,
                title = stringResource(R.string.recognition_pitch_title),
                accent = accent,
                muted = muted,
                foreground = foreground,
                tipOpen = expandedTip == RecognitionTipCard.PITCH,
                onToggleTip = { toggleTip(RecognitionTipCard.PITCH) },
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = "$pitch%",
                            color = accent,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        StatusBadge(
                            status = if (voiceInside) ParamStatus.PASS else ParamStatus.WARN,
                            accent = accent,
                            warn = warn,
                            outline = outline,
                            onAccent = onAccent
                        )
                    }
                }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    text = stringResource(RecognitionParamsMath.pitchModeLabelRes(pitch)),
                    color = muted,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp
                )
            }
            TipBanner(
                visible = expandedTip == RecognitionTipCard.PITCH,
                text = "${stringResource(RecognitionParamsMath.pitchModeDetailRes(pitch))} ${stringResource(R.string.recognition_pitch_tip_suffix)}",
                outline = outline,
                muted = muted,
                foreground = foreground
            )
            PitchToleranceCanvas(
                animTime = animTime,
                bandHalfDp = smoothBandDp,
                zeroAlpha = smoothZeroAlpha,
                octAlpha = smoothOctAlpha,
                voiceYDp = voiceYDp,
                voiceInside = voiceInside,
                trail = trail,
                accent = accent,
                warn = warn,
                muted = muted,
                foreground = foreground
            )
            Spacer(Modifier.height(8.dp))
            PitchFineTuneSlider(
                pitch = pitch,
                accent = accent,
                offTrack = offTrack,
                outline = outline,
                muted = muted,
                foreground = foreground,
                onPitchChange = { next ->
                    if (next != pitch) {
                        pitch = next
                        saveInt(SingingSettings.PITCH, next)
                    }
                }
            )
        }
        }
    }
}

@Composable
private fun RecognitionVisualCard(
    passing: Boolean,
    accent: Color,
    surface: Color,
    outline: Color,
    content: @Composable () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (passing) accent.copy(alpha = 0.52f) else outline,
        animationSpec = SmoothMotion.colorSpec(),
        label = "recognition_card_border"
    )
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surface)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        content()
    }
}

@Composable
private fun ParamCardHeader(
    icon: ImageVector,
    title: String,
    accent: Color,
    muted: Color,
    foreground: Color,
    tipOpen: Boolean,
    onToggleTip: () -> Unit,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(SingAlarmIconSize.Medium),
                tint = accent
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = title,
                modifier = Modifier.weight(1f, fill = false),
                color = foreground,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(4.dp))
            val tipCd = stringResource(R.string.recognition_tip_cd, title)
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleTip)
                    .semantics { contentDescription = tipCd },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = SingAlarmIcons.Info,
                    contentDescription = null,
                    modifier = Modifier.size(SingAlarmIconSize.Medium),
                    tint = if (tipOpen) accent else muted.copy(alpha = 0.72f)
                )
            }
        }
        trailing()
    }
}

@Composable
private fun TipBanner(
    visible: Boolean,
    text: String,
    outline: Color,
    muted: Color,
    foreground: Color
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(SmoothMotion.floatSpec()) + expandVertically(),
        exit = fadeOut(SmoothMotion.floatSpec()) + shrinkVertically()
    ) {
        Text(
            text = text,
            color = foreground.copy(alpha = 0.9f),
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(outline.copy(alpha = 0.45f))
                .border(1.dp, muted.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                .padding(horizontal = 11.dp, vertical = 8.dp)
        )
    }
}

@Composable
internal fun DurationMiniRing(progress: Float, accent: Color, track: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val stroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
        drawArc(
            color = track,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = stroke
        )
        drawArc(
            color = accent,
            startAngle = -90f,
            sweepAngle = 360f * progress.coerceIn(0f, 1f),
            useCenter = false,
            style = stroke
        )
    }
}

@Composable
private fun StatusBadge(
    status: ParamStatus,
    accent: Color,
    warn: Color,
    outline: Color,
    onAccent: Color
) {
    val bg by animateColorAsState(
        targetValue = when (status) {
            ParamStatus.PASS -> accent
            ParamStatus.WARN -> warn.copy(alpha = 0.92f)
            ParamStatus.IDLE -> Color.Transparent
        },
        animationSpec = SmoothMotion.colorSpec(),
        label = "param_status_bg"
    )
    val border by animateColorAsState(
        targetValue = when (status) {
            ParamStatus.PASS -> accent
            ParamStatus.WARN -> warn
            ParamStatus.IDLE -> outline
        },
        animationSpec = SmoothMotion.colorSpec(),
        label = "param_status_border"
    )
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.6.dp, border, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        when (status) {
            ParamStatus.PASS -> Icon(
                imageVector = SingAlarmIcons.Check,
                contentDescription = stringResource(R.string.recognition_status_pass_cd),
                modifier = Modifier.size(15.dp),
                tint = onAccent
            )
            ParamStatus.WARN -> Icon(
                imageVector = SingAlarmIcons.PriorityHigh,
                contentDescription = stringResource(R.string.recognition_status_warn_cd),
                modifier = Modifier.size(14.dp),
                tint = onAccent
            )
            ParamStatus.IDLE -> Unit
        }
    }
}

private fun DrawScope.drawSliderThumb(cx: Float, cy: Float, accent: Color, foreground: Color) {
    drawCircle(color = accent.copy(alpha = 0.18f), radius = 14.5.dp.toPx(), center = Offset(cx, cy))
    drawCircle(color = foreground, radius = 9.5.dp.toPx(), center = Offset(cx, cy))
    drawCircle(
        color = accent,
        radius = 9.5.dp.toPx(),
        center = Offset(cx, cy),
        style = Stroke(width = 3.dp.toPx())
    )
}

@Composable
internal fun DurationWaveformSlider(
    seconds: Int,
    animTime: Float,
    accent: Color,
    offTrack: Color,
    outline: Color,
    foreground: Color,
    onSecondsChange: (Int) -> Unit,
    onInteractionEnd: () -> Unit = {},
    enabled: Boolean = true,
    contentDescription: String = stringResource(R.string.recognition_duration_title)
) {
    val ctx = LocalContext.current
    val durationStateText = RecognitionParamsMath.formatDurationLabel(ctx, seconds)
    val currentSeconds = rememberUpdatedState(seconds)
    val currentOnChange = rememberUpdatedState(onSecondsChange)
    val currentOnEnd = rememberUpdatedState(onInteractionEnd)
    var lastSfxMs by remember { mutableLongStateOf(Long.MIN_VALUE) }
    LaunchedEffect(ctx) { WheelTickPlayer.prepare(ctx) }
    val barCount = 32
    val barHeights = remember {
        FloatArray(barCount) { i ->
            (0.34f + 0.66f * abs(sin(i * 1.7f) * cos(i * 0.53f)))
        }
    }

    fun updateFromX(xPx: Float, widthPx: Float, padPx: Float, isTap: Boolean) {
        val usable = max(1f, widthPx - 2f * padPx)
        val frac = ((xPx - padPx) / usable).coerceIn(0f, 1f)
        val raw = SettingsRanges.durationSeconds.first +
            frac * (SettingsRanges.durationSeconds.last - SettingsRanges.durationSeconds.first)
        val next = RecognitionParamsMath.snapDurationSeconds(raw)
        if (next != currentSeconds.value) {
            currentOnChange.value(next)
            val isSnap = next in RecognitionParamsMath.durationSnapPoints
            val now = SystemClock.elapsedRealtime()
            if (isTap || isSnap || shouldEmitWheelTick(now, lastSfxMs, SLIDER_SFX_THROTTLE_MS)) {
                lastSfxMs = now
                WheelTickPlayer.playDurationTick(ctx, next, isSnap)
            }
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .semantics {
                this.contentDescription = contentDescription
                stateDescription = durationStateText
                if (!enabled) disabled()
            }
            .then(
                if (enabled) {
                    Modifier
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                updateFromX(offset.x, size.width.toFloat(), 14.dp.toPx(), isTap = true)
                                currentOnEnd.value()
                            }
                        }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragEnd = { currentOnEnd.value() }
                            ) { change, _ ->
                                change.consume()
                                updateFromX(change.position.x, size.width.toFloat(), 14.dp.toPx(), isTap = false)
                            }
                        }
                } else {
                    Modifier
                }
            )
    ) {
        val pad = 14.dp.toPx()
        val usable = max(1f, size.width - 2f * pad)
        val minS = SettingsRanges.durationSeconds.first
        val span = (SettingsRanges.durationSeconds.last - minS).toFloat()
        fun xOf(v: Float) = pad + ((v - minS) / span).coerceIn(0f, 1f) * usable

        val thumbX = xOf(seconds.toFloat())
        val cy = 23.dp.toPx()
        val gw = usable / barCount
        val maxBarH = 32.dp.toPx()

        for (i in 0 until barCount) {
            val bx = pad + i * gw + gw * 0.2f
            val bw = gw * 0.6f
            val lit = bx + bw * 0.5f <= thumbX
            val pulse = if (enabled && lit) 1f + 0.11f * sin(animTime * 5.6f + i * 0.55f) else 1f
            val bh = barHeights[i] * maxBarH * pulse
            val alpha = if (lit) 0.52f + 0.48f * (i.toFloat() / barCount) else 1f
            drawRoundRect(
                color = if (lit) accent.copy(alpha = alpha) else offTrack,
                topLeft = Offset(bx, cy - bh / 2f),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
        }

        val dotY = 51.dp.toPx()
        for (snap in RecognitionParamsMath.durationSnapPoints) {
            drawCircle(
                color = if (seconds >= snap) accent else outline,
                radius = 2.2.dp.toPx(),
                center = Offset(xOf(snap.toFloat()), dotY)
            )
        }

        drawSliderThumb(thumbX, cy, accent, foreground)
    }
}

@Composable
private fun VolumeWedgeSlider(
    modifier: Modifier,
    volume: Int,
    micLevel: Float,
    micPeak: Float,
    passing: Boolean,
    accent: Color,
    offTrack: Color,
    muted: Color,
    foreground: Color,
    onVolumeChange: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val currentVolume = rememberUpdatedState(volume)
    val currentOnChange = rememberUpdatedState(onVolumeChange)
    var lastSfxMs by remember { mutableLongStateOf(Long.MIN_VALUE) }

    fun updateFromX(xPx: Float, widthPx: Float, padPx: Float, isTap: Boolean) {
        val usable = max(1f, widthPx - 2f * padPx)
        val frac = ((xPx - padPx) / usable).coerceIn(0f, 1f)
        val next = (frac * 100f).roundToInt().coerceIn(SettingsRanges.percent)
        if (next != currentVolume.value) {
            currentOnChange.value(next)
            val isBoundary = next == SettingsRanges.percent.first || next == SettingsRanges.percent.last
            val now = SystemClock.elapsedRealtime()
            if (isTap || isBoundary || shouldEmitWheelTick(now, lastSfxMs, SLIDER_SFX_THROTTLE_MS)) {
                lastSfxMs = now
                WheelTickPlayer.playVolumePulse(ctx, next)
            }
        }
    }

    val volumeCd = stringResource(R.string.recognition_volume_title)
    val volumeStateText = RecognitionParamsMath.formatVolumeLabel(ctx, volume)
    Canvas(
        modifier = modifier
            .height(58.dp)
            .semantics {
                contentDescription = volumeCd
                stateDescription = volumeStateText
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    updateFromX(offset.x, size.width.toFloat(), 14.dp.toPx(), isTap = true)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    updateFromX(change.position.x, size.width.toFloat(), 14.dp.toPx(), isTap = false)
                }
            }
    ) {
        val pad = 14.dp.toPx()
        val usable = max(1f, size.width - 2f * pad)
        val cy = size.height * 0.5f
        fun vx(f: Float) = pad + f.coerceIn(0f, 1f) * usable
        fun halfH(f: Float) = (3f + f * 13.5f).dp.toPx()

        fun wedgePath(f0: Float, f1: Float) = Path().apply {
            moveTo(vx(f0), cy - halfH(f0))
            lineTo(vx(f1), cy - halfH(f1))
            lineTo(vx(f1), cy + halfH(f1))
            lineTo(vx(f0), cy + halfH(f0))
            close()
        }

        drawPath(wedgePath(0f, 1f), color = offTrack)

        if (micLevel > 0.005f) {
            val brush = if (passing) {
                Brush.horizontalGradient(
                    colors = listOf(accent.copy(alpha = 0.32f), accent),
                    startX = vx(0f),
                    endX = vx(1f)
                )
            } else {
                Brush.horizontalGradient(
                    colors = listOf(offTrack.copy(alpha = 0.9f), muted.copy(alpha = 0.85f)),
                    startX = vx(0f),
                    endX = vx(1f)
                )
            }
            drawPath(wedgePath(0f, micLevel), brush = brush)
        }

        // 峰值保持线
        val peakX = vx(micPeak)
        drawLine(
            color = if (passing) accent else muted,
            start = Offset(peakX, cy - 17.dp.toPx()),
            end = Offset(peakX, cy + 17.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )

        // 门槛虚线
        val thrX = vx(volume / 100f)
        drawLine(
            color = foreground,
            start = Offset(thrX, 6.dp.toPx()),
            end = Offset(thrX, size.height - 6.dp.toPx()),
            strokeWidth = 1.8.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
        )

        drawSliderThumb(thrX, cy, accent, foreground)
    }
}

@Composable
private fun PitchToleranceCanvas(
    animTime: Float,
    bandHalfDp: Float,
    zeroAlpha: Float,
    octAlpha: Float,
    voiceYDp: Float,
    voiceInside: Boolean,
    trail: List<PitchTrailPoint>,
    accent: Color,
    warn: Color,
    muted: Color,
    foreground: Color
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(126.dp)
            .clip(RoundedCornerShape(12.dp))
    ) {
        val w = size.width
        val h = size.height
        val cy = h * 0.5f
        val headX = w * 0.62f
        val pxPerUnit = 70.dp.toPx()
        val octPx = 36.dp.toPx()
        val bandPx = bandHalfDp.dp.toPx()

        fun yAt(px: Float): Float {
            val u = animTime * 0.88f + (px - headX) / pxPerUnit
            return cy - RecognitionParamsMath.melodyOffsetDp(u).dp.toPx()
        }

        fun melodyPath(offsetY: Float): Path = Path().apply {
            val step = 4.dp.toPx()
            var px = 0f
            var first = true
            while (px <= w + step) {
                val clampedX = min(px, w)
                val y = yAt(clampedX) + offsetY
                if (first) {
                    moveTo(clampedX, y)
                    first = false
                } else {
                    lineTo(clampedX, y)
                }
                if (clampedX >= w) break
                px += step
            }
        }

        // 0% 仅看音量：淡绿色全通过区背景
        if (zeroAlpha > 0.01f) {
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.06f * zeroAlpha),
                        accent.copy(alpha = 0.16f * zeroAlpha),
                        accent.copy(alpha = 0.06f * zeroAlpha)
                    )
                ),
                topLeft = Offset(0f, 4.dp.toPx()),
                size = Size(w, h - 8.dp.toPx()),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
            )
        }

        // 高/低八度虚线与辅助容差带（1%–60% 区间）
        if (octAlpha > 0.01f) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
            for (offsetY in listOf(-octPx, octPx)) {
                val p = melodyPath(offsetY)
                drawPath(
                    path = p,
                    color = accent.copy(alpha = 0.18f * octAlpha),
                    style = Stroke(width = bandPx * 1.85f, cap = StrokeCap.Round)
                )
                drawPath(
                    path = p,
                    color = muted.copy(alpha = 0.55f * octAlpha),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = dash)
                )
            }
        }

        // 主旋律容差绿带
        val mainPath = melodyPath(0f)
        val bandVis = 1f - zeroAlpha
        if (bandVis > 0.01f) {
            drawPath(
                path = mainPath,
                color = accent.copy(alpha = 0.28f * bandVis),
                style = Stroke(width = bandPx * 2f, cap = StrokeCap.Round)
            )
        }

        // 原唱主旋律白线（0% 时变淡虚线）
        val mainDash = if (zeroAlpha > 0.45f) {
            PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        } else null
        drawPath(
            path = mainPath,
            color = foreground.copy(alpha = 1f - 0.65f * zeroAlpha),
            style = Stroke(width = 1.6.dp.toPx(), pathEffect = mainDash)
        )

        // 模拟人声拖尾
        val trailStepPx = 2.4.dp.toPx()
        val count = trail.size
        for (i in 1 until count) {
            val px = headX - (count - i) * trailStepPx
            if (px < 0f) continue
            val prevY = trail[i - 1].yDp.dp.toPx()
            val currY = trail[i].yDp.dp.toPx()
            val col = if (trail[i].pass) accent else warn
            drawLine(
                color = col.copy(alpha = i.toFloat() / count),
                start = Offset(px - trailStepPx, prevY),
                end = Offset(px, currY),
                strokeWidth = 2.8.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // 播放头参考线与当前声音光点
        drawLine(
            color = Color.White.copy(alpha = 0.07f),
            start = Offset(headX, 0f),
            end = Offset(headX, h),
            strokeWidth = 1.dp.toPx()
        )
        val dotColor = if (voiceInside) accent else warn
        val dotCenter = Offset(headX, voiceYDp.dp.toPx())
        drawCircle(color = dotColor.copy(alpha = 0.24f), radius = 12.dp.toPx(), center = dotCenter)
        drawCircle(color = dotColor, radius = 5.5.dp.toPx(), center = dotCenter)
    }
}

@Composable
private fun PitchFineTuneSlider(
    pitch: Int,
    accent: Color,
    offTrack: Color,
    outline: Color,
    muted: Color,
    foreground: Color,
    onPitchChange: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val currentPitch = rememberUpdatedState(pitch)
    val currentOnChange = rememberUpdatedState(onPitchChange)
    var lastSfxMs by remember { mutableLongStateOf(Long.MIN_VALUE) }

    fun updateFromX(xPx: Float, widthPx: Float, padPx: Float, isTap: Boolean) {
        val usable = max(1f, widthPx - 2f * padPx)
        val frac = ((xPx - padPx) / usable).coerceIn(0f, 1f)
        val next = (frac * 100f).roundToInt().coerceIn(SettingsRanges.percent)
        val prev = currentPitch.value
        if (next != prev) {
            currentOnChange.value(next)
            val isMilestone = pitchModeBucket(prev) != pitchModeBucket(next) ||
                next in RecognitionParamsMath.pitchScalePoints
            val now = SystemClock.elapsedRealtime()
            if (isTap || isMilestone || shouldEmitWheelTick(now, lastSfxMs, SLIDER_SFX_THROTTLE_MS)) {
                lastSfxMs = now
                WheelTickPlayer.playPitchTone(ctx, next, isMilestone)
            }
        }
    }

    fun selectScalePreset(target: Int) {
        onPitchChange(target)
        lastSfxMs = SystemClock.elapsedRealtime()
        WheelTickPlayer.playPitchTone(ctx, target, isMilestone = true)
    }

    val pitchCd = stringResource(R.string.recognition_pitch_title)
    val pitchModeText = stringResource(RecognitionParamsMath.pitchModeLabelRes(pitch))
    val pitchStateText = stringResource(R.string.recognition_pitch_slider_state_cd, pitch, pitchModeText)
    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .semantics {
                    contentDescription = pitchCd
                    stateDescription = pitchStateText
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        updateFromX(offset.x, size.width.toFloat(), 14.dp.toPx(), isTap = true)
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        updateFromX(change.position.x, size.width.toFloat(), 14.dp.toPx(), isTap = false)
                    }
                }
        ) {
            val pad = 14.dp.toPx()
            val usable = max(1f, size.width - 2f * pad)
            val cy = size.height * 0.5f
            val trackH = 5.dp.toPx()
            val frac = pitch / 100f
            val thumbX = pad + frac * usable

            // 背景轨道
            drawRoundRect(
                color = offTrack,
                topLeft = Offset(pad, cy - trackH / 2f),
                size = Size(usable, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )
            // 已选进度
            if (frac > 0f) {
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(pad, cy - trackH / 2f),
                    size = Size(usable * frac, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )
            }
            // 0 / 30 / 60 / 100 刻度点
            for (mark in RecognitionParamsMath.pitchScalePoints) {
                val mx = pad + (mark / 100f) * usable
                drawCircle(
                    color = if (pitch >= mark) accent else outline,
                    radius = 2.6.dp.toPx(),
                    center = Offset(mx, cy)
                )
            }
            drawSliderThumb(thumbX, cy, accent, foreground)
        }

        // 0% / 30% / 60% / 100% 可点击刻度标签
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PitchScaleLabel("0%", active = pitch <= 2, accent = accent, muted = muted) { selectScalePreset(0) }
            Spacer(Modifier.weight(0.30f))
            PitchScaleLabel("30%", active = abs(pitch - 30) <= 2, accent = accent, muted = muted) { selectScalePreset(30) }
            Spacer(Modifier.weight(0.30f))
            PitchScaleLabel("60%", active = abs(pitch - 60) <= 2, accent = accent, muted = muted) { selectScalePreset(60) }
            Spacer(Modifier.weight(0.40f))
            PitchScaleLabel("100%", active = pitch >= 98, accent = accent, muted = muted) { selectScalePreset(100) }
        }
    }
}

@Composable
private fun PitchScaleLabel(
    text: String,
    active: Boolean,
    accent: Color,
    muted: Color,
    onClick: () -> Unit
) {
    Text(
        text = text,
        color = if (active) accent else muted,
        fontSize = 11.sp,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
    )
}
