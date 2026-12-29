package com.singalarm.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singalarm.R
import com.singalarm.data.*
import com.singalarm.ui.onboarding.LocalOnboardingRegistry
import com.singalarm.ui.onboarding.OnboardingCatalog
import com.singalarm.ui.onboarding.onboardingTarget

private val EditorCardShape = RoundedCornerShape(18.dp)
private val EditorIconSlotShape = RoundedCornerShape(12.dp)

internal fun formatEditorDurationSeconds(seconds: Int): String = "${seconds}\""

@Composable
private fun EditorDurationRing(
    seconds: Int,
    progress: Float,
    enabled: Boolean,
    breathPhase: Float,
    breathWeight: Float
) {
    val theme = LocalAppTheme.current
    val accentColor = Color(theme.accent)
    val borderColor = Color(theme.border)

    val activeWeight by animateFloatAsState(
        targetValue = if (enabled) 1f else 0f,
        animationSpec = SmoothMotion.floatSpec(),
        label = "editorDurationRingActive"
    )
    val idleTrackColor = lerp(
        borderColor.copy(alpha = 0.58f),
        accentColor.copy(alpha = 0.44f),
        breathPhase
    )
    val trackColor = lerp(
        borderColor.copy(alpha = 0.65f),
        idleTrackColor,
        breathWeight
    )

    Box(
        modifier = Modifier.size(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 1.8.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = stroke
            )
            val sweep = 360f * progress.coerceIn(0f, 1f) * activeWeight
            if (sweep > 0.5f) {
                drawArc(
                    color = accentColor.copy(alpha = activeWeight),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = stroke
                )
            }
        }
        if (activeWeight > 0.01f) {
            Text(
                text = formatEditorDurationSeconds(seconds),
                color = accentColor.copy(alpha = activeWeight),
                style = TextStyle(
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun EditorIconSlot(
    icon: ImageVector,
    accent: Boolean = false,
    mutedState: Boolean = false,
    interactive: Boolean = false,
    breathPhase: Float = 0f,
    breathWeight: Float = 0f
) {
    val theme = LocalAppTheme.current
    val accentColor = Color(theme.accent)
    val borderColor = Color(theme.border)
    val mutedColor = Color(theme.muted)
    val normalColor = NormalIconTint

    val steadyBg by animateColorAsState(
        targetValue = when {
            accent -> accentColor.copy(alpha = 0.14f)
            interactive && !mutedState -> accentColor.copy(alpha = 0.16f)
            interactive -> borderColor.copy(alpha = 0.35f)
            else -> borderColor.copy(alpha = 0.55f)
        },
        animationSpec = SmoothMotion.colorSpec(),
        label = "editorIconSlotBg"
    )
    val steadyStroke by animateColorAsState(
        targetValue = when {
            accent -> accentColor.copy(alpha = 0.34f)
            interactive && !mutedState -> accentColor.copy(alpha = 0.52f)
            interactive -> mutedColor.copy(alpha = 0.48f)
            else -> Color.Transparent
        },
        animationSpec = SmoothMotion.colorSpec(),
        label = "editorIconSlotBorder"
    )
    val steadyTint by animateColorAsState(
        targetValue = when {
            accent -> accentColor
            interactive && !mutedState -> accentColor
            mutedState -> mutedColor
            else -> normalColor
        },
        animationSpec = SmoothMotion.colorSpec(),
        label = "editorIconSlotTint"
    )
    val breathBg = lerp(borderColor.copy(alpha = 0.45f), accentColor.copy(alpha = 0.11f), breathPhase)
    val breathStroke = lerp(borderColor.copy(alpha = 0.30f), accentColor.copy(alpha = 0.30f), breathPhase)
    val breathTint = lerp(mutedColor.copy(alpha = 0.85f), accentColor.copy(alpha = 0.72f), breathPhase)
    val bg = lerp(steadyBg, breathBg, breathWeight)
    val stroke = lerp(steadyStroke, breathStroke, breathWeight)
    val tint = lerp(steadyTint, breathTint, breathWeight)
    val borderWidth = if (interactive) 1.25.dp else 1.dp

    Box(
        modifier = Modifier
            .size(38.dp)
            .alpha(
                when {
                    accent || breathWeight > 0.001f -> 1f
                    interactive && mutedState -> 0.88f
                    mutedState -> 0.62f
                    else -> 1f
                }
            )
            .clip(EditorIconSlotShape)
            .background(bg)
            .border(borderWidth, stroke, EditorIconSlotShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(SingAlarmIconSize.Medium), tint = tint)
    }
}

@Composable
private fun EditorCardDivider(color: Color) {
    HorizontalDivider(
        modifier = Modifier.padding(start = 64.dp, end = 14.dp),
        thickness = 1.dp,
        color = color
    )
}

@Composable
private fun EditorPropertyRow(
    icon: ImageVector,
    semanticLabel: String,
    value: String,
    mutedValue: Boolean = false,
    accentValue: Boolean = false,
    onClick: () -> Unit
) {
    val theme = LocalAppTheme.current
    val textColor = when {
        accentValue -> Color(theme.accent)
        mutedValue -> Color(theme.muted)
        else -> Color(theme.foreground)
    }
    val propertyCd = stringResource(R.string.editor_property_cd, semanticLabel, value)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = propertyCd
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        EditorIconSlot(icon = icon, mutedState = mutedValue)
        Text(
            text = value,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 6.dp),
            color = textColor,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Icon(
            imageVector = SingAlarmIcons.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(SingAlarmIconSize.Medium),
            tint = Color(theme.muted).copy(alpha = 0.70f)
        )
    }
}

private enum class EditorPanel { LABEL, DURATION, SNOOZE }

@Composable
internal fun Editor(
    a: Alarm,
    update: (Alarm) -> Unit,
    open: (AppPage) -> Unit,
    tracks: List<Track>,
    delete: () -> Unit,
    onSave: () -> Unit,
    displayedUri: String = a.ringUri,
    analyzing: Boolean = false
) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    val onboardingRegistry = LocalOnboardingRegistry.current
    var panel by rememberSaveable { mutableStateOf<EditorPanel?>(null) }
    val title: (Int) -> String = { durationLabel(ctx, it) }
    val cardInset = if (LocalConfiguration.current.screenWidthDp <= 375) 8.dp else 4.dp

    Spacer(Modifier.height(12.dp))
    Box(modifier = Modifier.fillMaxWidth()) {
        ClockHandPicker(
            hour = a.hour,
            minute = a.minute,
            onTimeChange = { h, m ->
                if (h != a.hour || m != a.minute) update(a.copy(hour = h, minute = m))
            },
            modifier = Modifier.padding(bottom = 74.dp)
        )
        val saveInteraction = remember { MutableInteractionSource() }
        val (saveSpinTrigger, triggerEditorSave) = rememberWindUpConfirm(onConfirm = onSave)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = cardInset)
                .size(width = 84.dp, height = 74.dp)
                .onboardingTarget(OnboardingCatalog.TARGET_EDITOR_SAVE)
                .clickable(
                    interactionSource = saveInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = triggerEditorSave
                ),
            contentAlignment = Alignment.Center
        ) {
            WindUpCheckIcon(
                contentDescription = stringResource(R.string.editor_save_alarm_cd),
                modifier = Modifier
                    .requiredSize(62.dp)
                    .offset(y = (-1).dp),
                size = 62.dp,
                spinTrigger = saveSpinTrigger
            )
        }
    }

    val cardColor = Color(theme.card)
    val borderColor = Color(theme.border)
    val accentColor = Color(theme.accent)
    val pendingColor = Color(theme.pending)
    val isSilent = !analyzing && resolveAlarmSoundType(displayedUri) == AlarmSoundType.SILENT
    var lastNonSilentUri by rememberSaveable(a.id) {
        mutableStateOf(a.ringUri.takeUnless { it == SILENT_RING_URI }.orEmpty())
    }
    LaunchedEffect(a.ringUri) {
        if (a.ringUri != SILENT_RING_URI) lastNonSilentUri = a.ringUri
    }
    val labelEmpty = a.label.isEmpty()
    val snoozeOff = a.snoozeCount == 0

    Column(
        modifier = Modifier.padding(top = 16.dp, start = cardInset, end = cardInset),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Unified basic properties card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(EditorCardShape)
                .background(cardColor)
                .border(1.dp, borderColor, EditorCardShape)
        ) {
            Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_EDITOR_REPEAT)) {
                EditorPropertyRow(
                    icon = SingAlarmIcons.Repeat,
                    semanticLabel = stringResource(R.string.editor_repeat_label),
                    value = a.ruleText(ctx),
                    onClick = {
                        onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_REPEAT)
                        open(AppPage.REPEAT)
                    }
                )
            }
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            val silentToggleInteraction = remember { MutableInteractionSource() }
            val silentToggleCd = stringResource(if (isSilent) R.string.editor_unmute_cd else R.string.editor_mute_cd)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = 9.dp, top = 4.dp, bottom = 4.dp)
                        .size(48.dp)
                        .onboardingTarget(OnboardingCatalog.TARGET_EDITOR_MUTE)
                        .clip(EditorIconSlotShape)
                        .toggleable(
                            value = isSilent,
                            interactionSource = silentToggleInteraction,
                            indication = rememberSmoothIndication(accent = false),
                            role = Role.Switch
                        ) {
                            if (analyzing) {
                                Toast.makeText(ctx, ctx.getString(R.string.editor_ringtone_analyzing_silent_toast), Toast.LENGTH_SHORT).show()
                            } else if (isSilent) {
                                update(a.copy(ringUri = lastNonSilentUri))
                                onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_MUTE)
                            } else {
                                val wasSinging = a.singing
                                update(a.copy(ringUri = SILENT_RING_URI, singing = false))
                                if (wasSinging) {
                                    Toast.makeText(ctx, ctx.getString(R.string.editor_silent_switched_toast), Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        .semantics { contentDescription = silentToggleCd },
                    contentAlignment = Alignment.Center
                ) {
                    EditorIconSlot(
                        icon = if (isSilent) SingAlarmIcons.MusicOff else SingAlarmIcons.MusicNote,
                        accent = analyzing,
                        mutedState = isSilent,
                        interactive = true
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(start = 3.dp, end = 3.dp)
                        .width(1.dp)
                        .height(24.dp)
                        .background(borderColor.copy(alpha = 0.85f))
                )
                val ringtoneValue = if (analyzing) stringResource(R.string.editor_ringtone_analyzing_banner)
                    else ringtoneDisplayName(ctx, displayedUri, tracks)
                val ringtoneCd = stringResource(R.string.editor_property_cd, stringResource(R.string.editor_ringtone_label), ringtoneValue)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .onboardingTarget(OnboardingCatalog.TARGET_EDITOR_RINGTONE)
                        .clickable(role = Role.Button, onClick = {
                            onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_RINGTONE)
                            open(AppPage.LIBRARY)
                        })
                        .padding(start = 8.dp, end = 14.dp, top = 9.dp, bottom = 9.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = ringtoneCd
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ringtoneValue,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp),
                        color = when {
                            analyzing -> Color(theme.accent)
                            isSilent -> Color(theme.muted)
                            else -> Color(theme.foreground)
                        },
                        fontSize = 14.5.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = SingAlarmIcons.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(SingAlarmIconSize.Medium),
                        tint = Color(theme.muted).copy(alpha = 0.70f)
                    )
                }
            }
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            val vibInteraction = remember { MutableInteractionSource() }
            val vibCd = stringResource(R.string.editor_vibrate_alarm)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .onboardingTarget(OnboardingCatalog.TARGET_EDITOR_VIBRATION)
                    .toggleable(
                        value = a.vibration,
                        interactionSource = vibInteraction,
                        indication = rememberSmoothIndication(accent = a.vibration),
                        role = Role.Switch,
                        onValueChange = {
                            update(a.copy(vibration = it))
                            onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_VIBRATION)
                        }
                    )
                    .semantics { contentDescription = vibCd }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EditorIconSlot(icon = SingAlarmIcons.Vibration, mutedState = !a.vibration)
                Spacer(Modifier.weight(1f))
                SingSwitch(
                    checked = a.vibration,
                    onCheckedChange = null,
                    width = 46.dp,
                    height = 26.dp
                )
            }
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_EDITOR_LABEL)) {
                EditorPropertyRow(
                    icon = SingAlarmIcons.Label,
                    semanticLabel = stringResource(R.string.editor_label_title),
                    value = if (labelEmpty) stringResource(R.string.editor_label_add) else a.label,
                    mutedValue = labelEmpty,
                    onClick = { panel = EditorPanel.LABEL }
                )
            }
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_EDITOR_DURATION)) {
                EditorPropertyRow(
                    icon = SingAlarmIcons.Timer,
                    semanticLabel = stringResource(R.string.editor_ring_duration_label),
                    value = stringResource(R.string.editor_ring_duration_value, title(a.durationSeconds)),
                    onClick = { panel = EditorPanel.DURATION }
                )
            }
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_EDITOR_SNOOZE)) {
                EditorPropertyRow(
                    icon = SingAlarmIcons.Snooze,
                    semanticLabel = stringResource(R.string.editor_snooze_label),
                    value = if (snoozeOff) stringResource(R.string.editor_snooze_off)
                        else stringResource(R.string.editor_snooze_value, title(a.snoozeSeconds), a.snoozeCount),
                    mutedValue = snoozeOff,
                    onClick = { panel = EditorPanel.SNOOZE }
                )
            }
        }

        // Dedicated singing feature card
        val singingBorder by animateColorAsState(
            targetValue = if (a.singing) accentColor.copy(alpha = 0.34f) else borderColor,
            animationSpec = SmoothMotion.colorSpec(),
            label = "editorSingingBorder"
        )
        val singingInteraction = remember { MutableInteractionSource() }
        val singingCardModifier = Modifier
            .fillMaxWidth()
            .clip(EditorCardShape)
            .then(
                if (a.singing) {
                    Modifier.background(
                        Brush.linearGradient(
                            listOf(
                                Color(theme.gradientStart),
                                Color(theme.gradientMiddle),
                                Color(theme.gradientEnd)
                            )
                        )
                    )
                } else {
                    Modifier.background(cardColor)
                }
            )
            .border(1.dp, singingBorder, EditorCardShape)

        val offTrack = remember(theme) { Color(theme.border).copy(alpha = 0.72f) }
        val mutedColor = Color(theme.muted)
        val sliderAccent by animateColorAsState(
            targetValue = if (a.singing) accentColor else mutedColor.copy(alpha = 0.62f),
            animationSpec = SmoothMotion.colorSpec(),
            label = "editorSingingSliderAccent"
        )
        val sliderThumbFill by animateColorAsState(
            targetValue = if (a.singing) Color(theme.foreground) else mutedColor.copy(alpha = 0.85f),
            animationSpec = SmoothMotion.colorSpec(),
            label = "editorSingingSliderThumbFill"
        )
        val clampedTarget = a.targetSeconds.coerceIn(SettingsRanges.durationSeconds)
        val durationProgress = (clampedTarget - SettingsRanges.durationSeconds.first).toFloat() /
            (SettingsRanges.durationSeconds.last - SettingsRanges.durationSeconds.first)
        var durationAnimTime by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(a.singing) {
            if (!a.singing) return@LaunchedEffect
            var lastNanos = 0L
            while (true) {
                withFrameNanos { now ->
                    val dt = if (lastNanos == 0L) 0.016f
                    else ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastNanos = now
                    durationAnimTime += dt
                }
            }
        }

        val singingBreathWeight by animateFloatAsState(
            targetValue = if (!a.singing) 1f else 0f,
            animationSpec = SmoothMotion.floatSpec(),
            label = "editorSingingBreathWeight"
        )
        val singingBreathPhase = if (!a.singing || singingBreathWeight > 0.001f) {
            val transition = rememberInfiniteTransition(label = "editorSingingBreath")
            val phase by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "editorSingingBreathPhase"
            )
            phase
        } else {
            0f
        }

        Column(
            modifier = singingCardModifier
        ) {
            val singingCd = stringResource(R.string.home_singing_alarm)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .onboardingTarget(OnboardingCatalog.TARGET_EDITOR_SINGING)
                    .toggleable(
                        value = a.singing,
                        interactionSource = singingInteraction,
                        indication = rememberSmoothIndication(accent = a.singing),
                        role = Role.Switch
                    ) { enabled ->
                        if (enabled && a.soundType == AlarmSoundType.SILENT) {
                            Toast.makeText(ctx, ctx.getString(R.string.editor_silent_cannot_sing_pick_toast), Toast.LENGTH_LONG).show()
                        } else {
                            update(a.copy(singing = enabled))
                            if (enabled) onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_SINGING)
                        }
                    }
                    .semantics { contentDescription = singingCd }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EditorIconSlot(
                    icon = SingAlarmIcons.Mic,
                    accent = a.singing,
                    breathPhase = singingBreathPhase,
                    breathWeight = singingBreathWeight
                )
                Spacer(Modifier.weight(1f))
                EditorDurationRing(
                    seconds = clampedTarget,
                    progress = durationProgress,
                    enabled = a.singing,
                    breathPhase = singingBreathPhase,
                    breathWeight = singingBreathWeight
                )
            }
            AnimatedVisibility(
                visible = a.singing,
                enter = fadeIn(SmoothMotion.floatSpec()) + expandVertically(),
                exit = fadeOut(SmoothMotion.floatSpec()) + shrinkVertically()
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                        .onboardingTarget(OnboardingCatalog.TARGET_EDITOR_SINGING_DURATION)
                ) {
                    DurationWaveformSlider(
                        seconds = clampedTarget,
                        animTime = durationAnimTime,
                        accent = sliderAccent,
                        offTrack = offTrack,
                        outline = borderColor,
                        foreground = sliderThumbFill,
                        enabled = a.singing,
                        contentDescription = stringResource(R.string.editor_effective_singing_duration_cd),
                        onSecondsChange = { next ->
                            if (a.singing && next != a.targetSeconds) update(a.copy(targetSeconds = next))
                        },
                        onInteractionEnd = {
                            if (a.singing) onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_SINGING_DURATION)
                        }
                    )
                }
            }
        }

        // Centered icon-only delete pill button (edit mode only)
        if (a.id != 0L) {
            val deleteInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 56.dp, height = 44.dp)
                        .clickable(
                            interactionSource = deleteInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = delete
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .smoothPressSurface(
                                interactionSource = deleteInteraction,
                                shape = CircleShape,
                                accent = false
                            )
                            .size(width = 52.dp, height = 40.dp)
                            .clip(CircleShape)
                            .background(pendingColor.copy(alpha = 0.10f))
                            .border(1.dp, pendingColor.copy(alpha = 0.30f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = SingAlarmIcons.Delete,
                            contentDescription = stringResource(R.string.editor_delete_alarm_cd),
                            modifier = Modifier.size(SingAlarmIconSize.Medium),
                            tint = pendingColor
                        )
                    }
                }
            }
        }
    }

    when (panel) {
        EditorPanel.LABEL -> LabelPage(a, update) {
            panel = null
            onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_LABEL)
        }
        EditorPanel.DURATION -> TimingSheet(a, false, {
            update(it)
            panel = null
            onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_DURATION)
        }, {
            panel = null
            onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_DURATION)
        })
        EditorPanel.SNOOZE -> TimingSheet(a, true, {
            update(it)
            panel = null
            onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_SNOOZE)
        }, {
            panel = null
            onboardingRegistry?.notifyAction(OnboardingCatalog.TARGET_EDITOR_SNOOZE)
        })
        null -> Unit
    }
}

