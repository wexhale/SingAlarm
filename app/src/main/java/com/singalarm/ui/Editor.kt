package com.singalarm.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.MusicOff
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singalarm.data.*
import kotlin.math.roundToInt

private val EditorCardShape = RoundedCornerShape(18.dp)
private val EditorIconSlotShape = RoundedCornerShape(9.dp)

internal fun Alarm.countdownLabel(now: Long): String? {
    val next = nextOccurrence(now) ?: return null
    val minutes = ((next - now + 59999) / 60000).coerceAtLeast(1)
    val wait = listOf(minutes / 1440 to "天", minutes % 1440 / 60 to "小时", minutes % 60 to "分钟")
        .filter { it.first > 0 }
        .joinToString(" ") { "${it.first} ${it.second}" }
    return "${wait}后"
}

@Composable
private fun EditorIconSlot(
    icon: ImageVector,
    accent: Boolean = false,
    mutedState: Boolean = false
) {
    val theme = LocalAppTheme.current
    val accentColor = Color(theme.accent)
    val borderColor = Color(theme.border)
    val mutedColor = Color(theme.muted)

    val bg by animateColorAsState(
        targetValue = if (accent) accentColor.copy(alpha = 0.14f) else borderColor.copy(alpha = 0.55f),
        animationSpec = SmoothMotion.colorSpec(),
        label = "editorIconSlotBg"
    )
    val stroke by animateColorAsState(
        targetValue = if (accent) accentColor.copy(alpha = 0.34f) else Color.Transparent,
        animationSpec = SmoothMotion.colorSpec(),
        label = "editorIconSlotBorder"
    )
    val tint by animateColorAsState(
        targetValue = if (accent) accentColor else mutedColor,
        animationSpec = SmoothMotion.colorSpec(),
        label = "editorIconSlotTint"
    )

    Box(
        modifier = Modifier
            .size(32.dp)
            .alpha(if (!accent && mutedState) 0.62f else 1f)
            .clip(EditorIconSlotShape)
            .background(bg)
            .border(1.dp, stroke, EditorIconSlotShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp), tint = tint)
    }
}

@Composable
private fun EditorCardDivider(color: Color) {
    HorizontalDivider(
        modifier = Modifier.padding(start = 58.dp, end = 14.dp),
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 50.dp)
            .padding(horizontal = 14.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "$semanticLabel：$value"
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
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            tint = Color(theme.muted).copy(alpha = 0.70f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorSingingSlider(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalAppTheme.current
    val accent = Color(theme.accent)
    val border = Color(theme.border)
    val foreground = Color(theme.foreground)
    val range = 1f..60f

    Slider(
        value = value.toFloat(),
        onValueChange = { onValueChange(it.roundToInt().coerceIn(1, 60)) },
        valueRange = range,
        modifier = modifier
            .height(40.dp)
            .semantics { contentDescription = "有效跟唱时长" },
        thumb = {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(accent.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Spacer(
                    modifier = Modifier
                        .size(18.dp)
                        .background(foreground, CircleShape)
                        .border(3.dp, accent, CircleShape)
                )
            }
        },
        track = { state ->
            val fraction = ((state.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(border, CircleShape)
            ) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(accent, CircleShape)
                )
            }
        }
    )
}

@Composable
internal fun Editor(
    a: Alarm,
    update: (Alarm) -> Unit,
    open: (String) -> Unit,
    tracks: List<Track>,
    delete: () -> Unit,
    displayedUri: String = a.ringUri,
    analyzing: Boolean = false
) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    var panel by rememberSaveable { mutableStateOf("") }
    val title: (Int) -> String = ::durationLabel
    val cardInset = if (LocalConfiguration.current.screenWidthDp <= 375) 8.dp else 4.dp

    Spacer(Modifier.height(4.dp))
    ClockHandPicker(
        hour = a.hour,
        minute = a.minute,
        onTimeChange = { h, m ->
            if (h != a.hour || m != a.minute) update(a.copy(hour = h, minute = m))
        }
    )

    val cardColor = Color(theme.card)
    val borderColor = Color(theme.border)
    val accentColor = Color(theme.accent)
    val pendingColor = Color(theme.pending)
    val isSilent = !analyzing && resolveAlarmSoundType(displayedUri) == AlarmSoundType.SILENT
    val labelEmpty = a.label.isEmpty()
    val snoozeOff = a.snoozeCount == 0

    Column(
        modifier = Modifier.padding(top = 12.dp, start = cardInset, end = cardInset),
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
            EditorPropertyRow(
                icon = Icons.Outlined.Repeat,
                semanticLabel = "重复",
                value = a.ruleText(),
                onClick = { open("重复") }
            )
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            EditorPropertyRow(
                icon = if (isSilent) Icons.Outlined.MusicOff else Icons.Outlined.MusicNote,
                semanticLabel = "铃声",
                value = if (analyzing) "默认铃声 · 查看分析进度" else ringtoneDisplayName(displayedUri, tracks),
                mutedValue = isSilent,
                accentValue = analyzing,
                onClick = { open("闹钟铃声") }
            )
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            EditorPropertyRow(
                icon = Icons.AutoMirrored.Outlined.Label,
                semanticLabel = "标签",
                value = if (labelEmpty) "添加标签" else a.label,
                mutedValue = labelEmpty,
                onClick = { panel = "标签" }
            )
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            EditorPropertyRow(
                icon = Icons.Outlined.Timer,
                semanticLabel = "响铃时长",
                value = "响铃 ${title(a.durationSeconds)}",
                onClick = { panel = "响铃时长" }
            )
            EditorCardDivider(borderColor.copy(alpha = 0.72f))
            EditorPropertyRow(
                icon = Icons.Outlined.Snooze,
                semanticLabel = "再响",
                value = if (snoozeOff) "关闭再响" else "再响 ${title(a.snoozeSeconds)} · ${a.snoozeCount} 次",
                mutedValue = snoozeOff,
                onClick = { panel = "小睡" }
            )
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

        Column(modifier = singingCardModifier) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .toggleable(
                        value = a.singing,
                        interactionSource = singingInteraction,
                        indication = rememberSmoothIndication(accent = a.singing),
                        role = Role.Switch
                    ) { enabled ->
                        if (enabled && a.soundType == AlarmSoundType.SILENT) {
                            Toast.makeText(ctx, "静音铃声无法跟唱，请先选择铃声", Toast.LENGTH_LONG).show()
                        } else {
                            update(a.copy(singing = enabled))
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EditorIconSlot(icon = Icons.Outlined.Mic, accent = a.singing)
                Text(
                    text = "跟唱闹钟",
                    modifier = Modifier.weight(1f),
                    color = Color(theme.foreground),
                    fontSize = 14.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                SingSwitch(checked = a.singing, onCheckedChange = null, width = 46.dp, height = 26.dp)
            }

            AnimatedVisibility(
                visible = a.singing,
                enter = expandVertically(tween(SmoothMotion.STATE_MS, easing = SmoothMotion.EaseOut)) +
                    fadeIn(tween(SmoothMotion.STATE_MS, easing = SmoothMotion.EaseOut)),
                exit = shrinkVertically(tween(SmoothMotion.STATE_MS, easing = SmoothMotion.EaseOut)) +
                    fadeOut(tween(220, easing = SmoothMotion.EaseOut))
            ) {
                Column {
                    EditorCardDivider(accentColor.copy(alpha = 0.22f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        EditorIconSlot(icon = Icons.Outlined.GraphicEq, accent = true)
                        EditorSingingSlider(
                            value = a.targetSeconds,
                            onValueChange = { update(a.copy(targetSeconds = it)) },
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${a.targetSeconds} 秒",
                            modifier = Modifier.widthIn(min = 42.dp),
                            color = accentColor,
                            style = TextStyle(
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            textAlign = TextAlign.End,
                            maxLines = 1
                        )
                    }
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
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "删除闹钟",
                            modifier = Modifier.size(18.dp),
                            tint = pendingColor
                        )
                    }
                }
            }
        }
    }

    if (panel == "标签") LabelPage(a, update) { panel = "" }
    else if (panel.isNotEmpty()) TimingSheet(a, panel == "小睡", { update(it); panel = "" }, { panel = "" })
}

